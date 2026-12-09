package com.guavacare.ai.ai.classifier

import org.json.JSONObject

/**
 * Runtime configuration loaded directly from `assets/classifier/app_config.json`.
 * Calibration `temperature` and `rejectThreshold` are always parsed from this file
 * and never hardcoded.
 */
data class ModelAppConfig(
    val version: String,
    val modelFile: String,
    val inputSize: Int,
    val temperature: Double,
    val rejectThreshold: Double,
    val rejectTargetCoverage: Double? = null,
    val honestyNote: String = ""
) {
    init {
        require(inputSize > 0) { "Invalid input size in app_config.json: $inputSize" }
        require(temperature.isFinite() && temperature > 0.0) {
            "Invalid calibration temperature in app_config.json: $temperature"
        }
        require(rejectThreshold.isFinite() && rejectThreshold in 0.0..1.0) {
            "Invalid reject_threshold in app_config.json: $rejectThreshold"
        }
    }

    companion object {
        fun fromJson(configJson: String): ModelAppConfig {
            val root = JSONObject(configJson)
            val version = root.optString("version", "unknown")
            val modelFile = root.getString("model_file")
            val inputObj = root.optJSONObject("input")
            val inputSize = inputObj?.optInt("size", 224) ?: 224
            require(root.has("temperature")) { "Missing 'temperature' in app_config.json." }
            require(root.has("reject_threshold")) { "Missing 'reject_threshold' in app_config.json." }
            val temperature = root.getDouble("temperature")
            val rejectThreshold = root.getDouble("reject_threshold")
            val targetCoverage = if (root.has("reject_target_coverage")) {
                root.getDouble("reject_target_coverage")
            } else {
                null
            }
            val honesty = root.optString("honesty", "")

            return ModelAppConfig(
                version = version,
                modelFile = modelFile,
                inputSize = inputSize,
                temperature = temperature,
                rejectThreshold = rejectThreshold,
                rejectTargetCoverage = targetCoverage,
                honestyNote = honesty
            )
        }
    }
}
