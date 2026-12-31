import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

/// The bottom-navigation styles: the presets of the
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
  separate('separate', '分离按钮', '各自独立的正圆入口'),
  split('split', '分体导航', '主导航与独立快捷操作'),
  island('island', '悬浮窄岛', '收窄的悬浮岛，只留图标'),
  bump('bump', '凸起圆钮', '选中项升起成圆钮，保留'),
  notch('notch', '选中凹口', '选中项沉入顶边凹口'),
  wave('wave', '波浪浮岛', '顶边波峰跟随选中，选中浮起'),
  stack('stack', '层叠卡片', '卡片叠放，选中抽出抬高'),
  stretch('stretch', '伸缩标签', '选中展开成宽胶囊带标签'),
  floatYield('float', '浮岛让位', '选中升起圆钮，顶边让位'),
  elastic('elastic', '弹线落点', '底部弹线，落点跟随选中'),
  drawer('drawer', '抽屉书签', '彩色书签抽出抬高'),
  flat('flat', '贴底通栏', '贴底无浮起，选中像日历翻页'),
  dualClassic('dualClassic', '分岛圆钮', '完整栏面，选中圆钮收在栏内'),
  dual('dual', '分岛', '滑到哪里，栏面从哪里断开'),
  crescent('crescent', '圆弧桥', '整栏拱成圆弧桥，选中随桥面升起'),
  lens('lens', '透镜浮岛', '透明透镜浮起放大，图文在镜内'),
  film('film', '胶片齿孔', '黑胶片齿孔，选中是画面框'),
  neon('neon', '霓虹描边', '深底霓虹光圈，每项一种颜色'),
  sideDock('sideDock', '侧边竖坞', '底栏挪到右侧竖排'),
  groove('groove', '凹槽滑轨', '旋钮在槽里滑'),
  capsuleString('capsuleString', '独立胶囊串', '每格一颗胶囊'),
  ribbon('ribbon', '垂带书签', '选中垂下一条带'),
  origami('origami', '折纸底栏', '两端向内折起'),
  dots('dots', '圆点指示', '无栏面，圆点变胶囊'),
  zipper('zipper', '拉链', '双排齿咬合横贯，竖胶囊拉链头带拉环，拖动开合'),
  domino('domino', '多米诺', '骨牌逐格，选中倾倒抬起'),
  curtain('curtain', '剧场幕布', '红幕金边，选中在聚光灯下'),
  fan('fan', '折扇', '扇骨展开，选中扇面高亮'),
  pillCabin('pillCabin', '悬浮药丸舱', '居中悬浮长药丸，选中滑动放大显名称'),
  doubleDrawer('doubleDrawer', '双层抽屉', '上层选中大图标，下层小图标点选切换'),
  arcDock('arcDock', '弧形码头', '图标沿大弧排布，选中升弧顶发光'),
  magnetTrack('magnetTrack', '磁吸轨道', '细轨道横贯，滑块拖动跟随松手吸附'),
  cardFan('cardFan', '卡片扇', '小卡片牌扇展开，选中抽出升高倾斜'),
  waveBuoy('waveBuoy', '波浪浮标', '图标浮在波浪线，选中波峰托起'),
  minimalTicks('minimalTicks', '极简刻度', '无栏面透壁纸，选中刻度变长带名称'),
  capsuleStagger('capsuleStagger', '错落胶囊串', '胶囊高低错落，选中拉长显名称');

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

  /// Preset ids shipped once and since removed （俄罗斯轮盘
  /// turntable, 墨滴相连 ink). Stored picks and theme declarations
  /// naming them must migrate, never hard-fail validation: a
  /// manual pick falls back to 经典磨砂 (see
  /// [BottomNavStyleController.load]) and a theme declaration
  /// becomes “不声明” (see [normalizeDeclaredId]), matching how
  /// the removal itself behaved on device.
  static const Set<String> removedIds = <String>{'turntable', 'ink'};

  static bool isRemovedId(String? id) => removedIds.contains(id);

  /// A theme's declared style id, migrated: removed presets
  /// declare nothing (null) instead of overriding the manual
  /// pick with a fallback; live ids pass through; unknown ids
  /// also become null here — strict validation (theme code
  /// documents) checks [isRemovedId] separately so a typo there
  /// still reports instead of silently dropping the declaration.
  static String? normalizeDeclaredId(String? id) =>
      fromId(id)?.id;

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
        // [BottomNavStyleSpec.forceGlass]): a more transparent tint
        // and an accent-tinted pill instead of the silver-gray one.
        // Blur/distortion/translucency still come from the user's
        // liquid-glass parameters, unclamped.
        BottomNavStyle.liquid => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.sliding,
            forceGlass: true,
          ),
        // Edge-to-edge square strip over the gesture inset, no
        // pill: the selection is the accent icon/label plus a
        // short accent underline. The face follows the liquid-
        // glass switch like every preset (glass on = blurred
        // tint, off = solid surface).
        BottomNavStyle.simple => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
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
        // No shared capsule at all: every item is its own circle
        // (selected = accent-tinted, the rest = bar surface),
        // each circle glass or solid with the liquid-glass
        // switch, no shared pill.
        BottomNavStyle.separate => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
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
        BottomNavStyle.island => const BottomNavStyleSpec(
            barHeight: 56,
            iconSize: 21,
            labelMode: BottomNavLabelMode.none,
            pillMode: BottomNavPillMode.sliding,
            pillHeight: 42,
            pillMinWidth: 38,
            pillMaxWidth: 54,
            shape: BottomNavShape.island,
            widthFactor: 0.8,
          ),
        BottomNavStyle.bump => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.bump,
          ),
        BottomNavStyle.notch => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.notch,
          ),
        BottomNavStyle.wave => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.wave,
          ),
        BottomNavStyle.stack => const BottomNavStyleSpec(
            barHeight: 64,
            iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.stack,
          ),
        BottomNavStyle.stretch => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.stretch),
        BottomNavStyle.floatYield => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.floatYield),
        BottomNavStyle.elastic => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.elastic),
        BottomNavStyle.drawer => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.drawer),
        BottomNavStyle.flat => const BottomNavStyleSpec(
            barHeight: 60, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none),
        BottomNavStyle.dualClassic => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.dualClassic),
        BottomNavStyle.dual => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.dual),
        BottomNavStyle.crescent => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.crescent),
        BottomNavStyle.lens => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.lens),
        BottomNavStyle.film => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.film),
        BottomNavStyle.neon => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.neon),
        // Side dock overflows upward from the 64dp slot (its
        // container grows to keep the overflow tappable); dots
        // needs 68dp for circle + dot row.
        BottomNavStyle.sideDock => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.sideDock),
        BottomNavStyle.groove => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.groove),
        BottomNavStyle.capsuleString => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.capsuleString),
        BottomNavStyle.ribbon => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.ribbon),
        BottomNavStyle.origami => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.origami),
        BottomNavStyle.dots => const BottomNavStyleSpec(
            barHeight: 68, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.dots),
        BottomNavStyle.zipper => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.zipper),
        BottomNavStyle.domino => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.domino),
        BottomNavStyle.curtain => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.curtain),
        BottomNavStyle.fan => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.fan),
        BottomNavStyle.pillCabin => const BottomNavStyleSpec(
            barHeight: 60, iconSize: 22,
            labelMode: BottomNavLabelMode.selectedOnly,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.pillCabin),
        BottomNavStyle.doubleDrawer => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 20,
            labelMode: BottomNavLabelMode.none,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.doubleDrawer),
        BottomNavStyle.arcDock => const BottomNavStyleSpec(
            barHeight: 68, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.arcDock),
        BottomNavStyle.magnetTrack => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.magnetTrack),
        BottomNavStyle.cardFan => const BottomNavStyleSpec(
            barHeight: 68, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.cardFan),
        BottomNavStyle.waveBuoy => const BottomNavStyleSpec(
            barHeight: 68, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.waveBuoy),
        BottomNavStyle.minimalTicks => const BottomNavStyleSpec(
            barHeight: 60, iconSize: 22,
            labelMode: BottomNavLabelMode.selectedOnly,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.minimalTicks),
        BottomNavStyle.capsuleStagger => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.selectedOnly,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.capsuleStagger),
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

/// Bar silhouette family. Shaped presets draw their own outline
/// and a selected adornment that follows the drag position.
enum BottomNavShape { capsule, island, bump, notch, wave, stack, stretch, floatYield, elastic, drawer, dual, dualClassic, crescent, lens, film, neon, sideDock, groove, capsuleString, ribbon, origami, dots, zipper, domino, curtain, fan, pillCabin, doubleDrawer, arcDock, magnetTrack, cardFan, waveBuoy, minimalTicks, capsuleStagger }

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
    this.forceGlass = false,
    this.separateButtons = false,
    this.splitQuickAction = false,
    this.shape = BottomNavShape.capsule,
    this.widthFactor = 1,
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

  /// Render the glass path even when liquid glass is off, with a
  /// more transparent tint (液态玻璃: the preset itself is the
  /// opt-in to glass for the bar; the global 液态玻璃 switch
  /// still governs the classic bar and every other glass
  /// surface).
  final bool forceGlass;

  /// No shared capsule: each item is its own button.
  final bool separateButtons;

  /// A standalone circular quick action beside the capsule.
  final bool splitQuickAction;
  final BottomNavShape shape;
  final double widthFactor;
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

  /// Identity (structure id + declared style) of the theme
  /// that was active when the user last picked manually, and of
  /// the theme most recently applied. Both persist with the pick:
  /// _manualWins used to live only in memory, so an isolate
  /// rebuild (cold start, or the short-drama goHome path finishing
  /// the buried home C1 and recreating the engine) replayed the
  /// same declaring theme through applyTheme and silently
  /// overrode the manual pick — the bar changed style on return
  /// to home. Replaying the *same* theme key must not clear the
  /// win; applying a *different* declaring theme still does.
  String _pickThemeKey = '';
  String _currentThemeKey = '';

  /// True once a *different* theme key has been applied since
  /// the manual pick. Replaying the pick theme itself (cold
  /// start, short-drama return) keeps the win, but switching
  /// away and back is a fresh application of its declaration
  /// and must override again — key equality alone could not
  /// tell the two apart. Persisted with the pick so leaving
  /// the pick theme, dying, and returning still counts.
  bool _leftPickTheme = false;

  /// Last stored form this controller read or wrote. A reload
  /// (route switch / resume) that finds the same stored value
  /// must not reset the departure tracking above; a changed
  /// value means an external writer (backup restore) replaced
  /// the pick, so it is adopted wholesale.
  String? _lastStored;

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
  /// Stored form: `id`, or `id\nwins\nthemeKey[\nleft]` (wins/left
  /// '1'/'0'); a bare id is a pre-fix pick and keeps the old
  /// behaviour (theme declaration wins on the next apply).
  /// Reloading an unchanged stored value is a no-op for the
  /// departure tracking; a changed value (backup restore while
  /// this isolate lived) replaces the pick and re-arms the
  /// replay guard, so the restored theme's first apply cannot
  /// be mistaken for switching away and back.
  Future<void> load() async {
    try {
      final String? stored = await _channel.invokeMethod<String>(
          'getBottomNavStyle');
      if (stored != null && stored == _lastStored) {
        _recompute();
        return;
      }
      _lastStored = stored;
      final List<String> parts = (stored ?? '').split('\n');
      _manual = BottomNavStyle.fromId(parts.first) ??
          (BottomNavStyle.isRemovedId(parts.first)
              ? BottomNavStyle.classic
              : null);
      _manualWins = parts.length > 1 && parts[1] == '1';
      _pickThemeKey = parts.length > 2 ? parts[2] : '';
      _leftPickTheme = parts.length > 3 && parts[3] == '1';
      _currentThemeKey = '';
    } catch (_) {
      // Keep the default when the host cannot answer.
    }
    _recompute();
  }

  Future<void> _persist() async {
    final BottomNavStyle? manual = _manual;
    if (manual == null) return;
    final String stored =
        '${manual.id}\n${_manualWins ? '1' : '0'}\n$_pickThemeKey'
        '\n${_leftPickTheme ? '1' : '0'}';
    _lastStored = stored;
    try {
      await _channel.invokeMethod<void>('setBottomNavStyle', stored);
    } catch (_) {
      // The notifier already applied the change for this session.
    }
  }

  /// Whether [themeKey] names the theme the pick was made
  /// under, accepting the pre-2026.12.30-4 key form
  /// (`homeId|mergedId|declaredId`): the declaration identity
  /// no longer carries the merged record id (a colour-only
  /// change must not top the pick), and a pick stored under
  /// the old form must not lose its win to the format change
  /// itself on the first apply after upgrade. The old form is
  /// only trusted while its declared style still matches.
  bool _isPickTheme(String themeKey, BottomNavStyle? themeStyle) {
    if (themeKey == _pickThemeKey) return true;
    final List<String> old = _pickThemeKey.split('|');
    if (old.length != 3 || themeStyle == null || old[2] != themeStyle.id) {
      return false;
    }
    final int bar = themeKey.indexOf('|');
    if (bar < 0 || themeKey.contains('|', bar + 1)) return false;
    final String structure = themeKey.substring(0, bar);
    // Catalog/palette picks stored the structure itself as the
    // home id; a user record stored its materialized source id
    // there and the record id in the middle, neither of which
    // equals the structure ref the new key carries.
    return old[0] == structure || old[1].startsWith('user-');
  }

  /// Applies a theme's declared style (null = the theme declares
  /// none). A declaring theme clears the manual win — including
  /// the pick theme itself when the user has switched away and
  /// back since picking — while replaying the pick theme
  /// (cold start, short-drama return, restore reload) and
  /// non-declaring themes leave the win exactly as it was.
  void applyTheme(BottomNavStyle? themeStyle, [String themeKey = '']) {
    _themeStyle = themeStyle;
    final bool isPickTheme = _isPickTheme(themeKey, themeStyle);
    if (isPickTheme && themeKey != _pickThemeKey) {
      // Migrate the stored key to the current form in place.
      _pickThemeKey = themeKey;
      if (_manual != null) _persist();
    }
    if (themeStyle != null &&
        _manualWins &&
        (!isPickTheme || _leftPickTheme)) {
      _manualWins = false;
      _leftPickTheme = !isPickTheme;
      // Fire-and-forget: the win is already cleared in memory;
      // persisting keeps a later rebuild from resurrecting it.
      _persist();
    } else if (!isPickTheme && !_leftPickTheme && _manualWins) {
      // Left the pick theme (a non-declaring theme, or a
      // declaring one handled above): remember it, persisted,
      // so returning to the pick theme re-declares even across
      // a process death in between.
      _leftPickTheme = true;
      _persist();
    }
    _currentThemeKey = themeKey;
    _recompute();
  }

  /// The user picked a preset on the settings page: it wins
  /// immediately (even over a declaring theme) and persists, until
  /// the next declaring theme is applied.
  Future<void> pickManual(BottomNavStyle style) async {
    _manual = style;
    _manualWins = true;
    _pickThemeKey = _currentThemeKey;
    _leftPickTheme = false;
    _recompute();
    await _persist();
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
