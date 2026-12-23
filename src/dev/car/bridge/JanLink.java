package dev.car.bridge;

import android.content.*;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;

final class JanLink implements ServiceConnection {
    static final String PKG="com.can.activity", ROOT="com.autoai.canbus.ICanUI",
        SERVICE="com.jancar.canbus.ICanbusService", CALLBACK="com.jancar.canbus.ICanbusCallback";
    private final Context context;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile int uid=-1;
    private boolean bound,closed;
    private volatile boolean listening;
    private IBinder remote;
    JanLink(Context ctx){context=ctx;}
    void start() {
        Sensors.clear("jancar","Looking for JanCar");
        try {
            uid=context.getPackageManager().getPackageUid(PKG,0);
            Intent i=new Intent("com.jancar.canservice").setClassName(PKG,"com.can.ui.CanPopWind");
            bound=context.bindService(i,this,Context.BIND_AUTO_CREATE);
            if(!bound) Sensors.status("jancar","JanCar service unavailable");
        } catch(android.content.pm.PackageManager.NameNotFoundException e) {
            Sensors.status("jancar","JanCar service not detected");
        } catch(RuntimeException e){ Sensors.status("jancar","JanCar binding denied"); }
    }
    private final Binder listener=new Binder(){
        {attachInterface(null,CALLBACK);}
        protected boolean onTransact(int code,Parcel data,Parcel reply,int flags) throws RemoteException {
            if(code<1 || code>14) return super.onTransact(code,data,reply,flags);
            if(Binder.getCallingUid()!=uid) throw new SecurityException();
            data.enforceInterface(CALLBACK);
            try {
                Map<String,Object> rows=JanFrames.decode(code,new JanFrames.Input(){
                    public int integer(){return data.readInt();}
                    public float decimal(){return data.readFloat();}
                    public String string(){return data.readString();}
                    public int bytesLeft(){return data.dataAvail();}
                });
                synchronized(JanLink.this) {
                    if(listening && !rows.isEmpty()){
                        for(Map.Entry<String,Object> e:rows.entrySet()) {
                            boolean flag=code==6 || code==7;
                            Sensors.put(new Sensors.Sample("jancar",e.getKey(),e.getValue(),flag?"boolean":"vendor",
                                null,null,e.getValue()==null?"unavailable":flag?"ok":"vendor"));
                        }
                        Sensors.status("jancar","Receiving events");
                    }
                }
            } catch(RuntimeException malformed){
                synchronized(JanLink.this){if(listening) Sensors.status("jancar","Incompatible event format");}
            }
            if(reply!=null) reply.writeNoException();
            return true;
        }
    };
    private IBinder lookup(IBinder root) throws RemoteException {
        if(!ROOT.equals(root.getInterfaceDescriptor())) throw new RemoteException();
        Parcel in=Parcel.obtain(),out=Parcel.obtain();
        try {
            in.writeInterfaceToken(ROOT);
            in.writeString("CanBusExternManager");
            if(!root.transact(1,in,out,0)) throw new RemoteException();
            out.readException();
            IBinder b=out.readStrongBinder();
            if(b==null || !SERVICE.equals(b.getInterfaceDescriptor())) throw new RemoteException();
            return b;
        } finally { in.recycle(); out.recycle(); }
    }
    private void subscribe(IBinder service,boolean add) throws RemoteException {
        Parcel in=Parcel.obtain(),out=Parcel.obtain();
        try {
            in.writeInterfaceToken(SERVICE); in.writeStrongBinder(listener);
            if(!service.transact(add?1:2,in,out,0)) throw new RemoteException();
            out.readException();
        } finally { in.recycle(); out.recycle(); }
    }
    public synchronized void onServiceConnected(ComponentName n,IBinder root) {
        if(closed) return;
        listening=true;
        Sensors.clear("jancar","Connecting to JanCar");
        worker.execute(()->{
            try {
                remote=lookup(root);
                synchronized(this){
                    if(!listening) return;
                    Sensors.status("jancar","Subscribed · waiting for events");
                }
                subscribe(remote,true);
            } catch(Exception e){
                synchronized(this){if(listening) Sensors.clear("jancar","Incompatible JanCar service");}
            }
        });
    }
    public synchronized void onServiceDisconnected(ComponentName n){
        listening=false;
        if(!closed) Sensors.clear("jancar","JanCar disconnected");
    }
    public void onBindingDied(ComponentName n){onServiceDisconnected(n);}
    public void onNullBinding(ComponentName n){onServiceDisconnected(n);}
    synchronized void close(){
        closed=true; listening=false;
        if(bound) context.unbindService(this);
        worker.execute(()->{try {if(remote!=null) subscribe(remote,false);} catch(Exception ignored){}});
        worker.shutdown();
        Sensors.clear("jancar","Stopped");
    }
}
