import 'dart:async' show unawaited;
import 'dart:convert' show jsonDecode, jsonEncode;
import 'dart:math' as math;

import 'package:flutter/services.dart'
    show MethodChannel, PlatformException;
import 'package:material_ui/material_ui.dart';

import 'bottom_nav_style.dart';
import 'color_picker.dart';
import 'global_theme.dart';
import 'home_theme.dart';
import 'merged_theme.dart';
import 'poster_shape.dart';
import 'theme_code_editor_page.dart';
import 'title_font_loader.dart';
import 'ui_glass.dart';
import 'ui_style.dart';

/// The parametric theme editor, modeled on LeeCat's 新增我的主题
/// dialog: name, description, a palette preset dropdown feeding
/// four hex colours （主色 / 背景色 / 渐变色 / 面板色 — LeeCat's
/// accent / backgroundColors / surfaceColor), a structure dropdown
/// and a title-font dropdown — plus the component section the
/// meta model carries （布局 / 轮播 / 列数 / 圆角 / 导航）, because a
/// theme here is components as much as colours.
///
/// Saving materializes a user source theme: the structure's RFW
/// source with its leecat meta header rewritten to the form's
/// parameters, saved through the existing import path, and a merged
/// record binding that source to the palette (host-side). The
/// bridge and the shell bar read the parameters back out of the
/// meta, so what the form sets is what renders. Built-ins are never
/// overwritten; editing a record saves a fresh source and re-points
/// the record. Pops with the saved record's id.
class ThemeEditorPage extends StatefulWidget {
  const ThemeEditorPage({super.key, this.initial, this.editingId});

  /// Prefill: a record's parameters when editing, a catalog entry's
  /// when creating from a template, null for a blank new theme.
  final MergedThemeParams? initial;

  /// The merged record being edited, when [initial] came from one.
  final String? editingId;

  @override
  State<ThemeEditorPage> createState() => _ThemeEditorPageState();
}

/// Builds the editor prefill for a catalog or user card: its
/// palette and structure, with the structure's component defaults
/// (or the record's own parameters for a merged record).
MergedThemeParams paramsFromMergedEntry(MergedThemeEntry entry) {
  if (entry.record != null) {
    final MergedThemeParams p = entry.record!.params;
    return MergedThemeParams(
      name: p.name,
      description: p.description,
      structureId: p.structureId,
      palette: p.palette,
      titleFont: p.titleFont,
      layout: p.layout,
      hero: p.hero,
      heroHeight: p.heroHeight,
      gridColumns: p.gridColumns,
      cardRadius: p.cardRadius,
      floatingNavigation: p.floatingNavigation,
      glassNavigation: p.glassNavigation,
      navigationOpacity: p.navigationOpacity,
      navigationStyle: p.navigationStyle,
      customJson: p.customJson,
      dualJson: p.dualJson,
      fineJson: p.fineJson,
      fontName: p.fontName,
      // A 代码结构 record's edited code lives in its materialized
      // source; carry the pointer so editing/copying brings the
      // code back instead of re-seeding from a template.
      codeSourceId: p.structureId == 'code'
          ? entry.record!.structureSourceId
          : p.codeDraftSourceId,
      codeDraftSourceId: p.codeDraftSourceId,
    );
  }
  // A null structureId is a palette-only card (structure untouched
  // on apply): editing it starts from the first catalog structure.
  // An empty one is the built-in default home itself — the editor's
  // 默认主题结构 — and stays empty.
  final String structureId = entry.structureId ?? homeThemeCatalog[1].id;
  final MergedComponentDefaults defaults =
      componentDefaultsFor(structureId);
  // A user source theme's meta header (an editor-materialized or
  // imported .lzt) carries the full parameter set — dual palettes,
  // fine-tune, imported font, component values. Copying/editing
  // such a card must carry them into the form, not reset them to
  // the structure defaults; the catalog defaults only fill what
  // the meta does not declare. The declared bottom-bar style
  // likewise comes from the card (catalog entries declare it in
  // the catalog, user entries parse it from the same meta).
  Map<dynamic, dynamic> meta = const <dynamic, dynamic>{};
  final String metaJson = entry.homeEntry?.metaJson ?? '';
  if (metaJson.isNotEmpty) {
    try {
      final Object? decoded = jsonDecode(metaJson);
      if (decoded is Map) meta = decoded;
    } catch (_) {
      // A malformed meta copies as the catalog defaults.
    }
  }
  String metaText(String key, String fallback) {
    final Object? value = meta[key];
    return value is String && value.isNotEmpty ? value : fallback;
  }

  double metaNumber(String key, double fallback) {
    final Object? value = meta[key];
    return value is num ? value.toDouble() : fallback;
  }

  bool metaFlag(String key, bool fallback) {
    final Object? value = meta[key];
    return value is bool ? value : fallback;
  }

  String metaJsonText(String key) {
    final Object? value = meta[key];
    return value is Map ? jsonEncode(value) : '';
  }

  MergedPalette? metaPalette() {
    final Object? backgrounds = meta['backgroundColors'];
    if (backgrounds is! List || backgrounds.length < 2) return null;
    final String accent = metaText('accent', '');
    final String background = '${backgrounds[0]}';
    final String gradient = '${backgrounds[1]}';
    if (mergedHexColor(accent) == null ||
        mergedHexColor(background) == null ||
        mergedHexColor(gradient) == null) {
      return null;
    }
    final String surface = metaText('surfaceColor', background);
    return MergedPalette(
      accent: accent,
      background: background,
      gradient: gradient,
      surface: mergedHexColor(surface) == null ? background : surface,
    );
  }

  return MergedThemeParams(
    name: entry.name,
    description: metaText('description', ''),
    structureId: structureId,
    palette: metaPalette() ??
        entry.palette ??
        globalPalettes[entry.globalId ?? ''] ??
        globalPalettes['']!,
    titleFont: metaText('titleFont', defaults.titleFont),
    layout: metaText('layout', defaults.layout),
    hero: metaFlag('hero', defaults.hero),
    heroHeight: metaNumber('heroHeight', 220),
    gridColumns: metaNumber('gridColumns', 3).round().clamp(2, 4).toInt(),
    cardRadius: metaNumber('cardRadius', defaults.cardRadius),
    floatingNavigation:
        metaFlag('floatingNavigation', defaults.floatingNavigation),
    glassNavigation:
        metaFlag('glassNavigation', defaults.glassNavigation),
    navigationOpacity:
        metaNumber('navigationOpacity', defaults.navigationOpacity),
    navigationStyle: BottomNavStyle.fromId(
            metaText('navigationStyle', entry.homeEntry?.barStyle?.id ?? ''))
        ?.id,
    customJson: metaJsonText('custom'),
    dualJson: metaJsonText('dual'),
    fineJson: metaJsonText('fine'),
    fontName: metaText('fontName', ''),
    codeSourceId: metaText('codeDraftSourceId', ''),
    codeDraftSourceId: metaText('codeDraftSourceId', ''),
  );
}

class _ThemeEditorPageState extends State<ThemeEditorPage>
    with WidgetsBindingObserver {
  late final TextEditingController _name;
  late final TextEditingController _description;
  late final TextEditingController _accent;
  late final TextEditingController _background;
  late final TextEditingController _gradient;
  late final TextEditingController _surface;

  late String _structureId;
  late String _titleFont;
  late String _layout;
  late bool _hero;
  late double _heroHeight;
  late int _gridColumns;
  late double _cardRadius;
  late bool _floatingNavigation;
  late bool _glassNavigation;
  late double _navigationOpacity;
  /// The bottom-nav style this theme declares (one of the seven
  /// [BottomNavStyle] ids), or null for “不声明”: applying the
  /// theme then leaves the current bar style alone. Picked in the
  /// 组件 section below; saved into the meta header by [_withMeta]
  /// and into the record by [_collect].
  late String? _navigationStyle;

  /// The 自定义结构 definition being edited. Loaded from the
  /// record whatever structure it currently uses and always saved
  /// back, so switching structure away and back keeps the拼版.
  late final CustomHomeDefinition _custom;

  /// The 代码结构 source being edited (structureId 'code'), held
  /// in the form whatever structure is currently selected — like
  /// [_custom], switching to 默认 / 自定义 / a template and back
  /// never loses the code. Null until code editing first opens
  /// (or the record's saved code loads). [_codeSeed] is the text
  /// it started from, for the 已修改 marker; [_codeOrigin] says
  /// where that seed came from.
  String? _codeSource;
  String? _codeSeed;
  String _codeOrigin = '';
  bool _openingCode = false;

  /// Stored draft pointer (see MergedThemeParams.codeDraftSourceId):
  /// kept even when the draft text failed to load, so saving the
  /// form never deletes code it could not read.
  String _draftSourceId = '';

  /// A stored draft the user explicitly cleared in the code
  /// page; its file is retired on the next successful save.
  String _retiredDraftSourceId = '';

  /// Serialized form state at open (and after a successful
  /// save); leaving with a different snapshot asks first, so
  /// code saved back into the editor is never dropped by an
  /// unguarded back press.
  String? _initialSnapshot;

  /// 浅深双套： the four controllers edit one set at a time
  /// ([_editDark] picks which); the other set waits in
  /// [_otherPalette]. Single-set themes keep [_dual] false and
  /// save exactly as before.
  bool _dual = false;
  bool _editDark = false;
  MergedPalette? _otherPalette;

  /// 组件细调 being edited (see ThemeFineTune).
  late double _cardShadow;
  late double _fontScale;
  late double _spacingScale;
  late String _chipShape;

  /// Imported title font display name ('' = built-in font).
  late String _fontName;

  /// Colour history (host-persisted) + the field swatches apply to.
  List<String> _colorHistory = <String>[];
  late TextEditingController _activeColor;
  String _activeColorLabel = '主色';
  bool _saving = false;

  static const MethodChannel _channel =
      MethodChannel('com.github.maoyingshi.osc.tv/ui_config');

  /// The materialized source the record being edited owns, so a
  /// re-save can retire it once the record points at the new one.
  String? _oldSourceId;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    final MergedThemeParams initial = widget.initial ??
        MergedThemeParams(
          name: '我的主题',
          structureId: 'design-night',
          palette: paletteForHomeEntry(homeThemeEntry('design-night'))!,
        );
    _name = TextEditingController(text: initial.name);
    _description = TextEditingController(text: initial.description);
    _accent = TextEditingController(text: initial.palette.accent);
    _background = TextEditingController(text: initial.palette.background);
    _gradient = TextEditingController(text: initial.palette.gradient);
    _surface = TextEditingController(text: initial.palette.surface);
    _structureId = initial.structureId;
    _titleFont = initial.titleFont;
    _layout = initial.layout;
    _hero = initial.hero;
    _heroHeight = initial.heroHeight;
    _gridColumns = initial.gridColumns;
    _cardRadius = initial.cardRadius;
    _floatingNavigation = initial.floatingNavigation;
    _glassNavigation = initial.glassNavigation;
    _navigationOpacity = initial.navigationOpacity;
    _navigationStyle = initial.navigationStyle;
    _custom = CustomHomeDefinition.parse(initial.customJson);
    final ({MergedPalette light, MergedPalette dark})? dual =
        dualPalettesOf(initial);
    if (dual != null) {
      _dual = true;
      _editDark = false;
      _otherPalette = dual.dark;
      _accent.text = dual.light.accent;
      _background.text = dual.light.background;
      _gradient.text = dual.light.gradient;
      _surface.text = dual.light.surface;
    }
    final ThemeFineTune fine = fineTuneFromJson(initial.fineJson);
    _cardShadow = fine.cardShadow;
    _fontScale = fine.fontScale;
    _spacingScale = fine.spacingScale;
    _chipShape = fine.chipShape;
    _fontName = initial.fontName;
    _activeColor = _accent;
    unawaited(_loadColorHistory());
    if (widget.editingId != null) {
      for (final MergedThemeRecord record in mergedUserThemes.value) {
        if (record.id == widget.editingId) {
          _oldSourceId = record.structureSourceId;
        }
      }
    }
    _draftSourceId =
        initial.structureId == 'code' ? '' : initial.codeDraftSourceId;
    // A 代码结构 record reopens with its own saved code (the
    // materialized source), not a fresh template copy; a record
    // switched to another structure reopens with its held draft
    // the same way, so the code survives the round trip.
    final String codeId = initial.codeSourceId.isNotEmpty
        ? initial.codeSourceId
        : (initial.structureId == 'code' ? (_oldSourceId ?? '') : '');
    if (codeId.isNotEmpty) {
      unawaited(_loadSavedCode(
        codeId,
        origin: initial.structureId == 'code'
            ? '已保存的代码结构'
            : '已保存的代码草稿 · 切回代码结构不丢',
      ));
    }
    for (final TextEditingController c in <TextEditingController>[
      _name, _accent, _background, _gradient, _surface,
    ]) {
      c.addListener(() => setState(() {}));
    }
    _ensurePreviewFont();
    _initialSnapshot = _snapshot();
    unawaited(_restoreDraft());
  }

  String get _draftKey => widget.editingId ?? 'new';

  /// Persist the whole form (code document) as a draft, so a
  /// process kill mid-edit — above all after 代码编辑 saved
  /// back into the editor — does not lose the work. Cleared on
  /// a successful form save and on an explicit discard.
  void _persistDraft() {
    if (!_isDirty) return;
    unawaited(_channel.invokeMethod<void>('setThemeEditorDraft',
        <String, Object?>{'key': _draftKey, 'text': _snapshot()}));
  }

  void _clearDraft() {
    unawaited(_channel.invokeMethod<void>('setThemeEditorDraft',
        <String, Object?>{'key': _draftKey, 'text': ''}));
  }

  Future<void> _restoreDraft() async {
    try {
      final String? text = await _channel
          .invokeMethod<String>('getThemeEditorDraft', _draftKey);
      if (!mounted || text == null || text.isEmpty) return;
      if (text == _initialSnapshot || _isDirty) return;
      final ThemeCodeDecodeResult decoded = decodeThemeCodeDocument(text,
          knownTemplateIds: <String>{
            for (final (String id, String _) in _structureOptions)
              if (id.isNotEmpty && id != 'custom') id,
          });
      final ThemeCodeDefinition? definition = decoded.definition;
      if (definition == null) return;
      _applyCodeDefinition(definition,
          seedSource: definition.source,
          seedOrigin: '已恢复的未保存草稿',
          resetSeed: true);
      _toast('已恢复上次未保存的编辑草稿');
    } catch (_) {
      // No draft / host cannot answer: open as before.
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.paused ||
        state == AppLifecycleState.inactive) {
      _persistDraft();
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    for (final TextEditingController c in <TextEditingController>[
      _name, _description, _accent, _background, _gradient, _surface,
    ]) {
      c.dispose();
    }
    super.dispose();
  }

  void _toast(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(message)));
  }

  /// 编辑器预览用的标题字体：选中衬线/文楷后按需从字体模块注册，
  /// 未安装模块时预览回落系统字体；注册完成后重绘一次。
  void _ensurePreviewFont({bool promptIfUnavailable = false}) {
    final String? family = switch (_titleFont) {
      'serif' => 'NotoSerifSC',
      'wenkai' => 'LXGWWenKaiLite',
      _ => _titleFont.startsWith('userfont-') ? _titleFont : null,
    };
    if (family == null) return;
    unawaited(ensureTitleFontLoaded(family).then((bool loaded) {
      if (mounted) setState(() {});
      // 手动选衬线/文楷而字体模块不可用：弹四态提示直达模块页，
      // 预览回落系统字体。进编辑器自动预览不弹（promptIfUnavailable=false）。
      if (!loaded && promptIfUnavailable && isModuleTitleFontFamily(family)) {
        unawaited(showFontsModulePrompt());
      }
    }));
  }

  String? _hex(TextEditingController controller) {
    String h = controller.text.trim().replaceAll('#', '');
    if (h.length != 6) return null;
    if (int.tryParse(h, radix: 16) == null) return null;
    return '#${h.toLowerCase()}';
  }

  Color _swatch(TextEditingController controller) =>
      mergedHexColor(controller.text) ?? Colors.transparent;

  List<(String, MergedPalette)> get _palettePresets =>
      <(String, MergedPalette)>[
        for (final GlobalThemeEntry entry in globalThemeCatalog)
          if (globalPalettes[entry.id] != null)
            ('${entry.name}（配色）', globalPalettes[entry.id]!),
        for (final HomeThemeEntry entry in homeThemeCatalog)
          if (entry.id.isNotEmpty && paletteForHomeEntry(entry) != null)
            (entry.name, paletteForHomeEntry(entry)!),
      ];

  List<(String, String)> get _structureOptions => <(String, String)>[
        // '' is the built-in home (home_theme_id '' everywhere else):
        // the app's own layout with only the four colours and the
        // component settings applied, no structure template.
        ('', '默认主题结构'),
        // 'custom': the user拼s the built-in home's own sections
        // (switches + order + poster shape) in the拼版区 below;
        // like the default it materializes no RFW source.
        ('custom', '自定义结构'),
        // No 'code' entry here on purpose: 代码编辑 is the whole
        // theme definition and lives at the editor's top level
        // (app-bar action + card under the preview), not buried
        // in the structure list. A code structure still shows as
        // the current value below and switches away from here,
        // keeping its code as a draft.
        for (final HomeThemeEntry entry in homeThemeCatalog)
          if (entry.id.isNotEmpty) (entry.id, entry.name),
        for (final HomeThemeEntry entry in userThemes.value)
          (entry.id, '${entry.name}（我的源码）'),
      ];

  List<(String, String)> get _navigationStyleOptions =>
      <(String, String)>[
        ('', '不声明（跟随当前底栏）'),
        for (final BottomNavStyle style in BottomNavStyle.values)
          (style.id, style.displayName),
      ];

  String _navigationStyleLabel(String? id) {
    if (id == null) return '不声明（跟随当前底栏）';
    return BottomNavStyle.fromId(id)?.displayName ?? id;
  }

  String _labelFor(List<(String, String)> options, String value) {
    for (final option in options) {
      if (option.$1 == value) return option.$2;
    }
    return value;
  }

  Future<void> _loadSavedCode(String sourceId,
      {required String origin}) async {
    try {
      final String text = await loadThemeText(sourceId);
      if (!mounted) return;
      // Newer code wins: if the user already opened 代码编辑
      // and saved fresh code back while this load was in
      // flight, the stale saved text must not overwrite it.
      if (_codeSource != null || _openingCode) return;
      final bool wasDirty = _isDirty;
      setState(() {
        _codeSource = text;
        _codeSeed = text;
        _codeOrigin = origin;
      });
      // Loading the saved code is not an edit: refresh the
      // leave-guard snapshot unless the user already changed
      // something while it loaded.
      if (!wasDirty) _initialSnapshot = _snapshot();
    } catch (_) {
      _toast('代码源码读取失败，原草稿已保留，保存不会删它');
    }
  }

  /// Picks the template a fresh code structure starts from.
  /// 默认 / 自定义 are the native home — there is no equivalent
  /// RFW source to hand over — so the dialog says so plainly and
  /// the code starts as a copy of a real template instead.
  /// Colour scheme derived from the palette being edited (the set
  /// in the fields right now), for every picker dialog this page
  /// opens. The dialogs used to take the applied theme's scheme,
  /// so editing a dark palette under a light applied theme (or
  /// vice versa) gave white-faced pickers that ignored the colours
  /// on screen. Face = 面板色 lifted toward 背景色， text paired by
  /// the background's own luminance like the preview.
  ColorScheme _editingScheme() {
    final MergedPalette palette = _paletteFromFields();
    final Color bg = mergedHexColor(palette.background) ?? Colors.black;
    final Color grad = mergedHexColor(palette.gradient) ?? bg;
    final Color panel = mergedHexColor(palette.surface) ?? bg;
    final Color accent = mergedHexColor(palette.accent) ?? Colors.white;
    final bool dark = bg.computeLuminance() < 0.18;
    final Color onBg = dark ? Colors.white : const Color(0xFF1B1B1F);
    // Dialog faces are panel-derived (surfaceContainer*), so
    // their text must pair with the PANEL's lightness, not the
    // background's: a white 面板色 over a black 背景色 (or the
    // reverse) used to give white-on-white picker dialogs.
    final bool panelDark = panel.computeLuminance() < 0.18;
    final Color onPanel =
        panelDark ? Colors.white : const Color(0xFF1B1B1F);
    final Color onAccent =
        accent.computeLuminance() > 0.18 ? Colors.black : Colors.white;
    return ColorScheme(
      brightness: dark ? Brightness.dark : Brightness.light,
      primary: accent,
      onPrimary: onAccent,
      primaryContainer: Color.lerp(panel, accent, 0.28)!,
      onPrimaryContainer: onPanel,
      secondary: grad,
      onSecondary: grad.computeLuminance() > 0.18
          ? Colors.black
          : Colors.white,
      secondaryContainer: Color.lerp(panel, grad, 0.3)!,
      onSecondaryContainer: onPanel,
      tertiary: accent,
      onTertiary: onAccent,
      tertiaryContainer: Color.lerp(panel, accent, 0.2)!,
      onTertiaryContainer: onPanel,
      error: dark ? const Color(0xFFF2B8B5) : const Color(0xFFB3261E),
      onError: dark ? const Color(0xFF601410) : Colors.white,
      errorContainer: Color.lerp(panel, const Color(0xFFB3261E), 0.25)!,
      onErrorContainer: onPanel,
      // surface is the panel, not the background: every surface
      // under this scheme (dialog face, code page scaffold and
      // app bar, input fills) is panel-derived, so onSurface
      // pairs with the panel above. The background colour only
      // feeds inverseSurface and the preview.
      surface: panel,
      onSurface: onPanel,
      onSurfaceVariant: onPanel.withAlpha(190),
      surfaceContainerLowest: Color.lerp(panel, grad, 0.08)!,
      surfaceContainerLow: Color.lerp(panel, grad, 0.14)!,
      surfaceContainer: panel,
      surfaceContainerHigh: Color.lerp(panel, grad, 0.22)!,
      surfaceContainerHighest: Color.lerp(panel, grad, 0.4)!,
      outline: onPanel.withAlpha(120),
      outlineVariant: onPanel.withAlpha(56),
      shadow: Colors.black,
      scrim: Colors.black,
      inverseSurface: onBg,
      onInverseSurface: bg,
      inversePrimary: accent,
    );
  }

  /// Wraps a picker dialog so its face and text follow the
  /// editing palette (see [_editingScheme]), glass included.
  /// The full component theme is derived from the editing
  /// palette (derivedDialogTheme), not just the colour scheme:
  /// swapping the scheme alone left the applied theme's baked
  /// text/dialog/input/button colours in place, so under a
  /// non-native interface style the dialog title and body
  /// vanished into the editing-palette face.
  Widget _editingDialog(BuildContext context, Widget child) {
    final ColorScheme editing = _editingScheme();
    return Theme(
      data: derivedDialogTheme(Theme.of(context), editing),
      child: Builder(
        builder: (BuildContext context) => glassDialog(
          context: context,
          solidColor: editing.surfaceContainerHigh,
          child: child,
        ),
      ),
    );
  }

  Future<String?> _pickCodeTemplate() async {
    final List<(String, String)> options = <(String, String)>[
      for (final HomeThemeEntry entry in homeThemeCatalog)
        if (entry.id.isNotEmpty) (entry.id, entry.name),
      for (final HomeThemeEntry entry in userThemes.value)
        (entry.id, '${entry.name}（我的源码）'),
    ];
    final String intro = _structureId == 'code'
        ? '当前没有可用的代码源码。选一个模板，以它的源码副本为起点；JSON 定义不变，取消不丢任何东西。'
        : '默认 / 自定义结构是应用的原生首页，没有等价的 RFW 源码。选一个模板把它的源码副本放进源码段；保存代码后结构变为代码结构，自定义拼版定义仍保留。取消不丢任何东西。';
    return showDialog<String>(
      context: context,
      builder: (BuildContext context) {
        final ColorScheme scheme = _editingScheme();
        return _editingDialog(
          context,
          AlertDialog(
            backgroundColor: Colors.transparent,
            elevation: 0,
            surfaceTintColor: Colors.transparent,
            insetPadding: EdgeInsets.zero,
            title: Text('代码编辑 · 选择起点模板',
                style: TextStyle(color: scheme.onSurface)),
            content: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(
                    intro,
                    style: TextStyle(
                        fontSize: 12.5,
                        height: 1.4,
                        color: scheme.onSurfaceVariant),
                  ),
                  const SizedBox(height: 8),
                  for (final option in options)
                    InkWell(
                      onTap: () => Navigator.of(context).pop(option.$1),
                      child: Padding(
                        padding: const EdgeInsets.symmetric(
                            horizontal: 4, vertical: 12),
                        child: Row(
                          children: <Widget>[
                            Icon(uiStyleIcon(Icons.code_outlined, uiStyle.value),
                                size: 18, color: scheme.primary),
                            const SizedBox(width: 10),
                            Expanded(
                                child: Text(option.$2,
                                    style:
                                        TextStyle(color: scheme.onSurface))),
                          ],
                        ),
                      ),
                    ),
                ],
              ),
            ),
            actions: <Widget>[
              TextButton(
                onPressed: () => Navigator.of(context).pop(),
                child: const Text('取消'),
              ),
            ],
          ),
        );
      },
    );
  }

  /// The form as code-document parameters, without _collect's
  /// validation: opening 代码编辑 with a half-typed name or hex
  /// brings the raw values along to fix in code instead of
  /// silently substituting fallbacks. Palette headline is the
  /// light set when dual, matching what saving stores.
  MergedThemeParams _paramsForCode({String? structureId}) {
    String rawHex(TextEditingController controller) =>
        _hex(controller) ?? controller.text.trim();
    String normalize(String hex) {
      final Color? color = mergedHexColor(hex);
      return color == null ? hex.trim() : mergedColorHex(color);
    }

    MergedPalette normalizePalette(MergedPalette palette) => MergedPalette(
          accent: normalize(palette.accent),
          background: normalize(palette.background),
          gradient: normalize(palette.gradient),
          surface: normalize(palette.surface),
        );
    final MergedPalette current = MergedPalette(
      accent: rawHex(_accent),
      background: rawHex(_background),
      gradient: rawHex(_gradient),
      surface: rawHex(_surface),
    );
    ({MergedPalette light, MergedPalette dark})? dual;
    if (_dual) {
      final MergedPalette other =
          normalizePalette(_otherPalette ?? current);
      dual = _editDark
          ? (light: other, dark: current)
          : (light: current, dark: other);
    }
    return MergedThemeParams(
      name: _name.text.trim(),
      description: _description.text.trim(),
      structureId: structureId ?? _structureId,
      palette: dual?.light ?? current,
      titleFont: _titleFont,
      layout: _layout,
      hero: _hero,
      heroHeight: _heroHeight,
      gridColumns: _gridColumns,
      cardRadius: _cardRadius,
      floatingNavigation: _floatingNavigation,
      glassNavigation: _glassNavigation,
      navigationOpacity: _navigationOpacity,
      navigationStyle: _navigationStyle,
      customJson: _custom.encode(),
      dualJson:
          dual == null ? '' : dualPalettesToJson(dual.light, dual.dark),
      fineJson: fineTuneToJson(ThemeFineTune(
        cardShadow: _cardShadow,
        fontScale: _fontScale,
        spacingScale: _spacingScale,
        chipShape: _chipShape,
      )),
      fontName: _titleFont.startsWith('userfont-') ? _fontName : '',
      codeDraftSourceId: _draftSourceId,
    );
  }

  /// Serialized whole form (visual fields + held code), the
  /// leave-guard's comparison basis.
  String _snapshot() => encodeThemeCodeDocument(
        _paramsForCode(),
        custom: _custom,
        source: _codeSource,
      );

  bool get _isDirty =>
      _initialSnapshot != null && _snapshot() != _initialSnapshot;

  /// Back from the editor: unsaved changes — above all code
  /// just saved back from 代码编辑 — ask before being dropped.
  Future<void> _requestLeave() async {
    if (_saving) return;
    if (!_isDirty) {
      Navigator.of(context).pop();
      return;
    }
    final ColorScheme editing = _editingScheme();
    final bool? discard = await showDialog<bool>(
      context: context,
      builder: (BuildContext context) {
        return _editingDialog(
          context,
          AlertDialog(
            backgroundColor: Colors.transparent,
            elevation: 0,
            surfaceTintColor: Colors.transparent,
            insetPadding: EdgeInsets.zero,
            title: Text('放弃未保存的主题修改？',
                style: TextStyle(color: editing.onSurface)),
            content: Text(
                '主题定义（含已保存回编辑器的代码）已经改过，还没点「保存」。放弃后这些修改都会丢。',
                style: TextStyle(color: editing.onSurface)),
            actions: <Widget>[
              TextButton(
                onPressed: () => Navigator.of(context).pop(false),
                child: const Text('继续编辑'),
              ),
              TextButton(
                onPressed: () => Navigator.of(context).pop(true),
                child: const Text('放弃修改'),
              ),
            ],
          ),
        );
      },
    );
    if (discard == true && mounted) {
      _clearDraft();
      Navigator.of(context).pop();
    }
  }

  /// Applies a definition saved back from 代码编辑 to every
  /// visual field — the code→visual half of the sync (opening
  /// the code page with current values is the other half, and
  /// reopening re-encodes from these fields, so it always
  /// reflects the latest visual state).
  ///
  /// Source rules: editing the RFW segment makes 代码结构 the
  /// structure (the whole definition takes effect); an untouched
  /// template copy does not become a held draft; a held draft
  /// edited under another structure switches to code, while
  /// switching type away from code in JSON keeps the source as
  /// a draft. Emptying the segment of held code clears it —
  /// an explicit edit in the code page, never a side effect.
  void _applyCodeDefinition(
    ThemeCodeDefinition definition, {
    required String? seedSource,
    required String seedOrigin,
    required bool resetSeed,
  }) {
    final MergedThemeParams params = definition.params;
    final bool sourceChanged =
        definition.source?.trimRight() != seedSource?.trimRight();
    String structureId = params.structureId;
    final bool switchedToCode = definition.source != null &&
        sourceChanged &&
        structureId != 'code';
    if (switchedToCode) structureId = 'code';
    final ({MergedPalette light, MergedPalette dark})? dual =
        dualPalettesOf(params);
    final ThemeFineTune fine = fineTuneFromJson(params.fineJson);
    setState(() {
      _name.text = params.name;
      _description.text = params.description;
      if (dual != null) {
        if (!_dual) _editDark = false;
        _dual = true;
        _loadPaletteIntoFields(_editDark ? dual.dark : dual.light);
        _otherPalette = _editDark ? dual.light : dual.dark;
      } else {
        _dual = false;
        _editDark = false;
        _otherPalette = null;
        _loadPaletteIntoFields(params.palette);
      }
      _structureId = structureId;
      _titleFont = params.titleFont;
      _fontName = params.fontName;
      _layout = params.layout;
      _hero = params.hero;
      _heroHeight = params.heroHeight;
      _gridColumns = params.gridColumns;
      _cardRadius = params.cardRadius;
      _floatingNavigation = params.floatingNavigation;
      _glassNavigation = params.glassNavigation;
      _navigationOpacity = params.navigationOpacity;
      _navigationStyle = params.navigationStyle;
      _custom.sections
        ..clear()
        ..addAll(definition.custom.sections);
      _custom.posterShape = definition.custom.posterShape;
      _custom.posterColumns = definition.custom.posterColumns;
      _custom.posterRatio = definition.custom.posterRatio;
      _cardShadow = fine.cardShadow;
      _fontScale = fine.fontScale;
      _spacingScale = fine.spacingScale;
      _chipShape = fine.chipShape;
      if (definition.source != null) {
        if (structureId == 'code' || _codeSource != null || sourceChanged) {
          // An untouched segment keeps the held text byte-exact
          // (the document round trip drops one trailing newline),
          // so saving code back unchanged is not a dirty edit.
          _codeSource = !resetSeed && !sourceChanged && _codeSource != null
              ? _codeSource
              : definition.source;
          _codeSeed = resetSeed || sourceChanged
              ? seedSource
              : (_codeSeed ?? definition.source);
          _codeOrigin = seedOrigin;
          // Held content is now the truth; the stored draft
          // pointer stays until save rewrites it, so the old
          // draft file can be retired then instead of leaking
          // as a stray 我的源码 card.
        }
      } else if (seedSource != null && _codeSource != null) {
        // The segment was emptied on purpose in the code page.
        _codeSource = null;
        _codeSeed = null;
        _codeOrigin = '';
        _retiredDraftSourceId = _draftSourceId;
        _draftSourceId = '';
      }
      // definition.source == null with no seed: keep any stored
      // draft pointer (its text may simply have failed to load).
    });
    _ensurePreviewFont();
    if (switchedToCode) {
      _toast('源码已修改，结构已切为代码结构（拼版定义保留，切回不丢）');
    }
  }

  /// Opens 代码编辑 on the WHOLE theme definition: current
  /// visual values encoded as JSON, the held code (or a copy of
  /// the current template's source) as the RFW segment.
  /// [sourceOverride]/[structureOverride] serve 重新开始源码，
  /// which only commits when the code page saves — cancelling
  /// anywhere keeps the old code. Returns whether code was
  /// saved back into the editor.
  Future<bool> _openThemeCodeEditor({
    String? sourceOverride,
    String? structureOverride,
    String? originOverride,
    bool resetSeed = false,
  }) async {
    if (_saving) {
      _toast('正在保存，稍等一下再打开代码编辑');
      return false;
    }
    if (_openingCode) return false;
    _openingCode = true;
    try {
      String? seedSource = sourceOverride;
      String origin = originOverride ?? '';
      if (sourceOverride == null) {
        if (_codeSource != null) {
          seedSource = _codeSource;
          origin = _codeOrigin.isEmpty ? '已保存的代码' : _codeOrigin;
        } else if (_structureId.isNotEmpty &&
            _structureId != 'custom' &&
            _structureId != 'code') {
          seedSource = await loadThemeText(_structureId);
          if (!mounted) return false;
          origin =
              '复制自「${_labelFor(_structureOptions, _structureId)}」源码 · 改源码保存后切为代码结构';
        } else if (_structureId == 'code') {
          // Code structure whose saved code has not loaded (or
          // failed): retry the stored source, else seed from a
          // template the user picks. Cancelling opens nothing
          // and loses nothing.
          final String storedId =
              _draftSourceId.isNotEmpty ? _draftSourceId : (_oldSourceId ?? '');
          if (storedId.isNotEmpty) {
            try {
              seedSource = await loadThemeText(storedId);
              origin = '已保存的代码结构';
            } catch (_) {
              seedSource = null;
            }
          }
          if (seedSource == null) {
            if (!mounted) return false;
            final String? picked = await _pickCodeTemplate();
            if (picked == null || !mounted) return false;
            seedSource = await loadThemeText(picked);
            if (!mounted) return false;
            origin =
                '以模板「${_labelFor(_structureOptions, picked)}」的源码为起点';
          }
        } else {
          origin = _structureId == 'custom'
              ? '自定义结构 · JSON 含拼版定义，源码段为空'
              : '默认主题结构 · JSON 定义完整主题，源码段为空';
        }
      }
      final String text = encodeThemeCodeDocument(
        _paramsForCode(structureId: structureOverride),
        custom: _custom,
        source: seedSource,
      );
      final ThemeCodeDefinition? edited =
          await Navigator.of(context).push<ThemeCodeDefinition>(
        MaterialPageRoute<ThemeCodeDefinition>(
          builder: (BuildContext context) => ThemeDefinitionCodeEditorPage(
            initialText: text,
            originLabel: origin,
            note:
                '整个主题都在这里：配色/双套、组件（底栏样式/悬浮/玻璃/透明度）、卡片、chip、字体、细调、结构和源码段。保存代码回编辑器后可视化字段同步更新，再点编辑器「保存」整套生效。',
            scheme: _editingScheme(),
            knownTemplateIds: <String>{
              for (final (String id, String _) in _structureOptions)
                if (id.isNotEmpty && id != 'custom') id,
            },
          ),
        ),
      );
      if (edited == null || !mounted) return false;
      _applyCodeDefinition(
        edited,
        seedSource: seedSource,
        seedOrigin: origin,
        resetSeed: resetSeed,
      );
      _persistDraft();
      return true;
    } catch (_) {
      _toast('主题源码读取失败');
      return false;
    } finally {
      _openingCode = false;
    }
  }

  /// Re-seeds the RFW segment from a template, transactionally:
  /// the old code is only replaced when the new code is saved
  /// in the code page. Cancelling the template pick or the
  /// code page keeps the old code and structure exactly as
  /// they were (the old flow cleared both before picking).
  Future<void> _restartCode() async {
    if (_saving) {
      _toast('正在保存，稍等一下再重新开始源码');
      return;
    }
    if (_openingCode) return;
    if (_codeSource != null && _codeSource != _codeSeed) {
      final ColorScheme editing = _editingScheme();
      final bool? discard = await showDialog<bool>(
        context: context,
        builder: (BuildContext context) {
          return _editingDialog(
            context,
            AlertDialog(
              backgroundColor: Colors.transparent,
              elevation: 0,
              surfaceTintColor: Colors.transparent,
              insetPadding: EdgeInsets.zero,
              title: Text('放弃已编辑的代码？',
                  style: TextStyle(color: editing.onSurface)),
              content: Text(
                  '将从模板重新复制一份源码。在代码页保存新代码后才替换，取消则保留现在的代码。',
                  style: TextStyle(color: editing.onSurface)),
              actions: <Widget>[
                TextButton(
                  onPressed: () => Navigator.of(context).pop(false),
                  child: const Text('保留代码'),
                ),
                TextButton(
                  onPressed: () => Navigator.of(context).pop(true),
                  child: const Text('重新开始'),
                ),
              ],
            ),
          );
        },
      );
      if (discard != true || !mounted) return;
    }
    _openingCode = true;
    String? seed;
    String origin = '';
    try {
      final String fromId;
      if (_structureId.isNotEmpty &&
          _structureId != 'custom' &&
          _structureId != 'code') {
        fromId = _structureId;
      } else {
        final String? picked = await _pickCodeTemplate();
        if (picked == null || !mounted) return;
        fromId = picked;
      }
      seed = await loadThemeText(fromId);
      if (!mounted) return;
      origin = '重新开始 · 复制自「${_labelFor(_structureOptions, fromId)}」源码';
    } catch (_) {
      _toast('主题源码读取失败');
      return;
    } finally {
      _openingCode = false;
    }
    await _openThemeCodeEditor(
      sourceOverride: seed,
      structureOverride: 'code',
      originOverride: origin,
      resetSeed: true,
    );
  }

  /// The top-level 代码编辑 entry: a prominent card right under
  /// the preview (plus the app-bar action), because code edits
  /// the whole theme definition, not just the structure.
  Widget _codeTopEntry() {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final String? code = _codeSource;
    final String status;
    if (code != null) {
      final int lines = '\n'.allMatches(code).length + 1;
      final String edited = code != _codeSeed ? ' · 已修改' : '';
      final String current =
          _structureId == 'code' ? ' · 当前结构' : ' · 草稿，切回代码结构不丢';
      status = '已有源码 $lines 行 · $_codeOrigin$edited$current';
    } else if (_draftSourceId.isNotEmpty) {
      status = '已保存代码草稿（读取中或读取失败，保存不会删它）';
    } else if (_structureId.isNotEmpty &&
        _structureId != 'custom' &&
        _structureId != 'code') {
      status = '源码段带入当前模板源码，改源码保存后切为代码结构';
    } else {
      status = '源码段为空，可粘贴源码或从模板复制起点';
    }
    final bool showRestart = code != null ||
        _structureId.isEmpty ||
        _structureId == 'custom' ||
        _structureId == 'code';
    return Container(
      padding: const EdgeInsets.fromLTRB(14, 12, 14, 12),
      decoration: BoxDecoration(
        color: glassFaceColor(context, scheme.primaryContainer,
            minAlpha: 0.88),
        borderRadius:
            BorderRadius.circular(uiStyle.value.tokens.cardRadius),
        border: Border.all(color: scheme.primary.withAlpha(90)),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Container(
                width: 38,
                height: 38,
                decoration: BoxDecoration(
                  color: glassFaceColor(context, scheme.primary,
                      minAlpha: 0.88),
                  borderRadius: BorderRadius.circular(12),
                  border: glassFrameBoxBorder(context),
                ),
                child: Icon(
                  uiStyleIcon(Icons.code_outlined, uiStyle.value),
                  size: 20,
                  color: scheme.onPrimary,
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Text(
                      '代码编辑 · 整个主题',
                      style: TextStyle(
                        fontSize: 15,
                        fontWeight: FontWeight.w700,
                        color: scheme.onPrimaryContainer,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      '配色/双套、组件、卡片、chip、字体、细调、结构、源码一处改，与可视化互相同步',
                      style: TextStyle(
                        fontSize: 12,
                        height: 1.35,
                        color: scheme.onPrimaryContainer.withAlpha(200),
                      ),
                    ),
                  ],
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Text(
            status,
            style: TextStyle(
              fontSize: 12,
              color: scheme.onPrimaryContainer.withAlpha(200),
            ),
          ),
          const SizedBox(height: 10),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: <Widget>[
              FilledButton.icon(
                onPressed: () => unawaited(_openThemeCodeEditor()),
                icon: Icon(uiStyleIcon(Icons.code_outlined, uiStyle.value),
                    size: 18),
                label: const Text('打开代码编辑'),
              ),
              if (showRestart)
                OutlinedButton.icon(
                  onPressed: () => unawaited(_restartCode()),
                  icon: const Icon(Icons.restart_alt, size: 18),
                  label: Text(code == null ? '从模板复制源码' : '重新开始源码'),
                ),
            ],
          ),
        ],
      ),
    );
  }

  /// Shared choice dialog for every dropdown on this page. Face
  /// and text follow the editing palette, long lists （主题结构
  /// 44 项 / 配色约 50 项） open scrolled to the current item with
  /// it highlighted, and [swatches] adds a colour-dot preview per
  /// row （配色 presets).
  Future<void> _pick(
    String title,
    List<(String, String)> options,
    String current,
    ValueChanged<String> onPick, {
    Map<String, List<Color>>? swatches,
  }) async {
    final int currentIndex =
        options.indexWhere(((String, String) o) => o.$1 == current);
    const double itemExtent = 52;
    final String? picked = await showDialog<String>(
      context: context,
      builder: (BuildContext context) {
        final ColorScheme scheme = _editingScheme();
        final double listHeight = (options.length * itemExtent)
            .clamp(0, MediaQuery.sizeOf(context).height * 0.55)
            .toDouble();
        return _editingDialog(
          context,
          AlertDialog(
            backgroundColor: Colors.transparent,
            elevation: 0,
            surfaceTintColor: Colors.transparent,
            insetPadding: EdgeInsets.zero,
            title: Text(title, style: TextStyle(color: scheme.onSurface)),
            content: SizedBox(
              width: 320,
              height: listHeight,
              child: ListView.builder(
                itemExtent: itemExtent,
                controller: ScrollController(
                  initialScrollOffset: currentIndex <= 2
                      ? 0
                      : (currentIndex - 2) * itemExtent,
                ),
                itemCount: options.length,
                itemBuilder: (BuildContext context, int index) {
                  final (String, String) option = options[index];
                  final bool selected = option.$1 == current;
                  final List<Color>? dots = swatches?[option.$1];
                  return InkWell(
                    onTap: () => Navigator.of(context).pop(option.$1),
                    borderRadius: BorderRadius.circular(12),
                    child: Container(
                      decoration: selected
                          ? BoxDecoration(
                              color: glassSelectedColor(
                                  context, scheme.primaryContainer),
                              borderRadius: BorderRadius.circular(12),
                              border: glassFrameBoxBorder(context),
                            )
                          : null,
                      padding:
                          const EdgeInsets.symmetric(horizontal: 10),
                      child: Row(
                        children: <Widget>[
                          if (dots != null) ...<Widget>[
                            for (final Color dot in dots)
                              Container(
                                width: 16,
                                height: 16,
                                margin: const EdgeInsets.only(right: 4),
                                decoration: BoxDecoration(
                                  color: dot,
                                  shape: BoxShape.circle,
                                  border: Border.all(
                                      color: scheme.outlineVariant),
                                ),
                              ),
                            const SizedBox(width: 6),
                          ],
                          Expanded(
                            child: Text(
                              option.$2,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: TextStyle(
                                color: selected
                                    ? scheme.onPrimaryContainer
                                    : scheme.onSurface,
                                fontWeight: selected
                                    ? FontWeight.w600
                                    : FontWeight.normal,
                              ),
                            ),
                          ),
                          if (selected)
                            Icon(Icons.check,
                                size: 18, color: scheme.primary),
                        ],
                      ),
                    ),
                  );
                },
              ),
            ),
          ),
        );
      },
    );
    if (picked != null) onPick(picked);
  }

  /// The 海报形状 picker: a compact visual grid instead of the
  /// generic text list — every shape previews itself (sample
  /// gradient clipped at its true effective ratio under the
  /// current 海报比例）, the selected cell carries the theme's
  /// primary-container face + border + check badge, and a tap
  /// picks and closes at once. The face is glassDialog, so the
  /// global-glass switch gives it the real backdrop blur/tint and
  /// the interface style sets its corner radius; cell radius
  /// follows the style tokens too. Sized to its content (no
  /// full-width white slab): five columns, two rows.
  Future<void> _pickPosterShape() async {
    final String? picked = await showDialog<String>(
      context: context,
      builder: (BuildContext context) {
        final ColorScheme scheme = _editingScheme();
        final double cellRadius = uiStyle.value.tokens.cardRadius;
        Widget cell((String, String) option) {
          final bool selected = option.$1 == _custom.posterShape;
          return InkWell(
            onTap: () => Navigator.of(context).pop(option.$1),
            borderRadius: BorderRadius.circular(cellRadius),
            child: Container(
              decoration: BoxDecoration(
                color: selected
                    ? glassSelectedColor(context, scheme.primaryContainer)
                    : glassFaceColor(
                        context,
                        scheme.surfaceContainerHighest.withAlpha(150),
                      ),
                borderRadius: BorderRadius.circular(cellRadius),
                border: Border.all(
                  color: selected ? scheme.primary : scheme.outlineVariant,
                  width: selected ? 1.5 : 1,
                ),
              ),
              padding: const EdgeInsets.fromLTRB(2, 8, 2, 6),
              child: Stack(
                children: <Widget>[
                  Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: <Widget>[
                      SizedBox(
                        height: 42,
                        child: Center(
                          child: PosterShapePreview(
                            shape: option.$1,
                            ratio: _custom.posterRatio,
                            maxWidth: 44,
                            maxHeight: 42,
                            radius: _cardRadius.clamp(0.0, 16.0).toDouble(),
                          ),
                        ),
                      ),
                      const SizedBox(height: 4),
                      Text(
                        option.$2,
                        style: TextStyle(
                          fontSize: 11,
                          fontWeight: selected
                              ? FontWeight.w600
                              : FontWeight.normal,
                          color: selected
                              ? scheme.onPrimaryContainer
                              : scheme.onSurface,
                        ),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        textAlign: TextAlign.center,
                      ),
                    ],
                  ),
                  if (selected)
                    Positioned(
                      top: 0,
                      right: 2,
                      child: Container(
                        width: 16,
                        height: 16,
                        decoration: BoxDecoration(
                          shape: BoxShape.circle,
                          color: scheme.primary,
                        ),
                        child: Icon(
                          Icons.check,
                          size: 11,
                          color: scheme.onPrimary,
                        ),
                      ),
                    ),
                ],
              ),
            ),
          );
        }

        return _editingDialog(
          context,
          ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 360),
            child: Padding(
              padding: const EdgeInsets.fromLTRB(16, 14, 16, 16),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Row(
                    children: <Widget>[
                      Expanded(
                        child: Text(
                          '海报形状',
                          style: TextStyle(
                            fontSize: 16,
                            fontWeight: FontWeight.w600,
                            color: scheme.onSurface,
                          ),
                        ),
                      ),
                      InkWell(
                        onTap: () => Navigator.of(context).pop(),
                        borderRadius: BorderRadius.circular(16),
                        child: Padding(
                          padding: const EdgeInsets.all(4),
                          child: Icon(
                            Icons.close,
                            size: 18,
                            color: scheme.onSurfaceVariant,
                          ),
                        ),
                      ),
                    ],
                  ),
                  const SizedBox(height: 4),
                  Text(
                    '预览按当前海报比例显示；固有比例形状（圆盘/椭圆/心形/星形/六边形）不变形。',
                    style: TextStyle(
                      fontSize: 12,
                      color: scheme.onSurfaceVariant,
                    ),
                  ),
                  const SizedBox(height: 12),
                  GridView.count(
                    crossAxisCount: 5,
                    shrinkWrap: true,
                    physics: const NeverScrollableScrollPhysics(),
                    mainAxisSpacing: 8,
                    crossAxisSpacing: 8,
                    childAspectRatio: 0.66,
                    children: <Widget>[
                      for (final (String, String) option
                          in CustomHomeDefinition.shapeCatalog)
                        cell(option),
                    ],
                  ),
                ],
              ),
            ),
          ),
        );
      },
    );
    if (picked != null) {
      setState(() => _custom.posterShape = picked);
    }
  }

  MergedPalette _paletteFromFields() => MergedPalette(
        accent: _hex(_accent) ?? '#000000',
        background: _hex(_background) ?? '#000000',
        gradient: _hex(_gradient) ?? '#000000',
        surface: _hex(_surface) ?? '#000000',
      );

  void _loadPaletteIntoFields(MergedPalette palette) {
    _accent.text = palette.accent;
    _background.text = palette.background;
    _gradient.text = palette.gradient;
    _surface.text = palette.surface;
  }

  /// Derives the opposite-mode set from [palette] by flipping
  /// lightness per colour (hue/saturation kept), the starting
  /// point when dual is first switched on.
  MergedPalette _flipPalette(MergedPalette palette, bool toDark) {
    String flip(String hex, double lightness) {
      final Color? color = mergedHexColor(hex);
      if (color == null) return hex;
      final HSLColor hsl = HSLColor.fromColor(color);
      return mergedColorHex(
          hsl.withLightness(lightness.clamp(0.0, 1.0)).toColor());
    }

    return MergedPalette(
      accent: flip(palette.accent, toDark ? 0.72 : 0.42),
      background: flip(palette.background, toDark ? 0.09 : 0.95),
      gradient: flip(palette.gradient, toDark ? 0.16 : 0.86),
      surface: flip(palette.surface, toDark ? 0.14 : 0.98),
    );
  }

  void _setDual(bool on) {
    setState(() {
      if (on && !_dual) {
        final MergedPalette current = _paletteFromFields();
        final bool currentDark =
            (mergedHexColor(current.background)?.computeLuminance() ?? 0) <
                0.18;
        _dual = true;
        _editDark = currentDark;
        _otherPalette = _flipPalette(current, !currentDark);
      } else if (!on && _dual) {
        // Keep the set being edited as the single palette.
        _dual = false;
        _otherPalette = null;
        _editDark = false;
      }
    });
  }

  void _switchEditMode(bool dark) {
    if (!_dual || dark == _editDark) return;
    setState(() {
      final MergedPalette current = _paletteFromFields();
      final MergedPalette other = _otherPalette ?? current;
      _otherPalette = current;
      _editDark = dark;
      _loadPaletteIntoFields(other);
    });
  }

  /// The light/dark pair as currently edited, or null single.
  ({MergedPalette light, MergedPalette dark})? _dualPair() {
    if (!_dual) return null;
    final MergedPalette current = _paletteFromFields();
    final MergedPalette other = _otherPalette ?? current;
    return _editDark
        ? (light: other, dark: current)
        : (light: current, dark: other);
  }

  void _pushColorHistory(Iterable<String> hexes) {
    final List<String> next = <String>[..._colorHistory];
    // Insert reversed so the first colour passed (the accent)
    // ends up at the front, not buried behind the rest.
    for (final String hex in hexes.toList().reversed) {
      final String normalized = hex.toLowerCase();
      if (!RegExp(r'^#[0-9a-f]{6}$').hasMatch(normalized)) continue;
      next.remove(normalized);
      next.insert(0, normalized);
    }
    _colorHistory = next.take(24).toList();
    unawaited(_channel.invokeMethod<void>(
        'setColorHistory', jsonEncode(_colorHistory)));
  }

  Future<void> _loadColorHistory() async {
    try {
      final String? raw =
          await _channel.invokeMethod<String>('getColorHistory');
      if (raw == null || raw.isEmpty) return;
      final Object? decoded = jsonDecode(raw);
      if (decoded is List && mounted) {
        setState(() => _colorHistory = <String>[
              for (final Object? item in decoded)
                if (item is String) item,
            ]);
      }
    } catch (_) {
      // History is a convenience; absence is fine.
    }
  }

  /// 一键随机： a harmonious set from one random hue. Dual themes
  /// get a matched light+dark pair from the same hue.
  void _randomPalette() {
    final math.Random random = math.Random();
    final double hue = random.nextDouble() * 360;
    final double saturation = 0.45 + random.nextDouble() * 0.4;
    String hsl(double h, double s, double l) => mergedColorHex(
        HSLColor.fromAHSL(1, h % 360, s.clamp(0.0, 1.0), l).toColor());
    MergedPalette make(bool dark) => MergedPalette(
          accent: hsl(hue, saturation, dark ? 0.72 : 0.42),
          background: hsl(hue, saturation * 0.35, dark ? 0.09 : 0.95),
          gradient:
              hsl(hue + 28, saturation * 0.45, dark ? 0.17 : 0.85),
          surface: hsl(hue, saturation * 0.25, dark ? 0.15 : 0.99),
        );
    setState(() {
      if (_dual) {
        final MergedPalette light = make(false);
        final MergedPalette dark = make(true);
        _loadPaletteIntoFields(_editDark ? dark : light);
        _otherPalette = _editDark ? light : dark;
      } else {
        _loadPaletteIntoFields(make(random.nextBool()));
      }
    });
    final MergedPalette applied = _paletteFromFields();
    _pushColorHistory(<String>[
      applied.accent,
      applied.background,
      applied.gradient,
      applied.surface,
    ]);
    if (mounted) setState(() {});
  }

  /// 吸色： dominant colours from the host (picked image or the
  /// current wallpaper) become the four fields — most saturated
  /// frequent colour as accent, extremes as background/surface.
  Future<void> _absorbColors(String method) async {
    List<dynamic>? raw;
    try {
      raw = await _channel.invokeMethod<List<dynamic>>(method);
    } on PlatformException catch (e) {
      _toast(e.message ?? '吸色失败');
      return;
    } catch (_) {
      _toast('吸色失败');
      return;
    }
    if (raw == null) return; // picker cancelled
    final List<Color> colors = <Color>[
      for (final dynamic item in raw)
        if (item is String && mergedHexColor(item) != null)
          mergedHexColor(item)!,
    ];
    if (colors.isEmpty) {
      _toast(method == 'getWallpaperColors'
          ? '当前壁纸没有可吸的图片（自定义壁纸才有）'
          : '这张图片读不出颜色');
      return;
    }
    Color byLuminance(bool darkest) {
      Color best = colors.first;
      for (final Color c in colors) {
        if (darkest
            ? c.computeLuminance() < best.computeLuminance()
            : c.computeLuminance() > best.computeLuminance()) {
          best = c;
        }
      }
      return best;
    }

    Color accent = colors.first;
    double bestScore = -1;
    for (int i = 0; i < colors.length; i++) {
      final HSLColor hsl = HSLColor.fromColor(colors[i]);
      // Coverage order is the list order; saturation decides.
      final double score = hsl.saturation - i * 0.04;
      if (score > bestScore) {
        bestScore = score;
        accent = colors[i];
      }
    }
    final bool darkSet = _dual
        ? _editDark
        : byLuminance(true).computeLuminance() < 0.18;
    Color background = darkSet ? byLuminance(true) : byLuminance(false);
    Color gradient = colors.length > 1 ? colors[1] : accent;
    if (gradient == background && colors.length > 2) gradient = colors[2];
    Color surface = Color.lerp(background, gradient, 0.35)!;
    // Normalize into the set being edited: absorbing a dark image
    // into the light set must still yield a light set (hue kept,
    // lightness moved), and vice versa. Storing the raw dark
    // colours as the "light" set paired them with the light
    // mode's near-black text after applying, while the preview
    // (which pairs text by the background itself) looked fine.
    Color fitSet(Color color, double minL, double maxL) {
      final HSLColor hsl = HSLColor.fromColor(color);
      return hsl
          .withLightness(hsl.lightness.clamp(minL, maxL).toDouble())
          .toColor();
    }

    if (_dual) {
      if (darkSet) {
        background = fitSet(background, 0.05, 0.16);
        gradient = fitSet(gradient, 0.08, 0.24);
        surface = fitSet(surface, 0.08, 0.22);
        accent = fitSet(accent, 0.55, 0.85);
      } else {
        background = fitSet(background, 0.88, 0.97);
        gradient = fitSet(gradient, 0.78, 0.92);
        surface = fitSet(surface, 0.90, 0.99);
        accent = fitSet(accent, 0.25, 0.55);
      }
    }
    setState(() {
      _loadPaletteIntoFields(MergedPalette(
        accent: mergedColorHex(accent),
        background: mergedColorHex(background),
        gradient: mergedColorHex(gradient),
        surface: mergedColorHex(surface),
      ));
    });
    _pushColorHistory(<String>[
      mergedColorHex(accent),
      mergedColorHex(background),
      mergedColorHex(gradient),
      mergedColorHex(surface),
    ]);
    if (mounted) setState(() {});
  }

  Future<void> _importFont() async {
    try {
      final Map<dynamic, dynamic>? result =
          await _channel.invokeMethod<Map<dynamic, dynamic>>(
              'importThemeFont');
      if (result == null) return; // cancelled
      final String family = '${result['family'] ?? ''}';
      if (family.isEmpty) return;
      setState(() {
        _titleFont = family;
        _fontName = '${result['name'] ?? family}';
      });
      _ensurePreviewFont();
      _toast('已导入字体「$_fontName」');
    } on PlatformException catch (e) {
      _toast(e.message ?? '字体导入失败');
    } catch (_) {
      _toast('字体导入失败');
    }
  }

  MergedThemeParams? _collect() {
    final String name = _name.text.trim();
    if (name.isEmpty) {
      _toast('请填写主题名称');
      return null;
    }
    final String? accent = _hex(_accent);
    final String? background = _hex(_background);
    final String? gradient = _hex(_gradient);
    final String? surface = _hex(_surface);
    if (accent == null || background == null || gradient == null || surface == null) {
      _toast('颜色要用 6 位十六进制，如 #c3d7b5');
      return null;
    }
    final ({MergedPalette light, MergedPalette dark})? dual = _dualPair();
    return MergedThemeParams(
      name: name,
      description: _description.text.trim(),
      structureId: _structureId,
      // The record's headline palette is the light set when dual
      // (cards/previews read it); the profile carries both.
      palette: dual?.light ??
          MergedPalette(
            accent: accent,
            background: background,
            gradient: gradient,
            surface: surface,
          ),
      titleFont: _titleFont,
      layout: _layout,
      hero: _hero,
      heroHeight: _heroHeight,
      gridColumns: _gridColumns,
      cardRadius: _cardRadius,
      floatingNavigation: _floatingNavigation,
      glassNavigation: _glassNavigation,
      navigationOpacity: _navigationOpacity,
      navigationStyle: _navigationStyle,
      customJson: _custom.encode(),
      dualJson:
          dual == null ? '' : dualPalettesToJson(dual.light, dual.dark),
      fineJson: fineTuneToJson(ThemeFineTune(
        cardShadow: _cardShadow,
        fontScale: _fontScale,
        spacingScale: _spacingScale,
        chipShape: _chipShape,
      )),
      fontName: _titleFont.startsWith('userfont-') ? _fontName : '',
      codeSourceId: _structureId == 'code'
          ? (_oldSourceId ?? '')
          : _draftSourceId,
      codeDraftSourceId: _structureId == 'code' ? '' : _draftSourceId,
    );
  }

  /// The leecat meta header carrying every form parameter — the
  /// same shape LeeCat's own themes carry, plus the bridge's data
  /// parameters (heroHeight / gridColumns) and the parametric
  /// marker the bridge keys its injection on.
  Map<String, Object?> _metaMap(MergedThemeParams params) {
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
  String _withMeta(String source, MergedThemeParams params,
      {bool preserve = false}) {
    Map<String, Object?> meta = _metaMap(params);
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
  String _bakeCardRadius(String source, double radius) {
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

  Future<void> _save() async {
    final MergedThemeParams? params = _collect();
    if (params == null || _saving) return;
    setState(() => _saving = true);
    try {
      // The default structure has no RFW source to materialize:
      // the record's structureSourceId stays '' — the same value
      // home_theme_id carries for the built-in home — so applying
      // the record writes '' and the native home renders with the
      // record's palette (and bar component settings) only.
      String sourceId = '';
      if (params.structureId != 'code' &&
          _codeSource != null &&
          _codeSource!.trim().isNotEmpty) {
        // Switching structure away from code keeps the code as
        // a draft: materialize it like a structure source and
        // point the record at it (codeDraftSourceId rides the
        // custom JSON host-side). Saving must never delete code
        // the user only switched away from — if the draft
        // cannot be stored, the whole save stops.
        final ThemeSourceError? draftError =
            validateThemeSource(_codeSource!);
        if (draftError != null) {
          _toast('代码草稿第 ${draftError.line} 行有误，未保存：${draftError.message}');
          return;
        }
        params.codeDraftSourceId = '';
        final String draftText =
            _withMeta(_codeSource!, params, preserve: true);
        final ThemeSourceError? draftMetaError =
            validateThemeSource(draftText);
        if (draftMetaError != null) {
          _toast(
              '代码草稿第 ${draftMetaError.line} 行有误，未保存：${draftMetaError.message}');
          return;
        }
        final HomeThemeEntry? draftImported =
            await importUserThemeText(draftText);
        if (draftImported == null) {
          _toast('代码草稿保存失败，未保存');
          return;
        }
        params.codeDraftSourceId = draftImported.id;
      } else if (params.structureId == 'code') {
        params.codeDraftSourceId = '';
      }
      // No held code text: params keeps the stored draft
      // pointer from _collect, so an unread draft survives.
      if (params.structureId == 'code') {
        // 代码结构： the held source is the structure. It is
        // validated again here (the code editor already did, but
        // the form save must never store bad code), materialized
        // through the same 我的源码 import path as a template,
        // and applied by pointing home_theme_id at it — exactly
        // like a template structure, except the literals are the
        // user's own: no card-radius baking over their code.
        final String? code = _codeSource;
        if (code == null || code.trim().isEmpty) {
          _toast('还没有代码源码，请先点「代码编辑」完成源码');
          return;
        }
        final ThemeSourceError? error = validateThemeSource(code);
        if (error != null) {
          _toast('源码第 ${error.line} 行有误，未保存：${error.message}');
          return;
        }
        final String text = _withMeta(code, params, preserve: true);
        final ThemeSourceError? metaError = validateThemeSource(text);
        if (metaError != null) {
          _toast('源码第 ${metaError.line} 行有误，未保存：${metaError.message}');
          return;
        }
        final HomeThemeEntry? imported = await importUserThemeText(text);
        if (imported == null) {
          _toast('保存失败');
          return;
        }
        sourceId = imported.id;
      } else if (params.structureId.isNotEmpty &&
          params.structureId != 'custom') {
        final String source = await loadThemeText(params.structureId);
        final String text =
            _bakeCardRadius(_withMeta(source, params), params.cardRadius);
        final ThemeSourceError? error = validateThemeSource(text);
        if (error != null) {
          _toast('主题源码第 ${error.line} 行不合法，无法保存：${error.message}');
          return;
        }
        final HomeThemeEntry? imported = await importUserThemeText(text);
        if (imported == null) {
          _toast('保存失败');
          return;
        }
        sourceId = imported.id;
      }
      final String mergedId = await saveMergedTheme(
        id: widget.editingId,
        params: params,
        structureSourceId: sourceId,
      );
      // Retire the previous materialized source once the record
      // points at the new one — unless the home still uses it as a
      // standalone selection (then it stays a usable source theme).
      final String? oldSource = _oldSourceId;
      final Set<String> retireCandidates = <String>{
        if (oldSource != null && oldSource.isNotEmpty) oldSource,
        if (_draftSourceId.isNotEmpty) _draftSourceId,
        if (_retiredDraftSourceId.isNotEmpty) _retiredDraftSourceId,
      };
      _draftSourceId = params.codeDraftSourceId;
      _retiredDraftSourceId = '';
      _oldSourceId = sourceId;
      _initialSnapshot = _snapshot();
      for (final String candidate in retireCandidates) {
        if (candidate == sourceId ||
            candidate == params.codeDraftSourceId) {
          continue;
        }
        final bool stillUsedStandalone =
            homeThemeId.value == candidate && mergedThemeId.value != mergedId;
        // Materialized sources are content-addressed: another
        // record saved with identical parameters shares this file,
        // and deleting it would break that record's home. A
        // draft another record still points at is likewise kept.
        final bool sharedWithRecord = mergedUserThemes.value.any(
            (MergedThemeRecord r) =>
                r.id != mergedId &&
                (r.structureSourceId == candidate ||
                    r.params.codeDraftSourceId == candidate));
        if (!stillUsedStandalone && !sharedWithRecord) {
          try {
            await deleteUserTheme(candidate);
          } catch (_) {
            // A leftover file is harmless; the record is saved.
          }
        }
      }
      _clearDraft();
      // Only pop when the editor is the top route: if the code
      // page was opened while saving, popping would take the
      // code page (and its edits) instead of the editor.
      if (mounted && (ModalRoute.of(context)?.isCurrent ?? true)) {
        Navigator.of(context).pop(mergedId);
      }
    } on PlatformException catch (e) {
      _toast(e.message ?? '保存失败');
    } catch (_) {
      _toast('保存失败');
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  Widget _dropdownField({
    required String label,
    required String value,
    required VoidCallback onTap,
    Widget? leading,
  }) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.only(bottom: 14),
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(28),
        child: InputDecorator(
          decoration: InputDecoration(
            labelText: label,
            border: glassInputBorder(
              context,
              borderRadius: const BorderRadius.all(Radius.circular(28)),
            ),
            // Optional visual preview （海报形状行）: fixed slot so the
            // value text never shifts between shapes.
            prefixIcon: leading == null
                ? null
                : SizedBox(
                    width: 40,
                    height: 32,
                    child: Center(child: leading),
                  ),
            prefixIconConstraints: leading == null
                ? null
                : const BoxConstraints(minWidth: 0, minHeight: 0),
            suffixIcon: const Icon(Icons.arrow_drop_down),
          ),
          child: Text(value, style: TextStyle(color: scheme.onSurface)),
        ),
      ),
    );
  }

  /// Opens the visual colour picker for one of the four palette
  /// fields; the picked colour lands back in the field's
  /// controller as '#rrggbb', so saving and applying downstream
  /// are untouched. Cancelling leaves the field as it was.
  Future<void> _pickColor(
    String label,
    TextEditingController controller,
  ) async {
    setState(() {
      _activeColor = controller;
      _activeColorLabel = label;
    });
    final Color initial =
        mergedHexColor(controller.text) ?? const Color(0xFF808080);
    final Color? picked = await showColorPickerDialog(
      context,
      title: label,
      initialColor: initial,
      scheme: _editingScheme(),
    );
    if (picked != null) {
      controller.text = mergedColorHex(picked);
      _pushColorHistory(<String>[mergedColorHex(picked)]);
      if (mounted) setState(() {});
    }
  }

  /// A palette field: swatch + hex readout, not a keyboard field.
  /// Tapping anywhere on the row opens the colour picker (which
  /// still offers a manual hex box inside, for those who want it).
  Widget _hexField(String label, TextEditingController controller) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.only(bottom: 14),
      child: InkWell(
        onTap: () => unawaited(_pickColor(label, controller)),
        borderRadius: BorderRadius.circular(28),
        child: InputDecorator(
          decoration: InputDecoration(
            labelText: label,
            border: glassInputBorder(
              context,
              borderRadius: const BorderRadius.all(Radius.circular(28)),
            ),
            prefixIcon: Padding(
              padding: const EdgeInsets.all(12),
              child: Container(
                width: 20,
                height: 20,
                decoration: BoxDecoration(
                  color: _swatch(controller),
                  shape: BoxShape.circle,
                  border: Border.all(color: scheme.outlineVariant),
                ),
              ),
            ),
            suffixIcon: const Icon(Icons.palette),
          ),
          child: Text(
            controller.text.isEmpty ? '点按选择颜色' : controller.text,
            style: TextStyle(
              color: scheme.onSurface,
              fontFamily: 'monospace',
            ),
          ),
        ),
      ),
    );
  }

  /// A value row in the settings family's idiom: tap opens the
  /// choice dialog (this codebase picks values from dialogs, not
  /// sliders).
  Widget _valueRow({
    required String label,
    required String valueLabel,
    required List<(String, String)> options,
    required String current,
    required ValueChanged<String> onPick,
  }) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.only(bottom: 6),
      child: InkWell(
        onTap: () => unawaited(_pick(label, options, current, onPick)),
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 10),
          child: Row(
            children: <Widget>[
              Expanded(
                child: Text(label, style: const TextStyle(fontSize: 14)),
              ),
              Text(
                valueLabel,
                style: TextStyle(fontSize: 13, color: scheme.onSurfaceVariant),
              ),
              const SizedBox(width: 4),
              Icon(Icons.chevron_right,
                  size: 18, color: scheme.onSurfaceVariant),
            ],
          ),
        ),
      ),
    );
  }

  /// A toggle row built from proven widgets (the codebase has no
  /// Switch usage): label left, a pill right.
  Widget _toggleRow({
    required String label,
    String? subtitle,
    required bool value,
    required ValueChanged<bool> onChanged,
  }) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return InkWell(
      onTap: () => onChanged(!value),
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 10),
        child: Row(
          children: <Widget>[
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  Text(label, style: const TextStyle(fontSize: 14)),
                  if (subtitle != null)
                    Text(
                      subtitle,
                      style: TextStyle(
                          fontSize: 12, color: scheme.onSurfaceVariant),
                    ),
                ],
              ),
            ),
            UiStyleSwitch(value: value, onChanged: onChanged),
          ],
        ),
      ),
    );
  }

  Widget _modeButton(String label, bool selected, VoidCallback onTap) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(14),
      child: Container(
        padding: const EdgeInsets.symmetric(vertical: 10),
        decoration: BoxDecoration(
          color: selected
              ? glassSelectedColor(context, scheme.primaryContainer)
              : glassFaceColor(context, scheme.surfaceContainer),
          borderRadius: BorderRadius.circular(14),
          border: Border.all(
            color: selected ? scheme.primary : scheme.outlineVariant,
          ),
        ),
        alignment: Alignment.center,
        child: Text(
          label,
          style: TextStyle(
            fontSize: 13,
            fontWeight: selected ? FontWeight.w600 : FontWeight.normal,
            color: selected
                ? scheme.onPrimaryContainer
                : scheme.onSurfaceVariant,
          ),
        ),
      ),
    );
  }

  /// 常用色板 + 颜色历史： tapping a swatch fills the last-touched
  /// colour field ([_activeColorLabel]).
  Widget _swatchRow() {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    const List<String> common = <String>[
      '#0b57d0', '#6750a4', '#b3261e', '#e65100', '#f9a825',
      '#2e7d32', '#00838f', '#1565c0', '#6a1b9a', '#ad1457',
      '#4e342e', '#37474f', '#ffffff', '#f5f0e8', '#20242a',
      '#000000',
    ];
    Widget swatch(String hex) {
      final Color? color = mergedHexColor(hex);
      if (color == null) return const SizedBox.shrink();
      return InkWell(
        onTap: () {
          setState(() => _activeColor.text = hex);
          _pushColorHistory(<String>[hex]);
          if (mounted) setState(() {});
        },
        borderRadius: BorderRadius.circular(14),
        child: Container(
          width: 28,
          height: 28,
          decoration: BoxDecoration(
            color: color,
            shape: BoxShape.circle,
            border: Border.all(color: scheme.outlineVariant),
          ),
        ),
      );
    }

    return Padding(
      padding: const EdgeInsets.only(bottom: 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            '常用色板 · 点按填入$_activeColorLabel',
            style:
                TextStyle(fontSize: 12, color: scheme.onSurfaceVariant),
          ),
          const SizedBox(height: 6),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: <Widget>[for (final String hex in common) swatch(hex)],
          ),
          if (_colorHistory.isNotEmpty) ...<Widget>[
            const SizedBox(height: 10),
            Text(
              '颜色历史',
              style:
                  TextStyle(fontSize: 12, color: scheme.onSurfaceVariant),
            ),
            const SizedBox(height: 6),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: <Widget>[
                for (final String hex in _colorHistory) swatch(hex),
              ],
            ),
          ],
        ],
      ),
    );
  }

  /// The 自定义结构拼版区： the built-in home's real sections with
  /// switches and up/down ordering, plus the poster wall's shape,
  /// columns and image ratio. Every control writes the definition
  /// the home page renders from — no decorative switches.
  Widget _customBuilder() {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    String labelOf(String id) {
      for (final (String key, String label)
          in CustomHomeDefinition.sectionCatalog) {
        if (key == id) return label;
      }
      return id;
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        const SizedBox(height: 6),
        Text(
          '自定义结构 · 拼版',
          style: TextStyle(
            fontSize: 13,
            fontWeight: FontWeight.w600,
            color: scheme.primary,
          ),
        ),
        const SizedBox(height: 4),
        Text(
          '开关决定区块显不显示，上下箭头排顺序，应用后首页照此渲染。海报墙排在后面的区块会落在列表末尾。',
          style: TextStyle(fontSize: 12, color: scheme.onSurfaceVariant),
        ),
        const SizedBox(height: 4),
        for (int i = 0; i < _custom.sections.length; i++)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 2),
            child: Row(
              children: <Widget>[
                Expanded(
                  child: Text(
                    labelOf(_custom.sections[i].id),
                    style: TextStyle(
                      fontSize: 14,
                      color: _custom.sections[i].on
                          ? scheme.onSurface
                          : scheme.onSurfaceVariant,
                    ),
                  ),
                ),
                IconButton(
                  icon: const Icon(Icons.arrow_upward, size: 18),
                  visualDensity: VisualDensity.compact,
                  onPressed: i == 0
                      ? null
                      : () => setState(() {
                            final CustomHomeSection moved =
                                _custom.sections.removeAt(i);
                            _custom.sections.insert(i - 1, moved);
                          }),
                ),
                IconButton(
                  icon: const Icon(Icons.arrow_downward, size: 18),
                  visualDensity: VisualDensity.compact,
                  onPressed: i == _custom.sections.length - 1
                      ? null
                      : () => setState(() {
                            final CustomHomeSection moved =
                                _custom.sections.removeAt(i);
                            _custom.sections.insert(i + 1, moved);
                          }),
                ),
                UiStyleSwitch(
                  value: _custom.sections[i].on,
                  onChanged: (bool value) =>
                      setState(() => _custom.sections[i].on = value),
                ),
              ],
            ),
          ),
        const SizedBox(height: 8),
        // Shape row carries a live mini preview of the current
        // shape at its true ratio (editing palette colours), and
        // opens the visual shape picker, not the text list.
        _dropdownField(
          label: '海报形状',
          value: _labelFor(
              CustomHomeDefinition.shapeCatalog, _custom.posterShape),
          leading: PosterShapePreview(
            shape: _custom.posterShape,
            ratio: _custom.posterRatio,
            maxWidth: 36,
            maxHeight: 30,
            radius: _cardRadius.clamp(0.0, 12.0).toDouble(),
            gradientColors: <Color>[
              mergedHexColor(_accent.text) ?? scheme.primary,
              mergedHexColor(_gradient.text) ?? scheme.tertiary,
            ],
          ),
          onTap: () => unawaited(_pickPosterShape()),
        ),
        if (_custom.posterShape != 'list') ...<Widget>[
          _valueRow(
            label: '海报列数',
            valueLabel: _custom.posterColumns == 0
                ? '跟随站源'
                : '${_custom.posterColumns} 列',
            options: const <(String, String)>[
              ('0', '跟随站源'),
              ('2', '2 列'),
              ('3', '3 列'),
              ('4', '4 列'),
              ('5', '5 列'),
            ],
            current: '${_custom.posterColumns}',
            onPick: (String value) =>
                setState(() => _custom.posterColumns = int.parse(value)),
          ),
          // Fixed-ratio shapes decide their own proportion: the
          // ratio field shows the saved value but does not open,
          // so no control on screen silently does nothing. The
          // saved ratio is kept and applies again on switching
          // back to a flexible shape.
          if (posterShapeHasFixedRatio(_custom.posterShape))
            _dropdownField(
              label: '海报比例（固有比例，不生效）',
              value: _labelFor(
                  CustomHomeDefinition.ratioCatalog, _custom.posterRatio),
              onTap: () {},
            )
          else
            _dropdownField(
              label: '海报比例',
              value: _labelFor(
                  CustomHomeDefinition.ratioCatalog, _custom.posterRatio),
              onTap: () => unawaited(_pick(
                '海报比例',
                CustomHomeDefinition.ratioCatalog,
                _custom.posterRatio,
                (String value) =>
                    setState(() => _custom.posterRatio = value),
              )),
            ),
          if (posterShapeRatioHint(_custom.posterShape) != null)
            Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: Text(
                posterShapeRatioHint(_custom.posterShape)!,
                style: TextStyle(
                    fontSize: 12, color: scheme.onSurfaceVariant),
              ),
            ),
          if (_custom.posterShape == 'rounded' ||
              _custom.posterShape == 'arch')
            _valueRow(
              label: '卡片圆角',
              valueLabel: '${_cardRadius.round()}',
              options: <(String, String)>[
                for (final int r in <int>[4, 8, 12, 16, 18, 20, 22, 26, 30])
                  ('$r', '$r'),
              ],
              current: '${_cardRadius.round()}',
              onPick: (String value) =>
                  setState(() => _cardRadius = double.parse(value)),
            ),
        ],
      ],
    );
  }

  /// 实时预览： a miniature home at the top of the form, repainted
  /// on every field change (the colour controllers already
  /// setState on edit; every other control does too). It mirrors
  /// what applying will do: the editing palette set (light/dark
  /// when dual), structure （默认/自定义 sections in order/模板 name),
  /// poster shape, card radius/shadow, chip shape, font scale,
  /// spacing and the bottom-bar declaration.
  Widget _preview() {
    final MergedPalette palette = _paletteFromFields();
    final Color bg = mergedHexColor(palette.background) ?? Colors.black;
    final Color grad = mergedHexColor(palette.gradient) ?? Colors.black;
    final Color panel = mergedHexColor(palette.surface) ?? Colors.grey;
    final Color accent = mergedHexColor(palette.accent) ?? Colors.white;
    final bool dark = bg.computeLuminance() < 0.18;
    final Color onBg = dark ? Colors.white : const Color(0xFF1B1B1F);
    // Dialog faces are panel-derived (surfaceContainer*), so
    final Color onAccent =
        accent.computeLuminance() > 0.18 ? Colors.black : Colors.white;
    final String? fontFamily = effectiveTitleFontFamily(switch (_titleFont) {
      'serif' => 'NotoSerifSC',
      'wenkai' => 'LXGWWenKaiLite',
      'mono' => 'monospace',
      _ => _titleFont.startsWith('userfont-') ? _titleFont : null,
    });
    final double gap = 8 * _spacingScale;
    final double chipRadius = switch (_chipShape) {
      'rounded' => 10.0,
      'square' => 4.0,
      _ => 17.0,
    };
    final String structureLabel = _structureId.isEmpty
        ? '默认结构'
        : _structureId == 'custom'
            ? '自定义结构'
            : _structureId == 'code'
                ? '代码结构'
                : _labelFor(_structureOptions, _structureId);
    bool sectionOn(String id) =>
        _structureId != 'custom' || _custom.sectionOn(id);
    final String shape =
        _structureId == 'custom' ? _custom.posterShape : 'rounded';

    // Preview columns follow the definition being edited (0 =
    // 跟随站源 previews as 3, the wall's own fallback), so the
    // mock poster's size matches the applied wall.
    final int previewColumns = _structureId == 'custom'
        ? (_custom.posterColumns <= 0
            ? 3
            : _custom.posterColumns.clamp(2, 5).toInt())
        : 3;
    Widget poster() {
      // True effective ratio, fitted into the mock cell: the
      // preview must not stretch a heart/star the way the wall
      // used to.
      return Expanded(
        child: SizedBox(
          height: 84,
          child: Center(
            child: PosterShapePreview(
              shape: shape,
              ratio: _structureId == 'custom'
                  ? _custom.posterRatio
                  : 'poster',
              maxWidth: 228 / previewColumns,
              maxHeight: 84,
              radius: _cardRadius.clamp(0.0, 30.0).toDouble(),
              gradientColors: <Color>[accent, grad],
              shadowDepth: _cardShadow,
            ),
          ),
        ),
      );
    }

    Widget chip(String label, bool selected) {
      return Container(
        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
        decoration: BoxDecoration(
          color: selected ? accent : panel,
          borderRadius: BorderRadius.circular(chipRadius),
        ),
        child: Text(
          label,
          style: TextStyle(
            fontSize: 11 * _fontScale,
            color: selected ? onAccent : onBg,
            fontWeight: selected ? FontWeight.w600 : FontWeight.normal,
          ),
        ),
      );
    }

    return Container(
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: <Color>[bg, grad],
        ),
        borderRadius: BorderRadius.circular(20),
        border: Border.all(
          color: Theme.of(context).colorScheme.outlineVariant,
        ),
      ),
      padding: const EdgeInsets.fromLTRB(14, 10, 14, 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Container(
                width: 22,
                height: 22,
                decoration: BoxDecoration(
                  color: accent,
                  borderRadius: BorderRadius.circular(7),
                ),
                child: Icon(Icons.play_arrow_rounded,
                    size: 14, color: onAccent),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: Text(
                  _name.text.trim().isEmpty ? '我的主题' : _name.text.trim(),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    color: onBg,
                    fontSize: 15 * _fontScale,
                    fontWeight: FontWeight.w700,
                    fontFamily: fontFamily,
                  ),
                ),
              ),
              Text(
                _dual ? (_editDark ? '深色套' : '浅色套') : structureLabel,
                style: TextStyle(
                  color: onBg.withAlpha(170),
                  fontSize: 11 * _fontScale,
                ),
              ),
            ],
          ),
          if (sectionOn('search')) ...<Widget>[
            SizedBox(height: gap),
            Container(
              height: 28,
              padding: const EdgeInsets.symmetric(horizontal: 10),
              decoration: BoxDecoration(
                color: panel,
                borderRadius: BorderRadius.circular(14),
              ),
              child: Row(
                children: <Widget>[
                  Icon(Icons.search, size: 14, color: onBg.withAlpha(170)),
                  const SizedBox(width: 6),
                  Text(
                    '搜索影片',
                    style: TextStyle(
                      color: onBg.withAlpha(170),
                      fontSize: 12 * _fontScale,
                    ),
                  ),
                ],
              ),
            ),
          ],
          if (sectionOn('tabs')) ...<Widget>[
            SizedBox(height: gap),
            Row(
              children: <Widget>[
                chip('推荐', true),
                SizedBox(width: gap),
                chip('电影', false),
                SizedBox(width: gap),
                chip('剧集', false),
              ],
            ),
          ],
          if (sectionOn('banner') && (_structureId == 'custom' || _hero)) ...<Widget>[
            SizedBox(height: gap),
            if (_structureId == 'custom' &&
                shape != 'rounded' &&
                shape != 'list')
              // Shaped banner mock: centred shaped poster, like
              // the real banner under this shape.
              SizedBox(
                height: 64,
                child: Center(
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: <Widget>[
                      PosterShapePreview(
                        shape: shape,
                        ratio: _custom.posterRatio,
                        maxWidth: 72,
                        maxHeight: 60,
                        radius: _cardRadius.clamp(0.0, 30.0).toDouble(),
                        gradientColors: <Color>[accent, grad],
                        shadowDepth: _cardShadow,
                      ),
                      const SizedBox(width: 10),
                      Text(
                        '轮播主视觉',
                        style: TextStyle(
                          color: onBg,
                          fontSize: 13 * _fontScale,
                          fontWeight: FontWeight.w600,
                          fontFamily: fontFamily,
                        ),
                      ),
                    ],
                  ),
                ),
              )
            else
              Container(
                height: 54,
                width: double.infinity,
                decoration: BoxDecoration(
                  gradient: LinearGradient(
                    colors: <Color>[accent, grad],
                  ),
                  borderRadius:
                      BorderRadius.circular(_cardRadius.clamp(0.0, 30.0).toDouble()),
                ),
                alignment: Alignment.bottomLeft,
                padding: const EdgeInsets.all(10),
                child: Text(
                  '轮播主视觉',
                  style: TextStyle(
                    color: onAccent,
                    fontSize: 13 * _fontScale,
                    fontWeight: FontWeight.w600,
                    fontFamily: fontFamily,
                  ),
                ),
              ),
          ],
          if (sectionOn('grid')) ...<Widget>[
            SizedBox(height: gap),
            if (shape == 'list')
              Column(
                children: <Widget>[
                  Row(children: <Widget>[poster()]),
                  SizedBox(height: gap),
                  Row(children: <Widget>[poster()]),
                ],
              )
            else
              Row(
                children: <Widget>[
                  for (int i = 0; i < previewColumns; i++) ...<Widget>[
                    if (i > 0) SizedBox(width: gap),
                    poster(),
                  ],
                ],
              ),
          ],
          SizedBox(height: gap),
          // Bottom-bar mock: floating capsule vs edge-to-edge,
          // glass translucency from the declaration.
          Container(
            height: 34,
            margin: EdgeInsets.symmetric(
                horizontal: _floatingNavigation ? 36 : 0),
            decoration: BoxDecoration(
              color: panel.withAlpha(
                  _glassNavigation
                      ? (_navigationOpacity * 255).round().clamp(40, 255)
                      : 255),
              borderRadius: BorderRadius.circular(
                  _floatingNavigation ? 17 : 6),
            ),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.spaceEvenly,
              children: <Widget>[
                Icon(Icons.home, size: 16, color: accent),
                Icon(Icons.live_tv, size: 16, color: onBg.withAlpha(170)),
                Icon(Icons.folder_outlined,
                    size: 16, color: onBg.withAlpha(170)),
                Icon(Icons.settings_outlined,
                    size: 16, color: onBg.withAlpha(170)),
              ],
            ),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final bool editing = widget.editingId != null;
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (bool didPop, Object? result) {
        if (!didPop) unawaited(_requestLeave());
      },
      child: Scaffold(
      appBar: AppBar(
        backgroundColor: Colors.transparent,
        flexibleSpace: const GlassSurface(
          keepBlurWhileScrolling: true,
          child: SizedBox.expand(),
        ),
        title: Text(editing ? '编辑我的主题' : '新增我的主题'),
        actions: <Widget>[
          IconButton(
            tooltip: '代码编辑 · 整个主题',
            onPressed: () => unawaited(_openThemeCodeEditor()),
            icon: Icon(uiStyleIcon(Icons.code_outlined, uiStyle.value)),
          ),
          TextButton(
            onPressed: _saving ? null : () => unawaited(_save()),
            child: const Text('保存'),
          ),
        ],
      ),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(20, 16, 20, 40),
        children: <Widget>[
          _preview(),
          const SizedBox(height: 12),
          _codeTopEntry(),
          const SizedBox(height: 16),
          TextField(
            controller: _name,
            maxLength: 30,
            decoration: InputDecoration(
              labelText: '主题名称',
              border: glassInputBorder(
                context,
                borderRadius: const BorderRadius.all(Radius.circular(28)),
              ),
            ),
          ),
          const SizedBox(height: 2),
          TextField(
            controller: _description,
            maxLength: 100,
            decoration: InputDecoration(
              labelText: '描述（可选）',
              border: glassInputBorder(
                context,
                borderRadius: const BorderRadius.all(Radius.circular(28)),
              ),
            ),
          ),
          const SizedBox(height: 2),
          _toggleRow(
            label: '浅深双套',
            subtitle: '浅色深色各一套四色，跟系统明暗自动切',
            value: _dual,
            onChanged: _setDual,
          ),
          if (_dual)
            Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: Row(
                children: <Widget>[
                  Expanded(
                    child: _modeButton('浅色套', !_editDark,
                        () => _switchEditMode(false)),
                  ),
                  const SizedBox(width: 10),
                  Expanded(
                    child: _modeButton(
                        '深色套', _editDark, () => _switchEditMode(true)),
                  ),
                ],
              ),
            ),
          Padding(
            padding: const EdgeInsets.only(bottom: 10),
            child: Wrap(
              spacing: 8,
              runSpacing: 8,
              children: <Widget>[
                OutlinedButton.icon(
                  onPressed: _randomPalette,
                  icon: const Icon(Icons.casino_outlined, size: 18),
                  label: const Text('随机配色'),
                ),
                OutlinedButton.icon(
                  onPressed: () => unawaited(_absorbColors('pickImageColors')),
                  icon: const Icon(Icons.image_outlined, size: 18),
                  label: const Text('图片吸色'),
                ),
                OutlinedButton.icon(
                  onPressed: () =>
                      unawaited(_absorbColors('getWallpaperColors')),
                  icon: const Icon(Icons.wallpaper_outlined, size: 18),
                  label: const Text('壁纸吸色'),
                ),
              ],
            ),
          ),
          _swatchRow(),
          _dropdownField(
            label: '配色',
            value: '选择后填入下面四色',
            onTap: () => unawaited(_pick(
              '配色',
              <(String, String)>[
                for (int i = 0; i < _palettePresets.length; i++)
                  ('$i', _palettePresets[i].$1),
              ],
              () {
                final MergedPalette now = _paletteFromFields();
                for (int i = 0; i < _palettePresets.length; i++) {
                  final MergedPalette p = _palettePresets[i].$2;
                  if (p.accent == now.accent &&
                      p.background == now.background &&
                      p.gradient == now.gradient &&
                      p.surface == now.surface) {
                    return '$i';
                  }
                }
                return '';
              }(),
              (String value) {
                final MergedPalette palette =
                    _palettePresets[int.parse(value)].$2;
                setState(() {
                  _accent.text = palette.accent;
                  _background.text = palette.background;
                  _gradient.text = palette.gradient;
                  _surface.text = palette.surface;
                });
              },
              swatches: <String, List<Color>>{
                for (int i = 0; i < _palettePresets.length; i++)
                  '$i': <Color>[
                    mergedHexColor(_palettePresets[i].$2.accent) ??
                        Colors.transparent,
                    mergedHexColor(_palettePresets[i].$2.background) ??
                        Colors.transparent,
                    mergedHexColor(_palettePresets[i].$2.gradient) ??
                        Colors.transparent,
                    mergedHexColor(_palettePresets[i].$2.surface) ??
                        Colors.transparent,
                  ],
              },
            )),
          ),
          _hexField('主色', _accent),
          _hexField('背景色', _background),
          _hexField('渐变色', _gradient),
          _hexField('面板色', _surface),
          _dropdownField(
            label: '主题结构',
            value: _structureId == 'code'
                ? '代码结构（在上方代码编辑里改）'
                : _labelFor(_structureOptions, _structureId),
            onTap: () => unawaited(_pick(
              '主题结构',
              _structureOptions,
              _structureId,
              // Switching away from 代码结构 keeps the code as a
              // draft (saved with the theme, restored on
              // re-edit); switching back is via 代码编辑.
              (String value) => setState(() => _structureId = value),
            )),
          ),
          if (_structureId == 'custom') _customBuilder(),
          _dropdownField(
            label: '标题字体',
            value: _titleFont.startsWith('userfont-')
                ? '自定义字体${_fontName.isEmpty ? '' : ' · $_fontName'}'
                : _labelFor(
                    const <(String, String)>[
                      ('sans', '默认'),
                      ('serif', '衬线'),
                      ('wenkai', '文楷'),
                      ('mono', '等宽'),
                    ],
                    _titleFont,
                  ),
            onTap: () => unawaited(_pick(
              '标题字体',
              const <(String, String)>[
                ('sans', '默认'),
                ('serif', '衬线'),
                ('wenkai', '文楷'),
                ('mono', '等宽'),
              ],
              _titleFont,
              (String value) {
                setState(() {
                  _titleFont = value;
                  if (!value.startsWith('userfont-')) _fontName = '';
                });
                _ensurePreviewFont(promptIfUnavailable: true);
              },
            )),
          ),
          Padding(
            padding: const EdgeInsets.only(bottom: 8),
            child: Wrap(
              spacing: 8,
              children: <Widget>[
                OutlinedButton.icon(
                  onPressed: () => unawaited(_importFont()),
                  icon: const Icon(Icons.font_download_outlined, size: 18),
                  label: const Text('导入字体文件'),
                ),
                if (_titleFont.startsWith('userfont-'))
                  OutlinedButton(
                    onPressed: () => setState(() {
                      _titleFont = 'sans';
                      _fontName = '';
                    }),
                    child: const Text('不用自定义字体'),
                  ),
              ],
            ),
          ),
          const SizedBox(height: 6),
          Text(
            '组件',
            style: TextStyle(
              fontSize: 13,
              fontWeight: FontWeight.w600,
              color: scheme.primary,
            ),
          ),
          const SizedBox(height: 8),
          if (_structureId.isEmpty)
            Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: Text(
                '默认主题结构用应用自带首页版式：四色与底栏组件（悬浮/玻璃/透明度/样式）生效；布局、轮播、列数、圆角、标题字体是结构模板参数，会保存但不套用到默认首页。',
                style:
                    TextStyle(fontSize: 12, color: scheme.onSurfaceVariant),
              ),
            ),
          if (_structureId == 'code')
            Padding(
              padding: const EdgeInsets.only(bottom: 10),
              child: Text(
                '代码结构按源码渲染（上方预览是配色与组件示意）：布局、轮播、列数仍经元数据注入源码，卡片圆角等字面值以代码为准，不再自动改写。',
                style:
                    TextStyle(fontSize: 12, color: scheme.onSurfaceVariant),
              ),
            ),
          if (_structureId != 'custom')
            _dropdownField(
              label: '布局',
            value: _labelFor(
              const <(String, String)>[
                ('posters', '海报墙'),
                ('landscape', '宽幅'),
                ('compact', '紧凑列表'),
              ],
              _layout,
            ),
            onTap: () => unawaited(_pick(
              '布局',
              const <(String, String)>[
                ('posters', '海报墙'),
                ('landscape', '宽幅'),
                ('compact', '紧凑列表'),
              ],
              _layout,
              (String value) => setState(() => _layout = value),
            )),
          ),
          if (_structureId != 'custom')
            _toggleRow(
              label: '轮播主视觉',
            value: _hero,
            onChanged: (bool value) => setState(() => _hero = value),
          ),
          if (_structureId != 'custom' && _hero)
            _valueRow(
              label: '主视觉高度',
              valueLabel: '${_heroHeight.round()}',
              options: <(String, String)>[
                for (final int h in <int>[160, 180, 200, 220, 240, 260, 280, 300, 320])
                  ('$h', '$h'),
              ],
              current: '${_heroHeight.round()}',
              onPick: (String value) =>
                  setState(() => _heroHeight = double.parse(value)),
            ),
          if (_structureId != 'custom')
            _valueRow(
              label: '网格列数',
            valueLabel: '$_gridColumns 列',
            options: const <(String, String)>[
              ('2', '2 列'),
              ('3', '3 列'),
              ('4', '4 列'),
            ],
            current: '$_gridColumns',
            onPick: (String value) =>
                setState(() => _gridColumns = int.parse(value)),
          ),
          if (_structureId != 'custom')
            _valueRow(
              label: '卡片圆角',
              valueLabel: '${_cardRadius.round()}',
              options: <(String, String)>[
                for (final int r in <int>[4, 8, 12, 16, 18, 20, 22, 26, 30])
                  ('$r', '$r'),
              ],
              current: '${_cardRadius.round()}',
              onPick: (String value) =>
                  setState(() => _cardRadius = double.parse(value)),
            ),
          _toggleRow(
            label: '悬浮导航',
            subtitle: '底栏悬浮胶囊；关则贴边通栏',
            value: _floatingNavigation,
            onChanged: (bool value) =>
                setState(() => _floatingNavigation = value),
          ),
          _toggleRow(
            label: '玻璃导航',
            subtitle: '底栏半透明玻璃；关则实色',
            value: _glassNavigation,
            onChanged: (bool value) =>
                setState(() => _glassNavigation = value),
          ),
          _valueRow(
            label: '底栏透明度',
            valueLabel: _navigationOpacity.toStringAsFixed(2),
            options: const <(String, String)>[
              ('0.2', '0.20'),
              ('0.28', '0.28'),
              ('0.35', '0.35'),
              ('0.5', '0.50'),
              ('0.7', '0.70'),
              ('0.85', '0.85'),
              ('1.0', '1.00（实色）'),
            ],
            current: '$_navigationOpacity',
            onPick: (String value) =>
                setState(() => _navigationOpacity = double.parse(value)),
          ),
          _dropdownField(
            label: '底部导航栏样式',
            value: _navigationStyleLabel(_navigationStyle),
            onTap: () => unawaited(_pick(
              '底部导航栏样式',
              _navigationStyleOptions,
              _navigationStyle ?? '',
              (String value) => setState(
                  () => _navigationStyle = value.isEmpty ? null : value),
            )),
          ),
          _valueRow(
            label: '卡片阴影',
            valueLabel: _cardShadow == 0 ? '无' : '${_cardShadow.round()}',
            options: const <(String, String)>[
              ('0', '无'),
              ('6', '轻'),
              ('12', '中'),
              ('18', '重'),
              ('24', '最重'),
            ],
            current: '${_cardShadow.round()}',
            onPick: (String value) =>
                setState(() => _cardShadow = double.parse(value)),
          ),
          _valueRow(
            label: '首页字号',
            valueLabel: '${(_fontScale * 100).round()}%',
            options: const <(String, String)>[
              ('0.85', '85%'),
              ('0.92', '92%'),
              ('1.0', '100%'),
              ('1.08', '108%'),
              ('1.15', '115%'),
              ('1.3', '130%'),
            ],
            current: '$_fontScale',
            onPick: (String value) =>
                setState(() => _fontScale = double.parse(value)),
          ),
          _valueRow(
            label: '首页间距',
            valueLabel: '${(_spacingScale * 100).round()}%',
            options: const <(String, String)>[
              ('0.6', '紧凑 60%'),
              ('0.8', '80%'),
              ('1.0', '100%'),
              ('1.25', '125%'),
              ('1.5', '150%'),
              ('1.8', '宽松 180%'),
            ],
            current: '$_spacingScale',
            onPick: (String value) =>
                setState(() => _spacingScale = double.parse(value)),
          ),
          _dropdownField(
            label: '分类 chip 形状',
            value: _labelFor(
              const <(String, String)>[
                ('auto', '跟随界面风格'),
                ('pill', '胶囊'),
                ('rounded', '圆角'),
                ('square', '方角'),
              ],
              _chipShape,
            ),
            onTap: () => unawaited(_pick(
              '分类 chip 形状',
              const <(String, String)>[
                ('auto', '跟随界面风格'),
                ('pill', '胶囊'),
                ('rounded', '圆角'),
                ('square', '方角'),
              ],
              _chipShape,
              (String value) => setState(() => _chipShape = value),
            )),
          ),
          const SizedBox(height: 20),
          FilledButton(
            style: FilledButton.styleFrom(
              side: glassFrameSide(context),
              backgroundColor:
                  glassButtonColor(context, scheme.primary),
              foregroundColor: glassButtonForeground(
                  context, scheme.primary, scheme.onPrimary),
              padding: const EdgeInsets.symmetric(vertical: 14),
            ),
            onPressed: _saving ? null : () => unawaited(_save()),
            child: Text(_saving ? '保存中…' : '保存'),
          ),
          const SizedBox(height: 10),
          Text(
            '保存后回到主题库点选即应用。结构决定首页的组件排布，配色决定全 App 的颜色；组件参数写进主题的元数据，首页桥与底栏会照着渲染。内置主题永远不会被覆盖。',
            style: TextStyle(fontSize: 12, color: scheme.onSurfaceVariant),
          ),
        ],
      ),
      ),
    );
  }
}
