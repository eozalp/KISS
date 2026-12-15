package fr.neamar.kiss.command;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.normalizer.StringNormalizer;

/**
 * Shared filter parser & regex/token matcher across ALL dot commands (.f, .s, .n, .c, .i, .p).
 * Guarantees one consistent grammar:
 *   .<cmd>.          -> discover filters for <cmd>
 *   .<cmd>.<facet>   -> apply filter (shared letters: .t today, .w week, .u unread/user, .o codes, .l links)
 *   .<cmd>.<facet> q -> filter + multi-token or regex/glob search
 */
public final class CommandFilter {
    public static final long DAY_MS = TimeUnit.DAYS.toMillis(1);
    public static final long WEEK_MS = TimeUnit.DAYS.toMillis(7);

    public static final class Parsed {
        public final boolean isDiscover;
        @NonNull
        public final String facet;
        @NonNull
        public final String searchPart;
        @Nullable
        public final Pattern regex;
        @Nullable
        public final MultiTokenMatcher matcher;

        private Parsed(boolean isDiscover, @NonNull String facet, @NonNull String searchPart) {
            this.isDiscover = isDiscover;
            this.facet = facet;
            this.searchPart = searchPart;
            if (!searchPart.isEmpty()) {
                this.regex = FilesProvider.compileSmartRegex(searchPart);
                this.matcher = this.regex == null ? new MultiTokenMatcher(searchPart) : null;
            } else {
                this.regex = null;
                this.matcher = null;
            }
        }

        public boolean matchesText(@NonNull String rawCombined, @NonNull StringNormalizer.Result... normalizedFields) {
            if (searchPart.isEmpty()) {
                return true;
            }
            if (regex != null) {
                return regex.matcher(rawCombined).find();
            }
            if (matcher != null && !matcher.isEmpty()) {
                return matcher.matchAll(normalizedFields) > 0;
            }
            return rawCombined.toLowerCase(Locale.ROOT).contains(searchPart.toLowerCase(Locale.ROOT));
        }

        public int matchScore(@NonNull String rawCombined, @NonNull StringNormalizer.Result... normalizedFields) {
            if (searchPart.isEmpty()) {
                return 1000;
            }
            if (regex != null) {
                return regex.matcher(rawCombined).find() ? 850 : 0;
            }
            if (matcher != null && !matcher.isEmpty()) {
                return matcher.matchAll(normalizedFields);
            }
            return rawCombined.toLowerCase(Locale.ROOT).contains(searchPart.toLowerCase(Locale.ROOT)) ? 700 : 0;
        }
    }

    private CommandFilter() {
    }

    @NonNull
    public static Parsed parse(@Nullable String query) {
        String trimmed = query == null ? "" : query.trim();
        if (".".equals(trimmed)) {
            return new Parsed(true, "", "");
        }
        String facet = "";
        String searchPart = trimmed;
        if (trimmed.startsWith(".") && trimmed.length() >= 2 && Character.isLetter(trimmed.charAt(1))) {
            int sp = trimmed.indexOf(' ');
            if (sp < 0) {
                facet = trimmed.substring(1).toLowerCase(Locale.ROOT);
                searchPart = "";
            } else {
                facet = trimmed.substring(1, sp).toLowerCase(Locale.ROOT);
                searchPart = trimmed.substring(sp + 1).trim();
            }
        }
        return new Parsed(false, facet, searchPart);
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
