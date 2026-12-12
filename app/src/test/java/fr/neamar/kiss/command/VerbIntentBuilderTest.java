package fr.neamar.kiss.command;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

public class VerbIntentBuilderTest {
    @Test
    public void testExpandQueryPlaceholder() {
        assertThat(
                VerbIntentBuilder.expandTemplate("geo:0,0?q={q}", "coffee shop"),
                is("geo:0,0?q=coffee%20shop")
        );
    }

    @Test
    public void testExpandRawPlaceholder() {
        assertThat(
                VerbIntentBuilder.expandTemplate("note://{raw}", "buy milk"),
                is("note://buy milk")
        );
    }

    @Test
    public void testExpandPositionalPlaceholders() {
        assertThat(
                VerbIntentBuilder.expandTemplate("smsto:{1}?body={2}", "5551234 on my way"),
                is("smsto:5551234?body=on%20my%20way")
        );
        assertThat(
                VerbIntentBuilder.expandTemplate("smsto:{1}?body={2}", "5551234"),
                is("smsto:5551234?body=")
        );
    }

    @Test
    public void testReservedTriggerChecks() {
        assertThat(CustomVerbsStore.isReservedTrigger("f"), is(true));
        assertThat(CustomVerbsStore.isReservedTrigger("file"), is(true));
        assertThat(CustomVerbsStore.isReservedTrigger("h"), is(true));
        assertThat(CustomVerbsStore.isReservedTrigger("help"), is(true));
        assertThat(CustomVerbsStore.isReservedTrigger("map"), is(false));
        assertThat(CustomVerbsStore.isReservedTrigger("note"), is(true));
        assertThat(CustomVerbsStore.isReservedTrigger("tr"), is(false));
    }
}
