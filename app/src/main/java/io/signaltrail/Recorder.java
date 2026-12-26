package io.signaltrail;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A user-started GPS survey. A process restart never resumes location collection.
 * Optional HTTPS latency probes run on an independent executor and never block GPS/radio capture.
 */
public final class Recorder extends Service {
    static final String CHANNEL = "mapping";
    private static final String PAUSE = "io.signaltrail.PAUSE";
    private static final String SESSION_PREFS = "recorder_session";
    private static final String KEY_ACTIVE_TRIP = "active_trip";
    private static final String KEY_STARTED_MS = "started_ms";
    private static final String KEY_LAST_SAVED_MS = "last_saved_ms";
    private static final String KEY_SAVED_COUNT = "saved_count";
    private static final String KEY_POCKET = "pocket";
    private static final String KEY_CLEAN_STOP = "clean_stop";

    private static final int NOTICE = 24;
    private static final long INTERVAL = 3000;
    private static final long PROBE_INTERVAL = 30000;

    static volatile long active, lastFix, revision, probeRevision;
    static volatile long lastTrip;
    static volatile int liveGapCount;
    static boolean checksEnabled(){Run r=current;return r!=null&&r.probe;}
    static volatile float accuracy;
    static volatile boolean pocket;
    static volatile String status = "";

    /** Describes a prior recording session that ended abnormally (e.g. OS process death). */
    static final class InterruptedSession {
        final long tripId;
        final long startedMs;
        final long lastSavedMs;
        final int savedCount;
        final boolean wasPocket;

        InterruptedSession(long tripId, long startedMs, long lastSavedMs, int savedCount, boolean wasPocket) {
            this.tripId = tripId;
            this.startedMs = startedMs;
            this.lastSavedMs = lastSavedMs;
            this.savedCount = savedCount;
            this.wasPocket = wasPocket;
        }
    }

    // Control and UI-facing fields are written only on the main looper. Queued work
    // and old notification actions are valid only for the run that created them.
    private static volatile Run current;
    private static volatile long nextProbe;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ExecutorService probeWorker = Executors.newSingleThreadExecutor();
    private final AtomicBoolean probeInFlight = new AtomicBoolean(false);
    private final Object lifecycleLock = new Object();
    private volatile boolean destroyed;
    private Store store;
    private LocationManager gps;
    private NotificationManager notices;
    private Run attached;

    private static SharedPreferences sessionPrefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(SESSION_PREFS, Context.MODE_PRIVATE);
    }

    private static void markSessionStarted(Context context, long trip, boolean allowScreenOff) {
        long now = System.currentTimeMillis();
        sessionPrefs(context).edit()
                .putLong(KEY_ACTIVE_TRIP, trip)
                .putLong(KEY_STARTED_MS, now)
                .putLong(KEY_LAST_SAVED_MS, 0L)
                .putInt(KEY_SAVED_COUNT, 0)
                .putBoolean(KEY_POCKET, allowScreenOff)
                .putBoolean(KEY_CLEAN_STOP, false)
                .apply();
    }

    private static void markSampleSaved(Context context, long trip, long sampleTimeMs) {
        SharedPreferences p = sessionPrefs(context);
        if (p.getLong(KEY_ACTIVE_TRIP, 0L) != trip) return;
        int next = p.getInt(KEY_SAVED_COUNT, 0) + 1;
        p.edit()
                .putLong(KEY_LAST_SAVED_MS, sampleTimeMs > 0 ? sampleTimeMs : System.currentTimeMillis())
                .putInt(KEY_SAVED_COUNT, next)
                .apply();
    }

    private static void markSessionStopped(Context context) {
        sessionPrefs(context).edit()
                .putLong(KEY_ACTIVE_TRIP, 0L)
                .putBoolean(KEY_CLEAN_STOP, true)
                .apply();
    }

    /**
     * Checks whether a previous recording session ended without a clean stop (e.g. OS process death).
     * Consumes the marker once reported so the user is informed cleanly without duplicate prompts.
     */
    static InterruptedSession consumeInterruptedSession(Context context) {
        if (active != 0 || current != null) return null;
        SharedPreferences p = sessionPrefs(context);
        long tripId = p.getLong(KEY_ACTIVE_TRIP, 0L);
        boolean clean = p.getBoolean(KEY_CLEAN_STOP, true);
        if (tripId <= 0L || clean) return null;
        InterruptedSession found = new InterruptedSession(
                tripId,
                p.getLong(KEY_STARTED_MS, 0L),
                p.getLong(KEY_LAST_SAVED_MS, 0L),
                p.getInt(KEY_SAVED_COUNT, 0),
                p.getBoolean(KEY_POCKET, false));
        markSessionStopped(context);
        return found;
    }

    static void start(Context context, long trip, boolean allowScreenOff, boolean probe) {
        if (current != null || trip <= 0) return;
        Run run = new Run(trip, probe);
        current = run;
        pocket = allowScreenOff;
        lastFix = 0;
        accuracy = 0;
        liveGapCount = 0;
        nextProbe = 0;
        status = "Waiting for GPS";
        active = trip;
        lastTrip = trip;
        markSessionStarted(context, trip, allowScreenOff);
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            finish(context, run, "Allow precise location to record");
            return;
        }
        try {
            context.startForegroundService(new Intent(context, Recorder.class));
        } catch (RuntimeException e) {
            finish(context, run, "Could not start GPS • Try again with the app open");
        }
    }

    static void pause(Context context) {
        if (current != null) finish(context, current, "Paused");
    }

    private static void finish(Context context, Run run, String message) {
        if (run != current) return;
        current = null;
        pocket = false;
        status = message;
        active = 0;
        revision++;
        if (context != null) markSessionStopped(context);
        if (run.owner != null) run.owner.detach(run);
    }

    @Override public void onCreate() {
        super.onCreate();
        store = new Store(getApplicationContext());
        gps = getSystemService(LocationManager.class);
        notices = getSystemService(NotificationManager.class);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        Run run = current;
        if (intent != null && PAUSE.equals(intent.getAction())) {
            if (run == null) stopSelf(startId);
            else if (run.token == intent.getLongExtra("token", -1)) pause(this);
            return START_NOT_STICKY;
        }
        if (run != null && run == attached) return START_NOT_STICKY;

        try {
            // Fulfil startForegroundService even for an immediate start–pause pair.
            notices.createNotificationChannel(new NotificationChannel(CHANNEL, "Survey recording",
                    NotificationManager.IMPORTANCE_LOW));
            startForeground(NOTICE, notification(run), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            if (run == null) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf(startId);
                return START_NOT_STICKY;
            }
            attached = run;
            run.owner = this;
            if (!canContinue(run)) return START_NOT_STICKY;
            if (gps == null || !gps.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                finish(this, run, "Turn on GPS to record");
            } else {
                gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, INTERVAL, 0,
                        run, Looper.getMainLooper());
            }
        } catch (RuntimeException e) {
            if (run != null) finish(this, run, e instanceof SecurityException
                    ? "Check precise location permission" : "Could not start GPS");
            stopSelf(startId);
        }
        return START_NOT_STICKY;
    }

    // The app-wide notification switch can be on while the recording channel is muted.
    // In Pocket mode the user must be able to reach Pause outside the activity.
    private boolean canContinue(Run run) {
        if (run != current) return false;
        if (!pocket) return true;
        NotificationChannel channel = notices.getNotificationChannel(CHANNEL);
        if (notices.areNotificationsEnabled() && channel != null
                && channel.getImportance() != NotificationManager.IMPORTANCE_NONE) return true;
        finish(this, run, "Paused • Enable Survey recording alerts for Pocket mode");
        return false;
    }

    private void updateStatus(Run run, String next) {
        if (run != current || status.equals(next)) return;
        status = next;
        // Refresh on GPS state changes only. Do not send a new alert per point.
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        try {
            if (notices.areNotificationsEnabled()) notices.notify(NOTICE, notification(run));
        } catch (SecurityException denied) {
            if (pocket) finish(this, run, "Paused • Allow notifications for Pocket mode");
        }
    }

    private Notification notification(Run run) {
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setContentTitle("Signal Trail • GPS survey")
                .setContentText("Recording".equals(status) ? "Recording location and signals" : status)
                .setContentIntent(PendingIntent.getActivity(this, 0, open, flags))
                .setOnlyAlertOnce(true)
                .setOngoing(true);
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        }
        if (run != null) {
            Intent pause = new Intent(this, Recorder.class).setAction(PAUSE)
                    .putExtra("token", run.token);
            PendingIntent action = PendingIntent.getService(this, (int)run.token, pause, flags);
            builder.addAction(new Notification.Action.Builder(null, "Pause", action).build());
        }
        return builder.build();
    }

    private static final class Run implements LocationListener {
        final long trip;
        final boolean probe;
        final long token = SystemClock.elapsedRealtimeNanos();
        Recorder owner;
        boolean busy;
        long previousAcceptedStamp;
        final GpsQuality quality = new GpsQuality();
        Runnable expired = () -> {};

        void observed(long stamp, String next) {
            owner.main.removeCallbacks(expired);
            expired = quality.observe(stamp, () -> {
                if (owner.canContinue(this)) owner.updateStatus(this, "GPS fix expired");
            });
            owner.main.postDelayed(expired, GpsQuality.expiryDelay(stamp, SystemClock.elapsedRealtime(), Sample.MAX_AGE));
            owner.updateStatus(this, next);
        }

        Run(long trip, boolean probe) {
            this.trip = trip;
            this.probe = probe;
        }

        @Override public void onLocationChanged(Location location) {
            if (!owner.canContinue(this)) return;
            long stamp = location.getElapsedRealtimeNanos() / 1000000;
            long age = SystemClock.elapsedRealtime() - stamp;
            if (age < 0 || age > Sample.MAX_AGE || !quality.newer(stamp)
                    || location.getElapsedRealtimeNanos() < token) return;
            // A malformed fix must never poison the map bounds or the GeoJSON output.
            if (location.getTime() <= 0 || !(Math.abs(location.getLatitude()) <= 90
                    && Math.abs(location.getLongitude()) <= 180)) {
                observed(stamp, "Waiting for a valid GPS fix");
                return;
            }
            String warning = GpsQuality.warning(location.hasAccuracy() ? location.getAccuracy() : Float.NaN);
            if (warning != null) {
                observed(stamp, warning);
                return;
            }
            // Capture worker only does fast local Radio.read + SQLite insert; probes are decoupled.
            if (busy) return;
            busy = true;
            if (previousAcceptedStamp > 0 && stamp - previousAcceptedStamp > Sample.MAX_AGE) {
                liveGapCount++;
            }
            previousAcceptedStamp = stamp;
            lastFix = stamp;
            accuracy = location.getAccuracy();
            observed(stamp, "Recording");
            if (this != current) return;
            Location snapshot = new Location(location);
            if (!owner.submitWorker(() -> owner.save(this, snapshot, stamp))) {
                busy = false;
            }
        }

        @Override public void onProviderDisabled(String provider) {
            finish(owner, this, "GPS off • Recording paused");
        }
        @Override public void onProviderEnabled(String provider) {}
        @Override public void onStatusChanged(String p, int status, Bundle extras) {}
    }

    private boolean submitWorker(Runnable task) {
        synchronized (lifecycleLock) {
            if (destroyed || worker.isShutdown()) return false;
            try {
                worker.execute(task);
                return true;
            } catch (RejectedExecutionException rejected) {
                return false;
            }
        }
    }

    private void save(Run run, Location location, long stamp) {
        try {
            if (destroyed || run != current || SystemClock.elapsedRealtime() - stamp > Sample.MAX_AGE) return;
            Sample s = new Sample();
            s.lat = location.getLatitude();
            s.lon = location.getLongitude();
            s.time = location.getTime();
            s.accuracy = location.getAccuracy();
            Radio.read(this, s);
            long now = SystemClock.elapsedRealtime();
            if (destroyed || run != current || now - stamp > Sample.MAX_AGE) return;

            // Commit the GPS + radio measurement immediately; never wait on an optional HTTPS probe.
            long rowId = store.add(run.trip, s);
            markSampleSaved(this, run.trip, s.time);
            main.post(() -> revision++);

            // Schedule decoupled HTTPS latency probe on probeWorker if enabled and interval elapsed.
            if (run.probe && now >= nextProbe && Sample.VALIDATED.equals(s.internet)
                    && probeInFlight.compareAndSet(false, true)) {
                nextProbe = now + PROBE_INTERVAL;
                Sample probeSample = new Sample();
                probeSample.internet = s.internet;
                probeSample.latency = -1;
                scheduleAsyncProbe(run, rowId, probeSample);
            }
        } catch (RuntimeException error) {
            main.post(() -> finish(this, run, "Recording paused • Could not save a reading"));
        } finally {
            main.post(() -> run.busy = false);
        }
    }

    private void scheduleAsyncProbe(Run run, long rowId, Sample probeSample) {
        synchronized (lifecycleLock) {
            if (destroyed || probeWorker.isShutdown()) {
                probeInFlight.set(false);
                return;
            }
            try {
                probeWorker.execute(() -> {
                    try {
                        if (destroyed || Thread.currentThread().isInterrupted()) return;
                        Probe.measure(this, probeSample);
                        if (destroyed || Thread.currentThread().isInterrupted()) return;
                        final int measured = probeSample.latency;
                        if (measured != -1) {
                            submitWorker(() -> {
                                if (destroyed) return;
                                try {
                                    store.updateLatency(rowId, measured);
                                    main.post(() -> {
                                        probeRevision++;
                                        revision++;
                                    });
                                } catch (RuntimeException ignored) {
                                    // Survey deleted or store closed while probe was in flight.
                                }
                            });
                        }
                    } finally {
                        probeInFlight.set(false);
                    }
                });
            } catch (RuntimeException rejected) {
                probeInFlight.set(false);
            }
        }
    }

    private void releaseLocation(Run run) {
        main.removeCallbacks(run.expired);
        if (gps != null) {
            try {
                gps.removeUpdates(run);
            } catch (SecurityException ignored) {
                // Location permission was revoked during the survey.
            }
        }
    }

    private void detach(Run run) {
        releaseLocation(run);
        attached = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (attached != null) {
            // Unregister GPS listener & expiry callback while preserving the unclean-stop session marker.
            Run activeRun = attached;
            releaseLocation(activeRun);
            attached = null;
            if (activeRun == current) {
                current = null;
                pocket = false;
                status = "Recording interrupted";
                active = 0;
                revision++;
            }
        }
        synchronized (lifecycleLock) {
            destroyed = true;
            probeWorker.shutdownNow();
            if (!worker.isShutdown()) {
                try {
                    worker.execute(store::close);
                } catch (RejectedExecutionException ignored) {
                    store.close();
                }
                worker.shutdown();
            }
        }
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
