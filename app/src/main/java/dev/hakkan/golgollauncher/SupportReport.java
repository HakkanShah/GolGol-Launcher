package dev.hakkan.golgollauncher;

import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.widget.Toast;

import androidx.core.content.FileProvider;
import androidx.preference.PreferenceManager;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;

public final class SupportReport {
    private static final String EMAIL = "hakkanparbej@gmail.com";
    private static final String GMAIL = "com.google.android.gm";
    private static final int MAX_LOG_LENGTH = 4096;

    private SupportReport() {}

    /** Records a short app-owned event without exception messages or user content. */
    public static synchronized void record(Context context, String event, Exception error) {
        SharedPreferences log = context.getSharedPreferences("support_diagnostics", Context.MODE_PRIVATE);
        String entry = Instant.now() + " " + event;
        if (error != null) entry += " (" + error.getClass().getSimpleName() + ")";
        String history = log.getString("events", "") + entry + "\n";
        if (history.length() > MAX_LOG_LENGTH) {
            history = history.substring(history.indexOf('\n', history.length() - MAX_LOG_LENGTH) + 1);
        }
        log.edit().putString("events", history).apply();
    }

    public static void compose(Context context, boolean feature) {
        try {
            File directory = new File(context.getCacheDir(), "support");
            if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Support cache unavailable");
            File[] files = directory.listFiles();
            if (files != null) {
                long cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000;
                for (File file : files) {
                    if (file.isFile() && file.lastModified() < cutoff) file.delete();
                }
            }
            File report = File.createTempFile("golgol-diagnostics-", ".txt", directory);
            Files.write(report.toPath(), diagnostics(context).getBytes(StandardCharsets.UTF_8));
            Uri attachment = FileProvider.getUriForFile(context, context.getPackageName() + ".updates", report);
            Intent draft = new Intent(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_EMAIL, new String[] { EMAIL })
                    .putExtra(Intent.EXTRA_SUBJECT, context.getString(
                            feature ? R.string.support_feature_subject : R.string.support_issue_subject))
                    .putExtra(Intent.EXTRA_TEXT, context.getString(
                            feature ? R.string.support_feature_body : R.string.support_issue_body))
                    .putExtra(Intent.EXTRA_STREAM, attachment)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            draft.setClipData(ClipData.newRawUri("GolGol diagnostics", attachment));
            openEmail(context, draft);
        } catch (IOException | ActivityNotFoundException | SecurityException e) {
            Toast.makeText(context, R.string.support_email_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    private static void openEmail(Context context, Intent draft) {
        try {
            context.startActivity(new Intent(draft).setPackage(GMAIL));
        } catch (ActivityNotFoundException e) {
            Intent email = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + EMAIL));
            java.util.List<Intent> clients = new java.util.ArrayList<>();
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (android.content.pm.ResolveInfo info : context.getPackageManager().queryIntentActivities(email, 0)) {
                String packageName = info.activityInfo.packageName;
                Intent candidate = new Intent(draft).setPackage(packageName);
                if (seen.add(packageName) && candidate.resolveActivity(context.getPackageManager()) != null) {
                    clients.add(candidate);
                }
            }
            if (clients.isEmpty()) throw e;
            Intent chooser = Intent.createChooser(clients.remove(0), context.getString(R.string.support_choose_email));
            chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, clients.toArray(new Intent[0]));
            context.startActivity(chooser);
        }
    }

    private static String diagnostics(Context context) {
        SharedPreferences settings = PreferenceManager.getDefaultSharedPreferences(context);
        String wallpaperStatus = "Not reported by Android";
        try {
            WallpaperManager manager = WallpaperManager.getInstance(context);
            WallpaperInfo wallpaper = Build.VERSION.SDK_INT >= 34
                    ? manager.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM) : manager.getWallpaperInfo();
            if (wallpaper != null) {
                wallpaperStatus = context.getPackageName().equals(wallpaper.getPackageName()) ? "GolGol" : "Other";
            }
        } catch (SecurityException ignored) {
            // Some Android builds restrict wallpaper metadata.
        }
        String appVersion = "Unknown";
        try {
            android.content.pm.PackageInfo app = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            appVersion = app.versionName + " (" + app.getLongVersionCode() + ")";
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {
            // Keep the rest of the report available.
        }
        String events = context.getSharedPreferences("support_diagnostics", Context.MODE_PRIVATE)
                .getString("events", "");
        return "GolGol Launcher diagnostics\n"
                + "App version: " + appVersion + "\n"
                + "Device: " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                + "Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "Home wallpaper: " + wallpaperStatus + "\n"
                + "Home sphere enabled: " + settings.getBoolean("pref_permanent_sphere_enabled", false) + "\n"
                + "Sphere page: " + Math.max(1, settings.getInt("pref_active_page", 1)) + "\n"
                + "Lock-screen motion: " + settings.getBoolean(GolGolWallpaperService.PREF_LOCK_SCREEN_MOTION, false) + "\n"
                + "\nRecent GolGol events\n" + (events.isEmpty() ? "No errors recorded.\n" : events);
    }
}
