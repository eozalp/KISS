package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.CommandDefinition;
import fr.neamar.kiss.command.CustomVerb;
import fr.neamar.kiss.command.CustomVerbsStore;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.searcher.Searcher;

public class HelpProvider extends SimpleProvider<CommandPojo> {
    public static final String SETTINGS_CUSTOM_VERBS = "custom_verbs";

    private final WeakReference<Context> contextReference;

    public HelpProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        Context context = contextReference.get();
        if (context == null) {
            return;
        }

        String filter = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        List<CommandPojo> items = new ArrayList<>();

        if (".doc".equals(filter) || ".docs".equals(filter) || ".guide".equals(filter) || ".".equals(filter)) {
            CommandPojo docPojo = new CommandPojo(
                    CommandPojo.SCHEME + "help/doc",
                    ".h.doc — " + context.getString(R.string.docs_sheet_title),
                    context.getString(R.string.docs_sheet_subtitle),
                    ".h.doc",
                    R.drawable.setting_info,
                    DeviceNervesProvider.TARGET_ACTION_DOC
            );
            docPojo.relevance = 2000;
            searcher.addResult(docPojo);
            if (!".".equals(filter)) {
                return;
            }
        }

        if (filter.isEmpty() || ".".equals(filter)) {
            if (filter.isEmpty()) {
                items.add(new CommandPojo(
                        CommandPojo.SCHEME + "help/doc",
                        ".h.doc — " + context.getString(R.string.docs_sheet_title),
                        context.getString(R.string.docs_sheet_subtitle),
                        ".h.doc",
                        R.drawable.setting_info,
                        DeviceNervesProvider.TARGET_ACTION_DOC
                ));
            }
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/intro",
                    context.getString(R.string.help_intro_title),
                    context.getString(R.string.help_intro_subtitle),
                    ".",
                    R.drawable.setting_info
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/everything",
                    ".. — " + context.getString(R.string.cmd_everything_title),
                    context.getString(R.string.help_everything_example),
                    ".. ",
                    R.drawable.ic_search
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/files_recent",
                    ".f — " + context.getString(R.string.cmd_files_title),
                    context.getString(R.string.help_files_example),
                    ".f",
                    R.drawable.setting_storage
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/files_filters",
                    ".f. — " + context.getString(R.string.help_file_filters_title),
                    context.getString(R.string.help_file_filters_subtitle),
                    ".f.",
                    R.drawable.setting_storage
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/files_browse",
                    ".f Downloads/ — " + context.getString(R.string.help_files_browse_title),
                    context.getString(R.string.help_files_browse_subtitle),
                    ".f Downloads/",
                    R.drawable.setting_storage
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/notif",
                    ".n — " + context.getString(R.string.cmd_notifications_title),
                    context.getString(R.string.help_notif_example),
                    ".n",
                    R.drawable.ic_message
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/cal",
                    ".c — " + context.getString(R.string.cmd_calendar_title),
                    context.getString(R.string.help_cal_example),
                    ".c",
                    R.drawable.ic_timer
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/clip",
                    ".v — " + context.getString(R.string.cmd_clipboard_title),
                    context.getString(R.string.help_clip_example),
                    ".v",
                    R.drawable.ic_functions
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/media",
                    ".m — " + context.getString(R.string.cmd_media_title),
                    context.getString(R.string.help_media_example),
                    ".m",
                    R.drawable.setting_volume
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/notes",
                    ".i — " + context.getString(R.string.cmd_notes_title),
                    context.getString(R.string.help_notes_example),
                    ".i ",
                    R.drawable.ic_functions
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/pkg",
                    ".p — " + context.getString(R.string.cmd_pkg_title),
                    context.getString(R.string.help_pkg_example),
                    ".p ",
                    R.drawable.setting_apps
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/contacts",
                    ".k — " + context.getString(R.string.cmd_contacts_title),
                    context.getString(R.string.cmd_contacts_desc),
                    ".k.",
                    R.drawable.ic_phone
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/books",
                    ".b — " + context.getString(R.string.cmd_books_title),
                    context.getString(R.string.cmd_books_desc),
                    ".b",
                    R.drawable.ic_file_doc
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/app_actions",
                    ".a — " + context.getString(R.string.cmd_app_actions_title),
                    context.getString(R.string.cmd_app_actions_desc),
                    ".a.",
                    R.drawable.ic_smart_bolt
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/device",
                    ".d — " + context.getString(R.string.cmd_device_title),
                    context.getString(R.string.cmd_device_desc),
                    ".d.",
                    R.drawable.ic_smart_bolt
            ));
            items.add(new CommandPojo(
                    CommandPojo.SCHEME + "help/custom_verbs",
                    context.getString(R.string.help_verbs_title),
                    context.getString(R.string.help_verbs_subtitle),
                    "",
                    R.drawable.setting_apps,
                    SETTINGS_CUSTOM_VERBS
            ));

            for (CustomVerb verb : CustomVerbsStore.load(context)) {
                items.add(new CommandPojo(
                        CommandPojo.SCHEME + "help/verb/" + verb.trigger,
                        "." + verb.trigger + " — " + verb.label,
                        context.getString(R.string.help_custom_verb_try, "." + verb.trigger + " "),
                        "." + verb.trigger + " ",
                        R.drawable.ic_public
                ));
            }
        } else {
            // Filtered interactive help
            if (matchesTopic(filter, "doc", "docs", "guide", "manual", "reference", "grammar", "cheatsheet")) {
                items.add(new CommandPojo(
                        CommandPojo.SCHEME + "help/topic/doc",
                        ".h.doc — " + context.getString(R.string.docs_sheet_title),
                        context.getString(R.string.docs_sheet_subtitle),
                        ".h.doc",
                        R.drawable.setting_info,
                        DeviceNervesProvider.TARGET_ACTION_DOC
                ));
            }
            for (CommandDefinition def : CommandDefinition.BUILT_IN_COMMANDS) {
                if (!def.isEnabled(prefs)) {
                    continue;
                }
                String title = context.getString(def.titleRes);
                String desc = context.getString(def.descriptionRes);
                if (matchesTopic(filter, def.shortAlias, def.fullAlias, title, desc)) {
                    items.add(new CommandPojo(
                            CommandPojo.SCHEME + "help/cmd/" + def.shortAlias,
                            "." + def.shortAlias + " / ." + def.fullAlias + " — " + title,
                            desc,
                            def.exampleQuery,
                            def.iconRes
                    ));
                }
            }

            if (matchesTopic(filter, "f", "file", "files", "folder", "browse", "storage")) {
                items.add(new CommandPojo(
                        CommandPojo.SCHEME + "help/topic/files_browse",
                        ".f Downloads/ — " + context.getString(R.string.help_files_browse_title),
                        context.getString(R.string.help_files_browse_subtitle),
                        ".f Downloads/",
                        R.drawable.setting_storage
                ));
                items.add(new CommandPojo(
                        CommandPojo.SCHEME + "help/topic/files_search",
                        ".f pdf — " + context.getString(R.string.help_files_search_title),
                        context.getString(R.string.help_files_search_subtitle),
                        ".f pdf",
                        R.drawable.setting_storage
                ));
            }

            if (matchesTopic(filter, "verb", "verbs", "custom", "alias", "intent", "vocabulary")) {
                items.add(new CommandPojo(
                        CommandPojo.SCHEME + "help/topic/verbs",
                        context.getString(R.string.help_verbs_title),
                        context.getString(R.string.help_verbs_subtitle),
                        "",
                        R.drawable.setting_apps,
                        SETTINGS_CUSTOM_VERBS
                ));
            }

            for (CustomVerb verb : CustomVerbsStore.load(context)) {
                if (matchesTopic(filter, verb.trigger, verb.label, verb.template)) {
                    items.add(new CommandPojo(
                            CommandPojo.SCHEME + "help/topic/verb/" + verb.trigger,
                            "." + verb.trigger + " — " + verb.label,
                            context.getString(R.string.help_custom_verb_try, "." + verb.trigger + " "),
                            "." + verb.trigger + " ",
                            R.drawable.ic_public
                    ));
                }
            }
        }

        int relevance = 1000;
        for (CommandPojo pojo : items) {
            pojo.relevance = relevance--;
            if (!searcher.addResult(pojo)) {
                return;
            }
        }
    }

    private static boolean matchesTopic(@NonNull String filter, @NonNull String... fields) {
        for (String f : fields) {
            if (f != null && f.toLowerCase(Locale.ROOT).contains(filter)) {
                return true;
            }
        }
        return false;
    }
}
