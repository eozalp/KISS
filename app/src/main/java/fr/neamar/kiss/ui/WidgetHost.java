package fr.neamar.kiss.ui;

import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetHostView;
import android.appwidget.AppWidgetProviderInfo;
import android.content.Context;
import android.content.res.Resources;

import fr.neamar.kiss.utils.Log;

public class WidgetHost extends AppWidgetHost {

    private static final String TAG = WidgetHost.class.getSimpleName();

    private final WidgetProvidersUpdateCallback mWidgetsUpdateCallback;

    public WidgetHost(Context context, int hostId, WidgetProvidersUpdateCallback widgetProvidersUpdateCallback) {
        super(context, hostId);
        this.mWidgetsUpdateCallback = widgetProvidersUpdateCallback;
    }

    @Override
    protected AppWidgetHostView onCreateView(Context context, int appWidgetId, AppWidgetProviderInfo appWidget) {
        // We need to create a custom view to handle long click events
        return new WidgetView(context);
    }

    @Override
    public void startListening() {
        try {
            super.startListening();
            Log.d(TAG, "Start listening");
        } catch (Resources.NotFoundException e) {
            Log.w(TAG, "Start listening failed", e);
            // Widgets app was just updated?
            // See https://github.com/Neamar/KISS/issues/959
        }
    }

    @Override
    public void stopListening() {
        try {
            super.stopListening();
            Log.d(TAG, "Stop listening");
        } catch (NullPointerException e) {
            // Ignore, happens on some widgets down the stack trace.
            Log.w(TAG, "Stop listening failed", e);
        }
        // NEVER call clearViews() here! stopListening() runs in onStop() whenever the user opens
        // another app; clearing mViews detaches all live AppWidgetHostViews so they stop receiving
        // updates when startListening() resumes in onStart().
    }

    public void clearHostViews() {
        clearViews();
    }

    @Override
    protected void onProvidersChanged() {
        super.onProvidersChanged();
        Log.d(TAG, "Providers changed");
        if (mWidgetsUpdateCallback != null) {
            mWidgetsUpdateCallback.onProvidersUpdated();
        }
    }

    /**
     * Callback interface for packages list update.
     */
    @FunctionalInterface
    public interface WidgetProvidersUpdateCallback {
        /**
         * Gets called when widget providers list changes
         */
        void onProvidersUpdated();
    }

}