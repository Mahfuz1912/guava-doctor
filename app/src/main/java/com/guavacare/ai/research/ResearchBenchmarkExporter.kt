package com.guavacare.ai.research

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Exports measured on-device benchmark and prediction-equivalence files into
 * `cacheDir/research_exports/` and creates Android FileProvider share intents.
 *
 * Output filenames:
 *  - android_benchmark_raw.csv
 *  - android_benchmark_summary.md
 *  - android_device_information.json
 *  - android_prediction_equivalence.json
 */
class ResearchBenchmarkExporter(private val context: Context) {

    val exportDir: File
        get() = File(context.cacheDir, EXPORT_SUBDIR).apply {
            if (!exists()) mkdirs()
        }

    fun exportBenchmarkSession(
        sessionId: String,
        startedAtIsoUtc: String,
        completedAtIsoUtc: String,
        inputLabel: String,
        inputWidth: Int,
        inputHeight: Int,
        inputSha256: String?,
        warmupRuns: Int,
        measuredRuns: Int,
        batchSize: Int,
        deviceInfo: DeviceRuntimeInfo,
        coldInit: ColdInitMetrics,
        samples: List<BenchmarkRunSample>,
        stageSummaries: List<StageLatencySummary>
    ): BenchmarkExportArtifacts {
        val rawCsv = File(exportDir, FILE_BENCHMARK_RAW_CSV)
        val summaryMd = File(exportDir, FILE_BENCHMARK_SUMMARY_MD)
        val deviceJson = File(exportDir, FILE_DEVICE_INFO_JSON)

        rawCsv.writeText(buildRawCsv(samples), Charsets.UTF_8)
        summaryMd.writeText(
            buildSummaryMarkdown(
                sessionId = sessionId,
                startedAtIsoUtc = startedAtIsoUtc,
                completedAtIsoUtc = completedAtIsoUtc,
                inputLabel = inputLabel,
                inputWidth = inputWidth,
                inputHeight = inputHeight,
                inputSha256 = inputSha256,
                warmupRuns = warmupRuns,
                measuredRuns = measuredRuns,
                batchSize = batchSize,
                deviceInfo = deviceInfo,
                coldInit = coldInit,
                samples = samples,
                stageSummaries = stageSummaries
            ),
            Charsets.UTF_8
        )
        deviceJson.writeText(buildDeviceInfoJson(deviceInfo).toString(2), Charsets.UTF_8)

        return BenchmarkExportArtifacts(
            rawCsvFile = rawCsv,
            summaryMarkdownFile = summaryMd,
            deviceInfoJsonFile = deviceJson
        )
    }

    fun exportPredictionEquivalence(
        generatedAtIsoUtc: String,
        deviceInfo: DeviceRuntimeInfo,
        samples: List<EquivalenceSampleResult>
    ): Pair<File, File> {
        val equivalenceFile = File(exportDir, FILE_PREDICTION_EQUIVALENCE_JSON)
        val deviceJsonFile = File(exportDir, FILE_DEVICE_INFO_JSON)

        val root = JSONObject().apply {
            put("schema_version", "1.0")
            put("generated_at_utc", generatedAtIsoUtc)
            put("purpose", "Android-vs-Colab numerical prediction equivalence verification")
            put("device_information", buildDeviceInfoJson(deviceInfo))
            put("sample_count", samples.size)
            put(
                "samples",
                JSONArray().apply {
                    samples.forEach { sample ->
                        put(
                            JSONObject().apply {
                                put("image_id", sample.imageId)
                                put("source_name", sample.sourceName)
                                put("source_type", sample.sourceType)
                                put("expected_class", sample.expectedClass?.canonicalName ?: JSONObject.NULL)
                                put("input_width", sample.inputWidth)
                                put("input_height", sample.inputHeight)
                                put("sha256", sample.sha256 ?: JSONObject.NULL)
                                put("predicted_class", sample.predictedClass.canonicalName)
                                put("predicted_index", sample.predictedIndex)
                                put("decision_score", sample.decisionScore.toDouble())
                                put("margin_to_runner_up", sample.marginToRunnerUp.toDouble())
                                put("multiclass_strategy", sample.multiclassStrategy.name)
                                put("is_low_margin_uncertain", sample.isLowMarginUncertain)
                                put("inference_only_ms", sample.inferenceOnlyMs)
                                put(
                                    "quality_report",
                                    JSONObject().apply {
                                        put("is_valid", sample.qualityValid)
                                        put("is_non_leaf", sample.qualityNonLeaf)
                                        put("blur_variance", sample.qualityBlurVariance)
                                        put("mean_luminance", sample.qualityMeanLuminance)
                                        put("foliage_ratio", sample.qualityFoliageRatio.toDouble())
                                    }
                                )
                                put(
                                    "aggregated_class_scores",
                                    JSONObject().apply {
                                        sample.aggregatedClassScores.forEach { (leafClass, score) ->
                                            put(leafClass.canonicalName, score.toDouble())
                                        }
                                    }
                                )
                                put(
                                    "pairwise_svm_scores",
                                    JSONArray().apply {
                                        sample.pairwiseScores.forEach { pair ->
                                            put(
                                                JSONObject().apply {
                                                    put("pair_index", pair.pairIndex)
                                                    put(
                                                        "pair_label",
                                                        "${pair.classA.canonicalName} vs ${pair.classB.canonicalName}"
                                                    )
                                                    put("class_a", pair.classA.canonicalName)
                                                    put("class_b", pair.classB.canonicalName)
                                                    put("raw_score", pair.rawScore.toDouble())
                                                }
                                            )
                                        }
                                    }
                                )
                                put(
                                    "feature_vector",
                                    JSONArray().apply {
                                        sample.featureVector.forEach { put(it.toDouble()) }
                                    }
                                )
                                put(
                                    "standardized_features",
                                    JSONArray().apply {
                                        sample.standardizedFeatures.forEach { put(it.toDouble()) }
                                    }
                                )
                            }
                        )
                    }
                }
            )
        }

        equivalenceFile.writeText(root.toString(2), Charsets.UTF_8)
        deviceJsonFile.writeText(buildDeviceInfoJson(deviceInfo).toString(2), Charsets.UTF_8)
        return equivalenceFile to deviceJsonFile
    }

    fun listExistingExportFiles(): List<File> {
        val orderedNames = listOf(
            FILE_BENCHMARK_RAW_CSV,
            FILE_BENCHMARK_SUMMARY_MD,
            FILE_DEVICE_INFO_JSON,
            FILE_PREDICTION_EQUIVALENCE_JSON
        )
        return orderedNames.map { File(exportDir, it) }.filter { it.exists() && it.length() > 0L }
    }

    fun createShareSingleFileIntent(file: File, mimeType: String): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Guava Doctor Research Export: ${file.name}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(intent, "Share ${file.name}")
    }

    fun createShareMultipleFilesIntent(files: List<File>): Intent? {
        val valid = files.filter { it.exists() && it.length() > 0L }
        if (valid.isEmpty()) return null
        val uris = ArrayList(
            valid.map { file ->
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }
        )
        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "*/*"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            putExtra(Intent.EXTRA_SUBJECT, "Guava Doctor Physical-Device Benchmark & Equivalence Exports")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(intent, "Share Research Benchmark Files")
    }

    private fun buildRawCsv(samples: List<BenchmarkRunSample>): String {
        val sb = StringBuilder()
        sb.appendLine(
            "run_index,quality_assessment_ms,preprocessing_ms,mobilenetv2_feature_extraction_ms," +
                "standard_scaler_ms,linear_svm_ms,svm_weighted_cam_ms,model_only_inference_ms," +
                "complete_assessment_ms,predicted_class,decision_score,margin_to_runner_up,explainability_method"
        )
        for (s in samples) {
            sb.append(s.runIndex).append(',')
                .append(fmt4(s.qualityAssessmentMs)).append(',')
                .append(fmt4(s.preprocessingMs)).append(',')
                .append(fmt4(s.featureExtractionMs)).append(',')
                .append(fmt4(s.standardScalerMs)).append(',')
                .append(fmt4(s.linearSvmMs)).append(',')
                .append(fmt4(s.svmWeightedCamMs)).append(',')
                .append(fmt4(s.modelOnlyInferenceMs)).append(',')
                .append(fmt4(s.completeAssessmentMs)).append(',')
                .append(s.predictedClass.canonicalName).append(',')
                .append(fmt6(s.decisionScore.toDouble())).append(',')
                .append(fmt6(s.marginToRunnerUp.toDouble())).append(',')
                .append(s.explainabilityMethod.name)
                .append('\n')
        }
        return sb.toString()
    }

    private fun buildSummaryMarkdown(
        sessionId: String,
        startedAtIsoUtc: String,
        completedAtIsoUtc: String,
        inputLabel: String,
        inputWidth: Int,
        inputHeight: Int,
        inputSha256: String?,
        warmupRuns: Int,
        measuredRuns: Int,
        batchSize: Int,
        deviceInfo: DeviceRuntimeInfo,
        coldInit: ColdInitMetrics,
        samples: List<BenchmarkRunSample>,
        stageSummaries: List<StageLatencySummary>
    ): String {
        val distinctClasses = samples.map { it.predictedClass.canonicalName }.distinct()
        val firstSample = samples.firstOrNull()
        val sb = StringBuilder()
        sb.appendLine("# Guava Doctor — On-Device Physical Android Benchmark Summary")
        sb.appendLine()
        sb.appendLine("> Generated directly on the physical Android device using `System.nanoTime()` monotonic timing.")
        sb.appendLine("> All values below are actual measured latencies from this execution session.")
        sb.appendLine()
        sb.appendLine("## 1. Session & Protocol Configuration")
        sb.appendLine()
        sb.appendLine("| Parameter | Measured / Configured Value |")
        sb.appendLine("| --- | --- |")
        sb.appendLine("| Session ID | `$sessionId` |")
        sb.appendLine("| Started (UTC) | `$startedAtIsoUtc` |")
        sb.appendLine("| Completed (UTC) | `$completedAtIsoUtc` |")
        sb.appendLine("| Fixed Input Image | `$inputLabel` (${inputWidth}x${inputHeight} px) |")
        sb.appendLine("| Input Image SHA-256 | `${inputSha256 ?: "N/A"}` |")
        sb.appendLine("| Batch Size | `$batchSize` |")
        sb.appendLine("| Warm-up Runs (Discarded) | `$warmupRuns` |")
        sb.appendLine("| Measured Runs | `$measuredRuns` |")
        sb.appendLine("| Predicted Class Consistency | `${distinctClasses.joinToString(", ")}` (${if (distinctClasses.size == 1) "100% deterministic across $measuredRuns runs" else "VARIED"}) |")
        if (firstSample != null) {
            sb.appendLine("| Top Decision Score / Margin | `${fmt6(firstSample.decisionScore.toDouble())}` / `${fmt6(firstSample.marginToRunnerUp.toDouble())}` |")
            sb.appendLine("| Explainability Method Executed | `${firstSample.explainabilityMethod.name}` |")
        }
        sb.appendLine()
        sb.appendLine("## 2. Device, Runtime & Offline Verification")
        sb.appendLine()
        sb.appendLine("| Property | Value |")
        sb.appendLine("| --- | --- |")
        sb.appendLine("| Device | ${deviceInfo.manufacturer} ${deviceInfo.model} (`${deviceInfo.device}`) |")
        sb.appendLine("| SoC / Hardware | `${deviceInfo.socModel}` / `${deviceInfo.hardware}` |")
        sb.appendLine("| CPU Architecture (Primary ABI) | `${deviceInfo.primaryAbi}` (All: `${deviceInfo.supportedAbis.joinToString(", ")}`) |")
        sb.appendLine("| CPU Cores | `${deviceInfo.cpuCores}` |")
        sb.appendLine("| Total / Available RAM | `${fmt2(deviceInfo.totalRamGb)} GB` / `${fmt2(deviceInfo.availableRamGb)} GB` |")
        sb.appendLine("| Android Version / SDK | `Android ${deviceInfo.androidVersion}` (API `${deviceInfo.sdkInt}`, patch `${deviceInfo.securityPatch}`) |")
        sb.appendLine("| App Version | `v${deviceInfo.appVersionName}` (versionCode `${deviceInfo.appVersionCode}`) |")
        sb.appendLine("| Inference Runtime | `${deviceInfo.inferenceRuntime}` |")
        sb.appendLine("| Execution Backend & Threads | `${deviceInfo.executionBackend}`, `${deviceInfo.threadCount}` CPU threads |")
        sb.appendLine("| Model Source & Size | `${deviceInfo.modelSource}` (`${fmt2(deviceInfo.modelSizeMb)} MB`) |")
        sb.appendLine("| Tensor Shapes | Input `${deviceInfo.inputTensorShape}`, Features `${deviceInfo.featureOutputShape}`, Spatial `${deviceInfo.spatialMapOutputShape}` |")
        sb.appendLine("| Classifier Strategy | `Linear SVM (${deviceInfo.classifierStrategy})` |")
        sb.appendLine("| Network Disabled During Test | `${deviceInfo.networkDisabledDuringTest}` (Airplane Mode: `${deviceInfo.airplaneModeEnabled}`, Connected: `${deviceInfo.networkConnected}`, Transports: `${deviceInfo.activeNetworkTransports.ifEmpty { listOf("NONE") }.joinToString(", ")}`) |")
        sb.appendLine()
        sb.appendLine("## 3. Cold Initialization Breakdown (Single Measurement)")
        sb.appendLine()
        sb.appendLine("| Component | Latency (ms) |")
        sb.appendLine("| --- | ---: |")
        sb.appendLine("| LiteRT FP16 MobileNetV2 Interpreter Init | ${fmt4(coldInit.tfliteInterpreterInitMs)} |")
        sb.appendLine("| StandardScaler JSON Load | ${fmt4(coldInit.scalerLoadMs)} |")
        sb.appendLine("| Linear SVM JSON Load | ${fmt4(coldInit.svmLoadMs)} |")
        sb.appendLine("| **Total Cold Initialization** | **${fmt4(coldInit.totalColdInitMs)}** |")
        sb.appendLine()
        sb.appendLine("## 4. Stage-Wise Latency Summary (Milliseconds)")
        sb.appendLine()
        sb.appendLine("| Pipeline Stage | N | Mean (ms) | Median (ms) | Std Dev (ms) | Min (ms) | Max (ms) | P90 (ms) | P95 (ms) | P99 (ms) |")
        sb.appendLine("| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |")
        for (s in stageSummaries) {
            sb.appendLine(
                "| ${s.stageLabel} | ${s.sampleCount} | ${fmt4(s.meanMs)} | ${fmt4(s.medianMs)} | " +
                    "${fmt4(s.stdDevMs)} | ${fmt4(s.minMs)} | ${fmt4(s.maxMs)} | ${fmt4(s.p90Ms)} | " +
                    "${fmt4(s.p95Ms)} | ${fmt4(s.p99Ms)} |"
            )
        }
        sb.appendLine()
        sb.appendLine("### Stage Definitions")
        sb.appendLine("- **Model-only inference** = MobileNetV2 feature extraction + StandardScaler transformation + Linear SVM classification.")
        sb.appendLine("- **Complete assessment processing** = Image quality assessment + Image preprocessing + MobileNetV2 feature extraction + StandardScaler transformation + Linear SVM classification + SVM-weighted CAM generation.")
        return sb.toString()
    }

    internal fun buildDeviceInfoJson(info: DeviceRuntimeInfo): JSONObject {
        return JSONObject().apply {
            put("captured_at_utc", info.capturedAtIsoUtc)
            put("app_version_name", info.appVersionName)
            put("app_version_code", info.appVersionCode)
            put("application_id", info.applicationId)
            put(
                "device",
                JSONObject().apply {
                    put("manufacturer", info.manufacturer)
                    put("brand", info.brand)
                    put("model", info.model)
                    put("device", info.device)
                    put("hardware", info.hardware)
                    put("soc_model", info.socModel)
                    put("primary_abi", info.primaryAbi)
                    put("supported_abis", JSONArray(info.supportedAbis))
                    put("cpu_cores", info.cpuCores)
                    put("total_ram_bytes", info.totalRamBytes)
                    put("total_ram_gb", info.totalRamGb)
                    put("available_ram_bytes", info.availableRamBytes)
                    put("available_ram_gb", info.availableRamGb)
                }
            )
            put(
                "os",
                JSONObject().apply {
                    put("android_version", info.androidVersion)
                    put("sdk_int", info.sdkInt)
                    put("security_patch", info.securityPatch)
                }
            )
            put(
                "runtime",
                JSONObject().apply {
                    put("inference_runtime", info.inferenceRuntime)
                    put("execution_backend", info.executionBackend)
                    put("thread_count", info.threadCount)
                    put("batch_size", info.batchSize)
                    put("model_asset_path", info.modelAssetPath)
                    put("model_source", info.modelSource)
                    put("model_size_bytes", info.modelSizeBytes)
                    put("model_size_mb", info.modelSizeMb)
                    put("input_tensor_shape", info.inputTensorShape)
                    put("feature_output_shape", info.featureOutputShape)
                    put("spatial_map_output_shape", info.spatialMapOutputShape)
                    put("classifier_strategy", info.classifierStrategy)
                }
            )
            put(
                "connectivity",
                JSONObject().apply {
                    put("network_disabled_during_test", info.networkDisabledDuringTest)
                    put("airplane_mode_enabled", info.airplaneModeEnabled)
                    put("network_connected", info.networkConnected)
                    put("wifi_connected", info.wifiConnected)
                    put("cellular_connected", info.cellularConnected)
                    put("active_network_transports", JSONArray(info.activeNetworkTransports))
                }
            )
        }
    }

    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
    private fun fmt4(v: Double): String = String.format(Locale.US, "%.4f", v)
    private fun fmt6(v: Double): String = String.format(Locale.US, "%.6f", v)

    companion object {
        const val EXPORT_SUBDIR = "research_exports"
        const val FILE_BENCHMARK_RAW_CSV = "android_benchmark_raw.csv"
        const val FILE_BENCHMARK_SUMMARY_MD = "android_benchmark_summary.md"
        const val FILE_DEVICE_INFO_JSON = "android_device_information.json"
        const val FILE_PREDICTION_EQUIVALENCE_JSON = "android_prediction_equivalence.json"
    }
}
