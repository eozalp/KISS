package fr.neamar.kiss.command;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;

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
import fr.neamar.kiss.utils.ShortcutUtil;

/**
 * Automatically analyzes installed apps, deep app shortcuts, intents, hardware controls,
 * and system settings to build a complete, jargon-free Action Garden.
 */
public final class ActionGardenCatalog {
    public enum Category {
        SYSTEM,
        APP_SHORTCUTS,
        DEEP_SCREENS,
        MEDIA_PLAY,
        MACROS,
        EVERYDAY,
        SEND_TO_APP,
        TEXT_TOOLS,
        SEARCH_IN_APP,
        CREATE_CAPTURE,
        URI_HANDLERS,
        FILE_HANDLERS,
        QS_TILES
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

    private static final long CAPABILITY_CACHE_TTL_MS = 5L * 60L * 1000L;
    private static final Object CACHE_LOCK = new Object();
    @Nullable
    private static volatile List<GardenItem> cachedAppCapabilities;
    private static volatile long cachedAtMs = 0L;

    private ActionGardenCatalog() {
    }

    public static void invalidateCache() {
        synchronized (CACHE_LOCK) {
            cachedAppCapabilities = null;
            cachedAtMs = 0L;
        }
    }

    /**
     * Fast, 5-minute cached mine of every installed app's OS-registered capabilities
     * (shortcuts, in-app search, media play, send-to-app, text tools, create/capture,
     * deep screens, and URI scheme handlers) for the live .a App Actions domain.
     */
    @NonNull
    public static List<GardenItem> discoverAppCapabilitiesCached(@NonNull Context context) {
        long now = System.currentTimeMillis();
        List<GardenItem> current = cachedAppCapabilities;
        if (current != null && (now - cachedAtMs) < CAPABILITY_CACHE_TTL_MS) {
            return current;
        }
        synchronized (CACHE_LOCK) {
            current = cachedAppCapabilities;
            if (current != null && (System.currentTimeMillis() - cachedAtMs) < CAPABILITY_CACHE_TTL_MS) {
                return current;
            }
            List<GardenItem> mined = new ArrayList<>();
            runSafely(() -> discoverAppDeepShortcuts(context, mined));

            runSafely(() -> {
                Intent playIntent = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH);
                discoverAppsForIntent(context, playIntent, Category.MEDIA_PLAY, CustomVerb.Mode.MEDIA_PLAY,
                        "Play in %s", "Search & play music or audio directly in %s", mined);
            });

            runSafely(() -> {
                Intent searchIntent = new Intent(Intent.ACTION_SEARCH);
                discoverAppsForIntent(context, searchIntent, Category.SEARCH_IN_APP, CustomVerb.Mode.SEARCH,
                        "Search in %s", "Jump directly into %s search", mined);
            });

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                runSafely(() -> {
                    Intent processIntent = new Intent(Intent.ACTION_PROCESS_TEXT);
                    processIntent.setType("text/plain");
                    discoverAppsForIntent(context, processIntent, Category.TEXT_TOOLS, CustomVerb.Mode.PROCESS_TEXT,
                            "Use %s on text", "Process words straight in %s", mined);
                });
            }

            runSafely(() -> {
                Intent sendIntent = new Intent(Intent.ACTION_SEND);
                sendIntent.setType("text/plain");
                discoverAppsForIntent(context, sendIntent, Category.SEND_TO_APP, CustomVerb.Mode.SEND_TEXT,
                        "Send to %s", "Share or send text directly into %s", mined);
            });

            runSafely(() -> discoverCreateCaptureActions(context, mined));
            runSafely(() -> discoverUriSchemeHandlers(context, mined));
            runSafely(() -> discoverFileTypeHandlers(context, mined));
            runSafely(() -> discoverQuickSettingsTiles(context, mined));
            runSafely(() -> discoverTermuxShortcuts(context, mined));
            runSafely(() -> discoverDeepAppScreens(context, mined));
            runSafely(() -> discoverSpecializedAppNerves(context, mined));

            cachedAppCapabilities = java.util.Collections.unmodifiableList(mined);
            cachedAtMs = System.currentTimeMillis();
            return cachedAppCapabilities;
        }
    }

    private static void runSafely(@NonNull Runnable task) {
        try {
            task.run();
        } catch (RuntimeException ignored) {
        }
    }

    @NonNull
    public static List<GardenItem> discoverAll(@NonNull Context context) {
        List<GardenItem> items = new ArrayList<>();
        List<CustomVerb> savedVerbs = CustomVerbsStore.load(context);

        // 1. System Nerves (Hardware controls, Quick Panels, Deep Android Settings)
        discoverSystemNerves(context, items);

        // 2. Smart Macros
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
        items.add(new GardenItem(
                "macro:night", Category.MACROS,
                "Night / Bedtime",
                "Pause media, silence ringer, and clear notifications in one tap",
                "night",
                new CustomVerb("night", "Night mode", CustomVerb.Mode.MACRO, "", null, null,
                        "", "", "", VerbIntentBuilder.MACRO_PAUSE_MEDIA + "," + VerbIntentBuilder.MACRO_SILENT_RINGER + "," + VerbIntentBuilder.MACRO_DISMISS_NOTIFICATIONS),
                null, R.drawable.setting_battery_saver
        ));
        items.add(new GardenItem(
                "macro:meet", Category.MACROS,
                "Meeting mode",
                "Pause media, switch to vibrate, and clear distractions",
                "meet",
                new CustomVerb("meet", "Meeting mode", CustomVerb.Mode.MACRO, "", null, null,
                        "", "", "", VerbIntentBuilder.MACRO_PAUSE_MEDIA + "," + VerbIntentBuilder.MACRO_VIBRATE_RINGER + "," + VerbIntentBuilder.MACRO_DISMISS_NOTIFICATIONS),
                null, R.drawable.setting_volume
        ));
        items.add(new GardenItem(
                "macro:cine", Category.MACROS,
                "Cinema / DND",
                "Pause media, toggle Do Not Disturb, and mute media",
                "cine",
                new CustomVerb("cine", "Cinema / DND", CustomVerb.Mode.MACRO, "", null, null,
                        "", "", "", VerbIntentBuilder.MACRO_PAUSE_MEDIA + "," + VerbIntentBuilder.MACRO_TOGGLE_DND + "," + VerbIntentBuilder.MACRO_MUTE_MEDIA),
                null, R.drawable.setting_display
        ));
        items.add(new GardenItem(
                "macro:stash", Category.MACROS,
                "Stash clipboard",
                "Save clipboard to .i notes and wipe clipboard clean",
                "stash",
                new CustomVerb("stash", "Stash clipboard", CustomVerb.Mode.MACRO, "", null, null,
                        "", "", "", VerbIntentBuilder.MACRO_SAVE_CLIPBOARD_TO_NOTE + "," + VerbIntentBuilder.MACRO_CLEAR_CLIPBOARD),
                null, R.drawable.ic_functions
        ));
        items.add(new GardenItem(
                "macro:sun", Category.MACROS,
                "Outdoor / Sunlight",
                "Max screen brightness and restore normal ringer for outdoors",
                "sun",
                new CustomVerb("sun", "Outdoor mode", CustomVerb.Mode.MACRO, "", null, null,
                        "", "", "", VerbIntentBuilder.MACRO_BRIGHT_HIGH + "," + VerbIntentBuilder.MACRO_NORMAL_RINGER),
                null, R.drawable.setting_display
        ));
        items.add(new GardenItem(
                "macro:read", Category.MACROS,
                "Reading mode",
                "Dim brightness, keep screen awake 10m, and toggle Do Not Disturb",
                "read",
                new CustomVerb("read", "Reading mode", CustomVerb.Mode.MACRO, "", null, null,
                        "", "", "", VerbIntentBuilder.MACRO_BRIGHT_LOW + "," + VerbIntentBuilder.MACRO_AWAKE_TOGGLE + "," + VerbIntentBuilder.MACRO_TOGGLE_DND),
                null, R.drawable.setting_display
        ));
        items.add(new GardenItem(
                "macro:morning", Category.MACROS,
                "Morning start",
                "Switch to auto-brightness and restore normal ringer",
                "morn",
                new CustomVerb("morn", "Morning start", CustomVerb.Mode.MACRO, "", null, null,
                        "", "", "", VerbIntentBuilder.MACRO_BRIGHT_AUTO + "," + VerbIntentBuilder.MACRO_NORMAL_RINGER),
                null, R.drawable.setting_display
        ));

        // 3. Everyday Quick Actions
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
        addEverydayIfSupported(context, items, "everyday:wiki", "Wikipedia",
                "Look up any topic directly on Wikipedia", "wiki",
                "https://en.wikipedia.org/wiki/Special:Search?search={q}", R.drawable.ic_search);
        addEverydayIfSupported(context, items, "everyday:gh", "GitHub Search",
                "Search repositories and code on GitHub", "gh",
                "https://github.com/search?q={q}", R.drawable.setting_dev);
        addEverydayIfSupported(context, items, "everyday:weather", "Weather",
                "Check the forecast for any city", "wth",
                "https://www.google.com/search?q=weather+{q}", R.drawable.setting_display);
        addEverydayIfSupported(context, items, "everyday:rd", "Reddit Search",
                "Search discussions on Reddit", "rd",
                "https://www.reddit.com/search/?q={q}", R.drawable.ic_message);

        // 4. Deep App Shortcuts (every app's internal actions: Keep New Note, Chrome Incognito, etc.)
        discoverAppDeepShortcuts(context, items);

        // 4b. Media Play From Search (Spotify, YouTube Music, VLC, Podcasts, etc.)
        Intent playIntent = new Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH);
        discoverAppsForIntent(context, playIntent, Category.MEDIA_PLAY, CustomVerb.Mode.MEDIA_PLAY,
                "Play in %s", "Search & play music or audio directly in %s", items);

        // 4c. Exported Deep App Screens (QR scanners, Downloads, Compose, Bookmarks, Settings, etc.)
        discoverDeepAppScreens(context, items);

        // 4d. Per-App Specialized Capabilities (Maps, Email, Browser, Create Note)
        discoverSpecializedAppNerves(context, items);

        // 5. Auto-discovered Text Tools (ACTION_PROCESS_TEXT)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Intent processIntent = new Intent(Intent.ACTION_PROCESS_TEXT);
            processIntent.setType("text/plain");
            discoverAppsForIntent(context, processIntent, Category.TEXT_TOOLS, CustomVerb.Mode.PROCESS_TEXT,
                    "Use %s on text", "Send words straight into %s", items);
        }

        // 6. Auto-discovered In-App Search (ACTION_SEARCH)
        Intent searchIntent = new Intent(Intent.ACTION_SEARCH);
        discoverAppsForIntent(context, searchIntent, Category.SEARCH_IN_APP, CustomVerb.Mode.SEARCH,
                "Search in %s", "Jump directly into %s search", items);

        // 7. Auto-discovered Share / Send to App (ACTION_SEND text/plain, package-bound for reliability)
        Intent sendIntent = new Intent(Intent.ACTION_SEND);
        sendIntent.setType("text/plain");
        discoverAppsForIntent(context, sendIntent, Category.SEND_TO_APP, CustomVerb.Mode.SEND_TEXT,
                "Send to %s", "Share or send text directly into %s", items);

        // 8. Auto-discovered Create / Capture & URI Scheme Handlers
        discoverCreateCaptureActions(context, items);
        discoverUriSchemeHandlers(context, items);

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

        // Keep any custom user verbs visible & editable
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

    private static void discoverSystemNerves(@NonNull Context context, @NonNull List<GardenItem> out) {
        PackageManager pm = context.getPackageManager();

        // Hardware & direct controls
        if (pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
            addSystemNerve(out, SystemNerves.NERVE_TORCH, "Flashlight",
                    "Turn your phone flashlight on or off immediately", "torch", R.drawable.setting_display);
        }
        addSystemNerve(out, SystemNerves.NERVE_SILENT, "Silent mode",
                "Switch ringer straight to silent", "silent", R.drawable.setting_volume);
        addSystemNerve(out, SystemNerves.NERVE_VIBRATE, "Vibrate mode",
                "Switch ringer straight to vibrate", "vib", R.drawable.setting_volume);
        addSystemNerve(out, SystemNerves.NERVE_NORMAL, "Normal ringer",
                "Restore normal sound & ringer", "ring", R.drawable.setting_volume);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            addSystemNerve(out, SystemNerves.NERVE_DND_TOGGLE, "Do Not Disturb",
                    "Toggle Do Not Disturb mode on or off", "dnd", R.drawable.setting_volume);
        }
        addSystemNerve(out, SystemNerves.NERVE_ROTATE_TOGGLE, "Auto-rotate screen",
                "Toggle screen auto-rotation on or off", "rot", R.drawable.setting_display);
        addSystemNerve(out, SystemNerves.NERVE_MUTE_MEDIA, "Mute / Unmute media",
                "Instantly mute or unmute media audio", "mute", R.drawable.setting_volume);
        addSystemNerve(out, SystemNerves.NERVE_VOL_UP, "Volume up",
                "Raise media volume with on-screen slider", "vu", R.drawable.setting_volume);
        addSystemNerve(out, SystemNerves.NERVE_VOL_DOWN, "Volume down",
                "Lower media volume with on-screen slider", "vd", R.drawable.setting_volume);
        addSystemNerve(out, SystemNerves.NERVE_MEDIA_NEXT, "Next track",
                "Skip to the next song or podcast chapter", "next", R.drawable.setting_volume);
        addSystemNerve(out, SystemNerves.NERVE_MEDIA_PREV, "Previous track",
                "Jump back to the previous track", "prev", R.drawable.setting_volume);
        addSystemNerve(out, SystemNerves.NERVE_MEDIA_STOP, "Pause / Stop media",
                "Immediately pause active audio playback", "stop", R.drawable.setting_volume);
        addSystemNerve(out, SystemNerves.NERVE_BRIGHT_LOW, "Dim brightness (15%)",
                "Drop screen brightness for dark rooms or reading", "dim", R.drawable.setting_display);
        addSystemNerve(out, SystemNerves.NERVE_BRIGHT_HIGH, "Max brightness (100%)",
                "Boost screen brightness for bright sunlight", "maxb", R.drawable.setting_display);
        addSystemNerve(out, SystemNerves.NERVE_BRIGHT_AUTO, "Auto brightness",
                "Restore adaptive automatic screen brightness", "bauto", R.drawable.setting_display);
        addSystemNerve(out, SystemNerves.NERVE_AWAKE_TOGGLE, "Keep screen awake (10m)",
                "Toggle screen timeout between 10 minutes and 1 minute", "awake", R.drawable.setting_display);
        addSystemNerve(out, SystemNerves.NERVE_BATTERY_INFO, "Battery & thermal status",
                "Read live battery %, charging state, and temperature", "bstat", R.drawable.setting_battery);
        addSystemNerve(out, SystemNerves.NERVE_STORAGE_INFO, "Free storage check",
                "Check available internal storage right in a toast", "space", R.drawable.setting_storage);
        addSystemNerve(out, SystemNerves.NERVE_LOCAL_IP, "Copy local IP address",
                "Read your Wi-Fi / LAN IPv4 address and copy it", "ip", R.drawable.setting_wifi);
        addSystemNerve(out, SystemNerves.NERVE_COPY_TIMESTAMP, "Copy timestamp",
                "Copy current date & time (YYYY-MM-DD HH:MM) to clipboard", "now", R.drawable.ic_timer);
        addSystemNerve(out, SystemNerves.NERVE_LOCK, "Lock screen",
                "Lock your phone screen immediately", "lock", R.drawable.setting_accessibility);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            addSystemNerve(out, SystemNerves.NERVE_SCREENSHOT, "Take screenshot",
                    "Capture your screen right away", "shot", R.drawable.setting_display);
        }
        addSystemNerve(out, SystemNerves.NERVE_NOTIF_SHADE, "Open notifications",
                "Pull down the notification shade", "shade", R.drawable.ic_message);
        addSystemNerve(out, SystemNerves.NERVE_QUICK_SETTINGS, "Open Quick Settings",
                "Pull down Android Quick Settings tiles", "qs", R.drawable.setting_connectivity);
        addSystemNerve(out, SystemNerves.NERVE_RECENTS, "Recent apps",
                "Open Android app switcher / recents overview", "rec", R.drawable.setting_apps);
        addSystemNerve(out, SystemNerves.NERVE_POWER_MENU, "Power menu",
                "Open Android power / restart dialog", "pwr", R.drawable.setting_battery);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            addSystemNerve(out, SystemNerves.NERVE_SPLIT_SCREEN, "Split screen",
                    "Toggle Android split-screen multitasking", "split", R.drawable.setting_display);
        }

        // Android 10+ Floating Quick Panels (zero leaving the launcher!)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            addSystemActionIfResolvable(context, out, "panel:internet", "Internet & Wi-Fi panel",
                    "Floating toggle for Wi-Fi and mobile data", "net",
                    Settings.Panel.ACTION_INTERNET_CONNECTIVITY, R.drawable.setting_wifi);
            addSystemActionIfResolvable(context, out, "panel:volume", "Volume sliders panel",
                    "Floating sliders for media, ring, and alarm volume", "vol",
                    Settings.Panel.ACTION_VOLUME, R.drawable.setting_volume);
            if (pm.hasSystemFeature(PackageManager.FEATURE_NFC)) {
                addSystemActionIfResolvable(context, out, "panel:nfc", "NFC quick panel",
                        "Floating toggle for NFC", "nfc",
                        Settings.Panel.ACTION_NFC, R.drawable.setting_nfc);
            }
        }

        // Deep Android Settings screens (auto-probed so only available ones show!)
        addSystemActionIfResolvable(context, out, "sys:wifi", "Wi-Fi settings",
                "Jump straight to Wi-Fi networks", "wifi", Settings.ACTION_WIFI_SETTINGS, R.drawable.setting_wifi);
        addSystemActionIfResolvable(context, out, "sys:bt", "Bluetooth settings",
                "Jump straight to paired Bluetooth devices", "bt", Settings.ACTION_BLUETOOTH_SETTINGS, R.drawable.setting_bluetooth);
        addSystemActionIfResolvable(context, out, "sys:bat", "Battery usage",
                "Check battery level and power usage", "bat", Intent.ACTION_POWER_USAGE_SUMMARY, R.drawable.setting_battery);
        addSystemActionIfResolvable(context, out, "sys:loc", "Location settings",
                "Toggle GPS and app location access", "loc", Settings.ACTION_LOCATION_SOURCE_SETTINGS, R.drawable.ic_public);
        addSystemActionIfResolvable(context, out, "sys:dev", "Developer options",
                "Jump straight into Android Developer options", "dev", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, R.drawable.setting_dev);
        addSystemActionIfResolvable(context, out, "sys:priv", "Privacy settings",
                "Manage permissions and privacy controls", "priv", Settings.ACTION_PRIVACY_SETTINGS, R.drawable.setting_info);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            addSystemActionIfResolvable(context, out, "sys:vpn", "VPN settings",
                    "Manage active VPN connections", "vpn", Settings.ACTION_VPN_SETTINGS, R.drawable.setting_vpn);
            addSystemActionIfResolvable(context, out, "sys:defapps", "Default apps",
                    "Change default browser, launcher, and phone apps", "def", Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, R.drawable.setting_apps);
        }
        addSystemActionIfResolvable(context, out, "sys:display", "Display settings",
                "Brightness, dark mode, and refresh rate", "disp", Settings.ACTION_DISPLAY_SETTINGS, R.drawable.setting_display);
        addSystemActionIfResolvable(context, out, "sys:sound", "Sound settings",
                "Ringtones, vibration, and Do Not Disturb", "snd", Settings.ACTION_SOUND_SETTINGS, R.drawable.setting_volume);
        addSystemActionIfResolvable(context, out, "sys:storage", "Storage manager",
                "Inspect storage space and free up room", "stor", Settings.ACTION_INTERNAL_STORAGE_SETTINGS, R.drawable.setting_storage);
        addSystemActionIfResolvable(context, out, "sys:cast", "Cast screen",
                "Connect to wireless displays and Chromecast", "cast", Settings.ACTION_CAST_SETTINGS, R.drawable.setting_cast);
        addSystemActionIfResolvable(context, out, "sys:lang", "Language & input",
                "Keyboard, spellcheck, and system languages", "lang", Settings.ACTION_LOCALE_SETTINGS, R.drawable.setting_accessibility);
        addSystemActionIfResolvable(context, out, "sys:datetime", "Date & time",
                "Time zone, 24-hour format, and automatic clock", "time", Settings.ACTION_DATE_SETTINGS, R.drawable.ic_timer);
        addSystemActionIfResolvable(context, out, "sys:apps", "All installed apps",
                "Jump straight to Android App Manager", "apps", Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS, R.drawable.setting_apps);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
            addSystemActionIfResolvable(context, out, "sys:batsaver", "Battery saver",
                    "Toggle and schedule Battery Saver", "saveb", Settings.ACTION_BATTERY_SAVER_SETTINGS, R.drawable.setting_battery_saver);
        }
        // Quick Capture & Clock Nerves
        addSystemActionIfResolvable(context, out, "cap:photo", "Quick Camera",
                "Launch camera straight into photo mode", "cam", MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, R.drawable.setting_display);
        addSystemActionIfResolvable(context, out, "cap:video", "Quick Video",
                "Launch camera straight into video recording", "vid", MediaStore.INTENT_ACTION_VIDEO_CAMERA, R.drawable.setting_display);
        addSystemActionIfResolvable(context, out, "cap:voice", "Voice Command",
                "Trigger your phone's voice assistant", "voice", Intent.ACTION_VOICE_COMMAND, R.drawable.setting_volume);
        addSystemActionIfResolvable(context, out, "cap:alarm", "Set Alarm",
                "Open your clock app to create a new alarm", "alarm", AlarmClock.ACTION_SET_ALARM, R.drawable.ic_timer);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            addSystemActionIfResolvable(context, out, "cap:alarms", "Show Alarms",
                    "View and toggle all your alarms", "alarms", AlarmClock.ACTION_SHOW_ALARMS, R.drawable.ic_timer);
            addSystemActionIfResolvable(context, out, "cap:timer", "Set Timer",
                    "Open your clock app to start a countdown timer", "timer", AlarmClock.ACTION_SET_TIMER, R.drawable.ic_timer);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            addSystemActionIfResolvable(context, out, "cap:timers", "Show Timers",
                    "View all active countdown timers", "timers", AlarmClock.ACTION_SHOW_TIMERS, R.drawable.ic_timer);
        }
        // Deep Android System Screens
        addSystemActionIfResolvable(context, out, "sys:air", "Airplane mode settings",
                "Jump to airplane & wireless toggles", "air", Settings.ACTION_AIRPLANE_MODE_SETTINGS, R.drawable.setting_airplane);
        addSystemActionIfResolvable(context, out, "sys:sec", "Security & biometrics",
                "Screen lock, fingerprint, and security settings", "sec", Settings.ACTION_SECURITY_SETTINGS, R.drawable.setting_info);
        addSystemActionIfResolvable(context, out, "sys:acc", "Accounts & sync",
                "Manage Google and app sync accounts", "acc", Settings.ACTION_SYNC_SETTINGS, R.drawable.setting_connectivity);
        addSystemActionIfResolvable(context, out, "sys:a11y", "Accessibility settings",
                "Accessibility services and display aids", "a11y", Settings.ACTION_ACCESSIBILITY_SETTINGS, R.drawable.setting_accessibility);
        addSystemActionIfResolvable(context, out, "sys:info", "About phone",
                "Android version, build number, and device info", "info", Settings.ACTION_DEVICE_INFO_SETTINGS, R.drawable.setting_info);
        addSystemActionIfResolvable(context, out, "sys:mobile", "Mobile network & SIM",
                "5G/LTE, roaming, and SIM card preferences", "sim", Settings.ACTION_DATA_ROAMING_SETTINGS, R.drawable.setting_connectivity);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            addSystemActionIfResolvable(context, out, "sys:nacc", "Notification access",
                    "Manage apps allowed to read notifications", "nacc", Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, R.drawable.ic_message);
            addSystemActionIfResolvable(context, out, "sys:ovr", "Display over other apps",
                    "Manage floating overlay permissions", "ovr", Settings.ACTION_MANAGE_OVERLAY_PERMISSION, R.drawable.setting_display);
            addSystemActionIfResolvable(context, out, "sys:batopt", "Battery optimization",
                    "Exempt apps from background battery restrictions", "bopt", Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS, R.drawable.setting_battery);
            addSystemActionIfResolvable(context, out, "sys:usage", "Usage access",
                    "Manage apps allowed to read app usage stats", "usage", Settings.ACTION_USAGE_ACCESS_SETTINGS, R.drawable.setting_info);
            addSystemActionIfResolvable(context, out, "sys:dndrules", "Do Not Disturb rules",
                    "Configure priority callers and DND schedules", "dndr", Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS, R.drawable.setting_volume);
            addSystemActionIfResolvable(context, out, "sys:vinput", "Default voice assistant",
                    "Choose your default digital assistant & voice input", "assist", Settings.ACTION_VOICE_INPUT_SETTINGS, R.drawable.setting_accessibility);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            addSystemActionIfResolvable(context, out, "sys:allnotif", "All app notifications",
                    "Manage notification channels across apps", "notifs", Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS, R.drawable.ic_message);
            addSystemActionIfResolvable(context, out, "sys:pip", "Picture-in-Picture",
                    "Manage apps allowed to float in mini-player windows", "pip", "android.settings.PICTURE_IN_PICTURE_SETTINGS", R.drawable.setting_display);
        }
        addSystemActionIfResolvable(context, out, "sys:nhist", "Notification history",
                "Browse dismissed and recent Android notifications", "nhist", "android.settings.NOTIFICATION_HISTORY", R.drawable.ic_message);
        addSystemActionIfResolvable(context, out, "sys:update", "System update",
                "Check for Android OS and security updates", "upd", "android.settings.SYSTEM_UPDATE_SETTINGS", R.drawable.setting_info);
    }

    private static void addSystemNerve(
            @NonNull List<GardenItem> out,
            @NonNull String nerveId,
            @NonNull String title,
            @NonNull String desc,
            @NonNull String trigger,
            @DrawableRes int iconRes) {
        CustomVerb verb = new CustomVerb(trigger, title, CustomVerb.Mode.SYSTEM_NERVE, nerveId, null, null);
        out.add(new GardenItem("nerve:" + nerveId, Category.SYSTEM, title, desc, trigger, verb, null, iconRes));
    }

    private static void addSystemActionIfResolvable(
            @NonNull Context context,
            @NonNull List<GardenItem> out,
            @NonNull String id,
            @NonNull String title,
            @NonNull String desc,
            @NonNull String trigger,
            @NonNull String intentAction,
            @DrawableRes int iconRes) {
        Intent probe = new Intent(intentAction);
        if (!VerbIntentBuilder.queryHandlers(context, probe).isEmpty()) {
            CustomVerb verb = new CustomVerb(trigger, title, CustomVerb.Mode.CUSTOM_INTENT, "", null, null,
                    intentAction, "", "", "");
            out.add(new GardenItem(id, Category.SYSTEM, title, desc, trigger, verb, null, iconRes));
        }
    }

    private static void discoverAppDeepShortcuts(@NonNull Context context, @NonNull List<GardenItem> out) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        List<ShortcutInfo> shortcuts;
        try {
            shortcuts = ShortcutUtil.getAllShortcuts(context);
        } catch (RuntimeException e) {
            return;
        }
        if (shortcuts == null || shortcuts.isEmpty()) {
            return;
        }

        PackageManager pm = context.getPackageManager();
        Set<String> seen = new HashSet<>();
        List<GardenItem> discovered = new ArrayList<>();

        for (ShortcutInfo info : shortcuts) {
            if (!info.isEnabled()) {
                continue;
            }
            String pkg = info.getPackage();
            String scId = info.getId();
            String uniqueKey = pkg + "/" + scId;
            if (seen.contains(uniqueKey)) {
                continue;
            }
            seen.add(uniqueKey);

            CharSequence shortLbl = info.getShortLabel();
            CharSequence longLbl = info.getLongLabel();
            String label = shortLbl != null && !shortLbl.toString().trim().isEmpty()
                    ? shortLbl.toString().trim()
                    : (longLbl != null ? longLbl.toString().trim() : "");
            if (label.isEmpty()) {
                continue;
            }

            String appName = resolveAppName(pm, pkg);
            String title = appName + ": " + label;
            String desc = "Jump directly into \"" + label + "\" inside " + appName;
            String suggested = suggestTrigger(label);

            CustomVerb verb = new CustomVerb(suggested, title, CustomVerb.Mode.APP_SHORTCUT, scId, pkg, null);
            discovered.add(new GardenItem(
                    "shortcut:" + uniqueKey,
                    Category.APP_SHORTCUTS,
                    title,
                    desc,
                    suggested,
                    verb,
                    pkg,
                    R.drawable.setting_apps
            ));
        }

        discovered.sort(Comparator.comparing(item -> item.title.toLowerCase(Locale.ROOT)));
        out.addAll(discovered);
    }

    private static final String[] DEEP_SCREEN_KEYWORDS = new String[]{
            "compose", "scan", "qr", "download", "bookmark", "setting", "create",
            "timer", "alarm", "stopwatch", "record", "note", "calc", "search", "backup", "history"
    };

    private static void discoverDeepAppScreens(@NonNull Context context, @NonNull List<GardenItem> out) {
        PackageManager pm = context.getPackageManager();
        String selfPkg = context.getPackageName();
        List<PackageInfo> packages;
        try {
            packages = pm.getInstalledPackages(PackageManager.GET_ACTIVITIES);
        } catch (RuntimeException e) {
            return;
        }

        List<GardenItem> discovered = new ArrayList<>();
        int maxDeepScreens = 80;

        for (PackageInfo pkgInfo : packages) {
            if (discovered.size() >= maxDeepScreens) {
                break;
            }
            if (pkgInfo.activities == null || selfPkg.equals(pkgInfo.packageName)) {
                continue;
            }
            ApplicationInfo appInfo = pkgInfo.applicationInfo;
            if (appInfo == null) {
                continue;
            }
            // Focus on user-installed & updated apps to avoid noisy low-level system stubs
            boolean isSystemOnly = (appInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (appInfo.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
            if (isSystemOnly) {
                continue;
            }

            String appName = resolveAppName(pm, pkgInfo.packageName);
            int perAppCount = 0;
            for (ActivityInfo ai : pkgInfo.activities) {
                if (perAppCount >= 3 || discovered.size() >= maxDeepScreens) {
                    break;
                }
                if (!ai.exported || !ai.enabled || ai.permission != null) {
                    continue;
                }
                String shortClass = ai.name.substring(ai.name.lastIndexOf('.') + 1);
                String lowerClass = shortClass.toLowerCase(Locale.ROOT);
                if (lowerClass.contains("main") || lowerClass.contains("launcher") || lowerClass.contains("splash")) {
                    continue;
                }
                if (!matchesDeepKeyword(lowerClass)) {
                    continue;
                }

                String humanScreen = prettifyActivityName(shortClass);
                if (humanScreen.isEmpty()) {
                    continue;
                }
                String title = appName + ": " + humanScreen;
                String desc = "Jump straight to " + humanScreen + " inside " + appName;
                String suggested = suggestTrigger(humanScreen);
                CustomVerb verb = new CustomVerb(
                        suggested, title, CustomVerb.Mode.CUSTOM_INTENT, "",
                        pkgInfo.packageName, ai.name, Intent.ACTION_MAIN, "", "", ""
                );
                discovered.add(new GardenItem(
                        "deep:" + pkgInfo.packageName + "/" + ai.name,
                        Category.DEEP_SCREENS,
                        title,
                        desc,
                        suggested,
                        verb,
                        pkgInfo.packageName,
                        R.drawable.setting_apps
                ));
                perAppCount++;
            }
        }

        discovered.sort(Comparator.comparing(item -> item.title.toLowerCase(Locale.ROOT)));
        out.addAll(discovered);
    }

    private static boolean matchesDeepKeyword(@NonNull String lowerClassName) {
        for (String kw : DEEP_SCREEN_KEYWORDS) {
            if (lowerClassName.contains(kw)) {
                return true;
            }
        }
        return false;
    }

    @NonNull
    public static String prettifyActivityName(@NonNull String simpleClassName) {
        String clean = simpleClassName
                .replace("Activity", "")
                .replace("Fragment", "")
                .replace("Screen", "")
                .replace("Dialog", "")
                .replace("_", " ")
                .trim();
        if (clean.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < clean.length(); i++) {
            char c = clean.charAt(i);
            if (i > 0 && Character.isUpperCase(c) && Character.isLowerCase(clean.charAt(i - 1))) {
                sb.append(' ');
            }
            sb.append(c);
        }
        return sb.toString().trim();
    }

    private static void discoverSpecializedAppNerves(@NonNull Context context, @NonNull List<GardenItem> out) {
        // 1. Per-app Map / Navigation handlers (Google Maps, OsmAnd, Waze, Organic Maps, etc.)
        Intent mapProbe = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=test"));
        discoverUriTemplateApps(context, mapProbe, "map", "geo:0,0?q={q}",
                "Navigate in %s", "Search places or directions directly in %s", out);

        // 2. Per-app Email compose handlers (Gmail, K-9, Thunderbird, Outlook, ProtonMail, etc.)
        Intent mailProbe = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:test@example.com"));
        discoverUriTemplateApps(context, mailProbe, "mail", "mailto:{1}?subject={2}",
                "Email via %s", "Compose an email directly in %s", out);

        // 3. Per-app Browser handlers (Chrome, Firefox, Brave, Vivaldi, DuckDuckGo, etc.)
        Intent webProbe = new Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"));
        discoverUriTemplateApps(context, webProbe, "web", "https://www.google.com/search?q={q}",
                "Browse in %s", "Open web search directly inside %s", out);

        // 4. Per-app Create Note handlers (Google Keep, Notes apps implementing GMS CREATE_NOTE)
        Intent noteProbe = new Intent("com.google.android.gms.actions.CREATE_NOTE");
        noteProbe.setType("text/plain");
        discoverCustomActionApps(context, noteProbe, "com.google.android.gms.actions.CREATE_NOTE", "text/plain",
                "android.intent.extra.TEXT={raw}",
                "New note in %s", "Create a new note directly inside %s", out);
    }

    private static void discoverUriTemplateApps(
            @NonNull Context context,
            @NonNull Intent probe,
            @NonNull String kindKey,
            @NonNull String uriTemplate,
            @NonNull String titleFormat,
            @NonNull String descFormat,
            @NonNull List<GardenItem> out) {
        PackageManager pm = context.getPackageManager();
        List<ResolveInfo> handlers = VerbIntentBuilder.queryHandlers(context, probe);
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
        unique.sort(Comparator.comparing(ri -> resolveAppName(pm, ri.activityInfo.packageName).toLowerCase(Locale.ROOT)));
        for (ResolveInfo info : unique) {
            String pkg = info.activityInfo.packageName;
            String appLabel = resolveAppName(pm, pkg);
            String suggested = suggestTrigger(appLabel);
            String title = String.format(Locale.getDefault(), titleFormat, appLabel);
            String desc = String.format(Locale.getDefault(), descFormat, appLabel);
            CustomVerb verb = new CustomVerb(suggested, title, CustomVerb.Mode.URI_TEMPLATE, uriTemplate, pkg, null);
            out.add(new GardenItem(
                    "spec:" + kindKey + ":" + pkg,
                    Category.EVERYDAY,
                    title,
                    desc,
                    suggested,
                    verb,
                    pkg,
                    R.drawable.ic_public
            ));
        }
    }

    private static void discoverCustomActionApps(
            @NonNull Context context,
            @NonNull Intent probe,
            @NonNull String action,
            @NonNull String mimeType,
            @NonNull String extrasSpec,
            @NonNull String titleFormat,
            @NonNull String descFormat,
            @NonNull List<GardenItem> out) {
        PackageManager pm = context.getPackageManager();
        List<ResolveInfo> handlers = VerbIntentBuilder.queryHandlers(context, probe);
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
        unique.sort(Comparator.comparing(ri -> resolveAppName(pm, ri.activityInfo.packageName).toLowerCase(Locale.ROOT)));
        for (ResolveInfo info : unique) {
            String pkg = info.activityInfo.packageName;
            String appLabel = resolveAppName(pm, pkg);
            String suggested = suggestTrigger(appLabel);
            String title = String.format(Locale.getDefault(), titleFormat, appLabel);
            String desc = String.format(Locale.getDefault(), descFormat, appLabel);
            CustomVerb verb = new CustomVerb(suggested, title, CustomVerb.Mode.CUSTOM_INTENT, "", pkg, null,
                    action, mimeType, extrasSpec, "");
            out.add(new GardenItem(
                    "spec:act:" + action + ":" + pkg,
                    Category.EVERYDAY,
                    title,
                    desc,
                    suggested,
                    verb,
                    pkg,
                    R.drawable.ic_functions
            ));
        }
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
            String appLabel = resolveAppName(pm, ri.activityInfo.packageName);
            return appLabel.toLowerCase(Locale.ROOT);
        }));

        for (ResolveInfo info : unique) {
            String pkg = info.activityInfo.packageName;
            String appLabel = resolveAppName(pm, pkg);

            String suggested = suggestTrigger(appLabel);
            String title = String.format(Locale.getDefault(), titleFormat, appLabel);
            String desc = String.format(Locale.getDefault(), descFormat, appLabel);
            // Pass targetActivity = null so Android routes to the app's primary exported handler (fixes Google Keep!)
            CustomVerb verb = new CustomVerb(suggested, title, mode, "", pkg, null);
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

    private static void discoverCreateCaptureActions(@NonNull Context context, @NonNull List<GardenItem> out) {
        PackageManager pm = context.getPackageManager();
        String selfPkg = context.getPackageName();

        // Create / Capture intents to mine across installed apps
        String[][] specs = new String[][]{
                {Intent.ACTION_INSERT, "vnd.android.cursor.dir/event", "New Event in %s", "Create a calendar event in %s", "ev"},
                {Intent.ACTION_INSERT, "vnd.android.cursor.dir/contact", "New Contact in %s", "Add a contact in %s", "nc"},
                {Intent.ACTION_CREATE_DOCUMENT, "text/plain", "New Document in %s", "Create a new document in %s", "doc"},
                {AlarmClock.ACTION_SET_ALARM, "", "Set Alarm in %s", "Create an alarm in %s", "al"},
                {MediaStore.ACTION_IMAGE_CAPTURE, "", "Capture Photo (%s)", "Take a photo using %s", "pic"},
                {MediaStore.ACTION_VIDEO_CAPTURE, "", "Record Video (%s)", "Record a video using %s", "vid"}
        };

        Set<String> seen = new HashSet<>();
        for (String[] spec : specs) {
            Intent query = new Intent(spec[0]);
            if (!spec[1].isEmpty()) {
                query.setType(spec[1]);
            }
            List<ResolveInfo> resolved = pm.queryIntentActivities(query, PackageManager.MATCH_DEFAULT_ONLY);
            for (ResolveInfo ri : resolved) {
                if (ri.activityInfo == null || !ri.activityInfo.exported) {
                    continue;
                }
                String pkg = ri.activityInfo.packageName;
                if (selfPkg.equals(pkg)) {
                    continue;
                }
                String key = spec[0] + "|" + spec[1] + "|" + pkg;
                if (!seen.add(key)) {
                    continue;
                }
                String appName = resolveAppName(pm, pkg);
                String title = String.format(Locale.US, spec[2], appName);
                String desc = String.format(Locale.US, spec[3], appName);
                String suggested = suggestTrigger(appName + spec[4]);
                CustomVerb verb = new CustomVerb(
                        suggested,
                        title,
                        CustomVerb.Mode.CUSTOM_INTENT,
                        "",
                        pkg,
                        ri.activityInfo.name,
                        spec[0],
                        spec[1],
                        "",
                        ""
                );
                out.add(new GardenItem(
                        "create:" + key,
                        Category.CREATE_CAPTURE,
                        title,
                        desc,
                        suggested,
                        verb,
                        pkg,
                        R.drawable.ic_smart_add
                ));
            }
        }
    }

    private static void discoverUriSchemeHandlers(@NonNull Context context, @NonNull List<GardenItem> out) {
        PackageManager pm = context.getPackageManager();
        String selfPkg = context.getPackageName();

        String[][] schemes = new String[][]{
                {"geo:0,0?q=test", "geo:0,0?q={q}", "Locate in %s", "Open a place or address in %s", "map"},
                {"mailto:test@example.com", "mailto:{q}", "Email via %s", "Compose an email in %s", "mail"},
                {"tel:123456", "tel:{q}", "Dial via %s", "Open phone number in %s", "tel"},
                {"sms:123456", "sms:{q}", "Text via %s", "Start an SMS message in %s", "sms"},
                {"obsidian://open", "obsidian://search?query={q}", "Obsidian URI (%s)", "Deep-link into %s via obsidian://", "obs"},
                {"spotify://open", "spotify:search:{q}", "Spotify URI (%s)", "Deep-link into %s via spotify://", "sp"},
                {"tg://resolve", "tg://resolve?domain={q}", "Telegram URI (%s)", "Open username or link in %s via tg://", "tg"},
                {"whatsapp://send", "whatsapp://send?text={q}", "WhatsApp URI (%s)", "Send via whatsapp:// in %s", "wa"},
                {"market://search?q=test", "market://search?q={q}", "Store Search (%s)", "Search packages in %s via market://", "mkt"}
        };

        Set<String> seen = new HashSet<>();
        for (String[] scheme : schemes) {
            Intent query = new Intent(Intent.ACTION_VIEW, Uri.parse(scheme[0]));
            List<ResolveInfo> resolved = pm.queryIntentActivities(query, PackageManager.MATCH_DEFAULT_ONLY);
            for (ResolveInfo ri : resolved) {
                if (ri.activityInfo == null || !ri.activityInfo.exported) {
                    continue;
                }
                String pkg = ri.activityInfo.packageName;
                if (selfPkg.equals(pkg)) {
                    continue;
                }
                String key = scheme[1] + "|" + pkg;
                if (!seen.add(key)) {
                    continue;
                }
                String appName = resolveAppName(pm, pkg);
                String title = String.format(Locale.US, scheme[2], appName);
                String desc = String.format(Locale.US, scheme[3], appName);
                String suggested = suggestTrigger(appName + scheme[4]);
                CustomVerb verb = new CustomVerb(
                        suggested,
                        title,
                        CustomVerb.Mode.URI_TEMPLATE,
                        scheme[1],
                        pkg,
                        null,
                        "",
                        "",
                        "",
                        ""
                );
                out.add(new GardenItem(
                        "uri:" + key,
                        Category.URI_HANDLERS,
                        title,
                        desc,
                        suggested,
                        verb,
                        pkg,
                        R.drawable.ic_public
                ));
            }
        }
    }

    private static void discoverFileTypeHandlers(@NonNull Context context, @NonNull List<GardenItem> out) {
        PackageManager pm = context.getPackageManager();
        String selfPkg = context.getPackageName();
        String[][] mimes = new String[][]{
                {"application/pdf", "PDF", "pdf"},
                {"image/*", "Image", "img"},
                {"video/*", "Video", "vid"},
                {"audio/*", "Audio", "aud"},
                {"text/plain", "Text", "txt"},
                {"application/zip", "Archive", "zip"}
        };
        Set<String> seen = new HashSet<>();
        for (String[] spec : mimes) {
            Intent query = new Intent(Intent.ACTION_VIEW);
            query.setDataAndType(Uri.parse("content://kiss/sample"), spec[0]);
            List<ResolveInfo> resolved = pm.queryIntentActivities(query, PackageManager.MATCH_DEFAULT_ONLY);
            for (ResolveInfo ri : resolved) {
                if (ri.activityInfo == null || !ri.activityInfo.exported) continue;
                String pkg = ri.activityInfo.packageName;
                if (selfPkg.equals(pkg)) continue;
                String key = spec[2] + "|" + pkg;
                if (!seen.add(key)) continue;
                String appName = resolveAppName(pm, pkg);
                String title = appName + " (" + spec[1] + " handler)";
                String desc = "Opens " + spec[1] + " (" + spec[0] + ") files";
                String suggested = suggestTrigger(appName + spec[2]);
                CustomVerb verb = new CustomVerb(
                        suggested, title, CustomVerb.Mode.CUSTOM_INTENT,
                        "", pkg, ri.activityInfo.name, Intent.ACTION_MAIN, "", "", "");
                out.add(new GardenItem(
                        "filehandler:" + key,
                        Category.FILE_HANDLERS,
                        title,
                        desc,
                        suggested,
                        verb,
                        pkg,
                        R.drawable.setting_storage
                ));
            }
        }
    }

    private static void discoverQuickSettingsTiles(@NonNull Context context, @NonNull List<GardenItem> out) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
            return;
        }
        PackageManager pm = context.getPackageManager();
        String selfPkg = context.getPackageName();
        Intent tileQuery = new Intent("android.service.quicksettings.action.QS_TILE");
        List<ResolveInfo> services = pm.queryIntentServices(tileQuery, 0);
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : services) {
            if (ri.serviceInfo == null) continue;
            String pkg = ri.serviceInfo.packageName;
            if (selfPkg.equals(pkg)) continue;
            CharSequence labelCs = ri.loadLabel(pm);
            String tileLabel = labelCs != null ? labelCs.toString().trim() : "";
            String appName = resolveAppName(pm, pkg);
            if (tileLabel.isEmpty()) tileLabel = appName;
            String key = pkg + "|" + tileLabel;
            if (!seen.add(key)) continue;
            String title = tileLabel + " (" + appName + " Tile)";
            String desc = "Quick Settings Tile provided by " + appName;
            String suggested = suggestTrigger(tileLabel);
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            String activity = (launch != null && launch.getComponent() != null)
                    ? launch.getComponent().getClassName() : null;
            CustomVerb verb = new CustomVerb(
                    suggested, title, CustomVerb.Mode.CUSTOM_INTENT,
                    "", pkg, activity, Intent.ACTION_MAIN, "", "", "");
            out.add(new GardenItem(
                    "qstile:" + key,
                    Category.QS_TILES,
                    title,
                    desc,
                    suggested,
                    verb,
                    pkg,
                    R.drawable.ic_smart_bolt
            ));
        }
    }

    private static void discoverTermuxShortcuts(@NonNull Context context, @NonNull List<GardenItem> out) {
        PackageManager pm = context.getPackageManager();
        try {
            pm.getPackageInfo("com.termux", 0);
        } catch (PackageManager.NameNotFoundException e) {
            return; // Zero overhead when Termux is not installed
        }
        CustomVerb verb = new CustomVerb(
                "term", "Open Termux Shell", CustomVerb.Mode.CUSTOM_INTENT,
                "", "com.termux", "com.termux.app.TermuxActivity",
                Intent.ACTION_MAIN, "", "", "");
        out.add(new GardenItem(
                "termux:shell",
                Category.DEEP_SCREENS,
                "Termux Shell (CLI Bridge)",
                "Jump directly into Termux terminal session",
                "term",
                verb,
                "com.termux",
                R.drawable.setting_dev
        ));
    }

    @NonNull
    private static String resolveAppName(@NonNull PackageManager pm, @NonNull String packageName) {
        try {
            ApplicationInfo appInfo = pm.getApplicationInfo(packageName, 0);
            CharSequence label = pm.getApplicationLabel(appInfo);
            if (label != null && !label.toString().trim().isEmpty()) {
                return label.toString().trim();
            }
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        return packageName;
    }

    private static boolean matchesVerb(@NonNull GardenItem item, @NonNull CustomVerb saved) {
        if (item.templateVerb.mode != saved.mode) {
            return false;
        }
        switch (saved.mode) {
            case MACRO:
                return item.templateVerb.macroSteps.equals(saved.macroSteps);
            case SYSTEM_NERVE:
                return item.templateVerb.template.equals(saved.template);
            case APP_SHORTCUT:
                return item.templateVerb.template.equals(saved.template)
                        && item.templateVerb.targetPackage != null
                        && item.templateVerb.targetPackage.equals(saved.targetPackage);
            case CUSTOM_INTENT:
                if (item.templateVerb.targetActivity != null) {
                    return item.templateVerb.targetActivity.equals(saved.targetActivity)
                            && item.templateVerb.targetPackage != null
                            && item.templateVerb.targetPackage.equals(saved.targetPackage);
                }
                if (item.templateVerb.targetPackage != null) {
                    return item.templateVerb.targetPackage.equals(saved.targetPackage)
                            && item.templateVerb.customAction.equals(saved.customAction);
                }
                return saved.targetPackage == null
                        && !item.templateVerb.customAction.isEmpty()
                        && item.templateVerb.customAction.equals(saved.customAction);
            case URI_TEMPLATE:
                if (item.templateVerb.targetPackage != null) {
                    return item.templateVerb.targetPackage.equals(saved.targetPackage)
                            && item.templateVerb.template.equals(saved.template);
                }
                return saved.targetPackage == null
                        && !item.templateVerb.template.isEmpty()
                        && item.templateVerb.template.equals(saved.template);
            default:
                if (item.templateVerb.targetPackage != null) {
                    return item.templateVerb.targetPackage.equals(saved.targetPackage);
                }
                return !item.templateVerb.template.isEmpty() && item.templateVerb.template.equals(saved.template);
        }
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
        if (lower.contains("incognito")) return "inc";
        if (lower.contains("selfie")) return "self";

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
