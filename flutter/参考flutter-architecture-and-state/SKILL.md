---
name: flutter-architecture-and-state
description: Distills Flutter official architecture/responsive-layout/layout-fix skills and zakariaf/Flutter-Skills architecture, adaptive-layout, widget-composition, and accessibility guidelines for companion-app. Use when structuring UI screens, ChangeNotifier/state controllers, widget composition, responsive layouts, or accessibility semantics in apps/flutter_app.
---

# Flutter Architecture, Composition, Adaptive Layout & Accessibility

## 1. Layered Separation of Concerns

1. **Strict UI / State / Service Split**:
   - **UI (`lib/ui/`)**: Dumb, lean widgets focused on presentation, animation, layout constraints, and modal routing. Never embed HTTP calls, JSON decoding, or raw storage recovery rules inside widgets.
   - **State (`lib/state/`)**: Current stage uses `ChangeNotifier` controllers (`AppController`, `ChatController`) with explicit constructor dependency injection (`ApiClient`, clock `nowUtc`, `prefsProvider`) for deterministic testing. Expose read-only getters and keep mutable internal collections private.
   - **Service & Models (`lib/services/`, `lib/models/`, `lib/utils/`)**: Stateless HTTP/SSE transport wrappers and immutable domain/protocol value models (`final` fields, `const` constructors where valid).
2. **Round 4 Structural Target**:
   - Large monolithic controllers (especially `AppController` account deletion/recovery orchestration) should be decomposed into single-responsibility feature coordinators backed by an atomic per-origin persisted envelope instead of multi-key partial writes.

## 2. Widget Composition Rules

1. **Extract `Widget` Classes Over Helper Methods**:
   - Prefer small `const` `StatelessWidget` / `StatefulWidget` classes over `Widget _buildSection()` methods for non-trivial subtrees so Flutter creates dedicated `Element`s, short-circuits rebuilds, accepts `Key`s, and supports `find.byType` in widget tests.
2. **`const` Everywhere Legal**:
   - Mark constructors `const` and fields `final`; keep `child:` / `children:` arguments last (`sort_child_properties_last`).
3. **Avoid Rebuilding Expensive Subtrees**:
   - Scope listeners tightly (e.g., `AnimatedBuilder` / `ListenableBuilder` around only the updating subtree) and dispose every `AnimationController`, `TextEditingController`, `ScrollController`, and `FocusNode` inside `dispose()`.

## 3. Adaptive Layout & Accessibility

1. **Viewport-Driven Adaptation**:
   - Branch layout on measured `BoxConstraints` (e.g., `LayoutBuilder` against `kWideBreakpoint`) rather than guessing device categories from `Platform.*` or global screen dimensions.
   - Keep `SafeArea` around foreground content on edge-to-edge surfaces and let sheets/dialogs scroll when keyboard height increases (`isScrollControlled: true`, `useSafeArea: true`).
2. **Text Scaling & Overflow Safety**:
   - Never use `MediaQuery.withClampedTextScaling`, hardcoded `textScaleFactor` overrides, or `FittedBox` hacks that mask clipping at 200% font scale; build flexible height containers that wrap cleanly.
3. **Accessibility Semantics & Targets**:
   - Ensure interactive icon buttons and custom tap areas provide a semantic `tooltip` or `Semantics` label and meet at least 44×44 logical px touch targets.
   - Never convey stateful alerts or errors through color alone — always pair color with an icon or explicit text label.
