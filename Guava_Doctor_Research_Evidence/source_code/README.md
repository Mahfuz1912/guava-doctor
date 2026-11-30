# Audited Core ML & Persistence Source Code Index

All original source files remain untouched inside `app/src/main/java/com/guavacare/ai/`. To preserve a single source of truth without duplicating code across the repository, the exact audited files are indexed below (verbatim core excerpts are embedded in Section 23 of `../Guava_Doctor_Complete_Technical_Research_Evidence.md`):

| Component | Exact Repository Path | Lines |
| :--- | :--- | :-: |
| MobileNetV2 RGB Preprocessing (`[-1, 1]`, `224x224`, Direct `ByteBuffer`) | `app/src/main/java/com/guavacare/ai/ai/preprocessing/ImagePreprocessor.kt` | 74 |
| Image Quality & Non-Leaf Validation (`160x160` Laplacian, Luminance, HSV/YCbCr) | `app/src/main/java/com/guavacare/ai/ai/preprocessing/ImageQualityValidator.kt` | 297 |
| Dual-Output LiteRT MobileNetV2 Feature Extractor | `app/src/main/java/com/guavacare/ai/ai/featureextractor/TFLiteFeatureExtractor.kt` | 257 |
| Optional SAF `.tflite` Model Storage | `app/src/main/java/com/guavacare/ai/ai/featureextractor/ModelFileStorage.kt` | 124 |
| `StandardScaler` (`(x - mean) / scale`) | `app/src/main/java/com/guavacare/ai/ai/classifier/StandardScaler.kt` | 62 |
| `LinearSVMClassifier` (OvO & OvR + sklearn `_ovr_decision_function`) | `app/src/main/java/com/guavacare/ai/ai/classifier/LinearSVMClassifier.kt` | 209 |
| Explainability Engine (Path A SVM-Weighted CAM, Path B 5x5 Occlusion, Path C Mock) | `app/src/main/java/com/guavacare/ai/ai/explainability/HybridExplainabilityEngine.kt` | 353 |
| End-to-End Inference Orchestrator & Timing Instrumentation | `app/src/main/java/com/guavacare/ai/ai/inference/HybridInferenceEngine.kt` | 375 |
| Model Asset Health Validator | `app/src/main/java/com/guavacare/ai/ai/inference/ModelValidator.kt` | 183 |
| Inference Metrics & Prediction Sealed Outcomes | `app/src/main/java/com/guavacare/ai/ai/inference/PredictionResult.kt` | 50 |
| Model Constants & Paper Reference Metadata | `app/src/main/java/com/guavacare/ai/core/constants/ModelConstants.kt` | 40 |
| EXIF Orientation & App-Private Leaf Image Storage | `app/src/main/java/com/guavacare/ai/core/utils/LeafImageStorage.kt` | 134 |
| Room Database, DAO, Entity, and Repository | `app/src/main/java/com/guavacare/ai/data/local/database/ScanDatabase.kt`, `dao/ScanDao.kt`, `entities/ScanEntity.kt`, `data/repository/ScanRepository.kt` | 216 |
| Manual Dependency Injection Container | `app/src/main/java/com/guavacare/ai/di/AppContainer.kt` | 50 |
