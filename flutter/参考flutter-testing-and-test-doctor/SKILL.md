---
name: flutter-testing-and-test-doctor
description: Distills JNSEC Test-Doctor methodology plus Flutter/Dart official unit/widget/integration testing skills and zakariaf/Flutter-Skills testing-strategy for companion-app. Use when auditing existing tests, removing duplicated boilerplate, eliminating flaky waits or leaked resources, and writing contract/regression tests.
---

# Flutter Testing & Test-Doctor Regression Discipline

Treat every test as **product contract protection**, not implementation proof. Before keeping, refactoring, or adding a test, answer: *"If this test fails, which user-visible capability or documented API/recovery contract is broken?"*

## 1. Test-Doctor Audit & Smell Rubric

1. **Test Value Heuristic**:
   - Prioritize high user impact × regression risk × bug-detection strength over low-value tests of private helpers, incidental call counts, or mock internals.
   - Choose one clear treatment per finding: **Keep**, **Delete** (redundant/vacuous with retained coverage named), **Merge** (duplicated setup for one contract), **Move** (wrong boundary), **Rewrite** (implementation-coupled assertions), **Promote**, or **Add** (unprotected high-risk contract).
2. **Smells to Eliminate**:
   - **Duplicated Test Boilerplate**: Centralize repeated `jsonUtf8`, mock API payload builders, and viewport configuration into `test/test_helpers/test_fixtures.dart` instead of re-declaring local copies in every file.
   - **Leaked Test Resources**: Register `tester.view.resetPhysicalSize`, `tester.view.resetDevicePixelRatio`, `controller.dispose()`, `subscription.stop()`, and `StreamController.close()` via `addTearDown(...)` immediately after setup so failures mid-test never leak state into later tests.
   - **Implementation Coupling**: Assert on persisted storage keys, rendered UI semantics, HTTP request contracts (headers, `Idempotency-Key`, bearer isolation), or emitted events rather than internal private fields.
   - **Flaky Timing Dependence**: Prefer deterministic fake clocks (`nowUtc:`), `Completer` synchronization, `pump()` / `pumpAndSettle()`, and bounded `timeout(...)` over arbitrary `Future.delayed(...)` sleeps whenever possible.
   - **Live vs. Unit Suite Separation**: Keep `test/live_integration_test.dart` strictly clean and gated for live-server runs without polluting offline CI runs, while unit/widget suites remain 100% offline-deterministic with `MockClient` and `SharedPreferences.setMockInitialValues`.

## 2. Flutter / Dart Test Structure Standards

- Mirror `lib/` modules with focused `*_test.dart` suites where pure logic exists (e.g., `test/token_fingerprint_test.dart` for `lib/utils/token_fingerprint.dart` & `lib/config/build_flags.dart`).
- Group cohesive contracts with `group(...)` and share idempotent baseline setup with `setUp(...)`.
- Enforce the exact same strict analyzer rules (`strict-casts`, `strict-inference`, `strict-raw-types`, `close_sinks`, `avoid_dynamic_calls`, `prefer_final_locals`, `prefer_const_declarations`) in `test/` so tests do not silently pass under dynamic shortcuts.
- Cover negative, boundary, retry, concurrency, and failure-recovery paths alongside happy paths.
