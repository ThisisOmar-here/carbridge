package dev.car.bridge;

import java.util.*;

/**
 * The "car" source: one set of key names whichever service delivered the reading (the CAN box through ICar,
 * the TW car-info service or the MCU bus, JanCar, or OBD). Each car row keeps where it came from in the pid
 * column as "source/key", and keeps the original state, so a vendor value stays a vendor value.
 * Only readings whose meaning is clear are mapped; everything else stays under its own source.
 */
final class Unified {
    private Unified(){}
    static final String SRC="car";
    /** source/key → car key. A unit after a '|' replaces the original unit. */
    private static final Map<String,String> MAP=new LinkedHashMap<>();
    static {
        MAP.put("icar/headlights","headlights");
        MAP.put("twinfo/headlight","headlights");
        MAP.put("mcu/illumination","illumination");
        MAP.put("mcu/reverse","reverse");
        MAP.put("twinfo/outside_temp","outside_temp");
        MAP.put("icar/outside_temp","outside_temp");
        MAP.put("mcu/outside_temp","outside_temp");
        MAP.put("obd/ambient_temp","outside_temp");
        // energy_flow is published by FlowRouter, which chooses between every way the unit offers.
        for(String d:new String[]{"front_left","front_right","rear_left","rear_right","hood","trunk"})MAP.put("jancar/door."+d,"door."+d);
        for(String w:UnitFrames.WHEELS){
            MAP.put("icar/tyre."+w+".pressure","tyre."+w+".pressure");
            MAP.put("icar/tyre."+w+".alarm","tyre."+w+".alarm");
        }
        MAP.put("icar/extra.fuel_remaining","fuel_remaining");
        MAP.put("obd/speed","speed");
        // Car Info's speed checked against satellites (SpeedMix). OBD "ok" still wins.
        MAP.put("speed/best.kmh","speed");
        // Outside temperature from the unit's climate broadcast (parsed to °C by HcnLink).
        MAP.put("hcn/outside_temp.c","outside_temp");
        // Tyres from Car Info's tyre page, then from box messages once learned (kPa).
        for(String w:TyreScreen.WHEELS){MAP.put("screen/tyre."+w+".pressure","tyre."+w+".pressure");MAP.put("learned/tyre."+w+".pressure","tyre."+w+".pressure");}
        MAP.put("obd/rpm","rpm");
        MAP.put("obd/coolant_temp","coolant_temp");
        MAP.put("obd/fuel_level","fuel_level");
        MAP.put("obd/engine_fuel_rate","fuel_rate");
        MAP.put("obd/mass_air_flow","mass_air_flow");
        MAP.put("obd/module_voltage","battery_voltage");
        MAP.put("obd/hybrid_battery_life","hybrid_battery_life");
        MAP.put("obd/odometer","odometer");
        MAP.put("obd/mil","check_engine");
        MAP.put("obd/dtc_stored","trouble_codes");
    }
    static String key(String source,String key){return MAP.get(source+"/"+key);}
    /** Every car key, including energy_flow, which FlowRouter publishes directly. */
    static Collection<String> keys(){TreeSet<String> k=new TreeSet<>(MAP.values());k.add("energy_flow");return k;}
    /** The car row for a sample, or null. Rows without a value are not mapped. */
    static Sensors.Sample derive(Sensors.Sample s){
        if(s==null||SRC.equals(s.source)||s.value==null)return null;
        String k=key(s.source,s.key);
        if(k==null)return null;
        String unit=s.unit;
        if("outside_temp".equals(k)&&!"°C".equals(unit))return null;
        return new Sensors.Sample(SRC,k,s.value,unit,s.source+"/"+s.key,s.hex,s.quality,s.ecu);
    }
    static boolean invalidates(Sensors.Sample input,Sensors.Sample current){
        return current!=null && (input.source+"/"+input.key).equals(current.pid);
    }
    /** A vendor value does not replace a confirmed one that is younger than five seconds. */
    static boolean replaces(Sensors.Sample next,Sensors.Sample current,long now){
        if(current==null)return true;
        boolean weaker=!"ok".equals(next.quality)&&"ok".equals(current.quality);
        return !(weaker&&now-current.tick<5000);
    }
}
