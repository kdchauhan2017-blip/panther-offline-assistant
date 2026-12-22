package com.keshav.offlineassistant;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.widget.RemoteViews;

/** A one-cell home screen shortcut: tap it and Panther starts listening. */
public class PantherWidget extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        Intent i = new Intent(context, AssistantService.class);
        i.putExtra("listen", true);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;

        PendingIntent pi = PendingIntent.getForegroundService(context, 41, i, flags);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_panther);
        views.setOnClickPendingIntent(R.id.widget_root, pi);

        for (int id : ids) manager.updateAppWidget(id, views);
    }
}
