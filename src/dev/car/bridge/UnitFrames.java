package dev.car.bridge;

import java.util.*;

/**
 * Decoders for the head unit's own car services, with no OBD adapter: the Jancar ICar service, the TW car-info
 * service, the TWUtil MCU bus, and the identity of the Car Info app (com.hcn.autocan). Pure Java so it can be tested.
 * Values whose units are not confirmed on the car are
 * published as "vendor" and never as normalized readings.
 */
final class UnitFrames {
    private UnitFrames(){}

    // ---- Jancar ICar (com.jancar.services.car.ICar) ----
    /** Getter 9 realtime ids. Units are not confirmed for this decoder, so all are vendor values. */
    static final String[] REALTIME={"","speed","consumption","rpm","wheel_angle","radar","gps_speed","consumption_minute"};
    /** Getter 26 ids 0..6. */
    static final String[] EXTRA={"battery_voltage","fuel_remaining","fuel_range","gear","washer","seat_belt","ignition"};
    /** Getter 25 (trip id, index 0..4): the car's own trip computer. */
    static final String[] TRIP={"distance","minutes","average_consumption","average_speed","distance_4"};
    /** Plain int getters read every two seconds: method and key. */
    static final int[] STATE_METHODS={10,11,52,65};
    static final String[] STATE_KEYS={"ccd","parking_brake","acc","power"};
    /** ICar.getTires ids: 9..12 alarm flags and 25..28 sensor states. */
    static final int[] TYRE_IDS={9,10,11,12,25,26,27,28};
    /** ICar.getTires ids 21..24: pressure as the CAN box reports it. The unit is not known, so it is published
     *  raw. A client app should show it only after the user has matched one tyre against a gauge. */
    static final int[] TYRE_PRESSURE_IDS={21,22,23,24};
    static final String[] WHEELS={"front_left","front_right","rear_left","rear_right"};

    /** A float getter result, or null when the service reports none (-1 or not a number). */
    static Float getterFloat(int raw){
        float v=Float.intBitsToFloat(raw);
        return Float.isFinite(v)&&v!=-1f?v:null;
    }
    static Integer getterInt(int raw){return raw==-1?null:raw;}
    /** Hybrid power flow from the ICar energy event (engine, generator, motor, battery directions). */
    static String flow(int engine,int generator,int motor,int battery){
        if(!dir(engine)||!dir(generator)||!dir(motor)||!dir(battery))return null;
        if(engine==1&&motor==1)return "both";
        if(generator==1&&battery==1)return "engine_charge";
        if(engine==1)return "petrol";
        if(motor==2&&battery==1)return "regen";
        if(motor==1&&battery==2)return "electric";
        return engine==0&&generator==0&&motor==0&&battery==0?"idle":null;
    }
    private static boolean dir(int i){return i==0||i==1||i==2||i==255;}
    /** Only the low and high beam bits of the light mask are direct evidence of headlights. */
    static Integer headlights(int head,int lights){
        if(lights>=0&&lights<4095&&(lights&0xc0)!=0)return 1;
        return head==0||head==1?head:null;
    }
    /** ICar outside temperature word: high byte with an offset, bit 0 Fahrenheit, bits 6..7 a half degree. */
    static Double outside(int raw){
        if(raw<0||raw>65535||raw==65535||raw==255)return null;
        boolean f=(raw&1)!=0;
        double v=(raw>>>8)-(f?60:100);
        if(((raw>>>6)&3)==2)v+=v<0?-.5:.5;
        if(f)v=(v-32)*5/9;
        return v>-40&&v<80?Math.round(v*10)/10.0:null;
    }

    // ---- TW car-info service (com.tw.carinfoservice) ----
    /** Parcel layout per callback code, from the service's proxy class. F float, S string, Z boolean, I int, B bundle. */
    static final String[] SIG=new String[67];
    static {
        for(int c:new int[]{1,4,5,6,7,18,19,20,29,30,31,32,33,37,38,39,40,41,42,43,44,45,46,62,64})SIG[c]="FS";
        for(int c:new int[]{2,9,10,11,12,13,14,23,24,25,26,27,35,36,48,58,65,66})SIG[c]="Z";
        for(int c:new int[]{3,8,15,16,22,34,60,61})SIG[c]="I";
        for(int c:new int[]{17,49,54,55,56,57})SIG[c]="IS";
        for(int c:new int[]{50,51,52,53})SIG[c]="II";
        SIG[21]="F";SIG[28]="B";SIG[63]="B";SIG[47]="S";SIG[59]="IIIIIIIIIIIIIIII";
    }
    /** Rows for one TW callback. Code 2 is the headlight flag and code 18 the outside temperature with its unit.
     * A float followed by a unit string becomes one row with that unit. Everything else keeps its callback number. */
    static Map<String,Object[]> twinfo(int code,Object[] v){
        Map<String,Object[]> rows=new LinkedHashMap<>();
        if(code<1||code>66||SIG[code]==null||v==null||v.length!=SIG[code].length())return rows;
        if(code==2&&v[0] instanceof Boolean){rows.put("headlight",new Object[]{(Boolean)v[0]?1:0,"boolean","ok"});return rows;}
        if(code==18&&v[0] instanceof Float&&v[1] instanceof String){
            double c=celsius((Float)v[0],(String)v[1]);
            rows.put("outside_temp",Double.isNaN(c)?new Object[]{v[0],(String)v[1],"vendor"}:new Object[]{Math.round(c*10)/10.0,"°C","ok"});
            return rows;
        }
        if("FS".equals(SIG[code])&&v[0] instanceof Float){
            rows.put("cb"+code,new Object[]{v[0],v[1]==null?"":String.valueOf(v[1]),"vendor"});return rows;
        }
        for(int i=0;i<v.length;i++){
            Object o=v[i];
            if(o instanceof Boolean)o=(Boolean)o?1:0;
            else if(o!=null&&!(o instanceof Number)&&!(o instanceof String))o=String.valueOf(o);
            rows.put(v.length==1?"cb"+code:"cb"+code+"."+i,new Object[]{o,SIG[code].charAt(i)=='Z'?"boolean":"","vendor"});
        }
        return rows;
    }
    static double celsius(double value,String unit){
        if(!Double.isFinite(value)||unit==null)return Double.NaN;
        String u=unit.replace("°","").trim();
        if(u.equals("℉")||u.equalsIgnoreCase("F"))value=(value-32)*5/9;
        else if(!u.equals("℃")&&!u.equalsIgnoreCase("C"))return Double.NaN;
        return value>-40&&value<80?value:Double.NaN;
    }

    // ---- TWUtil MCU bus (android.tw.john.TWUtil, /dev/tw) ----
    /** Receive-only message ids. Audio routing and media title ids (0x9e00, 0x9e11, 0x9f00) are left out. */
    static final short[] MCU_IDS={0x0104,0x0106,0x010a,0x010b,0x0112,0x0201,0x0202,0x0203,0x0204,0x0205,0x020b,0x020c,0x0210,
        0x0301,0x0302,0x0501,0x0505,0x0506,0x0507,0x0508,0x0509,0x050a,0x050b,0x050c,0x050d,0x050e,0x0511,0x0512,0x0802,
        (short)0x8506,(short)0x8507,(short)0x8511,(short)0x8519,(short)0x851a,(short)0x9f10,(short)0x9f1a,(short)0x9f1b,(short)0x9f1c,(short)0x9f1d};
    static String hex(byte[] b){
        StringBuilder s=new StringBuilder();
        for(int i=0;i<b.length&&i<32;i++)s.append(String.format(Locale.US,"%02X",b[i]&255));
        return s.toString();
    }
    /** Rows for one MCU message. Known ids get names; others keep their id with the raw arguments. */
    static Map<String,Object[]> mcu(int id,int a1,int a2,Object obj){
        Map<String,Object[]> rows=new LinkedHashMap<>();
        int event=id&0xffff;
        byte[] b=obj instanceof byte[]?(byte[])obj:null;
        if(event==0x0204){
            if(a1==0||a1==1)rows.put("illumination",new Object[]{a1,"boolean","ok"});
        }else if(event==0x0505&&b!=null&&b.length==1){
            rows.put("door_bits",new Object[]{"0x"+Integer.toHexString((b[0]&255)&0xf8),"","vendor"});
        }else if(event==0x0508&&b!=null&&b.length>=2){
            double c=celsius(b[1],"C");
            if(!Double.isNaN(c))rows.put("outside_temp",new Object[]{c,"°C","vendor"});
        }else if(event==(0x9f1c&0xffff)){
            rows.put("reverse",new Object[]{a1!=0?1:0,"boolean","ok"});
        }
        String raw="a1="+a1+" a2="+a2+(b!=null?" "+hex(b):obj instanceof int[]?" "+Arrays.toString((int[])obj):obj!=null&&!(obj instanceof String)?" "+obj:"");
        rows.put(String.format(Locale.US,"0x%04x",event),new Object[]{raw,"","vendor"});
        return rows;
    }

    // ---- Car Info (com.hcn.autocan) ----
    static final String AUTOCAN="com.hcn.autocan",AUTOCAN_SERVICE="com.hcn.autocan.CanService";
    /** Car Info vehicle numbers for the 2012-2017 Camry that appear exactly once in its whole CarType list
     * (4443 entries, 22 CAN box makers), so the number alone names the entry. Number, box maker, list name. */
    static final String[][] CARINFO_CAMRY={
        {"13288","Hiworld","2012-Present Camry (North America)"},
        {"1105","Hiworld","2012-2016 Camry"},
        {"1117","Hiworld","2012-2013 Camry"},
        {"14385","Hiworld","2012-2017 Camry (ASEAN)"}};
    /** The Car Info list entry for a setting, when the key is about the CAN box or car type and the value is one
     * of the unique Camry numbers. Otherwise null. */
    static String[] carInfoEntry(String key,String value){
        if(key==null||value==null)return null;
        String v=value.trim(),k=key.toLowerCase(Locale.ROOT);
        if(!v.matches("[0-9]{4,5}")||!k.matches(".*(can|car_?type|cartype|autocan|hcn).*"))return null;
        for(String[] e:CARINFO_CAMRY)if(e[0].equals(v))return e;
        return null;
    }
}
