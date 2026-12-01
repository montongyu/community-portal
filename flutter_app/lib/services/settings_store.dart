import 'dart:convert';

import 'package:shared_preferences/shared_preferences.dart';

import '../config/portal_config.dart';
import '../models/portal_models.dart';

/// Persists global endpoint selection and atomic per-origin session & appearance settings.
class SettingsStore {
  /// Creates a [SettingsStore] using a lazily acquired [SharedPreferences] instance.
  SettingsStore({Future<SharedPreferences> Function()? prefsProvider})
    : _prefsProvider = prefsProvider ?? SharedPreferences.getInstance;

  static const String _endpointKey = 'portal_active_endpoint';
  static const String _envelopePrefix = 'portal_origin_envelope_';

  final Future<SharedPreferences> Function() _prefsProvider;

  /// Reads the persisted backend origin URL, falling back to [kDefaultPortalOrigin].
  Future<String> loadEndpoint() async {
    final SharedPreferences prefs = await _prefsProvider();
    final String saved = prefs.getString(_endpointKey)?.trim() ?? '';
    return saved.isNotEmpty ? saved : kDefaultPortalOrigin;
  }

  /// Persists a validated backend origin URL.
  Future<void> saveEndpoint(String origin) async {
    final SharedPreferences prefs = await _prefsProvider();
    await prefs.setString(_endpointKey, origin.trim());
  }

  /// Reads the atomic session and appearance envelope for [origin].
  Future<OriginEnvelope> loadEnvelope(String origin) async {
    final SharedPreferences prefs = await _prefsProvider();
    final String raw = prefs.getString(_envelopeKey(origin)) ?? '';
    if (raw.isEmpty) {
      return const OriginEnvelope();
    }
    try {
      final Map<String, Object?> map = asJsonMap(jsonDecode(raw));
      return OriginEnvelope.fromJson(map);
    } on FormatException {
      return const OriginEnvelope();
    }
  }

  /// Atomically writes the complete [OriginEnvelope] for [origin] in a single commit.
  Future<void> saveEnvelope(String origin, OriginEnvelope envelope) async {
    final SharedPreferences prefs = await _prefsProvider();
    await prefs.setString(_envelopeKey(origin), jsonEncode(envelope.toJson()));
  }

  String _envelopeKey(String origin) {
    final String clean = origin.trim().replaceAll(RegExp(r'[^a-zA-Z0-9]+'), '_');
    return '$_envelopePrefix$clean';
  }
}

/// Atomic persisted state scoped per backend origin.
class OriginEnvelope {
  /// Creates an [OriginEnvelope].
  const OriginEnvelope({this.sessionCookie, this.appearance = const AppearanceState()});

  /// Constructs an [OriginEnvelope] from JSON.
  factory OriginEnvelope.fromJson(Map<String, Object?> map) {
    final Map<String, Object?> appearanceMap = asJsonMap(map['appearance']);
    final Object? rawHue = appearanceMap['themeHue'];
    final int? parsedHue = rawHue is num ? rawHue.toInt() : null;
    return OriginEnvelope(
      sessionCookie: map['sessionCookie']?.toString(),
      appearance: AppearanceState(
        mode: PortalThemeMode.fromApi(jsonString(appearanceMap, 'mode')),
        themeHue: parsedHue,
        fontStyle: PortalFontStyle.fromKey(jsonString(appearanceMap, 'fontStyle')),
        backgroundBase64: jsonString(appearanceMap, 'backgroundBase64'),
        backgroundOpacity: jsonInt(appearanceMap, 'backgroundOpacity', kDefaultBgOpacity),
        sidebarCollapsed: jsonBool(appearanceMap, 'sidebarCollapsed'),
      ),
    );
  }

  /// Stored `JSESSIONID` cookie value.
  final String? sessionCookie;

  /// Stored appearance preferences.
  final AppearanceState appearance;

  /// Serializes the envelope into a JSON-compatible map.
  Map<String, Object?> toJson() => <String, Object?>{
    'sessionCookie': sessionCookie,
    'appearance': <String, Object?>{
      'mode': appearance.mode.apiValue,
      'themeHue': appearance.themeHue,
      'fontStyle': appearance.fontStyle.key,
      'backgroundBase64': appearance.backgroundBase64,
      'backgroundOpacity': appearance.backgroundOpacity,
      'sidebarCollapsed': appearance.sidebarCollapsed,
    },
  };

  /// Returns a modified copy with updated session cookie or appearance.
  OriginEnvelope copyWith({
    String? sessionCookie,
    bool clearCookie = false,
    AppearanceState? appearance,
  }) => OriginEnvelope(
    sessionCookie: clearCookie ? null : (sessionCookie ?? this.sessionCookie),
    appearance: appearance ?? this.appearance,
  );
}
