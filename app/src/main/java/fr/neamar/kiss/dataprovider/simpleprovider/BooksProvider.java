package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;
import android.os.Environment;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.CommandFilter;
import fr.neamar.kiss.epub.EpubReadingStore;
import fr.neamar.kiss.pojo.BookPojo;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.pojo.Pojo;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.utils.Permission;

/**
 * Unified .b / .book Bookshelf & EPUB Library domain:
 * - .b.          -> filter discovery (.b.r reading, .b.m bookmarks, .b.az A-Z, .b.big largest)
 * - .b           -> all EPUB books on device (currently reading floated to #1 with Ch & % progress)
 * - .b <query>   -> instant diacritic/Turkish-folded search across library
 * - .b.r         -> currently reading books sorted by last read
 * - .b.m         -> all saved bookmarks across all books (tap to jump straight to exact page)
 */
public class BooksProvider extends SimpleProvider<Pojo> implements PaginatedProvider {
    private static final long SCAN_TTL_MS = 30_000L;
    private static final int MAX_SCAN_DEPTH = 6;

    private final Context context;
    private final PageCursor<Pojo> pageCursor = new PageCursor<>();
    private volatile List<File> cachedEpubs = Collections.emptyList();
    private volatile long lastScanMs = 0L;

    public BooksProvider(@NonNull Context context) {
        this.context = context.getApplicationContext();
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
    public boolean mayFindById(String id) {
        return id != null && id.startsWith(BookPojo.SCHEME);
    }

    @Override
    @Nullable
    public Pojo findById(String id) {
        if (id == null || !id.startsWith(BookPojo.SCHEME)) return null;
        String path = id.substring(BookPojo.SCHEME.length());
        File f = new File(path);
        if (!f.exists() || !f.isFile()) return null;
        EpubReadingStore.Progress p = EpubReadingStore.getProgress(context, path);
        String title = (p != null && !p.bookTitle.isEmpty()) ? p.bookTitle : stripExt(f.getName());
        String sub = buildBookSubtitle(f, p);
        return new BookPojo(id, title, sub, path,
                p != null ? p.chapterIndex : 0,
                p != null ? p.scrollFraction : 0f,
                false, null, f.length(), p != null ? p.lastReadMs : 0L);
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        pageCursor.clear();
        CommandFilter.Parsed filter = CommandFilter.parse(query);

        if (filter.isDiscover) {
            emitFilterDiscovery(searcher);
            return;
        }

        if (filter.hasInclude("m", "bm", "bookmark", "bookmarks")) {
            handleBookmarks(filter, searcher);
            return;
        }

        if (!Permission.hasStorageAccess(context)) {
            CommandPojo perm = new CommandPojo(
                    CommandPojo.SCHEME + "books/permission",
                    context.getString(R.string.files_permission_title),
                    context.getString(R.string.books_permission_desc),
                    ".f",
                    R.drawable.ic_file_doc
            );
            perm.relevance = 1000;
            searcher.addResult(perm);
            return;
        }

        List<File> epubs = getEpubsCached();
        Map<String, EpubReadingStore.Progress> progressMap = new HashMap<>();
        for (EpubReadingStore.Progress p : EpubReadingStore.getAllProgress(context)) {
            progressMap.put(p.bookPath, p);
        }

        boolean readingOnly = filter.hasInclude("r", "reading", "recent");
        List<BookPojo> reading = new ArrayList<>();
        List<BookPojo> unread = new ArrayList<>();

        for (File f : epubs) {
            if (searcher.isCancelled()) return;
            String path = f.getAbsolutePath();
            EpubReadingStore.Progress p = progressMap.get(path);
            if (readingOnly && p == null) continue;

            String title = (p != null && !p.bookTitle.isEmpty()) ? p.bookTitle : stripExt(f.getName());
            String folder = f.getParentFile() != null ? f.getParentFile().getName() : "";
            String combined = title + " " + f.getName() + " " + folder;
            if (!filter.searchPart.isEmpty() && !filter.matchesText(combined)) {
                continue;
            }

            BookPojo pojo = new BookPojo(
                    BookPojo.SCHEME + path,
                    title,
                    buildBookSubtitle(f, p),
                    path,
                    p != null ? p.chapterIndex : 0,
                    p != null ? p.scrollFraction : 0f,
                    false,
                    null,
                    f.length(),
                    p != null ? p.lastReadMs : 0L
            );
            if (p != null) {
                reading.add(pojo);
            } else {
                unread.add(pojo);
            }
        }

        Collections.sort(reading, (a, b) -> Long.compare(b.lastReadMs, a.lastReadMs));
        Collections.sort(unread, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));

        List<Pojo> combined = new ArrayList<>(reading.size() + unread.size());
        combined.addAll(reading);
        combined.addAll(unread);

        if ("az".equals(filter.sortMode)) {
            Collections.sort(combined, (a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        } else if ("big".equals(filter.sortMode)) {
            Collections.sort(combined, (a, b) -> Long.compare(((BookPojo) b).sizeBytes, ((BookPojo) a).sizeBytes));
        } else if ("old".equals(filter.sortMode)) {
            Collections.reverse(combined);
        }

        if (combined.isEmpty()) {
            CommandPojo empty = new CommandPojo(
                    CommandPojo.SCHEME + "books/empty",
                    context.getString(R.string.books_empty_title),
                    context.getString(R.string.books_empty_desc),
                    ".f epub",
                    R.drawable.ic_file_doc
            );
            empty.relevance = 1000;
            searcher.addResult(empty);
            return;
        }

        pageCursor.emitFirstPage(combined, searcher, 1000);
    }

    private void handleBookmarks(@NonNull CommandFilter.Parsed filter, @NonNull Searcher searcher) {
        List<EpubReadingStore.Bookmark> all = EpubReadingStore.getAllBookmarks(context);
        List<Pojo> matched = new ArrayList<>();
        for (EpubReadingStore.Bookmark b : all) {
            if (searcher.isCancelled()) return;
            String combined = b.bookTitle + " " + b.chapterTitle + " " + b.snippet;
            if (!filter.searchPart.isEmpty() && !filter.matchesText(combined)) {
                continue;
            }
            String title = b.bookTitle + " · Ch " + (b.chapterIndex + 1);
            String sub = b.snippet.isEmpty() ? b.chapterTitle : b.snippet;
            matched.add(new BookPojo(
                    BookPojo.SCHEME + "bm/" + b.id,
                    title,
                    sub,
                    b.bookPath,
                    b.chapterIndex,
                    b.scrollFraction,
                    true,
                    b.id,
                    0L,
                    b.createdAtMs
            ));
        }
        if (matched.isEmpty()) {
            CommandPojo empty = new CommandPojo(
                    CommandPojo.SCHEME + "books/nobm",
                    context.getString(R.string.epub_no_bookmarks),
                    context.getString(R.string.books_bookmarks_hint),
                    ".b",
                    R.drawable.ic_shortcut_pin
            );
            empty.relevance = 1000;
            searcher.addResult(empty);
            return;
        }
        pageCursor.emitFirstPage(matched, searcher, 1000);
    }

    private void emitFilterDiscovery(@NonNull Searcher searcher) {
        int rel = 1000;
        CommandPojo[] items = new CommandPojo[]{
                new CommandPojo(
                        CommandPojo.SCHEME + "books/filter/r",
                        ".b.r — " + context.getString(R.string.filter_books_reading),
                        context.getString(R.string.filter_books_reading_desc),
                        ".b.r ",
                        R.drawable.ic_action_peek
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "books/filter/m",
                        ".b.m — " + context.getString(R.string.filter_books_bookmarks),
                        context.getString(R.string.filter_books_bookmarks_desc),
                        ".b.m ",
                        R.drawable.ic_shortcut_pin
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "books/filter/az",
                        ".b.az — " + context.getString(R.string.filter_books_az),
                        context.getString(R.string.filter_books_az_desc),
                        ".b.az ",
                        R.drawable.ic_search
                ),
                new CommandPojo(
                        CommandPojo.SCHEME + "books/filter/big",
                        ".b.big — " + context.getString(R.string.filter_books_big),
                        context.getString(R.string.filter_books_big_desc),
                        ".b.big ",
                        R.drawable.setting_storage
                )
        };
        for (CommandPojo item : items) {
            item.relevance = rel--;
            if (!searcher.addResult(item)) return;
        }
    }

    @NonNull
    private List<File> getEpubsCached() {
        long now = System.currentTimeMillis();
        if (!cachedEpubs.isEmpty() && (now - lastScanMs) < SCAN_TTL_MS) {
            return cachedEpubs;
        }
        List<File> found = new ArrayList<>();
        File root = Environment.getExternalStorageDirectory();
        if (root != null && root.exists()) {
            scanForEpubs(root, 0, found);
        }
        cachedEpubs = found;
        lastScanMs = now;
        return found;
    }

    private static void scanForEpubs(@NonNull File dir, int depth, @NonNull List<File> out) {
        if (depth > MAX_SCAN_DEPTH || out.size() >= 1000) return;
        File[] children = dir.listFiles();
        if (children == null) return;
        for (File f : children) {
            String name = f.getName();
            if (name.startsWith(".")) continue;
            if (f.isDirectory()) {
                if ("Android".equals(name) && depth == 0) continue;
                scanForEpubs(f, depth + 1, out);
            } else if (name.toLowerCase(Locale.ROOT).endsWith(".epub")) {
                out.add(f);
            }
        }
    }

    @NonNull
    private static String buildBookSubtitle(@NonNull File f, @Nullable EpubReadingStore.Progress p) {
        String size = FilesProvider.formatFileSize(f.length());
        String folder = f.getParentFile() != null ? f.getParentFile().getName() : "";
        if (p != null) {
            return String.format(Locale.US, "Reading · Ch %d/%d (%d%%) · %s",
                    p.chapterIndex + 1, p.totalChapters, p.overallPercent(), size);
        }
        return folder.isEmpty() ? ("EPUB · " + size) : (folder + " · " + size);
    }

    @NonNull
    private static String stripExt(@NonNull String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
