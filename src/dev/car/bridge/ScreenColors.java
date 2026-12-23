package dev.car.bridge;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.hardware.display.*;
import android.media.*;
import android.media.projection.*;
import android.os.*;
import java.nio.ByteBuffer;
import java.util.*;

/**
 * Reads the colour of Car Info's energy arrows. Car Info keeps four of them always visible and only swaps their
 * picture (grey, red, green), which accessibility cannot see, so the pixels inside each arrow are counted instead.
 * Uses Android screen capture after the user allows it once (Android 9 offers "Don't show again").
 * The capture only renders while Car Info's energy screen is being read; otherwise its surface is detached and
 * costs nothing. Frames are read at most every 700 ms at half resolution. Nothing is stored or sent anywhere.
 */
public final class ScreenColors extends Service {
    static final String PREFS="colors",WANTED="wanted";
    private static final Object lock=new Object();
    private static MediaProjection projection;
    private static VirtualDisplay display;
    private static ImageReader reader;
    private static HandlerThread thread;
    private static int width,height;
    private static float scale=.5f;
    private static long lastUse=-1;
    static volatile String state="off";

    static boolean ready(){synchronized(lock){return projection!=null;}}
    static boolean wanted(Context c){return c.getSharedPreferences(PREFS,MODE_PRIVATE).getBoolean(WANTED,false);}

    /** Asks for the capture permission (a system dialog). Done from CarBridge's screen, or at start on Android 9. */
    static void ask(Context c){
        try{c.startActivity(new Intent(c,ColorGrant.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION));}
        catch(RuntimeException e){state="could not ask: "+e.getClass().getSimpleName();}
    }
    static void stop(Context c){
        c.getSharedPreferences(PREFS,MODE_PRIVATE).edit().putBoolean(WANTED,false).apply();
        c.stopService(new Intent(c,ScreenColors.class));
    }

    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("colors","Car Info colour reading",NotificationManager.IMPORTANCE_MIN));
        Notification n=new Notification.Builder(this,"colors").setContentTitle("CarBridge reads Car Info's energy arrows")
            .setContentText("Only while that screen is open").setSmallIcon(R.drawable.notification).setOngoing(true).build();
        if(Build.VERSION.SDK_INT>=29)startForeground(2,n,android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        else startForeground(2,n);
        if(intent==null||!intent.hasExtra("code")){if(!ready()){stopSelf();}return START_NOT_STICKY;}
        int code=intent.getIntExtra("code",0);Intent data=intent.getParcelableExtra("data");
        try{
            MediaProjection p=getSystemService(MediaProjectionManager.class).getMediaProjection(code,data);
            if(p==null){state="refused";stopSelf();return START_NOT_STICKY;}
            start(this,p);
            getSharedPreferences(PREFS,MODE_PRIVATE).edit().putBoolean(WANTED,true).apply();
        }catch(RuntimeException e){state="error: "+e.getClass().getSimpleName();stopSelf();}
        return START_NOT_STICKY;
    }
    @Override public void onDestroy(){release();super.onDestroy();}

    private static void start(Context c,MediaProjection p){
        synchronized(lock){
            releaseLocked();
            projection=p;
            thread=new HandlerThread("CarBridgeColors");thread.start();
            Handler h=new Handler(thread.getLooper());
            p.registerCallback(new MediaProjection.Callback(){public void onStop(){
                synchronized(lock){if(projection!=p)return;releaseLocked();state="stopped by Android";}
            }},h);
            android.util.DisplayMetrics m=new android.util.DisplayMetrics();
            ((android.view.WindowManager)c.getSystemService(WINDOW_SERVICE)).getDefaultDisplay().getRealMetrics(m);
            width=Math.max(64,Math.round(m.widthPixels*scale));height=Math.max(64,Math.round(m.heightPixels*scale));
            reader=ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,2);
            // One display for the whole run (Android 14 allows only one per grant). Its surface is detached while idle.
            display=p.createVirtualDisplay("CarBridgeColors",width,height,Math.max(80,Math.round(m.densityDpi*scale)),
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,null,null,h);
            state="ready";
        }
    }
    static void release(){synchronized(lock){releaseLocked();}}
    private static void releaseLocked(){
        if(display!=null)try{display.release();}catch(RuntimeException ignored){}
        if(reader!=null)try{reader.close();}catch(RuntimeException ignored){}
        MediaProjection p=projection;projection=null;display=null;reader=null;
        if(p!=null)try{p.stop();}catch(RuntimeException ignored){}
        if(thread!=null)thread.quitSafely();
        thread=null;state="off";
    }

    /** Detaches the capture surface after 5 s without a read, so nothing is rendered while the screen is closed. */
    static void idle(long now){
        synchronized(lock){
            if(display!=null&&lastUse>=0&&now-lastUse>5000){display.setSurface(null);lastUse=-1;}
        }
    }
    /**
     * Pixel tallies inside each arrow's on-screen bounds, or null when there is no fresh frame yet
     * (the first call after idle attaches the surface; the next call, about 700 ms later, has a frame).
     */
    static Map<String,ScreenFlow.Tally> sample(Map<String,Rect> bounds,long now){
        synchronized(lock){
            if(display==null||reader==null)return null;
            if(lastUse<0){display.setSurface(reader.getSurface());lastUse=now;return null;}
            lastUse=now;
            Image img;
            try{img=reader.acquireLatestImage();}catch(RuntimeException e){return null;}
            if(img==null)return null;
            try{
                Image.Plane plane=img.getPlanes()[0];
                ByteBuffer buf=plane.getBuffer();int row=plane.getRowStride(),px=plane.getPixelStride();
                int w=img.getWidth(),h=img.getHeight();
                Map<String,ScreenFlow.Tally> out=new HashMap<>();
                for(Map.Entry<String,Rect> e:bounds.entrySet()){
                    Rect r=e.getValue();
                    int x0=clamp(Math.round(r.left*scale),w),x1=clamp(Math.round(r.right*scale),w);
                    int y0=clamp(Math.round(r.top*scale),h),y1=clamp(Math.round(r.bottom*scale),h);
                    ScreenFlow.Tally t=new ScreenFlow.Tally();
                    int span=Math.max(1,x1-x0);
                    for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++){
                        int at=y*row+x*px;
                        if(at+2>=buf.limit())continue;
                        ScreenFlow.count(t,buf.get(at)&255,buf.get(at+1)&255,buf.get(at+2)&255,(x-x0+.5)/span);
                    }
                    out.put(e.getKey(),t);
                }
                state="reading";
                return out;
            }catch(RuntimeException e){return null;}
            finally{img.close();}
        }
    }
    private static int clamp(int v,int max){return Math.max(0,Math.min(max,v));}

    /** Transparent activity that shows Android's capture permission dialog and hands the answer to the service. */
    public static final class ColorGrant extends Activity {
        @Override protected void onCreate(Bundle b){
            super.onCreate(b);
            try{startActivityForResult(getSystemService(MediaProjectionManager.class).createScreenCaptureIntent(),7);}
            catch(RuntimeException e){state="no capture on this unit";finish();}
        }
        @Override protected void onActivityResult(int req,int code,Intent data){
            if(req==7&&code==RESULT_OK&&data!=null){
                Intent s=new Intent(this,ScreenColors.class).putExtra("code",code).putExtra("data",data);
                startForegroundService(s);
            }else state="not allowed";
            finish();overridePendingTransition(0,0);
        }
    }
}
