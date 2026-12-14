package io.signaltrail;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import android.content.Context;
import android.content.Intent;
import android.os.*;
import java.util.*;
import android.graphics.*;
import android.location.*;
import android.view.*;
import static org.robolectric.Shadows.shadowOf;
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={29,35})
public class MapSmokeTest {
  Context ctx=RuntimeEnvironment.getApplication();
  static void tap(TrailMap m,float x,float y){m.onTouchEvent(MotionEvent.obtain(100,100,0,x,y,0));m.onTouchEvent(MotionEvent.obtain(100,101,1,x,y,0));}
  @Test public void map(){
    TrailMap m=new TrailMap(ctx);
    m.layout(0,0,500,500);
    Canvas canvas=new Canvas(Bitmap.createBitmap(500,500,Bitmap.Config.ARGB_8888));
    Bitmap plan=Bitmap.createBitmap(1800,1024,Bitmap.Config.ARGB_8888);
    List<Sample> points=new ArrayList<>();
    m.setListener(new TrailMap.Listener(){
      public void select(Sample s){s.time=100;}
      public void place(double x,double y){Sample s=new Sample();s.x=x;s.y=y;points.add(s);}
    });
    m.show(points,0,false,true,plan);
    m.draw(canvas);
    tap(m,250,250);
    assertEquals(1,points.size());Sample p=points.get(0);
    assertEquals(.5,p.x,.01);assertEquals(.5,p.y,.01);
    m.show(points,0,false,true,plan);
    m.draw(canvas);
    tap(m,250,250);assertEquals(100,p.time);
    p.lon=179.99;p.lat=75;
    Sample q=new Sample();q.lat=75.1;q.lon=-179.99;points.add(q);
    for(boolean indoor:new boolean[]{false,true}){
      for(boolean heat:new boolean[]{false,true}){
        for(int layer=0;layer<=4;layer++){
          m.show(points,layer,heat,indoor,null);m.draw(canvas);
          m.zoom(1.5f);m.draw(canvas);m.fit();
        }
      }
    }
    m.release();
  }
  @Test public void fgService()throws Exception{
    LocationManager gps=ctx.getSystemService(LocationManager.class);
    shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.ACCESS_FINE_LOCATION,android.Manifest.permission.ACCESS_COARSE_LOCATION);
    shadowOf(gps).setProviderEnabled(LocationManager.GPS_PROVIDER,true);
    try(Store store=new Store(ctx)){
      long id=store.create("route",false);
      Recorder.start(ctx,id,true,false);
      assertEquals("failed to start: "+Recorder.status,id,Recorder.active);
      org.robolectric.android.controller.ServiceController<Recorder> service=Robolectric.buildService(Recorder.class,new Intent(ctx,Recorder.class)).create().startCommand(0,1);
      try {
        assertEquals("failed to attach: "+Recorder.status,id,Recorder.active);
        for(float error:new float[]{99,6}){
          SystemClock.sleep(3500);
          Location fix=new Location("gps");fix.setAccuracy(error);fix.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());fix.setTime(System.currentTimeMillis());fix.setLatitude(51.5);fix.setLongitude(-0.2);
          shadowOf(gps).simulateLocation(fix);
          shadowOf(Looper.getMainLooper()).idle();
          for(int i=0;i<80&&store.load(id).isEmpty()&&error<=30;i++){Thread.sleep(10);shadowOf(Looper.getMainLooper()).idle();}
          assertEquals("unexpected commits with "+error+" accuracy, status "+Recorder.status,error<=30?1:0,store.load(id).size());
        }
        assertEquals(51.5,store.load(id).get(0).lat,.00001);
        Recorder.pause(ctx);assertEquals(0,Recorder.active);
      }finally{service.destroy();}
    }
  }
}
