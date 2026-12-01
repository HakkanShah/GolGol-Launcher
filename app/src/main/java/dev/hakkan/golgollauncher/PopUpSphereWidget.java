package dev.hakkan.golgollauncher;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.RemoteViews;

public final class PopUpSphereWidget extends AppWidgetProvider {
    public static final String EXTRA_POPUP_WIDGET_ID = "popup_widget_id";
    public static final String ACTION_PINNED = "dev.hakkan.golgollauncher.POPUP_PINNED";
    public static final String PREF_POPUP_ONLY = "pref_popup_only";
    private static int openWidget = AppWidgetManager.INVALID_APPWIDGET_ID;

    static void usePopupOnHomeScreen(Context context) {
        androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                .edit().putBoolean(PREF_POPUP_ONLY, true).apply();
    }

    static int validWidgetId(Context context, Intent intent) {
        int id = intent.getIntExtra(EXTRA_POPUP_WIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return id;
        android.appwidget.AppWidgetProviderInfo widget = AppWidgetManager.getInstance(context).getAppWidgetInfo(id);
        return widget != null && new ComponentName(context, PopUpSphereWidget.class).equals(widget.provider)
                ? id : AppWidgetManager.INVALID_APPWIDGET_ID;
    }

    static void setOpenWidget(Context context, int id) {
        int previous = openWidget;
        if (previous == id) return;
        openWidget = id;
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        if (previous != AppWidgetManager.INVALID_APPWIDGET_ID) update(context, manager, previous);
        if (id != AppWidgetManager.INVALID_APPWIDGET_ID) update(context, manager, id);
    }

    public static void refresh(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        for (int id : manager.getAppWidgetIds(new ComponentName(context, PopUpSphereWidget.class))) {
            update(context, manager, id);
        }
    }

    @Override public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) refresh(context);
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) update(context, manager, id);
    }

    private static void update(Context context, AppWidgetManager manager, int id) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_popup_sphere);
        boolean hidden = id == openWidget;
        views.setViewVisibility(R.id.popup_widget_icon, hidden ? View.INVISIBLE : View.VISIBLE);
        Intent open = new Intent(context, SphereShortcutActivity.class)
                .setAction(Intent.ACTION_VIEW)
                .putExtra(EXTRA_POPUP_WIDGET_ID, id);
        PendingIntent click = PendingIntent.getActivity(context, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.popup_widget_icon, click);
        manager.updateAppWidget(id, views);
    }
}
