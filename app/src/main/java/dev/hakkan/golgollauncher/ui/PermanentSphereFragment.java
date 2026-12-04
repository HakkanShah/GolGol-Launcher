package dev.hakkan.golgollauncher.ui;

import android.app.WallpaperManager;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.slider.Slider;
import com.google.android.material.tabs.TabLayout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.hakkan.golgollauncher.BackgroundStore;
import dev.hakkan.golgollauncher.GolGolWallpaperService;
import dev.hakkan.golgollauncher.WidgetPinnedReceiver;
import dev.hakkan.golgollauncher.R;
import dev.hakkan.golgollauncher.SpherePositionEditorActivity;
import dev.hakkan.golgollauncher.GestureRadiusEditorActivity;
import dev.hakkan.golgollauncher.AppFetcher;

public class PermanentSphereFragment extends Fragment {

    public static final String PREF_SPHERE_POSITION = "pref_sphere_position";
    public static final String PREF_PERMANENT_SPHERE_ENABLED = "pref_permanent_sphere_enabled";

    private SharedPreferences prefs;
    private ExecutorService executor;
    private TextView tvBackgroundStatus;
    private TextView tvSpherePositionStatus;
    private TextView tvAppsCount;
    private TextView tvGestureRadiusValue;
    private boolean advancedExpanded;
    private int studioTab;
    private boolean customizationExpanded;

    private ActivityResultLauncher<PickVisualMediaRequest> pickMedia;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        executor = Executors.newSingleThreadExecutor();
        advancedExpanded = savedInstanceState != null && savedInstanceState.getBoolean("advanced_expanded");

        customizationExpanded = savedInstanceState != null && savedInstanceState.getBoolean("customization_expanded");
        studioTab = savedInstanceState == null ? 0 : savedInstanceState.getInt("studio_tab");

        pickMedia = registerForActivityResult(
                new ActivityResultContracts.PickVisualMedia(),
                this::saveBackground
        );
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_permanent_sphere, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());

        TabLayout tabs = view.findViewById(R.id.studio_tabs);
        View[] panels = { view.findViewById(R.id.studio_apps),
                view.findViewById(R.id.studio_look), view.findViewById(R.id.studio_motion) };
        int[] labels = {R.string.collection_apps, R.string.studio_look, R.string.studio_motion};
        for (int i = 0; i < labels.length; i++) {
            tabs.addTab(tabs.newTab().setText(labels[i]), i == studioTab);
            panels[i].setVisibility(i == studioTab ? View.VISIBLE : View.GONE);
        }
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) {
                studioTab = tab.getPosition();
                panels[studioTab].setVisibility(View.VISIBLE);
            }

            @Override public void onTabUnselected(TabLayout.Tab tab) {
                panels[tab.getPosition()].setVisibility(View.GONE);
            }

            @Override public void onTabReselected(TabLayout.Tab tab) {}
        });
        updatePreviewMotion();

        MaterialSwitch visibility = view.findViewById(R.id.switch_permanent_sphere);
        visibility.setChecked(isLiveSphereShownOnHome());
        visibility.setOnCheckedChangeListener((button, checked) -> {
            prefs.edit().putBoolean(PREF_PERMANENT_SPHERE_ENABLED, checked).apply();
            updateWallpaperSetup(view);
        });
        view.findViewById(R.id.btn_studio_preview).setOnClickListener(v ->
                startActivity(new Intent(requireContext(), dev.hakkan.golgollauncher.SphereModeActivity.class)));
        View customization = view.findViewById(R.id.setup_customization);
        MaterialButton customize = view.findViewById(R.id.setup_customize);
        Runnable updateCustomization = () -> {
            customization.setVisibility(customizationExpanded ? View.VISIBLE : View.GONE);
            customize.setText(customizationExpanded ? R.string.setup_hide_customize : R.string.setup_customize);
        };
        updateCustomization.run();
        customize.setOnClickListener(v -> {
            customizationExpanded = !customizationExpanded;
            updateCustomization.run();
        });
        view.findViewById(R.id.btn_preview_apply).setOnClickListener(v -> {
            if (isGolGolHomeWallpaper()) {
                if (!visibility.isChecked()) {
                    visibility.setChecked(true);
                } else {
                    startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                }
                return;
            }
            boolean wasVisible = visibility.isChecked();
            visibility.setChecked(true);
            if (!showWallpaperPreview()) visibility.setChecked(wasVisible);
        });

        View advanced = view.findViewById(R.id.section_advanced);
        MaterialButton advancedButton = view.findViewById(R.id.btn_advanced);
        updateAdvancedSection(advanced, advancedButton);
        advancedButton.setOnClickListener(v -> {
            advancedExpanded = !advancedExpanded;
            updateAdvancedSection(advanced, advancedButton);
        });
        view.findViewById(R.id.btn_compatibility).setOnClickListener(v ->
                new MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.wallpaper_compatibility_title)
                        .setMessage(R.string.wallpaper_compatibility_summary)
                        .setPositiveButton(android.R.string.ok, null)
                        .show());

        // Select Apps
        tvAppsCount = view.findViewById(R.id.tv_apps_count);
        view.findViewById(R.id.btn_select_apps).setOnClickListener(v -> navigateTo(new AppPickerFragment()));

        // Sphere Position
        tvSpherePositionStatus = view.findViewById(R.id.tv_sphere_position_status);
        updateSpherePositionStatus();
        view.findViewById(R.id.btn_sphere_position).setOnClickListener(v -> {
            startActivity(new android.content.Intent(requireContext(), SpherePositionEditorActivity.class));
        });

        tvBackgroundStatus = view.findViewById(R.id.tv_wallpaper_status);
        updateBackgroundStatus();
        view.findViewById(R.id.btn_set_device_wallpaper).setOnClickListener(v -> showBackgroundOptions());

        MaterialSwitch lockMotion = view.findViewById(R.id.switch_lock_screen_motion);
        lockMotion.setChecked(prefs.getBoolean(GolGolWallpaperService.PREF_LOCK_SCREEN_MOTION, false));
        MaterialSwitch lockSphere = view.findViewById(R.id.switch_lock_screen_sphere);
        boolean showOnLock = prefs.getBoolean(GolGolWallpaperService.PREF_LOCK_SCREEN_SPHERE,
                lockMotion.isChecked());
        lockSphere.setChecked(showOnLock);
        lockMotion.setEnabled(showOnLock);
        lockSphere.setOnCheckedChangeListener((button, enabled) -> {
            prefs.edit().putBoolean(GolGolWallpaperService.PREF_LOCK_SCREEN_SPHERE, enabled).apply();
            lockMotion.setEnabled(enabled);
        });
        lockMotion.setOnCheckedChangeListener((button, enabled) ->
                prefs.edit().putBoolean(GolGolWallpaperService.PREF_LOCK_SCREEN_MOTION, enabled).apply());

        bindSlider(view, R.id.slider_icon_size, R.id.slider_icon_size_label,
                R.string.sphere_icon_size, "pref_icon_size", 50);
        bindSlider(view, R.id.slider_speed, R.id.slider_speed_label,
                R.string.sphere_rotation, "pref_rotation_speed", 100);
        bindStepper(view, R.id.tv_active_page_value, R.id.btn_decrement_active_page,
                R.id.btn_increment_active_page, "pref_active_page", 0);
        bindStepper(view, R.id.tv_total_pages_value, R.id.btn_decrement_total_pages,
                R.id.btn_increment_total_pages, "pref_total_pages", 3);

        MaterialSwitch blockGestures = view.findViewById(R.id.switch_block_launcher_gestures);
        blockGestures.setChecked(prefs.getBoolean("pref_block_launcher_gestures", false));
        View captureRadius = view.findViewById(R.id.btn_gesture_capture_radius);
        tvGestureRadiusValue = view.findViewById(R.id.tv_gesture_radius_value);
        captureRadius.setOnClickListener(v ->
                startActivity(new Intent(requireContext(), GestureRadiusEditorActivity.class)));
        blockGestures.setOnCheckedChangeListener((button, enabled) -> {
            prefs.edit().putBoolean("pref_block_launcher_gestures", enabled).apply();
            boolean hasPermission = android.provider.Settings.canDrawOverlays(requireContext());
            captureRadius.setVisibility(enabled && hasPermission ? View.VISIBLE : View.GONE);
            if (enabled && !hasPermission) {
                Intent permission = new Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + requireContext().getPackageName()));
                startActivity(permission);
            }
        });
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("advanced_expanded", advancedExpanded);
        outState.putInt("studio_tab", studioTab);
        outState.putBoolean("customization_expanded", customizationExpanded);
    }

    private void updateAdvancedSection(View advanced, MaterialButton button) {
        advanced.setVisibility(advancedExpanded ? View.VISIBLE : View.GONE);
        button.setText(advancedExpanded ? R.string.sphere_advanced_hide : R.string.sphere_advanced_show);
    }

    private void bindSlider(View root, int sliderId, int labelId, int titleId,
                            String preference, int fallback) {
        Slider slider = root.findViewById(sliderId);
        TextView label = root.findViewById(labelId);
        int saved = prefs.getInt(preference, fallback);
        int value = Math.max((int) slider.getValueFrom(), Math.min((int) slider.getValueTo(), saved));
        slider.setValue(value);
        label.setText(getString(R.string.sphere_slider_value, getString(titleId), value));
        slider.addOnChangeListener((control, current, fromUser) -> {
            label.setText(getString(R.string.sphere_slider_value, getString(titleId), (int) current));
            if (fromUser) {
                prefs.edit().putInt(preference, (int) current).apply();
                updatePreviewMotion();
            }
        });
    }

    private void bindStepper(View root, int valueId, int lowerId, int raiseId, String key, int fallback) {
        TextView value = root.findViewById(valueId);
        View lower = root.findViewById(lowerId);
        View raise = root.findViewById(raiseId);
        int minimum = "pref_active_page".equals(key) ? 0 : 1;
        Runnable update = () -> {
            int current = prefs.getInt(key, fallback);
            value.setText(current == 0 ? getString(R.string.setup_all_home_pages) : String.valueOf(current));
            lower.setEnabled(current > minimum);
            raise.setEnabled(current < 9);
        };
        lower.setOnClickListener(v -> {
            prefs.edit().putInt(key, Math.max(minimum, prefs.getInt(key, fallback) - 1)).apply();
            update.run();
        });
        raise.setOnClickListener(v -> {
            prefs.edit().putInt(key, Math.min(9, prefs.getInt(key, fallback) + 1)).apply();
            update.run();
        });
        update.run();
    }

    @Override
    public void onResume() {
        super.onResume();
        View view = requireView();
        updateWallpaperSetup(view);
        view.postDelayed(() -> {
            if (isResumed() && getView() == view) updateWallpaperSetup(view);
        }, 450);
        MaterialSwitch visibility = requireView().findViewById(R.id.switch_permanent_sphere);
        visibility.setChecked(isLiveSphereShownOnHome());
        TextView dragStatus = requireView().findViewById(R.id.lock_screen_drag_status);
        int lastDrag = prefs.getInt(GolGolWallpaperService.PREF_LOCK_SCREEN_DRAG_STATUS, -1);
        dragStatus.setVisibility(lastDrag < 0 ? View.GONE : View.VISIBLE);
        dragStatus.setText(lastDrag == 1 ? R.string.lock_drag_received : R.string.lock_drag_not_received);
        requireActivity().setTitle(R.string.studio_title);
        updateBackgroundStatus();
        updateSpherePositionStatus();
        updateAppPreview();
        updatePreviewMotion();



        boolean hasOverlayPermission = android.provider.Settings.canDrawOverlays(requireContext());
        boolean blockEnabled = prefs.getBoolean("pref_block_launcher_gestures", false);
        MaterialSwitch block = requireView().findViewById(R.id.switch_block_launcher_gestures);
        block.setChecked(blockEnabled && hasOverlayPermission);
        requireView().findViewById(R.id.btn_gesture_capture_radius)
                .setVisibility(blockEnabled && hasOverlayPermission ? View.VISIBLE : View.GONE);
        tvGestureRadiusValue.setText(prefs.getInt("pref_gesture_capture_scale_percent", 100) + "%");
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (executor != null) {
            executor.shutdown();
            executor = null;
        }
    }

    private void updateBackgroundStatus() {
        if (tvBackgroundStatus != null) {
            tvBackgroundStatus.setText(BackgroundStore.exists(requireContext())
                    ? R.string.wallpaper_custom_set : R.string.wallpaper_live_default);
            View owner = getView();
            Context context = requireContext().getApplicationContext();
            executor.execute(() -> {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inSampleSize = 2;
                Bitmap image = BitmapFactory.decodeFile(BackgroundStore.file(context).getPath(), options);
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (owner == null || owner != getView()) return;
                    ImageView backdrop = owner.findViewById(R.id.studio_backdrop);
                    if (image != null) backdrop.setImageBitmap(image);
                    else backdrop.setImageResource(R.drawable.wallpaper_violet_transit);
                });
            });
        }
    }

    private void updateSpherePositionStatus() {
        if (tvSpherePositionStatus == null) return;
        String position = prefs.getString(PREF_SPHERE_POSITION, "center");
        String display = "Center";
        if ("top".equals(position)) display = "Top";
        else if ("bottom".equals(position)) display = "Bottom";
        else if ("custom".equals(position)) display = "Custom";
        tvSpherePositionStatus.setText(display);
    }



    private void updateAppPreview() {
        View owner = requireView();
        Context context = requireContext().getApplicationContext();
        Set<String> configured = new HashSet<>(
                prefs.getStringSet("selected_app_packages", java.util.Collections.emptySet()));
        executor.execute(() -> {
            List<ResolveInfo> apps = AppFetcher.getAllLaunchableApps(context);
            PackageManager manager = context.getPackageManager();
            List<Drawable> icons = new ArrayList<>();
            List<Drawable> stripIcons = new ArrayList<>();
            for (ResolveInfo app : apps) {
                if (!configured.isEmpty() && !configured.contains(app.activityInfo.packageName)) continue;
                Drawable icon = app.loadIcon(manager).mutate();
                icons.add(icon);
                if (stripIcons.size() < 5) stripIcons.add(app.loadIcon(manager).mutate());
                if (icons.size() == 28) break;
            }
            new Handler(Looper.getMainLooper()).post(() -> {
                if (owner != getView()) return;
                int count = configured.isEmpty() ? apps.size() : configured.size();
                tvAppsCount.setText(getResources().getQuantityString(R.plurals.studio_app_count, count, count));
                SphereStudioPreview preview = owner.findViewById(R.id.studio_globe);
                preview.setIcons(icons);
                LinearLayout strip = owner.findViewById(R.id.studio_app_strip);
                strip.removeAllViews();
                float density = getResources().getDisplayMetrics().density;
                int size = Math.round(36 * density);
                for (Drawable icon : stripIcons) {
                    ImageView view = new ImageView(context);
                    view.setImageDrawable(icon);
                    LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
                    params.setMarginEnd(Math.round(8 * density));
                    strip.addView(view, params);
                }
            });
        });
    }

    private void updatePreviewMotion() {
        SphereStudioPreview preview = requireView().findViewById(R.id.studio_globe);
        preview.setIconSize(prefs.getInt("pref_icon_size", 50));
        preview.setSpinSpeed(prefs.getInt("pref_rotation_speed", 100));
    }

    private boolean isGolGolHomeWallpaper() {
        Context context = requireContext();
        WallpaperManager manager = WallpaperManager.getInstance(context);
        try {
            android.app.WallpaperInfo wallpaper = android.os.Build.VERSION.SDK_INT >= 34
                    ? manager.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM) : manager.getWallpaperInfo();
            if (wallpaper != null) {
                return new ComponentName(context, GolGolWallpaperService.class).equals(wallpaper.getComponent());
            }
        } catch (SecurityException ignored) {
            // Use the identity recorded by the wallpaper engine if metadata is restricted.
        }
        int currentId = manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
        return currentId > 0
                && currentId == prefs.getInt(GolGolWallpaperService.PREF_CONFIRMED_HOME_WALLPAPER_ID, 0);
    }

    private void updateWallpaperSetup(View view) {
        boolean applied = isGolGolHomeWallpaper();
        WallpaperManager manager = WallpaperManager.getInstance(requireContext());
        boolean available = manager.isWallpaperSupported() && manager.isSetWallpaperAllowed();
        TextView heading = view.findViewById(R.id.setup_heading);
        TextView hint = view.findViewById(R.id.setup_hint);
        heading.setText(applied ? R.string.setup_wallpaper_applied : R.string.setup_heading);
        hint.setText(applied
                ? (isLiveSphereShownOnHome() ? R.string.setup_wallpaper_active : R.string.setup_sphere_paused)
                : (available ? R.string.setup_wallpaper_hint : R.string.setup_wallpaper_unavailable));
        MaterialButton action = view.findViewById(R.id.btn_preview_apply);
        action.setEnabled(applied || available);
        action.setText(applied
                ? (isLiveSphereShownOnHome() ? R.string.setup_test_home : R.string.setup_enable_sphere)
                : R.string.sphere_preview_apply);
    }

    private boolean isLiveSphereShownOnHome() {
        return prefs.getBoolean(PREF_PERMANENT_SPHERE_ENABLED, false);
    }

    private void launchPicker() {
        pickMedia.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE)
                .build());
    }

    private void showBackgroundOptions() {
        Runnable reset = BackgroundStore.exists(requireContext()) ? () -> {
            Context appContext = requireContext().getApplicationContext();
            Handler mainThread = new Handler(Looper.getMainLooper());
            executor.execute(() -> {
                BackgroundStore.clear(appContext);
                mainThread.post(() -> {
                    if (getView() != null) updateBackgroundStatus();
                });
            });
        } : null;
        WallpaperGallery.showOptions(requireContext(), R.string.wallpaper_device_photo,
                this::launchPicker, this::saveSphereBackground, reset);
    }

    private void saveSphereBackground(Uri uri) {
        Context appCtx = requireContext().getApplicationContext();
        Handler mainThread = new Handler(Looper.getMainLooper());
        executor.execute(() -> {
            boolean ok = BackgroundStore.saveFromUri(appCtx, uri);
            mainThread.post(() -> {
                if (getView() == null) return;
                if (ok) {
                    updateBackgroundStatus();
                } else {
                    Toast.makeText(requireContext(), R.string.wallpaper_save_failed, Toast.LENGTH_LONG).show();
                }
            });
        });
    }

    private void saveBackground(@Nullable Uri uri) {
        if (uri == null) return;
        saveSphereBackground(uri);

        // 2. Set as system static wallpaper
        try {
            android.app.WallpaperManager wm = android.app.WallpaperManager.getInstance(requireContext());
            java.io.InputStream is = requireContext().getContentResolver().openInputStream(uri);
            wm.setStream(is);
            if (is != null) is.close();
            Toast.makeText(requireContext(), "Device wallpaper set! Re-enable GolGol Launcher to see the 3D sphere.", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(requireContext(), "Failed to set system wallpaper.", Toast.LENGTH_SHORT).show();
        }

        showWallpaperPreview();
    }

    private boolean showWallpaperPreview() {
        Intent preview = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER);
        preview.putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                new ComponentName(requireContext(), GolGolWallpaperService.class));
        try {
            startActivity(preview);
            return true;
        } catch (ActivityNotFoundException | SecurityException e) {
            dev.hakkan.golgollauncher.SupportReport.record(requireContext(), "Wallpaper picker unavailable", e);
            Toast.makeText(requireContext(), R.string.sphere_picker_unavailable, Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    private void navigateTo(@NonNull Fragment fragment) {
        getParentFragmentManager()
                .beginTransaction()
                .replace(R.id.settings_container, fragment)
                .addToBackStack(null)
                .commit();
    }
}
