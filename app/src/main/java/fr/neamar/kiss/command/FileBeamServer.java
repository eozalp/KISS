package fr.neamar.kiss.command;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.concurrent.atomic.AtomicBoolean;

import fr.neamar.kiss.R;
import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.ui.QuickLookSheet;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.Log;
import fr.neamar.kiss.utils.QrCodeEncoder;

/**
 * Zero-cloud local Wi-Fi HTTP beam server for both single files AND Folder Wi-Fi Galleries.
 * Streams files in 16KB chunks, displays a scannable offline QR code on frosted glass,
 * and shuts down immediately when the user closes the sheet (or after timeout).
 */
public final class FileBeamServer {
    private static final String TAG = "FileBeamServer";
    private static final int SOCKET_TIMEOUT_MS = 240_000;

    private final File target;
    private final String mimeType;
    private final boolean folderMode;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private ServerSocket serverSocket;

    private FileBeamServer(@NonNull File target, @NonNull String mimeType, boolean folderMode) {
        this.target = target;
        this.mimeType = mimeType;
        this.folderMode = folderMode;
    }

    public static void showBeamDialog(@NonNull Context context, @NonNull File file, @NonNull String mimeType) {
        if (!file.exists() || !file.isFile()) {
            Toast.makeText(context, R.string.files_not_found, Toast.LENGTH_SHORT).show();
            return;
        }
        String ip = findLocalIpv4();
        if (ip == null) {
            Toast.makeText(context, R.string.nerve_ip_none, Toast.LENGTH_SHORT).show();
            return;
        }
        FileBeamServer server = new FileBeamServer(file, mimeType, false);
        int port = server.start();
        if (port <= 0) {
            Toast.makeText(context, R.string.files_beam_failed, Toast.LENGTH_SHORT).show();
            return;
        }

        String encodedName;
        try {
            encodedName = URLEncoder.encode(file.getName(), "UTF-8").replace("+", "%20");
        } catch (Exception e) {
            encodedName = "file";
        }
        String url = "http://" + ip + ":" + port + "/" + encodedName;
        presentBeamSheet(context, server,
                context.getString(R.string.files_menu_beam),
                file.getName() + " • " + FilesProvider.formatFileSize(file.length()),
                url);
    }

    /**
     * Folder Wi-Fi Gallery: serves a clean local web page listing all files in a folder
     * so a laptop or another phone can browse & download multiple files over Wi-Fi.
     */
    public static void showFolderGalleryDialog(@NonNull Context context, @NonNull File folder) {
        if (!folder.exists() || !folder.isDirectory()) {
            Toast.makeText(context, R.string.files_not_found, Toast.LENGTH_SHORT).show();
            return;
        }
        String ip = findLocalIpv4();
        if (ip == null) {
            Toast.makeText(context, R.string.nerve_ip_none, Toast.LENGTH_SHORT).show();
            return;
        }
        FileBeamServer server = new FileBeamServer(folder, "*/*", true);
        int port = server.start();
        if (port <= 0) {
            Toast.makeText(context, R.string.files_beam_failed, Toast.LENGTH_SHORT).show();
            return;
        }

        String url = "http://" + ip + ":" + port + "/";
        File[] children = folder.listFiles();
        int fileCount = 0;
        if (children != null) {
            for (File c : children) {
                if (c.isFile() && !c.getName().startsWith(".")) fileCount++;
            }
        }
        presentBeamSheet(context, server,
                context.getString(R.string.files_menu_beam_folder),
                folder.getName() + " • " + fileCount + " files",
                url);
    }

    private static void presentBeamSheet(
            @NonNull Context context,
            @NonNull FileBeamServer server,
            @NonNull String title,
            @NonNull String subtitle,
            @NonNull String url) {
        ClipboardUtils.setClipboard(context, url);

        QuickLookSheet.GlassSheet sheet = QuickLookSheet.createSheet(context, title, subtitle);
        float density = context.getResources().getDisplayMetrics().density;

        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setGravity(Gravity.CENTER_HORIZONTAL);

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
        urlCard.setTextSize(13.5f);
        urlCard.setGravity(Gravity.CENTER);
        urlCard.setTextIsSelectable(true);
        int pad = Math.round(14 * density);
        urlCard.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(0x4D000000);
        bg.setStroke(Math.round(density), 0x1AFFFFFF);
        bg.setCornerRadius(Math.round(18 * density));
        urlCard.setBackground(bg);
        urlCard.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        container.addView(urlCard);
        sheet.body.addView(container);
        sheet.enableLiveMinimize();

        sheet.addActionIcon(R.drawable.ic_smart_copy, context.getString(R.string.files_beam_copy_url), true, () -> {
            ClipboardUtils.setClipboard(context, url);
            Toast.makeText(context, R.string.files_beam_copied, Toast.LENGTH_SHORT).show();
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
            Thread t = new Thread(this::serveLoop, "kiss-file-beam");
            t.setDaemon(true);
            t.start();
            return port;
        } catch (IOException e) {
            Log.w(TAG, "Unable to start beam server", e);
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
                if (running.get()) {
                    Log.d(TAG, "Beam server closed/timed out");
                }
                break;
            }
            try (Socket c = client) {
                handleClient(c);
            } catch (IOException e) {
                // Single dropped/speculative browser socket must NEVER kill the server loop
                Log.d(TAG, "Client socket closed early");
            }
        }
        stop();
    }

    private void handleClient(@NonNull Socket client) throws IOException {
        client.setSoTimeout(20_000);
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
        String requestLine = reader.readLine();
        if (requestLine == null) {
            return;
        }
        String line;
        while ((line = reader.readLine()) != null && !line.isEmpty()) {
            // drain headers
        }

        OutputStream out = client.getOutputStream();
        boolean headOnly = requestLine.startsWith("HEAD ");

        if (!folderMode) {
            streamFile(out, target, mimeType, headOnly);
            return;
        }

        String[] parts = requestLine.split(" ");
        String path = parts.length >= 2 ? parts[1] : "/";
        if ("/".equals(path) || path.isEmpty()) {
            byte[] html = buildFolderHtml(target).getBytes(StandardCharsets.UTF_8);
            String headers = "HTTP/1.1 200 OK\r\n"
                    + "Content-Type: text/html; charset=utf-8\r\n"
                    + "Content-Length: " + html.length + "\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(headers.getBytes(StandardCharsets.US_ASCII));
            if (!headOnly) {
                out.write(html);
            }
            out.flush();
            return;
        }

        String requestedName = path.startsWith("/") ? path.substring(1) : path;
        int q = requestedName.indexOf('?');
        if (q >= 0) requestedName = requestedName.substring(0, q);
        try {
            requestedName = URLDecoder.decode(requestedName, "UTF-8");
        } catch (Exception ignored) {
        }
        File candidate = new File(target, requestedName);
        String canonicalBase = target.getCanonicalPath() + File.separator;
        if (!candidate.exists() || !candidate.isFile()
                || !candidate.getCanonicalPath().startsWith(canonicalBase)) {
            byte[] nf = "Not found".getBytes(StandardCharsets.UTF_8);
            String headers = "HTTP/1.1 404 Not Found\r\nContent-Length: " + nf.length + "\r\nConnection: close\r\n\r\n";
            out.write(headers.getBytes(StandardCharsets.US_ASCII));
            out.write(nf);
            out.flush();
            return;
        }
        streamFile(out, candidate, "application/octet-stream", headOnly);
    }

    private static void streamFile(
            @NonNull OutputStream out,
            @NonNull File file,
            @NonNull String mimeType,
            boolean headOnly) throws IOException {
        String safeName = file.getName().replace("\"", "_");
        String contentType = mimeType.isEmpty() || "*/*".equals(mimeType)
                ? "application/octet-stream" : mimeType;
        String headers = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + file.length() + "\r\n"
                + "Content-Disposition: attachment; filename=\"" + safeName + "\"\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.UTF_8));

        if (!headOnly) {
            byte[] buffer = new byte[16 * 1024];
            try (BufferedInputStream in = new BufferedInputStream(new FileInputStream(file))) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
            }
        }
        out.flush();
    }

    @NonNull
    private static String buildFolderHtml(@NonNull File folder) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!doctype html><html><head><meta charset='utf-8'>")
                .append("<meta name='viewport' content='width=device-width,initial-scale=1'>")
                .append("<title>").append(escapeHtml(folder.getName())).append(" — KISS Gallery</title>")
                .append("<style>body{margin:0;padding:24px;font-family:-apple-system,BlinkMacSystemFont,sans-serif;")
                .append("background:#0e1217;color:#f2f5f8;}h1{font-size:20px;margin:0 0 16px;}")
                .append(".list{max-width:680px;margin:0 auto;display:flex;flex-direction:column;gap:8px;}")
                .append("a.item{display:flex;justify-content:space-between;align-items:center;padding:13px 16px;")
                .append("background:#171d26;border:1px solid rgba(255,255,255,.09);border-radius:14px;")
                .append("color:#f2f5f8;text-decoration:none;}a.item:hover{background:#1f2733;}")
                .append(".meta{color:#8fa0b5;font-size:12px;margin-left:12px;white-space:nowrap;}</style></head><body><div class='list'>")
                .append("<h1>").append(escapeHtml(folder.getName())).append("</h1>");
        File[] children = folder.listFiles();
        if (children != null) {
            Arrays.sort(children, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
            for (File f : children) {
                if (!f.isFile() || f.getName().startsWith(".")) continue;
                String href;
                try {
                    href = "/" + URLEncoder.encode(f.getName(), "UTF-8").replace("+", "%20");
                } catch (Exception e) {
                    continue;
                }
                sb.append("<a class='item' href='").append(href).append("'><span>")
                        .append(escapeHtml(f.getName())).append("</span><span class='meta'>")
                        .append(FilesProvider.formatFileSize(f.length())).append("</span></a>");
            }
        }
        sb.append("</div></body></html>");
        return sb.toString();
    }

    @NonNull
    private static String escapeHtml(@NonNull String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    @Nullable
    public static String findLocalIpv4() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            while (ifaces != null && ifaces.hasMoreElements()) {
                NetworkInterface iface = ifaces.nextElement();
                if (!iface.isUp() || iface.isLoopback()) {
                    continue;
                }
                Enumeration<InetAddress> addrs = iface.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
