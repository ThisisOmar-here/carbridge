package dev.car.bridge;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/** Stores the vehicle choice and the list of remembered vehicles on this head unit. Everything survives
 * restarts. The VIN is never stored, only Car.fingerprint. Writes use commit() so a choice is on disk before
 * the screen moves on. */
final class Garage {
    private static SharedPreferences prefs(Context c){return c.getSharedPreferences("vehicle",Context.MODE_PRIVATE);}
    static Car.Profile load(Context c){
        SharedPreferences p=prefs(c);
        return new Car.Profile(p.getString("make",""),p.getString("model",""),p.getInt("year",0),
            p.getString("powertrain",""),p.getString("origin",Car.UNKNOWN));
    }
    /** Fingerprint of the last VIN read over OBD, if an adapter was ever used. */
    static String print(Context c){return prefs(c).getString("print","");}
    /** Fingerprint of the head unit's car settings from the last scan. */
    static String unitPrint(Context c){return prefs(c).getString("huprint","");}
    static String note(Context c){return prefs(c).getString("note","");}
    /** What the head unit's own settings say about the car, as found by the last scan. */
    static String headUnit(Context c){return prefs(c).getString("headunit","");}
    static synchronized void save(Context c,Car.Profile v,String print,String note){
        prefs(c).edit().putString("make",v.make).putString("model",v.model).putInt("year",v.year)
            .putString("powertrain",v.powertrain).putString("origin",v.origin).putString("print",print)
            .putString("note",note==null?"":note).commit();
        Car.publish(v,note);
    }
    static synchronized List<Car.Saved> saved(Context c){
        List<Car.Saved> out=new ArrayList<>();
        for(String line:prefs(c).getString("garage","").split("\n")){
            if(line.isEmpty())continue;
            Car.Saved s=Car.Saved.decode(line);
            if(s!=null)out.add(s);
        }
        return out;
    }
    private static synchronized void store(Context c,List<Car.Saved> list){
        StringBuilder b=new StringBuilder();
        for(Car.Saved s:list)b.append(b.length()==0?"":"\n").append(s.encode());
        prefs(c).edit().putString("garage",b.toString()).commit();
    }
    /** User decision from the CarBridge screen. It becomes the current vehicle, joins the saved list and is
     * tied to the car seen right now, so the same car brings it back automatically. */
    static synchronized void choose(Context c,Car.Profile v){
        if(v.known())store(c,Car.remember(saved(c),v,print(c),unitPrint(c),System.currentTimeMillis()));
        else store(c,Car.unbind(saved(c),print(c),unitPrint(c))); // cleared: do not bring it back by itself
        save(c,v,print(c),"");
    }
    /** The CAN box list entry a head unit setting points to, or null. */
    static CarList.Node canboxEntry(Context c,String key,String value){
        Integer numeric=CamryCodes.number(value);
        if(!Car.relevantKey(key)||numeric==null||numeric==0)return null;
        if(!key.toLowerCase(java.util.Locale.ROOT).matches(".*(can|car_?type|cartype|autocan|hcn).*"))return null;
        CarList list=CarListSource.load(c);
        int v=numeric;
        if(list.isEmpty()||v<0||!list.unique(v))return null;
        return list.carsWithValue(v).get(0);
    }
    /** The CAN box list entry the user chose or the scan found, kept with the vehicle and published. */
    static synchronized void canbox(Context c,String path,int value){
        prefs(c).edit().putString("canbox",path==null?"":path).putInt("canboxValue",value).commit();
        publishCanbox(c);
    }
    static String canbox(Context c){return prefs(c).getString("canbox","");}
    static void publishCanbox(Context c){
        String path=canbox(c);int v=prefs(c).getInt("canboxValue",-1);
        Sensors.put(new Sensors.Sample("vehicle","canbox_entry",path.isEmpty()?null:path,"text",null,null,"ok"));
        Sensors.put(new Sensors.Sample("vehicle","canbox_number",path.isEmpty()||v<0?null:(Object)v,"","",null,"ok"));
    }
    static synchronized void forget(Context c,Car.Profile v){
        store(c,Car.forget(saved(c),v));
        if(Car.same(load(c),v))save(c,Car.NONE,print(c),"");
    }
    static void publish(Context c){Car.publish(load(c),note(c));publishCanbox(c);}
    /** Scan the head unit (no OBD). A vehicle saved earlier for the same setting comes back by itself.
     * Otherwise a recognized name becomes a suggestion to confirm, and an unrecognized value asks the user. */
    static synchronized void detect(Context c){
        List<HeadUnit.Finding> found=HeadUnit.probe(c);
        StringBuilder all=new StringBuilder();
        Car.Profile best=Car.NONE;
        for(HeadUnit.Finding f:found){
            all.append(all.length()==0?"":"\n").append(f);
            Car.Profile p=Car.recognize(f.value);
            // Car Info stores its choice as a number from its CarType list. A number that only one car in the
            // whole installed list uses can suggest a car. Archived numbers remain reference-only.
            if(!p.known()){
                CarList.Node hit=canboxEntry(c,f.key,f.value);
                if(hit!=null){CarList list=CarListSource.load(c);p=list.profile(hit,Car.DETECTED);}
            }
            if(p.known()&&(!best.known()||p.model.length()>best.model.length()||(p.year>0&&best.year==0)))best=p;
        }
        String text=all.toString();
        String print=text.isEmpty()?"":Car.fingerprint(text),before=unitPrint(c);
        prefs(c).edit().putString("headunit",text).putString("huprint",print).commit();
        Car.Saved hit=Car.find(saved(c),"",print);
        if(hit!=null){save(c,hit.profile,print(c),"");return;}
        Car.Decision d=Car.fromHeadUnit(load(c),before,best,print);
        // A choice made before this setting was ever seen is tied to it now, so it is remembered.
        if(d.profile.known()&&!Car.DETECTED.equals(d.profile.origin)&&before.isEmpty())
            store(c,Car.remember(saved(c),d.profile,"",print,System.currentTimeMillis()));
        save(c,d.profile,print(c),d.note);
    }
    /** Called once per adapter connection with the VIN read from the car, or null. Optional: only when an OBD
     * adapter is connected. */
    static synchronized void observe(Context c,String vin){
        if(vin==null||!Car.plausible(vin)){
            if(vin!=null)save(c,load(c),print(c),"VIN read failed its check, keeping the current choice");
            return;
        }
        String print=Car.fingerprint(vin),before=print(c);
        Car.Saved hit=Car.find(saved(c),print,"");
        if(hit!=null){save(c,hit.profile,print,"");return;}
        Car.Profile stored=load(c);
        Car.Profile detected=Car.decode(vin,java.util.Calendar.getInstance().get(java.util.Calendar.YEAR));
        Car.Profile next=Car.merge(stored,before,detected,print);
        String note="";
        if(next==detected&&stored.known()&&!before.isEmpty()&&!before.equals(print))note="A different car was detected. Please confirm it.";
        else if(next==detected)note="Detected from the car. Please confirm.";
        else if(detected.known()&&!detected.make.isEmpty()&&!stored.make.isEmpty()&&!detected.make.equalsIgnoreCase(stored.make))
            note="The car reports "+detected.make+". Check the selected vehicle.";
        if(next==stored&&stored.known()&&!Car.DETECTED.equals(stored.origin))
            store(c,Car.remember(saved(c),stored,print,"",System.currentTimeMillis()));
        save(c,next,print,note);
    }
}
