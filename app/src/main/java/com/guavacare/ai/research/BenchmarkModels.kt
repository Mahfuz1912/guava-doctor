package com.guavacare.ai.research

import com.guavacare.ai.ai.classifier.PairwiseSvmScore
import com.guavacare.ai.ai.classifier.SvmMulticlassStrategy
import com.guavacare.ai.ai.explainability.ExplanationMethodType
import com.guavacare.ai.domain.model.GuavaLeafClass
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

data class StageLatencySummary(
    val stageKey: String,
    val stageLabel: String,
    val sampleCount: Int,
    val meanMs: Double,
    val medianMs: Double,
    val stdDevMs: Double,
    val minMs: Double,
    val maxMs: Double,
    val p90Ms: Double,
    val p95Ms: Double,
    val p99Ms: Double
)

data class BenchmarkRunSample(
    val runIndex: Int,
    val qualityAssessmentMs: Double,
    val preprocessingMs: Double,
    val featureExtractionMs: Double,
    val standardScalerMs: Double,
    val linearSvmMs: Double,
    val svmWeightedCamMs: Double,
    val modelOnlyInferenceMs: Double,
    val completeAssessmentMs: Double,
    val predictedClass: GuavaLeafClass,
    val decisionScore: Float,
    val marginToRunnerUp: Float,
    val explainabilityMethod: ExplanationMethodType,
    val calibratedConfidence: Float = 0f,
    val isRejected: Boolean = false
)

data class ColdInitMetrics(
    val tfliteInterpreterInitMs: Double,
    val scalerLoadMs: Double,
    val svmLoadMs: Double,
    val totalColdInitMs: Double
)

data class DeviceRuntimeInfo(
    val capturedAtIsoUtc: String,
    val appVersionName: String,
    val appVersionCode: Int,
    val applicationId: String,
    val manufacturer: String,
    val brand: String,
    val model: String,
    val device: String,
    val hardware: String,
    val socModel: String,
    val androidVersion: String,
    val sdkInt: Int,
    val securityPatch: String,
    val primaryAbi: String,
    val supportedAbis: List<String>,
    val cpuCores: Int,
    val totalRamBytes: Long,
    val availableRamBytes: Long,
    val inferenceRuntime: String,
    val executionBackend: String,
    val threadCount: Int,
    val batchSize: Int,
    val modelAssetPath: String,
    val modelSource: String,
    val modelSizeBytes: Long,
    val inputTensorShape: String,
    val featureOutputShape: String,
    val spatialMapOutputShape: String,
    val classifierStrategy: String,
    val airplaneModeEnabled: Boolean,
    val networkConnected: Boolean,
    val wifiConnected: Boolean,
    val cellularConnected: Boolean,
    val networkDisabledDuringTest: Boolean,
    val activeNetworkTransports: List<String>
) {
    val totalRamGb: Double get() = totalRamBytes / (1024.0 * 1024.0 * 1024.0)
    val availableRamGb: Double get() = availableRamBytes / (1024.0 * 1024.0 * 1024.0)
    val modelSizeMb: Double get() = modelSizeBytes / (1024.0 * 1024.0)
}

data class BenchmarkInputChoice(
    val id: String,
    val displayName: String,
    val assetPath: String?,
    val expectedClass: GuavaLeafClass?,
    val isCustomUri: Boolean = false
)

data class BenchmarkExportArtifacts(
    val rawCsvFile: File,
    val summaryMarkdownFile: File,
    val deviceInfoJsonFile: File
)

data class CsvVerificationResult(
    val isValid: Boolean,
    val verifiedRowCount: Int,
    val expectedRowCount: Int,
    val errorDetail: String? = null
)

data class BenchmarkSessionResult(
    val sessionId: String,
    val startedAtIsoUtc: String,
    val completedAtIsoUtc: String,
    val inputLabel: String,
    val inputWidth: Int,
    val inputHeight: Int,
    val inputSha256: String?,
    val warmupRuns: Int,
    val measuredRuns: Int,
    val batchSize: Int,
    val deviceInfo: DeviceRuntimeInfo,
    val coldInit: ColdInitMetrics,
    val samples: List<BenchmarkRunSample>,
    val stageSummaries: List<StageLatencySummary>,
    val exportedFiles: BenchmarkExportArtifacts,
    val csvVerifiedRows: Int = samples.size,
    val isRestoredFromDisk: Boolean = false
)

data class EquivalenceSampleResult(
    val imageId: String,
    val sourceName: String,
    val sourceType: String,
    val expectedClass: GuavaLeafClass?,
    val inputWidth: Int,
    val inputHeight: Int,
    val sha256: String?,
    val predictedClass: GuavaLeafClass,
    val predictedIndex: Int,
    val decisionScore: Float,
    val marginToRunnerUp: Float,
    val multiclassStrategy: SvmMulticlassStrategy,
    val isLowMarginUncertain: Boolean,
    val qualityValid: Boolean,
    val qualityNonLeaf: Boolean,
    val qualityBlurVariance: Double,
    val qualityMeanLuminance: Double,
    val qualityFoliageRatio: Float,
    val featureVector: FloatArray,
    val standardizedFeatures: FloatArray,
    val pairwiseScores: List<PairwiseSvmScore>,
    val aggregatedClassScores: Map<GuavaLeafClass, Float>,
    val inferenceOnlyMs: Double,
    val calibratedConfidence: Float = 0f,
    val isRejected: Boolean = false,
    val rejectThreshold: Float = 0f,
    val temperature: Float = 1f,
    val classProbabilities: Map<GuavaLeafClass, Float> = emptyMap()
)

data class PredictionEquivalenceReport(
    val generatedAtIsoUtc: String,
    val deviceInfo: DeviceRuntimeInfo,
    val samples: List<EquivalenceSampleResult>,
    val exportedEquivalenceFile: File,
    val exportedDeviceInfoFile: File,
    val isRestoredFromDisk: Boolean = false,
    val diagnosticIncludeSpatialMap: Boolean = false
)

/**
 * Lightweight, display-safe summary row for EquivalenceResultsCard that works identically
 * for live runs and disk-restored equivalence reports without holding 1,280-D float arrays in UI state.
 */
data class EquivalenceDisplayRow(
    val sourceName: String,
    val dimensionsLabel: String,
    val predictedClassName: String,
    val decisionScoreFormatted: String,
    val marginFormatted: String,
    val featureCount: Int,
    val pairwiseCount: Int,
    val sha256Short: String = "",
    val calibratedConfidenceFormatted: String = "N/A",
    val isRejected: Boolean = false
)

data class SafeEquivalenceDisplayModel(
    val generatedAtIsoUtc: String,
    val sampleCount: Int,
    val isRestoredFromDisk: Boolean,
    val rows: List<EquivalenceDisplayRow>,
    val diagnosticIncludeSpatialMap: Boolean = false
)

data class SafeStageRowDisplay(
    val stageKey: String,
    val stageLabel: String,
    val meanFormatted: String,
    val medianFormatted: String,
    val stdDevFormatted: String,
    val minFormatted: String,
    val maxFormatted: String,
    val p90Formatted: String,
    val p95Formatted: String,
    val p99Formatted: String
)

data class SafeLatencyDisplayModel(
    val sessionId: String,
    val completedAtIsoUtc: String,
    val measuredRuns: Int,
    val verifiedCsvRows: Int,
    val inputSummary: String,
    val offlineSummary: String,
    val predictionSummary: String,
    val explainabilitySummary: String,
    val coldInitSummary: String,
    val isRestoredFromDisk: Boolean,
    val rows: List<SafeStageRowDisplay>
)

data class BenchmarkDiagnosticEvent(
    val timestampUtc: String,
    val level: String,
    val message: String
)

data class BenchmarkProgress(
    val phase: String,
    val completedSteps: Int,
    val totalSteps: Int
) {
    val fraction: Float
        get() = if (totalSteps <= 0) 0f else (completedSteps.toFloat() / totalSteps.toFloat()).coerceIn(0f, 1f)
}

/**
 * Pure statistical calculator for high-resolution millisecond timings.
 * Uses sample standard deviation (N - 1) and linear-interpolated quantiles (R-7 / NumPy default).
 */
object LatencyStatsCalculator {

    fun summarize(
        stageKey: String,
        stageLabel: String,
        valuesMs: List<Double>
    ): StageLatencySummary {
        require(valuesMs.isNotEmpty()) { "Cannot compute latency statistics for empty stage '$stageKey'." }
        val sorted = valuesMs.sorted()
        val n = sorted.size
        val mean = sorted.sum() / n.toDouble()
        val variance = if (n > 1) {
            var acc = 0.0
            for (v in sorted) {
                val d = v - mean
                acc += d * d
            }
            acc / (n - 1).toDouble()
        } else {
            0.0
        }
        return StageLatencySummary(
            stageKey = stageKey,
            stageLabel = stageLabel,
            sampleCount = n,
            meanMs = mean,
            medianMs = percentileSorted(sorted, 50.0),
            stdDevMs = sqrt(variance),
            minMs = sorted.first(),
            maxMs = sorted.last(),
            p90Ms = percentileSorted(sorted, 90.0),
            p95Ms = percentileSorted(sorted, 95.0),
            p99Ms = percentileSorted(sorted, 99.0)
        )
    }

    internal fun percentileSorted(sorted: List<Double>, p: Double): Double {
        if (sorted.size == 1) return sorted[0]
        val clamped = p.coerceIn(0.0, 100.0)
        val rank = (clamped / 100.0) * (sorted.size - 1)
        val lowerIdx = floor(rank).toInt().coerceIn(0, sorted.lastIndex)
        val upperIdx = ceil(rank).toInt().coerceIn(0, sorted.lastIndex)
        if (lowerIdx == upperIdx) return sorted[lowerIdx]
        val weight = rank - lowerIdx
        return sorted[lowerIdx] + weight * (sorted[upperIdx] - sorted[lowerIdx])
    }
}
