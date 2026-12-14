package io.signaltrail;

import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.function.Consumer;
import static android.Manifest.permission.*;

/** A short-lived request to center the map. No access to Recorder or Store. */
final class StreetPreview implements LocationListener {
    private final LocationManager lm;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private Consumer<Location> result;
    private Location best;
    private final Runnable timeout=()->complete(best);
    private final Runnable settle=()->complete(best);

    StreetPreview(Context context){lm=context.getSystemService(LocationManager.class);}

    boolean pending(){return result!=null;}

    void locate(Context context,Consumer<Location> callback){
        cancel();
        result=callback;
        boolean gps=context.checkSelfPermission(ACCESS_FINE_LOCATION)==0 &&
                request(LocationManager.GPS_PROVIDER);
        boolean network=context.checkSelfPermission(ACCESS_COARSE_LOCATION)==0 &&
                request(LocationManager.NETWORK_PROVIDER);
        if(!gps&&!network){complete(null);return;}
        timer.postDelayed(timeout,25000);
    }

    private boolean request(String provider){
        if(lm==null)return false;
        try{
            if(!lm.isProviderEnabled(provider))return false;
            lm.requestLocationUpdates(provider,1000,0,this,Looper.getMainLooper());
            Location cached=lm.getLastKnownLocation(provider);
            if(cached!=null)timer.post(()->onLocationChanged(cached));
            return true;
        }catch(IllegalArgumentException|SecurityException ignored){return false;}
    }

    @Override public void onLocationChanged(Location location){
        if(!pending()||!location.hasAccuracy()||!(location.getAccuracy()>0))return;
        long age=SystemClock.elapsedRealtimeNanos()-location.getElapsedRealtimeNanos();
        if(age<0||age>30000000000L||!(Math.abs(location.getLatitude())<=90)
                ||!(Math.abs(location.getLongitude())<=180))return;
        if(best==null)timer.postDelayed(settle,3000);
        if(best==null||location.getAccuracy()<best.getAccuracy())best=new Location(location);
        if(best.getAccuracy()<=50)complete(best);
    }

    private void complete(Location fix){
        Consumer<Location> callback=result;
        cancel();
        if(callback!=null)callback.accept(fix);
    }

    void cancel(){
        timer.removeCallbacksAndMessages(null);
        if(result!=null&&lm!=null){
            try{lm.removeUpdates(this);}catch(SecurityException ignored){}
        }
        result=null;best=null;
    }

    @Override public void onProviderDisabled(String provider){}
    @Override public void onProviderEnabled(String provider){}
    @Override public void onStatusChanged(String provider,int status,Bundle extras){}
}
