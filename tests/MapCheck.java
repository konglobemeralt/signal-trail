package io.signaltrail;
import java.util.*;

class MapCheck {
    private static Sample gps(double lat,double lon){Sample p=new Sample();p.lat=lat;p.lon=lon;return p;}
    private static void near(double a,double b){if(!(Math.abs(a-b)<=1e-4))throw new AssertionError(a+" != "+b);}
    public static void main(String[] args){
        TrailMap.Camera c=new TrailMap.Camera();
        c.project(Arrays.asList(gps(0,0)),false,1,true,200,300);
        near(c.cx,.5);near(c.cy,.5);near(c.dx(0),0);near(c.dy(0),0);
        near(c.scale/c.metersPerWorld(),5);
        c.project(Arrays.asList(gps(0,179.999),gps(0,-179.999)),false,1,true,200,300);
        near(c.dx(0),-100);near(c.dx(1),100);
        c.project(Arrays.asList(gps(Double.NaN,0),gps(0,179.999),gps(0,-179.999),gps(0,181)),false,1,true,200,300);
        assert Double.isNaN(c.dx(0)) && Double.isNaN(c.dy(3));
        near(c.dx(1),-100);near(c.dx(2),100);
        c.project(Arrays.asList(gps(0,179.999),gps(0,-179.999)),false,1,true,200,300);
        c.move(100,0,100,0,c.scale*2);
        near(c.dx(1),100);near(c.dx(0),-300);
        double prevScale=c.scale,prevCenter=c.cx;
        c.project(Arrays.asList(gps(0,179.999),gps(0,-179.999),gps(0,-180)),false,1,false,200,300);
        near(c.scale,prevScale);near(c.cx,prevCenter);near(c.dx(2),-100);
        c.project(Arrays.asList(gps(56,1),gps(56.001,1)),false,1,true,200,300);
        near(c.dy(0),150);near(c.dy(1),-150);
        Sample indoor=new Sample();indoor.x=.65;indoor.y=.4;
        c.project(Arrays.asList(indoor),true,1.5,true,200,300);
        near(c.dx(0),30);near(c.dy(0),-30);
        c.move(30,-30,45,-15,400);
        near(c.dx(0),45);near(c.dy(0),-15);
        TrailMap.Cell h=new TrailMap.Cell();
        h.add(0);assert h.band()==0;
        h.add(3);assert h.band()==3;
        h.add(1);assert h.band()==1;
        h.add(2);assert h.band()==2 && h.count==4;
        h.clear();assert h.band()==0 && h.count==0;
        System.out.println("Map camera, date line, zoom anchoring, indoor scaling and lower-median bands OK.");
    }
}
