# Guava Doctor — Complete Technical Documentation and Research Evidence Extraction

**Thesis Title:** *An Explainable Lightweight Hybrid Framework for Real-Time Guava Leaf Health Assessment: Insights from Bangladesh*  
**Proof-of-Concept Mobile System:** Guava Doctor (Android Application, v3.0, `versionCode = 6`)  
**Audit Date:** 2026-11-30  
**Audit Scope:** Read-only source code, Gradle build configuration, model FlatBuffer/JSON asset inspection, Firestore rules/schema review, and live local JVM/Robolectric unit test verification.  
**Framing Note:** The primary research contribution of this thesis is the **MobileNetV2–Linear SVM hybrid machine learning framework**. The Guava Doctor Android application serves strictly as an engineering **proof of concept (PoC)** demonstrating the feasibility of offline, lightweight, explainable on-device mobile deployment. No application source files were modified during this audit.

---

## 1. Application Overview

| Field | Verified Value | Source Reference |
| :--- | :--- | :--- |
| **Application Name** | `Guava Doctor` | `app/src/main/res/values/strings.xml`, `settings.gradle.kts`, `metadata.json` |
| **Version Name** | `3.0` | `app/build.gradle.kts:20` |
| **Version Code** | `6` | `app/build.gradle.kts:19` |
| **Application ID (Package Name)** | `com.aistudio.guavacare.bgvkmq` | `app/build.gradle.kts:16` |
| **Android Namespace / Primary Kotlin Package** | Namespace: `com.example` (`MainActivity`); Core code package: `com.guavacare.ai` | `app/build.gradle.kts:12`, `app/src/main/java/com/guavacare/ai/` |
| **Application Purpose** | Offline-capable Android proof-of-concept tool for field-based guava leaf health screening across five diagnostic classes (*Anthracnose*, *Healthy*, *Nutrient Stress*, *Pest Damage*, *Sooty Mold*) with bilingual English/Bangla guidance and visual attribution overlays. | `ModelConstants.kt`, `GuavaLeafClass.kt`, `advisory_content.json` |
| **Current Development Status** | Feature-complete v3.0 prototype built and verified via 49 passing local JVM/Robolectric unit tests; physical-device hardware benchmarking, airplane-mode end-to-end validation, and Python-vs-Android numerical parity testing remain **NOT TESTED ON PHYSICAL DEVICE**. | `app/build/test-results/testDebugUnitTest/`, Section 14, Section 18 |
| **Minimum Android SDK** | API 24 (Android 7.0 Nougat) | `app/build.gradle.kts:17` |
| **Target Android SDK** | API 36 | `app/build.gradle.kts:18` |
| **Compile SDK** | API 36 (minorApiLevel 1) | `app/build.gradle.kts:13` |
| **Programming Language** | Kotlin `2.4.21` (100% Kotlin source codebase) | `gradle/libs.versions.toml:11` |
| **UI Framework** | Jetpack Compose (BOM `2024.09.00`) + Material Design 3 | `app/build.gradle.kts:89,99`, `gradle/libs.versions.toml:12` |
| **ML Inference Runtime** | Google AI Edge LiteRT `2.3.2` (`org.tensorflow.lite.Interpreter` API) for MobileNetV2 FP16 feature extraction + pure-Kotlin `StandardScaler` & `LinearSVMClassifier` | `gradle/libs.versions.toml:43,99`, `TFLiteFeatureExtractor.kt`, `StandardScaler.kt`, `LinearSVMClassifier.kt` |

### Feature Classification Matrix

1. **Research-Related Core Features (Implemented in Code & Bundled Assets):**
   - On-device `224 × 224 × 3` RGB preprocessing normalized to `[-1.0, +1.0]` (`ImagePreprocessor.kt`).
   - Deterministic pre-inference image quality validation (resolution, luminance, 4-neighbor Laplacian sharpness, HSV/YCbCr botanical foliage heuristic & non-leaf rejection) (`ImageQualityValidator.kt`).
   - Dual-output MobileNetV2 FP16 LiteRT feature extraction producing both `[1, 1280]` pooled embeddings and `[1, 7, 7, 1280]` spatial feature maps (`TFLiteFeatureExtractor.kt`).
   - Pure-Kotlin `StandardScaler` (`(x - μ) / σ`) and One-vs-One (OvO) `LinearSVMClassifier` with scikit-learn-compatible `_ovr_decision_function` tie-breaking (`StandardScaler.kt`, `LinearSVMClassifier.kt`).
   - Low-margin uncertainty warning (`marginToRunnerUp < 0.35f`) without fabricating uncalibrated softmax probabilities (`LinearSVMClassifier.kt:104-106`, `ModelConstants.kt:30`).
   - Gradient-free on-device explainability via **SVM-Weighted MobileNetV2 Feature-Map CAM** (Path A, active with bundled dual-output `.tflite`) and automatic **5×5 Hybrid Occlusion Sensitivity** fallback (Path B, for single-output `.tflite`) (`HybridExplainabilityEngine.kt`).
   - On-device latency instrumentation per inference stage using `SystemClock.elapsedRealtime()` (`HybridInferenceEngine.kt:145-234`).
   - Local Room SQLite scan history persistence (`ScanDatabase.kt`, `ScanEntity.kt`) and local bilingual agronomic advisory (`advisory_content.json`).

2. **Supporting Application Features (Implemented in Code):**
   - CameraX live viewfinder with flash toggle, tap-to-focus, leaf alignment guide, and Android Photo Picker gallery import (`ScannerScreen.kt`).
   - Interactive explainability viewer with Original / Heatmap / Overlay toggle and opacity slider (`DiagnosisScreen.kt`).
   - Full English (`en`) and Bangla (`bn`) UI localization (`EnglishStrings.kt`, `BanglaStrings.kt`) and Light / Dark / System Material 3 theming (`Theme.kt`).
   - Orchard Insights dashboard summarizing local/cloud scan history (`InsightsScreen.kt`, `OrchardInsightsCalculator.kt`).
   - Optional Firebase Authentication (Google Sign-In via Jetpack Credential Manager + Email/Password) with Bangladesh Division/District/Upazila profile directory (`BangladeshLocations.kt`, `LoginScreen.kt`, `RegisterScreen.kt`, `ProfileScreen.kt`), guest 3-scan trial quota (`GUEST_FREE_SCAN_LIMIT = 3`), and Cloud Firestore scan synchronization (`CloudAccountRepository.kt`, `firestore.rules`).
   - Optional GitHub Releases OTA update checker and APK downloader/installer (`UpdateRepository.kt`, `ApkInstallerHelper.kt`, `ForceUpdateScreen.kt`).

### Validation of Practical Deployment Feasibility

The Guava Doctor application directly tests whether the proposed MobileNetV2–Linear SVM architecture can transition from a Google Colab Python research environment to a resource-constrained Android smartphone:
- **Lightweight Storage Footprint:** The entire deployed ML asset bundle occupies **`4,824,153 bytes` (`4.82 MB` decimal / `4.60 MiB` binary)** inside the APK (`assets/models/` + `assets/classifier/`), confirming compact deployability without cloud model hosting.
- **Zero-Server Inference:** All inference stages—EXIF orientation, quality screening, tensor construction, MobileNetV2 FP16 forward pass, feature standardization, 10-hyperplane OvO Linear SVM scoring, and spatial CAM heatmap generation—execute locally on device without network calls.
- **No Python/scikit-learn Runtime Dependency on Mobile:** By exporting `StandardScaler` (`mean_`, `scale_`) and linear primal SVM parameters (`coef_`, `intercept_`) to compact JSON and implementing the exact algebraic operations in Kotlin, the hybrid pipeline runs natively on Android using only LiteRT for the CNN backbone.

---

## 2. Technology Stack and Dependencies

All versions below are extracted directly from `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties`, `app/build.gradle.kts`, and `.github/workflows/release-apk.yml`. Unused/commented dependencies in `app/build.gradle.kts` (such as `firebase-ai`, `firebase-appcheck-*`, `retrofit`, `moshi`, `play-services-location`, `accompanist-permissions`) are explicitly excluded from active runtime dependencies.

| Technology | Actual Version | Purpose | Source File |
| :--- | :--- | :--- | :--- |
| **Kotlin** | `2.4.21` | Primary programming language (`org.jetbrains.kotlin.plugin.compose`) | `gradle/libs.versions.toml:11,105` |
| **Android Gradle Plugin (AGP)** | `9.1.1` | Android build toolchain with built-in Kotlin support | `gradle/libs.versions.toml:2,104` |
| **Gradle Wrapper** | `9.3.1` (`gradle-9.3.1-bin.zip`) | Build automation system | `gradle/wrapper/gradle-wrapper.properties:3` |
| **Java / JVM Target** | `JavaVersion.VERSION_11` (CI runner: Temurin JDK `21`) | Bytecode compatibility target (`compileOptions`) | `app/build.gradle.kts:59-60`, `.github/workflows/release-apk.yml:22` |
| **KSP (Kotlin Symbol Processing)** | `2.3.5` | Compile-time code generation for Room DAOs | `gradle/libs.versions.toml:13,106`, `app/build.gradle.kts:6,147` |
| **Jetpack Compose BOM** | `2024.09.00` | Declarative UI (`ui`, `ui-graphics`, `material3`, `material-icons-core/extended`, `ui-tooling-preview`) | `gradle/libs.versions.toml:12,56-72`, `app/build.gradle.kts:89,97-102` |
| **AndroidX Activity Compose** | `1.10.1` | `ComponentActivity`, `enableEdgeToEdge()`, Photo Picker & permission launchers | `gradle/libs.versions.toml:10,55`, `app/build.gradle.kts:92` |
| **AndroidX Core KTX** | `1.18.0` | Kotlin extensions (`Bitmap.scale`, `createBitmap`, `FileProvider`) | `gradle/libs.versions.toml:3,48`, `app/build.gradle.kts:103` |
| **AndroidX Lifecycle** | `2.8.7` | `lifecycle-runtime-ktx`, `lifecycle-runtime-compose`, `lifecycle-viewmodel-compose` | `gradle/libs.versions.toml:7-9,52-54`, `app/build.gradle.kts:106-108` |
| **Navigation Compose** | `2.8.9` | Single-activity Compose route navigation (`NavHost`) | `gradle/libs.versions.toml:14,63`, `app/build.gradle.kts:109` |
| **Google AI Edge LiteRT** | `2.3.2` (`com.google.ai.edge.litert:litert`) | On-device TensorFlow Lite / LiteRT CPU interpreter (`org.tensorflow.lite.Interpreter`) | `gradle/libs.versions.toml:43,99`, `app/build.gradle.kts:113` |
| **TFLite / LiteRT Delegates** | `NOT IMPLEMENTED` (CPU-only `Interpreter.Options().setNumThreads(4)`) | No GPU delegate (`litert-gpu` / `tensorflow-lite-gpu`) or NNAPI delegate configured in Gradle or Kotlin | `app/build.gradle.kts`, `TFLiteFeatureExtractor.kt:64-66` |
| **CameraX** | `1.5.0` (`core`, `camera2`, `lifecycle`, `view`) | Live viewfinder preview, tap-to-focus, torch control, still image capture | `gradle/libs.versions.toml:28-31,80-83`, `app/build.gradle.kts:93-96` |
| **AndroidX ExifInterface** | `1.3.7` | Reading EXIF orientation metadata to rotate captured/imported bitmaps upright | `gradle/libs.versions.toml:44,100`, `app/build.gradle.kts:105` |
| **Coil Compose** | `2.7.0` (`io.coil-kt:coil-compose`) | Asynchronous image display (`AsyncImage`) for leaf thumbnails and diagnosis preview | `gradle/libs.versions.toml:21,73`, `app/build.gradle.kts:112` |
| **OpenCV** | `NOT USED` | All image quality metrics (Laplacian variance, HSV/YCbCr foliage heuristics) are pure Kotlin on Android `Bitmap` | `app/build.gradle.kts`, `ImageQualityValidator.kt` |
| **Room Database** | `2.7.0` (`room-runtime`, `room-ktx`, `room-compiler`) | Local SQLite scan history database (`guavacare_scans.db`, table `leaf_scans`) | `gradle/libs.versions.toml:15-17,64-66`, `app/build.gradle.kts:110-111,147` |
| **Preferences DataStore** | `1.1.7` (`androidx.datastore:datastore-preferences`) | Local key-value settings (language, theme, quality gate, auto-save, guest scan counter) | `gradle/libs.versions.toml:36,88`, `app/build.gradle.kts:104` |
| **Firebase BoM** | `35.1.0` (`firebase-auth`, `firebase-firestore` active) | Optional user authentication and owner-isolated cloud scan sync (`firebase-ai` & AppCheck commented out) | `gradle/libs.versions.toml:38,90,94-95`, `app/build.gradle.kts:90,117,121` |
| **Google Services Plugin** | `4.5.0` | Processes `google-services.json` (`MissingGoogleServicesStrategy.WARN`) | `gradle/libs.versions.toml:40,108`, `app/build.gradle.kts:8,84` |
| **Credential Manager & GoogleID** | `1.5.0` (`credentials`, `credentials-play-services-auth`) + `1.1.1` (`googleid`) | Native Google Sign-In flow (`GetSignInWithGoogleOption`) | `gradle/libs.versions.toml:41-42,96-98`, `app/build.gradle.kts:122-124` |
| **OkHttp** | `4.10.0` (`com.squareup.okhttp3:okhttp`) | Optional HTTPS requests to GitHub Releases API for OTA app update checks and APK downloads | `gradle/libs.versions.toml:33,85`, `app/build.gradle.kts:131`, `UpdateRepository.kt` |
| **Kotlinx Coroutines** | `1.10.2` (`coroutines-core`, `coroutines-android`, `coroutines-test`) | Off-main-thread inference (`Dispatchers.Default`), storage/network I/O (`Dispatchers.IO`), `StateFlow` | `gradle/libs.versions.toml:18,24-25,67,76-77`, `app/build.gradle.kts:127-128,138` |
| **Dependency Injection** | Manual Constructor Injection (`AppContainer.kt`) | No Hilt, Dagger, or Koin; single `AppContainer` instantiated in `GuavaCareApplication` | `app/src/main/java/com/guavacare/ai/di/AppContainer.kt` |
| **Secrets Gradle Plugin** | `2.0.1` | Maps `.env` / `.env.example` into `BuildConfig` (no ML secrets used) | `gradle/libs.versions.toml:39,107`, `app/build.gradle.kts:7,78-82` |
| **Unit & UI Testing** | JUnit `4.13.2`, Robolectric `4.16.1`, AndroidX Test Core `1.6.1`, Ext JUnit `1.3.0`, Runner `1.6.2`, Espresso `3.7.0`, Compose UI Test (BOM) | Local JVM & Robolectric automated tests (`testDebugUnitTest`) and instrumented test harness (`androidTest`) | `gradle/libs.versions.toml:4-6,19-20,37`, `app/build.gradle.kts:134-145` |

---

## 3. Complete Project Architecture

### Relevant Project Directory Tree

```text
guava-doctor/
├── build.gradle.kts
├── settings.gradle.kts
├── metadata.json
├── firebase-blueprint.json
├── firestore.rules
├── gradle/
│   ├── libs.versions.toml
│   └── wrapper/gradle-wrapper.properties
├── .github/workflows/release-apk.yml
└── app/
    ├── build.gradle.kts
    └── src/
        ├── main/
        │   ├── AndroidManifest.xml
        │   ├── assets/
        │   │   ├── models/
        │   │   │   └── feature_extractor_fp16.tflite        (4,482,092 bytes)
        │   │   ├── classifier/
        │   │   │   ├── class_labels.json                    (519 bytes)
        │   │   │   ├── scaler_mean.json                     (26,004 bytes)
        │   │   │   ├── scaler_scale.json                    (25,827 bytes)
        │   │   │   ├── svm_coef.json                        (289,480 bytes)
        │   │   │   └── svm_intercept.json                   (231 bytes)
        │   │   └── advisory/
        │   │       └── advisory_content.json                (36,035 bytes)
        │   └── java/
        │       ├── com/example/
        │       │   └── MainActivity.kt
        │       └── com/guavacare/ai/
        │           ├── GuavaCareApplication.kt
        │           ├── ai/
        │           │   ├── preprocessing/
        │           │   │   ├── ImagePreprocessor.kt
        │           │   │   └── ImageQualityValidator.kt
        │           │   ├── featureextractor/
        │           │   │   ├── ModelFileStorage.kt
        │           │   │   └── TFLiteFeatureExtractor.kt
        │           │   ├── classifier/
        │           │   │   ├── StandardScaler.kt
        │           │   │   └── LinearSVMClassifier.kt
        │           │   ├── explainability/
        │           │   │   └── HybridExplainabilityEngine.kt
        │           │   └── inference/
        │           │       ├── HybridInferenceEngine.kt
        │           │       ├── ModelValidator.kt
        │           │       └── PredictionResult.kt
        │           ├── core/
        │           │   ├── common/ (AppStrings, EnglishStrings.kt, BanglaStrings.kt, BilingualStrings.kt)
        │           │   ├── constants/ (ModelConstants.kt, UpdateConstants.kt)
        │           │   ├── data/ (BangladeshLocations.kt)
        │           │   └── utils/ (LeafImageStorage.kt, ApkInstallerHelper.kt)
        │           ├── di/
        │           │   └── AppContainer.kt
        │           ├── domain/
        │           │   ├── model/ (GuavaLeafClass.kt, ScanRecord.kt, AppPreferences.kt, AuthModels.kt, AppUpdateModels.kt, ReleaseNotesFormatter.kt)
        │           │   └── usecase/ (OrchardInsightsCalculator.kt)
        │           ├── data/
        │           │   ├── local/
        │           │   │   ├── PreferencesRepository.kt
        │           │   │   ├── database/ScanDatabase.kt
        │           │   │   ├── dao/ScanDao.kt
        │           │   │   └── entities/ScanEntity.kt
        │           │   ├── remote/ (GoogleAuthHelper.kt, FirestoreErrorHandler.kt)
        │           │   └── repository/ (ScanRepository.kt, AdvisoryRepository.kt, CloudAccountRepository.kt, UpdateRepository.kt)
        │           └── presentation/
        │               ├── GuavaCareApp.kt
        │               ├── MainViewModel.kt
        │               ├── navigation/GuavaCareRoutes.kt
        │               ├── components/CommonComponents.kt
        │               ├── theme/ (Color.kt, Theme.kt, Type.kt)
        │               └── screens/ (home/, scanner/, diagnosis/, history/, insights/, about/, settings/, auth/, profile/, update/)
        ├── test/java/
        │   ├── com/example/ExampleRobolectricTest.kt
        │   └── com/guavacare/ai/ (HybridAiPipelineTest.kt, GuavaCareRobolectricTest.kt, GuavaCareComprehensiveQaTest.kt, AuthAndLocationFlowTest.kt, AppUpdateTest.kt)
        └── androidTest/
            ├── assets/parity/images/ (5 sample 224x224 leaf JPEGs)
            └── java/
                ├── com/example/ExampleInstrumentedTest.kt
                └── com/guavacare/ai/ui/Phase4UiIntegrationTest.kt
```

### Architectural Pattern and Layer Responsibilities

The application implements **MVVM (Model–View–ViewModel)** combined with a modular **Clean-Architecture-inspired separation** (`presentation`, `domain`, `data`, `ai`, `core`, `di`) wired via a single manual dependency container (`AppContainer.kt`):

- **Presentation Layer (`com.guavacare.ai.presentation.*`):**
  - Single-Activity Jetpack Compose host (`MainActivity.kt` -> `GuavaCareApp.kt`).
  - Centralized `MainViewModel.kt` exposing reactive `StateFlow` streams (`scanFlowState`, `preferences`, `scans`, `insights`, `modelHealth`, `authState`, `updateState`).
  - Adaptive navigation (`NavigationBar` on compact phones; `NavigationRail` on screens `>= 840.dp` in `GuavaCareApp.kt`).
- **Domain Layer (`com.guavacare.ai.domain.*`):**
  - Pure Kotlin domain models (`GuavaLeafClass`, `ScanRecord`, `UserPreferences`, `UserProfile`, `CloudScanRecord`, `AppReleaseInfo`) and pure calculation use case (`OrchardInsightsCalculator.kt`).
- **Machine Learning & Explainability Layer (`com.guavacare.ai.ai.*`):**
  - **Image Preprocessing:** `ImagePreprocessor.kt` (224×224 RGB `[-1, 1]` direct `ByteBuffer`), `ImageQualityValidator.kt` (resolution, luminance, Laplacian blur, botanical foliage check), plus `LeafImageStorage.kt` (EXIF orientation & bounded decoding).
  - **Feature Extraction:** `TFLiteFeatureExtractor.kt` (persistent LiteRT `Interpreter` with dual-output tensor contract validation), `ModelFileStorage.kt` (optional SAF `.tflite` import).
  - **Classification:** `StandardScaler.kt` and `LinearSVMClassifier.kt` (OvR & OvO primal linear hyperplanes).
  - **Explainability:** `HybridExplainabilityEngine.kt` (Path A: SVM-Weighted Feature-Map CAM; Path B: 5×5 Hybrid Occlusion Sensitivity; Path C: Dev Mock Contrast Map).
  - **Orchestration & Asset Validation:** `HybridInferenceEngine.kt`, `ModelValidator.kt`, `PredictionResult.kt`.
- **Data & Local Storage Layer (`com.guavacare.ai.data.*`):**
  - **Room SQLite:** `ScanDatabase.kt`, `ScanDao.kt`, `ScanEntity.kt`, wrapped by `ScanRepository.kt`.
  - **Preferences DataStore:** `PreferencesRepository.kt`.
  - **Bundled Static Advisory:** `AdvisoryRepository.kt` loading `assets/advisory/advisory_content.json`.
  - **Internal File Storage:** `LeafImageStorage.kt` (`filesDir/leaf_scans/`).
- **Optional Network Layer (`com.guavacare.ai.data.remote.*`, `CloudAccountRepository.kt`, `UpdateRepository.kt`):**
  - Strictly decoupled from on-device ML inference. Used only for optional Firebase Auth + Firestore scan backup/profile sync and optional GitHub Releases OTA update checks.

### System Architecture Diagram (Mermaid)

```mermaid
flowchart TB
    subgraph UI["Presentation Layer (Jetpack Compose + Material 3)"]
        ACT["MainActivity & GuavaCareApp\n(NavHost + Adaptive NavBar/NavRail)"]
        SCREENS["Screens: Home, Scanner (CameraX / Photo Picker),\nDiagnosis, History, Insights, Profile, About, Settings, Auth"]
        VM["MainViewModel\n(StateFlow + Coroutines)"]
        ACT --> SCREENS --> VM
    end

    subgraph AI["On-Device Hybrid AI Engine (100% Offline, Dispatchers.Default)"]
        MV["ModelValidator\n(TFL3 header & JSON status checks)"]
        IQV["ImageQualityValidator\n(160x160 Luminance, Laplacian, HSV/YCbCr)"]
        PREP["ImagePreprocessor\n(224x224 RGB, [-1,+1] FLOAT32 ByteBuffer)"]
        TFL["TFLiteFeatureExtractor (LiteRT 2.3.2)\nfeature_extractor_fp16.tflite (4 CPU threads)"]
        SCL["StandardScaler\nz = (x - mean) / scale (1280-D)"]
        SVM["LinearSVMClassifier\n10 OvO Hyperplanes -> _ovr_decision_function"]
        XAI["HybridExplainabilityEngine\nPath A: SVM-Weighted CAM [7x7x1280]\nPath B: 5x5 Occlusion Fallback"]
        HIE["HybridInferenceEngine"]
        HIE --> MV
        HIE --> IQV
        HIE --> PREP --> TFL
        TFL -->|"[1, 1280] Pooled"| SCL --> SVM
        TFL -->|"[1, 7, 7, 1280] Spatial"| XAI
        SCL --> XAI
        SVM --> XAI
    end

    subgraph LOCAL["Local Persistence & Bundled Assets (Offline)"]
        IMG["LeafImageStorage\n(EXIF orient + filesDir/leaf_scans/*.jpg)"]
        ROOM["Room SQLite (guavacare_scans.db)\nScanDatabase / ScanDao / ScanRepository"]
        DS["Preferences DataStore\n(Language, Theme, Quality Gate, Guest Quota)"]
        ADV["AdvisoryRepository\n(assets/advisory/advisory_content.json)"]
        ASSETS["Bundled ML Assets (4.82 MB / 4.60 MiB)\nmodels/*.tflite + classifier/*.json"]
    end

    subgraph NET["Optional Network Services (Non-Blocking)"]
        AUTH["Firebase Auth + Credential Manager\n(Google Sign-In & Email/Password)"]
        FS["Cloud Firestore\n/users/{uid}, /users/{uid}/scans, /email_registry"]
        OTA["UpdateRepository (OkHttp)\nGitHub Releases Latest API + APK Cache"]
    end

    VM --> HIE
    VM --> IMG
    VM --> ROOM
    VM --> DS
    VM --> ADV
    TFL -.-> ASSETS
    MV -.-> ASSETS
    VM -.-> AUTH
    VM -.-> FS
    VM -.-> OTA
```

---

## 4. Machine Learning Model Assets

Every ML asset under `app/src/main/assets/` was directly inspected on disk, including FlatBuffer binary parsing of `feature_extractor_fp16.tflite` and statistical parsing of all JSON parameter files.

### Complete Model Asset Inventory

| Exact Filename | Project-Relative Path | Format | Exact Bytes | Size (MB, 10⁶) | Size (MiB, 2²⁰) | Purpose | Data Type | Input Shape | Output / Parameter Shape | Quantization | Loading Mechanism |
| :--- | :--- | :--- | ---: | ---: | ---: | :--- | :--- | :--- | :--- | :--- | :--- |
| `feature_extractor_fp16.tflite` | `app/src/main/assets/models/feature_extractor_fp16.tflite` | TFLite FlatBuffer (`TFL3` v3, MLIR Converted) | `4,482,092` | `4.482092 MB` | `4.274456 MiB` | Dual-output MobileNetV2 feature extractor (GAP vector + pre-GAP spatial map for CAM) | Input/Outputs: `FLOAT32`; Weights: `FLOAT16` (104 tensors), `FLOAT32` (168 tensors), `INT32` (1 tensor) | `[1, 224, 224, 3]` (`serving_default_keras_tensor:0`) | Output 0: `[1, 7, 7, 1280]` (`StatefulPartitionedCall_1:1`); Output 1: `[1, 1280]` (`StatefulPartitionedCall_1:0`) | FP16 weight quantization (`FLOAT32` I/O & activations) | Zero-copy `FileChannel.map(READ_ONLY)` (`MappedByteBuffer`) via `assets.openFd()` (`noCompress += "tflite"` in `app/build.gradle.kts:67`) |
| `scaler_mean.json` | `app/src/main/assets/classifier/scaler_mean.json` | UTF-8 JSON | `26,004` | `0.026004 MB` | `0.024799 MiB` | scikit-learn `StandardScaler.mean_` vector | JSON float64 parsed to Kotlin `FloatArray` (Float32) | N/A | `1,280` (`min=0.004890`, `max=2.063315`, `zeros=0`) | Unquantized text JSON (`Float32` in RAM) | `context.assets.open()` -> `StandardScaler.fromJson()` (`org.json`) |
| `scaler_scale.json` | `app/src/main/assets/classifier/scaler_scale.json` | UTF-8 JSON | `25,827` | `0.025827 MB` | `0.024631 MiB` | scikit-learn `StandardScaler.scale_` vector | JSON float64 parsed to Kotlin `FloatArray` (Float32) | N/A | `1,280` (`min=0.035835`, `max=1.206651`, `zeros=0`) | Unquantized text JSON (`Float32` in RAM) | `context.assets.open()` -> `StandardScaler.fromJson()` (`org.json`) |
| `svm_coef.json` | `app/src/main/assets/classifier/svm_coef.json` | UTF-8 JSON | `289,480` | `0.289480 MB` | `0.276070 MiB` | Precomputed primal Linear SVM weight matrix `coef_` (no explicit support vectors exported) | JSON float64 parsed to `Array<FloatArray>` (Float32) | N/A | `10 × 1,280` (`12,800` weights; `min=-0.064709`, `max=0.058797`) | Unquantized text JSON (`Float32` in RAM) | `context.assets.open()` -> `LinearSVMClassifier.fromJson()` |
| `svm_intercept.json` | `app/src/main/assets/classifier/svm_intercept.json` | UTF-8 JSON | `231` | `0.000231 MB` | `0.000220 MiB` | Linear SVM pairwise hyperplane biases `intercept_` | JSON float64 parsed to `FloatArray` (Float32) | N/A | `10` (`min=-0.595668`, `max=0.634761`) | Unquantized text JSON (`Float32` in RAM) | `context.assets.open()` -> `LinearSVMClassifier.fromJson()` |
| `class_labels.json` | `app/src/main/assets/classifier/class_labels.json` | UTF-8 JSON | `519` | `0.000519 MB` | `0.000495 MiB` | Model metadata, ordered 5 class labels, OvO strategy, calibration flag (`false`) | JSON metadata object | N/A | `5` classes (`Anthracnose`, `Healthy`, `Nutrient Stress`, `Pest Damage`, `Sooty Mold`) | N/A | `context.assets.open()` -> `ModelValidator.kt` & `LinearSVMClassifier.kt` |
| *Probability Calibration Parameters* | *None* | *Not Present* | `0` | `0.000000 MB` | `0.000000 MiB` | Not exported (`"calibrated_probabilities_available": false` in `class_labels.json:25`) | N/A | N/A | N/A | N/A | N/A |
| *Support Vectors* | *None* | *Not Present* | `0` | `0.000000 MB` | `0.000000 MiB` | Collapsed mathematically into primal linear `coef_` (`10 × 1280`) during export | N/A | N/A | N/A | N/A | N/A |

### Separate Storage Footprint Breakdown

| Category | Included Files | Exact Bytes | Decimal MB (÷ 10⁶) | Binary MiB (÷ 2²⁰) |
| :--- | :--- | ---: | ---: | ---: |
| **1. CNN Feature Extractor Size** | `feature_extractor_fp16.tflite` (includes dual `[1, 7, 7, 1280]` spatial output) | `4,482,092` | `4.482 MB` | `4.274 MiB` |
| **2. StandardScaler Size** | `scaler_mean.json` + `scaler_scale.json` | `51,831` | `0.052 MB` | `0.049 MiB` |
| **3. Linear SVM Model Size** | `svm_coef.json` + `svm_intercept.json` + `class_labels.json` | `290,230` | `0.290 MB` | `0.277 MiB` |
| **4. Separate Explainability-Only Assets** | None (spatial `[1, 7, 7, 1280]` tensor is exposed natively inside `feature_extractor_fp16.tflite` at negligible FlatBuffer metadata overhead) | `0` | `0.000 MB` | `0.000 MiB` |
| **5. Total Deployed ML Asset Size** | All 6 files under `assets/models/` and `assets/classifier/` | **`4,824,153`** | **`4.824 MB`** | **`4.601 MiB`** |
| *Non-ML Bundled Advisory Asset (Excluded from ML total)* | `assets/advisory/advisory_content.json` | `36,035` | `0.036 MB` | `0.034 MiB` |
| **6. Debug APK File Size (Local Build Output)** | `app/build/outputs/apk/debug/app-debug.apk` (also `.build-outputs/app-debug.apk`) | `53,509,483` | `53.509 MB` | `51.031 MiB` |
| **7. Release APK File Size (v3.0)** | `NOT AVAILABLE` locally (`isMinifyEnabled = false` in `app/build.gradle.kts:46`; release APK built via GitHub Actions) | `NOT AVAILABLE` | `NOT AVAILABLE` | `NOT AVAILABLE` |

> **APK Size vs. ML Asset Size Distinction:** The `53.51 MB` debug APK size is dominated by multi-ABI native shared libraries (LiteRT `.so`, CameraX/Firebase/Jetpack dependencies, Compose Material Icons Extended, and uncompressed debug symbols with `isMinifyEnabled = false`). The deployed ML model assets themselves account for only **`4.82 MB` (`4.60 MiB`)**, i.e., **9.0%** of the unminified debug APK.

### Discrepancy Analysis: `14.03–14.04 MB` Reference Size vs. `4.82 MB` (`4.60 MiB`) Deployed Assets

**Finding (`DISCREPANCY IDENTIFIED`):** The previously documented total framework size of **`14.03 MB`** (hardcoded in `ModelConstants.kt:37` as `REFERENCE_TOTAL_MODEL_SIZE = "14.03 MB"`, displayed in `AboutResearchScreen`, and quoted in `README.md`) **does NOT match** the actual deployed Android ML asset footprint of **`4.82 MB` (`4.60 MiB`)**.

- **Why the Discrepancy Occurs:**
  1. `ModelConstants.REFERENCE_FEATURE_EXTRACTOR_SIZE = "4.28 MB"` closely matches the binary MiB size of `feature_extractor_fp16.tflite` (`4.274 MiB`, `4,482,092 bytes`).
  2. In Python/Google Colab, a serialized scikit-learn `SVC(kernel='linear')` object stores all **support vectors** (`support_vectors_` of shape `[N_sv, 1280]` in Float64) plus dual coefficients and/or an unquantized FP32 MobileNetV2 SavedModel/Keras file (`~9.1–14 MB`), yielding the `~14.03 MB` Python-side serialized footprint.
  3. For Android deployment, the linear SVM was reduced to its exact mathematical primal form (`coef_` of shape `10 × 1280` + `intercept_` of length `10` in JSON = `0.290 MB`), discarding redundant support vectors while preserving identical linear hyperplane geometry (`w^T z + b`). Combined with the FP16-quantized TFLite MobileNetV2 graph (`4.482 MB` decimal / `4.274 MiB` binary) and `StandardScaler` JSON (`0.052 MB`), the actual deployed on-device model footprint is **`4.82 MB` (`4.60 MiB`)** — a **65.6% reduction** compared to the `14.03 MB` Python-side reference figure.

---

## 5. Complete On-Device Inference Pipeline

### Stage-by-Stage Execution Trace (17 Stages)

| Stage | Pipeline Step | Responsible Class | Responsible Function | Exact Source File Path | Input | Processing Operation | Output | Key Parameters |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **1** | Camera / Gallery Image Acquisition | `ScannerScreen` (Composable) | `CameraCaptureContent`, `PickVisualMedia` launcher | `app/src/main/java/com/guavacare/ai/presentation/screens/scanner/ScannerScreen.kt` | Live CameraX `ImageCapture` or Android Photo Picker `Uri` | Captures JPEG to `filesDir/leaf_scans/capture_*.jpg` via `LeafImageStorage.createTempCaptureFile()` or copies picked `Uri` to internal storage | Local file path (`File`) or `Uri` | `ActivityResultContracts.PickVisualMedia` (zero storage permissions), `CAMERA` runtime permission |
| **2** | Image Decoding | `LeafImageStorage` | `decodeAndOrientBitmap()` / `importFromUri()` | `app/src/main/java/com/guavacare/ai/core/utils/LeafImageStorage.kt:30-102` | Image file path or `Uri` | Validates `image/*` MIME (gallery), reads bounds (`inJustDecodeBounds`), computes power-of-two `inSampleSize` while `w/s > 2880` or `h/s > 2880`, decodes as `ARGB_8888`; gallery imports re-saved as JPEG quality `92` | `Bitmap` (`ARGB_8888`) | `maxDimension = 1440` (threshold `maxDimension * 2 = 2880 px`), JPEG quality `92` |
| **3** | EXIF Orientation Correction | `LeafImageStorage` | `decodeAndOrientBitmap()` | `app/src/main/java/com/guavacare/ai/core/utils/LeafImageStorage.kt:104-131` | Decoded `Bitmap` + file path | Reads `ExifInterface.TAG_ORIENTATION` and applies `Matrix` rotation/flip for all 8 EXIF tags (`90`, `180`, `270`, `FLIP_H`, `FLIP_V`, `TRANSPOSE`, `TRANSVERSE`) | Upright `Bitmap` | `androidx.exifinterface.media.ExifInterface` `1.3.7` |
| **4** | Image Quality & Non-Leaf Validation | `ImageQualityValidator` (invoked twice: during preview staging in `MainViewModel` and inside `HybridInferenceEngine`) | `validate()` | `app/src/main/java/com/guavacare/ai/ai/preprocessing/ImageQualityValidator.kt:46-193` | Upright `Bitmap` | Checks `>= 224×224`, downsamples to `160×160`, computes ITU-R BT.601 luminance, 4-neighbor Laplacian variance, and full + center `60%×60%` HSV/YCbCr botanical foliage vs. skin/vivid/neutral ratios | `ImageQualityReport` (`isValid`, `isNonLeaf`, `issues`, metrics) | `MIN_DIM=224`, `LUM∈[28,238]`, `LAPLACIAN>=28.0`, `FOLIAGE>=0.09`, `CENTER_FOLIAGE>=0.12`; non-leaf always rejected (`HybridInferenceEngine.kt:149`) |
| **5** | RGB Conversion & Format Normalization | `ImagePreprocessor` | `resizeForModel()`, `preprocessToByteBuffer()` | `app/src/main/java/com/guavacare/ai/ai/preprocessing/ImagePreprocessor.kt:17-56` | Upright `Bitmap` | Copies to `Bitmap.Config.ARGB_8888` if needed; extracts channels via `Color.red(p)`, `Color.green(p)`, `Color.blue(p)` in strict **R-G-B** order | Packed RGB channel ints `[0..255]` | Channel order: RGB (`INPUT_CHANNELS = 3`) |
| **6** | Image Resizing | `ImagePreprocessor` | `resizeForModel()` | `app/src/main/java/com/guavacare/ai/ai/preprocessing/ImagePreprocessor.kt:23-31` | `ARGB_8888` `Bitmap` | Direct bilinear resize via `argb.scale(224, 224)` (`filter = true` default in AndroidX `Bitmap.scale`) without aspect-ratio cropping | `224 × 224` `ARGB_8888` `Bitmap` | `INPUT_IMAGE_SIZE = 224` |
| **7** | Pixel Normalization | `ImagePreprocessor` | `normalizeChannel()` | `app/src/main/java/com/guavacare/ai/ai/preprocessing/ImagePreprocessor.kt:72` | Int channel `c ∈ [0, 255]` | Applies `(c / 127.5f) - 1.0f` | Float32 `∈ [-1.0f, +1.0f]` | Exact `mobilenet_v2.preprocess_input` scale |
| **8** | Tensor Construction | `ImagePreprocessor` | `preprocessToByteBuffer()` | `app/src/main/java/com/guavacare/ai/ai/preprocessing/ImagePreprocessor.kt:42-55` | Normalized RGB floats | Allocates direct `ByteBuffer` (`ByteOrder.nativeOrder()`), writes interleaved NHWC floats `[1, 224, 224, 3]`, calls `rewind()` | `ByteBuffer` (`602,112 bytes`) | `1 × 224 × 224 × 3 × 4 = 602,112 bytes` |
| **9** | MobileNetV2 Feature Extraction | `TFLiteFeatureExtractor` | `extractFeatures()` | `app/src/main/java/com/guavacare/ai/ai/featureextractor/TFLiteFeatureExtractor.kt:92-131` | Direct `ByteBuffer` `[1, 224, 224, 3]` | Executes LiteRT `Interpreter.runForMultipleInputsOutputs()` (dual-output) or `run()` (single-output) on CPU with 4 threads | `FeatureExtractionOutput` | `numThreads = 4`, persistent singleton interpreter |
| **10** | Global Average Pooling & Spatial Map Output | `TFLiteFeatureExtractor` (executed inside TFLite graph) | `inspectInterpreterContract()`, `extractFeatures()` | `app/src/main/java/com/guavacare/ai/ai/featureextractor/TFLiteFeatureExtractor.kt:105-129,223-241` | Graph outputs | Dynamically detects Output 1 (`[1, 1280]` GAP pooled vector) and Output 0 (`[1, 7, 7, 1280]` final conv spatial map) | `featureVector: FloatArray(1280)` + `spatialFeatureMap: Array[7][7][1280]` | `FEATURE_DIMENSION = 1280` |
| **11** | Feature Standardization | `StandardScaler` | `transform()` | `app/src/main/java/com/guavacare/ai/ai/classifier/StandardScaler.kt:24-38` | `FloatArray(1280)` | Element-wise `z[i] = (x[i] - mean[i]) / scale[i]` (`scale[i] == 0f` guarded as `x[i] - mean[i]`) | Standardized `FloatArray(1280)` | Loaded from `scaler_mean.json` & `scaler_scale.json` |
| **12** | Linear SVM Classification | `LinearSVMClassifier` | `predict()`, `dotProduct()`, `aggregateOvoToOvr()` | `app/src/main/java/com/guavacare/ai/ai/classifier/LinearSVMClassifier.kt:63-169` | Scaled `FloatArray(1280)` | Computes 10 pairwise dot products (`Double` accumulator) + intercepts, aggregates OvO votes & continuous tie-breakers via sklearn `_ovr_decision_function`, selects argmax | `SvmPrediction` (`predictedClass`, `decisionScore`, `marginToRunnerUp`, `allScores`) | `strategy = OVO` (10 hyperplanes for 5 classes) |
| **13** | Probability / Confidence Estimation | `LinearSVMClassifier` | `predict()` | `app/src/main/java/com/guavacare/ai/ai/classifier/LinearSVMClassifier.kt:104` | `SvmPrediction` | **No probability calibration implemented.** Explicitly sets `calibratedConfidence = null` | `calibratedConfidence = null` | `calibrated_probabilities_available = false` |
| **14** | Low-Confidence / Low-Margin Handling | `LinearSVMClassifier` & `DiagnosisScreen` | `predict()` / low-margin warning card | `LinearSVMClassifier.kt:106`, `ModelConstants.kt:30`, `DiagnosisScreen.kt:279-307` | `marginToRunnerUp` (`bestScore - secondBestScore`) | Sets `isLowMarginUncertain = margin < 0.35f`; displays bilingual amber retake/confirmation warning banner when true | Boolean flag + UI warning card | `LOW_MARGIN_WARNING_THRESHOLD = 0.35f` |
| **15** | Explainability Generation | `HybridExplainabilityEngine` | `computeSvmWeightedFeatureMapCam()` (Path A) or `computeHybridOcclusionSensitivity()` (Path B) | `app/src/main/java/com/guavacare/ai/ai/explainability/HybridExplainabilityEngine.kt:63-213` | `spatialMap [7][7][1280]` (Path A) or source `Bitmap` (Path B) | Path A (active): projects `effectiveWeightsForClass(c) / scale` onto `[7,7,1280]`, ReLU, max-normalizes, maps to RGBA palette, bilinearly upscales `7×7 -> 224×224` | `ExplainabilityResult` (`heatmapBitmap: 224×224`, `gridWidth=7`, `gridHeight=7`, `generationTimeMs`) | Active path: `SVM_WEIGHTED_FEATURE_MAP_CAM`; Fallback: `gridSize = 5` (25 passes) |
| **16** | Result Presentation | `MainViewModel` & `DiagnosisScreen` | `runInferenceOnBitmap()`, `DiagnosisScreen()` | `MainViewModel.kt:1030-1049`, `DiagnosisScreen.kt:83-576` | `ScanFlowState.Ready`, `AdvisoryArticle` | Navigates to `ROUTE_DIAGNOSIS`; shows class name (EN+BN), severity pill, optional low-margin warning, interactive Original/Heatmap/Overlay toggle + opacity slider (default `0.55f`), bilingual advisory, metadata form, share action | Rendered Compose UI | Does **not** display raw SVM score, margin, or latency on screen |
| **17** | Local Scan History & Optional Cloud Storage | `MainViewModel`, `ScanRepository`, `CloudAccountRepository` | `persistPrediction()`, `saveScan()`, `uploadScanIfAbsent()` | `MainViewModel.kt:1038-1041,1126-1156`, `ScanRepository.kt:26-28`, `CloudAccountRepository.kt:353-407` | `PredictionResult`, orchard metadata | Inserts `ScanEntity` into Room `leaf_scans` table (auto-saved for all guest scans and when `autoSaveScans == true`); if signed in, asynchronously mirrors metadata (not image bytes) to Firestore `/users/{uid}/scans/{scanDocId}` | Persisted `localId: Long` + optional Firestore doc | Room DB `guavacare_scans.db`; image kept at `filesDir/leaf_scans/` |

### On-Device Inference Pipeline Flowchart (Mermaid)

```mermaid
flowchart TD
    A["1. Image Acquisition\nCameraX JPEG or Android Photo Picker URI"] --> B["2-3. LeafImageStorage.decodeAndOrientBitmap\nBounded ARGB_8888 decode (max 2880px) + EXIF Rotation"]
    B --> C["4a. Preview Staging Quality Check\nImageQualityValidator.validate() (160x160)"]
    C -->|"isNonLeaf == true"| NL1["NonLeafWarning State\n(Blocks Preview, Prompts Retake)"]
    C -->|"isNonLeaf == false"| P["Preview Confirmation Screen\n(User taps Analyze)"]
    P --> D["4b. Full Quality Gate inside HybridInferenceEngine\nLuminance [28..238], Laplacian >= 28.0, Foliage >= 9%/12%"]
    D -->|"isNonLeaf OR (strictGate && !isValid)"| QR["PredictionOutcome.QualityRejected\n(Non-leaf or blur/exposure warning)"]
    D -->|"Passed"| V["ModelValidator.inspect()\nVerify TFL3 header + 5 JSON classifier assets"]
    V -->|"Assets Missing"| MM["PredictionOutcome.ModelAssetsMissing\n(allowDevMockMode = false in production)"]
    V -->|"Ready"| E["5-8. ImagePreprocessor.preprocessToByteBuffer\nBitmap.scale(224,224) -> RGB -> (px/127.5)-1.0\nDirect FLOAT32 ByteBuffer [1,224,224,3] (602,112 B)"]
    E --> F["9-10. TFLiteFeatureExtractor (LiteRT 2.3.2, 4 CPU Threads)\nfeature_extractor_fp16.tflite (MappedByteBuffer)"]
    F -->|"Output 1: [1, 1280] GAP Vector"| G["11. StandardScaler.transform\nz_i = (x_i - mean_i) / scale_i"]
    G --> H["12-13. LinearSVMClassifier.predict (OvO, 10 hyperplanes)\nDouble dot product + _ovr_decision_function\ncalibratedConfidence = null"]
    H --> I{"14. Margin Check\nmarginToRunnerUp < 0.35f?"}
    I -->|"Yes"| U1["isLowMarginUncertain = true"]
    I -->|"No"| U2["isLowMarginUncertain = false"]
    F -->|"Output 0: [1, 7, 7, 1280] Spatial Map"| J["15. HybridExplainabilityEngine\nPath A (Active): SVM-Weighted Feature-Map CAM\nReLU(sum_k (w_eff[k]/scale[k]) * A[y,x,k])\n7x7 -> RGBA -> Bilinear 224x224"]
    H --> J
    G --> J
    U1 --> K["16. DiagnosisScreen UI\nClass (EN+BN), Severity, Low-Margin Banner,\nInteractive Overlay (alpha=0.55), Bilingual Advisory"]
    U2 --> K
    J --> K
    K --> L["17. Persistence\nRoom SQLite (leaf_scans) + Optional Firestore Sync"]
```

---

## 6. Image Preprocessing

Source files verified: `app/src/main/java/com/guavacare/ai/ai/preprocessing/ImagePreprocessor.kt` (lines 1–74) and `app/src/main/java/com/guavacare/ai/core/utils/LeafImageStorage.kt` (lines 30–132).

| Preprocessing Parameter | Actual Android Implementation | Expected Google Colab Research Configuration | Match Status |
| :--- | :--- | :--- | :--- |
| **Input Resolution** | `224 × 224` (`ModelConstants.INPUT_IMAGE_SIZE = 224`) | `224 × 224` | **EXACT MATCH** |
| **Color Channel Order** | `RGB` (`Color.red`, `Color.green`, `Color.blue` written sequentially at `ImagePreprocessor.kt:47-52`) | `RGB` (`3` channels) | **EXACT MATCH** |
| **Color Format** | Decoded/converted to `Bitmap.Config.ARGB_8888`, alpha stripped when writing RGB floats | 3-channel RGB | **EXACT MATCH** |
| **Pixel Data Type (Input Tensor)** | `FLOAT32` (4 bytes per channel) | `FLOAT32` | **EXACT MATCH** |
| **Tensor Shape & Batch Dim** | `[1, 224, 224, 3]` (NHWC, batch size `1`, validated at `TFLiteFeatureExtractor.kt:205-216`) | `[1, 224, 224, 3]` | **EXACT MATCH** |
| **Normalization Formula** | `(channel0To255 / 127.5f) - 1.0f` (`ImagePreprocessor.kt:72`) -> exact range `[-1.0f, +1.0f]` (`0 -> -1.0f`, `127.5 -> 0.0f`, `255 -> +1.0f`) | `tf.keras.applications.mobilenet_v2.preprocess_input` (`[-1, +1]`) | **EXACT MATCH** |
| **ByteBuffer Configuration** | `ByteBuffer.allocateDirect(1 * 224 * 224 * 3 * 4).order(ByteOrder.nativeOrder())` (`602,112 bytes`), `rewind()` before inference (`ImagePreprocessor.kt:42-55`) | Contiguous float32 NHWC tensor | **EXACT MATCH** |
| **EXIF Orientation Correction** | Implemented via `ExifInterface` for all 8 EXIF orientation constants (`LeafImageStorage.kt:104-131`) | N/A for pre-oriented dataset images; critical for mobile cameras | **IMPLEMENTED** |
| **Resize Algorithm** | `Bitmap.scale(224, 224)` (Android `Bitmap.createScaledBitmap(..., filter = true)` — bilinear interpolation) (`ImagePreprocessor.kt:26`) | Typically TensorFlow `tf.image.resize` (bilinear) or PIL resize | **MINOR INTERPOLATION DIFFERENCE POSSIBLE** |
| **Cropping / Aspect Ratio Handling** | **Direct non-uniform stretch (warping) to `224 × 224`** — NO center crop, NO letterboxing/padding (`ImagePreprocessor.kt:26`) | Standard `image_dataset_from_directory` / `img_to_array` resize (often direct resize unless center-cropped) | **POTENTIAL ASPECT-RATIO DISTORTION ON 4:3 / 16:9 CAMERA PHOTOS** |
| **Gallery Recompression** | Gallery imports are re-saved via `oriented.compress(Bitmap.CompressFormat.JPEG, 92, fos)` (`LeafImageStorage.kt:49`) — however, the in-memory `oriented` `Bitmap` decoded prior to re-saving is passed directly to inference on the first run; reopening from History loads the q92 JPEG | Original dataset image bytes | **NO RECOMPRESSION ON FIRST INFERENCE; JPEG q92 ON RELOAD** |
| **Feature Vector Output Dim** | `1,280` (`ModelConstants.FEATURE_DIMENSION = 1280`) | `1,280` | **EXACT MATCH** |

**Unit Test Verification:** `HybridAiPipelineTest.mobilenetV2PreprocessingNormalizesToMinusOneToOne` (`app/src/test/java/com/guavacare/ai/HybridAiPipelineTest.kt`) verifies `0 -> -1.0f`, `255 -> +1.0f`, and RGB ordering (`-1.0f, 0.0f, 1.0f`).

---

## 7. Image Quality Assessment and Non-Leaf Rejection

Source files verified: `app/src/main/java/com/guavacare/ai/ai/preprocessing/ImageQualityValidator.kt` (lines 1–297) and `app/src/main/java/com/guavacare/ai/core/constants/ModelConstants.kt` (lines 18–27).

### Exact Checks and Thresholds

All quality metrics (except minimum dimensions) are computed on a `160 × 160` bilinear-downsampled copy of the upright bitmap (`sampleSize = 160`, `ImageQualityValidator.kt:70-76`), with a dedicated center subject ROI spanning `20%..80%` along both axes (`60% × 60% = 96 × 96 = 9,216 pixels`, lines `83-84`).

| Check | Formula / Heuristic | Exact Threshold Constant | Issue Type | Enforcement Policy |
| :--- | :--- | :--- | :--- | :--- |
| **1. Minimum Dimensions** | `width < 224 \|\| height < 224` | `MIN_IMAGE_DIMENSION_PX = 224` | `INVALID_DIMENSIONS` | Immediate early return; rejected when `strictQualityGate == true` |
| **2. Underexposure (Too Dark)** | Mean ITU-R BT.601 luminance: `L = 0.299R + 0.587G + 0.114B` | `MIN_MEAN_LUMINANCE = 28.0` (`meanLum < 28.0`) | `TOO_DARK` | Rejected when `strictQualityGate == true` (default `true`) |
| **3. Overexposure (Too Bright)** | Mean luminance `L` | `MAX_MEAN_LUMINANCE = 238.0` (`meanLum > 238.0`) | `TOO_BRIGHT` | Rejected when `strictQualityGate == true` |
| **4. Blur / Out of Focus** | Variance of discrete 4-neighbor Laplacian on `160×160` grayscale: `Lap(x,y) = I(x,y-1)+I(x,y+1)+I(x-1,y)+I(x+1,y)-4·I(x,y)`; `Var = E[Lap²] - E[Lap]²` | `MIN_BLUR_LAPLACIAN_VARIANCE = 28.0` (`blurVariance < 28.0`) | `TOO_BLURRY` | Rejected when `strictQualityGate == true` |
| **5a. Insufficient Botanical Foliage** | Leaf pixel = `isChlorophyllGreenPixel` (`H ∈ [60°, 165°], S >= 0.12, V >= 0.08, G > B+5, G >= R-8`) OR `isOliveOrSootyLeafPixel` (`H ∈ [34°, 64°], S >= 0.11, V ∈ [0.08, 0.94], G >= B+10, (G-B) >= (R-G)`) | `foliageRatio < 0.09f` (`MIN_FOLIAGE_PIXEL_RATIO`) OR `centerFoliageRatio < 0.12f` (`MIN_CENTER_FOLIAGE_PIXEL_RATIO`) | `POTENTIALLY_NON_LEAF` | **ALWAYS ENFORCED** even when `strictQualityGate == false` (`HybridInferenceEngine.kt:149`), AND enforced upfront during preview staging (`MainViewModel.kt:938-945, 962-969`) |
| **5b. Dominant Human Skin (Selfie/Hand Rejection)** | YCbCr skin detector (`Cb ∈ [77, 127], Cr ∈ [133, 173]` plus RGB separation guards `R > 85, G > 40, B > 20, R > G+14, R > B+18`) | `(centerSkinRatio >= 0.22f && centerChlorophyllRatio < 0.25f)` OR `(centerSkinRatio > 0.12f && centerSkinRatio > centerFoliageRatio * 0.9f)` | `POTENTIALLY_NON_LEAF` | Always enforced |
| **5c. Dominant Non-Botanical Vivid Colors** | Blue/Cyan (`H ∈ [175°, 255°], S >= 0.20`), Purple/Pink (`H ∈ [255°, 340°], S >= 0.20`), Vivid Red/Orange (`H < 24° \|\| H > 340°, S >= 0.34, V >= 0.28`) | `centerNonBotanicalRatio >= 0.25f && centerFoliageRatio < 0.45f` | `POTENTIALLY_NON_LEAF` | Always enforced |
| **5d. Dominant Neutral/Achromatic Surface** | Low-saturation pixels (`S < 0.12`) | `centerNeutralRatio >= 0.80f && centerFoliageRatio < 0.16f` | `POTENTIALLY_NON_LEAF` | Always enforced |

### Critical Technical Assessment of the Quality Gate

- **Verified Strengths:** Unit tests (`GuavaCareRobolectricTest.kt`, `GuavaCareComprehensiveQaTest.kt`) confirm that all 5 real guava leaf parity images (including chlorotic *Nutrient Stress* and dark *Sooty Mold*) pass validation, while tiny, dark, overexposed, flat/blurry, blue-sky, and skin-dominated synthetic images are rejected.
- **Honest Limitations:**
  - It is a **color-space heuristic**, **NOT** a learned out-of-distribution (OOD) or guava-species detector. Any green non-guava object (e.g., mango leaf, grass, green shirt, green wall with texture) can bypass `POTENTIALLY_NON_LEAF` and will receive a forced prediction among the 5 guava classes.
  - **Multiple leaves**, overlapping foliage, and complex green orchard backgrounds are **NOT** detected or segmented.
  - Because `160×160` downsampling smooths fine textures, subtle motion blur on high-megapixel images may still exceed `blurVariance >= 28.0`.

---

## 8. MobileNetV2 Feature Extraction Implementation

Source files verified: `app/src/main/java/com/guavacare/ai/ai/featureextractor/TFLiteFeatureExtractor.kt` (lines 1–257) and `ModelFileStorage.kt` (lines 1–124).

- **Runtime Library:** `com.google.ai.edge.litert:litert:2.3.2` (imported via Java/Kotlin package `org.tensorflow.lite.Interpreter` and `org.tensorflow.lite.DataType`).
- **Model Loading & Priority Order (`TFLiteFeatureExtractor.kt:143-159`):**
  1. First checks app-private imported model (`filesDir/models/feature_extractor_fp16.tflite`) via `ModelFileStorage.hasImportedModel()`.
  2. Falls back to bundled APK asset (`assets/models/feature_extractor_fp16.tflite`) mapped read-only via `FileChannel.MapMode.READ_ONLY` (`MappedByteBuffer`). `app/build.gradle.kts:67` sets `androidResources { noCompress += "tflite" }` to guarantee uncompressed asset mapping.
- **Interpreter Lifecycle & Threading:**
  - Single persistent `Interpreter` instance cached in memory (`@Volatile private var interpreter: Interpreter?`), guarded by `synchronized(lock)` (`TFLiteFeatureExtractor.kt:49-90`).
  - Configured with `Interpreter.Options().apply { setNumThreads(4) }` (`TFLiteFeatureExtractor.kt:45,64-66`).
  - **Hardware Delegates:** Neither GPU delegate nor NNAPI delegate is added or configured. Inference runs purely on the LiteRT CPU backend (XNNPACK is enabled by default inside LiteRT's native CPU runtime where supported, though not explicitly instantiated in Kotlin code).
- **Dynamic Tensor Contract Verification (`TFLiteFeatureExtractor.kt:193-254`):**
  - Strictly requires Input 0 to be `DataType.FLOAT32` with exact shape `[1, 224, 224, 3]`.
  - Scans all output tensors (`outputTensorCount = 2` for the bundled model) to locate:
    - **Pooled Feature Output (`pooledOutputIndex`):** `FLOAT32` tensor of shape `[1, 1280]` (Output 1 in bundled file: `StatefulPartitionedCall_1:0`).
    - **Spatial Feature Map Output (`spatialOutputIndex`):** Optional `FLOAT32` 4D tensor of shape `[1, H, W, 1280]` (Output 0 in bundled file: `StatefulPartitionedCall_1:1` with shape `[1, 7, 7, 1280]`).
  - When `includeSpatialMap == true` and `spatialOutputIndex >= 0`, invokes `tflite.runForMultipleInputsOutputs(arrayOf(inputBuffer), outputs)` in a **single forward pass** (`TFLiteFeatureExtractor.kt:105-120`), extracting both the `1,280`-D feature vector and the `7 × 7 × 1,280` spatial activation map simultaneously.
- **JVM Test Host Caveat:** LiteRT native `.so` binaries (`libtensorflowlite_jni.so`) are Android ABI libraries and cannot execute on a standard Linux JVM under Robolectric. `HybridInferenceEngine.preloadAndVerifyPipeline()` (`HybridInferenceEngine.kt:74-96`) catches `UnsatisfiedLinkError` on JVM hosts so Robolectric tests can verify asset presence and JSON weight parsing without crashing, meaning **actual LiteRT forward-pass execution is NOT tested by local JVM unit tests**.

---

## 9. Feature Standardization (`StandardScaler`)

Source file verified: `app/src/main/java/com/guavacare/ai/ai/classifier/StandardScaler.kt` (lines 1–62).

- **Mathematical Formulation (`StandardScaler.kt:24-38`):**
  $$z_i = \begin{cases} x_i - \mu_i & \text{if } \sigma_i = 0 \\ \dfrac{x_i - \mu_i}{\sigma_i} & \text{if } \sigma_i \neq 0 \end{cases}, \quad i \in \{0, 1, \dots, 1279\}$$
  This matches `sklearn.preprocessing.StandardScaler.transform` (including the zero-variance guard where scikit-learn substitutes `scale_ = 1.0`).
- **Parameter Verification on Bundled Assets:**
  - `scaler_mean.json`: JSON object with `"dim": 1280` and `"values": [...]` (`1,280` finite values, `min = 0.004890`, `max = 2.063315`, `zeros = 0`).
  - `scaler_scale.json`: JSON object with `"dim": 1280` and `"values": [...]` (`1,280` finite values, `min = 0.035835`, `max = 1.206651`, `zeros = 0`).
- **Numerical Precision Note:** JSON values are serialized in double precision, parsed via `JSONArray.getDouble(idx).toFloat()`, validated with `require(v.isFinite())`, and evaluated in **32-bit IEEE 754 `Float`** (`StandardScaler.kt:28-37,55-56`). Compared to Python/NumPy `float64`, Float32 introduces negligible floating-point rounding (`~1e-7` relative epsilon).
- **Automated Test Verification:** Verified in `HybridAiPipelineTest.standardScalerMatchesSklearnAndHandlesZeroScale` and `GuavaCareRobolectricTest.realTrainedClassifierAssetsLoadAndComputeFiniteOvoScores`.

---

## 10. Linear SVM Classification Implementation

Source file verified: `app/src/main/java/com/guavacare/ai/ai/classifier/LinearSVMClassifier.kt` (lines 1–209) and `app/src/main/assets/classifier/class_labels.json`.

### Deployed SVM Specification

- **Estimator Origin (`class_labels.json:19-24`):** `sklearn_estimator = "SVC(kernel=linear)"`, `svm_kernel = "linear"`, `multiclass_strategy = "ovo"`.
- **Regularization Hyperparameter `C`:** The expected research parameter `C = 0.01` is **NOT RECORDED** in `class_labels.json` or anywhere in the Android codebase (`NOT AVAILABLE` in Android artifacts; must be verified from the Google Colab training notebook/script).
- **Ordered Class Mapping (`class_labels.json:5-18`, `GuavaLeafClass.kt`):**
  - `0` -> `Anthracnose` (`অ্যানথ্রাকনোজ`)
  - `1` -> `Healthy` (`সুস্থ পাতা`)
  - `2` -> `Nutrient Stress` (`পুষ্টির ঘাটতি`)
  - `3` -> `Pest Damage` (`পোকামাকড়ের আক্রমণ`)
  - `4` -> `Sooty Mold` (`সুটি মোল্ড`)
- **Primal Linear Formulation (`LinearSVMClassifier.kt:68-75, 137-143`):**
  - For $K = 5$ classes under One-vs-One (`OVO`), there are $\binom{5}{2} = 10$ pairwise linear hyperplanes ordered lexicographically: $(0,1), (0,2), (0,3), (0,4), (1,2), (1,3), (1,4), (2,3), (2,4), (3,4)$.
  - Each pairwise signed margin is computed with **64-bit `Double` accumulation** before casting to `Float`:
    $$f_{i,j}(\mathbf{z}) = \left(\sum_{d=0}^{1279} w_{(i,j),d} \cdot z_d\right) + b_{(i,j)}$$
- **OvO-to-OvR Aggregation (`aggregateOvoToOvr`, `LinearSVMClassifier.kt:149-169`):**
  Mirrors scikit-learn's `sklearn.utils.multiclass._ovr_decision_function`:
  - For each pair $(i, j)$ with signed score $s = f_{i,j}(\mathbf{z})$:
    - If $s > 0.0$, $\text{votes}[i] \mathrel{+}= 1$; else $\text{votes}[j] \mathrel{+}= 1$.
    - $\text{sumConf}[i] \mathrel{+}= s$ and $\text{sumConf}[j] \mathrel{-}= s$.
  - Final continuous OvR-equivalent class score for each class $c \in \{0, \dots, 4\}$:
    $$S_c(\mathbf{z}) = \text{votes}[c] + \frac{\text{sumConf}[c]}{3 \cdot (|\text{sumConf}[c]| + 1)}$$
  - Notice the tie-breaking adjustment term strictly lies within $(-1/3, +1/3)$, so majority votes dominate while continuous margins deterministically resolve ties without crossing integer vote boundaries.
- **Argmax Selection (`LinearSVMClassifier.kt:77-92`):** Selects $\hat{y} = \arg\max_c S_c(\mathbf{z})$ using strict `>` (lower class index wins exact float ties) and computes `marginToRunnerUp = bestScore - secondBestScore`.
- **Unit Test Verification:** Verified in `HybridAiPipelineTest.linearSvmOvrComputesExactDecisionScoresAndMargin`, `HybridAiPipelineTest.linearSvmOvoVotesAndTieBreakingSelectsWinningClass`, and `GuavaCareRobolectricTest.realTrainedClassifierAssetsLoadAndComputeFiniteOvoScores`.

---

## 11. Confidence, Margin, and Uncertainty Handling

- **No Fabricated Probabilities (Scientifically Honest Design):**
  - `class_labels.json:25` explicitly sets `"calibrated_probabilities_available": false`.
  - `LinearSVMClassifier.kt:104` explicitly sets `calibratedConfidence = null`.
  - **No softmax, sigmoid, or Platt scaling** is applied to SVM decision scores anywhere in the codebase.
- **Low-Margin Uncertainty Detection:**
  - `ModelConstants.kt:30`: `const val LOW_MARGIN_WARNING_THRESHOLD = 0.35f`.
  - `LinearSVMClassifier.kt:106`: `isLowMarginUncertain = margin < ModelConstants.LOW_MARGIN_WARNING_THRESHOLD`.
  - When `pred.isLowMarginUncertain == true`, `DiagnosisScreen.kt:279-307` displays a prominent amber warning card (`strings.lowMarginWarningTitle` / `strings.lowMarginWarningBody`) advising the grower to retake the photo in natural daylight or confirm with an agricultural officer.
- **UI Presentation vs. Database Persistence:**
  - **On `DiagnosisScreen.kt` (v3.0):** Intentionally designed for field farmers — renders **only** the bilingual predicted class name, severity badge, and (if applicable) the low-margin warning card. **Raw SVM `decisionScore`, `marginToRunnerUp`, per-class `allScores`, and `inferenceTimeMs` are NOT displayed in the v3.0 UI.**
  - **In Room SQLite (`ScanEntity.kt`) and Cloud Firestore (`CloudAccountRepository.kt`):** All quantitative metrics (`decisionScore`, `calibratedConfidence = null`, `marginToRunnerUp`, `allScoresJson` / `allScores`, `inferenceTimeMs`, `explanationMethod`) **are persisted** for research traceability and auditing.
  - **In `InsightsScreen.kt` / `OrchardInsightsCalculator.kt`:** Computes average calibrated confidence only over records with non-null `calibratedConfidence` (always `null` / hidden for the current uncalibrated SVM model).

---

## 12. Explainability Implementation

Source files verified: `app/src/main/java/com/guavacare/ai/ai/explainability/HybridExplainabilityEngine.kt` (lines 1–353), `HybridInferenceEngine.kt` (lines 190–209), `DiagnosisScreen.kt` (lines 76–113, 309–422), and `MainViewModel.kt` (lines 1179–1202).

### Crucial Methodological Distinction: Android SVM-Weighted Feature-Map CAM vs. Colab CNN Grad-CAM

> **Mandatory Thesis Clarification:** Android on-device explainability is **NOT CNN-head Grad-CAM**.
> - **Google Colab CNN Grad-CAM** requires backpropagation of a differentiable neural network class logit $\partial y^c / \partial A^k$ through a softmax classification head. A standalone scikit-learn Linear SVM placed after MobileNetV2 GAP has no neural classification head inside the TFLite graph, and LiteRT's standard `Interpreter` performs forward inference only (no autograd/backpropagation).
> - **Guava Doctor Android Path A (`SVM_WEIGHTED_FEATURE_MAP_CAM`)** instead computes a **gradient-free, closed-form linear projection** of the Linear SVM's feature-space weights (adjusted by `StandardScaler.scale`) directly onto MobileNetV2's final convolutional spatial activation tensor $A \in \mathbb{R}^{7 \times 7 \times 1280}$ prior to Global Average Pooling.

### Three Implemented Explainability Paths

1. **Path A — `SVM_WEIGHTED_FEATURE_MAP_CAM` (ACTIVE IN PRODUCTION with bundled dual-output `.tflite`):**
   - Triggered automatically whenever `feature_extractor_fp16.tflite` exposes the `[1, 7, 7, 1280]` spatial map (`HybridInferenceEngine.kt:192-198`), which is verified present in the bundled model.
   - **Mathematical Formulation (`HybridExplainabilityEngine.kt:63-104`, `LinearSVMClassifier.kt:115-135`):**
     - First, obtain effective linear class weights $\tilde{\mathbf{w}}_c \in \mathbb{R}^{1280}$ in standardized feature space:
       - For OvR: exact hyperplane $\tilde{\mathbf{w}}_c = \mathbf{w}_c$.
       - **For OvO (active bundled model):** signed sum of the 4 pairwise hyperplanes involving predicted class $c$:
         $$\tilde{\mathbf{w}}_c = \sum_{j > c} \mathbf{w}_{(c, j)} - \sum_{i < c} \mathbf{w}_{(i, c)}$$
         *(Technical Caveat: Because OvO decision aggregation applies non-linear vote counting plus bounded tie-breaking, this signed linear sum is a **linear aggregate approximation** across all pairwise boundaries of class $c$, rather than an exact derivative of the piecewise-constant OvO vote count. For OvR linear SVMs, it is mathematically exact up to the constant $-\sum_k (w_{c,k}\mu_k/\sigma_k)$ bias shift.)*
     - Next, fold in `StandardScaler` inverse scaling:
       $$\alpha_{c,k} = \begin{cases} \tilde{w}_{c,k} / \sigma_k & \text{if } \sigma_k \neq 0 \\ \tilde{w}_{c,k} & \text{if } \sigma_k = 0 \end{cases}$$
     - Compute the $7 \times 7$ spatial attribution map with ReLU (positive evidence only):
       $$M_c[y, x] = \max\!\left(0, \sum_{k=0}^{1279} \alpha_{c,k} \cdot A[y, x, k]\right), \quad y, x \in \{0, \dots, 6\}$$
     - Normalize by $\max_{y,x} M_c[y, x]$ to $[0, 1]$ (`normalizeGrid`, guarded at `1e-7f`).
     - Map each normalized cell $v \in [0, 1]$ through a custom 5-stop RGBA diagnostic ramp (`mapIntensityToColor`, lines `316-349`): deep indigo `(24,48,120)` -> teal `(18,128,165)` -> emerald `(92,198,96)` -> amber `(245,174,32)` -> crimson `(214,34,34)` with dynamic alpha `35 + 215 * v`.
     - Bilinearly upscale the `7 × 7` RGBA bitmap to `224 × 224` (`small.scale(224, 224)`, line `307`).
   - **Computational Cost:** Single `7 × 7 × 1,280 = 62,720` multiply-adds in Kotlin (no extra TFLite forward passes).

2. **Path B — `HYBRID_OCCLUSION_SENSITIVITY` (AUTOMATIC FALLBACK for single-output `.tflite`):**
   - Triggered only if a user imports a single-output `[1, 1280]` `.tflite` without a spatial map (`HybridInferenceEngine.kt:200-209`).
   - Divides the `224 × 224` image into a `5 × 5` grid (`gridSize = 5`, ~44×44 px patches), masks each patch with the normalized image mean RGB inside a single reused direct `FloatBuffer`, re-runs the **full TFLite + StandardScaler + Linear SVM pipeline 25 times**, and records $\Delta_c(g_y, g_x) = \max(0, S_c^{\text{base}} - S_c^{\text{occluded}})$.
   - **Latency Impact:** Requires `25×` full model inferences (only used as fallback; **not** triggered by the bundled dual-output model).

3. **Path C — `DEV_MOCK_VISUAL_CONTRAST` (Isolated Dev Mock + CRITICAL HISTORY REOPEN FINDING):**
   - Disabled for live scans (`allowDevMockMode = false` hardcoded at `MainViewModel.kt:1024`; `devMockModeEnabled = false` at `PreferencesRepository.kt:43`).
   - **CRITICAL AUDIT DISCREPANCY (`MainViewModel.kt:1179-1202`):** Because live CAM heatmaps are **not** persisted to disk when saving a scan, `MainViewModel.reopenSavedScan()` generates a `14 × 14` color-contrast heuristic via `HybridExplainabilityEngine().computeDevMockContrastMap(bitmap)` and **overwrites its `method` field** with the stored `record.explanationMethod` (e.g., `SVM_WEIGHTED_FEATURE_MAP_CAM`). Consequently:
     - **Immediate post-scan DiagnosisScreen:** Displays the **genuine** Path A SVM-Weighted Feature-Map CAM.
     - **Reopened scan from HistoryScreen:** Displays a **color-contrast fallback approximation** mislabeled with the original `explanationMethod` tag. Researchers capturing thesis screenshots MUST capture explainability screenshots **immediately after live inference**, NOT by reopening from History.

### Interactive Explainability Controls (`DiagnosisScreen.kt`)

- Three view-mode filter chips: **Original**, **Heatmap** (standalone `224×224` upscaled attribution map), and **Overlay** (default mode, blended over the leaf photo).
- Interactive opacity slider (`overlayOpacity`, range `0.0f..1.0f`, default **`0.55f`** at `DiagnosisScreen.kt:99`).

---

## 13. End-to-End User Workflow and UI/UX Evidence

### Implemented Screen & Navigation Inventory (`GuavaCareRoutes.kt`, `GuavaCareApp.kt`)

| Route Constant | Composable Screen | Source File | Access Mode | Key UI Elements & Research Role |
| :--- | :--- | :--- | :--- | :--- |
| `home` | `HomeScreen` | `screens/home/HomeScreen.kt` | Guest & Auth | Greeting header + Settings icon only on right; Hero banner; Quick Scan & Gallery Scan CTAs; Guest remaining-scan quota banner (when unauthenticated); **Orchard Insights clickable summary card** above Recent Scans; Recent Scans list |
| `scanner` | `ScannerScreen` | `screens/scanner/ScannerScreen.kt` | Guest (up to 3 scans) & Auth | CameraX live viewfinder, leaf alignment overlay, flash toggle, tap-to-focus, Photo Picker gallery button; Preview confirmation screen; Non-Leaf Warning modal; Quality Rejection modal; Processing stage indicator (`quality` -> `inference` -> `explainability`); `ModelMissingPanel` (with SAF `.tflite` import if absent) |
| `diagnosis` | `DiagnosisScreen` | `screens/diagnosis/DiagnosisScreen.kt` | Guest & Auth | Bilingual predicted class card + severity badge; Low-margin uncertainty card (`margin < 0.35f`); Interactive Explainability card (Original/Heatmap/Overlay + opacity slider); Bilingual symptoms, causes, prevention, management, and consultation advisory; Orchard/Plot/Notes save form; Plain-text Android share sheet |
| `history` | `HistoryScreen` | `screens/history/HistoryScreen.kt` | Auth Only | Search bar, 5-class filter chips, scan list with local thumbnails, detail dialog with Reopen & Delete actions |
| `insights` | `InsightsScreen` | `screens/insights/InsightsScreen.kt` | Auth Only (opened from Home Insights card) | Total scans, healthy vs. diseased counts, disease distribution bar breakdown, recent trend summary |
| `profile` | `ProfileScreen` | `screens/profile/ProfileScreen.kt` | Auth Only | Grower full name, email, Bangladesh Division/District/Upazila editor synced to Firestore, sign-out |
| `about` | `AboutScreen` | `screens/about/AboutScreen.kt` | Guest & Auth | App v3.0 summary, manual Check for Updates card, Research Overview link, Privacy Policy link (Top Share button & Open Settings item removed in v3.0) |
| `settings` | `SettingsScreen` | `screens/settings/SettingsScreen.kt` | Guest & Auth | Language selector (`English` / `বাংলা`), Theme selector (System/Light/Dark), Strict Quality Gate toggle, Leaf Guide toggle, Auto-Save toggle, local storage clear button, About Research & Privacy links (Grower Account card removed in v3.0) |
| `research` | `AboutResearchScreen` | `screens/settings/SettingsScreen.kt:504-610` | Guest & Auth | Thesis title, hybrid architecture specs, paper reference metrics (explicitly marked *"Not Guaranteed on All Devices"*), 5 bilingual diagnostic classes |
| `privacy_policy` | `PrivacyPolicyScreen` | `screens/settings/SettingsScreen.kt` | Guest & Auth | Local processing and optional cloud sync disclosure |
| `login` / `register` | `LoginScreen` / `RegisterScreen` | `screens/auth/` | Unauthenticated / Quota Reached | Google Sign-In (`CredentialManager`), Email/Password auth, Forgot Password dialog, cascading Bangladesh 8 Divisions / 64 Districts / Upazilas dropdowns |
| *(Blocking Overlay)* | `ForceUpdateScreen` | `screens/update/ForceUpdateScreen.kt` | Global (when remote release newer & `forceUpdate = true`) | Bilingual release notes, live APK download progress bar, `FileProvider` install intent |

- **Bilingual Localization:** All UI strings (`EnglishStrings.kt`, `BanglaStrings.kt`), all 5 disease names (`GuavaLeafClass.kt`), all quality messages (`ImageQualityValidator.kt`), all explainability descriptions (`HybridExplainabilityEngine.kt`), and all 5 agronomic advisory articles (`advisory_content.json`) are fully localized in English and Bangla (`GuavaCareComprehensiveQaTest.allBilingualStringsAreNonBlankInBothEnglishAndBangla` passes).
- **Accessibility & Testability:** Interactive controls consistently implement `>= 48.dp` touch targets (`defaultMinSize(48.dp)`), `contentDescription`, and `snake_case` `Modifier.testTag(...)` identifiers.

---

## 14. Android Performance Benchmarking

### Current Measured Evidence Status

| Metric / Target Hardware | Status | Verified Detail |
| :--- | :--- | :--- |
| **Target Device (Xiaomi Redmi Note 11, Snapdragon 680, 4 GB RAM)** | **`NOT AVAILABLE` / `NOT TESTED`** | No physical Android device or ADB access exists in the build environment, and no hardware benchmark logs, CSVs, or Logcat dumps are present in the repository. |
| **Previously Cited `14.94 ms` Latency** | **UNVERIFIED REFERENCE CONSTANT ONLY** | Appears solely as a hardcoded string `ModelConstants.REFERENCE_INFERENCE_TIME = "14.94 ms"` (`ModelConstants.kt:38`), displayed in `AboutResearchScreen` under `"Reference Paper Measurements (Not Guaranteed on All Devices)"`. **Must NOT be reported as a measured Redmi Note 11 Android runtime result.** |
| **Warm-up / Mean / Median / Min / Max / Std / P90 / P95 / P99 Latency** | **`NOT AVAILABLE`** | Must be collected on physical Redmi Note 11 hardware before thesis submission. |
| **Peak RAM / Battery / Thermal Measurements** | **`NOT AVAILABLE`** | Not recorded in project artifacts. |

### Existing On-Device Timing Instrumentation (`HybridInferenceEngine.kt`)

The application already measures live single-scan timings on device using `android.os.SystemClock.elapsedRealtime()` (millisecond resolution) and stores them in `InferenceMetrics` (`PredictionResult.kt:9-17`):
- `coldInitTimeMs`: `TFLiteFeatureExtractor.ensureInitialized()` (`TFLiteFeatureExtractor.kt:62,243`)
- `qualityCheckMs`: `ImageQualityValidator.validate()` (`HybridInferenceEngine.kt:145-147`)
- `preprocessingMs`: `ImagePreprocessor.preprocessToByteBuffer()` (`HybridInferenceEngine.kt:179-181`)
- `featureExtractionMs`: `TFLiteFeatureExtractor.extractFeatures()` (`TFLiteFeatureExtractor.kt:100,115,123`)
- `svmClassificationMs`: `StandardScaler.transform()` + `LinearSVMClassifier.predict()` (`HybridInferenceEngine.kt:185-188`)
- `explainabilityMs`: `HybridExplainabilityEngine` (`System.currentTimeMillis()`, `HybridExplainabilityEngine.kt:69,102`)
- `totalInferenceMs`: Computed as **`preprocessingMs + featureExtractionMs + svmClassificationMs`** (`HybridInferenceEngine.kt:211`) — notably **excluding** `qualityCheckMs` and `explainabilityMs`.

> **Timing Precision Limitation:** `SystemClock.elapsedRealtime()` and `System.currentTimeMillis()` have **1 ms integer quantization** (`Long`), which cannot accurately resolve sub-millisecond stages such as `StandardScaler + LinearSVM` (`< 1 ms` typically truncates to `0 ms`). High-precision benchmarking should use monotonic `System.nanoTime()`.

### PROPOSED BENCHMARK PROCEDURE (NOT YET EXECUTED)

To collect publication-grade latency measurements on the Xiaomi Redmi Note 11 (Snapdragon 680, 4 GB RAM) without modifying production app logic, run the following instrumented benchmark class via `gradle :app:connectedDebugAndroidTest` on the connected physical device (10 warm-up runs + 100 measured runs, batch size 1, identical `224×224` leaf image, airplane mode enabled, battery > 50%, screen awake):

```kotlin
// PROPOSED INSTRUMENTED BENCHMARK — NOT PRESENT IN PROJECT & NOT YET EXECUTED
// Place under app/src/androidTest/java/com/guavacare/ai/RedmiNote11LatencyBenchmarkTest.kt
@RunWith(AndroidJUnit4::class)
class RedmiNote11LatencyBenchmarkTest {
    @Test
    fun benchmarkEndToEndHybridPipelineOnPhysicalDevice() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val testCtx = InstrumentationRegistry.getInstrumentation().context
        val bitmap = testCtx.assets.open("parity/images/anthracnose_anthracnose_0003.jpg")
            .use { BitmapFactory.decodeStream(it) }

        val validator = ImageQualityValidator()
        val preprocessor = ImagePreprocessor()
        val modelValidator = ModelValidator(ctx)
        val extractor = TFLiteFeatureExtractor(ctx, numThreads = 4)
        val scaler = StandardScaler.fromJson(
            modelValidator.readAssetText(ModelConstants.SCALER_MEAN_ASSET_PATH),
            modelValidator.readAssetText(ModelConstants.SCALER_SCALE_ASSET_PATH)
        )
        val svm = LinearSVMClassifier.fromJson(
            modelValidator.readAssetText(ModelConstants.CLASS_LABELS_ASSET_PATH),
            modelValidator.readAssetText(ModelConstants.SVM_COEF_ASSET_PATH),
            modelValidator.readAssetText(ModelConstants.SVM_INTERCEPT_ASSET_PATH)
        )
        val xai = HybridExplainabilityEngine(preprocessor)

        // 1. Cold initialization time
        val coldStartNs = System.nanoTime()
        extractor.ensureInitialized()
        val coldInitMs = (System.nanoTime() - coldStartNs) / 1_000_000.0

        // 2. Warm-up (10 iterations, discarded)
        repeat(10) {
            val buf = preprocessor.preprocessToByteBuffer(bitmap)
            val ext = extractor.extractFeatures(buf, includeSpatialMap = true)
            val pred = svm.predict(scaler.transform(ext.featureVector))
            xai.computeSvmWeightedFeatureMapCam(ext.spatialFeatureMap!!, pred.predictedIndex, scaler, svm)
        }

        // 3. Measured runs (100 iterations, batch size = 1)
        val n = 100
        val preMs = DoubleArray(n); val tflMs = DoubleArray(n)
        val sclMs = DoubleArray(n); val svmMs = DoubleArray(n)
        val camMs = DoubleArray(n); val coreMs = DoubleArray(n); val fullMs = DoubleArray(n)

        for (i in 0 until n) {
            val t0 = System.nanoTime()
            validator.validate(bitmap)
            val t1 = System.nanoTime()
            val buf = preprocessor.preprocessToByteBuffer(bitmap)
            val t2 = System.nanoTime()
            val ext = extractor.extractFeatures(buf, includeSpatialMap = true)
            val t3 = System.nanoTime()
            val scaled = scaler.transform(ext.featureVector)
            val t4 = System.nanoTime()
            val pred = svm.predict(scaled)
            val t5 = System.nanoTime()
            xai.computeSvmWeightedFeatureMapCam(ext.spatialFeatureMap!!, pred.predictedIndex, scaler, svm)
            val t6 = System.nanoTime()

            preMs[i] = (t2 - t1) / 1e6; tflMs[i] = (t3 - t2) / 1e6
            sclMs[i] = (t4 - t3) / 1e6; svmMs[i] = (t5 - t4) / 1e6
            camMs[i] = (t6 - t5) / 1e6
            coreMs[i] = (t5 - t1) / 1e6 // Pre + TFLite + Scaler + SVM
            fullMs[i] = (t6 - t0) / 1e6 // Quality + Pre + TFLite + Scaler + SVM + CAM
        }
        extractor.close()
        // Log mean, std, min, median, P90, P95, P99, max and export CSV to app filesDir
    }
}
```

---

## 15. Offline Inference Verification

### Static Code Audit of Network Isolation

| Subsystem | Network Required? | Source Evidence |
| :--- | :--- | :--- |
| Image Acquisition, EXIF, Quality Gate | **No (100% Local)** | `ScannerScreen.kt`, `LeafImageStorage.kt`, `ImageQualityValidator.kt` |
| Preprocessing, MobileNetV2 FP16 LiteRT, StandardScaler, Linear SVM | **No (100% Local)** | `ImagePreprocessor.kt`, `TFLiteFeatureExtractor.kt`, `StandardScaler.kt`, `LinearSVMClassifier.kt` |
| SVM-Weighted Feature-Map CAM & Occlusion Explainability | **No (100% Local)** | `HybridExplainabilityEngine.kt` |
| Bilingual Agronomic Advisory | **No (100% Local)** | `AdvisoryRepository.kt` reads bundled `assets/advisory/advisory_content.json` |
| Scan History & Settings Storage | **No (100% Local)** | Room SQLite (`ScanDatabase.kt`) + DataStore (`PreferencesRepository.kt`) |
| Startup OTA Update Check | **Gracefully Skipped Offline** | `UpdateRepository.isNetworkAvailable()` checked before HTTP request; stays `Idle` offline |
| **Guest Quota & Auth Gate Nuance** | **Internet needed ONLY after 3 guest scans to sign in** | Guest users get `GUEST_FREE_SCAN_LIMIT = 3` offline scans (`MainViewModel.kt`, `AuthModels.kt`). Scan #4 triggers `ROUTE_LOGIN` (Firebase Auth requires network). **Already-signed-in users** remain offline-capable because FirebaseAuth caches credentials and `MainViewModel.kt:335-347` falls back to a local `UserProfile` if Firestore profile reads fail offline. |

### Physical Airplane-Mode Test Status

- **Actual End-to-End Airplane-Mode Verification on Physical Android Device:** **`NOT TESTED`** (must be verified on Redmi Note 11 with Wi-Fi and cellular disabled for both guest scans 1–3 and an already-authenticated session).

---

## 16. Visual Evidence and Screenshot Documentation

### Existing Image Assets in Workspace

- **21 Required v3.0 Research Screenshots (`01_home_dashboard.png` .. `21_low_confidence_warning.png`):** **`NOT AVAILABLE`** (must be captured on a physical Android device running Guava Doctor v3.0).
- **Automated Screenshot Harness Present in Code:** `app/src/androidTest/java/com/guavacare/ai/ui/Phase4UiIntegrationTest.kt` automates capturing 11 UI screenshots via `uiAutomation.takeScreenshot()`, but **has not been executed** in this environment (no emulator/ADB available) and references pre-v3.0 assumptions (e.g., tapping `nav_history` without signing in first).
- **Pre-Existing User-Uploaded Chat Attachments (`public/assets/aistudio/`):** 7 PNG files exist from earlier development turns (`image_049121a5.png`, `image_24c16d8a.png`, `image_5ca4b400.png`, `image_659b76b9.png`, `image_c6c7a730.png`, `image_d36a0909.png`, `image_ed6862a8.png`). They depict **earlier pre-v3.0 iterations** (e.g., v2.1->v2.3 update prompt and pre-v3.0 Home screen showing the old `Insights` bottom tab and top language toggle) and **must NOT be presented as v3.0 thesis screenshots**.

### Required 21-Screenshot Manual Collection Checklist (Physical Device, v3.0)

| # | Recommended Filename | Screen / State to Capture | Language / Mode |
| :-: | :--- | :--- | :--- |
| 01 | `01_home_dashboard.png` | Home Dashboard (signed-in, showing Settings-only top bar, Quick Scan, Orchard Insights card above Recent Scans, bottom nav: Home/Scan/History/Profile/About) | English |
| 02 | `02_home_dashboard_bn.png` | Home Dashboard in Bangla | Bangla |
| 03 | `03_camera_scanner.png` | Live CameraX viewfinder with leaf alignment guide and flash/gallery controls | English |
| 04 | `04_image_preview.png` | Captured/picked leaf preview confirmation before inference | English |
| 05 | `05_analysis_loading.png` | On-device processing progress overlay | English |
| 06 | `06_diagnosis_healthy.png` | Diagnosis result for *Healthy* guava leaf (immediately after live scan) | English |
| 07 | `07_diagnosis_anthracnose.png` | Diagnosis result for *Anthracnose* leaf (immediately after live scan) | English |
| 08 | `08_diagnosis_nutrient_stress.png` | Diagnosis result for *Nutrient Stress* leaf | English |
| 09 | `09_diagnosis_pest_damage.png` | Diagnosis result for *Pest Damage* leaf | English |
| 10 | `10_diagnosis_sooty_mold.png` | Diagnosis result for *Sooty Mold* leaf | English |
| 11 | `11_xai_original.png` | Explainability card in **Original** mode (live scan, NOT reopened from History) | English |
| 12 | `12_xai_heatmap.png` | Explainability card in **Heatmap** mode (live SVM-Weighted Feature-Map CAM) | English |
| 13 | `13_xai_overlay.png` | Explainability card in **Overlay** mode with opacity slider (`0.55`) | English |
| 14 | `14_advisory_bn.png` | Bilingual treatment & prevention advisory section | Bangla |
| 15 | `15_quality_rejected_non_leaf.png` | Non-leaf warning modal (e.g., hand/skin or non-foliage object rejected) | English or Bangla |
| 16 | `16_quality_rejected_blur_dark.png` | Blur or underexposure quality gate rejection dialog | English |
| 17 | `17_scan_history.png` | Authenticated Scan History list with class filter chips | English |
| 18 | `18_orchard_insights.png` | Orchard Insights screen (opened via Home Insights card) | English |
| 19 | `19_settings_screen.png` | Settings screen (Language, Theme, Quality Gate, Leaf Guide, Auto-Save) | English |
| 20 | `20_about_research.png` | About Research screen showing architecture & paper reference disclaimer | English |
| 21 | `21_low_confidence_warning.png` | Low-margin uncertainty warning banner (`marginToRunnerUp < 0.35f`) on Diagnosis screen | English |

---

## 17. Data Storage, Persistence, and Privacy/Security Analysis

### Local Storage Architecture

1. **Room SQLite Database (`guavacare_scans.db`, schema v1, `exportSchema = false`):**
   - Entity: `ScanEntity` (`tableName = "leaf_scans"`, `ScanEntity.kt:8-24`).
   - Columns: `id` (auto-generated PK), `imagePath`, `predictedClass`, `decisionScore`, `calibratedConfidence` (nullable, always `null` currently), `marginToRunnerUp`, `allScoresJson`, `inferenceTimeMs`, `timestamp`, `orchardName`, `plotId`, `notes`, `explanationMethod`, `isMockResult`.
   - Cascade cleanup: `ScanRepository.deleteScan()` and `deleteAllScans()` delete both Room rows and corresponding app-private image files (`ScanRepository.kt:46-59`).
2. **App-Private Leaf Image Storage (`LeafImageStorage.kt`):**
   - Saved exclusively under `context.filesDir/leaf_scans/`.
   - Path-traversal protection: `deleteImageSafely()` verifies `target.canonicalPath.startsWith(basePrefix)` before deleting (`LeafImageStorage.kt:67-68`).
3. **Preferences DataStore (`guavacare_preferences`, `PreferencesRepository.kt`):**
   - Stores `app_language`, `theme_mode`, `strict_quality_gate` (default `true`), `show_leaf_guide` (default `true`), `auto_save_scans` (default `true`), `dev_mock_mode` (read hardcoded to `false` at line `43`), `update_feed_url`, `guest_scan_count`.

### Optional Cloud Persistence & Security (`firestore.rules`, `firebase-blueprint.json`, `CloudAccountRepository.kt`)

- **Authentication:** Firebase Authentication supporting Google Sign-In via Jetpack Credential Manager (`GetSignInWithGoogleOption`) and Email/Password (`GoogleAuthHelper.kt`, `MainViewModel.kt`). No anonymous auth is used.
- **Zero-Trust Firestore Security Rules (`firestore.rules`):**
  - Global default-deny rule (`match /{document=**} { allow read, write: if false; }`, lines `7-9`).
  - `/users/{userId}` and `/users/{userId}/scans/{scanId}` strictly enforce `isSignedIn() && isOwner(userId)` (`request.auth.uid == userId`), field allowlists (`hasAll`/`hasOnly`), data-type and string-length limits, and enum validation (`predictedClass in ['Anthracnose', 'Healthy', 'Nutrient Stress', 'Pest Damage', 'Sooty Mold']`).
  - `/email_registry/{emailHash}` enforces one-email-one-account uniqueness across Google and Email/Password using immutable `SHA-256(lowercase email)` documents isolated to `request.auth.token.email` (`list`, `update`, `delete` all denied).
  - **Privacy Preservation for Images:** Leaf photo binary bytes are **NEVER uploaded** to Cloud Firestore or Firebase Storage — only diagnosis metadata and the originating device's `localImagePath` string are synced.
- **Android Manifest Permissions (`AndroidManifest.xml:9-12`):**
  - `CAMERA` (runtime-requested only for live viewfinder; hardware marked `android:required="false"`).
  - `INTERNET`, `ACCESS_NETWORK_STATE` (install-time; used only for optional auth/cloud sync and OTA update checks).
  - `REQUEST_INSTALL_PACKAGES` (used solely for user-initiated sideloading of downloaded GitHub Releases APKs via `FileProvider`).
  - Zero broad storage permissions (`READ_EXTERNAL_STORAGE` / `READ_MEDIA_IMAGES` are absent; Photo Picker is used).
- **Secrets Hygiene:** No API keys, passwords, or private tokens are hardcoded in Kotlin source code. Release signing credentials in `app/build.gradle.kts:29-33` are injected exclusively via environment variables (`KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`).

---

## 18. Automated Testing and Quality Assurance Evidence

### Live Test Execution Summary

Executed directly during this audit via `gradle :app:testDebugUnitTest --no-configuration-cache --console=plain` on **2026-11-30** (`06:11:08Z`–`06:11:36Z`):

- **Build Result:** `BUILD SUCCESSFUL` (51s)
- **Total JVM / Robolectric Unit Tests:** **`49` executed, `49` passed, `0` failed, `0` errors, `0` skipped**

| Test Suite (`app/build/test-results/testDebugUnitTest/`) | Tests | Passed | Failed | Skipped | Duration | Scope Verified |
| :--- | :-: | :-: | :-: | :-: | :-: | :--- |
| `TEST-com.guavacare.ai.HybridAiPipelineTest.xml` | 6 | 6 | 0 | 0 | `0.007 s` | `ImagePreprocessor` `[-1,1]` RGB scaling; `StandardScaler` formula & zero-scale guard; `LinearSVMClassifier` OvR & OvO voting/tie-breaking; foliage color heuristic; `OrchardInsightsCalculator` |
| `TEST-com.guavacare.ai.GuavaCareRobolectricTest.xml` | 8 | 8 | 0 | 0 | `0.567 s` | Real bundled `scaler_*.json` & `svm_*.json` loading & finite OvO scoring; non-TFLite rejection in `ModelFileStorage`; production mode never returns silent mocks; all 5 real `224×224` parity leaf images pass `ImageQualityValidator`; non-leaf rejected even when `strictQualityGate == false`; Room CRUD + safe file deletion; bilingual advisory loading |
| `TEST-com.guavacare.ai.GuavaCareComprehensiveQaTest.xml` | 13 | 13 | 0 | 0 | `2.138 s` | Quality validator edge cases (small/dark/bright/blurry/white-paper leaf); Bangla non-leaf warning & retake callback; `HybridExplainabilityEngine` CAM, contrast map, and zero-grid safety; `LeafImageStorage` boundary & corrupt import cleanup; `ScanRepository` metadata/JSON/deleteAll; Compose rendering of Home, Diagnosis, History, Settings, About, Privacy; non-blank EN/BN strings |
| `TEST-com.guavacare.ai.AuthAndLocationFlowTest.xml` | 14 | 14 | 0 | 0 | `5.439 s` | Guest 3-scan quota persistence; Bangladesh 8 Divisions / 64 Districts / Upazilas directory & cascading dropdown resets; Login/Forgot Password/Register/Profile UI; Google Auth error classification; v3.0 Home top-bar & Insights card; auth-gated History/Profile nav tabs; Settings Grower Account card removal |
| `TEST-com.guavacare.ai.AppUpdateTest.xml` | 7 | 7 | 0 | 0 | `5.655 s` | GitHub & custom release JSON parsing; bilingual release notes splitting; SemVer & `versionCode` comparison; APK ZIP magic validation; Force Update & About update UI states |
| `TEST-com.example.ExampleRobolectricTest.xml` | 1 | 1 | 0 | 0 | `13.532 s` | Android resource context string resolution |
| **TOTAL** | **49** | **49** | **0** | **0** | **`27.338 s` (suite sum)** | **All local JVM/Robolectric tests passing** |

### Explicit Testing Gaps (`NOT TESTED`)

1. **Android Instrumented Tests (`androidTest/`):** `Phase4UiIntegrationTest.kt` and `ExampleInstrumentedTest.kt` were **`NOT TESTED`** (no emulator/ADB available in environment).
2. **Real LiteRT Native Inference Execution:** Because Robolectric runs on Linux JVM without Android `.so` binaries, the actual `feature_extractor_fp16.tflite` forward pass is **`NOT TESTED`** by `testDebugUnitTest`.
3. **End-to-End Python vs. Android Numerical Parity:** Although 5 sample `224×224` leaf images exist under `app/src/androidTest/assets/parity/images/`, no reference Colab feature vectors or reference SVM scores JSON exist in the repo, and no Android-vs-Colab numerical tolerance test has been run (**`NOT TESTED`**).

---

## 19. Cross-Platform Parity Analysis: Google Colab Training vs. Android Deployment

| Pipeline Component | Google Colab Research Pipeline (Expected) | Guava Doctor Android Deployment (Verified in Code/Assets) | Parity Verification Status |
| :--- | :--- | :--- | :--- |
| **Input Resolution & Color** | `224 × 224 × 3` RGB | `224 × 224 × 3` RGB (`ImagePreprocessor.kt`) | **CODE VERIFIED (MATCH)** |
| **Pixel Normalization** | `mobilenet_v2.preprocess_input`: `(x / 127.5) - 1.0` -> `[-1, +1]` | `(channel / 127.5f) - 1.0f` -> `[-1.0f, +1.0f]` (`ImagePreprocessor.kt:72`) | **TEST VERIFIED (MATCH)** |
| **Aspect Ratio Handling** | Pre-resized / dataset loader resize | `Bitmap.scale(224, 224)` (direct stretch, no crop) | **POTENTIAL FIELD DRIFT ON NON-SQUARE PHOTOS** |
| **CNN Feature Extractor** | MobileNetV2 (ImageNet weights, `include_top=False`, GAP -> `1,280-D`) | `feature_extractor_fp16.tflite` (FP16 weights, Float32 I/O, Output 1 `[1,1280]`, Output 0 `[1,7,7,1280]`) | **ASSET VERIFIED; FP16 NUMERICAL DELTA NOT TESTED** |
| **Feature Standardization** | `sklearn.preprocessing.StandardScaler` (Float64) | `StandardScaler.kt` (`(x - mean) / scale`, Float32) | **MATH VERIFIED (Float32 vs Float64 ~1e-7)** |
| **Linear SVM Classifier** | `sklearn.svm.SVC(kernel='linear', C=0.01)` (OvO, 5 classes -> 10 hyperplanes) | `LinearSVMClassifier.kt` (`OVO`, 10×1280 `coef_` + 10 `intercept_`, Double dot product + exact `_ovr_decision_function`); `C=0.01` not stored in JSON | **ALGEBRA VERIFIED; `C=0.01` UNVERIFIED IN ANDROID ASSETS** |
| **End-to-End Numerical Prediction Equivalence** | Colab ground-truth predictions on test images | Android device LiteRT + Scaler + SVM predictions on identical test images | **`NOT TESTED` (High Priority Action)** |
| **Explainability Method** | CNN-head Grad-CAM (gradient-based) | Path A: Gradient-free **SVM-Weighted MobileNetV2 Feature-Map CAM** (`7×7` spatial map, signed OvO weight sum); Path B: `5×5` Occlusion fallback | **DIFFERENT METHOD (Must Be Distinguished Explicitly)** |
| **Classification Accuracy (`96.27%`)** | Measured in Google Colab on held-out test split | **NOT re-evaluated on Android device** (displayed only as reference paper metric) | **COLAB RESULT ONLY — NOT MEASURED ON ANDROID** |
| **Inference Latency (`14.94 ms`)** | Reference benchmark constant in `ModelConstants.kt:38` | **NOT measured on physical Redmi Note 11** | **`NOT TESTED ON PHYSICAL DEVICE`** |
| **Model Storage Footprint** | `~14.03 MB` (reference constant in `ModelConstants.kt:37`) | **`4.82 MB` (`4.60 MiB`)** total deployed ML assets | **DISCREPANCY IDENTIFIED (Android is 65.6% smaller due to FP16 + primal SVM JSON)** |

---

## 20. System Limitations and Threats to Validity

1. **Absence of Physical-Device Benchmarks (Internal / Evaluation Validity):** Inference latency, cold-start time, memory usage, and battery/thermal impact have not yet been measured on the target Xiaomi Redmi Note 11 (Snapdragon 680, 4 GB RAM).
2. **Untested Python-vs-Android Numerical Parity (Construct Validity):** FP16 weight quantization in `feature_extractor_fp16.tflite`, Android bilinear bitmap resizing (`Bitmap.scale`), and Float32 `StandardScaler` arithmetic could introduce minor activation drift relative to FP32 Keras/scikit-learn in Colab; end-to-end numerical parity on identical images remains untested.
3. **Closed-Set Classification & Heuristic Non-Leaf Gate (External Validity):** The Linear SVM always outputs one of 5 classes. `ImageQualityValidator` uses HSV/YCbCr color heuristics rather than an OOD detector, so green non-guava leaves or textured green backgrounds can bypass rejection.
4. **Aspect-Ratio Distortion on Real Smartphone Photos:** `ImagePreprocessor.resizeForModel()` stretches rectangular camera captures (e.g., 4:3 or 16:9) directly to `224 × 224` instead of center-cropping or letterboxing, which can distort lesion geometry compared to square training inputs.
5. **OvO Linear Weight Aggregation Approximation in Path A CAM:** Summing the 4 signed pairwise OvO hyperplanes (`effectiveWeightsForClass`) is a linear approximation of the non-linear OvO voting + tie-breaking rule, and omits the constant `-μ_k / σ_k` scaler offset. Furthermore, `7 × 7` spatial resolution upscaled 32× to `224 × 224` provides coarse region-level localization rather than pixel-accurate lesion segmentation.
6. **History Reopen Heatmap Fidelity Bug (`MainViewModel.kt:1179-1202`):** Reopening a previously saved scan displays a `14 × 14` color-contrast heuristic (`computeDevMockContrastMap`) rather than the original SVM-Weighted CAM, while copying the original `explanationMethod` label.
7. **Uncalibrated Decision Margins:** Without Platt scaling or isotonic calibration, `decisionScore` and `marginToRunnerUp` are uncalibrated OvO vote-plus-margin scores, and the `0.35f` low-margin threshold is a heuristic design parameter rather than a ROC-calibrated rejection threshold.
8. **Guest Trial Quota & Offline History Access:** Unauthenticated users are limited to 3 offline scans and cannot open `History` or `Insights` until signing in online, which constrains completely internet-free rural deployment unless an account is signed in beforehand.
9. **CPU-Only Execution & Unminified Debug APK:** No GPU/NNAPI LiteRT delegate is enabled, and `isMinifyEnabled = false` leaves the APK size large (`53.51 MB` debug) relative to the `4.82 MB` model payload.

---

## 21. Discrepancies Between Prior Documentation and Actual Implementation

Every discrepancy below was confirmed by cross-checking `README.md`, `ModelConstants.kt`, `AboutResearchScreen`, `PrivacyPolicyScreen`, and actual v3.0 Kotlin source code:

| # | Prior Documentation / In-App Claim | Actual v3.0 Implementation | Exact Evidence |
| :-: | :--- | :--- | :--- |
| **1** | Total model size reported as **`14.03 MB`** (`ModelConstants.kt`, `AboutResearchScreen`, `README.md`) | Actual deployed ML assets total **`4,824,153 bytes` (`4.82 MB` decimal / `4.60 MiB` binary)** | `assets/models/feature_extractor_fp16.tflite` (`4.48 MB`) + 5 JSON files (`0.34 MB`) |
| **2** | Reported inference latency of **`14.94 ms`** (`ModelConstants.kt:38`, `README.md`) | Hardcoded reference string only; **no Android hardware benchmark logs exist** | `ModelConstants.kt:38`; zero benchmark files in repo |
| **3** | `README.md` claims **Settings** exposes live Model Health & Diagnostics and `.tflite` import/reset | `SettingsScreen.kt` accepts those parameters in its function signature (`lines 68-73`) but **does NOT render them** in v3.0 UI (`.tflite` import appears only in `ScannerScreen`'s `ModelMissingPanel`) | `SettingsScreen.kt:61-260`, `ScannerScreen.kt` |
| **4** | `README.md` claims **Diagnosis Result Card** shows SVM decision score, runner-up margin, all-class score breakdown, and inference latency | v3.0 `DiagnosisScreen.kt` renders **only** bilingual class name, severity pill, and low-margin warning banner — **no numeric scores or ms latency are displayed** (they are stored in Room/Firestore only) | `DiagnosisScreen.kt:219-307` |
| **5** | `README.md` implies Guest bottom nav includes `History` | v3.0 `visibleTopLevelDestinations(isAuthenticated = false)` shows **only 3 tabs**: `Home`, `Scan`, `About`; `History` and `Profile` require sign-in | `GuavaCareRoutes.kt:82-89` |
| **6** | Saved scan reopening implies viewing the original AI explainability heatmap | `MainViewModel.reopenSavedScan()` runs `computeDevMockContrastMap(bitmap)` (color-contrast heuristic) and copies `record.explanationMethod` onto it | `MainViewModel.kt:1179-1202` |
| **7** | `PrivacyPolicyScreen` text (`EnglishStrings.kt:136`) states `"confidence"` is stored in Firestore | `calibratedConfidence` is **always `null`**; Firestore stores `decisionScore`, `marginToRunnerUp`, and `allScores` | `LinearSVMClassifier.kt:104`, `CloudAccountRepository.kt:375-386` |
| **8** | `PreferencesRepository` defines `DEV_MOCK_MODE` key and strings describe a Dev Mock toggle | `PreferencesRepository.kt:43` hardcodes `devMockModeEnabled = false` and `MainViewModel.kt:1024` hardcodes `allowDevMockMode = false` | `PreferencesRepository.kt:43`, `MainViewModel.kt:1024` |
| **9** | Research specification states Linear SVM `C = 0.01` | `C = 0.01` is **not recorded** in `class_labels.json` or any Android source file (`NOT AVAILABLE` in Android artifacts) | `app/src/main/assets/classifier/class_labels.json` |
| **10** | Informal references may conflate mobile explainability with Colab Grad-CAM | Android implements gradient-free **SVM-Weighted MobileNetV2 Feature-Map CAM** (`7×7` spatial projection with OvO signed weight sum) + `5×5` Occlusion fallback — **not Grad-CAM** | `HybridExplainabilityEngine.kt:63-213` |
| **11** | `Phase4UiIntegrationTest.kt` comment (`line 148`) mentions `"5x5 occlusion sensitivity takes ~4-10s"` and clicks `nav_history` as guest | Bundled `.tflite` is **dual-output** (uses fast Path A CAM, not 5×5 occlusion), and `nav_history` is hidden when unauthenticated in v3.0 | `Phase4UiIntegrationTest.kt:116,148`, `GuavaCareRoutes.kt:82-89` |

---

## 22. Scientific Framing Guidance for Thesis Section 4.4

When drafting **Section 4.4 (Final System Demonstration / Deployment Validation)** of the thesis, adhere strictly to the following scholarly framing:

1. **Position the Hybrid Framework First, Android App Second:** Frame the **MobileNetV2 + StandardScaler + Linear SVM** framework as the core scientific contribution, and introduce **Guava Doctor (v3.0)** strictly as a **proof-of-concept (PoC) mobile deployment artifact** built to verify offline feasibility, compact storage (`4.82 MB` / `4.60 MiB`), and visual interpretability on consumer Android hardware.
2. **Strictly Separate Colab Results from Android Measurements:**
   - Report classification accuracy (`96.27%`), precision/recall/F1, confusion matrices, and training hyperparameters (`C = 0.01`) strictly as **Google Colab offline evaluation results**.
   - Report deployed asset footprint (`4.82 MB` / `4.60 MiB`), software architecture, and verified JVM/Robolectric unit tests (`49/49`) as **Android implementation evidence**.
   - Only report Android inference latency (`ms`), cold-start time, and physical offline verification **after** running the Redmi Note 11 protocol in Section 14; never substitute `14.94 ms` as an Android device measurement.
3. **Explain the Size Reduction Accurately:** Highlight positively that exporting the linear SVM in primal form (`coef_`, `intercept_` JSON = `0.29 MB`) alongside FP16 MobileNetV2 (`4.48 MB` decimal / `4.27 MiB` binary) reduced the deployed on-device ML asset size to **`4.82 MB` (`4.60 MiB`)**, distinct from both the Python-side serialized size (`~14.03 MB`) and the full Android APK wrapper (`53.51 MB` debug).
4. **Describe Explainability Honestly:** Call the mobile heatmap **SVM-Weighted MobileNetV2 Feature-Map CAM** (and note the OvO signed-weight linear approximation + `5×5` occlusion fallback), explicitly distinguishing it from gradient-based CNN-head **Grad-CAM** used during Colab analysis.
5. **Acknowledge Proof-of-Concept Limitations Transparently:** Note the heuristic non-leaf gate, direct `224×224` resize warping, uncalibrated SVM margins (`margin < 0.35`), and the History-reopen heatmap limitation (capturing all thesis screenshots directly from live post-scan results).

---

## 23. Relevant Source Code Excerpts

All excerpts below are verbatim from the audited v3.0 source tree with zero credentials or secrets.

### 23.1 Exact MobileNetV2 RGB Preprocessing (`ImagePreprocessor.kt:34-73`)

```kotlin
fun preprocessToByteBuffer(source: Bitmap): ByteBuffer {
    val resized = resizeForModel(source)
    val pixels = IntArray(inputSize * inputSize)
    resized.getPixels(pixels, 0, inputSize, 0, 0, inputSize, inputSize)
    if (resized != source) {
        resized.recycle()
    }

    val buffer = ByteBuffer
        .allocateDirect(1 * inputSize * inputSize * ModelConstants.INPUT_CHANNELS * 4)
        .order(ByteOrder.nativeOrder())

    for (pixel in pixels) {
        val r = Color.red(pixel)
        val g = Color.green(pixel)
        val b = Color.blue(pixel)
        buffer.putFloat(normalizeChannel(r))
        buffer.putFloat(normalizeChannel(g))
        buffer.putFloat(normalizeChannel(b))
    }
    buffer.rewind()
    return buffer
}

fun normalizeChannel(channel0To255: Int): Float = (channel0To255 / 127.5f) - 1.0f
```

### 23.2 Dual-Output LiteRT Feature Extraction (`TFLiteFeatureExtractor.kt:92-131`)

```kotlin
fun extractFeatures(
    inputBuffer: ByteBuffer,
    includeSpatialMap: Boolean = true
): FeatureExtractionOutput {
    val meta = ensureInitialized()
    synchronized(lock) {
        val tflite = requireNotNull(interpreter) { "TFLite interpreter was closed." }
        inputBuffer.rewind()
        val startMs = SystemClock.elapsedRealtime()

        val pooledOut = Array(1) { FloatArray(ModelConstants.FEATURE_DIMENSION) }
        val spatialShape = meta.spatialMapShape

        if (includeSpatialMap && spatialOutputIndex >= 0 && spatialShape != null) {
            val h = spatialShape[1]
            val w = spatialShape[2]
            val c = spatialShape[3]
            val spatialOut = Array(1) { Array(h) { Array(w) { FloatArray(c) } } }
            val outputs = mutableMapOf<Int, Any>(
                pooledOutputIndex to pooledOut,
                spatialOutputIndex to spatialOut
            )
            tflite.runForMultipleInputsOutputs(arrayOf(inputBuffer), outputs)
            val duration = SystemClock.elapsedRealtime() - startMs
            return FeatureExtractionOutput(
                featureVector = pooledOut[0],
                spatialFeatureMap = spatialOut[0],
                inferenceTimeMs = duration
            )
        } else {
            tflite.run(inputBuffer, pooledOut)
            val duration = SystemClock.elapsedRealtime() - startMs
            return FeatureExtractionOutput(
                featureVector = pooledOut[0],
                spatialFeatureMap = null,
                inferenceTimeMs = duration
            )
        }
    }
}
```

### 23.3 Feature Standardization (`StandardScaler.kt:24-38`)

```kotlin
fun transform(features: FloatArray): FloatArray {
    require(features.size == mean.size) {
        "Expected ${mean.size}-D feature vector, received ${features.size}-D."
    }
    val output = FloatArray(features.size)
    for (i in features.indices) {
        val s = scale[i]
        output[i] = if (s == 0f) {
            features[i] - mean[i]
        } else {
            (features[i] - mean[i]) / s
        }
    }
    return output
}
```

### 23.4 Linear SVM OvO Decision & Aggregation (`LinearSVMClassifier.kt:63-169`)

```kotlin
fun predict(scaledFeatures: FloatArray): SvmPrediction {
    require(scaledFeatures.size == featureDimension) {
        "Expected $featureDimension-D scaled feature vector, received ${scaledFeatures.size}-D."
    }

    val rawHyperplaneScores = FloatArray(coef.size) { row ->
        dotProduct(coef[row], scaledFeatures) + intercept[row]
    }

    val classScores: FloatArray = when (strategy) {
        SvmMulticlassStrategy.OVR -> rawHyperplaneScores
        SvmMulticlassStrategy.OVO -> aggregateOvoToOvr(rawHyperplaneScores, classes.size)
    }
    // ... argmax & margin = bestScore - secondBestScore ...
    return SvmPrediction(
        predictedClass = classes[bestIdx],
        predictedIndex = bestIdx,
        decisionScore = bestScore,
        marginToRunnerUp = margin,
        allScores = scoresMap,
        calibratedConfidence = null,
        strategy = strategy,
        isLowMarginUncertain = margin < ModelConstants.LOW_MARGIN_WARNING_THRESHOLD
    )
}

private fun aggregateOvoToOvr(pairwiseScores: FloatArray, numClasses: Int): FloatArray {
    val votes = DoubleArray(numClasses)
    val sumConf = DoubleArray(numClasses)
    var pairIdx = 0
    for (i in 0 until numClasses) {
        for (j in i + 1 until numClasses) {
            val score = pairwiseScores[pairIdx++].toDouble()
            if (score > 0.0) votes[i] += 1.0 else votes[j] += 1.0
            sumConf[i] += score
            sumConf[j] -= score
        }
    }
    return FloatArray(numClasses) { c ->
        val transformed = sumConf[c] / (3.0 * (abs(sumConf[c]) + 1.0))
        (votes[c] + transformed).toFloat()
    }
}
```

### 23.5 Path A: SVM-Weighted MobileNetV2 Feature-Map CAM (`HybridExplainabilityEngine.kt:63-104`)

```kotlin
fun computeSvmWeightedFeatureMapCam(
    spatialMap: Array<Array<FloatArray>>,
    predictedClassIndex: Int,
    scaler: StandardScaler,
    svm: LinearSVMClassifier
): ExplainabilityResult {
    val startMs = System.currentTimeMillis()
    val height = spatialMap.size
    val width = spatialMap.first().size
    val channels = spatialMap.first().first().size

    val classWeights = svm.effectiveWeightsForClass(predictedClassIndex)
    val effectiveWeights = FloatArray(channels) { k ->
        val s = scaler.scale[k]
        if (s == 0f) classWeights[k] else classWeights[k] / s
    }

    val grid = Array(height) { FloatArray(width) }
    var maxVal = 0f
    for (y in 0 until height) {
        for (x in 0 until width) {
            var sum = 0.0
            val pixelChannels = spatialMap[y][x]
            for (k in 0 until channels) {
                sum += effectiveWeights[k].toDouble() * pixelChannels[k].toDouble()
            }
            val activated = max(0f, sum.toFloat())
            grid[y][x] = activated
            if (activated > maxVal) maxVal = activated
        }
    }

    val normalized = normalizeGrid(grid, maxVal)
    val heatmap = renderHeatmapBitmap(normalized, ModelConstants.INPUT_IMAGE_SIZE)
    return ExplainabilityResult(
        method = ExplanationMethodType.SVM_WEIGHTED_FEATURE_MAP_CAM,
        heatmapBitmap = heatmap,
        gridWidth = width,
        gridHeight = height,
        generationTimeMs = System.currentTimeMillis() - startMs
    )
}
```

---

## 24. Remaining Researcher Actions Required Before Thesis Submission

| Priority | Action Required | Target Environment | Why It Is Essential for Thesis Section 4.4 |
| :---: | :--- | :--- | :--- |
| **P1 (Critical)** | **Run Redmi Note 11 Performance Benchmark** (10 warm-up + 100 measured runs with `System.nanoTime()`, per-stage + end-to-end latency, cold init, peak RAM) | Physical Xiaomi Redmi Note 11 (Snapdragon 680, 4 GB RAM) | Replaces unverified `14.94 ms` reference constant with real, defensible Android runtime metrics |
| **P1 (Critical)** | **Run Python-vs-Android Numerical Parity Verification** on the 5 parity leaf images (and ideally 25–50 held-out test images): compare Colab FP32 vs. Android FP16 TFLite embeddings (`max abs diff`, cosine similarity), SVM scores, and top-1 predicted class agreement | Google Colab + Physical Redmi Note 11 | Proves FP16 conversion and Kotlin `StandardScaler`/`LinearSVMClassifier` preserve Colab classification accuracy on device |
| **P1 (Critical)** | **Capture v3.0 Visual Evidence Screenshots** (Section 16 checklist, especially live post-scan diagnosis & explainability overlays across all 5 classes) | Physical Redmi Note 11 running Guava Doctor v3.0 | Required visual figures for Section 4.4; **capture CAM overlays immediately after live scan, NOT after reopening from History** |
| **P2 (High)** | **Verify Physical Airplane-Mode Offline Execution** (guest scans 1–3 and pre-authenticated session scan + advisory + Room history persistence) | Physical Redmi Note 11 (Airplane Mode ON) | Confirms real-world rural offline deployment claim beyond static code inspection |
| **P2 (High)** | **Record Official v3.0 Release APK Size** from GitHub Actions build (`release-apk.yml`) and reconcile `14.03 MB` vs. `4.82 MB` (`4.60 MiB`) in thesis tables | GitHub Actions / Release artifact | Ensures thesis tables distinguish deployed ML assets (`4.82 MB` / `4.60 MiB`) from full APK size |
| **P3 (Medium)** | **Confirm SVM `C = 0.01` & Colab Training Provenance** directly from the training notebook used to export `svm_coef.json` | Google Colab training notebook | `C = 0.01` is absent from Android `class_labels.json` and must be traced to the Colab export script |

---

## 25. Final Evidence Traceability Matrix

Allowed verification statuses used strictly below:
- `VERIFIED IN SOURCE CODE`
- `VERIFIED BY AUTOMATED TEST`
- `VERIFIED IN ASSETS`
- `PARTIALLY IMPLEMENTED`
- `NOT TESTED ON PHYSICAL DEVICE`
- `NOT AVAILABLE`
- `DISCREPANCY IDENTIFIED`

| ID | Technical Claim / Requirement | Verification Status | Exact Evidence Pointer |
| :-: | :--- | :--- | :--- |
| **E-01** | App identity: Guava Doctor v3.0 (`versionCode = 6`, `minSdk = 24`, `targetSdk = 36`) | `VERIFIED IN SOURCE CODE` | `app/build.gradle.kts:13-20`, `settings.gradle.kts`, `strings.xml` |
| **E-02** | LiteRT `2.3.2` CPU-only interpreter (`4` threads, no GPU/NNAPI delegates) | `VERIFIED IN SOURCE CODE` | `gradle/libs.versions.toml:43`, `TFLiteFeatureExtractor.kt:45,64-66` |
| **E-03** | Dual-output `feature_extractor_fp16.tflite` (`4,482,092 B`, FP16 weights, `[1,224,224,3]` -> `[1,7,7,1280]` & `[1,1280]`) | `VERIFIED IN ASSETS` | FlatBuffer binary inspection of `app/src/main/assets/models/feature_extractor_fp16.tflite` |
| **E-04** | Exported `StandardScaler` (`1,280-D`) and primal OvO `LinearSVM` (`10×1,280` `coef_` + `10` `intercept_`) JSON assets | `VERIFIED IN ASSETS` & `VERIFIED BY AUTOMATED TEST` | `assets/classifier/*.json`; `GuavaCareRobolectricTest.realTrainedClassifierAssetsLoadAndComputeFiniteOvoScores` |
| **E-05** | Total deployed ML asset footprint is **`4,824,153 bytes` (`4.82 MB` / `4.60 MiB`)** vs. documented `14.03 MB` | `DISCREPANCY IDENTIFIED` | On-disk byte sum vs. `ModelConstants.kt:37`, `README.md`, `AboutResearchScreen` |
| **E-06** | MobileNetV2 RGB `224×224` `[-1, +1]` `FLOAT32` direct `ByteBuffer` preprocessing | `VERIFIED BY AUTOMATED TEST` | `ImagePreprocessor.kt:34-72`; `HybridAiPipelineTest.mobilenetV2PreprocessingNormalizesToMinusOneToOne` |
| **E-07** | Direct resize (`Bitmap.scale`) without aspect-ratio cropping/letterboxing | `VERIFIED IN SOURCE CODE` | `ImagePreprocessor.kt:26` |
| **E-08** | EXIF orientation correction (all 8 tags) & bounded `ARGB_8888` decoding | `VERIFIED IN SOURCE CODE` | `LeafImageStorage.kt:84-132` |
| **E-09** | Deterministic quality gate (dimensions, luminance, Laplacian blur, HSV/YCbCr non-leaf rejection) | `VERIFIED BY AUTOMATED TEST` | `ImageQualityValidator.kt`; `GuavaCareRobolectricTest` & `GuavaCareComprehensiveQaTest` |
| **E-10** | `StandardScaler` & OvO `LinearSVMClassifier` (`_ovr_decision_function`, `calibratedConfidence = null`) | `VERIFIED BY AUTOMATED TEST` | `StandardScaler.kt`, `LinearSVMClassifier.kt`; `HybridAiPipelineTest` |
| **E-11** | Linear SVM regularization parameter `C = 0.01` recorded in Android project | `NOT AVAILABLE` | Absent from `assets/classifier/class_labels.json` and Kotlin sources |
| **E-12** | Low-margin uncertainty flag (`margin < 0.35f`) & warning banner on Diagnosis screen | `VERIFIED IN SOURCE CODE` | `ModelConstants.kt:30`, `LinearSVMClassifier.kt:106`, `DiagnosisScreen.kt:279-307` |
| **E-13** | Path A `SVM_WEIGHTED_FEATURE_MAP_CAM` & Path B `5×5` Occlusion fallback (distinct from Grad-CAM) | `VERIFIED IN SOURCE CODE` & `VERIFIED BY AUTOMATED TEST` | `HybridExplainabilityEngine.kt:63-213`; `GuavaCareComprehensiveQaTest.explainabilityEngineHandlesCamMockContrastAndZeroGridsSafely` |
| **E-14** | History-reopened scan uses `computeDevMockContrastMap` while displaying stored `explanationMethod` | `DISCREPANCY IDENTIFIED` | `MainViewModel.kt:1179-1202` |
| **E-15** | Local Room SQLite (`leaf_scans`), DataStore preferences, and safe app-private image storage | `VERIFIED BY AUTOMATED TEST` | `ScanDatabase.kt`, `ScanRepository.kt`, `PreferencesRepository.kt`, `LeafImageStorage.kt`; `GuavaCareRobolectricTest` |
| **E-16** | Optional Firebase Auth + owner-isolated Firestore rules (`firestore.rules`) + SHA-256 `email_registry` | `VERIFIED IN SOURCE CODE` | `firestore.rules`, `firebase-blueprint.json`, `CloudAccountRepository.kt` |
| **E-17** | Bilingual English/Bangla localization across UI, classes, and 5 advisory articles | `VERIFIED BY AUTOMATED TEST` | `EnglishStrings.kt`, `BanglaStrings.kt`, `advisory_content.json`; `GuavaCareComprehensiveQaTest` & `GuavaCareRobolectricTest` |
| **E-18** | 49 local JVM/Robolectric unit tests (`gradle :app:testDebugUnitTest`) | `VERIFIED BY AUTOMATED TEST` | `app/build/test-results/testDebugUnitTest/TEST-*.xml` (49/49 passed, 2026-11-30) |
| **E-19** | Actual LiteRT native forward pass & Python-vs-Android numerical prediction parity | `NOT TESTED ON PHYSICAL DEVICE` | Native `.so` unsupported on JVM Robolectric; no Colab reference output JSON in repo |
| **E-20** | Redmi Note 11 (Snapdragon 680, 4 GB RAM) inference latency, cold start, & RAM benchmarks (re: `14.94 ms`) | `NOT TESTED ON PHYSICAL DEVICE` & `NOT AVAILABLE` | `ModelConstants.kt:38` is an unverified reference constant only |
| **E-21** | Physical airplane-mode end-to-end offline testing | `NOT TESTED ON PHYSICAL DEVICE` | Static code confirms local AI pipeline; physical device test not yet run |
| **E-22** | 21 v3.0 thesis screenshots (`01_home_dashboard.png` .. `21_low_confidence_warning.png`) | `NOT AVAILABLE` | `Phase4UiIntegrationTest.kt` not executed; `public/assets/aistudio/` contains pre-v3.0 screenshots only |
| **E-23** | v3.0 Release APK exact file size | `NOT AVAILABLE` | Only debug APK (`53,509,483 B`) exists locally; release APK built in CI |
| **E-24** | Settings Diagnostics/Import UI & Diagnosis numeric score display claimed in `README.md` | `DISCREPANCY IDENTIFIED` | Omitted from v3.0 `SettingsScreen.kt` and `DiagnosisScreen.kt` UI |
