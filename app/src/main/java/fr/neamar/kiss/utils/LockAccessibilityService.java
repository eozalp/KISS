package fr.neamar.kiss.utils;

import android.accessibilityservice.AccessibilityService;
import android.app.Service;
import android.content.Intent;
import android.os.Build;
import android.view.accessibility.AccessibilityEvent;

public class LockAccessibilityService extends AccessibilityService {
    public static final String ACTION_LOCK = "fr.neamar.kiss.LOCK";
    public static final String ACTION_SCREENSHOT = "fr.neamar.kiss.SCREENSHOT";
    public static final String ACTION_NOTIFICATIONS = "fr.neamar.kiss.NOTIFICATIONS";
    public static final String ACTION_QUICK_SETTINGS = "fr.neamar.kiss.QUICK_SETTINGS";

    private static volatile boolean serviceRunning = false;

    public static boolean isRunning() {
        return serviceRunning;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        serviceRunning = true;
    }

    @Override
    public void onDestroy() {
        serviceRunning = false;
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {

    }

    @Override
    public void onInterrupt() {

    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            String action = intent.getAction();
            if (ACTION_LOCK.equals(action) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
            } else if (ACTION_SCREENSHOT.equals(action) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT);
            } else if (ACTION_NOTIFICATIONS.equals(action)) {
                performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS);
            } else if (ACTION_QUICK_SETTINGS.equals(action)) {
                performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS);
            }
        }
        return Service.START_STICKY;
    }
}
