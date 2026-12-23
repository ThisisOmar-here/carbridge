package dev.car.bridge;

import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.provider.Settings;
import java.io.*;
import java.util.*;

/**
 * Listen-only reader for HCN head units, whose Car Info app (com.hcn.autocan) drives the CAN box.
 * Everything here only reads what the unit already publishes:
 *  1. broadcasts: ignition (android.mcu.device.action.ACC), reverse (android.mcu.device.action.REVSTATUS),
 *     outside temperature (hcn.air.outdoor_temp). All extras are kept raw.
 *  2. once a second: door properties persist.vendor.cem.cardoor1..5 and Settings.System car_speed_value / key_can_gear.
 *  3. Car Info's data service (action com.hcn.autocan.action.DATA_CTRL_SERVICE): register callback only (code 3).
 *     Codes 1 and 2 send to the box and are never called.
 *  4. Car Info's own log (tag CanService, lines "rev: 5AA5…"), only when READ_LOGS was granted once over adb.
 * Sources: deviloufr-ai/Dashwheel issue 231, dylanneve1/cardash issue 13 and PR 14 (other cars, Hiworld and Raise).
 * Meanings come from those cars and stay unverified here: rows have state "vendor" and nothing is mapped to the
 * unified car keys until a parked comparison confirms them on this car.
 */
final class HcnLink {
    static final String SRC="hcn",LOG="canlog",PKG="com.hcn.autocan";
    /** Guessed names for the headlight/illumination broadcast. Listen only: whichever arrives shows in the log. */
    static final String[] LIGHT_PROBES={"android.mcu.device.action.ILL","android.mcu.device.action.ILLSTATUS","android.mcu.device.action.ILLUMINATION",
        "android.mcu.device.action.LIGHT","android.mcu.device.action.LIGHTSTATUS","android.mcu.device.action.BACKLIGHT","android.mcu.device.action.DIMMER",
        "android.mcu.device.action.NIGHT","android.mcu.device.action.HEADLIGHT","android.mcu.device.action.SMALLLIGHT","hcn.light.status","hcn.car.light",
        "hcn.ill.status","com.hcn.autocan.light","com.hcn.action.ILL","android.intent.action.ILL","android.intent.action.ILL_STATE"};
    static final String ACC="android.mcu.device.action.ACC",REV="android.mcu.device.action.REVSTATUS",TEMP="hcn.air.outdoor_temp";
    static final String DATA_SERVICE="com.hcn.autocan.action.DATA_CTRL_SERVICE";
    static final int REGISTER=3,UNREGISTER=4;
    static final String[] DOORS={"front_left","front_right","rear_left","rear_right","trunk"};
    private final Context context;
    private final SignalTrial trial;
    private final HandlerThread thread=new HandlerThread("CarBridgeHcn");
    private Handler handler;
    private volatile boolean closed,bound,receiving,firstCallback;
    private final java.util.concurrent.atomic.AtomicInteger badCallbacks=new java.util.concurrent.atomic.AtomicInteger();
    private int rebinds;
    private volatile IBinder dataService;
    private java.lang.Process log;
    HcnLink(Context c,SignalTrial t){context=c.getApplicationContext();trial=t;}

    static boolean present(Context c){
        try{c.getPackageManager().getPackageInfo(PKG,0);return true;}catch(PackageManager.NameNotFoundException e){return false;}
    }
    /** The live reader. A replaced reader's late teardown must not wipe the rows of the one that replaced it. */
    static volatile HcnLink current;
    synchronized void start(){
        if(closed)return;
        current=this;
        if(!present(context)){Sensors.clear(SRC,"Not on this head unit");Sensors.clear(LOG,"Not on this head unit");return;}
        Sensors.clear(SRC,"Listening to Car Info");
        thread.start();handler=new Handler(thread.getLooper());
        IntentFilter f=new IntentFilter(ACC);f.addAction(REV);f.addAction(TEMP);
        for(String a:LIGHT_PROBES)f.addAction(a);
        try{
            if(Build.VERSION.SDK_INT>=33)context.registerReceiver(receiver,f,null,handler,Context.RECEIVER_EXPORTED);
            else context.registerReceiver(receiver,f,null,handler);
            receiving=true;
        }catch(RuntimeException ignored){}
        handler.post(this::discoverLights);handler.post(poll);
        try{bound=context.bindService(new Intent(DATA_SERVICE).setPackage(PKG),connection,0);
            put("data_service",bound?"bind requested, waiting for Car Info":"bind refused (service not found or not exported)",DATA_SERVICE);}
        catch(RuntimeException e){bound=false;put("data_service","bind error: "+e.getClass().getSimpleName(),DATA_SERVICE);}
        if(closed){if(bound)try{context.unbindService(connection);}catch(RuntimeException ignored){}bound=false;return;}
        startLog();
    }

    // 1. Broadcasts
    private final BroadcastReceiver receiver=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
        if(closed)return;
        String action=i.getAction();
        String name=ACC.equals(action)?"ignition":REV.equals(action)?"reverse":TEMP.equals(action)?"outside_temp":
            "light_probe."+(action==null?"?":action.substring(action.lastIndexOf('.')+1));
        Bundle b;
        try{b=i.getExtras();if(b!=null)b.size();}catch(RuntimeException e){put(name,"(unreadable extras)",null);return;}
        if(b==null||b.isEmpty()){put(name,"(no extras)",null);return;}
        for(String k:b.keySet()){Object v=b.get(k);put(b.size()==1?name:name+"."+k,v instanceof Number||v instanceof Boolean||v instanceof String?v:String.valueOf(v),k);}
        if(TEMP.equals(action))for(String k:b.keySet()){double deg=CarHold.celsius(b.get(k));if(Double.isFinite(deg))write(new Sensors.Sample(SRC,"outside_temp.c",deg,"°C","hcn.air.outdoor_temp",null,"vendor"));}
        if("ignition".equals(name)&&b.size()==1){Object v=b.get(b.keySet().iterator().next());if("false".equalsIgnoreCase(String.valueOf(v))||"0".equals(String.valueOf(v)))SpeedLink.ignitionOff();}
        status(SRC,"Receiving Car Info broadcasts");
    }};

    // Only read numeric light-related settings. These are diagnostics, never beam flags.
    private final Set<String> lightKeys=new TreeSet<>(),hybridKeys=new TreeSet<>();
    static boolean hybridKey(String key){
        return key!=null&&key.matches("(?i)[a-z0-9_.]*(hybrid|energy|power_flow|powerflow|hev|ev_mode|motor|battery_flow|regen|fuel|oil|range|mileage|endurance)[a-z0-9_.]*");
    }
    private void discoverLights(){
        try(android.database.Cursor c=context.getContentResolver().query(Settings.System.CONTENT_URI,new String[]{"name"},null,null,null)){
            while(c!=null&&c.moveToNext()&&lightKeys.size()<18){
                String key=c.getString(0);
                if(key!=null&&key.matches("(?i)[a-z0-9_]*(headlight|head_light|illumination|dimmer|car_light|small_light|can_light|backlight|night_mode|light_status)[a-z0-9_]*"))lightKeys.add(key);
                else if(hybridKey(key)&&hybridKeys.size()<12)hybridKeys.add(key);
            }
        }catch(RuntimeException ignored){}
    }
    // 2. Properties and settings, once a second
    private final Runnable poll=new Runnable(){public void run(){
        if(closed)return;
        StringBuilder doors=new StringBuilder();
        for(int i=0;i<DOORS.length;i++){
            String v=property("persist.vendor.cem.cardoor"+(i+1));
            doors.append(v!=null&&v.matches("[012]")?v:"?");
            if(v!=null&&!v.isEmpty())changed("door."+DOORS[i]+".raw",v,"persist.vendor.cem.cardoor"+(i+1));
        }
        String port=property("persist.sys.hcnport");if(port!=null&&!port.isEmpty())changed("serial_port",port,"persist.sys.hcnport");
        for(String k:new String[]{"car_speed_value","key_can_gear"}){
            try{
                String v=Settings.System.getString(context.getContentResolver(),k);
                if(v!=null)changed(k,v,"settings/"+k);
            }catch(RuntimeException ignored){}
        }
        // One fresh, atomic snapshot. A missing property cannot leave an old door open.
        write(new Sensors.Sample(SRC,"doors.live",doors.toString(),null,"cem",null,"vendor"));
        try{
            int brightness=Settings.System.getInt(context.getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,-1);
            int mode=context.getResources().getConfiguration().uiMode&android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            changed("display.brightness",String.valueOf(brightness),"settings/screen_brightness");
            changed("display.night",String.valueOf(mode),"configuration/uiMode");
        }catch(RuntimeException ignored){}
        // The unit dims its screen with the headlights: log the panel backlight level so the moment shows up.
        java.io.File[] panels=new java.io.File("/sys/class/backlight").listFiles();
        if(panels!=null)for(java.io.File panel:panels){
            try(java.io.BufferedReader in=new java.io.BufferedReader(new java.io.FileReader(new java.io.File(panel,"brightness")))){
                String v=in.readLine();if(v!=null)changed("display.backlight."+panel.getName(),v.trim(),"/sys/class/backlight/"+panel.getName());
            }catch(java.io.IOException|RuntimeException ignored){}
        }
        for(String key:lightKeys){
            try{
                String value=Settings.System.getString(context.getContentResolver(),key);
                if(value!=null&&value.matches("[0-9]{1,5}|true|false"))changed("display."+key,value,"settings/"+key);
            }catch(RuntimeException ignored){}
        }
        // Hybrid-looking settings: raw only, and teaching material for FlowLearner.
        for(String key:hybridKeys){
            try{
                String value=Settings.System.getString(context.getContentResolver(),key);
                if(value!=null&&value.length()<=64){changed("hybrid."+key,value,"settings/"+key);learn("settings."+key,value.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
            }catch(RuntimeException ignored){}
        }
        CarHold.tick(SystemClock.elapsedRealtime());
        handler.postDelayed(this,1000);
    }};
    /** Polled values are published only when they change, so a fixed setting never looks like live car data. */
    private final Map<String,String> last=new HashMap<>();
    private void changed(String key,String v,String pid){if(!v.equals(last.put(key,v)))put(key,v,pid);}
    private static String property(String key){
        try{return (String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,key);}
        catch(Throwable t){return null;}
    }

    // 3. Car Info data service, register only
    private final Binder callback=new Binder(){
        @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags){
            if(code==INTERFACE_TRANSACTION){if(reply!=null)reply.writeString("com.hcn.autocan.aidl.ICustomDataCallBack");return true;}
            if(code!=1&&code!=2)return false;
            if(closed){if(reply!=null&&(flags&FLAG_ONEWAY)==0)reply.writeNoException();return true;}
            try{
                // Skip the interface token whatever name the service writes (Android 9: policy int, then the name).
                synchronized(HcnLink.this){if(!firstCallback){firstCallback=true;put("data_service.first_callback","code "+code,null);put("data_service.registered","yes, callbacks arriving",null);}}
                data.readInt();String token=data.readString();
                if(token!=null)write(new Sensors.Sample(SRC,"data_service.callback_interface",token,null,"binder",null,"vendor"));
                if(code==1){String s=data.readString();if(s!=null)put("data_service.text",s,"callback 1");}
                else{byte[] b=data.createByteArray();if(b!=null){trial.observe("hcn.bytes",b,SystemClock.elapsedRealtime());learn(b.length>3&&HiworldFrames.framed(b)?String.format(Locale.US,"hiworld.0x%02x",b[3]&255):"hcn.bytes",b);frame(b,"callback 2",SRC);}}
            }catch(RuntimeException e){put("data_service.unreadable_callbacks",badCallbacks.incrementAndGet(),null);}
            if(reply!=null&&(flags&FLAG_ONEWAY)==0)reply.writeNoException();
            return true;
        }
    };
    private final ServiceConnection connection=new ServiceConnection(){
        public void onServiceConnected(ComponentName n,IBinder b){handler.post(()->subscribe(b));}
        public void onServiceDisconnected(ComponentName n){dataService=null;put("data_service","Car Info service stopped",null);}
        /** Android needs an unbind and a fresh bind after this (for example after Car Info updates). Passive bind, at most 5 tries. */
        public void onBindingDied(ComponentName n){
            dataService=null;put("data_service","binding died",null);
            if(handler!=null&&rebinds<5){rebinds++;handler.postDelayed(rebind,3000L*rebinds);}
        }
        public void onNullBinding(ComponentName n){put("data_service","no client interface",null);}
    };
    private final Runnable rebind=()->{
        synchronized(HcnLink.this){
            if(closed)return;
            if(bound)try{HcnLink.this.context.unbindService(connection);}catch(RuntimeException ignored){}
            firstCallback=false;
            try{bound=HcnLink.this.context.bindService(new Intent(DATA_SERVICE).setPackage(PKG),connection,0);
                put("data_service",bound?"rebind requested ("+rebinds+")":"rebind refused",DATA_SERVICE);}
            catch(RuntimeException e){bound=false;put("data_service","rebind error: "+e.getClass().getSimpleName(),DATA_SERVICE);}
        }
    };
    private void subscribe(IBinder b){
        if(closed)return;
        synchronized(this){firstCallback=false;}
        String name;
        try{name=b.getInterfaceDescriptor();}catch(RemoteException e){name=null;}
        put("data_service",name==null?"connected":name,DATA_SERVICE);
        if(name==null||name.isEmpty())return;
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try{
            data.writeInterfaceToken(name);data.writeStrongBinder(callback);
            if(!b.transact(REGISTER,data,reply,0)){put("data_service.registered","refused: unknown transaction",null);return;}
            reply.readException();
            dataService=b;
            if(closed){unregister();return;}
            synchronized(this){if(!firstCallback)put("data_service.registered","yes, waiting for first callback",null);}
        }catch(Exception e){put("data_service.registered","refused: "+e.getClass().getSimpleName(),null);}
        finally{data.recycle();reply.recycle();}
    }

    // 4. Car Info log, only with READ_LOGS
    private void startLog(){
        if(closed)return;
        if(context.checkSelfPermission("android.permission.READ_LOGS")!=PackageManager.PERMISSION_GRANTED){
            Sensors.clear(LOG,"Needs one-time permission from a laptop (READ_LOGS)");return;
        }
        Sensors.clear(LOG,"Reading Car Info log");
        new Thread(()->{
            java.lang.Process p=null;
            try{
                synchronized(lock){
                    if(closed)return;
                    p=log=new ProcessBuilder("logcat","-v","raw","-T","1","-s","CanService:V").redirectErrorStream(true).start();
                }
                try(BufferedReader in=new BufferedReader(new InputStreamReader(p.getInputStream()))){
                    String line;int n=0;
                    while(!closed&&(line=in.readLine())!=null){
                        byte[] b=HiworldFrames.fromLine(line);
                        if(b==null)continue;
                        trial.observe(String.format(Locale.US,"hiworld.0x%02x",b[3]&255),b,SystemClock.elapsedRealtime());
                        learn(String.format(Locale.US,"hiworld.0x%02x",b[3]&255),b);
                        frame(b,"CanService log",LOG);
                        if(++n%50==1)status(LOG,"Receiving box frames ("+n+")");
                    }
                }
            }catch(IOException|RuntimeException e){status(LOG,"Log unavailable");}
            finally{if(p!=null)p.destroy();}
        },"CarBridgeCanLog").start();
    }
    /** Box messages teach FlowLearner while Car Info's energy screen is read; once it has a rule they give the flow. */
    private void learn(String key,byte[] b){
        if(closed)return;
        String f=FlowLearner.feed(key,b,SystemClock.elapsedRealtime());
        if(f!=null)write(new Sensors.Sample("learned",FlowRouter.KEY,f,"",key,UnitFrames.hex(b),"vendor"));
        for(Sensors.Sample s:FuelRouter.learned(key,b,SystemClock.elapsedRealtime(),UnitFrames.hex(b)))write(s);
        for(Sensors.Sample s:TyreScreen.learned(key,b,SystemClock.elapsedRealtime(),UnitFrames.hex(b)))write(s);
    }
    /** Hiworld frame 5A A5 LL CC data…: kept raw per command (HiworldFrames). 0x12 door bits are a candidate only. */
    void frame(byte[] b,String from){frame(b,from,LOG);}
    /** Frames are published under the source they really came from: binder callbacks under hcn, log lines under canlog. */
    void frame(byte[] b,String from,String source){
        if(closed)return;
        String hex=UnitFrames.hex(b);
        for(Map.Entry<String,String> e:HiworldFrames.decode(b).entrySet())
            write(new Sensors.Sample(source,e.getKey(),e.getValue(),null,from,hex,"vendor"));
    }

    private void put(String key,Object value,String pid){
        if(closed)return;
        String text=String.valueOf(value);
        if(!write(new Sensors.Sample(SRC,key,value,null,pid,null,"vendor")))return;
        if(CamryCodes.hcnDiagnostic(key))return; // link status is not a car signal
        byte[] raw=text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        trial.observe("hcn."+key,raw,SystemClock.elapsedRealtime());
    }

    private void unregister(){
        IBinder b=dataService;dataService=null;
        if(b==null)return;
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try{data.writeInterfaceToken(b.getInterfaceDescriptor());data.writeStrongBinder(callback);b.transact(UNREGISTER,data,reply,0);}
        catch(Exception ignored){}
        finally{data.recycle();reply.recycle();}
    }
    private final Object lock=new Object();
    /** Every write checks closed under the same lock close() sets it with, so nothing lands after Stop. */
    private boolean write(Sensors.Sample s){synchronized(lock){if(closed)return false;Sensors.put(s);return true;}}
    private void status(String src,String text){synchronized(lock){if(!closed)Sensors.status(src,text);}}
    private void stopped(){if(current==this||current==null){Sensors.clear(SRC,"Stopped");Sensors.clear(LOG,"Stopped");}}
    /** Teardown runs on the reader thread after anything already queued there (a registration in progress),
     *  so a late registration is always undone. Late callbacks and log lines are dropped once closed is set. */
    synchronized void close(){
        java.lang.Process p;
        synchronized(lock){closed=true;p=log;log=null;}
        if(p!=null)p.destroy();
        if(receiving)try{context.unregisterReceiver(receiver);}catch(RuntimeException ignored){}
        receiving=false;
        if(bound)try{context.unbindService(connection);}catch(RuntimeException ignored){}
        bound=false;
        if(handler!=null){
            handler.removeCallbacks(poll);handler.removeCallbacks(rebind);
            handler.post(()->{unregister();stopped();});
            thread.quitSafely();
        }
        stopped();
    }
}
