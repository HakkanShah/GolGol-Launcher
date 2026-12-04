package dev.hakkan.golgollauncher.ui;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.content.pm.PackageManager;
import android.content.pm.PackageManager.NameNotFoundException;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;

import dev.hakkan.golgollauncher.AppFetcher;
import dev.hakkan.golgollauncher.HapticHelper;
import dev.hakkan.golgollauncher.SphereWidgetProvider;
import dev.hakkan.golgollauncher.R;

public class DashboardFragment extends Fragment {

    private MaterialSwitch updateNotifications;
    private TextView updateNotificationsStatus;
    private SharedPreferences prefs;
    private TextView tvIconPackStatus;
    private dev.hakkan.golgollauncher.IconPackManager iconPackManager;

    private void updateIconPackStatus() {
        if (tvIconPackStatus != null) {
            String current = prefs.getString(dev.hakkan.golgollauncher.IconPackManager.PREF_ICON_PACK, null);
            if (current == null || current.isEmpty()) {
                tvIconPackStatus.setText("Default");
            } else {
                PackageManager pm = requireContext().getPackageManager();
                try {
                    String label = pm.getApplicationInfo(current, 0).loadLabel(pm).toString();
                    tvIconPackStatus.setText(label);
                } catch (NameNotFoundException e) {
                    tvIconPackStatus.setText("Unknown");
                }
            }
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_dashboard, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());

        updateNotifications = view.findViewById(R.id.switch_update_notifications);
        updateNotificationsStatus = view.findViewById(R.id.update_notifications_status);
        refreshUpdateNotifications();
        updateNotifications.setOnClickListener(v -> {
            if (!updateNotifications.isChecked()) {
                dev.hakkan.golgollauncher.UpdateNotificationJob.setEnabled(requireContext(), false);
                refreshUpdateNotifications();
            } else {
                enableUpdateNotifications();
            }
        });

        view.findViewById(R.id.btn_support_issue).setOnClickListener(v ->
                dev.hakkan.golgollauncher.SupportReport.compose(requireContext(), false));
        view.findViewById(R.id.btn_support_feature).setOnClickListener(v ->
                dev.hakkan.golgollauncher.SupportReport.compose(requireContext(), true));
        view.findViewById(R.id.btn_app_updates).setOnClickListener(v ->
                ((dev.hakkan.golgollauncher.LiveWallpaperSettings) requireActivity()).checkForAppUpdates());

        // App Version
        TextView tvAppVersion = view.findViewById(R.id.tv_app_version);
        if (tvAppVersion != null) {
            try {
                String versionName = requireContext().getPackageManager()
                        .getPackageInfo(requireContext().getPackageName(), 0).versionName;
                tvAppVersion.setText(getString(R.string.dashboard_credit_version, versionName));
            } catch (NameNotFoundException e) {
                tvAppVersion.setText(R.string.fork_credit);
            }
        }

        // Icon Pack
        iconPackManager = dev.hakkan.golgollauncher.IconPackManager.getInstance(requireContext());
        tvIconPackStatus = view.findViewById(R.id.tv_icon_pack_status);
        updateIconPackStatus();
        view.findViewById(R.id.btn_icon_pack).setOnClickListener(v -> showIconPackSelector());

        // FPS
        TextView tvFpsValue = view.findViewById(R.id.tv_fps_value);
        String fpsStr = prefs.getString("pref_target_fps", "120");
        tvFpsValue.setText(fpsStr + " FPS");

        view.findViewById(R.id.btn_fps).setOnClickListener(v -> {
            String[] options = {"30 FPS", "60 FPS", "90 FPS", "120 FPS"};
            String[] values = {"30", "60", "90", "120"};
            int checkedItem = 3;
            for (int i = 0; i < values.length; i++) {
                if (values[i].equals(prefs.getString("pref_target_fps", "120"))) {
                    checkedItem = i;
                    break;
                }
            }
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.dashboard_frame_rate)
                    .setSingleChoiceItems(options, checkedItem, (dialog, which) -> {
                        prefs.edit().putString("pref_target_fps", values[which]).apply();
                        tvFpsValue.setText(options[which]);
                        dialog.dismiss();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });

        // Haptic Feedback
        MaterialSwitch switchHaptic = view.findViewById(R.id.switch_haptic_feedback);
        if (switchHaptic != null) {
            switchHaptic.setChecked(prefs.getBoolean(HapticHelper.PREF_HAPTIC_FEEDBACK, true));
            switchHaptic.setOnCheckedChangeListener((buttonView, isChecked) -> {
                prefs.edit().putBoolean(HapticHelper.PREF_HAPTIC_FEEDBACK, isChecked).apply();
                if (isChecked) {
                    HapticHelper.tickIconHit(buttonView, requireContext());
                }
            });
        }
    }

    private void refreshUpdateNotifications() {
        if (updateNotifications == null) return;
        boolean optedIn = dev.hakkan.golgollauncher.UpdateNotificationJob.isOptedIn(requireContext());
        boolean enabled = dev.hakkan.golgollauncher.UpdateNotificationJob.isEnabled(requireContext());
        updateNotifications.setChecked(optedIn);
        updateNotificationsStatus.setText(enabled ? R.string.update_notifications_status_on
                : optedIn ? R.string.update_notifications_status_blocked : R.string.update_notifications_status_off);
    }

    private void enableUpdateNotifications() {
        if (!dev.hakkan.golgollauncher.UpdateNotificationJob.setEnabled(requireContext(), true)) {
            android.content.Intent settings = new android.content.Intent(
                    android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, requireContext().getPackageName());
            try {
                startActivity(settings);
            } catch (android.content.ActivityNotFoundException e) {
                android.widget.Toast.makeText(requireContext(), R.string.update_notifications_unavailable,
                        android.widget.Toast.LENGTH_LONG).show();
            }
        }
        refreshUpdateNotifications();
    }

    @Override
    public void onResume() {
        super.onResume();
        refreshUpdateNotifications();
        requireActivity().setTitle(R.string.nav_settings);
    }

    private void showIconPackSelector() {
        java.util.List<dev.hakkan.golgollauncher.IconPackManager.IconPackInfo> packs = dev.hakkan.golgollauncher.IconPackManager.getAvailableIconPacks(requireContext());
        String[] options = new String[packs.size() + 1];
        String[] values = new String[packs.size() + 1];
        
        options[0] = "Default";
        values[0] = "";
        
        String current = prefs.getString(dev.hakkan.golgollauncher.IconPackManager.PREF_ICON_PACK, "");
        int checkedItem = 0;
        
        for (int i = 0; i < packs.size(); i++) {
            options[i + 1] = packs.get(i).label;
            values[i + 1] = packs.get(i).packageName;
            if (values[i + 1].equals(current)) {
                checkedItem = i + 1;
            }
        }
        
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Select Icon Pack")
                .setSingleChoiceItems(options, checkedItem, (dialog, which) -> {
                    prefs.edit().putString(dev.hakkan.golgollauncher.IconPackManager.PREF_ICON_PACK, values[which]).apply();
                    iconPackManager.loadIconPack(values[which]);
                    updateIconPackStatus();
                    
                    // Clear the icon cache so new icons are loaded
                    try {
                        java.lang.reflect.Field cacheField = AppFetcher.class.getDeclaredField("sIconCache");
                        cacheField.setAccessible(true);
                        java.util.Map cache = (java.util.Map) cacheField.get(null);
                        cache.clear();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                    
                    // Update all widgets to reflect the new icon pack
                    SphereWidgetProvider.updateAllWidgets(requireContext());
                    
                    dialog.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }
}
