package io.signaltrail;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.net.Uri;
import android.net.http.HttpResponseCache;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import android.view.View;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URI;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Opt-in background for a normalized Web Mercator camera. Only visible tiles are requested. */
final class StreetTiles {
    private static final String CREDIT = "© OpenStreetMap contributors";
    private static final String COPYRIGHT = "https://www.openstreetmap.org/copyright";
    private static final String BASE = "https://tile.openstreetmap.org/";
    private static final String AGENT = "SignalTrail/2.4 (Android; io.signaltrail)";
    private final WeakReference<View> host;
    private final Context app;
    private final float dp;
    private final Paint image = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF target = new RectF(), credit = new RectF();

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final LruCache<String,Bitmap> bitmaps = new LruCache<>(48);
    private final Set<String> pending = new HashSet<>();
    private final Runnable request = this::requestVisible;
    private volatile Set<String> visible = Collections.emptySet();
    private volatile boolean closed;
    private volatile long retryAt;

    StreetTiles(View view) {
        host = new WeakReference<>(view);
        app = view.getContext().getApplicationContext();
        dp = view.getResources().getDisplayMetrics().density;
        image.setColorFilter(new PorterDuffColorFilter(0x58092f41, PorterDuff.Mode.SRC_OVER));
        label.setTypeface(Brand.bold(view.getContext()));
        label.setTextSize(10 * dp);
    }

    /** cx and cy are world fractions. pxWorld is the projected world width in device pixels. */
    void draw(Canvas canvas, double cx, double cy, double pxWorld) {
        View view = host.get();
        if (closed || view == null || !(pxWorld > 0) || !Double.isFinite(pxWorld)) return;
        int w = view.getWidth(), h = view.getHeight();
        int zoom = (int)Math.round(Math.log(pxWorld / (256 * dp)) / Math.log(2));
        zoom = Math.max(0, Math.min(19, zoom));
        // Stay inside the bitmap budget even with a very large viewport.
        while (zoom > 0 && (2 + w / pxWorld * (1 << zoom)) *
                           (2 + h / pxWorld * (1 << zoom)) > bitmaps.maxSize()) zoom--;
        int n = 1 << zoom;
        double side = pxWorld / n;
        double x0 = w * 0.5 - (cx - Math.floor(cx)) * pxWorld;
        double y0 = h * 0.5 - cy * pxWorld;
        int left = Math.max(-n, (int)Math.floor(-x0 / side));
        int right = Math.min(2*n, (int)Math.ceil((w - x0) / side));
        int top = Math.max(0, (int)Math.floor(-y0 / side));
        int bottom = Math.min(n, (int)Math.ceil((h - y0) / side));

        Set<String> seen = new HashSet<>();
        for (int x = left; x < right; x++) {
            for (int y = top; y < bottom; y++) {
                String path = zoom + "/" + Math.floorMod(x,n) + "/" + y + ".png";
                seen.add(path);
                Bitmap tile = bitmaps.get(path);
                if (tile == null) continue;
                target.set((float)(x0 + x * side), (float)(y0 + y * side),
                        (float)(x0 + (x+1) * side), (float)(y0 + (y+1) * side));
                canvas.drawBitmap(tile, null, target, image);
            }
        }
        if (!seen.equals(visible)) {
            visible = seen;
            // Do not fetch intermediate views while the user is moving the map.
            ui.removeCallbacks(request);
            ui.postDelayed(request, 180);
        }
    }

    private void requestVisible() {
        View view = host.get();
        if (closed || view == null || !view.isShown() || view.getWindowVisibility() != View.VISIBLE) {
            visible = Collections.emptySet();
            return;
        }
        long wait = retryAt - SystemClock.elapsedRealtime();
        if (wait > 0) {
            ui.removeCallbacks(request);
            ui.postDelayed(request, wait);
            return;
        }
        for (String path : visible) {
            if (bitmaps.get(path) == null && pending.add(path)) {
                pool.execute(() -> load(path));
            }
        }
    }

    private void load(String path) {
        if (closed) return;
        Bitmap result = null;
        if (visible.contains(path) && SystemClock.elapsedRealtime() >= retryAt) {
            try {
                ensureCache(app);
                if (!closed && visible.contains(path)) result = fetch(path);
            } catch (IOException | RuntimeException e) {
                retryAt = Math.max(retryAt, SystemClock.elapsedRealtime() + 30000);
            }
        }
        Bitmap tile = result;
        ui.post(() -> {
            pending.remove(path);
            if (closed) return;
            View view = host.get();
            if (tile != null) bitmaps.put(path, tile);
            if (view != null && visible.contains(path)) {
                view.invalidate();
                if (tile == null) {
                    ui.removeCallbacks(request);
                    ui.postDelayed(request, Math.max(180, retryAt - SystemClock.elapsedRealtime()));
                }
            }
        });
    }

    // Android's HTTP cache respects Cache-Control, Expires, ETag and Last-Modified.
    private static synchronized void ensureCache(Context app) throws IOException {
        if (HttpResponseCache.getInstalled() == null) {
            HttpResponseCache.install(new File(app.getCacheDir(), "osm"), 48L * 1024 * 1024);
        }
    }

    private Bitmap fetch(String path) throws IOException {
        HttpURLConnection conn = (HttpURLConnection)URI.create(BASE + path).toURL().openConnection();
        try {
            conn.setRequestProperty("User-Agent", AGENT);
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(7000);
            conn.setUseCaches(true);
            conn.setInstanceFollowRedirects(false);
            int code = conn.getResponseCode();
            if (code != 200) {
                if (code == 429 || code == 403 || code == 503) {
                    int delay = Math.max(300, conn.getHeaderFieldInt("Retry-After", 0));
                    retryAt = SystemClock.elapsedRealtime() + delay * 1000L;
                }
                throw new IOException("Tile request failed");
            }
            // Read to EOF so a successfully received response commits to the HTTP cache.
            try (InputStream in = conn.getInputStream();
                 ByteArrayOutputStream data = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) != -1) {
                    if (closed) return null;
                    if (data.size() + len > 1024 * 1024) throw new IOException("Oversized tile");
                    data.write(buf, 0, len);
                }
                byte[] bytes = data.toByteArray();
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inJustDecodeBounds = true;
                BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
                if (opts.outWidth != 256 || opts.outHeight != 256) throw new IOException("Bad tile");
                Bitmap map = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
                if (map == null) throw new IOException("Unreadable tile");
                return map;
            }
        } finally {
            conn.disconnect();
        }
    }

    void attribution(Canvas canvas) {
        View view = host.get();
        if (closed || view == null) return;
        float w = view.getWidth(), h = view.getHeight();
        credit.set(w - label.measureText(CREDIT) - 16 * dp, h - 24 * dp, w, h);
        label.setColor(0xf2092f41);
        canvas.drawRect(credit, label);
        label.setColor(Color.WHITE);
        label.setUnderlineText(true);
        canvas.drawText(CREDIT, credit.left + 8 * dp, h - 8 * dp, label);
        label.setUnderlineText(false);
        if (!visible.isEmpty() && retryAt > SystemClock.elapsedRealtime()) {
            String message = "Streets unavailable";
            float edge = w - label.measureText(message) - 16 * dp;
            label.setColor(0xf2092f41);
            canvas.drawRect(edge, credit.top - 22 * dp, w, credit.top, label);
            label.setColor(0xffffcc5c);
            canvas.drawText(message, edge + 8 * dp, credit.top - 7 * dp, label);
        }
    }

    boolean link(float x, float y) {
        View view = host.get();
        if (closed || view == null || !credit.contains(x, y)) return false;
        try {
            view.getContext().startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(COPYRIGHT)));
        } catch (RuntimeException e) {
            Toast.makeText(app, COPYRIGHT, Toast.LENGTH_LONG).show();
        }
        return true;
    }

    void release() {
        closed = true;
        visible = Collections.emptySet();
        ui.removeCallbacks(request);
        pool.shutdownNow();
        bitmaps.evictAll();
    }
}
