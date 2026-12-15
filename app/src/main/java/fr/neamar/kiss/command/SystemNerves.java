package fr.neamar.kiss.command;

import android.app.ActivityManager;
import android.app.NotificationManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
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
import android.os.SystemClock;
import android.provider.AlarmClock;
import android.provider.MediaStore;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Enumeration;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import fr.neamar.kiss.R;
import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.dataprovider.simpleprovider.MediaProvider;
import fr.neamar.kiss.ui.QuickLookSheet;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.LockAccessibilityService;
import fr.neamar.kiss.utils.Log;

/**
 * Executes direct Android system nerves (flashlight, ringer, DND, auto-rotate, media mute/volume,
 * floating system panels, live telemetry, parameterized brightness/volume/timers, TTS, clipboard wipe,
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

    // v3.1.0 Expanded Device Nerves
    public static final String NERVE_WIFI_PANEL = "WIFI_PANEL";
    public static final String NERVE_VOL_PANEL = "VOL_PANEL";
    public static final String NERVE_BT_SETTINGS = "BT_SETTINGS";
    public static final String NERVE_NFC_PANEL = "NFC_PANEL";
    public static final String NERVE_HOTSPOT = "HOTSPOT";
    public static final String NERVE_VPN = "VPN";
    public static final String NERVE_CAST = "CAST";
    public static final String NERVE_AIRPLANE = "AIRPLANE";
    public static final String NERVE_NIGHT_LIGHT = "NIGHT_LIGHT";
    public static final String NERVE_RAM_INFO = "RAM_INFO";
    public static final String NERVE_DEVICE_VITALS = "DEVICE_VITALS";
    public static final String NERVE_BRIGHT_PCT = "BRIGHT_PCT";
    public static final String NERVE_VOL_PCT = "VOL_PCT";
    public static final String NERVE_QUICK_TIMER = "QUICK_TIMER";
    public static final String NERVE_CLEAR_CLIPBOARD = "CLEAR_CLIPBOARD";
    public static final String NERVE_READ_CLIPBOARD = "READ_CLIPBOARD";
    public static final String NERVE_CAMERA = "CAMERA";
    public static final String NERVE_VIDEO_CAM = "VIDEO_CAM";
    public static final String NERVE_LIVE_PULSE = "LIVE_PULSE";

    private static volatile boolean torchOn = false;
    @Nullable
    private static TextToSpeech activeTts;

    private SystemNerves() {
    }

    public static boolean executeNerve(@NonNull Context context, @NonNull String nerveId) {
        return executeNerve(context, nerveId, null);
    }

    public static boolean executeNerve(@NonNull Context context, @NonNull String nerveId, @Nullable String arg) {
        if (nerveId.startsWith("CHAIN:")) {
            return executeCommandChain(context, nerveId.substring(6)) > 0;
        }
        String cleanArg = arg == null ? "" : arg.trim();
        switch (nerveId) {
            case NERVE_TORCH:
                return toggleTorch(context, cleanArg);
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
            case NERVE_BRIGHT_PCT:
                return setBrightnessPercent(context, cleanArg);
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
            case NERVE_WIFI_PANEL:
                return openSettingsPanel(context,
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? Settings.Panel.ACTION_INTERNET_CONNECTIVITY : null,
                        Settings.ACTION_WIFI_SETTINGS);
            case NERVE_VOL_PANEL:
                return openSettingsPanel(context,
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? Settings.Panel.ACTION_VOLUME : null,
                        Settings.ACTION_SOUND_SETTINGS);
            case NERVE_BT_SETTINGS:
                return openSettingsAction(context, Settings.ACTION_BLUETOOTH_SETTINGS);
            case NERVE_NFC_PANEL:
                return openSettingsPanel(context,
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? Settings.Panel.ACTION_NFC : null,
                        Settings.ACTION_NFC_SETTINGS);
            case NERVE_HOTSPOT:
                return openHotspotSettings(context);
            case NERVE_VPN:
                return openSettingsAction(context, Settings.ACTION_VPN_SETTINGS);
            case NERVE_CAST:
                return openSettingsAction(context, Settings.ACTION_CAST_SETTINGS);
            case NERVE_AIRPLANE:
                return openSettingsAction(context, Settings.ACTION_AIRPLANE_MODE_SETTINGS);
            case NERVE_NIGHT_LIGHT:
                return openSettingsAction(context,
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                                ? Settings.ACTION_NIGHT_DISPLAY_SETTINGS
                                : Settings.ACTION_DISPLAY_SETTINGS);
            case NERVE_RAM_INFO:
                return showRamTelemetry(context);
            case NERVE_DEVICE_VITALS:
                return showDeviceVitalsSheet(context);
            case NERVE_VOL_PCT:
                return setMediaVolumePercent(context, cleanArg);
            case NERVE_QUICK_TIMER:
                return startQuickTimer(context, cleanArg);
            case NERVE_CLEAR_CLIPBOARD:
                return clearClipboard(context);
            case NERVE_READ_CLIPBOARD:
                return readClipboardAloud(context);
            case NERVE_CAMERA:
                return openCamera(context, false);
            case NERVE_VIDEO_CAM:
                return openCamera(context, true);
            case NERVE_LIVE_PULSE:
                return showLiveDevicePulse(context);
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

    private static boolean toggleTorch(@NonNull Context context, @NonNull String arg) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            return false;
        }
        CameraManager cm = ContextCompat.getSystemService(context, CameraManager.class);
        if (cm == null) {
            return false;
        }
        Integer requestedLevel = parseIntOrNull(arg);
        try {
            for (String cameraId : cm.getCameraIdList()) {
                CameraCharacteristics chars = cm.getCameraCharacteristics(cameraId);
                Boolean hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                Integer facing = chars.get(CameraCharacteristics.LENS_FACING);
                if (Boolean.TRUE.equals(hasFlash) && facing != null && facing == CameraCharacteristics.LENS_FACING_BACK) {
                    if (requestedLevel != null && requestedLevel <= 0) {
                        torchOn = false;
                        cm.setTorchMode(cameraId, false);
                        Toast.makeText(context, R.string.nerve_torch_off, Toast.LENGTH_SHORT).show();
                        return true;
                    }
                    if (requestedLevel != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        Integer maxLevel = chars.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL);
                        if (maxLevel != null && maxLevel > 1) {
                            int clamped = Math.max(1, Math.min(5, requestedLevel));
                            int scaled = Math.max(1, Math.min(maxLevel, Math.round((clamped / 5f) * maxLevel)));
                            cm.turnOnTorchWithStrengthLevel(cameraId, scaled);
                            torchOn = true;
                            Toast.makeText(context, context.getString(R.string.nerve_torch_level_toast, clamped), Toast.LENGTH_SHORT).show();
                            return true;
                        }
                    }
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
            requestWriteSettings(context);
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

    private static boolean setMediaVolumePercent(@NonNull Context context, @NonNull String arg) {
        Integer pct = parseIntOrNull(arg);
        if (pct == null) {
            return openSettingsPanel(context,
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ? Settings.Panel.ACTION_VOLUME : null,
                    Settings.ACTION_SOUND_SETTINGS);
        }
        AudioManager am = ContextCompat.getSystemService(context, AudioManager.class);
        if (am == null) {
            return false;
        }
        int clamped = Math.max(0, Math.min(100, pct));
        int max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        int target = Math.round((clamped / 100f) * max);
        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI);
        Toast.makeText(context, context.getString(R.string.nerve_vol_pct_toast, clamped), Toast.LENGTH_SHORT).show();
        return true;
    }

    private static boolean setBrightnessPercent(@NonNull Context context, @NonNull String arg) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
            requestWriteSettings(context);
            return false;
        }
        Integer parsed = parseIntOrNull(arg);
        int pct = parsed == null ? 50 : Math.max(1, Math.min(100, parsed));
        int raw = Math.max(2, Math.min(255, Math.round((pct / 100f) * 255f)));
        try {
            Settings.System.putInt(context.getContentResolver(),
                    Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL);
            Settings.System.putInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, raw);
            Toast.makeText(context, context.getString(R.string.nerve_bright_pct_toast, pct), Toast.LENGTH_SHORT).show();
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to set brightness percent", e);
            return false;
        }
    }

    private static boolean startQuickTimer(@NonNull Context context, @NonNull String arg) {
        Integer mins = parseIntOrNull(arg);
        Intent intent = new Intent(AlarmClock.ACTION_SET_TIMER);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        if (mins != null && mins > 0) {
            intent.putExtra(AlarmClock.EXTRA_LENGTH, mins * 60);
            intent.putExtra(AlarmClock.EXTRA_SKIP_UI, true);
            intent.putExtra(AlarmClock.EXTRA_MESSAGE, context.getString(R.string.nerve_timer_label, mins));
        }
        try {
            context.startActivity(intent);
            if (mins != null && mins > 0) {
                Toast.makeText(context, context.getString(R.string.nerve_timer_started, mins), Toast.LENGTH_SHORT).show();
            }
            return true;
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.application_not_found, Toast.LENGTH_SHORT).show();
            return false;
        }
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

    private static boolean openSettingsPanel(@NonNull Context context, @Nullable String panelAction, @NonNull String fallbackAction) {
        if (panelAction != null) {
            Intent panel = new Intent(panelAction);
            panel.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(panel);
                return true;
            } catch (ActivityNotFoundException ignored) {
            }
        }
        return openSettingsAction(context, fallbackAction);
    }

    private static boolean openSettingsAction(@NonNull Context context, @NonNull String action) {
        Intent intent = new Intent(action);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.application_not_found, Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    private static boolean openHotspotSettings(@NonNull Context context) {
        Intent tether = new Intent(Intent.ACTION_MAIN);
        tether.setClassName("com.android.settings", "com.android.settings.TetherSettings");
        tether.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(tether);
            return true;
        } catch (ActivityNotFoundException | SecurityException ignored) {
        }
        return openSettingsAction(context, Settings.ACTION_WIRELESS_SETTINGS);
    }

    private static boolean openCamera(@NonNull Context context, boolean video) {
        Intent intent = new Intent(video
                ? MediaStore.INTENT_ACTION_VIDEO_CAMERA
                : MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.application_not_found, Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    private static boolean clearClipboard(@NonNull Context context) {
        ClipboardManager cm = ContextCompat.getSystemService(context, ClipboardManager.class);
        if (cm == null) {
            return false;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                cm.clearPrimaryClip();
            } else {
                cm.setPrimaryClip(ClipData.newPlainText("", ""));
            }
            Toast.makeText(context, R.string.nerve_clipboard_cleared, Toast.LENGTH_SHORT).show();
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to clear clipboard", e);
            return false;
        }
    }

    private static boolean readClipboardAloud(@NonNull Context context) {
        String text = ClipboardUtils.getClipboardText(context);
        if (text == null || text.trim().isEmpty()) {
            Toast.makeText(context, R.string.qr_empty_clipboard, Toast.LENGTH_SHORT).show();
            return false;
        }
        final String toSpeak = text.trim().length() > 1200 ? text.trim().substring(0, 1200) : text.trim();
        shutdownActiveTts();
        Context appCtx = context.getApplicationContext();
        final TextToSpeech[] holder = new TextToSpeech[1];
        holder[0] = new TextToSpeech(appCtx, status -> {
            TextToSpeech tts = holder[0];
            if (tts == null) {
                return;
            }
            if (status == TextToSpeech.SUCCESS) {
                tts.setLanguage(Locale.getDefault());
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override
                    public void onStart(String utteranceId) {
                    }

                    @Override
                    public void onDone(String utteranceId) {
                        shutdownActiveTts();
                    }

                    @Override
                    public void onError(String utteranceId) {
                        shutdownActiveTts();
                    }
                });
                tts.speak(toSpeak, TextToSpeech.QUEUE_FLUSH, null, "kiss_clip_read");
            } else {
                shutdownActiveTts();
            }
        });
        activeTts = holder[0];
        Toast.makeText(context, R.string.nerve_reading_clipboard, Toast.LENGTH_SHORT).show();
        return true;
    }

    private static synchronized void shutdownActiveTts() {
        if (activeTts != null) {
            try {
                activeTts.stop();
                activeTts.shutdown();
            } catch (RuntimeException ignored) {
            }
            activeTts = null;
        }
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

    private static boolean showRamTelemetry(@NonNull Context context) {
        ActivityManager am = ContextCompat.getSystemService(context, ActivityManager.class);
        if (am == null) {
            return false;
        }
        ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        String uptime = formatUptime(SystemClock.elapsedRealtime());
        Toast.makeText(context, context.getString(
                R.string.nerve_ram_toast,
                FilesProvider.formatFileSize(mi.availMem),
                FilesProvider.formatFileSize(mi.totalMem),
                uptime), Toast.LENGTH_LONG).show();
        return true;
    }

    private static boolean showDeviceVitalsSheet(@NonNull Context context) {
        StringBuilder sb = new StringBuilder();
        Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) {
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int pct = scale > 0 ? Math.round((level * 100f) / scale) : level;
            double tempC = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0;
            int mv = battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
            int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
            String state = context.getString(charging ? R.string.nerve_battery_charging : R.string.nerve_battery_discharging);
            sb.append("Battery: ").append(pct).append("% (").append(state).append(")\n");
            sb.append("Thermal: ").append(String.format(Locale.US, "%.1f°C · %.2fV", tempC, mv / 1000.0)).append("\n\n");
        }

        ActivityManager am = ContextCompat.getSystemService(context, ActivityManager.class);
        if (am != null) {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            sb.append("Memory (RAM): ")
                    .append(FilesProvider.formatFileSize(mi.availMem))
                    .append(" free / ")
                    .append(FilesProvider.formatFileSize(mi.totalMem))
                    .append("\n");
        }

        try {
            StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
            sb.append("Storage: ")
                    .append(FilesProvider.formatFileSize(stat.getAvailableBytes()))
                    .append(" free / ")
                    .append(FilesProvider.formatFileSize(stat.getTotalBytes()))
                    .append("\n\n");
        } catch (RuntimeException ignored) {
        }

        String ip = findLocalIpv4();
        sb.append("Local IP: ").append(ip != null ? ip : "Offline").append("\n");
        sb.append("Uptime: ").append(formatUptime(SystemClock.elapsedRealtime())).append("\n");
        sb.append("Device: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
        sb.append("Android: ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")");

        QuickLookSheet.showTextPeek(
                context,
                context.getString(R.string.nerve_vitals),
                sb.toString(),
                null);
        return true;
    }

    @NonNull
    private static String formatUptime(long elapsedMs) {
        long days = TimeUnit.MILLISECONDS.toDays(elapsedMs);
        long hours = TimeUnit.MILLISECONDS.toHours(elapsedMs) % 24;
        long mins = TimeUnit.MILLISECONDS.toMinutes(elapsedMs) % 60;
        if (days > 0) {
            return String.format(Locale.US, "%dd %dh %dm", days, hours, mins);
        }
        return String.format(Locale.US, "%dh %dm", hours, mins);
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

    /**
     * Zero-polling live OS state mirror for .d row subtitles.
     */
    @Nullable
    public static String getLiveSubtitle(@NonNull Context context, @NonNull String nerveId) {
        switch (nerveId) {
            case NERVE_BATTERY_INFO: {
                Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (battery == null) return null;
                int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int pct = scale > 0 ? Math.round((level * 100f) / scale) : level;
                double tempC = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10.0;
                int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
                String state = context.getString(charging ? R.string.nerve_battery_charging : R.string.nerve_battery_discharging);
                return String.format(Locale.US, "%d%% · %s · %.1f°C", pct, state, tempC);
            }
            case NERVE_STORAGE_INFO: {
                try {
                    StatFs stat = new StatFs(Environment.getDataDirectory().getPath());
                    return FilesProvider.formatFileSize(stat.getAvailableBytes())
                            + " free / " + FilesProvider.formatFileSize(stat.getTotalBytes());
                } catch (RuntimeException ignored) {
                    return null;
                }
            }
            case NERVE_RAM_INFO: {
                ActivityManager am = ContextCompat.getSystemService(context, ActivityManager.class);
                if (am == null) return null;
                ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                return FilesProvider.formatFileSize(mi.availMem) + " free / "
                        + FilesProvider.formatFileSize(mi.totalMem) + " · Up "
                        + formatUptime(SystemClock.elapsedRealtime());
            }
            case NERVE_LOCAL_IP: {
                String ip = findLocalIpv4();
                return ip != null ? ("LAN IP: " + ip + " (tap to copy)") : context.getString(R.string.nerve_ip_none);
            }
            case NERVE_ROTATE_TOGGLE: {
                int rot = Settings.System.getInt(context.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0);
                return rot == 1 ? "Currently: Auto-Rotate ON" : "Currently: Auto-Rotate OFF";
            }
            case NERVE_DND_TOGGLE: {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    NotificationManager nm = ContextCompat.getSystemService(context, NotificationManager.class);
                    if (nm != null) {
                        boolean on = nm.getCurrentInterruptionFilter() != NotificationManager.INTERRUPTION_FILTER_ALL;
                        return on ? "Currently: Do Not Disturb ON" : "Currently: OFF";
                    }
                }
                return null;
            }
            case NERVE_AWAKE_TOGGLE: {
                int ms = Settings.System.getInt(context.getContentResolver(), Settings.System.SCREEN_OFF_TIMEOUT, 60_000);
                return "Screen timeout: " + (ms / 1000) + "s";
            }
            case NERVE_SILENT:
            case NERVE_VIBRATE:
            case NERVE_NORMAL: {
                AudioManager am = ContextCompat.getSystemService(context, AudioManager.class);
                if (am == null) return null;
                int mode = am.getRingerMode();
                String active = mode == AudioManager.RINGER_MODE_SILENT ? "Silent"
                        : (mode == AudioManager.RINGER_MODE_VIBRATE ? "Vibrate" : "Ring");
                return "Active ringer: " + active;
            }
            default:
                return null;
        }
    }

    /**
     * On-demand frosted Live Device Pulse (.d.now) — zero background polling.
     */
    private static boolean showLiveDevicePulse(@NonNull Context context) {
        StringBuilder sb = new StringBuilder();

        // 1. Now Playing Media
        if (fr.neamar.kiss.notification.NotificationListener.isNotificationAccessEnabled(context)) {
            MediaController controller = MediaProvider.getPrimaryController(context);
            if (controller != null && controller.getMetadata() != null) {
                String title = controller.getMetadata().getString(android.media.MediaMetadata.METADATA_KEY_TITLE);
                String artist = controller.getMetadata().getString(android.media.MediaMetadata.METADATA_KEY_ARTIST);
                if (title != null && !title.trim().isEmpty()) {
                    sb.append("Now Playing: ").append(title.trim());
                    if (artist != null && !artist.trim().isEmpty()) {
                        sb.append(" — ").append(artist.trim());
                    }
                    sb.append("\n");
                }
            }
            int activeNotifs = fr.neamar.kiss.notification.NotificationListener.getActiveNotificationsSnapshot().size();
            sb.append("Active Notifications: ").append(activeNotifs).append("\n");
        }

        // 2. Clipboard snapshot
        String clip = ClipboardUtils.getClipboardText(context);
        if (clip != null && !clip.trim().isEmpty()) {
            String trimmed = clip.trim().replace('\n', ' ');
            if (trimmed.length() > 70) {
                trimmed = trimmed.substring(0, 70) + "…";
            }
            sb.append("Clipboard: ").append(trimmed).append("\n");
        }

        sb.append("\n");

        // 3. Hardware vitals
        String bat = getLiveSubtitle(context, NERVE_BATTERY_INFO);
        if (bat != null) sb.append("Battery: ").append(bat).append("\n");
        String ram = getLiveSubtitle(context, NERVE_RAM_INFO);
        if (ram != null) sb.append("Memory: ").append(ram).append("\n");
        String sto = getLiveSubtitle(context, NERVE_STORAGE_INFO);
        if (sto != null) sb.append("Storage: ").append(sto).append("\n");
        String ip = findLocalIpv4();
        sb.append("Local IP: ").append(ip != null ? ip : "Offline").append("\n");
        String ringer = getLiveSubtitle(context, NERVE_NORMAL);
        if (ringer != null) sb.append(ringer).append("\n");
        String dnd = getLiveSubtitle(context, NERVE_DND_TOGGLE);
        if (dnd != null) sb.append("DND: ").append(dnd);

        QuickLookSheet.showTextPeek(
                context,
                context.getString(R.string.nerve_live_pulse),
                sb.toString().trim(),
                null);
        return true;
    }

    /**
     * Executes a semicolon-separated one-line command chain (e.g. ".d.silent ; .d.dim ; .d.dnd").
     */
    public static int executeCommandChain(@NonNull Context context, @NonNull String rawChain) {
        String[] parts = rawChain.split(";");
        int executed = 0;
        for (String rawPart : parts) {
            String step = rawPart.trim();
            if (step.isEmpty()) continue;
            if (step.startsWith(".d.")) {
                String rest = step.substring(3).trim();
                int sp = rest.indexOf(' ');
                String key = (sp > 0 ? rest.substring(0, sp) : rest).toLowerCase(Locale.ROOT);
                String arg = sp > 0 ? rest.substring(sp + 1).trim() : null;
                String nerveId = fr.neamar.kiss.dataprovider.simpleprovider.DeviceNervesProvider.resolveNerveIdByKey(key);
                if (nerveId != null && executeNerve(context, nerveId, arg)) {
                    executed++;
                }
            } else if (step.startsWith(".")) {
                String rest = step.substring(1).trim();
                int sp = rest.indexOf(' ');
                String trig = (sp > 0 ? rest.substring(0, sp) : rest).toLowerCase(Locale.ROOT);
                String arg = sp > 0 ? rest.substring(sp + 1).trim() : "";
                for (CustomVerb v : CustomVerbsStore.load(context)) {
                    if (v.trigger.equalsIgnoreCase(trig)) {
                        if (v.mode == CustomVerb.Mode.SYSTEM_NERVE) {
                            if (executeNerve(context, v.template, arg)) executed++;
                        } else if (v.mode == CustomVerb.Mode.APP_SHORTCUT && v.targetPackage != null) {
                            if (launchAppShortcut(context, v.targetPackage, v.template)) executed++;
                        } else {
                            String clip = ClipboardUtils.getClipboardText(context);
                            Intent intent = VerbIntentBuilder.buildIntent(v, arg, clip != null ? clip : "");
                            if (intent != null) {
                                try {
                                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    context.startActivity(intent);
                                    executed++;
                                } catch (ActivityNotFoundException | SecurityException ignored) {
                                }
                            }
                        }
                        break;
                    }
                }
            }
        }
        Toast.makeText(context, context.getString(R.string.chain_executed_toast, executed), Toast.LENGTH_SHORT).show();
        return executed;
    }

    @Nullable
    private static Integer parseIntOrNull(@NonNull String raw) {
        if (raw.isEmpty()) {
            return null;
        }
        String digits = raw.replaceAll("[^0-9-]", "");
        if (digits.isEmpty() || "-".equals(digits)) {
            return null;
        }
        try {
            return Integer.parseInt(digits);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
