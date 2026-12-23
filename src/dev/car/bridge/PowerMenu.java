package dev.car.bridge;

import android.accessibilityservice.AccessibilityService;
import android.content.*;

/**
 * Darb's "Restart screen" asks for the Android power menu (Restart / Power off) when it cannot restart the unit
 * itself. Only CarBridge's screen-reading service may open that menu, so the request comes here. It opens the
 * menu and nothing else: the user still chooses Restart. Result 1 = shown, 0 = screen reading is off.
 */
public final class PowerMenu extends BroadcastReceiver {
    static final String ACTION="dev.car.bridge.POWER_MENU";
    @Override public void onReceive(Context c,Intent i){
        if(!ACTION.equals(i.getAction()))return;
        CarInfoScreen s=CarInfoScreen.live;
        boolean shown=s!=null&&s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG);
        if(isOrderedBroadcast())setResultCode(shown?1:0);
    }
}
