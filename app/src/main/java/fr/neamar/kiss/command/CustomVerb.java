package fr.neamar.kiss.command;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;

public final class CustomVerb {
    public enum Mode {
        SEND_TEXT,
        PROCESS_TEXT,
        SEARCH,
        URI_TEMPLATE,
        CUSTOM_INTENT,
        MACRO,
        SYSTEM_NERVE,
        APP_SHORTCUT,
        MEDIA_PLAY
    }

    @NonNull
    public final String trigger;
    @NonNull
    public final String label;
    @NonNull
    public final Mode mode;
    @NonNull
    public final String template;
    @Nullable
    public final String targetPackage;
    @Nullable
    public final String targetActivity;
    @NonNull
    public final String customAction;
    @NonNull
    public final String mimeType;
    @NonNull
    public final String extrasSpec;
    @NonNull
    public final String macroSteps;

    public CustomVerb(
            @NonNull String trigger,
            @NonNull String label,
            @NonNull Mode mode,
            @NonNull String template,
            @Nullable String targetPackage,
            @Nullable String targetActivity) {
        this(trigger, label, mode, template, targetPackage, targetActivity, "", "", "", "");
    }

    public CustomVerb(
            @NonNull String trigger,
            @NonNull String label,
            @NonNull Mode mode,
            @NonNull String template,
            @Nullable String targetPackage,
            @Nullable String targetActivity,
            @NonNull String customAction,
            @NonNull String mimeType,
            @NonNull String extrasSpec,
            @NonNull String macroSteps) {
        this.trigger = trigger.trim().toLowerCase(Locale.ROOT);
        this.label = label.trim().isEmpty() ? this.trigger : label.trim();
        this.mode = mode;
        this.template = template.trim();
        this.targetPackage = (targetPackage != null && !targetPackage.trim().isEmpty()) ? targetPackage.trim() : null;
        this.targetActivity = (targetActivity != null && !targetActivity.trim().isEmpty()) ? targetActivity.trim() : null;
        this.customAction = customAction.trim();
        this.mimeType = mimeType.trim();
        this.extrasSpec = extrasSpec.trim();
        this.macroSteps = macroSteps.trim();
    }

    public boolean matchesPrefix(@NonNull String prefix) {
        return prefix.isEmpty() || trigger.startsWith(prefix);
    }
}
