package io.signaltrail;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/** Reads the unframed DataOutputStream records saved by Signal Trail 1.0. */
final class Legacy {
    private Legacy() {}

    // Fixed fields (36 bytes), then a two-byte UTF length and "4G", "5G" or "Mobile".
    // Inspect a bounded window, never allocate based on the length in damaged input.
    // On a partial write in the middle, find the next complete, plausible record.
    static boolean importRecords(InputStream source, Consumer<Sample> save) throws IOException {
        BufferedInputStream input = new BufferedInputStream(source);
        byte[] window = new byte[44];
        ByteBuffer data = ByteBuffer.wrap(window);
        int size = 0;
        boolean damaged = false;
        while (true) {
            while (size < window.length) {
                int n = input.read(window, size, window.length - size);
                if (n == -1) break;
                size += n;
            }
            if (size < 40) return damaged || size != 0;
            Sample sample = decode(data, size);
            int consumed;
            if (sample == null) {
                damaged = true;
                consumed = 1;
            } else {
                save.accept(sample);
                consumed = 38 + data.getShort(36);
            }
            size -= consumed;
            System.arraycopy(window, consumed, window, 0, size);
        }
    }

    private static Sample decode(ByteBuffer data, int size) {
        int length = data.getShort(36);
        if ((length != 2 && length != 6) || 38 + length > size) return null;
        String radio = new String(data.array(), 38, length, StandardCharsets.US_ASCII);
        if (!"4G".equals(radio) && !"5G".equals(radio) && !"Mobile".equals(radio)) return null;
        Sample s = new Sample();
        s.lat = data.getDouble(0);
        s.lon = data.getDouble(8);
        s.accuracy = data.getFloat(16);
        s.time = data.getLong(20);
        s.wifi = data.getInt(28);
        int cell = data.getInt(32);
        if (!(Math.abs(s.lat) <= 90 && Math.abs(s.lon) <= 180)
                || !Float.isFinite(s.accuracy) || s.accuracy < 0
                || s.time <= 0 || s.time > 7258118400000L // 2200-01-01
                || s.wifi < -126 || s.wifi > 0 || cell < -156 || cell > 0
                || ("Mobile".equals(radio) && cell != 0)) return null;
        if ("4G".equals(radio)) s.lte = cell;
        if ("5G".equals(radio)) s.nr = cell;
        s.wifiState = s.wifi == 0 ? "No v1 reading" : "Imported from v1";
        s.cellState = cell == 0 ? "v1 " + radio + " · no reading" : "Imported from v1 · age unknown";
        return s;
    }
}
