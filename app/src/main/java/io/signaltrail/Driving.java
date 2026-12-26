package io.signaltrail;

import android.app.Dialog;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.*;
import android.os.SystemClock;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class Driving extends Dialog {
    private static final String[] LABEL={"Unknown","Weak","Fair","Good"};
    private static final int[] DAY={0xff475569,0xffab1528,0xff864600,0xff006538};
    private static final int[] NIGHT={0xffcbd5e1,0xffff9393,0xffffd071,0xff68efaa};
    final MainActivity a;
    final ArrayList<Sample> history=new ArrayList<>();
    final TextView[] numbers=new TextView[2], labels=new TextView[2];
    TextView state,limits,primary,summary,share,edit;
    View graph;
    int[] colors;
    int ink,accent,lastCount=-1;
    boolean dark;

    Driving(MainActivity activity){
        super(activity,android.R.style.Theme_Material_Light_NoActionBar);
        a=activity;
        a.driving=this;
        dark=a.prefs.getBoolean("driveDark",
                (a.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES);
        build();
        show();
    }

    @Override public void dismiss(){
        if(a.driving==this)a.driving=null;
        super.dismiss();
    }

    private TextView button(LinearLayout parent,String name,Runnable action){
        TextView t=a.btn(parent,name,action);
        t.setMinHeight(a.dp(64));t.setTextSize(18);
        a.style(t,dark?0xff23364b:0xffdce9ef,ink);
        return t;
    }

    private void build(){
        colors=dark?NIGHT:DAY;
        ink=dark?Color.WHITE:0xff102338;
        accent=dark?0xff55e1cf:0xff00645f;
        ScrollView scroll=new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(dark?0xff0c192b:0xfff8fafc);
        LinearLayout p=a.stack(true);
        p.setGravity(Gravity.TOP);
        int pad=a.dp(16);
        p.setPadding(pad,pad,pad,pad);
        scroll.addView(p);
        scroll.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                    i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        state=a.text(p,"",18,ink,true);
        state.setMinHeight(a.dp(48));
        LinearLayout row=a.row(p);
        for(int i=0;i<2;i++){
            LinearLayout col=a.stack(true);a.add(row,col,-2);
            a.text(col,i==0?"LTE RSRP":"NR SS-RSRP",15,ink,true);
            numbers[i]=a.text(col,"",46,ink,true);
            numbers[i].setTypeface(Brand.mono(a.getApplicationContext()));
            numbers[i].setAutoSizeTextTypeUniformWithConfiguration(22,46,2,android.util.TypedValue.COMPLEX_UNIT_SP);
            numbers[i].setSingleLine();
            labels[i]=a.text(col,"",18,ink,true);
        }
        a.gap(p,14);
        primary=button(p,"",a::primary);
        primary.setTextSize(23);
        primary.setMinHeight(a.dp(76));
        a.style(primary,accent,dark?0xff0c192b:Color.WHITE);
        a.gap(p,14);
        a.text(p,"Last 60 s   ·   LTE above / NR below",15,ink,true);
        graph=new View(a){
            final Paint paint=new Paint();
            @Override protected void onDraw(Canvas c){
                long now=System.currentTimeMillis();
                float h=getHeight()/2f;
                for(int i=0;i<2;i++){
                    float y=(i+1)*h;
                    paint.setColor(dark?0xff334155:0xffcbd5e1);
                    c.drawRect(0,y-2,getWidth(),y,paint);
                    for(Sample s:history){
                        float x=getWidth()*(1-(now-s.time)/60000f);
                        int band=s.band(i+1);
                        paint.setColor(colors[band]);
                        c.drawRect(Math.max(0,x-getWidth()/24f),y-h*(band+1)/4f+2,x,y,paint);
                    }
                }
            }
        };
        a.add(p,graph,a.dp(82));
        limits=a.text(p,"",16,ink,false);
        a.gap(p,12);
        summary=a.text(p,"",17,ink,false);
        share=button(p,"Open in connectivityMap",()->a.confirm("Open full survey?",
                "Share a CSV including precise GPS positions, times and readings with connectivityMap. Use Export to trim endpoints.",
                "Open",this::handoff));
        a.gap(p,8);
        edit=button(p,"Change signal limits",this::configure);
        a.gap(p,8);
        LinearLayout controls=a.row(p);
        button(controls,dark?"Daylight":"Dark mode",()->{
            dark=!dark;a.prefs.edit().putBoolean("driveDark",dark).apply();build();
        });
        a.gap(controls,8);
        button(controls,"Close",this::dismiss);
        setContentView(scroll);
        lastCount=-1;update();
    }

    static boolean stale(Sample s,long now){
        return s==null||now<s.time||now-s.time+Math.max(0,s.cellAge)>Sample.MAX_AGE;
    }

    void update(){
        long now=System.currentTimeMillis();
        Sample s=a.preview;
        history.removeIf(item->now-item.time>=60000||item.time>now);
        if(s!=null&&now-s.time<60000&&now>=s.time&&(history.isEmpty()||history.get(history.size()-1)!=s))history.add(s);
        graph.invalidate();
        boolean own=a.trip!=null && a.trip.id==Recorder.lastTrip;
        boolean run=own && Recorder.active==a.trip.id;
        String reason=own?Recorder.status:"";
        if(run)reason=GpsQuality.display(reason,Recorder.lastFix,SystemClock.elapsedRealtime(),Sample.MAX_AGE);
        boolean warning=!reason.isEmpty()&&!reason.equals("Paused")&&!reason.equals("Recording")
                &&!reason.equals("Waiting for GPS");
        boolean old=stale(s,now);
        String gps="Recording".equals(reason) ? "Recording · GPS ±"+Math.round(Recorder.accuracy)+" m" : reason;
        String pointCount=a.points.size()+" pts";
        String status=run?GpsQuality.withCount(pointCount,gps):a.points.isEmpty()?"Ready · Outdoor":"Paused · Outdoor";
        if(warning){
            status=GpsQuality.withCount(pointCount,(run?"":"Stopped · ")+reason);
        }
        state.setTextColor(warning?colors[1]:ink);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        if(old)status+=s==null?"\nWaiting for signal":"\nStale reading";
        else if(s.lte==0&&s.nr==0)status+="\n"+s.cellState;
        else if(s.cellAge<0)status+="\nReading age unknown";
        state.setText(status);
        for(int i=0;i<2;i++){
            int b=old?0:s.band(i+1);
            numbers[i].setText(b==0?"—":String.valueOf(s.value(i+1)));
            numbers[i].setTextColor(colors[b]);
            labels[i].setText(b==0?LABEL[b]:LABEL[b]+" · dBm");
            labels[i].setTextColor(colors[b]);
        }
        primary.setText(run?"Pause recording":a.points.isEmpty()?"Start recording":"Resume recording");
        primary.setKeepScreenOn(run&&!Recorder.pocket);
        Metric m=Metric.LTE_RSRP;
        limits.setText("Good ≥ "+m.strong+"   Fair ≥ "+m.fair+"\nWeak < "+m.fair+" dBm   ·   — Unknown");
        boolean paused=!run&&!a.points.isEmpty();
        edit.setVisibility(run?View.GONE:View.VISIBLE);
        share.setVisibility(paused?View.VISIBLE:View.GONE);
        summary.setVisibility(paused?View.VISIBLE:View.GONE);
        if(paused&&lastCount!=a.points.size()){
            lastCount=a.points.size();
            int count=lastCount;
            ArrayList<Sample> snapshot=new ArrayList<>(a.points);
            a.work(()->{
                String report=report(snapshot);
                a.ui(()->{if(lastCount==count)summary.setText(report);});
            });
        }
    }

    static String report(List<Sample> points){
        Survey.Summary stats=new Survey.Summary(points,false);
        StringBuilder out=new StringBuilder(stats.overview());
        out.append("\nValidated internet ").append(stats.validated).append("/").append(stats.n);
        for(int layer=1;layer<=2;layer++){
            int known=0,weak=0;
            Sample worst=null;
            for(Sample s:points){
                int band=s.band(layer);
                if(band!=0)known++;
                if(band==1){
                    weak++;
                    if(worst==null||s.value(layer)<worst.value(layer))worst=s;
                }
            }
            out.append(layer==1?"\nLTE":"\nNR").append(" coverage (Fair+) ").append(known-weak)
                    .append("/").append(known).append(" known · ").append(weak).append(" weak · ")
                    .append(stats.n-known).append(" unknown");
            if(worst!=null){
                out.append("\nWeakest ").append(worst.reading(layer));
                if(Math.abs(worst.lat)<=90&&Math.abs(worst.lon)<=180)
                    out.append(String.format(Locale.US," at %.5f, %.5f",worst.lat,worst.lon));
            }
        }
        return out.append("\n").append(stats.quality()).append("\n").toString();
    }

    private EditText field(LinearLayout p,String label,int value){
        TextView title=a.text(p,label,17,Brand.INK,true);
        EditText input=new EditText(a);
        input.setId(View.generateViewId());title.setLabelFor(input.getId());
        input.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_SIGNED);
        input.setText(String.valueOf(value));a.add(p,input,-2);return input;
    }

    private void configure(){
        LinearLayout p=a.stack(true);
        p.setPadding(a.dp(24),0,a.dp(24),0);
        EditText good=field(p,"Good from (dBm)",Metric.LTE_RSRP.strong);
        EditText fair=field(p,"Fair from (dBm)",Metric.LTE_RSRP.fair);
        a.dialog("LTE and NR limits").setView(p).setNegativeButton("Cancel",null)
                .setNeutralButton("Defaults",(d,i)->apply(-95,-105))
                .setPositiveButton("Save",(d,i)->{
                    try{apply(Integer.parseInt(good.getText().toString()),Integer.parseInt(fair.getText().toString()));}
                    catch(IllegalArgumentException ex){a.note("Use −156 to −31 dBm with Good higher than Fair");}
                }).show();
    }

    private void apply(int good,int fair){
        Metric.limits(good,fair);
        a.prefs.edit().putInt("good",good).putInt("fair",fair).apply();
        lastCount=-1;a.drawMap();if(a.preview!=null)a.showMeter();a.showResults();update();
    }

    void handoff(){
        if(!a.idle()||a.points.isEmpty())return;
        ArrayList<Sample> snapshot=new ArrayList<>(a.points);
        share.setEnabled(false);
        a.work(()->{
            Intent intent;
            try{intent=CsvProvider.create(a,snapshot);}
            catch(java.io.IOException|RuntimeException e){a.ui(this::fallback);return;}
            a.handler.post(()->launch(intent));
        });
    }

    void launch(Intent intent){
        share.setEnabled(true);
        if(!isShowing()||!a.visible||a.isFinishing()||a.isDestroyed()){
            CsvProvider.discard(a,intent.getData());
            return;
        }
        try{a.startActivity(intent);}
        catch(ActivityNotFoundException|SecurityException ex){
            CsvProvider.discard(a,intent.getData());
            fallback();
        }
    }

    private void fallback(){
        share.setEnabled(true);
        if(isShowing()&&a.visible)a.confirm("Could not open connectivityMap",
                "Save the survey as a CSV for manual import?","Save CSV",()->a.exportOptions(true));
    }
}
