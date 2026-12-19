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
    private static final int IMPORT=41, EXPORT=42, MAX_SAMPLES=3600;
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
    private long lastChartAt, lastRecordAt;
    private static final long SYSTEM_POLL_MS=500, INSTRUMENT_REFRESH_MS=100, CHART_POLL_MS=250, RECORD_POLL_MS=1000;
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
    private final String[] tabs={"Overview","Instruments","Hardware","Test lab","Recorder","ADB"};
    private final String[] metrics={"Acceleration X (m/s²)","Acceleration Y (m/s²)","Acceleration Z (m/s²)","Inclination (°)","Gyroscope X (rad/s)","Magnetic field (µT)","Pressure (hPa)","Light (lux)","Proximity (cm)","Battery voltage (V)","Battery temperature (°C)","Battery current (mA)","Total acceleration (g)","Linear acceleration (g)","Relative altitude (m)"};
    private final int[] supportedTypes={Sensor.TYPE_ACCELEROMETER,Sensor.TYPE_GYROSCOPE,Sensor.TYPE_MAGNETIC_FIELD,Sensor.TYPE_LIGHT,Sensor.TYPE_PRESSURE,Sensor.TYPE_PROXIMITY,Sensor.TYPE_ROTATION_VECTOR,Sensor.TYPE_GRAVITY,Sensor.TYPE_LINEAR_ACCELERATION};
    private final Runnable tick=new Runnable(){
        @Override public void run(){
            if(!foreground) return;
            snap=collect();
            refresh();
            timer.postDelayed(this,SYSTEM_POLL_MS);
        }
    };
    private final Runnable instrumentTick=new Runnable(){
        @Override public void run(){
            if(!foreground)return;
            long now=SystemClock.elapsedRealtime();
            if(tab==1){
                refreshInstruments();
                if(trend!=null && now-lastChartAt>=CHART_POLL_MS){
                    trend.push(metric(selectedMetric));
                    lastChartAt=now;
                }
            }
            if(recording && now-lastRecordAt>=RECORD_POLL_MS){
                lastRecordAt=now;
                appendSample();
                refreshRecordingStatus();
            }
            timer.postDelayed(this,INSTRUMENT_REFRESH_MS);
        }
    };
    static final class Reading {
        final float[] v; final long nanos; final int accuracy;
        Reading(SensorEvent e){v=e.values.clone();nanos=e.timestamp;accuracy=e.accuracy;}
    }
    static final class Snapshot {
        double battery=Double.NaN, voltage=Double.NaN, temp=Double.NaN, current=Double.NaN,
            charge=Double.NaN, memTotal=Double.NaN, memAvailable=Double.NaN, diskFree=Double.NaN,
            diskTotal=Double.NaN, overallCpu=Double.NaN;
        String plugged="Unknown", health="Unknown", thermal="Unavailable", batteryState="Unknown";
    }

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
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
        snap=collect();showTab(0);
        new Thread(()->{gpu=queryGpu();runOnUiThread(()->{if(gpuText!=null)gpuText.setText(gpu);});},"JFS-gpu-ident").start();
    }
    @Override protected void onResume(){
        super.onResume();foreground=true;readings.clear();previousCpu.clear();
        if(sm!=null)for(Sensor s:sensors.values())sm.registerListener(this,s,SensorManager.SENSOR_DELAY_UI);
        if(tab==4)showTab(4);
        timer.removeCallbacks(tick);timer.removeCallbacks(instrumentTick);
        lastChartAt=0;
        if(trend!=null)trend.clear();
        timer.post(tick);timer.post(instrumentTick);
    }
    @Override protected void onPause(){
        foreground=false;timer.removeCallbacks(tick);timer.removeCallbacks(instrumentTick);resetSwipe();if(sm!=null)sm.unregisterListener(this);
        if(recording)stopRecording("Stopped when app left foreground");
        if(tone!=null){tone.release();tone=null;}
        super.onPause();
    }
    @Override protected void onDestroy(){timer.removeCallbacks(tick);timer.removeCallbacks(instrumentTick);super.onDestroy();}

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
            swipeArmed=!startsInTouchGrid(e);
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
        tab=i;activeTouchGrid=null;page.removeAllViews();pageScroll.scrollTo(0,0);nav.removeAllViews();dashBattery=dashMemory=dashCpu=dashThermal=instrumentText=recorderText=gpuText=null;trend=null;gauge=null;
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
        lastChartAt=0;
        switch(i){
            case 0: overview();break;
            case 1: instruments();break;
            case 2: hardware();break;
            case 3: testLab();break;
            case 4: recorder();break;
            default: adbPage();break;
        }
        refresh();
    }
    private void overview(){
        heading("Device overview");hint(Build.MANUFACTURER+"  •  "+Build.MODEL+"  •  Android "+Build.VERSION.RELEASE+"\nSwipe left or right to change categories.");
        dashBattery=body(card("ELECTRICAL"),"Waiting for battery…");
        dashCpu=body(card("PROCESSOR / LIVE"),"Waiting for sample…");
        dashMemory=body(card("MEMORY & STORAGE"),"Waiting for sample…");
        dashThermal=body(card("THERMAL STATUS"),"Waiting for sample…");
        hint("Live app-accessible readings. Unsupported privileged values are not estimated. For deep system diagnostics import a PC capture under ADB.");
    }
    private void instruments(){
        heading("Sensor instruments");hint("Live sensors • 10 Hz display target; actual hardware event rate varies");
        LinearLayout b=card("ORIENTATION");
        gauge=new Gauge();b.addView(gauge,new LinearLayout.LayoutParams(-1,dp(190)));
        instrumentText=body(b,"Waiting for sensors…");
        button(b,"Set relative altitude zero",()->{
            double pressure=value(Sensor.TYPE_PRESSURE,0);
            if(!Double.isFinite(pressure)||pressure<=0){toast("Pressure sensor unavailable");return;}
            pressureRef=pressure;if(trend!=null&&selectedMetric==14)trend.clear();refresh();
        });
        LinearLayout chart=card("LIVE TREND · LAST 90 SAMPLES (~22 s)");
        Spinner selector=new Spinner(this);ArrayAdapter<String> aa=new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,metrics);
        selector.setAdapter(aa);selector.setSelection(selectedMetric);chart.addView(selector);
        trend=new Trend();chart.addView(trend,new LinearLayout.LayoutParams(-1,dp(190)));
        selector.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){selectedMetric=pos;lastChartAt=0;if(trend!=null){trend.clear();trend.push(metric(pos));lastChartAt=SystemClock.elapsedRealtime();}}
            public void onNothingSelected(AdapterView<?> parent){}
        });
        hint("Compass is magnetic north in the device's natural coordinate frame; near metal or magnets it can be inaccurate. Inclination includes gravity and assumes a stationary device. Altitude is relative to a user-set pressure baseline, not GPS elevation; weather changes alter it. Total acceleration includes gravity. Sensor values are approximate, not calibrated instruments.");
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
        heading("Data recorder");hint("One sample per polling cycle (~1 Hz). Foreground only. Maximum 3,600 samples per session.");
        LinearLayout b=card("SESSION");
        recorderText=body(b,recordNote);
        button(b,"Start new recording",()->{
            if(recording){toast("A session is already running");return;}
            csv=new StringBuilder("timestamp_utc,elapsed_ms,battery_percent,voltage_v,battery_temp_c,current_ma,charge_mah,available_ram_mib,storage_free_gib,cpu_total_percent,accel_x_m_s2,accel_y_m_s2,accel_z_m_s2,accel_age_ms,gyro_x_rad_s,gyro_y_rad_s,gyro_z_rad_s,gyro_age_ms,magnetic_x_ut,magnetic_y_ut,magnetic_z_ut,mag_age_ms,pressure_hpa,pressure_age_ms,light_lux,light_age_ms,proximity_cm,proximity_age_ms,inclination_deg,magnetic_heading_deg,total_accel_g,linear_accel_g,altitude_reference_hpa,relative_altitude_m\n");
            sampleCount=0;startElapsed=SystemClock.elapsedRealtime();lastRecordAt=startElapsed-RECORD_POLL_MS;
            sessionName="JFS_"+new SimpleDateFormat("yyyyMMdd_HHmmss_SSS",Locale.US).format(new Date())+".csv";
            recording=true;recordNote="Recording";refresh();
        });
        button(b,"Stop & save session",()->{
            if(!recording){toast("No active recording");return;}
            stopRecording("Saved");showTab(4);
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
        number(row,inclination());number(row,headingMag());number(row,magnitude(Sensor.TYPE_ACCELEROMETER)/9.80665);number(row,magnitude(Sensor.TYPE_LINEAR_ACCELERATION)/9.80665);number(row,pressureRef);number(row,DiagnosticMath.relativeAltitude(value(Sensor.TYPE_PRESSURE,0),pressureRef));csv.append(row).append('\n');sampleCount++;
        if(sampleCount>=MAX_SAMPLES){stopRecording("Sample limit reached");if(tab==4)showTab(4);}
    }
    private void number(StringBuilder b,double v){b.append(',');if(Double.isFinite(v))b.append(String.format(Locale.US,"%.4f",v));}
    private String utc(){SimpleDateFormat s=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US);s.setTimeZone(TimeZone.getTimeZone("UTC"));return s.format(new Date());}
    private void stopRecording(String why){
        recording=false;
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
        super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;
        Uri uri=data.getData();
        try{
            if(request==IMPORT){
                try(InputStream in=getContentResolver().openInputStream(uri)){
                    if(in==null)throw new IOException("File unavailable");
                    ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[4096];int n,remaining=131072;
                    while(remaining>0&&(n=in.read(buf,0,Math.min(buf.length,remaining)))!=-1){out.write(buf,0,n);remaining-=n;}
                    imported=out.toString("UTF-8");if(remaining==0&&in.read()!=-1)imported+="\n[Preview truncated at 128 KiB]";
                }showTab(5);
            }else if(request==EXPORT&&selectedSession!=null&&selectedSession.isFile()){
                try(InputStream in=new FileInputStream(selectedSession);OutputStream out=getContentResolver().openOutputStream(uri,"wt")){
                    if(out==null)throw new IOException("Destination not writable");
                    byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1)out.write(buf,0,n);
                }toast("CSV exported");
            }
        }catch(Exception e){toast("File operation failed: "+e.getMessage());}
    }

    private Snapshot collect(){
        Snapshot s=new Snapshot();
        Intent b=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if(b!=null){
            int level=b.getIntExtra(BatteryManager.EXTRA_LEVEL,-1), scale=b.getIntExtra(BatteryManager.EXTRA_SCALE,-1);
            if(level>=0&&scale>0)s.battery=100.0*level/scale;
            int mv=b.getIntExtra(BatteryManager.EXTRA_VOLTAGE,-1);if(mv>0)s.voltage=mv/1000.0;
            int t=b.getIntExtra(BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);if(t!=Integer.MIN_VALUE)s.temp=t/10.0;
            int p=b.getIntExtra(BatteryManager.EXTRA_PLUGGED,0);
            s.plugged=p==0?"Unplugged":((p&BatteryManager.BATTERY_PLUGGED_USB)!=0?"USB":(p&BatteryManager.BATTERY_PLUGGED_AC)!=0?"AC":(p&BatteryManager.BATTERY_PLUGGED_WIRELESS)!=0?"Wireless":"External");
            switch(b.getIntExtra(BatteryManager.EXTRA_STATUS,0)){case BatteryManager.BATTERY_STATUS_CHARGING:s.batteryState="Charging";break;case BatteryManager.BATTERY_STATUS_DISCHARGING:s.batteryState="Discharging";break;case BatteryManager.BATTERY_STATUS_FULL:s.batteryState="Full";break;case BatteryManager.BATTERY_STATUS_NOT_CHARGING:s.batteryState="Not charging";break;default:break;}
            switch(b.getIntExtra(BatteryManager.EXTRA_HEALTH,0)){case BatteryManager.BATTERY_HEALTH_GOOD:s.health="Good (reported status, not capacity health)";break;case BatteryManager.BATTERY_HEALTH_OVERHEAT:s.health="Overheat";break;case BatteryManager.BATTERY_HEALTH_COLD:s.health="Cold";break;case BatteryManager.BATTERY_HEALTH_DEAD:s.health="Dead";break;case BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE:s.health="Overvoltage";break;default:break;}
        }
        if(bm!=null)try{
            int current=bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW), c=bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
            if(current!=Integer.MIN_VALUE)s.current=current/1000.0;
            if(c!=Integer.MIN_VALUE&&c>=0)s.charge=c/1000.0;
        }catch(Exception ignored){}
        if(am!=null){ActivityManager.MemoryInfo m=new ActivityManager.MemoryInfo();am.getMemoryInfo(m);s.memTotal=m.totalMem;s.memAvailable=m.availMem;}
        try{StatFs f=new StatFs(getFilesDir().getAbsolutePath());s.diskFree=f.getAvailableBytes();s.diskTotal=f.getTotalBytes();}catch(Exception ignored){}
        if(pm!=null&&Build.VERSION.SDK_INT>=29){
            int v=pm.getCurrentThermalStatus();String[] names={"None","Light","Moderate","Severe","Critical","Emergency","Shutdown"};s.thermal=v>=0&&v<names.length?names[v]:"Status "+v;
        }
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
        previousCpu.clear();previousCpu.putAll(counters);return s;
    }
    private String read(String file){
        try(BufferedReader r=new BufferedReader(new FileReader(file))){String x=r.readLine();return x==null?"":x.trim();}catch(Exception e){return "";}
    }
    private void refresh(){
        if(status!=null)status.setText("v0.1.1  •  "+(foreground?"LIVE / STANDALONE":"PAUSED")+"  •  "+(recording?"REC "+sampleCount:"LOCAL / OFFLINE"));
        if(dashBattery!=null)dashBattery.setText(fmt(snap.battery,0)+" %    "+snap.batteryState+" / "+snap.plugged+"\nVoltage "+fmt(snap.voltage,3)+" V  •  Current "+fmt(snap.current,0)+" mA\nBattery "+fmt(snap.temp,1)+" °C  •  Charge "+fmt(snap.charge,0)+" mAh\nHealth: "+snap.health);
        if(dashMemory!=null)dashMemory.setText("Available RAM  "+fmt(snap.memAvailable/1073741824,2)+" / "+fmt(snap.memTotal/1073741824,2)+" GiB\nAvailable storage  "+fmt(snap.diskFree/1073741824,1)+" / "+fmt(snap.diskTotal/1073741824,1)+" GiB");
        if(dashThermal!=null)dashThermal.setText("Android thermal status: "+snap.thermal+"\nBattery sensor: "+fmt(snap.temp,1)+" °C\nIndividual CPU/GPU thermal HAL sensors: ADB capture only");
        if(dashCpu!=null){
            StringBuilder b=new StringBuilder("Aggregate load: ").append(fmt(snap.overallCpu,1)).append(" %\nCore frequency / sampled load");
            for(int i:coreIds)b.append("\nCPU ").append(i).append("   ").append(fmt(clocks.getOrDefault(i,Double.NaN),0)).append(" MHz   /   ").append(fmt(cpuLoad.getOrDefault(i,Double.NaN),1)).append(" %");
            if(clocks.isEmpty()||cpuLoad.isEmpty())b.append("\nN/A = restricted or not sampled. ADB snapshot can expose deeper counters.");
            dashCpu.setText(b);
        }
        refreshInstruments();
        refreshRecordingStatus();
    }
    private void refreshInstruments(){
        if(gauge!=null)gauge.invalidate();
        if(instrumentText!=null){
            instrumentText.setText("Inclination  "+fmt(inclination(),1)+"°  •  Magnetic heading  "+fmt(headingMag(),1)+"°\n"+
            tri("Acceleration",Sensor.TYPE_ACCELEROMETER,"m/s²")+"\n"+
            tri("Gyroscope",Sensor.TYPE_GYROSCOPE,"rad/s")+"\n"+
            tri("Magnetic",Sensor.TYPE_MAGNETIC_FIELD,"µT")+"\n"+
            "Field strength  "+fmt(magnitude(Sensor.TYPE_MAGNETIC_FIELD),1)+" µT\n"+
            single("Pressure",Sensor.TYPE_PRESSURE,"hPa")+"\n"+
            single("Ambient light",Sensor.TYPE_LIGHT,"lux")+"\n"+
            single("Proximity",Sensor.TYPE_PROXIMITY,"cm")+"\n"+
            "Total acceleration  "+fmt(magnitude(Sensor.TYPE_ACCELEROMETER)/9.80665,3)+" g · linear "+fmt(magnitude(Sensor.TYPE_LINEAR_ACCELERATION)/9.80665,3)+" g\n"+
            "Relative altitude  "+fmt(DiagnosticMath.relativeAltitude(value(Sensor.TYPE_PRESSURE,0),pressureRef),1)+" m (reference "+fmt(pressureRef,2)+" hPa)");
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
        switch(x){case 0:case 1:case 2:return value(Sensor.TYPE_ACCELEROMETER,x);
        case 3:return inclination();case 4:return value(Sensor.TYPE_GYROSCOPE,0);case 5:return magnitude(Sensor.TYPE_MAGNETIC_FIELD);
        case 6:return value(Sensor.TYPE_PRESSURE,0);case 7:return value(Sensor.TYPE_LIGHT,0);case 8:return value(Sensor.TYPE_PROXIMITY,0);
        case 9:return snap.voltage;case 10:return snap.temp;case 11:return snap.current;case 12:return magnitude(Sensor.TYPE_ACCELEROMETER)/9.80665;case 13:return magnitude(Sensor.TYPE_LINEAR_ACCELERATION)/9.80665;default:return DiagnosticMath.relativeAltitude(value(Sensor.TYPE_PRESSURE,0),pressureRef);}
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
            float left=dp(52),right=getWidth()-dp(8),top=dp(17),bottom=getHeight()-dp(25);
            if(right<=left||bottom<=top)return;
            double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY;
            for(double x:values)if(Double.isFinite(x)){lo=Math.min(lo,x);hi=Math.max(hi,x);}
            p.setColor(MUTED);p.setTextAlign(Paint.Align.LEFT);p.setTextSize(dp(11));
            if(!Double.isFinite(lo)){c.drawText("Awaiting supported samples…",dp(8),dp(25),p);return;}
            if(hi==lo){double margin=Math.max(Math.abs(lo)*.02,.05);lo-=margin;hi+=margin;}
            for(int i=0;i<=4;i++){float y=top+(bottom-top)*i/4;p.setColor(BORDER);c.drawLine(left,y,right,y,p);p.setColor(MUTED);c.drawText(fmt(hi-(hi-lo)*i/4,2),dp(2),y+dp(4),p);}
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
