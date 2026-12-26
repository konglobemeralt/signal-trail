package io.signaltrail;

public class GpsQualityCheck {
    public static void main(String[] args) {
        for (float value : new float[]{0, -1, Float.NaN, Float.POSITIVE_INFINITY})
            assert "Waiting for GPS accuracy".equals(GpsQuality.warning(value));
        assert GpsQuality.warning(30) == null;
        assert GpsQuality.warning(30.1f).equals(GpsQuality.warning(50));
        assert GpsQuality.warning(51).contains(">50–100");
        assert GpsQuality.warning(101).contains(">100");
    }
}
