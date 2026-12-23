package dev.car.bridge;

import android.content.*;
import android.os.*;
import java.util.*;

/**
 * Listen-only link to the FYT/SYU head unit service com.syu.ms, which already receives the CAN box
 * (Hiworld, Raise, ...) once the car model is chosen in the unit's own settings.
 * Binds com.syu.ms.toolkit, asks IRemoteToolkit for the MAIN (0) and CANBUS (7) modules and registers one
 * callback per code. Never calls cmd(): no box commands, no settings, no audio or climate writes.
 * Codes depend on the box and car profile, so every value is published raw as "m:code" with state "vendor" (unverified meaning)
 * until a parked door/light comparison confirms what it means.
 * Interface names and transaction numbers follow published reverse engineering of com.syu.ms
 * (chrisuthe/7870-Projects wiki "The IPC Framework"); parcels use the standard AIDL layout.
 */
final class FytLink {
    static final String SRC="fyt",PKG="com.syu.ms",ACTION="com.syu.ms.toolkit";
    static final String TOOLKIT="com.syu.ipc.IRemoteToolkit",MODULE="com.syu.ipc.IRemoteModule",CALLBACK="com.syu.ipc.IModuleCallback";
    static final int GET_MODULE=1,REGISTER=3,UNREGISTER=4,UPDATE=1;
    /** Module and highest code to listen to. Codes above the range a profile uses simply never fire. */
    static final int[][] MODULES={{0,320},{7,1200}};
    private final Context context;
    private final SignalTrial trial;
    private final Map<Integer,IBinder> modules=new HashMap<>();
    private final Set<String> seen=Collections.synchronizedSet(new HashSet<>());
    private volatile boolean closed,bound;
    private final HandlerThread thread=new HandlerThread("CarBridgeFyt");
    FytLink(Context c,SignalTrial t){context=c.getApplicationContext();trial=t;thread.start();}

    /** One callback object serves every registration; the code arrives with each update. */
    private final class Callback extends Binder {
        final int module;
        Callback(int m){module=m;}
        @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags){
            if(code==INTERFACE_TRANSACTION){if(reply!=null)reply.writeString(CALLBACK);return true;}
            if(code!=UPDATE)return false;
            try{
                data.enforceInterface(CALLBACK);
                int what=data.readInt();
                int[] ints=data.createIntArray();
                float[] floats=data.createFloatArray();
                String[] strings=data.createStringArray();
                receive(module,what,ints,floats,strings);
            }catch(RuntimeException malformed){/* a different callback layout on this firmware: ignore */}
            if(reply!=null&&(flags&FLAG_ONEWAY)==0)reply.writeNoException();
            return true;
        }
    }
    private final Callback mainCallback=new Callback(0),canCallback=new Callback(7);
    private Callback callback(int module){return module==0?mainCallback:canCallback;}

    private final ServiceConnection connection=new ServiceConnection(){
        public void onServiceConnected(ComponentName name,IBinder toolkit){
            new Handler(thread.getLooper()).post(()->subscribe(toolkit));
        }
        public void onServiceDisconnected(ComponentName name){
            synchronized(FytLink.this){modules.clear();}
            status("Service restarted, waiting");
        }
    };

    static volatile FytLink current;
    private final Object lock=new Object();
    private void status(String text){synchronized(lock){if(!closed)Sensors.status(SRC,text);}}
    private void stopped(){if(current==this||current==null)Sensors.clear(SRC,"Stopped");}
    synchronized void start(){
        if(closed)return;
        current=this;
        try{context.getPackageManager().getPackageInfo(PKG,0);}
        catch(Exception e){Sensors.clear(SRC,"Not on this head unit");return;}
        Sensors.clear(SRC,"Connecting to "+PKG);
        try{
            bound=context.bindService(new Intent(ACTION).setPackage(PKG),connection,Context.BIND_AUTO_CREATE);
            if(!bound)status("Service refused the connection");
        }catch(SecurityException e){status("Service is protected on this unit");}
        if(closed&&bound){try{context.unbindService(connection);}catch(RuntimeException ignored){}bound=false;}
    }

    private void subscribe(IBinder toolkit){
        int total=0;
        for(int[] m:MODULES){
            if(closed)return;
            IBinder module=module(toolkit,m[0]);
            if(module==null)continue;
            synchronized(this){modules.put(m[0],module);}
            for(int code=0;code<=m[1]&&!closed;code++)if(register(module,callback(m[0]),code))total++;
        }
        status(total==0?"No modules answered":"Listening ("+total+" codes, modules 0 and 7)");
    }
    private static IBinder module(IBinder toolkit,int id){
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try{
            data.writeInterfaceToken(TOOLKIT);data.writeInt(id);
            if(!toolkit.transact(GET_MODULE,data,reply,0))return null;
            reply.readException();
            return reply.readStrongBinder();
        }catch(Exception e){return null;}
        finally{data.recycle();reply.recycle();}
    }
    private static boolean register(IBinder module,Binder cb,int code){
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try{
            data.writeInterfaceToken(MODULE);data.writeStrongBinder(cb);data.writeInt(code);data.writeInt(1);
            if(!module.transact(REGISTER,data,reply,0))return false;
            reply.readException();return true;
        }catch(Exception e){return false;}
        finally{data.recycle();reply.recycle();}
    }
    private static void unregister(IBinder module,Binder cb,int code){
        Parcel data=Parcel.obtain(),reply=Parcel.obtain();
        try{data.writeInterfaceToken(MODULE);data.writeStrongBinder(cb);data.writeInt(code);module.transact(UNREGISTER,data,reply,0);}
        catch(Exception ignored){}
        finally{data.recycle();reply.recycle();}
    }

    private void receive(int module,int code,int[] ints,float[] floats,String[] strings){
        if(closed)return;
        String key=module+":"+code;
        long now=SystemClock.elapsedRealtime();
        java.nio.ByteBuffer b=java.nio.ByteBuffer.allocate(4*(ints==null?0:ints.length));
        if(ints!=null)for(int v:ints)b.putInt(v);
        trial.observe(key,b.array(),now);
        Object value;String text=describe(ints,floats,strings);
        value=ints!=null&&ints.length==1&&(floats==null||floats.length==0)&&(strings==null||strings.length==0)?(Object)ints[0]:text;
        synchronized(lock){
            if(closed)return;
            Sensors.put(new Sensors.Sample(SRC,key,value,null,key,b.array().length>0?UnitFrames.hex(b.array()):null,"vendor"));
            if(seen.add(key)&&seen.size()%5==1)Sensors.status(SRC,"Receiving "+seen.size()+" codes");
        }
    }
    static String describe(int[] ints,float[] floats,String[] strings){
        StringBuilder s=new StringBuilder();
        if(ints!=null&&ints.length>0)s.append(Arrays.toString(ints));
        if(floats!=null&&floats.length>0)s.append(s.length()>0?" ":"").append(Arrays.toString(floats));
        if(strings!=null&&strings.length>0)s.append(s.length()>0?" ":"").append(Arrays.toString(strings));
        return s.length()==0?"(empty)":s.toString();
    }

    synchronized void close(){
        synchronized(lock){closed=true;}
        trial.reset();
        // Runs after any registration already queued on the same thread, so late registrations are undone too.
        new Handler(thread.getLooper()).post(()->{
            Map<Integer,IBinder> copy;
            synchronized(FytLink.this){copy=new HashMap<>(modules);modules.clear();}
            for(int[] m:MODULES){IBinder module=copy.get(m[0]);if(module!=null)for(int code=0;code<=m[1];code++)unregister(module,callback(m[0]),code);}
            stopped();
            thread.quitSafely();
        });
        if(bound)try{context.unbindService(connection);}catch(RuntimeException ignored){}
        bound=false;
        stopped();
    }
}
