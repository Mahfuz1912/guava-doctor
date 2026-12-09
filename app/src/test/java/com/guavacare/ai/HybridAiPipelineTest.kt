package com.guavacare.ai

import com.guavacare.ai.ai.classifier.LinearSVMClassifier
import com.guavacare.ai.ai.classifier.SvmMulticlassStrategy
import com.guavacare.ai.ai.classifier.VoteConfidenceTier
import com.guavacare.ai.ai.preprocessing.ImagePreprocessor
import com.guavacare.ai.ai.preprocessing.ImageQualityValidator
import com.guavacare.ai.domain.model.GuavaLeafClass
import com.guavacare.ai.domain.model.ScanRecord
import com.guavacare.ai.domain.usecase.OrchardInsightsCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HybridAiPipelineTest {

    @Test
    fun mobilenetV2PreprocessingNormalizesToMinusOneToOne() {
        val preprocessor = ImagePreprocessor()
        assertEquals(-1.0f, preprocessor.normalizeChannel(0), 1e-5f)
        assertEquals(0.0f, preprocessor.normalizeChannel(127.5f.toInt()), 0.01f)
        assertEquals(1.0f, preprocessor.normalizeChannel(255), 1e-5f)

        val rgbPixels = intArrayOf(0xFF007FFF.toInt()) // R=0, G=127, B=255
        val normalized = preprocessor.preprocessPixelsToFloatArray(rgbPixels)
        assertEquals(3, normalized.size)
        assertEquals(-1.0f, normalized[0], 1e-5f)
        assertEquals((127f / 127.5f) - 1f, normalized[1], 1e-5f)
        assertEquals(1.0f, normalized[2], 1e-5f)
    }

    @Test
    fun linearSvmOvoComputesVotesSignAndConfidenceTiersWithoutProbabilities() {
        val classes = listOf(
            GuavaLeafClass.ANTHRACNOSE,
            GuavaLeafClass.HEALTHY,
            GuavaLeafClass.NUTRIENT_STRESS,
            GuavaLeafClass.PEST_DAMAGE,
            GuavaLeafClass.SOOTY_MOLD
        )
        val pairs = listOf(
            0 to 1, 0 to 2, 0 to 3, 0 to 4,
            1 to 2, 1 to 3, 1 to 4,
            2 to 3, 2 to 4,
            3 to 4
        )
        // Make class 1 (Healthy) win all 4 of its pairwise contests -> 4/4 votes -> HIGH confidence.
        // Pair (0,1): score < 0 -> vote 1
        // Pairs (1,2), (1,3), (1,4): score > 0 -> vote 1
        val weights = Array(10) { FloatArray(2) { 0f } }
        val bias = floatArrayOf(
            -1.0f, // (0,1) -> 1
            1.0f,  // (0,2) -> 0
            1.0f,  // (0,3) -> 0
            1.0f,  // (0,4) -> 0
            1.0f,  // (1,2) -> 1
            1.0f,  // (1,3) -> 1
            1.0f,  // (1,4) -> 1
            1.0f,  // (2,3) -> 2
            1.0f,  // (2,4) -> 2
            1.0f   // (3,4) -> 3
        )
        val svm = LinearSVMClassifier(
            classes = classes,
            pairs = pairs,
            weights = weights,
            bias = bias,
            sign = 1,
            featureDim = 2
        )

        val pred = svm.predict(floatArrayOf(0.5f, -0.5f))
        assertEquals(GuavaLeafClass.HEALTHY, pred.predictedClass)
        assertEquals(1, pred.predictedIndex)
        assertEquals(4, pred.winningVotes)
        assertEquals(4, pred.maxVotes)
        assertEquals(VoteConfidenceTier.HIGH, pred.confidenceTier)
        assertEquals(SvmMulticlassStrategy.OVO, pred.strategy)
        assertNull(pred.calibratedConfidence)
        assertFalse(pred.isLowMarginUncertain)

        // Flip sign to -1: now class 4 (Sooty Mold) beats 0,1,2,3 except check exact flips:
        // (0,1): +1 -> 0; (0,2): -1 -> 2; (0,3): -1 -> 3; (0,4): -1 -> 4;
        // (1,2): -1 -> 2; (1,3): -1 -> 3; (1,4): -1 -> 4;
        // (2,3): -1 -> 3; (2,4): -1 -> 4; (3,4): -1 -> 4 -> class 4 gets 4 votes.
        val svmNegSign = LinearSVMClassifier(
            classes = classes,
            pairs = pairs,
            weights = weights,
            bias = bias,
            sign = -1,
            featureDim = 2
        )
        val predNeg = svmNegSign.predict(floatArrayOf(0.5f, -0.5f))
        assertEquals(GuavaLeafClass.SOOTY_MOLD, predNeg.predictedClass)
        assertEquals(4, predNeg.winningVotes)
        assertEquals(VoteConfidenceTier.HIGH, predNeg.confidenceTier)
    }

    @Test
    fun linearSvmOvoBreaksTiesDeterministicallyTowardLowestClassIndexAndMapsVoteTiers() {
        val classes = listOf(
            GuavaLeafClass.ANTHRACNOSE,
            GuavaLeafClass.HEALTHY,
            GuavaLeafClass.NUTRIENT_STRESS,
            GuavaLeafClass.PEST_DAMAGE,
            GuavaLeafClass.SOOTY_MOLD
        )
        val pairs = listOf(
            0 to 1, 0 to 2, 0 to 3, 0 to 4,
            1 to 2, 1 to 3, 1 to 4,
            2 to 3, 2 to 4,
            3 to 4
        )
        // Construct a 5-way cyclic tie where every class receives exactly 2 votes:
        // 0 beats 1,2; loses to 3,4 -> 2 votes
        // 1 beats 2,3; loses to 0,4 -> 2 votes
        // 2 beats 3,4; loses to 0,1 -> 2 votes
        // 3 beats 4,0; loses to 1,2 -> 2 votes
        // 4 beats 0,1; loses to 2,3 -> 2 votes
        val bias = floatArrayOf(
            1.0f,  // (0,1) -> 0
            1.0f,  // (0,2) -> 0
            -1.0f, // (0,3) -> 3
            -1.0f, // (0,4) -> 4
            1.0f,  // (1,2) -> 1
            1.0f,  // (1,3) -> 1
            -1.0f, // (1,4) -> 4
            1.0f,  // (2,3) -> 2
            1.0f,  // (2,4) -> 2
            1.0f   // (3,4) -> 3
        )
        val svm = LinearSVMClassifier(
            classes = classes,
            pairs = pairs,
            weights = Array(10) { FloatArray(2) { 0f } },
            bias = bias,
            sign = 1,
            featureDim = 2
        )

        val tiedPred = svm.predict(floatArrayOf(0f, 0f))
        assertEquals(GuavaLeafClass.ANTHRACNOSE, tiedPred.predictedClass)
        assertEquals(0, tiedPred.predictedIndex)
        assertEquals(2, tiedPred.winningVotes)
        assertEquals(VoteConfidenceTier.LOW, tiedPred.confidenceTier)
        assertTrue(tiedPred.isLowMarginUncertain)

        assertEquals(VoteConfidenceTier.HIGH, VoteConfidenceTier.fromVotes(4))
        assertEquals(VoteConfidenceTier.MEDIUM, VoteConfidenceTier.fromVotes(3))
        assertEquals(VoteConfidenceTier.LOW, VoteConfidenceTier.fromVotes(2))
        assertEquals(VoteConfidenceTier.LOW, VoteConfidenceTier.fromVotes(1))
    }

    @Test
    fun linearSvmSelfCheckRejectsWrongFeatureDimOrWeightRows() {
        val svmWrongDim = LinearSVMClassifier(
            classes = GuavaLeafClass.entries,
            pairs = listOf(
                0 to 1, 0 to 2, 0 to 3, 0 to 4,
                1 to 2, 1 to 3, 1 to 4,
                2 to 3, 2 to 4,
                3 to 4
            ),
            weights = Array(10) { FloatArray(64) { 0f } },
            bias = FloatArray(10) { 0f },
            sign = 1,
            featureDim = 64
        )
        var failed = false
        try {
            svmWrongDim.verifyProductionContract()
        } catch (e: IllegalArgumentException) {
            failed = e.message?.contains("1280") == true
        }
        assertTrue("Expected self-check to reject non-1280 feature_dim", failed)
    }

    @Test
    fun foliagePixelHeuristicAcceptsGreenAndYellowLeafColorsAndRejectsBlueSky() {
        val validator = ImageQualityValidator()
        assertTrue(validator.isPotentialLeafPixel(55, 138, 48))    // Healthy guava green
        assertTrue(validator.isPotentialLeafPixel(175, 170, 52))   // Nutrient-stressed chlorotic yellow-green
        assertTrue(validator.isPotentialLeafPixel(118, 112, 85))   // Sooty-mold olive-brown leaf
        assertFalse(validator.isPotentialLeafPixel(40, 120, 225))  // Blue sky
        assertFalse(validator.isPotentialLeafPixel(240, 240, 240)) // White blank wall
        assertFalse(validator.isPotentialLeafPixel(210, 155, 120)) // Human skin tone
        assertFalse(validator.isPotentialLeafPixel(210, 45, 50))   // Red artificial object
        assertTrue(validator.isLikelySkinTonePixel(210, 155, 120))
        assertFalse(validator.isLikelySkinTonePixel(55, 138, 48))
    }

    @Test
    fun orchardInsightsCalculatorSummarizesRecordsAccurately() {
        val now = 1_700_000_000_000L
        val records = listOf(
            ScanRecord(id = 1, imagePath = "/a.jpg", predictedClass = GuavaLeafClass.HEALTHY, decisionScore = 4f, inferenceTimeMs = 18, timestamp = now),
            ScanRecord(id = 2, imagePath = "/b.jpg", predictedClass = GuavaLeafClass.ANTHRACNOSE, decisionScore = 4f, inferenceTimeMs = 20, timestamp = now),
            ScanRecord(id = 3, imagePath = "/c.jpg", predictedClass = GuavaLeafClass.ANTHRACNOSE, decisionScore = 3f, inferenceTimeMs = 19, timestamp = now - 86_400_000L)
        )
        val summary = OrchardInsightsCalculator().calculate(records, nowMillis = now)
        assertEquals(3, summary.totalScans)
        assertEquals(1, summary.healthyCount)
        assertEquals(2, summary.affectedCount)
        assertEquals(GuavaLeafClass.ANTHRACNOSE, summary.mostFrequentCondition)
        assertEquals(7, summary.weeklyActivity.size)
        assertEquals(2, summary.weeklyActivity.last().count)
    }

    @Test
    fun spatialConvMapGlobalAveragePoolingMatchesAxis01Mean() {
        // Construct a [7, 7, 1280] feature map where channel c at cell (h, w) = c * 0.01 + (h * 7 + w) * 0.1
        val hSize = 7
        val wSize = 7
        val channels = 1280
        val spatialMap = Array(hSize) { h ->
            Array(wSize) { w ->
                FloatArray(channels) { c ->
                    (c * 0.01 + (h * wSize + w) * 0.1).toFloat()
                }
            }
        }
        val pooled = com.guavacare.ai.ai.featureextractor.TFLiteFeatureExtractor.globalAveragePoolSpatialMap(spatialMap)
        assertEquals(channels, pooled.size)
        // Mean of 0..48 is 24.0 -> mean(0.1 * (0..48)) = 2.4
        assertEquals(2.4f, pooled[0], 1e-4f)
        assertEquals(2.41f, pooled[1], 1e-4f)
        assertEquals((1279 * 0.01 + 2.4).toFloat(), pooled[1279], 1e-3f)
    }

    @Test
    fun calibratedConfidenceScorerComputesTemperatureSoftmaxAndRejectGate() {
        val classes = GuavaLeafClass.entries
        val wc = Array(5) { FloatArray(4) { 0f } }
        wc[0][0] = 2.0f
        wc[1][1] = 2.0f
        wc[2][2] = 2.0f
        wc[3][3] = 2.0f
        val bc = floatArrayOf(0f, 0f, 0f, 0f, 0f)

        val scorer = com.guavacare.ai.ai.classifier.ClassConfidenceScorer(
            classes = classes,
            wc = wc,
            bc = bc,
            featureDim = 4
        )

        val temp = 1.0981926862082734
        val rejectThreshold = 0.7863065013998632

        // Strong feature along class 0 -> high calibrated confidence -> NOT rejected
        val highConf = scorer.score(floatArrayOf(3.0f, 0f, 0f, 0f), temp, rejectThreshold)
        assertTrue("Expected high confidence > rejectThreshold, got ${highConf.confidence}", highConf.confidence > rejectThreshold)
        assertFalse(highConf.isRejected)
        assertEquals(1.0, highConf.probabilitiesByClass.values.sum().toDouble(), 1e-5)

        // Ambiguous feature -> low calibrated confidence -> REJECTED ("Not sure")
        val lowConf = scorer.score(floatArrayOf(0.2f, 0.15f, 0.1f, 0.05f), temp, rejectThreshold)
        assertTrue("Expected low confidence < rejectThreshold, got ${lowConf.confidence}", lowConf.confidence < rejectThreshold)
        assertTrue(lowConf.isRejected)
    }

    @Test
    fun honestAboutCopyMatchesExactRequirements() {
        val en = com.guavacare.ai.core.common.BilingualStrings.get(com.guavacare.ai.domain.model.AppLanguage.ENGLISH)
        assertEquals(
            "Trained on 5 classes: Healthy, Anthracnose, Nutrient Stress, Pest Damage, Sooty Mold. " +
                "Lab test accuracy about 94.6%. When the app is not sure it asks for a new photo " +
                "(this raises accuracy to about 97.6% on the photos it answers). " +
                "This is a decision-support aid, not a substitute for an agronomist.",
            en.modelInfoEvaluation
        )
        assertEquals("Not sure - please retake the photo", en.notSureTitle)
        assertEquals("Closest match: %s", en.closestMatchFormat)
        assertTrue(en.changelogV41.contains("v4.1"))
    }

    @Test
    fun bundledV41ModelAssetsAndSelfTestBundleExistAndLegacyFilesAreRemoved() {
        val assetsRoot = listOf(
            java.io.File("src/main/assets"),
            java.io.File("app/src/main/assets")
        ).first { it.exists() }

        val tfliteFile = java.io.File(assetsRoot, "models/guava_convmap_fp16.tflite")
        val appConfigFile = java.io.File(assetsRoot, "classifier/app_config.json")
        val classWeightsFile = java.io.File(assetsRoot, "classifier/class_weights.json")
        val weightsFile = java.io.File(assetsRoot, "classifier/svm_ovo_weights.json")
        val labelsFile = java.io.File(assetsRoot, "classifier/labels.json")
        val testVectorsFile = java.io.File(assetsRoot, "selftest/test_vectors.json")

        assertTrue("Missing guava_convmap_fp16.tflite", tfliteFile.exists() && tfliteFile.length() > 4_000_000L)
        assertTrue("Missing app_config.json", appConfigFile.exists() && appConfigFile.length() > 100L)
        assertTrue("Missing class_weights.json", classWeightsFile.exists() && classWeightsFile.length() > 100_000L)
        assertTrue("Missing svm_ovo_weights.json", weightsFile.exists() && weightsFile.length() > 100_000L)
        assertTrue("Missing labels.json", labelsFile.exists())
        assertTrue("Missing selftest/test_vectors.json", testVectorsFile.exists())

        // Verify FlatBuffer TFL3 magic header at bytes 4..7
        val header = ByteArray(8)
        tfliteFile.inputStream().use { assertEquals(8, it.read(header)) }
        assertEquals("TFL3", String(header, 4, 4, Charsets.US_ASCII))

        // Verify all 8 self-test images exist
        val expectedImages = listOf(
            "t0_Anthracnose.png",
            "t1_Anthracnose.png",
            "t2_Healthy.png",
            "t3_Healthy.png",
            "t4_Nutrient_Stress.png",
            "t5_Nutrient_Stress.png",
            "t6_Pest_Damage.png",
            "t7_Pest_Damage.png"
        )
        expectedImages.forEach { img ->
            val f = java.io.File(assetsRoot, "selftest/test_images/$img")
            assertTrue("Missing self-test image: $img", f.exists() && f.length() > 1_000L)
        }

        // Verify legacy files are completely removed
        listOf(
            "models/feature_extractor_fp16.tflite",
            "models/guava_features_fp16.tflite",
            "classifier/class_labels.json",
            "classifier/scaler_mean.json",
            "classifier/scaler_scale.json",
            "classifier/svm_coef.json",
            "classifier/svm_intercept.json"
        ).forEach { legacyRelPath ->
            assertFalse("Legacy asset should be deleted: $legacyRelPath", java.io.File(assetsRoot, legacyRelPath).exists())
        }

        val labelsText = labelsFile.readText()
        val weightsText = weightsFile.readText()
        val classWeightsText = classWeightsFile.readText()
        val appConfigText = appConfigFile.readText()

        assertTrue(labelsText.contains("\"Anthracnose\""))
        assertTrue(labelsText.contains("\"Healthy\""))
        assertTrue(labelsText.contains("\"Nutrient_Stress\""))
        assertTrue(labelsText.contains("\"Pest_Damage\""))
        assertTrue(labelsText.contains("\"Sooty_Mold\""))

        assertTrue(weightsText.contains("\"feature_dim\": 1280") || weightsText.contains("\"feature_dim\":1280"))
        assertTrue(weightsText.contains("\"pairs\""))
        assertTrue(weightsText.contains("\"weights\""))
        assertTrue(weightsText.contains("\"bias\""))
        assertTrue(weightsText.contains("\"sign\""))

        assertTrue(classWeightsText.contains("\"wc\""))
        assertTrue(classWeightsText.contains("\"bc\""))

        assertTrue(appConfigText.contains("\"guava_convmap_fp16.tflite\""))
        assertTrue(appConfigText.contains("\"temperature\""))
        assertTrue(appConfigText.contains("\"reject_threshold\""))
    }

    @Test
    fun bundledParityListUsesAllEightV41ImagesAndExactFilenameExtraction() {
        val choices = com.guavacare.ai.research.ResearchBenchmarkRunner.BUNDLED_PARITY_IMAGES
        assertEquals(8, choices.size)
        val expectedNames = listOf(
            "t0_Anthracnose.png",
            "t1_Anthracnose.png",
            "t2_Healthy.png",
            "t3_Healthy.png",
            "t4_Nutrient_Stress.png",
            "t5_Nutrient_Stress.png",
            "t6_Pest_Damage.png",
            "t7_Pest_Damage.png"
        )
        assertEquals(expectedNames, choices.map { it.displayName })
        assertTrue(choices.all { it.assetPath?.startsWith("selftest/test_images/") == true })

        assertEquals(
            "t0_Anthracnose.png",
            com.guavacare.ai.research.ResearchBenchmarkRunner.extractCleanFileName("primary:Download/t0_Anthracnose.png")
        )
        assertEquals(
            "my_field_leaf_07.jpg",
            com.guavacare.ai.research.ResearchBenchmarkRunner.extractCleanFileName("my_field_leaf_07.jpg")
        )
        assertEquals(
            "leaf_test.png",
            com.guavacare.ai.research.ResearchBenchmarkRunner.extractCleanFileName("/storage/emulated/0/DCIM/leaf_test.png")
        )
    }
}
