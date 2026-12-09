package com.guavacare.ai.core.constants

object ModelConstants {
    const val TFLITE_MODEL_ASSET_PATH = "models/guava_convmap_fp16.tflite"
    const val CLASSIFIER_DIR = "classifier"
    const val APP_CONFIG_ASSET_PATH = "classifier/app_config.json"
    const val CLASS_WEIGHTS_ASSET_PATH = "classifier/class_weights.json"
    const val SVM_OVO_WEIGHTS_ASSET_PATH = "classifier/svm_ovo_weights.json"
    const val LABELS_ASSET_PATH = "classifier/labels.json"
    const val SELF_TEST_VECTORS_ASSET_PATH = "selftest/test_vectors.json"
    const val SELF_TEST_ASSET_DIR = "selftest"
    const val ADVISORY_ASSET_PATH = "advisory/advisory_content.json"

    const val INPUT_IMAGE_SIZE = 224
    const val INPUT_CHANNELS = 3
    const val CONV_MAP_GRID_SIZE = 7
    const val FEATURE_DIMENSION = 1280
    const val NUM_CLASSES = 5
    const val EXPECTED_SVM_PAIRS = 10
    const val MAX_OVO_VOTES = NUM_CLASSES - 1

    // Image Quality Gate & Non-Leaf Detection defaults
    const val MIN_IMAGE_DIMENSION_PX = 224
    const val MIN_BLUR_LAPLACIAN_VARIANCE = 28.0
    const val MIN_MEAN_LUMINANCE = 28.0
    const val MAX_MEAN_LUMINANCE = 238.0
    const val MIN_FOLIAGE_PIXEL_RATIO = 0.09f
    const val MIN_CENTER_FOLIAGE_PIXEL_RATIO = 0.12f
    const val MAX_CENTER_SKIN_RATIO_WITHOUT_GREEN = 0.22f
    const val MAX_CENTER_NON_BOTANICAL_RATIO = 0.25f
    const val MAX_CENTER_NEUTRAL_RATIO = 0.80f

    // Low-confidence vote threshold (2 or fewer out of 4 OvO votes)
    const val LOW_CONFIDENCE_MAX_VOTES = 2
    const val MEDIUM_CONFIDENCE_VOTES = 3
    const val HIGH_CONFIDENCE_VOTES = 4

    // Legacy numeric margin constant preserved for benchmark schema compatibility
    const val LOW_MARGIN_WARNING_THRESHOLD = 0.35f

    // Model & evaluation metadata (v4.1 conv-map MobileNetV2 + OvO Linear SVM + temperature calibration)
    const val MODEL_VERSION_LABEL = "v4.1"
    const val RESEARCH_TITLE =
        "An Explainable Lightweight Hybrid Framework for Real-Time Guava Leaf Health Assessment: Insights from Bangladesh"
    const val REFERENCE_TEST_ACCURACY = "~94.6%"
    const val REFERENCE_SELECTIVE_ACCURACY = "~97.6%"
    const val REFERENCE_PARAMETER_COUNT = "~2.26M"
    const val REFERENCE_FEATURE_EXTRACTOR_SIZE = "~4.3 MB"
    const val REFERENCE_TOTAL_MODEL_SIZE = "~4.7 MB"
    const val REFERENCE_INFERENCE_TIME = "14.94 ms"
}
