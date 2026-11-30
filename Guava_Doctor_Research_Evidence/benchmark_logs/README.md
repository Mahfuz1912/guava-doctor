# Physical-Device Benchmark Logs — Status: NOT AVAILABLE

No physical Android device (Xiaomi Redmi Note 11, Snapdragon 680, 4 GB RAM) or ADB connection is available in the build environment, and no prior hardware benchmark logs, CSVs, or Logcat latency dumps exist in this repository.

## Important Scientific Accuracy Notice

- The figure **`14.94 ms`** found in `ModelConstants.kt:38` (`REFERENCE_INFERENCE_TIME = "14.94 ms"`) is a hardcoded paper reference constant only. It has **NOT** been measured or verified on the Xiaomi Redmi Note 11 Android application.
- Local JVM/Robolectric tests (`gradle :app:testDebugUnitTest`) cannot execute LiteRT native `.so` binaries (`INFO: Didn't load native library: LiteRt`).

## Required Physical-Device Benchmark Protocol

To populate this folder before thesis submission:
1. Connect the physical Xiaomi Redmi Note 11 (Snapdragon 680, 4 GB RAM) via ADB with Airplane Mode ON, screen awake, and battery > 50%.
2. Run an instrumented Android benchmark (see proposed `RedmiNote11LatencyBenchmarkTest` in Section 14 of `Guava_Doctor_Complete_Technical_Research_Evidence.md`) performing:
   - Cold interpreter initialization (`System.nanoTime()`)
   - 10 discarded warm-up runs
   - 100 measured runs (batch size = 1, identical `224x224` leaf bitmap)
   - Per-stage breakdown: Quality Gate, Preprocessing, LiteRT MobileNetV2 FP16 (`4` CPU threads), `StandardScaler`, `LinearSVMClassifier` (OvO), and `SVM-Weighted Feature-Map CAM`
3. Export the raw 100-run CSV and summary statistics (mean, std, min, median, P90, P95, P99, max, peak PSS RAM) into this directory.
