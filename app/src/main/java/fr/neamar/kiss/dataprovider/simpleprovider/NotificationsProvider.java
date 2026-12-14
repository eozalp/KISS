package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.MultiTokenMatcher;
import fr.neamar.kiss.notification.NotificationListener;
import fr.neamar.kiss.pojo.NotificationPojo;
import fr.neamar.kiss.searcher.Searcher;

public class NotificationsProvider extends SimpleProvider<NotificationPojo> {
    private final WeakReference<Context> contextReference;

    public NotificationsProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        Context context = contextReference.get();
        if (context == null) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!prefs.getBoolean("enable-notifications-search", true)) {
            return;
        }

        if (!NotificationListener.isNotificationAccessEnabled(context)) {
            NotificationPojo prompt = NotificationPojo.permissionPrompt(
                    context.getString(R.string.notif_permission_title),
                    context.getString(R.string.notif_permission_subtitle)
            );
            prompt.relevance = 1000;
            searcher.addResult(prompt);
            return;
        }

        List<NotificationListener.ActiveNotification> snapshot = NotificationListener.getActiveNotificationsSnapshot();
        if (snapshot.isEmpty()) {
            NotificationPojo empty = NotificationPojo.emptyNotice(context.getString(R.string.notif_empty));
            empty.relevance = 1000;
            searcher.addResult(empty);
            return;
        }

        snapshot.sort((a, b) -> Long.compare(b.postTime, a.postTime));
        PackageManager pm = context.getPackageManager();
        String trimmed = query == null ? "" : query.trim();

        if (trimmed.isEmpty()) {
            int relevance = 1000;
            for (NotificationListener.ActiveNotification item : snapshot) {
                if (searcher.isCancelled()) {
                    return;
                }
                String appName = resolveAppName(pm, item.packageName);
                NotificationPojo pojo = toPojo(item, appName);
                pojo.relevance = relevance--;
                if (!searcher.addResult(pojo)) {
                    return;
                }
            }
            return;
        }

        MultiTokenMatcher matcher = new MultiTokenMatcher(trimmed);
        if (matcher.isEmpty()) {
            return;
        }

        for (NotificationListener.ActiveNotification item : snapshot) {
            if (searcher.isCancelled()) {
                return;
            }
            String appName = resolveAppName(pm, item.packageName);
            NotificationPojo pojo = toPojo(item, appName);

            int score = matcher.matchAll(pojo.normalizedName, pojo.normalizedAppName, pojo.normalizedText);
            if (score > 0) {
                pojo.relevance = score;
                if (!searcher.addResult(pojo)) {
                    return;
                }
            }
        }
    }

    @NonNull
    private static NotificationPojo toPojo(@NonNull NotificationListener.ActiveNotification item, @NonNull String appName) {
        return new NotificationPojo(
                NotificationPojo.SCHEME + item.key,
                item.key,
                item.packageName,
                appName,
                item.title,
                item.text,
                item.postTime,
                item.contentIntent,
                item.clearable,
                false,
                false
        );
    }

    private static final ConcurrentHashMap<String, String> APP_NAME_CACHE = new ConcurrentHashMap<>();

    @NonNull
    private static String resolveAppName(@NonNull PackageManager pm, @NonNull String packageName) {
        String cached = APP_NAME_CACHE.get(packageName);
        if (cached != null) {
            return cached;
        }
        try {
            ApplicationInfo info = pm.getApplicationInfo(packageName, 0);
            CharSequence label = pm.getApplicationLabel(info);
            String resolved = label != null ? label.toString() : packageName;
            APP_NAME_CACHE.put(packageName, resolved);
            return resolved;
        } catch (PackageManager.NameNotFoundException e) {
            return packageName;
        }
    }
}
