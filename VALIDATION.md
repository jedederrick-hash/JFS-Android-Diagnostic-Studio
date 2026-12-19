# Development validation
- Java 17 language syntax: parsed MainActivity.java, DiagnosticMath.java and MathTests.java using JDK compiler parser.
- Pure calculations: compiled and executed a host-JVM test harness covering face-up/upright/face-down inclination, captured S10e reference vector, invalid vectors, CPU interval utilization boundaries, relative pressure altitude and missing data. PASS.
- Project XML, ZIP integrity and source files checked separately during packaging.
- No Android SDK, Gradle installation or physical Android device available to this authoring environment. APK compilation, Android lint, UI runtime and hardware access remain unverified. The included Actions workflow compiles and runs lint.

## v0.1.1 patch validation
- v0.1.0 passed Android compilation and lint on GitHub after the SDK and theme corrections; Jed confirmed the initial APK installed and operated on his S10e.
- v0.1.1 source is checked for Java syntax and six-category swipe direction, threshold and boundary behavior by the pure-Java tests. Actual touchscreen event routing, timing, updated CI versions and APK installation remain pending GitHub build and device testing.
- Expected behavior: left = next category, right = previous, no wrap. A clear vertical scroll or touch starting in the test grid is not taken over; a second finger cancels navigation. Sensor UI 100 ms target, system polls 500 ms target, charts 250 ms target, CSV recording ~1 s.

## Persistent APK signing
- CI signing is isolated to a single post-compile step, reads encrypted GitHub Actions secrets, verifies the sole public signer certificate against the local runner keystore, optionally checks a pinned fingerprint, and deletes the temporary signing directory.
- Signing configuration is tested using synthetic non-production PKCS12 material and a mock apksigner/zipalign; this tests shell control flow and fingerprint checks, not actual Android APK cryptographic signing. Actual GitHub build and certificate validation remain pending.
- Application source and version code/name are unchanged from confirmed-installed v0.1.1. The first JFS-signed build is a separate signed artifact for the same version; subsequent same-key APK versions can be updated in place.

## v0.2.0 patch validation
- Reconstructed signed v0.1.1 from the original project, SDK setup and theme hotfixes, v0.1.1 feature patch and persistent-signing patch. Previous signing build succeeded on GitHub and the S10e installed the verified signed APK, as reported by Jed.
- Java 17 syntax parsed for changed application source and tests. Host compilation and execution of pure-Java tests passed, including prior calculations/swipe behavior, eight-page boundary gestures, signed battery power, unit conversions, unavailable handling, check classification and storage advisory boundaries.
- The signing workflow, manifest permissions and package name are byte-for-byte unchanged; versionCode increases to 3. The recorder's CSV header, measurement fields and session directory are unchanged.
- Patch verified against a clean checkout of the reconstructed baseline. The live private repository is not directly accessible here. No Android SDK or device is available locally; actual Android compilation, lint, visual layout, sensor rate, TXT export and in-place installation need the CI/device acceptance checks above. Timing is a target; host-side pure tests do not measure real sensor timing.

## v0.3.0 patch validation
- Baseline is the locally reconstructed signed v0.2.0 project. Jed confirmed the preceding build passed, checksum and public certificate matched, the S10e installed versionCode 3 using install -r, and its native health scan reported 4 pass.
- Java 17 syntax parsed for all application and test sources. Host compiler and JVM tests passed, including prior diagnostics, nine-tab swipe math, selected-channel export/reimport, legacy recorder CSV, missing and malformed data, timestamp windows, stats, speed/clamping, explicit segment and long-gap handling, retention limits, unit conversions and CSV escaping.
- The recorder header, raw measurement field population, CSV session directory, package name and manifest remain unchanged. Signing workflow step is unchanged; only the host calculation-test step expands. VersionName 0.3.0 / versionCode 4.
- Clean patch application checked against the reconstructed baseline. Host validation does not compile Android framework references, execute lint, measure UI performance or confirm Android file-picker behavior. Those checks still require GitHub Actions and physical-device testing.

## v0.3.1 patch validation
- Reconstructed signed v0.3.0 baseline using the earlier source/hotfix/feature/signing patches. Jed's v0.2.0 same-signer install was confirmed; v0.3.0 capture data and prior read-only S10e ADB output informed this update.
- Parsed all eight application/test Java sources using Java 17 language syntax. Compiled the pure-Java calculations, CSV model and battery telemetry helper using host Java 21 compiler with -source 17 -target 17 (host runtime only); all three test programs passed: MathTests, LiveDataTests, BatteryTelemetryTests. CI uses JDK 17 --release 17.
- Regression coverage: 10-category swipes; battery API sentinel, positive/negative/zero and unavailable data; explicit standard/S10e candidate/vendor units and eligibility; old CSV replay, BOM handling, recorded interpretation retention and invalid metadata rejection; existing graph windows and calculations. No assumption that S10e app API raw current matches the ADB generic current attribute.
- Same application ID, manifest and persistent signing step. Existing session directory unchanged; new CSVs append optional current provenance. No new device privileges. Vendor snapshot uses only measurement attributes.
- Patch application checked against a clean reconstructed v0.3.0 checkout. Android framework compilation, lint, physical display, file picker, live sensor/vendor permission behavior, and actual in-place installation remain to be tested by GitHub Actions and Jed. No Samsung proprietary service implementation was used.
