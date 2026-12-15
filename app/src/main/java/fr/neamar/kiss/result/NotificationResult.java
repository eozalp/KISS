package fr.neamar.kiss.result;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.provider.Settings;
import android.text.format.DateUtils;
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
import fr.neamar.kiss.icons.IconPack;
import fr.neamar.kiss.notification.NotificationListener;
import fr.neamar.kiss.pojo.NotificationPojo;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

public class NotificationResult extends Result<NotificationPojo> {
    private static final String TAG = NotificationResult.class.getSimpleName();

    NotificationResult(@NonNull NotificationPojo pojo) {
        super(pojo);
    }

    @NonNull
    @Override
    public View display(Context context, View view, @NonNull ViewGroup parent, FuzzyScore fuzzyScore) {
        if (view == null || view.findViewById(R.id.item_file_quick_1) == null) {
            view = inflateFromId(context, R.layout.item_file_row, parent);
        }

        TextView titleView = view.findViewById(R.id.item_command_title);
        TextView subtitleView = view.findViewById(R.id.item_command_subtitle);
        ImageView iconView = view.findViewById(R.id.item_command_icon);
        ImageView quick1 = view.findViewById(R.id.item_file_quick_1);
        ImageView quick2 = view.findViewById(R.id.item_file_quick_2);

        if (pojo.isPermissionPrompt || pojo.isEmptyNotice) {
            titleView.setText(pojo.getName());
            if (pojo.text.isEmpty()) {
                subtitleView.setVisibility(View.GONE);
            } else {
                subtitleView.setText(pojo.text);
                subtitleView.setVisibility(View.VISIBLE);
            }
            quick1.setVisibility(View.GONE);
            quick2.setVisibility(View.GONE);
        } else {
            displayHighlighted(pojo.normalizedName, pojo.getName(), fuzzyScore, titleView, context);
            subtitleView.setText(buildSubtitle());
            subtitleView.setVisibility(View.VISIBLE);

            int tint = getThemeFillColor(context);
            quick1.setImageResource(R.drawable.ic_action_peek);
            quick1.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
            quick1.setVisibility(View.VISIBLE);
            quick1.setOnClickListener(v -> {
                String fullText = pojo.text.isEmpty() ? pojo.getName() : (pojo.getName() + "\n\n" + pojo.text);
                fr.neamar.kiss.ui.QuickLookSheet.showTextPeek(
                        context,
                        pojo.appName.isEmpty() ? pojo.getName() : pojo.appName,
                        fullText,
                        () -> openApp(context));
            });

            if (pojo.clearable) {
                quick2.setImageResource(R.drawable.ic_close);
                quick2.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
                quick2.setVisibility(View.VISIBLE);
                quick2.setOnClickListener(v -> {
                    if (NotificationListener.dismissNotification(pojo.notificationKey) && context instanceof fr.neamar.kiss.MainActivity) {
                        ((fr.neamar.kiss.MainActivity) context).updateSearchRecords();
                    }
                });
            } else {
                quick2.setVisibility(View.GONE);
            }
        }

        if (!isHideIcons(context)) {
            Drawable icon = loadIcon(context);
            iconView.setImageDrawable(icon);
            iconView.setVisibility(View.VISIBLE);
        } else {
            iconView.setImageDrawable(null);
            iconView.setVisibility(View.GONE);
        }

        return view;
    }

    @NonNull
    private String buildSubtitle() {
        CharSequence relTime = DateUtils.getRelativeTimeSpanString(
                pojo.postTime,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_RELATIVE
        );
        StringBuilder sb = new StringBuilder();
        if (!pojo.appName.isEmpty()) {
            sb.append(pojo.appName);
        }
        if (!pojo.text.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(" • ");
            }
            sb.append(pojo.text);
        }
        if (sb.length() > 0) {
            sb.append(" • ");
        }
        sb.append(relTime);
        return sb.toString();
    }

    private Drawable loadIcon(@NonNull Context context) {
        if (!pojo.packageName.isEmpty()) {
            try {
                return context.getPackageManager().getApplicationIcon(pojo.packageName);
            } catch (PackageManager.NameNotFoundException ignored) {
                // fallback below
            }
        }
        Drawable fallback = ContextCompat.getDrawable(context, R.drawable.ic_message);
        if (fallback != null) {
            fallback = fallback.mutate();
            fallback.setColorFilter(getThemeFillColor(context), PorterDuff.Mode.SRC_IN);
        }
        return fallback;
    }

    @Override
    protected boolean shouldNotifyLaunchOccurred() {
        return !pojo.isEmptyNotice && !pojo.isPermissionPrompt;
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
        if (pojo.isEmptyNotice) {
            return;
        }
        if (pojo.isPermissionPrompt) {
            Intent intent = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(intent);
            } catch (ActivityNotFoundException e) {
                Log.w(TAG, "Unable to open notification listener settings", e);
            }
            return;
        }

        if (pojo.contentIntent != null) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ActivityOptions options = ActivityOptions.makeBasic();
                    options.setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                    pojo.contentIntent.send(context, 0, null, null, null, null, options.toBundle());
                } else {
                    pojo.contentIntent.send();
                }
                return;
            } catch (PendingIntent.CanceledException e) {
                Log.w(TAG, "Notification PendingIntent canceled, falling back to app launch", e);
            }
        }

        openApp(context);
    }

    private void openApp(@NonNull Context context) {
        if (pojo.packageName.isEmpty()) {
            return;
        }
        Intent launchIntent = context.getPackageManager().getLaunchIntentForPackage(pojo.packageName);
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(launchIntent);
        }
    }

    @Override
    protected void buildPopupMenu(Context context, ArrayAdapter<ListPopup.Item> adapter) {
        if (!pojo.isPermissionPrompt && !pojo.isEmptyNotice) {
            adapter.add(new ListPopup.Item(context, R.string.files_menu_peek));
            if (pojo.clearable) {
                adapter.add(new ListPopup.Item(context, R.string.notif_menu_dismiss));
            }
            adapter.add(new ListPopup.Item(context, R.string.notif_menu_copy));
            adapter.add(new ListPopup.Item(context, R.string.notif_menu_open_app));
        }
        super.buildPopupMenu(context, adapter);
    }

    @Override
    protected boolean popupMenuClickHandler(Context context, RecordAdapter parent, int stringId, View parentView) {
        if (stringId == R.string.files_menu_peek) {
            String fullText = pojo.text.isEmpty() ? pojo.getName() : (pojo.getName() + "\n\n" + pojo.text);
            fr.neamar.kiss.ui.QuickLookSheet.showTextPeek(context, pojo.appName.isEmpty() ? pojo.getName() : pojo.appName, fullText, null);
            return true;
        } else if (stringId == R.string.notif_menu_dismiss) {
            if (NotificationListener.dismissNotification(pojo.notificationKey)) {
                parent.removeResult(this);
            }
            return true;
        } else if (stringId == R.string.notif_menu_copy) {
            String copyText = pojo.text.isEmpty() ? pojo.getName() : (pojo.getName() + "\n" + pojo.text);
            ClipboardUtils.setClipboard(context, copyText);
            Toast.makeText(context, R.string.notif_copied, Toast.LENGTH_SHORT).show();
            return true;
        } else if (stringId == R.string.notif_menu_open_app) {
            openApp(context);
            return true;
        }
        return super.popupMenuClickHandler(context, parent, stringId, parentView);
    }

    @NonNull
    @Override
    public java.util.List<QuickAction> getQuickActions(@NonNull Context context, @androidx.annotation.Nullable View anchorView) {
        if (pojo.isPermissionPrompt || pojo.isEmptyNotice) {
            return super.getQuickActions(context, anchorView);
        }
        java.util.List<QuickAction> actions = new java.util.ArrayList<>();
        String fullText = pojo.text.isEmpty() ? pojo.getName() : (pojo.getName() + "\n\n" + pojo.text);
        actions.add(new QuickAction('p', R.drawable.ic_action_peek, context.getString(R.string.files_menu_peek),
                () -> fr.neamar.kiss.ui.QuickLookSheet.showTextPeek(
                        context, pojo.appName.isEmpty() ? pojo.getName() : pojo.appName, fullText, () -> openApp(context))));
        actions.add(new QuickAction('o', R.drawable.ic_smart_open, context.getString(R.string.files_peek_open),
                () -> openApp(context)));
        actions.add(new QuickAction('a', R.drawable.ic_smart_bolt, context.getString(R.string.peek_pipe_title),
                () -> fr.neamar.kiss.ui.QuickLookTools.showActionPipeDialog(context, fullText)));
        if (!pojo.packageName.isEmpty()) {
            actions.add(new QuickAction('i', R.drawable.ic_smart_settings, context.getString(R.string.pkg_menu_notifications), () -> {
                Intent intent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                        ? new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, pojo.packageName)
                        : new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:" + pojo.packageName));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    context.startActivity(intent);
                } catch (android.content.ActivityNotFoundException ignored) {
                }
            }));
        }
        actions.add(new QuickAction('c', R.drawable.ic_smart_copy, context.getString(R.string.files_peek_copy), () -> {
            ClipboardUtils.setClipboard(context, fullText);
            Toast.makeText(context, R.string.files_peek_copied, Toast.LENGTH_SHORT).show();
        }));
        if (pojo.clearable) {
            actions.add(new QuickAction('d', R.drawable.ic_close, context.getString(R.string.notif_menu_dismiss), () -> {
                if (NotificationListener.dismissNotification(pojo.notificationKey) && context instanceof fr.neamar.kiss.MainActivity) {
                    ((fr.neamar.kiss.MainActivity) context).updateSearchRecords();
                }
            }));
        }
        return actions;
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
