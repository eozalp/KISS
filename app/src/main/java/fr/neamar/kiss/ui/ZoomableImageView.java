package fr.neamar.kiss.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Matrix;
import android.graphics.PointF;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatImageView;

/**
 * Lightweight, zero-dependency pinch-to-zoom, pan, and double-tap zoom ImageView
 * for Images and PDF pages inside QuickLookSheet.
 */
public class ZoomableImageView extends AppCompatImageView {
    private static final float MIN_SCALE = 1.0f;
    private static final float MAX_SCALE = 5.0f;

    private final Matrix matrix = new Matrix();
    private final float[] values = new float[9];
    private final PointF lastTouch = new PointF();
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;

    private float currentScale = 1.0f;
    private float baseScale = 1.0f;
    private boolean dragging = false;
    @Nullable
    private Runnable onSingleTapListener;
    @Nullable
    private Runnable onSwipeNextListener;
    @Nullable
    private Runnable onSwipePrevListener;

    public ZoomableImageView(@NonNull Context context) {
        this(context, null);
    }

    public ZoomableImageView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);

        scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(@NonNull ScaleGestureDetector detector) {
                float factor = detector.getScaleFactor();
                float target = currentScale * factor;
                if (target < MIN_SCALE) {
                    factor = MIN_SCALE / currentScale;
                } else if (target > MAX_SCALE) {
                    factor = MAX_SCALE / currentScale;
                }
                currentScale *= factor;
                matrix.postScale(factor, factor, detector.getFocusX(), detector.getFocusY());
                clampTranslation();
                setImageMatrix(matrix);
                return true;
            }
        });

        gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(@NonNull MotionEvent e) {
                if (onSingleTapListener != null) {
                    onSingleTapListener.run();
                    return true;
                }
                return false;
            }

            @Override
            public boolean onFling(@Nullable MotionEvent e1, @NonNull MotionEvent e2, float velocityX, float velocityY) {
                if (e1 == null || currentScale > 1.05f) {
                    return false;
                }
                float dx = e2.getX() - e1.getX();
                float dy = e2.getY() - e1.getY();
                if (Math.abs(dx) > Math.abs(dy) && Math.abs(dx) > 70f) {
                    if (dx < 0 && onSwipeNextListener != null) {
                        onSwipeNextListener.run();
                        return true;
                    } else if (dx > 0 && onSwipePrevListener != null) {
                        onSwipePrevListener.run();
                        return true;
                    }
                }
                return false;
            }

            @Override
            public boolean onDoubleTap(@NonNull MotionEvent e) {
                if (currentScale > 1.25f) {
                    fitToView();
                } else {
                    float factor = 2.5f / currentScale;
                    currentScale = 2.5f;
                    matrix.postScale(factor, factor, e.getX(), e.getY());
                    clampTranslation();
                    setImageMatrix(matrix);
                }
                return true;
            }
        });
    }

    @Override
    public void setImageDrawable(@Nullable Drawable drawable) {
        super.setImageDrawable(drawable);
        post(this::fitToView);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        fitToView();
    }

    public void setOnSingleTapListener(@Nullable Runnable listener) {
        this.onSingleTapListener = listener;
    }

    public void setOnSwipePageListeners(@Nullable Runnable onNext, @Nullable Runnable onPrev) {
        this.onSwipeNextListener = onNext;
        this.onSwipePrevListener = onPrev;
    }

    public void fitToView() {
        Drawable d = getDrawable();
        int vw = getWidth();
        int vh = getHeight();
        if (d == null || vw <= 0 || vh <= 0) {
            return;
        }
        int dw = d.getIntrinsicWidth();
        int dh = d.getIntrinsicHeight();
        if (dw <= 0 || dh <= 0) {
            return;
        }
        matrix.reset();
        baseScale = Math.min((float) vw / dw, (float) vh / dh);
        currentScale = 1.0f;
        float dx = (vw - dw * baseScale) * 0.5f;
        float dy = (vh - dh * baseScale) * 0.5f;
        matrix.postScale(baseScale, baseScale);
        matrix.postTranslate(dx, dy);
        setImageMatrix(matrix);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);

        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            lastTouch.set(event.getX(), event.getY());
            dragging = true;
            if (currentScale > 1.05f && getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
            }
        } else if (action == MotionEvent.ACTION_MOVE && dragging && !scaleDetector.isInProgress() && currentScale > 1.05f) {
            float dx = event.getX() - lastTouch.x;
            float dy = event.getY() - lastTouch.y;
            matrix.postTranslate(dx, dy);
            clampTranslation();
            setImageMatrix(matrix);
            lastTouch.set(event.getX(), event.getY());
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            dragging = false;
            if (getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(false);
            }
        }
        return true;
    }

    private void clampTranslation() {
        Drawable d = getDrawable();
        if (d == null) return;
        int vw = getWidth();
        int vh = getHeight();
        float contentW = d.getIntrinsicWidth() * baseScale * currentScale;
        float contentH = d.getIntrinsicHeight() * baseScale * currentScale;
        matrix.getValues(values);
        float tx = values[Matrix.MTRANS_X];
        float ty = values[Matrix.MTRANS_Y];
        float fixX = 0f;
        float fixY = 0f;

        if (contentW <= vw) {
            fixX = (vw - contentW) * 0.5f - tx;
        } else {
            if (tx > 0f) fixX = -tx;
            else if (tx + contentW < vw) fixX = vw - (tx + contentW);
        }
        if (contentH <= vh) {
            fixY = (vh - contentH) * 0.5f - ty;
        } else {
            if (ty > 0f) fixY = -ty;
            else if (ty + contentH < vh) fixY = vh - (ty + contentH);
        }
        if (fixX != 0f || fixY != 0f) {
            matrix.postTranslate(fixX, fixY);
        }
    }
}
