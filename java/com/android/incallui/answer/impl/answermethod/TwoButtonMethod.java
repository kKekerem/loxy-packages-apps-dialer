/*
 * Copyright (C) 2016 The Android Open Source Project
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

package com.android.incallui.answer.impl.answermethod;

import android.content.res.ColorStateList;
import android.os.Bundle;
import androidx.annotation.FloatRange;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.FloatValueHolder;
import androidx.dynamicanimation.animation.SpringAnimation;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.View.OnClickListener;
import android.view.ViewGroup;
import android.widget.TextView;
import com.android.dialer.animation.LoxySpring;
import com.android.dialer.common.Assert;
import com.android.dialer.common.LogUtil;
import com.android.incallui.answer.impl.answermethod.FlingUpDownTouchHandler.OnProgressChangedListener;
import com.android.incallui.util.AccessibilityUtil;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.color.ColorRoles;
import com.google.android.material.color.MaterialColors;

/**
 * Answer method that shows two buttons for answer/reject.
 *
 * <p>Loxy: this is the default answer method. Both buttons are Material 3 Expressive filled icon
 * buttons: decline in the error role, answer in the call green harmonised with the theme's
 * primary colour (Material custom-colour roles). Exit motion is spring based.
 */
public class TwoButtonMethod extends AnswerMethod implements OnClickListener {

  private static final String STATE_HINT_TEXT = "hintText";
  private static final String STATE_INCOMING_WILL_DISCONNECT = "incomingWillDisconnect";

  private View answerButton;
  private View answerLabel;
  private View declineButton;
  private View declineLabel;
  private TextView hintTextView;
  private boolean incomingWillDisconnect;
  private boolean buttonClicked;
  private CharSequence hintText;
  @Nullable private FlingUpDownTouchHandler touchHandler;

  @Override
  public void onCreate(@Nullable Bundle bundle) {
    super.onCreate(bundle);
    if (bundle != null) {
      incomingWillDisconnect = bundle.getBoolean(STATE_INCOMING_WILL_DISCONNECT);
      hintText = bundle.getCharSequence(STATE_HINT_TEXT);
    }
  }

  @Override
  public void onSaveInstanceState(Bundle bundle) {
    super.onSaveInstanceState(bundle);
    bundle.putBoolean(STATE_INCOMING_WILL_DISCONNECT, incomingWillDisconnect);
    bundle.putCharSequence(STATE_HINT_TEXT, hintText);
  }

  @Nullable
  @Override
  public View onCreateView(
      LayoutInflater layoutInflater, @Nullable ViewGroup viewGroup, @Nullable Bundle bundle) {
    View view = layoutInflater.inflate(R.layout.two_button_method, viewGroup, false);

    hintTextView = (TextView) view.findViewById(R.id.two_button_hint_text);
    updateHintText();

    answerButton = view.findViewById(R.id.two_button_answer_button);
    answerLabel = view.findViewById(R.id.two_button_answer_label);
    declineButton = view.findViewById(R.id.two_button_decline_button);
    declineLabel = view.findViewById(R.id.two_button_decline_label);

    boolean showLabels = getResources().getBoolean(R.bool.two_button_show_button_labels);
    answerLabel.setVisibility(showLabels ? View.VISIBLE : View.GONE);
    declineLabel.setVisibility(showLabels ? View.VISIBLE : View.GONE);

    answerButton.setOnClickListener(this);
    declineButton.setOnClickListener(this);

    // Call green as a Material custom colour: harmonised with the dynamic primary, then turned
    // into accent / on-accent roles for the current light or dark theme.
    if (answerButton instanceof MaterialButton) {
      int green =
          MaterialColors.harmonizeWithPrimary(
              getContext(), getContext().getColor(R.color.dialer_call_green));
      ColorRoles roles = MaterialColors.getColorRoles(getContext(), green);
      MaterialButton answer = (MaterialButton) answerButton;
      answer.setBackgroundTintList(ColorStateList.valueOf(roles.getAccent()));
      answer.setIconTint(ColorStateList.valueOf(roles.getOnAccent()));
      answer.setRippleColor(ColorStateList.valueOf(roles.getOnAccent()));
    }

    if (AccessibilityUtil.isTouchExplorationEnabled(getContext())) {
      /* Falsing already handled by AccessibilityManager */
      touchHandler =
          FlingUpDownTouchHandler.attach(
              view,
              new OnProgressChangedListener() {
                @Override
                public void onProgressChanged(@FloatRange(from = -1f, to = 1f) float progress) {}

                @Override
                public void onTrackingStart() {}

                @Override
                public void onTrackingStopped() {}

                @Override
                public void onMoveReset(boolean showHint) {}

                @Override
                public void onMoveFinish(boolean accept) {
                  if (accept) {
                    answerCall();
                  } else {
                    rejectCall();
                  }
                }

                @Override
                public boolean shouldUseFalsing(@NonNull MotionEvent downEvent) {
                  return false;
                }
              },
              null /* Falsing already handled by AccessibilityManager */);
      touchHandler.setFlingEnabled(false);
    }
    return view;
  }

  @Override
  public void onDestroyView() {
    super.onDestroyView();
    if (touchHandler != null) {
      touchHandler.detach();
      touchHandler = null;
    }
  }

  @Override
  public void setHintText(@Nullable CharSequence hintText) {
    this.hintText = hintText;
    updateHintText();
  }

  @Override
  public void setShowIncomingWillDisconnect(boolean incomingWillDisconnect) {
    this.incomingWillDisconnect = incomingWillDisconnect;
    updateHintText();
  }

  private void updateHintText() {
    if (hintTextView == null) {
      return;
    }
    hintTextView.setVisibility(getActivity().isInMultiWindowMode() ? View.GONE : View.VISIBLE);
    if (!TextUtils.isEmpty(hintText) && !buttonClicked) {
      hintTextView.setText(hintText);
      springAlpha(hintTextView, 1f);
    } else if (incomingWillDisconnect && !buttonClicked) {
      hintTextView.setText(R.string.call_incoming_will_disconnect);
      springAlpha(hintTextView, 1f);
    } else {
      springAlpha(hintTextView, 0f);
    }
  }

  private static void springAlpha(View view, float alpha) {
    LoxySpring.animate(view, DynamicAnimation.ALPHA, alpha, LoxySpring.STIFFNESS, true, null);
  }

  @Override
  public void onClick(View view) {
    if (buttonClicked) {
      // One decision per call: ignore a second tap while the exit spring runs.
      return;
    }
    if (view == answerButton) {
      answerCall();
      LogUtil.v("TwoButtonMethod.onClick", "Call answered");
    } else if (view == declineButton) {
      rejectCall();
      LogUtil.v("TwoButtonMethod.onClick", "two_buttonMethod Call rejected");
    } else {
      Assert.fail("Unknown click from view: " + view);
    }
    buttonClicked = true;
  }

  private void answerCall() {
    finishWithSpring(1f, () -> getParent().answerFromMethod());
  }

  private void rejectCall() {
    finishWithSpring(-1f, () -> getParent().rejectFromMethod());
  }

  /**
   * Springs the answer progress to {@code target} (1 answer, -1 decline) while the controls fold
   * away, then runs {@code onSettled}.
   */
  private void finishWithSpring(float target, Runnable onSettled) {
    SpringAnimation progress = new SpringAnimation(new FloatValueHolder(0f));
    progress.setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE);
    progress.setSpring(LoxySpring.force(target, LoxySpring.STIFFNESS));
    progress.addUpdateListener(
        (animation, value, velocity) ->
            getParent().onAnswerProgressUpdate(Math.max(-1f, Math.min(1f, value))));
    progress.addEndListener(
        (animation, canceled, value, velocity) -> {
          if (!canceled && isAdded()) {
            onSettled.run();
          }
        });
    hideControls();
    progress.start();
  }

  private void hideControls() {
    for (View button : new View[] {answerButton, declineButton}) {
      LoxySpring.scaleTo(button, 0.6f);
      springAlpha(button, 0f);
    }
    springAlpha(answerLabel, 0f);
    springAlpha(declineLabel, 0f);
    springAlpha(hintTextView, 0f);
  }
}
