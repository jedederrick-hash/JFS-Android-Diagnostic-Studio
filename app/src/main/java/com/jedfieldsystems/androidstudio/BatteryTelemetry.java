package com.jedfieldsystems.androidstudio;

/** Explicit current interpretation. Never infer units from magnitude or silently fall back. */
final class BatteryTelemetry {
    static final String CSV_HEADER=",battery_current_raw,battery_current_scale_to_ma,battery_current_mode";
    enum Mode {
        ANDROID_UA("Android API (µA → mA)",0.001),
        S10E_RAW_MA("S10e candidate: Android raw as mA",1.0),
        SAMSUNG_SYSFS_UA("Samsung explicit sysfs µA",0.001);
        final String label;
        final double scale;
        Mode(String label,double scale){this.label=label;this.scale=scale;}
        String source(){return this==SAMSUNG_SYSFS_UA?"batt_current_ua_now":"BatteryManager CURRENT_NOW";}
    }
    static boolean eligible(Mode mode,String manufacturer,String model,int api){
        if(mode==Mode.ANDROID_UA)return true;
        if(!"samsung".equalsIgnoreCase(manufacturer))return false;
        return mode==Mode.SAMSUNG_SYSFS_UA||("SM-G970U".equalsIgnoreCase(model)&&api==31);
    }
    static Mode saved(String name,String manufacturer,String model,int api){
        Mode mode;
        try{mode=Mode.valueOf(name);}catch(RuntimeException ex){return Mode.ANDROID_UA;}
        return eligible(mode,manufacturer,model,api)?mode:Mode.ANDROID_UA;
    }
    static double rawApi(int raw){return raw==Integer.MIN_VALUE?Double.NaN:raw;}
    static double normalize(double raw,Mode mode){return Double.isFinite(raw)?raw*mode.scale:Double.NaN;}
    static double parseRaw(String value){
        try{long raw=Long.parseLong(value.trim());return raw==Integer.MIN_VALUE||Math.abs((double)raw)>Integer.MAX_VALUE?Double.NaN:raw;}
        catch(RuntimeException e){return Double.NaN;}
    }
    static String metadata(double raw,Mode mode){
        if(mode==null)return ",,,";
        return ","+(Double.isFinite(raw)?Double.toString(raw):"")+","+mode.scale+","+mode.name();
    }
    private BatteryTelemetry(){}
}
