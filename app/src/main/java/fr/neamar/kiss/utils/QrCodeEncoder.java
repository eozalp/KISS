package fr.neamar.kiss.utils;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import fr.neamar.kiss.R;
import fr.neamar.kiss.ui.QuickLookSheet;

/**
 * Pure-Java, zero-dependency ISO/IEC 18004 QR Code encoder (Byte mode, EC-L, Versions 1..10).
 * Supports up to 271 UTF-8 bytes — ideal for Wi-Fi Beam/Drop URLs, links, clipboard text, and vCards.
 */
public final class QrCodeEncoder {
    private static final int[] TOTAL_CODEWORDS = {
            0, 26, 44, 70, 100, 134, 172, 196, 242, 292, 346
    };
    private static final int[] EC_CODEWORDS_PER_BLOCK = {
            0, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18
    };
    private static final int[] NUM_BLOCKS_L = {
            0, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4
    };
    private static final int[] MAX_DATA_BYTES_L = {
            0, 17, 32, 53, 78, 106, 134, 154, 192, 230, 271
    };
    private static final int[][] ALIGN_POSITIONS = {
            {}, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34},
            {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50}
    };
    // Precomputed 15-bit format strings for EC-L (01) and masks 0..7 (with XOR 0x5412 already applied)
    private static final int[] FORMAT_BITS_L = {
            0x77C4, 0x72F3, 0x7DAA, 0x789D, 0x662F, 0x6318, 0x6C41, 0x6976
    };
    // Precomputed 18-bit version info for versions 7..10
    private static final int[] VERSION_BITS = {
            0, 0, 0, 0, 0, 0, 0, 0x07C94, 0x085BC, 0x09A99, 0x0A4D3
    };

    private static final int[] GF_EXP = new int[512];
    private static final int[] GF_LOG = new int[256];

    static {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            GF_EXP[i] = x;
            GF_LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) {
                x ^= 0x11D;
            }
        }
        for (int i = 255; i < 512; i++) {
            GF_EXP[i] = GF_EXP[i - 255];
        }
    }

    private QrCodeEncoder() {
    }

    @Nullable
    public static boolean[][] encode(@NonNull String text) {
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        int version = -1;
        for (int v = 1; v <= 10; v++) {
            if (payload.length <= MAX_DATA_BYTES_L[v]) {
                version = v;
                break;
            }
        }
        if (version < 0) {
            // Truncate cleanly if payload exceeds Version 10 capacity
            payload = Arrays.copyOf(payload, MAX_DATA_BYTES_L[10]);
            version = 10;
        }

        int totalCw = TOTAL_CODEWORDS[version];
        int ecPerBlock = EC_CODEWORDS_PER_BLOCK[version];
        int numBlocks = NUM_BLOCKS_L[version];
        int dataCw = totalCw - (ecPerBlock * numBlocks);

        // 1. Build bit stream: Mode 0100 (Byte), Char count (8 bits for V1..V9, 16 bits for V10)
        int[] bits = new int[dataCw * 8];
        int bitPos = 0;
        bitPos = appendBits(bits, bitPos, 0b0100, 4);
        int lenBits = version >= 10 ? 16 : 8;
        bitPos = appendBits(bits, bitPos, payload.length, lenBits);
        for (byte b : payload) {
            bitPos = appendBits(bits, bitPos, b & 0xFF, 8);
        }
        // Terminator (up to 4 zero bits)
        int term = Math.min(4, bits.length - bitPos);
        bitPos += term;
        // Pad to byte boundary
        while ((bitPos & 7) != 0) {
            bitPos++;
        }
        byte[] dataBytes = new byte[dataCw];
        for (int i = 0; i < bitPos / 8; i++) {
            int val = 0;
            for (int b = 0; b < 8; b++) {
                val = (val << 1) | bits[i * 8 + b];
            }
            dataBytes[i] = (byte) val;
        }
        int padIdx = 0;
        for (int i = bitPos / 8; i < dataCw; i++) {
            dataBytes[i] = (byte) ((padIdx++ & 1) == 0 ? 0xEC : 0x11);
        }

        // 2. Split into RS blocks & interleave
        int shortBlockLen = dataCw / numBlocks;
        int numLongBlocks = dataCw % numBlocks;
        int numShortBlocks = numBlocks - numLongBlocks;
        byte[][] dataBlocks = new byte[numBlocks][];
        byte[][] ecBlocks = new byte[numBlocks][];
        int offset = 0;
        for (int i = 0; i < numBlocks; i++) {
            int len = shortBlockLen + (i >= numShortBlocks ? 1 : 0);
            dataBlocks[i] = Arrays.copyOfRange(dataBytes, offset, offset + len);
            offset += len;
            ecBlocks[i] = computeReedSolomon(dataBlocks[i], ecPerBlock);
        }

        byte[] interleaved = new byte[totalCw];
        int pos = 0;
        int maxDataLen = shortBlockLen + (numLongBlocks > 0 ? 1 : 0);
        for (int i = 0; i < maxDataLen; i++) {
            for (int b = 0; b < numBlocks; b++) {
                if (i < dataBlocks[b].length) {
                    interleaved[pos++] = dataBlocks[b][i];
                }
            }
        }
        for (int i = 0; i < ecPerBlock; i++) {
            for (int b = 0; b < numBlocks; b++) {
                interleaved[pos++] = ecBlocks[b][i];
            }
        }

        // 3. Draw function patterns
        int size = 17 + 4 * version;
        boolean[][] modules = new boolean[size][size];
        boolean[][] isFunction = new boolean[size][size];

        drawFinderPattern(modules, isFunction, 0, 0);
        drawFinderPattern(modules, isFunction, size - 7, 0);
        drawFinderPattern(modules, isFunction, 0, size - 7);

        // Timing patterns
        for (int i = 8; i < size - 8; i++) {
            boolean dark = (i & 1) == 0;
            modules[6][i] = dark;
            isFunction[6][i] = true;
            modules[i][6] = dark;
            isFunction[i][6] = true;
        }

        // Alignment patterns
        int[] aligns = ALIGN_POSITIONS[version];
        for (int r : aligns) {
            for (int c : aligns) {
                if ((r == 6 && c == 6) || (r == 6 && c == size - 7) || (r == size - 7 && c == 6)) {
                    continue;
                }
                drawAlignmentPattern(modules, isFunction, c, r);
            }
        }

        // Reserve format info & dark module
        reserveFormatInfo(isFunction, size);
        modules[size - 8][8] = true;
        isFunction[size - 8][8] = true;

        if (version >= 7) {
            drawVersionInfo(modules, isFunction, size, VERSION_BITS[version]);
        }

        // 4. Place data bits in zigzag columns
        int bitIdx = 0;
        int totalBits = interleaved.length * 8;
        boolean upward = true;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) {
                right = 5;
            }
            for (int vert = 0; vert < size; vert++) {
                int y = upward ? (size - 1 - vert) : vert;
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    if (!isFunction[y][x]) {
                        boolean dark = false;
                        if (bitIdx < totalBits) {
                            dark = ((interleaved[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) != 0;
                            bitIdx++;
                        }
                        modules[y][x] = dark;
                    }
                }
            }
            upward = !upward;
        }

        // 5. Pick best mask (0..7) by penalty score
        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        boolean[][] bestModules = null;
        for (int mask = 0; mask < 8; mask++) {
            boolean[][] candidate = copyMatrix(modules);
            applyMask(candidate, isFunction, mask);
            drawFormatInfo(candidate, size, FORMAT_BITS_L[mask]);
            int penalty = computePenalty(candidate);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bestMask = mask;
                bestModules = candidate;
            }
        }
        return bestModules;
    }

    @Nullable
    public static Bitmap renderBitmap(@NonNull String text, int sizePx) {
        boolean[][] matrix = encode(text);
        if (matrix == null) {
            return null;
        }
        int n = matrix.length;
        int quiet = 4;
        int total = n + quiet * 2;
        int outSize = Math.max(sizePx, total * 4);
        Bitmap bmp = Bitmap.createBitmap(outSize, outSize, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bmp);

        Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
        bg.setColor(0xFFFFFFFF);
        float radius = outSize * 0.06f;
        canvas.drawRoundRect(new RectF(0, 0, outSize, outSize), radius, radius, bg);

        Paint fg = new Paint();
        fg.setColor(0xFF111318);
        fg.setAntiAlias(false);

        float cell = (float) outSize / total;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                if (matrix[y][x]) {
                    float l = (x + quiet) * cell;
                    float t = (y + quiet) * cell;
                    canvas.drawRect(l, t, l + cell + 0.5f, t + cell + 0.5f, fg);
                }
            }
        }
        return bmp;
    }

    public static void showQrSheet(@NonNull Context context, @NonNull String title, @NonNull String content) {
        String trimmed = content.trim();
        if (trimmed.isEmpty()) {
            Toast.makeText(context, R.string.qr_empty_toast, Toast.LENGTH_SHORT).show();
            return;
        }
        int px = Math.round(240 * context.getResources().getDisplayMetrics().density);
        Bitmap qrBmp = renderBitmap(trimmed, px);
        if (qrBmp == null) {
            return;
        }

        QuickLookSheet.GlassSheet sheet = QuickLookSheet.createSheet(context, title, "");

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Math.round(12 * context.getResources().getDisplayMetrics().density);
        container.setPadding(pad, pad, pad, pad);

        ImageView qrView = new ImageView(context);
        qrView.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        qrView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrView.setImageBitmap(qrBmp);
        container.addView(qrView);

        TextView caption = new TextView(context);
        caption.setText(trimmed.length() > 140 ? trimmed.substring(0, 140) + "…" : trimmed);
        caption.setTextColor(0xCCFFFFFF);
        caption.setTextSize(12f);
        caption.setGravity(Gravity.CENTER);
        caption.setTextIsSelectable(true);
        caption.setPadding(0, pad, 0, 0);
        container.addView(caption);

        sheet.body.addView(container);
        sheet.enableLiveMinimize();

        sheet.addActionIcon(R.drawable.ic_smart_copy, context.getString(R.string.files_peek_copy), true, () -> {
            ClipboardUtils.setClipboard(context, trimmed);
            Toast.makeText(context, R.string.files_peek_copied, Toast.LENGTH_SHORT).show();
        });
        sheet.addActionIcon(R.drawable.ic_action_share, context.getString(R.string.files_menu_share), false, () ->
                shareBitmap(context, qrBmp, "kiss_qr.png"));
        sheet.dialog.setOnDismissListener(d -> {
            qrView.setImageDrawable(null);
            if (!qrBmp.isRecycled()) {
                qrBmp.recycle();
            }
        });
        sheet.show();
    }

    public static void shareBitmap(@NonNull Context context, @NonNull Bitmap bitmap, @NonNull String fileName) {
        final Context appCtx = context.getApplicationContext();
        final Bitmap copy = bitmap.copy(Bitmap.Config.ARGB_8888, false);
        if (copy == null) return;
        new Thread(() -> {
            try {
                File outFile = new File(appCtx.getCacheDir(), fileName);
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    copy.compress(Bitmap.CompressFormat.PNG, 100, fos);
                }
                Uri uri = FileProvider.getUriForFile(appCtx, appCtx.getPackageName() + ".fileprovider", outFile);
                Intent intent = new Intent(Intent.ACTION_SEND);
                intent.setType("image/png");
                intent.putExtra(Intent.EXTRA_STREAM, uri);
                intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Intent chooser = Intent.createChooser(intent, appCtx.getString(R.string.files_menu_share));
                chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
                    try {
                        appCtx.startActivity(chooser);
                    } catch (Exception e) {
                        Toast.makeText(appCtx, R.string.files_no_app, Toast.LENGTH_SHORT).show();
                    }
                });
            } catch (Exception e) {
                new android.os.Handler(android.os.Looper.getMainLooper()).post(() ->
                        Toast.makeText(appCtx, R.string.files_no_app, Toast.LENGTH_SHORT).show());
            } finally {
                if (!copy.isRecycled()) {
                    copy.recycle();
                }
            }
        }, "kiss-qr-share").start();
    }

    private static int appendBits(int[] bits, int pos, int val, int count) {
        for (int i = count - 1; i >= 0; i--) {
            bits[pos++] = (val >>> i) & 1;
        }
        return pos;
    }

    private static byte[] computeReedSolomon(byte[] data, int ecCount) {
        int[] gen = new int[ecCount + 1];
        gen[0] = 1;
        for (int i = 0; i < ecCount; i++) {
            int root = GF_EXP[i];
            for (int j = i + 1; j >= 1; j--) {
                gen[j] = gen[j] ^ gfMul(gen[j - 1], root);
            }
        }
        int[] rem = new int[ecCount];
        for (byte b : data) {
            int factor = (b & 0xFF) ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, ecCount - 1);
            rem[ecCount - 1] = 0;
            for (int j = 0; j < ecCount; j++) {
                rem[j] ^= gfMul(gen[j + 1], factor);
            }
        }
        byte[] out = new byte[ecCount];
        for (int i = 0; i < ecCount; i++) {
            out[i] = (byte) rem[i];
        }
        return out;
    }

    private static int gfMul(int a, int b) {
        if (a == 0 || b == 0) {
            return 0;
        }
        return GF_EXP[GF_LOG[a] + GF_LOG[b]];
    }

    private static void drawFinderPattern(boolean[][] modules, boolean[][] isFunc, int x0, int y0) {
        int size = modules.length;
        for (int dy = -1; dy <= 7; dy++) {
            for (int dx = -1; dx <= 7; dx++) {
                int x = x0 + dx;
                int y = y0 + dy;
                if (x < 0 || y < 0 || x >= size || y >= size) {
                    continue;
                }
                boolean dark = (dx >= 0 && dx <= 6 && dy >= 0 && dy <= 6)
                        && (dx == 0 || dx == 6 || dy == 0 || dy == 6
                        || (dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4));
                modules[y][x] = dark;
                isFunc[y][x] = true;
            }
        }
    }

    private static void drawAlignmentPattern(boolean[][] modules, boolean[][] isFunc, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int dist = Math.max(Math.abs(dx), Math.abs(dy));
                modules[cy + dy][cx + dx] = (dist != 1);
                isFunc[cy + dy][cx + dx] = true;
            }
        }
    }

    private static void reserveFormatInfo(boolean[][] isFunc, int size) {
        for (int i = 0; i <= 8; i++) {
            isFunc[8][i] = true;
            isFunc[i][8] = true;
        }
        for (int i = size - 8; i < size; i++) {
            isFunc[8][i] = true;
            isFunc[i][8] = true;
        }
    }

    private static void drawFormatInfo(boolean[][] modules, int size, int formatBits) {
        for (int i = 0; i <= 5; i++) {
            modules[8][i] = ((formatBits >>> (14 - i)) & 1) != 0;
        }
        modules[8][7] = ((formatBits >>> 8) & 1) != 0;
        modules[8][8] = ((formatBits >>> 7) & 1) != 0;
        modules[7][8] = ((formatBits >>> 6) & 1) != 0;
        for (int i = 9; i < 15; i++) {
            modules[14 - i][8] = ((formatBits >>> (14 - i)) & 1) != 0;
        }
        for (int i = 0; i < 8; i++) {
            modules[8][size - 1 - i] = ((formatBits >>> i) & 1) != 0;
        }
        for (int i = 8; i < 15; i++) {
            modules[size - 15 + i][8] = ((formatBits >>> i) & 1) != 0;
        }
    }

    private static void drawVersionInfo(boolean[][] modules, boolean[][] isFunc, int size, int bits) {
        for (int i = 0; i < 18; i++) {
            boolean dark = ((bits >>> i) & 1) != 0;
            int a = size - 11 + (i % 3);
            int b = i / 3;
            modules[b][a] = dark;
            isFunc[b][a] = true;
            modules[a][b] = dark;
            isFunc[a][b] = true;
        }
    }

    private static void applyMask(boolean[][] modules, boolean[][] isFunc, int mask) {
        int size = modules.length;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                if (isFunc[y][x]) {
                    continue;
                }
                boolean flip;
                switch (mask) {
                    case 0: flip = ((x + y) % 2) == 0; break;
                    case 1: flip = (y % 2) == 0; break;
                    case 2: flip = (x % 3) == 0; break;
                    case 3: flip = ((x + y) % 3) == 0; break;
                    case 4: flip = (((y / 2) + (x / 3)) % 2) == 0; break;
                    case 5: flip = (((x * y) % 2) + ((x * y) % 3)) == 0; break;
                    case 6: flip = ((((x * y) % 2) + ((x * y) % 3)) % 2) == 0; break;
                    default: flip = ((((x + y) % 2) + ((x * y) % 3)) % 2) == 0; break;
                }
                if (flip) {
                    modules[y][x] = !modules[y][x];
                }
            }
        }
    }

    private static int computePenalty(boolean[][] m) {
        int n = m.length;
        int penalty = 0;
        for (int y = 0; y < n; y++) {
            int run = 1;
            for (int x = 1; x < n; x++) {
                if (m[y][x] == m[y][x - 1]) {
                    run++;
                    if (run == 5) penalty += 3;
                    else if (run > 5) penalty++;
                } else {
                    run = 1;
                }
            }
        }
        for (int x = 0; x < n; x++) {
            int run = 1;
            for (int y = 1; y < n; y++) {
                if (m[y][x] == m[y - 1][x]) {
                    run++;
                    if (run == 5) penalty += 3;
                    else if (run > 5) penalty++;
                } else {
                    run = 1;
                }
            }
        }
        for (int y = 0; y < n - 1; y++) {
            for (int x = 0; x < n - 1; x++) {
                boolean c = m[y][x];
                if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) {
                    penalty += 3;
                }
            }
        }
        return penalty;
    }

    private static boolean[][] copyMatrix(boolean[][] src) {
        boolean[][] out = new boolean[src.length][];
        for (int i = 0; i < src.length; i++) {
            out[i] = Arrays.copyOf(src[i], src[i].length);
        }
        return out;
    }
}
