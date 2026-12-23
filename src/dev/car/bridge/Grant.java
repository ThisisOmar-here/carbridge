package dev.car.bridge;

import android.app.*;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowManager;

public final class Grant extends Activity {
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        String caller=getCallingPackage();
        if(caller==null) { finish(); return; }
        AlertDialog dialog=new AlertDialog.Builder(this)
            .setTitle("Share vehicle readings?")
            .setMessage(caller+" will be able to read current and future vehicle data while CarBridge collects it. Only allow an app you trust. Revoke access in CarBridge.")
            .setNegativeButton("Deny",(d,w)->finish())
            .setPositiveButton("Allow reading",(d,w)->{
                setResult(RESULT_OK,new Intent().setData(Sensors.URI).addFlags(
                    Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION));
                finish();
            }).setOnCancelListener(d->finish()).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }
}
