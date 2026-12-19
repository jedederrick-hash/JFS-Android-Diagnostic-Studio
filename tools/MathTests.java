package com.jedfieldsystems.androidstudio;
public class MathTests {
    private static void expect(double a,double b,double tolerance){
        if(!Double.isFinite(a)||Math.abs(a-b)>tolerance)throw new AssertionError(a+" expected "+b);
    }
    private static void unavailable(double v){if(!Double.isNaN(v))throw new AssertionError("Expected unavailable");}
    public static void main(String[] args){
        expect(DiagnosticMath.inclination(0,0,9.80665),0,0.001);
        expect(DiagnosticMath.inclination(9.80665,0,0),90,0.001);
        expect(DiagnosticMath.inclination(0,0,-9.80665),180,0.001);
        expect(DiagnosticMath.inclination(0.16869,0.09631,9.80160),1.136,0.01);
        unavailable(DiagnosticMath.inclination(0,0,0));
        unavailable(DiagnosticMath.inclination(Double.NaN,0,9.8));
        expect(DiagnosticMath.cpuPercent(25,100),25,0.0001);
        expect(DiagnosticMath.cpuPercent(0,100),0,0.0001);
        expect(DiagnosticMath.cpuPercent(100,100),100,0.0001);
        unavailable(DiagnosticMath.cpuPercent(5,0));
        unavailable(DiagnosticMath.cpuPercent(-1,100));
        unavailable(DiagnosticMath.cpuPercent(101,100));
        expect(DiagnosticMath.relativeAltitude(1000,1000),0,0.001);
        expect(DiagnosticMath.relativeAltitude(999,1000),8.44,0.1);
        unavailable(DiagnosticMath.relativeAltitude(1000,Double.NaN));
        unavailable(DiagnosticMath.relativeAltitude(0,1000));
        System.out.println("PASS: inclination, CPU counter deltas, relative pressure altitude, unavailable values.");
    }
}
