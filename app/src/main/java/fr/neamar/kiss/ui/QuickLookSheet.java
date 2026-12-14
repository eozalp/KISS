package fr.neamar.kiss.ui;

import android.app.WallpaperManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Outline;
import android.graphics.SurfaceTexture;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.pdf.PdfRenderer;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.preference.PreferenceManager;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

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
import fr.neamar.kiss.command.FileBeamServer;
import fr.neamar.kiss.command.NotesStore;
import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.Log;

/**
 * Zero-Wall Lazy Glass Quick Look Engine.
 * Lazily streams Videos (TextureView + hardware MediaPlayer), Audio (MediaPlayer disk stream),
 * PDFs (PdfRenderer single-page stream), Images (downsampled), Giant Text/Code (RandomAccessFile 8KB chunks),
 * ZIP contents, APK metadata, and in-place text micro-expands (.n, .i, .v) right on glass.
 * Zero external dependencies; all native resources explicitly released on dismiss.
 */
public final class QuickLookSheet {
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

    /**
     * In-place micro-expand for long Notifications (.n), Quick Notes (.i), and Clipboard (.v).
     */
    public static void showTextPeek(
            @NonNull Context context,
            @NonNull String title,
            @NonNull String body,
            @Nullable Runnable onShare) {
        int pad = dp(context, 18);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad / 2, pad, pad / 2);

        ScrollView scroll = new ScrollView(context);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 260)));

        TextView text = new TextView(context);
        text.setText(body);
        text.setTextSize(14f);
        text.setLineSpacing(dp(context, 3), 1f);
        text.setTextIsSelectable(true);
        scroll.addView(text);
        root.addView(scroll);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(context)
                .setTitle(title)
                .setView(root)
                .setPositiveButton(R.string.files_peek_copy, (d, w) -> {
                    ClipboardUtils.setClipboard(context, body);
                    Toast.makeText(context, R.string.files_peek_copied, Toast.LENGTH_SHORT).show();
                })
                .setNeutralButton(R.string.files_peek_pin, (d, w) -> {
                    String firstLine = body.split("\\r?\\n")[0].trim();
                    if (firstLine.length() > 72) {
                        firstLine = firstLine.substring(0, 72) + "…";
                    }
                    ZenGlanceController.setPinnedThought(
                            PreferenceManager.getDefaultSharedPreferences(context), firstLine);
                    Toast.makeText(context, R.string.mindful_pin_saved, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(android.R.string.ok, null);
        if (onShare != null) {
            builder.setNegativeButton(R.string.files_menu_share, (d, w) -> onShare.run());
        }
        builder.show();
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
        int pad = dp(context, 16);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad / 2, pad, pad / 2);

        ImageView pageView = new ImageView(context);
        pageView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 360)));
        pageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        pageView.setBackgroundColor(0xFFF5F5F5);
        clipRounded(pageView, dp(context, 14));
        root.addView(pageView);

        LinearLayout nav = new LinearLayout(context);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER);
        nav.setPadding(0, dp(context, 10), 0, 0);

        Button prevBtn = new Button(context, null, android.R.attr.borderlessButtonStyle);
        prevBtn.setText("←");
        TextView pageLabel = new TextView(context);
        pageLabel.setPadding(dp(context, 16), 0, dp(context, 16), 0);
        pageLabel.setText(R.string.files_peek_loading);
        Button nextBtn = new Button(context, null, android.R.attr.borderlessButtonStyle);
        nextBtn.setText("→");
        nav.addView(prevBtn);
        nav.addView(pageLabel);
        nav.addView(nextBtn);
        root.addView(nav);

        final PdfRenderer[] rendererHolder = new PdfRenderer[1];
        final ParcelFileDescriptor[] pfdHolder = new ParcelFileDescriptor[1];
        final Bitmap[] bitmapHolder = new Bitmap[1];
        final int[] currentPage = new int[]{0};
        final boolean[] closed = new boolean[]{false};

        Runnable renderPage = () -> WORKER.execute(() -> {
            if (closed[0] || rendererHolder[0] == null) {
                return;
            }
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
                        if (old != null && !old.isRecycled()) {
                            old.recycle();
                        }
                        pageLabel.setText(String.format(Locale.US, "%d / %d", idx + 1, count));
                        prevBtn.setEnabled(idx > 0);
                        nextBtn.setEnabled(idx < count - 1);
                    });
                }
            } catch (Exception e) {
                Log.w(TAG, "Unable to render PDF page", e);
            }
        });

        prevBtn.setOnClickListener(v -> {
            if (currentPage[0] > 0) {
                currentPage[0]--;
                renderPage.run();
            }
        });
        nextBtn.setOnClickListener(v -> {
            if (rendererHolder[0] != null && currentPage[0] < rendererHolder[0].getPageCount() - 1) {
                currentPage[0]++;
                renderPage.run();
            }
        });

        AlertDialog dialog = buildFileDialog(context, file, mimeType, root, onOpen, onShare);
        dialog.setOnDismissListener(d -> {
            closed[0] = true;
            WORKER.execute(() -> {
                if (rendererHolder[0] != null) {
                    try {
                        rendererHolder[0].close();
                    } catch (Exception ignored) {
                    }
                }
                if (pfdHolder[0] != null) {
                    try {
                        pfdHolder[0].close();
                    } catch (IOException ignored) {
                    }
                }
                if (bitmapHolder[0] != null && !bitmapHolder[0].isRecycled()) {
                    bitmapHolder[0].recycle();
                }
            });
        });
        dialog.show();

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
        int pad = dp(context, 16);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad / 2, pad, pad / 2);

        TextureView textureView = new TextureView(context);
        textureView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 250)));
        clipRounded(textureView, dp(context, 18));
        root.addView(textureView);

        SeekBar scrubber = new SeekBar(context);
        scrubber.setPadding(0, dp(context, 10), 0, dp(context, 4));
        root.addView(scrubber);

        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);

        Button playPause = new Button(context, null, android.R.attr.borderlessButtonStyle);
        playPause.setText("❚❚");
        Button muteBtn = new Button(context, null, android.R.attr.borderlessButtonStyle);
        muteBtn.setText("🔊");
        TextView timeView = new TextView(context);
        timeView.setText("00:00");
        timeView.setPadding(dp(context, 12), 0, 0, 0);
        controls.addView(playPause);
        controls.addView(muteBtn);
        controls.addView(timeView);
        root.addView(controls);

        final MediaPlayer[] playerHolder = new MediaPlayer[1];
        final Surface[] surfaceHolder = new Surface[1];
        final boolean[] muted = new boolean[]{false};
        final boolean[] dismissed = new boolean[]{false};

        final Runnable[] progressTicker = new Runnable[1];
        progressTicker[0] = () -> {
            if (dismissed[0] || playerHolder[0] == null) {
                return;
            }
            try {
                MediaPlayer mp = playerHolder[0];
                if (mp.isPlaying()) {
                    int pos = mp.getCurrentPosition();
                    int dur = Math.max(1, mp.getDuration());
                    scrubber.setMax(dur);
                    scrubber.setProgress(pos);
                    timeView.setText(formatDuration(pos) + " / " + formatDuration(dur));
                }
            } catch (IllegalStateException ignored) {
            }
            MAIN.postDelayed(progressTicker[0], 350L);
        };

        textureView.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override
            public void onSurfaceTextureAvailable(@NonNull SurfaceTexture st, int width, int height) {
                if (dismissed[0]) {
                    return;
                }
                Surface surface = new Surface(st);
                surfaceHolder[0] = surface;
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
            }

            @Override
            public boolean onSurfaceTextureDestroyed(@NonNull SurfaceTexture st) {
                return true;
            }

            @Override
            public void onSurfaceTextureUpdated(@NonNull SurfaceTexture st) {
            }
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
            } catch (IllegalStateException ignored) {
            }
        };
        textureView.setOnClickListener(togglePlay);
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
                    try {
                        playerHolder[0].seekTo(progress);
                    } catch (IllegalStateException ignored) {
                    }
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });

        AlertDialog dialog = buildFileDialog(context, file, mimeType, root, onOpen, onShare);
        dialog.setOnDismissListener(d -> {
            dismissed[0] = true;
            MAIN.removeCallbacks(progressTicker[0]);
            if (playerHolder[0] != null) {
                try {
                    playerHolder[0].stop();
                } catch (IllegalStateException ignored) {
                }
                playerHolder[0].release();
                playerHolder[0] = null;
            }
            if (surfaceHolder[0] != null) {
                surfaceHolder[0].release();
                surfaceHolder[0] = null;
            }
        });
        dialog.show();
    }

    private static void showAudioStream(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        int pad = dp(context, 18);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad / 2, pad, pad / 2);

        TextView meta = new TextView(context);
        File parentDir = file.getParentFile();
        String folderName = parentDir != null ? parentDir.getName() : "/";
        String metaText = FilesProvider.formatFileSize(file.length()) + " • " + folderName;
        meta.setText(metaText);
        meta.setTextSize(13f);
        meta.setAlpha(0.7f);
        root.addView(meta);

        SeekBar scrubber = new SeekBar(context);
        scrubber.setPadding(0, dp(context, 14), 0, dp(context, 6));
        root.addView(scrubber);

        LinearLayout controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);

        Button back10 = new Button(context, null, android.R.attr.borderlessButtonStyle);
        back10.setText("-10s");
        Button playPause = new Button(context, null, android.R.attr.borderlessButtonStyle);
        playPause.setText("❚❚");
        Button fwd10 = new Button(context, null, android.R.attr.borderlessButtonStyle);
        fwd10.setText("+10s");
        controls.addView(back10);
        controls.addView(playPause);
        controls.addView(fwd10);
        root.addView(controls);

        TextView timeView = new TextView(context);
        timeView.setGravity(Gravity.CENTER);
        timeView.setText("00:00");
        timeView.setTextSize(12f);
        root.addView(timeView);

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
            } catch (IllegalStateException ignored) {
            }
            MAIN.postDelayed(ticker[0], 300L);
        };

        try {
            MediaPlayer mp = new MediaPlayer();
            playerHolder[0] = mp;
            mp.setDataSource(file.getAbsolutePath());
            mp.setOnPreparedListener(ready -> {
                if (dismissed[0]) {
                    ready.release();
                    return;
                }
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
                if (mp.isPlaying()) {
                    mp.pause();
                    playPause.setText("▶");
                } else {
                    mp.start();
                    playPause.setText("❚❚");
                }
            } catch (IllegalStateException ignored) {
            }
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

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
            }
        });

        AlertDialog dialog = buildFileDialog(context, file, mimeType, root, onOpen, onShare);
        dialog.setOnDismissListener(d -> {
            dismissed[0] = true;
            MAIN.removeCallbacks(ticker[0]);
            if (playerHolder[0] != null) {
                try {
                    playerHolder[0].stop();
                } catch (IllegalStateException ignored) {
                }
                playerHolder[0].release();
                playerHolder[0] = null;
            }
        });
        dialog.show();
    }

    private static void showImagePeek(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        int pad = dp(context, 16);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad / 2, pad, pad / 2);

        ImageView imgView = new ImageView(context);
        imgView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 300)));
        imgView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        clipRounded(imgView, dp(context, 18));
        root.addView(imgView);

        TextView caption = new TextView(context);
        caption.setGravity(Gravity.CENTER);
        caption.setPadding(0, dp(context, 8), 0, dp(context, 4));
        caption.setTextSize(12f);
        caption.setAlpha(0.75f);
        caption.setText(FilesProvider.formatFileSize(file.length()));
        root.addView(caption);

        Button wallpaperBtn = new Button(context, null, android.R.attr.borderlessButtonStyle);
        wallpaperBtn.setText(R.string.files_peek_set_wallpaper);
        root.addView(wallpaperBtn);

        final Bitmap[] bmpHolder = new Bitmap[1];
        final boolean[] closed = new boolean[]{false};

        wallpaperBtn.setOnClickListener(v -> WORKER.execute(() -> {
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

        AlertDialog dialog = buildFileDialog(context, file, mimeType, root, onOpen, onShare);
        dialog.setOnDismissListener(d -> {
            closed[0] = true;
            if (bmpHolder[0] != null && !bmpHolder[0].isRecycled()) {
                bmpHolder[0].recycle();
            }
        });
        dialog.show();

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
                    imgView.setImageBitmap(decoded);
                }
                caption.setText(dimText);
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
        int pad = dp(context, 16);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(pad, pad / 2, pad, pad / 2);

        ScrollView scroll = new ScrollView(context);
        scroll.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 300)));

        TextView textView = new TextView(context);
        textView.setTextSize(13f);
        textView.setLineSpacing(dp(context, 2), 1f);
        textView.setTextIsSelectable(true);
        boolean isCode = !("txt".equals(ext) || "md".equals(ext) || "markdown".equals(ext));
        if (isCode) {
            textView.setTypeface(Typeface.MONOSPACE);
        }
        textView.setText(R.string.files_peek_loading);
        scroll.addView(textView);
        root.addView(scroll);

        LinearLayout tools = new LinearLayout(context);
        tools.setOrientation(LinearLayout.HORIZONTAL);
        tools.setGravity(Gravity.CENTER);
        Button moreBtn = new Button(context, null, android.R.attr.borderlessButtonStyle);
        moreBtn.setText(R.string.files_peek_load_more);
        moreBtn.setVisibility(View.GONE);
        Button copyBtn = new Button(context, null, android.R.attr.borderlessButtonStyle);
        copyBtn.setText(R.string.files_peek_copy);
        Button saveNoteBtn = new Button(context, null, android.R.attr.borderlessButtonStyle);
        saveNoteBtn.setText(R.string.files_peek_save_note);
        tools.addView(moreBtn);
        tools.addView(copyBtn);
        tools.addView(saveNoteBtn);
        root.addView(tools);

        final long[] offset = new long[]{0L};
        final StringBuilder accumulated = new StringBuilder();

        Runnable loadChunk = () -> WORKER.execute(() -> {
            try (RandomAccessFile raf = new RandomAccessFile(file, "r")) {
                raf.seek(offset[0]);
                byte[] buf = new byte[TEXT_CHUNK_BYTES];
                int read = raf.read(buf);
                if (read > 0) {
                    offset[0] += read;
                    String chunk = new String(buf, 0, read, StandardCharsets.UTF_8);
                    accumulated.append(chunk);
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
        copyBtn.setOnClickListener(v -> {
            ClipboardUtils.setClipboard(context, accumulated.toString());
            Toast.makeText(context, R.string.files_peek_copied, Toast.LENGTH_SHORT).show();
        });
        saveNoteBtn.setOnClickListener(v -> {
            String snippet = accumulated.toString().trim();
            if (!snippet.isEmpty()) {
                NotesStore.appendNote(context, snippet.length() > 300 ? snippet.substring(0, 300) + "…" : snippet);
                Toast.makeText(context, R.string.notes_saved_toast, Toast.LENGTH_SHORT).show();
            }
        });

        buildFileDialog(context, file, mimeType, root, onOpen, onShare).show();
        loadChunk.run();
    }

    private static void showZipPeek(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        int pad = dp(context, 16);
        ScrollView scroll = new ScrollView(context);
        scroll.setPadding(pad, pad / 2, pad, pad / 2);
        TextView list = new TextView(context);
        list.setTypeface(Typeface.MONOSPACE);
        list.setTextSize(12f);
        list.setText(R.string.files_peek_loading);
        scroll.addView(list);

        buildFileDialog(context, file, mimeType, scroll, onOpen, onShare).show();

        WORKER.execute(() -> {
            StringBuilder sb = new StringBuilder();
            int count = 0;
            try (ZipFile zf = new ZipFile(file)) {
                Enumeration<? extends ZipEntry> entries = zf.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry e = entries.nextElement();
                    count++;
                    if (count <= 40) {
                        sb.append(e.isDirectory() ? "📁 " : "📄 ")
                                .append(e.getName());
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
        int pad = dp(context, 18);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setPadding(pad, pad, pad, pad);

        ImageView icon = new ImageView(context);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(context, 52), dp(context, 52)));
        root.addView(icon);

        TextView info = new TextView(context);
        info.setPadding(dp(context, 14), 0, 0, 0);
        info.setTextSize(14f);
        info.setText(FilesProvider.formatFileSize(file.length()));
        root.addView(info);

        buildFileDialog(context, file, mimeType, root, onOpen, onShare).show();

        WORKER.execute(() -> {
            PackageManager pm = context.getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(file.getAbsolutePath(), 0);
            if (pi != null && pi.applicationInfo != null) {
                pi.applicationInfo.sourceDir = file.getAbsolutePath();
                pi.applicationInfo.publicSourceDir = file.getAbsolutePath();
                CharSequence label = pi.applicationInfo.loadLabel(pm);
                Drawable drawable = pi.applicationInfo.loadIcon(pm);
                String summary = label + "\n" + pi.packageName + "\nv" + pi.versionName
                        + " • " + FilesProvider.formatFileSize(file.length());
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
        int pad = dp(context, 18);
        TextView info = new TextView(context);
        info.setPadding(pad, pad / 2, pad, pad / 2);
        info.setTextSize(14f);
        info.setText(file.getAbsolutePath() + "\n\n"
                + FilesProvider.formatFileSize(file.length()) + " • " + mimeType);
        buildFileDialog(context, file, mimeType, info, onOpen, onShare).show();
    }

    @NonNull
    private static AlertDialog buildFileDialog(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType,
            @NonNull View contentView,
            @NonNull Runnable onOpen,
            @NonNull Runnable onShare) {
        return new MaterialAlertDialogBuilder(context)
                .setTitle(file.getName())
                .setView(contentView)
                .setPositiveButton(R.string.files_menu_open_with, (d, w) -> onOpen.run())
                .setNeutralButton(R.string.files_menu_beam, (d, w) -> FileBeamServer.showBeamDialog(context, file, mimeType))
                .setNegativeButton(R.string.files_menu_share, (d, w) -> onShare.run())
                .create();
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
