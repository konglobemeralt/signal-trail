package io.signaltrail;

import android.app.AlertDialog;
import android.content.Intent;
import android.location.Location;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;

import static android.Manifest.permission.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={29,35})
public class StreetTest {
    @Test public void copyCoordinatesKeepsDetailsOpenAndOmitsMetadata() throws Exception {
        try(ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=controller.get();
            FlowTest.idle(a);
            Sample s=new Sample();s.lat=-33.872123;s.lon=151.215;s.accuracy=9;s.wifi=-63;
            a.details(s);
            AlertDialog dialog=FlowTest.last();
            assertTrue(FlowTest.choose(dialog,"Copy coordinates"));
            android.content.ClipboardManager clipboard=a.getSystemService(android.content.ClipboardManager.class);
            assertEquals("-33.872123, 151.215000",clipboard.getPrimaryClip().getItemAt(0).getText().toString());
            assertTrue(dialog.isShowing());
            assertNull(shadowOf(a).getNextStartedActivity());
        }
    }

    @Test public void onlyOneCoordinatePairLeavesTheApp() throws Exception {
        try(ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=controller.get();
            FlowTest.idle(a);
            Sample s=new Sample();s.lat=-33.872123;s.lon=151.215;s.wifi=-63;s.time=12345;
            for(boolean pano:new boolean[]{true,false}){
                a.details(s);
                AlertDialog dialog=FlowTest.last();
                assertNull(shadowOf(a).getNextStartedActivity());
                assertNotNull(dialog.getButton(AlertDialog.BUTTON_POSITIVE));
                assertTrue(FlowTest.choose(dialog,pano?"Street View":"Maps"));
                shadowOf(Looper.getMainLooper()).idle();
                Intent opened=shadowOf(a).getNextStartedActivity();
                assertEquals(Intent.ACTION_VIEW,opened.getAction());
                Uri link=opened.getData();
                assertEquals("https",link.getScheme());
                assertEquals("www.google.com",link.getHost());
                assertEquals(pano?"/maps/@":"/maps/search/",link.getPath());
                assertEquals("1",link.getQueryParameter("api"));
                assertEquals(pano?3:2,link.getQueryParameterNames().size());
                assertEquals("-33.872123,151.215000",link.getQueryParameter(pano?"viewpoint":"query"));
                if(pano)assertEquals("pano",link.getQueryParameter("map_action"));
                assertNull(opened.getExtras());
            }
            a.open(a.store.create("Floor",true));
            FlowTest.idle(a);
            a.details(new Sample());
            assertNull(FlowTest.find(FlowTest.last().getWindow().getDecorView(),"Street View"));
            FlowTest.last().dismiss();shadowOf(Looper.getMainLooper()).idle();
            a.openPoint(s,true);
            assertNull(shadowOf(a).getNextStartedActivity());
        }
    }

    @Test public void previewIsIndependentOfSurveyAndStops() throws Exception {
        try(ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=controller.get();
            FlowTest.idle(a);
            assertFalse(a.streets);
            a.enableStreets(false);
            assertEquals(View.VISIBLE,a.locateButton.getVisibility());
            assertFalse(a.locator.pending());
            assertFalse(a.map.hasPreview());
            shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(ACCESS_COARSE_LOCATION,ACCESS_FINE_LOCATION);
            LocationManager lm=a.getSystemService(LocationManager.class);
            shadowOf(lm).setProviderEnabled(LocationManager.GPS_PROVIDER,true);
            a.locate();
            assertTrue(a.locator.pending());
            Location fix=new Location("gps");
            fix.setLatitude(51.5);fix.setLongitude(-0.2);fix.setAccuracy(10);
            fix.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos()-60000000000L);
            a.locator.onLocationChanged(fix);
            assertTrue(a.locator.pending());
            fix.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            a.locator.onLocationChanged(fix);
            assertTrue(a.map.hasPreview());assertFalse(a.locator.pending());
            a.map.zoom(2);a.map.fit();a.tabs[2].performClick();
            assertTrue(a.map.hasPreview());
            assertEquals(0,Recorder.active);
            assertTrue(a.points.isEmpty());assertTrue(a.store.load(a.trip.id).isEmpty());
            a.background();
            assertFalse(a.map.hasPreview());assertFalse(a.streets);
            a.enableStreets(true);a.background();
            assertFalse(a.locator.pending());
            a.locator.onLocationChanged(fix);
            assertFalse(a.map.hasPreview());
            a.enableStreets(false);
            a.map.preview(51.5,-.2,20);
            a.points.add(new Sample());a.drawMap();
            assertFalse(a.map.hasPreview());
            a.background();
        }
    }
}
