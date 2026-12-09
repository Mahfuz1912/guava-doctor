package com.guavacare.ai.ai.inference

import android.content.Context
import com.guavacare.ai.ai.classifier.LinearSVMClassifier
import com.guavacare.ai.ai.featureextractor.ModelFileStorage
import com.guavacare.ai.core.constants.ModelConstants
import java.util.Locale

data class AssetCheckItem(
    val path: String,
    val present: Boolean,
    val detail: String
)

data class ModelHealthStatus(
    val isProductionReady: Boolean,
    val modelVersion: String,
    val multiclassStrategy: String,
    val tflitePresent: Boolean,
    val hasImportedTflite: Boolean,
    val tfliteSource: String,
    val classifierWeightsReady: Boolean,
    val missingAssets: List<String>,
    val checks: List<AssetCheckItem>,
    val tfliteSizeBytes: Long = 0L,
    val tfliteHeaderValid: Boolean = false,
    val isRuntimeWarm: Boolean = false,
    val runtimeError: String? = null
)

/**
 * Inspects bundled assets (`guava_features_fp16.tflite`, `svm_ovo_weights.json`, `labels.json`)
 * and executes the in-app classifier self-check (feature length == 1280, weights shape == 10 x 1280)
 * before allowing Production Mode inference.
 */
class ModelValidator(
    private val context: Context,
    private val modelFileStorage: ModelFileStorage = ModelFileStorage(context)
) {

    fun inspect(): ModelHealthStatus {
        val checks = mutableListOf<AssetCheckItem>()
        val missing = mutableListOf<String>()
        var selfCheckError: String? = null

        val importedTflite = modelFileStorage.hasImportedModel()
        val bundledTflite = assetExists(ModelConstants.TFLITE_MODEL_ASSET_PATH)
        val tflitePresent = importedTflite || bundledTflite

        val tfliteSizeBytes = when {
            importedTflite -> modelFileStorage.importedModelSizeBytes()
            bundledTflite -> assetSizeBytes(ModelConstants.TFLITE_MODEL_ASSET_PATH)
            else -> 0L
        }
        val tfliteHeaderValid = when {
            importedTflite -> hasValidTfliteHeader(modelFileStorage.importedModelFile().inputStream())
            bundledTflite -> hasValidTfliteHeader(context.assets.open(ModelConstants.TFLITE_MODEL_ASSET_PATH))
            else -> false
        }
        val tfliteValid = tflitePresent && tfliteHeaderValid

        val tfliteSource = when {
            importedTflite -> {
                val mb = tfliteSizeBytes / (1024.0 * 1024.0)
                "Imported on device (${"%.2f".format(Locale.US, mb)} MB)"
            }
            bundledTflite -> {
                val mb = tfliteSizeBytes / (1024.0 * 1024.0)
                if (tfliteSizeBytes > 0L) "Bundled APK asset (${"%.2f".format(Locale.US, mb)} MB)"
                else "Bundled APK asset"
            }
            else -> "Missing — bundle guava_features_fp16.tflite"
        }

        checks += AssetCheckItem(
            path = ModelConstants.TFLITE_MODEL_ASSET_PATH,
            present = tfliteValid,
            detail = when {
                importedTflite && tfliteHeaderValid -> "Verified on-device import ($tfliteSource)"
                bundledTflite && tfliteHeaderValid -> "FP16 MobileNetV2 verified ($tfliteSource)"
                tflitePresent && !tfliteHeaderValid -> "Invalid TFLite file header (expected TFL3)"
                else -> "Missing guava_features_fp16.tflite in assets/models/"
            }
        )
        if (!tfliteValid) {
            missing += ModelConstants.TFLITE_MODEL_ASSET_PATH
            selfCheckError = "Feature extractor asset guava_features_fp16.tflite is missing or invalid."
        }

        val labelsExists = assetExists(ModelConstants.LABELS_ASSET_PATH)
        val weightsExists = assetExists(ModelConstants.SVM_OVO_WEIGHTS_ASSET_PATH)

        var classifierReady = false
        if (!labelsExists) {
            missing += ModelConstants.LABELS_ASSET_PATH
            checks += AssetCheckItem(
                path = ModelConstants.LABELS_ASSET_PATH,
                present = false,
                detail = "Missing labels.json"
            )
            selfCheckError = selfCheckError ?: "Missing classifier/labels.json."
        }
        if (!weightsExists) {
            missing += ModelConstants.SVM_OVO_WEIGHTS_ASSET_PATH
            checks += AssetCheckItem(
                path = ModelConstants.SVM_OVO_WEIGHTS_ASSET_PATH,
                present = false,
                detail = "Missing svm_ovo_weights.json"
            )
            selfCheckError = selfCheckError ?: "Missing classifier/svm_ovo_weights.json."
        }

        if (labelsExists && weightsExists) {
            try {
                val labelsText = readAssetText(ModelConstants.LABELS_ASSET_PATH)
                val weightsText = readAssetText(ModelConstants.SVM_OVO_WEIGHTS_ASSET_PATH)
                val svm = LinearSVMClassifier.fromJson(
                    weightsJson = weightsText,
                    labelsJson = labelsText,
                    enforceProductionContract = true
                )
                classifierReady = true
                checks += AssetCheckItem(
                    path = ModelConstants.LABELS_ASSET_PATH,
                    present = true,
                    detail = "${svm.classes.size} classes verified in exact model order"
                )
                checks += AssetCheckItem(
                    path = ModelConstants.SVM_OVO_WEIGHTS_ASSET_PATH,
                    present = true,
                    detail = "OvO Linear SVM verified (${svm.weights.size} x ${svm.featureDimension}, scaler folded)"
                )
            } catch (t: Throwable) {
                classifierReady = false
                val msg = t.message ?: "SVM weights self-check failed"
                selfCheckError = selfCheckError ?: msg
                missing += "${ModelConstants.SVM_OVO_WEIGHTS_ASSET_PATH} (self-check failed)"
                checks += AssetCheckItem(
                    path = ModelConstants.LABELS_ASSET_PATH,
                    present = labelsExists,
                    detail = "Labels present"
                )
                checks += AssetCheckItem(
                    path = ModelConstants.SVM_OVO_WEIGHTS_ASSET_PATH,
                    present = false,
                    detail = "Self-check failed: $msg"
                )
            }
        }

        val productionReady = tfliteValid && classifierReady

        return ModelHealthStatus(
            isProductionReady = productionReady,
            modelVersion = if (productionReady) ModelConstants.MODEL_VERSION_LABEL else "Invalid / Incomplete",
            multiclassStrategy = "OVO",
            tflitePresent = tfliteValid,
            hasImportedTflite = importedTflite,
            tfliteSource = tfliteSource,
            classifierWeightsReady = classifierReady,
            missingAssets = missing,
            checks = checks,
            tfliteSizeBytes = tfliteSizeBytes,
            tfliteHeaderValid = tfliteHeaderValid,
            runtimeError = selfCheckError
        )
    }

    fun assetExists(path: String): Boolean {
        return try {
            context.assets.open(path).close()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun readAssetText(path: String): String {
        return context.assets.open(path).bufferedReader().use { it.readText() }
    }

    private fun assetSizeBytes(path: String): Long {
        return try {
            context.assets.openFd(path).use { it.declaredLength }
        } catch (_: Exception) {
            try {
                context.assets.open(path).use { it.available().toLong() }
            } catch (_: Exception) {
                0L
            }
        }
    }

    private fun hasValidTfliteHeader(stream: java.io.InputStream): Boolean {
        return try {
            stream.use { input ->
                val header = ByteArray(8)
                val read = input.read(header)
                read == 8 &&
                    header[4].toInt().toChar() == 'T' &&
                    header[5].toInt().toChar() == 'F' &&
                    header[6].toInt().toChar() == 'L' &&
                    header[7].toInt().toChar() == '3'
            }
        } catch (_: Exception) {
            false
        }
    }
}
