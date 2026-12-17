package io.signaltrail;

import android.content.Intent;
import android.os.ParcelFileDescriptor;
import java.io.*;
import java.util.ArrayList;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={29,35})
public class DrivingTest {
    @Test public void outdoor()throws Exception{
        int[] values={-93,-108,-95,-96,-105,-106,0};
        int[] bands={3,1,3,2,2,1,0};
        ArrayList<Sample> points=new ArrayList<>();
        for(int i=0;i<values.length;i++){
            Sample s=new Sample();
            s.lat=57.78+i*.0001;s.lon=12.92;s.accuracy=5;
            s.time=1700000000000L+i*3000;s.lte=s.nr=values[i];
            assertEquals(bands[i],s.band(1));assertEquals(bands[i],s.band(2));
            points.add(s);
        }
        String report=Driving.report(points);
        assertTrue(report.contains("4/6 known · 2 weak · 1 unknown"));
        assertTrue(report.contains("-108 dBm at 57.78010"));
        assertTrue(report.contains("0.07 km"));
        Sample first=points.get(0);
        first.cellAge=7000;
        assertFalse(Driving.stale(first,first.time+3000));
        assertTrue(Driving.stale(first,first.time+3001));
        try{
            Metric.limits(-90,-100);
            assertEquals(2,first.band(1));assertEquals(2,first.band(2));
        }finally{Metric.limits(-95,-105);}
        Intent view=CsvProvider.create(RuntimeEnvironment.getApplication(),points);
        assertEquals(Intent.ACTION_VIEW,view.getAction());
        assertEquals("se.astazero.connectivitymap.local",view.getPackage());
        assertEquals("text/csv",view.getType());
        assertEquals("content",view.getScheme());
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,view.getFlags());
        CsvProvider provider=Robolectric.setupContentProvider(CsvProvider.class);
        try(BufferedReader in=new BufferedReader(new InputStreamReader(
                new ParcelFileDescriptor.AutoCloseInputStream(provider.openFile(view.getData(),"r"))))){
            assertTrue(in.readLine().contains("lte_rsrp_dbm,nr_ss_rsrp_dbm"));
            for(int v:values){
                String[] row=in.readLine().split(",",-1);
                assertEquals(v==0?"":String.valueOf(v),row[5]);assertEquals(row[5],row[6]);
            }
        }
        try{provider.openFile(view.getData(),"rw");fail();}catch(FileNotFoundException expected){}
    }

    @Test public void cleanupAndCancelledLaunch()throws Exception{
        try(org.robolectric.android.controller.ActivityController<MainActivity> c=
                Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();FlowTest.idle(a);
            java.util.List<Sample> samples=java.util.Collections.singletonList(new Sample());
            Intent first=CsvProvider.create(a,samples);
            File dir=new File(a.getCacheDir(),"handoff");
            File one=new File(dir,first.getData().getLastPathSegment());
            assertTrue(one.exists());
            android.app.AlarmManager manager=a.getSystemService(android.app.AlarmManager.class);
            assertFalse(Shadows.shadowOf(manager).getScheduledAlarms().isEmpty());
            Intent second=CsvProvider.create(a,samples);
            File two=new File(dir,second.getData().getLastPathSegment());
            new CsvProvider.Cleanup().onReceive(a,first);
            assertFalse(one.exists());assertTrue(two.exists());
            Driving d=new Driving(a);
            d.dismiss();
            d.launch(second);
            assertFalse(two.exists());
        }
    }

    @Test public void surveyWarnings()throws Exception{
        try(org.robolectric.android.controller.ActivityController<MainActivity> c=
                Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();FlowTest.idle(a);
            Driving d=new Driving(a);
            try{
                Recorder.lastTrip=Recorder.active=a.trip.id;
                Recorder.status="Waiting for GPS within 30 m";
                d.update();
                assertTrue(d.state.getText().toString().startsWith(Recorder.status));
                Recorder.active=0;
                for(String warning:new String[]{"GPS off • Recording paused",
                        "Recording paused • Could not save a reading","Recording interrupted"}){
                    Recorder.status=warning;d.update();
                    assertTrue(d.state.getText().toString().startsWith(warning));
                }
                Recorder.lastTrip=a.trip.id+1;d.update();
                assertFalse(d.state.getText().toString().contains(Recorder.status));
            }finally{
                Recorder.active=Recorder.lastTrip=0;Recorder.status="";d.dismiss();
            }
        }
    }

    @Test public void screen()throws Exception{
        try(org.robolectric.android.controller.ActivityController<MainActivity> c=
                Robolectric.buildActivity(MainActivity.class).setup()){
            MainActivity a=c.get();FlowTest.idle(a);
            Sample s=new Sample();s.time=System.currentTimeMillis();s.lte=-93;s.nr=-108;
            a.preview=s;
            Driving d=new Driving(a);
            assertEquals("Good · dBm",d.labels[0].getText().toString());
            assertEquals("Weak · dBm",d.labels[1].getText().toString());
            s.time-=61000;d.update();
            assertTrue(d.history.isEmpty());
            assertTrue(d.state.getText().toString().contains("Stale reading"));
            d.dismiss();
        }
    }
}
