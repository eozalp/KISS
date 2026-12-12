package fr.neamar.kiss.pojo;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public class CommandPojo extends Pojo {
    public static final String SCHEME = "command://";

    @NonNull
    public final String subtitle;
    @NonNull
    public final String fillQuery;
    @DrawableRes
    public final int iconRes;
    @Nullable
    public final String settingsTarget;

    public CommandPojo(
            @NonNull String id,
            @NonNull String title,
            @NonNull String subtitle,
            @NonNull String fillQuery,
            @DrawableRes int iconRes) {
        this(id, title, subtitle, fillQuery, iconRes, null);
    }

    public CommandPojo(
            @NonNull String id,
            @NonNull String title,
            @NonNull String subtitle,
            @NonNull String fillQuery,
            @DrawableRes int iconRes,
            @Nullable String settingsTarget) {
        super(id);
        setName(title);
        this.subtitle = subtitle;
        this.fillQuery = fillQuery;
        this.iconRes = iconRes;
        this.settingsTarget = settingsTarget;
    }
}
