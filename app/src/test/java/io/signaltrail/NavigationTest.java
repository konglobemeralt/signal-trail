package io.signaltrail;

import android.app.AlertDialog;
import android.view.View;
import android.view.MotionEvent;
import android.widget.ListView;
import android.os.SystemClock;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static io.signaltrail.FlowTest.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={29,35},qualifiers="w320dp-h640dp-xhdpi")
public class NavigationTest {
    private static Sample sample(int index,int rsrq){
        Sample s=new Sample();s.time=1700000000000L+3000*index;
        s.lat=57.78+index*.0001;s.lon=12.92;s.accuracy=5;
        if(rsrq!=0)s.put(Metric.LTE_RSRQ,rsrq);
        return s;
    }

    private static void tapCenter(View view){
        long time=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent e=MotionEvent.obtain(time,time,action,view.getWidth()/2f,view.getHeight()/2f,0);
            view.onTouchEvent(e);e.recycle();
        }
    }

    @Test public void weakFilterCanLocateOnlyThatPointAndCloseOnCompactPhone()throws Exception{
        try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();idle(a);
            a.points.add(sample(1,-8));a.points.add(sample(2,-19));a.points.add(sample(3,0));
            a.selectMetric(Metric.LTE_RSRQ);a.nav[MainActivity.RESULTS].performClick();idle(a);
            assertTrue(find(a.results,"Weak\n1").performClick());idle(a);
            ListView list=last().getListView();
            assertEquals(1,list.getCount());
            list.performItemClick(list.getChildAt(0),0,0);idle(a);
            assertNotNull(find(last().getWindow().getDecorView(),"Point #2"));
            assertNotNull(find(last().getWindow().getDecorView(),"-19 dB"));
            assertTrue(choose(last(),"Show on map"));idle(a);
            assertEquals(MainActivity.MAP,a.page);
            tapCenter(a.map);idle(a);
            assertNotNull(find(last().getWindow().getDecorView(),"Point #2"));
            assertTrue(last().getButton(AlertDialog.BUTTON_POSITIVE).isShown());
            last().dismiss();idle(a);
            int h=a.map.getHeight();
            a.expand.performClick();idle(a);
            assertTrue(a.expanded);assertTrue(a.map.getHeight()>h);
            assertTrue(a.baseButton.isShown());assertTrue(a.main.isShown());
            a.onBackPressed();idle(a);assertFalse(a.expanded);
        }
    }

    @Test public void exportIncludesLastCommittedPointEvenBeforeNextPoll()throws Exception{
        try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();idle(a);a.handler.removeCallbacks(a.tick);
            a.store.add(a.trip.id,sample(1,-9));a.store.add(a.trip.id,sample(2,-11));
            assertTrue(a.points.isEmpty());
            a.export();idle(a);assertTrue(choose(last(),"CSV"));idle(a);
            assertEquals(2,a.exportCount);
            assertEquals(2,a.points.size());assertTrue(a.exportCsv);
            last().dismiss();idle(a);
        }
    }

    @Test public void signalsCanSwitchMapAndRetainRadioAcrossRotation()throws Exception{
        try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();idle(a);
            a.tabs[2].performClick();a.nav[MainActivity.SIGNALS].performClick();idle(a);
            assertNotNull(find(a.signalPage,"CSI-SINR"));
            c.recreate();a=c.get();idle(a);
            assertEquals(MainActivity.SIGNALS,a.page);
            View value=find(a.signalPage,"CSI-SINR");
            assertNotNull(value);
            assertTrue(((View)value.getParent().getParent()).performClick());idle(a);
            assertEquals(MainActivity.MAP,a.page);assertEquals(Metric.NR_CSI_SINR,a.measure());
            a.points.add(sample(1,-8));a.drawMap();idle(a);
            assertTrue(a.metric.getText().toString().contains("No data"));
            assertNotNull(find(a.scroll,"No 5G CSI-SINR"));
        }
    }

    @Test public void comparisonGroupsMetricsAndKeepsMissingReadingsUnknown()throws Exception{
        try(ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();idle(a);
            a.points.add(sample(1,-14));
            long other=a.store.create("Test path",false);
            a.store.add(other,sample(1,-8));a.store.add(other,sample(2,0));
            a.library(true);idle(a);assertTrue(choose(last(),"Test path"));idle(a);
            View popup=last().getWindow().getDecorView();
            assertNotNull(find(popup,"4G RSRQ dB"));
            assertNotNull(find(popup,"-8.0\n1/2"));
            assertNotNull(find(popup,"-14.0\n1/1"));
            last().dismiss();idle(a);
        }
    }
}
