import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

/// The bottom-navigation styles: the seven presets of the
/// 「底部导航栏」 settings page (see bottom_nav_style_page.dart).
/// Every preset is a real geometry/layout variant, not a tint:
/// each resolves to a [BottomNavStyleSpec] (bar height, icon size,
/// label mode, selection-pill mode, glass/opaque path, separate
/// buttons, split quick action) that [GlassBottomBar] renders.
///
/// Style ids are the stable wire form: they are persisted for the
/// manual choice (ui_config `bottom_nav_style`) and are the value
/// of the theme meta key `navigationStyle` (see
/// [HomeThemeEntry.barStyle] in home_theme.dart). Unknown ids parse
/// to null, never to a fallback style, so a typo in a theme file
/// leaves the bar alone instead of silently restyling it.
enum BottomNavStyle {
  classic('classic', '经典磨砂', '柔和磨砂与熟悉的图文排列'),
  liquid('liquid', '液态玻璃', '通透胶囊与流动选中镜片'),
  simple('simple', '简洁通栏', '干净底色，清晰直接'),
  compact('compact', '紧凑悬浮', '轻巧图标，给内容更多空间'),
  labels('labels', '标签展开', '选中时展开当前页面名称'),
  separate('separate', '分离按钮', '各自独立的圆润入口'),
  split('split', '分体导航', '主导航与独立快捷操作');

  const BottomNavStyle(this.id, this.displayName, this.description);

  /// Stable wire id (persisted + theme-meta value).
  final String id;

  /// Picker card title.
  final String displayName;

  /// Picker card one-line description (the reference page's copy).
  final String description;

  static BottomNavStyle? fromId(String? id) {
    if (id == null || id.isEmpty) return null;
    for (final BottomNavStyle style in BottomNavStyle.values) {
      if (style.id == id) return style;
    }
    return null;
  }

  /// The geometry/layout parameters this preset renders with.
  BottomNavStyleSpec get spec => switch (this) {
        // The existing bar, unchanged: 64dp floating capsule,
        // sliding selection pill, icon + label on every item.
        BottomNavStyle.classic => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.sliding,
          ),
        // Same capsule, but the glass render path is forced (see
        // [BottomNavStyleSpec.forceGlass]): a more transparent tint,
        // a minimum blur and a stronger lens, with an accent-tinted
        // pill instead of the silver-gray one.
        BottomNavStyle.liquid => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.sliding,
            forceGlass: true,
          ),
        // Edge-to-edge square strip over the gesture inset, solid
        // surface (no blur), no pill: the selection is the accent
        // icon/label plus a short accent underline.
        BottomNavStyle.simple => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            forceOpaque: true,
          ),
        // A smaller floating capsule: 52dp tall, 20dp icons, no
        // labels, smaller sliding pill.
        BottomNavStyle.compact => const BottomNavStyleSpec(
            barHeight: 52,
            iconSize: 20,
            labelMode: BottomNavLabelMode.none,
            pillMode: BottomNavPillMode.sliding,
            pillHeight: 40,
            pillMinWidth: 36,
            pillMaxWidth: 52,
          ),
        // No shared pill: the selected item draws its own expanded
        // pill (icon + page name, twice the flex of the others)
        // while the rest stay icon-only.
        BottomNavStyle.labels => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.selectedOnly,
            pillMode: BottomNavPillMode.inlineExpanded,
          ),
        // No shared capsule at all: every item is its own rounded
        // button (selected = accent-tinted, the rest = bar surface),
        // solid, no drag, no shared pill.
        BottomNavStyle.separate => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            forceOpaque: true,
            separateButtons: true,
          ),
        // The classic capsule (icons only, sliding pill) plus a
        // standalone circular quick action beside it (search, via
        // the shell host's B11 openSearch — the same call the home
        // search pill uses).
        BottomNavStyle.split => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.none,
            pillMode: BottomNavPillMode.sliding,
            splitQuickAction: true,
          ),
      };
}

/// Which items show their text label.
enum BottomNavLabelMode {
  /// Every item: icon above its label (the classic layout).
  all,

  /// Only the selected item shows its label.
  selectedOnly,

  /// Icons only.
  none,
}

/// How the selection is drawn.
enum BottomNavPillMode {
  /// One pill shared by taps and bar drags, sliding in tab-index
  /// units (the existing behaviour).
  sliding,

  /// No shared pill: the selected cell draws its own expanded
  /// pill background (the 标签展开 layout).
  inlineExpanded,

  /// No pill background at all (the selection is carried by the
  /// accent colour, and by an underline for 简洁通栏).
  none,
}

/// The geometry/layout parameters of one [BottomNavStyle].
class BottomNavStyleSpec {
  const BottomNavStyleSpec({
    required this.barHeight,
    required this.iconSize,
    required this.labelMode,
    required this.pillMode,
    this.pillHeight = 48,
    this.pillMinWidth = 40,
    this.pillMaxWidth = 60,
    this.forceOpaque = false,
    this.forceGlass = false,
    this.separateButtons = false,
    this.splitQuickAction = false,
  });

  /// Height of the bar's content row (64dp classic, 52dp compact).
  final double barHeight;

  /// Item icon size (22dp, 20dp compact).
  final double iconSize;

  final BottomNavLabelMode labelMode;
  final BottomNavPillMode pillMode;

  /// Sliding-pill size (sliding styles only).
  final double pillHeight;
  final double pillMinWidth;
  final double pillMaxWidth;

  /// Render the opaque path even when liquid glass is on
  /// (简洁通栏 / 分离按钮: a clean solid surface, no blur).
  final bool forceOpaque;

  /// Render the glass path even when liquid glass is off, with a
  /// more transparent tint, a minimum blur and a stronger lens
  /// (液态玻璃: the preset itself is the opt-in to glass for the
  /// bar; the global 液态玻璃 switch still governs the
  /// classic bar and every other glass surface).
  final bool forceGlass;

  /// No shared capsule: each item is its own button.
  final bool separateButtons;

  /// A standalone circular quick action beside the capsule.
  final bool splitQuickAction;
}

// ---------------------------------------------------------------------------
// Effective-style resolution + persistence
//
// Priority (the rule the settings page also states in one line):
//   1. the manual pick wins from the moment the user taps it;
//   2. applying a theme that declares a style (barStyle != null)
//      overrides the manual pick;
//   3. applying a theme that declares no style leaves the current
//      (manual, or classic) style untouched;
//   4. a fresh install with no manual pick and no declaring theme
//      is 经典磨砂.
// In other words the manual pick stays effective until a
// *declaring* theme is applied — a non-declaring theme never
// resets it. The shell host ([ShellGlassBarHost]) calls
// [applyTheme] whenever homeThemeId changes (including at
// startup, after main() awaited [loadBottomNavStyle]); the
// settings page calls [pickManual]. Both recompute [effective],
// so a switch applies instantly with no restart or re-entry.
// ---------------------------------------------------------------------------

/// The live bottom-nav style controller. One instance for the
/// isolate (see [bottomNavStyleController]).
class BottomNavStyleController {
  BottomNavStyle? _manual;
  BottomNavStyle? _themeStyle;
  bool _manualWins = false;

  /// The style the shell bar renders right now. The shell host
  /// listens to this; the settings page reads it for the selected
  /// card and the summary row.
  final ValueNotifier<BottomNavStyle> effective =
      ValueNotifier<BottomNavStyle>(BottomNavStyle.classic);

  /// The user's manual pick, or null when never picked (fresh
  /// install). The settings page shows it alongside the
  /// effective style when a theme is currently overriding it.
  BottomNavStyle? get manualStyle => _manual;

  /// The style the current theme declares, or null when the
  /// theme carries no navigation style.
  BottomNavStyle? get themeStyle => _themeStyle;

  /// Loads the persisted manual pick from the host. Never throws.
  Future<void> load() async {
    try {
      final String? id = await _channel.invokeMethod<String>(
          'getBottomNavStyle');
      _manual = BottomNavStyle.fromId(id);
    } catch (_) {
      // Keep the default when the host cannot answer.
    }
    _recompute();
  }

  /// Applies a theme's declared style (null = the theme declares
  /// none). A declaring theme clears the manual win; a
  /// non-declaring theme leaves [_manualWins] exactly as it was,
  /// so the manual pick (or classic) survives the theme change.
  void applyTheme(BottomNavStyle? themeStyle) {
    _themeStyle = themeStyle;
    if (themeStyle != null) _manualWins = false;
    _recompute();
  }

  /// The user picked a preset on the settings page: it wins
  /// immediately (even over a declaring theme) and persists, until
  /// the next declaring theme is applied.
  Future<void> pickManual(BottomNavStyle style) async {
    _manual = style;
    _manualWins = true;
    _recompute();
    try {
      await _channel.invokeMethod<void>(
          'setBottomNavStyle', style.id);
    } catch (_) {
      // The notifier already applied the change for this session.
    }
  }

  void _recompute() {
    effective.value = (_manualWins && _manual != null)
        ? _manual!
        : (_themeStyle ?? _manual ?? BottomNavStyle.classic);
  }
}

/// The isolate's style controller.
final BottomNavStyleController bottomNavStyleController =
    BottomNavStyleController();

const MethodChannel _channel =
    MethodChannel('com.github.maoyingshi.osc.tv/ui_config');

/// Loads the persisted manual pick before the first frame (called
/// from main(), next to loadHomeThemeId). Never throws.
Future<void> loadBottomNavStyle() async {
  await bottomNavStyleController.load();
}
