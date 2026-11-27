import 'dart:async';
import 'dart:convert';

import 'package:flutter/foundation.dart';

import '../config/portal_config.dart';
import '../models/portal_models.dart';
import '../services/portal_api_client.dart';
import '../services/settings_store.dart';

/// Top-level authentication phase.
enum AuthPhase { loading, signedOut, signedIn }

/// Root application controller managing auth session, endpoint switching, appearance, and routing.
class AppController extends ChangeNotifier {
  /// Creates an [AppController] with injected [PortalApiClient], [SettingsStore], and clock.
  AppController({
    required PortalApiClient api,
    required SettingsStore store,
    DateTime Function()? nowUtc,
  }) : _api = api,
       _store = store,
       _nowUtc = nowUtc ?? (() => DateTime.now().toUtc());

  final PortalApiClient _api;
  final SettingsStore _store;
  final DateTime Function() _nowUtc;

  AuthPhase _phase = AuthPhase.loading;
  UserProfile? _profile;
  AppearanceState _appearance = const AppearanceState();
  OriginEnvelope _envelope = const OriginEnvelope();
  PortalSection _section = PortalSection.workbench;
  String _endpoint = kDefaultPortalOrigin;
  String _errorMessage = '';
  String _noticeMessage = '';
  bool _busy = false;
  int _unreadCount = 0;

  /// Current authentication phase.
  AuthPhase get phase => _phase;

  /// Authenticated user profile when [phase] is [AuthPhase.signedIn].
  UserProfile? get profile => _profile;

  /// Active visual theme, font preset, background image, and sidebar collapsed state.
  AppearanceState get appearance => _appearance;

  /// Currently selected navigation section.
  PortalSection get section => _section;

  /// Active backend origin URL.
  String get endpoint => _endpoint;

  /// Latest user-facing error message, or empty when clear.
  String get errorMessage => _errorMessage;

  /// Latest user-facing status/success message, or empty when clear.
  String get noticeMessage => _noticeMessage;

  /// Whether an authentication or session operation is currently in progress.
  bool get busy => _busy;

  /// Current unread message count shown in the top header badge.
  int get unreadCount => _unreadCount;

  /// Injected API client exposed cleanly for module controllers.
  PortalApiClient get api => _api;

  /// Current UTC timestamp from the injected deterministic clock.
  DateTime get currentUtc => _nowUtc();

  /// Decoded custom background image bytes when active, otherwise `null`.
  Uint8List? get backgroundBytes {
    final String raw = _appearance.backgroundBase64;
    if (raw.isEmpty) {
      return null;
    }
    try {
      return base64Decode(raw);
    } on FormatException {
      return null;
    }
  }

  /// Restores saved endpoint, session cookie, and appearance preferences on startup.
  Future<void> initialize() async {
    _busy = true;
    _errorMessage = '';
    notifyListeners();
    try {
      _endpoint = await _store.loadEndpoint();
      _envelope = await _store.loadEnvelope(_endpoint);
      _appearance = _envelope.appearance;
      _api.configure(baseUrl: _endpoint, sessionCookie: _envelope.sessionCookie);
      if ((_envelope.sessionCookie ?? '').isEmpty) {
        _phase = AuthPhase.signedOut;
        return;
      }
      final UserProfile loaded = await _api.fetchSession();
      await _onAuthenticated(loaded);
    } on ApiException catch (failure) {
      if (failure.isSessionExpired) {
        _envelope = _envelope.copyWith(clearCookie: true);
        await _store.saveEnvelope(_endpoint, _envelope);
        _phase = AuthPhase.signedOut;
      } else {
        _errorMessage = failure.message;
        _phase = AuthPhase.signedOut;
      }
    } finally {
      _busy = false;
      notifyListeners();
    }
  }

  /// Updates the active backend origin and reloads that origin's isolated envelope.
  Future<void> updateEndpoint(String nextOrigin) async {
    final String cleaned = nextOrigin.trim().replaceAll(RegExp(r'/+$'), '');
    if (cleaned.isEmpty || (!cleaned.startsWith('https://') && !cleaned.startsWith('http://'))) {
      _errorMessage = '请输入合法的 http:// 或 https:// 服务地址。';
      notifyListeners();
      return;
    }
    _endpoint = cleaned;
    await _store.saveEndpoint(_endpoint);
    _envelope = await _store.loadEnvelope(_endpoint);
    _appearance = _envelope.appearance;
    _api.configure(baseUrl: _endpoint, sessionCookie: _envelope.sessionCookie);
    _errorMessage = '';
    _noticeMessage = '已切换服务端地址为 $_endpoint';
    notifyListeners();
  }

  /// Authenticates with username and password and enters the role's workbench.
  Future<bool> login({required String username, required String password}) async {
    if (username.trim().isEmpty || password.isEmpty) {
      _errorMessage = '请填写账号和密码。';
      notifyListeners();
      return false;
    }
    _busy = true;
    _errorMessage = '';
    _noticeMessage = '';
    notifyListeners();
    try {
      final UserProfile loaded = await _api.login(username: username, password: password);
      await _onAuthenticated(loaded);
      return true;
    } on ApiException catch (failure) {
      _errorMessage = failure.message;
      return false;
    } finally {
      _busy = false;
      notifyListeners();
    }
  }

  /// Signs out cleanly and returns to the login screen while preserving visual preferences.
  Future<void> logout({String notice = '已退出登录。'}) async {
    _busy = true;
    notifyListeners();
    try {
      await _api.logout();
    } on ApiException {
      // Best-effort server logout; local session cookie must always be cleared.
    } finally {
      _profile = null;
      _unreadCount = 0;
      _phase = AuthPhase.signedOut;
      _noticeMessage = notice;
      _errorMessage = '';
      _envelope = _envelope.copyWith(clearCookie: true);
      await _store.saveEnvelope(_endpoint, _envelope);
      _busy = false;
      notifyListeners();
    }
  }

  /// Switches the active sidebar navigation section.
  void selectSection(PortalSection next) {
    if (_section == next) {
      return;
    }
    _section = next;
    notifyListeners();
  }

  /// Clears transient notices and errors.
  void clearFeedback() {
    _errorMessage = '';
    _noticeMessage = '';
    notifyListeners();
  }

  /// Toggles wide-screen sidebar collapsed state and persists it locally.
  void toggleSidebarCollapsed() {
    final AppearanceState next = _appearance.copyWith(
      sidebarCollapsed: !_appearance.sidebarCollapsed,
    );
    _appearance = next;
    _envelope = _envelope.copyWith(appearance: next);
    notifyListeners();
    unawaited(_store.saveEnvelope(_endpoint, _envelope));
  }

  /// Updates the display mode (`LIGHT`/`DARK`/`SYSTEM`) locally and syncs to backend.
  Future<void> setThemeMode(PortalThemeMode mode) async {
    final AppearanceState next = _appearance.copyWith(mode: mode);
    await _persistAppearance(next, syncRemote: true);
  }

  /// Updates the custom HSL accent hue (`null` restores Shadcn Zinc default).
  Future<void> setThemeHue(int? hue, {bool syncRemote = true}) async {
    final AppearanceState next = hue == null
        ? _appearance.copyWith(clearThemeHue: true)
        : _appearance.copyWith(themeHue: hue.clamp(0, 360));
    if (syncRemote) {
      await _persistAppearance(next, syncRemote: true);
    } else {
      _appearance = next;
      notifyListeners();
    }
  }

  /// Switches between the 6 web-aligned font presets and persists locally.
  Future<void> setFontStyle(PortalFontStyle fontStyle) async {
    final AppearanceState next = _appearance.copyWith(fontStyle: fontStyle);
    await _persistAppearance(next, syncRemote: false);
  }

  /// Applies a compressed custom background image and persists locally.
  Future<void> setCustomBackground(Uint8List imageBytes) async {
    final String encoded = base64Encode(imageBytes);
    final AppearanceState next = _appearance.copyWith(backgroundBase64: encoded);
    await _persistAppearance(next, syncRemote: false);
  }

  /// Updates custom background opacity percentage (`5..100`) and persists locally.
  Future<void> setBackgroundOpacity(int opacity, {bool persist = true}) async {
    final AppearanceState next = _appearance.copyWith(backgroundOpacity: opacity);
    _appearance = next;
    notifyListeners();
    if (persist) {
      _envelope = _envelope.copyWith(appearance: next);
      await _store.saveEnvelope(_endpoint, _envelope);
    }
  }

  /// Removes any custom background image and persists locally.
  Future<void> clearCustomBackground() async {
    final AppearanceState next = _appearance.copyWith(backgroundBase64: '');
    await _persistAppearance(next, syncRemote: false);
  }

  /// Refreshes the unread inbox badge count silently.
  Future<void> refreshUnreadCount() async {
    if (_phase != AuthPhase.signedIn) {
      return;
    }
    try {
      final Map<String, Object?> data = await _api.getJson('/messages/unread');
      _unreadCount = jsonInt(data, 'unreadCount', jsonInt(data, 'count'));
      notifyListeners();
    } on ApiException catch (failure) {
      if (failure.isSessionExpired) {
        await handleSessionExpired();
      }
    }
  }

  /// Handles `401` / `SESSION_EXPIRED` uniformly across all feature modules.
  Future<void> handleSessionExpired() async {
    if (_phase == AuthPhase.signedOut) {
      return;
    }
    _profile = null;
    _unreadCount = 0;
    _phase = AuthPhase.signedOut;
    _errorMessage = '会话已失效，请重新登录。';
    _envelope = _envelope.copyWith(clearCookie: true);
    await _store.saveEnvelope(_endpoint, _envelope);
    notifyListeners();
  }

  /// Reloads session profile (e.g. after updating display name or avatar).
  Future<void> refreshProfile() async {
    try {
      final UserProfile loaded = await _api.fetchSession();
      _profile = loaded;
      notifyListeners();
    } on ApiException catch (failure) {
      if (failure.isSessionExpired) {
        await handleSessionExpired();
      }
    }
  }

  Future<void> _onAuthenticated(UserProfile loaded) async {
    _profile = loaded;
    _phase = AuthPhase.signedIn;
    if (!loaded.allowedSections.contains(_section)) {
      _section = PortalSection.workbench;
    }
    final AppearanceState mergedAppearance = _appearance.copyWith(
      mode: loaded.appearanceMode,
      themeHue: loaded.themeHue,
      clearThemeHue: loaded.themeHue == null,
    );
    _appearance = mergedAppearance;
    _envelope = _envelope.copyWith(sessionCookie: _api.sessionCookie, appearance: mergedAppearance);
    await _store.saveEnvelope(_endpoint, _envelope);
    unawaited(refreshUnreadCount());
  }

  Future<void> _persistAppearance(AppearanceState next, {required bool syncRemote}) async {
    _appearance = next;
    _envelope = _envelope.copyWith(appearance: next);
    notifyListeners();
    await _store.saveEnvelope(_endpoint, _envelope);
    if (syncRemote && _phase == AuthPhase.signedIn) {
      try {
        await _api.updateAppearance(mode: next.mode, themeHue: next.themeHue);
      } on ApiException catch (failure) {
        if (failure.isSessionExpired) {
          await handleSessionExpired();
        }
      }
    }
  }
}
