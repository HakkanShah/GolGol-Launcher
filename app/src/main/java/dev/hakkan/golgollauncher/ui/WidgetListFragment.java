package dev.hakkan.golgollauncher.ui;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;

import dev.hakkan.golgollauncher.WidgetStore;
import dev.hakkan.golgollauncher.R;
import dev.hakkan.golgollauncher.SphereWidgetProvider;

/**
 * ═══════════════════════════════════════════════════════════════════════════════
 * WidgetListFragment.java — Scrollable list of all configured widgets
 * ═══════════════════════════════════════════════════════════════════════════════
 */
public class WidgetListFragment extends Fragment {

    private static final String ARG_APPWIDGET_ID = "arg_app_widget_id";
    private int targetAppWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;

    private WidgetAdapter adapter;
    private View emptyView;
    private RecyclerView recyclerView;

    public static WidgetListFragment newInstance() {
        return new WidgetListFragment();
    }

    public static WidgetListFragment newInstance(int appWidgetId) {
        WidgetListFragment fragment = new WidgetListFragment();
        Bundle args = new Bundle();
        args.putInt(ARG_APPWIDGET_ID, appWidgetId);
        fragment.setArguments(args);
        return fragment;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            targetAppWidgetId = getArguments().getInt(ARG_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        }
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_widget_list, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View root, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(root, savedInstanceState);

        recyclerView = root.findViewById(R.id.widget_list);
        emptyView    = root.findViewById(R.id.empty_view);
        MaterialButton fab = root.findViewById(R.id.fab_add);

        recyclerView.setLayoutManager(new GridLayoutManager(requireContext(),
                Math.max(2, getResources().getConfiguration().screenWidthDp / 180)));

        adapter = new WidgetAdapter();
        recyclerView.setAdapter(adapter);

        fab.setOnClickListener(v -> navigateToEdit(null));
        root.findViewById(R.id.create_first_collection).setOnClickListener(v -> navigateToEdit(null));
    }

    @Override
    public void onResume() {
        super.onResume();
        if (targetAppWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
            requireActivity().setTitle(R.string.collection_choose);
        } else {
            requireActivity().setTitle(R.string.app_name);
        }
        reloadWidgets();
    }

    private void reloadWidgets() {
        SharedPreferences prefs =
                PreferenceManager.getDefaultSharedPreferences(requireContext());
        List<WidgetStore.Widget> widgets = WidgetStore.load(prefs);

        adapter.setWidgets(widgets);

        requireView().findViewById(R.id.fab_add).setVisibility(widgets.isEmpty() ? View.GONE : View.VISIBLE);
        if (widgets.isEmpty()) {
            recyclerView.setVisibility(View.GONE);
            emptyView.setVisibility(View.VISIBLE);
        } else {
            recyclerView.setVisibility(View.VISIBLE);
            emptyView.setVisibility(View.GONE);
        }
    }

    private void navigateToEdit(@Nullable String widgetName) {
        getParentFragmentManager()
                .beginTransaction()
                .replace(R.id.settings_container, WidgetEditFragment.newInstance(widgetName, targetAppWidgetId))
                .addToBackStack(null)
                .commit();
    }

    private void selectWidgetForPlacement(String widgetName) {
        if (targetAppWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return;
        Context context = requireContext();
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putString("widget_group_" + targetAppWidgetId, widgetName).commit();

        AppWidgetManager appWidgetManager = AppWidgetManager.getInstance(context);
        new SphereWidgetProvider().onUpdate(context, appWidgetManager, new int[]{targetAppWidgetId});
        SphereWidgetProvider.updateAllWidgets(context);

        Intent resultValue = new Intent();
        resultValue.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, targetAppWidgetId);
        if (getActivity() != null) {
            getActivity().setResult(android.app.Activity.RESULT_OK, resultValue);
            getActivity().finish();
        }
    }

    private void confirmDelete(@NonNull String widgetName) {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.dialog_delete_confirm, widgetName))
                .setMessage(R.string.dialog_delete_confirm_msg)
                .setPositiveButton(R.string.btn_delete_widget, (dialog, which) -> {
                    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
                    List<WidgetStore.Widget> freshWidgets = WidgetStore.load(prefs);
                    WidgetStore.delete(freshWidgets, widgetName);
                    WidgetStore.save(prefs, freshWidgets);
                    dev.hakkan.golgollauncher.SphereWidgetProvider.updateAllWidgets(requireContext());

                    android.widget.Toast.makeText(requireContext(),
                             R.string.toast_widget_deleted,
                             android.widget.Toast.LENGTH_SHORT).show();

                    reloadWidgets();
                })
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    private final class WidgetAdapter
            extends RecyclerView.Adapter<WidgetAdapter.VH> {

        private final List<WidgetStore.Widget> items = new ArrayList<>();

        void setWidgets(@NonNull List<WidgetStore.Widget> widgets) {
            items.clear();
            items.addAll(widgets);
            notifyDataSetChanged();
        }

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.row_widget, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            WidgetStore.Widget widget = items.get(position);

            int[] surfaces = {
                    com.google.android.material.R.attr.colorPrimaryContainer,
                    com.google.android.material.R.attr.colorSecondaryContainer,
                    com.google.android.material.R.attr.colorTertiaryContainer
            };
            int[] labels = {
                    com.google.android.material.R.attr.colorOnPrimaryContainer,
                    com.google.android.material.R.attr.colorOnSecondaryContainer,
                    com.google.android.material.R.attr.colorOnTertiaryContainer
            };
            int palette = Math.floorMod(widget.name.hashCode(), surfaces.length);
            ((MaterialCardView) holder.itemView).setCardBackgroundColor(
                    MaterialColors.getColor(holder.itemView, surfaces[palette]));
            int labelColor = MaterialColors.getColor(holder.itemView, labels[palette]);
            holder.name.setTextColor(labelColor);
            holder.count.setTextColor(labelColor);
            CollectionIcons.populate(holder.icons, widget.packages, 4, false);

            holder.name.setText(widget.name);
            holder.count.setText(getString(R.string.group_member_count,
                    widget.packages.size()));

            holder.itemView.setOnClickListener(v -> {
                if (targetAppWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    new com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                            .setTitle(widget.name)
                            .setMessage("Place this collection on your home screen?")
                            .setPositiveButton("Select", (dialog, which) -> {
                                selectWidgetForPlacement(widget.name);
                            })
                            .setNeutralButton("Edit collection", (dialog, which) -> {
                                navigateToEdit(widget.name);
                            })
                            .setNegativeButton(R.string.btn_cancel, null)
                            .show();
                } else {
                    navigateToEdit(widget.name);
                }
            });
            holder.menu.setVisibility(targetAppWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID
                    ? View.VISIBLE : View.GONE);
            holder.menu.setOnClickListener(v -> {
                androidx.appcompat.widget.PopupMenu menu =
                        new androidx.appcompat.widget.PopupMenu(requireContext(), v);
                menu.getMenu().add(R.string.collection_edit)
                        .setOnMenuItemClickListener(item -> {
                            navigateToEdit(widget.name);
                            return true;
                        });
                menu.getMenu().add(R.string.btn_delete_widget)
                        .setOnMenuItemClickListener(item -> {
                            confirmDelete(widget.name);
                            return true;
                        });
                menu.show();
            });
        }

        @Override
        public int getItemCount() {
            return items.size();
        }

        final class VH extends RecyclerView.ViewHolder {
            final android.widget.GridLayout icons;
            final TextView name;
            final TextView count;
            final View menu;

            VH(@NonNull View itemView) {
                super(itemView);
                icons = itemView.findViewById(R.id.collection_icons);
                name = itemView.findViewById(R.id.widget_name);
                count = itemView.findViewById(R.id.widget_count);
                menu = itemView.findViewById(R.id.collection_menu);
            }
        }
    }
}
