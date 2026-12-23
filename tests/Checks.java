package dev.car.bridge;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

public class Checks {
    static int checks;
    static void check(boolean b){checks++;if(!b)throw new AssertionError("Check "+checks);}
    static void value(int pid,String hex,double expected) {
        byte[] b=Obd.replies(pid,"41"+Obd.hex(pid)+hex).get(0);
        check(Math.abs(Obd.catalog(pid).get(0).decode(b)-expected)<.00001);
    }
    static final class Payload implements JanFrames.Input {
        int left;
        Payload(int n){left=n;}
        public int bytesLeft(){return left*4;}
        public int integer(){left--;return 1;}
        public String string(){left--;return "21°C";}
        public float decimal(){left--;return 24.5f;}
    }
    /** A simulated car behind an ELM327. Engine ECU 7E8 answers every supported PID. A second module at 7EA
     * also answers speed with a different value, so the engine reply must win. */
    static final String VIN="1M8GDM9AXKP042788"; // textbook VIN with check digit X
    static final class Car implements Obd.Request {
        final boolean can,multi;
        final List<String> sent=new ArrayList<>();
        final Map<Integer,String> data=new HashMap<>();
        boolean headers;
        long[] clock;
        Car(boolean isCan,boolean multiPid,long[] time){can=isCan;multi=multiPid;clock=time;
            data.put(0x01,"81076504");data.put(0x04,"80");data.put(0x05,"7B");data.put(0x0C,"1AF8");data.put(0x0D,"58");data.put(0x2F,"FF");}
        static String frames(String ecu,String payload){
            int n=payload.length()/2;
            if(n<=7) return ecu+String.format("%02X",n)+payload+"\r";
            StringBuilder r=new StringBuilder(ecu+"10"+String.format("%02X",n)+payload.substring(0,12)+"\r");
            int seq=1;
            for(int i=12;i<payload.length();i+=14,seq++) r.append(ecu).append(String.format("2%X",seq&15)).append(payload.substring(i,Math.min(payload.length(),i+14))).append("\r");
            return r.toString();
        }
        public String ask(String cmd){
            check(cmd.matches(Elm.ALLOWED));
            sent.add(cmd); clock[0]+=5;
            if(cmd.equals("ATZ")) return "ELM327 v1.5\r";
            if(cmd.equals("ATDPN")) return can?"A6\r":"A3\r";
            if(cmd.equals("ATRV")) return "12.4V\r";
            if(cmd.equals("ATH1")){headers=true;return "OK\r";}
            if(cmd.startsWith("AT")) return "OK\r";
            if(cmd.equals("03")) return headers?"7E8 04 43 01 04 20\r":"43 04 20 00 00 00 00\r";
            if(cmd.equals("07")) return headers?"7E8024700\r":"NO DATA\r";
            if(cmd.equals("0902")){
                String hex=Obd.hex(VIN.getBytes(StandardCharsets.US_ASCII));
                if(headers) return frames("7E8","490201"+hex);
                StringBuilder r=new StringBuilder();
                String padded="000000"+hex;
                for(int i=0;i<5;i++) r.append("49 02 0").append(i+1).append(' ').append(padded.substring(i*8,i*8+8)).append("\r");
                return r.toString();
            }
            if(cmd.equals("0100")) return "41 00 98 18 00 01\r";
            if(cmd.equals("0120")) return "41 20 00 02 00 00\r";
            String body=cmd.substring(2);
            boolean count=body.length()%2==1;
            if(count) body=body.substring(0,body.length()-1);
            if(body.length()>2 && !multi) return "NO DATA\r";
            StringBuilder engine=new StringBuilder("41");
            for(int i=0;i<body.length();i+=2){
                int id=Integer.parseInt(body.substring(i,i+2),16);
                if(data.containsKey(id)) engine.append(body.substring(i,i+2)).append(data.get(id));
            }
            if(engine.length()==2) return "NO DATA\r";
            if(!headers) return engine+"\r";
            String reply=frames("7E8",engine.toString());
            if(!count && body.contains("0D") && body.indexOf("0D")%2==0) reply+=frames("7EA","410D63");
            return reply;
        }
    }
    static void adapterChecks() throws Exception {
        for(int mode=0;mode<3;mode++){
            long[] time={0};
            Car car=new Car(mode!=2,mode==0,time);
            Map<String,Object> rows=new HashMap<>();
            Map<String,String> ecus=new HashMap<>();
            String[] identity={null};
            List<String> statuses=new ArrayList<>();
            Elm.run(car,new Elm.Sink(){
                public void status(String s){statuses.add(s);}
                public boolean active(){return time[0]<3000;}
                public void value(int id,byte[] b,boolean pending,String ecu){
                    if(pending)return;
                    for(Obd.Field f:Obd.catalog(id)){rows.put(f.key,f.size==0?Obd.hex(b):f.decode(b));if(ecu!=null)ecus.put(f.key,ecu);}
                }
                public void extra(String key,Object value,String unit,String pid,String state){rows.put(key,value);}
                public void identity(String vin){identity[0]=vin;}
            },new Elm.Clock(){
                public long now(){return time[0];}
                public void sleep(long ms){time[0]+=Math.max(1,ms);}
            });
            check(Double.valueOf(88).equals(rows.get("speed")) && Double.valueOf(1726).equals(rows.get("rpm")));
            check(Double.valueOf(100).equals(rows.get("fuel_level")));
            check(Double.valueOf(1).equals(rows.get("mil")) && Double.valueOf(1).equals(rows.get("dtc_count")));
            check(Double.valueOf(12.4).equals(rows.get("adapter_voltage")));
            check("P0420".equals(rows.get("dtc_stored")));
            check(mode==2?rows.get("dtc_pending")==null:"".equals(rows.get("dtc_pending")));
            check(car.sent.indexOf("ATTP6")>0 && !car.sent.contains("ATSP6"));
            check(VIN.equals(identity[0]));
            check((mode==2?"ISO 9141-2":"ISO 15765-4 CAN 11-bit 500k").equals(rows.get("protocol")));
            if(mode!=2)check(String.valueOf(rows.get("ecus")).equals("7E8,7EA"));
            int fast=0,fuel=0,multi=0;
            for(String c:car.sent){
                if(c.startsWith("01") && c.length()>=4 && !c.matches("01[02468ACE]0")){
                    String body=c.substring(2);
                    for(int i=0;i+1<body.length();i+=2){String p=body.substring(i,i+2);if(p.equals("0D"))fast++;if(p.equals("2F"))fuel++;}
                    if(body.length()>=4)multi++;
                }
            }
            check(fast>=15 && fast<=31);   // about ten times a second for three seconds
            check(fuel==(mode==1?3:1));    // slow tier: once in ten seconds (mode 1 adds two failed batches)
            if(mode==0){check(multi>0 && "7E8".equals(ecus.get("speed")) && car.sent.contains("ATH1"));}
            if(mode==1){check(statuses.contains("4 PIDs advertised · single PID polling") || statuses.stream().anyMatch(x->x.endsWith("single PID polling")));}
            if(mode==2){check(multi==0 && !car.sent.contains("ATH1"));}
        }
        carChecks();
        check(Obd.dtc(0x04,0x20).equals("P0420") && Obd.dtc(0xC1,0x23).equals("U0123") && Obd.dtc(0x41,0x00).equals("C0100"));
        List<Obd.Message> two=Obd.messages("7E8 10 0C 41 0C 1A F8 0D 58\r7EA 03 41 0D 63\r7E8 21 05 7B 11 40 2F FF AA\r",true);
        check(two.size()==2 && "7EA".equals(two.get(0).ecu) && "7E8".equals(two.get(1).ecu));
        Map<Integer,byte[]> v=Obd.mode01(two.get(1).data,Arrays.asList(0x0C,0x0D,0x05,0x11,0x2F));
        check(v.size()==5 && (v.get(0x2F)[0]&255)==0xFF && (v.get(0x0D)[0]&255)==0x58);
        check(Obd.messages("18DAF110 03 41 0D 58",true).get(0).ecu.equals("18DAF110"));
        check(Obd.messages("7E8 21 00 00",true).isEmpty());
        check(Obd.mode01(new byte[]{0x41,0x0D,0x58,(byte)0xE5,1},Arrays.asList(0x0D,0xE5)).size()==1);
        check(Obd.troubleCodes(Obd.messages("43 01 33 00 00 00 00",false),3,false).equals(Arrays.asList("P0133")));
        check(Obd.length(0x0C)==2 && Obd.length(0x01)==4 && Obd.length(0xE5)==-1);
        check(Elm.interval(0x0D)==100 && Elm.interval(0x2F)==10000 && Elm.interval(0x05)==1000);
        check(!"04".matches(Elm.ALLOWED) && !"0101020304050607".matches(Elm.ALLOWED) && "010C0D1".matches(Elm.ALLOWED));
    }
    static void unitChecks(){
        // ICar getters: -1 and non-numbers mean no value.
        check(UnitFrames.getterFloat(Float.floatToIntBits(42.5f))==42.5f);
        check(UnitFrames.getterFloat(Float.floatToIntBits(-1f))==null);
        check(UnitFrames.getterFloat(Float.floatToIntBits(Float.NaN))==null);
        check(UnitFrames.getterInt(-1)==null&&UnitFrames.getterInt(3)==3);
        // Hybrid power flow, same mapping as the launcher.
        check("electric".equals(UnitFrames.flow(0,0,1,2)));check("regen".equals(UnitFrames.flow(0,0,2,1)));
        check("both".equals(UnitFrames.flow(1,0,1,0)));check("engine_charge".equals(UnitFrames.flow(0,1,0,1)));
        check("petrol".equals(UnitFrames.flow(1,0,0,0)));check("idle".equals(UnitFrames.flow(0,0,0,0)));
        check(UnitFrames.flow(7,0,0,0)==null);
        // Headlights: only beam bits are evidence; otherwise the plain flag.
        check(UnitFrames.headlights(0,0x40)==1);check(UnitFrames.headlights(0,0x01)==0);check(UnitFrames.headlights(-1,-1)==null);
        // Outside temperature word: 25 C, 77 F, a half degree, and the empty values.
        check(UnitFrames.outside((125<<8))==25.0);check(UnitFrames.outside((137<<8)|1)==25.0);
        check(UnitFrames.outside((125<<8)|0x80)==25.5);check(UnitFrames.outside(65535)==null);check(UnitFrames.outside(255)==null);
        // TW car-info callbacks.
        check(Integer.valueOf(1).equals(UnitFrames.twinfo(2,new Object[]{true}).get("headlight")[0]));
        Object[] t=UnitFrames.twinfo(18,new Object[]{77f,"℉"}).get("outside_temp");
        check(Double.valueOf(25.0).equals(t[0])&&"°C".equals(t[1])&&"ok".equals(t[2]));
        check("vendor".equals(UnitFrames.twinfo(18,new Object[]{20f,"?"}).get("outside_temp")[2]));
        check(UnitFrames.twinfo(4,new Object[]{12.5f,"km"}).get("cb4")[0].equals(12.5f));
        check(UnitFrames.twinfo(50,new Object[]{3,4}).containsKey("cb50.1"));
        check(UnitFrames.twinfo(2,new Object[]{1,2}).isEmpty()&&UnitFrames.twinfo(99,new Object[]{}).isEmpty());
        // MCU bus: named rows and the raw id row.
        check(Integer.valueOf(1).equals(UnitFrames.mcu(0x0204,1,0,null).get("illumination")[0]));
        check("0x88".equals(UnitFrames.mcu(0x0505,0,0,new byte[]{(byte)0x8f}).get("door_bits")[0]));
        check(Double.valueOf(31).equals(UnitFrames.mcu(0x0508,0,0,new byte[]{0,31}).get("outside_temp")[0]));
        check(Integer.valueOf(1).equals(UnitFrames.mcu(0x9f1c,1,0,null).get("reverse")[0]));
        check(UnitFrames.mcu(0x0301,5,6,new byte[]{1,2}).get("0x0301")[0].equals("a1=5 a2=6 0102"));
        for(short id:UnitFrames.MCU_IDS)check((id&0xffff)!=0x9e00&&(id&0xffff)!=0x9e11&&(id&0xffff)!=0x9f00);
        // Car Info vehicle numbers: only unique Camry numbers next to a CAN or car-type key.
        check(UnitFrames.carInfoEntry("persist.hcn.cartype","13288")[1].equals("Hiworld"));
        check(UnitFrames.carInfoEntry("can_type","1105")!=null);
        check(UnitFrames.carInfoEntry("can_type","6300")==null);
        check(UnitFrames.carInfoEntry("screen_brightness","13288")==null);
        check(UnitFrames.carInfoEntry("can_type","13288x")==null);
        check(dev.car.bridge.Car.relevantKey("persist.hcn.cartype")&&dev.car.bridge.Car.relevantKey("autocan_car"));
    }
    static void listChecks(){
        // A small list in the CarType format, written for this test.
        String xml="<?xml version=\"1.0\"?><cartype><company name=\"No Canbus\" id=\"NO\" pid=\"-1\" value=\"-1\" />"
            +"<!--comment <car name=\"hidden\" id=\"H\" pid=\"T1\" value=\"1\"/> -->"
            +"<company name=\"Hiworld\" id=\"HW\" pid=\"-1\" value=\"3\" /><brand name=\"Toyota/Lexus\" id=\"HW_1\" pid=\"HW\" value=\"-1\" />"
            +"<brandType name=\"Camry\" id=\"T1\" pid=\"HW_1\" value=\"-1\"/>"
            +"<car name=\"2012-Present Camry (North America)\" id=\"C1\" pid=\"T1\" value=\"13288\" />"
            +"<car name=\"2015 Camry Hybrid\" id=\"C2\" pid=\"T1\" value=\"500\" />"
            +"<brandType name=\"ES\" id=\"T2\" pid=\"HW_1\" value=\"-1\"/><car name=\"Lexus 18 ES200\" id=\"C3\" pid=\"T2\" value=\"9162\"/>"
            +"<company name=\"Raise\" id=\"RZC\" pid=\"-1\" value=\"2\" /><brand name=\"Honda\" id=\"R_1\" pid=\"RZC\" value=\"-1\" />"
            +"<brandType name=\"Accord\" id=\"T3\" pid=\"R_1\" value=\"-1\"/><car name=\"2014 Accord &amp; Hybrid\" id=\"C4\" pid=\"T3\" value=\"500\"/></cartype>";
        CarList l=CarList.parse(xml);
        // HCN link status rows are not car input; polled rows say "unchanged", callback rows say "last received".
        check(CamryCodes.hcnDiagnostic("data_service"));check(CamryCodes.hcnDiagnostic("data_service.registered"));
        check(CamryCodes.hcnDiagnostic("data_service.first_callback"));check(!CamryCodes.hcnDiagnostic("data_service.text"));
        check(!CamryCodes.hcnDiagnostic("door.front_left.raw"));check(CamryCodes.hcnPolled("door.trunk.raw"));
        check(CamryCodes.hcnPolled("car_speed_value"));check(!CamryCodes.hcnPolled("reverse"));
        check(CamryCodes.describe("hcn/car_speed_value","0",20000,"vendor").contains("unchanged 20 s"));
        check(CamryCodes.describe("hcn/reverse","1",20000,"vendor").contains("last received 20 s ago"));
        check(CamryCodes.describe("canlog/0x12","00",3000,"vendor").equals("canlog/0x12   00"));
        check(CamryCodes.describe("hcn/reverse",null,-1,"unavailable").endsWith("unavailable"));
        check(CamryCodes.setting(l,"can_type","13288").contains("North America"));
        check(CamryCodes.setting(l,"can_type","13288").contains("Hiworld"));
        check(CamryCodes.setting(l,"can_type","0x33E8").contains("13288"));
        check(CamryCodes.setting(l,"can_type","500").contains("ambiguous"));
        check(CamryCodes.setting(l,"can_type","500").contains("Honda"));
        check(CamryCodes.setting(l,"screen_timeout","13288").isEmpty());
        check(CamryCodes.setting(l,"can_type","1117").contains("absent from installed"));
        check(CamryCodes.setting(l,"can_type","14385").contains("different market"));
        check(CamryCodes.setting(new CarList(),"can_type","1105").contains("reference only"));
        check(CamryCodes.setting(new CarList(),"can_type","500").contains("unknown"));
        check(CamryCodes.setting(l,"canbox","G-RZ-FT52").contains("Raise"));
        check(CamryCodes.setting(l,"canbox","TYF1.20").contains("Hiworld"));
        check(CamryCodes.setting(l,"canbox","TYF11").isEmpty());
        check(CamryCodes.setting(l,"canbox","RP5-TY-001").contains("Simple Soft"));
        check(CamryCodes.setting(l,"canbox","RP5-TY-001C").isEmpty());
        check(CamryCodes.setting(l,"can_id","0").contains("unconfirmed"));
        check(CamryCodes.setting(l,"can_type","0xFFFFFFFF").isEmpty());
        check(CamryCodes.setting(l,"car_type","2013").contains("unknown"));
        check(CamryCodes.setting(l,"can_type","0x33E8").equals(CamryCodes.setting(l,"can_type","13288")));
        check(l.matching("13288").size()==1&&l.matching("500").size()==2);
        check(CamryCodes.setting(l,"car_model","13288").isEmpty());
        String file="/jancar/config/can_config.json";
        check(CamryCodes.setting(l,file,"{\"strCanIds\":\"[ 0 ]\"}").contains("No Can"));
        check(CamryCodes.setting(l,file,"{\"strCanIds\":\"[ 13288, 500 ]\"}").contains("separate JanCar"));
        check(!CamryCodes.setting(l,file,"{\"strCanIds\":[13288]}").contains("Hiworld"));
        check(CamryCodes.report(l,"can_type = 13288\ncan_type = 500").contains("ambiguous"));
        check(CamryCodes.report(l,"").contains("unknown"));
        check(!CamryCodes.setting(l,"can_type","500").contains("North America"));
        check(!CamryCodes.setting(l,"can_type","9162").contains("Camry"));
        check(CamryCodes.describe("icar/energy.raw","1,0,1,2",200,"vendor").contains("1,0,1,2"));
        check(CamryCodes.doorNames("0x40").equals("front left"));
        check(CamryCodes.doorNames("0x88").equals("front right, trunk"));
        check(CamryCodes.doorNames("0x30").equals("rear left, rear right"));
        check(CamryCodes.doorNames("0x0").equals("no bits set"));
        check(CamryCodes.doorNames("0xff").equals("unknown"));
        check(CamryCodes.doorNames(null).equals("unknown"));
        check(CamryCodes.describe("icar/energy.flow","regen",2499,"vendor").contains("regen"));
        check(!CamryCodes.describe("icar/energy.flow","regen",2501,"vendor").contains("regen"));
        check(CamryCodes.describe("icar/energy.flow","regen",5,"stale").contains("stale"));
        check(CamryCodes.describe("icar/energy.flow","regen",-1,"vendor").contains("unavailable"));
        check(CamryCodes.describe("obd/hybrid_battery_life","60",1,"ok").isEmpty());
        check(CamryCodes.describe("mcu/door_bits","0x40",10,"vendor").contains("front left"));
        check(CamryCodes.describe("mcu/door_bits","0x40",12000,"vendor").contains("stale"));
        check(CamryCodes.describe("box/2E.24","40",200,"vendor").contains("raw"));
        check(!CamryCodes.describe("box/2E.24","40",200,"vendor").contains("front left"));
        check(l.matching("  TOYOTA   camry ").size()==2);
        check(l.matching("Camry Honda").isEmpty());
        check(l.matching("accord hybrid").get(0).id.equals("C4"));
        check(l.matching("Hiworld America").get(0).id.equals("C1"));
        check(l.matching("[*").isEmpty());
        check(l.cars==4&&l.companies.size()==3);
        check(l.unique(13288)&&!l.unique(500)&&!l.unique(1));
        CarList.Node c1=l.byId.get("C1");
        check("Hiworld".equals(l.company(c1).name));
        check("Hiworld › Toyota/Lexus › Camry › 2012-Present Camry (North America)".equals(l.path(c1)));
        dev.car.bridge.Car.Profile p=l.profile(c1,dev.car.bridge.Car.CHOSEN);
        check("Toyota".equals(p.make)&&"Camry".equals(p.model)&&p.year==0&&p.powertrain.isEmpty());
        p=l.profile(l.byId.get("C2"),dev.car.bridge.Car.CHOSEN);check(p.year==2015&&"Hybrid".equals(p.powertrain));
        p=l.profile(l.byId.get("C3"),dev.car.bridge.Car.CHOSEN);check("Lexus".equals(p.make)&&"ES".equals(p.model));
        p=l.profile(l.byId.get("C4"),dev.car.bridge.Car.CHOSEN);check("Honda".equals(p.make)&&"Accord".equals(p.model)&&"Hybrid".equals(p.powertrain));
        check("2014 Accord & Hybrid".equals(l.byId.get("C4").name));
        check(l.search("camry").size()==2&&l.carsWithValue(500).size()==2);
        check(CarList.parse("").isEmpty()&&CarList.parse(null).isEmpty());
        // Ranges give no year.
        check(dev.car.bridge.Car.recognize("Toyota 2012-Present Camry").year==0);
        check(dev.car.bridge.Car.recognize("Toyota Camry 2013").year==2013);
        check(dev.car.bridge.Car.recognize("2012至今 凯美瑞").year==0);
        // One key per meaning, whichever service delivered it; the origin is kept.
        Sensors.Sample car=Unified.derive(new Sensors.Sample("twinfo","headlight",1,"boolean","cb2",null,"ok"));
        check("car".equals(car.source)&&"headlights".equals(car.key)&&"twinfo/headlight".equals(car.pid));
        check(Unified.derive(new Sensors.Sample("icar","outside_temp",21.5,"°C",null,null,"vendor")).quality.equals("vendor"));
        check(Unified.derive(new Sensors.Sample("jancar","climate.outside_temp","21","vendor",null,null,"vendor"))==null);
        check(Unified.derive(new Sensors.Sample("icar","outside_temp",null,"°C",null,null,"unavailable"))==null);
        check(Unified.derive(new Sensors.Sample("icar","doors_raw",3,"",null,null,"vendor"))==null);
        check(Unified.derive(car)==null);
        Sensors.Sample ok=Unified.derive(new Sensors.Sample("obd","speed",50.0,"km/h","010D","32","ok"));
        Sensors.Sample vendor=Unified.derive(new Sensors.Sample("mcu","reverse",1,"boolean",null,null,"vendor"));
        check(Unified.replaces(ok,null,0)&&!Unified.replaces(vendor,ok,ok.tick+1000)&&Unified.replaces(vendor,ok,ok.tick+6000));
        Sensors.Sample lost=new Sensors.Sample("obd","speed",null,"km/h",null,null,"unavailable");
        check(Unified.invalidates(lost,ok)&&!Unified.invalidates(lost,vendor)&&!Unified.invalidates(lost,null));
        check(Unified.keys().contains("speed")&&Unified.keys().contains("energy_flow"));
    }
    static void carChecks(){
        check(dev.car.bridge.Car.checkDigit(VIN) && !dev.car.bridge.Car.checkDigit("1M8GDM9A1KP042788"));
        check(dev.car.bridge.Car.plausible(VIN) && !dev.car.bridge.Car.plausible("1M8GDM9AXKP04278O"));
        // A made-up 2013 Camry Hybrid VIN with a valid check digit, built from the documented pattern.
        String camry=null;
        for(char c:"0123456789X".toCharArray()){String v="4T1BD1FK"+c+"DU123456";if(dev.car.bridge.Car.checkDigit(v))camry=v;}
        dev.car.bridge.Car.Profile p=dev.car.bridge.Car.decode(camry,2026);
        check("Toyota".equals(p.make)&&"Camry Hybrid".equals(p.model)&&p.year==2013&&"Hybrid".equals(p.powertrain));
        check(dev.car.bridge.Car.year(VIN,2026)==1989);       // digit in position 7: 1980-2009 cycle
        check(dev.car.bridge.Car.year("JTDKB20U083000000",2026)==2008); // outside North America: latest cycle
        check(dev.car.bridge.Car.decode("4T1BD1FK0DU123456",2026)==dev.car.bridge.Car.NONE); // bad check digit
        String hex=Obd.hex(VIN.getBytes(StandardCharsets.US_ASCII));
        check(VIN.equals(dev.car.bridge.Car.vin(Obd.messages("014\r0: 490201"+hex.substring(0,6)+"\r1: "+hex.substring(6,20)+"\r2: "+hex.substring(20)+"\r",false))));
        dev.car.bridge.Car.Profile r=dev.car.bridge.Car.recognize("TOYOTA_CAMRY_2012-2017_HIWORLD");
        check("Toyota".equals(r.make)&&"Camry".equals(r.model)&&r.year==0&&r.powertrain.isEmpty());
        r=dev.car.bridge.Car.recognize("丰田凯美瑞 2013 双擎");
        check("Toyota".equals(r.make)&&"Camry".equals(r.model)&&r.year==2013&&"Hybrid".equals(r.powertrain));
        check(!dev.car.bridge.Car.recognize("304").known()&&!dev.car.bridge.Car.recognize("skip it").known());
        check(dev.car.bridge.Car.relevantKey("persist.sys.cartype")&&dev.car.bridge.Car.relevantKey("canbus_type"));
        check(!dev.car.bridge.Car.relevantKey("ro.product.brand")&&!dev.car.bridge.Car.relevantKey("sim_card_state")&&!dev.car.bridge.Car.relevantKey("carrier_name"));
        dev.car.bridge.Car.Profile mine=new dev.car.bridge.Car.Profile("Toyota","Camry Hybrid",2013,"Hybrid",dev.car.bridge.Car.CHOSEN);
        dev.car.bridge.Car.Profile found=dev.car.bridge.Car.recognize("Hyundai Sonata");
        check(dev.car.bridge.Car.fromHeadUnit(mine,"a",found,"a").profile==mine);
        dev.car.bridge.Car.Decision d=dev.car.bridge.Car.fromHeadUnit(mine,"a",found,"b");
        check(d.profile==mine&&d.note.contains("changed"));
        check(dev.car.bridge.Car.fromHeadUnit(dev.car.bridge.Car.NONE,"",found,"b").profile==found);
        check(dev.car.bridge.Car.fromHeadUnit(dev.car.bridge.Car.NONE,"",dev.car.bridge.Car.NONE,"b").note.contains("Choose"));
        check(dev.car.bridge.Car.merge(mine,"",p,"x")==mine && dev.car.bridge.Car.merge(p.as("confirmed"),"x",found,"y")==found);
        // Remembered vehicles: first in the list, prints move to the latest choice, survive a save and load.
        dev.car.bridge.Car.Profile hy=new dev.car.bridge.Car.Profile("Hyundai","Sonata",2015,"Petrol",dev.car.bridge.Car.CHOSEN);
        List<dev.car.bridge.Car.Saved> g=dev.car.bridge.Car.remember(new ArrayList<>(),mine,"vinA","unit1",1);
        g=dev.car.bridge.Car.remember(g,hy,"vinB","",2);
        check(g.size()==2&&dev.car.bridge.Car.same(g.get(0).profile,hy)&&g.get(1).unit.equals("unit1"));
        check(dev.car.bridge.Car.same(dev.car.bridge.Car.find(g,"vinA","").profile,mine));
        check(dev.car.bridge.Car.same(dev.car.bridge.Car.find(g,"","unit1").profile,mine));
        g=dev.car.bridge.Car.remember(g,hy,"","unit1",3);      // choosing again on this head unit moves the binding
        check(g.size()==2&&dev.car.bridge.Car.same(dev.car.bridge.Car.find(g,"","unit1").profile,hy)&&g.get(0).vin.equals("vinB"));
        check(dev.car.bridge.Car.find(dev.car.bridge.Car.unbind(g,"","unit1"),"","unit1")==null&&dev.car.bridge.Car.unbind(g,"","unit1").size()==2);
        check(dev.car.bridge.Car.forget(g,hy).size()==1);
        dev.car.bridge.Car.Saved back=dev.car.bridge.Car.Saved.decode(g.get(0).encode());
        check(back!=null&&dev.car.bridge.Car.same(back.profile,hy)&&back.unit.equals("unit1")&&back.used==3&&"chosen".equals(back.profile.origin));
        check(dev.car.bridge.Car.Saved.decode("broken")==null);
        for(int i=0;i<15;i++)g=dev.car.bridge.Car.remember(g,new dev.car.bridge.Car.Profile("Kia","Car"+i,2020,"",dev.car.bridge.Car.CHOSEN),"","",10+i);
        check(g.size()==dev.car.bridge.Car.MAX_SAVED);
        check(dev.car.bridge.Car.fingerprint(VIN).length()==16 && !dev.car.bridge.Car.fingerprint(VIN).contains("1M8"));
    }
    public static void main(String[] args) throws Exception {
        FlowChecks.run();
        DirectChecks.run();
        StressChecks.run();
        value(12,"1AF8",1726); value(13,"58",88); value(5,"7B",83); value(6,"80",0);
        value(0x42,"36B0",14); value(0x2f,"FF",100);value(0x32,"FFFC",-1);
        value(0x5e,"0064",5);value(0x5c,"82",90);value(0x10,"04D2",12.34);
        check(Obd.catalog(12).get(0).decode(new byte[]{1})==null);
        check(Obd.catalog(0x14).get(1).decode(new byte[]{1,-1})==null);
        check(Obd.replies(13,"NO DATA\r41 0C 11 00\r410D1\r410DXX").isEmpty());
        check(Obd.replies(0x64,"007\r0: 41 64 01 02 03 04\r1: 05\r>").get(0).length==5);
        check(Obd.replies(0x64,"007\r0: 41 64 01 02 03 04").isEmpty());
        check(Obd.discover(cmd->cmd.equals("0100")?"410000100001\r410000080000":"412000000000")
            .equals(Arrays.asList(12,13)));
        check(Obd.discover(cmd->"NO DATA").isEmpty());
        check(Obd.discover(cmd->"41"+cmd.substring(2)+"FFFFFFFF").size()==248);
        int n=0;
        Set<String> keys=new HashSet<>();
        StringBuilder csv=new StringBuilder("source,key,unit,pid_or_callback\n");
        for(Map.Entry<Integer,List<Obd.Field>> e:Obd.fields.entrySet()){
            for(Obd.Field f:e.getValue()){
                check(keys.add(f.key)); check(f.decode(new byte[8])!=null);
                csv.append("obd,"+f.key+","+f.unit+",01"+Obd.hex(e.getKey())+"\n");n++;
            }
        }
        int[] sizes={0,1,1,5,5,1,6,1,5,17,49,7,13,5,5};
        for(int code=1;code<=14;code++) {
            Map<String,Object> rows=JanFrames.decode(code,new Payload(sizes[code]+(code>=9 && code<=12?1:0)));
            check(rows.size()==sizes[code]);
            for(String k:rows.keySet()){
                check(keys.add(k));
                csv.append("jancar,"+k+","+(code==6||code==7?"boolean":"vendor")+","+code+"\n");
            }
            if(code==6)check(rows.get("door.front_left").equals(1));
            if(code==11)check(rows.get("trip.instant_speed").equals(24.5f));
            if(code==8)check(rows.get("climate.outside_temp").equals("21°C"));
        }
        try{JanFrames.decode(9,new Payload(5));throw new AssertionError();}catch(IllegalArgumentException correct){checks++;}
        ByteArrayOutputStream sent=new ByteArrayOutputStream();
        Elm.Port port=new Elm.Port(new ByteArrayInputStream("OK\r>".getBytes(StandardCharsets.US_ASCII)),sent);
        check(port.ask("ATE0").contains("OK") && sent.toString("US-ASCII").equals("ATE0\r"));
        unitChecks();
        listChecks();
        adapterChecks();
        try{port.ask("04");throw new AssertionError();}catch(IOException safe){checks++;}
        Sensors.clear("obd","Stopped");Sensors.clear("jancar","Stopped");
        for(int id:new int[]{5,12,13}){
            Obd.Field f=Obd.catalog(id).get(0);
            byte[] b=Obd.replies(id,id==12?"410C1AF8":id==13?"410D58":"41057B").get(0);
            Sensors.put(new Sensors.Sample("obd",f.key,f.decode(b),f.unit,"01"+Obd.hex(id),Obd.hex(b),"ok","7E8"));
        }
        Sensors provider=new Sensors();
        android.database.MatrixCursor c=(android.database.MatrixCursor)provider.query(Sensors.URI,null,null,null,null);
        // Three status rows (flow, jancar, obd), three OBD rows, the same three under "car" with their origin,
        // and the hybrid flow the router guessed from rpm and speed (engine turning at 88 km/h: petrol).
        check(c.rows.size()==10);
        Object[] flow=c.rows.get(4);
        check("car".equals(flow[0])&&"energy_flow".equals(flow[1])&&"petrol".equals(flow[2])&&"flow/obd".equals(flow[7]));
        Object[] carRpm=c.rows.get(5);
        check("car".equals(carRpm[0])&&"rpm".equals(carRpm[1])&&"obd/rpm".equals(carRpm[7])&&carRpm[2].equals(1726.0));
        Object[] rpm=c.rows.get(8);
        check("rpm".equals(rpm[1]) && rpm[2].equals(1726.0) && "ok".equals(rpm[6]) && "010C".equals(rpm[7]) && "7E8".equals(rpm[9]));
        check(((android.database.MatrixCursor)provider.query(Sensors.URI,null,Sensors.KEYS,new String[]{"obd/speed"},null)).rows.size()==4);
        android.content.ContentResolver.notified=0;
        check(provider.onCreate());
        Sensors.put(new Sensors.Sample("obd","speed",0.0,"km/h","010D","00","ok"));
        Sensors.put(new Sensors.Sample("obd","speed",1.0,"km/h","010D","01","ok"));
        Thread.sleep(400);
        check(android.content.ContentResolver.notified==1);
        android.os.SystemClock.tick=31000;
        check("stale".equals(Sensors.snapshot().rows.get(3)[6]));
        Sensors.clear("obd","Stopped");check(Sensors.snapshot().rows.size()==3);
        try{provider.delete(Sensors.URI,null,null);throw new AssertionError();}catch(UnsupportedOperationException safe){checks++;}
        java.nio.file.Files.write(java.nio.file.Paths.get("docs","SENSORS.csv"),csv.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println(checks+" checks passed. "+n+" OBD fields from "+Obd.fields.size()+" Mode 01 PIDs and "+(keys.size()-n)+" JanCar fields.");
    }
}
