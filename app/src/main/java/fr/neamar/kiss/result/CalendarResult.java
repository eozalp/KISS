package fr.neamar.kiss.result;

import android.content.ActivityNotFoundException;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.provider.CalendarContract;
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
import fr.neamar.kiss.dataprovider.simpleprovider.CalendarProvider;
import fr.neamar.kiss.icons.IconPack;
import fr.neamar.kiss.pojo.CalendarPojo;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.Permission;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

public class CalendarResult extends Result<CalendarPojo> {
    private static final String TAG = CalendarResult.class.getSimpleName();

    CalendarResult(@NonNull CalendarPojo pojo) {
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

        if (pojo.isPermissionPrompt || pojo.isCreateEvent || pojo.isEmptyNotice) {
            titleView.setText(pojo.getName());
            if (pojo.location.isEmpty()) {
                subtitleView.setVisibility(View.GONE);
            } else {
                subtitleView.setText(pojo.location);
                subtitleView.setVisibility(View.VISIBLE);
            }
        } else {
            displayHighlighted(pojo.normalizedName, pojo.getName(), fuzzyScore, titleView, context);
            subtitleView.setText(buildEventSubtitle(context));
            subtitleView.setVisibility(View.VISIBLE);
        }

        if (!isHideIcons(context)) {
            Drawable drawable = ContextCompat.getDrawable(context, R.drawable.ic_timer);
            if (drawable != null) {
                drawable = drawable.mutate();
                int tint = (!pojo.isPermissionPrompt && !pojo.isCreateEvent && !pojo.isEmptyNotice && pojo.calendarColor != 0)
                        ? pojo.calendarColor
                        : getThemeFillColor(context);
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

    @NonNull
    private String buildEventSubtitle(@NonNull Context context) {
        StringBuilder sb = new StringBuilder();
        if (pojo.allDay) {
            CharSequence dateStr = DateUtils.formatDateTime(
                    context,
                    pojo.beginMillis,
                    DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH | DateUtils.FORMAT_SHOW_WEEKDAY | DateUtils.FORMAT_ABBREV_WEEKDAY
            );
            sb.append(dateStr).append(" • ").append(context.getString(R.string.cal_all_day));
        } else {
            CharSequence dateStr = DateUtils.formatDateTime(
                    context,
                    pojo.beginMillis,
                    DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_ABBREV_MONTH | DateUtils.FORMAT_SHOW_TIME
            );
            sb.append(dateStr);
            String dur = CalendarProvider.formatDuration(pojo.beginMillis, pojo.endMillis);
            if (!dur.isEmpty()) {
                sb.append(" • ").append(dur);
            }
        }
        if (!pojo.location.isEmpty()) {
            sb.append(" • ").append(pojo.location);
        }
        return sb.toString();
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
            Permission.askPermission(Permission.PERMISSION_READ_CALENDAR, new Permission.PermissionResultListener());
            return;
        }
        if (pojo.isCreateEvent) {
            Intent insertIntent = new Intent(Intent.ACTION_INSERT);
            insertIntent.setData(CalendarContract.Events.CONTENT_URI);
            insertIntent.putExtra(CalendarContract.Events.TITLE, pojo.createTitle);
            insertIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startSafely(context, insertIntent);
            return;
        }

        Uri uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, pojo.eventId);
        Intent viewIntent = new Intent(Intent.ACTION_VIEW);
        viewIntent.setData(uri);
        viewIntent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, pojo.beginMillis);
        viewIntent.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, pojo.endMillis);
        viewIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startSafely(context, viewIntent);
    }

    private void startSafely(@NonNull Context context, @NonNull Intent intent) {
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Log.w(TAG, "No calendar app found", e);
            Toast.makeText(context, R.string.application_not_found, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void buildPopupMenu(Context context, ArrayAdapter<ListPopup.Item> adapter) {
        if (!pojo.isPermissionPrompt && !pojo.isCreateEvent && !pojo.isEmptyNotice) {
            adapter.add(new ListPopup.Item(context, R.string.cal_menu_copy));
            if (!pojo.location.isEmpty()) {
                adapter.add(new ListPopup.Item(context, R.string.cal_menu_maps));
            }
        }
        super.buildPopupMenu(context, adapter);
    }

    @Override
    protected boolean popupMenuClickHandler(Context context, RecordAdapter parent, int stringId, View parentView) {
        if (stringId == R.string.cal_menu_copy) {
            String details = pojo.getName() + "\n" + buildEventSubtitle(context);
            ClipboardUtils.setClipboard(context, details);
            Toast.makeText(context, R.string.cal_copied, Toast.LENGTH_SHORT).show();
            return true;
        } else if (stringId == R.string.cal_menu_maps) {
            Intent mapsIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(pojo.location)));
            mapsIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startSafely(context, mapsIntent);
            return true;
        }
        return super.popupMenuClickHandler(context, parent, stringId, parentView);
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
