package io.signaltrail;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Shared color, type and original line artwork for the survey screens. */
final class Brand {
    static final int BLUE=0xff0e4e65, CYAN=0xff009ca6, ICE=0xffebf5f0,
            INK=0xff0d3443, PAPER=0xffffffff, SUB=0xff49626c, LINK=0xff006d76,
            RULE=0xffcbdedc, PLOT=0xff092f41;
    static final int[] BANDS={0xffacbfca,0xffff8279,0xffffcc5c,0xff62ebc4};

    private static Typeface font(Context c,String name,int weight,Typeface fallback){
        Resources res=c.getResources();
        int id=res.getIdentifier(name,"font",c.getPackageName());
        if(id==0)return fallback;
        try{return Typeface.create(res.getFont(id),weight,false);}
        catch(Resources.NotFoundException e){return fallback;}
    }
    static Typeface mono(Context c){return font(c,"robotomono",500,Typeface.MONOSPACE);}
    static Typeface bold(Context c){return font(c,"montserrat",700,Typeface.DEFAULT_BOLD);}
    static Typeface body(Context c){return font(c,"lato",400,Typeface.DEFAULT);}

    // A series of parallel track outlines, drawn to the available header width.
    static final class Track extends Drawable {
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        @Override public void draw(Canvas c){
            Rect b=getBounds();
            c.drawColor(BLUE);
            c.save();
            c.translate(b.left,b.top);
            c.scale(b.width()/400f,b.height()/196f);
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeWidth(1.05f);
            for(int i=0;i<9;i++){
                float r=22+i*6;
                path.reset();
                path.moveTo(420,122+r);
                path.lineTo(329,122+r);
                path.cubicTo(329-1.333f*r,122+r,329-1.333f*r,122-r,329,122-r);
                path.lineTo(339,122-r);
                float right=339+92-r;
                path.cubicTo(339+(right-339)*.55f,122-r,right,30+(right-339)*.55f,right,30);
                path.lineTo(right,-5);
                pen.setColor(i==4?0x4843dad9:0x2543dad9);
                c.drawPath(path,pen);
            }
            c.restore();
        }
        @Override public void setAlpha(int a){}
        @Override public void setColorFilter(ColorFilter f){}
        @Override public int getOpacity(){return PixelFormat.OPAQUE;}
    }

    /** 24-unit symbols keep labels readable at Android font and density scales. */
    static final class Mark extends Drawable {
        final String key;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        Mark(String key,int size,int color){
            this.key=key;
            setBounds(0,0,size,size);
            p.setColor(color);p.setStrokeWidth(1.8f);
            p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
        }
        void line(Canvas c,float x,float y,float a,float b){c.drawLine(x,y,a,b,p);}
        @Override public void draw(Canvas c){
            Rect b=getBounds();
            c.save();c.translate(b.left,b.top);c.scale(b.width()/24f,b.height()/24f);
            path.reset();p.setStyle(Paint.Style.STROKE);
            switch(key){
                case "signals":
                    line(c,3,20,3,17);line(c,9,20,9,12);
                    line(c,15,20,15,8);line(c,21,20,21,4);break;
                case "expand":
                case "collapse":
                    for(int i=0;i<4;i++){
                        if(key.equals("expand")){line(c,3,9,3,3);line(c,3,3,9,3);}
                        else{line(c,9,3,9,9);line(c,9,9,3,9);}
                        c.rotate(90,12,12);
                    }
                    break;
                case "chart":
                    line(c,3,3,3,21);line(c,3,21,22,21);
                    path.moveTo(6,15);path.lineTo(11,10);path.lineTo(15,13);
                    path.lineTo(21,5);c.drawPath(path,p);break;
                case "tools":
                    line(c,3,6,6,6);line(c,11,6,21,6);c.drawCircle(8.5f,6,2.4f,p);
                    line(c,3,17,13,17);line(c,18,17,21,17);c.drawCircle(15.5f,17,2.4f,p);break;
                case "down":
                    line(c,5,9,12,16);line(c,12,16,19,9);break;
                case "layers":
                    path.moveTo(12,2);path.lineTo(22,7);path.lineTo(12,12);
                    path.lineTo(2,7);path.close();c.drawPath(path,p);
                    for(int i=0;i<2;i++){line(c,2,12,12,17);line(c,12,17,22,12);c.translate(0,5);}break;
                case "save":
                    line(c,12,3,12,15);line(c,7,10,12,15);line(c,12,15,17,10);
                    line(c,3,15,3,21);line(c,3,21,21,21);line(c,21,21,21,15);break;
                case "list":
                    for(int i=0;i<3;i++){line(c,3,5,4,5);line(c,9,5,21,5);c.translate(0,7);}break;
                case "compare":
                    line(c,3,7,21,7);line(c,21,7,17,3);line(c,3,17,21,17);line(c,3,17,7,21);break;
                case "check":
                    line(c,3,12,9,18);line(c,9,18,21,5);break;
                case "folder":
                    path.moveTo(2,5);path.lineTo(9,5);path.lineTo(12,8);path.lineTo(22,8);
                    path.lineTo(22,20);path.lineTo(2,20);path.close();c.drawPath(path,p);
                    line(c,2,11,22,11);break;
                case "fit":
                    for(int i=0;i<4;i++){line(c,3,9,3,3);line(c,3,3,9,3);c.rotate(90,12,12);}
                    c.drawCircle(12,12,2.4f,p);break;
                case "heat":
                    for(int i=0;i<4;i++){
                        if(i==1||i==2)p.setStyle(Paint.Style.FILL);else p.setStyle(Paint.Style.STROKE);
                        c.drawRect(3,3,10,10,p);c.rotate(90,12,12);
                    }break;
                case "map":
                    path.moveTo(2,6);path.lineTo(9,3);path.lineTo(15,6);path.lineTo(22,3);
                    path.lineTo(22,18);path.lineTo(15,21);path.lineTo(9,18);path.lineTo(2,21);
                    path.close();c.drawPath(path,p);line(c,9,3,9,18);line(c,15,6,15,21);break;
                case "pause":
                    p.setStrokeWidth(3.2f);line(c,8,5,8,19);line(c,16,5,16,19);break;
                case "arrow":
                    line(c,2,12,22,12);line(c,15,5,22,12);line(c,15,19,22,12);break;
                case "speed":
                    c.drawArc(2,4,22,24,155,230,false,p);line(c,12,14,17,9);
                    c.drawCircle(12,14,1.3f,p);break;
                case "info":
                    c.drawCircle(12,12,9,p);line(c,12,11,12,16);line(c,12,7,12,7.5f);break;
                case "plus":line(c,12,4,12,20);line(c,4,12,20,12);break;
                case "minus":line(c,4,12,20,12);break;
                default:
                    p.setStyle(Paint.Style.FILL);c.drawCircle(12,12,9,p);
            }
            c.restore();
        }
        @Override public void setAlpha(int a){p.setAlpha(a);}
        @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
        @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    }
}
