import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

/// The 界面风格 (interface style) system: four shell skins the user
/// picks in 个性设置, applied instantly and persisted host-side
/// (ui_config `ui_style`, same SharedPreferences pattern as
/// `bottom_nav_style`).
///
/// A style is a *skin over the shell components* — settings rows,
/// app bars, the bottom bar, dialogs, switches, buttons, chips,
/// search fields — never a palette: theme colors keep coming from
/// the host scheme (ui_glass.dart), so switching style never
/// recolors the app and switching theme never restyles it. The
/// home poster layout stays the theme's business (RFW untouched),
/// and the seven bottom-nav presets keep their geometry and their
/// manual/theme priority rule; a style only re-skins the bar's
/// surface, selection indicator and label treatment.
///
/// [UiStyle.current] is the historical look, byte-for-byte: every
/// consumer below resolves to exactly what it painted before this
/// system existed, so picking 原生 (or never picking) changes
/// nothing.
///
/// How a style reaches the tree:
/// - [uiStyleTheme] builds the MaterialApp [ThemeData] (switch /
///   dialog / button / chip / input / card / app-bar / sheet
///   themes), so stock Material widgets follow the style with no
///   per-page code.
/// - [SettingsRow] / [SettingsGroupHeader] read [uiStyle] for
///   their geometry (grouped iOS rows, round Harmony cards, M3
///   list rows).
/// - [GlassSurface] (ui_glass.dart) reads it for the iOS frosted
///   chrome: app-bar surfaces blur even when the global glass
///   switch is off, through the same single BackdropFilter (never
///   stacked with the global glass blur, and the scroll deferral
///   is untouched).
/// - The shell bottom bar reads it as a skin over whichever of
///   the seven presets is effective.
/// Global-glass panel alpha mirrored from ui_glass.dart's UiConfig
/// (set on every config load; 0 = switch off, 1 = translucency
/// 0%, [GlassParams.panelFullAlpha] = translucency 100%). Lets
/// the custom switch and search-field faces in this file join
/// the glass treatment without a circular import.
double uiGlassAlpha = 0;

/// Translucency 0..1 recovered from [uiGlassAlpha] (0 while the
/// switch is off, where faces stay opaque anyway).
double get uiGlassT => uiGlassAlpha <= 0
    ? 0
    : ((1 - uiGlassAlpha) / (1 - GlassParams.panelFullAlpha))
        .clamp(0.0, 1.0)
        .toDouble();

/// The shared glass parameters every glass surface in the app
/// renders with (GlassSurface in ui_glass.dart, the settings
/// grouped cards, the shell bottom bar, dialogs and chips), so
/// the whole app speaks one glass language instead of each
/// surface inventing its own radius / shadow / rim: a large
/// 24dp card radius, a soft diffuse two-layer shadow, a fine
/// bright top highlight edge, a near-white translucent face in
/// light mode and a deep translucent face in dark mode, and a
/// pale accent-tinted selected capsule. Modelled on the
/// reference the user supplied (warm off-white page, pure-white
/// grouped cards at a large radius with no border and a whisper
/// shadow, colourful solid round icon badges) — texture only,
/// never its layout: the bottom bar keeps our own presets.
///
/// The constants live in this file because ui_glass.dart
/// imports ui_style.dart; the reverse import would be circular.
abstract final class GlassParams {
  /// Grouped-card / large glass card corner radius.
  static const double groupRadius = 28;

  /// Backdrop-blur sigma cap for a glass surface inside a
  /// scrollable that opted into real blur (the settings grouped
  /// card: one filter per group, never per row — per-row
  /// filters ghosted and stuttered, run 116). Past ~14 the blur
  /// is visually saturated while the kernel cost keeps growing.
  static const double scrollBlurSigma = 14;

  /// Fixed frost sigma for a surface that frosts even with the
  /// global glass switch off (iOS grouped card / chrome).
  static const double frostSigma = 16;

  /// Fixed frost tint alpha with the global switch off: white
  /// glass over the soft page background in light mode, deep
  /// glass in dark mode. This is the one deliberate exception
  /// to "glass off = opaque": the iOS style's own chrome /
  /// grouped card frost belongs to the style identity, not to
  /// the global glass switch (user-approved exception).
  static const double frostTintLight = 0.94;
  static const double frostTintDark = 0.74;

  /// True-translucency targets (user 2026-12-29: 透明度 100
  /// 真透）: the face alpha each category reaches at
  /// translucency 100%. Every category travels the full slider
  /// from opaque at 0% to its target at 100% via [alphaAt] —
  /// no fixed readability floor pins it near-opaque any more.
  /// Anti-ghosting is carried by backdrop blur (floating
  /// surfaces keep a minimum sigma) and the scrim, not by
  /// refusing to go transparent.
  static const double panelFullAlpha = 0.30;
  static const double chromeFullAlpha = 0.35;
  static const double rowFullAlpha = 0.42;
  static const double chipFullAlpha = 0.50;
  static const double selectedFullAlpha = 0.55;

  /// Face alpha for a category whose full-translucency target
  /// is [fullAlpha], at translucency [t] (0..1): opaque at
  /// t=0, [fullAlpha] at t=1, linear between
  /// (panel: 1 - 0.70t).
  static double alphaAt(double fullAlpha, double t) =>
      1 - (1 - fullAlpha) * t.clamp(0.0, 1.0);

  /// Inner-layer alpha so a face stacked on an already
  /// translucent [outerAlpha] plate composites to exactly
  /// [compositeAlpha] instead of stacking toward opaque:
  /// composite = 1 - (1-outer)(1-inner), solved for inner.
  /// 0 when the outer plate alone already reaches the target.
  static double innerAlpha(double compositeAlpha, double outerAlpha) {
    // Translucency 0: composite is opaque and the inner face
    // paints opaque too (its hue must still read as a chip/row
    // on the panel), not clear.
    if (compositeAlpha >= 1) return 1;
    if (outerAlpha >= compositeAlpha) return 0;
    if (outerAlpha <= 0) return compositeAlpha;
    return (1 - (1 - compositeAlpha) / (1 - outerAlpha))
        .clamp(0.0, 1.0)
        .toDouble();
  }
}

/// The one soft glass shadow: a faint contact layer grounding
/// the plate plus a wide, very faint ambient layer for lift.
/// Light mode stays whisper-faint (a stronger gray pool under
/// light glass read as dirt, user-reported on the home bar);
/// dark mode can afford more. Shared by GlassSurface, the
/// settings grouped cards and the bottom-bar capsule so every
/// floating glass plate casts the same shadow.
List<BoxShadow> glassSoftShadow(bool dark) => <BoxShadow>[
      // Contact layer: grounds the plate (emboss depth cue).
      BoxShadow(
        color: Colors.black.withAlpha(dark ? 84 : 28),
        offset: const Offset(0, 3),
        blurRadius: 10,
      ),
      // Ambient layer: the wide soft lift.
      BoxShadow(
        color: Colors.black.withAlpha(dark ? 56 : 18),
        offset: const Offset(0, 14),
        blurRadius: 36,
        spreadRadius: -8,
      ),
    ];

/// The pale selected-capsule face (reference: pale blue):
/// the accent washed toward white — paler in light mode, a
/// deeper wash in dark mode so the capsule still lifts off
/// the dark glass bar — solid enough that the accent
/// icon/label paired on it keeps its contrast. Shared by the
/// bottom-bar pill, the separated buttons and the expanded
/// label pill.
Color glassSelectedTint(Color accent, bool dark) =>
    Color.lerp(accent, Colors.white, dark ? 0.62 : 0.84)!;

enum UiStyle {
  current('current', '原生', '应用原来的样子，不做任何改变'),
  ios('ios', 'iOS', '分组列表、毛玻璃顶栏底栏、细分隔线'),
  harmony('harmony', '鸿蒙', '大圆角卡片、悬浮底栏、整体圆润'),
  material('material', 'Material', 'Material 3 组件规范，取色跟随主题');

  const UiStyle(this.id, this.displayName, this.description);

  /// Stable wire id (persisted host-side as `ui_style`).
  final String id;

  /// Picker / settings-row display name.
  final String displayName;

  /// Picker card one-line description.
  final String description;

  static UiStyle fromId(String? id) {
    for (final UiStyle style in UiStyle.values) {
      if (style.id == id) return style;
    }
    return UiStyle.current;
  }

  /// The geometry / treatment parameters this style renders with.
  UiStyleTokens get tokens => switch (this) {
        UiStyle.current => const UiStyleTokens(
            rowRadius: 16,
            rowMinHeight: 72,
            rowTopMargin: 8,
            rowPaddingH: 16,
            rowPaddingV: 12,
            iconBadgeSize: 48,
            iconBadgeRadius: 24,
            iconSize: 24,
            titleSize: 16,
            valueSize: 16,
            chevronSize: 20,
            dialogRadius: 28,
            cardRadius: 12,
            buttonRadius: 20,
            chipRadius: 8,
            sheetRadius: 28,
          ),
        // iOS grouped list, reference-app texture: one white
        // glass grouped card at the shared 24dp radius over a
        // soft page background, 56dp rows, colourful round
        // 36dp icon badges with white glyphs, 17pt title/value,
        // small gray chevron. rowRadius is the standalone-row
        // radius (grouped rows are flat inside the card, whose
        // radius the group container owns).
        UiStyle.ios => const UiStyleTokens(
            rowRadius: GlassParams.groupRadius,
            rowMinHeight: 56,
            // Standalone rows only; grouped rows are flat
            // inside the card and take no margin.
            rowTopMargin: 8,
            rowPaddingH: 16,
            rowPaddingV: 12,
            iconBadgeSize: 36,
            iconBadgeRadius: 18,
            iconSize: 20,
            titleSize: 17,
            valueSize: 17,
            chevronSize: 14,
            dialogRadius: 20,
            cardRadius: GlassParams.groupRadius,
            buttonRadius: 14,
            chipRadius: 10,
            sheetRadius: 24,
          ),
        // HarmonyOS: big-radius cards (20dp rows, 24dp dialogs and
        // sheets), 40dp rounded-square icon badges, pill buttons.
        UiStyle.harmony => const UiStyleTokens(
            rowRadius: 24,
            rowMinHeight: 68,
            rowTopMargin: 12,
            rowPaddingH: 18,
            rowPaddingV: 12,
            iconBadgeSize: 44,
            iconBadgeRadius: 14,
            iconSize: 23,
            titleSize: 16,
            valueSize: 14,
            chevronSize: 18,
            dialogRadius: 24,
            cardRadius: 20,
            buttonRadius: 24,
            chipRadius: 12,
            sheetRadius: 24,
          ),
        // Material 3: 12dp row cards, 40dp icon container, M3 type
        // scale (16 title / 14 value), 28dp dialogs and sheets,
        // full-pill buttons.
        UiStyle.material => const UiStyleTokens(
            rowRadius: 16,
            rowMinHeight: 68,
            rowTopMargin: 6,
            rowPaddingH: 16,
            rowPaddingV: 14,
            iconBadgeSize: 40,
            iconBadgeRadius: 20,
            iconSize: 22,
            titleSize: 16,
            valueSize: 14,
            chevronSize: 20,
            dialogRadius: 28,
            cardRadius: 12,
            buttonRadius: 24,
            chipRadius: 8,
            sheetRadius: 28,
          ),
      };
}

/// The geometry parameters one [UiStyle] renders the shell with.
/// Colors are never in here: they come from the theme scheme.
class UiStyleTokens {
  const UiStyleTokens({
    required this.rowRadius,
    required this.rowMinHeight,
    required this.rowTopMargin,
    required this.rowPaddingH,
    required this.rowPaddingV,
    required this.iconBadgeSize,
    required this.iconBadgeRadius,
    required this.iconSize,
    required this.titleSize,
    required this.valueSize,
    required this.chevronSize,
    required this.dialogRadius,
    required this.cardRadius,
    required this.buttonRadius,
    required this.chipRadius,
    required this.sheetRadius,
  });

  /// Settings-row card corner radius.
  final double rowRadius;
  final double rowMinHeight;

  /// Gap above each settings row.
  final double rowTopMargin;
  final double rowPaddingH;
  final double rowPaddingV;

  /// Settings-row leading icon badge: size and corner radius
  /// (radius = size/2 reads as the historical circle).
  final double iconBadgeSize;
  final double iconBadgeRadius;
  final double iconSize;
  final double titleSize;
  final double valueSize;
  final double chevronSize;

  /// Alert-dialog corner radius.
  final double dialogRadius;

  /// Stock Card corner radius.
  final double cardRadius;

  /// Filled/outlined button corner radius.
  final double buttonRadius;
  final double chipRadius;

  /// Bottom-sheet top corner radius.
  final double sheetRadius;
}

/// The live interface style. The MaterialApp theme, the settings
/// rows, the glass chrome and the shell bar all listen to this, so
/// picking a style restyles every screen at once.
final ValueNotifier<UiStyle> uiStyle =
    ValueNotifier<UiStyle>(UiStyle.current);

const MethodChannel _channel =
    MethodChannel('com.github.maoyingshi.osc.tv/ui_config');

/// Loads the persisted style before the first frame (called from
/// main(), next to loadBottomNavStyle). Never throws; an unknown
/// or missing id is [UiStyle.current].
Future<void> loadUiStyle() async {
  try {
    final String? id = await _channel.invokeMethod<String>('getUiStyle');
    uiStyle.value = UiStyle.fromId(id);
  } catch (_) {
    // Keep 原生 when the host cannot answer.
  }
}

/// Picks a style: applies immediately and persists host-side.
Future<void> pickUiStyle(UiStyle style) async {
  uiStyle.value = style;
  try {
    await _channel.invokeMethod<void>('setUiStyle', style.id);
  } catch (_) {
    // The notifier already applied the change for this session.
  }
}

/// The page background a style paints behind its content: the
/// scaffold colour of [uiStyleTheme]. Extracted so the system-bar
/// overlay style below (and main.dart's shell-level fallback) can
/// key off exactly the colour that will show under the bars.
Color uiStyleScaffoldColor(UiStyle style, ColorScheme scheme) {
  final bool dark = scheme.brightness == Brightness.dark;
  return switch (style) {
    // iOS grouped background / Harmony soft background, blended
    // toward the theme surface so a colored theme still reads as
    // itself; M3 keeps the scheme surface container; the native
    // style is the plain scheme surface (ThemeData's default).
    UiStyle.ios => Color.lerp(
        scheme.surface,
        dark ? const Color(0xFF0B0E14) : const Color(0xFFF5F4EF),
        0.92,
      )!,
    UiStyle.harmony => Color.lerp(
        scheme.surface,
        dark ? const Color(0xFF16181D) : const Color(0xFFF1F3F5),
        0.88,
      )!,
    UiStyle.material => scheme.surfaceContainerLowest,
    UiStyle.current => scheme.surface,
  };
}

/// The fixed page background painted behind the root Navigator
/// (main.dart builder): under iOS a soft two-stop gradient —
/// pale blue-gray in light mode, deep blue-black in dark mode,
/// both blended toward the theme surface so a coloured theme
/// still reads as itself — which the translucent white glass
/// grouped cards float over (the reference app's soft base;
/// a flat gray page under a flat white card is exactly what
/// read as "no glass" next to it). The iOS scaffold colour is
/// transparent (see [uiStyleTheme]) so this gradient is the
/// page background; pages that paint their own background
/// (home wallpaper, player) cover it. Other styles keep their
/// solid scaffold colour, unchanged.
BoxDecoration uiStylePageBackground(UiStyle style, ColorScheme scheme) {
  if (style != UiStyle.ios) {
    return BoxDecoration(color: uiStyleScaffoldColor(style, scheme));
  }
  final bool dark = scheme.brightness == Brightness.dark;
  return BoxDecoration(
    gradient: LinearGradient(
      begin: Alignment.topLeft,
      end: Alignment.bottomRight,
      colors: <Color>[
        Color.lerp(
          scheme.surface,
          dark ? const Color(0xFF141926) : const Color(0xFFF7F5EF),
          0.88,
        )!,
        Color.lerp(
          scheme.surface,
          dark ? const Color(0xFF05070C) : const Color(0xFFEFEAE0),
          0.88,
        )!,
      ],
    ),
  );
}

/// System-bar style for a page whose background is [background]:
/// transparent bars (the host is edge-to-edge, so the page colour /
/// wallpaper itself shows through — no white strip) with icon
/// brightness picked from that background, so a dark custom theme
/// in light mode (or the reverse) keeps readable bar icons.
SystemUiOverlayStyle overlayStyleForBackground(Color background) {
  final bool lightBackground =
      ThemeData.estimateBrightnessForColor(background) == Brightness.light;
  final Brightness iconBrightness =
      lightBackground ? Brightness.dark : Brightness.light;
  return SystemUiOverlayStyle(
    statusBarColor: Colors.transparent,
    statusBarIconBrightness: iconBrightness,
    statusBarBrightness:
        lightBackground ? Brightness.light : Brightness.dark,
    systemNavigationBarColor: Colors.transparent,
    systemNavigationBarIconBrightness: iconBrightness,
    systemNavigationBarContrastEnforced: false,
  );
}

/// The overlay style for ordinary themed pages of [style].
SystemUiOverlayStyle uiStyleOverlayStyle(UiStyle style, ColorScheme scheme) =>
    overlayStyleForBackground(uiStyleScaffoldColor(style, scheme));

/// Builds the MaterialApp theme for [style] over the host [scheme].
///
/// [UiStyle.current] returns exactly the historical theme (scheme
/// only) so the default look cannot drift. The other styles layer
/// component themes on the same scheme — the palette is always the
/// theme's, only shapes, sizes and treatments change.
ThemeData uiStyleTheme(
  UiStyle style,
  ColorScheme scheme, {
  double glassAlpha = 0,
  Color? glassFrame,
}) {
  if (style == UiStyle.current) {
    final ThemeData base = ThemeData(
      colorScheme: scheme,
      // Only the bar icons: every other app-bar field stays at its
      // default, so the native look is unchanged apart from the
      // status/navigation bars following the page background.
      appBarTheme: AppBarTheme(
        systemOverlayStyle: uiStyleOverlayStyle(style, scheme),
      ),
    );
    // Global glass on: even the native style's stock components
    // join the glass treatment (user: 原生默认主题下所有控件加
    // 玻璃特效). Off: the historical theme, byte-for-byte.
    return glassAlpha > 0
        ? glassifyTheme(base, scheme, glassAlpha, glassFrame)
        : base;
  }
  final UiStyleTokens t = style.tokens;
  final bool dark = scheme.brightness == Brightness.dark;
  final RoundedRectangleBorder buttonShape = RoundedRectangleBorder(
    borderRadius: BorderRadius.circular(t.buttonRadius),
  );
  final ThemeData styled = ThemeData(
    colorScheme: scheme,
    // iOS grouped background / Harmony soft background, blended
    // toward the theme surface so a colored theme still reads as
    // itself; M3 keeps the scheme surface.
    // iOS: transparent scaffold over the fixed soft gradient
    // the shell paints behind the Navigator
    // (uiStylePageBackground); the grouped glass cards need
    // that soft base behind them to read as glass. Other
    // styles keep their solid scaffold colour.
    scaffoldBackgroundColor: style == UiStyle.ios
        ? Colors.transparent
        : uiStyleScaffoldColor(style, scheme),
    appBarTheme: switch (style) {
      // iOS nav bar: centered 17pt semibold title; the frosted
      // background comes from the pages' GlassSurface flexible
      // space (ui_glass.dart blurs it under this style even with
      // the global glass switch off). Pages without one get the
      // grouped background, solid.
      UiStyle.ios => AppBarTheme(
          systemOverlayStyle: uiStyleOverlayStyle(style, scheme),
          centerTitle: true,
          // Bare iOS bars (no GlassSurface flexible space of
          // their own): white glass at a high tint over the
          // soft page gradient, not flat grouped gray.
          backgroundColor: Color.lerp(
            scheme.surface,
            dark ? const Color(0xFF14161C) : Colors.white,
            0.9,
          )!.withAlpha(dark ? 222 : 214),
          foregroundColor: scheme.onSurface,
              scrolledUnderElevation: 0,
          titleTextStyle: TextStyle(
            color: scheme.onSurface,
            fontSize: 17,
            fontWeight: FontWeight.w600,
          ),
        ),
      // HarmonyOS top bar: left-aligned 20pt semibold.
      UiStyle.harmony => AppBarTheme(
          systemOverlayStyle: uiStyleOverlayStyle(style, scheme),
          centerTitle: false,
          backgroundColor: Color.lerp(
            scheme.surface,
            dark ? const Color(0xFF16181D) : const Color(0xFFF1F3F5),
            0.88,
          ),
          foregroundColor: scheme.onSurface,
              scrolledUnderElevation: 0,
          titleTextStyle: TextStyle(
            color: scheme.onSurface,
            fontSize: 22,
            fontWeight: FontWeight.w700,
          ),
        ),
      // M3 top app bar: surface, titleLarge, no tint shadow.
      _ => AppBarTheme(
          systemOverlayStyle: uiStyleOverlayStyle(style, scheme),
          centerTitle: false,
          backgroundColor: scheme.surface,
          foregroundColor: scheme.onSurface,
              scrolledUnderElevation: 0,
          titleTextStyle: TextStyle(
            color: scheme.onSurface,
            fontSize: 22,
            fontWeight: FontWeight.w400,
          ),
        ),
    },
    cardTheme: CardThemeData(
      color: scheme.surfaceContainerLow,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(t.cardRadius),
      ),
    ),
    dialogTheme: DialogThemeData(
      backgroundColor: style == UiStyle.material
          ? scheme.surfaceContainerHigh
          : scheme.surfaceContainerLowest,
      elevation: style == UiStyle.ios ? 0 : null,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(t.dialogRadius),
      ),
      titleTextStyle: TextStyle(
        color: scheme.onSurface,
        fontSize: style == UiStyle.ios ? 17 : 20,
        fontWeight: style == UiStyle.material
            ? FontWeight.w400
            : FontWeight.w600,
      ),
      contentTextStyle: TextStyle(
        color: scheme.onSurfaceVariant,
        fontSize: style == UiStyle.ios ? 13 : 14,
      ),
    ),
    bottomSheetTheme: BottomSheetThemeData(
      backgroundColor: scheme.surfaceContainerLow,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(
          top: Radius.circular(t.sheetRadius),
        ),
      ),
    ),
    // Popup menus and snack bars join the style too (they were the
    // two stock overlays left on M3 defaults under every style):
    // iOS/HarmonyOS rounded menu + pill-ish snack bar, Material
    // keeps the M3 4dp menu / snack-bar shape. Faces stay scheme
    // colours, paired with their on-colours.
    popupMenuTheme: PopupMenuThemeData(
      color: scheme.surfaceContainer,
      surfaceTintColor: Colors.transparent,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(
          switch (style) {
            UiStyle.ios => 13,
            UiStyle.harmony => 16,
            _ => 4,
          },
        ),
      ),
      textStyle: TextStyle(
        color: scheme.onSurface,
        fontSize: style == UiStyle.ios ? 17 : 14,
      ),
    ),
    snackBarTheme: SnackBarThemeData(
      backgroundColor: scheme.inverseSurface,
      contentTextStyle: TextStyle(
        color: scheme.onInverseSurface,
        fontSize: 14,
      ),
      // Top corners only: snack bars sit flush with the screen
      // bottom (fixed behaviour), so a full pill radius would
      // leave notches at the bottom corners.
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(
          top: Radius.circular(
            switch (style) {
              UiStyle.ios => 12,
              UiStyle.harmony => 16,
              _ => 4,
            },
          ),
        ),
      ),
    ),
    switchTheme: _switchTheme(style, scheme),
    checkboxTheme: CheckboxThemeData(
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(
          style == UiStyle.harmony ? 6 : style == UiStyle.ios ? 10 : 2,
        ),
      ),
      fillColor: WidgetStateProperty.resolveWith(
        (Set<WidgetState> states) =>
            states.contains(WidgetState.selected)
                ? (style == UiStyle.ios
                    ? const Color(0xFF34C759)
                    : scheme.primary)
                : Colors.transparent,
      ),
      checkColor: const WidgetStatePropertyAll<Color>(Colors.white),
    ),
    radioTheme: RadioThemeData(
      fillColor: WidgetStateProperty.resolveWith(
        (Set<WidgetState> states) =>
            states.contains(WidgetState.selected)
                ? (style == UiStyle.ios
                    ? const Color(0xFF34C759)
                    : scheme.primary)
                : scheme.onSurfaceVariant,
      ),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        shape: buttonShape,
        // Emboss lift in every style, glass or not: soft shadow at
        // rest, settles when pressed. Light mode shadow stays
        // faint so it never reads as a gray pool.
        elevation: 3,
        shadowColor: Colors.black.withAlpha(dark ? 84 : 36),
      ),
    ),
    elevatedButtonTheme: ElevatedButtonThemeData(
      style: ElevatedButton.styleFrom(
        shape: buttonShape,
        elevation: 3,
        shadowColor: Colors.black.withAlpha(dark ? 84 : 36),
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(
        shape: buttonShape,
        elevation: 2,
        shadowColor: Colors.black.withAlpha(dark ? 64 : 28),
        side: BorderSide(
          color: dark
              ? Colors.white.withAlpha(72)
              : Color.lerp(Colors.white, scheme.outlineVariant, 0.35)!
                  .withAlpha(210),
        ),
      ),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(
        shape: buttonShape,
        textStyle: TextStyle(
          fontSize: style == UiStyle.ios ? 17 : 14,
          fontWeight:
              style == UiStyle.ios ? FontWeight.w400 : FontWeight.w500,
        ),
      ),
    ),
    chipTheme: ChipThemeData(
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(t.chipRadius),
      ),
      elevation: 3,
      pressElevation: 1,
      shadowColor: Colors.black.withAlpha(dark ? 84 : 36),
      selectedShadowColor: scheme.primary.withAlpha(dark ? 72 : 52),
    ),
    inputDecorationTheme: _inputTheme(style, scheme),
    dividerTheme: DividerThemeData(
      color: style == UiStyle.ios
          ? scheme.outlineVariant.withAlpha(dark ? 90 : 140)
          : scheme.outlineVariant,
      thickness: style == UiStyle.ios ? 0.5 : 1,
    ),
    listTileTheme: ListTileThemeData(
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(t.rowRadius),
      ),
      titleTextStyle: TextStyle(
        color: scheme.onSurface,
        fontSize: t.titleSize,
      ),
      subtitleTextStyle: TextStyle(
        color: scheme.onSurfaceVariant,
        fontSize: 13,
      ),
    ),
    sliderTheme: SliderThemeData(
      activeTrackColor: scheme.primary,
      thumbColor: scheme.primary,
    ),
    progressIndicatorTheme: ProgressIndicatorThemeData(
      color: scheme.primary,
    ),
  );
  return glassAlpha > 0
      ? glassifyTheme(styled, scheme, glassAlpha, glassFrame)
      : styled;
}

/// Global-glass component faces for every stock Material widget:
/// translucent tint of the component's own scheme colour, the
/// shared 1px highlight frame, soft shadow where the component
/// floats. Selected states take the theme primary as a light
/// glass face (reference panel's pale-blue selected capsule,
/// recoloured by the theme). Applied only while the global
/// glass switch is on; shapes/radii from the interface style
/// are preserved by copying the existing component themes.
/// Public so a derived theme (color_picker.dart
/// derivedDialogTheme, which re-derives every face solid from
/// the palette being edited) can re-glassify itself instead of
/// leaving editor dialogs / the code page solid inside a glass
/// app.
BorderRadius _inputRadius(ThemeData base) {
  final InputBorder? border = base.inputDecorationTheme.border;
  if (border is OutlineInputBorder) return border.borderRadius;
  return BorderRadius.circular(999);
}

ThemeData glassifyTheme(
  ThemeData base,
  ColorScheme scheme,
  double alpha,
  Color? frame,
) {
  // A fully transparent base face stays transparent (the
  // derived editor theme's list tiles): tinting it would paint
  // a translucent black plate where no face was intended.
  Color tint(Color c, [double? a]) =>
      c.a == 0 ? c : c.withAlpha(((a ?? alpha) * 255).round());
  final BorderSide side = BorderSide(
    color: frame ??
        (scheme.brightness == Brightness.dark
            ? Colors.white.withAlpha(80)
            : Color.lerp(Colors.white, scheme.outlineVariant, 0.35)!
                .withAlpha(210)),
    width: 1,
  );
  RoundedRectangleBorder shapeOf(ShapeBorder? shape, double radius) {
    if (shape is RoundedRectangleBorder) {
      return RoundedRectangleBorder(
        borderRadius: shape.borderRadius,
        side: side,
      );
    }
    return RoundedRectangleBorder(
      borderRadius: BorderRadius.circular(radius),
      side: side,
    );
  }

  ButtonStyle glassButton(Color face, Color onFace, ShapeBorder? shape) {
    return ButtonStyle(
      backgroundColor: WidgetStateProperty.resolveWith((states) {
        if (states.contains(WidgetState.disabled)) {
          return tint(scheme.surfaceContainerHighest, 0.4);
        }
        if (states.contains(WidgetState.pressed) ||
            states.contains(WidgetState.selected)) {
          return tint(Color.lerp(face, scheme.primary, 0.18)!, selectedAlpha);
        }
        return tint(face, chipAlpha);
      }),
      foregroundColor: WidgetStateProperty.resolveWith((states) =>
          states.contains(WidgetState.disabled)
              ? scheme.onSurfaceVariant.withAlpha(140)
              : onFace),
      side: WidgetStatePropertyAll<BorderSide>(side),
      shape: WidgetStatePropertyAll<OutlinedBorder>(shapeOf(shape, 999)),
      // Emboss lift: glass buttons float on a soft shadow and
      // settle when pressed, instead of lying flat on the panel.
      elevation: WidgetStateProperty.resolveWith<double>((states) =>
          states.contains(WidgetState.pressed) ? 1 : 4),
      shadowColor: WidgetStatePropertyAll<Color>(
          Colors.black.withAlpha(scheme.brightness == Brightness.dark ? 96 : 44)),
    );
  }

  // [alpha] is the panel alpha (1 - 0.70t); recover t and
  // derive every category from its full-translucency target
  // (GlassParams): chrome 0.35, row 0.42, chip 0.50,
  // selected 0.55 at t=1, all opaque at t=0. No fixed floor.
  final double t =
      ((1 - alpha) / (1 - GlassParams.panelFullAlpha)).clamp(0.0, 1.0);
  final double panelAlpha = alpha;
  final double chromeAlpha = GlassParams.alphaAt(GlassParams.chromeFullAlpha, t);
  final double rowAlpha = GlassParams.alphaAt(GlassParams.rowFullAlpha, t);
  final double chipAlpha = GlassParams.alphaAt(GlassParams.chipFullAlpha, t);
  final double selectedAlpha =
      GlassParams.alphaAt(GlassParams.selectedFullAlpha, t);
  return base.copyWith(
    // Page face: opaque, deliberately — except a base theme
    // whose scaffold is fully transparent on purpose (iOS:
    // the shell paints a fixed soft gradient behind the
    // Navigator, uiStylePageBackground, so the page bottom
    // shows that soft base, never the black window or a
    // previous route's text). The alpha argument is the panel
    // alpha (0.30 at translucency 100%), so tinting the scaffold
    // with it would leave whatever sits behind the route — the
    // black host window, the wallpaper, or the previous route's
    // text — showing through the page bottom, and page text
    // (paired with the solid scaffold colour) would collide
    // with it. The page bottom is not a glass face, so the
    // page bottom is the solid scaffold colour and the glass lives on the
    // components above it. Canvas follows the same rule
    // (dropdown-button menus and other canvas-coloured surfaces
    // paint from it, over the same backdrop).
    scaffoldBackgroundColor: base.scaffoldBackgroundColor.a == 0
        ? Colors.transparent
        : base.scaffoldBackgroundColor.withAlpha(255),
    canvasColor: base.canvasColor.a == 0
        ? scheme.surface
        : base.canvasColor.withAlpha(255),
    // Bare app bars (no GlassSurface flexible space of their
    // own) get the same tint + a 1px frame on the bottom edge;
    // bars that paint their own glass set backgroundColor
    // explicitly and are untouched by the theme.
    appBarTheme: (base.appBarTheme).copyWith(
      backgroundColor: tint(
        base.appBarTheme.backgroundColor ?? scheme.surface,
        chromeAlpha,
      ),
      foregroundColor:
          base.appBarTheme.foregroundColor ?? scheme.onSurface,
      surfaceTintColor: Colors.transparent,
      shape: base.appBarTheme.shape is RoundedRectangleBorder
          ? shapeOf(base.appBarTheme.shape, 0)
          : Border(bottom: side),
    ),
    dropdownMenuTheme: (base.dropdownMenuTheme).copyWith(
      menuStyle: MenuStyle(
        backgroundColor: WidgetStatePropertyAll<Color>(
          tint(scheme.surfaceContainerHigh, panelAlpha),
        ),
        surfaceTintColor:
            const WidgetStatePropertyAll<Color>(Colors.transparent),
        side: WidgetStatePropertyAll<BorderSide>(side),
        shape: WidgetStatePropertyAll<OutlinedBorder>(
          shapeOf(
            base.dropdownMenuTheme.menuStyle?.shape
                ?.resolve(<WidgetState>{}),
            12,
          ),
        ),
      ),
    ),
    textSelectionTheme: (base.textSelectionTheme).copyWith(
      cursorColor: scheme.primary,
      selectionColor: tint(scheme.primaryContainer, selectedAlpha),
      selectionHandleColor: scheme.primary,
    ),
    cardTheme: (base.cardTheme).copyWith(
      color: tint(base.cardTheme.color ?? scheme.surfaceContainerLow, rowAlpha),
      shape: shapeOf(base.cardTheme.shape, 12),
      elevation: 4,
      shadowColor: Colors.black
          .withAlpha(scheme.brightness == Brightness.dark ? 84 : 32),
    ),
    chipTheme: (base.chipTheme).copyWith(
      backgroundColor: tint(scheme.surfaceContainerHigh, chipAlpha),
      selectedColor: tint(
        Color.lerp(scheme.primaryContainer, scheme.primary, 0.22)!,
        selectedAlpha,
      ),
      secondarySelectedColor: tint(scheme.secondaryContainer, chipAlpha),
      disabledColor: tint(scheme.surfaceContainerHighest, 0.4),
      // Label/checkmark paired with the glass faces above:
      // unselected text on the surface tint, selected text and
      // checkmark on the primary-container glass capsule.
      labelStyle: (base.chipTheme.labelStyle ?? const TextStyle())
          .copyWith(color: scheme.onSurface),
      secondaryLabelStyle:
          (base.chipTheme.secondaryLabelStyle ?? const TextStyle())
              .copyWith(color: scheme.onPrimaryContainer),
      checkmarkColor: scheme.onPrimaryContainer,
      iconTheme: IconThemeData(color: scheme.onSurfaceVariant),
      side: side,
      shape: shapeOf(base.chipTheme.shape, 999),
      elevation: 3,
      pressElevation: 1,
      shadowColor: Colors.black
          .withAlpha(scheme.brightness == Brightness.dark ? 84 : 36),
      // Selected chip glows in the accent, like CategoryPillChip.
      selectedShadowColor: scheme.primary
          .withAlpha(scheme.brightness == Brightness.dark ? 72 : 52),
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: glassButton(
        scheme.primary,
        scheme.onPrimary,
        base.filledButtonTheme.style?.shape?.resolve(<WidgetState>{}),
      ),
    ),
    elevatedButtonTheme: ElevatedButtonThemeData(
      style: glassButton(
        scheme.surfaceContainerLow,
        scheme.primary,
        base.elevatedButtonTheme.style?.shape?.resolve(<WidgetState>{}),
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: glassButton(
        scheme.surfaceContainerLow,
        scheme.onSurface,
        base.outlinedButtonTheme.style?.shape?.resolve(<WidgetState>{}),
      ),
    ),
    // Text buttons get a glass face too (dialog actions were
    // the one stock control left transparent until pressed,
    // floating bare on the dialog glass): a surface tint at
    // rest, the primary-container tint pressed/selected, the
    // shared rim, primary label paired against both faces.
    // The style's own text size / padding / shape survive via
    // copyWith on the base style instead of being rebuilt.
    textButtonTheme: TextButtonThemeData(
      style: (base.textButtonTheme.style ?? const ButtonStyle()).copyWith(
        foregroundColor: WidgetStateProperty.resolveWith((states) =>
            states.contains(WidgetState.disabled)
                ? scheme.onSurfaceVariant.withAlpha(140)
                : scheme.primary),
        backgroundColor: WidgetStateProperty.resolveWith((states) {
          if (states.contains(WidgetState.disabled)) {
            return tint(scheme.surfaceContainerHighest, 0.4);
          }
          if (states.contains(WidgetState.pressed) ||
              states.contains(WidgetState.selected)) {
            return tint(
              Color.lerp(scheme.primaryContainer, scheme.primary, 0.14)!,
              selectedAlpha,
            );
          }
          return tint(
            scheme.surfaceContainerHigh,
            chipAlpha,
          );
        }),
        side: WidgetStatePropertyAll<BorderSide>(side),
        shape: base.textButtonTheme.style?.shape ??
            WidgetStatePropertyAll<OutlinedBorder>(shapeOf(null, 999)),
        elevation: WidgetStateProperty.resolveWith<double>((states) =>
            states.contains(WidgetState.pressed) ? 1 : 3),
        shadowColor:
            WidgetStatePropertyAll<Color>(Colors.black.withAlpha(
                scheme.brightness == Brightness.dark ? 84 : 36)),
      ),
    ),
    segmentedButtonTheme: SegmentedButtonThemeData(
      style: ButtonStyle(
        backgroundColor: WidgetStateProperty.resolveWith((states) =>
            states.contains(WidgetState.selected)
                ? tint(
                    Color.lerp(
                        scheme.primaryContainer, scheme.primary, 0.22)!,
                    selectedAlpha,
                  )
                : tint(scheme.surfaceContainerHigh, chipAlpha)),
        foregroundColor: WidgetStateProperty.resolveWith((states) =>
            states.contains(WidgetState.selected)
                ? scheme.onPrimaryContainer
                : scheme.onSurface),
        side: WidgetStatePropertyAll<BorderSide>(side),
        elevation: WidgetStateProperty.resolveWith<double>((states) =>
            states.contains(WidgetState.pressed) ? 1 : 4),
        shadowColor:
            WidgetStatePropertyAll<Color>(Colors.black.withAlpha(
                scheme.brightness == Brightness.dark ? 96 : 44)),
      ),
    ),
    floatingActionButtonTheme: (base.floatingActionButtonTheme).copyWith(
      backgroundColor: tint(scheme.primaryContainer, chipAlpha),
      foregroundColor: scheme.onPrimaryContainer,
      shape: shapeOf(base.floatingActionButtonTheme.shape, 16),
      elevation: 5,
      focusElevation: 6,
      hoverElevation: 6,
      highlightElevation: 3,
    ),
    dialogTheme: (base.dialogTheme).copyWith(
      backgroundColor: tint(
        base.dialogTheme.backgroundColor ?? scheme.surfaceContainerHigh,
        panelAlpha,
      ),
      shape: shapeOf(base.dialogTheme.shape, 28),
    ),
    bottomSheetTheme: (base.bottomSheetTheme).copyWith(
      backgroundColor: tint(
        base.bottomSheetTheme.backgroundColor ??
            scheme.surfaceContainerLow,
        panelAlpha,
      ),
      // Top corners only when the style set no shape: a sheet
      // sits flush with the screen bottom.
      shape: base.bottomSheetTheme.shape is RoundedRectangleBorder
          ? shapeOf(base.bottomSheetTheme.shape, 28)
          : RoundedRectangleBorder(
              borderRadius: const BorderRadius.vertical(
                top: Radius.circular(28),
              ),
              side: side,
            ),
    ),
    popupMenuTheme: (base.popupMenuTheme).copyWith(
      color: tint(base.popupMenuTheme.color ?? scheme.surfaceContainer, panelAlpha),
      shape: shapeOf(base.popupMenuTheme.shape, 12),
    ),
    snackBarTheme: (base.snackBarTheme).copyWith(
      backgroundColor: tint(scheme.inverseSurface, panelAlpha),
      shape: shapeOf(base.snackBarTheme.shape, 12),
    ),
    inputDecorationTheme: (base.inputDecorationTheme).copyWith(
      filled: true,
      fillColor: tint(scheme.surfaceContainerHigh, rowAlpha),
      border: OutlineInputBorder(
        borderRadius: _inputRadius(base),
        borderSide: side,
      ),
      enabledBorder: OutlineInputBorder(
        borderRadius: _inputRadius(base),
        borderSide: side,
      ),
      focusedBorder: OutlineInputBorder(
        borderRadius: _inputRadius(base),
        borderSide: BorderSide(color: scheme.primary, width: 1.5),
      ),
    ),
    listTileTheme: (base.listTileTheme).copyWith(
      tileColor: tint(
        base.listTileTheme.tileColor ?? scheme.surfaceContainerLow,
        rowAlpha,
      ),
      selectedTileColor: tint(scheme.primaryContainer, selectedAlpha),
      selectedColor: scheme.onPrimaryContainer,
      shape: shapeOf(base.listTileTheme.shape, 12),
    ),
    expansionTileTheme: (base.expansionTileTheme).copyWith(
      backgroundColor: tint(scheme.surfaceContainerLow, rowAlpha),
      collapsedBackgroundColor: tint(scheme.surfaceContainerLow, rowAlpha),
      shape: shapeOf(base.expansionTileTheme.shape, 16),
      collapsedShape: shapeOf(base.expansionTileTheme.collapsedShape, 16),
    ),
    bannerTheme: (base.bannerTheme).copyWith(
      backgroundColor: tint(scheme.error, selectedAlpha),
      contentTextStyle: TextStyle(color: scheme.onError),
    ),
    sliderTheme: (base.sliderTheme).copyWith(
      inactiveTrackColor: tint(scheme.surfaceContainerHighest, chipAlpha),
      thumbColor: scheme.primary,
      overlayColor: tint(scheme.primary, 0.16),
    ),
    progressIndicatorTheme: (base.progressIndicatorTheme).copyWith(
      color: scheme.primary,
      linearTrackColor: tint(scheme.surfaceContainerHighest, chipAlpha),
      circularTrackColor: tint(scheme.surfaceContainerHighest, chipAlpha),
    ),
    tabBarTheme: (base.tabBarTheme).copyWith(
      indicator: BoxDecoration(
        color: tint(
          Color.lerp(scheme.primaryContainer, scheme.primary, 0.22)!,
          selectedAlpha,
        ),
        borderRadius: BorderRadius.circular(999),
        border: Border.all(color: side.color, width: 1),
        boxShadow: <BoxShadow>[
          BoxShadow(
            color: Colors.black.withAlpha(56),
            offset: const Offset(0, 2),
            blurRadius: 6,
          ),
        ],
      ),
      indicatorSize: TabBarIndicatorSize.tab,
      labelColor: scheme.onPrimaryContainer,
      unselectedLabelColor: scheme.onSurfaceVariant,
      dividerColor: Colors.transparent,
    ),
    dividerTheme: (base.dividerTheme).copyWith(
      color: tint(scheme.outlineVariant, 0.55),
    ),
    iconButtonTheme: IconButtonThemeData(
      style: ButtonStyle(
        // Same face family as the text button above: chip
        // tint + rim at rest, selected tint pressed.
        backgroundColor: WidgetStateProperty.resolveWith((states) =>
            states.contains(WidgetState.pressed)
                ? tint(scheme.primaryContainer, selectedAlpha)
                : tint(
                    scheme.surfaceContainerHigh,
                    chipAlpha,
                  )),
        foregroundColor: WidgetStatePropertyAll<Color>(scheme.onSurface),
        side: WidgetStatePropertyAll<BorderSide>(side),
        shape: const WidgetStatePropertyAll<OutlinedBorder>(
          CircleBorder(),
        ),
        elevation: WidgetStateProperty.resolveWith<double>((states) =>
            states.contains(WidgetState.pressed) ? 1 : 4),
        shadowColor:
            WidgetStatePropertyAll<Color>(Colors.black.withAlpha(
                scheme.brightness == Brightness.dark ? 96 : 44)),
      ),
    ),
    // Switch: every state painted explicitly. The old copyWith
    // only alpha-ed the base track colour and returned null
    // when the base had none — which is exactly the native
    // style (stock ThemeData, no _switchTheme), so native
    // switches stayed solid M3 while everything around them
    // went glass. Selected track = the style's own selected
    // colour as glass (iOS green, Harmony/Material/native
    // primary), unselected = the style's off colour or a
    // surface glass, thumb = white glass (Material keeps its
    // onPrimary/outline thumb colours, alpha-ed) with the
    // shared rim as the track outline.
    switchTheme: (base.switchTheme).copyWith(
      trackColor: WidgetStateProperty.resolveWith((states) {
        if (states.contains(WidgetState.disabled)) {
          return tint(scheme.surfaceContainerHighest, 0.4);
        }
        final bool selected = states.contains(WidgetState.selected);
        final Color? c = base.switchTheme.trackColor?.resolve(states);
        final Color face = (c == null || c.a == 0)
            ? (selected
                ? scheme.primary
                : scheme.surfaceContainerHighest)
            : c;
        return tint(face, selected ? selectedAlpha : chipAlpha);
      }),
      thumbColor: WidgetStateProperty.resolveWith((states) {
        if (states.contains(WidgetState.disabled)) {
          return scheme.onSurfaceVariant.withAlpha(140);
        }
        final Color? c = base.switchTheme.thumbColor?.resolve(states);
        // No base thumb (native): white glass, like iOS/Harmony.
        return (c ?? Colors.white).withAlpha(242);
      }),
      trackOutlineColor: WidgetStateProperty.resolveWith((states) =>
          states.contains(WidgetState.selected)
              ? side.color
              : Color.lerp(side.color, scheme.outline, 0.35)!
                  .withAlpha(200)),
      overlayColor:
          WidgetStatePropertyAll<Color>(tint(scheme.primary, 0.16)),
    ),
    // Checkbox: fill and check paired explicitly, same null-base
    // trap as the switch — native selected used to fall into
    // the pale surface tint while the check stayed the stock
    // light onPrimary/white, i.e. an invisible tick on a pale
    // plate in light themes. Selected fill is the style's
    // selected colour (iOS green / primary) at the selected alpha,
    // the check is the colour paired with that fill (the
    // style's own check colour, else onPrimary for primary);
    // unselected is a surface glass plate with a visible rim.
    checkboxTheme: (base.checkboxTheme).copyWith(
      fillColor: WidgetStateProperty.resolveWith((states) {
        if (states.contains(WidgetState.disabled)) {
          return tint(scheme.surfaceContainerHighest, 0.4);
        }
        if (!states.contains(WidgetState.selected)) {
          return tint(scheme.surfaceContainerHigh, chipAlpha);
        }
        final Color? c = base.checkboxTheme.fillColor?.resolve(states);
        final Color face =
            (c == null || c.a == 0) ? scheme.primary : c;
        return tint(face, selectedAlpha);
      }),
      checkColor: WidgetStateProperty.resolveWith((states) {
        final Color? c = base.checkboxTheme.checkColor?.resolve(states);
        if (c != null && c.a != 0) return c;
        return scheme.onPrimary;
      }),
      side: side,
    ),
    radioTheme: (base.radioTheme).copyWith(
      fillColor: WidgetStateProperty.resolveWith((states) =>
          states.contains(WidgetState.selected)
              ? scheme.primary
              : scheme.onSurfaceVariant),
    ),
    tooltipTheme: (base.tooltipTheme).copyWith(
      decoration: BoxDecoration(
        color: tint(scheme.inverseSurface, panelAlpha),
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: side.color, width: 1),
        boxShadow: <BoxShadow>[
          BoxShadow(
            color: Colors.black.withAlpha(48),
            offset: const Offset(0, 4),
            blurRadius: 14,
          ),
        ],
      ),
      textStyle: TextStyle(color: scheme.onInverseSurface, fontSize: 12),
    ),
    drawerTheme: (base.drawerTheme).copyWith(
      backgroundColor: tint(scheme.surfaceContainerLow, panelAlpha),
    ),
    scrollbarTheme: (base.scrollbarTheme).copyWith(
      thumbColor: WidgetStatePropertyAll<Color>(
        tint(scheme.onSurfaceVariant, 0.45),
      ),
      trackColor: WidgetStatePropertyAll<Color>(
        tint(scheme.surfaceContainerHighest, 0.35),
      ),
      radius: const Radius.circular(999),
    ),
  );
}

/// Per-style switch paint. Stock Material Switch geometry (52×32)
/// is already within a hair of the iOS 51×31 and HarmonyOS
/// switches, so the styles differ by color treatment: iOS green
/// track + plain white thumb, HarmonyOS accent track + white
/// thumb, M3 scheme colors with the check icon.
SwitchThemeData _switchTheme(UiStyle style, ColorScheme scheme) {
  final bool dark = scheme.brightness == Brightness.dark;
  Color track(Set<WidgetState> states) {
    if (states.contains(WidgetState.selected)) {
      return switch (style) {
        UiStyle.ios => const Color(0xFF34C759),
        _ => scheme.primary,
      };
    }
    return switch (style) {
      UiStyle.ios =>
        dark ? const Color(0xFF39393D) : const Color(0xFFE9E9EA),
      UiStyle.harmony =>
        dark ? const Color(0xFF3A3F47) : const Color(0xFFD8DCE2),
      _ => scheme.surfaceContainerHighest,
    };
  }

  Color thumb(Set<WidgetState> states) {
    if (style == UiStyle.material) {
      return states.contains(WidgetState.selected)
          ? scheme.onPrimary
          : scheme.outline;
    }
    return Colors.white;
  }

  return SwitchThemeData(
    thumbColor: WidgetStateProperty.resolveWith(thumb),
    trackColor: WidgetStateProperty.resolveWith(track),
    trackOutlineColor: WidgetStateProperty.resolveWith(
      (Set<WidgetState> states) => style == UiStyle.material &&
              !states.contains(WidgetState.selected)
          ? scheme.outline
          : Colors.transparent,
    ),
    thumbIcon: style == UiStyle.material
        ? WidgetStateProperty.resolveWith(
            (Set<WidgetState> states) =>
                states.contains(WidgetState.selected)
                    ? Icon(Icons.check, size: 16, color: scheme.primary)
                    : null,
          )
        : const WidgetStatePropertyAll<Icon?>(null),
    materialTapTargetSize: MaterialTapTargetSize.shrinkWrap,
  );
}

/// Per-style text-field treatment for fields that do not set their
/// own decoration: iOS/HarmonyOS filled rounded fields, M3 filled
/// field. Fields with an explicit border keep it.
InputDecorationTheme _inputTheme(UiStyle style, ColorScheme scheme) {
  final bool dark = scheme.brightness == Brightness.dark;
  final double radius = switch (style) {
    UiStyle.ios => 14,
    UiStyle.harmony => 16,
    _ => 4,
  };
  final Color fill = switch (style) {
    // iOS white-glass field over the soft page background.
    UiStyle.ios => dark
        ? const Color(0xFF1C1C1E).withAlpha(210)
        : Colors.white.withAlpha(178),
    UiStyle.harmony => scheme.surfaceContainerHighest.withAlpha(140),
    _ => scheme.surfaceContainerHighest,
  };
  final OutlineInputBorder border = OutlineInputBorder(
    borderRadius: BorderRadius.circular(radius),
    borderSide: BorderSide.none,
  );
  return InputDecorationTheme(
    filled: true,
    fillColor: fill,
    border: border,
    enabledBorder: border,
    focusedBorder: style == UiStyle.material
        ? OutlineInputBorder(
            borderRadius: BorderRadius.circular(radius),
            borderSide: BorderSide(color: scheme.primary, width: 2),
          )
        : border,
    hintStyle: TextStyle(color: scheme.onSurfaceVariant),
  );
}

/// Search-field decoration for the app-bar search inputs (B9 search
/// page, settings search): the historical borderless field under
/// 原生， a filled platform search field under the other styles
/// (iOS 10dp-radius gray field with a magnifier, HarmonyOS 16dp,
/// M3 full-pill surfaceContainerHigh).
InputDecoration uiStyleSearchDecoration(
  BuildContext context,
  UiStyle style, {
  required String hintText,
  String? counterText,
}) {
  if (style == UiStyle.current && uiGlassAlpha <= 0) {
    return InputDecoration(
      hintText: hintText,
      border: InputBorder.none,
      counterText: counterText,
    );
  }
  final ColorScheme scheme = Theme.of(context).colorScheme;
  final bool dark = scheme.brightness == Brightness.dark;
  final double radius = switch (style) {
    UiStyle.ios => 999,
    UiStyle.harmony => 16,
    UiStyle.material => uiGlassAlpha > 0 ? 999 : 24,
    _ => 999,
  };
  final Color fill = uiGlassAlpha > 0
      ? scheme.surfaceContainerHigh
          .withAlpha((GlassParams.alphaAt(GlassParams.rowFullAlpha, uiGlassT) * 255).round())
      : switch (style) {
    UiStyle.ios => dark
        ? const Color(0xFF1C1C1E).withAlpha(210)
        : Colors.white.withAlpha(196),
          UiStyle.harmony => scheme.surfaceContainerHighest.withAlpha(140),
          _ => scheme.surfaceContainerHigh,
        };
  return InputDecoration(
    hintText: hintText,
    counterText: counterText,
    filled: true,
    fillColor: fill,
    isDense: true,
    contentPadding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
    prefixIcon: Icon(
      Icons.search,
      size: 18,
      color: scheme.onSurfaceVariant,
    ),
    prefixIconConstraints: const BoxConstraints(minWidth: 36, minHeight: 32),
    border: OutlineInputBorder(
      borderRadius: BorderRadius.circular(radius),
      borderSide: uiGlassAlpha > 0
          ? BorderSide(
              color: scheme.brightness == Brightness.dark
                  ? Colors.white.withAlpha(80)
                  : Color.lerp(Colors.white, scheme.outlineVariant, 0.35)!
                      .withAlpha(190),
              width: 1,
            )
          : BorderSide.none,
    ),
    enabledBorder: OutlineInputBorder(
      borderRadius: BorderRadius.circular(radius),
      borderSide: uiGlassAlpha > 0
          ? BorderSide(
              color: scheme.brightness == Brightness.dark
                  ? Colors.white.withAlpha(80)
                  : Color.lerp(Colors.white, scheme.outlineVariant, 0.35)!
                      .withAlpha(190),
              width: 1,
            )
          : BorderSide.none,
    ),
    focusedBorder: OutlineInputBorder(
      borderRadius: BorderRadius.circular(radius),
      borderSide: BorderSide(color: scheme.primary, width: 1.5),
    ),
  );
}

/// ----------------------------------------------------------------
/// Icon language per style.
///
/// The shell's icons are Material glyphs; each platform style maps
/// them to its own icon language instead of painting the same glyph
/// four ways (the run-111 complaint: switching style changed only
/// margins, icons and switches looked identical):
/// - iOS: SF-Symbols-like line glyphs, filled when selected
///   (tab bar), white on the vivid rounded-square settings badge.
/// - HarmonyOS: filled glyphs on a gradient badge (line+fill,
///   rounded, dual-tone feel).
/// - Material 3: Material Symbols two-state — outlined unselected,
///   filled selected; settings icons sit in a secondaryContainer.
/// - 原生: the historical glyph, untouched.
///
/// [uiStyleIcon] resolves a base glyph (callers pass the outlined
/// form) through the filled/outlined pair tables below. Unknown
/// glyphs pass through unchanged.
IconData uiStyleIcon(IconData base, UiStyle style,
    {bool selected = false}) {
  return switch (style) {
    UiStyle.current => base,
    // SF Symbols: line normally, fill for the selected tab.
    UiStyle.ios => selected ? _filledIcon(base) : _outlinedIcon(base),
    // HarmonyOS icons are filled/dual-tone everywhere.
    UiStyle.harmony => _filledIcon(base),
    // Material Symbols: outlined unselected, filled selected;
    // settings badges pass selected: true (filled in container).
    UiStyle.material => selected ? _filledIcon(base) : _outlinedIcon(base),
  };
}


/// Bottom-bar tab glyphs in each system's own icon language,
/// chosen per tab against the reference system's tab bar rather
/// than reusing one glyph set with two states:
///
/// - iOS (SF Symbols): house / tv / film / bell / flask /
///   gearshape / magnifyingglass — line glyph unselected, the
///   filled SF form selected, like UITabBar.
/// - HarmonyOS: the same semantics as filled, rounded glyphs in
///   both states (selection is colour + bold label, no outline
///   form in the HarmonyOS dock).
/// - Material (Material Symbols): home / live_tv / movie /
///   subscriptions / science / settings / search — outlined
///   unselected, filled selected, the M3 navigation-bar pair.
/// - 原生: the historical glyphs, untouched (folder for the
///   lab/local-source tab, outlined even when selected).
///
/// The local-source tab only shows while the lab bottom-bar
/// switch is on and then reads 实验室, so the platform skins use
/// the flask/science glyph for it; 原生 keeps its folder.
IconData uiStyleTabIcon(String token, UiStyle style,
    {bool selected = false, bool currentFilled = false}) {
  if (style == UiStyle.current) {
    final IconData base = switch (token) {
      'live' => Icons.live_tv_outlined,
      'drama' => Icons.movie_outlined,
      'following' => Icons.subscriptions_outlined,
      'local_source' => Icons.folder_open_outlined,
      'setting' => Icons.settings_outlined,
      'search' => Icons.search,
      _ => Icons.home_outlined,
    };
    return currentFilled ? _filledIcon(base) : base;
  }
  final IconData base = switch (token) {
    'live' => style == UiStyle.material
        ? Icons.live_tv_outlined
        : Icons.tv_outlined,
    'drama' => Icons.movie_outlined,
    'following' => style == UiStyle.material
        ? Icons.subscriptions_outlined
        : Icons.notifications_outlined,
    'local_source' => Icons.science_outlined,
    'setting' => Icons.settings_outlined,
    'search' => Icons.search_outlined,
    _ => Icons.home_outlined,
  };
  return uiStyleIcon(base, style, selected: selected);
}

IconData _filledIcon(IconData icon) => _filledPairs[icon] ?? icon;
IconData _outlinedIcon(IconData icon) => _outlinedPairs[icon] ?? icon;

/// Outlined → filled pairs for every glyph the shell uses
/// (settings rows, bottom-bar tabs, config buttons).
final Map<IconData, IconData> _filledPairs = <IconData, IconData>{
  Icons.account_circle_outlined: Icons.account_circle,
  Icons.album_outlined: Icons.album,
  Icons.aspect_ratio_outlined: Icons.aspect_ratio,
  Icons.assessment_outlined: Icons.assessment,
  Icons.autorenew_outlined: Icons.autorenew,
  Icons.backup_outlined: Icons.backup,
  Icons.badge_outlined: Icons.badge,
  Icons.bar_chart_outlined: Icons.bar_chart,
  Icons.block_outlined: Icons.block,
  Icons.brightness_6_outlined: Icons.brightness_6,
  Icons.casino_outlined: Icons.casino,
  Icons.closed_caption_outlined: Icons.closed_caption,
  Icons.cloud_done_outlined: Icons.cloud_done,
  Icons.cloud_outlined: Icons.cloud,
  Icons.cloud_upload_outlined: Icons.cloud_upload,
  Icons.code_outlined: Icons.code,
  Icons.color_lens_outlined: Icons.color_lens,
  Icons.comment_outlined: Icons.comment,
  Icons.content_paste_outlined: Icons.content_paste,
  Icons.delete_outline: Icons.delete,
  Icons.delete_outlined: Icons.delete,
  Icons.description_outlined: Icons.description,
  Icons.developer_board_outlined: Icons.developer_board,
  Icons.dns_outlined: Icons.dns,
  Icons.download_outlined: Icons.download,
  Icons.edit_outlined: Icons.edit,
  Icons.extension_outlined: Icons.extension,
  Icons.file_upload_outlined: Icons.file_upload,
  Icons.flag_outlined: Icons.flag,
  Icons.folder_outlined: Icons.folder,
  Icons.folder_open_outlined: Icons.folder_open,
  Icons.fullscreen_outlined: Icons.fullscreen,
  Icons.grid_view_outlined: Icons.grid_view,
  Icons.headphones_outlined: Icons.headphones,
  Icons.health_and_safety_outlined: Icons.health_and_safety,
  Icons.history_outlined: Icons.history,
  Icons.home_outlined: Icons.home,
  Icons.info_outlined: Icons.info,
  Icons.label_outlined: Icons.label,
  Icons.lan_outlined: Icons.lan,
  Icons.language_outlined: Icons.language,
  Icons.layers_outlined: Icons.layers,
  Icons.list_outlined: Icons.list,
  Icons.live_tv_outlined: Icons.live_tv,
  Icons.memory_outlined: Icons.memory,
  Icons.menu_book_outlined: Icons.menu_book,
  Icons.movie_outlined: Icons.movie,
  Icons.music_note_outlined: Icons.music_note,
  Icons.navigation_outlined: Icons.navigation,
  Icons.notifications_outlined: Icons.notifications,
  Icons.ondemand_video_outlined: Icons.ondemand_video,
  Icons.palette_outlined: Icons.palette,
  Icons.person_outline: Icons.person,
  Icons.play_arrow_outlined: Icons.play_arrow,
  Icons.play_circle_outlined: Icons.play_circle,
  Icons.psychology_outlined: Icons.psychology,
  Icons.recommend_outlined: Icons.recommend,
  Icons.refresh_outlined: Icons.refresh,
  Icons.replay_outlined: Icons.replay,
  Icons.restore_outlined: Icons.restore,
  Icons.science_outlined: Icons.science,
  Icons.search_outlined: Icons.search,
  Icons.settings_outlined: Icons.settings,
  Icons.skip_next_outlined: Icons.skip_next,
  Icons.smart_button_outlined: Icons.smart_button,
  Icons.speed_outlined: Icons.speed,
  Icons.style_outlined: Icons.style,
  Icons.subscriptions_outlined: Icons.subscriptions,
  Icons.subtitles_outlined: Icons.subtitles,
  Icons.sync_outlined: Icons.sync,
  Icons.tablet_outlined: Icons.tablet,
  Icons.touch_app_outlined: Icons.touch_app,
  Icons.translate_outlined: Icons.translate,
  Icons.tune_outlined: Icons.tune,
  Icons.tv_outlined: Icons.tv,
  Icons.visibility_off_outlined: Icons.visibility_off,
  Icons.wallpaper_outlined: Icons.wallpaper,
};

/// Filled → outlined pairs (reverse of [_filledPairs] plus the
/// glyphs callers pass already filled).
final Map<IconData, IconData> _outlinedPairs = <IconData, IconData>{
  Icons.account_circle: Icons.account_circle_outlined,
  Icons.album: Icons.album_outlined,
  Icons.aspect_ratio: Icons.aspect_ratio_outlined,
  Icons.assessment: Icons.assessment_outlined,
  Icons.autorenew: Icons.autorenew_outlined,
  Icons.backup: Icons.backup_outlined,
  Icons.badge: Icons.badge_outlined,
  Icons.bar_chart: Icons.bar_chart_outlined,
  Icons.block: Icons.block_outlined,
  Icons.brightness_6: Icons.brightness_6_outlined,
  Icons.casino: Icons.casino_outlined,
  Icons.closed_caption: Icons.closed_caption_outlined,
  Icons.cloud_done: Icons.cloud_done_outlined,
  Icons.cloud: Icons.cloud_outlined,
  Icons.cloud_upload: Icons.cloud_upload_outlined,
  Icons.code: Icons.code_outlined,
  Icons.color_lens: Icons.color_lens_outlined,
  Icons.comment: Icons.comment_outlined,
  Icons.content_paste: Icons.content_paste_outlined,
  Icons.delete: Icons.delete_outlined,
  Icons.description: Icons.description_outlined,
  Icons.developer_board: Icons.developer_board_outlined,
  Icons.dns: Icons.dns_outlined,
  Icons.download: Icons.download_outlined,
  Icons.edit: Icons.edit_outlined,
  Icons.extension: Icons.extension_outlined,
  Icons.file_upload: Icons.file_upload_outlined,
  Icons.flag: Icons.flag_outlined,
  Icons.folder: Icons.folder_outlined,
  Icons.folder_open: Icons.folder_open_outlined,
  Icons.fullscreen: Icons.fullscreen_outlined,
  Icons.grid_view: Icons.grid_view_outlined,
  Icons.headphones: Icons.headphones_outlined,
  Icons.health_and_safety: Icons.health_and_safety_outlined,
  Icons.history: Icons.history_outlined,
  Icons.home: Icons.home_outlined,
  Icons.info: Icons.info_outlined,
  Icons.label: Icons.label_outlined,
  Icons.lan: Icons.lan_outlined,
  Icons.language: Icons.language_outlined,
  Icons.layers: Icons.layers_outlined,
  Icons.list: Icons.list_outlined,
  Icons.live_tv: Icons.live_tv_outlined,
  Icons.memory: Icons.memory_outlined,
  Icons.menu_book: Icons.menu_book_outlined,
  Icons.movie: Icons.movie_outlined,
  Icons.music_note: Icons.music_note_outlined,
  Icons.navigation: Icons.navigation_outlined,
  Icons.notifications: Icons.notifications_outlined,
  Icons.ondemand_video: Icons.ondemand_video_outlined,
  Icons.palette: Icons.palette_outlined,
  Icons.person: Icons.person_outline,
  Icons.play_arrow: Icons.play_arrow_outlined,
  Icons.play_circle: Icons.play_circle_outlined,
  Icons.psychology: Icons.psychology_outlined,
  Icons.recommend: Icons.recommend_outlined,
  Icons.refresh: Icons.refresh_outlined,
  Icons.replay: Icons.replay_outlined,
  Icons.restore: Icons.restore_outlined,
  Icons.science: Icons.science_outlined,
  Icons.search: Icons.search_outlined,
  Icons.settings: Icons.settings_outlined,
  Icons.skip_next: Icons.skip_next_outlined,
  Icons.smart_button: Icons.smart_button_outlined,
  Icons.speed: Icons.speed_outlined,
  Icons.style: Icons.style_outlined,
  Icons.subscriptions: Icons.subscriptions_outlined,
  Icons.subtitles: Icons.subtitles_outlined,
  Icons.sync: Icons.sync_outlined,
  Icons.tablet: Icons.tablet_outlined,
  Icons.touch_app: Icons.touch_app_outlined,
  Icons.translate: Icons.translate_outlined,
  Icons.tune: Icons.tune_outlined,
  Icons.tv: Icons.tv_outlined,
  Icons.visibility_off: Icons.visibility_off_outlined,
  Icons.wallpaper: Icons.wallpaper_outlined,
};

/// Fixed per-glyph badge color in the platform's own settings
/// palette, keyed by the outlined glyph. The colors copy the
/// systems' own Settings apps rather than the caller's ad-hoc
/// Material color (which was mostly purple and read the same in
/// every style):
/// - iOS Settings: Notifications red, Sounds/Music pink-red,
///   Focus/Screen Time purple, General gray gear, Accessibility
///   blue, Wallpaper teal-blue, iCloud blue, Messages green,
///   Notes/Books orange, Health red, Display blue.
/// - HarmonyOS Settings uses the same semantic hues, rendered as
///   a diagonal gradient squircle with a soft colored shadow.
/// Unknown glyphs keep the caller's [fallback].
Color _systemBadgeColor(IconData icon, Color fallback) {
  return switch (_outlinedIcon(icon)) {
    Icons.settings_outlined => const Color(0xFF8E8E93),
    Icons.tune_outlined => const Color(0xFF8E8E93),
    Icons.developer_board_outlined => const Color(0xFF8E8E93),
    Icons.tablet_outlined => const Color(0xFF8E8E93),
    Icons.search_outlined => const Color(0xFF8E8E93),
    Icons.notifications_outlined => const Color(0xFFFF3B30),
    Icons.health_and_safety_outlined => const Color(0xFFFF2D55),
    Icons.music_note_outlined => const Color(0xFFFF2D55),
    Icons.headphones_outlined => const Color(0xFFFF2D55),
    Icons.play_circle_outlined => const Color(0xFFFF2D55),
    Icons.play_arrow_outlined => const Color(0xFFFF2D55),
    Icons.skip_next_outlined => const Color(0xFFFF2D55),
    Icons.live_tv_outlined => const Color(0xFFFF3B30),
    Icons.subscriptions_outlined => const Color(0xFFFF3B30),
    Icons.delete_outlined => const Color(0xFFFF3B30),
    Icons.block_outlined => const Color(0xFFFF3B30),
    Icons.visibility_off_outlined => const Color(0xFF636366),
    Icons.movie_outlined => const Color(0xFFAF52DE),
    Icons.psychology_outlined => const Color(0xFFAF52DE),
    Icons.science_outlined => const Color(0xFFAF52DE),
    Icons.casino_outlined => const Color(0xFFAF52DE),
    Icons.palette_outlined => const Color(0xFFAF52DE),
    Icons.recommend_outlined => const Color(0xFFFF2D92),
    Icons.album_outlined => const Color(0xFFFF2D92),
    Icons.extension_outlined => const Color(0xFF5856D6),
    Icons.code_outlined => const Color(0xFF5856D6),
    Icons.translate_outlined => const Color(0xFF5856D6),
    Icons.tv_outlined => const Color(0xFF5856D6),
    Icons.aspect_ratio_outlined => const Color(0xFF5856D6),
    Icons.fullscreen_outlined => const Color(0xFF5856D6),
    Icons.grid_view_outlined => const Color(0xFF5856D6),
    Icons.cloud_outlined => const Color(0xFF007AFF),
    Icons.cloud_upload_outlined => const Color(0xFF007AFF),
    Icons.cloud_done_outlined => const Color(0xFF007AFF),
    Icons.backup_outlined => const Color(0xFF007AFF),
    Icons.sync_outlined => const Color(0xFF007AFF),
    Icons.file_upload_outlined => const Color(0xFF007AFF),
    Icons.dns_outlined => const Color(0xFF007AFF),
    Icons.lan_outlined => const Color(0xFF007AFF),
    Icons.navigation_outlined => const Color(0xFF007AFF),
    Icons.touch_app_outlined => const Color(0xFF007AFF),
    Icons.info_outlined => const Color(0xFF007AFF),
    Icons.brightness_6_outlined => const Color(0xFF007AFF),
    Icons.assessment_outlined => const Color(0xFF007AFF),
    Icons.bar_chart_outlined => const Color(0xFF007AFF),
    Icons.list_outlined => const Color(0xFF007AFF),
    Icons.subtitles_outlined => const Color(0xFF007AFF),
    Icons.closed_caption_outlined => const Color(0xFF007AFF),
    Icons.language_outlined => const Color(0xFF32ADE6),
    Icons.wallpaper_outlined => const Color(0xFF32ADE6),
    Icons.folder_outlined => const Color(0xFF32ADE6),
    Icons.folder_open_outlined => const Color(0xFF32ADE6),
    Icons.memory_outlined => const Color(0xFF30B0C7),
    Icons.color_lens_outlined => const Color(0xFF30B0C7),
    Icons.style_outlined => const Color(0xFF30B0C7),
    Icons.layers_outlined => const Color(0xFF30B0C7),
    Icons.person_outline => const Color(0xFF5856D6),
    Icons.account_circle_outlined => const Color(0xFF8E8E93),
    Icons.badge_outlined => const Color(0xFFFF9500),
    Icons.comment_outlined => const Color(0xFF34C759),
    Icons.download_outlined => const Color(0xFF34C759),
    Icons.smart_button_outlined => const Color(0xFF34C759),
    Icons.edit_outlined => const Color(0xFFFF9500),
    Icons.menu_book_outlined => const Color(0xFFFF9500),
    Icons.description_outlined => const Color(0xFFFF9500),
    Icons.content_paste_outlined => const Color(0xFFFF9500),
    Icons.label_outlined => const Color(0xFFFF9500),
    Icons.flag_outlined => const Color(0xFFFF9500),
    Icons.history_outlined => const Color(0xFFFF9500),
    Icons.restore_outlined => const Color(0xFFFF9500),
    Icons.replay_outlined => const Color(0xFFFF9500),
    Icons.autorenew_outlined => const Color(0xFFFF9500),
    Icons.refresh_outlined => const Color(0xFFFF9500),
    Icons.speed_outlined => const Color(0xFFFF9500),
    Icons.home_outlined => const Color(0xFF007AFF),
    Icons.ondemand_video_outlined => const Color(0xFFFF2D55),
    Icons.toggle_on => const Color(0xFF34C759),
    Icons.format_list_numbered => const Color(0xFFFF9500),
    _ => fallback,
  };
}

/// The settings-row leading icon badge, shared by SettingsRow and
/// the settings-home rows so every settings surface speaks the
/// same icon language, copied from each system's own Settings
/// app:
/// - 原生: historical 48dp colored circle, white glyph, untouched.
/// - iOS: 36dp round badge in the item's fixed vivid color
///   (see [_systemBadgeColor]) with a top-light gradient, a
///   fine bright edge, a soft shadow in the badge's own hue
///   and a solid white SF-style symbol (reference app's
///   colourful round icons). Same colors in light and dark.
/// - HarmonyOS: 44dp gradient squircle (light top-left to deep
///   bottom-right in the item's hue) with a soft colored shadow
///   and a white filled glyph, like HarmonyOS Settings.
/// - Material 3: 40dp secondaryContainer circle, filled glyph in
///   onSecondaryContainer (Pixel/M3 tonal container).
class UiStyleIconBadge extends StatelessWidget {
  const UiStyleIconBadge({
    super.key,
    required this.icon,
    required this.iconBackground,
    required this.style,
  });

  final IconData icon;
  final Color iconBackground;
  final UiStyle style;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final UiStyleTokens t = style.tokens;
    if (style == UiStyle.current) {
      return Container(
        width: t.iconBadgeSize,
        height: t.iconBadgeSize,
        decoration: BoxDecoration(
          color: iconBackground,
          borderRadius: BorderRadius.circular(t.iconBadgeRadius),
        ),
        child: Icon(icon, color: Colors.white, size: t.iconSize),
      );
    }
    final Color base = _systemBadgeColor(icon, iconBackground);
    final Color glyphColor = style == UiStyle.material
        ? scheme.onSecondaryContainer
        : Colors.white;
    return Container(
      width: t.iconBadgeSize,
      height: t.iconBadgeSize,
      decoration: BoxDecoration(
        color: style == UiStyle.material ? scheme.secondaryContainer : null,
        gradient: switch (style) {
          // iOS round badge: vivid colour lit from the top,
          // like a glossy glass disc.
          UiStyle.ios => LinearGradient(
              begin: Alignment.topCenter,
              end: Alignment.bottomCenter,
              colors: <Color>[
                Color.lerp(base, Colors.white, 0.30)!,
                base,
                Color.lerp(base, Colors.black, 0.10)!,
              ],
              stops: const <double>[0, 0.55, 1],
            ),
          // HarmonyOS Settings badge: diagonal gradient in the
          // item's hue, light corner to deep corner.
          UiStyle.harmony => LinearGradient(
              begin: Alignment.topLeft,
              end: Alignment.bottomRight,
              colors: <Color>[
                Color.lerp(base, Colors.white, 0.38)!,
                base,
                Color.lerp(base, Colors.black, 0.14)!,
              ],
              stops: const <double>[0, 0.55, 1],
            ),
          _ => null,
        },
        borderRadius: BorderRadius.circular(t.iconBadgeRadius),
        // Fine bright edge on the iOS disc (the shared glass
        // rim, badge-sized); other styles keep no border.
        border: style == UiStyle.ios
            ? Border.all(color: Colors.white.withAlpha(110), width: 1)
            : null,
        boxShadow: switch (style) {
          UiStyle.harmony => <BoxShadow>[
              BoxShadow(
                color: base.withAlpha(89),
                blurRadius: 10,
                offset: const Offset(0, 4),
              ),
            ],
          // Soft shadow in the badge's own hue, so the disc
          // floats on the white glass card.
          UiStyle.ios => <BoxShadow>[
              BoxShadow(
                color: base.withAlpha(72),
                blurRadius: 8,
                offset: const Offset(0, 3),
              ),
            ],
          _ => null,
        },
      ),
      child: Icon(
        // Solid white symbol in the iOS/HarmonyOS badge and the
        // filled Material Symbol in the tonal container.
        uiStyleIcon(icon, style, selected: true),
        color: glyphColor,
        size: t.iconSize,
      ),
    );
  }
}

/// A switch painted in the current style's own geometry, for the
/// places that draw their own toggle instead of using the stock
/// Switch (whose paint already follows [_switchTheme]):
/// - iOS: 51×31, green track, 27dp white thumb with soft shadow.
/// - HarmonyOS: 54×32, accent track, 26dp white thumb.
/// - Material 3: 52×32 scheme track with outline when off, check
///   icon inside the thumb when on.
/// - 原生: the stock Material Switch, untouched.
class UiStyleSwitch extends StatefulWidget {
  const UiStyleSwitch({
    super.key,
    required this.value,
    required this.onChanged,
  });

  final bool value;
  final ValueChanged<bool>? onChanged;

  @override
  State<UiStyleSwitch> createState() => _UiStyleSwitchState();
}

class _UiStyleSwitchState extends State<UiStyleSwitch> {
  bool _pressed = false;
  Offset? _downPosition;

  void _setPressed(bool value) {
    if (_pressed == value || !mounted) return;
    setState(() => _pressed = value);
  }

  @override
  Widget build(BuildContext context) {
    final bool value = widget.value;
    final ValueChanged<bool>? onChanged = widget.onChanged;
    final Widget control = ValueListenableBuilder<UiStyle>(
      valueListenable: uiStyle,
      builder: (BuildContext context, UiStyle style, Widget? _) {
        if (style == UiStyle.current) {
          return Switch(value: value, onChanged: onChanged);
        }
        final ColorScheme scheme = Theme.of(context).colorScheme;
        final bool dark = scheme.brightness == Brightness.dark;
        final (double width, double height, double thumb) =
            switch (style) {
          UiStyle.ios => (51.0, 31.0, 27.0),
          UiStyle.harmony => (54.0, 32.0, 26.0),
          _ => (52.0, 32.0, 24.0),
        };
        Color track = value
            ? switch (style) {
                UiStyle.ios => const Color(0xFF34C759),
                _ => scheme.primary,
              }
            : switch (style) {
                UiStyle.ios =>
                  dark ? const Color(0xFF39393D) : const Color(0xFFE9E9EA),
                UiStyle.harmony =>
                  dark ? const Color(0xFF3A3F47) : const Color(0xFFD8DCE2),
                _ => scheme.surfaceContainerHighest,
              };
        if (uiGlassAlpha > 0) {
          // Glass track: same style colour, translucent, with
          // the highlight frame; thumb keeps its shadow.
          track = track.withValues(
              alpha: GlassParams.alphaAt(
                  value
                      ? GlassParams.selectedFullAlpha
                      : GlassParams.chipFullAlpha,
                  uiGlassT));
        }
        final Color thumbBase = style == UiStyle.material
            ? (value ? scheme.onPrimary : scheme.outline)
            : Colors.white;
        // Glass on: white-glass thumb (alpha-ed, rim below) to
        // match the stock Switch theme; off: solid, unchanged.
        final Color thumbColor =
            uiGlassAlpha > 0 ? thumbBase.withAlpha(242) : thumbBase;
        final double thumbSize =
            style == UiStyle.material && !value ? 16 : thumb;
        return Semantics(
          toggled: value,
          enabled: onChanged != null,
          onTap: onChanged == null ? null : () => onChanged(!value),
          child: GestureDetector(
          onTap: onChanged == null ? null : () => onChanged(!value),
          child: AnimatedContainer(
            duration: const Duration(milliseconds: 180),
            curve: Curves.easeOut,
            width: width,
            height: height,
            decoration: BoxDecoration(
              color: track,
              borderRadius: BorderRadius.circular(height / 2),
              border: style == UiStyle.material && !value
                  ? Border.all(color: scheme.outline, width: 2)
                  : uiGlassAlpha > 0
                      ? Border.all(
                          color: dark
                              ? Colors.white.withAlpha(80)
                              : Color.lerp(
                                      Colors.white,
                                      scheme.outlineVariant,
                                      0.45)!
                                  .withAlpha(190),
                          width: 1,
                        )
                      : null,
              boxShadow: uiGlassAlpha > 0
                  ? <BoxShadow>[
                      BoxShadow(
                        color: Colors.black.withAlpha(dark ? 60 : 26),
                        offset: const Offset(0, 2),
                        blurRadius: 8,
                      ),
                    ]
                  : const <BoxShadow>[],
            ),
            child: AnimatedAlign(
              duration: const Duration(milliseconds: 260),
              curve: Curves.easeOutBack,
              alignment:
                  value ? Alignment.centerRight : Alignment.centerLeft,
              child: Container(
                width: thumbSize,
                height: thumbSize,
                margin: EdgeInsets.symmetric(
                  horizontal: (height - thumb) / 2,
                ),
                decoration: BoxDecoration(
                  color: thumbColor,
                  shape: BoxShape.circle,
                  border: uiGlassAlpha > 0
                      ? Border.all(
                          color: dark
                              ? Colors.white.withAlpha(80)
                              : Color.lerp(
                                      Colors.white,
                                      scheme.outlineVariant,
                                      0.45)!
                                  .withAlpha(190),
                          width: 1,
                        )
                      : null,
                  boxShadow: style == UiStyle.material
                      ? const <BoxShadow>[]
                      : <BoxShadow>[
                          BoxShadow(
                            color: Colors.black.withAlpha(46),
                            blurRadius: 4,
                            offset: const Offset(0, 2),
                          ),
                        ],
                ),
                child: style == UiStyle.material && value
                    ? Icon(Icons.check, size: 16, color: scheme.primary)
                    : null,
              ),
            ),
          ),
          ),
        );
      },
    );
    if (onChanged == null) return control;
    // Press feedback like the other custom button families
    // (PressScale in ui_glass.dart, which this file cannot import
    // without a cycle): a Listener only observes, so the switch's
    // own tap — and a parent row's tap/long-press — keep working;
    // a drag past the slop (scroll) cancels the pressed state.
    // Inside a settings row this composes with the row's own
    // 0.985 press scale; standalone switches (lab module cards,
    // local-source dialog row) get feedback they lacked entirely.
    return Listener(
      behavior: HitTestBehavior.translucent,
      onPointerDown: (PointerDownEvent event) {
        _downPosition = event.position;
        _setPressed(true);
      },
      onPointerMove: (PointerMoveEvent event) {
        final Offset? down = _downPosition;
        if (down != null && (event.position - down).distance > 12) {
          _setPressed(false);
        }
      },
      onPointerUp: (_) {
        _downPosition = null;
        _setPressed(false);
      },
      onPointerCancel: (_) {
        _downPosition = null;
        _setPressed(false);
      },
      child: AnimatedScale(
        scale: _pressed ? 0.92 : 1.0,
        duration: Duration(milliseconds: _pressed ? 90 : 260),
        curve: _pressed ? Curves.easeOut : Curves.elasticOut,
        child: control,
      ),
    );
  }
}
