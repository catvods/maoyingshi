import 'dart:async' show unawaited;

import 'package:flutter/services.dart' show PlatformException;
import 'package:material_ui/material_ui.dart';

import 'home_theme.dart';
import 'theme_code_editor_page.dart';
import 'theme_design.dart';
import 'ui_glass.dart';

/// The home theme source editor: a full-screen monospace source
/// box with an editable display name, reached from the theme
/// library — 编辑 on an imported theme, 编辑副本 on a built-in one,
/// and as the paste-import surface. Saving always lands in "我的"
/// through the same host import path a picked file takes (same
/// validation, same md5-id storage); a built-in is never
/// overwritten, and editing an imported theme replaces its file
/// with the new save (the old md5 file is removed once the new one
/// is stored). Before saving, the source must parse with the very
/// RFW parser the home bridge runs on every theme, so a broken edit
/// is refused here instead of failing on the home screen.
///
/// Pops with the saved [HomeThemeEntry], or null when backed out.
class HomeThemeEditorPage extends StatefulWidget {
  const HomeThemeEditorPage({
    super.key,
    required this.title,
    this.entry,
    this.editingId,
    this.startEmpty = false,
  });

  final String title;

  /// The theme whose source loads into the editor (a built-in for
  /// 编辑副本， the theme itself for 编辑）; null for paste-import.
  final HomeThemeEntry? entry;

  /// The imported theme being edited, whose stored file this save
  /// supersedes; null when the save is a fresh user theme.
  final String? editingId;

  /// Paste-import: start from an empty source box instead of
  /// loading [entry]'s source.
  final bool startEmpty;

  @override
  State<HomeThemeEditorPage> createState() => _HomeThemeEditorPageState();
}

class _HomeThemeEditorPageState extends State<HomeThemeEditorPage> {
  final TextEditingController _nameController = TextEditingController();
  final ThemeSourceEditingController _sourceController =
      ThemeSourceEditingController();
  final GlobalKey<ThemeCodeEditorState> _editorKey =
      GlobalKey<ThemeCodeEditorState>();
  bool _loading = false;
  bool _saving = false;

  /// Last preview signature (meta colours + display name), so
  /// typing in the source body does not rebuild the page on
  /// every keystroke — only a meta/name change repaints the
  /// preview band.
  String _previewSignature = '';
  bool _ready = false;

  void _onTextChanged() {
    final ThemeDesignParams? params =
        ThemeDesignParams.fromSource(_sourceController.text);
    final String signature =
        '${params?.accent}|${params?.backgroundColors}|${_nameController.text}';
    if (signature == _previewSignature) return;
    _previewSignature = signature;
    // The initial name fill happens inside initState; the first
    // build already shows it, no setState needed (or wanted).
    if (_ready && mounted) setState(() {});
  }

  @override
  void initState() {
    super.initState();
    _nameController.addListener(_onTextChanged);
    _sourceController.addListener(_onTextChanged);
    final HomeThemeEntry? entry = widget.entry;
    if (entry != null) {
      _nameController.text =
          widget.editingId != null ? entry.name : '${entry.name} 副本';
      if (!widget.startEmpty) {
        _loading = true;
        unawaited(_loadSource(entry.id));
      }
    }
    _ready = true;
  }

  @override
  void dispose() {
    _nameController.removeListener(_onTextChanged);
    _sourceController.removeListener(_onTextChanged);
    _nameController.dispose();
    _sourceController.dispose();
    super.dispose();
  }

  Future<void> _loadSource(String id) async {
    try {
      final String text = await loadThemeText(id);
      if (!mounted) return;
      _sourceController.text = text;
    } catch (_) {
      if (mounted) _showError('主题源码读取失败');
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  void _showError(String message) {
    if (!mounted) return;
    ScaffoldMessenger.of(context)
        .showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> _save() async {
    if (_saving || _loading) return;
    String text = _sourceController.text;
    if (text.trim().isEmpty) {
      _showError('请先填写或粘贴主题源码');
      return;
    }
    // The same parser themed_home runs on every theme load, plus
    // the bridge/host checks: if it cannot read the source, the
    // home screen could not either. The error names its line and
    // the editor jumps to it; nothing is saved.
    final ThemeSourceError? error = validateThemeSource(text);
    if (error != null) {
      _showError('源码第 ${error.line} 行有误，未保存：${error.message}');
      _editorKey.currentState?.revealLine(error.line);
      return;
    }
    final String name = _nameController.text.trim();
    if (name.isNotEmpty) text = rewriteThemeDisplayName(text, name);
    setState(() => _saving = true);
    try {
      final HomeThemeEntry? entry = await importUserThemeText(text);
      if (entry == null) {
        _showError('保存失败');
        return;
      }
      // Editing an imported theme: the save stored a new md5 file,
      // so drop the superseded one (re-pointing the selection first
      // when the edited theme is the active one).
      final String? oldId = widget.editingId;
      if (oldId != null && oldId != entry.id) {
        if (homeThemeId.value == oldId) await setHomeThemeId(entry.id);
        await deleteUserTheme(oldId);
      }
      if (mounted) Navigator.of(context).pop(entry);
    } on PlatformException catch (e) {
      _showError(e.message ?? '保存失败');
    } catch (_) {
      _showError('保存失败');
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  /// Live preview of the leecat meta header: the home background
  /// gradient (top to bottom, as the design layer paints it)
  /// with the display name paired against the colour under it
  /// and the accent as a dot. This editor used to save blind —
  /// the hint promised the bar colour follows the accent, but
  /// nothing showed the palette until the theme was applied.
  /// No meta header (PeekPro-style sources) or no colours in it:
  /// no band, the editor is exactly as before.
  Widget _previewBand(ColorScheme scheme) {
    final ThemeDesignParams? params =
        ThemeDesignParams.fromSource(_sourceController.text);
    if (params == null ||
        (params.accent == null && params.backgroundColors.isEmpty)) {
      return const SizedBox.shrink();
    }
    final List<Color> backgrounds = params.backgroundColors.isEmpty
        ? <Color>[scheme.surfaceContainerHighest]
        : params.backgroundColors;
    final String name = _nameController.text.trim().isNotEmpty
        ? _nameController.text.trim()
        : (params.name ?? '');
    final Color nameText = backgrounds.last.computeLuminance() > 0.18
        ? const Color(0xFF1B1B1F)
        : Colors.white;
    return Padding(
      padding: const EdgeInsets.only(top: 12),
      child: Container(
        height: 56,
        width: double.infinity,
        decoration: BoxDecoration(
          borderRadius: BorderRadius.circular(12),
          border: Border.all(color: scheme.outlineVariant),
          gradient: backgrounds.length == 1
              ? null
              : LinearGradient(
                  begin: Alignment.topCenter,
                  end: Alignment.bottomCenter,
                  colors: backgrounds,
                ),
          color: backgrounds.length == 1 ? backgrounds.first : null,
        ),
        padding: const EdgeInsets.symmetric(horizontal: 12),
        child: Row(
          children: <Widget>[
            Expanded(
              child: Text(
                name,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(
                  color: nameText,
                  fontSize: 15,
                  fontWeight: FontWeight.w700,
                ),
              ),
            ),
            if (params.accent != null)
              Container(
                width: 22,
                height: 22,
                decoration: BoxDecoration(
                  color: params.accent,
                  shape: BoxShape.circle,
                  border: Border.all(color: scheme.outlineVariant),
                ),
              ),
          ],
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return Scaffold(
      appBar: AppBar(
        backgroundColor: Colors.transparent,
        flexibleSpace: const GlassSurface(
          keepBlurWhileScrolling: true,
          child: SizedBox.expand(),
        ),
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          onPressed: () => Navigator.of(context).pop(),
        ),
        title: Text(widget.title),
        actions: <Widget>[
          TextButton(
            onPressed: (_saving || _loading) ? null : _save,
            child: Text(_saving ? '保存中…' : '保存'),
          ),
        ],
      ),
      body: _loading
          ? const Center(child: CircularProgressIndicator())
          : Padding(
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 16),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  TextField(
                    controller: _nameController,
                    decoration: InputDecoration(
                      labelText: '主题名',
                      hintText: '保存后显示在主题库里',
                      border: glassInputBorder(context),
                    ),
                  ),
                  _previewBand(scheme),
                  const SizedBox(height: 12),
                  Expanded(
                    child: ThemeCodeEditor(
                      key: _editorKey,
                      controller: _sourceController,
                      hintText: '粘贴或编辑 .lzt / .rfwtxt 主题源码（RFW 文本）',
                    ),
                  ),
                  const SizedBox(height: 8),
                  Text(
                    '保存为「我的主题」，不会覆盖原主题；改 leecat 头里的 accent 等元数据，上方预览与底栏配色会跟着变。保存前会校验语法，有误定位到行且不保存。',
                    style: TextStyle(
                      fontSize: 12,
                      height: 1.4,
                      color: scheme.onSurfaceVariant,
                    ),
                  ),
                  // Clearance so the last source lines stay reachable
                  // above the resident glass bottom bar.
                  const SizedBox(height: 84),
                ],
              ),
            ),
    );
  }
}
