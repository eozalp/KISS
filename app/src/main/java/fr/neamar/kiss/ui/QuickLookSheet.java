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
    private static final java.util.List<java.lang.ref.WeakReference<GlassSheet>> ACTIVE_SHEETS = new java.util.ArrayList<>();

    public static void onConfigurationChanged() {
        java.util.Iterator<java.lang.ref.WeakReference<GlassSheet>> it = ACTIVE_SHEETS.iterator();
        while (it.hasNext()) {
            GlassSheet sheet = it.next().get();
            if (sheet == null || !sheet.dialog.isShowing()) {
                it.remove();
            } else {
                sheet.root.post(sheet::applyFullscreenChromeState);
            }
        }
    }

    public static void syncBackdropDim(@NonNull Context context) {
        if (!(context instanceof fr.neamar.kiss.MainActivity)) {
            return;
        }
        boolean anyVisible = false;
        java.util.Iterator<java.lang.ref.WeakReference<GlassSheet>> it = ACTIVE_SHEETS.iterator();
        while (it.hasNext()) {
            GlassSheet sheet = it.next().get();
            if (sheet == null || !sheet.dialog.isShowing()) {
                it.remove();
            } else {
                Window w = sheet.dialog.getWindow();
                if (w != null && w.getDecorView().getVisibility() == View.VISIBLE) {
                    anyVisible = true;
                }
            }
        }
        ((fr.neamar.kiss.MainActivity) context).setPreviewBackdropDimmed(anyVisible);
    }

    public static void dismissAllActive() {
        java.util.List<java.lang.ref.WeakReference<GlassSheet>> snapshot = new java.util.ArrayList<>(ACTIVE_SHEETS);
        ACTIVE_SHEETS.clear();
        for (java.lang.ref.WeakReference<GlassSheet> ref : snapshot) {
            GlassSheet sheet = ref.get();
            if (sheet != null && sheet.dialog.isShowing()) {
                try {
                    sheet.dialog.dismiss();
                } catch (Exception ignored) {
                }
            }
        }
    }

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
        private final ImageView minimizeBtn;
        private final ImageView fullscreenBtn;
        private final Context context;
        private final SharedPreferences prefs;
        private boolean isFullscreen = false;
        private boolean immersiveChromeHidden = false;
        @Nullable
        private View scalableContentView;
        @Nullable
        private View extraChromeView;
        @Nullable
        private Runnable onViewportChanged;
        private int compactContentHeightPx;
        private boolean liveMinimizeEnabled = false;

        GlassSheet(@NonNull Context context, @NonNull String title, @NonNull String subtitle) {
            this.context = context;
            this.prefs = PreferenceManager.getDefaultSharedPreferences(context);
            this.dialog = new Dialog(context) {
                @Override
                public void show() {
                    super.show();
                    syncBackdropDim(context);
                }

                @Override
                public void hide() {
                    super.hide();
                    syncBackdropDim(context);
                }

                @Override
                public void dismiss() {
                    super.dismiss();
                    syncBackdropDim(context);
                }
            };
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
            androidx.appcompat.widget.TooltipCompat.setTooltipText(closeBtn, context.getString(android.R.string.cancel));
            androidx.appcompat.widget.TooltipCompat.setTooltipText(minimizeBtn, context.getString(R.string.files_peek_minimize));
            androidx.appcompat.widget.TooltipCompat.setTooltipText(fullscreenBtn, context.getString(R.string.files_peek_fullscreen));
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

            boolean appleGlass = LiquidGlassDrawable.isEnabled(prefs);
            if (appleGlass) {
                LiquidGlassDrawable sheetGlass = new LiquidGlassDrawable(context, 28f, false, false);
                wrapper.setBackground(sheetGlass);
                wrapper.setClipToOutline(true);
                wrapper.setElevation(dp(context, 18));
                LiquidGlassDrawable.attachInteractiveTouch(wrapper, sheetGlass);
                WallpaperBackdropCache.ensureLoaded(context, wrapper::invalidate);
            }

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
                window.setDimAmount(appleGlass ? 0.38f : 0.55f);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                    window.setBackgroundBlurRadius(appleGlass ? LiquidGlassDrawable.getBlurRadiusPx() : 36);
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

        public void setOnViewportChanged(@Nullable Runnable callback) {
            this.onViewportChanged = callback;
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
            Window window = dialog.getWindow();
            int usableH = context.getResources().getDisplayMetrics().heightPixels;
            android.graphics.Rect visibleFrame = new android.graphics.Rect();
            root.getWindowVisibleDisplayFrame(visibleFrame);
            if (!isFullscreen && visibleFrame.height() > 0) {
                usableH = visibleFrame.height();
            }

            boolean topAnchor = "top".equals(prefs.getString(PREF_PREVIEW_POSITION, "bottom"));
            int chromeVis = (isFullscreen && immersiveChromeHidden) ? View.GONE : View.VISIBLE;
            if (handleView != null) handleView.setVisibility(isFullscreen ? View.GONE : View.VISIBLE);
            if (headerView != null) headerView.setVisibility(isFullscreen ? View.GONE : View.VISIBLE);
            actions.setVisibility(chromeVis);
            if (windowBar != null) windowBar.setVisibility(chromeVis);
            if (extraChromeView != null) extraChromeView.setVisibility(chromeVis);

            if (window != null) {
                androidx.core.view.WindowInsetsControllerCompat insetsCtrl =
                        androidx.core.view.WindowCompat.getInsetsController(window, window.getDecorView());
                if (isFullscreen) {
                    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false);
                    window.setGravity(Gravity.FILL);
                    window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
                    window.setDimAmount(1.0f);
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        WindowManager.LayoutParams wlp = window.getAttributes();
                        wlp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                        window.setAttributes(wlp);
                    }
                    insetsCtrl.setSystemBarsBehavior(
                            androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                    insetsCtrl.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars());
                } else {
                    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, true);
                    window.setGravity(topAnchor ? Gravity.TOP : Gravity.BOTTOM);
                    window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
                    window.setDimAmount(0.55f);
                    insetsCtrl.show(androidx.core.view.WindowInsetsCompat.Type.systemBars());
                }
            }

            ViewGroup.LayoutParams rlp = root.getLayoutParams();
            if (rlp != null) {
                rlp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                rlp.height = isFullscreen ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
                if (rlp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rlp;
                    if (isFullscreen) {
                        mlp.setMargins(0, 0, 0, 0);
                    } else {
                        int mh = dp(context, 14);
                        mlp.setMargins(mh, topAnchor ? dp(context, 42) : 0, mh, dp(context, 16));
                    }
                }
                root.setLayoutParams(rlp);
            }

            if (isFullscreen) {
                root.setBackgroundColor(Color.BLACK);
                root.setPadding(0, 0, 0, 0);
                if (windowBar != null) {
                    windowBar.setPadding(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 20));
                }
            } else {
                root.setBackgroundResource(R.drawable.bg_glass_sheet);
                root.setPadding(dp(context, 16), dp(context, 12), dp(context, 16), dp(context, 14));
                if (windowBar != null) {
                    windowBar.setPadding(0, 0, 0, 0);
                }
            }

            ViewGroup.LayoutParams blp = body.getLayoutParams();
            if (blp instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams lblp = (LinearLayout.LayoutParams) blp;
                lblp.height = isFullscreen ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT;
                lblp.weight = isFullscreen ? 1f : 0f;
                body.setLayoutParams(lblp);
            }

            if (body.getChildCount() > 0) {
                View stageChild = body.getChildAt(0);
                ViewGroup.LayoutParams slp = stageChild.getLayoutParams();
                if (slp != null) {
                    slp.height = isFullscreen ? ViewGroup.LayoutParams.MATCH_PARENT : ViewGroup.LayoutParams.WRAP_CONTENT;
                    stageChild.setLayoutParams(slp);
                }
            }

            if (scalableContentView != null) {
                android.view.ViewParent svParent = scalableContentView.getParent();
                if (svParent instanceof FrameLayout && svParent != body) {
                    FrameLayout stageFrame = (FrameLayout) svParent;
                    ViewGroup.LayoutParams flp = stageFrame.getLayoutParams();
                    if (flp instanceof LinearLayout.LayoutParams) {
                        ((LinearLayout.LayoutParams) flp).height = isFullscreen ? 0 : ViewGroup.LayoutParams.WRAP_CONTENT;
                        ((LinearLayout.LayoutParams) flp).weight = isFullscreen ? 1f : 0f;
                        stageFrame.setLayoutParams(flp);
                    }
                    int sp = isFullscreen ? 0 : dp(context, 8);
                    stageFrame.setPadding(sp, sp, sp, sp);
                }
                ViewGroup.LayoutParams lp = scalableContentView.getLayoutParams();
                if (lp != null) {
                    if (isFullscreen) {
                        if (lp instanceof LinearLayout.LayoutParams) {
                            ((LinearLayout.LayoutParams) lp).height = 0;
                            ((LinearLayout.LayoutParams) lp).weight = 1f;
                        } else {
                            lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                        }
                    } else {
                        int safeCompact = Math.min(compactContentHeightPx, Math.max(dp(context, 120), Math.round(usableH * 0.48f)));
                        if (lp instanceof LinearLayout.LayoutParams) {
                            ((LinearLayout.LayoutParams) lp).height = safeCompact;
                            ((LinearLayout.LayoutParams) lp).weight = 0f;
                        } else {
                            lp.height = safeCompact;
                        }
                    }
                    scalableContentView.setLayoutParams(lp);
                }
                scalableContentView.setClipToOutline(!isFullscreen);
            }

            fullscreenBtn.setImageResource(isFullscreen
                    ? R.drawable.ic_smart_compact : R.drawable.ic_smart_fullscreen);
            androidx.appcompat.widget.TooltipCompat.setTooltipText(fullscreenBtn, context.getString(
                    isFullscreen ? R.string.files_peek_exit_fullscreen : R.string.files_peek_fullscreen));

            if (onViewportChanged != null) {
                root.post(onViewportChanged);
            }
        }

        public void addActionIcon(
                @androidx.annotation.DrawableRes int iconRes,
                @NonNull String tooltip,
                boolean primary,
                @NonNull Runnable onClick) {
            ImageView btn = new ImageView(context);
            btn.setImageResource(iconRes);
            btn.setContentDescription(tooltip);
            androidx.appcompat.widget.TooltipCompat.setTooltipText(btn, tooltip);
            btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            int size = dp(context, 40);
            int pad = dp(context, 10);
            btn.setPadding(pad, pad, pad, pad);

            if (primary) {
                int accent = UIColors.getPrimaryColor(context);
                GradientDrawable bg = new GradientDrawable();
                bg.setShape(GradientDrawable.RECTANGLE);
                bg.setColor(ColorUtils.setAlphaComponent(accent, 56));
                bg.setStroke(dp(context, 1), ColorUtils.setAlphaComponent(accent, 140));
                bg.setCornerRadius(dp(context, 20));
                btn.setBackground(bg);
                btn.setColorFilter(0xF5FFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
            } else {
                if (LiquidGlassDrawable.isEnabled(prefs)) {
                    btn.setBackground(new LiquidGlassDrawable(context, 20f, false, true));
                } else {
                    btn.setBackgroundResource(R.drawable.bg_glass_action_pill);
                }
                btn.setColorFilter(0xE8FFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
            }

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            if (actions.getChildCount() > 0) {
                lp.setMarginStart(dp(context, 8));
            }
            btn.setLayoutParams(lp);
            KineticMotion.attachPressCompression(btn, prefs);
            btn.setOnClickListener(v -> onClick.run());
            actions.addView(btn);
        }

        public void show() {
            ACTIVE_SHEETS.add(new java.lang.ref.WeakReference<>(this));
            dialog.show();
            root.post(this::applyFullscreenChromeState);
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

        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);

        ScrollView scroll = new ScrollView(context);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 240)));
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
        wrap.addView(scroll);

        View smartPills = QuickLookTools.buildSmartPillsRow(context, title, bodyText);
        if (smartPills != null) {
            wrap.addView(smartPills);
        }
        sheet.body.addView(wrap);
        sheet.enableLiveMinimize();

        sheet.addActionIcon(R.drawable.ic_smart_copy, context.getString(R.string.files_peek_copy), true, () -> {
            ClipboardUtils.setClipboard(context, bodyText);
            Toast.makeText(context, R.string.files_peek_copied, Toast.LENGTH_SHORT).show();
            sheet.dialog.dismiss();
        });
        sheet.addActionIcon(R.drawable.ic_smart_bolt, context.getString(R.string.peek_pipe_title), false, () ->
                QuickLookTools.showActionPipeDialog(context, bodyText));
        sheet.addActionIcon(R.drawable.ic_shortcut_pin, context.getString(R.string.files_peek_pin), false, () -> {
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
            sheet.addActionIcon(R.drawable.ic_action_share, context.getString(R.string.files_menu_share), false, () -> {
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
        if ("epub".equals(ext) || "application/epub+zip".equalsIgnoreCase(mimeType)) {
            fr.neamar.kiss.epub.EpubReaderSheet.show(context, file);
            return;
        }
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

        LinearLayout navWrap = new LinearLayout(context);
        navWrap.setOrientation(LinearLayout.VERTICAL);

        LinearLayout nav = new LinearLayout(context);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER);
        nav.setPadding(0, dp(context, 10), 0, 0);

        TextView prevBtn = makeMiniControlPill(context, "←");
        TextView pageLabel = new TextView(context);
        pageLabel.setPadding(dp(context, 18), dp(context, 6), dp(context, 18), dp(context, 6));
        pageLabel.setTextColor(0xE0FFFFFF);
        pageLabel.setTextSize(13f);
        pageLabel.setText(R.string.files_peek_loading);
        TextView nextBtn = makeMiniControlPill(context, "→");
        nav.addView(prevBtn);
        nav.addView(pageLabel);
        nav.addView(nextBtn);
        navWrap.addView(nav);

        // Tap-to-Jump inline PDF page scrubber (morphs open when tapping "3 / 42")
        SeekBar pageScrubber = new SeekBar(context);
        pageScrubber.setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 2));
        pageScrubber.setVisibility(View.GONE);
        navWrap.addView(pageScrubber);

        stage.addView(navWrap);
        sheet.enableFullscreen(pageView, compactH, navWrap);
        sheet.body.addView(stage);
        sheet.enableLiveMinimize();

        final PdfRenderer[] rendererHolder = new PdfRenderer[1];
        final ParcelFileDescriptor[] pfdHolder = new ParcelFileDescriptor[1];
        final Bitmap[] bitmapHolder = new Bitmap[1];
        final int[] currentPage = new int[]{0};
        final boolean[] closed = new boolean[]{false};

        sheet.addActionIcon(R.drawable.ic_smart_open, context.getString(R.string.files_peek_open), true, () -> {
            sheet.dialog.dismiss();
            onOpen.run();
        });
        sheet.addActionIcon(R.drawable.ic_file_image, context.getString(R.string.peek_pdf_share_page), false, () -> {
            Bitmap pageBmp = bitmapHolder[0];
            if (pageBmp != null && !pageBmp.isRecycled()) {
                QuickLookTools.shareBitmapFile(context, pageBmp,
                        "page_" + (currentPage[0] + 1) + ".png",
                        Bitmap.CompressFormat.PNG, 100, "image/png");
            }
        });
        sheet.addActionIcon(R.drawable.ic_action_share, context.getString(R.string.files_menu_share), false, () -> {
            sheet.dialog.dismiss();
            onShare.run();
        });
        sheet.addActionIcon(R.drawable.ic_smart_beam, context.getString(R.string.files_menu_beam), false, () -> {
            sheet.dialog.dismiss();
            FileBeamServer.showBeamDialog(context, file, mimeType);
        });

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
                        pageScrubber.setMax(Math.max(0, count - 1));
                        pageScrubber.setProgress(idx);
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
        pageLabel.setOnClickListener(v -> {
            if (rendererHolder[0] != null && rendererHolder[0].getPageCount() > 1) {
                KineticMotion.beginGlassMorph(sheet.root, PreferenceManager.getDefaultSharedPreferences(context));
                pageScrubber.setVisibility(pageScrubber.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            }
        });
        pageScrubber.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser && rendererHolder[0] != null) {
                    pageLabel.setText(String.format(Locale.US, "%d / %d", p + 1, rendererHolder[0].getPageCount()));
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) {}
            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                currentPage[0] = sb.getProgress();
                renderPage.run();
            }
        });

        sheet.dialog.setOnDismissListener(d -> {
            closed[0] = true;
            pageView.setImageDrawable(null);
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
        ImageView snapBtn = makeMiniIconButton(context, R.drawable.ic_smart_snap, context.getString(R.string.peek_video_snap));
        LinearLayout.LayoutParams snapLp = new LinearLayout.LayoutParams(dp(context, 34), dp(context, 34));
        snapLp.setMarginStart(dp(context, 8));
        snapBtn.setLayoutParams(snapLp);
        TextView timeView = new TextView(context);
        timeView.setText("00:00");
        timeView.setTextColor(0xB3FFFFFF);
        timeView.setTextSize(12f);
        timeView.setPadding(dp(context, 12), 0, 0, 0);
        controls.addView(playPause);
        controls.addView(muteBtn);
        controls.addView(snapBtn);
        controls.addView(timeView);
        snapBtn.setOnClickListener(v -> {
            Bitmap frame = textureView.getBitmap();
            if (frame != null) {
                QuickLookTools.saveAndShareVideoSnapshot(context, frame, file.getName());
                if (!frame.isRecycled()) frame.recycle();
            }
        });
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

        sheet.setOnViewportChanged(() -> {
            if (playerHolder[0] != null) {
                try {
                    applyVideoAspectFit(textureView, playerHolder[0].getVideoWidth(), playerHolder[0].getVideoHeight());
                } catch (IllegalStateException ignored) {}
            }
        });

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
            if (mp != null) {
                try { mp.seekTo(Math.max(0, mp.getCurrentPosition() - 10_000)); } catch (IllegalStateException ignored) {}
            }
        });
        fwd10.setOnClickListener(v -> {
            MediaPlayer mp = playerHolder[0];
            if (mp != null) {
                try { mp.seekTo(Math.min(mp.getDuration(), mp.getCurrentPosition() + 10_000)); } catch (IllegalStateException ignored) {}
            }
        });
        scrubber.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                if (fromUser && playerHolder[0] != null) {
                    try { playerHolder[0].seekTo(p); } catch (IllegalStateException ignored) {}
                }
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

        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);

        FrameLayout stage = new FrameLayout(context);
        stage.setBackground(makeStageBg(context));
        int pad = dp(context, 8);
        stage.setPadding(pad, pad, pad, pad);

        int compactH = dp(context, 260);
        ZoomableImageView imgView = new ZoomableImageView(context);
        imgView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, compactH));
        clipRounded(imgView, dp(context, 14));
        stage.addView(imgView);
        wrap.addView(stage);

        final Bitmap[] bmpHolder = new Bitmap[1];
        final boolean[] closed = new boolean[]{false};

        // Compact Image Studio Icon Strip: Rotate · Crop · Shrink · Wallpaper
        LinearLayout toolsRow = new LinearLayout(context);
        toolsRow.setOrientation(LinearLayout.HORIZONTAL);
        toolsRow.setGravity(Gravity.CENTER);
        toolsRow.setPadding(0, dp(context, 10), 0, 0);

        ImageView rotateBtn = makeMiniIconButton(context, R.drawable.ic_smart_rotate, context.getString(R.string.peek_img_rotate));
        ImageView cropBtn = makeMiniIconButton(context, R.drawable.ic_smart_crop, context.getString(R.string.peek_img_crop));
        ImageView shrinkBtn = makeMiniIconButton(context, R.drawable.ic_smart_shrink, context.getString(R.string.peek_img_shrink));
        ImageView wallBtn = makeMiniIconButton(context, R.drawable.ic_smart_wallpaper, context.getString(R.string.files_peek_wallpaper_short));
        ImageView[] toolBtns = new ImageView[]{rotateBtn, cropBtn, shrinkBtn, wallBtn};
        for (int i = 0; i < toolBtns.length; i++) {
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(dp(context, 36), dp(context, 36));
            if (i > 0) tlp.setMarginStart(dp(context, 10));
            toolBtns[i].setLayoutParams(tlp);
            toolsRow.addView(toolBtns[i]);
        }
        wrap.addView(toolsRow);

        sheet.body.addView(wrap);
        imgView.setOnSingleTapListener(sheet::onStageSingleTap);
        sheet.enableFullscreen(imgView, compactH, toolsRow);
        sheet.enableLiveMinimize();

        rotateBtn.setOnClickListener(v -> {
            Bitmap cur = bmpHolder[0];
            if (cur != null && !cur.isRecycled()) {
                Bitmap rotated = QuickLookTools.rotateBitmap90(cur);
                bmpHolder[0] = rotated;
                imgView.setImageBitmap(rotated);
                if (rotated != cur && !cur.isRecycled()) {
                    cur.recycle();
                }
            }
        });
        cropBtn.setOnClickListener(v -> {
            Bitmap cur = bmpHolder[0];
            if (cur != null && !cur.isRecycled()) {
                QuickLookTools.showQuickCropDialog(context, cur, file.getName());
            }
        });
        shrinkBtn.setOnClickListener(v -> {
            Bitmap cur = bmpHolder[0];
            if (cur != null && !cur.isRecycled()) {
                QuickLookTools.shrinkAndShareImage(context, cur, file.getName());
            }
        });
        wallBtn.setOnClickListener(v -> WORKER.execute(() -> {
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

        addStandardFileActions(sheet, context, file, mimeType, onOpen, onShare);

        sheet.dialog.setOnDismissListener(d -> {
            closed[0] = true;
            imgView.setImageDrawable(null);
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

        // Top mini icon toolbar: Find inside file + Quick Edit & Save
        LinearLayout topTools = new LinearLayout(context);
        topTools.setOrientation(LinearLayout.HORIZONTAL);
        topTools.setGravity(Gravity.END);
        topTools.setPadding(0, 0, 0, dp(context, 8));

        ImageView findToggle = makeMiniIconButton(context, R.drawable.ic_search, context.getString(R.string.peek_text_find));
        findToggle.setLayoutParams(new LinearLayout.LayoutParams(dp(context, 34), dp(context, 34)));
        ImageView editToggle = makeMiniIconButton(context, R.drawable.ic_smart_edit, context.getString(R.string.peek_text_edit));
        LinearLayout.LayoutParams editLp = new LinearLayout.LayoutParams(dp(context, 34), dp(context, 34));
        editLp.setMarginStart(dp(context, 8));
        editToggle.setLayoutParams(editLp);
        topTools.addView(findToggle);
        topTools.addView(editToggle);
        container.addView(topTools);

        // Inline Find Bar (morphs open on tap)
        LinearLayout findBar = new LinearLayout(context);
        findBar.setOrientation(LinearLayout.HORIZONTAL);
        findBar.setGravity(Gravity.CENTER_VERTICAL);
        findBar.setPadding(0, 0, 0, dp(context, 8));
        findBar.setVisibility(View.GONE);

        android.widget.EditText findInput = new android.widget.EditText(context);
        findInput.setHint(R.string.peek_text_find_hint);
        findInput.setTextColor(0xF0FFFFFF);
        findInput.setHintTextColor(0x80FFFFFF);
        findInput.setTextSize(13f);
        findInput.setSingleLine(true);
        findInput.setBackground(makeStageBg(context));
        findInput.setPadding(dp(context, 12), dp(context, 7), dp(context, 12), dp(context, 7));
        findInput.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView matchCountView = new TextView(context);
        matchCountView.setTextColor(0xB3FFFFFF);
        matchCountView.setTextSize(12f);
        matchCountView.setPadding(dp(context, 8), 0, dp(context, 8), 0);

        TextView nextMatchBtn = makeMiniControlPill(context, "↓");
        nextMatchBtn.setPadding(dp(context, 10), dp(context, 5), dp(context, 10), dp(context, 5));
        findBar.addView(findInput);
        findBar.addView(matchCountView);
        findBar.addView(nextMatchBtn);
        container.addView(findBar);

        int compactH = dp(context, 250);
        ScrollView scroll = new ScrollView(context);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, compactH));
        scroll.setBackground(makeStageBg(context));
        int pad = dp(context, 14);
        scroll.setPadding(pad, pad, pad, pad);
        sheet.enableFullscreen(scroll, compactH, topTools);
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

        android.widget.EditText editorView = new android.widget.EditText(context);
        editorView.setTextColor(0xF0FFFFFF);
        editorView.setTextSize(13f);
        editorView.setLineSpacing(dp(context, 2), 1f);
        editorView.setBackground(null);
        editorView.setGravity(Gravity.TOP | Gravity.START);
        if (!("txt".equals(ext) || "md".equals(ext) || "markdown".equals(ext))) {
            editorView.setTypeface(Typeface.MONOSPACE);
        }
        editorView.setVisibility(View.GONE);

        FrameLayout textStage = new FrameLayout(context);
        textStage.addView(textView);
        textStage.addView(editorView);
        scroll.addView(textStage);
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
        final java.util.List<Integer> matchOffsets = new java.util.ArrayList<>();
        final int[] activeMatch = new int[]{0};
        final boolean[] editing = new boolean[]{false};

        Runnable applyFindHighlight = () -> {
            String full = accumulated.toString();
            String q = findInput.getText().toString();
            matchOffsets.clear();
            if (q.isEmpty()) {
                textView.setText(full);
                matchCountView.setText("");
                return;
            }
            String lowerFull = full.toLowerCase(Locale.ROOT);
            String lowerQ = q.toLowerCase(Locale.ROOT);
            android.text.SpannableString span = new android.text.SpannableString(full);
            int idx = 0;
            int accent = UIColors.getPrimaryColor(context);
            while ((idx = lowerFull.indexOf(lowerQ, idx)) >= 0) {
                matchOffsets.add(idx);
                span.setSpan(new android.text.style.BackgroundColorSpan(ColorUtils.setAlphaComponent(accent, 110)),
                        idx, idx + q.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                idx += Math.max(1, q.length());
            }
            textView.setText(span);
            if (matchOffsets.isEmpty()) {
                matchCountView.setText("0");
            } else {
                activeMatch[0] = activeMatch[0] % matchOffsets.size();
                matchCountView.setText(String.format(Locale.US, "%d/%d", activeMatch[0] + 1, matchOffsets.size()));
                android.text.Layout layout = textView.getLayout();
                if (layout != null) {
                    int line = layout.getLineForOffset(matchOffsets.get(activeMatch[0]));
                    scroll.smoothScrollTo(0, layout.getLineTop(line));
                }
            }
        };

        findToggle.setOnClickListener(v -> {
            KineticMotion.beginGlassMorph(sheet.root, PreferenceManager.getDefaultSharedPreferences(context));
            boolean show = findBar.getVisibility() != View.VISIBLE;
            findBar.setVisibility(show ? View.VISIBLE : View.GONE);
            if (show) {
                findInput.requestFocus();
            } else {
                findInput.setText("");
                applyFindHighlight.run();
            }
        });
        findInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable s) {
                activeMatch[0] = 0;
                applyFindHighlight.run();
            }
        });
        nextMatchBtn.setOnClickListener(v -> {
            if (!matchOffsets.isEmpty()) {
                activeMatch[0] = (activeMatch[0] + 1) % matchOffsets.size();
                applyFindHighlight.run();
            }
        });

        editToggle.setOnClickListener(v -> {
            if (!editing[0]) {
                if (file.length() > 512L * 1024L) {
                    Toast.makeText(context, R.string.files_peek_unsupported, Toast.LENGTH_SHORT).show();
                    return;
                }
                Runnable openEditor = () -> {
                    editing[0] = true;
                    textView.setVisibility(View.GONE);
                    moreBtn.setVisibility(View.GONE);
                    editorView.setVisibility(View.VISIBLE);
                    editorView.setText(accumulated.toString());
                    editorView.requestFocus();
                    editToggle.setImageResource(R.drawable.ic_smart_save);
                    androidx.appcompat.widget.TooltipCompat.setTooltipText(editToggle, context.getString(R.string.peek_text_save));
                };
                if (offset[0] < file.length()) {
                    // Load entire file first so saving can NEVER truncate unloaded chunks!
                    WORKER.execute(() -> {
                        try (java.io.FileInputStream fis = new java.io.FileInputStream(file)) {
                            byte[] all = new byte[(int) file.length()];
                            int pos = 0;
                            while (pos < all.length) {
                                int r = fis.read(all, pos, all.length - pos);
                                if (r < 0) break;
                                pos += r;
                            }
                            String full = new String(all, 0, pos, StandardCharsets.UTF_8);
                            accumulated.setLength(0);
                            accumulated.append(full);
                            offset[0] = file.length();
                            MAIN.post(openEditor);
                        } catch (Exception e) {
                            MAIN.post(() -> Toast.makeText(context, R.string.files_transfer_failed, Toast.LENGTH_SHORT).show());
                        }
                    });
                } else {
                    openEditor.run();
                }
            } else {
                String updated = editorView.getText().toString();
                WORKER.execute(() -> {
                    try (java.io.FileOutputStream fos = new java.io.FileOutputStream(file, false)) {
                        fos.write(updated.getBytes(StandardCharsets.UTF_8));
                        accumulated.setLength(0);
                        accumulated.append(updated);
                        offset[0] = file.length();
                        MAIN.post(() -> {
                            editing[0] = false;
                            editorView.setVisibility(View.GONE);
                            textView.setVisibility(View.VISIBLE);
                            textView.setText(updated);
                            editToggle.setImageResource(R.drawable.ic_smart_edit);
                            androidx.appcompat.widget.TooltipCompat.setTooltipText(editToggle, context.getString(R.string.peek_text_edit));
                            Toast.makeText(context, R.string.peek_text_saved, Toast.LENGTH_SHORT).show();
                        });
                    } catch (Exception e) {
                        MAIN.post(() -> Toast.makeText(context, R.string.files_transfer_failed, Toast.LENGTH_SHORT).show());
                    }
                });
            }
        });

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
                    if (findBar.getVisibility() == View.VISIBLE && findInput.getText().length() > 0) {
                        applyFindHighlight.run();
                    }
                });
            } catch (Exception e) {
                MAIN.post(() -> textView.setText(R.string.files_peek_unsupported));
            }
        });

        moreBtn.setOnClickListener(v -> loadChunk.run());

        sheet.addActionIcon(R.drawable.ic_smart_copy, context.getString(R.string.files_peek_copy), true, () -> {
            ClipboardUtils.setClipboard(context, accumulated.toString());
            Toast.makeText(context, R.string.files_peek_copied, Toast.LENGTH_SHORT).show();
        });
        sheet.addActionIcon(R.drawable.ic_smart_bolt, context.getString(R.string.peek_pipe_title), false, () ->
                QuickLookTools.showActionPipeDialog(context, accumulated.toString()));
        sheet.addActionIcon(R.drawable.ic_smart_open, context.getString(R.string.files_peek_open), false, () -> {
            sheet.dialog.dismiss();
            onOpen.run();
        });
        sheet.addActionIcon(R.drawable.ic_smart_beam, context.getString(R.string.files_menu_beam), false, () -> {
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
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 270)));
        scroll.setBackground(makeStageBg(context));
        int pad = dp(context, 10);
        scroll.setPadding(pad, pad, pad, pad);

        LinearLayout listWrap = new LinearLayout(context);
        listWrap.setOrientation(LinearLayout.VERTICAL);
        TextView loading = new TextView(context);
        loading.setText(R.string.files_peek_loading);
        loading.setTextColor(0xCCFFFFFF);
        loading.setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8));
        listWrap.addView(loading);
        scroll.addView(listWrap);
        sheet.body.addView(scroll);
        sheet.enableLiveMinimize();

        addStandardFileActions(sheet, context, file, mimeType, onOpen, onShare);
        sheet.show();

        WORKER.execute(() -> {
            java.util.List<String[]> rows = new java.util.ArrayList<>();
            int total = 0;
            try (ZipFile zf = new ZipFile(file)) {
                Enumeration<? extends ZipEntry> entries = zf.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry e = entries.nextElement();
                    total++;
                    if (rows.size() < 60 && !e.isDirectory()) {
                        rows.add(new String[]{
                                e.getName(),
                                e.getSize() >= 0 ? FilesProvider.formatFileSize(e.getSize()) : ""
                        });
                    }
                }
            } catch (Exception e) {
                MAIN.post(() -> loading.setText(R.string.files_peek_unsupported));
                return;
            }
            final int totalCount = total;
            MAIN.post(() -> {
                listWrap.removeAllViews();
                if (rows.isEmpty()) {
                    loading.setText("(Empty archive)");
                    listWrap.addView(loading);
                    return;
                }
                for (String[] entry : rows) {
                    final String entryName = entry[0];
                    String shortName = entryName.contains("/")
                            ? entryName.substring(entryName.lastIndexOf('/') + 1) : entryName;
                    LinearLayout row = new LinearLayout(context);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(context, 8), dp(context, 8), dp(context, 6), dp(context, 8));

                    TextView label = new TextView(context);
                    label.setText(entry[1].isEmpty() ? ("📄 " + shortName) : ("📄 " + shortName + "  (" + entry[1] + ")"));
                    label.setTextColor(0xE8FFFFFF);
                    label.setTextSize(12.5f);
                    label.setSingleLine(true);
                    label.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                    label.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                    label.setOnClickListener(v -> extractSingleZipEntry(context, file, entryName, true));

                    TextView extractBtn = makeMiniControlPill(context, "↓");
                    extractBtn.setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4));
                    extractBtn.setTextSize(12f);
                    extractBtn.setOnClickListener(v -> extractSingleZipEntry(context, file, entryName, false));

                    row.addView(label);
                    row.addView(extractBtn);
                    listWrap.addView(row);
                }
                if (totalCount > rows.size()) {
                    TextView more = new TextView(context);
                    more.setText("… +" + (totalCount - rows.size()) + " more");
                    more.setTextColor(0x99FFFFFF);
                    more.setTextSize(11.5f);
                    more.setPadding(dp(context, 8), dp(context, 6), dp(context, 8), dp(context, 4));
                    listWrap.addView(more);
                }
            });
        });
    }

    private static void extractSingleZipEntry(
            @NonNull Context context,
            @NonNull File zipFile,
            @NonNull String entryName,
            boolean previewAfter) {
        WORKER.execute(() -> {
            try (ZipFile zf = new ZipFile(zipFile)) {
                ZipEntry entry = zf.getEntry(entryName);
                if (entry == null || entry.isDirectory()) return;
                String baseName = entryName.contains("/")
                        ? entryName.substring(entryName.lastIndexOf('/') + 1) : entryName;
                if (baseName.isEmpty() || baseName.contains("..")) return;
                File targetDir = previewAfter
                        ? new File(context.getCacheDir(), "kiss_zip_peek")
                        : zipFile.getParentFile();
                if (targetDir == null) return;
                if (!targetDir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    targetDir.mkdirs();
                }
                File outFile = new File(targetDir, baseName);
                if (!outFile.getCanonicalPath().startsWith(targetDir.getCanonicalPath() + File.separator)) {
                    return; // Zip-Slip guard
                }
                try (java.io.InputStream in = zf.getInputStream(entry);
                     java.io.FileOutputStream fos = new java.io.FileOutputStream(outFile)) {
                    byte[] buf = new byte[16 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                    }
                }
                String ext = FilesProvider.getExtension(baseName);
                String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                final String finalMime = mime != null ? mime : "*/*";
                MAIN.post(() -> {
                    if (previewAfter) {
                        showFilePeek(context, outFile, finalMime,
                                () -> shareOrOpenTemp(context, outFile, finalMime, false),
                                () -> shareOrOpenTemp(context, outFile, finalMime, true));
                    } else {
                        Toast.makeText(context, context.getString(R.string.files_extracted_toast, baseName), Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Exception e) {
                MAIN.post(() -> Toast.makeText(context, R.string.files_transfer_failed, Toast.LENGTH_SHORT).show());
            }
        });
    }

    private static void shareOrOpenTemp(@NonNull Context context, @NonNull File file, @NonNull String mime, boolean share) {
        try {
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                    context, context.getPackageName() + ".fileprovider", file);
            android.content.Intent intent = new android.content.Intent(
                    share ? android.content.Intent.ACTION_SEND : android.content.Intent.ACTION_VIEW);
            if (share) {
                intent.setType(mime);
                intent.putExtra(android.content.Intent.EXTRA_STREAM, uri);
            } else {
                intent.setDataAndType(uri, mime);
            }
            intent.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION | android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(share ? android.content.Intent.createChooser(intent, context.getString(R.string.files_menu_share)) : intent);
        } catch (Exception e) {
            Toast.makeText(context, R.string.files_no_app, Toast.LENGTH_SHORT).show();
        }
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
        sheet.addActionIcon(R.drawable.ic_smart_open, context.getString(R.string.files_peek_open), true, () -> {
            sheet.dialog.dismiss();
            onOpen.run();
        });
        sheet.addActionIcon(R.drawable.ic_action_share, context.getString(R.string.files_menu_share), false, () -> {
            sheet.dialog.dismiss();
            onShare.run();
        });
        sheet.addActionIcon(R.drawable.ic_smart_beam, context.getString(R.string.files_menu_beam), false, () -> {
            sheet.dialog.dismiss();
            FileBeamServer.showBeamDialog(context, file, mimeType);
        });
    }

    @NonNull
    public static ImageView makeMiniIconButton(
            @NonNull Context context,
            @androidx.annotation.DrawableRes int iconRes,
            @NonNull String tooltip) {
        ImageView btn = new ImageView(context);
        btn.setImageResource(iconRes);
        btn.setContentDescription(tooltip);
        androidx.appcompat.widget.TooltipCompat.setTooltipText(btn, tooltip);
        btn.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        btn.setColorFilter(0xE8FFFFFF, android.graphics.PorterDuff.Mode.SRC_IN);
        btn.setBackgroundResource(R.drawable.bg_glass_action_pill);
        int p = dp(context, 8);
        btn.setPadding(p, p, p, p);
        KineticMotion.attachPressCompression(btn, PreferenceManager.getDefaultSharedPreferences(context));
        return btn;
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
