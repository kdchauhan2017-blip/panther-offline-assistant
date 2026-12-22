package com.keshav.offlineassistant;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * The fallback brain: instead of matching keywords, it compares the meaning of
 * what you said against example phrasings, so wordings nobody wrote a rule for
 * still land on the right command.
 */
public class IntentMatcher {

    private static final String[][] SEEDS = {
            {"TORCH_ON", "turn on the torch", "switch on the flashlight", "flashlight on",
                    "it is dark in here", "turn the light on", "torch chalu karo",
                    "flashlight jalao", "turn my flashlight on", "need some light",
                    "andhera hai", "light jalao", "torch chalao", "kamre mein roshni karo"},
            {"TORCH_OFF", "turn off the torch", "switch the flashlight off", "flashlight off",
                    "torch band karo", "light off karo", "turn the light off", "kill the torch",
                    "light bujha do", "roshni band karo", "torch bujhao"},
            {"VOLUME_UP", "turn the volume up", "make it louder", "increase the sound",
                    "raise the volume", "sound is too low", "awaaz badhao", "volume tez karo",
                    "i can barely hear it", "sunai nahi de raha", "volume badhao",
                    "awaaz up karo"},
            {"VOLUME_DOWN", "turn the volume down", "make it quieter", "lower the sound",
                    "reduce the volume", "sound is too loud", "awaaz kam karo",
                    "volume kam karo", "that is too loud", "awaaz dheemi karo",
                    "bahut tez hai"},
            {"MUTE", "mute the sound", "mute it", "silence the phone", "awaaz band karo",
                    "put it on silent", "silent kar do", "mute kar do", "awaaz band"},
            {"UNMUTE", "unmute", "turn the sound back on", "awaaz chalu karo",
                    "i want to hear again", "awaaz wapas lao", "awaaz on karo"},
            {"VOLUME_MAX", "set volume to maximum", "max volume", "full volume", "loudest",
                    "turn it all the way up", "poori awaaz karo", "full volume karo"},
            {"TIME", "what time is it", "tell me the time", "what is the time now",
                    "kitna baja hai", "time kya hua", "got the time", "samay kya hua",
                    "time batao"},
            {"DATE", "what is today's date", "what is the date", "aaj ki tareekh",
                    "which day is it", "aaj kaunsi tareekh hai", "date batao"},
            {"BATTERY", "how much battery is left", "battery percentage", "kitni battery hai",
                    "phone battery level", "am i running low on charge",
                    "battery kitni bachi hai", "battery batao"},
            {"WIFI", "turn on wifi", "switch on the wifi", "wifi on karo", "connect to wifi",
                    "enable wireless", "wifi chalu karo", "wifi laga do"},
            {"BLUETOOTH", "turn on bluetooth", "bluetooth on karo", "switch bluetooth on",
                    "enable bluetooth", "bluetooth chalu karo", "bluetooth laga do"},
            {"PLAY", "play some music", "resume the music", "start playing", "gana bajao",
                    "put some music on", "music chalao", "gaana lagao", "gana chalao"},
            {"PAUSE", "pause the music", "stop the music", "pause it", "gana roko",
                    "hold the song", "gana band karo", "music roko", "pause kar do"},
            {"NEXT", "next song", "skip this track", "agla gana", "play the next one"},
            {"PREVIOUS", "previous song", "go back a track", "pichla gana", "last song"},
            {"HELP", "what can you do", "help me", "what are your commands",
                    "tum kya kar sakte ho", "how do i use you", "madad karo",
                    "kya kya kar sakte ho"},
            {"GREETING", "hello", "hi there", "hey", "namaste", "kaise ho", "good morning"}
    };

    private final Context ctx;
    private final Embedder embedder = new Embedder();
    private final List<String> intents = new ArrayList<String>();
    private final List<float[]> vectors = new ArrayList<float[]>();
    private volatile boolean built = false;
    private volatile boolean failed = false;

    public IntentMatcher(Context c) {
        this.ctx = c.getApplicationContext();
    }

    /** Run this off the main thread; it takes a second or two the first time. */
    public void warmUp() {
        if (built || failed) return;
        if (!embedder.load(ctx)) {
            failed = true;
            return;
        }
        for (String[] row : SEEDS) {
            for (int i = 1; i < row.length; i++) {
                float[] v = embedder.embed(Translit.toLatin(row[i]));
                if (v == null) {
                    failed = true;
                    return;
                }
                intents.add(row[0]);
                vectors.add(v);
            }
        }
        built = true;
    }

    public boolean ready() {
        return built;
    }

    /** Returns a plain phrase the rule engine already understands, or null. */
    public String match(String text) {
        if (!built) return null;
        float[] q = embedder.embed(Translit.toLatin(text));
        if (q == null) return null;

        double best = -1, second = -1;
        String bestIntent = null;
        for (int i = 0; i < vectors.size(); i++) {
            double s = Embedder.cosine(q, vectors.get(i));
            if (s > best) {
                second = best;
                best = s;
                bestIntent = intents.get(i);
            } else if (s > second) {
                second = s;
            }
        }
        if (bestIntent == null) return null;
        if (best < 0.55 || best - second < 0.02) return null;
        return canonical(bestIntent);
    }

    private static String canonical(String intent) {
        if ("TORCH_ON".equals(intent)) return "torch on";
        if ("TORCH_OFF".equals(intent)) return "torch off";
        if ("VOLUME_UP".equals(intent)) return "volume up";
        if ("VOLUME_DOWN".equals(intent)) return "volume down";
        if ("MUTE".equals(intent)) return "mute";
        if ("UNMUTE".equals(intent)) return "unmute";
        if ("VOLUME_MAX".equals(intent)) return "volume max";
        if ("TIME".equals(intent)) return "what is the time";
        if ("DATE".equals(intent)) return "what is the date";
        if ("BATTERY".equals(intent)) return "battery";
        if ("WIFI".equals(intent)) return "wifi on";
        if ("BLUETOOTH".equals(intent)) return "bluetooth on";
        if ("PLAY".equals(intent)) return "play music";
        if ("PAUSE".equals(intent)) return "pause music";
        if ("NEXT".equals(intent)) return "next song";
        if ("PREVIOUS".equals(intent)) return "previous song";
        if ("HELP".equals(intent)) return "help";
        if ("GREETING".equals(intent)) return "hello";
        return null;
    }
}
