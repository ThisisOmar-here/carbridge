package dev.car.bridge;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import java.io.*;
import java.util.*;

/** Read-only look at what the head unit itself knows about the car. No OBD needed.
 * Sources: Android system and global settings, system properties, and the JanCar decoder profile file.
 * Only car or decoder related keys are kept. Nothing is written anywhere. */
final class HeadUnit {
    static final class Finding {
        final String where,key,value;
        Finding(String w,String k,String v){where=w;key=k;value=v;}
        public String toString(){return key+" = "+value;}
    }
    static List<Finding> probe(Context c){
        List<Finding> out=new ArrayList<>();
        for(String table:new String[]{"system","global"}){
            try(Cursor q=c.getContentResolver().query(Uri.parse("content://settings/"+table),new String[]{"name","value"},null,null,null)){
                while(q!=null&&q.moveToNext())keep(out,table,q.getString(0),q.getString(1));
            }catch(RuntimeException unavailable){}
        }
        try{
            Process p=new ProcessBuilder("getprop").redirectErrorStream(true).start();
            try(BufferedReader r=new BufferedReader(new InputStreamReader(p.getInputStream(),"UTF-8"))){
                for(String line;(line=r.readLine())!=null;){
                    java.util.regex.Matcher m=java.util.regex.Pattern.compile("^\\[([^\\]]+)\\]: \\[(.*)\\]$").matcher(line);
                    if(m.find())keep(out,"property",m.group(1),m.group(2));
                }
            }finally{p.destroy();}
        }catch(IOException|RuntimeException unavailable){}
        // JanCar keeps the selected decoder profile here, for example {"strCanIds":"[ 0 ]"} where 0 means none.
        for(String path:new String[]{"/jancar/config/can_config.json"}){
            File f=new File(path);
            if(!f.canRead()||f.length()>4096)continue;
            try(BufferedReader r=new BufferedReader(new InputStreamReader(new FileInputStream(f),"UTF-8"))){
                StringBuilder b=new StringBuilder();for(String l;(l=r.readLine())!=null;)b.append(l.trim());
                keep(out,"file",path,b.toString());
            }catch(IOException|RuntimeException unavailable){}
        }
        return out;
    }
    private static void keep(List<Finding> out,String where,String key,String value){
        if(value==null)return;
        value=value.trim();
        if(value.isEmpty()||value.length()>96)return;
        if(where.equals("file")||Car.relevantKey(key))out.add(new Finding(where,key,value));
    }
}
