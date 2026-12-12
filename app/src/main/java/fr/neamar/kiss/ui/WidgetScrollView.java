package fr.neamar.kiss.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.ScrollView;

import androidx.annotation.Nullable;

/**
 * Vertical scroller hosting the widget area.
 *
 * Supports smooth single-finger vertical scrolling when widgets overflow the viewport,
 * while letting internally scrollable widgets (e.g. agenda/list widgets) scroll first
 * and forwarding empty-area gestures to the launcher's gesture pipeline.
 */
public class WidgetScrollView extends ScrollView {
    private boolean twoFingerScrolling;
    private boolean singleFingerScrolling;
    private boolean forwardingGesture;
    private float downX;
    private float downY;
    private final int touchSlop;

    @Nullable
    private View.OnTouchListener emptyAreaTouchListener;

    public WidgetScrollView(Context context, AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    public void setEmptyAreaTouchListener(@Nullable View.OnTouchListener listener) {
        emptyAreaTouchListener = listener;
    }

    private boolean canScroll() {
        return canScrollVertically(1) || canScrollVertically(-1);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        if (!canScroll()) {
            return false;
        }

        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            fling(0);
            downX = ev.getX();
            downY = ev.getY();
            singleFingerScrolling = false;
            twoFingerScrolling = false;
            // Let ScrollView record the initial touch position without intercepting yet
            super.onInterceptTouchEvent(ev);
            return false;
        }

        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            startTwoFingerScroll(ev);
            return true;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            float dx = Math.abs(ev.getX() - downX);
            float dy = ev.getY() - downY;
            if (Math.abs(dy) > touchSlop && Math.abs(dy) > dx) {
                int scrollDirection = dy < 0 ? 1 : -1;
                // Only intercept if no child widget under the finger can scroll in this direction
                if (!canChildScrollVertically(this, scrollDirection, (int) ev.getX(), (int) ev.getY())) {
                    singleFingerScrolling = true;
                    return super.onInterceptTouchEvent(ev);
                }
            }
        }

        return false;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        if (twoFingerScrolling) {
            if (action == MotionEvent.ACTION_POINTER_UP) {
                twoFingerScrolling = false;
                return superOnTouchEvent(ev, MotionEvent.ACTION_UP);
            } else if (action == MotionEvent.ACTION_CANCEL) {
                twoFingerScrolling = false;
            }
            return super.onTouchEvent(ev);
        }

        if (singleFingerScrolling) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                singleFingerScrolling = false;
            }
            return super.onTouchEvent(ev);
        }

        if (action == MotionEvent.ACTION_DOWN) {
            if (!canScroll()) {
                return false;
            }
            forwardingGesture = true;
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            startTwoFingerScroll(ev);
            return true;
        }

        if (forwardingGesture && emptyAreaTouchListener != null) {
            emptyAreaTouchListener.onTouch(this, ev);
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            forwardingGesture = false;
        }
        return true;
    }

    private boolean canChildScrollVertically(View view, int direction, int x, int y) {
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int scrollX = view.getScrollX();
            int scrollY = view.getScrollY();
            for (int i = group.getChildCount() - 1; i >= 0; i--) {
                View child = group.getChildAt(i);
                if (child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                if (x + scrollX >= child.getLeft() && x + scrollX < child.getRight()
                        && y + scrollY >= child.getTop() && y + scrollY < child.getBottom()) {
                    if (canChildScrollVertically(child, direction,
                            x + scrollX - child.getLeft(), y + scrollY - child.getTop())) {
                        return true;
                    }
                }
            }
        }
        return view != this && view.canScrollVertically(direction);
    }

    private void startTwoFingerScroll(MotionEvent ev) {
        twoFingerScrolling = true;
        singleFingerScrolling = false;
        if (forwardingGesture && emptyAreaTouchListener != null) {
            forwardingGesture = false;
            MotionEvent cancel = MotionEvent.obtain(ev);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            emptyAreaTouchListener.onTouch(this, cancel);
            cancel.recycle();
        }
        superOnTouchEvent(ev, MotionEvent.ACTION_DOWN);
    }

    private boolean superOnTouchEvent(MotionEvent ev, int action) {
        MotionEvent synthetic = MotionEvent.obtain(ev);
        synthetic.setAction(action);
        boolean result = super.onTouchEvent(synthetic);
        synthetic.recycle();
        return result;
    }
}
