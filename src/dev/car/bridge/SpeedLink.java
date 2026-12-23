package dev.car.bridge;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.location.*;
import android.os.*;
import android.provider.Settings;

/**
 * Publishes one speed twice a second without an OBD adapter (SpeedMix decides), as speed/best.kmh -> car/speed.
 * Reads Car Info's speed setting the moment it changes, plus the head unit's own satellite positions.
 * It also keeps Car Info's service running: that app writes the setting, so if Android closes it the number freezes.
 * The connection only holds the service open; no method of it is ever called. Positions stay on this unit.
 */
final class SpeedLink {
    static final String SRC="speed",KEY="best.kmh",SETTING="car_speed_value";
    private static volatile SpeedLink current;
    private final Context context;
    private final SpeedMix mix=new SpeedMix();
    private final HandlerThread thread=new HandlerThread("CarBridgeSpeed");
    private Handler handler;
    private LocationManager lm;
    private ContentObserver observer;
    private volatile boolean closed;
    private boolean gps,fused,held;
    private long lastSetup=-1,lastHold=-1;
    private String shown="";
    SpeedLink(Context c){context=c.getApplicationContext();}

    void start(){
        current=this;
        Sensors.clear(SRC,"Starting");
        thread.start();handler=new Handler(thread.getLooper());
        lm=context.getSystemService(LocationManager.class);
        observer=new ContentObserver(handler){@Override public void onChange(boolean self){if(!closed){read();publish();}}};
        try{context.getContentResolver().registerContentObserver(Settings.System.getUriFor(SETTING),false,observer);}catch(RuntimeException e){observer=null;}
        handler.post(loop);
    }
    static void ignitionOff(){SpeedLink s=current;if(s!=null)s.mix.resetCan();}

    private final Runnable loop=new Runnable(){public void run(){
        if(closed)return;
        try{
            long now=SystemClock.elapsedRealtime();
            // Retried, so a permission or a location switch turned on later works without a restart.
            if(lastSetup<0||now-lastSetup>5000){lastSetup=now;listen();}
            if(!held&&(lastHold<0||now-lastHold>15000)){lastHold=now;hold();}
            read();publish();
        }catch(RuntimeException ignored){}
        handler.postDelayed(this,500);
    }};
    private void read(){
        try{mix.can(Settings.System.getString(context.getContentResolver(),SETTING),SystemClock.elapsedRealtime());}catch(RuntimeException ignored){}
    }
    private void publish(){
        long now=SystemClock.elapsedRealtime();
        double v=mix.best(now);String from=mix.source();
        if(Double.isFinite(v))Sensors.put(new Sensors.Sample(SRC,KEY,v,"km/h",from,null,"vendor"));
        String s=(Double.isFinite(v)?"Using "+from:"No speed yet")+(allowed()?"":" · allow Location for CarBridge")+" · "+mix.report(now);
        if(!s.equals(shown)){shown=s;Sensors.status(SRC,s);}
    }
    private boolean allowed(){return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
    private void listen(){
        if(lm==null||!allowed())return;
        if(!gps)gps=request(LocationManager.GPS_PROVIDER);
        if(!fused)fused=request("fused");
    }
    private boolean request(String provider){
        try{
            if(!lm.getAllProviders().contains(provider))return false;
            lm.requestLocationUpdates(provider,500,0,listener,thread.getLooper());return true;
        }catch(RuntimeException unavailable){return false;}
    }
    private final LocationListener listener=new LocationListener(){
        public void onLocationChanged(Location l){
            if(closed)return;
            long now=SystemClock.elapsedRealtime(),t=l.getElapsedRealtimeNanos()/1000000;
            if(t<=0||t>now)t=now;          // some units leave the time out
            if(now-t>3000)return;          // an old position says nothing about speed now
            mix.fix(l.getProvider(),t,l.getLatitude(),l.getLongitude(),l.hasAccuracy()?l.getAccuracy():0,l.hasSpeed(),l.getSpeed()*3.6);
        }
        public void onStatusChanged(String p,int s,Bundle b){}
        public void onProviderEnabled(String p){}
        public void onProviderDisabled(String p){}
    };
    /** Starts Car Info's service if needed and keeps it alive while CarBridge runs. */
    private void hold(){
        if(!HcnLink.present(context))return;
        try{
            held=context.bindService(new Intent(UnitFrames.AUTOCAN_SERVICE).setPackage(UnitFrames.AUTOCAN),keep,Context.BIND_AUTO_CREATE);
            if(!held)context.unbindService(keep);
        }catch(RuntimeException refused){held=false;}
    }
    private final ServiceConnection keep=new ServiceConnection(){
        public void onServiceConnected(ComponentName n,IBinder b){}
        public void onServiceDisconnected(ComponentName n){} // Android restarts it for us
        public void onBindingDied(ComponentName n){Handler h=handler;if(h!=null)h.post(()->{release();lastHold=SystemClock.elapsedRealtime();});}
        public void onNullBinding(ComponentName n){}
    };
    private synchronized void release(){
        if(held)try{context.unbindService(keep);}catch(RuntimeException ignored){}
        held=false;
    }
    void close(){
        closed=true;if(current==this)current=null;
        if(observer!=null)try{context.getContentResolver().unregisterContentObserver(observer);}catch(RuntimeException ignored){}
        if(lm!=null)try{lm.removeUpdates(listener);}catch(RuntimeException ignored){}
        handler.removeCallbacksAndMessages(null);
        handler.post(()->{release();if(current==null)Sensors.clear(SRC,"Stopped");});
        thread.quitSafely();
    }
}
