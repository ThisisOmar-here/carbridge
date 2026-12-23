package dev.car.bridge;

import java.util.*;

/**
 * One vehicle speed (km/h) without an OBD adapter, from whatever the head unit offers:
 *  - Car Info's setting (Settings.System car_speed_value). It has no timestamp, so it counts only after it was seen
 *    to change, a non-zero value is dropped HOLD_MS after its last change unless satellites agree with it, and it is
 *    ignored as frozen when satellites contradict it for 3 s while it does not move. It is trusted again when it changes.
 *  - the satellite chip's own speed, when the chip gives one;
 *  - distance between positions, for chips that report 0 forever or no speed at all.
 * Car Info leads while it is alive (no satellite delay). Pure Java (desktop tested, SpeedChecks).
 */
final class SpeedMix {
    static final long HOLD_MS=20000,FRESH_MS=3500,CONTRADICT_MS=3000,STILL_MS=4000;
    private static final long WINDOW_MS=15000;
    private double can=Double.NaN;
    private long changedAt=-1,contraSince=-1;
    private boolean proven,frozen;
    private String source="";

    private static final class Fix{final long t;final double lat,lon,acc;Fix(long a,double b,double c,double d){t=a;lat=b;lon=c;acc=d;}}
    /** One location provider. */
    private static final class Track{
        final ArrayDeque<Fix> fixes=new ArrayDeque<>();
        long at=-1;double speed=Double.NaN;int run;boolean alive,measured;
    }
    private final Track gps=new Track(),fused=new Track();

    /** One poll of the raw setting text. */
    synchronized void can(String text,long now){
        double v;
        try{v=text==null?Double.NaN:Double.parseDouble(text.trim());}catch(NumberFormatException e){return;}
        if(!(v>=0&&v<=250))return;
        if(Double.isNaN(can)){can=v;changedAt=now;return;}
        if(v!=can){can=v;changedAt=now;proven=true;frozen=false;contraSince=-1;}
    }
    /** Ignition off: the next trip proves the setting again. */
    synchronized void resetCan(){can=Double.NaN;changedAt=contraSince=-1;proven=frozen=false;}

    /** A position: t in elapsedRealtime ms, acc in metres (0 = unknown), kmh only when hasSpeed. Network fixes are ignored. */
    synchronized void fix(String provider,long t,double lat,double lon,double acc,boolean hasSpeed,double kmh){
        Track k="gps".equals(provider)?gps:"fused".equals(provider)?fused:null;
        if(k==null||t<=k.at)return;
        if(!(acc>0))acc=15;
        if(acc>50||(lat==0&&lon==0)||!(Math.abs(lat)<=90&&Math.abs(lon)<=180))return;
        if(k.at>=0&&t-k.at>5000){k.fixes.clear();k.run=0;}
        k.at=t;k.fixes.addLast(new Fix(t,lat,lon,acc));
        while(t-k.fixes.peekFirst().t>WINDOW_MS||k.fixes.size()>120)k.fixes.removeFirst();
        double moved=travelled(new ArrayList<>(k.fixes));
        boolean chip=hasSpeed&&kmh>=3&&kmh<=240;
        k.run=chip?k.run+1:0;if(k.run>=3)k.alive=true;
        k.measured=chip;
        if(chip)k.speed=kmh<12&&moved==0?0:kmh;     // a drifting parked chip can claim a few km/h
        else if(hasSpeed&&k.alive&&kmh<3)k.speed=0; // a chip that works tells the truth about standing still
        else k.speed=moved;                         // no speed field, or one that has only ever said 0
        judge(t);
    }
    /** Speed from distance over the shortest baseline clear of the position error; 0 when standing; NaN when unsure. */
    private static double travelled(List<Fix> f){
        int n=f.size();Fix z=f.get(n-1);
        for(int i=n-3;i>=0;i--){
            Fix a=f.get(i);long ms=z.t-a.t;
            double d=metres(a,z);
            if(ms<2000||d<Math.max(12,2*Math.max(a.acc,z.acc)))continue;
            // Both halves must move alike, so one jump of the position is not driving.
            Fix m=f.get((i+n-1)/2);if(m.t<=a.t||m.t>=z.t)continue;
            double u=metres(a,m)/(m.t-a.t),w=metres(m,z)/(z.t-m.t),v=d*3600/ms;
            if(Math.min(u,w)*2.5<Math.max(u,w)||v>220)continue;
            return v;
        }
        double far=0;long span=0;
        for(Fix a:f)if(z.t-a.t<=9000){far=Math.max(far,metres(a,z));span=Math.max(span,z.t-a.t);}
        return span>=8000&&far<Math.max(10,.6*z.acc)?0:Double.NaN;
    }
    private static double metres(Fix a,Fix b){
        double y=(b.lat-a.lat)*111320,x=(b.lon-a.lon)*111320*Math.cos(Math.toRadians(a.lat));
        return Math.sqrt(x*x+y*y);
    }
    private Track track(long now){
        if(fresh(gps,now)&&Double.isFinite(gps.speed))return gps;
        return fresh(fused,now)&&Double.isFinite(fused.speed)?fused:null;
    }
    private static boolean fresh(Track k,long now){return k.at>=0&&now>=k.at&&now-k.at<=FRESH_MS;}
    /** Does the satellite speed contradict a setting that has stopped moving? */
    private void judge(long now){
        Track k=track(now);
        if(k==null||!proven){contraSince=-1;return;}
        double g=k.speed;
        boolean differs=can==0?g>=5:Math.abs(can-g)>Math.max(8,.2*g);
        if(!differs){contraSince=-1;return;}
        if(contraSince<0)contraSince=now;
        if(now-contraSince>=CONTRADICT_MS&&now-changedAt>=STILL_MS)frozen=true;
    }
    /** The speed to publish now, or NaN when nothing is reliable. */
    synchronized double best(long now){
        Track k=track(now);
        if(proven&&!frozen){
            boolean agreed=k!=null&&k.speed>=15&&contraSince<0;
            if(can==0||now-changedAt<=HOLD_MS||agreed){source="Car Info";return can;}
        }
        if(k!=null){source=k.measured?"satellite":"position";return Math.round(k.speed*10)/10.0;}
        source="";return Double.NaN;
    }
    /** Where the last best() came from. */
    synchronized String source(){return source;}
    /** One line for the CarBridge screen and recordings. */
    synchronized String report(long now){
        return "Car Info: "+(Double.isNaN(can)?"no value":(int)can+(frozen?" (frozen, ignored)":proven?" (live)":" (never changed yet)"))
            +" · satellite: "+say(gps,now)+" · fused: "+say(fused,now);
    }
    private static String say(Track k,long now){
        return k.at<0?"no position yet":!fresh(k,now)?"lost":Double.isNaN(k.speed)?"measuring":Math.round(k.speed)+" km/h"+(k.measured?"":" by distance");
    }
}
