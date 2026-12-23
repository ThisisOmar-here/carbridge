package dev.car.bridge;

import android.content.*;

/** User-selected automatic listening. Never launch an activity or restore an external adapter here. */
public final class Startup extends BroadcastReceiver {
    static SharedPreferences options(Context c){return c.getSharedPreferences("startup",Context.MODE_PRIVATE);}
    static boolean enabled(Context c){return options(c).getBoolean("listen",false);}
    @Override public void onReceive(Context c,Intent i){
        if(!Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())||!enabled(c)||Reader.running)return;
        try{
            c.startForegroundService(new Intent(c,Reader.class).putExtra("mode","Auto").putExtra("boot",true));
        }catch(RuntimeException blocked){
            options(c).edit().putBoolean("blocked",true).apply();
        }
    }
}
