package fr.neamar.kiss.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.util.AttributeSet;
import android.view.View;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ListAdapter;
import android.widget.ListView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.preference.PreferenceManager;

/**
 * Viewport-aware, content-hugging results stage inside the single Living Glass Vessel.
 * 1. Measures against the live visible window frame (above the soft keyboard) and reserves
 *    space for the pinned Search Pill so the input bar can NEVER be pushed off-screen.
 * 2. Respects the user's "Result space" preference (Compact / Balanced / Tall / Full).
 * 3. Shrink-wraps small result counts (1-4 items) so there is zero empty gray void,
 *    allowing the glass vessel to smoothly morph height as results narrow.
 */
public class MorphResultsFrame extends FrameLayout {
    public static final String PREF_RESULTS_HEIGHT = "mindful-results-height";
    private final Rect visibleFrame = new Rect();

    public MorphResultsFrame(@NonNull Context context) {
        super(context);
    }

    public MorphResultsFrame(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
    }

    public MorphResultsFrame(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float density = getResources().getDisplayMetrics().density;
        getWindowVisibleDisplayFrame(visibleFrame);
        int visibleH = visibleFrame.height();
        if (visibleH <= 0) {
            visibleH = getResources().getDisplayMetrics().heightPixels;
        }

        // Always reserve room for the bottom Search Pill (~50dp), margins, divider,
        // AND any other visible sibling strips inside livingGlassVessel (actionHintBar, fileBatchBar, etc.)
        int extraSiblingsPx = 0;
        if (getParent() instanceof android.view.ViewGroup) {
            android.view.ViewGroup vessel = (android.view.ViewGroup) getParent();
            for (int i = 0; i < vessel.getChildCount(); i++) {
                View sibling = vessel.getChildAt(i);
                if (sibling == this || sibling.getVisibility() != View.VISIBLE) {
                    continue;
                }
                int id = sibling.getId();
                if (id == fr.neamar.kiss.R.id.searchEditLayout || id == fr.neamar.kiss.R.id.vesselDivider) {
                    continue;
                }
                int h = sibling.getMeasuredHeight();
                extraSiblingsPx += (h > 0 ? h : Math.round(48f * density));
            }
        }
        // Also reserve space for the Top Minimized Preview Dock when visible so results never collide with it
        int topDockPx = 0;
        View rootView = getRootView();
        if (rootView != null) {
            View dock = rootView.findViewById(fr.neamar.kiss.R.id.minimizedPreviewDock);
            if (dock != null && dock.getVisibility() == View.VISIBLE) {
                topDockPx = Math.round(68f * density);
            }
        }
        int reservedPx = Math.round(88f * density) + extraSiblingsPx + topDockPx;
        int maxAvailable = Math.max(Math.round(110f * density), visibleH - reservedPx);

        float ratio = getUserHeightRatio();
        int capH = Math.max(Math.round(110f * density), Math.round(maxAvailable * ratio));

        // Shrink-wrap small result sets so 1-2 items never leave a tall empty gray box
        int desiredH = estimateContentHeight(capH, density);
        int finalH = Math.min(capH, desiredH);

        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(finalH, MeasureSpec.EXACTLY));
    }

    private float getUserHeightRatio() {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(getContext());
        String setting = prefs.getString(PREF_RESULTS_HEIGHT, "balanced");
        if ("compact".equals(setting)) {
            return 0.55f;
        } else if ("tall".equals(setting)) {
            return 0.94f;
        } else if ("full".equals(setting)) {
            return 1.0f;
        }
        return 0.84f; // balanced: generous room for long lists while keeping small lists tight
    }

    private int estimateContentHeight(int capH, float density) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() != View.VISIBLE || !(child instanceof AbsListView)) {
                continue;
            }
            ListAdapter adapter = ((AbsListView) child).getAdapter();
            if (adapter == null) {
                continue;
            }
            int count = adapter.getCount();
            if (count <= 0) {
                return 0;
            }
            if (child instanceof GridView) {
                int cols = Math.max(1, ((GridView) child).getNumColumns());
                int rows = (count + cols - 1) / cols;
                int est = Math.round((rows * 96f + 24f) * density);
                return Math.min(capH, est);
            } else if (child instanceof ListView) {
                int est = Math.round((count * 64f + 20f) * density);
                return Math.min(capH, est);
            }
        }
        return capH;
    }
}
