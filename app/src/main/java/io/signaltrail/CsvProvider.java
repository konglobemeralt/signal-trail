package io.signaltrail;

import android.content.*;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.os.SystemClock;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;
import java.util.List;

/** Only random, short-lived CSV snapshots in a dedicated private directory. */
public final class CsvProvider extends ContentProvider {
    static final String MAP="se.astazero.connectivitymap.local";
    private static final long TTL=3600000;
    private static File folder(Context c){return new File(c.getCacheDir(),"handoff");}

    static Intent create(Context c,List<Sample> points)throws IOException {
        File dir=folder(c);
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException();
        sweep(c);
        File file=new File(dir,java.util.UUID.randomUUID()+".csv");
        try(Writer out=new BufferedWriter(new OutputStreamWriter(new FileOutputStream(file),"UTF-8"))){
            Survey.export(points,false,0,true,out);
        }catch(IOException|RuntimeException e){file.delete();throw e;}
        Uri uri=Uri.parse("content://io.signaltrail.csv/"+file.getName());
        try{
            PendingIntent alarm=cleanupIntent(c,uri,0);
            c.getSystemService(AlarmManager.class).set(AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime()+TTL,alarm);
        }catch(RuntimeException e){file.delete();throw e;}
        return new Intent(Intent.ACTION_VIEW).setPackage(MAP).setDataAndType(uri,"text/csv")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    }

    private static PendingIntent cleanupIntent(Context c,Uri uri,int flags){
        Intent intent=new Intent(c,Cleanup.class).setData(uri);
        return PendingIntent.getBroadcast(c,0,intent,flags|PendingIntent.FLAG_IMMUTABLE);
    }

    public static final class Cleanup extends BroadcastReceiver {
        @Override public void onReceive(Context c,Intent intent){
            discard(c,intent.getData());
        }
    }

    static void discard(Context c,Uri uri){
        File file=snapshot(c,uri);
        if(file==null)return;
        file.delete();
        PendingIntent alarm=cleanupIntent(c,uri,PendingIntent.FLAG_NO_CREATE);
        if(alarm!=null){
            c.getSystemService(AlarmManager.class).cancel(alarm);
            alarm.cancel();
        }
    }

    private static void sweep(Context c){
        File[] old=folder(c).listFiles();
        if(old!=null)for(File f:old)if(expired(f))f.delete();
    }

    private static boolean expired(File f){
        long age=System.currentTimeMillis()-f.lastModified();
        return age<0||age>=TTL;
    }
    private static File snapshot(Context c,Uri uri){
        if(uri==null||!"io.signaltrail.csv".equals(uri.getAuthority()))return null;
        String path=uri.getPath();
        if(path==null||!path.matches("/[0-9a-f-]{36}\\.csv"))return null;
        return new File(folder(c),path.substring(1));
    }
    private File resolve(Uri uri){
        File f=snapshot(getContext(),uri);
        if(f==null)return null;
        return f.isFile()&&!expired(f)?f:null;
    }
    public boolean onCreate(){sweep(getContext());return true;}
    public String getType(Uri uri){return "text/csv";}
    public ParcelFileDescriptor openFile(Uri uri,String mode)throws FileNotFoundException{
        File file=resolve(uri);
        if(file==null||!"r".equals(mode))throw new FileNotFoundException();
        return ParcelFileDescriptor.open(file,ParcelFileDescriptor.MODE_READ_ONLY);
    }
    public Cursor query(Uri uri,String[] columns,String where,String[] args,String order){
        File file=resolve(uri);
        if(file==null)return null;
        if(columns==null)columns=new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE};
        MatrixCursor cursor=new MatrixCursor(columns);
        MatrixCursor.RowBuilder row=cursor.newRow();
        for(String col:columns){
            if(OpenableColumns.SIZE.equals(col))row.add(file.length());
            else row.add(OpenableColumns.DISPLAY_NAME.equals(col)?"signal-trail.csv":null);
        }
        return cursor;
    }
    public Uri insert(Uri u,ContentValues v){throw new UnsupportedOperationException();}
    public int update(Uri u,ContentValues v,String s,String[] a){throw new UnsupportedOperationException();}
    public int delete(Uri u,String s,String[] a){throw new UnsupportedOperationException();}
}
