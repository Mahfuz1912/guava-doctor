# Live JVM / Robolectric Unit Test Summary

- **Command Executed:** `gradle :app:testDebugUnitTest --no-configuration-cache --console=plain`
- **Execution Date (UTC):** `2026-11-30T06:11:08Z` – `2026-11-30T06:11:36Z`
- **Outcome:** `BUILD SUCCESSFUL` — **49 tests, 49 passed, 0 failed, 0 errors, 0 skipped**

| XML Report | Tests | Failures | Errors | Skipped | Time (s) |
| :--- | :-: | :-: | :-: | :-: | :-: |
| `TEST-com.guavacare.ai.HybridAiPipelineTest.xml` | 6 | 0 | 0 | 0 | 0.007 |
| `TEST-com.guavacare.ai.GuavaCareRobolectricTest.xml` | 8 | 0 | 0 | 0 | 0.567 |
| `TEST-com.guavacare.ai.GuavaCareComprehensiveQaTest.xml` | 13 | 0 | 0 | 0 | 2.138 |
| `TEST-com.guavacare.ai.AuthAndLocationFlowTest.xml` | 14 | 0 | 0 | 0 | 5.439 |
| `TEST-com.guavacare.ai.AppUpdateTest.xml` | 7 | 0 | 0 | 0 | 5.655 |
| `TEST-com.example.ExampleRobolectricTest.xml` | 1 | 0 | 0 | 0 | 13.532 |
| **Total** | **49** | **0** | **0** | **0** | **27.338** |

> **Scope Caveat:** `TEST-com.guavacare.ai.GuavaCareRobolectricTest.xml` logs `INFO: Didn't load native library: LiteRt` because Android native `.so` binaries cannot run on a Linux JVM under Robolectric. Physical-device LiteRT inference and Python-vs-Android numerical parity remain `NOT TESTED ON PHYSICAL DEVICE`.
