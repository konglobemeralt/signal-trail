package io.signaltrail;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static android.Manifest.permission.*;
import static android.location.LocationManager.GPS_PROVIDER;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={29,35})
public class RecorderTest {
    private ServiceController<Recorder> controller;
    private Recorder service;
    private NotificationManager notices;
    private LocationManager gps;
    private Store store;
    private long trip;

    @Before public void setup() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33)
            shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(POST_NOTIFICATIONS);
        controller = Robolectric.buildService(Recorder.class).create();
        service = controller.get();
        notices = service.getSystemService(NotificationManager.class);
        shadowOf(notices).setNotificationsEnabled(true);
        gps = service.getSystemService(LocationManager.class);
        shadowOf(gps).setProviderEnabled(GPS_PROVIDER, true);
        store = new Store(service);
        trip = store.create("Drive", false);
    }

    private void start(boolean pocket) {
        Recorder.start(service, trip, pocket, false);
        assertEquals(Service.START_NOT_STICKY,
            service.onStartCommand(new Intent(service, Recorder.class), 0, 1));
    }

    private LocationListener listener() {
        return shadowOf(gps).getLocationUpdateListeners(GPS_PROVIDER).get(0);
    }

    private Location fix() {
        Location loc = new Location(GPS_PROVIDER);
        loc.setTime(System.currentTimeMillis());
        loc.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        loc.setLatitude(57.7);
        loc.setLongitude(12.1);
        loc.setAccuracy(10);
        return loc;
    }

    private void drain() throws Exception {
        ExecutorService worker = ReflectionHelpers.getField(service, "worker");
        worker.submit(() -> {}).get(5, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private Notification notice() {
        Notification notice = shadowOf(notices).getNotification(shadowOf(service).getLastForegroundNotificationId());
        assertEquals("Pause", notice.actions[0].title.toString());
        return notice;
    }

    private String notification() {
        return notice().extras.getCharSequence(Notification.EXTRA_TEXT).toString();
    }

    @After public void cleanup() throws Exception {
        Recorder.pause(service);
        store.close();
        ExecutorService worker = ReflectionHelpers.getField(service, "worker");
        controller.destroy();
        assertTrue(worker.awaitTermination(5, TimeUnit.SECONDS));
    }

    @Test public void pocketRequiresTheRecordingChannelButOnScreenRecordingDoesNot() {
        notices.createNotificationChannel(new NotificationChannel(Recorder.CHANNEL, "Survey recording",
                NotificationManager.IMPORTANCE_NONE));
        assertTrue(notices.areNotificationsEnabled());
        start(true);
        assertEquals(0, Recorder.active);
        assertTrue(Recorder.status.contains("Pocket"));
        assertTrue(shadowOf(gps).getLocationUpdateListeners(GPS_PROVIDER).isEmpty());
        start(false);
        assertEquals(trip, Recorder.active);
        assertNotNull(listener());
    }

    @Test public void disablingAlertsDuringPocketRecordingStopsBeforeNextFix() throws Exception {
        start(true);
        assertEquals(trip, Recorder.active);
        LocationListener listener = listener();
        shadowOf(notices).setNotificationsEnabled(false);
        listener.onLocationChanged(fix());
        drain();
        assertEquals(0, Recorder.active);
        assertFalse(Recorder.pocket);
        assertTrue(store.load(trip).isEmpty());
        assertTrue(shadowOf(gps).getLocationUpdateListeners(GPS_PROVIDER).isEmpty());
    }

    @Test public void malformedOldAndLateFixesNeverEnterSurvey() throws Exception {
        start(true);
        assertTrue(notification().contains("Waiting"));
        LocationListener listener = listener();
        shadowOf(Looper.getMainLooper()).idleFor(12, TimeUnit.SECONDS);
        Location old = fix();
        old.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos() - 11000000000L);
        listener.onLocationChanged(old);
        Location bad = fix();
        bad.setLongitude(Double.NaN);
        listener.onLocationChanged(bad);
        bad = fix();
        bad.setLatitude(91);
        listener.onLocationChanged(bad);
        bad = fix();
        bad.setTime(0);
        listener.onLocationChanged(bad);
        bad = fix();
        bad.setAccuracy(31);
        listener.onLocationChanged(bad);
        drain();
        assertTrue(store.load(trip).isEmpty());
        assertTrue(notification().contains("30 m"));

        Location valid = fix();
        listener.onLocationChanged(valid);
        valid.setLatitude(34);
        drain();
        assertEquals(1, store.load(trip).size());
        assertEquals(57.7, store.load(trip).get(0).lat, 0.00001);
        assertTrue(notification().contains("Recording"));
        listener.onLocationChanged(valid);
        drain();
        assertEquals(1, store.load(trip).size());
        shadowOf(Looper.getMainLooper()).idleFor(11, TimeUnit.SECONDS);
        assertTrue(notification().contains("expired"));
        Intent pause = shadowOf(notice().actions[0].actionIntent).getSavedIntent();
        service.onStartCommand(pause, 0, 2);
        listener.onLocationChanged(fix());
        drain();
        assertEquals(0, Recorder.active);
        assertEquals(1, store.load(trip).size());
        assertTrue(shadowOf(gps).getLocationUpdateListeners(GPS_PROVIDER).isEmpty());

        start(true);
        service.onStartCommand(pause, 0, 3);
        listener.onLocationChanged(fix());
        drain();
        assertEquals(trip, Recorder.active);
        assertEquals(1, store.load(trip).size());
    }
}
