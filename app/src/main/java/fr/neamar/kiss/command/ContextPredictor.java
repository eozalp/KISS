package fr.neamar.kiss.command;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

import fr.neamar.kiss.R;
import fr.neamar.kiss.dataprovider.simpleprovider.ClipboardProvider;
import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.dataprovider.simpleprovider.MediaProvider;
import fr.neamar.kiss.notification.NotificationListener;
import fr.neamar.kiss.pojo.FilePojo;
import fr.neamar.kiss.utils.ClipboardUtils;

/**
 * Evaluates live backward context (what just happened on the device) combined with
 * learned A -> B chain predictions to rank commands when the user types '.'.
 */
public final class ContextPredictor {
    private static final long RECENT_NOTIF_MS = 3L * 60L * 1000L;   // 3 minutes
    private static final long RECENT_FILE_MS = 5L * 60L * 1000L;    // 5 minutes

    public static final class Prediction {
        public final int scoreBoost;
        @Nullable
        public final String contextSubtitle;

        public Prediction(int scoreBoost, @Nullable String contextSubtitle) {
            this.scoreBoost = scoreBoost;
            this.contextSubtitle = contextSubtitle;
        }
    }

    private ContextPredictor() {
    }

    @NonNull
    public static Prediction evaluateBuiltin(
            @NonNull Context context,
            @NonNull CommandDefinition def,
            @Nullable FilesProvider filesProvider) {
        int boost = ChainMemory.getPredictionBoost(context, def.shortAlias);
        String subtitle = null;
        long now = System.currentTimeMillis();

        switch (def.shortAlias) {
            case "n": {
                if (NotificationListener.isNotificationAccessEnabled(context)) {
                    List<NotificationListener.ActiveNotification> active = NotificationListener.getActiveNotificationsSnapshot();
                    NotificationListener.ActiveNotification newest = null;
                    for (NotificationListener.ActiveNotification n : active) {
                        if (newest == null || n.postTime > newest.postTime) {
                            newest = n;
                        }
                    }
                    if (newest != null && (now - newest.postTime) <= RECENT_NOTIF_MS) {
                        boost += 250;
                        String preview = newest.title.isEmpty() ? newest.text : newest.title;
                        if (!preview.isEmpty()) {
                            subtitle = context.getString(R.string.ctx_recent_notif, preview);
                        }
                    }
                }
                break;
            }
            case "f": {
                if (filesProvider != null) {
                    FilePojo recent = filesProvider.getMostRecentFile();
                    if (recent != null && (now - recent.lastModified) <= RECENT_FILE_MS) {
                        boost += 220;
                        subtitle = context.getString(R.string.ctx_recent_file, recent.getName());
                    }
                }
                break;
            }
            case "v": {
                String clip = ClipboardUtils.getClipboardText(context);
                if (clip != null && !clip.isEmpty()) {
                    boost += 160;
                    subtitle = context.getString(R.string.ctx_clipboard_preview, ClipboardProvider.buildPreview(clip));
                }
                break;
            }
            case "m": {
                if (NotificationListener.isNotificationAccessEnabled(context)) {
                    MediaController controller = MediaProvider.getPrimaryController(context);
                    if (controller != null) {
                        PlaybackState state = controller.getPlaybackState();
                        if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                            boost += 200;
                            MediaMetadata meta = controller.getMetadata();
                            String title = meta != null ? meta.getString(MediaMetadata.METADATA_KEY_TITLE) : null;
                            if (title != null && !title.trim().isEmpty()) {
                                subtitle = context.getString(R.string.ctx_now_playing, title.trim());
                            }
                        }
                    }
                }
                break;
            }
            case "d": {
                android.content.Intent battery = context.registerReceiver(null,
                        new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
                if (battery != null) {
                    int level = battery.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1);
                    int scale = battery.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100);
                    int pct = scale > 0 ? Math.round((level * 100f) / scale) : level;
                    if (pct > 0 && pct <= 20) {
                        boost += 260;
                        subtitle = context.getString(R.string.ctx_low_battery, pct);
                    }
                }
                if (subtitle == null) {
                    String clip = ClipboardUtils.getClipboardText(context);
                    if (clip != null && (clip.startsWith("http://") || clip.startsWith("https://"))) {
                        boost += 120;
                        subtitle = context.getString(R.string.ctx_link_qr_hint);
                    }
                }
                break;
            }
            case "a": {
                android.media.AudioManager am = androidx.core.content.ContextCompat.getSystemService(
                        context, android.media.AudioManager.class);
                if (am != null && am.isMusicActive()) {
                    boost += 140;
                    subtitle = context.getString(R.string.ctx_audio_active_hint);
                }
                break;
            }
            default:
                break;
        }

        if (subtitle == null && ChainMemory.isPredictedNext(context, def.shortAlias)) {
            String prev = ChainMemory.getLastAction(context);
            if (prev != null) {
                subtitle = context.getString(R.string.ctx_predicted_next, "." + prev);
            }
        }

        return new Prediction(boost, subtitle);
    }

    @NonNull
    public static Prediction evaluateCustomVerb(@NonNull Context context, @NonNull CustomVerb verb) {
        int boost = ChainMemory.getPredictionBoost(context, verb.trigger);
        String subtitle = null;
        if (ChainMemory.isPredictedNext(context, verb.trigger)) {
            String prev = ChainMemory.getLastAction(context);
            if (prev != null) {
                subtitle = context.getString(R.string.ctx_predicted_next, "." + prev);
            }
        }
        return new Prediction(boost, subtitle);
    }
}
