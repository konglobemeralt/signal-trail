package io.signaltrail;

/** One reading. Only the original three power fields use 0 to represent missing values. */
final class Sample {
    static final String VALIDATED="Validated", PORTAL="Sign in", UNVERIFIED="Unverified",
            OFFLINE="Offline", UNKNOWN="Unknown";
    static final long MAX_AGE=10000;
    static final String[] LAYERS={"Wi-Fi","4G","5G","Internet","Latency"};
    static final String[] METRICS={"Wi-Fi RSSI","4G LTE RSRP","5G NR SS-RSRP",
            "Android validation • active network","HTTPS response • active network"};
    long time, cellAge=-1;
    double lat,lon,x,y;
    float accuracy;
    int wifi,lte,nr,latency=-1;
    String wifiState=UNKNOWN,cellState=UNKNOWN,network=UNKNOWN,
            internet=UNKNOWN,cellInternet=UNKNOWN,wifiInternet=UNKNOWN;

    // Unlike the original power-only fields, secondary metrics can legitimately be zero.
    private final int[] extra=new int[Metric.EXTRA.length];
    Sample(){clearExtra();}
    void clearExtra(){java.util.Arrays.fill(extra,Integer.MAX_VALUE);}

    void put(Metric m,int value){
        if(m.ordinal()<3)throw new IllegalArgumentException("Expected a secondary measurement");
        extra[m.ordinal()-3]=value;
    }

    Integer get(Metric m){
        if(m.group!=0 && cellAge>MAX_AGE)return null;
        int n=m.ordinal();
        if(n<3){
            int dbm=n==0?wifi:n==1?lte:nr;
            return dbm==0?null:dbm;
        }
        int reading=extra[n-3];
        return reading==Integer.MAX_VALUE?null:reading;
    }

    int value(int layer){
        switch(layer){
            case 0: return wifi;
            case 1: return cellAge>MAX_AGE?0:lte;
            case 2: return cellAge>MAX_AGE?0:nr;
            case 4: return latency;
            default: return 0;
        }
    }

    int band(int layer){
        if(layer==3){
            if(VALIDATED.equals(internet))return 3;
            if(OFFLINE.equals(internet))return 1;
            return (PORTAL.equals(internet)||UNVERIFIED.equals(internet))?2:0;
        }
        if(layer==4)return latency==-1?0:latency<0||latency>600?1:latency>200?2:3;
        Metric m=Metric.ALL[layer];
        return m.band(get(m));
    }

    String reading(int layer){
        if(layer==3)return internet;
        int v=value(layer);
        if(layer==4)return v==-1?"Untested":v<0?"Failed":v+" ms";
        return v==0?"—":v+" dBm";
    }
}
