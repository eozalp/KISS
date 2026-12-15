package fr.neamar.kiss.command;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Tiny SharedPreferences ring buffer of the last 20 executed .a App Actions
 * for adaptive muscle memory (.a.r and automatic relevance boosting).
 */
public final class AppActionHistory {
    private static final String PREF_KEY = "app-action-history-v1";
    private static final int MAX_ITEMS = 20;
    private static final String SEP = "\u001F";

    private AppActionHistory() {
    }

    public static void record(@NonNull Context context, @NonNull String actionId) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        List<String> current = new ArrayList<>(getRecentIds(context));
        current.remove(actionId);
        current.add(0, actionId);
        while (current.size() > MAX_ITEMS) {
            current.remove(current.size() - 1);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < current.size(); i++) {
            if (i > 0) sb.append(SEP);
            sb.append(current.get(i));
        }
        prefs.edit().putString(PREF_KEY, sb.toString()).apply();
    }

    @NonNull
    public static List<String> getRecentIds(@NonNull Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String raw = prefs.getString(PREF_KEY, "");
        if (raw == null || raw.isEmpty()) {
            return Collections.emptyList();
        }
        String[] parts = raw.split(SEP);
        List<String> out = new ArrayList<>(parts.length);
        for (String p : parts) {
            if (!p.isEmpty()) {
                out.add(p);
            }
        }
        return out;
    }
}
