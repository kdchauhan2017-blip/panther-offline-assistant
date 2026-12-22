package com.keshav.offlineassistant;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Answers free-form questions with whichever AI service the key belongs to.
 * Commands never touch this; it only runs when nothing local matched.
 */
public class AiClient {

    private static final String PREF = "panther";

    /** Guess the service from the shape of the key. */
    public static String detect(String key) {
        if (key == null) return "gemini";
        if (key.startsWith("AIza")) return "gemini";
        if (key.startsWith("gsk_")) return "groq";
        if (key.startsWith("sk-or-")) return "openrouter";
        if (key.startsWith("sk_")) return "sarvam";
        if (key.startsWith("sk-")) return "openai";
        if (key.startsWith("xai-")) return "grok";
        return "gemini";
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static String key(Context c) {
        String k = prefs(c).getString("aiKey", "");
        return k == null ? "" : k.trim();
    }

    public static void setKey(Context c, String k) {
        prefs(c).edit().putString("aiKey", k == null ? "" : k.trim()).apply();
    }

    public static String provider(Context c) {
        String p = prefs(c).getString("aiProvider", "auto");
        if (p == null || p.isEmpty() || p.equals("auto")) return detect(key(c));
        return p;
    }

    public static void setProvider(Context c, String p) {
        prefs(c).edit().putString("aiProvider", p == null ? "auto" : p).apply();
    }

    public static String model(Context c) {
        String m = prefs(c).getString("aiModel", "");
        return m == null ? "" : m.trim();
    }

    public static void setModel(Context c, String m) {
        prefs(c).edit().putString("aiModel", m == null ? "" : m.trim()).apply();
    }

    public static boolean enabled(Context c) {
        return prefs(c).getBoolean("aiAnswers", true) && !key(c).isEmpty();
    }

    public static void setEnabled(Context c, boolean on) {
        prefs(c).edit().putBoolean("aiAnswers", on).apply();
    }

    public static String[] chain(String p) {
        if ("gemini".equals(p)) return new String[]{"gemini-flash-lite-latest",
                "gemini-2.5-flash-lite", "gemini-flash-latest", "gemini-3.8-flash",
                "gemini-2.5-flash"};
        if ("openai".equals(p)) return new String[]{"gpt-4o-mini", "gpt-4.1-mini",
                "gpt-4o", "gpt-3.5-turbo"};
        if ("groq".equals(p)) return new String[]{"llama-3.1-8b-instant",
                "llama-3.3-70b-versatile", "mixtral-8x7b-32768"};
        if ("openrouter".equals(p)) return new String[]{
                "meta-llama/llama-3.1-8b-instruct:free", "mistralai/mistral-7b-instruct:free",
                "google/gemini-2.0-flash-exp:free"};
        if ("sarvam".equals(p)) return new String[]{"sarvam-105b", "sarvam-105b-conversations"};
        if ("grok".equals(p)) return new String[]{"grok-2-latest", "grok-beta"};
        return new String[]{"gpt-4o-mini"};
    }

    /** Plain words for the panel, instead of a raw status code. */
    public static String explain(String raw) {
        if (raw == null) return "I couldn't reach the internet. Check your connection.";
        String code = raw.startsWith("ERR:") ? raw.substring(4, Math.min(7, raw.length())) : "";
        String detail = raw.startsWith("ERR:") && raw.length() > 8 ? raw.substring(8) : "";
        if (code.startsWith("empty"))
            return "The AI returned an empty answer. Try again, or pick another service.";
        if (code.startsWith("reasoning"))
            return "That model spent its whole answer on thinking. Try a shorter question.";
        if (code.startsWith("timeout"))
            return "The AI took too long to answer. Try again in a moment.";
        if (code.startsWith("dns"))
            return "No internet connection right now.";
        if (code.startsWith("io"))
            return "The request didn't get through. Try again.";
        if (code.startsWith("400"))
            return "The service rejected the request \u2014 usually a wrong model name. "
                    + "Clear the model field and try again.";
        if (code.startsWith("401") || code.startsWith("403"))
            return "This key isn't accepted by that service. Check you picked the right one.";
        if (code.startsWith("404"))
            return "That model doesn't exist any more. Clear the model field and try again.";
        if (code.startsWith("429"))
            return "Too many requests for now. Wait a minute and ask again.";
        if (code.startsWith("500") || code.startsWith("503"))
            return "The AI service is busy right now. Try again in a moment.";
        if (!code.isEmpty() && !detail.isEmpty()) return detail;
        if (!code.isEmpty()) return "The service returned error " + code + ".";
        return raw;
    }

    private static boolean retryable(String r) {
        return r != null && (r.startsWith("ERR:400") || r.startsWith("ERR:404")
                || r.startsWith("ERR:429") || r.startsWith("ERR:500")
                || r.startsWith("ERR:503") || r.startsWith("ERR:timeout")
                || r.startsWith("ERR:empty"));
    }

    public static String defaultModel(String p) {
        if ("gemini".equals(p)) return "gemini-flash-lite-latest";
        if ("groq".equals(p)) return "llama-3.1-8b-instant";
        if ("openrouter".equals(p)) return "meta-llama/llama-3.1-8b-instruct:free";
        if ("sarvam".equals(p)) return "sarvam-105b";
        if ("grok".equals(p)) return "grok-2-latest";
        return "gpt-4o-mini";
    }

    /**
     * Asks the model to either name a phone command or answer the question.
     * Returns "CMD:<command>" or plain answer text, or null on failure.
     */
    public static String route(Context c, String question, boolean hindi) {
        String system = "You control an Android phone through short commands. If the request "
                + "is something the phone can do, reply with exactly one line starting CMD: "
                + "followed by the simplest command, e.g. CMD:open Instagram, CMD:torch on, "
                + "CMD:alarm at 6 30 am, CMD:call amma, CMD:play Kesariya, CMD:volume 50. "
                + "Otherwise reply with the answer in at most two sentences, no lists, no "
                + "markdown" + (hindi ? ", in Hindi." : ".") + " " + today();
        String r = askRaw(c, question, system);
        return r;
    }

    /** Blocking call - always run it off the main thread. Returns null on any failure. */
    public static String ask(Context c, String question, boolean hindi) {
        String k = key(c);
        if (k.isEmpty() || question == null || question.trim().isEmpty()) return null;
        String p = provider(c);
        String m = model(c).isEmpty() ? defaultModel(p) : model(c);

        String system = (hindi
                ? "\u0924\u0941\u092e \u092a\u0948\u0902\u0925\u0930 \u0939\u094b, \u091b\u094b\u091f\u093e \u0938\u0939\u093e\u092f\u0915\u0964 \u091b\u094b\u091f\u0947 \u0938\u0940\u0927\u0947 \u091c\u0935\u093e\u092c \u0939\u093f\u0902\u0926\u0940 \u092e\u0947\u0902 \u0926\u094b, \u0926\u094b \u0935\u093e\u0915\u094d\u092f \u0924\u0915\u0964"
                : "You are Panther, a small voice assistant on a phone. Answer briefly and "
                + "plainly in one or two short sentences, no markdown - it is read aloud.")
                + " " + today();

        String r = one(p, k, m, system, question);
        if (!retryable(r)) return r;

        String first = r;
        for (String next : chain(p)) {
            if (next.equals(m)) continue;
            if (r != null && r.startsWith("ERR:503")) {
                try { Thread.sleep(300); } catch (InterruptedException ignored) { }
            }
            r = one(p, k, next, system, question);
            if (!retryable(r)) return r;
        }
        return first;
    }

    private static String today() {
        java.text.SimpleDateFormat f =
                new java.text.SimpleDateFormat("EEEE, d MMMM yyyy", java.util.Locale.US);
        return "(Context: the current date is " + f.format(new java.util.Date())
                + ". Use it only if the question depends on the date, and never state it "
                + "unless asked.)";
    }

    private static String askRaw(Context c, String question, String system) {
        String k = key(c);
        if (k.isEmpty()) return null;
        String p = provider(c);
        String m = model(c).isEmpty() ? defaultModel(p) : model(c);
        String r = one(p, k, m, system, question);
        if (!retryable(r)) return r;
        String first = r;
        for (String next : chain(p)) {
            if (next.equals(m)) continue;
            if (r != null && r.startsWith("ERR:503")) {
                try { Thread.sleep(300); } catch (InterruptedException ignored) { }
            }
            r = one(p, k, next, system, question);
            if (!retryable(r)) return r;
        }
        return first;
    }

    private static String one(String p, String k, String model, String system, String question) {
        return "gemini".equals(p)
                ? gemini(k, model, system, question)
                : openAiStyle(p, k, model, system, question);
    }

    private static String gemini(String k, String model, String system, String question) {
        return gemini(k, model, system, question, true);
    }

    private static String gemini(String k, String model, String system, String question,
                                 boolean grounded) {
        HttpURLConnection conn = null;
        try {
            JSONObject content = new JSONObject().put("role", "user")
                    .put("parts", new JSONArray().put(new JSONObject().put("text", question)));
            JSONObject sys = new JSONObject().put("parts",
                    new JSONArray().put(new JSONObject().put("text", system)));
            JSONObject body = new JSONObject()
                    .put("contents", new JSONArray().put(content))
                    .put("systemInstruction", sys)
                    .put("generationConfig", new JSONObject()
                            .put("maxOutputTokens", 120).put("temperature", 0.4));
            if (grounded) {
                JSONObject tool = new JSONObject().put("google_search", new JSONObject());
                body.put("tools", new JSONArray().put(tool));
            }

            URL url = new URL("https://generativelanguage.googleapis.com/v1beta/models/"
                    + model + ":generateContent?key=" + k);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(9000);
            conn.setDoOutput(true);
            OutputStream os = conn.getOutputStream();
            os.write(body.toString().getBytes("UTF-8"));
            os.close();
            int code = conn.getResponseCode();
            if (code != 200) {
                String err = readError(conn);
                if (code == 400 && grounded) {
                    conn.disconnect();
                    return gemini(k, model, system, question, false);
                }
                return "ERR:" + code + (err.isEmpty() ? "" : " " + err);
            }

            String raw = read(conn);
            JSONArray cands = new JSONObject(raw).optJSONArray("candidates");
            if (cands == null || cands.length() == 0) return null;
            JSONObject cont = cands.getJSONObject(0).optJSONObject("content");
            if (cont == null) return null;
            JSONArray parts = cont.optJSONArray("parts");
            if (parts == null || parts.length() == 0) return "ERR:empty";
            String txt = clean(parts.getJSONObject(0).optString("text", ""));
            return txt == null ? "ERR:empty" : txt;
        } catch (java.net.SocketTimeoutException te) {
            return "ERR:timeout";
        } catch (java.net.UnknownHostException ue) {
            return "ERR:dns";
        } catch (Throwable t) {
            return "ERR:io";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String openAiStyle(String p, String k, String model,
                                      String system, String question) {
        HttpURLConnection conn = null;
        try {
            String base;
            if ("groq".equals(p)) base = "https://api.groq.com/openai/v1";
            else if ("openrouter".equals(p)) base = "https://openrouter.ai/api/v1";
            else if ("sarvam".equals(p)) base = "https://api.sarvam.ai/v1";
            else if ("grok".equals(p)) base = "https://api.x.ai/v1";
            else base = "https://api.openai.com/v1";

            JSONArray msgs = new JSONArray()
                    .put(new JSONObject().put("role", "system").put("content", system))
                    .put(new JSONObject().put("role", "user").put("content", question));
            JSONObject body = new JSONObject()
                    .put("model", model)
                    .put("messages", msgs)
                    .put("max_tokens", "sarvam".equals(p) ? 1200 : 400)
                    .put("temperature", 0.6);

            URL url = new URL(base + "/chat/completions");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if ("sarvam".equals(p)) {
                conn.setRequestProperty("api-subscription-key", k);
            } else {
                conn.setRequestProperty("Authorization", "Bearer " + k);
            }
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(9000);
            conn.setDoOutput(true);
            OutputStream os = conn.getOutputStream();
            os.write(body.toString().getBytes("UTF-8"));
            os.close();
            if (conn.getResponseCode() != 200) return null;

            String raw = read(conn);
            JSONArray choices = new JSONObject(raw).optJSONArray("choices");
            if (choices == null || choices.length() == 0) return "ERR:empty";
            JSONObject msg = choices.getJSONObject(0).optJSONObject("message");
            if (msg == null) return "ERR:empty";
            String content = clean(msg.optString("content", ""));
            if (content == null) {
                // reasoning models sometimes spend the whole budget thinking
                if (msg.optString("reasoning_content", "").length() > 0) return "ERR:reasoning";
                return "ERR:empty";
            }
            return content;
        } catch (java.net.SocketTimeoutException te) {
            return "ERR:timeout";
        } catch (java.net.UnknownHostException ue) {
            return "ERR:dns";
        } catch (Throwable t) {
            return "ERR:io";
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readError(HttpURLConnection conn) {
        try {
            java.io.InputStream es = conn.getErrorStream();
            if (es == null) return "";
            BufferedReader br = new BufferedReader(new InputStreamReader(es, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = br.readLine()) != null) sb.append(line);
            br.close();
            String body = sb.toString();
            JSONObject o = new JSONObject(body);
            JSONObject e = o.optJSONObject("error");
            if (e != null) {
                String m = e.optString("message", "");
                if (!m.isEmpty()) return m.length() > 90 ? m.substring(0, 90) : m;
            }
            return body.length() > 90 ? body.substring(0, 90) : body;
        } catch (Throwable t) {
            return "";
        }
    }

    private static String read(HttpURLConnection conn) throws Exception {
        StringBuilder sb = new StringBuilder();
        BufferedReader br = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), "UTF-8"));
        String line;
        while ((line = br.readLine()) != null) sb.append(line);
        br.close();
        return sb.toString();
    }

    private static String clean(String s) {
        if (s == null) return null;
        String t = s.trim().replace("**", "").replace("##", "").replace("`", "");
        if (t.isEmpty() || t.equalsIgnoreCase("null") || t.equalsIgnoreCase("undefined"))
            return null;
        return t;
    }
}
