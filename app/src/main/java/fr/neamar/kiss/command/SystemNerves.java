package fr.neamar.kiss.command;

import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.LauncherApps;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Environment;
import android.os.Process;
import android.os.StatFs;
import android.provider.Settings;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Enumeration;
import java.util.Locale;

import fr.neamar.kiss.R;
import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.dataprovider.simpleprovider.MediaProvider;
import fr.neamar.kiss.utils.ClipboardUtils;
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
    public static final String NERVE_BATTERY_INFO = "BATTERY_INFO";
    public static final String NERVE_STORAGE_INFO = "STORAGE_INFO";
    public static final String NERVE_LOCAL_IP = "LOCAL_IP";
    public static final String NERVE_BRIGHT_LOW = "BRIGHT_LOW";
    public static final String NERVE_BRIGHT_HIGH = "BRIGHT_HIGH";
    public static final String NERVE_BRIGHT_AUTO = "BRIGHT_AUTO";
    public static final String NERVE_AWAKE_TOGGLE = "AWAKE_TOGGLE";
    public static final String NERVE_MEDIA_NEXT = "MEDIA_NEXT";
    public static final String NERVE_MEDIA_PREV = "MEDIA_PREV";
    public static final String NERVE_MEDIA_STOP = "MEDIA_STOP";
    public static final String NERVE_COPY_TIMESTAMP = "COPY_TIMESTAMP";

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
            case NERVE_BATTERY_INFO:
                return showBatteryTelemetry(context);
            case NERVE_STORAGE_INFO:
                return showStorageTelemetry(context);
            case NERVE_LOCAL_IP:
                return showAndCopyLocalIp(context);
            case NERVE_BRIGHT_LOW:
                return setBrightness(context, 38, false);
            case NERVE_BRIGHT_HIGH:
                return setBrightness(context, 255, false);
            case NERVE_BRIGHT_AUTO:
                return setBrightness(context, 128, true);
            case NERVE_AWAKE_TOGGLE:
                return toggleScreenAwakeTimeout(context);
            case NERVE_MEDIA_NEXT:
                return sendMediaTransport(context, 1);
            case NERVE_MEDIA_PREV:
                return sendMediaTransport(context, -1);
            case NERVE_MEDIA_STOP:
                return sendMediaTransport(context, 0);
            case NERVE_COPY_TIMESTAMP:
                return copyCurrentTimestamp(context);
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

    private static boolean showBatteryTelemetry(@NonNull Context context) {
        Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery == null) {
            return false;
        }
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int pct = scale > 0 ? Math.round((level * 100f) / scale) : level;
        int tempTenths = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        double tempC = tempTenths / 10.0;
        int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
        String state = context.getString(charging ? R.string.nerve_battery_charging : R.string.nerve_battery_discharging);
        Toast.makeText(context, context.getString(R.string.nerve_battery_toast, pct, state, tempC), Toast.LENGTH_LONG).show();
        return true;
    }

    private static boolean showStorageTelemetry(@NonNull Context context) {
        try {
            StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
            long avail = stat.getAvailableBytes();
            long total = stat.getTotalBytes();
            Toast.makeText(context, context.getString(
                    R.string.nerve_storage_toast,
                    FilesProvider.formatFileSize(avail),
                    FilesProvider.formatFileSize(total)), Toast.LENGTH_LONG).show();
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to read storage stats", e);
            return false;
        }
    }

    private static boolean showAndCopyLocalIp(@NonNull Context context) {
        String ip = findLocalIpv4();
        if (ip == null) {
            Toast.makeText(context, R.string.nerve_ip_none, Toast.LENGTH_SHORT).show();
            return false;
        }
        ClipboardUtils.setClipboard(context, ip);
        Toast.makeText(context, context.getString(R.string.nerve_ip_copied, ip), Toast.LENGTH_LONG).show();
        return true;
    }

    private static String findLocalIpv4() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Unable to read local IP", e);
        }
        return null;
    }

    private static boolean setBrightness(@NonNull Context context, int value, boolean auto) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
            requestWriteSettings(context);
            return false;
        }
        try {
            if (auto) {
                Settings.System.putInt(context.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC);
                Toast.makeText(context, R.string.nerve_bright_auto, Toast.LENGTH_SHORT).show();
            } else {
                Settings.System.putInt(context.getContentResolver(),
                        Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
                Settings.System.putInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, value);
                Toast.makeText(context, value < 100 ? R.string.nerve_bright_low : R.string.nerve_bright_high, Toast.LENGTH_SHORT).show();
            }
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to set brightness", e);
            return false;
        }
    }

    private static boolean toggleScreenAwakeTimeout(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
            requestWriteSettings(context);
            return false;
        }
        try {
            int current = Settings.System.getInt(context.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 60_000);
            int next = current >= 300_000 ? 60_000 : 600_000;
            Settings.System.putInt(context.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, next);
            Toast.makeText(context, next >= 300_000 ? R.string.nerve_awake_on : R.string.nerve_awake_off, Toast.LENGTH_SHORT).show();
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to toggle screen timeout", e);
            return false;
        }
    }

    private static void requestWriteSettings(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return;
        }
        Intent perm = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS);
        perm.setData(Uri.parse("package:" + context.getPackageName()));
        perm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(perm);
            Toast.makeText(context, R.string.nerve_write_settings_prompt, Toast.LENGTH_LONG).show();
        } catch (ActivityNotFoundException ignored) {
        }
    }

    private static boolean sendMediaTransport(@NonNull Context context, int action) {
        MediaController controller = MediaProvider.getPrimaryController(context);
        if (controller == null) {
            Toast.makeText(context, R.string.media_none_playing, Toast.LENGTH_SHORT).show();
            return false;
        }
        if (action > 0) {
            controller.getTransportControls().skipToNext();
        } else if (action < 0) {
            controller.getTransportControls().skipToPrevious();
        } else {
            controller.getTransportControls().pause();
        }
        return true;
    }

    private static boolean copyCurrentTimestamp(@NonNull Context context) {
        String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date());
        ClipboardUtils.setClipboard(context, ts);
        Toast.makeText(context, context.getString(R.string.nerve_timestamp_copied, ts), Toast.LENGTH_SHORT).show();
        return true;
    }
}
