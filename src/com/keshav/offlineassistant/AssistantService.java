package com.keshav.offlineassistant;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Locale;

public class AssistantService extends Service
        implements RecognitionListener, TextToSpeech.OnInitListener {

    private static final String CH_ID = "assistant";

    private WindowManager wm;
    private View bubble;
    private WindowManager.LayoutParams bubbleLp;

    private LinearLayout panel;
    private WindowManager.LayoutParams panelLp;
    private TextView bodyView;
    private TextView onlinePill;
    private WaveView wave;

    private SpeechRecognizer sr;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private Commands commands;
    private WakeEngine wake;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Runnable hideBubbleLater;

    private boolean bubbleWanted = false;
    private boolean listenAfterSpeak = false;
    private boolean destroyed = false;
    private boolean listening = false;
    private boolean lastHindi = false;
    private int hindiStreak = 0;   // adapts the recogniser without a mode switch
    private volatile boolean forceOnDevice = false;
    private long wakeHoldUntil = 0L;
    private String heard = "";
    private int enrolling = 0;
    private long enrolStartedAt = 0L;
    private final java.util.List<float[]> enrolVectors = new java.util.ArrayList<float[]>();
    private long listenStartedAt = 0L;
    private int listenRetry = 0;
    private boolean speaking = false;
    private float lastRms = -2f;
    private long lastRmsAt = 0L;

    private Runnable fadeRunnable;

    private float downX, downY;
    private int startX, startY;
    private boolean moved;

    @Override
    public void onCreate() {
        super.onCreate();
        commands = new Commands(this);
        commands.warmModel();
        tts = new TextToSpeech(this, this);
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        startInForeground();
        addBubble();
        addPanel();

        wake = new WakeEngine(this, new WakeEngine.Listener() {
            @Override
            public void onWake(final String trailing) {
                float[] spk = wake == null ? null : wake.lastSpk;
                if (enrolling > 0 && System.currentTimeMillis() - enrolStartedAt > 90000) {
                    enrolling = 0;   // give up quietly, never wedge the wake word
                }
                if (enrolling > 0) {
                    if (spk != null) {
                        enrolVectors.add(spk);
                        enrolling--;
                        if (enrolling > 0) {
                            showPanel("Got it. Say \"ok panther\" and keep talking — "
                                    + enrolling + " more"
                                    + (enrolling == 1 ? "" : "s"));
                        } else {
                            String msg = VoiceId.add(AssistantService.this, average(enrolVectors));
                            enrolVectors.clear();
                            showPanel(msg);
                            speak(msg, false);
                        }
                    } else {
                        showPanel("Too short to measure. Say \"ok panther\" and keep talking for a few seconds");
                    }
                    return;
                }
                if (!VoiceId.allowed(AssistantService.this, spk)) return;

                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        handleWake(trailing);
                    }
                });
            }

            @Override
            public void onStatus(final String status) {
                if ("ready".equals(status) || "loading".equals(status)) return;
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        showPanel("Wake word off\n" + status);
                    }
                });
            }
        });
        wake.start();
    }

    private void startInForeground() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(
                    CH_ID, "Panther", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_ID)
                : new Notification.Builder(this);
        Notification n = b.setContentTitle("Panther is listening")
                .setContentText("Say \"ok panther\" or \"ok mate\"")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setOngoing(true)
                .build();
        try {
            startForeground(101, n);
        } catch (Throwable ignored) {
            // Android 14 can reject the microphone type; the service stays alive anyway
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getBooleanExtra("enrol", false)) {
            enrolling = 3;
            enrolStartedAt = System.currentTimeMillis();
            enrolVectors.clear();
            ui.post(new Runnable() {
                @Override
                public void run() {
                    showPanel("Say \"ok panther\" and keep talking for a few seconds — three times");
                }
            });
        }
        if (intent != null && intent.getBooleanExtra("listen", false)) {
            ui.post(new Runnable() {
                @Override
                public void run() {
                    showPanel("Listening…");
                    startListening();
                }
            });
        }
        if (intent != null && intent.hasExtra("text")) {
            final String typed = intent.getStringExtra("text");
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (typed != null && !typed.trim().isEmpty()) handleText(typed.trim());
                }
            });
        }
        if (intent != null && intent.hasExtra("bubble")) {
            bubbleWanted = intent.getBooleanExtra("bubble", false);
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (bubble != null) {
                        bubble.setVisibility(bubbleWanted ? View.VISIBLE : View.GONE);
                        if (bubbleWanted) {
                            bubble.setAlpha(1f);
                            scheduleFade();
                        }
                    }
                }
            });
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics());
    }

    // ---------------------------------------------------------------- bubble

    private void addBubble() {
        PantherUi.init(this, true);
        FrameLayout f = new FrameLayout(this);
        f.setBackground(PantherUi.grad(999));

        PantherUi.Glyph mic = new PantherUi.Glyph(this, PantherUi.Glyph.MIC, 0xFFFFFFFF);
        int s = dp(22);
        f.addView(mic, new FrameLayout.LayoutParams(s, s, Gravity.CENTER));

        int size = dp(46);
        bubbleLp = new WindowManager.LayoutParams(
                size, size,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        bubbleLp.gravity = Gravity.BOTTOM | Gravity.START;
        int screenW0 = getResources().getDisplayMetrics().widthPixels;
        bubbleLp.x = screenW0 - size - dp(2);
        bubbleLp.y = dp(140);

        f.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (bubble != null) bubble.setAlpha(1f);
                        ui.removeCallbacks(fadeRunnable);
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = bubbleLp.x;
                        startY = bubbleLp.y;
                        moved = false;
                        hideBubbleLater = new Runnable() {
                            @Override
                            public void run() {
                                hideBubbleForGood();
                            }
                        };
                        ui.postDelayed(hideBubbleLater, 800);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        if (hideBubbleLater != null) ui.removeCallbacks(hideBubbleLater);
                        int dx = (int) (e.getRawX() - downX);
                        int dy = (int) (e.getRawY() - downY);
                        if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) moved = true;
                        bubbleLp.x = startX + dx;
                        bubbleLp.y = startY - dy;
                        try {
                            wm.updateViewLayout(bubble, bubbleLp);
                        } catch (Throwable ignored) {
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        if (hideBubbleLater != null) ui.removeCallbacks(hideBubbleLater);
                        if (!moved) onBubbleTap();
                        else snapToEdge();
                        scheduleFade();
                        return true;
                }
                return false;
            }
        });

        bubble = f;
        try {
            wm.addView(bubble, bubbleLp);
            bubble.setVisibility(bubbleWanted ? View.VISIBLE : View.GONE);
            scheduleFade();
        } catch (Throwable ignored) {
        }
    }

    /** Parks the bubble flush against whichever side it was dropped nearer. */
    private void snapToEdge() {
        try {
            int w = getResources().getDisplayMetrics().widthPixels;
            int size = bubbleLp.width;
            int cx = bubbleLp.x + size / 2;
            int margin = dp(2);
            bubbleLp.x = (cx < w / 2) ? margin : w - size - margin;
            wm.updateViewLayout(bubble, bubbleLp);
        } catch (Throwable ignored) {
        }
    }

    private void scheduleFade() {
        if (fadeRunnable == null) {
            fadeRunnable = new Runnable() {
                @Override
                public void run() {
                    if (bubble != null && bubble.getVisibility() == View.VISIBLE) {
                        bubble.setAlpha(0.35f);
                    }
                }
            };
        }
        ui.removeCallbacks(fadeRunnable);
        ui.postDelayed(fadeRunnable, 3000);
    }

    // ----------------------------------------------------------------- panel

    private void addPanel() {
        PantherUi.init(this, true);

        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(PantherUi.overlay());
        panel.setPadding(dp(16), dp(14), dp(16), dp(14));

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        TextView label = new TextView(this);
        label.setText("PANTHER");
        label.setTextSize(11);
        label.setTextColor(0xFF8E8E93);
        label.setLetterSpacing(0.22f);
        header.addView(label);

        onlinePill = new TextView(this);
        onlinePill.setText("ONLINE");
        onlinePill.setTextSize(9);
        onlinePill.setTextColor(0xFF7FB0FF);
        onlinePill.setLetterSpacing(0.12f);
        onlinePill.setPadding(dp(6), dp(2), dp(6), dp(2));
        onlinePill.setBackground(PantherUi.round(0x244F8DFF, 5, 0x734F8DFF, 1));
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        olp.leftMargin = dp(8);
        onlinePill.setLayoutParams(olp);
        onlinePill.setVisibility(View.GONE);
        header.addView(onlinePill);

        View gap = new View(this);
        header.addView(gap, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView close = new TextView(this);
        close.setText("\u2715");
        close.setTextSize(12);
        close.setGravity(Gravity.CENTER);
        close.setTextColor(0xFFC7CBD4);
        close.setBackground(PantherUi.round(0x14FFFFFF, 999, 0, 0));
        close.setLayoutParams(new LinearLayout.LayoutParams(dp(26), dp(26)));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePanel();
            }
        });
        header.addView(close);
        panel.addView(header);

        bodyView = new TextView(this);
        bodyView.setTextSize(14.5f);
        bodyView.setTextColor(0xFFF2F2F7);
        bodyView.setPadding(0, dp(10), 0, dp(2));
        bodyView.setLineSpacing(dp(3), 1f);
        bodyView.setMaxLines(8);
        panel.addView(bodyView);

        wave = new WaveView(this);
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(30));
        wp.topMargin = dp(8);
        wave.setLayoutParams(wp);
        wave.setVisibility(View.GONE);
        panel.addView(wave);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bp.topMargin = dp(12);
        bar.setLayoutParams(bp);

        TextView ask = new TextView(this);
        ask.setText("Ask Panther");
        ask.setTextColor(0xFFF2F2F7);
        ask.setTextSize(13);
        ask.setGravity(Gravity.CENTER);
        ask.setBackground(PantherUi.round(0x14FFFFFF, 999, 0x24FFFFFF, 1));
        ask.setPadding(dp(16), dp(12), dp(16), dp(12));
        ask.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAsk();
            }
        });
        bar.addView(ask, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout micBtn = new FrameLayout(this);
        micBtn.setBackground(PantherUi.grad(999));
        PantherUi.Glyph micIcon = new PantherUi.Glyph(this, PantherUi.Glyph.MIC, 0xFFFFFFFF);
        int is = dp(20);
        micBtn.addView(micIcon, new FrameLayout.LayoutParams(is, is, Gravity.CENTER));
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(dp(48), dp(48));
        mp.leftMargin = dp(10);
        micBtn.setLayoutParams(mp);
        micBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startListening();
            }
        });
        bar.addView(micBtn);

        panel.addView(bar);

        int screenW = getResources().getDisplayMetrics().widthPixels;
        int width = Math.min(screenW - dp(20), dp(620));
        panelLp = new WindowManager.LayoutParams(
                width, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        panelLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        panelLp.y = dp(16);

        panel.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_OUTSIDE) {
                    closePanel();
                    return true;
                }
                return false;
            }
        });

        try {
            wm.addView(panel, panelLp);
            panel.setVisibility(View.GONE);
        } catch (Throwable ignored) {
        }
    }

    private boolean keyguardLocked() {
        try {
            android.app.KeyguardManager km =
                    (android.app.KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            return km != null && km.isKeyguardLocked();
        } catch (Throwable t) {
            return false;
        }
    }

    private void showPanel(final String text) {
        if (text == null || text.trim().isEmpty()) return;
        showPanel(text, false);
    }

    /** online = the answer came from the cloud, so the panel says so. */
    private void showPanel(final String text, final boolean online) {
        if (LockPanelActivity.current != null) {
            LockPanelActivity.current.setStatus(text);
            return;
        }
        if (keyguardLocked()) {
            // an overlay can never show over the keyguard, so open the real window
            try {
                android.content.Intent li = new android.content.Intent(
                        this, LockPanelActivity.class);
                li.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(li);
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (LockPanelActivity.current != null)
                            LockPanelActivity.current.setStatus(text);
                    }
                }, 400);
                return;
            } catch (Throwable ignored) {
            }
        }
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (panel == null) return;
                bodyView.setText(text);
                if (onlinePill != null) {
                    onlinePill.setVisibility(online ? View.VISIBLE : View.GONE);
                }
                boolean wasHidden = panel.getVisibility() != View.VISIBLE;
                panel.setVisibility(View.VISIBLE);
                if (wasHidden) {
                    // pops out of the bubble: small and low, then overshoots into place
                    panel.setScaleX(0.86f);
                    panel.setScaleY(0.86f);
                    panel.setAlpha(0f);
                    panel.setTranslationY(dp(18));
                    panel.animate().scaleX(1f).scaleY(1f).alpha(1f).translationY(0f)
                            .setDuration(260)
                            .setInterpolator(
                                    new android.view.animation.OvershootInterpolator(0.8f))
                            .start();
                }
                if (bubble != null) bubble.setVisibility(View.GONE);
            }
        });
        ui.removeCallbacks(idleClose);
    }

    /** Nothing said, nothing typed for a while - the panel gets out of the way. */
    private final Runnable idleClose = new Runnable() {
        @Override
        public void run() {
            return;   // the panel closes only when you tap outside it
            // (kept as a no-op so the existing callbacks stay harmless)
        }
    };

    private final Runnable unusedIdleClose = new Runnable() {
        @Override
        public void run() {
            if (listening || speaking) {
                ui.postDelayed(this, 2000);
                return;
            }
            closePanel();
        }
    };

    private void closePanel() {
        try {
            commands.reset();   // closing the panel drops any pending question
        } catch (Throwable ignored) {
        }
        ui.removeCallbacks(idleClose);
        destroyRecognizer();
        setListening(false);
        listenAfterSpeak = false;
        speaking = false;
        ui.removeCallbacks(afterSpeak);
        try {
            tts.stop();
        } catch (Throwable ignored) {
        }
        commands.clearPending();
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (panel != null) panel.setVisibility(View.GONE);
                if (bubble != null && bubbleWanted) {
                    bubble.setVisibility(View.VISIBLE);
                    bubble.setAlpha(1f);
                }
            }
        });
        scheduleFade();
        wake.resume();
    }

    private void hideBubbleForGood() {
        bubbleWanted = false;
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (bubble != null) bubble.setVisibility(View.GONE);
            }
        });
        showPanel("Bubble hidden. Say \"ok panther\" to talk, or open Panther and tap Show bubble.");
    }

    /** Typing happens in a real window, because a floating one cannot take a keyboard. */
    private void openAsk() {
        if (listening) {
            destroyRecognizer();
            setListening(false);
        }
        ui.removeCallbacks(afterSpeak);
        try {
            tts.stop();
        } catch (Throwable ignored) {
        }
        // an overlay window draws on top of the keyboard, so hide it while typing
        ui.post(new Runnable() {
            @Override
            public void run() {
                if (panel != null) panel.setVisibility(View.GONE);
            }
        });
        try {
            Intent i = new Intent(this, AskActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
            startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- speech

    private void onBubbleTap() {
        showPanel("Listening…");
        startListening();
    }

    private void handleWake(String trailing) {
        wake.pause();
        String t = trailing == null ? "" : trailing.trim();
        showPanel("Listening…");
        if (t.length() > 2) {
            handleText(t);
            return;
        }
        startListening();
    }

    private void handleText(String text) {
        if (text == null || text.trim().isEmpty()) return;
        String t = text.trim();
        heard = t;
        Commands.Reply r = null;
        if (commands.hasPending()) {
            r = commands.resolvePending(t);
            if (r == null) {
                commands.clearPending();   // not an answer: run it as a new command
            }
        }
        if (r == null) r = commands.handle(t);
        // show exactly what is being said, not a shorter label
        showPanel(heard.isEmpty() ? r.say : ("\u201c" + heard + "\u201d\n\n" + r.say));
        // a guess is worse than asking: when online, let the model name the command
        boolean weak = r.say != null && (r.say.startsWith("Sorry, I didn't get that")
                || r.say.startsWith("I can't answer general questions"));
        if (weak && AiClient.enabled(this)) {
            showPanel("Thinking\u2026", true);
            final String q = t;
            final boolean hi = Commands.isHindi(q);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final String routed = AiClient.route(AssistantService.this, q, hi);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (routed == null) {
                                showPanel(AiClient.explain(null), true);
                                return;
                            }
                            if (routed.startsWith("ERR:")) {
                                showPanel(AiClient.explain(routed), true);
                                return;
                            }
                            String body = routed.trim();
                            if (body.regionMatches(true, 0, "CMD:", 0, 4)) {
                                String cmd = body.substring(4).trim();
                                Commands.Reply local = commands.handle(cmd);
                                showPanel(local.say, true);
                                speak(local.say, local.ask);
                                return;
                            }
                            showPanel(body, true);
                            speak(body, false);
                        }
                    });
                }
            }, "ai-route").start();
            return;
        }

        // nothing local matched: ask the cloud model, if a key is set
        if (r.say != null && r.say.startsWith("I can't answer general questions")
                && AiClient.enabled(this)) {
            showPanel("Thinking\u2026", true);
            final String q = t;
            final boolean hi = Commands.isHindi(q);
            new Thread(new Runnable() {
                @Override
                public void run() {
                    final String answer = AiClient.ask(AssistantService.this, q, hi);
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            if (answer == null) {
                                showPanel(AiClient.explain(null), true);
                                return;
                            }
                            if (answer.startsWith("ERR:")) {
                                showPanel(AiClient.explain(answer), true);
                                return;
                            }
                            showPanel(answer, true);
                            speak(answer, false);
                        }
                    });
                }
            }, "ai-ask").start();
            return;
        }

        // a question always reopens the mic, whatever the reply flagged
        boolean asksBack = r.say != null && r.say.trim().endsWith("?");
        speak(r.say, r.ask || asksBack);
    }

    private final Runnable listenWatchdog = new Runnable() {
        @Override
        public void run() {
            if (!listening) return;
            destroyRecognizer();
            setListening(false);
            showPanel("I didn't hear you.");
            wake.resume();
        }
    };

    private static float[] average(java.util.List<float[]> list) {
        if (list.isEmpty()) return null;
        int n = list.get(0).length;
        float[] out = new float[n];
        for (float[] v : list) {
            for (int i = 0; i < Math.min(n, v.length); i++) out[i] += v[i];
        }
        for (int i = 0; i < n; i++) out[i] /= list.size();
        return out;
    }

    private boolean isOnline() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                    getSystemService(CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            android.net.Network n = cm.getActiveNetwork();
            if (n == null) return false;
            android.net.NetworkCapabilities c = cm.getNetworkCapabilities(n);
            if (c == null) return false;
            if (c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                return true;
            return c.hasCapability(
                    android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable t) {
            return false;
        }
    }

    private void setListening(boolean on) {
        listening = on;
        ui.removeCallbacks(listenWatchdog);
        if (wave != null) {
            wave.setVisibility(on ? View.VISIBLE : View.GONE);
            if (!on) wave.push(0f);
        }
        ui.removeCallbacks(tick);
        if (on) ui.post(tick);
    }

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!listening || wave == null) return;
            long now = System.currentTimeMillis();
            float level = 0f;
            // only draw what the microphone actually reported, and drop to the
            // floor as soon as the reports stop
            if (now - lastRmsAt < 250) {
                level = (lastRms + 2f) / 12f;
            }
            wave.push(level);
            ui.postDelayed(this, 70);
        }
    };

    private boolean onDevice() {
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                return SpeechRecognizer.isOnDeviceRecognitionAvailable(this);
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private final Runnable startRecognizer = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            listenStartedAt = System.currentTimeMillis();
            try {
                boolean offline = !isOnline() || forceOnDevice;
                if (Build.VERSION.SDK_INT >= 33 && offline && onDevice()) {
                    sr = SpeechRecognizer.createOnDeviceSpeechRecognizer(AssistantService.this);
                } else {
                    sr = SpeechRecognizer.createSpeechRecognizer(AssistantService.this);
                }
                sr.setRecognitionListener(AssistantService.this);

                Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                        RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
                // always English-India: it transcribes Hindi speech fine, and a missing
                // Hindi pack would fail instantly if we asked for hi-IN
                // Google transcribes one language per request. Follow the language you
                // have been speaking: two Hindi sentences in a row and it switches.
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE,
                        hindiStreak >= 2 ? "hi-IN" : "en-IN");

                // Android 14 lets the recogniser switch language by itself, mid-sentence.
                // This is how Gemini handles Hinglish; older versions ignore the extras.
                if (Build.VERSION.SDK_INT >= 34) {
                    java.util.ArrayList<String> langs = new java.util.ArrayList<String>();
                    langs.add("en-IN");
                    langs.add("hi-IN");
                    langs.add("gu-IN");
                    i.putExtra("android.speech.extra.ENABLE_LANGUAGE_DETECTION", true);
                    i.putStringArrayListExtra(
                            "android.speech.extra.LANGUAGE_DETECTION_ALLOWED_LANGUAGES", langs);
                    i.putExtra("android.speech.extra.ENABLE_LANGUAGE_SWITCH", "balanced");
                    i.putStringArrayListExtra(
                            "android.speech.extra.LANGUAGE_SWITCH_ALLOWED_LANGUAGES", langs);
                }
                i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
                i.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offline);
                i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
                i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
                // feed the recogniser the names it keeps getting wrong: apps, contacts,
                // and the words that make up our own commands
                try {
                    java.util.ArrayList<String> bias = new java.util.ArrayList<String>();
                    bias.add("ok panther"); bias.add("ok mate");
                    bias.add("yes"); bias.add("no"); bias.add("cancel");
                    // the Hindi words the recogniser keeps turning into English ones
                    bias.add("andhera"); bias.add("roshni"); bias.add("chalao"); bias.add("bajao");
                    bias.add("kholo"); bias.add("band karo"); bias.add("awaaz"); bias.add("badhao");
                    bias.add("kam karo"); bias.add("alarm lagao"); bias.add("utha dena");
                    bias.add("message bhejo"); bias.add("call karo"); bias.add("bhai"); bias.add("yaar");
                    bias.add("torch"); bias.add("volume"); bias.add("alarm"); bias.add("timer");
                    bias.add("whatsapp"); bias.add("melody player"); bias.add("playlist");
                    android.content.pm.PackageManager pm = getPackageManager();
                    android.content.Intent launcher = new android.content.Intent(
                            android.content.Intent.ACTION_MAIN, null);
                    launcher.addCategory(android.content.Intent.CATEGORY_LAUNCHER);
                    int n = 0;
                    for (android.content.pm.ResolveInfo ri : pm.queryIntentActivities(launcher, 0)) {
                        if (n++ > 40) break;
                        String label = String.valueOf(ri.loadLabel(pm));
                        if (label.length() > 1) bias.add(label);
                    }
                    try {
                        android.database.Cursor cc = getContentResolver().query(
                                android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                                new String[]{android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME},
                                null, null, null);
                        if (cc != null) {
                            int seen = 0;
                            while (cc.moveToNext() && seen < 60) {
                                String cn = cc.getString(0);
                                if (cn != null && cn.trim().length() > 1 && !bias.contains(cn)) {
                                    bias.add(cn);
                                    seen++;
                                }
                            }
                            cc.close();
                        }
                    } catch (Throwable ignored) {
                    }
                    i.putStringArrayListExtra("android.speech.extra.BIASING_STRINGS", bias);
                } catch (Throwable ignored) {
                }
                // wait a beat longer before deciding you have finished talking
                i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L);
                i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1400L);
                sr.startListening(i);
            } catch (Throwable t) {
                destroyRecognizer();
                setListening(false);
                showPanel("I didn't hear you.");
                speak("I didn't hear you.", false);
            }
        }
    };

    private void startListening() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            showPanel("No speech service. Install Speech Services by Google, "
                    + "then download the offline English (India) pack.");
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            showPanel("Microphone blocked. Open Panther and grant it.");
            return;
        }
        ui.removeCallbacks(afterSpeak);
        listenAfterSpeak = false;
        try {
            tts.stop();
        } catch (Throwable ignored) {
        }
        wake.pause();
        destroyRecognizer();
        lastRms = -2f;
        lastRmsAt = 0L;
        setListening(true);
        showPanel("Listening…");
        ui.postDelayed(listenWatchdog, 12000);
        ui.postDelayed(startRecognizer, 120);
    }

    private void destroyRecognizer() {
        if (sr == null) return;
        try {
            sr.setRecognitionListener(null);   // stops cancel() firing a fake error
        } catch (Throwable ignored) {
        }
        try {
            sr.cancel();
        } catch (Throwable ignored) {
        }
        try {
            sr.destroy();
        } catch (Throwable ignored) {
        }
        sr = null;
    }

    private final Runnable afterSpeak = new Runnable() {
        @Override
        public void run() {
            if (destroyed || listening) return;
            speaking = false;
            if (listenAfterSpeak) {
                listenAfterSpeak = false;
                startListening();
            } else {
                setListening(false);
                wakeHoldUntil = System.currentTimeMillis() + 2000;
                wake.resume();
                ui.removeCallbacks(idleClose);
            }
        }
    };

    private void speak(String s, boolean thenListen) {
        listenAfterSpeak = thenListen;
        ui.removeCallbacks(afterSpeak);
        if (!ttsReady) {
            ui.postDelayed(afterSpeak, thenListen ? 1500 : 2500);
            return;
        }
        wake.pause();
        speaking = true;
        try {
            // the voice follows whatever language the answer is written in
            boolean replyHindi = Commands.isHindi(s);
            tts.setLanguage(replyHindi ? new Locale("hi", "IN") : new Locale("en", "IN"));
        } catch (Throwable ignored) {
        }
        int res;
        try {
            res = tts.speak(s, TextToSpeech.QUEUE_FLUSH, null, "reply");
        } catch (Throwable ignored) {
            res = TextToSpeech.ERROR;
        }
        if (res != TextToSpeech.SUCCESS) {
            speaking = false;
            listenAfterSpeak = false;
            wake.resume();
            return;
        }
        // safety net if onDone never arrives - sized to the length of the sentence
        long ms = 4000L + (s == null ? 0 : s.length()) * 95L;
        if (ms > 90000L) ms = 90000L;
        ui.postDelayed(afterSpeak, ms);
    }

    @Override
    public void onInit(int status) {
        if (status != TextToSpeech.SUCCESS) return;
        ttsReady = true;
        try {
            int res = tts.setLanguage(new Locale("en", "IN"));
            if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                tts.setLanguage(Locale.US);
            }
            tts.setSpeechRate(1.0f);
            tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                @Override
                public void onStart(String id) {
                }

                @Override
                public void onDone(String id) {
                    if (listening) return;      // we stopped it to listen, not to finish
                    ui.removeCallbacks(afterSpeak);
                    ui.post(afterSpeak);
                }

                @Override
                public void onError(String id) {
                    if (listening) return;
                    ui.removeCallbacks(afterSpeak);
                    ui.post(afterSpeak);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onReadyForSpeech(Bundle params) {
    }

    @Override
    public void onBeginningOfSpeech() {
    }

    @Override
    public void onRmsChanged(float rmsdB) {
        lastRms = rmsdB;
        lastRmsAt = System.currentTimeMillis();
    }

    @Override
    public void onBufferReceived(byte[] buffer) {
    }

    @Override
    public void onEndOfSpeech() {
    }

    @Override
    public void onError(int error) {
        destroyRecognizer();
        setListening(false);

        boolean early = System.currentTimeMillis() - listenStartedAt < 1800;
        if (early && listenRetry == 0
                && error != SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
            listenRetry++;
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    startListening();
                }
            }, 400);
            return;
        }

        if (error == SpeechRecognizer.ERROR_CLIENT) {
            wake.resume();
            return;
        }
        String msg;
        switch (error) {
            case SpeechRecognizer.ERROR_NETWORK:
            case SpeechRecognizer.ERROR_NETWORK_TIMEOUT:
                if (!forceOnDevice && onDevice()) {
                    forceOnDevice = true;      // cloud failed: use the on-device model
                    ui.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            startListening();
                        }
                    }, 300);
                    return;
                }
                msg = "The offline speech pack is missing. Download it in system settings.";
                break;
            case SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE:
                msg = "That language isn't installed for offline speech.";
                break;
            case SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS:
                msg = "The microphone permission is missing.";
                break;
            case SpeechRecognizer.ERROR_RECOGNIZER_BUSY:
                msg = "Give me a second.";
                break;
            default:
                msg = "I didn't hear you.";
        }
        showPanel(msg);
        speak(msg, false);
    }

    @Override
    public void onResults(Bundle results) {
        ArrayList<String> list = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        destroyRecognizer();
        setListening(false);
        if (list == null || list.isEmpty()) {
            showPanel("I didn't hear you.");
            speak("I didn't hear you.", false);
            return;
        }
        // the first guess is not always the best one: prefer a wording that reads as a command
        String heard = null;
        for (int i = 0; i < Math.min(4, list.size()); i++) {
            String h = list.get(i);
            if (h == null || h.trim().isEmpty()) continue;
            String low = h.trim().toLowerCase(java.util.Locale.ROOT);
            boolean looksCommand = low.matches("^(open|launch|start|play|put on|call|phone|ring|dial"
                    + "|message|send|text|sms|whatsapp|tell|set|turn|switch|increase|decrease"
                    + "|raise|lower|volume|torch|flashlight|alarm|timer|cancel|remind|wifi|wi fi"
                    + "|bluetooth|airplane|battery|time|date|what|who|how|when|where|next|previous"
                    + "|pause|stop|resume|screenshot|settings|ok panther|okay panther)\\b.*");
            if (looksCommand) {
                heard = h;
                break;
            }
            if (heard == null) heard = h;
        }
        if (heard == null || heard.trim().isEmpty()) {
            showPanel("I didn't hear you.");
            speak("I didn't hear you.", false);
            return;
        }
        lastHindi = Commands.isHindi(heard);
        hindiStreak = lastHindi ? hindiStreak + 1 : 0;
        handleText(heard);
    }

    @Override
    public void onPartialResults(Bundle partialResults) {
        ArrayList<String> list = partialResults.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (list != null && !list.isEmpty()) {
            final String t = list.get(0);
            ui.post(new Runnable() {
                @Override
                public void run() {
                    if (bodyView != null && panel != null
                            && panel.getVisibility() == View.VISIBLE && listening) {
                        bodyView.setText(t);
                    }
                }
            });
        }
    }

    @Override
    public void onEvent(int eventType, Bundle params) {
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        ui.removeCallbacksAndMessages(null);
        destroyRecognizer();
        if (wake != null) wake.stop();
        if (tts != null) {
            try {
                tts.stop();
                tts.shutdown();
            } catch (Throwable ignored) {
            }
        }
        try {
            if (bubble != null) wm.removeView(bubble);
            if (panel != null) wm.removeView(panel);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}
