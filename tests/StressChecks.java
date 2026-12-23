package dev.car.bridge;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static dev.car.bridge.Checks.check;

/** Stress: hostile input, split streams, threads, long runs. Fixed seeds so a failure repeats. */
final class StressChecks {
    static void run() throws Exception {
        step("log lines");hiworld();
        step("random bytes");boxFuzz();
        step("split messages");boxSplit();
        step("switch test, many threads");trialThreads();
        step("shared table, many threads");sensorsThreads();
        step("one hour of messages");soak();
        for(String src:new String[]{"stress0","stress1","stress2","stress3","soak"})Sensors.drop(src);
    }
    /** Car Info log lines: garbage, cut, huge, lowercase, odd lengths. Never throws, never invents a reading. */
    static void hiworld(){
        check(HiworldFrames.fromLine(null)==null&&HiworldFrames.fromLine("")==null&&HiworldFrames.fromLine("rev: 5AA5")==null);
        byte[] door=HiworldFrames.fromLine("12-21 CanService: rev: 5AA50A1200008000000000000000AA");
        check(HiworldFrames.framed(door)&&HiworldFrames.command(door)==0x12);
        Map<String,String> d=HiworldFrames.decode(door);
        check(d.containsKey("frame.0x12")&&"10000000".equals(d.get("door_bits.candidate")));
        check(HiworldFrames.decode(HiworldFrames.fromLine("rev: 5aa5031100ff zz"))!=null);
        check(HiworldFrames.fromLine("rev: 5AA50A1G00")==null); // G stops it before 4 bytes
        long bad=HiworldFrames.malformed.get();
        check(HiworldFrames.fromLine("rev: 5AA5"+"F".repeat(5000))==null);
        // Edge cases: junk glued on, cut tokens and odd lengths are refused, not shortened.
        check(HiworldFrames.fromLine("5AA5FF12A")==null&&HiworldFrames.fromLine("5AA5FF12!ZZ")==null);
        check(HiworldFrames.fromLine("5AA5FF12 34").length==4&&HiworldFrames.fromLine("5AA5FF1234\r").length==5);
        check(HiworldFrames.malformed.get()==bad+3);
        check(HiworldFrames.fromLine("rev: F5AA5FF1234567890")==null&&HiworldFrames.fromLine("rev: F5AA5FF12 5AA5FF1234").length==5);
        check(HiworldFrames.decode(new byte[]{1,2,3}).containsKey("bytes"));
        check(HiworldFrames.decode(null).isEmpty()&&HiworldFrames.decode(new byte[0]).isEmpty());
        Random r=new Random(7);
        String hexd="0123456789ABCDEFabcdefXZ :-\t";
        int framed=0;
        for(int i=0;i<200_000;i++){
            StringBuilder s=new StringBuilder(r.nextBoolean()?"rev: 5AA5":"");
            for(int n=r.nextInt(80);n>0;n--)s.append(hexd.charAt(r.nextInt(hexd.length())));
            byte[] b=HiworldFrames.fromLine(s.toString());
            if(b!=null){
                check(b.length>=4&&b.length<=HiworldFrames.MAX);
                Map<String,String> m=HiworldFrames.decode(b);
                check(!m.isEmpty());
                if(HiworldFrames.framed(b))framed++;
                for(String k:m.keySet())check(k.startsWith("frame.0x")||k.equals("frame.bad_length")||k.equals("bytes")||k.equals("door_bits.candidate"));
            }
        }
        check(framed>1000);
    }
    /** Serial bytes: random noise must never throw, grow the buffer, or claim frames out of thin air too often. */
    static void boxFuzz(){
        AtomicInteger frames=new AtomicInteger();
        BoxFrames f=new BoxFrames((k,p)->{frames.incrementAndGet();check(k!=null&&p!=null&&p.length<=255);});
        Random r=new Random(11);
        byte[] chunk=new byte[512];
        for(int i=0;i<4000;i++){r.nextBytes(chunk);f.feed(chunk,1+r.nextInt(chunk.length));}
        check(f.total>1_000_000);
        // Random noise: checksums must reject almost everything.
        check(frames.get()<f.total/2000);
        check(f.rejected>=0&&f.valid==frames.get());
    }
    /** The same real frame stream cut at every possible point gives the same frames. */
    static void boxSplit(){
        byte[] a={(byte)0xaa,0x55,2,0x12,0x2e,0,0x41};
        byte[] b={0x2e,0x21,8,(byte)0xcc,15,0x45,0x44,1,0,0,0,0x71};
        byte[] stream=new byte[(a.length+b.length+3)*20];
        int n=0;
        for(int i=0;i<20;i++){stream[n++]=7;System.arraycopy(a,0,stream,n,a.length);n+=a.length;stream[n++]=(byte)0xaa;System.arraycopy(b,0,stream,n,b.length);n+=b.length;stream[n++]=0;}
        List<String> whole=new ArrayList<>();
        BoxFrames w=new BoxFrames((k,p)->whole.add(k+BoxFrames.hex(p)));
        w.feed(stream,n);
        check(whole.size()>=40);
        Random r=new Random(3);
        for(int t=0;t<500;t++){
            List<String> got=new ArrayList<>();
            BoxFrames f=new BoxFrames((k,p)->got.add(k+BoxFrames.hex(p)));
            int at=0;
            while(at<n){int len=Math.min(n-at,1+r.nextInt(9));f.feed(Arrays.copyOfRange(stream,at,at+len),len);at+=len;}
            check(got.equals(whole));
        }
    }
    static void step(String name){System.out.println("stress: "+name);}
    /** Daemon threads, so a failed check ends the run instead of leaving it hanging. */
    static ExecutorService pool(int threads){
        return Executors.newFixedThreadPool(threads,r->{Thread d=new Thread(r,"checks");d.setDaemon(true);return d;});
    }
    /** A short pause, so looping threads cannot keep a shared lock away from the others. */
    static void rest(){java.util.concurrent.locks.LockSupport.parkNanos(20_000);}
    /** Compare a switch while frames arrive from several threads. */
    static void trialThreads() throws Exception{
        SignalTrial t=new SignalTrial();
        ExecutorService ex=pool(6);
        AtomicBoolean stop=new AtomicBoolean();
        List<Future<?>> fs=new ArrayList<>();
        for(int w=0;w<5;w++){final int id=w;fs.add(ex.submit(()->{
            Random r=new Random(id);long now=0;
            while(!stop.get()){byte[] b=new byte[1+r.nextInt(16)];r.nextBytes(b);t.observe("k"+r.nextInt(40),b,now+=1);rest();}
        }));}
        try{for(int i=0;i<300;i++){t.mark(Long.MAX_VALUE/2);if(t.stage()==3)t.reset();}}
        finally{stop.set(true);}
        for(Future<?> f:fs)f.get(10,TimeUnit.SECONDS);
        ex.shutdown();
        check(t.stage()>=0&&t.stage()<=3);
        // Known answer after the storm.
        t.reset();
        t.observe("x",new byte[]{0,0},1);check(t.mark(2));
        t.observe("x",new byte[]{1,0},3);check(t.mark(4));
        t.observe("x",new byte[]{0,0},5);check(t.mark(6));
        check(t.result.contains("byte 0")&&t.result.contains("mask 0x01"));
    }
    /** Many readers and writers on the shared table client apps read. */
    static void sensorsThreads() throws Exception{
        ExecutorService ex=pool(8);
        AtomicBoolean stop=new AtomicBoolean();
        AtomicLong snaps=new AtomicLong(),errors=new AtomicLong();
        List<Future<?>> fs=new ArrayList<>();
        for(int w=0;w<4;w++){final int id=w;fs.add(ex.submit(()->{
            Random r=new Random(100+id);
            for(int i=0;i<20000;i++){
                try{Sensors.put(new Sensors.Sample("stress"+id,"k"+r.nextInt(500),r.nextInt(),null,null,null,"vendor"));}
                catch(RuntimeException e){errors.incrementAndGet();}
                if(i%1000==0)Sensors.status("stress"+id,"Running "+i);
            }
        }));}
        for(int w=0;w<3;w++)fs.add(ex.submit(()->{
            while(!stop.get()){
                try{Sensors.snapshot();Sensors.snapshot(new HashSet<>(Arrays.asList("stress0/k1","stress1/k2")));snaps.incrementAndGet();}
                catch(RuntimeException e){errors.incrementAndGet();}
                rest();
            }
        }));
        try{for(int i=0;i<4;i++)fs.get(i).get(60,TimeUnit.SECONDS);}
        finally{stop.set(true);}
        for(Future<?> f:fs)f.get(10,TimeUnit.SECONDS);
        ex.shutdown();
        check(errors.get()==0);
        check(snaps.get()>0);
        check("Running 19000".equals(Sensors.status("stress3")));
    }
    /** A long drive: one hour of 20 Hz frames through the Hiworld path, memory stays flat. */
    static void soak(){
        Runtime rt=Runtime.getRuntime();
        System.gc();long before=rt.totalMemory()-rt.freeMemory();
        Random r=new Random(5);
        for(int i=0;i<72_000;i++){
            String line="rev: 5AA5"+String.format(Locale.US,"%02X%02X",4+r.nextInt(8),r.nextInt(0x50))+Long.toHexString(r.nextLong()).toUpperCase();
            byte[] b=HiworldFrames.fromLine(line);
            if(b!=null)for(Map.Entry<String,String> e:HiworldFrames.decode(b).entrySet())
                Sensors.put(new Sensors.Sample("soak",e.getKey(),e.getValue(),null,"log",null,"vendor"));
        }
        System.gc();long after=rt.totalMemory()-rt.freeMemory();
        // Readings are kept per key, so an hour of frames is bounded by the number of distinct keys.
        check(after-before<64L*1024*1024);
        check(Sensors.snapshot()!=null);
    }
}
