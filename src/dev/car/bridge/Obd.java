package dev.car.bridge;

import java.util.*;

final class Obd {
    static final class Field {
        final String key,unit;
        final int start,size,mask,shift;
        final double scale,offset;
        Field(String k,String u,int index,int bytes,double factor,double bias) {
            this(k,u,index,bytes,factor,bias,0,0);
        }
        Field(String k,String u,int index,int bytes,double factor,double bias,int bitMask,int bitShift) {
            key=k; unit=u; start=index; size=bytes; scale=factor; offset=bias; mask=bitMask; shift=bitShift;
        }
        Double decode(byte[] bytes) {
            if(bytes==null || bytes.length<start+Math.abs(size)) return null;
            if(mask!=0) return (double)(((bytes[start]&255)&mask)>>shift);
            if(key.endsWith("_trim") && (bytes[start]&255)==255) return null;
            long raw=0;
            for(int i=0;i<Math.abs(size);i++) raw=raw*256+(bytes[start+i]&255);
            if(size<0) raw=(short)raw;
            return Math.round((raw*scale+offset)*1000000.0)/1000000.0;
        }
    }
    static final Map<Integer,List<Field>> fields=new TreeMap<>();
    static void add(int id,String name,String unit,int size,double scale,double offset) {
        at(id,name,unit,0,size,scale,offset);
    }
    static void at(int id,String name,String unit,int index,int size,double scale,double offset) {
        fields.computeIfAbsent(id,k->new ArrayList<>()).add(new Field(name,unit,index,size,scale,offset));
    }
    static void percent(int id,String name){add(id,name,"%",1,100.0/255,0);}
    static void temp(int id,String name){add(id,name,"°C",1,1,-40);}
    static void bits(int id,String name,String unit,int index,int mask,int shift) {
        fields.computeIfAbsent(id,k->new ArrayList<>()).add(new Field(name,unit,index,1,1,0,mask,shift));
    }
    /** Data bytes after the PID byte, from SAE J1979 Mode 01. -1 means unknown; such PIDs are requested alone. */
    static final int[] LENGTH=new int[256];
    static {
        Arrays.fill(LENGTH,-1);
        int[][] spans={{0x01,4},{0x03,2},{0x04,1},{0x05,1},{0x06,1},{0x07,1},{0x08,1},{0x09,1},{0x0A,1},{0x0B,1},
            {0x0C,2},{0x0D,1},{0x0E,1},{0x0F,1},{0x10,2},{0x11,1},{0x12,1},{0x13,1},{0x1C,1},{0x1D,1},{0x1E,1},
            {0x1F,2},{0x21,2},{0x22,2},{0x23,2},{0x2C,1},{0x2D,1},{0x2E,1},{0x2F,1},{0x30,1},{0x31,2},{0x32,2},
            {0x33,1},{0x41,4},{0x42,2},{0x43,2},{0x44,2},{0x45,1},{0x46,1},{0x47,1},{0x48,1},{0x49,1},{0x4A,1},
            {0x4B,1},{0x4C,1},{0x4D,2},{0x4E,2},{0x4F,4},{0x50,4},{0x51,1},{0x52,1},{0x53,2},{0x54,2},{0x59,2},
            {0x5A,1},{0x5B,1},{0x5C,1},{0x5D,2},{0x5E,2},{0x5F,1},{0x61,1},{0x62,1},{0x63,2},{0xA6,4}};
        for(int[] s:spans) LENGTH[s[0]]=s[1];
        for(int i=0;i<8;i++){LENGTH[0x14+i]=2;LENGTH[0x24+i]=4;LENGTH[0x34+i]=4;}
        for(int i=0;i<4;i++) LENGTH[0x3C+i]=2;
        for(int base=0;base<=0xE0;base+=0x20) LENGTH[base]=4;
    }
    static int length(int id){return id>=0 && id<256?LENGTH[id]:-1;}
    static {
        bits(1,"mil","boolean",0,0x80,7); bits(1,"dtc_count","count",0,0x7F,0);
        percent(4,"engine_load"); temp(5,"coolant_temp");
        for(int i=0;i<4;i++) add(6+i,(i%2==0?"short":"long")+"_fuel_trim_b"+(1+i/2),"%",1,100.0/128,-100);
        add(10,"fuel_pressure","kPa",1,3,0);
        add(11,"manifold_pressure","kPa",1,1,0);
        add(12,"rpm","rpm",2,.25,0); add(13,"speed","km/h",1,1,0);
        add(14,"timing_advance","°",1,.5,-64); temp(15,"intake_temp");
        add(16,"mass_air_flow","g/s",2,.01,0); percent(17,"throttle");
        for(int i=0;i<8;i++) {
            String k="o2_"+(i+1);
            add(0x14+i,k+"_voltage","V",1,.005,0);
            at(0x14+i,k+"_trim","%",1,1,100.0/128,-100);
            add(0x24+i,k+"_lambda_v","ratio",2,1.0/32768,0);
            at(0x24+i,k+"_wide_voltage","V",2,2,1.0/8192,0);
            add(0x34+i,k+"_lambda_ma","ratio",2,1.0/32768,0);
            at(0x34+i,k+"_current","mA",2,2,1.0/256,-128);
        }
        add(0x1c,"obd_standard","code",1,1,0);
        add(0x1f,"engine_runtime","s",2,1,0);
        add(0x21,"distance_mil","km",2,1,0);
        add(0x22,"fuel_rail_relative","kPa",2,.079,0);
        add(0x23,"fuel_rail_gauge","kPa",2,10,0);
        percent(0x2c,"commanded_egr"); add(0x2d,"egr_error","%",1,100.0/128,-100);
        percent(0x2e,"evap_purge"); percent(0x2f,"fuel_level");
        add(0x30,"warmups_since_clear","count",1,1,0);
        add(0x31,"distance_since_clear","km",2,1,0);
        add(0x32,"evap_pressure","Pa",-2,.25,0);
        add(0x33,"barometric_pressure","kPa",1,1,0);
        for(int i=0;i<4;i++) add(0x3c+i,"catalyst_temp_b"+(1+i%2)+"s"+(1+i/2),"°C",2,.1,-40);
        add(0x42,"module_voltage","V",2,.001,0);
        add(0x43,"absolute_load","%",2,100.0/255,0);
        add(0x44,"commanded_lambda","ratio",2,1.0/32768,0);
        percent(0x45,"relative_throttle"); temp(0x46,"ambient_temp");
        percent(0x47,"throttle_b"); percent(0x48,"throttle_c");
        percent(0x49,"pedal_d"); percent(0x4a,"pedal_e"); percent(0x4b,"pedal_f");
        percent(0x4c,"commanded_throttle");
        add(0x4d,"time_mil","min",2,1,0);
        add(0x4e,"time_since_clear","min",2,1,0);
        add(0x51,"fuel_type","code",1,1,0);
        percent(0x52,"ethanol"); add(0x53,"evap_absolute","kPa",2,.005,0);
        add(0x54,"evap_vapor","Pa",2,1,-32768);
        add(0x59,"fuel_rail_absolute","kPa",2,10,0);
        percent(0x5a,"relative_pedal"); percent(0x5b,"hybrid_battery_life"); temp(0x5c,"oil_temp");
        add(0x5d,"injection_timing","°",2,1.0/128,-210);
        add(0x5e,"engine_fuel_rate","L/h",2,.05,0);
        add(0x61,"requested_torque","%",1,1,-125);
        add(0x62,"actual_torque","%",1,1,-125);
        add(0x63,"reference_torque","Nm",2,1,0);
        add(0xa6,"odometer","km",4,.1,0);
    }
    static String hex(int id){ return String.format(Locale.US,"%02X",id); }
    static String hex(byte[] b) {
        if(b==null) return null;
        StringBuilder sb=new StringBuilder();
        for(byte v:b) sb.append(hex(v&255));
        return sb.toString();
    }
    static List<byte[]> replies(int id,String response){
        String prefix="41"+hex(id);
        List<byte[]> values=new ArrayList<>();
        StringBuilder joined=null;
        int total=0,index=0;
        for(String line:response.toUpperCase(Locale.US).replace("SEARCHING...","").split("[\\r\\n>]+")){
            String s=line.replace(" ","").trim();
            if(s.matches("[0-9A-F]{3}")){
                total=Integer.parseInt(s,16)*2;
                index=0; joined=new StringBuilder(); continue;
            }
            if(s.matches("[0-9A-F]:[0-9A-F]+")){
                if(joined==null || Character.digit(s.charAt(0),16)!=(index++&15)){joined=null;continue;}
                joined.append(s.substring(2));
                if(joined.length()<total)continue;
                s=joined.substring(0,total); joined=null;
            }
            if(!s.startsWith(prefix) || s.length()<6 || s.length()%2!=0 || !s.matches("[0-9A-F]+"))continue;
            byte[] b=new byte[s.length()/2-2];
            for(int i=0;i<b.length;i++) b[i]=(byte)Integer.parseInt(s.substring(4+2*i,6+2*i),16);
            values.add(b);
        }
        return values;
    }
    /** One complete reply from one responder. ecu is the CAN header when headers are on, otherwise null. */
    static final class Message {
        final String ecu; final byte[] data;
        Message(String e,byte[] d){ecu=e;data=d;}
    }
    static byte[] bytes(String hex){
        byte[] b=new byte[hex.length()/2];
        for(int i=0;i<b.length;i++) b[i]=(byte)Integer.parseInt(hex.substring(2*i,2*i+2),16);
        return b;
    }
    /** Split an adapter answer into messages. Handles plain lines, the ELM multi-frame layout with headers
     * off, and raw ISO-TP frames (single, first, consecutive) per responder with headers on. */
    static List<Message> messages(String response,boolean headers){
        List<Message> out=new ArrayList<>();
        String[] lines=response.toUpperCase(Locale.US).replace("SEARCHING...","").split("[\\r\\n>]+");
        if(!headers){
            StringBuilder joined=null;
            int total=0,index=0;
            for(String line:lines){
                String s=line.replace(" ","").trim();
                if(s.matches("[0-9A-F]{3}")){total=Integer.parseInt(s,16)*2;index=0;joined=new StringBuilder();continue;}
                if(s.matches("[0-9A-F]:[0-9A-F]+")){
                    if(joined==null || Character.digit(s.charAt(0),16)!=(index++&15)){joined=null;continue;}
                    joined.append(s.substring(2));
                    if(joined.length()<total)continue;
                    s=joined.substring(0,total); joined=null;
                }
                if(s.length()<2 || s.length()%2!=0 || !s.matches("[0-9A-F]+"))continue;
                out.add(new Message(null,bytes(s)));
            }
            return out;
        }
        Map<String,int[]> expect=new HashMap<>();
        Map<String,java.io.ByteArrayOutputStream> open=new HashMap<>();
        for(String line:lines){
            String s=line.replace(" ","").trim();
            if(!s.matches("[0-9A-F]+"))continue;
            int h=s.length()%2==1?3:8; // 11-bit headers are three hex digits, 29-bit headers eight.
            if(s.length()<h+2)continue;
            String ecu=s.substring(0,h);
            byte[] f=bytes(s.substring(h));
            int pci=f[0]&255,type=pci>>4;
            if(type==0){
                int n=pci&15;
                if(n>0 && n<=f.length-1) out.add(new Message(ecu,Arrays.copyOfRange(f,1,1+n)));
            }else if(type==1 && f.length>=2){
                int n=((pci&15)<<8)|(f[1]&255);
                java.io.ByteArrayOutputStream a=new java.io.ByteArrayOutputStream();
                a.write(f,2,Math.min(n,f.length-2));
                open.put(ecu,a); expect.put(ecu,new int[]{n,1});
            }else if(type==2){
                java.io.ByteArrayOutputStream a=open.get(ecu);
                int[] e=expect.get(ecu);
                if(a==null || (pci&15)!=(e[1]&15)){open.remove(ecu);continue;}
                e[1]++;
                a.write(f,1,Math.min(e[0]-a.size(),f.length-1));
                if(a.size()>=e[0]){out.add(new Message(ecu,a.toByteArray()));open.remove(ecu);}
            }
        }
        return out;
    }
    /** Values in one Mode 01 reply. A single requested PID keeps all remaining bytes, as before.
     * Several PIDs are split with the standard lengths and parsing stops at the first unknown PID. */
    static Map<Integer,byte[]> mode01(byte[] data,List<Integer> requested){
        Map<Integer,byte[]> values=new LinkedHashMap<>();
        if(data==null || data.length<2 || (data[0]&255)!=0x41) return values;
        if(requested.size()==1){
            if((data[1]&255)==requested.get(0)) values.put(requested.get(0),Arrays.copyOfRange(data,2,data.length));
            return values;
        }
        int i=1;
        while(i<data.length){
            int id=data[i]&255,n=length(id);
            if(n<0 || i+1+n>data.length) break;
            if(requested.contains(id)) values.put(id,Arrays.copyOfRange(data,i+1,i+1+n));
            i+=1+n;
        }
        return values;
    }
    static String dtc(int a,int b){
        return "PCBU".charAt((a>>6)&3)+String.format(Locale.US,"%d%X%02X",(a>>4)&3,a&15,b&255);
    }
    /** Trouble codes from Mode 03 or 07 replies. CAN replies carry a count byte after the service byte. */
    static List<String> troubleCodes(List<Message> replies,int service,boolean can){
        TreeSet<String> codes=new TreeSet<>();
        for(Message m:replies){
            if(m.data.length<1 || (m.data[0]&255)!=service+0x40) continue;
            int start=can?2:1;
            for(int i=start;i+1<m.data.length;i+=2){
                if(m.data[i]==0 && m.data[i+1]==0) continue;
                codes.add(dtc(m.data[i]&255,m.data[i+1]&255));
            }
        }
        return new ArrayList<>(codes);
    }
    interface Request {String ask(String command) throws Exception;}
    static List<Integer> discover(Request q) throws Exception {
        List<Integer> ids=new ArrayList<>();
        for(int base=0;base<=224;base+=32) {
            long mask=0;
            for(byte[] b:replies(base,q.ask("01"+hex(base)))) {
                if(b.length<4) continue;
                for(int j=0;j<4;j++) mask|=(long)(b[j]&255)<<(24-8*j);
            }
            for(int k=1;k<32;k++) if((mask&(1L<<(32-k)))!=0) ids.add(base+k);
            if((mask&1)==0) break;
        }
        return ids;
    }
    static List<Field> catalog(int id) {
        List<Field> fs=fields.get(id);
        return fs==null?Collections.singletonList(new Field("pid_"+hex(id),"hex",0,0,0,0)):fs;
    }
}
