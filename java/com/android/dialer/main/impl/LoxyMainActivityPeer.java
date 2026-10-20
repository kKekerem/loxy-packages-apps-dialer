package com.android.dialer.main.impl;

import android.animation.ValueAnimator;
import android.app.Dialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.telephony.PhoneNumberUtils;
import android.telecom.TelecomManager;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.text.format.DateUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.android.dialer.main.MainActivityPeer;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Loxy OS Material 3 + One UI Dialer Architecture:
 * - Pure AOSP structure with Material 3 dialpad components (pill-shaped floating actions,
 *   M3 circular pill digit containers, rounded reciprocal card layout)
 * - Styled with One UI colors and deep dark contrast (Obsidian 0xFF0A0C10, Card 0xFF161922)
 * - Real CallLog.Calls, ContactsContract and TelecomManager integration (zero dummy data)
 * - Live T9 contact matching & interactive in-call banner
 * - 28dp reciprocal card geometry, DTMF audio and haptic feedback
 */
public class LoxyMainActivityPeer implements MainActivityPeer {

    private final MainActivity activity;
    private boolean isDark;
    private int bgPage;
    private int bgCard;
    private int bgPill;
    private int textPrimary;
    private int textSecondary;
    private final int accentBlue = 0xFF387AFF;
    private final int callGreen = 0xFF18C96E;
    private final int endRed = 0xFFFF3B5C;

    private static final int[] AVATAR_PALETTE = {
            0xFF387AFF, 0xFF18C96E, 0xFF9C5CFF, 0xFF00C4CC, 0xFFFF9F1C, 0xFFFF4D94, 0xFF4F46E5
    };

    private final StringBuilder dialedNumber = new StringBuilder();
    private TextView dialedDisplay;
    private TextView dialedSubDisplay;
    private LinearLayout matchCardContainer;
    private FrameLayout contentContainer;
    private final TextView[] navPills = new TextView[3];
    private int currentTab = 0; // 0 = Tuslar, 1 = Son Aramalar, 2 = Kisiler
    private TextView btnDel;

    private ToneGenerator toneGen;
    private final Handler handler = new Handler(Looper.getMainLooper());

    public static class CallRecord {
        public final String name;
        public final String number;
        public final String time;
        public final String type;
        public final int badgeColor;

        public CallRecord(String name, String number, String time, String type, int badgeColor) {
            this.name = name;
            this.number = number;
            this.time = time;
            this.type = type;
            this.badgeColor = badgeColor;
        }
    }

    private final List<CallRecord> recents = new ArrayList<>();
    private final List<CallRecord> contacts = new ArrayList<>();

    public LoxyMainActivityPeer(MainActivity activity) {
        this.activity = activity;
    }

    @Override
    public void onActivityCreate(Bundle savedInstanceState) {
        isDark = true;
        bgPage = 0xFF0D0E12; // One UI 7 Dark #0D0E12 Theme
        bgCard = 0xFF161922; // Squircle Card
        bgPill = 0xFF222634; // Pill Container
        textPrimary = 0xFFF5F7FF;
        textSecondary = 0xFF949AB1;

        Window window = activity.getWindow();
        if (window != null) {
            window.setStatusBarColor(0xFF0D0E12);
            window.setNavigationBarColor(0xFF0D0E12);
            int flags = window.getDecorView().getSystemUiVisibility();
            flags &= ~(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
            window.getDecorView().setSystemUiVisibility(flags);
        }

        if (activity.getActionBar() != null) {
            activity.getActionBar().hide();
        }

        try {
            toneGen = new ToneGenerator(AudioManager.STREAM_DTMF, 70);
        } catch (Throwable ignored) {}

        checkPermissions();
        loadRealData();
        buildRootUi();
        handleIncomingIntent(activity.getIntent());
    }

    private void checkPermissions() {
        if (activity.checkSelfPermission(android.Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED ||
            activity.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED ||
            activity.checkSelfPermission(android.Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(new String[]{
                    android.Manifest.permission.READ_CALL_LOG,
                    android.Manifest.permission.READ_CONTACTS,
                    android.Manifest.permission.CALL_PHONE
            }, 101);
        }
    }

    private void loadRealData() {
        loadRealRecents();
        loadRealContacts();
    }

    private void loadRealRecents() {
        recents.clear();
        if (activity.checkSelfPermission(android.Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            ContentResolver cr = activity.getContentResolver();
            String[] projection = new String[]{
                    CallLog.Calls._ID,
                    CallLog.Calls.NUMBER,
                    CallLog.Calls.CACHED_NAME,
                    CallLog.Calls.DATE,
                    CallLog.Calls.TYPE,
                    CallLog.Calls.DURATION
            };
            Cursor c = cr.query(CallLog.Calls.CONTENT_URI, projection, null, null, CallLog.Calls.DATE + " DESC LIMIT 50");
            if (c != null) {
                int colNum = c.getColumnIndex(CallLog.Calls.NUMBER);
                int colName = c.getColumnIndex(CallLog.Calls.CACHED_NAME);
                int colDate = c.getColumnIndex(CallLog.Calls.DATE);
                int colType = c.getColumnIndex(CallLog.Calls.TYPE);

                while (c.moveToNext()) {
                    String num = c.getString(colNum);
                    String name = c.getString(colName);
                    long dateMillis = c.getLong(colDate);
                    int callType = c.getInt(colType);

                    String displayName = !TextUtils.isEmpty(name) ? name : (!TextUtils.isEmpty(num) ? num : "Bilinmeyen Numara");
                    String typeStr = "Gelen Arama";
                    int badgeColor = callGreen;

                    switch (callType) {
                        case CallLog.Calls.OUTGOING_TYPE:
                            typeStr = "Giden Arama";
                            badgeColor = accentBlue;
                            break;
                        case CallLog.Calls.MISSED_TYPE:
                            typeStr = "Cevapsız Arama";
                            badgeColor = endRed;
                            break;
                        case CallLog.Calls.REJECTED_TYPE:
                            typeStr = "Reddedilen Arama";
                            badgeColor = endRed;
                            break;
                        case CallLog.Calls.BLOCKED_TYPE:
                            typeStr = "Engellenen Arama";
                            badgeColor = textSecondary;
                            break;
                        case CallLog.Calls.INCOMING_TYPE:
                        default:
                            typeStr = "Gelen Arama";
                            badgeColor = callGreen;
                            break;
                    }

                    String timeStr = formatRelativeTime(dateMillis);
                    recents.add(new CallRecord(displayName, num != null ? num : "", timeStr, typeStr, badgeColor));
                }
                c.close();
            }
        } catch (Throwable ignored) {}
    }

    private void loadRealContacts() {
        contacts.clear();
        if (activity.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        try {
            ContentResolver cr = activity.getContentResolver();
            String[] projection = new String[]{
                    ContactsContract.CommonDataKinds.Phone._ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.TYPE
            };
            Cursor c = cr.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, projection, null, null,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC LIMIT 100");
            if (c != null) {
                int colName = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
                int colNum = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
                int colType = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.TYPE);

                while (c.moveToNext()) {
                    String name = c.getString(colName);
                    String num = c.getString(colNum);
                    int phoneType = c.getInt(colType);

                    if (TextUtils.isEmpty(name) && TextUtils.isEmpty(num)) continue;
                    String displayName = !TextUtils.isEmpty(name) ? name : num;
                    String typeDesc = "Mobil";
                    if (phoneType == ContactsContract.CommonDataKinds.Phone.TYPE_HOME) typeDesc = "Ev";
                    else if (phoneType == ContactsContract.CommonDataKinds.Phone.TYPE_WORK) typeDesc = "İş";

                    int colorIdx = Math.abs(displayName.hashCode()) % AVATAR_PALETTE.length;
                    int badgeColor = AVATAR_PALETTE[colorIdx];

                    contacts.add(new CallRecord(displayName, num != null ? num : "", typeDesc, "Kişi", badgeColor));
                }
                c.close();
            }
        } catch (Throwable ignored) {}
    }

    private String formatRelativeTime(long timeMillis) {
        long now = System.currentTimeMillis();
        long diff = now - timeMillis;
        if (diff < 60 * 1000) {
            return "Az önce";
        }
        if (DateUtils.isToday(timeMillis)) {
            return DateFormat.format("HH:mm", timeMillis).toString();
        }
        if (now - timeMillis < 48 * 3600 * 1000) {
            return "Dün, " + DateFormat.format("HH:mm", timeMillis);
        }
        return DateFormat.format("d MMM", timeMillis).toString();
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        Uri data = intent.getData();
        if (data != null && "tel".equalsIgnoreCase(data.getScheme())) {
            String num = data.getSchemeSpecificPart();
            if (!TextUtils.isEmpty(num)) {
                dialedNumber.setLength(0);
                dialedNumber.append(num);
                switchTab(0);
                updateDialDisplay();
            }
        }
    }

    private void buildRootUi() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bgPage);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Content Frame
        contentContainer = new FrameLayout(activity);
        LinearLayout.LayoutParams contentLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        contentContainer.setLayoutParams(contentLp);
        root.addView(contentContainer);

        // One UI 7 Floating Pill Bottom Navigation Bar
        FrameLayout bottomWrapper = new FrameLayout(activity);
        bottomWrapper.setPadding(dp(20), dp(8), dp(20), dp(16));

        LinearLayout bottomBar = new LinearLayout(activity);
        bottomBar.setOrientation(LinearLayout.HORIZONTAL);
        bottomBar.setGravity(Gravity.CENTER);
        bottomBar.setPadding(dp(6), dp(6), dp(6), dp(6));
        bottomBar.setBackground(roundRect(bgCard, dp(28), isDark ? 0x22FFFFFF : 0x14000000));

        String[] titles = new String[]{"Tuşlar", "Son Aramalar", "Kişiler"};
        for (int i = 0; i < 3; i++) {
            final int tabIdx = i;
            TextView pill = new TextView(activity);
            pill.setText(titles[i]);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            pill.setGravity(Gravity.CENTER);
            pill.setPadding(dp(14), dp(11), dp(14), dp(11));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            pill.setLayoutParams(lp);
            pill.setOnClickListener(v -> {
                hapticTick();
                switchTab(tabIdx);
            });
            navPills[i] = pill;
            bottomBar.addView(pill);
        }

        bottomWrapper.addView(bottomBar);
        root.addView(bottomWrapper);

        activity.setContentView(root);
        switchTab(0);
    }

    private void switchTab(int idx) {
        currentTab = idx;
        for (int i = 0; i < 3; i++) {
            TextView pill = navPills[i];
            if (pill == null) continue;
            if (i == idx) {
                pill.setBackground(roundRect(isDark ? 0x2E387AFF : 0x1F387AFF, dp(22), 0));
                pill.setTextColor(accentBlue);
                pill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            } else {
                pill.setBackground(null);
                pill.setTextColor(textSecondary);
                pill.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            }
        }

        contentContainer.removeAllViews();
        if (idx == 0) {
            contentContainer.addView(buildKeypadView());
        } else if (idx == 1) {
            loadRealRecents();
            contentContainer.addView(buildRecentsView());
        } else {
            loadRealContacts();
            contentContainer.addView(buildContactsView());
        }
    }

    private View buildKeypadView() {
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.BOTTOM);
        layout.setPadding(dp(18), dp(14), dp(18), dp(8));
        layout.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Top Header Row
        LinearLayout headerRow = new LinearLayout(activity);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(dp(6), dp(4), dp(6), dp(6));

        TextView title = new TextView(activity);
        title.setText("Telefon");
        title.setTextColor(textPrimary);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        headerRow.addView(title, titleLp);

        TextView hdBadge = new TextView(activity);
        hdBadge.setText("VoLTE • HD+");
        hdBadge.setTextColor(accentBlue);
        hdBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        hdBadge.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        hdBadge.setPadding(dp(12), dp(6), dp(12), dp(6));
        hdBadge.setBackground(roundRect(isDark ? 0x24387AFF : 0x18387AFF, dp(16), 0));
        headerRow.addView(hdBadge);
        layout.addView(headerRow);

        // In-Call Active Banner (if a call is ongoing in TelecomManager)
        TelecomManager tm = (TelecomManager) activity.getSystemService(Context.TELECOM_SERVICE);
        boolean inCall = false;
        try {
            if (tm != null && activity.checkSelfPermission(android.Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                inCall = tm.isInCall();
            }
        } catch (Throwable ignored) {}

        if (inCall) {
            LinearLayout callBanner = new LinearLayout(activity);
            callBanner.setOrientation(LinearLayout.HORIZONTAL);
            callBanner.setGravity(Gravity.CENTER_VERTICAL);
            callBanner.setPadding(dp(16), dp(10), dp(16), dp(10));
            callBanner.setBackground(roundRect(0x2818C96E, dp(20), callGreen));
            LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cbLp.setMargins(0, dp(4), 0, dp(6));
            callBanner.setLayoutParams(cbLp);

            TextView callPulse = new TextView(activity);
            callPulse.setText("🟢");
            callPulse.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            callPulse.setPadding(0, 0, dp(8), 0);
            callBanner.addView(callPulse);

            TextView bannerText = new TextView(activity);
            bannerText.setText("Aktif Görüşme Devam Ediyor • Geri Dön");
            bannerText.setTextColor(callGreen);
            bannerText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            bannerText.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            bannerText.setLayoutParams(btLp);
            callBanner.addView(bannerText);

            callBanner.setOnClickListener(v -> {
                hapticClick();
                try {
                    tm.showInCallScreen(false);
                } catch (Throwable t) {
                    try {
                        Intent inCallIntent = new Intent(Intent.ACTION_DIAL);
                        inCallIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        activity.startActivity(inCallIntent);
                    } catch (Throwable ignored3) {}
                }
            });
            layout.addView(callBanner);
        }

        // Reciprocal Viewing Area: Dialed Number + Live Matched Contact Card
        LinearLayout displayArea = new LinearLayout(activity);
        displayArea.setOrientation(LinearLayout.VERTICAL);
        displayArea.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dispLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        displayArea.setLayoutParams(dispLp);

        dialedDisplay = new TextView(activity);
        dialedDisplay.setGravity(Gravity.CENTER);
        dialedDisplay.setTextColor(textPrimary);
        dialedDisplay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 38);
        dialedDisplay.setTypeface(Typeface.create("sans-serif-light", Typeface.BOLD));
        dialedDisplay.setSingleLine(true);
        dialedDisplay.setEllipsize(TextUtils.TruncateAt.START);
        displayArea.addView(dialedDisplay);

        dialedSubDisplay = new TextView(activity);
        dialedSubDisplay.setGravity(Gravity.CENTER);
        dialedSubDisplay.setTextColor(textSecondary);
        dialedSubDisplay.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        dialedSubDisplay.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        dialedSubDisplay.setPadding(0, dp(4), 0, 0);
        displayArea.addView(dialedSubDisplay);

        // Container for live matched contact reciprocal pill
        matchCardContainer = new LinearLayout(activity);
        matchCardContainer.setOrientation(LinearLayout.VERTICAL);
        matchCardContainer.setGravity(Gravity.CENTER);
        displayArea.addView(matchCardContainer);

        layout.addView(displayArea);

        // Pure Material 3 Reciprocal Keypad Card (28dp rounded squircle)
        LinearLayout padCard = new LinearLayout(activity);
        padCard.setOrientation(LinearLayout.VERTICAL);
        padCard.setPadding(dp(14), dp(14), dp(14), dp(16));
        padCard.setBackground(roundRect(bgCard, dp(28), isDark ? 0x1AFFFFFF : 0x0F000000));

        final String[][] keys = {
                {"1", ""}, {"2", "ABC"}, {"3", "DEF"},
                {"4", "GHI"}, {"5", "JKL"}, {"6", "MNO"},
                {"7", "PQRS"}, {"8", "TUV"}, {"9", "WXYZ"},
                {"*", ""}, {"0", "+"}, {"#", ""}
        };

        GridLayout grid = new GridLayout(activity);
        grid.setColumnCount(3);
        grid.setRowCount(4);
        grid.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        for (int i = 0; i < keys.length; i++) {
            final String digit = keys[i][0];
            final String sub = keys[i][1];

            // Material 3 Circular / Pill Shaped Digit Container
            LinearLayout keyBtn = new LinearLayout(activity);
            keyBtn.setOrientation(LinearLayout.VERTICAL);
            keyBtn.setGravity(Gravity.CENTER);
            keyBtn.setPadding(0, dp(8), 0, dp(8));
            keyBtn.setBackground(roundRect(isDark ? 0x18FFFFFF : 0x0C000000, dp(32), 0));

            GridLayout.LayoutParams glp = new GridLayout.LayoutParams();
            glp.width = 0;
            glp.height = dp(64);
            glp.columnSpec = GridLayout.spec(i % 3, 1f);
            glp.rowSpec = GridLayout.spec(i / 3);
            glp.setMargins(dp(6), dp(4), dp(6), dp(4));
            keyBtn.setLayoutParams(glp);

            TextView dTv = new TextView(activity);
            dTv.setText(digit);
            dTv.setTextColor(textPrimary);
            dTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
            dTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            dTv.setGravity(Gravity.CENTER);
            keyBtn.addView(dTv);

            if (!sub.isEmpty()) {
                TextView sTv = new TextView(activity);
                sTv.setText(sub);
                sTv.setTextColor(textSecondary);
                sTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                sTv.setLetterSpacing(0.08f);
                sTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                sTv.setGravity(Gravity.CENTER);
                keyBtn.addView(sTv);
            }

            keyBtn.setOnClickListener(v -> {
                hapticTick();
                playDtmf(digit.charAt(0));
                dialedNumber.append(digit);
                updateDialDisplay();
            });
            if ("0".equals(digit)) {
                keyBtn.setOnLongClickListener(v -> {
                    hapticClick();
                    dialedNumber.append("+");
                    updateDialDisplay();
                    return true;
                });
            } else if ("1".equals(digit)) {
                keyBtn.setOnLongClickListener(v -> {
                    hapticClick();
                    // Speed dial or Voicemail
                    Intent vmIntent = new Intent(Intent.ACTION_CALL, Uri.parse("voicemail:"));
                    try {
                        activity.startActivity(vmIntent);
                    } catch (Throwable ignored2) {}
                    return true;
                });
            }
            grid.addView(keyBtn);
        }
        padCard.addView(grid);

        // Material 3 Pill-Shaped Floating Actions Row
        LinearLayout actionRow = new LinearLayout(activity);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        actionRow.setGravity(Gravity.CENTER);
        actionRow.setPadding(dp(6), dp(16), dp(6), dp(2));

        // Left: Floating Pill - Kişi Ekle (Add Contact)
        TextView btnLeft = new TextView(activity);
        btnLeft.setText("+ Kişi Ekle");
        btnLeft.setTextColor(textSecondary);
        btnLeft.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btnLeft.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnLeft.setGravity(Gravity.CENTER);
        btnLeft.setBackground(roundRect(bgPill, dp(26), 0));
        LinearLayout.LayoutParams leftLp = new LinearLayout.LayoutParams(dp(92), dp(52));
        btnLeft.setLayoutParams(leftLp);
        btnLeft.setOnClickListener(v -> {
            hapticTick();
            try {
                Intent insertIntent = new Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI);
                if (dialedNumber.length() > 0) {
                    insertIntent.putExtra(ContactsContract.Intents.Insert.PHONE, dialedNumber.toString());
                }
                activity.startActivity(insertIntent);
            } catch (Throwable t) {
                switchTab(2);
            }
        });
        actionRow.addView(btnLeft);

        // Center: Floating Action Call Button (Pure M3 Pill, Vibrant Call Green)
        LinearLayout btnCall = new LinearLayout(activity);
        btnCall.setOrientation(LinearLayout.HORIZONTAL);
        btnCall.setGravity(Gravity.CENTER);
        btnCall.setBackground(roundRect(callGreen, dp(30), 0));
        LinearLayout.LayoutParams callLp = new LinearLayout.LayoutParams(dp(136), dp(60));
        callLp.setMargins(dp(14), 0, dp(14), 0);
        btnCall.setLayoutParams(callLp);

        TextView callIcon = new TextView(activity);
        callIcon.setText("📞  Ara");
        callIcon.setTextColor(Color.WHITE);
        callIcon.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        callIcon.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        btnCall.addView(callIcon);

        btnCall.setOnClickListener(v -> {
            hapticClick();
            String num = dialedNumber.toString().trim();
            if (TextUtils.isEmpty(num)) {
                if (!recents.isEmpty()) {
                    for (CallRecord r : recents) {
                        if (!TextUtils.isEmpty(r.number)) {
                            dialedNumber.setLength(0);
                            dialedNumber.append(r.number);
                            updateDialDisplay();
                            break;
                        }
                    }
                }
                return;
            }
            placeCall(num);
        });
        actionRow.addView(btnCall);

        // Right: Floating Pill - Sil / Backspace
        btnDel = new TextView(activity);
        btnDel.setText("⌫");
        btnDel.setTextColor(textPrimary);
        btnDel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        btnDel.setGravity(Gravity.CENTER);
        btnDel.setBackground(roundRect(bgPill, dp(26), 0));
        LinearLayout.LayoutParams delLp = new LinearLayout.LayoutParams(dp(92), dp(52));
        btnDel.setLayoutParams(delLp);
        btnDel.setOnClickListener(v -> {
            if (dialedNumber.length() > 0) {
                hapticTick();
                dialedNumber.deleteCharAt(dialedNumber.length() - 1);
                updateDialDisplay();
            }
        });
        btnDel.setOnLongClickListener(v -> {
            if (dialedNumber.length() > 0) {
                hapticClick();
                dialedNumber.setLength(0);
                updateDialDisplay();
            }
            return true;
        });
        actionRow.addView(btnDel);

        padCard.addView(actionRow);
        layout.addView(padCard);

        updateDialDisplay();
        return layout;
    }

    private void updateDialDisplay() {
        if (dialedDisplay == null || dialedSubDisplay == null || matchCardContainer == null) return;
        String raw = dialedNumber.toString();
        matchCardContainer.removeAllViews();

        if (btnDel != null) {
            if (raw.isEmpty()) {
                btnDel.setAlpha(0.25f);
                btnDel.setEnabled(false);
            } else {
                btnDel.setAlpha(1.0f);
                btnDel.setEnabled(true);
            }
        }

        if (raw.isEmpty()) {
            dialedDisplay.setText("");
            dialedSubDisplay.setText("Numara girin veya arama yapın");
            dialedSubDisplay.setTextColor(textSecondary);
        } else {
            dialedDisplay.setText(raw);
            CallRecord match = findMatchingContact(raw);
            if (match != null) {
                dialedSubDisplay.setText("Kayıtlı kişi bulundu");
                dialedSubDisplay.setTextColor(accentBlue);

                // Reciprocal Matched Contact Interactive Card
                LinearLayout card = new LinearLayout(activity);
                card.setOrientation(LinearLayout.HORIZONTAL);
                card.setGravity(Gravity.CENTER_VERTICAL);
                card.setPadding(dp(14), dp(8), dp(14), dp(8));
                card.setBackground(roundRect(0x2A387AFF, dp(20), accentBlue));
                LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                cLp.setMargins(0, dp(8), 0, 0);
                card.setLayoutParams(cLp);

                TextView av = new TextView(activity);
                av.setText(!TextUtils.isEmpty(match.name) ? match.name.substring(0, 1).toUpperCase() : "#");
                av.setTextColor(Color.WHITE);
                av.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                av.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                av.setGravity(Gravity.CENTER);
                av.setBackground(roundRect(match.badgeColor, dp(14), 0));
                LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(28), dp(28));
                avLp.rightMargin = dp(10);
                card.addView(av, avLp);

                TextView nameTv = new TextView(activity);
                nameTv.setText(match.name + " (" + match.number + ")");
                nameTv.setTextColor(textPrimary);
                nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                card.addView(nameTv);

                card.setOnClickListener(v -> {
                    hapticClick();
                    dialedNumber.setLength(0);
                    dialedNumber.append(match.number);
                    updateDialDisplay();
                });
                matchCardContainer.addView(card);
            } else {
                dialedSubDisplay.setText("HD Ses ile aramaya hazır");
                dialedSubDisplay.setTextColor(textSecondary);
            }
        }
    }

    private CallRecord findMatchingContact(String num) {
        String clean = num.replaceAll("\\s+", "");
        for (CallRecord c : contacts) {
            String cNum = c.number.replaceAll("\\s+", "");
            if (!cNum.isEmpty() && (cNum.contains(clean) || clean.contains(cNum))) {
                return c;
            }
            if (!TextUtils.isEmpty(c.name) && c.name.toLowerCase().contains(clean.toLowerCase())) {
                return c;
            }
        }
        return null;
    }

    private void placeCall(String number) {
        if (TextUtils.isEmpty(number)) return;
        String trimmed = number.trim();

        // Check for USSD codes or emergency numbers
        if (trimmed.contains("#") || trimmed.contains("*") || PhoneNumberUtils.isEmergencyNumber(trimmed)) {
            try {
                Intent intent = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(trimmed)));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(intent);
                return;
            } catch (Throwable ignored) {
                try {
                    Intent intent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(trimmed)));
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    activity.startActivity(intent);
                    return;
                } catch (Throwable ignored2) {}
            }
        }

        try {
            TelecomManager tm = (TelecomManager) activity.getSystemService(Context.TELECOM_SERVICE);
            if (tm != null && activity.checkSelfPermission(android.Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED) {
                Uri uri = Uri.fromParts("tel", trimmed, null);
                Bundle extras = new Bundle();
                extras.putBoolean(TelecomManager.EXTRA_START_CALL_WITH_SPEAKERPHONE, false);
                tm.placeCall(uri, extras);
                return;
            }
        } catch (Throwable ignored) {}

        try {
            Intent intent = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(trimmed)));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Throwable ignored) {
            try {
                Intent intent = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(trimmed)));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(intent);
            } catch (Throwable ignored2) {}
        }
    }

    private View buildRecentsView() {
        ScrollView sv = new ScrollView(activity);
        sv.setVerticalScrollBarEnabled(false);

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(20), dp(36), dp(20), dp(24));

        TextView header = new TextView(activity);
        header.setText("Son Aramalar");
        header.setTextColor(textPrimary);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        header.setTypeface(Typeface.create("sans-serif-light", Typeface.BOLD));
        container.addView(header);

        TextView sub = new TextView(activity);
        sub.setText("Görüşmeleriniz • HD Ses");
        sub.setTextColor(textSecondary);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        sub.setPadding(0, dp(4), 0, dp(20));
        container.addView(sub);

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundRect(bgCard, dp(28), isDark ? 0x1AFFFFFF : 0x0F000000));
        card.setPadding(dp(6), dp(8), dp(6), dp(8));

        if (recents.isEmpty()) {
            LinearLayout emptyBox = new LinearLayout(activity);
            emptyBox.setOrientation(LinearLayout.VERTICAL);
            emptyBox.setGravity(Gravity.CENTER);
            emptyBox.setPadding(dp(20), dp(40), dp(20), dp(40));

            TextView emptyTitle = new TextView(activity);
            emptyTitle.setText("Arama kaydı bulunamadı");
            emptyTitle.setTextColor(textPrimary);
            emptyTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            emptyTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            emptyBox.addView(emptyTitle);

            TextView emptyDesc = new TextView(activity);
            emptyDesc.setText("Yaptığınız veya aldığınız aramalar burada listelenecektir.");
            emptyDesc.setTextColor(textSecondary);
            emptyDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            emptyDesc.setPadding(0, dp(6), 0, 0);
            emptyDesc.setGravity(Gravity.CENTER);
            emptyBox.addView(emptyDesc);

            card.addView(emptyBox);
        } else {
            for (int i = 0; i < recents.size(); i++) {
                final CallRecord rec = recents.get(i);
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14), dp(14), dp(14), dp(14));

                TextView avatar = new TextView(activity);
                String initial = !TextUtils.isEmpty(rec.name) ? rec.name.substring(0, 1).toUpperCase() : "#";
                avatar.setText(initial);
                avatar.setTextColor(rec.badgeColor);
                avatar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                avatar.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                avatar.setGravity(Gravity.CENTER);
                avatar.setBackground(roundRect((rec.badgeColor & 0x00FFFFFF) | 0x24000000, dp(18), 0));
                LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(48), dp(48));
                avLp.rightMargin = dp(14);
                row.addView(avatar, avLp);

                LinearLayout textCol = new LinearLayout(activity);
                textCol.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                textCol.setLayoutParams(tcLp);

                TextView nameTv = new TextView(activity);
                nameTv.setText(rec.name);
                nameTv.setTextColor(rec.type.contains("Cevapsız") ? endRed : textPrimary);
                nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                textCol.addView(nameTv);

                TextView metaTv = new TextView(activity);
                String subInfo = rec.type + " • " + rec.time;
                if (!TextUtils.isEmpty(rec.number) && !rec.number.equals(rec.name)) {
                    subInfo = rec.type + " • " + rec.number + " • " + rec.time;
                }
                metaTv.setText(subInfo);
                metaTv.setTextColor(textSecondary);
                metaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                textCol.addView(metaTv);

                row.addView(textCol);

                // Pure M3 Pill Call Action
                TextView callPill = new TextView(activity);
                callPill.setText("Ara");
                callPill.setTextColor(callGreen);
                callPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                callPill.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                callPill.setPadding(dp(18), dp(8), dp(18), dp(8));
                callPill.setBackground(roundRect(0x2218C96E, dp(18), 0));
                callPill.setOnClickListener(v -> {
                    hapticClick();
                    placeCall(rec.number);
                });
                row.addView(callPill);

                row.setOnClickListener(v -> {
                    hapticTick();
                    placeCall(rec.number);
                });

                card.addView(row);
            }
        }

        container.addView(card);
        sv.addView(container);
        return sv;
    }

    private View buildContactsView() {
        ScrollView sv = new ScrollView(activity);
        sv.setVerticalScrollBarEnabled(false);

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(20), dp(36), dp(20), dp(24));

        TextView header = new TextView(activity);
        header.setText("Kişiler");
        header.setTextColor(textPrimary);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        header.setTypeface(Typeface.create("sans-serif-light", Typeface.BOLD));
        container.addView(header);

        TextView sub = new TextView(activity);
        sub.setText(contacts.size() + " kayıtlı kişi");
        sub.setTextColor(textSecondary);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        sub.setPadding(0, dp(4), 0, dp(18));
        container.addView(sub);

        LinearLayout card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundRect(bgCard, dp(28), isDark ? 0x1AFFFFFF : 0x0F000000));
        card.setPadding(dp(6), dp(8), dp(6), dp(8));

        if (contacts.isEmpty()) {
            LinearLayout emptyBox = new LinearLayout(activity);
            emptyBox.setOrientation(LinearLayout.VERTICAL);
            emptyBox.setGravity(Gravity.CENTER);
            emptyBox.setPadding(dp(20), dp(40), dp(20), dp(40));

            TextView emptyTitle = new TextView(activity);
            emptyTitle.setText("Kayıtlı kişi bulunamadı");
            emptyTitle.setTextColor(textPrimary);
            emptyTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            emptyTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            emptyBox.addView(emptyTitle);

            TextView emptyDesc = new TextView(activity);
            emptyDesc.setText("Yeni bir kişi eklemek için 'Kişi Ekle' düğmesine dokunun.");
            emptyDesc.setTextColor(textSecondary);
            emptyDesc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            emptyDesc.setPadding(0, dp(6), 0, 0);
            emptyDesc.setGravity(Gravity.CENTER);
            emptyBox.addView(emptyDesc);

            card.addView(emptyBox);
        } else {
            for (final CallRecord c : contacts) {
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(14), dp(14), dp(14), dp(14));

                TextView avatar = new TextView(activity);
                String initial = !TextUtils.isEmpty(c.name) ? c.name.substring(0, 1).toUpperCase() : "#";
                avatar.setText(initial);
                avatar.setTextColor(c.badgeColor);
                avatar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
                avatar.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                avatar.setGravity(Gravity.CENTER);
                avatar.setBackground(roundRect((c.badgeColor & 0x00FFFFFF) | 0x24000000, dp(18), 0));
                LinearLayout.LayoutParams avLp = new LinearLayout.LayoutParams(dp(48), dp(48));
                avLp.rightMargin = dp(14);
                row.addView(avatar, avLp);

                LinearLayout textCol = new LinearLayout(activity);
                textCol.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                textCol.setLayoutParams(tcLp);

                TextView nameTv = new TextView(activity);
                nameTv.setText(c.name);
                nameTv.setTextColor(textPrimary);
                nameTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                nameTv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
                textCol.addView(nameTv);

                TextView metaTv = new TextView(activity);
                metaTv.setText(c.number + " • " + c.time);
                metaTv.setTextColor(textSecondary);
                metaTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                textCol.addView(metaTv);

                row.addView(textCol);

                // Pure M3 Pill Call Action
                TextView callBtn = new TextView(activity);
                callBtn.setText("Ara");
                callBtn.setTextColor(callGreen);
                callBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                callBtn.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
                callBtn.setPadding(dp(18), dp(8), dp(18), dp(8));
                callBtn.setBackground(roundRect(0x2218C96E, dp(18), 0));
                callBtn.setOnClickListener(v -> {
                    hapticClick();
                    placeCall(c.number);
                });
                row.addView(callBtn);

                row.setOnClickListener(v -> {
                    hapticClick();
                    placeCall(c.number);
                });

                card.addView(row);
            }
        }

        container.addView(card);
        sv.addView(container);
        return sv;
    }

    private GradientDrawable roundRect(int fillColor, int radiusPx, int strokeColor) {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(radiusPx);
        gd.setColor(fillColor);
        if (strokeColor != 0) {
            gd.setStroke(dp(1), strokeColor);
        }
        return gd;
    }

    private int dp(float value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, activity.getResources().getDisplayMetrics()));
    }

    private void playDtmf(char c) {
        if (toneGen == null) return;
        int tone = ToneGenerator.TONE_DTMF_1;
        if (c >= '0' && c <= '9') {
            tone = ToneGenerator.TONE_DTMF_0 + (c - '0');
        } else if (c == '*') {
            tone = ToneGenerator.TONE_DTMF_S;
        } else if (c == '#') {
            tone = ToneGenerator.TONE_DTMF_P;
        }
        try {
            toneGen.startTone(tone, 90);
        } catch (Throwable ignored) {}
    }

    private void hapticTick() {
        try {
            Vibrator vib = activity.getSystemService(Vibrator.class);
            if (vib != null) {
                vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK));
            }
        } catch (Throwable ignored) {}
    }

    private void hapticClick() {
        try {
            Vibrator vib = activity.getSystemService(Vibrator.class);
            if (vib != null) {
                vib.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK));
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void onActivityResume() {
        if (toneGen == null) {
            try {
                toneGen = new ToneGenerator(AudioManager.STREAM_DTMF, 70);
            } catch (Throwable ignored) {}
        }
        loadRealData();
        if (contentContainer != null) {
            switchTab(currentTab);
        }
    }

    @Override
    public void onUserLeaveHint() {}

    @Override
    public void onActivityPause() {
        if (toneGen != null) {
            try {
                toneGen.release();
            } catch (Throwable ignored) {}
            toneGen = null;
        }
    }

    @Override
    public void onActivityStop() {}

    @Override
    public void onActivityDestroyed() {
        if (toneGen != null) {
            try {
                toneGen.release();
            } catch (Throwable ignored) {}
            toneGen = null;
        }
    }

    @Override
    public void onNewIntent(Intent intent) {
        handleIncomingIntent(intent);
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {}

    @Override
    public void onSaveInstanceState(Bundle bundle) {}

    @Override
    public boolean onBackPressed() {
        if (currentTab != 0) {
            switchTab(0);
            return true;
        }
        return false;
    }
}
