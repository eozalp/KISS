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
 * Kept fully in memory with write debouncing so typing never causes repeated disk/parse overhead.
 */
public final class ChainMemory {
    private static final String PREF_TRANSITIONS = "kiss-ext-chain-transitions";
    private static final String PREF_LAST_ACTION = "kiss-ext-chain-last-action";
    private static final String PREF_LAST_TIME = "kiss-ext-chain-last-time";
    private static final long CHAIN_WINDOW_MS = 10L * 60L * 1000L; // 10 minutes
    private static final long SAME_ACTION_DEBOUNCE_MS = 5_000L;    // 5 seconds
    private static final int MAX_SCORE = 50;

    private static final Object LOCK = new Object();
    private static Map<String, Integer> cachedMap = null;
    private static String cachedLastAction = "";
    private static long cachedLastTime = 0L;

    private ChainMemory() {
    }

    private static void ensureLoadedLocked(@NonNull Context context) {
        if (cachedMap != null) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        cachedMap = parseMap(prefs.getString(PREF_TRANSITIONS, ""));
        cachedLastAction = prefs.getString(PREF_LAST_ACTION, "");
        cachedLastTime = prefs.getLong(PREF_LAST_TIME, 0L);
    }

    public static void recordAction(@NonNull Context context, @NonNull String actionKey) {
        if (actionKey.isEmpty()) {
            return;
        }
        long now = System.currentTimeMillis();
        String serialized;
        synchronized (LOCK) {
            ensureLoadedLocked(context);
            // Debounce repeated keystrokes within the same command (e.g. ".f", ".f a", ".f ab")
            if (actionKey.equals(cachedLastAction) && (now - cachedLastTime) <= SAME_ACTION_DEBOUNCE_MS) {
                return;
            }

            String freqKey = "freq:" + actionKey;
            cachedMap.put(freqKey, Math.min(MAX_SCORE, cachedMap.getOrDefault(freqKey, 0) + 1));

            if (!cachedLastAction.isEmpty() && !cachedLastAction.equals(actionKey) && (now - cachedLastTime) <= CHAIN_WINDOW_MS) {
                String transKey = cachedLastAction + "->" + actionKey;
                cachedMap.put(transKey, Math.min(MAX_SCORE, cachedMap.getOrDefault(transKey, 0) + 1));
            }

            cachedLastAction = actionKey;
            cachedLastTime = now;
            serialized = serializeMap(cachedMap);
        }

        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit()
                .putString(PREF_TRANSITIONS, serialized)
                .putString(PREF_LAST_ACTION, actionKey)
                .putLong(PREF_LAST_TIME, now)
                .apply();
    }

    public static int getPredictionBoost(@NonNull Context context, @NonNull String candidateKey) {
        synchronized (LOCK) {
            ensureLoadedLocked(context);
            return computeBoost(cachedMap, cachedLastAction, cachedLastTime, System.currentTimeMillis(), candidateKey);
        }
    }

    public static boolean isPredictedNext(@NonNull Context context, @NonNull String candidateKey) {
        synchronized (LOCK) {
            ensureLoadedLocked(context);
            if (cachedLastAction.isEmpty()
                    || cachedLastAction.equals(candidateKey)
                    || (System.currentTimeMillis() - cachedLastTime) > CHAIN_WINDOW_MS) {
                return false;
            }
            return cachedMap.getOrDefault(cachedLastAction + "->" + candidateKey, 0) > 0;
        }
    }

    @Nullable
    public static String getLastAction(@NonNull Context context) {
        synchronized (LOCK) {
            ensureLoadedLocked(context);
            if (cachedLastAction.isEmpty() || (System.currentTimeMillis() - cachedLastTime) > CHAIN_WINDOW_MS) {
                return null;
            }
            return cachedLastAction;
        }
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
