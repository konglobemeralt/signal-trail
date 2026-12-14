package io.signaltrail;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Run with java -ea after compiling with Legacy and Sample. */
public class LegacyCheck {
    private static byte[] record(long time, int cell, String radio) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.writeDouble(51.5);
            out.writeDouble(-0.15);
            out.writeFloat(6.5f);
            out.writeLong(time);
            out.writeInt(-51);
            out.writeInt(cell);
            out.writeUTF(radio);
        }
        return bytes.toByteArray();
    }

    private static void verify(boolean damaged, long[] times, byte[]... records) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (byte[] part : records) bytes.write(part);
        List<Sample> loaded = new ArrayList<>();
        boolean recovered = Legacy.importRecords(new ByteArrayInputStream(bytes.toByteArray()), loaded::add);
        assert recovered == damaged;
        assert loaded.size() == times.length;
        for (int i = 0; i < times.length; i++) {
            Sample s = loaded.get(i);
            assert s.time == times[i] && s.lat == 51.5 && s.lon == -0.15 && s.accuracy == 6.5f;
            assert s.wifi == -51 && s.cellAge == -1 && s.latency == -1;
            assert s.lte == (s.time == 100 ? -85 : 0);
            assert s.nr == (s.time == 300 ? -107 : 0);
            assert Sample.UNKNOWN.equals(s.internet);
        }
    }

    public static void main(String[] args) throws IOException {
        byte[] lte = record(100, -85, "4G");
        byte[] none = record(200, 0, "Mobile");
        byte[] nr = record(300, -107, "5G");
        verify(false, new long[]{});
        verify(false, new long[]{100, 200, 300}, lte, none, nr);
        for (byte[] record : new byte[][]{none, lte}) {
            for (int i = 1; i < record.length; i++) {
                byte[] partial = Arrays.copyOf(record, i);
                verify(true, new long[]{100}, lte, partial);
                verify(true, new long[]{100, 300}, lte, partial, nr);
            }
        }
        verify(true, new long[]{300}, record(10, Integer.MAX_VALUE, "4G"), nr);
        verify(true, new long[]{300}, record(10, 0, "Invalid"), nr);
        verify(true, new long[]{300}, record(-1, -75, "4G"), nr);
        System.out.println("Legacy migration checks passed");
    }
}
