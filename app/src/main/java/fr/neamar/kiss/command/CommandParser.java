package fr.neamar.kiss.command;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;
import java.util.Locale;

public final class CommandParser {
    public enum Mode {
        NORMAL,
        HELP_LIST,
        SCOPED_BUILTIN,
        SCOPED_CUSTOM_VERB,
        SEARCH_EVERYTHING
    }

    public static final class ParsedQuery {
        @NonNull
        public final Mode mode;
        @Nullable
        public final CommandDefinition command;
        @Nullable
        public final CustomVerb customVerb;
        @NonNull
        public final String prefixFilter;
        @NonNull
        public final String subQuery;

        private ParsedQuery(
                @NonNull Mode mode,
                @Nullable CommandDefinition command,
                @Nullable CustomVerb customVerb,
                @NonNull String prefixFilter,
                @NonNull String subQuery) {
            this.mode = mode;
            this.command = command;
            this.customVerb = customVerb;
            this.prefixFilter = prefixFilter;
            this.subQuery = subQuery;
        }

        public static ParsedQuery normal() {
            return new ParsedQuery(Mode.NORMAL, null, null, "", "");
        }

        public static ParsedQuery helpList(@NonNull String prefixFilter) {
            return new ParsedQuery(Mode.HELP_LIST, null, null, prefixFilter, "");
        }

        public static ParsedQuery scopedBuiltin(@NonNull CommandDefinition command, @NonNull String subQuery) {
            return new ParsedQuery(Mode.SCOPED_BUILTIN, command, null, "", subQuery);
        }

        public static ParsedQuery scopedCustomVerb(@NonNull CustomVerb customVerb, @NonNull String subQuery) {
            return new ParsedQuery(Mode.SCOPED_CUSTOM_VERB, null, customVerb, "", subQuery);
        }

        public static ParsedQuery searchEverything(@NonNull String subQuery) {
            return new ParsedQuery(Mode.SEARCH_EVERYTHING, null, null, "", subQuery);
        }
    }

    private CommandParser() {
    }

    public static boolean isDotCommand(@Nullable String rawQuery) {
        if (rawQuery == null) {
            return false;
        }
        String trimmed = rawQuery.trim();
        if (trimmed.isEmpty() || trimmed.charAt(0) != '.') {
            return false;
        }
        if (trimmed.length() == 1) {
            return true;
        }
        // Double-dot ".." triggers Universal Search Everything
        if (trimmed.charAt(1) == '.') {
            return trimmed.length() == 2 || Character.isWhitespace(trimmed.charAt(2));
        }
        char second = normalizeCommandChar(trimmed.charAt(1));
        return isAsciiLetter(second);
    }

    @NonNull
    public static ParsedQuery parse(
            @Nullable String rawQuery,
            @NonNull List<CommandDefinition> enabledCommands,
            @NonNull List<CustomVerb> customVerbs) {
        if (!isDotCommand(rawQuery)) {
            return ParsedQuery.normal();
        }

        String trimmed = rawQuery.trim();
        if (trimmed.equals(".")) {
            return ParsedQuery.helpList("");
        }

        // Universal Search Everything: ".." or ".. <query>"
        if (trimmed.startsWith("..")) {
            String rest = trimmed.length() > 2 ? trimmed.substring(2).trim() : "";
            return ParsedQuery.searchEverything(rest);
        }

        String withoutDot = trimmed.substring(1);
        int spaceIdx = indexOfWhitespace(withoutDot);
        String token;
        String rest;
        if (spaceIdx < 0) {
            token = normalizeCommandToken(withoutDot);
            rest = "";
        } else {
            token = normalizeCommandToken(withoutDot.substring(0, spaceIdx));
            rest = withoutDot.substring(spaceIdx + 1).trim();
        }

        // Universal dot-chained filters for ANY built-in command:
        // e.g. ".f.", ".f.big", ".s.", ".s.u", ".s.o bank", ".n.l", ".c.t", ".i.w", ".p.u"
        int dotIdx = token.indexOf('.');
        if (dotIdx > 0) {
            String cmdPart = token.substring(0, dotIdx);
            String facetPart = token.substring(dotIdx);
            for (CommandDefinition cmd : enabledCommands) {
                if (cmd.matchesExact(cmdPart)) {
                    String combined = rest.isEmpty() ? facetPart : (facetPart + " " + rest);
                    return ParsedQuery.scopedBuiltin(cmd, combined);
                }
            }
        }

        for (CommandDefinition cmd : enabledCommands) {
            if (cmd.matchesExact(token)) {
                return ParsedQuery.scopedBuiltin(cmd, rest);
            }
        }

        for (CustomVerb verb : customVerbs) {
            if (verb.trigger.equals(token)) {
                return ParsedQuery.scopedCustomVerb(verb, rest);
            }
        }

        return ParsedQuery.helpList(token);
    }

    @NonNull
    public static ParsedQuery parse(
            @Nullable String rawQuery,
            @NonNull List<CommandDefinition> enabledCommands) {
        return parse(rawQuery, enabledCommands, Collections.emptyList());
    }

    private static char normalizeCommandChar(char c) {
        if (c == '\u0130' || c == '\u0131') {
            return 'i';
        }
        return c;
    }

    @NonNull
    public static String normalizeCommandToken(@NonNull String rawToken) {
        StringBuilder sb = new StringBuilder(rawToken.length());
        for (int i = 0; i < rawToken.length(); i++) {
            char c = rawToken.charAt(i);
            if (c == '\u0130' || c == '\u0131') {
                sb.append('i');
            } else {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    private static int indexOfWhitespace(@NonNull String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) {
                return i;
            }
        }
        return -1;
    }
}
