package fr.neamar.kiss.command;

import android.content.Context;
import android.os.Environment;

import androidx.annotation.NonNull;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.Permission;

/**
 * Plain-text Markdown inbox backed by Documents/kiss-notes.md (with app-private fallback).
 */
public final class NotesStore {
    private static final String TAG = NotesStore.class.getSimpleName();
    private static final String FILE_NAME = "kiss-notes.md";

    private static volatile List<NoteEntry> cachedNotes = null;
    private static volatile long cachedMtime = -1L;
    private static volatile String cachedPath = null;

    public static final class NoteEntry {
        public final int lineIndex;
        @NonNull
        public final String timestamp;
        @NonNull
        public final String text;
        @NonNull
        public final String rawLine;

        public NoteEntry(int lineIndex, @NonNull String timestamp, @NonNull String text, @NonNull String rawLine) {
            this.lineIndex = lineIndex;
            this.timestamp = timestamp;
            this.text = text;
            this.rawLine = rawLine;
        }
    }

    private NotesStore() {
    }

    @NonNull
    public static File getNotesFile(@NonNull Context context) {
        if (Permission.hasStorageAccess(context)) {
            File docs = new File(Environment.getExternalStorageDirectory(), "Documents");
            if (docs.exists() || docs.mkdirs()) {
                return new File(docs, FILE_NAME);
            }
        }
        File fallbackDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS);
        if (fallbackDir == null) {
            fallbackDir = context.getFilesDir();
        }
        return new File(fallbackDir, FILE_NAME);
    }

    @NonNull
    public static String formatNewLine(@NonNull String text, long nowMillis) {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US);
        return "- " + sdf.format(new Date(nowMillis)) + " — " + text.replace('\n', ' ').trim();
    }

    @NonNull
    public static NoteEntry parseLine(int index, @NonNull String rawLine) {
        String trimmed = rawLine.trim();
        if (trimmed.startsWith("- ")) {
            trimmed = trimmed.substring(2).trim();
        }
        int sep = trimmed.indexOf(" — ");
        if (sep > 0 && sep <= 20) {
            String ts = trimmed.substring(0, sep).trim();
            String body = trimmed.substring(sep + 3).trim();
            return new NoteEntry(index, ts, body, rawLine);
        }
        return new NoteEntry(index, "", trimmed, rawLine);
    }

    public static boolean appendNote(@NonNull Context context, @NonNull String text) {
        String clean = text.trim();
        if (clean.isEmpty()) {
            return false;
        }
        File file = getNotesFile(context);
        String line = formatNewLine(clean, System.currentTimeMillis());
        try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(file, true), StandardCharsets.UTF_8)) {
            writer.write(line);
            writer.write('\n');
            cachedMtime = -1L;
            return true;
        } catch (IOException e) {
            Log.w(TAG, "Unable to append note to " + file.getAbsolutePath(), e);
            return false;
        }
    }

    @NonNull
    public static List<NoteEntry> readNotes(@NonNull Context context) {
        File file = getNotesFile(context);
        if (!file.exists()) {
            cachedNotes = Collections.emptyList();
            cachedMtime = 0L;
            cachedPath = file.getAbsolutePath();
            return Collections.emptyList();
        }
        long mtime = file.lastModified();
        String path = file.getAbsolutePath();
        List<NoteEntry> cached = cachedNotes;
        if (cached != null && mtime == cachedMtime && path.equals(cachedPath)) {
            return cached;
        }
        List<NoteEntry> entries = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            int idx = 0;
            while ((line = reader.readLine()) != null) {
                if (!line.trim().isEmpty()) {
                    entries.add(parseLine(idx, line));
                }
                idx++;
            }
        } catch (IOException e) {
            Log.w(TAG, "Unable to read notes from " + file.getAbsolutePath(), e);
        }
        // Newest first
        Collections.reverse(entries);
        List<NoteEntry> result = Collections.unmodifiableList(entries);
        cachedNotes = result;
        cachedMtime = mtime;
        cachedPath = path;
        return result;
    }

    public static boolean deleteNote(@NonNull Context context, int targetLineIndex) {
        File file = getNotesFile(context);
        if (!file.exists()) {
            return false;
        }
        List<String> remaining = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line;
            int idx = 0;
            while ((line = reader.readLine()) != null) {
                if (idx != targetLineIndex) {
                    remaining.add(line);
                }
                idx++;
            }
        } catch (IOException e) {
            Log.w(TAG, "Unable to read notes for deletion", e);
            return false;
        }

        try (OutputStreamWriter writer = new OutputStreamWriter(new FileOutputStream(file, false), StandardCharsets.UTF_8)) {
            for (String l : remaining) {
                writer.write(l);
                writer.write('\n');
            }
            cachedMtime = -1L;
            return true;
        } catch (IOException e) {
            Log.w(TAG, "Unable to rewrite notes file", e);
            return false;
        }
    }
}
