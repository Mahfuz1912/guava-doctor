# Guava Doctor — Prediction Equivalence Crash Fix Report (v3.2)

**Application:** Guava Doctor (`com.aistudio.guavacare.bgvkmq`, updated to **v3.2** / `versionCode = 8`)  
**Target Physical Device:** Xiaomi Redmi Note 11 (Qualcomm Snapdragon 680, 4 GB RAM, Android 13)  
**Target Experimental Output:** `android_prediction_equivalence.json`  
**Verification Status:** Automated JVM/Robolectric regression suite (**65/65 passed**) and full Android APK compilation **PASSED**; physical-device execution on the Redmi Note 11 is **NOT YET PERFORMED** and requires on-device validation after installing the rebuilt v3.2 APK.

---

## 1. Identified Root Cause

### Primary Defect: Dual-Output LiteRT Tensor Index Mismatch (`includeSpatialMap = false`)
The bundled FP16 MobileNetV2 model (`app/src/main/assets/models/feature_extractor_fp16.tflite`) is a **dual-output** model whose output tensors are ordered as:

- **Output index `0`:** spatial feature map `[1, 7, 7, 1280]` (`FLOAT32`)
- **Output index `1`:** pooled feature vector `[1, 1280]` (`FLOAT32`)

`TFLiteFeatureExtractor.inspectInterpreterContract()` already dynamically inspected every output tensor at initialization time and stored the correct runtime indices (`pooledOutputIndex = 1`, `spatialOutputIndex = 0`).

However:
- **Test 1 (Latency Benchmark)** and normal live scanning called `extractor.extractFeatures(inputBuffer, includeSpatialMap = true)`, which entered the `if` branch and passed both dynamically detected indices (`pooledOutputIndex` and `spatialOutputIndex`) to `tflite.runForMultipleInputsOutputs(...)`. That path succeeded and generated all 100 measured runs on the Redmi Note 11.
- **Test 2 (Prediction Equivalence)**—for **both** gallery-selected images and the 5 bundled parity images—called `extractor.extractFeatures(inputBuffer, includeSpatialMap = false)`. That entered the `else` branch and invoked `tflite.run(inputBuffer, pooledOut)`.
- In LiteRT / TensorFlow Lite (`com.google.ai.edge.litert:litert:2.3.2`, `org.tensorflow.lite.Interpreter`), `run(Object input, Object output)` is a single-output convenience method that **hardcodes output index `0`** (`outputs.put(0, output)`). Consequently, LiteRT attempted to copy output tensor `0` (`[1, 7, 7, 1280]`) into `pooledOut` (`float[1][1280]`), triggering a tensor shape mismatch (`IllegalArgumentException` / native copy failure).
- Note: `HybridExplainabilityEngine.computeHybridOcclusionSensitivity()` also invokes `extractFeatures(..., includeSpatialMap = false)` and is fixed simultaneously.

### Secondary Defects Addressed
1. **Unconditional Overwrite of `android_device_information.json` During Test 2:** `ResearchBenchmarkExporter.exportPredictionEquivalence()` previously overwrote `android_device_information.json` on every equivalence run, which would alter the Test 1 latency benchmark's recorded device/timestamp/RAM metadata. It now preserves existing Test 1 files untouched and only creates `android_device_information.json` if it does not yet exist (`android_prediction_equivalence.json` continues to embed its own fresh `device_information` object).
2. **Test 1 100%-Completion Screen Crash (Already Resolved in `ResearchBenchmarkViewModel` + `ResearchBenchmarkScreen`):** Eliminated draw-phase `progress!!` NPEs, off-main-thread Compose state updates, unbounded table dividers in `horizontalScroll`, and missing `LazyColumn` keys; added atomic `StateFlow.update`, mandatory 100-row CSV verification, and post-restart evidence restoration.

---

## 2. Relevant Original Code

### `app/src/main/java/com/guavacare/ai/ai/featureextractor/TFLiteFeatureExtractor.kt` (Before Fix)
```kotlin
val pooledOut = Array(1) { FloatArray(ModelConstants.FEATURE_DIMENSION) }
val spatialShape = meta.spatialMapShape

if (includeSpatialMap && spatialOutputIndex >= 0 && spatialShape != null) {
    val h = spatialShape[1]
    val w = spatialShape[2]
    val c = spatialShape[3]
    val spatialOut = Array(1) { Array(h) { Array(w) { FloatArray(c) } } }
    val outputs = mutableMapOf<Int, Any>(
        pooledOutputIndex to pooledOut,
        spatialOutputIndex to spatialOut
    )
    tflite.runForMultipleInputsOutputs(arrayOf(inputBuffer), outputs)
    val duration = SystemClock.elapsedRealtime() - startMs
    return FeatureExtractionOutput(
        featureVector = pooledOut[0],
        spatialFeatureMap = spatialOut[0],
        inferenceTimeMs = duration
    )
} else {
    // BUG: Hardcodes output index 0, colliding with [1, 7, 7, 1280] spatial map
    tflite.run(inputBuffer, pooledOut)
    val duration = SystemClock.elapsedRealtime() - startMs
    return FeatureExtractionOutput(
        featureVector = pooledOut[0],
        spatialFeatureMap = null,
        inferenceTimeMs = duration
    )
}
```

### `app/src/main/java/com/guavacare/ai/research/ResearchBenchmarkExporter.kt` (Before Fix)
```kotlin
writeTextAtomically(equivalenceFile, root.toString(2))
// BUG: Overwrote Test 1's android_device_information.json during Test 2
writeTextAtomically(deviceJsonFile, buildDeviceInfoJson(deviceInfo).toString(2))
```

---

## 3. Corrected Code

### `TFLiteFeatureExtractor.extractFeatures()` (After Fix)
```kotlin
val pooledOut = Array(1) { FloatArray(ModelConstants.FEATURE_DIMENSION) }
val spatialShape = meta.spatialMapShape
val wantsSpatial = includeSpatialMap && spatialOutputIndex >= 0 && spatialShape != null

val spatialOut: Array<Array<Array<FloatArray>>>? = if (wantsSpatial) {
    val h = spatialShape[1]
    val w = spatialShape[2]
    val c = spatialShape[3]
    Array(1) { Array(h) { Array(w) { FloatArray(c) } } }
} else {
    null
}

// Always use dynamically detected output tensor indices via runForMultipleInputsOutputs.
// Compatible with dual-output models (any index order) and single-output models (pooledOutputIndex = 0).
val outputs = mutableMapOf<Int, Any>(
    pooledOutputIndex to pooledOut
)
if (spatialOut != null) {
    outputs[spatialOutputIndex] = spatialOut
}

try {
    tflite.runForMultipleInputsOutputs(arrayOf(inputBuffer), outputs)
} catch (t: Throwable) {
    val msg = "LiteRT tensor execution failed (includeSpatialMap=$includeSpatialMap, " +
        "pooledOutputIndex=$pooledOutputIndex, spatialOutputIndex=$spatialOutputIndex, " +
        "requestedOutputKeys=${outputs.keys}): ${t.message}"
    Log.e(TAG, msg, t)
    throw IllegalStateException(msg, t)
}

val featureVector = pooledOut[0]
require(featureVector.size == ModelConstants.FEATURE_DIMENSION) {
    "Extracted feature vector length mismatch: expected ${ModelConstants.FEATURE_DIMENSION}, got ${featureVector.size}."
}
for (idx in featureVector.indices) {
    val value = featureVector[idx]
    if (!value.isFinite()) {
        throw IllegalStateException(
            "Non-finite MobileNetV2 feature value ($value) at index $idx (pooledOutputIndex=$pooledOutputIndex)."
        )
    }
}
```

### Temporary Diagnostic Toggle (`includeSpatialMap = true` & Discard Spatial Map)
In `ResearchBenchmarkRunner.runPredictionEquivalence(...)`, `ResearchBenchmarkViewModel`, and Section 2 of `ResearchBenchmarkScreen.kt`, a dedicated **Diagnostic Mode** toggle (`testTag("equivalence_diagnostic_spatial_toggle")`) is provided:
- **Default (`OFF`):** Executes the corrected feature-only indexed path (`includeSpatialMap = false`, mapping only `pooledOutputIndex`).
- **Diagnostic (`ON`):** Executes `extractor.extractFeatures(inputBuffer, includeSpatialMap = true)`, discards the spatial feature map, and records `"feature_extraction_mode": "diagnostic_dual_output_discard_spatial"` and `"diagnostic_include_spatial_map": true` in `android_prediction_equivalence.json` for direct A/B verification on the Redmi Note 11.

### Stage-Specific Error Logging, Numerical Integrity & File Preservation
- `ResearchBenchmarkRunner.runPredictionEquivalence()` logs and isolates failures by exact stage (`model_init`, `image_loading`, `image_quality`, `preprocessing`, `tensor_execution`, `feature_scaling`, `svm_prediction`, `json_export`) under Logcat tag `GuavaBenchmarkLab` and mirrors events to the in-app **Runtime Diagnostics** card.
- Every sample is validated before export for:
  - exact 1,280-D finite raw `feature_vector`,
  - exact 1,280-D finite `standardized_features`,
  - exact 10 finite `pairwise_svm_scores`,
  - finite `decision_score`, `margin_to_runner_up`, and all 5 `aggregated_class_scores`,
  - non-empty 64-character lowercase hex `sha256` hash of the raw input image bytes.
- `ResearchBenchmarkExporter.exportPredictionEquivalence()` preserves existing Test 1 files (`android_benchmark_raw.csv`, `android_benchmark_summary.md`, `android_device_information.json`) without overwriting them, and `verifyEquivalenceJson()` verifies every sample's full structure after atomic write.

---

## 4. Modified Source Files

| File Path | Summary of Changes |
| :--- | :--- |
| `app/src/main/java/com/guavacare/ai/ai/featureextractor/TFLiteFeatureExtractor.kt` | Replaced `tflite.run(inputBuffer, pooledOut)` with dynamic `pooledOutputIndex` mapping via `runForMultipleInputsOutputs(...)`; added `pooledOutputIndex`/`spatialOutputIndex` to `TFLiteTensorMetadata`; added 1,280-D finite feature checks, `GuavaBenchmarkLab` contract logging, and internal `InterpreterBackend` abstraction for strict JVM contract testing. |
| `app/src/main/java/com/guavacare/ai/research/BenchmarkModels.kt` | Added `diagnosticIncludeSpatialMap` to `PredictionEquivalenceReport` & `SafeEquivalenceDisplayModel`, and `sha256Short` to `EquivalenceDisplayRow`. |
| `app/src/main/java/com/guavacare/ai/research/ResearchBenchmarkExporter.kt` | Preserved existing `android_device_information.json` (and all Test 1 benchmark files) during equivalence export; added finite numeric guards prior to `JSONObject.put`; added `feature_extraction_mode` metadata; strengthened `verifyEquivalenceJson()` to validate 1,280-D vectors, 10 finite pairwise scores, and SHA-256 hashes; restored SHA-256 & diagnostic mode on restart. |
| `app/src/main/java/com/guavacare/ai/research/ResearchBenchmarkRunner.kt` | Added `diagnosticIncludeSpatialMap` parameter; added stage-specific logging & stage-tagged exception wrapping across `model_init`, `image_loading`, `image_quality`, `preprocessing`, `tensor_execution`, `feature_scaling`, `svm_prediction`, and `json_export`; added strict 1,280-D, finite-value, 10-pairwise, and 64-char SHA-256 validation; ensured EXIF error bitmap cleanup. |
| `app/src/main/java/com/guavacare/ai/presentation/screens/research/ResearchBenchmarkViewModel.kt` | Added `diagnosticIncludeSpatialMap` UI state & setter; forwarded flag into `equivalenceExecutor`; logged `[result_rendering]` stage; preserved recoverable error handling so failed runs never close the app or delete exports. |
| `app/src/main/java/com/guavacare/ai/presentation/screens/research/ResearchBenchmarkScreen.kt` | Added Section 2 `Diagnostic Mode: includeSpatialMap=true` `FilterChip` toggle; displayed source image SHA-256 prefix and extraction mode badge in `EquivalenceResultsCard`. |
| `app/build.gradle.kts` | Bumped app version to **`versionCode = 8`**, **`versionName = "3.2"`** (all `signingConfigs`, `buildTypes`, `namespace`, and `applicationId` preserved untouched). |
| `app/src/test/java/com/guavacare/ai/ResearchBenchmarkAndFidelityTest.kt` | Added 4 targeted regression tests covering dual-output `includeSpatialMap = false` (spatial at index 0, pooled at index 1), swapped dual-output & single-output models, non-finite feature guards, Test 1 file preservation during Test 2 export, non-fatal equivalence error display, and the diagnostic spatial toggle. |

### Untouched Research Model & Methodology Guarantee
No changes were made to:
- `app/src/main/assets/models/feature_extractor_fp16.tflite`
- `app/src/main/assets/classifier/scaler_mean.json`, `scaler_scale.json`, `svm_weights.json`, `svm_bias.json`, `class_labels.json`
- `ImagePreprocessor`, `StandardScaler`, `LinearSVMClassifier`, `HybridInferenceEngine`
- Test 1 protocol (10 warm-up + 100 measured runs, 4 CPU threads, batch size 1, `System.nanoTime()` stage boundaries)

---

## 5. Automated Regression Test & Build Results

### Full Android APK Compilation
- Tool: `compile_applet`
- Result: **PASSED** (`Build succeeded - the applet is compiled`, v3.2 / `versionCode = 8`)

### Automated Unit & Robolectric Test Suite
- Command: `gradle :app:testDebugUnitTest --no-configuration-cache --console=plain`
- Result: **BUILD SUCCESSFUL — 65 tests run, 65 passed, 0 failed, 0 errors, 0 skipped**

| Test Suite | Tests | Failures | Errors | Skipped |
| :--- | :---: | :---: | :---: | :---: |
| `com.guavacare.ai.ResearchBenchmarkAndFidelityTest` | 16 | 0 | 0 | 0 |
| `com.guavacare.ai.AuthAndLocationFlowTest` | 14 | 0 | 0 | 0 |
| `com.guavacare.ai.GuavaCareComprehensiveQaTest` | 13 | 0 | 0 | 0 |
| `com.guavacare.ai.GuavaCareRobolectricTest` | 8 | 0 | 0 | 0 |
| `com.guavacare.ai.AppUpdateTest` | 7 | 0 | 0 | 0 |
| `com.guavacare.ai.HybridAiPipelineTest` | 6 | 0 | 0 | 0 |
| `com.example.ExampleRobolectricTest` | 1 | 0 | 0 | 0 |
| **Total** | **65** | **0** | **0** | **0** |

#### New & Existing Tests in `ResearchBenchmarkAndFidelityTest` (16/16 Passed)
1. `dualOutputTfliteExtractorWithIncludeSpatialMapFalseUsesPooledOutputIndex` *(NEW)* — Verifies `includeSpatialMap = false` on a strict dual-output model (`index 0 = [1, 7, 7, 1280]`, `index 1 = [1, 1280]`) binds ONLY `pooledOutputIndex = 1`, matches `includeSpatialMap = true` feature values bit-for-bit, also passes on reversed dual-output (`0 = pooled`, `1 = spatial`) and single-output (`0 = pooled`) models, and rejects `NaN` values.
2. `predictionEquivalencePreservesExistingLatencyBenchmarkFilesWithoutOverwriting` *(NEW)* — Proves all three Test 1 files (`android_benchmark_raw.csv`, `android_benchmark_summary.md`, `android_device_information.json`) remain byte-for-byte identical after Test 2 writes `android_prediction_equivalence.json` for all 5 bundled parity images.
3. `predictionEquivalenceFailureShowsStageErrorWithoutCrashAndPreservesExports` *(NEW)* — Proves a simulated `tensor_execution` failure renders `benchmark_error_banner` cleanly without crashing and leaves Test 1 exports intact.
4. `diagnosticIncludeSpatialMapToggleForwardsFlagAndRendersResultsWithoutCrash` *(NEW)* — Verifies toggling `equivalence_diagnostic_spatial_toggle` forwards `diagnosticIncludeSpatialMap = true` and renders the 5-image results card cleanly.
5. `benchmarkCompletionTransitionFrom0To100PercentRendersResultsWithoutCrash`
6. `predictionEquivalenceCompletionTransitionFrom0To100PercentRendersWithoutCrash`
7. `previouslyExportedBenchmarkAndEquivalenceResultsRestoreAfterRestart`
8. `verifyRawCsvRejectsIncompleteAndMalformedExports`
9. `renderingErrorPreservesExportedFilesAndShowsNonFatalWarning`
10. `latencyStatsCalculatorComputesExactMeanMedianStdDevAndQuantiles`
11. `linearSvmComputePairwiseScoresReturnsTenFiniteOvoPairsMatchingBundledWeights`
12. `bundledParityAssetsArePackagedInMainAssets`
13. `exporterWritesAllFourRequiredResearchFilesWithoutHardcodedReferenceLatency`
14. `leafImageStoragePersistsLoadsAndCleansUpExplainabilityHeatmaps`
15. `reopenSavedScanRestoresPersistedCamOrLabelsFallbackHonestly`
16. `researchBenchmarkScreenRendersControlsCleanly`

---

## 6. Any Remaining Suspected Crash Causes to Watch on Physical Hardware

Because native ARM64 LiteRT execution and Android 13 gallery pickers cannot be executed inside this cloud JVM environment, keep an eye on three potential device-specific edge cases during Redmi Note 11 verification:

1. **LiteRT Native Sparse Output Map Behavior (Mitigated by Diagnostic Mode):** Standard TensorFlow Lite / LiteRT `runForMultipleInputsOutputs` executes the graph natively and copies only the output indices present in the map (`{1 -> pooledOut}`). If a specific LiteRT 2.3.2 native build rejects omitting index `0` when index `1` is requested, the stage error will immediately report `Stage [tensor_execution] failed` in-app (without crashing), and flipping **Diagnostic Mode: `includeSpatialMap=true`** ON provides immediate A/B confirmation and produces a valid `android_prediction_equivalence.json`.
2. **Ultra-High-Resolution Gallery Camera Photos on 4 GB RAM:** `loadImageFromUri()` decodes at full native resolution (`inSampleSize = 1`) intentionally to preserve exact pixel parity with Colab test images. Selecting a 50 MP smartphone photo (~200 MB uncompressed ARGB_8888) on a 4 GB RAM device could trigger `OutOfMemoryError` during EXIF rotation; this is now caught safely without crashing and reported under `Stage [image_loading]`. Always test prediction equivalence with the exact Colab dataset images.
3. **Android 13 Photo Picker URI Lifetime:** Selecting a large batch of gallery images is handled immediately inside `PickMultipleVisualMedia` before the activity finishes; if an external cloud/Drive provider revokes a URI mid-read, `Stage [image_loading]` will surface the exact URI error without terminating the app.

---

## 7. Physical-Device Verification Requirements (Redmi Note 11)

**IMPORTANT:** Physical-device testing has **NOT** been performed yet. Complete the following checklist on the Xiaomi Redmi Note 11 (Android 13, Snapdragon 680, 4 GB RAM):

1. **Install v3.2 Over v3.1 (Do NOT Uninstall):** Install `guava-doctor-v3.2.apk` directly over the existing v3.1 installation so your previously collected Test 1 files (`android_benchmark_raw.csv`, `android_benchmark_summary.md`, `android_device_information.json`) remain preserved on disk.
2. **Verify Test 1 Auto-Restoration:** Open **Research Benchmark Lab** and confirm your prior 100-run latency summary automatically restores and all 3 Test 1 files remain listed in Section 3.
3. **Test 2A — 5 Bundled Parity Images (Default `includeSpatialMap = false`):**
   - Leave **Diagnostic Mode** `OFF`.
   - Tap **Run on 5 Bundled Parity Images**.
   - Confirm progress reaches 100% without closing the app, the completion banner reports `5 image(s) exported to android_prediction_equivalence.json`, all 5 images appear in **Equivalence Results** with `1280-D feats + 10 pairwise OvO scores` and SHA-256 prefixes, and Section 3 now lists `4/4` files without altering Test 1's file timestamps/sizes.
4. **Test 2B — Custom Gallery Image(s) (Colab Parity Test Set):**
   - Tap **Pick Colab Test Images from Gallery**, select your exact Colab test image(s), and confirm.
   - Confirm completion without crash and inspect the SHA-256 prefix & predicted class in **Equivalence Results**.
5. **Test 2C — Optional Diagnostic A/B Confirmation (`includeSpatialMap = true`):**
   - Toggle **Diagnostic Mode** `ON`, re-run on the 5 bundled parity images, and verify that both modes succeed and produce identical 1,280-D feature vectors and predicted classes.
6. **Verify Post-Restart Restoration:** Force-close and reopen Guava Doctor, navigate to **Research Benchmark Lab**, and confirm both Test 1 latency results and Test 2 equivalence results restore automatically from disk.
7. **Share & Export:** Tap **Share** on `android_prediction_equivalence.json` (or **Share All Generated Files (4/4)**) and compare against Google Colab outputs using each sample's `sha256`, `feature_vector`, `standardized_features`, `pairwise_svm_scores`, and `predicted_class`.
8. **Optional USB Logcat Capture:**
   ```bash
   adb logcat -s GuavaBenchmarkLab AndroidRuntime:E
   ```
   Verify `GuavaBenchmarkLab` logs `LiteRT contract ready: ... pooledIdx=1 [1, 1280], spatialIdx=0 [1, 7, 7, 1280]` and clean `[Equivalence][...]` stage transitions with zero `AndroidRuntime:E` crashes.

---

## 8. Instructions for Rebuilding v3.2 Through GitHub Actions

This repository includes `.github/workflows/release-apk.yml` (**Build and Release APK**), which automatically runs `:app:testDebugUnitTest`, builds the signed release APK (`:app:assembleRelease`), verifies the APK signature via `apksigner`, and publishes a GitHub Release named `Guava Doctor v3.2` with `guava-doctor-v3.2.apk`.

### Prerequisites (Already Configured in Repository Secrets)
Ensure these repository secrets exist under **GitHub → Settings → Secrets and variables → Actions**:
- `SIGNING_KEYSTORE_BASE64`
- `STORE_PASSWORD`
- `KEY_PASSWORD`
- `GOOGLE_SERVICES_JSON_BASE64`

### Option A: Trigger via Git Tag Push (Recommended)
1. Commit and push all v3.2 changes to your default branch:
   ```bash
   git add .
   git commit -m "Fix dual-output LiteRT prediction equivalence crash and bump to v3.2"
   git push origin main
   ```
2. Create and push the `v3.2` tag:
   ```bash
   git tag v3.2
   git push origin v3.2
   ```
3. Open **GitHub → Actions → Build and Release APK**, wait for the run to turn green (unit tests + signed release APK + `apksigner` verification), and download `guava-doctor-v3.2.apk` from **Releases → Guava Doctor v3.2**.

### Option B: Trigger Manually via GitHub Actions UI (`workflow_dispatch`)
1. Push your committed v3.2 code to GitHub.
2. Go to **GitHub → Actions → Build and Release APK → Run workflow**.
3. Set **`tag_name`** to `v3.2` (and optionally enter release notes).
4. Click **Run workflow** and download `guava-doctor-v3.2.apk` from the published `v3.2` Release once complete.
