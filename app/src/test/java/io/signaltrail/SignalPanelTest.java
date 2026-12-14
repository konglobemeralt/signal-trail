package io.signaltrail;

import android.app.AlertDialog;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;

import static org.junit.Assert.*;
import static io.signaltrail.FlowTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={29,35})
public class SignalPanelTest {
    @Test public void liveUpdatesAndSavedPointStaySeparate() throws Exception {
        try(ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=controller.get();
            idle(a);
            a.handler.removeCallbacks(a.tick);
            Sample first=new Sample();
            first.time=1000;first.lte=-99;
            first.put(Metric.LTE_RSRQ,-13);
            first.put(Metric.NR_SS_SINR,0);
            first.put(Metric.WIFI_FREQUENCY,5180);
            a.preview=first;a.showMeter();a.selectMetric(Metric.LTE_RSRQ);
            a.liveDetails();idle(a);
            View live=a.signalPage;
            assertEquals(MainActivity.SIGNALS,a.page);
            assertNotNull(find(live,"-13 dB"));
            a.preview=new Sample();a.preview.put(Metric.LTE_RSRQ,-9);a.showMeter();
            assertNotNull(find(live,"-9 dB"));
            assertNull(find(live,"-13 dB"));
            a.nav[MainActivity.MAP].performClick();idle(a);assertEquals(MainActivity.MAP,a.page);
            a.details(first);idle(a);
            View point=last().getWindow().getDecorView();
            assertNotNull(find(point,"-13 dB"));
            find(point,"5G NR").performClick();
            assertNotNull(find(point,"0 dB"));
            find(point,"Wi-Fi").performClick();
            assertNotNull(find(point,"5180 MHz"));
            last().dismiss();idle(a);
        }
    }

    @Test public void mapSelectionAndCsvChoice() throws Exception {
        try(ActivityController<MainActivity> controller=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=controller.get();idle(a);
            Sample row=new Sample();row.time=12345678;row.put(Metric.LTE_RSRQ,-11);
            a.store.add(a.trip.id,row);a.points.add(row);a.drawMap();
            a.tabs[1].performClick();a.metric.performClick();idle(a);
            assertTrue(choose(last(),"RSRQ"));idle(a);
            assertEquals(Metric.LTE_RSRQ,a.selected[1]);
            assertTrue(a.metric.getText().toString().contains("RSRQ"));
            a.tabs[2].performClick();a.selectMetric(Metric.NR_SS_SINR);
            controller.recreate();a=controller.get();idle(a);
            assertEquals(Metric.LTE_RSRQ,a.selected[1]);
            assertEquals(Metric.NR_SS_SINR,a.selected[2]);
            a.export();idle(a);assertTrue(choose(last(),"CSV"));idle(a);
            assertTrue(a.exportCsv);assertFalse(a.exportIndoor);
            AlertDialog export=last();export.dismiss();idle(a);
        }
    }
}
