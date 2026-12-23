package dev.car.bridge;

import java.util.*;

/**
 * Hybrid power flow from every way this unit offers, published as one row: car/energy_flow.
 * Ways, best first: the ICar car service, frames learned from the CAN box, Car Info's own energy screen,
 * any other source that reports a flow, and last an engine on/off guess from OBD rpm and speed.
 * The first way that proves itself live (two different flow states) is saved and used from then on.
 * A better-ranked way that later proves itself replaces it. Other ways only cover while the saved one is silent.
 * Pure Java (desktop tested). Never calls Sensors while holding its own lock.
 */
final class FlowRouter {
    private FlowRouter(){}
    static final String SRC="flow",KEY="energy.flow",SAVED="flow.method";
    static final Set<String> NAMES=new HashSet<>(Arrays.asList("idle","electric","petrol","both","regen","engine_charge"));
    /** Rank for choosing. Unknown sources rank after these, OBD last. */
    static final List<String> RANK=Arrays.asList("icar","learned","screen");
    /** How long a way's last reading counts as live. */
    static final long FRESH=3000;

    interface Store{String get(String key);void put(String key,String value);}
    static volatile Store store;

    private static final Map<String,Long> at=new HashMap<>();
    private static final Map<String,String> value=new HashMap<>();
    private static final Map<String,Set<String>> states=new HashMap<>();
    private static String saved;private static boolean loaded;
    private static double rpm=Double.NaN,kmh=Double.NaN;private static long rpmAt=-1,kmhAt=-1;

    static int rank(String method){
        int i=RANK.indexOf(method);
        return i>=0?i:"obd".equals(method)?100:50;
    }
    /** Engine on/off from OBD. It cannot tell regeneration, so it never says regen. */
    static String fromObd(double rpm,double kmh){
        if(!Double.isFinite(rpm)||!Double.isFinite(kmh)||rpm<0||kmh<0)return null;
        if(rpm>=400)return "petrol";
        if(rpm<100)return kmh>=3?"electric":kmh<1?"idle":null;
        return null;
    }

    /** The way a sample speaks for, or null. */
    static String method(String source,String key){
        if(source==null||key==null||SRC.equals(source)||Unified.SRC.equals(source))return null;
        if(KEY.equals(key))return source;
        return null;
    }

    /** One decision: which way to use now. Returned as {method, flow, why} or null. */
    static synchronized String[] decide(long now){
        load();
        String best=null;
        // A better-ranked way that proved itself replaces the saved one.
        for(String m:value.keySet())if(proven(m)&&live(m,now)&&(saved==null||rank(m)<rank(saved))&&(best==null||rank(m)<rank(best)))best=m;
        if(best!=null&&!best.equals(saved)&&!"obd".equals(best)){saved=best;Store s=store;if(s!=null)s.put(SAVED,best);}
        if(saved!=null&&live(saved,now))return new String[]{saved,value.get(saved),"saved"};
        String cover=null;
        for(String m:value.keySet())if(live(m,now)&&(cover==null||better(m,cover)))cover=m;
        if(cover==null)return null;
        return new String[]{cover,value.get(cover),saved==null?"trying":"covering for "+saved};
    }
    private static boolean better(String a,String b){
        if(proven(a)!=proven(b))return proven(a);
        return rank(a)<rank(b);
    }
    private static boolean proven(String m){Set<String> s=states.get(m);return s!=null&&s.size()>=2;}
    private static boolean live(String m,long now){Long t=at.get(m);return t!=null&&now>=t&&now-t<=FRESH;}
    private static void load(){
        if(loaded)return;
        Store s=store;if(s==null)return;
        loaded=true;String m=s.get(SAVED);if(m!=null&&!m.isEmpty())saved=m;
    }

    /** Records one reading for a way. Returns true when it was a valid flow. */
    static synchronized boolean note(String method,String flow,long now){
        if(method==null||flow==null||!NAMES.contains(flow))return false;
        at.put(method,now);value.put(method,flow);
        states.computeIfAbsent(method,k->new HashSet<>()).add(flow);
        return true;
    }
    static synchronized void obd(String key,Object v,long now){
        double n;
        try{n=Double.parseDouble(String.valueOf(v));}catch(NumberFormatException e){return;}
        if("rpm".equals(key)){rpm=n;rpmAt=now;}else if("speed".equals(key)){kmh=n;kmhAt=now;}else return;
        if(now-rpmAt>FRESH||now-kmhAt>FRESH)return;
        String f=fromObd(rpm,kmh);
        if(f!=null){at.put("obd",now);value.put("obd",f);states.computeIfAbsent("obd",k->new HashSet<>()).add(f);}
    }

    /** Called for every sample after it is stored. Publishes car/energy_flow when the sample feeds a way. */
    static void observe(Sensors.Sample s){
        if(s==null)return;
        long now=s.tick;
        if("obd".equals(s.source)&&("rpm".equals(s.key)||"speed".equals(s.key))&&s.value!=null)obd(s.key,s.value,now);
        else if(!note(method(s.source,s.key),s.value==null?null:String.valueOf(s.value),now))return;
        publish(now);
    }
    static void publish(long now){
        String[] d=decide(now);
        if(d==null)return;
        Sensors.put(new Sensors.Sample(Unified.SRC,"energy_flow",d[1],"",SRC+"/"+d[0],null,"vendor"));
        Sensors.status(SRC,"Using "+label(d[0])+" ("+d[2]+")");
    }
    static String label(String m){
        switch(m){
            case "icar":return "car service";
            case "learned":return "learned box frames";
            case "screen":return "Car Info screen";
            case "obd":return "OBD engine guess";
            default:return m;
        }
    }
    static synchronized String saved(){load();return saved;}
    static synchronized void forget(){
        saved=null;loaded=true;states.clear();at.clear();value.clear();
        Store s=store;if(s!=null)s.put(SAVED,"");
    }
    /** For the CarBridge screen: each way, its last flow, and whether it proved itself. */
    static synchronized String report(long now){
        load();
        StringBuilder b=new StringBuilder();
        b.append("Saved: ").append(saved==null?"none yet":label(saved)).append('\n');
        List<String> ms=new ArrayList<>(value.keySet());ms.sort(Comparator.comparingInt(FlowRouter::rank));
        for(String m:ms){
            Long t=at.get(m);
            b.append(label(m)).append(": ").append(value.get(m)).append(t==null?"":"  ("+Math.max(0,(now-t)/1000)+" s ago)")
             .append(proven(m)?"  · proven":"  · needs a second state").append('\n');
        }
        if(ms.isEmpty())b.append("No way has reported a flow yet.\n");
        return b.toString();
    }
    /** Tests only. */
    static synchronized void reset(){saved=null;loaded=false;store=null;at.clear();value.clear();states.clear();rpm=kmh=Double.NaN;rpmAt=kmhAt=-1;}
}
