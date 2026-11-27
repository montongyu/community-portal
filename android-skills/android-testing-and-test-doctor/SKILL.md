---
name: android-testing-and-test-doctor
description: Distills Test-Doctor audit methodology, Android JUnit/Coroutines/Compose testing standards, Gradle lint/build compilation gates, and targeted ADB device/emulator acceptance for android/app. Use when auditing tests, writing contract/regression tests, or running Gradle/Android compilation and verification.
---

# Android Testing, Compilation Verification & Test-Doctor Discipline

Treat every test and build gate as **product contract protection**, not implementation proof. Before keeping, refactoring, or adding a test, answer: *"If this test fails, which user-visible capability or documented API/recovery contract is broken?"*

## 1. Test-Doctor Audit & Smell Rubric

1. **Test Value Heuristic**:
   - Prioritize high user impact × regression risk × bug-detection strength over low-value tests of private helpers, incidental call counts, or mock internals.
   - Choose one clear treatment per finding: **Keep**, **Delete** (redundant/vacuous with retained coverage named), **Merge** (duplicated setup for one contract), **Move** (wrong boundary), **Rewrite** (implementation-coupled assertions), **Promote**, or **Add** (unprotected high-risk contract).
2. **Smells to Eliminate**:
   - **Duplicated Test Boilerplate**: Centralize repeated mock HTTP response builders, JSON fixture factories, and coroutine test dispatchers under `android/app/src/test/.../fixtures/` instead of copying them into every test file.
   - **Leaked Test Resources**: Register teardown cleanup immediately after setup (`Dispatchers.resetMain()`, `mockWebServer.shutdown()`, `@TempDir` temp file cleanup, `SharedPreferences.edit().clear().commit()`).
   - **Implementation Coupling**: Assert on HTTP request contracts (method, path, CSRF token, `requestId`/`submissionId` idempotency fields, multipart parts), persisted endpoint/session state, or Compose UI semantics (`onNodeWithText`, `onNodeWithContentDescription`) rather than internal helper behavior.
   - **Flaky Timing Dependence**: Use `kotlinx.coroutines.test.runTest`, `StandardTestDispatcher`, fake clocks, and `composeTestRule.waitUntil(...)` with bounded timeouts instead of arbitrary `Thread.sleep(...)` calls in automated unit/UI tests.
   - **Offline Unit/Compose vs. Live Acceptance Separation**: Keep Gradle `:app:testDebugUnitTest` 100% offline-deterministic; run live end-to-end tests against `18101` (`http://10.0.2.2:18101` for emulator or LAN IP for physical phone) in dedicated acceptance scripts with explicit `-s <serial>` targeting.

## 2. Android Compilation, Test & Acceptance Standards

1. **High-Value Android Contract Coverage Targets**:
   - **`AccountApi` Auth & Session Contracts**: Session restoration, login/register JSON mapping, CSRF header attachment/retry, and `401` / `SESSION_EXPIRED` invalidation.
   - **Drop-Response Idempotency Lifecycle (`RepairScreen`, `PetScreen`)**: Verify `submissionId` / `requestId` stays constant across network drops or `5xx` unknown outcomes while retaining form draft and photo, and resets cleanly on `200`/`201` success or non-`409` `4xx` rejection.
   - **Media Pipeline (`loadPicture`)**: Verify MIME validation (JPG/PNG only), pass-through for compliant photos, and automatic downsampling/JPEG compression for high-resolution camera captures exceeding `5 MB` or `16 MP`.
   - **Build Configuration Guardrails (`android/app/build.gradle.kts`)**: Keep strict origin checks intact (`portal.releaseBaseUrl` HTTPS enforcement, `portal.debugBaseUrl` HTTP(S) origin validation, `usesCleartextTraffic="false"` in main manifest).
2. **Windows Compilation, Lint & Verification Commands**:
   - **Backend Contract & Formatting Gate**:
     ```powershell
     $env:JAVA_HOME = 'C:/Program Files/Java/jdk-21'
     .\mvnw.cmd spotless:check verify
     ```
   - **Android Unit Test, Lint & APK Compilation Gate**:
     ```powershell
     Set-Location android
     $env:JAVA_HOME = 'C:/Program Files/Android/Android Studio/jbr'
     .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
     ```
   - **Targeted ADB Install & Artifact Digest** (always pass `-s <serial>` when both emulator and physical device are attached):
     ```powershell
     $adb = 'C:/Users/10762/AppData/Local/Android/Sdk/platform-tools/adb.exe'
     & $adb devices -l
     & $adb -s <serial> install -r .\app\build\outputs\apk\debug\app-debug.apk
     (Get-FileHash .\app\build\outputs\apk\debug\app-debug.apk -Algorithm SHA256).Hash
     ```
3. **Release Build Prerequisites**:
   - Never inject HTTP cleartext URLs into `portal.releaseBaseUrl` and never commit `android/local.properties`, keystore credentials, or private `.verify/` test account files to Git.
