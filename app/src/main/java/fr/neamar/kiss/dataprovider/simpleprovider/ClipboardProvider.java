package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

import fr.neamar.kiss.R;
import fr.neamar.kiss.normalizer.StringNormalizer;
import fr.neamar.kiss.pojo.ClipboardActionPojo;
import fr.neamar.kiss.pojo.ClipboardActionPojo.ActionType;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;
import fr.neamar.kiss.utils.fuzzy.MatchInfo;

public class ClipboardProvider extends SimpleProvider<ClipboardActionPojo> {
    private static final int MAX_PREVIEW_CHARS = 80;
    private final WeakReference<Context> contextReference;

    public ClipboardProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        Context context = contextReference.get();
        if (context == null) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!prefs.getBoolean("enable-clipboard-actions", true)) {
            return;
        }

        String clipText = ClipboardUtils.getClipboardText(context);
        if (clipText == null || clipText.isEmpty()) {
            ClipboardActionPojo empty = new ClipboardActionPojo(
                    ActionType.EMPTY,
                    context.getString(R.string.clip_empty),
                    "",
                    "",
                    R.drawable.ic_functions
            );
            empty.relevance = 1000;
            searcher.addResult(empty);
            return;
        }

        String preview = buildPreview(clipText);
        List<ClipboardActionPojo> actions = new ArrayList<>();

        actions.add(new ClipboardActionPojo(
                ActionType.PASTE_TO_SEARCH,
                context.getString(R.string.clip_action_paste),
                preview,
                clipText,
                R.drawable.ic_search
        ));

        if (ClipboardUtils.isLikelyUrl(clipText)) {
            actions.add(new ClipboardActionPojo(
                    ActionType.OPEN_URL,
                    context.getString(R.string.clip_action_open_url),
                    preview,
                    clipText,
                    R.drawable.ic_public
            ));
        }
        if (ClipboardUtils.isLikelyPhone(clipText)) {
            actions.add(new ClipboardActionPojo(
                    ActionType.CALL,
                    context.getString(R.string.clip_action_call),
                    preview,
                    clipText,
                    R.drawable.ic_phone
            ));
            actions.add(new ClipboardActionPojo(
                    ActionType.SMS,
                    context.getString(R.string.clip_action_sms),
                    preview,
                    clipText,
                    R.drawable.ic_message
            ));
        }
        if (ClipboardUtils.isLikelyEmail(clipText)) {
            actions.add(new ClipboardActionPojo(
                    ActionType.EMAIL,
                    context.getString(R.string.clip_action_email),
                    preview,
                    clipText,
                    R.drawable.ic_message
            ));
        }

        actions.add(new ClipboardActionPojo(
                ActionType.WEB_SEARCH,
                context.getString(R.string.clip_action_web_search),
                preview,
                clipText,
                R.drawable.ic_public
        ));
        actions.add(new ClipboardActionPojo(
                ActionType.SHARE,
                context.getString(R.string.clip_action_share),
                preview,
                clipText,
                R.drawable.ic_message
        ));
        actions.add(new ClipboardActionPojo(
                ActionType.CLEAR,
                context.getString(R.string.clip_action_clear),
                preview,
                clipText,
                R.drawable.ic_close
        ));

        String trimmed = query == null ? "" : query.trim();
        if (trimmed.isEmpty()) {
            int relevance = 1000;
            for (ClipboardActionPojo pojo : actions) {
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
        for (ClipboardActionPojo pojo : actions) {
            MatchInfo match = fuzzyScore.match(pojo.normalizedName.codePoints);
            if (pojo.updateMatchingRelevance(match, false) && !searcher.addResult(pojo)) {
                return;
            }
        }
    }

    @NonNull
    public static String buildPreview(@NonNull String raw) {
        String singleLine = raw.replace('\n', ' ').replace('\r', ' ').trim();
        if (singleLine.length() <= MAX_PREVIEW_CHARS) {
            return singleLine;
        }
        return singleLine.substring(0, MAX_PREVIEW_CHARS) + "…";
    }
}
