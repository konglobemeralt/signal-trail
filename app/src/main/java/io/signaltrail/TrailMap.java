package io.signaltrail;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;

import java.util.Collections;
import java.util.List;

/** North-up Web Mercator plot or an image with normalized, user-placed readings. */
final class TrailMap extends View {
    interface Listener {
        void select(Sample s);
        void place(double x, double y);
    }

    private static final int INK=Brand.PLOT, WHITE=0xfff5faff, CYAN=0xff43dad9;
    private static final int[] COLORS=Brand.BANDS;
    private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Typeface mono,bold;
    private final RectF floor=new RectF();
    private final Path clip=new Path(),symbol=new Path();
    private final float density;
    private final int slop;
    private Listener listener;
    private List<Sample> points=Collections.emptyList();
    private Bitmap plan;
    private StreetTiles tiles;
    private boolean indoor, heat, manual, streetsEnabled;
    private boolean previewReady;
    private double previewX,previewY,previewAccuracy;
    private int layer;
    private Sample lastHit,focused;
    private int focusIndex;
    private final Camera camera=new Camera();

    TrailMap(Context context){
        super(context);
        density=getResources().getDisplayMetrics().density;
        slop=ViewConfiguration.get(context).getScaledTouchSlop();
        mono=Brand.mono(context);
        bold=Brand.bold(context);
    }

    void setListener(Listener l){ listener=l; }

    private Metric metric;
    private int colorBand(Sample sample){
        return metric==null?sample.band(layer):metric.band(sample.get(metric));
    }

    void show(List<Sample> points,int layer,boolean heat,boolean indoor,Bitmap floorPlan){
        show(points,layer,heat,indoor,floorPlan,null);
    }

    void show(List<Sample> points,int layer,boolean heat,boolean indoor,Bitmap floorPlan,Metric metric){
        if(this.heat!=heat || this.layer!=layer || this.metric!=metric)lastHit=null;
        this.metric=metric;
        if(this.indoor!=indoor || plan!=floorPlan || (this.points!=points && !points.isEmpty())){
            manual=false;
            lastHit=null;
            cancelTouch();
        }
        this.points=points;
        this.layer=layer;
        this.heat=heat;
        this.indoor=indoor;
        plan=floorPlan;
        updateTiles();
        updateProjection();
        setContentDescription((indoor?"Indoor plan":"Coverage map")+", "+points.size()+" readings");
        invalidate();
    }

    void streets(boolean enabled){
        if(streetsEnabled!=enabled && !indoor && points.isEmpty())manual=false;
        streetsEnabled=enabled;
        updateTiles();
        updateProjection();
        invalidate();
    }

    // A one-time fix only changes the viewport. It never becomes a survey point.
    void preview(double lat,double lon,float accuracy){
        if(!streetsEnabled || indoor || !points.isEmpty() || !Double.isFinite(lat)
                || !Double.isFinite(lon) || Math.abs(lat)>90 || Math.abs(lon)>180)return;
        previewX=.5+lon/360;
        previewY=Math.max(0,Math.min(1,Camera.mercator(lat)));
        previewAccuracy=Float.isFinite(accuracy)?Math.max(0,accuracy):0;
        previewReady=true;
        fit();
    }

    boolean hasPreview(){ return previewReady && points.isEmpty(); }

    private void updateTiles(){
        if(!streetsEnabled || indoor || !points.isEmpty())previewReady=false;
        if(streetsEnabled && !indoor){
            if(tiles==null)tiles=new StreetTiles(this);
        }else if(tiles!=null){
            tiles.release();
            tiles=null;
        }
    }

    void release(){
        cancelTouch();
        streets(false);
    }

    @Override protected void onDetachedFromWindow(){
        cancelTouch();
        super.onDetachedFromWindow();
    }

    private float dp(float value){ return value*density; }

    // One world unit is either the width of the plan or the circumference of the equator.
    // Keep world positions in doubles until after subtracting the camera origin.
    static final class Camera {
        double cx=.5,cy=.5,scale=1,aspect=1;
        double[] x=new double[0],y=new double[0];
        int count;
        boolean indoor;

        static double mercator(double lat){
            double radians=Math.toRadians(Math.max(-85.05112878,Math.min(85.05112878,lat)));
            return .5-Math.log(Math.tan(Math.PI/4+radians/2))/(2*Math.PI);
        }
        double metersPerWorld(){ return 40075016.686/Math.cosh(Math.PI*(1-2*cy)); }

        void project(List<Sample> points,boolean indoor,double aspect,boolean auto,
                     double width,double height){
            this.indoor=indoor;
            this.aspect=aspect;
            count=points.size();
            if(x.length<count){
                x=new double[count+256];
                y=new double[x.length];
            }
            double minX=1,maxX=0,minY=1,maxY=0;
            int first=-1;
            for(int i=0;i<count;i++){
                Sample s=points.get(i);
                // Preserve the original point indices, but exclude damaged or missing positions.
                boolean valid=indoor?s.x>=0 && s.x<=1 && s.y>=0 && s.y<=1:
                        Math.abs(s.lat)<=90 && Math.abs(s.lon)<=180;
                if(!valid){ x[i]=y[i]=Double.NaN; continue; }
                if(first<0)first=i;
                if(indoor){
                    x[i]=s.x;
                    y[i]=s.y*aspect;
                }else{
                    x[i]=.5+s.lon/360;
                    // Keep a short route across the date line together.
                    if(i>first)x[i]-=Math.rint(x[i]-x[first]);
                    y[i]=mercator(s.lat);
                    minX=Math.min(minX,x[i]); maxX=Math.max(maxX,x[i]);
                    minY=Math.min(minY,y[i]); maxY=Math.max(maxY,y[i]);
                }
            }
            if(!auto)return;
            if(indoor || first<0){
                cx=.5; cy=aspect/2;
                scale=Math.min(width,height/aspect);
            }else{
                cx=(minX+maxX)/2;
                cy=(minY+maxY)/2;
                double minSpan=40/metersPerWorld();
                scale=Math.min(width/Math.max(minSpan,maxX-minX),
                               height/Math.max(minSpan,maxY-minY));
            }
        }

        double dx(int i){
            double d=x[i]-cx;
            return (indoor?d:d-Math.rint(d))*scale;
        }
        double dy(int i){ return (y[i]-cy)*scale; }

        void move(double oldX,double oldY,double newX,double newY,double nextScale){
            cx+=oldX/scale-newX/nextScale;
            cy+=oldY/scale-newY/nextScale;
            cx=indoor?Math.max(0,Math.min(1,cx)):cx-Math.floor(cx);
            cy=Math.max(0,Math.min(aspect,cy));
            scale=nextScale;
        }
    }

    private void updateProjection(){
        if(!indoor && (camera.count==0)!=points.isEmpty())manual=false;
        double aspect=indoor && plan!=null?plan.getHeight()/(double)plan.getWidth():1;
        float marginX=dp(indoor?24:64);
        float marginY=indoor?dp(24):Math.min(dp(102),getHeight()*.36f); // Keep the first and last fixes clear of the scale and compass.
        camera.project(points,indoor,aspect,!manual,Math.max(1,getWidth()-marginX),
                Math.max(1,getHeight()-marginY));
        if(tiles!=null && points.isEmpty() && !manual){
            // Show at most one copy of the world across the viewport.
            camera.scale=Math.max(1,getWidth());
            if(previewReady){
                camera.cx=previewX;
                camera.cy=previewY;
                double span=Math.max(400,previewAccuracy*3);
                camera.scale=Math.max(camera.scale,
                        Math.min(getWidth(),getHeight())*camera.metersPerWorld()/span);
            }
        }
    }

    @Override protected void onSizeChanged(int w,int h,int oldW,int oldH){
        cancelTouch();
        clip.reset();
        clip.addRoundRect(0,0,w,h,dp(3),dp(3),Path.Direction.CW);
        updateProjection();
    }

    void fit(){
        cancelTouch();
        focused=null;
        manual=false;
        lastHit=null;
        updateProjection();
        invalidate();
    }

    /** Return from a reading to its position without opening an external map. */
    void highlight(Sample s){
        int i=points.indexOf(s);
        if(i<0)return;
        cancelTouch();
        updateProjection();
        if(!Double.isFinite(camera.x[i]))return;
        camera.cx=camera.x[i];
        camera.cy=camera.y[i];
        if(!indoor)camera.scale=Math.max(camera.scale,Math.min(getWidth(),getHeight())*
                camera.metersPerWorld()/150);
        manual=true;
        lastHit=null;
        focused=s;
        focusIndex=i;
        invalidate();
    }

    void zoom(float factor){
        cancelTouch();
        move(0,0,0,0,factor);
    }

    private void move(double oldX,double oldY,double newX,double newY,double factor){
        if(!indoor && points.isEmpty() && tiles==null)return;
        double min=indoor?Math.min(getWidth(),getHeight()/camera.aspect)*.6:getWidth();
        double max=indoor?Math.max(getWidth(),getHeight())*32.:dp(64)*camera.metersPerWorld();
        double scale=Math.max(min,Math.min(max,camera.scale*factor));
        camera.move(oldX,oldY,newX,newY,scale);
        lastHit=null;
        manual=true;
        invalidate();
    }

    private float sx(int i){ return (float)(getWidth()*.5+camera.dx(i)); }
    private float sy(int i){ return (float)(getHeight()*.5+camera.dy(i)); }

    // A power-of-two grid stays fixed in world coordinates during panning.
    private double step(){
        return Math.scalb(camera.scale,-Math.getExponent(camera.scale/dp(26)));
    }
    private float gridOrigin(double center,int width,double step){
        double start=width*.5-center*camera.scale;
        return (float)(start-Math.ceil(start/step)*step);
    }

    @Override protected void onDraw(Canvas c){
        if(camera.count!=points.size()){ updateTiles(); updateProjection(); }
        int w=getWidth(),h=getHeight();
        double spacing=step();
        float cell=(float)spacing,gx=gridOrigin(camera.cx,w,spacing),gy=gridOrigin(camera.cy,h,spacing);
        c.save();
        c.clipPath(clip);
        c.drawColor(INK);
        pen.setStrokeWidth(Math.max(1,dp(.65f)));
        pen.setColor(0xff174457);
        for(float x=gx;x<w;x+=cell)c.drawLine(x,0,x,h,pen);
        for(float y=gy;y<h;y+=cell)c.drawLine(0,y,w,y,pen);
        pen.setColor(0xff286073);
        float tick=dp(2.5f);
        for(float x=gx;x<w;x+=cell)for(float y=gy;y<h;y+=cell){
            c.drawLine(x-tick,y,x+tick,y,pen);
            c.drawLine(x,y-tick,x,y+tick,pen);
        }
        if(tiles!=null)tiles.draw(c,camera.cx-Math.floor(camera.cx),camera.cy,camera.scale);
        if(indoor){
            float left=(float)(w*.5-camera.cx*camera.scale);
            float top=(float)(h*.5-camera.cy*camera.scale);
            floor.set(left,top,left+(float)camera.scale,top+(float)(camera.scale*camera.aspect));
            if(plan!=null){
                pen.setColor(WHITE);
                c.drawBitmap(plan,null,floor,pen);
            }else{
                pen.setColor(0x0d43dad9);
                c.drawRect(floor,pen);
                pen.setColor(0xb043dad9);
                pen.setStrokeWidth(dp(1));
                pen.setStyle(Paint.Style.STROKE);
                c.drawRect(floor,pen);
                pen.setStyle(Paint.Style.FILL);
            }
        }
        if(points.isEmpty()){
            if(tiles==null && plan==null)drawEmpty(c,w/2f,h/2f);
            else if(previewReady)drawPreview(c);
        }
        else if(heat)drawHeat(c,gx,gy,cell);
        else drawPoints(c);
        if(focused!=null && focusIndex<points.size() && points.get(focusIndex)==focused){
            drawFocus(c,w,h);
        }
        if(held)drawHold(c,w,h);
        if(!indoor){
            drawCompass(c,w-dp(25),dp(25));
            if(tiles!=null || !points.isEmpty())drawScale(c,dp(10),h-dp(10));
            if(tiles!=null)tiles.attribution(c);
        }
        c.restore();
    }

    private void drawFocus(Canvas c,int w,int h){
        float x=sx(focusIndex),y=sy(focusIndex);
        if(!(x>=0&&x<w&&y>=0&&y<h))return;
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(dp(5));pen.setColor(INK);c.drawCircle(x,y,dp(13),pen);
        pen.setStrokeWidth(dp(2.5f));pen.setColor(WHITE);c.drawCircle(x,y,dp(13),pen);
        pen.setStyle(Paint.Style.FILL);pen.setColor(COLORS[colorBand(focused)]);
        c.drawCircle(x,y,dp(6),pen);
        String value=metric==null?focused.reading(layer):metric.format(focused.get(metric));
        String label="#"+(focusIndex+1)+"  /  "+value;
        pen.setTextSize(dp(12));pen.setTypeface(mono);
        float half=pen.measureText(label)*.5f+dp(10);
        float top=y<dp(51)?y+dp(34):y-dp(34);
        float center=Math.max(half,Math.min(w-half,x));
        plate(c,center-half,top-dp(13),center+half,top+dp(13));
        pen.setColor(WHITE);pen.setTextAlign(Paint.Align.CENTER);
        c.drawText(label,center,top+dp(4),pen);
    }

    private void drawPreview(Canvas c){
        double d=previewX-camera.cx;
        float x=(float)(getWidth()*.5+(d-Math.rint(d))*camera.scale);
        float y=(float)(getHeight()*.5+(previewY-camera.cy)*camera.scale);
        pen.setColor(0x554493ff);
        c.drawCircle(x,y,dp(21),pen);
        pen.setColor(WHITE);
        c.drawCircle(x,y,dp(10),pen);
        pen.setColor(0xff2475ff);
        c.drawCircle(x,y,dp(7),pen);
    }

    private void drawPoints(Canvas c){
        float margin=dp(12);
        for(int i=0;i<points.size();i++){
            if(!Double.isFinite(camera.x[i]))continue;
            float x=sx(i),y=sy(i);
            if(x< -margin || x>getWidth()+margin || y< -margin || y>getHeight()+margin)continue;
            if(i==points.size()-1){
                pen.setColor(WHITE);
                c.drawCircle(x,y,dp(9),pen);
            }
            pen.setColor(INK);
            c.drawCircle(x,y,dp(6.5f),pen);
            pen.setColor(COLORS[colorBand(points.get(i))]);
            c.drawCircle(x,y,dp(5),pen);
        }
    }

    // Only observed cells get a color. For even counts use the lower middle known band.
    static final class Cell {
        int count,weak,fair,strong;
        void clear(){ count=weak=fair=strong=0; }
        void add(int band){
            count++;
            if(band==1)weak++;
            if(band==2)fair++;
            if(band==3)strong++;
        }
        int band(){
            int known=weak+fair+strong;
            if(known==0)return 0;
            int k=(known+1)/2;
            return k<=weak?1:k<=weak+fair?2:3;
        }
    }
    private Cell[] bins=new Cell[0];

    private void drawHeat(Canvas c,float gx,float gy,float step){
        int cols=(int)Math.ceil((getWidth()-gx)/step);
        int rows=(int)Math.ceil((getHeight()-gy)/step);
        if(bins.length<cols*rows){
            bins=new Cell[cols*rows];
            for(int i=0;i<bins.length;i++)bins[i]=new Cell();
        }
        for(int i=0;i<cols*rows;i++)bins[i].clear();
        for(int i=0;i<points.size();i++){
            if(!Double.isFinite(camera.x[i]))continue;
            int x=(int)Math.floor((sx(i)-gx)/step),y=(int)Math.floor((sy(i)-gy)/step);
            if(x>=0 && x<cols && y>=0 && y<rows)bins[y*cols+x].add(colorBand(points.get(i)));
        }
        c.save();
        if(indoor)c.clipRect(floor);
        pen.setTypeface(mono);
        pen.setTextAlign(Paint.Align.CENTER);
        pen.setTextSize(dp(11));
        for(int i=0;i<cols*rows;i++){
            Cell b=bins[i];
            if(b.count==0)continue;
            float x=gx+(i%cols)*step,y=gy+(i/cols)*step;
            pen.setColor(COLORS[b.band()]);
            pen.setAlpha(215);
            c.drawRoundRect(x+dp(1),y+dp(1),x+step-dp(1),y+step-dp(1),dp(3),dp(3),pen);
            if(b.count>1){
                pen.setColor(INK);
                c.drawText(b.count<1000?String.valueOf(b.count):"999+",x+step/2,y+step/2+dp(4),pen);
            }
        }
        c.restore();
    }

    private void drawEmpty(Canvas c,float x,float y){
        pen.setTypeface(bold);
        pen.setTextAlign(Paint.Align.CENTER);
        if(indoor){
            pen.setTextSize(dp(13));
            String hint="Tap to place a reading";
            float half=pen.measureText(hint)/2+dp(12);
            plate(c,x-half,y-dp(16),x+half,y+dp(16));
            pen.setColor(WHITE);
            c.drawText(hint,x,y+dp(5),pen);
            return;
        }
        // A hollow locator inside four registration marks, distinct from a recorded fix.
        c.save();
        c.translate(x,y-dp(26));
        c.scale(density,density);
        pen.setColor(0xe5092f41);
        c.drawCircle(0,0,33,pen);
        pen.setStyle(Paint.Style.STROKE);
        pen.setStrokeWidth(1);
        pen.setColor(0xff286073);
        c.drawCircle(0,0,33,pen);
        pen.setColor(0xff339196);
        for(int i=0;i<4;i++){
            c.drawArc(-25,-25,25,25,12,66,false,pen);
            c.drawLine(0,-39,0,-22,pen);
            c.rotate(90);
        }
        symbol.rewind();
        symbol.moveTo(0,15);
        symbol.cubicTo(-3,11,-11,3,-11,-4);
        symbol.cubicTo(-11,-18.7f,11,-18.7f,11,-4);
        symbol.cubicTo(11,3,3,11,0,15);
        symbol.close();
        pen.setStrokeWidth(2);
        pen.setColor(CYAN);
        c.drawPath(symbol,pen);
        c.drawCircle(0,-4,4,pen);
        pen.setStyle(Paint.Style.FILL);
        c.restore();
        pen.setTextSize(dp(18));
        pen.setColor(WHITE);
        c.drawText("No readings yet",x,y+dp(39),pen);
        pen.setTypeface(mono);
        pen.setColor(0xffb5cdd9);
        pen.setTextSize(dp(11.5f));
        c.drawText(Recorder.active==0?"Start mapping to trace your route":"Waiting for a precise GPS fix",x,y+dp(60),pen);
    }

    private void drawHold(Canvas c,int w,int h){
        String label=repeat==null?"Release to measure":"Release to repeat";
        float x=w*.5f,y=downY<h*.5f?h-dp(27):dp(27);
        pen.setTypeface(bold);
        pen.setTextAlign(Paint.Align.CENTER);
        pen.setTextSize(dp(13));
        float half=pen.measureText(label)/2+dp(12);
        plate(c,x-half,y-dp(16),x+half,y+dp(16));
        pen.setColor(WHITE);
        c.drawText(label,x,y+dp(5),pen);
    }

    private void plate(Canvas c,float left,float top,float right,float bottom){
        pen.setColor(0xf2092f41);
        c.drawRoundRect(left,top,right,bottom,dp(3),dp(3),pen);
        pen.setColor(0xff326378);
        pen.setStrokeWidth(Math.max(1,dp(.8f)));
        pen.setStyle(Paint.Style.STROKE);
        c.drawRoundRect(left,top,right,bottom,dp(3),dp(3),pen);
        pen.setStyle(Paint.Style.FILL);
    }

    private void drawCompass(Canvas c,float x,float y){
        plate(c,x-dp(14),y-dp(17),x+dp(14),y+dp(17));
        symbol.rewind();
        symbol.moveTo(x,y-dp(12));
        symbol.lineTo(x+dp(6),y+dp(1));
        symbol.lineTo(x,y-dp(2));
        symbol.lineTo(x-dp(6),y+dp(1));
        symbol.close();
        pen.setColor(CYAN);
        c.drawPath(symbol,pen);
        pen.setColor(WHITE);
        pen.setTypeface(mono);
        pen.setTextSize(dp(11));
        pen.setTextAlign(Paint.Align.CENTER);
        c.drawText("N",x,y+dp(12),pen);
    }

    private void drawScale(Canvas c,float left,float bottom){
        double mPerPx=camera.metersPerWorld()/camera.scale;
        double target=mPerPx*Math.min(dp(65),getWidth()*.25);
        double unit=Math.pow(10,Math.floor(Math.log10(target)));
        double distance=unit*(target/unit>=5?5:target/unit>=2?2:1);
        String label=distance>=1000?Math.round(distance/1000)+" km":
                distance>=1?Math.round(distance)+" m":Math.round(distance*100)+" cm";
        float length=(float)(distance/mPerPx);
        pen.setTypeface(mono);
        pen.setTextSize(dp(11));
        pen.setTextAlign(Paint.Align.LEFT);
        plate(c,left,bottom-dp(32),left+Math.max(length,pen.measureText(label))+dp(16),bottom);
        pen.setColor(WHITE);
        left+=dp(8);
        bottom-=dp(7);
        c.drawText(label,left,bottom-dp(7),pen);
        pen.setColor(CYAN);
        pen.setStrokeWidth(dp(1.25f));
        c.drawLine(left,bottom,left+length,bottom,pen);
        c.drawLine(left+length/2,bottom,left+length/2,bottom-dp(2),pen);
        c.drawLine(left,bottom,left,bottom-dp(4),pen);
        c.drawLine(left+length,bottom,left+length,bottom-dp(4),pen);
    }

    private float downX,downY,prevX,prevY;
    private double span;
    private boolean dragged=true,held;
    private Sample repeat;

    private final Runnable longPress=()->{
        if(indoor && !dragged && floor.contains(downX,downY)){
            // A hold arms a new reading. Finishing a drag or pinch must never save a pin.
            int hit=hitTest(downX,downY,false,false);
            repeat=hit<0?null:points.get(hit);
            held=true;
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
            invalidate();
        }
    };

    private void cancelTouch(){
        removeCallbacks(longPress);
        dragged=true;
        if(held){
            held=false;
            repeat=null;
            invalidate();
        }
    }

    private void place(float x,float y){
        if(listener!=null && floor.contains(x,y)){
            listener.place((x-floor.left)/floor.width(),(y-floor.top)/floor.height());
        }
    }

    private int hitTest(float x,float y,boolean byCell,boolean cycle){
        if(camera.count!=points.size())updateProjection();
        double spacing=step();
        float cell=(float)spacing,gx=gridOrigin(camera.cx,getWidth(),spacing),gy=gridOrigin(camera.cy,getHeight(),spacing);
        double best=byCell?Double.POSITIVE_INFINITY:dp(indoor?14:22);
        int hit=-1;
        int last=cycle && lastHit!=null?points.indexOf(lastHit):-1;
        boolean repeatCell=false;
        int previous=-1,latest=-1;
        for(int i=0;i<points.size();i++){
            if(!Double.isFinite(camera.x[i]))continue;
            float px=sx(i),py=sy(i);
            if(byCell){
                if(Math.floor((px-gx)/cell)!=Math.floor((x-gx)/cell) ||
                   Math.floor((py-gy)/cell)!=Math.floor((y-gy)/cell))continue;
                if(i==last)repeatCell=true;
                if(i<last)previous=i;
                latest=i;
            }
            double d=Math.hypot(x-px,y-py);
            if(d<=best){ hit=i; best=d; }
        }
        // A cell can hide multiple distinct positions. Continue through only its readings.
        if(repeatCell)return previous<0?latest:previous;
        // Repeated taps cycle through coincident measurements, starting with the latest.
        if(!byCell && hit>=0 && last>=0 && Math.hypot(sx(hit)-sx(last),sy(hit)-sy(last))<=dp(2)){
            for(int j=1;j<=points.size();j++){
                int i=(last+points.size()-j)%points.size();
                if(Math.hypot(sx(hit)-sx(i),sy(hit)-sy(i))<=dp(2)){ hit=i; break; }
            }
        }
        return hit;
    }

    private void tap(float x,float y){
        if(tiles!=null && tiles.link(x,y))return;
        if(held){
            lastHit=null;
            if(repeat!=null && listener!=null)listener.place(repeat.x,repeat.y);
            else place(x,y);
            return;
        }
        if(focused!=null && focusIndex<points.size() && points.get(focusIndex)==focused &&
                Math.hypot(sx(focusIndex)-x,sy(focusIndex)-y)<=dp(14)){
            lastHit=focused;
            focused=null;
            if(listener!=null)listener.select(lastHit);
            invalidate();
            return;
        }
        int hit=hitTest(x,y,heat,true);
        if(hit<0){
            if(indoor)place(x,y);
            return;
        }
        lastHit=points.get(hit);
        if(listener!=null)listener.select(lastHit);
    }

    @Override public boolean performClick(){
        super.performClick();
        if(!dragged)tap(downX,downY);
        return true;
    }

    private void capturePan(){
        if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
    }

    private boolean canScrollPage(){
        for(ViewParent parent=getParent();parent!=null;parent=parent.getParent()){
            if(parent instanceof View){
                View view=(View)parent;
                if(view.canScrollVertically(1) || view.canScrollVertically(-1))return true;
            }
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent event){
        int action=event.getActionMasked();
        float x=event.getX(),y=event.getY();
        int n=event.getPointerCount();
        switch(action){
            case MotionEvent.ACTION_DOWN:
                cancelTouch();
                downX=prevX=x;
                downY=prevY=y;
                dragged=false;
                span=0;
                if(indoor)postDelayed(longPress,ViewConfiguration.getLongPressTimeout());
                // Even when its content fits, a ScrollView can intercept the first move.
                if(manual || !canScrollPage())capturePan();
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
                cancelTouch();
                capturePan();
                span=0;
                if(action==MotionEvent.ACTION_POINTER_DOWN && n==2){
                    span=Math.hypot(x-event.getX(1),y-event.getY(1));
                    prevX=(x+event.getX(1))/2;
                    prevY=(y+event.getY(1))/2;
                }
                if(action==MotionEvent.ACTION_POINTER_UP && n==2){
                    prevX=event.getX(1-event.getActionIndex());
                    prevY=event.getY(1-event.getActionIndex());
                }
                return true;
            case MotionEvent.ACTION_MOVE:
                if(!dragged && Math.hypot(x-downX,y-downY)<slop)return true;
                cancelTouch();
                if(!manual && n==1 && Math.abs(y-downY)>Math.abs(x-downX) && canScrollPage())return true;
                capturePan();
                if(n>=2){
                    double current=Math.hypot(x-event.getX(1),y-event.getY(1));
                    x=(x+event.getX(1))/2;
                    y=(y+event.getY(1))/2;
                    if(span>0 && current>0)dragTo(x,y,current/span);
                    span=current;
                }else dragTo(x,y,1);
                prevX=x;
                prevY=y;
                return true;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP:
                if(action==MotionEvent.ACTION_UP && !dragged && Math.hypot(x-downX,y-downY)<slop)performClick();
                cancelTouch();
                return true;
            default:
                return true;
        }
    }

    private void dragTo(float x,float y,double factor){
        float cx=getWidth()/2f,cy=getHeight()/2f;
        move(prevX-cx,prevY-cy,x-cx,y-cy,factor);
    }
}
