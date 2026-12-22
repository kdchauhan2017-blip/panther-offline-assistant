package com.keshav.offlineassistant;

import android.content.Context;
import android.content.SharedPreferences;

/** Stores the voice fingerprints and decides whether a voice is one of them. */
public class VoiceId {

    private static final String PREF = "panther";
    private static final float SAME = 0.85f;    // close enough to be the same person
    private static final float MATCH = 0.72f;   // close enough to be allowed in

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static boolean enabled(Context c) {
        return prefs(c).getBoolean("voiceid", false);
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("voiceid", on).apply();
    }

    public static int count(Context c) {
        String s = prefs(c).getString("voiceprints", "");
        if (s.isEmpty()) return 0;
        return s.split(";").length;
    }

    /** Adds a fingerprint, or replaces the existing one if it is the same voice. */
    public static String add(Context c, float[] v) {
        if (v == null || v.length == 0) return "I couldn't hear your voice clearly.";
        String stored = prefs(c).getString("voiceprints", "");
        StringBuilder out = new StringBuilder();
        boolean replaced = false;
        if (!stored.isEmpty()) {
            for (String entry : stored.split(";")) {
                if (entry.isEmpty()) continue;
                float[] old = parse(entry);
                if (old != null && cosine(old, v) >= SAME) {
                    if (!replaced) out.append(join(v));
                    replaced = true;            // drop the old one
                } else {
                    if (out.length() > 0) out.append(';');
                    out.append(entry);
                }
            }
        }
        if (!replaced) {
            if (out.length() > 0) out.append(';');
            out.append(join(v));
        }
        prefs(c).edit().putString("voiceprints", out.toString()).apply();
        return replaced ? "Same voice as before, replaced it." : "Voice saved.";
    }

    /** Best similarity against any stored fingerprint, or -1 if none stored. */
    public static float best(Context c, float[] v) {
        String stored = prefs(c).getString("voiceprints", "");
        if (stored.isEmpty() || v == null) return -1f;
        float best = -1f;
        for (String entry : stored.split(";")) {
            float[] old = parse(entry);
            if (old == null) continue;
            float s = cosine(old, v);
            if (s > best) best = s;
        }
        return best;
    }

    public static boolean allowed(Context c, float[] v) {
        if (!enabled(c)) return true;
        if (count(c) == 0) return true;        // nothing enrolled: never lock out
        if (v == null) return true;            // too short to measure: fail open
        return best(c, v) >= MATCH;
    }

    public static void clear(Context c) {
        prefs(c).edit().remove("voiceprints").apply();
    }

    private static float cosine(float[] a, float[] b) {
        if (a.length != b.length) return -1;
        double dot = 0, na = 0, nb = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        if (na == 0 || nb == 0) return -1;
        return (float) (dot / Math.sqrt(na) / Math.sqrt(nb));
    }

    private static String join(float[] v) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.length; i++) {
            if (i > 0) sb.append(',');
            sb.append(v[i]);
        }
        return sb.toString();
    }

    private static float[] parse(String entry) {
        try {
            String[] parts = entry.split(",");
            float[] v = new float[parts.length];
            for (int i = 0; i < parts.length; i++) v[i] = Float.parseFloat(parts[i]);
            return v;
        } catch (Throwable t) {
            return null;
        }
    }
}
