package fr.neamar.kiss.command;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;

import org.junit.jupiter.api.Test;

public class OtpAndNotesTest {
    @Test
    public void testOtpExtraction() {
        assertThat(OtpExtractor.extract("Bank", "Your verification code is 482910. Do not share."), is("482910"));
        assertThat(OtpExtractor.extract("Giriş", "Doğrulama kodunuz: 739201"), is("739201"));
        assertThat(OtpExtractor.extract("Security", "Use PIN 8412 to confirm login in 2026"), is("8412"));
        assertThat(OtpExtractor.extract("Chat", "Hey see you at 1430 tomorrow!"), is(nullValue()));
    }

    @Test
    public void testNotesFormattingAndParsing() {
        String formatted = NotesStore.formatNewLine("buy milk\nand eggs", 1_700_000_000_000L);
        assertThat(formatted.startsWith("- "), is(true));
        assertThat(formatted.endsWith(" — buy milk and eggs"), is(true));

        NotesStore.NoteEntry parsed = NotesStore.parseLine(3, "- 2026-12-13 02:35 — buy milk");
        assertThat(parsed.lineIndex, is(3));
        assertThat(parsed.timestamp, is("2026-12-13 02:35"));
        assertThat(parsed.text, is("buy milk"));
    }

    @Test
    public void testClipPlaceholderExpansion() {
        assertThat(
                VerbIntentBuilder.expandTemplate("https://translate.example/?q={clip}", "", "merhaba dünya"),
                is("https://translate.example/?q=merhaba%20d%C3%BCnya")
        );
    }
}
