package dev.car.bridge;

import android.app.*;
import android.content.Intent;
import android.os.IBinder;

public final class Reader extends Service {
    private JanLink jan;
    private ObdLink obd;
    // The head unit's own car services. No OBD adapter needed.
    private IcarLink icar;
    private TwInfoLink twinfo;
    private McuLink mcu;
    // FYT/SYU units: the CAN box data the unit itself receives, listen only.
    private FytLink fyt;
    // HCN units (Car Info / com.hcn.autocan): broadcasts, door properties, data service, log. Listen only.
    private HcnLink hcn;
    private AutoCanLink carinfo;
    // Speed without OBD: Car Info's setting checked against satellites.
    private SpeedLink speed;
    private BoxUsb usb;
    static volatile SignalTrial trial;
    static volatile String mode="";
    static volatile boolean running;
    public IBinder onBind(Intent i){return null;}
    public void onCreate(){
        super.onCreate();
        FlowStore.attach(this);
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("reader","Vehicle reader",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,Reader.class).setAction("stop"),PendingIntent.FLAG_IMMUTABLE);
        startForeground(1,new Notification.Builder(this,"reader").setContentTitle("CarBridge is running")
            .setContentText("Open to view vehicle data or change sources").setSmallIcon(R.drawable.notification)
            .setContentIntent(open).setOngoing(true).addAction(new Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this,R.drawable.notification),"Stop",stop).build()).build());
        running=true;
    }
    public int onStartCommand(Intent intent,int flags,int id) {
        // Android closed CarBridge for memory and brought it back: carry on listening.
        if(intent==null)intent=new Intent(this,Reader.class).putExtra("mode","Auto");
        if("stop".equals(intent.getAction())) {stopSelf();return START_NOT_STICKY;}
        if(intent.getBooleanExtra("boot",false)){
            if(!mode.isEmpty())return keep();
            if(!Startup.enabled(this)){stopSelf();return START_NOT_STICKY;}
            Startup.options(this).edit().remove("blocked").apply();
        }
        String request=intent.getStringExtra("mode");
        if(request==null)request="Auto";
        if(!mode.isEmpty()&&(!mode.equals(request)||!"Auto".equals(mode)))return keep();
        mode=request;
        if(trial==null)trial=new SignalTrial();
        if("USB".equals(mode)){
            android.hardware.usb.UsbManager manager=getSystemService(android.hardware.usb.UsbManager.class);
            android.hardware.usb.UsbDevice device=manager==null?null:manager.getDeviceList().get(intent.getStringExtra("device"));
            if(device==null||device.getDeviceId()!=intent.getIntExtra("id",-1)||
               device.getVendorId()!=intent.getIntExtra("vid",-1)||device.getProductId()!=intent.getIntExtra("pid",-1)){
                Sensors.clear("box","Device changed. Select it again.");stopSelf();return START_NOT_STICKY;
            }
            usb=new BoxUsb(manager,device,trial);usb.start();
            return START_NOT_STICKY;
        }
        if(mcu==null){mcu=new McuLink(trial);mcu.start();}
        if("MCU".equals(mode))return START_NOT_STICKY;
        if(fyt==null){fyt=new FytLink(this,trial);fyt.start();}
        if(speed==null){speed=new SpeedLink(this);speed.start();}
        if(hcn==null){hcn=new HcnLink(this,trial);hcn.start();}
        if(jan==null){jan=new JanLink(this);jan.start();}
        if(icar==null){icar=new IcarLink(this);icar.start();}
        if(twinfo==null){twinfo=new TwInfoLink(this);twinfo.start();}
        if(carinfo==null){carinfo=new AutoCanLink(this);carinfo.start();}
        if(obd!=null){obd.close();obd=null;}
        String adapter=intent.getStringExtra("adapter");
        if(adapter!=null){obd=new ObdLink(this,adapter);obd.start();}
        return START_STICKY;
    }
    private static int keep(){return "Auto".equals(mode)?START_STICKY:START_NOT_STICKY;}
    public void onDestroy(){
        if(usb!=null)usb.close();
        if(obd!=null)obd.close();
        if(jan!=null)jan.close();
        if(icar!=null)icar.close();
        if(twinfo!=null)twinfo.close();
        if(mcu!=null)mcu.close();
        if(fyt!=null)fyt.close();
        if(hcn!=null)hcn.close();
        if(speed!=null)speed.close();
        if(carinfo!=null)carinfo.close(true);
        trial=null;mode="";running=false; super.onDestroy();
    }
}
