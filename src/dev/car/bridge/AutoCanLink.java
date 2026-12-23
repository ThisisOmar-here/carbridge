package dev.car.bridge;

import android.content.*;
import android.content.pm.PackageInfo;
import android.os.*;

/**
 * Looks for the Car Info app (com.hcn.autocan), which drives the CAN box on many head units.
 * Its service interface is not documented and its code is not in the APK, so no service method is ever called.
 * CarBridge only connects if the service is already running (it is never started from here), reads the
 * interface name through the standard binder query, and disconnects. The car data Car Info decodes reaches
 * the head unit's own services, which CarBridge reads through the ICar, car-info and MCU sources.
 */
final class AutoCanLink implements ServiceConnection {
    static final String SRC="carinfo";
    private final Context context;
    private boolean bound;
    AutoCanLink(Context c){context=c;}

    void start(){
        Sensors.clear(SRC,"Looking for Car Info");
        try{
            PackageInfo p=context.getPackageManager().getPackageInfo(UnitFrames.AUTOCAN,0);
            Sensors.put(new Sensors.Sample(SRC,"app_version",p.versionName,"",null,null,"ok"));
        }catch(android.content.pm.PackageManager.NameNotFoundException e){Sensors.status(SRC,"Car Info not installed");return;}
        try{
            // Flags 0: connect only to a service that is already running. Never start it.
            bound=context.bindService(new Intent(UnitFrames.AUTOCAN_SERVICE).setPackage(UnitFrames.AUTOCAN),this,0);
            Sensors.status(SRC,bound?"Car Info installed · waiting for its service":"Car Info installed · service not reachable");
        }catch(RuntimeException e){Sensors.status(SRC,"Car Info installed · binding denied");}
    }
    public void onServiceConnected(ComponentName n,IBinder b){
        new Thread(()->{
            String name;
            try{name=b.getInterfaceDescriptor();}catch(RemoteException e){name=null;}
            Sensors.put(new Sensors.Sample(SRC,"service_interface",name==null||name.isEmpty()?null:name,"",null,null,name==null?"unavailable":"ok"));
            Sensors.status(SRC,"Car Info running · data arrives through the head unit sources");
            close(false);
        },"CarBridgeCarInfo").start();
    }
    public void onServiceDisconnected(ComponentName n){}
    public void onNullBinding(ComponentName n){Sensors.status(SRC,"Car Info running · no client interface");close(false);}
    synchronized void close(boolean clear){
        if(bound)try{context.unbindService(this);}catch(RuntimeException ignored){}
        bound=false;
        if(clear)Sensors.clear(SRC,"Stopped");
    }
}
