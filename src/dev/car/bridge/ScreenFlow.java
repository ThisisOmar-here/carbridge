package dev.car.bridge;

import java.util.*;

/**
 * Car Info's Toyota energy screen (layout toyota_power_fragment in com.hcn.autocan). The ids and pictures come from
 * the Car Info APK:
 *  - wheel_engine, engine_to_motor, wheel_motor, motor_to_battery are ALWAYS visible. Car Info only swaps their
 *    picture: grey (160,160,160) means off, red (238,13,15) engine power, green (41,237,15) electric power.
 *    Their visibility says nothing, so they are read by colour (ScreenColors samples the pixels inside each one).
 *  - motor_to_battery_green, wheel_to_battery_green, wheel_to_battery_green1, battery_to_motor_red, back_wheel_red
 *    start hidden (GONE) and are switched on and off, so their visibility can be read.
 * Pure Java (desktop tested).
 */
final class ScreenFlow {
    private ScreenFlow(){}
    static final String PKG="com.hcn.autocan";
    /** Arrows whose picture changes colour while they stay visible. */
    static final String[] PAINTED={"wheel_engine","engine_to_motor","wheel_motor","motor_to_battery"};
    /** Arrows Car Info shows and hides. */
    static final String[] TOGGLED={"motor_to_battery_green","wheel_to_battery_green","wheel_to_battery_green1","battery_to_motor_red","back_wheel_red"};
    static final String[] ARROWS={"wheel_engine","engine_to_motor","wheel_motor","motor_to_battery","motor_to_battery_green",
        "wheel_to_battery_green","wheel_to_battery_green1","battery_to_motor_red","back_wheel_red"};

    /** Pixel counts inside one arrow's bounds. Left and right are the outer fifths, where the arrowhead sits. */
    static final class Tally {
        int red,green,grey,colourLeft,colourRight;
        int coloured(){return red+green;}
        int total(){return red+green+grey;}
    }
    /** Counts one pixel. x is its position across the arrow's width, 0..1. */
    static void count(Tally t,int r,int g,int b,double x){
        boolean red=r>=150&&r-g>=60&&r-b>=60;
        boolean green=g>=150&&g-r>=50&&g-b>=50;
        if(red)t.red++;else if(green)t.green++;
        else if(Math.abs(r-g)<=18&&Math.abs(g-b)<=18&&r>=120&&r<=205)t.grey++;
        if(red||green){if(x<.2)t.colourLeft++;else if(x>.8)t.colourRight++;}
    }
    static final int OFF=0,RED=1,GREEN=2,UNSEEN=-1;
    /** The arrow's colour, or UNSEEN when too few of its pixels are on screen (covered, not drawn, wrong screen). */
    static int tint(Tally t){
        if(t==null||t.total()<12)return UNSEEN;
        if(t.coloured()<Math.max(8,t.total()/4))return OFF;
        return t.red>=t.green?RED:GREEN;
    }
    static final int UNKNOWN=0,TO_BATTERY=1,FROM_BATTERY=2;
    /** Arrowhead side of motor_to_battery. On Car Info's own pictures the outer fifths give 1.40 (charge) and 0.88 (discharge). */
    static int direction(Tally t){
        if(t==null||t.colourLeft+t.colourRight<16)return UNKNOWN;
        double r=t.colourRight/(double)Math.max(1,t.colourLeft);
        return r>=1.2?TO_BATTERY:r<=0.95?FROM_BATTERY:UNKNOWN;
    }

    /** The flow from arrow colours plus the toggled arrows, or null when the screen cannot be read. */
    static String fromColours(Map<String,Tally> painted,Set<String> shown){
        int e=tint(painted.get("wheel_engine")),g=tint(painted.get("engine_to_motor")),m=tint(painted.get("wheel_motor"));
        Tally bt=painted.get("motor_to_battery");int b=tint(bt);
        if(e==UNSEEN||g==UNSEEN||m==UNSEEN||b==UNSEEN)return null;
        boolean engine=e!=OFF,generator=g!=OFF,motor=m!=OFF,battery=b!=OFF;
        int dir=battery?direction(bt):UNKNOWN;
        boolean regenShown=shown.contains("wheel_to_battery_green")||shown.contains("wheel_to_battery_green1");
        boolean batteryOut=shown.contains("battery_to_motor_red")||(battery&&dir==FROM_BATTERY);
        boolean batteryIn=shown.contains("motor_to_battery_green")||(battery&&dir==TO_BATTERY);
        if(!engine&&!generator&&(regenShown||(motor&&batteryIn)))return "regen";
        if(engine&&generator&&!motor)return "engine_charge";
        if((engine||generator)&&(motor||batteryOut))return "both";
        if(engine)return "petrol";
        if(generator)return "engine_charge";
        if(motor||batteryOut)return "electric";
        if(batteryIn)return "regen";
        boolean anyShown=false;for(String id:TOGGLED)if(shown.contains(id))anyShown=true;
        return anyShown?null:"idle";
    }

    /** Without pixel colours only the toggled arrows can be read. They show regeneration and nothing else for sure,
     *  so this never guesses engine or electric (it used to call every reading "both"). */
    static String fromVisibility(Set<String> shown,int found){
        if(found==0)return null;
        if(shown.contains("wheel_to_battery_green")||shown.contains("wheel_to_battery_green1"))return "regen";
        return null;
    }
    /** Old entry point kept for callers and tests: visibility only. */
    static String flow(Set<String> shown,int found){return fromVisibility(shown,found);}
}
