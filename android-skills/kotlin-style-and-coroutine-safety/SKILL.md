---
name: kotlin-style-and-coroutine-safety
description: Distills Kotlin 2.2 idioms, Android Lint/Gradle compilation checks, coroutine cancellation and dispatcher discipline, error/idempotency handling, and KDoc standards for android/app (AGP 9.2.0, Kotlin 2.2.10, Jetpack Compose BOM 2026.05.00). Use when writing or reviewing Kotlin code, Gradle/lint configs, suspend flows, sealed when expressions, KDoc comments, or imports.
---

# Kotlin 2.2 Idioms, Android Lint, Coroutine Safety & KDoc

## 1. Strict Kotlin Compiler, Android Lint & Gradle Build Baseline

- **Toolchain & Code Style Authority**: Enforce `kotlin.code.style=official` in `gradle.properties` and consistent Kotlin formatting. Verify Android builds and static checks on Windows using Android Studio JBR 25:
  ```powershell
  $env:JAVA_HOME = 'C:/Program Files/Android/Android Studio/jbr'
  .\gradlew.bat :app:lintDebug :app:assembleDebug
  ```
- **Target Baseline (`android/app/build.gradle.kts`)**: Keep `namespace = "com.community.portal.android"`, `compileSdk = 37`, `minSdk = 26`, `targetSdk = 36`, AGP `9.2.0`, Kotlin + Compose compiler `2.2.10`, and `kotlinx-coroutines-android:1.10.2`.
- **Origin & Security Guardrails**: Preserve Gradle origin validation (`portal.releaseBaseUrl` must be a strict HTTPS origin; `portal.debugBaseUrl` must be an HTTP(S) origin; `portal.migrateDebugEndpoint` requires HTTPS) and keep `android:usesCleartextTraffic="false"` in `src/main/AndroidManifest.xml`.
- **Zero Tolerance for Silent Compile/Lint Failures**: Use the companion `lint.xml` baseline so critical API, permission, Compose, coroutine, resource-leak, and TLS issues fail the build as `error` (`NewApi`, `InlinedApi`, `MissingPermission`, `CoroutineCreationDuringComposition`, `RememberReturnType`, `MutableCollectionMutableState`, `StateFlowValueCalledInComposition`, `CheckResult`, `Recycle`, `HardcodedDebugMode`, `UsesCleartextTraffic`).

## 2. Coroutine & Async Safety Discipline

1. **No Floating Coroutines**:
   - Never use `GlobalScope`. Scope UI event handlers to `rememberCoroutineScope()`, lifecycle-bound loads to `LaunchedEffect(key)` or `DisposableEffect(key)`, and business coordinators/holders to `viewModelScope` (or an explicitly injected, lifecycle-closed `CoroutineScope`).
   - Do not launch coroutines or mutate state directly during composition; wrap side effects in `LaunchedEffect` / `SideEffect` or user callbacks.
2. **Mandatory Cancellation Propagation**:
   - Inside every `catch (failure: Exception)` (or `Throwable`) block inside a `suspend` function or coroutine, always propagate structured cancellation first:
     ```kotlin
     if (failure is CancellationException) throw failure
     ```
   - Never swallow `CancellationException` into a UI error banner or retry loop.
3. **Dispatcher Discipline**:
   - Run blocking I/O — `HttpURLConnection`, `ContentResolver.openInputStream`, `BitmapFactory.decodeStream`, file creation/deletion, and compression — inside `withContext(Dispatchers.IO)` so the main UI thread never drops frames.
   - Keep Compose UI state updates (`mutableStateOf`, `StateFlow`) on the main thread after `withContext(...)` returns.
4. **Resource & Media Safety**:
   - Wrap `InputStream`, `OutputStream`, `HttpURLConnection` streams, and cursors in `.use { ... }` (and disconnect HTTP connections in `finally` where appropriate).
   - Recycle temporary/intermediate `Bitmap` instances in `finally` when scaling or compressing high-resolution camera captures, and clean up temporary camera files under `cacheDir/repair-camera/` when captured or cancelled.
   - Remember that `BitmapFactory.decodeStream(stream, null, options)` returns `null` when `inJustDecodeBounds = true` — check stream opening (`openInputStream(uri)?.use { ... } ?: false`) and `bounds.outWidth > 0 && bounds.outHeight > 0` instead of treating the `Bitmap?` return value as non-null.
5. **Honest Error & Idempotency Discipline**:
   - Never leave empty `catch (_: Exception) {}` blocks where failures affect user state; if a best-effort cleanup (e.g., deleting a temp cache file) is intentionally ignored, document why briefly.
   - Distinguish three error classes explicitly:
     - **Session Expiry (`401` / `SESSION_EXPIRED`)**: Clear/invalidate local session state and trigger `onExpired` cleanly.
     - **Unknown Outcome (network drop, timeout, or `5xx` after submit)**: Preserve `submissionId` / `requestId`, form inputs, and selected/captured media (`unknown = true`), prompting the user to refresh or retry the exact same submission.
     - **Deterministic Business Error (`4xx` other than `409` conflict retry)**: Surface the server message directly and reset stale idempotency tokens when no longer reusable.

## 3. Kotlin Types & Exhaustive `when`

- Model finite screen states, tabs, routes, and result outcomes as `enum class` or `sealed interface` / `sealed class`.
- Use exhaustive `when` expressions without `else ->` on `enum` and `sealed` subjects so adding a new state or route produces a compile-time error until every branch is handled.
- Prefer `val`, immutable `data class` models, safe calls (`?.`), and Elvis defaults (`?:`). Avoid `lateinit`, non-null assertions (`!!`), and untyped `Any` outside the `JSONObject`/`JSONArray` boundary layer (`AccountApi.kt`).

## 4. Naming, Imports & KDoc

- **Naming**: `UpperCamelCase` for classes, objects, interfaces, and `Unit`-returning `@Composable` functions; `lowerCamelCase` for non-`@Composable` functions, properties, and locals; `UPPER_SNAKE_CASE` for `const val` constants; file names matching their primary component or screen (`UpperCamelCase.kt` in Android/Kotlin modules).
- **Imports**: Remove unused imports and wildcard clutter where practical; group `android.*` / `androidx.*`, third-party (`kotlinx.*`, `org.json.*`), and project imports cleanly.
- **KDoc (`/** ... */`)**: Document public/internal APIs, state models, and non-obvious invariants with concise single-sentence summaries using KDoc (`/** Computes ... */`). Avoid noisy inline comments that merely restate obvious code; comment the *why* behind protocol, lifecycle, or OEM workarounds.
