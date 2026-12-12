package fr.neamar.kiss.pojo;

import androidx.annotation.NonNull;

import fr.neamar.kiss.normalizer.StringNormalizer;

public class PackageControlPojo extends Pojo {
    public static final String SCHEME = "pkg://";

    @NonNull
    public final String packageName;
    @NonNull
    public final String versionName;
    @NonNull
    public final StringNormalizer.Result normalizedPackage;

    public PackageControlPojo(
            @NonNull String appName,
            @NonNull String packageName,
            @NonNull String versionName) {
        super(SCHEME + packageName);
        setName(appName);
        this.packageName = packageName;
        this.versionName = versionName;
        this.normalizedPackage = StringNormalizer.normalizeWithResult(packageName, false);
    }
}
