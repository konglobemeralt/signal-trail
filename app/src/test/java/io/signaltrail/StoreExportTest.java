package io.signaltrail;

import android.content.Context;
import java.io.StringWriter;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {29, 35})
public class StoreExportTest {
    @Test public void exportAfterReopenKeepsZeroAndSkipsMissingAndStaleValues() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        Sample first = new Sample();
        first.lat = 57.7;
        first.lon = 12.9;
        first.accuracy = 5;
        first.wifi = -61;
        first.lte = -95;
        first.nr = -103;
        first.cellAge = Sample.MAX_AGE;
        first.put(Metric.LTE_CQI, 0);
        first.put(Metric.NR_SS_SINR, 0);
        first.put(Metric.WIFI_FREQUENCY, 5180);
        long id;
        try (Store store = new Store(context)) {
            id = store.create("Test", false);
            first.time = 123;
            store.add(id, first);
            first.time = 3123;
            first.cellAge++;
            store.add(id, first);
            Sample missing = new Sample();
            missing.time = 6123;
            store.add(id, missing);
            store.getWritableDatabase().execSQL(
                    "UPDATE samples SET lat=NULL,accuracy=NULL WHERE time=6123");
        }
        try (Store store = new Store(context)) {
            List<Sample> samples = store.load(id);
            StringWriter file = new StringWriter();
            Survey.export(samples, false, 0, file);
            JSONArray features = new JSONObject(file.toString()).getJSONArray("features");
            assertEquals(3, features.length());
            JSONObject fresh = features.getJSONObject(0).getJSONObject("properties");
            JSONObject stale = features.getJSONObject(1).getJSONObject("properties");
            JSONObject empty = features.getJSONObject(2).getJSONObject("properties");
            assertEquals(0, fresh.getInt("lte_cqi"));
            assertEquals(0, fresh.getInt("nr_ss_sinr_db"));
            assertEquals(5180, stale.getInt("wifi_frequency_mhz"));
            assertEquals(-61, stale.getInt("wifi_rssi_dbm"));
            assertEquals(Sample.MAX_AGE+1, stale.getLong("cell_age_ms"));
            for (Metric m : Metric.ALL) {
                assertTrue(m.key, empty.has(m.key) && empty.isNull(m.key));
                if (m.group != 0) assertTrue(m.key, stale.has(m.key) && stale.isNull(m.key));
            }
            assertTrue(features.getJSONObject(2).isNull("geometry"));
            assertTrue(empty.isNull("accuracy_m"));
        }
    }
}
