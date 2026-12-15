package fr.neamar.kiss.epub;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Persistent reading progress, bookmarks, and typography preferences for KISS Extended's EPUB Reader.
 */
public final class EpubReadingStore {
    private static final String KEY_PROGRESS = "epub-progress-v1";
    private static final String KEY_BOOKMARKS = "epub-bookmarks-v1";
    public static final String PREF_THEME = "epub-reader-theme";      // "oled", "sepia", "paper", "slate"
    public static final String PREF_FONT_SIZE = "epub-reader-size";   // 14..28 sp
    public static final String PREF_FONT_FACE = "epub-reader-face";   // "serif", "sans", "mono"
    public static final String PREF_LINE_MULT = "epub-reader-line";   // 1.35f, 1.55f, 1.8f

    public static final class Progress {
        @NonNull
        public final String bookPath;
        @NonNull
        public final String bookTitle;
        public final int chapterIndex;
        public final int totalChapters;
        public final float scrollFraction;
        public final long lastReadMs;

        public Progress(@NonNull String bookPath, @NonNull String bookTitle,
                        int chapterIndex, int totalChapters, float scrollFraction, long lastReadMs) {
            this.bookPath = bookPath;
            this.bookTitle = bookTitle;
            this.chapterIndex = chapterIndex;
            this.totalChapters = Math.max(1, totalChapters);
            this.scrollFraction = Math.max(0f, Math.min(1f, scrollFraction));
            this.lastReadMs = lastReadMs;
        }

        public int overallPercent() {
            float pos = (chapterIndex + scrollFraction) / Math.max(1, totalChapters);
            return Math.max(1, Math.min(100, Math.round(pos * 100f)));
        }
    }

    public static final class Bookmark {
        @NonNull
        public final String id;
        @NonNull
        public final String bookPath;
        @NonNull
        public final String bookTitle;
        public final int chapterIndex;
        @NonNull
        public final String chapterTitle;
        public final float scrollFraction;
        @NonNull
        public final String snippet;
        public final long createdAtMs;

        public Bookmark(@NonNull String id, @NonNull String bookPath, @NonNull String bookTitle,
                        int chapterIndex, @NonNull String chapterTitle, float scrollFraction,
                        @NonNull String snippet, long createdAtMs) {
            this.id = id;
            this.bookPath = bookPath;
            this.bookTitle = bookTitle;
            this.chapterIndex = chapterIndex;
            this.chapterTitle = chapterTitle;
            this.scrollFraction = Math.max(0f, Math.min(1f, scrollFraction));
            this.snippet = snippet;
            this.createdAtMs = createdAtMs;
        }
    }

    private EpubReadingStore() {
    }

    public static void saveProgress(@NonNull Context context, @NonNull Progress p) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        JSONObject root = readJsonObject(prefs.getString(KEY_PROGRESS, "{}"));
        try {
            JSONObject obj = new JSONObject();
            obj.put("title", p.bookTitle);
            obj.put("ch", p.chapterIndex);
            obj.put("total", p.totalChapters);
            obj.put("scroll", p.scrollFraction);
            obj.put("ts", p.lastReadMs);
            root.put(p.bookPath, obj);
            prefs.edit().putString(KEY_PROGRESS, root.toString()).apply();
        } catch (JSONException ignored) {
        }
    }

    @Nullable
    public static Progress getProgress(@NonNull Context context, @NonNull String bookPath) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        JSONObject root = readJsonObject(prefs.getString(KEY_PROGRESS, "{}"));
        JSONObject obj = root.optJSONObject(bookPath);
        if (obj == null) return null;
        return new Progress(
                bookPath,
                obj.optString("title", ""),
                obj.optInt("ch", 0),
                obj.optInt("total", 1),
                (float) obj.optDouble("scroll", 0.0),
                obj.optLong("ts", 0L)
        );
    }

    @NonNull
    public static List<Progress> getAllProgress(@NonNull Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        JSONObject root = readJsonObject(prefs.getString(KEY_PROGRESS, "{}"));
        List<Progress> list = new ArrayList<>();
        java.util.Iterator<String> keys = root.keys();
        while (keys.hasNext()) {
            String path = keys.next();
            JSONObject obj = root.optJSONObject(path);
            if (obj != null) {
                list.add(new Progress(
                        path,
                        obj.optString("title", ""),
                        obj.optInt("ch", 0),
                        obj.optInt("total", 1),
                        (float) obj.optDouble("scroll", 0.0),
                        obj.optLong("ts", 0L)
                ));
            }
        }
        Collections.sort(list, (a, b) -> Long.compare(b.lastReadMs, a.lastReadMs));
        return list;
    }

    public static void addBookmark(@NonNull Context context, @NonNull Bookmark bm) {
        List<Bookmark> all = new ArrayList<>(getAllBookmarks(context));
        all.add(0, bm);
        saveBookmarks(context, all);
    }

    public static void removeBookmark(@NonNull Context context, @NonNull String bookmarkId) {
        List<Bookmark> all = new ArrayList<>(getAllBookmarks(context));
        for (int i = all.size() - 1; i >= 0; i--) {
            if (all.get(i).id.equals(bookmarkId)) {
                all.remove(i);
            }
        }
        saveBookmarks(context, all);
    }

    @NonNull
    public static List<Bookmark> getBookmarksForBook(@NonNull Context context, @NonNull String bookPath) {
        List<Bookmark> out = new ArrayList<>();
        for (Bookmark b : getAllBookmarks(context)) {
            if (b.bookPath.equals(bookPath)) {
                out.add(b);
            }
        }
        return out;
    }

    @NonNull
    public static List<Bookmark> getAllBookmarks(@NonNull Context context) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        String raw = prefs.getString(KEY_BOOKMARKS, "[]");
        List<Bookmark> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                out.add(new Bookmark(
                        o.optString("id", String.valueOf(i)),
                        o.optString("path", ""),
                        o.optString("title", ""),
                        o.optInt("ch", 0),
                        o.optString("chTitle", ""),
                        (float) o.optDouble("scroll", 0.0),
                        o.optString("snippet", ""),
                        o.optLong("ts", 0L)
                ));
            }
        } catch (JSONException ignored) {
        }
        return out;
    }

    private static void saveBookmarks(@NonNull Context context, @NonNull List<Bookmark> list) {
        JSONArray arr = new JSONArray();
        for (Bookmark b : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("id", b.id);
                o.put("path", b.bookPath);
                o.put("title", b.bookTitle);
                o.put("ch", b.chapterIndex);
                o.put("chTitle", b.chapterTitle);
                o.put("scroll", b.scrollFraction);
                o.put("snippet", b.snippet);
                o.put("ts", b.createdAtMs);
                arr.put(o);
            } catch (JSONException ignored) {
            }
        }
        PreferenceManager.getDefaultSharedPreferences(context)
                .edit().putString(KEY_BOOKMARKS, arr.toString()).apply();
    }

    @NonNull
    private static JSONObject readJsonObject(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) return new JSONObject();
        try {
            return new JSONObject(raw);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }
}
