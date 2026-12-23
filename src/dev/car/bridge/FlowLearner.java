package dev.car.bridge;

import java.util.*;

/**
 * Learns where the CAN box hides the hybrid flow, using Car Info's energy screen as the teacher.
 * While the screen shows a flow, each recent byte message (Hiworld frames, Car Info callbacks, settings values)
 * is paired with it. A byte (under a mask) whose values each point to one flow, over at least two flows,
 * becomes the rule. From then on the box messages give the flow without the screen. Pure Java (desktop tested).
 */
final class FlowLearner {
    private FlowLearner(){}
    static final int[] MASKS={0xff,0xf0,0x0f,0xe0,0x1c,0x07,0xc0,0x30,0x0c,0x03,0x80,0x40,0x20,0x10,0x08,0x04,0x02,0x01};
    static final int MAX_KEYS=32,MAX_BYTES=32,MIN_PAIRS=20,MIN_PER_FLOW=3;
    static final long PAIR_MS=1500;
    private static final class Msg{final byte[] b;final long at;Msg(byte[] x,long t){b=x.clone();at=t;}}
    private static final Map<String,Msg> latest=new LinkedHashMap<>();
    /** key|byte|mask → masked value → flow → count. */
    private static final Map<String,Map<Integer,Map<String,Integer>>> table=new HashMap<>();
    private static final Map<String,Integer> pairs=new HashMap<>();
    /** The learned rule, or null: key, byte, mask, value→flow. */
    static final class Rule{
        final String key;final int index,mask;final Map<Integer,String> map;
        Rule(String k,int i,int m,Map<Integer,String> v){key=k;index=i;mask=m;map=v;}
        String flow(String k,byte[] b){
            if(!key.equals(k)||b==null||b.length<=index)return null;
            return map.get((b[index]&255)&mask);
        }
        String encode(){
            StringBuilder s=new StringBuilder(key+"|"+index+"|"+mask);
            for(Map.Entry<Integer,String> e:new TreeMap<>(map).entrySet())s.append('|').append(e.getKey()).append('=').append(e.getValue());
            return s.toString();
        }
        static Rule decode(String s){
            if(s==null||s.isEmpty())return null;
            try{
                String[] p=s.split("\\|");
                if(p.length<5)return null;
                Map<Integer,String> m=new HashMap<>();
                for(int i=3;i<p.length;i++){int eq=p[i].indexOf('=');String f=p[i].substring(eq+1);if(!FlowRouter.NAMES.contains(f))return null;m.put(Integer.parseInt(p[i].substring(0,eq)),f);}
                return new Rule(p[0],Integer.parseInt(p[1]),Integer.parseInt(p[2]),m);
            }catch(RuntimeException e){return null;}
        }
    }
    static final String SAVED="flow.rule";
    private static Rule rule;private static boolean loaded;private static int truths;

    /** A byte message arrived. Returns the learned flow for it, or null. */
    static synchronized String feed(String key,byte[] b,long now){
        if(key==null||b==null||b.length==0)return null;
        if(latest.containsKey(key)||latest.size()<MAX_KEYS)latest.put(key,new Msg(b.length>MAX_BYTES?Arrays.copyOf(b,MAX_BYTES):b,now));
        load();
        return rule==null?null:rule.flow(key,b);
    }
    /** The screen showed this flow now: pair it with every recent message, then try to find a rule. */
    static synchronized void truth(String flow,long now){
        if(flow==null||!FlowRouter.NAMES.contains(flow))return;
        for(Map.Entry<String,Msg> e:latest.entrySet()){
            Msg m=e.getValue();
            if(now<m.at||now-m.at>PAIR_MS)continue;
            for(int i=0;i<m.b.length;i++)for(int mask:MASKS){
                String id=e.getKey()+"|"+i+"|"+mask;
                table.computeIfAbsent(id,k->new HashMap<>()).computeIfAbsent((m.b[i]&255)&mask,k->new HashMap<>()).merge(flow,1,Integer::sum);
                pairs.merge(id,1,Integer::sum);
            }
        }
        // Searching is the costly part: once every five screen readings is plenty.
        if(++truths%5!=0)return;
        Rule r=best();
        if(r!=null&&(rule==null||!r.encode().equals(rule.encode()))){rule=r;FlowRouter.Store s=FlowRouter.store;if(s!=null)s.put(SAVED,r.encode());}
    }
    /** The purest byte: every value points to one flow, at least two flows seen enough, few values. */
    static Rule best(){
        Rule out=null;double score=-1;
        for(Map.Entry<String,Map<Integer,Map<String,Integer>>> e:table.entrySet()){
            int total=pairs.getOrDefault(e.getKey(),0);
            if(total<MIN_PAIRS||e.getValue().size()<2||e.getValue().size()>12)continue;
            Map<String,Integer> perFlow=new HashMap<>();
            Map<Integer,String> map=new HashMap<>();
            int right=0;boolean thin=false;
            for(Map.Entry<Integer,Map<String,Integer>> v:e.getValue().entrySet()){
                String top=null;int n=0,sum=0;
                for(Map.Entry<String,Integer> f:v.getValue().entrySet()){sum+=f.getValue();if(f.getValue()>n){n=f.getValue();top=f.getKey();}}
                if(sum<2)thin=true;
                right+=n;map.put(v.getKey(),top);perFlow.merge(top,n,Integer::sum);
            }
            if(thin)continue;
            long flows=perFlow.values().stream().filter(n->n>=MIN_PER_FLOW).count();
            double purity=right/(double)total;
            if(flows<2||purity<.97)continue;
            // Purer first, then more flows explained, then fewer distinct values (a cleaner field).
            double s=purity*1000+flows*10-e.getValue().size()*.1;
            if(s>score){
                String[] p=e.getKey().split("\\|");
                out=new Rule(p[0],Integer.parseInt(p[1]),Integer.parseInt(p[2]),map);score=s;
            }
        }
        return out;
    }
    private static void load(){
        if(loaded)return;
        FlowRouter.Store s=FlowRouter.store;if(s==null)return;
        loaded=true;if(rule==null)rule=Rule.decode(s.get(SAVED));
    }
    static synchronized String rule(){load();return rule==null?null:rule.encode();}
    static synchronized void forget(){
        rule=null;loaded=true;truths=0;table.clear();pairs.clear();latest.clear();
        FlowRouter.Store s=FlowRouter.store;if(s!=null)s.put(SAVED,"");
    }
    /** Tests only. */
    static synchronized void reset(){truths=0;rule=null;loaded=false;table.clear();pairs.clear();latest.clear();}
}
