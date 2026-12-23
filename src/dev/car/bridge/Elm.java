package dev.car.bridge;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class Elm {
    interface Sink {
        void status(String text);
        void value(int id,byte[] bytes,boolean pending,String ecu);
        /** Rows that are not a Mode 01 PID: adapter voltage and trouble codes. */
        void extra(String key,Object value,String unit,String pid,String state);
        /** The VIN read once per connection, or null. Used only to identify the car; never published. */
        default void identity(String vin){}
        boolean active();
    }
    interface Clock {
        long now();
        void sleep(long ms) throws InterruptedException;
    }
    static final Clock REAL=new Clock(){
        public long now(){return System.nanoTime()/1000000;}
        public void sleep(long ms) throws InterruptedException {if(ms>0)Thread.sleep(ms);}
    };
    /** Read-only allowlist. Adapter setup, Mode 01 current data with up to six PIDs and an optional
     * response count, Mode 03 stored and Mode 07 pending trouble codes. Never Mode 04 (clear codes)
     * or any service that writes, controls or resets a module. */
    static final String ALLOWED="AT(Z|E0|L0|S0|H0|H1|AT1|TP0|TP6|DPN|RV)|01([0-9A-F]{2}){1,6}[1-9]?|0[37]|0902";
    static final class Port implements Obd.Request {
        final InputStream in;
        final OutputStream out;
        Port(InputStream i,OutputStream o){in=i;out=o;}
        public String ask(String command) throws Exception {
            if(!command.matches(ALLOWED)) throw new IOException("Invalid request");
            out.write((command+"\r").getBytes(StandardCharsets.US_ASCII)); out.flush();
            StringBuilder r=new StringBuilder();
            while(r.length()<8192) {
                int b=in.read();
                if(b<0) throw new EOFException("Adapter disconnected");
                if(b=='>') return r.toString();
                r.append((char)b);
            }
            throw new IOException("Adapter response too long");
        }
    }
    /** Fast values are read up to ten times a second, medium once a second, slow every ten seconds. */
    static final Set<Integer> FAST=new HashSet<>(Arrays.asList(0x0C,0x0D));
    static final Set<Integer> SLOW=new HashSet<>(Arrays.asList(0x01,0x1C,0x1F,0x21,0x2F,0x30,0x31,0x33,0x46,
        0x4D,0x4E,0x51,0x5B,0xA6));
    static final long FAST_MS=100,MEDIUM_MS=1000,SLOW_MS=10000,VOLTAGE_MS=10000,CODES_MS=60000;
    static final List<String> PREFERRED=Arrays.asList("7E8","18DAF110"); // engine ECU on 11-bit and 29-bit CAN
    static long interval(int id){return FAST.contains(id)?FAST_MS:SLOW.contains(id)?SLOW_MS:MEDIUM_MS;}
    static boolean trouble(String r){
        String u=r.toUpperCase(Locale.US);
        return u.contains("BUFFER FULL")||u.contains("CAN ERROR")||u.contains("BUS ERROR")||u.contains("BUS BUSY")||
            u.contains("DATA ERROR")||u.contains("STOPPED")||u.contains("FB ERROR")||u.contains("RX ERROR")||u.trim().equals("?");
    }
    private static boolean ok(Obd.Request q,String cmd) throws Exception {return q.ask(cmd).contains("OK");}
    private static void require(Obd.Request q,String cmd) throws Exception {
        if(!ok(q,cmd))throw new IOException("ELM adapter rejected "+cmd);
    }
    static void run(Obd.Request q,Sink sink) throws Exception {run(q,sink,REAL,true);}
    static void run(Obd.Request q,Sink sink,Clock clock) throws Exception {run(q,sink,clock,true);}
    /** canFirst comes from the selected vehicle: CAN is tried first unless the car predates 2008. */
    static void run(Obd.Request q,Sink sink,Clock clock,boolean canFirst) throws Exception {
        sink.status("Initializing adapter");
        q.ask("ATZ");
        for(String cmd:new String[]{"ATE0","ATL0","ATH0"}) require(q,cmd);
        ok(q,"ATS0");   // compact replies where supported (ELM 1.3+). The parser accepts both layouts.
        ok(q,"ATAT1");  // adaptive response timing
        // Try ISO 15765-4 CAN 11-bit 500 kbps first, as used by 2008+ US vehicles such as the 2013 Camry.
        // ATTP6 falls back to the automatic search on other cars and, unlike ATSP, is not saved in the adapter.
        require(q,canFirst?"ATTP6":"ATTP0");
        sink.status("Discovering supported sensors");
        List<Integer> ids=Obd.discover(q);
        if(ids.isEmpty()) throw new IOException("No Mode 01 data. Check ignition and adapter");
        String dpn=q.ask("ATDPN").replaceAll("[^0-9A-Fa-f]","");
        int protocol=dpn.isEmpty()?0:Character.digit(dpn.charAt(dpn.length()-1),16);
        boolean can=protocol>=6 && protocol<=9;
        boolean headers=can && ok(q,"ATH1");
        sink.extra("protocol",Car.protocol(protocol),"text",null,"ok");
        for(int id:ids) sink.value(id,null,true,null);
        // Identify the car once per connection (read-only Mode 09). Cars without it simply stay user-selected.
        sink.identity(Car.vin(Obd.messages(q.ask("0902"),headers)));
        new Session(q,sink,clock,ids,can,headers).loop();
    }
    static final class Session {
        final Obd.Request q; final Sink sink; final Clock clock; final List<Integer> ids;
        final boolean can,headers;
        final Map<Integer,Long> last=new HashMap<>();
        final Map<String,Integer> confirmed=new HashMap<>(); // request -> quick uses left with one known responder
        final TreeSet<String> ecus=new TreeSet<>();
        boolean batch,suffix=true,voltage=true;
        int misses,emptyBatches;
        long gap=20,nextVoltage,nextCodes;
        Session(Obd.Request r,Sink s,Clock c,List<Integer> pids,boolean isCan,boolean withHeaders){
            q=r;sink=s;clock=c;ids=pids;can=isCan;headers=withHeaders;batch=isCan;
        }
        boolean batchable(int id){return batch && Obd.length(id)>=0;}
        long seen(int id){return last.getOrDefault(id,Long.MIN_VALUE/4);}
        List<Integer> due(long now){
            List<Integer> d=new ArrayList<>();
            for(int id:ids) if(now-seen(id)>=interval(id)) d.add(id);
            d.sort(Comparator.comparingInt((Integer id)->FAST.contains(id)?0:1).thenComparingLong(this::seen));
            return d;
        }
        List<List<Integer>> groups(List<Integer> due){
            List<List<Integer>> out=new ArrayList<>();
            List<Integer> current=new ArrayList<>();
            for(int id:due){
                if(!batchable(id)){out.add(Collections.singletonList(id));continue;}
                current.add(id);
                if(current.size()==6){out.add(current);current=new ArrayList<>();}
            }
            if(!current.isEmpty())out.add(current);
            out.sort(Comparator.comparingInt((List<Integer> g)->{for(int id:g)if(FAST.contains(id))return 0;return 1;}));
            return out;
        }
        String ask(String cmd) throws Exception {
            String r=q.ask(cmd);
            gap=trouble(r)?Math.min(Math.max(gap*2,10),200):Math.max(0,gap-2);
            return r;
        }
        void loop() throws Exception {
            sink.status(ids.size()+" PIDs advertised · "+(batch?"CAN multi-PID":"single PID")+" polling");
            while(sink.active()){
                long now=clock.now();
                if(now>=nextCodes){codes();nextCodes=now+CODES_MS;}
                if(voltage && now>=nextVoltage){adapterVoltage();nextVoltage=now+VOLTAGE_MS;}
                List<List<Integer>> work=groups(due(now));
                if(work.isEmpty()){clock.sleep(10);continue;}
                // At most two requests per pass so the fast group keeps its rate.
                for(int g=0;g<Math.min(2,work.size()) && sink.active();g++){
                    request(work.get(g));
                    clock.sleep(gap);
                }
            }
        }
        void request(List<Integer> group) throws Exception {
            StringBuilder cmd=new StringBuilder("01");
            int size=1;
            for(int id:group){cmd.append(Obd.hex(id));size+=1+Math.max(0,Obd.length(id));}
            String base=cmd.toString();
            // A count of 1 stops waiting after the first answer. It is only used once a full answer showed one
            // responder in one CAN frame, and is rechecked every 50 uses in case another module starts replying.
            boolean quick=can && suffix && size<=7 && confirmed.getOrDefault(base,0)>0;
            String reply=ask(quick?base+"1":base);
            if(quick && reply.trim().equals("?")){suffix=false;quick=false;reply=ask(base);}
            long now=clock.now();
            List<Obd.Message> msgs=Obd.messages(reply,headers);
            int known=ecus.size();
            for(Obd.Message m:msgs)if(m.ecu!=null)ecus.add(m.ecu);
            if(ecus.size()!=known)sink.extra("ecus",String.join(",",ecus),"list",null,"ok");
            Map<Integer,byte[]> values=new HashMap<>();
            Map<Integer,String> from=new HashMap<>();
            for(Obd.Message m:msgs){
                boolean preferred=m.ecu!=null && PREFERRED.contains(m.ecu);
                for(Map.Entry<Integer,byte[]> e:Obd.mode01(m.data,group).entrySet()){
                    if(!values.containsKey(e.getKey()) || preferred){values.put(e.getKey(),e.getValue());from.put(e.getKey(),m.ecu);}
                }
            }
            if(quick) confirmed.put(base,confirmed.get(base)-1);
            else confirmed.put(base,msgs.size()==1?50:0);
            if(values.isEmpty() && group.size()>1 && batch){
                // Some ECUs or adapter clones mishandle multi-PID requests. Fall back for this session.
                // The PIDs stay due, so they are retried at once instead of waiting a full interval.
                if(++emptyBatches>=2){batch=false;sink.status(ids.size()+" PIDs advertised · single PID polling");}
                return;
            }
            for(int id:group) last.put(id,now);
            for(int id:group) sink.value(id,values.get(id),false,from.get(id));
            if(!values.isEmpty()){misses=0;emptyBatches=0;}
            else if(++misses>=Math.max(12,ids.size()*2)) throw new IOException("No current data from vehicle");
        }
        void adapterVoltage() throws Exception {
            String r=ask("ATRV").trim();
            java.util.regex.Matcher m=java.util.regex.Pattern.compile("(\\d{1,2}(\\.\\d+)?)\\s*V").matcher(r.toUpperCase(Locale.US));
            if(m.find()){
                double v=Double.parseDouble(m.group(1));
                boolean plausible=v>=5 && v<=20;
                sink.extra("adapter_voltage",plausible?v:null,"V",null,plausible?"ok":"unavailable");
            }else{
                if(r.equals("?"))voltage=false;
                sink.extra("adapter_voltage",null,"V",null,"unavailable");
            }
        }
        void codes() throws Exception {
            for(int service:new int[]{3,7}){
                List<Obd.Message> msgs=Obd.messages(ask("0"+service),headers);
                boolean any=false;
                for(Obd.Message m:msgs) if(m.data.length>0 && (m.data[0]&255)==service+0x40) any=true;
                String key=service==3?"dtc_stored":"dtc_pending";
                if(!any){sink.extra(key,null,"code","0"+service,"unavailable");continue;}
                sink.extra(key,String.join(",",Obd.troubleCodes(msgs,service,can)),"code","0"+service,"ok");
            }
        }
    }
}
