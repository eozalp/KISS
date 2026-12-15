package fr.neamar.kiss.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * GPU-friendly, zero-allocation Apple Liquid Glass (iOS 26 / visionOS) surface drawable:
 * - Translucent refractive luminosity gradient body
 * - Curved top-edge specular lens sheen
 * - Directional 45° beveled crystal rim highlight (bright top-left, soft mid, subtle bottom-right)
 * - Ultra-fine outer ambient contact hairline for crisp separation on any wallpaper
 */
public final class LiquidGlassDrawable extends Drawable {
    public static final String PREF_APPLE_GLASS = "apple-glass-mode";

    private final float cornerRadiusPx;
    private final float rimWidthPx;
    private final float outerHairlinePx;
    private final boolean lightGlass;
    private final boolean compactPill;

    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF boundsF = new RectF();
    private final RectF rimF = new RectF();
    private final RectF sheenF = new RectF();

    public LiquidGlassDrawable(
            @NonNull Context context,
            float cornerRadiusDp,
            boolean lightGlass,
            boolean compactPill) {
        float d = context.getResources().getDisplayMetrics().density;
        this.cornerRadiusPx = cornerRadiusDp * d;
        this.rimWidthPx = Math.max(1f, 1.25f * d);
        this.outerHairlinePx = Math.max(0.75f, 0.5f * d);
        this.lightGlass = lightGlass;
        this.compactPill = compactPill;

        this.rimPaint.setStyle(Paint.Style.STROKE);
        this.rimPaint.setStrokeWidth(rimWidthPx);

        this.outerPaint.setStyle(Paint.Style.STROKE);
        this.outerPaint.setStrokeWidth(outerHairlinePx);
        this.outerPaint.setColor(lightGlass ? 0x22000000 : 0x40000000);
    }

    public static boolean isEnabled(@NonNull SharedPreferences prefs) {
        if (prefs.getBoolean(PREF_APPLE_GLASS, false)) {
            return true;
        }
        String palette = prefs.getString(ZenGlanceController.PREF_PALETTE, "obsidian-glass");
        return "apple-glass".equals(palette);
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        super.onBoundsChange(bounds);
        boundsF.set(bounds);
        float w = boundsF.width();
        float h = boundsF.height();
        if (w <= 0 || h <= 0) {
            return;
        }

        float inset = rimWidthPx * 0.5f + outerHairlinePx;
        rimF.set(boundsF.left + inset, boundsF.top + inset, boundsF.right - inset, boundsF.bottom - inset);
        sheenF.set(rimF.left, rimF.top, rimF.right, rimF.top + Math.min(h * 0.42f, cornerRadiusPx * 1.4f));

        if (lightGlass) {
            // Crystal Clear Liquid Glass (for light wallpapers)
            int bodyTop = compactPill ? 0x92FFFFFF : 0x86FFFFFF;
            int bodyMid = compactPill ? 0x6EF4F8FF : 0x62EFF5FF;
            int bodyBot = compactPill ? 0x7AEAF0FA : 0x72E6EDF8;
            bodyPaint.setShader(new LinearGradient(
                    0f, boundsF.top, 0f, boundsF.bottom,
                    new int[]{bodyTop, bodyMid, bodyBot},
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));

            sheenPaint.setShader(new LinearGradient(
                    0f, sheenF.top, 0f, sheenF.bottom,
                    0x5EFFFFFF, 0x00FFFFFF,
                    Shader.TileMode.CLAMP));

            rimPaint.setShader(new LinearGradient(
                    rimF.left, rimF.top, rimF.right, rimF.bottom,
                    new int[]{0xD8FFFFFF, 0x44FFFFFF, 0x88FFFFFF},
                    new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP));
        } else {
            // Smoked Obsidian Liquid Glass (for dark wallpapers / dark modals)
            int bodyTop = compactPill ? 0x7A2A3342 : 0x8C1E2532;
            int bodyMid = compactPill ? 0x6419202C : 0x7E141A24;
            int bodyBot = compactPill ? 0x7410151E : 0x900E131B;
            bodyPaint.setShader(new LinearGradient(
                    0f, boundsF.top, 0f, boundsF.bottom,
                    new int[]{bodyTop, bodyMid, bodyBot},
                    new float[]{0f, 0.48f, 1f},
                    Shader.TileMode.CLAMP));

            sheenPaint.setShader(new LinearGradient(
                    0f, sheenF.top, 0f, sheenF.bottom,
                    compactPill ? 0x36FFFFFF : 0x2CFFFFFF, 0x00FFFFFF,
                    Shader.TileMode.CLAMP));

            rimPaint.setShader(new LinearGradient(
                    rimF.left, rimF.top, rimF.right, rimF.bottom,
                    new int[]{0x88FFFFFF, 0x1AFFFFFF, 0x42FFFFFF},
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP));
        }
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (boundsF.isEmpty()) {
            return;
        }
        float r = Math.min(cornerRadiusPx, Math.min(boundsF.width(), boundsF.height()) * 0.5f);

        // 1. Refractive translucent body
        canvas.drawRoundRect(boundsF, r, r, bodyPaint);

        // 2. Curved top-edge specular sheen
        int save = canvas.save();
        canvas.clipRect(boundsF.left, boundsF.top, boundsF.right, sheenF.bottom);
        canvas.drawRoundRect(rimF, Math.max(0f, r - rimWidthPx), Math.max(0f, r - rimWidthPx), sheenPaint);
        canvas.restoreToCount(save);

        // 3. Directional 45° beveled crystal specular rim
        canvas.drawRoundRect(rimF, Math.max(0f, r - rimWidthPx), Math.max(0f, r - rimWidthPx), rimPaint);

        // 4. Subtle outer ambient hairline for crisp edge lift
        canvas.drawRoundRect(boundsF, r, r, outerPaint);
    }

    @Override
    public void getOutline(@NonNull Outline outline) {
        Rect b = getBounds();
        if (!b.isEmpty()) {
            float r = Math.min(cornerRadiusPx, Math.min(b.width(), b.height()) * 0.5f);
            outline.setRoundRect(b, r);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        bodyPaint.setAlpha(alpha);
        sheenPaint.setAlpha(alpha);
        rimPaint.setAlpha(alpha);
        outerPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        bodyPaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    /**
     * Convenience helper for Apple Glass accent tint.
     */
    public static int getAccentColor(boolean lightGlass) {
        return lightGlass ? Color.parseColor("#007AFF") : Color.parseColor("#64B5FF");
    }

    public static int getPrimaryInk(boolean lightGlass) {
        return lightGlass ? 0xFF11141A : 0xFFF5F8FC;
    }

    public static int getHintInk(boolean lightGlass) {
        return lightGlass ? 0x8A11141A : 0x92F5F8FC;
    }

    public static int getBlurRadiusPx() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? 58 : 0;
    }
}
