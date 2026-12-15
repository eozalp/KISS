package fr.neamar.kiss.result;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import fr.neamar.kiss.R;
import fr.neamar.kiss.adapter.RecordAdapter;
import fr.neamar.kiss.command.CustomVerb;
import fr.neamar.kiss.command.CustomVerbsStore;
import fr.neamar.kiss.command.SystemNerves;
import fr.neamar.kiss.command.VerbIntentBuilder;
import fr.neamar.kiss.icons.IconPack;
import fr.neamar.kiss.pojo.AppActionPojo;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

/**
 * Renders and executes live mined app capabilities (.a domain) with real app icons,
 * zero-setup payload passing (or clipboard fallback), and 1-tap promote to permanent .verb.
 */
public class AppActionResult extends Result<AppActionPojo> {
    private static final String TAG = AppActionResult.class.getSimpleName();
    private static final android.util.LruCache<String, Drawable> SHARED_APP_ICON_CACHE =
            new android.util.LruCache<>(96);
    @Nullable
    private volatile Drawable cachedIcon;

    @Nullable
    public static Drawable getCachedAppIcon(@NonNull Context context, @NonNull String packageName) {
        Drawable cached = SHARED_APP_ICON_CACHE.get(packageName);
        if (cached != null) {
            return cached;
        }
        try {
            Drawable loaded = context.getPackageManager().getApplicationIcon(packageName);
            SHARED_APP_ICON_CACHE.put(packageName, loaded);
            return loaded;
        } catch (PackageManager.NameNotFoundException ignored) {
            return null;
        }
    }

    AppActionResult(@NonNull AppActionPojo pojo) {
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
        if (pojo.subtitle.isEmpty()) {
            subtitleView.setVisibility(View.GONE);
        } else {
            subtitleView.setVisibility(View.VISIBLE);
            subtitleView.setText(pojo.subtitle);
        }

        if (!isHideIcons(context)) {
            Drawable icon = resolveIcon(context);
            iconView.setImageDrawable(icon);
            iconView.setVisibility(View.VISIBLE);
        } else {
            iconView.setImageDrawable(null);
            iconView.setVisibility(View.GONE);
        }

        return view;
    }

    @Nullable
    private Drawable resolveIcon(@NonNull Context context) {
        Drawable icon = cachedIcon;
        if (icon != null) {
            return icon;
        }
        if (pojo.iconPackage != null) {
            icon = getCachedAppIcon(context, pojo.iconPackage);
            if (icon != null) {
                cachedIcon = icon;
                return icon;
            }
        }
        Drawable fallback = ContextCompat.getDrawable(context, pojo.fallbackIconRes);
        if (fallback != null) {
            fallback = fallback.mutate();
            fallback.setColorFilter(getThemeFillColor(context), PorterDuff.Mode.SRC_IN);
        }
        cachedIcon = fallback;
        return fallback;
    }

    @Override
    public Drawable getDrawable(Context context) {
        return resolveIcon(context);
    }

    @Override
    public Drawable getGridIcon(@NonNull Context context) {
        return resolveIcon(context);
    }

    @Override
    protected void doLaunch(Context context, View v) {
        String baseId = pojo.id;
        int slash = baseId.lastIndexOf('/');
        if (slash > AppActionPojo.SCHEME.length() && baseId.substring(slash + 1).matches("-?\\d+")) {
            baseId = baseId.substring(0, slash);
        }
        fr.neamar.kiss.command.AppActionHistory.record(context, baseId);

        CustomVerb verb = pojo.verb;
        if (verb.mode == CustomVerb.Mode.APP_SHORTCUT && verb.targetPackage != null) {
            SystemNerves.launchAppShortcut(context, verb.targetPackage, verb.template);
            return;
        }
        if (verb.mode == CustomVerb.Mode.SYSTEM_NERVE) {
            SystemNerves.executeNerve(context, verb.template, pojo.payload);
            return;
        }

        String clip = ClipboardUtils.getClipboardText(context);
        String safeClip = clip != null ? clip : "";
        String effectivePayload = pojo.payload.isEmpty() ? safeClip : pojo.payload;

        Intent intent = VerbIntentBuilder.buildIntent(verb, effectivePayload, safeClip);
        if (intent == null) {
            Toast.makeText(context, R.string.verb_no_handler, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException e) {
            Log.w(TAG, "Unable to launch app action: " + pojo.getName(), e);
            Toast.makeText(context, R.string.verb_no_handler, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void buildPopupMenu(Context context, ArrayAdapter<ListPopup.Item> adapter) {
        adapter.add(new ListPopup.Item(context, R.string.app_action_menu_save_verb));
        if (pojo.iconPackage != null) {
            adapter.add(new ListPopup.Item(context, R.string.menu_app_details));
        }
        super.buildPopupMenu(context, adapter);
    }

    @Override
    protected boolean popupMenuClickHandler(Context context, RecordAdapter parent, int stringId, View parentView) {
        if (stringId == R.string.app_action_menu_save_verb) {
            showPromoteToVerbDialog(context);
            return true;
        } else if (stringId == R.string.menu_app_details && pojo.iconPackage != null) {
            openAppInfo(context, pojo.iconPackage);
            return true;
        }
        return super.popupMenuClickHandler(context, parent, stringId, parentView);
    }

    @NonNull
    @Override
    public List<QuickAction> getQuickActions(@NonNull Context context, @Nullable View anchorView) {
        List<QuickAction> actions = new ArrayList<>();
        actions.add(new QuickAction('o', R.drawable.ic_smart_open, context.getString(R.string.files_peek_open),
                () -> doLaunch(context, anchorView)));
        actions.add(new QuickAction('v', R.drawable.ic_smart_bolt, context.getString(R.string.app_action_menu_save_verb),
                () -> showPromoteToVerbDialog(context)));
        if (pojo.iconPackage != null) {
            actions.add(new QuickAction('i', R.drawable.setting_info, context.getString(R.string.menu_app_details),
                    () -> openAppInfo(context, pojo.iconPackage)));
        }
        return actions;
    }

    private void showPromoteToVerbDialog(@NonNull Context context) {
        EditText input = new EditText(context);
        input.setSingleLine(true);
        input.setText(pojo.suggestedTrigger);
        input.setSelection(pojo.suggestedTrigger.length());
        input.setHint(R.string.app_action_verb_hint);

        int pad = Math.round(20 * context.getResources().getDisplayMetrics().density);
        android.widget.FrameLayout box = new android.widget.FrameLayout(context);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input);

        new MaterialAlertDialogBuilder(context)
                .setTitle(R.string.app_action_menu_save_verb)
                .setMessage(context.getString(R.string.app_action_verb_desc, pojo.getName()))
                .setView(box)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String raw = input.getText().toString().trim().toLowerCase(Locale.ROOT);
                    if (raw.startsWith(".")) {
                        raw = raw.substring(1);
                    }
                    raw = raw.replaceAll("[^a-z0-9_]", "");
                    if (raw.isEmpty() || CustomVerbsStore.isReservedTrigger(raw)) {
                        Toast.makeText(context, R.string.app_action_verb_invalid, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    CustomVerb src = pojo.verb;
                    CustomVerb saved = new CustomVerb(
                            raw,
                            pojo.getName(),
                            src.mode,
                            src.template,
                            src.targetPackage,
                            src.targetActivity,
                            src.customAction,
                            src.mimeType,
                            src.extrasSpec,
                            src.macroSteps
                    );
                    List<CustomVerb> all = new ArrayList<>(CustomVerbsStore.load(context));
                    for (int i = all.size() - 1; i >= 0; i--) {
                        if (all.get(i).trigger.equals(raw)) {
                            all.remove(i);
                        }
                    }
                    all.add(saved);
                    CustomVerbsStore.save(context, all);
                    Toast.makeText(context, context.getString(R.string.app_action_verb_saved, "." + raw), Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void openAppInfo(@NonNull Context context, @NonNull String packageName) {
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + packageName));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException ignored) {
        }
    }

    @Override
    protected boolean shouldNotifyLaunchOccurred() {
        return true;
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
    protected boolean isAllowedAsFavorite() {
        return pojo.payload.isEmpty();
    }

    @Override
    protected boolean canRemoveFromHistory(Context context) {
        return false;
    }
}
