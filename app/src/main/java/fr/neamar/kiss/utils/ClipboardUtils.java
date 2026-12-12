package fr.neamar.kiss.utils;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.util.regex.Pattern;

public class ClipboardUtils {
    private static final Pattern URL_PATTERN = Pattern.compile("^(https?://|www\\.)\\S+$", Pattern.CASE_INSENSITIVE);
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[+]?[0-9][0-9\\s().-]{4,20}$");

    public static void setClipboard(@NonNull Context context, String text) {
        setClipboard(context, "Copied Text", text);
    }

    public static void setClipboard(@NonNull Context context, String label, String text) {
        ClipboardManager clipboard = ContextCompat.getSystemService(context, ClipboardManager.class);
        if (clipboard != null) {
            ClipData clip = ClipData.newPlainText(label, text);
            clipboard.setPrimaryClip(clip);
        }
    }

    @Nullable
    public static String getClipboardText(@NonNull Context context) {
        ClipboardManager clipboard = ContextCompat.getSystemService(context, ClipboardManager.class);
        if (clipboard == null || !clipboard.hasPrimaryClip()) {
            return null;
        }
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            return null;
        }
        CharSequence text = clip.getItemAt(0).coerceToText(context);
        if (text == null) {
            return null;
        }
        String str = text.toString().trim();
        return str.isEmpty() ? null : str;
    }

    public static void clearClipboard(@NonNull Context context) {
        ClipboardManager clipboard = ContextCompat.getSystemService(context, ClipboardManager.class);
        if (clipboard == null) {
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            clipboard.clearPrimaryClip();
        } else {
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""));
        }
    }

    public static boolean isLikelyUrl(@NonNull String text) {
        return URL_PATTERN.matcher(text.trim()).matches();
    }

    public static boolean isLikelyEmail(@NonNull String text) {
        return EMAIL_PATTERN.matcher(text.trim()).matches();
    }

    public static boolean isLikelyPhone(@NonNull String text) {
        return PHONE_PATTERN.matcher(text.trim()).matches();
    }
}
