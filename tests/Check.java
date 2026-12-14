package io.signaltrail;

import java.io.StringWriter;
import java.util.Arrays;
import java.util.List;

public class Check {
    public static void main(String[] args)throws Exception{
        Sample s=new Sample();
        assert s.band(0)==0 && s.band(1)==0 && s.band(2)==0 && s.band(3)==0 && s.band(4)==0;
        s.wifi=-76;s.lte=-111;s.nr=-75;
        assert s.band(0)==1 && s.band(1)==1 && s.band(2)==3;
        s.wifi=-75;s.lte=-110;s.nr=-90;
        assert s.band(0)==2 && s.band(1)==2 && s.band(2)==3;
        s.wifi=-60;s.lte=-90;s.nr=-110;s.cellAge=10000;
        assert s.band(0)==3 && s.band(1)==3 && s.band(2)==2;
        s.cellAge=10001;
        assert s.band(1)==0 && s.band(2)==0;
        s.internet=Sample.PORTAL;s.latency=-2;
        assert s.band(3)==2 && s.band(4)==1;
        s.internet=Sample.UNVERIFIED;s.latency=601;
        assert s.band(3)==2 && s.band(4)==1;
        s.internet=Sample.OFFLINE;s.latency=600;
        assert s.band(3)==1 && s.band(4)==2;
        s.internet=Sample.VALIDATED;s.latency=200;
        assert s.band(3)==3 && s.band(4)==3;
        s.network="Wi-Fi";s.cellAge=12;s.lat=51.5;s.lon=-.1;s.accuracy=5;
        s.time=123;s.x=.2;s.y=.4;s.wifiState="Quote \"test\", ok";
        Sample t=new Sample();t.time=3123;t.internet=Sample.OFFLINE;
        t.lat=51.50001;t.lon=-.1;t.latency=-2;
        Sample u=new Sample();u.time=20300;u.wifi=-71;u.lte=-71;u.cellAge=12000;
        List<Sample> data=Arrays.asList(s,t,u);
        String report=Survey.report(data,false);
        assert report.contains("1 observed drop") && report.contains("-65.5 dBm");
        assert report.contains("1 failed HTTPS") && report.contains("1 stale");
        assert !Survey.report(data,true).contains("GPS");
        StringWriter out=new StringWriter();
        Survey.export(data,false,1,out);
        assert !out.toString().contains("51.5,") && out.toString().contains("51.50001");
        try{Survey.export(data,false,2,out);throw new AssertionError();}
        catch(IllegalArgumentException expected){}
        out=new StringWriter();Survey.export(data,true,0,out);
        assert out.toString().contains("0.2,0.4,123") && !out.toString().contains("51.5");
        assert out.toString().contains("\"Quote \"\"test\"\", ok\"");
        out=new StringWriter();Survey.export(data,false,0,out);
        System.out.println(out);
    }
}
