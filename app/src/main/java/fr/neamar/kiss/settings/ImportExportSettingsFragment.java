package fr.neamar.kiss.settings;

import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.Preference;
import androidx.preference.PreferenceManager;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

import fr.neamar.kiss.R;
import fr.neamar.kiss.SettingsActivity;
import fr.neamar.kiss.preference.ExportSettingsPreference;
import fr.neamar.kiss.preference.ImportSettingsPreference;

public class ImportExportSettingsFragment extends BaseSettingsFragment {
    private ActivityResultLauncher<String> exportFileLauncher;
    private ActivityResultLauncher<String[]> importFileLauncher;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        exportFileLauncher = registerForActivityResult(
                new ActivityResultContracts.CreateDocument("application/json"),
                this::writeBackupFile);
        importFileLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocument(),
                this::readBackupFile);
    }

    @Override
    public void onCreatePreferences(@Nullable Bundle savedInstanceState, @Nullable String rootKey) {
        setPreferencesFromResource(R.xml.preferences_import_export, rootKey);

        Preference exportFile = findPreference("export-backup-file");
        if (exportFile != null) {
            exportFile.setOnPreferenceClickListener(p -> {
                exportFileLauncher.launch("kiss-extended-backup.json");
                return true;
            });
        }
        Preference importFile = findPreference("import-backup-file");
        if (importFile != null) {
            importFile.setOnPreferenceClickListener(p -> {
                importFileLauncher.launch(new String[]{"application/json", "*/*"});
                return true;
            });
        }

        setOnDialogClosedListener("export-settings", (pref, positiveResult) ->
                new ExportSettingsPreference().onDialogClosed(getContext(), positiveResult));
        setOnDialogClosedListener("import-settings", (pref, positiveResult) -> {
            new ImportSettingsPreference().onDialogClosed(getContext(), positiveResult);
            if (positiveResult) {
                ((SettingsActivity) requireActivity()).requireRestart(true);
            }
        });
    }

    private void writeBackupFile(@Nullable Uri uri) {
        if (uri == null || getContext() == null) return;
        try {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(getContext());
            JSONObject root = new JSONObject();
            root.put("format", "kiss-extended-backup-v1");
            JSONObject entries = new JSONObject();
            for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
                Object val = e.getValue();
                if (val == null) continue;
                JSONObject item = new JSONObject();
                if (val instanceof Boolean) {
                    item.put("t", "b");
                    item.put("v", val);
                } else if (val instanceof Integer) {
                    item.put("t", "i");
                    item.put("v", val);
                } else if (val instanceof Long) {
                    item.put("t", "l");
                    item.put("v", val);
                } else if (val instanceof Float) {
                    item.put("t", "f");
                    item.put("v", ((Float) val).doubleValue());
                } else if (val instanceof String) {
                    item.put("t", "s");
                    item.put("v", val);
                } else if (val instanceof Set) {
                    item.put("t", "ss");
                    JSONArray arr = new JSONArray();
                    for (Object o : (Set<?>) val) {
                        if (o != null) arr.put(o.toString());
                    }
                    item.put("v", arr);
                } else {
                    continue;
                }
                entries.put(e.getKey(), item);
            }
            root.put("prefs", entries);

            try (OutputStream out = getContext().getContentResolver().openOutputStream(uri)) {
                if (out != null) {
                    out.write(root.toString(2).getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
            }
            Toast.makeText(getContext(), R.string.backup_file_exported, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(getContext(), R.string.backup_file_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void readBackupFile(@Nullable Uri uri) {
        if (uri == null || getContext() == null) return;
        try {
            StringBuilder sb = new StringBuilder();
            try (InputStream in = getContext().getContentResolver().openInputStream(uri)) {
                if (in == null) return;
                BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            JSONObject root = new JSONObject(sb.toString());
            JSONObject entries = root.optJSONObject("prefs");
            if (entries == null) {
                Toast.makeText(getContext(), R.string.backup_file_failed, Toast.LENGTH_SHORT).show();
                return;
            }
            SharedPreferences.Editor editor = PreferenceManager.getDefaultSharedPreferences(getContext()).edit();
            Iterator<String> keys = entries.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                if ("widgets-conf".equals(k)) {
                    continue; // Device-bound Android AppWidget IDs cannot transfer across devices
                }
                JSONObject item = entries.optJSONObject(k);
                if (item == null) continue;
                String t = item.optString("t", "");
                if ("b".equals(t)) {
                    editor.putBoolean(k, item.optBoolean("v"));
                } else if ("i".equals(t)) {
                    editor.putInt(k, item.optInt("v"));
                } else if ("l".equals(t)) {
                    editor.putLong(k, item.optLong("v"));
                } else if ("f".equals(t)) {
                    editor.putFloat(k, (float) item.optDouble("v"));
                } else if ("s".equals(t)) {
                    editor.putString(k, item.optString("v", ""));
                } else if ("ss".equals(t)) {
                    JSONArray arr = item.optJSONArray("v");
                    if (arr != null) {
                        Set<String> set = new HashSet<>();
                        for (int i = 0; i < arr.length(); i++) {
                            set.add(arr.optString(i, ""));
                        }
                        editor.putStringSet(k, set);
                    }
                }
            }
            editor.apply();
            Toast.makeText(getContext(), R.string.backup_file_imported, Toast.LENGTH_SHORT).show();
            ((SettingsActivity) requireActivity()).requireRestart(true);
        } catch (Exception e) {
            Toast.makeText(getContext(), R.string.backup_file_failed, Toast.LENGTH_SHORT).show();
        }
    }
}
