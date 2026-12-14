package io.signaltrail;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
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

/** A user-started GPS survey. A process restart never resumes location collection. */
public final class Recorder extends Service {
    static final String CHANNEL = "mapping";
    private static final String PAUSE = "io.signaltrail.PAUSE";
    private static final int NOTICE = 24;
    private static final long INTERVAL = 3000;
    private static final long PROBE_INTERVAL = 30000;
    private static final float MAX_ERROR = 30;

    static volatile long active, lastFix, revision;
    static volatile long lastTrip;
    static boolean checksEnabled(){Run r=current;return r!=null&&r.probe;}
    static volatile float accuracy;
    static volatile boolean pocket;
    static volatile String status = "";

    // Control and UI-facing fields are written only on the main looper. Queued work
    // and old notification actions are valid only for the run that created them.
    private static volatile Run current;
    private static volatile long nextProbe;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Store store;
    private LocationManager gps;
    private NotificationManager notices;
    private Run attached;

    static void start(Context context, long trip, boolean allowScreenOff, boolean probe) {
        if (current != null || trip <= 0) return;
        Run run = new Run(trip, probe);
        current = run;
        pocket = allowScreenOff;
        lastFix = 0;
        accuracy = 0;
        status = "Waiting for GPS";
        active = trip;
        lastTrip = trip;
        if (context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            finish(run, "Allow precise location to record");
            return;
        }
        try {
            context.startForegroundService(new Intent(context, Recorder.class));
        } catch (RuntimeException e) {
            finish(run, "Could not start GPS • Try again with the app open");
        }
    }

    static void pause(Context context) {
        if (current != null) finish(current, "Paused");
    }

    private static void finish(Run run, String message) {
        if (run != current) return;
        current = null;
        pocket = false;
        status = message;
        active = 0;
        revision++;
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
                finish(run, "Turn on GPS to record");
            } else {
                gps.requestLocationUpdates(LocationManager.GPS_PROVIDER, INTERVAL, 0,
                        run, Looper.getMainLooper());
            }
        } catch (RuntimeException e) {
            if (run != null) finish(run, e instanceof SecurityException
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
        finish(run, "Paused • Enable Survey recording alerts for Pocket mode");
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
            if (pocket) finish(run, "Paused • Allow notifications for Pocket mode");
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
        final Runnable expired = () -> {
            if (owner.canContinue(this)) owner.updateStatus(this, "GPS fix expired");
        };

        Run(long trip, boolean probe) {
            this.trip = trip;
            this.probe = probe;
        }

        @Override public void onLocationChanged(Location location) {
            if (!owner.canContinue(this)) return;
            long stamp = location.getElapsedRealtimeNanos() / 1000000;
            long age = SystemClock.elapsedRealtime() - stamp;
            if (age < 0 || age > Sample.MAX_AGE || stamp <= lastFix
                    || location.getElapsedRealtimeNanos() < token) return;
            // A malformed fix must never poison the map bounds or the GeoJSON output.
            if (location.getTime() <= 0 || !(Math.abs(location.getLatitude()) <= 90
                    && Math.abs(location.getLongitude()) <= 180)) {
                owner.updateStatus(this, "Waiting for a valid GPS fix");
                return;
            }
            if (!location.hasAccuracy() || !(location.getAccuracy() > 0
                    && location.getAccuracy() <= MAX_ERROR)) {
                owner.updateStatus(this, "Waiting for GPS within 30 m");
                return;
            }
            // Never queue a backlog of old fixes during a slow network check.
            if (busy) return;
            busy = true;
            lastFix = stamp;
            accuracy = location.getAccuracy();
            owner.updateStatus(this, "Recording");
            if (this != current) return;
            owner.main.removeCallbacks(expired);
            owner.main.postDelayed(expired, Sample.MAX_AGE - age + 1);
            Location snapshot = new Location(location);
            owner.worker.execute(() -> owner.save(this, snapshot, stamp));
        }

        @Override public void onProviderDisabled(String provider) {
            finish(this, "GPS off • Recording paused");
        }
        @Override public void onProviderEnabled(String provider) {}
        @Override public void onStatusChanged(String p, int status, Bundle extras) {}
    }

    private void save(Run run, Location location, long stamp) {
        try {
            if (run != current || SystemClock.elapsedRealtime() - stamp > Sample.MAX_AGE) return;
            Sample s = new Sample();
            s.lat = location.getLatitude();
            s.lon = location.getLongitude();
            s.time = location.getTime();
            s.accuracy = location.getAccuracy();
            Radio.read(this, s);
            long now = SystemClock.elapsedRealtime();
            if (run != current || now - stamp > Sample.MAX_AGE) return;
            if (run.probe && now >= nextProbe && Sample.VALIDATED.equals(s.internet)) {
                nextProbe = now + PROBE_INTERVAL;
                Probe.measure(this, s);
            }
            // SQLite also enforces a foreign key if the trip is deleted mid-commit.
            if (run != current) return;
            store.add(run.trip, s);
            main.post(() -> revision++);
        } catch (RuntimeException error) {
            main.post(() -> finish(run, "Recording paused • Could not save a reading"));
        } finally {
            main.post(() -> run.busy = false);
        }
    }

    private void detach(Run run) {
        main.removeCallbacks(run.expired);
        if (gps != null) {
            try {
                gps.removeUpdates(run);
            } catch (SecurityException ignored) {
                // Location permission was revoked during the survey.
            }
        }
        attached = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (attached != null) finish(attached, "Recording interrupted");
        worker.execute(store::close);
        worker.shutdown();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
