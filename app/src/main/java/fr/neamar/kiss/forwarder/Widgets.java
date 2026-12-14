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
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;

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

    private static final int INITIAL_WIDGET_LINE_SIZE = 2;
    private static final int MIN_WIDGET_LINE_SIZE = 1;
    private static final int MAX_WIDGET_LINE_SIZE = 12;
    private static final int DEFAULT_WIDTH_PCT = 100;
    private static final int DEFAULT_GRAVITY = android.view.Gravity.CENTER_HORIZONTAL;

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
        if (mAppWidgetManager.bindAppWidgetIdIfAllowed(pendingAppWidgetId, profile, provider, null)) {
            addAppWidget(data);
        } else {
            Log.w(TAG, "Widget bind not allowed");
            requestBindWidget(data);
        }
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
            if (((AppWidgetHostView) widgetArea.getChildAt(i)).getAppWidgetId() == pendingAppWidgetId) {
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
        if (!prefs.getBoolean("history-hide", false)) {
            menu.findItem(R.id.add_widget).setVisible(false);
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
            AppWidgetHostView view = (AppWidgetHostView) widgetArea.getChildAt(i);
            int appWidgetId = view.getAppWidgetId();
            AppWidgetProviderInfo appWidgetInfo = mAppWidgetManager.getAppWidgetInfo(appWidgetId);
            if (appWidgetInfo != null) {
                WidgetLayoutSpec spec = getSpec(view);
                builder.add(appWidgetId + "-" + spec.lineSize + "-" + spec.widthPct + "-" + spec.gravity);
            } else {
                Log.w(TAG, "Unable to retrieve widget by id " + appWidgetId);
            }
        }

        String pref = TextUtils.join(";", builder);
        prefs.edit().putString(WIDGET_PREF_KEY, pref).apply();
    }

    private static final class WidgetLayoutSpec {
        int lineSize;
        int widthPct;
        int gravity;

        WidgetLayoutSpec(int lineSize, int widthPct, int gravity) {
            this.lineSize = Math.max(MIN_WIDGET_LINE_SIZE, Math.min(MAX_WIDGET_LINE_SIZE, lineSize));
            this.widthPct = (widthPct == 50 || widthPct == 80 || widthPct == 100) ? widthPct : DEFAULT_WIDTH_PCT;
            this.gravity = (gravity == android.view.Gravity.START || gravity == android.view.Gravity.END || gravity == android.view.Gravity.CENTER_HORIZONTAL)
                    ? gravity : DEFAULT_GRAVITY;
        }
    }

    @NonNull
    private WidgetLayoutSpec getSpec(@NonNull AppWidgetHostView view) {
        Object tag = view.getTag(R.id.widgetLayout);
        if (tag instanceof WidgetLayoutSpec) {
            return (WidgetLayoutSpec) tag;
        }
        int lines = view.getLayoutParams() != null ? getLineSize(view.getLayoutParams().height) : INITIAL_WIDGET_LINE_SIZE;
        return new WidgetLayoutSpec(lines, DEFAULT_WIDTH_PCT, DEFAULT_GRAVITY);
    }

    /**
     * Display all widgets based on state
     */
    private void restoreWidgets() {
        // only add widgets if in minimal mode
        if (!prefs.getBoolean("history-hide", false)) {
            return;
        }

        mAppWidgetHost.stopListening();

        // remove empty list view when using widgets, this would block touches on the widget
        mainActivity.emptyListView.setVisibility(View.GONE);
        widgetArea.removeAllViews();
        String widgetsConfString = prefs.getString(WIDGET_PREF_KEY, "");
        String[] widgetsConf = widgetsConfString.split(";");
        Set<Integer> idsUsed = new HashSet<>();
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
                int lineSize = Integer.parseInt(conf[1]);
                int widthPct = conf.length >= 3 ? Integer.parseInt(conf[2]) : DEFAULT_WIDTH_PCT;
                int gravity = conf.length >= 4 ? Integer.parseInt(conf[3]) : DEFAULT_GRAVITY;
                idsUsed.add(id);
                addWidget(id, new WidgetLayoutSpec(lineSize, widthPct, gravity));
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
    }

    /**
     * Retrieve a view for specified widget,
     * add context menu to it
     *
     * @param appWidgetId id of widget to add
     * @param lineSize    height of widget given in lines
     */
    private void addWidget(int appWidgetId, int lineSize) {
        addWidget(appWidgetId, new WidgetLayoutSpec(lineSize, DEFAULT_WIDTH_PCT, DEFAULT_GRAVITY));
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
            final AppWidgetHostView widgetWithMenuCurrentlyDisplayed = (AppWidgetHostView) v;
            final AppWidgetProviderInfo currentAppWidgetInfo = mAppWidgetManager.getAppWidgetInfo(widgetWithMenuCurrentlyDisplayed.getAppWidgetId());

            ArrayAdapter<ListPopup.Item> popupMenuAdapter = new ArrayAdapter<>(mainActivity, R.layout.popup_list_item);
            buildPopupMenu(mainActivity, popupMenuAdapter, currentAppWidgetInfo, widgetWithMenuCurrentlyDisplayed);
            ListPopup popupMenu = new ListPopup(mainActivity);
            popupMenu.setAdapter(popupMenuAdapter);
            popupMenu.setOnItemClickListener((adapter, view, position) -> {
                @StringRes int stringId = ((ListPopup.Item) adapter.getItem(position)).stringId;
                popupMenuClickHandler(stringId, widgetWithMenuCurrentlyDisplayed);
            });
            mainActivity.registerPopup(popupMenu);
            popupMenu.show(hostView);
            return true;
        });

        widgetArea.addView(hostView);
    }

    private void buildPopupMenu(Context context, ArrayAdapter<ListPopup.Item> adapter, AppWidgetProviderInfo currentAppWidgetInfo, AppWidgetHostView widgetWithMenuCurrentlyDisplayed) {
        final ViewGroup parent = (ViewGroup) widgetWithMenuCurrentlyDisplayed.getParent();

        if (isReconfigurable(currentAppWidgetInfo)) {
            adapter.add(new ListPopup.Item(context, R.string.menu_widget_settings));
        }
        adapter.add(new ListPopup.Item(context, R.string.menu_widget_resize_position));
        int lineSize = getSpec(widgetWithMenuCurrentlyDisplayed).lineSize;
        if (canGrowTo(lineSize + 1, currentAppWidgetInfo)) {
            adapter.add(new ListPopup.Item(context, R.string.menu_size_up));
        }
        if (canShrinkTo(lineSize - 1, currentAppWidgetInfo)) {
            adapter.add(new ListPopup.Item(context, R.string.menu_size_down));
        }
        if (parent.indexOfChild(widgetWithMenuCurrentlyDisplayed) != 0) {
            adapter.add(new ListPopup.Item(context, R.string.menu_widget_move_up));
        }
        if (parent.indexOfChild(widgetWithMenuCurrentlyDisplayed) != parent.getChildCount() - 1) {
            adapter.add(new ListPopup.Item(context, R.string.menu_widget_move_down));
        }
        adapter.add(new ListPopup.Item(context, R.string.menu_widget_remove));
    }

    private void popupMenuClickHandler(@StringRes int stringId, AppWidgetHostView widgetWithMenuCurrentlyDisplayed) {
        final ViewGroup parent = (ViewGroup) widgetWithMenuCurrentlyDisplayed.getParent();
        if (parent == null) {
            // widget was detached between long-press and menu-item click
            return;
        }
        if (stringId == R.string.menu_widget_settings) {
            reConfigureAppWidget(widgetWithMenuCurrentlyDisplayed.getAppWidgetId());
        } else if (stringId == R.string.menu_widget_resize_position) {
            showResizePositionDialog(widgetWithMenuCurrentlyDisplayed);
        } else if (stringId == R.string.menu_widget_remove) {
            parent.removeView(widgetWithMenuCurrentlyDisplayed);
            mAppWidgetHost.deleteAppWidgetId(widgetWithMenuCurrentlyDisplayed.getAppWidgetId());
            serializeState();
        } else if (stringId == R.string.menu_size_up || stringId == R.string.menu_size_down) {
            WidgetLayoutSpec spec = getSpec(widgetWithMenuCurrentlyDisplayed);
            spec.lineSize = Math.max(MIN_WIDGET_LINE_SIZE, Math.min(MAX_WIDGET_LINE_SIZE,
                    stringId == R.string.menu_size_up ? spec.lineSize + 1 : spec.lineSize - 1));
            applyWidgetSpec(widgetWithMenuCurrentlyDisplayed, spec);
            serializeState();
        } else if (stringId == R.string.menu_widget_move_up) {
            int currentIndex = parent.indexOfChild(widgetWithMenuCurrentlyDisplayed);
            if (currentIndex >= 1) {
                parent.removeViewAt(currentIndex);
                parent.addView(widgetWithMenuCurrentlyDisplayed, currentIndex - 1);
                serializeState();
            }
        } else if (stringId == R.string.menu_widget_move_down) {
            int currentIndex = parent.indexOfChild(widgetWithMenuCurrentlyDisplayed);
            if (currentIndex < parent.getChildCount() - 1) {
                parent.removeViewAt(currentIndex);
                parent.addView(widgetWithMenuCurrentlyDisplayed, currentIndex + 1);
                serializeState();
            }
        }
    }

    /**
     * Set new height to host view of widget.
     *
     * @param hostView host view for widget
     * @param lineSize height of widget given in lines
     */
    private void applyWidgetSpec(@NonNull AppWidgetHostView hostView, @NonNull WidgetLayoutSpec spec) {
        hostView.setTag(R.id.widgetLayout, spec);
        int height = (int) (spec.lineSize * getLineHeight());
        hostView.setMinimumHeight(height);

        int availableWidth = widgetArea.getWidth();
        if (availableWidth <= 0) {
            availableWidth = mainActivity.getResources().getDisplayMetrics().widthPixels - DrawableUtils.dpToPx(mainActivity, 24);
        }
        int widthParam = spec.widthPct >= 100
                ? ViewGroup.LayoutParams.MATCH_PARENT
                : Math.max(DrawableUtils.dpToPx(mainActivity, 120), (availableWidth * spec.widthPct) / 100);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(widthParam, height);
        params.gravity = spec.gravity;
        params.bottomMargin = getWidgetSpacingPx();
        hostView.setLayoutParams(params);
        hostView.requestLayout();
    }

    private void showResizePositionDialog(@NonNull AppWidgetHostView hostView) {
        WidgetLayoutSpec spec = getSpec(hostView);
        LinearLayout container = new LinearLayout(mainActivity);
        container.setOrientation(LinearLayout.VERTICAL);
        int pad = DrawableUtils.dpToPx(mainActivity, 20);
        container.setPadding(pad, pad / 2, pad, pad / 2);

        android.widget.TextView heightLabel = new android.widget.TextView(mainActivity);
        heightLabel.setText(mainActivity.getString(R.string.widget_height_lines, spec.lineSize));
        container.addView(heightLabel);

        android.widget.SeekBar heightSeek = new android.widget.SeekBar(mainActivity);
        heightSeek.setMax(MAX_WIDGET_LINE_SIZE - MIN_WIDGET_LINE_SIZE);
        heightSeek.setProgress(spec.lineSize - MIN_WIDGET_LINE_SIZE);
        heightSeek.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(android.widget.SeekBar seekBar, int progress, boolean fromUser) {
                spec.lineSize = progress + MIN_WIDGET_LINE_SIZE;
                heightLabel.setText(mainActivity.getString(R.string.widget_height_lines, spec.lineSize));
                applyWidgetSpec(hostView, spec);
            }

            @Override
            public void onStartTrackingTouch(android.widget.SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(android.widget.SeekBar seekBar) {
                serializeState();
            }
        });
        container.addView(heightSeek);

        android.widget.TextView widthLabel = new android.widget.TextView(mainActivity);
        widthLabel.setPadding(0, DrawableUtils.dpToPx(mainActivity, 14), 0, DrawableUtils.dpToPx(mainActivity, 6));
        widthLabel.setText(R.string.widget_width_label);
        container.addView(widthLabel);

        com.google.android.material.chip.ChipGroup widthChips = new com.google.android.material.chip.ChipGroup(mainActivity);
        widthChips.setSingleSelection(true);
        widthChips.setSelectionRequired(true);
        int[] widths = new int[]{100, 80, 50};
        String[] widthNames = new String[]{"100%", "80%", "50%"};
        for (int i = 0; i < widths.length; i++) {
            final int pct = widths[i];
            com.google.android.material.chip.Chip chip = new com.google.android.material.chip.Chip(mainActivity);
            chip.setId(View.generateViewId());
            chip.setText(widthNames[i]);
            chip.setCheckable(true);
            chip.setChecked(spec.widthPct == pct);
            chip.setOnClickListener(v -> {
                spec.widthPct = pct;
                applyWidgetSpec(hostView, spec);
                serializeState();
            });
            widthChips.addView(chip);
        }
        container.addView(widthChips);

        android.widget.TextView alignLabel = new android.widget.TextView(mainActivity);
        alignLabel.setPadding(0, DrawableUtils.dpToPx(mainActivity, 14), 0, DrawableUtils.dpToPx(mainActivity, 6));
        alignLabel.setText(R.string.widget_align_label);
        container.addView(alignLabel);

        com.google.android.material.chip.ChipGroup alignChips = new com.google.android.material.chip.ChipGroup(mainActivity);
        alignChips.setSingleSelection(true);
        alignChips.setSelectionRequired(true);
        int[] gravities = new int[]{android.view.Gravity.START, android.view.Gravity.CENTER_HORIZONTAL, android.view.Gravity.END};
        int[] alignRes = new int[]{R.string.widget_align_left, R.string.widget_align_center, R.string.widget_align_right};
        for (int i = 0; i < gravities.length; i++) {
            final int g = gravities[i];
            com.google.android.material.chip.Chip chip = new com.google.android.material.chip.Chip(mainActivity);
            chip.setId(View.generateViewId());
            chip.setText(alignRes[i]);
            chip.setCheckable(true);
            chip.setChecked(spec.gravity == g);
            chip.setOnClickListener(v -> {
                spec.gravity = g;
                applyWidgetSpec(hostView, spec);
                serializeState();
            });
            alignChips.addView(chip);
        }
        container.addView(alignChips);

        new com.google.android.material.dialog.MaterialAlertDialogBuilder(mainActivity)
                .setTitle(R.string.menu_widget_resize_position)
                .setView(container)
                .setPositiveButton(android.R.string.ok, (d, w) -> serializeState())
                .show();
    }

    /**
     * @return true, if widget can be shrunk to given number of lines
     */
    private boolean canShrinkTo(int lineSize, AppWidgetProviderInfo appWidgetInfo) {
        return lineSize >= MIN_WIDGET_LINE_SIZE && appWidgetInfo != null;
    }

    /**
     * @return true, if widget can be grown to given number of lines
     */
    private boolean canGrowTo(int lineSize, AppWidgetProviderInfo appWidgetInfo) {
        return lineSize <= MAX_WIDGET_LINE_SIZE && appWidgetInfo != null;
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

        addWidget(appWidgetId, Math.max(INITIAL_WIDGET_LINE_SIZE, getLineSize(getMinHeight(appWidgetInfo))));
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

    public void onStart() {
        if (mAppWidgetHost != null && widgetArea != null && widgetArea.getChildCount() > 0) {
            try {
                mAppWidgetHost.startListening();
                listeningInstance = new WeakReference<>(this);
            } catch (RuntimeException e) {
                Log.w(TAG, "Unable to start widget host listening", e);
            }
        }
    }

    public void onStop() {
        if (listeningInstance.get() == this && mAppWidgetHost != null) {
            listeningInstance.clear();
            try {
                mAppWidgetHost.stopListening();
            } catch (RuntimeException e) {
                Log.w(TAG, "Unable to stop widget host listening", e);
            }
        }
    }

    public void onDestroy() {
        onStop();
    }

    public void onConfigurationChanged(Configuration newConfig) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            restoreWidgets();
        }
    }
}
