package dev.car.bridge;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.*;
import android.net.Uri;
import android.provider.Settings;
import java.util.*;

/** Every runtime permission this app declares, asked for in one go. Nothing beyond the manifest is requested. */
final class Perms {
    private Perms(){}
    static final int CODE=41;
    /** Declared permissions that Android asks the user about and that are not granted yet. */
    static List<String> missing(Context c){
        List<String> out=new ArrayList<>();
        try{
            PackageManager pm=c.getPackageManager();
            String[] all=pm.getPackageInfo(c.getPackageName(),PackageManager.GET_PERMISSIONS).requestedPermissions;
            if(all!=null)for(String p:all){
                try{
                    PermissionInfo info=pm.getPermissionInfo(p,0);
                    @SuppressWarnings("deprecation") int base=info.protectionLevel&PermissionInfo.PROTECTION_MASK_BASE;
                    if(base==PermissionInfo.PROTECTION_DANGEROUS&&c.checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED)out.add(p);
                }catch(PackageManager.NameNotFoundException notOnThisVersion){}
            }
        }catch(PackageManager.NameNotFoundException ignored){}
        return out;
    }
    /** Ask for all missing permissions. Returns false when none are missing. */
    static boolean ask(Activity a){
        List<String> m=missing(a);
        if(m.isEmpty())return false;
        a.requestPermissions(m.toArray(new String[0]),CODE);
        return true;
    }
    /** Android's own page for this app, for permissions refused with "don't ask again". */
    static void details(Activity a){
        try{a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+a.getPackageName())));}catch(RuntimeException ignored){}
    }
}
