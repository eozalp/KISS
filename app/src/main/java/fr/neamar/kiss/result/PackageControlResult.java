package fr.neamar.kiss.result;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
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
import fr.neamar.kiss.pojo.PackageControlPojo;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

public class PackageControlResult extends Result<PackageControlPojo> {
    PackageControlResult(@NonNull PackageControlPojo pojo) {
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

        displayHighlighted(pojo.normalizedName, pojo.getName(), fuzzyScore, titleView, context);
        String subtitle = pojo.versionName.isEmpty()
                ? pojo.packageName
                : (pojo.packageName + " • v" + pojo.versionName);
        subtitleView.setText(subtitle);
        subtitleView.setVisibility(View.VISIBLE);

        if (!isHideIcons(context)) {
            Drawable icon = null;
            try {
                icon = context.getPackageManager().getApplicationIcon(pojo.packageName);
            } catch (PackageManager.NameNotFoundException ignored) {
                // fallback
            }
            if (icon == null) {
                icon = ContextCompat.getDrawable(context, R.drawable.setting_apps);
                if (icon != null) {
                    icon = icon.mutate();
                    icon.setColorFilter(getThemeFillColor(context), PorterDuff.Mode.SRC_IN);
                }
            }
            iconView.setImageDrawable(icon);
            iconView.setVisibility(View.VISIBLE);
        } else {
            iconView.setImageDrawable(null);
            iconView.setVisibility(View.GONE);
        }

        return view;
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
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        intent.setData(Uri.parse("package:" + pojo.packageName));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startSafely(context, intent);
    }

    @Override
    protected void buildPopupMenu(Context context, ArrayAdapter<ListPopup.Item> adapter) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            adapter.add(new ListPopup.Item(context, R.string.pkg_menu_notifications));
        }
        adapter.add(new ListPopup.Item(context, R.string.pkg_menu_store));
        adapter.add(new ListPopup.Item(context, R.string.pkg_menu_copy_pkg));
        adapter.add(new ListPopup.Item(context, R.string.pkg_menu_uninstall));
        super.buildPopupMenu(context, adapter);
    }

    @Override
    protected boolean popupMenuClickHandler(Context context, RecordAdapter parent, int stringId, View parentView) {
        if (stringId == R.string.pkg_menu_notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, pojo.packageName);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startSafely(context, intent);
            return true;
        } else if (stringId == R.string.pkg_menu_store) {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pojo.packageName));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startSafely(context, intent);
            return true;
        } else if (stringId == R.string.pkg_menu_copy_pkg) {
            ClipboardUtils.setClipboard(context, pojo.packageName);
            Toast.makeText(context, R.string.pkg_copied_toast, Toast.LENGTH_SHORT).show();
            return true;
        } else if (stringId == R.string.pkg_menu_uninstall) {
            Intent intent = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pojo.packageName));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startSafely(context, intent);
            return true;
        }
        return super.popupMenuClickHandler(context, parent, stringId, parentView);
    }

    private void startSafely(@NonNull Context context, @NonNull Intent intent) {
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.application_not_found, Toast.LENGTH_SHORT).show();
        }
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
