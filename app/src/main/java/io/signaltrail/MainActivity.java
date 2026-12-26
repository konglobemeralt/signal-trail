package io.signaltrail;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.location.LocationManager;
import android.net.Uri;
import android.os.*;
import android.text.TextUtils;
import android.text.InputType;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.util.concurrent.*;
import java.io.*;
import java.text.DateFormat;
import static android.Manifest.permission.*;

import static io.signaltrail.Brand.*;
import static android.graphics.Color.WHITE;

public class MainActivity extends Activity {
    static final int LOCATION=11, NOTIFY=12, PHOTO=13, SAVE=14, LOCATE=15;
    final ExecutorService worker=Executors.newSingleThreadExecutor();
    final Handler handler=new Handler(Looper.getMainLooper());
    final ArrayList<Sample> points=new ArrayList<>();
    final TextView[] tabs=new TextView[5], legend=new TextView[4], live=new TextView[3];
    final Runnable tick=this::poll;
    TextView title,sub,status,network,hint,metric,main,heatButton,baseButton,pocketButton,probeButton;
    TrailMap map;
    StreetPreview locator;
    TextView locateButton;
    long locateTrip;
    String previewStatus="";
    ScrollView scroll;
    Store store;
    Store.Trip trip;
    Bitmap plan;
    int layer,trim;
    boolean heat,streets,pocket,probe,busy,visible,meterPending,reading,placing;
    long seen=-1,nextMeter,pendingId,exportId;
    long seenProbe=Recorder.probeRevision;
    Recorder.InterruptedSession interruptedNotice;
    int exportCount;
    boolean exportIndoor,exportCsv;
    SignalPanel livePanel;
    final Metric[] selected={Metric.WIFI_RSSI,Metric.LTE_RSRP,Metric.NR_SS_RSRP};
    float density;
    SharedPreferences prefs;

    int dp(int n){return Math.round(n*density);}
    LinearLayout stack(boolean vertical){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(vertical?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    void add(LinearLayout parent,View child,int height){
        boolean vertical=parent.getOrientation()==LinearLayout.VERTICAL;
        parent.addView(child,new LinearLayout.LayoutParams(vertical?-1:0,height,vertical?0:1));
    }
    LinearLayout row(LinearLayout parent){
        LinearLayout l=stack(false);add(parent,l,-2);return l;
    }
    void gap(LinearLayout l,int n){
        if(l.getOrientation()==LinearLayout.VERTICAL)l.addView(new View(this),1,dp(n));
        else l.addView(new View(this),dp(n),1);
    }
    GradientDrawable bg(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    Typeface bold,body,mono;
    boolean compact;
    int side;
    Brand.Mark pauseIcon,arrowIcon;
    TextView text(LinearLayout p,String label,int size,int color,boolean strong){
        TextView t=new TextView(this);
        t.setText(label);t.setTextSize(size);t.setTextColor(color);
        t.setTypeface(strong?bold:body);
        t.setIncludeFontPadding(false);t.setGravity(Gravity.CENTER_VERTICAL);
        add(p,t,-2);return t;
    }
    void style(TextView v,int back,int front){
        v.setTextColor(front);
        v.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x35009ca6),bg(back,3),null));
    }
    void outline(TextView t,int back,int line,int color){
        GradientDrawable shape=bg(back,3);shape.setStroke(dp(1),line);
        t.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x35009ca6),shape,null));
        t.setTextColor(color);
    }
    private void minHeight(TextView view,int heightDp){
        int height=dp(heightDp);
        view.setMinimumHeight(height);
        view.setMinHeight(height);
    }
    TextView btn(LinearLayout l,String name,Runnable r){
        TextView t=new Button(this,null,android.R.attr.borderlessButtonStyle);
        t.setAllCaps(false);t.setText(name);t.setTextSize(compact?12:13);t.setMinWidth(0);t.setMinimumWidth(0);
        t.setGravity(Gravity.CENTER);t.setTypeface(bold);
        t.setMinHeight(dp(48));t.setPadding(dp(3),dp(6),dp(3),dp(6));
        t.setLetterSpacing(0);t.setStateListAnimator(null);
        t.setOnClickListener(v->r.run());style(t,ICE,BLUE);add(l,t,-2);return t;
    }
    void toggle(TextView t,boolean selected){
        t.setSelected(selected);style(t,selected?BLUE:ICE,selected?WHITE:BLUE);
    }
    void tab(TextView t,boolean selected){
        t.setSelected(selected);
        GradientDrawable line=bg(selected?CYAN:RULE,0);
        LayerDrawable underline=new LayerDrawable(new Drawable[]{line});
        underline.setLayerHeight(0,selected?dp(3):dp(1));
        underline.setLayerGravity(0,Gravity.BOTTOM|Gravity.FILL_HORIZONTAL);
        t.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x22009ca6),underline,bg(WHITE,0)));
        t.setTextColor(selected?LINK:SUB);
    }
    void icon(TextView v,String symbol,int size,int color){
        v.setCompoundDrawables(new Brand.Mark(symbol,dp(size),color),null,null,null);
        v.setCompoundDrawablePadding(dp(5));
    }
    void width(View v,int size){
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(size),-2));
    }
    void separator(LinearLayout l,int color){
        View line=new View(this);line.setBackgroundColor(color);l.addView(line,-1,dp(1));
    }
    void section(LinearLayout p,String label){
        gap(p,20);text(p,label,17,INK,true);gap(p,10);
    }

    static final int MAP=0, SIGNALS=1, RESULTS=2, TOOLS=3;
    private static final String[] PAGES={"Map","Signals","Results","Tools"};
    private static final String[] GLYPHS={"map","signals","chart","tools"};
    final TextView[] nav=new TextView[4];
    final ScrollView[] pages=new ScrollView[4];
    LinearLayout dock,results,pocketRow,signalPage;
    TextView toolName,toolStatus;
    int page,radioGroup;
    boolean shortScreen,expanded,previousRun;
    LinearLayout hero,survey;
    TextView expand;

    private final class MapScrollView extends ScrollView {
        MapScrollView() {
            super(MainActivity.this);
        }

        @Override protected void onMeasure(int widthMeasureSpec,int heightMeasureSpec) {
            super.onMeasure(widthMeasureSpec,heightMeasureSpec);
            if(map==null || map.getVisibility()==View.GONE || getChildCount()==0)return;

            int minMapH=dp(getMeasuredHeight()<dp(520)?140:160);
            if(map.getMeasuredHeight()>=minMapH)return;

            View content=getChildAt(0);
            int nonMapH=content.getMeasuredHeight()-map.getMeasuredHeight();
            int width=getChildMeasureSpec(widthMeasureSpec,getPaddingLeft()+getPaddingRight(),
                    content.getLayoutParams().width);
            content.measure(width,MeasureSpec.makeMeasureSpec(nonMapH+minMapH,MeasureSpec.EXACTLY));
        }
    }

    private LinearLayout page(LinearLayout root,int index){
        ScrollView s=pages[index]=index==MAP?new MapScrollView():new ScrollView(this);
        s.setFillViewport(true);
        if(index==MAP){
            s.setVerticalFadingEdgeEnabled(true);
            s.setFadingEdgeLength(dp(16));
        }
        s.setVisibility(View.GONE);
        s.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        s.setAccessibilityPaneTitle(PAGES[index]);
        root.addView(s,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout l=stack(true);l.setGravity(Gravity.TOP);s.addView(l);
        return l;
    }

    void buildUi(){
        bold=Brand.bold(this);body=Brand.body(this);mono=Brand.mono(this);
        compact=getResources().getConfiguration().screenWidthDp<360;
        shortScreen=getResources().getConfiguration().screenHeightDp<730;
        side=dp(compact?12:16);
        LinearLayout root=stack(true);root.setBackgroundColor(WHITE);
        root.setGravity(Gravity.TOP);
        View top=new View(this);top.setBackgroundColor(BLUE);root.addView(top,-1,0);
        if(Build.VERSION.SDK_INT>=35)root.setOnApplyWindowInsetsListener((v,i)->{
            Insets a=i.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(a.left,0,a.right,a.bottom);
            if(top.getLayoutParams().height!=a.top)top.setLayoutParams(new LinearLayout.LayoutParams(-1,a.top));
            return i;
        });
        LinearLayout content=page(root,MAP);
        scroll=pages[MAP];
        buildHeader(content);
        buildMap(content);
        expandMap(expanded);
        signalPage=page(root,SIGNALS);
        results=page(root,RESULTS);
        buildTools(page(root,TOOLS));
        separator(root,RULE);
        dock=stack(true);add(root,dock,-2);
        dock.setPadding(side,dp(1),side,dp(3));
        status=text(dock,"Loading…",11,LINK,false);status.setTypeface(mono);status.setGravity(Gravity.CENTER);
        status.setMaxLines(2);status.setEllipsize(TextUtils.TruncateAt.END);
        status.setPadding(0,0,0,dp(2));
        main=btn(dock,"Start mapping",this::primary);
        main.setTextSize(16);style(main,BLUE,WHITE);
        main.setMaxLines(1);main.setEllipsize(TextUtils.TruncateAt.END);
        minHeight(main,48);main.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        main.setPadding(dp(17),dp(3),dp(17),dp(3));
        arrowIcon=new Brand.Mark("arrow",dp(22),WHITE);
        pauseIcon=new Brand.Mark("pause",dp(22),WHITE);
        separator(root,RULE);
        LinearLayout bottom=row(root);
        for(int i=0;i<4;i++){
            int index=i;
            TextView t=nav[i]=btn(bottom,PAGES[i],()->navigate(index));
            t.setPadding(dp(2),dp(3),dp(2),dp(3));t.setTextSize(12);
            t.setCompoundDrawablePadding(dp(3));
            minHeight(t,48);
        }
        setContentView(root);
        navigate(page);
    }

    void navigate(int target){
        if(target==page && pages[page].isShown())pages[page].scrollTo(0,0);
        page=target;
        for(int i=0;i<pages.length;i++){
            boolean active=page==i;
            pages[i].setVisibility(active?View.VISIBLE:View.GONE);
            nav[i].setSelected(active);
            int color=active?LINK:SUB;
            style(nav[i],active?ICE:WHITE,color);
            nav[i].setCompoundDrawables(null,new Brand.Mark(GLYPHS[i],dp(21),color),null,null);
        }
        if(page==SIGNALS){
            if(livePanel==null)livePanel=new SignalPanel(this,signalPage,radioGroup);
            else livePanel.select(radioGroup);
        }
        if(page==RESULTS)showResults();
        refresh();
    }
    @SuppressWarnings("deprecation") @Override public void onBackPressed(){
        if(page!=MAP){navigate(MAP);return;}
        if(expanded){expandMap(false);return;}
        super.onBackPressed();
    }
    void expandMap(boolean enabled){
        expanded=enabled;
        hero.setVisibility(enabled?View.GONE:View.VISIBLE);
        survey.setVisibility(enabled?View.GONE:View.VISIBLE);
        expand.setContentDescription(enabled?"Restore map header":"Expand map");
        expand.setTooltipText(expand.getContentDescription());
        expand.setCompoundDrawables(new Brand.Mark(enabled?"collapse":"expand",dp(20),BLUE),null,null,null);
        scroll.scrollTo(0,0);
    }
    void showRadio(int index){
        radioGroup=index;
        navigate(SIGNALS);

    }
    void buildHeader(LinearLayout content){
        hero=stack(true);add(content,hero,-2);
        hero.setBackground(new Brand.Track());
        hero.setPadding(side,dp(1),side,dp(3));
        LinearLayout header=row(hero);
        TextView logo=text(header,"Signal Trail",compact?19:22,WHITE,true);
        Drawable logoMark=getDrawable(getApplicationInfo().icon);
        if(logoMark!=null){
            logoMark.setBounds(0,0,dp(32),dp(32));
            logo.setCompoundDrawables(logoMark,null,null,null);logo.setCompoundDrawablePadding(dp(4));
        }
        TextView library=btn(header,"Surveys",()->library(false));
        width(library,compact?94:104);minHeight(library,38);outline(library,0x990e4e65,0x99ffffff,WHITE);
        library.setPadding(dp(9),0,dp(7),0);icon(library,"folder",17,WHITE);
        gap(hero,2);separator(hero,0x4da7e1e3);
        LinearLayout readout=row(hero);
        readout.setMinimumHeight(dp(34));
        readout.setPadding(0,dp(1),0,dp(1));
        readout.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x335edecf),null,bg(WHITE,4)));
        readout.setFocusable(true);
        readout.setOnClickListener(v->liveDetails());
        readout.setContentDescription("Live signal details");
        network=text(readout,"Reading networks…",12,WHITE,false);
        network.setTypeface(mono);
        network.setMaxLines(1);network.setEllipsize(TextUtils.TruncateAt.END);
        TextView more=text(readout,"Details",compact?12:13,WHITE,true);
        more.setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        more.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        more.setCompoundDrawablePadding(dp(5));
        more.setPadding(dp(6),0,0,0);
        more.setCompoundDrawables(null,null,new Brand.Mark("arrow",dp(15),WHITE),null);
        if(shortScreen){readout.setVisibility(View.GONE);gap(hero,3);}
        LinearLayout cols=row(hero);
        for(int i=0;i<3;i++){
            if(i>0){
                View line=new View(this);line.setBackgroundColor(0x5baddee3);
                cols.addView(line,dp(1),dp(32));
            }
            int index=i;
            LinearLayout col=stack(true);add(cols,col,-2);
            col.setFocusable(true);col.setOnClickListener(v->showRadio(index));col.setMinimumHeight(dp(38));
            col.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x335edecf),null,bg(WHITE,4)));
            if(i>0)col.setPadding(dp(compact?6:10),0,0,0);
            text(col,Metric.ALL[i].title(),compact?11:12,0xffddf4f6,true);
            gap(col,1);
            live[i]=text(col,"—",compact?17:19,WHITE,false);
            live[i].setTypeface(mono);
            live[i].setAutoSizeTextTypeUniformWithConfiguration(13,compact?17:19,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            live[i].setMaxLines(1);
        }
    }

    void buildMap(LinearLayout p){
        survey=row(p);
        survey.setPadding(side,dp(3),side,dp(1));
        LinearLayout names=stack(true);add(survey,names,-2);
        title=text(names,"Opening survey…",compact?17:19,INK,true);
        title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);
        gap(names,1);
        sub=text(names,"",12,SUB,false);sub.setTypeface(mono);
        gap(survey,6);
        TextView create=btn(survey,"+ New",this::newSurvey);
        width(create,compact?72:80);minHeight(create,38);outline(create,WHITE,RULE,LINK);
        create.setContentDescription("New indoor or outdoor survey");
        LinearLayout layers=row(p);
        layers.setPadding(side,0,side,0);
        for(int i=0;i<5;i++){
            final int idx=i;
            tabs[i]=btn(layers,Sample.LAYERS[i],()->{layer=idx;if(idx<3)radioGroup=idx;drawMap();});
            minHeight(tabs[i],36);
            tabs[i].setTextSize(compact?12:13);tabs[i].setPadding(0,0,0,0);
            ((LinearLayout.LayoutParams)tabs[i].getLayoutParams()).weight=i==1||i==2?.82f:i==0?.97f:1.28f;
        }
        LinearLayout parameter=row(p);parameter.setPadding(side,0,side,dp(2));
        metric=btn(parameter,"",this::chooseMetric);
        minHeight(metric,38);
        metric.setTextSize(compact?12:13);metric.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
        metric.setCompoundDrawablePadding(dp(9));
        metric.setPadding(dp(9),0,dp(9),0);
        map=new TrailMap(this);
        map.setListener(new TrailMap.Listener(){
            public void select(Sample s){details(s);}
            public void place(double x,double y){pin(x,y);}
        });
        map.setBackground(bg(PLOT,4));map.setClipToOutline(true);
        LinearLayout.LayoutParams plot=new LinearLayout.LayoutParams(-1,0,1f);
        plot.setMargins(side,0,side,0);p.addView(map,plot);
        LinearLayout key=row(p);key.setBackgroundColor(PLOT);
        ((LinearLayout.LayoutParams)key.getLayoutParams()).setMargins(side,0,side,0);
        key.setPadding(dp(4),0,dp(4),0);
        for(int i=0;i<4;i++){
            LinearLayout segment=stack(false);add(key,segment,-2);
            segment.setGravity(Gravity.CENTER);
            legend[i]=text(segment,"",compact?11:12,WHITE,false);
            legend[i].setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
            icon(legend[i],"dot",10,BANDS[i]);
            legend[i].setGravity(Gravity.CENTER);minHeight(legend[i],24);
        }
        LinearLayout tools=row(p);tools.setPadding(side,dp(2),side,dp(1));
        TextView minus=btn(tools,"",()->map.zoom(0.5f));
        TextView plus=btn(tools,"",()->map.zoom(2f));
        TextView fit=btn(tools,"",()->map.fit());
        TextView[] buttons={minus,plus,fit};
        for(int i=0;i<3;i++){
            TextView t=buttons[i];
            t.setContentDescription(new String[]{"Zoom out","Zoom in","Fit to survey"}[i]);
            width(t,48);style(t,WHITE,INK);t.setPadding(dp(14),0,0,0);
            icon(t,new String[]{"minus","plus","fit"}[i],20,BLUE);
            t.setTooltipText(t.getContentDescription());
        }
        gap(tools,4);
        heatButton=btn(tools,"Heat",()->{heat=!heat;drawMap();});
        gap(tools,5);baseButton=btn(tools,"Streets",this::background);
        ((LinearLayout.LayoutParams)baseButton.getLayoutParams()).weight=1.22f;
        gap(tools,4);
        expand=btn(tools,"",()->expandMap(!expanded));
        width(expand,48);expand.setPadding(dp(14),0,0,0);
        locateButton=btn(p,"Locate me",this::locate);
        ((LinearLayout.LayoutParams)locateButton.getLayoutParams()).setMargins(side,0,side,0);
        locateButton.setVisibility(View.GONE);
        hint=text(p,"",12,SUB,false);
        hint.setGravity(Gravity.CENTER);hint.setPadding(side,dp(1),side,dp(1));
    }

    void link(LinearLayout parent,String name,String glyph,Runnable action){
        TextView t=btn(parent,name,action);
        t.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);style(t,WHITE,BLUE);
        t.setCompoundDrawables(new Brand.Mark(glyph,dp(20),LINK),null,new Brand.Mark("arrow",dp(18),LINK),null);
        t.setCompoundDrawablePadding(dp(10));
    }
    LinearLayout heading(LinearLayout page,String label){
        LinearLayout head=stack(true);add(page,head,-2);
        head.setBackground(new Brand.Track());head.setPadding(side,dp(19),side,dp(17));
        text(head,label,23,WHITE,true);
        gap(head,5);
        return head;
    }
    TextView setting(LinearLayout p,String label,String description,Runnable run){
        LinearLayout line=row(p);
        line.setPadding(0,dp(12),0,dp(12));
        LinearLayout words=stack(true);add(line,words,-2);
        text(words,label,15,BLUE,true);gap(words,4);
        text(words,description,13,SUB,false);
        gap(line,12);
        TextView toggle=btn(line,"Off",run);width(toggle,68);
        line.setOnClickListener(v->toggle.performClick());
        return toggle;
    }
    Driving driving;
    void buildTools(LinearLayout page){
        LinearLayout head=heading(page,"Tools");
        toolName=text(head,"",14,WHITE,false);
        LinearLayout p=stack(true);add(page,p,-2);p.setPadding(side,0,side,dp(18));
        section(p,"Recording");
        btn(p,"Driving mode",()->{if(ready()&&!trip.indoor) new Driving(this);else note("Open an outdoor survey first");});
        toolStatus=text(p,"",13,SUB,false);gap(p,6);
        pocketRow=stack(true);add(p,pocketRow,-2);
        pocketButton=setting(pocketRow,"Pocket mode","Keep recording with the screen locked or another app open.",this::togglePocket);
        separator(pocketRow,RULE);
        probeButton=setting(p,"Latency check","Time HTTPS requests to Google using the active network.",this::toggleProbe);
        separator(p,RULE);
        section(p,"Network & help");
        link(p,"Run a speed check","speed",()->SpeedTest.show(this));separator(p,RULE);
        link(p,"How it works & privacy","info",this::help);separator(p,RULE);
        section(p,"Manage survey");
        LinearLayout edit=row(p);
        outline(btn(edit,"Rename",()->name(false,false)),WHITE,RULE,BLUE);gap(edit,8);
        outline(btn(edit,"Delete",this::deleteSurvey),WHITE,RULE,0xffa02e28);
    }

    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        density=getResources().getDisplayMetrics().density;
        prefs=getSharedPreferences("controls",MODE_PRIVATE);
        Metric.limits(prefs.getInt("good",-95),prefs.getInt("fair",-105));
        store=new Store(this);
        locator=new StreetPreview(this);
        if(b!=null){
            page=b.getInt("page");radioGroup=b.getInt("radioGroup");
            expanded=b.getBoolean("expanded");
            layer=b.getInt("layer");heat=b.getBoolean("heat");pocket=b.getBoolean("pocket");
            probe=b.getBoolean("probe");pendingId=b.getLong("pending");
            exportId=b.getLong("export");exportCount=b.getInt("count");
            exportIndoor=b.getBoolean("indoor");trim=b.getInt("trim");
            exportCsv=b.getBoolean("csv",exportIndoor);
            for(Metric m:Metric.ALL)if(m.mapped()&&m.key.equals(b.getString("metric"+m.group)))selected[m.group]=m;
        }
        if(Recorder.active!=0){pocket=Recorder.pocket;probe=Recorder.checksEnabled();}
        else interruptedNotice=Recorder.consumeInterruptedSession(this);
        buildUi();
        long initialTrip=Recorder.active!=0?Recorder.active
                :(interruptedNotice!=null?interruptedNotice.tripId:prefs.getLong("selected",0));
        open(initialTrip);
    }
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);
        b.putInt("page",page);b.putInt("radioGroup",radioGroup);
        b.putBoolean("expanded",expanded);
        b.putInt("layer",layer);b.putBoolean("heat",heat);b.putBoolean("pocket",pocket);
        b.putBoolean("probe",probe);b.putLong("pending",pendingId);b.putLong("export",exportId);
        b.putInt("count",exportCount);b.putBoolean("indoor",exportIndoor);b.putInt("trim",trim);
        b.putBoolean("csv",exportCsv);
        for(Metric m:selected)b.putString("metric"+m.group,m.key);
    }
    @Override protected void onStart(){
        super.onStart();visible=true;nextMeter=0;seen=-1;poll();
    }
    @Override protected void onStop(){
        visible=false;handler.removeCallbacks(tick);
        if(locator.pending()){
            locator.cancel();previewStatus="";drawMap();
        }
        if(!isChangingConfigurations() && Recorder.active!=0 && !Recorder.pocket)Recorder.pause(this);
        super.onStop();
    }
    @Override protected void onDestroy(){
        if(driving!=null)driving.dismiss();
        map.release();worker.execute(store::close);worker.shutdown();super.onDestroy();
    }
    void ui(Runnable r){
        runOnUiThread(()->{if(!isDestroyed()&&!isFinishing())r.run();});
    }
    interface Job {void run() throws Exception;}
    void work(Job job){
        worker.execute(()->{
            try{job.run();}
            catch(Exception e){
                ui(()->{busy=placing=reading=meterPending=false;refresh();
                    note("Could not complete the action. Check storage and file access.");});
            }
        });
    }
    void note(String msg){Toast.makeText(this,msg,Toast.LENGTH_LONG).show();}
    AlertDialog.Builder dialog(String name){
        android.text.SpannableString caption=new android.text.SpannableString(name);
        caption.setSpan(new android.text.style.TypefaceSpan(bold),0,name.length(),0);
        caption.setSpan(new android.text.style.ForegroundColorSpan(BLUE),0,name.length(),0);
        return new AlertDialog.Builder(this).setTitle(caption);
    }
    /** A wrapping two-line row keeps definitions and counts legible on narrow devices. */
    void choices(String title,String[] entries,int current,DialogInterface.OnClickListener choose){
        // Longer libraries use Android's virtualized list. The common short menus
        // fit to their content and wrap at the actual dialog width.
        if(entries.length>12){
            dialog(title).setItems(entries,choose).setNegativeButton("Cancel",null).show();
            return;
        }
        ScrollView scroll=new ScrollView(this);
        LinearLayout paper=stack(true);scroll.addView(paper);
        AlertDialog sheet=new AlertDialog.Builder(this).setView(scroll).setNegativeButton("Cancel",null).create();
        LinearLayout top=stack(true);add(paper,top,-2);
        top.setPadding(side,dp(16),side,dp(16));top.setBackground(new Brand.Track());
        text(top,title,19,WHITE,true);
        for(int i=0;i<entries.length;i++){
            int position=i;
            boolean selected=i==current;
            String[] parts=entries[i].split("\n",2);
            LinearLayout row=row(paper);
            row.setPadding(side,dp(11),side,dp(11));row.setMinimumHeight(dp(58));
            row.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x35009ca6),bg(selected?ICE:WHITE,0),null));
            LinearLayout words=stack(true);add(row,words,-2);
            text(words,parts[0],14,selected?LINK:BLUE,true);
            if(parts.length==2){
                gap(words,3);text(words,parts[1],13,SUB,false);
            }
            gap(row,7);
            ImageView mark=new ImageView(this);
            mark.setImageDrawable(new Brand.Mark(selected?"check":"arrow",dp(17),LINK));
            row.addView(mark,dp(20),dp(20));
            row.setContentDescription((selected?"Selected, ":"")+entries[i]);
            row.setFocusable(true);
            row.setOnClickListener(v->{sheet.dismiss();choose.onClick(sheet,position);});
            separator(paper,RULE);
        }
        sheet.show();
        sheet.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
    }
    void message(String name,String body){
        dialog(name).setMessage(body).setPositiveButton("Close",null).show();
    }
    void confirm(String name,String body,String action,Runnable r){
        dialog(name).setMessage(body).setNegativeButton("Cancel",null)
                .setPositiveButton(action,(d,i)->r.run()).show();
    }
    boolean ready(){return trip!=null&&!busy;}
    boolean idle(){
        if(!ready()||placing){note("Wait for the survey to finish loading or saving.");return false;}
        if(Recorder.active!=0){note("Pause recording first.");return false;}
        return true;
    }
    File planFile(long id){return new File(getFilesDir(),"floor-"+id+".png");}
    void open(long id){
        busy=true;refresh();work(()->load(id));
    }
    void load(long id){
        List<Store.Trip> list=store.trips();
        if(list.isEmpty()){
            store.create("First walk",false);list=store.trips();
        }
        Store.Trip found=list.get(0);
        for(Store.Trip t:list)if(t.id==id)found=t;
        final Store.Trip chosen=found;
        final long loadedProbeRevision=Recorder.probeRevision;
        List<Sample> saved=store.load(chosen.id);
        File f=planFile(chosen.id);
        Bitmap floor=f.isFile()?BitmapFactory.decodeFile(f.getPath()):null;
        ui(()->{
            if(trip==null||trip.id!=chosen.id){
                if(trip!=null){expandMap(false);navigate(MAP);}
                locator.cancel();previewStatus="";
                streets=false;map.streets(false);
                scroll.scrollTo(0,0);
            }
            trip=chosen;busy=false;plan=floor;
            prefs.edit().putLong("selected",trip.id).apply();
            points.clear();points.addAll(saved);
            seen=-1;seenProbe=loadedProbeRevision;refresh();drawMap();map.fit();
            if(interruptedNotice!=null&&interruptedNotice.tripId==trip.id){
                Recorder.InterruptedSession notice=interruptedNotice;
                interruptedNotice=null;
                int total=points.size();
                Recorder.lastTrip=trip.id;
                Recorder.status=total==0
                        ?"Previous recording interrupted · no points saved"
                        :"Previous recording interrupted · "+total+" saved";
                refresh();
                String startTime=notice.startedMs>0?date(notice.startedMs):"unknown time";
                String detail;
                if(total==0){
                    detail="Android stopped the background recording session for \""+trip.name+"\" before any GPS points were saved.\n\n"+
                            "No points were recorded yet (session started: "+startTime+"). "+
                            "Recording did not restart automatically — tap Start mapping when ready.";
                }else if(notice.savedCount==0){
                    detail="Android stopped the background recording session for \""+trip.name+"\" before a new GPS fix was saved (session started: "+startTime+").\n\n"+
                            "Your existing "+total+(total==1?" saved sample remains":" saved samples remain")+" intact. "+
                            "Recording did not restart automatically — tap Resume mapping when ready.";
                }else{
                    String lastTime=notice.lastSavedMs>0?date(notice.lastSavedMs):"unknown time";
                    detail="Android stopped the background recording session for \""+trip.name+"\" before it was paused.\n\n"+
                            "All "+total+(total==1?" saved sample was":" saved samples were")+" preserved (last fix: "+lastTime+"). "+
                            "Recording did not restart automatically — tap Resume mapping when ready.";
                }
                message("Previous recording interrupted",detail);
            }
            if(resumeAfterLoad){resumeAfterLoad=false;startGps();}
        });
    }
    Sample preview;
    void poll(){
        if(!visible)return;
        long now=SystemClock.elapsedRealtime();
        if(now>=nextMeter&&!meterPending){
            meterPending=true;nextMeter=now+3000;
            work(()->{
                Sample s=new Sample();s.time=System.currentTimeMillis();Radio.read(this,s);
                ui(()->{preview=s;meterPending=false;showMeter();});
            });
        }
        long version=Recorder.revision;
        long probeVer=Recorder.probeRevision;
        if(ready()&&!reading&&(seen!=version||seenProbe!=probeVer)&&!placing){
            long id=trip.id;int offset=points.size();boolean fullReload=seenProbe!=probeVer;reading=true;
            work(()->{
                List<Sample> fresh=fullReload?store.load(id):store.load(id,offset);
                ui(()->{
                    reading=false;
                    if(!ready()||trip.id!=id||(!fullReload&&offset!=points.size()))return;
                    seen=version;seenProbe=probeVer;
                    if(fullReload){points.clear();points.addAll(fresh);drawMap();refresh();}
                    else if(!fresh.isEmpty()){points.addAll(fresh);drawMap();refresh();}
                });
            });
        }
        refresh();
        handler.postDelayed(tick,1000);
    }
    void showMeter(){
        Sample s=preview;
        network.setText("LIVE / "+s.network+" · "+s.internet);
        if(livePanel!=null)livePanel.update(s);
        icon(network,"dot",10,BANDS[s.band(3)]);
        for(int i=0;i<3;i++){
            android.text.SpannableString readout=new android.text.SpannableString(s.reading(i));
            if(readout.length()>3){
                int unit=readout.length()-4;
                readout.setSpan(new android.text.style.RelativeSizeSpan(.51f),unit,readout.length(),0);
                readout.setSpan(new android.text.style.ForegroundColorSpan(0xffd0e7eb),unit,readout.length(),0);
            }
            live[i].setText(readout);
            live[i].setTextColor(BANDS[s.band(i)]);
        }
        for(int i=0;i<3;i++){
            ((View)live[i].getParent()).setContentDescription("Live "+Metric.ALL[i].title()+", "+
                    (s.get(Metric.ALL[i])==null?"Unavailable":s.reading(i))+". Open signal details");
        }
    }
    String cellAge(Sample s){
        return s.cellState+(s.cellAge<0?"":" · "+s.cellAge/1000+" s old");
    }
    String date(long t){return DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.MEDIUM).format(new Date(t));}
    void liveDetails(){showRadio(layer<3?layer:radioGroup);}
    void details(Sample s){if(ready())new SignalPanel(this,s);}
    Metric measure(){return layer<3?selected[layer]:null;}
    String measureName(){return layer<3?selected[layer].title():Sample.LAYERS[layer];}
    String measureValue(Sample s){return layer<3?measure().format(s.get(measure())):s.reading(layer);}
    int measureBand(Sample s){return layer<3?measure().band(s.get(measure())):s.band(layer);}
    String quality(Sample s){return legend[measureBand(s)].getText().toString();}
    String thresholds(){
        Metric m=measure();
        return legend[2].getText()+" ≥ "+m.fair+"   /   "+legend[3].getText()+" ≥ "+m.strong+m.suffix();
    }
    void selectMetric(Metric m){
        if(!m.mapped())return;
        layer=m.group;radioGroup=layer;
        selected[layer]=m;
        drawMap();
        scroll.scrollTo(0,0);
    }
    int count(Metric m){
        int count=0;
        for(Sample s:points)if(s.get(m)!=null)count++;
        return count;
    }
    void chooseMetric(){
        if(layer>=3||!ready())return;
        List<Metric> options=new ArrayList<>();
        List<String> labels=new ArrayList<>();
        for(Metric m:Metric.ALL){
            if(m.group!=layer||!m.mapped())continue;
            int n=count(m);
            options.add(m);
            labels.add(m.label+(m.unit.isEmpty()?"":" ("+m.unit+")")+(points.isEmpty()?"":"   ·   "+n+"/"+points.size())+"\n"+m.meaning);
        }
        choices(Sample.LAYERS[layer]+" map parameter",
                labels.toArray(new String[0]),options.indexOf(selected[layer]),(d,i)->{
                    selectMetric(options.get(i));
                });
    }


    void openPoint(Sample s,boolean panorama){
        if(!ready()||trip.indoor||!(Math.abs(s.lat)<=90&&Math.abs(s.lon)<=180))return;
        try{startActivity(StreetLinks.open(s,panorama));}
        catch(ActivityNotFoundException|SecurityException e){
            note("No available maps app or browser could open this link.");
        }
    }
    void refresh(){
        if(driving!=null)driving.update();
        boolean run=Recorder.active!=0;
        dock.setVisibility(page==MAP||run?View.VISIBLE:View.GONE);
        main.setEnabled(ready()&&!placing);
        if(!ready()){
            status.setVisibility(View.VISIBLE);
            status.setText(busy?"Opening survey…":"Unable to open survey");
            return;
        }
        boolean indoor=trip.indoor;
        String count=points.size()+(points.size()==1?" point":" points");
        title.setText(trip.name);
        sub.setText((indoor?"Indoor":"Outdoor")+"   /   "+count);
        toolName.setText(trip.name+"   ·   "+count);
        toolStatus.setText(run?"Pause to change recording settings.":indoor?"Each tap saves the available signals.":
                "Each GPS point saves all available signals.");
        String state=Recorder.lastTrip==trip.id?Recorder.status:"";
        if(points.isEmpty()&&run!=previousRun)map.invalidate();
        previousRun=run;
        if(indoor)state=placing?"Saving point…":points.isEmpty()?(plan==null?"Tap the grid or import a plan first.":"Tap the plan to measure here."):"Tap to measure. Hold a pin to repeat.";
        else if(run){
            long nowGps=SystemClock.elapsedRealtime();
            state=GpsQuality.display(state,Recorder.lastFix,nowGps,Sample.MAX_AGE);
            if("Recording".equals(state)){
                long elapsed=(nowGps-Recorder.lastFix)/1000;
                state+=" · ±"+Math.round(Recorder.accuracy)+" m · "+elapsed+" s ago";
            }
            if(Recorder.liveGapCount>0)state+=" · "+Recorder.liveGapCount+(Recorder.liveGapCount==1?" gap":" gaps");
            state=GpsQuality.withCount(count,state);
        }else if(state.equals("Paused"))state="Paused · "+count+" saved";
        status.setVisibility(state.isEmpty()?View.GONE:View.VISIBLE);
        status.setText(state);
        main.setText(indoor?(placing?"Measuring…":plan==null&&points.isEmpty()?"Import floor plan":"Measure at plan center"):
            run?"Pause recording":points.isEmpty()?"Start mapping":"Resume mapping");
        Drawable action=run?pauseIcon:arrowIcon;
        if(main.getCompoundDrawables()[2]!=action){
            main.setCompoundDrawables(null,null,action,null);
            style(main,run?LINK:BLUE,WHITE);
        }
        main.setKeepScreenOn(run&&!Recorder.pocket);
        pocketRow.setVisibility(indoor?View.GONE:View.VISIBLE);
        settingState(pocketButton,"Pocket mode",pocket);
        settingState(probeButton,"Latency check",probe);
    }
    void settingState(TextView button,String label,boolean on){
        button.setText(on?"On":"Off");
        button.setContentDescription(label+(on?", on":", off"));
        if(button.isSelected()!=on)toggle(button,on);
    }
    void drawMap(){
        if(!ready())return;
        for(int i=0;i<5;i++)tab(tabs[i],layer==i);
        String[] keys=layer==3?new String[]{"Unknown","Offline","Check","Validated"}:
                layer==4?new String[]{"Untested","Slow / fail","201–600","≤200 ms"}:
                new String[]{"Unknown","Weak","Fair","Strong"};
        Metric m=measure();
        if(m!=null&&(m.unit.equals("Mbps")||m==Metric.LTE_CQI))
            keys=new String[]{"Unknown","Low","Mid","High"};
        if(m==Metric.LTE_RSRP||m==Metric.NR_SS_RSRP)keys[3]="Good";
        for(int i=0;i<4;i++)legend[i].setText(keys[i]);
        int known=m==null?0:count(m);
        ((View)metric.getParent()).setVisibility(m==null?View.GONE:View.VISIBLE);
        if(m!=null){
            style(metric,ICE,BLUE);
            metric.setCompoundDrawables(new Brand.Mark("layers",dp(18),LINK),null,new Brand.Mark("down",dp(16),LINK),null);
            metric.setText(m.title()+(m.unit.isEmpty()?"":" ("+m.unit+")")+
                    (points.isEmpty()?"":known==0?"    ·    No data":"    ·    "+known+"/"+points.size()));
            metric.setContentDescription("Change map parameter, "+metric.getText());
        }
        toggle(heatButton,heat);toggle(baseButton,streets);
        baseButton.setText(trip.indoor?"Plan":"Streets");
        heatButton.setContentDescription("Heat map, "+(heat?"on":"off"));
        baseButton.setContentDescription(trip.indoor?"Choose floor plan":"Street map, "+(streets?"on":"off"));
        if(!compact&&getResources().getConfiguration().fontScale<=1.1f){
            for(TextView t:new TextView[]{heatButton,baseButton}){
                t.setPadding(dp(9),dp(4),dp(7),dp(4));
                icon(t,t==heatButton?"heat":"map",16,t.isSelected()?WHITE:BLUE);
            }
        }
        boolean browse=streets&&!trip.indoor&&points.isEmpty();
        if(!browse){locator.cancel();previewStatus="";}
        locateButton.setVisibility(browse?View.VISIBLE:View.GONE);
        locateButton.setText(locator.pending()?"Locating…    Cancel":map.hasPreview()?"Update my location":"Locate me");
        String guidance="";
        if(browse)guidance=previewStatus;
        else if(m!=null&&!points.isEmpty()&&known==0)
            guidance="No "+m.title()+" readings. Tap the parameter to switch.";
        else if(layer==4&&!probe)guidance="Enable latency in Tools before recording.";
        else if(!shortScreen&&!points.isEmpty()){
            guidance=heat?"Tap a cell again to cycle through its readings.":layer==3?"Check means unverified or sign-in required.":
                    m!=null?thresholds():"HTTPS response time in milliseconds";
        }
        hint.setVisibility(guidance.isEmpty()?View.GONE:View.VISIBLE);
        hint.setText(guidance);
        map.show(points,layer,heat,trip.indoor,plan,m);
        if(page==RESULTS)showResults();
    }

    void primary(){
        if(!ready())return;
        if(Recorder.active!=0){Recorder.pause(this);refresh();return;}
        if(trip.indoor){
            if(plan==null&&points.isEmpty())background();
            else confirm("Measure at plan center?","This will save a point halfway across and down the entire plan. To measure elsewhere, tap that location on the plan.","Measure",()->pin(.5,.5));
            return;
        }
        locator.cancel();previewStatus="";drawMap();
        pendingId=trip.id;
        if(checkSelfPermission(ACCESS_FINE_LOCATION)!=0)
            requestPermissions(new String[]{ACCESS_FINE_LOCATION,ACCESS_COARSE_LOCATION},LOCATION);
        else startGps();
    }
    void startGps(){
        if(!ready()||trip.id!=pendingId||trip.indoor)return;
        LocationManager lm=getSystemService(LocationManager.class);
        if(lm==null||!lm.isProviderEnabled(LocationManager.GPS_PROVIDER)){
            confirm("GPS unavailable","Enable location services and try again outdoors.","Settings",
                    ()->startActivity(new Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)));return;
        }
        if(pocket&&Build.VERSION.SDK_INT>=33&&checkSelfPermission(POST_NOTIFICATIONS)!=0){
            requestPermissions(new String[]{POST_NOTIFICATIONS},NOTIFY);return;
        }
        if(pocket){
            NotificationManager nm=getSystemService(NotificationManager.class);
            NotificationChannel channel=nm.getNotificationChannel(Recorder.CHANNEL);
            boolean blocked=!nm.areNotificationsEnabled();
            if(blocked||(channel!=null&&channel.getImportance()==NotificationManager.IMPORTANCE_NONE)){
                confirm("Recording alerts disabled","Allow Survey recording notifications so you can pause while the screen is locked, or disable Pocket mode in Tools.","Settings",()->{
                    Intent settings=new Intent(blocked?android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS:
                            android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,getPackageName());
                    if(!blocked)settings.putExtra(android.provider.Settings.EXTRA_CHANNEL_ID,Recorder.CHANNEL);
                    try{startActivity(settings);}catch(ActivityNotFoundException e){note("Open notification settings for Signal Trail.");}
                });return;
            }
        }
        Recorder.start(this,trip.id,pocket,probe);refresh();
    }
    @Override public void onRequestPermissionsResult(int code,String[] p,int[] results){
        super.onRequestPermissionsResult(code,p,results);
        if(code==LOCATE){
            if(!ready()||locateTrip!=trip.id||!streets||!points.isEmpty())return;
            if(checkSelfPermission(ACCESS_FINE_LOCATION)==0||checkSelfPermission(ACCESS_COARSE_LOCATION)==0)locate();
            else note("You can still browse the street map without location access.");
            return;
        }
        if(code==LOCATION||code==NOTIFY){
            if(code==LOCATION&&checkSelfPermission(ACCESS_FINE_LOCATION)!=0){
                confirm("Precise location needed","Outdoor points need precise location. Indoor mode works without GPS.","Settings",
                        ()->startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))));
            }else if(code==NOTIFY&&checkSelfPermission(POST_NOTIFICATIONS)!=0){
                pocket=false;refresh();note("Screen-off mode disabled. Tap Start or Resume to record on screen.");
            }else if(ready())startGps();
            else resumeAfterLoad=true;
        }
    }
    boolean resumeAfterLoad;
    void togglePocket(){
        if(!idle())return;
        if(pocket){pocket=false;refresh();return;}
        confirm("Record with screen off?","After you start a GPS survey, recording will continue while locked or using other apps. Pause from the notification or here. This uses more battery.","Enable",
                ()->{pocket=true;refresh();});
    }
    void toggleProbe(){
        if(!idle())return;
        if(probe){probe=false;refresh();return;}
        confirm("Measure HTTPS response time?","On a validated connection, contact Google’s connectivitycheck.gstatic.com up to once every 30 seconds outdoors or once per indoor pin. Google sees your IP address. No coordinates are sent. Data charges may apply.","Enable",
                ()->{probe=true;refresh();});
    }
    void background(){
        if(!ready())return;
        if(trip.indoor){
            if(!idle())return;
            if(!points.isEmpty()){message("Floor plan locked","Create a new indoor survey to change the plan without moving existing points.");return;}
            pendingId=trip.id;
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE),PHOTO);
            return;
        }
        if(streets){streets=false;map.streets(false);drawMap();return;}
        String info="OpenStreetMap receives your IP address and requests for visible map areas. Tiles are cached and may use mobile data.";
        boolean empty=points.isEmpty();
        if(empty)info+=" Locate me centers the preview using your phone’s location without saving a point.";
        AlertDialog.Builder prompt=dialog("Show online streets?").setMessage(info)
                .setNegativeButton("Cancel",null)
                .setPositiveButton(empty?"Locate me":"Show streets",(d,i)->enableStreets(empty));
        if(empty)prompt.setNeutralButton("Browse",(d,i)->enableStreets(false));
        prompt.show();
    }
    void enableStreets(boolean center){
        if(!ready()||trip.indoor)return;
        streets=true;map.streets(true);drawMap();
        if(center&&points.isEmpty())locate();
    }
    void locate(){
        if(!ready()||!streets||trip.indoor||!points.isEmpty())return;
        if(locator.pending()){locator.cancel();previewStatus="";drawMap();return;}
        locateTrip=trip.id;
        if(checkSelfPermission(ACCESS_COARSE_LOCATION)!=0&&checkSelfPermission(ACCESS_FINE_LOCATION)!=0){
            requestPermissions(new String[]{ACCESS_FINE_LOCATION,ACCESS_COARSE_LOCATION},LOCATE);
            return;
        }
        previewStatus="Looking for your location…";
        locator.locate(this,fix->{
            if(!ready()||!streets||locateTrip!=trip.id||!points.isEmpty())return;
            if(fix==null)previewStatus="No recent fix. Check location settings or browse manually.";
            else{
                map.preview(fix.getLatitude(),fix.getLongitude(),fix.getAccuracy());
                previewStatus="Blue dot • One-time position ±"+Math.round(fix.getAccuracy())+" m. No point saved.";
            }
            drawMap();
        });
        drawMap();
    }
    void pin(double x,double y){
        if(!ready()||!trip.indoor||placing)return;
        long id=trip.id;placing=true;refresh();
        boolean check=probe;
        work(()->{
            Sample s=new Sample();s.time=System.currentTimeMillis();s.x=x;s.y=y;
            Radio.read(this,s);
            if(check)Probe.measure(this,s);
            store.add(id,s);
            ui(()->{
                placing=false;seen=-1;
                if(ready()&&trip.id==id){points.add(s);drawMap();refresh();}
            });
        });
    }
    void newSurvey(){
        if(!idle())return;
        choices("New survey",new String[]{"Outdoor\nRecord GPS points as you move.","Indoor\nTap a floor plan or a blank grid."},-1,
                (d,i)->name(true,i==1));
    }
    void name(boolean create,boolean indoor){
        if(!idle())return;
        EditText input=new EditText(this);
        input.setSingleLine(true);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
        input.setText(create?(indoor?"Indoor":"Walk")+" "+DateFormat.getDateInstance(DateFormat.SHORT).format(new Date()):trip.name);
        input.selectAll();
        long id=trip.id;
        dialog(create?"New survey":"Rename survey").setView(input).setNegativeButton("Cancel",null)
                .setPositiveButton(create?"Create":"Save",(d,i)->{
                    String name=input.getText().toString().trim();
                    if(name.isEmpty()){note("Enter a survey name.");return;}
                    busy=true;refresh();
                    work(()->{
                        if(create)load(store.create(name,indoor));
                        else{store.rename(id,name);load(id);}
                    });
                }).show();
    }
    void library(boolean compare){
        if(compare?!ready():!idle())return;
        long id=trip.id;
        work(()->{
            List<Store.Trip> list=store.trips();
            if(compare)list.removeIf(t->t.id==id);
            String[] labels=new String[list.size()];
            for(int i=0;i<list.size();i++){
                Store.Trip t=list.get(i);
                labels[i]=t.name+"\n"+(t.indoor?"Indoor":"Outdoor")+" · "+t.count+" points · "+
                        DateFormat.getDateInstance(DateFormat.SHORT).format(new Date(t.created));
            }
            ui(()->{
                if(list.isEmpty()){note("Create another survey to compare.");return;}
                if(!ready()||trip.id!=id||(!compare&&Recorder.active!=0))return;
                int active=-1;
                for(int i=0;i<list.size();i++)if(list.get(i).id==id)active=i;
                choices(compare?"Compare with":"Open survey",labels,active,(d,i)->{
                    Store.Trip other=list.get(i);
                    if(!compare){open(other.id);return;}
                    Store.Trip current=trip;
                    List<Sample> saved=new ArrayList<>(points);
                    work(()->{
                        Survey.Summary left=new Survey.Summary(saved,current.indoor);
                        Survey.Summary right=new Survey.Summary(store.load(other.id),other.indoor);
                        ui(()->Results.compare(this,current.name,left,other.name,right));
                    });
                });
            });
        });
    }
    void deleteSurvey(){
        if(!idle())return;
        long id=trip.id;
        confirm("Delete "+trip.name+"?","This removes the survey, its "+points.size()+" points and any private floor plan. Exported files remain.","Delete",()->{
            busy=true;refresh();
            work(()->{
                store.delete(id);
                File f=planFile(id);
                if(f.exists()&&!f.delete())ui(()->note("Could not remove the private floor image."));
                load(0);
            });
        });
    }
    int resultRevision;
    void showResults(){Results.show(this,++resultRevision);}

    void readingRow(LinearLayout parent,String name,String value,String count,boolean header){
        LinearLayout line=row(parent);line.setPadding(dp(5),dp(7),dp(5),dp(7));
        if(header)line.setBackgroundColor(ICE);
        text(line,name,header?11:12,BLUE,true);
        TextView mid=text(line,value,header?11:12,INK,header);
        ((LinearLayout.LayoutParams)mid.getLayoutParams()).weight=1.5f;
        TextView right=text(line,count,header?11:12,SUB,header);
        if(!header){mid.setTypeface(mono);right.setTypeface(mono);}
        mid.setGravity(Gravity.END);right.setGravity(Gravity.END);
        separator(parent,RULE);
    }
    void samples(int filter){
        if(!ready()||points.isEmpty()){note("No readings yet.");return;}
        List<Sample> saved=new ArrayList<>(points);
        List<Integer> indices=new ArrayList<>();
        for(int i=saved.size()-1;i>=0;i--)if(filter<0||measureBand(saved.get(i))==filter)indices.add(i);
        if(indices.isEmpty()){note("No matching readings.");return;}
        ArrayAdapter<Integer> adapter=new ArrayAdapter<Integer>(this,android.R.layout.simple_list_item_1,indices){
            public View getView(int i,View recycled,ViewGroup parent){
                TextView t=(TextView)super.getView(i,recycled,parent);
                t.setTextColor(INK);t.setTextSize(14);t.setTypeface(mono);
                t.setSingleLine(false);
                t.setPadding(dp(18),dp(10),dp(18),dp(10));
                int position=getItem(i);
                Sample s=saved.get(position);
                String label=measureValue(s),rating=quality(s);
                t.setText("#"+(position+1)+"   "+label+(label.equals(rating)?"":"   ·   "+rating)+"\n"+date(s.time));return t;
            }
        };
        dialog(measureName()+" · "+indices.size()+(indices.size()==1?" point":" points"))
            .setAdapter(adapter,(d,i)->details(saved.get(indices.get(i))))
            .setNegativeButton("Close",null).show();
    }
    void export(){
        if(!idle())return;
        // A final insert can commit between the last screen refresh and Pause.
        // Freeze the export only after re-reading the selected survey.
        if(!trip.indoor){
            long id=trip.id;
            busy=true;refresh();
            work(()->{
                List<Sample> all=store.load(id);
                ui(()->{
                    busy=false;refresh();
                    if(!ready()||trip.id!=id||Recorder.active!=0)return;
                    if(all.size()!=points.size()){
                        points.clear();points.addAll(all);drawMap();refresh();
                    }
                    exportFormat();
                });
            });
        }else exportFormat();
    }
    void exportFormat(){
        if(points.isEmpty()){note("No readings yet.");return;}
        if(trip.indoor){exportOptions(true);return;}
        choices("Export all readings",new String[]{
                "GeoJSON\nMap points with all signal parameters.",
                "CSV\nOne spreadsheet row per point, including all signal parameters."},
                -1,(d,index)->exportOptions(index==1));
    }

    void exportOptions(boolean csv){
        exportId=trip.id;exportCount=points.size();exportIndoor=trip.indoor;exportCsv=csv;
        EditText input=new EditText(this);input.setHint("0");input.setInputType(InputType.TYPE_CLASS_NUMBER);
        String msg=trip.name+"   /   "+exportCount+" points\n"+date(points.get(0).time)+" — "+date(points.get(exportCount-1).time);
        AlertDialog.Builder b=dialog(exportCsv?"Export CSV":"Export GeoJSON");
        if(exportIndoor)msg+="\n\nIncludes relative positions and times. The floor image stays private.";
        else{
            msg+="\n\nIncludes precise GPS positions and times. To hide endpoints, enter the number of points to remove from EACH end (up to "+(exportCount-1)/2+").";
            b.setView(input);
        }
        b.setMessage(msg).setNegativeButton("Cancel",null).setPositiveButton("Save as…",(d,i)->{
            String n=input.getText().toString();
            try{trim=n.isEmpty()?0:Integer.parseInt(n);}
            catch(NumberFormatException e){note("Invalid trim count");return;}
            if(trim<0||trim>(exportCount-1)/2){note("That removes all points.");return;}
            String file="signal-trail-"+exportId+(exportCsv?".csv":".geojson");
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType(exportCsv?"text/csv":"application/geo+json").putExtra(Intent.EXTRA_TITLE,file),SAVE);
        }).show();
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        if(code==SAVE){
            long id=exportId;int count=exportCount,cut=trim;boolean indoor=exportIndoor,asCsv=exportCsv;
            work(()->{
                List<Sample> saved=store.load(id);
                if(saved.size()<count)throw new IOException();
                try(Writer out=new BufferedWriter(new OutputStreamWriter(getContentResolver().openOutputStream(uri),"UTF-8"))){
                    Survey.export(saved.subList(0,count),indoor,cut,asCsv,out);
                }
                ui(()->note("Exported "+(count-2*cut)+" points"));
            });
        }else if(code==PHOTO){
            long id=pendingId;busy=true;refresh();
            work(()->{
                ImageDecoder.Source source=ImageDecoder.createSource(getContentResolver(),uri);
                Bitmap image=ImageDecoder.decodeBitmap(source,(decoder,info,src)->{
                    int w=info.getSize().getWidth(),h=info.getSize().getHeight();
                    double scale=Math.min(1.0,2048.0/Math.max(w,h));
                    decoder.setTargetSize(Math.max(1,(int)(w*scale)),Math.max(1,(int)(h*scale)));
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                });
                File dest=planFile(id),tmp=new File(dest+".tmp");
                try{
                    try(FileOutputStream out=new FileOutputStream(tmp)){
                        if(!image.compress(Bitmap.CompressFormat.PNG,100,out))throw new IOException();
                    }
                    if(!tmp.renameTo(dest))throw new IOException();
                }finally{if(tmp.exists())tmp.delete();}
                load(id);
            });
        }
    }
    void help(){
        message("About Signal Trail 2.4",
            "Signal Trail is an independent app inspired by RISE AstaZero’s visual style.\n\nSignals updates about every 3 seconds. Tap a value on the map header to open that radio. Tap a row with a map icon to switch the map. Results shows readings, survey comparison and export. Tools contains recording settings, the speed check and survey management. Each point logs all available values. Choose the parameter under a radio tab to change the map. Missing values appear as dashes and export as blank CSV cells or GeoJSON nulls. Android’s internet validation is independent of signal strength. Missing data can mean the network is unavailable to this app.\n\n"+
            "Wi-Fi measures the connected network. Strong starts at −60 dBm and fair at −75. For LTE RSRP and 5G SS-RSRP the defaults are −95 and −105 dBm. Adjust them in Tools → Driving mode. Map thresholds are approximate. Both mobile readings may coexist. Android 10 does not expose mobile reading age. Newer reports over 10 seconds old are discarded.\n\n"+
            "Outdoors, allow precise location. GPS fixes must be within 30 m and at most 10 seconds old. Leaving the app pauses unless you enabled screen-off recording. Indoors, import an image before your first pin or tap the blank grid. Hold a pin, then release to repeat at its position. Drag to cancel. Tap a heat cell repeatedly to see each measurement.\n\n"+
            "Each survey stays on your device. Deleting it leaves independent exports intact. Street tiles, HTTPS timing and speed checks are optional. Street images can remain in app cache. Locate me previews a position without saving it. Maps and Street View send a selected point to Google only when you open the link. Response time includes network setup. A failed check is not proof of an outage.");
    }
}
