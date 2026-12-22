package com.keshav.offlineassistant;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;

/**
 * What Android launches when you use the assistant gesture (long-press home,
 * or the corner swipe). It just wakes Panther up and gets out of the way.
 */
public class AssistActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent i = new Intent(this, AssistantService.class);
        i.putExtra("listen", true);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Throwable ignored) {
        }
        finish();
        overridePendingTransition(0, 0);
    }
}
