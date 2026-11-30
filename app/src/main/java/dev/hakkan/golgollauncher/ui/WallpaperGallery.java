package dev.hakkan.golgollauncher.ui;

import android.content.Context;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.function.Consumer;

import dev.hakkan.golgollauncher.R;

final class WallpaperGallery {
    private static final int[] TITLES = {
            R.string.wallpaper_violet_transit, R.string.wallpaper_tidal_chart,
            R.string.wallpaper_contour_lines, R.string.wallpaper_kiln_sun
    };
    private static final int[] IMAGES = {
            R.drawable.wallpaper_violet_transit, R.drawable.wallpaper_tidal_chart,
            R.drawable.wallpaper_contour_lines, R.drawable.wallpaper_kiln_sun
    };

    static void showOptions(Context context, @StringRes int photoLabel, Runnable pickPhoto,
                            Consumer<Uri> onSelected, Runnable reset) {
        CharSequence[] labels = reset == null
                ? new CharSequence[]{context.getText(R.string.wallpaper_gallery), context.getText(photoLabel)}
                : new CharSequence[]{context.getText(R.string.wallpaper_gallery), context.getText(photoLabel),
                        context.getText(R.string.wallpaper_reset)};
        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.wallpaper_background)
                .setItems(labels, (dialog, which) -> {
                    if (which == 0) {
                        show(context, onSelected);
                    } else if (which == 1) {
                        pickPhoto.run();
                    } else {
                        reset.run();
                    }
                })
                .show();
    }

    private static void show(Context context, Consumer<Uri> onSelected) {
        LayoutInflater inflater = LayoutInflater.from(context);
        View content = inflater.inflate(R.layout.dialog_wallpaper_gallery, null);
        LinearLayout choices = content.findViewById(R.id.wallpaper_choices);
        AlertDialog parent = new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.wallpaper_gallery)
                .setView(content)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        for (int i = 0; i < IMAGES.length; i++) {
            int title = TITLES[i];
            int image = IMAGES[i];
            View tile = inflater.inflate(R.layout.item_wallpaper_gallery, choices, false);
            ((ImageView) tile.findViewById(R.id.wallpaper_thumbnail)).setImageResource(image);
            ((TextView) tile.findViewById(R.id.wallpaper_name)).setText(title);
            tile.setContentDescription(context.getString(title));
            tile.setOnClickListener(view -> {
                parent.dismiss();
                preview(context, title, image, onSelected);
            });
            choices.addView(tile);
        }
        parent.show();
    }

    private static void preview(Context context, @StringRes int title, @DrawableRes int image,
                                Consumer<Uri> onSelected) {
        ImageView preview = (ImageView) LayoutInflater.from(context)
                .inflate(R.layout.dialog_wallpaper_preview, null);
        preview.setImageResource(image);
        new MaterialAlertDialogBuilder(context)
                .setTitle(title)
                .setView(preview)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.wallpaper_use, (dialog, which) ->
                        onSelected.accept(Uri.parse("android.resource://" + context.getPackageName() + "/" + image)))
                .show();
    }

    private WallpaperGallery() {}
}
