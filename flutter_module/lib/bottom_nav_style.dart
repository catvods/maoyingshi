import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import 'bottom_nav_draw.dart';
import 'bottom_nav_scene.dart';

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
  zipper('zipper', '拉链', '双排齿咬合横贯，横向金属拉片带拉环，拖动开合'),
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
  capsuleStagger('capsuleStagger', '错落胶囊串', '胶囊高低错落，选中拉长显名称'),
  conveyor('conveyor', '传送带轨道', '传送带滚轮转动，选中格被带走'),
  paperPlane('paperPlane', '纸飞机', '选中格乘纸飞机飞起，虚线航迹'),
  droplet('droplet', '液态水滴', '选中格被水滴包裹融合'),
  vinyl('vinyl', '旋转唱片', '选中格唱片转动，唱针落下'),
  trampoline('trampoline', '蹦床弹跳', '选中格在蹦床上弹起落下'),
  maglev('maglev', '磁悬浮列车', '选中格悬浮滑行，轨道发光'),
  scroll('scroll', '卷轴展开', '选中格卷轴展开，纸面显图文'),
  orbit('orbit', '星轨环绕', '选中格行星环绕，卫星绕行'),
  piano('piano', '钢琴键', '选中键按下发光，黑白键排布'),
  ferris('ferris', '摩天轮', '选中舱升到轮顶，轮盘转动'),
  lighthouse('lighthouse', '灯塔光束', '选中格灯塔光束扫过'),
  foldScreen('foldScreen', '折叠屏风', '选中格屏风三扇展开');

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

  /// The only presets shipped in the app body (2027-01-01):
  /// every other preset is an external definition the user
  /// imports (see [BottomNavPresetDef]); the enum stays as the
  /// render-kind registry the imported definitions name, so an
  /// imported 拉链 renders through the same shaped-bar code it
  /// always did. What left the body is the preset catalogue
  /// (names/descriptions/categories/spec values/selection and
  /// random pools), not the per-shape drawing code.
  static const Set<String> builtinIds = <String>{
    'classic',
    'liquid',
    'simple',
    'separate',
  };

  bool get isBuiltin => builtinIds.contains(id);

  /// A theme's declared style id, migrated: removed presets
  /// declare nothing (null) instead of overriding the manual
  /// pick with a fallback; live kind ids pass through; a
  /// custom copy's own id (a well-formed preset id that is not
  /// a kind) also passes through — the theme editor offers
  /// imported copies for declaration, and dropping their id
  /// here silently discarded the declaration on save. The
  /// controller resolves the id against imported definitions
  /// and falls back with the import prompt when it is missing,
  /// exactly like an unimported external preset. Malformed ids
  /// become null; strict validation (theme code documents)
  /// checks [isRemovedId] separately so a typo there still
  /// reports instead of silently dropping the declaration.
  static String? normalizeDeclaredId(String? id) {
    if (id == null || id.isEmpty || isRemovedId(id)) return null;
    if (fromId(id) != null) return id;
    return RegExp(r'^[A-Za-z0-9_-]{1,64}$').hasMatch(id) ? id : null;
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
        // 12 dynamic scene morphologies (2027-01-02): the
        // dedicated scene renderer (bottom_nav_scene.dart)
        // draws each silhouette/motion; definitions ship in
        // the external preset file like the other 37.
        BottomNavStyle.conveyor => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.conveyor),
        BottomNavStyle.paperPlane => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.paperPlane),
        BottomNavStyle.droplet => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.droplet),
        BottomNavStyle.vinyl => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.vinyl),
        BottomNavStyle.trampoline => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.trampoline),
        BottomNavStyle.maglev => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.maglev),
        BottomNavStyle.scroll => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.scroll),
        BottomNavStyle.orbit => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.orbit),
        BottomNavStyle.piano => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.piano),
        BottomNavStyle.ferris => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.ferris),
        BottomNavStyle.lighthouse => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.lighthouse),
        BottomNavStyle.foldScreen => const BottomNavStyleSpec(
            barHeight: 64, iconSize: 22,
            labelMode: BottomNavLabelMode.all,
            pillMode: BottomNavPillMode.none,
            shape: BottomNavShape.foldScreen),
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
enum BottomNavShape { capsule, island, bump, notch, wave, stack, stretch, floatYield, elastic, drawer, dual, dualClassic, crescent, lens, film, neon, sideDock, groove, capsuleString, ribbon, origami, dots, zipper, domino, curtain, fan, pillCabin, doubleDrawer, arcDock, magnetTrack, cardFan, waveBuoy, minimalTicks, capsuleStagger, conveyor, paperPlane, droplet, vinyl, trampoline, maglev, scroll, orbit, piano, ferris, lighthouse, foldScreen }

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
    this.params = const <String, Object?>{},
    this.drawProgram,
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

  /// Effective fine parameters （细参数） for this preset's kind:
  /// the kind's defaults (see [bottomNavParamsForKind]) merged
  /// with the definition's clamped overrides, plus any unknown
  /// keys preserved verbatim. The renderer reads them through
  /// [param]; a spec built without params (a bare kind spec)
  /// falls back to the renderer's historical constants, which
  /// are exactly the registry defaults, so nothing shifts.
  final Map<String, Object?> params;

  /// Draw program （绘图指令） carried by the definition, when
  /// present. Only kind "custom" (a morphology with no
  /// dedicated renderer) renders through the generic
  /// instruction renderer; every known kind always renders
  /// through its dedicated per-kind renderer (the
  /// 2027.01.01-3 drawing) and its draw is normalised to
  /// mode "legacy" at parse time — carried for round-trip,
  /// ignored for drawing. See bottom_nav_draw.dart.
  final BottomNavDrawProgram? drawProgram;

  /// One fine parameter as a double; [fallback] (the historical
  /// constant) when absent or not numeric. Values arriving via
  /// a definition were already clamped to the registry range
  /// at parse time; the clamp here only guards hand-built specs.
  double param(String key, double fallback) {
    final Object? v = params[key];
    return v is num ? v.toDouble() : fallback;
  }

  BottomNavStyleSpec withDrawProgram(BottomNavDrawProgram? program) =>
      BottomNavStyleSpec(
        barHeight: barHeight,
        iconSize: iconSize,
        labelMode: labelMode,
        pillMode: pillMode,
        pillHeight: pillHeight,
        pillMinWidth: pillMinWidth,
        pillMaxWidth: pillMaxWidth,
        forceGlass: forceGlass,
        separateButtons: separateButtons,
        splitQuickAction: splitQuickAction,
        shape: shape,
        widthFactor: widthFactor,
        params: params,
        drawProgram: program,
      );

  BottomNavStyleSpec withParams(Map<String, Object?> params) =>
      BottomNavStyleSpec(
        barHeight: barHeight,
        iconSize: iconSize,
        labelMode: labelMode,
        pillMode: pillMode,
        pillHeight: pillHeight,
        pillMinWidth: pillMinWidth,
        pillMaxWidth: pillMaxWidth,
        forceGlass: forceGlass,
        separateButtons: separateButtons,
        splitQuickAction: splitQuickAction,
        shape: shape,
        widthFactor: widthFactor,
        params: params,
        drawProgram: drawProgram,
      );
}



// ---------------------------------------------------------------------------
// Fine parameters （细参数， 2027-01-01)
//
// Every kind carries a small set of named numeric knobs beyond
// spec: tooth pitch/height for 拉链， wave amplitude/length for
// the wave family, tilt for 卡片扇/折纸/多米诺， arc depth for the
// arc family, capsule width/height/gap for the capsule family,
// knob diameter for the disc family, plus cornerRadius/labelGap
// nearly everywhere. The defaults below are the renderer's
// historical constants, so a definition without params (every
// pre-2027-01-01 import) renders exactly as before. Parsing a
// definition fills missing keys with these defaults, clamps
// out-of-range values into range (never crashes; the code
// editor reports what it clamped), rejects non-numeric values
// for known keys with a readable reason, and preserves unknown
// keys verbatim so a newer file round-trips through an older
// build without losing data. Editing a value in the code
// editor and saving drives the live bar and both previews
// (picker card + editor draft) from this same table.
// ---------------------------------------------------------------------------

/// One fine parameter of a kind: wire key, editor label,
/// default (the historical constant) and the clamp range.
class BottomNavParamDef {
  const BottomNavParamDef(
      this.key, this.label, this.defaultValue, this.min, this.max);
  final String key;
  final String label;
  final double defaultValue;
  final double min;
  final double max;
}

BottomNavParamDef _corner(double d) =>
    BottomNavParamDef('cornerRadius', '圆角', d, 0, 40);
const BottomNavParamDef _labelGap =
    BottomNavParamDef('labelGap', '图标与名称间距', 2, 0, 8);
BottomNavParamDef _knob(double d) =>
    BottomNavParamDef('knobDiameter', '圆钮直径', d, 30, 72);
BottomNavParamDef _capW(double d) =>
    BottomNavParamDef('capsuleWidth', '胶囊宽', d, 40, 120);
BottomNavParamDef _capH(double d) =>
    BottomNavParamDef('capsuleHeight', '胶囊高', d, 28, 60);

/// The fine parameters of one render kind, in editor order.
List<BottomNavParamDef> bottomNavParamsForKind(String kind) =>
    switch (kind) {
      'classic' || 'liquid' || 'labels' || 'split' => <BottomNavParamDef>[
          _corner(32),
          _labelGap,
          if (kind == 'labels')
            const BottomNavParamDef(
                'expandedPadding', '展开胶囊内边距', 10, 4, 20),
          if (kind == 'split')
            const BottomNavParamDef(
                'quickActionSize', '快捷圆钮直径', 56, 36, 72),
        ],
      'simple' => <BottomNavParamDef>[
          _corner(0),
          _labelGap,
          const BottomNavParamDef(
              'underlineThickness', '下划线粗细', 3, 1, 6),
        ],
      'compact' => <BottomNavParamDef>[_corner(26), _labelGap],
      'separate' => const <BottomNavParamDef>[
          BottomNavParamDef('circleGap', '圆钮间距', 6, 0, 16),
          BottomNavParamDef(
              'circleDiameterMax', '圆钮直径上限', 64, 40, 80),
          _labelGap,
        ],
      'island' => <BottomNavParamDef>[_corner(28), _labelGap],
      'bump' => <BottomNavParamDef>[_corner(28), _labelGap, _knob(56)],
      'notch' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          _knob(42),
          const BottomNavParamDef('arcDepth', '凹口弧深', 28, 12, 32),
        ],
      'wave' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          const BottomNavParamDef(
              'waveAmplitude', '波幅', 4.5, 0, 8),
          const BottomNavParamDef('waveLength', '波长', 72, 40, 140),
          _capW(88),
          _capH(38),
        ],
      'stack' => <BottomNavParamDef>[
          _corner(22),
          _labelGap,
          const BottomNavParamDef('cardWidth', '卡片宽', 62, 44, 80),
          const BottomNavParamDef('cardHeight', '卡片高', 62, 44, 76),
          const BottomNavParamDef('tiltAngle', '倾斜角度', -2, -12, 12),
        ],
      'stretch' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          _capW(84),
          _capH(46),
        ],
      'float' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          _knob(52),
          const BottomNavParamDef('arcDepth', '让位弧深', 25, 10, 32),
        ],
      'elastic' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          const BottomNavParamDef(
              'lineThickness', '弹线粗细', 2.5, 1, 6),
          const BottomNavParamDef('dotSize', '落点圆点直径', 7, 3, 14),
        ],
      'drawer' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          const BottomNavParamDef('tabWidth', '书签宽', 54, 38, 72),
          const BottomNavParamDef('tabHeight', '书签高', 66, 48, 84),
          const BottomNavParamDef('tabRadius', '书签顶圆角', 12, 0, 24),
        ],
      'flat' => <BottomNavParamDef>[
          _corner(0),
          _labelGap,
          const BottomNavParamDef('pageRadius', '日历页圆角', 10, 0, 24),
          const BottomNavParamDef(
              'flipDurationMs', '翻页时长毫秒', 700, 0, 1600),
        ],
      'dualClassic' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          _knob(42),
        ],
      'dual' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          _knob(48),
          const BottomNavParamDef('gapHalf', '断口半宽', 27, 18, 36),
        ],
      'crescent' => <BottomNavParamDef>[
          _corner(18),
          _labelGap,
          const BottomNavParamDef('arcDepth', '桥拱弧高', 30, 10, 44),
        ],
      'lens' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          _knob(58),
          const BottomNavParamDef('lensBlur', '透镜模糊', 6, 0, 16),
        ],
      'film' => <BottomNavParamDef>[
          _corner(14),
          _labelGap,
          const BottomNavParamDef('holePitch', '齿孔间距', 20, 12, 36),
          const BottomNavParamDef('holeWidth', '齿孔宽', 8, 4, 14),
          const BottomNavParamDef('holeHeight', '齿孔高', 5, 3, 10),
          const BottomNavParamDef(
              'frameHeight', '画面框高', 42, 30, 54),
        ],
      'neon' => <BottomNavParamDef>[
          _corner(24),
          _labelGap,
          _knob(54),
          const BottomNavParamDef('ringWidth', '光圈粗细', 2, 1, 5),
          const BottomNavParamDef('glowBlur', '辉光半径', 14, 0, 32),
        ],
      'sideDock' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          const BottomNavParamDef('dockWidth', '竖坞宽', 56, 44, 76),
        ],
      'groove' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          _knob(48),
          const BottomNavParamDef(
              'grooveHeight', '凹槽高', 14, 6, 24),
        ],
      'capsuleString' => <BottomNavParamDef>[
          _corner(25),
          _labelGap,
          _capW(76),
          _capH(50),
          const BottomNavParamDef('capsuleGap', '胶囊间距', 12, 4, 28),
        ],
      'ribbon' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          const BottomNavParamDef('ribbonWidth', '垂带宽', 54, 38, 72),
          const BottomNavParamDef('ribbonHeight', '垂带长', 80, 56, 96),
          const BottomNavParamDef('notchDepth', '燕尾深', 10, 0, 20),
        ],
      'origami' => <BottomNavParamDef>[
          _corner(23),
          _labelGap,
          const BottomNavParamDef('foldInset', '折边内收', 16, 6, 30),
          _capH(46),
        ],
      'dots' => <BottomNavParamDef>[
          _corner(23),
          _labelGap,
          _knob(46),
          const BottomNavParamDef('dotSize', '圆点直径', 6, 3, 12),
        ],
      'zipper' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          const BottomNavParamDef('toothPitch', '齿距', 10, 6, 16),
          const BottomNavParamDef('toothHeight', '齿高', 7.6, 4, 10),
          const BottomNavParamDef(
              'sliderWidth', '拉链头长', 50, 40, 64),
        ],
      'domino' => <BottomNavParamDef>[
          _corner(8),
          _labelGap,
          const BottomNavParamDef('tileWidth', '骨牌宽', 46, 34, 64),
          const BottomNavParamDef('tileHeight', '骨牌高', 54, 40, 68),
          const BottomNavParamDef(
              'tiltAngle', '倾倒角度', -6.9, -16, 16),
        ],
      'curtain' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          const BottomNavParamDef(
              'curtainWidth', '幕布宽上限', 30, 14, 44),
          const BottomNavParamDef('spotWidth', '聚光宽', 58, 40, 76),
        ],
      'fan' => <BottomNavParamDef>[
          _corner(28),
          _labelGap,
          const BottomNavParamDef('ribCount', '扇骨数', 13, 7, 21),
          _knob(38),
        ],
      'pillCabin' => <BottomNavParamDef>[
          _corner(22),
          _labelGap,
          _capW(84),
          _capH(44),
          const BottomNavParamDef('sideInset', '舱体侧边距', 16, 4, 40),
        ],
      'doubleDrawer' => <BottomNavParamDef>[
          _corner(19),
          _labelGap,
          const BottomNavParamDef(
              'upperHeight', '上层高', 38, 28, 52),
          const BottomNavParamDef('dotSize', '圆点直径', 6, 3, 12),
        ],
      'arcDock' => <BottomNavParamDef>[
          _corner(24),
          _labelGap,
          const BottomNavParamDef('arcDepth', '弧高', 34, 12, 48),
          _knob(42),
        ],
      'magnetTrack' => <BottomNavParamDef>[
          _corner(22),
          _labelGap,
          const BottomNavParamDef(
              'trackThickness', '轨道粗细', 3, 1, 8),
          const BottomNavParamDef('knobWidth', '滑块宽', 46, 34, 64),
          const BottomNavParamDef('knobHeight', '滑块高', 44, 32, 58),
        ],
      'cardFan' => <BottomNavParamDef>[
          _corner(10),
          _labelGap,
          const BottomNavParamDef('cardWidth', '卡片宽', 52, 38, 68),
          const BottomNavParamDef('cardHeight', '卡片高', 54, 40, 68),
          const BottomNavParamDef('tiltAngle', '展开倾斜', 8, 0, 16),
        ],
      'waveBuoy' => <BottomNavParamDef>[
          _labelGap,
          const BottomNavParamDef(
              'waveAmplitude', '波幅', 11, 0, 18),
          const BottomNavParamDef(
              'waveLength', '波长', 214, 90, 360),
          _knob(44),
        ],
      'minimalTicks' => <BottomNavParamDef>[
          _corner(2),
          _labelGap,
          const BottomNavParamDef(
              'tickLength', '选中刻度长', 26, 12, 44),
          const BottomNavParamDef(
              'tickThickness', '刻度粗细', 4, 2, 8),
        ],
      'capsuleStagger' => <BottomNavParamDef>[
          _corner(21),
          _labelGap,
          _capW(58),
          _capH(42),
          const BottomNavParamDef(
              'staggerOffset', '错落高低差', 5, 0, 12),
        ],
      'conveyor' => <BottomNavParamDef>[
          _corner(24),
          _labelGap,
          const BottomNavParamDef('beltHeight', '传送带高', 14, 8, 22),
          const BottomNavParamDef('rollerSize', '滚轮直径', 7, 4, 12),
          const BottomNavParamDef('crateWidth', '货箱宽', 58, 42, 76),
        ],
      'paperPlane' => <BottomNavParamDef>[
          _corner(24),
          _labelGap,
          const BottomNavParamDef('planeSize', '纸飞机大小', 54, 40, 72),
          const BottomNavParamDef('flightLift', '飞行升起', 14, 0, 28),
          const BottomNavParamDef('dotSize', '航迹点直径', 3, 1, 6),
        ],
      'droplet' => <BottomNavParamDef>[
          _corner(24),
          _labelGap,
          _knob(52),
          const BottomNavParamDef(
              'dropletStretch', '水滴拉伸', 1.08, 0.8, 1.4),
        ],
      'vinyl' => <BottomNavParamDef>[
          _corner(24),
          _labelGap,
          _knob(54),
          const BottomNavParamDef('grooveCount', '唱片纹路数', 4, 1, 8),
          const BottomNavParamDef('centerLabel', '中心标贴直径', 18, 10, 30),
        ],
      'trampoline' => <BottomNavParamDef>[
          _corner(24),
          _labelGap,
          _knob(44),
          const BottomNavParamDef('bounceHeight', '弹跳高度', 16, 4, 30),
          const BottomNavParamDef('matWidth', '蹦床面宽', 56, 40, 76),
        ],
      'maglev' => <BottomNavParamDef>[
          _corner(20),
          _labelGap,
          _capW(76),
          _capH(40),
          const BottomNavParamDef(
              'levitationGap', '悬浮间隙', 6, 2, 14),
        ],
      'scroll' => <BottomNavParamDef>[
          _corner(16),
          _labelGap,
          const BottomNavParamDef('scrollWidth', '卷轴宽', 72, 52, 96),
          const BottomNavParamDef('rollRadius', '卷轴杆半径', 9, 5, 14),
          const BottomNavParamDef('paperHeight', '纸面高', 44, 32, 56),
        ],
      'orbit' => <BottomNavParamDef>[
          _corner(24),
          _labelGap,
          _knob(44),
          const BottomNavParamDef('ringWidth', '星轨环宽', 64, 48, 92),
          const BottomNavParamDef('ringTilt', '星轨倾斜角度', 18, 0, 40),
        ],
      'piano' => <BottomNavParamDef>[
          _corner(14),
          _labelGap,
          const BottomNavParamDef(
              'keyPressDepth', '琴键按下深度', 5, 0, 10),
          const BottomNavParamDef('glowBlur', '琴键辉光半径', 14, 0, 32),
          const BottomNavParamDef(
              'blackKeyWidth', '黑键宽', 10, 6, 16),
        ],
      'ferris' => <BottomNavParamDef>[
          _corner(20),
          _labelGap,
          const BottomNavParamDef('wheelRadius', '摩天轮半径', 44, 30, 60),
          const BottomNavParamDef('cabinWidth', '座舱宽', 52, 40, 68),
          const BottomNavParamDef('cabinHeight', '座舱高', 40, 30, 52),
        ],
      'lighthouse' => <BottomNavParamDef>[
          _corner(18),
          _labelGap,
          const BottomNavParamDef('beamLength', '光束长', 90, 40, 150),
          const BottomNavParamDef('beamSpread', '光束张角宽', 26, 10, 48),
          const BottomNavParamDef('towerWidth', '灯塔宽', 40, 30, 54),
        ],
      'foldScreen' => <BottomNavParamDef>[
          _corner(14),
          _labelGap,
          const BottomNavParamDef('panelWidth', '屏风单扇宽', 24, 16, 36),
          const BottomNavParamDef('panelHeight', '屏风高', 48, 36, 60),
          const BottomNavParamDef('foldAngle', '折叠角度', 28, 0, 60),
        ],
      'custom' => <BottomNavParamDef>[_corner(28), _labelGap],
      _ => <BottomNavParamDef>[_corner(28), _labelGap],
    };

/// Default of one fine parameter for [kind], or null when the
/// kind has no such knob (previews scale by value/default).
double? bottomNavParamDefault(String kind, String key) {
  for (final BottomNavParamDef d in bottomNavParamsForKind(kind)) {
    if (d.key == key) return d.defaultValue;
  }
  return null;
}

/// Effective params for [kind]: registry defaults, overridden
/// by [raw]'s known keys clamped into range, unknown keys
/// preserved verbatim after the known ones. Throws
/// [FormatException] (via [bad]) only when a known key is not
/// numeric — out-of-range numbers clamp, never reject.
Map<String, Object?> effectiveBottomNavParams(
  String kind,
  Map<dynamic, dynamic>? raw,
  FormatException Function(String) bad,
) {
  final List<BottomNavParamDef> defs = bottomNavParamsForKind(kind);
  final Set<String> known = <String>{
    for (final BottomNavParamDef d in defs) d.key,
  };
  final Map<String, Object?> out = <String, Object?>{};
  for (final BottomNavParamDef d in defs) {
    final Object? v = raw?[d.key];
    if (v == null) {
      out[d.key] = _paramNum(d.defaultValue);
    } else if (v is num) {
      out[d.key] =
          _paramNum(v.toDouble().clamp(d.min, d.max).toDouble());
    } else {
      throw bad('params.${d.key}（${d.label}）必须是数字');
    }
  }
  if (raw != null) {
    for (final MapEntry<dynamic, dynamic> e in raw.entries) {
      final String key = '${e.key}';
      if (!known.contains(key)) out[key] = e.value;
    }
  }
  return out;
}

num _paramNum(double v) => v == v.roundToDouble() ? v.toInt() : v;

/// Human-readable clamp notes for a draft definition: known
/// params whose raw value sat outside the registry range and
/// was clamped on parse. The code editor shows these so the
/// clamp is never silent; import clamps the same way.
List<String> bottomNavParamClampNotes(
    String kind, Map<dynamic, dynamic>? raw) {
  if (raw == null) return const <String>[];
  final List<String> notes = <String>[];
  for (final BottomNavParamDef d in bottomNavParamsForKind(kind)) {
    final Object? v = raw[d.key];
    if (v is num && (v < d.min || v > d.max)) {
      notes.add('${d.key}（${d.label}）$v 超出 ${d.min}-${d.max}，'
          '已自动夹取为 ${v.toDouble().clamp(d.min, d.max)}');
    }
  }
  return notes;
}

/// Editor-facing notes for parameters whose top end saturates
/// against the bar geometry (neighbour protection / bar
/// height): the value still applies below the clamp, and the
/// editor states the effective range instead of letting the
/// slider look dead. Empty when nothing saturates.
List<String> bottomNavParamSaturationNotes(
    String kind, Map<String, Object?> params) {
  final List<String> notes = <String>[];
  double v(String key, double fallback) {
    final Object? raw = params[key];
    return raw is num ? raw.toDouble() : fallback;
  }
  if (kind == 'separate' && v('circleDiameterMax', 64) > 64) {
    notes.add('circleDiameterMax（圆钮直径上限）超过栏高 64 后不再变大，'
        '且每格宽度更窄时按格宽夹取（有效上限 = 栏高与格宽的较小值）');
  }
  if (const <String>{'wave', 'stretch', 'pillCabin', 'maglev'}.contains(kind) &&
      v('capsuleWidth', 84) > 84) {
    notes.add('capsuleWidth（胶囊宽）超过约一格宽+18 后受邻格保护'
        '不再变宽（不压邻格图标名称），改小则立即生效');
  }
  if (bottomNavParamsForKind(kind)
          .any((BottomNavParamDef d) => d.key == 'knobDiameter') &&
      v('knobDiameter', 0) > 56) {
    notes.add('knobDiameter（圆钮直径）拉满时按邻格与栏高夹取，'
        '不压邻格、不探出栏面，实际直径可能小于填写值');
  }
  if (kind == 'pillCabin' && v('sideInset', 16) > 20) {
    notes.add('sideInset（舱体侧边距）过大时按首末格位置夹取，'
        '首末图标与选中胶囊始终留在舱内');
  }
  return notes;
}

// ---------------------------------------------------------------------------
// External preset definitions （预设外置， 2027-01-01)
//
// Only 经典磨砂/液态玻璃/简洁通栏/分离按钮 ship in the body.
// The other 37 presets live in one import file
// (docs/bottom-nav-presets-37.json in the repo, also a release
// asset): a JSON document {format, version, presets:[...]}.
// Each definition is parameterised: `kind` names the render
// family (a BottomNavStyle id — zipper/wave/cardFan/...), and
// `spec` carries the geometry/label/selection/material
// parameters the generic shaped-bar renderer draws with
// (barHeight/iconSize/labelMode/pillMode/pill sizes/forceGlass/
// separateButtons/splitQuickAction/shape/widthFactor), and
// `params` carries the kind's fine parameters （齿距/波幅/倾斜/
// 弧深/胶囊宽高/圆钮直径/圆角/间距， see [bottomNavParamsForKind]).
/// Editing either in the picker page's code editor changes the
// live bar and both previews; missing params take the kind
// defaults, out-of-range values clamp, unknown keys are
// preserved verbatim. Honest scope: the per-shape
// drawing code (the zipper simulation, wave outline, card fan
// ...) stays in the body as the kind renderer — what moved out
// is the 37 definitions themselves, so the picker/random pools
// only ever offer the 4 builtins plus what the user imported.
// ---------------------------------------------------------------------------

/// One bottom-nav preset definition, builtin or imported.
class BottomNavPresetDef {
  const BottomNavPresetDef({
    required this.id,
    required this.kind,
    required this.name,
    required this.description,
    required this.category,
    required this.spec,
    this.params = const <String, Object?>{},
    this.draw,
    this.drawIgnoredBad = false,
    this.extraTop = const <String, Object?>{},
    this.extraSpec = const <String, Object?>{},
  });

  /// Stable id (persisted manual pick / dedup key on import).
  final String id;

  /// Render family: a [BottomNavStyle] id.
  final String kind;
  final String name;
  final String description;

  /// Picker group name （经典常用/圆钮浮起/... or 自定义）.
  final String category;
  final BottomNavStyleSpec spec;

  /// Effective fine parameters: kind defaults merged with the
  /// definition's clamped overrides, unknown keys preserved.
  /// Always complete for the kind (parse fills defaults), so
  /// export/edit round-trips show every knob's live value.
  final Map<String, Object?> params;

  /// Draw program carried by this definition (null for the
  /// shipped 37-preset file and other old files). Known
  /// kinds ignore it for drawing (dedicated renderer wins,
  /// editing draw cannot restyle them); only kind "custom"
  /// draws from it, as the fallback for a morphology that
  /// has no dedicated renderer yet.
  final BottomNavDrawProgram? draw;

  /// True when this known-kind definition carried a broken
  /// draw that parse dropped instead of failing the whole
  /// definition (2027-01-02): the preset imports/loads and
  /// renders dedicated, the broken draw is not round-tripped
  /// (export writes the repaired definition), and import /
  /// editor surface the repair. kind "custom" never sets
  /// this — its broken draw still rejects with the reason.
  final bool drawIgnoredBad;

  /// Unknown top-level / spec keys from the definition file,
  /// preserved verbatim (like unknown params keys) so a newer
  /// file round-trips through import -> export / backup /
  /// editor save without silently losing fields this build
  /// does not understand yet.
  final Map<String, Object?> extraTop;
  final Map<String, Object?> extraSpec;

  BottomNavStyle get kindStyle =>
      BottomNavStyle.fromId(kind) ?? BottomNavStyle.classic;

  bool get isBuiltin => BottomNavStyle.builtinIds.contains(id);

  Map<String, Object?> toJson() => <String, Object?>{
        ...extraTop,
        'id': id,
        'kind': kind,
        'name': name,
        'description': description,
        'category': category,
        'spec': <String, Object?>{
          ...extraSpec,
          'barHeight': _num(spec.barHeight),
          'iconSize': _num(spec.iconSize),
          'labelMode': spec.labelMode.name,
          'pillMode': spec.pillMode.name,
          'pillHeight': _num(spec.pillHeight),
          'pillMinWidth': _num(spec.pillMinWidth),
          'pillMaxWidth': _num(spec.pillMaxWidth),
          'forceGlass': spec.forceGlass,
          'separateButtons': spec.separateButtons,
          'splitQuickAction': spec.splitQuickAction,
          'shape': spec.shape.name,
          'widthFactor': _num(spec.widthFactor),
        },
        'params': params,
        if (draw != null) 'draw': draw!.toJson(),
      };

  static num _num(double v) => v == v.roundToDouble() ? v.toInt() : v;

  /// Parses and validates one definition. Throws
  /// [FormatException] with a user-readable reason (never a
  /// bare type error) so import/editor can show why.
  static BottomNavPresetDef parse(Object? raw, {String where = '预设'}) {
    FormatException bad(String msg) => FormatException('$where：$msg');
    if (raw is! Map) throw bad('不是一个 JSON 对象');
    final Map<dynamic, dynamic> m = raw;
    String str(String key, {String fallback = ''}) {
      final Object? v = m[key];
      if (v == null) return fallback;
      if (v is! String) throw bad('$key 必须是字符串');
      return v.trim();
    }

    final String id = str('id');
    if (!RegExp(r'^[A-Za-z0-9_-]{1,64}$').hasMatch(id)) {
      throw bad('id「$id」不合法（1-64 位字母/数字/_/-）');
    }
    if (BottomNavStyle.isRemovedId(id)) {
      throw bad('id「$id」是已删除的旧预设，不能导入');
    }
    final String kind = str('kind', fallback: id);
    // kind "custom" = a brand-new morphology with no
    // dedicated renderer: it draws from its draw program
    // (the instruction fallback) until a release adds a
    // dedicated kind for it. Known kinds ALWAYS draw with
    // their dedicated per-kind renderer (2027.01.01-3
    // drawing, user 2027-01-01: the instruction rendering
    // of -4/-5 did not match): a draw carried by a known
    // kind — imported from the -4/-5 instruction file,
    // already stored, or edited in the code editor — is
    // normalised to mode "legacy" here, so it round-trips
    // verbatim but can never restyle the kind, and the
    // stored pick keeps working without re-importing.
    BottomNavDrawProgram? draw;
    bool drawIgnoredBad = false;
    if (m['draw'] != null) {
      try {
        draw = parseBottomNavDraw(m['draw'], bad);
      } on FormatException {
        // A known kind's broken draw must not sink the
        // preset (whole import batch / stored pick falling
        // back to classic): drop the draw, render dedicated,
        // report the repair. Custom has no dedicated
        // renderer to fall back to, so its broken draw
        // still rejects below with the reason.
        if (kind == 'custom') rethrow;
        draw = null;
        drawIgnoredBad = true;
      }
    }
    if (kind == 'custom' && (draw == null || !draw.isProgram)) {
      throw bad('kind「custom」是纯绘图指令形态，必须带 '
          'draw {mode: "program", steps: [...]}');
    }
    if (kind != 'custom' && draw != null && draw.isProgram) {
      draw = BottomNavDrawProgram(mode: 'legacy', steps: draw.steps);
    }
    if (kind != 'custom' && BottomNavStyle.fromId(kind) == null) {
      throw bad('kind「$kind」不是已知的渲染形态（可用：custom / '
          '${BottomNavStyle.values.map((BottomNavStyle s) => s.id).join(' / ')}）');
    }
    final String name = str('name');
    if (name.isEmpty || name.length > 40) {
      throw bad('name 不能为空且不超过 40 字');
    }
    final Object? rawSpec = m['spec'];
    if (rawSpec != null && rawSpec is! Map) throw bad('spec 必须是对象');
    final Map<dynamic, dynamic> sm =
        (rawSpec as Map<dynamic, dynamic>?) ?? const <dynamic, dynamic>{};
    final BottomNavStyleSpec base =
        BottomNavStyle.fromId(kind)?.spec ??
            BottomNavStyle.classic.spec;
    double numField(String key, double fallback, double lo, double hi) {
      final Object? v = sm[key];
      if (v == null) return fallback;
      if (v is! num) throw bad('spec.$key 必须是数字');
      final double d = v.toDouble();
      if (d < lo || d > hi) throw bad('spec.$key=$d 超出范围 $lo-$hi');
      return d;
    }

    bool boolField(String key, bool fallback) {
      final Object? v = sm[key];
      if (v == null) return fallback;
      if (v is! bool) throw bad('spec.$key 必须是 true/false');
      return v;
    }

    T enumField<T extends Enum>(
        String key, List<T> values, T fallback) {
      final Object? v = sm[key];
      if (v == null) return fallback;
      for (final T e in values) {
        if (e.name == v) return e;
      }
      throw bad('spec.$key「$v」不合法（可用：'
          '${values.map((T e) => e.name).join(' / ')}）');
    }

    // Unknown keys ride along verbatim (see extraTop/extraSpec).
    const Set<String> knownTop = <String>{
      'id', 'kind', 'name', 'description', 'category', 'spec', 'params',
      'draw',
    };
    const Set<String> knownSpec = <String>{
      'barHeight', 'iconSize', 'labelMode', 'pillMode', 'pillHeight',
      'pillMinWidth', 'pillMaxWidth', 'forceGlass', 'separateButtons',
      'splitQuickAction', 'shape', 'widthFactor',
    };
    final Map<String, Object?> extraTop = <String, Object?>{
      for (final MapEntry<dynamic, dynamic> e in m.entries)
        if (!knownTop.contains('${e.key}')) '${e.key}': e.value,
    };
    final Map<String, Object?> extraSpec = <String, Object?>{
      for (final MapEntry<dynamic, dynamic> e in sm.entries)
        if (!knownSpec.contains('${e.key}')) '${e.key}': e.value,
    };
    // Validate a supplied shape name, then normalize it to the
    // kind's own shape: kind is the render family (params table
    // and preview key on it), so a mismatched shape used to
    // render one silhouette while preview/params described
    // another. Normalizing (not rejecting) also heals stored
    // definitions instead of nuking every imported preset on
    // load; the code editor reports the normalization.
    enumField('shape', BottomNavShape.values, base.shape);
    final bool separateButtons =
        boolField('separateButtons', base.separateButtons);
    final double pillMin =
        numField('pillMinWidth', base.pillMinWidth, 24, 90);
    final double pillMax =
        numField('pillMaxWidth', base.pillMaxWidth, 24, 120);
    if (pillMax < pillMin) {
      throw bad('spec.pillMaxWidth 不能小于 pillMinWidth');
    }
    final Object? rawParams = m['params'];
    if (rawParams != null && rawParams is! Map) {
      throw bad('params 必须是对象');
    }
    final Map<String, Object?> params = effectiveBottomNavParams(
        kind, rawParams as Map<dynamic, dynamic>?, bad);
    return BottomNavPresetDef(
      id: id,
      kind: kind,
      name: name,
      description: str('description'),
      category: str('category', fallback: '自定义').isEmpty
          ? '自定义'
          : str('category', fallback: '自定义'),
      spec: BottomNavStyleSpec(
        barHeight: numField('barHeight', base.barHeight, 40, 96),
        iconSize: numField('iconSize', base.iconSize, 14, 32),
        labelMode: enumField(
            'labelMode', BottomNavLabelMode.values, base.labelMode),
        pillMode: enumField(
            'pillMode', BottomNavPillMode.values, base.pillMode),
        pillHeight: numField('pillHeight', base.pillHeight, 24, 72),
        pillMinWidth: pillMin,
        pillMaxWidth: pillMax,
        forceGlass: boolField('forceGlass', base.forceGlass),
        separateButtons: separateButtons,
        // Separate buttons render as their own row with no
        // quick-action slot beside it; normalize the flag off
        // instead of promising a button that never appears.
        splitQuickAction: separateButtons
            ? false
            : boolField('splitQuickAction', base.splitQuickAction),
        shape: base.shape,
        widthFactor: numField('widthFactor', base.widthFactor, 0.4, 1),
        params: params,
        drawProgram: draw,
      ),
      params: params,
      draw: draw,
      drawIgnoredBad: drawIgnoredBad,
      extraTop: extraTop,
      extraSpec: extraSpec,
    );
  }
}

/// Human-readable notes for definition fields parse normalized
/// (shape snapped to the kind's shape, splitQuickAction
/// dropped beside separateButtons). The code editor shows
/// these next to the clamp notes so normalization is never
/// silent there; import applies the same normalization.
List<String> bottomNavPresetNormalizationNotes(Object? raw) {
  if (raw is! Map) return const <String>[];
  final Object? rawSpec = raw['spec'];
  if (rawSpec is! Map) return const <String>[];
  final String kind = raw['kind'] is String
      ? raw['kind'] as String
      : (raw['id'] is String ? raw['id'] as String : '');
  final BottomNavStyle? style = BottomNavStyle.fromId(kind);
  // kind "custom" has no dedicated style; its notes are the
  // instruction-fallback geometry clamps below.
  if (style == null && kind != 'custom') {
    return const <String>[];
  }
  final List<String> notes = <String>[];
  final Object? shape = rawSpec['shape'];
  if (style != null &&
      shape is String &&
      shape != style.spec.shape.name) {
    notes.add('spec.shape「$shape」与 kind「$kind」不一致，'
        '已按 kind 归一为「${style.spec.shape.name}」'
        '（改形态请改 kind）');
  }
  if (rawSpec['separateButtons'] == true &&
      rawSpec['splitQuickAction'] == true) {
    notes.add('separateButtons 与 splitQuickAction 不能同开，'
        '已关 splitQuickAction（分离按钮没有快捷钮位置）');
  }
  // A known kind carrying a draw program: the dedicated
  // renderer draws it and the draw is ignored (see parse);
  // say so at import / code-editor save instead of letting
  // the edit silently do nothing.
  if (kind != 'custom' && raw['draw'] != null) {
    // Any draw on a known kind — program, legacy, or
    // broken — is ignored for drawing; say so at import /
    // code-editor preview + save instead of letting the
    // edit silently do nothing (2027-01-02: the legacy
    // mode used to pass without a word).
    bool broken = false;
    try {
      parseBottomNavDraw(
          raw['draw'], (String m) => FormatException(m));
    } on FormatException {
      broken = true;
    }
    notes.add(broken
        ? '「$kind」的 draw 绘图指令已损坏，已忽略并按专用画法'
            '渲染（预设本身保留、不回落经典磨砂；保存/导出后'
            '坏 draw 不再带回）'
        : '「$kind」是已知形态，按专用画法渲染，'
            'draw 绘图指令会被忽略（改细参数/spec 才生效；'
            '全新形态请用 kind=custom）');
  }
  if (kind == 'custom' &&
      (rawSpec['separateButtons'] == true ||
          rawSpec['shape'] == 'sideDock' ||
          rawSpec['shape'] == 'separate')) {
    // Honest limit of the instruction fallback: it draws
    // one horizontal bar; separate circles / the vertical
    // side dock are dedicated-renderer morphologies.
    notes.add('kind=custom 绘图指令兜底只画横栏，做不了'
        '分离按钮/侧边竖坞（已按横栏绘制）；需要这两种形态'
        '请用已知 kind，或等发版加专用画法');
  }
  // Geometry clamp notes (custom instruction fallback
  // only): an adornment sized past the neighbour-safe
  // width / bar height is named at import and code-editor
  // save time with the size it will actually render at,
  // instead of silently growing over neighbouring glyphs
  // (renderer clamps; see bottomNavDrawGeometryNotes).
  try {
    final BottomNavDrawProgram? draw = raw['draw'] == null
        ? null
        : parseBottomNavDraw(raw['draw'], (String m) =>
            FormatException(m));
    if (kind == 'custom' && draw != null && draw.isProgram) {
      final Object? rawParams = raw['params'];
      notes.addAll(bottomNavDrawGeometryNotes(
        draw,
        effectiveBottomNavParams(
          kind,
          rawParams is Map
              ? rawParams.cast<dynamic, dynamic>()
              : null,
          (String m) => FormatException(m),
        ),
      ));
    }
  } on FormatException {
    // Parse errors surface through the main parse path.
  }
  return notes;
}

/// The 4 presets that ship in the body.
final List<BottomNavPresetDef> builtinPresetDefs =
    <BottomNavPresetDef>[
  for (final BottomNavStyle s in BottomNavStyle.values)
    if (s.isBuiltin)
      BottomNavPresetDef(
        id: s.id,
        kind: s.id,
        name: s.displayName,
        description: s.description,
        category: '本体',
        spec: s.spec.withParams(effectiveBottomNavParams(
            s.id, null, (String m) => FormatException(m))),
        params: effectiveBottomNavParams(
            s.id, null, (String m) => FormatException(m)),
        // No draw: builtins (and every known kind) draw with
        // the dedicated per-kind renderer; the code editor
        // edits spec/params, which is what moves the bar.
      ),
];

/// Hard cap on stored/imported preset definitions. The old
/// 200 cap was a data-loss trap: repeated imports accumulated
/// past it, the stored document then failed to parse, the
/// loader emptied the whole batch, and the next persist
/// overwrote the store for good. 2000 is far past any real
/// catalogue; imports that would cross it are refused whole
/// (see [BottomNavStyleController.importPresets]) and the
/// stored document loads through the salvage parser below so
/// one bad entry never empties the batch.
const int maxBottomNavPresets = 2000;

/// Parses an import/export file: {format, version, presets:[..]},
/// a bare list, or a single preset object. Throws
/// [FormatException] with the reason (bad JSON keeps its
/// position message). Duplicate ids inside one file: the last
/// one wins, matching the import overwrite rule.
List<BottomNavPresetDef> parseBottomNavPresetFile(String text) {
  final Object? raw;
  try {
    // Tolerate a UTF-8 BOM (Windows editors prepend one);
    // jsonDecode rejects it as an unexpected character.
    final String cleaned = text.trimLeft();
    raw = jsonDecode(cleaned.startsWith('\uFEFF')
        ? cleaned.substring(1)
        : cleaned);
  } on FormatException catch (e) {
    throw FormatException('不是合法 JSON：${e.message}');
  }
  final List<Object?> items;
  if (raw is Map && raw['presets'] is List) {
    final Object? format = raw['format'];
    if (format != null && format != 'maoyingshi-bottom-nav-presets') {
      throw FormatException('文件格式「$format」不是底栏预设文件');
    }
    items = List<Object?>.from(raw['presets'] as List<dynamic>);
  } else if (raw is List) {
    items = List<Object?>.from(raw);
  } else if (raw is Map && raw['id'] != null) {
    items = <Object?>[raw];
  } else {
    throw const FormatException(
        '文件里没有 presets 列表，也不是单个预设对象');
  }
  if (items.isEmpty) throw const FormatException('文件里一个预设都没有');
  if (items.length > maxBottomNavPresets) {
    throw FormatException(
        '预设太多（${items.length} 个，上限 $maxBottomNavPresets）');
  }
  final Map<String, BottomNavPresetDef> byId =
      <String, BottomNavPresetDef>{};
  for (int i = 0; i < items.length; i++) {
    final BottomNavPresetDef def =
        BottomNavPresetDef.parse(items[i], where: '第 ${i + 1} 个预设');
    byId[def.id] = def;
  }
  return byId.values.toList();
}

/// Salvage parse for the *stored* document: every entry that
/// parses survives (last same-id wins), bad entries are
/// skipped, and there is no count cap — a legacy store past
/// the old limit must load, not vanish. Throws only when the
/// document itself is not JSON / carries no preset list.
/// Salvage parse that also reports why each bad entry was
/// dropped, so the picker can show the reason beside the
/// classic-fallback banner instead of a silent disappearance.
(List<BottomNavPresetDef>, List<String>)
    parseBottomNavPresetFileSalvageWithReasons(String text) {
  final String cleaned = text.trimLeft();
  final Object? raw = jsonDecode(
      cleaned.startsWith('\uFEFF') ? cleaned.substring(1) : cleaned);
  final List<Object?> items;
  if (raw is Map && raw['presets'] is List) {
    items = List<Object?>.from(raw['presets'] as List<dynamic>);
  } else if (raw is List) {
    items = List<Object?>.from(raw);
  } else if (raw is Map && raw['id'] != null) {
    items = <Object?>[raw];
  } else {
    throw const FormatException('stored presets: no preset list');
  }
  final Map<String, BottomNavPresetDef> byId =
      <String, BottomNavPresetDef>{};
  final List<String> reasons = <String>[];
  for (int i = 0; i < items.length; i++) {
    try {
      final BottomNavPresetDef def =
          BottomNavPresetDef.parse(items[i], where: '第 ${i + 1} 个预设');
      byId[def.id] = def;
    } on FormatException catch (e) {
      // Skip the one bad entry; the rest of the batch
      // survives, and the reason is surfaced in the picker.
      reasons.add(e.message);
    }
  }
  return (byId.values.toList(), reasons);
}

List<BottomNavPresetDef> parseBottomNavPresetFileSalvage(String text) =>
    parseBottomNavPresetFileSalvageWithReasons(text).$1;

/// Serialises definitions as an importable file (export).
String encodeBottomNavPresetFile(List<BottomNavPresetDef> defs) {
  return const JsonEncoder.withIndent('  ').convert(<String, Object?>{
    'format': 'maoyingshi-bottom-nav-presets',
    'version': 1,
    'presets': <Map<String, Object?>>[
      for (final BottomNavPresetDef d in defs) d.toJson(),
    ],
  });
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
  /// Manual pick id: a builtin/imported preset id, a custom
  /// copy's id, or an external id whose definition has not
  /// been imported (yet) — kept verbatim so importing the
  /// definition later restores the pick automatically.
  String? _manualId;
  String? _themeStyleId;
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

  /// The effective preset definition (builtin or imported);
  /// its spec is what the shell bar renders with, so code-
  /// edited parameters apply live.
  final ValueNotifier<BottomNavPresetDef> effectiveDef =
      ValueNotifier<BottomNavPresetDef>(builtinPresetDefs.first);

  /// Imported/created definitions, persisted host-side
  /// (ui_config `bottom_nav_presets`, in the backup whitelist).
  final ValueNotifier<List<BottomNavPresetDef>> importedPresets =
      ValueNotifier<List<BottomNavPresetDef>>(
          const <BottomNavPresetDef>[]);

  /// Id of the pick/declaration that cannot render because
  /// its definition is not imported; the bar falls back to
  /// 经典磨砂 meanwhile and the picker page prompts to import.
  /// Null when everything selected is available.
  final ValueNotifier<String?> pendingImportId =
      ValueNotifier<String?>(null);

  /// Why stored preset definitions failed to load (bad
  /// entries dropped by the salvage parse, or the whole
  /// stored document unreadable). The bar falls back to
  /// 经典磨砂 for a missing selected definition and the
  /// picker shows these reasons — never a silent vanish.
  final ValueNotifier<List<String>> presetLoadErrors =
      ValueNotifier<List<String>>(const <String>[]);

  String? _lastStoredPresets;

  /// Builtins + imported: the picker list and the random pool.
  List<BottomNavPresetDef> get availableDefs =>
      <BottomNavPresetDef>[...builtinPresetDefs, ...importedPresets.value];

  BottomNavPresetDef? defById(String? id) {
    if (id == null) return null;
    for (final BottomNavPresetDef d in availableDefs) {
      if (d.id == id) return d;
    }
    return null;
  }

  bool isAvailableId(String? id) => defById(id) != null;

  /// Spec the shell renders with right now.
  BottomNavStyleSpec get effectiveSpec => effectiveDef.value.spec;

  /// The user's manual pick, or null when never picked (fresh
  /// install). The settings page shows it alongside the
  /// effective style when a theme is currently overriding it.
  BottomNavStyle? get manualStyle =>
      BottomNavStyle.fromId(_manualId);

  /// Manual pick id verbatim (custom/external ids included).
  String? get manualId => _manualId;

  /// The style the current theme declares, or null when the
  /// theme carries no navigation style. A declared custom
  /// copy resolves to its kind here; [themeStyleId] keeps the
  /// declared id verbatim.
  BottomNavStyle? get themeStyle =>
      defById(_themeStyleId)?.kindStyle ??
      BottomNavStyle.fromId(_themeStyleId);

  /// Declared preset id verbatim (kind id or custom copy id).
  String? get themeStyleId => _themeStyleId;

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
    await _loadPresets();
    try {
      final String? stored = await _channel.invokeMethod<String>(
          'getBottomNavStyle');
      if (stored != null && stored == _lastStored) {
        _recompute();
        return;
      }
      _lastStored = stored;
      final List<String> parts = (stored ?? '').split('\n');
      // Keep the raw id: an external/custom pick whose
      // definition is not imported falls back in _recompute
      // (with a prompt) and restores on import; only the
      // long-removed presets migrate to classic for good.
      _manualId = parts.first.isEmpty
          ? null
          : (BottomNavStyle.isRemovedId(parts.first)
              ? BottomNavStyle.classic.id
              : parts.first);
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
    final String? manual = _manualId;
    if (manual == null) return;
    final String stored =
        '$manual\n${_manualWins ? '1' : '0'}\n$_pickThemeKey'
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
  bool _isPickTheme(String themeKey, String? themeStyleId) {
    if (themeKey == _pickThemeKey) return true;
    final List<String> old = _pickThemeKey.split('|');
    if (old.length != 3 || themeStyleId == null || old[2] != themeStyleId) {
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
  /// [themeStyleId] is the declared preset id verbatim: a kind
  /// id, or a custom copy's own id (resolved against imported
  /// definitions in [_recompute]; unimported copies fall back
  /// to 经典磨砂 with the import prompt, never silently drop).
  void applyTheme(String? themeStyleId, [String themeKey = '']) {
    _themeStyleId = BottomNavStyle.normalizeDeclaredId(themeStyleId);
    final bool isPickTheme = _isPickTheme(themeKey, _themeStyleId);
    if (isPickTheme && themeKey != _pickThemeKey) {
      // Migrate the stored key to the current form in place.
      _pickThemeKey = themeKey;
      if (_manualId != null) _persist();
    }
    if (_themeStyleId != null &&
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
  Future<void> pickManual(BottomNavStyle style) =>
      pickManualDef(defById(style.id) ??
          BottomNavPresetDef(
            id: style.id,
            kind: style.id,
            name: style.displayName,
            description: style.description,
            category: '本体',
            spec: style.spec.withParams(effectiveBottomNavParams(
                style.id, null, (String m) => FormatException(m))),
            params: effectiveBottomNavParams(
                style.id, null, (String m) => FormatException(m)),
          ));

  /// Picks a preset definition (builtin, imported or custom).
  Future<void> pickManualDef(BottomNavPresetDef def) async {
    _manualId = def.id;
    _manualWins = true;
    _pickThemeKey = _currentThemeKey;
    _leftPickTheme = false;
    _recompute();
    await _persist();
  }

  void _recompute() {
    final String? wantedId = (_manualWins && _manualId != null)
        ? _manualId
        : (_themeStyleId ?? _manualId);
    final BottomNavPresetDef? def = defById(wantedId);
    if (def != null) {
      pendingImportId.value = null;
      effectiveDef.value = def;
      effective.value = def.kindStyle;
    } else {
      // Selected preset is external and not imported (upgrade
      // before importing the 37, or the definition was
      // deleted): render 经典磨砂, keep the stored pick, and
      // surface the prompt; importing restores it as-is.
      pendingImportId.value =
          (wantedId != null && wantedId.isNotEmpty) ? wantedId : null;
      effectiveDef.value = builtinPresetDefs.first;
      effective.value = BottomNavStyle.classic;
    }
  }

  Future<void> _loadPresets() async {
    try {
      final String? stored = await _channel
          .invokeMethod<String>('getBottomNavPresets');
      if (stored == _lastStoredPresets) return;
      _lastStoredPresets = stored;
      if (stored == null || stored.isEmpty) {
        importedPresets.value = const <BottomNavPresetDef>[];
        presetLoadErrors.value = const <String>[];
        return;
      }
      // Salvage parse: one bad entry (or a legacy store past
      // the old 200 cap) must not empty the whole batch;
      // dropped entries keep their reasons for the picker.
      final (List<BottomNavPresetDef> defs, List<String> reasons) =
          parseBottomNavPresetFileSalvageWithReasons(stored);
      importedPresets.value =
          defs.where((BottomNavPresetDef d) => !d.isBuiltin).toList();
      presetLoadErrors.value = reasons;
    } catch (e) {
      // A corrupt (or emptied) stored document must not break
      // the bar: builtins keep working, the selected external
      // preset falls back to 经典磨砂, re-importing overwrites
      // it — and the picker shows why.
      importedPresets.value = const <BottomNavPresetDef>[];
      presetLoadErrors.value = <String>['已存底栏预设读取失败：$e'];
    }
  }

  Future<void> _persistPresets() async {
    final String stored =
        encodeBottomNavPresetFile(importedPresets.value);
    _lastStoredPresets = stored;
    try {
      await _channel.invokeMethod<void>(
          'setBottomNavPresets', stored);
    } catch (_) {
      // Applied for this session regardless.
    }
  }

  /// Imports definitions: same id overwrites the old
  /// definition (builtin ids are refused — they ship in the
  /// body and are edited by copying). Returns
  /// (added, overwritten, refusedBuiltinIds).
  Future<(int, int, List<String>)> importPresets(
      List<BottomNavPresetDef> defs) async {
    final Map<String, BottomNavPresetDef> byId =
        <String, BottomNavPresetDef>{
      for (final BottomNavPresetDef d in importedPresets.value)
        d.id: d,
    };
    int added = 0;
    int overwritten = 0;
    final List<String> refused = <String>[];
    for (final BottomNavPresetDef d in defs) {
      if (d.isBuiltin) {
        refused.add(d.id);
        continue;
      }
      if (byId.containsKey(d.id)) {
        overwritten++;
      } else {
        added++;
      }
      byId[d.id] = d;
    }
    if (byId.length > maxBottomNavPresets) {
      throw FormatException('导入后将有 ${byId.length} 个预设，'
          '超过上限 $maxBottomNavPresets，已整批取消导入'
          '（先删除一些副本再导入）');
    }
    importedPresets.value = byId.values.toList();
    await _persistPresets();
    _recompute();
    return (added, overwritten, refused);
  }

  /// Saves one edited/created definition (same overwrite rule
  /// as import; builtin ids refused).
  Future<bool> savePreset(BottomNavPresetDef def) async {
    if (def.isBuiltin) return false;
    try {
      final (int, int, List<String>) r =
          await importPresets(<BottomNavPresetDef>[def]);
      return r.$3.isEmpty;
    } on FormatException {
      // Over the storage cap: the editor reports the limit.
      return false;
    }
  }

  /// Deletes an imported definition. If it was selected, the
  /// stored pick stays and the bar falls back with the import
  /// prompt (re-importing restores it).
  Future<void> deletePreset(String id) async {
    importedPresets.value = importedPresets.value
        .where((BottomNavPresetDef d) => d.id != id)
        .toList();
    await _persistPresets();
    _recompute();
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

// ---------------------------------------------------------------------------
// Dedicated-renderer geometry anchors (anti-regression, 2027-01-01)
//
// The 41 known kinds draw with the dedicated per-kind renderer
// (shell_glass_bar.dart _buildShapedBar / capsule path, preview
// scenes in bottom_nav_style_page.dart) — the 2027.01.01-3
// drawing. This table mirrors that renderer's selected-
// adornment size and centre anchors (same fitWidth / clampLeft /
// pillGeometry / knobCap formulas, same centre offsets) so CI
// can assert, for every kind at first/middle/last selection,
// 7 cells and preview scale: the adornment stays inside the
// bar, does not grow over neighbours, and its content centre
// (icon, or icon+name group where they ride side by side)
// coincides with the adornment centre within 1dp. Disc kinds
// (bump 凸起圆钮 / dualClassic 分岛圆钮 / notch / float / dual
// 分岛 / groove / lens / neon / elastic / curtain / fan /
// arcDock / waveBuoy) carry the glyph alone in the disc, so
// glyph centre == disc centre there — the bump gear-off-centre
// regression of the instruction rendering (user screenshot
// 2027-01-01) is exactly what this pins down. The label of
// disc kinds sits on its own baseline below the disc and never
// pushes the glyph off centre. Editing a centre/size anchor
// in the renderer means editing it here too; the test fails
// otherwise only for the table, so keep the two in step.
// ---------------------------------------------------------------------------

/// Selected-adornment geometry of one dedicated kind.
class BottomNavAdornmentGeometry {
  const BottomNavAdornmentGeometry({
    required this.adornment,
    required this.contentCenter,
    required this.glyphCenter,
    required this.cellCenterX,
    required this.lift,
    required this.barHeight,
  });

  /// Adornment rect in bar coordinates (lift included).
  final Rect adornment;

  /// Centre of the icon (+name group) riding the adornment.
  final Offset contentCenter;

  /// Centre of the selected glyph itself. Equals
  /// [contentCenter] except horizontal icon+name pills,
  /// where the glyph sits left of the group centre by
  /// design; disc kinds always equal the disc centre.
  final Offset glyphCenter;

  final double cellCenterX;
  final double lift;
  final double barHeight;
}

/// Kinds whose glyph ALONE sits in a disc/knob/ball/planet
/// (label on its own baseline below, never pushing the
/// glyph): glyph centre must equal adornment centre AND
/// the cell centre (<=1dp, asserted in CI). 凸起/分岛圆钮/
/// 分岛/凹口/浮岛让位/霓虹 + 旋转唱片/蹦床弹跳/星轨环绕.
const Set<String> bottomNavDiscKinds = <String>{
  'bump',
  'dualClassic',
  'notch',
  'float',
  'dual',
  'neon',
  'vinyl',
  'trampoline',
  'orbit',
};

/// Kinds whose icon+name GROUP rides centred in/on the
/// adornment (透镜/凹槽/幕布/折扇/弧形码头/弹线/波浪浮标/
/// 圆弧桥/极简刻度 + 传送带/液态水滴/卷轴/钢琴键/摩天轮/
/// 折叠屏风/纸飞机/灯塔）: the group centre coincides with
/// the adornment centre horizontally and the glyph sits
/// above the group centre by design — asserting glyph ==
/// adornment centre for these (the pre-2027-01-02 mirror
/// did, by constructing contentCenter from the adornment
/// rect) was a tautology, not a centre check. CI now
/// asserts group/glyph centres against the CELL centre
/// from the renderer's own anchors, so a clamp that
/// shifts an adornment sideways actually fails.
const Set<String> bottomNavGroupKinds = <String>{
  'lens',
  'groove',
  'elastic',
  'curtain',
  'fan',
  'arcDock',
  'waveBuoy',
  'crescent',
  'minimalTicks',
  'conveyor',
  'paperPlane',
  'droplet',
  'scroll',
  'piano',
  'ferris',
  'lighthouse',
  'foldScreen',
};

BottomNavAdornmentGeometry bottomNavDedicatedGeometry({
  required BottomNavStyle style,
  required Map<String, Object?> params,
  required double selectedPos,
  required int itemCount,
  required double barWidth,
  double scale = 1,
}) {
  final BottomNavStyleSpec spec = style.spec.withParams(params);
  final BottomNavShape shape = spec.shape;
  // Scene morphologies: layout comes from the shared
  // scene renderer itself (bottom_nav_scene.dart), the
  // same code the live bar and preview draw with — no
  // mirror table to drift.
  if (bottomNavIsSceneShape(shape)) {
    final double sceneLift = 24 * scale;
    final double sceneCell = barWidth / itemCount;
    final BottomNavSceneLayout layout = bottomNavSceneLayout(
      shape: shape,
      params: params,
      cx: (selectedPos + 0.5) * sceneCell,
      lift: sceneLift,
      cellWidth: sceneCell,
      barWidth: barWidth,
      scale: scale,
    );
    return BottomNavAdornmentGeometry(
      adornment: layout.adornment,
      contentCenter: layout.contentCenter,
      glyphCenter: layout.glyphCenter,
      cellCenterX: (selectedPos + 0.5) * sceneCell,
      lift: sceneLift,
      barHeight: spec.barHeight * scale,
    );
  }
  final bool capsulePath =
      shape == BottomNavShape.capsule || shape == BottomNavShape.island;
  final double lift =
      (capsulePath || shape == BottomNavShape.dualClassic ? 0 : 24) *
          scale;
  final double barHeight = spec.barHeight * scale;
  final double cellWidth = barWidth / itemCount;
  final double cx = (selectedPos + 0.5) * cellWidth;
  double p(String key, double fallback) => spec.param(key, fallback);
  // Renderer formulas, in scaled space (shell_glass_bar.dart).
  double clampLeft(double width, [double margin = 2]) {
    final double m = margin * scale;
    return (cx - width / 2)
        .clamp(m, (barWidth - width - m) > m ? barWidth - width - m : m)
        .toDouble();
  }

  double fitWidth(double desired,
      {double margin = 2, double floor = 36}) {
    final double room =
        2 * (cx < barWidth - cx ? cx : barWidth - cx) - 2 * margin * scale;
    final double f = floor * scale;
    final double capped = room > f ? room : f;
    return desired < capped ? desired : capped;
  }

  double knobCap(double desired, double maxByHeight) {
    final double byCell = cellWidth + 8 * scale;
    final double cap = byCell < maxByHeight * scale
        ? byCell
        : maxByHeight * scale;
    return desired < cap ? desired : cap;
  }

  (double, double) pillGeometry(double maxWidth) {
    final double rawCap = cellWidth + 18 * scale;
    double width = maxWidth < rawCap ? maxWidth : rawCap;
    if (width < 56 * scale) width = 56 * scale;
    double left = clampLeft(width);
    final double leftLimit = cx - cellWidth + 14 * scale;
    final double rightLimit = cx + cellWidth - 14 * scale;
    if (left < leftLimit) {
      width -= leftLimit - left;
      left = leftLimit;
    }
    if (left + width > rightLimit) width = rightLimit - left;
    // 44dp floor, but never past the bar edge (preview scale
    // at the last cell would otherwise overflow the card).
    if (width < 44 * scale) {
      final double room = barWidth - left - 2 * scale;
      width = room < 44 * scale ? (room > width ? room : width) : 44 * scale;
    }
    return (left, width);
  }

  // Adornment width/height and centre-Y offset from lift,
  // mirroring the dedicated renderer's switch.
  late final double w;
  late final double h;
  late final double centerY;
  double? pillLeft;
  // Glyph / group centre offsets from the adornment
  // centre, from the renderer's layout anchors (column
  // group: glyph above centre; disc kinds: both zero).
  double glyphDy = 0;
  double contentDy = 0;
  switch (shape) {
    case BottomNavShape.capsule:
    case BottomNavShape.island:
      // Sliding pill (separate/flat/labels ride the same row
      // geometry; their selected cell is cell-centred).
      final double pillW = (cellWidth - 10 * scale)
          .clamp(spec.pillMinWidth * scale, spec.pillMaxWidth * scale)
          .toDouble();
      w = pillW < cellWidth - 4 * scale
          ? pillW
          : (cellWidth - 4 * scale > 0 ? cellWidth - 4 * scale : pillW);
      h = spec.pillHeight * scale;
      centerY = barHeight / 2;
    case BottomNavShape.dualClassic:
      w = h = fitWidth(knobCap(p('knobDiameter', 42) * scale, 44),
          margin: 4);
      centerY = 23 * scale;
    case BottomNavShape.bump:
      // Disc centre on the bar top edge (lift), glyph centred
      // in the disc, label on the baseline below (lift+40).
      w = h = fitWidth(knobCap(p('knobDiameter', 56) * scale, 64),
          margin: 4);
      centerY = 0;
    case BottomNavShape.notch:
      w = h = knobCap(p('knobDiameter', 42) * scale, 46);
      centerY = 21 * scale;
    case BottomNavShape.wave:
      final (double left, double width) =
          pillGeometry(p('capsuleWidth', 88) * scale);
      pillLeft = left;
      w = width;
      h = p('capsuleHeight', 38) * scale;
      centerY = 5 * scale;
    case BottomNavShape.stack:
      w = fitWidth(p('cardWidth', 62) * scale, margin: 4);
      h = p('cardHeight', 62) * scale;
      centerY = 18 * scale;
      glyphDy = -8 * scale;
    case BottomNavShape.stretch:
      final (double left, double width) =
          pillGeometry(p('capsuleWidth', 84) * scale);
      pillLeft = left;
      w = width;
      h = p('capsuleHeight', 46) * scale;
      centerY = 32 * scale;
    case BottomNavShape.floatYield:
      // Shell: disc capped by fitWidth(knob+8) so at 7 cells
      // it shrinks centred on cx instead of shifting right.
      final double floatRoom =
          fitWidth(p('knobDiameter', 52) * scale + 8 * scale);
      final double floatDisc =
          knobCap(p('knobDiameter', 52) * scale, 64);
      w = h = floatDisc < floatRoom ? floatDisc : floatRoom;
      centerY = 4 * scale;
    case BottomNavShape.elastic:
      w = fitWidth(60 * scale);
      h = 44 * scale;
      centerY = 20 * scale;
      glyphDy = -10.5 * scale;
      contentDy = 8.5 * scale;
    case BottomNavShape.drawer:
      w = fitWidth(p('tabWidth', 54) * scale, margin: 4);
      h = p('tabHeight', 66) * scale;
      centerY = 52 * scale - h / 2;
    case BottomNavShape.dual:
      w = h = fitWidth(knobCap(p('knobDiameter', 48) * scale, 56));
      centerY = 18 * scale;
    case BottomNavShape.crescent:
      w = fitWidth(60 * scale);
      h = 52 * scale;
      centerY = 30 * scale;
      glyphDy = -8 * scale;
    case BottomNavShape.lens:
      w = h = fitWidth(knobCap(p('knobDiameter', 58) * scale, 64));
      centerY = 7 * scale;
      glyphDy = -8 * scale;
    case BottomNavShape.film:
      w = fitWidth(p('frameWidth', 54) * scale, margin: 4);
      h = p('frameHeight', 42) * scale;
      centerY = 32 * scale;
      glyphDy = -8 * scale;
    case BottomNavShape.neon:
      w = h = fitWidth(knobCap(p('knobDiameter', 54) * scale, 56));
      centerY = 17 * scale;
    case BottomNavShape.sideDock:
      // Vertical dock: selected cell centred in its column.
      w = 56 * scale;
      h = 56 * scale;
      centerY = 28 * scale;
    case BottomNavShape.groove:
      w = h = knobCap(p('knobDiameter', 48) * scale, 52);
      centerY = 38 * scale;
      glyphDy = -8 * scale;
    case BottomNavShape.capsuleString:
      // Shell: width = cell - gap*76/capsuleWidth, clamped
      // inside the cell, centred on cx.
      w = (cellWidth -
              p('capsuleGap', 12) * scale * 76 / p('capsuleWidth', 76))
          .clamp(24 * scale, cellWidth - 4 * scale)
          .toDouble();
      h = p('capsuleHeight', 50) * scale;
      centerY = 32 * scale;
    case BottomNavShape.ribbon:
      w = fitWidth(p('ribbonWidth', 54) * scale, margin: 4);
      h = 80 * scale;
      centerY = 40 * scale;
    case BottomNavShape.origami:
      final (double left, double width) = pillGeometry(72 * scale);
      pillLeft = left;
      w = width;
      h = p('capsuleHeight', 46) * scale;
      centerY = 32 * scale;
    case BottomNavShape.dots:
      final (double left, double width) = pillGeometry(84 * scale);
      pillLeft = left;
      w = width;
      h = knobCap(p('knobDiameter', 46) * scale, 56) + 2 * scale;
      centerY = 26 * scale;
    case BottomNavShape.zipper:
      // Horizontal仿真 pull plate; icon+name group centred on
      // the stamped recess (plate minus right ring zone).
      final double desired = p('sliderWidth', 50) * 1.76 * scale;
      final double cap = cellWidth + 34 * scale;
      final (double left, double width) =
          pillGeometry(desired < cap ? desired : cap);
      pillLeft = left;
      w = width;
      h = 46 * scale;
      centerY = 36 * scale;
    case BottomNavShape.domino:
      final double tile = p('tileWidth', 46) * scale;
      w = tile < cellWidth - 14 * scale
          ? tile
          : cellWidth - 14 * scale;
      h = p('tileHeight', 54) * scale;
      centerY = 30 * scale;
      glyphDy = -14 * scale;
      contentDy = -6 * scale;
    case BottomNavShape.curtain:
      w = fitWidth(p('spotWidth', 58) * scale);
      h = 58 * scale;
      centerY = 32 * scale;
      glyphDy = -8 * scale;
    case BottomNavShape.fan:
      w = fitWidth(58 * scale);
      h = 54 * scale;
      centerY = 32 * scale;
      glyphDy = -8 * scale;
    case BottomNavShape.pillCabin:
      final (double left, double width) =
          pillGeometry(p('capsuleWidth', 84) * scale);
      pillLeft = left;
      w = width;
      h = p('capsuleHeight', 44) * scale;
      centerY = 30 * scale;
    case BottomNavShape.doubleDrawer:
      // Upper drawer front spans the bar (left/right 12);
      // icon+name group centres in it, not on the cell.
      pillLeft = 12 * scale;
      w = barWidth - 24 * scale;
      h = p('upperHeight', 38) * scale;
      centerY = 3 * scale;
    case BottomNavShape.arcDock:
      w = fitWidth(60 * scale);
      h = 52 * scale;
      centerY = 30 * scale;
      glyphDy = -8 * scale;
    case BottomNavShape.magnetTrack:
      w = fitWidth(p('knobWidth', 46) * scale, margin: 4);
      h = p('knobHeight', 44) * scale;
      centerY = 24 * scale;
    case BottomNavShape.cardFan:
      w = fitWidth(p('cardWidth', 52) * scale, margin: 4);
      h = (p('cardHeight', 54) + 8) * scale;
      centerY = 25 * scale;
    case BottomNavShape.waveBuoy:
      w = fitWidth(60 * scale);
      h = 52 * scale;
      centerY = 22 * scale;
      glyphDy = -4 * scale;
      contentDy = 8 * scale;
    case BottomNavShape.minimalTicks:
      w = fitWidth(60 * scale);
      h = 48 * scale;
      centerY = 30 * scale;
      glyphDy = -8 * scale;
    case BottomNavShape.capsuleStagger:
      final (double left, double width) =
          pillGeometry(p('capsuleWidth', 58) * scale);
      pillLeft = left;
      w = width;
      h = (p('capsuleHeight', 42) + 8) * scale;
      centerY = 32 * scale;
    default:
      // Scene shapes return above; unreachable, kept so
      // the switch stays exhaustive as kinds are added.
      w = fitWidth(56 * scale);
      h = 48 * scale;
      centerY = 28 * scale;
  }
  final double left = pillLeft ?? clampLeft(w, shape == BottomNavShape.bump || shape == BottomNavShape.dualClassic ? 4 : 2);
  final Rect adornment =
      Rect.fromLTWH(left, lift + centerY - h / 2, w, h);
  // Content/glyph centres from the renderer's anchors,
  // NOT copied from the adornment rect: horizontally the
  // renderer centres the group on the adornment's own
  // left+width (clampLeft/fitWidth/pillGeometry above),
  // so comparing against the cell centre (cx) in CI
  // catches a sideways clamp shift; zipper's group
  // centres on the recess, left of the ring zone.
  // Vertically the group/glyph sit at centerY+offset.
  final double recessShift =
      shape == BottomNavShape.zipper ? 9 * scale : 0;
  final Offset contentCenter = Offset(
      left + w / 2 - recessShift, lift + centerY + contentDy);
  // Horizontal icon+name pills: glyph left of group centre.
  final bool horizontal = shape == BottomNavShape.wave ||
      shape == BottomNavShape.stretch ||
      shape == BottomNavShape.zipper ||
      shape == BottomNavShape.pillCabin ||
      shape == BottomNavShape.capsuleStagger ||
      shape == BottomNavShape.doubleDrawer;
  final Offset glyphCenter = horizontal
      ? Offset(contentCenter.dx - 14 * scale, contentCenter.dy)
      : Offset(contentCenter.dx, lift + centerY + glyphDy);
  return BottomNavAdornmentGeometry(
    adornment: adornment,
    contentCenter: contentCenter,
    glyphCenter: glyphCenter,
    cellCenterX: cx,
    lift: lift,
    barHeight: barHeight,
  );
}
