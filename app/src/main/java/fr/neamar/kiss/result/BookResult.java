package fr.neamar.kiss.result;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import fr.neamar.kiss.R;
import fr.neamar.kiss.adapter.RecordAdapter;
import fr.neamar.kiss.epub.EpubReaderSheet;
import fr.neamar.kiss.epub.EpubReadingStore;
import fr.neamar.kiss.icons.IconPack;
import fr.neamar.kiss.pojo.BookPojo;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

/**
 * Renders and opens EPUB books & bookmarks from the .b Bookshelf domain straight into the
 * fullscreen modal EPUB reader (restoring exact chapter & scroll position).
 */
public class BookResult extends Result<BookPojo> {

    BookResult(@NonNull BookPojo pojo) {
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
            int iconRes = pojo.isBookmark ? R.drawable.ic_shortcut_pin : R.drawable.ic_file_doc;
            Drawable d = ContextCompat.getDrawable(context, iconRes);
            if (d != null) {
                d = d.mutate();
                d.setColorFilter(getThemeFillColor(context), PorterDuff.Mode.SRC_IN);
            }
            iconView.setImageDrawable(d);
            iconView.setVisibility(View.VISIBLE);
        } else {
            iconView.setImageDrawable(null);
            iconView.setVisibility(View.GONE);
        }

        return view;
    }

    @Override
    public Drawable getDrawable(Context context) {
        int iconRes = pojo.isBookmark ? R.drawable.ic_shortcut_pin : R.drawable.ic_file_doc;
        Drawable d = ContextCompat.getDrawable(context, iconRes);
        if (d != null) {
            d = d.mutate();
            d.setColorFilter(getThemeFillColor(context), PorterDuff.Mode.SRC_IN);
        }
        return d;
    }

    @Override
    public Drawable getGridIcon(@NonNull Context context) {
        return getDrawable(context);
    }

    @Override
    protected void doLaunch(Context context, View v) {
        File f = new File(pojo.filePath);
        if (pojo.isBookmark) {
            EpubReaderSheet.show(context, f, pojo.chapterIndex, pojo.scrollFraction);
        } else {
            EpubReaderSheet.show(context, f);
        }
    }

    @Override
    protected void buildPopupMenu(Context context, ArrayAdapter<ListPopup.Item> adapter) {
        if (pojo.isBookmark && pojo.bookmarkId != null) {
            adapter.add(new ListPopup.Item(context, R.string.epub_delete_bookmark));
        }
        super.buildPopupMenu(context, adapter);
    }

    @Override
    protected boolean popupMenuClickHandler(Context context, RecordAdapter parent, int stringId, View parentView) {
        if (stringId == R.string.epub_delete_bookmark && pojo.bookmarkId != null) {
            EpubReadingStore.removeBookmark(context, pojo.bookmarkId);
            parent.removeResult(this);
            Toast.makeText(context, R.string.epub_bookmarks_cleared, Toast.LENGTH_SHORT).show();
            return true;
        }
        return super.popupMenuClickHandler(context, parent, stringId, parentView);
    }

    @NonNull
    @Override
    public List<QuickAction> getQuickActions(@NonNull Context context, @Nullable View anchorView) {
        List<QuickAction> actions = new ArrayList<>();
        actions.add(new QuickAction('o', R.drawable.ic_action_peek, context.getString(R.string.epub_read_now),
                () -> doLaunch(context, anchorView)));
        if (pojo.isBookmark && pojo.bookmarkId != null) {
            actions.add(new QuickAction('d', R.drawable.ic_smart_delete, context.getString(R.string.epub_delete_bookmark), () -> {
                EpubReadingStore.removeBookmark(context, pojo.bookmarkId);
                Toast.makeText(context, R.string.epub_bookmarks_cleared, Toast.LENGTH_SHORT).show();
            }));
        }
        return actions;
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
    protected boolean isAllowedAsFavorite() {
        return !pojo.isBookmark;
    }

    @Override
    protected boolean canRemoveFromHistory(Context context) {
        return false;
    }
}
