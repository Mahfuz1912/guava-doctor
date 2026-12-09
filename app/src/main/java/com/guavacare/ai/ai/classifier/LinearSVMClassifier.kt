package com.guavacare.ai.ai.classifier

import com.guavacare.ai.core.constants.ModelConstants
import com.guavacare.ai.domain.model.GuavaLeafClass
import org.json.JSONArray
import org.json.JSONObject

enum class SvmMulticlassStrategy {
    OVO;

    companion object {
        fun fromKey(key: String?): SvmMulticlassStrategy = OVO
    }
}

enum class VoteConfidenceTier {
    HIGH,
    MEDIUM,
    LOW;

    companion object {
        fun fromVotes(winningVotes: Int): VoteConfidenceTier = when {
            winningVotes >= ModelConstants.HIGH_CONFIDENCE_VOTES -> HIGH
            winningVotes == ModelConstants.MEDIUM_CONFIDENCE_VOTES -> MEDIUM
            else -> LOW
        }
    }
}

data class PairwiseSvmScore(
    val pairIndex: Int,
    val classA: GuavaLeafClass,
    val classB: GuavaLeafClass,
    val rawScore: Float
)

data class SvmPrediction(
    val predictedClass: GuavaLeafClass,
    val predictedIndex: Int,
    val winningVotes: Int,
    val maxVotes: Int,
    val votesByClass: Map<GuavaLeafClass, Int>,
    val confidenceTier: VoteConfidenceTier,
    val decisionScore: Float,
    val marginToRunnerUp: Float,
    val allScores: Map<GuavaLeafClass, Float>,
    val pairwiseScores: List<PairwiseSvmScore>,
    val calibratedConfidence: Float?,
    val strategy: SvmMulticlassStrategy,
    val isLowMarginUncertain: Boolean
)

/**
 * Plain-Kotlin One-vs-One (OvO) Linear SVM classifier with StandardScaler already folded into
 * `weights` and `bias` in `svm_ovo_weights.json`.
 *
 * Inference rule (zero external ML libraries, zero additional feature scaling):
 *   For each pair k = (i, j):
 *     score_k = sign * (dot(weights[k], feature) + bias[k])
 *     if score_k > 0 -> vote for class i else vote for class j
 *   Predicted class = class with the most votes (max 4 out of 5 classes).
 *   Ties break deterministically toward the lowest class index.
 */
class LinearSVMClassifier(
    val classes: List<GuavaLeafClass>,
    val pairs: List<Pair<Int, Int>>,
    val weights: Array<FloatArray>,
    val bias: FloatArray,
    val sign: Int = 1,
    val featureDim: Int = ModelConstants.FEATURE_DIMENSION
) {
    init {
        require(classes.size >= 2) {
            "LinearSVMClassifier requires at least 2 classes, got ${classes.size}."
        }
        require(sign == 1 || sign == -1) {
            "Invalid SVM sign value: $sign (expected +1 or -1)."
        }
        require(featureDim > 0) {
            "Invalid feature dimension: $featureDim."
        }
        require(pairs.isNotEmpty()) {
            "LinearSVMClassifier requires non-empty class pairs."
        }
        require(weights.size == pairs.size) {
            "SVM weights row count (${weights.size}) does not match pairs count (${pairs.size})."
        }
        require(bias.size == pairs.size) {
            "SVM bias length (${bias.size}) does not match pairs count (${pairs.size})."
        }
        for ((pairIdx, pair) in pairs.withIndex()) {
            val (i, j) = pair
            require(i in classes.indices && j in classes.indices && i != j) {
                "Invalid class pair [$i, $j] at index $pairIdx for ${classes.size} classes."
            }
            val row = weights[pairIdx]
            require(row.size == featureDim) {
                "SVM weight row $pairIdx has length ${row.size}, expected $featureDim."
            }
            for (d in row.indices) {
                require(row[d].isFinite()) {
                    "Non-finite SVM weight at [$pairIdx, $d]."
                }
            }
            require(bias[pairIdx].isFinite()) {
                "Non-finite SVM bias at index $pairIdx."
            }
        }
    }

    val featureDimension: Int get() = featureDim
    val strategy: SvmMulticlassStrategy get() = SvmMulticlassStrategy.OVO
    val maxVotesPerClass: Int get() = classes.size - 1

    /**
     * Explicit in-app self-check for the bundled Guava Doctor production model contract:
     * 5 classes, 1280-D features, and 10 x 1280 OvO weights.
     */
    fun verifyProductionContract() {
        require(classes.size == ModelConstants.NUM_CLASSES) {
            "Model self-check failed: expected ${ModelConstants.NUM_CLASSES} classes, got ${classes.size}."
        }
        require(featureDimension == ModelConstants.FEATURE_DIMENSION) {
            "Model self-check failed: expected feature length ${ModelConstants.FEATURE_DIMENSION}, got $featureDimension."
        }
        require(weights.size == ModelConstants.EXPECTED_SVM_PAIRS) {
            "Model self-check failed: expected SVM weights shape ${ModelConstants.EXPECTED_SVM_PAIRS} x ${ModelConstants.FEATURE_DIMENSION}, got ${weights.size} rows."
        }
        for (k in weights.indices) {
            require(weights[k].size == ModelConstants.FEATURE_DIMENSION) {
                "Model self-check failed: SVM weight row $k has length ${weights[k].size}, expected ${ModelConstants.FEATURE_DIMENSION}."
            }
        }
        require(pairs.size == ModelConstants.EXPECTED_SVM_PAIRS && bias.size == ModelConstants.EXPECTED_SVM_PAIRS) {
            "Model self-check failed: expected ${ModelConstants.EXPECTED_SVM_PAIRS} OvO pairs and biases."
        }
    }

    /**
     * Runs OvO Linear SVM inference directly on the raw 1280-D MobileNetV2 feature vector
     * (StandardScaler is already folded into `weights` and `bias`).
     */
    fun predict(features: FloatArray): SvmPrediction {
        require(features.size == featureDimension) {
            "Expected $featureDimension-D feature vector, received ${features.size}-D."
        }
        for (idx in features.indices) {
            require(features[idx].isFinite()) {
                "Non-finite feature value at index $idx."
            }
        }

        val votes = IntArray(classes.size)
        val marginSums = FloatArray(classes.size)
        val pairwiseList = ArrayList<PairwiseSvmScore>(pairs.size)

        for (k in pairs.indices) {
            val (i, j) = pairs[k]
            val scoreK = sign * (dotProduct(weights[k], features) + bias[k])
            if (scoreK > 0f) {
                votes[i]++
            } else {
                votes[j]++
            }
            marginSums[i] += scoreK
            marginSums[j] -= scoreK
            pairwiseList += PairwiseSvmScore(
                pairIndex = k,
                classA = classes[i],
                classB = classes[j],
                rawScore = scoreK
            )
        }

        // Majority vote; ties strictly favor the lowest class index.
        var bestIdx = 0
        for (c in 1 until classes.size) {
            if (votes[c] > votes[bestIdx]) {
                bestIdx = c
            }
        }

        var runnerUpVotes = Int.MIN_VALUE
        for (c in classes.indices) {
            if (c != bestIdx && votes[c] > runnerUpVotes) {
                runnerUpVotes = votes[c]
            }
        }
        if (runnerUpVotes == Int.MIN_VALUE) runnerUpVotes = 0

        val winningVotes = votes[bestIdx]
        val voteMargin = (winningVotes - runnerUpVotes).toFloat()
        val confidenceTier = VoteConfidenceTier.fromVotes(winningVotes)

        val votesMap = linkedMapOf<GuavaLeafClass, Int>()
        val scoresMap = linkedMapOf<GuavaLeafClass, Float>()
        classes.forEachIndexed { index, leafClass ->
            votesMap[leafClass] = votes[index]
            scoresMap[leafClass] = votes[index].toFloat()
        }

        return SvmPrediction(
            predictedClass = classes[bestIdx],
            predictedIndex = bestIdx,
            winningVotes = winningVotes,
            maxVotes = maxVotesPerClass,
            votesByClass = votesMap,
            confidenceTier = confidenceTier,
            decisionScore = winningVotes.toFloat(),
            marginToRunnerUp = voteMargin,
            allScores = scoresMap,
            pairwiseScores = pairwiseList,
            calibratedConfidence = null,
            strategy = SvmMulticlassStrategy.OVO,
            isLowMarginUncertain = confidenceTier == VoteConfidenceTier.LOW
        )
    }

    /**
     * Continuous signed OvO margin sum for a single class, used strictly by spatial
     * perturbation/occlusion explainability so subtle patch perturbations produce smooth
     * attribution gradients without altering discrete OvO majority voting.
     */
    fun classSignedMarginSum(features: FloatArray, classIndex: Int): Float {
        require(features.size == featureDimension) {
            "Expected $featureDimension-D feature vector, received ${features.size}-D."
        }
        var sum = 0.0
        for (k in pairs.indices) {
            val (i, j) = pairs[k]
            if (i == classIndex || j == classIndex) {
                val scoreK = sign * (dotProduct(weights[k], features) + bias[k])
                sum += if (i == classIndex) scoreK.toDouble() else -scoreK.toDouble()
            }
        }
        return sum.toFloat()
    }

    /**
     * Returns the effective linear weight vector for `classIndex` directly in raw MobileNetV2
     * feature space (since StandardScaler is already folded into `weights`).
     */
    fun effectiveWeightsForClass(classIndex: Int): FloatArray {
        val combined = FloatArray(featureDimension)
        for (k in pairs.indices) {
            val (i, j) = pairs[k]
            if (i == classIndex) {
                val w = weights[k]
                for (d in 0 until featureDimension) combined[d] += sign * w[d]
            } else if (j == classIndex) {
                val w = weights[k]
                for (d in 0 until featureDimension) combined[d] -= sign * w[d]
            }
        }
        return combined
    }

    fun computePairwiseScores(features: FloatArray): List<PairwiseSvmScore> {
        require(features.size == featureDimension) {
            "Expected $featureDimension-D feature vector, received ${features.size}-D."
        }
        return pairs.mapIndexed { k, (i, j) ->
            val scoreK = sign * (dotProduct(weights[k], features) + bias[k])
            PairwiseSvmScore(
                pairIndex = k,
                classA = classes[i],
                classB = classes[j],
                rawScore = scoreK
            )
        }
    }

    private fun dotProduct(a: FloatArray, b: FloatArray): Float {
        var acc = 0.0
        for (i in a.indices) {
            acc += a[i].toDouble() * b[i].toDouble()
        }
        return acc.toFloat()
    }

    companion object {
        fun parseLabelsJson(labelsJson: String): List<GuavaLeafClass> {
            val arr = JSONArray(labelsJson.trim())
            require(arr.length() > 0) { "labels.json must contain a non-empty JSON array of class names." }
            return (0 until arr.length()).map { idx ->
                val raw = arr.getString(idx)
                GuavaLeafClass.fromLabelStrict(raw)
                    ?: throw IllegalArgumentException("Unknown class label '$raw' at index $idx in labels.json.")
            }
        }

        fun fromJson(
            weightsJson: String,
            labelsJson: String,
            enforceProductionContract: Boolean = true
        ): LinearSVMClassifier {
            val expectedLabels = parseLabelsJson(labelsJson)
            val root = JSONObject(weightsJson)

            val weightsClassesArr = root.getJSONArray("classes")
            val weightsClasses = (0 until weightsClassesArr.length()).map { idx ->
                val raw = weightsClassesArr.getString(idx)
                GuavaLeafClass.fromLabelStrict(raw)
                    ?: throw IllegalArgumentException("Unknown class label '$raw' at index $idx in svm_ovo_weights.json.")
            }
            require(weightsClasses == expectedLabels) {
                "Class order mismatch between labels.json ($expectedLabels) and svm_ovo_weights.json ($weightsClasses)."
            }

            val featureDim = root.getInt("feature_dim")
            val sign = root.getInt("sign")

            val pairsJson = root.getJSONArray("pairs")
            val pairs = (0 until pairsJson.length()).map { k ->
                val pairArr = pairsJson.getJSONArray(k)
                require(pairArr.length() == 2) {
                    "Expected [i, j] pair at index $k in svm_ovo_weights.json."
                }
                pairArr.getInt(0) to pairArr.getInt(1)
            }

            val weightsJsonArr = root.getJSONArray("weights")
            val weights = Array(weightsJsonArr.length()) { k ->
                val row = weightsJsonArr.getJSONArray(k)
                FloatArray(row.length()) { d ->
                    val v = row.getDouble(d).toFloat()
                    require(v.isFinite()) { "Non-finite SVM weight at [$k, $d]." }
                    v
                }
            }

            val biasJsonArr = root.getJSONArray("bias")
            val bias = FloatArray(biasJsonArr.length()) { k ->
                val v = biasJsonArr.getDouble(k).toFloat()
                require(v.isFinite()) { "Non-finite SVM bias at [$k]." }
                v
            }

            val classifier = LinearSVMClassifier(
                classes = expectedLabels,
                pairs = pairs,
                weights = weights,
                bias = bias,
                sign = sign,
                featureDim = featureDim
            )
            if (enforceProductionContract) {
                classifier.verifyProductionContract()
            }
            return classifier
        }
    }
}
