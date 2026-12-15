package fr.neamar.kiss.epub;

import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Layout;
import android.text.Spanned;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.widget.TooltipCompat;
import androidx.preference.PreferenceManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import fr.neamar.kiss.MainActivity;
import fr.neamar.kiss.R;

/**
 * Full-fledged, serene Fullscreen Modal EPUB Reader designed for avid readers:
 * - Opens straight into edge-to-edge distraction-free fullscreen
 * - Remembers exact chapter & scroll position automatically
 * - One-tap Bookmarking (captures visible text snippet) + Table of Contents & Bookmarks picker
 * - 4 curated reading themes (OLED Night, Warm Sepia, Crisp Paper, Midnight Slate)
 * - Adjustable font size (14–28sp), typeface (Serif/Sans/Mono), and line spacing
 * - Tap center for HUD, tap left/right edges or Volume keys for smooth page turns
 * - Minimizable into KISS's Top Minimized Dock
 */
public final class EpubReaderSheet {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private EpubReaderSheet() {
    }

    public static void show(@NonNull Context context, @NonNull File epubFile) {
        show(context, epubFile, -1, -1f);
    }

    public static void show(@NonNull Context context, @NonNull File epubFile, int targetChapter, float targetScroll) {
        if (!epubFile.exists() || !epubFile.isFile()) {
            Toast.makeText(context, R.string.files_not_found, Toast.LENGTH_SHORT).show();
            return;
        }
        new ReaderSession(context, epubFile, targetChapter, targetScroll).open();
    }

    private static final class ReaderSession {
        private final Context context;
        private final File epubFile;
        private final SharedPreferences prefs;
        private final Dialog dialog;

        private FrameLayout root;
        private ScrollView scrollView;
        private TextView chapterTitleView;
        private TextView contentView;
        private ProgressBar loadingSpinner;
        private LinearLayout topHud;
        private LinearLayout bottomHud;
        private TextView hudTitle;
        private TextView hudSubtitle;
        private TextView progressLabel;
        private SeekBar chapterSeek;
        private View progressHairlineFill;

        @Nullable
        private EpubBook book;
        private int currentChapter = 0;
        private float pendingScrollFraction = 0f;
        private boolean hudVisible = false;
        private boolean dismissed = false;

        private final int forcedChapter;
        private final float forcedScroll;
        private final Runnable saveProgressRunnable = this::persistCurrentProgress;

        ReaderSession(@NonNull Context context, @NonNull File epubFile, int forcedChapter, float forcedScroll) {
            this.context = context;
            this.epubFile = epubFile;
            this.prefs = PreferenceManager.getDefaultSharedPreferences(context);
            this.forcedChapter = forcedChapter;
            this.forcedScroll = forcedScroll;
            this.dialog = new Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen) {
                @Override
                public boolean dispatchKeyEvent(@NonNull KeyEvent event) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN) {
                        if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN) {
                            turnPage(true);
                            return true;
                        } else if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP) {
                            turnPage(false);
                            return true;
                        }
                    }
                    return super.dispatchKeyEvent(event);
                }
            };
        }

        void open() {
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
            buildUi();
            dialog.setContentView(root);
            dialog.setOnDismissListener(d -> {
                dismissed = true;
                MAIN.removeCallbacks(saveProgressRunnable);
                persistCurrentProgress();
                if (book != null) {
                    book.close();
                    book = null;
                }
            });

            Window w = dialog.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
                w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    WindowManager.LayoutParams lp = w.getAttributes();
                    lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    w.setAttributes(lp);
                }
            }

            applyThemeAndTypography();
            dialog.show();
            applyImmersiveBars(true);

            // Parse EPUB structure off the UI thread
            new Thread(() -> {
                try {
                    EpubBook opened = EpubBook.open(epubFile);
                    MAIN.post(() -> {
                        if (dismissed) {
                            opened.close();
                            return;
                        }
                        this.book = opened;
                        hudTitle.setText(opened.title);
                        chapterSeek.setMax(Math.max(0, opened.chapters.size() - 1));

                        int startCh = 0;
                        float startScroll = 0f;
                        if (forcedChapter >= 0) {
                            startCh = Math.min(forcedChapter, opened.chapters.size() - 1);
                            startScroll = Math.max(0f, Math.min(1f, forcedScroll));
                        } else {
                            EpubReadingStore.Progress saved = EpubReadingStore.getProgress(context, epubFile.getAbsolutePath());
                            if (saved != null) {
                                startCh = Math.max(0, Math.min(saved.chapterIndex, opened.chapters.size() - 1));
                                startScroll = saved.scrollFraction;
                            }
                        }
                        loadChapter(startCh, startScroll);
                    });
                } catch (IOException e) {
                    MAIN.post(() -> {
                        if (!dismissed) {
                            Toast.makeText(context, R.string.epub_open_failed, Toast.LENGTH_SHORT).show();
                            dialog.dismiss();
                        }
                    });
                }
            }, "kiss-epub-open").start();
        }

        private void buildUi() {
            int dp12 = dp(12);
            int dp16 = dp(16);
            int dp24 = dp(24);

            root = new FrameLayout(context);
            root.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // 1. Main scrollable reading canvas
            scrollView = new ScrollView(context);
            scrollView.setLayoutParams(new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            scrollView.setFillViewport(true);
            scrollView.setVerticalScrollBarEnabled(false);

            LinearLayout pageColumn = new LinearLayout(context);
            pageColumn.setOrientation(LinearLayout.VERTICAL);
            pageColumn.setPadding(dp24, dp(48), dp24, dp(64));

            chapterTitleView = new TextView(context);
            chapterTitleView.setTextSize(13f);
            chapterTitleView.setLetterSpacing(0.06f);
            chapterTitleView.setPadding(0, 0, 0, dp(18));
            pageColumn.addView(chapterTitleView);

            contentView = new TextView(context);
            contentView.setTextIsSelectable(true);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                contentView.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL);
            }
            pageColumn.addView(contentView);

            // End-of-chapter next button inside flow for effortless reading
            TextView nextChapterFooter = new TextView(context);
            nextChapterFooter.setText(R.string.epub_next_chapter);
            nextChapterFooter.setTextSize(14f);
            nextChapterFooter.setGravity(Gravity.CENTER);
            nextChapterFooter.setPadding(dp16, dp(28), dp16, dp(20));
            nextChapterFooter.setOnClickListener(v -> {
                if (book != null && currentChapter + 1 < book.chapters.size()) {
                    loadChapter(currentChapter + 1, 0f);
                } else {
                    Toast.makeText(context, R.string.epub_end_of_book, Toast.LENGTH_SHORT).show();
                }
            });
            pageColumn.addView(nextChapterFooter);

            scrollView.addView(pageColumn);
            root.addView(scrollView);

            // Tap zone detector: Left 22% = page up, Right 22% = page down, Center = toggle HUD
            final float[] downXY = new float[2];
            final long[] downTime = new long[1];
            scrollView.setOnTouchListener((v, ev) -> {
                if (ev.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downXY[0] = ev.getX();
                    downXY[1] = ev.getY();
                    downTime[0] = System.currentTimeMillis();
                } else if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                    float dx = Math.abs(ev.getX() - downXY[0]);
                    float dy = Math.abs(ev.getY() - downXY[1]);
                    long dt = System.currentTimeMillis() - downTime[0];
                    if (dx < dp(12) && dy < dp(12) && dt < 280L) {
                        int w = v.getWidth();
                        if (w > 0) {
                            float frac = ev.getX() / w;
                            if (frac < 0.22f) {
                                turnPage(false);
                            } else if (frac > 0.78f) {
                                turnPage(true);
                            } else {
                                toggleHud();
                            }
                        }
                    }
                }
                return false;
            });

            scrollView.getViewTreeObserver().addOnScrollChangedListener(() -> {
                updateProgressIndicators();
                MAIN.removeCallbacks(saveProgressRunnable);
                MAIN.postDelayed(saveProgressRunnable, 600L);
            });

            // 2. Loading spinner
            loadingSpinner = new ProgressBar(context);
            FrameLayout.LayoutParams spinLp = new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER);
            loadingSpinner.setLayoutParams(spinLp);
            root.addView(loadingSpinner);

            // 3. Whisper-thin 2dp progress hairline at bottom edge (always visible)
            FrameLayout hairlineTrack = new FrameLayout(context);
            FrameLayout.LayoutParams trackLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(2), Gravity.BOTTOM);
            hairlineTrack.setLayoutParams(trackLp);
            hairlineTrack.setBackgroundColor(0x1A888888);
            progressHairlineFill = new View(context);
            progressHairlineFill.setLayoutParams(new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
            progressHairlineFill.setBackgroundColor(0x8864B5FF);
            hairlineTrack.addView(progressHairlineFill);
            root.addView(hairlineTrack);

            // 4. Minimal Top HUD (hidden by default; fades in on center tap)
            topHud = new LinearLayout(context);
            topHud.setOrientation(LinearLayout.HORIZONTAL);
            topHud.setGravity(Gravity.CENTER_VERTICAL);
            topHud.setPadding(dp16, dp(36), dp12, dp12);
            topHud.setBackgroundColor(0xE6141820);
            topHud.setVisibility(View.GONE);
            FrameLayout.LayoutParams topLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
            topHud.setLayoutParams(topLp);

            LinearLayout titleCol = new LinearLayout(context);
            titleCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams titleColLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            titleCol.setLayoutParams(titleColLp);

            hudTitle = new TextView(context);
            hudTitle.setTextColor(0xF5FFFFFF);
            hudTitle.setTextSize(15f);
            hudTitle.setTypeface(Typeface.DEFAULT_BOLD);
            hudTitle.setSingleLine(true);
            titleCol.addView(hudTitle);

            hudSubtitle = new TextView(context);
            hudSubtitle.setTextColor(0x99FFFFFF);
            hudSubtitle.setTextSize(12f);
            hudSubtitle.setSingleLine(true);
            titleCol.addView(hudSubtitle);
            topHud.addView(titleCol);

            // Top HUD Smart Icons: Bookmark, TOC/Bookmarks, Aa Typography, Minimize, Close
            topHud.addView(makeHudIcon(R.drawable.ic_shortcut_pin, context.getString(R.string.epub_bookmark_add),
                    this::addBookmarkAtCurrentPosition));
            topHud.addView(makeHudIcon(R.drawable.ic_search, context.getString(R.string.epub_toc_title),
                    this::showTocAndBookmarksDialog));
            topHud.addView(makeHudIcon(R.drawable.ic_smart_edit, context.getString(R.string.epub_typography_title),
                    this::showTypographyDialog));
            if (context instanceof MainActivity) {
                topHud.addView(makeHudIcon(R.drawable.ic_smart_minimize, context.getString(R.string.files_peek_minimize), () -> {
                    persistCurrentProgress();
                    dialog.hide();
                    String chipLabel = book != null ? book.title : epubFile.getName();
                    ((MainActivity) context).showMinimizedPreview(chipLabel, () -> {
                        dialog.show();
                        applyImmersiveBars(!hudVisible);
                    }, dialog::dismiss);
                }));
            }
            topHud.addView(makeHudIcon(R.drawable.ic_close, context.getString(android.R.string.cancel), dialog::dismiss));
            root.addView(topHud);

            // 5. Minimal Bottom HUD (chapter navigation + progress)
            bottomHud = new LinearLayout(context);
            bottomHud.setOrientation(LinearLayout.VERTICAL);
            bottomHud.setPadding(dp16, dp12, dp16, dp(24));
            bottomHud.setBackgroundColor(0xE6141820);
            bottomHud.setVisibility(View.GONE);
            FrameLayout.LayoutParams botLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM);
            bottomHud.setLayoutParams(botLp);

            LinearLayout navRow = new LinearLayout(context);
            navRow.setOrientation(LinearLayout.HORIZONTAL);
            navRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView prevBtn = makeNavChip("←", () -> {
                if (book != null && currentChapter > 0) loadChapter(currentChapter - 1, 0f);
            });
            progressLabel = new TextView(context);
            progressLabel.setTextColor(0xDDFFFFFF);
            progressLabel.setTextSize(12.5f);
            progressLabel.setGravity(Gravity.CENTER);
            progressLabel.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView nextBtn = makeNavChip("→", () -> {
                if (book != null && currentChapter + 1 < book.chapters.size()) loadChapter(currentChapter + 1, 0f);
            });

            navRow.addView(prevBtn);
            navRow.addView(progressLabel);
            navRow.addView(nextBtn);
            bottomHud.addView(navRow);

            chapterSeek = new SeekBar(context);
            chapterSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                    if (fromUser && book != null && progress < book.chapters.size()) {
                        progressLabel.setText(String.format(Locale.US, "Ch %d / %d · %s",
                                progress + 1, book.chapters.size(), book.chapters.get(progress).title));
                    }
                }

                @Override
                public void onStartTrackingTouch(SeekBar seekBar) {
                }

                @Override
                public void onStopTrackingTouch(SeekBar seekBar) {
                    if (book != null) {
                        loadChapter(seekBar.getProgress(), 0f);
                    }
                }
            });
            bottomHud.addView(chapterSeek);
            root.addView(bottomHud);
        }

        private void loadChapter(int index, float scrollFraction) {
            if (book == null || index < 0 || index >= book.chapters.size()) {
                return;
            }
            this.currentChapter = index;
            this.pendingScrollFraction = Math.max(0f, Math.min(1f, scrollFraction));
            loadingSpinner.setVisibility(View.VISIBLE);
            chapterSeek.setProgress(index);

            final EpubBook activeBook = book;
            new Thread(() -> {
                Spanned spanned = activeBook.loadChapterSpanned(index);
                String heading = activeBook.extractChapterHeading(index);
                MAIN.post(() -> {
                    if (dismissed || book != activeBook) return;
                    loadingSpinner.setVisibility(View.GONE);
                    chapterTitleView.setText(heading.toUpperCase(Locale.getDefault()));
                    hudSubtitle.setText(String.format(Locale.US, "Ch %d / %d · %s",
                            index + 1, activeBook.chapters.size(), heading));
                    contentView.setText(spanned);
                    scrollView.post(() -> {
                        int maxScroll = getMaxScrollY();
                        int targetY = Math.round(maxScroll * pendingScrollFraction);
                        scrollView.scrollTo(0, targetY);
                        updateProgressIndicators();
                        persistCurrentProgress();
                    });
                });
            }, "kiss-epub-ch").start();
        }

        private void turnPage(boolean forward) {
            int viewH = scrollView.getHeight();
            if (viewH <= 0) return;
            int step = Math.round(viewH * 0.88f);
            int curY = scrollView.getScrollY();
            int maxY = getMaxScrollY();

            if (forward) {
                if (curY >= maxY - dp(8)) {
                    if (book != null && currentChapter + 1 < book.chapters.size()) {
                        loadChapter(currentChapter + 1, 0f);
                    } else {
                        Toast.makeText(context, R.string.epub_end_of_book, Toast.LENGTH_SHORT).show();
                    }
                } else {
                    scrollView.smoothScrollTo(0, Math.min(maxY, curY + step));
                }
            } else {
                if (curY <= dp(8)) {
                    if (book != null && currentChapter > 0) {
                        loadChapter(currentChapter - 1, 0.95f);
                    }
                } else {
                    scrollView.smoothScrollTo(0, Math.max(0, curY - step));
                }
            }
        }

        private void toggleHud() {
            hudVisible = !hudVisible;
            topHud.setVisibility(hudVisible ? View.VISIBLE : View.GONE);
            bottomHud.setVisibility(hudVisible ? View.VISIBLE : View.GONE);
            applyImmersiveBars(!hudVisible);
        }

        private void applyImmersiveBars(boolean hideBars) {
            Window w = dialog.getWindow();
            if (w == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowInsetsController ctrl = w.getInsetsController();
                if (ctrl != null) {
                    if (hideBars) {
                        ctrl.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                        ctrl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    } else {
                        ctrl.show(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                    }
                }
            } else {
                int flags = hideBars
                        ? (View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY)
                        : View.SYSTEM_UI_FLAG_VISIBLE;
                w.getDecorView().setSystemUiVisibility(flags);
            }
        }

        private void applyThemeAndTypography() {
            String theme = prefs.getString(EpubReadingStore.PREF_THEME, "oled");
            int bg;
            int fg;
            int muted;
            switch (theme == null ? "oled" : theme) {
                case "sepia":
                    bg = 0xFFF4ECD8;
                    fg = 0xFF3A2E22;
                    muted = 0x883A2E22;
                    break;
                case "paper":
                    bg = 0xFFFAF9F6;
                    fg = 0xFF1C1C1E;
                    muted = 0x801C1C1E;
                    break;
                case "slate":
                    bg = 0xFF161B22;
                    fg = 0xFFE2E6EC;
                    muted = 0x8CE2E6EC;
                    break;
                case "oled":
                default:
                    bg = 0xFF000000;
                    fg = 0xFFD6D2C8;
                    muted = 0x80D6D2C8;
                    break;
            }
            root.setBackgroundColor(bg);
            contentView.setTextColor(fg);
            chapterTitleView.setTextColor(muted);

            int sizeSp = prefs.getInt(EpubReadingStore.PREF_FONT_SIZE, 18);
            contentView.setTextSize(sizeSp);

            String face = prefs.getString(EpubReadingStore.PREF_FONT_FACE, "serif");
            Typeface tf = "sans".equals(face) ? Typeface.SANS_SERIF
                    : ("mono".equals(face) ? Typeface.MONOSPACE : Typeface.SERIF);
            contentView.setTypeface(tf);

            float lineMult = prefs.getFloat(EpubReadingStore.PREF_LINE_MULT, 1.55f);
            contentView.setLineSpacing(0f, lineMult);
        }

        private void addBookmarkAtCurrentPosition() {
            if (book == null) return;
            float frac = getCurrentScrollFraction();
            String chTitle = book.chapters.get(currentChapter).title;
            String snippet = extractVisibleSnippet();
            EpubReadingStore.Bookmark bm = new EpubReadingStore.Bookmark(
                    UUID.randomUUID().toString(),
                    epubFile.getAbsolutePath(),
                    book.title,
                    currentChapter,
                    chTitle,
                    frac,
                    snippet,
                    System.currentTimeMillis()
            );
            EpubReadingStore.addBookmark(context, bm);
            int pct = computeOverallPercent(frac);
            Toast.makeText(context, context.getString(R.string.epub_bookmarked_toast, currentChapter + 1, pct),
                    Toast.LENGTH_SHORT).show();
        }

        @NonNull
        private String extractVisibleSnippet() {
            CharSequence text = contentView.getText();
            if (text == null || text.length() == 0) return "";
            Layout layout = contentView.getLayout();
            int startOffset = 0;
            if (layout != null) {
                int y = Math.max(0, scrollView.getScrollY() - contentView.getTop());
                int line = layout.getLineForVertical(y);
                startOffset = layout.getLineStart(line);
            }
            int end = Math.min(text.length(), startOffset + 90);
            String s = text.subSequence(startOffset, end).toString().replace('\n', ' ').trim();
            return s.length() > 78 ? (s.substring(0, 78) + "…") : s;
        }

        private void showTocAndBookmarksDialog() {
            if (book == null) return;
            List<EpubReadingStore.Bookmark> bookmarks = EpubReadingStore.getBookmarksForBook(
                    context, epubFile.getAbsolutePath());

            String[] choices = new String[]{
                    context.getString(R.string.epub_toc_chapters, book.chapters.size()),
                    context.getString(R.string.epub_toc_bookmarks, bookmarks.size())
            };
            new MaterialAlertDialogBuilder(context)
                    .setTitle(book.title)
                    .setItems(choices, (d, which) -> {
                        if (which == 0) {
                            showChapterPicker();
                        } else {
                            showBookmarkPicker(bookmarks);
                        }
                    })
                    .show();
        }

        private void showChapterPicker() {
            if (book == null) return;
            String[] labels = new String[book.chapters.size()];
            for (int i = 0; i < book.chapters.size(); i++) {
                String prefix = (i == currentChapter) ? "▶ " : "";
                labels[i] = prefix + (i + 1) + ". " + book.chapters.get(i).title;
            }
            new MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.epub_toc_title)
                    .setItems(labels, (d, which) -> loadChapter(which, 0f))
                    .show();
        }

        private void showBookmarkPicker(@NonNull List<EpubReadingStore.Bookmark> bookmarks) {
            if (bookmarks.isEmpty()) {
                Toast.makeText(context, R.string.epub_no_bookmarks, Toast.LENGTH_SHORT).show();
                return;
            }
            String[] labels = new String[bookmarks.size()];
            for (int i = 0; i < bookmarks.size(); i++) {
                EpubReadingStore.Bookmark b = bookmarks.get(i);
                labels[i] = "Ch " + (b.chapterIndex + 1) + " · " + (b.snippet.isEmpty() ? b.chapterTitle : b.snippet);
            }
            new MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.epub_bookmarks_title)
                    .setItems(labels, (d, which) -> {
                        EpubReadingStore.Bookmark b = bookmarks.get(which);
                        loadChapter(b.chapterIndex, b.scrollFraction);
                    })
                    .setNeutralButton(R.string.epub_clear_bookmarks, (d, w) -> {
                        for (EpubReadingStore.Bookmark b : bookmarks) {
                            EpubReadingStore.removeBookmark(context, b.id);
                        }
                        Toast.makeText(context, R.string.epub_bookmarks_cleared, Toast.LENGTH_SHORT).show();
                    })
                    .show();
        }

        private void showTypographyDialog() {
            String[] options = new String[]{
                    "Theme: OLED Night",
                    "Theme: Warm Sepia",
                    "Theme: Crisp Paper",
                    "Theme: Midnight Slate",
                    "Font Size: Larger (A+)",
                    "Font Size: Smaller (A-)",
                    "Typeface: Serif",
                    "Typeface: Sans",
                    "Typeface: Mono",
                    "Spacing: Compact (1.35×)",
                    "Spacing: Comfortable (1.55×)",
                    "Spacing: Airy (1.80×)"
            };
            new MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.epub_typography_title)
                    .setItems(options, (d, which) -> {
                        SharedPreferences.Editor ed = prefs.edit();
                        int curSize = prefs.getInt(EpubReadingStore.PREF_FONT_SIZE, 18);
                        switch (which) {
                            case 0: ed.putString(EpubReadingStore.PREF_THEME, "oled"); break;
                            case 1: ed.putString(EpubReadingStore.PREF_THEME, "sepia"); break;
                            case 2: ed.putString(EpubReadingStore.PREF_THEME, "paper"); break;
                            case 3: ed.putString(EpubReadingStore.PREF_THEME, "slate"); break;
                            case 4: ed.putInt(EpubReadingStore.PREF_FONT_SIZE, Math.min(28, curSize + 2)); break;
                            case 5: ed.putInt(EpubReadingStore.PREF_FONT_SIZE, Math.max(14, curSize - 2)); break;
                            case 6: ed.putString(EpubReadingStore.PREF_FONT_FACE, "serif"); break;
                            case 7: ed.putString(EpubReadingStore.PREF_FONT_FACE, "sans"); break;
                            case 8: ed.putString(EpubReadingStore.PREF_FONT_FACE, "mono"); break;
                            case 9: ed.putFloat(EpubReadingStore.PREF_LINE_MULT, 1.35f); break;
                            case 10: ed.putFloat(EpubReadingStore.PREF_LINE_MULT, 1.55f); break;
                            case 11: ed.putFloat(EpubReadingStore.PREF_LINE_MULT, 1.80f); break;
                        }
                        ed.apply();
                        applyThemeAndTypography();
                    })
                    .show();
        }

        private int getMaxScrollY() {
            View child = scrollView.getChildAt(0);
            if (child == null) return 0;
            return Math.max(0, child.getHeight() - scrollView.getHeight());
        }

        private float getCurrentScrollFraction() {
            int maxY = getMaxScrollY();
            if (maxY <= 0) return 0f;
            return Math.max(0f, Math.min(1f, (float) scrollView.getScrollY() / maxY));
        }

        private int computeOverallPercent(float scrollFrac) {
            if (book == null || book.chapters.isEmpty()) return 0;
            float overall = (currentChapter + scrollFrac) / book.chapters.size();
            return Math.max(1, Math.min(100, Math.round(overall * 100f)));
        }

        private void updateProgressIndicators() {
            if (book == null) return;
            float frac = getCurrentScrollFraction();
            int pct = computeOverallPercent(frac);
            progressLabel.setText(String.format(Locale.US, "Ch %d / %d · %d%%",
                    currentChapter + 1, book.chapters.size(), pct));
            int rootW = root.getWidth();
            if (rootW > 0) {
                ViewGroup.LayoutParams lp = progressHairlineFill.getLayoutParams();
                lp.width = Math.round(rootW * (pct / 100f));
                progressHairlineFill.setLayoutParams(lp);
            }
        }

        private void persistCurrentProgress() {
            if (book == null) return;
            EpubReadingStore.saveProgress(context, new EpubReadingStore.Progress(
                    epubFile.getAbsolutePath(),
                    book.title,
                    currentChapter,
                    book.chapters.size(),
                    getCurrentScrollFraction(),
                    System.currentTimeMillis()
            ));
        }

        private ImageView makeHudIcon(int iconRes, @NonNull String tooltip, @NonNull Runnable action) {
            ImageView btn = new ImageView(context);
            btn.setImageResource(iconRes);
            btn.setColorFilter(0xF0FFFFFF);
            btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            TooltipCompat.setTooltipText(btn, tooltip);
            int sz = dp(38);
            int pad = dp(9);
            btn.setPadding(pad, pad, pad, pad);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
            lp.setMarginStart(dp(4));
            btn.setLayoutParams(lp);
            btn.setOnClickListener(v -> action.run());
            return btn;
        }

        private TextView makeNavChip(@NonNull String label, @NonNull Runnable action) {
            TextView tv = new TextView(context);
            tv.setText(label);
            tv.setTextColor(0xF0FFFFFF);
            tv.setTextSize(15f);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(16), dp(6), dp(16), dp(6));
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(14));
            bg.setColor(0x22FFFFFF);
            tv.setBackground(bg);
            tv.setOnClickListener(v -> action.run());
            return tv;
        }

        private int dp(int value) {
            return Math.round(value * context.getResources().getDisplayMetrics().density);
        }
    }
}
