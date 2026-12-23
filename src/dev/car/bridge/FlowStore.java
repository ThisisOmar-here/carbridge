package dev.car.bridge;

import android.content.*;

/** Keeps the chosen flow way and the learned box rule across restarts (app private preferences). */
final class FlowStore implements FlowRouter.Store {
    private final SharedPreferences prefs;
    private FlowStore(Context c){prefs=c.getApplicationContext().getSharedPreferences("flow",Context.MODE_PRIVATE);}
    static void attach(Context c){if(FlowRouter.store==null)FlowRouter.store=new FlowStore(c);}
    public String get(String key){return prefs.getString(key,null);}
    public void put(String key,String value){prefs.edit().putString(key,value).apply();}
}
