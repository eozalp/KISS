package fr.neamar.kiss.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;
import android.transition.ChangeBounds;
import android.transition.Fade;
import android.transition.TransitionManager;
import android.transition.TransitionSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.interpolator.view.animation.FastOutSlowInInterpolator;

import java.util.Calendar;

/**
 * Distractionless, zero-bounce GPU morphing & transitions.
 * Uses critically damped FastOutSlowIn curves and in-place ChangeBounds + split cross-dissolve
 * (old fades out in 35%, new fades in over 65%) so nothing flies in from off-screen.
 */
public final class KineticMotion {
    public static final String PREF_MOTION = "mindful-motion";
    public static final FastOutSlowInInterpolator MORPH_EASE = new FastOutSlowInInterpolator();
    public static final DecelerateInterpolator EASE_OUT = new DecelerateInterpolator(2.2f);

    private KineticMotion() {
    }

    /**
     * Returns the tempo multiplier:
     * - "off" or system animations disabled → 0f (instant)
     * - "morph" (default) → 1.0f calm critically-damped morph
     * - "circadian" → 1.0f daytime, 1.15f evening, 1.28f night
     */
    public static float getTempo(@NonNull Context context, @NonNull SharedPreferences prefs) {
        String mode = prefs.getString(PREF_MOTION, "morph");
        if ("off".equals(mode)) {
            return 0f;
        }
        try {
            float sysScale = Settings.Global.getFloat(
                    context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            if (sysScale <= 0f) {
                return 0f;
            }
        } catch (RuntimeException ignored) {
        }
        if ("morph".equals(mode) || "crisp".equals(mode)) {
            return 1.0f;
        }
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (hour >= 22 || hour < 6) {
            return 1.28f;
        } else if (hour >= 19) {
            return 1.15f;
        }
        return 1.0f;
    }

    public static long duration(@NonNull Context context, @NonNull SharedPreferences prefs, long baseMs) {
        float tempo = getTempo(context, prefs);
        return tempo <= 0f ? 0L : Math.round(baseMs * tempo);
    }

    /**
     * Apple-style single-vessel morph: smoothly interpolates bounds while cross-dissolving
     * inner content (35% fade-out, 65% fade-in) with zero bounce and zero off-screen travel.
     */
    public static void beginGlassMorph(@Nullable ViewGroup vessel, @NonNull SharedPreferences prefs) {
        if (vessel == null || !vessel.isLaidOut()) {
            return;
        }
        long total = duration(vessel.getContext(), prefs, 190L);
        if (total <= 0L) {
            return;
        }
        TransitionSet set = new TransitionSet();
        set.setOrdering(TransitionSet.ORDERING_TOGETHER);

        ChangeBounds bounds = new ChangeBounds();
        bounds.setDuration(total);
        bounds.setInterpolator(MORPH_EASE);

        Fade fadeOut = new Fade(Fade.OUT);
        fadeOut.setDuration(Math.round(total * 0.35f));
        fadeOut.setInterpolator(MORPH_EASE);

        Fade fadeIn = new Fade(Fade.IN);
        fadeIn.setStartDelay(Math.round(total * 0.25f));
        fadeIn.setDuration(Math.round(total * 0.65f));
        fadeIn.setInterpolator(MORPH_EASE);

        set.addTransition(bounds).addTransition(fadeOut).addTransition(fadeIn);
        TransitionManager.beginDelayedTransition(vessel, set);
    }

    /**
     * Machined-key press compression (0.965x on down, spring release on up/cancel).
     * Never consumes touch events so clicks and long-presses behave natively.
     */
    @SuppressLint("ClickableViewAccessibility")
    public static void attachPressCompression(@Nullable View view, @NonNull SharedPreferences prefs) {
        if (view == null) {
            return;
        }
        view.setOnTouchListener((v, event) -> {
            float tempo = getTempo(v.getContext(), prefs);
            if (tempo <= 0f) {
                return false;
            }
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.animate().cancel();
                v.animate()
                        .scaleX(0.965f)
                        .scaleY(0.965f)
                        .setDuration(Math.round(50 * tempo))
                        .setInterpolator(EASE_OUT)
                        .start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.animate().cancel();
                v.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(Math.round(120 * tempo))
                        .setInterpolator(MORPH_EASE)
                        .start();
            }
            return false;
        });
    }

    /**
     * CLI Latch Pulse: crisp 95ms micro-breath on the left pill icon when a dot-command locks in.
     */
    public static void pulseCliLatch(@Nullable View iconView, @NonNull SharedPreferences prefs) {
        if (iconView == null) {
            return;
        }
        if (prefs.getBoolean(ZenGlanceController.PREF_HAPTICS, true)) {
            iconView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        long dur = duration(iconView.getContext(), prefs, 95L);
        if (dur <= 0L) {
            return;
        }
        iconView.animate().cancel();
        iconView.setScaleX(0.90f);
        iconView.setScaleY(0.90f);
        iconView.animate()
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(dur)
                .setInterpolator(MORPH_EASE)
                .start();
    }

    /**
     * Staggered "Fan of Light" entrance for the horizontal Dot Quick Strip.
     */
    public static void animateStaggeredStrip(@Nullable ViewGroup stripContent, @NonNull SharedPreferences prefs) {
        if (stripContent == null) {
            return;
        }
        float tempo = getTempo(stripContent.getContext(), prefs);
        int count = stripContent.getChildCount();
        if (tempo <= 0f) {
            for (int i = 0; i < count; i++) {
                View child = stripContent.getChildAt(i);
                child.setAlpha(1f);
                child.setTranslationY(0f);
            }
            return;
        }
        float slidePx = 10f * stripContent.getResources().getDisplayMetrics().density;
        long chipDur = Math.round(145 * tempo);
        long stepDelay = Math.round(18 * tempo);
        for (int i = 0; i < count; i++) {
            View child = stripContent.getChildAt(i);
            child.animate().cancel();
            child.setAlpha(0f);
            child.setTranslationY(slidePx);
            child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(Math.min(i, 6) * stepDelay)
                    .setDuration(chipDur)
                    .setInterpolator(EASE_OUT)
                    .start();
        }
    }

    /**
     * Magnetic Proactive Glide: rises smoothly from behind the dock on arrival.
     */
    public static void animateMagneticShow(@Nullable View view, @NonNull SharedPreferences prefs) {
        if (view == null) {
            return;
        }
        long dur = duration(view.getContext(), prefs, 155L);
        view.animate().cancel();
        view.setTranslationX(0f);
        if (dur <= 0L) {
            view.setAlpha(1f);
            view.setTranslationY(0f);
            view.setVisibility(View.VISIBLE);
            return;
        }
        boolean alreadyVisible = view.getVisibility() == View.VISIBLE && view.getAlpha() > 0.9f;
        if (alreadyVisible) {
            return;
        }
        float slidePx = 10f * view.getResources().getDisplayMetrics().density;
        view.setAlpha(0f);
        view.setTranslationY(slidePx);
        view.setVisibility(View.VISIBLE);
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(dur)
                .setInterpolator(EASE_OUT)
                .start();
    }

    /**
     * Magnetic Dismiss: glides gently sideways as it dissolves.
     */
    public static void animateMagneticDismiss(@Nullable View view, @NonNull SharedPreferences prefs) {
        if (view == null || view.getVisibility() != View.VISIBLE) {
            return;
        }
        long dur = duration(view.getContext(), prefs, 130L);
        view.animate().cancel();
        if (dur <= 0L) {
            view.setVisibility(View.GONE);
            return;
        }
        float slidePx = 18f * view.getResources().getDisplayMetrics().density;
        view.animate()
                .alpha(0f)
                .translationX(slidePx)
                .setDuration(dur)
                .setInterpolator(EASE_OUT)
                .withEndAction(() -> {
                    view.setVisibility(View.GONE);
                    view.setTranslationX(0f);
                    view.setAlpha(1f);
                })
                .start();
    }

    /**
     * Silk Home Return: feather-light settle when returning to the idle canvas.
     */
    public static void animateSilkSettle(@Nullable View view, @NonNull SharedPreferences prefs, float targetAlpha) {
        if (view == null || view.getVisibility() != View.VISIBLE) {
            return;
        }
        long dur = duration(view.getContext(), prefs, 145L);
        view.animate().cancel();
        if (dur <= 0L) {
            view.setAlpha(targetAlpha);
            view.setScaleX(1f);
            view.setScaleY(1f);
            view.setTranslationY(0f);
            return;
        }
        float driftPx = 4f * view.getResources().getDisplayMetrics().density;
        view.setAlpha(targetAlpha * 0.84f);
        view.setScaleX(0.985f);
        view.setScaleY(0.985f);
        view.setTranslationY(driftPx);
        view.animate()
                .alpha(targetAlpha)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(dur)
                .setInterpolator(EASE_OUT)
                .start();
    }
}
