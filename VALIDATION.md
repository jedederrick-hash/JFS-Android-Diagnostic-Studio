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
