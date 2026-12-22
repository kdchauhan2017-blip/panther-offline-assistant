package com.keshav.offlineassistant;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

public class AlarmReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String label = intent == null ? "Alarm" : intent.getStringExtra("label");
        Intent s = new Intent(context, AlarmService.class);
        s.putExtra("label", label == null ? "Alarm" : label);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(s);
            else context.startService(s);
        } catch (Throwable t) {
            try {
                context.startService(s);
            } catch (Throwable ignored) {
            }
        }
    }
}
