package fr.neamar.kiss.command;

import android.app.SearchManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.List;

public final class VerbIntentBuilder {
    private VerbIntentBuilder() {
    }

    @NonNull
    public static String expandTemplate(@NonNull String template, @NonNull String rawQuery) {
        String trimmed = rawQuery.trim();
        String encoded = urlEncode(trimmed);

        String firstToken = "";
        String restTokens = "";
        if (!trimmed.isEmpty()) {
            int spaceIdx = -1;
            for (int i = 0; i < trimmed.length(); i++) {
                if (Character.isWhitespace(trimmed.charAt(i))) {
                    spaceIdx = i;
                    break;
                }
            }
            if (spaceIdx < 0) {
                firstToken = trimmed;
                restTokens = "";
            } else {
                firstToken = trimmed.substring(0, spaceIdx);
                restTokens = trimmed.substring(spaceIdx + 1).trim();
            }
        }

        return template
                .replace("{q}", encoded)
                .replace("{raw}", trimmed)
                .replace("{1}", urlEncode(firstToken))
                .replace("{2}", urlEncode(restTokens));
    }

    @Nullable
    public static Intent buildIntent(@NonNull CustomVerb verb, @NonNull String rawQuery) {
        String trimmed = rawQuery.trim();
        Intent intent;
        switch (verb.mode) {
            case SEND_TEXT:
                intent = new Intent(Intent.ACTION_SEND);
                intent.setType("text/plain");
                intent.putExtra(Intent.EXTRA_TEXT, trimmed);
                break;
            case PROCESS_TEXT:
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    intent = new Intent(Intent.ACTION_PROCESS_TEXT);
                    intent.setType("text/plain");
                    intent.putExtra(Intent.EXTRA_PROCESS_TEXT, trimmed);
                    intent.putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true);
                } else {
                    intent = new Intent(Intent.ACTION_SEND);
                    intent.setType("text/plain");
                    intent.putExtra(Intent.EXTRA_TEXT, trimmed);
                }
                break;
            case SEARCH:
                intent = new Intent(Intent.ACTION_SEARCH);
                intent.putExtra(SearchManager.QUERY, trimmed);
                break;
            case URI_TEMPLATE:
            default: {
                if (verb.template.isEmpty()) {
                    return null;
                }
                String expanded = expandTemplate(verb.template, trimmed);
                intent = new Intent(Intent.ACTION_VIEW, Uri.parse(expanded));
                break;
            }
        }

        if (verb.targetPackage != null) {
            if (verb.targetActivity != null) {
                intent.setComponent(new ComponentName(verb.targetPackage, verb.targetActivity));
            } else {
                intent.setPackage(verb.targetPackage);
            }
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    @NonNull
    public static List<ResolveInfo> queryHandlers(@NonNull Context context, @Nullable Intent intent) {
        if (intent == null) {
            return Collections.emptyList();
        }
        PackageManager pm = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PackageManager.MATCH_ALL : 0;
        try {
            List<ResolveInfo> list = pm.queryIntentActivities(intent, flags);
            return list != null ? list : Collections.emptyList();
        } catch (RuntimeException e) {
            return Collections.emptyList();
        }
    }

    @NonNull
    public static List<ResolveInfo> queryHandlersForMode(@NonNull Context context, @NonNull CustomVerb.Mode mode, @NonNull String sampleTemplate) {
        CustomVerb probe = new CustomVerb("probe", "probe", mode, sampleTemplate, null, null);
        Intent intent = buildIntent(probe, "test");
        return queryHandlers(context, intent);
    }

    @NonNull
    private static String urlEncode(@NonNull String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            return value;
        }
    }
}
