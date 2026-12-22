package com.keshav.offlineassistant;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/** Panther's own alarm, used when the phone's clock app refuses the request. */
public class AlarmScheduler {

    private static final String PREFS = "panther_alarm";
    private static final String FIRE = "com.keshav.offlineassistant.FIRE";

    public static long setAlarm(Context ctx, int hour, int minute) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, hour);
        c.set(Calendar.MINUTE, minute);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        if (c.getTimeInMillis() <= System.currentTimeMillis()) {
            c.add(Calendar.DAY_OF_YEAR, 1);
        }
        return setAt(ctx, c.getTimeInMillis(), "Alarm");
    }

    public static long setTimer(Context ctx, int seconds) {
        return setAt(ctx, System.currentTimeMillis() + seconds * 1000L, "Timer");
    }

    private static long setAt(Context ctx, long when, String label) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return 0;

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;

            Intent fire = new Intent(ctx, AlarmReceiver.class);
            fire.setAction(FIRE);
            fire.putExtra("label", label);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, 1001, fire, flags);

            Intent show = new Intent(ctx, MainActivity.class);
            show.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            PendingIntent showPi = PendingIntent.getActivity(ctx, 1002, show, flags);

            try {
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(when, showPi), pi);
            } catch (Throwable t) {
                try {
                    am.setExact(AlarmManager.RTC_WAKEUP, when, pi);
                } catch (Throwable t2) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, pi);
                }
            }
            remember(ctx, when, label);
            return when;
        } catch (Throwable t) {
            return 0;
        }
    }

    public static boolean hasPending(Context ctx) {
        try {
            long at = prefs(ctx).getLong("at", 0);
            return at > System.currentTimeMillis();
        } catch (Throwable t) {
            return false;
        }
    }

    public static String pendingLabel(Context ctx) {
        try {
            SharedPreferences p = prefs(ctx);
            long at = p.getLong("at", 0);
            String label = p.getString("label", "alarm");
            if (at <= 0) return "alarm";
            return label.toLowerCase(Locale.US) + " at "
                    + new SimpleDateFormat("h:mm a", Locale.US).format(new Date(at));
        } catch (Throwable t) {
            return "alarm";
        }
    }

    public static void cancel(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            Intent fire = new Intent(ctx, AlarmReceiver.class);
            fire.setAction(FIRE);
            PendingIntent pi = PendingIntent.getBroadcast(ctx, 1001, fire, flags);
            if (am != null) am.cancel(pi);
            pi.cancel();
        } catch (Throwable ignored) {
        }
        try {
            ctx.stopService(new Intent(ctx, AlarmService.class));
        } catch (Throwable ignored) {
        }
        try {
            prefs(ctx).edit().clear().apply();
        } catch (Throwable ignored) {
        }
    }

    private static void remember(Context ctx, long when, String label) {
        try {
            prefs(ctx).edit().putLong("at", when).putString("label", label).apply();
        } catch (Throwable ignored) {
        }
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
