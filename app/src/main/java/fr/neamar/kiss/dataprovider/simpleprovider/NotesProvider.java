package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.preference.PreferenceManager;

import java.lang.ref.WeakReference;
import java.util.List;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.MultiTokenMatcher;
import fr.neamar.kiss.command.NotesStore;
import fr.neamar.kiss.pojo.NotePojo;
import fr.neamar.kiss.searcher.Searcher;

public class NotesProvider extends SimpleProvider<NotePojo> {
    private static final int MAX_RECENT = 30;
    private final WeakReference<Context> contextReference;

    public NotesProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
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

        String trimmed = query == null ? "" : query.trim();
        List<NotesStore.NoteEntry> notes = NotesStore.readNotes(context);

        if (trimmed.isEmpty()) {
            if (notes.isEmpty()) {
                NotePojo empty = NotePojo.emptyNotice(
                        context.getString(R.string.notes_empty_title),
                        context.getString(R.string.notes_empty_subtitle)
                );
                empty.relevance = 1000;
                searcher.addResult(empty);
                return;
            }
            int limit = Math.min(MAX_RECENT, notes.size());
            int relevance = 1000;
            for (int i = 0; i < limit; i++) {
                NotesStore.NoteEntry entry = notes.get(i);
                NotePojo pojo = new NotePojo(
                        NotePojo.SCHEME + entry.lineIndex,
                        entry.lineIndex,
                        entry.text,
                        entry.timestamp,
                        entry.text,
                        false,
                        false
                );
                pojo.relevance = relevance--;
                if (!searcher.addResult(pojo)) {
                    return;
                }
            }
            return;
        }

        // Top result: instant capture on Enter!
        NotePojo capture = NotePojo.captureAction(
                context.getString(R.string.notes_capture_label, trimmed),
                trimmed,
                context.getString(R.string.notes_capture_subtitle)
        );
        capture.relevance = 1000;
        if (!searcher.addResult(capture)) {
            return;
        }

        // Below capture: search existing notes with multi-word AND
        MultiTokenMatcher matcher = new MultiTokenMatcher(trimmed);
        if (matcher.isEmpty()) {
            return;
        }
        for (NotesStore.NoteEntry entry : notes) {
            if (searcher.isCancelled()) {
                return;
            }
            NotePojo pojo = new NotePojo(
                    NotePojo.SCHEME + entry.lineIndex,
                    entry.lineIndex,
                    entry.text,
                    entry.timestamp,
                    entry.text,
                    false,
                    false
            );
            int score = matcher.matchAll(pojo.normalizedName, pojo.normalizedTimestamp);
            if (score > 0) {
                pojo.relevance = Math.min(900, score);
                if (!searcher.addResult(pojo)) {
                    return;
                }
            }
        }
    }
}
