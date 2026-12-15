package fr.neamar.kiss.ui;

import android.app.WallpaperManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Shader;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Loads and center-crops the live system wallpaper into a compact GPU-ready BitmapShader
 * so LiquidGlassDrawable's AGSL fragment shader can perform real pixel-locked optical
 * refraction, chromatic RGB dispersion, vibrancy, and frosted blur of the actual wallpaper.
 */
public final class WallpaperBackdropCache {
    private static final int MAX_BACKDROP_DIM = 720;
    private static final long CACHE_TTL_MS = 30_000L;

    public static final class Snapshot {
        @NonNull
        public final BitmapShader shader;
        public final float scaleX; // backdropPx / screenPx
        public final float scaleY;

        Snapshot(@NonNull BitmapShader shader, float scaleX, float scaleY) {
            this.shader = shader;
            this.scaleX = scaleX;
            this.scaleY = scaleY;
        }
    }

    @Nullable
    private static volatile Snapshot cached;
    private static volatile long cachedAtMs = 0L;
    private static final AtomicBoolean loading = new AtomicBoolean(false);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private WallpaperBackdropCache() {
    }

    @Nullable
    public static Snapshot getCached() {
        return cached;
    }

    public static void invalidate() {
        cached = null;
        cachedAtMs = 0L;
    }

    public static void ensureLoaded(@NonNull Context context, @Nullable Runnable onReady) {
        long now = System.currentTimeMillis();
        if (cached != null && (now - cachedAtMs) < CACHE_TTL_MS) {
            if (onReady != null) {
                onReady.run();
            }
            return;
        }
        if (!loading.compareAndSet(false, true)) {
            return;
        }
        final Context appCtx = context.getApplicationContext();
        new Thread(() -> {
            try {
                Snapshot snap = captureWallpaper(appCtx);
                if (snap != null) {
                    cached = snap;
                    cachedAtMs = System.currentTimeMillis();
                    if (onReady != null) {
                        MAIN.post(onReady);
                    }
                }
            } finally {
                loading.set(false);
            }
        }, "kiss-glass-backdrop").start();
    }

    @android.annotation.SuppressLint("MissingPermission")
    @Nullable
    private static Snapshot captureWallpaper(@NonNull Context context) {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            // Android 13+ restricts WallpaperManager.getDrawable(); hardware Window.setBackgroundBlurRadius handles live blur natively.
            return null;
        }
        try {
            WallpaperManager wm = WallpaperManager.getInstance(context);
            Drawable drawable = wm.getDrawable();
            if (drawable == null) {
                return null;
            }

            DisplayMetrics dm = context.getResources().getDisplayMetrics();
            int screenW = Math.max(1, dm.widthPixels);
            int screenH = Math.max(1, dm.heightPixels);

            float downscale = Math.min(1f, (float) MAX_BACKDROP_DIM / Math.max(screenW, screenH));
            int targetW = Math.max(64, Math.round(screenW * downscale));
            int targetH = Math.max(64, Math.round(screenH * downscale));

            Bitmap out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);

            if (drawable instanceof BitmapDrawable && ((BitmapDrawable) drawable).getBitmap() != null) {
                Bitmap src = ((BitmapDrawable) drawable).getBitmap();
                int srcW = src.getWidth();
                int srcH = src.getHeight();
                if (srcW > 0 && srcH > 0) {
                    // Center-crop wallpaper to match screen aspect ratio
                    float scale = Math.max((float) targetW / srcW, (float) targetH / srcH);
                    float drawW = srcW * scale;
                    float drawH = srcH * scale;
                    float dx = (targetW - drawW) * 0.5f;
                    float dy = (targetH - drawH) * 0.5f;
                    drawable.setBounds(
                            Math.round(dx), Math.round(dy),
                            Math.round(dx + drawW), Math.round(dy + drawH));
                    drawable.draw(canvas);
                }
            } else {
                drawable.setBounds(0, 0, targetW, targetH);
                drawable.draw(canvas);
            }

            BitmapShader shader = new BitmapShader(out, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            return new Snapshot(shader, (float) targetW / screenW, (float) targetH / screenH);
        } catch (OutOfMemoryError | RuntimeException ignored) {
            return null;
        }
    }
}
