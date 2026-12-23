package dev.car.bridge;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

/** Biggest CarBridge test: a simulated drive of Car Info log lines (Hiworld frames at 200/s plus noise, cut and
 *  merged lines), end to end through HiworldFrames into Sensors, while other threads read the table like client apps.
 *  Correctness, not just survival: every door frame carries a sequence number, the table must always show the
 *  latest one to the writer, readers may never see it go backwards or see a garbled value.
 *  Run: pwsh -NoProfile -File stress.ps1 [hours]   (default 24) */
final class BigStress {
    static int fail;
    static void expect(boolean ok,String what){if(!ok&&++fail<=20)System.out.println("FAIL "+what);}
    public static void main(String[] a) throws Exception {
        double hours=a.length>0?Double.parseDouble(a[0]):24;
        long frames=(long)(hours*3600*200);
        Random r=new Random(2013);
        String door="canlog/door_bits.candidate";
        Set<String> wanted=new HashSet<>(Collections.singletonList(door));
        AtomicLong lastSeq=new AtomicLong(-1);
        AtomicBoolean stop=new AtomicBoolean();
        AtomicLong reads=new AtomicLong(),backwards=new AtomicLong(),garbled=new AtomicLong(),readerErrors=new AtomicLong();
        // Client-style readers: poll the door row and check it is well formed and never older than before.
        List<Thread> readers=new ArrayList<>();
        for(int t=0;t<4;t++){Thread th=new Thread(()->{
            long seen=-1;
            while(!stop.get()){
                try{
                    android.database.MatrixCursor c=Sensors.snapshot(wanted);
                    for(Object[] row:c.rows){
                        if(!"door_bits.candidate".equals(row[1]))continue;
                        String v=String.valueOf(row[2]),raw=String.valueOf(row[8]);
                        if(!v.matches("[01]{8}")||raw.length()<22){garbled.incrementAndGet();continue;}
                        long seq=Long.parseLong(raw.substring(14,22),16);
                        String bits=Integer.toBinaryString(Integer.parseInt(raw.substring(12,14),16)|256).substring(1);
                        if(!bits.equals(v))garbled.incrementAndGet();
                        if(seq<seen)backwards.incrementAndGet();
                        seen=seq;reads.incrementAndGet();
                    }
                }catch(RuntimeException e){readerErrors.incrementAndGet();}
            }
        },"client"+t);th.setDaemon(true);th.start();readers.add(th);}
        // Other sources writing at the same time (broadcasts, settings poll).
        Thread other=new Thread(()->{Random q=new Random(7);while(!stop.get())
            Sensors.put(new Sensors.Sample("hcn","k"+q.nextInt(40),q.nextInt(),null,"poll",null,"vendor"));},"hcn");
        other.setDaemon(true);other.start();

        Runtime rt=Runtime.getRuntime();
        System.gc();long heap0=rt.totalMemory()-rt.freeMemory(),heapMax=0;
        long t0=System.nanoTime(),noise=0,cut=0,merged=0,doors=0,accepted=0;
        long[] lat=new long[100000];int nl=0;
        int[] cmds={0x11,0x12,0x31,0x41,0x24,0x25,0x7f};
        StringBuilder line=new StringBuilder(200);
        for(long i=0;i<frames;i++){
            int cmd=cmds[r.nextInt(cmds.length)];
            boolean isDoor=cmd==0x12;
            line.setLength(0);line.append("rev: 5AA5");
            int extra=r.nextInt(10);
            int data=2+(isDoor?5:0)+extra; // LL counts the data bytes; frame = LL+5 with the checksum
            hex(line,data);hex(line,cmd);hex(line,0);hex(line,0);
            if(isDoor){hex(line,r.nextInt(256));long s=++doors;for(int k=24;k>=0;k-=8)hex(line,(int)(s>>k)&255);}
            for(int k=0;k<extra;k++)hex(line,r.nextInt(256));
            hex(line,r.nextInt(256)); // checksum, not validated
            String text=line.toString();
            int kind=r.nextInt(100);
            // Noise the real log can contain. Door frames are kept intact so the sequence check stays exact.
            if(!isDoor&&kind<10){text=text.substring(0,5+r.nextInt(text.length()-5));cut++;}
            else if(!isDoor&&kind<14){text=text+"5AA5";merged++;}
            long s0=System.nanoTime();
            byte[] b=HiworldFrames.fromLine(text);
            if(b!=null){accepted++;
                for(Map.Entry<String,String> e:HiworldFrames.decode(b).entrySet())
                    Sensors.put(new Sensors.Sample("canlog",e.getKey(),e.getValue(),null,"CanService log",BoxFrames.hex(b),"vendor"));}
            if((i&1023)==0&&nl<lat.length)lat[nl++]=System.nanoTime()-s0;
            if(isDoor){
                lastSeq.set(doors);
                if((doors&63)==0){
                    android.database.MatrixCursor c=Sensors.snapshot(wanted);
                    boolean ok=false;
                    for(Object[] row:c.rows)if("door_bits.candidate".equals(row[1]))
                        ok=Long.parseLong(String.valueOf(row[8]).substring(14,22),16)==doors;
                    expect(ok,"latest door frame "+doors+" not in the table");
                }
            }
            if(r.nextInt(5)==0){String junk=junk(r);noise++;
                byte[] jb=HiworldFrames.fromLine(junk);
                if(jb!=null)for(String k:HiworldFrames.decode(jb).keySet())expect(!k.startsWith("frame.0x")&&!k.startsWith("door"),"junk read as a car frame: "+junk.replace("\u0000","\\0"));}
            if(i%(frames/8+1)==0&&i>0){
                long h=rt.totalMemory()-rt.freeMemory();heapMax=Math.max(heapMax,h);
                System.out.printf(Locale.US,"  %4.1f h simulated  heap %d MB  rows %d%n",i/200.0/3600,h>>20,Sensors.snapshot().rows.size());
            }
        }
        double secs=(System.nanoTime()-t0)/1e9;
        stop.set(true);for(Thread th:readers)th.join(5000);other.join(5000);
        System.gc();long heap1=rt.totalMemory()-rt.freeMemory();
        Arrays.sort(lat,0,nl);
        int rows=Sensors.snapshot().rows.size();
        System.out.printf(Locale.US,"frames %,d (%.1f h at 200/s)  doors %,d  cut %,d  merged %,d  junk %,d  accepted %,d%n",frames,hours,doors,cut,merged,noise,accepted);
        System.out.printf(Locale.US,"throughput %,.0f lines/s (needed 200/s)  latency p50 %.1f us  p99 %.1f us  worst %.1f us%n",
            frames/secs,lat[nl/2]/1e3,lat[nl*99/100]/1e3,lat[nl-1]/1e3);
        System.out.printf(Locale.US,"readers %,d reads  backwards %d  garbled %d  errors %d%n",reads.get(),backwards.get(),garbled.get(),readerErrors.get());
        System.out.printf(Locale.US,"heap start %d MB  max %d MB  end %d MB  rows %d  malformed counted %,d%n",heap0>>20,heapMax>>20,heap1>>20,rows,HiworldFrames.malformed.get());
        expect(backwards.get()==0,"door sequence went backwards");
        expect(garbled.get()==0,"garbled door value");
        expect(readerErrors.get()==0,"reader exceptions");
        expect(reads.get()>0,"readers never saw a door row");
        expect(heap1-heap0<64L<<20,"heap grew");
        expect(rows<200,"table grew without bound: "+rows);
        System.out.println(fail==0?"BIG STRESS PASSED":"BIG STRESS FAILED ("+fail+")");
        System.exit(fail==0?0:1);
    }
    static final char[] H="0123456789ABCDEF".toCharArray();
    static void hex(StringBuilder s,int b){s.append(H[(b>>4)&15]).append(H[b&15]);}
    static String junk(Random r){
        String[] parts={"rev: ","snd: ","CanService: ","5aa5","\u0000","\r\n","ZZ"," ","٣","FF","AA55"};
        StringBuilder s=new StringBuilder();int n=r.nextInt(12);
        for(int i=0;i<n;i++)s.append(parts[r.nextInt(parts.length)]);
        return s.toString();
    }
}
