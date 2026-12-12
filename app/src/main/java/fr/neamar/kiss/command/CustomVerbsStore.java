package fr.neamar.kiss.command;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import fr.neamar.kiss.utils.Log;

public final class CustomVerbsStore {
    public static final String PREF_KEY_CUSTOM_VERBS = "custom-verbs-json";
    private static final String TAG = CustomVerbsStore.class.getSimpleName();

    private CustomVerbsStore() {
    }

    @NonNull
    public static List<CustomVerb> load(@NonNull Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        return fromJson(prefs.getString(PREF_KEY_CUSTOM_VERBS, "[]"));
    }

    public static void save(@NonNull Context context, @NonNull List<CustomVerb> verbs) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().putString(PREF_KEY_CUSTOM_VERBS, toJson(verbs)).apply();
    }

    @NonNull
    public static List<CustomVerb> fromJson(@NonNull String json) {
        List<CustomVerb> result = new ArrayList<>();
        if (json.trim().isEmpty()) {
            return result;
        }
        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) {
                    continue;
                }
                String trigger = obj.optString("trigger", "").trim().toLowerCase(Locale.ROOT);
                if (trigger.isEmpty()) {
                    continue;
                }
                String label = obj.optString("label", trigger);
                String modeStr = obj.optString("mode", CustomVerb.Mode.URI_TEMPLATE.name());
                CustomVerb.Mode mode;
                try {
                    mode = CustomVerb.Mode.valueOf(modeStr);
                } catch (IllegalArgumentException e) {
                    mode = CustomVerb.Mode.URI_TEMPLATE;
                }
                String template = obj.optString("template", "");
                String targetPackage = obj.optString("targetPackage", "");
                String targetActivity = obj.optString("targetActivity", "");
                String customAction = obj.optString("customAction", "");
                String mimeType = obj.optString("mimeType", "");
                String extrasSpec = obj.optString("extrasSpec", "");
                String macroSteps = obj.optString("macroSteps", "");
                result.add(new CustomVerb(trigger, label, mode, template, targetPackage, targetActivity,
                        customAction, mimeType, extrasSpec, macroSteps));
            }
        } catch (JSONException e) {
            Log.w(TAG, "Failed to parse custom verbs JSON", e);
        }
        return result;
    }

    @NonNull
    public static String toJson(@NonNull List<CustomVerb> verbs) {
        JSONArray array = new JSONArray();
        for (CustomVerb verb : verbs) {
            JSONObject obj = new JSONObject();
            try {
                obj.put("trigger", verb.trigger);
                obj.put("label", verb.label);
                obj.put("mode", verb.mode.name());
                obj.put("template", verb.template);
                if (verb.targetPackage != null) {
                    obj.put("targetPackage", verb.targetPackage);
                }
                if (verb.targetActivity != null) {
                    obj.put("targetActivity", verb.targetActivity);
                }
                if (!verb.customAction.isEmpty()) {
                    obj.put("customAction", verb.customAction);
                }
                if (!verb.mimeType.isEmpty()) {
                    obj.put("mimeType", verb.mimeType);
                }
                if (!verb.extrasSpec.isEmpty()) {
                    obj.put("extrasSpec", verb.extrasSpec);
                }
                if (!verb.macroSteps.isEmpty()) {
                    obj.put("macroSteps", verb.macroSteps);
                }
                array.put(obj);
            } catch (JSONException e) {
                Log.w(TAG, "Failed to serialize custom verb " + verb.trigger, e);
            }
        }
        return array.toString();
    }

    public static boolean isReservedTrigger(@NonNull String trigger) {
        String normalized = trigger.trim().toLowerCase(Locale.ROOT);
        for (CommandDefinition def : CommandDefinition.BUILT_IN_COMMANDS) {
            if (def.matchesExact(normalized)) {
                return true;
            }
        }
        return false;
    }
}
