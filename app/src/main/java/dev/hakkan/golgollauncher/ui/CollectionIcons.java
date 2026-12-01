package dev.hakkan.golgollauncher.ui;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;

final class CollectionIcons {
    private CollectionIcons() {}

    static void populate(GridLayout grid, Collection<String> packages, int limit, boolean showLabels) {
        grid.removeAllViews();
        Context context = grid.getContext();
        PackageManager manager = context.getPackageManager();
        ArrayList<String> names = new ArrayList<>(packages);
        Collections.sort(names);
        float density = context.getResources().getDisplayMetrics().density;
        for (String packageName : names) {
            if (grid.getChildCount() == limit) break;
            ApplicationInfo app;
            try {
                app = manager.getApplicationInfo(packageName, 0);
            } catch (PackageManager.NameNotFoundException e) {
                continue;
            }
            ImageView icon = new ImageView(context);
            icon.setImageDrawable(app.loadIcon(manager));
            int size = Math.round(40 * density);
            if (showLabels) {
                LinearLayout item = new LinearLayout(context);
                item.setGravity(Gravity.CENTER_VERTICAL);
                GridLayout.LayoutParams cell = new GridLayout.LayoutParams();
                cell.width = 0;
                cell.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
                cell.setMargins(0, 0, Math.round(8 * density), Math.round(8 * density));
                item.setLayoutParams(cell);
                item.addView(icon, new LinearLayout.LayoutParams(size, size));
                TextView label = new TextView(context);
                label.setText(app.loadLabel(manager));
                label.setMaxLines(2);
                label.setEllipsize(TextUtils.TruncateAt.END);
                label.setPadding(Math.round(6 * density), 0, 0, 0);
                item.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
                grid.addView(item);
            } else {
                GridLayout.LayoutParams cell = new GridLayout.LayoutParams();
                cell.width = size;
                cell.height = size;
                cell.setMargins(0, 0, Math.round(8 * density), Math.round(8 * density));
                grid.addView(icon, cell);
            }
        }
    }
}
