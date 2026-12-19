import 'dart:io';
import 'package:material_ui/material_ui.dart';

/// Unified cross-platform typography (bundled Noto Sans SC + JetBrains Mono, with crisp OS fallbacks).
/// Eliminates Windows legacy SimSun/Roboto fallback and missing macOS-only `Menlo`.
class IdjFonts {
  static const String bundledSans = 'IdjSans';
  static const String bundledMono = 'IdjMono';

  static String primarySans(String preset) {
    if (preset == 'system') {
      return Platform.isMacOS ? 'PingFang SC' : 'Microsoft YaHei UI';
    }
    return bundledSans;
  }

  static List<String> sansFallback(String preset) {
    if (preset == 'system') {
      return Platform.isMacOS
          ? const ['PingFang SC', 'Hiragino Sans GB', 'SF Pro Text', bundledSans]
          : const ['Microsoft YaHei UI', 'Segoe UI Variable', 'Segoe UI', bundledSans];
    }
    return Platform.isMacOS
        ? const ['PingFang SC', 'SF Pro Text', 'Hiragino Sans GB']
        : const ['Microsoft YaHei UI', 'Segoe UI', 'Microsoft YaHei'];
  }

  static const String mono = bundledMono;
  static const List<String> monoFallback = [
    'SF Mono',
    'Menlo',
    'Cascadia Mono',
    'Consolas',
    bundledSans,
    'PingFang SC',
    'Microsoft YaHei UI',
  ];

  static TextStyle monoStyle({
    Color? color,
    double? fontSize,
    FontWeight? fontWeight,
    double? height,
    double? letterSpacing,
  }) =>
      TextStyle(
        color: color,
        fontSize: fontSize,
        fontWeight: fontWeight,
        height: height,
        letterSpacing: letterSpacing,
        fontFamily: mono,
        fontFamilyFallback: monoFallback,
      );
}

/// Pixel-matched to STV/Views/Theme.swift & android/.../Theme.kt.
/// Slate Marquee × Acid Lime design system (see DESIGN.md).
@immutable
class IdjColors {
  final bool dark;
  final Color bg;
  final Color surface;
  final Color elevated;
  final Color text;
  final Color secondary;
  final Color tertiary;
  final Color accent;
  final Color onAccent;
  final Color accentSoft;
  final Color accentLine;
  final Color accentWarm;
  final Color favorite;
  final Color ok;
  final Color danger;
  final Color hairline;
  final Color dockBg;
  final Color controlBg;
  final Color controlBgOnMedia;
  final Color sketchRim;
  final Color sketchRimOnMedia;
  final Color ambientStart;
  final Color ambientMid;
  final Color paper;
  final Color paperInk;
  final Color chrome;
  final Color pill;
  final Color ink;

  const IdjColors({
    required this.dark,
    required this.bg,
    required this.surface,
    required this.elevated,
    required this.text,
    required this.secondary,
    required this.tertiary,
    required this.accent,
    required this.onAccent,
    required this.accentSoft,
    required this.accentLine,
    required this.accentWarm,
    required this.favorite,
    required this.ok,
    required this.danger,
    required this.hairline,
    required this.dockBg,
    required this.controlBg,
    required this.controlBgOnMedia,
    required this.sketchRim,
    required this.sketchRimOnMedia,
    required this.ambientStart,
    required this.ambientMid,
    required this.paper,
    required this.paperInk,
    this.chrome = const Color(0xFF0B0E11),
    this.pill = const Color(0xFF445566),
    this.ink = const Color(0xFFFFFFFF),
  });

  static const IdjColors darkPalette = IdjColors(
    dark: true,
    bg: Color(0xFF14181C),
    surface: Color(0xFF1C2228),
    elevated: Color(0xFF242C35),
    text: Color(0xFFD8E0E8),
    secondary: Color(0xFF99AABB),
    tertiary: Color(0xFF6D8399),
    accent: Color(0xFFC8F542),
    onAccent: Color(0xFF0B0E11),
    accentSoft: Color(0x24C8F542),
    accentLine: Color(0x70C8F542),
    accentWarm: Color(0xFFF2B55C),
    favorite: Color(0xFFFF5FA8),
    ok: Color(0xFF5FD08A),
    danger: Color(0xFFFF6B6B),
    hairline: Color(0xFF2C3440),
    dockBg: Color(0xEB101418),
    controlBg: Color(0xEB1C2228),
    controlBgOnMedia: Color(0x8F0B0E11),
    sketchRim: Color(0xFF2C3440),
    sketchRimOnMedia: Color(0x38FFFFFF),
    ambientStart: Color(0x1AC8F542),
    ambientMid: Color(0x08445566),
    paper: Color(0xFFF7F1E6),
    paperInk: Color(0xFF14181C),
    chrome: Color(0xFF0B0E11),
    pill: Color(0xFF445566),
    ink: Color(0xFFFFFFFF),
  );

  static const IdjColors lightPalette = IdjColors(
    dark: false,
    bg: Color(0xFFFFFFFF),
    surface: Color(0xFFEEF1F4),
    elevated: Color(0xFFE4E9EE),
    text: Color(0xFF2C3440),
    secondary: Color(0xFF556677),
    tertiary: Color(0xFF738496),
    accent: Color(0xFF4F6B00),
    onAccent: Color(0xFFFFFFFF),
    accentSoft: Color(0x1C4F6B00),
    accentLine: Color(0x5C4F6B00),
    accentWarm: Color(0xFFD58514),
    favorite: Color(0xFFE03E82),
    ok: Color(0xFF1E9E57),
    danger: Color(0xFFD93A3A),
    hairline: Color(0xFFDDE3E9),
    dockBg: Color(0xF0F0F3F6),
    controlBg: Color(0xF0EEF1F4),
    controlBgOnMedia: Color(0x960B0E11),
    sketchRim: Color(0xFFDDE3E9),
    sketchRimOnMedia: Color(0x38FFFFFF),
    ambientStart: Color(0x124F6B00),
    ambientMid: Color(0x08C9D3DD),
    paper: Color(0xFFF7F1E6),
    paperInk: Color(0xFF14181C),
    chrome: Color(0xFFF6F8FA),
    pill: Color(0xFFC9D3DD),
    ink: Color(0xFF14181C),
  );
}

class IdjThemeScope extends InheritedWidget {
  final IdjColors colors;

  const IdjThemeScope({
    super.key,
    required this.colors,
    required super.child,
  });

  static IdjColors of(BuildContext context) {
    final scope = context.dependOnInheritedWidgetOfExactType<IdjThemeScope>();
    return scope?.colors ?? IdjColors.darkPalette;
  }

  @override
  bool updateShouldNotify(IdjThemeScope oldWidget) => colors.dark != oldWidget.colors.dark;
}

extension IdjThemeContext on BuildContext {
  IdjColors get idj => IdjThemeScope.of(this);
}

/// Unified Desktop Continuity Motion Tokens (2/3 of mobile timings, interruptible, reduced-motion aware).
class IdjMotion {
  IdjMotion._();

  /// Fast-start, gentle-settle continuity curve: cubic-bezier(0.32, 0.72, 0.0, 1.0).
  static const Curve continuityCurve = Cubic(0.32, 0.72, 0.0, 1.0);

  /// Same-screen internal displacement curve (reorder, filter, list shift).
  static const Curve internalCurve = Curves.easeInOutCubic;

  /// Panel / card-origin expand duration on desktop (240-360ms).
  static const Duration expand = Duration(milliseconds: 320);

  /// Mini music dock <-> full player overlay morph duration (280-340ms).
  static const Duration miniDockExpand = Duration(milliseconds: 300);

  /// Menus, drawers, and corner-anchored modals (200-280ms).
  static const Duration drawer = Duration(milliseconds: 240);

  /// Shared sliding capsule indicator duration for pointer triggers (240-280ms).
  static const Duration capsule = Duration(milliseconds: 260);

  /// Faster duration for keyboard-triggered transitions (~180ms).
  static const Duration keyboard = Duration(milliseconds: 180);

  /// List filter / reorder displacement duration.
  static const Duration reorder = Duration(milliseconds: 220);

  /// Per-item stagger interval for menu/panel entries (20-50ms).
  static const Duration itemStagger = Duration(milliseconds: 25);

  /// Pure opacity fade duration when OS Reduce Motion is enabled.
  static const Duration reducedFade = Duration(milliseconds: 150);

  /// Outgoing content fades out in the first 30% of travel; incoming fades in after 48%.
  static const double exitFadeEnd = 0.30;
  static const double enterFadeStart = 0.48;

  /// Respects OS-level Reduce Motion / Disable Animations accessibility preference.
  static bool isReducedMotion(BuildContext context) {
    return MediaQuery.disableAnimationsOf(context);
  }

  /// Resolves the effective duration given reduced-motion state and input modality.
  static Duration resolveDuration(
    BuildContext context,
    Duration normal, {
    bool keyboardTriggered = false,
  }) {
    if (isReducedMotion(context)) return reducedFade;
    if (keyboardTriggered) return keyboard;
    return normal;
  }
}
