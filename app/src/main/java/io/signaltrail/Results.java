package io.signaltrail;

import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import static io.signaltrail.Brand.*;

/** Results show how the currently mapped parameter varies, then the whole survey. */
final class Results {
    private final MainActivity a;
    private final LinearLayout data;
    Results(MainActivity activity,Survey.Summary summary,int[] counts){
        a=activity;
        a.results.removeAllViews();
        LinearLayout head=a.heading(a.results,a.trip.name);
        a.text(head,summary.overview(),13,PAPER,false).setTypeface(a.mono);
        data=a.stack(true);a.add(a.results,data,-2);
        data.setPadding(a.side,a.dp(14),a.side,a.dp(24));
        if(summary.n==0){
            a.section(data,"No measurements yet");
            a.text(data,a.trip.indoor?"Tap your location on the plan or grid to save a point.":
                    "Start mapping and move outdoors to record your first GPS point.",15,SUB,false);
            a.gap(data,18);
            a.style(a.btn(data,"Go to map",()->a.navigate(MainActivity.MAP)),BLUE,PAPER);
            return;
        }
        LinearLayout actions=a.row(data);
        button(actions,"Readings","list",()->a.samples(-1));
        a.gap(actions,6);
        button(actions,"Compare","compare",()->a.library(true));
        a.gap(actions,6);
        a.style(button(actions,"Export","save",a::export),BLUE,PAPER);
        a.section(data,a.measureName());
        Metric selected=a.measure();
        if(selected!=null){
            a.text(data,selected.meaning+"   ·   "+a.thresholds(),13,SUB,false);
        }else a.text(data,Sample.METRICS[a.layer],13,SUB,false);
        a.gap(data,10);
        LinearLayout bar=a.row(data);
        int[] order={3,2,1,0};
        for(int i:order)if(counts[i]>0){
            android.view.View v=new android.view.View(a);
            v.setBackgroundColor(BANDS[i]);
            bar.addView(v,new LinearLayout.LayoutParams(0,a.dp(10),counts[i]));
        }
        a.gap(data,4);
        LinearLayout filters=a.row(data);
        for(int i:order){
            TextView t=a.btn(filters,a.legend[i].getText()+"\n"+counts[i],()->a.samples(i));
            a.style(t,PAPER,counts[i]>0?LINK:SUB);
            t.setTextSize(a.compact?11:12);
            t.setEnabled(counts[i]>0);
            t.setContentDescription(a.legend[i].getText()+", "+counts[i]+" points. Show readings");
        }
        a.text(data,"Tap a count to inspect those points.",13,SUB,false);
        a.gap(data,14);a.separator(data,RULE);
        a.section(data,"Active internet");
        a.text(data,summary.validated+" of "+summary.n+" points validated by Android",14,LINK,true);
        a.gap(data,5);a.text(data,summary.breakdown(),14,SUB,false);
        a.gap(data,5);a.text(data,summary.quality(),13,SUB,false);
        a.section(data,"Median readings");
        a.readingRow(data,"Parameter","Median","Samples",true);
        for(int group=0;group<3;group++){
            for(Metric m:Metric.ALL){
                if(m.group!=group||!m.mapped())continue;
                boolean primary=m.ordinal()<3;
                if(!primary&&!summary.extraCounts.containsKey(m))continue;
                String mid=primary?summary.median[group]:summary.extraMedians.get(m);
                int n=primary?summary.count[group]:summary.extraCounts.get(m);
                a.readingRow(data,m.title(),mid,n+"/"+summary.n,false);
            }
        }
        a.readingRow(data,"Latency",summary.median[4],summary.count[4]+"/"+summary.n,false);
        a.gap(data,12);
        a.text(data,"Counts refer to samples. "+(a.trip.indoor?"Manual points do not measure floor area.":
                "GPS distance filters stationary drift within fix uncertainty (± shown above) while keeping all raw points, and skips gaps over 10 seconds. A drop is a validated reading followed directly by an offline one within 10 seconds."),13,SUB,false);
    }

    private TextView button(LinearLayout parent,String name,String glyph,Runnable action){
        TextView t=a.btn(parent,name,action);
        t.setMinHeight(a.dp(60));t.setTextSize(12);
        t.setCompoundDrawables(null,new Brand.Mark(glyph,a.dp(20),glyph.equals("save")?PAPER:LINK),null,null);
        t.setCompoundDrawablePadding(a.dp(4));
        return t;
    }

    static void show(MainActivity a,int revision){
        if(!a.ready())return;
        boolean indoor=a.trip.indoor;
        long id=a.trip.id;
        List<Sample> snapshot=new ArrayList<>(a.points);
        int layer=a.layer;
        Metric m=a.measure();
        a.work(()->{
            Survey.Summary summary=new Survey.Summary(snapshot,indoor);
            int[] counts=new int[4];
            for(Sample s:snapshot)counts[m==null?s.band(layer):m.band(s.get(m))]++;
            a.ui(()->{
                if(a.page==MainActivity.RESULTS&&revision==a.resultRevision&&a.ready()&&a.trip.id==id){
                    new Results(a,summary,counts);
                }
            });
        });
    }

    static void compare(MainActivity a,String first,Survey.Summary left,String second,Survey.Summary right){
        ScrollView scroll=new ScrollView(a);
        LinearLayout paper=a.stack(true);scroll.addView(paper);
        LinearLayout head=a.heading(paper,"Compare surveys");
        a.text(head,"A   "+first,15,PAPER,true);
        a.text(head,left.overview(),12,0xffd0e7eb,false);
        a.gap(head,8);
        a.text(head,"B   "+second,15,PAPER,true);
        a.text(head,right.overview(),12,0xffd0e7eb,false);
        LinearLayout data=a.stack(true);a.add(paper,data,-2);
        data.setPadding(a.side,a.dp(14),a.side,a.dp(8));
        if(left.n==0||right.n==0){
            a.text(data,"One survey has no points yet.",14,SUB,false);a.gap(data,10);
        }
        a.readingRow(data,"Internet","A","B",true);
        a.readingRow(data,"Validated",left.validated+"/"+left.n,right.validated+"/"+right.n,false);
        a.readingRow(data,"Offline",""+left.offline,""+right.offline,false);
        a.readingRow(data,"Sign-in",""+left.portal,""+right.portal,false);
        a.readingRow(data,"Unverified",""+(left.n-left.validated-left.offline-left.unknown-left.portal),
                ""+(right.n-right.validated-right.offline-right.unknown-right.portal),false);
        a.readingRow(data,"Unknown",""+left.unknown,""+right.unknown,false);
        if(!left.indoor||!right.indoor)
            a.readingRow(data,"Drops",left.indoor?"—":""+left.drops,right.indoor?"—":""+right.drops,false);
        a.section(data,"Median readings");
        a.text(data,"The count below each median shows how many points had a reading.",13,SUB,false);
        a.gap(data,10);
        a.readingRow(data,"Parameter","A","B",true);
        for(int group=0;group<3;group++){
            for(Metric m:Metric.ALL){
                if(m.group!=group||!m.mapped())continue;
                if(m.ordinal()>=3&&!left.extraCounts.containsKey(m)&&!right.extraCounts.containsKey(m))continue;
                a.readingRow(data,m.title()+m.suffix(),value(left,m),value(right,m),false);
            }
        }
        a.readingRow(data,"Latency ms",value(left,null),value(right,null),false);
        a.section(data,"Data quality");
        a.readingRow(data,"Failed HTTPS",""+left.failed,""+right.failed,false);
        a.readingRow(data,"Stale mobile",""+left.stale,""+right.stale,false);
        a.readingRow(data,"GPS over 30 m",""+left.poor,""+right.poor,false);
        if(!left.indoor||!right.indoor)
            a.readingRow(data,"Gaps > 10 s",left.indoor?"—":""+left.gaps,right.indoor?"—":""+right.gaps,false);
        new android.app.AlertDialog.Builder(a).setView(scroll).setPositiveButton("Close",null).show();
    }

    private static String value(Survey.Summary s,Metric metric){
        int i=metric==null?4:metric.group;
        boolean extra=metric!=null&&metric.ordinal()>=3;
        String mid=extra?s.extraMedians.get(metric):s.median[i];
        if(mid==null||mid.equals("—"))return "—";
        int n=extra?s.extraCounts.get(metric):s.count[i];
        return mid.split(" ")[0]+"\n"+n+"/"+s.n;
    }
}
