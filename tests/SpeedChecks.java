package dev.car.bridge;

/** Speed from every source without OBD: Car Info's setting, the satellite chip, and distance between positions. */
final class SpeedChecks {
    static int checks;
    static void check(boolean b,String what){checks++;if(!b)throw new AssertionError("Speed check "+checks+": "+what);}
    static boolean near(double v,double want,double tol){return Math.abs(v-want)<=tol;}
    static final double LAT=10.0,LON=20.0,M=1/111320.0;
    /** One fix a second going north at kmh, from metres "from". Returns the metres reached. */
    static double drive(SpeedMix m,String provider,long from,int seconds,double metres,double kmh,double acc,boolean hasSpeed,double chip){
        for(int i=0;i<seconds;i++){metres+=kmh/3.6;m.fix(provider,from+i*1000L,LAT+metres*M,LON,acc,hasSpeed,chip);}
        return metres;
    }
    static void run(){
        // Car Info alone.
        SpeedMix m=new SpeedMix();
        m.can("37",0);m.can("37",1000);check(Double.isNaN(m.best(1000)),"leftover setting never counts");
        m.can("38",2000);check(m.best(2000)==38,"changed setting counts");
        m.can("38",15000);check(m.best(15000)==38,"steady speed is held a while");
        m.can("38",2000+SpeedMix.HOLD_MS+1);check(Double.isNaN(m.best(2000+SpeedMix.HOLD_MS+1)),"frozen number is dropped, not shown for minutes");
        m.can("0",40000);check(m.best(40000)==0,"stopped");m.can("0",400000);check(m.best(400000)==0,"stays 0 while parked");
        m.can("abc",400001);m.can(null,400002);m.can("900",400003);check(m.best(400003)==0,"junk ignored");
        m.resetCan();m.can("0",400004);check(Double.isNaN(m.best(400004)),"ignition off starts again");

        // Frozen 0 while the car drives: satellite speed must win, and stay winning at low speed.
        m=new SpeedMix();m.can("5",0);m.can("0",1000);
        double at=drive(m,"gps",10000,8,0,50,5,true,50);m.can("0",17000);
        check(near(m.best(17000),50,1),"frozen 0 loses to satellite speed");
        at=drive(m,"gps",18000,3,at,8,5,true,8);m.can("0",20000);
        check(near(m.best(20000),8,1),"no jump back to the frozen 0 in slow traffic");
        m.can("9",20500);check(m.best(20500)==9,"Car Info is trusted again once it moves");

        // Frozen number while the car has stopped.
        m=new SpeedMix();m.can("40",0);m.can("43",1000);
        drive(m,"gps",1000,3,0,43,5,true,43);drive(m,"gps",4000,6,0,0,5,true,0);m.can("43",9000);
        check(m.best(9000)==0,"frozen 43 loses once the satellite says stopped");
        // Cruise control: same number for minutes and satellites agree.
        m=new SpeedMix();m.can("98",0);m.can("100",1000);at=0;
        at=drive(m,"gps",1000,180,at,97,5,true,97);m.can("100",180000);
        check(m.best(180000)==100,"steady cruise keeps the car's own number");

        // Nothing from Car Info.
        m=new SpeedMix();drive(m,"gps",1000,12,0,60,5,true,0);
        check(near(m.best(12000),60,3),"chip that always says 0: speed from distance");
        m=new SpeedMix();drive(m,"gps",1000,12,0,60,5,false,0);check(near(m.best(12000),60,3),"chip without speed");
        m=new SpeedMix();drive(m,"fused",1000,14,0,40,23,false,0);check(near(m.best(14000),40,4),"fused fixes of 23 m");
        check(Double.isNaN(m.best(14000+SpeedMix.FRESH_MS+1)),"no fix, no speed");
        m=new SpeedMix();at=drive(m,"gps",1000,10,0,50,5,true,50);drive(m,"gps",11000,2,at,0,5,true,0);
        check(m.best(12000)==0,"working chip stops at once");
        m=new SpeedMix();for(int i=0;i<15;i++)m.fix("gps",1000+i*1000,LAT+(i%2)*4*M,LON,8,true,.7);
        check(m.best(15000)==0,"parked jitter is 0");
        // One position jump is not driving.
        m=new SpeedMix();drive(m,"fused",1000,6,0,0,23,false,0);m.fix("fused",7000,LAT+120*M,LON,23,false,0);
        check(!(m.best(7000)>0),"single jump is not speed");
        m=new SpeedMix();m.fix("network",1000,LAT,LON,10,true,50);check(Double.isNaN(m.best(1000)),"network positions never give speed");
        m=new SpeedMix();m.fix("gps",5000,LAT,LON,5,true,50);m.fix("gps",4000,LAT,LON,5,true,90);check(near(m.best(5000),50,1),"late fix ignored");
        check("speed".equals(Unified.key("speed","best.kmh")),"mapped to car/speed");
        check(Unified.key("hcn","speed.kmh")==null,"only one writer of car/speed besides OBD");
        // An unchanged reading must still reach client apps: they may drop a speed older than 2 s.
        check(Sensors.announce(new Sensors.Sample("speed","best.kmh",40.0,"km/h","a",null,"vendor"),new Sensors.Sample("speed","best.kmh",40.0,"km/h","b",null,"vendor")),"steady speed still announced");
        check(!Sensors.announce(new Sensors.Sample("hcn","doors.live","11111",null,"a",null,"vendor"),new Sensors.Sample("hcn","doors.live","11111",null,"b",null,"vendor")),"unchanged doors stay quiet");
    }
}
