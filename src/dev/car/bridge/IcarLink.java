package dev.car.bridge;

import android.content.*;
import android.os.*;
import java.util.Map;

/**
 * Read-only link to the head unit's Jancar ICar service (com.jancar.services), no OBD needed.
 * Only getters and listener registration are called, the same transactions the Camry launcher uses.
 * No vehicle commands are sent. Tyre pressure is published raw, without a unit.
 */
final class IcarLink implements ServiceConnection {
    static final String PKG="com.jancar.services",DESCRIPTOR="com.jancar.services.car.ICar",CALLBACK=DESCRIPTOR+"Callback";
    static final String SRC="icar";
    private final Context context;
    private final HandlerThread thread=new HandlerThread("CarBridgeICar");
    private final Handler worker;
    private volatile IBinder car;
    private volatile boolean running;
    private boolean bound;
    private int uid=-1;
    private long nextSlow,nextTrip;
    IcarLink(Context c){context=c;thread.start();worker=new Handler(thread.getLooper());}

    void start(){
        running=true;
        Sensors.clear(SRC,"Looking for ICar");
        try{
            uid=context.getPackageManager().getPackageUid(PKG,0);
            bound=context.bindService(new Intent("com.jancar.services.action.car").setPackage(PKG),this,Context.BIND_AUTO_CREATE);
            if(!bound)Sensors.status(SRC,"ICar service unavailable");
        }catch(android.content.pm.PackageManager.NameNotFoundException e){Sensors.status(SRC,"Not on this head unit");}
        catch(RuntimeException e){Sensors.status(SRC,"ICar binding denied");}
    }
    void close(){
        running=false;
        worker.removeCallbacksAndMessages(null);
        IBinder b=car;car=null;
        worker.post(()->{if(b!=null)listen(b,4,0);thread.quitSafely();});
        if(bound)try{context.unbindService(this);}catch(RuntimeException ignored){}
        bound=false;
        Sensors.clear(SRC,"Stopped");
    }
    public void onServiceConnected(ComponentName n,IBinder b){
        car=b;nextSlow=nextTrip=0;
        worker.post(()->{
            try{
                if(!DESCRIPTOR.equals(b.getInterfaceDescriptor())){Sensors.status(SRC,"Incompatible ICar service");return;}
            }catch(RemoteException e){Sensors.status(SRC,"ICar not responding");return;}
            boolean events=listen(b,3,0)&&listen(b,5,1);
            Sensors.status(SRC,events?"Connected · reading and events":"Connected · reading");
            poll();
        });
    }
    public void onServiceDisconnected(ComponentName n){car=null;Sensors.clear(SRC,"ICar disconnected");}
    public void onBindingDied(ComponentName n){onServiceDisconnected(n);}
    public void onNullBinding(ComponentName n){Sensors.status(SRC,"ICar gave no interface");}

    private void put(String key,Object value,String unit,String state){
        Sensors.put(new Sensors.Sample(SRC,key,value,unit,null,null,value==null?"unavailable":state));
    }
    private final Binder listener=new Binder(){
        @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException{
            if(code==INTERFACE_TRANSACTION){if(reply!=null)reply.writeString(CALLBACK);return true;}
            if(code<1||code>LAST_CALL_TRANSACTION)return super.onTransact(code,data,reply,flags);
            if(uid>=0&&Binder.getCallingUid()!=uid&&Binder.getCallingUid()!=android.os.Process.myUid())throw new SecurityException();
            data.enforceInterface(CALLBACK);
            if(running&&car!=null){
                if(code==13&&data.dataAvail()==8){
                    int id=data.readInt();float v=data.readFloat();
                    if(id>=1&&id<UnitFrames.REALTIME.length&&Float.isFinite(v))
                        put("realtime."+UnitFrames.REALTIME[id],v,"","vendor");
                }else if(code==9&&data.dataAvail()==4){
                    int raw=data.readInt();put("outside_temp",UnitFrames.outside(raw),"°C","vendor");
                }else if(code==23&&data.dataAvail()==20){
                    data.readInt(); // battery scale is not confirmed on the car
                    int e=data.readInt(),g=data.readInt(),m=data.readInt(),bt=data.readInt();
                    put("energy.flow",UnitFrames.flow(e,g,m,bt),"","vendor");
                    put("energy.raw",e+","+g+","+m+","+bt,"","vendor");
                }
            }
            if(reply!=null)reply.writeNoException();
            return true;
        }
    };
    private boolean listen(IBinder b,int method,int id){
        Parcel d=Parcel.obtain(),r=Parcel.obtain();
        try{
            d.writeInterfaceToken(DESCRIPTOR);
            if(method==5||method==6)d.writeInt(id);
            d.writeStrongBinder(listener);
            if(!b.transact(method,d,r,0))return false;
            r.readException();return true;
        }catch(RemoteException|RuntimeException e){return false;}
        finally{d.recycle();r.recycle();}
    }
    /** ICar getter. Methods 9, 15, 17, 25 and 26 take an id; 25 also takes an index. -1 means no value. */
    private static int get(IBinder b,int method,int id,int extra)throws RemoteException{
        Parcel d=Parcel.obtain(),r=Parcel.obtain();
        try{
            d.writeInterfaceToken(DESCRIPTOR);
            if(method==17||method==9||method==15||method==26||method==25)d.writeInt(id);
            if(method==25)d.writeInt(extra);
            if(!b.transact(method,d,r,0))return -1;
            r.readException();return r.dataAvail()==4?r.readInt():-1;
        }finally{d.recycle();r.recycle();}
    }
    private Float f(IBinder b,int method,int id,int extra){
        try{return UnitFrames.getterFloat(get(b,method,id,extra));}catch(RemoteException|RuntimeException e){return null;}
    }
    private Integer i(IBinder b,int method,int id){
        try{return UnitFrames.getterInt(get(b,method,id,0));}catch(RemoteException|RuntimeException e){return null;}
    }
    private void poll(){
        IBinder b=car;
        if(!running||b==null)return;
        long now=SystemClock.elapsedRealtime();
        try{
            Integer doors=i(b,12,0),lamp=i(b,14,0),lights=i(b,13,0);
            put("doors_raw",doors,"","vendor");
            put("headlights",UnitFrames.headlights(lamp==null?-1:lamp,lights==null?-1:lights),"boolean","ok");
            put("realtime.speed",f(b,9,1,0),"","vendor");
            if(now>=nextSlow){
                nextSlow=now+2000;
                for(int id=2;id<UnitFrames.REALTIME.length;id++){Float v=f(b,9,id,0);if(v!=null)put("realtime."+UnitFrames.REALTIME[id],v,"","vendor");}
                for(int id=0;id<UnitFrames.EXTRA.length;id++){Float v=f(b,26,id,0);if(v!=null)put("extra."+UnitFrames.EXTRA[id],v,"","vendor");}
                for(int k=0;k<UnitFrames.STATE_METHODS.length;k++){Integer v=i(b,UnitFrames.STATE_METHODS[k],0);if(v!=null)put("state."+UnitFrames.STATE_KEYS[k],v,"","vendor");}
                Integer outside=i(b,24,0);if(outside!=null)put("outside_temp",UnitFrames.outside(outside),"°C","vendor");
                for(int k=0;k<UnitFrames.TYRE_IDS.length;k++){
                    Integer v=i(b,17,UnitFrames.TYRE_IDS[k]);
                    if(v!=null)put("tyre."+UnitFrames.WHEELS[k%4]+(k<4?".alarm":".sensor"),v,"","vendor");
                }
                for(int k=0;k<4;k++){
                    Integer v=i(b,17,UnitFrames.TYRE_PRESSURE_IDS[k]);
                    if(v!=null&&v>0)put("tyre."+UnitFrames.WHEELS[k]+".pressure",v,"raw","vendor");
                }
            }
            if(now>=nextTrip){
                nextTrip=now+10000;
                for(int trip=1;trip<=4;trip++)for(int k=0;k<UnitFrames.TRIP.length;k++){
                    Float v=f(b,25,trip,k);if(v!=null)put("trip"+trip+"."+UnitFrames.TRIP[k],v,"","vendor");
                }
            }
        }catch(RuntimeException e){Sensors.status(SRC,"ICar read failed");}
        if(running&&car==b)worker.postDelayed(this::poll,300);
    }
}
