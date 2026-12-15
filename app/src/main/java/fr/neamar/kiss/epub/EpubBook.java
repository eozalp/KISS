package fr.neamar.kiss.epub;

import android.os.Build;
import android.text.Html;
import android.text.Spanned;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserFactory;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Pure-native, zero-dependency EPUB 2 & EPUB 3 parser backed by java.util.zip.ZipFile.
 * Parses container.xml -> content.opf (metadata, manifest, spine) + toc.ncx chapter titles,
 * and lazily loads one chapter at a time for instant startup and minimal RAM usage.
 */
public final class EpubBook implements Closeable {
    private static final Pattern HEAD_PATTERN = Pattern.compile("(?is)<head[^>]*>.*?</head>");
    private static final Pattern SCRIPT_STYLE_PATTERN = Pattern.compile("(?is)<(script|style|svg)[^>]*>.*?</\\1>");
    private static final Pattern TITLE_TAG_PATTERN = Pattern.compile("(?is)<(?:h1|h2|h3|title)[^>]*>(.*?)</(?:h1|h2|h3|title)>");
    private static final Pattern TAG_STRIP = Pattern.compile("<[^>]+>");

    public static final class Chapter {
        public final int index;
        @NonNull
        public final String href;
        @NonNull
        public final String title;

        Chapter(int index, @NonNull String href, @NonNull String title) {
            this.index = index;
            this.href = href;
            this.title = title;
        }
    }

    @NonNull
    public final File file;
    @NonNull
    public final String title;
    @NonNull
    public final String author;
    @NonNull
    public final List<Chapter> chapters;

    private final ZipFile zipFile;
    private final String opfBaseDir;

    private EpubBook(
            @NonNull File file,
            @NonNull ZipFile zipFile,
            @NonNull String opfBaseDir,
            @NonNull String title,
            @NonNull String author,
            @NonNull List<Chapter> chapters) {
        this.file = file;
        this.zipFile = zipFile;
        this.opfBaseDir = opfBaseDir;
        this.title = title;
        this.author = author;
        this.chapters = Collections.unmodifiableList(chapters);
    }

    @NonNull
    public static EpubBook open(@NonNull File file) throws IOException {
        ZipFile zip = new ZipFile(file);
        try {
            String opfPath = findOpfPath(zip);
            if (opfPath == null || opfPath.isEmpty()) {
                throw new IOException("No OPF package found in EPUB");
            }
            int slash = opfPath.lastIndexOf('/');
            String baseDir = slash >= 0 ? opfPath.substring(0, slash + 1) : "";

            String fallbackTitle = stripExtension(file.getName());
            String bookTitle = fallbackTitle;
            String bookAuthor = "";
            Map<String, String> manifest = new HashMap<>();
            List<String> spineIds = new ArrayList<>();
            String ncxHref = null;

            ZipEntry opfEntry = zip.getEntry(opfPath);
            if (opfEntry == null) {
                throw new IOException("OPF entry missing: " + opfPath);
            }

            try (InputStream in = zip.getInputStream(opfEntry)) {
                XmlPullParser parser = newParser(in);
                int event = parser.getEventType();
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG) {
                        String tag = localName(parser.getName());
                        if ("title".equals(tag)) {
                            String t = safeNextText(parser);
                            if (!t.isEmpty() && bookTitle.equals(fallbackTitle)) {
                                bookTitle = t;
                            }
                        } else if ("creator".equals(tag)) {
                            String a = safeNextText(parser);
                            if (!a.isEmpty() && bookAuthor.isEmpty()) {
                                bookAuthor = a;
                            }
                        } else if ("item".equals(tag)) {
                            String id = parser.getAttributeValue(null, "id");
                            String href = parser.getAttributeValue(null, "href");
                            String mediaType = parser.getAttributeValue(null, "media-type");
                            if (id != null && href != null) {
                                manifest.put(id, decodeHref(href));
                                if ("application/x-dtbncx+xml".equalsIgnoreCase(mediaType)
                                        || href.toLowerCase(Locale.ROOT).endsWith(".ncx")) {
                                    ncxHref = decodeHref(href);
                                }
                            }
                        } else if ("itemref".equals(tag)) {
                            String idref = parser.getAttributeValue(null, "idref");
                            String linear = parser.getAttributeValue(null, "linear");
                            if (idref != null && !"no".equalsIgnoreCase(linear)) {
                                spineIds.add(idref);
                            }
                        }
                    }
                    event = parser.next();
                }
            } catch (Exception e) {
                throw new IOException("Failed to parse OPF", e);
            }

            Map<String, String> ncxTitles = ncxHref != null
                    ? parseNcxTitles(zip, resolveEntryPath(baseDir, ncxHref))
                    : Collections.emptyMap();

            List<Chapter> chapters = new ArrayList<>();
            for (String idref : spineIds) {
                String href = manifest.get(idref);
                if (href == null || href.isEmpty()) continue;
                String fullPath = resolveEntryPath(baseDir, href);
                if (zip.getEntry(fullPath) == null) continue;
                String chTitle = ncxTitles.get(normalizeHrefKey(href));
                if (chTitle == null || chTitle.isEmpty()) {
                    chTitle = ncxTitles.get(normalizeHrefKey(fullPath));
                }
                if (chTitle == null || chTitle.isEmpty()) {
                    chTitle = "Chapter " + (chapters.size() + 1);
                }
                chapters.add(new Chapter(chapters.size(), fullPath, chTitle));
            }

            if (chapters.isEmpty()) {
                throw new IOException("EPUB contains no readable chapters");
            }

            return new EpubBook(file, zip, baseDir, bookTitle, bookAuthor, chapters);
        } catch (IOException | RuntimeException e) {
            try {
                zip.close();
            } catch (IOException ignored) {
            }
            if (e instanceof IOException) throw (IOException) e;
            throw new IOException("Unable to open EPUB", e);
        }
    }

    @NonNull
    public Spanned loadChapterSpanned(int chapterIndex) {
        if (chapterIndex < 0 || chapterIndex >= chapters.size()) {
            return Html.fromHtml("", Html.FROM_HTML_MODE_COMPACT);
        }
        Chapter ch = chapters.get(chapterIndex);
        ZipEntry entry = zipFile.getEntry(ch.href);
        if (entry == null) {
            return Html.fromHtml("", Html.FROM_HTML_MODE_COMPACT);
        }
        try (InputStream in = zipFile.getInputStream(entry)) {
            String raw = readStreamUtf8(in, 512 * 1024);
            String cleaned = HEAD_PATTERN.matcher(raw).replaceAll("");
            cleaned = SCRIPT_STYLE_PATTERN.matcher(cleaned).replaceAll("");
            // Convert XML self-closing breaks/empty divs cleanly for Android's Html parser
            cleaned = cleaned.replace("<br/>", "<br>").replace("<br />", "<br>");
            Spanned spanned = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N
                    ? Html.fromHtml(cleaned, Html.FROM_HTML_MODE_LEGACY)
                    : Html.fromHtml(cleaned);
            return trimTrailingWhitespace(spanned);
        } catch (IOException | RuntimeException e) {
            return Html.fromHtml("", Html.FROM_HTML_MODE_COMPACT);
        }
    }

    @NonNull
    public String extractChapterHeading(int chapterIndex) {
        if (chapterIndex < 0 || chapterIndex >= chapters.size()) {
            return "";
        }
        Chapter ch = chapters.get(chapterIndex);
        if (!ch.title.startsWith("Chapter ")) {
            return ch.title;
        }
        ZipEntry entry = zipFile.getEntry(ch.href);
        if (entry == null) return ch.title;
        try (InputStream in = zipFile.getInputStream(entry)) {
            String raw = readStreamUtf8(in, 16 * 1024);
            Matcher m = TITLE_TAG_PATTERN.matcher(raw);
            if (m.find()) {
                String inner = TAG_STRIP.matcher(m.group(1)).replaceAll("").trim();
                if (!inner.isEmpty() && inner.length() <= 80) {
                    return inner;
                }
            }
        } catch (IOException ignored) {
        }
        return ch.title;
    }

    @Override
    public void close() {
        try {
            zipFile.close();
        } catch (IOException ignored) {
        }
    }

    @Nullable
    private static String findOpfPath(@NonNull ZipFile zip) {
        ZipEntry container = zip.getEntry("META-INF/container.xml");
        if (container != null) {
            try (InputStream in = zip.getInputStream(container)) {
                XmlPullParser parser = newParser(in);
                int event = parser.getEventType();
                while (event != XmlPullParser.END_DOCUMENT) {
                    if (event == XmlPullParser.START_TAG && "rootfile".equals(localName(parser.getName()))) {
                        String fullPath = parser.getAttributeValue(null, "full-path");
                        if (fullPath != null && !fullPath.trim().isEmpty()) {
                            return fullPath.trim();
                        }
                    }
                    event = parser.next();
                }
            } catch (Exception ignored) {
            }
        }
        // Fallback: scan entries for *.opf
        java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry e = entries.nextElement();
            if (e.getName().toLowerCase(Locale.ROOT).endsWith(".opf")) {
                return e.getName();
            }
        }
        return null;
    }

    @NonNull
    private static Map<String, String> parseNcxTitles(@NonNull ZipFile zip, @NonNull String ncxPath) {
        ZipEntry entry = zip.getEntry(ncxPath);
        if (entry == null) {
            return Collections.emptyMap();
        }
        Map<String, String> map = new HashMap<>();
        try (InputStream in = zip.getInputStream(entry)) {
            XmlPullParser parser = newParser(in);
            String currentLabel = null;
            int event = parser.getEventType();
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    String tag = localName(parser.getName());
                    if ("text".equals(tag)) {
                        String t = safeNextText(parser);
                        if (!t.isEmpty()) {
                            currentLabel = t;
                        }
                    } else if ("content".equals(tag)) {
                        String src = parser.getAttributeValue(null, "src");
                        if (src != null && currentLabel != null && !currentLabel.isEmpty()) {
                            String key = normalizeHrefKey(decodeHref(src));
                            if (!map.containsKey(key)) {
                                map.put(key, currentLabel);
                            }
                            currentLabel = null;
                        }
                    }
                }
                event = parser.next();
            }
        } catch (Exception ignored) {
        }
        return map;
    }

    @NonNull
    private static XmlPullParser newParser(@NonNull InputStream in) throws Exception {
        XmlPullParserFactory factory = XmlPullParserFactory.newInstance();
        factory.setNamespaceAware(false);
        XmlPullParser parser = factory.newPullParser();
        parser.setInput(in, "UTF-8");
        return parser;
    }

    @NonNull
    private static String localName(@Nullable String name) {
        if (name == null) return "";
        int colon = name.indexOf(':');
        return (colon >= 0 ? name.substring(colon + 1) : name).toLowerCase(Locale.ROOT);
    }

    @NonNull
    private static String safeNextText(@NonNull XmlPullParser parser) {
        try {
            String t = parser.nextText();
            return t == null ? "" : t.trim().replaceAll("\\s+", " ");
        } catch (Exception e) {
            return "";
        }
    }

    @NonNull
    private static String decodeHref(@NonNull String href) {
        try {
            return java.net.URLDecoder.decode(href, "UTF-8");
        } catch (Exception e) {
            return href;
        }
    }

    @NonNull
    private static String normalizeHrefKey(@NonNull String href) {
        int hash = href.indexOf('#');
        String base = hash >= 0 ? href.substring(0, hash) : href;
        int slash = base.lastIndexOf('/');
        return (slash >= 0 ? base.substring(slash + 1) : base).toLowerCase(Locale.ROOT);
    }

    @NonNull
    private static String resolveEntryPath(@NonNull String baseDir, @NonNull String rel) {
        if (rel.startsWith("/")) {
            return rel.substring(1);
        }
        String combined = baseDir + rel;
        // Resolve simple "../" segments
        String[] parts = combined.split("/");
        List<String> stack = new ArrayList<>();
        for (String p : parts) {
            if (p.isEmpty() || ".".equals(p)) continue;
            if ("..".equals(p)) {
                if (!stack.isEmpty()) stack.remove(stack.size() - 1);
            } else {
                stack.add(p);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < stack.size(); i++) {
            if (i > 0) sb.append('/');
            sb.append(stack.get(i));
        }
        return sb.toString();
    }

    @NonNull
    private static String readStreamUtf8(@NonNull InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        int total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            int take = Math.min(n, maxBytes - total);
            out.write(buf, 0, take);
            total += take;
            if (total >= maxBytes) break;
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    @NonNull
    private static Spanned trimTrailingWhitespace(@NonNull Spanned s) {
        int start = 0;
        int end = s.length();
        while (start < end && Character.isWhitespace(s.charAt(start))) start++;
        while (end > start && Character.isWhitespace(s.charAt(end - 1))) end--;
        if (start == 0 && end == s.length()) return s;
        return (Spanned) s.subSequence(start, end);
    }

    @NonNull
    private static String stripExtension(@NonNull String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
