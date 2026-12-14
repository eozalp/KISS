package fr.neamar.kiss.settings;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.ActionBar;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import fr.neamar.kiss.R;
import fr.neamar.kiss.UIColors;
import fr.neamar.kiss.command.ActionGardenCatalog;
import fr.neamar.kiss.command.ActionGardenCatalog.Category;
import fr.neamar.kiss.command.ActionGardenCatalog.GardenItem;
import fr.neamar.kiss.command.CustomVerb;
import fr.neamar.kiss.command.CustomVerbsStore;
import fr.neamar.kiss.command.VerbIntentBuilder;
import fr.neamar.kiss.forwarder.InterfaceTweaks;

public class ActionGardenActivity extends AppCompatActivity {
    private static final int MENU_ADD_CUSTOM_LINK = 101;
    private static final int MENU_COMPOSE_MACRO = 102;
    private static final String FILTER_ALL = "ALL";
    private static final String FILTER_ACTIVE = "ACTIVE";

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private List<GardenItem> allItems = new ArrayList<>();
    private final List<GardenItem> visibleItems = new ArrayList<>();
    private String currentFilter = FILTER_ALL;
    private String currentQuery = "";

    private MaterialToolbar toolbar;
    private View loadingView;
    private TextView emptyView;
    private RecyclerView recyclerView;
    private GardenAdapter adapter;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(this);
        InterfaceTweaks.applySettingsTheme(this, prefs);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_action_garden);

        toolbar = findViewById(R.id.garden_toolbar);
        int textColor = ContextCompat.getColor(this, R.color.settings_toolbar_text);
        toolbar.setTitleTextColor(textColor);
        toolbar.setSubtitleTextColor(ContextCompat.getColor(this, R.color.theme_solid_text_color_secondary));
        setSupportActionBar(toolbar);
        InterfaceTweaks.applySystemBarInsets(findViewById(R.id.garden_root), toolbar);

        ActionBar actionBar = getSupportActionBar();
        if (actionBar != null) {
            actionBar.setDisplayHomeAsUpEnabled(true);
            actionBar.setHomeButtonEnabled(true);
        }
        Drawable navIcon = toolbar.getNavigationIcon();
        if (navIcon != null) {
            navIcon.mutate().setTint(textColor);
        }

        loadingView = findViewById(R.id.garden_loading);
        emptyView = findViewById(R.id.garden_empty);
        recyclerView = findViewById(R.id.garden_recycler);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));
        adapter = new GardenAdapter();
        recyclerView.setAdapter(adapter);

        setupCategoryChips();
        setupSearchInput();
        loadGardenAsync();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuItem composeMacro = menu.add(Menu.NONE, MENU_COMPOSE_MACRO, Menu.NONE, R.string.garden_compose_macro);
        composeMacro.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
        MenuItem customLink = menu.add(Menu.NONE, MENU_ADD_CUSTOM_LINK, Menu.NONE, R.string.garden_custom_link);
        customLink.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            finish();
            return true;
        }
        if (item.getItemId() == MENU_COMPOSE_MACRO) {
            showMacroComposerDialog();
            return true;
        }
        if (item.getItemId() == MENU_ADD_CUSTOM_LINK) {
            showSimpleCustomLinkDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void showMacroComposerDialog() {
        final String[][] stepCatalog = new String[][]{
                {VerbIntentBuilder.MACRO_PAUSE_MEDIA, "Pause playing media"},
                {VerbIntentBuilder.MACRO_MUTE_MEDIA, "Mute / Unmute media"},
                {VerbIntentBuilder.MACRO_SILENT_RINGER, "Silent ringer"},
                {VerbIntentBuilder.MACRO_VIBRATE_RINGER, "Vibrate ringer"},
                {VerbIntentBuilder.MACRO_NORMAL_RINGER, "Normal ringer"},
                {VerbIntentBuilder.MACRO_TOGGLE_DND, "Toggle Do Not Disturb"},
                {VerbIntentBuilder.MACRO_BRIGHT_LOW, "Dim brightness (15%)"},
                {VerbIntentBuilder.MACRO_BRIGHT_HIGH, "Max brightness (100%)"},
                {VerbIntentBuilder.MACRO_BRIGHT_AUTO, "Auto brightness"},
                {VerbIntentBuilder.MACRO_AWAKE_TOGGLE, "Keep screen awake (10m)"},
                {VerbIntentBuilder.MACRO_SAVE_CLIPBOARD_TO_NOTE, "Save clipboard to .i notes"},
                {VerbIntentBuilder.MACRO_CLEAR_CLIPBOARD, "Clear clipboard"},
                {VerbIntentBuilder.MACRO_DISMISS_NOTIFICATIONS, "Dismiss all notifications"}
        };
        String[] labels = new String[stepCatalog.length];
        boolean[] checked = new boolean[stepCatalog.length];
        for (int i = 0; i < stepCatalog.length; i++) {
            labels[i] = stepCatalog[i][1];
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.garden_macro_composer_title)
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    StringBuilder steps = new StringBuilder();
                    for (int i = 0; i < checked.length; i++) {
                        if (checked[i]) {
                            if (steps.length() > 0) steps.append(",");
                            steps.append(stepCatalog[i][0]);
                        }
                    }
                    if (steps.length() == 0) {
                        Toast.makeText(this, R.string.garden_macro_pick_one, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    promptMacroNameAndTrigger(steps.toString());
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void promptMacroNameAndTrigger(@NonNull String macroSteps) {
        int pad = Math.round(20 * getResources().getDisplayMetrics().density);
        android.widget.LinearLayout box = new android.widget.LinearLayout(this);
        box.setOrientation(android.widget.LinearLayout.VERTICAL);
        box.setPadding(pad, pad / 2, pad, 0);

        android.widget.EditText nameInput = new android.widget.EditText(this);
        nameInput.setHint(R.string.garden_macro_name_hint);
        nameInput.setSingleLine(true);

        android.widget.EditText triggerInput = new android.widget.EditText(this);
        triggerInput.setHint(R.string.garden_macro_trigger_hint);
        triggerInput.setSingleLine(true);

        box.addView(nameInput);
        box.addView(triggerInput);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.garden_macro_name_title)
                .setView(box)
                .setPositiveButton(R.string.garden_macro_save, (d, w) -> {
                    String label = nameInput.getText().toString().trim();
                    String rawTrig = triggerInput.getText().toString().trim().toLowerCase(Locale.ROOT);
                    if (rawTrig.startsWith(".")) {
                        rawTrig = rawTrig.substring(1);
                    }
                    String trigger = rawTrig.replaceAll("[^a-z0-9]", "");
                    if (trigger.isEmpty() || CustomVerbsStore.isReservedTrigger(trigger)) {
                        Toast.makeText(this, R.string.garden_macro_invalid_trigger, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (label.isEmpty()) {
                        label = "." + trigger + " macro";
                    }
                    CustomVerb verb = new CustomVerb(trigger, label, CustomVerb.Mode.MACRO, "",
                            null, null, "", "", "", macroSteps);
                    List<CustomVerb> updated = new ArrayList<>(CustomVerbsStore.load(this));
                    updated.removeIf(v -> v.trigger.equalsIgnoreCase(trigger));
                    updated.add(verb);
                    CustomVerbsStore.save(this, updated);
                    Toast.makeText(this, getString(R.string.garden_macro_created, trigger), Toast.LENGTH_SHORT).show();
                    loadGardenAsync();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void setupCategoryChips() {
        ChipGroup chipGroup = findViewById(R.id.garden_category_chips);
        String[][] tabs = new String[][]{
                {FILTER_ALL, getString(R.string.garden_cat_all)},
                {FILTER_ACTIVE, getString(R.string.garden_cat_active)},
                {Category.SYSTEM.name(), getString(R.string.garden_cat_system)},
                {Category.APP_SHORTCUTS.name(), getString(R.string.garden_cat_shortcuts)},
                {Category.DEEP_SCREENS.name(), getString(R.string.garden_cat_deep_screens)},
                {Category.MEDIA_PLAY.name(), getString(R.string.garden_cat_media_play)},
                {Category.MACROS.name(), getString(R.string.garden_cat_macros)},
                {Category.EVERYDAY.name(), getString(R.string.garden_cat_everyday)},
                {Category.SEND_TO_APP.name(), getString(R.string.garden_cat_send)},
                {Category.TEXT_TOOLS.name(), getString(R.string.garden_cat_text)},
                {Category.SEARCH_IN_APP.name(), getString(R.string.garden_cat_search)}
        };

        for (int i = 0; i < tabs.length; i++) {
            final String filterKey = tabs[i][0];
            Chip chip = new Chip(this);
            chip.setId(View.generateViewId());
            chip.setText(tabs[i][1]);
            chip.setCheckable(true);
            if (i == 0) {
                chip.setChecked(true);
            }
            chip.setOnClickListener(v -> {
                currentFilter = filterKey;
                applyFilters();
            });
            chipGroup.addView(chip);
        }
    }

    private void setupSearchInput() {
        TextInputEditText searchInput = findViewById(R.id.garden_search_input);
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                currentQuery = s == null ? "" : s.toString().trim().toLowerCase(Locale.ROOT);
                applyFilters();
            }
        });
    }

    private void loadGardenAsync() {
        loadingView.setVisibility(View.VISIBLE);
        emptyView.setVisibility(View.GONE);
        executor.execute(() -> {
            List<GardenItem> discovered = ActionGardenCatalog.discoverAll(getApplicationContext());
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                allItems = discovered;
                loadingView.setVisibility(View.GONE);
                applyFilters();
            });
        });
    }

    private void applyFilters() {
        visibleItems.clear();
        String[] tokens = currentQuery.isEmpty() ? new String[0] : currentQuery.split("\\s+");

        for (GardenItem item : allItems) {
            if (!matchesCategory(item)) {
                continue;
            }
            if (tokens.length > 0 && !matchesTokens(item, tokens)) {
                continue;
            }
            visibleItems.add(item);
        }

        // Float active items to the top when browsing All
        if (FILTER_ALL.equals(currentFilter) && currentQuery.isEmpty()) {
            visibleItems.sort((a, b) -> Boolean.compare(!a.isActive(), !b.isActive()));
        }

        adapter.notifyDataSetChanged();
        int activeCount = 0;
        for (GardenItem item : allItems) {
            if (item.isActive()) {
                activeCount++;
            }
        }
        if (toolbar != null && !allItems.isEmpty()) {
            toolbar.setSubtitle(getString(R.string.garden_stats_subtitle, allItems.size(), activeCount));
        }
        emptyView.setVisibility(visibleItems.isEmpty() && loadingView.getVisibility() != View.VISIBLE
                ? View.VISIBLE : View.GONE);
    }

    private boolean matchesCategory(@NonNull GardenItem item) {
        if (FILTER_ALL.equals(currentFilter)) {
            return true;
        }
        if (FILTER_ACTIVE.equals(currentFilter)) {
            return item.isActive();
        }
        return item.category.name().equals(currentFilter);
    }

    private boolean matchesTokens(@NonNull GardenItem item, @NonNull String[] tokens) {
        String haystack = (item.title + " " + item.description + " " + item.getDisplayTrigger()).toLowerCase(Locale.ROOT);
        for (String token : tokens) {
            if (!token.isEmpty() && !haystack.contains(token)) {
                return false;
            }
        }
        return true;
    }

    private void showActivateDialog(@NonNull GardenItem item) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_garden_activate, null);
        TextView descView = view.findViewById(R.id.activate_description);
        TextInputEditText triggerInput = view.findViewById(R.id.activate_trigger_input);
        TextView previewView = view.findViewById(R.id.activate_preview);
        MaterialButton tryButton = view.findViewById(R.id.activate_try_button);

        descView.setText(item.description);
        String initialTrigger = item.getDisplayTrigger();
        triggerInput.setText(initialTrigger);
        triggerInput.setSelection(initialTrigger.length());

        Runnable updatePreview = () -> {
            String t = triggerInput.getText() == null ? "" : triggerInput.getText().toString().trim().toLowerCase(Locale.ROOT);
            if (t.isEmpty()) {
                t = initialTrigger;
            }
            boolean noArgsNeeded = item.templateVerb.mode == CustomVerb.Mode.MACRO
                    || item.templateVerb.mode == CustomVerb.Mode.SYSTEM_NERVE
                    || item.templateVerb.mode == CustomVerb.Mode.APP_SHORTCUT
                    || item.templateVerb.mode == CustomVerb.Mode.CUSTOM_INTENT;
            if (noArgsNeeded) {
                previewView.setText(getString(R.string.garden_preview_macro, "." + t));
            } else {
                previewView.setText(getString(R.string.garden_preview_query, "." + t + " hello"));
            }
        };
        updatePreview.run();

        triggerInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updatePreview.run();
            }
        });

        tryButton.setOnClickListener(v -> {
            if (item.templateVerb.mode == CustomVerb.Mode.MACRO) {
                int count = VerbIntentBuilder.executeMacro(this, item.templateVerb, "hello");
                Toast.makeText(this, getString(R.string.verb_macro_ran, item.title, count), Toast.LENGTH_SHORT).show();
                return;
            }
            if (item.templateVerb.mode == CustomVerb.Mode.SYSTEM_NERVE) {
                fr.neamar.kiss.command.SystemNerves.executeNerve(this, item.templateVerb.template);
                return;
            }
            if (item.templateVerb.mode == CustomVerb.Mode.APP_SHORTCUT && item.templateVerb.targetPackage != null) {
                fr.neamar.kiss.command.SystemNerves.launchAppShortcut(this, item.templateVerb.targetPackage, item.templateVerb.template);
                return;
            }
            Intent testIntent = VerbIntentBuilder.buildIntent(item.templateVerb, "hello", "hello");
            if (testIntent == null) {
                Toast.makeText(this, R.string.verb_no_handler, Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                startActivity(testIntent);
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(this, R.string.verb_no_handler, Toast.LENGTH_SHORT).show();
            }
        });

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle(item.title)
                .setView(view)
                .setPositiveButton(item.isActive() ? R.string.garden_save : R.string.garden_enable, (d, which) -> {
                    String raw = triggerInput.getText() == null ? "" : triggerInput.getText().toString().trim().toLowerCase(Locale.ROOT);
                    if (raw.startsWith(".")) {
                        raw = raw.substring(1);
                    }
                    if (raw.isEmpty() || !raw.matches("[a-z][a-z0-9_-]*")) {
                        Toast.makeText(this, R.string.verb_builder_invalid_trigger, Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (CustomVerbsStore.isReservedTrigger(raw)) {
                        Toast.makeText(this, R.string.verb_builder_reserved_trigger, Toast.LENGTH_LONG).show();
                        return;
                    }
                    CustomVerb src = item.templateVerb;
                    CustomVerb saved = new CustomVerb(
                            raw, item.title, src.mode, src.template,
                            src.targetPackage, src.targetActivity,
                            src.customAction, src.mimeType, src.extrasSpec, src.macroSteps
                    );
                    saveOrReplaceVerb(item.activeVerb, saved);
                    item.activeVerb = saved;
                    Toast.makeText(this, getString(R.string.garden_enabled_toast, "." + raw), Toast.LENGTH_SHORT).show();
                    applyFilters();
                })
                .setNegativeButton(android.R.string.cancel, null);

        if (item.isActive()) {
            builder.setNeutralButton(R.string.garden_disable, (d, which) -> {
                removeVerb(item.activeVerb);
                item.activeVerb = null;
                Toast.makeText(this, R.string.garden_disabled_toast, Toast.LENGTH_SHORT).show();
                applyFilters();
            });
        }

        builder.show();
    }

    private void showSimpleCustomLinkDialog() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_garden_activate, null);
        TextView descView = view.findViewById(R.id.activate_description);
        TextInputEditText triggerInput = view.findViewById(R.id.activate_trigger_input);
        TextView previewView = view.findViewById(R.id.activate_preview);
        MaterialButton tryButton = view.findViewById(R.id.activate_try_button);

        descView.setText(R.string.garden_custom_link_desc);
        triggerInput.setHint("e.g. wiki");
        previewView.setVisibility(View.GONE);
        tryButton.setVisibility(View.GONE);

        com.google.android.material.textfield.TextInputLayout urlLayout =
                new com.google.android.material.textfield.TextInputLayout(this);
        urlLayout.setHint(getString(R.string.garden_custom_link_url_hint));
        TextInputEditText urlInput = new TextInputEditText(this);
        urlInput.setText("https://");
        urlLayout.addView(urlInput);
        ((ViewGroup) view).addView(urlLayout);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.garden_custom_link)
                .setView(view)
                .setPositiveButton(R.string.garden_enable, (d, which) -> {
                    String trig = triggerInput.getText() == null ? "" : triggerInput.getText().toString().trim().toLowerCase(Locale.ROOT);
                    String url = urlInput.getText() == null ? "" : urlInput.getText().toString().trim();
                    if (trig.isEmpty() || !trig.matches("[a-z][a-z0-9_-]*") || CustomVerbsStore.isReservedTrigger(trig)) {
                        Toast.makeText(this, R.string.verb_builder_invalid_trigger, Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (url.isEmpty() || url.equals("https://")) {
                        Toast.makeText(this, R.string.verb_builder_empty_template, Toast.LENGTH_LONG).show();
                        return;
                    }
                    CustomVerb saved = new CustomVerb(trig, "." + trig, CustomVerb.Mode.URI_TEMPLATE, url, null, null);
                    saveOrReplaceVerb(null, saved);
                    loadGardenAsync();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void saveOrReplaceVerb(@Nullable CustomVerb previous, @NonNull CustomVerb next) {
        List<CustomVerb> verbs = CustomVerbsStore.load(this);
        verbs.removeIf(v -> v.trigger.equals(next.trigger) || (previous != null && v.trigger.equals(previous.trigger)));
        verbs.add(next);
        CustomVerbsStore.save(this, verbs);
    }

    private void removeVerb(@Nullable CustomVerb target) {
        if (target == null) {
            return;
        }
        List<CustomVerb> verbs = CustomVerbsStore.load(this);
        verbs.removeIf(v -> v.trigger.equals(target.trigger));
        CustomVerbsStore.save(this, verbs);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        executor.shutdownNow();
    }

    private class GardenAdapter extends RecyclerView.Adapter<GardenAdapter.ViewHolder> {
        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_garden_action, parent, false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            GardenItem item = visibleItems.get(position);
            holder.title.setText(item.title);
            holder.desc.setText(item.description);

            Drawable icon = null;
            if (item.iconPackage != null) {
                try {
                    icon = getPackageManager().getApplicationIcon(item.iconPackage);
                } catch (PackageManager.NameNotFoundException ignored) {
                    // fallback below
                }
            }
            if (icon != null) {
                holder.icon.clearColorFilter();
                holder.icon.setImageDrawable(icon);
            } else {
                Drawable fallback = ContextCompat.getDrawable(ActionGardenActivity.this, item.fallbackIconRes);
                if (fallback != null) {
                    fallback = fallback.mutate();
                    fallback.setColorFilter(UIColors.getPrimaryColor(ActionGardenActivity.this), PorterDuff.Mode.SRC_IN);
                    holder.icon.setImageDrawable(fallback);
                }
            }

            int primary = UIColors.getPrimaryColor(ActionGardenActivity.this);
            GradientDrawable badgeBg = new GradientDrawable();
            badgeBg.setCornerRadius(40f);
            if (item.isActive()) {
                holder.badge.setText("." + item.getDisplayTrigger());
                badgeBg.setColor(primary);
                holder.badge.setTextColor(ColorUtils.calculateLuminance(primary) > 0.5 ? Color.BLACK : Color.WHITE);
            } else {
                holder.badge.setText(R.string.garden_add_pill);
                badgeBg.setColor(ColorUtils.setAlphaComponent(primary, 32));
                holder.badge.setTextColor(primary);
            }
            holder.badge.setBackground(badgeBg);

            holder.itemView.setOnClickListener(v -> showActivateDialog(item));
        }

        @Override
        public int getItemCount() {
            return visibleItems.size();
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            final ImageView icon;
            final TextView title;
            final TextView desc;
            final TextView badge;

            ViewHolder(@NonNull View itemView) {
                super(itemView);
                icon = itemView.findViewById(R.id.garden_item_icon);
                title = itemView.findViewById(R.id.garden_item_title);
                desc = itemView.findViewById(R.id.garden_item_desc);
                badge = itemView.findViewById(R.id.garden_item_badge);
            }
        }
    }
}
