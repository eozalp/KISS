package fr.neamar.kiss.command;

import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.provider.Settings;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import fr.neamar.kiss.R;
import fr.neamar.kiss.utils.LockAccessibilityService;
import fr.neamar.kiss.utils.Log;

/**
 * Executes direct Android system nerves (flashlight, ringer, DND, auto-rotate, media mute/volume,
 * accessibility global actions, and deep LauncherApps app shortcuts).
 */
public final class SystemNerves {
    private static final String TAG = SystemNerves.class.getSimpleName();

    public static final String NERVE_TORCH = "TORCH";
    public static final String NERVE_SILENT = "RINGER_SILENT";
    public static final String NERVE_VIBRATE = "RINGER_VIBRATE";
    public static final String NERVE_NORMAL = "RINGER_NORMAL";
    public static final String NERVE_DND_TOGGLE = "DND_TOGGLE";
    public static final String NERVE_ROTATE_TOGGLE = "ROTATE_TOGGLE";
    public static final String NERVE_MUTE_MEDIA = "MUTE_MEDIA";
    public static final String NERVE_VOL_UP = "VOL_UP";
    public static final String NERVE_VOL_DOWN = "VOL_DOWN";
    public static final String NERVE_LOCK = "LOCK_SCREEN";
    public static final String NERVE_SCREENSHOT = "TAKE_SCREENSHOT";
    public static final String NERVE_NOTIF_SHADE = "OPEN_NOTIFICATIONS";
    public static final String NERVE_QUICK_SETTINGS = "OPEN_QUICK_SETTINGS";
    public static final String NERVE_RECENTS = "OPEN_RECENTS";
    public static final String NERVE_POWER_MENU = "POWER_MENU";
    public static final String NERVE_SPLIT_SCREEN = "SPLIT_SCREEN";

    private static volatile boolean torchOn = false;

    private SystemNerves() {
    }

    public static boolean executeNerve(@NonNull Context context, @NonNull String nerveId) {
        switch (nerveId) {
            case NERVE_TORCH:
                return toggleTorch(context);
            case NERVE_SILENT:
                return setRingerMode(context, AudioManager.RINGER_MODE_SILENT);
            case NERVE_VIBRATE:
                return setRingerMode(context, AudioManager.RINGER_MODE_VIBRATE);
            case NERVE_NORMAL:
                return setRingerMode(context, AudioManager.RINGER_MODE_NORMAL);
            case NERVE_DND_TOGGLE:
                return toggleDnd(context);
            case NERVE_ROTATE_TOGGLE:
                return toggleAutoRotate(context);
            case NERVE_MUTE_MEDIA:
                return toggleMediaMute(context);
            case NERVE_VOL_UP:
                return adjustMediaVolume(context, AudioManager.ADJUST_RAISE);
            case NERVE_VOL_DOWN:
                return adjustMediaVolume(context, AudioManager.ADJUST_LOWER);
            case NERVE_LOCK:
                return runAccessibilityAction(context, LockAccessibilityService.ACTION_LOCK);
            case NERVE_SCREENSHOT:
                return runAccessibilityAction(context, LockAccessibilityService.ACTION_SCREENSHOT);
            case NERVE_NOTIF_SHADE:
                return runAccessibilityAction(context, LockAccessibilityService.ACTION_NOTIFICATIONS);
            case NERVE_QUICK_SETTINGS:
                return runAccessibilityAction(context, LockAccessibilityService.ACTION_QUICK_SETTINGS);
            case NERVE_RECENTS:
                return runAccessibilityAction(context, LockAccessibilityService.ACTION_RECENTS);
            case NERVE_POWER_MENU:
                return runAccessibilityAction(context, LockAccessibilityService.ACTION_POWER_DIALOG);
            case NERVE_SPLIT_SCREEN:
                return runAccessibilityAction(context, LockAccessibilityService.ACTION_SPLIT_SCREEN);
            default:
                return false;
        }
    }

    public static boolean launchAppShortcut(@NonNull Context context, @NonNull String packageName, @NonNull String shortcutId) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) {
            return false;
        }
        LauncherApps launcherApps = ContextCompat.getSystemService(context, LauncherApps.class);
        if (launcherApps == null) {
            return false;
        }
        try {
            launcherApps.startShortcut(packageName, shortcutId, null, null, Process.myUserHandle());
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to launch shortcut " + packageName + "/" + shortcutId, e);
            Toast.makeText(context, R.string.application_not_found, Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    private static boolean toggleTorch(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return false;
        }
        CameraManager cm = ContextCompat.getSystemService(context, CameraManager.class);
        if (cm == null) {
            return false;
        }
        try {
            for (String cameraId : cm.getCameraIdList()) {
                CameraCharacteristics chars = cm.getCameraCharacteristics(cameraId);
                Boolean hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(hasFlash) && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    torchOn = !torchOn;
                    cm.setTorchMode(cameraId, torchOn);
                    Toast.makeText(context, torchOn ? R.string.nerve_torch_on : R.string.nerve_torch_off, Toast.LENGTH_SHORT).show();
                    return true;
                }
            }
        } catch (CameraAccessException | RuntimeException e) {
            Log.w(TAG, "Unable to toggle flashlight", e);
            Toast.makeText(context, R.string.nerve_torch_error, Toast.LENGTH_SHORT).show();
        }
        return false;
    }

    private static boolean setRingerMode(@NonNull Context context, int mode) {
        AudioManager am = ContextCompat.getSystemService(context, AudioManager.class);
        if (am == null) {
            return false;
        }
        if (mode == AudioManager.RINGER_MODE_SILENT && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            NotificationManager nm = ContextCompat.getSystemService(context, NotificationManager.class);
            if (nm != null && !nm.isNotificationPolicyAccessGranted()) {
                requestDndAccess(context);
                return false;
            }
        }
        try {
            am.setRingerMode(mode);
            int msg = mode == AudioManager.RINGER_MODE_SILENT ? R.string.nerve_ringer_silent
                    : (mode == AudioManager.RINGER_MODE_VIBRATE ? R.string.nerve_ringer_vibrate : R.string.nerve_ringer_normal);
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show();
            return true;
        } catch (SecurityException e) {
            Log.w(TAG, "Unable to set ringer mode", e);
            return false;
        }
    }

    private static boolean toggleDnd(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return false;
        }
        NotificationManager nm = ContextCompat.getSystemService(context, NotificationManager.class);
        if (nm == null) {
            return false;
        }
        if (!nm.isNotificationPolicyAccessGranted()) {
            requestDndAccess(context);
            return false;
        }
        boolean currentlyOn = nm.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL;
        int next = currentlyOn
                ? NotificationManager.INTERRUPTION_FILTER_ALL
                : NotificationManager.INTERRUPTION_FILTER_PRIORITY;
        nm.setInterruptionFilter(next);
        Toast.makeText(context, currentlyOn ? R.string.nerve_dnd_off : R.string.nerve_dnd_on, Toast.LENGTH_SHORT).show();
        return true;
    }

    private static void requestDndAccess(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return;
        }
        Intent perm = new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS);
        perm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(perm);
            Toast.makeText(context, R.string.nerve_dnd_permission, Toast.LENGTH_LONG).show();
        } catch (ActivityNotFoundException ignored) {
        }
    }

    private static boolean toggleAutoRotate(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
            Intent perm = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS);
            perm.setData(Uri.parse("package:" + context.getPackageName()));
            perm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(perm);
                Toast.makeText(context, R.string.nerve_write_settings_prompt, Toast.LENGTH_LONG).show();
            } catch (ActivityNotFoundException ignored) {
            }
            return false;
        }
        try {
            int current = Settings.System.getInt(context.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0);
            int next = current == 0 ? 1 : 0;
            Settings.System.putInt(context.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, next);
            Toast.makeText(context, next == 1 ? R.string.nerve_rotate_on : R.string.nerve_rotate_off, Toast.LENGTH_SHORT).show();
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to toggle auto-rotate", e);
            return false;
        }
    }

    private static boolean toggleMediaMute(@NonNull Context context) {
        AudioManager am = ContextCompat.getSystemService(context, AudioManager.class);
        if (am == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
        } else {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI);
        }
        return true;
    }

    private static boolean adjustMediaVolume(@NonNull Context context, int direction) {
        AudioManager am = ContextCompat.getSystemService(context, AudioManager.class);
        if (am == null) {
            return false;
        }
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
        return true;
    }

    private static boolean runAccessibilityAction(@NonNull Context context, @NonNull String action) {
        if (!LockAccessibilityService.isRunning()) {
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(intent);
                Toast.makeText(context, R.string.nerve_accessibility_prompt, Toast.LENGTH_LONG).show();
            } catch (ActivityNotFoundException ignored) {
            }
            return false;
        }
        Intent intent = new Intent(context, LockAccessibilityService.class);
        intent.setAction(action);
        context.startService(intent);
        return true;
    }
}
