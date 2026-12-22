package com.keshav.offlineassistant;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.AssetManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.SpeakerModel;
import org.vosk.Recognizer;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

/** Offline keyword spotter for "ok panther" / "ok mate". Nothing leaves the phone. */
public class WakeEngine {

    public volatile float[] lastSpk;

    public interface Listener {
        void onWake(String trailingCommand);

        void onStatus(String status);
    }

    private static final int RATE = 16000;
    private static final String ASSET_DIR = "model";
    private static final String READY = ".ready";

    private final Context ctx;
    private final Listener listener;

    private volatile Model model;
    private volatile SpeakerModel spkModel;
    private static volatile Model sModel;
    private volatile AudioRecord liveRecord;
    private volatile boolean running;
    private volatile boolean closed;
    private volatile boolean paused;
    private volatile boolean screenOn = true;
    private BroadcastReceiver screenReceiver;
    private Thread thread;
    private long lastWakeAt;

    public WakeEngine(Context c, Listener l) {
        this.ctx = c.getApplicationContext();
        this.listener = l;
    }

    public void start() {
        if (closed) return;
        registerScreenReceiver();
        if (model != null) {
            startLoop();
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                loadModel();
            }
        }, "vosk-load").start();
    }

    /** Loads the wake model while the app is open, so Start is instant. */
    public static void preload(final Context c) {
        if (sModel != null) return;
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File dir = new File(app.getFilesDir(), "wake-model");
                    if (!new File(dir, READY).exists()) return;   // not extracted yet
                    sModel = new Model(dir.getAbsolutePath());
                } catch (Throwable ignored) {
                }
            }
        }, "model-preload").start();
    }

    private void loadModel() {
        try {
            if (sModel != null) {
                model = sModel;
                listener.onStatus("ready");
                startLoop();
                return;
            }
            listener.onStatus("loading");
            File dir = new File(ctx.getFilesDir(), "wake-model");
            File ready = new File(dir, READY);
            if (!ready.exists()) {
                deleteTree(dir);
                if (!dir.exists() && !dir.mkdirs()) throw new IOException("cannot create " + dir);
                copyAssetDir(ASSET_DIR, dir);
                if (!ready.createNewFile()) throw new IOException("cannot write marker");
            }
            Model m = new Model(dir.getAbsolutePath());

            try {
                File spkDir = new File(ctx.getFilesDir(), "model-spk");
                File spkReady = new File(spkDir, READY);
                if (!spkReady.exists()) {
                    deleteTree(spkDir);
                    spkDir.mkdirs();
                    copyAssetDir("model-spk", spkDir);
                    spkReady.createNewFile();
                }
                spkModel = new SpeakerModel(spkDir.getAbsolutePath());
            } catch (Throwable t) {
                spkModel = null;
            }
            if (closed) {
                m.close();
                return;
            }
            model = m;
            sModel = m;
            listener.onStatus("ready");
            startLoop();
        } catch (Throwable t) {
            listener.onStatus("model: " + t.getMessage());
        }
    }

    private void copyAssetDir(String path, File dest) throws IOException {
        AssetManager am = ctx.getAssets();
        String[] children = am.list(path);
        if (children == null || children.length == 0) {
            InputStream in = am.open(path);
            FileOutputStream out = new FileOutputStream(dest);
            try {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.flush();
            } finally {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
            return;
        }
        if (!dest.isDirectory() && !dest.mkdirs()) throw new IOException("cannot create " + dest);
        for (String c : children) {
            copyAssetDir(path + "/" + c, new File(dest, c));
        }
    }

    private void deleteTree(File f) {
        try {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteTree(k);
            f.delete();
        } catch (Throwable ignored) {
        }
    }

    private synchronized void startLoop() {
        if (running || model == null || closed || paused || !screenOn) return;
        running = true;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, "vosk-listen");
        thread.start();
    }

    public void pause() {
        paused = true;
        stopLoop();
    }

    public void resume() {
        paused = false;
        if (!closed && screenOn) startLoop();
    }

    private void stopLoop() {
        Thread t;
        synchronized (this) {
            if (!running) return;
            running = false;
            t = thread;
            thread = null;
        }
        AudioRecord live = liveRecord;
        if (live != null) {
            try {
                live.stop();
            } catch (Throwable ignored) {
            }
        }
        if (t != null) {
            try {
                t.join(200);
            } catch (Throwable ignored) {
            }
        }
    }

    private void registerScreenReceiver() {
        if (screenReceiver != null) return;
        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                String a = i == null ? "" : String.valueOf(i.getAction());
                if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                    screenOn = false;
                    stopLoop();
                } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                    screenOn = true;
                    if (!paused) startLoop();
                }
            }
        };
        try {
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_SCREEN_OFF);
            ctx.registerReceiver(screenReceiver, f);
        } catch (Throwable t) {
            screenReceiver = null;
        }
    }

    public void stop() {
        closed = true;
        stopLoop();
        try {
            if (screenReceiver != null) ctx.unregisterReceiver(screenReceiver);
        } catch (Throwable ignored) {
        }
        screenReceiver = null;
        try {
            if (model != null) model.close();
        } catch (Throwable ignored) {
        }
        model = null;
    }

    private void loop() {
        AudioRecord ar = null;
        Recognizer r = null;
        try {
            int min = AudioRecord.getMinBufferSize(RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            int bufBytes = Math.max(min, RATE);
            ar = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufBytes * 2);
            if (ar.getState() != AudioRecord.STATE_INITIALIZED) {
                listener.onStatus("mic busy");
                return;
            }
            r = spkModel != null ? new Recognizer(model, RATE, spkModel)
                    : new Recognizer(model, RATE);
            liveRecord = ar;
            ar.startRecording();
            byte[] buf = new byte[3200];
            while (running) {
                int n = ar.read(buf, 0, buf.length);
                if (n <= 0) {
                    if (n < 0) break;
                    continue;
                }
                // only trust finished phrases; partial guesses caused false wakes
                if (r.acceptWaveForm(buf, n)) check(r.getResult());
                if (!running) break;
            }
        } catch (Throwable t) {
            listener.onStatus("mic: " + t);
        } finally {
            liveRecord = null;
            try {
                if (ar != null) {
                    if (ar.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) ar.stop();
                    ar.release();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (r != null) r.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private void check(String json) {
        try {
            org.json.JSONArray arr = new org.json.JSONObject(json).optJSONArray("spk");
            if (arr != null && arr.length() > 0) {
                float[] v = new float[arr.length()];
                for (int k = 0; k < v.length; k++) v[k] = (float) arr.optDouble(k);
                lastSpk = v;
            }
        } catch (Throwable ignored) {
        }

        if (json == null || json.isEmpty()) return;
        String text;
        try {
            text = new JSONObject(json).optString("text", "");
        } catch (Throwable t) {
            return;
        }
        if (text.isEmpty()) return;

        String norm = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ").trim();
        if (norm.isEmpty()) return;

        String[] w = norm.split(" ");
        for (int i = 0; i < w.length; i++) {
            String a = w[i];
            boolean ok = a.equals("ok") || a.equals("okay") || a.equals("okey");
            if (!ok) continue;
            int limit = Math.min(w.length, i + 3);
            for (int j = i + 1; j < limit; j++) {
                String b = w[j];
                String pair = b + (j + 1 < w.length ? w[j + 1] : "");
                if (isPanther(b) || isMate(b)) {
                    fire(w, j + 1);
                    return;
                }
                // the model often splits it: "ok pan ther"
                if (isPanther(pair)) {
                    fire(w, j + 2);
                    return;
                }
            }
        }

        // the recogniser sometimes drops the "ok" - accept "panther"/"mate" alone at the start
        for (int i = 0; i < Math.min(2, w.length); i++) {
            if (isPanther(w[i])) {   // "mate" alone fires on ordinary speech and video audio
                fire(w, i + 1);
                return;
            }
        }
    }

    private static boolean isPanther(String s) {
        if (s.length() < 4) return false;
        return s.startsWith("panth") || s.startsWith("pant") || s.startsWith("pand")
                || s.startsWith("pent");
    }

    private static boolean isMate(String s) {
        return s.equals("mate");
    }

    private void fire(String[] words, int from) {
        long now = System.currentTimeMillis();
        if (now - lastWakeAt < 2500) return;
        lastWakeAt = now;
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < words.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(words[i]);
        }
        listener.onWake(sb.toString().trim());
    }
}
