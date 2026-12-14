package fr.neamar.kiss.command;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.concurrent.atomic.AtomicBoolean;

import fr.neamar.kiss.R;
import fr.neamar.kiss.dataprovider.simpleprovider.FilesProvider;
import fr.neamar.kiss.utils.ClipboardUtils;
import fr.neamar.kiss.utils.Log;

/**
 * Zero-cloud, single-file local Wi-Fi HTTP beam server.
 * Streams a single file directly over LAN in 16KB chunks and shuts down immediately
 * when the user closes the dialog (or after 3 minutes). Zero background services.
 */
public final class FileBeamServer {
    private static final String TAG = "FileBeamServer";
    private static final int SOCKET_TIMEOUT_MS = 180_000;

    private final File file;
    private final String mimeType;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private ServerSocket serverSocket;

    private FileBeamServer(@NonNull File file, @NonNull String mimeType) {
        this.file = file;
        this.mimeType = mimeType;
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
        FileBeamServer server = new FileBeamServer(file, mimeType);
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
        ClipboardUtils.setClipboard(context, url);

        fr.neamar.kiss.ui.QuickLookSheet.GlassSheet sheet = fr.neamar.kiss.ui.QuickLookSheet.createSheet(
                context,
                context.getString(R.string.files_menu_beam),
                file.getName() + " • " + FilesProvider.formatFileSize(file.length()));

        TextView urlCard = new TextView(context);
        urlCard.setText(url);
        urlCard.setTypeface(Typeface.MONOSPACE);
        urlCard.setTextColor(0xF0FFFFFF);
        urlCard.setTextSize(14f);
        urlCard.setTextIsSelectable(true);
        int pad = Math.round(16 * context.getResources().getDisplayMetrics().density);
        urlCard.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(0x4D000000);
        bg.setStroke(Math.round(context.getResources().getDisplayMetrics().density), 0x1AFFFFFF);
        bg.setCornerRadius(Math.round(18 * context.getResources().getDisplayMetrics().density));
        urlCard.setBackground(bg);
        sheet.body.addView(urlCard);

        sheet.addActionPill(context.getString(R.string.files_beam_copy_url), true, () -> {
            ClipboardUtils.setClipboard(context, url);
            Toast.makeText(context, R.string.files_beam_copied, Toast.LENGTH_SHORT).show();
        });
        sheet.addActionPill(context.getString(android.R.string.cancel), false, () -> {
            server.stop();
            sheet.dialog.dismiss();
        });
        sheet.dialog.setOnDismissListener(d -> server.stop());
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
            try (Socket client = serverSocket.accept()) {
                handleClient(client);
            } catch (IOException e) {
                if (running.get()) {
                    Log.d(TAG, "Beam server closed/timed out");
                }
                break;
            }
        }
        stop();
    }

    private void handleClient(@NonNull Socket client) throws IOException {
        client.setSoTimeout(15_000);
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(client.getInputStream(), StandardCharsets.US_ASCII));
        String requestLine = reader.readLine();
        if (requestLine == null) {
            return;
        }
        // Drain request headers
        String line;
        while ((line = reader.readLine()) != null && !line.isEmpty()) {
            // consume
        }

        OutputStream out = client.getOutputStream();
        String safeName = file.getName().replace("\"", "_");
        String contentType = mimeType.isEmpty() || "*/*".equals(mimeType)
                ? "application/octet-stream" : mimeType;
        String headers = "HTTP/1.1 200 OK\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + file.length() + "\r\n"
                + "Content-Disposition: attachment; filename=\"" + safeName + "\"\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.UTF_8));

        if (!requestLine.startsWith("HEAD ")) {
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

    @Nullable
    private static String findLocalIpv4() {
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
