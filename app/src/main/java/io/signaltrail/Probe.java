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
    static void measure(Context context, Sample s) {
        HttpURLConnection conn=null;
        try {
            ConnectivityManager cm=context.getSystemService(ConnectivityManager.class);
            Network n=cm.getActiveNetwork();
            if(n==null || !Sample.VALIDATED.equals(s.internet))return;
            URL url=new URL("https://connectivitycheck.gstatic.com/generate_204");
            long start=SystemClock.elapsedRealtime();
            conn=(HttpURLConnection)n.openConnection(url);
            conn.setInstanceFollowRedirects(false);
            conn.setUseCaches(false);
            conn.setConnectTimeout(2500);
            conn.setReadTimeout(2500);
            conn.setRequestProperty("User-Agent","SignalTrail/2.4 (Android)");
            int code=conn.getResponseCode();
            if(n.equals(cm.getActiveNetwork()))
                s.latency=code==204?(int)(SystemClock.elapsedRealtime()-start):-2;
        }catch(IOException|RuntimeException e){
            s.latency=-2;
        }finally{
            if(conn!=null)conn.disconnect();
        }
    }
}
