package com.jedfieldsystems.androidstudio;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

/** Canonical measurements, elapsed-time windows, bounded capture, CSV interchange. No Android APIs. */
final class LiveDataModel {
    static final int MAX_ROWS=3600, MAX_BYTES=2*1024*1024, LIVE_MAX_ROWS=600;
    static final long LIVE_RETENTION_MS=120_000, MAX_ELAPSED_MS=7L*24*60*60*1000;
    enum Channel {
        ACCEL_X("accel_x_m_s2","Acceleration X","m/s²"),
        ACCEL_Y("accel_y_m_s2","Acceleration Y","m/s²"),
        ACCEL_Z("accel_z_m_s2","Acceleration Z","m/s²"),
        GYRO_X("gyro_x_rad_s","Gyroscope X","rad/s"),
        GYRO_Y("gyro_y_rad_s","Gyroscope Y","rad/s"),
        GYRO_Z("gyro_z_rad_s","Gyroscope Z","rad/s"),
        MAG_FIELD("magnetic_field_ut","Magnetic field","µT"),
        INCLINATION("inclination_deg","Inclination","°"),
        HEADING("magnetic_heading_deg","Magnetic heading","°"),
        PRESSURE("pressure_hpa","Pressure","hPa"),
        LIGHT("light_lux","Ambient light","lux"),
        PROXIMITY("proximity_cm","Proximity","cm"),
        VOLTAGE("voltage_v","Battery voltage","V"),
        CURRENT("current_ma","Battery current","mA"),
        POWER("battery_power_w","Net battery power","W"),
        TEMPERATURE("battery_temp_c","Battery temperature","°C"),
        BATTERY("battery_percent","Battery charge","%"),
        COUNTER("charge_mah","Charge counter","mAh"),
        TOTAL_G("total_accel_g","Total acceleration","g"),
        LINEAR_G("linear_accel_g","Linear acceleration","g"),
        ALTITUDE("relative_altitude_m","Relative altitude","m"),
        RAM("available_ram_mib","Available RAM","MiB"),
        STORAGE("storage_free_gib","Available storage","GiB"),
        CPU("cpu_total_percent","CPU aggregate load","%");
        final String key,label,unit;
        Channel(String key,String label,String unit){this.key=key;this.label=label;this.unit=unit;}
        String unit(boolean us,boolean g){
            if(g&&(this==ACCEL_X||this==ACCEL_Y||this==ACCEL_Z))return "g";
            if(us&&this==TEMPERATURE)return "°F";
            if(us&&this==PRESSURE)return "inHg";
            if(us&&this==ALTITUDE)return "ft";
            return unit;
        }
        double display(double value,boolean us,boolean g){
            if(g&&(this==ACCEL_X||this==ACCEL_Y||this==ACCEL_Z))return value/9.80665;
            if(us&&this==TEMPERATURE)return DiagnosticMath.fahrenheit(value);
            if(us&&this==PRESSURE)return DiagnosticMath.inchesHg(value);
            if(us&&this==ALTITUDE)return DiagnosticMath.feet(value);
            return value;
        }
    }
    static final class Sample {
        final String utc;
        final long elapsedMs;
        final int segment;
        final double systemAgeMs;
        private final double[] values;
        final double currentRaw;
        final BatteryTelemetry.Mode currentMode;
        Sample(String utc,long elapsedMs,int segment,double systemAgeMs,double[] values){
            this(utc,elapsedMs,segment,systemAgeMs,values,Double.NaN,null);
        }
        Sample(String utc,long elapsedMs,int segment,double systemAgeMs,double[] values,double currentRaw,BatteryTelemetry.Mode currentMode){
            this.currentRaw=currentRaw;this.currentMode=currentMode;
            if(values.length!=Channel.values().length)throw new IllegalArgumentException("Channel count");
            this.utc=utc;this.elapsedMs=elapsedMs;this.segment=segment;this.systemAgeMs=systemAgeMs;this.values=values.clone();
        }
        double get(Channel c){return values[c.ordinal()];}
    }
    static final class Session {
        final List<Sample> rows;
        final Set<Channel> available;
        Session(List<Sample> rows,Set<Channel> available){
            this.rows=Collections.unmodifiableList(new ArrayList<>(rows));
            this.available=Collections.unmodifiableSet(available.isEmpty()?EnumSet.noneOf(Channel.class):EnumSet.copyOf(available));
        }
        long first(){return rows.isEmpty()?0:rows.get(0).elapsedMs;}
        long last(){return rows.isEmpty()?0:rows.get(rows.size()-1).elapsedMs;}
    }
    static final class Buffer {
        private final ArrayDeque<Sample> q=new ArrayDeque<>();
        void append(Sample s){
            if(!q.isEmpty()&&s.elapsedMs<q.peekLast().elapsedMs)throw new IllegalArgumentException("Sample time decreased");
            q.addLast(s);
            while(q.size()>LIVE_MAX_ROWS||s.elapsedMs-q.peekFirst().elapsedMs>LIVE_RETENTION_MS)q.removeFirst();
        }
        void clear(){q.clear();}
        boolean isEmpty(){return q.isEmpty();}
        Session snapshot(){return new Session(new ArrayList<>(q),EnumSet.allOf(Channel.class));}
    }
    static final class Stats {
        final int count;
        final double latest,min,max,mean;
        Stats(int count,double latest,double min,double max,double mean){
            this.count=count;this.latest=latest;this.min=min;this.max=max;this.mean=mean;
        }
    }
    static List<Sample> window(List<Sample> rows,long end,long duration){
        long start=end-duration;
        int lo=0,hi=rows.size();
        while(lo<hi){int mid=(lo+hi)>>>1;if(rows.get(mid).elapsedMs<start)lo=mid+1;else hi=mid;}
        int first=lo;hi=rows.size();
        while(lo<hi){int mid=(lo+hi)>>>1;if(rows.get(mid).elapsedMs<=end)lo=mid+1;else hi=mid;}
        return rows.subList(first,lo);
    }
    static Stats stats(List<Sample> rows,Channel c,boolean us,boolean g){
        double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY,avg=0,latest=Double.NaN;
        int n=0;
        for(Sample s:rows){
            latest=c.display(s.get(c),us,g);
            if(!Double.isFinite(latest))continue;
            lo=Math.min(lo,latest);hi=Math.max(hi,latest);
            n++;avg+=(latest-avg)/n;
        }
        return new Stats(n,latest,n==0?Double.NaN:lo,n==0?Double.NaN:hi,n==0?Double.NaN:avg);
    }
    static long playbackPosition(long origin,long runMs,double speed,long end){
        return Math.min(end,origin+Math.max(0,Math.round(runMs*speed)));
    }
    static boolean connected(Sample previous,Sample current){
        // Never invent a connection across pause/background segments, or large missing intervals.
        return previous.segment==current.segment&&current.elapsedMs>=previous.elapsedMs&&current.elapsedMs-previous.elapsedMs<=3000;
    }
    static String exportCsv(List<Sample> rows,List<Channel> channels){
        StringBuilder b=new StringBuilder("timestamp_utc,elapsed_ms,segment,system_age_ms");
        for(Channel c:channels)b.append(',').append(c.key);
        b.append(BatteryTelemetry.CSV_HEADER).append('\n');
        for(Sample s:rows){
            b.append(s.utc).append(',').append(s.elapsedMs).append(',').append(s.segment).append(',');
            appendNumber(b,s.systemAgeMs);
            for(Channel c:channels){b.append(',');appendNumber(b,s.get(c));}
            b.append(BatteryTelemetry.metadata(s.currentRaw,s.currentMode)).append('\n');
        }
        return b.toString();
    }
    private static void appendNumber(StringBuilder b,double value){
        if(Double.isFinite(value))b.append(Double.toString(value));
    }
    static String csvCell(String value){
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
    static Session read(InputStream input)throws IOException{
        if(input==null)throw new IOException("CSV unavailable");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        byte[] buf=new byte[8192];int n;
        while((n=input.read(buf))!=-1){
            if(bytes.size()+n>MAX_BYTES)throw new IOException("CSV exceeds 2 MiB");
            bytes.write(buf,0,n);
        }
        return parse(new String(bytes.toByteArray(),StandardCharsets.UTF_8));
    }
    static Session parse(String text)throws IOException{
        if(text.length()>MAX_BYTES)throw new IOException("CSV exceeds limit");
        try(BufferedReader r=new BufferedReader(new StringReader(text))){
            String header=r.readLine();
            if(header==null)throw new IOException("CSV is empty");
            if(header.startsWith("\uFEFF"))header=header.substring(1);
            if(header.length()>4096)throw new IOException("CSV header is too long");
            String[] keys=header.split(",",-1);
            if(keys.length>100)throw new IOException("Too many columns");
            Map<String,Integer> index=new HashMap<>();
            for(int i=0;i<keys.length;i++)if(index.put(keys[i].trim(),i)!=null)throw new IOException("Duplicate CSV column");
            if(!index.containsKey("timestamp_utc")||!index.containsKey("elapsed_ms"))throw new IOException("Expected a JFS timestamp_utc and elapsed_ms header");
            EnumSet<Channel> available=EnumSet.noneOf(Channel.class);
            for(Channel c:Channel.values())if(index.containsKey(c.key))available.add(c);
            boolean powerDerived=!available.contains(Channel.POWER)&&available.contains(Channel.VOLTAGE)&&available.contains(Channel.CURRENT);
            boolean magDerived=!available.contains(Channel.MAG_FIELD)&&index.containsKey("magnetic_x_ut")&&index.containsKey("magnetic_y_ut")&&index.containsKey("magnetic_z_ut");
            if(powerDerived)available.add(Channel.POWER);
            if(magDerived)available.add(Channel.MAG_FIELD);
            if(available.isEmpty())throw new IOException("No recognized JFS measurement columns");
            ArrayList<Sample> rows=new ArrayList<>();
            long previous=-1;String ln;int line=1;
            while((ln=r.readLine())!=null){
                line++;if(ln.trim().isEmpty())continue;
                if(ln.length()>4096||rows.size()>=MAX_ROWS)throw new IOException("CSV row/size limit exceeded");
                String[] fields=ln.split(",",-1);
                if(fields.length!=keys.length)throw new IOException("CSV column mismatch at line "+line);
                try{
                    String utc=fields[index.get("timestamp_utc")].trim();
                    // Reject arbitrary text and preserve the recorded UTC instant.
                    utc=Instant.parse(utc).toString();
                    long elapsed=Long.parseLong(fields[index.get("elapsed_ms")].trim());
                    if(elapsed<0||elapsed<previous||elapsed>MAX_ELAPSED_MS)throw new IllegalArgumentException("Invalid elapsed time");
                    int segment=index.containsKey("segment")?Integer.parseInt(fields[index.get("segment")].trim()):0;
                    if(segment<0)throw new IllegalArgumentException("Invalid segment");
                    double age=value(fields,index,"system_age_ms");if(Double.isFinite(age)&&age<0)throw new IllegalArgumentException("Invalid age");
                    double[] vals=new double[Channel.values().length];
                    for(Channel c:Channel.values())vals[c.ordinal()]=value(fields,index,c.key);
                    if(powerDerived)vals[Channel.POWER.ordinal()]=DiagnosticMath.batteryWatts(vals[Channel.VOLTAGE.ordinal()],vals[Channel.CURRENT.ordinal()]);
                    if(magDerived){
                        double x=value(fields,index,"magnetic_x_ut"),y=value(fields,index,"magnetic_y_ut"),z=value(fields,index,"magnetic_z_ut");
                        vals[Channel.MAG_FIELD.ordinal()]=Math.hypot(Math.hypot(x,y),z);
                    }
                    BatteryTelemetry.Mode mode=null;
                    Integer modeCol=index.get("battery_current_mode");
                    if(modeCol!=null&&!fields[modeCol].trim().isEmpty()){
                        mode=BatteryTelemetry.Mode.valueOf(fields[modeCol].trim());
                        double supplied=value(fields,index,"battery_current_scale_to_ma");
                        if(supplied!=mode.scale)throw new IllegalArgumentException("Current scale mismatch");
                    }
                    double raw=value(fields,index,"battery_current_raw");
                    if(mode==null&&Double.isFinite(raw))throw new IllegalArgumentException("Raw current without source");
                    rows.add(new Sample(utc,elapsed,segment,age,vals,raw,mode));previous=elapsed;
                }catch(RuntimeException e){throw new IOException("Invalid JFS CSV data at line "+line,e);}
            }
            if(rows.isEmpty())throw new IOException("CSV contains no samples");
            return new Session(rows,available);
        }
    }
    private static double value(String[] fields,Map<String,Integer> index,String key){
        Integer i=index.get(key);if(i==null)return Double.NaN;
        String v=fields[i].trim();if(v.isEmpty())return Double.NaN;
        double number=Double.parseDouble(v);
        if(!Double.isFinite(number)||Math.abs(number)>1e15)throw new IllegalArgumentException("Non-finite/out-of-range measurement");
        return number;
    }
    private LiveDataModel(){}
}
