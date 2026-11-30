# Visual Evidence & Screenshots — Status: NOT AVAILABLE (v3.0 Physical Device Screenshots Required)

## Current Status

- **21 Required Guava Doctor v3.0 Thesis Screenshots (`01_home_dashboard.png` .. `21_low_confidence_warning.png`):** `NOT AVAILABLE`.
- `app/src/androidTest/java/com/guavacare/ai/ui/Phase4UiIntegrationTest.kt` contains an automated screenshot harness, but it has **not been executed** (no Android emulator/ADB is available in the build environment) and requires updating for v3.0 authentication-gated navigation (`nav_history` requires sign-in).
- **Pre-Existing Chat Attachments in `public/assets/aistudio/`:** 7 PNG files exist (`image_049121a5.png`, `image_24c16d8a.png`, `image_5ca4b400.png`, `image_659b76b9.png`, `image_c6c7a730.png`, `image_d36a0909.png`, `image_ed6862a8.png`). These depict earlier pre-v3.0 builds (e.g., v2.1->v2.3 update prompt and pre-v3.0 Home screen with old bottom Insights tab) and **must NOT be used as v3.0 thesis figures**.

## Critical Capture Instruction (Explainability Fidelity)

When capturing screenshots `06`–`13` on the physical Xiaomi Redmi Note 11 running Guava Doctor v3.0:
- **ALWAYS capture Diagnosis and Explainability (Original / Heatmap / Overlay) screenshots IMMEDIATELY after a live scan.**
- **DO NOT capture explainability screenshots by reopening a saved scan from History**, because `MainViewModel.reopenSavedScan()` (`MainViewModel.kt:1179-1202`) renders a `14x14` color-contrast fallback (`computeDevMockContrastMap`) rather than the live `7x7` SVM-Weighted Feature-Map CAM.

See Section 16 of `Guava_Doctor_Complete_Technical_Research_Evidence.md` for the full 21-item manual screenshot collection checklist.
