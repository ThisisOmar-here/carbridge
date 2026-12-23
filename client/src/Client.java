package dev.car.sample;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import java.util.concurrent.*;

public final class Client extends Activity {
    private static final Uri URI=Uri.parse("content://dev.car.bridge/v1/sensors");
    private static final String APP="dev.car.bridge";
    private static final int REQUEST=41;
    private TextView output;
    private ScheduledExecutorService poll;
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);
        int p=(int)(16*getResources().getDisplayMetrics().density);layout.setPadding(p,p,p,p);
        TextView title=new TextView(this);title.setText("CarBridge  /  API client");title.setTextSize(22);layout.addView(title);
        LinearLayout bar=new LinearLayout(this);layout.addView(bar);
        Button request=new Button(this);request.setText("Request access");bar.addView(request);
        Button open=new Button(this);open.setText("Open reader");bar.addView(open);
        request.setOnClickListener(v->{
            try{startActivityForResult(new Intent().setClassName(APP,APP+".Grant"),REQUEST);}
            catch(ActivityNotFoundException e){output.setText("Install CarBridge first.");}
        });
        open.setOnClickListener(v->{
            try{startActivity(new Intent().setClassName(APP,APP+".Main"));}
            catch(ActivityNotFoundException e){output.setText("Install CarBridge first.");}
        });
        ScrollView scroll=new ScrollView(this);layout.addView(scroll);output=new TextView(this);
        output.setTextSize(16);output.setTextIsSelectable(true);scroll.addView(output);setContentView(layout);
    }
    protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request==REQUEST && result==RESULT_OK && data!=null && URI.equals(data.getData())){
            try{getContentResolver().takePersistableUriPermission(URI,Intent.FLAG_GRANT_READ_URI_PERMISSION);}
            catch(SecurityException e){output.setText("Access could not be saved. Request it again.");}
        }
    }
    protected void onResume(){
        super.onResume();
        poll=Executors.newSingleThreadScheduledExecutor();
        poll.scheduleWithFixedDelay(()->{
            String text=read();
            runOnUiThread(()->{if(!isDestroyed() && !isFinishing())output.setText(text);});
        },0,1,TimeUnit.SECONDS);
    }
    protected void onPause(){poll.shutdownNow();super.onPause();}
    private String read() {
        try(Cursor c=getContentResolver().query(URI,null,null,null,null)){
            if(c==null)return "Install CarBridge and request access.";
            StringBuilder b=new StringBuilder();
            while(c.moveToNext()){
                String key=get(c,"key"),state=get(c,"state");
                b.append(get(c,"source")).append("  /  ");
                if("_status".equals(key)) b.append(get(c,"value"));
                else {
                    String value=get(c,"value");
                    b.append(key).append("   ").append(value==null?"—":value+" "+get(c,"unit"))
                        .append("   [").append(state).append(", ").append(get(c,"age_ms")).append(" ms]");
                }
                b.append("\n\n");
            }
            return b.toString();
        }catch(SecurityException denied){return "Request read access to see vehicle data, then start a source in CarBridge.";}
        catch(RuntimeException error){return "Reader unavailable. Check installation and access.";}
    }
    private static String get(Cursor c,String name){return c.getString(c.getColumnIndexOrThrow(name));}
}
