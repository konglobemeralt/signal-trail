package io.signaltrail;

final class GpsQuality {
    private static final int LIMIT = 30;

    // Bucket rejected fixes to avoid refreshing the notification for minor drift.
    static String warning(float metres) {
        if (!(metres > 0) || !Float.isFinite(metres)) return "Waiting for GPS accuracy";
        if (metres <= LIMIT) return null;
        String range = metres <= 50 ? ">30–50" : metres <= 100 ? ">50–100" : ">100";
        return "GPS uncertainty " + range + " m • Need ≤" + LIMIT + " m";
    }
}
