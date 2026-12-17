package io.signaltrail;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.*;
import static org.junit.Assert.*;
import android.view.*;
import android.widget.*;
import android.app.*;
import android.os.*;
import android.graphics.*;
import java.util.concurrent.TimeUnit;
import java.io.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk={29,35},qualifiers="w392dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class FlowTest {
  static TextView find(View v,String name){
    if(v instanceof TextView && ((TextView)v).getText().toString().toLowerCase().contains(name.toLowerCase()))return (TextView)v;
    if(v instanceof ViewGroup){
      for(int i=0;i<((ViewGroup)v).getChildCount();i++){
        TextView res=find(((ViewGroup)v).getChildAt(i),name);if(res!=null)return res;
      }
    }
    return null;
  }
  static AlertDialog last(){
    AlertDialog d=(AlertDialog)ShadowDialog.getLatestDialog();
    assertNotNull(d);assertTrue(d.isShowing());return d;
  }
  static boolean choose(AlertDialog d,String text){
    ListView lv=d.getListView();
    if(lv!=null){
      for(int i=0;i<lv.getAdapter().getCount();i++){
        if(lv.getAdapter().getItem(i).toString().toLowerCase().contains(text.toLowerCase())){
          lv.performItemClick(lv.getChildAt(i),i,i);return true;
        }
      }
    }
    TextView choice=find(d.getWindow().getDecorView(),text);
    if(choice==null)return false;
    View target=choice;
    while(!target.isClickable() && target.getParent() instanceof View)target=(View)target.getParent();
    return target.performClick();
  }
  static void idle(MainActivity a)throws Exception{
    for(int i=0;i<3;i++){
      // Cold Robolectric startup can exceed four seconds on memory-limited hosts.
      a.worker.submit(()->{}).get(30,TimeUnit.SECONDS);
      Shadows.shadowOf(Looper.getMainLooper()).idleFor(60,TimeUnit.MILLISECONDS);
    }
  }
  @Test public void setupSurvey()throws Exception{
    try(org.robolectric.android.controller.ActivityController<MainActivity> control=Robolectric.buildActivity(MainActivity.class).setup()){
      MainActivity a=control.get();
      System.out.println("Activity "+a+" sdk "+Build.VERSION.SDK_INT+" icon "+a.getApplicationInfo().icon);
      idle(a);
      assertTrue(a.ready());assertFalse(a.trip.indoor);
      View root=a.findViewById(android.R.id.content);
      a.scroll.fullScroll(ScrollView.FOCUS_DOWN);
      idle(a);
      assertTrue(find(root,"+ New").performClick());idle(a);
      assertTrue(choose(last(),"Indoor"));idle(a);
      assertTrue(choose(last(),"Create"));idle(a);
      assertTrue(a.ready());assertTrue(a.trip.indoor);
      assertEquals(2,a.store.trips().size());
      a.pin(.25,.5);idle(a);
      assertEquals(1,a.points.size());
      assertEquals(.25,a.points.get(0).x,.00001);
      assertEquals(.5,a.points.get(0).y,.00001);
      for(int i=0;i<5;i++){a.tabs[i].performClick();idle(a);assertEquals(i,a.layer);}
      assertTrue(a.heatButton.performClick());idle(a);assertTrue(a.heat);
      assertTrue(a.nav[MainActivity.RESULTS].performClick());idle(a);
      assertNotNull(find(a.results,"validated"));
      assertNotNull(find(a.results,"Export"));
      assertNotNull(find(a.results,"Wi-Fi RSSI"));
      control.recreate();a=control.get();idle(a);
      assertTrue(a.ready());assertTrue(a.trip.indoor);assertEquals(1,a.points.size());
      assertTrue(a.heat);assertEquals(4,a.layer);assertEquals(MainActivity.RESULTS,a.page);
      assertNotNull(find(a.results,"Readings"));
    }
  }
}
