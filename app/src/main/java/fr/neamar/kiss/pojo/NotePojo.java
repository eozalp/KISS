package fr.neamar.kiss.pojo;

import androidx.annotation.NonNull;

import fr.neamar.kiss.normalizer.StringNormalizer;

public class NotePojo extends Pojo {
    public static final String SCHEME = "note://";

    public final int lineIndex;
    @NonNull
    public final String timestamp;
    @NonNull
    public final String noteText;
    public final boolean isCaptureAction;
    public final boolean isEmptyNotice;
    @NonNull
    public final StringNormalizer.Result normalizedTimestamp;

    public NotePojo(
            @NonNull String id,
            int lineIndex,
            @NonNull String title,
            @NonNull String timestamp,
            @NonNull String noteText,
            boolean isCaptureAction,
            boolean isEmptyNotice) {
        super(id);
        setName(title);
        this.lineIndex = lineIndex;
        this.timestamp = timestamp;
        this.noteText = noteText;
        this.isCaptureAction = isCaptureAction;
        this.isEmptyNotice = isEmptyNotice;
        this.normalizedTimestamp = StringNormalizer.normalizeWithResult(timestamp, false);
    }

    public static NotePojo captureAction(@NonNull String label, @NonNull String text, @NonNull String subtitle) {
        return new NotePojo(SCHEME + "__capture__/" + text, -1, label, subtitle, text, true, false);
    }

    public static NotePojo emptyNotice(@NonNull String title, @NonNull String subtitle) {
        return new NotePojo(SCHEME + "__empty__", -1, title, subtitle, "", false, true);
    }
}
