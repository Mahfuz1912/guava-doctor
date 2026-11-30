package com.guavacare.ai.presentation.screens.research

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.AirplanemodeActive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.guavacare.ai.presentation.theme.JetBrainsMonoFamily
import com.guavacare.ai.research.BenchmarkProgress
import com.guavacare.ai.research.BenchmarkSessionResult
import com.guavacare.ai.research.DeviceRuntimeInfo
import com.guavacare.ai.research.PredictionEquivalenceReport
import com.guavacare.ai.research.ResearchBenchmarkExporter
import com.guavacare.ai.research.ResearchBenchmarkRunner
import com.guavacare.ai.research.StageLatencySummary
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@Composable
fun ResearchBenchmarkScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val runner = remember(context) { ResearchBenchmarkRunner(context) }
    val exporter = remember(context) { ResearchBenchmarkExporter(context) }
    val parityChoices = remember(runner) { runner.bundledParityChoices() }

    var deviceInfo by remember { mutableStateOf(runner.collectCurrentDeviceInfo()) }
    var selectedChoice by remember { mutableStateOf(parityChoices.first()) }
    var customBenchmarkUri by remember { mutableStateOf<Uri?>(null) }

    var activeJob by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf<BenchmarkProgress?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var benchmarkResult by remember { mutableStateOf<BenchmarkSessionResult?>(null) }
    var equivalenceReport by remember { mutableStateOf<PredictionEquivalenceReport?>(null) }
    var existingExports by remember { mutableStateOf(exporter.listExistingExportFiles()) }

    val singleImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            customBenchmarkUri = uri
        }
    }

    val multiEquivalencePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 50)
    ) { uris ->
        if (uris.isNotEmpty() && activeJob == null) {
            errorMessage = null
            activeJob = scope.launch {
                try {
                    val report = runner.runPredictionEquivalence(
                        includeBundledParityImages = false,
                        customImageUris = uris,
                        onProgress = { progress = it }
                    )
                    equivalenceReport = report
                    deviceInfo = report.deviceInfo
                    existingExports = exporter.listExistingExportFiles()
                } catch (t: Throwable) {
                    errorMessage = t.message ?: "Prediction-equivalence run failed."
                } finally {
                    progress = null
                    activeJob = null
                }
            }
        }
    }

    val isRunning = activeJob != null

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("benchmark_lazy_column"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("benchmark_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                        Column {
                            Text(
                                text = "Research Benchmark Lab",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Physical-device latency & Colab parity validation",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            deviceInfo = runner.collectCurrentDeviceInfo()
                            existingExports = exporter.listExistingExportFiles()
                        },
                        enabled = !isRunning,
                        modifier = Modifier
                            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                            .testTag("benchmark_refresh_device_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Refresh device telemetry"
                        )
                    }
                }
            }

            item {
                DeviceTelemetryCard(deviceInfo = deviceInfo)
            }

            if (isRunning && progress != null) {
                item {
                    BenchmarkCard(title = "Execution in Progress") {
                        Text(
                            text = progress!!.phase,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        LinearProgressIndicator(
                            progress = { progress!!.fraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                        )
                        OutlinedButton(
                            onClick = {
                                activeJob?.cancel()
                                activeJob = null
                                progress = null
                            },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cancel_benchmark_button")
                        ) {
                            Text("Cancel Run")
                        }
                    }
                }
            }

            if (errorMessage != null) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = errorMessage!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            // Section 1: Latency Benchmark Protocol
            item {
                BenchmarkCard(title = "1. Latency Benchmark (10 Warm-up + 100 Measured)") {
                    Text(
                        text = "Uses bundled FP16 MobileNetV2 + StandardScaler + Linear SVM on LiteRT CPU (4 threads, batch size 1) with System.nanoTime() monotonic timing on a fixed input image.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Fixed Input Image:",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        parityChoices.forEach { choice ->
                            val isSelected = customBenchmarkUri == null && selectedChoice.id == choice.id
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    customBenchmarkUri = null
                                    selectedChoice = choice
                                },
                                enabled = !isRunning,
                                label = {
                                    Text(
                                        text = choice.expectedClass?.displayNameEn ?: choice.id,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                modifier = Modifier.testTag("benchmark_input_chip_${choice.id}")
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                singleImagePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isRunning,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("pick_custom_benchmark_image_button")
                        ) {
                            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (customBenchmarkUri != null) "Custom Selected" else "Pick Image")
                        }
                        Button(
                            onClick = {
                                errorMessage = null
                                activeJob = scope.launch {
                                    try {
                                        val session = runner.runLatencyBenchmark(
                                            inputChoice = selectedChoice,
                                            customImageUri = customBenchmarkUri,
                                            onProgress = { progress = it }
                                        )
                                        benchmarkResult = session
                                        deviceInfo = session.deviceInfo
                                        existingExports = exporter.listExistingExportFiles()
                                    } catch (t: Throwable) {
                                        errorMessage = t.message ?: "Latency benchmark failed."
                                    } finally {
                                        progress = null
                                        activeJob = null
                                    }
                                }
                            },
                            enabled = !isRunning,
                            modifier = Modifier
                                .weight(1.3f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("run_latency_benchmark_button")
                        ) {
                            Icon(Icons.Filled.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Run Benchmark")
                        }
                    }
                }
            }

            benchmarkResult?.let { result ->
                item {
                    LatencySummaryResultsCard(result = result)
                }
            }

            // Section 2: Prediction Equivalence
            item {
                BenchmarkCard(title = "2. Colab vs. Android Prediction Equivalence") {
                    Text(
                        text = "Exports 1,280-D MobileNetV2 raw features, 1,280-D StandardScaler features, all 10 pairwise OvO Linear SVM scores, aggregated scores, and predicted classes to android_prediction_equivalence.json.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            errorMessage = null
                            activeJob = scope.launch {
                                try {
                                    val report = runner.runPredictionEquivalence(
                                        includeBundledParityImages = true,
                                        customImageUris = emptyList(),
                                        onProgress = { progress = it }
                                    )
                                    equivalenceReport = report
                                    deviceInfo = report.deviceInfo
                                    existingExports = exporter.listExistingExportFiles()
                                } catch (t: Throwable) {
                                    errorMessage = t.message ?: "Bundled equivalence check failed."
                                } finally {
                                    progress = null
                                    activeJob = null
                                }
                            }
                        },
                        enabled = !isRunning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("run_bundled_equivalence_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Run on 5 Bundled Parity Images")
                    }
                    FilledTonalButton(
                        onClick = {
                            multiEquivalencePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = !isRunning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("pick_colab_equivalence_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.CompareArrows, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick Colab Test Images from Gallery")
                    }
                }
            }

            equivalenceReport?.let { report ->
                item {
                    EquivalenceResultsCard(report = report)
                }
            }

            // Section 3: Export & Share Files
            item {
                ExportsShareCard(
                    exportDir = exporter.exportDir,
                    existingFiles = existingExports,
                    onShareSingle = { file, mime ->
                        runCatching { context.startActivity(exporter.createShareSingleFileIntent(file, mime)) }
                            .onFailure { errorMessage = "Unable to open share sheet: ${it.message}" }
                    },
                    onShareAll = {
                        exporter.createShareMultipleFilesIntent(existingExports)?.let { intent ->
                            runCatching { context.startActivity(intent) }
                                .onFailure { errorMessage = "Unable to share exported files: ${it.message}" }
                        }
                    }
                )
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun DeviceTelemetryCard(deviceInfo: DeviceRuntimeInfo) {
    val offline = deviceInfo.networkDisabledDuringTest
    BenchmarkCard(title = "Device, Runtime & Offline Telemetry") {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (offline) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.tertiaryContainer
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (offline) Icons.Filled.AirplanemodeActive else Icons.Filled.Warning,
                    contentDescription = null,
                    tint = if (offline) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    },
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (offline) {
                        "OFFLINE VERIFIED — Network disabled (Airplane Mode: ${if (deviceInfo.airplaneModeEnabled) "ON" else "OFF"})"
                    } else {
                        "NETWORK ACTIVE (${deviceInfo.activeNetworkTransports.joinToString(", ")}) — Enable Airplane Mode before thesis runs"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (offline) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onTertiaryContainer
                    }
                )
            }
        }
        MonoMetricRow("Device", "${deviceInfo.manufacturer} ${deviceInfo.model} (${deviceInfo.device})")
        MonoMetricRow("SoC / ABI", "${deviceInfo.socModel} • ${deviceInfo.primaryAbi} (${deviceInfo.cpuCores} cores)")
        MonoMetricRow(
            "RAM (Avail / Total)",
            String.format(Locale.US, "%.2f / %.2f GB", deviceInfo.availableRamGb, deviceInfo.totalRamGb)
        )
        MonoMetricRow("Android OS", "Android ${deviceInfo.androidVersion} (API ${deviceInfo.sdkInt})")
        MonoMetricRow("Runtime", "${deviceInfo.inferenceRuntime} • CPU (${deviceInfo.threadCount} threads)")
        MonoMetricRow(
            "Model",
            String.format(Locale.US, "FP16 MobileNetV2 (%.2f MB) + Linear SVM", deviceInfo.modelSizeMb)
        )
    }
}

@Composable
private fun LatencySummaryResultsCard(result: BenchmarkSessionResult) {
    val firstPred = result.samples.firstOrNull()
    val allSame = result.samples.map { it.predictedClass }.distinct().size == 1
    BenchmarkCard(title = "Measured Latency Summary (${result.measuredRuns} Runs)") {
        MonoMetricRow("Input", "${result.inputLabel} (${result.inputWidth}x${result.inputHeight})")
        MonoMetricRow("Offline Verified", "${result.deviceInfo.networkDisabledDuringTest} (Airplane: ${result.deviceInfo.airplaneModeEnabled})")
        if (firstPred != null) {
            MonoMetricRow(
                "Prediction",
                "${firstPred.predictedClass.canonicalName} (${if (allSame) "100% consistent" else "VARIED"})"
            )
            MonoMetricRow("Explainability", firstPred.explainabilityMethod.name)
        }
        MonoMetricRow(
            "Cold Init Breakdown",
            String.format(
                Locale.US,
                "TFLite %.2f + Scaler %.2f + SVM %.2f ms",
                result.coldInit.tfliteInterpreterInitMs,
                result.coldInit.scalerLoadMs,
                result.coldInit.svmLoadMs
            )
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LatencyTableHeader()
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                result.stageSummaries.forEach { summary ->
                    LatencyTableRow(summary)
                }
            }
        }
    }
}

@Composable
private fun LatencyTableHeader() {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TableCell("Stage", 180.dp, bold = true)
        TableCell("Mean", 64.dp, bold = true)
        TableCell("Med", 64.dp, bold = true)
        TableCell("Std", 64.dp, bold = true)
        TableCell("Min", 64.dp, bold = true)
        TableCell("Max", 64.dp, bold = true)
        TableCell("P90", 64.dp, bold = true)
        TableCell("P95", 64.dp, bold = true)
        TableCell("P99", 64.dp, bold = true)
    }
}

@Composable
private fun LatencyTableRow(s: StageLatencySummary) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        TableCell(s.stageLabel, 180.dp)
        TableCell(fmt2(s.meanMs), 64.dp)
        TableCell(fmt2(s.medianMs), 64.dp)
        TableCell(fmt2(s.stdDevMs), 64.dp)
        TableCell(fmt2(s.minMs), 64.dp)
        TableCell(fmt2(s.maxMs), 64.dp)
        TableCell(fmt2(s.p90Ms), 64.dp)
        TableCell(fmt2(s.p95Ms), 64.dp)
        TableCell(fmt2(s.p99Ms), 64.dp)
    }
}

@Composable
private fun TableCell(text: String, width: androidx.compose.ui.unit.Dp, bold: Boolean = false) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        color = if (bold) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.width(width)
    )
}

@Composable
private fun EquivalenceResultsCard(report: PredictionEquivalenceReport) {
    BenchmarkCard(title = "Equivalence Results (${report.samples.size} Images Exported)") {
        report.samples.forEachIndexed { idx, sample ->
            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${idx + 1}. ${sample.sourceName} (${sample.inputWidth}x${sample.inputHeight})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = String.format(
                        Locale.US,
                        "Pred: %s | Score: %.4f | Margin: %.4f | %d-D feats + %d pairwise OvO scores",
                        sample.predictedClass.canonicalName,
                        sample.decisionScore,
                        sample.marginToRunnerUp,
                        sample.featureVector.size,
                        sample.pairwiseScores.size
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ExportsShareCard(
    exportDir: File,
    existingFiles: List<File>,
    onShareSingle: (File, String) -> Unit,
    onShareAll: () -> Unit
) {
    val expectedFiles = listOf(
        Triple(ResearchBenchmarkExporter.FILE_BENCHMARK_RAW_CSV, "text/csv", "100-run raw per-stage timings"),
        Triple(ResearchBenchmarkExporter.FILE_BENCHMARK_SUMMARY_MD, "text/markdown", "Thesis-ready summary & percentiles"),
        Triple(ResearchBenchmarkExporter.FILE_DEVICE_INFO_JSON, "application/json", "Hardware, OS, LiteRT & offline state"),
        Triple(ResearchBenchmarkExporter.FILE_PREDICTION_EQUIVALENCE_JSON, "application/json", "1280-D vectors & 10 pairwise SVM scores")
    )
    val existingByName = existingFiles.associateBy { it.name }

    BenchmarkCard(title = "3. Exported Research Files") {
        expectedFiles.forEach { (filename, mime, desc) ->
            val file = existingByName[filename]
            val ready = file != null && file.exists() && file.length() > 0L
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (ready) Icons.Filled.CheckCircle else Icons.Filled.Description,
                        contentDescription = null,
                        tint = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = filename,
                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (ready) {
                                "$desc • ${formatFileSize(file.length())}"
                            } else {
                                "$desc • Not generated yet"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(
                    onClick = { if (file != null) onShareSingle(file, mime) },
                    enabled = ready,
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("share_$filename")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Share $filename"
                    )
                }
            }
        }
        Button(
            onClick = onShareAll,
            enabled = existingFiles.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("share_all_exports_button")
        ) {
            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Share All Generated Files (${existingFiles.size}/4)")
        }
        Text(
            text = "Saved in app cache: ${exportDir.absolutePath}",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun BenchmarkCard(
    title: String,
    content: @Composable () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
    }
}

@Composable
private fun MonoMetricRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = 8.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)

private fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
