package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

import fr.neamar.kiss.R;
import fr.neamar.kiss.normalizer.StringNormalizer;
import fr.neamar.kiss.notification.NotificationListener;
import fr.neamar.kiss.pojo.MediaActionPojo;
import fr.neamar.kiss.pojo.MediaActionPojo.ActionType;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;
import fr.neamar.kiss.utils.fuzzy.MatchInfo;

public class MediaProvider extends SimpleProvider<MediaActionPojo> {
    private static final String TAG = MediaProvider.class.getSimpleName();
    private final WeakReference<Context> contextReference;

    public MediaProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
    }

    @Nullable
    public static MediaController getPrimaryController(@NonNull Context context) {
        MediaSessionManager msm = ContextCompat.getSystemService(context, MediaSessionManager.class);
        if (msm == null) {
            return null;
        }
        try {
            ComponentName listenerComponent = new ComponentName(context, NotificationListener.class);
            List<MediaController> controllers = msm.getActiveSessions(listenerComponent);
            if (controllers == null || controllers.isEmpty()) {
                return null;
            }
            // Prefer a controller that is currently playing
            for (MediaController controller : controllers) {
                PlaybackState state = controller.getPlaybackState();
                if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                    return controller;
                }
            }
            return controllers.get(0);
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to query active media sessions", e);
            return null;
        }
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        Context context = contextReference.get();
        if (context == null) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!prefs.getBoolean("enable-media-control", true)) {
            return;
        }

        if (!NotificationListener.isNotificationAccessEnabled(context)) {
            MediaActionPojo prompt = new MediaActionPojo(
                    ActionType.PERMISSION_PROMPT,
                    context.getString(R.string.media_permission_title),
                    context.getString(R.string.media_permission_subtitle),
                    "",
                    R.drawable.setting_info
            );
            prompt.relevance = 1000;
            searcher.addResult(prompt);
            return;
        }

        MediaController controller = getPrimaryController(context);
        if (controller == null) {
            MediaActionPojo empty = new MediaActionPojo(
                    ActionType.NO_MEDIA,
                    context.getString(R.string.media_none_playing),
                    "",
                    "",
                    R.drawable.setting_volume
            );
            empty.relevance = 1000;
            searcher.addResult(empty);
            return;
        }

        MediaMetadata metadata = controller.getMetadata();
        PlaybackState state = controller.getPlaybackState();
        boolean isPlaying = state != null && state.getState() == PlaybackState.STATE_PLAYING;
        String pkg = controller.getPackageName() != null ? controller.getPackageName() : "";
        String appName = resolveAppName(context, pkg);

        String trackTitle = "";
        String artist = "";
        if (metadata != null) {
            String t = metadata.getString(MediaMetadata.METADATA_KEY_TITLE);
            if (t != null) {
                trackTitle = t.trim();
            }
            String a = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (a != null) {
                artist = a.trim();
            }
        }
        String nowTitle = trackTitle.isEmpty() ? appName : trackTitle;
        String nowSubtitle = buildNowPlayingSubtitle(artist, appName, isPlaying ? context.getString(R.string.media_state_playing) : context.getString(R.string.media_state_paused));

        List<MediaActionPojo> actions = new ArrayList<>();
        actions.add(new MediaActionPojo(
                ActionType.NOW_PLAYING,
                nowTitle,
                nowSubtitle,
                pkg,
                R.drawable.setting_volume
        ));
        actions.add(new MediaActionPojo(
                ActionType.PLAY_PAUSE,
                context.getString(isPlaying ? R.string.media_action_pause : R.string.media_action_play),
                nowTitle,
                pkg,
                R.drawable.setting_volume
        ));
        actions.add(new MediaActionPojo(
                ActionType.NEXT,
                context.getString(R.string.media_action_next),
                nowTitle,
                pkg,
                R.drawable.ic_chevron_right
        ));
        actions.add(new MediaActionPojo(
                ActionType.PREVIOUS,
                context.getString(R.string.media_action_previous),
                nowTitle,
                pkg,
                R.drawable.ic_history
        ));

        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isEmpty()) {
            int relevance = 1000;
            for (MediaActionPojo pojo : actions) {
                pojo.relevance = relevance--;
                if (!searcher.addResult(pojo)) {
                    return;
                }
            }
            return;
        }

        StringNormalizer.Result queryNormalized = StringNormalizer.normalizeWithResult(trimmed, false);
        if (queryNormalized.codePoints.length == 0) {
            return;
        }
        FuzzyScore fuzzyScore = new FuzzyScore(queryNormalized.codePoints, false);
        for (MediaActionPojo pojo : actions) {
            MatchInfo match = fuzzyScore.match(pojo.normalizedName.codePoints);
            if (pojo.updateMatchingRelevance(match, false) && !searcher.addResult(pojo)) {
                return;
            }
        }
    }

    @NonNull
    public static String buildNowPlayingSubtitle(@NonNull String artist, @NonNull String appName, @NonNull String stateLabel) {
        StringBuilder sb = new StringBuilder();
        if (!artist.isEmpty()) {
            sb.append(artist);
        }
        if (!appName.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(" • ");
            }
            sb.append(appName);
        }
        if (!stateLabel.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(" • ");
            }
            sb.append(stateLabel);
        }
        return sb.toString();
    }

    private static final ConcurrentHashMap<String, String> APP_NAME_CACHE = new ConcurrentHashMap<>();

    @NonNull
    private static String resolveAppName(@NonNull Context context, @NonNull String packageName) {
        if (packageName.isEmpty()) {
            return "";
        }
        String cached = APP_NAME_CACHE.get(packageName);
        if (cached != null) {
            return cached;
        }
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(packageName, 0);
            CharSequence label = pm.getApplicationLabel(info);
            String resolved = label != null ? label.toString() : packageName;
            APP_NAME_CACHE.put(packageName, resolved);
            return resolved;
        } catch (PackageManager.NameNotFoundException e) {
            return packageName;
        }
    }
}
