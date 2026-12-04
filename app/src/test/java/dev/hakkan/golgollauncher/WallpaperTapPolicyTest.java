package dev.hakkan.golgollauncher;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class WallpaperTapPolicyTest {
    private static final String TAP = "android.wallpaper.tap";

    @Test
    public void onlyWorkspaceTapCommandCanStartLaunch() {
        WallpaperTapPolicy policy = new WallpaperTapPolicy(8);
        assertFalse(policy.acceptsCommand(null, 1000));
        assertFalse(policy.acceptsCommand("android.wallpaper.secondaryTap", 1000));
        assertFalse(policy.acceptsCommand("android.wallpaper.drop", 1000));
        assertTrue(policy.acceptsCommand(TAP, 1000));
    }

    @Test
    public void dragSuppressesCommandBeforeAndAfterRelease() {
        WallpaperTapPolicy policy = new WallpaperTapPolicy(8);
        policy.down(10, 10);
        policy.move(22, 10);
        assertFalse(policy.acceptsCommand(TAP, 1000));
        policy.up(1000);
        assertFalse(policy.acceptsCommand(TAP, 1100));
        policy.down(10, 10);
        policy.move(13, 11);
        policy.up(1200);
        assertTrue(policy.acceptsCommand(TAP, 1200));
    }

    @Test
    public void multiTouchAndCancelledGesturesDoNotLaunch() {
        WallpaperTapPolicy policy = new WallpaperTapPolicy(8);
        policy.down(10, 10);
        policy.markDrag();
        assertFalse(policy.acceptsCommand(TAP, 1000));
        policy.cancel(1100);
        assertFalse(policy.acceptsCommand(TAP, 1101));
        assertTrue(policy.acceptsCommand(TAP, 1500));
    }

    @Test
    public void zoomedOrUnknownWallpaperIsNotWorkspace() {
        assertTrue(WallpaperTapPolicy.isWorkspaceZoom(0));
        assertFalse(WallpaperTapPolicy.isWorkspaceZoom(.05f));
        assertFalse(WallpaperTapPolicy.isWorkspaceZoom(Float.NaN));
        assertFalse(WallpaperTapPolicy.isWorkspaceZoom(-1f));
    }
    @Test
    public void horizontalPageSwipesMoveInBothDirections() {
        org.junit.Assert.assertEquals(1, WallpaperTapPolicy.homePageSwipeDirection(-320, 10, .8f, 1000));
        org.junit.Assert.assertEquals(-1, WallpaperTapPolicy.homePageSwipeDirection(150, 10, .08f, 1000));
    }

    @Test
    public void verticalAndShortSwipesDoNotChangeHomePage() {
        org.junit.Assert.assertEquals(0, WallpaperTapPolicy.homePageSwipeDirection(30, -450, .1f, 1000));
        org.junit.Assert.assertEquals(0, WallpaperTapPolicy.homePageSwipeDirection(30, 450, .1f, 1000));
        org.junit.Assert.assertEquals(0, WallpaperTapPolicy.homePageSwipeDirection(20, 0, .01f, 1000));
        org.junit.Assert.assertEquals(0, WallpaperTapPolicy.homePageSwipeDirection(-120, 0, 1f, 1000));
    }
}
