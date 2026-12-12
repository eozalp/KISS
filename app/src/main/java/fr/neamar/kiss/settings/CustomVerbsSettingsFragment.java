package fr.neamar.kiss.settings;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.text.Editable;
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
import java.util.List;
import java.util.Locale;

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
            {"Web", "https://duckduckgo.com/?q={q}"}
    };

    private static final String[] PLACEHOLDERS = new String[]{"{q}", "{raw}", "{1}", "{2}"};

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

    @NonNull
    private String buildVerbSummary(@NonNull Context context, @NonNull CustomVerb verb) {
        String modeLabel = getModeLabel(context, verb.mode);
        if (verb.mode == CustomVerb.Mode.URI_TEMPLATE && !verb.template.isEmpty()) {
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
        LinearLayout uriSection = view.findViewById(R.id.verb_uri_section);
        ChipGroup presetsContainer = view.findViewById(R.id.verb_presets_container);
        EditText templateInput = view.findViewById(R.id.verb_template_input);
        ChipGroup placeholdersContainer = view.findViewById(R.id.verb_placeholders_container);
        Button pickAppButton = view.findViewById(R.id.verb_pick_app_button);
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

        if (existing != null) {
            triggerInput.setText(existing.trigger);
            labelInput.setText(existing.label);
            templateInput.setText(existing.template);
            for (int i = 0; i < modes.length; i++) {
                if (modes[i] == existing.mode) {
                    modeSpinner.setSelection(i);
                    break;
                }
            }
        } else {
            modeSpinner.setSelection(0); // SEND_TEXT default for instant tap-to-pick
        }

        Runnable updateStatus = () -> {
            CustomVerb.Mode currentMode = modes[modeSpinner.getSelectedItemPosition()];
            uriSection.setVisibility(currentMode == CustomVerb.Mode.URI_TEMPLATE ? View.VISIBLE : View.GONE);

            if (selectedPkg[0] != null) {
                pickAppButton.setText(resolveAppLabel(context, selectedPkg[0]));
            } else {
                pickAppButton.setText(R.string.verb_builder_any_app);
            }

            CustomVerb draft = new CustomVerb(
                    triggerInput.getText().toString().isEmpty() ? "test" : triggerInput.getText().toString(),
                    labelInput.getText().toString(),
                    currentMode,
                    templateInput.getText().toString(),
                    selectedPkg[0],
                    selectedAct[0]
            );
            Intent probeIntent = VerbIntentBuilder.buildIntent(draft, "hello");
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
                selectedPkg[0] = null;
                selectedAct[0] = null;
                updateStatus.run();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        templateInput.addTextChangedListener(new TextWatcher() {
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
        });

        // Tap-to-pick from apps that ACTUALLY accept this intent on the user's phone
        pickAppButton.setOnClickListener(v -> {
            CustomVerb.Mode currentMode = modes[modeSpinner.getSelectedItemPosition()];
            List<ResolveInfo> handlers = VerbIntentBuilder.queryHandlersForMode(
                    context, currentMode, templateInput.getText().toString());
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

        testButton.setOnClickListener(v -> {
            CustomVerb.Mode currentMode = modes[modeSpinner.getSelectedItemPosition()];
            CustomVerb draft = new CustomVerb(
                    "test",
                    labelInput.getText().toString(),
                    currentMode,
                    templateInput.getText().toString(),
                    selectedPkg[0],
                    selectedAct[0]
            );
            Intent testIntent = VerbIntentBuilder.buildIntent(draft, "hello");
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
                    String lbl = labelInput.getText().toString().trim();
                    CustomVerb saved = new CustomVerb(rawTrigger, lbl, currentMode, tmpl, selectedPkg[0], selectedAct[0]);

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
