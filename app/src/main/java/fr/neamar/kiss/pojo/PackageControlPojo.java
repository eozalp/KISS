package fr.neamar.kiss.pojo;

import androidx.annotation.NonNull;

import fr.neamar.kiss.normalizer.StringNormalizer;

public class PackageControlPojo extends Pojo {
    public static final String SCHEME = "pkg://";

    @NonNull
    public final String packageName;
    @NonNull
    public final String versionName;
    public final long firstInstallTime;
    public final long apkSizeBytes;
    @NonNull
    public final String sourceDir;
    public final boolean isUserApp;
    @NonNull
    public final StringNormalizer.Result normalizedPackage;

    public PackageControlPojo(
            @NonNull String appName,
            @NonNull String packageName,
            @NonNull String versionName,
            long firstInstallTime,
            long apkSizeBytes,
            @NonNull String sourceDir,
            boolean isUserApp) {
        super(SCHEME + packageName);
        setName(appName);
        this.packageName = packageName;
        this.versionName = versionName;
        this.firstInstallTime = firstInstallTime;
        this.apkSizeBytes = apkSizeBytes;
        this.sourceDir = sourceDir;
        this.isUserApp = isUserApp;
        this.normalizedPackage = StringNormalizer.normalizeWithResult(packageName, false);
    }
}
