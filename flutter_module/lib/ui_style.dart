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
/// system existed, so picking 当前 (or never picking) changes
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
enum UiStyle {
  current('current', '当前', '现在的样子，不做任何改变'),
  ios('ios', 'iOS', '分组列表、毛玻璃顶栏底栏、细分隔线'),
  harmony('harmony', '鸿蒙', '大圆角卡片、悬浮底栏、整体圆润'),
  material('material', '安卓原生', 'Material 3 组件规范，取色跟随主题');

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
        // iOS grouped list: 10dp card radius, compact 52dp rows,
        // 29dp rounded-square icon badges, 17pt title/value, small
        // gray chevron; alerts are 14dp-radius.
        UiStyle.ios => const UiStyleTokens(
            rowRadius: 0,
            rowMinHeight: 54,
            rowTopMargin: 0,
            rowPaddingH: 16,
            rowPaddingV: 10,
            iconBadgeSize: 29,
            iconBadgeRadius: 7,
            iconSize: 17,
            titleSize: 17,
            valueSize: 17,
            chevronSize: 14,
            dialogRadius: 14,
            cardRadius: 10,
            buttonRadius: 10,
            chipRadius: 8,
            sheetRadius: 12,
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
            iconSize: 22,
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
            rowMinHeight: 64,
            rowTopMargin: 6,
            rowPaddingH: 16,
            rowPaddingV: 12,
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
    // Keep 当前 when the host cannot answer.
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

/// Builds the MaterialApp theme for [style] over the host [scheme].
///
/// [UiStyle.current] returns exactly the historical theme (scheme
/// only) so the default look cannot drift. The other styles layer
/// component themes on the same scheme — the palette is always the
/// theme's, only shapes, sizes and treatments change.
ThemeData uiStyleTheme(UiStyle style, ColorScheme scheme) {
  if (style == UiStyle.current) {
    return ThemeData(colorScheme: scheme);
  }
  final UiStyleTokens t = style.tokens;
  final bool dark = scheme.brightness == Brightness.dark;
  final RoundedRectangleBorder buttonShape = RoundedRectangleBorder(
    borderRadius: BorderRadius.circular(t.buttonRadius),
  );
  return ThemeData(
    colorScheme: scheme,
    // iOS grouped background / Harmony soft background, blended
    // toward the theme surface so a colored theme still reads as
    // itself; M3 keeps the scheme surface.
    scaffoldBackgroundColor: switch (style) {
      UiStyle.ios => Color.lerp(
          scheme.surface,
          dark ? const Color(0xFF000000) : const Color(0xFFF2F2F7),
          0.92,
        ),
      UiStyle.harmony => Color.lerp(
          scheme.surface,
          dark ? const Color(0xFF16181D) : const Color(0xFFF1F3F5),
          0.88,
        ),
      _ => scheme.surfaceContainerLowest,
    },
    appBarTheme: switch (style) {
      // iOS nav bar: centered 17pt semibold title; the frosted
      // background comes from the pages' GlassSurface flexible
      // space (ui_glass.dart blurs it under this style even with
      // the global glass switch off). Pages without one get the
      // grouped background, solid.
      UiStyle.ios => AppBarTheme(
          centerTitle: true,
          backgroundColor: Color.lerp(
            scheme.surface,
            dark ? const Color(0xFF000000) : const Color(0xFFF2F2F7),
            0.92,
          ),
          foregroundColor: scheme.onSurface,
          elevation: 0,
          scrolledUnderElevation: 0,
          titleTextStyle: TextStyle(
            color: scheme.onSurface,
            fontSize: 17,
            fontWeight: FontWeight.w600,
          ),
        ),
      // HarmonyOS top bar: left-aligned 20pt semibold.
      UiStyle.harmony => AppBarTheme(
          centerTitle: false,
          backgroundColor: Color.lerp(
            scheme.surface,
            dark ? const Color(0xFF16181D) : const Color(0xFFF1F3F5),
            0.88,
          ),
          foregroundColor: scheme.onSurface,
          elevation: 0,
          scrolledUnderElevation: 0,
          titleTextStyle: TextStyle(
            color: scheme.onSurface,
            fontSize: 22,
            fontWeight: FontWeight.w700,
          ),
        ),
      // M3 top app bar: surface, titleLarge, no tint shadow.
      _ => AppBarTheme(
          centerTitle: false,
          backgroundColor: scheme.surface,
          foregroundColor: scheme.onSurface,
          elevation: 0,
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
      elevation: 0,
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
    switchTheme: _switchTheme(style, scheme),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(shape: buttonShape),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(shape: buttonShape),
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
    UiStyle.ios => 10,
    UiStyle.harmony => 16,
    _ => 4,
  };
  final Color fill = switch (style) {
    UiStyle.ios => dark
        ? const Color(0xFF1C1C1E)
        : const Color(0xFFE3E3E8).withAlpha(160),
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
/// 当前， a filled platform search field under the other styles
/// (iOS 10dp-radius gray field with a magnifier, HarmonyOS 16dp,
/// M3 full-pill surfaceContainerHigh).
InputDecoration uiStyleSearchDecoration(
  BuildContext context,
  UiStyle style, {
  required String hintText,
  String? counterText,
}) {
  if (style == UiStyle.current) {
    return InputDecoration(
      hintText: hintText,
      border: InputBorder.none,
      counterText: counterText,
    );
  }
  final ColorScheme scheme = Theme.of(context).colorScheme;
  final bool dark = scheme.brightness == Brightness.dark;
  final double radius = switch (style) {
    UiStyle.ios => 10,
    UiStyle.harmony => 16,
    _ => 24,
  };
  final Color fill = switch (style) {
    UiStyle.ios => dark
        ? const Color(0xFF1C1C1E)
        : const Color(0xFFE3E3E8).withAlpha(160),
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
      borderSide: BorderSide.none,
    ),
  );
}
