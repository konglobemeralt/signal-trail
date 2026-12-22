package io.signaltrail;

import java.io.IOException;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

final class Survey {
    // Minimum displacement floor (m) and combined-uncertainty multiplier for stationary GPS drift suppression.
    static final double MIN_DRIFT_DEADBAND_M = 4.0;
    static final double DRIFT_SIGMA_MULTIPLIER = 1.5;

    // The survey schema permits NULL positions and accuracy. Store represents
    // these as NaN. Keep the measurements, without inventing a position.
    private static boolean gpsPosition(Sample s) {
        return Math.abs(s.lat) <= 90 && Math.abs(s.lon) <= 180;
    }

    private static boolean floorPosition(Sample s) {
        return s.x>=0 && s.x<=1 && s.y>=0 && s.y<=1;
    }

    private static boolean accuracyKnown(Sample s) {
        return Float.isFinite(s.accuracy) && s.accuracy>=0;
    }

    static double distance(Sample a,Sample b) {
        double dy=Math.toRadians(b.lat-a.lat), dx=Math.toRadians(b.lon-a.lon);
        double h=Math.pow(Math.sin(dy/2),2)+Math.cos(Math.toRadians(a.lat))*
                Math.cos(Math.toRadians(b.lat))*Math.pow(Math.sin(dx/2),2);
        return 12742000*Math.asin(Math.sqrt(Math.min(1,h)));
    }

    /** The screen report and the comparison use the same measurements and thresholds. */
    static final class Summary {
        final boolean indoor;
        final int n;
        int validated,offline,unknown,portal,drops,failed,poor,stale;
        int gaps,driftSuppressedSteps,acceptedSegments;
        double meters;
        double rawMeters;
        double distanceUncertaintyMeters;
        final String[] median=new String[5];
        final int[] count=new int[5];
        final java.util.EnumMap<Metric,String> extraMedians=new java.util.EnumMap<>(Metric.class);
        final java.util.EnumMap<Metric,Integer> extraCounts=new java.util.EnumMap<>(Metric.class);

        Summary(List<Sample> list,boolean indoor){
            this.indoor=indoor;
            n=list.size();
            Sample prev=null;
            Sample anchor=null;
            double sigmaSqSum=0;
            double stationaryAccSum=0;
            int stationaryAccCount=0;
            for(Sample s:list){
                if(Sample.UNKNOWN.equals(s.internet))unknown++;
                if(Sample.VALIDATED.equals(s.internet))validated++;
                if(Sample.PORTAL.equals(s.internet))portal++;
                if(Sample.OFFLINE.equals(s.internet))offline++;
                if(s.latency==-2)failed++;
                if(s.cellAge>Sample.MAX_AGE)stale++;
                if(s.accuracy>30)poor++;
                boolean validGps=!indoor && gpsPosition(s) && accuracyKnown(s) && s.accuracy<=30;
                if(!indoor && prev!=null){
                    if(s.time>prev.time){
                        long dt=s.time-prev.time;
                        if(dt<=10000){
                            if(Sample.OFFLINE.equals(s.internet)&&Sample.VALIDATED.equals(prev.internet))drops++;
                            if(validGps && gpsPosition(prev) && accuracyKnown(prev) && prev.accuracy<=30){
                                rawMeters+=distance(prev,s);
                            }
                        }else{
                            gaps++;
                            anchor=null; // Never bridge distance across recording gaps > 10 s.
                        }
                    }else{
                        // Never bridge distance across duplicate or backward timestamps.
                        anchor=null;
                    }
                }
                if(validGps){
                    stationaryAccSum+=s.accuracy;
                    stationaryAccCount++;
                    if(anchor==null){
                        anchor=s;
                    }else{
                        double step=distance(anchor,s);
                        double combinedSigma=Math.hypot(anchor.accuracy,s.accuracy);
                        double deadband=Math.max(MIN_DRIFT_DEADBAND_M,DRIFT_SIGMA_MULTIPLIER*combinedSigma);
                        if(step>deadband){
                            meters+=step;
                            sigmaSqSum+=combinedSigma*combinedSigma;
                            acceptedSegments++;
                            anchor=s;
                        }else{
                            driftSuppressedSteps++;
                        }
                    }
                }else if(!indoor){
                    // Never bridge distance across invalid or poor (>30 m) GPS fixes.
                    anchor=null;
                }
                prev=s;
            }
            if(!indoor){
                if(acceptedSegments>0){
                    distanceUncertaintyMeters=Math.sqrt(sigmaSqSum);
                }else if(stationaryAccCount>0){
                    double avgAcc=stationaryAccSum/stationaryAccCount;
                    distanceUncertaintyMeters=Math.hypot(avgAcc,avgAcc);
                }
            }
            ArrayList<Integer> values=new ArrayList<>();
            for(Metric metric:Metric.ALL){
                // Channel numbers, CQI tables and Wi-Fi codes are categories.
                if(!metric.mapped())continue;
                values.clear();
                for(Sample s:list){
                    Integer v=s.get(metric);
                    if(v!=null)values.add(v);
                }
                if(metric.ordinal()<3){
                    median[metric.group]=median(values,metric.suffix());
                    count[metric.group]=values.size();
                }else if(!values.isEmpty()){
                    extraMedians.put(metric,median(values,metric.suffix()));
                    extraCounts.put(metric,values.size());
                }
            }
            values.clear();
            for(Sample s:list)if(s.latency>=0)values.add(s.latency);
            count[4]=values.size();median[4]=median(values," ms");
        }

        private static String median(List<Integer> values,String suffix){
            int m=values.size();
            if(m==0)return "—";
            Collections.sort(values);
            double mid=(values.get((m-1)/2).doubleValue()+values.get(m/2))/2.0;
            return String.format(Locale.US,"%.1f",mid)+suffix;
        }

        String distanceText(){
            if(indoor)return "Indoor";
            if(distanceUncertaintyMeters>0){
                String unc=distanceUncertaintyMeters<100
                        ?String.format(Locale.US,"±%.0f m",distanceUncertaintyMeters)
                        :String.format(Locale.US,"±%.2f km",distanceUncertaintyMeters/1000.0);
                return String.format(Locale.US,"~%.2f km (%s) GPS",meters/1000.0,unc);
            }
            return String.format(Locale.US,"~%.2f km GPS",meters/1000.0);
        }

        String overview(){
            return n+(n==1?" point":" points")+"   /   "+distanceText();
        }

        String breakdown(){
            String details=offline+" offline   •   "+portal+" sign-in   •   "+unknown+" unknown\n"
                    +(n-validated-offline-portal-unknown)+" unverified";
            if(!indoor)details+="\n"+drops+(drops==1?" observed drop":" observed drops")+" to offline";
            return details;
        }

        String quality(){
            String details=failed+(failed==1?" failed HTTPS check":" failed HTTPS checks");
            if(stale>0)details+="\n"+stale+" stale mobile reports excluded";
            if(poor>0)details+="\n"+poor+" older points above 30 m uncertainty";
            if(!indoor&&gaps>0)details+="\n"+gaps+(gaps==1?" recording gap":" recording gaps")+" over 10 s";
            if(!indoor&&driftSuppressedSteps>0){
                String kind=acceptedSegments==0
                        ?" stationary fixes within GPS uncertainty"
                        :" small steps within GPS uncertainty";
                details+="\n"+driftSuppressedSteps+kind+" filtered from distance (raw points kept)";
            }
            return details;
        }
    }

    static String report(List<Sample> list,boolean indoor){
        if(list.isEmpty())return "No points yet.";
        Summary summary=new Summary(list,indoor);
        StringBuilder text=new StringBuilder(summary.overview());
        text.append("\n\nActive internet\n").append(summary.validated).append("/").append(summary.n)
                .append(" validated by Android\n").append(summary.breakdown());
        text.append("\n\nMedian readings");
        for(int layer:new int[]{0,1,2,4}){
            text.append("\n").append(layer<3?Metric.ALL[layer].title():Sample.LAYERS[layer]).append("    ").append(summary.median[layer]);
            if(summary.count[layer]>0)text.append("  (").append(summary.count[layer]).append("/").append(summary.n).append(")");
        }
        for(Metric m:summary.extraMedians.keySet()){
            text.append("\n").append(m.title()).append("   ").append(summary.extraMedians.get(m))
                    .append("  (").append(summary.extraCounts.get(m)).append("/").append(summary.n).append(")");
        }
        return text.append("\n").append(summary.quality()).toString();
    }

    private static String quote(String s){
        StringBuilder result=new StringBuilder("\"");
        for(int i=0;i<s.length();i++){
            char ch=s.charAt(i);
            if(ch<32)result.append(String.format(Locale.US,"\\u%04x",(int)ch));
            else{
                if(ch=='"'||ch=='\\')result.append('\\');
                result.append(ch);
            }
        }
        return result.append('"').toString();
    }
    private static String csv(String s){return "\""+s.replace("\"","\"\"")+"\"";}
    private static String signal(int v){return v==0?"null":Integer.toString(v);}
    static void export(List<Sample> points, boolean indoor, int trim, Writer out)throws IOException{
        export(points,indoor,trim,indoor,out);
    }
    static void export(List<Sample> points, boolean indoor, int trim, boolean asCsv, Writer out)throws IOException{
        if(indoor&&!asCsv)throw new IllegalArgumentException("Floor plans use relative coordinates");
        if(trim<0 || trim>(points.size()-1)/2)
            throw new IllegalArgumentException("Trim would remove every point");
        if(asCsv){
            out.write(indoor?"x_fraction,y_fraction,":"latitude,longitude,accuracy_m,");
            out.write("time_ms,wifi_rssi_dbm,lte_rsrp_dbm,nr_ss_rsrp_dbm,cell_age_ms,wifi_state,cell_state,active_network,internet,wifi_internet,cell_internet,https_ms,https_state");
            for(Metric m:Metric.EXTRA)out.write(","+m.key);
            out.write("\r\n");
        }
        else out.write("{\"type\":\"FeatureCollection\",\"features\":[");
        for(int i=trim;i<points.size()-trim;i++){
            Sample s=points.get(i);
            String probe=s.latency==-1?"Untested":s.latency<0?"Failed":"OK";
            if(asCsv){
                if(indoor){
                    out.write(floorPosition(s)?s.x+","+s.y+",":",,");
                }else{
                    out.write(gpsPosition(s)?s.lat+","+s.lon+",":",,");
                    out.write(accuracyKnown(s)?s.accuracy+",":",");
                }
                out.write(s.time+","+(s.wifi==0?"":s.wifi)+","+(s.value(1)==0?"":s.lte)
                        +","+(s.value(2)==0?"":s.nr)+","+(s.cellAge<0?"":s.cellAge)+","+csv(s.wifiState)+","
                        +csv(s.cellState)+","+csv(s.network)+","+csv(s.internet)+","+csv(s.wifiInternet)+","
                        +csv(s.cellInternet)+","+(s.latency<0?"":s.latency)+","+probe);
                for(Metric m:Metric.EXTRA){
                    Integer value=s.get(m);
                    out.write(",");
                    if(value!=null)out.write(value.toString());
                }
                out.write("\r\n");
                continue;
            }
            if(i!=trim)out.write(",");
            out.write("{\"type\":\"Feature\",\"geometry\":");
            out.write(gpsPosition(s)?"{\"type\":\"Point\",\"coordinates\":["+s.lon+","+s.lat+"]}":"null");
            out.write(",\"properties\":{\"time_ms\":"+s.time+",\"accuracy_m\":"+(accuracyKnown(s)?s.accuracy:"null")
                    +",\"wifi_rssi_dbm\":"+signal(s.wifi)+",\"lte_rsrp_dbm\":"+signal(s.value(1))
                    +",\"nr_ss_rsrp_dbm\":"+signal(s.value(2))+",\"cell_age_ms\":"+(s.cellAge<0?"null":s.cellAge)
                    +",\"wifi_state\":"+quote(s.wifiState)+",\"cell_state\":"+quote(s.cellState)
                    +",\"active_network\":"+quote(s.network)+",\"internet\":"+quote(s.internet)
                    +",\"wifi_internet\":"+quote(s.wifiInternet)+",\"cell_internet\":"+quote(s.cellInternet)
                    +",\"https_ms\":"+(s.latency<0?"null":s.latency)+",\"https_state\":"+quote(probe));
            for(Metric m:Metric.EXTRA)out.write(","+quote(m.key)+":"+s.get(m));
            out.write("}}");
        }
        if(!asCsv)out.write("]}");
    }
}
