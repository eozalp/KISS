package fr.neamar.kiss.result;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import fr.neamar.kiss.R;
import fr.neamar.kiss.adapter.RecordAdapter;
import fr.neamar.kiss.command.CustomVerb;
import fr.neamar.kiss.command.VerbIntentBuilder;
import fr.neamar.kiss.icons.IconPack;
import fr.neamar.kiss.pojo.CustomVerbPojo;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

public class CustomVerbResult extends Result<CustomVerbPojo> {
    private static final String TAG = CustomVerbResult.class.getSimpleName();

    CustomVerbResult(@NonNull CustomVerbPojo pojo) {
        super(pojo);
    }

    @NonNull
    @Override
    public View display(Context context, View view, @NonNull ViewGroup parent, FuzzyScore fuzzyScore) {
        if (view == null) {
            view = inflateFromId(context, R.layout.item_command_row, parent);
        }

        TextView titleView = view.findViewById(R.id.item_command_title);
        TextView subtitleView = view.findViewById(R.id.item_command_subtitle);
        ImageView iconView = view.findViewById(R.id.item_command_icon);

        titleView.setText(pojo.getName());
        subtitleView.setText(pojo.subtitle);
        subtitleView.setVisibility(View.VISIBLE);

        if (!isHideIcons(context)) {
            iconView.setImageDrawable(loadIcon(context));
            iconView.setVisibility(View.VISIBLE);
        } else {
            iconView.setImageDrawable(null);
            iconView.setVisibility(View.GONE);
        }

        return view;
    }

    private Drawable loadIcon(@NonNull Context context) {
        if (pojo.verb.targetPackage != null) {
            try {
                return context.getPackageManager().getApplicationIcon(pojo.verb.targetPackage);
            } catch (PackageManager.NameNotFoundException ignored) {
                // fallback
            }
        }
        Drawable drawable = ContextCompat.getDrawable(context, R.drawable.ic_public);
        if (drawable != null) {
            drawable = drawable.mutate();
            drawable.setColorFilter(getThemeFillColor(context), PorterDuff.Mode.SRC_IN);
        }
        return drawable;
    }

    @Override
    protected boolean canAddToHistory() {
        return false;
    }

    @Override
    protected boolean canHaveCustomIcon(Context context, IconPack iconPack) {
        return false;
    }

    @Override
    protected void doLaunch(Context context, View v) {
        if (pojo.verb.mode == CustomVerb.Mode.MACRO) {
            int count = VerbIntentBuilder.executeMacro(context, pojo.verb, pojo.query);
            Toast.makeText(context, context.getString(R.string.verb_macro_ran, pojo.verb.label, count), Toast.LENGTH_SHORT).show();
            return;
        }
        if (pojo.verb.mode == CustomVerb.Mode.SYSTEM_NERVE) {
            fr.neamar.kiss.command.SystemNerves.executeNerve(context, pojo.verb.template);
            return;
        }
        if (pojo.verb.mode == CustomVerb.Mode.APP_SHORTCUT && pojo.verb.targetPackage != null) {
            fr.neamar.kiss.command.SystemNerves.launchAppShortcut(context, pojo.verb.targetPackage, pojo.verb.template);
            return;
        }
        String clip = ClipboardUtils.getClipboardText(context);
        Intent intent = VerbIntentBuilder.buildIntent(pojo.verb, pojo.query, clip != null ? clip : "");
        if (intent == null) {
            Toast.makeText(context, R.string.verb_no_handler, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (pojo.verb.mode == CustomVerb.Mode.SEND_TEXT && pojo.verb.targetPackage == null) {
                Intent chooser = Intent.createChooser(intent, pojo.verb.label);
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(chooser);
            } else {
                context.startActivity(intent);
            }
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "Unable to launch custom verb " + pojo.verb.trigger, e);
            Toast.makeText(context, R.string.verb_no_handler, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void buildPopupMenu(Context context, ArrayAdapter<ListPopup.Item> adapter) {
        if (pojo.verb.mode == CustomVerb.Mode.URI_TEMPLATE && !pojo.verb.template.isEmpty()) {
            adapter.add(new ListPopup.Item(context, R.string.verb_menu_copy_uri));
        }
        super.buildPopupMenu(context, adapter);
    }

    @Override
    protected boolean popupMenuClickHandler(Context context, RecordAdapter parent, int stringId, View parentView) {
        if (stringId == R.string.verb_menu_copy_uri) {
            String expanded = VerbIntentBuilder.expandTemplate(pojo.verb.template, pojo.query);
            ClipboardUtils.setClipboard(context, expanded);
            Toast.makeText(context, R.string.verb_uri_copied, Toast.LENGTH_SHORT).show();
            return true;
        }
        return super.popupMenuClickHandler(context, parent, stringId, parentView);
    }

    @Override
    protected boolean isAllowedAsFavorite() {
        return false;
    }

    @Override
    protected boolean canRemoveFromHistory(Context context) {
        return false;
    }
}
