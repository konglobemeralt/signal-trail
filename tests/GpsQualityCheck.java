package io.signaltrail;

public class GpsQualityCheck {
    private static void check(boolean passed) {
        if (!passed) throw new AssertionError();
    }

    public static void main(String[] args) {
        for (float value : new float[]{0, -0.0f, -1, Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY})
            check("Waiting for GPS accuracy".equals(GpsQuality.warning(value)));
        check(GpsQuality.warning(30)==null);
        check(GpsQuality.warning(30.1f).equals(GpsQuality.warning(50)));
        check(GpsQuality.warning(50).contains(">30–50"));
        check(GpsQuality.warning(50.1f).contains(">50–100"));
        check(GpsQuality.warning(100).contains(">50–100"));
        check(GpsQuality.warning(100.1f).contains(">100"));

        // Monotonic timestamps relative to a nonzero device uptime.
        long t0=60000, limit=10000, rejected=t0+4000;
        GpsQuality quality=new GpsQuality();
        String[] state={"Recording"};
        Runnable expire=()->state[0]="GPS fix expired";
        Runnable old=quality.observe(t0,expire);
        check(GpsQuality.expiryDelay(t0,t0,limit)==10001);
        check(GpsQuality.display(state[0],t0,t0+limit,limit).equals("Recording"));
        check(GpsQuality.display(state[0],t0,t0+limit+1,limit).equals("GPS fix expired"));

        state[0]=GpsQuality.warning(40);
        Runnable warning=quality.observe(rejected,expire);
        check(!quality.newer(rejected-1) && !quality.newer(rejected));
        old.run();
        long t11=t0+11000;
        check(GpsQuality.expiryDelay(rejected,t11,limit)==3001);
        check(GpsQuality.display(state[0],t0,t11,limit).equals(GpsQuality.warning(40)));
        check(GpsQuality.withCount("12345 points",state[0]).startsWith("12345 points · GPS uncertainty"));
        check(GpsQuality.expiryDelay(rejected,t0+15000,limit)==0);
        warning.run();
        check(state[0].equals("GPS fix expired"));

        long recovered=t0+16000;
        check(quality.newer(recovered) && GpsQuality.warning(4)==null);
        state[0]="Recording";
        Runnable latest=quality.observe(recovered,expire);
        warning.run();
        check(GpsQuality.display(state[0],recovered,recovered,limit).equals("Recording"));
        latest.run();
        check(state[0].equals("GPS fix expired"));
        System.out.println("PASS GPS thresholds, expiry, warning replacement, count and recovery");
    }
}
