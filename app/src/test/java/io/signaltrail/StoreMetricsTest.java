package io.signaltrail;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = {29, 35})
public class StoreMetricsTest {
    private final Context context = RuntimeEnvironment.getApplication();

    // Freeze the released 2.2 schema here. Calling today's Store.onCreate would
    // silently test a database with all the new columns already in place.
    private void createVersion22() {
        try (SQLiteDatabase db = context.openOrCreateDatabase("surveys.db", 0, null)) {
            db.execSQL("CREATE TABLE surveys (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "name TEXT NOT NULL, indoor INTEGER NOT NULL, created INTEGER NOT NULL, " +
                    "legacy INTEGER NOT NULL DEFAULT 0)");
            db.execSQL("CREATE TABLE samples (id INTEGER PRIMARY KEY, " +
                    "survey INTEGER NOT NULL REFERENCES surveys(id) ON DELETE CASCADE, " +
                    "time INTEGER NOT NULL, lat REAL, lon REAL, x REAL, y REAL, accuracy REAL, " +
                    "wifi INTEGER NOT NULL, lte INTEGER NOT NULL, nr INTEGER NOT NULL, " +
                    "cellAge INTEGER NOT NULL, latency INTEGER NOT NULL, " +
                    "wifiState TEXT NOT NULL, cellState TEXT NOT NULL, network TEXT NOT NULL, " +
                    "internet TEXT NOT NULL, cellInternet TEXT NOT NULL, wifiInternet TEXT NOT NULL)");
            db.execSQL("CREATE INDEX samples_by_survey ON samples(survey, id)");
            db.execSQL("INSERT INTO surveys VALUES (17,'Walk',0,100,1), (21,'Home',1,200,0)");
            db.execSQL("INSERT INTO samples VALUES " +
                    "(41,17,110,52.5,-1.25,0,0,5.5,-51,-102,-93,450,86," +
                    "'Connected','Fresh','Wi-Fi','Validated','Unverified','Validated')," +
                    "(42,21,210,0,0,0.25,0.5,0,-62,0,0,-1,-1," +
                    "'Connected','Unknown','Wi-Fi','Validated','Unknown','Validated')");
            db.setVersion(1);
        }
    }

    private static Sample measured() {
        Sample s = new Sample();
        s.time = 310;
        s.put(Metric.LTE_RSSNR, 0);
        s.put(Metric.NR_SS_SINR, -7);
        s.put(Metric.WIFI_FREQUENCY, 5180);
        return s;
    }

    private static void assertMeasured(Sample s) {
        assertEquals(310, s.time);
        assertEquals(Integer.valueOf(0), s.get(Metric.LTE_RSSNR));
        assertEquals(Integer.valueOf(-7), s.get(Metric.NR_SS_SINR));
        assertEquals(Integer.valueOf(5180), s.get(Metric.WIFI_FREQUENCY));
    }

    private static void assertMissing(Sample s) {
        for (Metric m : Metric.EXTRA) assertNull(m.key, s.get(m));
    }

    @Test public void upgradeKeepsSurveysAndExistingSamples() {
        createVersion22();
        try (Store store = new Store(context)) {
            SQLiteDatabase db = store.getWritableDatabase();
            assertEquals(2, db.getVersion());
            List<Store.Trip> trips = store.trips();
            assertEquals(2, trips.size());
            assertEquals("Home", trips.get(0).name);
            assertTrue(trips.get(0).indoor);
            assertEquals(17, trips.get(1).id);
            assertEquals(100, trips.get(1).created);
            assertEquals(1, trips.get(1).count);
            Sample old = store.load(17).get(0);
            assertEquals(52.5, old.lat, 0);
            assertEquals(-1.25, old.lon, 0);
            assertEquals(5.5, old.accuracy, 0);
            assertEquals(-51, old.wifi);
            assertEquals(-102, old.lte);
            assertEquals(-93, old.nr);
            assertEquals(450, old.cellAge);
            assertEquals(86, old.latency);
            assertEquals("Wi-Fi", old.network);
            assertEquals("Unverified", old.cellInternet);
            assertEquals("Validated", old.wifiInternet);
            assertMissing(old);
            Sample home = store.load(21).get(0);
            assertEquals(0.25, home.x, 0);
            assertEquals(0.5, home.y, 0);
            assertMissing(home);
            try (Cursor row = db.rawQuery("SELECT * FROM samples WHERE id=41", null)) {
                assertTrue(row.moveToFirst());
                for (Metric m : Metric.EXTRA) assertTrue(m.key, row.isNull(row.getColumnIndexOrThrow(m.key)));
            }
            store.add(17, measured());
        }
        try (Store store = new Store(context)) {
            assertEquals(2, store.load(17).size());
            assertMissing(store.load(17).get(0));
            assertMeasured(store.load(17, 1).get(0));
            store.delete(17);
            assertTrue(store.load(17).isEmpty());
            assertEquals(1, store.load(21).size());
        }
    }

    @Test public void freshDatabaseSeparatesZeroFromMissingAcrossReopen() {
        long id;
        try (Store store = new Store(context)) {
            id = store.create("Room", true);
            store.add(id, measured());
            store.add(id, new Sample());
        }
        try (Store store = new Store(context)) {
            List<Sample> readings = store.load(id);
            assertEquals(2, readings.size());
            assertMeasured(readings.get(0));
            assertMissing(readings.get(1));
        }
    }
}
