package fr.neamar.kiss.command;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

public class CommandParserTest {
    private static final List<CommandDefinition> COMMANDS = CommandDefinition.BUILT_IN_COMMANDS;

    @Test
    public void testNormalQueriesAreNotDotCommands() {
        assertThat(CommandParser.isDotCommand(null), is(false));
        assertThat(CommandParser.isDotCommand(""), is(false));
        assertThat(CommandParser.isDotCommand("camera"), is(false));
        assertThat(CommandParser.isDotCommand("example.com"), is(false));
        assertThat(CommandParser.isDotCommand(".5"), is(false));
        assertThat(CommandParser.isDotCommand(".5 * 2"), is(false));
        assertThat(CommandParser.isDotCommand("..."), is(false));

        CommandParser.ParsedQuery parsed = CommandParser.parse(".5 * 2", COMMANDS);
        assertThat(parsed.mode, is(CommandParser.Mode.NORMAL));
    }

    @Test
    public void testDoubleDotSearchEverything() {
        assertThat(CommandParser.isDotCommand(".."), is(true));
        assertThat(CommandParser.isDotCommand(".. flight"), is(true));

        CommandParser.ParsedQuery empty = CommandParser.parse("..", COMMANDS);
        assertThat(empty.mode, is(CommandParser.Mode.SEARCH_EVERYTHING));
        assertThat(empty.subQuery, is(""));

        CommandParser.ParsedQuery query = CommandParser.parse(".. flight 2026", COMMANDS);
        assertThat(query.mode, is(CommandParser.Mode.SEARCH_EVERYTHING));
        assertThat(query.subQuery, is("flight 2026"));
    }

    @Test
    public void testDotChainedFileFilters() {
        CommandParser.ParsedQuery list = CommandParser.parse(".f.", COMMANDS);
        assertThat(list.mode, is(CommandParser.Mode.SCOPED_BUILTIN));
        assertThat(list.command, is(notNullValue()));
        assertThat(list.command.shortAlias, is("f"));
        assertThat(list.subQuery, is("."));

        CommandParser.ParsedQuery docs = CommandParser.parse(".f.d tax 2026", COMMANDS);
        assertThat(docs.mode, is(CommandParser.Mode.SCOPED_BUILTIN));
        assertThat(docs.command, is(notNullValue()));
        assertThat(docs.command.shortAlias, is("f"));
        assertThat(docs.subQuery, is(".d tax 2026"));
    }

    @Test
    public void testDotAloneShowsHelpList() {
        CommandParser.ParsedQuery parsed = CommandParser.parse(".", COMMANDS);
        assertThat(parsed.mode, is(CommandParser.Mode.HELP_LIST));
        assertThat(parsed.prefixFilter, is(""));
    }

    @Test
    public void testBuiltinShortAndFullAliases() {
        CommandParser.ParsedQuery shortCmd = CommandParser.parse(".f invoice pdf", COMMANDS);
        assertThat(shortCmd.mode, is(CommandParser.Mode.SCOPED_BUILTIN));
        assertThat(shortCmd.command, is(notNullValue()));
        assertThat(shortCmd.command.shortAlias, is("f"));
        assertThat(shortCmd.subQuery, is("invoice pdf"));

        CommandParser.ParsedQuery fullCmd = CommandParser.parse(".FILE Downloads/", COMMANDS);
        assertThat(fullCmd.mode, is(CommandParser.Mode.SCOPED_BUILTIN));
        assertThat(fullCmd.command, is(notNullValue()));
        assertThat(fullCmd.command.shortAlias, is("f"));
        assertThat(fullCmd.subQuery, is("Downloads/"));

        CommandParser.ParsedQuery emptySub = CommandParser.parse(".h", COMMANDS);
        assertThat(emptySub.mode, is(CommandParser.Mode.SCOPED_BUILTIN));
        assertThat(emptySub.command, is(notNullValue()));
        assertThat(emptySub.command.shortAlias, is("h"));
        assertThat(emptySub.subQuery, is(""));
    }

    @Test
    public void testTurkishAndCapitalizedICommand() {
        assertThat(CommandParser.isDotCommand(".I buy milk"), is(true));
        assertThat(CommandParser.isDotCommand(".\u0130 buy milk"), is(true));

        CommandParser.ParsedQuery dottedI = CommandParser.parse(".\u0130 buy milk", COMMANDS);
        assertThat(dottedI.mode, is(CommandParser.Mode.SCOPED_BUILTIN));
        assertThat(dottedI.command, is(notNullValue()));
        assertThat(dottedI.command.shortAlias, is("i"));
        assertThat(dottedI.subQuery, is("buy milk"));

        assertThat(ActionGardenCatalog.suggestTrigger("WhatsApp"), is("wa"));
        assertThat(ActionGardenCatalog.suggestTrigger("Telegram"), is("tg"));
        assertThat(ActionGardenCatalog.suggestTrigger("Obsidian"), is("obs"));
        assertThat(ActionGardenCatalog.prettifyActivityName("QrScannerActivity"), is("Qr Scanner"));
        assertThat(ActionGardenCatalog.prettifyActivityName("DownloadsScreen"), is("Downloads"));
    }

    @Test
    public void testPartialPrefixShowsFilteredHelpList() {
        CommandParser.ParsedQuery parsed = CommandParser.parse(".fi", COMMANDS);
        assertThat(parsed.mode, is(CommandParser.Mode.HELP_LIST));
        assertThat(parsed.prefixFilter, is("fi"));
        assertThat(parsed.command, is(nullValue()));
    }

    @Test
    public void testCustomVerbRouting() {
        CustomVerb mapVerb = new CustomVerb("map", "Maps", CustomVerb.Mode.URI_TEMPLATE, "geo:0,0?q={q}", null, null);
        CommandParser.ParsedQuery parsed = CommandParser.parse(".map airport", COMMANDS, Collections.singletonList(mapVerb));

        assertThat(parsed.mode, is(CommandParser.Mode.SCOPED_CUSTOM_VERB));
        assertThat(parsed.customVerb, is(mapVerb));
        assertThat(parsed.subQuery, is("airport"));
    }
}
