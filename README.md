# JFS Android Diagnostic Studio v0.2.0
**JED Field Systems | Native Android instrument and diagnostic toolkit**

This is the Android source project derived from the S10e and S25 Ultra ADB experiments conducted December 19, 2026. It is a separate app from JFS Diagnostic Studio Mobile, with package name com.jedfieldsystems.androidstudio. Java/framework UI; no third-party runtime libraries, internet permission, root access or server dependency.

## Build and install
The existing project repository is the source of truth. This update changes application source, tests, and documentation; the GitHub Actions signing configuration and application ID are unchanged.

### GitHub Actions (recommended)
1. Apply the v0.2.0 Git patch to the signed v0.1.1 baseline in the existing repository. Use `git apply --check` before applying; review `git status` and `git diff`, then commit and push. Do not replace the project or create a new repository.
2. The push changing app/build files triggers **Build JFS Android Diagnostics APK**. Wait for calculation tests, Gradle compilation, lint, APK signing, certificate verification and SHA-256 checksum.
3. Download **JFS_Android_Diagnostics_v0.2.0_Signed_APK** from the completed run's Artifacts section, extract the ZIP, and compare the SHA-256 of the APK with SHA256.txt. The public signer fingerprint in SIGNER_SHA256.txt must equal the verified previous JFS signer.
4. On a trusted PC with ADB, use `adb devices` and `adb -s SERIAL shell getprop ro.product.model` with the actual target serial to check the device model. Test on a spare/test device first. If the previous build already has the same JFS signer, install the extracted APK in place: `adb -s SERIAL install -r .\JFS_Android_Diagnostics_v0.2.0-signed-debug.apk`. The package is unchanged and versionCode increases to 3. Do not uninstall the existing app to work around a signature mismatch; investigate the signing certificate first and export important records.
5. Launch **JFS Android Diagnostics** and confirm v0.2.0. Install/update changes system and app data; do not use an evidence device before preservation needs are resolved.

### Persistent signing (GitHub Actions)
Repository Actions secrets must contain:
- JFS_SIGNING_KEYSTORE_BASE64: Base64 of the encrypted PKCS12 file generated locally using Java keytool.
- JFS_SIGNING_PASSWORD: The private PKCS12 password (the same password protects the key); alias is jfs-android.

Never put password text, base64 key material or keystore files in Git. The workflow signs only after Gradle compile/lint, uses a temporary restricted runner directory with cleanup on exit, and passes the password via an environment reference to keytool/apksigner rather than a literal command-line password. It rejects missing secrets, validates the APK and checks that the sole APK signer equals the public certificate derived from the configured keystore. No ephemeral debug-signed APK is distributed by the workflow. Artifact names automatically follow the numeric versionName.

Optional but recommended: add an Actions repository variable named JFS_SIGNING_CERT_SHA256 containing the public SHA-256 certificate fingerprint (hexadecimal, with or without colons). Obtain it independently with keytool -list -v on the secure local keystore, compare it with SIGNER_SHA256.txt from the first signed build, and use that pinned value for future builds. Do not replace the signing key once the permanent signed app is installed. Keep encrypted offline backups of the keystore and keep the password in a password manager. These builds remain debuggable and intended for private development; do not publish them as production releases.

### Local build
Use Android Studio or install JDK 17, Gradle 8.9, Android SDK platform 35 and Build Tools 34.0.0. Set ANDROID_HOME (or local.properties sdk.dir). From the project root run:
    gradle :app:assembleDebug :app:lintDebug
APK location: app/build/outputs/apk/debug/app-debug.apk. This local default debug artifact uses a different signing key and must not be installed over the persistent JFS-signed version.
No Gradle wrapper binary is included; GitHub Actions installs the pinned Gradle version.
Configuration: Android Gradle plugin 8.7.3, Java 17, target/compile API 35, min API 26 (Android 8+).
Both Samsung test phones meet the minimum OS requirement. Actual compatibility must be verified on hardware.

## Changes in v0.2.0
- Expanded Overview with battery charge, available RAM/storage progress bars, time since boot (including sleep), local snapshot timestamp, Android power-saver state and estimated signed net battery power (voltage × current, not charger-input wattage).
- System Health workspace: four explicit PASS / ATTENTION / UNAVAILABLE checks for Android-reported battery health, thermal mitigation, low-memory status and app-data filesystem space. The latter uses a JFS advisory threshold of less than 1 GiB OR less than 5% available. Battery status is not battery capacity/ASOC. A missing or unsupported value is not a fault.
- The live Overview shows current check counts. Health scans create static snapshots with UTC time, device model, Android version, supporting values and sensor-registration/event observations (not scored). Export the selected snapshot as a TXT through Android's document picker. Reports are not automatically stored, uploaded, or overwritten with live readings.
- Settings are saved locally: Performance (default), Balanced, or Battery saver profile; Metric/US temperature, pressure, relative altitude; accelerometer axes in m/s² or g. Display values and chart labels use the selected units; CSV schema and underlying measurements stay unchanged. Health report retains the units in use at scan time.
- Performance targets 50 ms sensor UI, 250 ms chart, and 500 ms system polling; Balanced targets 200/500/1,000 ms; Battery saver targets 500/1,000/2,000 ms. Each profile requests a different Android sensor sampling delay. Polling targets do not guarantee hardware or UI throughput. The independent recorder targets 1 s, with system polling target capped at 1 s while recording.
- Eight swipe-linked categories; preserved original workspace order and appended Health and Settings. No changes to permissions, application ID, signing workflow or storage location of saved CSV sessions.

## Changes in v0.1.1
- Swipe left/right on normal app content to move to the next/previous category. The category indicator scrolls into view automatically. Vertical scrolling, pinch/multiple fingers, and the touch-test grid retain their original behavior. No wrap at the first/last category.
- Instrument readout target 100 ms, chart target 250 ms, system snapshot target 500 ms. Recorder remains approximately 1 Hz. Actual sensor reporting and system polling intervals can vary; this does not change the battery fuel gauge's native update rate.
- Migrated GitHub Actions away from the deprecated Node 20 runtime versions. Retained Android SDK 35, Java 17, and Gradle 8.9.
- The CI build now re-signs its aligned debug APK with the persistent JFS certificate and publishes only the verified signed artifact. Export CSV sessions before the one-time transition.

## Workspaces
- **Overview:** live health summary; battery percent/status/voltage/current/power/charge counter/temperature, Android thermal status, uptime and metered available RAM/storage. Per-core current clocks and interval CPU usage are best-effort; Android production apps often cannot read the required sysfs and procfs nodes. N/A is intentional.
- **Instruments:** live Android standard sensor events; acceleration, gyroscope, magnetic heading and field, light, proximity, pressure, inclination/bubble, total and linear G-force, relative altitude zeroed by the user. Select a metric for a scrolling last-90-sample graph. Readout, chart and system intervals follow the selected profile (Performance defaults to 20 Hz / 4 Hz / 2 Hz targets). Acquisition rates depend on device and sensor type. Accelerometer/gyroscope/magnetic readings show event age. On-change sensors may retain valid unchanged values with older timestamps; no events means unavailable. The app sees the values Android exposes, not the full vendor sensor dump.
- **Hardware:** model, firmware, board/SoC, Android and security-patch versions, display mode, renderer/vendor/context via a tiny offscreen EGL context, selected Android feature flags, complete reported sensor inventory, attached USB devices/interfaces/endpoints. USB enumeration is read-only and does not claim interfaces or open the VCI.
- **Test lab:** touch grid, solid display-color tests, 350-ms low-level audible test tone via current media output, 150-ms vibration. Explicit user taps trigger tests; visual/audio pass/fail is up to the user. Not a repair procedure or a certified measurement tool.
- **Recorder:** ~1-Hz foreground logger (actual interval can be longer), max 3,600 rows per session. Time in UTC plus elapsed monotonic milliseconds; absent measurements use empty cells. Stop, backgrounding, or the sample limit saves CSV into app-private history. Select a session and export to your chosen document location. No background recording, no automatic upload.
- **Health:** on-demand system status report with explicit scope, timestamp, four check results and unscored sensor observations; export TXT on request.
- **Settings:** locally persisted refresh profile and display units (CSV remains canonical).
- **ADB:** user-selected static diagnostic TXT preview, capped at 128 KiB. Run the supplied PowerShell helper for supported deeper readings; script writes only a report to the PC and prints its SHA-256. Copy that report to a test phone only if desired, then import it. Imported report content is not presented as live or parsed into sensor fields.

## Optional ADB capture (Windows PowerShell 5.1)
The tools/Capture-ADB-Diagnostics.ps1 helper uses ADB already on PATH. It fails when no device or multiple devices are connected unless an authorized device is explicitly selected.
    powershell -NoProfile -File .\tools\Capture-ADB-Diagnostics.ps1
or specify -Serial and -OutputDirectory to select an authorized target and PC folder. If the local policy requires script approval, review the script before running it; do not globally weaken your execution policy.
Collection includes battery, thermal/HAL/counter data, clocks, firmware, USB drivers, selected kernel options and display configuration. Unavailable/permission denied outcomes remain in the text. No install, reboot, root, log clearing, setting change, USB interface claim or file push occurs. Ordinary ADB diagnostics may nonetheless affect transient logs and system activity.

## Important boundaries
- **S10e evidence preservation:** Installing the app, even with minimal permissions, modifies package records and device storage. Do not install on the Matthews evidence phone until preservation needs are resolved. Test on the S25 Ultra or another test phone first. ADB capture is observational but not forensic-neutral; it is not a complete forensic image or acquisition.
- Native RNDIS host support was explicitly disabled in both observed Samsung kernel configs; USB descriptor discovery does not prove Bosch VCI network or vehicle communication. This app never sends vehicle traffic.
- Only normal VIBRATE permission is declared; no microphone, location, camera, Bluetooth, broad storage, or INTERNET permission. Ordinary Android apps cannot run privileged dumpsys commands. Vendor-only battery ASOC, cycle counters, individual HAL thermal readings, CCT fields, raw input device nodes and deeper diagnostics are ADB/privileged-only or unavailable.
- Compass uses magnetic north, device-natural axes, not rotation-corrected screen coordinates; susceptible to interference and device calibration. Inclination assumes a stationary device. Total G includes gravity; linear G uses Android's linear acceleration sensor if available. Relative altitude is a pressure-based approximation relative to a user-established baseline; weather changes and model assumptions affect it. Light/pressure are not calibrated measurement instruments; proximity sensors may be binary. No sound pressure meter or GPS satellite scanner included in this first release.
- Current sign follows Android BatteryManager's reported convention; fuel gauge support and vendor behavior vary. Battery health status is not remaining capacity/ASOC. Clock rates are not workload.
- Native data recording is limited to the foreground, app-private sessions survive regular app relaunches, active unsaved data can be lost if the process is killed before pause/stop. App uninstall clears those records. Export important sessions.
- The display test covers the app/dialog content area, not necessarily every pixel behind system navigation or cutouts. The audio follows the current media route.
- Failures should be reported with model, Android release, page, steps and any crash text. This is a debug engineering prototype, not a verified release.

## Acceptance checklist for v0.2.0
1. Actions workflow succeeds (math tests, assembleDebug, lintDebug, persistent signing); APK checksum and public signer fingerprint match. For an in-place update, first make a disposable saved CSV on the previously signed v0.1.1, then verify it survives install -r. Confirm versionName 0.2.0 and versionCode 3.
2. Install on S25 Ultra or another authorized test phone. Verify horizontal swipe navigation from scrolled content, no accidental page switch while vertical scrolling or touching the test grid, and selected category visibility. Confirm launcher opens; no internet, root, location, microphone or file-wide permission prompt. Check content fits in portrait/landscape and navigation bars/cutout.
3. Overview: battery, memory, storage and thermal status populate; inaccessible CPU values show N/A. Validate against ADB without expecting exact simultaneous measurements.
4. Instruments: move/lay phone flat; inclination approximates 0 / 90 / 180 degrees for stationary positions. Cover light sensor, change pressure if practical, inspect sensor age and plot. Confirm unavailable sensors are N/A, no made-up values. Test relative altitude zero.
5. Hardware: renderer and display shown, inventory matches available phone sensors; USB count changes with a supported USB accessory after manual refresh. Disconnect accessory and refresh. NO vehicle connection is required.
6. Touch grid and color tests function, tap color screen to dismiss. Use safe media volume and test vibration.
7. Start recording, wait ~5 s, stop, select and export CSV. Verify header + sample rows, UTC and ages, blanks for unsupported fields. Background app during another recording and verify session is saved. Restart app and select prior saved session.
8. Import a PC diagnostic TXT, verify it is clearly static and can be cleared; no auto-upload or executable commands.
9. Health: run a scan, compare the four statuses and displayed values with Android/ADB observations. Do not fill storage or induce thermal throttling to trigger a warning. Missing optional sensor events must not be scored as faults. Confirm the captured report text remains frozen until a new scan; export TXT and compare to displayed report.
10. Settings: select US units and acceleration g; verify °F, inHg, ft, g on readouts and corresponding trend labels. Change pressure zero and verify graph resets. Select each refresh profile; verify live instruments respond, no long UI stalls, and recorder remains approximately 1 Hz with unchanged CSV header/units. Restart app to confirm settings persist. Switch back to Metric/Performance as desired.
11. Check S10e compatibility only when authorized to alter that phone; compare any platform-restricted values without attempting bypasses.
