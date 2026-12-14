package fr.neamar.kiss.notification;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.PendingIntent;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.NotificationManagerCompat;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import fr.neamar.kiss.KissApplication;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.UserHandle;

public class NotificationListener extends NotificationListenerService {
    public static final String TAG = NotificationListener.class.getSimpleName();
    public static final String NOTIFICATION_PREFERENCES_NAME = "notifications";

    public static final class ActiveNotification {
        @NonNull
        public final String key;
        @NonNull
        public final String packageName;
        @NonNull
        public final String title;
        @NonNull
        public final String text;
        public final long postTime;
        @Nullable
        public final PendingIntent contentIntent;
        public final boolean clearable;

        public ActiveNotification(
                @NonNull String key,
                @NonNull String packageName,
                @NonNull String title,
                @NonNull String text,
                long postTime,
                @Nullable PendingIntent contentIntent,
                boolean clearable) {
            this.key = key;
            this.packageName = packageName;
            this.title = title;
            this.text = text;
            this.postTime = postTime;
            this.contentIntent = contentIntent;
            this.clearable = clearable;
        }
    }

    private static final ConcurrentHashMap<String, ActiveNotification> activeNotifications = new ConcurrentHashMap<>();
    private static volatile WeakReference<NotificationListener> activeInstance = new WeakReference<>(null);

    @NonNull
    public static List<ActiveNotification> getActiveNotificationsSnapshot() {
        return new ArrayList<>(activeNotifications.values());
    }

    public static boolean isNotificationAccessEnabled(@NonNull Context context) {
        Set<String> enabled = NotificationManagerCompat.getEnabledListenerPackages(context);
        return enabled.contains(context.getPackageName());
    }

    public static boolean dismissNotification(@NonNull String key) {
        NotificationListener listener = activeInstance.get();
        if (listener == null) {
            return false;
        }
        try {
            listener.cancelNotification(key);
            activeNotifications.remove(key);
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to dismiss notification: " + key, e);
            return false;
        }
    }

    @NonNull
    public static ActiveNotification extractActiveNotification(@NonNull StatusBarNotification sbn) {
        Notification notification = sbn.getNotification();
        Bundle extras = notification.extras;
        String title = "";
        String text = "";
        if (extras != null) {
            CharSequence titleCs = extras.getCharSequence(Notification.EXTRA_TITLE);
            if (titleCs != null) {
                title = titleCs.toString().trim();
            }
            CharSequence bigTextCs = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            CharSequence textCs = bigTextCs != null ? bigTextCs : extras.getCharSequence(Notification.EXTRA_TEXT);
            if (textCs != null) {
                text = textCs.toString().trim();
            }
        }
        return new ActiveNotification(
                sbn.getKey(),
                sbn.getPackageName(),
                title,
                text,
                sbn.getPostTime(),
                notification.contentIntent,
                sbn.isClearable()
        );
    }

    private static final long RANKING_DEBOUNCE_MS = 1500L;
    private final Handler rankingHandler = new Handler(Looper.getMainLooper());
    private final Runnable debouncedRefresh = this::refreshAllNotifications;

    private SharedPreferences prefs;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getBaseContext().getSharedPreferences(NOTIFICATION_PREFERENCES_NAME, Context.MODE_PRIVATE);
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        activeInstance = new WeakReference<>(this);
        Log.i(TAG, "Notification listener connected");

        refreshAllNotifications();
    }

    private void refreshAllNotifications() {
        // Build a map of notifications currently displayed,
        // ordered per package
        StatusBarNotification[] sbns;
        try {
            sbns = getActiveNotifications();
        } catch (RuntimeException e) {
            // SecurityException when the listener is no longer registered, BadParcelableException on oversized notifications
            Log.w(TAG, "Unable to get active notifications", e);
            return;
        }
        if (sbns == null) {
            return;
        }
        Map<String, Set<String>> notificationsByPackage = new HashMap<>();
        activeNotifications.clear();
        for (StatusBarNotification sbn : sbns) {
            if (isNotificationTrivial(sbn)) {
                continue;
            }

            activeNotifications.put(sbn.getKey(), extractActiveNotification(sbn));

            String packageKey = getPackageKey(sbn);
            if (!notificationsByPackage.containsKey(packageKey)) {
                notificationsByPackage.put(packageKey, new HashSet<>());
            }

            notificationsByPackage.get(packageKey).add(sbn.getKey());
        }

        // And synchronise this map with our SharedPreferences only when keys actually changed
        SharedPreferences.Editor editor = prefs.edit();
        boolean changed = false;
        Set<String> allKeys = new HashSet<>(prefs.getAll().keySet());
        allKeys.addAll(notificationsByPackage.keySet());
        for (String packageKey : allKeys) {
            if (notificationsByPackage.containsKey(packageKey)) {
                Set<String> nextSet = notificationsByPackage.get(packageKey);
                Set<String> prevSet = prefs.getStringSet(packageKey, null);
                if (!nextSet.equals(prevSet)) {
                    editor.putStringSet(packageKey, nextSet);
                    changed = true;
                }
            } else {
                editor.remove(packageKey);
                changed = true;
            }
        }

        if (changed) {
            editor.apply();
        }

        Log.v(TAG, "Refreshed all notifications for " + allKeys);
    }

    @Override
    public void onListenerDisconnected() {
        Log.i(TAG, "Notification listener disconnected");
        rankingHandler.removeCallbacks(debouncedRefresh);
        activeInstance = new WeakReference<>(null);
        activeNotifications.clear();

        // Clean up everything we have in memory to ensure we don't keep displaying trailing dots.
        // We don't use .clear() to ensure listeners are properly called.
        SharedPreferences.Editor editor = prefs.edit();
        Set<String> packages = prefs.getAll().keySet();

        for (String packageKey : packages) {
            editor.remove(packageKey);
        }

        editor.apply();

        Log.v(TAG, "Removed all notifications for " + packages);

        super.onListenerDisconnected();
    }

    @Override
    public void onNotificationRankingUpdate(RankingMap rankingMap) {
        super.onNotificationRankingUpdate(rankingMap);
        rankingHandler.removeCallbacks(debouncedRefresh);
        rankingHandler.postDelayed(debouncedRefresh, RANKING_DEBOUNCE_MS);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (isNotificationTrivial(sbn)) {
            return;
        }

        activeNotifications.put(sbn.getKey(), extractActiveNotification(sbn));

        String packageKey = getPackageKey(sbn);
        Set<String> currentNotifications = getCurrentNotificationsForPackage(packageKey);
        if (currentNotifications.add(sbn.getKey())) {
            SharedPreferences.Editor editor = prefs.edit();
            editor.putStringSet(packageKey, currentNotifications);
            editor.apply();

            Log.v(TAG, "Added notification for " + packageKey + ": " + currentNotifications);

            addNotificationToHistory(sbn);
        }
    }

    private void addNotificationToHistory(StatusBarNotification sbn) {
        Context context = getBaseContext();
        if (PreferenceManager.getDefaultSharedPreferences(context).getBoolean("enable-notification-history", false)) {
            UserHandle userHandle = getUserHandle(context, sbn);
            KissApplication.getApplication(context).getDataHandler().addPackageToHistory(context, userHandle, sbn.getPackageName());
        }
    }

    private UserHandle getUserHandle(Context context, StatusBarNotification sbn) {
        return new UserHandle(context, sbn.getUser());
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn == null) {
            return;
        }

        activeNotifications.remove(sbn.getKey());

        String packageKey = getPackageKey(sbn);

        Set<String> currentNotifications = getCurrentNotificationsForPackage(packageKey);

        if (currentNotifications.remove(sbn.getKey())) {
            SharedPreferences.Editor editor = prefs.edit();
            if (currentNotifications.isEmpty()) {
                // Clean up!
                editor.remove(packageKey);
            } else {
                editor.putStringSet(packageKey, currentNotifications);
            }
            editor.apply();

            Log.v(TAG, "Removed notification for " + packageKey + ": " + currentNotifications);
        }
    }

    private String getPackageKey(StatusBarNotification sbn) {
        return sbn.getUser().hashCode() + "|" + sbn.getPackageName();
    }

    public Set<String> getCurrentNotificationsForPackage(String packageName) {
        Set<String> currentNotifications = prefs.getStringSet(packageName, null);
        if (currentNotifications == null) {
            return new HashSet<>();
        } else {
            // The set returned by getStringSet() should NOT be modified
            // see https://developer.android.com/reference/android/content/SharedPreferences.html#getStringSet(java.lang.String,%2520java.util.Set%3Cjava.lang.String%3E)
            return new HashSet<>(currentNotifications);
        }
    }

    /**
     * Check for trivial notifications.
     * <p>
     * From Android O notification channels controls if badges should be displayed.
     * For older versions and legacy notification channel low priority notifications, ongoing notifications
     * and group summaries should not be displayed.
     *
     * @param sbn
     * @return true if badge should not be displayed
     */
    public boolean isNotificationTrivial(StatusBarNotification sbn) {
        Notification notification = sbn.getNotification();
        if (android.os.Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            final Ranking mTempRanking = new Ranking();
            getCurrentRanking().getRanking(sbn.getKey(), mTempRanking);
            if (!mTempRanking.canShowBadge()) {
                return true;
            }
            if (!mTempRanking.getChannel().getId().equals(NotificationChannel.DEFAULT_CHANNEL_ID)) {
                return isGroupHeader(notification);
            }
        }

        return notification.priority <= Notification.PRIORITY_MIN || isOngoing(notification) || isGroupHeader(notification);
    }

    private boolean isOngoing(Notification notification) {
        return (notification.flags & Notification.FLAG_ONGOING_EVENT) != 0;
    }

    private boolean isGroupHeader(Notification notification) {
        return (notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0;
    }

}
