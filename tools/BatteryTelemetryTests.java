package com.jedfieldsystems.androidstudio;

import static com.jedfieldsystems.androidstudio.BatteryTelemetry.*;
public class BatteryTelemetryTests {
    private static void expect(double a,double b){if(!Double.isFinite(a)||Math.abs(a-b)>1e-9)throw new AssertionError(a+" != "+b);}
    private static void require(boolean v){if(!v)throw new AssertionError();}
    public static void main(String[] args){
        expect(normalize(9062,Mode.ANDROID_UA),9.062);
        expect(normalize(-3125,Mode.SAMSUNG_SYSFS_UA),-3.125);
        expect(normalize(-782,Mode.S10E_RAW_MA),-782);
        expect(normalize(0,Mode.S10E_RAW_MA),0);
        require(Double.isNaN(rawApi(Integer.MIN_VALUE)));
        require(Double.isNaN(normalize(Double.NaN,Mode.SAMSUNG_SYSFS_UA)));
        require(Double.isNaN(parseRaw("Permission denied")));
        require(Double.isNaN(parseRaw("")));
        require(Double.isNaN(parseRaw("-2147483648")));
        expect(parseRaw("  -3125 "),-3125);
        require(eligible(Mode.S10E_RAW_MA,"samsung","SM-G970U",31));
        require(!eligible(Mode.S10E_RAW_MA,"samsung","SM-G970U",30));
        require(!eligible(Mode.S10E_RAW_MA,"samsung","SM-S938U",35));
        require(!eligible(Mode.SAMSUNG_SYSFS_UA,"other","SM-G970U",31));
        require(saved("S10E_RAW_MA","samsung","SM-S938U",35)==Mode.ANDROID_UA);
        require(saved("invalid","samsung","SM-G970U",31)==Mode.ANDROID_UA);
        require(metadata(Double.NaN,Mode.SAMSUNG_SYSFS_UA).equals(",,0.001,SAMSUNG_SYSFS_UA"));
        System.out.println("PASS: standard µA, S10e candidate mA, explicit vendor µA, missing/zero, eligibility and metadata.");
    }
}
