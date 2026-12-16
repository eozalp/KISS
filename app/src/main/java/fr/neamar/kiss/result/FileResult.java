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
    private boolean lastLaunchWasSelectionToggle = false;

    FileResult(@NonNull FilePojo pojo) {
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

        view.setTranslationX(0f);
        view.setAlpha(1f);

        boolean isSelected = !pojo.isPermissionPrompt && (context instanceof MainActivity)
                && ((MainActivity) context).isFileSelected(pojo.path);

        if (pojo.isPermissionPrompt) {
            titleView.setText(pojo.getName());
            subtitleView.setText(pojo.parentFolder);
            subtitleView.setVisibility(View.VISIBLE);
            quick1.setVisibility(View.GONE);
            quick2.setVisibility(View.GONE);
            iconView.setOnClickListener(null);
            view.setOnTouchListener(null);
        } else {
            displayHighlighted(pojo.normalizedName, pojo.getName(), fuzzyScore, titleView, context);
            String subtitle = buildSubtitle(context);
            subtitleView.setText(subtitle);
            subtitleView.setVisibility(View.VISIBLE);

            if (isSelected) {
                view.setAlpha(0.84f);
            }

            int iconTint = getThemeFillColor(context);
            if (pojo.isDirectory) {
                quick1.setImageResource(R.drawable.ic_shortcut_pin);
                quick1.setColorFilter(iconTint, PorterDuff.Mode.SRC_IN);
                quick1.setVisibility(View.VISIBLE);
                quick1.setOnClickListener(v -> togglePinFolder(context));

                quick2.setImageResource(R.drawable.ic_action_share);
                quick2.setColorFilter(iconTint, PorterDuff.Mode.SRC_IN);
                quick2.setVisibility(View.VISIBLE);
                quick2.setOnClickListener(v -> fr.neamar.kiss.command.FileBeamServer.showFolderGalleryDialog(
                        context, new File(pojo.path)));
            } else {
                quick1.setImageResource(R.drawable.ic_action_peek);
                quick1.setColorFilter(iconTint, PorterDuff.Mode.SRC_IN);
                quick1.setVisibility(View.VISIBLE);
                quick1.setOnClickListener(v -> fr.neamar.kiss.ui.QuickLookSheet.showFilePeek(
                        context, new File(pojo.path), pojo.mimeType,
                        () -> openFile(context, false),
                        () -> shareFile(context)));

                quick2.setImageResource(R.drawable.ic_action_share);
                quick2.setColorFilter(iconTint, PorterDuff.Mode.SRC_IN);
                quick2.setVisibility(View.VISIBLE);
                quick2.setOnClickListener(v -> shareFile(context));
            }

            // Zero-pixel left-icon multi-select (works for both files and folders)
            iconView.setOnClickListener(v -> {
                if (context instanceof MainActivity) {
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                    ((MainActivity) context).toggleFileSelection(pojo.path);
                }
            });

            // Directional Micro-Swipe kinematics (Right = Select / Copy, Left = Peek / Soft-Delete Undo)
            attachMicroSwipe(context, view);
        }

        if (!isHideIcons(context)) {
            int iconRes = isSelected ? R.drawable.ic_check : getIconRes();
            Drawable drawable = ContextCompat.getDrawable(context, iconRes);
            if (drawable != null) {
                drawable = drawable.mutate();
                int tint = isSelected ? getThemeFillColor(context) : getIconTint(context);
                drawable.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
                iconView.setImageDrawable(drawable);
            }
            iconView.setVisibility(View.VISIBLE);
        } else {
            iconView.setImageDrawable(null);
            iconView.setVisibility(View.GONE);
        }

        return view;
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void attachMicroSwipe(@NonNull Context context, @NonNull View rowView) {
        if (!(context instanceof MainActivity)) {
            rowView.setOnTouchListener(null);
            return;
        }
        final MainActivity activity = (MainActivity) context;
        final float density = context.getResources().getDisplayMetrics().density;
        final int touchSlop = android.view.ViewConfiguration.get(context).getScaledTouchSlop();
        final float shortRightPx = 46f * density;
        final float longRightPx = 115f * density;
        final float shortLeftPx = -50f * density;
        final float longLeftPx = -125f * density;

        final float[] startXY = new float[2];
        final boolean[] swiping = new boolean[1];
        final boolean[] crossedLong = new boolean[1];

        rowView.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    startXY[0] = ev.getRawX();
                    startXY[1] = ev.getRawY();
                    swiping[0] = false;
                    crossedLong[0] = false;
                    return false;
                case android.view.MotionEvent.ACTION_MOVE: {
                    float dx = ev.getRawX() - startXY[0];
                    float dy = ev.getRawY() - startXY[1];
                    if (!swiping[0]) {
                        if (Math.abs(dx) > touchSlop && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                            swiping[0] = true;
                            if (v.getParent() != null) {
                                v.getParent().requestDisallowInterceptTouchEvent(true);
                            }
                        } else {
                            return false;
                        }
                    }
                    float clamped = Math.max(-145f * density, Math.min(145f * density, dx * 0.6f));
                    v.setTranslationX(clamped);
                    if (!crossedLong[0] && (dx > longRightPx || dx < longLeftPx)) {
                        crossedLong[0] = true;
                        v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                    }
                    return true;
                }
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL: {
                    if (!swiping[0]) {
                        return false;
                    }
                    float dx = ev.getRawX() - startXY[0];
                    v.animate().translationX(0f).setDuration(140L).start();
                    if (ev.getActionMasked() == android.view.MotionEvent.ACTION_UP) {
                        if (dx >= longRightPx) {
                            v.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                            activity.stageSingleFileCopy(new File(pojo.path));
                        } else if (dx >= shortRightPx) {
                            v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                            activity.toggleFileSelection(pojo.path);
                        } else if (dx <= longLeftPx) {
                            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                            activity.softDeleteSingleFile(new File(pojo.path));
                        } else if (dx <= shortLeftPx) {
                            v.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                            if (pojo.isDirectory) {
                                fr.neamar.kiss.command.FileBeamServer.showFolderGalleryDialog(
                                        context, new File(pojo.path));
                            } else {
                                fr.neamar.kiss.ui.QuickLookSheet.showFilePeek(
                                        context, new File(pojo.path), pojo.mimeType,
                                        () -> openFile(context, false),
                                        () -> shareFile(context));
                            }
                        }
                    }
                    swiping[0] = false;
                    return true;
                }
                default:
                    return false;
            }
        });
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
            return R.drawable.ic_file_folder;
        }
        switch (pojo.extension) {
            case "pdf":
                return R.drawable.ic_file_pdf;
            case "doc":
            case "docx":
            case "txt":
            case "md":
            case "rtf":
            case "odt":
            case "xls":
            case "xlsx":
            case "csv":
            case "ppt":
            case "pptx":
            case "epub":
                return R.drawable.ic_file_doc;
            case "zip":
            case "tar":
            case "gz":
            case "tgz":
            case "7z":
            case "rar":
            case "bz2":
            case "xz":
                return R.drawable.ic_file_archive;
            case "apk":
            case "apks":
            case "xapk":
                return R.drawable.ic_file_apk;
            case "json":
            case "xml":
            case "yaml":
            case "yml":
            case "html":
            case "css":
            case "js":
            case "ts":
            case "java":
            case "kt":
            case "py":
            case "sh":
            case "c":
            case "cpp":
            case "h":
                return R.drawable.ic_file_code;
            default:
                break;
        }
        if (pojo.mimeType.startsWith("image/")) {
            return R.drawable.ic_file_image;
        }
        if (pojo.mimeType.startsWith("video/")) {
            return R.drawable.ic_file_video;
        }
        if (pojo.mimeType.startsWith("audio/")) {
            return R.drawable.ic_file_audio;
        }
        return R.drawable.ic_file_generic;
    }

    private int getIconTint(@NonNull Context context) {
        if (pojo.isPermissionPrompt) {
            return getThemeFillColor(context);
        }
        if (pojo.isDirectory) {
            return 0xFFD98A2B; // Warm Amber folder
        }
        switch (pojo.extension) {
            case "pdf":
                return 0xFFE05A47; // Soft Coral PDF
            case "doc":
            case "docx":
            case "txt":
            case "md":
            case "rtf":
            case "odt":
            case "xls":
            case "xlsx":
            case "csv":
            case "ppt":
            case "pptx":
            case "epub":
                return 0xFF3A7BD5; // Ocean Blue Docs
            case "zip":
            case "tar":
            case "gz":
            case "tgz":
            case "7z":
            case "rar":
            case "bz2":
            case "xz":
                return 0xFF8D6E63; // Warm Taupe Archive
            case "apk":
            case "apks":
            case "xapk":
                return 0xFF3DAA63; // Android Green APK
            case "json":
            case "xml":
            case "yaml":
            case "yml":
            case "html":
            case "css":
            case "js":
            case "ts":
            case "java":
            case "kt":
            case "py":
            case "sh":
            case "c":
            case "cpp":
            case "h":
                return 0xFF2E99B0; // Cyan Code
            default:
                break;
        }
        if (pojo.mimeType.startsWith("image/")) {
            return 0xFF2E9E76; // Emerald Image
        }
        if (pojo.mimeType.startsWith("video/")) {
            return 0xFF8B63D8; // Soft Purple Video
        }
        if (pojo.mimeType.startsWith("audio/")) {
            return 0xFFD98A2B; // Warm Amber Audio
        }
        return getThemeFillColor(context);
    }

    @Override
    public Drawable getGridIcon(@NonNull Context context) {
        Drawable drawable = ContextCompat.getDrawable(context, getIconRes());
        if (drawable != null) {
            drawable = drawable.mutate();
            drawable.setColorFilter(getIconTint(context), PorterDuff.Mode.SRC_IN);
        }
        return drawable;
    }

    @Override
    protected boolean shouldNotifyLaunchOccurred() {
        return !lastLaunchWasSelectionToggle && !pojo.isDirectory && !pojo.isPermissionPrompt;
    }

    @Override
    protected boolean canAddToHistory() {
        return !lastLaunchWasSelectionToggle && !pojo.isDirectory && !pojo.isPermissionPrompt;
    }

    @Override
    protected boolean canHaveCustomIcon(Context context, IconPack iconPack) {
        return false;
    }

    @Override
    protected void doLaunch(Context context, View v) {
        lastLaunchWasSelectionToggle = false;
        if (pojo.isPermissionPrompt) {
            Permission.requestStorageAccess(context, new Permission.PermissionResultListener() {
                @Override
                public void onGranted() {
                    KissApplication.getApplication(context).getDataHandler().reload(ProviderName.FILES);
                }
            });
            return;
        }

        if (context instanceof MainActivity && ((MainActivity) context).hasSelectedFiles()) {
            lastLaunchWasSelectionToggle = true;
            ((MainActivity) context).toggleFileSelection(pojo.path);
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

        if (androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean("files-preview-on-tap", true)) {
            fr.neamar.kiss.ui.QuickLookSheet.showFilePeek(
                    context, new File(pojo.path), pojo.mimeType,
                    () -> openFile(context, false),
                    () -> shareFile(context));
        } else {
            openFile(context, false);
        }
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
            adapter.add(new ListPopup.Item(context, R.string.files_menu_select));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_peek));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_beam));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_open_with));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_share));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_move));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_copy));
            if ("zip".equals(pojo.extension)) {
                adapter.add(new ListPopup.Item(context, R.string.files_menu_extract));
            } else {
                adapter.add(new ListPopup.Item(context, R.string.files_menu_zip));
            }
            adapter.add(new ListPopup.Item(context, R.string.files_menu_details));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_rename));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_copy_name));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_copy_path));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_delete));
        } else if (pojo.isDirectory) {
            adapter.add(new ListPopup.Item(context, R.string.files_menu_beam_folder));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_pin_folder));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_new_folder));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_details));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_copy_path));
        }
        super.buildPopupMenu(context, adapter);
    }

    @Override
    protected boolean popupMenuClickHandler(Context context, RecordAdapter parent, int stringId, View parentView) {
        if (stringId == R.string.files_menu_select) {
            if (context instanceof MainActivity) {
                ((MainActivity) context).toggleFileSelection(pojo.path);
            }
            return true;
        } else if (stringId == R.string.files_menu_beam_folder) {
            fr.neamar.kiss.command.FileBeamServer.showFolderGalleryDialog(context, new File(pojo.path));
            return true;
        } else if (stringId == R.string.files_menu_peek) {
            fr.neamar.kiss.ui.QuickLookSheet.showFilePeek(
                    context, new File(pojo.path), pojo.mimeType,
                    () -> openFile(context, false),
                    () -> shareFile(context));
            return true;
        } else if (stringId == R.string.files_menu_beam) {
            fr.neamar.kiss.command.FileBeamServer.showBeamDialog(context, new File(pojo.path), pojo.mimeType);
            return true;
        } else if (stringId == R.string.files_menu_move) {
            showTransferDialog(context, parent, true);
            return true;
        } else if (stringId == R.string.files_menu_copy) {
            showTransferDialog(context, parent, false);
            return true;
        } else if (stringId == R.string.files_menu_zip) {
            compressToZip(context);
            return true;
        } else if (stringId == R.string.files_menu_extract) {
            extractZip(context);
            return true;
        } else if (stringId == R.string.files_menu_pin_folder) {
            togglePinFolder(context);
            return true;
        } else if (stringId == R.string.files_menu_new_folder) {
            showNewFolderDialog(context);
            return true;
        } else if (stringId == R.string.files_menu_open_with) {
            openFile(context, true);
            return true;
        } else if (stringId == R.string.files_menu_share) {
            shareFile(context);
            return true;
        } else if (stringId == R.string.files_menu_details) {
            showDetailsDialog(context);
            return true;
        } else if (stringId == R.string.files_menu_rename) {
            showRenameDialog(context);
            return true;
        } else if (stringId == R.string.files_menu_copy_name) {
            ClipboardUtils.setClipboard(context, pojo.getName());
            Toast.makeText(context, R.string.files_name_copied, Toast.LENGTH_SHORT).show();
            return true;
        } else if (stringId == R.string.files_menu_copy_path) {
            ClipboardUtils.setClipboard(context, pojo.path);
            Toast.makeText(context, R.string.files_path_copied, Toast.LENGTH_SHORT).show();
            return true;
        } else if (stringId == R.string.files_menu_delete) {
            showDeleteDialog(context, parent);
            return true;
        }
        return super.popupMenuClickHandler(context, parent, stringId, parentView);
    }

    private void showDetailsDialog(@NonNull Context context) {
        CharSequence modified = DateUtils.formatDateTime(
                context,
                pojo.lastModified,
                DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME | DateUtils.FORMAT_SHOW_YEAR
        );
        String msg = context.getString(
                R.string.files_details_message,
                pojo.path,
                pojo.isDirectory ? "Folder" : FilesProvider.formatFileSize(pojo.sizeBytes),
                pojo.mimeType,
                modified
        );
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(pojo.getName())
                .setMessage(msg)
                .setPositiveButton(android.R.string.ok, null)
                .setNeutralButton(R.string.files_menu_copy_path, (d, w) -> {
                    ClipboardUtils.setClipboard(context, pojo.path);
                    Toast.makeText(context, R.string.files_path_copied, Toast.LENGTH_SHORT).show();
                })
                .show();
    }

    private void showRenameDialog(@NonNull Context context) {
        android.widget.EditText input = new android.widget.EditText(context);
        input.setText(pojo.getName());
        input.setSingleLine(true);
        int pad = fr.neamar.kiss.utils.DrawableUtils.dpToPx(context, 20);
        android.widget.FrameLayout container = new android.widget.FrameLayout(context);
        container.setPadding(pad, pad / 2, pad, 0);
        container.addView(input);

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(R.string.files_menu_rename)
                .setView(container)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String newName = input.getText().toString().trim();
                    if (newName.isEmpty() || newName.contains("/")) {
                        return;
                    }
                    File src = new File(pojo.path);
                    File dst = new File(src.getParentFile(), newName);
                    if (src.renameTo(dst)) {
                        Toast.makeText(context, R.string.files_renamed_toast, Toast.LENGTH_SHORT).show();
                        KissApplication.getApplication(context).getDataHandler().reload(ProviderName.FILES);
                    } else {
                        Toast.makeText(context, R.string.files_rename_failed, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showDeleteDialog(@NonNull Context context, @NonNull RecordAdapter parent) {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(R.string.files_delete_title)
                .setMessage(context.getString(R.string.files_delete_confirm, pojo.getName()))
                .setPositiveButton(R.string.files_menu_delete, (d, w) -> {
                    File file = new File(pojo.path);
                    if (file.delete()) {
                        parent.removeResult(this);
                        KissApplication.getApplication(context).getDataHandler().reload(ProviderName.FILES);
                        Toast.makeText(context, R.string.files_deleted_toast, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(context, R.string.files_delete_failed, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void togglePinFolder(@NonNull Context context) {
        android.content.SharedPreferences prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context);
        java.util.Set<String> current = new java.util.HashSet<>(
                prefs.getStringSet(FilesProvider.PREF_PINNED_FOLDERS, java.util.Collections.emptySet()));
        boolean pinned;
        if (current.contains(pojo.relativePath)) {
            current.remove(pojo.relativePath);
            pinned = false;
        } else {
            current.add(pojo.relativePath);
            pinned = true;
        }
        prefs.edit().putStringSet(FilesProvider.PREF_PINNED_FOLDERS, current).apply();
        Toast.makeText(context, pinned ? R.string.files_folder_pinned : R.string.files_folder_unpinned, Toast.LENGTH_SHORT).show();
    }

    private void showNewFolderDialog(@NonNull Context context) {
        android.widget.EditText input = new android.widget.EditText(context);
        input.setHint(R.string.files_new_folder_hint);
        input.setSingleLine(true);
        int pad = fr.neamar.kiss.utils.DrawableUtils.dpToPx(context, 20);
        android.widget.FrameLayout container = new android.widget.FrameLayout(context);
        container.setPadding(pad, pad / 2, pad, 0);
        container.addView(input);

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(R.string.files_menu_new_folder)
                .setView(container)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty() || name.contains("/")) return;
                    File created = new File(pojo.path, name);
                    if (created.mkdirs()) {
                        Toast.makeText(context, R.string.files_folder_created, Toast.LENGTH_SHORT).show();
                        KissApplication.getApplication(context).getDataHandler().reload(ProviderName.FILES);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showTransferDialog(@NonNull Context context, @NonNull RecordAdapter parent, boolean isMove) {
        File root = android.os.Environment.getExternalStorageDirectory();
        java.util.List<File> targets = new java.util.ArrayList<>();
        android.content.SharedPreferences prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context);
        java.util.Set<String> pinned = prefs.getStringSet(FilesProvider.PREF_PINNED_FOLDERS, java.util.Collections.emptySet());
        if (pinned != null) {
            for (String rel : pinned) {
                File f = new File(root, rel);
                if (f.isDirectory()) targets.add(f);
            }
        }
        String[] common = new String[]{"Download", "Documents", "Pictures", "Music", "Movies", "DCIM"};
        for (String name : common) {
            File f = new File(root, name);
            if (f.isDirectory() && !targets.contains(f)) {
                targets.add(f);
            }
        }
        String[] labels = new String[targets.size()];
        for (int i = 0; i < targets.size(); i++) {
            labels[i] = targets.get(i).getName();
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(isMove ? R.string.files_menu_move : R.string.files_menu_copy)
                .setItems(labels, (d, which) -> {
                    File src = new File(pojo.path);
                    File dst = new File(targets.get(which), src.getName());
                    boolean ok = copyFileBytes(src, dst);
                    if (ok && isMove) {
                        if (src.delete()) {
                            parent.removeResult(this);
                        }
                    }
                    if (ok) {
                        KissApplication.getApplication(context).getDataHandler().reload(ProviderName.FILES);
                        Toast.makeText(context, isMove ? R.string.files_moved_toast : R.string.files_copied_toast, Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(context, R.string.files_transfer_failed, Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    private static boolean copyFileBytes(@NonNull File src, @NonNull File dst) {
        if (src.equals(dst)) return false;
        try (java.io.InputStream in = new java.io.BufferedInputStream(new java.io.FileInputStream(src));
             java.io.OutputStream out = new java.io.BufferedOutputStream(new java.io.FileOutputStream(dst))) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return true;
        } catch (java.io.IOException e) {
            Log.w(TAG, "File transfer failed", e);
            return false;
        }
    }

    private void compressToZip(@NonNull Context context) {
        File src = new File(pojo.path);
        File zipFile = new File(src.getParentFile(), src.getName() + ".zip");
        try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(
                new java.io.BufferedOutputStream(new java.io.FileOutputStream(zipFile)));
             java.io.InputStream in = new java.io.BufferedInputStream(new java.io.FileInputStream(src))) {
            zos.putNextEntry(new java.util.zip.ZipEntry(src.getName()));
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                zos.write(buf, 0, n);
            }
            zos.closeEntry();
            KissApplication.getApplication(context).getDataHandler().reload(ProviderName.FILES);
            Toast.makeText(context, context.getString(R.string.files_zipped_toast, zipFile.getName()), Toast.LENGTH_SHORT).show();
        } catch (java.io.IOException e) {
            Toast.makeText(context, R.string.files_transfer_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void extractZip(@NonNull Context context) {
        File src = new File(pojo.path);
        String baseName = src.getName().replaceAll("(?i)\\.zip$", "");
        File outDir = new File(src.getParentFile(), baseName);
        if (!outDir.exists() && !outDir.mkdirs()) {
            Toast.makeText(context, R.string.files_transfer_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
                new java.io.BufferedInputStream(new java.io.FileInputStream(src)))) {
            String canonicalDest = outDir.getCanonicalPath() + File.separator;
            java.util.zip.ZipEntry entry;
            byte[] buf = new byte[16 * 1024];
            while ((entry = zis.getNextEntry()) != null) {
                File outFile = new File(outDir, entry.getName());
                if (!outFile.getCanonicalPath().startsWith(canonicalDest)) {
                    continue; // Zip-Slip guard
                }
                if (entry.isDirectory()) {
                    //noinspection ResultOfMethodCallIgnored
                    outFile.mkdirs();
                } else {
                    File parentDir = outFile.getParentFile();
                    if (parentDir != null && !parentDir.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        parentDir.mkdirs();
                    }
                    try (java.io.OutputStream out = new java.io.BufferedOutputStream(new java.io.FileOutputStream(outFile))) {
                        int n;
                        while ((n = zis.read(buf)) > 0) {
                            out.write(buf, 0, n);
                        }
                    }
                }
                zis.closeEntry();
            }
            KissApplication.getApplication(context).getDataHandler().reload(ProviderName.FILES);
            Toast.makeText(context, context.getString(R.string.files_extracted_toast, outDir.getName()), Toast.LENGTH_SHORT).show();
        } catch (java.io.IOException e) {
            Toast.makeText(context, R.string.files_transfer_failed, Toast.LENGTH_SHORT).show();
        }
    }

    @NonNull
    @Override
    public java.util.List<QuickAction> getQuickActions(@NonNull Context context, @androidx.annotation.Nullable View anchorView) {
        java.util.List<QuickAction> actions = new java.util.ArrayList<>();
        if (pojo.isPermissionPrompt) {
            return super.getQuickActions(context, anchorView);
        }
        if (pojo.isDirectory) {
            actions.add(new QuickAction('o', R.drawable.ic_file_folder, context.getString(R.string.files_peek_open),
                    () -> doLaunch(context, anchorView)));
            actions.add(new QuickAction('p', R.drawable.ic_shortcut_pin, context.getString(R.string.files_menu_pin_folder),
                    () -> togglePinFolder(context)));
            actions.add(new QuickAction('b', R.drawable.ic_smart_beam, context.getString(R.string.files_menu_beam_folder),
                    () -> fr.neamar.kiss.command.FileBeamServer.showFolderGalleryDialog(context, new File(pojo.path))));
            return actions;
        }
        actions.add(new QuickAction('p', R.drawable.ic_action_peek, context.getString(R.string.files_menu_peek),
                () -> fr.neamar.kiss.ui.QuickLookSheet.showFilePeek(
                        context, new File(pojo.path), pojo.mimeType,
                        () -> openFile(context, false),
                        () -> shareFile(context))));
        actions.add(new QuickAction('o', R.drawable.ic_smart_open, context.getString(R.string.files_peek_open),
                () -> openFile(context, false)));
        actions.add(new QuickAction('w', R.drawable.setting_apps, context.getString(R.string.files_route_app_title),
                () -> fr.neamar.kiss.ui.QuickLookTools.showDirectFileAppPicker(context, new File(pojo.path), pojo.mimeType)));
        actions.add(new QuickAction('s', R.drawable.ic_action_share, context.getString(R.string.files_menu_share),
                () -> shareFile(context)));
        actions.add(new QuickAction('b', R.drawable.ic_smart_beam, context.getString(R.string.files_menu_beam),
                () -> fr.neamar.kiss.command.FileBeamServer.showBeamDialog(context, new File(pojo.path), pojo.mimeType)));
        actions.add(new QuickAction('a', R.drawable.ic_smart_bolt, context.getString(R.string.peek_pipe_title),
                () -> fr.neamar.kiss.ui.QuickLookTools.showActionPipeDialog(context, pojo.path)));
        actions.add(new QuickAction('r', R.drawable.ic_smart_edit, context.getString(R.string.files_menu_rename),
                () -> showRenameDialog(context)));
        if (context instanceof MainActivity) {
            RecordAdapter adapter = ((MainActivity) context).adapter;
            actions.add(new QuickAction('m', R.drawable.ic_file_folder, context.getString(R.string.files_menu_move),
                    () -> showTransferDialog(context, adapter, true)));
            actions.add(new QuickAction('d', R.drawable.ic_smart_delete, context.getString(R.string.files_menu_delete),
                    () -> showDeleteDialog(context, adapter)));
        }
        return actions;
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
