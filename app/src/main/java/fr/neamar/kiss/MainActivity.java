package fr.neamar.kiss;

import static android.content.res.Configuration.UI_MODE_NIGHT_MASK;
import static android.view.HapticFeedbackConstants.LONG_PRESS;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Configuration;
import android.database.DataSetObserver;
import android.graphics.PointF;
import android.graphics.Rect;
import android.os.AsyncTask;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.PopupWindow;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.DialogFragment;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import fr.neamar.kiss.adapter.RecordAdapter;
import fr.neamar.kiss.broadcast.IncomingCallHandler;
import fr.neamar.kiss.dataprovider.simpleprovider.SearchProvider;
import fr.neamar.kiss.forwarder.ForwarderManager;
import fr.neamar.kiss.pojo.SearchPojo;
import fr.neamar.kiss.result.Result;
import fr.neamar.kiss.searcher.QueryInterface;
import fr.neamar.kiss.searcher.SearchHandler;
import fr.neamar.kiss.searcher.Searcher;
import fr.neamar.kiss.settings.SettingsFragment;
import fr.neamar.kiss.ui.AnimatedListView;
import fr.neamar.kiss.ui.KeyboardScrollHider;
import fr.neamar.kiss.ui.ListPopup;
import fr.neamar.kiss.ui.SearchEditText;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.PackageManagerUtils;
import fr.neamar.kiss.utils.Permission;
import fr.neamar.kiss.utils.SystemUiVisibilityHelper;
import fr.neamar.kiss.utils.TrimmingTextChangedListener;

public class MainActivity extends AppCompatActivity implements QueryInterface, KeyboardScrollHider.KeyboardHandler, View.OnTouchListener {
    private static final Handler GC_HANDLER = new Handler(Looper.getMainLooper());
    private static final Runnable GC_AFTER_LOAD = () -> AsyncTask.THREAD_POOL_EXECUTOR.execute(System::gc);

    public static final String START_LOAD = "fr.neamar.summon.START_LOAD";
    public static final String LOAD_OVER = "fr.neamar.summon.LOAD_OVER";
    public static final String REFRESH_FAVORITES = "fr.neamar.summon.REFRESH_FAVORITES";

    protected static final String TAG = MainActivity.class.getSimpleName();

    /**
     * Adapter to display records
     */
    public RecordAdapter adapter;

    /**
     * Store user preferences
     */
    public SharedPreferences prefs;

    /**
     * View for the Search text
     */
    public SearchEditText searchEditText;

    /**
     * Main list view
     */
    public AnimatedListView list;
    public android.widget.GridView resultGrid;
    public View listContainer;
    /**
     * View to display when list is empty
     */
    public View emptyListView;
    /**
     * Utility for automatically hiding the keyboard when scrolling down
     */
    public KeyboardScrollHider hider;

    /**
     * The ViewGroup that wraps the buttons at the right hand side of the searchEditText
     */
    public ViewGroup rightHandSideButtonsWrapper;
    /**
     * Menu button
     */
    public ImageView menuButton;
    /**
     * Kiss bar
     */
    public View kissBar;
    /**
     * Favorites bar. Can be either the favorites within the KISS bar,
     * or the external favorites bar (default)
     */
    public RecyclerView favoritesBar;
    /**
     * Progress bar displayed when loading
     */
    private View loaderSpinner;
    private View proactiveContextBar;
    private ImageView proactiveIcon;
    private TextView proactiveTitle;
    private TextView proactiveAction;
    private View proactiveDismiss;
    private String dismissedProactiveId = null;

    /**
     * The ViewGroup that wraps the buttons at the left hand side of the searchEditText
     */
    public ViewGroup leftHandSideButtonsWrapper;
    /**
     * Launcher button, can be clicked to display all apps
     */
    // TODO: Check what's wrong with launcherButton. It is an ImageView, but it's not visible anymore if declared as ImageView here.
    public View launcherButton;

    /**
     * Launcher button's white counterpart, which appears when launcher button is clicked
     */
    public View whiteLauncherButton;
    /**
     * "X" button to empty the search field
     */
    public ImageView clearButton;

    /**
     * SystemUiVisibility helper
     */
    private SystemUiVisibilityHelper systemUiVisibilityHelper;

    /**
     * Should keyboard be shown on focus of window?
     */
    Boolean showKeyboardOnFocus = null;

    /**
     * The system may drop a keyboard request made while a window transition runs (e.g. when coming back to KISS):
     * ask again a few times until the keyboard is visible.
     */
    private static final int KEYBOARD_RETRY_DELAY = 1000;
    private static final int KEYBOARD_RETRIES = 2;
    private int keyboardRetries = 0;
    private final Runnable retryShowKeyboard = this::retryShowKeyboard;

    /**
     * Where the touch that should hide the keyboard once it moves started, null when no hide is pending.
     * Hiding on touch down would resize the list under a long press, and misplace its popup.
     */
    private PointF hideKeyboardTouchStart = null;

    /**
     * Is the KISS bar currently displayed?
     * (flag updated before animation is over)
     */
    private static final String STATE_DISPLAYING_KISS_BAR = "displayingKissBar";
    private boolean isDisplayingKissBar = false;

    private PopupWindow mPopup;

    private ForwarderManager forwarderManager;
    private Permission permissionManager;
    private OnBackPressedCallback onBackPressedCallback;
    private fr.neamar.kiss.ui.ZenGlanceController zenGlanceController;
    private android.view.ViewGroup livingGlassVessel;
    private View vesselDivider;
    private View instantAnswerRow;
    private TextView instantAnswerValue;
    private TextView instantAnswerAction;
    private View dotQuickStrip;
    private boolean dotStripPopulated = false;
    private View minimizedPreviewDock;
    private android.widget.LinearLayout minimizedPreviewStrip;
    private final List<Runnable> minimizedDismissCleanups = new ArrayList<>();
    private final java.util.LinkedHashSet<String> selectedFilePaths = new java.util.LinkedHashSet<>();
    private View fileBatchBar;
    private TextView fileBatchCount;
    private View actionHintBar;
    private android.widget.LinearLayout actionHintContent;
    private boolean actionModeActive = false;
    private String actionModeBaseQuery = "";
    private boolean suppressActionTextWatcher = false;
    private List<Result.QuickAction> activeQuickActions = java.util.Collections.emptyList();
    private int lastNightMode;

    /**
     * Called when the activity is first created.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // During a full backup restore, Android may start the process in restricted mode with a plain Application.
        // The system kills that process once the restore is over and the launcher is started again normally.
        if (!(getApplication() instanceof KissApplication)) {
            Log.w(TAG, "Not running in KissApplication, process is likely in restricted mode (backup/restore)");
            finish();
            return;
        }

        /*
         * Initialize preferences
         */
        prefs = PreferenceManager.getDefaultSharedPreferences(this);
        lastNightMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        // Migrate the former "bigger favorites bar" toggle (also arrives through imports of old exports)
        if (prefs.contains("large-favorites-bar")) {
            prefs.edit()
                    .putString("favorites-bar-size", prefs.getBoolean("large-favorites-bar", false) ? "large" : "medium")
                    .remove("large-favorites-bar")
                    .apply();
        }
        SettingsFragment.setDefaultValues(this, false);

        /*
         * Initialize all forwarders
         */
        forwarderManager = new ForwarderManager(this);
        permissionManager = new Permission(this);

        this.onBackPressedCallback = new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                MainActivity.this.handleOnBackPressed();
            }
        };
        getOnBackPressedDispatcher().addCallback(onBackPressedCallback);

        /*
         * Initialize data handler and start loading providers
         */
        KissApplication.getApplication(this).getDataHandler().setMainActivity(this);

        /*
         * Set the view and store all useful components
         */
        setContentView(R.layout.main);
        this.list = this.findViewById(android.R.id.list);
        this.resultGrid = this.findViewById(R.id.resultGrid);
        this.listContainer = (View) this.list.getParent();
        this.emptyListView = this.findViewById(android.R.id.empty);
        this.kissBar = findViewById(R.id.mainKissbar);
        this.rightHandSideButtonsWrapper = findViewById(R.id.rightHandSideButtonsWrapper);
        this.menuButton = findViewById(R.id.menuButton);
        this.searchEditText = findViewById(R.id.searchEditText);
        this.loaderSpinner = findViewById(R.id.loaderBar);
        this.proactiveContextBar = findViewById(R.id.proactiveContextBar);
        this.proactiveIcon = findViewById(R.id.proactiveIcon);
        this.proactiveTitle = findViewById(R.id.proactiveTitle);
        this.proactiveAction = findViewById(R.id.proactiveAction);
        this.proactiveDismiss = findViewById(R.id.proactiveDismiss);
        this.leftHandSideButtonsWrapper = findViewById(R.id.leftHandSideButtonsWrapper);
        this.launcherButton = findViewById(R.id.launcherButton);
        this.whiteLauncherButton = findViewById(R.id.whiteLauncherButton);
        this.clearButton = findViewById(R.id.clearButton);
        this.livingGlassVessel = findViewById(R.id.livingGlassVessel);
        this.vesselDivider = findViewById(R.id.vesselDivider);
        this.instantAnswerRow = findViewById(R.id.instantAnswerRow);
        this.instantAnswerValue = findViewById(R.id.instantAnswerValue);
        this.instantAnswerAction = findViewById(R.id.instantAnswerAction);
        this.dotQuickStrip = findViewById(R.id.dotQuickStrip);
        this.minimizedPreviewDock = findViewById(R.id.minimizedPreviewDock);
        this.minimizedPreviewStrip = findViewById(R.id.minimizedPreviewStrip);
        this.zenGlanceController = new fr.neamar.kiss.ui.ZenGlanceController(findViewById(R.id.mainRoot), prefs);
        fr.neamar.kiss.ui.KineticMotion.attachPressCompression(this.proactiveContextBar, prefs);
        fr.neamar.kiss.ui.KineticMotion.attachPressCompression(this.instantAnswerRow, prefs);

        View focusVeil = findViewById(R.id.focusVeil);
        if (focusVeil != null) {
            focusVeil.setOnClickListener(v -> {
                clearSearchText();
                hideKeyboard();
                hideDotQuickStrip();
            });
        }

        /*
         * Initialize components behavior
         * Note that a lot of behaviors are also initialized through the forwarderManager.onCreate() call.
         */
        displayLoader(true);

        // Add touch listener for history popup to root view
        findViewById(android.R.id.content).setOnTouchListener(this);

        // add history popup touch listener to empty view (prevents it from not working there)
        this.emptyListView.setOnTouchListener(this);

        // Create adapter for records
        this.adapter = new RecordAdapter(this, new ArrayList<>());
        this.list.setAdapter(this.adapter);
        configureResultGridMode();

        this.list.setOnItemClickListener((parent, v, position, id) -> adapter.onClick(position, v));
        this.list.setOnItemLongClickListener((parent, v, pos, id) -> {
            adapter.onLongClick(pos, v);
            return true;
        });
        // Uncapped lazy pagination when scrolling up through ANY data command (.f, .s, .n, .c, .i, .p)
        this.list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            private boolean loadingPage = false;

            @Override
            public void onScrollStateChanged(android.widget.AbsListView view, int scrollState) {
            }

            @Override
            public void onScroll(android.widget.AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                if (loadingPage || totalItemCount == 0 || firstVisibleItem > 5) {
                    return;
                }
                String currentQ = searchEditText != null ? searchEditText.getText().toString().trim() : "";
                fr.neamar.kiss.dataprovider.simpleprovider.PaginatedProvider pp =
                        KissApplication.getApplication(MainActivity.this).getDataHandler().getPaginatedProviderForQuery(currentQ);
                if (pp == null || !pp.hasMorePages()) {
                    return;
                }
                loadingPage = true;
                try {
                    View firstChild = view.getChildAt(0);
                    int topOffset = firstChild != null ? firstChild.getTop() : 0;
                    int added = adapter.prependPojos(pp.loadNextPage());
                    if (added > 0) {
                        list.setSelectionFromTop(firstVisibleItem + added, topOffset);
                    }
                } finally {
                    loadingPage = false;
                }
            }
        });
        if (this.resultGrid != null) {
            this.resultGrid.setAdapter(this.adapter);
            this.resultGrid.setOnItemClickListener((parent, v, position, id) -> adapter.onClick(position, v));
            this.resultGrid.setOnItemLongClickListener((parent, v, pos, id) -> {
                adapter.onLongClick(pos, v);
                return true;
            });
        }

        // Clear text content when touching the cross button
        clearButton.setOnClickListener(v -> clearSearchText());

        // Display menu
        menuButton.setOnClickListener(this::onMenuButtonClicked);

        // Display KISS menu (long-press opens one-handed Dot Quick Strip)
        launcherButton.setOnClickListener(this::onLauncherButtonClicked);
        launcherButton.setOnLongClickListener(v -> {
            toggleDotQuickStrip();
            return true;
        });
        whiteLauncherButton.setOnClickListener(this::onLauncherButtonClicked);

        // Swipe right on search pill opens Dot Quick Strip; swipe left clears & returns to stillness
        View searchBarContainer = findViewById(R.id.searchEditLayout);
        if (searchBarContainer != null) {
            final android.view.GestureDetector pillGestures = new android.view.GestureDetector(this,
                    new android.view.GestureDetector.SimpleOnGestureListener() {
                        @Override
                        public boolean onFling(MotionEvent e1, @NonNull MotionEvent e2, float velocityX, float velocityY) {
                            if (e1 == null) return false;
                            float dx = e2.getX() - e1.getX();
                            float dy = e2.getY() - e1.getY();
                            if (Math.abs(dx) > Math.abs(dy) && Math.abs(dx) > 70) {
                                if (dx > 0) {
                                    toggleDotQuickStrip();
                                } else {
                                    hideDotQuickStrip();
                                    clearSearchText();
                                    hideKeyboard();
                                }
                                return true;
                            }
                            return false;
                        }
                    });
            searchBarContainer.setOnTouchListener((v, event) -> {
                pillGestures.onTouchEvent(event);
                return false;
            });
        }

        // Morph the single Living Glass Vessel seamlessly as results appear, narrow, or dissolve
        this.adapter.registerDataSetObserver(new DataSetObserver() {
            @Override
            public void onChanged() {
                super.onChanged();
                if (adapter.isEmpty()) {
                    if (listContainer.getVisibility() == View.VISIBLE) {
                        fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(livingGlassVessel, prefs);
                        listContainer.setVisibility(View.GONE);
                        updateVesselDivider();
                    }
                    emptyListView.setVisibility(View.GONE);
                } else {
                    fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(livingGlassVessel, prefs);
                    if (listContainer.getVisibility() != View.VISIBLE) {
                        listContainer.setVisibility(View.VISIBLE);
                        listContainer.setAlpha(1f);
                        listContainer.setTranslationY(0f);
                        updateVesselDivider();
                    }
                    listContainer.requestLayout();
                    emptyListView.setVisibility(View.GONE);
                }

                forwarderManager.onDataSetChanged();
            }
        });

        // Live syntax highlighting & CLI Latch Pulse for .dot commands inside SearchEditText
        searchEditText.addTextChangedListener(new android.text.TextWatcher() {
            private android.text.style.ForegroundColorSpan activeColorSpan;
            private android.text.style.StyleSpan activeStyleSpan;
            private boolean wasDotMode = false;

            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {
                if (activeColorSpan != null) {
                    s.removeSpan(activeColorSpan);
                    activeColorSpan = null;
                }
                if (activeStyleSpan != null) {
                    s.removeSpan(activeStyleSpan);
                    activeStyleSpan = null;
                }
                boolean isDotNow = s.length() > 0 && s.charAt(0) == '.';
                if (isDotNow) {
                    int end = s.length();
                    for (int i = 1; i < s.length(); i++) {
                        if (Character.isWhitespace(s.charAt(i))) {
                            end = i;
                            break;
                        }
                    }
                    activeColorSpan = new android.text.style.ForegroundColorSpan(UIColors.getPrimaryColor(MainActivity.this));
                    activeStyleSpan = new android.text.style.StyleSpan(android.graphics.Typeface.BOLD);
                    s.setSpan(activeColorSpan, 0, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    s.setSpan(activeStyleSpan, 0, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    if (!wasDotMode) {
                        fr.neamar.kiss.ui.KineticMotion.pulseCliLatch(launcherButton, prefs);
                    }
                }
                wasDotMode = isDotNow;
            }
        });

        // Keyboard Action Mode (" ." or double-space) — Vimium-for-thumbs without breaking input bar
        searchEditText.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(android.text.Editable s) {
                if (suppressActionTextWatcher) {
                    return;
                }
                handleActionModeTextChange(s);
            }
        });

        // Listen to changes
        searchEditText.addTextChangedListener(new TrimmingTextChangedListener(true, (changedText) -> {
            if (suppressActionTextWatcher || actionModeActive) {
                return;
            }
            if (isViewingAllApps()) {
                displayKissBar(false, false);
            }
            updateSearchRecords(false, changedText);
        }));

        // Fixes bug when dropping onto a textEdit widget which can cause a NPE
        // This fix should be on ALL TextEdit Widgets !!!
        // See : https://stackoverflow.com/a/23483957
        searchEditText.setOnDragListener((v, event) -> true);

        // On validate, launch first record
        searchEditText.setOnEditorActionListener((v, actionId, event) -> {
            // Back key, forwarded on key up by SearchEditText
            if (actionId == android.R.id.closeButton) {
                if (mPopup != null) {
                    mPopup.dismiss();
                    return true;
                }
                hider.fixScroll();
                return false;
            }

            // Hardware keyboards send both key down and key up for Enter: only act once
            if (event != null && event.getAction() != KeyEvent.ACTION_DOWN) {
                return true;
            }

            if (actionModeActive && adapter != null && adapter.getCount() > 0) {
                int targetPos = adapter.getSpotlightPosition();
                exitActionMode(true);
                if (targetPos >= 0 && targetPos < adapter.getCount()) {
                    adapter.onClick(targetPos, v);
                }
                return true;
            }
            String currentText = v.getText().toString();
            String trimmedEnter = currentText.trim();
            if (trimmedEnter.equalsIgnoreCase(".h.doc") || trimmedEnter.equalsIgnoreCase(".h.docs")) {
                clearSearchText();
                hideKeyboard();
                fr.neamar.kiss.ui.CommandDocsSheet.show(MainActivity.this);
                return true;
            }
            if (trimmedEnter.equalsIgnoreCase(".d.now")) {
                clearSearchText();
                hideKeyboard();
                fr.neamar.kiss.command.SystemNerves.executeNerve(
                        MainActivity.this, fr.neamar.kiss.command.SystemNerves.NERVE_LIVE_PULSE);
                return true;
            }
            if (trimmedEnter.equalsIgnoreCase(".drop")) {
                clearSearchText();
                hideKeyboard();
                fr.neamar.kiss.command.WiFiDropServer.showDropSheet(MainActivity.this);
                return true;
            }
            if (trimmedEnter.equalsIgnoreCase(".qr") || trimmedEnter.toLowerCase(java.util.Locale.ROOT).startsWith(".qr ")) {
                String qrPayload = trimmedEnter.length() > 3 ? trimmedEnter.substring(3).trim() : "";
                if (qrPayload.isEmpty()) {
                    String clip = fr.neamar.kiss.utils.ClipboardUtils.getClipboardText(MainActivity.this);
                    qrPayload = clip != null ? clip.trim() : "";
                }
                clearSearchText();
                hideKeyboard();
                fr.neamar.kiss.utils.QrCodeEncoder.showQrSheet(
                        MainActivity.this, getString(R.string.qr_sheet_title), qrPayload);
                return true;
            }
            if (trimmedEnter.equalsIgnoreCase(".pin") || trimmedEnter.toLowerCase(java.util.Locale.ROOT).startsWith(".pin ")) {
                String thought = trimmedEnter.length() > 4 ? trimmedEnter.substring(4).trim() : "";
                fr.neamar.kiss.ui.ZenGlanceController.setPinnedThought(prefs, thought);
                clearSearchText();
                hideKeyboard();
                if (zenGlanceController != null) {
                    zenGlanceController.confirmHaptic(v);
                    zenGlanceController.refresh();
                    zenGlanceController.showWhisper(getString(thought.isEmpty()
                            ? R.string.mindful_pin_cleared : R.string.mindful_pin_saved));
                }
                return true;
            }
            if (prefs.getBoolean("always-default-web-search-on-enter", false)
                    && !fr.neamar.kiss.command.CommandParser.isDotCommand(currentText)) {
                SearchPojo pojo = SearchProvider.getDefaultSearch(currentText, MainActivity.this, prefs);
                if (pojo != null) {
                    Result.fromPojo(MainActivity.this, pojo).fastLaunch(MainActivity.this, null);
                }
            } else {
                adapter.onClick(adapter.getCount() - 1, v);
            }

            return true;
        });

        registerForContextMenu(menuButton);

        // When scrolling down on the list,
        // Hide the keyboard.
        this.hider = new KeyboardScrollHider(this,
                this.list,
                this.findViewById(R.id.listEdgeEffect)
        );
        this.hider.start();

        // Enable/disable phone broadcast receiver
        IncomingCallHandler.setEnabled(this, prefs.getBoolean("enable-phone-history", false));

        // Hide the "X" after the text field, instead displaying the menu button
        displayClearOnInput();

        systemUiVisibilityHelper = new SystemUiVisibilityHelper(this, false);

        requestSearchFocusIfNeeded();

        /*
         * Defer everything else to the forwarders
         */
        forwarderManager.onCreate();

        if (savedInstanceState != null && savedInstanceState.getBoolean(STATE_DISPLAYING_KISS_BAR)) {
            // Posted so it runs once the view is attached, after onResume() hid the app list
            kissBar.post(() -> displayKissBar(true));
        }
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean(STATE_DISPLAYING_KISS_BAR, isDisplayingKissBar);
    }

    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenu.ContextMenuInfo menuInfo) {
        super.onCreateContextMenu(menu, v, menuInfo);
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.menu_main, menu);

        MenuItem privateSpaceItem = menu.findItem(R.id.private_space);
        if (privateSpaceItem != null) {
            UserHandle privateUser = getPrivateUser();
            if (privateUser == null) {
                privateSpaceItem.setVisible(false);
            } else if (isPrivateSpaceUnlocked(privateUser)) {
                privateSpaceItem.setTitle(R.string.lock_private_space);
            } else {
                privateSpaceItem.setTitle(R.string.unlock_private_space);
            }
        }

        forwarderManager.onCreateContextMenu(menu);
    }

    @Override
    public boolean onContextItemSelected(@NonNull MenuItem item) {
        return onOptionsItemSelected(item);
    }

    @Override
    protected void onStart() {
        super.onStart();
        forwarderManager.onStart();
    }

    /**
     * Restart if required,
     * Hide the kissbar by default
     */
    protected void onResume() {
        if (prefs.getBoolean("require-layout-update", false)) {
            super.onResume();
            Log.i(TAG, "Restarting app after setting changes");
            // Restart current activity to refresh view, since some preferences
            // may require using a new UI
            prefs.edit().putBoolean("require-layout-update", false).apply();
            this.recreate();
            return;
        }

        dismissPopup();
        fr.neamar.kiss.ui.QuickLookSheet.syncBackdropDim(this);
        permissionManager.askPendingPermissions();

        if (KissApplication.getApplication(this).getDataHandler().isAllProvidersLoaded()) {
            displayLoader(false);
            onFavoriteChange();
        }

        // We need to update the history in case an external event created new items
        // (for instance, installed a new app, got a phone call or simply clicked on a favorite)
        if (!actionModeActive) {
            updateSearchRecords(false, searchEditText.getText().toString());
        }

        if (isViewingAllApps()) {
            displayKissBar(false);
        }

        forwarderManager.onResume();

        if (zenGlanceController != null) {
            View root = findViewById(R.id.mainRoot);
            zenGlanceController.applyTypographyAndRhythm(root, searchEditText, favoritesBar);
            zenGlanceController.applyArtisanPalette(root, searchEditText);
            zenGlanceController.refresh();
            zenGlanceController.onResume();
        }

        // System-wide Intent Router: handle incoming Share (ACTION_SEND) & Select-Text (ACTION_PROCESS_TEXT)
        Intent receivedIntent = getIntent();
        if (receivedIntent != null) {
            String receivedIntentAction = receivedIntent.getAction();
            String receivedIntentType = receivedIntent.getType();
            String routedText = null;
            if (Intent.ACTION_SEND.equals(receivedIntentAction) && "text/plain".equals(receivedIntentType)) {
                routedText = receivedIntent.getStringExtra(Intent.EXTRA_TEXT);
            } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M
                    && Intent.ACTION_PROCESS_TEXT.equals(receivedIntentAction)) {
                CharSequence cs = receivedIntent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
                if (cs != null) {
                    routedText = cs.toString();
                }
            }
            if (routedText != null) {
                receivedIntent.setAction(null); // Consume once so orientation/resume never re-triggers
                hideKeyboard();
                if (!TextUtils.isEmpty(routedText.trim())) {
                    final String finalRouted = routedText.trim();
                    searchEditText.post(() -> {
                        if (!isFinishing() && !isDestroyed()) {
                            fr.neamar.kiss.ui.QuickLookSheet.showTextPeek(
                                    this, getString(R.string.route_via_kiss), finalRouted, null);
                        }
                    });
                } else {
                    Toast.makeText(this, R.string.shared_text_empty, Toast.LENGTH_SHORT).show();
                }
            }
        }

        super.onResume();
    }


    @Override
    protected void onPause() {
        super.onPause();
        if (zenGlanceController != null) {
            zenGlanceController.onPause();
        }
        forwarderManager.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        // Memory of Stillness: settle search canvas while paused so returning home greets you calmly on Frame 1
        if (searchEditText != null && !TextUtils.isEmpty(searchEditText.getText())) {
            clearSearchText();
        }
        hideDotQuickStrip();
        forwarderManager.onStop();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            if (adapter != null) {
                adapter.clearGridIconCache();
            }
            fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider fp =
                    KissApplication.getApplication(this).getDataHandler().getFilesProvider();
            if (fp != null) {
                fp.clearBrowseSession();
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (forwarderManager == null) {
            // onCreate() bailed out early, nothing to clean up
            return;
        }
        if (zenGlanceController != null) {
            zenGlanceController.destroy();
        }
        for (Runnable cleanup : new ArrayList<>(minimizedDismissCleanups)) {
            cleanup.run();
        }
        minimizedDismissCleanups.clear();
        fr.neamar.kiss.ui.QuickLookSheet.dismissAllActive();
        onBackPressedCallback.remove();
        KissApplication.getApplication(this).getDataHandler().removeMainActivity(this);
        forwarderManager.onDestroy();
    }

    /**
     * Receive events from DataHandler and providers, see {@link DataHandler#notifyMainActivity(String)}
     */
    public void onDataEvent(String action) {
        if (REFRESH_FAVORITES.equals(action)) {
            onFavoriteChange();
            if (prefs.getBoolean("exclude-favorites-history", true)) {
                // update search to reflect favorite change, if the "exclude favorites" option is active
                updateSearchRecords();
            }
        } else if (LOAD_OVER.equals(action)) {
            updateSearchRecords();
            if (!KissApplication.getApplication(this).getDataHandler().isAllProvidersLoaded()) {
                displayLoader(true);
            } else {
                Log.i(TAG, "All providers are done loading.");

                displayLoader(false);

                // Free the loading garbage (Java objects and cursor windows), which ART may otherwise keep for minutes.
                // Delayed and off the main thread so it doesn't compete with the first search.
                // LOAD_OVER can arrive several times in a row: only run the last one.
                GC_HANDLER.removeCallbacks(GC_AFTER_LOAD);
                GC_HANDLER.postDelayed(GC_AFTER_LOAD, 5000);
            }
            // New provider might mean new favorites
            onFavoriteChange();
        } else if (START_LOAD.equals(action)) {
            displayLoader(true);
            // New provider might mean new favorites
            onFavoriteChange();
        }
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        if (forwarderManager == null) {
            // onCreate() bailed out early, activity is finishing
            return;
        }

        //Set the intent so KISS can tell when it was launched as an assistant
        setIntent(intent);

        // This is called when the user press Home again while already browsing MainActivity
        // onResume() will be called right after, hiding the kissbar if any.
        // http://developer.android.com/reference/android/app/Activity.html#onNewIntent(android.content.Intent)
        // Animation can't happen in this method, since the activity is not resumed yet, so they'll happen in the onResume()
        // https://github.com/Neamar/KISS/issues/569
        if (!TextUtils.isEmpty(searchEditText.getText())) {
            Log.d(TAG, "Clearing search field");
            clearSearchText();
        }

        // Hide kissbar when coming back to kiss
        if (isViewingAllApps()) {
            displayKissBar(false);
        }

        // Close the backButton context menu
        closeContextMenu();
    }

    public void clearSearchText() {
        searchEditText.setText("");
        searchEditText.setCursorVisible(false);
    }

    private void handleOnBackPressed() {
        if (mPopup != null) {
            mPopup.dismiss();
        } else if (actionModeActive) {
            exitActionMode(true);
        } else if (hasSelectedFiles()) {
            clearFileSelection();
        } else if (dotQuickStrip != null && dotQuickStrip.getVisibility() == View.VISIBLE) {
            hideDotQuickStrip();
        } else if (isViewingAllApps()) {
            displayKissBar(false);
        } else if (!TextUtils.isEmpty(searchEditText.getText()) || isKissDefaultLauncher()) {
            // Human-friendly folder navigation: Back inside ".f Download/Books/" steps UP one folder
            String current = searchEditText.getText() != null ? searchEditText.getText().toString() : "";
            String trimmed = current.trim();
            if ((trimmed.startsWith(".f ") || trimmed.startsWith(".file ")) && trimmed.contains("/")) {
                int sp = trimmed.indexOf(' ');
                String prefix = trimmed.substring(0, sp + 1);
                String pathPart = trimmed.substring(sp + 1).trim();
                // Strip trailing slash to find parent folder
                String withoutTrailing = pathPart.endsWith("/") && pathPart.length() > 1
                        ? pathPart.substring(0, pathPart.length() - 1) : pathPart;
                int lastSlash = withoutTrailing.lastIndexOf('/');
                String nextQuery = lastSlash > 0
                        ? (prefix + withoutTrailing.substring(0, lastSlash + 1))
                        : prefix;
                searchEditText.setText(nextQuery);
                searchEditText.setSelection(nextQuery.length());
                return;
            }
            // If no kissmenu, empty the search bar
            // (this will trigger a new event if the search bar was already empty)
            // (which means pressing back in minimalistic mode with history displayed
            // will hide history again)
            clearSearchText();
        } else {
            // close activity only when not default launcher and searchEditText is empty
            finish();
        }
    }

    @Override
    public boolean onKeyDown(int keycode, @NonNull KeyEvent e) {
        if (keycode == KeyEvent.KEYCODE_MENU) {
            // For devices with a physical menu button, we still want to display *our* contextual menu
            menuButton.showContextMenu();
            menuButton.performHapticFeedback(LONG_PRESS);
            return true;
        }
        if (!e.isSystem()) {
            searchEditText.requestFocus();
            searchEditText.dispatchKeyEvent(e);
        }
        return super.onKeyDown(keycode, e);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (forwarderManager.onOptionsItemSelected(item)) {
            return true;
        }

        int itemId = item.getItemId();
        if (itemId == R.id.settings) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (ActivityNotFoundException e) {
                // Settings app can be disabled (parental control, MDM, restricted user)
                Toast.makeText(this, R.string.application_not_found, Toast.LENGTH_LONG).show();
            }
            return true;
        } else if (itemId == R.id.wallpaper) {
            hideKeyboard();
            Intent intent = new Intent(Intent.ACTION_SET_WALLPAPER);
            startActivity(Intent.createChooser(intent, getString(R.string.menu_wallpaper)));
            return true;
        } else if (itemId == R.id.preferences) {
            startActivity(new Intent(this, SettingsActivity.class));
            return true;
        } else if (itemId == R.id.private_space) {
            switchPrivateSpaceState();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        super.onCreateOptionsMenu(menu);
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.menu_main, menu);
        return true;
    }

    /**
     * Display menu, on short or long press.
     *
     * @param menuButton "kebab" menu (3 dots)
     */
    private void onMenuButtonClicked(View menuButton) {
        // When the kiss bar is displayed, the button can still be clicked in a few areas (due to favorite margin)
        // To fix this, we discard any click event occurring when the kissbar is displayed
        if (!isViewingSearchResults()) {
            return;
        }
        if (!forwarderManager.onMenuButtonClicked(menuButton)) {
            menuButton.showContextMenu();
            menuButton.performHapticFeedback(LONG_PRESS);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        forwarderManager.onActivityResult(requestCode, resultCode, data);
        super.onActivityResult(requestCode, resultCode, data);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        permissionManager.onRequestPermissionsResult(requestCode, permissions, grantResults);
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    public boolean onTouch(View view, MotionEvent event) {
        if (forwarderManager.onTouch(view, event)) {
            return true;
        }

        if (view.getId() == searchEditText.getId() && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            searchEditText.performClick();
        }
        return true;
    }

    /**
     * Display KISS menu
     */
    private void onLauncherButtonClicked(View launcherButton) {
        // Display or hide the kiss bar, according to current view tag (showMenu / hideMenu).
        displayKissBar(launcherButton.getTag().equals("showMenu"));
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev.getAction() == MotionEvent.ACTION_DOWN) {
            hideKeyboardTouchStart = null;
            View v = getCurrentFocus();
            if (v instanceof SearchEditText) {
                SearchEditText edit = ((SearchEditText) v);
                Rect outR = new Rect();
                edit.getGlobalVisibleRect(outR);
                boolean isKeyboardOpen = !outR.contains((int) ev.getRawX(), (int) ev.getRawY());
                if (prefs.getBoolean("hide-keyboard", false) && isKeyboardOpen) {
                    hideKeyboardTouchStart = new PointF(ev.getRawX(), ev.getRawY());
                } else {
                    edit.setCursorVisible(!isKeyboardOpen);
                }
            }
        } else if (ev.getAction() == MotionEvent.ACTION_MOVE && hideKeyboardTouchStart != null
                && PointF.length(ev.getRawX() - hideKeyboardTouchStart.x, ev.getRawY() - hideKeyboardTouchStart.y) > ViewConfiguration.get(this).getScaledTouchSlop()) {
            hideKeyboardTouchStart = null;
            hideKeyboard();
        } else if (ev.getAction() == MotionEvent.ACTION_UP && hideKeyboardTouchStart != null) {
            hideKeyboardTouchStart = null;
            // A tap hides the keyboard on release, a long press keeps it so its popup stays anchored.
            // Taps on the search bar buttons (clear, menu, launcher) keep it too, as clearing is followed by typing
            Rect searchBar = new Rect();
            findViewById(R.id.searchEditLayout).getGlobalVisibleRect(searchBar);
            if (ev.getEventTime() - ev.getDownTime() < ViewConfiguration.getLongPressTimeout()
                    && !searchBar.contains((int) ev.getRawX(), (int) ev.getRawY())) {
                hideKeyboard();
            }
        }
        if (mPopup != null && ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
            dismissPopup();
            return true;
        }
        return super.dispatchTouchEvent(ev);
    }

    private void displayClearOnInput() {
        Searcher.Type lastSearchType = SearchHandler.getInstance().getLastSearchType();
        if (!TextUtils.isEmpty(searchEditText.getText()) ||
                (isMinimalisticModeEnabled() && lastSearchType == Searcher.Type.HISTORY) ||
                (lastSearchType == Searcher.Type.TAGGED) ||
                (lastSearchType == Searcher.Type.UNTAGGED)) {
            clearButton.setVisibility(View.VISIBLE);
            menuButton.setVisibility(View.INVISIBLE);
        } else {
            clearButton.setVisibility(View.INVISIBLE);
            menuButton.setVisibility(View.VISIBLE);
        }
    }

    public void displayLoader(boolean display) {
        if (!display) {
            // Do not display animation if launcher button is already visible
            if (launcherButton.getVisibility() != View.VISIBLE) {
                launcherButton.setVisibility(View.VISIBLE);

                int animationDuration = getResources().getInteger(android.R.integer.config_longAnimTime);

                // Animate transition from loader to launch button
                launcherButton.animate()
                        .alpha(1f)
                        .setDuration(animationDuration)
                        .setListener(null);
                loaderSpinner.animate()
                        .alpha(0f)
                        .setDuration(animationDuration)
                        .setListener(new AnimatorListenerAdapter() {
                            @Override
                            public void onAnimationEnd(Animator animation) {
                                loaderSpinner.setVisibility(View.GONE);
                            }
                        });
            }
        } else {
            launcherButton.animate().cancel();
            launcherButton.setAlpha(0);
            launcherButton.setVisibility(View.INVISIBLE);

            loaderSpinner.animate().cancel();
            loaderSpinner.setAlpha(1);
            loaderSpinner.setVisibility(View.VISIBLE);
        }
    }

    private UserHandle getPrivateUser() {
        if (android.os.Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            final LauncherApps launcher = ContextCompat.getSystemService(this, LauncherApps.class);
            assert launcher != null;

            List<UserHandle> users = launcher.getProfiles();

            for (UserHandle user : users) {
                if (PackageManagerUtils.isPrivateProfile(launcher, user)) {
                    return user;
                }
            }
        }
        return null;
    }

    private boolean isPrivateSpaceUnlocked(UserHandle privateUser) {
        if (android.os.Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            final UserManager manager = ContextCompat.getSystemService(this, UserManager.class);
            return !manager.isQuietModeEnabled(privateUser);
        }
        return false;
    }

    private void switchPrivateSpaceState() {
        if (android.os.Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            UserHandle user = getPrivateUser();
            if (user != null) {
                final UserManager manager = ContextCompat.getSystemService(this, UserManager.class);
                manager.requestQuietModeEnabled(!manager.isQuietModeEnabled(user), user);
            }
        }
    }

    private void onFavoriteChange() {
        forwarderManager.onFavoriteChange();
    }

    public void displayKissBar(boolean display) {
        this.displayKissBar(display, true);
    }

    protected void displayKissBar(boolean display, boolean clearSearchText) {
        dismissPopup();
        // get the center for the clipping circle
        ViewGroup launcherButtonWrapper = (ViewGroup) launcherButton.getParent();
        int cx = (launcherButtonWrapper.getLeft() + launcherButtonWrapper.getRight()) / 2;
        int cy = (launcherButtonWrapper.getTop() + launcherButtonWrapper.getBottom()) / 2;

        // get the final radius for the clipping circle
        int finalRadius = Math.max(kissBar.getWidth(), kissBar.getHeight());

        if (display) {
            // Display the app list
            if (!TextUtils.isEmpty(searchEditText.getText())) {
                clearSearchText();
            }
            cancelSearch();

            // Needs to be done after setting the text content to empty
            isDisplayingKissBar = true;

            updateSearchRecords(false, searchEditText.getText().toString());

            // Reveal the bar
            int animationDuration = getResources().getInteger(android.R.integer.config_shortAnimTime);

            Animator anim = ViewAnimationUtils.createCircularReveal(kissBar, cx, cy, 0, finalRadius);
            anim.setDuration(animationDuration);
            anim.start();
            kissBar.setVisibility(View.VISIBLE);

            // Display the alphabet on the scrollbar (#926)
            list.setFastScrollEnabled(true);
        } else {
            isDisplayingKissBar = false;
            // Hide the bar
            int animationDuration = getResources().getInteger(android.R.integer.config_shortAnimTime);

            try {
                Animator anim = ViewAnimationUtils.createCircularReveal(kissBar, cx, cy, finalRadius, 0);
                anim.addListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        kissBar.setVisibility(View.GONE);
                        super.onAnimationEnd(animation);
                    }
                });
                anim.setDuration(animationDuration);
                anim.start();
            } catch (IllegalStateException e) {
                // If the view hasn't been laid out yet, we can't animate it
                kissBar.setVisibility(View.GONE);
            }

            if (clearSearchText) {
                clearSearchText();
            }

            // Do not display the alphabetical scrollbar (#926)
            // They only make sense when displaying apps alphabetically, not for searching
            list.setFastScrollEnabled(false);
        }

        forwarderManager.onDisplayKissBar(display);
    }

    public void updateSearchRecords() {
        updateSearchRecords(true, searchEditText.getText().toString());
    }

    /**
     * This function gets called on query changes.
     * It will ask all the providers for data
     * This function is not called for non search-related changes! Have a look at onDataSetChanged() if that's what you're looking for :)
     *
     * @param isRefresh whether the query is refreshing the existing result, or is a completely new query
     * @param query     the query on which to search
     */
    public void updateSearchRecords(boolean isRefresh, String query) {
        cancelSearch();

        if (isRefresh) {
            // Refreshing (for instance app installed or uninstalled in the background, profile unlocked, ...)
            // Keep the menu the user may have opened: other apps can change their shortcuts at any time
            search(Searcher.Type.APPLICATION, query, true);
            return;
        }

        dismissPopup();

        forwarderManager.updateSearchRecords(query);

        if (TextUtils.isEmpty(query)) {
            fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider fp =
                    KissApplication.getApplication(this).getDataHandler().getFilesProvider();
            if (fp != null) {
                fp.clearBrowseSession();
            }
            systemUiVisibilityHelper.resetScroll();
            displayClearOnInput();
            hideInstantAnswer();
            refreshProactiveBar();
            if (adapter != null) {
                adapter.setSpotlightTopRow(false);
            }
            if (zenGlanceController != null) {
                zenGlanceController.setSearchActive(false);
            }
            if (prefs.getBoolean(fr.neamar.kiss.ui.ZenGlanceController.PREF_AUTO_HIDE_FAVS, true)
                    && prefs.getBoolean("enable-favorites-bar", true)
                    && !prefs.getBoolean("favorites-hide", false)) {
                setFavoritesBarVisible(true);
            }
        } else {
            hideProactiveBar();
            hideDotQuickStrip();
            updateInstantAnswer(query);
            if (adapter != null) {
                adapter.setSpotlightTopRow(true);
            }
            if (zenGlanceController != null) {
                zenGlanceController.setSearchActive(true);
            }
            if (prefs.getBoolean(fr.neamar.kiss.ui.ZenGlanceController.PREF_AUTO_HIDE_FAVS, true)) {
                setFavoritesBarVisible(false);
            }
            search(Searcher.Type.QUERY, query, false);
        }
    }

    private void updateVesselDivider() {
        if (vesselDivider == null) {
            return;
        }
        boolean expanded = (listContainer != null && listContainer.getVisibility() == View.VISIBLE)
                || (favoritesBar != null && favoritesBar.getVisibility() == View.VISIBLE)
                || (proactiveContextBar != null && proactiveContextBar.getVisibility() == View.VISIBLE)
                || (dotQuickStrip != null && dotQuickStrip.getVisibility() == View.VISIBLE)
                || (fileBatchBar != null && fileBatchBar.getVisibility() == View.VISIBLE)
                || (actionHintBar != null && actionHintBar.getVisibility() == View.VISIBLE)
                || (instantAnswerRow != null && instantAnswerRow.getVisibility() == View.VISIBLE);
        vesselDivider.setVisibility(expanded ? View.VISIBLE : View.GONE);
    }

    private void handleActionModeTextChange(@NonNull android.text.Editable editable) {
        String raw = editable.toString();
        if (!actionModeActive) {
            if (adapter == null || adapter.getCount() <= 0) {
                return;
            }
            String base = null;
            boolean normalizedFromDoubleSpace = false;
            if (raw.endsWith(" .") && raw.length() > 2 && !raw.substring(0, raw.length() - 2).trim().isEmpty()) {
                base = raw.substring(0, raw.length() - 2);
            } else if (raw.endsWith("  ") && raw.length() > 2 && !raw.substring(0, raw.length() - 2).trim().isEmpty()) {
                base = raw.substring(0, raw.length() - 2);
                normalizedFromDoubleSpace = true;
            }
            if (base != null) {
                actionModeActive = true;
                actionModeBaseQuery = base;
                if (normalizedFromDoubleSpace) {
                    suppressActionTextWatcher = true;
                    try {
                        editable.replace(editable.length() - 1, editable.length(), ".");
                    } finally {
                        suppressActionTextWatcher = false;
                    }
                }
                temporarilyDisableTranscriptMode();
                adapter.setSpotlightOffset(0);
                if (zenGlanceController != null) {
                    zenGlanceController.tickHaptic(searchEditText);
                }
                renderActionHintBar();
            }
            return;
        }

        String prefix = actionModeBaseQuery + " .";
        if (!raw.startsWith(prefix)) {
            exitActionMode(false);
            return;
        }
        if (raw.length() > prefix.length()) {
            char ch = Character.toLowerCase(raw.charAt(prefix.length()));
            // Mutate Editable in-place (NEVER call setText synchronously inside afterTextChanged!)
            suppressActionTextWatcher = true;
            try {
                editable.delete(prefix.length(), editable.length());
            } finally {
                suppressActionTextWatcher = false;
            }

            if ((ch == 'k' || ch == 'j') && adapter != null && adapter.getCount() > 0) {
                int curOffset = adapter.getSpotlightOffset();
                int nextOffset = (ch == 'k')
                        ? Math.min(adapter.getCount() - 1, curOffset + 1)
                        : Math.max(0, curOffset - 1);
                temporarilyDisableTranscriptMode();
                adapter.setSpotlightOffset(nextOffset);
                scrollSpotlightIntoView();
                if (zenGlanceController != null) {
                    zenGlanceController.tickHaptic(searchEditText);
                }
                renderActionHintBar();
                return;
            }
            if (ch >= '1' && ch <= '5' && adapter != null && adapter.getCount() > 0) {
                int idx = Math.min(adapter.getCount() - 1, ch - '1');
                temporarilyDisableTranscriptMode();
                adapter.setSpotlightOffset(idx);
                scrollSpotlightIntoView();
                if (zenGlanceController != null) {
                    zenGlanceController.tickHaptic(searchEditText);
                }
                renderActionHintBar();
                return;
            }
            for (Result.QuickAction action : activeQuickActions) {
                if (action.key == ch) {
                    final Runnable toRun = action.run;
                    exitActionMode(false);
                    suppressActionTextWatcher = true;
                    try {
                        editable.replace(0, editable.length(), actionModeBaseQuery);
                    } finally {
                        suppressActionTextWatcher = false;
                    }
                    if (zenGlanceController != null) {
                        zenGlanceController.tickHaptic(searchEditText);
                    }
                    searchEditText.post(toRun);
                    return;
                }
            }
        }
    }

    private void scrollSpotlightIntoView() {
        if (adapter == null) return;
        int targetPos = adapter.getSpotlightPosition();
        if (targetPos < 0 || targetPos >= adapter.getCount()) return;
        if (adapter.isGridMode() && resultGrid != null) {
            resultGrid.post(() -> {
                if (targetPos < adapter.getCount()) {
                    resultGrid.setSelection(targetPos);
                }
            });
        } else if (list != null) {
            list.post(() -> {
                int count = adapter.getCount();
                if (targetPos >= count) return;
                if (targetPos == count - 1) {
                    list.setSelection(targetPos);
                } else {
                    int first = list.getFirstVisiblePosition();
                    int last = list.getLastVisiblePosition();
                    if (targetPos <= first || targetPos >= last) {
                        list.setSelection(targetPos);
                    }
                }
            });
        }
    }

    private void setSearchTextSilent(@NonNull String text) {
        suppressActionTextWatcher = true;
        searchEditText.setText(text);
        searchEditText.setSelection(text.length());
        suppressActionTextWatcher = false;
    }

    private void exitActionMode(boolean restoreBaseText) {
        if (!actionModeActive) {
            return;
        }
        actionModeActive = false;
        activeQuickActions = java.util.Collections.emptyList();
        if (adapter != null) {
            adapter.setSpotlightOffset(0);
        }
        if (actionHintBar != null && actionHintBar.getVisibility() == View.VISIBLE) {
            fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(livingGlassVessel, prefs);
            actionHintBar.setVisibility(View.GONE);
            if (listContainer != null) listContainer.requestLayout();
            updateVesselDivider();
        }
        if (restoreBaseText) {
            setSearchTextSilent(actionModeBaseQuery);
        }
    }

    private void renderActionHintBar() {
        if (adapter == null || adapter.getCount() <= 0) {
            exitActionMode(false);
            return;
        }
        if (actionHintBar == null) {
            actionHintBar = findViewById(R.id.actionHintBar);
            actionHintContent = findViewById(R.id.actionHintContent);
        }
        if (actionHintBar == null || actionHintContent == null) {
            return;
        }
        int pos = adapter.getSpotlightPosition();
        if (pos < 0 || pos >= adapter.getCount()) {
            exitActionMode(false);
            return;
        }
        Result<?> target = adapter.getItem(pos);
        activeQuickActions = target.getQuickActions(this, searchEditText);
        actionHintContent.removeAllViews();

        float d = getResources().getDisplayMetrics().density;
        int primary = UIColors.getPrimaryColor(this);
        int gap = Math.round(6 * d);

        // Active target index badge (#1..#5) — tap to cycle or press 1..5 on keyboard
        int rank = adapter.getCount() - pos;
        TextView rankBadge = new TextView(this);
        rankBadge.setText("#" + rank);
        rankBadge.setTextSize(11f);
        rankBadge.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        rankBadge.setTextColor(primary);
        rankBadge.setBackgroundResource(R.drawable.bg_dot_chip);
        rankBadge.setPadding(Math.round(9 * d), Math.round(5 * d), Math.round(9 * d), Math.round(5 * d));
        android.widget.LinearLayout.LayoutParams rlp = new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.setMarginEnd(gap);
        rankBadge.setLayoutParams(rlp);
        rankBadge.setOnClickListener(v -> {
            int maxCycle = Math.min(5, adapter.getCount());
            int nextOffset = rank % maxCycle;
            adapter.setSpotlightOffset(nextOffset);
            renderActionHintBar();
        });
        actionHintContent.addView(rankBadge);

        // Ultra-compact 34dp icon tiles with corner key letter so ALL actions fit on screen at once!
        int tileSz = Math.round(34 * d);
        int iconSz = Math.round(16 * d);
        for (Result.QuickAction action : activeQuickActions) {
            android.widget.FrameLayout tile = new android.widget.FrameLayout(this);
            tile.setBackgroundResource(R.drawable.bg_dot_chip);
            androidx.appcompat.widget.TooltipCompat.setTooltipText(tile, action.tooltip);
            android.widget.LinearLayout.LayoutParams tlp = new android.widget.LinearLayout.LayoutParams(tileSz, tileSz);
            tlp.setMarginEnd(Math.round(5 * d));
            tile.setLayoutParams(tlp);

            ImageView icon = new ImageView(this);
            android.widget.FrameLayout.LayoutParams ilp = new android.widget.FrameLayout.LayoutParams(
                    iconSz, iconSz, android.view.Gravity.TOP | android.view.Gravity.START);
            ilp.setMargins(Math.round(6 * d), Math.round(5 * d), 0, 0);
            icon.setLayoutParams(ilp);
            icon.setImageResource(action.iconRes);
            icon.setColorFilter(primary, android.graphics.PorterDuff.Mode.SRC_IN);
            tile.addView(icon);

            TextView key = new TextView(this);
            key.setText(String.valueOf(action.key));
            key.setTextSize(9.5f);
            key.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
            key.setTextColor(primary);
            android.widget.FrameLayout.LayoutParams klp = new android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                    android.view.Gravity.BOTTOM | android.view.Gravity.END);
            klp.setMargins(0, 0, Math.round(4 * d), Math.round(2 * d));
            key.setLayoutParams(klp);
            tile.addView(key);

            fr.neamar.kiss.ui.KineticMotion.attachPressCompression(tile, prefs);
            tile.setOnClickListener(v -> {
                exitActionMode(true);
                action.run.run();
            });
            actionHintContent.addView(tile);
        }

        if (actionHintBar.getVisibility() != View.VISIBLE) {
            fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(livingGlassVessel, prefs);
            actionHintBar.setVisibility(View.VISIBLE);
            if (listContainer != null) listContainer.requestLayout();
            updateVesselDivider();
        }
        scrollSpotlightIntoView();
    }

    public void setPreviewBackdropDimmed(boolean dimmed) {
        if (livingGlassVessel == null) return;
        livingGlassVessel.animate().cancel();
        livingGlassVessel.animate()
                .alpha(dimmed ? 0f : 1f)
                .setDuration(130L)
                .start();
    }

    public boolean isFileSelected(@NonNull String path) {
        return selectedFilePaths.contains(path);
    }

    public boolean hasSelectedFiles() {
        return !selectedFilePaths.isEmpty();
    }

    public void toggleFileSelection(@NonNull String path) {
        if (!selectedFilePaths.remove(path)) {
            selectedFilePaths.add(path);
        }
        updateFileBatchBar();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    public void clearFileSelection() {
        if (selectedFilePaths.isEmpty()) return;
        selectedFilePaths.clear();
        updateFileBatchBar();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void updateFileBatchBar() {
        if (fileBatchBar == null) {
            fileBatchBar = findViewById(R.id.fileBatchBar);
            fileBatchCount = findViewById(R.id.fileBatchCount);
            if (fileBatchBar != null) {
                View shareBtn = findViewById(R.id.fileBatchShare);
                View zipBtn = findViewById(R.id.fileBatchZip);
                View moveBtn = findViewById(R.id.fileBatchMove);
                View delBtn = findViewById(R.id.fileBatchDelete);
                View clearBtn = findViewById(R.id.fileBatchClear);
                if (shareBtn != null) shareBtn.setOnClickListener(v -> batchShareFiles());
                if (zipBtn != null) zipBtn.setOnClickListener(v -> batchZipFiles());
                if (moveBtn != null) moveBtn.setOnClickListener(v -> batchMoveFiles());
                if (delBtn != null) delBtn.setOnClickListener(v -> batchDeleteFiles());
                if (clearBtn != null) clearBtn.setOnClickListener(v -> clearFileSelection());
            }
        }
        if (fileBatchBar == null) return;
        fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(livingGlassVessel, prefs);
        if (selectedFilePaths.isEmpty()) {
            fileBatchBar.setVisibility(View.GONE);
        } else {
            if (fileBatchCount != null) {
                fileBatchCount.setText(getString(R.string.files_batch_selected, selectedFilePaths.size()));
            }
            fileBatchBar.setVisibility(View.VISIBLE);
        }
        if (listContainer != null) listContainer.requestLayout();
        updateVesselDivider();
    }

    private void batchShareFiles() {
        java.util.ArrayList<android.net.Uri> uris = new java.util.ArrayList<>();
        for (String p : selectedFilePaths) {
            java.io.File f = new java.io.File(p);
            if (f.exists() && f.isFile()) {
                try {
                    uris.add(androidx.core.content.FileProvider.getUriForFile(
                            this, getPackageName() + ".fileprovider", f));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        if (uris.isEmpty()) return;
        Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
        intent.setType("*/*");
        intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.files_menu_share)));
        } catch (android.content.ActivityNotFoundException e) {
            android.widget.Toast.makeText(this, R.string.files_no_app, android.widget.Toast.LENGTH_SHORT).show();
        }
        clearFileSelection();
    }

    private void batchZipFiles() {
        java.util.List<java.io.File> files = new ArrayList<>();
        for (String p : selectedFilePaths) {
            java.io.File f = new java.io.File(p);
            if (f.exists() && f.isFile()) files.add(f);
        }
        if (files.isEmpty()) return;
        java.io.File outDir = files.get(0).getParentFile();
        if (outDir == null) return;
        final java.io.File zipFile = new java.io.File(outDir, "archive_" + System.currentTimeMillis() + ".zip");
        clearFileSelection();
        new Thread(() -> {
            try (java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(
                    new java.io.BufferedOutputStream(new java.io.FileOutputStream(zipFile)))) {
                byte[] buf = new byte[16 * 1024];
                for (java.io.File f : files) {
                    zos.putNextEntry(new java.util.zip.ZipEntry(f.getName()));
                    try (java.io.InputStream in = new java.io.BufferedInputStream(new java.io.FileInputStream(f))) {
                        int n;
                        while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                    }
                    zos.closeEntry();
                }
                runOnUiThread(() -> {
                    KissApplication.getApplication(MainActivity.this).getDataHandler().reload(fr.neamar.kiss.dataprovider.ProviderName.FILES);
                    android.widget.Toast.makeText(MainActivity.this, getString(R.string.files_zipped_toast, zipFile.getName()), android.widget.Toast.LENGTH_SHORT).show();
                });
            } catch (java.io.IOException e) {
                runOnUiThread(() -> android.widget.Toast.makeText(MainActivity.this, R.string.files_transfer_failed, android.widget.Toast.LENGTH_SHORT).show());
            }
        }, "kiss-batch-zip").start();
    }

    private void batchMoveFiles() {
        java.io.File root = android.os.Environment.getExternalStorageDirectory();
        String[] common = new String[]{"Download", "Documents", "Pictures", "Music", "Movies", "DCIM"};
        java.util.List<java.io.File> targets = new ArrayList<>();
        for (String name : common) {
            java.io.File d = new java.io.File(root, name);
            if (d.isDirectory()) targets.add(d);
        }
        if (targets.isEmpty()) return;
        String[] labels = new String[targets.size()];
        for (int i = 0; i < targets.size(); i++) labels[i] = targets.get(i).getName();
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.files_menu_move)
                .setItems(labels, (d, which) -> {
                    java.io.File dstDir = targets.get(which);
                    int moved = 0;
                    for (String p : new ArrayList<>(selectedFilePaths)) {
                        java.io.File src = new java.io.File(p);
                        if (!src.exists()) continue;
                        java.io.File dst = new java.io.File(dstDir, src.getName());
                        if (dst.exists() && !src.equals(dst)) {
                            dst = new java.io.File(dstDir, System.currentTimeMillis() + "_" + src.getName());
                        }
                        if (!src.equals(dst) && src.renameTo(dst)) {
                            moved++;
                        }
                    }
                    KissApplication.getApplication(this).getDataHandler().reload(fr.neamar.kiss.dataprovider.ProviderName.FILES);
                    android.widget.Toast.makeText(this, getString(R.string.files_batch_moved_toast, moved), android.widget.Toast.LENGTH_SHORT).show();
                    clearFileSelection();
                })
                .show();
    }

    private void batchDeleteFiles() {
        int count = selectedFilePaths.size();
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.files_delete_title)
                .setMessage(getString(R.string.files_batch_delete_confirm, count))
                .setPositiveButton(R.string.files_menu_delete, (d, w) -> {
                    int deleted = 0;
                    for (String p : new ArrayList<>(selectedFilePaths)) {
                        java.io.File f = new java.io.File(p);
                        if (f.exists() && f.delete()) deleted++;
                    }
                    KissApplication.getApplication(this).getDataHandler().reload(fr.neamar.kiss.dataprovider.ProviderName.FILES);
                    android.widget.Toast.makeText(this, getString(R.string.files_batch_deleted_toast, deleted), android.widget.Toast.LENGTH_SHORT).show();
                    clearFileSelection();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void updateInstantAnswer(@NonNull String query) {
        if (instantAnswerRow == null || instantAnswerValue == null || instantAnswerAction == null) {
            return;
        }
        fr.neamar.kiss.command.InstantBrain.Answer ans = fr.neamar.kiss.command.InstantBrain.evaluate(query);
        if (ans == null) {
            hideInstantAnswer();
            return;
        }
        boolean wasHidden = instantAnswerRow.getVisibility() != View.VISIBLE;
        if (wasHidden) {
            fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(livingGlassVessel, prefs);
        }
        instantAnswerValue.setText(ans.displayValue);
        instantAnswerAction.setText(ans.timerSeconds > 0
                ? R.string.instant_brain_set_timer : R.string.files_peek_copy);
        instantAnswerRow.setOnClickListener(v -> {
            if (zenGlanceController != null) {
                zenGlanceController.confirmHaptic(v);
            }
            if (ans.timerSeconds > 0) {
                Intent timerIntent = new Intent(android.provider.AlarmClock.ACTION_SET_TIMER);
                timerIntent.putExtra(android.provider.AlarmClock.EXTRA_LENGTH, ans.timerSeconds);
                timerIntent.putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, false);
                timerIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try {
                    startActivity(timerIntent);
                } catch (ActivityNotFoundException e) {
                    fr.neamar.kiss.utils.ClipboardUtils.setClipboard(this, ans.copyValue);
                    if (zenGlanceController != null) {
                        zenGlanceController.showWhisper(getString(R.string.files_peek_copied));
                    }
                }
            } else {
                fr.neamar.kiss.utils.ClipboardUtils.setClipboard(this, ans.copyValue);
                if (zenGlanceController != null) {
                    zenGlanceController.showWhisper(getString(R.string.files_peek_copied));
                }
            }
            clearSearchText();
            hideKeyboard();
        });
        instantAnswerRow.setVisibility(View.VISIBLE);
        updateVesselDivider();
    }

    private void hideInstantAnswer() {
        if (instantAnswerRow != null && instantAnswerRow.getVisibility() == View.VISIBLE) {
            fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(livingGlassVessel, prefs);
            instantAnswerRow.setVisibility(View.GONE);
            updateVesselDivider();
        }
    }

    private void toggleDotQuickStrip() {
        if (dotQuickStrip == null) {
            return;
        }
        if (dotQuickStrip.getVisibility() == View.VISIBLE) {
            hideDotQuickStrip();
            return;
        }
        if (!dotStripPopulated) {
            dotStripPopulated = true;
            android.widget.LinearLayout row = findViewById(R.id.dotQuickStripContent);
            if (row != null) {
                int[] icons = new int[]{
                        R.drawable.ic_file_doc,
                        R.drawable.ic_smart_bolt,
                        R.drawable.ic_file_folder,
                        R.drawable.ic_message,
                        R.drawable.ic_action_peek,
                        R.drawable.ic_phone,
                        R.drawable.setting_apps,
                        R.drawable.setting_display,
                        R.drawable.ic_timer,
                        R.drawable.ic_smart_edit,
                        R.drawable.setting_volume,
                        R.drawable.ic_smart_copy,
                        R.drawable.ic_smart_beam,
                        R.drawable.ic_smart_qr,
                        R.drawable.setting_info
                };
                String[][] chips = new String[][]{
                        {".b", "Books"},
                        {".a.", "App Actions"},
                        {".f", "Files"},
                        {".s", "Messages"},
                        {".n", "Notifications"},
                        {".k.", "Contacts"},
                        {".p", "Apps"},
                        {".d.", "Device Nerves"},
                        {".c", "Calendar"},
                        {".i", "Notes"},
                        {".m", "Media"},
                        {".v", "Clipboard"},
                        {".drop", "Wi-Fi Drop"},
                        {".qr", "QR Code"},
                        {".h.doc", "Command Guide"}
                };
                float density = getResources().getDisplayMetrics().density;
                int tileSz = Math.round(34 * density);
                int iconSz = Math.round(16 * density);
                int gap = Math.round(5 * density);
                int primary = UIColors.getPrimaryColor(this);
                for (int i = 0; i < chips.length; i++) {
                    final String[] pair = chips[i];
                    android.widget.FrameLayout tile = new android.widget.FrameLayout(this);
                    if (fr.neamar.kiss.ui.LiquidGlassDrawable.isEnabled(prefs)) {
                        fr.neamar.kiss.ui.LiquidGlassDrawable tileGlass =
                                new fr.neamar.kiss.ui.LiquidGlassDrawable(this, 12f, false, true);
                        tile.setBackground(tileGlass);
                        fr.neamar.kiss.ui.LiquidGlassDrawable.attachInteractiveTouch(tile, tileGlass);
                    } else {
                        tile.setBackgroundResource(R.drawable.bg_dot_chip);
                    }
                    androidx.appcompat.widget.TooltipCompat.setTooltipText(tile, pair[0] + " " + pair[1]);
                    android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(tileSz, tileSz);
                    lp.setMarginEnd(gap);
                    tile.setLayoutParams(lp);

                    ImageView icon = new ImageView(this);
                    android.widget.FrameLayout.LayoutParams ilp = new android.widget.FrameLayout.LayoutParams(
                            iconSz, iconSz, android.view.Gravity.CENTER);
                    icon.setLayoutParams(ilp);
                    icon.setImageResource(icons[i]);
                    icon.setColorFilter(primary, android.graphics.PorterDuff.Mode.SRC_IN);
                    tile.addView(icon);

                    final String prefix = pair[0].endsWith(".") ? pair[0] : (pair[0] + " ");
                    fr.neamar.kiss.ui.KineticMotion.attachPressCompression(tile, prefs);
                    tile.setOnClickListener(v -> {
                        if (zenGlanceController != null) {
                            zenGlanceController.tickHaptic(v);
                        }
                        hideDotQuickStrip();
                        if (".drop".equals(pair[0])) {
                            hideKeyboard();
                            fr.neamar.kiss.command.WiFiDropServer.showDropSheet(MainActivity.this);
                            return;
                        }
                        if (".h.doc".equals(pair[0])) {
                            hideKeyboard();
                            fr.neamar.kiss.ui.CommandDocsSheet.show(MainActivity.this);
                            return;
                        }
                        searchEditText.setText(prefix);
                        searchEditText.setSelection(prefix.length());
                        showKeyboard();
                    });
                    row.addView(tile);
                }
            }
        }
        if (zenGlanceController != null) {
            zenGlanceController.tickHaptic(dotQuickStrip);
        }
        fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(livingGlassVessel, prefs);
        if (proactiveContextBar != null && proactiveContextBar.getVisibility() == View.VISIBLE) {
            proactiveContextBar.setVisibility(View.GONE);
        }
        dotQuickStrip.setVisibility(View.VISIBLE);
        updateVesselDivider();
    }

    private void hideDotQuickStrip() {
        if (dotQuickStrip != null && dotQuickStrip.getVisibility() == View.VISIBLE) {
            fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(livingGlassVessel, prefs);
            dotQuickStrip.setVisibility(View.GONE);
            updateVesselDivider();
        }
    }

    public void hideProactiveBar() {
        if (proactiveContextBar != null && proactiveContextBar.getVisibility() == View.VISIBLE) {
            fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(livingGlassVessel, prefs);
            proactiveContextBar.setVisibility(View.GONE);
            updateVesselDivider();
        }
    }

    private void configureResultGridMode() {
        if (this.resultGrid == null || this.adapter == null) {
            return;
        }
        int columns = 1;
        int maxRows = 0;
        try {
            columns = Integer.parseInt(prefs.getString("result-grid-columns", "1"));
        } catch (NumberFormatException ignored) {
        }
        try {
            maxRows = Integer.parseInt(prefs.getString("result-grid-max-rows", "0"));
        } catch (NumberFormatException ignored) {
        }

        if (columns > 1) {
            this.resultGrid.setNumColumns(columns);
            this.adapter.setGridMode(true, maxRows > 0 ? columns * maxRows : 0);
            this.list.setVisibility(View.GONE);
            this.resultGrid.setVisibility(View.VISIBLE);
        } else {
            this.adapter.setGridMode(false, 0);
            this.resultGrid.setVisibility(View.GONE);
            this.list.setVisibility(View.VISIBLE);
        }
    }

    public void refreshProactiveBar() {
        if (proactiveContextBar == null || !TextUtils.isEmpty(searchEditText.getText()) || isViewingAllApps()) {
            hideProactiveBar();
            return;
        }
        fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider filesProvider =
                KissApplication.getApplication(this).getDataHandler().getFilesProvider();
        fr.neamar.kiss.command.ProactiveContextEngine.getTopSuggestionAsync(
                this, filesProvider, dismissedProactiveId, suggestion -> {
                    if (proactiveContextBar == null || !TextUtils.isEmpty(searchEditText.getText()) || isViewingAllApps()) {
                        hideProactiveBar();
                        return;
                    }
                    if (suggestion == null) {
                        hideProactiveBar();
                        return;
                    }
                    proactiveIcon.setImageResource(suggestion.iconRes);
                    proactiveTitle.setText(suggestion.title);
                    proactiveAction.setText(suggestion.actionLabel);
                    View secondaryBtn = findViewById(R.id.proactiveSecondaryAction);
                    if (secondaryBtn != null) {
                        if (suggestion.secondaryLabel != null && suggestion.onSecondaryAction != null) {
                            androidx.appcompat.widget.TooltipCompat.setTooltipText(secondaryBtn, suggestion.secondaryLabel);
                            secondaryBtn.setVisibility(View.VISIBLE);
                            secondaryBtn.setOnClickListener(v -> {
                                if (zenGlanceController != null) {
                                    zenGlanceController.tickHaptic(v);
                                }
                                suggestion.onSecondaryAction.run();
                            });
                        } else {
                            secondaryBtn.setVisibility(View.GONE);
                        }
                    }
                    proactiveContextBar.setOnClickListener(v -> {
                        if (zenGlanceController != null) {
                            zenGlanceController.tickHaptic(v);
                        }
                        suggestion.onAction.run();
                        dismissedProactiveId = suggestion.id;
                        hideProactiveBar();
                    });
                    proactiveDismiss.setOnClickListener(v -> {
                        if (zenGlanceController != null) {
                            zenGlanceController.tickHaptic(v);
                        }
                        dismissedProactiveId = suggestion.id;
                        hideProactiveBar();
                    });
                    if (proactiveContextBar.getVisibility() != View.VISIBLE) {
                        fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(livingGlassVessel, prefs);
                        proactiveContextBar.setVisibility(View.VISIBLE);
                        updateVesselDivider();
                    }
                });
    }

    public void search(@NonNull Searcher.Type type, String query, boolean isRefresh) {
        SearchHandler.getInstance().search(type, this, query, isRefresh);
        displayClearOnInput();
    }

    private void cancelSearch() {
        SearchHandler.getInstance().cancelSearch();
    }

    /**
     * transcriptMode on the listView decides when to scroll back to the first item.
     * The value we have by default, TRANSCRIPT_MODE_ALWAYS_SCROLL, means that on every new search,
     * (actually, on any change to the listview's adapter items)
     * scroll is reset to the bottom, which makes sense as we want the most relevant search results
     * to be visible first (searching for "ab" after "a" should reset the scroll).
     * However, when updating an existing result set (for instance to remove a record, add a tag,
     * etc.), we don't want the scroll to be reset. When this happens, we temporarily disable
     * the scroll mode.
     * However, we need to be careful here: the PullView system we use actually relies on
     * TRANSCRIPT_MODE_ALWAYS_SCROLL being active. So we add a new message in the queue to change
     * back the transcript mode once we've rendered the change.
     * <p>
     * (why is PullView dependent on this? When you show the keyboard, no event is being dispatched
     * to our application, but if we don't reset the scroll when the keyboard appears then you
     * could be looking at an element that isn't the latest one as you start scrolling down
     * [which will hide the keyboard] and start a very ugly animation revealing items currently
     * hidden. Fairly easy to test, remove the transcript mode from the XML and the .post() here,
     * then scroll in your history, display the keyboard and scroll again on your history)
     */
    @Override
    public void temporarilyDisableTranscriptMode() {
        updateTranscriptMode(AbsListView.TRANSCRIPT_MODE_DISABLED);
        // Add a message to be processed after all current messages, to reset transcript mode to default
        list.post(() -> updateTranscriptMode(AbsListView.TRANSCRIPT_MODE_ALWAYS_SCROLL));
    }

    /**
     * Force  set transcript mode.
     * Be careful when using this, it's almost always better to use temporarilyDisableTranscriptMode()
     * unless you need to deal with the keyboard appearing for something else than a search.
     * Always make sure you call this function twice, once to disable, and once to re-enable
     *
     * @param transcriptMode new transcript mode to set on the list
     */
    @Override
    public void updateTranscriptMode(int transcriptMode) {
        list.setTranscriptMode(transcriptMode);
    }

    /**
     * Call this function when we're leaving the activity after clicking a search result
     * to clear the search list.
     * We can't use onPause(), since it may be called for a configuration change
     */
    @Override
    public void launchOccurred() {
        // We selected an item on the list,
        // now we can cleanup the filter:
        if (!TextUtils.isEmpty(searchEditText.getText())) {
            clearSearchText();
            displayClearOnInput();
            hideKeyboard();
        } else if (isViewingAllApps()) {
            displayKissBar(false);
        }
    }

    public void registerPopup(ListPopup popup) {
        if (mPopup == popup)
            return;
        dismissPopup();
        mPopup = popup;
        popup.setVisibilityHelper(systemUiVisibilityHelper);
        popup.setOnDismissListener(() -> MainActivity.this.mPopup = null);
        hider.fixScroll();
    }

    @Override
    public void showDialog(DialogFragment dialog) {
        // A popup click can be handled after the activity was stopped or destroyed (#2863)
        if (getSupportFragmentManager().isStateSaved()) {
            return;
        }
        final View resultLayout = findViewById(R.id.resultLayout);
        if (dialog instanceof CustomIconDialog) {
            // We assume the mResultLayout was visible
            resultLayout.setVisibility(View.GONE);
            ((CustomIconDialog) dialog).setOnDismissListener(dlg -> {
                resultLayout.setVisibility(View.VISIBLE);
                // force icon reload by searching again; is there any better way?
                updateSearchRecords();
            });
        }
        dialog.show(getSupportFragmentManager(), "dialog");
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        systemUiVisibilityHelper.onWindowFocusChanged(hasFocus);
        if (showKeyboardOnFocus != null) {
            if (showKeyboardOnFocus) {
                showKeyboard();
            } else {
                hideKeyboard();
            }
        }

        if (hasFocus) {
            requestSearchFocusIfNeeded();
        }
    }


    private void requestSearchFocusIfNeeded() {
        int keyboard = getResources().getConfiguration().keyboard;
        if (keyboard == Configuration.KEYBOARD_QWERTY
                || keyboard == Configuration.KEYBOARD_12KEY) {
            searchEditText.requestFocus();
        }
    }

    /**
     * Focus {@link #searchEditText} and show keyboard
     * <p>
     * Uses {@link WindowCompat} instead of {@link InputMethodManager} here
     * For details see <a href="https://developer.android.com/develop/ui/views/touch-and-input/keyboard-input/visibility#ShowReliably">online docu</a>.
     */
    public void showKeyboard() {
        if (!hasWindowFocus()) {
            showKeyboardOnFocus = true;
            return;
        }
        showKeyboardOnFocus = null;

        if (searchEditText.requestFocus()) {
            searchEditText.setCursorVisible(true);
            WindowCompat.getInsetsController(getWindow(), searchEditText).show(WindowInsetsCompat.Type.ime());
            showHistoryWithKeyboard(true);
            searchEditText.removeCallbacks(retryShowKeyboard);
            if (!isKeyboardVisible()) {
                keyboardRetries = KEYBOARD_RETRIES;
                searchEditText.postDelayed(retryShowKeyboard, KEYBOARD_RETRY_DELAY);
            }
        }
    }

    private void retryShowKeyboard() {
        if (keyboardRetries-- > 0 && hasWindowFocus() && searchEditText.hasFocus() && !isKeyboardVisible()) {
            WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(getWindow(), searchEditText);
            // The system may still consider the keyboard requested although it dropped the request: showing it again
            // would do nothing, hide it first so that a new request is sent
            controller.hide(WindowInsetsCompat.Type.ime());
            controller.show(WindowInsetsCompat.Type.ime());
            searchEditText.postDelayed(retryShowKeyboard, KEYBOARD_RETRY_DELAY);
        }
    }

    private boolean isKeyboardVisible() {
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(searchEditText);
        // Unknown before Android 6: assume it is, rather than hiding and showing it again for nothing
        return insets == null || insets.isVisible(WindowInsetsCompat.Type.ime());
    }

    @Override
    public void hideKeyboard() {
        showKeyboardOnFocus = null;
        searchEditText.removeCallbacks(retryShowKeyboard);

        // Check if no view has focus:
        View view = this.getCurrentFocus();
        if (view != null) {
            InputMethodManager inputManager = ContextCompat.getSystemService(this, InputMethodManager.class);
            //noinspection ConstantConditions
            inputManager.hideSoftInputFromWindow(view.getWindowToken(), InputMethodManager.HIDE_NOT_ALWAYS);
        }

        dismissPopup();

        if (view == searchEditText) {
            searchEditText.setCursorVisible(false);
            searchEditText.clearFocus();
        }
    }

    @Override
    public void applyScrollSystemUi() {
        systemUiVisibilityHelper.applyScrollSystemUi();
    }

    /**
     * Check if history / search or app list is visible
     *
     * @return true of history, false on app list
     */
    public boolean isViewingSearchResults() {
        return !isDisplayingKissBar;
    }

    public boolean isViewingAllApps() {
        return isDisplayingKissBar;
    }

    public void beforeListChange() {
        list.prepareChangeAnim();
    }

    public void afterListChange() {
        list.animateChange();
    }

    public void dismissPopup() {
        if (mPopup != null) {
            mPopup.dismiss();
        }
    }

    public void showMatchingTags(String tag) {
        search(Searcher.Type.TAGGED, tag, false);
    }

    public void showUntagged() {
        search(Searcher.Type.UNTAGGED, null, false);
    }

    public void showHistory() {
        search(Searcher.Type.HISTORY, null, false);
    }

    public boolean isKissDefaultLauncher() {
        String homePackage;
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_HOME);
            PackageManager pm = getPackageManager();
            final ResolveInfo mInfo = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            homePackage = mInfo.activityInfo.packageName;
        } catch (Exception e) {
            homePackage = "unknown";
        }

        return homePackage.equals(this.getPackageName());
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        int nightMode = newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (nightMode != lastNightMode) {
            lastNightMode = nightMode;
            recreate();
            return;
        }
        // Preserve active previews, video playback, search results & minimized dock seamlessly across rotations!
        forwarderManager.onConfigurationChanged(newConfig);
        fr.neamar.kiss.ui.QuickLookSheet.onConfigurationChanged();
        if (livingGlassVessel != null) {
            livingGlassVessel.post(() -> {
                if (listContainer != null) listContainer.requestLayout();
                livingGlassVessel.requestLayout();
            });
        }
        if (zenGlanceController != null) {
            zenGlanceController.refresh();
        }
        Log.d(TAG, "onConfigurationChanged (handled in-place), orientation = " + newConfig.orientation);
    }

    public void showMinimizedPreview(@NonNull String title, @NonNull Runnable onRestore, @Nullable Runnable onDismiss) {
        if (minimizedPreviewDock == null || minimizedPreviewStrip == null) {
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        int padH = Math.round(12 * density);
        int padV = Math.round(5 * density);
        int gap = Math.round(8 * density);

        android.widget.LinearLayout chip = new android.widget.LinearLayout(this);
        chip.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        chip.setGravity(android.view.Gravity.CENTER_VERTICAL);
        chip.setBackgroundResource(R.drawable.bg_proactive_chip);
        chip.setPadding(padH, padV, Math.round(6 * density), padV);
        android.widget.LinearLayout.LayoutParams chipLp = new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT);
        if (minimizedPreviewStrip.getChildCount() > 0) {
            chipLp.setMarginStart(gap);
        }
        chip.setLayoutParams(chipLp);

        TextView label = new TextView(this);
        label.setText(title);
        label.setSingleLine(true);
        label.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        label.setMaxWidth(Math.round(135 * density));
        label.setTextSize(12.5f);
        label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        label.setTextColor(UIColors.getPrimaryColor(this));
        chip.addView(label);

        ImageView close = new ImageView(this);
        int closeSize = Math.round(24 * density);
        android.widget.LinearLayout.LayoutParams closeLp = new android.widget.LinearLayout.LayoutParams(closeSize, closeSize);
        closeLp.setMarginStart(Math.round(6 * density));
        close.setLayoutParams(closeLp);
        int closePad = Math.round(5 * density);
        close.setPadding(closePad, closePad, closePad, closePad);
        close.setImageResource(R.drawable.ic_close);
        close.setColorFilter(0xAAFFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        chip.addView(close);

        if (onDismiss != null) {
            minimizedDismissCleanups.add(onDismiss);
        }

        Runnable removeChip = () -> {
            android.view.ViewGroup root = findViewById(R.id.mainRoot);
            fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(root, prefs);
            minimizedPreviewStrip.removeView(chip);
            if (minimizedPreviewStrip.getChildCount() == 0) {
                minimizedPreviewDock.setVisibility(View.GONE);
                View zen = findViewById(R.id.zenGlanceContainer);
                if (zen != null) {
                    zen.animate().alpha(1f).setDuration(140L).start();
                }
                if (listContainer != null) listContainer.requestLayout();
            }
        };

        fr.neamar.kiss.ui.KineticMotion.attachPressCompression(chip, prefs);
        chip.setOnClickListener(v -> {
            if (zenGlanceController != null) {
                zenGlanceController.tickHaptic(v);
            }
            if (onDismiss != null) {
                minimizedDismissCleanups.remove(onDismiss);
            }
            removeChip.run();
            onRestore.run();
        });
        close.setOnClickListener(v -> {
            if (zenGlanceController != null) {
                zenGlanceController.tickHaptic(v);
            }
            if (onDismiss != null) {
                minimizedDismissCleanups.remove(onDismiss);
                onDismiss.run();
            }
            removeChip.run();
        });

        android.view.ViewGroup root = findViewById(R.id.mainRoot);
        fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(root, prefs);
        minimizedPreviewStrip.addView(chip);
        minimizedPreviewDock.setVisibility(View.VISIBLE);
        minimizedPreviewDock.bringToFront();
        View zen = findViewById(R.id.zenGlanceContainer);
        if (zen != null) {
            zen.animate().alpha(0f).setDuration(140L).start();
        }
        if (listContainer != null) listContainer.requestLayout();
    }

    public void hideMinimizedPreview() {
        if (minimizedPreviewDock != null && minimizedPreviewDock.getVisibility() == View.VISIBLE) {
            android.view.ViewGroup root = findViewById(R.id.mainRoot);
            fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(root, prefs);
            minimizedPreviewDock.setVisibility(View.GONE);
        }
    }

    public void setFavoritesBarVisible(boolean isVisible) {
        int nextVis = (isVisible && (favoritesBar.getAdapter() == null || favoritesBar.getAdapter().getItemCount() > 0))
                ? View.VISIBLE : View.GONE;
        if (favoritesBar.getVisibility() != nextVis) {
            fr.neamar.kiss.ui.KineticMotion.beginGlassMorph(livingGlassVessel, prefs);
            favoritesBar.setVisibility(nextVis);
            updateVesselDivider();
        }
    }

    public void onKeyboardVisibilityChanged(boolean keyboardIsVisible) {
        // The system handled the request: don't show the keyboard again if the user hides it
        searchEditText.removeCallbacks(retryShowKeyboard);
        systemUiVisibilityHelper.onKeyboardVisibilityChanged(keyboardIsVisible);
        showHistoryWithKeyboard(keyboardIsVisible);
    }

    private void showHistoryWithKeyboard(boolean keyboardIsVisible) {
        if (isMinimalisticModeEnabled() && prefs.getBoolean("history-onkeyboard", false) &&
                isViewingSearchResults() && TextUtils.isEmpty(searchEditText.getText())) {
            if (keyboardIsVisible) {
                if (adapter == null || adapter.isEmpty()) {
                    showHistory();
                }
            } else {
                // we never want this triggered because the keyboard scroller did it
                if (adapter != null && !adapter.isEmpty() && !hider.isScrolled()) {
                    // reset edittext (hide history)
                    clearSearchText();
                }
            }
        }
    }

    private boolean isMinimalisticModeEnabled() {
        return prefs.getBoolean("history-hide", false);
    }
}
