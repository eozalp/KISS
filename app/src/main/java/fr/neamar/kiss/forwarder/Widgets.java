package fr.neamar.kiss.forwarder;

import static android.appwidget.AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL;
import static android.appwidget.AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE;

import android.app.Activity;
import android.app.ActivityOptions;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.text.TextUtils;
import android.view.ContextMenu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResult;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.PickAppWidgetActivity;
import fr.neamar.kiss.R;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.ui.WidgetHost;
import fr.neamar.kiss.ui.WidgetScrollView;
import fr.neamar.kiss.utils.DrawableUtils;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.WidgetUtils;

class Widgets extends Forwarder {
    private static final String TAG = Widgets.class.getSimpleName();
    private static final int REQUEST_APPWIDGET_CONFIGURED = 5;
    private static final int REQUEST_APPWIDGET_RECONFIGURED = 13;

    private static final int APPWIDGET_HOST_ID = 442;

    private static final String WIDGET_PREF_KEY = "widgets-conf";

    private static final int MIN_WIDGET_HEIGHT_DP = 60;
    private static final int MAX_WIDGET_HEIGHT_DP = 520;
    private static final int DEFAULT_HEIGHT_DP = 140;
    private static final int DEFAULT_WIDTH_PCT = 100;
    private static final int DEFAULT_GRAVITY = android.view.Gravity.CENTER_HORIZONTAL;
    private static final int DEFAULT_ALPHA_PCT = 100;
    private static final int DEFAULT_SCALE_PCT = 100;

    /**
     * Preference key: vertical spacing between widgets, in dp
     */
    private static final String PREF_WIDGET_SPACING = "widget-spacing";

    /**
     * Widgets fields
     */
    private AppWidgetManager mAppWidgetManager;
    private AppWidgetHost mAppWidgetHost;

    /**
     * View widgets are added to
     */
    private ViewGroup widgetArea;
    /**
     * Scrollable container around {@link #widgetArea}
     */
    private WidgetScrollView widgetScroll;
    /**
     * Id of the widget currently being added, to delete it if the user cancels:
     * a cancelled bind request or configuration may not return the id.
     */
    private int pendingAppWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID;
    /**
     * All MainActivity instances share the same host id, and a finished one is destroyed
     * after its replacement started listening: only the latest one may stop listening.
     */
    private static WeakReference<Widgets> listeningInstance = new WeakReference<>(null);
    private ActivityResultLauncher<Intent> requestAppWidgetPicked;
    private ActivityResultLauncher<Intent> requestAppWidgetBound;

    Widgets(MainActivity mainActivity) {
        super(mainActivity);
    }

    void onCreate() {
        // Initialize widget manager and host, restore widgets
        mAppWidgetManager = AppWidgetManager.getInstance(mainActivity);
        mAppWidgetHost = new WidgetHost(mainActivity, APPWIDGET_HOST_ID, this::onAppWidgetRemoved);
        widgetArea = mainActivity.findViewById(R.id.widgetLayout);
        widgetScroll = mainActivity.findViewById(R.id.widgetScroll);

        requestAppWidgetPicked = mainActivity.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::appWidgetPicked);
        requestAppWidgetBound = mainActivity.registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), this::appWidgetBound);

        restoreWidgets();
        ensureListening();
    }

    /**
     * Forward gestures performed on empty areas of the widget scroll area to
     * the given listener, so they behave exactly as on a non-widget area.
     */
    void setEmptyAreaTouchListener(View.OnTouchListener listener) {
        widgetScroll.setEmptyAreaTouchListener(listener);
    }

    /**
     * Effective spacing between widgets in pixels.
     */
    private int getWidgetSpacingPx() {
        try {
            return DrawableUtils.dpToPx(mainActivity, Integer.parseInt(prefs.getString(PREF_WIDGET_SPACING, "8")));
        } catch (NumberFormatException e) {
            return DrawableUtils.dpToPx(mainActivity, 8);
        }
    }

    private void onAppWidgetRemoved() {
        restoreWidgets();
        serializeState();
    }

    public void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        if (requestCode == REQUEST_APPWIDGET_CONFIGURED && resultCode == Activity.RESULT_CANCELED) {
            removePendingWidget();
        }
    }

    private void appWidgetPicked(ActivityResult result) {
        Intent data = result.getData();
        if (result.getResultCode() != Activity.RESULT_OK || data == null) {
            return;
        }
        ComponentName provider = data.getParcelableExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER);
        UserHandle profile = data.getParcelableExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE);
        // allocate the id only once a widget is picked:
        // an id without provider breaks accessibility services on Android 10
        pendingAppWidgetId = mAppWidgetHost.allocateAppWidgetId();
        data.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingAppWidgetId);
        Bundle bindOptions = buildInitialBindOptions();
        if (mAppWidgetManager.bindAppWidgetIdIfAllowed(pendingAppWidgetId, profile, provider, bindOptions)) {
            addAppWidget(data);
        } else {
            Log.w(TAG, "Widget bind not allowed");
            requestBindWidget(data);
        }
    }

    @NonNull
    private Bundle buildInitialBindOptions() {
        int availableWidthPx = widgetArea.getWidth();
        if (availableWidthPx <= 0) {
            availableWidthPx = mainActivity.getResources().getDisplayMetrics().widthPixels
                    - DrawableUtils.dpToPx(mainActivity, 32);
        }
        float density = mainActivity.getResources().getDisplayMetrics().density;
        int widthDp = Math.max(96, Math.round(availableWidthPx / density));
        int heightDp = DEFAULT_HEIGHT_DP;
        Bundle opts = new Bundle();
        opts.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp);
        opts.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDp);
        opts.putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDp);
        opts.putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ArrayList<android.util.SizeF> sizes = new ArrayList<>(1);
            sizes.add(new android.util.SizeF(widthDp, heightDp));
            opts.putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, sizes);
        }
        return opts;
    }

    private void appWidgetBound(ActivityResult result) {
        Intent data = result.getData();
        if (result.getResultCode() == Activity.RESULT_OK && data != null) {
            addAppWidget(data);
        } else {
            // if bind was not allowed, delete the widget
            removePendingWidget();
        }
    }

    /**
     * Delete the widget currently being added, and its view if it was already displayed
     */
    private void removePendingWidget() {
        for (int i = 0; i < widgetArea.getChildCount(); i++) {
            View child = widgetArea.getChildAt(i);
            if (child instanceof AppWidgetHostView && ((AppWidgetHostView) child).getAppWidgetId() == pendingAppWidgetId) {
                widgetArea.removeViewAt(i);
                break;
            }
        }
        mAppWidgetHost.deleteAppWidgetId(pendingAppWidgetId);
        serializeState();
    }

    boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.add_widget) {
            // request widget picker, a selection will lead to a call of appWidgetPicked
            requestAppWidgetPicked.launch(new Intent(mainActivity, PickAppWidgetActivity.class));
            return true;
        }

        return false;
    }

    void onCreateContextMenu(ContextMenu menu) {
        // Always keep "Add widget" reachable — zero hidden settings needed!
        MenuItem addItem = menu.findItem(R.id.add_widget);
        if (addItem != null) {
            addItem.setVisible(true);
        }
    }

    void onDataSetChanged() {
        if (widgetArea.getChildCount() > 0 && mainActivity.adapter.isEmpty()) {
            // when a widget is displayed the empty list would prevent touches on the widget
            mainActivity.emptyListView.setVisibility(View.GONE);
        }
    }

    private void serializeState() {
        List<String> builder = new ArrayList<>(widgetArea.getChildCount());
        for (int i = 0; i < widgetArea.getChildCount(); i++) {
            View child = widgetArea.getChildAt(i);
            if (!(child instanceof AppWidgetHostView)) {
                continue;
            }
            AppWidgetHostView view = (AppWidgetHostView) child;
            int appWidgetId = view.getAppWidgetId();
            AppWidgetProviderInfo appWidgetInfo = mAppWidgetManager.getAppWidgetInfo(appWidgetId);
            if (appWidgetInfo != null) {
                WidgetLayoutSpec spec = getSpec(view);
                builder.add(appWidgetId + "-" + spec.heightDp + "-" + spec.widthPct + "-" + spec.gravity
                        + "-" + spec.alphaPct + "-" + spec.scalePct + "-" + spec.xPct + "-" + spec.yDp);
            } else {
                Log.w(TAG, "Unable to retrieve widget by id " + appWidgetId);
            }
        }

        String pref = TextUtils.join(";", builder);
        prefs.edit().putString(WIDGET_PREF_KEY, pref).apply();
    }

    private static final class WidgetLayoutSpec {
        int heightDp;
        int widthPct;
        int gravity;
        int alphaPct;
        int scalePct;
        int xPct;
        int yDp;

        WidgetLayoutSpec(int heightDp, int widthPct, int gravity, int alphaPct, int scalePct, int xPct, int yDp) {
            // Migrate legacy line-count configs (1..12) seamlessly to dp
            int resolvedH = heightDp <= 12 ? (heightDp * 50) : heightDp;
            this.heightDp = Math.max(MIN_WIDGET_HEIGHT_DP, Math.min(MAX_WIDGET_HEIGHT_DP, resolvedH));
            this.widthPct = Math.max(30, Math.min(100, widthPct));
            this.gravity = (gravity == android.view.Gravity.START || gravity == android.view.Gravity.END || gravity == android.view.Gravity.CENTER_HORIZONTAL)
                    ? gravity : DEFAULT_GRAVITY;
            this.alphaPct = Math.max(30, Math.min(100, alphaPct));
            this.scalePct = Math.max(75, Math.min(125, scalePct));
            this.xPct = Math.max(0, Math.min(100 - this.widthPct, xPct));
            this.yDp = Math.max(0, Math.min(1200, yDp));
        }
    }

    @NonNull
    private WidgetLayoutSpec getSpec(@NonNull AppWidgetHostView view) {
        Object tag = view.getTag(R.id.widgetLayout);
        if (tag instanceof WidgetLayoutSpec) {
            return (WidgetLayoutSpec) tag;
        }
        return new WidgetLayoutSpec(DEFAULT_HEIGHT_DP, DEFAULT_WIDTH_PCT, DEFAULT_GRAVITY,
                DEFAULT_ALPHA_PCT, DEFAULT_SCALE_PCT, 0, 0);
    }

    /**
     * Display all widgets based on state
     */
    private void restoreWidgets() {
        String widgetsConfString = prefs.getString(WIDGET_PREF_KEY, "");
        if (widgetsConfString.isEmpty() && !prefs.getBoolean("history-hide", false)) {
            return;
        }

        mAppWidgetHost.stopListening();

        mainActivity.emptyListView.setVisibility(View.GONE);
        widgetArea.removeAllViews();
        String[] widgetsConf = widgetsConfString.split(";");
        Set<Integer> idsUsed = new HashSet<>();
        int autoStackYDp = 0;
        for (String widgetConf : widgetsConf) {
            if (widgetConf.isEmpty()) {
                continue;
            }
            String[] conf = widgetConf.split("-");
            if (conf.length < 2) {
                continue;
            }
            try {
                int id = Integer.parseInt(conf[0]);
                int heightVal = Integer.parseInt(conf[1]);
                int widthPct = conf.length >= 3 ? Integer.parseInt(conf[2]) : DEFAULT_WIDTH_PCT;
                int gravity = conf.length >= 4 ? Integer.parseInt(conf[3]) : DEFAULT_GRAVITY;
                int alphaPct = conf.length >= 5 ? Integer.parseInt(conf[4]) : DEFAULT_ALPHA_PCT;
                int scalePct = conf.length >= 6 ? Integer.parseInt(conf[5]) : DEFAULT_SCALE_PCT;
                int defaultX = gravity == android.view.Gravity.END ? Math.max(0, 100 - widthPct)
                        : (gravity == android.view.Gravity.CENTER_HORIZONTAL ? Math.max(0, (100 - widthPct) / 2) : 0);
                int xPct = conf.length >= 7 ? Integer.parseInt(conf[6]) : defaultX;
                int yDp = conf.length >= 8 ? Integer.parseInt(conf[7]) : autoStackYDp;
                idsUsed.add(id);
                WidgetLayoutSpec spec = new WidgetLayoutSpec(heightVal, widthPct, gravity, alphaPct, scalePct, xPct, yDp);
                addWidget(id, spec);
                autoStackYDp = Math.max(autoStackYDp, spec.yDp + spec.heightDp + 10);
            } catch (NumberFormatException e) {
                Log.w(TAG, "Skipping malformed widget config: " + widgetConf, e);
            }
        }

        // kill zombie widgets
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            int[] hostWidgetIds = mAppWidgetHost.getAppWidgetIds();
            for (int hostWidgetId : hostWidgetIds) {
                if (!idsUsed.contains(hostWidgetId)) {
                    mAppWidgetHost.deleteAppWidgetId(hostWidgetId);
                }
            }
        }

        // Start listening for widget update
        mAppWidgetHost.startListening();
        listeningInstance = new WeakReference<>(this);

        // Notify every restored widget of its exact dp bounds so Android 12+ Glance/responsive widgets inflate cleanly
        for (int i = 0; i < widgetArea.getChildCount(); i++) {
            View child = widgetArea.getChildAt(i);
            if (child instanceof AppWidgetHostView) {
                AppWidgetHostView hv = (AppWidgetHostView) child;
                notifyWidgetSize(hv, getSpec(hv));
            }
        }
    }

    private void addWidget(int appWidgetId, int heightDp) {
        int nextY = 0;
        for (int i = 0; i < widgetArea.getChildCount(); i++) {
            View child = widgetArea.getChildAt(i);
            if (child instanceof AppWidgetHostView) {
                WidgetLayoutSpec s = getSpec((AppWidgetHostView) child);
                nextY = Math.max(nextY, s.yDp + s.heightDp + 10);
            }
        }
        addWidget(appWidgetId, new WidgetLayoutSpec(heightDp, DEFAULT_WIDTH_PCT, DEFAULT_GRAVITY,
                DEFAULT_ALPHA_PCT, DEFAULT_SCALE_PCT, 0, nextY));
    }

    private void addWidget(int appWidgetId, @NonNull WidgetLayoutSpec spec) {
        AppWidgetProviderInfo appWidgetInfo = mAppWidgetManager.getAppWidgetInfo(appWidgetId);
        if (appWidgetInfo == null) {
            Log.w(TAG, "Unable to retrieve widget by id " + appWidgetId);
            return;
        }

        AppWidgetHostView hostView = mAppWidgetHost.createView(mainActivity, appWidgetId, appWidgetInfo);

        hostView.setMinimumWidth(Math.min(appWidgetInfo.minWidth, appWidgetInfo.minResizeWidth));
        applyWidgetSpec(hostView, spec);

        hostView.setLongClickable(true);
        hostView.setOnLongClickListener(v -> {
            // Long-press opens the live One UI-inspired Free-Size Widget Studio directly!
            showResizePositionDialog((AppWidgetHostView) v);
            return true;
        });

        widgetArea.addView(hostView);
    }

    private void applyWidgetSpec(@NonNull AppWidgetHostView hostView, @NonNull WidgetLayoutSpec spec) {
        spec.xPct = Math.max(0, Math.min(100 - spec.widthPct, spec.xPct));
        hostView.setTag(R.id.widgetLayout, spec);
        int heightPx = DrawableUtils.dpToPx(mainActivity, spec.heightDp);
        hostView.setMinimumHeight(heightPx);

        int availableWidth = widgetArea.getWidth();
        if (availableWidth <= 0) {
            availableWidth = mainActivity.getResources().getDisplayMetrics().widthPixels - DrawableUtils.dpToPx(mainActivity, 32);
        }
        int widthParam = spec.widthPct >= 100
                ? ViewGroup.LayoutParams.MATCH_PARENT
                : Math.max(DrawableUtils.dpToPx(mainActivity, 96), (availableWidth * spec.widthPct) / 100);

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(widthParam, heightPx);
        params.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        params.leftMargin = (availableWidth * spec.xPct) / 100;
        params.topMargin = DrawableUtils.dpToPx(mainActivity, spec.yDp);
        hostView.setLayoutParams(params);
        hostView.setAlpha(spec.alphaPct / 100f);
        float scale = spec.scalePct / 100f;
        hostView.setScaleX(scale);
        hostView.setScaleY(scale);
        hostView.requestLayout();
        updateCanvasHeight();
        notifyWidgetSize(hostView, spec);
    }

    private void notifyWidgetSize(@NonNull AppWidgetHostView hostView, @NonNull WidgetLayoutSpec spec) {
        try {
            int availableWidthPx = widgetArea.getWidth();
            if (availableWidthPx <= 0) {
                availableWidthPx = mainActivity.getResources().getDisplayMetrics().widthPixels
                        - DrawableUtils.dpToPx(mainActivity, 32);
            }
            float density = mainActivity.getResources().getDisplayMetrics().density;
            int widthDp = Math.max(96, Math.round(((availableWidthPx * spec.widthPct) / 100f) / density));
            int heightDp = Math.max(MIN_WIDGET_HEIGHT_DP, spec.heightDp);
            android.os.Bundle opts = new android.os.Bundle();
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                hostView.updateAppWidgetSize(opts,
                        java.util.Collections.singletonList(new android.util.SizeF(widthDp, heightDp)));
            } else {
                hostView.updateAppWidgetSize(opts, widthDp, heightDp, widthDp, heightDp);
            }
        } catch (RuntimeException ignored) {
        }
    }

    private void updateCanvasHeight() {
        int maxBottomDp = 420;
        for (int i = 0; i < widgetArea.getChildCount(); i++) {
            View child = widgetArea.getChildAt(i);
            if (child instanceof AppWidgetHostView) {
                WidgetLayoutSpec s = getSpec((AppWidgetHostView) child);
                maxBottomDp = Math.max(maxBottomDp, s.yDp + s.heightDp + 48);
            }
        }
        widgetArea.setMinimumHeight(DrawableUtils.dpToPx(mainActivity, maxBottomDp));
    }

    /**
     * One UI / Good Lock Home Up-inspired Live Frosted Glass Widget Studio.
     * Zero backdrop dim so you watch the widget morph live right above the sheet!
     */
    private void showResizePositionDialog(@NonNull AppWidgetHostView hostView) {
        WidgetLayoutSpec spec = getSpec(hostView);
        AppWidgetProviderInfo info = mAppWidgetManager.getAppWidgetInfo(hostView.getAppWidgetId());
        String widgetTitle = info != null && info.loadLabel(mainActivity.getPackageManager()) != null
                ? info.loadLabel(mainActivity.getPackageManager())
                : mainActivity.getString(R.string.widget_studio_title);

        fr.neamar.kiss.ui.QuickLookSheet.GlassSheet sheet = fr.neamar.kiss.ui.QuickLookSheet.createSheet(
                mainActivity, widgetTitle, mainActivity.getString(R.string.widget_studio_subtitle));
        if (sheet.dialog.getWindow() != null) {
            sheet.dialog.getWindow().setDimAmount(0.08f);
        }

        LinearLayout container = new LinearLayout(mainActivity);
        container.setOrientation(LinearLayout.VERTICAL);

        // 1. Free Height slider (60dp - 520dp)
        addStudioSlider(container, mainActivity.getString(R.string.widget_studio_height, spec.heightDp),
                (MAX_WIDGET_HEIGHT_DP - MIN_WIDGET_HEIGHT_DP) / 10,
                (spec.heightDp - MIN_WIDGET_HEIGHT_DP) / 10,
                (label, p) -> {
                    spec.heightDp = MIN_WIDGET_HEIGHT_DP + (p * 10);
                    label.setText(mainActivity.getString(R.string.widget_studio_height, spec.heightDp));
                    applyWidgetSpec(hostView, spec);
                }, this::serializeState);

        // 2. Free Width slider (30% - 100%)
        addStudioSlider(container, mainActivity.getString(R.string.widget_studio_width, spec.widthPct),
                14, (spec.widthPct - 30) / 5,
                (label, p) -> {
                    spec.widthPct = 30 + (p * 5);
                    label.setText(mainActivity.getString(R.string.widget_studio_width, spec.widthPct));
                    applyWidgetSpec(hostView, spec);
                }, this::serializeState);

        // 3. Opacity slider (30% - 100%)
        addStudioSlider(container, mainActivity.getString(R.string.widget_studio_opacity, spec.alphaPct),
                14, (spec.alphaPct - 30) / 5,
                (label, p) -> {
                    spec.alphaPct = 30 + (p * 5);
                    label.setText(mainActivity.getString(R.string.widget_studio_opacity, spec.alphaPct));
                    applyWidgetSpec(hostView, spec);
                }, this::serializeState);

        // 4. Widget Scale slider (75% - 125%, Good Lock Home Up style)
        addStudioSlider(container, mainActivity.getString(R.string.widget_studio_scale, spec.scalePct),
                10, (spec.scalePct - 75) / 5,
                (label, p) -> {
                    spec.scalePct = 75 + (p * 5);
                    label.setText(mainActivity.getString(R.string.widget_studio_scale, spec.scalePct));
                    applyWidgetSpec(hostView, spec);
                }, this::serializeState);

        // 5. Horizontal Position + Quick Snap row
        LinearLayout alignRow = new LinearLayout(mainActivity);
        alignRow.setOrientation(LinearLayout.HORIZONTAL);
        alignRow.setPadding(0, DrawableUtils.dpToPx(mainActivity, 8), 0, 0);
        int[] gravities = new int[]{android.view.Gravity.START, android.view.Gravity.CENTER_HORIZONTAL, android.view.Gravity.END};
        int[] alignLabels = new int[]{R.string.widget_align_left, R.string.widget_align_center, R.string.widget_align_right};
        for (int i = 0; i < gravities.length; i++) {
            final int g = gravities[i];
            android.widget.TextView pill = makeStudioMiniPill(mainActivity.getString(alignLabels[i]), spec.gravity == g);
            if (i > 0) {
                ((LinearLayout.LayoutParams) pill.getLayoutParams()).setMarginStart(DrawableUtils.dpToPx(mainActivity, 6));
            }
            pill.setOnClickListener(v -> {
                spec.gravity = g;
                spec.xPct = g == android.view.Gravity.START ? 0
                        : (g == android.view.Gravity.END ? Math.max(0, 100 - spec.widthPct)
                        : Math.max(0, (100 - spec.widthPct) / 2));
                applyWidgetSpec(hostView, spec);
                serializeState();
            });
            alignRow.addView(pill);
        }
        android.widget.ImageView dragPill = fr.neamar.kiss.ui.QuickLookSheet.makeMiniIconButton(
                mainActivity, R.drawable.ic_smart_drag, mainActivity.getString(R.string.widget_studio_free_drag));
        LinearLayout.LayoutParams dragLp = new LinearLayout.LayoutParams(
                DrawableUtils.dpToPx(mainActivity, 36), DrawableUtils.dpToPx(mainActivity, 36));
        dragLp.setMarginStart(DrawableUtils.dpToPx(mainActivity, 6));
        dragPill.setLayoutParams(dragLp);
        dragPill.setOnClickListener(v -> {
            sheet.dialog.dismiss();
            enterFreeDragMode(hostView);
        });
        alignRow.addView(dragPill);
        container.addView(alignRow);

        sheet.body.addView(container);

        // Bottom Smart-Icon Action Dock
        sheet.addActionIcon(R.drawable.ic_smart_add, mainActivity.getString(R.string.widget_studio_add), true, () -> {
            sheet.dialog.dismiss();
            requestAppWidgetPicked.launch(new Intent(mainActivity, PickAppWidgetActivity.class));
        });
        if (isReconfigurable(info)) {
            sheet.addActionIcon(R.drawable.ic_smart_settings, mainActivity.getString(R.string.menu_widget_settings), false, () -> {
                sheet.dialog.dismiss();
                reConfigureAppWidget(hostView.getAppWidgetId());
            });
        }
        sheet.addActionIcon(R.drawable.ic_smart_delete, mainActivity.getString(R.string.menu_widget_remove), false, () -> {
            sheet.dialog.dismiss();
            ViewGroup p = (ViewGroup) hostView.getParent();
            if (p != null) {
                p.removeView(hostView);
                mAppWidgetHost.deleteAppWidgetId(hostView.getAppWidgetId());
                serializeState();
            }
        });
        sheet.show();
    }

    private interface SliderCallback {
        void onValue(android.widget.TextView label, int progress);
    }

    private void addStudioSlider(
            @NonNull LinearLayout parent,
            @NonNull String initialLabel,
            int max,
            int progress,
            @NonNull SliderCallback onChange,
            @NonNull Runnable onStop) {
        android.widget.TextView label = new android.widget.TextView(mainActivity);
        label.setText(initialLabel);
        label.setTextColor(0xCCFFFFFF);
        label.setTextSize(12f);
        label.setPadding(0, DrawableUtils.dpToPx(mainActivity, 6), 0, 0);
        parent.addView(label);

        android.widget.SeekBar seek = new android.widget.SeekBar(mainActivity);
        seek.setMax(max);
        seek.setProgress(Math.max(0, Math.min(max, progress)));
        seek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar sb, int p, boolean fromUser) {
                if (fromUser) {
                    onChange.onValue(label, p);
                }
            }
            @Override public void onStartTrackingTouch(android.widget.SeekBar sb) {}
            @Override public void onStopTrackingTouch(android.widget.SeekBar sb) { onStop.run(); }
        });
        parent.addView(seek);
    }

    @NonNull
    private android.widget.TextView makeStudioMiniPill(@NonNull String text, boolean active) {
        android.widget.TextView pill = new android.widget.TextView(mainActivity);
        pill.setText(text);
        pill.setGravity(android.view.Gravity.CENTER);
        pill.setTextSize(12f);
        pill.setTextColor(active ? 0xFFFFFFFF : 0xCCFFFFFF);
        pill.setBackgroundResource(R.drawable.bg_glass_action_pill);
        int padV = DrawableUtils.dpToPx(mainActivity, 7);
        pill.setPadding(0, padV, 0, padV);
        pill.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return pill;
    }

    private void enterFreeDragMode(@NonNull AppWidgetHostView hostView) {
        WidgetLayoutSpec spec = getSpec(hostView);
        int canvasW = widgetArea.getWidth();
        if (canvasW <= 0) {
            canvasW = mainActivity.getResources().getDisplayMetrics().widthPixels - DrawableUtils.dpToPx(mainActivity, 32);
        }
        final int availW = canvasW;
        final float density = mainActivity.getResources().getDisplayMetrics().density;

        FrameLayout overlay = new FrameLayout(mainActivity);
        android.graphics.drawable.GradientDrawable border = new android.graphics.drawable.GradientDrawable();
        border.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        border.setColor(0x22FFFFFF);
        border.setStroke(Math.round(2 * density), 0xCCFFFFFF);
        border.setCornerRadius(Math.round(18 * density));
        overlay.setBackground(border);

        Runnable syncOverlay = () -> {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) hostView.getLayoutParams();
            int wPx = lp.width == ViewGroup.LayoutParams.MATCH_PARENT ? availW : lp.width;
            FrameLayout.LayoutParams olp = new FrameLayout.LayoutParams(wPx, lp.height);
            olp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
            olp.leftMargin = lp.leftMargin;
            olp.topMargin = lp.topMargin;
            overlay.setLayoutParams(olp);
        };
        syncOverlay.run();

        // Floating Done icon at top-right of overlay
        android.widget.ImageView doneBtn = fr.neamar.kiss.ui.QuickLookSheet.makeMiniIconButton(
                mainActivity, R.drawable.ic_check, mainActivity.getString(R.string.widget_studio_done));
        int btnSz = Math.round(32 * density);
        FrameLayout.LayoutParams doneLp = new FrameLayout.LayoutParams(
                btnSz, btnSz, android.view.Gravity.TOP | android.view.Gravity.END);
        int m = Math.round(6 * density);
        doneLp.setMargins(m, m, m, m);
        doneBtn.setLayoutParams(doneLp);
        doneBtn.setOnClickListener(v -> {
            widgetArea.removeView(overlay);
            serializeState();
            Toast.makeText(mainActivity, R.string.widget_studio_saved, Toast.LENGTH_SHORT).show();
        });
        overlay.addView(doneBtn);

        // Corner resize handle at bottom-right
        TextView resizeHandle = new TextView(mainActivity);
        resizeHandle.setText("⤢");
        resizeHandle.setTextColor(0xFFFFFFFF);
        resizeHandle.setTextSize(14f);
        resizeHandle.setGravity(android.view.Gravity.CENTER);
        resizeHandle.setBackgroundResource(R.drawable.bg_glass_action_pill);
        int handleSz = Math.round(32 * density);
        FrameLayout.LayoutParams handleLp = new FrameLayout.LayoutParams(
                handleSz, handleSz, android.view.Gravity.BOTTOM | android.view.Gravity.END);
        handleLp.setMargins(m, m, m, m);
        resizeHandle.setLayoutParams(handleLp);
        overlay.addView(resizeHandle);

        // Drag anywhere on overlay to move widget in 2D
        final float[] dragStart = new float[4]; // rawX, rawY, startXPct, startYDp
        overlay.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    overlay.getParent().requestDisallowInterceptTouchEvent(true);
                    dragStart[0] = ev.getRawX();
                    dragStart[1] = ev.getRawY();
                    dragStart[2] = spec.xPct;
                    dragStart[3] = spec.yDp;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dxPx = ev.getRawX() - dragStart[0];
                    float dyPx = ev.getRawY() - dragStart[1];
                    int dxPct = Math.round((dxPx * 100f) / Math.max(1, availW));
                    int dyDp = Math.round(dyPx / density);
                    spec.xPct = Math.max(0, Math.min(100 - spec.widthPct, Math.round(dragStart[2]) + dxPct));
                    spec.yDp = Math.max(0, Math.min(1200, Math.round(dragStart[3]) + dyDp));
                    applyWidgetSpec(hostView, spec);
                    syncOverlay.run();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    serializeState();
                    return true;
                default:
                    return false;
            }
        });

        // Drag corner handle to freely resize width & height
        final float[] resizeStart = new float[4]; // rawX, rawY, startWPct, startHDp
        resizeHandle.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    overlay.getParent().requestDisallowInterceptTouchEvent(true);
                    resizeStart[0] = ev.getRawX();
                    resizeStart[1] = ev.getRawY();
                    resizeStart[2] = spec.widthPct;
                    resizeStart[3] = spec.heightDp;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dxPx = ev.getRawX() - resizeStart[0];
                    float dyPx = ev.getRawY() - resizeStart[1];
                    int dwPct = Math.round((dxPx * 100f) / Math.max(1, availW));
                    int dhDp = Math.round(dyPx / density);
                    spec.widthPct = Math.max(30, Math.min(100 - spec.xPct, Math.round(resizeStart[2]) + dwPct));
                    spec.heightDp = Math.max(MIN_WIDGET_HEIGHT_DP, Math.min(MAX_WIDGET_HEIGHT_DP, Math.round(resizeStart[3]) + dhDp));
                    applyWidgetSpec(hostView, spec);
                    syncOverlay.run();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    serializeState();
                    return true;
                default:
                    return false;
            }
        });

        widgetArea.addView(overlay);
    }

    private void scrollIntoView(View view) {
        if (view == null) {
            return;
        }
        view.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                    int oldLeft, int oldTop, int oldRight, int oldBottom) {
                v.removeOnLayoutChangeListener(this);
                int targetY = Math.max(0, v.getTop() - (widgetScroll.getHeight() - v.getHeight()) / 2);
                widgetScroll.smoothScrollTo(0, targetY);
            }
        });
    }

    private void requestBindWidget(@NonNull Intent data) {
        final int appWidgetId = data.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        final ComponentName provider = data.getParcelableExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER);
        final UserHandle profile = data.getParcelableExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE);

        new Handler(Looper.getMainLooper()).postDelayed(() -> {
            Log.d(TAG, "asking for permission");

            Intent intent = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND);
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId);
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider);
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, profile);
            intent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS, buildInitialBindOptions());
            requestAppWidgetBound.launch(intent);
        }, 500);
    }

    /**
     * Adds widget to Activity and persists it in prefs to be able to restore it,
     * then display its configuration view if necessary
     *
     * @param data Intent holding widget id to add
     */
    private void addAppWidget(Intent data) {
        int appWidgetId = data.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID);
        AppWidgetProviderInfo appWidgetInfo = mAppWidgetManager.getAppWidgetInfo(appWidgetId);
        if (appWidgetInfo == null) {
            Log.w(TAG, "Add widget not possible");
            return;
        }

        // Ensure host is actively listening BEFORE creating the view so the initial RemoteViews push is never missed
        ensureListening();
        int initialDp = Math.max(DEFAULT_HEIGHT_DP, getLineSize(getMinHeight(appWidgetInfo)) * 50);
        addWidget(appWidgetId, initialDp);
        serializeState();

        // Scroll the new widget into view.  When content fits the viewport
        // this is a no-op; when it overflows the scroll view shows the widget.
        scrollIntoView(widgetArea.getChildAt(widgetArea.getChildCount() - 1));

        if (!isConfigurationOptional(appWidgetInfo)) {
            configureAppWidget(appWidgetId, appWidgetInfo, REQUEST_APPWIDGET_CONFIGURED);
        }
    }

    private void reConfigureAppWidget(int appWidgetId) {
        AppWidgetProviderInfo appWidgetInfo = mAppWidgetManager.getAppWidgetInfo(appWidgetId);
        configureAppWidget(appWidgetId, appWidgetInfo, REQUEST_APPWIDGET_RECONFIGURED);
    }

    private void configureAppWidget(int appWidgetId, AppWidgetProviderInfo appWidgetInfo, int requestCode) {
        if (appWidgetInfo != null && appWidgetInfo.configure != null) {
            Bundle options = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                // the configure activity is started through a system PendingIntent, which needs our permission to start activities
                options = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                        .toBundle();
            }
            mAppWidgetHost.startAppWidgetConfigureActivityForResult(mainActivity, appWidgetId, 0, requestCode, options);
        }
    }

    /**
     * A widget's configuration is optional only if it's configuration is marked as optional AND
     * it can be reconfigured later.
     *
     * @param appWidgetInfo
     * @return true, if configuration is optional
     */
    private boolean isConfigurationOptional(@NonNull AppWidgetProviderInfo appWidgetInfo) {
        return isReconfigurable(appWidgetInfo) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && (appWidgetInfo.widgetFeatures & WIDGET_FEATURE_CONFIGURATION_OPTIONAL) != 0;
    }

    /**
     * @param appWidgetInfo
     * @return true, if widget can be reconfigured
     */
    private boolean isReconfigurable(@NonNull AppWidgetProviderInfo appWidgetInfo) {
        if (appWidgetInfo.configure != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            int featureFlags = appWidgetInfo.widgetFeatures;
            return (featureFlags & WIDGET_FEATURE_RECONFIGURABLE) != 0;
        } else {
            return false;
        }
    }

    /**
     * @param height
     * @return calculated line size of given height
     */
    private int getLineSize(int height) {
        return WidgetUtils.getLineSize(height, getLineHeight());
    }

    /**
     * @return line height in pixel
     */
    private float getLineHeight() {
        return DrawableUtils.dpToPx(mainActivity, 50);
    }

    private int getMinHeight(AppWidgetProviderInfo appWidgetInfo) {
        int targetCellHeight = 0;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            targetCellHeight = appWidgetInfo.targetCellHeight;
        }
        return WidgetUtils.getMinHeight(appWidgetInfo.minHeight, targetCellHeight, getLineHeight());
    }

    private void ensureListening() {
        if (mAppWidgetHost != null && listeningInstance.get() != this) {
            try {
                mAppWidgetHost.startListening();
                listeningInstance = new WeakReference<>(this);
            } catch (RuntimeException e) {
                Log.w(TAG, "Unable to start widget host listening", e);
            }
        }
    }

    public void onStart() {
        ensureListening();
    }

    public void onStop() {
        // Intentionally do NOT call stopListening() in onStop()!
        // Tearing down the AppWidgetHost Binder callback every time the user opens another app
        // or the widget picker disconnects RemoteViewsService adapters (leaving collection widgets
        // like Librera permanently stuck on "Loading..."). An idle listener uses 0% CPU/battery;
        // stopListening() runs cleanly in onDestroy().
    }

    public void onDestroy() {
        if (listeningInstance.get() == this && mAppWidgetHost != null) {
            listeningInstance.clear();
            try {
                mAppWidgetHost.stopListening();
            } catch (RuntimeException e) {
                Log.w(TAG, "Unable to stop widget host listening", e);
            }
        }
        if (mAppWidgetHost instanceof WidgetHost) {
            ((WidgetHost) mAppWidgetHost).clearHostViews();
        }
    }

    public void onConfigurationChanged(Configuration newConfig) {
        if (widgetArea != null) {
            widgetArea.post(() -> {
                // Remove any temporary free-drag overlay cleanly and refit all widgets to new canvas width
                for (int i = widgetArea.getChildCount() - 1; i >= 0; i--) {
                    View child = widgetArea.getChildAt(i);
                    if (child instanceof AppWidgetHostView) {
                        AppWidgetHostView hv = (AppWidgetHostView) child;
                        applyWidgetSpec(hv, getSpec(hv));
                    } else {
                        widgetArea.removeViewAt(i);
                    }
                }
            });
        }
    }
}
