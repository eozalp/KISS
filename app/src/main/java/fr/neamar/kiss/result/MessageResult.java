package fr.neamar.kiss.result;

import android.Manifest;
import android.app.Activity;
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
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import fr.neamar.kiss.R;
import fr.neamar.kiss.adapter.RecordAdapter;
import fr.neamar.kiss.command.OtpExtractor;
import fr.neamar.kiss.icons.IconPack;
import fr.neamar.kiss.pojo.MessagePojo;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.ui.QuickLookSheet;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.fuzzy.FuzzyScore;

public class MessageResult extends Result<MessagePojo> {
    private static final int REQ_READ_SMS = 4201;

    MessageResult(@NonNull MessagePojo pojo) {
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
            subtitleView.setText(pojo.body);
            subtitleView.setVisibility(pojo.body.isEmpty() ? View.GONE : View.VISIBLE);
            quick1.setVisibility(View.GONE);
            quick2.setVisibility(View.GONE);
        } else {
            if (pojo.isUnread) {
                titleView.setText("● " + pojo.getName());
            } else {
                displayHighlighted(pojo.normalizedName, pojo.getName(), fuzzyScore, titleView, context);
            }
            // Tap sender name to instantly filter conversation thread right inside the glass vessel
            titleView.setOnClickListener(v -> {
                if (context instanceof fr.neamar.kiss.MainActivity) {
                    fr.neamar.kiss.MainActivity act = (fr.neamar.kiss.MainActivity) context;
                    String next = ".s " + pojo.getName();
                    act.searchEditText.setText(next);
                    act.searchEditText.setSelection(next.length());
                }
            });
            CharSequence relTime = DateUtils.getRelativeTimeSpanString(
                    pojo.timestamp,
                    System.currentTimeMillis(),
                    DateUtils.MINUTE_IN_MILLIS,
                    DateUtils.FORMAT_ABBREV_RELATIVE);
            String snippet = pojo.body.replace('\n', ' ').trim();
            subtitleView.setText(snippet + " • " + relTime);
            subtitleView.setVisibility(View.VISIBLE);

            int tint = getThemeFillColor(context);
            quick1.setImageResource(R.drawable.ic_action_peek);
            quick1.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
            quick1.setVisibility(View.VISIBLE);
            quick1.setOnClickListener(v -> openPreview(context));

            quick2.setImageResource(R.drawable.ic_message);
            quick2.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
            quick2.setVisibility(View.VISIBLE);
            quick2.setOnClickListener(v -> openReply(context));
        }

        if (!isHideIcons(context)) {
            int iconRes = pojo.isPermissionPrompt ? R.drawable.setting_info : R.drawable.ic_message;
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
        if (pojo.isPermissionPrompt) {
            if (context instanceof Activity) {
                ActivityCompat.requestPermissions(
                        (Activity) context,
                        new String[]{Manifest.permission.READ_SMS},
                        REQ_READ_SMS);
            }
            return;
        }
        openPreview(context);
    }

    private void openPreview(@NonNull Context context) {
        QuickLookSheet.showTextPeek(
                context,
                pojo.getName(),
                pojo.body,
                () -> openReply(context));
    }

    private void openReply(@NonNull Context context) {
        if (pojo.address.isEmpty()) {
            return;
        }
        Intent intent = new Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(pojo.address)));
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.application_not_found, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void buildPopupMenu(Context context, ArrayAdapter<ListPopup.Item> adapter) {
        if (!pojo.isPermissionPrompt && !pojo.isEmptyNotice) {
            adapter.add(new ListPopup.Item(context, R.string.files_menu_peek));
            String otp = OtpExtractor.extract(pojo.getName(), pojo.body);
            if (otp != null) {
                adapter.add(new ListPopup.Item(context, R.string.messages_menu_copy_otp));
            }
            adapter.add(new ListPopup.Item(context, R.string.files_peek_copy));
            adapter.add(new ListPopup.Item(context, R.string.messages_menu_reply));
        }
        super.buildPopupMenu(context, adapter);
    }

    @Override
    protected boolean popupMenuClickHandler(Context context, RecordAdapter parent, int stringId, View parentView) {
        if (stringId == R.string.files_menu_peek) {
            openPreview(context);
            return true;
        } else if (stringId == R.string.messages_menu_copy_otp) {
            String otp = OtpExtractor.extract(pojo.getName(), pojo.body);
            if (otp != null) {
                ClipboardUtils.setClipboard(context, otp);
                Toast.makeText(context, context.getString(R.string.messages_otp_copied, otp), Toast.LENGTH_SHORT).show();
            }
            return true;
        } else if (stringId == R.string.files_peek_copy) {
            ClipboardUtils.setClipboard(context, pojo.body);
            Toast.makeText(context, R.string.files_peek_copied, Toast.LENGTH_SHORT).show();
            return true;
        } else if (stringId == R.string.messages_menu_reply) {
            openReply(context);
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
        actions.add(new QuickAction('p', R.drawable.ic_action_peek, context.getString(R.string.files_menu_peek),
                () -> openPreview(context)));
        String otp = OtpExtractor.extract(pojo.getName(), pojo.body);
        actions.add(new QuickAction('c', R.drawable.ic_smart_copy,
                otp != null ? context.getString(R.string.messages_menu_copy_otp) : context.getString(R.string.files_peek_copy),
                () -> {
                    String toCopy = otp != null ? otp : pojo.body;
                    ClipboardUtils.setClipboard(context, toCopy);
                    Toast.makeText(context,
                            otp != null ? context.getString(R.string.messages_otp_copied, otp) : context.getString(R.string.files_peek_copied),
                            Toast.LENGTH_SHORT).show();
                }));
        actions.add(new QuickAction('r', R.drawable.ic_message, context.getString(R.string.messages_menu_reply),
                () -> openReply(context)));
        actions.add(new QuickAction('a', R.drawable.ic_smart_bolt, context.getString(R.string.peek_pipe_title),
                () -> fr.neamar.kiss.ui.QuickLookTools.showActionPipeDialog(context, pojo.body)));
        if (context instanceof fr.neamar.kiss.MainActivity) {
            actions.add(new QuickAction('f', R.drawable.ic_search, pojo.getName(), () -> {
                fr.neamar.kiss.MainActivity act = (fr.neamar.kiss.MainActivity) context;
                String next = ".s " + pojo.getName();
                act.searchEditText.setText(next);
                act.searchEditText.setSelection(next.length());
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
