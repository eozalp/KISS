package fr.neamar.kiss.command;

import android.content.SharedPreferences;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import fr.neamar.kiss.R;
import fr.neamar.kiss.dataprovider.ProviderName;

public final class CommandDefinition {
    @NonNull
    public final String shortAlias;
    @NonNull
    public final String fullAlias;
    @StringRes
    public final int titleRes;
    @StringRes
    public final int descriptionRes;
    @NonNull
    public final String exampleQuery;
    @DrawableRes
    public final int iconRes;
    @NonNull
    public final ProviderName providerName;
    @Nullable
    public final String prefKey;

    public CommandDefinition(
            @NonNull String shortAlias,
            @NonNull String fullAlias,
            @StringRes int titleRes,
            @StringRes int descriptionRes,
            @NonNull String exampleQuery,
            @DrawableRes int iconRes,
            @NonNull ProviderName providerName,
            @Nullable String prefKey) {
        this.shortAlias = shortAlias;
        this.fullAlias = fullAlias;
        this.titleRes = titleRes;
        this.descriptionRes = descriptionRes;
        this.exampleQuery = exampleQuery;
        this.iconRes = iconRes;
        this.providerName = providerName;
        this.prefKey = prefKey;
    }

    public boolean isEnabled(@NonNull SharedPreferences prefs) {
        return prefKey == null || prefs.getBoolean(prefKey, true);
    }

    public boolean matchesExact(@NonNull String token) {
        return shortAlias.equals(token) || fullAlias.equals(token);
    }

    public boolean matchesPrefix(@NonNull String prefix) {
        return prefix.isEmpty() || shortAlias.startsWith(prefix) || fullAlias.startsWith(prefix);
    }

    public static final List<CommandDefinition> BUILT_IN_COMMANDS = Collections.unmodifiableList(Arrays.asList(
            new CommandDefinition(
                    "f", "file",
                    R.string.cmd_files_title, R.string.cmd_files_desc,
                    ".f ", R.drawable.setting_storage,
                    ProviderName.FILES, "enable-files"
            ),
            new CommandDefinition(
                    "n", "notif",
                    R.string.cmd_notifications_title, R.string.cmd_notifications_desc,
                    ".n ", R.drawable.ic_message,
                    ProviderName.NOTIFICATIONS, "enable-notifications-search"
            ),
            new CommandDefinition(
                    "s", "sms",
                    R.string.cmd_messages_title, R.string.cmd_messages_desc,
                    ".s ", R.drawable.ic_message,
                    ProviderName.MESSAGES, "enable-messages"
            ),
            new CommandDefinition(
                    "c", "cal",
                    R.string.cmd_calendar_title, R.string.cmd_calendar_desc,
                    ".c ", R.drawable.ic_timer,
                    ProviderName.CALENDAR, "enable-calendar"
            ),
            new CommandDefinition(
                    "v", "clip",
                    R.string.cmd_clipboard_title, R.string.cmd_clipboard_desc,
                    ".v", R.drawable.ic_functions,
                    ProviderName.CLIPBOARD, "enable-clipboard-actions"
            ),
            new CommandDefinition(
                    "m", "media",
                    R.string.cmd_media_title, R.string.cmd_media_desc,
                    ".m", R.drawable.setting_volume,
                    ProviderName.MEDIA, "enable-media-control"
            ),
            new CommandDefinition(
                    "i", "note",
                    R.string.cmd_notes_title, R.string.cmd_notes_desc,
                    ".i ", R.drawable.ic_functions,
                    ProviderName.NOTES, "enable-notes"
            ),
            new CommandDefinition(
                    "p", "pkg",
                    R.string.cmd_pkg_title, R.string.cmd_pkg_desc,
                    ".p ", R.drawable.setting_apps,
                    ProviderName.APP_CONTROL, "enable-app-control"
            ),
            new CommandDefinition(
                    "k", "contact",
                    R.string.cmd_contacts_title, R.string.cmd_contacts_desc,
                    ".k ", R.drawable.ic_phone,
                    ProviderName.CONTACTS_CMD, "enable-contacts"
            ),
            new CommandDefinition(
                    "b", "book",
                    R.string.cmd_books_title, R.string.cmd_books_desc,
                    ".b ", R.drawable.ic_file_doc,
                    ProviderName.BOOKS, null
            ),
            new CommandDefinition(
                    "a", "act",
                    R.string.cmd_app_actions_title, R.string.cmd_app_actions_desc,
                    ".a ", R.drawable.ic_smart_bolt,
                    ProviderName.APP_ACTIONS, null
            ),
            new CommandDefinition(
                    "d", "device",
                    R.string.cmd_device_title, R.string.cmd_device_desc,
                    ".d.", R.drawable.ic_smart_bolt,
                    ProviderName.DEVICE_NERVES, null
            ),
            new CommandDefinition(
                    "h", "help",
                    R.string.cmd_help_title, R.string.cmd_help_desc,
                    ".h", R.drawable.setting_info,
                    ProviderName.HELP, null
            )
    ));
}
