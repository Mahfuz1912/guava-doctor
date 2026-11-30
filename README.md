# Guava Doctor (v3.0) — Smart Guava Leaf Disease Scanner

> **Research Title:** *An Explainable Lightweight Hybrid Framework for Real-Time Guava Leaf Health Assessment: Insights from Bangladesh*

**Guava Doctor** is an offline-first, explainable Android application built with **Kotlin** and **Jetpack Compose** for real-time guava leaf disease detection, visual lesion attribution, cloud-synced orchard health tracking, and bilingual **English / বাংলা (Bangla)** agronomic guidance.

| Attribute | Details |
| :--- | :--- |
| **Application Name** | Guava Doctor |
| **Version** | `v3.0` (`versionCode = 6`) |
| **Package / Application ID** | `com.aistudio.guavacare.bgvkmq` |
| **Platform** | Android (`minSdk = 24`, `targetSdk = 36`) |
| **Inference Engine** | MobileNetV2 FP16 (LiteRT / TFLite) + StandardScaler + Linear SVM (`OvO`) |
| **Reference Test Accuracy** | `96.27%` (Reference Benchmark) |
| **Reference Model Footprint** | `4.28 MB` Feature Extractor / `14.03 MB` Total Framework |
| **Reference Inference Latency** | `~14.94 ms` on-device |
| **Languages** | English & বাংলা (Bangla) |

---

## Table of Contents
1. [Problem Statement & Objectives](#1-problem-statement--objectives)
2. [System Architecture](#2-system-architecture)
3. [Hybrid Explainable AI Pipeline](#3-hybrid-explainable-ai-pipeline)
4. [Detected Leaf Conditions](#4-detected-leaf-conditions)
5. [Core Application Features](#5-core-application-features)
6. [System Input & Output Specification](#6-system-input--output-specification)
7. [Database Design & Security](#7-database-design--security)
8. [Technology Stack](#8-technology-stack)
9. [Project Structure](#9-project-structure)
10. [Testing & Quality Assurance](#10-testing--quality-assurance)
11. [Build, CI/CD Release & In-App Updates](#11-build-cicd-release--in-app-updates)
12. [Limitations & Future Work](#12-limitations--future-work)
13. [Developer & Contact](#13-developer--contact)

---

## 1. Problem Statement & Objectives

Guava (*Psidium guajava*) is a high-value horticultural crop in Bangladesh, yet growers frequently suffer yield loss due to late or inaccurate identification of foliar diseases and nutrient stress. Conventional deep learning solutions often depend on cloud servers, consume heavy device memory, or act as opaque black boxes without explaining their predictions.

### Key Objectives
- **Offline-First Real-Time Diagnosis:** Execute full leaf screening locally on affordable Android devices without requiring internet connectivity.
- **Pre-Scan Quality Assurance:** Automatically reject blurry, poorly lit, low-resolution, or non-leaf images before inference to prevent false positives.
- **Explainable Visual Focus:** Highlight the exact leaf regions influencing the prediction via interactive **Original**, **Heatmap**, and **Overlay** views.
- **Actionable Bilingual Guidance:** Provide clear symptoms, treatment actions, and prevention steps in both **Bangla** and **English**.
- **Orchard-Level Analytics & Cloud Sync:** Securely sync scan records and grower profiles (Division → District → Upazila) via Firebase Auth and Cloud Firestore.

---

## 2. System Architecture

Guava Doctor follows **Clean Architecture + MVVM (Model–View–ViewModel)** with unidirectional state management (`StateFlow` + `collectAsStateWithLifecycle`).

```mermaid
flowchart TD
    UI["Presentation Layer\n(Jetpack Compose + Material 3 + Navigation Compose)"] --> VM["MainViewModel\n(StateFlow & Coroutines)"]
    VM --> AI["On-Device Hybrid AI Engine\n(Quality Gate -> MobileNetV2 FP16 -> Scaler -> Linear SVM -> XAI)"]
    VM --> LOCAL["Local Persistence\n(Room SQLite + Preferences DataStore)"]
    VM --> CLOUD["Cloud Backend\n(Firebase Auth + Cloud Firestore)"]
    VM --> UPD["In-App Update Manager\n(GitHub Releases API + OkHttp + FileProvider)"]
```

- **Presentation Layer:** Adaptive Material Design 3 screens with `enableEdgeToEdge()`, dark/light theme support, and bilingual string resources (`EnglishStrings` / `BanglaStrings`).
- **AI Engine Layer:** Modular on-device pipeline supporting bundled weights and runtime `.tflite` model verification/import.
- **Data Layer:** Offline-first Room database for instant persistence paired with real-time Firestore sync and deterministic guest-to-cloud scan migration.

---

## 3. Hybrid Explainable AI Pipeline

Every leaf image captured via **CameraX** or selected via **Android Photo Picker** passes through a six-stage on-device pipeline:

```text
[Leaf Image]
     │
     ▼
1. Image Quality Gate & Non-Leaf Detector (ImageQualityValidator)
   • Resolution >= 224×224 px
   • Blur check: Laplacian variance >= 28.0
   • Brightness check: Mean luminance in [28.0, 238.0]
   • Botanical check: Center 60%×60% ROI foliage ratio >= 12% & non-leaf/skin rejection
     │
     ▼
2. Preprocessing (ImagePreprocessor)
   • EXIF orientation correction -> Resize to 224×224 RGB -> Normalize to [-1.0, +1.0]
     │
     ▼
3. Deep Feature Extraction (TFLiteFeatureExtractor / LiteRT)
   • MobileNetV2 FP16 (`assets/models/feature_extractor_fp16.tflite`) -> 1280-D embedding + spatial feature map
     │
     ▼
4. Feature Standardization (StandardScaler)
   • z = (x - μ) / σ using `scaler_mean.json` & `scaler_scale.json`
     │
     ▼
5. Linear SVM Classification (LinearSVMClassifier)
   • Linear kernel with One-vs-One (`OvO`) multiclass decision scoring (`svm_coef.json`, `svm_intercept.json`)
   • Margin analysis (Top-1 vs Runner-Up); flags Low-Margin Uncertainty when margin < 0.35
     │
     ▼
6. Explainability & Bilingual Advisory (HybridExplainabilityEngine)
   • SVM-Weighted Feature-Map CAM (or 5×5 Hybrid Occlusion Sensitivity fallback)
   • Generates visual Heatmap + Overlay + Bangla/English treatment plan (`advisory_content.json`)
```

---

## 4. Detected Leaf Conditions

The classifier evaluates **5 canonical guava leaf classes** defined in `assets/classifier/class_labels.json`:

| # | Class Name | Bangla Label | Description |
| :-: | :--- | :--- | :--- |
| 1 | **Anthracnose** | অ্যানথ্রাকনোজ | Fungal leaf spotting and necrotic lesions requiring targeted sanitation/fungicide care |
| 2 | **Healthy** | সুস্থ পাতা | Normal, disease-free guava foliage with balanced chlorophyll |
| 3 | **Nutrient Stress** | পুষ্টি ঘাটতি | Chlorosis, yellowing, or deficiency patterns indicating soil/fertilizer imbalance |
| 4 | **Pest Damage** | পোকামাকড়ের আক্রমণ | Feeding holes, edge chewing, or insect-induced leaf tissue damage |
| 5 | **Sooty Mold** | সুটি মোল্ড | Dark superficial fungal coating associated with honeydew-secreting pests |

---

## 5. Core Application Features

### Home & Navigation (`v3.0`)
- **Streamlined Top Bar:** Clean greeting banner with a dedicated Settings shortcut.
- **Health Tools:** One-tap **Quick Scan** (CameraX), **Gallery Scan** (zero-permission Android Photo Picker), and offline **Disease Guide**.
- **Orchard Insights Card:** Placed directly above Recent Scans, displaying Total Scans, Healthy count, Needs Care count, Health Rate %, and a **View Full Insights** CTA.
- **Adaptive Bottom Navigation:**
  - Guest users: `Home`, `Scan`, `History`, `About`
  - Signed-in growers: `Home`, `Scan`, `History`, `Profile`, `About` (with dedicated back navigation inside Insights)
- **Quick Scan Tips:** Practical field photography guidance for accurate results.

### Scanner, Diagnosis & Explainability
- **CameraX Live Scanner:** Torch/flash toggle, framing guide, and instant gallery picker integration.
- **Interactive XAI Viewer:** Switch seamlessly between **Original**, **Heatmap**, and **Overlay** views with adjustable opacity.
- **Comprehensive Result Card:** Predicted class, SVM decision score, runner-up margin, low-margin uncertainty warning (when applicable), all-class score breakdown, and inference latency (`ms`).
- **Field Metadata & Advisory:** Save orchard name, plot ID, and custom notes alongside structured symptoms, treatment actions, and prevention steps.

### History, Insights & Grower Profile
- **Account-Protected History:** Filterable and searchable scan archive backed by Room + Cloud Firestore.
- **Orchard Insights Dashboard:** Health ratio metrics, per-class disease distribution, and actionable orchard health summaries.
- **Authentication & Location Profile:**
  - **Dual-Path Google Sign-In:** Native Jetpack `CredentialManager` with automatic official Firebase `OAuthProvider` (Chrome Custom Tab) fallback for maximum device compatibility.
  - **Email/Password Auth:** Registration, login, and Forgot Password reset flow.
  - **Guest Scan Migration:** Local guest scans automatically migrate to the user's cloud account upon sign-in without duplicates (`clientScanKey`).
  - **Bangladesh Cascading Location:** Division → District → Upazila selector stored in the grower profile.

### Settings, About & Built-In Updates
- **Settings:** Language switcher (English / বাংলা), Theme selector (Light / Dark / System), Pre-Scan Quality Gate toggle, custom `.tflite` model import/reset, and live **Model Health & Diagnostics**.
- **About:** Developer profile, **Share App** (with latest download link), **Check for Updates**, **Privacy Policy**, and **Research & Technical Info**.
- **Automated In-App Updater:** Queries GitHub Releases (`releases/latest`), presents a floating Material 3 update modal with a language-matched **What's New** dropdown, downloads the signed APK with live progress, and launches the Android package installer via `FileProvider`.

---

## 6. System Input & Output Specification

| Module | Inputs | Outputs |
| :--- | :--- | :--- |
| **Image Quality Gate** | Raw leaf `Bitmap` (Camera/Gallery) | `Valid` status or localized rejection reason (`INVALID_DIMENSIONS`, `TOO_BLURRY`, `TOO_DARK`, `TOO_BRIGHT`, `POTENTIALLY_NON_LEAF`) |
| **Hybrid AI Diagnosis** | Validated leaf `Bitmap` | Predicted class (1 of 5), SVM decision score, top-1 vs runner-up margin, all 5 class scores, uncertainty flag, Original/Heatmap/Overlay images, bilingual advisory, inference latency (`ms`) |
| **History & Insights** | Stored scans, orchard name, plot ID, notes | Filtered scan records, total scans, healthy vs needs-care counts, health rate %, disease breakdown |
| **Auth & Cloud Sync** | Google account or Email/Password + Profile location | Authenticated Firebase session, synced `UserProfile`, cloud-backed scan history, migrated guest scans |
| **In-App Update** | Installed `versionName` / `versionCode` vs GitHub Release | Up-to-date notice or language-matched What's New modal + downloaded & verified APK installer trigger |

---

## 7. Database Design & Security

### Local Storage (Room SQLite + DataStore)
- **Room Database:** Stores offline scan history, local image paths, SVM score maps, inference metrics, orchard notes, and sync status.
- **Preferences DataStore:** Persists language preference, theme mode, and quality gate settings.

### Cloud Firestore Schema (`firebase-blueprint.json`)
1. **`/users/{userId}` (`UserProfile`):** `userId`, `fullName`, `email`, `authProvider` (`google` | `password`), `division`, `district`, `upazila`, `photoUrl`, `profileCompleted`, `createdAt`, `updatedAt`.
2. **`/users/{userId}/scans/{scanId}` (`CloudScanRecord`):** `userId`, `clientScanKey`, `predictedClass`, `decisionScore`, `calibratedConfidence`, `marginToRunnerUp`, `allScores`, `inferenceTimeMs`, `scannedAtMillis`, `orchardName`, `plotId`, `notes`, `explanationMethod`, `mockResult`, `localImagePath`, `createdAt`, `updatedAt`.
3. **`/email_registry/{emailHash}` (`EmailLock`):** Immutable SHA-256 hashed email lock (`userId`, `provider`, `createdAt`) enforcing one-email-one-account integrity across Google and Password providers.

### Security & Privacy Controls
- **Zero-Trust Firestore Rules (`firestore.rules`):** Strict owner isolation (`request.auth.uid == userId`) and schema validation on every document read/write.
- **Zero-Permission Media Access:** Uses Android Photo Picker (`PickVisualMedia`) instead of broad storage permissions (`READ_EXTERNAL_STORAGE` / `READ_MEDIA_IMAGES`).
- **Encrypted Transport:** All cloud and update communications use HTTPS exclusively.

---

## 8. Technology Stack

| Category | Technologies & Versions |
| :--- | :--- |
| **Language & Build** | Kotlin `2.4.21`, Android Gradle Plugin `9.1.1`, Gradle `9.3.1`, KSP `2.3.5` |
| **UI Framework** | Jetpack Compose (BOM `2024.09.00`), Material 3, Navigation Compose `2.8.9`, Coil `2.7.0` |
| **On-Device ML** | Google LiteRT `2.3.2` (TFLite FP16 MobileNetV2), Custom Kotlin StandardScaler & Linear SVM |
| **Camera & Media** | CameraX `1.5.0`, ExifInterface `1.3.7`, Android Photo Picker |
| **Local Storage** | Room `2.7.0`, Preferences DataStore `1.1.7` |
| **Cloud & Auth** | Firebase BoM `35.1.0` (Auth, Firestore), Jetpack Credential Manager `1.5.0`, Google Identity `1.1.1` |
| **Networking** | OkHttp `4.10.0` (GitHub Releases API & APK download streaming) |
| **Testing** | JUnit `4.13.2`, Robolectric `4.16.1`, Compose UI Test, Kotlin Coroutines Test `1.10.2` |

---

## 9. Project Structure

```text
guava-doctor/
├── .github/workflows/
│   └── release-apk.yml                # Automated test, signed APK build & GitHub Release workflow
├── app/
│   ├── build.gradle.kts               # App config (v3.0 / versionCode 6) & dependencies
│   └── src/
│       ├── main/
│       │   ├── assets/
│       │   │   ├── models/feature_extractor_fp16.tflite
│       │   │   ├── classifier/        # scaler_mean, scaler_scale, svm_coef, svm_intercept, class_labels
│       │   │   └── advisory/          # Bilingual disease guidance JSON
│       │   └── java/com/guavacare/ai/
│       │       ├── ai/                # Preprocessing, LiteRT extractor, Scaler, Linear SVM, XAI
│       │       ├── core/              # Bilingual strings, constants, utilities
│       │       ├── data/              # Room DB, DataStore, Firebase Auth/Firestore, Update repo
│       │       ├── domain/            # Domain models, analytics, version comparator, release formatter
│       │       └── presentation/      # Compose screens (Home, Scanner, Diagnosis, History, Insights,
│       │                              # Profile, Auth, Settings, About, ForceUpdate) & MainViewModel
│       └── test/java/com/guavacare/ai/# 49 automated unit & Robolectric Compose UI tests
├── firebase-blueprint.json            # Firestore entity schemas
├── firestore.rules                    # Zero-trust Firestore security rules
└── firestore.test.js                  # Firestore emulator security rules tests
```

---

## 10. Testing & Quality Assurance

The project maintains **49 automated unit and Robolectric Compose UI tests** across 5 test suites:

| Test Suite | Coverage |
| :--- | :--- |
| `HybridAiPipelineTest.kt` | Quality gate validation, preprocessing, StandardScaler, Linear SVM scoring, and explainability |
| `AuthAndLocationFlowTest.kt` | Google Sign-In/Email flows, Bangladesh cascading location dropdowns, Home/Insights/Settings/About UI |
| `AppUpdateTest.kt` | GitHub Release JSON parsing, semantic version comparison, bilingual What's New dropdown formatting |
| `GuavaCareComprehensiveQaTest.kt` | End-to-end ViewModel state transitions, scan history, insights metrics, and bilingual localization |
| `GuavaCareRobolectricTest.kt` | Application launch, navigation graph, and core Compose integration tests |

Run the full test suite locally:
```bash
gradle :app:testDebugUnitTest --console=plain
```

---

## 11. Build, CI/CD Release & In-App Updates

1. Push the repository to `https://github.com/Mahfuz1912/guava-doctor`.
2. Configure the following repository secrets in **Settings → Secrets and variables → Actions**:
   - `SIGNING_KEYSTORE_BASE64` — Base64-encoded release `.jks` keystore
   - `STORE_PASSWORD` — Keystore password
   - `KEY_PASSWORD` — Upload key password
   - `GOOGLE_SERVICES_JSON_BASE64` — Base64-encoded Firebase `app/google-services.json` (must include an OAuth Web Client with `client_type: 3`)
3. Current version in `app/build.gradle.kts` is **`versionCode = 6`** / **`versionName = "3.0"`**.
4. Trigger a release by either:
   - Running **Actions → Build and Release APK → Run workflow** (default tag: `v3.0`), or
   - Pushing a version tag:
     ```bash
     git tag v3.0 && git push origin v3.0
     ```
5. GitHub Actions validates Firebase configuration, executes the full unit test suite, builds and verifies the signed release APK via `apksigner`, and publishes `guava-doctor-v3.0.apk` under **Releases** with bilingual English/Bangla notes for automatic in-app update detection.

---

## 12. Limitations & Future Work

### Current Limitations
- Trained specifically on **5 foliar classes** of guava; fruit diseases and stem/root disorders are outside the current scope.
- Extreme low-light or heavily cluttered backgrounds may trigger the Pre-Scan Quality Gate and request a clearer capture.

### Future Enhancements
- Expand the dataset and classifier to cover **guava fruit diseases** and additional leaf disorders.
- Integrate **weather-linked regional disease alerts** using the grower's Bangladesh Division/District/Upazila location.
- Add one-tap **PDF diagnosis report export** for sharing with agricultural extension officers.

---

## 13. Developer & Contact

- **Developer:** Md. Sabit Al Mahfuz — *Daffodil International University*
- **Email:** `smahfuz945@gmail.com`
- **GitHub:** [https://github.com/Mahfuz1912](https://github.com/Mahfuz1912)
- **Portfolio:** [https://mahfuzportfolio.vercel.app](https://mahfuzportfolio.vercel.app)
