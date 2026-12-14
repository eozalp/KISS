package fr.neamar.kiss.command;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lightweight, 100% offline Instant Brain evaluator.
 * Evaluates everyday percentages, unit conversions, and quick time offsets (+45m, +2h)
 * directly inside the Living Glass Vessel with zero app switching.
 */
public final class InstantBrain {
    public static final class Answer {
        @NonNull
        public final String displayValue;
        @NonNull
        public final String copyValue;
        public final int timerSeconds; // > 0 when this answer can set a countdown timer

        public Answer(@NonNull String displayValue, @NonNull String copyValue, int timerSeconds) {
            this.displayValue = displayValue;
            this.copyValue = copyValue;
            this.timerSeconds = timerSeconds;
        }
    }

    private static final Pattern PCT_OF = Pattern.compile("^\\s*(\\d+(?:\\.\\d+)?)\\s*%\\s+of\\s+(\\d+(?:\\.\\d+)?)\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern PCT_ADD_SUB = Pattern.compile("^\\s*(\\d+(?:\\.\\d+)?)\\s*([+-])\\s*(\\d+(?:\\.\\d+)?)\\s*%\\s*$");
    private static final Pattern UNIT_CONV = Pattern.compile("^\\s*(-?\\d+(?:\\.\\d+)?)\\s*([a-zA-Z°]+)\\s+(?:to|in)\\s+([a-zA-Z°]+)\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern TIME_ADD = Pattern.compile("^\\s*\\+\\s*(?:(\\d+)\\s*h)?\\s*(?:(\\d+)\\s*m)?\\s*$", Pattern.CASE_INSENSITIVE);

    private InstantBrain() {
    }

    @Nullable
    public static Answer evaluate(@Nullable String rawQuery) {
        if (rawQuery == null) {
            return null;
        }
        String q = rawQuery.trim();
        if (q.length() < 3 || q.startsWith(".")) {
            return null;
        }

        // 1. Quick time offset: "+45m", "+2h", "+1h30m"
        Matcher tm = TIME_ADD.matcher(q);
        if (tm.matches()) {
            String hStr = tm.group(1);
            String mStr = tm.group(2);
            if (hStr != null || mStr != null) {
                int hours = hStr != null ? parseIntSafe(hStr) : 0;
                int mins = mStr != null ? parseIntSafe(mStr) : 0;
                int totalSec = (hours * 3600) + (mins * 60);
                if (totalSec > 0 && totalSec <= 24 * 3600) {
                    long targetMs = System.currentTimeMillis() + (totalSec * 1000L);
                    String finish = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(targetMs));
                    return new Answer("→ " + finish, finish, totalSec);
                }
            }
        }

        // 2. Percentage of: "15% of 240"
        Matcher pm = PCT_OF.matcher(q);
        if (pm.matches()) {
            double pct = Double.parseDouble(pm.group(1));
            double base = Double.parseDouble(pm.group(2));
            double res = (pct / 100.0) * base;
            String fmt = formatNum(res);
            return new Answer("= " + fmt, fmt, 0);
        }

        // 3. Add/subtract percentage: "450 + 18%", "450 - 20%"
        Matcher pas = PCT_ADD_SUB.matcher(q);
        if (pas.matches()) {
            double base = Double.parseDouble(pas.group(1));
            String op = pas.group(2);
            double pct = Double.parseDouble(pas.group(3));
            double delta = base * (pct / 100.0);
            double res = "+".equals(op) ? (base + delta) : (base - delta);
            String fmt = formatNum(res);
            return new Answer("= " + fmt, fmt, 0);
        }

        // 4. Unit conversions: "12 km to mi", "72 f to c", "85 kg to lb", "1024 mb to gb"
        Matcher um = UNIT_CONV.matcher(q);
        if (um.matches()) {
            double val = Double.parseDouble(um.group(1));
            String from = normalizeUnit(um.group(2));
            String to = normalizeUnit(um.group(3));
            Double converted = convertUnit(val, from, to);
            if (converted != null) {
                String fmt = formatNum(converted);
                String outUnit = displayUnit(to);
                return new Answer("= " + fmt + " " + outUnit, fmt + " " + outUnit, 0);
            }
        }

        return null;
    }

    @Nullable
    private static Double convertUnit(double v, @NonNull String from, @NonNull String to) {
        if (from.equals(to)) return v;
        // Temperature
        if ("c".equals(from) && "f".equals(to)) return (v * 9.0 / 5.0) + 32.0;
        if ("f".equals(from) && "c".equals(to)) return (v - 32.0) * 5.0 / 9.0;
        if ("c".equals(from) && "k".equals(to)) return v + 273.15;
        if ("k".equals(from) && "c".equals(to)) return v - 273.15;

        // Length (base: meters)
        Double lenFrom = lengthToMeters(from);
        Double lenTo = lengthToMeters(to);
        if (lenFrom != null && lenTo != null) return (v * lenFrom) / lenTo;

        // Mass (base: grams)
        Double massFrom = massToGrams(from);
        Double massTo = massToGrams(to);
        if (massFrom != null && massTo != null) return (v * massFrom) / massTo;

        // Volume (base: ml)
        Double volFrom = volumeToMl(from);
        Double volTo = volumeToMl(to);
        if (volFrom != null && volTo != null) return (v * volFrom) / volTo;

        // Data (base: KB)
        Double dataFrom = dataToKb(from);
        Double dataTo = dataToKb(to);
        if (dataFrom != null && dataTo != null) return (v * dataFrom) / dataTo;

        return null;
    }

    @Nullable
    private static Double lengthToMeters(@NonNull String u) {
        switch (u) {
            case "mm": return 0.001;
            case "cm": return 0.01;
            case "m": return 1.0;
            case "km": return 1000.0;
            case "in": return 0.0254;
            case "ft": return 0.3048;
            case "yd": return 0.9144;
            case "mi": return 1609.344;
            default: return null;
        }
    }

    @Nullable
    private static Double massToGrams(@NonNull String u) {
        switch (u) {
            case "mg": return 0.001;
            case "g": return 1.0;
            case "kg": return 1000.0;
            case "oz": return 28.349523125;
            case "lb": return 453.59237;
            default: return null;
        }
    }

    @Nullable
    private static Double volumeToMl(@NonNull String u) {
        switch (u) {
            case "ml": return 1.0;
            case "l": return 1000.0;
            case "floz": return 29.5735;
            case "cup": return 236.588;
            case "gal": return 3785.411784;
            default: return null;
        }
    }

    @Nullable
    private static Double dataToKb(@NonNull String u) {
        switch (u) {
            case "kb": return 1.0;
            case "mb": return 1024.0;
            case "gb": return 1024.0 * 1024.0;
            case "tb": return 1024.0 * 1024.0 * 1024.0;
            default: return null;
        }
    }

    @NonNull
    private static String normalizeUnit(@NonNull String raw) {
        String s = raw.toLowerCase(Locale.ROOT).replace("°", "");
        switch (s) {
            case "kms": case "kilometer": case "kilometers": return "km";
            case "mile": case "miles": return "mi";
            case "meter": case "meters": return "m";
            case "centimeter": case "centimeters": return "cm";
            case "inch": case "inches": return "in";
            case "foot": case "feet": return "ft";
            case "kgs": case "kilogram": case "kilograms": return "kg";
            case "lbs": case "pound": case "pounds": return "lb";
            case "gram": case "grams": return "g";
            case "ounce": case "ounces": return "oz";
            case "liter": case "liters": case "litre": case "litres": return "l";
            case "gallon": case "gallons": return "gal";
            case "celsius": return "c";
            case "fahrenheit": return "f";
            case "kelvin": return "k";
            default: return s;
        }
    }

    @NonNull
    private static String displayUnit(@NonNull String u) {
        if ("c".equals(u)) return "°C";
        if ("f".equals(u)) return "°F";
        if ("kb".equals(u) || "mb".equals(u) || "gb".equals(u) || "tb".equals(u)) {
            return u.toUpperCase(Locale.ROOT);
        }
        return u;
    }

    @NonNull
    private static String formatNum(double value) {
        if (Math.abs(value - Math.rint(value)) < 1e-6) {
            return String.format(Locale.US, "%.0f", value);
        }
        String formatted = String.format(Locale.US, "%.2f", value);
        if (formatted.endsWith("0")) {
            formatted = formatted.substring(0, formatted.length() - 1);
        }
        return formatted;
    }

    private static int parseIntSafe(@NonNull String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
