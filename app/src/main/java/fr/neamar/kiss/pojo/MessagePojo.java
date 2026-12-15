package fr.neamar.kiss.pojo;

import androidx.annotation.NonNull;

import fr.neamar.kiss.normalizer.StringNormalizer;

public class MessagePojo extends Pojo {
    public static final String SCHEME = "sms://";

    @NonNull
    public final String address;
    @NonNull
    public final String senderName;
    @NonNull
    public final String body;
    public final long timestamp;
    public final boolean isUnread;
    public final boolean isSent;
    public final boolean isPermissionPrompt;
    public final boolean isEmptyNotice;
    @NonNull
    public final StringNormalizer.Result normalizedBody;

    public MessagePojo(
            @NonNull String id,
            @NonNull String address,
            @NonNull String senderName,
            @NonNull String body,
            long timestamp,
            boolean isUnread,
            boolean isSent,
            boolean isPermissionPrompt,
            boolean isEmptyNotice) {
        super(id);
        this.address = address;
        this.senderName = senderName;
        this.body = body;
        this.timestamp = timestamp;
        this.isUnread = isUnread;
        this.isSent = isSent;
        this.isPermissionPrompt = isPermissionPrompt;
        this.isEmptyNotice = isEmptyNotice;
        this.normalizedBody = StringNormalizer.normalizeWithResult(body, false);
        setName(senderName.isEmpty() ? address : senderName);
    }

    public static MessagePojo permissionPrompt(@NonNull String title, @NonNull String subtitle) {
        return new MessagePojo(SCHEME + "__permission__", "", title, subtitle, 0L, false, false, true, false);
    }

    public static MessagePojo emptyNotice(@NonNull String title, @NonNull String subtitle) {
        return new MessagePojo(SCHEME + "__empty__", "", title, subtitle, 0L, false, false, false, true);
    }
}
