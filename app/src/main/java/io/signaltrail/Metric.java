package io.signaltrail;

import java.util.Arrays;

/** Stable keys are used in both the SQL schema and exports. Thresholds only color the map. */
enum Metric {
    WIFI_RSSI(0,"wifi_rssi_dbm","RSSI","dBm","Received signal strength",-75,-60),
    LTE_RSRP(1,"lte_rsrp_dbm","RSRP","dBm","Reference signal power",-105,-95),
    NR_SS_RSRP(2,"nr_ss_rsrp_dbm","SS-RSRP","dBm","Synchronization signal power",-105,-95),

    WIFI_FREQUENCY(0,"wifi_frequency_mhz","Frequency","MHz","Primary channel center"),
    WIFI_CHANNEL(0,"wifi_channel","Channel","","Primary channel number"),
    WIFI_STANDARD(0,"wifi_standard","Standard","","Negotiated Wi-Fi generation"),
    WIFI_LINK(0,"wifi_link_mbps","Link rate","Mbps","Android’s reported link speed",50,200),
    WIFI_TX(0,"wifi_tx_mbps","TX rate","Mbps","Transmit link speed",50,200),
    WIFI_RX(0,"wifi_rx_mbps","RX rate","Mbps","Receive link speed",50,200),
    WIFI_MAX_TX(0,"wifi_max_tx_mbps","Max TX","Mbps","Maximum supported transmit rate"),
    WIFI_MAX_RX(0,"wifi_max_rx_mbps","Max RX","Mbps","Maximum supported receive rate"),

    LTE_RSSI(1,"lte_rssi_dbm","RSSI","dBm","Total received power",-85,-65),
    LTE_RSRQ(1,"lte_rsrq_db","RSRQ","dB","Reference signal quality",-15,-10),
    LTE_RSSNR(1,"lte_rssnr_db","RSSNR","dB","Reference signal to noise ratio",0,13),
    LTE_CQI(1,"lte_cqi","CQI","","Channel quality indicator",5,11),
    LTE_CQI_TABLE(1,"lte_cqi_table","CQI table","","Channel quality table index"),
    LTE_TA(1,"lte_timing_advance","Timing advance","","LTE timing advance index"),

    NR_SS_RSRQ(2,"nr_ss_rsrq_db","SS-RSRQ","dB","Synchronization signal quality",-15,-10),
    NR_SS_SINR(2,"nr_ss_sinr_db","SS-SINR","dB","Signal to interference and noise",0,13),
    NR_CSI_RSRP(2,"nr_csi_rsrp_dbm","CSI-RSRP","dBm","CSI reference signal power",-110,-90),
    NR_CSI_RSRQ(2,"nr_csi_rsrq_db","CSI-RSRQ","dB","CSI reference signal quality",-15,-10),
    NR_CSI_SINR(2,"nr_csi_sinr_db","CSI-SINR","dB","CSI signal to interference and noise",0,13),
    NR_CSI_CQI_TABLE(2,"nr_csi_cqi_table","CSI CQI table","","Channel quality table index"),
    NR_TA(2,"nr_timing_advance_us","Timing advance","µs","Uplink timing adjustment");

    static final Metric[] ALL=values();
    static final Metric[] EXTRA=Arrays.copyOfRange(ALL,3,ALL.length);
    final int group;
    int fair, strong;
    static void limits(int good,int minimum){
        if(minimum < -156 || good > -31 || minimum >= good)throw new IllegalArgumentException();
        LTE_RSRP.strong=NR_SS_RSRP.strong=good;
        LTE_RSRP.fair=NR_SS_RSRP.fair=minimum;
    }
    final String key,label,unit,meaning;
    Metric(int group,String key,String label,String unit,String meaning){
        this(group,key,label,unit,meaning,0,0);
    }
    Metric(int group,String key,String label,String unit,String meaning,int fair,int strong){
        this.group=group;this.key=key;this.label=label;this.unit=unit;
        this.meaning=meaning;this.fair=fair;this.strong=strong;
    }
    boolean mapped(){return strong>fair;}
    int band(Integer value){
        if(value==null||!mapped())return 0;
        return value>=strong?3:value>=fair?2:1;
    }
    String suffix(){return unit.isEmpty()?"":" "+unit;}
    String title(){return Sample.LAYERS[group]+" "+label;}
    String format(Integer value){
        if(value==null)return "—";
        if(this==WIFI_STANDARD){
            switch(value){
                case 1:return "Legacy";
                case 4:return "802.11n";
                case 5:return "802.11ac";
                case 6:return "802.11ax";
                case 7:return "802.11ad";
                case 8:return "802.11be";
                default:return "Code "+value;
            }
        }
        return value+suffix();
    }
}
