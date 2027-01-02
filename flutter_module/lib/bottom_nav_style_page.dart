import 'dart:convert';
import 'dart:ui' show ImageFilter;
import 'dart:math' as math;

import 'package:flutter/services.dart'
    show MethodChannel, PlatformException;

import 'package:material_ui/material_ui.dart';

import 'bottom_nav_draw.dart';
import 'bottom_nav_scene.dart';
import 'bottom_nav_style.dart';
import 'home_theme.dart';
import 'merged_theme.dart';
import 'pigeon/b11_home_messages.g.dart';
import 'ui_glass.dart';
import 'ui_style.dart';

/// 底部导航栏 settings page: the presets of the reference
/// screenshot (快速套用 grid, one card per preset with a small
/// preview + name + one-line description), the
/// 「整套外观一步切换；导航项目、配色和我的预设不受影响。」 footnote,
/// and the current-style summary row (preset · light/dark · item
/// count + 展开).
///
/// Opened from the 底部导航栏 row in the theme library
/// (theme_library_page.dart, pushed as a plain route); it also
/// remains a member of the `/settings` family
/// (b3_settings_a_page.dart, route `/bottomnav`) for direct
/// entry. Tapping a card calls
/// [BottomNavStyleController.pickManual]: the shell bar switches
/// immediately, no restart or re-entry, and the pick persists
/// until a theme that declares its own style is applied (see the
/// priority rule in bottom_nav_style.dart).
///
/// The page is pure Dart: the fork has no native counterpart for
/// these presets (upstream has no such system — see the report),
/// so its strings are hard-coded here, not read from a host
/// snapshot. The previews draw the fork's actual nav items
/// (首页/直播/短剧/追更/实验室/设置); the reference screenshot's
/// four icons (首页/电视/日历/设置) are only a示意.
///
/// There is deliberately no 「首页推送入口」 section: the screenshot
/// shows its header but no mechanism behind it, and no push
/// mechanism is invented here — only the summary row.
class BottomNavStylePage extends StatefulWidget {
  const BottomNavStylePage({super.key, required this.onBack});

  final VoidCallback onBack;

  @override
  State<BottomNavStylePage> createState() => _BottomNavStylePageState();
}

class _BottomNavStylePageState extends State<BottomNavStylePage> {
  final B11HostApi _api = B11HostApi();
  static const MethodChannel _channel =
      MethodChannel('com.github.maoyingshi.osc.tv/ui_config');

  /// The shell snapshot, best-effort: only used for the summary
  /// row's item count and the expanded item list. A failed load
  /// hides the count instead of blocking the page.
  B11HomeScreen? _screen;

  bool _expanded = false;

  /// Folded imported-preset groups the user has opened (by
  /// category name). Empty on entry: only the 4 builtin
  /// presets show; imported presets sit in their category
  /// group, folded, until the group name is tapped.
  final Set<String> _expandedGroups = <String>{};

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final B11HomeScreen screen = await _api.getHomeShell();
      if (mounted) setState(() => _screen = screen);
    } catch (_) {
      // Summary row falls back to style + light/dark only.
    }
  }

  void _toast(String msg) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(msg)));
  }

  Future<void> _showError(String title, String msg) async {
    if (!mounted) return;
    await showDialog<void>(
      context: context,
      builder: (BuildContext context) => AlertDialog(
        title: Text(title),
        content: Text(msg),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.of(context).pop(),
            child: const Text('知道了'),
          ),
        ],
      ),
    );
  }

  /// 系统文件选择导入： one JSON file (the 37-preset file, a
  /// single preset, or an export). Same id overwrites;
  /// builtin ids are refused and reported.
  Future<void> _import() async {
    final String? text;
    try {
      text = await _channel
          .invokeMethod<String>('importBottomNavPresetFile');
    } on PlatformException catch (e) {
      await _showError('导入失败', e.message ?? '预设文件读取失败');
      return;
    } catch (_) {
      await _showError('导入失败', '无法打开系统文件选择');
      return;
    }
    if (text == null) return; // cancelled
    try {
      final List<BottomNavPresetDef> defs =
          parseBottomNavPresetFile(text);
      // Same-id overwrite is never silent when it would
      // replace a definition the user may have edited: list
      // the conflicts and offer a backup export first.
      // Re-importing identical definitions needs no prompt.
      final List<BottomNavPresetDef> conflicts =
          <BottomNavPresetDef>[
        for (final BottomNavPresetDef d in defs)
          if (!d.isBuiltin &&
              bottomNavStyleController.defById(d.id) != null &&
              jsonEncode(bottomNavStyleController
                      .defById(d.id)!
                      .toJson()) !=
                  jsonEncode(d.toJson()))
            d,
      ];
      if (conflicts.isNotEmpty) {
        if (!mounted) return;
        final String names = conflicts
            .take(8)
            .map((BottomNavPresetDef d) =>
                '「${bottomNavStyleController.defById(d.id)!.name}」')
            .join('、');
        final String? choice = await showDialog<String>(
          context: context,
          builder: (BuildContext context) => AlertDialog(
            title: const Text('覆盖已有预设？'),
            content: Text('导入文件里有 ${conflicts.length} 个预设'
                '与已导入的同 id 但内容不同：$names'
                '${conflicts.length > 8 ? ' 等' : ''}。'
                '覆盖后你改过的定义会被文件里的版本替换。'),
            actions: <Widget>[
              TextButton(
                onPressed: () =>
                    Navigator.of(context).pop('cancel'),
                child: const Text('取消导入'),
              ),
              TextButton(
                onPressed: () =>
                    Navigator.of(context).pop('backup'),
                child: const Text('先导出备份再覆盖'),
              ),
              TextButton(
                onPressed: () =>
                    Navigator.of(context).pop('overwrite'),
                child: const Text('直接覆盖'),
              ),
            ],
          ),
        );
        if (choice == null || choice == 'cancel') return;
        if (choice == 'backup') {
          final bool ok = await exportThemeText(
              '陌奥影视底栏预设备份.json',
              encodeBottomNavPresetFile(
                  bottomNavStyleController.importedPresets.value));
          if (!ok) {
            _toast('已取消导出，导入也已取消');
            return;
          }
        }
      }
      final String? pendingBefore =
          bottomNavStyleController.pendingImportId.value;
      final (int, int, List<String>) r =
          await bottomNavStyleController.importPresets(defs);
      final StringBuffer msg = StringBuffer(
          '导入完成：新增 ${r.$1} 个，覆盖同 id ${r.$2} 个');
      if (r.$3.isNotEmpty) {
        msg.write('；本体预设 ${r.$3.join('、')} 不可覆盖，已跳过'
            '（改 id 后可作为副本导入）');
      }
      // Only claim a restore when the pick/declaration that
      // was waiting for its definition is the one now in
      // effect — importing the manual pick's definition while
      // a declaring theme overrides it restores nothing yet.
      if (pendingBefore != null &&
          defs.any(
              (BottomNavPresetDef d) => d.id == pendingBefore) &&
          bottomNavStyleController.effectiveDef.value.id ==
              pendingBefore) {
        msg.write('；已恢复之前选的底栏');
      }
      final List<String> geometryNotes = <String>[
        for (final BottomNavPresetDef d in defs)
          if (d.kind == 'custom' && d.draw != null)
            ...bottomNavDrawGeometryNotes(d.draw!, d.params),
      ];
      if (geometryNotes.isNotEmpty) {
        msg.write('；${geometryNotes.length} 处饰件尺寸超界已夹取'
            '（${geometryNotes.first}）');
      }
      final int badDraw = defs.where((BottomNavPresetDef d) => d.drawIgnoredBad).length;
      if (badDraw > 0) {
        msg.write('；$badDraw 个预设的 draw 已损坏，已忽略并按'
            '专用画法渲染（预设保留、不回落经典磨砂）');
      }
      final int legacyDraw = defs
          .where((BottomNavPresetDef d) =>
              d.kind != 'custom' && d.draw != null)
          .length;
      if (legacyDraw > 0) {
        msg.write('；$legacyDraw 个已知形态的 draw 绘图指令会被'
            '忽略，按 kind 专用画法渲染（改细参数/spec 才生效）');
      }
      _toast(msg.toString());
    } on FormatException catch (e) {
      await _showError('导入失败', e.message);
    }
  }

  Future<void> _export(List<BottomNavPresetDef> defs, String name) async {
    if (defs.isEmpty) {
      _toast('还没有已导入的预设可导出');
      return;
    }
    try {
      final bool ok =
          await exportThemeText(name, encodeBottomNavPresetFile(defs));
      _toast(!ok
          ? '已取消导出'
          : defs.any((BottomNavPresetDef d) => d.isBuiltin)
              ? '已导出 $name（本体预设导入时会被拒绝，'
                  '改 id 后可作副本导入）'
              : '已导出 $name');
    } catch (_) {
      await _showError('导出失败', '无法打开系统保存对话框');
    }
  }

  String _unusedId(String base) {
    String id = base;
    int n = 2;
    while (bottomNavStyleController.defById(id) != null) {
      id = '$base-${n++}';
    }
    return id;
  }

  Future<void> _openEditor(BottomNavPresetDef def,
      {bool selectOnSave = false}) async {
    await Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (BuildContext context) => _PresetCodeEditorPage(
          initial: def,
          selectOnSave: selectOnSave,
        ),
      ),
    );
  }

  Future<void> _delete(BottomNavPresetDef def) async {
    final bool? ok = await showDialog<bool>(
      context: context,
      builder: (BuildContext context) => AlertDialog(
        title: Text('删除「${def.name}」？'),
        content: const Text('删除后底栏若正用它会回落经典磨砂，'
            '重新导入同 id 预设可恢复原选择。'),
        actions: <Widget>[
          TextButton(
            onPressed: () => Navigator.of(context).pop(false),
            child: const Text('取消'),
          ),
          TextButton(
            onPressed: () => Navigator.of(context).pop(true),
            child: const Text('删除'),
          ),
        ],
      ),
    );
    if (ok == true) {
      await bottomNavStyleController.deletePreset(def.id);
      _toast('已删除「${def.name}」');
    }
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: Listenable.merge(
        <Listenable>[
          bottomNavStyleController.effective,
          bottomNavStyleController.effectiveDef,
          bottomNavStyleController.importedPresets,
          bottomNavStyleController.pendingImportId,
          bottomNavStyleController.presetLoadErrors,
          homeThemeId,
          mergedThemeId,
          mergedUserThemes,
        ],
      ),
      builder: (BuildContext context, Widget? _) {
        final BottomNavPresetDef effectiveDef =
            bottomNavStyleController.effectiveDef.value;
        final BottomNavStyle effective = effectiveDef.kindStyle;
        final HomeThemeEntry entry = homeThemeId.value.isEmpty
            ? (activeDefaultStructureEntry() ??
                homeThemeEntry(homeThemeId.value))
            : homeThemeEntry(homeThemeId.value);
        final bool dark = entry.barTint != null
            ? entry.dark
            : uiConfig.value.darkMode;
        final List<B11NavItem> items = (_screen?.navItems ?? const [])
            .where((B11NavItem item) => item.visible)
            .toList();
        // Imported presets grouped by their category, known
        // families first in their old order, then any custom
        // category in first-seen order.
        final Map<String, List<BottomNavPresetDef>> byCategory =
            <String, List<BottomNavPresetDef>>{};
        for (final BottomNavPresetDef d
            in bottomNavStyleController.importedPresets.value) {
          byCategory
              .putIfAbsent(d.category, () => <BottomNavPresetDef>[])
              .add(d);
        }
        final List<String> categories = <String>[
          for (final String c in _knownCategories)
            if (byCategory.containsKey(c)) c,
          for (final String c in byCategory.keys)
            if (!_knownCategories.contains(c)) c,
        ];
        final String? pending =
            bottomNavStyleController.pendingImportId.value;
        return Scaffold(
          appBar: AppBar(
            backgroundColor: Colors.transparent,
            flexibleSpace: const GlassSurface(
              keepBlurWhileScrolling: true,
              showRim: false,
              child: SizedBox.expand(),
            ),
            leading: IconButton(
              icon: const Icon(Icons.arrow_back),
              onPressed: widget.onBack,
            ),
            title: const Text('底部导航栏'),
          ),
          body: SingleChildScrollView(
            padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (bottomNavStyleController
                    .presetLoadErrors.value.isNotEmpty) ...[
                  GlassSurface(
                    borderRadius: BorderRadius.circular(16),
                    child: Padding(
                      padding: const EdgeInsets.all(14),
                      child: Row(
                        children: [
                          Icon(Icons.error_outline,
                              color:
                                  Theme.of(context).colorScheme.error),
                          const SizedBox(width: 10),
                          Expanded(
                            child: Text(
                              '有底栏预设定义损坏已跳过，'
                              '正用的若在其中会回落经典磨砂：'
                              '${bottomNavStyleController.presetLoadErrors.value.take(3).join('；')}',
                              style: const TextStyle(fontSize: 14),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                  const SizedBox(height: 12),
                ],
                if (pending != null) ...[
                  GlassSurface(
                    borderRadius: BorderRadius.circular(16),
                    child: Padding(
                      padding: const EdgeInsets.all(14),
                      child: Row(
                        children: [
                          Icon(Icons.info_outline,
                              color:
                                  Theme.of(context).colorScheme.primary),
                          const SizedBox(width: 10),
                          Expanded(
                            child: Text(
                              '当前底栏「${BottomNavStyle.fromId(pending)?.displayName ?? pending}」'
                              '是外置预设，尚未导入，现回落经典磨砂。'
                              '导入预设文件后会自动恢复原选择。',
                              style: const TextStyle(fontSize: 14),
                            ),
                          ),
                          TextButton(
                            onPressed: _import,
                            child: const Text('导入'),
                          ),
                        ],
                      ),
                    ),
                  ),
                  const SizedBox(height: 12),
                ],
                // 本体只内置 4 种；其余预设导入后按分类出现。
                _presetGrid(builtinPresetDefs, dark, effectiveDef),
                for (final String category in categories) ...[
                  _GroupHeader(
                    title: category,
                    count: byCategory[category]!.length,
                    expanded: _expandedGroups.contains(category),
                    current: byCategory[category]!.any(
                            (BottomNavPresetDef d) =>
                                d.id == effectiveDef.id)
                        ? effectiveDef
                        : null,
                    onTap: () => setState(() {
                      if (!_expandedGroups.remove(category)) {
                        _expandedGroups.add(category);
                      }
                    }),
                  ),
                  AnimatedSize(
                    duration: const Duration(milliseconds: 220),
                    curve: Curves.easeOut,
                    alignment: Alignment.topCenter,
                    child: _expandedGroups.contains(category)
                        ? _presetGrid(
                            byCategory[category]!, dark, effectiveDef)
                        : const SizedBox.shrink(),
                  ),
                ],
                Padding(
                  padding: const EdgeInsets.only(top: 16),
                  child: Wrap(
                    spacing: 10,
                    runSpacing: 10,
                    children: [
                      FilledButton.icon(
                        onPressed: _import,
                        icon: const Icon(Icons.file_upload_outlined),
                        label: const Text('导入预设'),
                      ),
                      OutlinedButton.icon(
                        onPressed: () => _export(
                            bottomNavStyleController
                                .importedPresets.value,
                            '陌奥影视底栏预设.json'),
                        icon: const Icon(Icons.file_download_outlined),
                        label: const Text('导出已导入'),
                      ),
                      OutlinedButton.icon(
                        onPressed: () {
                          // Through parse so the draft carries
                          // the complete default spec + params
                          // (the editor's fine-param list used
                          // to show a row of nulls here).
                          _openEditor(
                            BottomNavPresetDef.parse(
                                <String, Object?>{
                              'id': _unusedId('custom'),
                              'kind': 'classic',
                              'name': '我的预设',
                              'description':
                                  '在代码编辑器里改 kind 与 spec',
                              'category': '自定义',
                            }),
                            selectOnSave: true,
                          );
                        },
                        icon: const Icon(Icons.add),
                        label: const Text('新建预设'),
                      ),
                    ],
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.only(top: 16),
                  child: Text(
                    '本体只内置经典磨砂、液态玻璃、简洁通栏、分离按钮；'
                    '其余 49 种预设在导入文件里（bottom-nav-presets-49.json，含 12 种动态场景），导入后按分类出现在这里；旧 37 种文件照常可导入。'
                    '导出只含已导入的预设，本体 4 种不在导出文件里。'
                    '长按或点卡片右上角可看/改定义代码、复制、导出、删除。'
                    '53 种已知形态按专用画法渲染（改 spec/细参数生效，'
                    '定义里的 draw 绘图指令会被忽略，不用重新导入）；'
                    '只有 kind=custom 的全新形态才按 draw 指令兜底绘制，'
                    '新形态以后发版加专用画法。',
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.onSurfaceVariant,
                      fontSize: 14,
                    ),
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.only(top: 8),
                  child: Text(
                    '手动选择一直有效，直到应用一个自带导航样式的主题。',
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.onSurfaceVariant,
                      fontSize: 13,
                    ),
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.only(top: 16),
                  child: _SummaryRow(
                    style: effective,
                    defName: effectiveDef.name,
                    themeEntry: entry,
                    dark: dark,
                    items: items,
                    expanded: _expanded,
                    onToggle: () =>
                        setState(() => _expanded = !_expanded),
                  ),
                ),
              ],
            ),
          ),
        );
      },
    );
  }

  Widget _presetGrid(
    List<BottomNavPresetDef> defs,
    bool dark,
    BottomNavPresetDef effectiveDef,
  ) {
    return GridView.builder(
      shrinkWrap: true,
      physics: const NeverScrollableScrollPhysics(),
      gridDelegate:
          const SliverGridDelegateWithFixedCrossAxisCount(
        crossAxisCount: 2,
        crossAxisSpacing: 12,
        mainAxisSpacing: 12,
        childAspectRatio: 0.98,
      ),
      itemCount: defs.length,
      itemBuilder: (BuildContext context, int index) {
        final BottomNavPresetDef def = defs[index];
        return _PresetCard(
          def: def,
          dark: dark,
          selected: def.id == effectiveDef.id,
          onTap: () =>
              bottomNavStyleController.pickManualDef(def),
          onEdit: () => _openEditor(def),
          onCopy: () {
            final Map<String, Object?> json = def.toJson();
            json['id'] = _unusedId('${def.id}-copy');
            json['name'] = '${def.name}副本';
            if (def.isBuiltin) json['category'] = '自定义';
            _openEditor(BottomNavPresetDef.parse(json),
                selectOnSave: true);
          },
          onExport: () =>
              _export(<BottomNavPresetDef>[def], '${def.name}.json'),
          onDelete: def.isBuiltin ? null : () => _delete(def),
        );
      },
    );
  }
}

/// Imported-preset category order (the pre-externalisation
/// picker families); unknown categories follow.
const List<String> _knownCategories = <String>[
  '经典常用',
  '圆钮浮起',
  '栏面变形',
  '独立单元',
  '场景主题',
  '动态场景',
  '自定义',
];

/// A folded group's header row: group name, preset count, the
/// current preset when it lives in this group, and a chevron.
/// Tapping expands/collapses the group's grid.
class _GroupHeader extends StatelessWidget {
  const _GroupHeader({
    required this.title,
    required this.count,
    required this.expanded,
    required this.current,
    required this.onTap,
  });

  final String title;
  final int count;
  final bool expanded;

  /// The effective preset when it is inside this group.
  final BottomNavPresetDef? current;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.only(top: 20, bottom: 8),
      child: GlassSurface(
        borderRadius: BorderRadius.circular(16),
        child: Material(
          color: Colors.transparent,
          child: InkWell(
            borderRadius: BorderRadius.circular(16),
            onTap: onTap,
            child: Padding(
              padding: const EdgeInsets.symmetric(
                horizontal: 16,
                vertical: 14,
              ),
              child: Row(
                children: [
                  Text(
                    title,
                    style: TextStyle(
                      color: scheme.onSurface,
                      fontSize: 16,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                  const SizedBox(width: 8),
                  Text(
                    '$count 种',
                    style: TextStyle(
                      color: scheme.onSurfaceVariant,
                      fontSize: 13,
                    ),
                  ),
                  const Spacer(),
                  if (current != null) ...[
                    Icon(
                      Icons.check_circle,
                      size: 16,
                      color: scheme.primary,
                    ),
                    const SizedBox(width: 4),
                    Text(
                      '当前 · ${current!.name}',
                      style: TextStyle(
                        color: scheme.primary,
                        fontSize: 13,
                        fontWeight: FontWeight.w600,
                      ),
                    ),
                    const SizedBox(width: 4),
                  ],
                  AnimatedRotation(
                    turns: expanded ? 0.5 : 0,
                    duration: const Duration(milliseconds: 220),
                    child: Icon(
                      Icons.expand_more,
                      color: scheme.onSurfaceVariant,
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// One preset card: mini preview + name + one-line description.
/// The selected card carries an accent border and a check.
class _PresetCard extends StatelessWidget {
  const _PresetCard({
    required this.def,
    required this.dark,
    required this.selected,
    required this.onTap,
    required this.onEdit,
    required this.onCopy,
    required this.onExport,
    required this.onDelete,
  });

  final BottomNavPresetDef def;
  final bool dark;
  final bool selected;
  final VoidCallback onTap;
  final VoidCallback onEdit;
  final VoidCallback onCopy;
  final VoidCallback onExport;

  /// Null for builtin presets (they cannot be deleted).
  final VoidCallback? onDelete;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return GlassSurface(
      borderRadius: BorderRadius.circular(16),
      child: Material(
        color: Colors.transparent,
        borderRadius: BorderRadius.circular(16),
        child: InkWell(
          onTap: onTap,
          onLongPress: onEdit,
          borderRadius: BorderRadius.circular(16),
          child: Container(
            decoration: BoxDecoration(
              borderRadius: BorderRadius.circular(16),
              border: selected
                  ? Border.all(color: scheme.primary, width: 2)
                  : null,
            ),
            padding: const EdgeInsets.fromLTRB(12, 12, 12, 10),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                _StylePreview(def: def, dark: dark),
                const SizedBox(height: 10),
                Row(
                  children: [
                    Expanded(
                      child: Text(
                        def.name,
                        style: const TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.bold,
                        ),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                    if (selected)
                      Icon(
                        Icons.check_circle,
                        color: scheme.primary,
                        size: 18,
                      ),
                    PopupMenuButton<String>(
                      icon: const Icon(Icons.more_vert, size: 18),
                      padding: EdgeInsets.zero,
                      constraints: const BoxConstraints(
                          minWidth: 28, minHeight: 28),
                      onSelected: (String v) {
                        if (v == 'edit') onEdit();
                        if (v == 'copy') onCopy();
                        if (v == 'export') onExport();
                        if (v == 'delete') onDelete?.call();
                      },
                      itemBuilder: (BuildContext context) =>
                          <PopupMenuEntry<String>>[
                        const PopupMenuItem<String>(
                            value: 'edit', child: Text('代码编辑')),
                        const PopupMenuItem<String>(
                            value: 'copy', child: Text('复制一份')),
                        const PopupMenuItem<String>(
                            value: 'export', child: Text('导出')),
                        if (onDelete != null)
                          const PopupMenuItem<String>(
                              value: 'delete', child: Text('删除')),
                      ],
                    ),
                  ],
                ),
                const SizedBox(height: 2),
                Text(
                  def.description,
                  style: TextStyle(
                    color: scheme.onSurfaceVariant,
                    fontSize: 13,
                  ),
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// The fork's actual nav items, in bar order, for the previews.
/// (The reference screenshot shows four icons only as a示意.)
const List<String> _previewTokens = <String>[
  'vod',
  'live',
  'drama',
  'following',
  'local_source',
  'setting',
  'search',
];


/// A schematic mini bar for one preset, drawn in the preset's
/// own silhouette so the cards are distinguishable at a glance:
/// 分岛 breaks open around the disc, 分岛圆钮 keeps one intact
/// capsule with the disc inside the bar face, 波浪 has a sea-
/// wave top edge, 凹口 sinks its disc into a dip, 凸起 raises
/// it half out of the top edge, 弹线 pulls a string up to the
/// icon, 抽屉抽出 a coloured bookmark, 伸缩 widens into a
/// pill, 浮岛 floats its disc clear above a shallow dip,
/// 层叠抽出 a card over offset under-cards, 悬浮窄岛 is a
/// narrowed capsule, 贴底通栏 sits flush with a calendar page.
/// The selected cell is the middle one so shaped presets show
/// their break/dip/crest with neighbours on both sides.
/// Mini preview of one preset definition. It draws from the
/// same definition the live bar renders with — spec (bar
/// height, icon size, label mode, width factor, glass) and
/// the kind's fine params （齿距/波幅/圆角/胶囊宽高/圆钮直径…)
/// scaled into the 64dp preview box — so editing a value in
/// the code editor moves the picker card and the draft
/// preview exactly as it moves the bar. The per-kind scene
/// layout stays hand-drawn; every dimension in it is driven
/// by the definition through the helpers below.
class _StylePreview extends StatelessWidget {
  const _StylePreview({
    required this.def,
    required this.dark,
    this.selectedIndex,
    this.itemCount = 6,
  });

  final BottomNavPresetDef def;

  /// Preview scene selection/count (code editor switches
  /// 首/中/末 + 6/7格 so end shrinkage and 7-cell crowding
  /// are visible before saving; picker cards keep the
  /// middle-of-6 scene). Null = middle.
  final int? selectedIndex;
  final int itemCount;

  BottomNavStyle get style => def.kindStyle;

  /// The real bar's light/dark (theme tint or app dark mode);
  /// kept for the summary, the preview itself paints from the
  /// live scheme so it matches the page it sits on.
  final bool dark;

  @override
  Widget build(BuildContext context) {
    // Preview in the current theme + interface style: scheme
    // tokens for the bar face and icons (a dark theme previews a
    // dark bar), the real per-system tab glyphs, and a selected
    // pill/label in the paired container colours — never a
    // hardcoded light bar with washed-out icons on a dark card.
    // Listen to uiConfig too: glass switch / translucency
    // changes must repaint the preview (selected colour is
    // the reference blue while liquid glass is on, the
    // theme accent while off — like the real bar).
    return AnimatedBuilder(
      animation: Listenable.merge(<Listenable>[uiStyle, uiConfig]),
      builder: (BuildContext context, Widget? _) {
        final UiStyle ui = uiStyle.value;
        final ColorScheme scheme = Theme.of(context).colorScheme;
        final Color accent = uiConfig.value.glassEnabled
            ? (scheme.brightness == Brightness.dark
                ? const Color(0xFF409CFF)
                : const Color(0xFF0A84FF))
            : scheme.primary;
        final Color barSurface = switch (ui) {
          UiStyle.ios => scheme.surfaceContainerLowest,
          UiStyle.harmony => scheme.surfaceContainerLow,
          UiStyle.material => scheme.surfaceContainer,
          UiStyle.current => scheme.surfaceContainerHigh,
        };
        final Color iconColor = scheme.onSurfaceVariant;
        final Color rim = scheme.outlineVariant;
        const List<String> labels = <String>[
          '首页', '直播', '短剧', '追更', '实验室', '设置', '搜索',
        ];
        final int count = itemCount.clamp(4, 7);
        final int sel =
            (selectedIndex ?? (count == 7 ? 3 : 2)).clamp(0, count - 1);
        // No backing plate: the mini bar sits directly on the
        // card face. The old surfaceContainerLow rectangle read
        // as a spare pale/white block inside every preview card
        // (user 2026-12-29: 多余白色块去掉）.
        return Container(
          height: 64,
          padding: const EdgeInsets.symmetric(horizontal: 8),
          child: LayoutBuilder(
            builder: (BuildContext context, BoxConstraints constraints) {
              // A splitQuickAction definition of any kind gets
              // its quick circle beside the bar (the live bar
              // honours it on shaped kinds too); reserve its
              // slot so the scene narrows like the real bar.
              final BottomNavStyleSpec spec = def.spec;
              final BottomNavStyleSpec base = style.spec;
              final bool quickReserve = spec.splitQuickAction &&
                  style != BottomNavStyle.split &&
                  !spec.separateButtons;
              // widthFactor narrows the whole live bar (except
              // beside a split quick action, where the row
              // takes the space, and for separate buttons,
              // which have no shared face): scale the whole
              // scene by the same ratio so face, icons and
              // adornment narrow together, centred.
              final double widthRatio = spec.splitQuickAction ||
                      spec.separateButtons ||
                      base.widthFactor == 0
                  ? 1
                  : (spec.widthFactor / base.widthFactor)
                      .clamp(0.4, 1.6)
                      .toDouble();
              final double avail = constraints.maxWidth -
                  (quickReserve ? 34 : 0);
              final double w = avail * widthRatio;
              final double xOffset = (avail - w) / 2;
              final double cell = w / count;
              final double cx = (sel + 0.5) * cell;
              // Kind "custom" preview: the instruction fallback
              // draws the scene (known kinds preview through
              // their dedicated scene below, draw ignored).
              if (def.kind == 'custom' &&
                  def.draw != null &&
                  def.draw!.isProgram) {
                final BottomNavDrawColors drawColors =
                    BottomNavDrawColors(
                  surface: barSurface,
                  face: barSurface,
                  accent: accent,
                  selected: accent,
                  unselected: iconColor,
                  rim: rim,
                  glassPill: scheme.secondaryContainer,
                  dark: scheme.brightness == Brightness.dark,
                );
                return Transform.translate(
                  offset: Offset(xOffset, 0),
                  child: SizedBox(
                    width: w,
                    height: 64,
                    child: Stack(
                      clipBehavior: Clip.none,
                      children: [
                        Positioned.fill(
                          child: BottomNavDrawLayer(
                            program: def.draw!,
                            layer: 'under',
                            params: spec.params,
                            colors: drawColors,
                            selectedPos: sel.toDouble(),
                            itemCount: count,
                            lift: 18,
                            barHeight: 46,
                          ),
                        ),
                        Positioned.fill(
                          child: BottomNavDrawLayer(
                            program: def.draw!,
                            layer: 'over',
                            params: spec.params,
                            colors: drawColors,
                            selectedPos: sel.toDouble(),
                            itemCount: count,
                            lift: 18,
                            barHeight: 46,
                          ),
                        ),
                        Positioned(
                          left: 0,
                          right: 0,
                          top: 18,
                          height: 46,
                          child: Row(
                            children: [
                              for (int i = 0;
                                  i < count;
                                  i++)
                                Expanded(
                                  child: Center(
                                    child: Column(
                                      mainAxisSize: MainAxisSize.min,
                                      children: [
                                        Icon(
                                          uiStyleTabIcon(
                                              _previewTokens[i], ui,
                                              selected: i == sel),
                                          size: 13,
                                          color: i == sel
                                              ? accent
                                              : iconColor,
                                        ),
                                        Text(
                                          labels[i],
                                          maxLines: 1,
                                          style: TextStyle(
                                            fontSize: 8,
                                            height: 1.0,
                                            color: i == sel
                                                ? accent
                                                : iconColor,
                                          ),
                                        ),
                                      ],
                                    ),
                                  ),
                                ),
                            ],
                          ),
                        ),
                      ],
                    ),
                  ),
                );
              }
              // Definition-driven scales: 1.0 at the kind's
              // shipped spec/params, so untouched presets
              // preview exactly as before.
              // Clamps span the full spec ranges' ratios
              // (barHeight 40-96 over bases 52-68, iconSize
              // 14-32 over 20-22) so extreme values preview
              // at their true proportion instead of a capped
              // one; the scene may overflow the 64dp box at
              // the extremes, like the real bar grows.
              final double barScale =
                  (spec.barHeight / base.barHeight)
                      .clamp(0.58, 1.85)
                      .toDouble();
              final double iconScale =
                  (spec.iconSize / base.iconSize)
                      .clamp(0.6, 1.65)
                      .toDouble();
              double pv(String key, double fallback) =>
                  spec.param(key, fallback);
              double ratio(String key) {
                final double? d =
                    bottomNavParamDefault(style.id, key);
                if (d == null || d == 0) return 1;
                return (spec.param(key, d) / d)
                    .clamp(0.3, 2.1)
                    .toDouble();
              }

              final bool showLabels =
                  spec.labelMode != BottomNavLabelMode.none;
              final bool showUnselectedLabels =
                  spec.labelMode == BottomNavLabelMode.all;
              final double labelGapPv = pv('labelGap', 2);

              Widget glyph(int i,
                  {bool selected = false, double size = 12, Color? color}) {
                return Icon(
                  uiStyleTabIcon(_previewTokens[i], ui, selected: selected),
                  size: size * iconScale,
                  color: color ??
                      (selected ? scheme.onSecondaryContainer : iconColor),
                );
              }

              // One row of cell icons over [left, left+width];
              // [hide] leaves the selected cell empty for its
              // adornment, [selectedIndex] draws the selection
              // circle in place (capsule presets).
              Widget rowIcons({
                required double top,
                required double height,
                double left = 0,
                double? width,
                int? hide,
                int? selectedIndex,
                Color? color,
              }) {
                return Positioned(
                  left: left,
                  top: top,
                  width: width ?? w,
                  height: height,
                  child: Row(
                    children: [
                      for (int i = 0; i < count; i++)
                        Expanded(
                          child: i == hide
                              ? const SizedBox.shrink()
                              : Center(
                                  child: i == selectedIndex
                                      ? Container(
                                          width: 18 *
                                              (spec.pillHeight /
                                                      base.pillHeight)
                                                  .clamp(0.7, 1.5)
                                                  .toDouble(),
                                          height: 18 *
                                              (spec.pillHeight /
                                                      base.pillHeight)
                                                  .clamp(0.7, 1.5)
                                                  .toDouble(),
                                          decoration: BoxDecoration(
                                            color: scheme.secondaryContainer,
                                            shape: BoxShape.circle,
                                          ),
                                          child: glyph(i, selected: true),
                                        )
                                      : glyph(i, color: color),
                                ),
                        ),
                    ],
                  ),
                );
              }

              Widget face({
                double left = 0,
                required double top,
                double? width,
                required double height,
                double radius = 15,
                Color? color,
                bool topOnlyRadius = false,
              }) {
                // Bar height scales the face around its
                // centre; widthFactor scales its width around
                // its centre; cornerRadius (preview scale
                // ~0.47) replaces the scene radius unless the
                // scene asked for square corners; forceGlass
                // thins the face like the live bar.
                final double h = height * barScale;
                // widthFactor already scaled the whole scene
                // (see widthRatio); the face keeps its scene
                // width inside it.
                final double fw = (width ?? w)
                    .clamp(math.min(8.0, w), w)
                    .toDouble();
                final double fl = (left + ((width ?? w) - fw) / 2)
                    .clamp(0.0, w - fw)
                    .toDouble();
                final double r = radius == 0
                    ? (pv('cornerRadius', 0) * 0.47)
                        .clamp(0.0, h / 2)
                        .toDouble()
                    : (radius * ratio('cornerRadius'))
                        .clamp(0.0, h / 2)
                        .toDouble();
                return Positioned(
                  left: fl,
                  top: top + (height - h) / 2,
                  width: fw,
                  height: h,
                  child: Container(
                    decoration: BoxDecoration(
                      color: (color ?? barSurface).withValues(
                          alpha: spec.forceGlass == base.forceGlass
                              ? (color ?? barSurface).a
                              : spec.forceGlass
                                  ? ((color ?? barSurface).a *
                                          0.72)
                                      .clamp(0.0, 1.0)
                                      .toDouble()
                                  : 1),
                      // 简洁通栏/贴底通栏 round only their top
                      // corners on the live bar.
                      borderRadius: topOnlyRadius
                          ? BorderRadius.vertical(
                              top: Radius.circular(r))
                          : BorderRadius.circular(r),
                      border: Border.all(color: rim, width: 1),
                    ),
                  ),
                );
              }

              Widget disc({
                required double centreX,
                required double top,
                required double diameter,
              }) {
                final double d = diameter * ratio('knobDiameter');
                return Positioned(
                  left: centreX - d / 2,
                  top: top + (diameter - d) / 2,
                  width: d,
                  height: d,
                  child: Container(
                    decoration: BoxDecoration(
                      color: accent,
                      shape: BoxShape.circle,
                      // No surface-white ring around the disc
                      // (多余白色块）; the shadow separates it.
                      boxShadow: [
                        BoxShadow(
                          color: accent.withAlpha(90),
                          blurRadius: 6,
                          offset: const Offset(0, 2),
                        ),
                      ],
                    ),
                    child: Center(
                      child: glyph(sel,
                          selected: true, size: 13, color: scheme.onPrimary),
                    ),
                  ),
                );
              }

              Widget selLabel({
                required double top,
                Color? color,
                double fontSize = 7,
              }) {
                if (!showLabels) return const SizedBox.shrink();
                const double labelWidth = 44;
                return Positioned(
                  left: (cx - labelWidth / 2)
                      .clamp(0.0, math.max(0.0, w - labelWidth))
                      .toDouble(),
                  top: top + (labelGapPv - 2) * 0.5,
                  width: labelWidth,
                  child: Text(
                    labels[sel],
                    textAlign: TextAlign.center,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      fontSize: fontSize * iconScale,
                      fontWeight: FontWeight.w600,
                      color: color ?? accent,
                    ),
                  ),
                );
              }

              Widget widePill({
                required double top,
                required double width,
                required double height,
                required Color color,
                Color textColor = Colors.white,
              }) {
                final double pw2 = width * ratio('capsuleWidth');
                final double ph = height * ratio('capsuleHeight');
                return Positioned(
                  left: cx - pw2 / 2,
                  top: top + (height - ph) / 2,
                  width: pw2,
                  height: ph,
                  child: Container(
                    decoration: BoxDecoration(
                      color: color,
                      borderRadius: BorderRadius.circular(ph / 2),
                      boxShadow: [
                        BoxShadow(
                          color: Colors.black.withAlpha(45),
                          blurRadius: 6,
                          offset: const Offset(0, 2),
                        ),
                      ],
                    ),
                    child: Row(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        glyph(sel, selected: true, size: 11, color: textColor),
                        if (showLabels)
                          SizedBox(width: 1 + labelGapPv),
                        if (showLabels) SizedBox(height: labelGapPv * 0.5),
                          if (showLabels)
                          Text(
                            labels[sel],
                          style: TextStyle(
                            fontSize: 8,
                            fontWeight: FontWeight.w600,
                            color: textColor,
                          ),
                        ),
                      ],
                    ),
                  ),
                );
              }

              // Dynamic scene morphologies preview through
              // the shared scene layout/painter at preview
              // scale — same source as the live bar, so
              // params/首末/7格 preview exactly.
              if (bottomNavIsSceneShape(spec.shape) &&
                  !spec.separateButtons) {
                const double sceneLift = 18;
                const double sceneBarH = 46;
                const double sceneScale = sceneBarH / 64;
                final BottomNavSceneLayout layout =
                    bottomNavSceneLayout(
                  shape: spec.shape,
                  params: spec.params,
                  cx: cx,
                  lift: sceneLift,
                  cellWidth: cell,
                  barWidth: w,
                  scale: sceneScale,
                );
                BottomNavScenePainter scenePainter(String layer) =>
                    BottomNavScenePainter(
                      shape: spec.shape,
                      params: spec.params,
                      selectedPos: sel.toDouble(),
                      itemCount: count,
                      lift: sceneLift,
                      barHeight: sceneBarH,
                      layer: layer,
                      sel: accent,
                      face: barSurface,
                      dark: scheme.brightness == Brightness.dark,
                      glassAlpha: 1,
                      scale: sceneScale,
                    );
                final Color sceneGlyph =
                    switch (spec.shape) {
                  BottomNavShape.paperPlane => accent,
                  BottomNavShape.scroll =>
                    const Color(0xFF6B4E2E),
                  BottomNavShape.lighthouse =>
                    const Color(0xFF22252B),
                  _ => scheme.onPrimary,
                };
                final Color sceneLabel =
                    switch (spec.shape) {
                  BottomNavShape.paperPlane ||
                  BottomNavShape.vinyl ||
                  BottomNavShape.trampoline ||
                  BottomNavShape.orbit =>
                    accent,
                  BottomNavShape.scroll =>
                    const Color(0xFF6B4E2E),
                  BottomNavShape.lighthouse =>
                    const Color(0xFF22252B),
                  _ => scheme.onPrimary,
                };
                Widget centredPv(Offset centre, Widget child,
                        {double width = 52}) =>
                    Positioned(
                      left: centre.dx - width / 2,
                      top: centre.dy - 12,
                      width: width,
                      height: 24,
                      child: Center(child: child),
                    );
                return Transform.translate(
                  offset: Offset(xOffset, 0),
                  child: SizedBox(
                    width: w,
                    height: 64,
                    child: Stack(
                      clipBehavior: Clip.none,
                      children: [
                        face(
                            top: sceneLift,
                            height: sceneBarH,
                            radius: 16),
                        Positioned.fill(
                          child: CustomPaint(
                              painter: scenePainter('under')),
                        ),
                        rowIcons(
                          top: sceneLift,
                          height: sceneBarH,
                          hide: sel,
                          color: spec.shape ==
                                  BottomNavShape.piano
                              ? const Color(0xFF2A2C30)
                              : null,
                        ),
                        Positioned.fill(
                          child: CustomPaint(
                              painter: scenePainter('over')),
                        ),
                        if (layout.horizontal)
                          centredPv(
                            layout.contentCenter,
                            Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  glyph(sel,
                                      selected: true,
                                      size: 12,
                                      color: sceneGlyph),
                                  if (showLabels) ...[
                                    SizedBox(
                                        width: 2 + labelGapPv),
                                    Text(labels[sel],
                                        style: TextStyle(
                                            fontSize: 8,
                                            fontWeight:
                                                FontWeight.w700,
                                            color: sceneLabel)),
                                  ],
                                ]),
                            width: layout.adornment.width,
                          )
                        else ...[
                          centredPv(
                              layout.glyphCenter,
                              glyph(sel,
                                  selected: true,
                                  size: 13,
                                  color: sceneGlyph)),
                          if (showLabels &&
                              layout.labelCenter != null)
                            centredPv(
                              layout.labelCenter!,
                              Text(labels[sel],
                                  maxLines: 1,
                                  style: TextStyle(
                                      fontSize: 8,
                                      fontWeight: FontWeight.w600,
                                      color: sceneLabel)),
                              width: 44,
                            ),
                        ],
                      ],
                    ),
                  ),
                );
              }
              final List<Widget> children;
              // separateButtons renders as separate circles
              // whatever the kind (live bar checks it first);
              // conversely a separate/split kind with its
              // defining flag turned off renders as a plain
              // capsule on the live bar, so preview that.
              switch (spec.separateButtons
                  ? BottomNavStyle.separate
                  : style == BottomNavStyle.separate ||
                          (style == BottomNavStyle.split &&
                              !spec.splitQuickAction)
                      ? BottomNavStyle.classic
                      : style) {
                case BottomNavStyle.classic:
                case BottomNavStyle.liquid:
                  children = [
                    face(
                      top: 17,
                      height: 30,
                      color: style == BottomNavStyle.liquid
                          ? barSurface.withAlpha(190)
                          : barSurface,
                    ),
                    rowIcons(top: 17, height: 30, selectedIndex: sel),
                  ];
                case BottomNavStyle.simple:
                  children = [
                    face(top: 17, height: 30, radius: 0, topOnlyRadius: true),
                    rowIcons(top: 17, height: 30, selectedIndex: sel),
                    Positioned(
                      left: cx - 5,
                      top: 42,
                      width: 10,
                      height: pv('underlineThickness', 3) * 2 / 3,
                      child: Container(color: accent),
                    ),
                  ];
                case BottomNavStyle.compact:
                  children = [
                    face(top: 20, height: 24, radius: 12),
                    rowIcons(top: 20, height: 24, selectedIndex: sel),
                  ];
                case BottomNavStyle.labels:
                  children = [
                    face(top: 17, height: 30),
                    rowIcons(top: 17, height: 30, hide: sel),
                    Positioned(
                      left: cx -
                          (32 + pv('expandedPadding', 10)) / 2,
                      top: 22,
                      width: 32 + pv('expandedPadding', 10),
                      height: 20,
                      child: Container(
                        decoration: BoxDecoration(
                          color: scheme.secondaryContainer,
                          borderRadius: BorderRadius.circular(10),
                        ),
                        child: Row(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            glyph(sel, selected: true, size: 11),
                            if (showLabels) ...[
                              SizedBox(width: 1 + labelGapPv),
                              Text(
                                labels[sel],
                                style: TextStyle(
                                  fontSize: 8,
                                  fontWeight: FontWeight.bold,
                                  color:
                                      scheme.onSecondaryContainer,
                                ),
                              ),
                            ],
                          ],
                        ),
                      ),
                    ),
                  ];
                case BottomNavStyle.separate:
                  final double gap = pv('circleGap', 6) / 2;
                  final double diameter = math.min(
                      30.0 * pv('circleDiameterMax', 64) / 64,
                      (w - 5 * gap) / 6);
                  children = [
                    Positioned(
                      left: 0,
                      right: 0,
                      top: (64 - diameter) / 2,
                      height: diameter,
                      child: Row(
                        mainAxisAlignment: MainAxisAlignment.center,
                        children: [
                          for (int i = 0;
                              i < count;
                              i++) ...[
                            if (i > 0) SizedBox(width: gap),
                            Container(
                              width: diameter,
                              height: diameter,
                              decoration: BoxDecoration(
                                color: i == sel
                                    ? scheme.secondaryContainer
                                    : barSurface,
                                shape: BoxShape.circle,
                                border: Border.all(color: rim, width: 1),
                              ),
                              child: Center(
                                  child: glyph(i, selected: i == sel)),
                            ),
                          ],
                        ],
                      ),
                    ),
                  ];
                case BottomNavStyle.split:
                  children = [
                    face(top: 17, width: w - 34, height: 30),
                    rowIcons(
                        top: 17, height: 30, width: w - 34, selectedIndex: sel),
                    Positioned(
                      right: 0,
                      top: 32 - 13 * ratio('quickActionSize'),
                      width: 26 * ratio('quickActionSize'),
                      height: 26 * ratio('quickActionSize'),
                      child: Container(
                        decoration: BoxDecoration(
                          color: barSurface,
                          shape: BoxShape.circle,
                          border: Border.all(color: rim, width: 1),
                        ),
                        child: Icon(
                          uiStyleTabIcon('search', ui, selected: true),
                          size: 12,
                          color: accent,
                        ),
                      ),
                    ),
                  ];
                case BottomNavStyle.island:
                  // 悬浮窄岛: narrowed capsule, icons only.
                  children = [
                    face(left: w * 0.1, top: 19, width: w * 0.8, height: 26, radius: 13),
                    rowIcons(
                        left: w * 0.1,
                        top: 19,
                        width: w * 0.8,
                        height: 26,
                        selectedIndex: sel),
                  ];
                case BottomNavStyle.bump:
                  // 凸起: disc half out of the top edge.
                  children = [
                    face(top: 30, height: 30),
                    rowIcons(top: 30, height: 30, hide: sel),
                    disc(centreX: cx, top: 15, diameter: 30),
                    selLabel(top: 48),
                  ];
                case BottomNavStyle.notch:
                  // 凹口: deep dip in the top edge, disc sunk in it.
                  children = [
                    Positioned.fill(
                      child: CustomPaint(
                        painter: _PreviewBarPainter(
                          barTop: 26,
                          barHeight: 34,
                          cx: cx,
                          fill: barSurface,
                          rim: rim,
                          dipDepth: pv('arcDepth', 28) * 16 / 28,
                          cornerRadius: pv('cornerRadius', 28) * 0.5,
                        ),
                      ),
                    ),
                    rowIcons(top: 26, height: 34, hide: sel),
                    disc(centreX: cx, top: 27, diameter: 24),
                    selLabel(top: 53),
                  ];
                case BottomNavStyle.wave:
                  // 波浪: sea-wave top edge, wide pill on the crest.
                  children = [
                    Positioned.fill(
                      child: CustomPaint(
                        painter: _PreviewBarPainter(
                          barTop: 32,
                          barHeight: 28 * barScale,
                          cx: cx,
                          fill: barSurface,
                          rim: rim,
                          wave: true,
                          waveAmplitude:
                              pv('waveAmplitude', 4.5) * 2.5 / 4.5,
                          waveLength:
                              pv('waveLength', 72) * 44 / 72,
                          cornerRadius:
                              pv('cornerRadius', 28) * 0.5,
                        ),
                      ),
                    ),
                    rowIcons(top: 32, height: 28, hide: sel),
                    widePill(top: 12, width: 48, height: 20, color: accent, textColor: scheme.onPrimary),
                  ];
                case BottomNavStyle.stack:
                  // 层叠: offset under-cards, selected card抽出.
                  children = [
                    Positioned(
                      left: 8,
                      top: 34,
                      width: w - 16,
                      height: 26,
                      child: Transform.rotate(
                        angle: -0.02,
                        child: Container(
                          decoration: BoxDecoration(
                            color: barSurface.withAlpha(150),
                            borderRadius: BorderRadius.circular(13),
                            border: Border.all(color: rim, width: 1),
                          ),
                        ),
                      ),
                    ),
                    face(top: 30, height: 30, radius: 13),
                    rowIcons(top: 30, height: 30, hide: sel),
                    Positioned(
                      left: cx - 15 * ratio('cardWidth'),
                      top: 12 +
                          (37 - 37 * ratio('cardHeight')) / 2,
                      width: 30 * ratio('cardWidth'),
                      height: 37 * ratio('cardHeight'),
                      child: Transform.rotate(
                        angle: pv('tiltAngle', -2) *
                            3.141592653589793 /
                            180,
                        child: Container(
                          decoration: BoxDecoration(
                            // Tinted card, not a pure-white block.
                            color: scheme.secondaryContainer,
                            borderRadius: BorderRadius.circular(9),
                            border: Border.all(
                                color: accent.withAlpha(110), width: 1),
                            boxShadow: [
                              BoxShadow(
                                color: Colors.black.withAlpha(50),
                                blurRadius: 7,
                                offset: const Offset(0, 3),
                              ),
                            ],
                          ),
                          child: Column(
                            mainAxisAlignment: MainAxisAlignment.center,
                            children: [
                              glyph(sel, selected: true, size: 13, color: accent),
                              if (showLabels) SizedBox(height: labelGapPv * 0.5),
                              if (showLabels)
                              Text(
                                labels[sel],
                                style: TextStyle(
                                  fontSize: 7,
                                  fontWeight: FontWeight.w600,
                                  color: scheme.onSurface,
                                ),
                              ),
                            ],
                          ),
                        ),
                      ),
                    ),
                  ];
                case BottomNavStyle.stretch:
                  // 伸缩: selected cell widened into a dark pill
                  // inside the bar.
                  children = [
                    face(top: 28, height: 32, radius: 16),
                    rowIcons(top: 28, height: 32, hide: sel),
                    widePill(
                      top: 32,
                      width: 46,
                      height: 24,
                      color: scheme.brightness == Brightness.dark
                          ? accent
                          : const Color(0xFF14161A),
                      textColor: scheme.brightness == Brightness.dark
                          ? scheme.onPrimary
                          : Colors.white,
                    ),
                  ];
                case BottomNavStyle.floatYield:
                  // 浮岛让位: disc floats clear above a shallow dip.
                  children = [
                    Positioned.fill(
                      child: CustomPaint(
                        painter: _PreviewBarPainter(
                          barTop: 30,
                          barHeight: 30,
                          cx: cx,
                          fill: barSurface,
                          rim: rim,
                          dipDepth: pv('arcDepth', 25) * 14 / 25,
                          cornerRadius: pv('cornerRadius', 28) * 0.5,
                        ),
                      ),
                    ),
                    rowIcons(top: 30, height: 30, hide: sel),
                    disc(centreX: cx, top: 2, diameter: 26),
                    selLabel(top: 47),
                  ];
                case BottomNavStyle.elastic:
                  // 弹线: string across the bar pulled up to the
                  // raised icon, label below the line.
                  children = [
                    face(top: 30, height: 30),
                    rowIcons(top: 30, height: 30, hide: sel),
                    Positioned(
                      left: cx - 7,
                      top: 13,
                      width: 14,
                      height: 14,
                      child: glyph(sel, selected: true, size: 14, color: accent),
                    ),
                    Positioned.fill(
                      child: CustomPaint(
                        painter: _PreviewElasticPainter(
                            cx: cx,
                            color: accent,
                            thickness:
                                pv('lineThickness', 2.5) * 0.8,
                            dotRadius: pv('dotSize', 7) / 2 * 0.71),
                      ),
                    ),
                    selLabel(top: 50),
                  ];
                case BottomNavStyle.drawer:
                  // 抽屉: coloured bookmark tab抽出 above the bar.
                  children = [
                    face(top: 30, height: 30),
                    rowIcons(top: 30, height: 30, hide: sel),
                    Positioned(
                      left: cx - 14 * ratio('tabWidth'),
                      top: 52 - 41 * ratio('tabHeight'),
                      width: 28 * ratio('tabWidth'),
                      height: 41 * ratio('tabHeight'),
                      child: Container(
                        decoration: BoxDecoration(
                          color: const Color(0xFF9CC4F2),
                          borderRadius: BorderRadius.vertical(
                              top: Radius.circular(
                                  pv('tabRadius', 12) * 0.75)),
                        ),
                        child: Column(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            glyph(sel,
                                selected: true,
                                size: 12,
                                color: const Color(0xFF22252B)),
                            if (showLabels) SizedBox(height: labelGapPv * 0.5),
                            if (showLabels)
                            Text(
                              labels[sel],
                              style: const TextStyle(
                                fontSize: 7,
                                fontWeight: FontWeight.w600,
                                color: Color(0xFF22252B),
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ];
                case BottomNavStyle.flat:
                  // 贴底通栏: flush square strip, selected cell a
                  // calendar page with a binding strip on top.
                  children = [
                    face(top: 26, height: 38, radius: 0, topOnlyRadius: true),
                    rowIcons(top: 26, height: 38, hide: sel),
                    Positioned(
                      left: cx - 16,
                      top: 28,
                      width: 32,
                      height: 32,
                      // flipDurationMs previews as the page
                      // flip itself: keyed by the duration so
                      // editing it replays at the new speed
                      // (0 = instant).
                      child: TweenAnimationBuilder<double>(
                        key: ValueKey<double>(
                            pv('flipDurationMs', 700)),
                        tween: Tween<double>(begin: 0, end: 1),
                        duration: Duration(
                            milliseconds:
                                pv('flipDurationMs', 700).round()),
                        curve: Curves.easeOutCubic,
                        builder: (BuildContext c, double t,
                                Widget? ch) =>
                            Transform(
                          alignment: Alignment.topCenter,
                          transform: Matrix4.identity()
                            ..setEntry(3, 2, 0.0035)
                            ..rotateX(-1.45 * (1 - t)),
                          child: Opacity(
                            opacity: (0.25 + 0.75 * t)
                                .clamp(0.0, 1.0)
                                .toDouble(),
                            child: ch,
                          ),
                        ),
                        child: Container(
                        decoration: BoxDecoration(
                          color: scheme.secondaryContainer,
                          borderRadius: BorderRadius.circular(
                              pv('pageRadius', 10) * 0.6),
                        ),
                        child: Stack(
                          children: [
                            Positioned(
                              left: 3,
                              right: 3,
                              top: 0,
                              height: 3,
                              child: Container(color: accent),
                            ),
                            Center(
                              child: Column(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  glyph(sel, selected: true, size: 12),
                                  if (showLabels) SizedBox(height: labelGapPv * 0.5),
                                  if (showLabels)
                                  Text(
                                    labels[sel],
                                    style: TextStyle(
                                      fontSize: 7,
                                      fontWeight: FontWeight.w600,
                                      color: scheme.onSecondaryContainer,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ],
                        ),
                        ),
                      ),
                    ),
                  ];
                case BottomNavStyle.dual:
                  // 分岛: the bar breaks open at the selected
                  // cell into two islands, disc in the gap.
                  children = [
                    face(
                        top: 30,
                        width: cx - pv('gapHalf', 27) * 15 / 27,
                        height: 30),
                    face(
                        left: cx + pv('gapHalf', 27) * 15 / 27,
                        top: 30,
                        width: w - cx - pv('gapHalf', 27) * 15 / 27,
                        height: 30),
                    rowIcons(top: 30, height: 30, hide: sel),
                    disc(centreX: cx, top: 15, diameter: 30),
                    selLabel(top: 48),
                  ];
                case BottomNavStyle.crescent:
                  // 圆弧桥: arch bridge deck, selected rides crest.
                  children = [
                    Positioned.fill(
                      child: CustomPaint(
                        painter: _PreviewCrescentPainter(
                            fill: barSurface,
                            rim: rim,
                            arcDepth: pv('arcDepth', 30),
                            cornerRadius:
                                pv('cornerRadius', 18) * 0.5),
                      ),
                    ),
                    rowIcons(top: 28, height: 30, hide: sel),
                    Positioned(
                      left: cx - 7,
                      top: 16,
                      width: 14,
                      height: 14,
                      child: glyph(sel, selected: true, size: 14, color: accent),
                    ),
                    selLabel(top: 32),
                  ];
                case BottomNavStyle.lens:
                  // 透镜浮岛: transparent lens disc floating above capsule.
                  children = [
                    face(top: 32, height: 28, radius: 14),
                    rowIcons(top: 32, height: 28, hide: sel),
                    Positioned(
                      left: cx - 16 * ratio('knobDiameter'),
                      top: 22 - 16 * ratio('knobDiameter'),
                      width: 32 * ratio('knobDiameter'),
                      height: 32 * ratio('knobDiameter'),
                      child: Container(
                        decoration: BoxDecoration(
                          shape: BoxShape.circle,
                          // Transparent lens only with glass on;
                          // glass off previews the solid disc the
                          // real bar renders then.
                          color: !uiConfig.value.glassEnabled
                              ? scheme.secondaryContainer
                              : scheme.brightness == Brightness.dark
                                  ? Colors.white.withAlpha(26)
                                  : Colors.white.withAlpha(70),
                          border: Border.all(
                              color: uiConfig.value.glassEnabled
                                  ? rim
                                  : accent.withAlpha(140),
                              width: 1),
                          boxShadow: [
                            BoxShadow(
                              color: accent.withAlpha(80),
                              blurRadius: 7,
                              offset: const Offset(0, 3),
                            ),
                          ],
                        ),
                        child: Stack(
                          alignment: Alignment.center,
                          children: [
                            // lensBlur previews as a real
                            // backdrop blur inside the lens
                            // (glass on), foreground sharp
                            // outside the filter like the bar.
                            if (uiConfig.value.glassEnabled)
                              Positioned.fill(
                                child: ClipOval(
                                  child: BackdropFilter(
                                    filter: ImageFilter.blur(
                                      sigmaX:
                                          pv('lensBlur', 6) * 0.5,
                                      sigmaY:
                                          pv('lensBlur', 6) * 0.5,
                                    ),
                                    child: const SizedBox.expand(),
                                  ),
                                ),
                              ),
                            Column(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            glyph(sel, selected: true, size: 12, color: accent),
                            if (showLabels) SizedBox(height: labelGapPv * 0.5),
                            if (showLabels)
                            Text(
                              labels[sel],
                              style: TextStyle(
                                fontSize: 6.5,
                                fontWeight: FontWeight.w700,
                                color: accent,
                              ),
                            ),
                          ],
                            ),
                          ],
                        ),
                      ),
                    ),
                  ];
                case BottomNavStyle.film:
                  // 胶片齿孔: black strip, holes, amber frame.
                  children = [
                    face(
                        top: 24,
                        height: 34,
                        radius: 7,
                        color: const Color(0xFF111111)),
                    for (final double holeTop in <double>[27, 52])
                      Positioned(
                        left: 6,
                        right: 6,
                        top: holeTop,
                        child: Row(
                          mainAxisAlignment: MainAxisAlignment.spaceBetween,
                          children: [
                            for (int i = 0;
                                i <
                                    (180 / pv('holePitch', 20))
                                        .round()
                                        .clamp(4, 16);
                                i++)
                              Container(
                                width: pv('holeWidth', 8) * 0.625,
                                height: pv('holeHeight', 5) * 0.6,
                                decoration: BoxDecoration(
                                  color: Colors.white.withAlpha(215),
                                  borderRadius: BorderRadius.circular(1),
                                ),
                              ),
                          ],
                        ),
                      ),
                    rowIcons(
                        top: 24,
                        height: 34,
                        hide: sel,
                        color: Colors.white.withAlpha(200)),
                    Positioned(
                      left: cx - 17,
                      top: 41 - 12 * ratio('frameHeight'),
                      width: 34,
                      height: 24 * ratio('frameHeight'),
                      child: Container(
                        decoration: BoxDecoration(
                          border: Border.all(
                              color: const Color(0xFFFFB300), width: 1.5),
                          borderRadius: BorderRadius.circular(5),
                        ),
                        child: Column(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            glyph(sel,
                                selected: true,
                                size: 10,
                                color: const Color(0xFFFFB300)),
                            if (showLabels) SizedBox(height: labelGapPv * 0.5),
                            if (showLabels)
                            Text(
                              labels[sel],
                              style: const TextStyle(
                                fontSize: 6.5,
                                fontWeight: FontWeight.w700,
                                color: Color(0xFFFFB300),
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                  ];
                case BottomNavStyle.neon:
                  // 霓虹描边: dark bar, neon ring + label; colour cycles
                  // a 7-colour palette by item index (each option
                  // its own colour), preview ring uses sel's.
                  const List<Color> neonPalette = <Color>[
                    Color(0xFF22D3EE), Color(0xFFF472B6),
                    Color(0xFFFBBF24), Color(0xFF34D399),
                    Color(0xFFA78BFA), Color(0xFFFB7185),
                    Color(0xFF60A5FA),
                  ];
                  final Color neonColor =
                      neonPalette[sel % neonPalette.length];
                  children = [
                    face(
                        top: 26,
                        height: 32,
                        radius: 12,
                        color: const Color(0xFF0B1020)),
                    rowIcons(
                        top: 26,
                        height: 32,
                        hide: sel,
                        color: Colors.white.withAlpha(200)),
                    Positioned(
                      left: cx - 14 * ratio('knobDiameter'),
                      top: 26 - 14 * ratio('knobDiameter'),
                      width: 28 * ratio('knobDiameter'),
                      height: 28 * ratio('knobDiameter'),
                      child: Container(
                        decoration: BoxDecoration(
                          shape: BoxShape.circle,
                          border: Border.all(
                              color: neonColor,
                              width: pv('ringWidth', 2) * 0.75),
                          boxShadow: [
                            BoxShadow(
                              color: neonColor.withAlpha(140),
                              blurRadius: pv('glowBlur', 14) * 8 / 14,
                            ),
                          ],
                        ),
                        child: Center(
                          child: glyph(sel,
                              selected: true,
                              size: 12,
                              color: neonColor),
                        ),
                      ),
                    ),
                    selLabel(top: 47, color: neonColor),
                  ];
                case BottomNavStyle.dualClassic:
                  // 分岛圆钮: ONE intact capsule (no break), disc
                  // inside the bar face with its label below it,
                  // also inside — nothing floats out of the bar.
                  children = [
                    face(top: 25, height: 36, radius: 18),
                    rowIcons(top: 25, height: 36, hide: sel),
                    disc(centreX: cx, top: 27, diameter: 22),
                    selLabel(top: 51, fontSize: 6.5),
                  ];
                case BottomNavStyle.sideDock:
                  // 侧边竖坞: vertical dock at the right edge,
                  // selected item highlighted in place.
                  children = [
                    face(
                        left: w - 26 * ratio('dockWidth'),
                        top: 2,
                        width: 26 * ratio('dockWidth'),
                        height: 60,
                        radius: 13),
                    Positioned(
                      left: w - 13 * ratio('dockWidth') - 9,
                      top: 2 + sel * 10 - 4,
                      width: 18,
                      height: 18,
                      child: Container(
                        decoration: BoxDecoration(
                          color: scheme.secondaryContainer,
                          shape: BoxShape.circle,
                        ),
                      ),
                    ),
                    Positioned(
                      left: w - 26 * ratio('dockWidth'),
                      top: 2,
                      width: 26 * ratio('dockWidth'),
                      height: 60,
                      child: Column(
                        children: [
                          for (int i = 0;
                              i < count;
                              i++)
                            Expanded(
                              child: Center(
                                child: glyph(i,
                                    selected: i == sel,
                                    size: 9,
                                    color: i == sel ? accent : null),
                              ),
                            ),
                        ],
                      ),
                    ),
                  ];
                case BottomNavStyle.groove:
                  // 凹槽滑轨: groove track across the capsule,
                  // accent knob sliding in it.
                  children = [
                    face(top: 26, height: 32, radius: 16),
                    Positioned(
                      left: 8,
                      right: 8,
                      top: 42 - pv('grooveHeight', 14) * 3 / 14,
                      height: pv('grooveHeight', 14) * 6 / 14,
                      child: Container(
                        decoration: BoxDecoration(
                          color: iconColor.withAlpha(55),
                          borderRadius: BorderRadius.circular(3),
                        ),
                      ),
                    ),
                    rowIcons(top: 26, height: 32, hide: sel),
                    disc(centreX: cx, top: 26, diameter: 28),
                    selLabel(top: 44, color: Colors.white, fontSize: 6),
                  ];
                case BottomNavStyle.capsuleString:
                  // 独立胶囊串: one capsule per cell, selected
                  // dark (light) / accent (dark).
                  children = [
                    for (int i = 0; i < count; i++)
                      Positioned(
                        // Same width formula as the bar
                        // (preview scale 0.5): capsuleGap and
                        // capsuleWidth both move the width
                        // across their whole ranges.
                        left: i * cell +
                            (cell -
                                    (cell -
                                            pv('capsuleGap', 12) *
                                                0.5 *
                                                76 /
                                                pv('capsuleWidth',
                                                    76))
                                        .clamp(12.0, cell - 2)
                                        .toDouble()) /
                                2,
                        top: 40 - 18 * ratio('capsuleHeight'),
                        width: (cell -
                                pv('capsuleGap', 12) *
                                    0.5 *
                                    76 /
                                    pv('capsuleWidth', 76))
                            .clamp(12.0, cell - 2)
                            .toDouble(),
                        height: 36 * ratio('capsuleHeight'),
                        child: Container(
                          decoration: BoxDecoration(
                            color: i == sel
                                ? (scheme.brightness == Brightness.dark
                                    ? accent
                                    : const Color(0xFF14161A))
                                : barSurface,
                            borderRadius: BorderRadius.circular(
                                pv('cornerRadius', 25) * 0.72),
                            border: Border.all(color: rim, width: 1),
                          ),
                          child: Column(
                            mainAxisAlignment: MainAxisAlignment.center,
                            children: [
                              glyph(i,
                                  selected: i == sel,
                                  size: 11,
                                  color: i == sel
                                      ? (scheme.brightness ==
                                              Brightness.dark
                                          ? scheme.onPrimary
                                          : Colors.white)
                                      : null),
                              if (i == sel ? showLabels : showUnselectedLabels)
                                SizedBox(height: labelGapPv * 0.5),
                              if (i == sel ? showLabels : showUnselectedLabels)
                              Text(
                                labels[i],
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                                style: TextStyle(
                                  fontSize: 6.5,
                                  fontWeight: i == sel
                                      ? FontWeight.w600
                                      : FontWeight.normal,
                                  color: i == sel
                                      ? (scheme.brightness ==
                                              Brightness.dark
                                          ? scheme.onPrimary
                                          : Colors.white)
                                      : iconColor,
                                ),
                              ),
                            ],
                          ),
                        ),
                      ),
                  ];
                case BottomNavStyle.ribbon:
                  // 垂带书签: coloured ribbon hanging past the
                  // bar bottom with a V notch.
                  children = [
                    face(top: 22, height: 32, radius: 16),
                    rowIcons(top: 22, height: 32, hide: sel),
                    Positioned(
                      left: cx - 13 * ratio('ribbonWidth'),
                      top: 22,
                      width: 26 * ratio('ribbonWidth'),
                      height: 42 * ratio('ribbonHeight'),
                      child: CustomPaint(
                        painter: _PreviewRibbonPainter(
                            color: const Color(0xFFFF4D6D),
                            notch: pv('notchDepth', 10) * 0.7),
                      ),
                    ),
                    Positioned(
                      left: cx - 13,
                      top: 27,
                      width: 26,
                      child: Column(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          glyph(sel,
                              selected: true,
                              size: 11,
                              color: Colors.white),
                          if (showLabels) SizedBox(height: labelGapPv * 0.5),
                          if (showLabels)
                          Text(
                            labels[sel],
                            maxLines: 1,
                            style: const TextStyle(
                              fontSize: 6.5,
                              fontWeight: FontWeight.w600,
                              color: Colors.white,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ];
                case BottomNavStyle.origami:
                  // 折纸底栏: trapezoid deck, folded ends,
                  // pale pill on the selected cell.
                  children = [
                    Positioned.fill(
                      child: CustomPaint(
                        painter: _PreviewOrigamiPainter(
                            fill: barSurface,
                            rim: rim,
                            foldInset: pv('foldInset', 16),
                            cornerRadius:
                                pv('cornerRadius', 23) * 0.5),
                      ),
                    ),
                    rowIcons(top: 26, height: 32, hide: sel),
                    widePill(
                      top: 29,
                      width: 44,
                      height: 26,
                      color: scheme.secondaryContainer,
                      textColor: scheme.onSecondaryContainer,
                    ),
                  ];
                case BottomNavStyle.zipper:
                  // 仿真拉链 lying horizontal like the bar:
                  // black woven tape + gold stitching, bronze
                  // teeth splayed open left of the pull,
                  // closed right of it; the antique-bronze
                  // plate (55x29 at top 28, centred on the
                  // track) carries icon + name side by side,
                  // frame slot + ring at its right end.
                  children = [
                    face(top: 20, height: 40, radius: 20),
                    Positioned.fill(
                      child: CustomPaint(
                        painter: _PreviewZipperPainter(
                            cx: cx,
                            toothPitch: pv('toothPitch', 10),
                            toothHeight: pv('toothHeight', 7.6),
                            sliderWidth: pv('sliderWidth', 50)),
                      ),
                    ),
                    rowIcons(top: 22, height: 20, hide: sel),
                    Positioned(
                      left: 0,
                      right: 0,
                      top: 49.5,
                      child: Row(
                        children: [
                          for (int i = 0;
                              i < count;
                              i++)
                            Expanded(
                              child: i == sel ||
                                      !showUnselectedLabels
                                  ? const SizedBox.shrink()
                                  : Text(
                                      labels[i],
                                      textAlign: TextAlign.center,
                                      maxLines: 1,
                                      overflow:
                                          TextOverflow.ellipsis,
                                      style: TextStyle(
                                        fontSize: 6.5,
                                        color: iconColor,
                                      ),
                                    ),
                            ),
                        ],
                      ),
                    ),
                    Positioned(
                      left: (cx - pv('sliderWidth', 50) * 0.55)
                          .clamp(2.0,
                              w - pv('sliderWidth', 50) * 1.1 - 2)
                          .toDouble(),
                      top: 28,
                      width: pv('sliderWidth', 50) * 1.1,
                      height: 29,
                      child: Padding(
                        // Right 15dp is the slot + ring zone.
                        padding: const EdgeInsets.only(
                            left: 4, right: 15),
                        child: Row(
                          mainAxisAlignment:
                              MainAxisAlignment.center,
                          children: [
                            glyph(sel,
                                selected: true,
                                size: 11,
                                color: const Color(0xFFFFF3DC)),
                            if (showLabels) ...[
                              SizedBox(width: 1 + labelGapPv),
                              Flexible(
                                child: Text(labels[sel],
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                    style: const TextStyle(
                                        fontSize: 7,
                                        height: 1.0,
                                        fontWeight: FontWeight.w600,
                                        color: Color(0xFFFFF3DC),
                                        shadows: [
                                          Shadow(
                                              color:
                                                  Color(0x99000000),
                                              offset: Offset(0, 0.5),
                                              blurRadius: 1),
                                        ])),
                              ),
                            ],
                          ],
                        ),
                      ),
                    ),
                  ];
                case BottomNavStyle.domino:
                  children = [
                    for (int i = 0; i < count; i++)
                      Positioned(
                        left: (i + 0.5) * cell -
                            11 * ratio('tileWidth'),
                        top: (i == sel ? 37 : 40) -
                            18 * ratio('tileHeight'),
                        width: 22 * ratio('tileWidth'),
                        height: 36 * ratio('tileHeight'),
                        child: Transform.rotate(
                          angle: i == sel
                              ? pv('tiltAngle', -6.9) *
                                  3.141592653589793 /
                                  180
                              : 0,
                          child: Container(
                            decoration: BoxDecoration(
                              color: scheme.brightness ==
                                      Brightness.dark
                                  ? (i == sel
                                      ? const Color(0xFF2B2F38)
                                      : const Color(0xFF23262D))
                                  : const Color(0xFFFFFBF0),
                              borderRadius: BorderRadius.circular(
                                  pv('cornerRadius', 8) * 0.625),
                              border: Border.all(
                                  color: i == sel ? accent : rim,
                                  width: i == sel ? 1.5 : 1),
                            ),
                            child: Stack(children: [
                              Positioned(
                                left: 3,
                                right: 3,
                                top: 27,
                                height: 1,
                                child: Container(
                                    color: iconColor.withAlpha(70)),
                              ),
                              Positioned(
                                left: 3,
                                top: 3,
                                width: 3,
                                height: 3,
                                child: Container(
                                  decoration: BoxDecoration(
                                    shape: BoxShape.circle,
                                    color:
                                        iconColor.withAlpha(140),
                                  ),
                                ),
                              ),
                              Positioned(
                                right: 3,
                                top: 30,
                                width: 3,
                                height: 3,
                                child: Container(
                                  decoration: BoxDecoration(
                                    shape: BoxShape.circle,
                                    color:
                                        iconColor.withAlpha(140),
                                  ),
                                ),
                              ),
                              Padding(
                                padding:
                                    const EdgeInsets.only(bottom: 8),
                                child: Column(
                                  mainAxisAlignment:
                                      MainAxisAlignment.center,
                                  children: [
                                    glyph(i,
                                        selected: i == sel,
                                        size: 10,
                                        color: i == sel
                                            ? accent
                                            : null),
                                    if (i == sel ? showLabels : showUnselectedLabels)
                                      SizedBox(height: labelGapPv * 0.5),
                                    if (i == sel ? showLabels : showUnselectedLabels)
                                    Text(labels[i],
                                        maxLines: 1,
                                        style: TextStyle(
                                            fontSize: 6,
                                            color: i == sel
                                                ? accent
                                                : iconColor)),
                                  ],
                                ),
                              ),
                            ]),
                          ),
                        ),
                      ),
                  ];
                case BottomNavStyle.curtain:
                  children = [
                    Positioned(
                      left: 0,
                      right: 0,
                      top: 20,
                      height: 40,
                      child: Container(
                        decoration: BoxDecoration(
                          color: const Color(0xFF1A0E14),
                          borderRadius: BorderRadius.circular(
                              pv('cornerRadius', 28) * 0.5),
                        ),
                      ),
                    ),
                    for (final bool left in <bool>[true, false])
                      Positioned(
                        left: left
                            ? 0
                            : w - 16 * ratio('curtainWidth'),
                        top: 20,
                        width: 16 * ratio('curtainWidth'),
                        height: 40 * barScale,
                        child: Container(
                          decoration: BoxDecoration(
                            color: const Color(0xFF8E1220),
                            borderRadius: BorderRadius.circular(8),
                          ),
                        ),
                      ),
                    Positioned(
                      left: 0,
                      right: 0,
                      top: 20,
                      height: 7,
                      child: Container(
                        decoration: const BoxDecoration(
                          color: Color(0xFF8E1220),
                          border: Border(
                              bottom: BorderSide(
                                  color: Color(0xFFD4AF37),
                                  width: 1)),
                          borderRadius: BorderRadius.vertical(
                              top: Radius.circular(14)),
                        ),
                      ),
                    ),
                    // Dark stage in both modes: unselected
                    // glyphs are white, selected is the gold
                    // spotlight disc + gold label (not the
                    // accent disc).
                    rowIcons(
                        top: 24,
                        height: 32,
                        hide: sel,
                        color: Colors.white.withAlpha(205)),
                    Positioned(
                      left: cx -
                          (pv('spotWidth', 58) - 18)
                                  .clamp(22.0, 44.0)
                                  .toDouble() *
                              0.3,
                      top: 37 -
                          (pv('spotWidth', 58) - 18)
                                  .clamp(22.0, 44.0)
                                  .toDouble() *
                              0.3,
                      width: (pv('spotWidth', 58) - 18)
                              .clamp(22.0, 44.0)
                              .toDouble() *
                          0.6,
                      height: (pv('spotWidth', 58) - 18)
                              .clamp(22.0, 44.0)
                              .toDouble() *
                          0.6,
                      child: Container(
                        decoration: const BoxDecoration(
                          shape: BoxShape.circle,
                          gradient: RadialGradient(colors: [
                            Color(0xFFFFF3C4),
                            Color(0xFFFFD54F),
                          ]),
                        ),
                        child: Center(
                          child: glyph(sel,
                              selected: true,
                              size: 12,
                              color: const Color(0xFF5D4037)),
                        ),
                      ),
                    ),
                    selLabel(
                        top: 51,
                        fontSize: 6.5,
                        color: const Color(0xFFFFD54F)),
                  ];
                case BottomNavStyle.fan:
                  // Ribs radiate from the bottom pivot and the
                  // selected disc is the grey-blue lens with
                  // an accent ring, like the bar.
                  children = [
                    face(top: 22, height: 36, radius: 18),
                    Positioned.fill(
                      child: CustomPaint(
                        painter: _PreviewFanPainter(
                            cx: cx,
                            rib: iconColor.withAlpha(90),
                            lit: accent,
                            ribs: pv('ribCount', 13).round()),
                      ),
                    ),
                    rowIcons(top: 22, height: 36, hide: sel),
                    Positioned(
                      left: cx - 12 * ratio('knobDiameter'),
                      top: 37 - 12 * ratio('knobDiameter'),
                      width: 24 * ratio('knobDiameter'),
                      height: 24 * ratio('knobDiameter'),
                      child: Container(
                        decoration: BoxDecoration(
                          shape: BoxShape.circle,
                          color: scheme.secondaryContainer,
                          border:
                              Border.all(color: accent, width: 1.2),
                        ),
                        child: Center(
                          child: glyph(sel,
                              selected: true,
                              size: 12,
                              color: accent),
                        ),
                      ),
                    ),
                    selLabel(top: 51, fontSize: 6.5),
                  ];
                case BottomNavStyle.dots:
                  // 圆点指示: bare circles, selected widened
                  // into a pill, dot row underneath.
                  children = [
                    for (int i = 0; i < count; i++)
                      if (i != sel)
                        Positioned(
                          left: (i + 0.5) * cell -
                              13 * ratio('knobDiameter'),
                          top: 33 - 13 * ratio('knobDiameter'),
                          width: 26 * ratio('knobDiameter'),
                          height: 26 * ratio('knobDiameter'),
                          child: Container(
                            decoration: BoxDecoration(
                              color: barSurface,
                              shape: BoxShape.circle,
                              border:
                                  Border.all(color: rim, width: 1),
                            ),
                            child: Center(child: glyph(i, size: 11)),
                          ),
                        ),
                    Positioned(
                      left: cx - 24,
                      top: 33 - 13 * ratio('knobDiameter'),
                      width: 48,
                      height: 26 * ratio('knobDiameter'),
                      child: Container(
                        decoration: BoxDecoration(
                          color: scheme.secondaryContainer,
                          borderRadius: BorderRadius.circular(
                              pv('cornerRadius', 23) * 13 / 23),
                        ),
                        child: Column(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            glyph(sel, selected: true, size: 10),
                            if (showLabels) SizedBox(height: labelGapPv * 0.5),
                            if (showLabels)
                            Text(
                              labels[sel],
                              maxLines: 1,
                              style: TextStyle(
                                fontSize: 6.5,
                                fontWeight: FontWeight.w600,
                                color: scheme.onSecondaryContainer,
                              ),
                            ),
                          ],
                        ),
                      ),
                    ),
                    for (int i = 0; i < count; i++)
                      Positioned(
                        left: (i + 0.5) * cell -
                            pv('dotSize', 6) * 5 / 12,
                        top: 55.5 - pv('dotSize', 6) * 5 / 12,
                        width: pv('dotSize', 6) * 5 / 6,
                        height: pv('dotSize', 6) * 5 / 6,
                        child: Container(
                          decoration: BoxDecoration(
                            shape: BoxShape.circle,
                            color: i == sel
                                ? accent
                                : iconColor.withAlpha(90),
                          ),
                        ),
                      ),
                  ];
                case BottomNavStyle.pillCabin:
                  // 悬浮药丸舱: inset floating pill, selected
                  // enlarged accent pill with its name.
                  children = [
                    face(
                        left: math.min(pv('sideInset', 16) * 10 / 16, math.max(2.0, cell / 2 - 3)),
                        top: 20,
                        width: w - math.min(pv('sideInset', 16) * 10 / 16, math.max(2.0, cell / 2 - 3)) * 2,
                        height: 28,
                        radius: 14),
                    rowIcons(
                        left: math.min(pv('sideInset', 16) * 10 / 16, math.max(2.0, cell / 2 - 3)),
                        top: 20,
                        width: w - math.min(pv('sideInset', 16) * 10 / 16, math.max(2.0, cell / 2 - 3)) * 2,
                        height: 28,
                        hide: sel),
                    widePill(top: 22, width: 46, height: 24, color: accent, textColor: scheme.onPrimary),
                  ];
                case BottomNavStyle.doubleDrawer:
                  // 双层抽屉: upper drawer front with big
                  // selected icon + name, lower small icons.
                  children = [
                    face(
                        left: 8,
                        top: 19 - 11 * ratio('upperHeight'),
                        width: w - 16,
                        height: 22 * ratio('upperHeight'),
                        radius: 11),
                    Positioned(
                      left: 0,
                      right: 0,
                      top: 8,
                      height: 22,
                      child: Row(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            glyph(sel, selected: true, size: 14, color: accent),
                            if (showLabels)
                              SizedBox(width: 2 + labelGapPv),
                            if (showLabels)
                            Text(labels[sel],
                                style: TextStyle(
                                    fontSize: 9,
                                    fontWeight: FontWeight.w700,
                                    color: accent)),
                          ]),
                    ),
                    face(top: 34, height: 26, radius: 13),
                    rowIcons(top: 32, height: 22),
                    for (int i = 0; i < count; i++)
                      Positioned(
                        left: (i + 0.5) * cell -
                            pv('dotSize', 6) / 3,
                        top: 57 - pv('dotSize', 6) / 3,
                        width: pv('dotSize', 6) * 2 / 3,
                        height: pv('dotSize', 6) * 2 / 3,
                        child: Container(
                          decoration: BoxDecoration(
                            shape: BoxShape.circle,
                            color: i == sel
                                ? accent
                                : iconColor.withAlpha(90),
                          ),
                        ),
                      ),
                  ];
                case BottomNavStyle.arcDock:
                  // 弧形码头: big arc face, glowing disc on it.
                  children = [
                    Positioned.fill(
                      child: CustomPaint(
                        painter: _PreviewArcDockPainter(
                            fill: barSurface,
                            rim: rim,
                            arcDepth: pv('arcDepth', 34),
                            cornerRadius:
                                pv('cornerRadius', 24) * 0.5),
                      ),
                    ),
                    rowIcons(top: 30, height: 30, hide: sel),
                    disc(centreX: cx, top: 14, diameter: 28),
                    selLabel(top: 46),
                  ];
                case BottomNavStyle.magnetTrack:
                  // 磁吸轨道: thin track + slider knob.
                  children = [
                    Positioned(
                      left: 10,
                      right: 10,
                      top: 34.5 - pv('trackThickness', 3) / 2,
                      height: pv('trackThickness', 3),
                      child: Container(
                        decoration: BoxDecoration(
                          color: iconColor.withAlpha(110),
                          borderRadius: BorderRadius.circular(2),
                        ),
                      ),
                    ),
                    rowIcons(top: 20, height: 28, hide: sel),
                    Positioned(
                      left: cx - 13 * ratio('knobWidth'),
                      top: 34 - 14 * ratio('knobHeight'),
                      width: 26 * ratio('knobWidth'),
                      height: 28 * ratio('knobHeight'),
                      child: Container(
                        decoration: BoxDecoration(
                          color: accent,
                          borderRadius: BorderRadius.circular(
                              pv('cornerRadius', 22) * 14 / 22),
                          boxShadow: [
                            BoxShadow(
                                color: accent.withAlpha(110),
                                blurRadius: 7,
                                offset: const Offset(0, 2)),
                          ],
                        ),
                        child: Center(
                            child: glyph(sel,
                                selected: true,
                                size: 13,
                                color: scheme.onPrimary)),
                      ),
                    ),
                    selLabel(top: 50),
                  ];
                case BottomNavStyle.cardFan:
                  // 卡片扇: fanned mini cards, selected drawn
                  // out raised and tilted.
                  children = [
                    for (int i = 0; i < count; i++)
                      if (i != sel)
                        Positioned(
                          left: (i + 0.5) * cell -
                              13 * ratio('cardWidth'),
                          top: 41 - 17 * ratio('cardHeight'),
                          width: 26 * ratio('cardWidth'),
                          height: 34 * ratio('cardHeight'),
                          child: Transform.rotate(
                            angle: ((i - 2.5) / 2.5) *
                                pv('tiltAngle', 8) *
                                3.141592653589793 /
                                180 *
                                1.15,
                            child: Container(
                              decoration: BoxDecoration(
                                color: barSurface,
                                borderRadius: BorderRadius.circular(
                                    pv('cornerRadius', 10) * 0.6),
                                border: Border.all(color: rim, width: 1),
                              ),
                              child: Center(child: glyph(i, size: 11)),
                            ),
                          ),
                        ),
                    Positioned(
                      left: cx - 15 * ratio('cardWidth'),
                      top: 32 - 20 * ratio('cardHeight'),
                      width: 30 * ratio('cardWidth'),
                      height: 40 * ratio('cardHeight'),
                      child: Transform.rotate(
                        angle: -pv('tiltAngle', 8) *
                            3.141592653589793 /
                            180 *
                            0.43,
                        child: Container(
                          decoration: BoxDecoration(
                            color: scheme.secondaryContainer,
                            borderRadius: BorderRadius.circular(
                                pv('cornerRadius', 10) * 0.7),
                            border: Border.all(color: accent, width: 1.2),
                            boxShadow: [
                              BoxShadow(
                                  color: Colors.black.withAlpha(50),
                                  blurRadius: 7,
                                  offset: const Offset(0, 3)),
                            ],
                          ),
                          child: Column(
                              mainAxisAlignment: MainAxisAlignment.center,
                              children: [
                                glyph(sel, selected: true, size: 13, color: accent),
                                if (showLabels) SizedBox(height: labelGapPv * 0.5),
                                if (showLabels)
                                Text(labels[sel],
                                    style: TextStyle(
                                        fontSize: 7,
                                        fontWeight: FontWeight.w600,
                                        color: scheme.onSurface)),
                              ]),
                        ),
                      ),
                    ),
                  ];
                case BottomNavStyle.waveBuoy:
                  // 波浪浮标: wave line, buoy disc on the crest.
                  children = [
                    Positioned.fill(
                      child: CustomPaint(
                        painter: _PreviewWaveBuoyPainter(
                            cx: cx,
                            color: accent,
                            amplitude: pv('waveAmplitude', 11),
                            wavelength: pv('waveLength', 214)),
                      ),
                    ),
                    rowIcons(top: 24, height: 28, hide: sel),
                    disc(centreX: cx, top: 12, diameter: 28),
                    selLabel(top: 48),
                  ];
                case BottomNavStyle.minimalTicks:
                  // 极简刻度: no face, ticks under icons,
                  // selected tick long + name.
                  children = [
                    rowIcons(top: 18, height: 26, hide: sel),
                    Positioned(
                      left: cx - 7,
                      top: 18,
                      width: 14,
                      height: 26,
                      child: Center(
                          child: glyph(sel,
                              selected: true, size: 14, color: accent)),
                    ),
                    selLabel(top: 42),
                    for (int i = 0; i < count; i++)
                      Positioned(
                        left: (i + 0.5) * cell -
                            (i == sel
                                ? pv('tickLength', 26) / 2
                                : pv('tickLength', 26) * 5 / 26),
                        top: 58 -
                            (i == sel
                                ? pv('tickThickness', 4)
                                : pv('tickThickness', 4) / 2),
                        width: i == sel
                            ? pv('tickLength', 26)
                            : pv('tickLength', 26) * 10 / 26,
                        height: i == sel
                            ? pv('tickThickness', 4)
                            : pv('tickThickness', 4) / 2,
                        child: Container(
                          decoration: BoxDecoration(
                            color: i == sel
                                ? accent
                                : iconColor.withAlpha(100),
                            borderRadius: BorderRadius.circular(
                                pv('cornerRadius', 2)),
                          ),
                        ),
                      ),
                  ];
                case BottomNavStyle.conveyor:
                case BottomNavStyle.paperPlane:
                case BottomNavStyle.droplet:
                case BottomNavStyle.vinyl:
                case BottomNavStyle.trampoline:
                case BottomNavStyle.maglev:
                case BottomNavStyle.scroll:
                case BottomNavStyle.orbit:
                case BottomNavStyle.piano:
                case BottomNavStyle.ferris:
                case BottomNavStyle.lighthouse:
                case BottomNavStyle.foldScreen:
                  // Scene morphologies return through the
                  // shared scene preview above; this only
                  // covers separateButtons=true definitions.
                  children = [
                    face(top: 18, height: 46, radius: 16),
                    rowIcons(
                        top: 18, height: 46, selectedIndex: sel),
                  ];
                case BottomNavStyle.capsuleStagger:
                  // 错落胶囊串: staggered capsules, selected
                  // stretched with its name.
                  children = [
                    for (int i = 0; i < count; i++)
                      if (i != sel)
                        Positioned(
                          left: (i + 0.5) * cell -
                              13 * ratio('capsuleWidth'),
                          top: 37 +
                              (i.isOdd
                                  ? pv('staggerOffset', 5)
                                  : -pv('staggerOffset', 5)) -
                              12 * ratio('capsuleHeight'),
                          width: 26 * ratio('capsuleWidth'),
                          height: 24 * ratio('capsuleHeight'),
                          child: Container(
                            decoration: BoxDecoration(
                              color: barSurface,
                              borderRadius: BorderRadius.circular(
                                  pv('cornerRadius', 21) * 12 / 21),
                              border: Border.all(color: rim, width: 1),
                            ),
                            child: Center(child: glyph(i, size: 11)),
                          ),
                        ),
                    widePill(
                      top: 18,
                      width: 50,
                      height: 28,
                      color: scheme.brightness == Brightness.dark
                          ? accent
                          : const Color(0xFF14161A),
                      textColor: scheme.brightness == Brightness.dark
                          ? scheme.onPrimary
                          : Colors.white,
                    ),
                  ];
              }
              return Stack(clipBehavior: Clip.none, children: [
                Positioned(
                  left: xOffset,
                  top: 0,
                  bottom: 0,
                  width: w,
                  child: Stack(
                      clipBehavior: Clip.none, children: children),
                ),
                if (quickReserve)
                  Positioned(
                    left: xOffset + w + 4,
                    top: 19,
                    width: 26 * ratio('quickActionSize'),
                    height: 26 * ratio('quickActionSize'),
                    child: Container(
                      decoration: BoxDecoration(
                        color: barSurface,
                        shape: BoxShape.circle,
                        border: Border.all(color: rim, width: 1),
                      ),
                      child: Icon(
                        uiStyleTabIcon('search', ui,
                            selected: true),
                        size: 12 * iconScale,
                        color: accent,
                      ),
                    ),
                  ),
              ]);
            },
          ),
        );
      },
    );
  }
}

/// 弧形码头 preview: one big arc top edge.
class _PreviewArcDockPainter extends CustomPainter {
  const _PreviewArcDockPainter(
      {required this.fill,
      required this.rim,
      this.arcDepth = 34,
      this.cornerRadius = 12});
  final Color fill;
  final Color rim;
  final double arcDepth;
  final double cornerRadius;
  @override
  void paint(Canvas canvas, Size size) {
    final double w = size.width;
    final Path p = Path()
      ..moveTo(0, 40)
      ..quadraticBezierTo(0, 28, 10, 27)
      ..quadraticBezierTo(
          w / 2, 27 - 25 * arcDepth / 34, w - 10, 27)
      ..quadraticBezierTo(w, 28, w, 40)
      ..lineTo(w, 60 - cornerRadius)
      ..quadraticBezierTo(w, 60, w - cornerRadius, 60)
      ..lineTo(cornerRadius, 60)
      ..quadraticBezierTo(0, 60, 0, 60 - cornerRadius)
      ..close();
    canvas.drawPath(p, Paint()..color = fill);
    canvas.drawPath(
        p,
        Paint()
          ..color = rim
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1);
  }

  @override
  bool shouldRepaint(_PreviewArcDockPainter old) =>
      old.fill != fill ||
      old.rim != rim ||
      old.arcDepth != arcDepth ||
      old.cornerRadius != cornerRadius;
}

/// 波浪浮标 preview: wave line with a crest at the selection.
class _PreviewWaveBuoyPainter extends CustomPainter {
  const _PreviewWaveBuoyPainter(
      {required this.cx,
      required this.color,
      this.amplitude = 11,
      this.wavelength = 214});
  final double cx;
  final Color color;
  final double amplitude;
  final double wavelength;
  @override
  void paint(Canvas canvas, Size size) {
    double waveY(double x) {
      final double d = x - cx;
      return 44 -
          8 * amplitude / 11 * math.exp(-(d * d) / (2 * 30 * 30)) +
          2 *
              amplitude /
              11 *
              math.sin(x * 2 * math.pi / (wavelength * 0.647));
    }

    final Path p = Path()..moveTo(0, waveY(0));
    for (double x = 3; x <= size.width; x += 3) {
      p.lineTo(x, waveY(x));
    }
    canvas.drawPath(
        p,
        Paint()
          ..color = color.withAlpha(200)
          ..style = PaintingStyle.stroke
          ..strokeWidth = 2
          ..strokeCap = StrokeCap.round);
  }

  @override
  bool shouldRepaint(_PreviewWaveBuoyPainter old) =>
      old.cx != cx ||
      old.color != color ||
      old.amplitude != amplitude ||
      old.wavelength != wavelength;
}

/// 圆弧桥 preview: arched deck, concave arch underside.
class _PreviewCrescentPainter extends CustomPainter {
  const _PreviewCrescentPainter(
      {required this.fill,
      required this.rim,
      this.arcDepth = 30,
      this.cornerRadius = 9});

  final Color fill;
  final Color rim;
  final double arcDepth;
  final double cornerRadius;

  @override
  void paint(Canvas canvas, Size size) {
    final double w = size.width;
    const double top = 24;
    const double bottom = 60;
    // Bridge: deck arcs up over the middle, underside is a
    // concave arch — matches the shipped clipper.
    final Path p = Path()
      ..moveTo(0, top + 16)
      ..quadraticBezierTo(0, top + 8, 10, top + 7)
      ..quadraticBezierTo(
          w / 2, top + 7 - 21 * arcDepth / 30, w - 10, top + 7)
      ..quadraticBezierTo(w, top + 8, w, top + 16)
      ..lineTo(w, bottom - cornerRadius)
      ..quadraticBezierTo(
          w, bottom, w - cornerRadius, bottom)
      ..quadraticBezierTo(w / 2,
          bottom - 1 - 15 * arcDepth / 30, cornerRadius, bottom)
      ..quadraticBezierTo(0, bottom, 0, bottom - cornerRadius)
      ..close();
    canvas.drawPath(p, Paint()..color = fill);
    canvas.drawPath(
      p,
      Paint()
        ..color = rim
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1,
    );
  }

  @override
  bool shouldRepaint(_PreviewCrescentPainter old) =>
      old.fill != fill ||
      old.rim != rim ||
      old.arcDepth != arcDepth ||
      old.cornerRadius != cornerRadius;
}

/// 折扇 preview: ribs radiating from the bottom-centre
/// pivot, the sector under the selected cell lit.
class _PreviewFanPainter extends CustomPainter {
  const _PreviewFanPainter(
      {required this.cx,
      required this.rib,
      required this.lit,
      this.ribs = 13});
  final double cx;
  final Color rib;
  final Color lit;
  final int ribs;

  @override
  void paint(Canvas canvas, Size size) {
    final double w = size.width;
    final Offset pivot = Offset(w / 2, 72);
    final int ribs = this.ribs.clamp(3, 25);
    for (int i = 0; i < ribs; i++) {
      final double x = 8 + i * (w - 16) / (ribs - 1);
      final bool isLit = (x - cx).abs() < w / ribs;
      canvas.drawLine(
          pivot,
          Offset(x, 24),
          Paint()
            ..color = isLit ? lit.withAlpha(190) : rib
            ..strokeWidth = isLit ? 1.6 : 1
            ..strokeCap = StrokeCap.round);
    }
  }

  @override
  bool shouldRepaint(_PreviewFanPainter old) =>
      old.cx != cx ||
      old.rib != rib ||
      old.lit != lit ||
      old.ribs != ribs;
}

/// 垂带书签 preview: ribbon rectangle with a V notch.
class _PreviewRibbonPainter extends CustomPainter {
  const _PreviewRibbonPainter({required this.color, this.notch = 7});
  final Color color;
  final double notch;

  @override
  void paint(Canvas canvas, Size size) {
    final Path p = Path()
      ..moveTo(0, 0)
      ..lineTo(size.width, 0)
      ..lineTo(size.width, size.height)
      ..lineTo(size.width / 2, size.height - notch)
      ..lineTo(0, size.height)
      ..close();
    canvas.drawPath(p, Paint()..color = color);
  }

  @override
  bool shouldRepaint(_PreviewRibbonPainter old) =>
      old.color != color || old.notch != notch;
}

/// 折纸底栏 preview: trapezoid deck with shaded fold ends.
class _PreviewOrigamiPainter extends CustomPainter {
  const _PreviewOrigamiPainter(
      {required this.fill,
      required this.rim,
      this.foldInset = 16,
      this.cornerRadius = 11.5});
  final Color fill;
  final Color rim;
  final double foldInset;
  final double cornerRadius;

  @override
  void paint(Canvas canvas, Size size) {
    final double w = size.width;
    const double top = 26;
    const double bottom = 58;
    final Path deck = Path()
      ..moveTo(foldInset * 0.75, top + 2)
      ..lineTo(w - foldInset * 0.75, top + 2)
      ..lineTo(w, top + 14)
      ..lineTo(w - foldInset * 0.375 + cornerRadius * 0.4,
          bottom - cornerRadius * 0.55)
      ..quadraticBezierTo(w - foldInset * 0.375, bottom,
          w - foldInset * 0.375 - cornerRadius, bottom)
      ..lineTo(foldInset * 0.375 + cornerRadius, bottom)
      ..quadraticBezierTo(foldInset * 0.375, bottom,
          foldInset * 0.375 - cornerRadius * 0.4,
          bottom - cornerRadius * 0.55)
      ..lineTo(0, top + 14)
      ..close();
    canvas.drawPath(deck, Paint()..color = fill);
    final Paint fold = Paint()..color = rim.withAlpha(120);
    canvas.drawPath(
        Path()
          ..moveTo(0, top + 14)
          ..lineTo(12, top + 2)
          ..lineTo(6, bottom)
          ..close(),
        fold);
    canvas.drawPath(
        Path()
          ..moveTo(w, top + 14)
          ..lineTo(w - 12, top + 2)
          ..lineTo(w - 6, bottom)
          ..close(),
        fold);
    canvas.drawPath(
        deck,
        Paint()
          ..color = rim
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1);
  }

  @override
  bool shouldRepaint(_PreviewOrigamiPainter old) =>
      old.fill != fill ||
      old.rim != rim ||
      old.foldInset != foldInset ||
      old.cornerRadius != cornerRadius;
}

/// Mini bar outline for the shaped previews: a rounded bar
/// whose top edge either dips concavely at [cx] （凹口 deep,
/// 浮岛 shallow) or runs as a sea wave with its crest at [cx]
/// （波浪）, tapered calm at both ends.
class _PreviewBarPainter extends CustomPainter {
  const _PreviewBarPainter({
    required this.barTop,
    required this.barHeight,
    required this.cx,
    required this.fill,
    required this.rim,
    this.dipDepth = 0,
    this.wave = false,
    this.waveAmplitude = 2.5,
    this.waveLength = 44,
    this.cornerRadius = 14,
  });

  final double barTop;
  final double barHeight;
  final double cx;
  final Color fill;
  final Color rim;
  final double dipDepth;
  final bool wave;
  final double waveAmplitude;
  final double waveLength;
  final double cornerRadius;

  @override
  void paint(Canvas canvas, Size size) {
    final double w = size.width;
    final double bottom = barTop + barHeight;
    final double r = cornerRadius.clamp(0.0, 20.0).toDouble();
    final Path p = Path();
    if (wave) {
      double waveY(double x) {
        final double d = x - cx;
        final double edge = math.min(x, w - x);
        final double t = (edge / 26).clamp(0.0, 1.0).toDouble();
        final double ease = t * t * (3 - 2 * t);
        final double y = barTop +
            3 -
            3.5 * waveAmplitude / 2.5 *
                math.exp(-(d * d) / (2 * 30 * 30)) -
            waveAmplitude * math.cos(d * 2 * math.pi / waveLength);
        return barTop + 5 + (y - barTop - 5) * ease;
      }

      p.moveTo(0, waveY(0) + 12);
      p.quadraticBezierTo(0, waveY(0), 12, waveY(12));
      for (double x = 14; x < w - 12; x += 2) {
        p.lineTo(x, waveY(x));
      }
      p.quadraticBezierTo(w, waveY(w), w, waveY(w) + 12);
    } else {
      final double dcx = cx.clamp(26.0, w - 26).toDouble();
      // Same true circular-arc dip as the shipped
      // notch/float clipper, scaled to the preview: the
      // circle through the dip bottom and the rim at
      // +-reach, cradling the preview disc.
      final double reach = dipDepth + 6;
      final double arcR =
          (reach * reach + dipDepth * dipDepth) / (2 * dipDepth);
      double dipY(double x) {
        final double d = (x - dcx).abs();
        if (d >= reach) return barTop;
        return barTop +
            (dipDepth - arcR) +
            math.sqrt(math.max(0.0, arcR * arcR - d * d));
      }

      p.moveTo(0, barTop + r);
      p.quadraticBezierTo(0, barTop, r, barTop);
      for (double x = r; x < w - r; x += 2) {
        p.lineTo(x, dipY(x));
      }
      p.lineTo(w - r, barTop);
      p.quadraticBezierTo(w, barTop, w, barTop + r);
    }
    p.lineTo(w, bottom - r);
    p.quadraticBezierTo(w, bottom, w - r, bottom);
    p.lineTo(r, bottom);
    p.quadraticBezierTo(0, bottom, 0, bottom - r);
    p.close();
    canvas.drawPath(p, Paint()..color = fill);
    canvas.drawPath(
      p,
      Paint()
        ..color = rim
        ..style = PaintingStyle.stroke
        ..strokeWidth = 1,
    );
  }

  @override
  bool shouldRepaint(_PreviewBarPainter old) =>
      old.barTop != barTop ||
      old.barHeight != barHeight ||
      old.cx != cx ||
      old.fill != fill ||
      old.rim != rim ||
      old.dipDepth != dipDepth ||
      old.wave != wave ||
      old.waveAmplitude != waveAmplitude ||
      old.waveLength != waveLength ||
      old.cornerRadius != cornerRadius;
}

/// 弹线 preview: string pinned at both ends, apex under the
/// raised selected icon.
class _PreviewElasticPainter extends CustomPainter {
  const _PreviewElasticPainter(
      {required this.cx,
      required this.color,
      this.thickness = 2,
      this.dotRadius = 2.5});

  final double cx;
  final Color color;
  final double thickness;
  final double dotRadius;

  @override
  void paint(Canvas canvas, Size size) {
    const double base = 47;
    const double apex = 31;
    final Path p = Path()
      ..moveTo(8, base)
      ..quadraticBezierTo(cx * 0.55, base - 2, cx, apex)
      ..quadraticBezierTo(
          cx + (size.width - cx) * 0.45, base - 2, size.width - 8, base);
    canvas.drawPath(
      p,
      Paint()
        ..color = color
        ..style = PaintingStyle.stroke
        ..strokeWidth = thickness
        ..strokeCap = StrokeCap.round,
    );
    canvas.drawCircle(
        Offset(cx, apex), dotRadius, Paint()..color = color);
  }

  @override
  bool shouldRepaint(_PreviewElasticPainter old) =>
      old.cx != cx ||
      old.color != color ||
      old.thickness != thickness ||
      old.dotRadius != dotRadius;
}


/// 拉链 preview scene at 0.625 scale of the real bar:
/// black tape with gold stitching, bronze teeth (open
/// left of the slider, interlocked right), bronze end
/// stops, and the仿真 pull plate with frame slot,
/// recessed face, jaw slot and hanging ring. Mirrors
/// _ZipperPainter/_ZipperSliderPainter in
/// shell_glass_bar.dart; the icon/name foreground is
/// overlaid by the preview row, not painted here.
class _PreviewZipperPainter extends CustomPainter {
  const _PreviewZipperPainter(
      {required this.cx,
      this.toothPitch = 10,
      this.toothHeight = 7.6,
      this.sliderWidth = 50});
  final double cx;
  final double toothPitch;
  final double toothHeight;
  final double sliderWidth;

  static const Color _edge = Color(0xFF3A2C1B);
  static const Color _dark = Color(0xFF5C4630);
  static const Color _mid = Color(0xFF8C6F47);
  static const Color _light = Color(0xFFD9BC8A);
  static const Color _pale = Color(0xFFF0DDB4);
  static const Color _gun = Color(0xFF45413B);

  @override
  void paint(Canvas canvas, Size size) {
    const double midY = 42.5; // face top 20 + 36*0.625
    final double left = 6;
    final double right = size.width - 6;
    final double pw = sliderWidth * 1.1;
    final double plateLeft =
        (cx - pw / 2).clamp(2.0, size.width - pw - 2).toDouble();
    double openAt(double x) => x < plateLeft + 3
        ? ((plateLeft + 3 - x) / 40).clamp(0.0, 1.0) * 1.25
        : 0;
    // Tape + stitching (half-height 5 = 8*0.625; lower
    // outer edge peaks at 48.75, above the 49.5 labels).
    for (final double sign in <double>[-1, 1]) {
      final Path path = Path();
      for (double x = left; x <= right; x += 6) {
        final double y = midY + sign * (2.5 + openAt(x));
        if (x == left) {
          path.moveTo(x, y);
        } else {
          path.lineTo(x, y);
        }
      }
      for (double x = right; x >= left; x -= 6) {
        path.lineTo(x, midY + sign * (5 + openAt(x)));
      }
      path.close();
      canvas.drawPath(
          path, Paint()..color = const Color(0xFF17181C).withAlpha(235));
      canvas.save();
      canvas.clipPath(path);
      final Paint weave = Paint()
        ..color = Colors.white.withAlpha(16)
        ..strokeWidth = 0.8;
      for (double x = left - 10; x < right + 10; x += 3) {
        canvas.drawLine(Offset(x, midY + sign * 1),
            Offset(x + 5, midY + sign * 6), weave);
        canvas.drawLine(Offset(x + 5, midY + sign * 1),
            Offset(x, midY + sign * 6), weave);
      }
      canvas.restore();
      final Paint stitch = Paint()
        ..color = const Color(0xFFC9A25F).withAlpha(215)
        ..strokeWidth = 1
        ..strokeCap = StrokeCap.round;
      for (double x = left + 2; x < right - 3; x += 6) {
        canvas.drawLine(
            Offset(x, midY + sign * (3.75 + openAt(x))),
            Offset(x + 3, midY + sign * (3.75 + openAt(x + 3))),
            stitch);
      }
    }
    // Bronze teeth, half-pitch offset rows.
    final double hs = toothHeight / 7.6;
    final double ws = toothPitch / 10;
    void tooth(double xc, double s) {
      final double open = openAt(xc);
      final double neckY = midY - s * 3.9 * hs - s * open;
      final double headY = midY + s * 0.9 * hs - s * open;
      final Path body = Path()
        ..moveTo(xc - 1.5 * ws, neckY)
        ..lineTo(xc + 1.5 * ws, neckY)
        ..lineTo(xc + 2.4 * ws, headY - s * 1.8 * hs)
        ..quadraticBezierTo(
            xc + 2.4 * ws, headY, xc + 1.1 * ws, headY)
        ..lineTo(xc - 1.1 * ws, headY)
        ..quadraticBezierTo(
            xc - 2.4 * ws, headY, xc - 2.4 * ws, headY - s * 1.8 * hs)
        ..close();
      canvas.drawPath(body.shift(const Offset(0, 0.7)),
          Paint()..color = Colors.black.withAlpha(85));
      canvas.drawPath(
          body,
          Paint()
            ..shader = const LinearGradient(
              begin: Alignment.centerLeft,
              end: Alignment.centerRight,
              colors: [_light, _mid, _dark],
            ).createShader(Rect.fromLTWH(
                xc - 2.4 * ws, midY - 4 * hs, 4.8 * ws, 8 * hs)));
      canvas.drawLine(
          Offset(xc - 1.5 * ws, headY - s * 0.8 * hs),
          Offset(xc + 0.4 * ws, headY - s * 0.8 * hs),
          Paint()
            ..color = _pale.withAlpha(215)
            ..strokeWidth = 1
            ..strokeCap = StrokeCap.round);
    }

    final double pitch = toothPitch * 0.625;
    for (double x = left + pitch * 0.8; x < right - 3; x += pitch) {
      tooth(x, 1);
      if (x + pitch / 2 < right - 3) tooth(x + pitch / 2, -1);
    }
    for (final double x in <double>[left, right - 4.5]) {
      final double open = openAt(x + 2);
      final RRect stop = RRect.fromRectAndRadius(
          Rect.fromLTWH(x, midY - 4.4 - open, 4.5, 8.8 + 2 * open),
          const Radius.circular(1.2));
      canvas.drawRRect(
          stop,
          Paint()
            ..shader = const LinearGradient(
              begin: Alignment.centerLeft,
              end: Alignment.centerRight,
              colors: [_light, _mid, _edge],
            ).createShader(stop.outerRect));
    }
    // Pull plate lying horizontal: pw wide (sliderWidth
    // scaled like the bar's length), 29 tall at top 28,
    // centred on the track (midY 42.5); neck + frame slot
    // + ring at the right end, jaw mouth at the left.
    const double plateTop = 28;
    const double plateH = 29;
    Path plate(double inset) {
      final double left = plateLeft + 0.6 + inset;
      final double top = plateTop + 1.9 + inset;
      final double bottom = plateTop + plateH - 1.9 - inset;
      final double shoulderX = plateLeft + pw - 13.8 - inset;
      final double neckX = plateLeft + pw - 5.6 - inset;
      final double neckTop = midY - 6.3 + inset * 0.6;
      final double neckBottom = midY + 6.3 - inset * 0.6;
      return Path()
        ..moveTo(left + 5.6, top)
        ..lineTo(shoulderX - 3.8, top)
        ..cubicTo(shoulderX + 2.5, top, neckX - 2.5,
            neckTop - 1.9, neckX, neckTop)
        ..lineTo(neckX, neckBottom)
        ..cubicTo(neckX - 2.5, neckBottom + 1.9,
            shoulderX + 2.5, bottom, shoulderX - 3.8, bottom)
        ..lineTo(left + 5.6, bottom)
        ..quadraticBezierTo(left, bottom, left, bottom - 5.6)
        ..lineTo(left, top + 5.6)
        ..quadraticBezierTo(left, top, left + 5.6, top)
        ..close();
    }

    final Path body = plate(0);
    final RRect slot = RRect.fromRectAndRadius(
        Rect.fromCenter(
            center: Offset(plateLeft + pw - 8.4, midY),
            width: 3.1,
            height: 9.4),
        const Radius.circular(1.55));
    final Path punched = Path.combine(
        PathOperation.difference, body, Path()..addRRect(slot));
    canvas.drawShadow(punched, Colors.black.withAlpha(110), 5, false);
    canvas.drawPath(
        punched,
        Paint()
          ..shader = const LinearGradient(
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
            colors: [_light, _mid, _dark, _gun],
            stops: [0, 0.34, 0.72, 1],
          ).createShader(
              Rect.fromLTWH(plateLeft, plateTop, pw, plateH)));
    canvas.save();
    canvas.clipPath(punched);
    canvas.drawRect(
        Rect.fromLTWH(plateLeft, plateTop, pw, plateH),
        Paint()
          ..shader = LinearGradient(
            begin: Alignment.centerLeft,
            end: Alignment.centerRight,
            colors: [
              Colors.black.withAlpha(56),
              Colors.white.withAlpha(41),
              Colors.white.withAlpha(0),
              Colors.black.withAlpha(66),
            ],
            stops: const [0, 0.3, 0.62, 1],
          ).createShader(
              Rect.fromLTWH(plateLeft, plateTop, pw, plateH)));
    canvas.restore();
    final RRect recess = RRect.fromRectAndRadius(
        Rect.fromLTRB(plateLeft + 3.8, plateTop + 4.7,
            plateLeft + pw - 15.6, plateTop + plateH - 4.7),
        const Radius.circular(5));
    canvas.drawRRect(
        recess,
        Paint()
          ..shader = const LinearGradient(
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
            colors: [
              Color(0xFF4A3823),
              Color(0xFF654E31),
              Color(0xFF3E2F1E),
            ],
          ).createShader(recess.outerRect));
    canvas.drawRRect(
        recess,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 0.8
          ..color = _edge.withAlpha(215));
    // Jaw mouth at the left end + pale lip.
    canvas.drawRRect(
        RRect.fromRectAndRadius(
            Rect.fromCenter(
                center: Offset(plateLeft + 2.6, midY),
                width: 2,
                height: plateH * 0.52),
            const Radius.circular(1)),
        Paint()..color = const Color(0xFF1D150C));
    canvas.drawLine(
        Offset(plateLeft + 4.4, midY - plateH * 0.26),
        Offset(plateLeft + 4.4, midY + plateH * 0.26),
        Paint()
          ..color = _pale.withAlpha(180)
          ..strokeWidth = 0.8
          ..strokeCap = StrokeCap.round);
    canvas.drawPath(
        body,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 0.9
          ..color = _edge.withAlpha(230));
    canvas.drawRRect(
        slot,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 0.9
          ..color = _edge.withAlpha(230));
    // Connector + ring on the right, inside the plate
    // envelope (right edge plateLeft+pw-0.3).
    canvas.drawRect(
        Rect.fromLTWH(plateLeft + pw - 9.4, midY - 1.9, 4.4, 3.8),
        Paint()..color = _dark);
    final Offset ringCentre = Offset(plateLeft + pw - 4.7, midY);
    canvas.drawCircle(
        ringCentre + const Offset(0, 0.9),
        3.5,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 2.1
          ..color = Colors.black.withAlpha(70));
    canvas.drawCircle(
        ringCentre,
        3.5,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 2.1
          ..shader = const LinearGradient(
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
            colors: [_pale, _mid, _edge],
          ).createShader(
              Rect.fromCircle(center: ringCentre, radius: 4.6)));
  }

  @override
  bool shouldRepaint(_PreviewZipperPainter old) =>
      old.cx != cx ||
      old.toothPitch != toothPitch ||
      old.toothHeight != toothHeight ||
      old.sliderWidth != sliderWidth;
}

/// The current-style summary row: «preset · 浅色/深色 · n 项» +
/// 展开. Expanding lists the visible nav items and the current
/// theme (and whether that theme declares its own style).
class _SummaryRow extends StatelessWidget {
  const _SummaryRow({
    required this.style,
    required this.defName,
    required this.themeEntry,
    required this.dark,
    required this.items,
    required this.expanded,
    required this.onToggle,
  });

  final BottomNavStyle style;
  final String defName;
  final HomeThemeEntry themeEntry;
  final bool dark;
  final List<B11NavItem> items;
  final bool expanded;
  final VoidCallback onToggle;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final String summary = items.isEmpty
        ? '$defName · ${dark ? '深色' : '浅色'}'
        : '$defName · ${dark ? '深色' : '浅色'} · ${items.length} 项';
    return GlassSurface(
      borderRadius: BorderRadius.circular(16),
      child: Material(
        color: Colors.transparent,
        borderRadius: BorderRadius.circular(16),
        child: InkWell(
          onTap: onToggle,
          borderRadius: BorderRadius.circular(16),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Row(
                  children: [
                    Icon(
                      Icons.visibility_outlined,
                      color: scheme.primary,
                      size: 22,
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        summary,
                        style: const TextStyle(fontSize: 16),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                    Text(
                      expanded ? '收起' : '展开',
                      style: TextStyle(
                        color: scheme.primary,
                        fontSize: 14,
                      ),
                    ),
                    const SizedBox(width: 4),
                    Icon(
                      expanded
                          ? Icons.expand_less
                          : Icons.expand_more,
                      color: scheme.primary,
                      size: 20,
                    ),
                  ],
                ),
                if (expanded) ...[
                  const SizedBox(height: 12),
                  const Divider(height: 1),
                  const SizedBox(height: 8),
                  for (final B11NavItem item in items)
                    Padding(
                      padding: const EdgeInsets.symmetric(vertical: 4),
                      child: Row(
                        children: [
                          Icon(
                            uiStyleTabIcon(item.token, uiStyle.value),
                            size: 18,
                            color: scheme.onSurfaceVariant,
                          ),
                          const SizedBox(width: 12),
                          Text(
                            item.label,
                            style: const TextStyle(fontSize: 15),
                          ),
                        ],
                      ),
                    ),
                  const SizedBox(height: 8),
                  const Divider(height: 1),
                  const SizedBox(height: 8),
                  Text(
                    themeEntry.declaredBarId == null
                        ? '当前主题：${themeEntry.name}（未声明导航样式）'
                        : '当前主题：${themeEntry.name}（自带${bottomNavStyleController.defById(themeEntry.declaredBarId)?.name ?? themeEntry.barStyle?.displayName ?? themeEntry.declaredBarId}）',
                    style: TextStyle(
                      color: scheme.onSurfaceVariant,
                      fontSize: 13,
                    ),
                  ),
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }
}


/// 代码编辑器： one preset definition as JSON text. The preview
/// follows the draft as it parses; syntax/validation errors
/// show their reason inline and block saving (never crash,
/// never half-save). Builtin definitions open read-as-template:
/// saving one requires changing its id, which saves a copy.
class _PresetCodeEditorPage extends StatefulWidget {
  const _PresetCodeEditorPage({
    required this.initial,
    required this.selectOnSave,
  });

  final BottomNavPresetDef initial;

  /// New/copied presets select themselves on save; editing an
  /// existing one only updates its definition (the live bar
  /// follows at once when it is the effective preset).
  final bool selectOnSave;

  @override
  State<_PresetCodeEditorPage> createState() =>
      _PresetCodeEditorPageState();
}

class _PresetCodeEditorPageState extends State<_PresetCodeEditorPage> {
  late final TextEditingController _text;
  BottomNavPresetDef? _draft;
  String? _error;

  /// Fine params the draft had clamped into range on parse
  /// (shown under the preview; saving stores the clamped
  /// values, the bar never sees the out-of-range ones).
  List<String> _clampNotes = const <String>[];
  bool _saving = false;

  /// Preview scene: 首/中/末 selection + 6/7 cells, so end
  /// shrinkage and 7-cell crowding show before saving.
  int _previewSel = 2;
  int _previewCount = 6;

  @override
  void initState() {
    super.initState();
    _text = TextEditingController(
      text: const JsonEncoder.withIndent('  ')
          .convert(widget.initial.toJson()),
    );
    _draft = widget.initial;
    // Say why 保存 is disabled from the first frame, not only
    // after the first edit triggers a reparse.
    _error = widget.initial.isBuiltin
        ? '这是本体预设 id，保存前请把 id 改成新名字（存为副本）'
        : null;
    // Known-kind draw / custom limits are stated from the
    // first frame, not only after an edit reparses.
    _clampNotes = bottomNavPresetNormalizationNotes(
        widget.initial.toJson());
    _text.addListener(_reparse);
  }

  @override
  void dispose() {
    _text.dispose();
    super.dispose();
  }

  void _reparse() {
    try {
      final String cleaned = _text.text.trimLeft();
      final Object? raw = jsonDecode(cleaned.startsWith('\uFEFF')
          ? cleaned.substring(1)
          : cleaned);
      final BottomNavPresetDef def =
          BottomNavPresetDef.parse(raw, where: '定义');
      final Object? rawParams =
          raw is Map ? raw['params'] : null;
      setState(() {
        _draft = def;
        _clampNotes = <String>[
          ...bottomNavParamClampNotes(
              def.kind,
              rawParams is Map
                  ? rawParams.cast<dynamic, dynamic>()
                  : null),
          ...bottomNavPresetNormalizationNotes(raw),
        ];
        _error = def.isBuiltin
            ? '这是本体预设 id，保存前请把 id 改成新名字（存为副本）'
            : null;
      });
    } on FormatException catch (e) {
      setState(() {
        _draft = null;
        _clampNotes = const <String>[];
        _error = e.message;
      });
    }
  }

  Future<void> _save() async {
    final BottomNavPresetDef? def = _draft;
    if (def == null || def.isBuiltin || _saving) return;
    setState(() => _saving = true);
    // Saving an edit never changes selection priority: when
    // the edited preset is the effective one (manual pick or
    // theme declaration) savePreset's recompute already
    // follows the new definition in place, and re-picking it
    // manually would silently demote a declaring theme.
    // Only the 新建/复制 entry points select on save.
    final bool idChanged = def.id != widget.initial.id;
    if (idChanged &&
        bottomNavStyleController.defById(def.id) != null) {
      final BottomNavPresetDef existing =
          bottomNavStyleController.defById(def.id)!;
      final bool? overwrite = await showDialog<bool>(
        context: context,
        builder: (BuildContext context) => AlertDialog(
          title: const Text('覆盖已有预设？'),
          content: Text('id「${def.id}」已被「${existing.name}」占用，'
              '保存会覆盖它的定义。'),
          actions: <Widget>[
            TextButton(
              onPressed: () => Navigator.of(context).pop(false),
              child: const Text('取消'),
            ),
            TextButton(
              onPressed: () => Navigator.of(context).pop(true),
              child: const Text('覆盖保存'),
            ),
          ],
        ),
      );
      if (overwrite != true) {
        if (mounted) setState(() => _saving = false);
        return;
      }
    }
    final bool ok = await bottomNavStyleController.savePreset(def);
    if (!mounted) return;
    if (ok && widget.selectOnSave) {
      await bottomNavStyleController.pickManualDef(def);
    }
    if (!mounted) return;
    final String drawNote = def.drawIgnoredBad
        ? '；draw 已损坏已忽略，按专用画法渲染'
        : def.kind != 'custom' && def.draw != null
            ? '；draw 绘图指令已被忽略，按 kind 专用画法渲染'
                '（改细参数/spec 才生效）'
            : '';
    ScaffoldMessenger.of(context).showSnackBar(SnackBar(
        content: Text(!ok
            ? '保存失败：本体预设不可覆盖，或已达预设上限 '
                '$maxBottomNavPresets 个（先删除一些副本）'
            : idChanged && !widget.selectOnSave
                ? '已保存副本「${def.name}」，未自动选中，点卡片可切换$drawNote'
                : '已保存「${def.name}」$drawNote')));
    Navigator.of(context).pop();
  }

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final BottomNavPresetDef? draft = _draft;
    return Scaffold(
      appBar: AppBar(
        backgroundColor: Colors.transparent,
        flexibleSpace: const GlassSurface(
          keepBlurWhileScrolling: true,
          showRim: false,
          child: SizedBox.expand(),
        ),
        title: Text('代码编辑 · ${widget.initial.name}'),
        actions: <Widget>[
          TextButton(
            onPressed:
                (draft == null || draft.isBuiltin || _saving)
                    ? null
                    : _save,
            child: Text(_saving ? '保存中…' : '保存'),
          ),
        ],
      ),
      body: Padding(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (draft != null)
              GlassSurface(
                borderRadius: BorderRadius.circular(16),
                child: Padding(
                  padding: const EdgeInsets.all(12),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      _StylePreview(
                          def: draft,
                          dark: uiConfig.value.darkMode,
                          selectedIndex: _previewSel,
                          itemCount: _previewCount),
                      const SizedBox(height: 4),
                      Wrap(
                        spacing: 8,
                        children: [
                          for (final (String, int) option
                              in <(String, int)>[
                            ('首格', 0),
                            ('中格', _previewCount == 7 ? 3 : 2),
                            ('末格', _previewCount - 1),
                          ])
                            ChoiceChip(
                              label: Text(option.$1),
                              selected: _previewSel == option.$2,
                              onSelected: (_) => setState(
                                  () => _previewSel = option.$2),
                            ),
                          for (final int n in <int>[6, 7])
                            ChoiceChip(
                              label: Text('$n 格'),
                              selected: _previewCount == n,
                              onSelected: (_) => setState(() {
                                _previewCount = n;
                                if (_previewSel >= n) {
                                  _previewSel = n - 1;
                                }
                              }),
                            ),
                        ],
                      ),
                      const SizedBox(height: 6),
                      Text(
                        '${draft.name} · kind=${draft.kind} · '
                        '栏高 ${draft.spec.barHeight.toStringAsFixed(0)} · '
                        '图标 ${draft.spec.iconSize.toStringAsFixed(0)} · '
                        'shape=${draft.spec.shape.name}',
                        style: TextStyle(
                            color: scheme.onSurfaceVariant,
                            fontSize: 13),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        '细参数：${<String>[
                          for (final BottomNavParamDef pd
                              in bottomNavParamsForKind(
                                  draft.kind))
                            '${pd.label} ${draft.params[pd.key]}'
                                '（${pd.min}-${pd.max}）',
                        ].join(' · ')}',
                        style: TextStyle(
                            color: scheme.onSurfaceVariant,
                            fontSize: 12),
                      ),
                      // Saturation is stated, never silent: values
                      // past the geometry clamp say so here.
                      for (final String note
                          in bottomNavParamSaturationNotes(
                              draft.kind, draft.params)) ...[
                        const SizedBox(height: 2),
                        Text(
                          note,
                          style: TextStyle(
                              color: scheme.onSurfaceVariant,
                              fontSize: 12),
                        ),
                      ],
                      if (_clampNotes.isNotEmpty) ...[
                        const SizedBox(height: 2),
                        Text(
                          _clampNotes.join('；'),
                          style: TextStyle(
                              color: scheme.error, fontSize: 12),
                        ),
                      ],
                    ],
                  ),
                ),
              ),
            if (_error != null) ...[
              const SizedBox(height: 10),
              Text(
                _error!,
                style: TextStyle(color: scheme.error, fontSize: 14),
              ),
            ],
            const SizedBox(height: 12),
            Expanded(
              child: TextField(
                controller: _text,
                maxLines: null,
                expands: true,
                textAlignVertical: TextAlignVertical.top,
                style: const TextStyle(
                    fontFamily: 'monospace', fontSize: 13),
                decoration: const InputDecoration(
                  border: OutlineInputBorder(),
                  hintText: '预设定义 JSON',
                ),
              ),
            ),
            const SizedBox(height: 8),
            Text(
              'kind 是渲染形态（zipper 拉链仿真、wave 波浪、cardFan 卡片扇、'
              'magnetTrack 磁吸、arcDock 弧形、doubleDrawer 双层、'
              'minimalTicks 刻度、capsuleStagger 错落胶囊等）；'
              'spec 改栏高/图标/标签/选中/玻璃/宽度；params 是该形态的'
              '细参数（齿距/齿高、波幅/波长、倾斜、弧深、胶囊宽高、'
              '圆钮直径、圆角、间距等，上方预览随草稿同步），保存即'
              '生效。细参数超出范围会自动夹取并在上方说明；删掉某项'
              '恢复默认值，未知键（顶层/spec/params）原样保留。'
              'shape 与 kind 不一致时按 kind 归一（改形态请改 kind）；'
              'labelMode=none 时饰件与预览都不显名称。'
              '已知形态改 draw 不会变样（专用画法以 kind+细参数为准，保存时会提示）；'
              'kind=custom 绘图指令兜底只画横栏，做不了分离按钮/侧边竖坞。'
              '同 id 保存会覆盖已导入的同名预设，保存不改变'
              '手动选择与主题声明的优先级；改 id 存为副本、'
              '不自动选中。',
              style: TextStyle(
                  color: scheme.onSurfaceVariant, fontSize: 12),
            ),
          ],
        ),
      ),
    );
  }
}
