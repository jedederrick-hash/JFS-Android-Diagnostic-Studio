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
    private DiagnosticMath(){}
}
