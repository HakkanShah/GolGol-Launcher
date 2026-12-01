package dev.hakkan.golgollauncher;

import android.app.Activity;
import android.app.WallpaperManager;
import android.appwidget.AppWidgetManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

/** Handles a widget tap without placing a window over the launcher. */
public final class SphereShortcutActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int widgetId = PopUpSphereWidget.validWidgetId(this, getIntent());
        if (widgetId != AppWidgetManager.INVALID_APPWIDGET_ID
                && !GolGolWallpaperService.activateShortcut(this, widgetId)) {
            Intent preview = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                    .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                            new ComponentName(this, GolGolWallpaperService.class));
            try {
                startActivity(preview);
                Toast.makeText(this, R.string.popup_wallpaper_setup, Toast.LENGTH_LONG).show();
            } catch (ActivityNotFoundException e) {
                Toast.makeText(this, R.string.sphere_picker_unavailable, Toast.LENGTH_SHORT).show();
            }
        }
        finish();
    }
}
