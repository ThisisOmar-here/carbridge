package dev.car.bridge;

import android.hardware.usb.*;
import android.os.SystemClock;
import java.util.*;

/** Input only. A dedicated, preconfigured CDC data interface must already stream box bytes.
 * No UART setup, writes, requests for frames, driver detachment or device resets. */
final class BoxUsb {
    static final String SRC="box";
    final UsbManager manager;
    final UsbDevice device;
    final SignalTrial trial;
    private boolean stopped;
    private final BoxFrames frames=new BoxFrames(this::onFrame);
    BoxUsb(UsbManager m,UsbDevice d,SignalTrial t){manager=m;device=d;trial=t;}
    private static UsbEndpoint input(UsbInterface port){
        if(port.getInterfaceClass()!=UsbConstants.USB_CLASS_CDC_DATA||port.getAlternateSetting()!=0)return null;
        UsbEndpoint in=null;
        for(int i=0;i<port.getEndpointCount();i++){
            UsbEndpoint ep=port.getEndpoint(i);
            if(ep.getDirection()==UsbConstants.USB_DIR_IN&&ep.getType()==UsbConstants.USB_ENDPOINT_XFER_BULK){
                if(in!=null)return null;
                in=ep;
            }
        }
        return in;
    }
    static UsbInterface port(UsbDevice d){
        UsbInterface found=null;
        for(int i=0;i<d.getInterfaceCount();i++){
            UsbInterface p=d.getInterface(i);
            if(input(p)==null)continue;
            if(found!=null)return null;
            found=p;
        }
        return found;
    }
    private synchronized void onFrame(String key,byte[] data){
        if(stopped)return;
        trial.observe(key,data,SystemClock.elapsedRealtime());
        String hex=BoxFrames.hex(data);
        Sensors.put(new Sensors.Sample(SRC,key,hex,"",key,hex,"vendor"));
    }
    private synchronized boolean active(){return !stopped;}
    synchronized void close(){stopped=true;trial.reset();Sensors.clear(SRC,"Stopped");}
    private synchronized void lost(String msg){
        if(stopped)return;
        stopped=true;trial.reset();Sensors.clear(SRC,msg);
    }
    void start(){
        Sensors.clear(SRC,"Opening USB input");
        new Thread(this::listen,"BoxInput").start();
    }
    private synchronized void status(long age){
        if(stopped)return;
        Sensors.status(SRC,frames.total+" bytes / "+frames.valid+" frames / "+frames.rejected+" rejected"+
            (frames.total==0?" • waiting for stream":frames.valid==0?" • format unknown":age>3000?" • no recent frames":""));
    }
    private void listen(){
        UsbDeviceConnection link=null;
        UsbInterface p=port(device);
        boolean claimed=false;
        try{
            if(!active()||p==null||!manager.hasPermission(device)){lost("USB permission or input missing");return;}
            link=manager.openDevice(device);
            if(link==null||!(claimed=link.claimInterface(p,false))){lost("USB busy or unavailable");return;}
            UsbEndpoint ep=input(p);
            byte[] buf=new byte[4096];
            long report=0,last=0;
            while(active()){
                long before=SystemClock.elapsedRealtime(),old=frames.valid;
                int n=link.bulkTransfer(ep,buf,buf.length,350);
                long now=SystemClock.elapsedRealtime();
                if(n>0)frames.feed(buf,n);
                else{
                    if(now-before>=300)frames.gap();
                    if(now-before<40)SystemClock.sleep(40);
                }
                if(frames.valid!=old)last=now;
                if(now>=report){
                    UsbDevice current=manager.getDeviceList().get(device.getDeviceName());
                    if(current==null||current.getDeviceId()!=device.getDeviceId()||!manager.hasPermission(device)){
                        lost("Disconnected. Stop and select the input again.");return;
                    }
                    status(now-last);report=now+800;
                }
            }
        }catch(RuntimeException e){lost("Cannot read USB input");}
        finally{
            if(link!=null){
                try{if(claimed)link.releaseInterface(p);}finally{link.close();}
            }
        }
    }
}
