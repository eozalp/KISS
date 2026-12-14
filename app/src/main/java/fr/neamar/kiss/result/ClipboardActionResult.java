package fr.neamar.kiss.result;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.preference.PreferenceManager;

import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.R;
import fr.neamar.kiss.dataprovider.simpleprovider.SearchProvider;
import fr.neamar.kiss.icons.IconPack;
import fr.neamar.kiss.pojo.ClipboardActionPojo;
import fr.neamar.kiss.pojo.SearchPojo;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

public class ClipboardActionResult extends Result<ClipboardActionPojo> {
    private static final String TAG = ClipboardActionResult.class.getSimpleName();

    ClipboardActionResult(@NonNull ClipboardActionPojo pojo) {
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
        if (pojo.previewText.isEmpty()) {
            subtitleView.setVisibility(View.GONE);
            quick1.setVisibility(View.GONE);
        } else {
            subtitleView.setText(pojo.previewText);
            subtitleView.setVisibility(View.VISIBLE);
            quick1.setImageResource(R.drawable.ic_action_peek);
            quick1.setColorFilter(getThemeFillColor(context), PorterDuff.Mode.SRC_IN);
            quick1.setVisibility(View.VISIBLE);
            quick1.setOnClickListener(v -> fr.neamar.kiss.ui.QuickLookSheet.showTextPeek(
                    context, pojo.getName(), pojo.previewText, null));
        }
        quick2.setVisibility(View.GONE);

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
    protected boolean shouldNotifyLaunchOccurred() {
        return pojo.actionType != ClipboardActionPojo.ActionType.PASTE_TO_SEARCH
                && pojo.actionType != ClipboardActionPojo.ActionType.CLEAR
                && pojo.actionType != ClipboardActionPojo.ActionType.EMPTY;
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
        switch (pojo.actionType) {
            case EMPTY:
                return;
            case PASTE_TO_SEARCH:
                if (context instanceof MainActivity) {
                    MainActivity activity = (MainActivity) context;
                    activity.searchEditText.setText(pojo.rawClipText);
                    activity.searchEditText.setSelection(pojo.rawClipText.length());
                    activity.showKeyboard();
                }
                return;
            case OPEN_URL: {
                String url = pojo.rawClipText.trim();
                if (!url.startsWith("http://") && !url.startsWith("https://")) {
                    url = "https://" + url;
                }
                startSafely(context, new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                return;
            }
            case CALL:
                startSafely(context, new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(pojo.rawClipText))));
                return;
            case SMS:
                startSafely(context, new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(pojo.rawClipText))));
                return;
            case EMAIL:
                startSafely(context, new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(pojo.rawClipText))));
                return;
            case WEB_SEARCH: {
                SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(context);
                SearchPojo searchPojo = SearchProvider.getDefaultSearch(pojo.rawClipText, context, prefs);
                if (searchPojo != null && context instanceof MainActivity) {
                    Result.fromPojo((MainActivity) context, searchPojo).fastLaunch(context, v);
                }
                return;
            }
            case SHARE: {
                Intent share = new Intent(Intent.ACTION_SEND);
                share.setType("text/plain");
                share.putExtra(Intent.EXTRA_TEXT, pojo.rawClipText);
                Intent chooser = Intent.createChooser(share, context.getString(R.string.clip_action_share));
                startSafely(context, chooser);
                return;
            }
            case CLEAR:
                ClipboardUtils.clearClipboard(context);
                Toast.makeText(context, R.string.clip_cleared, Toast.LENGTH_SHORT).show();
                if (context instanceof MainActivity) {
                    ((MainActivity) context).updateSearchRecords(true, ".v");
                }
                return;
        }
    }

    private void startSafely(@NonNull Context context, @NonNull Intent intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Log.w(TAG, "Unable to launch clipboard action", e);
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
