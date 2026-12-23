package dev.car.bridge;

import java.util.*;
import java.util.regex.*;

/** 2013 US Camry Hybrid. A profile ID, an adapter label and a live message are separate namespaces.
 * These hints never drive instruments or change the decoder. */
final class CamryCodes {
    private CamryCodes(){}
    static final String REFERENCES=
        "Car Info profile IDs • reference only\n"+
        "13288   Hiworld · North America, 2012 onward\n"+
        "1117   Hiworld · 2012–13, region unspecified\n"+
        "1105   Hiworld · 2012–16, region unspecified\n"+
        "14385   Hiworld · ASEAN, different market\n\n"+
        "Adapter labels • installation dependent\n"+
        "Hiworld TYF1 / TYF2 · generic 2012–13 only. The separate US TY45 entry is marked N/A.\n"+
        "Raise G-RZ-FT52 · 2012–17 Hybrid with factory amp. FT51 is a general Camry listing.\n"+
        "Simple Soft RP5-TY-001 / TY-SS-05 · 2012–17. No hybrid energy data promised.\n\n"+
        "Keep the working factory profile. A match cannot prove the installed box or its features.";
    private static final Pattern LABEL=Pattern.compile(
        "(?i)(?<![A-Z0-9])(?:TYF[12](?:\\.\\d{2})?|TY45|G-RZ-FT5[12]|RP5-TY-001|TY-SS-05)(?![A-Z0-9.])");
    static Integer number(String raw){
        if(raw==null)return null;
        String s=raw.trim();
        if(s.matches("[0-9]{1,6}"))return Integer.parseInt(s);
        if(s.matches("0[xX][a-fA-F0-9]{1,5}"))return Integer.parseInt(s.substring(2),16);
        return null;
    }
    static String setting(CarList catalog,String key,String value){
        if(!Car.relevantKey(key)||value==null)return "";
        if("/jancar/config/can_config.json".equals(key)){
            Matcher m=Pattern.compile("\"strCanIds\"\\s*:\\s*\"?\\[\\s*([0-9]{1,6}(?:\\s*,\\s*[0-9]{1,6})*)\\s*\\]\"?").matcher(value);
            if(!m.find())return "";
            String ids=m.group(1).replaceAll("\\s+","");
            return "JanCar strCanIds = "+ids+("0".equals(ids)?" · No Can":" · separate JanCar catalog");
        }
        if(!key.toLowerCase(Locale.ROOT).matches(".*(canbus|canbox|can_?type|can_?protocol|can_?config|can_?id|car_?type|autocan|hcn|decoder).*"))return "";
        Integer id=number(value);
        if(id==null){
            Matcher m=LABEL.matcher(value);
            if(!m.find())return "";
            String model=m.group().toUpperCase(Locale.ROOT);
            String maker=model.startsWith("G-RZ")?"Raise":model.startsWith("TYF")||model.equals("TY45")?"Hiworld":"Simple Soft";
            return key+" = "+model+" · "+maker+" label only";
        }
        String prefix=key+" = "+id+" · ";
        if(id==0)return prefix+"unconfirmed / possibly disabled";
        List<CarList.Node> entries=catalog.carsWithValue(id);
        if(entries.size()>1){
            List<String> paths=new ArrayList<>();
            for(CarList.Node n:entries)paths.add(catalog.path(n));
            Collections.sort(paths);
            return prefix+"ambiguous ("+entries.size()+")\n"+String.join("\n",paths.subList(0,Math.min(5,paths.size())));
        }
        if(entries.size()==1){
            String path=catalog.path(entries.get(0));
            return prefix+"installed list\n"+path+(path.toUpperCase(Locale.ROOT).contains("ASEAN")?" · different market":"");
        }
        String[] r=UnitFrames.carInfoEntry(key,Integer.toString(id));
        if(r==null)return prefix+"unknown";
        return prefix+(catalog.isEmpty()?"reference only":"absent from installed list · reference only")+
            "\n"+r[1]+" · "+r[2]+(id==14385?" · different market":"");
    }
    static String report(CarList catalog,String settings){
        Set<String> matches=new LinkedHashSet<>();
        for(String line:settings.split("\n")){
            int split=line.indexOf(" = ");
            if(split<1)continue;
            String result=setting(catalog,line.substring(0,split),line.substring(split+3));
            if(!result.isEmpty())matches.add(result);
        }
        return matches.isEmpty()?"No readable profile code. Box identity unknown.":String.join("\n\n",matches);
    }
    // Same TW bitmap as the Camry launcher's Logic.doorMask. Never apply it to USB or JanCar data.
    static String doorNames(String value){
        Integer bits=number(value);
        if(bits==null||(bits&~0xf8)!=0)return "unknown";
        int[] masks={64,128,16,32,8};
        String[] labels={"front left","front right","rear left","rear right","trunk"};
        List<String> set=new ArrayList<>();
        for(int i=0;i<masks.length;i++)if((bits&masks[i])!=0)set.add(labels[i]);
        return set.isEmpty()?"no bits set":String.join(", ",set);
    }
    /** Status rows about the link itself, not car readings: never counted as car input. */
    static boolean hcnDiagnostic(String key){
        return key!=null&&(key.startsWith("display.")||key.equals("data_service")||key.endsWith(".registered")||key.endsWith(".first_callback")
            ||key.endsWith(".callback_interface")||key.endsWith(".unreadable_callbacks")||key.startsWith("_"));
    }
    /** Keys polled and published only on change; an old value there is unchanged, not lost. */
    static boolean hcnPolled(String key){
        return key!=null&&((key.startsWith("door.")&&key.endsWith(".raw"))||key.startsWith("display.")||key.equals("serial_port")||key.equals("car_speed_value")||key.equals("key_can_gear"));
    }
    static String describe(String key,String value,long age,String state){
        String label;
        switch(key){
            case "icar/energy.flow":label="ICar 23 · hybrid flow";break;
            case "icar/energy.raw":label="ICar 23 · engine, generator, motor, battery";break;
            case "mcu/door_bits":label="TW 0505 · door flags";break;
            case "mcu/illumination":label="TW 0204 · illumination";break;
            case "mcu/reverse":label="TW 9F1C · reverse input";break;
            case "mcu/outside_temp":label="TW 0508 · outside °C candidate";break;
            case "mcu/0x0501":case "mcu/0x0506":label=key+" · raw";break;
            case "twinfo/outside_temp":label="TW callback 18 · outside temperature";break;
            case "icar/doors_raw":case "icar/headlights":case "icar/outside_temp":
            case "icar/realtime.speed":case "icar/realtime.rpm":case "icar/extra.gear":
            case "jancar/base.gear_position":case "jancar/trip.instant_speed":
            case "jancar/climate.outside_temp":case "jancar/trip.outside_temp":
            case "jancar/light.low_beam":case "jancar/light.high_beam":label=key;break;
            default:
                if(key.startsWith("box/"))label=key+" · raw";
                else if(key.startsWith("hcn/")||key.startsWith("canlog/")){
                    // Car Info values are published when they change, so an old one is unchanged, not lost.
                    if(value==null||"unavailable".equals(state))return key+"   unavailable";
                    String k=key.substring(key.indexOf('/')+1);
                    if(age>10000)return key+"   "+value+(key.startsWith("hcn/")&&(hcnPolled(k)||hcnDiagnostic(k))?"   (unchanged "+age/1000+" s)":"   (last received "+age/1000+" s ago)");
                    return key+"   "+value;
                }
                else if(key.startsWith("jancar/door."))label=key;
                else return "";
        }
        if(value==null||age<0||"unavailable".equals(state))return label+"   unavailable";
        if(age>(key.startsWith("icar/energy.")?2500:10000)||"stale".equals(state))
            return label+"   stale ("+age/1000+" s)";
        if(!"ok".equals(state)&&!"vendor".equals(state))return label+"   unavailable";
        if(key.equals("mcu/door_bits"))value+=" · "+doorNames(value);
        if(value.length()>80)value=value.substring(0,80)+"…";
        return label+"   "+value+"   ["+state+", "+age/1000+" s]";
    }
}
