package dev.car.bridge;

import java.util.*;

/**
 * Car Info's Toyota tyre page (layout toyota_tpms in com.hcn.autocan): pressure texts flpa, frpa, rlpa, rrpa and
 * temperature texts fltemp, frtemp, rltemp, rrtemp. Each reading also teaches a NumberLearner, so the pressures
 * can later be read from the CAN box messages with Car Info closed. Pure Java (desktop tested).
 */
final class TyreScreen {
    private TyreScreen(){}
    static final String[] WHEELS={"front_left","front_right","rear_left","rear_right"};
    static final String[] IDS={"flpa","frpa","rlpa","rrpa"};
    static final NumberLearner[] learners={new NumberLearner("tyre.fl"),new NumberLearner("tyre.fr"),new NumberLearner("tyre.rl"),new NumberLearner("tyre.rr")};
    static String key(int i){return "tyre."+WHEELS[i]+".pressure";}
    /** "230kPa", "2.3 bar", "33.5psi", "230" (Car Info shows kPa by default) → kPa; NaN for 0, blank or nonsense. */
    static double kpa(String text){
        if(text==null)return Double.NaN;
        String t=text.trim().toLowerCase(Locale.US).replace(',','.');
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("[0-9]+(\\.[0-9]+)?").matcher(t);
        if(!m.find())return Double.NaN;
        double n=Double.parseDouble(m.group());
        double k=t.contains("psi")?n*6.894757:t.contains("bar")?n*100:t.contains("kg")?n*98.0665:n<10?n*100:n<80?n*6.894757:n;
        return k>=60&&k<=600?Math.round(k*10)/10.0:Double.NaN;
    }
    /** Box messages: learned pressures, once a rule exists. */
    static List<Sensors.Sample> learned(String key,byte[] b,long now,String hex){
        List<Sensors.Sample> out=new ArrayList<>();
        for(int i=0;i<4;i++){
            Double v=learners[i].feed(key,b,now);
            if(v!=null&&v>=60&&v<=600)out.add(new Sensors.Sample("learned",key(i),v,"kPa",key,hex,"vendor"));
        }
        return out;
    }
}
