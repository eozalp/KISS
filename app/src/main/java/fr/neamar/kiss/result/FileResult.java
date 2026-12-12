package fr.neamar.kiss.result;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.text.format.DateUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;

import java.io.File;

import fr.neamar.kiss.KissApplication;
import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.R;
import fr.neamar.kiss.adapter.RecordAdapter;
import fr.neamar.kiss.dataprovider.ProviderName;
import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.icons.IconPack;
import fr.neamar.kiss.pojo.FilePojo;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.Permission;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

public class FileResult extends Result<FilePojo> {
    private static final String TAG = FileResult.class.getSimpleName();

    FileResult(@NonNull FilePojo pojo) {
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

        if (pojo.isPermissionPrompt) {
            titleView.setText(pojo.getName());
            subtitleView.setText(pojo.parentFolder);
            subtitleView.setVisibility(View.VISIBLE);
        } else {
            displayHighlighted(pojo.normalizedName, pojo.getName(), fuzzyScore, titleView, context);
            String subtitle = buildSubtitle(context);
            subtitleView.setText(subtitle);
            subtitleView.setVisibility(View.VISIBLE);
        }

        if (!isHideIcons(context)) {
            int iconRes = getIconRes();
            Drawable drawable = ContextCompat.getDrawable(context, iconRes);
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

    @NonNull
    private String buildSubtitle(@NonNull Context context) {
        if (pojo.isDirectory) {
            return context.getString(R.string.files_folder_subtitle, pojo.parentFolder);
        }
        String size = FilesProvider.formatFileSize(pojo.sizeBytes);
        CharSequence relTime = DateUtils.getRelativeTimeSpanString(
                pojo.lastModified,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS,
                DateUtils.FORMAT_ABBREV_RELATIVE
        );
        return pojo.parentFolder + " • " + size + " • " + relTime;
    }

    private int getIconRes() {
        if (pojo.isPermissionPrompt) {
            return R.drawable.setting_info;
        }
        if (pojo.isDirectory) {
            return R.drawable.setting_storage;
        }
        if (pojo.mimeType.startsWith("audio/")) {
            return R.drawable.setting_volume;
        }
        if (pojo.mimeType.startsWith("image/") || pojo.mimeType.startsWith("video/")) {
            return R.drawable.setting_display;
        }
        if (pojo.extension.equals("apk")) {
            return R.drawable.setting_apps;
        }
        return R.drawable.setting_storage;
    }

    @Override
    protected boolean shouldNotifyLaunchOccurred() {
        return !pojo.isDirectory && !pojo.isPermissionPrompt;
    }

    @Override
    protected boolean canAddToHistory() {
        return !pojo.isDirectory && !pojo.isPermissionPrompt;
    }

    @Override
    protected boolean canHaveCustomIcon(Context context, IconPack iconPack) {
        return false;
    }

    @Override
    protected void doLaunch(Context context, View v) {
        if (pojo.isPermissionPrompt) {
            Permission.requestStorageAccess(context, new Permission.PermissionResultListener() {
                @Override
                public void onGranted() {
                    KissApplication.getApplication(context).getDataHandler().reload(ProviderName.FILES);
                }
            });
            return;
        }

        if (pojo.isDirectory) {
            if (context instanceof MainActivity) {
                MainActivity activity = (MainActivity) context;
                String nextQuery = ".f " + pojo.relativePath + "/";
                activity.searchEditText.setText(nextQuery);
                activity.searchEditText.setSelection(nextQuery.length());
                activity.showKeyboard();
            }
            return;
        }

        openFile(context, false);
    }

    private void openFile(@NonNull Context context, boolean chooser) {
        File file = new File(pojo.path);
        if (!file.exists()) {
            Toast.makeText(context, R.string.files_not_found, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(uri, pojo.mimeType);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            if (chooser) {
                Intent chooserIntent = Intent.createChooser(intent, context.getString(R.string.files_menu_open_with));
                chooserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(chooserIntent);
            } else {
                context.startActivity(intent);
            }
        } catch (ActivityNotFoundException | IllegalArgumentException e) {
            Log.w(TAG, "Unable to open file: " + pojo.path, e);
            Toast.makeText(context, R.string.files_no_app, Toast.LENGTH_SHORT).show();
        }
    }

    private void shareFile(@NonNull Context context) {
        File file = new File(pojo.path);
        if (!file.exists()) {
            Toast.makeText(context, R.string.files_not_found, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType(pojo.mimeType);
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(intent, context.getString(R.string.files_menu_share));
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
        } catch (ActivityNotFoundException | IllegalArgumentException e) {
            Log.w(TAG, "Unable to share file: " + pojo.path, e);
            Toast.makeText(context, R.string.files_no_app, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void buildPopupMenu(Context context, ArrayAdapter<ListPopup.Item> adapter) {
        if (!pojo.isPermissionPrompt && !pojo.isDirectory) {
            adapter.add(new ListPopup.Item(context, R.string.files_menu_open_with));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_share));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_copy_path));
        } else if (pojo.isDirectory) {
            adapter.add(new ListPopup.Item(context, R.string.files_menu_copy_path));
        }
        super.buildPopupMenu(context, adapter);
    }

    @Override
    protected boolean popupMenuClickHandler(Context context, RecordAdapter parent, int stringId, View parentView) {
        if (stringId == R.string.files_menu_open_with) {
            openFile(context, true);
            return true;
        } else if (stringId == R.string.files_menu_share) {
            shareFile(context);
            return true;
        } else if (stringId == R.string.files_menu_copy_path) {
            ClipboardUtils.setClipboard(context, pojo.path);
            Toast.makeText(context, R.string.files_path_copied, Toast.LENGTH_SHORT).show();
            return true;
        }
        return super.popupMenuClickHandler(context, parent, stringId, parentView);
    }

    @Override
    protected boolean isAllowedAsFavorite() {
        return !pojo.isPermissionPrompt && !pojo.isDirectory;
    }

    @Override
    protected boolean canRemoveFromHistory(Context context) {
        return !pojo.isPermissionPrompt && !pojo.isDirectory;
    }
}
