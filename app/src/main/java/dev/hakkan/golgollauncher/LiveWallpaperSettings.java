package dev.hakkan.golgollauncher;

import android.app.WallpaperManager;
import android.appwidget.AppWidgetManager;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.HashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.hakkan.golgollauncher.ui.AppPickerFragment;
import dev.hakkan.golgollauncher.ui.DashboardFragment;
import dev.hakkan.golgollauncher.ui.PermanentSphereFragment;
import dev.hakkan.golgollauncher.ui.WidgetListFragment;

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * LiveWallpaperSettings.java — Host Activity for GolGol Launcher Settings UI
 * ═══════════════════════════════════════════════════════════════════════════════
 *
 * Architecture:
 *   AppCompatActivity (this) → hosts → MainSettingsFragment (PreferenceFragmentCompat)
 *                                    → navigates → AppPickerFragment (Fragment)
 *                                    → navigates → WidgetListFragment → WidgetEditFragment
 *
 * All fragment navigation uses {@code R.id.settings_container} as the container and
 * {@code addToBackStack} so the system back button and the action-bar up arrow
 * both pop correctly.
 *
 * The class name and package must not change — {@code res/xml/wallpaper.xml}
 * points the wallpaper picker's Settings button directly at this component.
 */
public class LiveWallpaperSettings extends AppCompatActivity {
    private static final long NOTIFICATION_REMINDER_INTERVAL = 24 * 60 * 60 * 1000L;
    private AppUpdates appUpdates;
    private androidx.appcompat.app.AlertDialog notificationOnboarding;
    private boolean requestingNotificationPermission;
    private final androidx.activity.result.ActivityResultLauncher<String> notificationPermission =
            registerForActivityResult(new androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
                    granted -> {
                        requestingNotificationPermission = false;
                        if (granted) UpdateNotificationJob.setEnabled(this, true);
                        if (appUpdates != null) appUpdates.onResume();
                    });

    @Override
    protected void onPostResume() {
        super.onPostResume();
        if (appUpdates == null) return;
        UpdateNotificationJob.restoreSchedule(this);
        if (UpdateNotificationJob.ACTION_OPEN_UPDATE.equals(getIntent().getAction())) {
            getIntent().setAction(Intent.ACTION_MAIN);
            appUpdates.check(true);
        } else if (!requestingNotificationPermission && !showNotificationOnboarding()) {
            appUpdates.onResume();
        }
    }

    private boolean showNotificationOnboarding() {
        if (!Intent.ACTION_MAIN.equals(getIntent().getAction())) return false;
        if (notificationOnboarding != null && notificationOnboarding.isShowing()) return true;
        android.content.SharedPreferences prefs = getSharedPreferences("app_updates", MODE_PRIVATE);
        boolean onboardingComplete = prefs.getBoolean("notification_onboarding_complete", false);
        if (UpdateNotificationJob.isEnabled(this)) {
            if (!onboardingComplete || prefs.contains("notification_reminder_at")) {
                prefs.edit().putBoolean("notification_onboarding_complete", true)
                        .remove("notification_reminder_at").apply();
            }
            return false;
        }
        boolean permissionLost = UpdateNotificationJob.isOptedIn(this);
        if (!permissionLost && onboardingComplete) return false;
        if (permissionLost) {
            long now = System.currentTimeMillis();
            long lastReminder = prefs.getLong("notification_reminder_at", 0);
            if (now >= lastReminder && now - lastReminder < NOTIFICATION_REMINDER_INTERVAL) return false;
        }
        notificationOnboarding = new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setIcon(R.drawable.ic_update_bell)
                .setTitle(permissionLost ? R.string.update_notification_restore_title : R.string.update_notifications)
                .setMessage(permissionLost ? R.string.update_notification_restore : R.string.update_notification_onboarding)
                .setNegativeButton(R.string.update_later,
                        (dialog, which) -> finishNotificationOnboarding(false, permissionLost))
                .setPositiveButton(permissionLost ? R.string.update_notification_restore_action : R.string.update_notification_enable,
                        (dialog, which) -> finishNotificationOnboarding(true, permissionLost))
                .setOnCancelListener(dialog -> finishNotificationOnboarding(false, permissionLost))
                .show();
        return true;
    }

    private void finishNotificationOnboarding(boolean enable, boolean permissionLost) {
        android.content.SharedPreferences.Editor prefs = getSharedPreferences("app_updates", MODE_PRIVATE)
                .edit().putBoolean("notification_onboarding_complete", true);
        if (permissionLost) prefs.putLong("notification_reminder_at", System.currentTimeMillis());
        prefs.apply();

        if (enable) {
            if (android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                    != android.content.pm.PackageManager.PERMISSION_GRANTED
                    && (!permissionLost || shouldShowRequestPermissionRationale(
                            android.Manifest.permission.POST_NOTIFICATIONS))) {
                requestingNotificationPermission = true;
                notificationPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS);
                return;
            }
            if (!UpdateNotificationJob.setEnabled(this, true)) {
                Intent settings = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
                try {
                    startActivity(settings);
                    return;
                } catch (android.content.ActivityNotFoundException e) {
                    android.widget.Toast.makeText(this, R.string.update_notifications_unavailable,
                            android.widget.Toast.LENGTH_LONG).show();
                }
            }
        }
        if (appUpdates != null) appUpdates.onResume();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
    }

    @Override
    protected void onDestroy() {
        if (notificationOnboarding != null) notificationOnboarding.dismiss();
        if (appUpdates != null) appUpdates.close();
        super.onDestroy();
    }

    public void checkForAppUpdates() {
        if (appUpdates != null) appUpdates.check(true);
    }


    // ─────────────────────────────────────────────────────────────────────────
    //  Activity fields
    // ─────────────────────────────────────────────────────────────────────────

    // ─────────────────────────────────────────────────────────────────────────
    //  Activity lifecycle
    // ─────────────────────────────────────────────────────────────────────────

    @androidx.annotation.RequiresApi(31)
    private void animateLaunchSplash() {
        getSplashScreen().setOnExitAnimationListener(splash ->
                splash.animate().alpha(0f).setDuration(90).withEndAction(splash::remove).start());
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        setTheme(R.style.Theme_GolGolLauncher_Settings);
        super.onCreate(savedInstanceState);
        if (savedInstanceState == null && android.os.Build.VERSION.SDK_INT >= 31
                && Intent.ACTION_MAIN.equals(getIntent().getAction())
                && android.animation.ValueAnimator.areAnimatorsEnabled()) {
            animateLaunchSplash();
        }

        // Handle widget configuration intent
        Intent intent = getIntent();
        int appWidgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        android.util.Log.d("GolGolLauncher", "CONFIGURE check. action=" + intent.getAction() + " appWidgetId=" + appWidgetId);

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) appUpdates = new AppUpdates(this);

        if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            // Set default result to CANCELED so if the user backs out, the launcher removes the unconfigured widget host
            Intent cancelResult = new Intent();
            cancelResult.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
            setResult(RESULT_CANCELED, cancelResult);
        }

        // Inflate the activity layout that owns the MaterialToolbar + settings_container.
        setContentView(R.layout.activity_settings);

        // Register the MaterialToolbar as the support action bar
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        BottomNavigationView navigation = findViewById(R.id.primary_navigation);
        boolean isWidgetPlacement = appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID;
        int selectedTab = savedInstanceState == null ? R.id.nav_sphere
                : savedInstanceState.getInt("primary_tab", R.id.nav_sphere);
        navigation.setSelectedItemId(selectedTab);
        navigation.setOnItemSelectedListener(item -> {
            if (getSupportFragmentManager().isStateSaved()) return false;
            getSupportFragmentManager().beginTransaction()
                    .setReorderingAllowed(true)
                    .replace(R.id.settings_container, primaryScreen(item.getItemId()))
                    .commit();
            return true;
        });
        navigation.setOnItemReselectedListener(item -> {});

        int navigationHeight = getResources().getDimensionPixelSize(R.dimen.golgol_navigation_height);
        ViewCompat.setOnApplyWindowInsetsListener(navigation, (bar, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            int height = navigationHeight + systemBars.bottom;
            if (bar.getLayoutParams().height != height) {
                bar.getLayoutParams().height = height;
                bar.requestLayout();
            }
            bar.setPadding(systemBars.left, 0, systemBars.right, systemBars.bottom);
            return insets;
        });

        // Apply bottom window inset to the container
        View container = findViewById(R.id.settings_container);
        ViewCompat.setOnApplyWindowInsetsListener(container, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(0, 0, 0, navigation.getVisibility() == View.VISIBLE ? 0 : bars.bottom);
            return insets;
        });

        // Only push the root fragment on a clean launch
        if (savedInstanceState == null) {
            if (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
                String widgetName = prefs.getString("widget_group_" + appWidgetId, null);
                if (widgetName == null) {
                    widgetName = prefs.getString("widget_name_" + appWidgetId, null);
                }
                
                List<WidgetStore.Widget> existingWidgets = WidgetStore.load(prefs);
                if (widgetName != null && WidgetStore.find(existingWidgets, widgetName) != null) {
                    getSupportFragmentManager()
                            .beginTransaction()
                            .replace(R.id.settings_container, dev.hakkan.golgollauncher.ui.WidgetEditFragment.newInstance(widgetName, appWidgetId))
                            .commit();
                } else if (existingWidgets.isEmpty()) {
                    // No widgets created yet: guide user straight into creating one for this widget slot
                    getSupportFragmentManager()
                            .beginTransaction()
                            .replace(R.id.settings_container, dev.hakkan.golgollauncher.ui.WidgetEditFragment.newInstance(null, appWidgetId))
                            .commit();
                } else {
                    getSupportFragmentManager()
                            .beginTransaction()
                            .replace(R.id.settings_container, dev.hakkan.golgollauncher.ui.WidgetListFragment.newInstance(appWidgetId))
                            .commit();
                }
            } else {
                getSupportFragmentManager()
                        .beginTransaction()
                        .replace(R.id.settings_container, primaryScreen(selectedTab))
                        .commit();

                if ("apps".equals(getIntent().getStringExtra("open_fragment"))) {
                    getSupportFragmentManager()
                            .beginTransaction()
                            .replace(R.id.settings_container, new dev.hakkan.golgollauncher.ui.AppPickerFragment())
                            .addToBackStack(null)
                            .commit();
                } else if (getIntent().hasExtra("open_widget") || getIntent().hasExtra("open_group")) {
                    String widgetName = getIntent().getStringExtra("open_widget");
                    if (widgetName == null) widgetName = getIntent().getStringExtra("open_group");
                    getSupportFragmentManager()
                            .beginTransaction()
                            .replace(R.id.settings_container, dev.hakkan.golgollauncher.ui.WidgetEditFragment.newInstance(widgetName))
                            .addToBackStack(null)
                            .commit();
                }
            }
        }

        getSupportFragmentManager().addOnBackStackChangedListener(() ->
                updateNavigation(navigation, container, isWidgetPlacement));
        updateNavigation(navigation, container, isWidgetPlacement);
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        BottomNavigationView navigation = findViewById(R.id.primary_navigation);
        outState.putInt("primary_tab", navigation.getSelectedItemId());
        super.onSaveInstanceState(outState);
    }

    private androidx.fragment.app.Fragment primaryScreen(int tab) {
        if (tab == R.id.nav_sphere) return new PermanentSphereFragment();
        if (tab == R.id.nav_settings) return new DashboardFragment();
        return WidgetListFragment.newInstance();
    }

    private void updateNavigation(BottomNavigationView navigation, View container, boolean placement) {
        boolean canGoBack = getSupportFragmentManager().getBackStackEntryCount() > 0;
        navigation.setVisibility(placement || canGoBack ? View.GONE : View.VISIBLE);
        ViewCompat.requestApplyInsets(container);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(canGoBack || placement);
        }
    }

    /**
     * Handles taps on the action-bar up arrow: pops the fragment back stack
     * instead of finishing the Activity, matching standard Android navigation.
     */
    @Override
    public boolean onSupportNavigateUp() {
        getOnBackPressedDispatcher().onBackPressed();
        return true;
    }

    // ═════════════════════════════════════════════════════════════════════════
    //  Main Settings Fragment
    // ═════════════════════════════════════════════════════════════════════════

    /**
     * Root preferences screen. Inflates {@code res/xml/preferences.xml} and
     * attaches custom click listeners for the three action preferences:
     * <ul>
     *   <li>{@code pref_select_apps}     → navigates to {@link AppPickerFragment}</li>
     *   <li>{@code pref_manage_widgets}   → navigates to {@link WidgetListFragment}</li>
     *   <li>{@code pref_background_image}→ launches the system photo picker or shows
     *                                      a replace/remove dialog if an image exists</li>
     * </ul>
     *
     * <p>Summaries are refreshed in {@link #onResume} so they always reflect the
     * latest SharedPreferences values even after returning from a sub-fragment.</p>
     */
    public static class MainSettingsFragment extends PreferenceFragmentCompat {

        // ─── Background-save executor ─────────────────────────────────────
        // A single-thread executor so concurrent saves (unlikely but defensive)
        // are serialised and never race each other on disk.
        private ExecutorService executor;

        // ─── Onboarding guard ─────────────────────────────────────────────
        // True once the permission-onboarding dialog has been shown (or skipped)
        // during this particular instance of the fragment. Resets on every new
        // app open (new instance), so users who haven't granted both permissions
        // are reminded each time they return to the settings screen.
        private boolean onboardingShownThisInstance = false;

        // ─── Photo picker launcher ────────────────────────────────────────
        // MUST be registered as a field initialiser (i.e. before STARTED state)
        // because ActivityResultContracts requires registration before the
        // fragment reaches STARTED. Field initialiser order puts this before
        // onCreate, satisfying the contract.
        private final ActivityResultLauncher<PickVisualMediaRequest> pickMedia =
                registerForActivityResult(
                        new ActivityResultContracts.PickVisualMedia(),
                        this::saveBackground   // uri may be null if user cancelled
                );

        // ─────────────────────────────────────────────────────────────────
        //  Fragment lifecycle
        // ─────────────────────────────────────────────────────────────────

        @Override
        public void onCreatePreferences(@Nullable Bundle savedInstanceState,
                                        @Nullable String rootKey) {
            // Inflate the preference hierarchy. SeekBar, Switch, and List
            // preferences are wired automatically; we only need manual
            // click listeners for the three action preferences below.
            setPreferencesFromResource(R.xml.preferences, rootKey);

            // ─── pref_select_apps → AppPickerFragment ────────────────────
            Preference selectApps = findPreference("pref_select_apps");
            if (selectApps != null) {
                selectApps.setOnPreferenceClickListener(pref -> {
                    navigateTo(new AppPickerFragment());
                    return true;
                });
            }

            // ─── pref_manage_widgets → WidgetListFragment ───────────────────
            Preference manageGroups = findPreference("pref_manage_widgets");
            if (manageGroups != null) {
                manageGroups.setOnPreferenceClickListener(pref -> {
                    navigateTo(new WidgetListFragment());
                    return true;
                });
            }

            // ─── pref_background_image → photo picker or replace/remove ──
            Preference bgPref = findPreference("pref_background_image");
            if (bgPref != null) {
                bgPref.setOnPreferenceClickListener(pref -> {
                    handleBackgroundClick();
                    return true;
                });
            }

            // ─── pref_system_wallpaper_access → grant All-files-access ───
            // On API < 30 the permission concept does not exist so the row is
            // always in the "granted" state and tapping is benign (no-op click
            // handled in the listener below via the SDK guard).
            Preference sysWallpaper = findPreference("pref_system_wallpaper_access");
            if (sysWallpaper != null) {
                sysWallpaper.setOnPreferenceClickListener(pref -> {
                    handleSystemWallpaperClick();
                    return true;
                });
            }

            // ─── pref_exact_page_detection → Accessibility Settings ──────
            // Sends the user to the system Accessibility Settings screen where
            // they can enable or disable the LauncherStateService. Title and
            // summary are refreshed in onResume() to reflect current state.
            Preference exactPage = findPreference("pref_exact_page_detection");
            if (exactPage != null) {
                exactPage.setOnPreferenceClickListener(pref -> {
                    handleExactPageDetectionClick();
                    return true;
                });
            }

            // ─── pref_gesture_tips → informational dialog ─────────────────
            Preference gestureTips = findPreference("pref_gesture_tips");
            if (gestureTips != null) {
                gestureTips.setOnPreferenceClickListener(pref -> {
                    showGestureTipsDialog();
                    return true;
                });
            }

        }

        @Override
        public void onCreate(@Nullable Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            // Create the single-thread executor that runs BackgroundStore.saveFromUri
            // off the main thread.
            executor = Executors.newSingleThreadExecutor();
        }

        @Override
        public void onResume() {
            super.onResume();
            // Restore the root title in case a sub-fragment changed it.
            requireActivity().setTitle(R.string.settings_title);
            // Refresh all dynamic summaries.
            updateSummaries();
            // Show the permission onboarding dialog at most once per instance.
            maybeShowPermissionOnboarding();
        }

        @Override
        public void onDestroy() {
            super.onDestroy();
            // Prevent leaking the executor thread when the fragment is torn down.
            if (executor != null) {
                executor.shutdown();
                executor = null;
            }
        }

        // ─────────────────────────────────────────────────────────────────
        //  Navigation helper
        // ─────────────────────────────────────────────────────────────────

        /**
         * Pushes {@code fragment} onto the back stack using {@code R.id.settings_container}
         * as the container. All fragments in this Activity share this pattern so that
         * the up arrow and hardware back button both pop correctly.
         */
        private void navigateTo(@NonNull androidx.fragment.app.Fragment fragment) {
            getParentFragmentManager()
                    .beginTransaction()
                    .replace(R.id.settings_container, fragment)
                    .addToBackStack(null)
                    .commit();
        }

        // ─────────────────────────────────────────────────────────────────
        //  Background image handling
        // ─────────────────────────────────────────────────────────────────

        /**
         * Called when the user taps the background-image preference.
         *
         * <ul>
         *   <li>If no custom photo is set: launches the photo picker directly.</li>
         *   <li>If a custom photo is set: shows a three-choice dialog —
         *       "Choose new photo" (picker), "Remove photo" (revert to default
         *       background), and "Cancel" (dismiss, change nothing).</li>
         * </ul>
         */
        private void handleBackgroundClick() {
            if (BackgroundStore.exists(requireContext())) {
                // Custom photo already set — offer replace, remove, or cancel
                new MaterialAlertDialogBuilder(requireContext())
                        .setItems(new CharSequence[]{
                                getString(R.string.background_choose_new),
                                getString(R.string.background_remove),
                                getString(R.string.background_remove_cancel)
                        }, (dialog, which) -> {
                            if (which == 0) {
                                launchPicker();
                            } else if (which == 1) {
                                // Remove: clear stored file, engine reverts to default background
                                BackgroundStore.clear(requireContext());
                                updateSummaries();
                            }
                            // which == 2 is Cancel — dismiss dialog, change nothing
                        })
                        .show();
            } else {
                // No custom photo — go straight to the picker
                launchPicker();
            }
        }

        // ─────────────────────────────────────────────────────────────────
        //  System-wallpaper access (All-files-access / MANAGE_EXTERNAL_STORAGE)
        // ─────────────────────────────────────────────────────────────────

        /**
         * Returns {@code true} when the app holds the All-files-access special
         * permission, or unconditionally on API levels below 30 where this
         * permission does not exist.
         */
        private boolean isExternalStorageManager() {
            if (Build.VERSION.SDK_INT >= 30) {
                return Environment.isExternalStorageManager();
            }
            return true; // permission concept absent on API < 30 → treat as granted
        }

        /**
         * Called when the user taps the system-wallpaper-access preference.
         *
         * <ul>
         *   <li>API &lt; 30: no-op (permission not applicable; row shows granted state).</li>
         *   <li>GRANTED: opens the app's Manage-All-Files-Access settings page so the
         *       user can revoke permission if desired.</li>
         *   <li>NOT granted: requests the permission via
         *       {@link Settings#ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION}
         *       with a package URI. Falls back to the non-package variant if the
         *       specific action cannot be resolved, and finally falls back to a
         *       {@link Toast} instructing the user.</li>
         * </ul>
         */
        private void handleSystemWallpaperClick() {
            if (Build.VERSION.SDK_INT < 30) {
                // Permission not applicable — nothing to open.
                return;
            }

            // Whether granted or not, we point to the same settings page so the
            // user can either grant or revoke from one place.
            String pkg = "package:" + requireContext().getPackageName();

            try {
                // Primary: app-specific Manage-All-Files-Access screen
                startActivity(new Intent(
                        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        Uri.parse(pkg)));
                return;
            } catch (ActivityNotFoundException ignored) {
                // Fall through to the generic all-files screen
            }

            try {
                // Fallback: generic Manage-All-Files-Access list (no package URI)
                startActivity(new Intent(
                        Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (ActivityNotFoundException ignored) {
                // Neither intent resolved — instruct the user manually
                Toast.makeText(
                        requireContext(),
                        R.string.pref_system_wallpaper_summary_denied,
                        Toast.LENGTH_LONG
                ).show();
            }
        }

        // ─────────────────────────────────────────────────────────────────
        //  Exact page detection (accessibility service)
        // ─────────────────────────────────────────────────────────────────

        /**
         * Returns {@code true} when {@link LauncherStateService} is currently
         * enabled in the system's Accessibility Settings.
         *
         * Implementation: query {@link AccessibilityManager} for the list of
         * enabled accessibility services and look for our component name.
         * This works on API 14+ and is the standard approach — it avoids
         * reading Settings.Secure directly (which requires special permissions
         * on some API levels).
         */
        private boolean isA11yServiceEnabled() {
            AccessibilityManager am = (AccessibilityManager)
                    requireContext().getSystemService(android.content.Context.ACCESSIBILITY_SERVICE);
            if (am == null) return false;

            ComponentName ourComponent = new ComponentName(
                    requireContext(), LauncherStateService.class);

            java.util.List<AccessibilityServiceInfo> enabled =
                    am.getEnabledAccessibilityServiceList(
                            AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
            if (enabled == null) return false;

            for (AccessibilityServiceInfo info : enabled) {
                if (ourComponent.flattenToString().equals(
                        info.getId())) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Handles taps on the exact-page-detection preference row.
         *
         * Opens the system Accessibility Settings screen. The user enables or
         * disables the service there; on return to this Activity, onResume()
         * calls updateSummaries() to reflect the new state.
         */
        private void handleExactPageDetectionClick() {
            try {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            } catch (ActivityNotFoundException e) {
                Toast.makeText(
                        requireContext(),
                        "Could not open Accessibility Settings — please enable it manually.",
                        Toast.LENGTH_LONG
                ).show();
            }
        }

        // ─────────────────────────────────────────────────────────────────
        //  Gesture tips dialog
        // ─────────────────────────────────────────────────────────────────

        /**
         * Shows a read-only informational dialog explaining how to spin the
         * sphere without triggering launcher gestures.
         *
         * <p>Key points covered:
         * <ul>
         *   <li>Two-finger drag is the conflict-free rotation gesture.</li>
         *   <li>One-finger drag is shared with the launcher by Android design —
         *       no app can change that.</li>
         *   <li>Last-home-page trick to reduce page-switch conflicts.</li>
         *   <li>One UI setting and Good Lock tip to suppress the notification
         *       panel pull-down.</li>
         * </ul>
         * </p>
         */
        private void showGestureTipsDialog() {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.dialog_gesture_tips_title)
                    .setMessage(R.string.dialog_gesture_tips_message)
                    .setPositiveButton(R.string.dialog_gesture_tips_ok, null)
                    .show();
        }

        /**
         * Launches the system photo picker restricted to images only.
         */
        private void launchPicker() {
            pickMedia.launch(new PickVisualMediaRequest.Builder()
                    .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                    .build());
        }

        /**
         * Saves the picked image URI to disk on a background thread.
         *
         * <p>The heavy I/O ({@link BackgroundStore#saveFromUri}) runs on
         * {@link #executor}; the result is delivered back to the main thread
         * where we guard with {@link #isAdded()} before touching any UI.</p>
         *
         * @param uri  URI returned by the photo picker; may be {@code null} if
         *             the user cancelled (no-op in that case).
         */
        private void saveBackground(@Nullable Uri uri) {
            if (uri == null) return; // user cancelled

            // Capture application context to avoid leaking the Activity
            // inside the background thread's lambda.
            android.content.Context appCtx =
                    requireContext().getApplicationContext();

            Handler mainHandler = new Handler(Looper.getMainLooper());

            executor.submit(() -> {
                boolean ok = BackgroundStore.saveFromUri(appCtx, uri);
                mainHandler.post(() -> {
                    // Guard: fragment may have been detached while we were saving.
                    if (!isAdded()) return;
                    Toast.makeText(
                            requireContext(),
                            ok ? R.string.toast_background_saved
                               : R.string.toast_background_failed,
                            Toast.LENGTH_SHORT
                    ).show();
                    updateSummaries();
                });
            });
        }

        // ─────────────────────────────────────────────────────────────────
        //  Permission onboarding dialog
        // ─────────────────────────────────────────────────────────────────

        /**
         * Shows a guided onboarding dialog the first time (per fragment instance)
         * that one or both special-access grants are missing.
         *
         * <p>Android does not allow programmatic granting of Accessibility service
         * or All-files-access; both require the user to navigate to a system
         * Settings screen. This dialog deep-links to those screens so the user
         * doesn't have to hunt for them.</p>
         *
         * <p>The dialog is shown AT MOST ONCE per activity instance. Because we do
         * NOT persist a "never show again" flag, the dialog will re-appear the next
         * time the user opens the settings activity if a grant is still missing.</p>
         */
        private void maybeShowPermissionOnboarding() {
            // Permission onboarding removed as requested
        }

        // ─────────────────────────────────────────────────────────────────
        //  Summary helpers
        // ─────────────────────────────────────────────────────────────────

        /**
         * Refreshes all dynamic preference summaries:
         * <ol>
         *   <li>Selected-app count</li>
         *   <li>Group count</li>
         *   <li>Background-image state</li>
         *   <li>Active sphere page (current page number appended)</li>
         * </ol>
         *
         * Called from {@link #onResume} and after any mutation that changes
         * these values (background save/remove, page number update).
         */
        private void updateSummaries() {
            android.content.SharedPreferences prefs =
                    PreferenceManager.getDefaultSharedPreferences(requireContext());

            // ─── Apps summary ─────────────────────────────────────────────
            Preference selectApps = findPreference("pref_select_apps");
            if (selectApps != null) {
                int count = prefs.getStringSet(
                        AppFetcher.PREF_SELECTED_APPS, new HashSet<>()).size();
                selectApps.setSummary(count == 0
                        ? getString(R.string.summary_no_apps)
                        : getString(R.string.summary_apps_selected, count));
            }

            // ─── Groups summary ───────────────────────────────────────────
            Preference manageGroups = findPreference("pref_manage_widgets");
            if (manageGroups != null) {
                List<WidgetStore.Widget> widgets = WidgetStore.load(prefs);
                int count = widgets.size();
                manageGroups.setSummary(count == 0
                        ? getString(R.string.summary_no_widgets)
                        : getString(R.string.summary_widgets_count, count));
            }

            // ─── Background summary ───────────────────────────────────────
            Preference bgPref = findPreference("pref_background_image");
            if (bgPref != null) {
                bgPref.setSummary(BackgroundStore.exists(requireContext())
                        ? R.string.summary_background_set
                        : R.string.summary_background_not_set);
            }

            // ─── System-wallpaper access summary ─────────────────────────
            // Reflects current permission state so the user always sees an
            // up-to-date label when returning from the system settings screen.
            Preference sysWallpaper = findPreference("pref_system_wallpaper_access");
            if (sysWallpaper != null) {
                boolean granted = isExternalStorageManager();
                sysWallpaper.setTitle(granted
                        ? R.string.pref_system_wallpaper_title_granted
                        : R.string.pref_system_wallpaper_title_denied);
                sysWallpaper.setSummary(granted
                        ? R.string.pref_system_wallpaper_summary_granted
                        : R.string.pref_system_wallpaper_summary_denied);
            }

            // ─── Exact page detection summary ─────────────────────────────
            // Refreshed on every resume so the user sees up-to-date state
            // when returning from the Accessibility Settings screen.
            Preference exactPage = findPreference("pref_exact_page_detection");
            if (exactPage != null) {
                boolean a11yEnabled = isA11yServiceEnabled();
                exactPage.setTitle(a11yEnabled
                        ? R.string.pref_exact_page_detection_title_enabled
                        : R.string.pref_exact_page_detection_title_disabled);
                exactPage.setSummary(a11yEnabled
                        ? R.string.pref_exact_page_detection_summary_enabled
                        : R.string.pref_exact_page_detection_summary_disabled);
            }

        }
    }
}
