package com.guavacare.ai.presentation.screens.research

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.guavacare.ai.research.BenchmarkDiagnosticEvent
import com.guavacare.ai.research.BenchmarkInputChoice
import com.guavacare.ai.research.BenchmarkProgress
import com.guavacare.ai.research.BenchmarkSessionResult
import com.guavacare.ai.research.DeviceInfoCollector
import com.guavacare.ai.research.DeviceRuntimeInfo
import com.guavacare.ai.research.EquivalenceDisplayRow
import com.guavacare.ai.research.ModelSelfTestReport
import com.guavacare.ai.research.ModelSelfTestRunner
import com.guavacare.ai.research.PredictionEquivalenceReport
import com.guavacare.ai.research.ResearchBenchmarkExporter
import com.guavacare.ai.research.ResearchBenchmarkRunner
import com.guavacare.ai.research.SafeEquivalenceDisplayModel
import com.guavacare.ai.research.SafeLatencyDisplayModel
import com.guavacare.ai.research.SafeStageRowDisplay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

data class ResearchBenchmarkUiState(
    val deviceInfo: DeviceRuntimeInfo,
    val parityChoices: List<BenchmarkInputChoice>,
    val selectedChoice: BenchmarkInputChoice,
    val customBenchmarkUri: Uri? = null,
    val customBenchmarkDisplayName: String? = null,
    val diagnosticIncludeSpatialMap: Boolean = false,
    val isRunning: Boolean = false,
    val progress: BenchmarkProgress? = null,
    val completionBannerMessage: String? = null,
    val errorMessage: String? = null,
    val renderingWarningMessage: String? = null,
    val latencyDisplayModel: SafeLatencyDisplayModel? = null,
    val equivalenceDisplayModel: SafeEquivalenceDisplayModel? = null,
    val selfTestReport: ModelSelfTestReport? = null,
    val existingExports: List<File> = emptyList(),
    val diagnostics: List<BenchmarkDiagnosticEvent> = emptyList()
)

typealias LatencyBenchmarkExecutor = suspend (
    inputChoice: BenchmarkInputChoice,
    customImageUri: Uri?,
    onProgress: (BenchmarkProgress) -> Unit,
    onDiagnostic: (String) -> Unit
) -> BenchmarkSessionResult

typealias EquivalenceExecutor = suspend (
    includeBundledParityImages: Boolean,
    customImageUris: List<Uri>,
    diagnosticIncludeSpatialMap: Boolean,
    onProgress: (BenchmarkProgress) -> Unit,
    onDiagnostic: (String) -> Unit
) -> PredictionEquivalenceReport

typealias SelfTestExecutor = suspend (
    onProgress: (BenchmarkProgress) -> Unit,
    onDiagnostic: (String) -> Unit
) -> ModelSelfTestReport

/**
 * Thread-safe, lifecycle-aware ViewModel for ResearchBenchmarkScreen.
 *
 * All background progress updates flow through MutableStateFlow so Compose UI state is
 * never mutated off the main thread, eliminating the 100%-completion NPE / snapshot race
 * while automatically restoring previously exported benchmark evidence on app restart.
 */
class ResearchBenchmarkViewModel(
    private val runner: ResearchBenchmarkRunner,
    val exporter: ResearchBenchmarkExporter,
    private val selfTestRunner: ModelSelfTestRunner? = null,
    private val latencyExecutor: LatencyBenchmarkExecutor = { choice, uri, onProgress, onDiag ->
        runner.runLatencyBenchmark(
            inputChoice = choice,
            customImageUri = uri,
            onProgress = onProgress,
            onDiagnostic = onDiag
        )
    },
    private val equivalenceExecutor: EquivalenceExecutor = { includeBundled, uris, diagnosticSpatial, onProgress, onDiag ->
        runner.runPredictionEquivalence(
            includeBundledParityImages = includeBundled,
            customImageUris = uris,
            diagnosticIncludeSpatialMap = diagnosticSpatial,
            onProgress = onProgress,
            onDiagnostic = onDiag
        )
    },
    private val selfTestExecutor: SelfTestExecutor? = selfTestRunner?.let { stRunner ->
        { onProgress, onDiag ->
            stRunner.runSelfTest(onProgress = onProgress, onDiagnostic = onDiag)
        }
    }
) : ViewModel() {

    private val initialChoices = runner.bundledParityChoices()
    private val _uiState = MutableStateFlow(
        ResearchBenchmarkUiState(
            deviceInfo = runner.collectCurrentDeviceInfo(),
            parityChoices = initialChoices,
            selectedChoice = initialChoices.first(),
            existingExports = exporter.listExistingExportFiles()
        )
    )
    val uiState: StateFlow<ResearchBenchmarkUiState> = _uiState.asStateFlow()

    private var activeJob: Job? = null
    private var restoreJob: Job? = null

    init {
        restoreSavedResultsFromDisk()
    }

    fun selectBundledChoice(choice: BenchmarkInputChoice) {
        if (_uiState.value.isRunning) return
        restoreJob?.cancel()
        _uiState.update {
            it.copy(
                selectedChoice = choice,
                customBenchmarkUri = null,
                customBenchmarkDisplayName = null,
                latencyDisplayModel = null,
                completionBannerMessage = null,
                errorMessage = null,
                renderingWarningMessage = null
            )
        }
        recordDiagnostic("INFO", "Selected bundled v4.1 input image: ${choice.displayName}")
    }

    fun selectCustomBenchmarkUri(uri: Uri) {
        if (_uiState.value.isRunning) return
        restoreJob?.cancel()
        val resolvedName = runCatching { runner.resolveDisplayName(uri) }
            .getOrElse { uri.lastPathSegment ?: "custom_image" }
        _uiState.update {
            it.copy(
                customBenchmarkUri = uri,
                customBenchmarkDisplayName = resolvedName,
                latencyDisplayModel = null,
                completionBannerMessage = null,
                errorMessage = null,
                renderingWarningMessage = null
            )
        }
        recordDiagnostic("INFO", "Selected custom fixed benchmark image: $resolvedName")
    }

    fun setDiagnosticIncludeSpatialMap(enabled: Boolean) {
        if (_uiState.value.isRunning) return
        _uiState.update { it.copy(diagnosticIncludeSpatialMap = enabled) }
        recordDiagnostic(
            "INFO",
            "Equivalence extraction mode set to ${if (enabled) "retain spatial map alongside GAP" else "default v4.1 7x7 conv-map GAP"}."
        )
    }

    fun clearSavedResults() {
        if (_uiState.value.isRunning) return
        restoreJob?.cancel()
        viewModelScope.launch {
            val deleted = withContext(Dispatchers.IO) { exporter.clearAllExports() }
            _uiState.update {
                it.copy(
                    latencyDisplayModel = null,
                    equivalenceDisplayModel = null,
                    selfTestReport = null,
                    existingExports = emptyList(),
                    errorMessage = null,
                    renderingWarningMessage = null,
                    completionBannerMessage = if (deleted > 0) {
                        "Cleared $deleted saved export file(s) and reset displayed results."
                    } else {
                        "Reset displayed results."
                    }
                )
            }
            recordDiagnostic("INFO", "Cleared saved benchmark results ($deleted file(s) removed).")
        }
    }

    fun refreshDeviceAndExports() {
        if (_uiState.value.isRunning) return
        viewModelScope.launch {
            val freshInfo = withContext(Dispatchers.Default) { runner.collectCurrentDeviceInfo() }
            val exports = withContext(Dispatchers.IO) {
                exporter.purgeStaleModelExportsIfNeeded()
                exporter.listExistingExportFiles()
            }
            _uiState.update {
                it.copy(
                    deviceInfo = freshInfo,
                    existingExports = exports
                )
            }
            recordDiagnostic(
                "INFO",
                "Refreshed telemetry: offline=${freshInfo.networkDisabledDuringTest}, exports=${exports.size}/4"
            )
        }
    }

    fun cancelActiveRun() {
        val job = activeJob ?: return
        recordDiagnostic("WARN", "User cancelled active research run.")
        job.cancel()
        activeJob = null
        _uiState.update {
            it.copy(
                isRunning = false,
                progress = null,
                errorMessage = "Run cancelled by user. Previously exported files remain preserved."
            )
        }
    }

    fun reportShareError(message: String) {
        recordDiagnostic("ERROR", message)
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun startModelSelfTest() {
        if (_uiState.value.isRunning) return
        restoreJob?.cancel()
        val executor = selfTestExecutor
        if (executor == null) {
            _uiState.update { it.copy(errorMessage = "Self-test runner is unavailable.") }
            return
        }
        _uiState.update {
            it.copy(
                isRunning = true,
                progress = BenchmarkProgress("Running v4.1 8-image model self-test...", 0, 9),
                selfTestReport = null,
                errorMessage = null,
                renderingWarningMessage = null,
                completionBannerMessage = null
            )
        }
        recordDiagnostic("INFO", "Launching v4.1 8-image model self-test against test_vectors.json...")

        activeJob = viewModelScope.launch {
            try {
                val report = executor(
                    { p -> _uiState.update { state -> if (state.isRunning) state.copy(progress = p) else state } },
                    { msg -> recordDiagnostic("INFO", msg) }
                )
                val statusBanner = if (report.allPassed) {
                    "Self-test PASS: ${report.passedCount}/${report.totalCount} images matched prediction, confidence (±0.02), and rejection flag."
                } else {
                    "Self-test FAIL: ${report.passedCount}/${report.totalCount} images passed. Review per-image deltas below."
                }
                _uiState.update { state ->
                    state.copy(
                        isRunning = false,
                        progress = null,
                        selfTestReport = report,
                        completionBannerMessage = if (report.allPassed) statusBanner else null,
                        errorMessage = if (!report.allPassed) statusBanner else null
                    )
                }
                recordDiagnostic(if (report.allPassed) "INFO" else "ERROR", statusBanner)
            } catch (ce: CancellationException) {
                recordDiagnostic("WARN", "Self-test coroutine cancelled.")
                _uiState.update { it.copy(isRunning = false, progress = null) }
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "[SelfTest] Model self-test failed", t)
                val errText = t.message ?: "Model self-test failed (${t.javaClass.simpleName})."
                recordDiagnostic("ERROR", "Self-test error: $errText")
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        progress = null,
                        errorMessage = errText
                    )
                }
            } finally {
                activeJob = null
            }
        }
    }

    fun startLatencyBenchmark() {
        if (_uiState.value.isRunning) return
        restoreJob?.cancel()
        val choice = _uiState.value.selectedChoice
        val customUri = _uiState.value.customBenchmarkUri
        val activeName = _uiState.value.customBenchmarkDisplayName ?: choice.displayName
        _uiState.update {
            it.copy(
                isRunning = true,
                progress = BenchmarkProgress("Preparing latency benchmark for $activeName...", 0, 113),
                latencyDisplayModel = null,
                errorMessage = null,
                renderingWarningMessage = null,
                completionBannerMessage = null
            )
        }
        recordDiagnostic("INFO", "Launching v4.1 10 warm-up + 100 measured latency benchmark on '$activeName'...")

        activeJob = viewModelScope.launch {
            try {
                val session = latencyExecutor(
                    choice,
                    customUri,
                    { p -> _uiState.update { state -> if (state.isRunning) state.copy(progress = p) else state } },
                    { msg -> recordDiagnostic("INFO", msg) }
                )

                val exports = withContext(Dispatchers.IO) { exporter.listExistingExportFiles() }
                val displayResult = buildSafeLatencyDisplayModel(session)
                val bannerText =
                    "Benchmark completed & verified: ${session.csvVerifiedRows}/${session.measuredRuns} measured runs exported cleanly."

                _uiState.update { state ->
                    state.copy(
                        isRunning = false,
                        progress = null,
                        deviceInfo = session.deviceInfo,
                        existingExports = exports,
                        latencyDisplayModel = displayResult.getOrNull(),
                        completionBannerMessage = bannerText,
                        errorMessage = null,
                        renderingWarningMessage = displayResult.exceptionOrNull()?.let { err ->
                            Log.e(TAG, "Error preparing latency display model after export", err)
                            "Benchmark files were exported safely (${exports.size}/4 files), but summary rendering hit an error: ${err.message}"
                        }
                    )
                }
                recordDiagnostic("INFO", bannerText)
            } catch (ce: CancellationException) {
                recordDiagnostic("WARN", "Latency benchmark coroutine cancelled.")
                _uiState.update { it.copy(isRunning = false, progress = null) }
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "Latency benchmark failed", t)
                val exports = withContext(Dispatchers.IO) { exporter.listExistingExportFiles() }
                val errText = t.message ?: "Latency benchmark failed (${t.javaClass.simpleName})."
                recordDiagnostic("ERROR", "Latency benchmark error: $errText")
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        progress = null,
                        existingExports = exports,
                        errorMessage = errText
                    )
                }
            } finally {
                activeJob = null
            }
        }
    }

    fun startPredictionEquivalence(
        includeBundledParityImages: Boolean,
        customImageUris: List<Uri> = emptyList(),
        diagnosticIncludeSpatialMap: Boolean = _uiState.value.diagnosticIncludeSpatialMap
    ) {
        if (_uiState.value.isRunning) return
        restoreJob?.cancel()
        val total = (if (includeBundledParityImages) initialChoices.size else 0) + customImageUris.size
        if (total <= 0) return

        _uiState.update {
            it.copy(
                isRunning = true,
                progress = BenchmarkProgress("Preparing v4.1 prediction equivalence ($total image(s))...", 0, total + 2),
                equivalenceDisplayModel = null,
                errorMessage = null,
                renderingWarningMessage = null,
                completionBannerMessage = null
            )
        }
        recordDiagnostic(
            "INFO",
            "Launching v4.1 prediction equivalence on $total image(s) (bundled=$includeBundledParityImages, custom=${customImageUris.size})..."
        )

        activeJob = viewModelScope.launch {
            try {
                val report = equivalenceExecutor(
                    includeBundledParityImages,
                    customImageUris,
                    diagnosticIncludeSpatialMap,
                    { p -> _uiState.update { state -> if (state.isRunning) state.copy(progress = p) else state } },
                    { msg -> recordDiagnostic("INFO", msg) }
                )

                val exports = withContext(Dispatchers.IO) { exporter.listExistingExportFiles() }
                val displayResult = buildSafeEquivalenceDisplayModel(report)
                val modeNote = if (report.diagnosticIncludeSpatialMap) " [diagnostic includeSpatialMap=true]" else ""
                val bannerText =
                    "Prediction equivalence completed & verified: ${report.samples.size} image(s) exported to android_prediction_equivalence.json$modeNote."

                _uiState.update { state ->
                    state.copy(
                        isRunning = false,
                        progress = null,
                        deviceInfo = report.deviceInfo,
                        existingExports = exports,
                        equivalenceDisplayModel = displayResult.getOrNull(),
                        completionBannerMessage = bannerText,
                        errorMessage = null,
                        renderingWarningMessage = displayResult.exceptionOrNull()?.let { err ->
                            Log.e(TAG, "[Equivalence][result_rendering] Error preparing display model after export", err)
                            "Equivalence JSON was exported safely, but summary rendering hit an error: ${err.message}"
                        }
                    )
                }
                recordDiagnostic("INFO", "[result_rendering] $bannerText")
            } catch (ce: CancellationException) {
                recordDiagnostic("WARN", "Prediction equivalence coroutine cancelled.")
                _uiState.update { it.copy(isRunning = false, progress = null) }
                throw ce
            } catch (t: Throwable) {
                Log.e(TAG, "[Equivalence] Prediction equivalence failed", t)
                val exports = withContext(Dispatchers.IO) { exporter.listExistingExportFiles() }
                val errText = t.message ?: "Prediction-equivalence run failed (${t.javaClass.simpleName})."
                recordDiagnostic("ERROR", "Equivalence error: $errText")
                _uiState.update {
                    it.copy(
                        isRunning = false,
                        progress = null,
                        existingExports = exports,
                        errorMessage = errText
                    )
                }
            } finally {
                activeJob = null
            }
        }
    }

    private fun restoreSavedResultsFromDisk() {
        restoreJob?.cancel()
        restoreJob = viewModelScope.launch {
            val fallbackInfo = _uiState.value.deviceInfo
            val (exports, restoredSession, restoredEquiv, warning) = withContext(Dispatchers.IO) {
                exporter.purgeStaleModelExportsIfNeeded()
                val existing = exporter.listExistingExportFiles()
                var warnMsg: String? = null
                val session = runCatching { exporter.restoreLastBenchmarkSession(fallbackInfo) }
                    .onFailure {
                        Log.e(TAG, "Restore benchmark session threw", it)
                        warnMsg = "Exported benchmark files are preserved, but previous summary could not be parsed: ${it.message}"
                    }
                    .getOrNull()
                val equiv = runCatching { exporter.restoreLastEquivalenceSummary() }
                    .onFailure {
                        Log.e(TAG, "Restore equivalence summary threw", it)
                    }
                    .getOrNull()
                Quadruple(existing, session, equiv, warnMsg)
            }

            val restoredLatencyDisplay = restoredSession?.let { buildSafeLatencyDisplayModel(it) }
            val restoredBanner = if (restoredSession != null && restoredLatencyDisplay?.isSuccess == true) {
                "Restored previous benchmark evidence from disk (${restoredSession.csvVerifiedRows} verified measured runs)."
            } else if (restoredEquiv != null) {
                "Restored previous prediction-equivalence export from disk (${restoredEquiv.sampleCount} image(s))."
            } else {
                null
            }

            _uiState.update { state ->
                state.copy(
                    existingExports = exports,
                    latencyDisplayModel = state.latencyDisplayModel ?: restoredLatencyDisplay?.getOrNull(),
                    equivalenceDisplayModel = state.equivalenceDisplayModel ?: restoredEquiv,
                    completionBannerMessage = state.completionBannerMessage ?: restoredBanner,
                    renderingWarningMessage = state.renderingWarningMessage
                        ?: warning
                        ?: restoredLatencyDisplay?.exceptionOrNull()?.let {
                            "Exported files remain intact, but restored summary formatting failed: ${it.message}"
                        }
                )
            }

            if (restoredSession != null) {
                recordDiagnostic(
                    "INFO",
                    "Restored ${restoredSession.csvVerifiedRows}-run benchmark summary from existing exported files."
                )
            }
            if (restoredEquiv != null) {
                recordDiagnostic(
                    "INFO",
                    "Restored ${restoredEquiv.sampleCount}-image equivalence summary from android_prediction_equivalence.json."
                )
            }
        }
    }

    private fun recordDiagnostic(level: String, message: String) {
        val event = BenchmarkDiagnosticEvent(
            timestampUtc = DeviceInfoCollector.currentIsoUtcTimestamp(),
            level = level,
            message = message
        )
        _uiState.update { state ->
            state.copy(diagnostics = (state.diagnostics + event).takeLast(MAX_DIAGNOSTIC_EVENTS))
        }
    }

    private data class Quadruple<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    companion object {
        private const val TAG = ResearchBenchmarkExporter.TAG
        private const val MAX_DIAGNOSTIC_EVENTS = 20

        fun factory(context: Context): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val appContext = context.applicationContext
                val exporter = ResearchBenchmarkExporter(appContext)
                val runner = ResearchBenchmarkRunner(context = appContext, exporter = exporter)
                val selfTestRunner = ModelSelfTestRunner(context = appContext)
                return ResearchBenchmarkViewModel(
                    runner = runner,
                    exporter = exporter,
                    selfTestRunner = selfTestRunner
                ) as T
            }
        }

        internal fun buildSafeLatencyDisplayModel(
            session: BenchmarkSessionResult
        ): Result<SafeLatencyDisplayModel> = runCatching {
            require(session.stageSummaries.isNotEmpty()) { "Stage summaries list is empty." }
            val firstPred = session.samples.firstOrNull()
            val allSame = session.samples.map { it.predictedClass }.distinct().size <= 1
            val predictionText = if (firstPred != null) {
                val confSuffix = if (firstPred.calibratedConfidence > 0f) {
                    val pct = String.format(Locale.US, "%.1f%%", firstPred.calibratedConfidence * 100f)
                    if (firstPred.isRejected) " • Not sure ($pct)" else " • $pct"
                } else {
                    ""
                }
                "${firstPred.predictedClass.canonicalName}$confSuffix (${if (allSame) "100% consistent" else "VARIED"})"
            } else {
                "N/A"
            }
            val explainText = firstPred?.explainabilityMethod?.name ?: "N/A"
            val coldText = String.format(
                Locale.US,
                "TFLite %s + SVM/Conf %s ms",
                safeFmt2(session.coldInit.tfliteInterpreterInitMs),
                safeFmt2(session.coldInit.svmLoadMs)
            )
            val rows = session.stageSummaries.map { s ->
                SafeStageRowDisplay(
                    stageKey = s.stageKey,
                    stageLabel = s.stageLabel,
                    meanFormatted = safeFmt2(s.meanMs),
                    medianFormatted = safeFmt2(s.medianMs),
                    stdDevFormatted = safeFmt2(s.stdDevMs),
                    minFormatted = safeFmt2(s.minMs),
                    maxFormatted = safeFmt2(s.maxMs),
                    p90Formatted = safeFmt2(s.p90Ms),
                    p95Formatted = safeFmt2(s.p95Ms),
                    p99Formatted = safeFmt2(s.p99Ms)
                )
            }
            SafeLatencyDisplayModel(
                sessionId = session.sessionId,
                completedAtIsoUtc = session.completedAtIsoUtc,
                measuredRuns = session.measuredRuns,
                verifiedCsvRows = session.csvVerifiedRows,
                inputSummary = "${session.inputLabel} (${session.inputWidth}x${session.inputHeight})",
                offlineSummary = "${session.deviceInfo.networkDisabledDuringTest} (Airplane: ${session.deviceInfo.airplaneModeEnabled})",
                predictionSummary = predictionText,
                explainabilitySummary = explainText,
                coldInitSummary = coldText,
                isRestoredFromDisk = session.isRestoredFromDisk,
                rows = rows
            )
        }

        internal fun buildSafeEquivalenceDisplayModel(
            report: PredictionEquivalenceReport
        ): Result<SafeEquivalenceDisplayModel> = runCatching {
            require(report.samples.isNotEmpty()) { "Prediction equivalence report contains zero samples." }
            val rows = report.samples.map { sample ->
                val sha = sample.sha256.orEmpty()
                val confText = if (sample.calibratedConfidence.isFinite() && sample.calibratedConfidence > 0f) {
                    String.format(Locale.US, "%.1f%%", sample.calibratedConfidence * 100f)
                } else {
                    "N/A"
                }
                EquivalenceDisplayRow(
                    sourceName = sample.sourceName,
                    dimensionsLabel = "${sample.inputWidth}x${sample.inputHeight}",
                    predictedClassName = sample.predictedClass.canonicalName,
                    decisionScoreFormatted = safeFmt4(sample.decisionScore.toDouble()),
                    marginFormatted = safeFmt4(sample.marginToRunnerUp.toDouble()),
                    featureCount = sample.featureVector.size,
                    pairwiseCount = sample.pairwiseScores.size,
                    sha256Short = if (sha.length >= 12) sha.take(12) else sha,
                    calibratedConfidenceFormatted = confText,
                    isRejected = sample.isRejected
                )
            }
            SafeEquivalenceDisplayModel(
                generatedAtIsoUtc = report.generatedAtIsoUtc,
                sampleCount = rows.size,
                isRestoredFromDisk = report.isRestoredFromDisk,
                rows = rows,
                diagnosticIncludeSpatialMap = report.diagnosticIncludeSpatialMap
            )
        }

        private fun safeFmt2(v: Double): String =
            if (v.isFinite()) String.format(Locale.US, "%.2f", v) else "N/A"

        private fun safeFmt4(v: Double): String =
            if (v.isFinite()) String.format(Locale.US, "%.4f", v) else "N/A"
    }
}
