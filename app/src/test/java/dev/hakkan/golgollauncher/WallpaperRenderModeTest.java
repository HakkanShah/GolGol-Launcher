package dev.hakkan.golgollauncher;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class WallpaperRenderModeTest {
    @Test
    public void stopsFramesWhenTheDisplayIsOffOrWallpaperIsHidden() {
        assertEquals(WallpaperRenderMode.STOPPED,
                WallpaperRenderMode.select(true, false, false, true, true, true));
        assertEquals(WallpaperRenderMode.STOPPED,
                WallpaperRenderMode.select(false, false, true, true, true, true));
    }

    @Test
    public void pacesHomeScreenAndKeepsPreviewContinuous() {
        assertEquals(WallpaperRenderMode.HOME_MOTION,
                WallpaperRenderMode.select(true, false, true, false, true, true));
        assertEquals(WallpaperRenderMode.CONTINUOUS,
                WallpaperRenderMode.select(true, true, true, true, false, true));
    }

    @Test
    public void disabledSphereDoesNotScheduleFrames() {
        assertEquals(WallpaperRenderMode.STATIC,
                WallpaperRenderMode.select(true, false, true, false, true, false));
        assertEquals(WallpaperRenderMode.STATIC,
                WallpaperRenderMode.select(true, false, true, true, true, false));
    }

    @Test
    public void onlySchedulesLockScreenMotionAfterOptIn() {
        assertEquals(WallpaperRenderMode.STATIC,
                WallpaperRenderMode.select(true, false, true, true, false, true));
        assertEquals(WallpaperRenderMode.LOCK_SCREEN_MOTION,
                WallpaperRenderMode.select(true, false, true, true, true, true));
    }
}
