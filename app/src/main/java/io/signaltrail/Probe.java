package io.signaltrail;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import android.os.SystemClock;

/** User-enabled, single small HTTPS request on the current default network. */
final class Probe {
    interface Measurer {
        void measure(Context context, Sample sample);
    }

    interface Opener {
        HttpURLConnection open(Network network, URL url) throws IOException;
    }

    // Injectable hooks for deterministic probe/timeout testing; default to real HTTPS 204 probe.
    static volatile Measurer measurer = Probe::measureReal;
    static volatile Opener opener = (n, url) -> (HttpURLConnection) n.openConnection(url);

    static void measure(Context context, Sample s) {
        measurer.measure(context, s);
    }

    static void resetMeasurer() {
        measurer = Probe::measureReal;
        opener = (n, url) -> (HttpURLConnection) n.openConnection(url);
    }

    static void measureReal(Context context, Sample s) {
        if (Thread.currentThread().isInterrupted()) return;
        HttpURLConnection conn=null;
        try {
            ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
            Network n=cm.getActiveNetwork();
            if(n==null || !Sample.VALIDATED.equals(s.internet))return;
            URL url=new URL("https://connectivitycheck.gstatic.com/generate_204");
            long start=SystemClock.elapsedRealtime();
            conn=opener.open(n,url);
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(2500);
            conn.setReadTimeout(2500);
            conn.setRequestProperty("User-Agent","SignalTrail/2.4 (Android)");
            int code=conn.getResponseCode();
            if(Thread.currentThread().isInterrupted())return;
            if(n.equals(cm.getActiveNetwork()))
                s.latency=code==204?(int)(SystemClock.elapsedRealtime()-start):-2;
        }catch(IOException|RuntimeException e){
            // Only suppress when this probe thread was actually interrupted by shutdown;
            // ordinary SocketTimeoutException (an InterruptedIOException subclass) must record -2.
            if(Thread.currentThread().isInterrupted())return;
            s.latency=-2;
        }finally{
            if(conn!=null)conn.disconnect();
        }
    }
}
