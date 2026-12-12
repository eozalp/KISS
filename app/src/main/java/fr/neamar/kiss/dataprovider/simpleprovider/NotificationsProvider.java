package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.util.List;

import fr.neamar.kiss.R;
import fr.neamar.kiss.normalizer.StringNormalizer;
import fr.neamar.kiss.notification.NotificationListener;
import fr.neamar.kiss.pojo.NotificationPojo;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;
import fr.neamar.kiss.utils.fuzzy.MatchInfo;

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

        StringNormalizer.Result queryNormalized = StringNormalizer.normalizeWithResult(trimmed, false);
        if (queryNormalized.codePoints.length == 0) {
            return;
        }
        FuzzyScore fuzzyScore = new FuzzyScore(queryNormalized.codePoints, false);

        for (NotificationListener.ActiveNotification item : snapshot) {
            if (searcher.isCancelled()) {
                return;
            }
            String appName = resolveAppName(pm, item.packageName);
            NotificationPojo pojo = toPojo(item, appName);

            MatchInfo titleMatch = fuzzyScore.match(pojo.normalizedName.codePoints);
            boolean matched = pojo.updateMatchingRelevance(titleMatch, false);

            MatchInfo appMatch = fuzzyScore.match(pojo.normalizedAppName.codePoints);
            matched = pojo.updateMatchingRelevance(appMatch, matched);

            MatchInfo textMatch = fuzzyScore.match(pojo.normalizedText.codePoints);
            if (textMatch.match) {
                textMatch.score = Math.max(1, textMatch.score - 10);
                matched = pojo.updateMatchingRelevance(textMatch, matched);
            }

            if (matched && !searcher.addResult(pojo)) {
                return;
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

    @NonNull
    private static String resolveAppName(@NonNull PackageManager pm, @NonNull String packageName) {
        try {
            ApplicationInfo info = pm.getApplicationInfo(packageName, 0);
            CharSequence label = pm.getApplicationLabel(info);
            return label != null ? label.toString() : packageName;
        } catch (PackageManager.NameNotFoundException e) {
            return packageName;
        }
    }
}
