package fr.neamar.kiss.command;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import java.util.HashMap;
import java.util.Map;

/**
 * Lightweight on-device 1-step Markov transition memory (A -> B) + frequency counter.
 * Learns the user's command chains locally in SharedPreferences with zero cloud/network use.
 */
public final class ChainMemory {
    private static final String PREF_TRANSITIONS = "kiss-ext-chain-transitions";
    private static final String PREF_LAST_ACTION = "kiss-ext-chain-last-action";
    private static final String PREF_LAST_TIME = "kiss-ext-chain-last-time";
    private static final long CHAIN_WINDOW_MS = 10L * 60L * 1000L; // 10 minutes
    private static final int MAX_SCORE = 50;

    private ChainMemory() {
    }

    public static void recordAction(@NonNull Context context, @NonNull String actionKey) {
        if (actionKey.isEmpty()) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        long now = System.currentTimeMillis();
        String lastAction = prefs.getString(PREF_LAST_ACTION, "");
        long lastTime = prefs.getLong(PREF_LAST_TIME, 0L);

        Map<String, Integer> map = parseMap(prefs.getString(PREF_TRANSITIONS, ""));

        // Increment overall frequency for this action
        String freqKey = "freq:" + actionKey;
        map.put(freqKey, Math.min(MAX_SCORE, map.getOrDefault(freqKey, 0) + 1));

        // Record A -> B transition if within chain window and different action
        if (!lastAction.isEmpty() && !lastAction.equals(actionKey) && (now - lastTime) <= CHAIN_WINDOW_MS) {
            String transKey = lastAction + "->" + actionKey;
            map.put(transKey, Math.min(MAX_SCORE, map.getOrDefault(transKey, 0) + 1));
        }

        prefs.edit()
                .putString(PREF_TRANSITIONS, serializeMap(map))
                .putString(PREF_LAST_ACTION, actionKey)
                .putLong(PREF_LAST_TIME, now)
                .apply();
    }

    public static int getPredictionBoost(@NonNull Context context, @NonNull String candidateKey) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String lastAction = prefs.getString(PREF_LAST_ACTION, "");
        long lastTime = prefs.getLong(PREF_LAST_TIME, 0L);
        Map<String, Integer> map = parseMap(prefs.getString(PREF_TRANSITIONS, ""));
        return computeBoost(map, lastAction, lastTime, System.currentTimeMillis(), candidateKey);
    }

    public static boolean isPredictedNext(@NonNull Context context, @NonNull String candidateKey) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String lastAction = prefs.getString(PREF_LAST_ACTION, "");
        long lastTime = prefs.getLong(PREF_LAST_TIME, 0L);
        if (lastAction.isEmpty() || lastAction.equals(candidateKey) || (System.currentTimeMillis() - lastTime) > CHAIN_WINDOW_MS) {
            return false;
        }
        Map<String, Integer> map = parseMap(prefs.getString(PREF_TRANSITIONS, ""));
        return map.getOrDefault(lastAction + "->" + candidateKey, 0) > 0;
    }

    @Nullable
    public static String getLastAction(@NonNull Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String last = prefs.getString(PREF_LAST_ACTION, "");
        long lastTime = prefs.getLong(PREF_LAST_TIME, 0L);
        if (last.isEmpty() || (System.currentTimeMillis() - lastTime) > CHAIN_WINDOW_MS) {
            return null;
        }
        return last;
    }

    public static int computeBoost(
            @NonNull Map<String, Integer> map,
            @NonNull String lastAction,
            long lastTimeMs,
            long nowMs,
            @NonNull String candidateKey) {
        int boost = 0;
        int freq = map.getOrDefault("freq:" + candidateKey, 0);
        boost += Math.min(40, freq * 2);

        if (!lastAction.isEmpty() && !lastAction.equals(candidateKey) && (nowMs - lastTimeMs) <= CHAIN_WINDOW_MS) {
            int transCount = map.getOrDefault(lastAction + "->" + candidateKey, 0);
            if (transCount > 0) {
                boost += 120 + Math.min(100, transCount * 20);
            }
        }
        return boost;
    }

    @NonNull
    public static Map<String, Integer> parseMap(@Nullable String serialized) {
        Map<String, Integer> map = new HashMap<>();
        if (serialized == null || serialized.trim().isEmpty()) {
            return map;
        }
        String[] entries = serialized.split(";");
        for (String entry : entries) {
            int eq = entry.indexOf('=');
            if (eq <= 0 || eq >= entry.length() - 1) {
                continue;
            }
            String key = entry.substring(0, eq);
            try {
                int val = Integer.parseInt(entry.substring(eq + 1));
                if (val > 0) {
                    map.put(key, val);
                }
            } catch (NumberFormatException ignored) {
                // skip malformed entry
            }
        }
        return map;
    }

    @NonNull
    public static String serializeMap(@NonNull Map<String, Integer> map) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : map.entrySet()) {
            if (e.getValue() <= 0) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(';');
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }
}
