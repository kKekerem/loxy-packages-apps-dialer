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

package com.android.dialer.main.impl.bottomnav;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MenuItem;
import androidx.annotation.IdRes;
import androidx.annotation.IntDef;
import androidx.annotation.Nullable;
import com.android.dialer.common.Assert;
import com.android.dialer.common.LogUtil;
import com.android.dialer.logging.DialerImpression;
import com.android.dialer.logging.Logger;
import com.google.android.material.badge.BadgeDrawable;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.util.ArrayList;
import java.util.List;

/**
 * Dialer Bottom Nav Bar for {@link MainActivity}.
 *
 * <p>Loxy: this is the Material 3 navigation bar ({@link BottomNavigationView}); unread counts
 * use Material {@link BadgeDrawable} badges. The public API is unchanged.
 */
public final class BottomNavBar extends BottomNavigationView {

  /** Index for each tab in the bottom nav. */
  @Retention(RetentionPolicy.SOURCE)
  @IntDef({
    TabIndex.SPEED_DIAL,
    TabIndex.CALL_LOG,
    TabIndex.CONTACTS,
    TabIndex.VOICEMAIL,
  })
  public @interface TabIndex {
    int SPEED_DIAL = 0;
    int CALL_LOG = 1;
    int CONTACTS = 2;
    int VOICEMAIL = 3;
  }

  private final List<OnBottomNavTabSelectedListener> listeners = new ArrayList<>();

  private @TabIndex int selectedTab;
  /** True while the selection is changed from code, so it is not logged as a user tap. */
  private boolean selectingFromCode;

  public BottomNavBar(Context context, @Nullable AttributeSet attrs) {
    super(context, attrs);
  }

  @Override
  protected void onFinishInflate() {
    super.onFinishInflate();
    setOnItemSelectedListener(
        item -> {
          @TabIndex int tab = tabForItem(item);
          if (!selectingFromCode) {
            logTabSwitch(tab);
            selectedTab = tab;
            updateListeners(selectedTab);
          }
          return true;
        });
    setOnItemReselectedListener(item -> updateListeners(tabForItem(item)));
  }

  private void logTabSwitch(@TabIndex int tab) {
    if (tab == selectedTab) {
      return;
    }
    DialerImpression.Type type;
    switch (tab) {
      case TabIndex.SPEED_DIAL:
        type = DialerImpression.Type.MAIN_SWITCH_TAB_TO_FAVORITE;
        break;
      case TabIndex.CALL_LOG:
        type = DialerImpression.Type.MAIN_SWITCH_TAB_TO_CALL_LOG;
        break;
      case TabIndex.CONTACTS:
        type = DialerImpression.Type.MAIN_SWITCH_TAB_TO_CONTACTS;
        break;
      case TabIndex.VOICEMAIL:
        type = DialerImpression.Type.MAIN_SWITCH_TAB_TO_VOICEMAIL;
        break;
      default:
        return;
    }
    Logger.get(getContext()).logImpression(type);
  }

  /**
   * Select tab for uesr and non-user click.
   *
   * @param tab {@link TabIndex}
   */
  public void selectTab(@TabIndex int tab) {
    @IdRes int itemId = itemIdForTab(tab);
    selectedTab = tab;
    selectingFromCode = true;
    try {
      setSelectedItemId(itemId);
    } finally {
      selectingFromCode = false;
    }
    updateListeners(selectedTab);
  }

  /**
   * Displays or hides the voicemail tab.
   *
   * <p>In the event that the voicemail tab was earlier visible but is now no longer visible, we
   * move to the speed dial tab.
   *
   * @param showTab whether to hide or show the voicemail
   */
  public void showVoicemail(boolean showTab) {
    LogUtil.i("OldMainActivityPeer.showVoicemail", "showing Tab:%b", showTab);
    MenuItem voicemail = getMenu().findItem(R.id.voicemail_tab);
    boolean wasVisible = voicemail.isVisible();
    voicemail.setVisible(showTab);

    if (wasVisible && !showTab && getSelectedTab() == TabIndex.VOICEMAIL) {
      LogUtil.i("OldMainActivityPeer.showVoicemail", "hid VM tab and moved to speed dial tab");
      selectTab(TabIndex.SPEED_DIAL);
    }
  }

  public void setNotificationCount(@TabIndex int tab, int count) {
    @IdRes int itemId = itemIdForTab(tab);
    if (count <= 0) {
      removeBadge(itemId);
      return;
    }
    BadgeDrawable badge = getOrCreateBadge(itemId);
    badge.setNumber(count);
    badge.setVisible(true);
  }

  public void addOnTabSelectedListener(OnBottomNavTabSelectedListener listener) {
    listeners.add(listener);
  }

  private void updateListeners(@TabIndex int tabIndex) {
    for (OnBottomNavTabSelectedListener listener : listeners) {
      switch (tabIndex) {
        case TabIndex.SPEED_DIAL:
          listener.onSpeedDialSelected();
          break;
        case TabIndex.CALL_LOG:
          listener.onCallLogSelected();
          break;
        case TabIndex.CONTACTS:
          listener.onContactsSelected();
          break;
        case TabIndex.VOICEMAIL:
          listener.onVoicemailSelected();
          break;
        default:
          throw Assert.createIllegalStateFailException("Invalid tab: " + tabIndex);
      }
    }
  }

  @TabIndex
  public int getSelectedTab() {
    return selectedTab;
  }

  @IdRes
  private static int itemIdForTab(@TabIndex int tab) {
    switch (tab) {
      case TabIndex.SPEED_DIAL:
        return R.id.speed_dial_tab;
      case TabIndex.CALL_LOG:
        return R.id.call_log_tab;
      case TabIndex.CONTACTS:
        return R.id.contacts_tab;
      case TabIndex.VOICEMAIL:
        return R.id.voicemail_tab;
      default:
        throw new IllegalStateException("Invalid tab: " + tab);
    }
  }

  @TabIndex
  private static int tabForItem(MenuItem item) {
    int id = item.getItemId();
    if (id == R.id.speed_dial_tab) {
      return TabIndex.SPEED_DIAL;
    } else if (id == R.id.call_log_tab) {
      return TabIndex.CALL_LOG;
    } else if (id == R.id.contacts_tab) {
      return TabIndex.CONTACTS;
    } else if (id == R.id.voicemail_tab) {
      return TabIndex.VOICEMAIL;
    }
    throw new IllegalStateException("Invalid tab item: " + item);
  }

  /** Listener for bottom nav tab's on click events. */
  public interface OnBottomNavTabSelectedListener {

    /** Speed dial tab was clicked. */
    void onSpeedDialSelected();

    /** Call Log tab was clicked. */
    void onCallLogSelected();

    /** Contacts tab was clicked. */
    void onContactsSelected();

    /** Voicemail tab was clicked. */
    void onVoicemailSelected();
  }
}
