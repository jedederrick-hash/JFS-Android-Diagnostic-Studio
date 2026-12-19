package com.jedfieldsystems.androidstudio;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.jedfieldsystems.androidstudio.LiveDataModel.*;

public class LiveDataTests {
    private static final String T="2026-12-19T19:48:56.204Z";
    private static void expect(double actual,double expected,double tol){
        if(!Double.isFinite(actual)||Math.abs(actual-expected)>tol)throw new AssertionError(actual+" expected "+expected);
    }
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    private static Sample sample(long ms,int segment,double voltage,double current){
        double[] values=new double[Channel.values().length];Arrays.fill(values,Double.NaN);
        values[Channel.VOLTAGE.ordinal()]=voltage;values[Channel.CURRENT.ordinal()]=current;
        values[Channel.POWER.ordinal()]=DiagnosticMath.batteryWatts(voltage,current);
        return new Sample(T,ms,segment,42,values);
    }
    private static void rejects(String csv)throws Exception{
        try{parse(csv);throw new AssertionError("Malformed input accepted");}catch(IOException ok){}
    }
    public static void main(String[] args)throws Exception{
        List<Sample> data=Arrays.asList(sample(0,0,4.0,100),sample(250,0,4.2,-200),sample(500,0,Double.NaN,300),sample(800,1,4.1,500));
        List<Sample> visible=window(data,500,250);
        require(visible.size()==2&&visible.get(0).elapsedMs==250&&visible.get(1).elapsedMs==500,"Window includes boundaries, excludes future");
        require(window(data,50,5).isEmpty(),"No interpolation into gaps");
        Stats st=stats(data,Channel.VOLTAGE,false,false);
        expect(st.count,3,0);expect(st.latest,4.1,0);expect(st.min,4.0,0);expect(st.max,4.2,0);expect(st.mean,4.1,1e-12);
        require(Double.isNaN(stats(visible,Channel.VOLTAGE,false,false).latest),"Newest missing sample stays unavailable");
        require(stats(data,Channel.CPU,false,false).count==0,"Unavailable channel is not a zero");
        require(Double.isNaN(stats(data,Channel.CPU,false,false).mean),"No fabricated average");
        require(connected(data.get(0),data.get(1)),"Continuous sample connection");
        require(!connected(data.get(2),data.get(3)),"Pause gap breaks line");
        require(!connected(sample(0,0,4,0),sample(4000,0,4,0)),"Long gap breaks line");
        expect(playbackPosition(2000,1000,2,10000),4000,0);
        expect(playbackPosition(2000,1000,.5,10000),2500,0);
        expect(playbackPosition(2000,10000,4,10000),10000,0);
        expect(playbackPosition(2000,-20,1,10000),2000,0);
        expect(Channel.TEMPERATURE.display(26.1,true,false),78.98,1e-9);
        expect(Channel.PRESSURE.display(1013.25,true,false),29.9213,.0001);
        expect(Channel.ACCEL_X.display(9.80665,false,true),1,1e-12);
        expect(Channel.ALTITUDE.display(1,true,false),3.28084,.0001);
        require(Channel.TEMPERATURE.unit(true,false).equals("°F"),"Display unit");
        require(Channel.TEMPERATURE.key.equals("battery_temp_c"),"Canonical CSV name");
        Buffer buffer=new Buffer();
        for(int i=0;i<700;i++)buffer.append(sample(i*250L,0,4,0));
        Session snap=buffer.snapshot();
        require(snap.rows.size()==481,"120-second rolling window inclusive");
        expect(snap.last()-snap.first(),120000,0);
        buffer.append(sample(500000,1,4,0));require(buffer.snapshot().rows.size()==1,"Old segment expires");
        buffer.clear();require(buffer.isEmpty(),"Clear live source");
        for(int i=0;i<700;i++)buffer.append(sample(i,0,4,0));
        require(buffer.snapshot().rows.size()==LIVE_MAX_ROWS,"Hard row limit");
        String exported=exportCsv(data,Arrays.asList(Channel.VOLTAGE,Channel.CURRENT,Channel.POWER));
        require(exported.startsWith("timestamp_utc,elapsed_ms,segment,system_age_ms,voltage_v,current_ma,battery_power_w"+BatteryTelemetry.CSV_HEADER+"\n"),"Selected channel CSV schema");
        Session parsed=read(new ByteArrayInputStream(exported.getBytes(StandardCharsets.UTF_8)));
        require(parsed.rows.size()==4&&parsed.rows.get(3).segment==1,"Round-trip segments");
        require(parsed.rows.get(2).elapsedMs==500,"Round-trip elapsed time");
        require(parsed.rows.get(0).utc.equals(T),"Round-trip UTC timestamp");
        require(Double.isNaN(parsed.rows.get(2).get(Channel.VOLTAGE)),"Round-trip blank");
        expect(parsed.rows.get(1).get(Channel.POWER),-.84,1e-12);
        expect(parsed.rows.get(3).systemAgeMs,42,0);
        require(parsed.rows.get(0).currentMode==null,"Legacy metadata stays unknown");
        String header="timestamp_utc,elapsed_ms,voltage_v,current_ma"+BatteryTelemetry.CSV_HEADER+"\n";
        Session candidate=parse(header+T+",0,4.2,-782,-782,1.0,S10E_RAW_MA\n");
        require(candidate.rows.get(0).currentMode==BatteryTelemetry.Mode.S10E_RAW_MA,"Candidate interpretation preserved");
        expect(candidate.rows.get(0).currentRaw,-782,0);
        Session candidateRoundTrip=parse(exportCsv(candidate.rows,Arrays.asList(Channel.VOLTAGE,Channel.CURRENT,Channel.POWER)));
        require(candidateRoundTrip.rows.get(0).currentMode==BatteryTelemetry.Mode.S10E_RAW_MA,"Candidate provenance roundtrip");
        expect(candidateRoundTrip.rows.get(0).get(Channel.POWER),-3.2844,1e-12);
        rejects(header+T+",0,4.2,-782,-782,0.001,S10E_RAW_MA\n");
        rejects(header+T+",0,4.2,-782,-782,1.0,UNKNOWN\n");
        // Same columns as legacy recorder (including the three magnetic axes).
        String legacy="timestamp_utc,elapsed_ms,battery_percent,voltage_v,battery_temp_c,current_ma,charge_mah,available_ram_mib,storage_free_gib,cpu_total_percent,accel_x_m_s2,accel_y_m_s2,accel_z_m_s2,accel_age_ms,gyro_x_rad_s,gyro_y_rad_s,gyro_z_rad_s,gyro_age_ms,magnetic_x_ut,magnetic_y_ut,magnetic_z_ut,mag_age_ms,pressure_hpa,pressure_age_ms,light_lux,light_age_ms,proximity_cm,proximity_age_ms,inclination_deg,magnetic_heading_deg,total_accel_g,linear_accel_g,altitude_reference_hpa,relative_altitude_m\n";
        String legacyRow=T+",0,100,4.295,26.1,-200,3000,2416,93.4,,0,0,9.80665,40,0,0,0,50,3,4,0,40,998.9,40,10,2080,5,52000,0,180,1,0,998.9,0\n";
        Session prior=parse("\uFEFF"+legacy.replace("\n","\r\n")+legacyRow.replace("\n","\r\n"));
        expect(prior.rows.get(0).get(Channel.VOLTAGE),4.295,1e-12);
        expect(prior.rows.get(0).get(Channel.POWER),-.859,1e-12);
        expect(prior.rows.get(0).get(Channel.MAG_FIELD),5,1e-12);
        require(Double.isNaN(prior.rows.get(0).get(Channel.CPU)),"Legacy restricted field remains blank");
        require(Double.isNaN(prior.rows.get(0).systemAgeMs),"Legacy system age unknown");
        require(prior.available.contains(Channel.POWER)&&prior.available.contains(Channel.MAG_FIELD),"Derived channels discovered");
        String subset=exportCsv(data,Collections.singletonList(Channel.VOLTAGE));
        Session only=parse(subset);
        require(only.available.equals(EnumSet.of(Channel.VOLTAGE)),"Subset excludes absent channels");
        require(Double.isNaN(only.rows.get(1).get(Channel.CURRENT)),"Missing column remains unavailable");
        require(csvCell("sensor, \"name\"").equals("\"sensor, \"\"name\"\"\""),"Health CSV escaping");
        rejects("bad,header\n1,2\n");
        rejects("timestamp_utc,elapsed_ms,voltage_v,voltage_v\n"+T+",0,4,4\n");
        rejects("timestamp_utc,elapsed_ms,other\n"+T+",0,1\n");
        rejects("timestamp_utc,elapsed_ms,voltage_v\ninvalid,0,4\n");
        rejects("timestamp_utc,elapsed_ms,voltage_v\n"+T+",100,4\n"+T+",50,4\n");
        rejects("timestamp_utc,elapsed_ms,voltage_v\n"+T+",0,NaN\n");
        rejects("timestamp_utc,elapsed_ms,voltage_v\n"+T+",0,Infinity\n");
        rejects("timestamp_utc,elapsed_ms,voltage_v\n"+T+",0,4,5\n");
        rejects("timestamp_utc,elapsed_ms,voltage_v\n");
        rejects("timestamp_utc,elapsed_ms,segment,voltage_v\n"+T+",0,-1,4\n");
        StringBuilder large=new StringBuilder("timestamp_utc,elapsed_ms,voltage_v\n");
        for(int i=0;i<=MAX_ROWS;i++)large.append(T).append(',').append(i).append(",4\n");
        rejects(large.toString());
        try{read(new ByteArrayInputStream(new byte[MAX_BYTES+1]));throw new AssertionError("Oversized input accepted");}catch(IOException ok){}
        System.out.println("PASS: graph windows, missing data, statistics, pause gaps, playback timing, retention, units, legacy CSV, selected-channel export round-trip, and malformed/oversized CSV rejection.");
    }
}
