import 'package:material_ui/material_ui.dart';

import '../../config/portal_config.dart';
import '../../models/portal_models.dart';

/// Semantic colors aligned with the web Shadcn Zinc palette and custom HSL theme hue.
@immutable
class PortalPalette extends ThemeExtension<PortalPalette> {
  /// Creates a [PortalPalette] theme extension.
  const PortalPalette({
    required this.canvas,
    required this.sidebar,
    required this.surface,
    required this.surfaceSoft,
    required this.ink,
    required this.subtleInk,
    required this.muted,
    required this.border,
    required this.accent,
    required this.onAccent,
    required this.errorBg,
    required this.errorBorder,
    required this.successBg,
    required this.successInk,
    required this.warningBg,
    required this.warningInk,
  });

  /// Outer application background.
  final Color canvas;

  /// Sidebar background surface.
  final Color sidebar;

  /// Elevated panel/card background surface.
  final Color surface;

  /// Muted secondary fill surface (`#F4F4F5` light / `#1C1C20` dark).
  final Color surfaceSoft;

  /// Primary text color (`#09090B` light / `#FAFAFA` dark).
  final Color ink;

  /// Secondary body ink.
  final Color subtleInk;

  /// Muted caption ink (`#71717A` light / `#A1A1AA` dark).
  final Color muted;

  /// Hairline `1px` border (`#E4E4E7` light / `#27272A` dark).
  final Color border;

  /// Accent primary button & active indicator color.
  final Color accent;

  /// Text/icon color drawn on top of [accent].
  final Color onAccent;

  /// Error banner background.
  final Color errorBg;

  /// Error border & alert foreground.
  final Color errorBorder;

  /// Success banner background.
  final Color successBg;

  /// Success banner foreground.
  final Color successInk;

  /// Warning status chip background.
  final Color warningBg;

  /// Warning status chip foreground.
  final Color warningInk;

  /// Light Zinc palette (`portal.css :root`).
  static const PortalPalette lightBase = PortalPalette(
    canvas: Color(0xFFFAFAFA),
    sidebar: Color(0xFFFAFAFA),
    surface: Color(0xFFFFFFFF),
    surfaceSoft: Color(0xFFF4F4F5),
    ink: Color(0xFF09090B),
    subtleInk: Color(0xFF27272A),
    muted: Color(0xFF71717A),
    border: Color(0xFFE4E4E7),
    accent: Color(0xFF18181B),
    onAccent: Color(0xFFFAFAFA),
    errorBg: Color(0xFFFEF2F2),
    errorBorder: Color(0xFFDC2626),
    successBg: Color(0xFFECFDF5),
    successInk: Color(0xFF047857),
    warningBg: Color(0xFFFFF1CC),
    warningInk: Color(0xFF714600),
  );

  /// Dark Zinc palette (`portal.css :root[data-color-mode="dark"]`).
  static const PortalPalette darkBase = PortalPalette(
    canvas: Color(0xFF09090B),
    sidebar: Color(0xFF09090B),
    surface: Color(0xFF111114),
    surfaceSoft: Color(0xFF1C1C20),
    ink: Color(0xFFFAFAFA),
    subtleInk: Color(0xFFD4D4D8),
    muted: Color(0xFFA1A1AA),
    border: Color(0xFF27272A),
    accent: Color(0xFFFAFAFA),
    onAccent: Color(0xFF18181B),
    errorBg: Color(0xFF3B171B),
    errorBorder: Color(0xFFF87171),
    successBg: Color(0xFF0F2E24),
    successInk: Color(0xFF6EE7B7),
    warningBg: Color(0xFF443719),
    warningInk: Color(0xFFFFDF92),
  );

  @override
  PortalPalette copyWith({Color? accent, Color? onAccent}) => PortalPalette(
    canvas: canvas,
    sidebar: sidebar,
    surface: surface,
    surfaceSoft: surfaceSoft,
    ink: ink,
    subtleInk: subtleInk,
    muted: muted,
    border: border,
    accent: accent ?? this.accent,
    onAccent: onAccent ?? this.onAccent,
    errorBg: errorBg,
    errorBorder: errorBorder,
    successBg: successBg,
    successInk: successInk,
    warningBg: warningBg,
    warningInk: warningInk,
  );

  @override
  PortalPalette lerp(ThemeExtension<PortalPalette>? other, double t) {
    if (other is! PortalPalette) {
      return this;
    }
    return PortalPalette(
      canvas: Color.lerp(canvas, other.canvas, t) ?? canvas,
      sidebar: Color.lerp(sidebar, other.sidebar, t) ?? sidebar,
      surface: Color.lerp(surface, other.surface, t) ?? surface,
      surfaceSoft: Color.lerp(surfaceSoft, other.surfaceSoft, t) ?? surfaceSoft,
      ink: Color.lerp(ink, other.ink, t) ?? ink,
      subtleInk: Color.lerp(subtleInk, other.subtleInk, t) ?? subtleInk,
      muted: Color.lerp(muted, other.muted, t) ?? muted,
      border: Color.lerp(border, other.border, t) ?? border,
      accent: Color.lerp(accent, other.accent, t) ?? accent,
      onAccent: Color.lerp(onAccent, other.onAccent, t) ?? onAccent,
      errorBg: Color.lerp(errorBg, other.errorBg, t) ?? errorBg,
      errorBorder: Color.lerp(errorBorder, other.errorBorder, t) ?? errorBorder,
      successBg: Color.lerp(successBg, other.successBg, t) ?? successBg,
      successInk: Color.lerp(successInk, other.successInk, t) ?? successInk,
      warningBg: Color.lerp(warningBg, other.warningBg, t) ?? warningBg,
      warningInk: Color.lerp(warningInk, other.warningInk, t) ?? warningInk,
    );
  }
}

/// Builds the sharp right-angle Shadcn/AI-Elements Flutter [ThemeData] matching the web portal.
ThemeData buildPortalTheme({required Brightness brightness, required AppearanceState appearance}) {
  final bool isDark = brightness == Brightness.dark;
  final PortalPalette basePalette = isDark ? PortalPalette.darkBase : PortalPalette.lightBase;
  final int? hue = appearance.themeHue;
  final Color resolvedAccent = hue == null
      ? basePalette.accent
      : HSLColor.fromAHSL(
          1.0,
          hue.toDouble(),
          isDark ? 0.67 : 0.53,
          isDark ? 0.76 : 0.28,
        ).toColor();
  final Color resolvedOnAccent = hue == null
      ? basePalette.onAccent
      : (isDark ? const Color(0xFF09090B) : const Color(0xFFFFFFFF));

  final PortalPalette palette = basePalette.copyWith(
    accent: resolvedAccent,
    onAccent: resolvedOnAccent,
  );
  final PortalFontStyle font = appearance.fontStyle;
  final TextTheme typography = _buildTextTheme(palette, font);

  return ThemeData(
    useMaterial3: true,
    brightness: brightness,
    fontFamily: font.primaryFamily,
    fontFamilyFallback: font.fallbackFamilies,
    scaffoldBackgroundColor: palette.canvas,
    colorScheme: ColorScheme(
      brightness: brightness,
      primary: palette.accent,
      onPrimary: palette.onAccent,
      secondary: palette.surfaceSoft,
      onSecondary: palette.ink,
      error: palette.errorBorder,
      onError: Colors.white,
      surface: palette.surface,
      onSurface: palette.ink,
      outline: palette.border,
      surfaceContainerHighest: palette.surfaceSoft,
      onSurfaceVariant: palette.muted,
    ),
    textTheme: typography,
    dividerTheme: DividerThemeData(color: palette.border, thickness: 1, space: 1),
    cardTheme: CardThemeData(
      elevation: 0,
      color: palette.surface,
      margin: EdgeInsets.zero,
      shape: RoundedRectangleBorder(side: BorderSide(color: palette.border)),
    ),
    dialogTheme: DialogThemeData(
      backgroundColor: palette.surface,
      shape: RoundedRectangleBorder(side: BorderSide(color: palette.border)),
    ),
    bottomSheetTheme: BottomSheetThemeData(
      backgroundColor: palette.surface,
      shape: RoundedRectangleBorder(side: BorderSide(color: palette.border)),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        backgroundColor: palette.accent,
        foregroundColor: palette.onAccent,
        overlayColor: palette.onAccent.withValues(alpha: 0.14),
        animationDuration: const Duration(milliseconds: 160),
        minimumSize: const Size(48, 44),
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
        shape: const RoundedRectangleBorder(),
        textStyle: const TextStyle(fontSize: 15, fontWeight: FontWeight.w500),
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        foregroundColor: palette.ink,
        backgroundColor: palette.surface,
        overlayColor: palette.ink.withValues(alpha: 0.08),
        animationDuration: const Duration(milliseconds: 160),
        side: BorderSide(color: palette.border),
        minimumSize: const Size(48, 44),
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
        shape: const RoundedRectangleBorder(),
        textStyle: const TextStyle(fontSize: 15, fontWeight: FontWeight.w500),
      ),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(
        foregroundColor: palette.ink,
        overlayColor: palette.ink.withValues(alpha: 0.08),
        animationDuration: const Duration(milliseconds: 160),
        minimumSize: const Size(44, 40),
        shape: const RoundedRectangleBorder(),
        textStyle: const TextStyle(fontSize: 14.5, fontWeight: FontWeight.w500),
      ),
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: palette.surface,
      isDense: false,
      contentPadding: const EdgeInsets.symmetric(horizontal: 12, vertical: 12),
      border: OutlineInputBorder(
        borderRadius: BorderRadius.zero,
        borderSide: BorderSide(color: palette.border),
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: BorderRadius.zero,
        borderSide: BorderSide(color: palette.border),
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: BorderRadius.zero,
        borderSide: BorderSide(color: palette.accent, width: 1.5),
      ),
      labelStyle: TextStyle(color: palette.muted, fontSize: 14.5),
    ),
    extensions: <ThemeExtension<dynamic>>[palette],
  );
}

/// Convenience accessor for [PortalPalette] from [BuildContext].
PortalPalette portalPaletteOf(BuildContext context) =>
    Theme.of(context).extension<PortalPalette>() ?? PortalPalette.lightBase;

TextTheme _buildTextTheme(PortalPalette palette, PortalFontStyle font) {
  final TextStyle base = TextStyle(
    fontFamily: font.primaryFamily,
    fontFamilyFallback: font.fallbackFamilies,
    color: palette.ink,
  );
  return TextTheme(
    headlineSmall: base.copyWith(fontSize: 22, fontWeight: FontWeight.w600, height: 1.3),
    titleLarge: base.copyWith(fontSize: 18.5, fontWeight: FontWeight.w600, height: 1.35),
    titleMedium: base.copyWith(fontSize: 16, fontWeight: FontWeight.w600, height: 1.4),
    titleSmall: base.copyWith(fontSize: 14.5, fontWeight: FontWeight.w600, height: 1.4),
    bodyLarge: base.copyWith(fontSize: 15.5, fontWeight: FontWeight.w400, height: 1.55),
    bodyMedium: base.copyWith(fontSize: 14.5, fontWeight: FontWeight.w400, height: 1.5),
    bodySmall: base.copyWith(
      fontSize: 13,
      fontWeight: FontWeight.w400,
      color: palette.muted,
      height: 1.45,
    ),
    labelLarge: base.copyWith(fontSize: 14, fontWeight: FontWeight.w500),
    labelMedium: base.copyWith(fontSize: 12.5, fontWeight: FontWeight.w500),
  );
}
