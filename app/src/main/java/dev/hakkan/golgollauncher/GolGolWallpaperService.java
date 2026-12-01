package dev.hakkan.golgollauncher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.SurfaceHolder;
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration;
import com.badlogic.gdx.backends.android.AndroidLiveWallpaperService;

public class GolGolWallpaperService extends AndroidLiveWallpaperService {
    private TouchOverlayView overlayView;
    private WindowManager.LayoutParams overlayParams;
    private boolean isOverlayAdded;
    private SharedPreferences prefs;
    private volatile GolGolWallpaperEngine visibleHomeEngine;
    private volatile long homeWindowEpoch;
    public static final String PREF_LOCK_SCREEN_MOTION = "pref_lock_screen_motion";
    public static final String PREF_LOCK_SCREEN_DRAG_STATUS = "lock_screen_drag_status";
    private boolean lockProbeStarted;
    private GolGolWallpaperEngine lockDragEngine;
    private static final long LOCK_FRAME_DELAY_MS = 50;
    private static final long ACTIVE_LOCK_FRAME_DELAY_MS = 34;
    private static final long IDLE_FRAME_DELAY_MS = 34;
    private static final long TOUCH_BOOST_MS = 650;
    private final Handler wallpaperHandler = new Handler(Looper.getMainLooper());
    private volatile boolean lockScreenShowing;
    private volatile boolean displayInteractive = true;
    private volatile boolean lockMotionEnabled;
    private GolGolWallpaperEngine visiblePreviewEngine;
    private KeyguardManager keyguard;
    private PowerManager power;
    private volatile boolean sphereEnabled;
    private volatile boolean popupOnly;
    private volatile boolean shortcutActive;
    private volatile long shortcutSession;
    private static GolGolWallpaperService runningService;
    private boolean batterySaver;
    private int targetFps = 120;
    private long lastTouchUptime = -TOUCH_BOOST_MS;
    private WallpaperRenderMode renderMode = WallpaperRenderMode.STOPPED;
    private final SharedPreferences.OnSharedPreferenceChangeListener motionPreferences = (settings, key) -> {
        if (PREF_LOCK_SCREEN_MOTION.equals(key) || "pref_permanent_sphere_enabled".equals(key)
                || "pref_target_fps".equals(key) || PopUpSphereWidget.PREF_POPUP_ONLY.equals(key)) {
            readMotionPreferences();
            if (!popupOnly) clearShortcutSession();
            updateRenderMode();
        }
    };
    private final Runnable screenStateCheck = this::refreshScreenState;
    private final BroadcastReceiver screenEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) clearShortcutSession();
            refreshScreenState();
            updateRenderMode();
            wallpaperHandler.removeCallbacks(screenStateCheck);
            if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())) {
                // Some devices report the keyguard after the display wakes.
                wallpaperHandler.postDelayed(screenStateCheck, 180);
                wallpaperHandler.postDelayed(screenStateCheck, 700);
            }
        }
    };
    private final Runnable motionFrame = new Runnable() {
        @Override public void run() {
            if (!isPacedMotion() || app == null) return;
            if (renderMode == WallpaperRenderMode.LOCK_SCREEN_MOTION && lockDragEngine != null) {
                lockDragEngine.deliverLockDrag();
            }
            app.getGraphics().requestRendering();
            wallpaperHandler.postDelayed(this, nextFrameDelay());
        }
    };

    public static volatile boolean isActivityActive = false;

    private final Application.ActivityLifecycleCallbacks activityCallbacks = new Application.ActivityLifecycleCallbacks() {
        private int resumedActivities;

        @Override public void onActivityCreated(Activity activity, Bundle state) {}
        @Override public void onActivityStarted(Activity activity) {}

        @Override public void onActivityResumed(Activity activity) {
            resumedActivities++;
            isActivityActive = true;
            homeWindowEpoch++;
            removeOverlay();
            updateRenderMode();
        }

        @Override public void onActivityPaused(Activity activity) {
            resumedActivities = Math.max(0, resumedActivities - 1);
            isActivityActive = resumedActivities > 0;
            updateRenderMode();
        }

        @Override public void onActivityStopped(Activity activity) {}
        @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
        @Override public void onActivityDestroyed(Activity activity) {}
    };

    boolean isHomeWallpaperVisible() {
        return visibleHomeEngine != null;
    }

    long getHomeWindowEpoch() {
        return homeWindowEpoch;
    }

    boolean isLockScreenShowing() {
        return lockScreenShowing;
    }

    boolean isDisplayInteractive() {
        return displayInteractive;
    }

    boolean isLockMotionEnabled() {
        return lockMotionEnabled;
    }

    boolean usesPopupOnHomeScreen() {
        return popupOnly;
    }

    boolean isShortcutActive() {
        return popupOnly && shortcutActive;
    }

    long getShortcutSession() {
        return shortcutSession;
    }

    boolean shouldShowSphere() {
        return !isActivityActive && (popupOnly
                ? shortcutActive && !lockScreenShowing && displayInteractive
                : sphereEnabled);
    }

    static boolean activateShortcut(Context context, int id) {
        GolGolWallpaperService service = runningService;
        if (service == null) return false;
        if (!service.isHomeWallpaperVisible()) {
            android.app.WallpaperInfo wallpaper = android.app.WallpaperManager.getInstance(context).getWallpaperInfo();
            if (wallpaper == null || !new android.content.ComponentName(context, GolGolWallpaperService.class)
                    .equals(wallpaper.getComponent())) return false;
        }
        service.refreshScreenState();
        if (!service.displayInteractive || service.lockScreenShowing) return true;
        PopUpSphereWidget.usePopupOnHomeScreen(context);
        if (!service.shortcutActive) {
            service.shortcutSession++;
            service.lastTouchUptime = SystemClock.uptimeMillis();
        }
        service.shortcutActive = true;
        PopUpSphereWidget.setOpenWidget(context, id);
        service.homeWindowEpoch++;
        service.updateRenderMode();
        return true;
    }

    private void clearShortcutSession() {
        if (!shortcutActive) return;
        shortcutActive = false;
        homeWindowEpoch++;
        PopUpSphereWidget.setOpenWidget(this, android.appwidget.AppWidgetManager.INVALID_APPWIDGET_ID);
    }

    private void readMotionPreferences() {
        popupOnly = prefs.getBoolean(PopUpSphereWidget.PREF_POPUP_ONLY, false);
        lockMotionEnabled = prefs.getBoolean(PREF_LOCK_SCREEN_MOTION, false);
        sphereEnabled = prefs.getBoolean("pref_permanent_sphere_enabled", false);
        try {
            targetFps = Math.max(30, Math.min(120, Integer.parseInt(prefs.getString("pref_target_fps", "120"))));
        } catch (NumberFormatException e) {
            targetFps = 120;
        }
    }

    private boolean isPacedMotion() {
        return renderMode == WallpaperRenderMode.HOME_MOTION
                || renderMode == WallpaperRenderMode.LOCK_SCREEN_MOTION;
    }

    private long nextFrameDelay() {
        boolean recentlyTouched = SystemClock.uptimeMillis() - lastTouchUptime < TOUCH_BOOST_MS;
        if (renderMode == WallpaperRenderMode.LOCK_SCREEN_MOTION) {
            return recentlyTouched && !batterySaver ? ACTIVE_LOCK_FRAME_DELAY_MS : LOCK_FRAME_DELAY_MS;
        }
        return recentlyTouched && !batterySaver ? Math.max(1, Math.round(1000f / targetFps)) : IDLE_FRAME_DELAY_MS;
    }

    private void refreshScreenState() {
        boolean locked = keyguard != null && keyguard.isKeyguardLocked();
        boolean interactive = power == null || power.isInteractive();
        boolean saving = power != null && power.isPowerSaveMode();
        if (locked == lockScreenShowing && interactive == displayInteractive && saving == batterySaver) return;
        batterySaver = saving;
        lockScreenShowing = locked;
        displayInteractive = interactive;
        homeWindowEpoch++;
        if (locked || !interactive) {
            clearShortcutSession();
            removeOverlay();
        }
        updateRenderMode();
    }

    private void updateRenderMode() {
        wallpaperHandler.removeCallbacks(motionFrame);
        if (!lockScreenShowing || !displayInteractive || !lockMotionEnabled) {
            lockProbeStarted = false;
            lockDragEngine = null;
        }
        renderMode = WallpaperRenderMode.select(visibleHomeEngine != null, visiblePreviewEngine != null,
                displayInteractive, lockScreenShowing, lockMotionEnabled,
                shouldShowSphere());
        if (app == null || app.getGraphics() == null) return;
        app.getGraphics().setContinuousRendering(renderMode == WallpaperRenderMode.CONTINUOUS);
        if (renderMode == WallpaperRenderMode.LOCK_SCREEN_MOTION && !lockProbeStarted) {
            lockProbeStarted = true;
            prefs.edit().putInt(PREF_LOCK_SCREEN_DRAG_STATUS, 0).apply();
        }
        if (renderMode != WallpaperRenderMode.STOPPED) app.getGraphics().requestRendering();
        if (isPacedMotion()) wallpaperHandler.postDelayed(motionFrame, nextFrameDelay());
    }

    @Override
    public void onCreate() {
        super.onCreate();
        bypassHiddenApiRestrictions();
        prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this);
        readMotionPreferences();
        prefs.registerOnSharedPreferenceChangeListener(motionPreferences);
        keyguard = getSystemService(KeyguardManager.class);
        power = getSystemService(PowerManager.class);
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
        androidx.core.content.ContextCompat.registerReceiver(this, screenEvents, filter,
                androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED);
        runningService = this;
        PopUpSphereWidget.refresh(this);
        refreshScreenState();
        getApplication().registerActivityLifecycleCallbacks(activityCallbacks);
    }

    @Override
    public void onDestroy() {
        if (runningService == this) runningService = null;
        clearShortcutSession();
        getApplication().unregisterActivityLifecycleCallbacks(activityCallbacks);
        unregisterReceiver(screenEvents);
        wallpaperHandler.removeCallbacks(screenStateCheck);
        prefs.unregisterOnSharedPreferenceChangeListener(motionPreferences);
        wallpaperHandler.removeCallbacks(motionFrame);
        renderMode = WallpaperRenderMode.STOPPED;
        visiblePreviewEngine = null;
        visibleHomeEngine = null;
        homeWindowEpoch++;
        isActivityActive = false;
        removeOverlay();
        super.onDestroy();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            AppFetcher.clearIconCache();
        }
    }

    @Override
    public Engine onCreateEngine() {
        return new GolGolWallpaperEngine();
    }

    public class GolGolWallpaperEngine extends AndroidWallpaperEngine {
        private final int touchSlop = ViewConfiguration.get(GolGolWallpaperService.this).getScaledTouchSlop();
        private final WallpaperTapPolicy taps = new WallpaperTapPolicy(touchSlop);
        private float lastZoom;
        private long shortcutSwipeSession;
        private float shortcutDownX, shortcutDownY;
        private boolean trackingShortcutSwipe;
        private long dragEpoch = -1;
        private float dragStartX, dragStartY, lastDragX, lastDragY, dragX, dragY;
        private boolean trackingLockDrag;
        private boolean lockDragged;

        @Override
        public void onZoomChanged(float zoom) {
            super.onZoomChanged(zoom);
            float previous = lastZoom;
            lastZoom = zoom;
            if (visibleHomeEngine == this) {
                if (WallpaperTapPolicy.isWorkspaceZoom(previous) && !WallpaperTapPolicy.isWorkspaceZoom(zoom)) {
                    homeWindowEpoch++;
                }
                if (app != null && app.getApplicationListener() instanceof SphereEngine) {
                    ((SphereEngine) app.getApplicationListener()).onWallpaperZoom(zoom);
                }
            }
        }

        @Override
        public void onVisibilityChanged(boolean visible) {
            super.onVisibilityChanged(visible);
            visible = engineIsVisible;
            if (isPreview() && visible) visiblePreviewEngine = this;
            else if (visiblePreviewEngine == this) visiblePreviewEngine = null;
            if (!isPreview() && visible && visibleHomeEngine != this) {
                visibleHomeEngine = this;
                homeWindowEpoch++;
                taps.cancel(SystemClock.uptimeMillis());
            } else if (!visible && visibleHomeEngine == this) {
                visibleHomeEngine = null;
                homeWindowEpoch++;
                removeOverlay();
            }
            if (visible && app != null && app.getApplicationListener() instanceof SphereEngine) {
                SphereEngine sphere = (SphereEngine) app.getApplicationListener();
                sphere.setPreviewModeAuthoritative(isPreview());
                if (!isPreview()) sphere.onWallpaperZoom(lastZoom);
            }
            refreshScreenState();
            updateRenderMode();
        }

        @Override
        public void onDestroy() {
            if (lockDragEngine == this) lockDragEngine = null;
            if (visiblePreviewEngine == this) visiblePreviewEngine = null;
            if (visibleHomeEngine == this) {
                visibleHomeEngine = null;
                homeWindowEpoch++;
                removeOverlay();
            }
            updateRenderMode();
            super.onDestroy();
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            refreshScreenState();
            updateRenderMode();
        }

        @Override
        public void onTouchEvent(MotionEvent event) {
            if (!isPreview() && event.getActionMasked() == MotionEvent.ACTION_DOWN) refreshScreenState();
            if (!isPreview() && lockScreenShowing) {
                handleLockDrag(event);
                return;
            }
            if (visibleHomeEngine == this) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE
                        || action == MotionEvent.ACTION_UP) lastTouchUptime = SystemClock.uptimeMillis();
                trackShortcutSwipe(event, action);
                switch (action) {
                    case MotionEvent.ACTION_DOWN:
                        taps.down(event.getX(), event.getY());
                        break;
                    case MotionEvent.ACTION_MOVE:
                        taps.move(event.getX(), event.getY());
                        break;
                    case MotionEvent.ACTION_POINTER_DOWN:
                        taps.markDrag();
                        break;
                    case MotionEvent.ACTION_UP:
                        taps.move(event.getX(), event.getY());
                        taps.up(event.getEventTime());
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        taps.cancel(event.getEventTime());
                        break;
                }
            }
            super.onTouchEvent(event);
        }

        private void trackShortcutSwipe(MotionEvent event, int action) {
            if (!isShortcutActive() || !WallpaperTapPolicy.isWorkspaceZoom(lastZoom)) {
                trackingShortcutSwipe = false;
                return;
            }
            if (action == MotionEvent.ACTION_DOWN) {
                trackingShortcutSwipe = true;
                shortcutSwipeSession = shortcutSession;
                shortcutDownX = event.getX();
                shortcutDownY = event.getY();
            } else if (action == MotionEvent.ACTION_UP && trackingShortcutSwipe) {
                trackingShortcutSwipe = false;
                if (shortcutSwipeSession != shortcutSession || app == null
                        || !(app.getApplicationListener() instanceof SphereEngine)) return;
                SphereEngine sphere = (SphereEngine) app.getApplicationListener();
                float dx = event.getX() - shortcutDownX;
                float dy = event.getY() - shortcutDownY;
                float duration = Math.max(1L, event.getEventTime() - event.getDownTime()) / 1000f;
                long session = shortcutSwipeSession;
                app.postRunnable(() -> sphere.onShortcutPageSwipe(session, dx, dy, duration));
            } else if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
                trackingShortcutSwipe = false;
            }
        }

        private void handleLockDrag(MotionEvent event) {
            if (!engineIsVisible || renderMode != WallpaperRenderMode.LOCK_SCREEN_MOTION) return;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lockDragEngine = this;
                    dragEpoch = homeWindowEpoch;
                    trackingLockDrag = true;
                    lockDragged = false;
                    dragStartX = lastDragX = event.getX();
                    dragStartY = lastDragY = event.getY();
                    dragX = dragY = 0f;
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (!trackingLockDrag || dragEpoch != homeWindowEpoch) break;
                    float x = event.getX();
                    float y = event.getY();
                    if (!lockDragged) {
                        float dx = x - dragStartX;
                        float dy = y - dragStartY;
                        if (dx * dx + dy * dy <= touchSlop * touchSlop) break;
                        lockDragged = true;
                        if (prefs.getInt(PREF_LOCK_SCREEN_DRAG_STATUS, -1) != 1) {
                            prefs.edit().putInt(PREF_LOCK_SCREEN_DRAG_STATUS, 1).apply();
                        }
                    }
                    dragX += x - lastDragX;
                    dragY += y - lastDragY;
                    lastDragX = x;
                    lastDragY = y;
                    lastTouchUptime = SystemClock.uptimeMillis();
                    break;
                case MotionEvent.ACTION_UP:
                    trackingLockDrag = false;
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                    trackingLockDrag = false;
                    dragX = dragY = 0f;
                    break;
            }
        }

        private void deliverLockDrag() {
            if (dragX == 0f && dragY == 0f) return;
            if (dragEpoch == homeWindowEpoch && app.getApplicationListener() instanceof SphereEngine) {
                SphereEngine sphere = (SphereEngine) app.getApplicationListener();
                float x = dragStartX, y = dragStartY, dx = dragX, dy = dragY;
                long epoch = dragEpoch;
                app.postRunnable(() -> sphere.rotateOnLockScreen(x, y, dx, dy, epoch));
            }
            dragX = dragY = 0f;
        }

        @Override
        public Bundle onCommand(String action, int x, int y, int z, Bundle extras, boolean resultRequested) {
            if (visibleHomeEngine == this && !lockScreenShowing && displayInteractive
                    && taps.acceptsCommand(action, SystemClock.uptimeMillis())
                    && app != null && app.getApplicationListener() instanceof SphereEngine) {
                ((SphereEngine) app.getApplicationListener()).onWallpaperTapCommand(x, y, homeWindowEpoch);
            }
            return super.onCommand(action, x, y, z, extras, resultRequested);
        }

        @Override
        public void onOffsetsChanged(float xOffset, float yOffset, float xOffsetStep, float yOffsetStep, int xPixelOffset, int yPixelOffset) {
            super.onOffsetsChanged(xOffset, yOffset, xOffsetStep, yOffsetStep, xPixelOffset, yPixelOffset);
            if (app != null && app.getApplicationListener() instanceof SphereEngine) {
                ((SphereEngine) app.getApplicationListener()).onOffsetsChanged(xOffset, yOffset, xOffsetStep, yOffsetStep);
            }
        }
    }



    @Override
    public void onCreateApplication() {
        super.onCreateApplication();
        AndroidApplicationConfiguration config = new AndroidApplicationConfiguration();
        config.useGL30 = false;
        config.useCompass = false;
        config.useWakelock = false;
        config.disableAudio = true;
        config.useAccelerometer = false;
        config.getTouchEventsForLiveWallpaper = true;
        
        initialize(new SphereEngine(this), config);
    }
    private void bypassHiddenApiRestrictions() {
        try {
            org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("L");
            android.util.Log.d("GolGolWallpaperService", "Successfully bypassed hidden API restrictions using LSPosed HiddenApiBypass");
        } catch (Throwable e) {
            android.util.Log.e("GolGolWallpaperService", "Failed to bypass hidden API restrictions using HiddenApiBypass", e);
        }
    }

    public void updateOverlay(boolean interactive, int ignoredX, int ignoredY, int ignoredSize) {
        boolean blockEnabled = prefs.getBoolean("pref_block_launcher_gestures", false);
        boolean canDraw = Settings.canDrawOverlays(this);

        if (isActivityActive || !blockEnabled || !canDraw || !interactive) {
            removeOverlay();
            return;
        }

        new Handler(Looper.getMainLooper()).post(() -> {
            if (app == null || !(app.getApplicationListener() instanceof SphereEngine)
                    || !((SphereEngine) app.getApplicationListener()).isOverlayInteractive()) {
                removeOverlay();
                return;
            }
            WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            
            // Read latest preferences to compute physical screen size and position
            int radiusPref = prefs.getInt("pref_sphere_radius", 50);
            int iconPref = prefs.getInt("pref_icon_size", 50);
            float scale = prefs.getFloat("pref_sphere_scale", 1.0f);
            String posType = prefs.getString("pref_sphere_position", "center");
            int currentPercent = prefs.getInt("pref_gesture_capture_scale_percent", 100);

            android.util.DisplayMetrics metrics = getResources().getDisplayMetrics();
            int screenWidth = metrics.widthPixels;
            int screenHeight = metrics.heightPixels;

            // Compute actual visual sizes in physical pixels
            float worldRadius = 3.0f + 5.0f * (radiusPref / 100f);
            float worldIconSize = 0.6f + 1.4f * (iconPref / 100f);
            float effRadius = worldRadius + worldIconSize * 0.75f;
            float baseDiameter = (effRadius * 2f * (screenWidth / 16f)) * scale;
            int size = (int) (baseDiameter * (currentPercent / 100f));

            if (size <= 0) {
                removeOverlay();
                return;
            }

            // Position calculations in physical pixels
            int centerX, centerY;
            if ("custom".equals(posType)) {
                float customX = prefs.getFloat("pref_sphere_x", 0f);
                float customY = prefs.getFloat("pref_sphere_y", (screenHeight - screenWidth) / 2f);
                centerX = (int) (customX + (screenWidth * scale) / 2f);
                centerY = (int) (customY + (screenWidth * scale) / 2f);
            } else if ("top".equals(posType)) {
                centerX = screenWidth / 2;
                centerY = (int) (screenHeight * 0.25f);
            } else if ("bottom".equals(posType)) {
                centerX = screenWidth / 2;
                centerY = (int) (screenHeight * 0.75f);
            } else { // "center"
                centerX = screenWidth / 2;
                centerY = screenHeight / 2;
            }

            if (overlayView == null) {
                overlayView = new TouchOverlayView(this);
            }

            if (overlayParams == null) {
                overlayParams = new WindowManager.LayoutParams(
                    size, size,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                );
                overlayParams.gravity = Gravity.TOP | Gravity.LEFT;
            }

            overlayParams.width = size;
            overlayParams.height = size;
            overlayParams.x = centerX - size / 2;
            overlayParams.y = centerY - size / 2;

            try {
                if (!isOverlayAdded) {
                    android.util.Log.d("GolGolWallpaperService", "Adding overlay view of size " + size + " at (" + overlayParams.x + "," + overlayParams.y + ")");
                    wm.addView(overlayView, overlayParams);
                    isOverlayAdded = true;
                } else {
                    android.util.Log.d("GolGolWallpaperService", "Updating overlay view to size " + size + " at (" + overlayParams.x + "," + overlayParams.y + ")");
                    wm.updateViewLayout(overlayView, overlayParams);
                }
                overlayView.postInvalidate();
            } catch (Exception e) {
                android.util.Log.e("GolGolWallpaperService", "Error in wm.addView / updateViewLayout", e);
            }
        });
    }

    private void removeOverlay() {
        if (!isOverlayAdded || overlayView == null) return;
        android.util.Log.d("GolGolWallpaperService", "removeOverlay requested");
        new Handler(Looper.getMainLooper()).post(() -> {
            WindowManager wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            try {
                if (isOverlayAdded && overlayView != null) {
                    android.util.Log.d("GolGolWallpaperService", "Removing overlay view from WindowManager");
                    wm.removeView(overlayView);
                    isOverlayAdded = false;
                }
            } catch (Exception e) {
                android.util.Log.e("GolGolWallpaperService", "Error in wm.removeView", e);
            }
        });
    }

    private class TouchOverlayView extends View {
        private final android.graphics.Paint debugPaint = new android.graphics.Paint();
        {
            debugPaint.setColor(0xFFFF0000); // Red color
            debugPaint.setStyle(android.graphics.Paint.Style.STROKE);
            debugPaint.setStrokeWidth(6f);
            debugPaint.setPathEffect(new android.graphics.DashPathEffect(new float[]{15f, 15f}, 0f));
        }

        public TouchOverlayView(Context context) {
            super(context);
            // Ensure onDraw is called for debug bounds rendering
            setWillNotDraw(false);

            // Circular Touch Interception Region using reflection to bypass hidden API compile restrictions
            try {
                Class<?> listenerClass = Class.forName("android.view.ViewTreeObserver$OnComputeInternalInsetsListener");
                Class<?> insetsClass = Class.forName("android.view.ViewTreeObserver$InternalInsetsInfo");
                java.lang.reflect.Method addListenerMethod = getViewTreeObserver().getClass().getMethod(
                        "addOnComputeInternalInsetsListener", listenerClass);
                
                Object listener = java.lang.reflect.Proxy.newProxyInstance(
                        getClass().getClassLoader(),
                        new Class<?>[]{listenerClass},
                        (proxy, method, args1) -> {
                            if ("onComputeInternalInsets".equals(method.getName())) {
                                Object insets = args1[0];
                                
                                // insets.touchableRegion.setEmpty()
                                java.lang.reflect.Field regionField = insetsClass.getField("touchableRegion");
                                android.graphics.Region touchableRegion = (android.graphics.Region) regionField.get(insets);
                                touchableRegion.setEmpty();
                                
                                // insets.setTouchableInsets(InternalInsetsInfo.TOUCHABLE_INSETS_REGION)
                                // TOUCHABLE_INSETS_REGION is constant 3
                                java.lang.reflect.Method setInsetsMethod = insetsClass.getMethod("setTouchableInsets", int.class);
                                setInsetsMethod.invoke(insets, 3);
                                
                                // Create circular path and region
                                android.graphics.Path path = new android.graphics.Path();
                                float r = getWidth() / 2f;
                                path.addCircle(r, r, r, android.graphics.Path.Direction.CW);
                                android.graphics.Region region = new android.graphics.Region(0, 0, getWidth(), getHeight());
                                region.setPath(path, region);
                                touchableRegion.set(region);
                            }
                            return null;
                        }
                );
                
                addListenerMethod.invoke(getViewTreeObserver(), listener);
            } catch (Exception e) {
                android.util.Log.e("GolGolWallpaperService", "Error setting circular touch bounds via reflection", e);
            }
        }

        private float touchStartX = 0f;
        private float touchStartY = 0f;
        private boolean isDragging = false;
        private static final float DRAG_THRESHOLD_PX = 16f;

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (app != null && app.getApplicationListener() instanceof SphereEngine) {
                SphereEngine engine = (SphereEngine) app.getApplicationListener();
                if (!engine.isOverlayInteractive()) {
                    isDragging = false;
                    return false;
                }
            }

            int action = event.getActionMasked();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    touchStartX = event.getX();
                    touchStartY = event.getY();
                    isDragging = false;
                    forwardToGdx(event);
                    return true;

                case MotionEvent.ACTION_MOVE:
                    float dx = event.getX() - touchStartX;
                    float dy = event.getY() - touchStartY;
                    if (dx * dx + dy * dy > DRAG_THRESHOLD_PX * DRAG_THRESHOLD_PX) {
                        isDragging = true;
                    }
                    if (isDragging) {
                        forwardToGdx(event);
                        return true;
                    }
                    return true;

                case MotionEvent.ACTION_UP:
                    if (isDragging) {
                        forwardToGdx(event);
                        isDragging = false;
                        return true;
                    } else {
                        MotionEvent cancelEvent = MotionEvent.obtain(event);
                        cancelEvent.setAction(MotionEvent.ACTION_CANCEL);
                        forwardToGdx(cancelEvent);
                        cancelEvent.recycle();
                        isDragging = false;
                        return false;
                    }

                case MotionEvent.ACTION_CANCEL:
                    isDragging = false;
                    forwardToGdx(event);
                    return false;
            }
            return false;
        }

        private void forwardToGdx(MotionEvent event) {
            if (app != null) {
                com.badlogic.gdx.Graphics g = app.getGraphics();
                if (g instanceof com.badlogic.gdx.backends.android.AndroidGraphics) {
                    View v = ((com.badlogic.gdx.backends.android.AndroidGraphics) g).getView();
                    if (v != null) {
                        MotionEvent clone = MotionEvent.obtain(event);
                        if (overlayParams != null) {
                            clone.offsetLocation(overlayParams.x, overlayParams.y);
                        }
                        v.dispatchTouchEvent(clone);
                        clone.recycle();
                    }
                }
            }
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            super.onDraw(canvas);
            if (prefs != null && prefs.getBoolean("pref_debug_gesture_bounds", false)) {
                canvas.drawCircle(getWidth() / 2f, getHeight() / 2f, getWidth() / 2f - 3f, debugPaint);
            }
        }
    }
}
