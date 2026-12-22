package com.keshav.offlineassistant;

import android.app.Activity;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The panel as a real window, so it can appear over the lock screen.
 * Overlay windows are hidden by the keyguard; activities are not.
 */
public class LockPanelActivity extends Activity {

    static volatile LockPanelActivity current;
    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        }
        current = this;

        PantherUi.init(this, true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFF10151F, 0xFF0A0D13, 0xFF080A0E}));
        root.setPadding(dp(20), dp(24), dp(20), dp(24));

        LinearLayout clock = new LinearLayout(this);
        clock.setOrientation(LinearLayout.VERTICAL);
        clock.setGravity(Gravity.CENTER);
        clock.setPadding(0, dp(40), 0, 0);

        TextView time = new TextView(this);
        String hhmm = "9:41";
        String day = "";
        try {
            java.util.Date now = new java.util.Date();
            hhmm = new java.text.SimpleDateFormat("h:mm", java.util.Locale.getDefault())
                    .format(now);
            day = new java.text.SimpleDateFormat("EEEE, d MMMM", java.util.Locale.getDefault())
                    .format(now);
        } catch (Throwable ignored) {
        }
        time.setText(hhmm);
        time.setTextSize(56);
        time.setTextColor(0xFFEDEFF3);
        time.setLetterSpacing(-0.04f);
        time.setGravity(Gravity.CENTER);
        clock.addView(time);

        TextView date = new TextView(this);
        date.setText(day);
        date.setTextSize(12.5f);
        date.setTextColor(0xFF8E8E93);
        date.setGravity(Gravity.CENTER);
        date.setPadding(0, dp(8), 0, 0);
        clock.addView(date);
        root.addView(clock);

        View spacer = new View(this);
        root.addView(spacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(PantherUi.round(0xF2151720, 24, 0x22FFFFFF, 1));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));

        TextView title = new TextView(this);
        title.setText("PANTHER");
        title.setTextColor(0xFF8E8E93);
        title.setTextSize(11);
        title.setLetterSpacing(0.22f);
        card.addView(title);

        status = new TextView(this);
        status.setText("Listening\u2026");
        status.setTextColor(0xFFF2F2F7);
        status.setTextSize(14);
        status.setPadding(0, dp(8), 0, dp(14));
        card.addView(status);

        Button close = new Button(this);
        close.setText("Close");
        close.setAllCaps(false);
        close.setTextSize(13);
        close.setTextColor(0xFFF2F2F7);
        close.setBackground(PantherUi.round(0x14FFFFFF, 14, 0x22FFFFFF, 1));
        close.setStateListAnimator(null);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        card.addView(close, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(card);

        setContentView(root);

        Intent i = new Intent(this, AssistantService.class);
        i.putExtra("listen", true);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
    }

    void setStatus(final String s) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (status != null && s != null) status.setText(s);
            }
        });
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    @Override
    protected void onDestroy() {
        if (current == this) current = null;
        super.onDestroy();
    }
}
