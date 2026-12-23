package dev.car.bridge;

import android.os.*;
import java.lang.reflect.*;
import java.util.Map;

/**
 * Receive-only subscription to the head unit's MCU messages through the system class android.tw.john.TWUtil
 * (/dev/tw), the way the stock TW apps receive car state. Nothing is ever written: no audio routing, no CAN writes.
 */
final class McuLink {
    static final String SRC="mcu";
    private final HandlerThread thread=new HandlerThread("CarBridgeMcu");
    private Object util;
    private final SignalTrial trial;
    private boolean closed;
    private long count;
    private final java.util.Set<Integer> ids=new java.util.HashSet<>();
    McuLink(SignalTrial t){trial=t;thread.start();}

    void start(){
        Sensors.clear(SRC,"Opening MCU bus");
        Handler h=new Handler(thread.getLooper()){
            @Override public void handleMessage(Message m){
                receive(m);
            }
        };
        open(h);
    }
    private synchronized void receive(Message m){
                if(closed)return;
                int id=m.what&0xffff;
                String key=String.format(java.util.Locale.US,"0x%04x",id);
                long now=SystemClock.elapsedRealtime();
                if(m.obj instanceof byte[])trial.observe(key,(byte[])m.obj,now);
                trial.observe(key+".args",java.nio.ByteBuffer.allocate(8).putInt(m.arg1).putInt(m.arg2).array(),now);
                if(ids.add(id)||count%20==0)Sensors.status(SRC,"Received "+ids.size()+" message types");
                count++;
                for(Map.Entry<String,Object[]> e:UnitFrames.mcu(m.what,m.arg1,m.arg2,m.obj).entrySet()){
                    Object[] r=e.getValue();
                    Sensors.put(new Sensors.Sample(SRC,e.getKey(),r[0],(String)r[1],String.format(java.util.Locale.US,"0x%04x",m.what&0xffff),
                        m.obj instanceof byte[]?UnitFrames.hex((byte[])m.obj):null,(String)r[2]));
                }
    }
    private synchronized void open(Handler h){
        try{
            Class<?> c=Class.forName("android.tw.john.TWUtil");
            Object u=c.getConstructor().newInstance();
            int r=(Integer)c.getMethod("open",short[].class).invoke(u,(Object)UnitFrames.MCU_IDS);
            if(r!=0){Sensors.status(SRC,"MCU open returned "+r);return;}
            util=u;
            c.getMethod("start").invoke(u);
            Class<?> ev=Class.forName("android.tw.john.TWUtil$IEvent");
            c.getMethod("addHandler",String.class,Handler.class,ev).invoke(u,"dev.car.bridge",h,null);
            Sensors.status(SRC,"Listening ("+UnitFrames.MCU_IDS.length+" message ids)");
        }catch(ClassNotFoundException e){Sensors.status(SRC,"Not on this head unit");}
        catch(InvocationTargetException e){Sensors.status(SRC,"MCU error: "+e.getCause());}
        catch(Throwable e){Sensors.status(SRC,"MCU unavailable");}
    }
    synchronized void close(){
        closed=true;trial.reset();
        Object u=util;util=null;
        if(u!=null)try{
            Class<?> c=u.getClass();
            try{c.getMethod("removeHandler",String.class).invoke(u,"dev.car.bridge");}catch(Throwable ignored){}
            c.getMethod("stop").invoke(u);c.getMethod("close").invoke(u);
        }catch(Throwable ignored){}
        thread.quitSafely();
        Sensors.clear(SRC,"Stopped");
    }
}
