# JFS Android Diagnostic Studio v0.1.1
**JED Field Systems | Native Android instrument and diagnostic toolkit**

This is the Android source project derived from the S10e and S25 Ultra ADB experiments conducted December 19, 2026. It is a separate app from JFS Diagnostic Studio Mobile, with package name com.jedfieldsystems.androidstudio. Java/framework UI; no third-party runtime libraries, internet permission, root access or server dependency.

## Build and install
**This archive contains source, not an APK.** The Android SDK is not installed in the authoring environment. Java syntax was parsed and the pure-Java math tests executed, but Android linking, lint, installation and device testing remain pending.

### GitHub Actions (recommended)
1. Extract this ZIP into a new folder on the home desktop. Open the extracted JFS_Android_Diagnostic_Studio directory.
2. Create a new private GitHub repository for this project, separate from the existing JFS Diagnostic Studio Mobile repository. Copy/commit all project contents to the repository root, including the hidden .github directory, not an enclosing release ZIP. The root must contain settings.gradle, build.gradle, app/, tools/ and .github/workflows/build-android.yml.
3. In GitHub Actions, select **Build JFS Android Diagnostics APK**, then **Run workflow**. A push changing the app/build files also triggers it.
4. Wait for all steps to pass: calculation tests, Gradle compilation, Android lint, persistent APK signing, certificate verification and SHA-256 checksum.
5. In the completed run's Artifacts section, download **JFS_Android_Diagnostics_v0.1.1_Signed_APK** and extract its ZIP. It contains the signed-debug APK, SHA256.txt, SIGNER.txt, and SIGNER_SHA256.txt.
6. Compare the SHA-256 with PowerShell: Get-FileHash -Algorithm SHA256 .\JFS_Android_Diagnostics_v0.1.1-signed-debug.apk
7. Test first on the S25 Ultra or a separate spare device. If it is authorized for ADB, use adb devices and then adb -s YOUR_DEVICE_SERIAL install .\JFS_Android_Diagnostics_v0.1.1-signed-debug.apk (replace YOUR_DEVICE_SERIAL with the selected device's actual serial). Do not use -r initially. Check the device model/serial before installing. The permanent JFS-signed APK remains a debug build. The initial transition from the old runner-signed APK requires a one-time uninstall (export its app-private CSV sessions first); subsequent builds signed with the same JFS key use adb install -r for normal updates.
8. Launch **JFS Android Diagnostics** on the phone.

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

## Changes in v0.1.1
- Swipe left/right on normal app content to move to the next/previous category. The category indicator scrolls into view automatically. Vertical scrolling, pinch/multiple fingers, and the touch-test grid retain their original behavior. No wrap at the first/last category.
- Instrument readout target 100 ms, chart target 250 ms, system snapshot target 500 ms. Recorder remains approximately 1 Hz. Actual sensor reporting and system polling intervals can vary; this does not change the battery fuel gauge's native update rate.
- Migrated GitHub Actions away from the deprecated Node 20 runtime versions. Retained Android SDK 35, Java 17, and Gradle 8.9.
- The CI build now re-signs its aligned debug APK with the persistent JFS certificate and publishes only the verified signed artifact. Export CSV sessions before the one-time transition.

## Workspaces
- **Overview:** battery percent/status/voltage/current/charge counter/temperature, Android thermal status, available RAM and app-data filesystem storage. Per-core current clocks and interval CPU usage are best-effort; Android production apps often cannot read the required sysfs and procfs nodes. N/A is intentional.
- **Instruments:** live Android standard sensor events; acceleration, gyroscope, magnetic heading and field, light, proximity, pressure, inclination/bubble, total and linear G-force, relative altitude zeroed by the user. Select a metric for a scrolling last-90-sample graph (approx. 4 Hz). Instrument readouts target 10 Hz; system snapshots target 2 Hz. Acquisition rates depend on device and sensor type. Accelerometer/gyroscope/magnetic readings show event age. On-change sensors may retain valid unchanged values with older timestamps; no events means unavailable. The app sees the values Android exposes, not the full vendor sensor dump.
- **Hardware:** model, firmware, board/SoC, Android and security-patch versions, display mode, renderer/vendor/context via a tiny offscreen EGL context, selected Android feature flags, complete reported sensor inventory, attached USB devices/interfaces/endpoints. USB enumeration is read-only and does not claim interfaces or open the VCI.
- **Test lab:** touch grid, solid display-color tests, 350-ms low-level audible test tone via current media output, 150-ms vibration. Explicit user taps trigger tests; visual/audio pass/fail is up to the user. Not a repair procedure or a certified measurement tool.
- **Recorder:** ~1-Hz foreground logger (actual interval can be longer), max 3,600 rows per session. Time in UTC plus elapsed monotonic milliseconds; absent measurements use empty cells. Stop, backgrounding, or the sample limit saves CSV into app-private history. Select a session and export to your chosen document location. No background recording, no automatic upload.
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

## Acceptance checklist for v0.1.1
1. Actions workflow succeeds (math tests, assembleDebug, lintDebug); checksum matches.
2. Install on S25 Ultra or another authorized test phone. Verify horizontal swipe navigation from scrolled content, no accidental page switch while vertical scrolling or touching the test grid, and selected category visibility. Confirm launcher opens; no internet, root, location, microphone or file-wide permission prompt. Check content fits in portrait/landscape and navigation bars/cutout.
3. Overview: battery, memory, storage and thermal status populate; inaccessible CPU values show N/A. Validate against ADB without expecting exact simultaneous measurements.
4. Instruments: move/lay phone flat; inclination approximates 0 / 90 / 180 degrees for stationary positions. Cover light sensor, change pressure if practical, inspect sensor age and plot. Confirm unavailable sensors are N/A, no made-up values. Test relative altitude zero.
5. Hardware: renderer and display shown, inventory matches available phone sensors; USB count changes with a supported USB accessory after manual refresh. Disconnect accessory and refresh. NO vehicle connection is required.
6. Touch grid and color tests function, tap color screen to dismiss. Use safe media volume and test vibration.
7. Start recording, wait ~5 s, stop, select and export CSV. Verify header + sample rows, UTC and ages, blanks for unsupported fields. Background app during another recording and verify session is saved. Restart app and select prior saved session.
8. Import a PC diagnostic TXT, verify it is clearly static and can be cleared; no auto-upload or executable commands.
9. Check S10e compatibility only when authorized to alter that phone; compare any platform-restricted values without attempting bypasses.
