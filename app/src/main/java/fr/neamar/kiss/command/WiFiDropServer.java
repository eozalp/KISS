package fr.neamar.kiss.command;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import fr.neamar.kiss.KissApplication;
import fr.neamar.kiss.R;
import fr.neamar.kiss.dataprovider.ProviderName;
import fr.neamar.kiss.ui.QuickLookSheet;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.QrCodeEncoder;

/**
 * Zero-cloud Two-Way Wi-Fi Drop (.drop) + Live Two-Way Text Bridge.
 * - Upload files from laptop/phone straight into Download/ (16KB chunked streaming).
 * - Send text from laptop straight to phone's clipboard, and push phone's clipboard to laptop.
 * - Shuts down immediately when the glass sheet closes. Zero background services.
 */
public final class WiFiDropServer {
    private static final String TAG = "WiFiDropServer";
    private static final int SOCKET_TIMEOUT_MS = 300_000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private final Context appContext;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicInteger receivedCount = new AtomicInteger(0);
    private volatile String phoneTextBridge = "";
    private ServerSocket serverSocket;
    private TextView statusView;

    private WiFiDropServer(@NonNull Context context) {
        this.appContext = context.getApplicationContext();
    }

    public static void showDropSheet(@NonNull Context context) {
        String ip = FileBeamServer.findLocalIpv4();
        if (ip == null) {
            Toast.makeText(context, R.string.nerve_ip_none, Toast.LENGTH_SHORT).show();
            return;
        }
        WiFiDropServer server = new WiFiDropServer(context);
        String initialClip = ClipboardUtils.getClipboardText(context);
        if (initialClip != null) {
            server.phoneTextBridge = initialClip;
        }
        int port = server.start();
        if (port <= 0) {
            Toast.makeText(context, R.string.files_beam_failed, Toast.LENGTH_SHORT).show();
            return;
        }

        String url = "http://" + ip + ":" + port + "/";
        ClipboardUtils.setClipboard(context, url);

        QuickLookSheet.GlassSheet sheet = QuickLookSheet.createSheet(
                context,
                context.getString(R.string.drop_title),
                context.getString(R.string.drop_subtitle));

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setGravity(Gravity.CENTER_HORIZONTAL);

        float density = context.getResources().getDisplayMetrics().density;
        int qrPx = Math.round(188 * density);
        Bitmap qrBmp = QrCodeEncoder.renderBitmap(url, qrPx);
        final ImageView[] qrViewRef = new ImageView[1];
        if (qrBmp != null) {
            ImageView qrView = new ImageView(context);
            qrViewRef[0] = qrView;
            LinearLayout.LayoutParams qrLp = new LinearLayout.LayoutParams(qrPx, qrPx);
            qrLp.bottomMargin = Math.round(12 * density);
            qrView.setLayoutParams(qrLp);
            qrView.setImageBitmap(qrBmp);
            container.addView(qrView);
        }

        TextView urlCard = new TextView(context);
        urlCard.setText(url);
        urlCard.setTypeface(Typeface.MONOSPACE);
        urlCard.setTextColor(0xF0FFFFFF);
        urlCard.setTextSize(14f);
        urlCard.setGravity(Gravity.CENTER);
        urlCard.setTextIsSelectable(true);
        int pad = Math.round(12 * density);
        urlCard.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(0x4D000000);
        bg.setStroke(Math.round(density), 0x1AFFFFFF);
        bg.setCornerRadius(Math.round(16 * density));
        urlCard.setBackground(bg);
        urlCard.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        container.addView(urlCard);

        TextView status = new TextView(context);
        status.setText(context.getString(R.string.drop_waiting));
        status.setTextColor(0xB8FFFFFF);
        status.setTextSize(12f);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, Math.round(10 * density), 0, 0);
        container.addView(status);
        server.statusView = status;

        sheet.body.addView(container);
        sheet.enableLiveMinimize();

        sheet.addActionIcon(R.drawable.ic_smart_copy, context.getString(R.string.files_beam_copy_url), true, () -> {
            ClipboardUtils.setClipboard(context, url);
            Toast.makeText(context, R.string.files_beam_copied, Toast.LENGTH_SHORT).show();
        });
        sheet.addActionIcon(R.drawable.ic_smart_bolt, context.getString(R.string.drop_push_clip), false, () -> {
            String clip = ClipboardUtils.getClipboardText(context);
            server.phoneTextBridge = clip != null ? clip : "";
            Toast.makeText(context, R.string.drop_clip_pushed, Toast.LENGTH_SHORT).show();
        });
        sheet.dialog.setOnDismissListener(d -> {
            server.stop();
            if (qrViewRef[0] != null) qrViewRef[0].setImageDrawable(null);
            if (qrBmp != null && !qrBmp.isRecycled()) {
                qrBmp.recycle();
            }
        });
        sheet.show();
    }

    private int start() {
        try {
            serverSocket = new ServerSocket(0);
            serverSocket.setSoTimeout(SOCKET_TIMEOUT_MS);
            int port = serverSocket.getLocalPort();
            running.set(true);
            Thread t = new Thread(this::serveLoop, "kiss-wifi-drop");
            t.setDaemon(true);
            t.start();
            return port;
        } catch (IOException e) {
            Log.w(TAG, "Unable to start Wi-Fi Drop server", e);
            return -1;
        }
    }

    private void stop() {
        if (!running.getAndSet(false)) {
            return;
        }
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void serveLoop() {
        while (running.get() && serverSocket != null && !serverSocket.isClosed()) {
            Socket client;
            try {
                client = serverSocket.accept();
            } catch (IOException e) {
                break;
            }
            try (Socket c = client) {
                handleClient(c);
            } catch (IOException e) {
                // Single dropped/speculative browser socket must NEVER kill the drop server loop
                Log.d(TAG, "Drop client socket closed early");
            }
        }
        stop();
    }

    private void handleClient(@NonNull Socket client) throws IOException {
        client.setSoTimeout(30_000);
        BufferedInputStream in = new BufferedInputStream(client.getInputStream());
        OutputStream out = client.getOutputStream();

        String requestLine = readLineAscii(in);
        if (requestLine == null || requestLine.isEmpty()) {
            return;
        }
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) {
            return;
        }
        String method = parts[0];
        String rawPath = parts[1];

        long contentLength = 0L;
        String headerLine;
        while ((headerLine = readLineAscii(in)) != null && !headerLine.isEmpty()) {
            int colon = headerLine.indexOf(':');
            if (colon > 0) {
                String k = headerLine.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String v = headerLine.substring(colon + 1).trim();
                if ("content-length".equals(k)) {
                    try {
                        contentLength = Math.max(0L, Long.parseLong(v));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }

        if ("GET".equals(method) && ("/".equals(rawPath) || rawPath.startsWith("/?"))) {
            sendResponse(out, 200, "text/html; charset=utf-8", buildHtmlPage().getBytes(StandardCharsets.UTF_8));
        } else if ("GET".equals(method) && "/text".equals(rawPath)) {
            sendResponse(out, 200, "text/plain; charset=utf-8", phoneTextBridge.getBytes(StandardCharsets.UTF_8));
        } else if ("POST".equals(method) && "/text".equals(rawPath)) {
            int toRead = (int) Math.min(contentLength, 256 * 1024);
            byte[] data = readExact(in, toRead);
            String receivedText = new String(data, StandardCharsets.UTF_8);
            phoneTextBridge = receivedText;
            MAIN.post(() -> {
                ClipboardUtils.setClipboard(appContext, receivedText);
                Toast.makeText(appContext, R.string.drop_text_received, Toast.LENGTH_SHORT).show();
                if (statusView != null) {
                    String preview = receivedText.replace('\n', ' ').trim();
                    if (preview.length() > 42) preview = preview.substring(0, 42) + "…";
                    statusView.setText(appContext.getString(R.string.drop_status_text, preview));
                }
            });
            sendResponse(out, 200, "text/plain; charset=utf-8", "OK".getBytes(StandardCharsets.UTF_8));
        } else if ("POST".equals(method) && rawPath.startsWith("/upload")) {
            String name = extractQueryParam(rawPath, "name");
            if (name == null || name.trim().isEmpty()) {
                name = "drop_" + System.currentTimeMillis();
            }
            name = sanitizeFileName(name);
            String savedName = saveUploadedStream(in, name, contentLength);
            int count = receivedCount.incrementAndGet();
            MAIN.post(() -> {
                KissApplication.getApplication(appContext).getDataHandler().reload(ProviderName.FILES);
                if (statusView != null) {
                    statusView.setText(appContext.getString(R.string.drop_status_files, count, savedName));
                }
            });
            sendResponse(out, 200, "text/plain; charset=utf-8", savedName.getBytes(StandardCharsets.UTF_8));
        } else {
            sendResponse(out, 404, "text/plain; charset=utf-8", "Not found".getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void sendResponse(OutputStream out, int code, String contentType, byte[] body) throws IOException {
        String status = code == 200 ? "200 OK" : "404 Not Found";
        String header = "HTTP/1.1 " + status + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }

    @NonNull
    private String saveUploadedStream(@NonNull InputStream in, @NonNull String name, long contentLength) throws IOException {
        byte[] buf = new byte[16 * 1024];
        try {
            File dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
            if (!dlDir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dlDir.mkdirs();
            }
            File outFile = uniqueFile(dlDir, name);
            long remaining = contentLength;
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                while (remaining > 0) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                    if (n < 0) break;
                    fos.write(buf, 0, n);
                    remaining -= n;
                }
            }
            MediaScannerConnection.scanFile(appContext, new String[]{outFile.getAbsolutePath()}, null, null);
            return outFile.getName();
        } catch (IOException directErr) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                android.content.ContentValues values = new android.content.ContentValues();
                values.put(android.provider.MediaStore.Downloads.DISPLAY_NAME, name);
                values.put(android.provider.MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                android.net.Uri uri = appContext.getContentResolver().insert(
                        android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri != null) {
                    long remaining = contentLength;
                    try (OutputStream os = appContext.getContentResolver().openOutputStream(uri)) {
                        if (os != null) {
                            while (remaining > 0) {
                                int n = in.read(buf, 0, (int) Math.min(buf.length, remaining));
                                if (n < 0) break;
                                os.write(buf, 0, n);
                                remaining -= n;
                            }
                        }
                    }
                    return name;
                }
            }
            throw directErr;
        }
    }

    private static String readLineAscii(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') {
                if (baos.size() < 8192) {
                    baos.write(b);
                }
            }
        }
        if (b == -1 && baos.size() == 0) return null;
        return new String(baos.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static byte[] readExact(InputStream in, int len) throws IOException {
        byte[] buf = new byte[Math.max(0, len)];
        int off = 0;
        while (off < len) {
            int n = in.read(buf, off, len - off);
            if (n < 0) break;
            off += n;
        }
        return off == len ? buf : java.util.Arrays.copyOf(buf, off);
    }

    private static String extractQueryParam(String rawPath, String key) {
        int q = rawPath.indexOf('?');
        if (q < 0) return null;
        String[] pairs = rawPath.substring(q + 1).split("&");
        for (String p : pairs) {
            int eq = p.indexOf('=');
            if (eq > 0 && p.substring(0, eq).equals(key)) {
                try {
                    return URLDecoder.decode(p.substring(eq + 1), "UTF-8");
                } catch (Exception ignored) {
                }
            }
        }
        return null;
    }

    private static String sanitizeFileName(String raw) {
        String base = raw.replace('\\', '/');
        int slash = base.lastIndexOf('/');
        if (slash >= 0) base = base.substring(slash + 1);
        base = base.replaceAll("[\\r\\n\\t\\x00]", "_").trim();
        return base.isEmpty() ? "file" : base;
    }

    private static File uniqueFile(File dir, String name) {
        File candidate = new File(dir, name);
        if (!candidate.exists()) return candidate;
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            File next = new File(dir, stem + "_" + i + ext);
            if (!next.exists()) return next;
        }
        return new File(dir, stem + "_" + System.currentTimeMillis() + ext);
    }

    private static String buildHtmlPage() {
        return "<!doctype html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<title>KISS Wi-Fi Drop</title>"
                + "<style>"
                + "body{margin:0;padding:24px;font-family:-apple-system,BlinkMacSystemFont,sans-serif;"
                + "background:#0e1217;color:#f2f5f8;display:flex;justify-content:center;}"
                + ".card{width:100%;max-width:520px;background:#171d26;border:1px solid rgba(255,255,255,.1);"
                + "border-radius:22px;padding:22px;box-sizing:border-box;}"
                + "h1{margin:0 0 6px;font-size:20px;}p{margin:0 0 18px;color:#9aa7b8;font-size:13px;}"
                + ".drop{border:1.5px dashed rgba(120,210,175,.45);border-radius:16px;padding:28px 16px;"
                + "text-align:center;cursor:pointer;background:rgba(255,255,255,.02);margin-bottom:14px;}"
                + "textarea{width:100%;min-height:92px;background:#0e1217;color:#f2f5f8;border:1px solid rgba(255,255,255,.12);"
                + "border-radius:14px;padding:12px;box-sizing:border-box;font-size:14px;resize:vertical;}"
                + ".row{display:flex;gap:8px;margin-top:10px;}"
                + "button{flex:1;padding:11px 14px;border-radius:14px;border:none;font-weight:600;font-size:13px;cursor:pointer;}"
                + ".pri{background:#4f9d7d;color:#fff;}.sec{background:rgba(255,255,255,.1);color:#f2f5f8;}"
                + "#log{margin-top:12px;font-size:12px;color:#8bd6b8;white-space:pre-line;}"
                + "</style></head><body><div class='card'>"
                + "<h1>KISS Wi-Fi Drop</h1><p>Local Wi-Fi only · Zero cloud · Saves directly to Download/</p>"
                + "<div class='drop' id='dz'>Tap or drag files here to send to your phone"
                + "<input type='file' id='fi' multiple style='display:none'></div>"
                + "<div id='log'></div>"
                + "<hr style='border:none;border-top:1px solid rgba(255,255,255,.08);margin:18px 0'>"
                + "<h1 style='font-size:16px'>Two-Way Text Bridge</h1>"
                + "<textarea id='txt' placeholder='Paste a link, code, or note here…'></textarea>"
                + "<div class='row'>"
                + "<button class='pri' id='sendTxt'>Send to Phone</button>"
                + "<button class='sec' id='pullTxt'>Get from Phone</button>"
                + "</div></div><script>"
                + "const dz=document.getElementById('dz'),fi=document.getElementById('fi'),log=document.getElementById('log'),txt=document.getElementById('txt');"
                + "dz.onclick=()=>fi.click();"
                + "dz.ondragover=e=>{e.preventDefault();dz.style.borderColor='#7ce2b8';};"
                + "dz.ondragleave=()=>dz.style.borderColor='rgba(120,210,175,.45)';"
                + "dz.ondrop=e=>{e.preventDefault();dz.style.borderColor='rgba(120,210,175,.45)';uploadFiles(e.dataTransfer.files);};"
                + "fi.onchange=()=>uploadFiles(fi.files);"
                + "async function uploadFiles(files){for(const f of files){"
                + "log.textContent='Sending '+f.name+'…';"
                + "const r=await fetch('/upload?name='+encodeURIComponent(f.name),{method:'POST',body:f});"
                + "const saved=await r.text();"
                + "log.textContent='✓ Saved to Download/'+saved;}}"
                + "document.getElementById('sendTxt').onclick=async()=>{"
                + "await fetch('/text',{method:'POST',body:txt.value});log.textContent='✓ Copied to phone clipboard';};"
                + "document.getElementById('pullTxt').onclick=async()=>{"
                + "const r=await fetch('/text');txt.value=await r.text();txt.select();log.textContent='✓ Loaded phone clipboard';};"
                + "</script></body></html>";
    }
}
