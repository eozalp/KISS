package fr.neamar.kiss.ui;

import android.app.Dialog;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.pdf.PdfRenderer;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.ColorUtils;
import androidx.preference.PreferenceManager;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import fr.neamar.kiss.R;
import fr.neamar.kiss.UIColors;
import fr.neamar.kiss.command.FileBeamServer;
import fr.neamar.kiss.command.NotesStore;
import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.Log;

/**
 * Sculpted Frosted-Glass Bottom Sheet for Zero-Wall Lazy Quick Look.
 * Lazily streams Videos, Audio, PDFs, Images, Chunked Text/Code, ZIPs, APKs,
 * and in-place text micro-expands (.n, .i, .v) with a thumb-reachable horizontal pill dock.
 */
public final class QuickLookSheet {
    public static final String PREF_PREVIEW_POSITION = "mindful-preview-position";
    private static final String TAG = "QuickLookSheet";
    private static final int TEXT_CHUNK_BYTES = 8 * 1024;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final Set<String> TEXT_EXTENSIONS = new HashSet<>(Arrays.asList(
            "txt", "md", "markdown", "json", "xml", "csv", "log", "yml", "yaml",
            "ini", "conf", "cfg", "properties", "html", "css", "js", "ts",
            "java", "kt", "py", "sh", "c", "cpp", "h", "rs", "go", "sql", "gradle"
    ));

    private QuickLookSheet() {
    }

    public static final class GlassSheet {
        public final Dialog dialog;
        public final ViewGroup root;
        public final TextView titleView;
        public final TextView subtitleView;
        public final FrameLayout body;
        public final LinearLayout actions;
        private final View handleView;
        private final View headerView;
        private final View windowBar;
        private final TextView minimizeBtn;
        private final TextView fullscreenBtn;
        private final Context context;
        private final SharedPreferences prefs;
        private boolean isFullscreen = false;
        private boolean immersiveChromeHidden = false;
        @Nullable
        private View scalableContentView;
        @Nullable
        private View extraChromeView;
        private int compactContentHeightPx;
        private boolean liveMinimizeEnabled = false;

        private GlassSheet(@NonNull Context context, @NonNull String title, @NonNull String subtitle) {
            this.context = context;
            this.prefs = PreferenceManager.getDefaultSharedPreferences(context);
            this.dialog = new Dialog(context);
            dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

            ViewGroup wrapper = (ViewGroup) LayoutInflater.from(context).inflate(R.layout.sheet_quick_look, null, false);
            this.root = wrapper;
            this.handleView = wrapper.findViewById(R.id.quickLookHandle);
            this.headerView = wrapper.findViewById(R.id.quickLookHeader);
            this.titleView = wrapper.findViewById(R.id.quickLookTitle);
            this.subtitleView = wrapper.findViewById(R.id.quickLookSubtitle);
            this.body = wrapper.findViewById(R.id.quickLookBody);
            this.actions = wrapper.findViewById(R.id.quickLookActions);
            this.windowBar = wrapper.findViewById(R.id.quickLookWindowBar);
            this.minimizeBtn = wrapper.findViewById(R.id.quickLookMinimize);
            this.fullscreenBtn = wrapper.findViewById(R.id.quickLookFullscreen);
            View closeBtn = wrapper.findViewById(R.id.quickLookClose);

            titleView.setText(title);
            if (subtitle.isEmpty()) {
                subtitleView.setVisibility(View.GONE);
            } else {
                subtitleView.setText(subtitle);
            }
            closeBtn.setOnClickListener(v -> dialog.dismiss());
            KineticMotion.attachPressCompression(closeBtn, prefs);
            KineticMotion.attachPressCompression(minimizeBtn, prefs);
            KineticMotion.attachPressCompression(fullscreenBtn, prefs);

            minimizeBtn.setVisibility(View.GONE);
            fullscreenBtn.setVisibility(View.GONE);

            fullscreenBtn.setOnClickListener(v -> toggleFullscreen());
            minimizeBtn.setOnClickListener(v -> {
                if (liveMinimizeEnabled && context instanceof fr.neamar.kiss.MainActivity) {
                    // Keep dialog + MediaPlayer/PdfRenderer alive in background; restore instantly on tap!
                    dialog.hide();
                    ((fr.neamar.kiss.MainActivity) context).showMinimizedPreview(
                            titleView.getText().toString(),
                            this::show,
                            dialog::dismiss);
                }
            });

            dialog.setContentView(wrapper);
            dialog.setCanceledOnTouchOutside(true);

            boolean topAnchor = "top".equals(prefs.getString(PREF_PREVIEW_POSITION, "bottom"));
            if (topAnchor) {
                ViewGroup.LayoutParams rlp = wrapper.getLayoutParams();
                if (rlp instanceof ViewGroup.MarginLayoutParams) {
                    ((ViewGroup.MarginLayoutParams) rlp).topMargin = dp(context, 42);
                }
            }

            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.setGravity(topAnchor ? Gravity.TOP : Gravity.BOTTOM);
                window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
                window.setDimAmount(0.55f);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                    window.setBackgroundBlurRadius(36);
                }
            }
        }

        public void enableFullscreen(@NonNull View targetView, int compactHeightPx) {
            enableFullscreen(targetView, compactHeightPx, null);
        }

        public void enableFullscreen(@NonNull View targetView, int compactHeightPx, @Nullable View extraChrome) {
            this.scalableContentView = targetView;
            this.compactContentHeightPx = compactHeightPx;
            this.extraChromeView = extraChrome;
            this.fullscreenBtn.setVisibility(View.VISIBLE);
        }

        public void enableLiveMinimize() {
            if (context instanceof fr.neamar.kiss.MainActivity) {
                this.liveMinimizeEnabled = true;
                this.minimizeBtn.setVisibility(View.VISIBLE);
            }
        }

        /**
         * Single-tap in True Fullscreen toggles all chrome off/on so you get a pure button-free view.
         */
        public void onStageSingleTap() {
            if (!isFullscreen) {
                return;
            }
            immersiveChromeHidden = !immersiveChromeHidden;
            applyFullscreenChromeState();
        }

        private void toggleFullscreen() {
            if (scalableContentView == null) {
                return;
            }
            isFullscreen = !isFullscreen;
            immersiveChromeHidden = isFullscreen; // Entering fullscreen hides all buttons immediately!
            applyFullscreenChromeState();
        }

        private void applyFullscreenChromeState() {
            if (scalableContentView == null) {
                return;
            }
            KineticMotion.beginGlassMorph(root, prefs);
            int chromeVis = (isFullscreen && immersiveChromeHidden) ? View.GONE : View.VISIBLE;
            if (handleView != null) handleView.setVisibility(chromeVis);
            if (headerView != null) headerView.setVisibility(chromeVis);
            actions.setVisibility(chromeVis);
            if (windowBar != null) windowBar.setVisibility(chromeVis);
            if (extraChromeView != null) extraChromeView.setVisibility(chromeVis);

            android.graphics.Rect visibleFrame = new android.graphics.Rect();
            root.getWindowVisibleDisplayFrame(visibleFrame);
            int usableH = visibleFrame.height() > 0
                    ? visibleFrame.height()
                    : context.getResources().getDisplayMetrics().heightPixels;
            ViewGroup.LayoutParams lp = scalableContentView.getLayoutParams();
            if (lp != null) {
                if (isFullscreen && immersiveChromeHidden) {
                    lp.height = Math.round(usableH * 0.88f);
                } else if (isFullscreen) {
                    lp.height = Math.round(usableH * 0.50f);
                } else {
                    lp.height = compactContentHeightPx;
                }
                scalableContentView.setLayoutParams(lp);
            }

            int padH = (isFullscreen && immersiveChromeHidden) ? dp(context, 4) : dp(context, 18);
            int padTop = (isFullscreen && immersiveChromeHidden) ? dp(context, 4) : dp(context, 12);
            int padBottom = (isFullscreen && immersiveChromeHidden) ? dp(context, 4) : dp(context, 20);
            root.setPadding(padH, padTop, padH, padBottom);

            fullscreenBtn.setText(isFullscreen
                    ? R.string.files_peek_exit_fullscreen : R.string.files_peek_fullscreen);
        }

        public void addActionPill(@NonNull String label, boolean primary, @NonNull Runnable onClick) {
            TextView pill = new TextView(context);
            pill.setText(label);
            pill.setGravity(Gravity.CENTER);
            pill.setSingleLine(true);
            pill.setTextSize(13f);
            pill.setTypeface(Typeface.DEFAULT_BOLD);
            int padH = dp(context, 12);
            int padV = dp(context, 10);
            pill.setPadding(padH, padV, padH, padV);

            if (primary) {
                int accent = UIColors.getPrimaryColor(context);
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.RECTANGLE);
                bg.setColor(ColorUtils.setAlphaComponent(accent, 52));
                bg.setStroke(dp(context, 1), ColorUtils.setAlphaComponent(accent, 130));
                bg.setCornerRadius(dp(context, 20));
                pill.setBackground(bg);
                pill.setTextColor(0xF5FFFFFF);
            } else {
                pill.setBackgroundResource(R.drawable.bg_glass_action_pill);
                pill.setTextColor(0xE0FFFFFF);
            }

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (actions.getChildCount() > 0) {
                lp.setMarginStart(dp(context, 8));
            }
            pill.setLayoutParams(lp);
            KineticMotion.attachPressCompression(pill, prefs);
            pill.setOnClickListener(v -> onClick.run());
            actions.addView(pill);
        }

        public void show() {
            dialog.show();
            long dur = KineticMotion.duration(context, prefs, 170L);
            if (dur > 0L) {
                // Distractionless in-place unfold: zero off-screen flying, pure soft settle
                root.setAlpha(0f);
                root.setScaleX(0.985f);
                root.setScaleY(0.985f);
                root.animate()
                        .alpha(1f)
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(dur)
                        .setInterpolator(KineticMotion.MORPH_EASE)
                        .start();
            }
        }
    }

    @NonNull
    public static GlassSheet createSheet(@NonNull Context context, @NonNull String title, @NonNull String subtitle) {
        return new GlassSheet(context, title, subtitle);
    }

    /**
     * In-place micro-expand for long Notifications (.n), Quick Notes (.i), and Clipboard (.v).
     */
    public static void showTextPeek(
            @NonNull Context context,
            @NonNull String title,
            @NonNull String bodyText,
            @Nullable Runnable onShare) {
        GlassSheet sheet = new GlassSheet(context, title, "");

        ScrollView scroll = new ScrollView(context);
        scroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 250)));
        scroll.setBackground(makeStageBg(context));
        int pad = dp(context, 14);
        scroll.setPadding(pad, pad, pad, pad);

        TextView text = new TextView(context);
        text.setText(bodyText);
        text.setTextColor(0xE8FFFFFF);
        text.setTextSize(14f);
        text.setLineSpacing(dp(context, 3), 1f);
        text.setTextIsSelectable(true);
        scroll.addView(text);
        sheet.body.addView(scroll);
        sheet.enableLiveMinimize();

        sheet.addActionPill(context.getString(R.string.files_peek_copy), true, () -> {
            ClipboardUtils.setClipboard(context, bodyText);
            Toast.makeText(context, R.string.files_peek_copied, Toast.LENGTH_SHORT).show();
            sheet.dialog.dismiss();
        });
        sheet.addActionPill(context.getString(R.string.files_peek_pin), false, () -> {
            String firstLine = bodyText.split("\\r?\\n")[0].trim();
            if (firstLine.length() > 72) {
                firstLine = firstLine.substring(0, 72) + "…";
            }
            ZenGlanceController.setPinnedThought(
                    PreferenceManager.getDefaultSharedPreferences(context), firstLine);
            Toast.makeText(context, R.string.mindful_pin_saved, Toast.LENGTH_SHORT).show();
            sheet.dialog.dismiss();
        });
        if (onShare != null) {
            sheet.addActionPill(context.getString(R.string.files_menu_share), false, () -> {
                sheet.dialog.dismiss();
                onShare.run();
            });
        }
        sheet.show();
    }

    /**
     * Full Lazy Glass Quick Look for any local file.
     */
    public static void showFilePeek(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        if (!file.exists() || !file.isFile()) {
            Toast.makeText(context, R.string.files_not_found, Toast.LENGTH_SHORT).show();
            return;
        }
        String ext = FilesProvider.getExtension(file.getName());
        if ("pdf".equals(ext)) {
            showPdfStream(context, file, mimeType, onOpen, onShare);
        } else if (mimeType.startsWith("video/") || ext.equals("mp4") || ext.equals("mkv") || ext.equals("webm")) {
            showVideoStream(context, file, mimeType, onOpen, onShare);
        } else if (mimeType.startsWith("audio/") || ext.equals("mp3") || ext.equals("m4a") || ext.equals("ogg") || ext.equals("wav") || ext.equals("flac") || ext.equals("opus")) {
            showAudioStream(context, file, mimeType, onOpen, onShare);
        } else if (mimeType.startsWith("image/") || ext.equals("jpg") || ext.equals("jpeg") || ext.equals("png") || ext.equals("webp") || ext.equals("gif") || ext.equals("heic")) {
            showImagePeek(context, file, mimeType, onOpen, onShare);
        } else if ("zip".equals(ext)) {
            showZipPeek(context, file, mimeType, onOpen, onShare);
        } else if ("apk".equals(ext)) {
            showApkPeek(context, file, mimeType, onOpen, onShare);
        } else if (TEXT_EXTENSIONS.contains(ext) || mimeType.startsWith("text/")) {
            showChunkedTextStream(context, file, mimeType, ext, onOpen, onShare);
        } else {
            showGenericPeek(context, file, mimeType, onOpen, onShare);
        }
    }

    private static void showPdfStream(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        GlassSheet sheet = new GlassSheet(context, file.getName(), FilesProvider.formatFileSize(file.length()) + " • PDF");

        LinearLayout stage = new LinearLayout(context);
        stage.setOrientation(LinearLayout.VERTICAL);

        int compactH = dp(context, 320);
        ZoomableImageView pageView = new ZoomableImageView(context);
        pageView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, compactH));
        pageView.setBackgroundColor(0xFFF6F6F4);
        clipRounded(pageView, dp(context, 18));
        stage.addView(pageView);
        pageView.setOnSingleTapListener(sheet::onStageSingleTap);
        sheet.enableLiveMinimize();

        LinearLayout nav = new LinearLayout(context);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER);
        nav.setPadding(0, dp(context, 10), 0, 0);

        TextView prevBtn = makeMiniControlPill(context, "←");
        TextView pageLabel = new TextView(context);
        pageLabel.setPadding(dp(context, 18), 0, dp(context, 18), 0);
        pageLabel.setTextColor(0xCCFFFFFF);
        pageLabel.setTextSize(13f);
        pageLabel.setText(R.string.files_peek_loading);
        TextView nextBtn = makeMiniControlPill(context, "→");
        nav.addView(prevBtn);
        nav.addView(pageLabel);
        nav.addView(nextBtn);
        stage.addView(nav);
        sheet.enableFullscreen(pageView, compactH, nav);
        sheet.body.addView(stage);
        sheet.enableLiveMinimize();

        addStandardFileActions(sheet, context, file, mimeType, onOpen, onShare);

        final PdfRenderer[] rendererHolder = new PdfRenderer[1];
        final ParcelFileDescriptor[] pfdHolder = new ParcelFileDescriptor[1];
        final Bitmap[] bitmapHolder = new Bitmap[1];
        final int[] currentPage = new int[]{0};
        final boolean[] closed = new boolean[]{false};

        Runnable renderPage = () -> WORKER.execute(() -> {
            if (closed[0] || rendererHolder[0] == null) return;
            try {
                PdfRenderer r = rendererHolder[0];
                int count = r.getPageCount();
                int idx = Math.max(0, Math.min(currentPage[0], count - 1));
                currentPage[0] = idx;
                try (PdfRenderer.Page page = r.openPage(idx)) {
                    int targetW = Math.min(1080, Math.max(480, context.getResources().getDisplayMetrics().widthPixels - dp(context, 64)));
                    int targetH = Math.max(1, Math.round(targetW * ((float) page.getHeight() / Math.max(1, page.getWidth()))));
                    Bitmap bmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
                    bmp.eraseColor(0xFFFFFFFF);
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    MAIN.post(() -> {
                        if (closed[0]) {
                            bmp.recycle();
                            return;
                        }
                        Bitmap old = bitmapHolder[0];
                        bitmapHolder[0] = bmp;
                        pageView.setImageBitmap(bmp);
                        if (old != null && !old.isRecycled()) old.recycle();
                        pageLabel.setText(String.format(Locale.US, "%d / %d", idx + 1, count));
                        prevBtn.setAlpha(idx > 0 ? 1f : 0.35f);
                        nextBtn.setAlpha(idx < count - 1 ? 1f : 0.35f);
                    });
                }
            } catch (Exception e) {
                Log.w(TAG, "Unable to render PDF page", e);
            }
        });

        Runnable goPrev = () -> {
            if (currentPage[0] > 0) {
                currentPage[0]--;
                pageView.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                renderPage.run();
            }
        };
        Runnable goNext = () -> {
            if (rendererHolder[0] != null && currentPage[0] < rendererHolder[0].getPageCount() - 1) {
                currentPage[0]++;
                pageView.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK);
                renderPage.run();
            }
        };
        prevBtn.setOnClickListener(v -> goPrev.run());
        nextBtn.setOnClickListener(v -> goNext.run());
        pageView.setOnSwipePageListeners(goNext, goPrev);

        sheet.dialog.setOnDismissListener(d -> {
            closed[0] = true;
            WORKER.execute(() -> {
                if (rendererHolder[0] != null) {
                    try { rendererHolder[0].close(); } catch (Exception ignored) {}
                }
                if (pfdHolder[0] != null) {
                    try { pfdHolder[0].close(); } catch (IOException ignored) {}
                }
                if (bitmapHolder[0] != null && !bitmapHolder[0].isRecycled()) bitmapHolder[0].recycle();
            });
        });
        sheet.show();

        WORKER.execute(() -> {
            try {
                pfdHolder[0] = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
                rendererHolder[0] = new PdfRenderer(pfdHolder[0]);
                renderPage.run();
            } catch (Exception e) {
                MAIN.post(() -> pageLabel.setText(R.string.files_peek_unsupported));
            }
        });
    }

    private static void showVideoStream(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        GlassSheet sheet = new GlassSheet(context, file.getName(), FilesProvider.formatFileSize(file.length()) + " • Video");

        LinearLayout stage = new LinearLayout(context);
        stage.setOrientation(LinearLayout.VERTICAL);

        int compactH = dp(context, 240);
        TextureView textureView = new TextureView(context);
        textureView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, compactH));
        clipRounded(textureView, dp(context, 18));
        stage.addView(textureView);
        sheet.enableLiveMinimize();

        LinearLayout mediaControlsWrap = new LinearLayout(context);
        mediaControlsWrap.setOrientation(LinearLayout.VERTICAL);

        SeekBar scrubber = new SeekBar(context);
        scrubber.setPadding(0, dp(context, 10), 0, dp(context, 4));
        mediaControlsWrap.addView(scrubber);

        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);

        TextView playPause = makeMiniControlPill(context, "❚❚");
        TextView muteBtn = makeMiniControlPill(context, "🔊");
        LinearLayout.LayoutParams muteLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        muteLp.setMarginStart(dp(context, 8));
        muteBtn.setLayoutParams(muteLp);
        TextView timeView = new TextView(context);
        timeView.setText("00:00");
        timeView.setTextColor(0xB3FFFFFF);
        timeView.setTextSize(12f);
        timeView.setPadding(dp(context, 12), 0, 0, 0);
        controls.addView(playPause);
        controls.addView(muteBtn);
        controls.addView(timeView);
        mediaControlsWrap.addView(controls);
        stage.addView(mediaControlsWrap);
        sheet.enableFullscreen(textureView, compactH, mediaControlsWrap);
        sheet.body.addView(stage);
        sheet.enableLiveMinimize();

        addStandardFileActions(sheet, context, file, mimeType, onOpen, onShare);

        final MediaPlayer[] playerHolder = new MediaPlayer[1];
        final Surface[] surfaceHolder = new Surface[1];
        final boolean[] muted = new boolean[]{false};
        final boolean[] dismissed = new boolean[]{false};

        final Runnable[] progressTicker = new Runnable[1];
        progressTicker[0] = () -> {
            if (dismissed[0] || playerHolder[0] == null) return;
            try {
                MediaPlayer mp = playerHolder[0];
                if (mp.isPlaying()) {
                    int pos = mp.getCurrentPosition();
                    int dur = Math.max(1, mp.getDuration());
                    scrubber.setMax(dur);
                    scrubber.setProgress(pos);
                    timeView.setText(formatDuration(pos) + " / " + formatDuration(dur));
                }
            } catch (IllegalStateException ignored) {}
            MAIN.postDelayed(progressTicker[0], 350L);
        };

        textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(@NonNull SurfaceTexture st, int w, int h) {
                if (dismissed[0]) return;
                Surface surface = new Surface(st);
                surfaceHolder[0] = surface;
                // Re-attach seamlessly if already playing in background while minimized!
                if (playerHolder[0] != null) {
                    try {
                        playerHolder[0].setSurface(surface);
                    } catch (IllegalStateException ignored) {}
                    return;
                }
                try {
                    MediaPlayer mp = new MediaPlayer();
                    playerHolder[0] = mp;
                    mp.setDataSource(file.getAbsolutePath());
                    mp.setSurface(surface);
                    mp.setLooping(true);
                    mp.setOnPreparedListener(ready -> {
                        if (dismissed[0]) {
                            ready.release();
                            return;
                        }
                        applyVideoAspectFit(textureView, ready.getVideoWidth(), ready.getVideoHeight());
                        scrubber.setMax(Math.max(1, ready.getDuration()));
                        ready.start();
                        MAIN.post(progressTicker[0]);
                    });
                    mp.prepareAsync();
                } catch (Exception e) {
                    Log.w(TAG, "Unable to stream video", e);
                }
            }

            @Override
            public void onSurfaceTextureSizeChanged(@NonNull SurfaceTexture st, int w, int h) {
                if (playerHolder[0] != null) {
                    try {
                        applyVideoAspectFit(textureView, playerHolder[0].getVideoWidth(), playerHolder[0].getVideoHeight());
                    } catch (IllegalStateException ignored) {}
                }
            }
            @Override
            public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture st) {
                // Detach surface cleanly so audio continues smoothly in background while minimized
                if (playerHolder[0] != null && !dismissed[0]) {
                    try {
                        playerHolder[0].setSurface(null);
                    } catch (IllegalStateException ignored) {}
                }
                if (surfaceHolder[0] != null) {
                    surfaceHolder[0].release();
                    surfaceHolder[0] = null;
                }
                return true;
            }
            @Override public void onSurfaceTextureUpdated(@NonNull SurfaceTexture st) {}
        });

        View.OnClickListener togglePlay = v -> {
            MediaPlayer mp = playerHolder[0];
            if (mp == null) return;
            try {
                if (mp.isPlaying()) {
                    mp.pause();
                    playPause.setText("▶");
                } else {
                    mp.start();
                    playPause.setText("❚❚");
                }
            } catch (IllegalStateException ignored) {}
        };
        textureView.setOnClickListener(v -> {
            if (sheet.isFullscreen) {
                sheet.onStageSingleTap();
            } else {
                togglePlay.onClick(v);
            }
        });
        playPause.setOnClickListener(togglePlay);
        muteBtn.setOnClickListener(v -> {
            MediaPlayer mp = playerHolder[0];
            if (mp == null) return;
            muted[0] = !muted[0];
            float vol = muted[0] ? 0f : 1f;
            mp.setVolume(vol, vol);
            muteBtn.setText(muted[0] ? "🔇" : "🔊");
        });
        scrubber.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && playerHolder[0] != null) {
                    try { playerHolder[0].seekTo(progress); } catch (IllegalStateException ignored) {}
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });

        sheet.dialog.setOnDismissListener(d -> {
            dismissed[0] = true;
            MAIN.removeCallbacks(progressTicker[0]);
            if (playerHolder[0] != null) {
                try { playerHolder[0].stop(); } catch (IllegalStateException ignored) {}
                playerHolder[0].release();
                playerHolder[0] = null;
            }
            if (surfaceHolder[0] != null) {
                surfaceHolder[0].release();
                surfaceHolder[0] = null;
            }
        });
        sheet.show();
    }

    private static void showAudioStream(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        File parentDir = file.getParentFile();
        String folderName = parentDir != null ? parentDir.getName() : "/";
        GlassSheet sheet = new GlassSheet(context, file.getName(),
                FilesProvider.formatFileSize(file.length()) + " • " + folderName);

        LinearLayout stage = new LinearLayout(context);
        stage.setOrientation(LinearLayout.VERTICAL);
        stage.setBackground(makeStageBg(context));
        int pad = dp(context, 16);
        stage.setPadding(pad, pad, pad, pad);

        SeekBar scrubber = new SeekBar(context);
        stage.addView(scrubber);

        TextView timeView = new TextView(context);
        timeView.setGravity(Gravity.CENTER);
        timeView.setText("00:00");
        timeView.setTextColor(0xB3FFFFFF);
        timeView.setTextSize(12f);
        timeView.setPadding(0, dp(context, 4), 0, dp(context, 10));
        stage.addView(timeView);

        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        TextView back10 = makeMiniControlPill(context, "-10s");
        TextView playPause = makeMiniControlPill(context, "❚❚");
        LinearLayout.LayoutParams midLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        midLp.setMarginStart(dp(context, 12));
        midLp.setMarginEnd(dp(context, 12));
        playPause.setLayoutParams(midLp);
        TextView fwd10 = makeMiniControlPill(context, "+10s");
        controls.addView(back10);
        controls.addView(playPause);
        controls.addView(fwd10);
        stage.addView(controls);
        sheet.body.addView(stage);
        sheet.enableLiveMinimize();

        addStandardFileActions(sheet, context, file, mimeType, onOpen, onShare);

        final MediaPlayer[] playerHolder = new MediaPlayer[1];
        final boolean[] dismissed = new boolean[]{false};
        final Runnable[] ticker = new Runnable[1];
        ticker[0] = () -> {
            if (dismissed[0] || playerHolder[0] == null) return;
            try {
                MediaPlayer mp = playerHolder[0];
                int pos = mp.getCurrentPosition();
                int dur = Math.max(1, mp.getDuration());
                scrubber.setMax(dur);
                scrubber.setProgress(pos);
                timeView.setText(formatDuration(pos) + " / " + formatDuration(dur));
            } catch (IllegalStateException ignored) {}
            MAIN.postDelayed(ticker[0], 300L);
        };

        try {
            MediaPlayer mp = new MediaPlayer();
            playerHolder[0] = mp;
            mp.setDataSource(file.getAbsolutePath());
            mp.setOnPreparedListener(ready -> {
                if (dismissed[0]) { ready.release(); return; }
                scrubber.setMax(Math.max(1, ready.getDuration()));
                ready.start();
                MAIN.post(ticker[0]);
            });
            mp.setOnCompletionListener(done -> playPause.setText("▶"));
            mp.prepareAsync();
        } catch (Exception e) {
            Log.w(TAG, "Unable to stream audio", e);
        }

        playPause.setOnClickListener(v -> {
            MediaPlayer mp = playerHolder[0];
            if (mp == null) return;
            try {
                if (mp.isPlaying()) { mp.pause(); playPause.setText("▶"); }
                else { mp.start(); playPause.setText("❚❚"); }
            } catch (IllegalStateException ignored) {}
        });
        back10.setOnClickListener(v -> {
            MediaPlayer mp = playerHolder[0];
            if (mp != null) mp.seekTo(Math.max(0, mp.getCurrentPosition() - 10_000));
        });
        fwd10.setOnClickListener(v -> {
            MediaPlayer mp = playerHolder[0];
            if (mp != null) mp.seekTo(Math.min(mp.getDuration(), mp.getCurrentPosition() + 10_000));
        });
        scrubber.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser && playerHolder[0] != null) playerHolder[0].seekTo(p);
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override public void onStopTrackingTouch(SeekBar sb) {}
        });

        sheet.dialog.setOnDismissListener(d -> {
            dismissed[0] = true;
            MAIN.removeCallbacks(ticker[0]);
            if (playerHolder[0] != null) {
                try { playerHolder[0].stop(); } catch (IllegalStateException ignored) {}
                playerHolder[0].release();
                playerHolder[0] = null;
            }
        });
        sheet.show();
    }

    private static void showImagePeek(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        GlassSheet sheet = new GlassSheet(context, file.getName(), FilesProvider.formatFileSize(file.length()));

        FrameLayout stage = new FrameLayout(context);
        stage.setBackground(makeStageBg(context));
        int pad = dp(context, 8);
        stage.setPadding(pad, pad, pad, pad);

        int compactH = dp(context, 280);
        ZoomableImageView imgView = new ZoomableImageView(context);
        imgView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, compactH));
        clipRounded(imgView, dp(context, 14));
        stage.addView(imgView);
        sheet.body.addView(stage);
        imgView.setOnSingleTapListener(sheet::onStageSingleTap);
        sheet.enableFullscreen(imgView, compactH);
        sheet.enableLiveMinimize();

        final Bitmap[] bmpHolder = new Bitmap[1];
        final boolean[] closed = new boolean[]{false};

        sheet.addActionPill(context.getString(R.string.files_peek_open), true, () -> {
            sheet.dialog.dismiss();
            onOpen.run();
        });
        sheet.addActionPill(context.getString(R.string.files_menu_share), false, () -> {
            sheet.dialog.dismiss();
            onShare.run();
        });
        sheet.addActionPill(context.getString(R.string.files_peek_beam_short), false, () -> {
            sheet.dialog.dismiss();
            FileBeamServer.showBeamDialog(context, file, mimeType);
        });
        sheet.addActionPill(context.getString(R.string.files_peek_wallpaper_short), false, () -> WORKER.execute(() -> {
            try {
                Bitmap full = BitmapFactory.decodeFile(file.getAbsolutePath());
                if (full != null) {
                    WallpaperManager.getInstance(context).setBitmap(full);
                    full.recycle();
                    MAIN.post(() -> Toast.makeText(context, R.string.files_peek_wallpaper_set, Toast.LENGTH_SHORT).show());
                }
            } catch (Exception e) {
                MAIN.post(() -> Toast.makeText(context, R.string.files_peek_wallpaper_failed, Toast.LENGTH_SHORT).show());
            }
        }));

        sheet.dialog.setOnDismissListener(d -> {
            closed[0] = true;
            if (bmpHolder[0] != null && !bmpHolder[0].isRecycled()) {
                bmpHolder[0].recycle();
            }
        });
        sheet.show();

        WORKER.execute(() -> {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int maxDim = 1080;
            int sample = 1;
            while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            Bitmap decoded = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
            String dimText = bounds.outWidth + " × " + bounds.outHeight + " • " + FilesProvider.formatFileSize(file.length());
            MAIN.post(() -> {
                if (closed[0]) {
                    if (decoded != null) decoded.recycle();
                    return;
                }
                bmpHolder[0] = decoded;
                if (decoded != null) {
                    imgView.setAlpha(0f);
                    imgView.setImageBitmap(decoded);
                    imgView.animate().alpha(1f).setDuration(140).start();
                }
                sheet.subtitleView.setText(dimText);
            });
        });
    }

    private static void showChunkedTextStream(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull String ext,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        GlassSheet sheet = new GlassSheet(context, file.getName(),
                FilesProvider.formatFileSize(file.length()) + " • " + ext.toUpperCase(Locale.ROOT));

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);

        int compactH = dp(context, 270);
        ScrollView scroll = new ScrollView(context);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, compactH));
        scroll.setBackground(makeStageBg(context));
        int pad = dp(context, 14);
        scroll.setPadding(pad, pad, pad, pad);
        sheet.enableFullscreen(scroll, compactH);
        sheet.enableLiveMinimize();

        TextView textView = new TextView(context);
        textView.setTextColor(0xE8FFFFFF);
        textView.setTextSize(13f);
        textView.setLineSpacing(dp(context, 2), 1f);
        textView.setTextIsSelectable(true);
        if (!("txt".equals(ext) || "md".equals(ext) || "markdown".equals(ext))) {
            textView.setTypeface(Typeface.MONOSPACE);
        }
        textView.setText(R.string.files_peek_loading);
        scroll.addView(textView);
        container.addView(scroll);

        TextView moreBtn = makeMiniControlPill(context, context.getString(R.string.files_peek_load_more));
        LinearLayout.LayoutParams moreLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        moreLp.gravity = Gravity.CENTER_HORIZONTAL;
        moreLp.topMargin = dp(context, 10);
        moreBtn.setLayoutParams(moreLp);
        moreBtn.setVisibility(View.GONE);
        container.addView(moreBtn);
        sheet.body.addView(container);

        final long[] offset = new long[]{0L};
        final StringBuilder accumulated = new StringBuilder();

        Runnable loadChunk = () -> WORKER.execute(() -> {
            try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
                raf.seek(offset[0]);
                byte[] buf = new byte[TEXT_CHUNK_BYTES];
                int read = raf.read(buf);
                if (read > 0) {
                    offset[0] += read;
                    accumulated.append(new String(buf, 0, read, StandardCharsets.UTF_8));
                }
                boolean hasMore = offset[0] < file.length();
                String snapshot = accumulated.toString();
                MAIN.post(() -> {
                    textView.setText(snapshot);
                    moreBtn.setVisibility(hasMore ? View.VISIBLE : View.GONE);
                });
            } catch (Exception e) {
                MAIN.post(() -> textView.setText(R.string.files_peek_unsupported));
            }
        });

        moreBtn.setOnClickListener(v -> loadChunk.run());

        sheet.addActionPill(context.getString(R.string.files_peek_copy), true, () -> {
            ClipboardUtils.setClipboard(context, accumulated.toString());
            Toast.makeText(context, R.string.files_peek_copied, Toast.LENGTH_SHORT).show();
        });
        sheet.addActionPill(context.getString(R.string.files_peek_save_note), false, () -> {
            String snippet = accumulated.toString().trim();
            if (!snippet.isEmpty()) {
                NotesStore.appendNote(context, snippet.length() > 300 ? snippet.substring(0, 300) + "…" : snippet);
                Toast.makeText(context, R.string.notes_saved_toast, Toast.LENGTH_SHORT).show();
            }
        });
        sheet.addActionPill(context.getString(R.string.files_peek_open), false, () -> {
            sheet.dialog.dismiss();
            onOpen.run();
        });
        sheet.addActionPill(context.getString(R.string.files_peek_beam_short), false, () -> {
            sheet.dialog.dismiss();
            FileBeamServer.showBeamDialog(context, file, mimeType);
        });

        sheet.show();
        loadChunk.run();
    }

    private static void showZipPeek(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        GlassSheet sheet = new GlassSheet(context, file.getName(), FilesProvider.formatFileSize(file.length()) + " • ZIP");

        ScrollView scroll = new ScrollView(context);
        scroll.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 260)));
        scroll.setBackground(makeStageBg(context));
        int pad = dp(context, 14);
        scroll.setPadding(pad, pad, pad, pad);

        TextView list = new TextView(context);
        list.setTypeface(Typeface.MONOSPACE);
        list.setTextColor(0xE0FFFFFF);
        list.setTextSize(12f);
        list.setLineSpacing(dp(context, 2), 1f);
        list.setText(R.string.files_peek_loading);
        scroll.addView(list);
        sheet.body.addView(scroll);

        addStandardFileActions(sheet, context, file, mimeType, onOpen, onShare);
        sheet.show();

        WORKER.execute(() -> {
            StringBuilder sb = new StringBuilder();
            int count = 0;
            try (ZipFile zf = new ZipFile(file)) {
                Enumeration<? extends ZipEntry> entries = zf.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry e = entries.nextElement();
                    count++;
                    if (count <= 40) {
                        sb.append(e.isDirectory() ? "📁 " : "📄 ").append(e.getName());
                        if (!e.isDirectory() && e.getSize() >= 0) {
                            sb.append("  (").append(FilesProvider.formatFileSize(e.getSize())).append(")");
                        }
                        sb.append("\n");
                    }
                }
                if (count > 40) {
                    sb.append("\n… +").append(count - 40).append(" more entries");
                }
            } catch (Exception e) {
                sb.append(context.getString(R.string.files_peek_unsupported));
            }
            String result = sb.toString().trim();
            MAIN.post(() -> list.setText(result.isEmpty() ? "(Empty archive)" : result));
        });
    }

    private static void showApkPeek(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        GlassSheet sheet = new GlassSheet(context, file.getName(), FilesProvider.formatFileSize(file.length()) + " • APK");

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(makeStageBg(context));
        int pad = dp(context, 16);
        row.setPadding(pad, pad, pad, pad);

        ImageView icon = new ImageView(context);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(context, 52), dp(context, 52)));
        row.addView(icon);

        TextView info = new TextView(context);
        info.setPadding(dp(context, 14), 0, 0, 0);
        info.setTextColor(0xE8FFFFFF);
        info.setTextSize(14f);
        info.setLineSpacing(dp(context, 2), 1f);
        info.setText(FilesProvider.formatFileSize(file.length()));
        row.addView(info);
        sheet.body.addView(row);

        addStandardFileActions(sheet, context, file, mimeType, onOpen, onShare);
        sheet.show();

        WORKER.execute(() -> {
            PackageManager pm = context.getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(file.getAbsolutePath(), 0);
            if (pi != null && pi.applicationInfo != null) {
                pi.applicationInfo.sourceDir = file.getAbsolutePath();
                pi.applicationInfo.publicSourceDir = file.getAbsolutePath();
                CharSequence label = pi.applicationInfo.loadLabel(pm);
                Drawable drawable = pi.applicationInfo.loadIcon(pm);
                String summary = label + "\n" + pi.packageName + "\nv" + pi.versionName;
                MAIN.post(() -> {
                    icon.setImageDrawable(drawable);
                    info.setText(summary);
                });
            }
        });
    }

    private static void showGenericPeek(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        GlassSheet sheet = new GlassSheet(context, file.getName(),
                FilesProvider.formatFileSize(file.length()) + " • " + mimeType);

        TextView info = new TextView(context);
        info.setBackground(makeStageBg(context));
        int pad = dp(context, 16);
        info.setPadding(pad, pad, pad, pad);
        info.setTextColor(0xCCFFFFFF);
        info.setTextSize(13f);
        info.setText(file.getAbsolutePath());
        sheet.body.addView(info);

        addStandardFileActions(sheet, context, file, mimeType, onOpen, onShare);
        sheet.show();
    }

    private static void addStandardFileActions(
            @NonNull GlassSheet sheet,
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        sheet.addActionPill(context.getString(R.string.files_peek_open), true, () -> {
            sheet.dialog.dismiss();
            onOpen.run();
        });
        sheet.addActionPill(context.getString(R.string.files_menu_share), false, () -> {
            sheet.dialog.dismiss();
            onShare.run();
        });
        sheet.addActionPill(context.getString(R.string.files_peek_beam_short), false, () -> {
            sheet.dialog.dismiss();
            FileBeamServer.showBeamDialog(context, file, mimeType);
        });
    }

    @NonNull
    private static GradientDrawable makeStageBg(@NonNull Context context) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(0x4D000000);
        d.setStroke(dp(context, 1), 0x1AFFFFFF);
        d.setCornerRadius(dp(context, 18));
        return d;
    }

    @NonNull
    private static TextView makeMiniControlPill(@NonNull Context context, @NonNull String label) {
        TextView btn = new TextView(context);
        btn.setText(label);
        btn.setTextColor(0xF0FFFFFF);
        btn.setTextSize(13f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setBackgroundResource(R.drawable.bg_glass_action_pill);
        btn.setPadding(dp(context, 16), dp(context, 7), dp(context, 16), dp(context, 7));
        KineticMotion.attachPressCompression(btn, PreferenceManager.getDefaultSharedPreferences(context));
        return btn;
    }

    private static void applyVideoAspectFit(@NonNull TextureView tv, int videoW, int videoH) {
        int viewW = tv.getWidth();
        int viewH = tv.getHeight();
        if (videoW <= 0 || videoH <= 0 || viewW <= 0 || viewH <= 0) {
            return;
        }
        float videoAspect = (float) videoW / videoH;
        float viewAspect = (float) viewW / viewH;
        float scaleX = 1f;
        float scaleY = 1f;
        if (videoAspect > viewAspect) {
            scaleY = viewAspect / videoAspect;
        } else {
            scaleX = videoAspect / viewAspect;
        }
        android.graphics.Matrix matrix = new android.graphics.Matrix();
        matrix.setScale(scaleX, scaleY, viewW * 0.5f, viewH * 0.5f);
        tv.setTransform(matrix);
    }

    private static void clipRounded(@NonNull View view, int radiusPx) {
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radiusPx);
            }
        });
        view.setClipToOutline(true);
    }

    @NonNull
    private static String formatDuration(int millis) {
        int totalSec = Math.max(0, millis / 1000);
        int min = totalSec / 60;
        int sec = totalSec % 60;
        return String.format(Locale.US, "%02d:%02d", min, sec);
    }

    private static int dp(@NonNull Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
