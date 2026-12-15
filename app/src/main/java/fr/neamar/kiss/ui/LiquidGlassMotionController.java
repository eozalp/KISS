package fr.neamar.kiss.ui;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.lang.ref.WeakReference;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Zero-background-drain gyroscopic specular lensing controller for Apple Liquid Glass.
 *
 * Registers TYPE_GRAVITY (fallback TYPE_ACCELEROMETER) ONLY while MainActivity is resumed,
 * Apple Glass is enabled, and Reduced Motion is off. Unregisters immediately on onPause().
 * Smoothly low-pass filters device tilt into a normalized light vector so the crystal
 * specular rim glides organically across every glass surface as you tilt the phone.
 */
public final class LiquidGlassMotionController implements SensorEventListener {
    private static final float SMOOTHING = 0.14f;

    private final Context context;
    private final SharedPreferences prefs;
    @Nullable
    private final SensorManager sensorManager;
    @Nullable
    private final Sensor gravitySensor;
    private final List<WeakReference<LiquidGlassDrawable>> surfaces = new CopyOnWriteArrayList<>();

    private boolean registered = false;
    private float smoothLx = -0.65f;
    private float smoothLy = -0.75f;

    public LiquidGlassMotionController(@NonNull Context context, @NonNull SharedPreferences prefs) {
        this.context = context.getApplicationContext();
        this.prefs = prefs;
        this.sensorManager = ContextCompat.getSystemService(this.context, SensorManager.class);
        Sensor s = sensorManager != null ? sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY) : null;
        if (s == null && sensorManager != null) {
            s = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        }
        this.gravitySensor = s;
    }

    public void registerSurface(@NonNull LiquidGlassDrawable drawable) {
        surfaces.add(new WeakReference<>(drawable));
        drawable.setLightDirection(smoothLx, smoothLy);
    }

    public void clearSurfaces() {
        surfaces.clear();
    }

    public void onResume() {
        if (registered || sensorManager == null || gravitySensor == null) {
            return;
        }
        if (!LiquidGlassDrawable.isEnabled(prefs) || isReducedMotionEnabled()) {
            return;
        }
        registered = sensorManager.registerListener(this, gravitySensor, SensorManager.SENSOR_DELAY_UI);
    }

    public void onPause() {
        if (registered && sensorManager != null) {
            sensorManager.unregisterListener(this);
            registered = false;
        }
    }

    private boolean isReducedMotionEnabled() {
        try {
            float scale = Settings.Global.getFloat(
                    context.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return scale == 0f;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.values == null || event.values.length < 2) {
            return;
        }
        // Normalize gravity vector (~9.8 m/s²) into gentle specular light shift around top-left
        float gx = Math.max(-1f, Math.min(1f, event.values[0] / 7.5f));
        float gy = Math.max(-1f, Math.min(1f, (event.values[1] - 4.5f) / 7.5f));

        float targetLx = Math.max(-1f, Math.min(1f, -0.55f + gx * 0.85f));
        float targetLy = Math.max(-1f, Math.min(1f, -0.68f + gy * 0.65f));

        smoothLx += (targetLx - smoothLx) * SMOOTHING;
        smoothLy += (targetLy - smoothLy) * SMOOTHING;

        Iterator<WeakReference<LiquidGlassDrawable>> it = surfaces.iterator();
        while (it.hasNext()) {
            WeakReference<LiquidGlassDrawable> ref = it.next();
            LiquidGlassDrawable d = ref.get();
            if (d == null) {
                surfaces.remove(ref);
                continue;
            }
            d.setLightDirection(smoothLx, smoothLy);
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }
}
