package fr.neamar.kiss.command;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.normalizer.StringNormalizer;

/**
 * Shared filter parser & regex/token matcher across ALL dot commands (.f, .s, .n, .c, .i, .p, .k, .d).
 * Supports:
 * - Filter discovery:        .<cmd>.
 * - Multi-filter chaining:   .<cmd>.t.i   .<cmd>.u.o   .<cmd>.dl.big
 * - Exclusion:               .<cmd>.no.o  .<cmd>.big.no.v
 * - Universal sort modifiers: .old, .new, .az, .big
 * - Multi-token + Regex/Glob search
 */
public final class CommandFilter {
    public static final long DAY_MS = TimeUnit.DAYS.toMillis(1);
    public static final long WEEK_MS = TimeUnit.DAYS.toMillis(7);

    public static final class Parsed {
        public final boolean isDiscover;
        @NonNull
        public final String facet; // Primary facet (first include facet, or "")
        @NonNull
        public final List<String> includeFacets;
        @NonNull
        public final List<String> excludeFacets;
        @NonNull
        public final String sortMode; // "", "old", "new", "az", "big"
        @NonNull
        public final String searchPart;
        @NonNull
        public final List<String> searchTokens;
        @Nullable
        public final Pattern regex;
        @Nullable
        public final MultiTokenMatcher matcher;

        private Parsed(
                boolean isDiscover,
                @NonNull List<String> includeFacets,
                @NonNull List<String> excludeFacets,
                @NonNull String sortMode,
                @NonNull String searchPart) {
            this.isDiscover = isDiscover;
            this.includeFacets = Collections.unmodifiableList(includeFacets);
            this.excludeFacets = Collections.unmodifiableList(excludeFacets);
            this.facet = includeFacets.isEmpty() ? "" : includeFacets.get(0);
            this.sortMode = sortMode;
            this.searchPart = searchPart;
            if (!searchPart.isEmpty()) {
                this.regex = FilesProvider.compileSmartRegex(searchPart);
                this.matcher = this.regex == null ? new MultiTokenMatcher(searchPart) : null;
                List<String> toks = new ArrayList<>();
                for (String part : searchPart.trim().split("\\s+")) {
                    String folded = foldForSearch(part);
                    if (!folded.isEmpty()) {
                        toks.add(folded);
                    }
                }
                this.searchTokens = Collections.unmodifiableList(toks);
            } else {
                this.regex = null;
                this.matcher = null;
                this.searchTokens = Collections.emptyList();
            }
        }

        public boolean hasFilters() {
            return !includeFacets.isEmpty() || !excludeFacets.isEmpty();
        }

        public boolean hasInclude(@NonNull String... aliases) {
            for (String f : includeFacets) {
                for (String a : aliases) {
                    if (a.equals(f)) return true;
                }
            }
            return false;
        }

        public boolean matchesAllFacets(@NonNull Predicate<String> facetMatcher) {
            for (String f : includeFacets) {
                if (!facetMatcher.test(f)) {
                    return false;
                }
            }
            for (String ex : excludeFacets) {
                if (facetMatcher.test(ex)) {
                    return false;
                }
            }
            return true;
        }

        public boolean matchesText(@NonNull String rawCombined, @NonNull StringNormalizer.Result... normalizedFields) {
            if (searchPart.isEmpty()) {
                return true;
            }
            if (regex != null) {
                return regex.matcher(rawCombined).find() || regex.matcher(foldForSearch(rawCombined)).find();
            }
            if (!searchTokens.isEmpty()) {
                String haystack = foldForSearch(rawCombined);
                for (String token : searchTokens) {
                    if (!haystack.contains(token)) {
                        return false;
                    }
                }
                return true;
            }
            return foldForSearch(rawCombined).contains(foldForSearch(searchPart));
        }
    }

    /**
     * Fast case- & diacritic-insensitive folding (handles Turkish İ/ı/ş/ğ/ü/ö/ç and all Latin accents)
     * so ".s ptt", ".n enpara", ".s istanbul", ".f odeme" match accurately with zero fuzzy-subsequence noise.
     */
    @NonNull
    public static String foldForSearch(@Nullable String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case 'İ':
                case 'I':
                case 'ı':
                    sb.append('i');
                    break;
                case 'Ş':
                case 'ş':
                    sb.append('s');
                    break;
                case 'Ğ':
                case 'ğ':
                    sb.append('g');
                    break;
                case 'Ü':
                case 'ü':
                    sb.append('u');
                    break;
                case 'Ö':
                case 'ö':
                    sb.append('o');
                    break;
                case 'Ç':
                case 'ç':
                    sb.append('c');
                    break;
                default:
                    sb.append(Character.toLowerCase(c));
                    break;
            }
        }
        String nfd = java.text.Normalizer.normalize(sb.toString(), java.text.Normalizer.Form.NFD);
        StringBuilder out = new StringBuilder(nfd.length());
        for (int i = 0; i < nfd.length(); i++) {
            char c = nfd.charAt(i);
            if (Character.getType(c) != Character.NON_SPACING_MARK) {
                out.append(c);
            }
        }
        return out.toString();
    }

    private CommandFilter() {
    }

    @NonNull
    public static Parsed parse(@Nullable String query) {
        String trimmed = query == null ? "" : query.trim();
        if (".".equals(trimmed)) {
            return new Parsed(true, Collections.emptyList(), Collections.emptyList(), "", "");
        }
        List<String> includes = new ArrayList<>();
        List<String> excludes = new ArrayList<>();
        String sortMode = "";
        String searchPart = trimmed;

        if (trimmed.startsWith(".") && trimmed.length() >= 2 && Character.isLetter(trimmed.charAt(1))) {
            int sp = trimmed.indexOf(' ');
            String chain;
            if (sp < 0) {
                chain = trimmed.substring(1).toLowerCase(Locale.ROOT);
                searchPart = "";
            } else {
                chain = trimmed.substring(1, sp).toLowerCase(Locale.ROOT);
                searchPart = trimmed.substring(sp + 1).trim();
            }
            String[] parts = chain.split("\\.");
            boolean nextNegated = false;
            for (String rawPart : parts) {
                String p = rawPart.trim();
                if (p.isEmpty()) continue;
                if ("no".equals(p) || "not".equals(p)) {
                    nextNegated = true;
                    continue;
                }
                if (!nextNegated && ("old".equals(p) || "oldest".equals(p))) {
                    sortMode = "old";
                } else if (!nextNegated && ("new".equals(p) || "newest".equals(p))) {
                    sortMode = "new";
                } else if (!nextNegated && ("az".equals(p))) {
                    sortMode = "az";
                } else if (!nextNegated && ("big".equals(p) || "largest".equals(p))) {
                    sortMode = "big";
                } else if (nextNegated) {
                    excludes.add(p);
                    nextNegated = false;
                } else {
                    includes.add(p);
                }
            }
        }
        return new Parsed(false, includes, excludes, sortMode, searchPart);
    }

    public static boolean hasLink(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.contains("http://") || lower.contains("https://") || lower.contains("www.");
    }

    public static boolean isToday(long timestampMs, long nowMs) {
        return timestampMs > 0L && Math.abs(nowMs - timestampMs) <= DAY_MS;
    }

    public static boolean isThisWeek(long timestampMs, long nowMs) {
        return timestampMs > 0L && Math.abs(nowMs - timestampMs) <= WEEK_MS;
    }
}
