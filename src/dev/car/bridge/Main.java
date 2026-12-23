package dev.car.bridge;

import android.app.*;
import android.hardware.usb.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;

public final class Main extends Activity {
    static final int BG=0xff0b141e, PANEL=0xff152431, MINT=0xff60e5c0, TEXT=0xfff3f7fa, SUB=0xffa4b9c9;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private TextView reception,jan,unit,obd,count,runState,empty,vehicle,vehicleNote;
    private LinearLayout controls;
    private EditText search;
    private Button stop;
    private ListView list;
    private final List<String[]> rows=new ArrayList<>();
    private int dp(int i){return Math.round(i*getResources().getDisplayMetrics().density);}
    private GradientDrawable surface(int color){
        GradientDrawable s=new GradientDrawable();s.setColor(color);s.setCornerRadius(dp(12));return s;
    }
    private LinearLayout box(boolean horizontal){
        LinearLayout v=new LinearLayout(this);v.setOrientation(horizontal?0:1);v.setGravity(Gravity.CENTER_VERTICAL);return v;
    }
    private TextView label(String value,int size,int color,boolean bold) {
        TextView t=new TextView(this);t.setText(value);t.setTextColor(color);t.setTextSize(size);
        if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private void fill(LinearLayout p,View v){p.addView(v,new LinearLayout.LayoutParams(0,-2,1));}
    private void space(LinearLayout p,int px){p.addView(new View(this),dp(px),dp(px));}
    private Button button(String text,boolean main,View.OnClickListener fn) {
        Button b=new Button(this);b.setText(text);b.setTextSize(14);b.setAllCaps(false);
        b.setTypeface(Typeface.DEFAULT_BOLD);b.setBackground(surface(main?MINT:0xff233b4c));
        b.setTextColor(main?BG:TEXT);b.setMinHeight(dp(48));b.setPadding(dp(10),dp(9),dp(10),dp(9));
        b.setOnClickListener(fn);return b;
    }
    private void explain(String text){new AlertDialog.Builder(this).setTitle("CarBridge").setMessage(text).setPositiveButton("OK",null).show();}
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        FlowStore.attach(this);
        boolean wide=getResources().getConfiguration().screenWidthDp>=640;
        LinearLayout root=box(false);root.setPadding(dp(16),dp(10),dp(16),dp(10));
        LinearLayout head=box(true);
        fill(head,label("CarBridge",24,TEXT,true));head.addView(runState=label("",13,MINT,true));
        space(head,12);head.addView(button("Access",false,v->access()));
        space(head,8);head.addView(button("API",false,v->api()));root.addView(head);space(root,12);
        LinearLayout content=box(wide);
        root.addView(content,new LinearLayout.LayoutParams(-1,0,1));
        controls=box(false);controls.setGravity(Gravity.TOP);controls.setBackground(surface(PANEL));
        controls.setPadding(dp(14),dp(14),dp(14),dp(14));
        ScrollView scroll=new ScrollView(this);scroll.addView(controls);
        if(wide)content.addView(scroll,new LinearLayout.LayoutParams(dp(268),-1));
        else content.addView(scroll,new LinearLayout.LayoutParams(-1,Math.min(dp(280),getResources().getDisplayMetrics().heightPixels*40/100)));
        controls.addView(label("VEHICLE",12,MINT,true));space(controls,6);
        controls.addView(vehicle=label("",16,TEXT,true));
        controls.addView(vehicleNote=label("",13,0xffedc490,false));space(controls,8);
        controls.addView(button("Choose vehicle & listen",true,v->vehicleMenu()),-1,-2);space(controls,8);
        controls.addView(button("Camry 2013 · box codes",false,v->camryReport()),-1,-2);space(controls,8);
        controls.addView(reception=label("",14,MINT,true));space(controls,8);
        controls.addView(button("Hybrid flow",false,v->hybridFlow()),-1,-2);space(controls,8);
        controls.addView(button("Fuel",false,v->fuel()),-1,-2);space(controls,8);
        controls.addView(button("Compare a switch",false,v->compare()),-1,-2);space(controls,8);
        space(controls,4);
        controls.addView(label("SOURCES",12,MINT,true));space(controls,10);
        controls.addView(jan=label("",14,TEXT,false));space(controls,6);
        controls.addView(unit=label("",14,TEXT,false));space(controls,6);
        controls.addView(obd=label("",14,TEXT,false));space(controls,14);
        Switch startup=new Switch(this);
        startup.setText("Start reader on boot");startup.setTextColor(TEXT);startup.setMinHeight(dp(48));
        startup.setChecked(Startup.enabled(this));
        startup.setOnCheckedChangeListener((v,on)->{
            Startup.options(this).edit().putBoolean("listen",on).remove("blocked").apply();
            if(on&&!Reader.running)start(null);
        });
        controls.addView(startup,-1,-2);
        controls.addView(label("Listens to the built-in head unit after an Android restart. Stop all ends this session. Turn the switch off to disable future starts.",12,SUB,false));
        if(Startup.options(this).getBoolean("blocked",false))controls.addView(label("Android blocked startup. Tap Auto to start the reader.",13,0xffedc490,false));
        space(controls,8);
        controls.addView(button("Auto - head unit",false,v->start(null)), -1,-2);space(controls,8);
        controls.addView(button("MCU only",false,v->startMode("MCU",null,null)),-1,-2);space(controls,8);
        controls.addView(button("USB box input",false,v->pickUsb()),-1,-2);space(controls,8);
        LinearLayout choices=box(true);
        fill(choices,button("+ Bluetooth",false,v->bluetooth()));space(choices,6);
        fill(choices,button("+ Wi-Fi",false,v->wifi()));controls.addView(choices);space(controls,8);
        controls.addView(stop=button("Stop all",false,v->{stopService(new Intent(this,Reader.class));refresh();}),-1,-2);
        space(controls,10);
        controls.addView(label("Stop before switching inputs. Auto checks local interfaces. Bluetooth and Wi-Fi add an ELM327. Vehicle selection leaves the factory configuration unchanged.",13,SUB,false));
        space(content,12);
        LinearLayout panel=box(false);
        if(wide)content.addView(panel,new LinearLayout.LayoutParams(0,-1,1));
        else content.addView(panel,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout toolbar=box(true);
        fill(toolbar,count=label("Readings",18,TEXT,true));
        search=new EditText(this);search.setHint("Filter sensors");search.setSingleLine();search.setTextSize(14);
        fill(toolbar,search);panel.addView(toolbar);space(panel,4);
        list=new ListView(this);list.setDividerHeight(1);
        empty=label("",16,SUB,false); empty.setGravity(Gravity.CENTER);empty.setPadding(dp(12),0,dp(12),0);
        panel.addView(empty,new LinearLayout.LayoutParams(-1,0,1));
        panel.addView(list,new LinearLayout.LayoutParams(-1,0,1));list.setEmptyView(empty);
        list.setAdapter(new BaseAdapter(){
            public int getCount(){return rows.size();}
            public Object getItem(int i){return rows.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int i,View recycled,ViewGroup parent){
                LinearLayout row=(LinearLayout)recycled;
                if(row==null){
                    row=box(true);row.setPadding(dp(8),dp(10),dp(8),dp(10));
                    LinearLayout left=box(false);left.addView(label("",15,TEXT,true));left.addView(label("",12,SUB,false));
                    fill(row,left);space(row,6);TextView val=label("",17,MINT,true);val.setMaxWidth(dp(142));val.setMaxLines(2);
                    val.setEllipsize(TextUtils.TruncateAt.END);row.addView(val);
                }
                String[] r=rows.get(i); LinearLayout left=(LinearLayout)row.getChildAt(0);
                ((TextView)left.getChildAt(0)).setText(r[1].replace('_',' ').replace("."," · "));
                ((TextView)left.getChildAt(1)).setText(r[0].toUpperCase(Locale.US)+"  •  "+r[6]+"  •  "+Long.parseLong(r[5])/1000+"s ago");
                TextView val=(TextView)row.getChildAt(2);
                val.setTextColor("ok".equals(r[6])?MINT:"vendor".equals(r[6])?TEXT:0xffedc490);
                val.setText(r[2]==null?"—":r[2]+("vendor".equals(r[3])||"boolean".equals(r[3])?"":" "+r[3]));
                return row;
            }
        });
        list.setOnItemClickListener((p,v,i,id)->{
            String[] r=rows.get(i);StringBuilder b=new StringBuilder();
            for(int j=0;j<r.length;j++) if(r[j]!=null)b.append(Sensors.COLUMNS[j]+"   "+r[j]+"\n");
            explain(b.toString());
        });
        setContentView(root);head.setFocusableInTouchMode(true);head.requestFocus();
    }
    private TextView camryReadings;
    private void camryReport(){
        LinearLayout panel=box(false);panel.setGravity(Gravity.TOP);
        panel.setBackgroundColor(BG);panel.setPadding(dp(18),dp(12),dp(18),dp(18));
        ScrollView scroll=new ScrollView(this);scroll.addView(panel);
        TextView identity=label("Checking profile codes…",15,TEXT,false);
        panel.addView(label("HEAD UNIT SETTINGS",13,MINT,true));space(panel,4);
        panel.addView(identity);space(panel,12);
        panel.addView(label("RECEIVED MESSAGES",13,MINT,true));space(panel,4);
        TextView live=label("",15,TEXT,false);camryReadings=live;panel.addView(live);
        space(panel,8);
        panel.addView(label("Compare with the car while parked. Vendor values need confirmation. No reported event means unknown.",13,0xffedc490,false));
        space(panel,16);
        panel.addView(label("2013 US CAMRY HYBRID",13,MINT,true));space(panel,4);
        panel.addView(label(CamryCodes.REFERENCES,15,SUB,false));
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Camry 2013 · box codes").setView(scroll)
            .setPositiveButton("Close",null).setNeutralButton("Rescan",null).create();
        dialog.setOnDismissListener(d->{if(camryReadings==live)camryReadings=null;});
        dialog.show();
        Button rescan=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        rescan.setOnClickListener(v->{
            rescan.setEnabled(false);identity.setText("Reading available settings…");
            Context app=getApplicationContext();
            new Thread(()->{
                String result;
                try{
                    CarList catalog=CarListSource.load(app);
                    StringBuilder settings=new StringBuilder();
                    for(HeadUnit.Finding f:HeadUnit.probe(app))settings.append(f).append('\n');
                    String source=catalog.isEmpty()?"Factory catalog unavailable":CarListSource.origin()+" · "+catalog.cars+" entries";
                    result=source+"\n"+CamryCodes.report(catalog,settings.toString());
                }catch(RuntimeException e){result="Profile lookup unavailable on this head unit.";}
                String text=result;
                timer.post(()->{if(camryReadings==live&&!isDestroyed()){
                    identity.setText(text);rescan.setEnabled(true);
                }});
            },"CamryProfile").start();
        });
        rescan.performClick();refresh();
    }

    private void refresh(){
        boolean active=Reader.running;
        runState.setText(active?Reader.mode:"IDLE");runState.setTextColor(active?MINT:SUB);
        stop.setEnabled(active);stop.setAlpha(active?1f:.5f);
        Car.Profile car=Garage.load(this);
        String origin=Car.CONFIRMED.equals(car.origin)?"Confirmed":Car.CHOSEN.equals(car.origin)?"Chosen by you":
            Car.DETECTED.equals(car.origin)?"Detected · tap Choose vehicle to confirm":"";
        vehicle.setText(car.known()?car.title()+(car.powertrain.isEmpty()?"":" · "+car.powertrain):"Not selected");
        int others=Garage.saved(this).size()-(car.known()?1:0);
        if(others>0&&Garage.note(this).isEmpty()&&!Car.DETECTED.equals(car.origin))
            origin=origin+"  ·  "+others+" more saved";
        String note=Garage.note(this);
        String box=Garage.canbox(this);
        vehicleNote.setText((note.isEmpty()?origin:note)+(box.isEmpty()?"":"\nSaved reference: "+box));
        vehicleNote.setTextColor(note.isEmpty()&&!Car.DETECTED.equals(car.origin)?SUB:0xffedc490);
        jan.setText("JanCar   /   "+Sensors.status("jancar"));
        unit.setText("Speed: "+state("speed")+"\nHead unit   /   ICar: "+state("icar")+"\nFYT CAN box: "+state("fyt")+"\nHCN Car Info: "+state("hcn")+"\nCAN log: "+state("canlog")+"\nCar info: "+state("twinfo")+"\nMCU: "+state("mcu")+"\nCar Info app: "+state("carinfo"));obd.setText("OBD-II   /   "+Sensors.status("obd"));
        String filter=search.getText().toString().trim().toLowerCase(Locale.US).replace(' ','_');
        if("USB".equals(Reader.mode))unit.setText("USB box / "+state("box"));
        if("MCU".equals(Reader.mode))unit.setText("MCU / "+state("mcu"));
        boolean direct="MCU".equals(Reader.mode)||"USB".equals(Reader.mode);
        jan.setVisibility(direct?View.GONE:View.VISIBLE);
        obd.setVisibility(direct?View.GONE:View.VISIBLE);
        Set<String> sources=new TreeSet<>();
        int recent=0;
        StringBuilder report=camryReadings==null?null:new StringBuilder();
        boolean energy=false;
        rows.clear();
        try(Cursor c=Sensors.snapshot()){
            while(c.moveToNext()){
                if(c.getString(1).equals("_status"))continue;
                String[] row=new String[c.getColumnCount()];
                for(int i=0;i<row.length;i++)row[i]=c.getString(i);
                if(report!=null){
                    String key=row[0]+"/"+row[1];
                    String line=CamryCodes.describe(key,row[2],c.getLong(5),row[6]);
                    if(!line.isEmpty()){
                        if(key.equals("car/energy_flow"))energy=true;
                        if(key.startsWith("icar/energy."))report.insert(0,line+"\n");
                        else if(report.length()<3500)report.append(line).append('\n');
                    }
                }
                if(row[2]!=null&&!"vehicle".equals(row[0])&&!"car".equals(row[0])&&!"carinfo".equals(row[0])
                    &&!("hcn".equals(row[0])&&CamryCodes.hcnDiagnostic(row[1]))
                    &&("ok".equals(row[6])||"vendor".equals(row[6]))&&Long.parseLong(row[5])<=10000){
                    recent++;sources.add(row[0]);
                }
                if((row[0]+"."+row[1]+" "+row[7]).toLowerCase(Locale.US).contains(filter))rows.add(row);
            }
        }
        count.setText("Readings  "+rows.size());
        if(report!=null){
            if(!energy)report.insert(0,"Hybrid flow · no reading yet (see Hybrid flow)\n");
            camryReadings.setText(!active?"Reader idle. Choose 2013 Toyota Camry Hybrid to start Auto.":
                Reader.mode+"  /  "+(recent==0?"no recent rows":recent+" input rows in 10 s")+"\n"+report);
        }
        reception.setText(!active?"Select a car or start a source":recent==0?"No new input in 10 s":
            recent+" recent input rows / "+String.join(", ",sources)+" (10 s)");
        empty.setText(!filter.isEmpty()?"No matching sensors":active?"Waiting for vehicle data.\nCheck source status above or beside this panel.":"Start a source to view readings.\nTap any reading for its API fields.");
        ((BaseAdapter)list.getAdapter()).notifyDataSetChanged();
    }
    private final Runnable update=new Runnable(){public void run(){refresh();timer.postDelayed(this,800);}};
    protected void onResume(){
        super.onResume();update.run();scan();
        if(!getPreferences(0).getBoolean("askedAll",false)){getPreferences(0).edit().putBoolean("askedAll",true).apply();Perms.ask(this);}
        // Speed without OBD needs the unit's own satellite position (added in 1.18): ask once more if it is missing.
        else if(!getPreferences(0).getBoolean("askedLocation",false)&&checkSelfPermission("android.permission.ACCESS_FINE_LOCATION")!=android.content.pm.PackageManager.PERMISSION_GRANTED){
            getPreferences(0).edit().putBoolean("askedLocation",true).apply();Perms.ask(this);
        }
    }
    /** Grant everything this app can use: runtime permissions, then Android's page for anything refused before. */
    private void access(){
        java.util.List<String> m=Perms.missing(this);
        if(m.isEmpty()){Toast.makeText(this,"All permissions are granted",Toast.LENGTH_SHORT).show();return;}
        StringBuilder names=new StringBuilder();
        for(String p:m)names.append("\n• ").append(p.substring(p.lastIndexOf('.')+1).replace('_',' ').toLowerCase(java.util.Locale.US));
        new AlertDialog.Builder(this).setTitle("Permissions").setMessage("Not granted yet:"+names)
            .setPositiveButton("Grant",(d,i)->Perms.ask(this)).setNeutralButton("App settings",(d,i)->Perms.details(this))
            .setNegativeButton("Close",null).show();
    }
    private void scan(){
        Context app=getApplicationContext();
        new Thread(()->Garage.detect(app),"CarBridgeScan").start();
    }
    private void choose(Car.Profile p,CarList.Node node){
        if(!p.known()){explain("Enter a make or model.");return;}
        if(node!=null)Garage.canbox(this,CarListSource.load(this).path(node),node.value);
        else if(!Car.same(p,Garage.load(this)))Garage.canbox(this,null,-1);
        Garage.choose(this,p);
        start(null);
    }
    private void searchCars(){
        CarList list=CarListSource.load(this);
        if(list.isEmpty()){vehicleForm(Car.NONE);return;}
        EditText input=new EditText(this);input.setHint("Toyota Camry");input.setSingleLine();
        new AlertDialog.Builder(this).setTitle("Search factory list").setView(input)
            .setPositiveButton("Search",(d,w)->{
                String q=input.getText().toString().trim();
                if(q.isEmpty())return;
                List<CarList.Node> matches=list.matching(q);
                if(matches.isEmpty()){vehicleForm(Car.NONE);return;}
                canboxChoose(matches,"Matching vehicles");
            }).setNegativeButton("Cancel",null).show();
    }
    /** Which way gives the hybrid flow, what each way last said, and the learned box rule. */
    private void hybridFlow(){
        long now=android.os.SystemClock.elapsedRealtime();
        String rule=FlowLearner.rule();
        String msg=FlowRouter.report(now)+"\nNow: "+String.valueOf(Sensors.status(FlowRouter.SRC))+
            "\nCar Info screen reading: "+(CarInfoScreen.on?"on":"off")+
            "\nArrow colour reading: "+(ScreenColors.ready()?"on ("+ScreenColors.state+")":"off")+
            "\nLearned box rule: "+(rule==null?"none yet":rule)+
            "\n\nWhy colours: Car Info keeps its engine and motor arrows on screen all the time and only paints them grey, red "+
            "or green, so CarBridge must look at their colour. It only looks while Car Info's energy screen is open."+
            "\n\nHow to teach it: turn on screen reading, allow colour reading, open Car Info's energy screen and drive a few "+
            "minutes so the car changes between electric, engine and charging. CarBridge saves the first way that shows two "+
            "different states and then learns the box messages, so later it works with Car Info closed.";
        String action=!CarInfoScreen.on?"Turn on screen reading":!ScreenColors.ready()?"Allow colour reading":"Stop colour reading";
        new AlertDialog.Builder(this).setTitle("Hybrid flow").setMessage(msg)
            .setPositiveButton(action,(d,w)->{
                if(!CarInfoScreen.on){
                    try{startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));}
                    catch(RuntimeException e){explain("Open Android Settings › Accessibility › CarBridge.");}
                }else if(!ScreenColors.ready()){
                    explain("Android will ask to let CarBridge capture the screen. Tick \"Don't show again\" if it is offered, then Start now. "+
                        "CarBridge only counts the colours of Car Info's energy arrows while that screen is open; nothing is saved or sent.");
                    ScreenColors.ask(this);
                }else{ScreenColors.stop(this);refresh();}
            })
            .setNeutralButton("Forget saved way",(d,w)->{FlowRouter.forget();FlowLearner.forget();refresh();})
            .setNegativeButton("Close",null).show();
    }
    /** Fuel range and average: which way gives them and the learned box fields. */
    private void fuel(){
        String msg=FuelRouter.report(android.os.SystemClock.elapsedRealtime())+"\nNow: "+String.valueOf(Sensors.status(FuelRouter.SRC))+
            "\nCar Info screen reading: "+(CarInfoScreen.on?"on":"off")+
            "\n\nHow to teach it: turn on screen reading, open Car Info's trip screen (Cruising Range / Average) and drive until the range has "+
            "changed a few times. CarBridge then finds the same numbers in the CAN box messages and reads them with Car Info closed.";
        new AlertDialog.Builder(this).setTitle("Fuel").setMessage(msg)
            .setPositiveButton("Screen reading",(d,w)->{
                try{startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));}
                catch(RuntimeException e){explain("Open Android Settings › Accessibility › CarBridge.");}
            })
            .setNeutralButton("Forget saved way",(d,w)->{FuelRouter.forget();refresh();})
            .setNegativeButton("Close",null).show();
    }
    private void compare(){
        SignalTrial trial=Reader.trial;
        if(trial==null){explain("Start Auto, MCU only or USB first. Compare while parked.");return;}
        int step=trial.stage();
        String[] instructions={"Set a switch OFF. If needed, turn it on then off to generate a fresh event.",
            "Turn only that switch ON.","Return the same switch to OFF."};
        String msg=step==3?trial.result:"Parked only. Try the cabin light switch or a door.\n\n"+
            instructions[step]+"\n\nCapture within 10 seconds. Only new MCU or USB inputs count.";
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(step==3?"Comparison":"Step "+(step+1)+" / 3")
            .setMessage(msg).setNegativeButton("Close",null).setNeutralButton("Reset",(d,w)->trial.reset());
        if(step<3)dialog.setPositiveButton("Capture",(d,w)->{
            if(Reader.trial!=trial)return;
            if(!trial.mark(SystemClock.elapsedRealtime()))Toast.makeText(this,"No fresh frames. Repeat this step.",Toast.LENGTH_SHORT).show();
            compare();
        });
        dialog.show();
    }
    private void pickUsb(){
        if(Reader.running){explain("Use Stop all first.");return;}
        UsbManager manager=getSystemService(UsbManager.class);
        List<UsbDevice> choices=new ArrayList<>();
        List<String> labels=new ArrayList<>();
        try{
            if(manager!=null)for(UsbDevice d:manager.getDeviceList().values()){
                if(BoxUsb.port(d)==null)continue;
                choices.add(d);labels.add(String.format(Locale.US,"USB %04X:%04X / device %d",d.getVendorId(),d.getProductId(),d.getDeviceId()));
            }
        }catch(RuntimeException e){explain("USB host access unavailable.");return;}
        if(choices.isEmpty()){explain("No dedicated CDC input detected. For a built-in CAN box, use Auto or MCU only.");return;}
        new AlertDialog.Builder(this).setTitle("Dedicated receive-only adapter").setItems(labels.toArray(new String[0]),(d,i)->{
            UsbDevice device=choices.get(i);
            new AlertDialog.Builder(this).setTitle(labels.get(i))
                .setMessage("Use only a preconfigured, isolated receiver streaming box data. Do not select a phone or modem. Approved CarBridge clients can see raw payloads. If Android asks for USB permission, allow and select this input again.")
                .setPositiveButton("Continue",(a,w)->{
                    try{
                        if(manager.hasPermission(device)){startMode("USB",null,device);return;}
                        Intent notify=new Intent(getPackageName()+".USB_GRANTED").setPackage(getPackageName());
                        manager.requestPermission(device,PendingIntent.getBroadcast(this,device.getDeviceId(),notify,
                            PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_ONE_SHOT));
                    }catch(RuntimeException e){explain("USB permission unavailable.");}
                }).setNegativeButton("Cancel",null).show();
        }).setNegativeButton("Cancel",null).show();
    }
    private void vehicleMenu(){
        if(Reader.running){explain("Stop the reader before changing cars so readings stay separate.");return;}
        Car.Profile car=Garage.load(this);
        List<String> items=new ArrayList<>();List<Runnable> acts=new ArrayList<>();
        if(car.known()){items.add("Listen - "+car.title());acts.add(()->start(null));}
        if(Car.DETECTED.equals(car.origin)&&car.known()){
            items.add("Confirm: "+car.title());acts.add(()->choose(car.as(Car.CONFIRMED),null));
            items.add("Edit the detected car…");acts.add(()->vehicleForm(car));
        }
        List<Car.Saved> saved=Garage.saved(this);
        for(Car.Saved s:saved){
            if(Car.same(s.profile,car))continue;
            items.add("Switch to: "+s.profile.title()+(s.profile.powertrain.isEmpty()?"":" · "+s.profile.powertrain));
            acts.add(()->choose(s.profile,null));
        }
        for(Car.Profile p:Car.PRESETS){
            boolean listed=false;for(Car.Saved s:saved)if(Car.same(s.profile,p))listed=true;
            if(listed||Car.same(car,p))continue;
            items.add(p.title());acts.add(()->choose(p,null));
        }
        items.add("Search by make or model");acts.add(this::searchCars);
        Intent factory=getPackageManager().getLaunchIntentForPackage(UnitFrames.AUTOCAN);
        if(factory!=null){items.add("Open factory Car Info");acts.add(()->{
            try{startActivity(factory);}catch(RuntimeException e){explain("Car Info is unavailable.");}
        });}
        items.add("Toyota Camry entries in the CAN box list…");acts.add(()->canboxCars("Camry entries","camry"));
        items.add("Choose from the CAN box list (all cars)…");acts.add(this::canboxMakers);
        items.add("Enter another car…");acts.add(()->vehicleForm(Car.NONE));
        if(car.known()){items.add("Edit this car");acts.add(()->vehicleForm(car));}
        items.add("Scan the head unit again");acts.add(()->{scan();Toast.makeText(this,"Scanning the head unit settings",Toast.LENGTH_SHORT).show();});
        items.add("What the head unit reports");acts.add(()->{
            String hu=Garage.headUnit(this);
            explain(hu.isEmpty()?"No car or decoder setting was found in the head unit settings. Choose the car yourself.":
                "Car and decoder settings found on this head unit (read only):\n\n"+hu);
        });
        if(!saved.isEmpty()){items.add("Forget a saved vehicle…");acts.add(this::forgetMenu);}
        if(car.known()){items.add("Clear the selection");acts.add(()->{Garage.choose(this,Car.NONE);Garage.canbox(this,null,-1);});}
        new AlertDialog.Builder(this).setTitle("Vehicle").setItems(items.toArray(new String[0]),(d,i)->{acts.get(i).run();refresh();})
            .setNegativeButton("Cancel",null).show();
    }
    /** The CAN box list from the installed Car Info app, or an explanation when it is not on this head unit. */
    private CarList canboxList(){
        CarList l=CarListSource.load(this);
        if(l.isEmpty())explain("The CAN box car list was not found. It is read from the Car Info app (com.hcn.autocan) on the head unit. Enter the car yourself instead.");
        return l.isEmpty()?null:l;
    }
    private void canboxMakers(){
        CarList l=canboxList();if(l==null)return;
        List<CarList.Node> makers=new ArrayList<>();
        for(CarList.Node n:l.companies)if(!n.children.isEmpty())makers.add(n);
        pick("CAN box maker",makers,n->canboxLevel(n));
    }
    private void canboxLevel(CarList.Node parent){
        if(parent.children.isEmpty())return;
        if(parent.children.get(0).isCar()){canboxChoose(parent.children,parent.name);return;}
        pick(parent.name,parent.children,this::canboxLevel);
    }
    private void canboxCars(String title,String regex){
        CarList l=canboxList();if(l==null)return;
        canboxChoose(l.search(regex),title);
    }
    private void canboxChoose(List<CarList.Node> cars,String title){
        CarList l=CarListSource.load(this);
        String[] names=new String[cars.size()];
        for(int i=0;i<names.length;i++){
            CarList.Node c=cars.get(i);
            names[i]=(c.value<0?"":c.value+"  ·  ")+l.path(c);
        }
        new AlertDialog.Builder(this).setTitle(title).setItems(names,(d,i)->{
            CarList.Node c=cars.get(i);

            // Open the form so the exact year and powertrain can be set, for example 2013 and Hybrid.
            vehicleForm(l.profile(c,Car.CHOSEN),c);
        }).setNegativeButton("Back",null).show();
    }
    private void pick(String title,List<CarList.Node> nodes,java.util.function.Consumer<CarList.Node> next){
        String[] names=new String[nodes.size()];
        for(int i=0;i<names.length;i++)names[i]=nodes.get(i).name;
        new AlertDialog.Builder(this).setTitle(title).setItems(names,(d,i)->next.accept(nodes.get(i))).setNegativeButton("Back",null).show();
    }
    private void forgetMenu(){
        List<Car.Saved> saved=Garage.saved(this);
        String[] names=new String[saved.size()];
        for(int i=0;i<names.length;i++)names[i]=saved.get(i).profile.title();
        new AlertDialog.Builder(this).setTitle("Forget which vehicle?").setItems(names,(d,i)->{
            Garage.forget(this,saved.get(i).profile);refresh();
        }).setNegativeButton("Cancel",null).show();
    }
    private void vehicleForm(Car.Profile start){vehicleForm(start,null);}
    private void vehicleForm(Car.Profile start,CarList.Node selection){
        LinearLayout f=box(false);f.setPadding(dp(20),dp(8),dp(20),0);
        EditText make=new EditText(this),model=new EditText(this),year=new EditText(this);
        make.setHint("Make, for example Toyota");make.setText(start.make);make.setSingleLine();
        model.setHint("Model, for example Camry Hybrid");model.setText(start.model);model.setSingleLine();
        year.setHint("Model year");year.setInputType(InputType.TYPE_CLASS_NUMBER);year.setSingleLine();
        if(start.year>0)year.setText(String.valueOf(start.year));
        Spinner power=new Spinner(this);
        List<String> options=new ArrayList<>(Arrays.asList(Car.POWERTRAINS));options.add(0,"Unspecified");
        power.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,options));
        int at=options.indexOf(start.powertrain);if(at>=0)power.setSelection(at);
        f.addView(make);f.addView(model);f.addView(year);f.addView(power);
        ScrollView scroll=new ScrollView(this);scroll.addView(f);
        new AlertDialog.Builder(this).setTitle("Your vehicle").setView(scroll).setPositiveButton("Save & listen",(d,w)->{
            int y=0;try{y=Integer.parseInt(year.getText().toString().trim());}catch(NumberFormatException none){}
            if(y<1980||y>2040)y=0;
            choose(new Car.Profile(make.getText().toString(),model.getText().toString(),y,
                power.getSelectedItemPosition()==0?"":(String)power.getSelectedItem(),Car.CHOSEN),selection);
            refresh();
        }).setNegativeButton("Cancel",null).show();
    }
    protected void onPause(){timer.removeCallbacks(update);super.onPause();}
    private void start(String adapter){startMode("Auto",adapter,null);}
    private void startMode(String mode,String adapter,UsbDevice device){
        if(Reader.running&&(!"Auto".equals(mode)||!mode.equals(Reader.mode))){
            explain("Use Stop all before switching inputs.");return;
        }
        Intent i=new Intent(this,Reader.class);
        i.putExtra("mode",mode);
        if(device!=null)i.putExtra("device",device.getDeviceName()).putExtra("id",device.getDeviceId())
            .putExtra("vid",device.getVendorId()).putExtra("pid",device.getProductId());
        if(adapter!=null)i.putExtra("adapter",adapter);
        try{startForegroundService(i);Startup.options(this).edit().remove("blocked").apply();}catch(RuntimeException e){explain("Android could not start the vehicle reader.");return;}
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=0
            && !getPreferences(0).getBoolean("asked",false)){
            getPreferences(0).edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},8);
        }
    }
    public void onRequestPermissionsResult(int req,String[] p,int[] result){
        super.onRequestPermissionsResult(req,p,result);
        if(req==7){
            if(result.length>0 && result[0]==PackageManager.PERMISSION_GRANTED)bluetooth();
            else explain("Nearby devices permission is needed to connect to paired Bluetooth adapters.");
        }
    }
    private void bluetooth(){
        if(Build.VERSION.SDK_INT>=31 && checkSelfPermission("android.permission.BLUETOOTH_CONNECT")!=0){
            requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"},7);return;
        }
        try {
            BluetoothManager bm=getSystemService(BluetoothManager.class);
            BluetoothAdapter a=bm==null?null:bm.getAdapter();
            if(a==null || !a.isEnabled()){explain("Enable Android Bluetooth. If the head unit uses its own Bluetooth system, try a Wi-Fi adapter.");return;}
            List<BluetoothDevice> devices=new ArrayList<>(a.getBondedDevices());
            if(devices.isEmpty()){explain("Pair a Bluetooth Classic ELM327 adapter in Android settings first.");return;}
            String[] names=new String[devices.size()];
            for(int j=0;j<names.length;j++)names[j]=devices.get(j).getName()+"  "+devices.get(j).getAddress();
            new AlertDialog.Builder(this).setTitle("Select your OBD-II adapter").setItems(names,(d,j)->start(devices.get(j).getAddress())).show();
        }catch(RuntimeException e){explain("Bluetooth is unavailable on this unit.");}
    }
    private void wifi(){
        EditText address=new EditText(this);address.setSingleLine();address.setText(getPreferences(0).getString("wifi","192.168.0.10:35000"));
        new AlertDialog.Builder(this).setTitle("ELM327 Wi-Fi adapter").setMessage("Enter the adapter’s private IPv4 address and TCP port.").setView(address)
            .setPositiveButton("Connect",(d,w)->{
                String text=address.getText().toString().trim();
                if(!ObdLink.local(text)){explain("Use a private address such as 192.168.0.10:35000");return;}
                getPreferences(0).edit().putString("wifi",text).apply();start(text);
            }).setNegativeButton("Cancel",null).show();
    }
    private void api(){
        new AlertDialog.Builder(this).setTitle("Local Android API")
            .setMessage(Sensors.URI+"\n\nApps on this device can request read access. Approve only apps you trust. The reader can stay active while you use other apps. Stop all clears the current readings.\n\nVendor values use the JanCar format. Stale values are last known readings.")
            .setPositiveButton("Close",null).setNeutralButton("Revoke all access",(d,w)->{
                revokeUriPermission(Sensors.URI,Intent.FLAG_GRANT_READ_URI_PERMISSION);
                Toast.makeText(this,"Access revoked",Toast.LENGTH_SHORT).show();
            }).show();
    }
    private static String state(String source){String s=Sensors.status(source);return s==null?"Stopped":s;}
}
