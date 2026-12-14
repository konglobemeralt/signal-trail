package io.signaltrail;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View.MeasureSpec;
import android.view.ViewConfiguration;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static android.view.MotionEvent.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={29,35},qualifiers="w540dp-h800dp-mdpi")
public class TrailMapGestureTest {
    private final List<Sample> saved=new ArrayList<>(),selected=new ArrayList<>(),placed=new ArrayList<>();
    private ActivityController<Activity> controller;
    private TrackingScrollView scroll;

    private static class TrackingScrollView extends ScrollView {
        boolean interceptedBlocked;

        TrackingScrollView(Activity activity) {
            super(activity);
        }

        @Override public void requestDisallowInterceptTouchEvent(boolean disallowIntercept) {
            if (disallowIntercept) interceptedBlocked = true;
            super.requestDisallowInterceptTouchEvent(disallowIntercept);
        }
    }
    private TrailMap map;
    private long start;
    private final Canvas canvas=new Canvas(Bitmap.createBitmap(500,500,Bitmap.Config.ARGB_8888));

    private static Sample pin(double x,double y){
        Sample s=new Sample();s.x=x;s.y=y;return s;
    }

    @Before public void attach(){
        controller=Robolectric.buildActivity(Activity.class).setup();
        Activity a=controller.get();
        scroll=new TrackingScrollView(a);
        FrameLayout content=new FrameLayout(a);
        scroll.addView(content);
        map=new TrailMap(a);
        content.addView(map,new FrameLayout.LayoutParams(500,500));
        a.setContentView(scroll);
        shadowOf(Looper.getMainLooper()).idleFor(80,TimeUnit.MILLISECONDS);
        assertEquals(500,map.getHeight());
        map.setListener(new TrailMap.Listener(){
            public void select(Sample s){selected.add(s);}
            public void place(double x,double y){placed.add(pin(x,y));}
        });
        map.show(saved,0,false,true,null);
        map.draw(canvas);
    }

    @After public void close(){controller.close();}

    private void touch(int action,float x,float y){
        if(action==ACTION_DOWN)start=SystemClock.uptimeMillis();
        MotionEvent e=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,x,y,0);
        map.onTouchEvent(e);
        e.recycle();
    }

    private void hold(){
        touch(ACTION_DOWN,256,252);
        shadowOf(Looper.getMainLooper()).idleFor(ViewConfiguration.getLongPressTimeout()+1,TimeUnit.MILLISECONDS);
        assertTrue("An unfinished gesture must not save a reading",placed.isEmpty());
    }

    @Test public void repeatUsesTheSavedPositionOnRelease(){
        Sample original=pin(.5,.5);
        saved.add(original);
        map.show(saved,0,false,true,null);
        hold();
        touch(ACTION_UP,255,252);
        assertEquals(1,placed.size());
        assertEquals(original.x,placed.get(0).x,0);
        assertEquals(original.y,placed.get(0).y,0);
        assertTrue(selected.isEmpty());
    }

    @Test public void cancelledAndDraggedHoldsDoNotSavePins(){
        hold();
        touch(ACTION_CANCEL,256,252);
        hold();
        touch(ACTION_MOVE,311,252);
        touch(ACTION_UP,311,252);
        hold();
        touch(ACTION_UP,290,255);
        hold();
        map.fit();
        touch(ACTION_UP,256,252);
        assertTrue(placed.isEmpty());
        assertTrue(selected.isEmpty());
    }

    @Test public void tapsCanReachEveryPointInOneHeatCell(){
        saved.add(pin(.51,.53));
        saved.add(pin(.54,.53));
        saved.add(pin(.61,.53));
        map.show(saved,0,true,true,null);
        map.draw(canvas);
        for(int i=0;i<3;i++){
            touch(ACTION_DOWN,255,264);
            touch(ACTION_UP,255,264);
            assertSame(saved.get(i%2),selected.get(i));
        }
        assertTrue(placed.isEmpty());
    }

    private void pinch(int action,float separation){
        PointerCoords left=new PointerCoords(),right=new PointerCoords();
        left.x=250-separation/2;right.x=250+separation/2;
        left.y=right.y=250;
        MotionEvent e=MotionEvent.obtain(start,SystemClock.uptimeMillis(),action,2,new int[]{0,1},
                new PointerCoords[]{left,right},0,1,1,0,0,0,0);
        map.onTouchEvent(e);
        e.recycle();
    }

    @Test public void firstPinchMoveZoomsAndCancelsPlacement(){
        touch(ACTION_DOWN,200,250);
        pinch(ACTION_POINTER_DOWN|(1<<ACTION_POINTER_INDEX_SHIFT),100);
        pinch(ACTION_MOVE,200);
        pinch(ACTION_POINTER_UP|(1<<ACTION_POINTER_INDEX_SHIFT),200);
        touch(ACTION_UP,150,250);
        assertTrue(placed.isEmpty());
        map.draw(canvas);
        touch(ACTION_DOWN,345,250);touch(ACTION_UP,345,250);
        assertEquals(1,placed.size());
        assertEquals(.6,placed.get(0).x,.001);
        assertEquals(.5,placed.get(0).y,.001);
    }

    private void swipeOverMap(){
        long now=SystemClock.uptimeMillis();
        int[] actions={ACTION_DOWN,ACTION_MOVE,ACTION_MOVE,ACTION_CANCEL};
        for(int i=0;i<actions.length;i++){
            MotionEvent e=MotionEvent.obtain(now,now+20*i,actions[i],225,225-55*i,0);
            scroll.dispatchTouchEvent(e);
            e.recycle();
        }
    }

    private Sample tapMapCenter() {
        map.draw(canvas);
        touch(ACTION_DOWN,250,250);
        touch(ACTION_UP,250,250);
        return placed.remove(0);
    }

    @Test public void fitMapCapturesVerticalPanWhenPageFits() {
        assertFalse(scroll.canScrollVertically(1));
        assertFalse(scroll.canScrollVertically(-1));
        Sample before = tapMapCenter();
        scroll.interceptedBlocked = false;
        swipeOverMap();
        assertTrue(scroll.interceptedBlocked);
        assertEquals(0, scroll.getScrollY());
        Sample after = tapMapCenter();
        assertEquals(before.x, after.x, .001);
        assertTrue("Upward pan must shift the map center south", after.y > before.y + .05);
    }

    @Test public void pageScrollsAtFitAndMapPansAfterZoom(){
        scroll.measure(MeasureSpec.makeMeasureSpec(500,MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(310,MeasureSpec.EXACTLY));
        scroll.layout(0,0,500,310);
        assertTrue(scroll.canScrollVertically(1));
        Sample before = tapMapCenter();
        scroll.interceptedBlocked = false;
        swipeOverMap();
        assertTrue(scroll.getScrollY()>0);
        assertFalse(scroll.interceptedBlocked);
        Sample after = tapMapCenter();
        assertEquals(before.x, after.x, .001);
        assertEquals(before.y, after.y, .001);
        scroll.scrollTo(0,0);
        map.zoom(2f);
        swipeOverMap();
        assertEquals(0,scroll.getScrollY());
        assertTrue(placed.isEmpty());
    }
}
