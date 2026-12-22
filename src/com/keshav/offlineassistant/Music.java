package com.keshav.offlineassistant;

import android.Manifest;
import android.app.SearchManager;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** "play <song>", "play <song> from Spotify", "play <song> from my phone". */
public class Music {

    private static final String[] PREFERRED = {
            "com.spotify.music", "com.google.android.apps.youtube.music",
            "com.google.android.youtube", "com.jio.media.jiobeats", "com.gaana",
            "com.wynk.music", "com.amazon.mp3", "com.soundcloud.android"
    };

    private static final String[] ONLINE_ONLY = {
            "com.google.android.apps.youtube.music", "com.spotify.music",
            "com.google.android.youtube", "com.gaana", "com.jio.media.jiobeats",
            "com.wynk.music", "com.amazon.mp3", "com.soundcloud.android",
            "com.deezer.android.app", "com.aspiro.tidal"
    };

    private static final String[] SEARCH_ONLY = {
            "com.google.android.apps.youtube.music", "com.google.android.youtube",
            "com.gaana", "com.jio.media.jiobeats", "com.wynk.music",
            "com.amazon.mp3", "com.soundcloud.android"
    };

    private static final String[][] WEB = {
            {"com.google.android.apps.youtube.music", "https://music.youtube.com/search?q="},
            {"com.spotify.music", "https://open.spotify.com/search/"},
            {"com.google.android.youtube", "https://www.youtube.com/results?search_query="},
            {"com.gaana", "https://gaana.com/search/"},
            {"com.jio.media.jiobeats", "https://www.jiosaavn.com/search/"},
            {"com.wynk.music", "https://wynk.in/music/search/"},
            {"com.amazon.mp3", "https://music.amazon.in/search/"},
            {"com.soundcloud.android", "https://soundcloud.com/search?q="}
    };

    private final Context ctx;
    private final Commands apps;

    public Music(Context c, Commands apps) {
        this.ctx = c;
        this.apps = apps;
    }

    /** "play my bhajan playlist" - the standard playlist search, so the app starts it. */
    public Commands.Reply playPlaylist(String pkg, String name) {
        if (pkg == null) return null;
        try {
            android.content.Intent i = new android.content.Intent(
                    android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH);
            i.putExtra(android.provider.MediaStore.EXTRA_MEDIA_FOCUS,
                    "vnd.android.cursor.dir/playlist");
            i.putExtra(android.app.SearchManager.QUERY, name);
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            i.setPackage(pkg);
            ctx.startActivity(i);
            return new Commands.Reply("Playing your " + name + " playlist",
                    "Playing your " + name + " playlist.");
        } catch (Throwable t) {
            return null;
        }
    }

    /** Opens the music app itself, on its library, for "play from my playlist". */
    public Commands.Reply openLibrary() {
        String pkg = firstInstalled();
        if (pkg == null) return null;
        try {
            android.content.Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return null;
            i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return new Commands.Reply("Opening " + labelOf(pkg) + " — pick from your playlist",
                    "Opening " + labelOf(pkg) + ". Your playlist is in there.");
        } catch (Throwable t) {
            return null;
        }
    }

    public Commands.Reply play(String q) {
        String s = q.replaceFirst("^play\\s+", "").trim();

        String appName = null;
        Matcher m = Pattern.compile("\\s+(?:from|on|in|using|with|via)\\s+(.+)$").matcher(s);
        if (m.find()) {
            appName = m.group(1).trim();
            if (appName.matches(".*\\b(playlist|my songs|my music|my library|queue)\\b.*")) {
                appName = null;   // "from my playlist" is not an app
            }
            s = s.substring(0, m.start()).trim();
        }
        s = s.replaceAll("^(the\\s+)?(song|track|music)\\s+", "")
                .replaceAll("\\s+(song|track)$", "")
                .trim();

        boolean forceLocal = appName != null && isLocalAlias(appName);
        if (forceLocal) appName = null;

        String pkg = null;
        String label = null;
        if (appName != null && !appName.isEmpty()) {
            String[] hit = apps.resolveAppStrict(appName);
            if (hit == null) {
                // "in the car" is not an app - keep it as part of the song title
                s = q.replaceFirst("^play\\s+", "").trim();
                appName = null;
            } else {
                label = hit[0];
                pkg = hit[1];
            }
        }

        boolean online = isOnline();

        String low = s.toLowerCase(Locale.ROOT);
        if (low.contains("playlist") || low.equals("my songs") || low.equals("my music")
                || low.equals("my library") || low.equals("my favourites")
                || low.equals("my favorites")) {
            String target = pkg != null ? pkg : firstInstalled();
            if (target != null) {
                String name = labelOf(target);
                openApp(target);
                return new Commands.Reply("Opening " + name,
                        "Opening " + name + ". Your playlist is in there.");
            }
        }

        String bare = s.replaceAll("^(a|the|some|my)\\s+", "").trim();
        String title = (bare.equals("song") || bare.equals("songs") || bare.equals("music")
                || bare.equals("track") || bare.equals("something") || bare.isEmpty()) ? "" : s;

        if (title.isEmpty()) {
            if (pkg != null) {
                boolean ok = openApp(pkg);
                return new Commands.Reply(ok ? "Opening " + label + "." : "I couldn't open " + label + ".");
            }
            return new Commands.Reply("Which song?",
                    "Tell me a song name, or say: play <song> from Spotify.");
        }

        if (forceLocal) {
            Commands.Reply local = playLocal(title);
            if (local != null) return local;
            return new Commands.Reply("Not on your phone",
                    "I couldn't find " + title + " in your device files.");
        }

        if (pkg != null) {
            if (!online && isIn(ONLINE_ONLY, pkg)) {
                return new Commands.Reply("You're offline",
                        "You're offline, so " + label + " can't search for it. "
                                + "If you've downloaded the song, open " + label + " and play it from there.");
            }
            if (sendPlayFromSearch(pkg, title)) {
                if (isIn(SEARCH_ONLY, pkg)) {
                    return new Commands.Reply("Asked " + label + " for " + title,
                            "I asked " + label + " to play " + title
                                    + ". These apps usually open a search instead.");
                }
                return new Commands.Reply("Playing " + title + " on " + label + ".",
                        "Playing " + title + " on " + label + ".");
            }
            Commands.Reply local = playLocal(title);
            if (local != null) return local;
            if (isIn(SEARCH_ONLY, pkg) && openSearchPage(pkg, title)) {
                return new Commands.Reply("Search opened in " + label,
                        label + " won't start a song by itself, so I opened the search for "
                                + title + ". Tap the first result.");
            }
            boolean ok = openApp(pkg);
            return new Commands.Reply(ok ? ("Opened " + label) : "I couldn't open " + label + ".",
                    ok ? ("I couldn't start the song, so I opened " + label + ".")
                            : ("I couldn't open " + label + "."));
        }

        if (!online) {
            Commands.Reply local = playLocal(title);
            if (local != null) return local;
            return new Commands.Reply("You're offline",
                    "You're offline and " + title + " isn't in your device files. "
                            + "Spotify and YouTube Music need internet.");
        }

        String target = firstInstalled();
        if (target != null) {
            String name = labelOf(target);
            if (sendPlayFromSearch(target, title)) {
                if (isIn(SEARCH_ONLY, target)) {
                    return new Commands.Reply("Asked " + name + " for " + title,
                            "I asked " + name + " to play " + title
                                    + ". These apps usually open a search instead.");
                }
                return new Commands.Reply("Playing " + title + " on " + name + ".",
                        "Playing " + title + " on " + name + ".");
            }
            if (openSearchPage(target, title)) {
                return new Commands.Reply("Search opened in " + name,
                        "I opened a search for " + title + " in " + name + ". Tap the first result.");
            }
        }

        Commands.Reply local = playLocal(title);
        if (local != null) return local;
        return new Commands.Reply("No music app answered",
                "I couldn't find a music app to open. Say: play " + title + " from my phone.");
    }

    private static boolean isLocalAlias(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        return n.contains("device") || n.contains("phone") || n.contains("local")
                || n.contains("file") || n.contains("offline") || n.contains("storage")
                || n.contains("downloads") || n.contains("my music");
    }

    private static boolean isIn(String[] list, String pkg) {
        for (String p : list) if (p.equals(pkg)) return true;
        return false;
    }

    /** Melody Player if it is on the phone, otherwise any music app. */
    private String melody() {
        try {
            String[] hit = apps.resolveAppStrict("melody player");
            if (hit == null) hit = apps.resolveAppStrict("melody");
            if (hit != null) return hit[1];
        } catch (Throwable ignored) {
        }
        return null;
    }

    private String firstInstalled() {
        String m = melody();
        if (m != null) return m;
        PackageManager pm = ctx.getPackageManager();
        for (String p : PREFERRED) {
            try {
                if (pm.getLaunchIntentForPackage(p) != null) return p;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private String labelOf(String pkg) {
        try {
            PackageManager pm = ctx.getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Throwable t) {
            return "the music app";
        }
    }

    private boolean isOnline() {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean sendPlayFromSearch(String pkg, String title) {
        try {
            Intent i = new Intent("android.media.action.MEDIA_PLAY_FROM_SEARCH");
            i.putExtra("android.intent.extra.focus", "vnd.android.cursor.item/audio");
            i.putExtra(SearchManager.QUERY, title);
            i.putExtra(MediaStore.EXTRA_MEDIA_TITLE, title);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            i.setPackage(pkg);
            ctx.startActivity(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean openSearchPage(String pkg, String title) {
        for (String[] row : WEB) {
            if (!row[0].equals(pkg)) continue;
            try {
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(row[1] + Uri.encode(title)));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                i.setPackage(pkg);
                ctx.startActivity(i);
                return true;
            } catch (Throwable ignored) {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(row[1] + Uri.encode(title)));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                    return true;
                } catch (Throwable ignored2) {
                }
            }
        }
        return false;
    }

    private boolean openApp(String pkg) {
        try {
            Intent i = ctx.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) return false;
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Plays a file from the phone through the system player. */
    private Commands.Reply playLocal(String title) {
        String perm = Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_AUDIO
                : Manifest.permission.READ_EXTERNAL_STORAGE;
        if (ctx.checkSelfPermission(perm) != PackageManager.PERMISSION_GRANTED) return null;

        Cursor c = null;
        try {
            String[] proj = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST};
            c = ctx.getContentResolver().query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj,
                    MediaStore.Audio.Media.TITLE + " LIKE ?",
                    new String[]{"%" + title + "%"},
                    MediaStore.Audio.Media.TITLE + " ASC");
            if (c == null || !c.moveToFirst()) return null;

            long id = c.getLong(0);
            String found = c.getString(1);
            String artist = c.getString(2);
            String who = artist == null ? "" : " by " + artist;
            Uri uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id);

            try {
                Intent view = new Intent(Intent.ACTION_VIEW);
                view.setDataAndType(uri, "audio/*");
                view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                ctx.startActivity(view);
                return new Commands.Reply("Playing " + found + who,
                        "Playing " + found + who + " from your phone.");
            } catch (Throwable noPlayer) {
                Intent i = new Intent(ctx, PlayerService.class);
                i.setAction(PlayerService.ACTION_PLAY);
                i.setData(uri);
                i.putExtra("title", found + who);
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
                else ctx.startService(i);
                return new Commands.Reply("Playing " + found + who,
                        "Playing " + found + who + " from your phone.");
            }
        } catch (Throwable t) {
            return null;
        } finally {
            try {
                if (c != null) c.close();
            } catch (Throwable ignored) {
            }
        }
    }
}
