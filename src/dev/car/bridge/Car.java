package dev.car.bridge;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Vehicle identity. Detected offline from the VIN (OBD Mode 09 PID 02), confirmed or chosen by the user.
 * The VIN itself never leaves this class: only make, model, year and powertrain are published, and only a
 * one-way fingerprint is stored so a different car can be noticed. */
final class Car {
    static final class Profile {
        final String make,model,powertrain,origin;
        final int year;
        Profile(String make,String model,int year,String powertrain,String origin){
            this.make=make==null?"":make.trim();this.model=model==null?"":model.trim();this.year=year;
            this.powertrain=powertrain==null?"":powertrain.trim();this.origin=origin;
        }
        boolean known(){return !make.isEmpty()||!model.isEmpty()||year>0;}
        Profile as(String newOrigin){return new Profile(make,model,year,powertrain,newOrigin);}
        /** Cars sold in the US from 2008 must use CAN, so CAN is tried first unless the car is older. */
        boolean canFirst(){return year==0||year>=2008;}
        String title(){
            StringBuilder b=new StringBuilder();
            if(year>0)b.append(year).append(' ');
            b.append(make);
            if(!model.isEmpty())b.append(b.length()>0?" ":"").append(model);
            return b.length()==0?"Unknown vehicle":b.toString().trim();
        }
    }
    static final String DETECTED="detected",CONFIRMED="confirmed",CHOSEN="chosen",UNKNOWN="unknown";
    static final Profile NONE=new Profile("","",0,"",UNKNOWN);
    static final Profile[] PRESETS={new Profile("Toyota","Camry Hybrid",2013,"Hybrid",CHOSEN)};
    static final String[] POWERTRAINS={"Petrol","Hybrid","Plug-in hybrid","Electric","Diesel"};

    // World manufacturer identifiers (first three VIN characters, or the first two where shown).
    private static final String[][] WMI={
        {"JTH","Lexus"},{"JTJ","Lexus"},{"2T2","Lexus"},{"58A","Lexus"},
        {"JT","Toyota"},{"4T1","Toyota"},{"4T3","Toyota"},{"4T4","Toyota"},{"5TD","Toyota"},{"5TE","Toyota"},
        {"5TF","Toyota"},{"2T1","Toyota"},{"2T3","Toyota"},
        {"KMH","Hyundai"},{"KM8","Hyundai"},{"5NP","Hyundai"},
        {"KNA","Kia"},{"KND","Kia"},{"5XY","Kia"},{"3KP","Kia"},
        {"JNK","Infiniti"},{"JNR","Infiniti"},{"JN1","Nissan"},{"JN8","Nissan"},{"1N4","Nissan"},{"1N6","Nissan"},{"3N1","Nissan"},
        {"JH4","Acura"},{"19U","Acura"},{"JHM","Honda"},{"1HG","Honda"},{"2HG","Honda"},{"5FN","Honda"},{"5J6","Honda"},{"SHH","Honda"},
        {"JA3","Mitsubishi"},{"JA4","Mitsubishi"},{"JMB","Mitsubishi"},{"JMY","Mitsubishi"},
        {"JM1","Mazda"},{"JM3","Mazda"},{"JF1","Subaru"},{"JF2","Subaru"},{"4S3","Subaru"},{"4S4","Subaru"},
        {"JS2","Suzuki"},{"JS3","Suzuki"},
        {"1FA","Ford"},{"1FM","Ford"},{"1FT","Ford"},{"2FM","Ford"},{"3FA","Ford"},{"WF0","Ford"},
        {"1G1","Chevrolet"},{"1GC","Chevrolet"},{"2G1","Chevrolet"},{"3G1","Chevrolet"},{"KL1","Chevrolet"},
        {"1GT","GMC"},{"1G6","Cadillac"},
        {"WDB","Mercedes-Benz"},{"WDC","Mercedes-Benz"},{"WDD","Mercedes-Benz"},{"W1K","Mercedes-Benz"},
        {"W1N","Mercedes-Benz"},{"4JG","Mercedes-Benz"},
        {"WBA","BMW"},{"WBS","BMW"},{"WBX","BMW"},{"5UX","BMW"},{"5YM","BMW"},
        {"WVW","Volkswagen"},{"WVG","Volkswagen"},{"3VW","Volkswagen"},{"1VW","Volkswagen"},
        {"WAU","Audi"},{"WA1","Audi"},{"WP0","Porsche"},{"WP1","Porsche"},
        {"VF1","Renault"},{"VF3","Peugeot"},{"VF7","Citroën"},
        {"SAL","Land Rover"},{"SAJ","Jaguar"},{"YV1","Volvo"},{"YV4","Volvo"},
        {"5YJ","Tesla"},{"7SA","Tesla"},
        {"LGX","BYD"},{"L6T","Geely"},{"LVV","Chery"},{"LS5","Changan"},{"LSJ","MG"}};
    // Model patterns (VIN characters 1-8) that are specific enough to name. Anything else reports make and year
    // only. The user is always asked to confirm a detected model.
    private static final String[][] MODELS={
        {"4T1BD1FK","Camry Hybrid","Hybrid"},  // XV50, 2.5 L 2AR-FXE, built in Kentucky
        {"4T1BF1FK","Camry","Petrol"},         // XV50, 2.5 L 2AR-FE
        {"4T1BK1FK","Camry","Petrol"}};        // XV50, 3.5 L 2GR-FE

    // Names that may appear in a head unit's car selection, in English or Chinese. Model implies make.
    private static final String[][] MAKES={{"toyota|丰田","Toyota"},{"lexus|雷克萨斯","Lexus"},{"hyundai|现代","Hyundai"},
        {"\\bkia\\b|起亚","Kia"},{"nissan|日产","Nissan"},{"honda|本田","Honda"},{"mitsubishi|三菱","Mitsubishi"},
        {"mazda|马自达","Mazda"},{"ford|福特","Ford"},{"chevrolet|雪佛兰","Chevrolet"},{"volkswagen|\\bvw\\b|大众","Volkswagen"},
        {"mercedes|benz|奔驰","Mercedes-Benz"},{"\\bbmw\\b|宝马","BMW"},{"audi|奥迪","Audi"}};
    private static final String[][] NAMED={{"camry|凯美瑞","Toyota","Camry"},{"corolla|卡罗拉","Toyota","Corolla"},
        {"prius|普锐斯","Toyota","Prius"},{"rav ?4|荣放","Toyota","RAV4"},{"land ?cruiser|兰德酷路泽","Toyota","Land Cruiser"},
        {"hilux","Toyota","Hilux"},{"yaris|雅力士","Toyota","Yaris"},{"avalon|亚洲龙","Toyota","Avalon"},
        {"sonata|索纳塔","Hyundai","Sonata"},{"elantra|伊兰特","Hyundai","Elantra"},{"tucson|途胜","Hyundai","Tucson"},
        {"accent","Hyundai","Accent"},{"optima","Kia","Optima"},{"sportage","Kia","Sportage"},{"cerato","Kia","Cerato"},
        {"sorento","Kia","Sorento"}};
    /** A suggestion from a head unit setting such as "Toyota Camry 2012-2017 Hybrid". A year range gives no
     * year, because the exact year cannot be known from it. Numeric codes are not recognized. */
    static Profile recognize(String text){
        if(text==null)return NONE;
        String t=text.toLowerCase(Locale.ROOT);
        String make="",model="";
        for(String[] n:NAMED)if(java.util.regex.Pattern.compile(n[0]).matcher(t).find()){make=n[1];model=n[2];break;}
        if(make.isEmpty())for(String[] m:MAKES)if(java.util.regex.Pattern.compile(m[0]).matcher(t).find()){make=m[1];break;}
        if(make.isEmpty())return NONE;
        return new Profile(make,model,yearOf(t),powertrainOf(t),DETECTED);
    }
    /** The model year in a name, or 0 when there is none, several, or a range such as "2012-Present". */
    static int yearOf(String text){
        if(text==null)return 0;
        String t=text.toLowerCase(Locale.ROOT);
        java.util.regex.Matcher y=java.util.regex.Pattern.compile("(?<![0-9])(19[89][0-9]|20[0-3][0-9])(?![0-9])").matcher(t);
        List<Integer> years=new ArrayList<>();
        while(y.find())years.add(Integer.parseInt(y.group(1)));
        boolean range=java.util.regex.Pattern.compile("(19|20)[0-9]{2}\\s*[-~–至]|present|至今|onward").matcher(t).find();
        return years.size()==1&&!range?years.get(0):0;
    }
    static String powertrainOf(String text){
        return text!=null&&java.util.regex.Pattern.compile("hybrid|\\bhev\\b|混动|双擎").matcher(text.toLowerCase(Locale.ROOT)).find()?"Hybrid":"";
    }
    /** Setting or property names that can describe the selected car or CAN decoder. Head unit identity
     * (ro.product, ro.build and similar) and unrelated words such as "carrier" or "card" are excluded. */
    static boolean relevantKey(String key){
        if(key==null)return false;
        String k=key.toLowerCase(Locale.ROOT);
        if(k.matches("(ro\\.(product|build|vendor|system|odm|boot|bootimage|hardware|config|carrier)|gsm|ril|persist\\.sys\\.(timezone|locale|language|country)).*"))return false;
        if(k.matches(".*(carrier|card|scard|cardinal|discard|vcard).*"))return false;
        return k.matches(".*(car_?type|car_?model|car_?name|car_?series|car_?brand|car_?id|canbus|canbox|can_?type|can_?id|can_?protocol|can_?config|vehicle|decoder|chexing|cartype|autocan|hcn).*");
    }
    static boolean wellFormed(String vin){return vin!=null&&vin.matches("[A-HJ-NPR-Z0-9]{17}");}
    static boolean northAmerican(String vin){return vin.charAt(0)>='1'&&vin.charAt(0)<='5';}
    private static int value(char c){
        if(c>='0'&&c<='9')return c-'0';
        return "0123456789.ABCDEFGH..JKLMN.P.R..STUVWXYZ".indexOf(c)%10;
    }
    /** Position 9 check digit, mandatory for North American VINs. */
    static boolean checkDigit(String vin){
        int[] w={8,7,6,5,4,3,2,10,0,9,8,7,6,5,4,3,2};
        int sum=0;
        for(int i=0;i<17;i++)sum+=value(vin.charAt(i))*w[i];
        int r=sum%11;
        return vin.charAt(8)==(r==10?'X':(char)('0'+r));
    }
    /** A VIN read is trusted only if it is well formed and, for North America, its check digit matches. */
    static boolean plausible(String vin){return wellFormed(vin)&&(!northAmerican(vin)||checkDigit(vin));}
    static String make(String vin){
        for(String[] w:WMI)if(vin.startsWith(w[0]))return w[1];
        return "";
    }
    /** Model year from position 10. North American VINs use position 7 to pick the 30-year cycle; others use
     * the latest cycle that is not more than a year ahead. */
    static int year(String vin,int thisYear){
        int index="ABCDEFGHJKLMNPRSTVWXY123456789".indexOf(vin.charAt(9));
        if(index<0)return 0;
        int early=1980+index;
        if(northAmerican(vin))return Character.isDigit(vin.charAt(6))?early:early+30;
        int y=early;
        while(y+30<=thisYear+1)y+=30;
        return y;
    }
    static Profile decode(String vin,int thisYear){
        if(!plausible(vin))return NONE;
        String model="",power="";
        for(String[] m:MODELS)if(vin.startsWith(m[0])){model=m[1];power=m[2];}
        return new Profile(make(vin),model,year(vin,thisYear),power,DETECTED);
    }
    static String fingerprint(String vin){
        try{
            byte[] d=MessageDigest.getInstance("SHA-256").digest(("CarBridge:"+vin).getBytes(StandardCharsets.US_ASCII));
            return Obd.hex(Arrays.copyOf(d,8));
        }catch(Exception e){return "";}
    }
    /** VIN from Mode 09 PID 02. CAN replies are one message: 49 02 01 + 17 characters. Older protocols send
     * five numbered messages of four bytes, padded with leading zeros. */
    static String vin(List<Obd.Message> replies){
        TreeMap<Integer,byte[]> parts=new TreeMap<>();
        StringBuilder text=new StringBuilder();
        for(Obd.Message m:replies){
            byte[] d=m.data;
            if(d.length<3||(d[0]&255)!=0x49||(d[1]&255)!=0x02)continue;
            if(d.length>=20){for(int i=3;i<d.length;i++)text.append((char)(d[i]&255));break;}
            parts.put(d[2]&255,Arrays.copyOfRange(d,3,d.length));
        }
        if(text.length()==0)for(byte[] p:parts.values())for(byte b:p)if(b!=0)text.append((char)(b&255));
        String s=text.toString().replaceAll("[^A-Z0-9]","");
        return s.length()>=17?s.substring(s.length()-17):null;
    }
    /** Rows under source "vehicle". The VIN is never one of them. */
    static void publish(Profile p,String note){
        Sensors.put(new Sensors.Sample("vehicle","make",p.make.isEmpty()?null:p.make,"text",null,null,"ok"));
        Sensors.put(new Sensors.Sample("vehicle","model",p.model.isEmpty()?null:p.model,"text",null,null,"ok"));
        Sensors.put(new Sensors.Sample("vehicle","year",p.year>0?(Object)p.year:null,"year",null,null,"ok"));
        Sensors.put(new Sensors.Sample("vehicle","powertrain",p.powertrain.isEmpty()?null:p.powertrain,"text",null,null,"ok"));
        Sensors.put(new Sensors.Sample("vehicle","origin",p.origin,"text",null,null,"ok"));
        Sensors.put(new Sensors.Sample("vehicle","note",note==null||note.isEmpty()?null:note,"text",null,null,"ok"));
    }
    static String protocol(int n){
        String[] names={"Automatic","SAE J1850 PWM","SAE J1850 VPW","ISO 9141-2","ISO 14230-4 KWP (5 baud)",
            "ISO 14230-4 KWP (fast)","ISO 15765-4 CAN 11-bit 500k","ISO 15765-4 CAN 29-bit 500k",
            "ISO 15765-4 CAN 11-bit 250k","ISO 15765-4 CAN 29-bit 250k","SAE J1939"};
        return n>=0&&n<names.length?names[n]:"Protocol "+n;
    }
    /** One remembered vehicle. vin and unit are fingerprints of the car's VIN and of the head unit's car
     * setting that this choice was made with; each fingerprint belongs to at most one saved vehicle. */
    static final class Saved {
        final Profile profile;final String vin,unit;final long used;
        Saved(Profile p,String v,String u,long t){profile=p;vin=v==null?"":v;unit=u==null?"":u;used=t;}
        String encode(){
            return String.join("\u001f",profile.make,profile.model,String.valueOf(profile.year),profile.powertrain,
                profile.origin,vin,unit,String.valueOf(used));
        }
        static Saved decode(String line){
            String[] f=line.split("\u001f",-1);
            if(f.length!=8)return null;
            try{return new Saved(new Profile(f[0],f[1],Integer.parseInt(f[2]),f[3],f[4]),f[5],f[6],Long.parseLong(f[7]));}
            catch(NumberFormatException bad){return null;}
        }
    }
    static final int MAX_SAVED=10;
    static boolean same(Profile a,Profile b){
        return a.make.equalsIgnoreCase(b.make)&&a.model.equalsIgnoreCase(b.model)&&a.year==b.year&&a.powertrain.equalsIgnoreCase(b.powertrain);
    }
    /** Put the chosen vehicle first in the saved list and bind the given fingerprints to it, taking them away
     * from any other saved vehicle. Older entries beyond ten are dropped. */
    static List<Saved> remember(List<Saved> list,Profile p,String vin,String unit,long now){
        if(!p.known())return list;
        Saved old=null;
        for(Saved s:list)if(same(s.profile,p))old=s;
        String v=vin!=null&&!vin.isEmpty()?vin:old==null?"":old.vin;
        String u=unit!=null&&!unit.isEmpty()?unit:old==null?"":old.unit;
        List<Saved> out=new ArrayList<>();
        out.add(new Saved(p,v,u,now));
        for(Saved s:list){
            if(same(s.profile,p))continue;
            out.add(new Saved(s.profile,!v.isEmpty()&&v.equals(s.vin)?"":s.vin,!u.isEmpty()&&u.equals(s.unit)?"":s.unit,s.used));
        }
        while(out.size()>MAX_SAVED)out.remove(out.size()-1);
        return out;
    }
    /** The saved vehicle chosen earlier for this car: the VIN fingerprint wins, then the head unit setting. */
    static Saved find(List<Saved> list,String vin,String unit){
        if(vin!=null&&!vin.isEmpty())for(Saved s:list)if(vin.equals(s.vin))return s;
        if(unit!=null&&!unit.isEmpty())for(Saved s:list)if(unit.equals(s.unit))return s;
        return null;
    }
    /** Keep every saved vehicle but stop tying these fingerprints to any of them. */
    static List<Saved> unbind(List<Saved> list,String vin,String unit){
        List<Saved> out=new ArrayList<>();
        for(Saved s:list)out.add(new Saved(s.profile,vin!=null&&!vin.isEmpty()&&vin.equals(s.vin)?"":s.vin,
            unit!=null&&!unit.isEmpty()&&unit.equals(s.unit)?"":s.unit,s.used));
        return out;
    }
    static List<Saved> forget(List<Saved> list,Profile p){
        List<Saved> out=new ArrayList<>();
        for(Saved s:list)if(!same(s.profile,p))out.add(s);
        return out;
    }
    static final class Decision {
        final Profile profile;final String note;
        Decision(Profile p,String n){profile=p;note=n;}
    }
    /** What happens after a head unit scan. print identifies the car-related settings found ("" when none).
     * The user's confirmed or chosen car always stays; a changed setting only adds a note asking to check. */
    static Decision fromHeadUnit(Profile stored,String before,Profile found,String print){
        boolean user=stored.known()&&!DETECTED.equals(stored.origin);
        boolean changed=!before.isEmpty()&&!print.equals(before);
        if(print.isEmpty())return new Decision(stored,stored.known()?"":"The head unit does not name the car. Choose it.");
        if(user)return new Decision(stored,changed?"The head unit car setting changed. Check the selected car.":"");
        if(found.known())return new Decision(found,changed?"The head unit car setting changed. Please confirm.":"Found in the head unit settings. Please confirm.");
        return new Decision(stored,"The head unit setting is not a car name. Choose the car.");
    }
    /** What the stored choice becomes after the car reports a VIN.
     * Same car: keep the user's decision. Another car: offer the new detection for confirmation.
     * A user choice made before any VIN was read is kept and bound to this car. */
    static Profile merge(Profile stored,String storedPrint,Profile detected,String print){
        if(!detected.known())return stored;
        if(stored.known()&&print.equals(storedPrint))return stored;
        if(stored.known()&&storedPrint.isEmpty()&&!DETECTED.equals(stored.origin))return stored;
        return detected;
    }
}
