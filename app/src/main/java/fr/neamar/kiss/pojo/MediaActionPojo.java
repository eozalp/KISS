package fr.neamar.kiss.pojo;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;

import java.util.Locale;

public class MediaActionPojo extends Pojo {
    public static final String SCHEME = "media://";

    public enum ActionType {
        NOW_PLAYING,
        PLAY_PAUSE,
        NEXT,
        PREVIOUS,
        NO_MEDIA,
        PERMISSION_PROMPT
    }

    @NonNull
    public final ActionType actionType;
    @NonNull
    public final String subtitle;
    @NonNull
    public final String packageName;
    @DrawableRes
    public final int iconRes;

    public MediaActionPojo(
            @NonNull ActionType actionType,
            @NonNull String label,
            @NonNull String subtitle,
            @NonNull String packageName,
            @DrawableRes int iconRes) {
        super(SCHEME + actionType.name().toLowerCase(Locale.ROOT));
        setName(label);
        this.actionType = actionType;
        this.subtitle = subtitle;
        this.packageName = packageName;
        this.iconRes = iconRes;
    }
}
