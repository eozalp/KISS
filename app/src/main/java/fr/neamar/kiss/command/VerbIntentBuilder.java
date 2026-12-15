package fr.neamar.kiss.command;

import android.app.SearchManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.session.MediaController;
import android.net.Uri;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.List;

import fr.neamar.kiss.dataprovider.simpleprovider.MediaProvider;
import fr.neamar.kiss.notification.NotificationListener;
import fr.neamar.kiss.utils.ClipboardUtils;

public final class VerbIntentBuilder {
    public static final String MACRO_CLEAR_CLIPBOARD = "CLEAR_CLIPBOARD";
    public static final String MACRO_DISMISS_NOTIFICATIONS = "DISMISS_NOTIFICATIONS";
    public static final String MACRO_PAUSE_MEDIA = "PAUSE_MEDIA";
    public static final String MACRO_SAVE_CLIPBOARD_TO_NOTE = "SAVE_CLIPBOARD_TO_NOTE";
    public static final String MACRO_SAVE_QUERY_TO_NOTE = "SAVE_QUERY_TO_NOTE";
    public static final String MACRO_SILENT_RINGER = "SILENT_RINGER";
    public static final String MACRO_VIBRATE_RINGER = "VIBRATE_RINGER";
    public static final String MACRO_NORMAL_RINGER = "NORMAL_RINGER";
    public static final String MACRO_TOGGLE_DND = "TOGGLE_DND";
    public static final String MACRO_MUTE_MEDIA = "MUTE_MEDIA";
    public static final String MACRO_BRIGHT_LOW = "BRIGHT_LOW";
    public static final String MACRO_BRIGHT_HIGH = "BRIGHT_HIGH";
    public static final String MACRO_BRIGHT_AUTO = "BRIGHT_AUTO";
    public static final String MACRO_AWAKE_TOGGLE = "AWAKE_TOGGLE";

    private VerbIntentBuilder() {
    }

    @NonNull
    public static String expandTemplate(@NonNull String template, @NonNull String rawQuery) {
        return expandTemplate(template, rawQuery, "");
    }

    @NonNull
    public static String expandTemplate(@NonNull String template, @NonNull String rawQuery, @NonNull String clipboardText) {
        String trimmed = rawQuery.trim();
        String encoded = urlEncode(trimmed);
        String clipTrimmed = clipboardText.trim();

        String firstToken = "";
        String restTokens = "";
        if (!trimmed.isEmpty()) {
            int spaceIdx = -1;
            for (int i = 0; i < trimmed.length(); i++) {
                if (Character.isWhitespace(trimmed.charAt(i))) {
                    spaceIdx = i;
                    break;
                }
            }
            if (spaceIdx < 0) {
                firstToken = trimmed;
                restTokens = "";
            } else {
                firstToken = trimmed.substring(0, spaceIdx);
                restTokens = trimmed.substring(spaceIdx + 1).trim();
            }
        }

        return template
                .replace("{q}", encoded)
                .replace("{raw}", trimmed)
                .replace("{1}", urlEncode(firstToken))
                .replace("{2}", urlEncode(restTokens))
                .replace("{clip}", urlEncode(clipTrimmed));
    }

    @Nullable
    public static Intent buildIntent(@NonNull CustomVerb verb, @NonNull String rawQuery) {
        return buildIntent(verb, rawQuery, "");
    }

    @Nullable
    public static Intent buildIntent(@NonNull CustomVerb verb, @NonNull String rawQuery, @NonNull String clipboardText) {
        if (verb.mode == CustomVerb.Mode.MACRO
                || verb.mode == CustomVerb.Mode.SYSTEM_NERVE
                || verb.mode == CustomVerb.Mode.APP_SHORTCUT) {
            return null;
        }
        String trimmed = rawQuery.trim();
        Intent intent;
        switch (verb.mode) {
            case SEND_TEXT: {
                String text = trimmed.isEmpty() ? clipboardText : trimmed;
                intent = new Intent(Intent.ACTION_SEND);
                intent.setType(verb.mimeType.isEmpty() ? "text/plain" : verb.mimeType);
                intent.putExtra(Intent.EXTRA_TEXT, text);
                if (!text.isEmpty()) {
                    intent.putExtra(Intent.EXTRA_SUBJECT, text.length() > 60 ? text.substring(0, 60) : text);
                }
                break;
            }
            case PROCESS_TEXT:
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    intent = new Intent(Intent.ACTION_PROCESS_TEXT);
                    intent.setType("text/plain");
                    intent.putExtra(Intent.EXTRA_PROCESS_TEXT, trimmed.isEmpty() ? clipboardText : trimmed);
                    intent.putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true);
                } else {
                    intent = new Intent(Intent.ACTION_SEND);
                    intent.setType("text/plain");
                    intent.putExtra(Intent.EXTRA_TEXT, trimmed.isEmpty() ? clipboardText : trimmed);
                }
                break;
            case SEARCH:
                intent = new Intent(Intent.ACTION_SEARCH);
                intent.putExtra(SearchManager.QUERY, trimmed.isEmpty() ? clipboardText : trimmed);
                break;
            case MEDIA_PLAY: {
                String q = trimmed.isEmpty() ? clipboardText : trimmed;
                intent = new Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH);
                intent.putExtra(SearchManager.QUERY, q);
                intent.putExtra(android.provider.MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*");
                break;
            }
            case CUSTOM_INTENT: {
                String action = verb.customAction.isEmpty() ? Intent.ACTION_VIEW : verb.customAction;
                intent = new Intent(action);
                Uri dataUri = verb.template.isEmpty()
                        ? null
                        : Uri.parse(expandTemplate(verb.template, trimmed, clipboardText));
                if (dataUri != null && !verb.mimeType.isEmpty()) {
                    intent.setDataAndType(dataUri, verb.mimeType);
                } else if (dataUri != null) {
                    intent.setData(dataUri);
                } else if (!verb.mimeType.isEmpty()) {
                    intent.setType(verb.mimeType);
                }
                if (!trimmed.isEmpty() && verb.extrasSpec.trim().isEmpty()) {
                    if (Intent.ACTION_INSERT.equals(action)) {
                        intent.putExtra(android.provider.CalendarContract.Events.TITLE, trimmed);
                        intent.putExtra(android.provider.ContactsContract.Intents.Insert.NAME, trimmed);
                        intent.putExtra(Intent.EXTRA_TITLE, trimmed);
                        intent.putExtra(Intent.EXTRA_TEXT, trimmed);
                    } else if (Intent.ACTION_CREATE_DOCUMENT.equals(action)) {
                        intent.putExtra(Intent.EXTRA_TITLE, trimmed);
                    } else if (android.provider.AlarmClock.ACTION_SET_ALARM.equals(action)) {
                        intent.putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, trimmed);
                    } else {
                        intent.putExtra(Intent.EXTRA_TEXT, trimmed);
                        intent.putExtra(SearchManager.QUERY, trimmed);
                    }
                }
                break;
            }
            case URI_TEMPLATE:
            default: {
                if (verb.template.isEmpty()) {
                    return null;
                }
                String expanded = expandTemplate(verb.template, trimmed, clipboardText);
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse(expanded));
                break;
            }
        }

        applyExtras(intent, verb.extrasSpec, trimmed, clipboardText);

        if (verb.targetPackage != null) {
            // For SEND_TEXT / PROCESS_TEXT / SEARCH, bind by package only so Android picks
            // the app's proper exported share/search activity (fixes Google Keep & multi-activity apps).
            boolean useComponent = verb.targetActivity != null
                    && verb.mode != CustomVerb.Mode.SEND_TEXT
                    && verb.mode != CustomVerb.Mode.PROCESS_TEXT
                    && verb.mode != CustomVerb.Mode.SEARCH
                    && verb.mode != CustomVerb.Mode.MEDIA_PLAY;
            if (useComponent) {
                intent.setComponent(new ComponentName(verb.targetPackage, verb.targetActivity));
            } else {
                intent.setPackage(verb.targetPackage);
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    public static void applyExtras(@NonNull Intent intent, @NonNull String extrasSpec, @NonNull String rawQuery, @NonNull String clipboardText) {
        if (extrasSpec.trim().isEmpty()) {
            return;
        }
        String[] lines = extrasSpec.split("\\r?\\n");
        for (String line : lines) {
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq).trim();
            String rawVal = line.substring(eq + 1).trim();
            if (key.isEmpty()) {
                continue;
            }
            String val = rawVal
                    .replace("{raw}", rawQuery.trim())
                    .replace("{q}", rawQuery.trim())
                    .replace("{clip}", clipboardText.trim());
            intent.putExtra(key, val);
        }
    }

    public static int executeMacro(@NonNull Context context, @NonNull CustomVerb verb, @NonNull String rawQuery) {
        if (verb.macroSteps.isEmpty()) {
            return 0;
        }
        int executed = 0;
        String[] steps = verb.macroSteps.split(",");
        for (String rawStep : steps) {
            String step = rawStep.trim();
            switch (step) {
                case MACRO_CLEAR_CLIPBOARD:
                    ClipboardUtils.clearClipboard(context);
                    executed++;
                    break;
                case MACRO_DISMISS_NOTIFICATIONS:
                    for (NotificationListener.ActiveNotification n : NotificationListener.getActiveNotificationsSnapshot()) {
                        if (n.clearable) {
                            NotificationListener.dismissNotification(n.key);
                        }
                    }
                    executed++;
                    break;
                case MACRO_PAUSE_MEDIA: {
                    MediaController controller = MediaProvider.getPrimaryController(context);
                    if (controller != null) {
                        controller.getTransportControls().pause();
                    }
                    executed++;
                    break;
                }
                case MACRO_SAVE_CLIPBOARD_TO_NOTE: {
                    String clip = ClipboardUtils.getClipboardText(context);
                    if (clip != null && !clip.isEmpty()) {
                        NotesStore.appendNote(context, clip);
                    }
                    executed++;
                    break;
                }
                case MACRO_SAVE_QUERY_TO_NOTE:
                    if (!rawQuery.trim().isEmpty()) {
                        NotesStore.appendNote(context, rawQuery.trim());
                    }
                    executed++;
                    break;
                case MACRO_SILENT_RINGER:
                    SystemNerves.executeNerve(context, SystemNerves.NERVE_SILENT);
                    executed++;
                    break;
                case MACRO_VIBRATE_RINGER:
                    SystemNerves.executeNerve(context, SystemNerves.NERVE_VIBRATE);
                    executed++;
                    break;
                case MACRO_NORMAL_RINGER:
                    SystemNerves.executeNerve(context, SystemNerves.NERVE_NORMAL);
                    executed++;
                    break;
                case MACRO_TOGGLE_DND:
                    SystemNerves.executeNerve(context, SystemNerves.NERVE_DND_TOGGLE);
                    executed++;
                    break;
                case MACRO_MUTE_MEDIA:
                    SystemNerves.executeNerve(context, SystemNerves.NERVE_MUTE_MEDIA);
                    executed++;
                    break;
                case MACRO_BRIGHT_LOW:
                    SystemNerves.executeNerve(context, SystemNerves.NERVE_BRIGHT_LOW);
                    executed++;
                    break;
                case MACRO_BRIGHT_HIGH:
                    SystemNerves.executeNerve(context, SystemNerves.NERVE_BRIGHT_HIGH);
                    executed++;
                    break;
                case MACRO_BRIGHT_AUTO:
                    SystemNerves.executeNerve(context, SystemNerves.NERVE_BRIGHT_AUTO);
                    executed++;
                    break;
                case MACRO_AWAKE_TOGGLE:
                    SystemNerves.executeNerve(context, SystemNerves.NERVE_AWAKE_TOGGLE);
                    executed++;
                    break;
                default:
                    break;
            }
        }
        return executed;
    }

    @NonNull
    public static List<ResolveInfo> queryHandlers(@NonNull Context context, @Nullable Intent intent) {
        if (intent == null) {
            return Collections.emptyList();
        }
        PackageManager pm = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PackageManager.MATCH_ALL : 0;
        try {
            List<ResolveInfo> list = pm.queryIntentActivities(intent, flags);
            return list != null ? list : Collections.emptyList();
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
    }

    @NonNull
    public static List<ResolveInfo> queryHandlersForMode(@NonNull Context context, @NonNull CustomVerb.Mode mode, @NonNull String sampleTemplate) {
        CustomVerb probe = new CustomVerb("probe", "probe", mode, sampleTemplate, null, null);
        Intent intent = buildIntent(probe, "test");
        return queryHandlers(context, intent);
    }

    @NonNull
    private static String urlEncode(@NonNull String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return value;
        }
    }
}
