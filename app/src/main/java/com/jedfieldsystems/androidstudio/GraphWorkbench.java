package com.jedfieldsystems.androidstudio;

import android.app.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.jedfieldsystems.androidstudio.LiveDataModel.*;

/** Live capture and playback controller. One model shared by the normal and expanded plot. */
final class GraphWorkbench {
    interface Host {
        boolean usUnits();
        boolean accelerationG();
        int chartInterval();
        Sample capture(long now,long elapsed,int segment);
        void chooseSavedCsv();
        void importCsv();
        void exportCsv(String contents);
    }
    private static final int BG=0xff0b1220,PANEL=0xff142237,BORDER=0xff283b51,TEAL=0xff42e3c0,TEXT=0xffe8f1fb,MUTED=0xff9bb1c8;
    private static final int[] COLORS={TEAL,0xff78aaff,0xfff4bf65,0xffd9a9ff};
    private static final long[] WINDOWS={10_000,30_000,60_000,120_000};
    private static final double[] SPEEDS={0.5,1,2,4};
    private final Activity activity;
    private final Host host;
    private final Buffer live=new Buffer();
    private Session liveSession=live.snapshot(), playback;
    private String playbackName="";
    private final List<Channel> selected=new ArrayList<>(Arrays.asList(Channel.VOLTAGE,Channel.CURRENT,Channel.POWER));
    private int windowIndex=1,speedIndex=1,segment=0;
    private boolean opened,liveRunning,playing,scrubbing,loading;
    private long liveOrigin=-1,lastCapture=-1,cursor,playOrigin,playClock;
    private LinearLayout container,gaugeBox,playbackBox;
    private TextView sourceInfo,summary,playPosition,fullInfo;
    private Button pauseButton,fullPause;
    private SeekBar seek;
    private Plot plot,fullPlot;
    private Dialog fullDialog;
    private final List<TextView> gaugeNames=new ArrayList<>(),gaugeValues=new ArrayList<>(),gaugeStats=new ArrayList<>();

    GraphWorkbench(Activity activity,Host host){this.activity=activity;this.host=host;}

    void attach(LinearLayout parent){
        container=parent;
        if(!opened){opened=true;liveRunning=playback==null;}
        sourceInfo=text("",13,MUTED,false);parent.addView(sourceInfo);
        LinearLayout controls=panel(parent);
        row(controls,button("Channels",this::chooseChannels),button("Full graph",this::showFull),button("Electrical",()->preset(Channel.VOLTAGE,Channel.CURRENT,Channel.POWER)));
        row(controls,button("Motion",()->preset(Channel.ACCEL_X,Channel.ACCEL_Y,Channel.ACCEL_Z)),button("Clear live",this::clearLive));
        pauseButton=button("",this::togglePause);
        row(controls,pauseButton,button("Live mode",this::returnLive));
        choice(controls,"Time window",new String[]{"10 s","30 s","60 s","120 s"},windowIndex,pos->{windowIndex=pos;render();});
        LinearLayout source=panel(parent);
        source.addView(text("SESSION PLAYBACK",13,TEAL,true));
        row(source,button("Saved sessions",host::chooseSavedCsv),button("Import CSV",host::importCsv));
        playbackBox=new LinearLayout(activity);playbackBox.setOrientation(LinearLayout.VERTICAL);source.addView(playbackBox);
        playPosition=text("",13,TEXT,false);playbackBox.addView(playPosition);
        seek=new SeekBar(activity);
        seek.setMax(10000);seek.setKeyProgressIncrement(100);seek.setProgressTintList(ColorStateList.valueOf(TEAL));seek.setContentDescription("Playback timeline");
        playbackBox.addView(seek,new LinearLayout.LayoutParams(-1,dp(42)));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar bar){scrubbing=true;stopPlayback();}
            public void onStopTrackingTouch(SeekBar bar){scrubbing=false;render();}
            public void onProgressChanged(SeekBar bar,int value,boolean user){
                if(user&&playback!=null){
                    stopPlayback();
                    cursor=playback.first()+Math.round((playback.last()-playback.first())*(value/10000.0));
                    render();
                }
            }
        });
        choice(playbackBox,"Playback speed",new String[]{"0.5×","1×","2×","4×"},speedIndex,pos->{
            updatePlayback(SystemClock.elapsedRealtime());speedIndex=pos;
            if(playing){playOrigin=cursor;playClock=SystemClock.elapsedRealtime();}
        });
        row(playbackBox,button("Restart",()->{if(playback!=null){stopPlayback();cursor=playback.first();render();}}),
            button("Play / pause",this::togglePause));
        gaugeBox=new LinearLayout(activity);gaugeBox.setOrientation(LinearLayout.VERTICAL);parent.addView(gaugeBox);
        rebuildGauges();
        LinearLayout graph=panel(parent);
        plot=new Plot();
        graph.addView(plot,new LinearLayout.LayoutParams(-1,dp(plotHeight())));
        summary=text("",12,MUTED,false);graph.addView(summary);
        LinearLayout export=panel(parent);
        row(export,button("Export visible CSV",()->export(false)),button("Export all CSV",()->export(true)));
        export.addView(text("Selected channels • original measurement units • UTC and elapsed time",12,MUTED,false));
        parent.addView(text("Plots use common elapsed time and independent scales. Missing values, pause boundaries and intervals over 3 s are not connected. Statistics use displayed samples; averages are arithmetic sample means (not circular means for heading). Live capture is foreground-only and pauses when you leave this workspace.",12,MUTED,false));
        render();
    }
    void detach(){
        pauseAll();
        if(fullDialog!=null)fullDialog.dismiss();
        container=null;gaugeBox=playbackBox=null;sourceInfo=summary=playPosition=null;pauseButton=null;seek=null;plot=null;
        gaugeNames.clear();gaugeValues.clear();gaugeStats.clear();
    }
    void pauseAll(){
        liveRunning=false;stopPlayback();
        scrubbing=false;
        if(container!=null)render();
    }
    void resetCurrentCalibration(){
        pauseAll();live.clear();liveSession=live.snapshot();liveOrigin=-1;lastCapture=-1;segment=0;
        if(container!=null)render();
    }
    private void stopPlayback(){playing=false;}
    boolean isSeekGesture(MotionEvent e){
        if(seek==null||!seek.isShown())return false;
        Rect r=new Rect();if(!seek.getGlobalVisibleRect(r))return false;
        int[] location=new int[2];seek.getRootView().getLocationOnScreen(location);r.offset(location[0],location[1]);
        return r.contains((int)e.getRawX(),(int)e.getRawY());
    }
    void chartTick(long now){
        if(container==null||playback!=null||!liveRunning||loading)return;
        if(liveOrigin<0||now-liveOrigin>MAX_ELAPSED_MS){
            live.clear();liveOrigin=now;lastCapture=-1;segment=0;
        }
        if(lastCapture>=0&&now-lastCapture>Math.max(2000,host.chartInterval()*3L))segment++;
        Sample s=host.capture(now,now-liveOrigin,segment);
        live.append(s);lastCapture=now;liveSession=live.snapshot();render();
    }
    void updatePlayback(long now){
        if(container==null||!playing||playback==null)return;
        cursor=playbackPosition(playOrigin,now-playClock,SPEEDS[speedIndex],playback.last());
        if(cursor>=playback.last())stopPlayback();
        render();
    }
    void setLoading(boolean value){loading=value;if(container!=null)render();}
    void load(Session session,String name){
        pauseAll();playback=session;playbackName=name;cursor=session.first();loading=false;
        if(!session.available.containsAll(selected)){
            selected.clear();
            for(Channel c:new Channel[]{Channel.VOLTAGE,Channel.CURRENT,Channel.POWER})if(session.available.contains(c))selected.add(c);
            if(selected.isEmpty())for(Channel c:session.available){selected.add(c);if(selected.size()==3)break;}
        }
        if(container!=null){rebuildGauges();render();}
    }
    private void togglePause(){
        if(loading)return;
        if(playback!=null){
            if(playing)stopPlayback();
            else{
                if(cursor>=playback.last())cursor=playback.first();
                if(cursor<playback.last()){playOrigin=cursor;playClock=SystemClock.elapsedRealtime();playing=true;}
            }
        }else{
            liveRunning=!liveRunning;
            if(liveRunning){segment++;lastCapture=-1;chartTick(SystemClock.elapsedRealtime());}
        }
        render();
    }
    private void returnLive(){
        if(loading)return;
        stopPlayback();playback=null;liveRunning=false;
        render();
    }
    private void clearLive(){
        if(playback!=null){notice("Switch to live mode first");return;}
        if(loading)return;
        if(live.isEmpty())return;
        new AlertDialog.Builder(activity).setTitle("Clear live capture?")
            .setMessage("This removes the unsaved rolling graph samples. Saved recorder sessions are not affected.")
            .setNegativeButton("Cancel",null).setPositiveButton("Clear",(d,w)->{
                live.clear();liveSession=live.snapshot();liveOrigin=-1;lastCapture=-1;segment=0;
                if(liveRunning)chartTick(SystemClock.elapsedRealtime());render();
            }).show();
    }
    private Session source(){return playback==null?liveSession:playback;}
    private long end(){return playback==null?liveSession.last():cursor;}
    private List<Sample> visible(){return window(source().rows,end(),WINDOWS[windowIndex]);}
    private void export(boolean all){
        if(loading){notice("Wait for CSV loading");return;}
        List<Sample> rows=all?source().rows:visible();
        if(rows.isEmpty()){notice("No samples to export");return;}
        host.exportCsv(LiveDataModel.exportCsv(rows,selected));
    }
    private void preset(Channel... cs){
        selected.clear();selected.addAll(Arrays.asList(cs));rebuildGauges();render();
    }
    private void chooseChannels(){
        Channel[] all=Channel.values();String[] names=new String[all.length];boolean[] active=new boolean[all.length];
        for(int i=0;i<all.length;i++){
            names[i]=channelTitle(all[i])+(playback!=null&&!playback.available.contains(all[i])?" — not in CSV":"");
            active[i]=selected.contains(all[i]);
        }
        AlertDialog dialog=new AlertDialog.Builder(activity).setTitle("Choose 1–4 channels")
            .setMultiChoiceItems(names,active,(d,which,checked)->active[which]=checked)
            .setNegativeButton("Cancel",null).setPositiveButton("Apply",null).create();
        dialog.setOnShowListener(d->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            ArrayList<Channel> next=new ArrayList<>();
            for(int i=0;i<all.length;i++)if(active[i])next.add(all[i]);
            if(next.isEmpty()||next.size()>4){notice("Select between one and four channels");return;}
            selected.clear();selected.addAll(next);rebuildGauges();render();dialog.dismiss();
        }));
        dialog.show();
    }
    private String channelTitle(Channel c){return c.label+" ("+c.unit(host.usUnits(),host.accelerationG())+")";}
    private void rebuildGauges(){
        if(gaugeBox==null)return;
        gaugeBox.removeAllViews();gaugeNames.clear();gaugeValues.clear();gaugeStats.clear();
        LinearLayout line=null;
        for(int i=0;i<selected.size();i++){
            if(i%2==0){line=new LinearLayout(activity);line.setOrientation(LinearLayout.HORIZONTAL);gaugeBox.addView(line);}
            LinearLayout cell=new LinearLayout(activity);cell.setOrientation(LinearLayout.VERTICAL);cell.setPadding(dp(10),dp(10),dp(10),dp(10));
            cell.setBackground(background(PANEL,BORDER,12));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(3),dp(3),dp(3),dp(3));line.addView(cell,lp);
            TextView name=text(channelTitle(selected.get(i)),12,COLORS[i],true);
            TextView value=text("N/A",21,TEXT,true);
            TextView stats=text("Min —  Max —\nAvg —",12,MUTED,false);
            cell.addView(name);cell.addView(value);cell.addView(stats);
            gaugeNames.add(name);gaugeValues.add(value);gaugeStats.add(stats);
        }
        if(selected.size()%2==1&&line!=null){View filler=new View(activity);line.addView(filler,new LinearLayout.LayoutParams(0,1,1));}
        if(plot!=null){plot.getLayoutParams().height=dp(plotHeight());plot.requestLayout();}
    }
    private int plotHeight(){return 142*selected.size()+30;}
    private void render(){
        if(container==null||gaugeNames.size()!=selected.size())return;
        Session s=source();List<Sample> rows=visible();long right=end();
        boolean us=host.usUnits(),g=host.accelerationG();
        String state=loading?"LOADING CSV":playback==null?(liveRunning?"LIVE · "+host.chartInterval()+" ms target":"LIVE PAUSED"):
            ((playing?"PLAYBACK ":"PLAYBACK PAUSED ")+playbackName);
        String detail=state+"\n"+rows.size()+" visible / "+s.rows.size()+" source samples"+(playback!=null?" · "+time(cursor-playback.first())+" / "+time(playback.last()-playback.first()):"");
        if((selected.contains(Channel.CURRENT)||selected.contains(Channel.POWER))&&!rows.isEmpty()){
            BatteryTelemetry.Mode mode=rows.get(rows.size()-1).currentMode;
            boolean mixed=false;for(Sample sample:rows)if(sample.currentMode!=mode){mixed=true;break;}
            detail+="\nCurrent: "+(mixed?"mixed recorded interpretations":mode==null?"legacy / unknown scaling":mode.label);
        }
        if(sourceInfo!=null)sourceInfo.setText(detail);
        String action=playback==null?(liveRunning?"Pause capture":"Resume capture"):(playing?"Pause playback":"Play");
        if(pauseButton!=null)pauseButton.setText(action);
        if(fullPause!=null)fullPause.setText(action);
        if(fullInfo!=null)fullInfo.setText(detail);
        if(summary!=null)summary.setText("Statistics over last "+(WINDOWS[windowIndex]/1000)+" s • finite samples only");
        if(playbackBox!=null)playbackBox.setVisibility(playback==null?View.GONE:View.VISIBLE);
        if(playback!=null&&seek!=null){
            playPosition.setText(time(cursor-playback.first())+" / "+time(playback.last()-playback.first()));
            if(!scrubbing){long duration=playback.last()-playback.first();seek.setProgress(duration==0?0:(int)Math.round(10000.0*(cursor-playback.first())/duration));}
        }
        Stats[] stats=new Stats[selected.size()];
        for(int i=0;i<selected.size();i++){
            Channel c=selected.get(i);Stats st=LiveDataModel.stats(rows,c,us,g);stats[i]=st;
            gaugeNames.get(i).setText(channelTitle(c));
            gaugeValues.get(i).setText(fmt(c,st.latest)+" "+c.unit(us,g));
            gaugeStats.get(i).setText("Min "+fmt(c,st.min)+"   Max "+fmt(c,st.max)+"\nAvg "+fmt(c,st.mean)+"  ·  n="+st.count);
        }
        if(plot!=null)plot.update(rows,right,stats);
        if(fullPlot!=null)fullPlot.update(rows,right,stats);
    }
    private String time(long ms){return String.format(Locale.US,"%d:%02d",ms/60000,(ms/1000)%60);}
    private String fmt(Channel c,double value){
        if(!Double.isFinite(value))return "N/A";
        int digits=c==Channel.VOLTAGE?3:c==Channel.PRESSURE&&host.usUnits()?4:c==Channel.CURRENT||c==Channel.BATTERY||c==Channel.COUNTER?0:2;
        return String.format(Locale.US,"%."+digits+"f",value);
    }
    private void showFull(){
        if(fullDialog!=null)return;
        Dialog dialog=new Dialog(activity,android.R.style.Theme_Material_NoActionBar);
        LinearLayout layout=new LinearLayout(activity);layout.setOrientation(LinearLayout.VERTICAL);layout.setBackgroundColor(BG);
        layout.setPadding(dp(12),dp(10),dp(12),dp(8));
        fullInfo=text("",13,TEXT,true);layout.addView(fullInfo);
        fullPlot=new Plot();layout.addView(fullPlot,new LinearLayout.LayoutParams(-1,0,1));
        LinearLayout controls=new LinearLayout(activity);controls.setOrientation(LinearLayout.VERTICAL);layout.addView(controls);
        fullPause=button("",this::togglePause);
        row(controls,fullPause,button("Export CSV",()->export(false)),button("Close graph",dialog::dismiss));
        dialog.setContentView(layout);fullDialog=dialog;
        dialog.setOnDismissListener(d->{fullDialog=null;fullPlot=null;fullInfo=null;fullPause=null;});
        dialog.show();
        Window win=dialog.getWindow();
        if(win!=null){
            win.setLayout(-1,-1);win.setStatusBarColor(BG);win.setNavigationBarColor(BG);
            if(Build.VERSION.SDK_INT>=30){
                win.setDecorFitsSystemWindows(false);
                layout.setOnApplyWindowInsetsListener((v,insets)->{
                    Insets i=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                    v.setPadding(dp(12)+i.left,dp(10)+i.top,dp(12)+i.right,dp(8)+i.bottom);return insets;
                });layout.requestApplyInsets();
            }
        }
        render();
    }
    private final class Plot extends View {
        private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        private List<Sample> rows=Collections.emptyList();
        private long rightTime;
        private Stats[] stats=new Stats[0];
        Plot(){super(activity);setContentDescription("Multi-channel graph. Each trace has independent scale; numeric values and statistics are in the workspace.");}
        void update(List<Sample> rows,long time,Stats[] stats){
            this.rows=rows;rightTime=time;this.stats=stats;invalidate();
        }
        @Override protected void onDraw(Canvas canvas){
            super.onDraw(canvas);
            int count=selected.size();
            if(count==0||stats.length!=count||getWidth()<dp(120)||getHeight()<dp(75))return;
            float left=dp(68),right=getWidth()-dp(10);
            float lane=(getHeight()-dp(26))/(float)count;
            long duration=WINDOWS[windowIndex],start=rightTime-duration;
            for(int i=0;i<count;i++){
                Channel ch=selected.get(i);Stats st=stats[i];
                float y0=lane*i,top=y0+dp(22),bottom=y0+lane-dp(8);
                if(bottom<=top)continue;
                p.setStyle(Paint.Style.FILL);p.setColor(COLORS[i]);p.setTextSize(dp(12));p.setTextAlign(Paint.Align.LEFT);
                canvas.drawText(channelTitle(ch),dp(4),y0+dp(15),p);
                p.setColor(BORDER);p.setStrokeWidth(dp(1));
                for(int t=0;t<=4;t++){float x=left+(right-left)*t/4;canvas.drawLine(x,top,x,bottom,p);}
                if(st.count==0){
                    p.setColor(MUTED);canvas.drawText("No available samples",left,(top+bottom)/2,p);continue;
                }
                double lo=st.min,hi=st.max;
                if(hi==lo){double margin=Math.max(0.005,Math.abs(lo)*0.01);lo-=margin;hi+=margin;}
                p.setTextSize(dp(10));
                for(int t=0;t<=2;t++){
                    float y=top+(bottom-top)*t/2;p.setColor(BORDER);canvas.drawLine(left,y,right,y,p);
                    p.setColor(MUTED);p.setTextAlign(Paint.Align.RIGHT);canvas.drawText(fmt(ch,hi-(hi-lo)*t/2),left-dp(4),y+dp(3),p);
                }
                p.setColor(COLORS[i]);p.setStrokeWidth(dp(2));
                Sample previous=null;float px=0,py=0;
                for(Sample s:rows){
                    double v=ch.display(s.get(ch),host.usUnits(),host.accelerationG());
                    if(!Double.isFinite(v)){previous=null;continue;}
                    float x=left+(right-left)*(s.elapsedMs-start)/(float)duration;
                    float y=bottom-(float)((v-lo)/(hi-lo))*(bottom-top);
                    if(previous!=null&&connected(previous,s))canvas.drawLine(px,py,x,y,p);
                    else canvas.drawCircle(x,y,dp(2),p);
                    previous=s;px=x;py=y;
                }
            }
            p.setColor(MUTED);p.setTextSize(dp(11));p.setTextAlign(Paint.Align.LEFT);
            canvas.drawText("-"+duration/1000+" s",left,getHeight()-dp(5),p);p.setTextAlign(Paint.Align.RIGHT);
            canvas.drawText(playback==null?"Latest":"Cursor",right,getHeight()-dp(5),p);
        }
    }
    private LinearLayout panel(LinearLayout parent){
        LinearLayout box=new LinearLayout(activity);box.setOrientation(LinearLayout.VERTICAL);box.setBackground(background(PANEL,BORDER,14));box.setPadding(dp(10),dp(10),dp(10),dp(10));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(8),0,dp(8));parent.addView(box,lp);return box;
    }
    private TextView text(String text,int size,int color,boolean bold){
        TextView v=new TextView(activity);v.setText(text);v.setTextSize(size);v.setTextColor(color);
        if(bold)v.setTypeface(Typeface.DEFAULT_BOLD);return v;
    }
    private Button button(String title,Runnable run){
        Button b=new Button(activity);b.setText(title);b.setTextColor(TEXT);b.setAllCaps(false);b.setTextSize(13);
        b.setMinHeight(dp(48));b.setPadding(dp(7),dp(4),dp(7),dp(4));b.setBackground(background(0xff233851,BORDER,10));b.setOnClickListener(v->run.run());return b;
    }
    private void row(LinearLayout parent,Button... buttons){
        LinearLayout line=new LinearLayout(activity);line.setOrientation(LinearLayout.HORIZONTAL);parent.addView(line,new LinearLayout.LayoutParams(-1,-2));
        for(Button b:buttons){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(3),dp(3),dp(3),dp(3));line.addView(b,lp);}
    }
    private void choice(LinearLayout box,String label,String[] options,int selected,java.util.function.IntConsumer update){
        TextView name=text(label,12,MUTED,true);name.setPadding(dp(4),dp(8),0,0);box.addView(name);
        Spinner spinner=new Spinner(activity);
        ArrayAdapter<String> adapter=new ArrayAdapter<>(activity,android.R.layout.simple_spinner_item,options);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);spinner.setSelection(selected);spinner.setContentDescription(label);box.addView(spinner,new LinearLayout.LayoutParams(-1,dp(48)));
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> p,View v,int pos,long id){if(container!=null&&spinner.isAttachedToWindow())update.accept(pos);}
            public void onNothingSelected(AdapterView<?> p){}
        });
    }
    private GradientDrawable background(int color,int stroke,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));d.setStroke(dp(1),stroke);return d;
    }
    private int dp(float x){return Math.round(x*activity.getResources().getDisplayMetrics().density);}
    private void notice(String msg){Toast.makeText(activity,msg,Toast.LENGTH_SHORT).show();}
}
