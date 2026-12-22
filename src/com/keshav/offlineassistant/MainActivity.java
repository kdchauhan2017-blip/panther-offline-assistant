package com.keshav.offlineassistant;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.speech.SpeechRecognizer;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final int REQ = 41;

    private boolean dark;
    private LinearLayout content;
    private TextView tabHome, tabHelp, tabSettings;
    private TextView modeLabel;
    private View modeDot;
    private int screen = 0;

    // palette
    private int cBg, cCard, cCard2, cText, cSub, cAccent, cLine, cGood, cWarn;

    @Override
    protected void onCreate(Bundle b) {
        requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        super.onCreate(b);
        dark = getSharedPreferences("panther", MODE_PRIVATE)
                .getString("theme", "dark").equals("dark");
        applyPalette();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(cBg);

        root.addView(buildHeader());
        root.addView(buildTabs());

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        ScrollView sc = new ScrollView(this);
        sc.addView(content);
        root.addView(sc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        show(0);
        WakeEngine.preload(this);
        boolean lockedNow = false;
        try {
            android.app.KeyguardManager km =
                    (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            lockedNow = km != null && km.isKeyguardLocked();
        } catch (Throwable ignored) {
        }
        if (lockedNow) {
            startActivity(new android.content.Intent(this, LockPanelActivity.class));
            finish();
            return;
        }
        autoStartIfReady();
    }

    private void applyPalette() {
        PantherUi.init(this, dark);
        cBg = PantherUi.bg;
        cCard = PantherUi.card;
        cCard2 = PantherUi.card2;
        cText = PantherUi.text;
        cSub = PantherUi.sub;
        cAccent = PantherUi.accent;
        cLine = PantherUi.line;
        cGood = PantherUi.good;
        cWarn = PantherUi.warn;
    }

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private String version() {
        try {
            return String.valueOf(getPackageManager()
                    .getPackageInfo(getPackageName(), 0).versionName);
        } catch (Throwable t) {
            return "";
        }
    }

    // ------------------------------------------------------------- chrome

    private View buildHeader() {
        LinearLayout h = PantherUi.row(this);
        h.setPadding(dp(20), dp(22), dp(20), dp(4));

        LinearLayout mark = new LinearLayout(this);
        mark.setBackground(PantherUi.grad(12));
        mark.setClipToOutline(true);
        mark.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(12));
            }
        });
        mark.setGravity(Gravity.CENTER);
        android.widget.ImageView appMark = new android.widget.ImageView(this);
        appMark.setImageResource(R.drawable.ic_mark);
        appMark.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        appMark.setClipToOutline(true);
        mark.addView(appMark, new LinearLayout.LayoutParams(dp(38), dp(38)));
        h.addView(mark, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout tb = new LinearLayout(this);
        tb.setOrientation(LinearLayout.VERTICAL);
        TextView title = PantherUi.t(this, "Panther", 19, cText, true);
        title.setLetterSpacing(-0.02f);
        tb.addView(title);
        TextView sub = PantherUi.t(this, "Voice assistant \u00B7 v" + version(), 11.5f, cSub, false);
        sub.setPadding(0, dp(1), 0, 0);
        tb.addView(sub);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        h.addView(tb, tlp);

        h.addView(modeChip());
        return h;
    }

    /** LOCAL / LOCAL + AI. The one control that says whether questions leave the phone. */
    private View modeChip() {
        final boolean ai = AiClient.enabled(this);
        int col = ai ? cAccent : cGood;

        LinearLayout chip = PantherUi.row(this);
        chip.setPadding(dp(9), dp(5), dp(10), dp(5));
        GradientDrawable bg = PantherUi.round(ai ? PantherUi.alpha(cAccent, 30) : Color.TRANSPARENT,
                999, PantherUi.blend(cLine, col, 0.45f), 1);
        chip.setBackground(bg);

        View dot = new View(this);
        modeDot = dot;
        dot.setBackground(PantherUi.oval(col));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(5), dp(5));
        dlp.rightMargin = dp(6);
        chip.addView(dot, dlp);

        TextView label = PantherUi.t(this, ai ? "LOCAL + AI" : "LOCAL", 9.5f, col, true);
        label.setLetterSpacing(0.08f);
        modeLabel = label;
        chip.addView(label);

        chip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                show(2);
                Toast.makeText(MainActivity.this, ai
                        ? "AI answers on \u2014 " + providerName()
                        : "Offline only. Add a key to ask questions.", Toast.LENGTH_SHORT).show();
            }
        });
        return chip;
    }

    private View buildTabs() {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(20), dp(12), dp(20), dp(6));

        LinearLayout bar = PantherUi.row(this);
        bar.setBackground(PantherUi.round(cCard, 14, cLine, 1));
        bar.setPadding(dp(4), dp(4), dp(4), dp(4));

        tabHome = tab("Home");
        tabHelp = tab("Help");
        tabSettings = tab("Settings");
        bar.addView(tabHome, weight());
        bar.addView(tabHelp, weight());
        bar.addView(tabSettings, weight());

        wrap.addView(bar, PantherUi.matchWrap());
        return wrap;
    }

    private TextView tab(String label) {
        final TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(9), 0, dp(9));
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (t == tabHome) show(0);
                else if (t == tabHelp) show(1);
                else show(2);
            }
        });
        return t;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
    }

    private void show(int which) {
        screen = which;
        paintTabs();
        paintMode();
        content.removeAllViews();
        if (which == 0) buildHome();
        else if (which == 1) buildHelp();
        else buildSettings();
    }

    private void paintTabs() {
        TextView[] tabs = {tabHome, tabHelp, tabSettings};
        for (int i = 0; i < tabs.length; i++) {
            boolean on = i == screen;
            tabs[i].setTextColor(on ? Color.WHITE : cSub);
            tabs[i].setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
            tabs[i].setBackground(on ? PantherUi.grad(10) : null);
        }
    }

    /** Keeps the header chip honest after a key is saved or cleared. */
    private void paintMode() {
        if (modeLabel == null || modeDot == null) return;
        boolean ai = AiClient.enabled(this);
        int col = ai ? cAccent : cGood;
        modeLabel.setText(ai ? "LOCAL + AI" : "LOCAL");
        modeLabel.setTextColor(col);
        modeDot.setBackground(PantherUi.oval(col));
        modeLabel.getParent();
        if (modeLabel.getParent() instanceof View) {
            ((View) modeLabel.getParent()).setBackground(PantherUi.round(
                    ai ? PantherUi.alpha(cAccent, 30) : Color.TRANSPARENT, 999,
                    PantherUi.blend(cLine, col, 0.45f), 1));
        }
    }

    // --------------------------------------------------------------- home

    private LinearLayout card() {
        return PantherUi.card(this);
    }

    private TextView stateChip(String label, boolean on) {
        int col = on ? cGood : cSub;
        return PantherUi.chip(this, label, col,
                PantherUi.alpha(col, on ? 26 : 18),
                PantherUi.alpha(col, on ? 70 : 40));
    }

    private LinearLayout quickTile(int kind, String label, View.OnClickListener l) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(8), dp(14), dp(8), dp(12));
        tile.setBackground(PantherUi.round(cCard2, 16, cLine, 1));
        PantherUi.Glyph g = new PantherUi.Glyph(this, kind, cAccent);
        tile.addView(g, new LinearLayout.LayoutParams(dp(19), dp(19)));
        TextView t = PantherUi.t(this, label, 11.5f, cText, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(8), 0, 0);
        tile.addView(t);
        tile.setOnClickListener(l);
        return tile;
    }

    private String providerName() {
        String p = AiClient.provider(this);
        if ("gemini".equals(p)) return "Gemini";
        if ("sarvam".equals(p)) return "Sarvam";
        if ("openai".equals(p)) return "OpenAI";
        if ("groq".equals(p)) return "Groq";
        if ("openrouter".equals(p)) return "OpenRouter";
        if ("grok".equals(p)) return "xAI";
        return p;
    }

    /** The raw pref, so we can tell "auto" apart from a manual choice. */
    private String rawProvider() {
        String p = getSharedPreferences("panther", MODE_PRIVATE).getString("aiProvider", "auto");
        return (p == null || p.isEmpty()) ? "auto" : p;
    }

    private String serviceLine() {
        if ("auto".equals(rawProvider())) return providerName() + " \u00B7 from your key";
        return providerName() + " \u00B7 chosen by you";
    }

    /** AI answers summary card on Home. */
    private View aiCard() {
        final boolean on = AiClient.enabled(this);
        String prov = providerName();

        LinearLayout c = PantherUi.heroCard(this);
        LinearLayout head = PantherUi.row(this);
        head.addView(PantherUi.sectionLabel(this, "AI answers"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(PantherUi.t(this, on ? prov : "Off", 11, PantherUi.faint, false));
        c.addView(head);

        TextView copy = PantherUi.body(this, on
                ? "Questions go to " + prov + ". Commands stay on the phone."
                : "Commands only. Questions go nowhere until you add a key.", 12.5f);
        copy.setPadding(0, dp(4), 0, dp(12));
        c.addView(copy);

        TextView go = PantherUi.smallButton(this, on ? "Change" : "Add a key");
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                show(2);
            }
        });
        c.addView(go, PantherUi.wrap());
        return c;
    }

    private void buildHome() {
        boolean running = isServiceRunning();

        // ---------------------------------------------------------- hero
        LinearLayout hero = PantherUi.heroCard(this);
        LinearLayout top = PantherUi.row(this);
        top.addView(stateChip(running ? "Running" : "Stopped", running));
        TextView mono = PantherUi.t(this, "foreground service", 11, PantherUi.faint, false);
        mono.setGravity(Gravity.RIGHT);
        top.addView(mono, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hero.addView(top);

        TextView title = PantherUi.t(this,
                running ? "Panther is running" : "Panther is stopped", 23, cText, true);
        title.setLetterSpacing(-0.02f);
        title.setPadding(0, dp(12), 0, 0);
        hero.addView(title);

        TextView sub = PantherUi.body(this, running
                ? "Say \"ok panther\" or \"ok mate\", use the assistant gesture, or tap the "
                + "Quick Settings tile."
                : "Tap start, then allow the permissions below.", 13.5f);
        sub.setPadding(0, dp(8), 0, dp(16));
        hero.addView(sub);

        LinearLayout actions = PantherUi.row(this);
        Button primary = PantherUi.primaryButton(this, running ? "Restart" : "Start");
        primary.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startService();
            }
        });
        actions.addView(primary, weight());

        Button secondary = PantherUi.ghostButton(this, running ? "Stop" : "Help");
        secondary.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (isServiceRunning()) {
                    stopService(new Intent(MainActivity.this, AssistantService.class));
                    Toast.makeText(MainActivity.this, "Stopped", Toast.LENGTH_SHORT).show();
                    show(0);
                } else {
                    show(1);
                }
            }
        });
        LinearLayout.LayoutParams slp = weight();
        slp.leftMargin = dp(10);
        actions.addView(secondary, slp);
        hero.addView(actions);
        content.addView(hero);

        // ------------------------------------------------------- AI answers
        content.addView(aiCard());

        // ------------------------------------------------------- permissions
        LinearLayout perms = PantherUi.card(this);
        LinearLayout phead = PantherUi.row(this);
        phead.addView(PantherUi.sectionLabel(this, "Permissions"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        final TextView count = PantherUi.t(this, "", 11, PantherUi.faint, false);
        phead.addView(count);
        perms.addView(phead);

        int total = 0;
        int on = 0;
        total++; if (permRow(perms, PantherUi.Glyph.MIC, "Microphone",
                "Wake word and commands", Manifest.permission.RECORD_AUDIO, REQ)) on++;
        total++; if (permRow(perms, PantherUi.Glyph.DISPLAY, "Display over other apps",
                "Floating bubble and panel", null, -1)) on++;
        total++; if (notificationRow(perms)) on++;
        total++; if (permRow(perms, PantherUi.Glyph.USER, "Contacts",
                "\u201Ccall amma\u201D, \u201Cmessage tanish\u201D",
                Manifest.permission.READ_CONTACTS, REQ + 2)) on++;
        total++; if (permRow(perms, PantherUi.Glyph.PHONE, "Phone",
                "Place calls by voice", Manifest.permission.CALL_PHONE, REQ + 3)) on++;
        total++; if (permRow(perms, PantherUi.Glyph.AUDIO, "Audio files",
                "Play from your library", Build.VERSION.SDK_INT >= 33
                        ? "android.permission.READ_MEDIA_AUDIO"
                        : Manifest.permission.READ_EXTERNAL_STORAGE, REQ + 4)) on++;
        if (Build.VERSION.SDK_INT >= 31) {
            total++; if (permRow(perms, PantherUi.Glyph.BT, "Bluetooth",
                    "Route audio to headphones",
                    Manifest.permission.BLUETOOTH_CONNECT, REQ + 5)) on++;
        }
        total++; if (permRow(perms, PantherUi.Glyph.MSG, "Messages",
                "\u201Ctext amma I am late\u201D",
                Manifest.permission.SEND_SMS, REQ + 6)) on++;
        count.setText(on + " of " + total);
        content.addView(perms);

        // ------------------------------------------------------ quick actions
        LinearLayout quick = PantherUi.card(this);
        quick.addView(PantherUi.sectionLabel(this, "Quick actions"));
        LinearLayout tiles = PantherUi.row(this);
        tiles.setPadding(0, dp(12), 0, 0);

        LinearLayout.LayoutParams t1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tiles.addView(quickTile(PantherUi.Glyph.BUBBLE, "Show\nbubble",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        sendBubble(true);
                    }
                }), t1);

        LinearLayout.LayoutParams t2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        t2.leftMargin = dp(10);
        tiles.addView(quickTile(PantherUi.Glyph.ALARM, "Cancel\nalarm",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        boolean had = AlarmScheduler.hasPending(MainActivity.this);
                        String label = AlarmScheduler.pendingLabel(MainActivity.this);
                        AlarmScheduler.cancel(MainActivity.this);
                        Toast.makeText(MainActivity.this,
                                had ? ("Cancelled the " + label) : "Panther had nothing set",
                                Toast.LENGTH_SHORT).show();
                    }
                }), t2);

        LinearLayout.LayoutParams t3 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        t3.leftMargin = dp(10);
        tiles.addView(quickTile(PantherUi.Glyph.MENU, "App\nsettings",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openAppSettings();
                    }
                }), t3);

        quick.addView(tiles);
        content.addView(quick);

        // ------------------------------------------------------------ footer
        TextView foot = PantherUi.t(this,
                "Commands run on this phone.\nQuestions leave it only when you add a key.",
                11.5f, cSub, false);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(dp(3), 1f);
        foot.setPadding(dp(24), dp(14), dp(24), dp(28));
        content.addView(foot);
    }

    /** One permission row: icon tile, name, why, and a state chip that is the action. */
    private boolean permRow(LinearLayout parent, int icon, String label, String why,
                            String permission, int code) {
        boolean ok;
        if (permission == null) {
            ok = Settings.canDrawOverlays(this);
        } else {
            ok = checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
        }

        LinearLayout row = PantherUi.row(this);
        row.setPadding(0, dp(10), 0, dp(10));
        row.addView(PantherUi.iconTile(this, icon, ok));

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        TextView name = PantherUi.t(this, label, 13.5f, cText, true);
        txt.addView(name);
        TextView sub = PantherUi.t(this, why, 11.5f, cSub, false);
        txt.addView(sub);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        row.addView(txt, tlp);

        if (ok) {
            row.addView(PantherUi.chip(this, "Allowed", cGood,
                    PantherUi.alpha(cGood, 26), PantherUi.alpha(cGood, 70)));
        } else {
            TextView grant = PantherUi.chip(this, "Grant", cWarn,
                    PantherUi.alpha(cWarn, 26), PantherUi.alpha(cWarn, 70));
            final String perm = permission;
            final int c = code;
            grant.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (perm == null) openOverlaySettings();
                    else ask(perm, c);
                }
            });
            row.addView(grant);
        }
        parent.addView(row);
        return ok;
    }

    /** Notifications are allowed by default on this targetSdk; show the real switch. */
    private boolean notificationRow(LinearLayout parent) {
        boolean ok;
        try {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            ok = nm != null && nm.areNotificationsEnabled();
        } catch (Throwable t) {
            ok = true;
        }

        LinearLayout row = PantherUi.row(this);
        row.setPadding(0, dp(10), 0, dp(10));
        row.addView(PantherUi.iconTile(this, PantherUi.Glyph.BELL, ok));

        LinearLayout txt = new LinearLayout(this);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(PantherUi.t(this, "Notifications", 13.5f, cText, true));
        txt.addView(PantherUi.t(this, "Listening status", 11.5f, cSub, false));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        row.addView(txt, tlp);

        if (ok) {
            row.addView(PantherUi.chip(this, "Allowed", cGood,
                    PantherUi.alpha(cGood, 26), PantherUi.alpha(cGood, 70)));
        } else {
            TextView grant = PantherUi.chip(this, "Grant", cWarn,
                    PantherUi.alpha(cWarn, 26), PantherUi.alpha(cWarn, 70));
            grant.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                        i.putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
                        startActivity(i);
                    } catch (Throwable t) {
                        openAppSettings();
                    }
                }
            });
            row.addView(grant);
        }
        parent.addView(row);
        return ok;
    }

    /** Starting Panther shouldn't need a button press every time the app opens. */
    private void autoStartIfReady() {
        try {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED) return;
            boolean locked = false;
            try {
                android.app.KeyguardManager km =
                        (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
                locked = km != null && km.isKeyguardLocked();
            } catch (Throwable ignored) {
            }
            android.content.Intent i = new android.content.Intent(this, AssistantService.class);
            i.putExtra("listen", locked);   // opened from the lock screen: start listening
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Throwable ignored) {
        }
    }

    private Button pill(String text, boolean primary) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTextColor(primary ? Color.WHITE : cText);
        GradientDrawable g = new GradientDrawable();
        g.setColor(primary ? cAccent : cCard);
        g.setCornerRadius(dp(22));
        if (!primary) g.setStroke(dp(1), cLine);
        b.setBackground(g);
        return b;
    }

    private static String keyHint(String provider) {
        if ("gemini".equals(provider)) return "Gemini key  (AIza…)";
        if ("sarvam".equals(provider)) return "Sarvam key  (sk_…)";
        if ("openai".equals(provider)) return "OpenAI key  (sk-…)";
        if ("groq".equals(provider)) return "Groq key  (gsk_…)";
        if ("openrouter".equals(provider)) return "OpenRouter key  (sk-or-…)";
        if ("grok".equals(provider)) return "xAI key  (xai-…)";
        return "Paste your API key";
    }

    // --------------------------------------------------------------- help

    private void buildHelp() {
        // ------------------------------------------------- what it can do
        LinearLayout c = PantherUi.card(this);
        c.addView(PantherUi.sectionLabel(this, "What Panther can do"));
        helpGroup(c, PantherUi.Glyph.GRID, "Apps",
                new String[]{"open WhatsApp", "open Settings", "play store kholo"});
        helpGroup(c, PantherUi.Glyph.BOLT, "Torch & volume",
                new String[]{"torch on", "andhera hai", "volume 50 percent",
                        "awaaz kam karo"});
        helpGroup(c, PantherUi.Glyph.AUDIO, "Music",
                new String[]{"play Kesariya", "play my bhajan playlist from Melody Player",
                        "next song", "gana roko"});
        helpGroup(c, PantherUi.Glyph.ALARM, "Alarms",
                new String[]{"alarm at 6 30 am", "alarm after 5 minutes",
                        "cancel the alarm"});
        helpGroup(c, PantherUi.Glyph.PHONE, "Calls & messages",
                new String[]{"call amma", "amma ko phone lagao", "text amma I am late",
                        "message tanish on Telegram"});
        helpGroup(c, PantherUi.Glyph.MENU, "Device & maths",
                new String[]{"volume 50", "torch on", "wifi on", "bluetooth off",
                        "airplane mode", "battery", "screenshot", "12 times 8"});
        helpGroup(c, PantherUi.Glyph.MSG, "Hindi works too",
                new String[]{"kya aap kisi ko call kar sakte ho", "gana roko",
                        "awaaz kam karo"});
        content.addView(c);

        // --------------------------------------------- questions, not commands
        LinearLayout q = PantherUi.heroCard(this);
        q.addView(PantherUi.sectionLabel(this, "Questions, not commands"));
        TextView qb = PantherUi.body(this,
                "Add an AI key in Settings and anything that isn't a command \u2014 "
                + "\"why is the sky blue\", \"who wrote the Ramayana\" \u2014 goes to that "
                + "model and comes back spoken.", 12.5f);
        qb.setPadding(0, dp(6), 0, dp(10));
        q.addView(qb);

        PantherUi.Flow provs = new PantherUi.Flow(this);
        String[] names = {"Gemini", "Sarvam", "OpenAI", "Groq", "OpenRouter", "xAI"};
        for (int i = 0; i < names.length; i++) {
            TextView chip = plainChip(names[i]);
            chip.setTextColor(PantherUi.faint);
            provs.addView(chip);
        }
        q.addView(provs, PantherUi.matchWrap());

        TextView qn = PantherUi.t(this,
                "Panther works out the service from the key; if it guesses wrong, "
                + "Settings \u2192 Change service overrides it.", 11.5f, cSub, false);
        qn.setPadding(0, dp(10), 0, 0);
        q.addView(qn);
        content.addView(q);

        // -------------------------------------------------------- only my voice
        LinearLayout voice = PantherUi.card(this);
        voice.addView(PantherUi.sectionLabel(this, "It hears you, not anyone else"));
        TextView vb = PantherUi.body(this,
                "Settings \u2192 Only my voice records your voice, then ignores the wake "
                + "word from everyone else. Say \"ok panther\" three times, a few seconds "
                + "each \u2014 one word is too short to measure a voice.", 12.5f);
        vb.setPadding(0, dp(6), 0, 0);
        voice.addView(vb);
        content.addView(voice);

        // -------------------------------------------------------- lock screen
        LinearLayout lock = PantherUi.card(this);
        lock.addView(PantherUi.sectionLabel(this, "On the lock screen"));
        TextView lb = PantherUi.body(this,
                "Set Panther as the default digital assistant and it opens without "
                + "unlocking: apps, alarms, volume, the time, the battery.", 12.5f);
        lb.setPadding(0, dp(6), 0, dp(8));
        lock.addView(lb);
        TextView lb2 = PantherUi.body(this,
                "Messages and calls still need an unlock \u2014 Android does not allow those "
                + "from a locked phone, for any app that isn't built into the system.", 12.5f);
        lock.addView(lb2);
        content.addView(lock);

        // -------------------------------------------------- how it understands
        LinearLayout how = PantherUi.heroCard(this);
        how.addView(PantherUi.sectionLabel(this, "How it understands you"));
        TextView hb = PantherUi.body(this,
                "Commands run through fast rules first, in English, Hindi and Hinglish. "
                + "If nothing matches, a small model on the phone compares what you said "
                + "against example phrasings, so \"it's dark in here\" reaches the torch "
                + "without a rule for that sentence.", 12.5f);
        hb.setPadding(0, dp(6), 0, 0);
        how.addView(hb);
        content.addView(how);

        // ------------------------------------------------------ what it cannot
        LinearLayout cannot = PantherUi.card(this);
        cannot.addView(PantherUi.sectionLabel(this, "What it cannot do"));
        cannotPara(cannot,
                "Answer general questions without an AI key \u2014 there is no knowledge "
                + "model built in.");
        cannotPara(cannot,
                "Wi-Fi, mobile data, Bluetooth and airplane mode are reserved by Android; "
                + "Panther opens the right panel and tells you what to tap.");
        cannotPara(cannot,
                "YouTube Music and Telegram accept only a search or a share from other "
                + "apps, never \"message this person\".");
        content.addView(cannot);

        TextView foot = PantherUi.t(this, "Commands work offline. Everything else needs a key.",
                11.5f, cSub, false);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(dp(24), dp(14), dp(24), dp(28));
        content.addView(foot);
    }

    /** Icon + name, then the example phrases as wrapping chips. */
    private void helpGroup(LinearLayout parent, int icon, String title, String[] examples) {
        LinearLayout row = PantherUi.row(this);
        row.setPadding(0, dp(12), 0, 0);
        row.addView(PantherUi.iconTile(this, icon, true));

        TextView t = PantherUi.t(this, title, 13.5f, cText, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(10);
        row.addView(t, tlp);
        parent.addView(row);

        PantherUi.Flow flow = new PantherUi.Flow(this);
        flow.setPadding(0, dp(8), 0, 0);
        for (int i = 0; i < examples.length; i++) flow.addView(plainChip(examples[i]));
        parent.addView(flow, PantherUi.matchWrap());
    }

    private TextView plainChip(String label) {
        TextView t = PantherUi.t(this, label, 11.5f, cSub, false);
        t.setPadding(dp(9), dp(5), dp(9), dp(5));
        t.setBackground(PantherUi.round(cCard2, 8, cLine, 1));
        return t;
    }

    private void cannotPara(LinearLayout parent, String text) {
        TextView t = PantherUi.body(this, text, 12.5f);
        t.setPadding(0, dp(8), 0, 0);
        parent.addView(t);
    }

    private void helpHead(LinearLayout parent, String text) {
        TextView h = new TextView(this);
        h.setText(text);
        h.setTextSize(16);
        h.setTypeface(null, android.graphics.Typeface.BOLD);
        h.setTextColor(cText);
        h.setPadding(0, dp(18), 0, dp(8));
        parent.addView(h);
    }

    private void helpBody(LinearLayout parent, String text) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(14);
        b.setTextColor(cSub);
        b.setLineSpacing(dp(4), 1f);
        parent.addView(b);
    }

    // ----------------------------------------------------------- settings

    private void buildSettings() {
        // -------------------------------------------------------- appearance
        LinearLayout app = PantherUi.card(this);
        app.addView(PantherUi.sectionLabel(this, "Appearance"));

        TextView themeTitle = PantherUi.t(this, "Theme", 13.5f, cText, true);
        themeTitle.setPadding(0, dp(10), 0, 0);
        app.addView(themeTitle);
        app.addView(PantherUi.body(this, "Try both \u2014 the whole screen re-themes", 11.5f));

        LinearLayout segBar = PantherUi.row(this);
        segBar.setBackground(PantherUi.round(cCard2, 12, cLine, 1));
        segBar.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout.LayoutParams segLp = PantherUi.matchWrap();
        segLp.topMargin = dp(10);
        segBar.setLayoutParams(segLp);

        TextView darkSeg = segItem("Dark", dark);
        darkSeg.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTheme("dark");
            }
        });
        TextView lightSeg = segItem("Light", !dark);
        lightSeg.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setTheme("light");
            }
        });
        segBar.addView(darkSeg, weight());
        segBar.addView(lightSeg, weight());
        app.addView(segBar);

        app.addView(PantherUi.divider(this));

        LinearLayout brow = PantherUi.row(this);
        LinearLayout btxt = new LinearLayout(this);
        btxt.setOrientation(LinearLayout.VERTICAL);
        btxt.addView(PantherUi.t(this, "Bubble", 13.5f, cText, true));
        btxt.addView(PantherUi.t(this, "Show the floating bubble on start; turn off to hide it now", 11.5f, cSub, false));
        brow.addView(btxt, weight());

        final PantherUi.Toggle bTog = new PantherUi.Toggle(this,
                getSharedPreferences("panther", MODE_PRIVATE)
                        .getBoolean("bubbleOnStart", false));
        bTog.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean now = !getSharedPreferences("panther", MODE_PRIVATE)
                        .getBoolean("bubbleOnStart", false);
                getSharedPreferences("panther", MODE_PRIVATE).edit()
                        .putBoolean("bubbleOnStart", now).apply();
                bTog.setOn(now);
                sendBubble(now);   // hide it now, not only on the next start
            }
        });
        brow.addView(bTog);
        app.addView(brow);
        content.addView(app);

        // -------------------------------------------------------- AI answers
        LinearLayout ai = PantherUi.heroCard(this);
        LinearLayout aiHead = PantherUi.row(this);
        aiHead.addView(PantherUi.sectionLabel(this, "AI answers (online)"),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final PantherUi.Toggle aiTog = new PantherUi.Toggle(this, AiClient.enabled(this));
        aiTog.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (AiClient.enabled(MainActivity.this)) {
                    AiClient.setEnabled(MainActivity.this, false);
                    aiTog.setOn(false);
                    Toast.makeText(MainActivity.this, "AI answers off. Commands only.",
                            Toast.LENGTH_SHORT).show();
                } else {
                    if (AiClient.key(MainActivity.this).isEmpty()) {
                        aiTog.setOn(false);
                        Toast.makeText(MainActivity.this, "Add a key first.",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    AiClient.setEnabled(MainActivity.this, true);
                    aiTog.setOn(true);
                }
            }
        });
        aiHead.addView(aiTog);
        ai.addView(aiHead);

        LinearLayout svcRow = PantherUi.row(this);
        svcRow.setPadding(0, dp(12), 0, 0);
        LinearLayout svcTxt = new LinearLayout(this);
        svcTxt.setOrientation(LinearLayout.VERTICAL);
        svcTxt.addView(PantherUi.t(this, "Service", 13.5f, cText, true));
        svcTxt.addView(PantherUi.t(this, serviceLine(), 11.5f, cSub, false));
        svcRow.addView(svcTxt, weight());

        TextView changeSvc = PantherUi.smallButton(this, "Change service");
        changeSvc.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String[] order = {"auto", "gemini", "sarvam", "openai", "groq",
                        "openrouter", "grok"};
                String cur = rawProvider();
                int at = 0;
                for (int i = 0; i < order.length; i++) {
                    if (order[i].equals(cur)) {
                        at = i;
                        break;
                    }
                }
                AiClient.setProvider(MainActivity.this, order[(at + 1) % order.length]);
                show(2);
            }
        });
        svcRow.addView(changeSvc);
        ai.addView(svcRow);

        String[][] providers = {
                {"auto", "Auto"}, {"gemini", "Gemini"}, {"sarvam", "Sarvam"},
                {"openai", "OpenAI"}, {"groq", "Groq"}, {"openrouter", "OpenRouter"},
                {"grok", "xAI"}
        };
        LinearLayout chipRow1 = PantherUi.row(this);
        chipRow1.setPadding(0, dp(12), 0, 0);
        LinearLayout chipRow2 = PantherUi.row(this);
        chipRow2.setPadding(0, dp(6), 0, 0);
        for (int i = 0; i < providers.length; i++) {
            TextView chip = providerChip(providers[i][0], providers[i][1]);
            LinearLayout.LayoutParams clp = PantherUi.wrap();
            clp.rightMargin = dp(6);
            if (i < 4) chipRow1.addView(chip, clp);
            else chipRow2.addView(chip, clp);
        }
        ai.addView(chipRow1);
        ai.addView(chipRow2);

        final EditText keyField = PantherUi.field(this, keyHint(AiClient.provider(this)));
        keyField.setText(AiClient.key(this));
        ai.addView(keyField);

        final EditText modelField = PantherUi.field(this,
                "Model (default: " + AiClient.defaultModel(AiClient.provider(this)) + ")");
        modelField.setText(AiClient.model(this));
        ai.addView(modelField);

        LinearLayout saveRow = PantherUi.row(this);
        saveRow.setPadding(0, dp(12), 0, 0);
        Button save = PantherUi.primaryButton(this, "Save key");
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AiClient.setKey(MainActivity.this, keyField.getText().toString());
                AiClient.setModel(MainActivity.this, modelField.getText().toString());
                boolean has = !AiClient.key(MainActivity.this).isEmpty();
                if (has) AiClient.setEnabled(MainActivity.this, true);
                Toast.makeText(MainActivity.this, has
                        ? "Key saved for " + providerName() + ". Ask me anything."
                        : "Key cleared", Toast.LENGTH_SHORT).show();
                show(2);
            }
        });
        saveRow.addView(save, PantherUi.wrap());

        Button clear = PantherUi.ghostButton(this, "Clear");
        LinearLayout.LayoutParams clearLp = PantherUi.wrap();
        clearLp.leftMargin = dp(8);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AiClient.setKey(MainActivity.this, "");
                AiClient.setModel(MainActivity.this, "");
                AiClient.setEnabled(MainActivity.this, false);
                Toast.makeText(MainActivity.this, "Key cleared", Toast.LENGTH_SHORT).show();
                show(2);
            }
        });
        saveRow.addView(clear, clearLp);
        ai.addView(saveRow);

        TextView aiHelp = PantherUi.body(this,
                "Used only when no offline command matches. Needs internet. Panther works out "
                + "the service from the key \u2014 override it above if it guesses wrong.", 11.5f);
        aiHelp.setPadding(0, dp(10), 0, 0);
        ai.addView(aiHelp);
        content.addView(ai);

        // --------------------------------------------------------------- voice
        LinearLayout voice = PantherUi.card(this);
        voice.addView(PantherUi.sectionLabel(this, "Voice"));

        LinearLayout vrow = PantherUi.row(this);
        vrow.setPadding(0, dp(10), 0, 0);
        LinearLayout vtxt = new LinearLayout(this);
        vtxt.setOrientation(LinearLayout.VERTICAL);
        vtxt.addView(PantherUi.t(this, "Only my voice", 13.5f, cText, true));
        vtxt.addView(PantherUi.t(this, "Ignore \"ok panther\" from other voices",
                11.5f, cSub, false));
        vrow.addView(vtxt, weight());

        final PantherUi.Toggle vTog = new PantherUi.Toggle(this, VoiceId.enabled(this));
        vTog.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean now = !VoiceId.enabled(MainActivity.this);
                VoiceId.setEnabled(MainActivity.this, now);
                vTog.setOn(now);
                Toast.makeText(MainActivity.this,
                        now ? "Only your voice will wake Panther" : "Any voice can wake Panther",
                        Toast.LENGTH_SHORT).show();
            }
        });
        vrow.addView(vTog);
        voice.addView(vrow);

        voice.addView(PantherUi.divider(this));

        LinearLayout prow = PantherUi.row(this);
        LinearLayout ptxt = new LinearLayout(this);
        ptxt.setOrientation(LinearLayout.VERTICAL);
        ptxt.addView(PantherUi.t(this, "Voice profile", 13.5f, cText, true));
        final int samples = VoiceId.count(this);
        ptxt.addView(PantherUi.t(this, samples == 0
                ? "Not recorded yet"
                : ("Recorded on this phone \u00B7 " + samples + " samples"), 11.5f, cSub, false));
        prow.addView(ptxt, weight());

        TextView rec = PantherUi.smallButton(this,
                samples == 0 ? "Record my voice" : "Record again");
        rec.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, AssistantService.class);
                i.putExtra("enrol", true);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
                else startService(i);
                Toast.makeText(MainActivity.this, "Say \"ok panther\" three times",
                        Toast.LENGTH_LONG).show();
            }
        });
        prow.addView(rec);
        voice.addView(prow);
        content.addView(voice);

        // --------------------------------------------------------------- about
        LinearLayout about = PantherUi.card(this);
        about.addView(PantherUi.sectionLabel(this, "About"));
        LinearLayout verRow = PantherUi.row(this);
        verRow.setPadding(0, dp(10), 0, dp(6));
        verRow.addView(PantherUi.t(this, "Panther v" + version(), 13.5f, cText, true), weight());
        verRow.addView(PantherUi.chip(this, "v" + version(), cSub,
                PantherUi.alpha(cLine, 40), cLine));
        about.addView(verRow);
        about.addView(PantherUi.body(this,
                "Commands run on this phone. Questions go to your AI service only when a key "
                + "is saved.", 12));
        TextView models = PantherUi.body(this,
                "Wake word: Vosk, Indian English. Intent model: all-MiniLM-L6-v2 (ONNX).", 12);
        models.setPadding(0, dp(6), 0, 0);
        about.addView(models);
        content.addView(about);

        TextView foot = PantherUi.t(this, "Nothing is sent anywhere until you add a key.",
                11.5f, cSub, false);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(dp(24), dp(14), dp(24), dp(28));
        content.addView(foot);
    }

    private TextView segItem(String label, boolean active) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(12.5f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(9), 0, dp(9));
        t.setTextColor(active ? Color.WHITE : cSub);
        t.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
        t.setBackground(active ? PantherUi.grad(9) : null);
        return t;
    }

    private TextView providerChip(final String id, String label) {
        boolean on = rawProvider().equals(id);
        TextView t = PantherUi.t(this, label, 10, on ? cAccent : PantherUi.faint, false);
        t.setLetterSpacing(0.04f);
        t.setPadding(dp(8), dp(5), dp(8), dp(5));
        t.setBackground(PantherUi.round(on ? PantherUi.alpha(cAccent, 30) : Color.TRANSPARENT,
                7, on ? PantherUi.alpha(cAccent, 120) : cLine, 1));
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AiClient.setProvider(MainActivity.this, id);
                show(2);
            }
        });
        return t;
    }

    private TextView seg(String label, boolean active) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(13);
        t.setPadding(dp(14), dp(7), dp(14), dp(7));
        t.setTextColor(active ? Color.WHITE : cSub);
        GradientDrawable g = new GradientDrawable();
        g.setColor(active ? cAccent : cCard);
        g.setCornerRadius(dp(16));
        if (!active) g.setStroke(dp(1), cLine);
        t.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private void setTheme(String theme) {
        getSharedPreferences("panther", MODE_PRIVATE).edit().putString("theme", theme).apply();
        recreate();
    }

    // ---------------------------------------------------------- plumbing

    private boolean isServiceRunning() {
        try {
            android.app.ActivityManager am =
                    (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am == null) return false;
            for (android.app.ActivityManager.RunningServiceInfo r : am.getRunningServices(200)) {
                if (r.service.getClassName().contains("AssistantService")) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private void startService() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Allow 'display over other apps' first", Toast.LENGTH_LONG).show();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Allow the microphone first", Toast.LENGTH_LONG).show();
            ask(Manifest.permission.RECORD_AUDIO, REQ);
            return;
        }
        Intent i = new Intent(this, AssistantService.class);
        if (getSharedPreferences("panther", MODE_PRIVATE).getBoolean("bubbleOnStart", false)) {
            i.putExtra("bubble", true);
        }
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
        Toast.makeText(this, "Panther is listening", Toast.LENGTH_SHORT).show();
        content.postDelayed(new Runnable() {
            @Override
            public void run() {
                show(0);
            }
        }, 600);
    }

    private void ask(String permission, int code) {
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Already allowed", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            requestPermissions(new String[]{permission}, code);
        } catch (Throwable t) {
            openAppSettings();
        }
    }

    private void openOverlaySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
        } catch (Throwable t) {
            openAppSettings();
        }
    }

    private void openAppSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Throwable ignored) {
            }
        }
    }

    private void sendBubble(boolean show) {
        Intent i = new Intent(this, AssistantService.class);
        i.putExtra("bubble", show);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
        else startService(i);
        Toast.makeText(this, show ? "Bubble on" : "Bubble hidden", Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (screen == 0) show(0);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        new android.os.Handler(getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                show(0);
            }
        }, 400);
    }
}
