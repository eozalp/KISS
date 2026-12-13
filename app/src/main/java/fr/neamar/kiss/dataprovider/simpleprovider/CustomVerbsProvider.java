package fr.neamar.kiss.dataprovider.simpleprovider;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import androidx.annotation.NonNull;

import java.lang.ref.WeakReference;
import java.util.List;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.CustomVerb;
import fr.neamar.kiss.command.VerbIntentBuilder;
import fr.neamar.kiss.pojo.CustomVerbPojo;
import fr.neamar.kiss.searcher.Searcher;

public class CustomVerbsProvider extends SimpleProvider<CustomVerbPojo> {
    private final WeakReference<Context> contextReference;

    public CustomVerbsProvider(@NonNull Context context) {
        this.contextReference = new WeakReference<>(context.getApplicationContext());
    }

    @Override
    public void requestResults(String query, Searcher searcher) {
        // Routed explicitly via requestVerbResult from DataHandler
    }

    public void requestVerbResult(@NonNull CustomVerb verb, @NonNull String subQuery, @NonNull Searcher searcher) {
        Context context = contextReference.get();
        if (context == null) {
            return;
        }
        String subtitle;
        if (verb.mode == CustomVerb.Mode.MACRO) {
            int stepCount = verb.macroSteps.isEmpty() ? 0 : verb.macroSteps.split(",").length;
            subtitle = verb.label + " • " + context.getString(R.string.verb_macro_steps_count, stepCount);
        } else if (verb.mode == CustomVerb.Mode.SYSTEM_NERVE) {
            subtitle = verb.label + " • " + context.getString(R.string.garden_cat_system);
        } else if (verb.mode == CustomVerb.Mode.APP_SHORTCUT) {
            subtitle = verb.label + " • " + context.getString(R.string.garden_cat_shortcuts);
        } else {
            String clip = fr.neamar.kiss.utils.ClipboardUtils.getClipboardText(context);
            Intent intent = VerbIntentBuilder.buildIntent(verb, subQuery, clip != null ? clip : "");
            List<ResolveInfo> handlers = VerbIntentBuilder.queryHandlers(context, intent);
            subtitle = buildHandlerSummary(context, verb, handlers);
        }

        CustomVerbPojo pojo = new CustomVerbPojo(verb, subQuery, subtitle);
        pojo.relevance = 1000;
        searcher.addResult(pojo);
    }

    @NonNull
    public static String buildHandlerSummary(@NonNull Context context, @NonNull CustomVerb verb, @NonNull List<ResolveInfo> handlers) {
        if (handlers.isEmpty()) {
            return verb.label + " • " + context.getString(R.string.verb_no_handler);
        }
        if (handlers.size() == 1) {
            PackageManager pm = context.getPackageManager();
            CharSequence appLabel = handlers.get(0).loadLabel(pm);
            return verb.label + " → " + (appLabel != null ? appLabel : handlers.get(0).activityInfo.packageName);
        }
        return verb.label + " → " + context.getString(R.string.verb_multiple_handlers, handlers.size());
    }
}
