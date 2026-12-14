package io.signaltrail;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Application;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.util.Locale;
import javax.net.ssl.SSLException;

import static android.net.NetworkCapabilities.*;

/** A one-off transfer estimate. Results are transient and never attached to a location. */
final class SpeedTest extends ConnectivityManager.NetworkCallback
        implements Application.ActivityLifecycleCallbacks {
    private static final String HOST = "https://speed.cloudflare.com/";
    private static final int DOWN = 2_000_000, UP = 512_000;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ConnectivityManager cm;
    private final Network network;
    private final String label;
    private final AlertDialog dialog;
    private boolean watching;
    private volatile boolean finished;
    private volatile HttpURLConnection current;
    private Thread worker;

    static void show(Activity a) {
        ConnectivityManager cm = a.getSystemService(ConnectivityManager.class);
        Network n = cm == null ? null : cm.getActiveNetwork();
        NetworkCapabilities caps = n == null ? null : cm.getNetworkCapabilities(n);
        if (caps == null || !caps.hasCapability(NET_CAPABILITY_INTERNET)
                || caps.hasCapability(NET_CAPABILITY_CAPTIVE_PORTAL)) {
            new AlertDialog.Builder(a).setTitle("Speed check")
                    .setMessage("Connect to the internet or finish signing in first.")
                    .setPositiveButton("Close", null).show();
            return;
        }
        new SpeedTest(a, cm, n, transport(caps));
    }

    private SpeedTest(Activity a, ConnectivityManager cm, Network n, String label) {
        this.cm = cm;
        this.network = n;
        this.label = label;
        dialog = new AlertDialog.Builder(a).setTitle("Speed check · " + label)
                .setMessage("Run once with speed.cloudflare.com?\n\n"
                        + "Up to 2 MB download, 512 KB synthetic upload and 3 small HTTPS requests, "
                        + "plus connection overhead. Data charges may apply.\n\n"
                        + "Cloudflare sees your IP address. The app sends no location, readings "
                        + "or files. Results stay in this dialog.")
                .setPositiveButton("Run once", null).setNegativeButton("Cancel", null).create();
        dialog.setOnDismissListener(d -> {
            finish(null);
            a.unregisterActivityLifecycleCallbacks(this);
        });
        dialog.show();
        a.registerActivityLifecycleCallbacks(this);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            v.setVisibility(View.GONE);
            dialog.setMessage("Checking HTTPS response times…");
            try {
                cm.registerDefaultNetworkCallback(this, ui);
                watching = true;
                worker = new Thread(this::run, "SignalTrail-speed");
                worker.start();
                ui.postDelayed(() -> finish("Time limit reached. Check stopped."), 45000);
            } catch (RuntimeException unavailable) {
                finish("Could not monitor the network. Please try again later.");
            }
        });
    }

    private static String transport(NetworkCapabilities caps) {
        if (caps.hasTransport(TRANSPORT_VPN)) {
            if (caps.hasTransport(TRANSPORT_WIFI)) return "VPN on Wi-Fi";
            if (caps.hasTransport(TRANSPORT_CELLULAR)) return "VPN on mobile";
            return "VPN";
        }
        if (caps.hasTransport(TRANSPORT_WIFI)) return "Wi-Fi";
        if (caps.hasTransport(TRANSPORT_CELLULAR)) return "Mobile";
        if (caps.hasTransport(TRANSPORT_ETHERNET)) return "Ethernet";
        return "Other";
    }

    @Override public void onAvailable(Network n) {
        if (!network.equals(n)) changed();
    }
    @Override public void onLost(Network n) {
        if (network.equals(n)) changed();
    }
    @Override public void onCapabilitiesChanged(Network n, NetworkCapabilities caps) {
        if (!network.equals(n) || !label.equals(transport(caps))) changed();
    }

    private void changed() {
        finish("The network changed. Results discarded. Start a new check when connected.");
    }

    // Both the callback and completion path run on the main thread.
    private void finish(String message) {
        if (finished) return;
        finished = true;
        ui.removeCallbacksAndMessages(null);
        if (watching) {
            try { cm.unregisterNetworkCallback(this); }
            catch (IllegalArgumentException alreadyRemoved) { /* Network service restarted. */ }
        }
        if (worker != null) worker.interrupt();
        HttpURLConnection conn = current;
        if (conn != null) new Thread(conn::disconnect, "SignalTrail-stop").start();
        if (message != null && dialog.isShowing()) {
            dialog.setMessage(message);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText("Close");
        }
    }

    private boolean sameNetwork() {
        if (finished || !network.equals(cm.getActiveNetwork())) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        return caps != null && label.equals(transport(caps));
    }

    private void run() {
        StringBuilder results = new StringBuilder("HTTPS response times\n");
        int failures = 0;
        try {
            for (int i = 0; i < 5; i++) {
                if (!sameNetwork()) {
                    ui.post(this::changed);
                    return;
                }
                if (i >= 3) {
                    String progress = i == 3 ? "Checking download…" : "Checking upload…";
                    ui.post(() -> { if (!finished) dialog.setMessage(progress); });
                    results.append(i == 3 ? "\nDownload   " : "\nUpload   ");
                } else {
                    results.append(i + 1).append("    ");
                }
                int size = i == 4 ? UP : i == 3 ? DOWN : 0;
                try {
                    long ns = request(size);
                    if (size == 0) results.append(Math.round(ns / 1e6)).append(" ms\n");
                    else results.append(String.format(Locale.getDefault(), "%.2f Mbps", size * 8000d / ns));
                } catch (IOException e) {
                    failures++;
                    if (e instanceof SocketTimeoutException) results.append("Timed out");
                    else if (e instanceof SSLException) results.append("TLS failed");
                    else if (e instanceof InvalidResponse) results.append(e.getMessage());
                    else results.append("Request failed");
                    if (size == 0) results.append('\n');
                }
            }
            results.append("\n\nFailed requests   ").append(failures).append(" / 5")
                    .append("\n\nShort transfers include connection setup and server time. "
                            + "Peak speeds may be higher.");
            if (sameNetwork()) ui.post(() -> finish(results.toString()));
            else ui.post(this::changed);
        } catch (RuntimeException unavailable) {
            ui.post(() -> finish("The check could not finish. Please try again later."));
        }
    }

    private static final class InvalidResponse extends IOException {
        private static final long serialVersionUID = 1L;
        InvalidResponse(String message) { super(message); }
    }

    // End-to-end timing includes setup and, for uploads, the server's acknowledgement.
    private long request(int size) throws IOException {
        boolean upload = size == UP;
        URL url = URI.create(HOST + (upload ? "__up" : "__down?bytes=" + size)).toURL();
        HttpURLConnection conn = (HttpURLConnection) network.openConnection(url);
        current = conn;
        try {
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("User-Agent", "SignalTrail/2.4 (Android)");
            if (upload) {
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setFixedLengthStreamingMode(UP);
                conn.setRequestProperty("Content-Type", "application/octet-stream");
            }
            byte[] buffer = new byte[16384];
            if (finished) throw new IOException();
            long start = SystemClock.elapsedRealtimeNanos();
            if (upload) {
                try (OutputStream out = conn.getOutputStream()) {
                    for (int sent = 0; sent < UP; sent += buffer.length) {
                        if (finished) throw new IOException();
                        out.write(buffer, 0, Math.min(buffer.length, UP - sent));
                    }
                }
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new InvalidResponse("HTTP " + code);
            if (size == DOWN) {
                long length = conn.getContentLengthLong();
                if (length >= 0 && length != DOWN) throw new InvalidResponse("Unexpected size");
                try (InputStream in = conn.getInputStream()) {
                    int remaining = DOWN;
                    while (remaining > 0) {
                        if (finished) throw new IOException();
                        int count = in.read(buffer, 0, Math.min(buffer.length, remaining));
                        if (count < 0) throw new InvalidResponse("Incomplete transfer");
                        remaining -= count;
                    }
                }
            }
            return Math.max(1, SystemClock.elapsedRealtimeNanos() - start);
        } finally {
            current = null;
            conn.disconnect();
        }
    }

    @Override public void onActivityStopped(Activity a) { dialog.dismiss(); }
    @Override public void onActivityDestroyed(Activity a) { dialog.dismiss(); }
    @Override public void onActivityCreated(Activity a, Bundle b) {}
    @Override public void onActivityStarted(Activity a) {}
    @Override public void onActivityResumed(Activity a) {}
    @Override public void onActivityPaused(Activity a) {}
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) {}
}
