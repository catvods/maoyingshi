import 'dart:math' as math;

import 'package:flutter/services.dart' show MethodChannel;
import 'package:material_ui/material_ui.dart';

import 'bottom_nav_style.dart';
import 'home_theme.dart';
import 'merged_theme.dart';
import 'theme_code_editor_page.dart' show ThemeSourceError, validateThemeSource;
import 'ui_glass.dart';
import 'ui_style.dart';

/// 随机主题： one tap randomizes everything the theme surface can
/// change — 主页结构、浅深双套配色、界面风格、底栏预设（41 种）、
/// 液态玻璃与全局玻璃（开关/模糊/通透度）、海报形状与组件细调
/// （圆角/布局/列数/字号/间距/chip 形状/标题字体等）— applies it
/// immediately and persists it, so a restart keeps the result.
/// The structure dice covers the editor's whole structure list:
/// 默认主题结构 / 自定义结构 (its拼版 sections shuffled, 分类条
/// and 海报墙 always on so the home never blanks) / every
/// built-in template / the user's own imported sources （沉浸
/// 轮播 included when imported — preserve-mode materialization
/// keeps its nativeImmersive meta, so it renders through the
/// native immersive home with its category/filter/display
/// entries intact）。 代码结构 is not a dice face: a code
/// structure in effect is held as the record's code draft, so
/// switching back in the editor loses nothing.
///
/// Persistence shape: the randomized parameters land in ONE
/// dedicated user merged record （随机主题， identified by name +
/// [randomThemeMarker] description), created on first tap and
/// updated in place on every later tap — repeated taps never
/// pile up records in 我的， and the three stored states stay
/// consistent because the record goes through the exact same
/// save + apply path as the parametric editor (saveMergedTheme
/// writes theme_profile_v2_json, applyMergedTheme writes
/// merged_theme_id + home_theme_id). The rolled structure is
/// materialized exactly like the editor's save (preserve mode,
/// so designStyle / nativeDesign / nativeImmersive / barOpacity
/// keys the form does not own survive); a structure whose
/// source cannot be read or validated retries another face
/// and only then falls back to 自定义/默认， never blanking
/// the home or failing the whole roll.
///
/// The bottom-bar preset is declared by the record AND picked
/// manually afterwards (pickManual last), so the manual-win
/// state is what persists: replaying the same theme on cold
/// start cannot override it, and the declaration alone would
/// name the same preset anyway.
///
/// Readability bounds: palettes come from the editor's 随机配色
/// recipe （浅底 L≈0.95 / 深底 L≈0.09, accent L 0.42/0.72) with
/// small jitter inside the safe band, and the host resolver
/// still clamps primary/focus contrast on top. Glass
/// translucency is capped (global ≤60%, liquid ≤65%) and blur
/// stays ≥6dp while a glass switch is on, so a random roll
/// never produces see-through overlapped text. The existing
/// rule that a theme's declared barOpacity wins over the
/// translucency slider while liquid glass is on is untouched:
/// navigationOpacity is part of the randomized record.
///
/// Every tap visibly changes: the hue moves at least 40° from
/// the previous roll, and the home structure / interface
/// style / bottom-bar preset are picked different from the
/// ones currently in effect (and from the previous roll's
/// structure). Anything randomized stays manually changeable
/// afterwards through the usual pages/editor.

const String randomThemeName = '随机主题';
const String randomThemeMarker = '点「随机主题」自动生成，可在编辑器里改';

const MethodChannel _channel =
    MethodChannel('com.github.maoyingshi.osc.tv/ui_config');

/// The dedicated random record, when one exists.
MergedThemeRecord? randomThemeRecord() {
  for (final MergedThemeRecord record in mergedUserThemes.value) {
    if (record.params.name == randomThemeName &&
        record.params.description.startsWith(randomThemeMarker)) {
      return record;
    }
  }
  return null;
}

T _pickDifferent<T>(math.Random random, List<T> options, T current) {
  final List<T> rest = <T>[
    for (final T option in options)
      if (option != current) option,
  ];
  return rest[random.nextInt(rest.length)];
}

double _range(math.Random random, double lo, double hi) =>
    lo + random.nextDouble() * (hi - lo);

/// One harmonious 浅深双套 palette pair from a single hue — the
/// editor's 随机配色 recipe, jittered inside its safe lightness
/// band so text/background contrast stays readable in both
/// modes (the host resolver clamps further on apply).
({MergedPalette light, MergedPalette dark}) _randomDualPalette(
    math.Random random, double hue) {
  final double saturation = _range(random, 0.45, 0.85);
  String hsl(double h, double s, double l) => mergedColorHex(
      HSLColor.fromAHSL(1, h % 360, s.clamp(0.0, 1.0), l.clamp(0.0, 1.0))
          .toColor());
  MergedPalette make(bool dark) => MergedPalette(
        accent: hsl(hue, saturation,
            dark ? _range(random, 0.68, 0.76) : _range(random, 0.38, 0.46)),
        background: hsl(hue, saturation * 0.35,
            dark ? _range(random, 0.07, 0.11) : _range(random, 0.93, 0.97)),
        gradient: hsl(hue + 28, saturation * 0.45,
            dark ? _range(random, 0.15, 0.20) : _range(random, 0.82, 0.88)),
        surface: hsl(hue, saturation * 0.25,
            dark ? _range(random, 0.13, 0.17) : _range(random, 0.97, 0.995)),
      );
  return (light: make(false), dark: make(true));
}


/// One face of the structure dice: a structure id ('' 默认 /
/// 'custom' 自定义 / a catalog template id / a user source id)
/// with its display label and roll weight. Weights are per
/// category, split evenly inside it, so 默认/自定义/我的源码
/// actually come up instead of drowning in the ~44 templates.
typedef _StructureFace = ({String id, String label, double weight});

List<_StructureFace> _structureFaces(MergedThemeRecord? existing) {
  // The random record's own materialized source (and any held
  // code draft) must never be a face: rolling it would nest
  // the previous roll inside itself.
  final Set<String> excluded = <String>{
    if (existing != null) existing.structureSourceId,
    if (existing != null) existing.params.codeDraftSourceId,
  }..remove('');
  final List<HomeThemeEntry> templates = <HomeThemeEntry>[
    for (final HomeThemeEntry entry in homeThemeCatalog)
      if (entry.id.isNotEmpty) entry,
  ];
  final List<HomeThemeEntry> mine = <HomeThemeEntry>[
    for (final HomeThemeEntry entry in userThemes.value)
      if (!excluded.contains(entry.id)) entry,
  ];
  return <_StructureFace>[
    (id: '', label: '默认主题结构', weight: 18),
    (id: 'custom', label: '自定义结构', weight: 18),
    for (final HomeThemeEntry entry in templates)
      (id: entry.id, label: entry.name, weight: 46 / templates.length),
    for (final HomeThemeEntry entry in mine)
      (id: entry.id, label: '${entry.name}（我的源码）', weight: 18 / mine.length),
  ];
}

/// Applies one full random roll based on [base] (the live
/// theme's parameters; its structure is one of the faces the
/// dice avoids, so the home visibly restructures).
/// Returns a one-line summary for the toast. Throws on host
/// failure; nothing is half-applied by design order — the
/// record saves and applies first, then style/bar/glass follow,
/// each through its own persisted setter.
Future<String> applyRandomTheme(MergedThemeParams base) async {
  final math.Random random = math.Random();
  final MergedThemeRecord? existing = randomThemeRecord();

  // Hue at least 40° away from the previous roll's accent, so
  // consecutive taps never land on a near-identical palette.
  double hue = random.nextDouble() * 360;
  final Color? previousAccent =
      mergedHexColor(existing?.params.palette.accent ?? '');
  if (previousAccent != null) {
    final double previousHue = HSLColor.fromColor(previousAccent).hue;
    double delta = (hue - previousHue).abs() % 360;
    if (delta > 180) delta = 360 - delta;
    if (delta < 40) hue = (previousHue + 40 + random.nextDouble() * 280) % 360;
  }
  final ({MergedPalette light, MergedPalette dark}) dual =
      _randomDualPalette(random, hue);

  final UiStyle style =
      _pickDifferent(random, UiStyle.values, uiStyle.value);
  final BottomNavStyle preset = _pickDifferent(
      random, BottomNavStyle.values, bottomNavStyleController.effective.value);

  // Poster shape / columns / ratio live in the 自定义结构
  // definition; sections keep their order and switches.
  final CustomHomeDefinition custom =
      CustomHomeDefinition.parse(base.customJson);
  custom.posterShape = _pickDifferent(
    random,
    <String>[
      for (final (String id, String _) in CustomHomeDefinition.shapeCatalog)
        id,
    ],
    custom.posterShape,
  );
  custom.posterColumns =
      <int>[0, 3, 4, 5][random.nextInt(4)];
  custom.posterRatio = CustomHomeDefinition
      .ratioCatalog[random.nextInt(CustomHomeDefinition.ratioCatalog.length)]
      .$1;
  // 自定义结构拼版： shuffle the middle sections and roll
  // their switches; 站源标题 stays first, 分类条 + 海报墙 stay
  // last and always on, so a custom roll still has its
  // category entry and content wall (never a blank home).
  final Map<String, CustomHomeSection> sectionById =
      <String, CustomHomeSection>{
    for (final CustomHomeSection section in custom.sections)
      section.id: section,
  };
  final List<CustomHomeSection> middle = <CustomHomeSection>[
    for (final String id in <String>['banner', 'continue', 'ai', 'widgets'])
      if (sectionById[id] != null) sectionById[id]!,
  ]..shuffle(random);
  for (final CustomHomeSection section in middle) {
    section.on = random.nextDouble() < 0.7;
  }
  if (middle.every((CustomHomeSection section) => !section.on) &&
      middle.isNotEmpty) {
    middle.first.on = true;
  }
  custom.sections
    ..clear()
    ..addAll(<CustomHomeSection>[
      if (sectionById['topbar'] != null)
        sectionById['topbar']!..on = true,
      if (sectionById['search'] != null)
        sectionById['search']!..on = random.nextDouble() < 0.85,
      ...middle,
      if (sectionById['tabs'] != null) sectionById['tabs']!..on = true,
      if (sectionById['grid'] != null) sectionById['grid']!..on = true,
    ]);

  final List<String> titleFonts = <String>[
    'sans',
    'serif',
    'wenkai',
    'mono',
    if (base.titleFont.startsWith('userfont-')) base.titleFont,
  ];
  final String titleFont = titleFonts[random.nextInt(titleFonts.length)];

  // Structure dice: different from the structure in effect
  // AND from the previous roll's, so consecutive taps always
  // restructure the home. The weighted pick retries a few
  // faces at materialization time below; this list is the
  // roll order (first = the face that should land).
  final Set<String> avoidStructures = <String>{
    base.structureId,
    if (existing != null) existing.params.structureId,
  };
  final List<_StructureFace> faces = <_StructureFace>[
    for (final _StructureFace face in _structureFaces(existing))
      if (!avoidStructures.contains(face.id)) face,
  ];
  final List<_StructureFace> rollOrder = <_StructureFace>[];
  final List<_StructureFace> pool = List<_StructureFace>.of(faces);
  while (pool.isNotEmpty && rollOrder.length < 4) {
    double total = 0;
    for (final _StructureFace face in pool) {
      total += face.weight;
    }
    double needle = random.nextDouble() * total;
    int picked = pool.length - 1;
    for (int i = 0; i < pool.length; i++) {
      needle -= pool[i].weight;
      if (needle <= 0) {
        picked = i;
        break;
      }
    }
    rollOrder.add(pool.removeAt(picked));
  }
  // 自定义/默认 as the guaranteed landing faces (no source to
  // fail), whichever the dice did not already avoid.
  for (final _StructureFace face in <_StructureFace>[
    (id: 'custom', label: '自定义结构', weight: 0),
    (id: '', label: '默认主题结构', weight: 0),
  ]) {
    if (!rollOrder.any((_StructureFace f) => f.id == face.id)) {
      rollOrder.add(face);
    }
  }
  final String structureId = rollOrder.first.id;
  // A code structure in effect becomes the held draft; an
  // existing draft rides along untouched.
  final String heldDraft = base.structureId == 'code'
      ? (base.codeSourceId.isNotEmpty
          ? base.codeSourceId
          : (existing?.structureSourceId ?? ''))
      : base.codeDraftSourceId;
  final MergedThemeParams params = MergedThemeParams(
    name: randomThemeName,
    description: randomThemeMarker,
    structureId: structureId,
    palette: dual.light,
    titleFont: titleFont,
    layout: <String>['posters', 'landscape', 'compact'][random.nextInt(3)],
    hero: random.nextBool(),
    heroHeight: _range(random, 160, 320),
    gridColumns: 2 + random.nextInt(3),
    cardRadius: _range(random, 2, 32),
    floatingNavigation: random.nextBool(),
    glassNavigation: random.nextBool(),
    // Declared bar opacity (wins over the translucency slider
    // while liquid glass is on): kept in the readable band.
    navigationOpacity: _range(random, 0.45, 0.9),
    navigationStyle: preset.id,
    customJson: custom.encode(),
    dualJson: dualPalettesToJson(dual.light, dual.dark),
    fineJson: fineTuneToJson(ThemeFineTune(
      cardShadow: _range(random, 0, 16),
      fontScale: _range(random, 0.92, 1.15),
      spacingScale: _range(random, 0.85, 1.35),
      chipShape: <String>['auto', 'pill', 'rounded', 'square']
          [random.nextInt(4)],
    )),
    fontName: titleFont.startsWith('userfont-') ? base.fontName : '',
    codeSourceId: '',
    codeDraftSourceId: heldDraft,
  );

  // Materialize the rolled structure exactly like the
  // editor's save: default/custom render on the built-in
  // home (no source); a template or imported source is
  // re-read and re-headed (preserve mode keeps designStyle /
  // nativeDesign / nativeImmersive / barOpacity). A face
  // whose source cannot be read, validated or imported
  // retries the next face in roll order instead of failing
  // the whole roll or blanking the home; 自定义/默认 at the
  // tail always land.
  String sourceId = '';
  String structureLabel = rollOrder.first.label;
  for (final _StructureFace face in rollOrder) {
    params.structureId = face.id;
    structureLabel = face.label;
    if (face.id.isEmpty || face.id == 'custom') {
      sourceId = '';
      break;
    }
    String? source;
    try {
      source = await loadThemeText(face.id);
    } catch (_) {
      source = null;
    }
    if (source == null || source.trim().isEmpty) continue;
    String text = themeSourceWithMeta(source, params, preserve: true);
    text = bakeCardRadiusIntoSource(text, params.cardRadius);
    if (validateThemeSource(text) != null) continue;
    final HomeThemeEntry? imported = await importUserThemeText(text);
    if (imported == null) continue;
    sourceId = imported.id;
    break;
  }
  // The bar declaration identity keys on the landed
  // structure (see pickManual below).
  final String landedStructureId = params.structureId;

  final String? oldSourceId = existing?.structureSourceId;
  final String savedId = await saveMergedTheme(
    id: existing?.id,
    params: params,
    structureSourceId: sourceId,
  );
  // Apply through the same path as tapping the card, so
  // merged_theme_id / home_theme_id / profile move together
  // and every notifier refreshes (no stale library card).
  MergedThemeEntry? entry;
  for (final MergedThemeEntry e in mergedRecordEntries(mergedUserThemes.value)) {
    if (e.id == savedId) entry = e;
  }
  if (entry == null || !await applyMergedTheme(entry)) {
    throw StateError('随机主题应用失败');
  }
  // Retire the previous roll's materialized source once the
  // record points at the new one (same sharing rules as the
  // editor: another record or a standalone selection keeps it).
  if (oldSourceId != null &&
      oldSourceId.isNotEmpty &&
      oldSourceId != sourceId &&
      oldSourceId != params.codeDraftSourceId) {
    final bool shared = mergedUserThemes.value.any(
        (MergedThemeRecord r) =>
            r.id != savedId &&
            (r.structureSourceId == oldSourceId ||
                r.params.codeDraftSourceId == oldSourceId));
    final bool standalone =
        homeThemeId.value == oldSourceId && mergedThemeId.value != savedId;
    if (!shared && !standalone) {
      try {
        await deleteUserTheme(oldSourceId);
      } catch (_) {
        // A leftover file is harmless; the roll is applied.
      }
    }
  }

  await pickUiStyle(style);

  // Glass: both switches and their parameters, translucency
  // capped and blur floored while on (see file comment).
  final bool liquidGlass = random.nextBool();
  final bool globalGlass = random.nextBool();
  await _channel.invokeMethod<void>('setGlassSettings', <String, Object?>{
    'liquidGlass': liquidGlass,
    'glassBlur': 6 + random.nextInt(19),
    'glassDistortion': random.nextInt(31),
    'glassTranslucency': 15 + random.nextInt(51),
    'glassDispersion': random.nextBool(),
    'glassGlobal': globalGlass,
    'glassGlobalBlur': 6 + random.nextInt(19),
    'glassGlobalTranslucency': 15 + random.nextInt(46),
  });
  await loadUiConfig();

  // Bottom-bar preset last, as a manual pick under the new
  // theme's declaration identity, so the manual win persists
  // and a cold-start replay of this theme cannot override it.
  bottomNavStyleController.applyTheme(
      preset, '$landedStructureId|${preset.id}');
  await bottomNavStyleController.pickManual(preset);

  return '已随机：$structureLabel · ${style.displayName}风格 · '
      '${preset.displayName}底栏 · 液态玻璃${liquidGlass ? '开' : '关'} · '
      '全局玻璃${globalGlass ? '开' : '关'}';
}
