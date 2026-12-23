package dev.car.bridge;

import java.util.*;

/**
 * Car values the head unit only sends when they change (outside temperature, tyre pressures). Without a hold they
 * would look stale a minute later although they are still true, and a client app would show them only now and then.
 * The last car/... row for these keys is republished every 10 s for 6 hours after it was really received.
 * A republished row keeps its original pid behind "hold/", so it never extends its own life. Pure Java.
 */
final class CarHold {
    private CarHold(){}
    static final long HOLD_MS=6*3600_000L,EVERY_MS=10000;
    private static final class Kept{final Sensors.Sample s;final long at;Kept(Sensors.Sample x,long t){s=x;at=t;}}
    private static final Map<String,Kept> kept=new HashMap<>();
    private static long lastTick=-1;
    static boolean held(String key){return key!=null&&(key.equals("outside_temp")||key.startsWith("tyre."));}
    /** Remembers a fresh car row (called for every stored car sample). */
    static synchronized void keep(Sensors.Sample s){
        if(s==null||!Unified.SRC.equals(s.source)||!held(s.key)||s.value==null)return;
        if(s.pid!=null&&s.pid.startsWith("hold/"))return;
        kept.put(s.key,new Kept(s,s.tick));
    }
    /** Rows to republish now (at most every 10 s), dropping the ones older than 6 hours. */
    static synchronized List<Sensors.Sample> due(long now){
        List<Sensors.Sample> out=new ArrayList<>();
        if(lastTick>=0&&now-lastTick<EVERY_MS&&now>=lastTick)return out;
        lastTick=now;
        for(Iterator<Kept> it=kept.values().iterator();it.hasNext();){
            Kept k=it.next();
            if(now<k.at||now-k.at>HOLD_MS){it.remove();continue;}
            out.add(new Sensors.Sample(Unified.SRC,k.s.key,k.s.value,k.s.unit,"hold/"+k.s.pid,k.s.hex,k.s.quality,k.s.ecu));
        }
        return out;
    }
    static void tick(long now){for(Sensors.Sample s:due(now))Sensors.put(s);}
    static synchronized void reset(){kept.clear();lastTick=-1;}
    /** "25", "25.5℃", "77°F", 25 → °C; NaN when unreadable. */
    static double celsius(Object v){
        if(v==null)return Double.NaN;
        String t=String.valueOf(v).trim().replace(" ","").replace("℃","C").replace("℉","F").replace("°","").replace(',','.').toUpperCase(java.util.Locale.US);
        boolean f=t.endsWith("F");if(t.endsWith("C")||f)t=t.substring(0,t.length()-1);
        if(!t.matches("[-+]?[0-9]{1,3}(\\.[0-9]+)?"))return Double.NaN;
        double n=Double.parseDouble(t);if(f)n=(n-32)*5/9;
        return n>-50&&n<70?Math.round(n*10)/10.0:Double.NaN;
    }

}
