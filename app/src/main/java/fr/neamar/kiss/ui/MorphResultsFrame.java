package fr.neamar.kiss.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * Adaptive height-bounded results stage living inside the single Living Glass Vessel.
 * Allows ListView and GridView to expand smoothly up to 62% of the viewport while
 * letting the parent vessel morph seamlessly between a 50dp pill and a full results sheet.
 */
public class MorphResultsFrame extends FrameLayout {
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
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int maxH = Math.round(screenH * 0.58f);
        int mode = MeasureSpec.getMode(heightMeasureSpec);
        int size = MeasureSpec.getSize(heightMeasureSpec);
        int boundedH;
        if (mode == MeasureSpec.UNSPECIFIED) {
            boundedH = MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST);
        } else {
            boundedH = MeasureSpec.makeMeasureSpec(Math.min(size, maxH), MeasureSpec.AT_MOST);
        }
        super.onMeasure(widthMeasureSpec, boundedH);
    }
}
