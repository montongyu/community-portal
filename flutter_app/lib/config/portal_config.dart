import 'package:material_ui/material_ui.dart';

/// Responsive width threshold separating mobile drawer layout from persistent sidebar layout.
const double kWideBreakpoint = 760.0;

/// Default backend origin matching the deployed HTTPS portal server.
const String kDefaultPortalOrigin = 'https://47.111.92.135';

/// Default background opacity percentage when a custom image is selected.
const int kDefaultBgOpacity = 60;

/// Presets mirroring the web portal font switcher (`portal-appearance.js`).
enum PortalFontStyle {
  sans(
    key: 'sans',
    label: '默认无衬线',
    primaryFamily: 'sans-serif',
    fallbackFamilies: <String>['PingFang SC', 'Microsoft YaHei', 'Noto Sans CJK SC'],
  ),
  mono(
    key: 'mono',
    label: '代码等宽',
    primaryFamily: 'Cascadia Code',
    fallbackFamilies: <String>['Consolas', 'Courier New', 'monospace', 'Microsoft YaHei'],
  ),
  tech(
    key: 'tech',
    label: '极客等宽',
    primaryFamily: 'JetBrains Mono',
    fallbackFamilies: <String>['Fira Code', 'Cascadia Mono', 'Consolas', 'monospace'],
  ),
  serif(
    key: 'serif',
    label: '优雅衬线',
    primaryFamily: 'serif',
    fallbackFamilies: <String>['Georgia', 'Times New Roman', 'Noto Serif CJK SC'],
  ),
  kai(
    key: 'kai',
    label: '书卷楷体',
    primaryFamily: 'Kaiti',
    fallbackFamilies: <String>['STKaiti', 'KaiTi', 'serif'],
  ),
  round(
    key: 'round',
    label: '柔和圆体',
    primaryFamily: 'YouYuan',
    fallbackFamilies: <String>['PingFang SC', 'Microsoft YaHei UI', 'sans-serif'],
  );

  /// Creates a font preset matching a web appearance option.
  const PortalFontStyle({
    required this.key,
    required this.label,
    required this.primaryFamily,
    required this.fallbackFamilies,
  });

  /// Stable storage identifier shared with the web frontend.
  final String key;

  /// Localized display label shown in the palette sheet.
  final String label;

  /// Primary font family passed to Flutter `TextStyle.fontFamily`.
  final String primaryFamily;

  /// Ordered fallback font families for cross-device rendering.
  final List<String> fallbackFamilies;

  /// Looks up a preset by storage key, defaulting to [PortalFontStyle.sans].
  static PortalFontStyle fromKey(String? raw) {
    for (final PortalFontStyle preset in PortalFontStyle.values) {
      if (preset.key == raw) {
        return preset;
      }
    }
    return PortalFontStyle.sans;
  }
}

/// Appearance display mode aligned with backend `/account/appearance`.
enum PortalThemeMode {
  light('LIGHT', '亮色'),
  dark('DARK', '暗色'),
  system('SYSTEM', '跟随系统');

  /// Creates a display mode enum entry.
  const PortalThemeMode(this.apiValue, this.label);

  /// Backend wire value (`LIGHT`, `DARK`, `SYSTEM`).
  final String apiValue;

  /// Localized display label.
  final String label;

  /// Converts to Flutter's built-in [ThemeMode].
  ThemeMode toFlutterMode() => switch (this) {
    PortalThemeMode.light => ThemeMode.light,
    PortalThemeMode.dark => ThemeMode.dark,
    PortalThemeMode.system => ThemeMode.system,
  };

  /// Parses backend wire value into a [PortalThemeMode].
  static PortalThemeMode fromApi(String? raw) => switch (raw?.toUpperCase()) {
    'DARK' => PortalThemeMode.dark,
    'SYSTEM' => PortalThemeMode.system,
    _ => PortalThemeMode.light,
  };
}
