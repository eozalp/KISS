package fr.neamar.kiss.searcher;


import android.content.Context;
import android.os.AsyncTask;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.CallSuper;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.PriorityQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import fr.neamar.kiss.KissApplication;
import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.pojo.Pojo;
import fr.neamar.kiss.pojo.RelevanceComparator;
import fr.neamar.kiss.result.Result;
import fr.neamar.kiss.utils.Log;

public abstract class Searcher extends AsyncTask<Void, Result<?>, Void> {

    private static final String TAG = Searcher.class.getSimpleName();

    /**
     * Possible types of search
     */
    public enum Type {
        APPLICATION,
        QUERY,
        NULL,
        HISTORY,
        TAGGED,
        UNTAGGED
    }

    /**
     * Callback for when search is done.
     */
    @FunctionalInterface
    public interface SearchDoneCallback {
        /**
         * Execute when search is done.
         *
         * @param isCancelled true if search was cancelled
         */
        void execute(Searcher searcher, boolean isCancelled);
    }

    // Auto-terminating single search thread: consumes 0 RAM/CPU when launcher is idle in background
    public static final ExecutorService SEARCH_THREAD = new ThreadPoolExecutor(
            0, 1, 30L, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    private static final long LOADER_DELAY_MS = 120L;
    private static final Handler LOADER_HANDLER = new Handler(Looper.getMainLooper());
    protected static final int DEFAULT_MAX_RESULTS = 50;
    protected final WeakReference<MainActivity> activityWeakReference;
    private final PriorityQueue<Pojo> processedPojos;
    private long start;
    private SearchDoneCallback searchDoneCallback;
    private Runnable pendingLoaderRunnable;

    /**
     * Set to true when we are simply refreshing current results (scroll will not be reset)
     * When false, we reset the scroll back to the last item in the list
     */
    private final boolean isRefresh;
    protected final String query;

    protected Searcher(MainActivity activity, String query, boolean isRefresh) {
        super();
        this.isRefresh = isRefresh;
        this.query = query == null ? null : query.trim();
        this.activityWeakReference = new WeakReference<>(activity);
        this.processedPojos = getPojoProcessor(activity);
    }

    PriorityQueue<Pojo> getPojoProcessor(Context context) {
        return new PriorityQueue<>(DEFAULT_MAX_RESULTS, new RelevanceComparator());
    }

    protected int getMaxResultCount() {
        return DEFAULT_MAX_RESULTS;
    }

    /**
     * Add single pojo to results.
     * This is called from the background thread by the providers.
     */
    public final boolean addResult(Pojo pojos) {
        return addResults(Collections.singletonList(pojos));
    }

    /**
     * Add one or more pojos to results.
     * This is called from the background thread by the providers.
     */
    public boolean addResults(List<? extends Pojo> pojos) {
        if (isCancelled())
            return false;

        boolean added = this.processedPojos.addAll(pojos);
        int maxResults = getMaxResultCount();
        while (this.processedPojos.size() > maxResults) {
            this.processedPojos.poll();
        }
        return added;
    }

    @CallSuper
    @Override
    protected void onPreExecute() {
        super.onPreExecute();
        start = System.currentTimeMillis();

        displayActivityLoader();
    }

    protected void displayActivityLoader() {
        cancelPendingLoader();
        pendingLoaderRunnable = () -> {
            if (isCancelled()) {
                return;
            }
            MainActivity activity = activityWeakReference.get();
            if (activity != null) {
                activity.displayLoader(true);
            }
        };
        LOADER_HANDLER.postDelayed(pendingLoaderRunnable, LOADER_DELAY_MS);
    }

    private void cancelPendingLoader() {
        if (pendingLoaderRunnable != null) {
            LOADER_HANDLER.removeCallbacks(pendingLoaderRunnable);
            pendingLoaderRunnable = null;
        }
    }

    private void hideActivityLoader(MainActivity activity) {
        cancelPendingLoader();
        // Loader should still be displayed until all the providers have finished loading
        activity.displayLoader(!KissApplication.getApplication(activity).getDataHandler().isAllProvidersLoaded());
    }

    @Override
    protected void onCancelled() {
        cancelPendingLoader();
        super.onCancelled();
    }

    @Override
    protected void onPostExecute(Void param) {
        if (isCancelled()) {
            return;
        }

        MainActivity activity = activityWeakReference.get();
        if (activity == null)
            return;

        Runnable displayResults;
        if (this.processedPojos.isEmpty()) {
            displayResults = activity.adapter::clear;
        } else {
            PriorityQueue<Pojo> queue = this.processedPojos;
            int maxResults = getMaxResultCount();
            while (queue.size() > maxResults) {
                queue.poll();
            }
            List<Pojo> pojos = new ArrayList<>(queue.size());
            while (queue.peek() != null) {
                Pojo pojo = queue.poll();
                if (pojo != null) {
                    pojos.add(pojo);
                }
            }

            displayResults = () -> activity.adapter.updateWithPojos(activity, pojos, isRefresh, query);
        }
        if (isRefresh) {
            // Refreshes happen in the background, e.g. when an app is updated: don't disturb a result being pressed
            activity.list.runWhenNotTouched(displayResults);
        } else {
            activity.list.cancelRunWhenNotTouched();
            displayResults.run();
            afterResultsDisplayed(activity);
        }

        searchDone(false);

        hideActivityLoader(activity);

        long time = System.currentTimeMillis() - start;
        Log.d(TAG, "Time to run query `" + query + "` on " + getClass().getSimpleName() + " to completion: " + time + "ms (isRefresh=" + isRefresh + ")");
    }

    /**
     * Called on the UI thread once results of a new (non refresh) query are in the adapter
     */
    protected void afterResultsDisplayed(MainActivity activity) {
    }

    private void searchDone(boolean isCancelled) {
        if (searchDoneCallback != null) {
            searchDoneCallback.execute(this, isCancelled);
        }
    }

    @Override
    protected void onCancelled(Void unused) {
        searchDone(true);

        MainActivity activity = activityWeakReference.get();
        if (activity == null)
            return;

        hideActivityLoader(activity);
    }

    public void setSearchDoneCallback(SearchDoneCallback searchDoneCallback) {
        this.searchDoneCallback = searchDoneCallback;
    }
}
