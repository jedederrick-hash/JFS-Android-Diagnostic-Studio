package com.jedfieldsystems.androidstudio;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.*;
import android.hardware.usb.*;
import android.media.*;
import android.opengl.*;
import android.os.*;
import android.util.DisplayMetrics;
import android.view.*;
import android.widget.*;
import android.net.Uri;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

public class MainActivity extends Activity implements SensorEventListener {
    private static final int BG=0xff0b1220, PANEL=0xff142237, BORDER=0xff283b51,
        TEAL=0xff42e3c0, TEXT=0xffe8f1fb, MUTED=0xff9bb1c8, AMBER=0xfff4bf65;
    private static final int IMPORT=41, EXPORT=42, EXPORT_HEALTH=43, IMPORT_GRAPH=44, EXPORT_GRAPH=45, EXPORT_HEALTH_CSV=46, EXPORT_SERVICE_TXT=47, EXPORT_SERVICE_CSV=48, MAX_SAMPLES=3600;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private final Map<Integer,Reading> readings=new HashMap<>();
    private final Map<Integer,Sensor> sensors=new LinkedHashMap<>();
    private final TreeMap<Integer,long[]> previousCpu=new TreeMap<>();
    private final TreeMap<Integer,Double> cpuLoad=new TreeMap<>();
    private final List<Integer> coreIds=new ArrayList<>();
    private final Map<Integer,Double> clocks=new TreeMap<>();
    private SensorManager sm;
    private BatteryManager bm;
    private ActivityManager am;
    private PowerManager pm;
    private UsbManager usb;
    private LinearLayout root, page, nav;
    private ScrollView pageScroll;
    private HorizontalScrollView navScroll;
    private TouchGrid activeTouchGrid;
    private float swipeX, swipeY;
    private boolean swipeArmed, swipeCaptured;
    private int swipeTarget=-1;
    private static final int OVERVIEW=0, INSTRUMENTS=1, HARDWARE=2, TEST_LAB=3, RECORDER=4, ADB=5, HEALTH=6, SETTINGS=7, GRAPHS=8, SERVICE=9;
    private static final long RECORD_POLL_MS=1000;
    private static final int[] SYSTEM_INTERVAL={500,1000,2000}, DISPLAY_INTERVAL={50,200,500}, CHART_INTERVAL={250,500,1000};
    private static final int[] SENSOR_DELAY={SensorManager.SENSOR_DELAY_GAME,SensorManager.SENSOR_DELAY_UI,SensorManager.SENSOR_DELAY_NORMAL};
    private static final String[] PROFILES={"Performance", "Balanced", "Battery saver"};
    private SharedPreferences preferences;
    private int profile=0;
    private boolean usUnits=false, accelerationG=false;
    private final Map<Integer,Boolean> sensorRegistered=new HashMap<>();
    private String healthReport="", healthCsv="", pendingHealthExport="";
    private GraphWorkbench workbench;
    private BatteryTelemetry.Mode currentMode=BatteryTelemetry.Mode.ANDROID_UA;
    private TextView serviceElectrical,serviceChecks,serviceVendor;
    private String vendorUtc="", pendingServiceExport="";
    private final Map<String,String> vendorValues=new LinkedHashMap<>();
    private boolean vendorLoading=false;
    private static final String BAT_PATH="/sys/class/power_supply/battery/";
    private static final String[] VENDOR_FIELDS={"current_now","current_avg","batt_current_ua_now","batt_current_ua_avg","battery_cycle","fg_cycle","fg_asoc","fg_fullcapnom","fg_full_voltage","usb_temp","chg_temp","batt_temp"};
    private static final String[] SERVICE_ITEMS={"Display","Touchscreen","Audio output","Vibration","Motion / environment sensors","USB / charging","Rear camera","Front camera","Microphone","Fingerprint","Wi-Fi / Bluetooth"};
    private static final String[] SERVICE_GUIDES={"Inspect solid colors in Test lab.","Trace the grid in Test lab.","Test at low volume; confirm the current media route.","Use the brief vibration button in Test lab.","Observe readings in Instruments; this does not calibrate sensors.","Inspect connector and observe charging/USB inventory; no electrical load test.","Use your camera app and inspect a photo.","Use your camera app and inspect a photo.","Use your own voice recorder app and listen to the recording.","Verify using your normal enrolled-fingerprint unlock; not a security bypass.","Verify normal connection/operation in Android settings."};
    private static final String[] SERVICE_RESULTS={"NOT TESTED","PASS","ATTENTION","UNAVAILABLE"};
    private int[] manualResults=new int[SERVICE_ITEMS.length];

    private boolean graphLoading=false;
    private TextView healthText, dashSummary, dashHealth, dashStorage;
    private ProgressBar batteryBar, ramBar, storageBar;
    private double pressureRef=Double.NaN;
    private TextView status, dashBattery, dashMemory, dashCpu, dashThermal, instrumentText, recorderText, gpuText;
    private Trend trend;
    private Gauge gauge;
    private int tab=0, selectedMetric=0;
    private boolean foreground=false, recording=false;
    private String imported="", recordNote="Ready to record", sessionName="";
    private volatile String gpu="Not yet queried";
    private File selectedSession;
    private StringBuilder csv;
    private int sampleCount=0;
    private long startElapsed;
    private Snapshot snap=new Snapshot();
    private ToneGenerator tone;
    private final String[] tabs={"Overview","Instruments","Hardware","Test lab","Recorder","ADB","Health","Settings","Graphs","Service"};
    private final String[] metrics={"Acceleration X (m/s²)","Acceleration Y (m/s²)","Acceleration Z (m/s²)","Inclination (°)","Gyroscope X (rad/s)","Magnetic field (µT)","Pressure (hPa)","Light (lux)","Proximity (cm)","Battery voltage (V)","Battery temperature (°C)","Battery current (mA)","Total acceleration (g)","Linear acceleration (g)","Relative altitude (m)"};
    private final int[] supportedTypes={Sensor.TYPE_ACCELEROMETER,Sensor.TYPE_GYROSCOPE,Sensor.TYPE_MAGNETIC_FIELD,Sensor.TYPE_LIGHT,Sensor.TYPE_PRESSURE,Sensor.TYPE_PROXIMITY,Sensor.TYPE_ROTATION_VECTOR,Sensor.TYPE_GRAVITY,Sensor.TYPE_LINEAR_ACCELERATION};
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(!foreground) return;
            snap=collect();
            refresh();
            timer.postDelayed(this,recording?Math.min(SYSTEM_INTERVAL[profile],RECORD_POLL_MS):SYSTEM_INTERVAL[profile]);
        }
    };
    private final Runnable instrumentTick=new Runnable(){
        @Override public void run(){
            if(!foreground)return;
            if(tab==INSTRUMENTS)refreshInstruments();
            if(tab==GRAPHS&&workbench!=null)workbench.updatePlayback(SystemClock.elapsedRealtime());
            timer.postDelayed(this,DISPLAY_INTERVAL[profile]);
        }
    };
    private final Runnable chartTick=new Runnable(){
        @Override public void run(){
            if(!foreground)return;
            if(tab==INSTRUMENTS&&trend!=null)trend.push(metric(selectedMetric));
            if(tab==GRAPHS&&workbench!=null)workbench.chartTick(SystemClock.elapsedRealtime());
            timer.postDelayed(this,CHART_INTERVAL[profile]);
        }
    };
    private final Runnable recordTick=new Runnable(){
        @Override public void run(){
            if(!foreground||!recording)return;
            appendSample();
            refreshRecordingStatus();
            if(recording)timer.postDelayed(this,RECORD_POLL_MS);
        }
    };
    static final class Reading {
        final float[] v; final long nanos; final int accuracy;
        Reading(SensorEvent e){v=e.values.clone();nanos=e.timestamp;accuracy=e.accuracy;}
    }
    static final class Snapshot {
        BatteryTelemetry.Mode currentMode=BatteryTelemetry.Mode.ANDROID_UA;
        double apiRaw=Double.NaN,apiAverageRaw=Double.NaN,currentRaw=Double.NaN,average=Double.NaN;
        double battery=Double.NaN, voltage=Double.NaN, temp=Double.NaN, current=Double.NaN,
            charge=Double.NaN, memTotal=Double.NaN, memAvailable=Double.NaN, diskFree=Double.NaN,
            diskTotal=Double.NaN, overallCpu=Double.NaN;
        String plugged="Unknown", health="Unknown", thermal="Unavailable", batteryState="Unknown";
        int healthCode=-1, thermalCode=-1;
        boolean memoryReported=false, lowMemory=false;
        double memoryThreshold=Double.NaN;
        long sampledElapsed=-1, sampledWall=0;
        boolean powerSaver=false, powerStateKnown=false;
    }

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        preferences=getSharedPreferences("diagnostic_settings",MODE_PRIVATE);
        currentMode=BatteryTelemetry.saved(preferences.getString("current_mode","ANDROID_UA"),Build.MANUFACTURER,Build.MODEL,Build.VERSION.SDK_INT);
        profile=Math.max(0,Math.min(PROFILES.length-1,preferences.getInt("profile",0)));
        usUnits=preferences.getBoolean("us_units",false);
        accelerationG=preferences.getBoolean("acceleration_g",false);
        if(state!=null){
            tab=Math.max(0,Math.min(tabs.length-1,state.getInt("tab",0)));
            selectedMetric=Math.max(0,Math.min(metrics.length-1,state.getInt("metric",0)));
            pressureRef=state.getDouble("pressure_ref",Double.NaN);
            healthReport=state.getString("health_report","");
            healthCsv=state.getString("health_csv","");
            pendingHealthExport=state.getString("pending_health_export","");
            pendingServiceExport=state.getString("pending_service_export","");
            int[] restored=state.getIntArray("service_results");
            if(restored!=null&&restored.length==SERVICE_ITEMS.length)manualResults=restored;
            vendorUtc=state.getString("vendor_utc","");
            String[] savedVendor=state.getStringArray("vendor_values");
            if(savedVendor!=null&&savedVendor.length==VENDOR_FIELDS.length)
                for(int n=0;n<VENDOR_FIELDS.length;n++)if(savedVendor[n]!=null)vendorValues.put(VENDOR_FIELDS[n],savedVendor[n]);
        }
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(0);
        sm=(SensorManager)getSystemService(SENSOR_SERVICE);
        bm=(BatteryManager)getSystemService(BATTERY_SERVICE);
        am=(ActivityManager)getSystemService(ACTIVITY_SERVICE);
        pm=(PowerManager)getSystemService(POWER_SERVICE);
        usb=(UsbManager)getSystemService(USB_SERVICE);
        if(sm!=null) for(int type:supportedTypes){
            Sensor s=sm.getDefaultSensor(type);if(s!=null)sensors.put(type,s);
        }
        File[] dirs=new File("/sys/devices/system/cpu").listFiles();
        if(dirs!=null) for(File f:dirs) if(f.getName().matches("cpu[0-9]+"))
            try{coreIds.add(Integer.parseInt(f.getName().substring(3)));}catch(Exception ignored){}
        if(coreIds.isEmpty())for(int i=0;i<Runtime.getRuntime().availableProcessors();i++)coreIds.add(i);
        Collections.sort(coreIds);
        root=column(BG);root.setPadding(dp(14),dp(12),dp(14),dp(8));setContentView(root);
        if(Build.VERSION.SDK_INT>=30){
            root.setOnApplyWindowInsetsListener((v,insets)->{
                Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                v.setPadding(dp(14)+i.left,dp(12)+i.top,dp(14)+i.right,dp(8)+i.bottom);return insets;
            });
            // Avoid padding twice on devices where the decor already fits system windows.
            getWindow().setDecorFitsSystemWindows(false);root.requestApplyInsets();
        }
        TextView title=label("JFS  /  ANDROID DIAGNOSTICS",19,TEAL,true);
        root.addView(title);
        status=label("Starting sensor services…",12,MUTED,false);root.addView(status);
        HorizontalScrollView bar=new HorizontalScrollView(this);navScroll=bar;bar.setFillViewport(false);bar.setHorizontalScrollBarEnabled(false);
        nav=new LinearLayout(this);nav.setOrientation(LinearLayout.HORIZONTAL);bar.addView(nav);
        LinearLayout.LayoutParams nlp=new LinearLayout.LayoutParams(-1,dp(52));nlp.topMargin=dp(10);root.addView(bar,nlp);
        pageScroll=new ScrollView(this);pageScroll.setFillViewport(true);page=column(BG);pageScroll.addView(page);
        root.addView(pageScroll,new LinearLayout.LayoutParams(-1,0,1));
        workbench=new GraphWorkbench(this,new GraphWorkbench.Host(){
            public boolean usUnits(){return usUnits;}
            public boolean accelerationG(){return accelerationG;}
            public int chartInterval(){return CHART_INTERVAL[profile];}
            public LiveDataModel.Sample capture(long now,long elapsed,int segment){return captureGraph(now,elapsed,segment);}
            public void chooseSavedCsv(){chooseGraphSession();}
            public void importCsv(){importGraphCsv();}
            public void exportCsv(String contents){exportGraphCsv(contents);}
        });
        snap=collect();showTab(tab);
        new Thread(()->{gpu=queryGpu();runOnUiThread(()->{if(gpuText!=null)gpuText.setText(gpu);});},"JFS-gpu-ident").start();
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;readings.clear();previousCpu.clear();
        registerSensors();
        if(tab==RECORDER)showTab(RECORDER);
        if(trend!=null)trend.clear();
        restartPolling();
    }
    private void registerSensors(){
        sensorRegistered.clear();
        if(sm==null)return;
        sm.unregisterListener(this);
        for(Sensor sensor:sensors.values()){
            boolean registered=false;
            try{registered=sm.registerListener(this,sensor,SENSOR_DELAY[profile]);}catch(RuntimeException ignored){}
            sensorRegistered.put(sensor.getType(),registered);
        }
    }
    private void restartPolling(){
        timer.removeCallbacks(tick);timer.removeCallbacks(instrumentTick);timer.removeCallbacks(chartTick);
        if(foreground){timer.post(tick);timer.post(instrumentTick);timer.postDelayed(chartTick,CHART_INTERVAL[profile]);}
    }
    private void stopPolling(){
        timer.removeCallbacks(tick);timer.removeCallbacks(instrumentTick);timer.removeCallbacks(chartTick);timer.removeCallbacks(recordTick);
    }
    @Override protected void onPause(){
        foreground=false;stopPolling();resetSwipe();if(workbench!=null)workbench.pauseAll();if(sm!=null)sm.unregisterListener(this);
        if(recording)stopRecording("Stopped when app left foreground");
        if(tone!=null){tone.release();tone=null;}
        super.onPause();
    }
    @Override protected void onDestroy(){stopPolling();if(workbench!=null)workbench.detach();super.onDestroy();}
    @Override protected void onSaveInstanceState(Bundle out){
        out.putInt("tab",tab);out.putInt("metric",selectedMetric);out.putDouble("pressure_ref",pressureRef);
        out.putString("health_report",healthReport);out.putString("health_csv",healthCsv);out.putString("pending_health_export",pendingHealthExport);
        out.putString("pending_service_export",pendingServiceExport);out.putIntArray("service_results",manualResults);
        out.putString("vendor_utc",vendorUtc);
        String[] savedVendor=new String[VENDOR_FIELDS.length];for(int n=0;n<VENDOR_FIELDS.length;n++)savedVendor[n]=vendorValues.get(VENDOR_FIELDS[n]);
        out.putStringArray("vendor_values",savedVendor);
        super.onSaveInstanceState(out);
    }

    // Activity-level gesture routing lets a deliberate horizontal swipe navigate from any
    // normal content area. Vertical scrolling, multi-touch, and the touch-test grid keep
    // their native gesture handling. Cancel child delivery before claiming a page swipe.
    private void resetSwipe(){swipeArmed=false;swipeCaptured=false;swipeTarget=-1;}
    private boolean startsInTouchGrid(MotionEvent e){
        if(activeTouchGrid==null || !activeTouchGrid.isShown())return false;
        Rect r=new Rect();
        if(!activeTouchGrid.getGlobalVisibleRect(r))return false;
        int[] rootOnScreen=new int[2];
        activeTouchGrid.getRootView().getLocationOnScreen(rootOnScreen);
        r.offset(rootOnScreen[0],rootOnScreen[1]);
        return r.contains((int)e.getRawX(),(int)e.getRawY());
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        final int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            resetSwipe();swipeX=e.getRawX();swipeY=e.getRawY();
            swipeArmed=!startsInTouchGrid(e)&&!(tab==GRAPHS&&workbench!=null&&workbench.isSeekGesture(e));
            return super.dispatchTouchEvent(e);
        }
        if(action==MotionEvent.ACTION_POINTER_DOWN || e.getPointerCount()>1){
            swipeArmed=false;
            if(swipeCaptured){swipeTarget=-1;return true;}
            return super.dispatchTouchEvent(e);
        }
        if(action==MotionEvent.ACTION_CANCEL){
            boolean consumed=swipeCaptured;resetSwipe();
            return consumed || super.dispatchTouchEvent(e);
        }
        if(!swipeArmed && !swipeCaptured)return super.dispatchTouchEvent(e);
        float dx=e.getRawX()-swipeX, dy=e.getRawY()-swipeY;
        float ax=Math.abs(dx), ay=Math.abs(dy);
        if(action==MotionEvent.ACTION_MOVE && !swipeCaptured){
            // Once clearly vertical, keep scrolling; don't steal the gesture later.
            if(ay>dp(18) && ay>ax*1.25f){
                swipeArmed=false;return super.dispatchTouchEvent(e);
            }
            if(ax>=dp(64) && ax>ay*1.5f){
                int next=DiagnosticMath.swipeTarget(tab,tabs.length,dx,dy,dp(64),1.5f);
                if(next>=0 && next<tabs.length){
                    swipeCaptured=true;swipeTarget=next;
                    MotionEvent cancel=MotionEvent.obtain(e);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    try{super.dispatchTouchEvent(cancel);}finally{cancel.recycle();}
                    return true;
                }
                swipeArmed=false;
            }
        }
        if(swipeCaptured){
            if(action==MotionEvent.ACTION_UP){
                int target=swipeTarget;
                boolean valid=target>=0 && target<tabs.length
                    && target==DiagnosticMath.swipeTarget(tab,tabs.length,dx,dy,dp(64),1.25f);
                resetSwipe();
                if(valid)showTab(target);
            }
            return true;
        }
        if(action==MotionEvent.ACTION_UP)resetSwipe();
        return super.dispatchTouchEvent(e);
    }
    @Override public void onSensorChanged(SensorEvent e){readings.put(e.sensor.getType(),new Reading(e));}
    @Override public void onAccuracyChanged(Sensor s,int accuracy){}

    private int dp(float v){return Math.round(v*getResources().getDisplayMetrics().density);}
    private LinearLayout column(int color){LinearLayout l=new LinearLayout(this);l.setOrientation(LinearLayout.VERTICAL);l.setBackgroundColor(color);return l;}
    private TextView label(String value,int sp,int color,boolean bold){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(sp);t.setTextColor(color);
        if(bold)t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);t.setLineSpacing(dp(2),1f);return t;
    }
    private android.graphics.drawable.GradientDrawable bg(int color,int stroke,int r){
        android.graphics.drawable.GradientDrawable d=new android.graphics.drawable.GradientDrawable();
        d.setColor(color);d.setCornerRadius(dp(r));if(stroke!=0)d.setStroke(dp(1),stroke);return d;
    }
    private void heading(String text){TextView t=label(text,24,TEXT,true);t.setPadding(0,dp(14),0,dp(7));page.addView(t);}
    private void hint(String text){TextView t=label(text,13,MUTED,false);t.setPadding(0,0,0,dp(9));page.addView(t);}
    private LinearLayout card(String title){
        LinearLayout box=column(PANEL);box.setBackground(bg(PANEL,BORDER,15));box.setPadding(dp(15),dp(13),dp(15),dp(13));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(10);page.addView(box,lp);
        TextView t=label(title,13,TEAL,true);t.setPadding(0,0,0,dp(8));box.addView(t);return box;
    }
    private TextView body(LinearLayout box,String text){
        TextView t=label(text,15,TEXT,false);t.setTextIsSelectable(true);box.addView(t);return t;
    }
    private void button(LinearLayout box,String text,Runnable action){
        Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextColor(TEXT);b.setTextSize(14);
        b.setBackground(bg(0xff233851,BORDER,10));b.setMinHeight(dp(46));b.setPadding(dp(12),dp(7),dp(12),dp(7));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(8);box.addView(b,lp);
        b.setOnClickListener(v->action.run());
    }
    private void showTab(int i){
        if(tab==GRAPHS&&workbench!=null)workbench.detach();
        tab=i;activeTouchGrid=null;page.removeAllViews();pageScroll.scrollTo(0,0);nav.removeAllViews();dashBattery=dashMemory=dashCpu=dashThermal=instrumentText=recorderText=gpuText=null;trend=null;gauge=null;
        healthText=dashSummary=dashHealth=dashStorage=serviceElectrical=serviceChecks=serviceVendor=null;batteryBar=ramBar=storageBar=null;
        for(int j=0;j<tabs.length;j++){
            final int k=j;TextView b=label(tabs[j],14,j==i?BG:MUTED,true);
            b.setGravity(Gravity.CENTER);b.setPadding(dp(14),0,dp(14),0);
            b.setBackground(bg(j==i?TEAL:PANEL,0,12));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,dp(42));lp.rightMargin=dp(6);nav.addView(b,lp);b.setOnClickListener(v->showTab(k));
        }
        View selectedTab=nav.getChildAt(i);
        navScroll.post(()->{
            if(tab==i && selectedTab!=null && selectedTab.getParent()==nav)
                navScroll.smoothScrollTo(Math.max(0,selectedTab.getLeft()-dp(8)),0);
        });
        switch(i){
            case OVERVIEW: overview();break;
            case INSTRUMENTS: instruments();break;
            case HARDWARE: hardware();break;
            case TEST_LAB: testLab();break;
            case RECORDER: recorder();break;
            case ADB: adbPage();break;
            case HEALTH: healthPage();break;
            case SETTINGS: settingsPage();break;
            case GRAPHS: graphPage();break;
            case SERVICE: servicePage();break;
            default: throw new IllegalArgumentException("Unknown category");
        }
        refresh();refreshInstruments();
    }
    private ProgressBar meter(LinearLayout box,String description){
        ProgressBar bar=new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);bar.setIndeterminate(false);bar.setContentDescription(description);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(TEAL));
        bar.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(BORDER));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(12));lp.topMargin=dp(8);lp.bottomMargin=dp(6);
        box.addView(bar,lp);return bar;
    }
    private void setMeter(ProgressBar bar,double pct){
        if(bar==null)return;
        bar.setVisibility(Double.isFinite(pct)?View.VISIBLE:View.GONE);
        if(Double.isFinite(pct))bar.setProgress((int)Math.round(pct*10));
    }
    private void overview(){
        heading("Device overview");hint(Build.MANUFACTURER+"  •  "+Build.MODEL+"  •  Android "+Build.VERSION.RELEASE);
        dashSummary=body(card("DEVICE STATUS"),"Waiting for sample…");
        LinearLayout health=card("SYSTEM HEALTH");
        dashHealth=body(health,"Waiting for sample…");
        button(health,"Open service bench",()->showTab(SERVICE));
        button(health,"Open health scan",()->showTab(HEALTH));
        button(health,"Live data graphs",()->showTab(GRAPHS));
        LinearLayout electrical=card("ELECTRICAL");
        dashBattery=body(electrical,"Waiting for battery…");batteryBar=meter(electrical,"Battery charge percentage");
        LinearLayout memory=card("MEMORY");
        dashMemory=body(memory,"Waiting for sample…");ramBar=meter(memory,"Available memory percentage");
        LinearLayout storage=card("STORAGE");
        dashStorage=body(storage,"Waiting for sample…");storageBar=meter(storage,"Available app-data filesystem storage percentage");
        dashThermal=body(card("THERMAL STATUS"),"Waiting for sample…");
        dashCpu=body(card("PROCESSOR / LIVE"),"Waiting for sample…");
        hint("Live app-accessible readings. For deeper privileged counters import a PC capture under ADB.");
    }
    private void healthPage(){
        heading("System health scan");
        hint("Read-only snapshot of Android-reported status and observed sensor events. Not a hardware certification or battery capacity test.");
        LinearLayout actions=card("SCAN");
        button(actions,"Run / refresh health scan",()->{
            snap=collect();String scanUtc=utc();healthReport=makeHealthReport(scanUtc);healthCsv=makeHealthCsv(scanUtc);healthText.setText(healthReport);refresh();
        });
        button(actions,"Export scan as TXT",()->{
            if(recording){toast("Stop recording before exporting");return;}
            if(healthReport.isEmpty()){toast("Run a scan first");return;}
            pendingHealthExport=healthReport;
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);intent.setType("text/plain");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.putExtra(Intent.EXTRA_TITLE,"JFS_Health_"+new SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(new Date())+".txt");
            startActivityForResult(intent,EXPORT_HEALTH);
        });
        button(actions,"Export scan as CSV",()->{
            if(recording){toast("Stop recording before exporting");return;}
            if(healthCsv.isEmpty()){toast("Run a scan first");return;}
            pendingHealthExport=healthCsv;
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);intent.setType("text/csv");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.putExtra(Intent.EXTRA_TITLE,"JFS_Health_"+new SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(new Date())+".csv");
            startActivityForResult(intent,EXPORT_HEALTH_CSV);
        });
        healthText=body(card("SCAN RESULTS / STATIC"),healthReport.isEmpty()?"No scan yet. Tap Run / refresh health scan.":healthReport);
    }
    private void settingChoice(LinearLayout box,String title,String[] choices,int selected,java.util.function.IntConsumer action){
        TextView name=label(title,14,TEXT,true);name.setPadding(0,dp(12),0,dp(4));box.addView(name);
        Spinner spinner=new Spinner(this);
        spinner.setContentDescription(title);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,choices);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);spinner.setSelection(selected);box.addView(spinner,new LinearLayout.LayoutParams(-1,dp(48)));
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,View v,int pos,long id){if(tab==SETTINGS&&spinner.isAttachedToWindow())action.accept(pos);}
            public void onNothingSelected(AdapterView<?> parent){}
        });
    }
    private void settingsPage(){
        heading("Settings");hint("Saved on this device. Changes apply immediately.");
        LinearLayout speed=card("LIVE REFRESH");
        settingChoice(speed,"Polling profile",PROFILES,profile,pos->{
            if(profile==pos)return;
            profile=pos;preferences.edit().putInt("profile",profile).apply();
            readings.clear();previousCpu.clear();if(foreground)registerSensors();
            if(trend!=null)trend.clear();restartPolling();refresh();
        });
        body(speed,"Performance: 50 ms sensor display / 250 ms chart / 500 ms system snapshot.\nBalanced: 200 / 500 / 1,000 ms.\nBattery saver: 500 / 1,000 / 2,000 ms.\nTargets, not guaranteed hardware update rates. Recorder stays ~1 Hz; system poll target is at most 1 s while recording.");
        LinearLayout units=card("DISPLAY UNITS");
        settingChoice(units,"Temperature, pressure & altitude",new String[]{"Metric (°C, hPa, m)","US (°F, inHg, ft)"},usUnits?1:0,pos->{
            usUnits=pos==1;preferences.edit().putBoolean("us_units",usUnits).apply();
        });
        settingChoice(units,"Acceleration axes",new String[]{"m/s²","g"},accelerationG?1:0,pos->{
            accelerationG=pos==1;preferences.edit().putBoolean("acceleration_g",accelerationG).apply();
        });
        button(card("BATTERY CURRENT"),"Choose current source / scaling",this::chooseCurrentMode);
        hint("CSV files retain canonical SI measurement units regardless of display units. Health scans retain the units selected when the scan was captured. No settings outside this app are changed.");
    }
    private void chooseCurrentMode(){
        if(recording){toast("Stop the recorder before changing the current profile");return;}
        final List<BatteryTelemetry.Mode> choices=new ArrayList<>();
        for(BatteryTelemetry.Mode m:BatteryTelemetry.Mode.values())
            if(BatteryTelemetry.eligible(m,Build.MANUFACTURER,Build.MODEL,Build.VERSION.SDK_INT))choices.add(m);
        String[] names=new String[choices.size()];
        for(int i=0;i<names.length;i++)names[i]=choices.get(i).label;
        new AlertDialog.Builder(this).setTitle("Battery current interpretation")
            .setSingleChoiceItems(names,choices.indexOf(currentMode),(d,i)->{
                d.dismiss();BatteryTelemetry.Mode mode=choices.get(i);
                if(mode==currentMode)return;
                String detail=mode==BatteryTelemetry.Mode.S10E_RAW_MA?
                    "Experimental SM-G970U / Android 12 profile. Treats raw Android API integers as mA. Your ADB readings establish different sysfs units, but have not proven the API scaling. Validate against simultaneous readings before trusting watts.":
                    mode==BatteryTelemetry.Mode.SAMSUNG_SYSFS_UA?
                    "Read the explicit Samsung microamp attributes. Android app permissions may deny access; current will be unavailable, not silently substituted.":
                    "Use the documented Android API microamp convention.";
                new AlertDialog.Builder(this).setTitle("Change current interpretation?")
                    .setMessage(detail+"\n\nUnsaved live graph samples will be cleared to prevent mixing scales. Saved recordings and imported playback remain unchanged.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Apply",(a,b)->{
                        if(recording)return;
                        currentMode=mode;preferences.edit().putString("current_mode",mode.name()).apply();
                        if(workbench!=null)workbench.resetCurrentCalibration();
                        if(trend!=null)trend.clear();
                        snap=collect();refresh();refreshInstruments();
                    }).show();
            }).setNegativeButton("Cancel",null).show();
    }
    private String electricalDetails(){
        return fmt(snap.battery,0)+" %  ·  "+snap.batteryState+" / "+snap.plugged
            +"\nVoltage: "+fmt(snap.voltage,3)+" V   •   "+temperature(snap.temp)
            +"\nAPI raw now: "+fmt(snap.apiRaw,0)+"  |  avg: "+fmt(snap.apiAverageRaw,0)
            +"\nSelected raw now: "+fmt(snap.currentRaw,0)
            +"\nSource: "+snap.currentMode.source()+"\nInterpretation: "+snap.currentMode.label
            +"\nMultiplier to mA: "+snap.currentMode.scale
            +"\nNet current: "+fmt(snap.current,3)+" mA  |  avg: "+fmt(snap.average,3)+" mA"
            +"\nEstimated net battery power: "+fmt(DiagnosticMath.batteryWatts(snap.voltage,snap.current),4)+" W"
            +"\nCharge counter: "+fmt(snap.charge,0)+" mAh\nReported health: "+snap.health
            +"\nPositive = into battery, negative = out (reported convention). Not USB input power.";
    }
    private String serviceIdentity(){
        return Build.MANUFACTURER+" "+Build.MODEL+"\nAndroid "+Build.VERSION.RELEASE+" / API "+Build.VERSION.SDK_INT
            +"\nFirmware: "+Build.DISPLAY+"\nSecurity patch: "+Build.VERSION.SECURITY_PATCH
            +"\nBoard: "+Build.BOARD+" / "+Build.HARDWARE+"\nKernel: "+System.getProperty("os.version");
    }
    private String vendorUnit(String key){
        if(key.startsWith("batt_current_ua"))return "µA (named vendor attribute)";
        if(key.equals("current_now")||key.equals("current_avg"))
            return BatteryTelemetry.eligible(BatteryTelemetry.Mode.S10E_RAW_MA,Build.MANUFACTURER,Build.MODEL,Build.VERSION.SDK_INT)?
                "raw; mA observed on user's S10e ADB tests":"raw; units unverified";
        return "raw; meaning/units not validated";
    }
    private String vendorDetails(){
        if(vendorValues.isEmpty())return vendorLoading?"Reading allowlisted attributes…":"No vendor snapshot captured. Values may be restricted to ADB or system services.";
        StringBuilder b=new StringBuilder(vendorUtc+" UTC • static app-context read\n");
        for(String key:VENDOR_FIELDS)b.append(key).append(": ").append(vendorValues.getOrDefault(key,"Unavailable"))
            .append(" [").append(vendorUnit(key)).append("]\n");
        return b.append("\nCycle and fuel-gauge fields are vendor-reported, not a verified capacity or wear test.").toString();
    }
    private void readVendorSnapshot(){
        if(vendorLoading)return;
        vendorLoading=true;if(serviceVendor!=null)serviceVendor.setText("Reading allowlisted attributes…");
        new Thread(()->{
            Map<String,String> result=new LinkedHashMap<>();String captured=utc();
            for(String key:VENDOR_FIELDS){
                try(BufferedReader reader=new BufferedReader(new FileReader(BAT_PATH+key))){
                    String raw=reader.readLine();
                    result.put(key,raw==null||raw.trim().isEmpty()?"Unavailable (empty)":raw.trim().substring(0,Math.min(256,raw.trim().length())));
                }catch(IOException|SecurityException e){result.put(key,"Unavailable (restricted or absent)");}
            }
            runOnUiThread(()->{
                if(isDestroyed())return;
                vendorLoading=false;vendorUtc=captured;vendorValues.clear();vendorValues.putAll(result);
                if(serviceVendor!=null)serviceVendor.setText(vendorDetails());
            });
        },"JFS-battery-readonly").start();
    }
    private void refreshService(){
        if(serviceElectrical!=null)serviceElectrical.setText(electricalDetails());
        if(serviceChecks!=null)serviceChecks.setText(checkSummary(systemChecks())+"\nAndroid-reported checks only; not component certification.");
    }
    private void servicePage(){
        heading("JFS Service Bench");
        hint("Technician inspection • read-only measurements • manual results");
        body(card("DEVICE / FIRMWARE"),serviceIdentity());
        LinearLayout inventory=card("CAPABILITY INVENTORY");
        StringBuilder flags=new StringBuilder();
        for(String f:new String[]{"camera.any","camera.front","microphone","fingerprint","wifi","bluetooth","nfc","usb.host","sensor.accelerometer","sensor.gyroscope","sensor.barometer"}){
            flags.append(f).append(": ").append(getPackageManager().hasSystemFeature("android.hardware."+f)?"reported":"not reported").append('\n');
        }
        body(inventory,flags.toString()+"Reported features are not test results.");
        button(inventory,"Full hardware inventory",()->showTab(HARDWARE));
        LinearLayout system=card("AUTOMATIC OBSERVATIONS");serviceChecks=body(system,"");
        button(system,"Open detailed health scan",()->showTab(HEALTH));
        LinearLayout power=card("BATTERY & CHARGING");serviceElectrical=body(power,"");
        button(power,"Current source / scaling",this::chooseCurrentMode);
        button(power,"Open live graphs",()->showTab(GRAPHS));
        if("samsung".equalsIgnoreCase(Build.MANUFACTURER)){
            LinearLayout vendor=card("SAMSUNG VENDOR INFORMATION");serviceVendor=body(vendor,vendorDetails());
            button(vendor,"Read vendor snapshot",this::readVendorSnapshot);
            button(vendor,"Open PC / ADB snapshot",()->showTab(ADB));
        }
        LinearLayout tools=card("COMPONENT TESTS");
        button(tools,"Display / touch / audio / vibration",()->showTab(TEST_LAB));
        button(tools,"Sensors / instruments",()->showTab(INSTRUMENTS));
        button(tools,"Hardware inventory / USB",()->showTab(HARDWARE));
        LinearLayout checks=card("TECHNICIAN CHECKLIST");
        int done=0;for(int r:manualResults)if(r!=0)done++;
        body(checks,done+" of "+SERVICE_ITEMS.length+" recorded. Mark only after performing the check. Manual judgments are not automated results.");
        for(int i=0;i<SERVICE_ITEMS.length;i++){
            final int n=i;
            body(checks,SERVICE_ITEMS[i]+" — "+SERVICE_GUIDES[i]);
            button(checks,SERVICE_ITEMS[i]+" · "+SERVICE_RESULTS[manualResults[i]],()->new AlertDialog.Builder(this)
                .setTitle(SERVICE_ITEMS[n]).setSingleChoiceItems(SERVICE_RESULTS,manualResults[n],(dialog,which)->{
                    manualResults[n]=which;dialog.dismiss();int scroll=pageScroll.getScrollY();showTab(SERVICE);pageScroll.post(()->{if(tab==SERVICE)pageScroll.scrollTo(0,scroll);});
                }).setNegativeButton("Cancel",null).show());
        }
        button(checks,"Reset checklist",()->new AlertDialog.Builder(this).setTitle("Reset technician results?")
            .setMessage("Clears the current manual checklist only. Exported reports and saved data are unaffected.")
            .setNegativeButton("Cancel",null).setPositiveButton("Reset",(d,w)->{Arrays.fill(manualResults,0);showTab(SERVICE);}).show());
        LinearLayout reports=card("SERVICE REPORT");
        body(reports,"Export captures a fresh system sample, the current manual results and the last vendor snapshot, if available. Checklist is in-memory for this app session; export before closing.");
        button(reports,"Export service report · TXT",()->exportService(false));
        button(reports,"Export service report · CSV",()->exportService(true));
        hint("Independent JFS diagnostic workspace. No Samsung internal credentials, service-mode commands, calibration or firmware writes. Feature availability does not prove functionality.");
    }
    private void exportService(boolean asCsv){
        if(recording){toast("Stop the recorder before exporting");return;}
        snap=collect();refresh();String time=utc();
        if(asCsv){
            StringBuilder b=new StringBuilder(makeHealthCsv(time));
            healthCsvRow(b,time,"Identity","Firmware","INFO",Build.DISPLAY,"","Security patch "+Build.VERSION.SECURITY_PATCH);
            healthCsvRow(b,time,"Identity","Board/hardware","INFO",Build.BOARD+" / "+Build.HARDWARE,"","Kernel "+System.getProperty("os.version"));
            healthCsvRow(b,time,"Electrical","Android API current raw","INFO",decimalCsv(snap.apiRaw),"raw","API documented µA; interpretation may differ by device");
            healthCsvRow(b,time,"Electrical","Android API average raw","INFO",decimalCsv(snap.apiAverageRaw),"raw","");
            healthCsvRow(b,time,"Electrical","Selected raw current","INFO",decimalCsv(snap.currentRaw),"raw",snap.currentMode.name()+" / "+snap.currentMode.source()+" / multiplier "+snap.currentMode.scale);
            healthCsvRow(b,time,"Electrical","Net battery current","INFO",decimalCsv(snap.current),"mA",snap.currentMode.label);
            healthCsvRow(b,time,"Electrical","Average current","INFO",decimalCsv(snap.average),"mA",snap.currentMode.label);
            healthCsvRow(b,time,"Electrical","Estimated net battery power","INFO",decimalCsv(DiagnosticMath.batteryWatts(snap.voltage,snap.current)),"W","Not USB input power");
            healthCsvRow(b,time,"Electrical","Charge counter","INFO",decimalCsv(snap.charge),"mAh","");
            for(int i=0;i<SERVICE_ITEMS.length;i++)healthCsvRow(b,time,"Manual technician result",SERVICE_ITEMS[i],SERVICE_RESULTS[manualResults[i]],"","",SERVICE_GUIDES[i]);
            for(Map.Entry<String,String> entry:vendorValues.entrySet())healthCsvRow(b,vendorUtc,"Vendor snapshot",entry.getKey(),entry.getValue().startsWith("Unavailable")?"UNAVAILABLE":"RAW",entry.getValue(),vendorUnit(entry.getKey()),"Static app-context read");
            pendingServiceExport=b.toString();
        }else{
            StringBuilder b=new StringBuilder("JFS SERVICE BENCH v0.3.1\n").append(time).append(" UTC\n").append(serviceIdentity())
                .append("\n\n").append(electricalDetails()).append("\n\n").append(makeHealthReport(time)).append("\n\nTECHNICIAN CHECKLIST (manual)\n");
            for(int i=0;i<SERVICE_ITEMS.length;i++)b.append(SERVICE_ITEMS[i]).append(": ").append(SERVICE_RESULTS[manualResults[i]]).append('\n');
            b.append("\nVENDOR SNAPSHOT\n").append(vendorDetails());
            pendingServiceExport=b.toString();
        }
        Intent p=new Intent(Intent.ACTION_CREATE_DOCUMENT);p.setType(asCsv?"text/csv":"text/plain");p.addCategory(Intent.CATEGORY_OPENABLE);
        p.putExtra(Intent.EXTRA_TITLE,"JFS_Service_"+new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.US).format(new Date())+(asCsv?".csv":".txt"));
        try{startActivityForResult(p,asCsv?EXPORT_SERVICE_CSV:EXPORT_SERVICE_TXT);}
        catch(RuntimeException e){pendingServiceExport="";toast("File picker unavailable");}
    }
    private void instruments(){
        heading("Sensor instruments");hint("Live sensors • "+PROFILES[profile]+" • display target "+DISPLAY_INTERVAL[profile]+" ms; actual hardware event rate varies");
        button(page,"Open multi-channel live data",()->showTab(GRAPHS));
        LinearLayout b=card("ORIENTATION");
        gauge=new Gauge();b.addView(gauge,new LinearLayout.LayoutParams(-1,dp(190)));
        instrumentText=body(b,"Waiting for sensors…");
        button(b,"Set relative altitude zero",()->{
            double pressure=value(Sensor.TYPE_PRESSURE,0);
            if(!Double.isFinite(pressure)||pressure<=0){toast("Pressure sensor unavailable");return;}
            pressureRef=pressure;if(trend!=null&&selectedMetric==14)trend.clear();refreshInstruments();
        });
        LinearLayout chart=card("LIVE TREND · LAST 90 SAMPLES / "+CHART_INTERVAL[profile]+" ms target");
        Spinner selector=new Spinner(this);ArrayAdapter<String> aa=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,displayMetrics());
        selector.setAdapter(aa);selector.setSelection(selectedMetric);chart.addView(selector);
        trend=new Trend();chart.addView(trend,new LinearLayout.LayoutParams(-1,dp(190)));
        selector.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){if(tab==INSTRUMENTS&&p==selector&&selector.isAttachedToWindow()&&selectedMetric!=pos){selectedMetric=pos;if(trend!=null){trend.clear();trend.push(metric(pos));}}}
            public void onNothingSelected(AdapterView<?> parent){}
        });
        hint("Compass is magnetic north in the device's natural coordinate frame; near metal or magnets it can be inaccurate. Inclination includes gravity and assumes a stationary device. Altitude is relative to a user-set pressure baseline, not GPS elevation; weather changes alter it. Total acceleration includes gravity. Sensor values are approximate, not calibrated instruments.");
    }
    private void graphPage(){
        heading("Live data workbench");
        hint("Select channels, monitor live data or replay a recorded CSV.");
        workbench.attach(page);
    }
    private LiveDataModel.Sample captureGraph(long now,long elapsed,int segment){
        double[] values=new double[LiveDataModel.Channel.values().length];
        // Canonical units are independent of display settings. System readings may repeat
        // between system polls; system_age_ms describes the age of that collection.
        for(LiveDataModel.Channel c:LiveDataModel.Channel.values()){
            double v;
            switch(c){
                case ACCEL_X:v=value(Sensor.TYPE_ACCELEROMETER,0);break;
                case ACCEL_Y:v=value(Sensor.TYPE_ACCELEROMETER,1);break;
                case ACCEL_Z:v=value(Sensor.TYPE_ACCELEROMETER,2);break;
                case GYRO_X:v=value(Sensor.TYPE_GYROSCOPE,0);break;
                case GYRO_Y:v=value(Sensor.TYPE_GYROSCOPE,1);break;
                case GYRO_Z:v=value(Sensor.TYPE_GYROSCOPE,2);break;
                case MAG_FIELD:v=magnitude(Sensor.TYPE_MAGNETIC_FIELD);break;
                case INCLINATION:v=inclination();break;
                case HEADING:v=headingMag();break;
                case PRESSURE:v=value(Sensor.TYPE_PRESSURE,0);break;
                case LIGHT:v=value(Sensor.TYPE_LIGHT,0);break;
                case PROXIMITY:v=value(Sensor.TYPE_PROXIMITY,0);break;
                case VOLTAGE:v=snap.voltage;break;
                case CURRENT:v=snap.current;break;
                case POWER:v=DiagnosticMath.batteryWatts(snap.voltage,snap.current);break;
                case TEMPERATURE:v=snap.temp;break;
                case BATTERY:v=snap.battery;break;
                case COUNTER:v=snap.charge;break;
                case TOTAL_G:v=magnitude(Sensor.TYPE_ACCELEROMETER)/9.80665;break;
                case LINEAR_G:v=magnitude(Sensor.TYPE_LINEAR_ACCELERATION)/9.80665;break;
                case ALTITUDE:v=DiagnosticMath.relativeAltitude(value(Sensor.TYPE_PRESSURE,0),pressureRef);break;
                case RAM:v=snap.memAvailable/1048576;break;
                case STORAGE:v=snap.diskFree/1073741824;break;
                case CPU:v=snap.overallCpu;break;
                default:v=Double.NaN;
            }
            values[c.ordinal()]=Double.isFinite(v)?v:Double.NaN;
        }
        return new LiveDataModel.Sample(utc(),elapsed,segment,snap.sampledElapsed<0?Double.NaN:Math.max(0,now-snap.sampledElapsed),values,snap.currentRaw,snap.currentMode);
    }
    private void chooseGraphSession(){
        if(graphLoading){toast("A CSV is already loading");return;}
        if(recording){toast("Stop recording before playback");return;}
        File[] list=sessionDir().listFiles((dir,name)->name.endsWith(".csv"));
        if(list==null||list.length==0){toast("No saved sessions yet");return;}
        Arrays.sort(list,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
        String[] labels=new String[list.length];for(int i=0;i<list.length;i++)labels[i]=list[i].getName();
        new AlertDialog.Builder(this).setTitle("Play saved session").setItems(labels,(d,which)->loadGraphFile(list[which],null)).setNegativeButton("Cancel",null).show();
    }
    private void importGraphCsv(){
        if(graphLoading){toast("A CSV is already loading");return;}
        if(recording){toast("Stop recording before importing");return;}
        Intent p=new Intent(Intent.ACTION_OPEN_DOCUMENT);p.setType("*/*");
        p.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"text/csv","text/plain","application/vnd.ms-excel","application/octet-stream"});
        p.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(p,IMPORT_GRAPH);
    }
    private void loadGraphFile(File file,Uri uri){
        if(graphLoading)return;
        graphLoading=true;workbench.pauseAll();workbench.setLoading(true);
        final String name=file==null?"Imported JFS CSV":file.getName();
        new Thread(()->{
            try(InputStream in=file==null?getContentResolver().openInputStream(uri):new FileInputStream(file)){
                LiveDataModel.Session session=LiveDataModel.read(in);
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    graphLoading=false;
                    if(recording){workbench.setLoading(false);toast("Stop the active recorder before opening playback");return;}
                    workbench.load(session,name);showTab(GRAPHS);
                });
            }catch(Exception e){
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing())return;
                    graphLoading=false;workbench.setLoading(false);toast("CSV could not be opened: "+e.getMessage());
                });
            }
        },"JFS-csv-read").start();
    }
    private File pendingGraphFile(){return new File(getCacheDir(),"pending_graph_export.csv");}
    private void clearPendingGraphExport(){File f=pendingGraphFile();if(f.exists()&&!f.delete())toast("Temporary export remains in app cache");}
    private void exportGraphCsv(String contents){
        if(recording){toast("Stop the recorder before exporting");return;}
        File f=pendingGraphFile();
        try(OutputStream out=new FileOutputStream(f)){out.write(("\uFEFF"+contents).getBytes(StandardCharsets.UTF_8));}
        catch(IOException e){clearPendingGraphExport();toast("Could not prepare CSV: "+e.getMessage());return;}
        Intent p=new Intent(Intent.ACTION_CREATE_DOCUMENT);p.setType("text/csv");p.addCategory(Intent.CATEGORY_OPENABLE);
        p.putExtra(Intent.EXTRA_TITLE,"JFS_Graph_"+new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.US).format(new Date())+".csv");
        try{startActivityForResult(p,EXPORT_GRAPH);}catch(RuntimeException e){clearPendingGraphExport();toast("File picker unavailable");}
    }
    private void finishGraphExport(Uri uri)throws IOException{
        File f=pendingGraphFile();
        if(!f.isFile())throw new IOException("Prepared graph export is no longer available");
        try(InputStream in=new FileInputStream(f);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
            if(out==null)throw new IOException("Destination not writable");
            byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
        }finally{clearPendingGraphExport();}
        toast("Graph CSV exported");
    }
    private void hardware(){
        heading("Hardware explorer");hint("Identity and capabilities reported by Android");
        LinearLayout id=card("DEVICE IDENTITY");
        String soc=Build.VERSION.SDK_INT>=31?Build.SOC_MANUFACTURER+" "+Build.SOC_MODEL:Build.HARDWARE;
        android.view.Display display=getWindowManager().getDefaultDisplay();android.view.Display.Mode mode=display.getMode();
        body(id,Build.MANUFACTURER+" "+Build.MODEL+"\nDevice: "+Build.DEVICE+"\nBoard: "+Build.BOARD+"\nSoC: "+soc+"\nAndroid "+Build.VERSION.RELEASE+" / API "+Build.VERSION.SDK_INT+"\nFirmware: "+Build.DISPLAY+"\nPatch: "+Build.VERSION.SECURITY_PATCH+"\nKernel: "+System.getProperty("os.version")+"\nABI: "+String.join(", ",Build.SUPPORTED_ABIS)+"\nDisplay mode: "+mode.getPhysicalWidth()+" × "+mode.getPhysicalHeight()+" / "+fmt(mode.getRefreshRate(),1)+" Hz");
        gpuText=body(card("GRAPHICS / EGL"),gpu);
        LinearLayout features=card("ANDROID FEATURE FLAGS");
        PackageManager featuresPm=getPackageManager();
        for(String feature:new String[]{"android.hardware.camera.any","android.hardware.camera.capability.raw","android.hardware.bluetooth_le","android.hardware.nfc","android.hardware.fingerprint","android.hardware.location.gps","android.hardware.vulkan.compute","android.hardware.usb.host"}){
            body(features,feature.replace("android.hardware.","")+"  ·  "+(featuresPm.hasSystemFeature(feature)?"Reported":"Not reported"));
        }
        LinearLayout inventory=card("ANDROID SENSOR INVENTORY");
        if(sm==null)body(inventory,"Sensor service unavailable");
        else for(Sensor s:sm.getSensorList(Sensor.TYPE_ALL)){
            TextView row=body(inventory,s.getName()+" • "+s.getVendor()+"\n"+s.getStringType()+" · range "+fmt(s.getMaximumRange(),2)+" · resolution "+fmt(s.getResolution(),4));
            row.setPadding(0,0,0,dp(8));
        }
        LinearLayout u=card("USB DEVICE EXPLORER");
        body(u,usbInventory());
        button(u,"Refresh attached USB devices",()->showTab(2));
        hint("Enumeration only: no USB permission request, endpoint reads/writes, or vehicle communications. A missing host driver or device protocol can still prevent communication.");
    }
    private String usbInventory(){
        if(usb==null)return "USB service unavailable";
        StringBuilder b=new StringBuilder();
        b.append(getPackageManager().hasSystemFeature(PackageManager.FEATURE_USB_HOST)?"USB host feature present":"USB host feature not reported");
        try{
            Map<String,UsbDevice> dev=usb.getDeviceList();
            b.append("\nAttached peripherals: ").append(dev.size());
            for(UsbDevice d:dev.values()){
                b.append(String.format(Locale.US,"\n\nVID %04X   PID %04X",d.getVendorId(),d.getProductId()));
                b.append("\nClass ").append(d.getDeviceClass()).append(" / subclass ").append(d.getDeviceSubclass()).append(" / protocol ").append(d.getDeviceProtocol());
                for(int i=0;i<d.getInterfaceCount();i++){
                    UsbInterface f=d.getInterface(i);
                    b.append("\n  Interface ").append(f.getId()).append(" · class ").append(f.getInterfaceClass()).append("/").append(f.getInterfaceSubclass()).append("/").append(f.getInterfaceProtocol());
                    for(int j=0;j<f.getEndpointCount();j++){UsbEndpoint ep=f.getEndpoint(j);b.append(String.format(Locale.US,"\n    %s 0x%02X · type %d · %d bytes",ep.getDirection()==UsbConstants.USB_DIR_IN?"IN":"OUT",ep.getAddress(),ep.getType(),ep.getMaxPacketSize()));}
                }
            }
        }catch(Exception e){b.append("\nEnumeration unavailable: ").append(e.getClass().getSimpleName());}
        return b.toString();
    }
    private void testLab(){
        heading("Interactive hardware tests");hint("User-initiated tests only. Results are observational, not automatic pass/fail certifications.");
        LinearLayout t=card("TOUCHSCREEN");
        body(t,"Trace your finger across the grid. A cell turns teal when touched; test the visible area, not system-reserved edges.");
        TouchGrid g=new TouchGrid();activeTouchGrid=g;t.addView(g,new LinearLayout.LayoutParams(-1,dp(320)));button(t,"Reset grid",g::reset);
        LinearLayout d=card("DISPLAY");
        body(d,"Tap a solid color and visually inspect the active display area. Tap the color screen to close.");
        for(int c:new int[]{Color.RED,Color.GREEN,Color.BLUE,Color.WHITE,Color.BLACK}){
            final int color=c;String name=c==Color.RED?"Red":c==Color.GREEN?"Green":c==Color.BLUE?"Blue":c==Color.WHITE?"White":"Black";
            button(d,name+" test",()->colorTest(color));
        }
        LinearLayout a=card("AUDIO & HAPTICS");
        body(a,"Keep media volume low. Audio follows the current media output route; it is not forced to the built-in speaker.");
        button(a,"Play brief test tone",()->{
            try{if(tone!=null)tone.release();tone=new ToneGenerator(AudioManager.STREAM_MUSIC,15);tone.startTone(ToneGenerator.TONE_PROP_BEEP,350);}
            catch(Exception ex){toast("Audio test unavailable");}
        });
        button(a,"Vibrate · 150 ms",()->{
            try{
                Vibrator v;
                if(Build.VERSION.SDK_INT>=31)v=((VibratorManager)getSystemService(VIBRATOR_MANAGER_SERVICE)).getDefaultVibrator();
                else v=(Vibrator)getSystemService(VIBRATOR_SERVICE);
                if(v==null||!v.hasVibrator()){toast("No vibration motor detected");return;}
                v.vibrate(VibrationEffect.createOneShot(150,VibrationEffect.DEFAULT_AMPLITUDE));
                toast(v.hasAmplitudeControl()?"Amplitude control supported":"Standard vibration");
            }catch(Exception ex){toast("Vibration unavailable");}
        });
    }
    private void colorTest(int color){
        Dialog d=new Dialog(this,android.R.style.Theme_Material_NoActionBar);
        View v=new View(this);v.setBackgroundColor(color);v.setContentDescription("Display color test; tap to close");
        v.setOnClickListener(w->d.dismiss());d.setContentView(v);d.show();
        Window win=d.getWindow();if(win!=null){win.setLayout(-1,-1);win.setStatusBarColor(color);win.setNavigationBarColor(color);}
    }
    private void recorder(){
        heading("Data recorder");hint("One sample per second target (~1 Hz). Foreground only. Records actual phone data, not graph playback. Maximum 3,600 samples per session.");
        LinearLayout b=card("SESSION");
        recorderText=body(b,recordNote);
        button(b,"Start new recording",()->{
            if(recording){toast("A session is already running");return;}
            csv=new StringBuilder("\uFEFFtimestamp_utc,elapsed_ms,battery_percent,voltage_v,battery_temp_c,current_ma,charge_mah,available_ram_mib,storage_free_gib,cpu_total_percent,accel_x_m_s2,accel_y_m_s2,accel_z_m_s2,accel_age_ms,gyro_x_rad_s,gyro_y_rad_s,gyro_z_rad_s,gyro_age_ms,magnetic_x_ut,magnetic_y_ut,magnetic_z_ut,mag_age_ms,pressure_hpa,pressure_age_ms,light_lux,light_age_ms,proximity_cm,proximity_age_ms,inclination_deg,magnetic_heading_deg,total_accel_g,linear_accel_g,altitude_reference_hpa,relative_altitude_m"+BatteryTelemetry.CSV_HEADER+"\n");
            sampleCount=0;startElapsed=SystemClock.elapsedRealtime();
            sessionName="JFS_"+new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.US).format(new Date())+".csv";
            recording=true;recordNote="Recording";restartPolling();timer.removeCallbacks(recordTick);timer.post(recordTick);refresh();
        });
        button(b,"Stop & save session",()->{
            if(!recording){toast("No active recording");return;}
            stopRecording("Saved");showTab(4);
        });
        button(b,"Play selected CSV",()->{
            if(recording){toast("Stop recording before playback");return;}
            if(selectedSession==null||!selectedSession.isFile()){toast("Select a saved session first");return;}
            loadGraphFile(selectedSession,null);
        });
        button(b,"Export selected CSV",()->{
            if(recording){toast("Stop the recording before exporting");return;}
            if(selectedSession==null||!selectedSession.isFile()){toast("Select a saved session first");return;}
            Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);intent.setType("text/csv");intent.addCategory(Intent.CATEGORY_OPENABLE);intent.putExtra(Intent.EXTRA_TITLE,selectedSession.getName());startActivityForResult(intent,EXPORT);
        });
        LinearLayout history=card("SAVED SESSIONS · APP PRIVATE STORAGE");
        File[] list=sessionDir().listFiles((dir,name)->name.endsWith(".csv"));
        if(list==null||list.length==0)body(history,"No saved sessions yet.");
        else{
            Arrays.sort(list,(a,c)->Long.compare(c.lastModified(),a.lastModified()));
            for(File f:list)button(history,(f.equals(selectedSession)?"✓ ":"")+f.getName()+" · "+f.length()+" B",()->{selectedSession=f;recordNote="Selected "+f.getName();showTab(4);});
        }
        button(history,"Delete selected saved session",()->{
            if(selectedSession==null){toast("Select a session");return;}
            new AlertDialog.Builder(this).setTitle("Delete app-generated session?").setMessage(selectedSession.getName()).setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{
                if(selectedSession.delete()){recordNote="Deleted selected session";selectedSession=null;}else recordNote="Delete failed";showTab(4);
            }).show();
        });
        hint("Empty measurement fields in CSV mean unavailable. Sensor ages distinguish event recency. A new APK installation and recording do write app and system data; do not install on an evidence device until preservation is complete.");
    }
    private File sessionDir(){File d=new File(getFilesDir(),"sessions");if(!d.exists())d.mkdirs();return d;}
    private void appendSample(){
        StringBuilder row=new StringBuilder(utc()).append(',').append(SystemClock.elapsedRealtime()-startElapsed);
        for(double v:new double[]{snap.battery,snap.voltage,snap.temp,snap.current,snap.charge,snap.memAvailable/1048576,snap.diskFree/1073741824,snap.overallCpu})number(row,v);
        for(int type:new int[]{Sensor.TYPE_ACCELEROMETER,Sensor.TYPE_GYROSCOPE,Sensor.TYPE_MAGNETIC_FIELD}){
            for(int j=0;j<3;j++)number(row,value(type,j));number(row,ageMs(type));
        }
        for(int type:new int[]{Sensor.TYPE_PRESSURE,Sensor.TYPE_LIGHT,Sensor.TYPE_PROXIMITY}){number(row,value(type,0));number(row,ageMs(type));}
        number(row,inclination());number(row,headingMag());number(row,magnitude(Sensor.TYPE_ACCELEROMETER)/9.80665);number(row,magnitude(Sensor.TYPE_LINEAR_ACCELERATION)/9.80665);number(row,pressureRef);number(row,DiagnosticMath.relativeAltitude(value(Sensor.TYPE_PRESSURE,0),pressureRef));row.append(BatteryTelemetry.metadata(snap.currentRaw,snap.currentMode));csv.append(row).append('\n');sampleCount++;
        if(sampleCount>=MAX_SAMPLES){stopRecording("Sample limit reached");if(tab==4)showTab(4);}
    }
    private void number(StringBuilder b,double v){b.append(',');if(Double.isFinite(v))b.append(String.format(Locale.US,"%.4f",v));}
    private String utc(){SimpleDateFormat s=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US);s.setTimeZone(TimeZone.getTimeZone("UTC"));return s.format(new Date());}
    private void stopRecording(String why){
        recording=false;timer.removeCallbacks(recordTick);
        try{
            File f=new File(sessionDir(),sessionName), tmp=new File(sessionDir(),sessionName+".tmp");
            try(OutputStream out=new FileOutputStream(tmp)){out.write(csv.toString().getBytes(StandardCharsets.UTF_8));}
            if(!tmp.renameTo(f))throw new IOException("Commit failed");selectedSession=f;
            recordNote=why+" · "+sampleCount+" samples";
        }catch(Exception e){recordNote="Could not save session: "+e.getMessage();}
        refresh();
    }
    private void adbPage(){
        heading("ADB-assisted diagnostics");hint("PC-captured snapshot • imported text only, not live readings");
        LinearLayout b=card("IMPORT");
        body(b,"Use tools/Capture-ADB-Diagnostics.ps1 on your trusted Windows PC. Transfer the optional TXT file to a test phone, then select it here. No ADB service, elevated permission or network connection is opened by this app.");
        button(b,"Import diagnostic TXT",()->{
            if(recording){toast("Stop the recording before importing");return;}
            Intent p=new Intent(Intent.ACTION_OPEN_DOCUMENT);p.setType("text/plain");p.addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(p,IMPORT);
        });
        button(b,"Clear imported view",()->{imported="";showTab(5);});
        body(card("IMPORTED / STATIC"),imported.isEmpty()?"No capture imported.":imported);
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK||data==null||data.getData()==null){
            if(request==EXPORT_HEALTH||request==EXPORT_HEALTH_CSV)pendingHealthExport="";
            if(request==EXPORT_GRAPH)clearPendingGraphExport();
            if(request==EXPORT_SERVICE_TXT||request==EXPORT_SERVICE_CSV)pendingServiceExport="";
            return;
        }
        Uri uri=data.getData();
        try{
            if(request==IMPORT){
                try(InputStream in=getContentResolver().openInputStream(uri)){
                    if(in==null)throw new IOException("File unavailable");
                    ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n,remaining=131072;
                    while(remaining>0&&(n=in.read(buf,0,Math.min(buf.length,remaining)))!=-1){out.write(buf,0,n);remaining-=n;}
                    imported=out.toString("UTF-8");if(remaining==0&&in.read()!=-1)imported+="\n[Preview truncated at 128 KiB]";
                }showTab(5);
            }else if(request==IMPORT_GRAPH){
                loadGraphFile(null,uri);
            }else if(request==EXPORT_GRAPH){
                finishGraphExport(uri);
            }else if((request==EXPORT_HEALTH||request==EXPORT_HEALTH_CSV)&&!pendingHealthExport.isEmpty()){
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("Destination not writable");
                    out.write(((request==EXPORT_HEALTH_CSV?"\uFEFF":"")+pendingHealthExport).getBytes(StandardCharsets.UTF_8));
                }pendingHealthExport="";toast("Health scan exported");
            }else if((request==EXPORT_SERVICE_TXT||request==EXPORT_SERVICE_CSV)&&!pendingServiceExport.isEmpty()){
                try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("Destination not writable");
                    out.write(((request==EXPORT_SERVICE_CSV?"\uFEFF":"")+pendingServiceExport).getBytes(StandardCharsets.UTF_8));
                }pendingServiceExport="";toast("Service report exported");
            }else if(request==EXPORT&&selectedSession!=null&&selectedSession.isFile()){
                try(InputStream in=new FileInputStream(selectedSession);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("Destination not writable");
                    byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
                }toast("CSV exported");
            }
        }catch(Exception e){if(request==EXPORT_HEALTH||request==EXPORT_HEALTH_CSV)pendingHealthExport="";if(request==EXPORT_SERVICE_TXT||request==EXPORT_SERVICE_CSV)pendingServiceExport="";toast("File operation failed: "+e.getMessage());}
    }

    private Snapshot collect(){
        Snapshot s=new Snapshot();
        Intent b=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if(b!=null){
            int level=b.getIntExtra(BatteryManager.EXTRA_LEVEL,-1), scale=b.getIntExtra(BatteryManager.EXTRA_SCALE,-1);
            if(level>=0&&scale>0&&level<=scale)s.battery=100.0*level/scale;
            int mv=b.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1);if(mv>0)s.voltage=mv/1000.0;
            int t=b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);if(t!=Integer.MIN_VALUE)s.temp=t/10.0;
            int p=b.getIntExtra(BatteryManager.EXTRA_PLUGGED,0);
            s.plugged=p==0?"Unplugged":((p&BatteryManager.BATTERY_PLUGGED_USB)!=0?"USB":(p&BatteryManager.BATTERY_PLUGGED_AC)!=0?"AC":(p&BatteryManager.BATTERY_PLUGGED_WIRELESS)!=0?"Wireless":"External");
            switch(b.getIntExtra(BatteryManager.EXTRA_STATUS,0)){case BatteryManager.BATTERY_STATUS_CHARGING:s.batteryState="Charging";break;case BatteryManager.BATTERY_STATUS_DISCHARGING:s.batteryState="Discharging";break;case BatteryManager.BATTERY_STATUS_FULL:s.batteryState="Full";break;case BatteryManager.BATTERY_STATUS_NOT_CHARGING:s.batteryState="Not charging";break;default:break;}
            s.healthCode=b.getIntExtra(BatteryManager.EXTRA_HEALTH,-1);
            switch(s.healthCode){case BatteryManager.BATTERY_HEALTH_GOOD:s.health="Good (reported status, not capacity health)";break;case BatteryManager.BATTERY_HEALTH_OVERHEAT:s.health="Overheat";break;case BatteryManager.BATTERY_HEALTH_COLD:s.health="Cold";break;case BatteryManager.BATTERY_HEALTH_DEAD:s.health="Dead";break;case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE:s.health="Overvoltage";break;case BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE:s.health="Unspecified failure";break;default:break;}
        }
        s.currentMode=currentMode;
        if(bm!=null){
            try{s.apiRaw=BatteryTelemetry.rawApi(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW));}catch(RuntimeException ignored){}
            try{s.apiAverageRaw=BatteryTelemetry.rawApi(bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE));}catch(RuntimeException ignored){}
            try{int c=bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);if(c!=Integer.MIN_VALUE&&c>=0)s.charge=c/1000.0;}catch(RuntimeException ignored){}
        }
        s.currentRaw=currentMode==BatteryTelemetry.Mode.SAMSUNG_SYSFS_UA?BatteryTelemetry.parseRaw(read(BAT_PATH+"batt_current_ua_now")):s.apiRaw;
        double avgRaw=currentMode==BatteryTelemetry.Mode.SAMSUNG_SYSFS_UA?BatteryTelemetry.parseRaw(read(BAT_PATH+"batt_current_ua_avg")):s.apiAverageRaw;
        s.current=BatteryTelemetry.normalize(s.currentRaw,currentMode);s.average=BatteryTelemetry.normalize(avgRaw,currentMode);
        if(am!=null){ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();am.getMemoryInfo(m);s.memTotal=m.totalMem;s.memAvailable=m.availMem;s.memoryThreshold=m.threshold;s.lowMemory=m.lowMemory;s.memoryReported=Double.isFinite(DiagnosticMath.availablePercent(m.availMem,m.totalMem));}
        try{StatFs f=new StatFs(getFilesDir().getAbsolutePath());s.diskFree=f.getAvailableBytes();s.diskTotal=f.getTotalBytes();}catch(Exception ignored){}
        if(pm!=null&&Build.VERSION.SDK_INT>=29){
            int v=pm.getCurrentThermalStatus();s.thermalCode=v;String[] names={"None","Light","Moderate","Severe","Critical","Emergency","Shutdown"};s.thermal=v>=0&&v<names.length?names[v]:"Status "+v;
        }
        if(pm!=null){s.powerSaver=pm.isPowerSaveMode();s.powerStateKnown=true;}
        clocks.clear();
        for(int core:coreIds){String x=read("/sys/devices/system/cpu/cpu"+core+"/cpufreq/scaling_cur_freq");try{double n=Double.parseDouble(x);if(n>0)clocks.put(core,n/1000);}catch(Exception ignored){}}
        cpuLoad.clear();
        TreeMap<Integer,long[]> counters=new TreeMap<>();
        try(BufferedReader r=new BufferedReader(new FileReader("/proc/stat"))){
            String ln;while((ln=r.readLine())!=null){
                String[] p=ln.trim().split("\\s+");if(!p[0].matches("cpu[0-9]*"))break;if(p.length<5)continue;
                int key=p[0].equals("cpu")?-1:Integer.parseInt(p[0].substring(3));
                long total=0;for(int i=1;i<=8&&i<p.length;i++)total+=Long.parseLong(p[i]);
                long idle=Long.parseLong(p[4])+(p.length>5?Long.parseLong(p[5]):0);
                counters.put(key,new long[]{total-idle,total});
            }
        }catch(Exception ignored){counters.clear();}
        for(Map.Entry<Integer,long[]> e:counters.entrySet()){
            long[] old=previousCpu.get(e.getKey()), now=e.getValue();if(old==null)continue;
            long active=now[0]-old[0], total=now[1]-old[1];
            if(total>0&&active>=0&&active<=total){double val=DiagnosticMath.cpuPercent(active,total);if(e.getKey()==-1)s.overallCpu=val;else cpuLoad.put(e.getKey(),val);}
        }
        previousCpu.clear();previousCpu.putAll(counters);s.sampledElapsed=SystemClock.elapsedRealtime();s.sampledWall=System.currentTimeMillis();return s;
    }
    private String read(String file){
        try(BufferedReader r=new BufferedReader(new FileReader(file))){String x=r.readLine();return x==null?"":x.trim();}catch(Exception e){return "";}
    }
    private void refresh(){
        if(status!=null)status.setText("v0.3.1  •  "+(foreground?"LIVE / "+PROFILES[profile]:"PAUSED")+"  •  "+(recording?"REC "+sampleCount:"LOCAL / OFFLINE"));
        if(dashSummary!=null)dashSummary.setText("Uptime: "+uptime(snap.sampledElapsed)+"\nSnapshot: "+(snap.sampledWall>0?new SimpleDateFormat("HH:mm:ss.SSS",Locale.US).format(new Date(snap.sampledWall)):"N/A")+" local\nAndroid battery saver: "+(snap.powerStateKnown?(snap.powerSaver?"On":"Off"):"N/A"));
        if(dashHealth!=null){
            DiagnosticMath.Check[] checks=systemChecks();
            dashHealth.setText(checkSummary(checks));
            dashHealth.setTextColor(Arrays.asList(checks).contains(DiagnosticMath.Check.ATTENTION)?AMBER:TEXT);
        }
        refreshService();
        if(dashBattery!=null)dashBattery.setText(fmt(snap.battery,0)+" %    "+snap.batteryState+" / "+snap.plugged+"\nVoltage "+fmt(snap.voltage,3)+" V  •  Current "+fmt(snap.current,0)+" mA\nEstimated net battery power "+fmt(DiagnosticMath.batteryWatts(snap.voltage,snap.current),2)+" W (+ into battery; − out)\nBattery "+temperature(snap.temp)+"  •  Charge "+fmt(snap.charge,0)+" mAh\nCurrent source: "+snap.currentMode.label+"\nHealth: "+snap.health);
        setMeter(batteryBar,snap.battery);
        if(dashMemory!=null)dashMemory.setText("Available "+fmt(snap.memAvailable/1073741824,2)+" / "+fmt(snap.memTotal/1073741824,2)+" GiB ("+fmt(DiagnosticMath.availablePercent(snap.memAvailable,snap.memTotal),1)+" %)\nAndroid low-memory status: "+(snap.memoryReported?(snap.lowMemory?"Low":"Normal"):"N/A"));
        setMeter(ramBar,DiagnosticMath.availablePercent(snap.memAvailable,snap.memTotal));
        if(dashStorage!=null)dashStorage.setText("Available "+fmt(snap.diskFree/1073741824,1)+" / "+fmt(snap.diskTotal/1073741824,1)+" GiB ("+fmt(DiagnosticMath.availablePercent(snap.diskFree,snap.diskTotal),1)+" %)\nApp-data filesystem");
        setMeter(storageBar,DiagnosticMath.availablePercent(snap.diskFree,snap.diskTotal));
        if(dashThermal!=null)dashThermal.setText("Android thermal status: "+snap.thermal+"\nBattery sensor: "+temperature(snap.temp)+"\nIndividual CPU/GPU thermal HAL sensors: ADB capture only");
        if(dashCpu!=null){
            StringBuilder b=new StringBuilder("Aggregate load: ").append(fmt(snap.overallCpu,1)).append(" %\nCore frequency / sampled load");
            for(int i:coreIds)b.append("\nCPU ").append(i).append("   ").append(fmt(clocks.getOrDefault(i,Double.NaN),0)).append(" MHz   /   ").append(fmt(cpuLoad.getOrDefault(i,Double.NaN),1)).append(" %");
            if(clocks.isEmpty()||cpuLoad.isEmpty())b.append("\nN/A = restricted or not sampled. ADB snapshot can expose deeper counters.");
            dashCpu.setText(b);
        }
        refreshRecordingStatus();
    }
    private void refreshInstruments(){
        if(gauge!=null)gauge.invalidate();
        if(instrumentText!=null){
            instrumentText.setText("Inclination  "+fmt(inclination(),1)+"°  •  Magnetic heading  "+fmt(headingMag(),1)+"°\n"+
            accelerationAxes()+"\n"+
            tri("Gyroscope",Sensor.TYPE_GYROSCOPE,"rad/s")+"\n"+
            tri("Magnetic",Sensor.TYPE_MAGNETIC_FIELD,"µT")+"\n"+
            "Field strength  "+fmt(magnitude(Sensor.TYPE_MAGNETIC_FIELD),1)+" µT\n"+
            "Pressure  "+fmt(displayPressure(value(Sensor.TYPE_PRESSURE,0)),usUnits?4:2)+" "+pressureUnit()+" · age "+fmt(ageMs(Sensor.TYPE_PRESSURE)/1000,1)+" s"+"\n"+
            single("Ambient light",Sensor.TYPE_LIGHT,"lux")+"\n"+
            single("Proximity",Sensor.TYPE_PROXIMITY,"cm")+"\n"+
            "Total acceleration  "+fmt(magnitude(Sensor.TYPE_ACCELEROMETER)/9.80665,3)+" g · linear "+fmt(magnitude(Sensor.TYPE_LINEAR_ACCELERATION)/9.80665,3)+" g\n"+
            "Relative altitude  "+fmt(displayAltitude(DiagnosticMath.relativeAltitude(value(Sensor.TYPE_PRESSURE,0),pressureRef)),1)+" "+altitudeUnit()+" (reference "+fmt(displayPressure(pressureRef),usUnits?4:2)+" "+pressureUnit()+")");
        }
    }
    private void refreshRecordingStatus(){
        if(recorderText!=null)recorderText.setText(recording?"RECORDING   "+sampleCount+" / "+MAX_SAMPLES+" samples":recordNote+(selectedSession!=null?"\nSelected: "+selectedSession.getName():""));
    }
    private String tri(String name,int type,String unit){return name+"  ["+fmt(value(type,0),2)+", "+fmt(value(type,1),2)+", "+fmt(value(type,2),2)+"] "+unit+" · age "+fmt(ageMs(type)/1000,1)+" s";}
    private String single(String name,int type,String unit){return name+"  "+fmt(value(type,0),2)+" "+unit+" · age "+fmt(ageMs(type)/1000,1)+" s";}
    private double ageMs(int type){Reading r=readings.get(type);return r==null?Double.NaN:Math.max(0,(SystemClock.elapsedRealtimeNanos()-r.nanos)/1e6);}
    private double value(int type,int axis){Reading r=readings.get(type);return r==null||r.v.length<=axis?Double.NaN:r.v[axis];}
    private double magnitude(int type){double x=value(type,0),y=value(type,1),z=value(type,2);return Math.sqrt(x*x+y*y+z*z);}
    private double inclination(){
        double x=value(Sensor.TYPE_ACCELEROMETER,0),y=value(Sensor.TYPE_ACCELEROMETER,1),z=value(Sensor.TYPE_ACCELEROMETER,2);
        if(!Double.isFinite(x+y+z)||Math.sqrt(x*x+y*y+z*z)<0.1)return Double.NaN;
        return DiagnosticMath.inclination(x,y,z);
    }
    private double headingMag(){
        float[] m=new float[9],o=new float[3];Reading rot=readings.get(Sensor.TYPE_ROTATION_VECTOR);
        try{
            if(rot!=null){SensorManager.getRotationMatrixFromVector(m,rot.v);}
            else{
                Reading a=readings.get(Sensor.TYPE_ACCELEROMETER),b=readings.get(Sensor.TYPE_MAGNETIC_FIELD);
                if(a==null||b==null||!SensorManager.getRotationMatrix(m,null,a.v,b.v))return Double.NaN;
            }
            SensorManager.getOrientation(m,o);return (Math.toDegrees(o[0])+360)%360;
        }catch(Exception e){return Double.NaN;}
    }
    private double metric(int x){
        switch(x){case 0:case 1:case 2:return displayAcceleration(value(Sensor.TYPE_ACCELEROMETER,x));
        case 3:return inclination();case 4:return value(Sensor.TYPE_GYROSCOPE,0);case 5:return magnitude(Sensor.TYPE_MAGNETIC_FIELD);
        case 6:return displayPressure(value(Sensor.TYPE_PRESSURE,0));case 7:return value(Sensor.TYPE_LIGHT,0);case 8:return value(Sensor.TYPE_PROXIMITY,0);
        case 9:return snap.voltage;case 10:return displayTemperature(snap.temp);case 11:return snap.current;case 12:return magnitude(Sensor.TYPE_ACCELEROMETER)/9.80665;case 13:return magnitude(Sensor.TYPE_LINEAR_ACCELERATION)/9.80665;default:return displayAltitude(DiagnosticMath.relativeAltitude(value(Sensor.TYPE_PRESSURE,0),pressureRef));}
    }
    private double displayTemperature(double c){return usUnits?DiagnosticMath.fahrenheit(c):c;}
    private double displayPressure(double hpa){return usUnits?DiagnosticMath.inchesHg(hpa):hpa;}
    private double displayAltitude(double m){return usUnits?DiagnosticMath.feet(m):m;}
    private double displayAcceleration(double a){return accelerationG?a/9.80665:a;}
    private String pressureUnit(){return usUnits?"inHg":"hPa";}
    private String altitudeUnit(){return usUnits?"ft":"m";}
    private String temperature(double c){return fmt(displayTemperature(c),1)+" "+(usUnits?"°F":"°C");}
    private String accelerationAxes(){
        return "Acceleration  ["+fmt(displayAcceleration(value(Sensor.TYPE_ACCELEROMETER,0)),3)+", "+fmt(displayAcceleration(value(Sensor.TYPE_ACCELEROMETER,1)),3)+", "+fmt(displayAcceleration(value(Sensor.TYPE_ACCELEROMETER,2)),3)+"] "+(accelerationG?"g":"m/s²")+" · age "+fmt(ageMs(Sensor.TYPE_ACCELEROMETER)/1000,1)+" s";
    }
    private String[] displayMetrics(){
        String[] names=metrics.clone();
        if(accelerationG)for(int i=0;i<3;i++)names[i]=names[i].replace("m/s²","g");
        names[6]="Pressure ("+pressureUnit()+")";names[10]="Battery temperature ("+(usUnits?"°F":"°C")+")";names[14]="Relative altitude ("+altitudeUnit()+")";
        return names;
    }
    private String uptime(long ms){
        if(ms<0)return "N/A";long sec=ms/1000;
        return String.format(Locale.US,"%dd %02dh %02dm %02ds",sec/86400,(sec/3600)%24,(sec/60)%60,sec%60);
    }
    private DiagnosticMath.Check[] systemChecks(){
        boolean batteryKnown=snap.healthCode==BatteryManager.BATTERY_HEALTH_GOOD||
            snap.healthCode==BatteryManager.BATTERY_HEALTH_OVERHEAT||snap.healthCode==BatteryManager.BATTERY_HEALTH_COLD||
            snap.healthCode==BatteryManager.BATTERY_HEALTH_DEAD||snap.healthCode==BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE||
            snap.healthCode==BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE;
        return new DiagnosticMath.Check[]{
            DiagnosticMath.reportedCheck(batteryKnown,snap.healthCode!=BatteryManager.BATTERY_HEALTH_GOOD),
            DiagnosticMath.reportedCheck(snap.thermalCode>=0&&snap.thermalCode<=6,snap.thermalCode>0),
            DiagnosticMath.reportedCheck(snap.memoryReported,snap.lowMemory),
            DiagnosticMath.storageCheck(snap.diskFree,snap.diskTotal)
        };
    }
    private String checkSummary(DiagnosticMath.Check[] checks){
        int pass=0,warn=0,unknown=0;
        for(DiagnosticMath.Check c:checks){switch(c){case PASS:pass++;break;case ATTENTION:warn++;break;case UNAVAILABLE:unknown++;break;}}
        return pass+" pass  •  "+warn+" attention  •  "+unknown+" unavailable";
    }
    private void healthLine(StringBuilder b,DiagnosticMath.Check result,String name,String detail){
        b.append(result).append(" — ").append(name).append("\n").append(detail).append("\n\n");
    }
    private String makeHealthReport(String scanUtc){
        DiagnosticMath.Check[] checks=systemChecks();
        StringBuilder b=new StringBuilder("JFS ANDROID HEALTH SCAN v0.3.1\n")
            .append(scanUtc).append(" UTC\n").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(" / Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
            .append("Uptime: ").append(uptime(snap.sampledElapsed)).append("\n")
            .append(checkSummary(checks)).append("\n\n");
        healthLine(b,checks[0],"Battery reported health",snap.health+"; charge "+fmt(snap.battery,0)+" %, "+fmt(snap.voltage,3)+" V, "+temperature(snap.temp)+". Not a capacity or wear measurement.");
        healthLine(b,checks[1],"Android thermal status",snap.thermal+"; status above None flags reported thermal mitigation, not a diagnosed component fault.");
        healthLine(b,checks[2],"Memory pressure","Android lowMemory: "+(snap.memoryReported?(snap.lowMemory?"true":"false"):"N/A")+". Available "+fmt(snap.memAvailable/1048576,0)+" MiB; Android threshold "+fmt(snap.memoryThreshold/1048576,0)+" MiB.");
        healthLine(b,checks[3],"App-data filesystem space","Available "+fmt(snap.diskFree/1073741824,2)+" GiB ("+fmt(DiagnosticMath.availablePercent(snap.diskFree,snap.diskTotal),1)+" %). JFS advisory: below 1 GiB OR below 5% free; not Android's low-storage flag.");
        b.append("SENSOR OBSERVATIONS (not scored)\n");
        for(int type:supportedTypes){
            Sensor sensor=sensors.get(type);Reading r=readings.get(type);
            if(sensor==null){b.append(sensorTypeName(type)).append(": not reported\n");continue;}
            boolean finite=r!=null&&r.v.length>0;
            if(r!=null)for(float value:r.v)if(!Float.isFinite(value))finite=false;
            b.append(sensor.getName()).append(": ");
            if(!Boolean.TRUE.equals(sensorRegistered.get(type)))b.append("registration unavailable");
            else if(!finite)b.append("no valid event observed yet");
            else b.append("event observed; age ").append(fmt(ageMs(type)/1000,2)).append(" s");
            b.append('\n');
        }
        b.append("\nOptional or on-change sensors can be absent or quiet without being defective. Event observations do not establish accuracy. CPU clocks/load are best-effort; ADB-only and missing data are not fault codes. This scan does not test cameras, RF, storage integrity, or battery capacity.");
        return b.toString();
    }
    private void healthCsvRow(StringBuilder b,String time,String category,String item,String result,String value,String unit,String detail){
        String[] fields={time,Build.MODEL,Build.VERSION.RELEASE,category,item,result,value,unit,detail};
        for(int i=0;i<fields.length;i++){if(i>0)b.append(',');b.append(LiveDataModel.csvCell(fields[i]));}b.append('\n');
    }
    private String decimalCsv(double value){return Double.isFinite(value)?Double.toString(value):"";}
    private String makeHealthCsv(String scanUtc){
        StringBuilder b=new StringBuilder("timestamp_utc,device_model,android_version,category,item,result,value,unit,detail\n");
        DiagnosticMath.Check[] checks=systemChecks();
        healthCsvRow(b,scanUtc,"System","Battery health",checks[0].name(),snap.health,"","Android reported status; not capacity health");
        healthCsvRow(b,scanUtc,"System","Battery charge","INFO",decimalCsv(snap.battery),"%","");
        healthCsvRow(b,scanUtc,"System","Battery voltage","INFO",decimalCsv(snap.voltage),"V","");
        healthCsvRow(b,scanUtc,"System","Battery temperature","INFO",decimalCsv(snap.temp),"°C","");
        healthCsvRow(b,scanUtc,"System","Thermal status",checks[1].name(),snap.thermal,"","Android reported mitigation");
        healthCsvRow(b,scanUtc,"System","Memory pressure",checks[2].name(),decimalCsv(snap.memAvailable/1048576),"MiB","Android threshold MiB: "+decimalCsv(snap.memoryThreshold/1048576));
        healthCsvRow(b,scanUtc,"System","App-data storage",checks[3].name(),decimalCsv(snap.diskFree/1073741824),"GiB","JFS advisory below 1 GiB or 5% free");
        healthCsvRow(b,scanUtc,"System","Storage available","INFO",decimalCsv(DiagnosticMath.availablePercent(snap.diskFree,snap.diskTotal)),"%","");
        for(int type:supportedTypes){
            Sensor sensor=sensors.get(type);Reading r=readings.get(type);
            boolean valid=r!=null&&r.v.length>0;
            if(r!=null)for(float v:r.v)if(!Float.isFinite(v))valid=false;
            String state=sensor==null?"NOT_REPORTED":!Boolean.TRUE.equals(sensorRegistered.get(type))?"REGISTRATION_UNAVAILABLE":valid?"EVENT_OBSERVED":"NO_VALID_EVENT";
            healthCsvRow(b,scanUtc,"Sensor observation",sensor==null?sensorTypeName(type):sensor.getName(),state,valid&&sensor!=null&&Boolean.TRUE.equals(sensorRegistered.get(type))?decimalCsv(ageMs(type)/1000):"","s","Event age; not scored");
        }
        return b.toString();
    }
    private String sensorTypeName(int type){
        switch(type){case Sensor.TYPE_ACCELEROMETER:return "Accelerometer";case Sensor.TYPE_GYROSCOPE:return "Gyroscope";case Sensor.TYPE_MAGNETIC_FIELD:return "Magnetic field";case Sensor.TYPE_LIGHT:return "Ambient light";case Sensor.TYPE_PRESSURE:return "Pressure";case Sensor.TYPE_PROXIMITY:return "Proximity";case Sensor.TYPE_ROTATION_VECTOR:return "Rotation vector";case Sensor.TYPE_GRAVITY:return "Gravity";case Sensor.TYPE_LINEAR_ACCELERATION:return "Linear acceleration";default:return "Sensor "+type;}
    }
    private String fmt(double v,int decimals){return Double.isFinite(v)?String.format(Locale.US,"%."+decimals+"f",v):"N/A";}
    private void toast(String text){Toast.makeText(this,text,Toast.LENGTH_SHORT).show();}
    private String queryGpu(){
        EGLDisplay d=EGL14.EGL_NO_DISPLAY;EGLContext c=EGL14.EGL_NO_CONTEXT;EGLSurface s=EGL14.EGL_NO_SURFACE;
        try{
            d=EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);int[] ver=new int[2];if(!EGL14.eglInitialize(d,ver,0,ver,1))return "EGL unavailable";
            int[] attrs={EGL14.EGL_RENDERABLE_TYPE,EGL14.EGL_OPENGL_ES2_BIT,EGL14.EGL_SURFACE_TYPE,EGL14.EGL_PBUFFER_BIT,EGL14.EGL_RED_SIZE,8,EGL14.EGL_GREEN_SIZE,8,EGL14.EGL_BLUE_SIZE,8,EGL14.EGL_NONE};
            EGLConfig[] cfg=new EGLConfig[1];int[] n=new int[1];if(!EGL14.eglChooseConfig(d,attrs,0,cfg,0,1,n,0)||n[0]==0)return "EGL configuration unavailable";
            c=EGL14.eglCreateContext(d,cfg[0],EGL14.EGL_NO_CONTEXT,new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION,2,EGL14.EGL_NONE},0);
            s=EGL14.eglCreatePbufferSurface(d,cfg[0],new int[]{EGL14.EGL_WIDTH,1,EGL14.EGL_HEIGHT,1,EGL14.EGL_NONE},0);
            if(!EGL14.eglMakeCurrent(d,s,s,c))return "EGL context unavailable";
            return "Renderer: "+GLES20.glGetString(GLES20.GL_RENDERER)+"\nVendor: "+GLES20.glGetString(GLES20.GL_VENDOR)+"\nContext version: "+GLES20.glGetString(GLES20.GL_VERSION)+"\nEGL "+ver[0]+"."+ver[1];
        }catch(Exception e){return "GPU identity unavailable";}
        finally{
            try{if(d!=EGL14.EGL_NO_DISPLAY){EGL14.eglMakeCurrent(d,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_SURFACE,EGL14.EGL_NO_CONTEXT);
                if(s!=EGL14.EGL_NO_SURFACE)EGL14.eglDestroySurface(d,s);if(c!=EGL14.EGL_NO_CONTEXT)EGL14.eglDestroyContext(d,c);EGL14.eglTerminate(d);}}catch(Exception ignored){}
        }
    }

    private class Gauge extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Gauge(){super(MainActivity.this);setContentDescription("Magnetic compass and inclination gauge; numeric values below");}
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);float w=getWidth(),h=getHeight(),r=Math.min(w/4.8f,h*.34f),cy=h*.45f;
            float lx=w*.25f,rx=w*.75f;
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(dp(2));p.setColor(BORDER);c.drawCircle(lx,cy,r,p);c.drawCircle(rx,cy,r,p);
            p.setStyle(Paint.Style.FILL);p.setTextSize(dp(13));p.setTextAlign(Paint.Align.CENTER);p.setColor(MUTED);
            c.drawText("N",lx,cy-r-dp(5),p);c.drawText("E",lx+r+dp(9),cy+dp(4),p);c.drawText("S",lx,cy+r+dp(14),p);c.drawText("W",lx-r-dp(9),cy+dp(4),p);
            double head=headingMag(), inc=inclination();
            if(Double.isFinite(head)){
                double rad=Math.toRadians(head);p.setColor(TEAL);p.setStrokeWidth(dp(3));
                c.drawLine(lx,cy,lx+(float)Math.sin(rad)*(r-dp(9)),cy-(float)Math.cos(rad)*(r-dp(9)),p);c.drawCircle(lx,cy,dp(4),p);
            }
            if(Double.isFinite(inc)){
                double x=value(Sensor.TYPE_ACCELEROMETER,0),y=value(Sensor.TYPE_ACCELEROMETER,1),norm=magnitude(Sensor.TYPE_ACCELEROMETER);
                if(norm>0){p.setColor(TEAL);c.drawCircle(rx+(float)(x/norm)*(r-dp(12)),cy-(float)(y/norm)*(r-dp(12)),dp(10),p);}
            }
            p.setColor(TEXT);p.setTextSize(dp(14));c.drawText("Magnetic "+fmt(head,0)+"°",lx,h-dp(10),p);c.drawText("Tilt "+fmt(inc,1)+"°",rx,h-dp(10),p);
        }
    }
    private class Trend extends View {
        private final ArrayList<Double> values=new ArrayList<>();
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Trend(){super(MainActivity.this);setContentDescription("Trend chart of selected measurement");}
        void clear(){values.clear();invalidate();}
        void push(double v){if(values.size()==90)values.remove(0);values.add(v);invalidate();}
        @Override protected void onDraw(Canvas c){
            float left=dp(64),right=getWidth()-dp(8),top=dp(17),bottom=getHeight()-dp(25);
            if(right<=left||bottom<=top)return;
            double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
            for(double x:values)if(Double.isFinite(x)){lo=Math.min(lo,x);hi=Math.max(hi,x);}
            p.setColor(MUTED);p.setTextAlign(Paint.Align.LEFT);p.setTextSize(dp(11));
            if(!Double.isFinite(lo)){c.drawText("Awaiting supported samples…",dp(8),dp(25),p);return;}
            if(hi==lo){double margin=Math.max(Math.abs(lo)*.02,.05);lo-=margin;hi+=margin;}
            for(int i=0;i<=4;i++){float y=top+(bottom-top)*i/4;p.setColor(BORDER);c.drawLine(left,y,right,y,p);p.setColor(MUTED);c.drawText(fmt(hi-(hi-lo)*i/4,selectedMetric==6&&usUnits?4:2),dp(2),y+dp(4),p);}
            p.setColor(TEAL);p.setStrokeWidth(dp(2));boolean valid=false;float x0=0,y0=0;
            for(int i=0;i<values.size();i++){double val=values.get(i);if(!Double.isFinite(val)){valid=false;continue;}
                float x=left+(right-left)*i/Math.max(1,values.size()-1),y=bottom-(float)((val-lo)/(hi-lo))*(bottom-top);
                if(valid)c.drawLine(x0,y0,x,y,p);else c.drawCircle(x,y,dp(2),p);x0=x;y0=y;valid=true;
            }
            p.setColor(MUTED);c.drawText("Earlier samples",left,getHeight()-dp(5),p);p.setTextAlign(Paint.Align.RIGHT);c.drawText("Latest",right,getHeight()-dp(5),p);
        }
    }
    private class TouchGrid extends View {
        private final boolean[][] cells=new boolean[8][6];private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        TouchGrid(){super(MainActivity.this);setContentDescription("Six by eight touch test grid");}
        void reset(){for(boolean[] row:cells)Arrays.fill(row,false);invalidate();}
        @Override protected void onDraw(Canvas c){
            float w=getWidth()/6f,h=getHeight()/8f;
            for(int y=0;y<8;y++)for(int x=0;x<6;x++){p.setColor(cells[y][x]?TEAL:BORDER);c.drawRect(x*w+2,y*h+2,(x+1)*w-2,(y+1)*h-2,p);}
        }
        private void mark(float x,float y){if(getWidth()>0&&getHeight()>0&&x>=0&&x<getWidth()&&y>=0&&y<getHeight())cells[(int)(y/getHeight()*8)][(int)(x/getWidth()*6)]=true;}
        @Override public boolean onTouchEvent(MotionEvent e){
            getParent().requestDisallowInterceptTouchEvent(e.getActionMasked()!=MotionEvent.ACTION_UP&&e.getActionMasked()!=MotionEvent.ACTION_CANCEL);
            for(int j=0;j<e.getPointerCount();j++){for(int k=0;k<e.getHistorySize();k++)mark(e.getHistoricalX(j,k),e.getHistoricalY(j,k));mark(e.getX(j),e.getY(j));}
            invalidate();if(e.getActionMasked()==MotionEvent.ACTION_UP)performClick();return true;
        }
        @Override public boolean performClick(){super.performClick();return true;}
    }
}
