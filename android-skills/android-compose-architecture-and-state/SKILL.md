---
name: android-compose-architecture-and-state
description: Defines Jetpack Compose screen architecture, state hoisting, smooth zero-flicker transitions, adaptive Edge-to-Edge layout, zero-extra-permission media delegation, and accessibility guidelines for android/app. Use when structuring screens, state holders, reusable components, animations, or responsive UI.
---

# Android Jetpack Compose Architecture, Transitions, Adaptive Layout & Accessibility

## 1. Layered Separation of Concerns

1. **Strict UI / State Holder / Service Split**:
   - **UI (`*Screen.kt`, `PortalTheme.kt`, `PortalSelect.kt`, `PortalDateTimeFields.kt`)**: Focused on rendering, transitions, system-bar/IME insets, and modal dialogs. Never embed raw `HttpURLConnection`, cookie/CSRF header wiring, or ad-hoc `SharedPreferences` logic inside `@Composable` functions.
   - **State Holders / Coordinators**: Decompose large feature screens (`AccountScreen.kt`, `RepairScreen.kt`, `PetScreen.kt`, `StaffWorkScreens.kt`) toward single-responsibility state holders (`ViewModel` or `remember*State` holders) with explicit constructor dependency injection (`AccountApi`, clock provider, persisted store), immutable UI state `data class`es, and typed event callbacks. Keep mutable backing fields private and expose read-only state.
   - **Service & Boundary (`AccountApi.kt`)**: Centralize Spring Security cookie handling, CSRF token fetching/retry, multipart uploads, endpoint resolution (`BuildConfig.BASE_URL`), and JSON boundary decoding cleanly decoupled from UI composables.

## 2. Jetpack Compose Composition, Recomposition & Smooth Transition Rules

1. **Extract Reusable `@Composable` Components**:
   - Prefer small, focused `@Composable` functions accepting `modifier: Modifier = Modifier` over sprawling monolithic blocks so Compose skips unchanged subtrees, preserves identity across recompositions, and supports targeted UI testing.
2. **Scoped State & Lifecycle Hygiene**:
   - Read rapidly changing state inside the narrowest composable scope possible; keep expensive calculations or formatted date/list derivations inside `remember(key)` blocks.
   - Dispose or release transient helpers cleanly in `DisposableEffect` when registering listeners or temporary files.
3. **Zero-Jitter Transitions & Flicker Prevention**:
   - **Dedicated `ScrollState` Per Page**: Never share a single `rememberScrollState()` across multiple branches inside `AnimatedContent` (`PortalPageTransition`). Give each branch (`List`, `Detail`, `Form`) its own `rememberScrollState()` (or keep `listScroll` remembered across detail round-trips) so page exits/enters never yank scroll positions.
   - **Full-Page Transitions Without Height Bounce**: Set `sizeTransform = null` on full-screen `AnimatedContent` (`PortalPageTransition`) with directional horizontal slide + fade (`FastOutSlowInEasing`), preserving user-appreciated tactile card press feedback where configured.
   - **In-Place Tab & Filter Switching**: Use `Crossfade` (`PortalFadeContent`) for intra-screen tab, filter chip, month, and pagination switches rather than full-page horizontal slides.
   - **Fixed-Height Progress Slots with Debounce**: Always reserve a fixed-height container (`Box(Modifier.fillMaxWidth().height(3.dp))`) for top `LinearProgressIndicator`s and debounce `busy` display by ~`160ms` so fast LAN/API filter queries never push content down or flash the bar.
   - **No Interactive Control Grayout During Reads**: Bind filter chips and read-only navigation controls to `enabled = !saving` (not `!busy`), and keep empty-state cards gated on loaded non-null data (`data != null && rows.isEmpty()`) rather than toggling on `!loading`.
   - **Stable Lazy Keys**: Always supply stable `key = { ... }` in `LazyColumn` `items(...)`; never decode `Bitmap`s or perform I/O inside composition.

## 3. Adaptive Layout, Edge-to-Edge, Media & Accessibility

1. **Constraint-Driven Adaptation**:
   - Use `BoxWithConstraints` or width thresholds rather than hardcoding assumptions from device model names.
   - Apply `statusBarsPadding()`, `navigationBarsPadding()`, `imePadding()`, and `safeDrawingPadding()` consistently on edge-to-edge screens; ensure forms and `AlertDialog`/sheets remain scrollable when the IME keyboard opens.
2. **Zero-Extra-Permission Media Delegation & Real-Device Photo Limits**:
   - Keep `AndroidManifest.xml` minimal (`INTERNET` only): delegate camera capture via `ActivityResultContracts.TakePicture()` + `FileProvider` (`${applicationId}.repair-camera`) and gallery selection via `ActivityResultContracts.PickVisualMedia()`. Both system pickers manage hardware/media permissions outside the app; handle user cancellation gracefully while keeping all entered form fields intact.
   - High-resolution OEM cameras (e.g., Huawei `ADY-AL00` rear sensor) commonly emit `> 5 MB` / `> 16 MP` JPEGs: read image bounds first, keep compliant images untouched, and downsample (`<= 2048px` max edge) + compress (`86 -> 76 -> 65` JPEG quality) on `Dispatchers.IO` so server upload limits (`<= 5 MB`) succeed reliably.
3. **Text Scaling & Accessibility**:
   - Never clamp `Density.fontScale` or force single-line fixed-height text boxes that clip at 200% system font scale; use flexible `Column`/`Row` wrapping with `Modifier.weight(1f)`.
   - Maintain at least `48.dp` minimum touch targets on interactive icon buttons, supply clear `contentDescription` / labels on icons and avatars, and never rely on color alone for workflow or error states — always pair color tones (`PortalTone`) with explicit text labels (`StatusPill`, `PortalBanner`).
