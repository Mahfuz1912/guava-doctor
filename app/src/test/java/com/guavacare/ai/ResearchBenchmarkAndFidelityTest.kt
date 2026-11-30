package com.guavacare.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToIndex
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import com.guavacare.ai.ai.classifier.LinearSVMClassifier
import com.guavacare.ai.ai.classifier.PairwiseSvmScore
import com.guavacare.ai.ai.classifier.StandardScaler
import com.guavacare.ai.ai.classifier.SvmMulticlassStrategy
import com.guavacare.ai.ai.explainability.ExplanationMethodType
import com.guavacare.ai.ai.inference.ModelValidator
import com.guavacare.ai.core.constants.ModelConstants
import com.guavacare.ai.core.utils.LeafImageStorage
import com.guavacare.ai.di.AppContainer
import com.guavacare.ai.domain.model.AppLanguage
import com.guavacare.ai.domain.model.GuavaLeafClass
import com.guavacare.ai.domain.model.ScanRecord
import com.guavacare.ai.domain.model.ThemeMode
import com.guavacare.ai.presentation.MainViewModel
import com.guavacare.ai.presentation.ScanFlowState
import com.guavacare.ai.presentation.screens.research.ResearchBenchmarkScreen
import com.guavacare.ai.presentation.theme.GuavaCareTheme
import com.guavacare.ai.research.BenchmarkRunSample
import com.guavacare.ai.research.ColdInitMetrics
import com.guavacare.ai.research.DeviceInfoCollector
import com.guavacare.ai.research.EquivalenceSampleResult
import com.guavacare.ai.research.LatencyStatsCalculator
import com.guavacare.ai.research.ResearchBenchmarkExporter
import com.guavacare.ai.research.ResearchBenchmarkRunner
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ResearchBenchmarkAndFidelityTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun latencyStatsCalculatorComputesExactMeanMedianStdDevAndQuantiles() {
        val values = (1..100).map { it.toDouble() }
        val summary = LatencyStatsCalculator.summarize(
            stageKey = "model_only_inference",
            stageLabel = "Model-only inference",
            valuesMs = values
        )
        assertEquals(100, summary.sampleCount)
        assertEquals(50.5, summary.meanMs, 1e-6)
        assertEquals(50.5, summary.medianMs, 1e-6)
        assertEquals(29.011491975882016, summary.stdDevMs, 1e-6)
        assertEquals(1.0, summary.minMs, 1e-6)
        assertEquals(100.0, summary.maxMs, 1e-6)
        assertEquals(90.1, summary.p90Ms, 1e-6)
        assertEquals(95.05, summary.p95Ms, 1e-6)
        assertEquals(99.01, summary.p99Ms, 1e-6)

        val single = LatencyStatsCalculator.summarize("cold_init", "Cold initialization", listOf(42.5))
        assertEquals(1, single.sampleCount)
        assertEquals(42.5, single.meanMs, 1e-6)
        assertEquals(0.0, single.stdDevMs, 1e-6)
        assertEquals(42.5, single.p99Ms, 1e-6)
    }

    @Test
    fun linearSvmComputePairwiseScoresReturnsTenFiniteOvoPairsMatchingBundledWeights() {
        val validator = ModelValidator(context)
        val scaler = StandardScaler.fromJson(
            meanJson = validator.readAssetText(ModelConstants.SCALER_MEAN_ASSET_PATH),
            scaleJson = validator.readAssetText(ModelConstants.SCALER_SCALE_ASSET_PATH)
        )
        val svm = LinearSVMClassifier.fromJson(
            labelsJson = validator.readAssetText(ModelConstants.CLASS_LABELS_ASSET_PATH),
            coefJson = validator.readAssetText(ModelConstants.SVM_COEF_ASSET_PATH),
            interceptJson = validator.readAssetText(ModelConstants.SVM_INTERCEPT_ASSET_PATH)
        )

        val syntheticRaw = FloatArray(ModelConstants.FEATURE_DIMENSION) { idx -> (idx % 17) * 0.05f }
        val scaled = scaler.transform(syntheticRaw)
        val pairwise = svm.computePairwiseScores(scaled)
        val pred = svm.predict(scaled)

        assertEquals(SvmMulticlassStrategy.OVO, svm.strategy)
        assertEquals(10, pairwise.size)
        assertTrue(pairwise.all { it.rawScore.isFinite() })
        assertTrue(pred.decisionScore.isFinite())
        assertEquals(5, pred.allScores.size)
    }

    @Test
    fun bundledParityAssetsArePackagedInMainAssets() {
        ResearchBenchmarkRunner.BUNDLED_PARITY_IMAGES.forEach { choice ->
            val assetPath = requireNotNull(choice.assetPath)
            val bytes = context.assets.open(assetPath).use { it.readBytes() }
            assertTrue("Expected non-empty parity asset $assetPath", bytes.size > 512)
        }
    }

    @Test
    fun exporterWritesAllFourRequiredResearchFilesWithoutHardcodedReferenceLatency() {
        val exporter = ResearchBenchmarkExporter(context)
        val deviceInfo = DeviceInfoCollector(context).collect()
        val coldInit = ColdInitMetrics(
            tfliteInterpreterInitMs = 31.25,
            scalerLoadMs = 1.15,
            svmLoadMs = 2.40,
            totalColdInitMs = 34.80
        )
        val samples = (1..5).map { idx ->
            BenchmarkRunSample(
                runIndex = idx,
                qualityAssessmentMs = 4.10 + idx * 0.1,
                preprocessingMs = 3.20 + idx * 0.1,
                featureExtractionMs = 24.50 + idx * 0.2,
                standardScalerMs = 0.08,
                linearSvmMs = 0.12,
                svmWeightedCamMs = 5.40,
                modelOnlyInferenceMs = 24.70 + idx * 0.2,
                completeAssessmentMs = 37.40 + idx * 0.4,
                predictedClass = GuavaLeafClass.ANTHRACNOSE,
                decisionScore = 4.21f,
                marginToRunnerUp = 1.15f,
                explainabilityMethod = ExplanationMethodType.SVM_WEIGHTED_FEATURE_MAP_CAM
            )
        }
        val summaries = listOf(
            LatencyStatsCalculator.summarize("cold_initialization", "Cold initialization", listOf(coldInit.totalColdInitMs)),
            LatencyStatsCalculator.summarize("image_quality_assessment", "Image quality assessment", samples.map { it.qualityAssessmentMs }),
            LatencyStatsCalculator.summarize("image_preprocessing", "Image preprocessing", samples.map { it.preprocessingMs }),
            LatencyStatsCalculator.summarize("mobilenetv2_feature_extraction", "MobileNetV2 feature extraction", samples.map { it.featureExtractionMs }),
            LatencyStatsCalculator.summarize("standard_scaler", "StandardScaler transformation", samples.map { it.standardScalerMs }),
            LatencyStatsCalculator.summarize("linear_svm_classification", "Linear SVM classification", samples.map { it.linearSvmMs }),
            LatencyStatsCalculator.summarize("svm_weighted_cam", "SVM-weighted CAM generation", samples.map { it.svmWeightedCamMs }),
            LatencyStatsCalculator.summarize("model_only_inference", "Model-only inference", samples.map { it.modelOnlyInferenceMs }),
            LatencyStatsCalculator.summarize("complete_assessment_processing", "Complete assessment processing", samples.map { it.completeAssessmentMs })
        )

        val artifacts = exporter.exportBenchmarkSession(
            sessionId = "test_session",
            startedAtIsoUtc = "2026-01-01T00:00:00Z",
            completedAtIsoUtc = "2026-01-01T00:00:05Z",
            inputLabel = "anthracnose_anthracnose_0003.jpg",
            inputWidth = 224,
            inputHeight = 224,
            inputSha256 = "abcdef123456",
            warmupRuns = 10,
            measuredRuns = 5,
            batchSize = 1,
            deviceInfo = deviceInfo,
            coldInit = coldInit,
            samples = samples,
            stageSummaries = summaries
        )

        assertEquals("android_benchmark_raw.csv", artifacts.rawCsvFile.name)
        assertEquals("android_benchmark_summary.md", artifacts.summaryMarkdownFile.name)
        assertEquals("android_device_information.json", artifacts.deviceInfoJsonFile.name)

        val csvLines = artifacts.rawCsvFile.readLines()
        assertEquals(6, csvLines.size) // header + 5 runs
        assertTrue(csvLines.first().contains("model_only_inference_ms"))

        val mdText = artifacts.summaryMarkdownFile.readText()
        assertFalse("Benchmark summary must never substitute hardcoded 14.94 ms", mdText.contains("14.94"))
        assertTrue(mdText.contains("P99 (ms)"))
        assertTrue(mdText.contains("Complete assessment processing"))
        assertTrue(mdText.contains("Network Disabled During Test"))

        val deviceJson = JSONObject(artifacts.deviceInfoJsonFile.readText())
        assertEquals(4, deviceJson.getJSONObject("runtime").getInt("thread_count"))
        assertTrue(deviceJson.getJSONObject("connectivity").has("network_disabled_during_test"))

        val eqSample = EquivalenceSampleResult(
            imageId = "anthracnose_anthracnose_0003",
            sourceName = "anthracnose_anthracnose_0003.jpg",
            sourceType = "bundled_parity_asset",
            expectedClass = GuavaLeafClass.ANTHRACNOSE,
            inputWidth = 224,
            inputHeight = 224,
            sha256 = "abcdef123456",
            predictedClass = GuavaLeafClass.ANTHRACNOSE,
            predictedIndex = 0,
            decisionScore = 4.21f,
            marginToRunnerUp = 1.15f,
            multiclassStrategy = SvmMulticlassStrategy.OVO,
            isLowMarginUncertain = false,
            qualityValid = true,
            qualityNonLeaf = false,
            qualityBlurVariance = 120.5,
            qualityMeanLuminance = 110.2,
            qualityFoliageRatio = 0.65f,
            featureVector = FloatArray(1280) { 0.25f },
            standardizedFeatures = FloatArray(1280) { -0.15f },
            pairwiseScores = listOf(
                PairwiseSvmScore(0, GuavaLeafClass.ANTHRACNOSE, GuavaLeafClass.HEALTHY, 1.5f)
            ),
            aggregatedClassScores = mapOf(GuavaLeafClass.ANTHRACNOSE to 4.21f),
            inferenceOnlyMs = 25.0
        )
        val (eqFile, _) = exporter.exportPredictionEquivalence(
            generatedAtIsoUtc = "2026-01-01T00:00:06Z",
            deviceInfo = deviceInfo,
            samples = listOf(eqSample)
        )
        assertEquals("android_prediction_equivalence.json", eqFile.name)
        val eqJson = JSONObject(eqFile.readText())
        val firstSampleJson = eqJson.getJSONArray("samples").getJSONObject(0)
        assertEquals(1280, firstSampleJson.getJSONArray("feature_vector").length())
        assertEquals(1280, firstSampleJson.getJSONArray("standardized_features").length())
        assertEquals(1, firstSampleJson.getJSONArray("pairwise_svm_scores").length())
        assertEquals("Anthracnose", firstSampleJson.getString("predicted_class"))
    }

    @Test
    fun leafImageStoragePersistsLoadsAndCleansUpExplainabilityHeatmaps() = runTest {
        val storage = LeafImageStorage(context)
        val scanFile = storage.createTempCaptureFile()
        val scanBmp = createBitmap(224, 224, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        FileOutputStream(scanFile).use { scanBmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }

        val heatmap = createBitmap(224, 224, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val savedPath = storage.saveExplainabilityHeatmap(scanFile.absolutePath, heatmap)
        assertNotNull(savedPath)

        val reloaded = storage.loadExplainabilityHeatmap(scanFile.absolutePath)
        assertNotNull(reloaded)
        assertEquals(224, reloaded!!.width)
        assertEquals(224, reloaded.height)

        storage.deleteImageSafely(scanFile.absolutePath)
        assertNull("Companion heatmap should be deleted alongside scan image", storage.loadExplainabilityHeatmap(scanFile.absolutePath))
    }

    @Test
    fun reopenSavedScanRestoresPersistedCamOrLabelsFallbackHonestly() = runTest {
        val container = AppContainer(context)
        val viewModel = MainViewModel(container)
        val storage = container.imageStorage

        // Case 1: Persisted genuine SVM-Weighted CAM heatmap PNG exists
        val scanFileWithCam = storage.createTempCaptureFile()
        val leafBmp = createBitmap(224, 224, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(45, 130, 50)) }
        FileOutputStream(scanFileWithCam).use { leafBmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        val camBmp = createBitmap(224, 224, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.argb(180, 220, 40, 30)) }
        storage.saveExplainabilityHeatmap(scanFileWithCam.absolutePath, camBmp)

        val recordWithCam = ScanRecord(
            id = 101L,
            imagePath = scanFileWithCam.absolutePath,
            predictedClass = GuavaLeafClass.ANTHRACNOSE,
            decisionScore = 4.18f,
            calibratedConfidence = null,
            marginToRunnerUp = 0.92f,
            allScoresJson = """{"anthracnose":4.18,"healthy":3.26}""",
            explanationMethod = ExplanationMethodType.SVM_WEIGHTED_FEATURE_MAP_CAM.name,
            inferenceTimeMs = 28L,
            isMockResult = false
        )

        var readyCount = 0
        viewModel.reopenSavedScan(recordWithCam) { readyCount++ }
        waitUntil { viewModel.scanFlowState.value is ScanFlowState.Ready && readyCount == 1 }
        val stateWithCam = viewModel.scanFlowState.value as ScanFlowState.Ready
        assertEquals(
            ExplanationMethodType.SVM_WEIGHTED_FEATURE_MAP_CAM,
            stateWithCam.prediction.explainability.method
        )

        // Case 2: No persisted heatmap PNG & no native LiteRT on JVM -> MUST label honestly as SAVED_HEURISTIC_CONTRAST_FALLBACK
        val scanFileNoCam = storage.createTempCaptureFile()
        FileOutputStream(scanFileNoCam).use { leafBmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }

        val recordWithoutCam = recordWithCam.copy(
            id = 102L,
            imagePath = scanFileNoCam.absolutePath
        )

        viewModel.reopenSavedScan(recordWithoutCam) { readyCount++ }
        waitUntil { readyCount == 2 }
        val stateWithoutCam = viewModel.scanFlowState.value as ScanFlowState.Ready
        assertEquals(
            "Saved scan without persisted CAM or native regeneration must NEVER masquerade as SVM_WEIGHTED_FEATURE_MAP_CAM",
            ExplanationMethodType.SAVED_HEURISTIC_CONTRAST_FALLBACK,
            stateWithoutCam.prediction.explainability.method
        )

        storage.deleteAllScanImages()
        container.release()
    }

    @Test
    fun researchBenchmarkScreenRendersControlsCleanly() {
        composeRule.setContent {
            GuavaCareTheme(
                themeMode = ThemeMode.LIGHT,
                language = AppLanguage.ENGLISH
            ) {
                ResearchBenchmarkScreen(onBack = {})
            }
        }
        composeRule.onNodeWithTag("benchmark_back_button").assertIsDisplayed()
        composeRule.onNodeWithTag("benchmark_refresh_device_button").assertIsDisplayed()
        composeRule.onNodeWithTag("benchmark_lazy_column").performScrollToIndex(2)
        composeRule.onNodeWithTag("run_latency_benchmark_button").assertIsDisplayed()
        composeRule.onNodeWithTag("benchmark_lazy_column").performScrollToIndex(3)
        composeRule.onNodeWithTag("run_bundled_equivalence_button").assertIsDisplayed()
        composeRule.onNodeWithTag("benchmark_lazy_column").performScrollToIndex(4)
        composeRule.onNodeWithTag("share_all_exports_button").assertIsDisplayed()
    }

    private fun waitUntil(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            Thread.sleep(20)
        }
        assertTrue("Condition did not become true within ${timeoutMs}ms", condition())
    }
}
