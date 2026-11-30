package com.guavacare.ai.research

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.guavacare.ai.ai.classifier.LinearSVMClassifier
import com.guavacare.ai.ai.classifier.StandardScaler
import com.guavacare.ai.ai.explainability.HybridExplainabilityEngine
import com.guavacare.ai.ai.featureextractor.ModelFileStorage
import com.guavacare.ai.ai.featureextractor.TFLiteFeatureExtractor
import com.guavacare.ai.ai.inference.ModelValidator
import com.guavacare.ai.ai.preprocessing.ImagePreprocessor
import com.guavacare.ai.ai.preprocessing.ImageQualityValidator
import com.guavacare.ai.core.constants.ModelConstants
import com.guavacare.ai.domain.model.GuavaLeafClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Isolated on-device research benchmarking and Colab-vs-Android prediction-equivalence runner.
 *
 * Uses the exact bundled FP16 MobileNetV2 TFLite model, StandardScaler JSON, Linear SVM JSON,
 * ImagePreprocessor, ImageQualityValidator, and HybridExplainabilityEngine without modifying
 * any trained weights, preprocessing math, timing boundaries, or normal app inference behavior.
 */
class ResearchBenchmarkRunner(
    private val context: Context,
    private val qualityValidator: ImageQualityValidator = ImageQualityValidator(),
    private val preprocessor: ImagePreprocessor = ImagePreprocessor(),
    private val explainabilityEngine: HybridExplainabilityEngine = HybridExplainabilityEngine(preprocessor),
    private val modelFileStorage: ModelFileStorage = ModelFileStorage(context),
    private val modelValidator: ModelValidator = ModelValidator(context, modelFileStorage),
    private val deviceInfoCollector: DeviceInfoCollector = DeviceInfoCollector(context, modelFileStorage),
    private val exporter: ResearchBenchmarkExporter = ResearchBenchmarkExporter(context)
) {

    data class LoadedBenchmarkImage(
        val id: String,
        val displayName: String,
        val sourceType: String,
        val expectedClass: GuavaLeafClass?,
        val bitmap: Bitmap,
        val sha256: String?
    )

    fun bundledParityChoices(): List<BenchmarkInputChoice> = BUNDLED_PARITY_IMAGES

    fun collectCurrentDeviceInfo(): DeviceRuntimeInfo = deviceInfoCollector.collect()

    /**
     * Executes the formal physical-device benchmark protocol:
     *  - Fresh LiteRT CPU interpreter with 4 threads, batch size 1
     *  - Measures Cold Initialization via System.nanoTime()
     *  - Runs `warmupRuns` (default 10) warm-up iterations (discarded)
     *  - Runs `measuredRuns` (default 100) measured iterations on a fixed input bitmap
     *  - Computes mean, median, stdDev, min, max, P90, P95, P99 for all 9 stages
     *  - Exports android_benchmark_raw.csv, android_benchmark_summary.md, android_device_information.json
     *  - Verifies that android_benchmark_raw.csv contains all `measuredRuns` valid rows before succeeding
     */
    suspend fun runLatencyBenchmark(
        inputChoice: BenchmarkInputChoice,
        customImageUri: Uri? = null,
        warmupRuns: Int = DEFAULT_WARMUP_RUNS,
        measuredRuns: Int = DEFAULT_MEASURED_RUNS,
        onProgress: (BenchmarkProgress) -> Unit = {},
        onDiagnostic: (String) -> Unit = {}
    ): BenchmarkSessionResult = withContext(Dispatchers.Default) {
        val startedAt = DeviceInfoCollector.currentIsoUtcTimestamp()
        val sessionId = "bench_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
        val totalSteps = warmupRuns + measuredRuns + 3

        fun logStep(msg: String) {
            Log.i(TAG, "[$sessionId] $msg")
            onDiagnostic(msg)
        }

        logStep("Starting latency benchmark (warmup=$warmupRuns, measured=$measuredRuns, threads=$BENCHMARK_THREAD_COUNT, batch=$BENCHMARK_BATCH_SIZE)")
        onProgress(BenchmarkProgress("Loading fixed input image...", 0, totalSteps))
        val loaded = if (customImageUri != null) {
            loadImageFromUri(customImageUri)
        } else {
            val assetPath = requireNotNull(inputChoice.assetPath) {
                "Input choice '${inputChoice.id}' has no bundled asset path or custom URI."
            }
            loadImageFromAsset(inputChoice, assetPath)
        }

        val fixedBitmap = loaded.bitmap
        val inputWidth = fixedBitmap.width
        val inputHeight = fixedBitmap.height
        logStep("Loaded fixed input '${loaded.displayName}' (${inputWidth}x${inputHeight} px)")

        val extractor = TFLiteFeatureExtractor(
            context = context,
            modelAssetPath = ModelConstants.TFLITE_MODEL_ASSET_PATH,
            numThreads = BENCHMARK_THREAD_COUNT,
            modelFileStorage = modelFileStorage
        )

        try {
            onProgress(BenchmarkProgress("Measuring cold initialization...", 1, totalSteps))
            val tInitStart = System.nanoTime()
            val tensorMeta = extractor.ensureInitialized()
            val tTfliteDone = System.nanoTime()

            val scaler = StandardScaler.fromJson(
                meanJson = modelValidator.readAssetText(ModelConstants.SCALER_MEAN_ASSET_PATH),
                scaleJson = modelValidator.readAssetText(ModelConstants.SCALER_SCALE_ASSET_PATH)
            )
            val tScalerDone = System.nanoTime()

            val svm = LinearSVMClassifier.fromJson(
                labelsJson = modelValidator.readAssetText(ModelConstants.CLASS_LABELS_ASSET_PATH),
                coefJson = modelValidator.readAssetText(ModelConstants.SVM_COEF_ASSET_PATH),
                interceptJson = modelValidator.readAssetText(ModelConstants.SVM_INTERCEPT_ASSET_PATH)
            )
            val tSvmDone = System.nanoTime()

            val coldInit = ColdInitMetrics(
                tfliteInterpreterInitMs = nanosToMs(tTfliteDone - tInitStart),
                scalerLoadMs = nanosToMs(tScalerDone - tTfliteDone),
                svmLoadMs = nanosToMs(tSvmDone - tScalerDone),
                totalColdInitMs = nanosToMs(tSvmDone - tInitStart)
            )
            logStep(
                String.format(
                    Locale.US,
                    "Cold init complete: total=%.2f ms (TFLite=%.2f, Scaler=%.2f, SVM=%.2f)",
                    coldInit.totalColdInitMs,
                    coldInit.tfliteInterpreterInitMs,
                    coldInit.scalerLoadMs,
                    coldInit.svmLoadMs
                )
            )

            // 10 warm-up runs (discarded from statistics)
            for (w in 1..warmupRuns) {
                ensureActive()
                onProgress(BenchmarkProgress("Warm-up run $w / $warmupRuns", 1 + w, totalSteps))
                executeSingleIteration(
                    runIndex = -w,
                    fixedBitmap = fixedBitmap,
                    extractor = extractor,
                    scaler = scaler,
                    svm = svm
                )
            }
            logStep("Completed $warmupRuns warm-up runs (discarded)")

            // 100 measured runs
            val samples = ArrayList<BenchmarkRunSample>(measuredRuns)
            for (i in 1..measuredRuns) {
                ensureActive()
                onProgress(BenchmarkProgress("Measured run $i / $measuredRuns", 1 + warmupRuns + i, totalSteps))
                samples += executeSingleIteration(
                    runIndex = i,
                    fixedBitmap = fixedBitmap,
                    extractor = extractor,
                    scaler = scaler,
                    svm = svm
                )
            }
            logStep("Completed ${samples.size}/$measuredRuns measured runs")

            onProgress(BenchmarkProgress("Computing statistics & exporting files...", totalSteps - 1, totalSteps))
            val deviceInfo = deviceInfoCollector.collect(
                tensorMetadata = tensorMeta,
                classifierStrategy = svm.strategy.name,
                threadCount = BENCHMARK_THREAD_COUNT,
                batchSize = BENCHMARK_BATCH_SIZE
            )

            val summaries = ResearchBenchmarkExporter.buildStageSummaries(
                coldInit = coldInit,
                samples = samples
            )

            val completedAt = DeviceInfoCollector.currentIsoUtcTimestamp()
            val exported = exporter.exportBenchmarkSession(
                sessionId = sessionId,
                startedAtIsoUtc = startedAt,
                completedAtIsoUtc = completedAt,
                inputLabel = loaded.displayName,
                inputWidth = inputWidth,
                inputHeight = inputHeight,
                inputSha256 = loaded.sha256,
                warmupRuns = warmupRuns,
                measuredRuns = measuredRuns,
                batchSize = BENCHMARK_BATCH_SIZE,
                deviceInfo = deviceInfo,
                coldInit = coldInit,
                samples = samples,
                stageSummaries = summaries
            )

            onProgress(BenchmarkProgress("Verifying exported CSV ($measuredRuns rows)...", totalSteps, totalSteps))
            val verification = exporter.verifyRawCsv(
                rawCsvFile = exported.rawCsvFile,
                expectedRuns = measuredRuns
            )
            if (!verification.isValid) {
                val msg = verification.errorDetail
                    ?: "Exported CSV verification failed (${verification.verifiedRowCount}/${verification.expectedRowCount} rows)."
                Log.e(TAG, "[$sessionId] CSV verification failed: $msg")
                throw IllegalStateException(msg)
            }
            require(exported.summaryMarkdownFile.exists() && exported.summaryMarkdownFile.length() > 0L) {
                "Exported android_benchmark_summary.md is missing or empty."
            }
            require(exported.deviceInfoJsonFile.exists() && exported.deviceInfoJsonFile.length() > 0L) {
                "Exported android_device_information.json is missing or empty."
            }

            logStep(
                "Verified exports: ${verification.verifiedRowCount}/$measuredRuns CSV rows, " +
                    "CSV=${exported.rawCsvFile.length()}B, MD=${exported.summaryMarkdownFile.length()}B, JSON=${exported.deviceInfoJsonFile.length()}B"
            )

            BenchmarkSessionResult(
                sessionId = sessionId,
                startedAtIsoUtc = startedAt,
                completedAtIsoUtc = completedAt,
                inputLabel = loaded.displayName,
                inputWidth = inputWidth,
                inputHeight = inputHeight,
                inputSha256 = loaded.sha256,
                warmupRuns = warmupRuns,
                measuredRuns = measuredRuns,
                batchSize = BENCHMARK_BATCH_SIZE,
                deviceInfo = deviceInfo,
                coldInit = coldInit,
                samples = samples,
                stageSummaries = summaries,
                exportedFiles = exported,
                csvVerifiedRows = verification.verifiedRowCount,
                isRestoredFromDisk = false
            )
        } catch (t: Throwable) {
            Log.e(TAG, "[$sessionId] Latency benchmark aborted/failed: ${t.javaClass.simpleName}: ${t.message}", t)
            throw t
        } finally {
            runCatching { extractor.close() }
                .onFailure { Log.w(TAG, "[$sessionId] Failed closing TFLite extractor cleanly", it) }
            runCatching {
                if (!fixedBitmap.isRecycled) {
                    fixedBitmap.recycle()
                }
            }
        }
    }

    /**
     * Runs the exact Android MobileNetV2 -> StandardScaler -> Linear SVM pipeline on
     * bundled parity images and/or user-selected Colab test images, exporting full 1280-D
     * feature vectors, standardized vectors, pairwise SVM scores, and predicted classes
     * to `android_prediction_equivalence.json`.
     */
    suspend fun runPredictionEquivalence(
        includeBundledParityImages: Boolean = true,
        customImageUris: List<Uri> = emptyList(),
        diagnosticIncludeSpatialMap: Boolean = false,
        onProgress: (BenchmarkProgress) -> Unit = {},
        onDiagnostic: (String) -> Unit = {}
    ): PredictionEquivalenceReport = withContext(Dispatchers.Default) {
        val totalItems = (if (includeBundledParityImages) BUNDLED_PARITY_IMAGES.size else 0) + customImageUris.size
        require(totalItems > 0) { "Select at least one bundled parity image or gallery image." }
        val totalSteps = totalItems + 2

        fun logStage(stage: String, msg: String) {
            Log.i(TAG, "[Equivalence][$stage] $msg")
            onDiagnostic("[$stage] $msg")
        }

        fun failStage(stage: String, contextLabel: String, cause: Throwable): Nothing {
            val detail = "Stage [$stage] failed on $contextLabel: ${cause.javaClass.simpleName}: ${cause.message}"
            Log.e(TAG, "[Equivalence][$stage] $detail", cause)
            onDiagnostic("ERROR [$stage] $contextLabel: ${cause.message ?: cause.javaClass.simpleName}")
            throw IllegalStateException(detail, cause)
        }

        logStage(
            "init",
            "Starting prediction equivalence ($totalItems images, bundled=$includeBundledParityImages, " +
                "gallery=${customImageUris.size}, diagnosticIncludeSpatialMap=$diagnosticIncludeSpatialMap)"
        )

        val extractor = TFLiteFeatureExtractor(
            context = context,
            modelAssetPath = ModelConstants.TFLITE_MODEL_ASSET_PATH,
            numThreads = BENCHMARK_THREAD_COUNT,
            modelFileStorage = modelFileStorage
        )
        try {
            onProgress(BenchmarkProgress("Initializing LiteRT + Scaler + SVM...", 0, totalSteps))
            val tensorMeta = try {
                extractor.ensureInitialized()
            } catch (t: Throwable) {
                failStage("model_init", "LiteRT interpreter", t)
            }
            logStage(
                "model_init",
                "LiteRT ready: pooledIdx=${tensorMeta.pooledOutputIndex} ${tensorMeta.outputFeatureShape.contentToString()}, " +
                    "spatialIdx=${tensorMeta.spatialOutputIndex} ${tensorMeta.spatialMapShape?.contentToString() ?: "NONE"}"
            )
            val scaler = try {
                StandardScaler.fromJson(
                    meanJson = modelValidator.readAssetText(ModelConstants.SCALER_MEAN_ASSET_PATH),
                    scaleJson = modelValidator.readAssetText(ModelConstants.SCALER_SCALE_ASSET_PATH)
                )
            } catch (t: Throwable) {
                failStage("model_init", "StandardScaler JSON", t)
            }
            val svm = try {
                LinearSVMClassifier.fromJson(
                    labelsJson = modelValidator.readAssetText(ModelConstants.CLASS_LABELS_ASSET_PATH),
                    coefJson = modelValidator.readAssetText(ModelConstants.SVM_COEF_ASSET_PATH),
                    interceptJson = modelValidator.readAssetText(ModelConstants.SVM_INTERCEPT_ASSET_PATH)
                )
            } catch (t: Throwable) {
                failStage("model_init", "Linear SVM JSON", t)
            }

            val results = mutableListOf<EquivalenceSampleResult>()
            var step = 0

            if (includeBundledParityImages) {
                for (choice in BUNDLED_PARITY_IMAGES) {
                    ensureActive()
                    step++
                    onProgress(BenchmarkProgress("Evaluating ${choice.displayName} ($step/$totalItems)", step, totalSteps))
                    val loaded = try {
                        loadImageFromAsset(choice, requireNotNull(choice.assetPath))
                    } catch (t: Throwable) {
                        failStage("image_loading", choice.displayName, t)
                    }
                    logStage(
                        "image_loading",
                        "Loaded bundled '${loaded.displayName}' (${loaded.bitmap.width}x${loaded.bitmap.height}, sha256=${loaded.sha256?.take(12)})"
                    )
                    results += evaluateEquivalenceSample(
                        loaded = loaded,
                        extractor = extractor,
                        scaler = scaler,
                        svm = svm,
                        diagnosticIncludeSpatialMap = diagnosticIncludeSpatialMap,
                        logStage = ::logStage,
                        failStage = ::failStage
                    )
                }
            }

            for ((index, uri) in customImageUris.withIndex()) {
                ensureActive()
                step++
                onProgress(BenchmarkProgress("Evaluating gallery image ${index + 1}/${customImageUris.size} ($step/$totalItems)", step, totalSteps))
                val loaded = try {
                    loadImageFromUri(uri)
                } catch (t: Throwable) {
                    failStage("image_loading", "gallery URI #${index + 1} ($uri)", t)
                }
                logStage(
                    "image_loading",
                    "Loaded gallery '${loaded.displayName}' (${loaded.bitmap.width}x${loaded.bitmap.height}, sha256=${loaded.sha256?.take(12)})"
                )
                results += evaluateEquivalenceSample(
                    loaded = loaded,
                    extractor = extractor,
                    scaler = scaler,
                    svm = svm,
                    diagnosticIncludeSpatialMap = diagnosticIncludeSpatialMap,
                    logStage = ::logStage,
                    failStage = ::failStage
                )
            }

            onProgress(BenchmarkProgress("Exporting android_prediction_equivalence.json...", totalSteps - 1, totalSteps))
            val generatedAt = DeviceInfoCollector.currentIsoUtcTimestamp()
            val deviceInfo = deviceInfoCollector.collect(
                tensorMetadata = tensorMeta,
                classifierStrategy = svm.strategy.name,
                threadCount = BENCHMARK_THREAD_COUNT,
                batchSize = BENCHMARK_BATCH_SIZE
            )
            val (equivFile, deviceFile) = try {
                exporter.exportPredictionEquivalence(
                    generatedAtIsoUtc = generatedAt,
                    deviceInfo = deviceInfo,
                    samples = results,
                    diagnosticIncludeSpatialMap = diagnosticIncludeSpatialMap
                )
            } catch (t: Throwable) {
                failStage("json_export", ResearchBenchmarkExporter.FILE_PREDICTION_EQUIVALENCE_JSON, t)
            }

            onProgress(BenchmarkProgress("Verifying equivalence JSON (${results.size} samples)...", totalSteps, totalSteps))
            val verified = exporter.verifyEquivalenceJson(equivFile, expectedSampleCount = results.size)
            if (!verified) {
                val err = IllegalStateException(
                    "Exported ${ResearchBenchmarkExporter.FILE_PREDICTION_EQUIVALENCE_JSON} failed integrity verification " +
                        "(expected ${results.size} samples with 1280-D finite vectors, 10 pairwise SVM scores, and SHA-256 hashes)."
                )
                failStage("json_export", ResearchBenchmarkExporter.FILE_PREDICTION_EQUIVALENCE_JSON, err)
            }
            logStage("json_export", "Verified ${results.size} samples in ${equivFile.name} (${equivFile.length()}B)")

            PredictionEquivalenceReport(
                generatedAtIsoUtc = generatedAt,
                deviceInfo = deviceInfo,
                samples = results,
                exportedEquivalenceFile = equivFile,
                exportedDeviceInfoFile = deviceFile,
                isRestoredFromDisk = false,
                diagnosticIncludeSpatialMap = diagnosticIncludeSpatialMap
            )
        } catch (t: Throwable) {
            Log.e(TAG, "[Equivalence] Aborted/Failed: ${t.javaClass.simpleName}: ${t.message}", t)
            throw t
        } finally {
            runCatching { extractor.close() }
                .onFailure { Log.w(TAG, "[Equivalence] Failed closing TFLite extractor cleanly", it) }
        }
    }

    private fun executeSingleIteration(
        runIndex: Int,
        fixedBitmap: Bitmap,
        extractor: TFLiteFeatureExtractor,
        scaler: StandardScaler,
        svm: LinearSVMClassifier
    ): BenchmarkRunSample {
        val t0 = System.nanoTime()
        qualityValidator.validate(fixedBitmap)
        val t1 = System.nanoTime()

        val inputBuffer = preprocessor.preprocessToByteBuffer(fixedBitmap)
        val t2 = System.nanoTime()

        val extraction = extractor.extractFeatures(inputBuffer, includeSpatialMap = true)
        val t3 = System.nanoTime()

        val scaledFeatures = scaler.transform(extraction.featureVector)
        val t4 = System.nanoTime()

        val svmPrediction = svm.predict(scaledFeatures)
        val t5 = System.nanoTime()

        val spatialMap = extraction.spatialFeatureMap
        val explainability = if (spatialMap != null) {
            explainabilityEngine.computeSvmWeightedFeatureMapCam(
                spatialMap = spatialMap,
                predictedClassIndex = svmPrediction.predictedIndex,
                scaler = scaler,
                svm = svm
            )
        } else {
            explainabilityEngine.computeHybridOcclusionSensitivity(
                sourceBitmap = fixedBitmap,
                baselinePredictedClassIndex = svmPrediction.predictedIndex,
                baselineDecisionScore = svmPrediction.decisionScore,
                extractor = extractor,
                scaler = scaler,
                svm = svm,
                gridSize = 5
            )
        }
        val t6 = System.nanoTime()

        // Recycle heatmap bitmap immediately after timing capture to keep RAM stable across 100 runs
        if (!explainability.heatmapBitmap.isRecycled) {
            explainability.heatmapBitmap.recycle()
        }

        return BenchmarkRunSample(
            runIndex = runIndex,
            qualityAssessmentMs = nanosToMs(t1 - t0),
            preprocessingMs = nanosToMs(t2 - t1),
            featureExtractionMs = nanosToMs(t3 - t2),
            standardScalerMs = nanosToMs(t4 - t3),
            linearSvmMs = nanosToMs(t5 - t4),
            svmWeightedCamMs = nanosToMs(t6 - t5),
            modelOnlyInferenceMs = nanosToMs(t5 - t2),
            completeAssessmentMs = nanosToMs(t6 - t0),
            predictedClass = svmPrediction.predictedClass,
            decisionScore = svmPrediction.decisionScore,
            marginToRunnerUp = svmPrediction.marginToRunnerUp,
            explainabilityMethod = explainability.method
        )
    }

    private fun evaluateEquivalenceSample(
        loaded: LoadedBenchmarkImage,
        extractor: TFLiteFeatureExtractor,
        scaler: StandardScaler,
        svm: LinearSVMClassifier,
        diagnosticIncludeSpatialMap: Boolean,
        logStage: (String, String) -> Unit,
        failStage: (String, String, Throwable) -> Nothing
    ): EquivalenceSampleResult {
        val bitmap = loaded.bitmap
        val w = bitmap.width
        val h = bitmap.height
        val label = loaded.displayName
        try {
            val sha = loaded.sha256
            if (sha.isNullOrBlank() || sha.length != 64) {
                failStage("image_loading", label, IllegalStateException("Missing or invalid SHA-256 hash for '$label'."))
            }

            val quality = try {
                qualityValidator.validate(bitmap)
            } catch (t: Throwable) {
                failStage("image_quality", label, t)
            }

            val inputBuffer = try {
                preprocessor.preprocessToByteBuffer(bitmap)
            } catch (t: Throwable) {
                failStage("preprocessing", label, t)
            }

            val tStart = System.nanoTime()
            val extraction = try {
                // Uses dynamically detected pooledOutputIndex via runForMultipleInputsOutputs.
                // When diagnosticIncludeSpatialMap=true, fetches both outputs and discards the spatial map.
                extractor.extractFeatures(inputBuffer, includeSpatialMap = diagnosticIncludeSpatialMap)
            } catch (t: Throwable) {
                failStage("tensor_execution", label, t)
            }
            if (extraction.featureVector.size != ModelConstants.FEATURE_DIMENSION) {
                failStage(
                    "tensor_execution",
                    label,
                    IllegalStateException(
                        "Expected ${ModelConstants.FEATURE_DIMENSION}-D feature vector, got ${extraction.featureVector.size}."
                    )
                )
            }
            if (!extraction.featureVector.all { it.isFinite() }) {
                failStage("tensor_execution", label, IllegalStateException("Extracted feature vector contains non-finite values."))
            }

            val scaled = try {
                scaler.transform(extraction.featureVector)
            } catch (t: Throwable) {
                failStage("feature_scaling", label, t)
            }
            if (scaled.size != ModelConstants.FEATURE_DIMENSION || !scaled.all { it.isFinite() }) {
                failStage(
                    "feature_scaling",
                    label,
                    IllegalStateException("Standardized feature vector must have ${ModelConstants.FEATURE_DIMENSION} finite values.")
                )
            }

            val (pairwise, prediction) = try {
                val p = svm.computePairwiseScores(scaled)
                val pred = svm.predict(scaled)
                p to pred
            } catch (t: Throwable) {
                failStage("svm_prediction", label, t)
            }
            if (pairwise.size != ResearchBenchmarkExporter.EXPECTED_PAIRWISE_COUNT || !pairwise.all { it.rawScore.isFinite() }) {
                failStage(
                    "svm_prediction",
                    label,
                    IllegalStateException(
                        "Expected ${ResearchBenchmarkExporter.EXPECTED_PAIRWISE_COUNT} finite pairwise SVM scores, got ${pairwise.size}."
                    )
                )
            }
            if (!prediction.decisionScore.isFinite() ||
                !prediction.marginToRunnerUp.isFinite() ||
                !prediction.allScores.values.all { it.isFinite() }
            ) {
                failStage("svm_prediction", label, IllegalStateException("SVM decision scores contain non-finite values."))
            }
            val tEnd = System.nanoTime()

            logStage(
                "svm_prediction",
                "'$label' -> ${prediction.predictedClass.canonicalName} " +
                    "(score=${String.format(Locale.US, "%.4f", prediction.decisionScore)}, " +
                    "margin=${String.format(Locale.US, "%.4f", prediction.marginToRunnerUp)}, " +
                    "feats=${extraction.featureVector.size}, pairs=${pairwise.size}, " +
                    "spatialMode=$diagnosticIncludeSpatialMap)"
            )

            return EquivalenceSampleResult(
                imageId = loaded.id,
                sourceName = loaded.displayName,
                sourceType = loaded.sourceType,
                expectedClass = loaded.expectedClass,
                inputWidth = w,
                inputHeight = h,
                sha256 = sha,
                predictedClass = prediction.predictedClass,
                predictedIndex = prediction.predictedIndex,
                decisionScore = prediction.decisionScore,
                marginToRunnerUp = prediction.marginToRunnerUp,
                multiclassStrategy = prediction.strategy,
                isLowMarginUncertain = prediction.isLowMarginUncertain,
                qualityValid = quality.isValid,
                qualityNonLeaf = quality.isNonLeaf,
                qualityBlurVariance = quality.blurVariance,
                qualityMeanLuminance = quality.meanLuminance,
                qualityFoliageRatio = quality.foliageRatio,
                featureVector = extraction.featureVector,
                standardizedFeatures = scaled,
                pairwiseScores = pairwise,
                aggregatedClassScores = prediction.allScores,
                inferenceOnlyMs = nanosToMs(tEnd - tStart)
            )
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }

    private fun loadImageFromAsset(choice: BenchmarkInputChoice, assetPath: String): LoadedBenchmarkImage {
        val rawBytes = context.assets.open(assetPath).use { it.readBytes() }
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bitmap = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
            ?: throw IllegalStateException("Failed to decode bundled parity image: $assetPath")
        return LoadedBenchmarkImage(
            id = choice.id,
            displayName = choice.displayName,
            sourceType = "bundled_parity_asset",
            expectedClass = choice.expectedClass,
            bitmap = bitmap,
            sha256 = sha256Hex(rawBytes)
        )
    }

    private fun loadImageFromUri(uri: Uri): LoadedBenchmarkImage {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("Unable to open selected image URI: $uri")
        val sha256 = sha256Hex(rawBytes)
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts)
            ?: throw IllegalArgumentException("Unable to decode selected image: $uri")

        val oriented = try {
            applyExifOrientation(decoded, rawBytes)
        } catch (t: Throwable) {
            if (!decoded.isRecycled) decoded.recycle()
            throw t
        }
        val fileName = resolveDisplayName(uri) ?: uri.lastPathSegment ?: "custom_image"
        val inferredClass = inferClassFromFilename(fileName)
        return LoadedBenchmarkImage(
            id = fileName.substringBeforeLast('.').replace(Regex("[^a-zA-Z0-9_\\-]"), "_"),
            displayName = fileName,
            sourceType = "user_gallery_uri",
            expectedClass = inferredClass,
            bitmap = oriented,
            sha256 = sha256
        )
    }

    private fun applyExifOrientation(decoded: Bitmap, rawBytes: ByteArray): Bitmap {
        val orientation = runCatching {
            ExifInterface(ByteArrayInputStream(rawBytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> postScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    postRotate(90f)
                    postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    postRotate(270f)
                    postScale(-1f, 1f)
                }
                else -> return decoded
            }
        }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated != decoded) decoded.recycle()
        return rotated
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }.getOrNull()
    }

    private fun inferClassFromFilename(name: String): GuavaLeafClass? {
        val lower = name.lowercase()
        return when {
            "anthracnose" in lower -> GuavaLeafClass.ANTHRACNOSE
            "healthy" in lower -> GuavaLeafClass.HEALTHY
            "nutrient" in lower -> GuavaLeafClass.NUTRIENT_STRESS
            "pest" in lower -> GuavaLeafClass.PEST_DAMAGE
            "sooty" in lower -> GuavaLeafClass.SOOTY_MOLD
            else -> null
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun nanosToMs(nanos: Long): Double = nanos / 1_000_000.0

    companion object {
        const val TAG = ResearchBenchmarkExporter.TAG
        const val BENCHMARK_THREAD_COUNT = 4
        const val BENCHMARK_BATCH_SIZE = 1
        const val DEFAULT_WARMUP_RUNS = 10
        const val DEFAULT_MEASURED_RUNS = 100

        val BUNDLED_PARITY_IMAGES: List<BenchmarkInputChoice> = listOf(
            BenchmarkInputChoice(
                id = "anthracnose_anthracnose_0003",
                displayName = "anthracnose_anthracnose_0003.jpg",
                assetPath = "parity/images/anthracnose_anthracnose_0003.jpg",
                expectedClass = GuavaLeafClass.ANTHRACNOSE
            ),
            BenchmarkInputChoice(
                id = "healthy_healthy_0003",
                displayName = "healthy_healthy_0003.jpg",
                assetPath = "parity/images/healthy_healthy_0003.jpg",
                expectedClass = GuavaLeafClass.HEALTHY
            ),
            BenchmarkInputChoice(
                id = "nutrient_stress_nutrient_stress_0003",
                displayName = "nutrient_stress_nutrient_stress_0003.jpg",
                assetPath = "parity/images/nutrient_stress_nutrient_stress_0003.jpg",
                expectedClass = GuavaLeafClass.NUTRIENT_STRESS
            ),
            BenchmarkInputChoice(
                id = "pest_damage_pest_damage_0003",
                displayName = "pest_damage_pest_damage_0003.jpg",
                assetPath = "parity/images/pest_damage_pest_damage_0003.jpg",
                expectedClass = GuavaLeafClass.PEST_DAMAGE
            ),
            BenchmarkInputChoice(
                id = "sooty_mold_sooty_mold_0003",
                displayName = "sooty_mold_sooty_mold_0003.jpg",
                assetPath = "parity/images/sooty_mold_sooty_mold_0003.jpg",
                expectedClass = GuavaLeafClass.SOOTY_MOLD
            )
        )
    }
}
