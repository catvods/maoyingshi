import 'dart:math' as math;

import 'package:flutter/services.dart' show MethodChannel;
import 'package:material_ui/material_ui.dart';

import 'bottom_nav_style.dart';
import 'home_theme.dart';
import 'live_theme.dart';
import 'merged_theme.dart';
import 'theme_code_editor_page.dart' show validateThemeSource;
import 'ui_glass.dart';
import 'ui_style.dart';

/// 随机主题： one tap randomizes everything the theme surface can
/// change — 主页结构、浅深双套配色、界面风格、底栏预设（随机池 = 本体 4 种 + 已导入外置预设）、
/// 液态玻璃与全局玻璃（开关/模糊/通透度）、海报形状与组件细调
/// （圆角/布局/列数/字号/间距/chip 形状/标题字体等）— applies it
/// immediately and persists it, so a restart keeps the result.
/// The structure dice covers the editor's whole structure list:
/// 默认主题结构 / 自定义结构 (the user's拼版 order and section
/// switches — 搜索条 included — are left exactly as they set
/// them; only the structure choice itself is rolled) / every
/// built-in template / the user's own imported sources （沉浸
/// 轮播 included when imported — preserve-mode materialization
/// keeps its nativeImmersive meta, so it renders through the
/// native immersive home with its category/filter/display
/// entries intact）。 代码结构 is not a dice face: a code
/// structure in effect is held as the record's code draft, so
/// switching back in the editor loses nothing.
///
/// Persistence shape: the randomized parameters land in ONE
/// dedicated user merged record （随机主题， identified by the
/// stable [MergedThemeParams.randomTheme] flag packed in its
/// custom JSON — name/description are user-editable, so
/// renaming the record never makes the next tap create a
/// second one; a pre-flag record is still found by its legacy
/// name + [randomThemeMarker] description and gains the flag
/// on the next roll), created on first tap and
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

/// The dedicated random record, when one exists. Found by the
/// stable flag first, so a renamed/re-described record is
/// still the one updated; the legacy name + marker match only
/// adopts a record created before the flag existed (it gains
/// the flag on the next roll's save).
MergedThemeRecord? randomThemeRecord() {
  for (final MergedThemeRecord record in mergedUserThemes.value) {
    if (record.params.randomTheme) return record;
  }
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

List<_StructureFace> _structureFaces() {
  // No merged record's materialized copy or held code draft
  // may be a face — the random record's own or any other
  // record's. A copy's id differs from the structure it came
  // from, so the avoid-current/previous logic cannot see
  // through it: rolling one would land on the structure
  // already in effect (only the palette changes) while the
  // toast misreports the copy as an imported source, and a
  // code draft would surface code the user never picked as a
  // structure. Same owned set mergedUserSourceEntries uses
  // to keep copies/drafts out of 我的源码.
  final Set<String> excluded = <String>{
    for (final MergedThemeRecord record in mergedUserThemes.value)
      record.structureSourceId,
    for (final MergedThemeRecord record in mergedUserThemes.value)
      if (record.params.codeDraftSourceId.isNotEmpty)
        record.params.codeDraftSourceId,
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
  // 光影活主题 is one face of the dice (~18%): landing on it
  // enables the whole flagship combination (its snapshot is the
  // pre-roll state, so closing it returns there). A normal roll
  // while the flagship is on stops the live engine without
  // restoring — the roll overwrites every axis anyway.
  if (random.nextDouble() < 0.18 && !liveThemeEnabled.value) {
    await enableLiveTheme();
    return '已随机：光影活主题（旗舰组合）· 沉浸轮播主页 · 液态玻璃底栏 · 海报活取色';
  }
  if (liveThemeEnabled.value) {
    await disableLiveTheme(restore: false);
  }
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
  // Random pool = the 4 builtin presets + imported
  // definitions （预设外置）: unimported external presets are
  // never rolled.
  final BottomNavPresetDef preset = _pickDifferent(
      random,
      bottomNavStyleController.availableDefs,
      bottomNavStyleController.effectiveDef.value);

  // Poster shape / columns / ratio live in the 自定义结构
  // definition and roll like the other component fine-tune.
  // The拼版 itself — section order and every switch, 搜索条
  // included — is the user's arrangement and is NOT re-rolled:
  // the dice picks the structure, it does not reshuffle a
  // layout the user composed (a roll used to close the search
  // bar ~15% of the time and shuffle the middle sections).
  // The拼版 that survives is the live theme's own when it
  // carries one: a user who switched to a 自定义结构 and
  // arranged it, then taps random, must not have the search
  // bar / section order silently replaced by an old random
  // record's拼版 on the first roll. Only a base with no
  // definition of its own (catalog/palette card) falls back
  // to the random record's. Consecutive rolls are unaffected:
  // there the live base IS the random record.
  final CustomHomeDefinition custom = CustomHomeDefinition.parse(
      base.customJson.isNotEmpty
          ? base.customJson
          : (existing?.params.customJson ?? ''));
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
  //
  // Avoidance is by structure identity, not raw id: the live
  // structure may be named by a record's materialized copy id
  // (homeThemeId, or a base resolved from it), whose origin
  // structure is the face that must not come up again. Map
  // every candidate through the records that own it — a
  // copy/draft id resolves to its record's structureRef, the
  // live merged record contributes its own identity too.
  String structureIdentity(String id) {
    if (id.isEmpty) return id;
    for (final MergedThemeRecord record in mergedUserThemes.value) {
      if (record.structureSourceId == id ||
          record.params.codeDraftSourceId == id) {
        return record.params.structureId;
      }
    }
    return id;
  }

  final Set<String> avoidStructures = <String>{
    structureIdentity(base.structureId),
    if (existing != null) existing.params.structureId,
    for (final MergedThemeRecord record in mergedUserThemes.value)
      if (record.id == mergedThemeId.value) record.params.structureId,
    if (homeThemeId.value.isNotEmpty)
      structureIdentity(homeThemeId.value),
  };
  final List<_StructureFace> faces = <_StructureFace>[
    for (final _StructureFace face in _structureFaces())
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
  // fail) — but only when the dice is not avoiding them: the
  // fallback used to ignore the avoid set, so a run of
  // materialization failures could land right back on the
  // current/previous structure. When both are avoided
  // (current 自定义， previous 默认 or vice versa), a template
  // face the dice did not pick pads the tail instead; the
  // materialization loop's last resort below still guarantees
  // a landing if even that fails.
  for (final _StructureFace face in <_StructureFace>[
    (id: 'custom', label: '自定义结构', weight: 0),
    (id: '', label: '默认主题结构', weight: 0),
  ]) {
    if (!avoidStructures.contains(face.id) &&
        !rollOrder.any((_StructureFace f) => f.id == face.id)) {
      rollOrder.add(face);
    }
  }
  if (!rollOrder
      .any((_StructureFace f) => f.id.isEmpty || f.id == 'custom')) {
    for (final _StructureFace face in faces) {
      if (face.id.isNotEmpty &&
          face.id != 'custom' &&
          !rollOrder.any((_StructureFace f) => f.id == face.id)) {
        rollOrder.add(face);
        break;
      }
    }
  }
  if (rollOrder.isEmpty) {
    // No face survived avoidance (empty catalog + both
    // guaranteed faces avoided): 自定义 is the only landing.
    rollOrder.add((id: 'custom', label: '自定义结构', weight: 0));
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
    // A renamed/re-described random record keeps the user's
    // text; identity is the flag below, not the name.
    name: existing?.params.name ?? randomThemeName,
    description: existing?.params.description ?? randomThemeMarker,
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
    // Theme declarations name a kind id only: a custom
    // copy's own id parses to null in the shell (never takes
    // effect) while the editor showed the copy's name. The
    // copy itself still applies via pickManualDef below.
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
    randomTheme: true,
  );

  // Materialize the rolled structure exactly like the
  // editor's save: default/custom render on the built-in
  // home (no source); a template or imported source is
  // re-read and re-headed (preserve mode keeps designStyle /
  // nativeDesign / nativeImmersive / barOpacity). A face
  // whose source cannot be read, validated or imported
  // retries the next face in roll order instead of failing
  // the whole roll or blanking the home. The tail respects
  // the avoid set (see above); only if every face in the
  // order fails to materialize does the last resort below
  // land on a guaranteed face, preferring one the dice was
  // not avoiding.
  String sourceId = '';
  String structureLabel = rollOrder.first.label;
  bool landed = false;
  for (final _StructureFace face in rollOrder) {
    params.structureId = face.id;
    structureLabel = face.label;
    if (face.id.isEmpty || face.id == 'custom') {
      sourceId = '';
      landed = true;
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
    landed = true;
    break;
  }
  if (!landed) {
    // Every rolled face failed (sources unreadable/invalid).
    // Land on 自定义/默认， whichever the dice was not
    // avoiding; if both were avoided, 自定义 still beats a
    // record pointing at a structure with no source.
    final bool customAvoided = avoidStructures.contains('custom');
    final bool defaultAvoided = avoidStructures.contains('');
    params.structureId =
        customAvoided && !defaultAvoided ? '' : 'custom';
    structureLabel =
        params.structureId.isEmpty ? '默认主题结构' : '自定义结构';
    sourceId = '';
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
      preset.id, '$landedStructureId|${preset.id}');
  await bottomNavStyleController.pickManualDef(preset);

  return '已随机：$structureLabel · ${style.displayName}风格 · '
      '${preset.name}底栏 · 液态玻璃${liquidGlass ? '开' : '关'} · '
      '全局玻璃${globalGlass ? '开' : '关'}';
}
