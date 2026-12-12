package fr.neamar.kiss.pojo;

import android.app.PendingIntent;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import fr.neamar.kiss.normalizer.StringNormalizer;

public class NotificationPojo extends Pojo {
    public static final String SCHEME = "notif://";

    @NonNull
    public final String notificationKey;
    @NonNull
    public final String packageName;
    @NonNull
    public final String appName;
    @NonNull
    public final String text;
    public final long postTime;
    @Nullable
    public final PendingIntent contentIntent;
    public final boolean clearable;
    public final boolean isPermissionPrompt;
    public final boolean isEmptyNotice;
    @NonNull
    public final StringNormalizer.Result normalizedText;
    @NonNull
    public final StringNormalizer.Result normalizedAppName;

    public NotificationPojo(
            @NonNull String id,
            @NonNull String notificationKey,
            @NonNull String packageName,
            @NonNull String appName,
            @NonNull String title,
            @NonNull String text,
            long postTime,
            @Nullable PendingIntent contentIntent,
            boolean clearable,
            boolean isPermissionPrompt,
            boolean isEmptyNotice) {
        super(id);
        setName(title.isEmpty() ? appName : title);
        this.notificationKey = notificationKey;
        this.packageName = packageName;
        this.appName = appName;
        this.text = text;
        this.postTime = postTime;
        this.contentIntent = contentIntent;
        this.clearable = clearable;
        this.isPermissionPrompt = isPermissionPrompt;
        this.isEmptyNotice = isEmptyNotice;
        this.normalizedText = StringNormalizer.normalizeWithResult(text, false);
        this.normalizedAppName = StringNormalizer.normalizeWithResult(appName, false);
    }

    public static NotificationPojo permissionPrompt(@NonNull String title, @NonNull String subtitle) {
        return new NotificationPojo(
                SCHEME + "__permission__",
                "",
                "",
                "",
                title,
                subtitle,
                0L,
                null,
                false,
                true,
                false
        );
    }

    public static NotificationPojo emptyNotice(@NonNull String title) {
        return new NotificationPojo(
                SCHEME + "__empty__",
                "",
                "",
                "",
                title,
                "",
                0L,
                null,
                false,
                false,
                true
        );
    }
}
