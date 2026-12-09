package com.guavacare.ai.research

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import com.guavacare.ai.ai.explainability.ExplanationMethodType
import com.guavacare.ai.core.constants.ModelConstants
import com.guavacare.ai.domain.model.GuavaLeafClass
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Exports, verifies, restores, and shares measured on-device benchmark and
 * prediction-equivalence files inside `cacheDir/research_exports/`.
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

        writeTextAtomically(rawCsv, buildRawCsv(samples))
        writeTextAtomically(
            summaryMd,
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
            )
        )
        writeTextAtomically(deviceJson, buildDeviceInfoJson(deviceInfo).toString(2))

        Log.i(
            TAG,
            "Exported benchmark files: rawCsv=${rawCsv.length()}B, summaryMd=${summaryMd.length()}B, deviceJson=${deviceJson.length()}B"
        )

        return BenchmarkExportArtifacts(
            rawCsvFile = rawCsv,
            summaryMarkdownFile = summaryMd,
            deviceInfoJsonFile = deviceJson
        )
    }

    fun exportPredictionEquivalence(
        generatedAtIsoUtc: String,
        deviceInfo: DeviceRuntimeInfo,
        samples: List<EquivalenceSampleResult>,
        diagnosticIncludeSpatialMap: Boolean = false
    ): Pair<File, File> {
        val equivalenceFile = File(exportDir, FILE_PREDICTION_EQUIVALENCE_JSON)
        val deviceJsonFile = File(exportDir, FILE_DEVICE_INFO_JSON)

        val root = JSONObject().apply {
            put("schema_version", "2.0")
            put("model_version", ModelConstants.MODEL_VERSION_LABEL)
            put("model_asset_path", ModelConstants.TFLITE_MODEL_ASSET_PATH)
            put("generated_at_utc", generatedAtIsoUtc)
            put("purpose", "Android-vs-Colab numerical prediction equivalence verification (v4.1 conv-map + calibrated confidence)")
            put(
                "feature_extraction_mode",
                if (diagnosticIncludeSpatialMap) {
                    "conv_map_7x7_gap_retain_spatial"
                } else {
                    "conv_map_7x7_global_average_pooling"
                }
            )
            put("diagnostic_include_spatial_map", diagnosticIncludeSpatialMap)
            put("device_information", buildDeviceInfoJson(deviceInfo))
            put("sample_count", samples.size)
            put(
                "samples",
                JSONArray().apply {
                    samples.forEach { sample ->
                        require(sample.featureVector.size == EXPECTED_FEATURE_DIMENSION) {
                            "Sample '${sample.sourceName}' feature_vector length is ${sample.featureVector.size}; expected $EXPECTED_FEATURE_DIMENSION."
                        }
                        require(sample.standardizedFeatures.size == EXPECTED_FEATURE_DIMENSION) {
                            "Sample '${sample.sourceName}' standardized_features length is ${sample.standardizedFeatures.size}; expected $EXPECTED_FEATURE_DIMENSION."
                        }
                        require(sample.pairwiseScores.size == EXPECTED_PAIRWISE_COUNT) {
                            "Sample '${sample.sourceName}' pairwise_svm_scores length is ${sample.pairwiseScores.size}; expected $EXPECTED_PAIRWISE_COUNT."
                        }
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
                                put("decision_score", requireFiniteDouble("decision_score", sample.decisionScore.toDouble()))
                                put("margin_to_runner_up", requireFiniteDouble("margin_to_runner_up", sample.marginToRunnerUp.toDouble()))
                                put("multiclass_strategy", sample.multiclassStrategy.name)
                                put("is_low_margin_uncertain", sample.isLowMarginUncertain)
                                put("calibrated_confidence", safeFiniteDouble(sample.calibratedConfidence.toDouble()))
                                put("is_rejected", sample.isRejected)
                                put("reject_threshold", safeFiniteDouble(sample.rejectThreshold.toDouble()))
                                put("temperature", safeFiniteDouble(sample.temperature.toDouble()))
                                put(
                                    "class_probabilities",
                                    JSONObject().apply {
                                        sample.classProbabilities.forEach { (leafClass, prob) ->
                                            put(leafClass.canonicalName, safeFiniteDouble(prob.toDouble()))
                                        }
                                    }
                                )
                                put("inference_only_ms", safeNonNegativeDouble(sample.inferenceOnlyMs))
                                put(
                                    "quality_report",
                                    JSONObject().apply {
                                        put("is_valid", sample.qualityValid)
                                        put("is_non_leaf", sample.qualityNonLeaf)
                                        put("blur_variance", safeFiniteDouble(sample.qualityBlurVariance))
                                        put("mean_luminance", safeFiniteDouble(sample.qualityMeanLuminance))
                                        put("foliage_ratio", safeFiniteDouble(sample.qualityFoliageRatio.toDouble()))
                                    }
                                )
                                put(
                                    "aggregated_class_scores",
                                    JSONObject().apply {
                                        sample.aggregatedClassScores.forEach { (leafClass, score) ->
                                            put(
                                                leafClass.canonicalName,
                                                requireFiniteDouble("aggregated_score[${leafClass.canonicalName}]", score.toDouble())
                                            )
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
                                                    put(
                                                        "raw_score",
                                                        requireFiniteDouble("pairwise_score[${pair.pairIndex}]", pair.rawScore.toDouble())
                                                    )
                                                }
                                            )
                                        }
                                    }
                                )
                                put(
                                    "feature_vector",
                                    JSONArray().apply {
                                        sample.featureVector.forEachIndexed { idx, v ->
                                            put(requireFiniteDouble("feature_vector[$idx]", v.toDouble()))
                                        }
                                    }
                                )
                                put(
                                    "standardized_features",
                                    JSONArray().apply {
                                        sample.standardizedFeatures.forEachIndexed { idx, v ->
                                            put(requireFiniteDouble("standardized_features[$idx]", v.toDouble()))
                                        }
                                    }
                                )
                            }
                        )
                    }
                }
            )
        }

        writeTextAtomically(equivalenceFile, root.toString(2))
        // Preserve already-collected Test 1 latency benchmark artifacts for the CURRENT model.
        // Overwrite android_device_information.json if missing, empty, or generated by an older model.
        val existingMatchesCurrentModel = deviceJsonFile.exists() &&
            deviceJsonFile.length() > 0L &&
            isDeviceInfoMatchingCurrentModel(deviceJsonFile)
        if (!existingMatchesCurrentModel) {
            writeTextAtomically(deviceJsonFile, buildDeviceInfoJson(deviceInfo).toString(2))
            Log.i(TAG, "Wrote android_device_information.json alongside prediction equivalence export (${deviceJsonFile.length()}B)")
        } else {
            Log.i(TAG, "Preserved existing current-model android_device_information.json (${deviceJsonFile.length()}B) without overwriting.")
        }
        Log.i(
            TAG,
            "Exported prediction equivalence JSON: file=${equivalenceFile.length()}B, samples=${samples.size}, diagnosticSpatial=$diagnosticIncludeSpatialMap"
        )
        return equivalenceFile to deviceJsonFile
    }

    /**
     * Verifies that `android_benchmark_raw.csv` exists, contains the expected CSV header,
     * has exactly `expectedRuns` valid measured rows (`1..expectedRuns`), and has finite
     * non-negative latency values for all 8 per-run timing columns.
     */
    fun verifyRawCsv(
        rawCsvFile: File = File(exportDir, FILE_BENCHMARK_RAW_CSV),
        expectedRuns: Int = ResearchBenchmarkRunner.DEFAULT_MEASURED_RUNS
    ): CsvVerificationResult {
        if (!rawCsvFile.exists() || rawCsvFile.length() <= 0L) {
            return CsvVerificationResult(
                isValid = false,
                verifiedRowCount = 0,
                expectedRowCount = expectedRuns,
                errorDetail = "Raw CSV file '${rawCsvFile.name}' is missing or empty."
            )
        }
        return runCatching {
            val lines = rawCsvFile.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
            if (lines.isEmpty()) {
                return CsvVerificationResult(false, 0, expectedRuns, "Raw CSV file has no lines.")
            }
            val header = lines.first().trim()
            if (!header.startsWith("run_index,") || !header.contains("complete_assessment_ms")) {
                return CsvVerificationResult(false, 0, expectedRuns, "Raw CSV header is invalid.")
            }
            val dataLines = lines.drop(1)
            var validRows = 0
            for ((idx, line) in dataLines.withIndex()) {
                val sample = parseCsvRow(line)
                    ?: return CsvVerificationResult(
                        isValid = false,
                        verifiedRowCount = validRows,
                        expectedRowCount = expectedRuns,
                        errorDetail = "Malformed CSV row at line ${idx + 2}."
                    )
                if (sample.runIndex != idx + 1) {
                    return CsvVerificationResult(
                        isValid = false,
                        verifiedRowCount = validRows,
                        expectedRowCount = expectedRuns,
                        errorDetail = "Unexpected run_index=${sample.runIndex} at row ${idx + 1}."
                    )
                }
                validRows++
            }
            if (validRows != expectedRuns) {
                return CsvVerificationResult(
                    isValid = false,
                    verifiedRowCount = validRows,
                    expectedRowCount = expectedRuns,
                    errorDetail = "Expected $expectedRuns measured rows in ${rawCsvFile.name}, found $validRows."
                )
            }
            CsvVerificationResult(
                isValid = true,
                verifiedRowCount = validRows,
                expectedRowCount = expectedRuns
            )
        }.getOrElse { err ->
            Log.e(TAG, "CSV verification failed", err)
            CsvVerificationResult(
                isValid = false,
                verifiedRowCount = 0,
                expectedRowCount = expectedRuns,
                errorDetail = err.message ?: "Unable to verify raw CSV."
            )
        }
    }

    /**
     * Verifies `android_prediction_equivalence.json` parses cleanly, contains all expected samples,
     * and preserves complete 1,280-D raw/standardized vectors, 10 finite pairwise SVM scores,
     * predicted classes, and SHA-256 source image hashes.
     */
    fun verifyEquivalenceJson(
        equivalenceFile: File = File(exportDir, FILE_PREDICTION_EQUIVALENCE_JSON),
        expectedSampleCount: Int
    ): Boolean {
        if (!equivalenceFile.exists() || equivalenceFile.length() <= 0L) return false
        return runCatching {
            val root = JSONObject(equivalenceFile.readText(Charsets.UTF_8))
            val samples = root.getJSONArray("samples")
            if (samples.length() != expectedSampleCount) return false
            for (i in 0 until samples.length()) {
                val obj = samples.getJSONObject(i)
                val predicted = obj.optString("predicted_class", "")
                val sha = obj.optString("sha256", "")
                val decision = obj.optDouble("decision_score", Double.NaN)
                val margin = obj.optDouble("margin_to_runner_up", Double.NaN)
                val rawFeats = obj.optJSONArray("feature_vector") ?: return false
                val scaledFeats = obj.optJSONArray("standardized_features") ?: return false
                val pairwise = obj.optJSONArray("pairwise_svm_scores") ?: return false

                if (predicted.isBlank() || sha.isBlank()) return false
                if (!decision.isFinite() || !margin.isFinite()) return false
                if (rawFeats.length() != EXPECTED_FEATURE_DIMENSION) return false
                if (scaledFeats.length() != EXPECTED_FEATURE_DIMENSION) return false
                if (pairwise.length() != EXPECTED_PAIRWISE_COUNT) return false

                for (j in 0 until rawFeats.length()) {
                    if (!rawFeats.optDouble(j, Double.NaN).isFinite()) return false
                    if (!scaledFeats.optDouble(j, Double.NaN).isFinite()) return false
                }
                for (p in 0 until pairwise.length()) {
                    val score = pairwise.getJSONObject(p).optDouble("raw_score", Double.NaN)
                    if (!score.isFinite()) return false
                }
            }
            true
        }.getOrElse { err ->
            Log.e(TAG, "Equivalence JSON verification failed", err)
            false
        }
    }

    /**
     * Restores the previously exported benchmark session directly from the three persisted files
     * (`android_benchmark_raw.csv`, `android_benchmark_summary.md`, `android_device_information.json`)
     * without modifying or deleting any existing evidence on disk.
     */
    fun restoreLastBenchmarkSession(
        fallbackDeviceInfo: DeviceRuntimeInfo
    ): BenchmarkSessionResult? {
        val rawCsv = File(exportDir, FILE_BENCHMARK_RAW_CSV)
        val summaryMd = File(exportDir, FILE_BENCHMARK_SUMMARY_MD)
        val deviceJson = File(exportDir, FILE_DEVICE_INFO_JSON)
        if (!rawCsv.exists() || rawCsv.length() <= 0L) return null

        return runCatching {
            val lines = rawCsv.readLines(Charsets.UTF_8).filter { it.isNotBlank() }
            if (lines.size < 2) return null
            val samples = lines.drop(1).mapNotNull { parseCsvRow(it) }
            if (samples.isEmpty()) return null

            if (deviceJson.exists() && deviceJson.length() > 0L && !isDeviceInfoMatchingCurrentModel(deviceJson)) {
                Log.i(TAG, "Skipping restore of latency benchmark generated by an older model.")
                return null
            }

            val restoredDeviceInfo = if (deviceJson.exists() && deviceJson.length() > 0L) {
                parseDeviceInfoJson(JSONObject(deviceJson.readText(Charsets.UTF_8)), fallbackDeviceInfo)
            } else {
                fallbackDeviceInfo
            }

            val mdText = if (summaryMd.exists() && summaryMd.length() > 0L) {
                summaryMd.readText(Charsets.UTF_8)
            } else {
                ""
            }

            val sessionId = extractMarkdownField(mdText, "Session ID") ?: "restored_session"
            val startedAt = extractMarkdownField(mdText, "Started (UTC)") ?: restoredDeviceInfo.capturedAtIsoUtc
            val completedAt = extractMarkdownField(mdText, "Completed (UTC)") ?: restoredDeviceInfo.capturedAtIsoUtc
            val inputField = extractMarkdownField(mdText, "Fixed Input Image") ?: "Restored benchmark image"
            val (inputLabel, inputWidth, inputHeight) = parseInputLabelAndSize(inputField)
            val inputSha256 = extractMarkdownField(mdText, "Input Image SHA-256")?.takeUnless { it == "N/A" }
            val warmupRuns = extractMarkdownField(mdText, "Warm-up Runs (Discarded)")?.toIntOrNull()
                ?: ResearchBenchmarkRunner.DEFAULT_WARMUP_RUNS
            val batchSize = extractMarkdownField(mdText, "Batch Size")?.toIntOrNull()
                ?: ResearchBenchmarkRunner.BENCHMARK_BATCH_SIZE

            val tfliteInitMs = extractMarkdownLatencyMs(mdText, "LiteRT FP16 MobileNetV2 Interpreter Init") ?: 0.0
            val scalerLoadMs = extractMarkdownLatencyMs(mdText, "StandardScaler JSON Load") ?: 0.0
            val svmLoadMs = extractMarkdownLatencyMs(mdText, "Linear SVM JSON Load") ?: 0.0
            val totalColdInitMs = extractMarkdownLatencyMs(mdText, "**Total Cold Initialization**")
                ?: (tfliteInitMs + scalerLoadMs + svmLoadMs)

            val coldInit = ColdInitMetrics(
                tfliteInterpreterInitMs = tfliteInitMs,
                scalerLoadMs = scalerLoadMs,
                svmLoadMs = svmLoadMs,
                totalColdInitMs = totalColdInitMs
            )

            val stageSummaries = buildStageSummaries(coldInit = coldInit, samples = samples)

            Log.i(
                TAG,
                "Restored benchmark session '$sessionId' from disk (${samples.size} rows, coldInit=${fmt2(totalColdInitMs)}ms)"
            )

            BenchmarkSessionResult(
                sessionId = sessionId,
                startedAtIsoUtc = startedAt,
                completedAtIsoUtc = completedAt,
                inputLabel = inputLabel,
                inputWidth = inputWidth,
                inputHeight = inputHeight,
                inputSha256 = inputSha256,
                warmupRuns = warmupRuns,
                measuredRuns = samples.size,
                batchSize = batchSize,
                deviceInfo = restoredDeviceInfo,
                coldInit = coldInit,
                samples = samples,
                stageSummaries = stageSummaries,
                exportedFiles = BenchmarkExportArtifacts(
                    rawCsvFile = rawCsv,
                    summaryMarkdownFile = summaryMd,
                    deviceInfoJsonFile = deviceJson
                ),
                csvVerifiedRows = samples.size,
                isRestoredFromDisk = true
            )
        }.onFailure { err ->
            Log.e(TAG, "Failed to restore previous benchmark session from disk", err)
        }.getOrNull()
    }

    /**
     * Restores a lightweight display summary of `android_prediction_equivalence.json`
     * after app restart without retaining large 1,280-D arrays in memory.
     */
    fun restoreLastEquivalenceSummary(): SafeEquivalenceDisplayModel? {
        val equivalenceFile = File(exportDir, FILE_PREDICTION_EQUIVALENCE_JSON)
        if (!equivalenceFile.exists() || equivalenceFile.length() <= 0L) return null

        return runCatching {
            val root = JSONObject(equivalenceFile.readText(Charsets.UTF_8))
            val savedModelPath = root.optString("model_asset_path", "").ifBlank {
                root.optJSONObject("device_information")
                    ?.optJSONObject("runtime")
                    ?.optString("model_asset_path", "")
                    .orEmpty()
            }
            if (savedModelPath.isNotBlank() && savedModelPath != ModelConstants.TFLITE_MODEL_ASSET_PATH) {
                Log.i(TAG, "Skipping restore of equivalence summary generated by older model '$savedModelPath'.")
                return null
            }

            val generatedAt = root.optString("generated_at_utc", "")
            val diagnosticSpatial = root.optBoolean("diagnostic_include_spatial_map", false)
            val arr = root.optJSONArray("samples") ?: return null
            if (arr.length() == 0) return null

            val rows = ArrayList<EquivalenceDisplayRow>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val sourceName = obj.optString("source_name", "Sample ${i + 1}")
                val w = obj.optInt("input_width", 0)
                val h = obj.optInt("input_height", 0)
                val predicted = obj.optString("predicted_class", "Unknown")
                val score = obj.optDouble("decision_score", Double.NaN)
                val margin = obj.optDouble("margin_to_runner_up", Double.NaN)
                val featureCount = obj.optJSONArray("feature_vector")?.length() ?: 0
                val pairwiseCount = obj.optJSONArray("pairwise_svm_scores")?.length() ?: 0
                val sha = obj.optString("sha256", "").takeIf { it != "null" }.orEmpty()
                val calConf = obj.optDouble("calibrated_confidence", Double.NaN)
                val isRej = obj.optBoolean("is_rejected", false)
                rows += EquivalenceDisplayRow(
                    sourceName = sourceName,
                    dimensionsLabel = "${w}x${h}",
                    predictedClassName = predicted,
                    decisionScoreFormatted = if (score.isFinite()) fmt4(score) else "N/A",
                    marginFormatted = if (margin.isFinite()) fmt4(margin) else "N/A",
                    featureCount = featureCount,
                    pairwiseCount = pairwiseCount,
                    sha256Short = if (sha.length >= 12) sha.take(12) else sha,
                    calibratedConfidenceFormatted = if (calConf.isFinite() && calConf > 0.0) {
                        String.format(Locale.US, "%.1f%%", calConf * 100.0)
                    } else {
                        "N/A"
                    },
                    isRejected = isRej
                )
            }
            Log.i(TAG, "Restored prediction equivalence summary from disk (${rows.size} samples)")
            SafeEquivalenceDisplayModel(
                generatedAtIsoUtc = generatedAt,
                sampleCount = rows.size,
                isRestoredFromDisk = true,
                rows = rows,
                diagnosticIncludeSpatialMap = diagnosticSpatial
            )
        }.onFailure { err ->
            Log.e(TAG, "Failed to restore prediction equivalence summary from disk", err)
        }.getOrNull()
    }

    /**
     * Purges cached export files generated by an older model (e.g. v3.x / v4.0) so stale
     * pre-v4.1 benchmark or equivalence outputs never remain stuck in Research Benchmark Lab.
     */
    fun purgeStaleModelExportsIfNeeded(): Boolean {
        var purgedAny = false
        val deviceJson = File(exportDir, FILE_DEVICE_INFO_JSON)
        if (deviceJson.exists() && deviceJson.length() > 0L && !isDeviceInfoMatchingCurrentModel(deviceJson)) {
            listOf(
                FILE_BENCHMARK_RAW_CSV,
                FILE_BENCHMARK_SUMMARY_MD,
                FILE_DEVICE_INFO_JSON
            ).forEach { name ->
                val f = File(exportDir, name)
                if (f.exists() && f.delete()) purgedAny = true
            }
        }
        val equivFile = File(exportDir, FILE_PREDICTION_EQUIVALENCE_JSON)
        if (equivFile.exists() && equivFile.length() > 0L) {
            val matchesCurrent = runCatching {
                val root = JSONObject(equivFile.readText(Charsets.UTF_8))
                val savedModelPath = root.optString("model_asset_path", "").ifBlank {
                    root.optJSONObject("device_information")
                        ?.optJSONObject("runtime")
                        ?.optString("model_asset_path", "")
                        .orEmpty()
                }
                savedModelPath == ModelConstants.TFLITE_MODEL_ASSET_PATH
            }.getOrDefault(false)
            if (!matchesCurrent && equivFile.delete()) {
                purgedAny = true
            }
        }
        if (purgedAny) {
            Log.i(TAG, "Purged stale pre-v4.1 cached research exports from ${exportDir.absolutePath}")
        }
        return purgedAny
    }

    /**
     * Deletes all saved research export files from `cacheDir/research_exports/`.
     */
    fun clearAllExports(): Int {
        var deleted = 0
        listOf(
            FILE_BENCHMARK_RAW_CSV,
            FILE_BENCHMARK_SUMMARY_MD,
            FILE_DEVICE_INFO_JSON,
            FILE_PREDICTION_EQUIVALENCE_JSON
        ).forEach { name ->
            val file = File(exportDir, name)
            if (file.exists() && file.delete()) {
                deleted++
            }
        }
        return deleted
    }

    private fun isDeviceInfoMatchingCurrentModel(deviceJson: File): Boolean {
        return runCatching {
            val root = JSONObject(deviceJson.readText(Charsets.UTF_8))
            val savedModelPath = root.optJSONObject("runtime")?.optString("model_asset_path", "").orEmpty()
            savedModelPath == ModelConstants.TFLITE_MODEL_ASSET_PATH
        }.getOrDefault(false)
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

    private fun writeTextAtomically(target: File, content: String) {
        val parent = target.parentFile ?: exportDir
        if (!parent.exists()) parent.mkdirs()
        val tempFile = File(parent, "${target.name}.tmp")
        try {
            tempFile.writeText(content, Charsets.UTF_8)
            if (target.exists() && !tempFile.renameTo(target)) {
                // Fallback if renameTo over existing file fails on certain Android filesystems
                tempFile.copyTo(target, overwrite = true)
                tempFile.delete()
            } else if (!target.exists() && !tempFile.renameTo(target)) {
                throw IOException("Failed to finalize export file '${target.name}'.")
            }
        } catch (t: Throwable) {
            runCatching { if (tempFile.exists()) tempFile.delete() }
            throw t
        }
    }

    private fun parseCsvRow(line: String): BenchmarkRunSample? {
        val cols = line.split(',')
        if (cols.size < 13) return null
        val runIndex = cols[0].trim().toIntOrNull() ?: return null
        val qMs = cols[1].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val preMs = cols[2].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val featMs = cols[3].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val scalerMs = cols[4].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val svmMs = cols[5].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val camMs = cols[6].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val modelOnlyMs = cols[7].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val completeMs = cols[8].trim().toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
        val predictedClass = GuavaLeafClass.fromLabel(cols[9].trim())
        val decisionScore = cols[10].trim().toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val margin = cols[11].trim().toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        val method = runCatching { ExplanationMethodType.valueOf(cols[12].trim()) }
            .getOrDefault(ExplanationMethodType.SVM_WEIGHTED_FEATURE_MAP_CAM)
        val calConf = cols.getOrNull(13)?.trim()?.toFloatOrNull()?.takeIf { it.isFinite() } ?: 0f
        val isRejected = cols.getOrNull(14)?.trim()?.toBooleanStrictOrNull() ?: false

        return BenchmarkRunSample(
            runIndex = runIndex,
            qualityAssessmentMs = qMs,
            preprocessingMs = preMs,
            featureExtractionMs = featMs,
            standardScalerMs = scalerMs,
            linearSvmMs = svmMs,
            svmWeightedCamMs = camMs,
            modelOnlyInferenceMs = modelOnlyMs,
            completeAssessmentMs = completeMs,
            predictedClass = predictedClass,
            decisionScore = decisionScore,
            marginToRunnerUp = margin,
            explainabilityMethod = method,
            calibratedConfidence = calConf,
            isRejected = isRejected
        )
    }

    private fun parseDeviceInfoJson(root: JSONObject, fallback: DeviceRuntimeInfo): DeviceRuntimeInfo {
        val device = root.optJSONObject("device")
        val os = root.optJSONObject("os")
        val runtime = root.optJSONObject("runtime")
        val connectivity = root.optJSONObject("connectivity")

        val abis = mutableListOf<String>()
        device?.optJSONArray("supported_abis")?.let { arr ->
            for (i in 0 until arr.length()) abis += arr.optString(i)
        }
        val transports = mutableListOf<String>()
        connectivity?.optJSONArray("active_network_transports")?.let { arr ->
            for (i in 0 until arr.length()) transports += arr.optString(i)
        }

        return fallback.copy(
            capturedAtIsoUtc = root.optString("captured_at_utc", fallback.capturedAtIsoUtc),
            appVersionName = root.optString("app_version_name", fallback.appVersionName),
            appVersionCode = root.optInt("app_version_code", fallback.appVersionCode),
            applicationId = root.optString("application_id", fallback.applicationId),
            manufacturer = device?.optString("manufacturer", fallback.manufacturer) ?: fallback.manufacturer,
            brand = device?.optString("brand", fallback.brand) ?: fallback.brand,
            model = device?.optString("model", fallback.model) ?: fallback.model,
            device = device?.optString("device", fallback.device) ?: fallback.device,
            hardware = device?.optString("hardware", fallback.hardware) ?: fallback.hardware,
            socModel = device?.optString("soc_model", fallback.socModel) ?: fallback.socModel,
            primaryAbi = device?.optString("primary_abi", fallback.primaryAbi) ?: fallback.primaryAbi,
            supportedAbis = abis.ifEmpty { fallback.supportedAbis },
            cpuCores = device?.optInt("cpu_cores", fallback.cpuCores) ?: fallback.cpuCores,
            totalRamBytes = device?.optLong("total_ram_bytes", fallback.totalRamBytes) ?: fallback.totalRamBytes,
            availableRamBytes = device?.optLong("available_ram_bytes", fallback.availableRamBytes) ?: fallback.availableRamBytes,
            androidVersion = os?.optString("android_version", fallback.androidVersion) ?: fallback.androidVersion,
            sdkInt = os?.optInt("sdk_int", fallback.sdkInt) ?: fallback.sdkInt,
            securityPatch = os?.optString("security_patch", fallback.securityPatch) ?: fallback.securityPatch,
            inferenceRuntime = runtime?.optString("inference_runtime", fallback.inferenceRuntime) ?: fallback.inferenceRuntime,
            executionBackend = runtime?.optString("execution_backend", fallback.executionBackend) ?: fallback.executionBackend,
            threadCount = runtime?.optInt("thread_count", fallback.threadCount) ?: fallback.threadCount,
            batchSize = runtime?.optInt("batch_size", fallback.batchSize) ?: fallback.batchSize,
            modelAssetPath = runtime?.optString("model_asset_path", fallback.modelAssetPath) ?: fallback.modelAssetPath,
            modelSource = runtime?.optString("model_source", fallback.modelSource) ?: fallback.modelSource,
            modelSizeBytes = runtime?.optLong("model_size_bytes", fallback.modelSizeBytes) ?: fallback.modelSizeBytes,
            inputTensorShape = runtime?.optString("input_tensor_shape", fallback.inputTensorShape) ?: fallback.inputTensorShape,
            featureOutputShape = runtime?.optString("feature_output_shape", fallback.featureOutputShape) ?: fallback.featureOutputShape,
            spatialMapOutputShape = runtime?.optString("spatial_map_output_shape", fallback.spatialMapOutputShape) ?: fallback.spatialMapOutputShape,
            classifierStrategy = runtime?.optString("classifier_strategy", fallback.classifierStrategy) ?: fallback.classifierStrategy,
            networkDisabledDuringTest = connectivity?.optBoolean("network_disabled_during_test", fallback.networkDisabledDuringTest)
                ?: fallback.networkDisabledDuringTest,
            airplaneModeEnabled = connectivity?.optBoolean("airplane_mode_enabled", fallback.airplaneModeEnabled)
                ?: fallback.airplaneModeEnabled,
            networkConnected = connectivity?.optBoolean("network_connected", fallback.networkConnected)
                ?: fallback.networkConnected,
            wifiConnected = connectivity?.optBoolean("wifi_connected", fallback.wifiConnected)
                ?: fallback.wifiConnected,
            cellularConnected = connectivity?.optBoolean("cellular_connected", fallback.cellularConnected)
                ?: fallback.cellularConnected,
            activeNetworkTransports = transports
        )
    }

    private fun extractMarkdownField(markdown: String, key: String): String? {
        if (markdown.isBlank()) return null
        val prefix = "| $key |"
        val line = markdown.lineSequence().firstOrNull { it.trim().startsWith(prefix) } ?: return null
        val rawValue = line.trim().removePrefix(prefix).trim().removeSuffix("|").trim()
        return rawValue.removeSurrounding("`").trim().ifBlank { null }
    }

    private fun extractMarkdownLatencyMs(markdown: String, label: String): Double? {
        val raw = extractMarkdownField(markdown, label) ?: return null
        val cleaned = raw.replace("**", "").trim()
        return cleaned.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    private fun parseInputLabelAndSize(raw: String): Triple<String, Int, Int> {
        val regex = Regex("""`?([^`]+?)`?\s*\((\d+)x(\d+)\s*px\)""")
        val match = regex.find(raw)
        return if (match != null) {
            Triple(
                match.groupValues[1].trim(),
                match.groupValues[2].toIntOrNull() ?: 224,
                match.groupValues[3].toIntOrNull() ?: 224
            )
        } else {
            Triple(raw.replace("`", "").trim(), 224, 224)
        }
    }

    private fun buildRawCsv(samples: List<BenchmarkRunSample>): String {
        val sb = StringBuilder()
        sb.appendLine(
            "run_index,quality_assessment_ms,preprocessing_ms,mobilenetv2_feature_extraction_ms," +
                "standard_scaler_ms,linear_svm_ms,svm_weighted_cam_ms,model_only_inference_ms," +
                "complete_assessment_ms,predicted_class,decision_score,margin_to_runner_up,explainability_method," +
                "calibrated_confidence,is_rejected"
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
                .append(s.explainabilityMethod.name).append(',')
                .append(fmt6(s.calibratedConfidence.toDouble())).append(',')
                .append(s.isRejected)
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

    private fun requireFiniteDouble(fieldName: String, value: Double): Double {
        if (!value.isFinite()) {
            throw IllegalStateException("Non-finite numeric value for '$fieldName': $value")
        }
        return value
    }

    private fun safeFiniteDouble(value: Double): Double = if (value.isFinite()) value else 0.0
    private fun safeNonNegativeDouble(value: Double): Double = if (value.isFinite() && value >= 0.0) value else 0.0

    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
    private fun fmt4(v: Double): String = String.format(Locale.US, "%.4f", v)
    private fun fmt6(v: Double): String = String.format(Locale.US, "%.6f", v)

    companion object {
        const val TAG = "GuavaBenchmarkLab"
        const val EXPORT_SUBDIR = "research_exports"
        const val EXPECTED_FEATURE_DIMENSION = 1280
        const val EXPECTED_PAIRWISE_COUNT = 10
        const val FILE_BENCHMARK_RAW_CSV = "android_benchmark_raw.csv"
        const val FILE_BENCHMARK_SUMMARY_MD = "android_benchmark_summary.md"
        const val FILE_DEVICE_INFO_JSON = "android_device_information.json"
        const val FILE_PREDICTION_EQUIVALENCE_JSON = "android_prediction_equivalence.json"

        fun buildStageSummaries(
            coldInit: ColdInitMetrics,
            samples: List<BenchmarkRunSample>
        ): List<StageLatencySummary> = listOf(
            LatencyStatsCalculator.summarize(
                stageKey = "cold_initialization",
                stageLabel = "Cold initialization",
                valuesMs = listOf(coldInit.totalColdInitMs)
            ),
            LatencyStatsCalculator.summarize(
                stageKey = "image_quality_assessment",
                stageLabel = "Image quality assessment",
                valuesMs = samples.map { it.qualityAssessmentMs }
            ),
            LatencyStatsCalculator.summarize(
                stageKey = "image_preprocessing",
                stageLabel = "Image preprocessing",
                valuesMs = samples.map { it.preprocessingMs }
            ),
            LatencyStatsCalculator.summarize(
                stageKey = "mobilenetv2_feature_extraction",
                stageLabel = "MobileNetV2 feature extraction",
                valuesMs = samples.map { it.featureExtractionMs }
            ),
            LatencyStatsCalculator.summarize(
                stageKey = "standard_scaler",
                stageLabel = "StandardScaler transformation",
                valuesMs = samples.map { it.standardScalerMs }
            ),
            LatencyStatsCalculator.summarize(
                stageKey = "linear_svm_classification",
                stageLabel = "Linear SVM classification",
                valuesMs = samples.map { it.linearSvmMs }
            ),
            LatencyStatsCalculator.summarize(
                stageKey = "svm_weighted_cam",
                stageLabel = "SVM-weighted CAM generation",
                valuesMs = samples.map { it.svmWeightedCamMs }
            ),
            LatencyStatsCalculator.summarize(
                stageKey = "model_only_inference",
                stageLabel = "Model-only inference",
                valuesMs = samples.map { it.modelOnlyInferenceMs }
            ),
            LatencyStatsCalculator.summarize(
                stageKey = "complete_assessment_processing",
                stageLabel = "Complete assessment processing",
                valuesMs = samples.map { it.completeAssessmentMs }
            )
        )
    }
}
