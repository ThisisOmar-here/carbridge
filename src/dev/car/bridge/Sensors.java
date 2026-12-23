package dev.car.bridge;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.SystemClock;
import java.util.*;
import java.util.concurrent.*;

public final class Sensors extends ContentProvider {
    static final Uri URI = Uri.parse("content://dev.car.bridge/v1/sensors");
    static final String[] COLUMNS = {"source","key","value","unit","sample_ms","age_ms","state","pid","raw_hex","ecu"};
    /** Selection value that limits a query to the "source/key" pairs given as selection arguments. */
    static final String KEYS="keys";
    private static final Map<String,Sample> data = new TreeMap<>();
    private static final Map<String,String> states = new TreeMap<>();
    static {
        states.put("jancar","Stopped");
        states.put("obd","Stopped");
    }
    static final class Sample {
        final String source, key, unit, pid, hex, quality, ecu;
        final Object value;
        final long when = System.currentTimeMillis(), tick = SystemClock.elapsedRealtime();
        Sample(String source,String key,Object value,String unit,String pid,String hex,String quality) {
            this(source,key,value,unit,pid,hex,quality,null);
        }
        Sample(String source,String key,Object value,String unit,String pid,String hex,String quality,String ecu) {
            this.source=source; this.key=key; this.value=value; this.unit=unit;
            this.pid=pid; this.hex=hex; this.quality=quality; this.ecu=ecu;
        }
        Object[] row(long now) {
            long age=now-tick;
            // Vehicle identity is a setting, not a measurement, so it never goes stale.
            String state=value!=null && age>30000 && !"vehicle".equals(source) ? "stale" : quality;
            return new Object[]{source,key,value,unit,when,age,state,pid,hex,ecu};
        }
    }
    // Change notifications let clients read right after an update instead of on a fixed timer.
    // At most one notification per 100 ms, delivered on a daemon thread.
    private static volatile Runnable notifier;
    private static boolean queued;
    private static final ScheduledExecutorService NOTIFY=Executors.newSingleThreadScheduledExecutor(r->{
        Thread t=new Thread(r,"CarBridgeNotify");t.setDaemon(true);return t;});
    /** Doors, reverse, ignition and gear: client apps hear about them at once on .../sensors/urgent (no 100 ms wait). */
    static final Uri URGENT=Uri.parse("content://dev.car.bridge/v1/sensors/urgent");
    private static volatile Runnable urgentNotifier;
    static boolean urgent(Sample s){
        String k=s.key;
        return k!=null&&(k.startsWith("door")||k.equals("reverse")||k.equals("ignition")||k.equals("gear")||k.equals("key_can_gear")||k.equals("gear_position"));
    }
    private static void changedNow() {
        Runnable n=urgentNotifier;
        if(n==null){changed();return;}
        NOTIFY.execute(()->{try{n.run();}catch(RuntimeException ignored){}});
    }
    /** Same value and unit as already stored: a refresh, not a change (no notice; a client's regular read sees it). */
    static boolean same(Sample a,Sample b){
        return a!=null&&b!=null&&java.util.Objects.equals(String.valueOf(a.value),String.valueOf(b.value))&&java.util.Objects.equals(a.unit,b.unit);
    }
    /** Speed and hybrid flow are announced even when unchanged: clients such as Darb drop them after 2-5 s without a fresh one. */
    static boolean announce(Sample old,Sample s){return "speed".equals(s.source)||"energy_flow".equals(s.key)||FlowRouter.KEY.equals(s.key)||!same(old,s);}
    private static void changed() {
        if(notifier==null || queued) return;
        queued=true;
        NOTIFY.schedule(()->{
            synchronized(Sensors.class){queued=false;}
            Runnable n=notifier;
            try{if(n!=null)n.run();}catch(RuntimeException ignored){}
        },100,TimeUnit.MILLISECONDS);
    }
    static synchronized void clear(String source,String status) {
        // A stopped source also takes away the car rows it fed, including the hybrid flow it was chosen for.
        data.values().removeIf(s->s.source.equals(source)||(Unified.SRC.equals(s.source)&&s.pid!=null&&(s.pid.startsWith(source+"/")||s.pid.equals(FlowRouter.SRC+"/"+source))));
        states.put(source,status);
        changed();
    }
    /** Drops a source and its status row entirely (tests, and sources that are never coming back). */
    static synchronized void drop(String source) {
        clear(source,"");states.remove(source);
    }
    static synchronized void status(String source,String status) {
        if(!status.equals(states.put(source,status))) changed();
    }
    static synchronized String status(String source) { return states.get(source); }
    /** Stores a sample, then lets the flow router see it outside the lock (it may publish car/energy_flow). */
    static void put(Sample s) {
        store(s);
        if(Unified.SRC.equals(s.source))CarHold.keep(s);
        else{Sample car=Unified.derive(s);if(car!=null)CarHold.keep(car);}
        FlowRouter.observe(s);
        FuelRouter.observe(s);
    }
    private static synchronized void store(Sample s) {
        boolean fresh=announce(data.get(s.source+"/"+s.key),s);
        data.put(s.source+"/"+s.key,s);
        Sample car=Unified.derive(s);
        if(car!=null){
            String k=car.source+"/"+car.key;
            if(Unified.replaces(car,data.get(k),car.tick))data.put(k,car);
        }else{
            // A failed read must retire the previous value from that same source.
            String key=Unified.key(s.source,s.key);
            if(key!=null&&Unified.invalidates(s,data.get(Unified.SRC+"/"+key)))data.remove(Unified.SRC+"/"+key);
        }
        if(!fresh)return;
        if(urgent(s))changedNow();else changed();
    }
    static synchronized MatrixCursor snapshot() { return snapshot(null); }
    /** Status rows are always included. With wanted set, only those "source/key" rows follow. */
    static synchronized MatrixCursor snapshot(Set<String> wanted) {
        MatrixCursor c=new MatrixCursor(COLUMNS);
        for(Map.Entry<String,String> s:states.entrySet())
            c.addRow(new Object[]{s.getKey(),"_status",s.getValue(),"",null,null,"status",null,null,null});
        long now=SystemClock.elapsedRealtime();
        for(Map.Entry<String,Sample> s:data.entrySet())
            if(wanted==null || wanted.contains(s.getKey())) c.addRow(s.getValue().row(now));
        return c;
    }
    public boolean onCreate(){
        notifier=()->getContext().getContentResolver().notifyChange(URI,null);
        urgentNotifier=()->getContext().getContentResolver().notifyChange(URGENT,null);
        Context app=getContext();
        Garage.publish(app);
        new Thread(()->Garage.detect(app),"CarBridgeScan").start();
        return true;
    }
    public Cursor query(Uri uri,String[] projection,String selection,String[] args,String sort) {
        if(!URI.equals(uri)) throw new IllegalArgumentException("Unknown sensor URI");
        if(KEYS.equals(selection) && args!=null) return snapshot(new HashSet<>(Arrays.asList(args)));
        return snapshot();
    }
    public String getType(Uri uri){return URI.equals(uri)?"vnd.android.cursor.dir/vnd.dev.car.bridge.sensor":null;}
    public Uri insert(Uri uri,ContentValues values){throw new UnsupportedOperationException();}
    public int delete(Uri uri,String where,String[] args){throw new UnsupportedOperationException();}
    public int update(Uri uri,ContentValues v,String where,String[] args){throw new UnsupportedOperationException();}
}
