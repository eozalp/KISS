package fr.neamar.kiss.dataprovider.simpleprovider;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import fr.neamar.kiss.pojo.Pojo;
import fr.neamar.kiss.searcher.Searcher;

/**
 * Unified lazy-pagination contract for all data commands (.f, .s, .n, .c, .i, .p).
 * Emits Page 1 (40 items) immediately for 0ms responsiveness, and streams additional
 * 40-item pages seamlessly on scroll with zero caps and zero scroll jump.
 */
public interface PaginatedProvider {
    int PAGE_SIZE = 40;

    boolean hasMorePages();

    @NonNull
    List<? extends Pojo> loadNextPage();

    void clearPageSession();

    /**
     * Thread-safe reusable cursor storing matched items for uncapped lazy pagination.
     */
    final class PageCursor<T extends Pojo> {
        private final Object lock = new Object();
        private List<T> items = Collections.emptyList();
        private int offset = 0;

        public void clear() {
            synchronized (lock) {
                items = Collections.emptyList();
                offset = 0;
            }
        }

        public void emitFirstPage(@NonNull List<T> matched, @NonNull Searcher searcher, int startRelevance) {
            int pageEnd = Math.min(PAGE_SIZE, matched.size());
            synchronized (lock) {
                items = matched;
                offset = pageEnd;
            }
            int relevance = startRelevance;
            for (int i = 0; i < pageEnd; i++) {
                if (searcher.isCancelled()) {
                    return;
                }
                T pojo = matched.get(i);
                pojo.relevance = relevance--;
                if (!searcher.addResult(pojo)) {
                    return;
                }
            }
        }

        public boolean hasMore() {
            synchronized (lock) {
                return offset < items.size();
            }
        }

        @NonNull
        public List<T> loadNextPage() {
            List<T> slice;
            int start;
            synchronized (lock) {
                if (items.isEmpty() || offset >= items.size()) {
                    return Collections.emptyList();
                }
                start = offset;
                int end = Math.min(start + PAGE_SIZE, items.size());
                offset = end;
                slice = new ArrayList<>(items.subList(start, end));
            }
            List<T> page = new ArrayList<>(slice.size());
            // Reversed so older/lower-relevance items sit at index 0 (top of stackFromBottom list)
            for (int i = slice.size() - 1; i >= 0; i--) {
                T pojo = slice.get(i);
                pojo.relevance = 1000 - (start + i);
                page.add(pojo);
            }
            return page;
        }
    }
}
