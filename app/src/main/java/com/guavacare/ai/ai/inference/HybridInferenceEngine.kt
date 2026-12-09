package com.guavacare.ai.ai.inference

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import com.guavacare.ai.ai.classifier.ClassConfidenceScorer
import com.guavacare.ai.ai.classifier.LinearSVMClassifier
import com.guavacare.ai.ai.classifier.ModelAppConfig
import com.guavacare.ai.ai.classifier.SvmMulticlassStrategy
import com.guavacare.ai.ai.classifier.VoteConfidenceTier
import com.guavacare.ai.ai.explainability.HybridExplainabilityEngine
import com.guavacare.ai.ai.featureextractor.ModelFileStorage
import com.guavacare.ai.ai.featureextractor.TFLiteFeatureExtractor
import com.guavacare.ai.ai.featureextractor.TFLiteImportSummary
import com.guavacare.ai.ai.preprocessing.ImagePreprocessor
import com.guavacare.ai.ai.preprocessing.ImageQualityValidator
import com.guavacare.ai.core.constants.ModelConstants
import com.guavacare.ai.domain.model.GuavaLeafClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * Reusable on-device hybrid inference orchestrator executing:
 *   Image Quality Gate -> Square Center-Crop + 224x224 RGB [-1, 1] Preprocessing ->
 *   MobileNetV2 FP16 Conv-Map TFLite (`guava_convmap_fp16.tflite`, `[1, 7, 7, 1280]`) ->
 *   Global Average Pooling `F = mean(A, axis=(0, 1))` -> 1280-D float32 ->
 *   Plain-Kotlin One-vs-One Linear SVM (`svm_ovo_weights.json`, 10 pairs, majority vote) ->
 *   Temperature-Calibrated Confidence (`class_weights.json` + `app_config.json`) & Rejection Gate ->
 *   Visual Attribution (Feature-Map CAM).
 *
 * Runs 100% offline on-device.
 */
class HybridInferenceEngine(
    private val context: Context,
    private val qualityValidator: ImageQualityValidator = ImageQualityValidator(),
    private val preprocessor: ImagePreprocessor = ImagePreprocessor(),
    private val explainabilityEngine: HybridExplainabilityEngine = HybridExplainabilityEngine(preprocessor),
    private val modelFileStorage: ModelFileStorage = ModelFileStorage(context),
    private val modelValidator: ModelValidator = ModelValidator(context, modelFileStorage),
    private val occlusionGridSize: Int = 4
) : AutoCloseable {

    private val loadLock = Any()
    private var featureExtractor: TFLiteFeatureExtractor? = null
    private var svmClassifier: LinearSVMClassifier? = null
    private var confidenceScorer: ClassConfidenceScorer? = null
    private var appConfig: ModelAppConfig? = null
    private var loadedModelVersion: String = "unloaded"

    @Volatile
    var lastMeasuredInferenceMs: Long? = null
        private set

    fun isPipelineLoadedInMemory(): Boolean =
        featureExtractor != null && svmClassifier != null && confidenceScorer != null && appConfig != null

    fun inspectModelHealth(): ModelHealthStatus =
        modelValidator.inspect().copy(isRuntimeWarm = isPipelineLoadedInMemory())

    fun currentColdInitMs(): Long? = featureExtractor?.currentMetadata()?.coldInitTimeMs

    /**
     * Verifies bundled/imported model assets, runs the in-app self-check (feature dim == 1280,
     * SVM weights == 10 x 1280), and preloads the LiteRT interpreter + OvO Linear SVM once into memory.
     * Gracefully handles UnsatisfiedLinkError on JVM test hosts (e.g. Robolectric).
     */
    suspend fun preloadAndVerifyPipeline(): ModelHealthStatus = withContext(Dispatchers.Default) {
        val baseHealth = modelValidator.inspect()
        if (!baseHealth.isProductionReady) {
            return@withContext baseHealth.copy(isRuntimeWarm = false)
        }
        return@withContext try {
            ensureProductionPipelineLoaded(baseHealth.modelVersion)
            baseHealth.copy(isRuntimeWarm = true, runtimeError = null)
        } catch (t: Throwable) {
            if (isUnsatisfiedLinkCause(t)) {
                // On JVM host unit tests without Android native .so libs, still verify JSON model contracts
                try {
                    val labelsText = modelValidator.readAssetText(ModelConstants.LABELS_ASSET_PATH)
                    val svm = LinearSVMClassifier.fromJson(
                        weightsJson = modelValidator.readAssetText(ModelConstants.SVM_OVO_WEIGHTS_ASSET_PATH),
                        labelsJson = labelsText,
                        enforceProductionContract = true
                    )
                    svm.verifyProductionContract()
                    val scorer = ClassConfidenceScorer.fromJson(
                        classWeightsJson = modelValidator.readAssetText(ModelConstants.CLASS_WEIGHTS_ASSET_PATH),
                        labelsJson = labelsText,
                        enforceProductionContract = true
                    )
                    scorer.verifyProductionContract()
                    ModelAppConfig.fromJson(modelValidator.readAssetText(ModelConstants.APP_CONFIG_ASSET_PATH))
                    baseHealth.copy(isRuntimeWarm = false, runtimeError = null)
                } catch (weightErr: Throwable) {
                    baseHealth.copy(
                        isProductionReady = false,
                        classifierWeightsReady = false,
                        isRuntimeWarm = false,
                        runtimeError = weightErr.message ?: "Classifier weights/config self-check failed"
                    )
                }
            } else {
                baseHealth.copy(
                    isProductionReady = false,
                    isRuntimeWarm = false,
                    runtimeError = t.message ?: "Failed to initialize on-device model"
                )
            }
        }
    }

    private fun isUnsatisfiedLinkCause(t: Throwable?): Boolean {
        var cur: Throwable? = t
        while (cur != null) {
            if (cur is UnsatisfiedLinkError || cur is NoClassDefFoundError) return true
            cur = cur.cause
        }
        return false
    }

    suspend fun importTfliteModel(uri: Uri): Result<Pair<TFLiteImportSummary, ModelHealthStatus>> =
        withContext(Dispatchers.IO) {
            modelFileStorage.importTfliteFromUri(uri).map { summary ->
                close()
                summary to modelValidator.inspect()
            }
        }

    suspend fun removeImportedTfliteModel(): ModelHealthStatus =
        withContext(Dispatchers.IO) {
            modelFileStorage.deleteImportedModel()
            close()
            modelValidator.inspect()
        }

    suspend fun checkImageQuality(bitmap: Bitmap): com.guavacare.ai.ai.preprocessing.ImageQualityReport =
        withContext(Dispatchers.Default) {
            qualityValidator.validate(bitmap)
        }

    /**
     * Regenerates a genuine model-based explanation for a previously saved scan whose
     * original heatmap PNG was not persisted. Returns null if trained model assets or native
     * LiteRT runtime are unavailable so the caller can fall back honestly.
     */
    suspend fun regenerateModelExplainability(
        bitmap: Bitmap,
        targetClass: GuavaLeafClass
    ): com.guavacare.ai.ai.explainability.ExplainabilityResult? = withContext(Dispatchers.Default) {
        runCatching {
            val health = modelValidator.inspect()
            if (!health.isProductionReady) return@runCatching null
            ensureProductionPipelineLoaded(health.modelVersion)
            val extractor = requireNotNull(featureExtractor)
            val svm = requireNotNull(svmClassifier)

            val inputBuffer = preprocessor.preprocessToByteBuffer(bitmap)
            val extraction = extractor.extractFeatures(inputBuffer, includeSpatialMap = true)
            val classIndex = svm.classes.indexOf(targetClass).takeIf { it >= 0 } ?: return@runCatching null

            val spatialMap = extraction.spatialFeatureMap
            if (spatialMap != null) {
                explainabilityEngine.computeSvmWeightedFeatureMapCam(
                    spatialMap = spatialMap,
                    predictedClassIndex = classIndex,
                    svm = svm
                )
            } else {
                val baselineMargin = svm.classSignedMarginSum(extraction.featureVector, classIndex)
                explainabilityEngine.computeHybridOcclusionSensitivity(
                    sourceBitmap = bitmap,
                    baselinePredictedClassIndex = classIndex,
                    baselineMarginSum = baselineMargin,
                    extractor = extractor,
                    svm = svm,
                    gridSize = occlusionGridSize
                )
            }
        }.getOrNull()
    }

    suspend fun analyzeLeaf(
        bitmap: Bitmap,
        imagePath: String,
        enforceQualityGate: Boolean,
        allowDevMockMode: Boolean,
        onStageChanged: (String) -> Unit = {}
    ): PredictionOutcome = withContext(Dispatchers.Default) {
        try {
            onStageChanged("quality")
            val qStart = SystemClock.elapsedRealtime()
            val qualityReport = qualityValidator.validate(bitmap)
            val qualityMs = SystemClock.elapsedRealtime() - qStart

            if (qualityReport.isNonLeaf || (enforceQualityGate && !qualityReport.isValid)) {
                return@withContext PredictionOutcome.QualityRejected(
                    imagePath = imagePath,
                    report = qualityReport
                )
            }

            val health = modelValidator.inspect()
            if (!health.isProductionReady) {
                if (!allowDevMockMode) {
                    return@withContext PredictionOutcome.ModelAssetsMissing(
                        imagePath = imagePath,
                        healthStatus = health
                    )
                }
                return@withContext runIsolatedDevMockPipeline(
                    bitmap = bitmap,
                    imagePath = imagePath,
                    qualityReport = qualityReport,
                    qualityMs = qualityMs,
                    onStageChanged = onStageChanged
                )
            }

            ensureProductionPipelineLoaded(health.modelVersion)
            val extractor = requireNotNull(featureExtractor)
            val svm = requireNotNull(svmClassifier)
            val scorer = requireNotNull(confidenceScorer)
            val config = requireNotNull(appConfig)

            onStageChanged("inference")
            val preStart = SystemClock.elapsedRealtime()
            val inputBuffer = preprocessor.preprocessToByteBuffer(bitmap)
            val preMs = SystemClock.elapsedRealtime() - preStart

            val extraction = extractor.extractFeatures(inputBuffer, includeSpatialMap = true)

            val svmStart = SystemClock.elapsedRealtime()
            // Step 2b: OvO Linear SVM prediction on F = mean(A, axis=(0,1))
            val svmPred = svm.predict(extraction.featureVector)
            // Step 2c: Temperature-calibrated confidence from class_weights.json + app_config.json
            val confidenceResult = scorer.score(
                features = extraction.featureVector,
                temperature = config.temperature,
                rejectThreshold = config.rejectThreshold
            )
            val svmMs = SystemClock.elapsedRealtime() - svmStart

            onStageChanged("explainability")
            val spatialMap = extraction.spatialFeatureMap
            val explainability = if (spatialMap != null) {
                explainabilityEngine.computeSvmWeightedFeatureMapCam(
                    spatialMap = spatialMap,
                    predictedClassIndex = svmPred.predictedIndex,
                    svm = svm
                )
            } else {
                val baselineMargin = svm.classSignedMarginSum(extraction.featureVector, svmPred.predictedIndex)
                explainabilityEngine.computeHybridOcclusionSensitivity(
                    sourceBitmap = bitmap,
                    baselinePredictedClassIndex = svmPred.predictedIndex,
                    baselineMarginSum = baselineMargin,
                    extractor = extractor,
                    svm = svm,
                    gridSize = occlusionGridSize
                )
            }

            val coreInferenceMs = preMs + extraction.inferenceTimeMs + svmMs
            lastMeasuredInferenceMs = coreInferenceMs

            PredictionOutcome.Success(
                PredictionResult(
                    imagePath = imagePath,
                    predictedClass = svmPred.predictedClass,
                    decisionScore = svmPred.decisionScore,
                    calibratedConfidence = confidenceResult.confidence,
                    marginToRunnerUp = svmPred.marginToRunnerUp,
                    allScores = svmPred.allScores,
                    strategy = svmPred.strategy,
                    isLowMarginUncertain = confidenceResult.isRejected || svmPred.isLowMarginUncertain,
                    qualityReport = qualityReport,
                    explainability = explainability,
                    metrics = InferenceMetrics(
                        qualityCheckMs = qualityMs,
                        preprocessingMs = preMs,
                        featureExtractionMs = extraction.inferenceTimeMs,
                        svmClassificationMs = svmMs,
                        explainabilityMs = explainability.generationTimeMs,
                        totalInferenceMs = coreInferenceMs,
                        coldInitTimeMs = extractor.currentMetadata()?.coldInitTimeMs
                    ),
                    modelVersion = loadedModelVersion,
                    isMockResult = false,
                    winningVotes = svmPred.winningVotes,
                    maxVotes = svmPred.maxVotes,
                    votesByClass = svmPred.votesByClass,
                    confidenceTier = svmPred.confidenceTier,
                    isRejected = confidenceResult.isRejected,
                    rejectThreshold = config.rejectThreshold.toFloat(),
                    classProbabilities = confidenceResult.probabilitiesByClass
                )
            )
        } catch (t: Throwable) {
            PredictionOutcome.Error(
                message = t.message ?: "Unexpected inference failure",
                cause = t
            )
        }
    }

    private fun ensureProductionPipelineLoaded(version: String) {
        if (featureExtractor != null && svmClassifier != null && confidenceScorer != null && appConfig != null) return
        synchronized(loadLock) {
            if (featureExtractor != null && svmClassifier != null && confidenceScorer != null && appConfig != null) return
            val extractor = TFLiteFeatureExtractor(
                context = context,
                modelFileStorage = modelFileStorage
            )
            val meta = extractor.ensureInitialized()
            val tfliteFeatureDim = meta.outputFeatureShape.lastOrNull() ?: -1
            require(tfliteFeatureDim == ModelConstants.FEATURE_DIMENSION) {
                "Self-check failed: TFLite output feature length is $tfliteFeatureDim, expected ${ModelConstants.FEATURE_DIMENSION}."
            }

            val labelsJson = modelValidator.readAssetText(ModelConstants.LABELS_ASSET_PATH)
            val svm = LinearSVMClassifier.fromJson(
                weightsJson = modelValidator.readAssetText(ModelConstants.SVM_OVO_WEIGHTS_ASSET_PATH),
                labelsJson = labelsJson,
                enforceProductionContract = true
            )
            svm.verifyProductionContract()
            require(svm.featureDimension == tfliteFeatureDim) {
                "Self-check failed: SVM feature dimension (${svm.featureDimension}) != TFLite output ($tfliteFeatureDim)."
            }

            val scorer = ClassConfidenceScorer.fromJson(
                classWeightsJson = modelValidator.readAssetText(ModelConstants.CLASS_WEIGHTS_ASSET_PATH),
                labelsJson = labelsJson,
                enforceProductionContract = true
            )
            scorer.verifyProductionContract()

            val config = ModelAppConfig.fromJson(
                modelValidator.readAssetText(ModelConstants.APP_CONFIG_ASSET_PATH)
            )

            featureExtractor = extractor
            svmClassifier = svm
            confidenceScorer = scorer
            appConfig = config
            loadedModelVersion = version
        }
    }

    /**
     * Strictly isolated Development Mock pipeline for testing end-to-end UI, explainability overlays,
     * Room history, and Insights when trained model assets are absent.
     */
    private fun runIsolatedDevMockPipeline(
        bitmap: Bitmap,
        imagePath: String,
        qualityReport: com.guavacare.ai.ai.preprocessing.ImageQualityReport,
        qualityMs: Long,
        onStageChanged: (String) -> Unit
    ): PredictionOutcome.Success {
        onStageChanged("inference")
        val preStart = SystemClock.elapsedRealtime()
        val resized = preprocessor.resizeForModel(bitmap)
        val pixels = IntArray(resized.width * resized.height)
        resized.getPixels(pixels, 0, resized.width, 0, 0, resized.width, resized.height)
        if (resized != bitmap) resized.recycle()
        val preMs = SystemClock.elapsedRealtime() - preStart

        val scoreStart = SystemClock.elapsedRealtime()
        var greenPx = 0
        var yellowPx = 0
        var brownPx = 0
        var darkPx = 0
        var brightHolePx = 0
        for (p in pixels) {
            val r = Color.red(p)
            val g = Color.green(p)
            val b = Color.blue(p)
            val lum = (0.299f * r + 0.587f * g + 0.114f * b)
            when {
                lum < 48f -> darkPx++
                r > 130 && g > 125 && b < 95 && r >= g - 15 -> yellowPx++
                r > 90 && g in 45..115 && b < 75 && r > g + 15 -> brownPx++
                g > r + 10 && g > b + 12 -> greenPx++
                lum > 215f -> brightHolePx++
            }
        }
        val n = max(1, pixels.size).toFloat()
        val rawScores = linkedMapOf(
            GuavaLeafClass.ANTHRACNOSE to (-0.65f + (brownPx / n) * 4.2f),
            GuavaLeafClass.HEALTHY to (-0.30f + (greenPx / n) * 2.4f - (brownPx / n) * 2.0f - (darkPx / n) * 1.6f),
            GuavaLeafClass.NUTRIENT_STRESS to (-0.55f + (yellowPx / n) * 3.8f),
            GuavaLeafClass.PEST_DAMAGE to (-0.70f + (brightHolePx / n) * 2.6f + (brownPx / n) * 1.1f),
            GuavaLeafClass.SOOTY_MOLD to (-0.60f + (darkPx / n) * 3.6f)
        )
        val sorted = rawScores.entries.sortedByDescending { it.value }
        val top = sorted[0]
        val mockVotes = linkedMapOf<GuavaLeafClass, Int>()
        sorted.forEachIndexed { idx, entry ->
            mockVotes[entry.key] = (4 - idx).coerceAtLeast(0)
        }
        val scoreMs = SystemClock.elapsedRealtime() - scoreStart

        onStageChanged("explainability")
        val explainability = explainabilityEngine.computeDevMockContrastMap(bitmap)
        val totalMs = preMs + scoreMs
        lastMeasuredInferenceMs = totalMs

        return PredictionOutcome.Success(
            PredictionResult(
                imagePath = imagePath,
                predictedClass = top.key,
                decisionScore = 3f,
                calibratedConfidence = null,
                marginToRunnerUp = 1f,
                allScores = mockVotes.mapValues { it.value.toFloat() },
                strategy = SvmMulticlassStrategy.OVO,
                isLowMarginUncertain = false,
                qualityReport = qualityReport,
                explainability = explainability,
                metrics = InferenceMetrics(
                    qualityCheckMs = qualityMs,
                    preprocessingMs = preMs,
                    featureExtractionMs = 0L,
                    svmClassificationMs = scoreMs,
                    explainabilityMs = explainability.generationTimeMs,
                    totalInferenceMs = totalMs,
                    coldInitTimeMs = null
                ),
                modelVersion = "DEV-MOCK (No Trained Weights Loaded)",
                isMockResult = true,
                winningVotes = 3,
                maxVotes = ModelConstants.MAX_OVO_VOTES,
                votesByClass = mockVotes,
                confidenceTier = VoteConfidenceTier.MEDIUM
            )
        )
    }

    override fun close() {
        synchronized(loadLock) {
            featureExtractor?.close()
            featureExtractor = null
            svmClassifier = null
            confidenceScorer = null
            appConfig = null
        }
    }
}
