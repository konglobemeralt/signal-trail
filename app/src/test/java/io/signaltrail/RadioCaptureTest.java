package io.signaltrail;

import android.net.wifi.WifiInfo;
import android.os.Build;
import android.telephony.CellSignalStrength;
import android.telephony.CellSignalStrengthLte;
import android.telephony.CellSignalStrengthNr;
import java.util.Arrays;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static io.signaltrail.Metric.*;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

/** Android 10 and 15 fixtures. The hidden fields are only used here to synthesize modem reports. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk={29,35})
public class RadioCaptureTest {
    private static void has(Sample s, Metric m, int value) {
        assertEquals(m.name(), Integer.valueOf(value), s.get(m));
    }

    @Test public void primaryChannels() {
        assertEquals(1, Radio.channel(2412));
        assertEquals(13, Radio.channel(2472));
        assertEquals(14, Radio.channel(2484));
        assertEquals(36, Radio.channel(5180));
        assertEquals(149, Radio.channel(5745));
        assertEquals(2, Radio.channel(5935));
        assertEquals(1, Radio.channel(5955));
        assertEquals(5, Radio.channel(5975));
        assertEquals(233, Radio.channel(7115));
        assertEquals(1, Radio.channel(58320));
        for (int bad : new int[]{-1, 0, 2413, 2477, 5184, 5900, 5945, 5956, 7125, 69121}) {
            assertEquals(Integer.toString(bad), -1, Radio.channel(bad));
        }
    }

    @Test public void frequencyDoesNotDependOnRecognizingTheChannel() {
        WifiInfo info = callConstructor(WifiInfo.class);
        setField(info, "mFrequency", 4920);
        Sample s = new Sample();
        Radio.connectedWifi(info, s);
        has(s, WIFI_FREQUENCY, 4920);
        assertNull(s.get(WIFI_CHANNEL));
        setField(info, "mFrequency", -1);
        Sample missing = new Sample();
        Radio.connectedWifi(info, missing);
        assertNull(missing.get(WIFI_FREQUENCY));
        assertNull(missing.get(WIFI_CHANNEL));
    }

    @Test public void connectedWifiKeepsLinkRatesWithoutRssi() {
        WifiInfo info = callConstructor(WifiInfo.class);
        setField(info, "mRssi", -127);
        setField(info, "mFrequency", 5975);
        setField(info, "mLinkSpeed", 866);
        setField(info, "mTxLinkSpeed", 433);
        setField(info, "mRxLinkSpeed", -1);
        if (Build.VERSION.SDK_INT >= 30) {
            setField(info, "mWifiStandard", 6);
            setField(info, "mMaxSupportedTxLinkSpeed", 1200);
            setField(info, "mMaxSupportedRxLinkSpeed", 2400);
        }
        Sample s = new Sample();
        Radio.connectedWifi(info, s);
        assertNull(s.get(WIFI_RSSI));
        has(s, WIFI_FREQUENCY, 5975);
        has(s, WIFI_CHANNEL, 5);
        has(s, WIFI_LINK, 866);
        has(s, WIFI_TX, 433);
        assertNull(s.get(WIFI_RX));
        if (Build.VERSION.SDK_INT >= 30) {
            has(s, WIFI_STANDARD, 6);
            has(s, WIFI_MAX_TX, 1200);
            has(s, WIFI_MAX_RX, 2400);
        } else {
            assertNull(s.get(WIFI_STANDARD));
            assertNull(s.get(WIFI_MAX_TX));
            assertNull(s.get(WIFI_MAX_RX));
        }
    }

    @Test public void simultaneousLteAndNrKeepZerosAndRejectUnavailable() {
        CellSignalStrengthLte lte = callConstructor(CellSignalStrengthLte.class);
        setField(lte, "mRssi", -78);
        setField(lte, "mRsrp", -104);
        setField(lte, "mRsrq", -13);
        setField(lte, "mRssnr", Build.VERSION.SDK_INT == 29 ? 130 : 13);
        setField(lte, "mCqi", 0);
        setField(lte, "mTimingAdvance", 0);
        CellSignalStrengthNr nr = callConstructor(CellSignalStrengthNr.class);
        setField(nr, "mSsRsrp", -95);
        setField(nr, "mSsRsrq", -8);
        setField(nr, "mSsSinr", 0);
        setField(nr, "mCsiRsrp", -94);
        setField(nr, "mCsiRsrq", -7);
        setField(nr, "mCsiSinr", 12);
        if (Build.VERSION.SDK_INT >= 31) {
            setField(lte, "mCqiTableIndex", 4);
            setField(nr, "mCsiCqiTableIndex", 2);
        }
        if (Build.VERSION.SDK_INT >= 34) setField(nr, "mTimingAdvance", 0);
        Sample s = new Sample();
        Radio.cellReports(Arrays.<CellSignalStrength>asList(nr, lte), s);
        has(s, LTE_RSRP, -104);
        has(s, LTE_RSSI, -78);
        has(s, LTE_RSRQ, -13);
        has(s, LTE_RSSNR, 13);
        has(s, LTE_CQI, 0);
        has(s, LTE_TA, 0);
        has(s, NR_SS_RSRP, -95);
        has(s, NR_SS_RSRQ, -8);
        has(s, NR_SS_SINR, 0);
        has(s, NR_CSI_RSRP, -94);
        has(s, NR_CSI_RSRQ, -7);
        has(s, NR_CSI_SINR, 12);
        if (Build.VERSION.SDK_INT >= 31) {
            has(s, LTE_CQI_TABLE, 4);
            has(s, NR_CSI_CQI_TABLE, 2);
        } else {
            assertNull(s.get(LTE_CQI_TABLE));
            assertNull(s.get(NR_CSI_CQI_TABLE));
        }
        if (Build.VERSION.SDK_INT >= 34) has(s, NR_TA, 0);
        else assertNull(s.get(NR_TA));
        s.cellAge = Sample.MAX_AGE + 1;
        assertNull(s.get(LTE_CQI));
        assertNull(s.get(NR_CSI_RSRP));
    }

    @Test public void secondaryOnlyReportsDoNotLeakAcrossCells() {
        CellSignalStrengthLte first = callConstructor(CellSignalStrengthLte.class);
        setField(first, "mCqi", 12);
        setField(first, "mRssnr", 301);
        CellSignalStrengthLte second = callConstructor(CellSignalStrengthLte.class);
        setField(second, "mRsrp", -120);
        CellSignalStrengthNr nr = callConstructor(CellSignalStrengthNr.class);
        setField(nr, "mSsSinr", -8);
        setField(nr, "mCsiSinr", 42);
        Sample s = new Sample();
        Radio.cellReports(Arrays.<CellSignalStrength>asList(first, nr), s);
        has(s, LTE_CQI, 12);
        assertNull(s.get(LTE_RSSNR));
        assertNull(s.get(LTE_RSRP));
        has(s, NR_SS_SINR, -8);
        assertNull(s.get(NR_CSI_SINR));
        assertNull(s.get(NR_SS_RSRP));
        Sample other = new Sample();
        Radio.cellReports(Arrays.<CellSignalStrength>asList(first, second), other);
        has(other, LTE_RSRP, -120);
        assertNull(other.get(LTE_CQI));
    }
}
