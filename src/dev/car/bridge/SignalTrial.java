package dev.car.bridge;

import java.util.*;

/** Local A/B/A correlation, no automatic signal assignment. One session per input. */
final class SignalTrial {
    private static final class Entry {
        final byte[] bytes;final long at;
        Entry(byte[] b,long t){bytes=b.clone();at=t;}
    }
    private final Map<String,Entry> next=new TreeMap<>();
    private Map<String,Entry> a,b;
    private int stage;
    volatile String result="";
    synchronized void observe(String key,byte[] bytes,long at){
        if(stage<3&&bytes.length>0&&bytes.length<=255)next.put(key,new Entry(bytes,at));
    }
    synchronized void reset(){a=b=null;next.clear();stage=0;result="";}
    synchronized int stage(){return stage;}
    synchronized boolean mark(long now){
        if(stage==3)return false;
        next.values().removeIf(v->now<v.at||now-v.at>10000);
        if(next.isEmpty())return false;
        if(stage==0)a=new TreeMap<>(next);
        else if(stage==1)b=new TreeMap<>(next);
        else{
            StringBuilder lines=new StringBuilder();
            int count=0;
            for(String key:a.keySet()){
                Entry x=a.get(key),y=b.get(key),z=next.get(key);
                if(y==null||z==null||x.bytes.length!=y.bytes.length||x.bytes.length!=z.bytes.length)continue;
                for(int i=0;i<x.bytes.length;i++){
                    int mask=(x.bytes[i]^y.bytes[i])&~(x.bytes[i]^z.bytes[i])&255;
                    if(mask!=0&&++count<=32)lines.append(String.format(Locale.US,
                        "%s   byte %d   mask 0x%02X   %02X > %02X > %02X\n",
                        key,i,mask,x.bytes[i]&255,y.bytes[i]&255,z.bytes[i]&255));
                }
            }
            result=count==0?"No matching bit changes. Check that the same message arrived in all three steps.":
                "Candidate changes only. Repeat to confirm. Bytes start at 0.\n\n"+lines+(count>32?"More matches omitted.":"");
            a=b=null;
        }
        stage++;next.clear();return true;
    }
}
