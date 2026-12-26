package io.signaltrail;

final class GpsQuality {
    private static final int LIMIT = 30;

    private long latest;

    boolean newer(long stamp) { return stamp>latest; }

    Runnable observe(long stamp, Runnable expire) {
        latest=stamp;
        return () -> {
            if (latest==stamp) expire.run();
        };
    }

    static long expiryDelay(long stamp, long now, long limit) {
        return Math.max(0, stamp + limit + 1 - now);
    }

    static String withCount(String count, String status) {
        return count + " · " + status;
    }

    static String display(String status,long fix,long now,long limit) {
        if (!"Recording".equals(status)) return status;
        return fix>0 && now>=fix && now-fix<=limit ? status : "GPS fix expired";
    }

    // Bucket rejected fixes to avoid refreshing the notification for minor drift.
    static String warning(float metres) {
        if (!(metres > 0) || !Float.isFinite(metres)) return "Waiting for GPS accuracy";
        if (metres <= LIMIT) return null;
        String range = metres <= 50 ? ">30–50" : metres <= 100 ? ">50–100" : ">100";
        return "GPS uncertainty " + range + " m • Need ≤" + LIMIT + " m";
    }
}
