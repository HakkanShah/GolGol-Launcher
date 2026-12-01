package dev.hakkan.golgollauncher;

enum WallpaperRenderMode {
    STOPPED, CONTINUOUS, STATIC, HOME_MOTION, LOCK_SCREEN_MOTION;

    static WallpaperRenderMode select(boolean wallpaperVisible, boolean previewVisible,
                                      boolean screenInteractive, boolean locked, boolean lockMotion, boolean sphereEnabled) {
        if (!screenInteractive || (!wallpaperVisible && !previewVisible)) return STOPPED;
        if (previewVisible) return CONTINUOUS;
        if (!sphereEnabled) return STATIC;
        if (!locked) return HOME_MOTION;
        return lockMotion ? LOCK_SCREEN_MOTION : STATIC;
    }
}
