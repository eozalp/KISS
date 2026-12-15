package fr.neamar.kiss.adapter;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.SectionIndexer;

import androidx.annotation.NonNull;
import androidx.fragment.app.DialogFragment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import fr.neamar.kiss.normalizer.StringNormalizer;
import fr.neamar.kiss.pojo.Pojo;
import fr.neamar.kiss.result.Result;
import fr.neamar.kiss.searcher.QueryInterface;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

public class RecordAdapter extends BaseAdapter implements SectionIndexer {
    private final QueryInterface parent;
    private FuzzyScore fuzzyScore;

    /**
     * Array list containing all the results currently displayed
     */
    private final List<Result<?>> results;
    private boolean gridMode = false;
    private int maxGridItems = 0;
    private boolean spotlightTopRow = false;
    private int spotlightOffsetFromBottom = 0;
    private final android.util.LruCache<String, android.graphics.drawable.Drawable> gridIconCache = new android.util.LruCache<>(64);

    // Mapping from letter to a position (only used for fast scroll, when viewing app list)
    private final HashMap<String, Integer> alphaIndexer = new HashMap<>();
    // List of available sections (only used for fast scroll)
    private String[] sections = new String[0];
    private static final String TAG = RecordAdapter.class.getSimpleName();

    public RecordAdapter(QueryInterface parent, List<Result<?>> results) {
        this.parent = parent;
        this.results = results;
        this.fuzzyScore = null;
    }

    public void setGridMode(boolean enabled, int maxItems) {
        this.gridMode = enabled;
        this.maxGridItems = Math.max(0, maxItems);
        notifyDataSetChanged();
    }

    public boolean isGridMode() {
        return gridMode;
    }

    public void setSpotlightTopRow(boolean spotlight) {
        if (this.spotlightTopRow != spotlight) {
            this.spotlightTopRow = spotlight;
            this.spotlightOffsetFromBottom = 0;
            notifyDataSetChanged();
        }
    }

    public void setSpotlightOffset(int offsetFromBottom) {
        int clamped = Math.max(0, Math.min(Math.max(0, getCount() - 1), offsetFromBottom));
        if (this.spotlightOffsetFromBottom != clamped) {
            this.spotlightOffsetFromBottom = clamped;
            notifyDataSetChanged();
        }
    }

    public int getSpotlightOffset() {
        return spotlightOffsetFromBottom;
    }

    public int getSpotlightPosition() {
        if (getCount() <= 0) return -1;
        return Math.max(0, getCount() - 1 - Math.min(spotlightOffsetFromBottom, getCount() - 1));
    }

    public void clearGridIconCache() {
        gridIconCache.evictAll();
    }

    @Override
    public int getViewTypeCount() {
        return 18;
    }

    @Override
    public int getItemViewType(int position) {
        if (gridMode) {
            return 0;
        }
        return Result.getItemViewType(getItem(position));
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public int getCount() {
        if (gridMode && maxGridItems > 0) {
            return Math.min(results.size(), maxGridItems);
        }
        return results.size();
    }

    @Override
    public Result<?> getItem(int position) {
        if (gridMode && maxGridItems > 0 && results.size() > maxGridItems) {
            int offset = results.size() - maxGridItems;
            return results.get(offset + position);
        }
        return results.get(position);
    }

    @Override
    public long getItemId(int position) {
        // In some situation, Android tries to display an item that does not exist (e.g. item 24 in a list containing 22 items)
        // See https://github.com/Neamar/KISS/issues/890
        return position < getCount() ? getItem(position).getUniqueId() : -1;
    }

    @Override
    @NonNull
    public View getView(int position, View convertView, @NonNull ViewGroup parent) {
        Result<?> item = getItem(position);
        if (gridMode) {
            Context context = parent.getContext();
            View tile = convertView;
            if (tile == null || tile.findViewById(fr.neamar.kiss.R.id.item_grid_title) == null) {
                tile = android.view.LayoutInflater.from(context).inflate(fr.neamar.kiss.R.layout.item_grid_tile, parent, false);
                fr.neamar.kiss.ui.KineticMotion.attachPressCompression(
                        tile, androidx.preference.PreferenceManager.getDefaultSharedPreferences(context));
            }
            android.widget.TextView title = tile.findViewById(fr.neamar.kiss.R.id.item_grid_title);
            android.widget.ImageView icon = tile.findViewById(fr.neamar.kiss.R.id.item_grid_icon);
            title.setText(item.getPojo().getName());
            String key = item.getPojoId();
            android.graphics.drawable.Drawable drawable = gridIconCache.get(key);
            if (drawable == null) {
                drawable = item.getGridIcon(context);
                if (drawable == null) {
                    drawable = androidx.core.content.ContextCompat.getDrawable(context, fr.neamar.kiss.R.drawable.ic_launcher_white);
                }
                if (drawable != null) {
                    gridIconCache.put(key, drawable);
                }
            }
            icon.setImageDrawable(drawable);
            return tile;
        }
        View row = item.display(parent.getContext(), convertView, parent, fuzzyScore);
        boolean isSpotlight = spotlightTopRow && getCount() > 0 && position == getSpotlightPosition();
        row.setBackgroundResource(isSpotlight ? fr.neamar.kiss.R.drawable.bg_spotlight_row : 0);
        return row;
    }

    public void onLongClick(final int pos, View v) {
        ListPopup menu = getItem(pos).getPopupMenu(v.getContext(), this, v);

        // check if menu contains elements and if yes show it
        if (menu.getAdapter().getCount() > 0) {
            parent.registerPopup(menu);
            menu.show(v);
        }
    }

    public void onClick(final int position, View v) {
        try {
            final Result<?> result = getItem(position);
            result.launch(v.getContext(), v, parent);
        } catch (IndexOutOfBoundsException e) {
            Log.w(TAG, "Unable to click", e);
        }
    }

    public void removeResult(Result<?> result) {
        parent.beforeListChange();
        results.remove(result);
        notifyDataSetChanged();
        // Do not reset scroll, we want the remaining items to still be in view
        parent.temporarilyDisableTranscriptMode();
        parent.afterListChange();
    }

    public void updateWithPojos(@NonNull Context context, @NonNull List<Pojo> pojos, boolean isRefresh, String query) {
        Map<Pojo, Result<?>> existingResults = this.results.stream()
                .collect(Collectors.toMap(Result::getPojo, Function.identity()));
        List<Result<?>> updatedResults = pojos.stream()
                .filter(Objects::nonNull)
                .map(pojo -> existingResults.getOrDefault(pojo, Result.fromPojo(parent, pojo)))
                .collect(Collectors.toList());

        updateResults(context, updatedResults, isRefresh, query);
    }

    public void updateResults(@NonNull Context context, List<Result<?>> updatedResults, boolean isRefresh, String query) {
        parent.beforeListChange();

        this.results.clear();
        this.results.addAll(updatedResults);
        this.spotlightOffsetFromBottom = 0;
        StringNormalizer.Result queryNormalized = StringNormalizer.normalizeWithResult(query, false);

        fuzzyScore = new FuzzyScore(queryNormalized.codePoints, true);
        notifyDataSetChanged();

        if (isRefresh) {
            // We're refreshing an existing dataset, do not reset scroll!
            parent.temporarilyDisableTranscriptMode();
        }

        parent.afterListChange();
    }

    /**
     * Prepends a lazy-loaded page of older items at the top (index 0) of a stackFromBottom list
     * without resetting scroll or triggering a full re-search.
     */
    public int prependPojos(@NonNull List<? extends Pojo> pojos) {
        if (pojos.isEmpty()) {
            return 0;
        }
        List<Result<?>> incoming = new ArrayList<>(pojos.size());
        for (Pojo pojo : pojos) {
            if (pojo != null) {
                incoming.add(Result.fromPojo(parent, pojo));
            }
        }
        if (incoming.isEmpty()) {
            return 0;
        }
        parent.temporarilyDisableTranscriptMode();
        this.results.addAll(0, incoming);
        notifyDataSetChanged();
        return incoming.size();
    }

    /**
     * Force set transcript mode on the list.
     * Prefer to use `parent.temporarilyDisableTranscriptMode();`
     */
    public void updateTranscriptMode(int transcriptMode) {
        parent.updateTranscriptMode(transcriptMode);
    }


    public void clear() {
        parent.beforeListChange();
        this.results.clear();
        notifyDataSetChanged();
        parent.afterListChange();
    }

    /**
     * When using fast scroll, generate a mapping to know where a given letter starts in the list
     * (can only be used with a sorted result set!)
     */
    public void buildSections() {
        alphaIndexer.clear();
        int size = results.size();

        // Generate the mapping letter => number
        for (int i = 0; i < size; i++) {
            String s = getItem(i).getSection();

            // Put the first one
            if (!alphaIndexer.containsKey(s)) {
                alphaIndexer.put(s, i);
            }
        }

        // Generate section list
        List<Map.Entry<String, Integer>> entries = new ArrayList<>(alphaIndexer.entrySet());
        Collections.sort(entries, Map.Entry.comparingByValue());
        sections = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            sections[i] = entries.get(i).getKey();
        }
    }

    @Override
    public Object[] getSections() {
        return sections;
    }

    @Override
    public int getPositionForSection(int sectionIndex) {
        if (sections.length == 0) {
            return 0;
        }

        // In some rare situations, the system will ask for a section
        // that does not exist anymore.
        // It's likely there is a threading issue in our code somewhere,
        // But I was unable to find where, so the following line is a quick and dirty fix.
        sectionIndex = Math.max(0, Math.min(sections.length - 1, sectionIndex));
        return alphaIndexer.getOrDefault(sections[sectionIndex], 0);
    }

    @Override
    public int getSectionForPosition(int position) {
        for (int i = 0; i < sections.length; i++) {
            if (alphaIndexer.get(sections[i]) > position) {
                return i - 1;
            }
        }

        // If apps starting with the letter "A" cover more than a full screen,
        // we will never get > position
        // so we just return the before-last section
        // See #1005
        return Math.max(sections.length - 2, 0);
    }

    public void showDialog(DialogFragment dialog) {
        parent.showDialog(dialog);
    }
}
