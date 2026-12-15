package fr.neamar.kiss.ui;

import android.app.AlarmManager;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.CalendarContract;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

import fr.neamar.kiss.R;
import fr.neamar.kiss.dataprovider.simpleprovider.MediaProvider;

/**
 * Lightweight, zero-polling controller for KISS Extended's Mindful Minimalist Home:
 * - Zen Glance header (date, Sun-Arc 2dp hairline, hidden-statusbar battery whisper, smart 1-line whisper)
 * - Automatic Wallpaper Polarity (light vs. dark wallpaper contrast intelligence)
 * - Circadian Night Softening (22:00–06:30 gentle contrast calm)
 * - .pin single-line pinned thought (tap to complete & dissolve)
 * - Calm Dock (GPU single-pass ColorMatrix desaturation, zero bitmap allocations)
 * - Typography Moods (Humanist / Editorial / Terminal) & Breathing Room presets
 * - Native Whisper Banner (calm in-launcher feedback pill)
 */
public final class ZenGlanceController {
    public static final String PREF_PINNED_THOUGHT = "mindful-pinned-thought";
    public static final String PREF_ZEN_GLANCE = "mindful-zen-glance";
    public static final String PREF_ZEN_DATE = "mindful-zen-date";
    public static final String PREF_TYPOGRAPHY = "mindful-typography";
    public static final String PREF_BREATHING = "mindful-breathing-room";
    public static final String PREF_CALM_DOCK = "mindful-calm-dock";
    public static final String PREF_AUTO_HIDE_FAVS = "mindful-auto-hide-favs";
    public static final String PREF_NIGHT_SOFTENING = "mindful-night-softening";
    public static final String PREF_HAPTICS = "mindful-haptics";
    public static final String PREF_WIDGET_FRAME = "mindful-widget-frame";
    public static final String PREF_PALETTE = "mindful-palette";

    private static final DecelerateInterpolator EASE_OUT = new DecelerateInterpolator(2.0f);
    private static final long WHISPER_DURATION_MS = 1800L;

    private final Context context;
    private final SharedPreferences prefs;
    private final View container;
    private final TextView dateView;
    private final TextView batteryView;
    private final View hairlineView;
    private final TextView whisperView;
    private final View scrimTop;
    private final View scrimBottom;
    private final View focusVeil;
    private final TextView whisperBanner;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable hideWhisperRunnable;

    private boolean isSearchActive = false;
    private Paint calmDockPaint;
    private final LiquidGlassMotionController glassMotionController;

    public ZenGlanceController(@NonNull View root, @NonNull SharedPreferences prefs) {
        this.context = root.getContext();
        this.prefs = prefs;
        this.container = root.findViewById(R.id.zenGlanceContainer);
        this.dateView = root.findViewById(R.id.zenGlanceDate);
        this.batteryView = root.findViewById(R.id.zenGlanceBattery);
        this.hairlineView = root.findViewById(R.id.zenGlanceHairline);
        this.whisperView = root.findViewById(R.id.zenGlanceWhisper);
        this.scrimTop = root.findViewById(R.id.scrimTop);
        this.scrimBottom = root.findViewById(R.id.scrimBottom);
        this.focusVeil = root.findViewById(R.id.focusVeil);
        this.whisperBanner = root.findViewById(R.id.whisperBanner);
        this.glassMotionController = new LiquidGlassMotionController(this.context, prefs);

        this.hideWhisperRunnable = () -> {
            if (whisperBanner != null && whisperBanner.getVisibility() == View.VISIBLE) {
                whisperBanner.animate()
                        .alpha(0f)
                        .translationY(dp(6))
                        .setDuration(180)
                        .setInterpolator(EASE_OUT)
                        .withEndAction(() -> whisperBanner.setVisibility(View.GONE))
                        .start();
            }
        };

        if (dateView != null) {
            dateView.setOnClickListener(v -> openCalendar());
            KineticMotion.attachPressCompression(dateView, prefs);
        }
        if (whisperView != null) {
            whisperView.setOnClickListener(v -> {
                String pinned = getPinnedThought(prefs);
                if (!pinned.isEmpty()) {
                    setPinnedThought(prefs, "");
                    tickHaptic(v);
                    showWhisper(context.getString(R.string.mindful_pin_cleared));
                    refresh();
                } else {
                    openCalendar();
                }
            });
        }
    }

    @NonNull
    public static String getPinnedThought(@NonNull SharedPreferences prefs) {
        String s = prefs.getString(PREF_PINNED_THOUGHT, "");
        return s != null ? s.trim() : "";
    }

    public static void setPinnedThought(@NonNull SharedPreferences prefs, @NonNull String thought) {
        prefs.edit().putString(PREF_PINNED_THOUGHT, thought.trim()).apply();
    }

    public void refresh() {
        if (container == null) {
            return;
        }
        boolean enabled = prefs.getBoolean(PREF_ZEN_GLANCE, true);
        if (!enabled) {
            container.setVisibility(View.GONE);
            if (scrimTop != null) {
                scrimTop.setVisibility(View.GONE);
            }
            return;
        }

        if (!isSearchActive) {
            container.setVisibility(View.VISIBLE);
            float targetAlpha = isNightSofteningActive() ? 0.80f : 1.0f;
            KineticMotion.animateSilkSettle(container, prefs, targetAlpha);
        }
        if (scrimTop != null) {
            scrimTop.setVisibility(View.VISIBLE);
            scrimTop.setAlpha(isNightSofteningActive() ? 1.0f : 0.78f);
        }
        if (scrimBottom != null) {
            scrimBottom.setAlpha(isNightSofteningActive() ? 1.0f : 0.82f);
        }

        // 1. Date (clean gallery format: "Mon, Dec 14") — independently hideable while keeping .pin/whisper
        boolean showDate = prefs.getBoolean(PREF_ZEN_DATE, true);
        if (dateView != null) {
            if (showDate) {
                Date now = new Date();
                SimpleDateFormat fmt = new SimpleDateFormat("EEE, MMM d", Locale.getDefault());
                dateView.setText(fmt.format(now));
                dateView.setVisibility(View.VISIBLE);
            } else {
                dateView.setVisibility(View.GONE);
            }
        }

        // 2. Battery telemetry (single sticky broadcast read, zero wakeups)
        int batteryPct = readBatteryPercent();
        boolean hideStatusBar = prefs.getBoolean("pref-hide-statusbar", false);
        if (batteryView != null) {
            if (batteryPct >= 0 && (hideStatusBar || batteryPct <= 20)) {
                batteryView.setText(String.format(Locale.US, "· %d%%", batteryPct));
                batteryView.setVisibility(View.VISIBLE);
            } else {
                batteryView.setVisibility(View.GONE);
            }
        }

        // 3. 2dp Sun-Arc ambient hairline (only shown when Date is visible so it never floats orphaned)
        if (hairlineView != null) {
            if (!showDate) {
                hairlineView.setVisibility(View.GONE);
            } else {
                hairlineView.setVisibility(View.VISIBLE);
                int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
                hairlineView.setBackgroundColor(getSunArcColor(hour, batteryPct));
                ViewGroup.LayoutParams lp = hairlineView.getLayoutParams();
                if (lp != null) {
                    int targetDp = batteryPct >= 0 ? Math.max(24, Math.round(24 + (batteryPct * 0.44f))) : 52;
                    lp.width = dp(targetDp);
                    hairlineView.setLayoutParams(lp);
                }
            }
        }

        // 4. Single-line Smart Whisper (Priority: Pinned Thought → Active Media → Next Alarm)
        if (whisperView != null) {
            String whisper = resolveSmartWhisper();
            if (!whisper.isEmpty()) {
                whisperView.setText(whisper);
                whisperView.setVisibility(View.VISIBLE);
            } else {
                whisperView.setVisibility(View.GONE);
            }
        }

        // 5. Wallpaper Polarity Intelligence (light vs. dark wallpaper contrast)
        applyWallpaperPolarity(batteryPct);
    }

    public void applyTypographyAndRhythm(
            @NonNull View root,
            @Nullable EditText searchEditText,
            @Nullable View favoritesBar) {
        // Typography Mood
        String mood = prefs.getString(PREF_TYPOGRAPHY, "humanist");
        if (dateView != null) {
            if ("editorial".equals(mood)) {
                dateView.setTypeface(Typeface.SERIF, Typeface.NORMAL);
            } else if ("terminal".equals(mood)) {
                dateView.setTypeface(Typeface.MONOSPACE, Typeface.NORMAL);
            } else {
                dateView.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
            }
        }
        if (searchEditText != null) {
            if ("terminal".equals(mood)) {
                searchEditText.setTypeface(Typeface.MONOSPACE);
            } else {
                searchEditText.setTypeface(Typeface.DEFAULT);
            }
        }

        // Breathing Room (Ma) horizontal margin rhythm
        String breathing = prefs.getString(PREF_BREATHING, "airy");
        int edgeDp;
        if ("focused".equals(breathing)) {
            edgeDp = 12;
        } else if ("zen".equals(breathing)) {
            edgeDp = 22;
        } else {
            edgeDp = 16;
        }
        int edgePx = dp(edgeDp);
        applyHorizontalMargins(root.findViewById(R.id.livingGlassVessel), edgePx);
        applyHorizontalMargins(root.findViewById(R.id.widgetScroll), edgePx);
        applyHorizontalMargins(container, edgePx + dp(6));

        // Calm Dock: GPU single-pass saturation reduction on idle favorites (zero bitmap copy)
        if (favoritesBar != null) {
            boolean calmDock = prefs.getBoolean(PREF_CALM_DOCK, false);
            if (calmDock) {
                if (calmDockPaint == null) {
                    ColorMatrix cm = new ColorMatrix();
                    cm.setSaturation(0.14f);
                    calmDockPaint = new Paint();
                    calmDockPaint.setColorFilter(new ColorMatrixColorFilter(cm));
                }
                favoritesBar.setLayerType(View.LAYER_TYPE_HARDWARE, calmDockPaint);
                favoritesBar.setAlpha(isNightSofteningActive() ? 0.72f : 0.86f);
            } else {
                favoritesBar.setLayerType(View.LAYER_TYPE_NONE, null);
                favoritesBar.setAlpha(isNightSofteningActive() ? 0.85f : 1.0f);
            }
        }
    }

    public void setSearchActive(boolean active) {
        if (this.isSearchActive == active) {
            return;
        }
        this.isSearchActive = active;

        // Real Android 12+ SurfaceFlinger GPU blur behind the launcher window while searching in Apple Liquid Glass mode
        applyHardwareWindowBlur(active && LiquidGlassDrawable.isEnabled(prefs));

        // Softly drift & dissolve Zen Glance when searching; restore gently when idle
        if (container != null && prefs.getBoolean(PREF_ZEN_GLANCE, true)) {
            container.animate().cancel();
            if (active) {
                long dur = KineticMotion.duration(context, prefs, 140L);
                container.animate()
                        .alpha(0f)
                        .translationY(-dp(8))
                        .setDuration(dur)
                        .setInterpolator(EASE_OUT)
                        .withEndAction(() -> {
                            if (isSearchActive) {
                                container.setVisibility(View.INVISIBLE);
                            }
                        })
                        .start();
            } else {
                container.setVisibility(View.VISIBLE);
                float targetAlpha = isNightSofteningActive() ? 0.80f : 1.0f;
                long dur = KineticMotion.duration(context, prefs, 170L);
                container.animate()
                        .alpha(targetAlpha)
                        .translationY(0f)
                        .setDuration(dur)
                        .setInterpolator(EASE_OUT)
                        .start();
            }
        }

        // Quiet Focus Veil behind results sheet
        if (focusVeil != null) {
            focusVeil.animate().cancel();
            if (active) {
                focusVeil.setVisibility(View.VISIBLE);
                focusVeil.animate()
                        .alpha(1f)
                        .setDuration(KineticMotion.duration(context, prefs, 160L))
                        .setInterpolator(EASE_OUT)
                        .start();
            } else {
                focusVeil.animate()
                        .alpha(0f)
                        .setDuration(KineticMotion.duration(context, prefs, 150L))
                        .setInterpolator(EASE_OUT)
                        .withEndAction(() -> {
                            if (!isSearchActive) {
                                focusVeil.setVisibility(View.GONE);
                            }
                        })
                        .start();
            }
        }
    }

    /**
     * Applies one of the curated Artisan Material Palettes (Warm Paper, Obsidian Glass, Dusk Sand, Pure OLED)
     * when selected by the user; leaves KISS's native theme untouched when set to "default".
     */
    public void applyArtisanPalette(@NonNull View root, @Nullable EditText searchEditText) {
        if (LiquidGlassDrawable.isEnabled(prefs)) {
            applyAppleLiquidGlass(root, searchEditText);
            return;
        }
        String palette = prefs.getString(PREF_PALETTE, "default");
        if (palette == null || "default".equals(palette)) {
            return;
        }
        int pillBg;
        int hairline;
        int ink;
        int hintInk;
        int accent;
        switch (palette) {
            case "warm-paper":
                pillBg = 0xEEF5F4F0;
                hairline = 0x1A000000;
                ink = 0xFF1B1E23;
                hintInk = 0x8C1B1E23;
                accent = 0xFF3D6B5E;
                break;
            case "dusk-sand":
                pillBg = 0xDC171412;
                hairline = 0x1CEFE8DF;
                ink = 0xFFEFE8DF;
                hintInk = 0x8CEFE8DF;
                accent = 0xFFD99B66;
                break;
            case "pure-oled":
                pillBg = 0xEB0C0F14;
                hairline = 0x1EFFFFFF;
                ink = 0xFFEAEFF5;
                hintInk = 0x8CEAEFF5;
                accent = 0xFF8AB4F8;
                break;
            case "obsidian-glass":
            default:
                pillBg = 0xD611151B;
                hairline = 0x22FFFFFF;
                ink = 0xFFEDF1F7;
                hintInk = 0x8CEDF1F7;
                accent = 0xFF7FB2F0;
                break;
        }

        View vessel = root.findViewById(R.id.livingGlassVessel);
        if (vessel != null) {
            vessel.setBackground(makeGlassDrawable(pillBg, hairline, dp(26)));
            vessel.setClipToOutline(true);
        }
        if (whisperBanner != null) {
            whisperBanner.setBackground(makeGlassDrawable(pillBg, hairline, dp(20)));
            whisperBanner.setTextColor(ink);
        }
        if (searchEditText != null) {
            searchEditText.setTextColor(ink);
            searchEditText.setHintTextColor(hintInk);
        }
        TextView proactiveTitle = root.findViewById(R.id.proactiveTitle);
        if (proactiveTitle != null) {
            proactiveTitle.setTextColor(ink);
        }
        TextView proactiveAction = root.findViewById(R.id.proactiveAction);
        if (proactiveAction != null) {
            proactiveAction.setTextColor(accent);
        }
        TextView instantVal = root.findViewById(R.id.instantAnswerValue);
        if (instantVal != null) {
            instantVal.setTextColor(ink);
        }
        TextView instantAct = root.findViewById(R.id.instantAnswerAction);
        if (instantAct != null) {
            instantAct.setTextColor(accent);
        }
    }

    /**
     * Full Apple Liquid Glass (iOS 26 / visionOS) surface system:
     * adapts automatically to wallpaper polarity (Crystal Clear vs Smoked Obsidian Glass)
     * with directional 45° beveled specular rims and curved top-edge lens sheen.
     */
    private void applyAppleLiquidGlass(@NonNull View root, @Nullable EditText searchEditText) {
        boolean lightGlass = isLightWallpaper();
        int ambientTint = getWallpaperAmbientTint(lightGlass);
        int ink = LiquidGlassDrawable.getPrimaryInk(lightGlass);
        int hintInk = LiquidGlassDrawable.getHintInk(lightGlass);
        int accent = LiquidGlassDrawable.getAccentColor(lightGlass);

        glassMotionController.clearSurfaces();

        View vessel = root.findViewById(R.id.livingGlassVessel);
        if (vessel != null) {
            LiquidGlassDrawable vesselGlass = new LiquidGlassDrawable(
                    context, 28f, lightGlass, LiquidGlassDrawable.Variant.REGULAR, ambientTint);
            vessel.setBackground(vesselGlass);
            vessel.setClipToOutline(true);
            vessel.setElevation(dp(12));
            glassMotionController.registerSurface(vesselGlass);
            LiquidGlassDrawable.attachInteractiveTouch(vessel, vesselGlass);
        }

        View favBar = root.findViewById(R.id.externalFavoriteBar);
        if (favBar == null) {
            favBar = root.findViewById(R.id.embeddedFavoritesBar);
        }
        if (favBar != null) {
            LiquidGlassDrawable favGlass = new LiquidGlassDrawable(
                    context, 24f, lightGlass, LiquidGlassDrawable.Variant.CLEAR, ambientTint);
            favBar.setBackground(favGlass);
            favBar.setClipToOutline(true);
            favBar.setElevation(dp(8));
            glassMotionController.registerSurface(favGlass);
            LiquidGlassDrawable.attachInteractiveTouch(favBar, favGlass);
        }

        View minDock = root.findViewById(R.id.minimizedPreviewDock);
        if (minDock != null) {
            LiquidGlassDrawable minGlass = new LiquidGlassDrawable(
                    context, 18f, lightGlass, LiquidGlassDrawable.Variant.CLEAR, ambientTint);
            minDock.setBackground(minGlass);
            minDock.setClipToOutline(true);
            minGlass.bindToView(minDock);
            glassMotionController.registerSurface(minGlass);
        }

        View divider = root.findViewById(R.id.vesselDivider);
        if (divider != null) {
            divider.setBackgroundColor(lightGlass ? 0x22000000 : 0x26FFFFFF);
        }

        if (whisperBanner != null) {
            LiquidGlassDrawable whisperGlass = new LiquidGlassDrawable(
                    context, 20f, lightGlass, LiquidGlassDrawable.Variant.CLEAR, ambientTint);
            whisperBanner.setBackground(whisperGlass);
            whisperBanner.setTextColor(ink);
            whisperGlass.bindToView(whisperBanner);
            glassMotionController.registerSurface(whisperGlass);
        }

        final View finalVessel = vessel;
        final View finalFav = favBar;
        final View finalMin = minDock;
        WallpaperBackdropCache.ensureLoaded(context, () -> {
            if (finalVessel != null) finalVessel.invalidate();
            if (finalFav != null) finalFav.invalidate();
            if (finalMin != null) finalMin.invalidate();
            if (whisperBanner != null) whisperBanner.invalidate();
        });
        if (searchEditText != null) {
            searchEditText.setTextColor(ink);
            searchEditText.setHintTextColor(hintInk);
        }
        TextView proactiveTitle = root.findViewById(R.id.proactiveTitle);
        if (proactiveTitle != null) {
            proactiveTitle.setTextColor(ink);
        }
        TextView proactiveAction = root.findViewById(R.id.proactiveAction);
        if (proactiveAction != null) {
            proactiveAction.setTextColor(accent);
        }
        TextView instantVal = root.findViewById(R.id.instantAnswerValue);
        if (instantVal != null) {
            instantVal.setTextColor(ink);
        }
        TextView instantAct = root.findViewById(R.id.instantAnswerAction);
        if (instantAct != null) {
            instantAct.setTextColor(accent);
        }
    }

    private int getWallpaperAmbientTint(boolean lightGlass) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            try {
                WallpaperManager wm = WallpaperManager.getInstance(context);
                WallpaperColors colors = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
                if (colors != null) {
                    return colors.getPrimaryColor().toArgb();
                }
            } catch (RuntimeException ignored) {
            }
        }
        return lightGlass ? 0xFFEAF2FF : 0xFF2B3A55;
    }

    public void onResume() {
        glassMotionController.onResume();
    }

    private void applyHardwareWindowBlur(boolean blurOn) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return;
        }
        if (!(context instanceof android.app.Activity)) {
            return;
        }
        android.view.Window window = ((android.app.Activity) context).getWindow();
        if (window == null) {
            return;
        }
        try {
            int radius = blurOn ? LiquidGlassDrawable.getBlurRadiusPx() : 0;
            if (blurOn) {
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            } else {
                window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
            }
            window.setBackgroundBlurRadius(radius);
            android.view.WindowManager.LayoutParams attrs = window.getAttributes();
            if (attrs != null) {
                attrs.setBlurBehindRadius(radius);
                window.setAttributes(attrs);
            }
        } catch (RuntimeException ignored) {
        }
    }

    public void onPause() {
        applyHardwareWindowBlur(false);
        glassMotionController.onPause();
    }

    @NonNull
    private GradientDrawable makeGlassDrawable(int fillColor, int strokeColor, int cornerRadiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fillColor);
        d.setStroke(dp(1), strokeColor);
        d.setCornerRadius(cornerRadiusPx);
        return d;
    }

    public void showWhisper(@NonNull String message) {
        if (whisperBanner == null || message.trim().isEmpty()) {
            return;
        }
        handler.removeCallbacks(hideWhisperRunnable);
        whisperBanner.animate().cancel();
        whisperBanner.setText(message);
        whisperBanner.setAlpha(0f);
        whisperBanner.setTranslationY(dp(8));
        whisperBanner.setVisibility(View.VISIBLE);
        whisperBanner.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(160)
                .setInterpolator(EASE_OUT)
                .start();
        handler.postDelayed(hideWhisperRunnable, WHISPER_DURATION_MS);
    }

    public void tickHaptic(@Nullable View view) {
        if (view != null && prefs.getBoolean(PREF_HAPTICS, true)) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
    }

    public void confirmHaptic(@Nullable View view) {
        if (view != null && prefs.getBoolean(PREF_HAPTICS, true)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                view.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            } else {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            }
        }
    }

    public void destroy() {
        glassMotionController.onPause();
        glassMotionController.clearSurfaces();
        handler.removeCallbacksAndMessages(null);
    }

    @NonNull
    private String resolveSmartWhisper() {
        // 1. Pinned 1-line thought (.pin)
        String pinned = getPinnedThought(prefs);
        if (!pinned.isEmpty()) {
            return "◦ " + pinned;
        }

        // 2. Active playing media track
        MediaController controller = MediaProvider.getPrimaryController(context);
        if (controller != null) {
            PlaybackState state = controller.getPlaybackState();
            if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                MediaMetadata meta = controller.getMetadata();
                if (meta != null) {
                    String title = meta.getString(MediaMetadata.METADATA_KEY_TITLE);
                    String artist = meta.getString(MediaMetadata.METADATA_KEY_ARTIST);
                    if (title != null && !title.trim().isEmpty()) {
                        return (artist != null && !artist.trim().isEmpty())
                                ? "♪ " + title.trim() + " — " + artist.trim()
                                : "♪ " + title.trim();
                    }
                }
            }
        }

        // 3. Next scheduled alarm (zero permissions needed!)
        AlarmManager am = ContextCompat.getSystemService(context, AlarmManager.class);
        if (am != null) {
            AlarmManager.AlarmClockInfo nextAlarm = am.getNextAlarmClock();
            if (nextAlarm != null) {
                long triggerTime = nextAlarm.getTriggerTime();
                long deltaHours = (triggerTime - System.currentTimeMillis()) / (1000L * 60L * 60L);
                if (deltaHours >= 0 && deltaHours <= 18) {
                    SimpleDateFormat tf = new SimpleDateFormat("EEE HH:mm", Locale.getDefault());
                    return context.getString(R.string.mindful_next_alarm, tf.format(new Date(triggerTime)));
                }
            }
        }

        return "";
    }

    private int readBatteryPercent() {
        try {
            Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery == null) {
                return -1;
            }
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            return scale > 0 && level >= 0 ? Math.round((level * 100f) / scale) : -1;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private int getSunArcColor(int hour, int batteryPct) {
        if (batteryPct >= 0 && batteryPct <= 20) {
            return 0xD9F2A65A; // soft warm amber warning
        }
        if (hour >= 5 && hour < 10) {
            return 0xB8F4DFBA; // dawn warm ivory
        } else if (hour >= 10 && hour < 17) {
            return 0xA8E2ECF5; // crisp daylight silver
        } else if (hour >= 17 && hour < 21) {
            return 0xB8F0BA88; // golden-hour muted amber
        } else {
            return 0x998EA8C8; // quiet moonlight slate
        }
    }

    private void applyWallpaperPolarity(int batteryPct) {
        boolean lightWallpaper = isLightWallpaper();
        int primaryText = lightWallpaper ? 0xEB151920 : 0xF5FFFFFF;
        int secondaryText = lightWallpaper ? 0xB82A313D : 0xCCFFFFFF;
        int shadowColor = lightWallpaper ? 0x26FFFFFF : 0x55000000;

        if (dateView != null) {
            dateView.setTextColor(primaryText);
            dateView.setShadowLayer(4f, 0f, 1f, shadowColor);
        }
        if (whisperView != null) {
            whisperView.setTextColor(secondaryText);
            whisperView.setShadowLayer(3f, 0f, 1f, shadowColor);
        }
        if (batteryView != null) {
            if (batteryPct >= 0 && batteryPct <= 20) {
                batteryView.setTextColor(0xFFF2A65A);
            } else {
                batteryView.setTextColor(secondaryText);
            }
        }
    }

    private boolean isLightWallpaper() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O_MR1) {
            return false;
        }
        try {
            WallpaperManager wm = WallpaperManager.getInstance(context);
            WallpaperColors colors = wm.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
            if (colors == null) {
                return false;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                return (colors.getColorHints() & WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0;
            }
            Color primary = colors.getPrimaryColor();
            return ColorUtils.calculateLuminance(primary.toArgb()) > 0.65;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private boolean isNightSofteningActive() {
        if (!prefs.getBoolean(PREF_NIGHT_SOFTENING, true)) {
            return false;
        }
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return hour >= 22 || hour < 6;
    }

    private void openCalendar() {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setData(CalendarContract.CONTENT_URI.buildUpon().appendPath("time").build());
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException ignored) {
        }
    }

    private static void applyHorizontalMargins(@Nullable View view, int marginPx) {
        if (view == null) {
            return;
        }
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
            mlp.setMarginStart(marginPx);
            mlp.setMarginEnd(marginPx);
            mlp.leftMargin = marginPx;
            mlp.rightMargin = marginPx;
            view.setLayoutParams(mlp);
        }
    }

    private int dp(int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
