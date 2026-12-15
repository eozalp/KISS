package fr.neamar.kiss.result;

import android.content.Context;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.R;
import fr.neamar.kiss.SettingsActivity;
import fr.neamar.kiss.icons.IconPack;
import fr.neamar.kiss.pojo.CommandPojo;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

public class CommandResult extends Result<CommandPojo> {
    CommandResult(@NonNull CommandPojo pojo) {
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
            Drawable drawable = ContextCompat.getDrawable(context, pojo.iconRes);
            if (drawable != null) {
                drawable = drawable.mutate();
                drawable.setColorFilter(getThemeFillColor(context), PorterDuff.Mode.SRC_IN);
                iconView.setImageDrawable(drawable);
            }
            iconView.setVisibility(View.VISIBLE);
        } else {
            iconView.setImageDrawable(null);
            iconView.setVisibility(View.GONE);
        }

        return view;
    }

    @Override
    public Drawable getDrawable(Context context) {
        return getGridIcon(context);
    }

    @Override
    public Drawable getGridIcon(@NonNull Context context) {
        Drawable drawable = ContextCompat.getDrawable(context, pojo.iconRes);
        if (drawable != null) {
            drawable = drawable.mutate();
            drawable.setColorFilter(getThemeFillColor(context), PorterDuff.Mode.SRC_IN);
        }
        return drawable;
    }

    @Override
    protected boolean shouldNotifyLaunchOccurred() {
        return pojo.settingsTarget != null;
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
        if (pojo.settingsTarget != null) {
            String target = pojo.settingsTarget;
            if (target.startsWith(fr.neamar.kiss.dataprovider.simpleprovider.DeviceNervesProvider.TARGET_CHAIN_PREFIX)) {
                String chain = target.substring(
                        fr.neamar.kiss.dataprovider.simpleprovider.DeviceNervesProvider.TARGET_CHAIN_PREFIX.length());
                fr.neamar.kiss.command.SystemNerves.executeCommandChain(context, chain);
                return;
            }
            if (target.startsWith(fr.neamar.kiss.dataprovider.simpleprovider.DeviceNervesProvider.TARGET_NERVE_PREFIX)) {
                String payload = target.substring(
                        fr.neamar.kiss.dataprovider.simpleprovider.DeviceNervesProvider.TARGET_NERVE_PREFIX.length());
                int sep = payload.indexOf('|');
                String nerveId = sep >= 0 ? payload.substring(0, sep) : payload;
                String arg = sep >= 0 ? payload.substring(sep + 1) : null;
                fr.neamar.kiss.command.SystemNerves.executeNerve(context, nerveId, arg);
                return;
            }
            if (fr.neamar.kiss.dataprovider.simpleprovider.DeviceNervesProvider.TARGET_ACTION_DOC.equals(target)) {
                fr.neamar.kiss.ui.CommandDocsSheet.show(context);
                return;
            }
            if (fr.neamar.kiss.dataprovider.simpleprovider.DeviceNervesProvider.TARGET_ACTION_DROP.equals(target)) {
                fr.neamar.kiss.command.WiFiDropServer.showDropSheet(context);
                return;
            }
            if (fr.neamar.kiss.dataprovider.simpleprovider.DeviceNervesProvider.TARGET_ACTION_QR.equals(target)) {
                String clip = fr.neamar.kiss.utils.ClipboardUtils.getClipboardText(context);
                if (clip == null || clip.trim().isEmpty()) {
                    android.widget.Toast.makeText(context, R.string.qr_empty_clipboard, android.widget.Toast.LENGTH_SHORT).show();
                } else {
                    fr.neamar.kiss.utils.QrCodeEncoder.showQrSheet(context, context.getString(R.string.qr_sheet_title), clip.trim());
                }
                return;
            }
            if (fr.neamar.kiss.dataprovider.simpleprovider.DeviceNervesProvider.TARGET_PERM_CONTACTS.equals(target)) {
                fr.neamar.kiss.utils.Permission.askPermission(
                        fr.neamar.kiss.utils.Permission.PERMISSION_READ_CONTACTS,
                        new fr.neamar.kiss.utils.Permission.PermissionResultListener() {
                            @Override
                            public void onGranted() {
                                if (context instanceof MainActivity) {
                                    ((MainActivity) context).updateSearchRecords();
                                }
                            }
                        });
                return;
            }
            if (fr.neamar.kiss.dataprovider.simpleprovider.DeviceNervesProvider.TARGET_PERM_CALL_LOG.equals(target)) {
                fr.neamar.kiss.utils.Permission.askPermission(
                        fr.neamar.kiss.utils.Permission.PERMISSION_READ_CALL_LOG,
                        new fr.neamar.kiss.utils.Permission.PermissionResultListener() {
                            @Override
                            public void onGranted() {
                                if (context instanceof MainActivity) {
                                    ((MainActivity) context).updateSearchRecords();
                                }
                            }
                        });
                return;
            }

            Intent intent;
            if (fr.neamar.kiss.dataprovider.simpleprovider.HelpProvider.SETTINGS_CUSTOM_VERBS.equals(target)) {
                intent = new Intent(context, fr.neamar.kiss.settings.ActionGardenActivity.class);
            } else {
                intent = new Intent(context, SettingsActivity.class);
                intent.putExtra("open_section", target);
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return;
        }

        if (!pojo.fillQuery.isEmpty() && context instanceof MainActivity) {
            MainActivity activity = (MainActivity) context;
            activity.searchEditText.setText(pojo.fillQuery);
            activity.searchEditText.setSelection(pojo.fillQuery.length());
            activity.showKeyboard();
        }
    }

    @Override
    protected boolean isAllowedAsFavorite() {
        return pojo.id.startsWith(CommandPojo.SCHEME + "device/");
    }

    @NonNull
    @Override
    public java.util.List<QuickAction> getQuickActions(@NonNull Context context, @androidx.annotation.Nullable View anchorView) {
        if (pojo.settingsTarget != null && pojo.settingsTarget.startsWith(
                fr.neamar.kiss.dataprovider.simpleprovider.DeviceNervesProvider.TARGET_CHAIN_PREFIX)) {
            String chain = pojo.settingsTarget.substring(
                    fr.neamar.kiss.dataprovider.simpleprovider.DeviceNervesProvider.TARGET_CHAIN_PREFIX.length());
            java.util.List<QuickAction> actions = new java.util.ArrayList<>();
            actions.add(new QuickAction('o', R.drawable.ic_smart_bolt, context.getString(R.string.files_peek_open),
                    () -> fr.neamar.kiss.command.SystemNerves.executeCommandChain(context, chain)));
            actions.add(new QuickAction('v', R.drawable.ic_smart_save, context.getString(R.string.app_action_menu_save_verb),
                    () -> showSaveChainDialog(context, chain)));
            return actions;
        }
        return super.getQuickActions(context, anchorView);
    }

    private void showSaveChainDialog(@NonNull Context context, @NonNull String chain) {
        android.widget.EditText input = new android.widget.EditText(context);
        input.setSingleLine(true);
        input.setHint(R.string.app_action_verb_hint);
        int pad = Math.round(20 * context.getResources().getDisplayMetrics().density);
        android.widget.FrameLayout box = new android.widget.FrameLayout(context);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(input);

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(R.string.chain_save_title)
                .setMessage(chain)
                .setView(box)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String raw = input.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
                    if (raw.startsWith(".")) raw = raw.substring(1);
                    raw = raw.replaceAll("[^a-z0-9_]", "");
                    if (raw.isEmpty() || fr.neamar.kiss.command.CustomVerbsStore.isReservedTrigger(raw)) {
                        android.widget.Toast.makeText(context, R.string.app_action_verb_invalid, android.widget.Toast.LENGTH_SHORT).show();
                        return;
                    }
                    fr.neamar.kiss.command.CustomVerb verb = new fr.neamar.kiss.command.CustomVerb(
                            raw, "Chain: " + chain, fr.neamar.kiss.command.CustomVerb.Mode.SYSTEM_NERVE,
                            "CHAIN:" + chain, null, null);
                    java.util.List<fr.neamar.kiss.command.CustomVerb> all =
                            new java.util.ArrayList<>(fr.neamar.kiss.command.CustomVerbsStore.load(context));
                    for (int i = all.size() - 1; i >= 0; i--) {
                        if (all.get(i).trigger.equals(raw)) all.remove(i);
                    }
                    all.add(verb);
                    fr.neamar.kiss.command.CustomVerbsStore.save(context, all);
                    android.widget.Toast.makeText(context, context.getString(R.string.app_action_verb_saved, "." + raw), android.widget.Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    @Override
    protected boolean canRemoveFromHistory(Context context) {
        return false;
    }
}
