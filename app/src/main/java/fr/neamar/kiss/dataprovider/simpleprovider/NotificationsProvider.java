package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.CommandFilter;
import fr.neamar.kiss.command.OtpExtractor;
import fr.neamar.kiss.notification.NotificationListener;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.pojo.NotificationPojo;
import fr.neamar.kiss.pojo.Pojo;
import fr.neamar.kiss.searcher.Searcher;

public class NotificationsProvider extends SimpleProvider<NotificationPojo> implements PaginatedProvider {
    private final WeakReference<Context> contextReference;
    private final PageCursor<NotificationPojo> pageCursor = new PageCursor<>();

    public NotificationsProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
    }

    @Override
    public boolean hasMorePages() {
        return pageCursor.hasMore();
    }

    @NonNull
    @Override
    public List<? extends Pojo> loadNextPage() {
        return pageCursor.loadNextPage();
    }

    @Override
    public void clearPageSession() {
        pageCursor.clear();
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
            pageCursor.clear();
            NotificationPojo prompt = NotificationPojo.permissionPrompt(
                    context.getString(R.string.notif_permission_title),
                    context.getString(R.string.notif_permission_subtitle)
            );
            prompt.relevance = 1000;
            searcher.addResult(prompt);
            return;
        }

        CommandFilter.Parsed parsed = CommandFilter.parse(query);
        if (parsed.isDiscover) {
            pageCursor.clear();
            emitFilterHelp(context, searcher);
            return;
        }

        List<NotificationListener.ActiveNotification> snapshot = NotificationListener.getActiveNotificationsSnapshot();
        if (snapshot.isEmpty()) {
            pageCursor.clear();
            NotificationPojo empty = NotificationPojo.emptyNotice(context.getString(R.string.notif_empty));
            empty.relevance = 1000;
            searcher.addResult(empty);
            return;
        }

        snapshot.sort((a, b) -> Long.compare(b.postTime, a.postTime));
        PackageManager pm = context.getPackageManager();
        long now = System.currentTimeMillis();
        List<NotificationPojo> matched = new ArrayList<>();

        for (NotificationListener.ActiveNotification item : snapshot) {
            if (searcher.isCancelled()) {
                return;
            }
            String appName = resolveAppName(pm, item.packageName);
            NotificationPojo pojo = toPojo(item, appName);
            if (parsed.hasFilters() && !parsed.matchesAllFacets(f -> matchesFacet(pojo, f, now))) {
                continue;
            }
            if (!parsed.searchPart.isEmpty()) {
                String combined = pojo.appName + " " + pojo.packageName + " " + pojo.getName() + " " + pojo.text;
                if (!parsed.matchesText(combined, pojo.normalizedName, pojo.normalizedAppName, pojo.normalizedText)) {
                    continue;
                }
            }
            matched.add(pojo);
        }

        if ("old".equals(parsed.sortMode)) {
            matched.sort((a, b) -> Long.compare(a.postTime, b.postTime));
        } else if ("az".equals(parsed.sortMode)) {
            matched.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        }

        if (matched.isEmpty()) {
            pageCursor.clear();
            NotificationPojo empty = NotificationPojo.emptyNotice(context.getString(R.string.notif_empty));
            empty.relevance = 1000;
            searcher.addResult(empty);
            return;
        }

        pageCursor.emitFirstPage(matched, searcher, 1000);
    }

    private static boolean matchesFacet(@NonNull NotificationPojo pojo, @NonNull String facet, long now) {
        switch (facet) {
            case "o":
            case "otp":
            case "code":
                return OtpExtractor.extract(pojo.getName(), pojo.text) != null;
            case "l":
            case "link":
            case "links":
                return CommandFilter.hasLink(pojo.text) || CommandFilter.hasLink(pojo.getName());
            case "t":
            case "today":
                return CommandFilter.isToday(pojo.postTime, now);
            case "c":
            case "clearable":
                return pojo.clearable;
            default:
                return true;
        }
    }

    private static void emitFilterHelp(@NonNull Context context, @NonNull Searcher searcher) {
        CommandPojo[] filters = new CommandPojo[]{
                new CommandPojo(CommandPojo.SCHEME + "n/o", ".n.o — " + context.getString(R.string.filter_codes),
                        context.getString(R.string.filter_notif_codes_desc), ".n.o ", R.drawable.ic_smart_copy),
                new CommandPojo(CommandPojo.SCHEME + "n/l", ".n.l — " + context.getString(R.string.filter_links),
                        context.getString(R.string.filter_notif_links_desc), ".n.l ", R.drawable.ic_public),
                new CommandPojo(CommandPojo.SCHEME + "n/t", ".n.t — " + context.getString(R.string.file_filter_today),
                        context.getString(R.string.filter_notif_today_desc), ".n.t ", R.drawable.ic_timer),
                new CommandPojo(CommandPojo.SCHEME + "n/c", ".n.c — " + context.getString(R.string.filter_clearable),
                        context.getString(R.string.filter_notif_clearable_desc), ".n.c ", R.drawable.ic_close)
        };
        int rel = 1000;
        for (CommandPojo p : filters) {
            p.relevance = rel--;
            if (!searcher.addResult(p)) return;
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
