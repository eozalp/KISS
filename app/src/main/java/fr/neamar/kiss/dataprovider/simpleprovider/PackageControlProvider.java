package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.CommandFilter;
import fr.neamar.kiss.dataprovider.ReloadFilter;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.pojo.PackageControlPojo;
import fr.neamar.kiss.pojo.Pojo;
import fr.neamar.kiss.searcher.Searcher;

public class PackageControlProvider extends SimpleProvider<PackageControlPojo> implements PaginatedProvider {
    private static final long CACHE_TTL_MS = 5L * 60L * 1000L; // 5 minutes
    private final WeakReference<Context> contextReference;
    private final PageCursor<PackageControlPojo> pageCursor = new PageCursor<>();

    private volatile List<PackageControlPojo> cachedPackages = Collections.emptyList();
    private volatile long lastLoadedAt = 0L;

    public PackageControlProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
    }

    @Override
    public void reload(ReloadFilter filter) {
        lastLoadedAt = 0L;
        pageCursor.clear();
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

    @NonNull
    private List<PackageControlPojo> getInstalledPackagesCached(@NonNull Context context) {
        long now = System.currentTimeMillis();
        List<PackageControlPojo> cached = cachedPackages;
        if (!cached.isEmpty() && (now - lastLoadedAt) <= CACHE_TTL_MS) {
            return cached;
        }
        PackageManager pm = context.getPackageManager();
        List<PackageInfo> packages = pm.getInstalledPackages(0);
        List<PackageControlPojo> all = new ArrayList<>(packages.size());
        for (PackageInfo pkgInfo : packages) {
            ApplicationInfo appInfo = pkgInfo.applicationInfo;
            if (appInfo == null) {
                continue;
            }
            CharSequence labelCs = pm.getApplicationLabel(appInfo);
            String label = labelCs != null ? labelCs.toString().trim() : pkgInfo.packageName;
            String version = pkgInfo.versionName != null ? pkgInfo.versionName : "";
            boolean isUser = (appInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0;
            String src = appInfo.sourceDir != null ? appInfo.sourceDir : "";
            long apkSize = src.isEmpty() ? 0L : new java.io.File(src).length();
            all.add(new PackageControlPojo(label, pkgInfo.packageName, version, pkgInfo.firstInstallTime, apkSize, src, isUser));
        }
        // User-installed apps newest first (instant bloat cleanup!), then system apps alphabetically
        all.sort((a, b) -> {
            if (a.isUserApp != b.isUserApp) {
                return a.isUserApp ? -1 : 1;
            }
            if (a.isUserApp) {
                int timeCmp = Long.compare(b.firstInstallTime, a.firstInstallTime);
                if (timeCmp != 0) return timeCmp;
            }
            return a.getName().toLowerCase(Locale.ROOT).compareTo(b.getName().toLowerCase(Locale.ROOT));
        });
        List<PackageControlPojo> immutable = Collections.unmodifiableList(all);
        cachedPackages = immutable;
        lastLoadedAt = now;
        return immutable;
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        Context context = contextReference.get();
        if (context == null) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!prefs.getBoolean("enable-app-control", true)) {
            return;
        }

        CommandFilter.Parsed parsed = CommandFilter.parse(query);
        if (parsed.isDiscover) {
            pageCursor.clear();
            emitFilterHelp(context, searcher);
            return;
        }

        List<PackageControlPojo> all = getInstalledPackagesCached(context);
        List<PackageControlPojo> matched = new ArrayList<>();
        for (PackageControlPojo pojo : all) {
            if (searcher.isCancelled()) {
                return;
            }
            if (parsed.hasFilters() && !parsed.matchesAllFacets(f -> matchesFacet(pojo, f))) {
                continue;
            }
            if (!parsed.searchPart.isEmpty()) {
                String combined = pojo.getName() + " " + pojo.packageName;
                if (!parsed.matchesText(combined, pojo.normalizedName, pojo.normalizedPackage)) {
                    continue;
                }
            }
            matched.add(pojo);
        }

        if ("az".equals(parsed.sortMode) || parsed.hasInclude("a")) {
            matched.sort((a, b) -> a.getName().toLowerCase(Locale.ROOT).compareTo(b.getName().toLowerCase(Locale.ROOT)));
        } else if ("big".equals(parsed.sortMode)) {
            matched.sort((a, b) -> Long.compare(b.apkSizeBytes, a.apkSizeBytes));
        } else if ("old".equals(parsed.sortMode)) {
            matched.sort((a, b) -> Long.compare(a.firstInstallTime, b.firstInstallTime));
        } else if ("new".equals(parsed.sortMode) || parsed.hasInclude("n")) {
            matched.sort((a, b) -> Long.compare(b.firstInstallTime, a.firstInstallTime));
        }

        pageCursor.emitFirstPage(matched, searcher, 1000);
    }

    private static boolean matchesFacet(@NonNull PackageControlPojo pojo, @NonNull String facet) {
        switch (facet) {
            case "u":
            case "user":
                return pojo.isUserApp;
            case "s":
            case "sys":
            case "system":
                return !pojo.isUserApp;
            default:
                return true;
        }
    }

    private static void emitFilterHelp(@NonNull Context context, @NonNull Searcher searcher) {
        CommandPojo[] filters = new CommandPojo[]{
                new CommandPojo(CommandPojo.SCHEME + "p/u", ".p.u — " + context.getString(R.string.filter_pkg_user),
                        context.getString(R.string.filter_pkg_user_desc), ".p.u ", R.drawable.setting_apps),
                new CommandPojo(CommandPojo.SCHEME + "p/s", ".p.s — " + context.getString(R.string.filter_pkg_system),
                        context.getString(R.string.filter_pkg_system_desc), ".p.s ", R.drawable.setting_apps),
                new CommandPojo(CommandPojo.SCHEME + "p/n", ".p.n — " + context.getString(R.string.filter_pkg_newest),
                        context.getString(R.string.filter_pkg_newest_desc), ".p.n ", R.drawable.ic_timer),
                new CommandPojo(CommandPojo.SCHEME + "p/big", ".p.big — " + context.getString(R.string.filter_pkg_big),
                        context.getString(R.string.filter_pkg_big_desc), ".p.big ", R.drawable.setting_storage),
                new CommandPojo(CommandPojo.SCHEME + "p/az", ".p.az — " + context.getString(R.string.filter_pkg_az),
                        context.getString(R.string.filter_pkg_az_desc), ".p.az ", R.drawable.setting_apps)
        };
        int rel = 1000;
        for (CommandPojo p : filters) {
            p.relevance = rel--;
            if (!searcher.addResult(p)) return;
        }
    }
}
