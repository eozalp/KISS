package fr.neamar.kiss.pojo;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import fr.neamar.kiss.command.ActionGardenCatalog;
import fr.neamar.kiss.command.CustomVerb;

/**
 * Live mined app capability row for the .a (App Actions) domain.
 */
public class AppActionPojo extends Pojo {
    public static final String SCHEME = "appaction://";

    @NonNull
    public final ActionGardenCatalog.Category category;
    @NonNull
    public final String subtitle;
    @NonNull
    public final CustomVerb verb;
    @NonNull
    public final String payload;
    @NonNull
    public final String suggestedTrigger;
    @Nullable
    public final String iconPackage;
    @DrawableRes
    public final int fallbackIconRes;

    public AppActionPojo(
            @NonNull String id,
            @NonNull String title,
            @NonNull String subtitle,
            @NonNull ActionGardenCatalog.Category category,
            @NonNull CustomVerb verb,
            @NonNull String payload,
            @NonNull String suggestedTrigger,
            @Nullable String iconPackage,
            @DrawableRes int fallbackIconRes) {
        super(id);
        setName(title);
        this.subtitle = subtitle;
        this.category = category;
        this.verb = verb;
        this.payload = payload;
        this.suggestedTrigger = suggestedTrigger;
        this.iconPackage = iconPackage;
        this.fallbackIconRes = fallbackIconRes;
    }
}
