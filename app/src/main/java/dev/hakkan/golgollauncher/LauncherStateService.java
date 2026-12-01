package dev.hakkan.golgollauncher;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LauncherStateService extends AccessibilityService {
    private static final String TAG = "LauncherStateService";

    private static final Pattern PAGE_PATTERN = Pattern.compile(
            "(?i)(?:page\\s+(\\d+)\\s+of\\s+(\\d+)|home\\s*screen\\s+(\\d+)\\s+of\\s+(\\d+))");

    public static final class LauncherState {
        public static volatile boolean serviceConnected = false;
        public static volatile long updatedNanos = 0;
        public static volatile int page = 0;
        public static volatile int pageCount = 0;
        public static volatile boolean homeConfirmed = false;
        public static volatile boolean drawerOpen = false;
        public static volatile boolean systemUiVisible = false;
    }


    private String homePackage;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        ResolveInfo home = getPackageManager().resolveActivity(
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY);
        homePackage = home == null || home.activityInfo == null ? null : home.activityInfo.packageName;
        LauncherState.serviceConnected = true;
        refreshHomeState();
        Log.d(TAG, "Launcher state detection enabled");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        refreshHomeState();
        String eventClass = event.getClassName() == null ? "" : event.getClassName().toString();
        if (WallpaperTapPolicy.isCover(eventClass)) {
            publishHomeState(false, true, LauncherState.systemUiVisible);
        }
    }

    private void refreshHomeState() {
        boolean workspace = false;
        boolean covered = false;
        boolean outsideHome = true;
        AccessibilityNodeInfo root = null;
        try {
            root = getRootInActiveWindow();
            if (root != null && homePackage != null && homePackage.contentEquals(
                    root.getPackageName() == null ? "" : root.getPackageName())) {
                outsideHome = false;
                for (AccessibilityWindowInfo window : getWindows()) {
                    try {
                        if (window.getType() == AccessibilityWindowInfo.TYPE_INPUT_METHOD
                                || (window.getType() == AccessibilityWindowInfo.TYPE_SYSTEM
                                && (window.isActive() || window.isFocused()))) {
                            covered = true;
                        }
                    } finally {
                        window.recycle();
                    }
                }
                int result = scanNodeTree(root);
                workspace = (result & 1) != 0;
                covered |= (result & 2) != 0;
            }
        } catch (RuntimeException ignored) {
            outsideHome = true;
        } finally {
            if (root != null) root.recycle();
            publishHomeState(workspace && !outsideHome && !covered, covered, outsideHome);
        }
    }

    private static void publishHomeState(boolean confirmed, boolean covered, boolean outsideHome) {
        if (!confirmed) LauncherState.homeConfirmed = false;
        LauncherState.systemUiVisible = outsideHome;
        LauncherState.drawerOpen = covered;
        if (confirmed) LauncherState.homeConfirmed = true;
        LauncherState.updatedNanos = System.nanoTime();
    }

    private int scanNodeTree(AccessibilityNodeInfo node) {
        if (!node.isVisibleToUser()) return 0;
        String viewId = node.getViewIdResourceName();
        CharSequence className = node.getClassName();
        String identifier = viewId == null ? "" : viewId.substring(viewId.lastIndexOf('/') + 1);
        int flags = WallpaperTapPolicy.isWorkspace(identifier) ? 1 : 0;
        if ((node.isEditable() && node.isFocused()) || WallpaperTapPolicy.isCover(identifier)
                || WallpaperTapPolicy.isCover(className == null ? "" : className.toString())) {
            flags |= 2;
        }

        CharSequence descSeq = node.getContentDescription();
        if (descSeq != null) {
            String desc = descSeq.toString();
            Matcher m = PAGE_PATTERN.matcher(desc);
            if (m.find()) {
                String pageGroup = m.group(1) != null ? m.group(1) : m.group(3);
                String countGroup = m.group(2) != null ? m.group(2) : m.group(4);
                try {
                    int p = Integer.parseInt(pageGroup);
                    int c = Integer.parseInt(countGroup);
                    if (p >= 1) {
                        flags |= 1;
                        LauncherState.page = p;
                        LauncherState.pageCount = c;
                        LauncherState.updatedNanos = System.nanoTime();
                    }
                } catch (NumberFormatException ignored) {}
            }
        }

        int childCount = node.getChildCount();
        for (int i = 0; i < childCount; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child != null) {
                try {
                    flags |= scanNodeTree(child);
                } finally {
                    child.recycle();
                }
            }
        }
        return flags;
    }

    @Override
    public void onInterrupt() {
        publishHomeState(false, false, true);
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        publishHomeState(false, false, false);
        LauncherState.serviceConnected = false;
        return super.onUnbind(intent);
    }
}
