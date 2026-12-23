package dev.car.bridge;

import android.accessibilityservice.AccessibilityService;
import android.os.*;
import android.view.accessibility.*;
import java.util.*;

/**
 * Reads the hybrid flow from Car Info's own energy screen while it is on screen. Read only: it never clicks,
 * types or changes anything, and it only looks at Car Info (com.hcn.autocan). The user turns it on once in
 * Android Settings › Accessibility › CarBridge. Each reading also teaches FlowLearner, so later the flow can be
 * read from the CAN box messages with Car Info closed.
 */
public final class CarInfoScreen extends AccessibilityService {
    static final String SRC="screen";
    static volatile boolean on;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private long lastEvent=-1;
    private final Runnable poll=new Runnable(){public void run(){
        if(!on)return;
        long now=SystemClock.elapsedRealtime();
        if(now-lastEvent<30000)read();
        ScreenColors.idle(now);CarHold.tick(now);
        handler.postDelayed(this,700);
    }};
    /** The running service, for PowerMenu. Null while screen reading is off. */
    static volatile CarInfoScreen live;
    @Override protected void onServiceConnected(){
        live=this;
        FlowStore.attach(this);on=true;
        Sensors.status(SRC,"Ready · open Car Info's energy screen");
        // Android 9 remembers "Don't show again", so asking again at start is silent there.
        if(Build.VERSION.SDK_INT<29&&ScreenColors.wanted(this)&&!ScreenColors.ready())ScreenColors.ask(this);
        handler.post(poll);
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent e){
        if(e==null||e.getPackageName()==null||!ScreenFlow.PKG.contentEquals(e.getPackageName()))return;
        lastEvent=SystemClock.elapsedRealtime();
    }
    private void read(){
        AccessibilityNodeInfo root;
        try{root=getRootInActiveWindow();}catch(RuntimeException e){return;}
        if(root==null)return;
        try{
            if(root.getPackageName()==null||!ScreenFlow.PKG.contentEquals(root.getPackageName()))return;
            Set<String> shown=new TreeSet<>();int found=0;
            Map<String,android.graphics.Rect> painted=new HashMap<>();
            for(String id:ScreenFlow.ARROWS){
                List<AccessibilityNodeInfo> nodes=root.findAccessibilityNodeInfosByViewId(ScreenFlow.PKG+":id/"+id);
                if(nodes==null||nodes.isEmpty())continue;
                found++;
                for(AccessibilityNodeInfo n:nodes){
                    if(n.isVisibleToUser()){
                        shown.add(id);
                        android.graphics.Rect r=new android.graphics.Rect();n.getBoundsInScreen(r);
                        if(!r.isEmpty())painted.put(id,r);
                    }
                    n.recycle();
                }
            }
            if(found==0){if(!readFuel(root)&&!readTyres(root))Sensors.status(SRC,"Car Info open · not on the energy, trip or tyre screen");return;}
            long now=SystemClock.elapsedRealtime();
            painted.keySet().retainAll(Arrays.asList(ScreenFlow.PAINTED));
            String flow;String how;
            if(ScreenColors.ready()){
                Map<String,ScreenFlow.Tally> tally=ScreenColors.sample(painted,now);
                if(tally==null){Sensors.status(SRC,"Energy screen found · reading colours…");return;}
                flow=ScreenFlow.fromColours(tally,shown);how="arrow colours";
                StringBuilder c=new StringBuilder();
                for(String id:ScreenFlow.PAINTED){
                    int t=ScreenFlow.tint(tally.get(id));
                    c.append(c.length()==0?"":",").append(id).append('=').append(t==ScreenFlow.RED?"red":t==ScreenFlow.GREEN?"green":t==ScreenFlow.OFF?"grey":"?");
                }
                Sensors.put(new Sensors.Sample(SRC,"arrow_colours",c.toString(),"","screen pixels",null,"vendor"));
            }else{flow=ScreenFlow.fromVisibility(shown,found);how="arrow visibility (regen only)";}
            Sensors.put(new Sensors.Sample(SRC,"arrows",shown.isEmpty()?"(none)":String.join(",",shown),"",found+" arrows found",null,"vendor"));
            if(flow==null){
                Sensors.status(SRC,ScreenColors.ready()?"Energy screen found · colours unclear":
                    "Energy screen found · allow colour reading in CarBridge › Hybrid flow");
                return;
            }
            FlowLearner.truth(flow,now);
            Sensors.put(new Sensors.Sample(SRC,FlowRouter.KEY,flow,"","Car Info energy screen ("+how+")",null,"vendor"));
            Sensors.status(SRC,"Reading Car Info energy screen ("+how+")");
        }finally{root.recycle();}
    }
    /** Car Info's tyre page: four pressures in kPa (published under screen/, mapped to car/tyre.*). */
    private boolean readTyres(AccessibilityNodeInfo root){
        long now=SystemClock.elapsedRealtime();int n=0;
        for(int i=0;i<4;i++){
            List<AccessibilityNodeInfo> nodes=root.findAccessibilityNodeInfosByViewId(ScreenFlow.PKG+":id/"+TyreScreen.IDS[i]);
            if(nodes==null)continue;
            String text=null;
            for(AccessibilityNodeInfo node:nodes){if(text==null&&node.getText()!=null)text=node.getText().toString();node.recycle();}
            double k=TyreScreen.kpa(text);
            if(!Double.isFinite(k))continue;
            n++;TyreScreen.learners[i].truth(k,now);
            Sensors.put(new Sensors.Sample(SRC,TyreScreen.key(i),k,"kPa","Car Info tyre page",null,"vendor"));
        }
        if(n>0)Sensors.status(SRC,"Reading Car Info tyre page ("+n+" tyres)");
        return n>0;
    }
    /** Car Info's trip screen (Cruising Range, Average). Teaches the box learners and feeds FuelRouter. */
    private boolean readFuel(AccessibilityNodeInfo root){
        Map<String,String> text=new HashMap<>();
        for(String id:new String[]{"textView3","textView6","textView7","textView8"}){
            List<AccessibilityNodeInfo> nodes=root.findAccessibilityNodeInfosByViewId(ScreenFlow.PKG+":id/"+id);
            if(nodes==null)continue;
            for(AccessibilityNodeInfo n:nodes){if(n.getText()!=null&&!text.containsKey(id))text.put(id,n.getText().toString());n.recycle();}
        }
        double[] f=FuelRouter.fromScreen(text);
        if(f==null)return false;
        long now=SystemClock.elapsedRealtime();
        if(Double.isFinite(f[0])){FuelRouter.rangeLearner.truth(f[0],now);Sensors.put(new Sensors.Sample(SRC,FuelRouter.RANGE,f[0],"km","Car Info trip screen",null,"vendor"));}
        if(Double.isFinite(f[1])){FuelRouter.avgLearner.truth(f[1],now);Sensors.put(new Sensors.Sample(SRC,FuelRouter.AVG,f[1],"L/100km","Car Info trip screen",null,"vendor"));}
        Sensors.status(SRC,"Reading Car Info trip screen");
        return true;
    }
    @Override public void onInterrupt(){}
    @Override public void onDestroy(){live=null;on=false;handler.removeCallbacks(poll);Sensors.clear(SRC,"Off");super.onDestroy();}
}
