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
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.CommandFilter;
import fr.neamar.kiss.dataprovider.ReloadFilter;
import fr.neamar.kiss.pojo.CalendarPojo;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.pojo.Pojo;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.Permission;

public class CalendarProvider extends SimpleProvider<CalendarPojo> implements PaginatedProvider {
    private static final String TAG = CalendarProvider.class.getSimpleName();
    private static final long LOOKAHEAD_MILLIS = TimeUnit.DAYS.toMillis(365);
    private static final long LOOKBACK_MILLIS = TimeUnit.DAYS.toMillis(90);
    private static final long CACHE_TTL_MS = 2L * 60L * 1000L; // 2 minutes
    private static final int MAX_EVENTS = 1000;

    private final WeakReference<Context> contextReference;
    private final PageCursor<CalendarPojo> pageCursor = new PageCursor<>();
    private volatile List<CalendarPojo> cachedEvents = Collections.emptyList();
    private volatile long lastQueriedAt = 0L;

    public CalendarProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
    }

    @Override
    public void reload(ReloadFilter filter) {
        lastQueriedAt = 0L;
        pageCursor.clear();
    }

    @Override
    public boolean hasMorePages() {
        return pageCursor.hasMore();
    }

    @NonNull
    @Override
    public List<? extends Pojo> loadNextPage() {
        return pageCursor.loadNextPage();
    }

    @Override
    public void clearPageSession() {
        pageCursor.clear();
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
            pageCursor.clear();
            CalendarPojo prompt = CalendarPojo.permissionPrompt(
                    context.getString(R.string.cal_permission_title),
                    context.getString(R.string.cal_permission_subtitle)
            );
            prompt.relevance = 1000;
            searcher.addResult(prompt);
            return;
        }

        CommandFilter.Parsed parsed = CommandFilter.parse(query);
        if (parsed.isDiscover) {
            pageCursor.clear();
            emitFilterHelp(context, searcher);
            return;
        }

        long now = System.currentTimeMillis();
        List<CalendarPojo> allEvents = queryEventsCached(context);
        boolean wantPast = parsed.hasInclude("p", "past");

        List<CalendarPojo> matched = new ArrayList<>();
        for (CalendarPojo pojo : allEvents) {
            if (searcher.isCancelled()) {
                return;
            }
            if (wantPast) {
                if (pojo.endMillis >= now) continue;
            } else {
                if (pojo.endMillis < now) continue;
                if (parsed.hasFilters() && !parsed.matchesAllFacets(f -> matchesUpcomingFacet(pojo, f, now))) {
                    continue;
                }
            }
            if (!parsed.searchPart.isEmpty()) {
                String combined = pojo.getName() + " " + pojo.location + " " + pojo.description;
                if (!parsed.matchesText(combined, pojo.normalizedName, pojo.normalizedLocation, pojo.normalizedDescription)) {
                    continue;
                }
            }
            matched.add(pojo);
        }

        if ("old".equals(parsed.sortMode)) {
            matched.sort((a, b) -> Long.compare(a.beginMillis, b.beginMillis));
        } else if ("az".equals(parsed.sortMode)) {
            matched.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        } else if (wantPast) {
            matched.sort((a, b) -> Long.compare(b.beginMillis, a.beginMillis));
        }

        if (matched.isEmpty() && parsed.searchPart.isEmpty()) {
            pageCursor.clear();
            CalendarPojo empty = CalendarPojo.emptyNotice(context.getString(R.string.cal_empty));
            empty.relevance = 1000;
            searcher.addResult(empty);
            return;
        }

        pageCursor.emitFirstPage(matched, searcher, 1000);

        if (!parsed.searchPart.isEmpty()) {
            CalendarPojo createItem = CalendarPojo.createEventPrompt(
                    context.getString(R.string.cal_create_event, parsed.searchPart),
                    parsed.searchPart,
                    context.getString(R.string.cal_create_event_subtitle)
            );
            createItem.relevance = 1;
            searcher.addResult(createItem);
        }
    }

    private static boolean matchesUpcomingFacet(@NonNull CalendarPojo pojo, @NonNull String facet, long now) {
        switch (facet) {
            case "t":
            case "today":
                return pojo.beginMillis <= (now + CommandFilter.DAY_MS);
            case "w":
            case "week":
                return pojo.beginMillis <= (now + CommandFilter.WEEK_MS);
            case "a":
            case "allday":
                return pojo.allDay;
            default:
                return true;
        }
    }

    private static void emitFilterHelp(@NonNull Context context, @NonNull Searcher searcher) {
        CommandPojo[] filters = new CommandPojo[]{
                new CommandPojo(CommandPojo.SCHEME + "c/t", ".c.t — " + context.getString(R.string.file_filter_today),
                        context.getString(R.string.filter_cal_today_desc), ".c.t ", R.drawable.ic_timer),
                new CommandPojo(CommandPojo.SCHEME + "c/w", ".c.w — " + context.getString(R.string.file_filter_week),
                        context.getString(R.string.filter_cal_week_desc), ".c.w ", R.drawable.ic_timer),
                new CommandPojo(CommandPojo.SCHEME + "c/p", ".c.p — " + context.getString(R.string.filter_past),
                        context.getString(R.string.filter_cal_past_desc), ".c.p ", R.drawable.ic_history),
                new CommandPojo(CommandPojo.SCHEME + "c/a", ".c.a — " + context.getString(R.string.filter_allday),
                        context.getString(R.string.filter_cal_allday_desc), ".c.a ", R.drawable.ic_timer)
        };
        int rel = 1000;
        for (CommandPojo p : filters) {
            p.relevance = rel--;
            if (!searcher.addResult(p)) return;
        }
    }

    @NonNull
    private List<CalendarPojo> queryEventsCached(@NonNull Context context) {
        long now = System.currentTimeMillis();
        if (lastQueriedAt > 0L && (now - lastQueriedAt) <= CACHE_TTL_MS) {
            return cachedEvents;
        }
        List<CalendarPojo> results = new ArrayList<>();
        Uri.Builder builder = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(builder, now - LOOKBACK_MILLIS);
        ContentUris.appendId(builder, now + LOOKAHEAD_MILLIS);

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
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to query calendar events", e);
        }

        cachedEvents = Collections.unmodifiableList(results);
        lastQueriedAt = now;
        return cachedEvents;
    }

    @NonNull
    public static String formatDuration(long beginMillis, long endMillis) {
        long mins = Math.max(0L, TimeUnit.MILLISECONDS.toMinutes(endMillis - beginMillis));
        if (mins < 60L) {
            return mins + "m";
        }
        long hrs = mins / 60L;
        long rem = mins % 60L;
        return rem == 0L ? (hrs + "h") : (hrs + "h " + rem + "m");
    }
}
