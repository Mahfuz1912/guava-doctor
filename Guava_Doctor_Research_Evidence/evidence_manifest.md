# Guava Doctor (v3.0) — Research Evidence Manifest

**Audit Date:** 2026-11-30  
**Primary Technical Report:** [`../Guava_Doctor_Complete_Technical_Research_Evidence.md`](../Guava_Doctor_Complete_Technical_Research_Evidence.md)  
**Thesis Title:** *An Explainable Lightweight Hybrid Framework for Real-Time Guava Leaf Health Assessment: Insights from Bangladesh*

## Evidence Package Contents

| Artifact Path | Description | Verification Status |
| :--- | :--- | :--- |
| `../Guava_Doctor_Complete_Technical_Research_Evidence.md` | Complete 25-section technical audit & research evidence document ready for Thesis Section 4.4 authoring | `VERIFIED IN SOURCE CODE` / `VERIFIED IN ASSETS` / `VERIFIED BY AUTOMATED TEST` |
| `model_asset_metadata/model_assets_inventory.json` | Exact byte/MB/MiB inventory, FlatBuffer tensor schema (`[1,224,224,3]` -> `[1,7,7,1280]` & `[1,1280]`), and JSON parameter statistics for all 6 deployed ML files (`4,824,153 B` = `4.82 MB` / `4.60 MiB`) | `VERIFIED IN ASSETS` |
| `test_results/junit_summary.md` | Summary of live `gradle :app:testDebugUnitTest` execution (`49/49` passing, `0` failures, `0` skipped) | `VERIFIED BY AUTOMATED TEST` |
| `test_results/TEST-*.xml` (6 XML files) | Exact JUnit XML test execution reports exported from `app/build/test-results/testDebugUnitTest/` | `VERIFIED BY AUTOMATED TEST` |
| `configuration/sanitized_app_build.gradle.kts` | Sanitized app-module Gradle configuration (signing credentials redacted) | `VERIFIED IN SOURCE CODE` |
| `configuration/class_labels.json` | Exact deployed classifier metadata (`mobilenetv2_fp16_linear_svm_ovo_v1`, `calibrated_probabilities_available: false`) | `VERIFIED IN ASSETS` |
| `source_code/README.md` | Exact path & line-count index of all untouched audited ML, preprocessing, explainability, and storage Kotlin files | `VERIFIED IN SOURCE CODE` |
| `benchmark_logs/README.md` | Transparent `NOT AVAILABLE` notice for Redmi Note 11 hardware latency logs + proposed non-invasive `System.nanoTime()` benchmark protocol | `NOT TESTED ON PHYSICAL DEVICE` |
| `screenshots/README.md` | Transparent `NOT AVAILABLE` notice for 21 v3.0 thesis screenshots + critical capture warning regarding `reopenSavedScan` | `NOT AVAILABLE` |

## Security & Integrity Confirmation

- Zero application source files, Gradle configurations, model assets, or Firestore rules were modified during this audit.
- Zero API keys, passwords, authentication tokens, keystores, or private user records are included in this evidence package.
- Zero synthetic benchmarks, fake screenshots, or fabricated test metrics were generated.
