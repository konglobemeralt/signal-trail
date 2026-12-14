package io.signaltrail;

import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;

import static io.signaltrail.Metric.*;

/** Exercise the real exporter. Run tests/check_exports.py to parse the resulting files. */
public final class ExportFixtures {
    private static Sample measured() {
        Sample p=new Sample();
        p.lat=57.78;p.lon=12.92;p.accuracy=4.5f;p.x=.25;p.y=.75;
        p.wifi=-65;p.lte=-93;p.nr=-91;p.cellAge=Sample.MAX_AGE;
        p.wifiState="Connected, \"test\"\nÅ";p.cellState="Reported";p.network="Wi-Fi";
        p.internet=p.wifiInternet=Sample.VALIDATED;p.latency=0;
        p.put(WIFI_FREQUENCY,5180);p.put(WIFI_CHANNEL,36);p.put(WIFI_STANDARD,6);
        p.put(WIFI_LINK,866);p.put(WIFI_TX,721);p.put(WIFI_RX,962);
        p.put(WIFI_MAX_TX,1201);p.put(WIFI_MAX_RX,2402);
        p.put(LTE_RSSI,-77);p.put(LTE_RSRQ,-10);p.put(LTE_RSSNR,0);
        p.put(LTE_CQI,0);p.put(LTE_CQI_TABLE,1);p.put(LTE_TA,0);
        p.put(NR_SS_RSRQ,-11);p.put(NR_SS_SINR,0);
        p.put(NR_CSI_RSRP,-97);p.put(NR_CSI_RSRQ,-13);p.put(NR_CSI_SINR,-2);
        p.put(NR_CSI_CQI_TABLE,2);p.put(NR_TA,0);
        return p;
    }

    private static void reject(List<Sample> data,boolean indoor,int trim,boolean csv)throws IOException {
        StringWriter out=new StringWriter();
        try {
            Survey.export(data,indoor,trim,csv,out);
            throw new AssertionError("Invalid export accepted");
        } catch(IllegalArgumentException expected) {
            assert out.toString().isEmpty();
        }
    }

    public static void main(String[] args)throws IOException {
        Path folder=Paths.get(args[0]);
        Sample missing=new Sample(),fresh=measured(),stale=measured(),unlocated=new Sample();
        stale.cellAge++;stale.latency=-2;stale.cellState="Stale reading";
        unlocated.lat=Double.NaN;unlocated.lon=12.92;unlocated.x=.1;unlocated.y=Double.POSITIVE_INFINITY;
        unlocated.accuracy=Float.NaN;unlocated.wifi=-80;
        List<Sample> data=Arrays.asList(missing,fresh,stale,unlocated);
        for(int i=0;i<data.size();i++)data.get(i).time=1700000000000L+i*3000;
        reject(data,true,0,false);
        for(boolean csv:new boolean[]{false,true}){
            reject(data,false,-1,csv);
            reject(data,false,2,csv);
            for(int trim=0;trim<=1;trim++){
                try(Writer out=Files.newBufferedWriter(folder.resolve("route"+trim+(csv?".csv":".geojson")))){
                    Survey.export(data,false,trim,csv,out);
                }
            }
        }
        try(Writer out=Files.newBufferedWriter(folder.resolve("floor.csv"))){
            Survey.export(data,true,0,out);
        }
        Survey.Summary stats=new Survey.Summary(data,false);
        assert Double.isFinite(stats.meters) && stats.stale==1;
        assert stats.extraCounts.get(LTE_RSSNR)==1 && stats.extraCounts.get(WIFI_LINK)==2;
        assert "0.0 dB".equals(stats.extraMedians.get(NR_SS_SINR));
    }
}
