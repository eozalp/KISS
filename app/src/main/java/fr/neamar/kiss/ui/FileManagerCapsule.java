package fr.neamar.kiss.ui;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import fr.neamar.kiss.KissApplication;
import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.R;
import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.pojo.FilePojo;
import fr.neamar.kiss.result.Result;

/**
 * 1-Slot (40dp) · 5-State Morphing Glass File Manager Capsule.
 *
 * Lives in a single floating row inside {@code livingGlassVessel} right above the search bar,
 * morphing cleanly in place with zero stacked toolbars:
 *   State A (BROWSE)    : Scrubbing Breadcrumb + Sort + Filter + Create (+)
 *   State B (FILTER)    : Icon-only type filter & hidden-dotfiles strip
 *   State C (SELECT)    : Accent multi-select dock (Cut / Copy / Zip / Share / Soft-Delete)
 *   State D (CLIPBOARD) : Breadcrumb + Floating "Paste N" pill with live progress
 *   State E (UNDO)      : 4-second Morphing Soft-Delete Undo capsule
 */
public final class FileManagerCapsule {

    private enum State {
        HIDDEN,
        BROWSE,
        FILTER,
        CREATE,
        SELECT,
        CLIPBOARD,
        UNDO
    }

    private static final long UNDO_DELAY_MS = 4200L;

    private final MainActivity activity;
    private final FrameLayout slot;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();

    private final LinkedHashSet<String> selectedPaths = new LinkedHashSet<>();
    private final List<File> clipboardFiles = new ArrayList<>();
    private boolean clipboardIsCut = false;
    private boolean pasteInProgress = false;
    private String pasteProgressText = "";

    private final List<File> pendingUndoDelete = new ArrayList<>();
    private Runnable pendingDeleteCommitRunnable;

    private boolean filterPickerOpen = false;
    private boolean createInlineOpen = false;
    private boolean createInlineIsNote = false;
    private boolean suppressedByActionMode = false;
    private String lastQuery = "";
    private State currentState = State.HIDDEN;

    public FileManagerCapsule(@NonNull MainActivity activity, @NonNull FrameLayout slot) {
        this.activity = activity;
        this.slot = slot;
    }

    public boolean isSelected(@NonNull String path) {
        return selectedPaths.contains(path);
    }

    public boolean hasSelection() {
        return !selectedPaths.isEmpty();
    }

    public boolean hasClipboard() {
        return !clipboardFiles.isEmpty();
    }

    public boolean isVisible() {
        return slot.getVisibility() == View.VISIBLE;
    }

    public void toggleSelection(@NonNull String path) {
        if (!selectedPaths.remove(path)) {
            selectedPaths.add(path);
        }
        filterPickerOpen = false;
        refresh(lastQuery);
        if (activity.adapter != null) {
            activity.adapter.notifyDataSetChanged();
        }
    }

    public void addToSelection(@NonNull String path) {
        if (selectedPaths.add(path)) {
            filterPickerOpen = false;
            refresh(lastQuery);
            if (activity.adapter != null) {
                activity.adapter.notifyDataSetChanged();
            }
        }
    }

    public void stageSingleCopy(@NonNull File file) {
        selectedPaths.clear();
        clipboardFiles.clear();
        clipboardFiles.add(file);
        clipboardIsCut = false;
        filterPickerOpen = false;
        refresh(lastQuery);
        Toast.makeText(activity, R.string.files_clipboard_copied, Toast.LENGTH_SHORT).show();
    }

    public void softDeleteSingle(@NonNull File file) {
        List<File> one = new ArrayList<>(1);
        one.add(file);
        startSoftDelete(one);
    }

    public void clearSelection() {
        if (selectedPaths.isEmpty()) {
            return;
        }
        selectedPaths.clear();
        refresh(lastQuery);
        if (activity.adapter != null) {
            activity.adapter.notifyDataSetChanged();
        }
    }

    public void setSuppressedByActionMode(boolean suppressed) {
        if (this.suppressedByActionMode != suppressed) {
            this.suppressedByActionMode = suppressed;
            refresh(lastQuery);
        }
    }

    /**
     * Handles Back button cleanly inside the single-slot capsule before exiting `.f`.
     */
    public boolean handleBackPress() {
        if (createInlineOpen) {
            createInlineOpen = false;
            refresh(lastQuery);
            return true;
        }
        if (filterPickerOpen) {
            filterPickerOpen = false;
            refresh(lastQuery);
            return true;
        }
        if (!selectedPaths.isEmpty()) {
            clearSelection();
            return true;
        }
        return false;
    }

    public void onDestroy() {
        if (pendingDeleteCommitRunnable != null) {
            mainHandler.removeCallbacks(pendingDeleteCommitRunnable);
            commitPendingDeleteNow();
        }
        ioExecutor.shutdown();
    }

    public void refresh(@NonNull String rawQuery) {
        this.lastQuery = rawQuery;
        boolean inFilesQuery = isFilesQuery(rawQuery);
        State next = resolveState(inFilesQuery);

        if (next == State.HIDDEN) {
            if (slot.getVisibility() != View.GONE) {
                slot.setVisibility(View.GONE);
                slot.removeAllViews();
            }
            currentState = State.HIDDEN;
            return;
        }

        boolean stateChanged = (next != currentState);
        currentState = next;
        slot.setVisibility(View.VISIBLE);

        View content;
        switch (next) {
            case UNDO:
                content = buildUndoState();
                break;
            case CREATE:
                content = buildCreateInlineState();
                break;
            case SELECT:
                content = buildSelectState();
                break;
            case FILTER:
                content = buildFilterState();
                break;
            case CLIPBOARD:
                content = buildClipboardState(rawQuery);
                break;
            case BROWSE:
            default:
                content = buildBrowseState(rawQuery);
                break;
        }

        slot.removeAllViews();
        slot.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        if (stateChanged) {
            content.setAlpha(0f);
            content.setScaleY(0.92f);
            content.animate()
                    .alpha(1f)
                    .scaleY(1f)
                    .setDuration(150L)
                    .start();
        }
    }

    private State resolveState(boolean inFilesQuery) {
        if (suppressedByActionMode) {
            return State.HIDDEN;
        }
        if (!pendingUndoDelete.isEmpty()) {
            return State.UNDO;
        }
        if (createInlineOpen && inFilesQuery) {
            return State.CREATE;
        }
        if (!selectedPaths.isEmpty()) {
            return State.SELECT;
        }
        if (!inFilesQuery && clipboardFiles.isEmpty()) {
            filterPickerOpen = false;
            createInlineOpen = false;
            return State.HIDDEN;
        }
        if (filterPickerOpen) {
            return State.FILTER;
        }
        if (!clipboardFiles.isEmpty()) {
            return State.CLIPBOARD;
        }
        return State.BROWSE;
    }

    public static boolean isFilesQuery(@Nullable String q) {
        if (q == null) {
            return false;
        }
        String t = q.trim().toLowerCase(Locale.ROOT);
        return t.equals(".f") || t.startsWith(".f ") || t.startsWith(".f.")
                || t.equals("..") || t.startsWith(".. ");
    }

    // =========================================================================
    // STATE A: BROWSE (Scrubbing Breadcrumb + Sort + Filter + Create)
    // =========================================================================

    @NonNull
    private View buildBrowseState(@NonNull String rawQuery) {
        LinearLayout row = makeCapsuleRow(false);
        FilesProvider fp = getFilesProvider();

        View breadcrumb = buildScrubbingBreadcrumb(rawQuery);
        LinearLayout.LayoutParams bcLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        row.addView(breadcrumb, bcLp);

        // 1-Tap Sort Cycle pill (compact micro-badge)
        String sortMode = fp != null ? fp.getInteractiveSortMode() : "new";
        TextView sortBtn = makeMicroTextChip(sortLabelFor(sortMode), !"new".equals(sortMode));
        sortBtn.setContentDescription(activity.getString(R.string.files_capsule_sort));
        sortBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (fp != null) {
                String nextMode = fp.cycleInteractiveSortMode();
                Toast.makeText(activity, sortToastFor(nextMode), Toast.LENGTH_SHORT).show();
                triggerRequery();
            }
        });
        row.addView(sortBtn);

        // 1-Tap Filter Picker morph button (lights up accent when filter or hidden active)
        boolean filterActive = fp != null && (!fp.getInteractiveTypeFilter().isEmpty() || fp.isInteractiveShowHidden());
        TextView filterBtn = makeMicroTextChip(filterActive ? filterBadgeFor(fp) : "▽", filterActive);
        filterBtn.setContentDescription(activity.getString(R.string.files_capsule_filter));
        filterBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            filterPickerOpen = true;
            refresh(lastQuery);
        });
        row.addView(filterBtn);

        // 1-Tap Create (+): tap = inline New Folder, long-press = inline New Markdown/Text Note (zero popup!)
        ImageView addBtn = makeIconChip(R.drawable.ic_smart_add, getPrimaryTextColor(), false);
        addBtn.setContentDescription(activity.getString(R.string.files_capsule_create));
        addBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            createInlineIsNote = false;
            createInlineOpen = true;
            filterPickerOpen = false;
            refresh(lastQuery);
        });
        addBtn.setOnLongClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            createInlineIsNote = true;
            createInlineOpen = true;
            filterPickerOpen = false;
            refresh(lastQuery);
            return true;
        });
        row.addView(addBtn);

        return row;
    }

    // =========================================================================
    // STATE A2: INLINE CREATE (Zero ugly popup dialog — morphs right inside slot!)
    // =========================================================================

    @NonNull
    private View buildCreateInlineState() {
        LinearLayout row = makeCapsuleRow(true);
        final File targetDir = FilesProvider.resolveBrowseDir(lastQuery);

        ImageView cancelBtn = makeIconChip(R.drawable.ic_close, getPrimaryTextColor(), false);
        cancelBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            createInlineOpen = false;
            refresh(lastQuery);
        });
        row.addView(cancelBtn);

        ImageView typeIcon = new ImageView(activity);
        typeIcon.setImageResource(createInlineIsNote ? R.drawable.ic_file_doc : R.drawable.ic_file_folder);
        typeIcon.setColorFilter(getAccentColor(), PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        iconLp.setMarginStart(dp(8));
        iconLp.setMarginEnd(dp(6));
        row.addView(typeIcon, iconLp);

        EditText input = new EditText(activity);
        input.setBackground(null);
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setTextColor(getPrimaryTextColor());
        input.setHintTextColor(getSecondaryTextColor());
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        input.setHint(createInlineIsNote ? "note.md" : activity.getString(R.string.files_new_folder_hint));
        input.setPadding(dp(4), dp(4), dp(4), dp(4));
        row.addView(input, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Runnable submit = () -> {
            String name = input.getText().toString().trim();
            if (name.isEmpty()) {
                createInlineOpen = false;
                refresh(lastQuery);
                return;
            }
            File target = new File(targetDir, name);
            boolean ok = false;
            try {
                ok = createInlineIsNote ? target.createNewFile() : target.mkdirs();
            } catch (IOException ignored) {
            }
            createInlineOpen = false;
            if (ok) {
                refreshFilesIndex();
                refresh(lastQuery);
                if (createInlineIsNote) {
                    QuickLookSheet.showFilePeek(activity, target, "text/plain", () -> {
                    }, () -> {
                    });
                }
            } else {
                refresh(lastQuery);
                Toast.makeText(activity, R.string.files_transfer_failed, Toast.LENGTH_SHORT).show();
            }
        };

        input.setOnEditorActionListener((v, actionId, event) -> {
            submit.run();
            return true;
        });

        ImageView confirmBtn = makeIconChip(R.drawable.ic_check, getAccentColor(), true);
        confirmBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            submit.run();
        });
        row.addView(confirmBtn);

        input.post(() -> {
            input.requestFocus();
            activity.showKeyboard();
        });
        return row;
    }

    // =========================================================================
    // STATE B: FILTER PICKER (Single-slot icon-only type chips + Hidden toggle)
    // =========================================================================

    @NonNull
    private View buildFilterState() {
        LinearLayout row = makeCapsuleRow(false);
        FilesProvider fp = getFilesProvider();
        String active = fp != null ? fp.getInteractiveTypeFilter() : "";
        boolean hidden = fp != null && fp.isInteractiveShowHidden();

        // Close / Reset button
        ImageView closeBtn = makeIconChip(R.drawable.ic_close, getPrimaryTextColor(), false);
        closeBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (fp != null && (!active.isEmpty() || hidden)) {
                fp.setInteractiveTypeFilter("");
                fp.setInteractiveShowHidden(false);
                filterPickerOpen = false;
                triggerRequery();
            } else {
                filterPickerOpen = false;
                refresh(lastQuery);
            }
        });
        row.addView(closeBtn);

        HorizontalScrollView hsv = new HorizontalScrollView(activity);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout strip = new LinearLayout(activity);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);

        int accent = getAccentColor();
        int muted = getPrimaryTextColor();

        addFilterChip(strip, R.drawable.ic_file_image, "i", active, accent, muted, fp);
        addFilterChip(strip, R.drawable.ic_file_video, "v", active, accent, muted, fp);
        addFilterChip(strip, R.drawable.ic_file_audio, "au", active, accent, muted, fp);
        addFilterChip(strip, R.drawable.ic_file_doc, "d", active, accent, muted, fp);
        addFilterChip(strip, R.drawable.ic_file_archive, "z", active, accent, muted, fp);
        addFilterChip(strip, R.drawable.ic_file_apk, "apk", active, accent, muted, fp);
        addFilterChip(strip, R.drawable.ic_smart_bolt, "l", active, accent, muted, fp);

        // Hidden .dotfiles toggle
        ImageView hiddenBtn = makeIconChip(R.drawable.ic_action_peek, hidden ? accent : muted, hidden);
        hiddenBtn.setContentDescription(activity.getString(R.string.files_capsule_hidden));
        hiddenBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (fp != null) {
                fp.setInteractiveShowHidden(!fp.isInteractiveShowHidden());
                filterPickerOpen = false;
                triggerRequery();
            }
        });
        strip.addView(hiddenBtn);

        hsv.addView(strip);
        row.addView(hsv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    private void addFilterChip(
            @NonNull LinearLayout strip,
            int iconRes,
            @NonNull String facet,
            @NonNull String activeFacet,
            int accent,
            int muted,
            @Nullable FilesProvider fp) {
        boolean selected = facet.equals(activeFacet);
        ImageView btn = makeIconChip(iconRes, selected ? accent : muted, selected);
        btn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            if (fp != null) {
                fp.setInteractiveTypeFilter(selected ? "" : facet);
                filterPickerOpen = false;
                triggerRequery();
            }
        });
        strip.addView(btn);
    }

    // =========================================================================
    // STATE C: MULTI-SELECT DOCK (Count + Select All + Cut/Copy/Zip/Share/Del)
    // =========================================================================

    @NonNull
    private View buildSelectState() {
        LinearLayout row = makeCapsuleRow(true);
        int accent = getAccentColor();

        ImageView clearBtn = makeIconChip(R.drawable.ic_close, getSecondaryTextColor(), false);
        clearBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            clearSelection();
        });
        row.addView(clearBtn);

        TextView countView = new TextView(activity);
        countView.setText(String.valueOf(selectedPaths.size()));
        countView.setTextColor(accent);
        countView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        countView.setTypeface(null, android.graphics.Typeface.BOLD);
        countView.setPadding(dp(4), 0, dp(6), 0);
        row.addView(countView);

        // Select All visible files toggle
        ImageView selectAllBtn = makeIconChip(R.drawable.ic_check, accent, false);
        selectAllBtn.setContentDescription(activity.getString(R.string.files_capsule_select_all));
        selectAllBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            toggleSelectAllVisible();
        });
        row.addView(selectAllBtn);

        View spacer = new View(activity);
        row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        // Cut (Move)
        ImageView cutBtn = makeIconChip(R.drawable.ic_smart_drag, accent, false);
        cutBtn.setContentDescription(activity.getString(R.string.files_batch_move));
        cutBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            stageSelectionToClipboard(true);
        });
        row.addView(cutBtn);

        // Copy
        ImageView copyBtn = makeIconChip(R.drawable.ic_smart_copy, accent, false);
        copyBtn.setContentDescription(activity.getString(R.string.files_menu_copy));
        copyBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            stageSelectionToClipboard(false);
        });
        row.addView(copyBtn);

        // Zip
        ImageView zipBtn = makeIconChip(R.drawable.ic_file_archive, accent, false);
        zipBtn.setContentDescription(activity.getString(R.string.files_batch_zip));
        zipBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            batchZipSelected();
        });
        row.addView(zipBtn);

        // Share
        ImageView shareBtn = makeIconChip(R.drawable.ic_action_share, accent, false);
        shareBtn.setContentDescription(activity.getString(R.string.files_menu_share));
        shareBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            batchShareSelected();
        });
        row.addView(shareBtn);

        // Soft Delete -> State E Undo!
        ImageView delBtn = makeIconChip(R.drawable.ic_smart_delete, 0xFFE05A47, false);
        delBtn.setContentDescription(activity.getString(R.string.files_menu_delete));
        delBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            List<File> toDelete = collectSelectedFiles();
            selectedPaths.clear();
            startSoftDelete(toDelete);
        });
        row.addView(delBtn);

        return row;
    }

    // =========================================================================
    // STATE D: FLOATING CLIPBOARD / PASTE (Breadcrumb + Live Paste Pill)
    // =========================================================================

    @NonNull
    private View buildClipboardState(@NonNull String rawQuery) {
        LinearLayout row = makeCapsuleRow(true);
        int accent = getAccentColor();

        View breadcrumb = buildScrubbingBreadcrumb(rawQuery);
        row.addView(breadcrumb, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        String pasteLabel;
        if (pasteInProgress) {
            pasteLabel = pasteProgressText.isEmpty() ? "…" : pasteProgressText;
        } else {
            String prefix = clipboardIsCut ? "✂ " : "📋 ";
            pasteLabel = prefix + activity.getString(R.string.files_capsule_paste_count, clipboardFiles.size());
        }
        TextView pastePill = makeMicroTextChip(pasteLabel, true);
        pastePill.setEnabled(!pasteInProgress);
        pastePill.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            executePasteInto(FilesProvider.resolveBrowseDir(lastQuery));
        });
        row.addView(pastePill);

        ImageView cancelBtn = makeIconChip(R.drawable.ic_close, getSecondaryTextColor(), false);
        cancelBtn.setEnabled(!pasteInProgress);
        cancelBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            clipboardFiles.clear();
            refresh(lastQuery);
        });
        row.addView(cancelBtn);

        return row;
    }

    // =========================================================================
    // STATE E: 4-SECOND MORPHING UNDO CAPSULE
    // =========================================================================

    @NonNull
    private View buildUndoState() {
        LinearLayout row = makeCapsuleRow(true);

        TextView msg = new TextView(activity);
        msg.setText(activity.getString(R.string.files_capsule_deleted_undo, pendingUndoDelete.size()));
        msg.setTextColor(getPrimaryTextColor());
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        msg.setSingleLine(true);
        msg.setEllipsize(TextUtils.TruncateAt.END);
        msg.setPadding(dp(4), 0, dp(8), 0);
        row.addView(msg, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView undoBtn = makeMicroTextChip("↺ " + activity.getString(R.string.files_capsule_undo), true);
        undoBtn.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            cancelSoftDelete();
        });
        row.addView(undoBtn);

        return row;
    }

    // =========================================================================
    // SCRUBBING BREADCRUMB (Tap OR Horizontal Thumb-Scrub across folders!)
    // =========================================================================

    @SuppressLint("ClickableViewAccessibility")
    @NonNull
    private View buildScrubbingBreadcrumb(@NonNull String rawQuery) {
        File root = Environment.getExternalStorageDirectory();
        File currentDir = FilesProvider.resolveBrowseDir(rawQuery);
        String rootPath = root.getAbsolutePath();
        String curPath = currentDir.getAbsolutePath();

        List<String> labels = new ArrayList<>();
        List<String> commands = new ArrayList<>();
        labels.add("Storage");
        commands.add(".f /");

        if (curPath.startsWith(rootPath) && curPath.length() > rootPath.length()) {
            String rel = curPath.substring(rootPath.length());
            if (rel.startsWith("/")) {
                rel = rel.substring(1);
            }
            if (!rel.isEmpty()) {
                String[] parts = rel.split("/");
                StringBuilder acc = new StringBuilder();
                for (String p : parts) {
                    if (p.isEmpty()) continue;
                    if (acc.length() > 0) acc.append('/');
                    acc.append(p);
                    labels.add(p);
                    commands.add(".f " + acc + "/");
                }
            }
        }

        HorizontalScrollView hsv = new HorizontalScrollView(activity);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);

        LinearLayout strip = new LinearLayout(activity);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);

        final List<View> segmentViews = new ArrayList<>();
        int primary = getPrimaryTextColor();
        int secondary = getSecondaryTextColor();
        int accent = getAccentColor();

        ImageView rootIcon = new ImageView(activity);
        rootIcon.setImageResource(R.drawable.ic_file_folder);
        rootIcon.setColorFilter(accent, PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams riLp = new LinearLayout.LayoutParams(dp(15), dp(15));
        riLp.setMarginEnd(dp(4));
        strip.addView(rootIcon, riLp);

        for (int i = 0; i < labels.size(); i++) {
            final String cmd = commands.get(i);
            final boolean isLast = (i == labels.size() - 1);
            if (i > 0) {
                TextView sep = new TextView(activity);
                sep.setText("›");
                sep.setTextColor(secondary);
                sep.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
                sep.setPadding(dp(2), 0, dp(2), 0);
                strip.addView(sep);
            }
            TextView seg = new TextView(activity);
            seg.setText(labels.get(i));
            seg.setTextColor(isLast ? primary : secondary);
            seg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
            seg.setTypeface(null, isLast ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            seg.setSingleLine(true);
            seg.setPadding(dp(4), dp(4), dp(4), dp(4));
            seg.setTag(cmd);
            seg.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                navigateTo(cmd);
            });
            strip.addView(seg);
            segmentViews.add(seg);
        }

        // Horizontal thumb-scrubbing across breadcrumb segments for instant multi-level jumps
        final int[] lastScrubIdx = {-1};
        strip.setOnTouchListener((v, ev) -> {
            int action = ev.getActionMasked();
            if (action == MotionEvent.ACTION_MOVE && segmentViews.size() > 1) {
                float x = ev.getX();
                for (int i = 0; i < segmentViews.size(); i++) {
                    View sv = segmentViews.get(i);
                    if (x >= sv.getLeft() && x <= sv.getRight()) {
                        if (i != lastScrubIdx[0]) {
                            lastScrubIdx[0] = i;
                            sv.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                            Object tag = sv.getTag();
                            if (tag instanceof String) {
                                navigateTo((String) tag);
                            }
                        }
                        break;
                    }
                }
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                lastScrubIdx[0] = -1;
            }
            return false;
        });

        hsv.addView(strip);
        hsv.post(() -> hsv.fullScroll(View.FOCUS_RIGHT));
        return hsv;
    }

    // =========================================================================
    // FILE OPERATIONS (Select All, Cut/Copy/Paste, Soft Delete + Undo, Zip, Create)
    // =========================================================================

    private void toggleSelectAllVisible() {
        if (activity.adapter == null) {
            return;
        }
        List<String> visibleFilePaths = new ArrayList<>();
        int count = activity.adapter.getCount();
        for (int i = 0; i < count; i++) {
            Result<?> r = activity.adapter.getItem(i);
            if (r != null && r.getPojo() instanceof FilePojo) {
                FilePojo fp = (FilePojo) r.getPojo();
                if (!fp.isPermissionPrompt) {
                    visibleFilePaths.add(fp.path);
                }
            }
        }
        if (visibleFilePaths.isEmpty()) {
            return;
        }
        boolean allSelected = true;
        for (String p : visibleFilePaths) {
            if (!selectedPaths.contains(p)) {
                allSelected = false;
                break;
            }
        }
        if (allSelected) {
            selectedPaths.clear();
        } else {
            selectedPaths.addAll(visibleFilePaths);
        }
        refresh(lastQuery);
        activity.adapter.notifyDataSetChanged();
    }

    private void stageSelectionToClipboard(boolean isCut) {
        List<File> files = collectSelectedFiles();
        if (files.isEmpty()) {
            return;
        }
        clipboardFiles.clear();
        clipboardFiles.addAll(files);
        clipboardIsCut = isCut;
        selectedPaths.clear();
        refresh(lastQuery);
        if (activity.adapter != null) {
            activity.adapter.notifyDataSetChanged();
        }
        Toast.makeText(activity,
                isCut ? R.string.files_clipboard_cut : R.string.files_clipboard_copied,
                Toast.LENGTH_SHORT).show();
    }

    private void executePasteInto(@NonNull File targetDir) {
        if (clipboardFiles.isEmpty() || pasteInProgress) {
            return;
        }
        if (!targetDir.exists() || !targetDir.isDirectory()) {
            Toast.makeText(activity, R.string.files_transfer_failed, Toast.LENGTH_SHORT).show();
            return;
        }
        final List<File> sources = new ArrayList<>(clipboardFiles);
        final boolean isCut = clipboardIsCut;
        pasteInProgress = true;
        pasteProgressText = "0/" + sources.size();
        refresh(lastQuery);

        ioExecutor.execute(() -> {
            int done = 0;
            for (int i = 0; i < sources.size(); i++) {
                File src = sources.get(i);
                if (!src.exists()) {
                    continue;
                }
                // Prevent moving/copying a directory into itself
                String srcCanonical = src.getAbsolutePath();
                String dstCanonical = targetDir.getAbsolutePath();
                if (src.isDirectory() && (dstCanonical.equals(srcCanonical) || dstCanonical.startsWith(srcCanonical + "/"))) {
                    continue;
                }
                File dst = resolveUniqueTarget(targetDir, src.getName());
                boolean ok;
                if (isCut) {
                    ok = src.renameTo(dst);
                    if (!ok) {
                        ok = copyRecursive(src, dst) && deleteRecursive(src);
                    }
                } else {
                    ok = copyRecursive(src, dst);
                }
                if (ok) {
                    done++;
                }
                final String prog = (i + 1) + "/" + sources.size();
                mainHandler.post(() -> {
                    pasteProgressText = prog;
                    refresh(lastQuery);
                });
            }
            final int finalDone = done;
            mainHandler.post(() -> {
                pasteInProgress = false;
                pasteProgressText = "";
                clipboardFiles.clear();
                refreshFilesIndex();
                refresh(lastQuery);
                Toast.makeText(activity,
                        activity.getString(isCut ? R.string.files_moved_count : R.string.files_copied_count, finalDone),
                        Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void startSoftDelete(@NonNull List<File> files) {
        if (files.isEmpty()) {
            return;
        }
        // Commit any previous pending delete immediately before starting a new undo window
        if (pendingDeleteCommitRunnable != null) {
            mainHandler.removeCallbacks(pendingDeleteCommitRunnable);
            commitPendingDeleteNow();
        }
        pendingUndoDelete.clear();
        pendingUndoDelete.addAll(files);

        List<String> paths = new ArrayList<>(files.size());
        for (File f : files) {
            paths.add(f.getAbsolutePath());
        }
        FilesProvider fp = getFilesProvider();
        if (fp != null) {
            fp.addPendingDeletePaths(paths);
        }
        pendingDeleteCommitRunnable = this::commitPendingDeleteNow;
        mainHandler.postDelayed(pendingDeleteCommitRunnable, UNDO_DELAY_MS);
        triggerRequery();
    }

    private void cancelSoftDelete() {
        if (pendingDeleteCommitRunnable != null) {
            mainHandler.removeCallbacks(pendingDeleteCommitRunnable);
            pendingDeleteCommitRunnable = null;
        }
        List<String> paths = new ArrayList<>(pendingUndoDelete.size());
        for (File f : pendingUndoDelete) {
            paths.add(f.getAbsolutePath());
        }
        pendingUndoDelete.clear();
        FilesProvider fp = getFilesProvider();
        if (fp != null) {
            fp.removePendingDeletePaths(paths);
        }
        triggerRequery();
    }

    private void commitPendingDeleteNow() {
        pendingDeleteCommitRunnable = null;
        if (pendingUndoDelete.isEmpty()) {
            return;
        }
        final List<File> toDelete = new ArrayList<>(pendingUndoDelete);
        final List<String> paths = new ArrayList<>(toDelete.size());
        for (File f : toDelete) {
            paths.add(f.getAbsolutePath());
        }
        pendingUndoDelete.clear();
        refresh(lastQuery);

        ioExecutor.execute(() -> {
            for (File f : toDelete) {
                deleteRecursive(f);
            }
            mainHandler.post(() -> {
                FilesProvider fp = getFilesProvider();
                if (fp != null) {
                    fp.removePendingDeletePaths(paths);
                }
                refreshFilesIndex();
            });
        });
    }

    private void batchShareSelected() {
        ArrayList<Uri> uris = new ArrayList<>();
        String authority = activity.getPackageName() + ".fileprovider";
        for (File f : collectSelectedFiles()) {
            if (f.isFile()) {
                try {
                    uris.add(FileProvider.getUriForFile(activity, authority, f));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        if (uris.isEmpty()) {
            return;
        }
        Intent share = new Intent(uris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
        share.setType("*/*");
        if (uris.size() == 1) {
            share.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            share.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            activity.startActivity(Intent.createChooser(share, activity.getString(R.string.files_menu_share)));
        } catch (RuntimeException ignored) {
        }
        clearSelection();
    }

    private void batchZipSelected() {
        final List<File> files = collectSelectedFiles();
        if (files.isEmpty()) {
            return;
        }
        final File targetDir = FilesProvider.resolveBrowseDir(lastQuery);
        final String stamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(new Date());
        final File zipFile = resolveUniqueTarget(targetDir, "Archive_" + stamp + ".zip");
        clearSelection();

        ioExecutor.execute(() -> {
            boolean ok = false;
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(zipFile))) {
                for (File f : files) {
                    addFileToZip(zos, f, f.getName());
                }
                ok = true;
            } catch (IOException ignored) {
            }
            final boolean success = ok;
            mainHandler.post(() -> {
                refreshFilesIndex();
                Toast.makeText(activity,
                        success ? activity.getString(R.string.files_zipped_toast, zipFile.getName())
                                : activity.getString(R.string.files_transfer_failed),
                        Toast.LENGTH_SHORT).show();
            });
        });
    }

    private void showCreateDialog(@NonNull File targetDir, boolean isNoteFile) {
        EditText input = new EditText(activity);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setHint(isNoteFile ? "note.md" : activity.getString(R.string.files_new_folder_hint));
        int pad = dp(18);
        FrameLayout box = new FrameLayout(activity);
        box.setPadding(pad, dp(8), pad, 0);
        box.addView(input);

        new AlertDialog.Builder(activity)
                .setTitle(isNoteFile ? R.string.files_new_note_title : R.string.files_new_folder_title)
                .setView(box)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (name.isEmpty()) {
                        return;
                    }
                    File target = new File(targetDir, name);
                    boolean ok = false;
                    try {
                        ok = isNoteFile ? target.createNewFile() : target.mkdirs();
                    } catch (IOException ignored) {
                    }
                    if (ok) {
                        refreshFilesIndex();
                        if (isNoteFile) {
                            QuickLookSheet.showFilePeek(activity, target, "text/plain", () -> {
                            }, () -> {
                            });
                        }
                    } else {
                        Toast.makeText(activity, R.string.files_transfer_failed, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    // =========================================================================
    // HELPERS & GLASS STYLING
    // =========================================================================

    private void navigateTo(@NonNull String cmd) {
        if (activity.searchEditText != null) {
            activity.searchEditText.setText(cmd);
            activity.searchEditText.setSelection(cmd.length());
        }
    }

    private void triggerRequery() {
        refresh(lastQuery);
        activity.updateSearchRecords();
    }

    private void refreshFilesIndex() {
        KissApplication.getApplication(activity).getDataHandler()
                .reload(fr.neamar.kiss.dataprovider.ProviderName.FILES);
        activity.updateSearchRecords();
    }

    @Nullable
    private FilesProvider getFilesProvider() {
        return KissApplication.getApplication(activity).getDataHandler().getFilesProvider();
    }

    @NonNull
    private List<File> collectSelectedFiles() {
        List<File> out = new ArrayList<>(selectedPaths.size());
        for (String p : selectedPaths) {
            File f = new File(p);
            if (f.exists()) {
                out.add(f);
            }
        }
        return out;
    }

    @NonNull
    private LinearLayout makeCapsuleRow(boolean accentGlow) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(5), dp(10), dp(5));
        if (accentGlow) {
            int accent = getAccentColor();
            int tintBg = Color.argb(26, Color.red(accent), Color.green(accent), Color.blue(accent));
            row.setBackgroundColor(tintBg);
        }
        return row;
    }

    @NonNull
    private ImageView makeIconChip(int iconRes, int tintColor, boolean activeBg) {
        ImageView iv = new ImageView(activity);
        iv.setImageResource(iconRes);
        iv.setColorFilter(tintColor, PorterDuff.Mode.SRC_IN);
        int size = dp(32);
        int pad = dp(7);
        iv.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
        lp.setMarginStart(dp(5));
        iv.setLayoutParams(lp);
        iv.setBackground(makePillBg(activeBg));
        return iv;
    }

    @NonNull
    private TextView makeMicroTextChip(@NonNull String text, boolean activeBg) {
        TextView tv = new TextView(activity);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        tv.setTypeface(null, android.graphics.Typeface.BOLD);
        tv.setTextColor(activeBg ? getAccentColor() : getPrimaryTextColor());
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setPadding(dp(10), dp(5), dp(10), dp(5));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(32));
        lp.setMarginStart(dp(5));
        tv.setLayoutParams(lp);
        tv.setBackground(makePillBg(activeBg));
        return tv;
    }

    @NonNull
    private GradientDrawable makePillBg(boolean active) {
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(16));
        int accent = getAccentColor();
        boolean darkUi = isDarkTextBackground();
        if (active) {
            gd.setColor(Color.argb(54, Color.red(accent), Color.green(accent), Color.blue(accent)));
            gd.setStroke(dp(1), Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent)));
        } else {
            gd.setColor(darkUi ? 0x20FFFFFF : 0x16000000);
            gd.setStroke(dp(1), darkUi ? 0x26FFFFFF : 0x1E000000);
        }
        return gd;
    }

    private boolean isDarkTextBackground() {
        int primary = getPrimaryTextColor();
        // If primary text is bright (luminance > 0.5), surface is dark glass
        double lum = (0.299 * Color.red(primary) + 0.587 * Color.green(primary) + 0.114 * Color.blue(primary)) / 255.0;
        return lum > 0.5;
    }

    @NonNull
    private static String sortLabelFor(@NonNull String mode) {
        switch (mode) {
            case "big":
                return "Size";
            case "az":
                return "A–Z";
            case "old":
                return "Old";
            default:
                return "New";
        }
    }

    private int sortToastFor(@NonNull String mode) {
        switch (mode) {
            case "big":
                return R.string.files_sort_size;
            case "az":
                return R.string.files_sort_az;
            case "old":
                return R.string.files_sort_old;
            default:
                return R.string.files_sort_new;
        }
    }

    @NonNull
    private static String filterBadgeFor(@NonNull FilesProvider fp) {
        String f = fp.getInteractiveTypeFilter();
        if (!f.isEmpty()) {
            return "▽ " + f.toUpperCase(Locale.ROOT);
        }
        return fp.isInteractiveShowHidden() ? "▽ .*" : "▽";
    }

    private int getAccentColor() {
        return fr.neamar.kiss.UIColors.getPrimaryColor(activity);
    }

    private int getPrimaryTextColor() {
        TypedValue tv = new TypedValue();
        if (activity.getTheme().resolveAttribute(R.attr.searchColor, tv, true)) {
            if (tv.type >= TypedValue.TYPE_FIRST_COLOR_INT && tv.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                return tv.data;
            }
            if (tv.resourceId != 0) {
                return androidx.core.content.ContextCompat.getColor(activity, tv.resourceId);
            }
        }
        return Color.WHITE;
    }

    private int getSecondaryTextColor() {
        int primary = getPrimaryTextColor();
        return Color.argb(175, Color.red(primary), Color.green(primary), Color.blue(primary));
    }

    private int dp(int v) {
        return Math.round(v * activity.getResources().getDisplayMetrics().density);
    }

    @NonNull
    private static File resolveUniqueTarget(@NonNull File dir, @NonNull String name) {
        File candidate = new File(dir, name);
        if (!candidate.exists()) {
            return candidate;
        }
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 999; i++) {
            File next = new File(dir, base + " (" + i + ")" + ext);
            if (!next.exists()) {
                return next;
            }
        }
        return new File(dir, base + "_" + System.currentTimeMillis() + ext);
    }

    private static boolean copyRecursive(@NonNull File src, @NonNull File dst) {
        if (src.isDirectory()) {
            if (!dst.exists() && !dst.mkdirs()) {
                return false;
            }
            File[] children = src.listFiles();
            if (children != null) {
                for (File c : children) {
                    if (!copyRecursive(c, new File(dst, c.getName()))) {
                        return false;
                    }
                }
            }
            return true;
        }
        try (FileInputStream in = new FileInputStream(src);
             FileOutputStream out = new FileOutputStream(dst)) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean deleteRecursive(@NonNull File f) {
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) {
                    deleteRecursive(c);
                }
            }
        }
        return f.delete();
    }

    private static void addFileToZip(@NonNull ZipOutputStream zos, @NonNull File file, @NonNull String entryName) throws IOException {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File c : children) {
                    addFileToZip(zos, c, entryName + "/" + c.getName());
                }
            }
            return;
        }
        zos.putNextEntry(new ZipEntry(entryName));
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) {
                zos.write(buf, 0, n);
            }
        }
        zos.closeEntry();
    }
}
