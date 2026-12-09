package com.guavacare.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.core.graphics.createBitmap
import androidx.test.core.app.ApplicationProvider
import com.guavacare.ai.ai.classifier.LinearSVMClassifier
import com.guavacare.ai.ai.classifier.PairwiseSvmScore
import com.guavacare.ai.ai.classifier.SvmMulticlassStrategy
import com.guavacare.ai.ai.explainability.ExplanationMethodType
import com.guavacare.ai.ai.featureextractor.InterpreterBackend
import com.guavacare.ai.ai.featureextractor.TFLiteFeatureExtractor
import com.guavacare.ai.ai.featureextractor.TensorDescriptor
import com.guavacare.ai.ai.inference.ModelValidator
import com.guavacare.ai.core.constants.ModelConstants
import org.tensorflow.lite.DataType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import com.guavacare.ai.core.utils.LeafImageStorage
import com.guavacare.ai.di.AppContainer
import com.guavacare.ai.domain.model.AppLanguage
import com.guavacare.ai.domain.model.GuavaLeafClass
import com.guavacare.ai.domain.model.ScanRecord
import com.guavacare.ai.domain.model.ThemeMode
import com.guavacare.ai.presentation.MainViewModel
import com.guavacare.ai.presentation.ScanFlowState
import com.guavacare.ai.presentation.screens.research.ResearchBenchmarkScreen
import com.guavacare.ai.presentation.screens.research.ResearchBenchmarkViewModel
import com.guavacare.ai.presentation.theme.GuavaCareTheme
import com.guavacare.ai.research.BenchmarkProgress
import com.guavacare.ai.research.BenchmarkRunSample
import com.guavacare.ai.research.BenchmarkSessionResult
import com.guavacare.ai.research.ColdInitMetrics
import com.guavacare.ai.research.DeviceInfoCollector
import com.guavacare.ai.research.EquivalenceSampleResult
import com.guavacare.ai.research.LatencyStatsCalculator
import com.guavacare.ai.research.PredictionEquivalenceReport
import com.guavacare.ai.research.ResearchBenchmarkExporter
import com.guavacare.ai.research.ResearchBenchmarkRunner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.After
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
import java.io.File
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
        clearExportDir()
    }

    @After
    fun tearDown() {
        clearExportDir()
    }

    private fun clearExportDir() {
        val dir = File(context.cacheDir, ResearchBenchmarkExporter.EXPORT_SUBDIR)
        dir.listFiles()?.forEach { it.delete() }
    }

    private fun buildSynthetic100RunSamples(count: Int = 100): List<BenchmarkRunSample> =
        (1..count).map { idx ->
            val q = 3.5 + (idx % 5) * 0.1
            val pre = 2.8 + (idx % 4) * 0.1
            val feat = 22.0 + (idx % 10) * 0.25
            val scaler = 0.08
            val svm = 0.11
            val cam = 4.9 + (idx % 3) * 0.1
            val modelOnly = feat + scaler + svm
            val complete = q + pre + modelOnly + cam
            BenchmarkRunSample(
                runIndex = idx,
                qualityAssessmentMs = q,
                preprocessingMs = pre,
                featureExtractionMs = feat,
                standardScalerMs = scaler,
                linearSvmMs = svm,
                svmWeightedCamMs = cam,
                modelOnlyInferenceMs = modelOnly,
                completeAssessmentMs = complete,
                predictedClass = GuavaLeafClass.ANTHRACNOSE,
                decisionScore = 4.21f,
                marginToRunnerUp = 1.15f,
                explainabilityMethod = ExplanationMethodType.SVM_WEIGHTED_FEATURE_MAP_CAM
            )
        }

    private fun buildSyntheticTenPairwiseScores(): List<PairwiseSvmScore> {
        val classes = listOf(
            GuavaLeafClass.ANTHRACNOSE,
            GuavaLeafClass.HEALTHY,
            GuavaLeafClass.NUTRIENT_STRESS,
            GuavaLeafClass.PEST_DAMAGE,
            GuavaLeafClass.SOOTY_MOLD
        )
        val pairs = mutableListOf<PairwiseSvmScore>()
        var idx = 0
        for (i in classes.indices) {
            for (j in i + 1 until classes.size) {
                pairs += PairwiseSvmScore(
                    pairIndex = idx,
                    classA = classes[i],
                    classB = classes[j],
                    rawScore = 0.75f + idx * 0.1f
                )
                idx++
            }
        }
        return pairs
    }

    private fun buildSyntheticEquivalenceSample(name: String = "anthracnose_anthracnose_0003.jpg") =
        EquivalenceSampleResult(
            imageId = name.substringBeforeLast('.'),
            sourceName = name,
            sourceType = "bundled_parity_asset",
            expectedClass = GuavaLeafClass.ANTHRACNOSE,
            inputWidth = 224,
            inputHeight = 224,
            sha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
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
            pairwiseScores = buildSyntheticTenPairwiseScores(),
            aggregatedClassScores = mapOf(
                GuavaLeafClass.ANTHRACNOSE to 4.21f,
                GuavaLeafClass.HEALTHY to 3.06f,
                GuavaLeafClass.NUTRIENT_STRESS to 2.11f,
                GuavaLeafClass.PEST_DAMAGE to 1.04f,
                GuavaLeafClass.SOOTY_MOLD to 0.22f
            ),
            inferenceOnlyMs = 25.0
        )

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
        val svm = LinearSVMClassifier.fromJson(
            weightsJson = validator.readAssetText(ModelConstants.SVM_OVO_WEIGHTS_ASSET_PATH),
            labelsJson = validator.readAssetText(ModelConstants.LABELS_ASSET_PATH),
            enforceProductionContract = true
        )

        val syntheticRaw = FloatArray(ModelConstants.FEATURE_DIMENSION) { idx -> (idx % 17) * 0.05f }
        val pairwise = svm.computePairwiseScores(syntheticRaw)
        val pred = svm.predict(syntheticRaw)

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
        val samples = buildSynthetic100RunSamples(100)
        val summaries = ResearchBenchmarkExporter.buildStageSummaries(coldInit, samples)

        val artifacts = exporter.exportBenchmarkSession(
            sessionId = "test_session",
            startedAtIsoUtc = "2026-01-01T00:00:00Z",
            completedAtIsoUtc = "2026-01-01T00:00:05Z",
            inputLabel = "anthracnose_anthracnose_0003.jpg",
            inputWidth = 224,
            inputHeight = 224,
            inputSha256 = "abcdef123456",
            warmupRuns = 10,
            measuredRuns = 100,
            batchSize = 1,
            deviceInfo = deviceInfo,
            coldInit = coldInit,
            samples = samples,
            stageSummaries = summaries
        )

        assertEquals("android_benchmark_raw.csv", artifacts.rawCsvFile.name)
        assertEquals("android_benchmark_summary.md", artifacts.summaryMarkdownFile.name)
        assertEquals("android_device_information.json", artifacts.deviceInfoJsonFile.name)

        val verification = exporter.verifyRawCsv(artifacts.rawCsvFile, expectedRuns = 100)
        assertTrue("Expected valid 100-row CSV: ${verification.errorDetail}", verification.isValid)
        assertEquals(100, verification.verifiedRowCount)

        val mdText = artifacts.summaryMarkdownFile.readText()
        assertFalse("Benchmark summary must never substitute hardcoded 14.94 ms", mdText.contains("14.94"))
        assertTrue(mdText.contains("P99 (ms)"))
        assertTrue(mdText.contains("Complete assessment processing"))
        assertTrue(mdText.contains("Network Disabled During Test"))

        val deviceJson = JSONObject(artifacts.deviceInfoJsonFile.readText())
        assertEquals(4, deviceJson.getJSONObject("runtime").getInt("thread_count"))
        assertTrue(deviceJson.getJSONObject("connectivity").has("network_disabled_during_test"))

        val (eqFile, _) = exporter.exportPredictionEquivalence(
            generatedAtIsoUtc = "2026-01-01T00:00:06Z",
            deviceInfo = deviceInfo,
            samples = listOf(buildSyntheticEquivalenceSample())
        )
        assertEquals("android_prediction_equivalence.json", eqFile.name)
        assertTrue(exporter.verifyEquivalenceJson(eqFile, expectedSampleCount = 1))
        val eqJson = JSONObject(eqFile.readText())
        val firstSampleJson = eqJson.getJSONArray("samples").getJSONObject(0)
        assertEquals(1280, firstSampleJson.getJSONArray("feature_vector").length())
        assertEquals(1280, firstSampleJson.getJSONArray("standardized_features").length())
        assertEquals(10, firstSampleJson.getJSONArray("pairwise_svm_scores").length())
        assertEquals("Anthracnose", firstSampleJson.getString("predicted_class"))
    }

    @Test
    fun verifyRawCsvRejectsIncompleteAndMalformedExports() {
        val exporter = ResearchBenchmarkExporter(context)
        val deviceInfo = DeviceInfoCollector(context).collect()
        val coldInit = ColdInitMetrics(30.0, 1.0, 2.0, 33.0)
        val only99 = buildSynthetic100RunSamples(99)
        val artifacts = exporter.exportBenchmarkSession(
            sessionId = "incomplete_session",
            startedAtIsoUtc = "2026-01-01T00:00:00Z",
            completedAtIsoUtc = "2026-01-01T00:00:05Z",
            inputLabel = "anthracnose_anthracnose_0003.jpg",
            inputWidth = 224,
            inputHeight = 224,
            inputSha256 = "abcdef",
            warmupRuns = 10,
            measuredRuns = 99,
            batchSize = 1,
            deviceInfo = deviceInfo,
            coldInit = coldInit,
            samples = only99,
            stageSummaries = ResearchBenchmarkExporter.buildStageSummaries(coldInit, only99)
        )
        val incompleteCheck = exporter.verifyRawCsv(artifacts.rawCsvFile, expectedRuns = 100)
        assertFalse(incompleteCheck.isValid)
        assertEquals(99, incompleteCheck.verifiedRowCount)

        artifacts.rawCsvFile.writeText("run_index,complete_assessment_ms\n1,NaN\n")
        val malformedCheck = exporter.verifyRawCsv(artifacts.rawCsvFile, expectedRuns = 1)
        assertFalse(malformedCheck.isValid)
    }

    @Test
    fun benchmarkCompletionTransitionFrom0To100PercentRendersResultsWithoutCrash() {
        val exporter = ResearchBenchmarkExporter(context)
        val runner = ResearchBenchmarkRunner(context = context, exporter = exporter)
        val deviceInfo = DeviceInfoCollector(context).collect()
        val coldInit = ColdInitMetrics(32.10, 1.05, 2.25, 35.40)
        val samples = buildSynthetic100RunSamples(100)
        val summaries = ResearchBenchmarkExporter.buildStageSummaries(coldInit, samples)

        val viewModel = ResearchBenchmarkViewModel(
            runner = runner,
            exporter = exporter,
            latencyExecutor = { choice, _, onProgress, onDiagnostic ->
                withContext(Dispatchers.Default) {
                    onProgress(BenchmarkProgress("Warm-up run 10 / 10", 11, 113))
                    delay(15)
                    onProgress(BenchmarkProgress("Measured run 100 / 100", 111, 113))
                    delay(15)
                    onProgress(BenchmarkProgress("Verifying exported CSV (100 rows)...", 113, 113))
                    onDiagnostic("Verified 100/100 rows")
                    val exported = exporter.exportBenchmarkSession(
                        sessionId = "regression_bench_100",
                        startedAtIsoUtc = "2026-01-01T00:00:00Z",
                        completedAtIsoUtc = "2026-01-01T00:00:10Z",
                        inputLabel = choice.displayName,
                        inputWidth = 224,
                        inputHeight = 224,
                        inputSha256 = "sha_test_100",
                        warmupRuns = 10,
                        measuredRuns = 100,
                        batchSize = 1,
                        deviceInfo = deviceInfo,
                        coldInit = coldInit,
                        samples = samples,
                        stageSummaries = summaries
                    )
                    BenchmarkSessionResult(
                        sessionId = "regression_bench_100",
                        startedAtIsoUtc = "2026-01-01T00:00:00Z",
                        completedAtIsoUtc = "2026-01-01T00:00:10Z",
                        inputLabel = choice.displayName,
                        inputWidth = 224,
                        inputHeight = 224,
                        inputSha256 = "sha_test_100",
                        warmupRuns = 10,
                        measuredRuns = 100,
                        batchSize = 1,
                        deviceInfo = deviceInfo,
                        coldInit = coldInit,
                        samples = samples,
                        stageSummaries = summaries,
                        exportedFiles = exported,
                        csvVerifiedRows = 100,
                        isRestoredFromDisk = false
                    )
                }
            }
        )

        composeRule.setContent {
            GuavaCareTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                ResearchBenchmarkScreen(onBack = {}, benchmarkViewModel = viewModel)
            }
        }

        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("run_latency_benchmark_button"))
        composeRule.onNodeWithTag("run_latency_benchmark_button").performClick()

        waitUntil {
            val s = viewModel.uiState.value
            !s.isRunning && s.latencyDisplayModel != null
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("benchmark_completion_banner"))
        composeRule.onNodeWithTag("benchmark_completion_banner").assertIsDisplayed()

        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("latency_summary_results_card"))
        composeRule.onNodeWithTag("latency_summary_results_card").assertIsDisplayed()
        composeRule.onNodeWithTag("latency_stage_row_cold_initialization").assertIsDisplayed()
        composeRule.onNodeWithTag("latency_stage_row_complete_assessment_processing").assertExists()
        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("share_all_exports_button"))
        composeRule.onNodeWithTag("share_all_exports_button").assertIsDisplayed()
        assertEquals(9, viewModel.uiState.value.latencyDisplayModel?.rows?.size)
        assertEquals(3, viewModel.uiState.value.existingExports.size)
    }

    @Test
    fun predictionEquivalenceCompletionTransitionFrom0To100PercentRendersWithoutCrash() {
        val exporter = ResearchBenchmarkExporter(context)
        val runner = ResearchBenchmarkRunner(context = context, exporter = exporter)
        val deviceInfo = DeviceInfoCollector(context).collect()
        val eqSamples = listOf(
            buildSyntheticEquivalenceSample("anthracnose_anthracnose_0003.jpg"),
            buildSyntheticEquivalenceSample("healthy_healthy_0003.jpg")
        )

        val viewModel = ResearchBenchmarkViewModel(
            runner = runner,
            exporter = exporter,
            equivalenceExecutor = { _, _, diagnosticSpatial, onProgress, onDiagnostic ->
                withContext(Dispatchers.Default) {
                    onProgress(BenchmarkProgress("Evaluating image 2/2", 2, 4))
                    delay(15)
                    onProgress(BenchmarkProgress("Verifying equivalence JSON...", 4, 4))
                    onDiagnostic("Verified 2 samples")
                    val (eqFile, devFile) = exporter.exportPredictionEquivalence(
                        generatedAtIsoUtc = "2026-01-01T00:00:12Z",
                        deviceInfo = deviceInfo,
                        samples = eqSamples,
                        diagnosticIncludeSpatialMap = diagnosticSpatial
                    )
                    PredictionEquivalenceReport(
                        generatedAtIsoUtc = "2026-01-01T00:00:12Z",
                        deviceInfo = deviceInfo,
                        samples = eqSamples,
                        exportedEquivalenceFile = eqFile,
                        exportedDeviceInfoFile = devFile,
                        diagnosticIncludeSpatialMap = diagnosticSpatial
                    )
                }
            }
        )

        composeRule.setContent {
            GuavaCareTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                ResearchBenchmarkScreen(onBack = {}, benchmarkViewModel = viewModel)
            }
        }

        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("run_bundled_equivalence_button"))
        composeRule.onNodeWithTag("run_bundled_equivalence_button").performClick()

        waitUntil {
            val s = viewModel.uiState.value
            !s.isRunning && s.equivalenceDisplayModel != null
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("benchmark_completion_banner"))
        composeRule.onNodeWithTag("benchmark_completion_banner").assertIsDisplayed()

        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("equivalence_results_card"))
        composeRule.onNodeWithTag("equivalence_results_card").assertIsDisplayed()
        assertEquals(2, viewModel.uiState.value.equivalenceDisplayModel?.sampleCount)
    }

    @Test
    fun previouslyExportedBenchmarkAndEquivalenceResultsRestoreAfterRestart() {
        val exporter = ResearchBenchmarkExporter(context)
        val deviceInfo = DeviceInfoCollector(context).collect()
        val coldInit = ColdInitMetrics(29.50, 1.10, 2.40, 33.00)
        val samples = buildSynthetic100RunSamples(100)
        val summaries = ResearchBenchmarkExporter.buildStageSummaries(coldInit, samples)

        exporter.exportBenchmarkSession(
            sessionId = "persisted_redmi_run",
            startedAtIsoUtc = "2026-01-01T01:00:00Z",
            completedAtIsoUtc = "2026-01-01T01:00:25Z",
            inputLabel = "anthracnose_anthracnose_0003.jpg",
            inputWidth = 224,
            inputHeight = 224,
            inputSha256 = "abc123",
            warmupRuns = 10,
            measuredRuns = 100,
            batchSize = 1,
            deviceInfo = deviceInfo,
            coldInit = coldInit,
            samples = samples,
            stageSummaries = summaries
        )
        exporter.exportPredictionEquivalence(
            generatedAtIsoUtc = "2026-01-01T01:01:00Z",
            deviceInfo = deviceInfo,
            samples = listOf(buildSyntheticEquivalenceSample())
        )

        // Simulate app restart with a fresh ViewModel reading only from disk
        val restoredVm = ResearchBenchmarkViewModel(
            runner = ResearchBenchmarkRunner(context = context, exporter = exporter),
            exporter = exporter
        )
        waitUntil {
            val s = restoredVm.uiState.value
            s.latencyDisplayModel != null && s.equivalenceDisplayModel != null
        }

        val state = restoredVm.uiState.value
        assertEquals(4, state.existingExports.size)
        val restoredLatency = requireNotNull(state.latencyDisplayModel)
        val restoredEquivalence = requireNotNull(state.equivalenceDisplayModel)
        assertTrue(restoredLatency.isRestoredFromDisk)
        assertEquals(100, restoredLatency.verifiedCsvRows)
        assertEquals(9, restoredLatency.rows.size)
        assertTrue(restoredEquivalence.isRestoredFromDisk)
        assertEquals(1, restoredEquivalence.sampleCount)

        composeRule.setContent {
            GuavaCareTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                ResearchBenchmarkScreen(onBack = {}, benchmarkViewModel = restoredVm)
            }
        }
        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("latency_summary_results_card"))
        composeRule.onNodeWithTag("latency_summary_results_card").assertIsDisplayed()
        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("equivalence_results_card"))
        composeRule.onNodeWithTag("equivalence_results_card").assertIsDisplayed()
    }

    @Test
    fun renderingErrorPreservesExportedFilesAndShowsNonFatalWarning() {
        val exporter = ResearchBenchmarkExporter(context)
        val runner = ResearchBenchmarkRunner(context = context, exporter = exporter)
        val deviceInfo = DeviceInfoCollector(context).collect()
        val coldInit = ColdInitMetrics(25.0, 1.0, 2.0, 28.0)
        val samples = buildSynthetic100RunSamples(100)
        val validSummaries = ResearchBenchmarkExporter.buildStageSummaries(coldInit, samples)

        val viewModel = ResearchBenchmarkViewModel(
            runner = runner,
            exporter = exporter,
            latencyExecutor = { choice, _, _, _ ->
                val exported = exporter.exportBenchmarkSession(
                    sessionId = "render_guard_test",
                    startedAtIsoUtc = "2026-01-01T00:00:00Z",
                    completedAtIsoUtc = "2026-01-01T00:00:05Z",
                    inputLabel = choice.displayName,
                    inputWidth = 224,
                    inputHeight = 224,
                    inputSha256 = "sha",
                    warmupRuns = 10,
                    measuredRuns = 100,
                    batchSize = 1,
                    deviceInfo = deviceInfo,
                    coldInit = coldInit,
                    samples = samples,
                    stageSummaries = validSummaries
                )
                // Deliberately pass empty stageSummaries to trigger display-model build error after export
                BenchmarkSessionResult(
                    sessionId = "render_guard_test",
                    startedAtIsoUtc = "2026-01-01T00:00:00Z",
                    completedAtIsoUtc = "2026-01-01T00:00:05Z",
                    inputLabel = choice.displayName,
                    inputWidth = 224,
                    inputHeight = 224,
                    inputSha256 = "sha",
                    warmupRuns = 10,
                    measuredRuns = 100,
                    batchSize = 1,
                    deviceInfo = deviceInfo,
                    coldInit = coldInit,
                    samples = samples,
                    stageSummaries = emptyList(),
                    exportedFiles = exported,
                    csvVerifiedRows = 100
                )
            }
        )

        composeRule.setContent {
            GuavaCareTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                ResearchBenchmarkScreen(onBack = {}, benchmarkViewModel = viewModel)
            }
        }
        viewModel.startLatencyBenchmark()
        waitUntil { !viewModel.uiState.value.isRunning && viewModel.uiState.value.renderingWarningMessage != null }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("benchmark_rendering_warning"))
        composeRule.onNodeWithTag("benchmark_rendering_warning").assertIsDisplayed()
        assertEquals(3, viewModel.uiState.value.existingExports.size)
        assertTrue(exporter.verifyRawCsv(expectedRuns = 100).isValid)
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
        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("run_model_selftest_button"))
        composeRule.onNodeWithTag("run_model_selftest_button").assertIsDisplayed()
        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("run_latency_benchmark_button"))
        composeRule.onNodeWithTag("run_latency_benchmark_button").assertIsDisplayed()
        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("run_bundled_equivalence_button"))
        composeRule.onNodeWithTag("run_bundled_equivalence_button").assertIsDisplayed()
        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("share_all_exports_button"))
        composeRule.onNodeWithTag("share_all_exports_button").assertIsDisplayed()
    }

    @Test
    fun dualOutputTfliteExtractorWithIncludeSpatialMapFalseUsesPooledOutputIndex() {
        val inputBuffer = ByteBuffer.allocateDirect(1 * 224 * 224 * 3 * 4).order(ByteOrder.nativeOrder())

        fun buildStrictFakeBackend(
            outputDescriptors: List<TensorDescriptor>,
            emitNaN: Boolean = false
        ): Pair<InterpreterBackend, MutableList<Set<Int>>> {
            val recordedOutputKeySets = mutableListOf<Set<Int>>()
            val backend = object : InterpreterBackend {
                override val outputTensorCount: Int = outputDescriptors.size
                override fun getInputTensorDescriptor(index: Int): TensorDescriptor {
                    require(index == 0)
                    return TensorDescriptor(intArrayOf(1, 224, 224, 3), DataType.FLOAT32)
                }
                override fun getOutputTensorDescriptor(index: Int): TensorDescriptor = outputDescriptors[index]
                override fun runForMultipleInputsOutputs(inputs: Array<Any>, outputs: MutableMap<Int, Any>) {
                    require(inputs.size == 1 && outputs.isNotEmpty())
                    recordedOutputKeySets += outputs.keys.toSet()
                    for ((outIdx, target) in outputs) {
                        val expectedShape = outputDescriptors[outIdx].shape
                        when (expectedShape.size) {
                            2 -> {
                                @Suppress("UNCHECKED_CAST")
                                val arr = target as? Array<FloatArray>
                                    ?: throw IllegalArgumentException(
                                        "Cannot copy tensor index $outIdx shape ${expectedShape.contentToString()} into ${target.javaClass}"
                                    )
                                require(arr.size == expectedShape[0] && arr[0].size == expectedShape[1]) {
                                    "Shape mismatch at output index $outIdx: expected ${expectedShape.contentToString()}"
                                }
                                for (c in 0 until expectedShape[1]) {
                                    arr[0][c] = if (emitNaN && c == 17) Float.NaN else (c + 1) * 0.001f
                                }
                            }
                            4 -> {
                                @Suppress("UNCHECKED_CAST")
                                val arr = target as? Array<Array<Array<FloatArray>>>
                                    ?: throw IllegalArgumentException(
                                        "Cannot copy tensor index $outIdx shape ${expectedShape.contentToString()} into ${target.javaClass}"
                                    )
                                require(
                                    arr.size == expectedShape[0] &&
                                        arr[0].size == expectedShape[1] &&
                                        arr[0][0].size == expectedShape[2] &&
                                        arr[0][0][0].size == expectedShape[3]
                                ) {
                                    "Shape mismatch at output index $outIdx: expected ${expectedShape.contentToString()}"
                                }
                                arr[0][0][0][0] = 0.42f
                            }
                        }
                    }
                }
                override fun close() = Unit
            }
            return backend to recordedOutputKeySets
        }

        // Case 1: Exact bundled FP16 MobileNetV2 dual-output layout:
        //   output 0 = spatial [1, 7, 7, 1280], output 1 = pooled [1, 1280]
        val (dualSpatialFirstBackend, dualSpatialFirstCalls) = buildStrictFakeBackend(
            listOf(
                TensorDescriptor(intArrayOf(1, 7, 7, 1280), DataType.FLOAT32),
                TensorDescriptor(intArrayOf(1, 1280), DataType.FLOAT32)
            )
        )
        TFLiteFeatureExtractor(context = null, backendFactory = { dualSpatialFirstBackend }).use { extractor ->
            val meta = extractor.ensureInitialized()
            assertEquals(1, meta.pooledOutputIndex)
            assertEquals(0, meta.spatialOutputIndex)

            // Feature-only call (Test 2 Prediction Equivalence) must map ONLY output index 1
            val pooledOnly = extractor.extractFeatures(inputBuffer, includeSpatialMap = false)
            assertNull(pooledOnly.spatialFeatureMap)
            assertEquals(1280, pooledOnly.featureVector.size)
            assertEquals(0.001f, pooledOnly.featureVector[0], 1e-6f)
            assertEquals(1.280f, pooledOnly.featureVector[1279], 1e-6f)
            assertEquals(setOf(1), dualSpatialFirstCalls[0])

            // Dual-output call (Test 1 Latency Benchmark & Diagnostic mode) must map indices 0 and 1
            val withSpatial = extractor.extractFeatures(inputBuffer, includeSpatialMap = true)
            val spatialMap = requireNotNull(withSpatial.spatialFeatureMap)
            assertEquals(7, spatialMap.size)
            assertEquals(0.42f, spatialMap[0][0][0], 1e-6f)
            assertEquals(setOf(0, 1), dualSpatialFirstCalls[1])
            assertTrue(pooledOnly.featureVector.contentEquals(withSpatial.featureVector))
        }

        // Case 2: Swapped dual-output layout (output 0 = pooled [1, 1280], output 1 = spatial [1, 7, 7, 1280])
        val (dualPooledFirstBackend, dualPooledFirstCalls) = buildStrictFakeBackend(
            listOf(
                TensorDescriptor(intArrayOf(1, 1280), DataType.FLOAT32),
                TensorDescriptor(intArrayOf(1, 7, 7, 1280), DataType.FLOAT32)
            )
        )
        TFLiteFeatureExtractor(context = null, backendFactory = { dualPooledFirstBackend }).use { extractor ->
            val meta = extractor.ensureInitialized()
            assertEquals(0, meta.pooledOutputIndex)
            assertEquals(1, meta.spatialOutputIndex)
            val pooledOnly = extractor.extractFeatures(inputBuffer, includeSpatialMap = false)
            assertNull(pooledOnly.spatialFeatureMap)
            assertEquals(1280, pooledOnly.featureVector.size)
            assertEquals(setOf(0), dualPooledFirstCalls[0])
        }

        // Case 3: Single-output model (output 0 = pooled [1, 1280] only)
        val (singleOutputBackend, singleOutputCalls) = buildStrictFakeBackend(
            listOf(TensorDescriptor(intArrayOf(1, 1280), DataType.FLOAT32))
        )
        TFLiteFeatureExtractor(context = null, backendFactory = { singleOutputBackend }).use { extractor ->
            val meta = extractor.ensureInitialized()
            assertEquals(0, meta.pooledOutputIndex)
            assertEquals(-1, meta.spatialOutputIndex)
            val resFalse = extractor.extractFeatures(inputBuffer, includeSpatialMap = false)
            val resTrue = extractor.extractFeatures(inputBuffer, includeSpatialMap = true)
            assertNull(resFalse.spatialFeatureMap)
            assertNull(resTrue.spatialFeatureMap)
            assertEquals(1280, resFalse.featureVector.size)
            assertEquals(setOf(0), singleOutputCalls[0])
            assertEquals(setOf(0), singleOutputCalls[1])
        }

        // Case 4: Non-finite feature vector values are explicitly rejected
        val (nanBackend, _) = buildStrictFakeBackend(
            listOf(
                TensorDescriptor(intArrayOf(1, 7, 7, 1280), DataType.FLOAT32),
                TensorDescriptor(intArrayOf(1, 1280), DataType.FLOAT32)
            ),
            emitNaN = true
        )
        TFLiteFeatureExtractor(context = null, backendFactory = { nanBackend }).use { extractor ->
            var threw = false
            try {
                extractor.extractFeatures(inputBuffer, includeSpatialMap = false)
            } catch (e: IllegalStateException) {
                threw = e.message?.contains("Non-finite") == true
            }
            assertTrue("Expected non-finite feature value guard to throw IllegalStateException", threw)
        }
    }

    @Test
    fun predictionEquivalencePreservesExistingLatencyBenchmarkFilesWithoutOverwriting() {
        val exporter = ResearchBenchmarkExporter(context)
        val test1DeviceInfo = DeviceInfoCollector(context).collect().copy(
            capturedAtIsoUtc = "2026-01-01T00:00:01Z",
            availableRamBytes = 1_234_567_890L
        )
        val coldInit = ColdInitMetrics(30.0, 1.0, 2.0, 33.0)
        val samples = buildSynthetic100RunSamples(100)
        val artifacts = exporter.exportBenchmarkSession(
            sessionId = "redmi_test1_preserved",
            startedAtIsoUtc = "2026-01-01T00:00:00Z",
            completedAtIsoUtc = "2026-01-01T00:00:10Z",
            inputLabel = "anthracnose_anthracnose_0003.jpg",
            inputWidth = 224,
            inputHeight = 224,
            inputSha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            warmupRuns = 10,
            measuredRuns = 100,
            batchSize = 1,
            deviceInfo = test1DeviceInfo,
            coldInit = coldInit,
            samples = samples,
            stageSummaries = ResearchBenchmarkExporter.buildStageSummaries(coldInit, samples)
        )

        val originalCsv = artifacts.rawCsvFile.readText()
        val originalMd = artifacts.summaryMarkdownFile.readText()
        val originalDeviceJson = artifacts.deviceInfoJsonFile.readText()

        // Run Test 2 with different device timestamp/RAM — must NOT overwrite Test 1's 3 files!
        val test2DeviceInfo = test1DeviceInfo.copy(
            capturedAtIsoUtc = "2026-01-02T12:34:56Z",
            availableRamBytes = 987_654_321L
        )
        val fiveBundledSamples = ResearchBenchmarkRunner.BUNDLED_PARITY_IMAGES.map { choice ->
            buildSyntheticEquivalenceSample(choice.displayName)
        }
        val (eqFile, _) = exporter.exportPredictionEquivalence(
            generatedAtIsoUtc = "2026-01-02T12:34:56Z",
            deviceInfo = test2DeviceInfo,
            samples = fiveBundledSamples,
            diagnosticIncludeSpatialMap = false
        )

        assertTrue(exporter.verifyEquivalenceJson(eqFile, expectedSampleCount = 5))
        assertEquals("Test 1 raw CSV must remain untouched", originalCsv, artifacts.rawCsvFile.readText())
        assertEquals("Test 1 summary MD must remain untouched", originalMd, artifacts.summaryMarkdownFile.readText())
        assertEquals("Test 1 device info JSON must remain untouched", originalDeviceJson, artifacts.deviceInfoJsonFile.readText())
        assertEquals(4, exporter.listExistingExportFiles().size)
    }

    @Test
    fun predictionEquivalenceFailureShowsStageErrorWithoutCrashAndPreservesExports() {
        val exporter = ResearchBenchmarkExporter(context)
        val runner = ResearchBenchmarkRunner(context = context, exporter = exporter)
        val deviceInfo = DeviceInfoCollector(context).collect()
        val coldInit = ColdInitMetrics(28.0, 1.0, 2.0, 31.0)
        val samples = buildSynthetic100RunSamples(100)
        exporter.exportBenchmarkSession(
            sessionId = "prior_test1_run",
            startedAtIsoUtc = "2026-01-01T00:00:00Z",
            completedAtIsoUtc = "2026-01-01T00:00:08Z",
            inputLabel = "healthy_healthy_0003.jpg",
            inputWidth = 224,
            inputHeight = 224,
            inputSha256 = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
            warmupRuns = 10,
            measuredRuns = 100,
            batchSize = 1,
            deviceInfo = deviceInfo,
            coldInit = coldInit,
            samples = samples,
            stageSummaries = ResearchBenchmarkExporter.buildStageSummaries(coldInit, samples)
        )

        val viewModel = ResearchBenchmarkViewModel(
            runner = runner,
            exporter = exporter,
            equivalenceExecutor = { _, _, _, onProgress, onDiagnostic ->
                withContext(Dispatchers.Default) {
                    onProgress(BenchmarkProgress("Evaluating image 1/5", 1, 7))
                    onDiagnostic("ERROR [tensor_execution] simulated mismatch")
                    throw IllegalStateException("Stage [tensor_execution] failed on anthracnose_0003.jpg: simulated mismatch")
                }
            }
        )

        composeRule.setContent {
            GuavaCareTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                ResearchBenchmarkScreen(onBack = {}, benchmarkViewModel = viewModel)
            }
        }

        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("run_bundled_equivalence_button"))
        composeRule.onNodeWithTag("run_bundled_equivalence_button").performClick()

        waitUntil { !viewModel.uiState.value.isRunning && viewModel.uiState.value.errorMessage != null }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("benchmark_error_banner"))
        composeRule.onNodeWithTag("benchmark_error_banner").assertIsDisplayed()
        assertTrue(viewModel.uiState.value.errorMessage!!.contains("tensor_execution"))
        assertEquals(3, viewModel.uiState.value.existingExports.size)
        assertTrue(exporter.verifyRawCsv(expectedRuns = 100).isValid)
    }

    @Test
    fun diagnosticIncludeSpatialMapToggleForwardsFlagAndRendersResultsWithoutCrash() {
        val exporter = ResearchBenchmarkExporter(context)
        val runner = ResearchBenchmarkRunner(context = context, exporter = exporter)
        val deviceInfo = DeviceInfoCollector(context).collect()
        var capturedDiagnosticFlag: Boolean? = null

        val viewModel = ResearchBenchmarkViewModel(
            runner = runner,
            exporter = exporter,
            equivalenceExecutor = { _, _, diagnosticSpatial, onProgress, _ ->
                withContext(Dispatchers.Default) {
                    capturedDiagnosticFlag = diagnosticSpatial
                    onProgress(BenchmarkProgress("Evaluating 5 bundled images...", 5, 7))
                    val fiveSamples = ResearchBenchmarkRunner.BUNDLED_PARITY_IMAGES.map {
                        buildSyntheticEquivalenceSample(it.displayName)
                    }
                    val (eqFile, devFile) = exporter.exportPredictionEquivalence(
                        generatedAtIsoUtc = "2026-01-01T00:00:20Z",
                        deviceInfo = deviceInfo,
                        samples = fiveSamples,
                        diagnosticIncludeSpatialMap = diagnosticSpatial
                    )
                    PredictionEquivalenceReport(
                        generatedAtIsoUtc = "2026-01-01T00:00:20Z",
                        deviceInfo = deviceInfo,
                        samples = fiveSamples,
                        exportedEquivalenceFile = eqFile,
                        exportedDeviceInfoFile = devFile,
                        diagnosticIncludeSpatialMap = diagnosticSpatial
                    )
                }
            }
        )

        composeRule.setContent {
            GuavaCareTheme(themeMode = ThemeMode.LIGHT, language = AppLanguage.ENGLISH) {
                ResearchBenchmarkScreen(onBack = {}, benchmarkViewModel = viewModel)
            }
        }

        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("equivalence_diagnostic_spatial_toggle"))
        composeRule.onNodeWithTag("equivalence_diagnostic_spatial_toggle").performClick()
        composeRule.waitForIdle()
        assertTrue(viewModel.uiState.value.diagnosticIncludeSpatialMap)

        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("run_bundled_equivalence_button"))
        composeRule.onNodeWithTag("run_bundled_equivalence_button").performClick()

        waitUntil { !viewModel.uiState.value.isRunning && viewModel.uiState.value.equivalenceDisplayModel != null }
        composeRule.waitForIdle()

        assertEquals(true, capturedDiagnosticFlag)
        assertEquals(5, viewModel.uiState.value.equivalenceDisplayModel?.sampleCount)
        assertTrue(viewModel.uiState.value.equivalenceDisplayModel?.diagnosticIncludeSpatialMap == true)
        composeRule.onNodeWithTag("benchmark_lazy_column")
            .performScrollToNode(hasTestTag("equivalence_results_card"))
        composeRule.onNodeWithTag("equivalence_results_card").assertIsDisplayed()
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
