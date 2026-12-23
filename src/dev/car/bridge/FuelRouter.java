package dev.car.bridge;

import java.util.*;

/**
 * Fuel from every way the unit offers, published as car/fuel_range_km and car/fuel_avg_l100.
 * Ways, best first: the car service (icar), numbers learned from the CAN box, Car Info's trip screen
 * (kmroil_toyota: Cruising Range and Average), then any other source that reports them.
 * A way is proven once its number has changed (a live reading, not a fixed setting). The first proven way is
 * saved and used from then on; a better-ranked proven way replaces it; others only cover while it is silent.
 * Tank level in % and litres keep their own direct path (OBD, car service) through Unified.
 */
final class FuelRouter {
    static final String SRC="fuel";
    static final String RANGE="fuel.range_km",AVG="fuel.avg_l100";
    static final List<String> RANK=Arrays.asList("icar","learned","screen");
    static final long FRESH=120000; // range and average change slowly; Car Info refreshes them every few seconds
    static final NumberLearner rangeLearner=new NumberLearner("range"),avgLearner=new NumberLearner("avg");
    private static final Map<String,Way> ways=new HashMap<>();
    private static final class Way{
        final Map<String,Long> at=new HashMap<>();final Map<String,Double> v=new HashMap<>();final Map<String,Set<Double>> seen=new HashMap<>();
        String saved;boolean loaded;
    }
    static int rank(String m){int i=RANK.indexOf(m);return i>=0?i:50;}
    static boolean plausible(String key,double v){
        return RANGE.equals(key)?v>=0&&v<=2000:AVG.equals(key)&&v>0&&v<=40;
    }
    /** {method, value, why} for one key, or null. */
    static synchronized String[] decide(String key,long now){
        Way w=ways.computeIfAbsent(key,k->new Way());
        if(!w.loaded){FlowRouter.Store s=FlowRouter.store;if(s!=null){w.loaded=true;String m=s.get("fuel."+key);if(m!=null&&!m.isEmpty())w.saved=m;}}
        String best=null;
        for(String m:w.v.keySet())if(proven(w,m)&&live(w,m,now)&&(w.saved==null||rank(m)<rank(w.saved))&&(best==null||rank(m)<rank(best)))best=m;
        if(best!=null&&!best.equals(w.saved)){w.saved=best;FlowRouter.Store s=FlowRouter.store;if(s!=null)s.put("fuel."+key,best);}
        if(w.saved!=null&&live(w,w.saved,now))return new String[]{w.saved,String.valueOf(w.v.get(w.saved)),"saved"};
        String cover=null;
        for(String m:w.v.keySet())if(live(w,m,now)&&(cover==null||(proven(w,m)!=proven(w,cover)?proven(w,m):rank(m)<rank(cover))))cover=m;
        return cover==null?null:new String[]{cover,String.valueOf(w.v.get(cover)),w.saved==null?"trying":"covering for "+w.saved};
    }
    private static boolean proven(Way w,String m){Set<Double> s=w.seen.get(m);return s!=null&&s.size()>=2;}
    private static boolean live(Way w,String m,long now){Long t=w.at.get(m);return t!=null&&now>=t&&now-t<=FRESH;}
    static synchronized boolean note(String method,String key,double v,long now){
        if(method==null||!plausible(key,v))return false;
        Way w=ways.computeIfAbsent(key,k->new Way());
        w.at.put(method,now);w.v.put(method,v);w.seen.computeIfAbsent(method,k->new HashSet<>()).add(v);
        return true;
    }
    /** Called for every stored sample (outside the Sensors lock). */
    static void observe(Sensors.Sample s){
        if(s==null||s.value==null||Unified.SRC.equals(s.source)||SRC.equals(s.source))return;
        if(!RANGE.equals(s.key)&&!AVG.equals(s.key))return;
        double v;
        try{v=Double.parseDouble(String.valueOf(s.value));}catch(NumberFormatException e){return;}
        if(!note(s.source,s.key,v,s.tick))return;
        String[] d=decide(s.key,s.tick);
        if(d==null)return;
        String car=RANGE.equals(s.key)?"fuel_range_km":"fuel_avg_l100";
        Sensors.put(new Sensors.Sample(Unified.SRC,car,Double.parseDouble(d[1]),RANGE.equals(s.key)?"km":"L/100km",SRC+"/"+d[0],null,"vendor"));
        Sensors.status(SRC,"Range from "+FlowRouter.label(d[0])+" ("+d[2]+")");
    }
    /** Box messages: give the learned range/average, if a rule exists. Returns samples to publish. */
    static List<Sensors.Sample> learned(String key,byte[] b,long now,String hex){
        List<Sensors.Sample> out=new ArrayList<>();
        Double r=rangeLearner.feed(key,b,now),a=avgLearner.feed(key,b,now);
        if(r!=null)out.add(new Sensors.Sample("learned",RANGE,r,"km",key,hex,"vendor"));
        if(a!=null)out.add(new Sensors.Sample("learned",AVG,a,"L/100km",key,hex,"vendor"));
        return out;
    }
    static synchronized String report(long now){
        StringBuilder b=new StringBuilder();
        for(String key:new String[]{RANGE,AVG}){
            Way w=ways.get(key);
            b.append(RANGE.equals(key)?"Range":"Average").append(" · saved: ").append(w==null||w.saved==null?"none yet":FlowRouter.label(w.saved)).append('\n');
            if(w!=null)for(String m:w.v.keySet())b.append("  ").append(FlowRouter.label(m)).append(": ").append(w.v.get(m))
                .append(proven(w,m)?"  · proven":"  · waiting for a change").append('\n');
        }
        String rr=rangeLearner.rule(),ar=avgLearner.rule();
        b.append("Learned box fields: range ").append(rr==null?"none yet":rr).append(", average ").append(ar==null?"none yet":ar).append('\n');
        return b.toString();
    }
    static synchronized void forget(){
        for(Map.Entry<String,Way> e:ways.entrySet()){FlowRouter.Store s=FlowRouter.store;if(s!=null)s.put("fuel."+e.getKey(),"");}
        ways.clear();
        for(String k:new String[]{RANGE,AVG}){FlowRouter.Store s=FlowRouter.store;if(s!=null)s.put("fuel."+k,"");Way w=new Way();w.loaded=true;ways.put(k,w);}
        rangeLearner.forget();avgLearner.forget();
    }
    /** Tests only. */
    static synchronized void reset(){ways.clear();rangeLearner.reset();avgLearner.reset();}

    /** Car Info's "Cruising Range" label in every language its APK carries (layout kmroil_toyota, id textView3). */
    static final Set<String> RANGE_LABELS=new HashSet<>(Arrays.asList("cruising range","số dặm lái xe liên tục","gamme de croisière",
        "seyir menzili","rango de crucero","escala cruzando","可连续行驶里程","可連續行駛里程"));
    /** The trip screen's texts by view id → {range km, average L/100km}; NaN where missing. Null if not that screen. */
    static double[] fromScreen(Map<String,String> text){
        String label=text.get("textView3");
        if(label==null||!RANGE_LABELS.contains(label.trim().toLowerCase(Locale.ROOT)))return null;
        double r=parse(text.get("textView6"),true),a=parse(text.get("textView8"),false);
        return new double[]{plausible(RANGE,r)?r:Double.NaN,plausible(AVG,a)?a:Double.NaN};
    }
    /** "520 km", "323mile", "5.6L/100km", "17.8 km/L", "42 MPG" → km or L/100km; NaN when unreadable. */
    static double parse(String text,boolean range){
        if(text==null)return Double.NaN;
        String t=text.trim().toLowerCase(Locale.US).replace(',','.');
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("[0-9]+(\\.[0-9]+)?").matcher(t);
        if(!m.find())return Double.NaN;
        double n=Double.parseDouble(m.group());
        if(range)return t.contains("mile")||t.contains("mi")&&!t.contains("min")?n*1.609344:n;
        if(t.contains("mpg"))return n>0?235.215/n:Double.NaN;
        if(t.contains("km/l"))return n>0?100/n:Double.NaN;
        return n;
    }
}
