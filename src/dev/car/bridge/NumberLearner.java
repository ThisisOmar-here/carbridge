package dev.car.bridge;

import java.util.*;

/**
 * Learns where the CAN box carries a number the user can see on Car Info's screen (fuel range, average
 * consumption). Each screen reading is compared with every recent byte message: a field (1 or 2 bytes, either
 * byte order, scale 1 or 0.1) that equals the screen number for at least MIN_DISTINCT different values, and never
 * disagrees more than once in twenty, becomes the rule. Then the box messages give the number with Car Info closed.
 * Pure Java (desktop tested). One instance per quantity.
 */
final class NumberLearner {
    static final int MAX_KEYS=32,MAX_BYTES=32,MIN_DISTINCT=4;
    static final long PAIR_MS=2000;
    final String name;
    NumberLearner(String n){name=n;}
    private static final class Msg{final byte[] b;final long at;Msg(byte[] x,long t){b=x.clone();at=t;}}
    private final Map<String,Msg> latest=new LinkedHashMap<>();
    /** candidate id → {hits, misses}, and the distinct screen values it matched. */
    private final Map<String,int[]> score=new HashMap<>();
    private final Map<String,Set<Double>> values=new HashMap<>();
    private String rule;private boolean loaded;

    /** Field kinds: u8, u16 big endian, u16 little endian; scales 1 and 0.1. */
    static double read(byte[] b,int i,int kind){
        if(kind==0)return i<b.length?b[i]&255:Double.NaN;
        if(i+1>=b.length)return Double.NaN;
        return kind==1?((b[i]&255)<<8)|(b[i+1]&255):((b[i+1]&255)<<8)|(b[i]&255);
    }
    static Double decode(String rule,String key,byte[] b){
        if(rule==null||rule.isEmpty())return null;
        String[] p=rule.split("\\|");
        if(p.length!=4||!p[0].equals(key))return null;
        try{
            double v=read(b,Integer.parseInt(p[1]),Integer.parseInt(p[2]));
            return Double.isFinite(v)?v*Double.parseDouble(p[3]):null;
        }catch(RuntimeException e){return null;}
    }
    synchronized Double feed(String key,byte[] b,long now){
        if(key==null||b==null||b.length==0)return null;
        if(latest.containsKey(key)||latest.size()<MAX_KEYS)latest.put(key,new Msg(b.length>MAX_BYTES?Arrays.copyOf(b,MAX_BYTES):b,now));
        load();
        return decode(rule,key,b);
    }
    /** The screen showed this number now. */
    synchronized void truth(double shown,long now){
        if(!Double.isFinite(shown)||shown<=0)return;
        for(Map.Entry<String,Msg> e:latest.entrySet()){
            Msg m=e.getValue();
            if(now<m.at||now-m.at>PAIR_MS)continue;
            for(int i=0;i<m.b.length;i++)for(int kind=0;kind<3;kind++)for(double scale:new double[]{1,.1}){
                double v=read(m.b,i,kind);
                if(!Double.isFinite(v))continue;
                String id=e.getKey()+"|"+i+"|"+kind+"|"+scale;
                boolean hit=Math.abs(v*scale-shown)<=Math.max(.051,shown*.002);
                int[] s=score.computeIfAbsent(id,k->new int[2]);
                if(hit){s[0]++;values.computeIfAbsent(id,k->new HashSet<>()).add(shown);}else s[1]++;
            }
        }
        String best=null;int bestHits=0;
        for(Map.Entry<String,int[]> e:score.entrySet()){
            int[] s=e.getValue();Set<Double> seen=values.get(e.getKey());
            if(seen==null||seen.size()<MIN_DISTINCT||s[1]*20>s[0]+s[1])continue;
            if(s[0]>bestHits){bestHits=s[0];best=e.getKey();}
        }
        if(best!=null&&!best.equals(rule)){rule=best;FlowRouter.Store st=FlowRouter.store;if(st!=null)st.put("number."+name,best);}
    }
    private void load(){
        if(loaded)return;
        FlowRouter.Store s=FlowRouter.store;if(s==null)return;
        loaded=true;if(rule==null){String r=s.get("number."+name);if(r!=null&&!r.isEmpty())rule=r;}
    }
    synchronized String rule(){load();return rule;}
    synchronized void forget(){rule=null;loaded=true;score.clear();values.clear();latest.clear();FlowRouter.Store s=FlowRouter.store;if(s!=null)s.put("number."+name,"");}
    synchronized void reset(){rule=null;loaded=false;score.clear();values.clear();latest.clear();}
}
