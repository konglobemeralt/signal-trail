package io.signaltrail;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

final class Store extends SQLiteOpenHelper {
    private static final String EXTRA_PROJECTION = extraColumns("");
    private final File legacy;

    Store(Context context) {
        super(context.getApplicationContext(), "surveys.db", null, 2);
        legacy = context.getFileStreamPath("trail");
    }

    private static String extraColumns(String type) {
        StringBuilder columns = new StringBuilder();
        for (Metric m : Metric.EXTRA) columns.append(',').append(m.key).append(type);
        return columns.toString();
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE surveys (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "name TEXT NOT NULL, indoor INTEGER NOT NULL, created INTEGER NOT NULL, " +
                "legacy INTEGER NOT NULL DEFAULT 0)");
        db.execSQL("CREATE TABLE samples (id INTEGER PRIMARY KEY, " +
                "survey INTEGER NOT NULL REFERENCES surveys(id) ON DELETE CASCADE, " +
                "time INTEGER NOT NULL, lat REAL, lon REAL, x REAL, y REAL, accuracy REAL, " +
                "wifi INTEGER NOT NULL, lte INTEGER NOT NULL, nr INTEGER NOT NULL, " +
                "cellAge INTEGER NOT NULL, latency INTEGER NOT NULL, " +
                "wifiState TEXT NOT NULL, cellState TEXT NOT NULL, network TEXT NOT NULL, " +
                "internet TEXT NOT NULL, cellInternet TEXT NOT NULL, wifiInternet TEXT NOT NULL" +
                extraColumns(" INTEGER") + ")");
        db.execSQL("CREATE INDEX samples_by_survey ON samples(survey, id)");

        // SQLiteOpenHelper wraps onCreate and its version update in one transaction.
        // On I/O failure the original file stays in place and the whole import retries.
        if (legacy.exists()) {
            try (FileInputStream in = new FileInputStream(legacy)) {
                long id = create(db, "Imported v1 survey", false, legacy.lastModified());
                boolean damaged = Legacy.importRecords(in, s -> insert(db, id, s));
                ContentValues v = new ContentValues();
                v.put("legacy", damaged ? 2 : 1);
                if (damaged) v.put("name", "Recovered v1 · damaged data");
                db.update("surveys", v, "id=?", key(id));
            } catch (IOException e) {
                throw new IllegalStateException("Cannot import the original trail", e);
            }
        }
    }

    @Override public void onOpen(SQLiteDatabase db) {
        // onOpen runs after the import commits. Keep a damaged source until its
        // survey is explicitly deleted. Never import twice, even after a crash.
        if (legacy.exists() && DatabaseUtils.queryNumEntries(db, "surveys", "legacy=1") != 0
                && !legacy.delete() && legacy.exists()) {
            Log.w("SignalTrail", "Original file retained after successful import");
        }
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        if (from != 1 || to != 2)
            throw new IllegalStateException("Unsupported survey database upgrade");
        // SQLiteOpenHelper wraps the upgrade in one transaction. Existing rows get
        // SQL NULL for each new measurement, preserving zero as a valid reading.
        for (Metric m : Metric.EXTRA)
            db.execSQL("ALTER TABLE samples ADD COLUMN " + m.key + " INTEGER");
    }

    static final class Trip {
        final long id, created;
        final boolean indoor;
        final String name;
        final int count;

        Trip(Cursor c) {
            id = c.getLong(0);
            created = c.getLong(1);
            indoor = c.getInt(2) != 0;
            name = c.getString(3);
            count = c.getInt(4);
        }
    }

    List<Trip> trips() {
        List<Trip> list = new ArrayList<>();
        String sql = "SELECT id, created, indoor, name, " +
                "(SELECT COUNT(*) FROM samples WHERE survey=surveys.id) " +
                "FROM surveys ORDER BY id DESC";
        try (Cursor c = getReadableDatabase().rawQuery(sql, null)) {
            while (c.moveToNext()) list.add(new Trip(c));
        }
        return list;
    }

    private static String[] key(long id) { return new String[]{Long.toString(id)}; }

    long create(String name, boolean indoor) {
        return create(getWritableDatabase(), name, indoor, System.currentTimeMillis());
    }

    private static long create(SQLiteDatabase db, String name, boolean indoor, long created) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("indoor", indoor);
        v.put("created", created);
        return db.insertOrThrow("surveys", null, v);
    }

    void rename(long id, String name) {
        ContentValues v = new ContentValues();
        v.put("name", name);
        if (getWritableDatabase().update("surveys", v, "id=?", key(id)) != 1)
            throw new IllegalStateException("Survey no longer exists");
    }

    void delete(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            boolean original = DatabaseUtils.queryNumEntries(db, "surveys",
                    "id=? AND legacy<>0", key(id)) != 0;
            // Do not report a successful deletion if private raw GPS data remains.
            if (original && legacy.exists() && !legacy.delete() && legacy.exists())
                throw new IllegalStateException("Cannot delete the original trail");
            db.delete("surveys", "id=?", key(id));
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    long add(long id, Sample s) {
        // A single SQLite insert commits atomically, including after process death.
        return insert(getWritableDatabase(), id, s);
    }

    void updateLatency(long sampleId, int latency) {
        ContentValues v = new ContentValues();
        v.put("latency", latency);
        getWritableDatabase().update("samples", v, "id=?", key(sampleId));
    }

    private static long insert(SQLiteDatabase db, long id, Sample s) {
        ContentValues v = new ContentValues();
        v.put("survey", id);
        v.put("time", s.time);
        v.put("lat", s.lat);
        v.put("lon", s.lon);
        v.put("x", s.x);
        v.put("y", s.y);
        v.put("accuracy", s.accuracy);
        v.put("wifi", s.wifi);
        v.put("lte", s.lte);
        v.put("nr", s.nr);
        v.put("cellAge", s.cellAge);
        v.put("latency", s.latency);
        v.put("wifiState", s.wifiState);
        v.put("cellState", s.cellState);
        v.put("network", s.network);
        v.put("internet", s.internet);
        v.put("cellInternet", s.cellInternet);
        v.put("wifiInternet", s.wifiInternet);
        for (Metric m : Metric.EXTRA) {
            Integer value = s.get(m);
            if (value != null) v.put(m.key, value);
        }
        return db.insertOrThrow("samples", null, v);
    }

    List<Sample> load(long id) { return load(id, 0); }

    List<Sample> load(long id, int skip) {
        List<Sample> list = new ArrayList<>();
        String sql = "SELECT time,lat,lon,x,y,accuracy,wifi,lte,nr,cellAge,latency," +
                "wifiState,cellState,network,internet,cellInternet,wifiInternet" + EXTRA_PROJECTION +
                " FROM samples WHERE survey=? ORDER BY id LIMIT -1 OFFSET ?";
        String[] params = {Long.toString(id), Integer.toString(Math.max(skip, 0))};
        try (Cursor c = getReadableDatabase().rawQuery(sql, params)) {
            while (c.moveToNext()) {
                Sample s = new Sample();
                s.time = c.getLong(0);
                s.lat = number(c, 1);
                s.lon = number(c, 2);
                s.x = number(c, 3);
                s.y = number(c, 4);
                s.accuracy = (float)number(c, 5);
                s.wifi = c.getInt(6);
                s.lte = c.getInt(7);
                s.nr = c.getInt(8);
                s.cellAge = c.getLong(9);
                s.latency = c.getInt(10);
                s.wifiState = c.getString(11);
                s.cellState = c.getString(12);
                s.network = c.getString(13);
                s.internet = c.getString(14);
                s.cellInternet = c.getString(15);
                s.wifiInternet = c.getString(16);
                int column = 17;
                for (Metric m : Metric.EXTRA) {
                    if (!c.isNull(column)) s.put(m, c.getInt(column));
                    column++;
                }
                list.add(s);
            }
        }
        return list;
    }

    private static double number(Cursor c, int index) {
        return c.isNull(index) ? Double.NaN : c.getDouble(index);
    }
}
