package com.guavacare.ai.ai.classifier

import com.guavacare.ai.core.constants.ModelConstants
import com.guavacare.ai.domain.model.GuavaLeafClass
import org.json.JSONObject
import kotlin.math.exp

data class CalibratedConfidenceResult(
    val confidence: Float,
    val confidenceDouble: Double,
    val isRejected: Boolean,
    val rejectThreshold: Double,
    val temperature: Double,
    val rawClassScores: Map<GuavaLeafClass, Float>,
    val probabilitiesByClass: Map<GuavaLeafClass, Float>
)

/**
 * Computes temperature-scaled calibrated confidence from `class_weights.json`:
 *   S_j = wc[j] · F + bc[j]   for j in 0..4
 *   probs = softmax(S / temperature)
 *   confidence = max(probs)
 *   rejected = confidence < reject_threshold
 *
 * Also exposes `wc[c]` per class for spatial explanation heatmaps.
 */
class ClassConfidenceScorer(
    val classes: List<GuavaLeafClass>,
    val wc: Array<FloatArray>,
    val bc: FloatArray,
    val featureDim: Int = ModelConstants.FEATURE_DIMENSION
) {
    init {
        require(classes.size >= 2) {
            "ClassConfidenceScorer requires at least 2 classes, got ${classes.size}."
        }
        require(wc.size == classes.size) {
            "class_weights wc row count (${wc.size}) does not match classes count (${classes.size})."
        }
        require(bc.size == classes.size) {
            "class_weights bc length (${bc.size}) does not match classes count (${classes.size})."
        }
        for (j in classes.indices) {
            require(wc[j].size == featureDim) {
                "class_weights wc[$j] has length ${wc[j].size}, expected $featureDim."
            }
            for (d in wc[j].indices) {
                require(wc[j][d].isFinite()) { "Non-finite class weight wc[$j][$d]." }
            }
            require(bc[j].isFinite()) { "Non-finite class bias bc[$j]." }
        }
    }

    fun verifyProductionContract() {
        require(classes.size == ModelConstants.NUM_CLASSES) {
            "class_weights self-check failed: expected ${ModelConstants.NUM_CLASSES} classes, got ${classes.size}."
        }
        require(featureDim == ModelConstants.FEATURE_DIMENSION) {
            "class_weights self-check failed: expected featureDim ${ModelConstants.FEATURE_DIMENSION}, got $featureDim."
        }
    }

    fun weightsForClass(classIndex: Int): FloatArray {
        require(classIndex in wc.indices) {
            "Invalid classIndex $classIndex for ${wc.size} classes."
        }
        return wc[classIndex]
    }

    fun score(
        features: FloatArray,
        temperature: Double,
        rejectThreshold: Double
    ): CalibratedConfidenceResult {
        require(features.size == featureDim) {
            "Expected $featureDim-D feature vector, received ${features.size}-D."
        }
        require(temperature.isFinite() && temperature > 0.0) {
            "Temperature must be finite and > 0, received $temperature."
        }
        require(rejectThreshold.isFinite() && rejectThreshold in 0.0..1.0) {
            "Reject threshold must be in [0, 1], received $rejectThreshold."
        }

        val scores = DoubleArray(classes.size)
        val scaled = DoubleArray(classes.size)
        var maxScaled = Double.NEGATIVE_INFINITY

        for (j in classes.indices) {
            val wRow = wc[j]
            var dot = 0.0
            for (d in 0 until featureDim) {
                dot += wRow[d].toDouble() * features[d].toDouble()
            }
            val s = dot + bc[j].toDouble()
            scores[j] = s
            val sc = s / temperature
            scaled[j] = sc
            if (sc > maxScaled) maxScaled = sc
        }

        val exps = DoubleArray(classes.size)
        var sumExp = 0.0
        for (j in classes.indices) {
            val e = exp(scaled[j] - maxScaled)
            exps[j] = e
            sumExp += e
        }

        val rawScoreMap = linkedMapOf<GuavaLeafClass, Float>()
        val probMap = linkedMapOf<GuavaLeafClass, Float>()
        var maxProb = 0.0
        for (j in classes.indices) {
            val p = if (sumExp > 0.0) exps[j] / sumExp else 0.0
            if (p > maxProb) maxProb = p
            rawScoreMap[classes[j]] = scores[j].toFloat()
            probMap[classes[j]] = p.toFloat()
        }

        return CalibratedConfidenceResult(
            confidence = maxProb.toFloat(),
            confidenceDouble = maxProb,
            isRejected = maxProb < rejectThreshold,
            rejectThreshold = rejectThreshold,
            temperature = temperature,
            rawClassScores = rawScoreMap,
            probabilitiesByClass = probMap
        )
    }

    companion object {
        fun fromJson(
            classWeightsJson: String,
            labelsJson: String,
            enforceProductionContract: Boolean = true
        ): ClassConfidenceScorer {
            val expectedLabels = LinearSVMClassifier.parseLabelsJson(labelsJson)
            val root = JSONObject(classWeightsJson)

            val classesArr = root.getJSONArray("classes")
            val parsedClasses = (0 until classesArr.length()).map { idx ->
                val raw = classesArr.getString(idx)
                GuavaLeafClass.fromLabelStrict(raw)
                    ?: throw IllegalArgumentException("Unknown class label '$raw' at index $idx in class_weights.json.")
            }
            require(parsedClasses == expectedLabels) {
                "Class order mismatch between labels.json ($expectedLabels) and class_weights.json ($parsedClasses)."
            }

            val wcArr = root.getJSONArray("wc")
            require(wcArr.length() == parsedClasses.size) {
                "class_weights.json wc length (${wcArr.length()}) != classes length (${parsedClasses.size})."
            }
            val featureDim = if (wcArr.length() > 0) wcArr.getJSONArray(0).length() else 0
            val wc = Array(wcArr.length()) { j ->
                val row = wcArr.getJSONArray(j)
                FloatArray(row.length()) { d ->
                    val v = row.getDouble(d).toFloat()
                    require(v.isFinite()) { "Non-finite class weight wc[$j][$d]." }
                    v
                }
            }

            val bcArr = root.getJSONArray("bc")
            val bc = FloatArray(bcArr.length()) { j ->
                val v = bcArr.getDouble(j).toFloat()
                require(v.isFinite()) { "Non-finite class bias bc[$j]." }
                v
            }

            return ClassConfidenceScorer(
                classes = parsedClasses,
                wc = wc,
                bc = bc,
                featureDim = featureDim
            ).also {
                if (enforceProductionContract) {
                    it.verifyProductionContract()
                }
            }
        }
    }
}
