package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.CommandFilter;
import fr.neamar.kiss.command.NotesStore;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.pojo.NotePojo;
import fr.neamar.kiss.pojo.Pojo;
import fr.neamar.kiss.searcher.Searcher;

public class NotesProvider extends SimpleProvider<NotePojo> implements PaginatedProvider {
    private final WeakReference<Context> contextReference;
    private final PageCursor<NotePojo> pageCursor = new PageCursor<>();

    public NotesProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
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
        if (!prefs.getBoolean("enable-notes", true)) {
            return;
        }

        CommandFilter.Parsed parsed = CommandFilter.parse(query);
        if (parsed.isDiscover) {
            pageCursor.clear();
            emitFilterHelp(context, searcher);
            return;
        }

        List<NotesStore.NoteEntry> notes = NotesStore.readNotes(context);
        if (parsed.facet.isEmpty() && parsed.searchPart.isEmpty()) {
            if (notes.isEmpty()) {
                pageCursor.clear();
                NotePojo empty = NotePojo.emptyNotice(
                        context.getString(R.string.notes_empty_title),
                        context.getString(R.string.notes_empty_subtitle)
                );
                empty.relevance = 1000;
                searcher.addResult(empty);
                return;
            }
            List<NotePojo> all = new ArrayList<>(notes.size());
            for (NotesStore.NoteEntry entry : notes) {
                all.add(toPojo(entry));
            }
            pageCursor.emitFirstPage(all, searcher, 1000);
            return;
        }

        // Instant capture on Enter when typing a plain note without a filter
        if (parsed.facet.isEmpty() && !parsed.searchPart.isEmpty()) {
            NotePojo capture = NotePojo.captureAction(
                    context.getString(R.string.notes_capture_label, parsed.searchPart),
                    parsed.searchPart,
                    context.getString(R.string.notes_capture_subtitle)
            );
            capture.relevance = 1500;
            if (!searcher.addResult(capture)) {
                return;
            }
        }

        long now = System.currentTimeMillis();
        String todayPrefix = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date(now));
        List<NotePojo> matched = new ArrayList<>();
        for (NotesStore.NoteEntry entry : notes) {
            if (searcher.isCancelled()) {
                return;
            }
            if (parsed.hasFilters() && !parsed.matchesAllFacets(f -> matchesFacet(entry, f, todayPrefix, now))) {
                continue;
            }
            NotePojo pojo = toPojo(entry);
            if (!parsed.searchPart.isEmpty()) {
                String combined = entry.text + " " + entry.timestamp;
                if (!parsed.matchesText(combined, pojo.normalizedName, pojo.normalizedTimestamp)) {
                    continue;
                }
            }
            matched.add(pojo);
        }

        if ("old".equals(parsed.sortMode)) {
            java.util.Collections.reverse(matched);
        } else if ("az".equals(parsed.sortMode)) {
            matched.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        }

        pageCursor.emitFirstPage(matched, searcher, 900);
    }

    private static boolean matchesFacet(@NonNull NotesStore.NoteEntry entry, @NonNull String facet,
                                        @NonNull String todayPrefix, long now) {
        switch (facet) {
            case "t":
            case "today":
                return entry.timestamp.startsWith(todayPrefix);
            case "w":
            case "week":
                long ts = parseNoteTimestamp(entry.timestamp);
                return ts > 0L && CommandFilter.isThisWeek(ts, now);
            case "l":
            case "link":
            case "links":
                return CommandFilter.hasLink(entry.text);
            default:
                return true;
        }
    }

    private static long parseNoteTimestamp(@NonNull String ts) {
        if (ts.length() < 10) return 0L;
        try {
            Date d = new SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(ts.substring(0, 10));
            return d != null ? d.getTime() : 0L;
        } catch (Exception e) {
            return 0L;
        }
    }

    private static void emitFilterHelp(@NonNull Context context, @NonNull Searcher searcher) {
        CommandPojo[] filters = new CommandPojo[]{
                new CommandPojo(CommandPojo.SCHEME + "i/t", ".i.t — " + context.getString(R.string.file_filter_today),
                        context.getString(R.string.filter_notes_today_desc), ".i.t ", R.drawable.ic_timer),
                new CommandPojo(CommandPojo.SCHEME + "i/w", ".i.w — " + context.getString(R.string.file_filter_week),
                        context.getString(R.string.filter_notes_week_desc), ".i.w ", R.drawable.ic_timer),
                new CommandPojo(CommandPojo.SCHEME + "i/l", ".i.l — " + context.getString(R.string.filter_links),
                        context.getString(R.string.filter_notes_links_desc), ".i.l ", R.drawable.ic_public)
        };
        int rel = 1000;
        for (CommandPojo p : filters) {
            p.relevance = rel--;
            if (!searcher.addResult(p)) return;
        }
    }

    @NonNull
    private static NotePojo toPojo(@NonNull NotesStore.NoteEntry entry) {
        return new NotePojo(
                NotePojo.SCHEME + entry.lineIndex,
                entry.lineIndex,
                entry.text,
                entry.timestamp,
                entry.text,
                false,
                false
        );
    }
}
