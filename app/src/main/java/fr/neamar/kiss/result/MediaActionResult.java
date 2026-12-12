package fr.neamar.kiss.result;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.media.session.MediaController;
import android.media.session.PlaybackState;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.R;
import fr.neamar.kiss.dataprovider.simpleprovider.MediaProvider;
import fr.neamar.kiss.icons.IconPack;
import fr.neamar.kiss.pojo.MediaActionPojo;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

public class MediaActionResult extends Result<MediaActionPojo> {
    private static final String TAG = MediaActionResult.class.getSimpleName();

    MediaActionResult(@NonNull MediaActionPojo pojo) {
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
        if (pojo.subtitle.isEmpty()) {
            subtitleView.setVisibility(View.GONE);
        } else {
            subtitleView.setText(pojo.subtitle);
            subtitleView.setVisibility(View.VISIBLE);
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

    private Drawable loadIcon(@NonNull Context context) {
        if (pojo.actionType == MediaActionPojo.ActionType.NOW_PLAYING && !pojo.packageName.isEmpty()) {
            try {
                return context.getPackageManager().getApplicationIcon(pojo.packageName);
            } catch (PackageManager.NameNotFoundException ignored) {
                // fall through
            }
        }
        Drawable drawable = ContextCompat.getDrawable(context, pojo.iconRes);
        if (drawable != null) {
            drawable = drawable.mutate();
            drawable.setColorFilter(getThemeFillColor(context), PorterDuff.Mode.SRC_IN);
        }
        return drawable;
    }

    @Override
    protected boolean shouldNotifyLaunchOccurred() {
        return pojo.actionType == MediaActionPojo.ActionType.NOW_PLAYING
                || pojo.actionType == MediaActionPojo.ActionType.PERMISSION_PROMPT;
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
            case NO_MEDIA:
                return;
            case PERMISSION_PROMPT:
                Intent permIntent = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
                permIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    context.startActivity(permIntent);
                } catch (ActivityNotFoundException e) {
                    Log.w(TAG, "Unable to open notification listener settings", e);
                }
                return;
            case NOW_PLAYING:
                if (!pojo.packageName.isEmpty()) {
                    Intent launch = context.getPackageManager().getLaunchIntentForPackage(pojo.packageName);
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        context.startActivity(launch);
                    }
                }
                return;
            case PLAY_PAUSE: {
                MediaController controller = MediaProvider.getPrimaryController(context);
                if (controller != null) {
                    PlaybackState state = controller.getPlaybackState();
                    if (state != null && state.getState() == PlaybackState.STATE_PLAYING) {
                        controller.getTransportControls().pause();
                    } else {
                        controller.getTransportControls().play();
                    }
                    refreshMediaList(context);
                }
                return;
            }
            case NEXT: {
                MediaController controller = MediaProvider.getPrimaryController(context);
                if (controller != null) {
                    controller.getTransportControls().skipToNext();
                    refreshMediaList(context);
                }
                return;
            }
            case PREVIOUS: {
                MediaController controller = MediaProvider.getPrimaryController(context);
                if (controller != null) {
                    controller.getTransportControls().skipToPrevious();
                    refreshMediaList(context);
                }
                return;
            }
        }
    }

    private void refreshMediaList(@NonNull Context context) {
        if (context instanceof MainActivity) {
            MainActivity activity = (MainActivity) context;
            activity.searchEditText.postDelayed(() -> activity.updateSearchRecords(true, activity.searchEditText.getText().toString()), 250);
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
