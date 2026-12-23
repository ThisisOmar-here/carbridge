package dev.car.bridge;

import java.util.*;

/** Hybrid flow: router choice and memory, learned box rule, Car Info screen arrows, OBD guess. */
final class FlowChecks {
    static int checks;
    static void check(boolean b){checks++;if(!b)throw new AssertionError("Flow check "+checks);}
    static final class Mem implements FlowRouter.Store{
        final Map<String,String> m=new HashMap<>();
        public String get(String k){return m.get(k);}public void put(String k,String v){m.put(k,v);}
    }
    static ScreenFlow.Tally tally(int red,int green,int grey,int left,int right){
        ScreenFlow.Tally t=new ScreenFlow.Tally();t.red=red;t.green=green;t.grey=grey;t.colourLeft=left;t.colourRight=right;return t;
    }
    static void run(){
        // Screen arrows
        Set<String> s=new TreeSet<>();
        // Visibility alone: the four painted arrows are always visible, so it must never say both/petrol/electric.
        check(ScreenFlow.flow(s,0)==null);
        s.addAll(Arrays.asList(ScreenFlow.PAINTED));
        check(ScreenFlow.flow(s,9)==null); // the "stuck on both" bug: every reading used to be "both"
        s.add("wheel_to_battery_green");check("regen".equals(ScreenFlow.flow(s,9)));
        // Colours: grey off, red engine, green electric; arrowhead side gives the battery direction.
        Map<String,ScreenFlow.Tally> p=new HashMap<>();
        check(ScreenFlow.fromColours(p,new TreeSet<>())==null); // not on screen
        for(String id:ScreenFlow.PAINTED)p.put(id,tally(0,0,400,0,0));
        Set<String> none=new TreeSet<>();
        check("idle".equals(ScreenFlow.fromColours(p,none)));
        p.put("wheel_engine",tally(450,0,0,30,30));check("petrol".equals(ScreenFlow.fromColours(p,none)));
        p.put("wheel_motor",tally(0,600,0,500,60));p.put("motor_to_battery",tally(0,400,0,150,110));
        check("both".equals(ScreenFlow.fromColours(p,none)));
        p.put("wheel_engine",tally(0,0,400,0,0));check("electric".equals(ScreenFlow.fromColours(p,none)));
        p.put("motor_to_battery",tally(0,400,0,110,150));check("regen".equals(ScreenFlow.fromColours(p,none)));
        p.put("wheel_motor",tally(0,0,500,0,0));p.put("engine_to_motor",tally(300,0,0,100,110));
        check("engine_charge".equals(ScreenFlow.fromColours(p,none)));
        p.put("wheel_engine",tally(450,0,0,30,30));check("engine_charge".equals(ScreenFlow.fromColours(p,none)));
        for(String id:ScreenFlow.PAINTED)p.put(id,tally(0,0,400,0,0));
        check("regen".equals(ScreenFlow.fromColours(p,new TreeSet<>(Collections.singleton("wheel_to_battery_green1")))));
        check("electric".equals(ScreenFlow.fromColours(p,new TreeSet<>(Collections.singleton("battery_to_motor_red")))));
        p.put("wheel_motor",tally(0,0,3,0,0));check(ScreenFlow.fromColours(p,none)==null); // covered arrow
        // Pixel classes: Car Info's own colours.
        ScreenFlow.Tally px=new ScreenFlow.Tally();
        ScreenFlow.count(px,238,13,15,.1);ScreenFlow.count(px,41,237,15,.9);ScreenFlow.count(px,160,160,160,.5);ScreenFlow.count(px,20,30,40,.5);
        check(px.red==1&&px.green==1&&px.grey==1&&px.colourLeft==1&&px.colourRight==1);

        SpeedChecks.run();
        // Held car values: republished every 10 s for 6 h after the real reading; a republish never extends it.
        CarHold.reset();
        CarHold.keep(new Sensors.Sample("car","outside_temp",24.5,"°C","hcn/outside_temp.c",null,"vendor",null));
        check(CarHold.due(1000).size()==1&&CarHold.due(5000).isEmpty());
        List<Sensors.Sample> again=CarHold.due(12000);check(again.size()==1&&again.get(0).pid.startsWith("hold/"));
        CarHold.keep(again.get(0));
        check(CarHold.held("tyre.front_left.pressure")&&!CarHold.held("speed"));
        check(CarHold.celsius("25.5℃")==25.5&&CarHold.celsius("77°F")==25&&CarHold.celsius(31)==31&&Double.isNaN(CarHold.celsius("--")));
        check("outside_temp".equals(Unified.key("hcn","outside_temp.c"))&&"tyre.rear_left.pressure".equals(Unified.key("screen","tyre.rear_left.pressure")));
        // Fast lane: doors/reverse/ignition/gear are urgent; an unchanged value is not a change.
        check(Sensors.urgent(new Sensors.Sample("hcn","doors.live","21111",null,"cem",null,"vendor"))&&Sensors.urgent(new Sensors.Sample("hcn","ignition","true",null,"x",null,"vendor")));
        check(!Sensors.urgent(new Sensors.Sample("hcn","speed.kmh",40.0,"km/h","x",null,"vendor")));
        check(Sensors.same(new Sensors.Sample("car","speed",40.0,"km/h","a",null,"vendor"),new Sensors.Sample("car","speed",40.0,"km/h","b",null,"vendor")));
        check(!Sensors.same(new Sensors.Sample("car","speed",40.0,"km/h","a",null,"vendor"),new Sensors.Sample("car","speed",41.0,"km/h","a",null,"vendor")));
        check(!Sensors.same(null,new Sensors.Sample("car","speed",41.0,"km/h","a",null,"vendor")));
        // Car Info tyre texts
        check(TyreScreen.kpa("230kPa")==230&&TyreScreen.kpa("2.3 bar")==230&&Math.abs(TyreScreen.kpa("33psi")-227.5)<.1);
        check(TyreScreen.kpa("235")==235&&TyreScreen.kpa("2.4")==240&&Double.isNaN(TyreScreen.kpa("0"))&&Double.isNaN(TyreScreen.kpa(null)));
        // OBD guess
        check("petrol".equals(FlowRouter.fromObd(1200,40)));
        check("electric".equals(FlowRouter.fromObd(0,20)));
        check("idle".equals(FlowRouter.fromObd(0,0)));
        check(FlowRouter.fromObd(250,20)==null);
        check(FlowRouter.fromObd(Double.NaN,20)==null);

        // Router: a constant way is used but not saved; the first way with two states is saved and kept.
        FlowRouter.reset();Mem mem=new Mem();FlowRouter.store=mem;
        check(FlowRouter.decide(0)==null);
        check(!FlowRouter.note("screen","nonsense",100));
        FlowRouter.note("obd","idle",100);
        String[] d=FlowRouter.decide(200);
        check(d!=null&&"obd".equals(d[0])&&"trying".equals(d[2])&&mem.get(FlowRouter.SAVED)==null);
        FlowRouter.note("screen","electric",300);
        d=FlowRouter.decide(300);check("screen".equals(d[0])); // unproven: ranked better than OBD
        FlowRouter.note("screen","petrol",1300);
        d=FlowRouter.decide(1300);
        check("screen".equals(d[0])&&"saved".equals(d[2])&&"screen".equals(mem.get(FlowRouter.SAVED)));
        // Silent saved way: another covers, the saved one stays saved.
        FlowRouter.note("obd","electric",9000);
        d=FlowRouter.decide(9000);check("obd".equals(d[0])&&d[2].startsWith("covering")&&"screen".equals(mem.get(FlowRouter.SAVED)));
        // OBD never replaces a saved way even when proven.
        FlowRouter.note("obd","petrol",9500);d=FlowRouter.decide(9500);check("screen".equals(mem.get(FlowRouter.SAVED)));
        // A better-ranked way that proves itself replaces it (learned box frames work with Car Info closed).
        FlowRouter.note("learned","electric",10000);FlowRouter.note("learned","regen",10500);
        d=FlowRouter.decide(10500);check("learned".equals(d[0])&&"learned".equals(mem.get(FlowRouter.SAVED)));
        // Restart: the saved way is remembered before any way proves itself again.
        FlowRouter.reset();FlowRouter.store=mem;
        FlowRouter.note("screen","idle",100);FlowRouter.note("learned","electric",100);
        d=FlowRouter.decide(100);check("learned".equals(d[0])&&"saved".equals(d[2]));
        FlowRouter.forget();check("".equals(mem.get(FlowRouter.SAVED))&&FlowRouter.saved()==null);
        check(FlowRouter.method("icar","energy.flow").equals("icar")&&FlowRouter.method("car","energy.flow")==null&&FlowRouter.method("icar","x")==null);

        // Learner: byte 4 of frame 0x24 carries the flow, byte 5 is a battery level that keeps changing.
        FlowLearner.reset();FlowRouter.reset();FlowRouter.store=mem;mem.m.clear();
        String[] flows={"electric","petrol","regen","idle"};int[] code={1,2,3,0};
        long t=0;
        for(int round=0;round<12;round++)for(int k=0;k<4;k++){
            t+=700;
            byte[] f={0x5a,(byte)0xa5,3,0x24,(byte)(0x10|code[k]),(byte)(40+round+k),0};
            check(FlowLearner.feed("hiworld.0x24",f,t)==null||round>0);
            FlowLearner.feed("hiworld.0x99",new byte[]{1,2,3,(byte)(t/700)},t); // unrelated counter
            FlowLearner.truth(flows[k],t+100);
        }
        String rule=FlowLearner.rule();
        check(rule!=null&&rule.startsWith("hiworld.0x24|4|"));
        check("regen".equals(FlowLearner.feed("hiworld.0x24",new byte[]{0x5a,(byte)0xa5,3,0x24,0x13,77,0},t+5000)));
        check(FlowLearner.feed("hiworld.0x99",new byte[]{1,2,3,4},t+5000)==null);
        check(rule.equals(mem.get(FlowLearner.SAVED)));
        FlowLearner.reset();check("petrol".equals(FlowLearner.feed("hiworld.0x24",new byte[]{0x5a,(byte)0xa5,3,0x24,0x12,1,0},1)));
        check(FlowLearner.Rule.decode("x|1|255|1=bogus")==null&&FlowLearner.Rule.decode("garbage")==null);
        // One flow only teaches nothing.
        FlowLearner.forget();
        for(int i=0;i<40;i++){FlowLearner.feed("k",new byte[]{(byte)(i%3)},i*700L);FlowLearner.truth("idle",i*700L+1);}
        check(FlowLearner.rule()==null);
        FlowLearner.reset();FlowRouter.reset();
        fuel();
        System.out.println(checks+" hybrid flow and fuel checks passed.");
    }
    static void fuel(){
        // Text from Car Info's trip screen in its units.
        check(FuelRouter.parse("520 km",true)==520&&Math.abs(FuelRouter.parse("100mile",true)-160.9344)<1e-6);
        check(FuelRouter.parse("5.6L/100km",false)==5.6&&Math.abs(FuelRouter.parse("20 km/L",false)-5)<1e-9);
        check(Math.abs(FuelRouter.parse("47 MPG",false)-235.215/47)<1e-9&&Double.isNaN(FuelRouter.parse("--",true)));
        Map<String,String> t=new HashMap<>();t.put("textView3","Cruising Range");t.put("textView6","430km");t.put("textView8","5.1L/100km");
        double[] f=FuelRouter.fromScreen(t);check(f!=null&&f[0]==430&&f[1]==5.1);
        t.put("textView3","Seyir menzili");check(FuelRouter.fromScreen(t)!=null);
        t.put("textView3","Volume");check(FuelRouter.fromScreen(t)==null); // another screen with the same generic ids
        t.put("textView3","Cruising Range");t.put("textView6","99999");check(Double.isNaN(FuelRouter.fromScreen(t)[0]));
        // Router: screen first, then the learned box field replaces it once proven.
        FuelRouter.reset();Mem mem=new Mem();FlowRouter.store=mem;
        check(FuelRouter.note("screen",FuelRouter.RANGE,430,100)&&!FuelRouter.note("screen",FuelRouter.RANGE,-5,100));
        String[] d=FuelRouter.decide(FuelRouter.RANGE,100);check("screen".equals(d[0])&&"trying".equals(d[2]));
        FuelRouter.note("screen",FuelRouter.RANGE,429,2000);d=FuelRouter.decide(FuelRouter.RANGE,2000);
        check("saved".equals(d[2])&&"screen".equals(mem.get("fuel."+FuelRouter.RANGE)));
        FuelRouter.note("learned",FuelRouter.RANGE,428,3000);FuelRouter.note("learned",FuelRouter.RANGE,427,4000);
        d=FuelRouter.decide(FuelRouter.RANGE,4000);check("learned".equals(d[0])&&"learned".equals(mem.get("fuel."+FuelRouter.RANGE)));
        check(FuelRouter.decide(FuelRouter.RANGE,4000+FuelRouter.FRESH+1)==null);
        // Learner: range sits in bytes 5..6 (big endian) of frame 0x31; byte 4 is a counter.
        NumberLearner n=new NumberLearner("range");
        long time=0;int range=450;
        for(int i=0;i<30;i++){
            time+=1000;if(i%5==0)range--;
            byte[] fr={0x5a,(byte)0xa5,4,0x31,(byte)i,(byte)(range>>8),(byte)range,0};
            n.feed("hiworld.0x31",fr,time);
            n.feed("hiworld.0x40",new byte[]{9,(byte)(i*7)},time);
            n.truth(range,time+100);
        }
        check("hiworld.0x31|5|1|1.0".equals(n.rule()));
        Double v=n.feed("hiworld.0x31",new byte[]{0x5a,(byte)0xa5,4,0x31,0,1,(byte)0x90,0},time+5000);
        check(v!=null&&v==400);
        check(n.feed("hiworld.0x40",new byte[]{9,1},time)==null);
        // A number seen only once in value proves nothing.
        NumberLearner one=new NumberLearner("avg");
        for(int i=0;i<20;i++){one.feed("k",new byte[]{55},i*1000L);one.truth(5.5,i*1000L+1);}
        check(one.rule()==null);
        FuelRouter.reset();FlowRouter.reset();
    }
}
