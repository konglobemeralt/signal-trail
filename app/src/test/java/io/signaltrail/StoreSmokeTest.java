package io.signaltrail;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import android.content.Context;
import android.os.*;
import java.util.*;
import java.io.*;
@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={29,35})
public class StoreSmokeTest {
  Context ctx=RuntimeEnvironment.getApplication();
  private static byte[] record(double lat, long time, int cell)throws Exception{
    ByteArrayOutputStream buf=new ByteArrayOutputStream();
    DataOutputStream d=new DataOutputStream(buf);
    d.writeDouble(lat);d.writeDouble(0.12);d.writeFloat(5);d.writeLong(time);d.writeInt(-50);d.writeInt(cell);d.writeUTF("4G");
    return buf.toByteArray();
  }
  @Test public void brokenImportThenDeletion()throws Exception{
    try(FileOutputStream fw=ctx.openFileOutput("trail",0)){
      fw.write(record(51.5,123,-82));fw.write(record(51.6,456,-90),0,16);fw.write(record(51.7,789,-100));
    }
    try(Store store=new Store(ctx)){
      assertEquals(1,store.trips().size());
      long id=store.trips().get(0).id;
      List<Sample> imported=store.load(id);
      assertEquals(2,imported.size());assertEquals(123,imported.get(0).time);assertEquals(-100,imported.get(1).lte);
      assertTrue(ctx.getFileStreamPath("trail").exists());
      store.delete(id);assertFalse(ctx.getFileStreamPath("trail").exists());
    }
    try(Store store=new Store(ctx)){assertEquals(0,store.trips().size());}
  }
  @Test public void cleanImport()throws Exception{
    try(FileOutputStream fw=ctx.openFileOutput("trail",0)){fw.write(record(51.5,123,-82));}
    try(Store store=new Store(ctx)){assertEquals(1,store.trips().size());assertFalse(ctx.getFileStreamPath("trail").exists());}
    try(Store store=new Store(ctx)){assertEquals(1,store.trips().size());}
  }
  @Test public void newTrips(){
    long id,indoor;
    try(Store store=new Store(ctx)){
      assertEquals(0,store.trips().size());id=store.create("park",false);indoor=store.create("home",true);
      Sample s=new Sample();s.time=888;s.wifi=-65;s.lte=-99;s.nr=-70;s.cellAge=12;s.latency=50;s.internet=Sample.VALIDATED;s.lat=50;s.lon=2;
      store.add(id,s);s.lat=51;s.nr=0;s.internet=Sample.PORTAL;store.add(id,s);
      s.x=.3;s.y=.4;store.add(indoor,s);
      store.rename(indoor,"home 2");
    }
    try(Store store=new Store(ctx)){
      assertEquals(2,store.trips().size());
      assertEquals(2,store.trips().get(1).count);
      assertTrue(store.trips().get(0).indoor);
      assertEquals("home 2",store.trips().get(0).name);
      assertEquals(.3,store.load(indoor).get(0).x,.00001);
      assertEquals(-70,store.load(id).get(0).nr);assertEquals(-99,store.load(id).get(0).lte);
      assertEquals(Sample.VALIDATED,store.load(id).get(0).internet);
      assertEquals(1,store.load(id,1).size());assertEquals(51,store.load(id,1).get(0).lat,.00001);
      store.delete(id);assertTrue(store.load(id).isEmpty());assertEquals(1,store.load(indoor).size());
      try{store.add(id,new Sample());fail("orphaned samples allowed");}catch(android.database.sqlite.SQLiteConstraintException expected){}
    }
  }
  @Test public void radioCanRead(){Sample s=new Sample();Radio.read(ctx,s);System.out.println("SDK "+Build.VERSION.SDK_INT+" "+s.network+" "+s.internet+" "+s.cellState+" "+s.wifiState);assertNotNull(s.internet);}
}
