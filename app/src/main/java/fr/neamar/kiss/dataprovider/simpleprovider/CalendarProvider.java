package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import fr.neamar.kiss.R;
import fr.neamar.kiss.normalizer.StringNormalizer;
import fr.neamar.kiss.pojo.CalendarPojo;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.Permission;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;
import fr.neamar.kiss.utils.fuzzy.MatchInfo;

public class CalendarProvider extends SimpleProvider<CalendarPojo> {
    private static final String TAG = CalendarProvider.class.getSimpleName();
    private static final long LOOKAHEAD_MILLIS = TimeUnit.DAYS.toMillis(14);
    private static final int MAX_EVENTS = 50;

    private final WeakReference<Context> contextReference;

    public CalendarProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        Context context = contextReference.get();
        if (context == null) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!prefs.getBoolean("enable-calendar", true)) {
            return;
        }

        if (!Permission.checkPermission(context, Permission.PERMISSION_READ_CALENDAR)) {
            CalendarPojo prompt = CalendarPojo.permissionPrompt(
                    context.getString(R.string.cal_permission_title),
                    context.getString(R.string.cal_permission_subtitle)
            );
            prompt.relevance = 1000;
            searcher.addResult(prompt);
            return;
        }

        String trimmed = query == null ? "" : query.trim();
        List<CalendarPojo> upcoming = queryUpcomingEvents(context);

        if (trimmed.isEmpty()) {
            if (upcoming.isEmpty()) {
                CalendarPojo empty = CalendarPojo.emptyNotice(context.getString(R.string.cal_empty));
                empty.relevance = 1000;
                searcher.addResult(empty);
                return;
            }
            int relevance = 1000;
            for (CalendarPojo pojo : upcoming) {
                pojo.relevance = relevance--;
                if (!searcher.addResult(pojo)) {
                    return;
                }
            }
            return;
        }

        StringNormalizer.Result queryNormalized = StringNormalizer.normalizeWithResult(trimmed, false);
        if (queryNormalized.codePoints.length > 0) {
            FuzzyScore fuzzyScore = new FuzzyScore(queryNormalized.codePoints, false);
            for (CalendarPojo pojo : upcoming) {
                if (searcher.isCancelled()) {
                    return;
                }
                MatchInfo titleMatch = fuzzyScore.match(pojo.normalizedName.codePoints);
                boolean matched = pojo.updateMatchingRelevance(titleMatch, false);

                MatchInfo locMatch = fuzzyScore.match(pojo.normalizedLocation.codePoints);
                if (locMatch.match) {
                    locMatch.score = Math.max(1, locMatch.score - 10);
                    matched = pojo.updateMatchingRelevance(locMatch, matched);
                }

                MatchInfo descMatch = fuzzyScore.match(pojo.normalizedDescription.codePoints);
                if (descMatch.match) {
                    descMatch.score = Math.max(1, descMatch.score - 20);
                    matched = pojo.updateMatchingRelevance(descMatch, matched);
                }

                if (matched && !searcher.addResult(pojo)) {
                    return;
                }
            }
        }

        // Always append a quick-create event row at the bottom for non-empty queries
        CalendarPojo createItem = CalendarPojo.createEventPrompt(
                context.getString(R.string.cal_create_event, trimmed),
                trimmed,
                context.getString(R.string.cal_create_event_subtitle)
        );
        createItem.relevance = 1;
        searcher.addResult(createItem);
    }

    @NonNull
    private List<CalendarPojo> queryUpcomingEvents(@NonNull Context context) {
        List<CalendarPojo> results = new ArrayList<>();
        long now = System.currentTimeMillis();
        long end = now + LOOKAHEAD_MILLIS;

        Uri.Builder builder = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(builder, now);
        ContentUris.appendId(builder, end);

        String[] projection = new String[]{
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.EVENT_LOCATION,
                CalendarContract.Instances.DESCRIPTION,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.DISPLAY_COLOR
        };

        try (Cursor cursor = context.getContentResolver().query(
                builder.build(),
                projection,
                null,
                null,
                CalendarContract.Instances.BEGIN + " ASC")) {
            if (cursor == null) {
                return results;
            }
            while (cursor.moveToNext() && results.size() < MAX_EVENTS) {
                long eventId = cursor.getLong(0);
                String title = cursor.isNull(1) ? "" : cursor.getString(1);
                if (title.trim().isEmpty()) {
                    continue;
                }
                String location = cursor.isNull(2) ? "" : cursor.getString(2).trim();
                String description = cursor.isNull(3) ? "" : cursor.getString(3).trim();
                long beginMillis = cursor.getLong(4);
                long endMillis = cursor.getLong(5);
                boolean allDay = cursor.getInt(6) != 0;
                int color = cursor.isNull(7) ? 0 : cursor.getInt(7);

                results.add(new CalendarPojo(
                        CalendarPojo.SCHEME + eventId + "/" + beginMillis,
                        eventId,
                        title.trim(),
                        location,
                        description,
                        beginMillis,
                        endMillis,
                        allDay,
                        color,
                        false,
                        false,
                        false,
                        ""
                ));
            }
        } catch (SecurityException | RuntimeException e) {
            Log.w(TAG, "Unable to query calendar instances", e);
        }

        return results;
    }

    @NonNull
    public static String formatDuration(long beginMillis, long endMillis) {
        long diffMinutes = Math.max(0L, (endMillis - beginMillis) / 60_000L);
        if (diffMinutes == 0L) {
            return "";
        }
        long hours = diffMinutes / 60L;
        long mins = diffMinutes % 60L;
        if (hours > 0 && mins > 0) {
            return hours + "h " + mins + "m";
        } else if (hours > 0) {
            return hours + "h";
        } else {
            return mins + "m";
        }
    }
}
