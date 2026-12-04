package dev.hakkan.golgollauncher;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.FileProvider;
import androidx.lifecycle.Lifecycle;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;

final class AppUpdates {
    private static final String REPOSITORY = "HakkanShah/GolGol-Launcher";
    private static final String LATEST_RELEASE_URL = "https://github.com/" + REPOSITORY + "/releases/latest";
    private static final long CHECK_INTERVAL = 15 * 60 * 1000L;
    private static final long REMINDER_INTERVAL = 24 * 60 * 60 * 1000L;
    private static final long MAX_APK_BYTES = 100 * 1024 * 1024L;

    private final LiveWallpaperSettings activity;
    private final SharedPreferences preferences;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ActivityResultLauncher<Intent> sourceSettings;
    private final File apk;
    private boolean busy;
    private long lastAutomaticAttempt;
    private com.google.android.material.progressindicator.LinearProgressIndicator progress;
    private Runnable pendingResult;
    private androidx.appcompat.app.AlertDialog dialog;

    AppUpdates(LiveWallpaperSettings activity) {
        this.activity = activity;
        preferences = activity.getSharedPreferences("app_updates", 0);
        apk = new File(activity.getCacheDir(), "updates/GolGol-Launcher.apk");
        sourceSettings = activity.registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(), result -> {
                    if (activity.getPackageManager().canRequestPackageInstalls() && apk.isFile()) {
                        verifyAndInstall();
                    }
                });
    }

    void onResume() {
        if (pendingResult != null) {
            Runnable result = pendingResult;
            pendingResult = null;
            result.run();
        } else {
            check(false);
        }
    }

    void check(boolean manual) {
        if (busy || (dialog != null && dialog.isShowing())) return;
        long elapsed = System.currentTimeMillis() - preferences.getLong("last_check", 0);
        if (!manual) {
            long now = android.os.SystemClock.elapsedRealtime();
            if ((elapsed >= 0 && elapsed < CHECK_INTERVAL)
                    || (lastAutomaticAttempt != 0 && now - lastAutomaticAttempt < CHECK_INTERVAL)) return;
            lastAutomaticAttempt = now;
        } else {
            showProgress(R.string.update_checking, true);
        }
        run(() -> {
            AvailableUpdate update = findAvailableUpdate(activity);
            deliver(() -> {
                long now = System.currentTimeMillis();
                preferences.edit().putLong("last_check", now).apply();
                if (update == null) {
                    if (manual) showStatus(R.string.update_check, R.string.update_current);
                    return;
                }
                long dismissedAt = preferences.getLong("update_dismissed_at", 0);
                boolean dismissedRecently = update.tag.equals(preferences.getString("update_dismissed_tag", ""))
                        && now >= dismissedAt && now - dismissedAt < REMINDER_INTERVAL;
                if (manual || !dismissedRecently) offer(update.tag, update.url, update.digest, update.size);
            });
        }, manual ? R.string.update_check_failed : 0);
    }

    static AvailableUpdate findAvailableUpdate(android.content.Context context) throws Exception {
        JSONObject release = readRelease();
        String tag = release.getString("tag_name");
        PackageInfo installed = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
        if (release.optBoolean("draft") || release.optBoolean("prerelease")
                || !isNewer(tag, installed.versionName)) return null;
        JSONArray assets = release.getJSONArray("assets");
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String name = asset.getString("name");
            if (!name.equals("GolGol-Launcher.apk")
                    && !name.equals("GolGolLauncher-" + tag.substring(1) + ".apk")
                    && !name.equals("GolGol-Launcher-" + tag.substring(1) + "-debug.apk")) continue;
            String url = "https://github.com/" + REPOSITORY + "/releases/download/" + tag + "/" + name;
            String digest = asset.optString("digest");
            long size = asset.optLong("size");
            if (url.equals(asset.optString("browser_download_url"))
                    && digest.matches("sha256:[0-9a-f]{64}") && size > 0 && size <= MAX_APK_BYTES) {
                return new AvailableUpdate(tag, url, digest, size);
            }
        }
        throw new IOException("Missing verified update APK");
    }

    static final class AvailableUpdate {
        final String tag;
        final String url;
        final String digest;
        final long size;

        AvailableUpdate(String tag, String url, String digest, long size) {
            this.tag = tag;
            this.url = url;
            this.digest = digest;
            this.size = size;
        }
    }

    private void offer(String tag, String url, String digest, long size) {
        dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.update_available, tag.substring(1)))
                .setMessage(activity.getString(R.string.update_details,
                        android.text.format.Formatter.formatShortFileSize(activity, size)))
                .setNegativeButton(R.string.update_later, (d, which) -> deferReminder(tag))
                .setOnCancelListener(d -> deferReminder(tag))
                .setPositiveButton(R.string.update_download, (d, which) -> {
                    showProgress(R.string.update_downloading, false);
                    run(() -> {
                        download(url, digest, size);
                        deliver(this::showInstallReady);
                    }, R.string.update_download_failed);
                }).show();
    }

    private void deferReminder(String tag) {
        preferences.edit()
                .putString("update_dismissed_tag", tag)
                .putLong("update_dismissed_at", System.currentTimeMillis())
                .apply();
    }

    private void showProgress(int title, boolean indeterminate) {
        android.view.View content = activity.getLayoutInflater().inflate(R.layout.dialog_update_progress, null);
        progress = content.findViewById(R.id.update_progress);
        progress.setIndeterminate(indeterminate);
        dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .setView(content)
                .setCancelable(false)
                .show();
    }

    private void showInstallReady() {
        dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.update_ready)
                .setMessage(R.string.update_description)
                .setNegativeButton(R.string.update_later, null)
                .setPositiveButton(R.string.update_install, (d, which) -> install())
                .show();
    }

    private void showCheckFailure(Exception error) {
        int message = R.string.update_check_failed;
        if (error instanceof ReleaseHttpException) {
            int status = ((ReleaseHttpException) error).status;
            if (status == 403 || status == 429) message = R.string.update_check_limited;
        } else if (error instanceof java.net.UnknownHostException
                || error instanceof java.net.SocketTimeoutException) {
            message = R.string.update_check_connection;
        }
        dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.update_problem)
                .setMessage(message)
                .setNegativeButton(R.string.update_view_github, (d, which) -> openReleasePage())
                .setPositiveButton(R.string.update_retry, (d, which) ->
                        activity.getWindow().getDecorView().post(() -> check(true)))
                .show();
    }

    private void openReleasePage() {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(LATEST_RELEASE_URL)));
        } catch (android.content.ActivityNotFoundException e) {
            message(R.string.update_browser_unavailable);
        }
    }

    private void showStatus(int title, int body) {
        dialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .setMessage(body)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void download(String url, String digest, long size) throws Exception {
        File directory = apk.getParentFile();
        if (directory == null || (!directory.isDirectory() && !directory.mkdirs())) {
            throw new IOException("Could not create update cache");
        }
        File partial = File.createTempFile("download-", ".apk", directory);
        HttpsURLConnection connection = null;
        try {
            connection = open(url, "application/octet-stream");
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            long written = 0;
            int lastPercent = 0;
            try (InputStream input = connection.getInputStream();
                 FileOutputStream output = new FileOutputStream(partial)) {
                byte[] buffer = new byte[32 * 1024];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    written += count;
                    if (written > size || Thread.currentThread().isInterrupted()) {
                        throw new IOException("Download exceeded expected size or was cancelled");
                    }
                    output.write(buffer, 0, count);
                    sha256.update(buffer, 0, count);
                    int percent = (int) (99L * written / size);
                    if (percent >= lastPercent + 2) {
                        lastPercent = percent;
                        activity.runOnUiThread(() -> {
                            if (progress != null) progress.setProgressCompat(percent, true);
                        });
                    }
                }
            }
            StringBuilder hash = new StringBuilder("sha256:");
            for (byte value : sha256.digest()) {
                hash.append(Character.forDigit((value & 0xff) >>> 4, 16));
                hash.append(Character.forDigit(value & 0xf, 16));
            }
            if (written != size || !digest.contentEquals(hash)) throw new IOException("APK digest mismatch");
            verify(partial);
            if (!partial.renameTo(apk)) throw new IOException("Could not stage verified APK");
        } finally {
            if (connection != null) connection.disconnect();
            partial.delete();
        }
    }

    private void verify(File file) throws Exception {
        PackageManager manager = activity.getPackageManager();
        int flags = PackageManager.GET_SIGNING_CERTIFICATES;
        PackageInfo installed = manager.getPackageInfo(activity.getPackageName(), flags);
        PackageInfo candidate = manager.getPackageArchiveInfo(file.getAbsolutePath(), flags);
        if (candidate == null || !installed.packageName.equals(candidate.packageName)
                || candidate.getLongVersionCode() <= installed.getLongVersionCode()
                || candidate.signingInfo == null || installed.signingInfo == null
                || !Arrays.equals(candidate.signingInfo.getApkContentsSigners(),
                        installed.signingInfo.getApkContentsSigners())) {
            throw new IOException("The APK cannot upgrade this installation");
        }
    }

    private void verifyAndInstall() {
        run(() -> {
            verify(apk);
            deliver(this::install);
        }, R.string.update_download_failed);
    }

    private void install() {
        if (!activity.getPackageManager().canRequestPackageInstalls()) {
            dialog = new MaterialAlertDialogBuilder(activity)
                    .setTitle(R.string.update_permission_title)
                    .setMessage(R.string.update_permission_message)
                    .setNegativeButton(R.string.update_later, null)
                    .setPositiveButton(R.string.update_open_settings, (d, which) -> {
                        try {
                            sourceSettings.launch(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + activity.getPackageName())));
                        } catch (android.content.ActivityNotFoundException e) {
                            message(R.string.update_install_failed);
                        }
                    }).show();
            return;
        }
        Uri uri = FileProvider.getUriForFile(activity, activity.getPackageName() + ".updates", apk);
        Intent intent = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            activity.startActivity(intent);
        } catch (android.content.ActivityNotFoundException e) {
            message(R.string.update_install_failed);
        }
    }

    private static JSONObject readRelease() throws Exception {
        HttpsURLConnection connection = open("https://api.github.com/repos/" + REPOSITORY
                + "/releases/latest", "application/vnd.github+json");
        try {
            int status = connection.getResponseCode();
            if (status != HttpsURLConnection.HTTP_OK) throw new ReleaseHttpException(status);
            try (InputStream input = connection.getInputStream()) {
                return parseRelease(input);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static JSONObject parseRelease(InputStream input) throws Exception {
        ByteArrayOutputStream response = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (response.size() + count > 512 * 1024) throw new IOException("Release metadata too large");
            response.write(buffer, 0, count);
        }
        return new JSONObject(new String(response.toByteArray(), java.nio.charset.StandardCharsets.UTF_8));
    }

    private static final class ReleaseHttpException extends IOException {
        final int status;

        ReleaseHttpException(int status) {
            super("GitHub release request returned HTTP " + status);
            this.status = status;
        }
    }

    private static HttpsURLConnection open(String url, String accept) throws IOException {
        HttpsURLConnection connection = (HttpsURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(20000);
        connection.setRequestProperty("Accept", accept);
        connection.setRequestProperty("User-Agent", "GolGol-Launcher-Android");
        return connection;
    }

    static boolean isNewer(String tag, String installed) {
        if (installed == null || !tag.matches("v[0-9]{1,9}\\.[0-9]{1,9}\\.[0-9]{1,9}")
                || !installed.matches("[0-9]{1,9}\\.[0-9]{1,9}\\.[0-9]{1,9}")) return false;
        String[] latest = tag.substring(1).split("\\.");
        String[] current = installed.split("\\.");
        for (int i = 0; i < latest.length; i++) {
            int comparison = Integer.compare(Integer.parseInt(latest[i]), Integer.parseInt(current[i]));
            if (comparison != 0) return comparison > 0;
        }
        return false;
    }

    private void run(UpdateTask task, int error) {
        busy = true;
        worker.execute(() -> {
            try {
                task.run();
            } catch (Exception e) {
                Log.w("GolGolUpdates", "Update operation failed", e);
                String event = e instanceof ReleaseHttpException
                        ? "GitHub release check: HTTP " + ((ReleaseHttpException) e).status
                        : "Update operation failed";
                SupportReport.record(activity, event, e);
                deliver(() -> {
                    if (error == R.string.update_check_failed) showCheckFailure(e);
                    else if (error != 0) showStatus(R.string.update_problem, error);
                });
            }
        });
    }

    private void deliver(Runnable action) {
        activity.runOnUiThread(() -> {
            busy = false;
            if (progress != null) {
                progress = null;
                dialog.dismiss();
            }
            Lifecycle.State state = activity.getLifecycle().getCurrentState();
            if (state.isAtLeast(Lifecycle.State.RESUMED)) {
                action.run();
            } else if (state != Lifecycle.State.DESTROYED) {
                pendingResult = action;
            }
        });
    }

    private void message(int text) {
        Toast.makeText(activity, text, Toast.LENGTH_LONG).show();
    }

    void close() {
        worker.shutdownNow();
        if (dialog != null) dialog.dismiss();
    }

    private interface UpdateTask {
        void run() throws Exception;
    }
}
