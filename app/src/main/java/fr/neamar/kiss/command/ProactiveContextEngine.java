package fr.neamar.kiss.command;

import android.content.ActivityNotFoundException;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.CalendarContract;
import android.widget.Toast;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.preference.PreferenceManager;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.R;
import fr.neamar.kiss.dataprovider.simpleprovider.ClipboardProvider;
import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.dataprovider.simpleprovider.MediaProvider;
import fr.neamar.kiss.notification.NotificationListener;
import fr.neamar.kiss.pojo.FilePojo;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.Permission;

/**
 * Proactive Context Engine: inspects live backward context on the device and surfaces
 * a single high-signal 1-tap action before the user even types a character.
 */
public final class ProactiveContextEngine {
    private static final String TAG = ProactiveContextEngine.class.getSimpleName();
    private static final long OTP_WINDOW_MS = TimeUnit.MINUTES.toMillis(3);
    private static final long EVENT_WINDOW_MS = TimeUnit.MINUTES.toMillis(20);
    private static final long RECENT_FILE_WINDOW_MS = TimeUnit.MINUTES.toMillis(3);
    private static final long CALENDAR_POLL_TTL_MS = TimeUnit.SECONDS.toMillis(60);

    private static final ExecutorService EXECUTOR = new ThreadPoolExecutor(
            0, 1, 20L, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final AtomicInteger GENERATION = new AtomicInteger(0);

    private static volatile long lastCalCheckMs = 0L;
    private static volatile Suggestion cachedCalSuggestion = null;

    public static final class Suggestion {
        @NonNull
        public final String id;
        @NonNull
        public final String title;
        @NonNull
        public final String actionLabel;
        @DrawableRes
        public final int iconRes;
        @NonNull
        public final Runnable onAction;
        @Nullable
        public final String secondaryLabel;
        @Nullable
        public final Runnable onSecondaryAction;

        public Suggestion(
                @NonNull String id,
                @NonNull String title,
                @NonNull String actionLabel,
                @DrawableRes int iconRes,
                @NonNull Runnable onAction) {
            this(id, title, actionLabel, iconRes, onAction, null, null);
        }

        public Suggestion(
                @NonNull String id,
                @NonNull String title,
                @NonNull String actionLabel,
                @DrawableRes int iconRes,
                @NonNull Runnable onAction,
                @Nullable String secondaryLabel,
                @Nullable Runnable onSecondaryAction) {
            this.id = id;
            this.title = title;
            this.actionLabel = actionLabel;
            this.iconRes = iconRes;
            this.onAction = onAction;
            this.secondaryLabel = secondaryLabel;
            this.onSecondaryAction = onSecondaryAction;
        }
    }

    private ProactiveContextEngine() {
    }

    public static void getTopSuggestionAsync(
            @NonNull MainActivity activity,
            @Nullable FilesProvider filesProvider,
            @Nullable String dismissedId,
            @NonNull Consumer<Suggestion> callback) {
        final int gen = GENERATION.incrementAndGet();
        final WeakReference<MainActivity> ref = new WeakReference<>(activity);
        EXECUTOR.execute(() -> {
            MainActivity act = ref.get();
            if (act == null || act.isFinishing() || act.isDestroyed() || gen != GENERATION.get()) {
                return;
            }
            Suggestion result = getTopSuggestion(act, filesProvider, dismissedId);
            MAIN_HANDLER.post(() -> {
                MainActivity uiAct = ref.get();
                if (uiAct == null || uiAct.isFinishing() || uiAct.isDestroyed() || gen != GENERATION.get()) {
                    return;
                }
                callback.accept(result);
            });
        });
    }

    @Nullable
    public static Suggestion getTopSuggestion(
            @NonNull MainActivity activity,
            @Nullable FilesProvider filesProvider,
            @Nullable String dismissedId) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        if (!prefs.getBoolean("enable-proactive-bar", true)) {
            return null;
        }

        long now = System.currentTimeMillis();

        // 1. Fresh OTP / 2FA code in active notifications (< 3 min)
        if (NotificationListener.isNotificationAccessEnabled(activity)) {
            List<NotificationListener.ActiveNotification> notifs = NotificationListener.getActiveNotificationsSnapshot();
            NotificationListener.ActiveNotification newestOtpNotif = null;
            String extractedCode = null;
            for (NotificationListener.ActiveNotification n : notifs) {
                if ((now - n.postTime) > OTP_WINDOW_MS) {
                    continue;
                }
                String code = OtpExtractor.extract(n.title, n.text);
                if (code != null && (newestOtpNotif == null || n.postTime > newestOtpNotif.postTime)) {
                    newestOtpNotif = n;
                    extractedCode = code;
                }
            }
            if (newestOtpNotif != null && extractedCode != null) {
                String id = "otp:" + newestOtpNotif.key + ":" + extractedCode;
                if (!id.equals(dismissedId)) {
                    final String codeToCopy = extractedCode;
                    return new Suggestion(
                            id,
                            activity.getString(R.string.proactive_otp_title, codeToCopy),
                            activity.getString(R.string.proactive_action_copy),
                            R.drawable.ic_message,
                            () -> {
                                ClipboardUtils.setClipboard(activity, codeToCopy);
                                Toast.makeText(activity, activity.getString(R.string.proactive_otp_copied, codeToCopy), Toast.LENGTH_SHORT).show();
                            }
                    );
                }
            }
        }

        // 2. Upcoming Calendar event starting within 20 minutes
        if (prefs.getBoolean("enable-calendar", true)
                && Permission.checkPermission(activity, Permission.PERMISSION_READ_CALENDAR)) {
            Suggestion eventSuggestion = findImminentEvent(activity, now, dismissedId);
            if (eventSuggestion != null) {
                return eventSuggestion;
            }
        }

        // 3. Active playing media
        if (prefs.getBoolean("enable-media-control", true)
                && NotificationListener.isNotificationAccessEnabled(activity)) {
            MediaController controller = MediaProvider.getPrimaryController(activity);
            if (controller != null) {
                PlaybackState state = controller.getPlaybackState();
                if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                    MediaMetadata meta = controller.getMetadata();
                    String title = meta != null ? meta.getString(MediaMetadata.METADATA_KEY_TITLE) : null;
                    String display = (title != null && !title.trim().isEmpty())
                            ? title.trim()
                            : activity.getString(R.string.media_state_playing);
                    String id = "media:" + display;
                    if (!id.equals(dismissedId)) {
                        return new Suggestion(
                                id,
                                display,
                                activity.getString(R.string.media_action_pause),
                                R.drawable.setting_volume,
                                () -> {
                                    MediaController c = MediaProvider.getPrimaryController(activity);
                                    if (c != null) {
                                        c.getTransportControls().pause();
                                    }
                                }
                        );
                    }
                }
            }
        }

        // 4. Freshly created/downloaded file (< 3 min)
        if (prefs.getBoolean("enable-files", true) && filesProvider != null) {
            FilePojo recent = filesProvider.getMostRecentFile();
            if (recent != null && (now - recent.lastModified) <= RECENT_FILE_WINDOW_MS) {
                String id = "file:" + recent.path + ":" + recent.lastModified;
                if (!id.equals(dismissedId)) {
                    return new Suggestion(
                            id,
                            recent.getName(),
                            activity.getString(R.string.proactive_action_open),
                            R.drawable.setting_storage,
                            () -> openFileSafely(activity, recent)
                    );
                }
            }
        }

        // 5. URL in clipboard
        if (prefs.getBoolean("enable-clipboard-actions", true)) {
            String clip = ClipboardUtils.getClipboardText(activity);
            if (clip != null && ClipboardUtils.isLikelyUrl(clip)) {
                String id = "clip:" + clip.hashCode();
                if (!id.equals(dismissedId)) {
                    final String rawUrl = clip;
                    return new Suggestion(
                            id,
                            ClipboardProvider.buildPreview(rawUrl),
                            activity.getString(R.string.clip_action_open_url),
                            R.drawable.ic_public,
                            () -> {
                                String url = rawUrl.startsWith("http://") || rawUrl.startsWith("https://")
                                        ? rawUrl : ("https://" + rawUrl);
                                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                try {
                                    activity.startActivity(intent);
                                } catch (ActivityNotFoundException e) {
                                    Toast.makeText(activity, R.string.application_not_found, Toast.LENGTH_SHORT).show();
                                }
                            },
                            activity.getString(R.string.qr_short_label),
                            () -> fr.neamar.kiss.utils.QrCodeEncoder.showQrSheet(
                                    activity, activity.getString(R.string.qr_link_title), rawUrl)
                    );
                }
            }
        }

        // 6. Learned A -> B chain prediction right after a command
        String lastAction = ChainMemory.getLastAction(activity);
        if (lastAction != null) {
            for (CommandDefinition def : CommandDefinition.BUILT_IN_COMMANDS) {
                if (def.isEnabled(prefs) && ChainMemory.isPredictedNext(activity, def.shortAlias)) {
                    String id = "chain:" + lastAction + "->" + def.shortAlias;
                    if (!id.equals(dismissedId)) {
                        return new Suggestion(
                                id,
                                activity.getString(R.string.proactive_chain_title, "." + def.shortAlias, activity.getString(def.titleRes)),
                                activity.getString(R.string.proactive_action_run),
                                def.iconRes,
                                () -> {
                                    activity.searchEditText.setText(def.exampleQuery);
                                    activity.searchEditText.setSelection(def.exampleQuery.length());
                                    activity.showKeyboard();
                                }
                        );
                    }
                }
            }
        }

        return null;
    }

    @Nullable
    private static Suggestion findImminentEvent(@NonNull Context context, long now, @Nullable String dismissedId) {
        if (lastCalCheckMs > 0L && (now - lastCalCheckMs) <= CALENDAR_POLL_TTL_MS) {
            Suggestion cached = cachedCalSuggestion;
            return (cached != null && !cached.id.equals(dismissedId)) ? cached : null;
        }

        Uri.Builder builder = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(builder, now);
        ContentUris.appendId(builder, now + EVENT_WINDOW_MS);

        String[] projection = new String[]{
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY
        };

        try (Cursor cursor = context.getContentResolver().query(
                builder.build(), projection, null, null, CalendarContract.Instances.BEGIN + " ASC")) {
            if (cursor == null) {
                return null;
            }
            while (cursor.moveToNext()) {
                boolean allDay = cursor.getInt(4) != 0;
                if (allDay) {
                    continue;
                }
                long eventId = cursor.getLong(0);
                String title = cursor.isNull(1) ? "" : cursor.getString(1).trim();
                long begin = cursor.getLong(2);
                long end = cursor.getLong(3);
                if (title.isEmpty() || begin < now) {
                    continue;
                }
                long mins = Math.max(1L, TimeUnit.MILLISECONDS.toMinutes(begin - now));
                String id = "cal:" + eventId + ":" + begin;
                Suggestion found = new Suggestion(
                        id,
                        context.getString(R.string.proactive_event_title, title, mins),
                        context.getString(R.string.proactive_action_open),
                        R.drawable.ic_timer,
                        () -> {
                            Uri uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId);
                            Intent viewIntent = new Intent(Intent.ACTION_VIEW, uri);
                            viewIntent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin);
                            viewIntent.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end);
                            viewIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            try {
                                context.startActivity(viewIntent);
                            } catch (ActivityNotFoundException e) {
                                Toast.makeText(context, R.string.application_not_found, Toast.LENGTH_SHORT).show();
                            }
                        }
                );
                cachedCalSuggestion = found;
                lastCalCheckMs = now;
                return id.equals(dismissedId) ? null : found;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to query imminent calendar events", e);
        }
        cachedCalSuggestion = null;
        lastCalCheckMs = now;
        return null;
    }

    private static void openFileSafely(@NonNull Context context, @NonNull FilePojo filePojo) {
        File file = new File(filePojo.path);
        if (!file.exists()) {
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, filePojo.mimeType);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (ActivityNotFoundException | IllegalArgumentException e) {
            Toast.makeText(context, R.string.files_no_app, Toast.LENGTH_SHORT).show();
        }
    }
}
