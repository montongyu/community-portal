---
name: dart-style-and-async-safety
description: Distills dart-lang/skills (static analysis, pattern matching, Effective Dart documentation) and zakariaf/Flutter-Skills (dart3 idioms, async-safety, lint-and-style-config, naming-conventions, typed error discipline) for apps/flutter_app. Use when writing or reviewing Dart code, analysis_options.yaml, async/await flows, switches, doc comments, or imports.
---

# Dart 3 Idioms, Static Analysis, Async Safety & Documentation

## 1. Strict Analyzer & Formatter Baseline

- **Formatter Authority**: `dart format -l 100` owns all whitespace and wrapping (`analysis_options.yaml` sets `formatter.page_width: 100`). Do not leave hand-formatted drift; verify with `dart format -l 100 --output=none --set-exit-if-changed lib test`.
- **Strict Type System**: Enable `strict-casts: true`, `strict-inference: true`, and `strict-raw-types: true` under `analyzer.language`. Explicitly type empty collection literals (`<String>[]`, `<String, Object?>{}`) and closure parameters when inference cannot resolve them (`(Object e)`).
- **Zero Tolerance for Silent Failures**: Treat `unawaited_futures`, `discarded_futures`, `cancel_subscriptions`, `close_sinks`, `use_build_context_synchronously`, `avoid_dynamic_calls`, `exhaustive_cases`, and `avoid_print` as compiler `error`s.

## 2. Async Safety Discipline

1. **No Floating Futures**:
   - Inside `async` functions, either `await` every `Future` or explicitly justify fire-and-forget with `unawaited(...)` (plus internal error handling so unhandled async exceptions never escape).
   - Inside synchronous callbacks (`initState`, `onPressed`, `onSelected`, `addPostFrameCallback`), wrap intentional fire-and-forget `Future`-returning calls with `unawaited(...)` rather than dropping them silently. Notice `Map.remove` on `Map<K, Future<void>>` also returns a `Future<void>?` — discard explicitly if ignored (`final _ = map.remove(key);`).
2. **`BuildContext` Across Async Gaps**:
   - Capture `Navigator.of(context)` / `ScaffoldMessenger.of(context)` before `await` when needed afterward, and check `if (!mounted) return;` after every `await` before calling `setState`, pushing/popping routes, or reading `context`.
3. **Honest Error Handling**:
   - Never leave empty `catch (_) {}` blocks where failures matter; when a best-effort cleanup catch is genuinely safe to ignore (e.g., fallback prefs availability), add a brief comment explaining why. Use `rethrow` instead of `throw e`.

## 3. Dart 3 Types & Pattern Matching

- Use `switch` expressions for pure value mapping (`switch (mode) { ThemeMode.light => 'light', ... }`), omitting `default:` / `case _:` on `enum` and `sealed` subjects so new variants become compile-time exhaustiveness errors.
- Avoid `late` where initialization can be clean/final or nullable, avoid `dynamic` outside typed JSON boundary decoding, and avoid unnecessary `!` assertions.

## 4. Naming, Imports & Effective Dart Doc Comments

- **Naming**: `UpperCamelCase` for types, `lowerCamelCase` for members, locals, and constants (`kCamelCase` allowed where matching existing codebase constants; avoid `SCREAMING_CAPS` in Dart), `lowercase_with_underscores` for files. Use `prefer_final_locals`, `prefer_const_declarations`, `prefer_single_quotes`, `avoid_redundant_argument_values`, `unnecessary_lambdas`.
- **Imports (`directives_ordering`)**: `dart:` imports first, then `package:` imports sorted alphabetically, then relative imports sorted alphabetically, separated by blank lines.
- **Documentation (`///`)**: Document public declarations with `///` (never `/** ... */`), starting with a concise single-sentence summary separated by a blank `///` line if more detail follows. Use noun phrases for properties (`/// The ...`), `"Whether ..."` for booleans, and third-person verbs for functions (`/// Computes ...`). Never use `@param` / `@return` / `@throws` tags.
