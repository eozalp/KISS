package fr.neamar.kiss.ui;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;

import java.lang.ref.WeakReference;

/**
 * True Optical Apple Liquid Glass (iOS 26 / visionOS) GPU Material Engine:
 *
 * - On Android 13+ (API 33+) with live wallpaper backdrop:
 *   Real-time AGSL RuntimeShader sampling the pixel-locked live wallpaper behind the view,
 *   performing 9-tap frosted glass blur, Snell's-law curved-bezel optical refraction (bending
 *   the wallpaper around the rounded edges), RGB chromatic dispersion along the crystal rim,
 *   Apple Vibrancy saturation boost (+35%), gyroscopic tilt-driven specular caustics, and
 *   finger-tracking liquid illumination bloom.
 * - Graceful automatic fallback when wallpaper backdrop is unavailable or on Android 5–12.
 */
public final class LiquidGlassDrawable extends Drawable {
    public static final String PREF_APPLE_GLASS = "apple-glass-mode";

    public enum Variant {
        REGULAR,
        CLEAR
    }

    /**
     * Full Refractive AGSL Shader with live Wallpaper Backdrop (uBackdrop):
     * Pixel-locked frosted blur + Snell's-law bezel bending + RGB prism dispersion + vibrancy + specular + touch bloom.
     */
    private static final String LIQUID_GLASS_REFRACT_AGSL =
            "uniform shader uBackdrop;\n" +
            "uniform float2 uSize;\n" +
            "uniform float2 uViewOrigin;\n" +
            "uniform float2 uBackdropScale;\n" +
            "uniform float uRadius;\n" +
            "uniform float2 uLightDir;\n" +
            "uniform float2 uTouchPos;\n" +
            "uniform float uTouchGlow;\n" +
            "uniform float uLightMode;\n" +
            "uniform float uClearMode;\n" +
            "\n" +
            "float sdRoundRect(float2 p, float2 b, float r) {\n" +
            "    float2 q = abs(p) - b + float2(r);\n" +
            "    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;\n" +
            "}\n" +
            "\n" +
            "float3 sampleFrosted(float2 uv, float blurR) {\n" +
            "    float3 c = uBackdrop.eval(uv).rgb * 0.20;\n" +
            "    c += uBackdrop.eval(uv + float2( blurR,  0.0  )).rgb * 0.10;\n" +
            "    c += uBackdrop.eval(uv + float2(-blurR,  0.0  )).rgb * 0.10;\n" +
            "    c += uBackdrop.eval(uv + float2( 0.0,    blurR)).rgb * 0.10;\n" +
            "    c += uBackdrop.eval(uv + float2( 0.0,   -blurR)).rgb * 0.10;\n" +
            "    float d = blurR * 0.72;\n" +
            "    c += uBackdrop.eval(uv + float2( d,  d)).rgb * 0.10;\n" +
            "    c += uBackdrop.eval(uv + float2(-d,  d)).rgb * 0.10;\n" +
            "    c += uBackdrop.eval(uv + float2( d, -d)).rgb * 0.10;\n" +
            "    c += uBackdrop.eval(uv + float2(-d, -d)).rgb * 0.10;\n" +
            "    return c;\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 halfSize = uSize * 0.5;\n" +
            "    float2 p = fragCoord - halfSize;\n" +
            "    float r = min(uRadius, min(halfSize.x, halfSize.y));\n" +
            "    float d = sdRoundRect(p, halfSize, r);\n" +
            "    if (d > 0.5) {\n" +
            "        return half4(0.0);\n" +
            "    }\n" +
            "    float aa = clamp(0.5 - d, 0.0, 1.0);\n" +
            "\n" +
            "    // Outward normal on curved glass bevel via SDF gradient\n" +
            "    float eps = 1.5;\n" +
            "    float nx = sdRoundRect(p + float2(eps, 0.0), halfSize, r) - sdRoundRect(p - float2(eps, 0.0), halfSize, r);\n" +
            "    float ny = sdRoundRect(p + float2(0.0, eps), halfSize, r) - sdRoundRect(p - float2(0.0, eps), halfSize, r);\n" +
            "    float2 grad = float2(nx, ny);\n" +
            "    float2 n2 = grad / max(length(grad), 0.0001);\n" +
            "\n" +
            "    float edgeDist = max(-d, 0.0);\n" +
            "    float bevel = smoothstep(30.0, 0.0, edgeDist);\n" +
            "    float rimSharp = smoothstep(3.6, 0.5, edgeDist);\n" +
            "    float fresnel = pow(bevel, 2.0);\n" +
            "\n" +
            "    // Pixel-locked screen-space coordinate in wallpaper texture\n" +
            "    float2 baseUv = (uViewOrigin + fragCoord) * uBackdropScale;\n" +
            "\n" +
            "    // Snell's-law optical lens refraction: bend wallpaper inward around curved bezel\n" +
            "    float refractStrength = (uClearMode > 0.5 ? 20.0 : 16.0) * (bevel * bevel);\n" +
            "    float2 refractedUv = baseUv - n2 * (refractStrength * uBackdropScale);\n" +
            "\n" +
            "    // Frosted blur radius (softer in REGULAR vessel, clearer in CLEAR pills; sharpens at bevel edge)\n" +
            "    float blurPx = (uClearMode > 0.5 ? 6.5 : 13.0) * (1.0 - bevel * 0.55);\n" +
            "    float blurR = blurPx * uBackdropScale.x;\n" +
            "\n" +
            "    // RGB Chromatic Dispersion along the curved crystal rim\n" +
            "    float disp = bevel * 3.8 * uBackdropScale.x;\n" +
            "    float3 glassBg;\n" +
            "    if (bevel > 0.08) {\n" +
            "        float rCh = sampleFrosted(refractedUv + n2 * disp, blurR).r;\n" +
            "        float gCh = sampleFrosted(refractedUv, blurR).g;\n" +
            "        float bCh = sampleFrosted(refractedUv - n2 * disp, blurR).b;\n" +
            "        glassBg = float3(rCh, gCh, bCh);\n" +
            "    } else {\n" +
            "        glassBg = sampleFrosted(refractedUv, blurR);\n" +
            "    }\n" +
            "\n" +
            "    // Apple Vibrancy: boost color saturation so wallpaper glows through glass instead of turning muddy gray\n" +
            "    float luma = dot(glassBg, float3(0.299, 0.587, 0.114));\n" +
            "    glassBg = mix(float3(luma), glassBg, 1.36);\n" +
            "\n" +
            "    // Adaptive contrast veil (keeps text razor-sharp while preserving luminous wallpaper glow)\n" +
            "    if (uLightMode > 0.5) {\n" +
            "        glassBg = mix(glassBg, float3(0.97, 0.98, 1.0), uClearMode > 0.5 ? 0.34 : 0.48);\n" +
            "    } else {\n" +
            "        glassBg = mix(glassBg, float3(0.05, 0.07, 0.11), uClearMode > 0.5 ? 0.28 : 0.44);\n" +
            "    }\n" +
            "\n" +
            "    // Subtle curved top-dome optical sheen\n" +
            "    float vNorm = clamp(fragCoord.y / max(uSize.y, 1.0), 0.0, 1.0);\n" +
            "    float domeSheen = smoothstep(0.38, 0.0, vNorm) * (uLightMode > 0.5 ? 0.22 : 0.12);\n" +
            "    glassBg += float3(domeSheen);\n" +
            "\n" +
            "    // Gyroscopic tilt-driven directional specular caustics on curved rim\n" +
            "    float2 lDir = normalize(uLightDir);\n" +
            "    float specAlign = max(dot(-n2, lDir), 0.0);\n" +
            "    float counterAlign = max(dot(n2, lDir), 0.0);\n" +
            "    float primarySpec = pow(specAlign, 2.0) * rimSharp;\n" +
            "    float secondarySpec = pow(counterAlign, 2.6) * rimSharp * 0.45;\n" +
            "    glassBg += float3(1.0) * (primarySpec * 0.78 + secondarySpec * 0.42 + fresnel * 0.14);\n" +
            "\n" +
            "    // Finger-tracking radial liquid light bloom\n" +
            "    float touchDist = length(fragCoord - uTouchPos);\n" +
            "    float touchRadius = max(min(uSize.x, uSize.y) * 0.85, 95.0);\n" +
            "    float touchBloom = smoothstep(touchRadius, 0.0, touchDist) * uTouchGlow;\n" +
            "    glassBg += float3(0.95, 0.98, 1.0) * (touchBloom * 0.26);\n" +
            "\n" +
            "    // Crisp 1px outer contact edge\n" +
            "    float outerLine = smoothstep(1.3, 0.0, edgeDist) * 0.18;\n" +
            "    glassBg = mix(glassBg, float3(0.0), outerLine * (1.0 - primarySpec));\n" +
            "\n" +
            "    return half4(half3(clamp(glassBg, 0.0, 1.0)) * half(aa), half(aa));\n" +
            "}\n";

    /**
     * Fallback AGSL Shader when wallpaper bitmap is not yet available (no storage permission).
     */
    private static final String LIQUID_GLASS_FALLBACK_AGSL =
            "uniform float2 uSize;\n" +
            "uniform float uRadius;\n" +
            "uniform float2 uLightDir;\n" +
            "uniform float2 uTouchPos;\n" +
            "uniform float uTouchGlow;\n" +
            "uniform float4 uBaseColor;\n" +
            "uniform float4 uTintColor;\n" +
            "uniform float uLightMode;\n" +
            "uniform float uClearMode;\n" +
            "\n" +
            "float sdRoundRect(float2 p, float2 b, float r) {\n" +
            "    float2 q = abs(p) - b + float2(r);\n" +
            "    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;\n" +
            "}\n" +
            "\n" +
            "half4 main(float2 fragCoord) {\n" +
            "    float2 halfSize = uSize * 0.5;\n" +
            "    float2 p = fragCoord - halfSize;\n" +
            "    float r = min(uRadius, min(halfSize.x, halfSize.y));\n" +
            "    float d = sdRoundRect(p, halfSize, r);\n" +
            "    if (d > 0.5) return half4(0.0);\n" +
            "    float aa = clamp(0.5 - d, 0.0, 1.0);\n" +
            "    float eps = 1.5;\n" +
            "    float nx = sdRoundRect(p + float2(eps, 0.0), halfSize, r) - sdRoundRect(p - float2(eps, 0.0), halfSize, r);\n" +
            "    float ny = sdRoundRect(p + float2(0.0, eps), halfSize, r) - sdRoundRect(p - float2(0.0, eps), halfSize, r);\n" +
            "    float2 n2 = float2(nx, ny) / max(length(float2(nx, ny)), 0.0001);\n" +
            "    float edgeDist = max(-d, 0.0);\n" +
            "    float bevel = smoothstep(26.0, 0.0, edgeDist);\n" +
            "    float rimSharp = smoothstep(3.2, 0.35, edgeDist);\n" +
            "    float fresnel = pow(bevel, 2.0);\n" +
            "    float2 lDir = normalize(uLightDir);\n" +
            "    float specAlign = max(dot(-n2, lDir), 0.0);\n" +
            "    float counterAlign = max(dot(n2, lDir), 0.0);\n" +
            "    float primarySpec = pow(specAlign, 2.0) * rimSharp;\n" +
            "    float secondarySpec = pow(counterAlign, 2.6) * rimSharp * 0.55;\n" +
            "    float vNorm = clamp(fragCoord.y / max(uSize.y, 1.0), 0.0, 1.0);\n" +
            "    float domeSheen = smoothstep(0.32, 0.0, vNorm) * (uLightMode > 0.5 ? 0.28 : 0.16);\n" +
            "    float3 prism = float3(0.88 + 0.22 * n2.x, 0.96 + 0.10 * n2.y, 1.0 - 0.18 * n2.x);\n" +
            "    float touchDist = length(fragCoord - uTouchPos);\n" +
            "    float touchBloom = smoothstep(max(min(uSize.x, uSize.y) * 0.85, 95.0), 0.0, touchDist) * uTouchGlow;\n" +
            "    float3 rgb = mix(uBaseColor.rgb, uTintColor.rgb, 0.26) + float3(domeSheen);\n" +
            "    rgb = mix(rgb, prism, fresnel * (0.20 + 0.22 * specAlign));\n" +
            "    rgb += float3(1.0) * (primarySpec * 0.96 + secondarySpec * 0.52 + touchBloom * 0.32);\n" +
            "    float baseAlpha = uBaseColor.a * (uClearMode > 0.5 ? 0.68 : 1.0);\n" +
            "    float alpha = clamp(baseAlpha + fresnel * 0.22 + primarySpec * 0.58 + secondarySpec * 0.30 + touchBloom * 0.16, 0.0, 0.96) * aa;\n" +
            "    return half4(half3(clamp(rgb, 0.0, 1.0)) * half(alpha), half(alpha));\n" +
            "}\n";

    private final float cornerRadiusPx;
    private final float rimWidthPx;
    private final float outerHairlinePx;
    private final boolean lightGlass;
    private final Variant variant;
    @ColorInt
    private final int ambientTint;

    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint touchPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF boundsF = new RectF();
    private final RectF rimF = new RectF();
    private final RectF sheenF = new RectF();

    @Nullable
    private Object refractShader;  // RuntimeShader with uBackdrop (API 33+)
    @Nullable
    private Object fallbackShader; // RuntimeShader without uBackdrop (API 33+)
    private final Paint shaderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    @Nullable
    private WeakReference<View> boundViewRef;
    private final int[] screenLoc = new int[2];

    private float lightX = -0.65f;
    private float lightY = -0.75f;
    private float touchX = 0f;
    private float touchY = 0f;
    private float touchGlow = 0f;

    public LiquidGlassDrawable(
            @NonNull Context context,
            float cornerRadiusDp,
            boolean lightGlass,
            boolean compactPill) {
        this(context, cornerRadiusDp, lightGlass, compactPill ? Variant.CLEAR : Variant.REGULAR,
                lightGlass ? 0xFFEAF2FF : 0xFF2B3A55);
    }

    public LiquidGlassDrawable(
            @NonNull Context context,
            float cornerRadiusDp,
            boolean lightGlass,
            @NonNull Variant variant,
            @ColorInt int ambientTint) {
        float d = context.getResources().getDisplayMetrics().density;
        this.cornerRadiusPx = cornerRadiusDp * d;
        this.rimWidthPx = Math.max(1f, 1.35f * d);
        this.outerHairlinePx = Math.max(0.75f, 0.5f * d);
        this.lightGlass = lightGlass;
        this.variant = variant;
        this.ambientTint = ambientTint;

        this.rimPaint.setStyle(Paint.Style.STROKE);
        this.rimPaint.setStrokeWidth(rimWidthPx);

        this.outerPaint.setStyle(Paint.Style.STROKE);
        this.outerPaint.setStrokeWidth(outerHairlinePx);
        this.outerPaint.setColor(lightGlass ? 0x24000000 : 0x46000000);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            initAgslShaders();
        }
    }

    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    private void initAgslShaders() {
        try {
            this.refractShader = new RuntimeShader(LIQUID_GLASS_REFRACT_AGSL);
        } catch (RuntimeException ignored) {
            this.refractShader = null;
        }
        try {
            this.fallbackShader = new RuntimeShader(LIQUID_GLASS_FALLBACK_AGSL);
        } catch (RuntimeException ignored) {
            this.fallbackShader = null;
        }
    }

    /**
     * Binds this glass drawable to its host View so it can read exact screen coordinates
     * and pixel-lock the refracted wallpaper directly behind the view during morphing/scrolling.
     */
    public void bindToView(@NonNull View view) {
        this.boundViewRef = new WeakReference<>(view);
    }

    public static boolean isEnabled(@NonNull SharedPreferences prefs) {
        if (prefs.getBoolean(PREF_APPLE_GLASS, false)) {
            return true;
        }
        String palette = prefs.getString(ZenGlanceController.PREF_PALETTE, "obsidian-glass");
        return "apple-glass".equals(palette);
    }

    public void setLightDirection(float lx, float ly) {
        if (Math.abs(lx - lightX) < 0.015f && Math.abs(ly - lightY) < 0.015f) {
            return;
        }
        this.lightX = lx;
        this.lightY = ly;
        if (refractShader == null && fallbackShader == null && !boundsF.isEmpty()) {
            rebuildFallbackShaders();
        }
        invalidateSelf();
    }

    public void setTouchHighlight(float x, float y, float glow) {
        this.touchX = x;
        this.touchY = y;
        this.touchGlow = Math.max(0f, Math.min(1f, glow));
        invalidateSelf();
    }

    @SuppressLint("ClickableViewAccessibility")
    public static void attachInteractiveTouch(@NonNull View view, @NonNull LiquidGlassDrawable glass) {
        glass.bindToView(view);
        final ValueAnimator[] fadeAnim = new ValueAnimator[1];
        final float[] lastPos = new float[2];
        view.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
                if (fadeAnim[0] != null) {
                    fadeAnim[0].cancel();
                }
                lastPos[0] = event.getX();
                lastPos[1] = event.getY();
                glass.setTouchHighlight(lastPos[0], lastPos[1], 1f);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (fadeAnim[0] != null) {
                    fadeAnim[0].cancel();
                }
                ValueAnimator anim = ValueAnimator.ofFloat(1f, 0f);
                anim.setDuration(260L);
                anim.setInterpolator(new DecelerateInterpolator(2f));
                anim.addUpdateListener(a -> glass.setTouchHighlight(
                        lastPos[0], lastPos[1], (Float) a.getAnimatedValue()));
                anim.start();
                fadeAnim[0] = anim;
            }
            return false;
        });
    }

    @Override
    protected void onBoundsChange(@NonNull Rect bounds) {
        super.onBoundsChange(bounds);
        boundsF.set(bounds);
        if (boundsF.width() <= 0 || boundsF.height() <= 0) {
            return;
        }
        float inset = rimWidthPx * 0.5f + outerHairlinePx;
        rimF.set(boundsF.left + inset, boundsF.top + inset, boundsF.right - inset, boundsF.bottom - inset);
        sheenF.set(rimF.left, rimF.top, rimF.right, rimF.top + Math.min(boundsF.height() * 0.44f, cornerRadiusPx * 1.4f));

        if (refractShader == null && fallbackShader == null) {
            rebuildFallbackShaders();
        }
    }

    private void rebuildFallbackShaders() {
        boolean isClear = variant == Variant.CLEAR;
        float w = boundsF.width();
        float h = boundsF.height();
        if (w <= 0 || h <= 0) return;

        float x0 = rimF.left + (0.5f + lightX * 0.5f) * w;
        float y0 = rimF.top + (0.5f + lightY * 0.5f) * h;
        float x1 = rimF.right - (0.5f + lightX * 0.5f) * w;
        float y1 = rimF.bottom - (0.5f + lightY * 0.5f) * h;

        if (lightGlass) {
            bodyPaint.setShader(new LinearGradient(
                    0f, boundsF.top, 0f, boundsF.bottom,
                    new int[]{isClear ? 0x74FFFFFF : 0x8EFFFFFF, isClear ? 0x52F0F6FF : 0x6EEFF5FF, isClear ? 0x62E4ECF8 : 0x7CE4ECF8},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            sheenPaint.setShader(new LinearGradient(0f, sheenF.top, 0f, sheenF.bottom, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            rimPaint.setShader(new LinearGradient(x0, y0, x1, y1, new int[]{0xE6FFFFFF, 0x44FFFFFF, 0x99FFFFFF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        } else {
            bodyPaint.setShader(new LinearGradient(
                    0f, boundsF.top, 0f, boundsF.bottom,
                    new int[]{isClear ? 0x5E283344 : 0x821E2634, isClear ? 0x48171E2A : 0x72131924, isClear ? 0x580F141D : 0x840D121A},
                    new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
            sheenPaint.setShader(new LinearGradient(0f, sheenF.top, 0f, sheenF.bottom, isClear ? 0x3CFFFFFF : 0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            rimPaint.setShader(new LinearGradient(x0, y0, x1, y1, new int[]{0x9EFFFFFF, 0x1EFFFFFF, 0x4CFFFFFF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        }
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        if (boundsF.isEmpty()) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            WallpaperBackdropCache.Snapshot snap = WallpaperBackdropCache.getCached();
            if (snap != null && refractShader != null) {
                drawRefractiveAgsl(canvas, snap);
                return;
            }
            if (fallbackShader != null) {
                drawFallbackAgsl(canvas);
                return;
            }
        }

        float r = Math.min(cornerRadiusPx, Math.min(boundsF.width(), boundsF.height()) * 0.5f);
        canvas.drawRoundRect(boundsF, r, r, bodyPaint);

        int save = canvas.save();
        canvas.clipRect(boundsF.left, boundsF.top, boundsF.right, sheenF.bottom);
        canvas.drawRoundRect(rimF, Math.max(0f, r - rimWidthPx), Math.max(0f, r - rimWidthPx), sheenPaint);
        canvas.restoreToCount(save);

        if (touchGlow > 0.01f) {
            float rad = Math.max(Math.min(boundsF.width(), boundsF.height()) * 0.75f, 80f);
            int glowAlpha = Math.round(touchGlow * (lightGlass ? 90 : 68));
            touchPaint.setShader(new RadialGradient(
                    touchX, touchY, rad, Color.argb(glowAlpha, 255, 255, 255), 0x00FFFFFF, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(boundsF, r, r, touchPaint);
        }

        canvas.drawRoundRect(rimF, Math.max(0f, r - rimWidthPx), Math.max(0f, r - rimWidthPx), rimPaint);
        canvas.drawRoundRect(boundsF, r, r, outerPaint);
    }

    @android.annotation.SuppressLint("WrongThread")
    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    private void drawRefractiveAgsl(@NonNull Canvas canvas, @NonNull WallpaperBackdropCache.Snapshot snap) {
        RuntimeShader shader = (RuntimeShader) refractShader;
        if (shader == null) return;

        float originX = 0f;
        float originY = 0f;
        View host = boundViewRef != null ? boundViewRef.get() : null;
        if (host != null && android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            host.getLocationOnScreen(screenLoc);
            originX = screenLoc[0];
            originY = screenLoc[1];
        }

        shader.setInputShader("uBackdrop", snap.shader);
        shader.setFloatUniform("uSize", boundsF.width(), boundsF.height());
        shader.setFloatUniform("uViewOrigin", originX, originY);
        shader.setFloatUniform("uBackdropScale", snap.scaleX, snap.scaleY);
        shader.setFloatUniform("uRadius", cornerRadiusPx);
        shader.setFloatUniform("uLightDir", lightX, lightY);
        shader.setFloatUniform("uTouchPos", touchX, touchY);
        shader.setFloatUniform("uTouchGlow", touchGlow);
        shader.setFloatUniform("uLightMode", lightGlass ? 1.0f : 0.0f);
        shader.setFloatUniform("uClearMode", variant == Variant.CLEAR ? 1.0f : 0.0f);

        shaderPaint.setShader(shader);
        canvas.drawRect(boundsF, shaderPaint);
    }

    @RequiresApi(api = Build.VERSION_CODES.TIRAMISU)
    private void drawFallbackAgsl(@NonNull Canvas canvas) {
        RuntimeShader shader = (RuntimeShader) fallbackShader;
        if (shader == null) return;
        shader.setFloatUniform("uSize", boundsF.width(), boundsF.height());
        shader.setFloatUniform("uRadius", cornerRadiusPx);
        shader.setFloatUniform("uLightDir", lightX, lightY);
        shader.setFloatUniform("uTouchPos", touchX, touchY);
        shader.setFloatUniform("uTouchGlow", touchGlow);
        if (lightGlass) {
            shader.setFloatUniform("uBaseColor", 0.96f, 0.98f, 1.0f, 0.34f);
        } else {
            shader.setFloatUniform("uBaseColor", 0.14f, 0.18f, 0.26f, 0.30f);
        }
        shader.setFloatUniform("uTintColor",
                Color.red(ambientTint) / 255f,
                Color.green(ambientTint) / 255f,
                Color.blue(ambientTint) / 255f,
                1.0f);
        shader.setFloatUniform("uLightMode", lightGlass ? 1.0f : 0.0f);
        shader.setFloatUniform("uClearMode", variant == Variant.CLEAR ? 1.0f : 0.0f);

        shaderPaint.setShader(shader);
        canvas.drawRect(boundsF, shaderPaint);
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
        shaderPaint.setAlpha(alpha);
        bodyPaint.setAlpha(alpha);
        sheenPaint.setAlpha(alpha);
        rimPaint.setAlpha(alpha);
        outerPaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        shaderPaint.setColorFilter(colorFilter);
        bodyPaint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    public static int getAccentColor(boolean lightGlass) {
        return lightGlass ? Color.parseColor("#007AFF") : Color.parseColor("#64B5FF");
    }

    public static int getPrimaryInk(boolean lightGlass) {
        return lightGlass ? 0xFF0E1117 : 0xFFF7FAFF;
    }

    public static int getHintInk(boolean lightGlass) {
        return lightGlass ? 0x8C0E1117 : 0x96F7FAFF;
    }

    public static int getBlurRadiusPx() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? 72 : 0;
    }
}
