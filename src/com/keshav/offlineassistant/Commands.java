package com.keshav.offlineassistant;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.provider.AlarmClock;
import android.provider.ContactsContract;
import android.provider.Settings;
import android.view.KeyEvent;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Fully offline, rule based command engine. */
public class Commands {

    public static class Reply {
        public final String show;
        public final String say;
        /** true when Panther is asking a question and should listen again by itself. */
        public final boolean ask;

        public Reply(String both) {
            this(both, both, false);
        }

        public Reply(String show, String say) {
            this(show, say, false);
        }

        public Reply(String show, String say, boolean ask) {
            this.show = show;
            this.say = say;
            this.ask = ask;
        }
    }

    private final Context ctx;
    private final List<String[]> apps = new ArrayList<String[]>();
    private final CameraManager cam;
    private final Music music;
    private String lastError = "";
    private IntentMatcher matcher;
    private boolean modelPass = false;
    private boolean awaitingCallName = false;
    private boolean multiPass = false;
    private boolean awaitingMessageName = false;
    private String pendingBody = "";
    private String pendingApp = null;
    private boolean awaitingMsgConfirm = false;
    private boolean awaitingMsgBody = false;
    private String msgNumber = null;
    private String msgName = null;
    private String msgBody = "";
    private String msgApp = null;
    private int confirmTries = 0;
    private long appsLoadedAt = 0;

    private String pendingNumber;
    private String pendingName;

    public Commands(Context c) {
        this.ctx = c;
        this.cam = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
        loadApps();
        this.music = new Music(c, this);
    }

    private void loadApps() {
        apps.clear();
        PackageManager pm = ctx.getPackageManager();
        java.util.HashSet<String> seen = new java.util.HashSet<String>();

        try {
            Intent i = new Intent(Intent.ACTION_MAIN, null);
            i.addCategory(Intent.CATEGORY_LAUNCHER);
            for (ResolveInfo ri : pm.queryIntentActivities(i, 0)) {
                String pkg = ri.activityInfo.packageName;
                if (!seen.add(pkg)) continue;
                String label = String.valueOf(ri.loadLabel(pm));
                apps.add(new String[]{norm(label), label, pkg});
            }
        } catch (Throwable ignored) {
        }

        try {
            // everything installed - catches games tucked inside a game space
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                if (!seen.add(ai.packageName)) continue;
                String label = String.valueOf(pm.getApplicationLabel(ai));
                if (label == null || label.trim().isEmpty()) continue;
                apps.add(new String[]{norm(label), label, ai.packageName});
            }
        } catch (Throwable ignored) {
        }
        appsLoadedAt = System.currentTimeMillis();
    }

    static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static boolean hasWord(String q, String w) {
        return Pattern.compile("\\b" + w + "\\b").matcher(q).find();
    }

    // ------------------------------------------------------------ speech fixup

    static String normalizeSpeech(String in) {
        String s = " " + in.toLowerCase(Locale.ROOT) + " ";
        s = s.replaceAll("\\ba m\\b", "am").replaceAll("\\bp m\\b", "pm");
        s = s.replaceAll("\\boh\\b", "0");
        s = s.replace(" o'clock", "").replace(" oclock", "").replace(" o clock", "");
        s = s.replace(" in the morning", " am").replace(" in the evening", " pm")
                .replace(" in the afternoon", " pm").replace(" at night", " pm")
                .replace(" tonight", " pm").replace(" tomorrow morning", " am");
        s = s.replace("half an hour", "30 minutes").replace("half hour", "30 minutes")
                .replace("an hour", "1 hour").replace("one hour", "1 hour")
                .replace("a minute", "1 minute").replace("a second", "1 second");

        String[] ones = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight",
                "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
                "seventeen", "eighteen", "nineteen"};
        for (int i = 0; i < ones.length; i++) {
            s = s.replaceAll("\\b" + ones[i] + "\\b", String.valueOf(i));
        }
        String[] tens = {"twenty", "thirty", "forty", "fifty"};
        for (int i = 0; i < tens.length; i++) {
            s = s.replaceAll("\\b" + tens[i] + "\\b", String.valueOf((i + 2) * 10));
        }
        s = s.replaceAll("\\bhundred\\b", "00");

        try {
            Matcher m = Pattern.compile("half past (\\d{1,2})").matcher(s);
            if (m.find()) s = s.replace(m.group(0), m.group(1) + ":30");
            m = Pattern.compile("quarter past (\\d{1,2})").matcher(s);
            if (m.find()) s = s.replace(m.group(0), m.group(1) + ":15");
            m = Pattern.compile("quarter to (\\d{1,2})").matcher(s);
            if (m.find()) {
                int h = Integer.parseInt(m.group(1));
                int hh = h - 1;
                if (hh <= 0) hh += 12;
                s = s.replace(m.group(0), hh + ":45");
            }
        } catch (Throwable ignored) {
        }
        return s.replaceAll("\\s+", " ").trim();
    }

    /** True when the sentence is Hindi, written either in Devanagari or in Latin letters. */
    public static boolean isGujarati(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x0A80 && c <= 0x0AFF) return true;   // Gujarati script
        }
        String q = " " + s.toLowerCase(Locale.ROOT).replaceAll("[^a-z ]", " ")
                .replaceAll("\\s+", " ") + " ";
        return q.matches(".*\\b(chhe|chhu|karo|karo chho|kholo|bandh karo|chalavo|"
                + "moklo|avaj|vadharo|ochho|ketla|vagya|battery ketli|alarm lagavo|"
                + "torch chalu|andharu|gamyu|mane|tame|tamaru)\\b.*");
    }

    public static boolean isHindi(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x0900 && c <= 0x097F) return true;   // Devanagari
        }
        String q = " " + s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ") + " ";
        return HINDI_WORDS.matcher(q).find();
    }

    // deliberately excludes English words that look Hindi: do, de, band, the
    private static final Pattern HINDI_WORDS = Pattern.compile(
            "\\b(karo|kro|kar|karna|kijiye|kijie|dijiye|dijie|dena|chahiye|chahta|chahti"
                    + "|batao|bata|bhejo|bhej|kholo|khol|khil|bajao|baja|sunao|suna|dikhao|dikha"
                    + "|mujhe|mujhko|tumhe|mera|meri|apna|apni|nahi|nahin|kya|kyun|kaise|kaisa"
                    + "|kaisi|kitna|kitni|kahan|kab|hai|hain|tha|thi|awaz|awaaz|aawaz|tez"
                    + "|dheere|dheema|zyada|bahut|thoda|zara|yaar|bhai|abhi|phir|accha|theek"
                    + "|chalo|ruko|bolo|chalu|jalao|bujhao|rok|roko|bandh|chalao|suno)\\b");

    /** Rewrites Hinglish commands into the English ones the rules already know. */
    private static String hinglish(String in) {
        if (in == null || in.isEmpty()) return in;
        String t = in.replaceAll("^(han|haan|ha|haa|are|arre|arey|yaar|oye|suno|dekho|bhai|na)\\s+", "");
        // music: "<song> chalao" -> "play <song>"
        t = t.replaceAll("^(.+?)\\s+(chalao|chala do|bajao|baja do|play karo|gana bajao)$", "play $1");
        t = t.replaceAll("\\b(agla gana|agla|next song lagao|gaana badlo)\\b", "next song");
        t = t.replaceAll("\\b(pichla gana|pichla|previous gana)\\b", "previous song");
        t = t.replaceAll("\\b(gana|gaana|music)\\s+(roko|band karo|pause karo|rok do)\\b", "pause music");
        t = t.replaceAll("\\b(koi gana sunao|gana sunao|kuch sunao|gana chalao)\\b", "play music");
        // torch
        t = t.replaceAll("\\b(torch|light|flashlight)\\s+(jalao|jala do|jala|chalu karo|on karo)\\b", "torch on");
        t = t.replaceAll("\\b(torch|light|flashlight)\\s+(bujha do|bujhao|band karo|off karo)\\b", "torch off");
        t = t.replaceAll("\\b(andhera hai|bahut andhera|kuch dikhai nahi|roshni karo|thodi roshni)\\b", "torch on");
        // volume
        t = t.replaceAll("\\bawaaz\\s+(badhao|badha do|tez karo|tez|full karo|full)\\b", "volume up");
        t = t.replaceAll("\\bawaaz\\s+(kam karo|kam|dheere karo|dheema karo|dheere)\\b", "volume down");
        t = t.replaceAll("\\b(awaaz|phone|music)\\s+(band karo|mute karo|mute)\\b", "mute");
        t = t.replaceAll("\\bsunai nahi de raha\\b", "volume up");
        t = t.replaceAll("\\bbahut shor hai\\b", "volume down");
        // alarms
        t = t.replaceAll("\\balarm\\s+(lagao|laga do|set karo|lagado)\\b", "set an alarm");
        t = t.replaceAll("\\b(alarm|saare alarm)\\s+(band karo|cancel karo|hata do|hataao)\\b", "cancel alarm");
        t = t.replaceAll("\\butha dena\\b", "wake me up");
        // info
        t = t.replaceAll("\\bbattery kitni (hai)?\\b", "battery");
        t = t.replaceAll("\\b(kitne baje|samay kya|time kya)\\b", "what time");
        // "mujhe ek msg karna hai" - a request, not a statement
        t = t.replaceAll("\\b(mujhe|muje|mujhe ek)\\s+(ek\\s+)?(msg|message|sandesh)\\s+"
                + "(karna hai|bhejna hai|bhejni hai|bhejo)\\b", "send a message");
        t = t.replaceAll("\\b(mujhe|muje)\\s+(ek\\s+)?(call|phone)\\s+"
                + "(karna hai|lagana hai|milana hai)\\b", "call someone");
        // calls and messages
        t = t.replaceAll("\\bko\\s+(call karo|phone lagao|phone milao|phone karo)\\b", " call ");
        t = t.replaceAll("\\bse baat karao\\b", " call ");
        t = t.replaceAll("\\bko\\s+(message bhejo|msg bhejo|message karo|whatsapp karo|likho|text karo|sms bhejo|bol do|bata do|bolo)\\b", " message ");
        t = t.replaceAll("\\bko wapas call karo\\b", " call ");
        // Gujarati, romanised: same ideas as the Hinglish rules above
        t = t.replaceAll("^(.+?)\\s+ne\\s+(?:call|phone|fon)\\s+(?:karo|kar)\\s*$", "call $1");
        t = t.replaceAll("^(.+?)\\s+ne\\s+(?:message|msg|sandesh)\\s+(?:moklo|mokal|moklo chho)\\s*$",
                "message $1");
        t = t.replaceAll("\\b(torch|light)\\s+(chalu\\s*karo|chalu|on\\s*karo)\\b", "torch on");
        t = t.replaceAll("\\b(torch|light)\\s+(bandh\\s*karo|bandh|band|off\\s*karo)\\b", "torch off");
        t = t.replaceAll("\\bandharu\\s+chhe\\b", "torch on");
        t = t.replaceAll("\\bavaj\\s+(vadharo|vadho|vadharo chho)\\b", "volume up");
        t = t.replaceAll("\\bavaj\\s+(ochho|ochhi|dhimu)\\s*karo\\b", "volume down");
        t = t.replaceAll("\\bavaj\\s+(bandh\\s*karo|band)\\b", "mute");
        t = t.replaceAll("\\b(ganu|git|sangeet)\\s+(chalavo|bajavo|vagado)\\b", "play music");
        t = t.replaceAll("\\b(ganu|git)\\s+(bandh\\s*karo|roko)\\b", "pause music");
        t = t.replaceAll("\\balarm\\s+(lagavo|set\\s*karo)\\b", "set an alarm");
        t = t.replaceAll("\\bketla\\s+vagya\\b", "what time");
        t = t.replaceAll("\\bbattery\\s+ketli\\b", "battery");
        t = t.replaceAll("\\b(.+?)\\s+kholo\\s*$", "open $1");
        return t.replaceAll("\\s+", " ").trim();
    }

    /** "I asked from my playlist" -> "from my playlist"; people talk, they don't issue commands. */
    private static String stripLead(String s) {
        String t = s == null ? "" : s.trim();
        for (int i = 0; i < 4; i++) {
            String before = t;
            t = t.replaceFirst("^(i meant|i mean|no i meant|sorry i meant|i was saying|i told|i am telling"
                    + "|i wanted to|i want to|i would like to|i need to|i wish to|matlab"
                    + "|i asked( you)?|i said|ok(ay)?|hey|hi|please|pls|can you|could you"
                    + "|would you|will you|i want to|i wanna|i need to|i would like to|let us|lets"
                    + "|kya aap|mujhe|zara|abhi|chalo)\\s+", "");
            if (t.equals(before)) break;
        }
        return t.trim();
    }

    private static boolean any(String q, String... words) {
        for (String w : words) if (q.contains(w)) return true;
        return false;
    }

    public Reply handle(String raw) {
        String q = raw == null ? "" : raw.toLowerCase(Locale.ROOT).trim();
        q = q.replaceAll("[\\?!.,]", " ").replaceAll("\\s+", " ").trim();
        if (q.isEmpty()) return new Reply("I didn't catch that.");
        q = normalizeSpeech(q);
        q = stripLead(q);
        q = hinglish(q);

        // "turn on mobile data and turn off the torch" - two commands in one breath
        if (!multiPass && q.matches(".*\\b(and|then|aur|phir)\\b.*")) {
            String[] parts = q.split("\\s+(?:and then|and|then|aur|phir)\\s+");
            boolean allCommands = parts.length >= 2;
            for (String part : parts) {
                if (!part.trim().matches("^(turn|switch|open|close|play|pause|stop|set|call"
                        + "|message|send|text|torch|flashlight|light|wifi|wi fi|bluetooth"
                        + "|airplane|volume|increase|decrease|raise|lower|mute|start|launch"
                        + "|show|tell|alarm|timer|remind)\\b.*")) {
                    allCommands = false;
                    break;
                }
            }
            if (allCommands) {
                multiPass = true;
                StringBuilder shown = new StringBuilder();
                StringBuilder said = new StringBuilder();
                boolean anyAsk = false;
                try {
                    for (String part : parts) {
                        Reply one = handle(part.trim());
                        if (one == null) continue;
                        if (shown.length() > 0) shown.append("\n");
                        if (said.length() > 0) said.append(" ");
                        String showTxt = one.show != null ? one.show
                                : (one.say != null ? one.say : "");
                        String sayTxt = one.say != null ? one.say : showTxt;
                        shown.append(showTxt);
                        said.append(sayTxt);
                        anyAsk = anyAsk || one.ask;
                    }
                } finally {
                    multiPass = false;
                }
                if (shown.length() > 0)
                    return new Reply(shown.toString(), said.toString(), anyAsk);
            }
        }

        if (awaitingCallName) {
            awaitingCallName = false;
            String spokenName = q.trim();
            boolean freshCommand = spokenName.split("\\s+").length > 4
                    || spokenName.matches("^(send|message|text|sms|whatsapp|open|play|set|turn"
                    + "|remind|volume|torch|alarm|timer|what|who|how|when|call|ring|phone)\\b.*");
            if (!freshCommand) {
                String name = stripNoise(q);
                if (name.isEmpty()) name = spokenName;
                if (!name.isEmpty()) return call("call " + name);
            }
        }
        if (awaitingMsgConfirm) {
            String t = q.trim();
            boolean shortAnswer = t.split("\\s+").length <= 3;
            int ans = shortAnswer ? answer(t) : 0;
            String num = msgNumber, nm = msgName, b = msgBody, a = msgApp;
            if (ans == 1 && num != null) {
                msgNumber = null;
                msgName = null;
                msgBody = "";
                msgApp = null;
                awaitingMsgConfirm = false;
                if (b == null || b.trim().isEmpty()) {
                    msgNumber = num;
                    msgName = nm;
                    msgApp = a;
                    awaitingMsgBody = true;
                    return new Reply("What should I send?", "What should I send?", true);
                }
                return sendResolved(num, nm, b, a);
            }
            if (ans == -1) {
                msgNumber = null;
                msgName = null;
                msgBody = "";
                msgApp = null;
                awaitingMsgConfirm = false;
                return new Reply("Cancelled.", "Okay, cancelled.");
            }
            if (shortAnswer && confirmTries < 1) {
                confirmTries++;
                return new Reply("Yes or no?", "Sorry - yes or no?", true);
            }
            // still unclear: go ahead with the match we have, and say who
            awaitingMsgConfirm = false;
            confirmTries = 0;
            if (num != null) {
                if (b == null || b.trim().isEmpty()) {
                    msgNumber = num;
                    msgName = nm;
                    msgApp = a;
                    awaitingMsgBody = true;
                    return new Reply("Sending to " + nm + ". What should I say?",
                            "Sending to " + nm + ". What should I say?", true);
                }
                return sendResolved(num, nm, b, a);
            }
        }
        if (awaitingMsgBody) {
            awaitingMsgBody = false;
            String text = q.trim();
            String num = msgNumber, nm = msgName, a = msgApp;
            msgNumber = null;
            msgName = null;
            msgApp = null;
            if (!text.isEmpty() && num != null) return sendResolved(num, nm, text, a);
        }
        if (awaitingMessageName) {
            awaitingMessageName = false;
            String spokenRaw = q.trim();
            boolean looksLikeCommand = spokenRaw.split("\\s+").length > 4
                    || spokenRaw.matches("^(send|message|text|sms|whatsapp|call|phone|ring|open|play|set|turn|remind|volume|torch|alarm|timer|what|who|how|when)\\b.*");
            if (looksLikeCommand) {
                pendingBody = "";
                pendingApp = null;
            } else {
            String name = stripNoise(q);
            if (name.isEmpty()) name = q.trim();
            if (!name.isEmpty()) {
                String body = pendingBody;
                String app = pendingApp;
                pendingBody = "";
                pendingApp = null;
                String rebuilt = "message " + name
                        + (body.isEmpty() ? "" : " saying " + body)
                        + (app == null ? "" : " on " + app);
                Reply again = sms(rebuilt);
                if (again != null) return again;
            }
            }
        }

        if (isMessage(q)) return sms(q);
        if (isHindi(q) || isGujarati(q)) {
            Reply hi = hindiCommand(q);
            if (hi != null) return hi;
        }

        if (q.contains("what can you do") || q.equals("help") || q.contains("your commands")
                || q.contains("what all can you do"))
            return help();
        if (q.matches("^(hi|hello|hey|namaste|yo)\\b.*"))
            return new Reply("Hi. I'm running fully offline. What should I do?");
        if (q.contains("how are you") || q.contains("how r u") || q.contains("how do you do")
                || q.contains("kaise ho") || q.contains("how is it going"))
            return new Reply("I'm good, thanks for asking. How can I help you?");
        if (q.contains("what's up") || q.contains("whats up") || q.contains("wassup"))
            return new Reply("All good here. What can I do for you?");
        if (q.contains("who are you") || q.contains("your name"))
            return new Reply("I'm Panther, your offline assistant. How can I help?");
        if (q.contains("thank")) return new Reply("Anytime.");
        if (q.contains("good morning")) return new Reply("Good morning. Ready when you are.");
        if (q.contains("good night")) return new Reply("Good night.");

        Reply math = maths(q);
        if (math != null) return math;

        if ((hasWord(q, "time") || q.contains("what is the time"))
                && !q.startsWith("play ") && !q.startsWith("put on ")) {
            String t = new SimpleDateFormat("h:mm a", Locale.US).format(new Date());
            return new Reply("It's " + t);
        }
        if (hasWord(q, "date") || q.contains("what day")) {
            String d = new SimpleDateFormat("EEEE, d MMMM", Locale.US).format(new Date());
            return new Reply("Today is " + d);
        }
        if (q.contains("battery")) return battery();

        if ((q.contains("cancel") || q.contains("delete") || q.contains("remove")
                || q.contains("dismiss") || q.contains("stop") || q.contains("turn off")
                || q.contains("switch off") || q.contains("clear"))
                && (q.contains("alarm") || q.contains("timer")))
            return cancelAlarm();
        if (q.contains("timer")) return timer(q);
        if (q.contains("alarm") || q.contains("wake me up") || q.contains("wake me")
                || q.contains("snooze") || q.contains("ring at")) return alarm(q);

        // --- media: track changes first, then song playback, then play/pause ---
        if (q.contains("previous song") || q.contains("previous track")
                || q.contains("prev song") || q.contains("last song")
                || q.contains("go back a song") || q.contains("back a track")
                || q.contains("rewind"))
            return media(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Previous track.");
        if (q.contains("next song") || q.contains("next track") || q.contains("next one")
                || q.contains("skip") || q.contains("forward")
                || q.contains("change the song") || q.contains("change song"))
            return media(KeyEvent.KEYCODE_MEDIA_NEXT, "Next track.");

        if (q.startsWith("play ") || q.startsWith("put on ") || q.startsWith("start playing ")
                || q.startsWith("listen to ")) {
            if (q.startsWith("listen to ")) q = "play " + q.substring(10);
            String rest = q.replaceFirst("^(play|put on)\\s+", "").trim();
            if (rest.equals("music") || rest.equals("song") || rest.equals("songs")
                    || rest.equals("a song") || rest.equals("some music")
                    || rest.equals("something")) {
                Reply lib = music.openLibrary();
                if (lib != null) return lib;
                return media(KeyEvent.KEYCODE_MEDIA_PLAY, "Playing.");
            }
            // "play store" / "play youtube" - the word after "play" may be an app
            String first = rest.split(" ")[0];
            if (first.length() > 2 && !first.equals("store")) {
                String[] appHit = resolveAppStrict(first);
                if (appHit != null) return launchPkg(appHit[1], appHit[0]);
            }
            if (first.equals("store") || rest.startsWith("store")) {
                return launchPkg("com.android.vending", "Play Store");
            }
            if (q.contains("playlist") || q.contains("my music") || q.contains("my songs")) {
                // "…that is in melody player" names the app to use
                String[] named = namedApp(q);
                String list = playlistName(q);
                if (named != null) {
                    if (!list.isEmpty()) {
                        Reply pl = music.playPlaylist(named[1], list);
                        if (pl != null) return pl;
                    }
                    return launchPkg(named[1], named[0]);
                }
                Reply lib = music.openLibrary();
                if (lib != null) return lib;
            }
            Reply bySong = music.play(q);
            if (bySong != null) return bySong;
        }
        if ((q.contains("pause") || q.contains("stop")) &&
                (q.contains("music") || q.contains("song") || q.contains("video") || q.contains("play")))
            return media(KeyEvent.KEYCODE_MEDIA_PAUSE, "Paused.");
        if ((q.contains("play") || q.contains("resume")) &&
                (q.contains("music") || q.contains("song") || q.contains("track")))
            return media(KeyEvent.KEYCODE_MEDIA_PLAY, "Playing.");
        if (q.equals("pause") || q.equals("resume") || q.equals("play"))
            return media(q.equals("pause") ? KeyEvent.KEYCODE_MEDIA_PAUSE
                    : KeyEvent.KEYCODE_MEDIA_PLAY, q.equals("pause") ? "Paused." : "Playing.");

        if (q.contains("volume") || q.contains("louder") || q.contains("quieter")
                || q.contains("make it louder") || q.contains("make it quieter")
                || q.contains("boost the sound") || q.contains("lower the sound")
                || q.contains("full volume") || q.contains("max volume")
                || q.contains("minimum volume") || q.contains("lowest volume")
                || q.contains("silent mode") || q.contains("mute the phone")
                || q.contains("shut the sound") || q.contains("can't hear anything")
                || q.contains("too loud")
                || q.contains("mute") || q.contains("unmute") || q.contains("sound up")
                || q.contains("sound down"))
            return volume(q);

        if (q.contains("airplane") || q.contains("aeroplane") || q.contains("flight mode"))
            return airplane(q);
        if (q.contains("mobile data") || q.contains("cellular data") || q.contains("data on")
                || q.contains("data off") || q.contains("internet"))
            return mobileData(q);
        if (q.contains("wifi") || q.contains("wi fi") || q.contains("wireless"))
            return wifi(q);
        if (q.contains("bluetooth")) return bluetooth(q);

        if (q.contains("flashlight") || q.contains("torch") || q.contains("flash light")
                || q.contains("switch on the light") || q.contains("switch off the light")
                || q.contains("it's dark") || q.contains("its dark") || q.contains("dark in here")
                || q.contains("can't see anything") || q.contains("cant see anything")
                || q.contains("give me some light") || q.contains("need a light")
                || q.contains("too bright") || q.contains("kill the light"))
            return torch(q);

        if (q.startsWith("call ") || q.startsWith("phone ") || q.startsWith("ring ")
                || q.contains(" call ") || q.contains(" phone ") || q.contains(" dial ")
                || q.contains("connect me to ") || q.contains("make a call")
                || q.contains("place a call") || q.contains("give ") && q.contains(" a ring")
                || q.contains("get ") && q.contains(" on the phone") || q.equals("redial")
                || q.endsWith(" call") || q.contains("call karo") || q.contains("call lagao"))
            return call(q);

        if (q.startsWith("open ") || q.startsWith("launch ") || q.startsWith("start ")
                || q.startsWith("pull up ") || q.startsWith("fire up ")
                || q.startsWith("bring up ") || q.startsWith("run ")
                || q.startsWith("run ") || q.contains(" open ") || q.startsWith("go to ")) {
            String target = q.replaceFirst("^(open|launch|start|run|go to|please open)\\s+", "");
            target = target.replaceFirst("^the\\s+", "").replaceFirst("\\s+app$", "").trim();
            if (target.contains("setting")) return openSettings();
            if (target.contains("camera")) return launchPkg("camera", "Camera");
            return openApp(target);
        }

        if (q.equals("settings") || q.contains("open settings")) return openSettings();
        if (q.contains("screenshot"))
            return new Reply("Screenshots need system permission Android doesn't give apps.",
                    "Sorry, I can't take screenshots on a normal phone.");
        if (q.contains("shutdown") || q.contains("switch off the phone") || q.contains("reboot")
                || q.contains("restart the phone"))
            return new Reply("Android doesn't allow apps to power off or reboot the phone.",
                    "I can't power off the phone. Android doesn't allow it.");

        Reply rescued = rescue(q);
        if (rescued != null) return rescued;

        if (!modelPass) {
            String canon = modelIntent(q);
            if (canon != null) {
                modelPass = true;
                try {
                    return handle(canon);
                } finally {
                    modelPass = false;
                }
            }
        }

        if (looksLikeQuestion(q)) {
            return new Reply("I can't answer general questions\nI'm the command kind of "
                    + "assistant — I can open apps, set alarms, play music, call or message "
                    + "someone. I have no knowledge base.",
                    "I can't answer general questions. I'm built for commands, not knowledge.");
        }

        return new Reply("Sorry, I didn't catch that\nTry \"turn volume to 50\", "
                + "\"open WhatsApp\" or \"set an alarm for 7\"",
                "Sorry, I didn't get that. Try saying it another way.");
    }

    /**
     * The recogniser drops or mangles words. Before giving up, look for a
     * keyword that is one or two letters off.
     */
    private Reply rescue(String q) {
        String[] words = q.split(" ");
        for (String w : words) {
            if (near(w, "volume")) return volume(q);
            if (near(w, "alarm")) return alarm(q);
            if (near(w, "timer")) return timer(q);
            if (near(w, "wifi")) return wifi(q);
            if (near(w, "bluetooth")) return bluetooth(q);
            if (near(w, "torch") || near(w, "flashlight")) return torch(q);
            if (near(w, "battery")) return battery();
        }
        // "turn it to 50" with the noun lost - almost always volume
        if (q.matches(".*\\b(turn|set|make|put|increase|decrease|raise|lower|volume)\\b.*\\d+.*"))
            return volume(q);
        return null;
    }

    private static boolean near(String word, String target) {
        if (word.equals(target)) return true;
        if (word.length() < 4 || target.length() < 4) return false;
        // short words have to be almost exact, or "send" starts matching "sound"
        int allow = target.length() <= 5 ? 1 : 2;
        return distance(word, target) <= allow;
    }

    /** Understands Hindi (Devanagari or romanised) and answers in Hindi. */
    private Reply hindiCommand(String q) {
        boolean on = !any(q, "बंद", "बन्द", "band", "bandh", "off", "ऑफ", "ऑफ़",
                "बुझा", "बुझा दो", "bujha", "हटा", "बंद करो");
        boolean off = !on;

        if (any(q, "कैसे हो", "kaise ho", "कैसा है", "kaisa hai"))
            return new Reply("मैं ठीक हूँ, धन्यवाद। बताइए क्या करना है?");
        if (any(q, "क्या कर सकते", "kya kar sakte", "मदद", "madad", "help"))
            return new Reply("मैं टॉर्च, आवाज़, ऐप, अलार्म, कॉल, मैसेज, समय और बैटरी "
                    + "संभाल सकता हूँ। बस कहिए।");
        if (any(q, "धन्यवाद", "shukriya", "शुक्रिया", "thank"))
            return new Reply("कोई बात नहीं।");

        if (any(q, "टॉर्च", "torch", "टार्च", "फ्लैशलाइट", "flashlight", "ટોર્ચ", "લાઇટ", "અંધારું",
                "andhera", "अंधेरा", "अंधेरा है", "roshni", "रोशनी", "light chahiye")) {
            try {
                String[] ids = cam.getCameraIdList();
                if (ids.length == 0) return new Reply("इस फ़ोन में फ़्लैश नहीं है।");
                cam.setTorchMode(ids[0], on);
                return new Reply(on ? "टॉर्च चालू।" : "टॉर्च बंद।");
            } catch (Throwable t) {
                return new Reply("टॉर्च नहीं बदल पाया।");
            }
        }

        if (any(q, "आवाज़", "awaz", "आवाज", "वॉल्यूम", "volume", "અવાજ", "વોલ્યુમ")) {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return new Reply("आवाज़ नहीं बदल पाया।");
            int stream = AudioManager.STREAM_MUSIC;
            try {
                int max = am.getStreamMaxVolume(stream);
                if (any(q, "बंद", "mute", "म्यूट")) {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI);
                    return new Reply("आवाज़ बंद कर दी।");
                }
                Matcher pm = Pattern.compile("(\\d{1,3})\\s*(?:%|प्रतिशत|percent)?").matcher(q);
                if (pm.find()) {
                    int target = Math.max(0, Math.min(max, Math.round(max * Integer.parseInt(pm.group(1)) / 100f)));
                    applyVolume(am, stream, target, max);
                    return new Reply("आवाज़ " + pct(am.getStreamVolume(stream), max) + " प्रतिशत।");
                }
                if (any(q, "तेज़", "tez", "बढ़ा", "badha", "up")) {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                    return new Reply("आवाज़ बढ़ा दी।");
                }
                am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                return new Reply("आवाज़ कम कर दी।");
            } catch (Throwable t) {
                return new Reply("आवाज़ नहीं बदल पाया।");
            }
        }

        if (any(q, "संगीत", "गाना", "gana", "sangeet", "म्यूजिक", "ગીત", "સંગીત")) {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                boolean next = any(q, "अगला", "agla", "next");
                boolean prev = any(q, "पिछला", "pichla", "previous");
                boolean pause = any(q, "रोको", "roko", "band karo", "रोक");
                int key = next ? KeyEvent.KEYCODE_MEDIA_NEXT
                        : prev ? KeyEvent.KEYCODE_MEDIA_PREVIOUS
                        : pause ? KeyEvent.KEYCODE_MEDIA_PAUSE : KeyEvent.KEYCODE_MEDIA_PLAY;
                long now = android.os.SystemClock.uptimeMillis();
                am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0));
                am.dispatchMediaKeyEvent(new KeyEvent(now, now + 1, KeyEvent.ACTION_UP, key, 0));
                return new Reply(next ? "अगला गाना।" : prev ? "पिछला गाना।"
                        : pause ? "रोक दिया।" : "चला रहा हूँ।");
            }
        }
        if (any(q, "तारीख", "tareekh", "date", "તારીખ")) {
            String d = new SimpleDateFormat("d MMMM", Locale.US).format(new Date());
            return new Reply("आज " + d + " है।");
        }

        if (any(q, "समय", "टाइम", "kitna baja", "कितना बजा", "કેટલા વાગ્યા", "સમય")) {
            String t = new SimpleDateFormat("h:mm a", Locale.US).format(new Date());
            return new Reply("अभी " + t + " बजे हैं।");
        }
        if (any(q, "बैटरी", "battery", "બેટરી")) {
            Reply b = battery();
            return new Reply(b.show.replace("Battery is at", "बैटरी").replace("percent", "प्रतिशत"));
        }
        if (any(q, "वाईफाई", "wifi", "वाई-फाई", "વાઈફાઈ")) {
            openPanel(Settings.Panel.ACTION_WIFI);
            return new Reply("वाई-फ़ाई पैनल खोल दिया है।");
        }
        if (any(q, "ब्लूटूथ", "bluetooth")) {
            Reply b = bluetooth(on ? "on" : "off");
            return new Reply(b.show);
        }

        if (any(q, "अलार्म", "alarm")) {
            Reply a = alarm(q);
            return new Reply(a.show.replace("Alarm", "अलार्म").replace("set for", "सेट"));
        }

        if (any(q, "मैसेज", "message", "संदेश", "sms")) {
            Reply m = sms(q);
            return m == null ? null : new Reply(m.show, m.say);
        }
        if (any(q, "कॉल", "call", "फोन", "phone")) {
            Reply c = call(q);
            return c == null ? null : new Reply(c.show, c.say);
        }

        if (any(q, "खोलो", "kholo", "खोल", "चालू करो", "khil", "khol", "chalu karo")) {
            String name = q.replaceAll(".*?(खोलो|kholo|खोल|चालू करो|khil|khol|chalu karo)\\s*", " ")
                    .replaceAll("\\b(ke|de|do|dijiye|kar|karo)\\b", " ")
                    .replaceAll("\\s+", " ").trim();
            if (name.isEmpty()) name = q.replaceAll("^.*?(open|ऐप)\\s*", "").trim();
            Reply o = name.isEmpty() ? null : openApp(name);
            if (o != null) return new Reply(o.show.replace("Opening", "खोल रहा हूँ"), o.say);
        }
        return null;
    }

    /** Loads the little language model in the background. */
    public void warmModel() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (matcher == null) matcher = new IntentMatcher(ctx);
                    matcher.warmUp();
                } catch (Throwable ignored) {
                }
            }
        }, "intent-warm").start();
    }

    private static boolean looksLikeQuestion(String q) {
        if (q.endsWith("?")) return true;
        return q.matches("^(why|what|how|who|where|when|which|explain|tell me about|kyun|kyu"
                + "|kya|kaise|kaun|kab|kahan)\\b.*");
    }

    private String modelIntent(String q) {
        try {
            if (matcher == null) return null;
            if (!matcher.ready()) return null;
            return matcher.match(q);
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------ helpers

    private Reply help() {
        String show = "Apps — open WhatsApp, open Settings\n"
                + "Music — play <song>, play my <x> playlist from Melody Player, next, pause\n"
                + "Messages — message <name> saying <text>, or \u2026 on Telegram\n"
                + "Calls — call <name>\n"
                + "Alarms — alarm at 7 am, alarm after 5 minutes, cancel alarm, timer 10 minutes\n"
                + "Device — volume 50, torch on, wifi on, bluetooth off, airplane mode, "
                + "battery, screenshot\n"
                + "Maths — 12 times 8\n"
                + "Hindi works too — kya aap kisi ko call kar sakte ho.\n"
                + "Add an AI key in Settings and I can answer questions as well.";
        String say = "I can open apps, play music, send messages and make calls, set alarms "
                + "and timers, control volume, torch, wifi and bluetooth, tell you the battery "
                + "or the time, and do maths. Hindi works too.";
        return new Reply(show, say);
    }

    private Reply battery() {
        try {
            Intent b = ctx.registerReceiver(null, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b == null) return new Reply("I can't read the battery right now.");
            int lvl = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (lvl < 0 || scale <= 0) return new Reply("I can't read the battery right now.");
            int pct = Math.round(lvl * 100f / scale);
            return new Reply("Battery is at " + pct + " percent");
        } catch (Throwable t) {
            return new Reply("I can't read the battery right now.");
        }
    }

    private Reply media(int key, String msg) {
        try {
            AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return new Reply("I couldn't control the player.");
            long now = android.os.SystemClock.uptimeMillis();
            am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0));
            am.dispatchMediaKeyEvent(new KeyEvent(now, now + 1, KeyEvent.ACTION_UP, key, 0));
            return new Reply(msg);
        } catch (Throwable t) {
            return new Reply("I couldn't control the player.");
        }
    }

    private Reply volume(String q) {
        AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        if (am == null) return new Reply("I couldn't change the volume.");
        int stream = AudioManager.STREAM_MUSIC;
        try {
            int max = am.getStreamMaxVolume(stream);
            int cur = am.getStreamVolume(stream);

            if (q.contains("unmute")) {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI);
                return new Reply("Sound back on at " + pct(am.getStreamVolume(stream), max) + " percent.");
            }
            if (q.contains("mute") || q.contains("silent")) {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI);
                return new Reply("Muted.");
            }

            boolean up = q.contains("increase") || q.contains("raise") || q.contains("louder")
                    || q.contains("higher") || q.contains("boost") || q.contains("up");
            boolean down = q.contains("decrease") || q.contains("lower") || q.contains("reduce")
                    || q.contains("quieter") || q.contains("down") || q.contains("less");

            int amount = -1;
            Matcher pm = Pattern.compile("(\\d{1,4})\\s*(?:%|percent|per cent)").matcher(q);
            if (pm.find()) {
                amount = Integer.parseInt(pm.group(1));
            } else {
                Matcher vm = Pattern.compile("volume\\s*(?:to|at)?\\s*(\\d{1,3})\\b").matcher(q);
                if (vm.find()) amount = Integer.parseInt(vm.group(1));
            }

            if (amount >= 0) {
                int target;
                if (up && !down) target = cur + Math.round(max * amount / 100f);
                else if (down && !up) target = cur - Math.round(max * amount / 100f);
                else target = Math.round(max * amount / 100f);
                target = Math.max(0, Math.min(max, target));
                boolean ok = applyVolume(am, stream, target, max);
                int p = pct(am.getStreamVolume(stream), max);
                if (!ok) {
                    return new Reply("This phone won't set the volume directly",
                            "This phone won't let me set the volume directly. Say volume up or down instead.");
                }
                if (p >= 100) return new Reply("Volume at maximum, 100 percent.");
                if (p <= 0) return new Reply("Volume at zero.");
                return new Reply("Volume at " + p + " percent.");
            }

            if (q.contains("max") || q.contains("full") || q.contains("loudest")
                    || q.contains("highest") || q.contains("top")) {
                if (applyVolume(am, stream, max, max))
                    return new Reply("Volume at maximum, 100 percent.");
                return new Reply("The system refused the volume change.",
                        "I tried, but the phone did not let me raise it.");
            }
            if (q.contains("half")) {
                int half = Math.max(1, max / 2);
                applyVolume(am, stream, half, max);
                return new Reply("Volume at half, " + pct(am.getStreamVolume(stream), max) + " percent.");
            }
            if (down && !up) {
                am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                return new Reply("Volume down, " + pct(am.getStreamVolume(stream), max) + " percent.");
            }
            am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
            return new Reply("Volume up, " + pct(am.getStreamVolume(stream), max) + " percent.");
        } catch (Throwable t) {
            return new Reply("I couldn't change the volume.");
        }
    }

    /**
     * Some phones silently ignore setStreamVolume but still honour single steps.
     * Try the direct route, then walk there with adjustStreamVolume.
     */
    private boolean applyVolume(AudioManager am, int stream, int target, int max) {
        try {
            am.setStreamVolume(stream, target, AudioManager.FLAG_SHOW_UI);
        } catch (Throwable ignored) {
        }
        if (am.getStreamVolume(stream) == target) return true;

        for (int i = 0; i <= max + 2; i++) {
            int cur = am.getStreamVolume(stream);
            if (cur == target) break;
            try {
                am.adjustStreamVolume(stream,
                        cur < target ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER, 0);
            } catch (Throwable ignored) {
                break;
            }
            if (am.getStreamVolume(stream) == cur) break;   // nothing moved, stop trying
        }
        return am.getStreamVolume(stream) == target;
    }

    private static int pct(int value, int max) {
        if (max <= 0) return 0;
        return Math.round(value * 100f / max);
    }

    private Reply torch(String q) {
        boolean wantOn = !(q.contains("off") || q.contains("band") || q.contains("close")
                || q.contains("stop") || q.contains("disable"));
        try {
            if (cam == null) return new Reply("I couldn't switch the torch.");
            String[] ids = cam.getCameraIdList();
            if (ids.length == 0) return new Reply("No flash on this phone.");
            cam.setTorchMode(ids[0], wantOn);
            return new Reply(wantOn ? "Torch on." : "Torch off.");
        } catch (Throwable t) {
            return new Reply("I couldn't switch the torch.");
        }
    }

    private boolean wantOn(String q) {
        if (q.contains("off") || q.contains("disable") || q.contains("band") || q.contains("close"))
            return false;
        return true;
    }

    private Reply wifi(String q) {
        boolean on = wantOn(q);
        // works when Panther targets API 28 or lower; returns false otherwise
        try {
            android.net.wifi.WifiManager wm =
                    (android.net.wifi.WifiManager) ctx.getApplicationContext()
                            .getSystemService(Context.WIFI_SERVICE);
            if (wm != null && wm.setWifiEnabled(on))
                return new Reply("Wi-Fi " + (on ? "on." : "off."));
        } catch (Throwable ignored) {
        }
        openPanel(Settings.Panel.ACTION_WIFI);
        return new Reply("Wi-Fi " + (on ? "on" : "off") + " — tap the panel",
                "The system refused the switch. I've opened the panel, tap it once.");
    }

    private Reply bluetooth(String q) {
        boolean on = wantOn(q);
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) return new Reply("This phone has no Bluetooth.");

        if (Build.VERSION.SDK_INT >= 31
                && ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            return new Reply("Bluetooth permission needed",
                    "Open Panther and allow Bluetooth, then ask me again.");
        }

        // works when Panther targets API 32 or lower; returns false if the OS refuses
        try {
            boolean ok = on ? a.enable() : a.disable();
            if (ok) return new Reply("Bluetooth " + (on ? "on." : "off."));
        } catch (Throwable ignored) {
        }

        try {
            if (on) {
                Intent i = new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return new Reply("Bluetooth on — confirm the prompt",
                        "Android needs your confirmation. Tap allow.");
            }
            Intent i = new Intent(Settings.ACTION_BLUETOOTH_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return new Reply("Bluetooth off — toggle it here",
                    "The system refused the switch. The Bluetooth page is open.");
        } catch (Throwable t) {
            return new Reply("I couldn't open Bluetooth settings.");
        }
    }

    private Reply mobileData(String q) {
        boolean on = wantOn(q);
        openPanel(Build.VERSION.SDK_INT >= 29 ? Settings.Panel.ACTION_INTERNET_CONNECTIVITY
                : Settings.ACTION_WIRELESS_SETTINGS);
        return new Reply("Mobile data " + (on ? "on" : "off") + " — tap the panel",
                "No app can switch mobile data by itself, Android reserves that for the system. "
                        + "I've opened the internet panel, tap it once.");
    }

    private Reply airplane(String q) {
        boolean on = wantOn(q);
        try {
            Intent i = new Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {
        }
        return new Reply("Airplane mode " + (on ? "on" : "off") + " — toggle it here",
                "Airplane mode is system only. I've opened its settings.");
    }

    private void openPanel(String action) {
        try {
            Intent i = new Intent(action);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable t) {
            try {
                Intent i = new Intent(Settings.ACTION_WIRELESS_SETTINGS);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
            } catch (Throwable ignored) {
            }
        }
    }

    private Reply openSettings() {
        try {
            Intent i = new Intent(Settings.ACTION_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return new Reply("Opening settings.");
        } catch (Throwable t) {
            return new Reply("I couldn't open settings.");
        }
    }

    // ------------------------------------------------------------ calling

    private boolean awaitingCallConfirm = false;

    public boolean hasPending() {
        return awaitingCallConfirm;
    }

    /** Forgets any half-finished conversation, so a new session starts clean. */
    public void reset() {
        awaitingCallName = false;
        awaitingMessageName = false;
        awaitingMsgConfirm = false;
        awaitingMsgBody = false;
        awaitingCallConfirm = false;
        confirmTries = 0;
        pendingBody = "";
        pendingApp = null;
        msgBody = "";
        msgApp = null;
        msgNumber = null;
        msgName = null;
        clearPending();
    }

    public void clearPending() {
        awaitingCallConfirm = false;
        pendingNumber = null;
        pendingName = null;
    }

    /** Answers the "did you mean ..." question with a yes or a no. */
    public Reply resolvePending(String text) {
        String t = text == null ? "" : text.toLowerCase(Locale.ROOT).trim();
        if (t.split("\\s+").length > 3) return null;
        int ans = answer(t);
        if (ans == 0) {
            if (pendingNumber != null) {
                // couldn't make out the answer: dial the match rather than loop
                String n2 = pendingNumber, nm2 = pendingName;
                clearPending();
                return placeCall(n2, nm2);
            }
            return new Reply("Yes or no?", "Sorry - yes or no?", true);
        }
        boolean no = ans == -1;
        boolean yes = ans == 1;
        String num = pendingNumber;
        String name = pendingName;
        clearPending();
        if (yes && !no) return placeCall(num, name);
        return new Reply("Cancelled.", "Okay, cancelled.");
    }

    private static final Pattern NAME_NOISE = Pattern.compile(
            "\\b(kya|aap|tum|tumhe|mujhe|please|pls|can|could|would|will|you|ko|se|ka|ki|ke"
                    + "|kisi|someone|somebody|anyone|anybody|call|phone|dial|ring|karo|kar|karna"
                    + "|do|de|dena|dijiye|laga|lagao|lagado|lagade|sakte|sakta|sakti|ho|hain|hai"
                    + "|the|to|for|me|now|up|are|arre|yaar|oye|suno|dekho|ek|na|be|hai|hain|mujhe|muje|han|haan|ha|message|msg"
                    + "|karna|karni|bhejna|bhejo|kar|karo|karna)\\b");

    /** Throws away the words around a name, so "kya aap kisi ko call laga sakte ho" leaves nothing. */
    private static String stripNoise(String s) {
        if (s == null) return "";
        String t = " " + s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N} ]", " ") + " ";
        t = t.replaceFirst("^\\s*(to|tu|too|2)\\s+", " ");
        t = NAME_NOISE.matcher(t).replaceAll(" ");
        // Gujarati, romanised: same ideas as the Hinglish rules above
        t = t.replaceAll("^(.+?)\\s+ne\\s+(?:call|phone|fon)\\s+(?:karo|kar)\\s*$", "call $1");
        t = t.replaceAll("^(.+?)\\s+ne\\s+(?:message|msg|sandesh)\\s+(?:moklo|mokal|moklo chho)\\s*$",
                "message $1");
        t = t.replaceAll("\\b(torch|light)\\s+(chalu\\s*karo|chalu|on\\s*karo)\\b", "torch on");
        t = t.replaceAll("\\b(torch|light)\\s+(bandh\\s*karo|bandh|band|off\\s*karo)\\b", "torch off");
        t = t.replaceAll("\\bandharu\\s+chhe\\b", "torch on");
        t = t.replaceAll("\\bavaj\\s+(vadharo|vadho|vadharo chho)\\b", "volume up");
        t = t.replaceAll("\\bavaj\\s+(ochho|ochhi|dhimu)\\s*karo\\b", "volume down");
        t = t.replaceAll("\\bavaj\\s+(bandh\\s*karo|band)\\b", "mute");
        t = t.replaceAll("\\b(ganu|git|sangeet)\\s+(chalavo|bajavo|vagado)\\b", "play music");
        t = t.replaceAll("\\b(ganu|git)\\s+(bandh\\s*karo|roko)\\b", "pause music");
        t = t.replaceAll("\\balarm\\s+(lagavo|set\\s*karo)\\b", "set an alarm");
        t = t.replaceAll("\\bketla\\s+vagya\\b", "what time");
        t = t.replaceAll("\\bbattery\\s+ketli\\b", "battery");
        t = t.replaceAll("\\b(.+?)\\s+kholo\\s*$", "open $1");
        return t.replaceAll("\\s+", " ").trim();
    }

    private boolean isMessage(String q) {
        if (q.startsWith("message ") || q.startsWith("text ") || q.startsWith("sms ")
                || q.startsWith("whatsapp ")) return true;
        if (q.startsWith("tell ") && !q.startsWith("tell me")) return true;
        if (q.contains(" ko bol ") || q.contains(" se bol ") || q.contains(" ko bolo ")
                || q.contains(" ko message ") || q.contains(" ko msg ")) return true;
        if ((q.contains(" let ") && q.contains(" know "))
                || q.startsWith("ping ") || q.contains(" ping ")
                || (q.contains("shoot ") && q.contains(" text"))
                || q.startsWith("ask ") && q.split("\\s+").length > 2) return true;
        if (q.contains("send a message") || q.contains("send message")
                || q.contains("send an sms") || q.contains("send a text")
                || q.contains("message bhejo") || q.contains("message bhej")
                || q.contains("msg bhejo") || q.contains("msg bhej")) return true;
        if (q.startsWith("send ")) {
            return q.contains(" message") || q.contains(" text") || q.contains(" sms")
                    || q.startsWith("send a message") || q.startsWith("send message")
                    || q.startsWith("send an sms") || q.startsWith("send a text");
        }
        return false;
    }

    /**
     * "send tanish message hi"           -> WhatsApp
     * "text amma saying I am late"       -> SMS
     * "send rahul hi on telegram"        -> Telegram
     */
    private Reply sms(String q) {
        String app = null;
        if (q.startsWith("text ") || q.startsWith("sms ")) app = "sms";

        String s2 = q;
        String[] preps = {" on ", " via ", " using ", " through ", " in ", " with "};
        String[] apps = {"whatsapp business", "whatsapp", "telegram", "signal", "messenger",
                "instagram", "messages", "sms"};
        boolean found = false;
        for (String p : preps) {
            for (String a : apps) {
                int at = s2.indexOf(p + a);
                if (at > 0) {
                    app = a;
                    s2 = s2.substring(0, at) + s2.substring(at + (p + a).length());
                    found = true;
                    break;
                }
            }
            if (found) break;
        }
        if (!found) {
            for (String a : apps) {
                if (s2.startsWith(a + " ")) {
                    app = a;
                    s2 = s2.substring(a.length()).trim();
                    break;
                }
            }
        }
        if (app == null) app = "whatsapp";

        java.util.regex.Matcher kobol = java.util.regex.Pattern
                .compile("^(.+?)\\s+ko\\s+(?:bol|bolo|message|msg)\\s+(.+)").matcher(s2);
        if (kobol.find()) return sms("message " + kobol.group(1) + " saying " + kobol.group(2));

        java.util.regex.Matcher let = java.util.regex.Pattern
                .compile("\\blet\\s+(.+?)\\s+know\\s+(.+)").matcher(s2);
        if (let.find()) return sms("message " + let.group(1) + " saying " + let.group(2));
        java.util.regex.Matcher shoot = java.util.regex.Pattern
                .compile("\\bshoot\\s+(.+?)\\s+a\\s+text\\s+(?:saying\\s+)?(.+)").matcher(s2);
        if (shoot.find()) return sms("message " + shoot.group(1) + " saying " + shoot.group(2));
        java.util.regex.Matcher ping = java.util.regex.Pattern
                .compile("\\bping\\s+(.+?)\\s+(.+)").matcher(s2);
        if (ping.find()) return sms("message " + ping.group(1) + " saying " + ping.group(2));

        String rest = s2.replaceFirst("^(send a message|send message|send an sms|send a text"
                + "|message|text|sms|send|tell)(\\s*(to|tu|too|2|t)\\s+)?", "").trim();
        if (rest.equals(s2.trim())) {
            // the verb was in the middle: "i told X to message Y"
            int cut = -1;
            String[] verbs = {" message to ", " message ", " text to ", " text ",
                    " sms to ", " sms ", " whatsapp to ", " whatsapp "};
            for (String v : verbs) {
                int k = s2.lastIndexOf(v);
                if (k >= 0 && k + v.length() > cut) cut = k + v.length();
            }
            if (cut > 0) rest = s2.substring(cut).trim();
        }
        if (rest.isEmpty()) {
            // must arm the follow-up, or the answer falls through to the fallback
            awaitingMessageName = true;
            pendingBody = "";
            pendingApp = app;
            return new Reply("Who should I message?", "Who should I message?", true);
        }

        String who = null;
        String body = "";

        String[] splits = {" saying ", " that ", " telling ", " about ", " with text "};
        for (String sp : splits) {
            int at = rest.indexOf(sp);
            if (at > 0) {
                who = rest.substring(0, at).trim();
                body = rest.substring(at + sp.length()).trim();
                break;
            }
        }

        if (who == null) {
            String[] words = rest.split(" ");
            for (int n = Math.min(3, words.length); n >= 1; n--) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < n; i++) {
                    if (i > 0) sb.append(' ');
                    sb.append(words[i]);
                }
                String candidate = sb.toString();
                if (lookupContact(candidate) != null) {
                    who = candidate;
                    StringBuilder b = new StringBuilder();
                    for (int i = n; i < words.length; i++) {
                        if (b.length() > 0) b.append(' ');
                        b.append(words[i]);
                    }
                    body = b.toString();
                    break;
                }
            }
        }

        if (who == null) {
            // they did name someone, the phone book just didn't recognise it:
            // keep their words as the name and let the lookup offer the closest match
            boolean startsWithBody = false;
            for (String sp : splits) {
                if (rest.startsWith(sp.trim() + " ")) startsWithBody = true;
            }
            if (!startsWithBody) {
                String[] words = rest.split(" ");
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < Math.min(3, words.length); i++) {
                    if (i > 0) sb.append(' ');
                    sb.append(words[i]);
                }
                who = sb.toString().trim();
                body = "";
            }
        }

        if (who == null) {
            awaitingMessageName = true;
            pendingBody = body;
            pendingApp = app;
            boolean hi = strongHindi(q);
            return new Reply(hi ? "किसे मैसेज भेजूँ?" : "Who should I message?",
                    hi ? "किसे मैसेज भेजूँ?" : "Who should I message?", true);
        }
        who = stripNoise(who);
        if (who.isEmpty()) {
            awaitingMessageName = true;
            pendingBody = "";
            pendingApp = app;
            boolean hiAsk = strongHindi(q);
            return new Reply(hiAsk ? "किसे मैसेज भेजूँ?" : "Who should I message?",
                    hiAsk ? "किसे मैसेज भेजूँ?" : "Who should I message?", true);
        }
        body = body.replaceFirst("^(a\\s+)?(message|text|sms)\\s*", "").trim();

        // "on telegram" / "via telegram" at the end names the app, not the words to send
        java.util.regex.Matcher am = java.util.regex.Pattern
                .compile("(?i)\\s+(?:on|via|using|in|through)\\s+([a-z0-9 ]{2,20})$")
                .matcher(body);
        if (am.find()) {
            String[] appHit = resolveApp(am.group(1).trim());
            if (appHit != null) {
                app = appHit[0];
                body = body.substring(0, am.start()).trim();
            }
        }
        body = fixShort(body);

        String[] hit = lookupContact(who);
        if (hit == null) {
            awaitingMessageName = true;
            pendingBody = body;
            pendingApp = app;
            java.util.List<String> near = nearestNames(who, 3);
            if (!near.isEmpty()) {
                // offer the closest real contact and let them confirm it
                String[] cand = lookupContact(near.get(0));
                if (cand != null) {
                    msgNumber = cand[0];
                    msgName = cand[1];
                    msgBody = body;
                    msgApp = app;
                    awaitingMsgConfirm = true;
                    confirmTries = 0;
                    return new Reply("Did you mean " + cand[1] + "?",
                            "Did you mean " + cand[1] + "?", true);
                }
            }
            String hint = near.isEmpty() ? "" : "\nDid you mean: " + String.join(", ", near) + "?";
            return new Reply("I couldn't find " + who + hint + "\nWho should I message?",
                    "I couldn't find " + who + "." + (hint.isEmpty() ? "" : hint)
                            + " Who should I message?", true);
        }
        String number = hit[0];
        String name = hit[1];

        String spoken = who.toLowerCase(Locale.ROOT).trim();
        String resolved = name.toLowerCase(Locale.ROOT).trim();
        // no confirmation loop: if the name is close, use it and say who


        if (body == null || body.trim().isEmpty()) {
            msgNumber = number;
            msgName = name;
            msgApp = app;
            awaitingMsgBody = true;
            return new Reply("What should I send to " + name + "?",
                    "What should I send to " + name + "?", true);
        }

        if ("whatsapp".equals(app) || "whatsapp business".equals(app)) {
            return openWhatsApp(number, name, body);
        }
        if ("sms".equals(app) || "messages".equals(app)) {
            if (body.isEmpty()) return openComposer(number, name, "");
            if (ctx.checkSelfPermission(Manifest.permission.SEND_SMS)
                    == PackageManager.PERMISSION_GRANTED) {
                try {
                    android.telephony.SmsManager sm = android.telephony.SmsManager.getDefault();
                    sm.sendTextMessage(number, null, body, null, null);
                    return new Reply("Message sent to " + name, "Message sent to " + name + ".");
                } catch (Throwable ignored) {
                }
            }
            return openComposer(number, name, body);
        }
        return shareTo(app, name, body);
    }

    private Reply sendResolved(String number, String name, String body, String app) {
        if ("whatsapp".equals(app) || "whatsapp business".equals(app))
            return openWhatsApp(number, name, body);
        if ("sms".equals(app) || "messages".equals(app)) {
            if (!body.isEmpty()
                    && ctx.checkSelfPermission(Manifest.permission.SEND_SMS)
                    == PackageManager.PERMISSION_GRANTED) {
                try {
                    android.telephony.SmsManager sm = android.telephony.SmsManager.getDefault();
                    sm.sendTextMessage(number, null, body, null, null);
                    return new Reply("Message sent to " + name, "Message sent to " + name + ".");
                } catch (Throwable ignored) {
                }
            }
            return openComposer(number, name, body);
        }
        return shareTo(app == null ? "whatsapp" : app, name, body);
    }

    /** WhatsApp deep link, with the text typed in and waiting for one tap. */
    private Reply openWhatsApp(String number, String name, String body) {
        String intl = intlNumber(number);
        String[] pkgs = {"com.whatsapp", "com.whatsapp.w4b"};
        for (String pkg : pkgs) {
            try {
                Uri u = Uri.parse("whatsapp://send?phone=" + intl
                        + (body.isEmpty() ? "" : "&text=" + Uri.encode(body)));
                Intent i = new Intent(Intent.ACTION_VIEW, u);
                i.setPackage(pkg);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return new Reply("WhatsApp open for " + name,
                        body.isEmpty() ? ("Opening WhatsApp for " + name + ".")
                                : ("I've written it. Tap send to " + name + "."));
            } catch (Throwable ignored) {
            }
        }
        try {
            Uri u = Uri.parse("https://wa.me/" + intl
                    + (body.isEmpty() ? "" : "?text=" + Uri.encode(body)));
            Intent i = new Intent(Intent.ACTION_VIEW, u);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return new Reply("Opening WhatsApp for " + name,
                    "I've written it. Tap send to " + name + ".");
        } catch (Throwable ignored) {
        }
        if (!body.isEmpty()) return openComposer(number, name, body);
        return new Reply("I couldn't open WhatsApp.");
    }

    /** Any other chat app: hand it the text and let you pick the chat. */
    private Reply shareTo(String app, String name, String body) {
        try {
            String[] hit = resolveApp(app);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, body);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (hit != null) i.setPackage(hit[1]);
            ctx.startActivity(Intent.createChooser(i, "Send to " + name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            String who = hit == null ? app : hit[0];
            String said = who + " doesn't let another app choose the chat for you, "
                    + "so I can't send it to " + name + " by name. "
                    + "Your message is in the share sheet - pick " + name + " there and hit send.";
            return new Reply(said, said);
        } catch (Throwable t) {
            return new Reply("I couldn't open " + app + ".");
        }
    }

    private static final String[][] SHORT_FIXES = {
            {"hay", "hi"}, {"high", "hi"}, {"hy", "hi"}, {"hii", "hi"}, {"hai", "hi"},
            {"helo", "hello"}, {"hellow", "hello"}, {"hlo", "hello"},
            {"thanx", "thanks"}, {"thanku", "thank you"}, {"thnx", "thanks"},
            {"gm", "good morning"}, {"gn", "good night"}
    };

    /** Only single-word messages get corrected, so a real sentence is never rewritten. */
    private static String fixShort(String body) {
        if (body == null) return null;
        String t = body.trim();
        if (t.isEmpty() || t.contains(" ")) return t;
        String low = t.toLowerCase(Locale.ROOT);
        for (String[] f : SHORT_FIXES) {
            if (f[0].equals(low)) return f[1];
        }
        return t;
    }

    /** 98765 43210 -> 919876543210, so WhatsApp accepts it. */
    private static String intlNumber(String raw) {
        String d = raw == null ? "" : raw.replaceAll("[^0-9]", "");
        if (d.startsWith("00")) d = d.substring(2);
        if (d.length() == 11 && d.startsWith("0")) d = d.substring(1);
        if (d.length() == 10) d = "91" + d;
        return d;
    }

    private Reply openComposer(String number, String name, String body) {
        try {
            Intent i = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number)));
            if (!body.isEmpty()) i.putExtra("sms_body", body);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return new Reply("Messaging " + name + " — tap send",
                    body.isEmpty() ? ("Opening a message to " + name + ".")
                            : ("I've written it. Tap send to " + name + "."));
        } catch (Throwable t) {
            return new Reply("I couldn't open messages.");
        }
    }

    /** {number, display name} for a spoken contact name, or null. */
    /** The nearest names in the phone book, so a failed lookup can offer something. */
    private java.util.List<String> nearestNames(String target, int howMany) {
        java.util.List<String> out = new java.util.ArrayList<String>();
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) return out;
        String want = fold(target);
        if (want.isEmpty()) return out;
        Cursor c = null;
        try {
            java.util.TreeMap<Integer, String> ranked = new java.util.TreeMap<Integer, String>();
            c = ctx.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME},
                    null, null, null);
            if (c == null) return out;
            int seen = 0;
            while (c.moveToNext() && seen < 4000) {
                seen++;
                String n = c.getString(0);
                if (n == null || n.trim().isEmpty()) continue;
                int d = distance(fold(n), want);
                int cap = want.length() <= 4 ? 2 : 5;   // "are" must not match "Abhay"
                if (d <= cap) ranked.put(d * 1000 + out.size(), n);
            }
            for (String n : ranked.values()) {
                if (out.size() >= howMany) break;
                if (!out.contains(n)) out.add(n);
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                if (c != null) c.close();
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    private String[] lookupContact(String target) {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) return null;
        Cursor c = null;
        try {
            String[] proj = {ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER};
            c = ctx.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
            if (c == null) return null;
            String bestNum = null, bestName = null;
            int bestCat = 99, bestDist = 999, seen = 0;
            while (c.moveToNext() && seen < 4000) {
                seen++;
                String n = c.getString(0);
                String num = c.getString(1);
                if (n == null || num == null || num.trim().isEmpty()) continue;
                String ln = n.toLowerCase(Locale.ROOT).trim();
                String flat = fold(ln);
                String want = fold(target);
                if (want.isEmpty()) continue;
                int cat, dist = 0;
                if (flat.equals(want)) cat = 0;
                else if (flat.startsWith(want)) cat = 1;
                else if (flat.contains(want)) cat = 2;
                else {
                    dist = distance(flat, want);
                    int allow = want.length() <= 4 ? 1 : want.length() <= 8 ? 2 : 3;
                    if (dist > allow) continue;
                    cat = 3;
                }
                if (cat < bestCat || (cat == bestCat && dist < bestDist)) {
                    bestCat = cat;
                    bestDist = dist;
                    bestNum = num;
                    bestName = n;
                }
            }
            if (bestNum == null) return null;
            return new String[]{bestNum, bestName};
        } catch (Throwable t) {
            return null;
        } finally {
            try {
                if (c != null) c.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private Reply call(String q) {
        // "i told X call Y" - the name is what follows the word "call", not the whole sentence
        String after = q;
        int at = q.lastIndexOf(" call ");
        if (at >= 0) after = q.substring(at + 6);
        else if (q.contains(" phone ")) after = q.substring(q.lastIndexOf(" phone ") + 7);
        else if (q.contains(" ring ")) after = q.substring(q.lastIndexOf(" ring ") + 6);
        else if (q.contains("connect me to ")) after = q.substring(q.indexOf("connect me to ") + 14);
        else if (q.contains("make a call to ")) after = q.substring(q.indexOf("make a call to ") + 15);
        else if (q.contains("place a call to ")) after = q.substring(q.indexOf("place a call to ") + 16);
        else if (q.contains(" on the phone")) after = q.substring(q.indexOf("get ") + 4,
                q.indexOf(" on the phone"));
        else if (q.contains(" a ring")) after = q.substring(q.indexOf("give ") + 5,
                q.indexOf(" a ring"));
        else after = q.replaceFirst("^(call|phone|ring|dial)\\s+", "");
        String target = stripNoise(after);
        String dialable = spokenToDigits(target);
        if (dialable.length() >= 7 && dialable.length() <= 15)
            return placeCall(dialable, dialable);
        if (target.isEmpty()) {
            awaitingCallName = true;
            boolean hi = isHindi(q);
            return new Reply(hi ? "किसे कॉल करूँ?" : "Who should I call?",
                    hi ? "किसे कॉल करूँ?" : "Who should I call?", true);
        }

        if (target.matches("[+0-9 ]+") && target.replaceAll("[^0-9]", "").length() >= 3) {
            return placeCall(target.replaceAll("[^+0-9]", ""), target.trim());
        }

        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS)
                != PackageManager.PERMISSION_GRANTED) {
            return new Reply("Contacts permission needed",
                    "Open Panther and allow Contacts, then ask me again.");
        }

        Cursor c = null;
        try {
            String[] proj = {ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER};
            c = ctx.getContentResolver().query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI, proj, null, null,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC");
            if (c == null) return new Reply("I couldn't read contacts.");

            String bestNum = null, bestName = null;
            int bestCat = 99, bestDist = 999, seen = 0;
            while (c.moveToNext() && seen < 4000) {
                seen++;
                String n = c.getString(0);
                String num = c.getString(1);
                if (n == null || num == null || num.trim().isEmpty()) continue;
                String ln = n.toLowerCase(Locale.ROOT).trim();

                int cat, dist = 0;
                if (ln.equals(target)) {
                    cat = 0;
                } else if (ln.startsWith(target)) {
                    cat = 1;
                } else if (ln.contains(target)) {
                    cat = 2;
                } else {
                    dist = distance(ln, target);
                    int allow = target.length() <= 4 ? 1 : target.length() <= 8 ? 2 : 3;
                    if (dist > allow) continue;
                    cat = 3;
                }
                if (cat < bestCat || (cat == bestCat && dist < bestDist)) {
                    bestCat = cat;
                    bestDist = dist;
                    bestNum = num;
                    bestName = n;
                }
            }
            if (bestNum == null) {
                java.util.List<String> nearCall = nearestNames(target, 3);
                if (!nearCall.isEmpty()) {
                    String[] cand = lookupContact(nearCall.get(0));
                    if (cand != null) {
                        awaitingCallConfirm = true;
                        pendingNumber = cand[0];
                        pendingName = cand[1];
                        return new Reply("Did you mean " + cand[1] + "?",
                                "Did you mean " + cand[1] + "?", true);
                    }
                }
                String ch = nearCall.isEmpty() ? ""
                        : "\nClosest: " + String.join(", ", nearCall);
                return new Reply("I couldn't find " + target + ch + "\nWho should I call?",
                        "I couldn't find " + target + "." + ch + " Who should I call?", true);
            }
            if (bestCat <= 2) return placeCall(bestNum, bestName);

            pendingNumber = bestNum;
            pendingName = bestName;
            return new Reply("Did you mean " + bestName + "?",
                    "Did you mean " + bestName + "?", true);
        } catch (Throwable t) {
            return new Reply("I couldn't read contacts.");
        } finally {
            try {
                if (c != null) c.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** Devanagari, or at least two Hindi words - one loanword is not enough. */
    public static boolean strongHindi(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x0900 && c <= 0x097F) return true;
        }
        String q = " " + s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ")
                .replaceAll("\\s+", " ") + " ";
        java.util.regex.Matcher hm = HINDI_WORDS.matcher(q);
        int hits = 0;
        while (hm.find() && hits < 2) hits++;
        return hits >= 2;
    }

    /** Yes/no as the recogniser actually writes them: "yas", "yah", "haan", "na". */
    private static int answer(String t) {
        String f = norm(t);   // NOT fold(): that rewrites y -> i and breaks "yes"
        if (f.matches("^(yes|yas|yah|yeh|ya|y|haan|han|ha|haa|ok|okay|okey|sure|correct|sahi|bilkul|send|sendit|doit|done)$"))
            return 1;
        if (f.matches("^(no|nah|na|nhi|nahi|nai|cancel|cansel|stop|wrong|mat|dont|not)$"))
            return -1;
        return 0;
    }

    /** "shree"/"shri", "ee"/"i", "oo"/"u" are the same sound; treat them as equal. */
    private static String fold(String s) {
        String t = norm(s);
        t = t.replace("ee", "i").replace("oo", "u").replace("aa", "a").replace("ph", "f");
        t = t.replace("y", "i");
        return t;
    }

    /** Edit distance, so "pita shree" still finds "pita shri". */
    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    /** Turns "nine eight seven six" into 9876 so a spoken number can be dialled. */
    private static String spokenToDigits(String s) {
        StringBuilder sb = new StringBuilder();
        String t = s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ");
        for (String w : t.split("\\s+")) {
            if (w.isEmpty()) continue;
            if (w.matches("\\d+")) { sb.append(w); continue; }
            switch (w) {
                case "zero": case "oh": case "o": sb.append('0'); break;
                case "one": case "won": sb.append('1'); break;
                case "two": case "to": case "too": sb.append('2'); break;
                case "three": sb.append('3'); break;
                case "four": case "for": sb.append('4'); break;
                case "five": sb.append('5'); break;
                case "six": sb.append('6'); break;
                case "seven": sb.append('7'); break;
                case "eight": case "ate": sb.append('8'); break;
                case "nine": sb.append('9'); break;
                default: break;
            }
        }
        return sb.toString();
    }

    private Reply placeCall(String number, String who) {
        try {
            Intent i;
            if (ctx.checkSelfPermission(Manifest.permission.CALL_PHONE)
                    == PackageManager.PERMISSION_GRANTED) {
                i = new Intent(Intent.ACTION_CALL, Uri.parse("tel:" + Uri.encode(number)));
            } else {
                i = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number)));
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return new Reply("Calling " + who + ".");
        } catch (Throwable t) {
            return new Reply("I couldn't place the call.");
        }
    }

    // ------------------------------------------------------------ apps

    /** "play my bhajan playlist" -> "bhajan" */
    private static String playlistName(String q) {
        String t = q.replaceAll("(?i)\\b(play|start|put on|my|the|from|on|in|please)\\b", " ");
        int at = t.indexOf("playlist");
        if (at > 0) t = t.substring(0, at);
        // Gujarati, romanised: same ideas as the Hinglish rules above
        t = t.replaceAll("^(.+?)\\s+ne\\s+(?:call|phone|fon)\\s+(?:karo|kar)\\s*$", "call $1");
        t = t.replaceAll("^(.+?)\\s+ne\\s+(?:message|msg|sandesh)\\s+(?:moklo|mokal|moklo chho)\\s*$",
                "message $1");
        t = t.replaceAll("\\b(torch|light)\\s+(chalu\\s*karo|chalu|on\\s*karo)\\b", "torch on");
        t = t.replaceAll("\\b(torch|light)\\s+(bandh\\s*karo|bandh|band|off\\s*karo)\\b", "torch off");
        t = t.replaceAll("\\bandharu\\s+chhe\\b", "torch on");
        t = t.replaceAll("\\bavaj\\s+(vadharo|vadho|vadharo chho)\\b", "volume up");
        t = t.replaceAll("\\bavaj\\s+(ochho|ochhi|dhimu)\\s*karo\\b", "volume down");
        t = t.replaceAll("\\bavaj\\s+(bandh\\s*karo|band)\\b", "mute");
        t = t.replaceAll("\\b(ganu|git|sangeet)\\s+(chalavo|bajavo|vagado)\\b", "play music");
        t = t.replaceAll("\\b(ganu|git)\\s+(bandh\\s*karo|roko)\\b", "pause music");
        t = t.replaceAll("\\balarm\\s+(lagavo|set\\s*karo)\\b", "set an alarm");
        t = t.replaceAll("\\bketla\\s+vagya\\b", "what time");
        t = t.replaceAll("\\bbattery\\s+ketli\\b", "battery");
        t = t.replaceAll("\\b(.+?)\\s+kholo\\s*$", "open $1");
        return t.replaceAll("\\s+", " ").trim();
    }

    /** His own clock app, if it is installed: "Melody Clock" or similar. */
    private String[] ownClock() {
        for (String[] a : apps) {
            String l = a[1].toLowerCase(Locale.ROOT);
            if (l.contains("melody") && l.contains("clock")) return a;
        }
        for (String[] a : apps) {
            if (a[2].toLowerCase(Locale.ROOT).contains("melodyclock")) return a;
        }
        return null;
    }

    /** Finds an app named anywhere in the sentence, ignoring filler words. */
    private String[] namedApp(String q) {
        for (String w : q.split(" ")) {
            if (w.length() < 3) continue;
            if (STOP.matcher(w).matches()) continue;
            String[] hit = resolveAppStrict(w);
            if (hit != null) return hit;
        }
        return null;
    }

    private static final Pattern STOP = Pattern.compile(
            "play|song|songs|music|track|tracks|from|that|this|with|into|inside|please|the|and"
                    + "|playlist|list|some|any|one|for|you|your|mine|my|is|are|in|on|of|to|me"
                    + "|something|anything|open|start|listen|hear");

    /** No guessing at all: exact label, initials, prefix or substring only. */
    public String[] resolveAppStrict(String target) {
        if (System.currentTimeMillis() - appsLoadedAt > 60000) loadApps();
        return findApp(target, false);
    }

    public String[] resolveApp(String target) {
        if (System.currentTimeMillis() - appsLoadedAt > 60000) loadApps();
        String[] hit = findApp(target);
        if (hit == null) {
            loadApps();
            hit = findApp(target);
        }
        return hit;
    }

    private String[] findApp(String target) {
        return findApp(target, true);
    }

    private String[] findApp(String target, boolean allowFuzzy) {
        String n = norm(target);
        if (n.isEmpty()) return null;

        String[] best = null;
        int bestScore = -1;
        for (String[] a : apps) {
            int score = scoreApp(n, a);
            if (score > bestScore) {
                bestScore = score;
                best = a;
            }
        }
        if (best != null && bestScore >= 0) return new String[]{best[1], best[2]};
        if (!allowFuzzy) return null;

        // nothing obvious - take the nearest spelling
        String[] near = null;
        int nearDist = 99;
        for (String[] a : apps) {
            String label = a[0];
            if (label.isEmpty()) continue;
            int allow = n.length() <= 5 ? 1 : 2;
            int d = distance(label, n);
            if (d <= allow && d < nearDist) {
                nearDist = d;
                near = a;
            }
        }
        return near == null ? null : new String[]{near[1], near[2]};
    }

    /**
     * Compares the spoken word against the app's own words. Comparing against the
     * glued-together label made "hare" match "OPPO Share".
     */
    private int scoreApp(String n, String[] a) {
        String label = a[0];
        if (label.equals(n)) return 100;
        if (acronym(a[1]).equals(n)) return 95;

        String[] words = a[1].toLowerCase(Locale.ROOT).split("[^a-z0-9]+");
        for (String w : words) {
            if (w.isEmpty()) continue;
            if (w.equals(n)) return 90;
            if (n.length() >= 3 && w.startsWith(n)) return 80;
        }
        if (n.length() >= 4 && label.startsWith(n)) return 78;

        // "yt music" -> "YouTube Music": every spoken word prefixes a label word
        String[] spoken = target_words(n, label);
        if (spoken != null && spoken.length > 0 && spoken.length <= words.length) {
            boolean ok = true;
            for (int i = 0; i < spoken.length; i++) {
                if (!words[i].startsWith(spoken[i])) {
                    ok = false;
                    break;
                }
            }
            if (ok && spoken[0].length() >= 2) return 76;
        }

        if (n.length() >= 5 && a[2].toLowerCase(Locale.ROOT).contains(n)) return 60;
        if (label.length() >= 4 && n.contains(label)) return 40;
        return -1;
    }

    /** Splits the spoken text back into words using the label as a guide. */
    private static String[] target_words(String n, String label) {
        java.util.List<String> parts = new java.util.ArrayList<String>();
        int at = 0;
        while (at < n.length()) {
            int end = at + 1;
            while (end <= n.length()) {
                String piece = n.substring(at, end);
                boolean known = label.contains(piece);
                if (!known) {
                    end--;
                    break;
                }
                if (end == n.length()) break;
                end++;
            }
            if (end <= at) return null;
            parts.add(n.substring(at, Math.min(end, n.length())));
            at = Math.min(end, n.length());
        }
        return parts.toArray(new String[0]);
    }

    private static String acronym(String label) {
        if (label == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String word : label.split("[^A-Za-z0-9]+")) {
            if (word.isEmpty()) continue;
            sb.append(Character.toLowerCase(word.charAt(0)));
        }
        return sb.toString();
    }

    /** The three closest names Panther can see, for when nothing matches. */
    private String closestNames(String target) {
        String n = norm(target);
        if (n.isEmpty()) return "";
        String[] names = new String[3];
        int[] dists = new int[]{99, 99, 99};
        for (String[] a : apps) {
            String label = a[0];
            if (label.isEmpty()) continue;
            int d = distance(label, n);
            for (int i = 0; i < 3; i++) {
                if (d < dists[i]) {
                    for (int k = 2; k > i; k--) {
                        dists[k] = dists[k - 1];
                        names[k] = names[k - 1];
                    }
                    dists[i] = d;
                    names[i] = a[1];
                    break;
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (String name : names) {
            if (name == null) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(name);
        }
        return sb.toString();
    }

    private Reply openApp(String target) {
        if (norm(target).isEmpty()) return new Reply("Which app?");
        String[] best = resolveApp(target);
        if (best == null) {
            String near = closestNames(target);
            if (near.isEmpty()) {
                return new Reply("I couldn't find " + target + ".",
                        "I couldn't find an app called " + target + " on this phone.");
            }
            return new Reply("I couldn't find " + target + "\nClosest: " + near,
                    "I couldn't find " + target + ".");
        }
        return launchPkg(best[1], best[0]);
    }

    private Reply launchPkg(String pkgOrHint, String label) {
        try {
            Intent i = null;
            if (pkgOrHint.equals("camera")) {
                i = new Intent("android.media.action.STILL_IMAGE_CAMERA");
            } else {
                PackageManager pm = ctx.getPackageManager();
                i = pm.getLaunchIntentForPackage(pkgOrHint);
                if (i == null) {
                    // apps hidden inside a game space have no plain launch intent
                    Intent probe = new Intent(Intent.ACTION_MAIN);
                    probe.addCategory(Intent.CATEGORY_LAUNCHER);
                    probe.setPackage(pkgOrHint);
                    List<ResolveInfo> ris = pm.queryIntentActivities(probe, 0);
                    if (ris != null && !ris.isEmpty()) {
                        ResolveInfo ri = ris.get(0);
                        i = new Intent(Intent.ACTION_MAIN);
                        i.addCategory(Intent.CATEGORY_LAUNCHER);
                        i.setComponent(new android.content.ComponentName(
                                ri.activityInfo.packageName, ri.activityInfo.name));
                    }
                }
            }
            if (i == null) return new Reply("I couldn't open " + label + ".");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return new Reply("Opening " + label + ".");
        } catch (Throwable t) {
            return new Reply("I couldn't open " + label + ".");
        }
    }

    // ------------------------------------------------------------ alarm / timer

    private Reply cancelAlarm() {
        boolean had = AlarmScheduler.hasPending(ctx);
        String label = AlarmScheduler.pendingLabel(ctx);
        AlarmScheduler.cancel(ctx);
        if (had) return new Reply("Cancelled", "Cancelled the " + label + ".");

        try {
            Intent i = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return new Reply("Opening your alarms",
                    "I had no alarm of my own running. I've opened your alarms — delete it there.");
        } catch (Throwable t) {
            return new Reply("Nothing to cancel", "You have no alarm set.");
        }
    }

    private Reply alarm(String q) {
        // "alarm after 5 minutes" is a relative time, not 5:00
        Matcher rel = Pattern.compile(
                "\\b(?:after|in|from now|baad)\\s+(\\d{1,3})\\s*(second|sec|minute|min|hour|hr)s?")
                .matcher(q);
        if (rel.find()) {
            int n = Integer.parseInt(rel.group(1));
            String unit = rel.group(2);
            long ms = n * (unit.startsWith("h") ? 3600000L
                    : unit.startsWith("se") ? 1000L
                    : unit.startsWith("s") ? 1000L : 60000L);
            java.util.Calendar c = java.util.Calendar.getInstance();
            c.add(java.util.Calendar.MILLISECOND, (int) ms);
            int h = c.get(java.util.Calendar.HOUR_OF_DAY);
            int m = c.get(java.util.Calendar.MINUTE);
            String pretty = new SimpleDateFormat("h:mm a", Locale.US).format(c.getTime());
            Intent ri = new Intent(AlarmClock.ACTION_SET_ALARM);
            ri.putExtra(AlarmClock.EXTRA_HOUR, h);
            ri.putExtra(AlarmClock.EXTRA_MINUTES, m);
            ri.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
            ri.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            String[] ownC = ownClock();
            if (ownC != null) {
                try {
                    ri.setPackage(ownC[1]);
                    ctx.startActivity(ri);
                    return new Reply("Alarm set for " + pretty, "Alarm set for " + pretty);
                } catch (Throwable ignored) {
                }
            }
            if (startQuietly(ri)) return new Reply("Alarm set for " + pretty);
            if (AlarmScheduler.setAlarm(ctx, h, m) > 0)
                return new Reply("Alarm set for " + pretty, "Alarm set for " + pretty);
        }

        int hour = -1, minute = 0;
        Matcher m = Pattern.compile("(\\d{1,2})\\s*[:.]?\\s*(\\d{2})?\\s*(am|pm)?").matcher(q);
        while (m.find()) {
            int h = Integer.parseInt(m.group(1));
            String ap = m.group(3);
            if (h > 23) continue;
            hour = h;
            minute = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
            if (ap != null) {
                if (ap.equals("pm") && hour < 12) hour += 12;
                if (ap.equals("am") && hour == 12) hour = 0;
            }
            break;
        }
        if (hour < 0 || minute > 59) {
            return new Reply("What time should the alarm be?",
                    "Tell me a time, like: set alarm at 6 30 am.");
        }
        String pretty = String.format(Locale.US, "%d:%02d", hour, minute);

        Intent i = new Intent(AlarmClock.ACTION_SET_ALARM);
        i.putExtra(AlarmClock.EXTRA_HOUR, hour);
        i.putExtra(AlarmClock.EXTRA_MINUTES, minute);
        i.putExtra(AlarmClock.EXTRA_MESSAGE, "Panther");
        i.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String[] own = ownClock();
        if (own != null) {
            try {
                Intent oi = new Intent(AlarmClock.ACTION_SET_ALARM);
                oi.putExtra(AlarmClock.EXTRA_HOUR, hour);
                oi.putExtra(AlarmClock.EXTRA_MINUTES, minute);
                oi.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                oi.setPackage(own[1]);
                oi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(oi);
                return new Reply("Alarm set for " + pretty, "Alarm set for " + pretty);
            } catch (Throwable ignored) {
            }
        }
        if (startQuietly(i)) return new Reply("Alarm set for " + pretty);

        Intent i2 = new Intent(AlarmClock.ACTION_SET_ALARM);
        i2.putExtra(AlarmClock.EXTRA_HOUR, hour);
        i2.putExtra(AlarmClock.EXTRA_MINUTES, minute);
        i2.putExtra(AlarmClock.EXTRA_SKIP_UI, false);
        i2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (startQuietly(i2))
            return new Reply("Alarm for " + pretty + " — tap save", "I've filled in " + pretty + ". Tap save.");

        if (openClockApp())
            return new Reply("Alarm for " + pretty + " — set it here",
                    "Your phone wouldn't let me set it. I've opened the clock app.");
        if (AlarmScheduler.setAlarm(ctx, hour, minute) > 0)
            return new Reply("Alarm set for " + pretty + " — Panther will ring",
                    "Alarm set for " + pretty + ". Panther will ring.");
        return new Reply("Clock app not reachable",
                "I couldn't reach the clock app. " + lastError);
    }

    private Reply timer(String q) {
        Matcher m = Pattern.compile("(\\d+)\\s*(second|sec|minute|min|hour|hr)").matcher(q);
        if (!m.find()) return new Reply("How long? Say: timer 5 minutes.");
        int n = Integer.parseInt(m.group(1));
        String unit = m.group(2);
        int secs = n;
        if (unit.startsWith("min")) secs = n * 60;
        else if (unit.startsWith("h")) secs = n * 3600;

        Intent i = new Intent(AlarmClock.ACTION_SET_TIMER);
        i.putExtra(AlarmClock.EXTRA_LENGTH, secs);
        i.putExtra(AlarmClock.EXTRA_MESSAGE, "Panther");
        i.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String pretty = n + " " + (unit.startsWith("min") ? "minute" : unit.startsWith("h") ? "hour" : "second")
                + (n > 1 ? "s" : "");
        if (startQuietly(i)) return new Reply("Timer set for " + pretty);

        Intent i2 = new Intent(AlarmClock.ACTION_SET_TIMER);
        i2.putExtra(AlarmClock.EXTRA_LENGTH, secs);
        i2.putExtra(AlarmClock.EXTRA_SKIP_UI, false);
        i2.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        String[] ownT = ownClock();
        if (ownT != null) {
            try {
                Intent oi = new Intent(AlarmClock.ACTION_SET_TIMER);
                oi.putExtra(AlarmClock.EXTRA_LENGTH, secs);
                oi.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
                oi.setPackage(ownT[1]);
                oi.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(oi);
                return new Reply("Timer for " + pretty, "Timer set for " + pretty);
            } catch (Throwable ignored) {
            }
        }
        if (startQuietly(i2)) return new Reply("Timer for " + pretty + " — tap start",
                "I've filled in " + pretty + ". Tap start.");
        if (openClockApp()) return new Reply("Timer for " + pretty + " — set it here",
                "Your phone wouldn't let me set it. I've opened the clock app.");
        if (AlarmScheduler.setTimer(ctx, secs) > 0)
            return new Reply("Timer set for " + pretty + " — Panther will ring",
                    "Timer set for " + pretty + ". Panther will ring.");
        return new Reply("Clock app not reachable",
                "I couldn't reach the clock app. " + lastError);
    }

    private boolean startQuietly(Intent i) {
        try {
            ctx.startActivity(i);
            return true;
        } catch (Throwable t) {
            lastError = String.valueOf(t.getClass().getSimpleName());
            return false;
        }
    }

    private boolean openClockApp() {
        PackageManager pm = ctx.getPackageManager();
        try {
            Intent probe = new Intent(AlarmClock.ACTION_SET_ALARM);
            List<ResolveInfo> list = pm.queryIntentActivities(probe, 0);
            if (list != null && !list.isEmpty()) {
                ResolveInfo ri = list.get(0);
                Intent i = new Intent(Intent.ACTION_MAIN);
                i.setComponent(new android.content.ComponentName(
                        ri.activityInfo.packageName, ri.activityInfo.name));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(i);
                return true;
            }
        } catch (Throwable ignored) {
        }
        String[] pkgs = {"com.google.android.deskclock", "com.android.deskclock",
                "com.nothing.deskclock", "com.oneplus.deskclock", "com.miui.clock"};
        for (String pkg : pkgs) {
            try {
                Intent li = pm.getLaunchIntentForPackage(pkg);
                if (li != null) {
                    li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(li);
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    // ------------------------------------------------------------------- maths

    private Reply maths(String q) {
        String s = q;
        s = s.replace("what is", "").replace("whats", "").replace("what's", "")
                .replace("calculate", "").replace("how much is", "").replace("equals", "")
                .replace("=", "").trim();
        s = s.replace("multiplied by", "*").replace("times", "*").replace(" into ", "*")
                .replace(" plus ", "+").replace(" add ", "+")
                .replace(" minus ", "-").replace(" subtract ", "-")
                .replace("divided by", "/").replace("divide by", "/").replace(" over ", "/")
                .replace(" x ", "*").replace("percent of", "*0.01*");
        if (!s.matches("[0-9+\\-*/.() ]+")) return null;
        if (!s.matches(".*[+\\-*/].*")) return null;
        try {
            Parser p = new Parser(s);
            double v = p.parse();
            if (Double.isNaN(v) || Double.isInfinite(v)) return null;
            String out = (Math.abs(v - Math.rint(v)) < 1e-9)
                    ? String.valueOf((long) Math.rint(v))
                    : String.format(Locale.US, "%.4f", v);
            return new Reply("That's " + out + ".");
        } catch (Throwable t) {
            return null;
        }
    }

    private static class Parser {
        private final String s;
        private int i = 0;

        Parser(String s) {
            this.s = s;
        }

        double parse() {
            double v = expr();
            skip();
            if (i < s.length()) throw new RuntimeException("bad");
            return v;
        }

        private void skip() {
            while (i < s.length() && s.charAt(i) == ' ') i++;
        }

        private double expr() {
            double v = term();
            while (true) {
                skip();
                if (i < s.length() && (s.charAt(i) == '+' || s.charAt(i) == '-')) {
                    char op = s.charAt(i++);
                    double r = term();
                    v = op == '+' ? v + r : v - r;
                } else return v;
            }
        }

        private double term() {
            double v = factor();
            while (true) {
                skip();
                if (i < s.length() && (s.charAt(i) == '*' || s.charAt(i) == '/')) {
                    char op = s.charAt(i++);
                    double r = factor();
                    v = op == '*' ? v * r : v / r;
                } else return v;
            }
        }

        private double factor() {
            skip();
            if (i < s.length() && s.charAt(i) == '(') {
                i++;
                double v = expr();
                skip();
                if (i < s.length() && s.charAt(i) == ')') i++;
                return v;
            }
            if (i < s.length() && s.charAt(i) == '-') {
                i++;
                return -factor();
            }
            int st = i;
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
            if (st == i) throw new RuntimeException("bad");
            return Double.parseDouble(s.substring(st, i));
        }
    }
}
