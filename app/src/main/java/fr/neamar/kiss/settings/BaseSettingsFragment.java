package fr.neamar.kiss.settings;

import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.DialogFragment;
import androidx.preference.Preference;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceScreen;
import androidx.recyclerview.widget.RecyclerView;

import fr.neamar.kiss.DataHandler;
import fr.neamar.kiss.KissApplication;
import fr.neamar.kiss.R;
import fr.neamar.kiss.SettingsActivity;
import fr.neamar.kiss.preference.AddSearchProviderPreference;
import fr.neamar.kiss.preference.AddSearchProviderPreferenceDialogFragment;
import fr.neamar.kiss.preference.ColorPreference;
import fr.neamar.kiss.preference.ColorPreferenceDialogFragment;
import fr.neamar.kiss.preference.DialogShowingPreference;
import fr.neamar.kiss.preference.DialogShowingPreferenceDialogFragment;

/**
 * Base class for each settings screen.
 * Each screen has its own preferences XML, and handles the UI logic of the preferences it displays.
 * Side effects that must happen regardless of the screen (e.g. after importing settings) are in {@link fr.neamar.kiss.SettingsActivity}.
 */
public abstract class BaseSettingsFragment extends PreferenceFragmentCompat implements SharedPreferences.OnSharedPreferenceChangeListener {
    private static final String DIALOG_FRAGMENT_TAG = "fr.neamar.kiss.settings.DIALOG";
    /**
     * Key of the preference to scroll to when opening the screen, e.g. from search
     */
    public static final String ARG_SCROLL_TO_KEY = "scroll-to-key";

    protected SharedPreferences prefs;

    // Kept as a field: SharedPreferences only keeps weak references to listeners
    private final SharedPreferences.OnSharedPreferenceChangeListener restartListener = this::requireRestartIfNeeded;

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        applyExpressiveSettingsListStyle();
        Bundle args = getArguments();
        String key = args == null ? null : args.getString(ARG_SCROLL_TO_KEY);
        if (key != null) {
            // Only once, not when coming back to this screen
            args.remove(ARG_SCROLL_TO_KEY);
            scrollToPreference(key);
        }
    }

    private void applyExpressiveSettingsListStyle() {
        setDivider(null);
        setDividerHeight(0);
        RecyclerView listView = getListView();
        if (listView == null) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        int sidePad = Math.round(14 * density);
        int topPad = Math.round(6 * density);
        int bottomPad = Math.round(28 * density);
        int cardGap = Math.round(8 * density);

        listView.setPadding(sidePad, topPad, sidePad, bottomPad);
        listView.setClipToPadding(false);
        listView.addItemDecoration(new RecyclerView.ItemDecoration() {
            @Override
            public void getItemOffsets(@NonNull Rect outRect, @NonNull View itemView, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
                if (itemView.isClickable()) {
                    outRect.bottom = cardGap;
                } else {
                    outRect.top = cardGap;
                    outRect.bottom = Math.round(4 * density);
                }
            }
        });
        listView.addOnChildAttachStateChangeListener(new RecyclerView.OnChildAttachStateChangeListener() {
            @Override
            public void onChildViewAttachedToWindow(@NonNull View child) {
                if (child.isClickable()) {
                    child.setBackgroundResource(R.drawable.settings_card_bg);
                    android.widget.ImageView iconView = child.findViewById(android.R.id.icon);
                    if (iconView != null && iconView.getDrawable() != null) {
                        int accent = fr.neamar.kiss.UIColors.getPrimaryColor(requireContext());
                        iconView.setColorFilter(accent, android.graphics.PorterDuff.Mode.SRC_IN);
                        android.graphics.drawable.GradientDrawable circle = new android.graphics.drawable.GradientDrawable();
                        circle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                        circle.setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 28));
                        iconView.setBackground(circle);
                        int iconPad = Math.round(8 * density);
                        iconView.setPadding(iconPad, iconPad, iconPad, iconPad);
                    }
                } else {
                    child.setBackground(null);
                }
            }

            @Override
            public void onChildViewDetachedFromWindow(@NonNull View child) {
            }
        });
    }

    @Override
    public void setPreferenceScreen(PreferenceScreen preferenceScreen) {
        if (preferenceScreen != null) {
            removeUnavailablePreferences(preferenceScreen);
            markSubscreens(preferenceScreen);
        }
        super.setPreferenceScreen(preferenceScreen);
    }

    private void removeUnavailablePreferences(PreferenceGroup group) {
        for (int i = group.getPreferenceCount() - 1; i >= 0; i--) {
            Preference preference = group.getPreference(i);
            if (!isAvailable(preference)) {
                group.removePreference(preference);
            } else if (preference instanceof PreferenceGroup) {
                removeUnavailablePreferences((PreferenceGroup) preference);
            }
        }
    }

    /**
     * Some settings only exist on some versions of Android.
     * Set in preferences XML with "minSdk" and "maxSdk" extras.
     */
    static boolean isAvailable(@NonNull Preference preference) {
        Bundle extras = preference.peekExtras();
        return extras == null
                || (Build.VERSION.SDK_INT >= extras.getInt("minSdk", 0)
                && Build.VERSION.SDK_INT <= extras.getInt("maxSdk", Integer.MAX_VALUE));
    }

    /**
     * Display a chevron on preferences opening another screen, to tell them apart from actual settings
     */
    private void markSubscreens(PreferenceGroup group) {
        for (int i = 0; i < group.getPreferenceCount(); i++) {
            Preference preference = group.getPreference(i);
            if (preference instanceof PreferenceGroup) {
                markSubscreens((PreferenceGroup) preference);
            } else if (preference.getFragment() != null) {
                preference.setWidgetLayoutResource(R.layout.pref_subscreen_widget);
            }
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        requireActivity().setTitle(getPreferenceScreen().getTitle());
        getPrefs().registerOnSharedPreferenceChangeListener(this);
        getPrefs().registerOnSharedPreferenceChangeListener(restartListener);
    }

    @Override
    public void onPause() {
        super.onPause();
        getPrefs().unregisterOnSharedPreferenceChangeListener(this);
        getPrefs().unregisterOnSharedPreferenceChangeListener(restartListener);
    }

    /**
     * Restart when a preference with a "restart" extra changes, see {@link SettingsActivity#requireRestart(boolean)}
     */
    private void requireRestartIfNeeded(SharedPreferences sharedPreferences, @Nullable String key) {
        Preference preference = key == null ? null : findPreference(key);
        Bundle extras = preference == null ? null : preference.peekExtras();
        String restart = extras == null ? null : extras.getString("restart");
        if (restart != null) {
            ((SettingsActivity) requireActivity()).requireRestart("settings".equals(restart));
        }
    }

    @Override
    public void onSharedPreferenceChanged(SharedPreferences sharedPreferences, @Nullable String key) {
        // Override to update the preferences displayed on this screen
    }

    protected SharedPreferences getPrefs() {
        if (prefs == null) {
            prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
        }
        return prefs;
    }

    protected DataHandler getDataHandler() {
        return KissApplication.getApplication(requireContext()).getDataHandler();
    }

    /**
     * Run some code when the dialog of a {@link DialogShowingPreference} on this screen is closed
     */
    protected void setOnDialogClosedListener(@NonNull String key, @NonNull DialogShowingPreference.OnDialogClosedListener listener) {
        DialogShowingPreference preference = findPreference(key);
        if (preference != null) {
            preference.setOnDialogClosedListener(listener);
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onDisplayPreferenceDialog(@NonNull Preference preference) {
        DialogFragment dialogFragment = null;
        if (preference instanceof DialogShowingPreference) {
            dialogFragment = DialogShowingPreferenceDialogFragment.newInstance(preference.getKey());
        } else if (preference instanceof ColorPreference) {
            dialogFragment = ColorPreferenceDialogFragment.newInstance(preference.getKey());
        } else if (preference instanceof AddSearchProviderPreference) {
            dialogFragment = AddSearchProviderPreferenceDialogFragment.newInstance(preference.getKey());
        }

        if (dialogFragment == null) {
            super.onDisplayPreferenceDialog(preference);
            return;
        }

        // check if dialog is already showing
        if (getParentFragmentManager().findFragmentByTag(DIALOG_FRAGMENT_TAG) != null) {
            return;
        }
        // PreferenceDialogFragmentCompat requires its target fragment to retrieve the preference
        dialogFragment.setTargetFragment(this, 0);
        dialogFragment.show(getParentFragmentManager(), DIALOG_FRAGMENT_TAG);
    }
}
