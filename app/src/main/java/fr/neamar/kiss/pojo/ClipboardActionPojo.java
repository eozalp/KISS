package fr.neamar.kiss.pojo;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;

public class ClipboardActionPojo extends Pojo {
    public static final String SCHEME = "clip://";

    public enum ActionType {
        PASTE_TO_SEARCH,
        OPEN_URL,
        CALL,
        SMS,
        EMAIL,
        WEB_SEARCH,
        SHARE,
        CLEAR,
        EMPTY
    }

    @NonNull
    public final ActionType actionType;
    @NonNull
    public final String previewText;
    @NonNull
    public final String rawClipText;
    @DrawableRes
    public final int iconRes;

    public ClipboardActionPojo(
            @NonNull ActionType actionType,
            @NonNull String label,
            @NonNull String previewText,
            @NonNull String rawClipText,
            @DrawableRes int iconRes) {
        super(SCHEME + actionType.name().toLowerCase(java.util.Locale.ROOT));
        setName(label);
        this.actionType = actionType;
        this.previewText = previewText;
        this.rawClipText = rawClipText;
        this.iconRes = iconRes;
    }
}
