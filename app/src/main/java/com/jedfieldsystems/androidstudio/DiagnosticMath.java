package com.jedfieldsystems.androidstudio;

/** Pure calculations shared by the instrument UI and CSV recorder. */
final class DiagnosticMath {
    static double inclination(double x,double y,double z) {
        if(!Double.isFinite(x+y+z)||Math.sqrt(x*x+y*y+z*z)<0.1)return Double.NaN;
        return Math.toDegrees(Math.atan2(Math.hypot(x,y),z));
    }
    static double cpuPercent(long activeDelta,long totalDelta) {
        return totalDelta>0&&activeDelta>=0&&activeDelta<=totalDelta?100.0*activeDelta/totalDelta:Double.NaN;
    }
    static double relativeAltitude(double pressure,double reference) {
        if(!Double.isFinite(pressure)||!Double.isFinite(reference)||pressure<=0||reference<=0)return Double.NaN;
        return 44330*(1-Math.pow(pressure/reference,0.1903));
    }
    /** Returns next/previous category, or -1 for a rejected or out-of-range gesture. */
    static int swipeTarget(int current,int count,float dx,float dy,float minimum,float dominance) {
        if(current<0||current>=count||count<=0||!Float.isFinite(dx)||!Float.isFinite(dy))return -1;
        float ax=Math.abs(dx),ay=Math.abs(dy);
        if(ax<minimum||ax<=ay*dominance)return -1;
        int next=current+(dx<0?1:-1);
        return next>=0&&next<count?next:-1;
    }
    enum Check { PASS, ATTENTION, UNAVAILABLE }
    static Check reportedCheck(boolean known,boolean issue){
        return !known?Check.UNAVAILABLE:issue?Check.ATTENTION:Check.PASS;
    }
    static double availablePercent(double free,double total){
        return Double.isFinite(free)&&Double.isFinite(total)&&total>0&&free>=0&&free<=total?100.0*free/total:Double.NaN;
    }
    static Check storageCheck(double free,double total){
        double pct=availablePercent(free,total);
        return reportedCheck(Double.isFinite(pct),free<1073741824.0||pct<5.0);
    }
    static double batteryWatts(double voltage,double milliamps){
        return Double.isFinite(voltage)&&voltage>0&&Double.isFinite(milliamps)?voltage*milliamps/1000.0:Double.NaN;
    }
    static double fahrenheit(double c){return c*9.0/5.0+32.0;}
    static double inchesHg(double hpa){return hpa/33.8638866667;}
    static double feet(double meters){return meters/0.3048;}
    private DiagnosticMath(){}
}
