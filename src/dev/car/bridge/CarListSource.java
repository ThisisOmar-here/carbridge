package dev.car.bridge;

import android.content.Context;
import java.io.*;
import java.util.zip.*;

/**
 * Reads the CAN box car list from the Car Info app installed on this head unit, read only.
 * English first, then Chinese. Nothing is copied out of the device or shipped with CarBridge.
 */
final class CarListSource {
    private static CarList cached;
    private static String from="";
    static synchronized CarList load(Context c){
        if(cached!=null)return cached;
        CarList list=new CarList();
        try{
            String apk=c.getPackageManager().getApplicationInfo(UnitFrames.AUTOCAN,0).sourceDir;
            try(ZipFile z=new ZipFile(apk)){
                for(String name:new String[]{"assets/CarType_en.xml","assets/CarType.xml"}){
                    ZipEntry e=z.getEntry(name);
                    if(e==null||e.getSize()>8_000_000)continue;
                    ByteArrayOutputStream out=new ByteArrayOutputStream();
                    try(InputStream in=z.getInputStream(e)){byte[] b=new byte[16384];for(int n;(n=in.read(b))>0;)out.write(b,0,n);}
                    list=CarList.parse(out.toString("UTF-8"));
                    if(!list.isEmpty()){from="Car Info "+name.substring(7);break;}
                }
            }
        }catch(Exception unavailable){}
        cached=list;
        return list;
    }
    static synchronized String origin(){return from;}
}
