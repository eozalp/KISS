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
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import fr.neamar.kiss.command.MultiTokenMatcher;
import fr.neamar.kiss.pojo.PackageControlPojo;
import fr.neamar.kiss.searcher.Searcher;

public class PackageControlProvider extends SimpleProvider<PackageControlPojo> {
    private static final int EMPTY_LIMIT = 25;
    private final WeakReference<Context> contextReference;

    public PackageControlProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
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
            all.add(new PackageControlPojo(label, pkgInfo.packageName, version));
        }

        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isEmpty()) {
            all.sort(Comparator.comparing(p -> p.getName().toLowerCase(Locale.ROOT)));
            int count = Math.min(EMPTY_LIMIT, all.size());
            int relevance = 1000;
            for (int i = 0; i < count; i++) {
                PackageControlPojo pojo = all.get(i);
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
        for (PackageControlPojo pojo : all) {
            if (searcher.isCancelled()) {
                return;
            }
            int score = matcher.matchAll(pojo.normalizedName, pojo.normalizedPackage);
            if (score > 0) {
                pojo.relevance = score;
                if (!searcher.addResult(pojo)) {
                    return;
                }
            }
        }
    }
}
