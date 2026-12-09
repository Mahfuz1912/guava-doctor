package com.guavacare.ai.research

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.guavacare.ai.ai.classifier.ClassConfidenceScorer
import com.guavacare.ai.ai.classifier.LinearSVMClassifier
import com.guavacare.ai.ai.classifier.ModelAppConfig
import com.guavacare.ai.ai.featureextractor.ModelFileStorage
import com.guavacare.ai.ai.featureextractor.TFLiteFeatureExtractor
import com.guavacare.ai.ai.inference.ModelValidator
import com.guavacare.ai.ai.preprocessing.ImagePreprocessor
import com.guavacare.ai.core.constants.ModelConstants
import com.guavacare.ai.domain.model.GuavaLeafClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.util.Locale
import kotlin.math.abs

data class SelfTestVectorEntry(
    val imageRelativePath: String,
    val trueClass: String,
    val expectedPred: GuavaLeafClass,
    val expectedConfidence: Double,
    val expectedRejected: Boolean,
    val expectedConvMapMeanFirst5: List<Double>
)

data class ModelSelfTestItemResult(
    val imageName: String,
    val expectedPred: String,
    val actualPred: String,
    val expectedConfidence: Double,
    val actualConfidence: Double,
    val confidenceDelta: Double,
    val expectedRejected: Boolean,
    val actualRejected: Boolean,
    val predMatches: Boolean,
    val confidenceMatches: Boolean,
    val rejectedMatches: Boolean,
    val passed: Boolean,
    val actualConvMeanFirst5: List<Double>,
    val expectedConvMeanFirst5: List<Double>
)

data class ModelSelfTestReport(
    val executedAtIsoUtc: String,
    val modelVersion: String,
    val temperature: Double,
    val rejectThreshold: Double,
    val passedCount: Int,
    val totalCount: Int,
    val allPassed: Boolean,
    val items: List<ModelSelfTestItemResult>
)

/**
 * Runs the bundled 8-image v4.1 model self-test (`assets/selftest/test_images/` against
 * `assets/selftest/test_vectors.json`) using the exact production pipeline:
 *   ImagePreprocessor -> TFLiteFeatureExtractor (guava_convmap_fp16.tflite -> mean(A, axis=(0,1))) ->
 *   LinearSVMClassifier (svm_ovo_weights.json) -> ClassConfidenceScorer (class_weights.json + app_config.json).
 *
 * Pass criteria per image:
 *   - Predicted class matches `expected_pred` exactly
 *   - Calibrated confidence is within ±0.02 of `expected_confidence`
 *   - Rejection decision (`confidence < reject_threshold`) matches `expected_rejected` exactly
 */
class ModelSelfTestRunner(
    private val context: Context,
    private val modelFileStorage: ModelFileStorage = ModelFileStorage(context),
    private val modelValidator: ModelValidator = ModelValidator(context, modelFileStorage)
) {

    suspend fun runSelfTest(
        onProgress: (BenchmarkProgress) -> Unit = {},
        onDiagnostic: (String) -> Unit = {}
    ): ModelSelfTestReport = withContext(Dispatchers.Default) {
        val vectorsJson = modelValidator.readAssetText(ModelConstants.SELF_TEST_VECTORS_ASSET_PATH)
        val entries = parseTestVectors(vectorsJson)
        val totalSteps = entries.size + 1

        onProgress(BenchmarkProgress("Loading v4.1 model, weights & app_config.json...", 0, totalSteps))
        val labelsJson = modelValidator.readAssetText(ModelConstants.LABELS_ASSET_PATH)
        val appConfig = ModelAppConfig.fromJson(
            modelValidator.readAssetText(ModelConstants.APP_CONFIG_ASSET_PATH)
        )
        val svm = LinearSVMClassifier.fromJson(
            weightsJson = modelValidator.readAssetText(ModelConstants.SVM_OVO_WEIGHTS_ASSET_PATH),
            labelsJson = labelsJson,
            enforceProductionContract = true
        )
        val scorer = ClassConfidenceScorer.fromJson(
            classWeightsJson = modelValidator.readAssetText(ModelConstants.CLASS_WEIGHTS_ASSET_PATH),
            labelsJson = labelsJson,
            enforceProductionContract = true
        )
        val preprocessor = ImagePreprocessor(inputSize = appConfig.inputSize)

        val extractor = TFLiteFeatureExtractor(
            context = context,
            modelAssetPath = ModelConstants.TFLITE_MODEL_ASSET_PATH,
            numThreads = ResearchBenchmarkRunner.BENCHMARK_THREAD_COUNT,
            modelFileStorage = modelFileStorage
        )

        try {
            extractor.ensureInitialized()
            val results = ArrayList<ModelSelfTestItemResult>(entries.size)

            entries.forEachIndexed { index, entry ->
                ensureActive()
                val shortName = entry.imageRelativePath.substringAfterLast('/')
                onProgress(
                    BenchmarkProgress(
                        phase = "Self-test ${index + 1}/${entries.size}: $shortName",
                        completedSteps = index + 1,
                        totalSteps = totalSteps
                    )
                )

                val assetPath = "${ModelConstants.SELF_TEST_ASSET_DIR}/${entry.imageRelativePath}"
                val rawBytes = context.assets.open(assetPath).use { it.readBytes() }
                val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
                val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
                    ?: throw IllegalStateException("Failed to decode self-test image: $assetPath")

                val itemResult = try {
                    val inputBuffer = preprocessor.preprocessToByteBuffer(bitmap)
                    val extraction = extractor.extractFeatures(inputBuffer, includeSpatialMap = false)
                    val svmPred = svm.predict(extraction.featureVector)
                    val confResult = scorer.score(
                        features = extraction.featureVector,
                        temperature = appConfig.temperature,
                        rejectThreshold = appConfig.rejectThreshold
                    )

                    val predMatches = svmPred.predictedClass == entry.expectedPred
                    val confDelta = abs(confResult.confidenceDouble - entry.expectedConfidence)
                    val confMatches = confDelta <= CONFIDENCE_TOLERANCE
                    val rejMatches = confResult.isRejected == entry.expectedRejected
                    val passed = predMatches && confMatches && rejMatches

                    val first5 = extraction.featureVector.take(5).map { it.toDouble() }
                    val statusTag = if (passed) "PASS" else "FAIL"
                    val logLine = String.format(
                        Locale.US,
                        "[SelfTest] %s %s: pred=%s (exp %s), conf=%.4f (exp %.4f, Δ=%.4f), rej=%s (exp %s)",
                        statusTag,
                        shortName,
                        svmPred.predictedClass.canonicalName,
                        entry.expectedPred.canonicalName,
                        confResult.confidenceDouble,
                        entry.expectedConfidence,
                        confDelta,
                        confResult.isRejected,
                        entry.expectedRejected
                    )
                    Log.i(TAG, logLine)
                    onDiagnostic(logLine)

                    ModelSelfTestItemResult(
                        imageName = shortName,
                        expectedPred = entry.expectedPred.canonicalName,
                        actualPred = svmPred.predictedClass.canonicalName,
                        expectedConfidence = entry.expectedConfidence,
                        actualConfidence = confResult.confidenceDouble,
                        confidenceDelta = confDelta,
                        expectedRejected = entry.expectedRejected,
                        actualRejected = confResult.isRejected,
                        predMatches = predMatches,
                        confidenceMatches = confMatches,
                        rejectedMatches = rejMatches,
                        passed = passed,
                        actualConvMeanFirst5 = first5,
                        expectedConvMeanFirst5 = entry.expectedConvMapMeanFirst5
                    )
                } finally {
                    if (!bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                }
                results += itemResult
            }

            onProgress(BenchmarkProgress("Self-test complete", totalSteps, totalSteps))
            val passedCount = results.count { it.passed }
            ModelSelfTestReport(
                executedAtIsoUtc = DeviceInfoCollector.currentIsoUtcTimestamp(),
                modelVersion = ModelConstants.MODEL_VERSION_LABEL,
                temperature = appConfig.temperature,
                rejectThreshold = appConfig.rejectThreshold,
                passedCount = passedCount,
                totalCount = results.size,
                allPassed = passedCount == results.size && results.isNotEmpty(),
                items = results
            )
        } finally {
            runCatching { extractor.close() }
        }
    }

    companion object {
        private const val TAG = ResearchBenchmarkExporter.TAG
        const val CONFIDENCE_TOLERANCE = 0.02

        fun parseTestVectors(jsonText: String): List<SelfTestVectorEntry> {
            val arr = JSONArray(jsonText.trim())
            require(arr.length() > 0) { "test_vectors.json must contain at least one test entry." }
            return (0 until arr.length()).map { idx ->
                val obj = arr.getJSONObject(idx)
                val expectedPredRaw = obj.getString("expected_pred")
                val expectedPred = GuavaLeafClass.fromLabelStrict(expectedPredRaw)
                    ?: throw IllegalArgumentException("Unknown expected_pred '$expectedPredRaw' at index $idx.")
                val first5Arr = obj.optJSONArray("conv_map_mean_first5")
                val first5 = if (first5Arr != null) {
                    (0 until first5Arr.length()).map { first5Arr.getDouble(it) }
                } else {
                    emptyList()
                }
                SelfTestVectorEntry(
                    imageRelativePath = obj.getString("image"),
                    trueClass = obj.optString("true", expectedPredRaw),
                    expectedPred = expectedPred,
                    expectedConfidence = obj.getDouble("expected_confidence"),
                    expectedRejected = obj.getBoolean("expected_rejected"),
                    expectedConvMapMeanFirst5 = first5
                )
            }
        }
    }
}
