package fr.neamar.kiss.ui;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Environment;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;
import androidx.preference.PreferenceManager;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import fr.neamar.kiss.R;
import fr.neamar.kiss.command.CustomVerb;
import fr.neamar.kiss.command.CustomVerbsStore;
import fr.neamar.kiss.command.OtpExtractor;
import fr.neamar.kiss.command.VerbIntentBuilder;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.QrCodeEncoder;

/**
 * Pure-native helper studio for QuickLookSheet:
 * - One-Tap Action Piping into Action Garden verbs
 * - Smart Pills for .s / .n text (URLs, IBANs, Phone Numbers, OTP Codes, QR)
 * - Image Rotate, Shrink & Share, and Interactive Quick Crop (Free / 1:1 / 4:3 / 16:9)
 * - Video Frame Snapshot & PDF Single-Page Share
 */
public final class QuickLookTools {
    private static final Pattern URL_PATTERN = Pattern.compile(
            "(https?://[\\w\\-._~:/?#\\[\\]@!$&'()*+,;=%]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern IBAN_PATTERN = Pattern.compile(
            "\\b([A-Z]{2}\\d{2}(?:[\\s-]?[A-Z0-9]){10,28})\\b");
    private static final Pattern PHONE_PATTERN = Pattern.compile(
            "(?:\\+\\d{1,3}[\\s-]?)?(?:\\(?\\d{3}\\)?[\\s-]?\\d{3}[\\s-]?\\d{2,4}[\\s-]?\\d{0,4})");

    private QuickLookTools() {
    }

    /**
     * Direct MIME-aware file app router: queries PackageManager for exact VIEW/EDIT handlers
     * for this file's MIME type, bypassing Android's slow generic chooser.
     */
    public static void showDirectFileAppPicker(
            @NonNull Context context,
            @NonNull File file,
            @NonNull String mimeType) {
        if (!file.exists()) {
            Toast.makeText(context, R.string.files_not_found, Toast.LENGTH_SHORT).show();
            return;
        }
        Uri uri;
        try {
            uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
        } catch (IllegalArgumentException e) {
            Toast.makeText(context, R.string.files_no_app, Toast.LENGTH_SHORT).show();
            return;
        }
        android.content.pm.PackageManager pm = context.getPackageManager();
        Intent probe = new Intent(Intent.ACTION_VIEW);
        probe.setDataAndType(uri, mimeType);
        List<android.content.pm.ResolveInfo> handlers = pm.queryIntentActivities(probe, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
        if (handlers.isEmpty()) {
            Toast.makeText(context, R.string.files_no_app, Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[handlers.size()];
        for (int i = 0; i < handlers.size(); i++) {
            CharSequence l = handlers.get(i).loadLabel(pm);
            labels[i] = l != null ? l.toString() : handlers.get(i).activityInfo.packageName;
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(R.string.files_route_app_title)
                .setItems(labels, (d, which) -> {
                    android.content.pm.ResolveInfo chosen = handlers.get(which);
                    Intent launch = new Intent(Intent.ACTION_VIEW);
                    launch.setDataAndType(uri, mimeType);
                    launch.setClassName(chosen.activityInfo.packageName, chosen.activityInfo.name);
                    launch.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        context.startActivity(launch);
                    } catch (ActivityNotFoundException | SecurityException e) {
                        Toast.makeText(context, R.string.files_no_app, Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
    }

    /**
     * One-Tap Action Piping: sends any previewed text straight into any Action Garden verb.
     */
    public static void showActionPipeDialog(@NonNull Context context, @NonNull String payload) {
        List<CustomVerb> all = CustomVerbsStore.load(context);
        List<CustomVerb> candidates = new ArrayList<>();
        for (CustomVerb v : all) {
            if (v.mode != CustomVerb.Mode.SYSTEM_NERVE && v.mode != CustomVerb.Mode.APP_SHORTCUT) {
                candidates.add(v);
            }
        }
        if (candidates.isEmpty()) {
            Toast.makeText(context, R.string.peek_pipe_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[candidates.size()];
        for (int i = 0; i < candidates.size(); i++) {
            CustomVerb v = candidates.get(i);
            labels[i] = "." + v.trigger + " — " + v.label;
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(context)
                .setTitle(R.string.peek_pipe_title)
                .setItems(labels, (d, which) -> launchVerbWithPayload(context, candidates.get(which), payload))
                .show();
    }

    private static void launchVerbWithPayload(@NonNull Context context, @NonNull CustomVerb verb, @NonNull String payload) {
        if (verb.mode == CustomVerb.Mode.MACRO) {
            int count = VerbIntentBuilder.executeMacro(context, verb, payload);
            Toast.makeText(context, context.getString(R.string.verb_macro_ran, verb.label, count), Toast.LENGTH_SHORT).show();
            return;
        }
        String clip = ClipboardUtils.getClipboardText(context);
        Intent intent = VerbIntentBuilder.buildIntent(verb, payload, clip != null ? clip : "");
        if (intent == null) {
            Toast.makeText(context, R.string.verb_no_handler, Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (verb.mode == CustomVerb.Mode.SEND_TEXT && verb.targetPackage == null) {
                Intent chooser = Intent.createChooser(intent, verb.label);
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(chooser);
            } else {
                context.startActivity(intent);
            }
        } catch (ActivityNotFoundException | SecurityException e) {
            Toast.makeText(context, R.string.verb_no_handler, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Detects actionable entities (OTP, URL, IBAN, Phone) inside .s/.n text and builds a
     * sleek horizontal row of 1-tap glass pills. Returns null if nothing detected.
     */
    @Nullable
    public static View buildSmartPillsRow(@NonNull Context context, @NonNull String title, @NonNull String body) {
        List<Integer> icons = new ArrayList<>();
        List<String> tooltips = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        String otp = OtpExtractor.extract(title, body);
        if (otp != null) {
            icons.add(R.drawable.ic_smart_copy);
            tooltips.add(context.getString(R.string.peek_smart_copy_code, otp));
            actions.add(() -> {
                ClipboardUtils.setClipboard(context, otp);
                Toast.makeText(context, context.getString(R.string.messages_otp_copied, otp), Toast.LENGTH_SHORT).show();
            });
        }

        Matcher urlM = URL_PATTERN.matcher(body);
        if (urlM.find()) {
            final String url = urlM.group(1);
            if (url != null) {
                icons.add(R.drawable.ic_public);
                tooltips.add(context.getString(R.string.peek_smart_open_link));
                actions.add(() -> {
                    try {
                        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        context.startActivity(i);
                    } catch (ActivityNotFoundException e) {
                        Toast.makeText(context, R.string.application_not_found, Toast.LENGTH_SHORT).show();
                    }
                });
                icons.add(R.drawable.ic_smart_qr);
                tooltips.add(context.getString(R.string.qr_link_title));
                actions.add(() -> QrCodeEncoder.showQrSheet(context, context.getString(R.string.qr_link_title), url));
            }
        }

        Matcher ibanM = IBAN_PATTERN.matcher(body.toUpperCase(Locale.US));
        if (ibanM.find()) {
            String rawIban = ibanM.group(1);
            if (rawIban != null) {
                final String cleanIban = rawIban.replaceAll("[\\s-]", "");
                if (cleanIban.length() >= 15 && cleanIban.length() <= 34) {
                    icons.add(R.drawable.ic_smart_copy);
                    tooltips.add(context.getString(R.string.peek_smart_copy_iban));
                    actions.add(() -> {
                        ClipboardUtils.setClipboard(context, cleanIban);
                        Toast.makeText(context, R.string.files_peek_copied, Toast.LENGTH_SHORT).show();
                    });
                }
            }
        }

        Matcher phoneM = PHONE_PATTERN.matcher(body);
        if (phoneM.find()) {
            String rawPhone = phoneM.group(0);
            if (rawPhone != null) {
                final String digits = rawPhone.replaceAll("[^\\d+]", "");
                if (digits.length() >= 10 && digits.length() <= 15 && (otp == null || !digits.equals(otp))) {
                    icons.add(R.drawable.ic_phone);
                    tooltips.add(context.getString(R.string.peek_smart_call));
                    actions.add(() -> {
                        try {
                            Intent i = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(digits)));
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            context.startActivity(i);
                        } catch (ActivityNotFoundException e) {
                            Toast.makeText(context, R.string.application_not_found, Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        }

        if (icons.isEmpty()) {
            return null;
        }

        float d = context.getResources().getDisplayMetrics().density;
        HorizontalScrollView hsv = new HorizontalScrollView(context);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout.LayoutParams hsvLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hsvLp.topMargin = Math.round(10 * d);
        hsv.setLayoutParams(hsvLp);

        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        int sz = Math.round(34 * d);
        for (int i = 0; i < icons.size(); i++) {
            final Runnable act = actions.get(i);
            ImageView btn = QuickLookSheet.makeMiniIconButton(context, icons.get(i), tooltips.get(i));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
            if (i > 0) lp.setMarginStart(Math.round(8 * d));
            btn.setLayoutParams(lp);
            btn.setOnClickListener(v -> act.run());
            row.addView(btn);
        }
        hsv.addView(row);
        return hsv;
    }

    @NonNull
    public static Bitmap rotateBitmap90(@NonNull Bitmap src) {
        Matrix m = new Matrix();
        m.postRotate(90f);
        return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
    }

    public static void shrinkAndShareImage(@NonNull Context context, @NonNull Bitmap src, @NonNull String baseName) {
        int maxDim = 1600;
        int w = src.getWidth();
        int h = src.getHeight();
        Bitmap out = src;
        boolean created = false;
        if (w > maxDim || h > maxDim) {
            float ratio = Math.min((float) maxDim / w, (float) maxDim / h);
            out = Bitmap.createScaledBitmap(src, Math.max(1, Math.round(w * ratio)),
                    Math.max(1, Math.round(h * ratio)), true);
            created = true;
        }
        String cleanName = baseName.replaceAll("[^a-zA-Z0-9._-]", "_") + "_small.jpg";
        shareBitmapFile(context, out, cleanName, Bitmap.CompressFormat.JPEG, 82, "image/jpeg");
        if (created && !out.isRecycled()) {
            out.recycle();
        }
    }

    public static void saveAndShareVideoSnapshot(@NonNull Context context, @NonNull Bitmap frame, @NonNull String baseName) {
        final Context appCtx = context.getApplicationContext();
        final Bitmap copy = frame.copy(Bitmap.Config.ARGB_8888, false);
        if (copy == null) return;
        final String fileName = "snap_" + System.currentTimeMillis() + ".jpg";
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        new Thread(() -> {
            try {
                File picDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "KISS");
                if (!picDir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    picDir.mkdirs();
                }
                File outFile = new File(picDir, fileName);
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    copy.compress(Bitmap.CompressFormat.JPEG, 92, fos);
                }
                MediaScannerConnection.scanFile(appCtx, new String[]{outFile.getAbsolutePath()}, new String[]{"image/jpeg"}, null);
                main.post(() -> {
                    Toast.makeText(appCtx, appCtx.getString(R.string.peek_snap_saved, outFile.getName()), Toast.LENGTH_SHORT).show();
                    shareFileUri(appCtx, outFile, "image/jpeg");
                });
            } catch (Exception e) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    try {
                        android.content.ContentValues values = new android.content.ContentValues();
                        values.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, fileName);
                        values.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                        values.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/KISS");
                        Uri mediaUri = appCtx.getContentResolver().insert(
                                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                        if (mediaUri != null) {
                            try (java.io.OutputStream os = appCtx.getContentResolver().openOutputStream(mediaUri)) {
                                if (os != null) copy.compress(Bitmap.CompressFormat.JPEG, 92, os);
                            }
                            main.post(() -> {
                                Toast.makeText(appCtx, appCtx.getString(R.string.peek_snap_saved, fileName), Toast.LENGTH_SHORT).show();
                                Intent intent = new Intent(Intent.ACTION_SEND);
                                intent.setType("image/jpeg");
                                intent.putExtra(Intent.EXTRA_STREAM, mediaUri);
                                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                                Intent chooser = Intent.createChooser(intent, appCtx.getString(R.string.files_menu_share));
                                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                try { appCtx.startActivity(chooser); } catch (Exception ignored) {}
                            });
                            return;
                        }
                    } catch (Exception ignored) {
                    }
                }
                try {
                    File cacheFile = new File(appCtx.getCacheDir(), fileName);
                    try (FileOutputStream fos = new FileOutputStream(cacheFile)) {
                        copy.compress(Bitmap.CompressFormat.JPEG, 92, fos);
                    }
                    main.post(() -> shareFileUri(appCtx, cacheFile, "image/jpeg"));
                } catch (Exception ignored) {
                    main.post(() -> Toast.makeText(appCtx, R.string.files_no_app, Toast.LENGTH_SHORT).show());
                }
            } finally {
                if (!copy.isRecycled()) {
                    copy.recycle();
                }
            }
        }, "kiss-snap-save").start();
    }

    public static void shareBitmapFile(
            @NonNull Context context,
            @NonNull Bitmap bmp,
            @NonNull String fileName,
            @NonNull Bitmap.CompressFormat format,
            int quality,
            @NonNull String mime) {
        final Context appCtx = context.getApplicationContext();
        final Bitmap copy = bmp.copy(Bitmap.Config.ARGB_8888, false);
        if (copy == null) return;
        final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        new Thread(() -> {
            try {
                File outFile = new File(appCtx.getCacheDir(), fileName);
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    copy.compress(format, quality, fos);
                }
                main.post(() -> shareFileUri(appCtx, outFile, mime));
            } catch (Exception e) {
                main.post(() -> Toast.makeText(appCtx, R.string.files_no_app, Toast.LENGTH_SHORT).show());
            } finally {
                if (!copy.isRecycled()) {
                    copy.recycle();
                }
            }
        }, "kiss-bmp-share").start();
    }

    private static void shareFileUri(@NonNull Context context, @NonNull File file, @NonNull String mime) {
        try {
            Uri uri = FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType(mime);
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(intent, context.getString(R.string.files_menu_share));
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(chooser);
        } catch (ActivityNotFoundException | IllegalArgumentException e) {
            Toast.makeText(context, R.string.files_no_app, Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Interactive Frosted Quick Crop sheet with Free / 1:1 / 4:3 / 16:9 aspect presets.
     */
    public static void showQuickCropDialog(@NonNull Context context, @NonNull Bitmap source, @NonNull String baseName) {
        if (source.isRecycled()) return;
        final Bitmap workingCopy = source.copy(Bitmap.Config.ARGB_8888, false);
        if (workingCopy == null) return;

        QuickLookSheet.GlassSheet sheet = QuickLookSheet.createSheet(
                context, context.getString(R.string.peek_crop_title), "");
        float d = context.getResources().getDisplayMetrics().density;

        LinearLayout wrap = new LinearLayout(context);
        wrap.setOrientation(LinearLayout.VERTICAL);

        FrameLayout stage = new FrameLayout(context);
        int stageH = Math.round(280 * d);
        stage.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, stageH));
        stage.setBackgroundColor(0xFF0E1217);

        ImageView img = new ImageView(context);
        img.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        img.setScaleType(ImageView.ScaleType.FIT_CENTER);
        img.setImageBitmap(workingCopy);
        stage.addView(img);

        CropOverlayView cropView = new CropOverlayView(context);
        cropView.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        stage.addView(cropView);
        wrap.addView(stage);

        // Aspect ratio pills
        LinearLayout ratios = new LinearLayout(context);
        ratios.setOrientation(LinearLayout.HORIZONTAL);
        ratios.setGravity(Gravity.CENTER);
        ratios.setPadding(0, Math.round(10 * d), 0, 0);
        String[] names = new String[]{"Free", "1:1", "4:3", "16:9"};
        float[] vals = new float[]{0f, 1f, 4f / 3f, 16f / 9f};
        for (int i = 0; i < names.length; i++) {
            final float ratio = vals[i];
            TextView pill = new TextView(context);
            pill.setText(names[i]);
            pill.setTextColor(0xF0FFFFFF);
            pill.setTextSize(12f);
            pill.setGravity(Gravity.CENTER);
            pill.setBackgroundResource(R.drawable.bg_glass_action_pill);
            pill.setPadding(Math.round(14 * d), Math.round(6 * d), Math.round(14 * d), Math.round(6 * d));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.setMarginStart(Math.round(8 * d));
            pill.setLayoutParams(lp);
            pill.setOnClickListener(v -> cropView.setAspectRatio(ratio));
            ratios.addView(pill);
        }
        wrap.addView(ratios);
        sheet.body.addView(wrap);

        sheet.addActionIcon(R.drawable.ic_action_share, context.getString(R.string.files_menu_share), true, () -> {
            Bitmap cropped = cropFromImageView(workingCopy, img, cropView.getCropRect());
            if (cropped != null) {
                shareBitmapFile(context, cropped, "crop_" + System.currentTimeMillis() + ".jpg",
                        Bitmap.CompressFormat.JPEG, 92, "image/jpeg");
                if (cropped != workingCopy && !cropped.isRecycled()) cropped.recycle();
                sheet.dialog.dismiss();
            }
        });
        sheet.addActionIcon(R.drawable.ic_smart_save, context.getString(R.string.peek_crop_save), false, () -> {
            Bitmap cropped = cropFromImageView(workingCopy, img, cropView.getCropRect());
            if (cropped != null) {
                saveAndShareVideoSnapshot(context, cropped, baseName);
                if (cropped != workingCopy && !cropped.isRecycled()) cropped.recycle();
                sheet.dialog.dismiss();
            }
        });
        sheet.dialog.setOnDismissListener(d1 -> {
            img.setImageDrawable(null);
            if (!workingCopy.isRecycled()) workingCopy.recycle();
        });
        sheet.show();
    }

    @Nullable
    private static Bitmap cropFromImageView(@NonNull Bitmap source, @NonNull ImageView img, @NonNull RectF overlayRect) {
        if (img.getWidth() <= 0 || img.getHeight() <= 0) return null;
        float[] vals = new float[9];
        img.getImageMatrix().getValues(vals);
        float scaleX = vals[Matrix.MSCALE_X];
        float scaleY = vals[Matrix.MSCALE_Y];
        float transX = vals[Matrix.MTRANS_X];
        float transY = vals[Matrix.MTRANS_Y];
        if (scaleX <= 0f || scaleY <= 0f) return null;

        int left = Math.max(0, Math.min(source.getWidth() - 1, Math.round((overlayRect.left - transX) / scaleX)));
        int top = Math.max(0, Math.min(source.getHeight() - 1, Math.round((overlayRect.top - transY) / scaleY)));
        int right = Math.max(left + 1, Math.min(source.getWidth(), Math.round((overlayRect.right - transX) / scaleX)));
        int bottom = Math.max(top + 1, Math.min(source.getHeight(), Math.round((overlayRect.bottom - transY) / scaleY)));
        return Bitmap.createBitmap(source, left, top, right - left, bottom - top);
    }

    private static final class CropOverlayView extends View {
        private final RectF rect = new RectF();
        private final Paint dimPaint = new Paint();
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint handlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private boolean initialized = false;
        private int activeCorner = -1; // 0=TL, 1=TR, 2=BL, 3=BR, 4=MOVE
        private float lastX, lastY;

        CropOverlayView(@NonNull Context context) {
            super(context);
            dimPaint.setColor(0x88000000);
            borderPaint.setColor(0xF0FFFFFF);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(2f * getResources().getDisplayMetrics().density);
            handlePaint.setColor(0xFFFFFFFF);
            handlePaint.setStyle(Paint.Style.FILL);
        }

        @NonNull
        RectF getCropRect() {
            return new RectF(rect);
        }

        void setAspectRatio(float aspect) {
            if (getWidth() <= 0 || getHeight() <= 0) return;
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            if (aspect <= 0f) {
                rect.set(getWidth() * 0.12f, getHeight() * 0.12f, getWidth() * 0.88f, getHeight() * 0.88f);
            } else {
                float maxW = getWidth() * 0.80f;
                float maxH = getHeight() * 0.80f;
                float w = maxW;
                float h = w / aspect;
                if (h > maxH) {
                    h = maxH;
                    w = h * aspect;
                }
                rect.set(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f);
            }
            invalidate();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            if (w <= 0 || h <= 0) return;
            if (!initialized) {
                initialized = true;
                rect.set(w * 0.12f, h * 0.12f, w * 0.88f, h * 0.88f);
            } else if (oldw > 0 && oldh > 0) {
                float sx = (float) w / oldw;
                float sy = (float) h / oldh;
                rect.set(
                        Math.max(0f, Math.min(w, rect.left * sx)),
                        Math.max(0f, Math.min(h, rect.top * sy)),
                        Math.max(0f, Math.min(w, rect.right * sx)),
                        Math.max(0f, Math.min(h, rect.bottom * sy)));
            }
        }

        @Override
        protected void onDraw(@NonNull Canvas canvas) {
            super.onDraw(canvas);
            canvas.drawRect(0, 0, getWidth(), rect.top, dimPaint);
            canvas.drawRect(0, rect.bottom, getWidth(), getHeight(), dimPaint);
            canvas.drawRect(0, rect.top, rect.left, rect.bottom, dimPaint);
            canvas.drawRect(rect.right, rect.top, getWidth(), rect.bottom, dimPaint);
            canvas.drawRect(rect, borderPaint);
            float r = 7f * getResources().getDisplayMetrics().density;
            canvas.drawCircle(rect.left, rect.top, r, handlePaint);
            canvas.drawCircle(rect.right, rect.top, r, handlePaint);
            canvas.drawCircle(rect.left, rect.bottom, r, handlePaint);
            canvas.drawCircle(rect.right, rect.bottom, r, handlePaint);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            float x = event.getX();
            float y = event.getY();
            float hit = 36f * getResources().getDisplayMetrics().density;
            float minSize = 60f * getResources().getDisplayMetrics().density;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    lastX = x;
                    lastY = y;
                    if (Math.hypot(x - rect.left, y - rect.top) < hit) activeCorner = 0;
                    else if (Math.hypot(x - rect.right, y - rect.top) < hit) activeCorner = 1;
                    else if (Math.hypot(x - rect.left, y - rect.bottom) < hit) activeCorner = 2;
                    else if (Math.hypot(x - rect.right, y - rect.bottom) < hit) activeCorner = 3;
                    else if (rect.contains(x, y)) activeCorner = 4;
                    else activeCorner = -1;
                    return activeCorner >= 0;
                case MotionEvent.ACTION_MOVE:
                    float dx = x - lastX;
                    float dy = y - lastY;
                    lastX = x;
                    lastY = y;
                    if (activeCorner == 0) {
                        rect.left = Math.max(0, Math.min(rect.right - minSize, rect.left + dx));
                        rect.top = Math.max(0, Math.min(rect.bottom - minSize, rect.top + dy));
                    } else if (activeCorner == 1) {
                        rect.right = Math.min(getWidth(), Math.max(rect.left + minSize, rect.right + dx));
                        rect.top = Math.max(0, Math.min(rect.bottom - minSize, rect.top + dy));
                    } else if (activeCorner == 2) {
                        rect.left = Math.max(0, Math.min(rect.right - minSize, rect.left + dx));
                        rect.bottom = Math.min(getHeight(), Math.max(rect.top + minSize, rect.bottom + dy));
                    } else if (activeCorner == 3) {
                        rect.right = Math.min(getWidth(), Math.max(rect.left + minSize, rect.right + dx));
                        rect.bottom = Math.min(getHeight(), Math.max(rect.top + minSize, rect.bottom + dy));
                    } else if (activeCorner == 4) {
                        float w = rect.width();
                        float h = rect.height();
                        float nl = Math.max(0, Math.min(getWidth() - w, rect.left + dx));
                        float nt = Math.max(0, Math.min(getHeight() - h, rect.top + dy));
                        rect.set(nl, nt, nl + w, nt + h);
                    }
                    invalidate();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    activeCorner = -1;
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }
    }
}
