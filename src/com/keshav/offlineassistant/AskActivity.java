package com.keshav.offlineassistant;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A real window for typing, because a floating panel cannot open a keyboard. */
public class AskActivity extends Activity {

    private EditText input;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setBackgroundDrawable(new ColorDrawable(0xB3000000));
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);

        PantherUi.init(this, "dark".equals(getSharedPreferences("panther", MODE_PRIVATE)
                .getString("theme", "dark")));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.BOTTOM);
        int p = dp(10);
        root.setPadding(p, p, p, p);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(PantherUi.sheet(26));
        card.setPadding(dp(18), dp(10), dp(18), dp(20));

        View grab = new View(this);
        grab.setBackground(PantherUi.round(PantherUi.line, 2, 0, 0));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(38), dp(4));
        glp.gravity = Gravity.CENTER_HORIZONTAL;
        glp.bottomMargin = dp(14);
        grab.setLayoutParams(glp);
        card.addView(grab);

        TextView title = PantherUi.t(this, "Ask Panther", 18, PantherUi.text, true);
        title.setLetterSpacing(-0.02f);
        card.addView(title);

        TextView sub = PantherUi.t(this,
                "Type it if the mic isn't handy \u2014 same commands, no voice.",
                12.5f, PantherUi.sub, false);
        sub.setPadding(0, dp(3), 0, 0);
        card.addView(sub);

        LinearLayout row = PantherUi.row(this);
        row.setBackground(PantherUi.round(PantherUi.card2, 16, PantherUi.line, 1));
        row.setPadding(dp(14), dp(6), dp(6), dp(6));
        LinearLayout.LayoutParams rlp = PantherUi.matchWrap();
        rlp.topMargin = dp(16);
        row.setLayoutParams(rlp);

        input = new EditText(this);
        input.setHint("Torch on, battery, why is the sky blue\u2026");
        input.setHintTextColor(PantherUi.faint);
        input.setTextColor(PantherUi.text);
        input.setTextSize(14);
        input.setSingleLine(true);
        input.setBackgroundColor(Color.TRANSPARENT);
        input.setPadding(0, dp(9), 0, dp(9));
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        row.addView(input, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView send = PantherUi.t(this, "Send", 12.5f, Color.WHITE, true);
        send.setGravity(Gravity.CENTER);
        send.setPadding(dp(16), dp(10), dp(16), dp(10));
        send.setBackground(PantherUi.grad(12));
        send.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                send();
            }
        });
        row.addView(send);
        card.addView(row);

        input.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEND
                        || actionId == EditorInfo.IME_ACTION_DONE
                        || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                    send();
                    return true;
                }
                return false;
            }
        });

        PantherUi.Flow chips = new PantherUi.Flow(this);
        chips.setPadding(0, dp(14), 0, 0);
        String[] ex = {"Torch on", "Battery", "Alarm at 6:30 am", "Why is the sky blue"};
        for (int i = 0; i < ex.length; i++) {
            final String phrase = ex[i];
            TextView chip = PantherUi.t(this, phrase, 12, PantherUi.sub, false);
            chip.setPadding(dp(12), dp(8), dp(12), dp(8));
            chip.setBackground(PantherUi.round(Color.TRANSPARENT, 999, PantherUi.line, 1));
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    input.setText(phrase);
                    send();
                }
            });
            chips.addView(chip);
        }
        card.addView(chips, PantherUi.matchWrap());

        root.addView(card);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // swallow, so tapping the card does not close it
            }
        });

        setContentView(root);
        input.requestFocus();
        input.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    InputMethodManager imm =
                            (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                } catch (Throwable ignored) {
                }
            }
        }, 120);
    }

    private void send() {
        String text = input.getText() == null ? "" : input.getText().toString().trim();
        if (text.isEmpty()) {
            finish();
            return;
        }
        Intent i = new Intent(this, AssistantService.class);
        i.putExtra("text", text);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
        finish();
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }
}
