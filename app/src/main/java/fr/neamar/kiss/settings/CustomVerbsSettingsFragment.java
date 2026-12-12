package fr.neamar.kiss.settings;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceScreen;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.CustomVerb;
import fr.neamar.kiss.command.CustomVerbsStore;
import fr.neamar.kiss.command.VerbIntentBuilder;

public class CustomVerbsSettingsFragment extends BaseSettingsFragment {
    private static final String[][] URI_PRESETS = new String[][]{
            {"Maps", "geo:0,0?q={q}"},
            {"SMS", "smsto:{1}?body={2}"},
            {"Email", "mailto:{1}?subject={2}"},
            {"Call", "tel:{q}"},
            {"YouTube", "https://www.youtube.com/results?search_query={q}"}
    };

    private static final String[] PLACEHOLDERS = new String[]{"{q}", "{raw}", "{1}", "{2}", "{clip}"};

    private static final String[][] MACRO_STEP_OPTIONS = new String[][]{
            {VerbIntentBuilder.MACRO_CLEAR_CLIPBOARD, "Clear clipboard"},
            {VerbIntentBuilder.MACRO_DISMISS_NOTIFICATIONS, "Dismiss notifications"},
            {VerbIntentBuilder.MACRO_PAUSE_MEDIA, "Pause media"},
            {VerbIntentBuilder.MACRO_SAVE_CLIPBOARD_TO_NOTE, "Save clipboard to .i notes"},
            {VerbIntentBuilder.MACRO_SAVE_QUERY_TO_NOTE, "Save query to .i notes"}
    };

    private static final List<CustomVerb> STARTER_GALLERY = Arrays.asList(
            new CustomVerb("map", "Open in Maps", CustomVerb.Mode.URI_TEMPLATE, "geo:0,0?q={q}", null, null),
            new CustomVerb("save", "Save Clipboard to Notes", CustomVerb.Mode.MACRO, "", null, null,
                    "", "", "", VerbIntentBuilder.MACRO_SAVE_CLIPBOARD_TO_NOTE),
            new CustomVerb("clean", "Clean Desk (Clip + Notifs)", CustomVerb.Mode.MACRO, "", null, null,
                    "", "", "", VerbIntentBuilder.MACRO_CLEAR_CLIPBOARD + "," + VerbIntentBuilder.MACRO_DISMISS_NOTIFICATIONS),
            new CustomVerb("focus", "Focus (Pause Media + Clean)", CustomVerb.Mode.MACRO, "", null, null,
                    "", "", "", VerbIntentBuilder.MACRO_PAUSE_MEDIA + "," + VerbIntentBuilder.MACRO_DISMISS_NOTIFICATIONS),
            new CustomVerb("sms", "Send SMS", CustomVerb.Mode.URI_TEMPLATE, "smsto:{1}?body={2}", null, null),
            new CustomVerb("yt", "YouTube Search", CustomVerb.Mode.URI_TEMPLATE, "https://www.youtube.com/results?search_query={q}", null, null)
    );

    @Override
    public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
        rebuildPreferenceScreen();
    }

    private void rebuildPreferenceScreen() {
        Context context = requireContext();
        PreferenceScreen screen = getPreferenceManager().createPreferenceScreen(context);
        screen.setTitle(R.string.custom_verbs_title);

        Preference addPref = new Preference(context);
        addPref.setTitle(R.string.verb_builder_add);
        addPref.setSummary(R.string.verb_builder_add_summary);
        addPref.setOnPreferenceClickListener(preference -> {
            showVerbBuilderDialog(null, -1);
            return true;
        });
        screen.addPreference(addPref);

        Preference galleryPref = new Preference(context);
        galleryPref.setTitle(R.string.verb_gallery_title);
        galleryPref.setSummary(R.string.verb_gallery_summary);
        galleryPref.setOnPreferenceClickListener(preference -> {
            showStarterGalleryDialog();
            return true;
        });
        screen.addPreference(galleryPref);

        PreferenceCategory listCategory = new PreferenceCategory(context);
        listCategory.setTitle(R.string.custom_verbs_list_title);
        screen.addPreference(listCategory);

        List<CustomVerb> verbs = CustomVerbsStore.load(context);
        if (verbs.isEmpty()) {
            Preference emptyPref = new Preference(context);
            emptyPref.setTitle(R.string.custom_verbs_empty);
            emptyPref.setSummary(R.string.custom_verbs_empty_summary);
            emptyPref.setEnabled(false);
            listCategory.addPreference(emptyPref);
        } else {
            for (int i = 0; i < verbs.size(); i++) {
                final CustomVerb verb = verbs.get(i);
                final int index = i;
                Preference itemPref = new Preference(context);
                itemPref.setTitle("." + verb.trigger + " — " + verb.label);
                itemPref.setSummary(buildVerbSummary(context, verb));
                itemPref.setOnPreferenceClickListener(preference -> {
                    showVerbBuilderDialog(verb, index);
                    return true;
                });
                listCategory.addPreference(itemPref);
            }
        }

        setPreferenceScreen(screen);
    }

    private void showStarterGalleryDialog() {
        Context context = requireContext();
        String[] labels = new String[STARTER_GALLERY.size()];
        for (int i = 0; i < STARTER_GALLERY.size(); i++) {
            CustomVerb v = STARTER_GALLERY.get(i);
            labels[i] = "." + v.trigger + " — " + v.label;
        }
        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.verb_gallery_title)
                .setItems(labels, (d, which) -> {
                    CustomVerb starter = STARTER_GALLERY.get(which);
                    List<CustomVerb> verbs = CustomVerbsStore.load(context);
                    boolean replaced = false;
                    for (int i = 0; i < verbs.size(); i++) {
                        if (verbs.get(i).trigger.equals(starter.trigger)) {
                            verbs.set(i, starter);
                            replaced = true;
                            break;
                        }
                    }
                    if (!replaced) {
                        verbs.add(starter);
                    }
                    CustomVerbsStore.save(context, verbs);
                    Toast.makeText(context, context.getString(R.string.verb_gallery_installed, "." + starter.trigger), Toast.LENGTH_SHORT).show();
                    rebuildPreferenceScreen();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @NonNull
    private String buildVerbSummary(@NonNull Context context, @NonNull CustomVerb verb) {
        if (verb.mode == CustomVerb.Mode.MACRO) {
            int count = verb.macroSteps.isEmpty() ? 0 : verb.macroSteps.split(",").length;
            return context.getString(R.string.verb_macro_steps_count, count);
        }
        String modeLabel = getModeLabel(context, verb.mode);
        if ((verb.mode == CustomVerb.Mode.URI_TEMPLATE || verb.mode == CustomVerb.Mode.CUSTOM_INTENT) && !verb.template.isEmpty()) {
            return verb.template + (verb.targetPackage != null ? " (" + verb.targetPackage + ")" : "");
        }
        return modeLabel + (verb.targetPackage != null ? " → " + verb.targetPackage : "");
    }

    @NonNull
    private String getModeLabel(@NonNull Context context, @NonNull CustomVerb.Mode mode) {
        switch (mode) {
            case SEND_TEXT:
                return context.getString(R.string.verb_mode_send_text);
            case PROCESS_TEXT:
                return context.getString(R.string.verb_mode_process_text);
            case SEARCH:
                return context.getString(R.string.verb_mode_search);
            case CUSTOM_INTENT:
                return context.getString(R.string.verb_mode_custom_intent);
            case MACRO:
                return context.getString(R.string.verb_mode_macro);
            case URI_TEMPLATE:
            default:
                return context.getString(R.string.verb_mode_uri);
        }
    }

    private void showVerbBuilderDialog(@Nullable CustomVerb existing, int existingIndex) {
        Context context = requireContext();
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_verb_builder, null);

        EditText triggerInput = view.findViewById(R.id.verb_trigger_input);
        EditText labelInput = view.findViewById(R.id.verb_label_input);
        Spinner modeSpinner = view.findViewById(R.id.verb_mode_spinner);
        LinearLayout macroSection = view.findViewById(R.id.verb_macro_section);
        ChipGroup macroChips = view.findViewById(R.id.verb_macro_chips);
        LinearLayout customIntentSection = view.findViewById(R.id.verb_custom_intent_section);
        EditText actionInput = view.findViewById(R.id.verb_action_input);
        EditText mimeInput = view.findViewById(R.id.verb_mime_input);
        LinearLayout uriSection = view.findViewById(R.id.verb_uri_section);
        ChipGroup presetsContainer = view.findViewById(R.id.verb_presets_container);
        EditText templateInput = view.findViewById(R.id.verb_template_input);
        ChipGroup placeholdersContainer = view.findViewById(R.id.verb_placeholders_container);
        LinearLayout extrasSection = view.findViewById(R.id.verb_extras_section);
        EditText extrasInput = view.findViewById(R.id.verb_extras_input);
        LinearLayout targetSection = view.findViewById(R.id.verb_target_section);
        Button pickAppButton = view.findViewById(R.id.verb_pick_app_button);
        Button browseActivitiesButton = view.findViewById(R.id.verb_browse_activities_button);
        TextView handlerStatus = view.findViewById(R.id.verb_handler_status);
        Button testButton = view.findViewById(R.id.verb_test_button);

        final CustomVerb.Mode[] modes = CustomVerb.Mode.values();
        String[] modeLabels = new String[modes.length];
        for (int i = 0; i < modes.length; i++) {
            modeLabels[i] = getModeLabel(context, modes[i]);
        }
        ArrayAdapter<String> modeAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, modeLabels);
        modeAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        modeSpinner.setAdapter(modeAdapter);

        final String[] selectedPkg = new String[]{existing != null ? existing.targetPackage : null};
        final String[] selectedAct = new String[]{existing != null ? existing.targetActivity : null};
        final Set<String> selectedMacroSteps = new HashSet<>();

        if (existing != null) {
            triggerInput.setText(existing.trigger);
            labelInput.setText(existing.label);
            templateInput.setText(existing.template);
            actionInput.setText(existing.customAction);
            mimeInput.setText(existing.mimeType);
            extrasInput.setText(existing.extrasSpec);
            if (!existing.macroSteps.isEmpty()) {
                for (String step : existing.macroSteps.split(",")) {
                    if (!step.trim().isEmpty()) {
                        selectedMacroSteps.add(step.trim());
                    }
                }
            }
            for (int i = 0; i < modes.length; i++) {
                if (modes[i] == existing.mode) {
                    modeSpinner.setSelection(i);
                    break;
                }
            }
        } else {
            modeSpinner.setSelection(0);
        }

        Runnable updateStatus = () -> {
            CustomVerb.Mode currentMode = modes[modeSpinner.getSelectedItemPosition()];
            boolean isMacro = currentMode == CustomVerb.Mode.MACRO;
            boolean isUriOrCustom = currentMode == CustomVerb.Mode.URI_TEMPLATE || currentMode == CustomVerb.Mode.CUSTOM_INTENT;

            macroSection.setVisibility(isMacro ? View.VISIBLE : View.GONE);
            customIntentSection.setVisibility(currentMode == CustomVerb.Mode.CUSTOM_INTENT ? View.VISIBLE : View.GONE);
            uriSection.setVisibility(isUriOrCustom ? View.VISIBLE : View.GONE);
            extrasSection.setVisibility(isMacro ? View.GONE : View.VISIBLE);
            targetSection.setVisibility(isMacro ? View.GONE : View.VISIBLE);

            if (selectedPkg[0] != null) {
                String label = resolveAppLabel(context, selectedPkg[0]);
                if (selectedAct[0] != null) {
                    String shortAct = selectedAct[0].substring(selectedAct[0].lastIndexOf('.') + 1);
                    pickAppButton.setText(label + " / " + shortAct);
                } else {
                    pickAppButton.setText(label);
                }
            } else {
                pickAppButton.setText(R.string.verb_builder_any_app);
            }

            if (isMacro) {
                handlerStatus.setText(context.getString(R.string.verb_macro_steps_count, selectedMacroSteps.size()));
                return;
            }

            CustomVerb draft = new CustomVerb(
                    triggerInput.getText().toString().isEmpty() ? "test" : triggerInput.getText().toString(),
                    labelInput.getText().toString(),
                    currentMode,
                    templateInput.getText().toString(),
                    selectedPkg[0],
                    selectedAct[0],
                    actionInput.getText().toString(),
                    mimeInput.getText().toString(),
                    extrasInput.getText().toString(),
                    ""
            );
            Intent probeIntent = VerbIntentBuilder.buildIntent(draft, "hello", "clip");
            List<ResolveInfo> handlers = VerbIntentBuilder.queryHandlers(context, probeIntent);
            if (handlers.isEmpty()) {
                handlerStatus.setText(R.string.verb_no_handler);
            } else if (handlers.size() == 1) {
                CharSequence lbl = handlers.get(0).loadLabel(context.getPackageManager());
                handlerStatus.setText(context.getString(R.string.verb_handled_by_one, lbl != null ? lbl : handlers.get(0).activityInfo.packageName));
            } else {
                handlerStatus.setText(context.getString(R.string.verb_handled_by_many, handlers.size()));
            }
        };

        // Macro toggle chips
        for (String[] stepOpt : MACRO_STEP_OPTIONS) {
            Chip chip = new Chip(context);
            chip.setText(stepOpt[1]);
            chip.setCheckable(true);
            chip.setChecked(selectedMacroSteps.contains(stepOpt[0]));
            chip.setOnCheckedChangeListener((buttonView, isChecked) -> {
                if (isChecked) {
                    selectedMacroSteps.add(stepOpt[0]);
                } else {
                    selectedMacroSteps.remove(stepOpt[0]);
                }
                updateStatus.run();
            });
            macroChips.addView(chip);
        }

        // Tap-to-insert URI presets
        for (String[] preset : URI_PRESETS) {
            Chip chip = new Chip(context);
            chip.setText(preset[0]);
            chip.setOnClickListener(v -> {
                templateInput.setText(preset[1]);
                if (labelInput.getText().toString().trim().isEmpty()) {
                    labelInput.setText(preset[0]);
                }
                if (triggerInput.getText().toString().trim().isEmpty()) {
                    triggerInput.setText(preset[0].toLowerCase(Locale.ROOT));
                }
                selectedPkg[0] = null;
                selectedAct[0] = null;
                updateStatus.run();
            });
            presetsContainer.addView(chip);
        }

        // Tap-to-insert placeholder chips
        for (String placeholder : PLACEHOLDERS) {
            Chip chip = new Chip(context);
            chip.setText(placeholder);
            chip.setOnClickListener(v -> {
                int start = Math.max(0, templateInput.getSelectionStart());
                int end = Math.max(0, templateInput.getSelectionEnd());
                templateInput.getText().replace(Math.min(start, end), Math.max(start, end), placeholder);
                updateStatus.run();
            });
            placeholdersContainer.addView(chip);
        }

        modeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View v, int position, long id) {
                updateStatus.run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        TextWatcher liveWatcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                updateStatus.run();
            }
        };
        templateInput.addTextChangedListener(liveWatcher);
        actionInput.addTextChangedListener(liveWatcher);
        mimeInput.addTextChangedListener(liveWatcher);

        pickAppButton.setOnClickListener(v -> {
            CustomVerb.Mode currentMode = modes[modeSpinner.getSelectedItemPosition()];
            CustomVerb probe = new CustomVerb("probe", "probe", currentMode, templateInput.getText().toString(),
                    null, null, actionInput.getText().toString(), mimeInput.getText().toString(), "", "");
            List<ResolveInfo> handlers = VerbIntentBuilder.queryHandlers(context, VerbIntentBuilder.buildIntent(probe, "test", "clip"));
            PackageManager pm = context.getPackageManager();

            List<String> names = new ArrayList<>();
            List<String> pkgs = new ArrayList<>();
            List<String> acts = new ArrayList<>();

            names.add(context.getString(R.string.verb_builder_any_app));
            pkgs.add(null);
            acts.add(null);

            for (ResolveInfo info : handlers) {
                CharSequence lbl = info.loadLabel(pm);
                String name = (lbl != null ? lbl.toString() : info.activityInfo.packageName)
                        + " (" + info.activityInfo.packageName + ")";
                names.add(name);
                pkgs.add(info.activityInfo.packageName);
                acts.add(info.activityInfo.name);
            }

            new MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.verb_builder_pick_app_title)
                    .setItems(names.toArray(new String[0]), (d, which) -> {
                        selectedPkg[0] = pkgs.get(which);
                        selectedAct[0] = acts.get(which);
                        if (which > 0 && labelInput.getText().toString().trim().isEmpty()) {
                            CharSequence lbl = handlers.get(which - 1).loadLabel(pm);
                            if (lbl != null) {
                                labelInput.setText(lbl.toString());
                            }
                        }
                        updateStatus.run();
                    })
                    .show();
        });

        // Browse any installed app's exported activities
        browseActivitiesButton.setOnClickListener(v -> showExportedActivitiesPicker(context, (pkg, act, appLabel) -> {
            selectedPkg[0] = pkg;
            selectedAct[0] = act;
            if (labelInput.getText().toString().trim().isEmpty()) {
                labelInput.setText(appLabel);
            }
            updateStatus.run();
        }));

        testButton.setOnClickListener(v -> {
            CustomVerb.Mode currentMode = modes[modeSpinner.getSelectedItemPosition()];
            CustomVerb draft = new CustomVerb(
                    "test",
                    labelInput.getText().toString(),
                    currentMode,
                    templateInput.getText().toString(),
                    selectedPkg[0],
                    selectedAct[0],
                    actionInput.getText().toString(),
                    mimeInput.getText().toString(),
                    extrasInput.getText().toString(),
                    TextUtils.join(",", selectedMacroSteps)
            );
            if (currentMode == CustomVerb.Mode.MACRO) {
                int count = VerbIntentBuilder.executeMacro(context, draft, "hello");
                Toast.makeText(context, context.getString(R.string.verb_macro_ran, draft.label, count), Toast.LENGTH_SHORT).show();
                return;
            }
            Intent testIntent = VerbIntentBuilder.buildIntent(draft, "hello", "clip");
            if (testIntent == null) {
                Toast.makeText(context, R.string.verb_no_handler, Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                context.startActivity(testIntent);
            } catch (ActivityNotFoundException | SecurityException e) {
                Toast.makeText(context, R.string.verb_no_handler, Toast.LENGTH_SHORT).show();
            }
        });

        updateStatus.run();

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context)
                .setTitle(existing == null ? R.string.verb_builder_add : R.string.verb_builder_edit)
                .setView(view)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    String rawTrigger = triggerInput.getText().toString().trim().toLowerCase(Locale.ROOT);
                    if (rawTrigger.startsWith(".")) {
                        rawTrigger = rawTrigger.substring(1);
                    }
                    if (rawTrigger.isEmpty() || !rawTrigger.matches("[a-z][a-z0-9_-]*")) {
                        Toast.makeText(context, R.string.verb_builder_invalid_trigger, Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (CustomVerbsStore.isReservedTrigger(rawTrigger)) {
                        Toast.makeText(context, R.string.verb_builder_reserved_trigger, Toast.LENGTH_LONG).show();
                        return;
                    }
                    CustomVerb.Mode currentMode = modes[modeSpinner.getSelectedItemPosition()];
                    String tmpl = templateInput.getText().toString().trim();
                    if (currentMode == CustomVerb.Mode.URI_TEMPLATE && tmpl.isEmpty()) {
                        Toast.makeText(context, R.string.verb_builder_empty_template, Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (currentMode == CustomVerb.Mode.MACRO && selectedMacroSteps.isEmpty()) {
                        Toast.makeText(context, R.string.verb_builder_empty_macro, Toast.LENGTH_LONG).show();
                        return;
                    }
                    String lbl = labelInput.getText().toString().trim();
                    CustomVerb saved = new CustomVerb(
                            rawTrigger, lbl, currentMode, tmpl,
                            selectedPkg[0], selectedAct[0],
                            actionInput.getText().toString(),
                            mimeInput.getText().toString(),
                            extrasInput.getText().toString(),
                            TextUtils.join(",", selectedMacroSteps)
                    );

                    List<CustomVerb> verbs = CustomVerbsStore.load(context);
                    if (existingIndex >= 0 && existingIndex < verbs.size()) {
                        verbs.set(existingIndex, saved);
                    } else {
                        verbs.add(saved);
                    }
                    CustomVerbsStore.save(context, verbs);
                    rebuildPreferenceScreen();
                })
                .setNegativeButton(android.R.string.cancel, null);

        if (existing != null && existingIndex >= 0) {
            builder.setNeutralButton(R.string.verb_builder_delete, (d, which) -> {
                List<CustomVerb> verbs = CustomVerbsStore.load(context);
                if (existingIndex < verbs.size()) {
                    verbs.remove(existingIndex);
                    CustomVerbsStore.save(context, verbs);
                    rebuildPreferenceScreen();
                }
            });
        }

        builder.show();
    }

    private interface ActivityPickedCallback {
        void onPicked(@NonNull String packageName, @NonNull String activityName, @NonNull String appLabel);
    }

    private void showExportedActivitiesPicker(@NonNull Context context, @NonNull ActivityPickedCallback callback) {
        PackageManager pm = context.getPackageManager();
        List<ApplicationInfo> apps = pm.getInstalledApplications(0);
        apps.sort(Comparator.comparing(a -> {
            CharSequence l = pm.getApplicationLabel(a);
            return l != null ? l.toString().toLowerCase(Locale.ROOT) : a.packageName;
        }));

        String[] appNames = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            CharSequence l = pm.getApplicationLabel(apps.get(i));
            appNames[i] = (l != null ? l.toString() : apps.get(i).packageName);
        }

        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.verb_builder_pick_app_title)
                .setItems(appNames, (d, which) -> {
                    ApplicationInfo app = apps.get(which);
                    String appLabel = appNames[which];
                    try {
                        PackageInfo pkgInfo = pm.getPackageInfo(app.packageName, PackageManager.GET_ACTIVITIES);
                        List<String> exportedNames = new ArrayList<>();
                        List<String> shortNames = new ArrayList<>();
                        if (pkgInfo.activities != null) {
                            for (ActivityInfo ai : pkgInfo.activities) {
                                if (ai.exported && ai.enabled) {
                                    exportedNames.add(ai.name);
                                    int dot = ai.name.lastIndexOf('.');
                                    shortNames.add(dot >= 0 ? ai.name.substring(dot + 1) : ai.name);
                                }
                            }
                        }
                        if (exportedNames.isEmpty()) {
                            Toast.makeText(context, R.string.verb_no_exported_activities, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        new MaterialAlertDialogBuilder(context)
                                .setTitle(appLabel)
                                .setItems(shortNames.toArray(new String[0]), (d2, actIdx) ->
                                        callback.onPicked(app.packageName, exportedNames.get(actIdx), appLabel))
                                .show();
                    } catch (PackageManager.NameNotFoundException e) {
                        Toast.makeText(context, R.string.verb_no_exported_activities, Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    @NonNull
    private static String resolveAppLabel(@NonNull Context context, @NonNull String packageName) {
        try {
            PackageManager pm = context.getPackageManager();
            CharSequence label = pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0));
            return label != null ? label.toString() : packageName;
        } catch (PackageManager.NameNotFoundException e) {
            return packageName;
        }
    }
}
