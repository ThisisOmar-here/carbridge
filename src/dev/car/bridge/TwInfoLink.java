package dev.car.bridge;

import android.content.*;
import android.os.*;
import java.util.Map;

/**
 * Read-only link to the TW car-info service (com.tw.carinfoservice), the head unit's own car data service.
 * Only transactions 1 (register a listener) and 5 (read the headlight flag) are sent.
 * Every pushed callback is decoded by its parcel layout and published.
 */
final class TwInfoLink implements ServiceConnection {
    static final String PKG="com.tw.carinfoservice",SERVICE="com.tw.carinfoservice.CarServiceAidl",
        CALLBACK="com.tw.carinfoservice.CarServiceCallBack",SRC="twinfo";
    private final Context context;
    private boolean bound;
    private volatile boolean running;
    private int uid=-1;
    TwInfoLink(Context c){context=c;}

    void start(){
        running=true;
        Sensors.clear(SRC,"Looking for car-info service");
        try{
            uid=context.getPackageManager().getPackageUid(PKG,0);
            bound=context.bindService(new Intent("com.tw.carinfoservice.CarService.Bind").setPackage(PKG),this,Context.BIND_AUTO_CREATE);
            if(!bound)Sensors.status(SRC,"Car-info service unavailable");
        }catch(android.content.pm.PackageManager.NameNotFoundException e){Sensors.status(SRC,"Not on this head unit");}
        catch(RuntimeException e){Sensors.status(SRC,"Car-info binding denied");}
    }
    void close(){
        running=false;
        if(bound)try{context.unbindService(this);}catch(RuntimeException ignored){}
        bound=false;
        Sensors.clear(SRC,"Stopped");
    }
    private void publish(int code,Object[] v){
        for(Map.Entry<String,Object[]> e:UnitFrames.twinfo(code,v).entrySet()){
            Object[] r=e.getValue();
            Sensors.put(new Sensors.Sample(SRC,e.getKey(),r[0],(String)r[1],"cb"+code,null,r[0]==null?"unavailable":(String)r[2]));
        }
    }
    private final Binder listener=new Binder(){
        @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException{
            if(code==INTERFACE_TRANSACTION){if(reply!=null)reply.writeString(CALLBACK);return true;}
            if(code<1||code>66||UnitFrames.SIG[code]==null)return super.onTransact(code,data,reply,flags);
            if(uid>=0&&Binder.getCallingUid()!=uid&&Binder.getCallingUid()!=android.os.Process.myUid())throw new SecurityException();
            data.enforceInterface(CALLBACK);
            String sig=UnitFrames.SIG[code];Object[] v=new Object[sig.length()];
            try{
                for(int i=0;i<sig.length();i++){
                    switch(sig.charAt(i)){
                        case 'F':v[i]=data.readFloat();break;
                        case 'S':v[i]=data.readString();break;
                        case 'Z':v[i]=data.readInt()!=0;break;
                        case 'I':v[i]=data.readInt();break;
                        case 'B':{
                            Bundle b=data.readInt()!=0?Bundle.CREATOR.createFromParcel(data):null;
                            if(b!=null){StringBuilder s=new StringBuilder();for(String k:b.keySet())s.append(s.length()==0?"":" ").append(k).append('=').append(b.get(k));v[i]=s.toString();}
                            break;
                        }
                    }
                }
                if(running)publish(code,v);
            }catch(RuntimeException malformed){if(running)Sensors.status(SRC,"Incompatible event format");}
            if(reply!=null)reply.writeNoException();
            return true;
        }
    };
    public void onServiceConnected(ComponentName n,IBinder b){
        new Thread(()->{
            Parcel q=Parcel.obtain(),a=Parcel.obtain();
            try{
                q.writeInterfaceToken(SERVICE);
                if(b.transact(5,q,a,0)){a.readException();if(a.dataAvail()>=4){int val=a.readInt();if(val==0||val==1)publish(2,new Object[]{val==1});}}
            }catch(Exception ignored){}finally{q.recycle();a.recycle();}
            Parcel d=Parcel.obtain(),r=Parcel.obtain();
            try{
                d.writeInterfaceToken(SERVICE);d.writeStrongBinder(listener);b.transact(1,d,r,0);r.readException();
                Sensors.status(SRC,"Connected · receiving events");
            }catch(Exception e){Sensors.status(SRC,"Register failed: "+e.getClass().getSimpleName());}
            finally{d.recycle();r.recycle();}
        },"CarBridgeTwInfo").start();
    }
    public void onServiceDisconnected(ComponentName n){Sensors.clear(SRC,"Car-info service stopped");}
    public void onBindingDied(ComponentName n){onServiceDisconnected(n);}
    public void onNullBinding(ComponentName n){Sensors.status(SRC,"Car-info gave no interface");}
}
