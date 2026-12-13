package fr.neamar.kiss.command;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import fr.neamar.kiss.R;

/**
 * Automatically analyzes installed apps, intents, and built-in capabilities to build
 * a curated, jargon-free Action Garden for the user to browse, search, and enable in 1 tap.
 */
public final class ActionGardenCatalog {
    public enum Category {
        MACROS,
        EVERYDAY,
        SEND_TO_APP,
        TEXT_TOOLS,
        SEARCH_IN_APP
    }

    public static final class GardenItem {
        @NonNull
        public final String id;
        @NonNull
        public final Category category;
        @NonNull
        public final String title;
        @NonNull
        public final String description;
        @NonNull
        public final String suggestedTrigger;
        @NonNull
        public final CustomVerb templateVerb;
        @Nullable
        public final String iconPackage;
        @DrawableRes
        public final int fallbackIconRes;
        @Nullable
        public CustomVerb activeVerb;

        public GardenItem(
                @NonNull String id,
                @NonNull Category category,
                @NonNull String title,
                @NonNull String description,
                @NonNull String suggestedTrigger,
                @NonNull CustomVerb templateVerb,
                @Nullable String iconPackage,
                @DrawableRes int fallbackIconRes) {
            this.id = id;
            this.category = category;
            this.title = title;
            this.description = description;
            this.suggestedTrigger = suggestedTrigger;
            this.templateVerb = templateVerb;
            this.iconPackage = iconPackage;
            this.fallbackIconRes = fallbackIconRes;
        }

        public boolean isActive() {
            return activeVerb != null;
        }

        @NonNull
        public String getDisplayTrigger() {
            return activeVerb != null ? activeVerb.trigger : suggestedTrigger;
        }
    }

    private ActionGardenCatalog() {
    }

    @NonNull
    public static List<GardenItem> discoverAll(@NonNull Context context) {
        List<GardenItem> items = new ArrayList<>();
        List<CustomVerb> savedVerbs = CustomVerbsStore.load(context);

        // 1. Smart Macros (always available, zero setup)
        items.add(new GardenItem(
                "macro:save", Category.MACROS,
                "Save clipboard to notes",
                "Instantly save whatever you copied into your quick notes",
                "save",
                new CustomVerb("save", "Save to notes", CustomVerb.Mode.MACRO, "", null, null,
                        "", "", "", VerbIntentBuilder.MACRO_SAVE_CLIPBOARD_TO_NOTE),
                null, R.drawable.ic_functions
        ));
        items.add(new GardenItem(
                "macro:clean", Category.MACROS,
                "Clean desk",
                "Clear your clipboard and dismiss all notifications in one tap",
                "clean",
                new CustomVerb("clean", "Clean desk", CustomVerb.Mode.MACRO, "", null, null,
                        "", "", "", VerbIntentBuilder.MACRO_CLEAR_CLIPBOARD + "," + VerbIntentBuilder.MACRO_DISMISS_NOTIFICATIONS),
                null, R.drawable.ic_check
        ));
        items.add(new GardenItem(
                "macro:focus", Category.MACROS,
                "Focus mode",
                "Pause playing music and clear notifications so you can focus",
                "focus",
                new CustomVerb("focus", "Focus mode", CustomVerb.Mode.MACRO, "", null, null,
                        "", "", "", VerbIntentBuilder.MACRO_PAUSE_MEDIA + "," + VerbIntentBuilder.MACRO_DISMISS_NOTIFICATIONS),
                null, R.drawable.setting_volume
        ));

        // 2. Everyday Quick Actions
        addEverydayIfSupported(context, items, "everyday:map", "Open in Maps",
                "Find any place or address right in your Maps app", "map",
                "geo:0,0?q={q}", R.drawable.ic_public);
        addEverydayIfSupported(context, items, "everyday:sms", "Send SMS",
                "Type a number and message to start a text right away", "sms",
                "smsto:{1}?body={2}", R.drawable.ic_message);
        addEverydayIfSupported(context, items, "everyday:mail", "Send Email",
                "Start an email to any address with a subject", "mail",
                "mailto:{1}?subject={2}", R.drawable.ic_message);
        addEverydayIfSupported(context, items, "everyday:call", "Quick Call",
                "Jump straight to the dialer with any number", "call",
                "tel:{q}", R.drawable.ic_phone);
        addEverydayIfSupported(context, items, "everyday:yt", "YouTube Search",
                "Search videos on YouTube directly from your home screen", "yt",
                "https://www.youtube.com/results?search_query={q}", R.drawable.ic_search);
        addEverydayIfSupported(context, items, "everyday:tr", "Quick Translate",
                "Translate words or sentences instantly", "tr",
                "https://translate.google.com/?text={q}", R.drawable.ic_public);

        // 3. Auto-discovered Text Tools (ACTION_PROCESS_TEXT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent processIntent = new Intent(Intent.ACTION_PROCESS_TEXT);
            processIntent.setType("text/plain");
            discoverAppsForIntent(context, processIntent, Category.TEXT_TOOLS, CustomVerb.Mode.PROCESS_TEXT,
                    "Use %s on text", "Send words straight into %s", items);
        }

        // 4. Auto-discovered In-App Search (ACTION_SEARCH)
        Intent searchIntent = new Intent(Intent.ACTION_SEARCH);
        discoverAppsForIntent(context, searchIntent, Category.SEARCH_IN_APP, CustomVerb.Mode.SEARCH,
                "Search in %s", "Jump directly into %s search", items);

        // 5. Auto-discovered Share / Send to App (ACTION_SEND text/plain)
        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType("text/plain");
        discoverAppsForIntent(context, sendIntent, Category.SEND_TO_APP, CustomVerb.Mode.SEND_TEXT,
                "Send to %s", "Share or send text directly into %s", items);

        // Match existing user-enabled verbs to discovered garden items
        Set<String> matchedSavedTriggers = new HashSet<>();
        for (GardenItem item : items) {
            for (CustomVerb saved : savedVerbs) {
                if (matchesVerb(item, saved)) {
                    item.activeVerb = saved;
                    matchedSavedTriggers.add(saved.trigger);
                    break;
                }
            }
        }

        // Include any extra custom verbs the user created manually so they're always visible & editable
        for (CustomVerb saved : savedVerbs) {
            if (!matchedSavedTriggers.contains(saved.trigger)) {
                GardenItem custom = new GardenItem(
                        "custom:" + saved.trigger,
                        saved.mode == CustomVerb.Mode.MACRO ? Category.MACROS : Category.EVERYDAY,
                        saved.label,
                        "Custom action • ." + saved.trigger,
                        saved.trigger,
                        saved,
                        saved.targetPackage,
                        R.drawable.ic_public
                );
                custom.activeVerb = saved;
                items.add(0, custom);
            }
        }

        return items;
    }

    private static void addEverydayIfSupported(
            @NonNull Context context,
            @NonNull List<GardenItem> out,
            @NonNull String id,
            @NonNull String title,
            @NonNull String desc,
            @NonNull String trigger,
            @NonNull String template,
            @DrawableRes int iconRes) {
        CustomVerb verb = new CustomVerb(trigger, title, CustomVerb.Mode.URI_TEMPLATE, template, null, null);
        Intent probe = VerbIntentBuilder.buildIntent(verb, "test");
        if (!VerbIntentBuilder.queryHandlers(context, probe).isEmpty()) {
            out.add(new GardenItem(id, Category.EVERYDAY, title, desc, trigger, verb, null, iconRes));
        }
    }

    private static void discoverAppsForIntent(
            @NonNull Context context,
            @NonNull Intent intent,
            @NonNull Category category,
            @NonNull CustomVerb.Mode mode,
            @NonNull String titleFormat,
            @NonNull String descFormat,
            @NonNull List<GardenItem> out) {
        PackageManager pm = context.getPackageManager();
        List<ResolveInfo> handlers = VerbIntentBuilder.queryHandlers(context, intent);
        String selfPkg = context.getPackageName();

        Map<String, ResolveInfo> byPackage = new HashMap<>();
        for (ResolveInfo info : handlers) {
            if (info.activityInfo == null) {
                continue;
            }
            String pkg = info.activityInfo.packageName;
            if (selfPkg.equals(pkg) || byPackage.containsKey(pkg)) {
                continue;
            }
            byPackage.put(pkg, info);
        }

        List<ResolveInfo> unique = new ArrayList<>(byPackage.values());
        unique.sort(Comparator.comparing(ri -> {
            CharSequence lbl = ri.loadLabel(pm);
            return lbl != null ? lbl.toString().toLowerCase(Locale.ROOT) : ri.activityInfo.packageName;
        }));

        for (ResolveInfo info : unique) {
            String pkg = info.activityInfo.packageName;
            String act = info.activityInfo.name;
            CharSequence rawLabel = info.loadLabel(pm);
            String appLabel = (rawLabel != null && !rawLabel.toString().trim().isEmpty())
                    ? rawLabel.toString().trim()
                    : pkg;

            String suggested = suggestTrigger(appLabel);
            String title = String.format(Locale.getDefault(), titleFormat, appLabel);
            String desc = String.format(Locale.getDefault(), descFormat, appLabel);
            CustomVerb verb = new CustomVerb(suggested, title, mode, "", pkg, act);
            out.add(new GardenItem(
                    mode.name() + ":" + pkg,
                    category,
                    title,
                    desc,
                    suggested,
                    verb,
                    pkg,
                    R.drawable.setting_apps
            ));
        }
    }

    private static boolean matchesVerb(@NonNull GardenItem item, @NonNull CustomVerb saved) {
        if (item.templateVerb.mode != saved.mode) {
            return false;
        }
        if (saved.mode == CustomVerb.Mode.MACRO) {
            return item.templateVerb.macroSteps.equals(saved.macroSteps);
        }
        if (item.templateVerb.targetPackage != null) {
            return item.templateVerb.targetPackage.equals(saved.targetPackage);
        }
        return !item.templateVerb.template.isEmpty() && item.templateVerb.template.equals(saved.template);
    }

    @NonNull
    public static String suggestTrigger(@NonNull String appName) {
        String lower = appName.toLowerCase(Locale.ROOT);
        if (lower.contains("whatsapp")) return "wa";
        if (lower.contains("telegram")) return "tg";
        if (lower.contains("obsidian")) return "obs";
        if (lower.contains("translate")) return "tr";
        if (lower.contains("spotify")) return "sp";
        if (lower.contains("youtube")) return "yt";
        if (lower.contains("gmail")) return "gm";
        if (lower.contains("chrome")) return "ch";
        if (lower.contains("firefox")) return "ff";
        if (lower.contains("keep")) return "kp";
        if (lower.contains("notion")) return "nt";
        if (lower.contains("signal")) return "sg";

        StringBuilder cleaned = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (c >= 'a' && c <= 'z') {
                cleaned.append(c);
            }
        }
        String base = cleaned.length() == 0 ? "act" : cleaned.substring(0, Math.min(4, cleaned.length()));
        if (CustomVerbsStore.isReservedTrigger(base)) {
            base = base + "x";
        }
        return base;
    }
}
