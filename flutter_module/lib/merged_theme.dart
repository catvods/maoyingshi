import 'dart:convert' show JsonEncoder, jsonDecode, jsonEncode;

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import 'bottom_nav_style.dart';
import 'global_theme.dart';
import 'home_theme.dart';
import 'poster_shape.dart';
import 'theme_state_sync.dart';
import 'ui_glass.dart';

/// The merged theme library: one theme = a home structure (an RFW
/// layout from home_theme.dart) bound to a whole-app palette (a
/// ThemeProfile package from global_theme.dart), the way LeeCat's
/// library holds one object carrying both. Applying a merged theme
/// writes both sides in one host call (applyMergedTheme in
/// C1ScreenActivity): the home_theme_id preference and the saved
/// profile. The Dart side then refreshes the homeThemeId notifier —
/// the B11 home rebuilds on it — and the shared uiConfig, so every
/// screen repaints; nothing needs a manual refresh or a restart.
///
/// The selection id space: a catalog structure id ('design-night'),
/// 'default' for the stock pairing, 'palette:<global id>' for a
/// palette-only entry (structure untouched), or a user merged
/// record id ('user-...'). Before any merged apply, the id is '' —
/// the pre-merge state, where structure and palette were picked
/// independently; the library header then shows the two apart.
///
/// Palettes are LeeCat-meta-shaped: 主色 (accent), 背景色
/// (background), 渐变色 (gradient), 面板色 (surface). The Lee
/// structures carry their exact exported meta values; the PeekPro
/// structures' palettes are derived from their catalog colours; the
/// global packages' palettes are equivalents in their documented
/// directions (their slot values are seed-generated, so a four
/// colour summary is necessarily a summary).
class MergedPalette {
  const MergedPalette({
    required this.accent,
    required this.background,
    required this.gradient,
    required this.surface,
  });

  final String accent;
  final String background;
  final String gradient;
  final String surface;

  Map<String, String> toMap() => <String, String>{
        'accent': accent,
        'background': background,
        'gradient': gradient,
        'surface': surface,
      };

  List<Color> get colors => <Color>[
        mergedHexColor(background) ?? const Color(0xFF455A64),
        mergedHexColor(gradient) ?? const Color(0xFF607D8B),
        mergedHexColor(accent) ?? const Color(0xFF90A4AE),
      ];

  bool get dark =>
      (mergedHexColor(background)?.computeLuminance() ?? 0) < 0.18;
}

Color? mergedHexColor(String hex) {
  String h = hex.replaceAll('#', '');
  if (h.length == 6) h = 'FF$h';
  if (h.length != 8) return null;
  final int? v = int.tryParse(h, radix: 16);
  return v == null ? null : Color(v);
}

String mergedColorHex(Color color) {
  final int v = (color.r * 255).round() << 16 |
      (color.g * 255).round() << 8 |
      (color.b * 255).round();
  return '#${v.toRadixString(16).padLeft(6, '0')}';
}

/// The exact palettes of the Lee structures, from their exported
/// leecat-theme meta headers (accent / backgroundColors / surfaceColor).
const Map<String, MergedPalette> _leePalettes = <String, MergedPalette>{
  'design-night': MergedPalette(
      accent: '#c3d7b5', background: '#141917', gradient: '#26342b', surface: '#222a25'),
  'design-ticket': MergedPalette(
      accent: '#ffb78d', background: '#281b25', gradient: '#4a2f38', surface: '#3b2935'),
  'refractive-glass': MergedPalette(
      accent: '#91bfff', background: '#18263c', gradient: '#394667', surface: '#243650'),
  'design-aurora': MergedPalette(
      accent: '#7cf5e4', background: '#12172e', gradient: '#34376a', surface: '#202943'),
  'design-polar': MergedPalette(
      accent: '#82d8ff', background: '#112637', gradient: '#224653', surface: '#1e394a'),
  'design-rose': MergedPalette(
      accent: '#935464', background: '#f8e7e5', gradient: '#e8cbd4', surface: '#fff6f3'),
  // rose-glass and liquid-glass carry no surfaceColor in their meta;
  // theirs is derived from the background pair, like the host does.
  'rose-glass': MergedPalette(
      accent: '#9c5b63', background: '#ffe8e3', gradient: '#f3d9d5', surface: '#fdf0ec'),
  'design-album': MergedPalette(
      accent: '#276e68', background: '#e6f0ee', gradient: '#c3ddda', surface: '#f9fcf9'),
  'liquid-glass': MergedPalette(
      accent: '#bdcaff', background: '#1c1e2a', gradient: '#303548', surface: '#262a3d'),
  'design-radar': MergedPalette(
      accent: '#89f6cb', background: '#102d2b', gradient: '#1c4b43', surface: '#1a3b36'),
  'design-paper': MergedPalette(
      accent: '#705666', background: '#eee4cf', gradient: '#d7c3bd', surface: '#faf5e7'),
  'design-newspaper': MergedPalette(
      accent: '#9e2b25', background: '#f5efe0', gradient: '#e6dcc3', surface: '#fdfaf3'),
  'design-vinyl': MergedPalette(
      accent: '#ffbd70', background: '#302019', gradient: '#593829', surface: '#443024'),
  'design-matrix': MergedPalette(
      accent: '#c9a0ff', background: '#211831', gradient: '#36254b', surface: '#30223f'),
  'design-noir': MergedPalette(
      accent: '#e8c680', background: '#18130e', gradient: '#322617', surface: '#292117'),
  // Morandi eight + arch (2026-11-27 adaptivity round): colours are
  // the pool table records verbatim. Morandi pages are flat (one
  // background int per style), so gradient/surface are the
  // background itself; the arch theme keeps its own two-colour
  // background pair + surface from its Rkb meta.
  'morandi-ash': MergedPalette(
      accent: '#cd7461', background: '#a19ca2', gradient: '#a19ca2', surface: '#a19ca2'),
  'morandi-rose': MergedPalette(
      accent: '#6d536a', background: '#ebd9af', gradient: '#ebd9af', surface: '#ebd9af'),
  'morandi-mist': MergedPalette(
      accent: '#86bbba', background: '#bcceda', gradient: '#bcceda', surface: '#bcceda'),
  'morandi-wax': MergedPalette(
      accent: '#d3a5aa', background: '#cfb7bd', gradient: '#cfb7bd', surface: '#cfb7bd'),
  'morandi-ochre': MergedPalette(
      accent: '#d0bc2c', background: '#aab0bd', gradient: '#aab0bd', surface: '#aab0bd'),
  'morandi-violet': MergedPalette(
      accent: '#bb939d', background: '#7180a6', gradient: '#7180a6', surface: '#7180a6'),
  'morandi-album': MergedPalette(
      accent: '#f5bac9', background: '#7595a3', gradient: '#7595a3', surface: '#7595a3'),
  'morandi-arch': MergedPalette(
      accent: '#afc5d2', background: '#cfa7bd', gradient: '#cfa7bd', surface: '#cfa7bd'),
  'design-arch': MergedPalette(
      accent: '#cbb9ff', background: '#221d36', gradient: '#403357', surface: '#342d49'),
  // Six new merged pairings (2026-11-27): the four-colour seeds
  // are the v1 inputs of the six new global themes, verbatim
  // (lowercase hex, same order accent/background/gradient/surface).
  'design-moon': MergedPalette(
      accent: '#5b8c6b', background: '#e8efe6', gradient: '#b9cdb4', surface: '#f4f7f2'),
  'design-sunset': MergedPalette(
      accent: '#ff9e4f', background: '#2a1608', gradient: '#7a3e12', surface: '#3a2110'),
  'design-obsidian': MergedPalette(
      accent: '#d4af37', background: '#121212', gradient: '#2a2a1e', surface: '#1e1e1a'),
  'design-petal': MergedPalette(
      accent: '#e88aa0', background: '#fdf0f2', gradient: '#f5c6d0', surface: '#fff8fa'),
  'design-starfield': MergedPalette(
      accent: '#e86aa8', background: '#22101c', gradient: '#5e2347', surface: '#2e1626'),
  'design-wheat': MergedPalette(
      accent: '#c99a2e', background: '#faf3df', gradient: '#e8d5a0', surface: '#fffbef'),
};

/// Palettes for the PeekPro structures, derived from each catalog
/// entry's own colours (accent = its bar accent, background = its
/// base colour, gradient/surface picked from the same family).
const Map<String, MergedPalette> _peekPalettes = <String, MergedPalette>{
  'aurora_prism': MergedPalette(
      accent: '#35E7FF', background: '#07101C', gradient: '#8E5CFF', surface: '#0D1B3E'),
  'bubble': MergedPalette(
      accent: '#FF7FB5', background: '#FFD3E0', gradient: '#B5E7FF', surface: '#FFF2F6'),
  'cloud_archive': MergedPalette(
      accent: '#C9A86A', background: '#10131A', gradient: '#3D3428', surface: '#1A1E28'),
  'crimson_cinema': MergedPalette(
      accent: '#E53935', background: '#1A0505', gradient: '#4A0E0E', surface: '#260808'),
  'editorial': MergedPalette(
      accent: '#B03A2E', background: '#F5F0E8', gradient: '#E8DFCE', surface: '#FDFBF7'),
  'horizontal_gallery': MergedPalette(
      accent: '#90A4AE', background: '#263238', gradient: '#37474F', surface: '#303E46'),
  'immersive_palette': MergedPalette(
      accent: '#7C4DFF', background: '#0B0B10', gradient: '#4527A0', surface: '#17171F'),
  'ink_minimal': MergedPalette(
      accent: '#111111', background: '#FFFFFF', gradient: '#E8E8E8', surface: '#F7F7F7'),
  'midnight_rank': MergedPalette(
      accent: '#FFB300', background: '#0B1026', gradient: '#232052', surface: '#12122B'),
  'pixel_arcade': MergedPalette(
      accent: '#FFE44D', background: '#141428', gradient: '#2979FF', surface: '#1D1D33'),
  'snow_glass': MergedPalette(
      accent: '#3D7EA6', background: '#EAF3F7', gradient: '#BFE0F2', surface: '#F7FBFD'),
  'sunlit_gallery': MergedPalette(
      accent: '#EF6C00', background: '#FFF3E0', gradient: '#FFD54F', surface: '#FFFAF2'),
  'terminal': MergedPalette(
      accent: '#33FF99', background: '#031007', gradient: '#0A2E14', surface: '#061A0C'),
  'vhs': MergedPalette(
      accent: '#FF7043', background: '#2D1B4E', gradient: '#4A2A6E', surface: '#3A2560'),
};

/// Four-colour summaries of the global packages, for the merged
/// catalog cards and the editor's palette dropdown. Equivalents in
/// each package's documented direction (see GlobalThemes).
const Map<String, MergedPalette> globalPalettes = <String, MergedPalette>{
  '': MergedPalette(
      accent: '#0B57D0', background: '#FFFFFF', gradient: '#D3E3FD', surface: '#F0F4F9'),
  'light-warm': MergedPalette(
      accent: '#A65D13', background: '#FBF5EA', gradient: '#EAD9BE', surface: '#FFFDF8'),
  'dark': MergedPalette(
      accent: '#8A939C', background: '#17191C', gradient: '#2A2E33', surface: '#1F2226'),
  'bright': MergedPalette(
      accent: '#1565C0', background: '#F6F9FC', gradient: '#D3E3FD', surface: '#FFFFFF'),
  'warm-cinema': MergedPalette(
      accent: '#8A5A2B', background: '#F5F0E6', gradient: '#E4D3AC', surface: '#FBF7EE'),
  'ocean': MergedPalette(
      accent: '#1565C0', background: '#EFF6FA', gradient: '#C8E6E0', surface: '#FFFFFF'),
  'forest': MergedPalette(
      accent: '#386A20', background: '#F1F7EC', gradient: '#D3E4C0', surface: '#FBFEF8'),
  'rose': MergedPalette(
      accent: '#AE315B', background: '#FBF0F4', gradient: '#EBC7D6', surface: '#FFFBFC'),
  'wallpaper': MergedPalette(
      accent: '#6750A4', background: '#F4F0FA', gradient: '#D8CDF0', surface: '#FFFFFF'),
};

/// The palette a home catalog entry pairs with in the merged
/// library; null for the default entry (it pairs with the default
/// global package instead) and for entries without palette data.
MergedPalette? paletteForHomeEntry(HomeThemeEntry entry) {
  final MergedPalette? known =
      _leePalettes[entry.id] ?? _peekPalettes[entry.id];
  if (known != null) return known;
  if (isUserThemeId(entry.id) && entry.barAccent != null &&
      entry.colors.length >= 2) {
    // An imported source theme with a leecat meta header: its
    // palette is the meta's accent + background pair; the surface
    // is derived from the pair like the host derives it.
    final Color surface =
        Color.lerp(entry.colors[0], entry.colors[1], 0.3) ?? entry.colors[0];
    return MergedPalette(
      accent: mergedColorHex(entry.barAccent!),
      background: mergedColorHex(entry.colors[0]),
      gradient: mergedColorHex(entry.colors[1]),
      surface: mergedColorHex(surface),
    );
  }
  return null;
}

/// Component-parameter defaults the parametric editor starts from
/// for a structure: the Lee structures' own meta values where they
/// exist, one generic set everywhere else.
class MergedComponentDefaults {
  const MergedComponentDefaults({
    this.layout = 'posters',
    this.hero = true,
    this.cardRadius = 16,
    this.floatingNavigation = true,
    this.glassNavigation = false,
    this.navigationOpacity = 0.28,
    this.titleFont = 'sans',
  });

  final String layout;
  final bool hero;
  final double cardRadius;
  final bool floatingNavigation;
  final bool glassNavigation;
  final double navigationOpacity;
  final String titleFont;
}

const Map<String, MergedComponentDefaults> _leeComponentDefaults =
    <String, MergedComponentDefaults>{
  'design-night': MergedComponentDefaults(
      layout: 'posters', cardRadius: 18, navigationOpacity: 0.28),
  'design-ticket': MergedComponentDefaults(
      layout: 'compact', cardRadius: 22, navigationOpacity: 0.28),
  'refractive-glass': MergedComponentDefaults(
      layout: 'posters', cardRadius: 26, glassNavigation: true, navigationOpacity: 0.24),
  'design-aurora': MergedComponentDefaults(
      layout: 'landscape', cardRadius: 26, navigationOpacity: 0.28),
  'design-polar': MergedComponentDefaults(
      layout: 'landscape', cardRadius: 20, floatingNavigation: false, navigationOpacity: 0.28),
  'design-rose': MergedComponentDefaults(
      layout: 'posters', cardRadius: 30, navigationOpacity: 0.28),
  'rose-glass': MergedComponentDefaults(
      layout: 'posters', cardRadius: 28, navigationOpacity: 0.35),
  'design-album': MergedComponentDefaults(
      layout: 'posters', cardRadius: 12, navigationOpacity: 0.28),
  'liquid-glass': MergedComponentDefaults(
      layout: 'posters', hero: false, cardRadius: 22, navigationOpacity: 0.24),
  'design-radar': MergedComponentDefaults(
      layout: 'compact', cardRadius: 18, floatingNavigation: false, navigationOpacity: 0.28),
  'design-paper': MergedComponentDefaults(
      layout: 'compact', cardRadius: 8, floatingNavigation: false, navigationOpacity: 0.28, titleFont: 'serif'),
  'design-newspaper': MergedComponentDefaults(
      layout: 'compact', cardRadius: 2, floatingNavigation: false, navigationOpacity: 0.28, titleFont: 'serif'),
  'design-vinyl': MergedComponentDefaults(
      layout: 'posters', cardRadius: 28, navigationOpacity: 0.28, titleFont: 'serif'),
  'design-matrix': MergedComponentDefaults(
      layout: 'posters', cardRadius: 4, floatingNavigation: false, navigationOpacity: 0.28, titleFont: 'mono'),
  'design-noir': MergedComponentDefaults(
      layout: 'posters', cardRadius: 6, floatingNavigation: false, navigationOpacity: 0.28, titleFont: 'serif'),
  // Morandi eight + arch: cardRadius is each style's Showcase outer
  // radius from its recovered fragment; the rest are the Lee
  // native defaults (posters / floating / 0.28 / sans).
  'morandi-ash': MergedComponentDefaults(
      layout: 'posters', cardRadius: 18, navigationOpacity: 0.28),
  'morandi-rose': MergedComponentDefaults(
      layout: 'posters', cardRadius: 22, navigationOpacity: 0.28),
  'morandi-mist': MergedComponentDefaults(
      layout: 'posters', cardRadius: 22, navigationOpacity: 0.28),
  'morandi-wax': MergedComponentDefaults(
      layout: 'posters', cardRadius: 18, navigationOpacity: 0.28),
  'morandi-ochre': MergedComponentDefaults(
      layout: 'posters', cardRadius: 8, navigationOpacity: 0.28),
  'morandi-violet': MergedComponentDefaults(
      layout: 'posters', cardRadius: 20, navigationOpacity: 0.28),
  'morandi-album': MergedComponentDefaults(
      layout: 'posters', cardRadius: 26, navigationOpacity: 0.28),
  'morandi-arch': MergedComponentDefaults(
      layout: 'posters', cardRadius: 20, navigationOpacity: 0.28),
  'design-arch': MergedComponentDefaults(
      layout: 'posters', cardRadius: 20, navigationOpacity: 0.28),
  // Six new merged pairings (2026-11-27): layout/cardRadius/
  // titleFont/navigation match each new template's own meta; the
  // grid column counts live in the templates (2 for moon/sunset/
  // starfield, 3 for obsidian/petal/wheat) — the bridge only
  // injects meta gridColumns for parametric editor themes.
  'design-moon': MergedComponentDefaults(
      layout: 'posters', cardRadius: 12, navigationOpacity: 0.28, titleFont: 'serif'),
  'design-sunset': MergedComponentDefaults(
      layout: 'posters', cardRadius: 120, navigationOpacity: 0.28, titleFont: 'serif'),
  'design-obsidian': MergedComponentDefaults(
      layout: 'posters', cardRadius: 6, floatingNavigation: false, navigationOpacity: 0.28, titleFont: 'serif'),
  'design-petal': MergedComponentDefaults(
      layout: 'posters', cardRadius: 16, navigationOpacity: 0.28),
  'design-starfield': MergedComponentDefaults(
      layout: 'posters', cardRadius: 40, navigationOpacity: 0.28),
  'design-wheat': MergedComponentDefaults(
      layout: 'posters', cardRadius: 10, navigationOpacity: 0.28, titleFont: 'serif'),
};

MergedComponentDefaults componentDefaultsFor(String structureId) =>
    _leeComponentDefaults[structureId] ?? const MergedComponentDefaults();

/// The parametric editor's full form state: identity, the four
/// colours, the structure, and the component parameters. This is
/// also the shape a user merged record stores host-side.
class MergedThemeParams {
  MergedThemeParams({
    required this.name,
    this.description = '',
    required this.structureId,
    required this.palette,
    this.titleFont = 'sans',
    this.layout = 'posters',
    this.hero = true,
    this.heroHeight = 220,
    this.gridColumns = 3,
    this.cardRadius = 16,
    this.floatingNavigation = true,
    this.glassNavigation = false,
    this.navigationOpacity = 0.28,
    this.navigationStyle,
    this.customJson = '',
    this.dualJson = '',
    this.fineJson = '',
    this.fontName = '',
    this.codeSourceId = '',
    this.codeDraftSourceId = '',
    this.randomTheme = false,
  });

  String name;
  String description;

  /// '' 默认结构 / 'custom' 自定义结构 / 'code' 代码结构 (the
  /// user-edited RFW source the editor materializes like a
  /// template's) / a catalog structure id / a user source id.
  String structureId;
  MergedPalette palette;
  String titleFont;
  String layout;
  bool hero;
  double heroHeight;
  int gridColumns;
  double cardRadius;
  bool floatingNavigation;
  bool glassNavigation;
  double navigationOpacity;

  /// The navigation style preset this record declares
  /// (`navigationStyle`, one of the BottomNavStyle ids).
  /// Null = no declaration: applying the theme leaves the
  /// current bar style alone. The editor writes it into the
  /// materialized source's meta header, where _userEntryFromHost
  /// parses it into HomeThemeEntry.barStyle.
  String? navigationStyle;

  /// The 自定义结构 definition (CustomHomeDefinition JSON), kept
  /// on the record whatever structure is currently selected, so
  /// switching between 默认 / 自定义 / a template structure never
  /// loses the拼版. '' = never defined (defaults apply).
  String customJson;

  /// 浅深双套 palettes as JSON ({light:{accent,background,
  /// gradient,surface}, dark:{...}}); '' = single palette (the
  /// legacy shape, palette above applies to both modes). When set,
  /// the host builds the profile with each set in its mode's slots
  /// and the system light/dark mode picks, like v2 global themes.
  String dualJson;

  /// 组件细调 as JSON ({cardShadow,fontScale,spacingScale,
  /// chipShape}); '' = stock. See ThemeFineTune in ui_glass.dart.
  String fineJson;

  /// Display name of an imported title font (titleFont carries
  /// the userfont-<hash> family); '' for built-in fonts.
  String fontName;

  /// Editor-only pointer to the materialized source holding a
  /// 代码结构 record's edited code, so re-editing or copying the
  /// record brings its code back into the code editor. The host
  /// record's structureSourceId is the persisted form; this is
  /// never sent host-side. '' when not a code structure.
  String codeSourceId;

  /// Materialized source holding the held code draft while a
  /// non-code structure is selected, so switching structure and
  /// saving never deletes the code: the editor materializes the
  /// draft like a structure source and this id rides inside the
  /// record's custom JSON (the host stores that string opaquely;
  /// [_recordFromHost] lifts the id back out and strips the key,
  /// so the拼版 definition itself stays clean). '' = no draft.
  /// When the code structure itself is selected the code lives
  /// in the record's structureSourceId instead and this is ''.
  String codeDraftSourceId;

  /// Stable identity of the dedicated 随机主题 record, packed
  /// into the custom JSON beside [codeDraftSourceId] (the host
  /// stores that string opaquely; [_recordFromHost] lifts it
  /// back out). Name/description are user-editable, so the
  /// random roll finds its record by this flag, not by text:
  /// renaming the record must not make the next tap create a
  /// second one. 复制一份改 clears it, so a copy is a plain
  /// record and never hijacks the roll.
  bool randomTheme;
}

/// Parses a fine-tune JSON string; malformed pieces fall back to
/// stock values.
ThemeFineTune fineTuneFromJson(String json) {
  if (json.trim().isEmpty) return ThemeFineTune.stock;
  Object? decoded;
  try {
    decoded = jsonDecode(json);
  } catch (_) {
    return ThemeFineTune.stock;
  }
  if (decoded is! Map) return ThemeFineTune.stock;
  double number(String key, double fallback, double min, double max) {
    final Object? value = (decoded as Map)[key];
    return value is num
        ? value.toDouble().clamp(min, max).toDouble()
        : fallback;
  }

  final String chip = '${decoded['chipShape'] ?? 'auto'}';
  return ThemeFineTune(
    cardShadow: number('cardShadow', 0, 0, 24),
    fontScale: number('fontScale', 1.0, 0.85, 1.3),
    spacingScale: number('spacingScale', 1.0, 0.6, 1.8),
    chipShape: const <String>['auto', 'pill', 'rounded', 'square']
            .contains(chip)
        ? chip
        : 'auto',
  );
}

String fineTuneToJson(ThemeFineTune fine) => jsonEncode(<String, Object?>{
      'cardShadow': fine.cardShadow,
      'fontScale': fine.fontScale,
      'spacingScale': fine.spacingScale,
      'chipShape': fine.chipShape,
    });

/// The dual palettes a params set carries, or null for single.
({MergedPalette light, MergedPalette dark})? dualPalettesOf(
    MergedThemeParams params) {
  if (params.dualJson.trim().isEmpty) return null;
  Object? decoded;
  try {
    decoded = jsonDecode(params.dualJson);
  } catch (_) {
    return null;
  }
  if (decoded is! Map) return null;
  MergedPalette? palette(Object? raw) {
    if (raw is! Map) return null;
    String hex(String key) => '${raw[key] ?? ''}';
    final MergedPalette p = MergedPalette(
      accent: hex('accent'),
      background: hex('background'),
      gradient: hex('gradient'),
      surface: hex('surface'),
    );
    return p.accent.isEmpty || p.background.isEmpty ? null : p;
  }

  final MergedPalette? light = palette(decoded['light']);
  final MergedPalette? dark = palette(decoded['dark']);
  if (light == null || dark == null) return null;
  return (light: light, dark: dark);
}

String dualPalettesToJson(MergedPalette light, MergedPalette dark) =>
    jsonEncode(<String, Object?>{
      'light': light.toMap(),
      'dark': dark.toMap(),
    });

/// The palette set in effect right now for [params]: the dual set
/// matching the live light/dark mode (uiConfig.darkMode, which the
/// host resolves from the system appearance), or the single
/// headline palette. Every surface that paints from a record —
/// bottom bar, library card — must read through here; reading
/// params.palette directly always yields the light set of a dual
/// theme, even in system dark.
MergedPalette activePaletteOf(MergedThemeParams params) {
  final ({MergedPalette light, MergedPalette dark})? dual =
      dualPalettesOf(params);
  if (dual == null) return params.palette;
  return uiConfig.value.darkMode ? dual.dark : dual.light;
}

/// One home section in a 自定义结构 definition: a real block of
/// the built-in home (see b11_home_page.dart), switchable and
/// reorderable in the editor's拼版区.
class CustomHomeSection {
  CustomHomeSection(this.id, this.on);

  final String id;
  bool on;
}

/// A user-defined home structure （自定义结构）: which of the
/// built-in home's sections show, in what order, and how the
/// poster wall draws its cards. Stored as JSON on the merged
/// record (params.custom); structureRef 'custom' with an empty
/// structureSourceId applies it on the native home, exactly like
/// the default structure ('') but with this definition rendering.
class CustomHomeDefinition {
  CustomHomeDefinition({
    required this.sections,
    this.posterShape = 'rounded',
    this.posterColumns = 0,
    this.posterRatio = 'poster',
  });

  /// Section ids in render order, each with its switch.
  final List<CustomHomeSection> sections;

  /// One of [shapeCatalog]'s ids. How it combines with
  /// [posterRatio] (fixed / clamped / verbatim) is owned by
  /// posterShapeHeightRatio in poster_shape.dart.
  String posterShape;

  /// Poster columns; 0 follows the site's own column count.
  int posterColumns;

  /// poster （竖版） / square （方图） / wide （宽幅） image ratio.
  String posterRatio;

  /// Every real section of the built-in home, in stock order.
  static const List<(String, String)> sectionCatalog =
      <(String, String)>[
    ('topbar', '站源标题'),
    ('search', '搜索条'),
    ('banner', '轮播主视觉'),
    ('continue', '继续观看'),
    ('ai', 'AI 为你推荐'),
    ('widgets', '小部件区块'),
    ('tabs', '分类条'),
    ('grid', '海报墙'),
  ];

  /// Every poster shape, in picker order. Ids are persisted in
  /// saved themes: never rename one, and a retired id must keep
  /// mapping through normalizePosterShape instead of vanishing.
  static const List<(String, String)> shapeCatalog =
      <(String, String)>[
    ('rounded', '圆角矩形'),
    ('arch', '拱形'),
    ('capsule', '胶囊'),
    ('chamfer', '斜切'),
    ('hexagon', '六边形'),
    ('circle', '圆盘'),
    ('ellipse', '椭圆'),
    ('heart', '心形'),
    ('star', '星形'),
    ('list', '列表'),
  ];

  static const List<(String, String)> ratioCatalog =
      <(String, String)>[
    ('poster', '竖版海报'),
    ('square', '方图'),
    ('wide', '宽幅'),
  ];

  factory CustomHomeDefinition.defaults() => CustomHomeDefinition(
        sections: <CustomHomeSection>[
          for (final (String id, String _) in sectionCatalog)
            CustomHomeSection(id, true),
        ],
      );

  /// Parses a stored definition; anything malformed falls back to
  /// the defaults piece by piece, unknown sections are dropped and
  /// sections missing from an older definition append switched on.
  factory CustomHomeDefinition.parse(String json) {
    final CustomHomeDefinition out = CustomHomeDefinition.defaults();
    if (json.trim().isEmpty) return out;
    Object? decoded;
    try {
      decoded = jsonDecode(json);
    } catch (_) {
      return out;
    }
    if (decoded is! Map<String, dynamic>) return out;
    final Object? rawSections = decoded['sections'];
    if (rawSections is List) {
      final List<CustomHomeSection> sections = <CustomHomeSection>[];
      final Set<String> seen = <String>{};
      for (final Object? item in rawSections) {
        if (item is Map) {
          final String id = '${item['id'] ?? ''}';
          if (sectionCatalog.any(((String, String) e) => e.$1 == id) &&
              seen.add(id)) {
            sections.add(CustomHomeSection(id, item['on'] != false));
          }
        }
      }
      for (final (String id, String _) in sectionCatalog) {
        if (seen.add(id)) sections.add(CustomHomeSection(id, true));
      }
      if (sections.isNotEmpty) {
        out.sections
          ..clear()
          ..addAll(sections);
      }
    }
    // Normalize instead of whitelist-or-default: aliases and any
    // retired/unknown stored value land on a real shape
    // （圆角矩形）, never on a value no renderer knows.
    final String shape = '${decoded['posterShape'] ?? ''}';
    if (shape.isNotEmpty) {
      out.posterShape = normalizePosterShape(shape);
    }
    final Object? columns = decoded['posterColumns'];
    if (columns is num) {
      out.posterColumns = columns.round().clamp(0, 5).toInt();
    }
    final String ratio = '${decoded['posterRatio'] ?? ''}';
    if (ratioCatalog.any(((String, String) e) => e.$1 == ratio)) {
      out.posterRatio = ratio;
    }
    return out;
  }

  String encode() => jsonEncode(<String, Object?>{
        'sections': <Map<String, Object?>>[
          for (final CustomHomeSection s in sections)
            <String, Object?>{'id': s.id, 'on': s.on},
        ],
        'posterShape': posterShape,
        'posterColumns': posterColumns,
        'posterRatio': posterRatio,
      });

  bool sectionOn(String id) {
    for (final CustomHomeSection s in sections) {
      if (s.id == id) return s.on;
    }
    return true;
  }
}

/// A user merged theme record, as the host reports it: the editor
/// parameters plus the materialized structure source it owns.
class MergedThemeRecord {
  const MergedThemeRecord({
    required this.id,
    required this.params,
    required this.structureSourceId,
    required this.structureRef,
  });

  final String id;
  final MergedThemeParams params;
  final String structureSourceId;
  final String structureRef;

  String get name => params.name;
}

/// One card in the merged library. Exactly one apply shape:
/// a structure + palette pair (catalog/user), a palette-only entry
/// ([structureId] null, [globalId] set), or a user merged record
/// ([record] set, applied host-side from the record).
class MergedThemeEntry {
  const MergedThemeEntry({
    required this.id,
    required this.name,
    required this.tag,
    required this.description,
    required this.colors,
    required this.dark,
    this.structureId,
    this.palette,
    this.globalId,
    this.record,
    this.homeEntry,
    this.globalEntry,
  });

  /// The merged selection id (see the file comment).
  final String id;
  final String name;
  final String tag;
  final String description;
  final List<Color> colors;
  final bool dark;

  /// Home structure to write on apply; null leaves the structure.
  final String? structureId;

  /// Four-colour palette to write on apply; null when [globalId]
  /// names a package instead.
  final MergedPalette? palette;

  /// Global package to apply (built-in or user palette package).
  final String? globalId;

  /// The user merged record this card stands for, when it is one.
  final MergedThemeRecord? record;

  /// The home catalog entry behind a structure card (source editor
  /// and export work on it).
  final HomeThemeEntry? homeEntry;

  /// The global catalog entry behind a palette-only card.
  final GlobalThemeEntry? globalEntry;

  bool get isUser =>
      record != null ||
      (homeEntry != null && isUserThemeId(homeEntry!.id)) ||
      (globalEntry != null && isUserGlobalThemeId(globalEntry!.id));

  bool get isPaletteOnly => structureId == null && record == null;
}

/// The built-in merged catalog: every home structure paired with
/// its palette, then the global packages as palette-only entries.
List<MergedThemeEntry> mergedCatalog() {
  final List<MergedThemeEntry> out = <MergedThemeEntry>[];
  for (final HomeThemeEntry entry in homeThemeCatalog) {
    if (entry.id.isEmpty) {
      out.add(MergedThemeEntry(
        id: 'default',
        name: entry.name,
        tag: entry.tag,
        description: entry.description,
        colors: entry.colors,
        dark: entry.dark,
        structureId: '',
        globalId: '',
        homeEntry: entry,
      ));
      continue;
    }
    final MergedPalette? palette = paletteForHomeEntry(entry);
    out.add(MergedThemeEntry(
      id: entry.id,
      name: entry.name,
      tag: entry.tag,
      description: entry.description,
      colors: palette?.colors ?? entry.colors,
      dark: palette?.dark ?? entry.dark,
      structureId: entry.id,
      palette: palette,
      homeEntry: entry,
    ));
  }
  for (final GlobalThemeEntry entry in globalThemeCatalog) {
    if (entry.id.isEmpty) continue;
    final MergedPalette? palette = globalPalettes[entry.id];
    out.add(MergedThemeEntry(
      id: 'palette:${entry.id}',
      name: entry.name,
      tag: '仅配色 · ${entry.tag}',
      description: entry.description,
      colors: palette?.colors ?? entry.colors,
      dark: palette?.dark ?? entry.dark,
      globalId: entry.id,
      globalEntry: entry,
    ));
  }
  return out;
}

/// Palette-only cards for the user's own global packages.
List<MergedThemeEntry> mergedUserGlobalEntries(
    List<GlobalThemeEntry> packages) {
  return <MergedThemeEntry>[
    for (final GlobalThemeEntry entry in packages)
      MergedThemeEntry(
        id: 'palette:${entry.id}',
        name: entry.name,
        tag: '仅配色 · 我的',
        description: entry.description,
        colors: entry.colors,
        dark: entry.dark,
        globalId: entry.id,
        globalEntry: entry,
      ),
  ];
}

/// Structure cards for imported user source themes that no merged
/// record owns (records render their own cards).
List<MergedThemeEntry> mergedUserSourceEntries(
    List<MergedThemeRecord> records, List<HomeThemeEntry> sources) {
  final Set<String> owned = <String>{
    for (final MergedThemeRecord record in records) record.structureSourceId,
    // A held code draft's materialized source is the record's
    // private storage, not a standalone 我的源码 theme.
    for (final MergedThemeRecord record in records)
      if (record.params.codeDraftSourceId.isNotEmpty)
        record.params.codeDraftSourceId,
  };
  return <MergedThemeEntry>[
    for (final HomeThemeEntry entry in sources)
      if (!owned.contains(entry.id))
        MergedThemeEntry(
          id: entry.id,
          name: entry.name,
          tag: entry.tag,
          description: entry.description,
          colors: entry.colors,
          dark: entry.dark,
          structureId: entry.id,
          palette: paletteForHomeEntry(entry),
          homeEntry: entry,
        ),
  ];
}

/// Cards for the user's merged records.
List<MergedThemeEntry> mergedRecordEntries(List<MergedThemeRecord> records) {
  return <MergedThemeEntry>[
    for (final MergedThemeRecord record in records)
      MergedThemeEntry(
        id: record.id,
        name: record.params.name,
        tag: '我的主题',
        description: record.params.description.isEmpty
            ? '参数编辑器创建的主题：结构与配色一体应用。'
            : record.params.description,
        colors: activePaletteOf(record.params).colors,
        dark: activePaletteOf(record.params).dark,
        record: record,
      ),
  ];
}

// ---------------------------------------------------------------------------
// Selection + host channel
// ---------------------------------------------------------------------------

/// The live merged selection (see the file comment for the id
/// space). '' until the first merged apply.
final ValueNotifier<String> mergedThemeId = ValueNotifier<String>('');

final ValueNotifier<List<MergedThemeRecord>> mergedUserThemes =
    ValueNotifier<List<MergedThemeRecord>>(<MergedThemeRecord>[]);

const MethodChannel _mergedChannel =
    MethodChannel('com.github.maoyingshi.osc.tv/ui_config');

/// Republishes the live record's 组件细调 (stock when the applied
/// theme is not a user record). Called after every load/apply/
/// save/delete that can move the live selection.
void refreshThemeFineTune() {
  ThemeFineTune next = ThemeFineTune.stock;
  for (final MergedThemeRecord record in mergedUserThemes.value) {
    if (record.id == mergedThemeId.value) {
      next = fineTuneFromJson(record.params.fineJson);
      break;
    }
  }
  if (themeFineTune.value != next) themeFineTune.value = next;
}

bool _themeStateListenerBound = false;

Future<void> loadMergedThemeId() async {
  // 单独切结构/配色（home/global 入口）后宿主已对账标记，
  // 这里跟读一次，库卡片与细调不陈旧。
  if (!_themeStateListenerBound) {
    _themeStateListenerBound = true;
    themeStateRevision.addListener(() {
      loadMergedThemeId();
    });
  }
  try {
    final String? id =
        await _mergedChannel.invokeMethod<String>('getMergedThemeId');
    if (id != null) mergedThemeId.value = id;
  } catch (_) {
    // Keep the current value when the host cannot answer.
  }
  refreshThemeFineTune();
}

MergedThemeRecord _recordFromHost(Map<dynamic, dynamic> map) {
  String text(String key) => '${map[key] ?? ''}';
  double number(String key, double fallback) {
    final Object? value = map[key];
    return value is num ? value.toDouble() : fallback;
  }

  final MergedPalette palette = MergedPalette(
    accent: text('accent'),
    background: text('background'),
    gradient: text('gradient'),
    surface: text('surface'),
  );
  // The code-draft pointer rides inside the custom JSON (see
  // MergedThemeParams.codeDraftSourceId); lift it out and hand
  // the editor a clean拼版 definition.
  String customJson = text('custom');
  String codeDraftSourceId = '';
  bool randomTheme = false;
  if (customJson.trim().isNotEmpty) {
    try {
      final Object? decoded = jsonDecode(customJson);
      if (decoded is Map &&
          (decoded['codeDraftSourceId'] is String ||
              decoded['randomTheme'] == true)) {
        if (decoded['codeDraftSourceId'] is String) {
          codeDraftSourceId = decoded['codeDraftSourceId'] as String;
        }
        randomTheme = decoded['randomTheme'] == true;
        final Map<String, Object?> rest = <String, Object?>{
          for (final MapEntry<dynamic, dynamic> entry in decoded.entries)
            if (entry.key != 'codeDraftSourceId' &&
                entry.key != 'randomTheme')
              '${entry.key}': entry.value,
        };
        customJson = rest.isEmpty ? '' : jsonEncode(rest);
      }
    } catch (_) {
      // A malformed custom string stays as stored; the拼版
      // parser falls back to defaults piece by piece.
    }
  }
  return MergedThemeRecord(
    id: text('id'),
    structureSourceId: text('structureSourceId'),
    structureRef: text('structureRef'),
    params: MergedThemeParams(
      name: text('name'),
      description: text('description'),
      structureId: text('structureRef'),
      palette: palette,
      titleFont: text('titleFont').isEmpty ? 'sans' : text('titleFont'),
      layout: text('layout').isEmpty ? 'posters' : text('layout'),
      hero: map['hero'] != false,
      heroHeight: number('heroHeight', 220),
      gridColumns: number('gridColumns', 3).round(),
      cardRadius: number('cardRadius', 16),
      floatingNavigation: map['floatingNavigation'] != false,
      glassNavigation: map['glassNavigation'] == true,
      navigationOpacity: number('navigationOpacity', 0.28),
      // A removed preset （俄罗斯轮盘/墨滴） migrates to “不声明”
      // at read time, so the editor, code document and bar all
      // see the same migrated value instead of the dead id.
      navigationStyle:
          BottomNavStyle.normalizeDeclaredId(text('navigationStyle')),
      customJson: customJson,
      dualJson: text('dual'),
      fineJson: text('fine'),
      fontName: text('fontName'),
      codeDraftSourceId: codeDraftSourceId,
      randomTheme: randomTheme,
    ),
  );
}

Future<void> loadMergedUserThemes() async {
  try {
    final List<dynamic>? raw =
        await _mergedChannel.invokeMethod<List<dynamic>>('listMergedThemes');
    final List<MergedThemeRecord> records = <MergedThemeRecord>[];
    for (final dynamic item in raw ?? const <dynamic>[]) {
      if (item is Map<dynamic, dynamic>) records.add(_recordFromHost(item));
    }
    mergedUserThemes.value = records;
    refreshThemeFineTune();
  } catch (_) {
    // Keep the current list when the host cannot answer.
  }
}

/// Applies a merged theme: one host call writes the structure and
/// the palette; the notifiers and the shared UI config are then
/// refreshed from the result, so the home rebuilds on the new
/// structure and every screen repaints with the new palette.
/// Returns false when the host rejects the apply.
Future<bool> applyMergedTheme(MergedThemeEntry entry) async {
  final Map<String, Object?> args = <String, Object?>{
    'mergedId': entry.id,
    'name': entry.name,
  };
  if (entry.record != null) {
    args['userMerged'] = true;
  } else {
    if (entry.structureId != null) args['structureId'] = entry.structureId;
    if (entry.globalId != null) {
      args['globalId'] = entry.globalId;
    } else if (entry.palette != null) {
      args['palette'] = entry.palette!.toMap();
    }
  }
  try {
    final Map<dynamic, dynamic>? result = await _mergedChannel
        .invokeMethod<Map<dynamic, dynamic>>('applyMergedTheme', args);
    // 以宿主对账回传为准（合成入口/包已删回落时与 entry.id
    // 不同）；旧宿主无此字段才退回 entry.id。
    final String? reconciled = result?['mergedId'] as String?;
    mergedThemeId.value = reconciled ?? entry.id;
    refreshThemeFineTune();
    final String? structureId = result?['structureId'] as String?;
    if (structureId != null && structureId != homeThemeId.value) {
      homeThemeId.value = structureId;
    }
    await loadGlobalThemeId();
    await loadUiConfig();
    return true;
  } catch (_) {
    return false;
  }
}

/// Saves the parametric editor's form as a merged record. The
/// editor materializes the structure source first (through the
/// existing user-theme import path) and passes its id as
/// [structureSourceId]; [structureRef] remembers the structure the
/// source came from, for re-editing. Returns the record id.
Future<String> saveMergedTheme({
  required String? id,
  required MergedThemeParams params,
  required String structureSourceId,
}) async {
  // Pack the code-draft pointer into the custom JSON the host
  // stores opaquely; _recordFromHost lifts it back out. Without
  // this, switching away from 代码结构 and saving deleted the
  // materialized code source and the code was gone on re-edit.
  String? customArg =
      params.customJson.isEmpty ? null : params.customJson;
  if (params.codeDraftSourceId.isNotEmpty || params.randomTheme) {
    Map<String, Object?> customMap = <String, Object?>{};
    if (params.customJson.trim().isNotEmpty) {
      try {
        final Object? decoded = jsonDecode(params.customJson);
        if (decoded is Map) {
          customMap = <String, Object?>{
            for (final MapEntry<dynamic, dynamic> entry in decoded.entries)
              '${entry.key}': entry.value,
          };
        }
      } catch (_) {
        // Keep only the packed pointers; a malformed拼版 string
        // already renders as defaults.
      }
    }
    if (params.codeDraftSourceId.isNotEmpty) {
      customMap['codeDraftSourceId'] = params.codeDraftSourceId;
    }
    if (params.randomTheme) {
      customMap['randomTheme'] = true;
    }
    customArg = jsonEncode(customMap);
  }
  final Map<dynamic, dynamic>? result =
      await _mergedChannel.invokeMethod<Map<dynamic, dynamic>>(
    'saveMergedTheme',
    <String, Object?>{
      'id': id ?? '',
      'name': params.name,
      'description': params.description,
      'structureSourceId': structureSourceId,
      'structureRef': params.structureId,
      'accent': params.palette.accent,
      'background': params.palette.background,
      'gradient': params.palette.gradient,
      'surface': params.palette.surface,
      'layout': params.layout,
      'hero': params.hero,
      'heroHeight': params.heroHeight,
      'gridColumns': params.gridColumns,
      'cardRadius': params.cardRadius,
      'floatingNavigation': params.floatingNavigation,
      'glassNavigation': params.glassNavigation,
      'navigationOpacity': params.navigationOpacity,
      'navigationStyle':
          BottomNavStyle.normalizeDeclaredId(params.navigationStyle),
      'titleFont': params.titleFont,
      'custom': customArg,
      'dual': params.dualJson.isEmpty ? null : params.dualJson,
      'fine': params.fineJson.isEmpty ? null : params.fineJson,
      'fontName': params.fontName.isEmpty ? null : params.fontName,
    },
  );
  await loadMergedUserThemes();
  await loadMergedThemeId();
  final String savedId = '${result?['id'] ?? ''}';
  if (savedId.isEmpty) throw StateError('merged theme save failed');
  // Saving the live record re-applies it host-side; keep the home
  // structure notifier in step with the (possibly new) source.
  final String? sourceId = result?['structureSourceId'] as String?;
  if (sourceId != null &&
      mergedThemeId.value == savedId &&
      sourceId != homeThemeId.value) {
    homeThemeId.value = sourceId;
  }
  await loadUiConfig();
  return savedId;
}

/// The live 自定义结构 definition, when the applied merged
/// record is a custom-structure theme on the built-in home;
/// null otherwise. The home page renders its sections from this.
CustomHomeDefinition? activeCustomHomeDefinition() {
  for (final MergedThemeRecord record in mergedUserThemes.value) {
    if (record.id != mergedThemeId.value) continue;
    if (record.params.structureId != 'custom' ||
        record.structureSourceId.isNotEmpty) {
      return null;
    }
    return CustomHomeDefinition.parse(record.params.customJson);
  }
  return null;
}

/// The live custom-structure record's params (card radius, title
/// font), for the home page's poster wall; null when no custom
/// structure is applied.
/// The live record's params when it renders on the built-in home
/// (default or custom structure); null otherwise.
MergedThemeParams? activeHomeRecordParams() {
  for (final MergedThemeRecord record in mergedUserThemes.value) {
    if (record.id == mergedThemeId.value &&
        (record.params.structureId.isEmpty ||
            record.params.structureId == 'custom') &&
        record.structureSourceId.isEmpty) {
      return record.params;
    }
  }
  return null;
}

MergedThemeParams? activeCustomHomeParams() {
  for (final MergedThemeRecord record in mergedUserThemes.value) {
    if (record.id == mergedThemeId.value &&
        record.params.structureId == 'custom' &&
        record.structureSourceId.isEmpty) {
      return record.params;
    }
  }
  return null;
}

/// The bar-facing entry for the live merged record when it uses
/// the default structure (structureRef and structureSourceId both
/// ''): the built-in home has no catalog entry carrying the
/// record's palette or bar component settings, so the shell bar
/// reads them from the record instead — the same mapping
/// _userEntryFromHost applies to a materialized source's meta
/// (background tint, accent, glass-off = opaque, floating off =
/// edge-to-edge, declared navigation style). Null when the live
/// selection is not such a record.
HomeThemeEntry? activeDefaultStructureEntry() {
  for (final MergedThemeRecord record in mergedUserThemes.value) {
    if (record.id != mergedThemeId.value) continue;
    if ((record.params.structureId.isNotEmpty &&
            record.params.structureId != 'custom') ||
        record.structureSourceId.isNotEmpty) {
      return null;
    }
    final MergedThemeParams p = record.params;
    // Dual themes: the bar follows the set the system appearance
    // picks, not the headline (light) palette.
    final MergedPalette palette = activePaletteOf(p);
    final Color background =
        mergedHexColor(palette.background) ?? const Color(0xFF455A64);
    final Color gradient =
        mergedHexColor(palette.gradient) ?? const Color(0xFF607D8B);
    return HomeThemeEntry(
      id: '',
      name: p.name,
      tag: '我的主题',
      description: p.description,
      colors: <Color>[background, gradient],
      dark: background.computeLuminance() < 0.18,
      barTint: background,
      barAccent: mergedHexColor(palette.accent),
      barOpacity: p.glassNavigation ? p.navigationOpacity : 1.0,
      barFloating: p.floatingNavigation ? null : false,
      barStyle: BottomNavStyle.fromId(p.navigationStyle),
      barStyleId: BottomNavStyle.fromId(p.navigationStyle) == null
          ? BottomNavStyle.normalizeDeclaredId(p.navigationStyle)
          : null,
    );
  }
  return null;
}

// ---------------------------------------------------------------------------
// Materialized structure source (shared by the parametric editor's
// save and the 随机主题 button): the leecat meta header carrying the
// form parameters, rewritten onto a structure's RFW source.
// ---------------------------------------------------------------------------

/// The leecat meta header carrying every form parameter — the
/// same shape LeeCat's own themes carry, plus the bridge's data
/// parameters (heroHeight / gridColumns) and the parametric
/// marker the bridge keys its injection on.
Map<String, Object?> themeMetaMap(MergedThemeParams params) {
  final Map<String, Object?> meta = <String, Object?>{
    'id': 'user-parametric',
    'name': params.name,
    'description': params.description,
    'accent': params.palette.accent,
    'backgroundColors': <String>[
      params.palette.background,
      params.palette.gradient,
    ],
    'cardRadius': params.cardRadius,
    'layout': params.layout,
    'hero': params.hero,
    'heroHeight': params.heroHeight,
    'gridColumns': params.gridColumns,
    'floatingNavigation': params.floatingNavigation,
    'glassNavigation': params.glassNavigation,
    'titleFont': params.titleFont,
    'surfaceColor': params.palette.surface,
    'navigationOpacity': params.navigationOpacity,
    'parametric': true,
    'structure': params.structureId,
  };
  // Only when declared: an absent key (not an explicit null)
  // keeps previously saved headers byte-identical.
  if (params.navigationStyle != null) {
    meta['navigationStyle'] = params.navigationStyle;
  }
  if (params.dualJson.isNotEmpty) {
    meta['dual'] = jsonDecode(params.dualJson);
  }
  if (params.fineJson.isNotEmpty) {
    meta['fine'] = jsonDecode(params.fineJson);
  }
  if (params.fontName.isNotEmpty) {
    meta['fontName'] = params.fontName;
  }
  // The held code draft's storage, so copying this card
  // brings the draft along (paramsFromMergedEntry reads it).
  if (params.codeDraftSourceId.isNotEmpty) {
    meta['codeDraftSourceId'] = params.codeDraftSourceId;
  }
  return meta;
}

/// Writes the form's meta header onto [source]. With
/// [preserve] (the 代码结构 save), meta keys the form does not
/// own — designStyle, nativeDesign, the opacity fields a
/// template or the user's own code declares — survive the
/// rewrite; the form's keys (palette, components, name) still
/// win, so what the form shows is what applies.
String themeSourceWithMeta(String source, MergedThemeParams params,
    {bool preserve = false}) {
  Map<String, Object?> meta = themeMetaMap(params);
  final int nl = source.indexOf('\n');
  final String first = nl >= 0 ? source.substring(0, nl) : source;
  if (preserve && first.contains('leecat-theme:')) {
    final int open = first.indexOf('{');
    final int close = first.lastIndexOf('}');
    if (open >= 0 && close > open) {
      try {
        final Object? decoded =
            jsonDecode(first.substring(open, close + 1));
        if (decoded is Map) {
          meta = <String, Object?>{
            for (final MapEntry<dynamic, dynamic> entry in decoded.entries)
              '${entry.key}': entry.value,
            ...meta,
          };
        }
      } catch (_) {
        // A malformed existing header is replaced wholesale.
      }
    }
  }
  final String header = '// leecat-theme: ${jsonEncode(meta)}';
  if (first.contains('leecat-theme:')) {
    return header + (nl >= 0 ? source.substring(nl) : '');
  }
  return '$header\n$source';
}

/// Bakes the form's card radius into the materialized source.
/// The templates draw their cards, tabs and chips with one
/// dominant borderRadius literal — in the Lee templates it is
/// the meta cardRadius itself, repeated verbatim — so rewriting
/// the dominant literal to the chosen value is what makes the
/// radius parameter real at render time (the meta copy alone
/// only ever reached this page's preview). Literals that differ
/// from the dominant one (a PeekPro structure's hero radius,
/// say) keep their authored values. A source with no such
/// literal is left alone.
String bakeCardRadiusIntoSource(String source, double radius) {
  final RegExp pattern =
      RegExp(r'borderRadius:\s*\[\s*\{\s*x:\s*([0-9]+(?:\.[0-9]+)?)\s*\}');
  final Map<String, int> counts = <String, int>{};
  for (final RegExpMatch match in pattern.allMatches(source)) {
    final String value = match.group(1)!;
    counts[value] = (counts[value] ?? 0) + 1;
  }
  if (counts.isEmpty) return source;
  String dominant = counts.keys.first;
  for (final String key in counts.keys) {
    if (counts[key]! > counts[dominant]!) dominant = key;
  }
  final String baked = radius.toStringAsFixed(1);
  if (dominant == baked) return source;
  return source.replaceAllMapped(pattern, (Match match) {
    if (match.group(1) != dominant) return match.group(0)!;
    return match.group(0)!.replaceFirst(dominant, baked);
  });
}

/// Deletes a merged record host-side and returns the structure id
/// the home uses afterwards ('' when it fell back to the default).
/// The caller deletes the record's materialized source file.
Future<String> deleteMergedThemeRecord(String id) async {
  final Map<dynamic, dynamic>? result = await _mergedChannel
      .invokeMethod<Map<dynamic, dynamic>>('deleteMergedTheme', id);
  await loadMergedUserThemes();
  await loadMergedThemeId();
  return '${result?['structureId'] ?? ''}';
}

// ---------------------------------------------------------------------------
// Whole-theme code document （代码编辑 = 整个主题定义）
// ---------------------------------------------------------------------------

/// The marker line between the JSON definition and the raw RFW
/// source segment in a whole-theme code document. The JSON's
/// `structure.source` field carries [themeCodeSourceRef] when the
/// segment below the marker is the source, null when there is no
/// source, or — for a pasted plain-JSON export — the source text
/// itself as an escaped string.
const String themeCodeSourceMarker = '// ===== RFW 源码段 structure.source =====';
const String themeCodeSourceRef = '@rfw';

const String _themeCodeNoSourcePlaceholder =
    '// （无源码：默认 / 自定义结构没有 RFW 源码。需要代码结构时在此粘贴源码，'
    '并把 structure.type 改为 "code"；或回编辑器点「从模板复制源码」。）';

/// A decoded whole-theme code document: every visual-editor
/// field as [params] + [custom], plus the RFW [source] segment
/// (null = no source held). Applying it to the editor replaces
/// the whole form, so code and visual editing stay in sync in
/// both directions.
class ThemeCodeDefinition {
  const ThemeCodeDefinition({
    required this.params,
    required this.custom,
    required this.source,
  });

  final MergedThemeParams params;
  final CustomHomeDefinition custom;
  final String? source;
}

/// One validation failure in a code document, with the 1-based
/// document [line] it points at (RFW-segment errors are offset
/// by the caller in theme_code_editor_page.dart).
class ThemeCodeError {
  const ThemeCodeError(this.message, this.line);

  final String message;
  final int line;
}

class ThemeCodeDecodeResult {
  const ThemeCodeDecodeResult({this.definition, this.error});

  final ThemeCodeDefinition? definition;
  final ThemeCodeError? error;
}

String _structureTypeOf(String structureId) => switch (structureId) {
      '' => 'default',
      'custom' => 'custom',
      'code' => 'code',
      _ => 'template',
    };

/// Serializes the complete theme definition the visual editor
/// holds — name, palette (single + dual), components （底栏
/// 样式/悬浮/玻璃/透明度、布局/轮播/列数）, card radius/shadow,
/// chip shape, title font, fine-tune （字号/间距） and structure
/// （默认/自定义拼版/模板 id/源码段） — as structured JSON plus
/// the raw RFW segment under [themeCodeSourceMarker], so the
/// source stays readable instead of an escaped JSON string.
/// [decodeThemeCodeDocument] is its exact inverse.
String encodeThemeCodeDocument(
  MergedThemeParams params, {
  required CustomHomeDefinition custom,
  required String? source,
}) {
  final ({MergedPalette light, MergedPalette dark})? dual =
      dualPalettesOf(params);
  final ThemeFineTune fine = fineTuneFromJson(params.fineJson);
  final String type = _structureTypeOf(params.structureId);
  final Map<String, Object?> document = <String, Object?>{
    'version': 1,
    'name': params.name,
    'description': params.description,
    'palette': params.palette.toMap(),
    // dual.light is null on purpose: the headline palette IS
    // the light set. Encoding it twice made edits ambiguous —
    // changing only palette (or only dual.light) silently lost
    // to the other copy on decode.
    'dual': dual == null
        ? null
        : <String, Object?>{
            'light': null,
            'dark': dual.dark.toMap(),
          },
    'components': <String, Object?>{
      'navigationStyle':
          BottomNavStyle.normalizeDeclaredId(params.navigationStyle),
      'floatingNavigation': params.floatingNavigation,
      'glassNavigation': params.glassNavigation,
      'navigationOpacity': params.navigationOpacity,
      'layout': params.layout,
      'hero': params.hero,
      'heroHeight': params.heroHeight,
      'gridColumns': params.gridColumns,
    },
    'card': <String, Object?>{
      'cardRadius': params.cardRadius,
      'cardShadow': fine.cardShadow,
    },
    'chip': <String, Object?>{'chipShape': fine.chipShape},
    'font': <String, Object?>{
      'titleFont': params.titleFont,
      'fontName': params.fontName,
    },
    'fineTune': <String, Object?>{
      'fontScale': fine.fontScale,
      'spacingScale': fine.spacingScale,
    },
    'structure': <String, Object?>{
      'type': type,
      'templateId': type == 'template' ? params.structureId : null,
      'custom': <String, Object?>{
        'sections': <Map<String, Object?>>[
          for (final CustomHomeSection section in custom.sections)
            <String, Object?>{'id': section.id, 'on': section.on},
        ],
        'posterShape': custom.posterShape,
        'posterColumns': custom.posterColumns,
        'posterRatio': custom.posterRatio,
      },
      'source': source == null ? null : themeCodeSourceRef,
    },
  };
  final String json =
      const JsonEncoder.withIndent('  ').convert(document);
  final String segment = source ?? _themeCodeNoSourcePlaceholder;
  final String tail = segment.endsWith('\n') ? segment : '$segment\n';
  return '$json\n$themeCodeSourceMarker\n$tail';
}

class _ThemeCodeFailure implements Exception {
  const _ThemeCodeFailure(this.error);

  final ThemeCodeError error;
}

/// Parses and validates a whole-theme code document. Every
/// failure — JSON syntax, unknown/missing field, wrong type,
/// bad colour, out-of-range number, unknown enum/template/
/// section/shape — comes back as a [ThemeCodeError] located at
/// its document line; nothing is applied on error. RFW syntax
/// itself is validated by the caller (validateThemeSource),
/// which knows the bridge's widget registry.
/// [knownTemplateIds], when given, is the set of structure ids
/// a `template` type may name (catalog + 我的源码）.
ThemeCodeDecodeResult decodeThemeCodeDocument(
  String text, {
  Set<String>? knownTemplateIds,
}) {
  try {
    return ThemeCodeDecodeResult(
        definition: _ThemeCodeParser(text, knownTemplateIds).parse());
  } on _ThemeCodeFailure catch (failure) {
    return ThemeCodeDecodeResult(error: failure.error);
  }
}

class _ThemeCodeParser {
  _ThemeCodeParser(this.text, this.knownTemplateIds) {
    final List<String> lines = text.split('\n');
    int marker = -1;
    for (int i = 0; i < lines.length; i++) {
      if (lines[i].trim() == themeCodeSourceMarker) {
        marker = i;
        break;
      }
    }
    if (marker < 0) {
      jsonText = text;
      segmentText = null;
      segmentStartLine = 0;
    } else {
      jsonText = lines.sublist(0, marker).join('\n');
      segmentText = lines.sublist(marker + 1).join('\n');
      segmentStartLine = marker + 2;
    }
  }

  final String text;
  final Set<String>? knownTemplateIds;
  late final String jsonText;

  /// Raw RFW segment under the marker; null when the document
  /// has no marker line at all.
  late final String? segmentText;

  /// 1-based document line of the segment's first line.
  late final int segmentStartLine;

  Never _fail(String message, int line) =>
      throw _ThemeCodeFailure(ThemeCodeError(message, line));

  int _lineAtOffset(int offset) {
    int line = 1;
    final int end = offset.clamp(0, jsonText.length).toInt();
    for (int i = 0; i < end; i++) {
      if (jsonText[i] == '\n') line++;
    }
    return line;
  }

  /// Line of the `"key"` at the end of [path], searching each
  /// path element after the previous one so nested same-name
  /// keys (palette.accent vs dual.light.accent) locate right.
  int _lineForPath(List<String> path) {
    int from = 0;
    int at = 0;
    for (final String key in path) {
      final int found = jsonText.indexOf('"$key"', from);
      if (found < 0) break;
      at = found;
      from = found + key.length + 2;
    }
    return _lineAtOffset(at);
  }

  Never _failAt(String message, List<String> path) =>
      _fail(message, _lineForPath(path));

  Map<dynamic, dynamic> _map(Object? value, List<String> path, String what) {
    if (value is Map) return value;
    _failAt('$what 必须是对象 { … }', path);
  }

  void _onlyKeys(
      Map<dynamic, dynamic> map, Set<String> allowed, List<String> path) {
    for (final Object? key in map.keys) {
      if (!allowed.contains(key)) {
        _failAt(
            '未知字段「$key」（${path.isEmpty ? '顶层' : path.join('.')} 只支持：'
            '${allowed.join('、')}）',
            <String>[...path, '$key']);
      }
    }
    for (final String key in allowed) {
      if (!map.containsKey(key)) {
        _failAt('缺少字段「$key」', path.isEmpty ? <String>[key] : path);
      }
    }
  }

  String _string(Object? value, List<String> path, String what) {
    if (value is String) return value;
    _failAt('$what 必须是字符串', path);
  }

  bool _bool(Object? value, List<String> path, String what) {
    if (value is bool) return value;
    _failAt('$what 必须是 true 或 false', path);
  }

  double _number(
      Object? value, List<String> path, String what, double min, double max) {
    if (value is! num) _failAt('$what 必须是数字', path);
    final double number = value.toDouble();
    if (number < min || number > max) {
      _failAt('$what 要在 $min 到 $max 之间（现在是 $number）', path);
    }
    return number;
  }

  int _integer(
      Object? value, List<String> path, String what, int min, int max) {
    final double number =
        _number(value, path, what, min.toDouble(), max.toDouble());
    if (number != number.roundToDouble()) {
      _failAt('$what 必须是整数（现在是 $number）', path);
    }
    return number.round();
  }

  String _enum(Object? value, List<String> path, String what,
      List<String> allowed) {
    final String text = _string(value, path, what);
    if (!allowed.contains(text)) {
      _failAt('$what 只能是 ${allowed.join(' / ')}（现在是「$text」）', path);
    }
    return text;
  }

  MergedPalette _palette(Object? value, List<String> path, String what) {
    final Map<dynamic, dynamic> map = _map(value, path, what);
    _onlyKeys(map, const <String>{'accent', 'background', 'gradient', 'surface'},
        path);
    String colour(String key, String label) {
      final String hex = _string(map[key], <String>[...path, key], label);
      // Stored palettes may carry 8-digit ARGB or no '#'
      // (mergedHexColor accepts both); the code document must
      // not reject a value the record itself holds. Normalize
      // to the 6-digit form the editor fields use.
      final Color? color = mergedHexColor(hex.trim());
      if (color == null) {
        _failAt('$label 要用十六进制色值，如 #c3d7b5（现在是「$hex」）',
            <String>[...path, key]);
      }
      return mergedColorHex(color);
    }

    return MergedPalette(
      accent: colour('accent', '$what 主色 accent'),
      background: colour('background', '$what 背景色 background'),
      gradient: colour('gradient', '$what 渐变色 gradient'),
      surface: colour('surface', '$what 面板色 surface'),
    );
  }

  ThemeCodeDefinition parse() {
    Object? decoded;
    try {
      decoded = jsonDecode(jsonText);
    } on FormatException catch (e) {
      final int line =
          e.offset == null ? 1 : _lineAtOffset(e.offset!);
      _fail('JSON 语法错误：${e.message}', line);
    }
    final Map<dynamic, dynamic> root =
        _map(decoded, const <String>[], '主题定义');
    _onlyKeys(
        root,
        const <String>{
          'version',
          'name',
          'description',
          'palette',
          'dual',
          'components',
          'card',
          'chip',
          'font',
          'fineTune',
          'structure',
        },
        const <String>[]);
    if (root['version'] != 1) {
      _failAt('version 只能是 1（现在是 ${root['version']}）',
          const <String>['version']);
    }
    final String name =
        _string(root['name'], const <String>['name'], '主题名称 name').trim();
    if (name.isEmpty) {
      _failAt('主题名称 name 不能为空', const <String>['name']);
    }
    if (name.length > 200) {
      _failAt('主题名称 name 最多 200 字（现在 ${name.length} 字）',
          const <String>['name']);
    }
    final String description = _string(
            root['description'], const <String>['description'], '描述 description')
        .trim();
    if (description.length > 500) {
      _failAt('描述 description 最多 500 字（现在 ${description.length} 字）',
          const <String>['description']);
    }
    final MergedPalette palette =
        _palette(root['palette'], const <String>['palette'], '配色 palette');
    ({MergedPalette light, MergedPalette dark})? dual;
    if (root['dual'] != null) {
      final Map<dynamic, dynamic> dualMap =
          _map(root['dual'], const <String>['dual'], '双套 dual');
      _onlyKeys(dualMap, const <String>{'light', 'dark'},
          const <String>['dual']);
      dual = (
        // null light = the headline palette (current encoding);
        // an explicit light palette (older documents) is kept
        // only when it matches palette — palette is the field
        // the user sees first, so it wins a disagreement.
        light: palette,
        dark: _palette(
            dualMap['dark'], const <String>['dual', 'dark'], '深色套'),
      );
      if (dualMap['light'] != null) {
        // Validate the explicit copy's shape/colours even
        // though palette wins, so a typo there still reports.
        _palette(dualMap['light'], const <String>['dual', 'light'], '浅色套');
      }
    }

    final Map<dynamic, dynamic> components = _map(
        root['components'], const <String>['components'], '组件 components');
    _onlyKeys(
        components,
        const <String>{
          'navigationStyle',
          'floatingNavigation',
          'glassNavigation',
          'navigationOpacity',
          'layout',
          'hero',
          'heroHeight',
          'gridColumns',
        },
        const <String>['components']);
    String? navigationStyle;
    if (components['navigationStyle'] != null) {
      final String style = _string(components['navigationStyle'],
          const <String>['components', 'navigationStyle'], '底栏样式');
      if (BottomNavStyle.isRemovedId(style)) {
        // A theme saved while 俄罗斯轮盘/墨滴 existed declares a
        // preset that no longer ships: migrate to “不声明”
        // instead of rejecting the whole code document. A typo
        // still fails below.
        navigationStyle = null;
      } else if (BottomNavStyle.normalizeDeclaredId(style) == null) {
        // Well-formed custom-copy ids are accepted (the copy
        // resolves against imported definitions at apply
        // time); only malformed ids fail here.
        _failAt(
            '底栏样式 navigationStyle 只能是 null（不声明）、'
            '底栏形态 id（${BottomNavStyle.values.map((BottomNavStyle s) => s.id).join(' / ')}）'
            '或已导入副本的 id（现在是「$style」）',
            const <String>['components', 'navigationStyle']);
      } else {
        navigationStyle = style;
      }
    }
    final bool floatingNavigation = _bool(components['floatingNavigation'],
        const <String>['components', 'floatingNavigation'], '悬浮导航');
    final bool glassNavigation = _bool(components['glassNavigation'],
        const <String>['components', 'glassNavigation'], '玻璃导航');
    final double navigationOpacity = _number(
        components['navigationOpacity'],
        const <String>['components', 'navigationOpacity'],
        '底栏透明度 navigationOpacity',
        0,
        1);
    final String layout = _enum(
        components['layout'],
        const <String>['components', 'layout'],
        '布局 layout',
        const <String>['posters', 'landscape', 'compact']);
    final bool hero = _bool(
        components['hero'], const <String>['components', 'hero'], '轮播 hero');
    final double heroHeight = _number(components['heroHeight'],
        const <String>['components', 'heroHeight'], '主视觉高度 heroHeight', 0, 1000);
    final int gridColumns = _integer(components['gridColumns'],
        const <String>['components', 'gridColumns'], '网格列数 gridColumns', 1, 8);

    final Map<dynamic, dynamic> card =
        _map(root['card'], const <String>['card'], '卡片 card');
    _onlyKeys(card, const <String>{'cardRadius', 'cardShadow'},
        const <String>['card']);
    final double cardRadius = _number(card['cardRadius'],
        const <String>['card', 'cardRadius'], '卡片圆角 cardRadius', 0, 200);
    final double cardShadow = _number(card['cardShadow'],
        const <String>['card', 'cardShadow'], '卡片阴影 cardShadow', 0, 32);

    final Map<dynamic, dynamic> chip =
        _map(root['chip'], const <String>['chip'], 'chip');
    _onlyKeys(chip, const <String>{'chipShape'}, const <String>['chip']);
    final String chipShape = _enum(
        chip['chipShape'],
        const <String>['chip', 'chipShape'],
        'chip 形状 chipShape',
        const <String>['auto', 'pill', 'rounded', 'square']);

    final Map<dynamic, dynamic> font =
        _map(root['font'], const <String>['font'], '字体 font');
    _onlyKeys(font, const <String>{'titleFont', 'fontName'},
        const <String>['font']);
    final String titleFont = _string(
        font['titleFont'], const <String>['font', 'titleFont'], '标题字体');
    final bool userFont = titleFont.startsWith('userfont-') &&
        RegExp(r'^userfont-[A-Za-z0-9_-]+$').hasMatch(titleFont);
    if (!userFont &&
        !const <String>['sans', 'serif', 'wenkai', 'mono']
            .contains(titleFont)) {
      _failAt(
          '标题字体 titleFont 只能是 sans / serif / wenkai / mono，'
          '或导入字体的 userfont-…（现在是「$titleFont」）',
          const <String>['font', 'titleFont']);
    }
    final String fontName = _string(
        font['fontName'], const <String>['font', 'fontName'], '字体名 fontName');
    if (!userFont && fontName.isNotEmpty) {
      _failAt('fontName 只对导入字体（userfont-…）有效，内置字体请留空',
          const <String>['font', 'fontName']);
    }

    final Map<dynamic, dynamic> fineTune =
        _map(root['fineTune'], const <String>['fineTune'], '细调 fineTune');
    _onlyKeys(fineTune, const <String>{'fontScale', 'spacingScale'},
        const <String>['fineTune']);
    final double fontScale = _number(fineTune['fontScale'],
        const <String>['fineTune', 'fontScale'], '字号 fontScale', 0.5, 2);
    final double spacingScale = _number(
        fineTune['spacingScale'],
        const <String>['fineTune', 'spacingScale'],
        '间距 spacingScale',
        0.3,
        3);

    final Map<dynamic, dynamic> structure = _map(
        root['structure'], const <String>['structure'], '结构 structure');
    _onlyKeys(
        structure,
        const <String>{'type', 'templateId', 'custom', 'source'},
        const <String>['structure']);
    final String type = _enum(
        structure['type'],
        const <String>['structure', 'type'],
        '结构类型 type',
        const <String>['default', 'custom', 'template', 'code']);
    String? templateId;
    if (structure['templateId'] != null) {
      templateId = _string(structure['templateId'],
          const <String>['structure', 'templateId'], '模板 id templateId');
    }
    if (type == 'template') {
      if (templateId == null || templateId.isEmpty) {
        _failAt('type 为 template 时 templateId 必须填模板 id',
            const <String>['structure', 'templateId']);
      }
      if (knownTemplateIds != null &&
          !knownTemplateIds!.contains(templateId)) {
        _failAt('模板「$templateId」不存在（templateId 要填主题结构里的 id）',
            const <String>['structure', 'templateId']);
      }
    } else if (templateId != null) {
      _failAt('type 不是 template 时 templateId 要填 null',
          const <String>['structure', 'templateId']);
    }

    final CustomHomeDefinition custom = _custom(structure['custom']);
    final String? source = _source(structure['source'], type);

    return ThemeCodeDefinition(
      custom: custom,
      source: source,
      params: MergedThemeParams(
        name: name,
        description: description,
        structureId: switch (type) {
          'default' => '',
          'custom' => 'custom',
          'code' => 'code',
          _ => templateId!,
        },
        // Headline palette is the light set when dual. If the
        // user edited the headline palette in code without
        // touching dual.light, that edit is the new light set
        // — it used to be silently dropped in favour of
        // dual.light.
        palette: palette,
        titleFont: titleFont,
        layout: layout,
        hero: hero,
        heroHeight: heroHeight,
        gridColumns: gridColumns,
        cardRadius: cardRadius,
        floatingNavigation: floatingNavigation,
        glassNavigation: glassNavigation,
        navigationOpacity: navigationOpacity,
        navigationStyle: navigationStyle,
        customJson: custom.encode(),
        dualJson: dual == null
            ? ''
            : dualPalettesToJson(dual.light, dual.dark),
        fineJson: fineTuneToJson(ThemeFineTune(
          cardShadow: cardShadow,
          fontScale: fontScale,
          spacingScale: spacingScale,
          chipShape: chipShape,
        )),
        fontName: userFont ? fontName : '',
      ),
    );
  }

  CustomHomeDefinition _custom(Object? value) {
    const List<String> path = <String>['structure', 'custom'];
    final Map<dynamic, dynamic> map = _map(value, path, '自定义拼版 custom');
    _onlyKeys(
        map,
        const <String>{
          'sections',
          'posterShape',
          'posterColumns',
          'posterRatio',
        },
        path);
    final Object? rawSections = map['sections'];
    if (rawSections is! List) {
      _failAt('拼版区块 sections 必须是数组', const <String>[...path, 'sections']);
    }
    final List<CustomHomeSection> sections = <CustomHomeSection>[];
    final Set<String> seen = <String>{};
    for (final Object? item in rawSections) {
      final Map<dynamic, dynamic> section =
          _map(item, const <String>[...path, 'sections'], '拼版区块');
      _onlyKeys(section, const <String>{'id', 'on'},
          const <String>[...path, 'sections']);
      final String id = _string(section['id'],
          const <String>[...path, 'sections'], '区块 id');
      if (!CustomHomeDefinition.sectionCatalog
          .any(((String, String) e) => e.$1 == id)) {
        _failAt(
            '未知区块「$id」（只能是 '
            '${CustomHomeDefinition.sectionCatalog.map(((String, String) e) => e.$1).join(' / ')}）',
            const <String>[...path, 'sections']);
      }
      if (!seen.add(id)) {
        _failAt('区块「$id」重复了', const <String>[...path, 'sections']);
      }
      sections.add(CustomHomeSection(
          id,
          _bool(section['on'], const <String>[...path, 'sections'],
              '区块开关 on')));
    }
    final List<String> missing = <String>[
      for (final (String id, String _) in CustomHomeDefinition.sectionCatalog)
        if (!seen.contains(id)) id,
    ];
    if (missing.isNotEmpty) {
      _failAt('拼版区块不完整，缺少 ${missing.join('、')}（8 个区块都要列，关掉的填 "on": false）',
          const <String>[...path, 'sections']);
    }
    final String posterShape = _enum(
        map['posterShape'],
        const <String>[...path, 'posterShape'],
        '海报形状 posterShape',
        <String>[
          for (final (String id, String _) in CustomHomeDefinition.shapeCatalog)
            id,
        ]);
    final int posterColumns = _integer(map['posterColumns'],
        const <String>[...path, 'posterColumns'], '海报列数 posterColumns', 0, 5);
    final String posterRatio = _enum(
        map['posterRatio'],
        const <String>[...path, 'posterRatio'],
        '海报比例 posterRatio',
        <String>[
          for (final (String id, String _) in CustomHomeDefinition.ratioCatalog)
            id,
        ]);
    return CustomHomeDefinition(
      sections: sections,
      posterShape: posterShape,
      posterColumns: posterColumns,
      posterRatio: posterRatio,
    );
  }

  String? _source(Object? value, String type) {
    const List<String> path = <String>['structure', 'source'];
    String? segment = segmentText;
    if (segment != null) {
      // Drop the no-source placeholder and the one trailing
      // newline the encoder adds, so an untouched document
      // round-trips byte-identical.
      if (segment.trim() == _themeCodeNoSourcePlaceholder) {
        segment = '';
      } else if (segment.endsWith('\n')) {
        segment = segment.substring(0, segment.length - 1);
      }
      if (segment.trim().isEmpty) segment = null;
    }
    final String? source;
    if (value == null) {
      // Code written under the marker is the source even when
      // the field still says null.
      source = segment;
    } else if (value == themeCodeSourceRef) {
      if (segmentText == null) {
        _failAt('source 是 "@rfw" 但文档里没有「$themeCodeSourceMarker」源码段',
            path);
      }
      source = segment;
    } else if (value is String) {
      if (segment != null) {
        _failAt('源码只能放一处：source 字段已是源码文本，源码段里就不要再写', path);
      }
      source = value.trim().isEmpty ? null : value;
    } else {
      _failAt('source 必须是 null、"@rfw" 或源码字符串', path);
    }
    if (type == 'code' && source == null) {
      _failAt('type 为 code 时源码段不能为空（在标记行下面写 RFW 源码）', path);
    }
    return source;
  }
}

/// 1-based document line where the RFW segment of a code
/// document starts (the line under [themeCodeSourceMarker]),
/// or 0 when the document has no segment. Lets the code editor
/// report RFW errors at their document line.
int themeCodeSegmentStartLine(String text) {
  final List<String> lines = text.split('\n');
  for (int i = 0; i < lines.length; i++) {
    if (lines[i].trim() == themeCodeSourceMarker) return i + 2;
  }
  return 0;
}
