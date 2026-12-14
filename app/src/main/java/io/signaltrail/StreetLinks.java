package io.signaltrail;

import android.content.Intent;
import android.net.Uri;
import java.util.Locale;

final class StreetLinks {
    private StreetLinks(){}
    /** Universal Maps links open the installed app or an HTTPS browser. */
    static Intent open(Sample s,boolean panorama){
        if(!(Math.abs(s.lat)<=90&&Math.abs(s.lon)<=180))throw new IllegalArgumentException();
        String point=String.format(Locale.US,"%.6f,%.6f",s.lat,s.lon);
        Uri.Builder link=Uri.parse("https://www.google.com/maps/"+(panorama?"@":"search/"))
                .buildUpon().appendQueryParameter("api","1");
        if(panorama)link.appendQueryParameter("map_action","pano").appendQueryParameter("viewpoint",point);
        else link.appendQueryParameter("query",point);
        return new Intent(Intent.ACTION_VIEW,link.build());
    }
}
