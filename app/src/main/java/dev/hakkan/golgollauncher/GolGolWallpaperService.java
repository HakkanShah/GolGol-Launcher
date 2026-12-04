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
    public static final String PREF_LOCK_SCREEN_SPHERE = "pref_lock_screen_sphere";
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
    public static final String PREF_CONFIRMED_HOME_WALLPAPER_ID = "confirmed_golgol_home_wallpaper_id";
    private volatile boolean sphereEnabled;
    private volatile boolean lockSphereEnabled;
    private volatile long homeRevealGeneration = 1;
    private boolean batterySaver;
    private int targetFps = 120;
    private long lastTouchUptime = -TOUCH_BOOST_MS;
    private WallpaperRenderMode renderMode = WallpaperRenderMode.STOPPED;
    private final SharedPreferences.OnSharedPreferenceChangeListener motionPreferences = (settings, key) -> {
        if (PREF_LOCK_SCREEN_MOTION.equals(key) || PREF_LOCK_SCREEN_SPHERE.equals(key) || "pref_permanent_sphere_enabled".equals(key)
                || "pref_target_fps".equals(key)) {
            readMotionPreferences();
            updateRenderMode();
        }
    };
    private final Runnable screenStateCheck = this::refreshScreenState;
    private final Runnable visibleKeyguardCheck = new Runnable() {
        @Override public void run() {
            refreshScreenState();
            if (shouldWatchKeyguard() && !wallpaperHandler.hasCallbacks(this)) {
                wallpaperHandler.postDelayed(this, 48);
            }
        }
    };
    private final BroadcastReceiver screenEvents = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) homeRevealGeneration++;
            refreshScreenState();
            updateRenderMode();
            wallpaperHandler.removeCallbacks(screenStateCheck);
            if (Intent.ACTION_SCREEN_ON.equals(intent.getAction())
                    || Intent.ACTION_USER_PRESENT.equals(intent.getAction())) {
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

    float getHomeVisualZoom() {
        GolGolWallpaperEngine engine = visibleHomeEngine;
        return engine == null ? 1f : engine.visualZoom;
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

    long getHomeRevealGeneration() {
        return homeRevealGeneration;
    }

    boolean shouldShowSphere() {
        return sphereEnabled && !isActivityActive && displayInteractive
                && (!lockScreenShowing || lockSphereEnabled);
    }

    private void readMotionPreferences() {
        lockMotionEnabled = prefs.getBoolean(PREF_LOCK_SCREEN_MOTION, false);
        lockSphereEnabled = prefs.getBoolean(PREF_LOCK_SCREEN_SPHERE, lockMotionEnabled);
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
        if (locked && !lockScreenShowing) homeRevealGeneration++;
        if (!locked && interactive && (lockScreenShowing || !displayInteractive)) {
            lastTouchUptime = SystemClock.uptimeMillis();
            if (visibleHomeEngine != null) visibleHomeEngine.visualZoom = 0f;
        }
        lockScreenShowing = locked;
        displayInteractive = interactive;
        homeWindowEpoch++;
        if (locked || !interactive) {
            removeOverlay();
        }
        updateRenderMode();
    }

    private boolean shouldWatchKeyguard() {
        return displayInteractive && lockScreenShowing && visibleHomeEngine != null && sphereEnabled;
    }

    private void updateRenderMode() {
        if (shouldWatchKeyguard()) {
            if (!wallpaperHandler.hasCallbacks(visibleKeyguardCheck)) {
                wallpaperHandler.postDelayed(visibleKeyguardCheck, 48);
            }
        } else {
            wallpaperHandler.removeCallbacks(visibleKeyguardCheck);
        }
        wallpaperHandler.removeCallbacks(motionFrame);
        if (!lockScreenShowing || !displayInteractive || !lockMotionEnabled) {
            lockProbeStarted = false;
            lockDragEngine = null;
        }
        WallpaperRenderMode previousMode = renderMode;
        renderMode = WallpaperRenderMode.select(visibleHomeEngine != null, visiblePreviewEngine != null,
                displayInteractive, lockScreenShowing, lockMotionEnabled,
                shouldShowSphere());
        if (renderMode != previousMode) SupportReport.record(this, "Wallpaper renderer: " + renderMode, null);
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
        if (prefs.getBoolean("pref_popup_only", false)) {
            prefs.edit().remove("pref_popup_only")
                    .putBoolean("pref_permanent_sphere_enabled", true).apply();
        }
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
        refreshScreenState();
        getApplication().registerActivityLifecycleCallbacks(activityCallbacks);
    }

    @Override
    public void onDestroy() {
        getApplication().unregisterActivityLifecycleCallbacks(activityCallbacks);
        unregisterReceiver(screenEvents);
        wallpaperHandler.removeCallbacks(visibleKeyguardCheck);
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

    private void syncRenderEngine() {
        if (app == null || !(app.getApplicationListener() instanceof SphereEngine)) return;
        if (visiblePreviewEngine == null && visibleHomeEngine == null) return;
        SphereEngine sphere = (SphereEngine) app.getApplicationListener();
        sphere.setPreviewModeAuthoritative(visiblePreviewEngine != null);
        if (visiblePreviewEngine == null) sphere.onWallpaperZoom(visibleHomeEngine.lastZoom);
    }

    public class GolGolWallpaperEngine extends AndroidWallpaperEngine {
        private final int touchSlop = ViewConfiguration.get(GolGolWallpaperService.this).getScaledTouchSlop();
        private final WallpaperTapPolicy taps = new WallpaperTapPolicy(touchSlop);
        private float lastZoom;
        private volatile float visualZoom;
        private float pageOffset;
        private long offsetRevision;
        private long swipeOffsetRevision;
        private long swipeWindowEpoch;
        private float swipeStartX;
        private float swipeStartY;
        private boolean pageSwipeInProgress;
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
                // Send the real zoom to input handling, and start a fresh visual
                // zoom state if this callback marks the lock-to-home transition.
                visualZoom = zoom;
                if (lockScreenShowing) refreshScreenState();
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
            boolean previewWasVisible = visiblePreviewEngine == this;
            if (isPreview() && visible) visiblePreviewEngine = this;
            else if (visiblePreviewEngine == this) visiblePreviewEngine = null;
            if (!isPreview() && visible && visibleHomeEngine != this) {
                recordHomeWallpaper();
                visualZoom = 0f;
                visibleHomeEngine = this;
                homeWindowEpoch++;
                taps.cancel(SystemClock.uptimeMillis());
            } else if (!visible && visibleHomeEngine == this) {
                visibleHomeEngine = null;
                homeWindowEpoch++;
                removeOverlay();
            }
            if (visible || previewWasVisible) syncRenderEngine();
            refreshScreenState();
            updateRenderMode();
        }

        @Override
        public void onDestroy() {
            if (lockDragEngine == this) lockDragEngine = null;
            boolean previewWasVisible = visiblePreviewEngine == this;
            if (previewWasVisible) visiblePreviewEngine = null;
            if (visibleHomeEngine == this) {
                visibleHomeEngine = null;
                homeWindowEpoch++;
                removeOverlay();
            }
            if (previewWasVisible) syncRenderEngine();
            updateRenderMode();
            super.onDestroy();
        }

        private void recordHomeWallpaper() {
            if (isPreview() || (android.os.Build.VERSION.SDK_INT >= 34
                    && (getWallpaperFlags() & android.app.WallpaperManager.FLAG_SYSTEM) == 0)) return;
            android.app.WallpaperManager manager =
                    android.app.WallpaperManager.getInstance(GolGolWallpaperService.this);
            int id = manager.getWallpaperId(android.app.WallpaperManager.FLAG_SYSTEM);
            if (id > 0 && prefs.getInt(PREF_CONFIRMED_HOME_WALLPAPER_ID, 0) != id) {
                prefs.edit().putInt(PREF_CONFIRMED_HOME_WALLPAPER_ID, id).apply();
            }
        }

        @Override
        public void onWallpaperFlagsChanged(int flags) {
            super.onWallpaperFlagsChanged(flags);
            recordHomeWallpaper();
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int width, int height) {
            super.onSurfaceChanged(holder, format, width, height);
            recordHomeWallpaper();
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
                switch (action) {
                    case MotionEvent.ACTION_DOWN:
                        taps.down(event.getX(), event.getY());
                        pageSwipeInProgress = true;
                        swipeStartX = event.getX();
                        swipeStartY = event.getY();
                        swipeOffsetRevision = offsetRevision;
                        swipeWindowEpoch = homeWindowEpoch;
                        break;
                    case MotionEvent.ACTION_MOVE:
                        taps.move(event.getX(), event.getY());
                        break;
                    case MotionEvent.ACTION_POINTER_DOWN:
                        pageSwipeInProgress = false;
                        taps.markDrag();
                        break;
                    case MotionEvent.ACTION_UP:
                        taps.move(event.getX(), event.getY());
                        taps.up(event.getEventTime());
                        finishPageSwipe(event);
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        pageSwipeInProgress = false;
                        taps.cancel(event.getEventTime());
                        break;
                }
            }
            super.onTouchEvent(event);
        }

        private void finishPageSwipe(MotionEvent event) {
            if (!pageSwipeInProgress) return;
            pageSwipeInProgress = false;
            if (offsetRevision != swipeOffsetRevision || swipeWindowEpoch != homeWindowEpoch
                    || app == null || !(app.getApplicationListener() instanceof SphereEngine)) return;
            SphereEngine sphere = (SphereEngine) app.getApplicationListener();
            float dx = event.getX() - swipeStartX;
            float dy = event.getY() - swipeStartY;
            float duration = Math.max(1L, event.getEventTime() - event.getDownTime()) / 1000f;
            long epoch = swipeWindowEpoch;
            app.postRunnable(() -> sphere.onHomePageSwipe(dx, dy, duration, epoch));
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
            if (Math.abs(pageOffset - xOffset) > .001f) offsetRevision++;
            pageOffset = xOffset;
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

    public void updateOverlay(boolean interactive, int centerX, int centerY, int size) {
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
            
            if (size <= 0) {
                removeOverlay();
                return;
            }

            if (overlayView == null) {
                overlayView = new TouchOverlayView(this);
            }
            if (!overlayView.circularRegionAvailable) return;

            if (overlayParams == null) {
                overlayParams = new WindowManager.LayoutParams(
                    size, size,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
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
                    overlayView.cancelGesture();
                    wm.removeView(overlayView);
                    isOverlayAdded = false;
                }
            } catch (Exception e) {
                android.util.Log.e("GolGolWallpaperService", "Error in wm.removeView", e);
            }
        });
    }

    private class TouchOverlayView extends View {
        private boolean circularRegionAvailable;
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
                circularRegionAvailable = true;
            } catch (Exception e) {
                android.util.Log.e("GolGolWallpaperService", "Error setting circular touch bounds via reflection", e);
            }
        }

        private final int touchSlop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        private final int[] screenOrigin = new int[2];
        private boolean ownsGesture;
        private boolean dragged;
        private float touchStartX, touchStartY;
        private long gestureEpoch;

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                SphereEngine engine = interactiveEngine();
                if (engine == null) return false;
                ownsGesture = true;
                dragged = false;
                gestureEpoch = homeWindowEpoch;
                touchStartX = event.getX();
                touchStartY = event.getY();
            }
            if (!ownsGesture) return false;
            SphereEngine engine = interactiveEngine();
            if (engine == null || gestureEpoch != homeWindowEpoch) {
                cancelGesture();
                return true;
            }
            float dx = event.getX() - touchStartX;
            float dy = event.getY() - touchStartY;
            dragged |= dx * dx + dy * dy > touchSlop * touchSlop
                    || action == MotionEvent.ACTION_POINTER_DOWN;
            forwardToGdx(event);
            if (action == MotionEvent.ACTION_UP && !dragged) {
                getLocationOnScreen(screenOrigin);
                engine.onWallpaperTapCommand(Math.round(screenOrigin[0] + event.getX()),
                        Math.round(screenOrigin[1] + event.getY()), gestureEpoch);
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) ownsGesture = false;
            return true;
        }

        private SphereEngine interactiveEngine() {
            if (app == null || !(app.getApplicationListener() instanceof SphereEngine)) return null;
            SphereEngine engine = (SphereEngine) app.getApplicationListener();
            return engine.isOverlayInteractive() ? engine : null;
        }

        private void cancelGesture() {
            if (!ownsGesture) return;
            long now = SystemClock.uptimeMillis();
            MotionEvent cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, touchStartX, touchStartY, 0);
            forwardToGdx(cancel);
            cancel.recycle();
            ownsGesture = false;
        }

        private void forwardToGdx(MotionEvent event) {
            if (app == null || !(app.getGraphics() instanceof com.badlogic.gdx.backends.android.AndroidGraphics)) return;
            View surface = ((com.badlogic.gdx.backends.android.AndroidGraphics) app.getGraphics()).getView();
            if (surface == null) return;
            MotionEvent clone = MotionEvent.obtain(event);
            getLocationOnScreen(screenOrigin);
            clone.offsetLocation(screenOrigin[0], screenOrigin[1]);
            surface.dispatchTouchEvent(clone);
            clone.recycle();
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
