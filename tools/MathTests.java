package com.jedfieldsystems.androidstudio;
public class MathTests {
    private static void expect(double a,double b,double tolerance){
        if(!Double.isFinite(a)||Math.abs(a-b)>tolerance)throw new AssertionError(a+" expected "+b);
    }
    private static void unavailable(double v){if(!Double.isNaN(v))throw new AssertionError("Expected unavailable");}
    private static void check(DiagnosticMath.Check actual,DiagnosticMath.Check expected){
        if(actual!=expected)throw new AssertionError(actual+" expected "+expected);
    }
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
        expect(DiagnosticMath.swipeTarget(2,6,-100,5,64,1.5f),3,0);
        expect(DiagnosticMath.swipeTarget(2,6,100,5,64,1.5f),1,0);
        expect(DiagnosticMath.swipeTarget(0,6,100,0,64,1.5f),-1,0);
        expect(DiagnosticMath.swipeTarget(5,6,-100,0,64,1.5f),-1,0);
        expect(DiagnosticMath.swipeTarget(2,6,-30,0,64,1.5f),-1,0);
        expect(DiagnosticMath.swipeTarget(2,6,-100,80,64,1.5f),-1,0);
        expect(DiagnosticMath.swipeTarget(2,6,0,120,64,1.5f),-1,0);
        expect(DiagnosticMath.swipeTarget(2,6,Float.NaN,0,64,1.5f),-1,0);
        expect(DiagnosticMath.swipeTarget(6,8,-100,0,64,1.5f),7,0);
        expect(DiagnosticMath.swipeTarget(7,8,-100,0,64,1.5f),-1,0);
        expect(DiagnosticMath.swipeTarget(7,8,100,0,64,1.5f),6,0);
        expect(DiagnosticMath.swipeTarget(7,9,-100,0,64,1.5f),8,0);
        expect(DiagnosticMath.swipeTarget(8,9,-100,0,64,1.5f),-1,0);
        expect(DiagnosticMath.swipeTarget(8,9,100,0,64,1.5f),7,0);
        expect(DiagnosticMath.swipeTarget(8,10,-100,0,64,1.5f),9,0);
        expect(DiagnosticMath.swipeTarget(9,10,-100,0,64,1.5f),-1,0);
        expect(DiagnosticMath.swipeTarget(9,10,100,0,64,1.5f),8,0);
        expect(DiagnosticMath.fahrenheit(0),32,0.0001);
        expect(DiagnosticMath.fahrenheit(26.4),79.52,0.0001);
        expect(DiagnosticMath.inchesHg(1013.25),29.9213,0.0001);
        expect(DiagnosticMath.feet(1),3.28084,0.0001);
        unavailable(DiagnosticMath.fahrenheit(Double.NaN));
        unavailable(DiagnosticMath.inchesHg(Double.NaN));
        unavailable(DiagnosticMath.feet(Double.NaN));
        expect(DiagnosticMath.batteryWatts(4.163,361),1.502843,0.000001);
        expect(DiagnosticMath.batteryWatts(4,-500),-2,0.0001);
        expect(DiagnosticMath.batteryWatts(4,0),0,0.0001);
        unavailable(DiagnosticMath.batteryWatts(0,100));
        unavailable(DiagnosticMath.batteryWatts(4,Double.NaN));
        expect(DiagnosticMath.availablePercent(25,100),25,0);
        expect(DiagnosticMath.availablePercent(0,100),0,0);
        unavailable(DiagnosticMath.availablePercent(100,0));
        unavailable(DiagnosticMath.availablePercent(101,100));
        unavailable(DiagnosticMath.availablePercent(-1,100));
        unavailable(DiagnosticMath.availablePercent(Double.NaN,100));
        check(DiagnosticMath.reportedCheck(false,true),DiagnosticMath.Check.UNAVAILABLE);
        check(DiagnosticMath.reportedCheck(false,false),DiagnosticMath.Check.UNAVAILABLE);
        check(DiagnosticMath.reportedCheck(true,true),DiagnosticMath.Check.ATTENTION);
        check(DiagnosticMath.reportedCheck(true,false),DiagnosticMath.Check.PASS);
        double gib=1073741824.0;
        check(DiagnosticMath.storageCheck(4*gib,100*gib),DiagnosticMath.Check.ATTENTION);
        check(DiagnosticMath.storageCheck(0.9*gib,8*gib),DiagnosticMath.Check.ATTENTION);
        check(DiagnosticMath.storageCheck(gib,20*gib),DiagnosticMath.Check.PASS);
        check(DiagnosticMath.storageCheck(0,20*gib),DiagnosticMath.Check.ATTENTION);
        check(DiagnosticMath.storageCheck(Double.NaN,20*gib),DiagnosticMath.Check.UNAVAILABLE);
        check(DiagnosticMath.storageCheck(21*gib,20*gib),DiagnosticMath.Check.UNAVAILABLE);
        check(DiagnosticMath.storageCheck(1,0),DiagnosticMath.Check.UNAVAILABLE);
        System.out.println("PASS: inclination, CPU counter deltas, relative altitude, unavailable values, swipe direction/threshold/boundaries, unit conversions, signed power, health checks, and storage threshold boundaries.");
    }
}
