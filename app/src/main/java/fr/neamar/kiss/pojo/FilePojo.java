package fr.neamar.kiss.pojo;

import androidx.annotation.NonNull;

import fr.neamar.kiss.normalizer.StringNormalizer;

public class FilePojo extends Pojo {
    public static final String SCHEME = "file://";

    @NonNull
    public final String path;
    @NonNull
    public final String relativePath;
    @NonNull
    public final String parentFolder;
    @NonNull
    public final String extension;
    @NonNull
    public final String mimeType;
    public final long sizeBytes;
    public final long lastModified;
    public final boolean isDirectory;
    public final boolean isPermissionPrompt;
    @NonNull
    public final StringNormalizer.Result normalizedParent;

    public FilePojo(
            @NonNull String id,
            @NonNull String name,
            @NonNull String path,
            @NonNull String relativePath,
            @NonNull String parentFolder,
            @NonNull String extension,
            @NonNull String mimeType,
            long sizeBytes,
            long lastModified,
            boolean isDirectory,
            boolean isPermissionPrompt) {
        super(id);
        setName(name);
        this.path = path;
        this.relativePath = relativePath;
        this.parentFolder = parentFolder;
        this.extension = extension;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.lastModified = lastModified;
        this.isDirectory = isDirectory;
        this.isPermissionPrompt = isPermissionPrompt;
        this.normalizedParent = StringNormalizer.normalizeWithResult(parentFolder, false);
    }

    public static FilePojo permissionPrompt(@NonNull String title, @NonNull String subtitle) {
        return new FilePojo(
                SCHEME + "__permission__",
                title,
                "",
                "",
                subtitle,
                "",
                "*/*",
                0L,
                0L,
                false,
                true
        );
    }
}
