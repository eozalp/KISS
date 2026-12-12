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
        SCOPED_CUSTOM_VERB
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
        return isAsciiLetter(trimmed.charAt(1));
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

        String withoutDot = trimmed.substring(1);
        int spaceIdx = indexOfWhitespace(withoutDot);
        String token;
        String rest;
        if (spaceIdx < 0) {
            token = withoutDot.toLowerCase(Locale.ROOT);
            rest = "";
        } else {
            token = withoutDot.substring(0, spaceIdx).toLowerCase(Locale.ROOT);
            rest = withoutDot.substring(spaceIdx + 1).trim();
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
