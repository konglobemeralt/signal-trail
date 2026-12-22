package io.signaltrail;

import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.Intent;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowNetworkCapabilities;
import org.robolectric.util.ReflectionHelpers;

import static android.Manifest.permission.*;
import static android.location.LocationManager.GPS_PROVIDER;
import static io.signaltrail.FlowTest.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

/**
 * Focused regression tests for public Signal Trail reliability bug fixes:
 * - Stationary GPS drift suppression with visible distance uncertainty and raw-sample retention
 * - Walking/driving accuracy and >10 s recording gap handling
 * - Decoupled slow optional HTTPS probes without dropping GPS fixes + async latency backfill
 * - Preserving saved data and surfacing interrupted sessions after OS process death
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {29, 35}, qualifiers = "w392dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ReliabilityBackportTest {

    @After public void tearDown() {
        Probe.resetMeasurer();
        Recorder.active = 0;
        Recorder.lastTrip = 0;
        Recorder.status = "";
        Recorder.lastFix = 0;
        Recorder.liveGapCount = 0;
    }

    @Test public void reproducesAndSuppressesStationaryAlternatingDriftWithoutLosingRawSamples() throws Exception {
        // Reproduce +/-5 m alternating stationary fixes every 3 s for 60 s (21 fixes, 20 steps -> ~200 m raw).
        List<Sample> stationary = new ArrayList<>();
        double baseLat = 59.334500, baseLon = 18.063200;
        double deltaLat = 5.0 / 111194.9266;
        long t0 = 1766350000000L;
        for (int i = 0; i <= 20; i++) {
            Sample s = new Sample();
            s.time = t0 + i * 3000L;
            s.lat = baseLat + ((i % 2 == 0) ? deltaLat : -deltaLat);
            s.lon = baseLon;
            s.accuracy = 5.0f;
            s.lte = -92;
            s.internet = Sample.VALIDATED;
            stationary.add(s);
        }

        Survey.Summary summary = new Survey.Summary(stationary, false);
        assertEquals("Expected ~200 m raw false travel", 200.0, summary.rawMeters, 1.5);
        assertEquals("Expected stationary drift suppressed to 0 m", 0.0, summary.meters, 0.01);
        assertEquals(20, summary.driftSuppressedSteps);
        assertTrue("Distance uncertainty should be surfaced", summary.distanceUncertaintyMeters >= 6.0);
        assertTrue("Overview must show uncertainty", summary.overview().contains("0.00 km (±"));
        assertTrue("Quality note must mention filtered drift while preserving raw points",
                summary.quality().contains("filtered from distance (raw points kept)"));
        assertEquals(21, summary.n);

        StringWriter csv = new StringWriter();
        Survey.export(stationary, false, 0, true, csv);
        assertEquals(22, csv.toString().trim().split("\r?\n").length);
    }

    @Test public void preservesWalkingAndDrivingDistancesAndDoesNotBridgeGaps() {
        double baseLat = 59.334500, baseLon = 18.063200;
        long t0 = 1766350000000L;

        // Walking route: 1.4 m/s = 4.2 m every 3 s for 60 s (21 fixes -> 84.0 m true travel).
        List<Sample> walk = new ArrayList<>();
        for (int i = 0; i <= 20; i++) {
            Sample s = new Sample();
            s.time = t0 + i * 3000L;
            s.lat = baseLat + (i * 4.2) / 111194.9266;
            s.lon = baseLon;
            s.accuracy = 5.0f;
            walk.add(s);
        }
        Survey.Summary walkSummary = new Survey.Summary(walk, false);
        assertTrue("Walking distance should preserve real travel (~70-90 m), got " + walkSummary.meters,
                walkSummary.meters >= 70.0 && walkSummary.meters <= 90.0);
        assertTrue(walkSummary.distanceUncertaintyMeters > 0);
        assertFalse("Walking route must not be mislabelled as stationary",
                walkSummary.quality().toLowerCase().contains("stationary"));

        // Driving route: 15 m/s = 45 m every 3 s for 60 s (21 fixes -> 900 m true travel).
        List<Sample> drive = new ArrayList<>();
        for (int i = 0; i <= 20; i++) {
            Sample s = new Sample();
            s.time = t0 + i * 3000L;
            s.lat = baseLat + (i * 45.0) / 111194.9266;
            s.lon = baseLon;
            s.accuracy = 5.0f;
            drive.add(s);
        }
        Survey.Summary driveSummary = new Survey.Summary(drive, false);
        assertEquals(900.0, driveSummary.meters, 15.0);
        assertEquals(20, driveSummary.acceptedSegments);
        assertTrue(driveSummary.distanceText().contains("0.90 km"));

        // Recording gap > 10 s must NOT bridge a 500 m teleport.
        List<Sample> gapped = new ArrayList<>();
        Sample a = new Sample(); a.time = t0; a.lat = baseLat; a.lon = baseLon; a.accuracy = 5f;
        Sample b = new Sample(); b.time = t0 + 3000L; b.lat = baseLat + 30.0 / 111194.9266; b.lon = baseLon; b.accuracy = 5f;
        Sample c = new Sample(); c.time = t0 + 28000L; c.lat = baseLat + 530.0 / 111194.9266; c.lon = baseLon; c.accuracy = 5f;
        Sample d = new Sample(); d.time = t0 + 31000L; d.lat = baseLat + 560.0 / 111194.9266; d.lon = baseLon; d.accuracy = 5f;
        gapped.add(a); gapped.add(b); gapped.add(c); gapped.add(d);
        Survey.Summary gapSummary = new Survey.Summary(gapped, false);
        assertEquals(1, gapSummary.gaps);
        assertEquals(60.0, gapSummary.meters, 3.0);
        assertTrue(gapSummary.quality().contains("1 recording gap over 10 s"));
    }

    @Test public void decouplesSlowHttpsProbeFromGpsCaptureAndBackfillsLatency() throws Exception {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33) {
            shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(POST_NOTIFICATIONS);
        }

        ConnectivityManager cm = RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager.class);
        NetworkCapabilities caps = ShadowNetworkCapabilities.newInstance();
        shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        shadowOf(cm).setNetworkCapabilities(cm.getActiveNetwork(), caps);

        CountDownLatch probeStarted = new CountDownLatch(1);
        CountDownLatch releaseProbe = new CountDownLatch(1);
        AtomicInteger probeCalls = new AtomicInteger(0);
        Probe.measurer = (ctx, sample) -> {
            probeCalls.incrementAndGet();
            probeStarted.countDown();
            try {
                releaseProbe.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {}
            sample.latency = 142;
        };

        ServiceController<Recorder> controller = Robolectric.buildService(Recorder.class).create();
        Recorder service = controller.get();
        NotificationManager notices = service.getSystemService(NotificationManager.class);
        shadowOf(notices).setNotificationsEnabled(true);
        LocationManager gps = service.getSystemService(LocationManager.class);
        shadowOf(gps).setProviderEnabled(GPS_PROVIDER, true);

        try (Store store = new Store(service)) {
            long trip = store.create("Probe Stress", false);
            Recorder.start(service, trip, true, true);
            service.onStartCommand(new Intent(service, Recorder.class), 0, 1);
            LocationListener listener = shadowOf(gps).getLocationUpdateListeners(GPS_PROVIDER).get(0);
            ExecutorService worker = ReflectionHelpers.getField(service, "worker");
            ExecutorService probeWorker = ReflectionHelpers.getField(service, "probeWorker");

            listener.onLocationChanged(makeFix(59.3345, 18.0632));
            worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue("Async probe should have started", probeStarted.await(5, TimeUnit.SECONDS));

            assertEquals(1, store.load(trip).size());
            assertEquals(-1, store.load(trip).get(0).latency);

            SystemClock.sleep(3200);
            listener.onLocationChanged(makeFix(59.3347, 18.0632));
            worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();

            SystemClock.sleep(3200);
            listener.onLocationChanged(makeFix(59.3349, 18.0632));
            worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();

            assertEquals("All 3 GPS fixes must be saved while slow probe is still running", 3, store.load(trip).size());
            assertEquals("Only 1 probe should run per 30 s window", 1, probeCalls.get());

            releaseProbe.countDown();
            probeWorker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();

            List<Sample> finalSamples = store.load(trip);
            assertEquals(3, finalSamples.size());
            assertEquals("Sample #1 latency should be backfilled asynchronously", 142, finalSamples.get(0).latency);
            assertEquals(-1, finalSamples.get(1).latency);
            assertEquals(-1, finalSamples.get(2).latency);
            Recorder.pause(service);
        } finally {
            releaseProbe.countDown();
            controller.destroy();
        }
    }

    @Test public void preservesSavedSamplesAndSurfacesInterruptedSessionAfterProcessDeath() throws Exception {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33) {
            shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(POST_NOTIFICATIONS);
        }

        ServiceController<Recorder> controller = Robolectric.buildService(Recorder.class).create();
        Recorder service = controller.get();
        shadowOf(service.getSystemService(NotificationManager.class)).setNotificationsEnabled(true);
        LocationManager gps = service.getSystemService(LocationManager.class);
        shadowOf(gps).setProviderEnabled(GPS_PROVIDER, true);

        long trip;
        try (Store store = new Store(service)) {
            trip = store.create("Pocket Run", false);
            Recorder.start(service, trip, true, false);
            service.onStartCommand(new Intent(service, Recorder.class), 0, 1);
            LocationListener listener = shadowOf(gps).getLocationUpdateListeners(GPS_PROVIDER).get(0);
            ExecutorService worker = ReflectionHelpers.getField(service, "worker");

            listener.onLocationChanged(makeFix(59.3345, 18.0632));
            worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            SystemClock.sleep(3200);
            listener.onLocationChanged(makeFix(59.3348, 18.0632));
            worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(2, store.load(trip).size());
        }

        controller.destroy();
        Recorder.active = 0;
        Recorder.lastTrip = 0;
        Recorder.status = "";

        try (ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity a = ac.get();
            idle(a);
            assertEquals("Must not silently resume GPS after process death", 0, Recorder.active);
            assertEquals(trip, a.trip.id);
            assertEquals("All saved samples must survive process death", 2, a.points.size());
            AlertDialog alert = last();
            View v = alert.getWindow().getDecorView();
            assertNotNull(find(v, "Previous recording interrupted"));
            assertNotNull(find(v, "2 saved samples"));
            alert.dismiss();
            idle(a);
            assertTrue(a.status.getText().toString().contains("interrupted"));
        }

        assertNull(Recorder.consumeInterruptedSession(RuntimeEnvironment.getApplication()));
    }

    @Test public void resetsSurveyAnchorOnDuplicateBackwardTimeAndInvalidOrPoorGps() {
        double baseLat = 59.334500, baseLon = 18.063200;
        long t0 = 1766350000000L;

        // 1. Duplicate timestamp 500 m apart must NOT count distance.
        Sample d1 = sampleAt(t0, baseLat, baseLon, 5f);
        Sample d2 = sampleAt(t0, baseLat + 500.0 / 111194.9266, baseLon, 5f);
        assertEquals(0.0, new Survey.Summary(java.util.Arrays.asList(d1, d2), false).meters, 0.01);

        // 2. Backward timestamp 500 m apart must NOT count distance.
        Sample b1 = sampleAt(t0 + 6000L, baseLat, baseLon, 5f);
        Sample b2 = sampleAt(t0 + 3000L, baseLat + 500.0 / 111194.9266, baseLon, 5f);
        assertEquals(0.0, new Survey.Summary(java.util.Arrays.asList(b1, b2), false).meters, 0.01);

        // 3. Invalid GPS (NaN) between two valid fixes 500 m apart within 6 s must reset anchor.
        Sample i1 = sampleAt(t0, baseLat, baseLon, 5f);
        Sample iBad = sampleAt(t0 + 3000L, Double.NaN, Double.NaN, Float.NaN);
        Sample i2 = sampleAt(t0 + 6000L, baseLat + 500.0 / 111194.9266, baseLon, 5f);
        assertEquals(0.0, new Survey.Summary(java.util.Arrays.asList(i1, iBad, i2), false).meters, 0.01);

        // 4. Poor GPS (>30 m accuracy) between two valid fixes 500 m apart within 6 s must reset anchor.
        Sample p1 = sampleAt(t0, baseLat, baseLon, 5f);
        Sample pPoor = sampleAt(t0 + 3000L, baseLat + 250.0 / 111194.9266, baseLon, 45f);
        Sample p2 = sampleAt(t0 + 6000L, baseLat + 500.0 / 111194.9266, baseLon, 5f);
        Survey.Summary poorSummary = new Survey.Summary(java.util.Arrays.asList(p1, pPoor, p2), false);
        assertEquals(0.0, poorSummary.meters, 0.01);
        assertEquals(1, poorSummary.poor);
    }

    @Test public void onDestroyUnregistersGpsListenerAndExpiryWhilePreservingInterruptedMarker() throws Exception {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33) {
            shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(POST_NOTIFICATIONS);
        }

        ServiceController<Recorder> controller = Robolectric.buildService(Recorder.class).create();
        Recorder service = controller.get();
        shadowOf(service.getSystemService(NotificationManager.class)).setNotificationsEnabled(true);
        LocationManager gps = service.getSystemService(LocationManager.class);
        shadowOf(gps).setProviderEnabled(GPS_PROVIDER, true);

        long trip;
        try (Store store = new Store(service)) {
            trip = store.create("Destroy Cleanup", false);
            Recorder.start(service, trip, true, false);
            service.onStartCommand(new Intent(service, Recorder.class), 0, 1);
            LocationListener listener = shadowOf(gps).getLocationUpdateListeners(GPS_PROVIDER).get(0);
            ExecutorService worker = ReflectionHelpers.getField(service, "worker");

            listener.onLocationChanged(makeFix(59.3345, 18.0632));
            worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            assertEquals(1, store.load(trip).size());
        }

        // Destroy service abnormally (without pause): listener & expiry must be cleaned up, marker kept!
        controller.destroy();
        assertTrue("GPS listener must be unregistered on destroy",
                shadowOf(gps).getLocationUpdateListeners(GPS_PROVIDER).isEmpty());
        shadowOf(Looper.getMainLooper()).idleFor(15, TimeUnit.SECONDS);
        assertEquals("Expiry callback must be removed on destroy", "Recording interrupted", Recorder.status);

        Recorder.InterruptedSession session = Recorder.consumeInterruptedSession(RuntimeEnvironment.getApplication());
        assertNotNull("Interrupted marker must be preserved across abnormal onDestroy", session);
        assertEquals(trip, session.tripId);
        assertEquals(1, session.savedCount);
        assertTrue(session.lastSavedMs > 0);
    }

    @Test public void forcedProbeShutdownIsRaceSafeAndAvoidsFalseFailureOrWriteAfterClose() throws Exception {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33) {
            shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(POST_NOTIFICATIONS);
        }

        ConnectivityManager cm = RuntimeEnvironment.getApplication().getSystemService(ConnectivityManager.class);
        NetworkCapabilities caps = ShadowNetworkCapabilities.newInstance();
        shadowOf(caps).addTransportType(NetworkCapabilities.TRANSPORT_WIFI);
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        shadowOf(cm).setNetworkCapabilities(cm.getActiveNetwork(), caps);

        // Verify Probe.measureReal records -2 on ordinary SocketTimeoutException (not suppressed as InterruptedIOException),
        // while suppressing when the thread is actually interrupted during shutdown.
        Probe.opener = (network, url) -> new java.net.HttpURLConnection(url) {
            @Override public void disconnect() {}
            @Override public boolean usingProxy() { return false; }
            @Override public void connect() {}
            @Override public int getResponseCode() throws java.io.IOException {
                throw new java.net.SocketTimeoutException("Read timed out");
            }
        };
        Sample timedOut = new Sample();
        timedOut.internet = Sample.VALIDATED;
        Probe.measureReal(RuntimeEnvironment.getApplication(), timedOut);
        assertEquals("Ordinary SocketTimeoutException must record failed probe (-2)", -2, timedOut.latency);

        Sample interruptedTimeout = new Sample();
        interruptedTimeout.internet = Sample.VALIDATED;
        Probe.opener = (network, url) -> new java.net.HttpURLConnection(url) {
            @Override public void disconnect() {}
            @Override public boolean usingProxy() { return false; }
            @Override public void connect() {}
            @Override public int getResponseCode() throws java.io.IOException {
                Thread.currentThread().interrupt();
                throw new java.net.SocketTimeoutException("Interrupted during shutdown");
            }
        };
        try {
            Probe.measureReal(RuntimeEnvironment.getApplication(), interruptedTimeout);
        } finally {
            Thread.interrupted(); // clear interrupt flag
        }
        assertEquals("Interrupted probe during shutdown must remain Untested (-1), not -2",
                -1, interruptedTimeout.latency);

        // End-to-end Recorder check: normal SocketTimeoutException backfills -2 into SQLite while running.
        Probe.opener = (network, url) -> new java.net.HttpURLConnection(url) {
            @Override public void disconnect() {}
            @Override public boolean usingProxy() { return false; }
            @Override public void connect() {}
            @Override public int getResponseCode() throws java.io.IOException {
                throw new java.net.SocketTimeoutException("Connect timed out");
            }
        };
        ServiceController<Recorder> timeoutCtrl = Robolectric.buildService(Recorder.class).create();
        Recorder timeoutService = timeoutCtrl.get();
        shadowOf(timeoutService.getSystemService(NotificationManager.class)).setNotificationsEnabled(true);
        LocationManager timeoutGps = timeoutService.getSystemService(LocationManager.class);
        shadowOf(timeoutGps).setProviderEnabled(GPS_PROVIDER, true);
        ExecutorService timeoutWorker = ReflectionHelpers.getField(timeoutService, "worker");
        ExecutorService timeoutProbeWorker = ReflectionHelpers.getField(timeoutService, "probeWorker");
        try (Store timeoutStore = new Store(timeoutService)) {
            long timeoutTrip = timeoutStore.create("Normal Timeout", false);
            Recorder.start(timeoutService, timeoutTrip, true, true);
            timeoutService.onStartCommand(new Intent(timeoutService, Recorder.class), 0, 1);
            LocationListener listener = shadowOf(timeoutGps).getLocationUpdateListeners(GPS_PROVIDER).get(0);
            listener.onLocationChanged(makeFix(59.3345, 18.0632));
            timeoutWorker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            timeoutProbeWorker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            timeoutWorker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            List<Sample> saved = timeoutStore.load(timeoutTrip);
            assertEquals(1, saved.size());
            assertEquals("Normal probe timeout while active must backfill -2 into SQLite", -2, saved.get(0).latency);
            Recorder.pause(timeoutService);
        } finally {
            timeoutCtrl.destroy();
            assertTrue(timeoutProbeWorker.awaitTermination(5, TimeUnit.SECONDS));
            assertTrue(timeoutWorker.awaitTermination(5, TimeUnit.SECONDS));
            Probe.resetMeasurer();
        }

        // Verify Probe.measureReal does not mark -2 when already interrupted.
        Sample cancelled = new Sample();
        cancelled.internet = Sample.VALIDATED;
        Thread.currentThread().interrupt();
        try {
            Probe.measureReal(RuntimeEnvironment.getApplication(), cancelled);
        } finally {
            Thread.interrupted(); // clear interrupt flag
        }
        assertEquals("Interrupted probe must not record false -2 failure", -1, cancelled.latency);

        CountDownLatch probeStarted = new CountDownLatch(1);
        CountDownLatch probeExited = new CountDownLatch(1);
        Probe.measurer = (ctx, sample) -> {
            probeStarted.countDown();
            try {
                Thread.sleep(5000);
                sample.latency = 123;
            } catch (InterruptedException e) {
                // Simulate a buggy/cancelled probe attempting to report failure on interrupt:
                // Recorder must ignore it because service is destroyed / interrupted.
                Thread.currentThread().interrupt();
                sample.latency = -2;
            } finally {
                probeExited.countDown();
            }
        };

        ServiceController<Recorder> controller = Robolectric.buildService(Recorder.class).create();
        Recorder service = controller.get();
        shadowOf(service.getSystemService(NotificationManager.class)).setNotificationsEnabled(true);
        LocationManager gps = service.getSystemService(LocationManager.class);
        shadowOf(gps).setProviderEnabled(GPS_PROVIDER, true);

        long trip;
        ExecutorService worker = ReflectionHelpers.getField(service, "worker");
        ExecutorService probeWorker = ReflectionHelpers.getField(service, "probeWorker");
        try (Store store = new Store(service)) {
            trip = store.create("Probe Shutdown", false);
            Recorder.start(service, trip, true, true);
            service.onStartCommand(new Intent(service, Recorder.class), 0, 1);
            LocationListener listener = shadowOf(gps).getLocationUpdateListeners(GPS_PROVIDER).get(0);

            listener.onLocationChanged(makeFix(59.3345, 18.0632));
            worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
            shadowOf(Looper.getMainLooper()).idle();
            assertTrue("Async probe should be in flight", probeStarted.await(5, TimeUnit.SECONDS));
        }

        // Force destroy while probe is mid-flight; must not throw RejectedExecutionException or write -2.
        controller.destroy();
        assertTrue("Probe thread should exit on shutdownNow", probeExited.await(5, TimeUnit.SECONDS));
        assertTrue("Probe executor should terminate", probeWorker.awaitTermination(5, TimeUnit.SECONDS));
        assertTrue("Worker executor should terminate", worker.awaitTermination(5, TimeUnit.SECONDS));

        try (Store verifyStore = new Store(RuntimeEnvironment.getApplication())) {
            List<Sample> saved = verifyStore.load(trip);
            assertEquals(1, saved.size());
            assertEquals("Cancelled probe on shutdown must leave latency Untested (-1), not -2",
                    -1, saved.get(0).latency);
        }
        Recorder.consumeInterruptedSession(RuntimeEnvironment.getApplication());
    }

    @Test public void zeroSampleInterruptedSessionShowsAccurateWordingWithoutFakeLastFixTime() throws Exception {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33) {
            shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(POST_NOTIFICATIONS);
        }

        ServiceController<Recorder> controller = Robolectric.buildService(Recorder.class).create();
        Recorder service = controller.get();
        shadowOf(service.getSystemService(NotificationManager.class)).setNotificationsEnabled(true);
        LocationManager gps = service.getSystemService(LocationManager.class);
        shadowOf(gps).setProviderEnabled(GPS_PROVIDER, true);

        long trip;
        try (Store store = new Store(service)) {
            trip = store.create("Zero Fix Run", false);
            Recorder.start(service, trip, true, false);
            service.onStartCommand(new Intent(service, Recorder.class), 0, 1);
        }
        // Destroy before any GPS fix is ever saved.
        controller.destroy();
        Recorder.active = 0;
        Recorder.lastTrip = 0;
        Recorder.status = "";

        try (ActivityController<MainActivity> ac = Robolectric.buildActivity(MainActivity.class).setup()) {
            MainActivity a = ac.get();
            idle(a);
            assertEquals(trip, a.trip.id);
            assertTrue(a.points.isEmpty());
            AlertDialog alert = last();
            View v = alert.getWindow().getDecorView();
            assertNotNull(find(v, "Previous recording interrupted"));
            assertNotNull(find(v, "before any GPS points were saved"));
            assertNull("Must not claim a fake last-fix time when 0 points were saved", find(v, "last fix:"));
            alert.dismiss();
            idle(a);
            assertTrue(a.status.getText().toString().contains("no points saved"));
        }
    }

    private static Sample sampleAt(long time, double lat, double lon, float accuracy) {
        Sample s = new Sample();
        s.time = time;
        s.lat = lat;
        s.lon = lon;
        s.accuracy = accuracy;
        return s;
    }

    private static Location makeFix(double lat, double lon) {
        Location loc = new Location(GPS_PROVIDER);
        loc.setTime(System.currentTimeMillis());
        loc.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        loc.setLatitude(lat);
        loc.setLongitude(lon);
        loc.setAccuracy(5.0f);
        return loc;
    }
}
