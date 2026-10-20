/*
 * Copyright (C) 2018 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License
 */

package com.android.dialer.main.impl.toolbar;

import android.content.Context;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.AttributeSet;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import com.android.dialer.animation.LoxySpring;
import com.android.dialer.common.Assert;
import com.android.dialer.common.UiUtil;
import com.android.dialer.util.DialerUtils;
import com.google.android.material.card.MaterialCardView;
import com.google.common.base.Optional;

/**
 * Search bar for {@link MainToolbar}. Mostly used to handle expand and collapse animation.
 *
 * <p>Loxy: the container is a Material 3 {@link MaterialCardView} styled as the M3 search bar
 * (surface-container-high, full corner). Expanding morphs it with a spring into the flat
 * full-width search field.
 */
final class SearchBarView extends MaterialCardView {

  /** Spring progress is tracked in 0..1000 so the default minimum visible change is fine. */
  private static final float PROGRESS_SCALE = 1000f;

  private final float marginVertical;
  private final float marginHorizontal;
  private final float animationEndHeight;
  private final float animationStartHeight;
  private float collapsedRadius;

  /** 1 = collapsed pill, 0 = expanded full-width field. Scaled by {@link #PROGRESS_SCALE}. */
  private final FloatValueHolder collapseProgress = new FloatValueHolder(PROGRESS_SCALE);

  private SpringAnimation collapseSpring;
  @Nullable private Runnable pendingEndAction;

  private SearchBarListener listener;
  private EditText searchBox;
  private TextView searchBoxTextView;
  // This useful for when the query didn't actually change. We want to avoid making excessive calls
  // where we can since IPCs can take a long time on slow networks.
  private boolean skipLatestTextChange;

  private boolean isExpanded;
  private View searchBoxCollapsed;
  private View searchBoxExpanded;
  private View clearButton;

  public SearchBarView(@NonNull Context context, @Nullable AttributeSet attrs) {
    super(context, attrs);
    marginVertical = getContext().getResources().getDimension(R.dimen.search_bar_margin);
    marginHorizontal =
        getContext().getResources().getDimension(R.dimen.search_bar_margin_horizontal);
    animationEndHeight =
        getContext().getResources().getDimension(R.dimen.expanded_search_bar_height);
    animationStartHeight =
        getContext().getResources().getDimension(R.dimen.collapsed_search_bar_height);
  }

  @Override
  protected void onFinishInflate() {
    super.onFinishInflate();
    clearButton = findViewById(R.id.search_clear_button);
    searchBox = findViewById(R.id.search_view);
    searchBoxTextView = findViewById(R.id.search_box_start_search);
    searchBoxCollapsed = findViewById(R.id.search_box_collapsed);
    searchBoxExpanded = findViewById(R.id.search_box_expanded);
    collapsedRadius = getRadius();

    collapseSpring =
        new SpringAnimation(collapseProgress)
            .setSpring(LoxySpring.force(PROGRESS_SCALE, LoxySpring.STIFFNESS));
    collapseSpring.addUpdateListener(
        (animation, value, velocity) -> applyProgress(value / PROGRESS_SCALE));
    collapseSpring.addEndListener(
        (animation, canceled, value, velocity) -> {
          if (!canceled) {
            runPendingEndAction();
          }
        });

    setOnClickListener(v -> listener.onSearchBarClicked());
    findViewById(R.id.voice_search_button).setOnClickListener(v -> voiceSearchClicked());
    findViewById(R.id.search_back_button).setOnClickListener(v -> onSearchBackButtonClicked());
    clearButton.setOnClickListener(v -> onSearchClearButtonClicked());
    searchBox.addTextChangedListener(new SearchBoxTextWatcher());
  }

  private void onSearchClearButtonClicked() {
    searchBox.setText("");
  }

  private void onSearchBackButtonClicked() {
    if (!isExpanded) {
      return;
    }

    listener.onSearchBackButtonClicked();
    collapse(true);
  }

  private void voiceSearchClicked() {
    listener.onVoiceButtonClicked(
        result -> {
          if (!TextUtils.isEmpty(result)) {
            expand(/* animate */ true, Optional.of(result), /* requestFocus */ true);
          }
        });
  }

  /**
   * Expand the search bar and populate it with text if any exists.
   *
   * @param requestFocus should be false if showing the dialpad
   */
  /* package-private */ void expand(boolean animate, Optional<String> text, boolean requestFocus) {
    if (isExpanded) {
      return;
    }

    isExpanded = true;
    searchBoxExpanded.setVisibility(VISIBLE);
    LoxySpring.fadeIn(searchBoxExpanded, animate);
    LoxySpring.fadeOut(searchBoxCollapsed, animate);
    DialerUtils.showInputMethod(searchBox);
    animateProgress(
        0f,
        animate,
        () -> {
          if (text.isPresent()) {
            searchBox.setText(text.get());
          }
          // Don't request focus unless we're actually showing the search box, otherwise
          // physical/bluetooth keyboards will type into this box when the dialpad is open.
          if (requestFocus) {
            searchBox.requestFocus();
          }
        });
  }

  /** Collapse the search bar and clear it's text. */
  /* package-private */ void collapse(boolean animate) {
    if (!isExpanded) {
      return;
    }

    isExpanded = false;
    LoxySpring.fadeIn(searchBoxCollapsed, animate);
    LoxySpring.fadeOut(searchBoxExpanded, animate);
    DialerUtils.hideInputMethod(searchBox);
    animateProgress(
        1f,
        animate,
        () -> {
          searchBox.setText("");
          searchBoxExpanded.setVisibility(INVISIBLE);
        });
  }

  private void animateProgress(float target, boolean animate, Runnable endAction) {
    pendingEndAction = endAction;
    if (!animate) {
      collapseSpring.cancel();
      collapseProgress.setValue(target * PROGRESS_SCALE);
      applyProgress(target);
      runPendingEndAction();
      return;
    }
    collapseSpring.animateToFinalPosition(target * PROGRESS_SCALE);
  }

  private void runPendingEndAction() {
    Runnable action = pendingEndAction;
    pendingEndAction = null;
    if (action != null) {
      action.run();
    }
  }

  /**
   * Morphs between the collapsed pill (progress 1) and the expanded field (progress 0): margins,
   * corner radius and height follow the spring.
   */
  private void applyProgress(float progress) {
    float fraction = Math.max(0f, Math.min(1f, progress));
    MarginLayoutParams params = (MarginLayoutParams) getLayoutParams();
    params.topMargin = (int) (marginVertical * fraction);
    params.bottomMargin = (int) (marginVertical * fraction);
    params.leftMargin = (int) (marginHorizontal * fraction);
    params.rightMargin = (int) (marginHorizontal * fraction);
    setLayoutParams(params);
    setRadius(collapsedRadius * fraction);
    searchBoxExpanded.getLayoutParams().height =
        (int) (animationEndHeight - (animationEndHeight - animationStartHeight) * fraction);
    searchBoxExpanded.requestLayout();
  }

  /* package-private */ void setSearchBarListener(@NonNull SearchBarListener listener) {
    this.listener = Assert.isNotNull(listener);
  }

  public String getQuery() {
    return searchBox.getText().toString();
  }

  public boolean isExpanded() {
    return isExpanded;
  }

  public void setQueryWithoutUpdate(String query) {
    skipLatestTextChange = true;
    searchBox.setText(query);
    searchBox.setSelection(searchBox.getText().length());
  }

  public void hideKeyboard() {
    UiUtil.hideKeyboardFrom(getContext(), searchBox);
  }

  public void showKeyboard() {
    UiUtil.forceOpenKeyboardFrom(getContext(), searchBox);
  }

  public void setHint(@StringRes int hint) {
    searchBox.setHint(hint);
    searchBoxTextView.setText(hint);
  }

  /** Handles logic for text changes in the search box. */
  private class SearchBoxTextWatcher implements TextWatcher {

    @Override
    public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

    @Override
    public void onTextChanged(CharSequence s, int start, int before, int count) {}

    @Override
    public void afterTextChanged(Editable s) {
      clearButton.setVisibility(TextUtils.isEmpty(s) ? GONE : VISIBLE);
      if (skipLatestTextChange) {
        skipLatestTextChange = false;
        return;
      }

      // afterTextChanged is called each time the device is rotated (or the activity is recreated).
      // That means that this method could potentially be called before the listener is set and
      // we should check if it's null. In the case that it is null, assert that the query is empty
      // because the listener must be notified of non-empty queries.
      if (listener != null) {
        listener.onSearchQueryUpdated(s.toString());
      } else {
        Assert.checkArgument(TextUtils.isEmpty(s.toString()));
      }
    }
  }
}
