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
        if (view == null || view.findViewById(R.id.item_file_quick_1) == null) {
            view = inflateFromId(context, R.layout.item_file_row, parent);
        }

        TextView titleView = view.findViewById(R.id.item_command_title);
        TextView subtitleView = view.findViewById(R.id.item_command_subtitle);
        ImageView iconView = view.findViewById(R.id.item_command_icon);
        ImageView quick1 = view.findViewById(R.id.item_file_quick_1);
        ImageView quick2 = view.findViewById(R.id.item_file_quick_2);

        displayHighlighted(pojo.normalizedName, pojo.getName(), fuzzyScore, titleView, context);
        String subtitle = pojo.versionName.isEmpty()
                ? pojo.packageName
                : (pojo.packageName + " • v" + pojo.versionName);
        subtitleView.setText(subtitle);
        subtitleView.setVisibility(View.VISIBLE);

        int tint = getThemeFillColor(context);
        if (!pojo.sourceDir.isEmpty()) {
            quick1.setImageResource(R.drawable.ic_action_share);
            quick1.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
            quick1.setVisibility(View.VISIBLE);
            quick1.setOnClickListener(v -> shareApk(context));
        } else {
            quick1.setVisibility(View.GONE);
        }
        quick2.setImageResource(R.drawable.ic_close);
        quick2.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
        quick2.setVisibility(View.VISIBLE);
        quick2.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pojo.packageName));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startSafely(context, intent);
        });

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
        adapter.add(new ListPopup.Item(context, R.string.pkg_menu_xray));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            adapter.add(new ListPopup.Item(context, R.string.pkg_menu_notifications));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            adapter.add(new ListPopup.Item(context, R.string.pkg_menu_default_links));
        }
        adapter.add(new ListPopup.Item(context, R.string.pkg_menu_share_apk));
        adapter.add(new ListPopup.Item(context, R.string.pkg_menu_store));
        adapter.add(new ListPopup.Item(context, R.string.pkg_menu_copy_pkg));
        adapter.add(new ListPopup.Item(context, R.string.pkg_menu_uninstall));
        super.buildPopupMenu(context, adapter);
    }

    @Override
    protected boolean popupMenuClickHandler(Context context, RecordAdapter parent, int stringId, View parentView) {
        if (stringId == R.string.pkg_menu_xray) {
            showAppXRay(context);
            return true;
        } else if (stringId == R.string.pkg_menu_notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            openNotificationSettings(context);
            return true;
        } else if (stringId == R.string.pkg_menu_default_links && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            openDefaultLinksSettings(context);
            return true;
        } else if (stringId == R.string.pkg_menu_share_apk) {
            shareApk(context);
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

    private void shareApk(@NonNull Context context) {
        if (pojo.sourceDir.isEmpty()) {
            Toast.makeText(context, R.string.files_not_found, Toast.LENGTH_SHORT).show();
            return;
        }
        java.io.File src = new java.io.File(pojo.sourceDir);
        if (!src.exists()) {
            Toast.makeText(context, R.string.files_not_found, Toast.LENGTH_SHORT).show();
            return;
        }
        final Context appCtx = context.getApplicationContext();
        String safeName = pojo.getName().replaceAll("[^a-zA-Z0-9._-]", "_")
                + (pojo.versionName.isEmpty() ? "" : ("_" + pojo.versionName.replaceAll("[^a-zA-Z0-9._-]", "_")))
                + ".apk";
        final java.io.File outFile = new java.io.File(appCtx.getCacheDir(), safeName);
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        new Thread(() -> {
            try (java.io.InputStream in = new java.io.BufferedInputStream(new java.io.FileInputStream(src));
                 java.io.OutputStream out = new java.io.BufferedOutputStream(new java.io.FileOutputStream(outFile))) {
                byte[] buf = new byte[32 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                Uri uri = androidx.core.content.FileProvider.getUriForFile(
                        appCtx, appCtx.getPackageName() + ".fileprovider", outFile);
                Intent intent = new Intent(Intent.ACTION_SEND);
                intent.setType("application/vnd.android.package-archive");
                intent.putExtra(Intent.EXTRA_STREAM, uri);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent chooser = Intent.createChooser(intent, appCtx.getString(R.string.pkg_menu_share_apk));
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                main.post(() -> {
                    try {
                        appCtx.startActivity(chooser);
                    } catch (Exception e) {
                        Toast.makeText(appCtx, R.string.files_no_app, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Exception e) {
                main.post(() -> Toast.makeText(appCtx, R.string.files_no_app, Toast.LENGTH_SHORT).show());
            }
        }, "kiss-share-apk").start();
    }

    private void startSafely(@NonNull Context context, @NonNull Intent intent) {
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.application_not_found, Toast.LENGTH_SHORT).show();
        }
    }

    private void openNotificationSettings(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
            intent.putExtra(Settings.EXTRA_APP_PACKAGE, pojo.packageName);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startSafely(context, intent);
        } else {
            doLaunch(context, null);
        }
    }

    private void openDefaultLinksSettings(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Intent intent = new Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS,
                    Uri.parse("package:" + pojo.packageName));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startSafely(context, intent);
        } else {
            doLaunch(context, null);
        }
    }

    private void showAppXRay(@NonNull Context context) {
        StringBuilder sb = new StringBuilder();
        sb.append("Package: ").append(pojo.packageName).append("\n");
        if (!pojo.versionName.isEmpty()) {
            sb.append("Version: ").append(pojo.versionName).append("\n");
        }
        if (pojo.apkSizeBytes > 0) {
            sb.append("APK Size: ")
                    .append(fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider.formatFileSize(pojo.apkSizeBytes))
                    .append("\n");
        }
        try {
            PackageManager pm = context.getPackageManager();
            android.content.pm.PackageInfo pi = pm.getPackageInfo(pojo.packageName, PackageManager.GET_PERMISSIONS);
            if (pi.applicationInfo != null) {
                sb.append("Target SDK: API ").append(pi.applicationInfo.targetSdkVersion).append("\n");
            }
            java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.US);
            if (pi.firstInstallTime > 0) {
                sb.append("Installed: ").append(df.format(new java.util.Date(pi.firstInstallTime))).append("\n");
            }
            if (pi.lastUpdateTime > 0) {
                sb.append("Updated: ").append(df.format(new java.util.Date(pi.lastUpdateTime))).append("\n");
            }
            if (pi.requestedPermissions != null && pi.requestedPermissionsFlags != null) {
                java.util.List<String> granted = new java.util.ArrayList<>();
                for (int i = 0; i < pi.requestedPermissions.length; i++) {
                    if ((pi.requestedPermissionsFlags[i] & android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0) {
                        String p = pi.requestedPermissions[i];
                        int dot = p.lastIndexOf('.');
                        granted.add(dot >= 0 ? p.substring(dot + 1) : p);
                    }
                }
                sb.append("\nGranted Permissions (").append(granted.size()).append("):\n");
                for (String g : granted) {
                    sb.append("• ").append(g).append("\n");
                }
            }
        } catch (PackageManager.NameNotFoundException ignored) {
        }
        fr.neamar.kiss.ui.QuickLookSheet.showTextPeek(
                context,
                pojo.getName() + " — X-Ray",
                sb.toString().trim(),
                null);
    }

    @NonNull
    @Override
    public java.util.List<QuickAction> getQuickActions(@NonNull Context context, @androidx.annotation.Nullable View anchorView) {
        java.util.List<QuickAction> actions = new java.util.ArrayList<>();
        actions.add(new QuickAction('x', R.drawable.ic_action_peek, context.getString(R.string.pkg_menu_xray),
                () -> showAppXRay(context)));
        actions.add(new QuickAction('o', R.drawable.ic_smart_settings, context.getString(R.string.menu_app_details),
                () -> doLaunch(context, anchorView)));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            actions.add(new QuickAction('n', R.drawable.ic_message, context.getString(R.string.pkg_menu_notifications),
                    () -> openNotificationSettings(context)));
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            actions.add(new QuickAction('l', R.drawable.ic_public, context.getString(R.string.pkg_menu_default_links),
                    () -> openDefaultLinksSettings(context)));
        }
        if (context instanceof fr.neamar.kiss.MainActivity) {
            actions.add(new QuickAction('a', R.drawable.ic_smart_bolt, context.getString(R.string.menu_app_actions), () -> {
                fr.neamar.kiss.MainActivity act = (fr.neamar.kiss.MainActivity) context;
                String q = ".a " + pojo.getName();
                act.searchEditText.setText(q);
                act.searchEditText.setSelection(q.length());
            }));
        }
        if (!pojo.sourceDir.isEmpty()) {
            actions.add(new QuickAction('s', R.drawable.ic_action_share, context.getString(R.string.pkg_menu_share_apk),
                    () -> shareApk(context)));
        }
        actions.add(new QuickAction('u', R.drawable.ic_smart_delete, context.getString(R.string.pkg_menu_uninstall), () -> {
            Intent intent = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pojo.packageName));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startSafely(context, intent);
        }));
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
