package fr.neamar.kiss.command;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.normalizer.StringNormalizer;
import fr.neamar.kiss.pojo.FilePojo;

public class ChainMemoryAndMatcherTest {
    @Test
    public void testMultiTokenOrderIndependentAnd() {
        MultiTokenMatcher matcher = new MultiTokenMatcher("pdf 2026");
        StringNormalizer.Result filename = StringNormalizer.normalizeWithResult("2026_tax_invoice.pdf", false);
        StringNormalizer.Result parent = StringNormalizer.normalizeWithResult("Downloads", false);

        assertThat(matcher.matchAll(filename, parent), is(greaterThan(0)));

        MultiTokenMatcher missing = new MultiTokenMatcher("pdf 2025");
        assertThat(missing.matchAll(filename, parent), is(-1));
    }

    @Test
    public void testMultiTokenAcrossMultipleFields() {
        MultiTokenMatcher matcher = new MultiTokenMatcher("bank otp");
        StringNormalizer.Result title = StringNormalizer.normalizeWithResult("Security Code", false);
        StringNormalizer.Result app = StringNormalizer.normalizeWithResult("MyBank", false);
        StringNormalizer.Result body = StringNormalizer.normalizeWithResult("Your OTP is 4921", false);

        assertThat(matcher.matchAll(title, app, body), is(greaterThan(0)));
    }

    @Test
    public void testChainMemorySerializationAndBoost() {
        Map<String, Integer> map = new HashMap<>();
        map.put("freq:v", 3);
        map.put("f->v", 2);

        String serialized = ChainMemory.serializeMap(map);
        Map<String, Integer> parsed = ChainMemory.parseMap(serialized);
        assertThat(parsed.get("freq:v"), is(3));
        assertThat(parsed.get("f->v"), is(2));

        long now = 1_000_000L;
        int predictedBoost = ChainMemory.computeBoost(parsed, "f", now - 60_000L, now, "v");
        int unpredictedBoost = ChainMemory.computeBoost(parsed, "m", now - 60_000L, now, "v");
        assertThat(predictedBoost, is(greaterThan(unpredictedBoost)));
    }

    @Test
    public void testFileFacets() {
        long now = 10_000_000_000L;
        FilePojo recentLargePdf = new FilePojo(
                "file:///sdcard/Downloads/book.pdf",
                "book.pdf",
                "/sdcard/Downloads/book.pdf",
                "Downloads/book.pdf",
                "Downloads",
                "pdf",
                "application/pdf",
                15L * 1024L * 1024L,
                now - 3600_000L,
                false,
                false
        );

        assertThat(FilesProvider.matchesFacet(recentLargePdf, "t", now), is(true));
        assertThat(FilesProvider.matchesFacet(recentLargePdf, "w", now), is(true));
        assertThat(FilesProvider.matchesFacet(recentLargePdf, "l", now), is(true));
        assertThat(FilesProvider.matchesFacet(recentLargePdf, "d", now), is(true));
        assertThat(FilesProvider.matchesFacet(recentLargePdf, "i", now), is(false));
    }
}
