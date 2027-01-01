import 'dart:async' show unawaited;
import 'dart:convert' show jsonDecode, jsonEncode;

import 'package:flutter/services.dart'
    show MethodChannel, PlatformException;
import 'package:material_ui/material_ui.dart';

import 'bottom_nav_style.dart';
import 'bottom_nav_style_page.dart';
import 'global_theme.dart';
import 'global_theme_editor_page.dart';
import 'home_theme.dart';
import 'home_theme_editor_page.dart';
import 'live_theme.dart';
import 'merged_theme.dart';
import 'random_theme.dart';
import 'pigeon/c1_messages.g.dart';
import 'theme_code_editor_page.dart';
import 'theme_condition_rules.dart';
import 'theme_condition_rules_page.dart';
import 'theme_editor_page.dart';
import 'ui_glass.dart';
import 'ui_style.dart';
import 'ui_style_page.dart';
import 'widgets/settings_row.dart';

/// The merged theme library (routes /theme, /home-theme and
/// /global-theme all land here; the latter two open the matching
/// filter). One card per theme, where a theme is a home structure
/// bound to a whole-app palette — plus palette-only cards for the
/// global packages, which leave the structure alone.
///
/// Tapping a card applies it immediately (one host call writes the
/// structure and the palette; see merged_theme.dart). The app bar
/// keeps the source import menu （本地文件 / 粘贴源码） as the
/// advanced route, and each card's menu reaches the parametric
/// editor, the source editor, export and delete as its kind allows.
///
/// Back behaviour: entering this page is a host route assertion
/// (B7 row -> C1ScreenActivity.start -> onNewIntent recordPush ->
/// _showRoute replaces the root stack), so the host history holds
/// [/settings, /theme] and the host root back would land back on
/// the settings home — but only if Dart signals it. The PopScope
/// below converts a system back press into that signal
/// (closeScreen), exactly like every other top-level page; without
/// it the press dies at the root Navigator (this page is its only
/// route) and the unhandled pop closes the whole task to the
/// desktop. The filters are plain page state, never routes, and
/// both editors are pushed as plain routes above this page, so
/// back from an editor pops back here.
class ThemeLibraryPage extends StatefulWidget {
  const ThemeLibraryPage({super.key, this.initialFilter = 0});

  /// 0 = 全部， 1 = 内置， 2 = 我的， 3 = 仅配色.
  final int initialFilter;

  @override
  State<ThemeLibraryPage> createState() => _ThemeLibraryPageState();
}

class _ThemeLibraryPageState extends State<ThemeLibraryPage> {
  static const MethodChannel _channel =
      MethodChannel('com.github.maoyingshi.osc.tv/ui_config');
  late int _filter;
  final ScrollController _scrollController = ScrollController();

  /// Anchors the active card inside the grid so a filter switch can
  /// scroll it into view (the grid is shrink-wrapped inside the
  /// page ListView, so every card is built and keyed).
  final GlobalKey _activeCardKey = GlobalKey();
  bool _locateActivePending = false;
  bool _randomizing = false;
  bool _liveBusy = false;
  bool _resetTopPending = false;

  @override
  void dispose() {
    _scrollController.dispose();
    super.dispose();
  }

  /// Switches the filter and settles the scroll position for the
  /// new list: a chip tap locates the active theme inside the
  /// category just opened (or returns to the top when it is not
  /// in it); a programmatic switch after saving/importing returns
  /// to the top, where the just-saved cards land. Without this
  /// the old offset carried over and the new list opened mid-way.
  void _setFilter(int filter, {bool locateActive = false}) {
    if (!mounted) return;
    setState(() {
      _filter = filter;
      _locateActivePending = locateActive;
      _resetTopPending = !locateActive;
    });
  }

  @override
  void initState() {
    super.initState();
    _filter = widget.initialFilter;
    unawaited(loadMergedThemeId());
    unawaited(loadMergedUserThemes());
    unawaited(loadUserThemes());
    unawaited(loadUserGlobalThemes());
    unawaited(loadGlobalThemeId());
    unawaited(loadThemeRules(force: true));
  }

  Future<void> _onBack() async {
    try {
      await C1HostApi().closeScreen();
    } catch (_) {
      // The host is gone; nothing to go back to.
    }
  }

  void _toast(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> _apply(MergedThemeEntry entry) async {
    final bool ok = await applyMergedTheme(entry);
    _toast(ok ? '已应用「${entry.name}」' : '应用失败');
  }

  /// 随机主题： reload the stored state first (a tap before the
  /// initState loads land must still find the dedicated random
  /// record instead of creating a second one), resolve the live
  /// theme as the base (its structure is a face the dice
  /// avoids), then roll everything including the home
  /// structure (see random_theme.dart).
  Future<void> _random() async {
    if (_randomizing) return;
    setState(() => _randomizing = true);
    try {
      await loadMergedUserThemes();
      await loadMergedThemeId();
      await loadUserThemes();
      await loadUserGlobalThemes();
      await loadHomeThemeId();
      final List<MergedThemeEntry> all = <MergedThemeEntry>[
        ...mergedRecordEntries(mergedUserThemes.value),
        ...mergedUserSourceEntries(mergedUserThemes.value, userThemes.value),
        ...mergedCatalog(),
        ...mergedUserGlobalEntries(userGlobalThemes.value),
      ];
      MergedThemeEntry? active;
      for (final MergedThemeEntry e in all) {
        if (e.id == mergedThemeId.value) active = e;
      }
      final MergedThemeParams base;
      if (active != null && !active.isPaletteOnly) {
        base = paramsFromMergedEntry(active);
      } else if (homeThemeId.value.isEmpty) {
        base = MergedThemeParams(
          name: randomThemeName,
          structureId: '',
          palette: globalPalettes['']!,
        );
      } else {
        MergedThemeEntry? structureEntry;
        for (final MergedThemeEntry e in all) {
          if (e.structureId == homeThemeId.value ||
              e.homeEntry?.id == homeThemeId.value ||
              e.record?.structureSourceId == homeThemeId.value) {
            structureEntry = e;
            break;
          }
        }
        base = structureEntry != null
            ? paramsFromMergedEntry(structureEntry)
            : MergedThemeParams(
                name: randomThemeName,
                structureId: homeThemeId.value,
                palette: globalPalettes['']!,
              );
      }
      final String summary = await applyRandomTheme(base);
      _toast(summary);
    } on PlatformException catch (e) {
      _toast(e.message ?? '随机失败');
    } catch (_) {
      _toast('随机失败');
    } finally {
      if (mounted) setState(() => _randomizing = false);
    }
  }

  /// 光影活主题 flagship toggle: on applies the whole
  /// combination, off restores the captured pre-flagship state
  /// (live_theme.dart).
  Future<void> _toggleLive(bool on) async {
    if (_liveBusy) return;
    setState(() => _liveBusy = true);
    try {
      final String summary =
          on ? await enableLiveTheme() : await disableLiveTheme();
      _toast(summary);
    } catch (_) {
      _toast(on ? '光影活主题开启失败' : '光影活主题关闭失败');
    } finally {
      if (mounted) setState(() => _liveBusy = false);
    }
  }

  Future<void> _create() async {
    final String? saved = await Navigator.of(context).push<String>(
      MaterialPageRoute<String>(
        builder: (BuildContext context) => const ThemeEditorPage(),
      ),
    );
    if (saved != null) {
      _setFilter(2);
      _toast('已保存，点选即可应用');
    }
  }

  Future<void> _editParametric(MergedThemeEntry entry) async {
    final String? saved = await Navigator.of(context).push<String>(
      MaterialPageRoute<String>(
        builder: (BuildContext context) => ThemeEditorPage(
          initial: paramsFromMergedEntry(entry),
          editingId: entry.record?.id,
        ),
      ),
    );
    if (saved != null) {
      _setFilter(2);
      _toast('已保存，点选即可应用');
    }
  }

  /// 复制一份改： any card (built-in, palette, own record) opens
  /// in the editor as a fresh theme — saving creates a new record
  /// and never touches the original.
  Future<void> _copyTheme(MergedThemeEntry entry) async {
    final MergedThemeParams params = paramsFromMergedEntry(entry);
    // A copy of the 随机主题 record is a plain record: the
    // stable random identity stays with the original, or the
    // next roll could update the copy instead.
    params.randomTheme = false;
    params.name = '${params.name} 副本';
    if (params.name.runes.length > 30) {
      params.name = String.fromCharCodes(params.name.runes.take(30));
    }
    final String? saved = await Navigator.of(context).push<String>(
      MaterialPageRoute<String>(
        builder: (BuildContext context) =>
            ThemeEditorPage(initial: params),
      ),
    );
    if (saved != null) {
      _setFilter(2);
      _toast('已保存副本，点选即可应用');
    }
  }

  /// The source editor stays as the advanced entry: on an imported
  /// theme it edits its source; on a built-in, a copy.
  Future<void> _editSource(HomeThemeEntry entry) async {
    final bool mine = isUserThemeId(entry.id);
    final HomeThemeEntry? saved =
        await Navigator.of(context).push<HomeThemeEntry>(
      MaterialPageRoute<HomeThemeEntry>(
        builder: (BuildContext context) => HomeThemeEditorPage(
          title: mine ? '编辑主题' : '编辑副本',
          entry: entry,
          editingId: mine ? entry.id : null,
        ),
      ),
    );
    if (saved != null) {
      _setFilter(2);
      _toast('已保存「${saved.name}」，点选即可应用');
    }
  }

  Future<void> _editGlobalPackage(GlobalThemeEntry entry) async {
    final GlobalThemeEntry? saved =
        await Navigator.of(context).push<GlobalThemeEntry>(
      MaterialPageRoute<GlobalThemeEntry>(
        builder: (BuildContext context) => GlobalThemeEditorPage(
          sourceId: entry.id,
          editingId: isUserGlobalThemeId(entry.id) ? entry.id : null,
        ),
      ),
    );
    if (saved != null) _toast('已保存「${saved.name}」');
  }

  Future<void> _importFile() async {
    try {
      final Set<String> before = <String>{
        for (final HomeThemeEntry e in userThemes.value) e.id,
      };
      final HomeThemeEntry? entry = await importUserTheme();
      if (entry != null) {
        // The host picker stores before Dart sees the text, so
        // validate after: a newly stored bad source is removed
        // again instead of failing on the home screen. A source
        // that already existed (same content id) is left alone —
        // something may already point at it.
        final ThemeSourceError? error =
            validateThemeSource(await loadThemeText(entry.id));
        if (error != null) {
          if (!before.contains(entry.id)) {
            await deleteUserTheme(entry.id);
          }
          _toast('源码第 ${error.line} 行有误，未导入：${error.message}');
          return;
        }
        _setFilter(2);
        _toast('已导入「${entry.name}」，点选即可应用');
      }
    } on PlatformException catch (e) {
      _toast(e.message ?? '导入失败');
    } catch (_) {
      _toast('导入失败');
    }
  }

  Future<void> _importPaste() async {
    final HomeThemeEntry? entry =
        await Navigator.of(context).push<HomeThemeEntry>(
      MaterialPageRoute<HomeThemeEntry>(
        builder: (BuildContext context) => const HomeThemeEditorPage(
          title: '粘贴主题源码',
          startEmpty: true,
        ),
      ),
    );
    if (entry != null) {
      _setFilter(2);
      _toast('已保存「${entry.name}」，点选即可应用');
    }
  }

  Future<void> _export(HomeThemeEntry entry) async {
    try {
      final String text = await loadThemeText(entry.id);
      final bool ok = await exportThemeText('${entry.name}.lzt', text);
      _toast(ok ? '已导出「${entry.name}」' : '已取消导出');
    } catch (_) {
      _toast('导出失败');
    }
  }

  /// A zip-safe file name for one exported theme: illegal
  /// characters become '_', and names that collide after
  /// sanitizing get a ' (2)' / ' (3)' suffix before the extension.
  String _zipEntryName(String name, Set<String> used,
      [String extension = '.lzt']) {
    String base =
        name.replaceAll(RegExp(r'[\/\\:*?"<>|\x00-\x1F]'), '_').trim();
    if (base.isEmpty) base = '未命名主题';
    String stem = base;
    int n = 2;
    while (used.contains('$stem$extension')) {
      stem = '$base ($n)';
      n++;
    }
    used.add('$stem$extension');
    return '$stem$extension';
  }

  /// Shows a batch result: how many went through and, for the ones
  /// that did not, each name with its reason. A toast cannot hold a
  /// list, so failures always get this dialog.
  Future<void> _showBatchResult(
      String title, String summary, List<String> failures) async {
    if (!mounted) return;
    await showDialog<void>(
      context: context,
      barrierColor: glassBarrierColor(),
      builder: (BuildContext context) {
        return glassDialog(
          context: context,
          solidColor: Theme.of(context).colorScheme.surfaceContainerHigh,
          insetPadding:
              const EdgeInsets.symmetric(horizontal: 20, vertical: 24),
          // GlassPickerShell, not AlertDialog: an
          // AlertDialog's own Dialog Center expands to the
          // full inset area and the glass face became a
          // full-height empty slab.
          child: GlassPickerShell(
            title: title,
            showClose: false,
            child: ConstrainedBox(
              constraints: BoxConstraints(
                  maxHeight: MediaQuery.sizeOf(context).height * 0.55),
              child: SingleChildScrollView(
                child: Text('$summary\n${failures.join('\n')}'),
              ),
            ),
            actions: <Widget>[
              TextButton(
                onPressed: () => Navigator.of(context).pop(),
                child: const Text('知道了'),
              ),
            ],
          ),
        );
      },
    );
  }

  Future<void> _importBatch() async {
    List<ThemeZipEntry>? entries;
    try {
      entries = await importThemeZip();
    } on PlatformException catch (e) {
      _toast(e.message ?? '导入失败');
      return;
    } catch (_) {
      _toast('导入失败');
      return;
    }
    if (entries == null) return;
    if (entries.isEmpty) {
      _toast('压缩包里没有主题文件');
      return;
    }
    final Set<String> before = <String>{
      for (final HomeThemeEntry e in userThemes.value) e.id,
    };
    final List<String> imported = <String>[];
    final List<String> existed = <String>[];
    final List<String> importedGlobal = <String>[];
    final List<String> existedGlobal = <String>[];
    final List<String> failures = <String>[];
    // Imported title fonts travel as their own binary entries;
    // store them first (content-addressed, so the family a theme
    // JSON references lands on the same id) — also when the theme
    // itself turns out to be a duplicate already in the library.
    for (final ThemeZipEntry zipEntry in entries) {
      if (zipEntry.fontData == null) continue;
      try {
        await _channel.invokeMethod<Map<dynamic, dynamic>>(
          'importThemeFontData',
          <String, Object?>{
            'data': zipEntry.fontData,
            'name': zipEntry.name,
          },
        );
      } catch (_) {
        failures.add('${zipEntry.name}：字体导入失败');
      }
    }
    for (final ThemeZipEntry zipEntry in entries) {
      if (zipEntry.fontData != null) continue;
      if (zipEntry.text == null) {
        failures.add('${zipEntry.name}：${zipEntry.error ?? '无法读取'}');
        continue;
      }
      if (zipEntry.name.toLowerCase().endsWith('.json')) {
        // A global-theme file: v1 is name + four palette colours, v2
        // is the complete light/dark slot sets; both save through the
        // same host store as the editor's user packages.
        try {
          final _ParsedGlobalTheme parsed =
              _parseGlobalThemeJson(zipEntry.text!);
          if (parsed.mergedParams != null) {
            // A default-structure theme exported as JSON: recreate
            // the merged record itself (structure ''), not a
            // palette-only package. An identical record already in
            // the library counts as existed, like the other routes.
            final MergedThemeParams params = parsed.mergedParams!;
            // A template structure without its source text cannot
            // be recreated (applying would silently fall back to
            // the built-in home); report it instead of importing a
            // theme that lost its structure.
            if (params.structureId.isNotEmpty &&
                params.structureId != 'custom' &&
                (parsed.sourceText == null ||
                    parsed.sourceText!.isEmpty)) {
              throw const FormatException('missing theme source');
            }
            // The source text is part of the identity: a 代码结构
            // (or template) record whose parameters match but
            // whose code differs is a different theme, not an
            // already-imported duplicate.
            if (parsed.sourceText != null &&
                parsed.sourceText!.isNotEmpty) {
              final ThemeSourceError? sourceError =
                  validateThemeSource(parsed.sourceText!);
              if (sourceError != null) {
                throw FormatException(
                    '源码第 ${sourceError.line} 行有误：${sourceError.message}');
              }
            }
            bool duplicate = false;
            for (final MergedThemeRecord r in mergedUserThemes.value) {
              final bool sameParams =
                  r.params.structureId == params.structureId &&
                  r.params.customJson == params.customJson &&
                  r.params.dualJson == params.dualJson &&
                  r.params.fineJson == params.fineJson &&
                  r.params.name == params.name &&
                  r.params.description == params.description &&
                  r.params.titleFont == params.titleFont &&
                  r.params.fontName == params.fontName &&
                  r.params.layout == params.layout &&
                  r.params.hero == params.hero &&
                  r.params.heroHeight == params.heroHeight &&
                  r.params.gridColumns == params.gridColumns &&
                  r.params.cardRadius == params.cardRadius &&
                  r.params.floatingNavigation ==
                      params.floatingNavigation &&
                  r.params.glassNavigation == params.glassNavigation &&
                  r.params.navigationOpacity ==
                      params.navigationOpacity &&
                  r.params.navigationStyle == params.navigationStyle &&
                  r.params.palette.accent == params.palette.accent &&
                  r.params.palette.background ==
                      params.palette.background &&
                  r.params.palette.gradient == params.palette.gradient &&
                  r.params.palette.surface == params.palette.surface;
              if (!sameParams) continue;
              if (parsed.sourceText == null ||
                  parsed.sourceText!.isEmpty) {
                duplicate = true;
                break;
              }
              if (r.structureSourceId.isEmpty) continue;
              try {
                if (await loadThemeText(r.structureSourceId) ==
                    parsed.sourceText) {
                  duplicate = true;
                  break;
                }
              } catch (_) {
                // A missing stored source cannot be the duplicate.
              }
            }
            if (duplicate) {
              existed.add(params.name);
            } else {
              // Recreate the imported font first (content-addressed
              // family, so it lands on the same id), then the
              // materialized source for template structures.
              if (parsed.fontData != null) {
                final Map<dynamic, dynamic>? stored =
                    await _channel.invokeMethod<Map<dynamic, dynamic>>(
                  'importThemeFontData',
                  <String, Object?>{
                    'data': parsed.fontData,
                    'name': params.fontName,
                  },
                );
                final String family = '${stored?['family'] ?? ''}';
                if (family.isNotEmpty) params.titleFont = family;
              }
              String sourceId = '';
              if (params.structureId.isNotEmpty &&
                  params.structureId != 'custom' &&
                  parsed.sourceText != null &&
                  parsed.sourceText!.isNotEmpty) {
                final HomeThemeEntry? source =
                    await importUserThemeText(parsed.sourceText!);
                if (source == null) {
                  throw const FormatException('bad theme source');
                }
                sourceId = source.id;
              }
              await saveMergedTheme(
                  id: null, params: params, structureSourceId: sourceId);
              imported.add(params.name);
            }
            continue;
          }
          final ImportedGlobalTheme saved;
          if (parsed.version == 2) {
            saved = await importGlobalThemeV2(
              name: parsed.name,
              seedColor: parsed.seedColor!,
              light: parsed.light!,
              dark: parsed.dark!,
            );
          } else {
            saved = await importGlobalTheme(
              name: parsed.name,
              accent: parsed.accent!,
              background: parsed.background!,
              gradient: parsed.gradient!,
              surface: parsed.surface!,
            );
          }
          if (saved.existed) {
            existedGlobal.add(saved.name);
          } else {
            importedGlobal.add(saved.name);
          }
        } on PlatformException catch (e) {
          failures.add('${zipEntry.name}：${e.message ?? '不是有效的全局主题文件'}');
        } on FormatException catch (e) {
          failures.add(e.message.startsWith('源码')
              ? '${zipEntry.name}：${e.message}'
              : '${zipEntry.name}：不是有效的全局主题文件');
        } catch (_) {
          failures.add('${zipEntry.name}：导入失败');
        }
        continue;
      }
      try {
        final ThemeSourceError? sourceError =
            validateThemeSource(zipEntry.text!);
        if (sourceError != null) {
          failures.add(
              '${zipEntry.name}：源码第 ${sourceError.line} 行有误：${sourceError.message}');
          continue;
        }
        final HomeThemeEntry? entry =
            await importUserThemeText(zipEntry.text!);
        if (entry == null) {
          failures.add('${zipEntry.name}：导入失败');
        } else if (before.contains(entry.id)) {
          existed.add(entry.name);
        } else {
          imported.add(entry.name);
        }
      } on PlatformException catch (e) {
        failures.add('${zipEntry.name}：${e.message ?? '不是有效的主题源码'}');
      } catch (_) {
        failures.add('${zipEntry.name}：导入失败');
      }
    }
    _setFilter(2);
    final int totalImported = imported.length + importedGlobal.length;
    final int totalExisted = existed.length + existedGlobal.length;
    final String globalNote =
        importedGlobal.isEmpty ? '' : '（其中全局 ${importedGlobal.length} 个）';
    if (failures.isEmpty) {
      _toast(totalExisted == 0
          ? '已导入 $totalImported 个主题$globalNote'
          : '已导入 $totalImported 个主题$globalNote，$totalExisted 个已存在');
    } else {
      await _showBatchResult(
        '批量导入结果',
        '已导入 $totalImported 个$globalNote'
            '${totalExisted == 0 ? '' : '，$totalExisted 个已存在'}，'
            '${failures.length} 个失败：',
        failures,
      );
    }
  }

  /// Parses one global-theme JSON file ({type: 'moao-global-theme',
  /// version: 1, name, accent, background, gradient, surface,
  /// description?} or version: 2, name, seedColor, light, dark}).
  /// Throws [FormatException] on anything else.
  _ParsedGlobalTheme _parseGlobalThemeJson(String text) {
    final Object? decoded = jsonDecode(text);
    if (decoded is! Map<String, dynamic>) {
      throw const FormatException('not a global theme file');
    }
    if (decoded['type'] != 'moao-global-theme') {
      throw const FormatException('not a global theme file');
    }
    final Object? version = decoded['version'];
    if (version == 2) return _parseGlobalThemeJsonV2(decoded);
    if (version != null && version != 1) {
      throw const FormatException('unsupported global theme version');
    }
    final Map<String, String> v1 = <String, String>{};
    for (final String key in <String>[
      'name',
      'accent',
      'background',
      'gradient',
      'surface',
    ]) {
      final Object? value = decoded[key];
      if (value is! String || value.trim().isEmpty) {
        throw const FormatException('missing field');
      }
      v1[key] = value.trim();
    }
    final RegExp hex = RegExp(r'^#?[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$');
    for (final String key in <String>[
      'accent',
      'background',
      'gradient',
      'surface',
    ]) {
      if (!hex.hasMatch(v1[key]!)) {
        throw const FormatException('bad colour');
      }
    }
    return _ParsedGlobalTheme(
      version: 1,
      name: v1['name']!,
      accent: v1['accent'],
      background: v1['background'],
      gradient: v1['gradient'],
      surface: v1['surface'],
      mergedParams: _mergedParamsFromJson(decoded, v1),
      sourceText: decoded['sourceText'] is String
          ? decoded['sourceText'] as String
          : null,
      fontData: decoded['fontData'] is String
          ? decoded['fontData'] as String
          : null,
    );
  }

  /// The merged-record parameters a v1 file carries when it has a
  /// "structure" key — the export shape of a default-structure
  /// theme. Only '' (the built-in home) is supported in JSON; a
  /// structure template travels as its .lzt source instead.
  /// Returns null for a plain palette file. Throws
  /// [FormatException] on an unsupported structure value.
  MergedThemeParams? _mergedParamsFromJson(
      Map<String, dynamic> decoded, Map<String, String> v1) {
    if (!decoded.containsKey('structure')) return null;
    final Object? structure = decoded['structure'];
    if (structure is! String) {
      throw const FormatException('unsupported structure in json theme');
    }
    String text(String key, String fallback) {
      final Object? value = decoded[key];
      return value is String && value.isNotEmpty ? value : fallback;
    }

    double number(String key, double fallback, double min, double max) {
      final Object? value = decoded[key];
      return value is num
          ? value.toDouble().clamp(min, max).toDouble()
          : fallback;
    }

    final String layout = text('layout', 'posters');
    final String titleFont = text('titleFont', 'sans');
    final String? navigationStyle = text('navigationStyle', '');
    return MergedThemeParams(
      name: v1['name']!,
      description: text('description', ''),
      structureId: structure,
      palette: MergedPalette(
        accent: v1['accent']!,
        background: v1['background']!,
        gradient: v1['gradient']!,
        surface: v1['surface']!,
      ),
      titleFont: const <String>['sans', 'serif', 'wenkai', 'mono']
                  .contains(titleFont) ||
              titleFont.startsWith('userfont-')
          ? titleFont
          : 'sans',
      layout: const <String>['posters', 'landscape', 'compact']
              .contains(layout)
          ? layout
          : 'posters',
      hero: decoded['hero'] != false,
      heroHeight: number('heroHeight', 220, 100, 400),
      gridColumns: number('gridColumns', 3, 2, 4).round(),
      cardRadius: number('cardRadius', 16, 0, 40),
      floatingNavigation: decoded['floatingNavigation'] != false,
      glassNavigation: decoded['glassNavigation'] == true,
      navigationOpacity: number('navigationOpacity', 0.28, 0, 1),
      navigationStyle:
          BottomNavStyle.fromId(navigationStyle)?.id,
      customJson: decoded['custom'] is Map
          ? jsonEncode(decoded['custom'])
          : '',
      dualJson:
          decoded['dual'] is Map ? jsonEncode(decoded['dual']) : '',
      fineJson:
          decoded['fine'] is Map ? jsonEncode(decoded['fine']) : '',
      fontName: text('fontName', ''),
    );
  }

  _ParsedGlobalTheme _parseGlobalThemeJsonV2(Map<String, dynamic> decoded) {
    final Object? name = decoded['name'];
    if (name is! String || name.trim().isEmpty) {
      throw const FormatException('missing field');
    }
    final Object? seedColor = decoded['seedColor'];
    if (seedColor is! String ||
        !RegExp(r'^#?[0-9A-Fa-f]{6}$').hasMatch(seedColor.trim())) {
      throw const FormatException('bad colour');
    }
    return _ParsedGlobalTheme(
      version: 2,
      name: name.trim(),
      seedColor: seedColor.trim(),
      light: _parseGlobalThemeSlotSet(decoded['light']),
      dark: _parseGlobalThemeSlotSet(decoded['dark']),
    );
  }

  /// One v2 mode's slots: all 16 colours required as #RRGGBB; an
  /// opacity slot is optional and, when present, must be a number inside
  /// the host validator's range. Absent opacities are left out (unset).
  Map<String, Object> _parseGlobalThemeSlotSet(Object? raw) {
    if (raw is! Map<String, dynamic>) {
      throw const FormatException('missing slot set');
    }
    final Map<String, Object> out = <String, Object>{};
    final RegExp hex = RegExp(r'^#?[0-9A-Fa-f]{6}$');
    for (final String slot in _globalThemeV2ColorSlots) {
      final Object? value = raw[slot];
      if (value is! String || !hex.hasMatch(value.trim())) {
        throw const FormatException('bad colour');
      }
      out[slot] = value.trim();
    }
    for (final MapEntry<String, List<double>> range
        in _globalThemeV2OpacityRanges.entries) {
      final Object? value = raw[range.key];
      if (value == null) continue;
      if (value is! num || value < range.value[0] || value > range.value[1]) {
        throw const FormatException('bad opacity');
      }
      out[range.key] = value.toDouble();
    }
    return out;
  }

  /// The stored 自定义结构 definition as a JSON object for export;
  /// a malformed stored value exports as absent (defaults import).
  Object? _decodeCustomJson(String customJson) {
    try {
      final Object? decoded = jsonDecode(customJson);
      return decoded is Map<String, dynamic> ? decoded : null;
    } catch (_) {
      return null;
    }
  }

  Future<void> _exportBatch() async {
    final List<MergedThemeEntry> mine = <MergedThemeEntry>[
      ...mergedRecordEntries(mergedUserThemes.value),
      ...mergedUserSourceEntries(
          mergedUserThemes.value, userThemes.value),
    ];
    if (mine.isEmpty) {
      _toast('还没有自己的主题可导出');
      return;
    }
    final List<Map<String, String>> files = <Map<String, String>>[];
    final List<String> failures = <String>[];
    final Set<String> usedNames = <String>{};
    final Set<String> exportedFonts = <String>{};
    for (final MergedThemeEntry entry in mine) {
      final MergedThemeRecord? record = entry.record;
      final HomeThemeEntry? homeEntry = entry.homeEntry;
      if (record != null) {
        // Every editor record exports as one JSON carrying the
        // whole theme: structure ('' default / 'custom' / template
        // id), four colours, dual palettes, component + fine-tune
        // parameters, the custom definition, the materialized
        // source text for template structures and the imported
        // font's bytes — importing recreates the same record.
        final MergedThemeParams p = record.params;
        try {
          String? sourceText;
          if (record.structureSourceId.isNotEmpty) {
            sourceText = await loadThemeText(record.structureSourceId);
          }
          // A template / 代码结构 record without its source would
          // export a JSON that cannot be imported back; report it
          // instead of writing the broken entry.
          if (p.structureId.isNotEmpty &&
              p.structureId != 'custom' &&
              (sourceText == null || sourceText.isEmpty)) {
            failures.add('${entry.name}：结构源码缺失，未导出');
            continue;
          }
          String? fontData;
          if (p.titleFont.startsWith('userfont-')) {
            fontData = await _channel.invokeMethod<String>(
                'getThemeFontData', p.titleFont);
            if (fontData == null) {
              failures.add('${entry.name}：字体文件缺失，导出不含字体');
            } else if (exportedFonts.add(p.titleFont)) {
              // The font travels as its own binary zip entry: a
              // full Chinese font base64-embedded in the JSON blew
              // past the importer's per-entry size limit, so the
              // exported package could not be imported back.
              files.add(<String, String>{
                'name': 'fonts/${p.titleFont}.ttf',
                'fontData': fontData,
              });
            }
          }
          files.add(<String, String>{
            'name': _zipEntryName(entry.name, usedNames, '.json'),
            'text': jsonEncode(<String, Object?>{
              'type': 'moao-global-theme',
              'version': 1,
              'name': p.name,
              'description': p.description,
              'accent': p.palette.accent,
              'background': p.palette.background,
              'gradient': p.palette.gradient,
              'surface': p.palette.surface,
              'structure': p.structureId,
              if (sourceText != null) 'sourceText': sourceText,
              if (p.customJson.isNotEmpty)
                'custom': _decodeCustomJson(p.customJson),
              if (p.dualJson.isNotEmpty)
                'dual': _decodeCustomJson(p.dualJson),
              if (p.fineJson.isNotEmpty)
                'fine': _decodeCustomJson(p.fineJson),
              'layout': p.layout,
              'hero': p.hero,
              'heroHeight': p.heroHeight,
              'gridColumns': p.gridColumns,
              'cardRadius': p.cardRadius,
              'floatingNavigation': p.floatingNavigation,
              'glassNavigation': p.glassNavigation,
              'navigationOpacity': p.navigationOpacity,
              if (p.navigationStyle != null)
                'navigationStyle': p.navigationStyle,
              'titleFont': p.titleFont,
              if (p.fontName.isNotEmpty) 'fontName': p.fontName,
            }),
          });
        } catch (_) {
          failures.add('${entry.name}：导出失败');
        }
        continue;
      }
      final String sourceId = homeEntry?.id ?? '';
      if (sourceId.isEmpty) {
        failures.add('${entry.name}：没有可导出的源码');
        continue;
      }
      try {
        final String text = await loadThemeText(sourceId);
        files.add(<String, String>{
          'name': _zipEntryName(entry.name, usedNames),
          'text': text,
        });
      } catch (_) {
        failures.add('${entry.name}：源码读取失败');
      }
    }
    if (files.isEmpty) {
      await _showBatchResult('批量导出结果', '没有主题导出成功，失败：', failures);
      return;
    }
    try {
      final bool ok = await exportThemeZip('陌奥影视主题.zip', files);
      if (!ok) {
        _toast('已取消导出');
        return;
      }
      if (failures.isEmpty) {
        _toast('已导出 ${files.length} 个主题');
      } else {
        await _showBatchResult(
          '批量导出结果',
          '已导出 ${files.length} 个主题，${failures.length} 个失败：',
          failures,
        );
      }
    } on PlatformException catch (e) {
      _toast(e.message ?? '导出失败');
    } catch (_) {
      _toast('导出失败');
    }
  }

  Future<bool> _confirm(String title, String body) async {
    final bool? sure = await showDialog<bool>(
      context: context,
      barrierColor: glassBarrierColor(),
      builder: (BuildContext context) {
        return glassDialog(
          context: context,
          solidColor: Theme.of(context).colorScheme.surfaceContainerHigh,
          insetPadding:
              const EdgeInsets.symmetric(horizontal: 20, vertical: 24),
          child: GlassPickerShell(
            title: title,
            showClose: false,
            maxWidth: 340,
            child: Text(body,
                style: TextStyle(
                    color: Theme.of(context).colorScheme.onSurface)),
            actions: <Widget>[
              TextButton(
                onPressed: () => Navigator.of(context).pop(false),
                child: const Text('取消'),
              ),
              FilledButton(
                style: FilledButton.styleFrom(
                  side: glassFrameSide(context),
                  backgroundColor: glassButtonColor(
                    context,
                    Theme.of(context).colorScheme.primary,
                  ),
                  foregroundColor: glassButtonForeground(
                    context,
                    Theme.of(context).colorScheme.primary,
                    Theme.of(context).colorScheme.onPrimary,
                  ),
                ),
                onPressed: () => Navigator.of(context).pop(true),
                child: const Text('删除'),
              ),
            ],
          ),
        );
      },
    );
    return sure ?? false;
  }

  Future<void> _delete(MergedThemeEntry entry) async {
    if (!await _confirm('删除「${entry.name}」？', '删除后无法恢复。')) return;
    try {
      if (entry.record != null) {
        final MergedThemeRecord record = entry.record!;
        final String nowStructure = await deleteMergedThemeRecord(record.id);
        if (nowStructure != homeThemeId.value) {
          homeThemeId.value = nowStructure;
        }
        // A default-structure record owns no source file ('').
        // Content-addressed sources can be shared with another
        // record saved with identical parameters; only delete the
        // file when no remaining record references it.
        final bool sharedWithRecord = mergedUserThemes.value.any(
            (MergedThemeRecord r) =>
                r.id != record.id &&
                r.structureSourceId == record.structureSourceId);
        if (record.structureSourceId.isNotEmpty &&
            !sharedWithRecord &&
            homeThemeId.value != record.structureSourceId) {
          await deleteUserTheme(record.structureSourceId);
        }
        await loadMergedThemeId();
      } else if (entry.globalEntry != null &&
          isUserGlobalThemeId(entry.globalEntry!.id)) {
        await deleteUserGlobalTheme(entry.globalEntry!.id);
      } else if (entry.homeEntry != null) {
        await deleteUserTheme(entry.homeEntry!.id);
      }
      _toast('已删除「${entry.name}」');
    } catch (_) {
      _toast('删除失败');
    }
  }

  void _onCardMenu(MergedThemeEntry entry, String action) {
    switch (action) {
      case 'parametric':
        unawaited(_editParametric(entry));
      case 'copy':
        unawaited(_copyTheme(entry));
      case 'source':
        if (entry.homeEntry != null) unawaited(_editSource(entry.homeEntry!));
      case 'globalEdit':
        if (entry.globalEntry != null) {
          unawaited(_editGlobalPackage(entry.globalEntry!));
        }
      case 'export':
        if (entry.homeEntry != null) unawaited(_export(entry.homeEntry!));
      case 'delete':
        unawaited(_delete(entry));
    }
  }

  List<PopupMenuEntry<String>> _menuItems(MergedThemeEntry entry) {
    final List<PopupMenuEntry<String>> items = <PopupMenuEntry<String>>[];
    if (entry.record != null) {
      items.add(const PopupMenuItem<String>(
          value: 'parametric', child: Text('编辑')));
      items.add(const PopupMenuItem<String>(
          value: 'copy', child: Text('复制一份改')));
      items.add(const PopupMenuItem<String>(
          value: 'delete', child: Text('删除')));
      return items;
    }
    if (entry.isPaletteOnly) {
      if (entry.globalEntry != null && isUserGlobalThemeId(entry.globalEntry!.id)) {
        items.add(const PopupMenuItem<String>(
            value: 'globalEdit', child: Text('编辑配色')));
        items.add(const PopupMenuItem<String>(
            value: 'parametric', child: Text('以此新建主题')));
        items.add(const PopupMenuItem<String>(
            value: 'copy', child: Text('复制一份改')));
        items.add(const PopupMenuItem<String>(
            value: 'delete', child: Text('删除')));
      } else {
        items.add(const PopupMenuItem<String>(
            value: 'parametric', child: Text('以此新建主题')));
        items.add(const PopupMenuItem<String>(
            value: 'copy', child: Text('复制一份改')));
        items.add(const PopupMenuItem<String>(
            value: 'globalEdit', child: Text('以此为模板新建（配色）')));
      }
      return items;
    }
    // Structure cards.
    items.add(PopupMenuItem<String>(
      value: 'parametric',
      child: Text(entry.isUser ? '编辑' : '编辑副本'),
    ));
    items.add(const PopupMenuItem<String>(
        value: 'copy', child: Text('复制一份改')));
    if (entry.homeEntry != null && entry.homeEntry!.id.isNotEmpty) {
      items.add(PopupMenuItem<String>(
        value: 'source',
        child: Text(isUserThemeId(entry.homeEntry!.id) ? '源码编辑' : '源码编辑（副本）'),
      ));
      if (entry.homeEntry!.id.isNotEmpty)
        items.add(const PopupMenuItem<String>(
            value: 'export', child: Text('导出')));
      if (isUserThemeId(entry.homeEntry!.id)) {
        items.add(const PopupMenuItem<String>(
            value: 'delete', child: Text('删除')));
      }
    }
    return items;
  }

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    // System back takes the same path as the app-bar arrow
    // (_onBack -> closeScreen -> the host pops its route history
    // back to /settings). Every other top-level page carries this
    // PopScope; this page shipped without one, so a system back
    // press fell through the root Navigator to the system and
    // closed the task to the desktop.
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (bool didPop, Object? result) {
        if (didPop) return;
        unawaited(_onBack());
      },
      child: Scaffold(
      appBar: AppBar(
        backgroundColor: Colors.transparent,
        flexibleSpace: const GlassSurface(
          keepBlurWhileScrolling: true,
          child: SizedBox.expand(),
        ),
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          onPressed: _onBack,
        ),
        title: const Text('主题界面'),
        actions: <Widget>[
          PopupMenuButton<String>(
            icon: const Icon(Icons.file_upload_outlined),
            tooltip: '导入 / 导出',
            onSelected: (String value) {
              if (value == 'file') unawaited(_importFile());
              if (value == 'paste') unawaited(_importPaste());
              if (value == 'batchImport') unawaited(_importBatch());
              if (value == 'batchExport') unawaited(_exportBatch());
            },
            itemBuilder: (BuildContext context) => <PopupMenuEntry<String>>[
              const PopupMenuItem<String>(
                value: 'file',
                child: Text('本地 .lzt / .txt 文件'),
              ),
              const PopupMenuItem<String>(
                value: 'paste',
                child: Text('粘贴主题源码'),
              ),
              const PopupMenuItem<String>(
                value: 'batchImport',
                child: Text('批量导入（.zip）'),
              ),
              const PopupMenuItem<String>(
                value: 'batchExport',
                child: Text('批量导出（.zip）'),
              ),
            ],
          ),
        ],
      ),
      body: ValueListenableBuilder<String>(
        valueListenable: mergedThemeId,
        builder: (BuildContext context, String activeMergedId, Widget? _) {
          return ValueListenableBuilder<List<MergedThemeRecord>>(
            valueListenable: mergedUserThemes,
            builder: (BuildContext context,
                List<MergedThemeRecord> records, Widget? _) {
              return ValueListenableBuilder<List<HomeThemeEntry>>(
                valueListenable: userThemes,
                builder: (BuildContext context,
                    List<HomeThemeEntry> sources, Widget? _) {
                  return ValueListenableBuilder<List<GlobalThemeEntry>>(
                    valueListenable: userGlobalThemes,
                    builder: (BuildContext context,
                        List<GlobalThemeEntry> userGlobals, Widget? _) {
                      return _body(
                        context,
                        scheme,
                        activeMergedId,
                        records,
                        sources,
                        userGlobals,
                      );
                    },
                  );
                },
              );
            },
          );
        },
      ),
      ),
    );
  }

  Widget _body(
    BuildContext context,
    ColorScheme scheme,
    String activeMergedId,
    List<MergedThemeRecord> records,
    List<HomeThemeEntry> sources,
    List<GlobalThemeEntry> userGlobals,
  ) {
    final List<MergedThemeEntry> catalog = mergedCatalog();
    final List<MergedThemeEntry> structures = <MergedThemeEntry>[
      for (final MergedThemeEntry e in catalog) if (!e.isPaletteOnly) e,
    ];
    final List<MergedThemeEntry> palettesOnly = <MergedThemeEntry>[
      for (final MergedThemeEntry e in catalog) if (e.isPaletteOnly) e,
      ...mergedUserGlobalEntries(userGlobals),
    ];
    final List<MergedThemeEntry> mine = <MergedThemeEntry>[
      ...mergedRecordEntries(records),
      ...mergedUserSourceEntries(records, sources),
      ...mergedUserGlobalEntries(userGlobals),
    ];
    final List<MergedThemeEntry> shown = switch (_filter) {
      1 => structures,
      2 => mine,
      3 => palettesOnly,
      _ => <MergedThemeEntry>[
          ...mergedRecordEntries(records),
          ...mergedUserSourceEntries(records, sources),
          ...catalog,
          ...mergedUserGlobalEntries(userGlobals),
        ],
    };
    MergedThemeEntry? active;
    for (final MergedThemeEntry e in <MergedThemeEntry>[
      ...mine,
      ...catalog,
      ...mergedUserGlobalEntries(userGlobals),
    ]) {
      if (e.id == activeMergedId) active = e;
    }
    // First index only: the same id must never key two cards.
    final int activeIndex =
        shown.indexWhere((MergedThemeEntry e) => e.id == activeMergedId);
    if (_locateActivePending || _resetTopPending) {
      final bool locate = _locateActivePending;
      _locateActivePending = false;
      _resetTopPending = false;
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (!mounted) return;
        final BuildContext? cardContext = _activeCardKey.currentContext;
        if (locate && cardContext != null) {
          unawaited(Scrollable.ensureVisible(
            cardContext,
            duration: const Duration(milliseconds: 280),
            curve: Curves.easeOut,
            alignmentPolicy: ScrollPositionAlignmentPolicy.keepVisibleAtEnd,
          ));
        } else if (_scrollController.hasClients) {
          _scrollController.jumpTo(0);
        }
      });
    }
    return ListView(
      controller: _scrollController,
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 32),
      children: <Widget>[
        _LiveThemeCard(
          busy: _liveBusy,
          onToggle: (bool on) => unawaited(_toggleLive(on)),
        ),
        const SizedBox(height: 12),
        _RandomThemeButton(
          busy: _randomizing,
          onPressed: () => unawaited(_random()),
        ),
        const SizedBox(height: 16),
        Text(
          '当前主题',
          style: TextStyle(fontSize: 13, color: scheme.onSurfaceVariant),
        ),
        const SizedBox(height: 8),
        if (active != null)
          _MergedCard(entry: active, active: true, onTap: null)
        else
          _CurrentSummaryCard(scheme: scheme),
        // 底部导航栏入口 (moved here from the B5 personal page,
        // 2026-12-13): value follows the live effective style;
        // tapping pushes the style page above this one (plain
        // route, like the editors), back pops straight here.
        SettingsGroup(
          children: <Widget>[
        ValueListenableBuilder<BottomNavStyle>(
          valueListenable: bottomNavStyleController.effective,
          builder:
              (BuildContext context, BottomNavStyle style, Widget? _) =>
                  SettingsRow(
            icon: Icons.navigation_outlined,
            iconBackground: Colors.purple,
            title: '底部导航栏',
            value: style.displayName,
            showChevron: true,
            onTap: () => Navigator.of(context).push(
              MaterialPageRoute<void>(
                builder: (BuildContext routeContext) => BottomNavStylePage(
                  onBack: () => Navigator.of(routeContext).pop(),
                ),
              ),
            ),
          ),
        ),
        ValueListenableBuilder<List<ThemeConditionRule>>(
          valueListenable: themeRules,
          builder: (BuildContext context,
                  List<ThemeConditionRule> rules, Widget? _) =>
              SettingsRow(
            icon: Icons.rule_outlined,
            iconBackground: Colors.teal,
            title: '条件生效规则',
            value: rules.isEmpty ? '无' : '${rules.length} 条',
            showChevron: true,
            onTap: () => Navigator.of(context).push(
              MaterialPageRoute<void>(
                builder: (_) => const ThemeConditionRulesPage(),
              ),
            ),
          ),
        ),
        // 界面风格入口 (moved here from the B5 personal page,
        // 2026-12-14, next to 底部导航栏): value follows the
        // live style; tapping pushes the picker above this
        // page, back pops straight here.
        ValueListenableBuilder<UiStyle>(
          valueListenable: uiStyle,
          builder:
              (BuildContext context, UiStyle style, Widget? _) =>
                  SettingsRow(
            icon: Icons.style_outlined,
            iconBackground: Colors.purple,
            title: '界面风格',
            value: style.displayName,
            showChevron: true,
            onTap: () => Navigator.of(context).push(
              MaterialPageRoute<void>(
                builder: (_) => const UiStylePage(),
              ),
            ),
          ),
        ),
          ],
        ),
        const SizedBox(height: 16),
        _CreateThemeButton(onPressed: () => unawaited(_create())),
        const SizedBox(height: 16),
        Wrap(
          spacing: 8,
          runSpacing: 8,
          children: <Widget>[
            _FilterChip(
              label: '全部 ${mine.length + catalog.length}',
              selected: _filter == 0,
              onTap: () => _setFilter(0, locateActive: true),
            ),
            _FilterChip(
              label: '内置 ${structures.length}',
              selected: _filter == 1,
              onTap: () => _setFilter(1, locateActive: true),
            ),
            _FilterChip(
              label: '我的 ${mine.length}',
              selected: _filter == 2,
              onTap: () => _setFilter(2, locateActive: true),
            ),
            _FilterChip(
              label: '仅配色 ${palettesOnly.length}',
              selected: _filter == 3,
              onTap: () => _setFilter(3, locateActive: true),
            ),
          ],
        ),
        const SizedBox(height: 12),
        if (shown.isEmpty)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 24),
            child: Text(
              _filter == 2
                  ? '还没有自己的主题，点「新建我的主题」用参数编辑器做一套，或从右上角导入主题文件。'
                  : '这里还没有主题。',
              style: TextStyle(fontSize: 13, color: scheme.onSurfaceVariant),
            ),
          )
        else
          GridView.count(
            crossAxisCount: 2,
            crossAxisSpacing: 12,
            mainAxisSpacing: 12,
            childAspectRatio: 0.92,
            shrinkWrap: true,
            physics: const NeverScrollableScrollPhysics(),
            children: <Widget>[
              for (int i = 0; i < shown.length; i++)
                _MergedCard(
                  key: i == activeIndex ? _activeCardKey : null,
                  entry: shown[i],
                  active: shown[i].id == activeMergedId,
                  onTap: () => unawaited(_apply(shown[i])),
                  menuItems: _menuItems(shown[i]),
                  onMenu: (String action) =>
                      _onCardMenu(shown[i], action),
                ),
            ],
          ),
        const SizedBox(height: 16),
        Text(
          '点选即应用：结构与配色一起生效，返回首页直接看新样子。「仅配色」的卡只换全 App 颜色，不动首页结构。卡片菜单里可以打开参数编辑器改组件与配色，或进源码编辑（高级）。',
          style: TextStyle(fontSize: 12, color: scheme.onSurfaceVariant),
        ),
      ],
    );
  }
}

/// The pre-merge state header: no merged theme has been applied
/// yet, so the current structure and palette are reported apart
/// (they were picked independently and both still hold).
/// One parsed global-theme JSON file: v1 carries the four palette
/// colours, v2 the complete light/dark slot sets.
class _ParsedGlobalTheme {
  const _ParsedGlobalTheme({
    required this.version,
    required this.name,
    this.accent,
    this.background,
    this.gradient,
    this.surface,
    this.seedColor,
    this.light,
    this.dark,
    this.mergedParams,
    this.sourceText,
    this.fontData,
  });

  final int version;
  final String name;
  final String? accent;
  final String? background;
  final String? gradient;
  final String? surface;
  final String? seedColor;
  final Map<String, Object>? light;
  final Map<String, Object>? dark;

  /// Set when a v1 file carries "structure": "" — a
  /// default-structure theme to recreate as a merged record.
  final MergedThemeParams? mergedParams;

  /// Materialized RFW source for a template-structure record.
  final String? sourceText;

  /// Imported title font bytes, base64.
  final String? fontData;
}

/// The 16 colour slots of one v2 mode; every one is required.
const List<String> _globalThemeV2ColorSlots = <String>[
  'primary',
  'primaryContainer',
  'secondaryContainer',
  'focus',
  'playerCurrent',
  'surface',
  'surfaceContainer',
  'surfaceContainerHigh',
  'onSurface',
  'onSurfaceVariant',
  'outline',
  'error',
  'success',
  'warning',
  'itemOverlay',
  'onItemOverlay',
];

/// The 6 opacity slots of one v2 mode, with the host validator's
/// range for each; an absent one stays unset.
const Map<String, List<double>> _globalThemeV2OpacityRanges =
    <String, List<double>>{
  'scrimOpacity': <double>[0, 0.85],
  'dialogOpacity': <double>[0.70, 1],
  'overlayOpacity': <double>[0.05, 0.60],
  'playerScrimOpacity': <double>[0.20, 1],
  'liveListScrimOpacity': <double>[0.20, 1],
  'itemOverlayOpacity': <double>[0.05, 1],
};

class _CurrentSummaryCard extends StatelessWidget {
  const _CurrentSummaryCard({required this.scheme});

  final ColorScheme scheme;

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<String>(
      valueListenable: homeThemeId,
      builder: (BuildContext context, String structureId, Widget? _) {
        return ValueListenableBuilder<String>(
          valueListenable: globalThemeId,
          builder: (BuildContext context, String paletteId, Widget? _) {
            final HomeThemeEntry structure = homeThemeEntry(structureId);
            final GlobalThemeEntry? palette = globalThemeEntry(paletteId);
            return Card(
              elevation: 0,
              shape: RoundedRectangleBorder(
                borderRadius: BorderRadius.circular(16),
                side: BorderSide(color: scheme.outlineVariant),
              ),
              child: Padding(
                padding: const EdgeInsets.all(14),
                child: Text(
                  '首页结构「${structure.name}」 · 配色「${palette?.name ?? '自定义'}」'
                  '（分别沿用之前的选择，在下方点任意主题即合并应用）',
                  style: TextStyle(fontSize: 13, color: scheme.onSurface),
                ),
              ),
            );
          },
        );
      },
    );
  }
}

/// The face colour for a container-paired chip/button under
/// global glass: selected-category alpha (0.55 at translucency
/// 100%, opaque at 0%). Glass off: the plain solid colour.
Color _flooredGlassColor(Color base) {
  final UiConfig cfg = uiConfig.value;
  if (!cfg.globalGlassActive) return base;
  return base.withValues(alpha: cfg.selectedAlpha);
}

/// 新建我的主题： listens to uiConfig itself so flipping global
/// glass repaints its face even while this page stays alive
/// underneath, like CategoryPillChip does.
/// 随机主题 button at the top of the theme page: one tap rolls
/// home structure/palette/style/bar/glass/components and
/// applies immediately
/// (random_theme.dart). A real FilledButton with autofocus, so
/// TV D-pad focus lands on it and can reach it like any row.
/// 光影活主题 flagship card, pinned above 随机主题： one graphic
/// switch for the whole combination （沉浸轮播主页 + 液态玻璃
/// 底栏 + 海报活取色）. The band previews the live palette when
/// one has landed (it flows with the home poster), the flagship
/// gradient before that. Closing restores the pre-flagship look.
class _LiveThemeCard extends StatelessWidget {
  const _LiveThemeCard({required this.busy, required this.onToggle});

  final bool busy;
  final ValueChanged<bool> onToggle;

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable:
          Listenable.merge(<Listenable>[liveThemeEnabled, livePalette]),
      builder: (BuildContext context, Widget? _) {
        final bool on = liveThemeEnabled.value;
        final LivePalette? palette = livePalette.value;
        final List<Color> band = palette != null
            ? <Color>[palette.background, palette.primary, palette.secondary]
            : const <Color>[
                Color(0xFF0B0B10),
                Color(0xFF5E35B1),
                Color(0xFF00ACC1),
              ];
        return Material(
          clipBehavior: Clip.antiAlias,
          borderRadius: BorderRadius.circular(18),
          child: InkWell(
            onTap: busy ? null : () => onToggle(!on),
            child: AnimatedContainer(
              duration: const Duration(milliseconds: 700),
              curve: Curves.easeOutCubic,
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  begin: Alignment.topLeft,
                  end: Alignment.bottomRight,
                  colors: band,
                ),
              ),
              padding: const EdgeInsets.fromLTRB(16, 14, 10, 14),
              child: Row(
                children: <Widget>[
                  const Icon(Icons.auto_awesome, color: Colors.white, size: 26),
                  const SizedBox(width: 12),
                  const Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: <Widget>[
                        Text(
                          '光影活主题',
                          style: TextStyle(
                            color: Colors.white,
                            fontSize: 17,
                            fontWeight: FontWeight.w700,
                          ),
                        ),
                        SizedBox(height: 3),
                        Text(
                          '旗舰组合 · 沉浸轮播主页 + 液态玻璃底栏，界面颜色随海报实时呼吸，关闭恢复原样',
                          style: TextStyle(
                            color: Color(0xD9FFFFFF),
                            fontSize: 12,
                            height: 1.35,
                          ),
                        ),
                      ],
                    ),
                  ),
                  Switch(
                    value: on,
                    onChanged: busy ? null : onToggle,
                  ),
                ],
              ),
            ),
          ),
        );
      },
    );
  }
}

class _RandomThemeButton extends StatelessWidget {
  const _RandomThemeButton({required this.busy, required this.onPressed});

  final bool busy;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: uiConfig,
      builder: (BuildContext context, Widget? _) {
        final ColorScheme scheme = Theme.of(context).colorScheme;
        return FilledButton(
          autofocus: true,
          style: FilledButton.styleFrom(
            side: glassFrameSide(context),
            backgroundColor: glassButtonColor(context, scheme.primary),
            foregroundColor:
                glassButtonForeground(context, scheme.primary, scheme.onPrimary),
            padding: const EdgeInsets.symmetric(vertical: 14),
          ),
          onPressed: busy ? null : onPressed,
          child: Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: <Widget>[
              Icon(busy ? Icons.hourglass_top : Icons.casino_outlined,
                  size: 19),
              const SizedBox(width: 7),
              Text(busy ? '随机中…' : '随机主题'),
            ],
          ),
        );
      },
    );
  }
}

class _CreateThemeButton extends StatelessWidget {
  const _CreateThemeButton({required this.onPressed});

  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: uiConfig,
      builder: (BuildContext context, Widget? _) {
        final ColorScheme scheme = Theme.of(context).colorScheme;
        return FilledButton(
          style: FilledButton.styleFrom(
            side: glassFrameSide(context),
            backgroundColor: _flooredGlassColor(scheme.primaryContainer),
            foregroundColor: scheme.onPrimaryContainer,
            padding: const EdgeInsets.symmetric(vertical: 12),
          ),
          onPressed: onPressed,
          child: const Row(
            mainAxisAlignment: MainAxisAlignment.center,
            children: <Widget>[
              Icon(Icons.add, size: 18),
              SizedBox(width: 6),
              Text('新建我的主题'),
            ],
          ),
        );
      },
    );
  }
}

class _FilterChip extends StatelessWidget {
  const _FilterChip({
    required this.label,
    required this.selected,
    required this.onTap,
  });

  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: uiConfig,
      builder: (BuildContext context, Widget? _) {
        final ColorScheme scheme = Theme.of(context).colorScheme;
        return InkWell(
          onTap: onTap,
          borderRadius: BorderRadius.circular(20),
          child: Container(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 7),
            decoration: BoxDecoration(
              color: _flooredGlassColor(
                selected
                    ? scheme.primaryContainer
                    : scheme.surfaceContainerHighest,
              ),
              borderRadius: BorderRadius.circular(20),
              border: Border.all(
                color: selected ? scheme.primary : scheme.outlineVariant,
              ),
            ),
            child: Text(
              label,
              style: TextStyle(
                fontSize: 12.5,
                fontWeight: selected ? FontWeight.w600 : FontWeight.w400,
                color:
                    selected ? scheme.onPrimaryContainer : scheme.onSurface,
              ),
            ),
          ),
        );
      },
    );
  }
}

class _MergedCard extends StatelessWidget {
  const _MergedCard({
    super.key,
    required this.entry,
    required this.active,
    required this.onTap,
    this.menuItems,
    this.onMenu,
  });

  final MergedThemeEntry entry;
  final bool active;
  final VoidCallback? onTap;
  final List<PopupMenuEntry<String>>? menuItems;
  final void Function(String action)? onMenu;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    // The band gradient runs background -> gradient -> accent
    // (top-left to bottom-right), so the name at the bottom and
    // the menu at the top-right sit over the gradient/accent
    // end, not over the background the entry.dark flag describes.
    // Pair each label with the colour actually under it: a dark
    // background with a light accent used to get white-on-light
    // name text (and the reverse for a light background).
    final List<Color> bandColors = entry.colors.isEmpty
        ? <Color>[
            scheme.surfaceContainerHighest,
            scheme.surfaceContainerHighest,
          ]
        : entry.colors;
    Color onBand(Color color) => color.computeLuminance() > 0.18
        ? const Color(0xFF1B1B1F)
        : Colors.white;
    final Color nameBand = bandColors.length >= 3
        ? Color.lerp(bandColors[1], bandColors[2], 0.35)!
        : bandColors.last;
    final Color nameText = onBand(nameBand);
    final Color menuText = onBand(bandColors.last);
    return Card(
      clipBehavior: Clip.antiAlias,
      elevation: 0,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: BorderSide(
          color: active ? scheme.primary : scheme.outlineVariant,
          width: active ? 2 : 1,
        ),
      ),
      child: InkWell(
        onTap: onTap,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Container(
              height: 84,
              width: double.infinity,
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  begin: Alignment.topLeft,
                  end: Alignment.bottomRight,
                  colors: bandColors,
                ),
              ),
              padding: const EdgeInsets.all(12),
              child: Stack(
                children: <Widget>[
                  Align(
                    alignment: Alignment.bottomLeft,
                    child: Text(
                      entry.name,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(
                        color: nameText,
                        fontSize: 16,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                  ),
                  if (active)
                    Align(
                      alignment: Alignment.topLeft,
                      child: Container(
                        padding: const EdgeInsets.symmetric(
                            horizontal: 8, vertical: 3),
                        decoration: BoxDecoration(
                          color: scheme.primary,
                          borderRadius: BorderRadius.circular(9),
                        ),
                        child: Text(
                          '使用中',
                          style: TextStyle(
                            color: scheme.onPrimary,
                            fontSize: 11,
                          ),
                        ),
                      ),
                    ),
                  if (menuItems != null && menuItems!.isNotEmpty)
                    Align(
                      alignment: Alignment.topRight,
                      child: PopupMenuButton<String>(
                        icon: Icon(Icons.more_vert, color: menuText, size: 20),
                        padding: EdgeInsets.zero,
                        onSelected: onMenu,
                        itemBuilder: (BuildContext context) => menuItems!,
                      ),
                    ),
                ],
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(12, 10, 12, 4),
              child: Text(
                entry.tag,
                style: TextStyle(
                  fontSize: 12,
                  fontWeight: FontWeight.w600,
                  color: scheme.primary,
                ),
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(12, 0, 12, 12),
              child: Text(
                entry.description,
                maxLines: 3,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(
                  fontSize: 12,
                  height: 1.35,
                  color: scheme.onSurfaceVariant,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
