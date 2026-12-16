package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.webkit.MimeTypeMap;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.MultiTokenMatcher;
import fr.neamar.kiss.dataprovider.ReloadFilter;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.pojo.FilePojo;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.utils.Permission;

public class FilesProvider extends SimpleProvider<FilePojo> implements PaginatedProvider {
    private static final int MAX_INDEXED_FILES = 10_000;
    private static final int MAX_DEPTH = 8;
    public static final int BROWSE_PAGE_SIZE = 40;
    private static final long CACHE_TTL_MS = 5L * 60L * 1000L; // 5 minutes for battery efficiency
    private static final long LARGE_FILE_BYTES = 10L * 1024L * 1024L;
    private static final long DAY_MS = 24L * 60L * 60L * 1000L;
    private static final Set<String> DOC_EXTENSIONS = new HashSet<>(Arrays.asList(
            "pdf", "doc", "docx", "txt", "md", "xls", "xlsx", "ppt", "pptx", "odt", "rtf", "csv", "epub"
    ));
    private static final Set<String> IMAGE_EXTENSIONS = new HashSet<>(Arrays.asList(
            "jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp", "svg"
    ));
    private static final Set<String> VIDEO_EXTENSIONS = new HashSet<>(Arrays.asList(
            "mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v"
    ));
    private static final Set<String> AUDIO_EXTENSIONS = new HashSet<>(Arrays.asList(
            "mp3", "m4a", "flac", "wav", "ogg", "opus", "aac", "wma"
    ));
    private static final Set<String> ARCHIVE_EXTENSIONS = new HashSet<>(Arrays.asList(
            "zip", "tar", "gz", "tgz", "7z", "rar", "bz2", "xz"
    ));
    private static final Set<String> APK_EXTENSIONS = new HashSet<>(Arrays.asList(
            "apk", "apks", "xapk"
    ));
    public static final String PREF_PINNED_FOLDERS = "files-pinned-folders";

    private static final Set<String> EXCLUDED_DIRS = new HashSet<>(Arrays.asList(
            "android", ".thumbnails", "lost+found", ".trash", ".trashed"
    ));

    private final WeakReference<Context> contextReference;
    private final ExecutorService executor = new ThreadPoolExecutor(
            0, 1, 30L, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private final AtomicBoolean indexing = new AtomicBoolean(false);

    private volatile List<FilePojo> cachedFiles = Collections.emptyList();
    private volatile long lastIndexedAt = 0L;

    // Lightweight lazy pagination cursor for uncapped folder browsing AND smart vaults
    private final Object browseLock = new Object();
    private List<File> activeBrowseFiles = Collections.emptyList();
    private String activeBrowseRootPath = "";
    private int activeBrowseOffset = 0;
    private final PageCursor<FilePojo> vaultCursor = new PageCursor<>();

    // Interactive File Manager Capsule state (Sort / Type Filter / Hidden / Soft-Delete Undo)
    private volatile String interactiveSortMode = "new"; // "new", "big", "az", "old"
    private volatile String interactiveTypeFilter = "";  // "", "i", "v", "au", "d", "z", "apk", "l"
    private volatile boolean interactiveShowHidden = false;
    private final Set<String> pendingDeletePaths = Collections.synchronizedSet(new HashSet<>());

    @NonNull
    public String getInteractiveSortMode() {
        return interactiveSortMode;
    }

    public void setInteractiveSortMode(@NonNull String mode) {
        this.interactiveSortMode = mode;
    }

    @NonNull
    public String cycleInteractiveSortMode() {
        switch (interactiveSortMode) {
            case "new":
                interactiveSortMode = "big";
                break;
            case "big":
                interactiveSortMode = "az";
                break;
            case "az":
                interactiveSortMode = "old";
                break;
            default:
                interactiveSortMode = "new";
                break;
        }
        return interactiveSortMode;
    }

    @NonNull
    public String getInteractiveTypeFilter() {
        return interactiveTypeFilter;
    }

    public void setInteractiveTypeFilter(@NonNull String facet) {
        this.interactiveTypeFilter = facet;
    }

    public boolean isInteractiveShowHidden() {
        return interactiveShowHidden;
    }

    public void setInteractiveShowHidden(boolean showHidden) {
        this.interactiveShowHidden = showHidden;
    }

    public void addPendingDeletePaths(@NonNull java.util.Collection<String> paths) {
        pendingDeletePaths.addAll(paths);
    }

    public void removePendingDeletePaths(@NonNull java.util.Collection<String> paths) {
        pendingDeletePaths.removeAll(paths);
    }

    @NonNull
    public static File resolveBrowseDir(@NonNull String rawQuery) {
        File root = Environment.getExternalStorageDirectory();
        fr.neamar.kiss.command.CommandFilter.Parsed parsed = fr.neamar.kiss.command.CommandFilter.parse(rawQuery);
        String sp = parsed.searchPart;
        if (!sp.contains("/")) {
            return root;
        }
        String clean = sp.startsWith("/") ? sp.substring(1) : sp;
        int lastSlash = clean.lastIndexOf('/');
        String dirPart = lastSlash >= 0 ? clean.substring(0, lastSlash).trim() : "";
        if (dirPart.isEmpty()) {
            return root;
        }
        File candidate = new File(root, dirPart);
        return (candidate.exists() && candidate.isDirectory()) ? candidate : root;
    }

    public FilesProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
        // Lazy-indexed on first .f / .. query to keep cold startup & idle battery at 0%
    }

    @Override
    public void reload(ReloadFilter filter) {
        lastIndexedAt = 0L;
        triggerBackgroundIndexIfPermitted();
    }

    private void triggerBackgroundIndexIfPermitted() {
        Context context = contextReference.get();
        if (context == null || !Permission.hasStorageAccess(context)) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!prefs.getBoolean("enable-files", true)) {
            return;
        }
        if (!indexing.compareAndSet(false, true)) {
            return;
        }
        executor.execute(() -> {
            try {
                File root = Environment.getExternalStorageDirectory();
                List<FilePojo> collected = indexDirectory(root);
                collected.sort((a, b) -> Long.compare(b.lastModified, a.lastModified));
                cachedFiles = Collections.unmodifiableList(collected);
                lastIndexedAt = System.currentTimeMillis();
            } finally {
                indexing.set(false);
            }
        });
    }

    @Override
    public boolean hasMorePages() {
        return hasMoreBrowseFiles() || vaultCursor.hasMore();
    }

    @NonNull
    @Override
    public List<? extends fr.neamar.kiss.pojo.Pojo> loadNextPage() {
        if (hasMoreBrowseFiles()) {
            return loadNextBrowsePage();
        }
        return vaultCursor.loadNextPage();
    }

    @Override
    public void clearPageSession() {
        clearBrowseSession();
        vaultCursor.clear();
    }

    public boolean hasMoreBrowseFiles() {
        synchronized (browseLock) {
            return activeBrowseOffset < activeBrowseFiles.size();
        }
    }

    public void clearBrowseSession() {
        synchronized (browseLock) {
            activeBrowseFiles = Collections.emptyList();
            activeBrowseOffset = 0;
        }
    }

    @NonNull
    public List<FilePojo> loadNextBrowsePage() {
        List<File> slice;
        int start;
        String rootPath;
        synchronized (browseLock) {
            if (activeBrowseFiles.isEmpty() || activeBrowseOffset >= activeBrowseFiles.size()) {
                return Collections.emptyList();
            }
            start = activeBrowseOffset;
            int end = Math.min(start + BROWSE_PAGE_SIZE, activeBrowseFiles.size());
            activeBrowseOffset = end;
            rootPath = activeBrowseRootPath;
            slice = new ArrayList<>(activeBrowseFiles.subList(start, end));
        }
        List<FilePojo> page = new ArrayList<>(slice.size());
        // Reversed so lower-relevance (older) items sit at index 0 (top of stackFromBottom list)
        for (int i = slice.size() - 1; i >= 0; i--) {
            FilePojo pojo = toFilePojo(slice.get(i), rootPath);
            pojo.relevance = 1000 - (start + i);
            page.add(pojo);
        }
        return page;
    }

    @Nullable
    public FilePojo getMostRecentFile() {
        List<FilePojo> files = cachedFiles;
        return files.isEmpty() ? null : files.get(0);
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        Context context = contextReference.get();
        if (context == null) {
            return;
        }
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        if (!prefs.getBoolean("enable-files", true)) {
            return;
        }

        if (!Permission.hasStorageAccess(context)) {
            FilePojo prompt = FilePojo.permissionPrompt(
                    context.getString(R.string.files_permission_title),
                    context.getString(R.string.files_permission_subtitle)
            );
            prompt.relevance = 1000;
            searcher.addResult(prompt);
            return;
        }

        fr.neamar.kiss.command.CommandFilter.Parsed parsed = fr.neamar.kiss.command.CommandFilter.parse(query);

        // Dot-chained file filter discovery (".f.")
        if (parsed.isDiscover) {
            clearPageSession();
            emitFileFilterHelp(context, searcher);
            return;
        }

        String searchPart = parsed.searchPart;
        File root = Environment.getExternalStorageDirectory();

        // Path-browsing mode when query contains '/'
        if (!parsed.hasFilters() && parsed.sortMode.isEmpty() && searchPart.contains("/")) {
            vaultCursor.clear();
            handleBrowseQuery(root, searchPart, searcher);
            return;
        }
        clearBrowseSession();

        // Merge interactive File Manager Capsule sort & type filter cleanly with CLI syntax
        String effectiveSort = !parsed.sortMode.isEmpty() ? parsed.sortMode : interactiveSortMode;
        String effectiveTypeFilter = parsed.hasFilters() ? "" : interactiveTypeFilter;

        // Ensure index is populated (synchronously on first run since Searcher runs on a background thread)
        if (cachedFiles.isEmpty() || (System.currentTimeMillis() - lastIndexedAt) > CACHE_TTL_MS) {
            if (cachedFiles.isEmpty()) {
                List<FilePojo> collected = indexDirectory(root);
                collected.sort((a, b) -> Long.compare(b.lastModified, a.lastModified));
                cachedFiles = Collections.unmodifiableList(collected);
                lastIndexedAt = System.currentTimeMillis();
            } else {
                triggerBackgroundIndexIfPermitted();
            }
        }

        long now = System.currentTimeMillis();

        // Special duplicate hunter vault: .f.dup
        if (parsed.hasInclude("dup", "dups", "duplicates")) {
            emitDuplicates(cachedFiles, searchPart, searcher);
            return;
        }

        boolean isPlainEmpty = !parsed.hasFilters() && effectiveTypeFilter.isEmpty()
                && parsed.sortMode.isEmpty() && searchPart.isEmpty();
        int relevance = 1000;
        if (isPlainEmpty) {
            // 1-tap traversable top 8 most useful root folders right on `.f `
            File[] topDirs = root.listFiles();
            if (topDirs != null) {
                List<File> folders = new ArrayList<>();
                for (File f : topDirs) {
                    if (f.isDirectory() && !shouldExcludeDirectory(f.getName())) {
                        folders.add(f);
                    }
                }
                folders.sort((a, b) -> {
                    int pa = folderPriority(a.getName());
                    int pb = folderPriority(b.getName());
                    if (pa != pb) return Integer.compare(pa, pb);
                    return a.getName().compareToIgnoreCase(b.getName());
                });
                String rootPath = root.getAbsolutePath();
                int folderCap = Math.min(8, folders.size());
                for (int i = 0; i < folderCap; i++) {
                    if (searcher.isCancelled()) {
                        return;
                    }
                    FilePojo dirPojo = toFilePojo(folders.get(i), rootPath);
                    dirPojo.relevance = relevance--;
                    if (!searcher.addResult(dirPojo)) {
                        return;
                    }
                }
            }
        }

        // Unified multi-filter chaining (.f.t.i, .f.dl.big, .f.big.no.v) + universal sort (.old, .az, .big) + regex/glob
        List<FilePojo> matched = new ArrayList<>();
        for (FilePojo pojo : cachedFiles) {
            if (searcher.isCancelled()) {
                return;
            }
            if (pojo.isDirectory) {
                continue;
            }
            if (!pendingDeletePaths.isEmpty() && pendingDeletePaths.contains(pojo.path)) {
                continue;
            }
            if (parsed.hasFilters() && !parsed.matchesAllFacets(f -> matchesFacet(pojo, f, now))) {
                continue;
            }
            if (!effectiveTypeFilter.isEmpty() && !matchesFacet(pojo, effectiveTypeFilter, now)) {
                continue;
            }
            if ("big".equals(effectiveSort) && pojo.sizeBytes < 1024L * 1024L && !parsed.hasFilters() && effectiveTypeFilter.isEmpty() && !parsed.sortMode.isEmpty()) {
                continue;
            }
            if (!searchPart.isEmpty()) {
                String combined = pojo.getName() + " " + pojo.relativePath;
                if (!parsed.matchesText(combined, pojo.normalizedName, pojo.normalizedParent)) {
                    continue;
                }
            }
            matched.add(pojo);
        }

        if ("big".equals(effectiveSort)) {
            matched.sort((a, b) -> Long.compare(b.sizeBytes, a.sizeBytes));
        } else if ("old".equals(effectiveSort)) {
            matched.sort((a, b) -> Long.compare(a.lastModified, b.lastModified));
        } else if ("az".equals(effectiveSort)) {
            matched.sort((a, b) -> a.getName().compareToIgnoreCase(b.getName()));
        }

        vaultCursor.emitFirstPage(matched, searcher, relevance);
        return;
    }

    private void emitDuplicates(@NonNull List<FilePojo> files, @NonNull String searchPart, @NonNull Searcher searcher) {
        java.util.Map<Long, List<FilePojo>> bySize = new java.util.HashMap<>();
        for (FilePojo p : files) {
            if (p.isDirectory || p.sizeBytes < 4096L) continue;
            String lower = p.relativePath.toLowerCase(Locale.ROOT);
            if (!lower.contains("download") && !lower.contains("document") && !lower.contains("dcim") && !lower.contains("picture")) {
                continue;
            }
            if (!searchPart.isEmpty() && !p.getName().toLowerCase(Locale.ROOT).contains(searchPart.toLowerCase(Locale.ROOT))) {
                continue;
            }
            List<FilePojo> group = bySize.get(p.sizeBytes);
            if (group == null) {
                group = new ArrayList<>();
                bySize.put(p.sizeBytes, group);
            }
            group.add(p);
        }
        java.util.Map<String, List<FilePojo>> byHash = new java.util.HashMap<>();
        for (List<FilePojo> group : bySize.values()) {
            if (group.size() < 2) continue;
            for (FilePojo p : group) {
                if (searcher.isCancelled()) return;
                String fp = quickFingerprint(new File(p.path), p.sizeBytes);
                if (fp == null) continue;
                List<FilePojo> same = byHash.get(fp);
                if (same == null) {
                    same = new ArrayList<>();
                    byHash.put(fp, same);
                }
                same.add(p);
            }
        }
        int relevance = 1000;
        int emitted = 0;
        for (List<FilePojo> dups : byHash.values()) {
            if (dups.size() < 2) continue;
            for (FilePojo p : dups) {
                if (searcher.isCancelled()) return;
                p.relevance = relevance--;
                if (!searcher.addResult(p)) return;
                if (++emitted >= 40) return;
            }
        }
    }

    @Nullable
    private static String quickFingerprint(@NonNull File file, long size) {
        try (java.io.RandomAccessFile raf = new java.io.RandomAccessFile(file, "r")) {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int r1 = raf.read(buf);
            if (r1 > 0) md.update(buf, 0, r1);
            if (size > 8192L) {
                raf.seek(Math.max(0L, size - 8192L));
                int r2 = raf.read(buf);
                if (r2 > 0) md.update(buf, 0, r2);
            }
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder(digest.length * 2 + 12);
            sb.append(size).append(':');
            for (byte b : digest) {
                sb.append(String.format(Locale.US, "%02x", b & 0xFF));
            }
            return sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private void emitFileFilterHelp(@NonNull Context context, @NonNull Searcher searcher) {
        int relevance = 1000;
        // 1. Storage radar summary
        try {
            android.os.StatFs stat = new android.os.StatFs(Environment.getDataDirectory().getPath());
            String free = formatFileSize(stat.getAvailableBytes());
            String total = formatFileSize(stat.getTotalBytes());
            CommandPojo storageHeader = new CommandPojo(
                    CommandPojo.SCHEME + "f/storage",
                    context.getString(R.string.nerve_storage_toast, free, total),
                    context.getString(R.string.files_browse_root_desc),
                    ".f /",
                    R.drawable.setting_storage);
            storageHeader.relevance = relevance--;
            if (!searcher.addResult(storageHeader)) {
                return;
            }
        } catch (RuntimeException ignored) {
        }

        // 2. Pinned folders right at your thumb
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
        Set<String> pinned = prefs.getStringSet(PREF_PINNED_FOLDERS, Collections.emptySet());
        if (pinned != null && !pinned.isEmpty()) {
            List<String> sortedPinned = new ArrayList<>(pinned);
            Collections.sort(sortedPinned);
            for (String relPath : sortedPinned) {
                String label = relPath.contains("/") ? relPath.substring(relPath.lastIndexOf('/') + 1) : relPath;
                CommandPojo pinPojo = new CommandPojo(
                        CommandPojo.SCHEME + "f/pin/" + relPath,
                        "📌 " + label,
                        "/" + relPath,
                        ".f " + relPath + "/",
                        R.drawable.ic_file_folder);
                pinPojo.relevance = relevance--;
                if (!searcher.addResult(pinPojo)) {
                    return;
                }
            }
        }

        // 3. Virtual Smart Vaults
        CommandPojo[] filters = new CommandPojo[]{
                new CommandPojo(CommandPojo.SCHEME + "f/r", ".f.r — " + context.getString(R.string.file_filter_recent),
                        context.getString(R.string.file_filter_recent_desc), ".f.r ", R.drawable.setting_storage),
                new CommandPojo(CommandPojo.SCHEME + "f/big", ".f.big — " + context.getString(R.string.file_filter_big),
                        context.getString(R.string.file_filter_big_desc), ".f.big ", R.drawable.setting_storage),
                new CommandPojo(CommandPojo.SCHEME + "f/dup", ".f.dup — " + context.getString(R.string.file_filter_dup),
                        context.getString(R.string.file_filter_dup_desc), ".f.dup ", R.drawable.setting_storage),
                new CommandPojo(CommandPojo.SCHEME + "f/s", ".f.s — " + context.getString(R.string.file_filter_screenshots),
                        context.getString(R.string.file_filter_screenshots_desc), ".f.s ", R.drawable.ic_file_image),
                new CommandPojo(CommandPojo.SCHEME + "f/dl", ".f.dl — " + context.getString(R.string.file_filter_downloads),
                        context.getString(R.string.file_filter_downloads_desc), ".f.dl ", R.drawable.ic_file_folder),
                new CommandPojo(CommandPojo.SCHEME + "f/v", ".f.v — " + context.getString(R.string.file_filter_videos),
                        context.getString(R.string.file_filter_videos_desc), ".f.v ", R.drawable.ic_file_video),
                new CommandPojo(CommandPojo.SCHEME + "f/a", ".f.a — " + context.getString(R.string.file_filter_apks),
                        context.getString(R.string.file_filter_apks_desc), ".f.a ", R.drawable.ic_file_apk),
                new CommandPojo(CommandPojo.SCHEME + "f/z", ".f.z — " + context.getString(R.string.file_filter_archives),
                        context.getString(R.string.file_filter_archives_desc), ".f.z ", R.drawable.ic_file_archive),
                new CommandPojo(CommandPojo.SCHEME + "f/t", ".f.t — " + context.getString(R.string.file_filter_today),
                        context.getString(R.string.file_filter_today_desc), ".f.t ", R.drawable.setting_storage),
                new CommandPojo(CommandPojo.SCHEME + "f/w", ".f.w — " + context.getString(R.string.file_filter_week),
                        context.getString(R.string.file_filter_week_desc), ".f.w ", R.drawable.setting_storage),
                new CommandPojo(CommandPojo.SCHEME + "f/l", ".f.l — " + context.getString(R.string.file_filter_large),
                        context.getString(R.string.file_filter_large_desc), ".f.l ", R.drawable.setting_storage),
                new CommandPojo(CommandPojo.SCHEME + "f/i", ".f.i — " + context.getString(R.string.file_filter_images),
                        context.getString(R.string.file_filter_images_desc), ".f.i ", R.drawable.setting_display),
                new CommandPojo(CommandPojo.SCHEME + "f/d", ".f.d — " + context.getString(R.string.file_filter_docs),
                        context.getString(R.string.file_filter_docs_desc), ".f.d ", R.drawable.setting_storage)
        };
        for (CommandPojo pojo : filters) {
            pojo.relevance = relevance--;
            if (!searcher.addResult(pojo)) {
                return;
            }
        }
    }

    public static boolean matchesFacet(@NonNull FilePojo pojo, @NonNull String facet, long nowMillis) {
        switch (facet) {
            case "s":
            case "ss":
            case "screenshots":
                return pojo.relativePath.toLowerCase(Locale.ROOT).contains("screenshot");
            case "dl":
            case "downloads":
                return pojo.relativePath.toLowerCase(Locale.ROOT).contains("download");
            case "v":
            case "vid":
            case "videos":
                return VIDEO_EXTENSIONS.contains(pojo.extension) || pojo.mimeType.startsWith("video/");
            case "a":
            case "apk":
            case "apks":
                return APK_EXTENSIONS.contains(pojo.extension);
            case "z":
            case "zip":
            case "archives":
                return ARCHIVE_EXTENSIONS.contains(pojo.extension);
            case "t":
            case "today":
                return (nowMillis - pojo.lastModified) <= DAY_MS;
            case "w":
            case "week":
                return (nowMillis - pojo.lastModified) <= (7L * DAY_MS);
            case "l":
            case "large":
                return pojo.sizeBytes >= LARGE_FILE_BYTES;
            case "i":
            case "img":
            case "images":
                return IMAGE_EXTENSIONS.contains(pojo.extension) || pojo.mimeType.startsWith("image/");
            case "au":
            case "audio":
            case "music":
                return AUDIO_EXTENSIONS.contains(pojo.extension) || pojo.mimeType.startsWith("audio/");
            case "d":
            case "doc":
            case "docs":
                return DOC_EXTENSIONS.contains(pojo.extension);
            default:
                return true;
        }
    }

    private static boolean matchesRawFileFacet(@NonNull File file, @NonNull String facet) {
        if (facet.isEmpty()) {
            return true;
        }
        if (file.isDirectory()) {
            return false;
        }
        String name = file.getName();
        int dot = name.lastIndexOf('.');
        String ext = (dot > 0 && dot < name.length() - 1) ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
        switch (facet) {
            case "i":
                return IMAGE_EXTENSIONS.contains(ext);
            case "v":
                return VIDEO_EXTENSIONS.contains(ext);
            case "au":
                return AUDIO_EXTENSIONS.contains(ext);
            case "d":
                return DOC_EXTENSIONS.contains(ext);
            case "z":
                return ARCHIVE_EXTENSIONS.contains(ext);
            case "apk":
            case "a":
                return APK_EXTENSIONS.contains(ext);
            case "l":
                return file.length() >= LARGE_FILE_BYTES;
            default:
                return true;
        }
    }

    private void handleBrowseQuery(@NonNull File root, @NonNull String query, @NonNull Searcher searcher) {
        String clean = query.startsWith("/") ? query.substring(1) : query;
        int lastSlash = clean.lastIndexOf('/');
        String dirPart = lastSlash >= 0 ? clean.substring(0, lastSlash).trim() : "";
        String rawAfterSlash = lastSlash >= 0 ? clean.substring(lastSlash + 1) : "";
        boolean recursiveSearch = rawAfterSlash.startsWith(" ");
        String nameFilter = rawAfterSlash.trim();

        File targetDir = dirPart.isEmpty() ? root : new File(root, dirPart);
        if (!targetDir.exists() || !targetDir.isDirectory()) {
            return;
        }

        boolean showHidden = interactiveShowHidden || nameFilter.startsWith(".");
        String activeFilter = interactiveTypeFilter;
        String activeSort = interactiveSortMode;
        Pattern regexPattern = compileSmartRegex(nameFilter);
        MultiTokenMatcher tokenMatcher = (regexPattern == null && !nameFilter.isEmpty())
                ? new MultiTokenMatcher(nameFilter) : null;

        List<File> filtered = new ArrayList<>();
        if (recursiveSearch && !nameFilter.isEmpty()) {
            // ".f Download/ mnm" or ".f Download/ ^2025.*pdf" searches inside this folder & its subfolders!
            collectMatchingInFolder(targetDir, 0, showHidden, nameFilter, regexPattern, tokenMatcher, filtered);
        } else {
            File[] children = targetDir.listFiles();
            if (children == null) {
                return;
            }
            for (File child : children) {
                String childName = child.getName();
                if (!showHidden && childName.startsWith(".")) {
                    continue;
                }
                if (!pendingDeletePaths.isEmpty() && pendingDeletePaths.contains(child.getAbsolutePath())) {
                    continue;
                }
                if (!activeFilter.isEmpty() && !matchesRawFileFacet(child, activeFilter)) {
                    continue;
                }
                if (matchesFileFilter(childName, nameFilter, regexPattern, tokenMatcher)) {
                    filtered.add(child);
                }
            }
        }

        // Apply active interactive sort (files first closest to thumb, folders cleanly grouped)
        filtered.sort((a, b) -> {
            if (a.isDirectory() != b.isDirectory()) {
                return a.isDirectory() ? 1 : -1;
            }
            if (!a.isDirectory()) {
                switch (activeSort) {
                    case "big":
                        return Long.compare(b.length(), a.length());
                    case "az":
                        return a.getName().compareToIgnoreCase(b.getName());
                    case "old":
                        return Long.compare(a.lastModified(), b.lastModified());
                    default:
                        return Long.compare(b.lastModified(), a.lastModified());
                }
            }
            return a.getName().compareToIgnoreCase(b.getName());
        });

        int relevance = 1000;
        // 1-tap Back / Up parent folder navigation right under your thumb
        if (!dirPart.isEmpty()) {
            int prevSlash = dirPart.lastIndexOf('/');
            String parentRel = prevSlash > 0 ? dirPart.substring(0, prevSlash) : "";
            String backCmd = parentRel.isEmpty() ? ".f /" : (".f " + parentRel + "/");
            String backLabel = parentRel.isEmpty() ? "← Storage" : ("← " + parentRel);
            CommandPojo upPojo = new CommandPojo(
                    CommandPojo.SCHEME + "f/up/" + dirPart,
                    backLabel,
                    "/" + dirPart,
                    backCmd,
                    R.drawable.ic_file_folder);
            upPojo.relevance = relevance--;
            if (!searcher.addResult(upPojo)) {
                return;
            }
        }
        String rootPath = root.getAbsolutePath();
        // Store sorted list atomically for uncapped lazy pagination; emit ONLY Page 1 (40 items) upfront!
        int pageEnd = Math.min(BROWSE_PAGE_SIZE, filtered.size());
        synchronized (browseLock) {
            activeBrowseFiles = filtered;
            activeBrowseRootPath = rootPath;
            activeBrowseOffset = pageEnd;
        }
        for (int i = 0; i < pageEnd; i++) {
            if (searcher.isCancelled()) {
                return;
            }
            FilePojo pojo = toFilePojo(filtered.get(i), rootPath);
            pojo.relevance = relevance--;
            if (!searcher.addResult(pojo)) {
                return;
            }
        }
    }

    private static void collectMatchingInFolder(
            @NonNull File dir,
            int depth,
            boolean showHidden,
            @NonNull String filter,
            @Nullable Pattern regex,
            @Nullable MultiTokenMatcher matcher,
            @NonNull List<File> out) {
        if (depth > 5 || out.size() >= 300) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (out.size() >= 300) {
                return;
            }
            String name = child.getName();
            if (!showHidden && name.startsWith(".")) {
                continue;
            }
            if (matchesFileFilter(name, filter, regex, matcher)) {
                out.add(child);
            }
            if (child.isDirectory() && !shouldExcludeDirectory(name)) {
                collectMatchingInFolder(child, depth + 1, showHidden, filter, regex, matcher, out);
            }
        }
    }

    private static boolean matchesFileFilter(
            @NonNull String fileName,
            @NonNull String rawFilter,
            @Nullable Pattern regex,
            @Nullable MultiTokenMatcher matcher) {
        if (rawFilter.isEmpty()) {
            return true;
        }
        if (regex != null) {
            return regex.matcher(fileName).find();
        }
        if (matcher != null && !matcher.isEmpty()) {
            fr.neamar.kiss.normalizer.StringNormalizer.Result norm =
                    fr.neamar.kiss.normalizer.StringNormalizer.normalizeWithResult(fileName, false);
            return matcher.matchAll(norm, norm) > 0;
        }
        return fileName.toLowerCase(Locale.ROOT).contains(rawFilter.toLowerCase(Locale.ROOT));
    }

    /**
     * Compiles a regex or glob pattern when the user types regex syntax (^, $, |, [, (, ?, +, .*)
     * or glob wildcard (*). Returns null for plain queries or incomplete regexes.
     */
    @Nullable
    public static Pattern compileSmartRegex(@NonNull String query) {
        if (query.isEmpty()) {
            return null;
        }
        boolean hasRegexMeta = false;
        boolean hasBareGlob = false;
        for (int i = 0; i < query.length(); i++) {
            char c = query.charAt(i);
            if (c == '^' || c == '$' || c == '|' || c == '[' || c == '(' || c == '?' || c == '+') {
                hasRegexMeta = true;
            } else if (c == '*') {
                if (i > 0 && query.charAt(i - 1) == '.') {
                    hasRegexMeta = true;
                } else {
                    hasBareGlob = true;
                }
            }
        }
        if (!hasRegexMeta && !hasBareGlob) {
            return null;
        }
        String expr = hasRegexMeta ? query : globToRegex(query);
        try {
            return Pattern.compile(expr, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        } catch (PatternSyntaxException e) {
            return null;
        }
    }

    @NonNull
    private static String globToRegex(@NonNull String glob) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') {
                sb.append(".*");
            } else if ("\\.[]{}()+-^$|?".indexOf(c) >= 0) {
                sb.append('\\').append(c);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static int folderPriority(@NonNull String name) {
        switch (name.toLowerCase(Locale.ROOT)) {
            case "download": return 0;
            case "documents": return 1;
            case "pictures": return 2;
            case "dcim": return 3;
            case "music": return 4;
            case "movies": return 5;
            default: return 10;
        }
    }

    @NonNull
    public static List<FilePojo> indexDirectory(@Nullable File root) {
        List<FilePojo> result = new ArrayList<>();
        if (root == null || !root.exists() || !root.isDirectory()) {
            return result;
        }
        String rootPath = root.getAbsolutePath();
        walk(root, rootPath, 0, result);
        return result;
    }

    private static void walk(@NonNull File dir, @NonNull String rootPath, int depth, @NonNull List<FilePojo> out) {
        if (depth > MAX_DEPTH || out.size() >= MAX_INDEXED_FILES) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            if (out.size() >= MAX_INDEXED_FILES) {
                return;
            }
            String name = child.getName();
            if (child.isDirectory()) {
                if (shouldExcludeDirectory(name)) {
                    continue;
                }
                walk(child, rootPath, depth + 1, out);
            } else if (child.isFile()) {
                if (name.startsWith(".")) {
                    continue;
                }
                out.add(toFilePojo(child, rootPath));
            }
        }
    }

    public static boolean shouldExcludeDirectory(@NonNull String dirName) {
        if (dirName.isEmpty() || dirName.startsWith(".")) {
            return true;
        }
        return EXCLUDED_DIRS.contains(dirName.toLowerCase(Locale.ROOT));
    }

    @NonNull
    private static FilePojo toFilePojo(@NonNull File file, @NonNull String rootPath) {
        String absPath = file.getAbsolutePath();
        String relPath = absPath.startsWith(rootPath) ? absPath.substring(rootPath.length()) : absPath;
        if (relPath.startsWith("/")) {
            relPath = relPath.substring(1);
        }
        File parent = file.getParentFile();
        String parentName = (parent != null && !parent.getAbsolutePath().equals(rootPath))
                ? parent.getName()
                : "/";
        String name = file.getName();
        String ext = getExtension(name);
        String mime = file.isDirectory() ? "resource/folder" : resolveMimeType(ext);
        return new FilePojo(
                FilePojo.SCHEME + absPath,
                name,
                absPath,
                relPath,
                parentName,
                ext,
                mime,
                file.isDirectory() ? 0L : file.length(),
                file.lastModified(),
                file.isDirectory(),
                false
        );
    }

    @NonNull
    public static String getExtension(@NonNull String fileName) {
        int dot = fileName.lastIndexOf('.');
        if (dot > 0 && dot < fileName.length() - 1) {
            return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
        }
        return "";
    }

    @NonNull
    private static String resolveMimeType(@NonNull String extension) {
        if (extension.isEmpty()) {
            return "*/*";
        }
        String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        return mime != null ? mime : "*/*";
    }

    @NonNull
    public static String formatFileSize(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024.0) {
            return String.format(Locale.ROOT, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024.0) {
            return String.format(Locale.ROOT, "%.1f MB", mb);
        }
        double gb = mb / 1024.0;
        return String.format(Locale.ROOT, "%.2f GB", gb);
    }

    @Override
    public boolean mayFindById(String id) {
        return id != null && id.startsWith(FilePojo.SCHEME);
    }

    @Override
    @Nullable
    public FilePojo findById(String id) {
        if (!mayFindById(id)) {
            return null;
        }
        String path = id.substring(FilePojo.SCHEME.length());
        File file = new File(path);
        if (!file.exists()) {
            return null;
        }
        File root = Environment.getExternalStorageDirectory();
        return toFilePojo(file, root.getAbsolutePath());
    }
}
