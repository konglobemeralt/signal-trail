package io.signaltrail;

public class GpsQualityCheck {
    public static void main(String[] args) {
        GpsQuality quality=new GpsQuality();
        String[] state={"Recording"};
        Runnable expire=()->state[0]="GPS fix expired";
        Runnable old=quality.observe(100,expire);
        state[0]=GpsQuality.warning(70);
        Runnable warning=quality.observe(200,expire);
        old.run();
        assert state[0].equals(GpsQuality.warning(70));
        assert !quality.newer(199) && !quality.newer(200);
        assert GpsQuality.display(state[0],100,10101,10000).equals(state[0]);
        warning.run();
        assert state[0].equals("GPS fix expired");
        state[0]="Recording";
        Runnable latest=quality.observe(300,expire);
        warning.run();
        assert GpsQuality.display(state[0],300,10300,10000).equals("Recording");
        assert GpsQuality.display(state[0],300,10301,10000).equals("GPS fix expired");
        latest.run();
        assert state[0].equals("GPS fix expired");
        for (float value : new float[]{0, -1, Float.NaN, Float.POSITIVE_INFINITY})
            assert "Waiting for GPS accuracy".equals(GpsQuality.warning(value));
        assert GpsQuality.warning(30) == null;
        assert GpsQuality.warning(30.1f).equals(GpsQuality.warning(50));
        assert GpsQuality.warning(51).contains(">50–100");
        assert GpsQuality.warning(101).contains(">100");
    }
}
