package dev.hakkan.golgollauncher;

import java.util.Locale;

final class WallpaperTapPolicy {
    private static final long DRAG_QUIET_MS = 280;
    private final float touchSlopSquared;
    private boolean down;
    private boolean dragged;
    private float startX;
    private float startY;
    private long ignoreCommandsUntil;

    WallpaperTapPolicy(float touchSlop) {
        touchSlopSquared = touchSlop * touchSlop;
    }

    static boolean isWorkspaceZoom(float zoom) {
        return zoom >= 0f && zoom < .05f;
    }

    static int homePageSwipeDirection(float dx, float dy, float durationSeconds, float width) {
        float horizontal = Math.abs(dx);
        if (width <= 0f || durationSeconds <= 0f || horizontal <= 1.5f * Math.abs(dy)) return 0;
        boolean longSwipe = horizontal >= width * .30f;
        boolean flick = horizontal >= width * .04f && horizontal / durationSeconds >= 1200f;
        if (!longSwipe && !flick) return 0;
        return dx < 0f ? 1 : -1;
    }

    void down(float x, float y) {
        down = true;
        dragged = false;
        startX = x;
        startY = y;
        ignoreCommandsUntil = 0;
    }

    void move(float x, float y) {
        float dx = x - startX;
        float dy = y - startY;
        if (down && dx * dx + dy * dy > touchSlopSquared) markDrag();
    }

    void markDrag() {
        if (down) dragged = true;
    }

    void up(long time) {
        if (dragged) ignoreCommandsUntil = time + DRAG_QUIET_MS;
        dragged = false;
        down = false;
    }

    void cancel(long time) {
        down = false;
        dragged = false;
        ignoreCommandsUntil = time + DRAG_QUIET_MS;
    }

    boolean acceptsCommand(String action, long time) {
        return "android.wallpaper.tap".equals(action) && !dragged && time >= ignoreCommandsUntil;
    }

    static boolean isWorkspace(String identifier) {
        String id = identifier.toLowerCase(Locale.ROOT);
        return id.equals("workspace") || id.endsWith("_workspace")
                || id.equals("home_screen") || id.equals("homescreen")
                || id.equals("desktop");
    }

    static boolean isCover(String identifier) {
        String id = identifier.toLowerCase(Locale.ROOT);
        return id.contains("recents") || id.contains("recent_apps") || id.contains("recentapps") || id.contains("overview")
                || id.contains("taskswitcher") || id.contains("allapps") || id.contains("all_apps")
                || id.contains("appspicker") || id.contains("apps_picker") || id.contains("app_drawer")
                || id.contains("apps_grid") || id.contains("apps_content")
                || id.contains("apps_view") || id.contains("apps_search") || id.contains("finder")
                || id.contains("search_results") || id.contains("search_result")
                || id.contains("apps_page_indicator") || id.contains("apps_recycler");
    }
}
