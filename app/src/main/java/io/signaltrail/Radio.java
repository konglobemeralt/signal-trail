package io.signaltrail;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.SystemClock;
import android.telephony.CellSignalStrength;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import android.telephony.SignalStrength;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;
import java.util.List;

import static android.net.NetworkCapabilities.*;

/** Snapshot of what Android reports. No Wi-Fi scans, network requests or persistent identifiers. */
final class Radio {
    private Radio() {}

    static void read(Context ctx, Sample s) {
        s.wifi = s.lte = s.nr = 0;
        s.clearExtra();
        s.cellAge = -1;
        s.network = s.internet = s.wifiInternet = s.cellInternet = Sample.UNKNOWN;
        Links links = new Links();
        try {
            links.read(ctx.getSystemService(ConnectivityManager.class), s);
        } catch (RuntimeException unavailable) {
            // A service can disappear during a handover. Retain any completed observations.
        }
        if (links.wifi != null) s.wifiInternet = validation(links.wifi);
        if (links.mobile != null) s.cellInternet = validation(links.mobile);
        try {
            s.wifiState = wifi(ctx, links.wifi, s);
        } catch (SecurityException denied) {
            s.wifiState = "Access denied";
        } catch (RuntimeException unavailable) {
            s.wifiState = "Unavailable";
        }
        try {
            s.cellState = cellular(ctx, s);
        } catch (SecurityException denied) {
            s.cellState = "Access denied";
        } catch (UnsupportedOperationException unsupported) {
            s.cellState = "Unsupported";
        } catch (RuntimeException unavailable) {
            s.cellState = "Unavailable";
        }
    }

    private static String validation(NetworkCapabilities caps) {
        if (caps.hasCapability(NET_CAPABILITY_CAPTIVE_PORTAL)) return Sample.PORTAL;
        if (!caps.hasCapability(NET_CAPABILITY_INTERNET)) return Sample.UNKNOWN;
        return caps.hasCapability(NET_CAPABILITY_VALIDATED) ? Sample.VALIDATED : Sample.UNVERIFIED;
    }

    private static String transport(NetworkCapabilities caps) {
        if (caps.hasTransport(TRANSPORT_VPN)) return "VPN";
        if (caps.hasTransport(TRANSPORT_WIFI)) return "Wi-Fi";
        if (caps.hasTransport(TRANSPORT_CELLULAR)) return "Mobile";
        if (caps.hasTransport(TRANSPORT_ETHERNET)) return "Ethernet";
        return "Other";
    }

    private static final class Links {
        NetworkCapabilities wifi, mobile;

        // A one-shot query, never a request to bring up the other radio.
        @SuppressWarnings("deprecation")
        void read(ConnectivityManager cm, Sample s) {
            if (cm == null) return;
            Network active = cm.getActiveNetwork();
            if (active == null) {
                s.network = "None";
                s.internet = Sample.OFFLINE;
            } else {
                NetworkCapabilities caps = cm.getNetworkCapabilities(active);
                if (caps != null) {
                    s.network = transport(caps);
                    s.internet = validation(caps);
                    include(caps);
                }
            }
            for (Network n : cm.getAllNetworks()) {
                if (n.equals(active)) continue;
                NetworkCapabilities caps = cm.getNetworkCapabilities(n);
                if (caps != null) include(caps);
            }
        }

        void include(NetworkCapabilities caps) {
            // VPNs may list the underlying transports. Their validation belongs to the VPN.
            if (caps.hasTransport(TRANSPORT_VPN)) return;
            boolean w = caps.hasTransport(TRANSPORT_WIFI);
            boolean m = caps.hasTransport(TRANSPORT_CELLULAR);
            if (w == m) return;
            if (w && (wifi == null || Sample.UNKNOWN.equals(validation(wifi)))) wifi = caps;
            // Exclude carrier service networks such as IMS and MMS.
            if (m && mobile == null && !Sample.UNKNOWN.equals(validation(caps))) mobile = caps;
        }
    }

    @SuppressWarnings("deprecation")
    private static String wifi(Context ctx, NetworkCapabilities caps, Sample s) {
        WifiInfo info = null;
        if (Build.VERSION.SDK_INT >= 31 && caps != null && caps.getTransportInfo() instanceof WifiInfo) {
            info = (WifiInfo) caps.getTransportInfo();
        }
        if (info == null) {
            WifiManager manager = ctx.getApplicationContext().getSystemService(WifiManager.class);
            if (manager == null) return "Unsupported";
            if (!manager.isWifiEnabled()) return "Off";
            info = manager.getConnectionInfo();
        }
        if (info == null) return "Unavailable";
        if (info.getSupplicantState() != SupplicantState.COMPLETED) return "Not connected";
        return connectedWifi(info, s);
    }

    static String connectedWifi(WifiInfo info, Sample s) {
        int frequency = info.getFrequency();
        int channel = channel(frequency);
        // Frequency comes directly from WifiInfo. A channel number is derived
        // only for recognized primary channels, including on newer bands.
        put(s, Metric.WIFI_FREQUENCY, frequency, 1, Integer.MAX_VALUE - 1);
        if (channel > 0) s.put(Metric.WIFI_CHANNEL, channel);
        // The link rates are PHY estimates in Mbps. Android uses -1 for unknown.
        put(s, Metric.WIFI_LINK, info.getLinkSpeed(), 0, Integer.MAX_VALUE - 1);
        put(s, Metric.WIFI_TX, info.getTxLinkSpeedMbps(), 0, Integer.MAX_VALUE - 1);
        put(s, Metric.WIFI_RX, info.getRxLinkSpeedMbps(), 0, Integer.MAX_VALUE - 1);
        if (Build.VERSION.SDK_INT >= 30) {
            int standard = info.getWifiStandard();
            if (standard == 1 || (standard >= 4 && standard <= 8)) s.put(Metric.WIFI_STANDARD, standard);
            put(s, Metric.WIFI_MAX_TX, info.getMaxSupportedTxLinkSpeedMbps(), 0, Integer.MAX_VALUE - 1);
            put(s, Metric.WIFI_MAX_RX, info.getMaxSupportedRxLinkSpeedMbps(), 0, Integer.MAX_VALUE - 1);
        }
        int rssi = info.getRssi();
        if (rssi <= -127 || rssi >= 0) return "RSSI unavailable";
        s.wifi = rssi;
        return "Connected";
    }

    // Same channel numbering on API 29–35. Reject off-raster inputs instead of rounding.
    static int channel(int mhz) {
        if (mhz == 2484) return 14;
        if (mhz >= 2412 && mhz <= 2472 && (mhz - 2407) % 5 == 0) return (mhz - 2407) / 5;
        if (mhz >= 5160 && mhz <= 5885 && mhz % 5 == 0) return (mhz - 5000) / 5;
        if (mhz == 5935) return 2;
        if (mhz >= 5955 && mhz <= 7115 && (mhz - 5955) % 20 == 0) return (mhz - 5950) / 5;
        if (mhz >= 58320 && mhz <= 69120 && (mhz - 56160) % 2160 == 0) return (mhz - 56160) / 2160;
        return -1;
    }

    private static String cellular(Context ctx, Sample s) {
        if (!ctx.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEPHONY)) {
            return "Unsupported";
        }
        TelephonyManager tm = ctx.getSystemService(TelephonyManager.class);
        if (tm == null) return "Unavailable";
        int sub = Build.VERSION.SDK_INT >= 30 ? SubscriptionManager.getActiveDataSubscriptionId()
                : SubscriptionManager.getDefaultDataSubscriptionId();
        if (!SubscriptionManager.isValidSubscriptionId(sub)) return "No data SIM";
        SignalStrength strength = tm.createForSubscriptionId(sub).getSignalStrength();
        if (strength == null) return "No signal report";
        if (Build.VERSION.SDK_INT >= 30) {
            long timestamp = strength.getTimestampMillis();
            long now = SystemClock.elapsedRealtime();
            if (timestamp > 0 && timestamp <= now) s.cellAge = now - timestamp;
            if (s.cellAge > Sample.MAX_AGE) return "Stale reading";
        }
        return cellReports(strength.getCellSignalStrengths(), s);
    }

    static String cellReports(List<CellSignalStrength> reports, Sample s) {
        // Prefer a complete report. Never fill gaps using a different cell's values.
        CellSignalStrengthLte lte = null;
        CellSignalStrengthNr nr = null;
        for (CellSignalStrength signal : reports) {
            if (signal instanceof CellSignalStrengthLte) {
                CellSignalStrengthLte candidate = (CellSignalStrengthLte) signal;
                int dbm = candidate.getRsrp();
                if (dbm >= -140 && dbm <= -43 && lte == null) lte = candidate;
            } else if (signal instanceof CellSignalStrengthNr) {
                CellSignalStrengthNr candidate = (CellSignalStrengthNr) signal;
                int dbm = candidate.getSsRsrp();
                if (dbm >= -156 && dbm <= -31 && nr == null) nr = candidate;
            }
        }
        if (lte != null) {
            s.lte = lte.getRsrp();
            lteDetails(lte, s);
        }
        if (nr != null) {
            s.nr = nr.getSsRsrp();
            nrDetails(nr, s);
        }
        // Some devices provide quality or timing measurements without reporting power.
        for (CellSignalStrength signal : reports) {
            if (lte == null && signal instanceof CellSignalStrengthLte) {
                CellSignalStrengthLte candidate = (CellSignalStrengthLte) signal;
                if (lteDetails(candidate, s)) lte = candidate;
            } else if (nr == null && signal instanceof CellSignalStrengthNr) {
                CellSignalStrengthNr candidate = (CellSignalStrengthNr) signal;
                if (nrDetails(candidate, s)) nr = candidate;
            }
        }
        if (lte == null && nr == null) return "No LTE/NR report";
        return s.cellAge < 0 ? "Age unknown" : "Reported";
    }

    private static boolean put(Sample s, Metric metric, int value, int min, int max) {
        if (value < min || value > max) return false;
        s.put(metric, value);
        return true;
    }

    // Bounds follow AOSP CellSignalStrengthLte / CellSignalStrengthNr. Zero is valid
    // for several metrics. Integer.MAX_VALUE (CellInfo.UNAVAILABLE) is out of range.
    private static boolean lteDetails(CellSignalStrengthLte cell, Sample s) {
        boolean found = put(s, Metric.LTE_RSSI, cell.getRssi(), -113, -51);
        found |= put(s, Metric.LTE_RSRQ, cell.getRsrq(), -34, 3);
        int snr = cell.getRssnr();
        // Android 10 exposes tenths of a dB. Android 11 already applies integer division.
        if (Build.VERSION.SDK_INT == 29 && snr >= -200 && snr <= 300) snr /= 10;
        found |= put(s, Metric.LTE_RSSNR, snr, -20, 30);
        found |= put(s, Metric.LTE_CQI, cell.getCqi(), 0, 15);
        if (Build.VERSION.SDK_INT >= 31) {
            found |= put(s, Metric.LTE_CQI_TABLE, cell.getCqiTableIndex(), 1, 6);
        }
        found |= put(s, Metric.LTE_TA, cell.getTimingAdvance(), 0, 1282);
        return found;
    }

    private static boolean nrDetails(CellSignalStrengthNr cell, Sample s) {
        boolean found = put(s, Metric.NR_SS_RSRQ, cell.getSsRsrq(), -43, 20);
        found |= put(s, Metric.NR_SS_SINR, cell.getSsSinr(), -23, 40);
        found |= put(s, Metric.NR_CSI_RSRP, cell.getCsiRsrp(), -156, -31);
        found |= put(s, Metric.NR_CSI_RSRQ, cell.getCsiRsrq(), -20, -3);
        found |= put(s, Metric.NR_CSI_SINR, cell.getCsiSinr(), -23, 23);
        if (Build.VERSION.SDK_INT >= 31) {
            found |= put(s, Metric.NR_CSI_CQI_TABLE, cell.getCsiCqiTableIndex(), 1, 3);
        }
        if (Build.VERSION.SDK_INT >= 34) {
            found |= put(s, Metric.NR_TA, cell.getTimingAdvanceMicros(), 0, 1282);
        }
        return found;
    }
}
