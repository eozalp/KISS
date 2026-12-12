package fr.neamar.kiss.dataprovider.simpleprovider;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.is;

import org.junit.jupiter.api.Test;

import fr.neamar.kiss.utils.ClipboardUtils;

public class ProvidersHelperTest {
    @Test
    public void testFilesProviderHelpers() {
        assertThat(FilesProvider.shouldExcludeDirectory("Android"), is(true));
        assertThat(FilesProvider.shouldExcludeDirectory(".thumbnails"), is(true));
        assertThat(FilesProvider.shouldExcludeDirectory(".git"), is(true));
        assertThat(FilesProvider.shouldExcludeDirectory("Downloads"), is(false));

        assertThat(FilesProvider.getExtension("report.PDF"), is("pdf"));
        assertThat(FilesProvider.getExtension("archive.tar.gz"), is("gz"));
        assertThat(FilesProvider.getExtension("README"), is(""));

        assertThat(FilesProvider.formatFileSize(512L), is("512 B"));
        assertThat(FilesProvider.formatFileSize(2048L), is("2.0 KB"));
        assertThat(FilesProvider.formatFileSize(1024L * 1024L * 5L), is("5.0 MB"));
    }

    @Test
    public void testClipboardDetectionHelpers() {
        assertThat(ClipboardUtils.isLikelyUrl("https://example.com/test"), is(true));
        assertThat(ClipboardUtils.isLikelyUrl("www.example.com"), is(true));
        assertThat(ClipboardUtils.isLikelyUrl("hello world"), is(false));

        assertThat(ClipboardUtils.isLikelyEmail("user@example.com"), is(true));
        assertThat(ClipboardUtils.isLikelyEmail("not-an-email"), is(false));

        assertThat(ClipboardUtils.isLikelyPhone("+1 (555) 123-4567"), is(true));
        assertThat(ClipboardUtils.isLikelyPhone("abc123"), is(false));

        assertThat(ClipboardProvider.buildPreview("line1\nline2"), is("line1 line2"));
    }

    @Test
    public void testCalendarAndMediaHelpers() {
        long start = 1_000_000L;
        assertThat(CalendarProvider.formatDuration(start, start + 30 * 60_000L), is("30m"));
        assertThat(CalendarProvider.formatDuration(start, start + 60 * 60_000L), is("1h"));
        assertThat(CalendarProvider.formatDuration(start, start + 90 * 60_000L), is("1h 30m"));

        assertThat(
                MediaProvider.buildNowPlayingSubtitle("Artist", "Spotify", "Playing"),
                is("Artist • Spotify • Playing")
        );
        assertThat(
                MediaProvider.buildNowPlayingSubtitle("", "YouTube", "Paused"),
                is("YouTube • Paused")
        );
    }
}
