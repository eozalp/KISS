package fr.neamar.kiss.command;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts 4–8 digit verification / 2FA / OTP codes from notification text.
 */
public final class OtpExtractor {
    private static final Pattern KEYWORD_PATTERN = Pattern.compile(
            "(?:code|otp|pin|passcode|verification|verify|confirm|2fa|token|kod|şifre|sifre|doğrulama|dogrulama)",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern DIGIT_CODE_PATTERN = Pattern.compile("(?<![\\d+.-])(\\d{4,8})(?![\\d.-])");

    private OtpExtractor() {
    }

    @Nullable
    public static String extract(@Nullable String title, @Nullable String text) {
        String combined = ((title != null ? title : "") + " " + (text != null ? text : "")).trim();
        if (combined.isEmpty()) {
            return null;
        }
        if (!KEYWORD_PATTERN.matcher(combined).find()) {
            return null;
        }

        Matcher matcher = DIGIT_CODE_PATTERN.matcher(combined);
        String best = null;
        while (matcher.find()) {
            String candidate = matcher.group(1);
            if (candidate == null) {
                continue;
            }
            // Skip obvious years like 2024–2035 unless 6+ digits
            if (candidate.length() == 4) {
                int val = Integer.parseInt(candidate);
                if (val >= 2020 && val <= 2035) {
                    continue;
                }
            }
            // Prefer 6-digit OTPs (most common 2FA standard)
            if (candidate.length() == 6) {
                return candidate;
            }
            if (best == null) {
                best = candidate;
            }
        }
        return best;
    }

    public static boolean containsKeyword(@NonNull String text) {
        return KEYWORD_PATTERN.matcher(text.toLowerCase(Locale.ROOT)).find();
    }
}
