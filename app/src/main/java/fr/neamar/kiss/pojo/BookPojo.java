package fr.neamar.kiss.pojo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Represents an EPUB book or a saved reading bookmark in the .b / .book Bookshelf domain.
 */
public class BookPojo extends Pojo {
    public static final String SCHEME = "book://";

    @NonNull
    public final String filePath;
    @NonNull
    public final String subtitle;
    public final int chapterIndex;
    public final float scrollFraction;
    public final boolean isBookmark;
    @Nullable
    public final String bookmarkId;
    public final long sizeBytes;
    public final long lastReadMs;

    public BookPojo(
            @NonNull String id,
            @NonNull String title,
            @NonNull String subtitle,
            @NonNull String filePath,
            int chapterIndex,
            float scrollFraction,
            boolean isBookmark,
            @Nullable String bookmarkId,
            long sizeBytes,
            long lastReadMs) {
        super(id);
        setName(title);
        this.subtitle = subtitle;
        this.filePath = filePath;
        this.chapterIndex = chapterIndex;
        this.scrollFraction = scrollFraction;
        this.isBookmark = isBookmark;
        this.bookmarkId = bookmarkId;
        this.sizeBytes = sizeBytes;
        this.lastReadMs = lastReadMs;
    }
}
