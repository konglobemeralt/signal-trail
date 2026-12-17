package io.signaltrail;

import android.app.AlertDialog;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.EnumMap;
import java.util.Locale;
import static io.signaltrail.Brand.*;

/** The live tab and a frozen measurement share the same rows, labels and units. */
final class SignalPanel {
    private final MainActivity a;
    private final boolean live;
    private final LinearLayout table;
    private final TextView when,context,connection,note;
    private final TextView[] tabs=new TextView[3];
    private final EnumMap<Metric,TextView> values=new EnumMap<>(Metric.class);
    private final ScrollView scroller;
    private Sample sample;
    private int group;

    SignalPanel(MainActivity a,LinearLayout content,int first){
        this(a,content,null,first);
    }
    SignalPanel(MainActivity a,Sample point){
        this(a,a.stack(true),point,a.layer<3?a.layer:0);
    }
    private SignalPanel(MainActivity activity,LinearLayout paper,Sample initial,int first){
        a=activity;
        live=initial==null;
        sample=live?a.preview:initial;
        scroller=live?a.pages[MainActivity.SIGNALS]:new ScrollView(a);
        if(!live)scroller.addView(paper);
        int index=live?-1:a.points.indexOf(sample);
        LinearLayout heading=a.heading(paper,live?"Live signals":index<0?"Point details":"Point #"+(index+1));
        when=a.text(heading,"",12,0xffd0e7eb,false);
        when.setTypeface(a.mono);
        boolean outdoor=!live&&!a.trip.indoor&&Math.abs(sample.lat)<=90&&Math.abs(sample.lon)<=180;
        boolean indoor=!live&&a.trip.indoor&&sample.x>=0&&sample.x<=1&&sample.y>=0&&sample.y<=1;
        AlertDialog dialog=live?null:new AlertDialog.Builder(a).setView(scroller).setPositiveButton("Close",null).create();
        if(!live){
            String position=indoor?
                    String.format(Locale.US,"Floor   %.1f%% across, %.1f%% down",100*sample.x,100*sample.y):
                    outdoor?String.format(Locale.US,"%.6f, %.6f",sample.lat,sample.lon)+
                    (Float.isFinite(sample.accuracy)?String.format(Locale.US,"   ±%.0f m",sample.accuracy):""):"Position unavailable";
            a.gap(heading,4);a.text(heading,position,13,PAPER,false);
            a.gap(heading,10);
            String value=a.measureValue(sample),quality=a.quality(sample);
            a.text(heading,a.measureName()+"   "+value+(value.equals(quality)?"":"   ·   "+quality),15,
                    a.measureBand(sample)<=1?PAPER:BANDS[a.measureBand(sample)],true);
            if((outdoor||indoor)&&index>=0){
                a.gap(heading,9);
                TextView locate=a.btn(heading,"Show on map",()->{
                    dialog.dismiss();
                    a.navigate(MainActivity.MAP);
                    a.scroll.scrollTo(0,0);
                    a.map.post(()->{if(a.ready())a.map.highlight(initial);});
                });
                a.outline(locate,0x990e4e65,0x99ffffff,PAPER);
                locate.setPadding(a.dp(12),0,a.dp(12),0);
                locate.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                locate.setCompoundDrawables(new Brand.Mark("map",a.dp(18),PAPER),null,new Brand.Mark("arrow",a.dp(18),PAPER),null);
                locate.setCompoundDrawablePadding(a.dp(10));
            }
        }
        LinearLayout selector=a.row(paper);
        for(int i=0;i<tabs.length;i++){
            int tabIndex=i;
            tabs[i]=a.btn(selector,new String[]{"Wi-Fi","4G LTE","5G NR"}[i],()->select(tabIndex));
        }
        LinearLayout content=a.stack(true);a.add(paper,content,-2);
        content.setPadding(a.side,a.dp(14),a.side,a.dp(live?24:6));
        context=a.text(content,"",14,LINK,true);
        a.gap(content,5);
        if(live){
            a.text(content,"Tap a row with a map icon to view that layer.",13,SUB,false);
            a.gap(content,6);
        }
        table=a.stack(true);a.add(content,table,-2);
        a.gap(content,13);
        connection=a.text(content,"",14,INK,false);
        a.gap(content,10);
        note=a.text(content,"",13,SUB,false);
        if(outdoor){
            a.gap(content,12);
            a.text(content,"Opening a map sends this point to Google. Street imagery may be nearby."+
                (Recorder.active!=0&&!Recorder.pocket?" Leaving pauses recording.":""),13,SUB,false);
            a.gap(content,8);
            a.btn(content,"Copy coordinates",()->{
                android.content.ClipboardManager clipboard=a.getSystemService(android.content.ClipboardManager.class);
                String point=String.format(Locale.US,"%.6f, %.6f",initial.lat,initial.lon);
                android.content.ClipData clip=android.content.ClipData.newPlainText("Coordinates",point);
                android.os.PersistableBundle extras=new android.os.PersistableBundle();
                extras.putBoolean("android.content.extra.IS_SENSITIVE",true);
                clip.getDescription().setExtras(extras);
                clipboard.setPrimaryClip(clip);
                if(android.os.Build.VERSION.SDK_INT<33)
                    android.widget.Toast.makeText(a,"Coordinates copied",android.widget.Toast.LENGTH_SHORT).show();
            });
            a.gap(content,8);
            LinearLayout links=a.row(content);
            a.btn(links,"Maps",()->{dialog.dismiss();a.openPoint(initial,false);});
            a.gap(links,6);
            a.btn(links,"Street View",()->{dialog.dismiss();a.openPoint(initial,true);});
        }
        select(first);
        if(dialog!=null){
            dialog.show();
            dialog.getWindow().setLayout(-1,-2);
        }
    }

    void select(int group){
        this.group=group;
        if(live)a.radioGroup=group;
        for(int i=0;i<tabs.length;i++)a.tab(tabs[i],i==group);
        table.removeAllViews();values.clear();
        for(Metric m:Metric.ALL){
            if(m.group!=group)continue;
            LinearLayout row=a.row(table);
            row.setPadding(0,a.dp(8),0,a.dp(8));
            row.setMinimumHeight(a.dp(52));
            LinearLayout labels=a.stack(true);a.add(row,labels,-2);
            a.text(labels,m.label,14,BLUE,true);
            a.gap(labels,2);a.text(labels,m.meaning,12,SUB,false);
            TextView value=a.text(row,"",a.compact?13:15,INK,false);
            value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            value.setTypeface(a.mono);
            value.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            value.setPadding(a.dp(6),0,0,0);
            if(live&&m.mapped()){
                row.setOnClickListener(v->{a.selectMetric(m);a.navigate(MainActivity.MAP);});
                row.setFocusable(true);
                row.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x35009ca6),null,a.bg(PAPER,3)));
                value.setCompoundDrawables(null,null,new Brand.Mark("map",a.dp(16),LINK),null);
                value.setCompoundDrawablePadding(a.dp(8));
            }
            values.put(m,value);
            a.separator(table,RULE);
        }
        String explanation=group==0?"Link rates describe the Wi-Fi connection. Internet speed can differ.":
                group==1?"RSSI includes other received power. RSRP measures the reference signal.":
                "SS and CSI use different reference signals. Android does not expose a separate 5G RSSI.";
        note.setText(explanation+" A dash means no reading. "+
                (live?"Only survey points are saved.":"Older points may lack these fields."));
        update(sample);
        if(live)scroller.scrollTo(0,0);
    }

    void update(Sample s){
        sample=s;
        if(s==null){
            when.setText("Waiting for the first radio report…");
            return;
        }
        when.setText(a.date(s.time)+(live?"   /   LIVE":""));
        context.setText(group==0?"Wi-Fi  ·  "+s.wifiState:"Mobile  ·  "+a.cellAge(s));
        for(Metric m:values.keySet()){
            Integer value=s.get(m);
            TextView view=values.get(m);
            view.setText(m.format(value));
            view.setTextColor(value==null?SUB:INK);
            if(live&&m.mapped()){
                ((View)view.getParent()).setContentDescription(m.meaning+", "+(value==null?"Unavailable":m.format(value))+
                        ". Show "+m.title()+" on map");
            }
        }
        connection.setText("Active network   "+s.network+"  ·  "+s.internet+
                "\nWi-Fi   "+s.wifiInternet+"     Mobile   "+s.cellInternet+
                (live?"":"\nHTTPS response   "+s.reading(4)));
    }
}
