package com.guavacare.ai.presentation.screens.research

import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.material.icons.filled.DeleteOutline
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.guavacare.ai.presentation.theme.JetBrainsMonoFamily
import com.guavacare.ai.research.BenchmarkDiagnosticEvent
import com.guavacare.ai.research.BenchmarkProgress
import com.guavacare.ai.research.DeviceRuntimeInfo
import com.guavacare.ai.research.ModelSelfTestReport
import com.guavacare.ai.research.ResearchBenchmarkExporter
import com.guavacare.ai.research.SafeEquivalenceDisplayModel
import com.guavacare.ai.research.SafeLatencyDisplayModel
import com.guavacare.ai.research.SafeStageRowDisplay
import java.io.File
import java.util.Locale

private val STAGE_COL_WIDTH = 180.dp
private val STAT_COL_WIDTH = 64.dp
private val COL_GAP = 10.dp
private val TABLE_TOTAL_WIDTH: Dp = STAGE_COL_WIDTH + (STAT_COL_WIDTH * 8) + (COL_GAP * 8)

@Composable
fun ResearchBenchmarkScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    benchmarkViewModel: ResearchBenchmarkViewModel? = null
) {
    val context = LocalContext.current
    val resolvedViewModel: ResearchBenchmarkViewModel = benchmarkViewModel ?: viewModel(
        factory = remember(context) { ResearchBenchmarkViewModel.factory(context) }
    )
    val uiState by resolvedViewModel.uiState.collectAsStateWithLifecycle()
    var showDiagnostics by remember { mutableStateOf(false) }

    // Zero-permission SAF document pickers preserve exact original filenames (unlike Photo Picker media IDs)
    val singleImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            resolvedViewModel.selectCustomBenchmarkUri(uri)
        }
    }

    val multiEquivalencePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            resolvedViewModel.startPredictionEquivalence(
                includeBundledParityImages = false,
                customImageUris = uris
            )
        }
    }

    // Immutable snapshots captured prior to LazyColumn DSL — zero `!!` assertions anywhere in draw/compose paths
    val activeProgress: BenchmarkProgress? = if (uiState.isRunning) uiState.progress else null
    val activeError: String? = uiState.errorMessage
    val activeWarning: String? = uiState.renderingWarningMessage
    val activeBanner: String? = uiState.completionBannerMessage
    val latencyDisplay: SafeLatencyDisplayModel? = uiState.latencyDisplayModel
    val equivalenceDisplay: SafeEquivalenceDisplayModel? = uiState.equivalenceDisplayModel
    val selfTestReport: ModelSelfTestReport? = uiState.selfTestReport
    val isRunning = uiState.isRunning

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
            item(key = "header") {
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
                        onClick = { resolvedViewModel.refreshDeviceAndExports() },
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

            item(key = "telemetry") {
                DeviceTelemetryCard(deviceInfo = uiState.deviceInfo)
            }

            if (activeProgress != null) {
                item(key = "progress") {
                    val progressFraction = activeProgress.fraction.coerceIn(0f, 1f)
                    val progressPhase = activeProgress.phase
                    val percent = (progressFraction * 100f).toInt().coerceIn(0, 100)
                    BenchmarkCard(title = "Execution in Progress ($percent%)") {
                        Text(
                            text = progressPhase,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("benchmark_progress_phase_text")
                        )
                        LinearProgressIndicator(
                            progress = { progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .testTag("benchmark_progress_bar")
                        )
                        OutlinedButton(
                            onClick = { resolvedViewModel.cancelActiveRun() },
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cancel_benchmark_button")
                        ) {
                            Text("Cancel Run")
                        }
                    }
                }
            }

            if (activeBanner != null) {
                item(key = "completion_banner") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("benchmark_completion_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = activeBanner,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }

            if (activeWarning != null) {
                item(key = "rendering_warning") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("benchmark_rendering_warning")
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = activeWarning,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                }
            }

            if (activeError != null) {
                item(key = "error") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("benchmark_error_banner")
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
                                text = activeError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            // Section 0: Model v4.1 8-Image Self-Test
            item(key = "self_test_controls") {
                BenchmarkCard(title = "0. Model v4.1 Self-Test (8 Bundled Images)") {
                    Text(
                        text = "Runs all 8 test_images/ through guava_convmap_fp16.tflite -> mean(A) -> OvO SVM -> calibrated confidence (app_config.json + class_weights.json) and verifies exact prediction, confidence within ±0.02, and rejection flag against test_vectors.json.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = { resolvedViewModel.startModelSelfTest() },
                        enabled = !isRunning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("run_model_selftest_button")
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Run 8-Image Model Self-Test")
                    }
                }
            }

            if (selfTestReport != null) {
                item(key = "self_test_results") {
                    ModelSelfTestResultsCard(report = selfTestReport)
                }
            }

            // Section 1: Latency Benchmark Protocol
            item(key = "latency_controls") {
                val activeInputName = uiState.customBenchmarkDisplayName ?: uiState.selectedChoice.displayName
                BenchmarkCard(title = "1. Latency Benchmark (v4.1 Model • 10 Warm-up + 100 Measured)") {
                    Text(
                        text = "Uses bundled v4.1 guava_convmap_fp16.tflite ([1,7,7,1280] -> 7x7 GAP) + OvO Linear SVM + calibrated confidence (class_weights.json + app_config.json) on LiteRT CPU (4 threads, batch size 1) with System.nanoTime() monotonic timing.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    MonoMetricRow("Active Input", activeInputName)
                    Text(
                        text = "Bundled v4.1 Input Images (8):",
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
                        uiState.parityChoices.forEach { choice ->
                            val isSelected = uiState.customBenchmarkUri == null && uiState.selectedChoice.id == choice.id
                            FilterChip(
                                selected = isSelected,
                                onClick = { resolvedViewModel.selectBundledChoice(choice) },
                                enabled = !isRunning,
                                label = {
                                    Text(
                                        text = choice.id,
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
                                singleImagePicker.launch(arrayOf("image/*"))
                            },
                            enabled = !isRunning,
                            modifier = Modifier
                                .weight(1f)
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("pick_custom_benchmark_image_button")
                        ) {
                            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (uiState.customBenchmarkDisplayName != null) {
                                    uiState.customBenchmarkDisplayName!!
                                } else {
                                    "Pick Image"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = { resolvedViewModel.startLatencyBenchmark() },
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

            if (latencyDisplay != null) {
                item(key = "latency_results") {
                    LatencySummaryResultsCard(model = latencyDisplay)
                }
            }

            // Section 2: Prediction Equivalence
            item(key = "equivalence_controls") {
                BenchmarkCard(title = "2. Colab vs. Android Prediction Equivalence (v4.1)") {
                    Text(
                        text = "Runs v4.1 guava_convmap_fp16.tflite -> 7x7 GAP (1,280-D) -> OvO Linear SVM (10 pairwise scores) -> calibrated confidence (class_weights.json + app_config.json) and exports exact image filenames to android_prediction_equivalence.json.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            resolvedViewModel.startPredictionEquivalence(
                                includeBundledParityImages = true,
                                customImageUris = emptyList()
                            )
                        },
                        enabled = !isRunning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("run_bundled_equivalence_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Run on ${uiState.parityChoices.size} Bundled Parity Images")
                    }
                    FilledTonalButton(
                        onClick = {
                            multiEquivalencePicker.launch(arrayOf("image/*"))
                        },
                        enabled = !isRunning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("pick_colab_equivalence_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.CompareArrows, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick Colab Test Images (Exact Filenames)")
                    }
                    FilterChip(
                        selected = uiState.diagnosticIncludeSpatialMap,
                        onClick = {
                            resolvedViewModel.setDiagnosticIncludeSpatialMap(!uiState.diagnosticIncludeSpatialMap)
                        },
                        enabled = !isRunning,
                        label = {
                            Text(
                                text = if (uiState.diagnosticIncludeSpatialMap) {
                                    "Diagnostic ON: Retain 7x7 conv map alongside GAP"
                                } else {
                                    "v4.1 Default: 7x7 conv-map -> Global Average Pool (1,280-D)"
                                },
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("equivalence_diagnostic_spatial_toggle")
                    )
                }
            }

            if (equivalenceDisplay != null) {
                item(key = "equivalence_results") {
                    EquivalenceResultsCard(model = equivalenceDisplay)
                }
            }

            // Section 3: Export & Share Files
            item(key = "exports_card") {
                ExportsShareCard(
                    exportDir = resolvedViewModel.exporter.exportDir,
                    existingFiles = uiState.existingExports,
                    enabled = !isRunning,
                    onShareSingle = { file, mime ->
                        runCatching {
                            context.startActivity(resolvedViewModel.exporter.createShareSingleFileIntent(file, mime))
                        }.onFailure {
                            resolvedViewModel.reportShareError("Unable to open share sheet: ${it.message}")
                        }
                    },
                    onShareAll = {
                        resolvedViewModel.exporter.createShareMultipleFilesIntent(uiState.existingExports)?.let { intent ->
                            runCatching { context.startActivity(intent) }
                                .onFailure {
                                    resolvedViewModel.reportShareError("Unable to share exported files: ${it.message}")
                                }
                        }
                    },
                    onClearSaved = { resolvedViewModel.clearSavedResults() }
                )
            }

            if (uiState.diagnostics.isNotEmpty()) {
                item(key = "diagnostics_card") {
                    DiagnosticsCard(
                        events = uiState.diagnostics,
                        expanded = showDiagnostics,
                        onToggleExpanded = { showDiagnostics = !showDiagnostics }
                    )
                }
            }

            item(key = "bottom_spacer") { Spacer(modifier = Modifier.height(20.dp)) }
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
            String.format(Locale.US, "v4.1 FP16 MobileNetV2 ConvMap (%.2f MB) + OvO SVM", deviceInfo.modelSizeMb)
        )
    }
}

@Composable
internal fun LatencySummaryResultsCard(
    model: SafeLatencyDisplayModel,
    modifier: Modifier = Modifier
) {
    val suffix = if (model.isRestoredFromDisk) " • Restored" else ""
    BenchmarkCard(
        title = "Measured Latency Summary (${model.verifiedCsvRows}/${model.measuredRuns} Runs$suffix)",
        modifier = modifier.testTag("latency_summary_results_card")
    ) {
        MonoMetricRow("Input", model.inputSummary)
        MonoMetricRow("Offline Verified", model.offlineSummary)
        MonoMetricRow("Prediction", model.predictionSummary)
        MonoMetricRow("Explainability", model.explainabilitySummary)
        MonoMetricRow("Cold Init", model.coldInitSummary)
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            // Bounded table width prevents HorizontalDivider from measuring against Constraints.Infinity
            Column(
                modifier = Modifier.width(TABLE_TOTAL_WIDTH),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                LatencyTableHeader()
                HorizontalDivider(
                    modifier = Modifier.width(TABLE_TOTAL_WIDTH),
                    color = MaterialTheme.colorScheme.outlineVariant
                )
                model.rows.forEach { row ->
                    LatencyTableRow(row)
                }
            }
        }
    }
}

@Composable
private fun LatencyTableHeader() {
    Row(
        modifier = Modifier.width(TABLE_TOTAL_WIDTH),
        horizontalArrangement = Arrangement.spacedBy(COL_GAP)
    ) {
        TableCell("Stage", STAGE_COL_WIDTH, bold = true)
        TableCell("Mean", STAT_COL_WIDTH, bold = true)
        TableCell("Med", STAT_COL_WIDTH, bold = true)
        TableCell("Std", STAT_COL_WIDTH, bold = true)
        TableCell("Min", STAT_COL_WIDTH, bold = true)
        TableCell("Max", STAT_COL_WIDTH, bold = true)
        TableCell("P90", STAT_COL_WIDTH, bold = true)
        TableCell("P95", STAT_COL_WIDTH, bold = true)
        TableCell("P99", STAT_COL_WIDTH, bold = true)
    }
}

@Composable
private fun LatencyTableRow(row: SafeStageRowDisplay) {
    Row(
        modifier = Modifier
            .width(TABLE_TOTAL_WIDTH)
            .testTag("latency_stage_row_${row.stageKey}"),
        horizontalArrangement = Arrangement.spacedBy(COL_GAP)
    ) {
        TableCell(row.stageLabel, STAGE_COL_WIDTH)
        TableCell(row.meanFormatted, STAT_COL_WIDTH)
        TableCell(row.medianFormatted, STAT_COL_WIDTH)
        TableCell(row.stdDevFormatted, STAT_COL_WIDTH)
        TableCell(row.minFormatted, STAT_COL_WIDTH)
        TableCell(row.maxFormatted, STAT_COL_WIDTH)
        TableCell(row.p90Formatted, STAT_COL_WIDTH)
        TableCell(row.p95Formatted, STAT_COL_WIDTH)
        TableCell(row.p99Formatted, STAT_COL_WIDTH)
    }
}

@Composable
private fun TableCell(text: String, width: Dp, bold: Boolean = false) {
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
internal fun EquivalenceResultsCard(
    model: SafeEquivalenceDisplayModel,
    modifier: Modifier = Modifier
) {
    val restoredSuffix = if (model.isRestoredFromDisk) " • Restored" else ""
    val modeSuffix = if (model.diagnosticIncludeSpatialMap) " • Diagnostic Spatial" else ""
    BenchmarkCard(
        title = "Equivalence Results (${model.sampleCount} Images Exported$restoredSuffix$modeSuffix)",
        modifier = modifier.testTag("equivalence_results_card")
    ) {
        model.rows.forEachIndexed { idx, sample ->
            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "${idx + 1}. ${sample.sourceName} (${sample.dimensionsLabel})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val confSegment = if (sample.calibratedConfidenceFormatted != "N/A") {
                    val rejTag = if (sample.isRejected) " [Not sure]" else ""
                    " | Conf: ${sample.calibratedConfidenceFormatted}$rejTag"
                } else {
                    ""
                }
                val shaSegment = if (sample.sha256Short.isNotBlank()) " | SHA-256: ${sample.sha256Short}…" else ""
                Text(
                    text = "Pred: ${sample.predictedClassName}$confSegment | Score: ${sample.decisionScoreFormatted} | Margin: ${sample.marginFormatted} | ${sample.featureCount}-D feats + ${sample.pairwiseCount} pairwise OvO scores$shaSegment",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
internal fun ModelSelfTestResultsCard(
    report: ModelSelfTestReport,
    modifier: Modifier = Modifier
) {
    val overallTag = if (report.allPassed) "PASS" else "FAIL"
    BenchmarkCard(
        title = "Model Self-Test: $overallTag (${report.passedCount}/${report.totalCount})",
        modifier = modifier.testTag("model_selftest_results_card")
    ) {
        MonoMetricRow(
            "Config (app_config.json)",
            String.format(Locale.US, "T=%.4f | reject<%.4f", report.temperature, report.rejectThreshold)
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        report.items.forEachIndexed { idx, item ->
            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${idx + 1}. ${item.imageName}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (item.passed) "PASS" else "FAIL",
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        fontWeight = FontWeight.Bold,
                        color = if (item.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
                Text(
                    text = String.format(
                        Locale.US,
                        "Pred: %s (exp %s) | Conf: %.4f (exp %.4f, Δ=%.4f) | Rej: %s (exp %s)",
                        item.actualPred,
                        item.expectedPred,
                        item.actualConfidence,
                        item.expectedConfidence,
                        item.confidenceDelta,
                        item.actualRejected,
                        item.expectedRejected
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
    enabled: Boolean,
    onShareSingle: (File, String) -> Unit,
    onShareAll: () -> Unit,
    onClearSaved: () -> Unit
) {
    val expectedFiles = listOf(
        Triple(ResearchBenchmarkExporter.FILE_BENCHMARK_RAW_CSV, "text/csv", "100-run raw per-stage timings"),
        Triple(ResearchBenchmarkExporter.FILE_BENCHMARK_SUMMARY_MD, "text/markdown", "Thesis-ready summary & percentiles"),
        Triple(ResearchBenchmarkExporter.FILE_DEVICE_INFO_JSON, "application/json", "Hardware, OS, LiteRT & offline state"),
        Triple(ResearchBenchmarkExporter.FILE_PREDICTION_EQUIVALENCE_JSON, "application/json", "1280-D vectors & 10 pairwise SVM scores")
    )
    val existingByName = existingFiles.associateBy { it.name }

    BenchmarkCard(
        title = "3. Exported Research Files",
        modifier = Modifier.testTag("exports_share_card")
    ) {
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
            enabled = enabled && existingFiles.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("share_all_exports_button")
        ) {
            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Share All Generated Files (${existingFiles.size}/4)")
        }
        OutlinedButton(
            onClick = onClearSaved,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .testTag("clear_saved_results_button")
        ) {
            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Clear Saved Results & Cached Exports")
        }
        Text(
            text = "Saved in app cache: ${exportDir.absolutePath}",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun DiagnosticsCard(
    events: List<BenchmarkDiagnosticEvent>,
    expanded: Boolean,
    onToggleExpanded: () -> Unit
) {
    BenchmarkCard(
        title = "Runtime Diagnostics (${events.size} events)",
        modifier = Modifier.testTag("benchmark_diagnostics_card")
    ) {
        TextButton(
            onClick = onToggleExpanded,
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .testTag("toggle_diagnostics_button")
        ) {
            Text(if (expanded) "Hide Diagnostics Log" else "Show Diagnostics Log (Logcat tag: GuavaBenchmarkLab)")
        }
        if (expanded) {
            events.reversed().forEach { event ->
                Text(
                    text = "[${event.timestampUtc.substringAfter('T')}] ${event.level}: ${event.message}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = if (event.level == "ERROR") {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
}

@Composable
private fun BenchmarkCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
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
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f, fill = false)
        )
    }
}

private fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }
}
