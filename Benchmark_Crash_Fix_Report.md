# Guava Doctor — Research Benchmark Lab 100% Completion Crash Fix Report

**Application:** Guava Doctor (`com.aistudio.guavacare.bgvkmq`, v3.1 / `versionCode = 7`)  
**Target Physical Device:** Xiaomi Redmi Note 11 (Qualcomm Snapdragon 680, 4 GB RAM, Android 13)  
**Verification Status:** Automated JVM/Robolectric regression tests and full Android APK build **PASSED**; physical-device verification on the Redmi Note 11 is **PENDING (NOT YET EXECUTED ON DEVICE)**.

---

## 1. Executive Summary & Observed Failure Analysis

During physical-device benchmarking on a Redmi Note 11 (Android 13, Snapdragon 680, 4 GB RAM), the **Research Benchmark Lab** reached 100% progress and then unexpectedly closed the application. When the application was reopened and the user returned to Research Benchmark Lab, all three benchmark output files were already listed as available on disk:

- `android_benchmark_raw.csv`
- `android_benchmark_summary.md`
- `android_device_information.json`

The presence of all three exported files confirmed that the LiteRT FP16 MobileNetV2 + StandardScaler + Linear SVM inference pipeline and file export completed normally, and that the crash occurred in the **UI completion/state-transition/rendering path** right as progress reached 100% and results were handed to Jetpack Compose.

---

## 2. Identified Root Causes

Code inspection of `ResearchBenchmarkScreen.kt`, `ResearchBenchmarkRunner.kt`, `ResearchBenchmarkExporter.kt`, `BenchmarkModels.kt`, and `DeviceInfoCollector.kt` uncovered five concrete causes and compounding failure points:

### Root Cause 1 (Primary Crash): Draw-Phase / Deferred-Subcomposition `NullPointerException` on `progress!!` at 100% Completion
- In the previous `ResearchBenchmarkScreen.kt`, progress UI inside `LazyColumn` used non-null assertions directly on mutable Compose state:
  ```kotlin
  if (isRunning && progress != null) {
      item {
          ...
          Text(progress!!.phase, ...)
          LinearProgressIndicator(progress = { progress!!.fraction }, ...)
      }
  }
  ```
- Material 3's `LinearProgressIndicator(progress: () -> Float)` evaluates its lambda during the **draw phase** (`Canvas`), and `LazyColumn`'s `item { ... }` block executes lazily during subcomposition.
- Immediately after `exporter.exportBenchmarkSession(...)` finished writing the three files to disk (100% progress), the coroutine's `finally` block set `progress = null` on the main thread. Any pending draw pass or deferred `LazyColumn` item evaluation observing `progress` dereferenced `progress!!.fraction` / `progress!!.phase` while `progress` was `null`, throwing an uncaught `NullPointerException` immediately after export completion.
- The identical `progress!!` pattern affected the **Prediction Equivalence** workflow, and `errorMessage!!` inside `LazyColumn { if (errorMessage != null) { item { Text(errorMessage!!) } } }` had the same deferred-evaluation `NullPointerException` risk.

### Root Cause 2: Off-Main-Thread Compose `MutableState` Mutation Race
- Previously, `ResearchBenchmarkScreen.kt` passed `onProgress = { progress = it }` directly into `ResearchBenchmarkRunner.runLatencyBenchmark(...)` and `runPredictionEquivalence(...)`.
- Both runner methods invoked `onProgress(...)` (113 times per latency benchmark) from inside `withContext(Dispatchers.Default)` worker threads while the main thread simultaneously read `progress` during composition/draw and cleared `progress = null` in `finally`, creating a snapshot race right at completion.

### Root Cause 3: Unbounded `HorizontalDivider` Inside Horizontally Scrollable Table (`Row(horizontalScroll) -> Column`)
- `LatencySummaryResultsCard()` placed a `Column` containing `HorizontalDivider()` (which defaults to `Modifier.fillMaxWidth()`) inside `Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()))`, where horizontal constraints are unbounded (`Constraints.Infinity`). Bounding the inner table `Column`, header, divider, and stage rows to an explicit table width eliminates unconstrained horizontal measurement edge cases during result insertion.

### Root Cause 4: Missing Stable `LazyColumn` Item Keys During Simultaneous Card Removal & Insertion
- Removing the progress card while simultaneously inserting `LatencySummaryResultsCard` or `EquivalenceResultsCard` without explicit `key`s caused index-based slot reuse across structurally different cards on the completion frame.

### Root Cause 5: Composable-Scoped State Without Restart Restoration, CSV Row Verification, or Render Error Boundary
- Benchmark results lived in `remember { mutableStateOf(...) }` inside `ResearchBenchmarkScreen`, so reopening the app after a restart or configuration change lost the on-screen summary even though the exported files existed in `cacheDir/research_exports/`.
- `ResearchBenchmarkRunner` did not verify that `android_benchmark_raw.csv` actually contained all 100 measured runs (`run_index` `1..100`) before reporting success.
- There was no `runCatching` boundary isolating display-model construction from exported evidence, and no structured Logcat/UI crash diagnostics.

---

## 3. Modified and Added Source Files

| File Path | Action | Key Changes |
| :--- | :--- | :--- |
| `app/src/main/java/com/guavacare/ai/research/BenchmarkModels.kt` | Modified | Added `CsvVerificationResult`, `SafeStageRowDisplay`, `SafeLatencyDisplayModel`, `EquivalenceDisplayRow`, `SafeEquivalenceDisplayModel`, `BenchmarkDiagnosticEvent`; added `csvVerifiedRows` and `isRestoredFromDisk` to `BenchmarkSessionResult` and `isRestoredFromDisk` to `PredictionEquivalenceReport`. |
| `app/src/main/java/com/guavacare/ai/research/ResearchBenchmarkExporter.kt` | Modified | Added atomic file writes (`writeTextAtomically`), `verifyRawCsv(rawCsvFile, expectedRuns)`, `verifyEquivalenceJson()`, `restoreLastBenchmarkSession(fallbackDeviceInfo)`, `restoreLastEquivalenceSummary()`, shared `buildStageSummaries(...)` companion helper, and `GuavaBenchmarkLab` Logcat logging. |
| `app/src/main/java/com/guavacare/ai/research/ResearchBenchmarkRunner.kt` | Modified | Preserved exact ML inference, 10 warm-up + 100 measured runs, 4 CPU threads, batch size 1, and `System.nanoTime()` timing boundaries; added `onDiagnostic` callbacks, `GuavaBenchmarkLab` Logcat logging, mandatory post-export 100-row CSV verification, and equivalence JSON verification. |
| `app/src/main/java/com/guavacare/ai/presentation/screens/research/ResearchBenchmarkViewModel.kt` | **Added** | Thread-safe, lifecycle-aware `ViewModel` using `MutableStateFlow<ResearchBenchmarkUiState>`. Handles atomic completion transitions, `Dispatchers.IO` auto-restoration of previously exported results on startup, non-fatal `runCatching` display-model preparation, and timestamped diagnostic history. |
| `app/src/main/java/com/guavacare/ai/presentation/screens/research/ResearchBenchmarkScreen.kt` | Modified | Migrated UI state to `ResearchBenchmarkViewModel` + `collectAsStateWithLifecycle()`; eliminated all `!!` non-null assertions; captured immutable local `activeProgress` / `progressFraction` before `item(key = "progress")`; added stable keys to all `LazyColumn` items; bounded table width (`TABLE_TOTAL_WIDTH = 772.dp`); added completion banner, non-fatal render-warning banner, error banner, and collapsible diagnostics panel. |
| `app/src/test/java/com/guavacare/ai/ResearchBenchmarkAndFidelityTest.kt` | Modified | Added 5 regression tests covering 100-row CSV verification, latency 0%→100% completion rendering, equivalence 0%→100% completion rendering, post-restart result restoration from disk, and non-fatal rendering error isolation. |

### Untouched Core ML & Evidence Preservation Guarantee
The following components were **NOT modified**:
- `app/src/main/assets/models/feature_extractor_fp16.tflite` (MobileNetV2 FP16 feature extractor)
- `app/src/main/assets/classifier/scaler_mean.json`, `scaler_scale.json`, `svm_weights.json`, `svm_bias.json`, `class_labels.json`
- `ImagePreprocessor`, `StandardScaler`, `LinearSVMClassifier`, `HybridExplainabilityEngine`, `HybridInferenceEngine`
- Benchmark protocol: **10 warm-up runs + 100 measured runs**, **batch size 1**, **LiteRT CPU with 4 threads**, and all 9 `System.nanoTime()` timing stage boundaries
- Existing export directory (`cacheDir/research_exports/`) and FileProvider configuration (`res/xml/update_file_paths.xml`) — no previously exported benchmark evidence is deleted.

---

## 4. Detailed Explanation of the Fix

1. **Atomic, Thread-Safe State Transitions (`ResearchBenchmarkViewModel`)**
   - Worker-thread progress callbacks (`Dispatchers.Default`) now update `MutableStateFlow.update { ... }`, which is lock-free and thread-safe, instead of mutating Compose `MutableState` directly from background threads.
   - Upon completion, `ResearchBenchmarkViewModel` transitions `isRunning = false`, `progress = null`, `completionMessage`, `latencyDisplayModel` (or `equivalenceDisplayModel`), and `existingExports` inside a **single atomic `_uiState.update { ... }` call**.
   - Both the latency benchmark (`startLatencyBenchmark`) and the prediction equivalence test (`startBundledEquivalenceTest`, `startGalleryEquivalenceTest`) use the exact same safe ViewModel pipeline, preventing the completion crash in both workflows.

2. **Elimination of `!!` Dereferences & Unsafe Lazy/Draw Captures (`ResearchBenchmarkScreen`)**
   - Removed all `progress!!` and `errorMessage!!` non-null assertions.
   - Captured `val activeProgress = uiState.progress` and `val progressFraction = activeProgress.fraction.coerceIn(0f, 1f)` as immutable local values *before* entering `item(key = "progress")`, so `LinearProgressIndicator(progress = { progressFraction })` only ever reads a primitive local `Float` during the draw phase.
   - Assigned explicit stable keys (`"device_info"`, `"latency_controls"`, `"equivalence_controls"`, `"progress"`, `"completion_banner"`, `"rendering_warning"`, `"error_banner"`, `"latency_results"`, `"equivalence_results"`, `"exports_card"`, `"diagnostics_card"`) to every `LazyColumn` item.
   - Constrained the horizontally scrollable latency summary table (`Column`, `LatencyTableHeader`, `HorizontalDivider`, and `LatencyTableRow`) to a fixed total width (`TABLE_TOTAL_WIDTH = 772.dp`) with safe formatting (`formatMetricMs`) that guards against `NaN`/infinite values.

3. **Atomic Writes & Mandatory 100-Row CSV Verification (`ResearchBenchmarkExporter`, `ResearchBenchmarkRunner`)**
   - Exported files are written to `.tmp` files and atomically renamed into place (`writeTextAtomically`) so partial files cannot overwrite valid exports.
   - Before marking a latency benchmark successful, `ResearchBenchmarkRunner` runs `exporter.verifyRawCsv(exported.rawCsvFile, expectedRuns = measuredRuns)`, confirming:
     - exact expected CSV header (`run_index,image_quality_ms,...`),
     - exact row count equal to `measuredRuns` (100),
     - sequential `run_index` values `1..100`, and
     - finite, non-negative millisecond values in every numeric column.
   - Prediction equivalence runs similarly validate `android_prediction_equivalence.json` via `exporter.verifyEquivalenceJson(...)`.

4. **Automatic Post-Restart Restoration of Previously Exported Evidence**
   - On ViewModel initialization (`init`), `restorePersistedResults()` scans `cacheDir/research_exports/` on `Dispatchers.IO`.
   - If `android_benchmark_raw.csv` passes 100-row verification, `ResearchBenchmarkExporter.restoreLastBenchmarkSession(...)` reconstructs all 9 stage summary rows from `android_benchmark_raw.csv` + `android_benchmark_summary.md` + `android_device_information.json` (100% backward-compatible with files already generated by v3.1 on the Redmi Note 11) and displays them with a "Restored from previously exported files" status indicator.
   - If `android_prediction_equivalence.json` is valid on disk, `restoreLastEquivalenceSummary()` restores the equivalence summary card as well.

5. **Non-Fatal Rendering Error Isolation & Diagnostics**
   - Display-model preparation (`buildSafeLatencyDisplayModel` / `buildSafeEquivalenceDisplayModel`) is wrapped in `runCatching`. If an unexpected formatting or data anomaly occurs after export, the error is logged, surfaced in a non-fatal `benchmark_rendering_warning` card, and **all exported files remain preserved and shareable** via the Exported Research Files card.
   - Structured Logcat events are written under tag `GuavaBenchmarkLab` (`Log.i`, `Log.w`, `Log.e`) and mirrored in a collapsible **Diagnostics Log** card on screen.

---

## 5. Automated Test & Build Results

### Full APK Compilation
- Tool: `compile_applet`
- Result: **PASSED** (`Build succeeded - the applet is compiled`, zero errors)

### Unit & Robolectric Regression Test Suite
- Command: `gradle :app:testDebugUnitTest --no-configuration-cache --console=plain`
- Result: **BUILD SUCCESSFUL — 61 tests run, 61 passed, 0 failed, 0 errors, 0 skipped**

| Test Suite | Tests | Failures | Errors | Skipped |
| :--- | :---: | :---: | :---: | :---: |
| `com.guavacare.ai.ResearchBenchmarkAndFidelityTest` | 12 | 0 | 0 | 0 |
| `com.guavacare.ai.AuthAndLocationFlowTest` | 14 | 0 | 0 | 0 |
| `com.guavacare.ai.GuavaCareComprehensiveQaTest` | 13 | 0 | 0 | 0 |
| `com.guavacare.ai.GuavaCareRobolectricTest` | 8 | 0 | 0 | 0 |
| `com.guavacare.ai.AppUpdateTest` | 7 | 0 | 0 | 0 |
| `com.guavacare.ai.HybridAiPipelineTest` | 6 | 0 | 0 | 0 |
| `com.example.ExampleRobolectricTest` | 1 | 0 | 0 | 0 |
| **Total** | **61** | **0** | **0** | **0** |

#### Regression Tests Verified in `ResearchBenchmarkAndFidelityTest` (12/12 Passed)
1. `benchmarkCompletionTransitionFrom0To100PercentRendersResultsWithoutCrash` — Simulates 0%→100% progress updates emitted from `Dispatchers.Default` across 10 warm-up + 100 measured runs, verifies zero crash at 100% completion, asserts completion banner, latency summary card, 9 stage rows, and 3 shareable export files.
2. `predictionEquivalenceCompletionTransitionFrom0To100PercentRendersWithoutCrash` — Simulates 0%→100% equivalence execution on `Dispatchers.Default`, verifies zero crash at completion, and asserts completion banner and equivalence summary card rendering.
3. `previouslyExportedBenchmarkAndEquivalenceResultsRestoreAfterRestart` — Writes benchmark & equivalence exports, instantiates a fresh `ResearchBenchmarkViewModel` simulating an app restart, verifies 100-row CSV restoration, 9 stage rows, equivalence restoration, and Compose UI rendering.
4. `verifyRawCsvRejectsIncompleteAndMalformedExports` — Verifies that `verifyRawCsv()` rejects missing files, truncated 99-row CSVs, non-sequential run indices, and malformed/NaN entries while accepting valid 100-row CSVs.
5. `renderingErrorPreservesExportedFilesAndShowsNonFatalWarning` — Forces a display-model preparation error after successful 100-row export and verifies that the screen does not crash, shows `benchmark_rendering_warning`, and preserves all 3 verified exported files.
6. `latencyStatsCalculatorComputesExactMeanMedianStdDevAndQuantiles`
7. `linearSvmComputePairwiseScoresReturnsTenFiniteOvoPairsMatchingBundledWeights`
8. `exporterWritesAllFourRequiredResearchFilesWithoutHardcodedReferenceLatency`
9. `bundledParityAssetsArePackagedInMainAssets`
10. `leafImageStoragePersistsLoadsAndCleansUpExplainabilityHeatmaps`
11. `reopenSavedScanRestoresPersistedCamOrLabelsFallbackHonestly`
12. `researchBenchmarkScreenRendersControlsCleanly`

---

## 6. Remaining Physical-Device Validation Requirements

**IMPORTANT:** Physical-device execution and Android Emulator/ADB testing are unavailable in this cloud build environment. Therefore, **this fix has NOT yet been verified on the physical Xiaomi Redmi Note 11 hardware** and requires on-device validation before recording final thesis results.

### Redmi Note 11 Verification Checklist
1. **Install Updated APK (Preserve Existing Data):** Install the newly built APK over the existing installation (do **not** uninstall first) so existing files in `cacheDir/research_exports/` remain intact.
2. **Verify Post-Restart Restoration of Prior Run:** Open **Research Benchmark Lab** immediately after installing. Confirm that your previously exported Redmi Note 11 benchmark results automatically load into the **Latency Benchmark Results** card with a "Restored from previously exported files" status and that all 3 existing files remain listed and shareable.
3. **Verify 0% → 100% Latency Benchmark Completion (Airplane Mode / Offline):**
   - Enable Airplane Mode (or disable Wi-Fi & mobile data) and tap **Refresh** on the Device & Runtime Environment card to confirm offline status is recorded.
   - Select the target benchmark image and tap **Run Benchmark (10 warm-up + 100 runs)**.
   - Confirm progress reaches 100%, the app **does not close**, the completion banner reports **100/100 verified CSV rows**, and all 9 latency stages render smoothly when scrolling both vertically and horizontally.
4. **Verify Prediction Equivalence Completion:** Tap **Run Bundled Samples (5)** (or select your Colab parity images), confirm progress reaches 100% without crashing, and verify the **Prediction Equivalence Results** card renders and `android_prediction_equivalence.json` is exportable.
5. **Verify Export & Share:** Tap **Share All Files** (and individual file share buttons) to export `android_benchmark_raw.csv`, `android_benchmark_summary.md`, `android_device_information.json`, and `android_prediction_equivalence.json` off the Redmi Note 11.
6. **Optional Logcat Capture (if connected via USB):**
   ```bash
   adb logcat -s GuavaBenchmarkLab AndroidRuntime:E
   ```
   Confirm `GuavaBenchmarkLab` logs clean phase transitions (`Benchmark finished and verified (100/100 CSV rows)`, `Latency display model ready with 9 stage rows`) with zero `AndroidRuntime:E` exceptions.
