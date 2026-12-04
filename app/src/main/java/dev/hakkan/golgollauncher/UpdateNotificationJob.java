package dev.hakkan.golgollauncher;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;

public final class UpdateNotificationJob extends JobService {
    static final String ACTION_OPEN_UPDATE = "dev.hakkan.golgollauncher.OPEN_UPDATE";
    private static final String CHANNEL = "app_updates";
    private static final int JOB_ID = 586;
    private static final int INITIAL_JOB_ID = 587;
    private static final int NOTIFICATION_ID = 586;
    private static final long PERIOD_MS = 60 * 60 * 1000L;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final java.util.Map<Integer, Thread> runningJobs = new java.util.HashMap<>();

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("app_updates", MODE_PRIVATE);
    }

    public static boolean isEnabled(Context context) {
        return isOptedIn(context) && canNotify(context);
    }

    public static boolean isOptedIn(Context context) {
        return preferences(context).getBoolean("notifications_enabled", false);
    }

    private static boolean canNotify(Context context) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = manager.getNotificationChannel(CHANNEL);
        return manager.areNotificationsEnabled()
                && (channel == null || channel.getImportance() != NotificationManager.IMPORTANCE_NONE);
    }

    public static boolean setEnabled(Context context, boolean enabled) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (!enabled) {
            preferences(context).edit().putBoolean("notifications_enabled", false).apply();
            scheduler.cancel(JOB_ID);
            scheduler.cancel(INITIAL_JOB_ID);
            context.getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
            return false;
        }
        if (!canNotify(context)) return false;
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,
                context.getString(R.string.update_notifications), NotificationManager.IMPORTANCE_DEFAULT));
        if (!scheduleIfNeeded(context, scheduler)) return false;
        preferences(context).edit().putBoolean("notifications_enabled", true).apply();
        return true;
    }

    static void restoreSchedule(Context context) {
        if (isEnabled(context)) scheduleIfNeeded(context, context.getSystemService(JobScheduler.class));
    }

    private static boolean scheduleIfNeeded(Context context, JobScheduler scheduler) {
        JobInfo existing = scheduler.getPendingJob(JOB_ID);
        if (existing != null && existing.getIntervalMillis() == PERIOD_MS) return true;
        ComponentName service = new ComponentName(context, UpdateNotificationJob.class);
        try {
            JobInfo periodic = new JobInfo.Builder(JOB_ID, service)
                    .setPersisted(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(PERIOD_MS)
                    .build();
            if (scheduler.schedule(periodic) != JobScheduler.RESULT_SUCCESS) return false;
            scheduler.schedule(new JobInfo.Builder(INITIAL_JOB_ID, service)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .build());
            return true;
        } catch (SecurityException error) {
            SupportReport.record(context, "Could not schedule update notifications", error);
            return false;
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        if (!isEnabled(this)) return false;
        Thread worker = new Thread(() -> {
            try {
                AppUpdates.AvailableUpdate update = AppUpdates.findAvailableUpdate(this);
                Thread owner = Thread.currentThread();
                mainHandler.post(() -> finishCheck(params, owner, update, false));
            } catch (Exception error) {
                if (!Thread.currentThread().isInterrupted()) {
                    SupportReport.record(this, "Background update check failed", error);
                }
                Thread owner = Thread.currentThread();
                mainHandler.post(() -> finishCheck(params, owner, null, true));
            }
        }, "GolGol update notification");
        runningJobs.put(params.getJobId(), worker);
        worker.start();
        return true;
    }

    private void finishCheck(JobParameters params, Thread owner, AppUpdates.AvailableUpdate update, boolean retry) {
        if (!runningJobs.remove(params.getJobId(), owner)) return;
        if (isEnabled(this) && !retry) {
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (update == null) {
                manager.cancel(NOTIFICATION_ID);
            } else if (!update.tag.equals(preferences(this).getString("last_notified_tag", ""))) {
                Intent open = new Intent(this, LiveWallpaperSettings.class)
                        .setAction(ACTION_OPEN_UPDATE)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                PendingIntent tap = PendingIntent.getActivity(this, NOTIFICATION_ID, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
                manager.notify(NOTIFICATION_ID, new Notification.Builder(this, CHANNEL)
                        .setSmallIcon(R.drawable.ic_permanent_sphere)
                        .setLargeIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
                        .setContentTitle(getString(R.string.update_available, update.tag.substring(1)))
                        .setContentText(getString(R.string.update_notification_body))
                        .setContentIntent(tap)
                        .setAutoCancel(true)
                        .build());
                preferences(this).edit().putString("last_notified_tag", update.tag).apply();
            }
        }
        jobFinished(params, retry);
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        Thread worker = runningJobs.remove(params.getJobId());
        if (worker != null) worker.interrupt();
        return isEnabled(this);
    }
}
