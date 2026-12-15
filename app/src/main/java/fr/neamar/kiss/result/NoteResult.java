package fr.neamar.kiss.result;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.net.Uri;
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

import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.R;
import fr.neamar.kiss.adapter.RecordAdapter;
import fr.neamar.kiss.command.NotesStore;
import fr.neamar.kiss.icons.IconPack;
import fr.neamar.kiss.pojo.NotePojo;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

public class NoteResult extends Result<NotePojo> {
    NoteResult(@NonNull NotePojo pojo) {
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

        if (pojo.isCaptureAction || pojo.isEmptyNotice) {
            titleView.setText(pojo.getName());
            quick1.setVisibility(View.GONE);
            quick2.setVisibility(View.GONE);
        } else {
            displayHighlighted(pojo.normalizedName, pojo.getName(), fuzzyScore, titleView, context);
            int tint = getThemeFillColor(context);
            quick1.setImageResource(R.drawable.ic_action_peek);
            quick1.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
            quick1.setVisibility(View.VISIBLE);
            quick1.setOnClickListener(v -> fr.neamar.kiss.ui.QuickLookSheet.showTextPeek(
                    context, pojo.timestamp.isEmpty() ? "Note" : pojo.timestamp, pojo.noteText, null));

            quick2.setImageResource(R.drawable.ic_action_share);
            quick2.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
            quick2.setVisibility(View.VISIBLE);
            quick2.setOnClickListener(v -> {
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, pojo.noteText);
                Intent chooser = Intent.createChooser(share, context.getString(R.string.files_menu_share));
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(chooser);
            });
        }

        if (pojo.timestamp.isEmpty()) {
            subtitleView.setVisibility(View.GONE);
        } else {
            subtitleView.setText(pojo.timestamp);
            subtitleView.setVisibility(View.VISIBLE);
        }

        if (!isHideIcons(context)) {
            int iconRes = pojo.isCaptureAction ? R.drawable.ic_check : R.drawable.ic_functions;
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

    @Override
    protected boolean shouldNotifyLaunchOccurred() {
        return false;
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
        if (pojo.isCaptureAction) {
            if (NotesStore.appendNote(context, pojo.noteText)) {
                Toast.makeText(context, R.string.notes_saved_toast, Toast.LENGTH_SHORT).show();
                if (context instanceof MainActivity) {
                    MainActivity activity = (MainActivity) context;
                    activity.searchEditText.setText(".i");
                    activity.searchEditText.setSelection(2);
                }
            }
            return;
        }

        ClipboardUtils.setClipboard(context, pojo.noteText);
        Toast.makeText(context, R.string.notes_copied_toast, Toast.LENGTH_SHORT).show();
    }

    @Override
    protected void buildPopupMenu(Context context, ArrayAdapter<ListPopup.Item> adapter) {
        if (!pojo.isCaptureAction && !pojo.isEmptyNotice) {
            adapter.add(new ListPopup.Item(context, R.string.files_menu_peek));
            adapter.add(new ListPopup.Item(context, R.string.files_menu_share));
            adapter.add(new ListPopup.Item(context, R.string.notes_menu_open_file));
            adapter.add(new ListPopup.Item(context, R.string.notes_menu_delete));
        }
        super.buildPopupMenu(context, adapter);
    }

    @Override
    protected boolean popupMenuClickHandler(Context context, RecordAdapter parent, int stringId, View parentView) {
        if (stringId == R.string.files_menu_peek) {
            fr.neamar.kiss.ui.QuickLookSheet.showTextPeek(context, pojo.timestamp.isEmpty() ? "Note" : pojo.timestamp, pojo.noteText, null);
            return true;
        } else if (stringId == R.string.files_menu_share) {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT, pojo.noteText);
            Intent chooser = Intent.createChooser(share, context.getString(R.string.files_menu_share));
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
            return true;
        } else if (stringId == R.string.notes_menu_open_file) {
            File file = NotesStore.getNotesFile(context);
            if (file.exists()) {
                try {
                    Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
                    Intent viewIntent = new Intent(Intent.ACTION_VIEW);
                    viewIntent.setDataAndType(uri, "text/plain");
                    viewIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(viewIntent);
                } catch (ActivityNotFoundException | IllegalArgumentException e) {
                    Toast.makeText(context, R.string.files_no_app, Toast.LENGTH_SHORT).show();
                }
            }
            return true;
        } else if (stringId == R.string.notes_menu_delete) {
            if (NotesStore.deleteNote(context, pojo.lineIndex)) {
                parent.removeResult(this);
                Toast.makeText(context, R.string.notes_deleted_toast, Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        return super.popupMenuClickHandler(context, parent, stringId, parentView);
    }

    @NonNull
    @Override
    public java.util.List<QuickAction> getQuickActions(@NonNull Context context, @androidx.annotation.Nullable View anchorView) {
        if (pojo.isCaptureAction || pojo.isEmptyNotice) {
            return super.getQuickActions(context, anchorView);
        }
        java.util.List<QuickAction> actions = new java.util.ArrayList<>();
        actions.add(new QuickAction('p', R.drawable.ic_action_peek, context.getString(R.string.files_menu_peek),
                () -> fr.neamar.kiss.ui.QuickLookSheet.showTextPeek(
                        context, pojo.timestamp.isEmpty() ? "Note" : pojo.timestamp, pojo.noteText, null)));
        actions.add(new QuickAction('c', R.drawable.ic_smart_copy, context.getString(R.string.files_peek_copy), () -> {
            ClipboardUtils.setClipboard(context, pojo.noteText);
            Toast.makeText(context, R.string.notes_copied_toast, Toast.LENGTH_SHORT).show();
        }));
        actions.add(new QuickAction('a', R.drawable.ic_smart_bolt, context.getString(R.string.peek_pipe_title),
                () -> fr.neamar.kiss.ui.QuickLookTools.showActionPipeDialog(context, pojo.noteText)));
        actions.add(new QuickAction('s', R.drawable.ic_action_share, context.getString(R.string.files_menu_share), () -> {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_TEXT, pojo.noteText);
            Intent chooser = Intent.createChooser(share, context.getString(R.string.files_menu_share));
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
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
