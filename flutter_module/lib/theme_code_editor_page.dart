import 'dart:async' show Timer, unawaited;

import 'package:material_ui/material_ui.dart';
import 'package:rfw/formats.dart' show parseLibraryFile;

import 'color_picker.dart';
import 'merged_theme.dart';
import 'ui_glass.dart';
import 'ui_style.dart';

/// The theme code editors: [ThemeDefinitionCodeEditorPage] edits
/// the WHOLE theme definition (structured JSON for palette /
/// components / card / chip / font / fine-tune / structure, plus
/// the raw RFW source segment) from the parametric editor's
/// top-level 代码编辑 entry, and [ThemeCodeEditorPage] edits one
/// RFW source, shared by the library's source editor （编辑 / 编辑副本 / 粘贴
/// 源码）. Monospace, line numbers aligned to the soft-wrapped
/// lines, syntax colours from the live theme scheme (keywords /
/// strings / numbers / comments), find & replace, and validation
/// with the offending line before anything is handed back — the
/// same RFW parser the home bridge runs, plus the checks the
/// bridge/host would otherwise fail on later (missing
/// `widget root`, an import the bridge does not provide, the
/// host's size cap), so bad code is refused here instead of
/// breaking the home screen.
///
/// Performance shape: highlighting is cached per text and switched
/// off past [_highlightLimit] characters (the field stays plain
/// monospace); line-number heights are measured with a
/// [TextPainter] per logical line, debounced while typing, and
/// fall back to one row per line past the same limit. The host
/// cap ([maxThemeSourceLength]) is the hard save limit either way.

/// The host's stored-theme size cap (MAX_THEME_BYTES in
/// C1ScreenActivity, compared against the text length there).
const int maxThemeSourceLength = 512 * 1024;

/// Past this many characters the editor stops highlighting and
/// measuring wrapped line heights; editing itself is unaffected.
const int _highlightLimit = 120 * 1024;

const double _codeFontSize = 12.5;
const double _codeLineHeight = 1.45;
const double _codeLinePx = _codeFontSize * _codeLineHeight;
const TextStyle _codeStyle = TextStyle(
  fontFamily: 'monospace',
  fontSize: _codeFontSize,
  height: _codeLineHeight,
);

/// One validation failure: a readable [message] and the 1-based
/// [line] it points at.
class ThemeSourceError {
  const ThemeSourceError(this.message, this.line);

  final String message;
  final int line;
}

/// Blanks out string literals and `//` comments, preserving every
/// offset and newline, so structural checks (brackets, imports,
/// `widget root`) never match inside them.
String _maskSource(String text) {
  final StringBuffer out = StringBuffer();
  bool inString = false;
  bool inComment = false;
  for (int i = 0; i < text.length; i++) {
    final String ch = text[i];
    final String next = i + 1 < text.length ? text[i + 1] : '';
    if (inComment) {
      if (ch == '\n') {
        inComment = false;
        out.write(ch);
      } else {
        out.write(' ');
      }
    } else if (inString) {
      if (ch == '\\' && next.isNotEmpty && next != '\n') {
        out.write('  ');
        i++;
      } else if (ch == '"' || ch == '\n') {
        inString = false;
        out.write(ch == '\n' ? ch : ' ');
      } else {
        out.write(' ');
      }
    } else if (ch == '/' && next == '/') {
      inComment = true;
      out.write('  ');
      i++;
    } else if (ch == '"') {
      inString = true;
      out.write(' ');
    } else {
      out.write(ch);
    }
  }
  return out.toString();
}

int _lineAt(String text, int offset) {
  int line = 1;
  final int end = offset.clamp(0, text.length).toInt();
  for (int i = 0; i < end; i++) {
    if (text[i] == '\n') line++;
  }
  return line;
}

/// Bracket balance over the masked source; the first mismatch or
/// the innermost unclosed opener, with its line.
ThemeSourceError? _bracketError(String masked) {
  const Map<String, String> pairs = <String, String>{
    '(': ')',
    '[': ']',
    '{': '}',
  };
  final List<(String, int)> stack = <(String, int)>[];
  int line = 1;
  for (int i = 0; i < masked.length; i++) {
    final String ch = masked[i];
    if (ch == '\n') {
      line++;
    } else if (pairs.containsKey(ch)) {
      stack.add((ch, line));
    } else if (pairs.containsValue(ch)) {
      if (stack.isEmpty) {
        return ThemeSourceError('多了一个没有配对的「$ch」', line);
      }
      final (String open, int openLine) = stack.last;
      if (pairs[open] != ch) {
        return ThemeSourceError(
            '「$ch」与第 $openLine 行的「$open」不配对', line);
      }
      stack.removeLast();
    }
  }
  if (stack.isNotEmpty) {
    final (String open, int openLine) = stack.last;
    return ThemeSourceError('第 $openLine 行的「$open」没有闭合', openLine);
  }
  return null;
}

/// Validates theme RFW source the way saving/applying will need
/// it. Returns null when the source is good, else the first
/// failure with its line. Nothing is saved by callers on error.
ThemeSourceError? validateThemeSource(String text) {
  if (text.trim().isEmpty) {
    return const ThemeSourceError('源码是空的', 1);
  }
  if (text.length > maxThemeSourceLength) {
    return const ThemeSourceError(
        '源码太长（上限 512K 字，宿主存不下）', 1);
  }
  // An unterminated string would mask the rest of its line and
  // confuse every check below; name it directly.
  final List<String> lines = text.split('\n');
  for (int i = 0; i < lines.length; i++) {
    final String line = lines[i];
    bool inString = false;
    bool inComment = false;
    for (int j = 0; j < line.length; j++) {
      final String ch = line[j];
      if (inComment) break;
      if (inString) {
        if (ch == '\\') {
          j++;
        } else if (ch == '"') {
          inString = false;
        }
      } else if (ch == '/' && j + 1 < line.length && line[j + 1] == '/') {
        inComment = true;
      } else if (ch == '"') {
        inString = true;
      }
    }
    if (inString) {
      return ThemeSourceError('这一行的字符串没有闭合（少了结尾的引号）', i + 1);
    }
  }
  final String masked = _maskSource(text);
  // The bridge only provides these two libraries; any other
  // import parses fine but fails when the home renders.
  final Set<String> imports = <String>{};
  for (final RegExpMatch match
      in RegExp(r'^\s*import\s+([^;\n]+);', multiLine: true)
          .allMatches(masked)) {
    final String library = match.group(1)!.trim();
    if (library != 'core.widgets' && library != 'peek.home') {
      return ThemeSourceError(
          'import 的「$library」首页桥不提供（只能 import core.widgets 和 peek.home）',
          _lineAt(masked, match.start));
    }
    if (!imports.add(library)) {
      return ThemeSourceError(
          'import $library 重复了，删掉一行', _lineAt(masked, match.start));
    }
  }
  if (!RegExp(r'\bwidget\s+root\b').hasMatch(masked)) {
    return const ThemeSourceError(
        '缺少 widget root（首页按 root 渲染）', 1);
  }
  final ThemeSourceError? bracket = _bracketError(masked);
  if (bracket != null) return bracket;
  final ThemeSourceError? widgetError = _widgetRegistryError(masked);
  if (widgetError != null) return widgetError;
  try {
    final parsed = parseLibraryFile(text);
    if (parsed.widgets.isEmpty) {
      return const ThemeSourceError('源码里没有定义任何 widget', 1);
    }
  } catch (e) {
    String message = '$e'.replaceFirst('FormatException: ', '').trim();
    int? line;
    final RegExpMatch? lineMatch =
        RegExp(r'line\s+(\d+)', caseSensitive: false).firstMatch(message) ??
            RegExp(r':(\d+):\d+').firstMatch(message);
    if (lineMatch != null) line = int.tryParse(lineMatch.group(1)!);
    if (message.length > 160) message = '${message.substring(0, 160)}…';
    return ThemeSourceError(
        message.isEmpty ? '源码无法解析' : message, line ?? 1);
  }
  return null;
}

/// The 39 widgets RFW's `core.widgets` library registers
/// (createCoreWidgets), verbatim.
const Set<String> _coreWidgets = <String>{
  'Align', 'AnimationDefaults', 'AspectRatio', 'Center', 'ClipRRect',
  'ColoredBox', 'Column', 'Container', 'DefaultTextStyle',
  'Directionality', 'Expanded', 'Flexible', 'FittedBox',
  'FractionallySizedBox', 'GestureDetector', 'GridView', 'Icon',
  'IconTheme', 'Image', 'IntrinsicHeight', 'IntrinsicWidth',
  'ListBody', 'ListView', 'Opacity', 'Padding', 'Placeholder',
  'Positioned', 'Rotation', 'Row', 'SafeArea', 'Scale',
  'SingleChildScrollView', 'SizedBox', 'SizedBoxExpand',
  'SizedBoxShrink', 'Spacer', 'Stack', 'Text', 'Wrap',
};

/// The widgets `peek.home` registers (createPeekHomeWidgets in
/// peek_home_library.dart), verbatim — keep in step with that
/// registry or valid themes get refused here.
const Set<String> _peekWidgets = <String>{
  'T4Image', 'PeekGlass', 'PeekCarousel', 'PeekImmersiveBackdrop',
  'PeekImmersiveHero', 'PeekImmersiveScaffold', 'PosterCaption',
  'HomeCaption', 'PeekStickyGrid', 'ClipPath', 'RotatedBox',
  'PeekState', 'PeekMorphPanel', 'PeekDrawer', 'PeekCategoryPage',
  'PeekSections', 'PeekSkin', 'PeekSkeleton', 'PeekFadeImage',
  'PeekFullCarousel',
  'Transform', 'CustomPaint',
};

int _editDistance(String a, String b) {
  final List<int> previous = List<int>.generate(b.length + 1, (int i) => i);
  for (int i = 1; i <= a.length; i++) {
    int diagonal = previous[0];
    previous[0] = i;
    for (int j = 1; j <= b.length; j++) {
      final int above = previous[j];
      previous[j] = <int>[
        previous[j] + 1,
        previous[j - 1] + 1,
        diagonal + (a[i - 1] == b[j - 1] ? 0 : 1),
      ].reduce((int x, int y) => x < y ? x : y);
      diagonal = above;
    }
  }
  return previous[b.length];
}

/// Checks every capitalised constructor call in the masked
/// source against the bridge's registries plus the widgets the
/// source itself defines. A misspelled widget (Contaner) or a
/// peek/core widget used without its import parses fine and
/// only fails when the home renders — refuse it here, at its
/// line, with the likely intended name when one is close.
ThemeSourceError? _widgetRegistryError(String masked) {
  final Set<String> defined = <String>{
    for (final RegExpMatch match
        in RegExp(r'\bwidget\s+([A-Za-z_]\w*)\s*=').allMatches(masked))
      match.group(1)!,
  };
  final Set<String> imports = <String>{
    for (final RegExpMatch match
        in RegExp(r'^\s*import\s+([\w.]+)\s*;', multiLine: true)
            .allMatches(masked))
      match.group(1)!,
  };
  for (final RegExpMatch match in RegExp(
          r'(^|[^\w.])([A-Z][A-Za-z0-9_]*)\s*\(',
          multiLine: true)
      .allMatches(masked)) {
    final String name = match.group(2)!;
    if (defined.contains(name)) continue;
    final int line = _lineAt(masked, match.start + match.group(1)!.length);
    if (_peekWidgets.contains(name)) {
      if (!imports.contains('peek.home')) {
        return ThemeSourceError(
            '用了 peek.home 的「$name」但没 import peek.home（文件头加 import peek.home;）',
            line);
      }
      continue;
    }
    if (_coreWidgets.contains(name)) {
      if (!imports.contains('core.widgets')) {
        return ThemeSourceError(
            '用了 core.widgets 的「$name」但没 import core.widgets（文件头加 import core.widgets;）',
            line);
      }
      continue;
    }
    String? suggestion;
    int best = 3;
    for (final String known in <String>[
      ..._coreWidgets,
      ..._peekWidgets,
      ...defined,
    ]) {
      final int distance = _editDistance(name, known);
      if (distance < best) {
        best = distance;
        suggestion = known;
      }
    }
    return ThemeSourceError(
        '未知 widget「$name」，首页桥没有注册'
        '${suggestion == null ? '' : '（是不是想写 $suggestion？）'}'
        '只能用 core.widgets、peek.home 和本文件 widget 定义的名字',
        line);
  }
  return null;
}

/// Validates a whole-theme code document: the JSON definition
/// (fields / colours / enums / ranges, located by line) plus,
/// when a source segment is present, the RFW source against
/// the bridge registry, reported at its document line. Returns
/// the decoded definition, or the first error.
({ThemeCodeDefinition? definition, ThemeSourceError? error})
    validateThemeCodeDocument(
  String text, {
  Set<String>? knownTemplateIds,
}) {
  final ThemeCodeDecodeResult decoded =
      decodeThemeCodeDocument(text, knownTemplateIds: knownTemplateIds);
  if (decoded.error != null) {
    return (
      definition: null,
      error: ThemeSourceError(decoded.error!.message, decoded.error!.line),
    );
  }
  final ThemeCodeDefinition definition = decoded.definition!;
  final String? source = definition.source;
  if (source != null) {
    final ThemeSourceError? sourceError = validateThemeSource(source);
    if (sourceError != null) {
      final int segmentStart = themeCodeSegmentStartLine(text);
      return (
        definition: null,
        error: ThemeSourceError(
          '源码段：${sourceError.message}',
          segmentStart == 0
              ? sourceError.line
              : segmentStart + sourceError.line - 1,
        ),
      );
    }
  }
  return (definition: definition, error: null);
}

/// A [TextEditingController] that paints RFW syntax colours.
/// Colours are set from the live scheme by [ThemeCodeEditor] on
/// every build, so light/dark and custom themes stay readable;
/// the token spans are cached per text + colour set.
class ThemeSourceEditingController extends TextEditingController {
  ThemeSourceEditingController({super.text});

  Color keywordColor = const Color(0xFF0B57D0);
  Color stringColor = const Color(0xFF7A4E00);
  Color numberColor = const Color(0xFF6A1B9A);
  Color commentColor = const Color(0xFF5F6368);

  static final RegExp _tokenPattern = RegExp(
      r'//[^\n]*|"(?:\\.|[^"\\])*"'
      r'|\b0x[0-9a-fA-F]+\b|\b\d+(?:\.\d+)?\b'
      r'|\b(?:import|widget|switch|for|in|true|false|null|default|event)\b');

  String? _cacheText;
  int _cacheKey = 0;
  TextSpan? _cacheSpan;

  bool get highlightEnabled => text.length <= _highlightLimit;

  @override
  TextSpan buildTextSpan({
    required BuildContext context,
    TextStyle? style,
    required bool withComposing,
  }) {
    final TextStyle base = style ?? _codeStyle;
    // While an IME composition is in flight, keep the stock
    // composing underline instead of fighting it with spans.
    if (withComposing && value.composing.isValid && !value.composing.isCollapsed) {
      return super.buildTextSpan(
          context: context, style: style, withComposing: withComposing);
    }
    if (!highlightEnabled || text.isEmpty) {
      return TextSpan(style: base, text: text);
    }
    final int key = Object.hash(
        base.color, keywordColor, stringColor, numberColor, commentColor);
    if (_cacheSpan != null && _cacheText == text && _cacheKey == key) {
      return _cacheSpan!;
    }
    final List<TextSpan> spans = <TextSpan>[];
    int cursor = 0;
    for (final RegExpMatch match in _tokenPattern.allMatches(text)) {
      if (match.start > cursor) {
        spans.add(TextSpan(text: text.substring(cursor, match.start)));
      }
      final String token = match.group(0)!;
      final TextStyle tokenStyle;
      if (token.startsWith('//')) {
        tokenStyle = TextStyle(
            color: commentColor, fontStyle: FontStyle.italic);
      } else if (token.startsWith('"')) {
        tokenStyle = TextStyle(color: stringColor);
      } else if (token[0].codeUnitAt(0) >= 0x30 &&
          token[0].codeUnitAt(0) <= 0x39) {
        tokenStyle = TextStyle(color: numberColor);
      } else {
        tokenStyle =
            TextStyle(color: keywordColor, fontWeight: FontWeight.w600);
      }
      spans.add(TextSpan(text: token, style: tokenStyle));
      cursor = match.end;
    }
    if (cursor < text.length) {
      spans.add(TextSpan(text: text.substring(cursor)));
    }
    final TextSpan span = TextSpan(style: base, children: spans);
    _cacheText = text;
    _cacheKey = key;
    _cacheSpan = span;
    return span;
  }
}

/// The code field itself: toolbar （查找替换 + cursor/line status),
/// the find/replace panel when open, and the gutter + text field
/// in one themed surface. The surface is solid (no backdrop
/// blur — scrolling text over blur is the known glass lag/ghost
/// case); the global-glass switch still frames it, the interface
/// style sets its corner radius, and the theme scheme colours
/// the text and syntax.
class ThemeCodeEditor extends StatefulWidget {
  const ThemeCodeEditor({
    super.key,
    required this.controller,
    this.hintText,
  });

  final ThemeSourceEditingController controller;
  final String? hintText;

  @override
  State<ThemeCodeEditor> createState() => ThemeCodeEditorState();
}

class ThemeCodeEditorState extends State<ThemeCodeEditor> {
  final ScrollController _editorScroll = ScrollController();
  final ScrollController _gutterScroll = ScrollController();
  final FocusNode _focusNode = FocusNode();
  final TextEditingController _findController = TextEditingController();
  final TextEditingController _replaceController = TextEditingController();

  bool _findOpen = false;
  String _findMessage = '';
  int _lastLineCount = 1;

  /// Measured height of each logical line at [_measuredWidth]
  /// (soft-wrapped rows included), so gutter numbers sit on
  /// their lines even though template lines run very long.
  List<double> _lineHeights = <double>[];
  double _measuredWidth = 0;
  String _measuredText = '';
  TextScaler _measuredScaler = TextScaler.noScaling;
  Timer? _measureTimer;

  ThemeSourceEditingController get _controller => widget.controller;

  @override
  void initState() {
    super.initState();
    _lastLineCount = '\n'.allMatches(_controller.text).length + 1;
    _editorScroll.addListener(_syncGutter);
    _controller.addListener(_onTextChanged);
    _findController.addListener(_onFindChanged);
  }

  @override
  void dispose() {
    _measureTimer?.cancel();
    _editorScroll.removeListener(_syncGutter);
    _controller.removeListener(_onTextChanged);
    _findController.removeListener(_onFindChanged);
    _editorScroll.dispose();
    _gutterScroll.dispose();
    _focusNode.dispose();
    _findController.dispose();
    _replaceController.dispose();
    super.dispose();
  }

  void _syncGutter() {
    if (!_gutterScroll.hasClients || !_editorScroll.hasClients) return;
    final double target = _editorScroll.offset
        .clamp(0.0, _gutterScroll.position.maxScrollExtent)
        .toDouble();
    if ((_gutterScroll.offset - target).abs() > 0.5) {
      _gutterScroll.jumpTo(target);
    }
  }

  void _onTextChanged() {
    final int lines = '\n'.allMatches(_controller.text).length + 1;
    if (lines != _lastLineCount) {
      _lastLineCount = lines;
      if (mounted) setState(() {});
    }
    // Wrapped heights can shift on any edit; re-measure once the
    // typing pauses instead of on every keystroke.
    _measureTimer?.cancel();
    _measureTimer = Timer(const Duration(milliseconds: 300), () {
      if (!mounted || _measuredWidth <= 0) return;
      _measure(_measuredWidth, _measuredScaler);
      if (mounted) setState(() {});
    });
    if (_findOpen && mounted) setState(() {});
  }

  void _onFindChanged() {
    if (mounted) setState(() => _findMessage = '');
  }

  void _measure(double textWidth, TextScaler scaler) {
    _measuredWidth = textWidth;
    _measuredScaler = scaler;
    _measuredText = _controller.text;
    final List<String> lines = _controller.text.split('\n');
    if (_controller.text.length > _highlightLimit) {
      // Huge file: one row per logical line, no per-line layout.
      _lineHeights = List<double>.filled(lines.length, _codeLinePx);
      return;
    }
    final List<double> heights = <double>[];
    for (final String line in lines) {
      final TextPainter painter = TextPainter(
        text: TextSpan(text: line.isEmpty ? ' ' : line, style: _codeStyle),
        textDirection: TextDirection.ltr,
        textScaler: scaler,
      )..layout(maxWidth: textWidth);
      heights.add(painter.height < _codeLinePx ? _codeLinePx : painter.height);
      painter.dispose();
    }
    _lineHeights = heights;
  }

  /// Scrolls [line] (1-based) into view and puts the cursor at
  /// its start — where validation errors land the user.
  void revealLine(int line) {
    final String text = _controller.text;
    int offset = 0;
    int current = 1;
    while (current < line && offset < text.length) {
      final int nl = text.indexOf('\n', offset);
      if (nl < 0) break;
      offset = nl + 1;
      current++;
    }
    _controller.selection =
        TextSelection.fromPosition(TextPosition(offset: offset));
    _focusNode.requestFocus();
    _scrollToLine(line);
  }

  void _scrollToLine(int line) {
    if (!_editorScroll.hasClients) return;
    double target = 0;
    if (_lineHeights.length >= line - 1 && _measuredText == _controller.text) {
      for (int i = 0; i < line - 1 && i < _lineHeights.length; i++) {
        target += _lineHeights[i];
      }
    } else {
      target = (line - 1) * _codeLinePx;
    }
    final double clamped = target
        .clamp(0.0, _editorScroll.position.maxScrollExtent)
        .toDouble();
    unawaited(_editorScroll.animateTo(clamped,
        duration: const Duration(milliseconds: 250),
        curve: Curves.easeOut));
  }

  int get _matchCount {
    final String query = _findController.text;
    if (query.isEmpty) return 0;
    return _controller.text.split(query).length - 1;
  }

  void _findNext() {
    final String query = _findController.text;
    if (query.isEmpty) return;
    final String text = _controller.text;
    final int from = _controller.selection.isValid
        ? _controller.selection.end
        : 0;
    int index = text.indexOf(query, from.clamp(0, text.length).toInt());
    if (index < 0) index = text.indexOf(query);
    if (index < 0) {
      setState(() => _findMessage = '没找到「$query」');
      return;
    }
    setState(() => _findMessage = '');
    _controller.selection = TextSelection(
        baseOffset: index, extentOffset: index + query.length);
    _focusNode.requestFocus();
    _scrollToLine(_lineAt(text, index));
  }

  void _replaceOne() {
    final String query = _findController.text;
    if (query.isEmpty) return;
    final TextSelection selection = _controller.selection;
    final String text = _controller.text;
    if (!selection.isValid ||
        selection.isCollapsed ||
        text.substring(selection.start, selection.end) != query) {
      _findNext();
      return;
    }
    final String replacement = _replaceController.text;
    _controller.value = TextEditingValue(
      text: text.replaceRange(selection.start, selection.end, replacement),
      selection: TextSelection.fromPosition(
          TextPosition(offset: selection.start + replacement.length)),
    );
    _findNext();
  }

  void _replaceAll() {
    final String query = _findController.text;
    if (query.isEmpty) return;
    final int count = _matchCount;
    if (count == 0) {
      setState(() => _findMessage = '没找到「$query」');
      return;
    }
    final int cursor = _controller.selection.isValid
        ? _controller.selection.baseOffset
        : 0;
    final String next =
        _controller.text.split(query).join(_replaceController.text);
    _controller.value = TextEditingValue(
      text: next,
      selection: TextSelection.fromPosition(
          TextPosition(offset: cursor.clamp(0, next.length).toInt())),
    );
    setState(() => _findMessage = '已替换 $count 处');
  }

  Widget _findPanel(ColorScheme scheme) {
    final BorderRadius radius =
        BorderRadius.circular(uiStyle.value.tokens.chipRadius + 8);
    InputDecoration decoration(String label) => InputDecoration(
          labelText: label,
          isDense: true,
          border: glassInputBorder(context, borderRadius: radius),
        );
    return Padding(
      padding: const EdgeInsets.only(bottom: 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(
                child: TextField(
                  controller: _findController,
                  decoration: decoration('查找'),
                  onSubmitted: (_) => _findNext(),
                ),
              ),
              const SizedBox(width: 8),
              Expanded(
                child: TextField(
                  controller: _replaceController,
                  decoration: decoration('替换为'),
                ),
              ),
            ],
          ),
          const SizedBox(height: 4),
          Row(
            children: <Widget>[
              TextButton(onPressed: _findNext, child: const Text('下一个')),
              TextButton(onPressed: _replaceOne, child: const Text('替换')),
              TextButton(onPressed: _replaceAll, child: const Text('全部替换')),
              Expanded(
                child: Text(
                  _findMessage.isNotEmpty
                      ? _findMessage
                      : (_findController.text.isEmpty
                          ? ''
                          : '共 $_matchCount 处'),
                  textAlign: TextAlign.end,
                  style: TextStyle(
                      fontSize: 12, color: scheme.onSurfaceVariant),
                ),
              ),
            ],
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final double radius = uiStyle.value.tokens.cardRadius;
    // Syntax colours from the scheme's own roles, so they pair
    // with the editor surface in light, dark and custom themes.
    _controller
      ..keywordColor = scheme.primary
      ..stringColor = scheme.tertiary
      ..numberColor = scheme.secondary
      ..commentColor = scheme.onSurfaceVariant;
    final int digits = '$_lastLineCount'.length;
    final double gutterWidth = 24 + digits * 8.0;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Row(
          children: <Widget>[
            TextButton.icon(
              onPressed: () => setState(() => _findOpen = !_findOpen),
              icon: Icon(
                  uiStyleIcon(Icons.search_outlined, uiStyle.value),
                  size: 18),
              label: const Text('查找替换'),
            ),
            Expanded(
              child: ValueListenableBuilder<TextEditingValue>(
                valueListenable: _controller,
                builder: (BuildContext context, TextEditingValue value,
                    Widget? child) {
                  final int offset = value.selection.isValid
                      ? value.selection.baseOffset
                          .clamp(0, value.text.length)
                          .toInt()
                      : 0;
                  final int line = _lineAt(value.text, offset);
                  final String highlightNote =
                      _controller.highlightEnabled ? '' : ' · 文件较大，高亮已关';
                  return Text(
                    '第 $line 行 · 共 $_lastLineCount 行 · ${value.text.length} 字$highlightNote',
                    textAlign: TextAlign.end,
                    style: TextStyle(
                        fontSize: 12, color: scheme.onSurfaceVariant),
                  );
                },
              ),
            ),
          ],
        ),
        if (_findOpen) _findPanel(scheme),
        Expanded(
          child: LayoutBuilder(
            builder: (BuildContext context, BoxConstraints constraints) {
              final double textWidth =
                  constraints.maxWidth - gutterWidth - 24;
              final TextScaler scaler = MediaQuery.textScalerOf(context);
              if (textWidth > 0 &&
                  (_lineHeights.isEmpty ||
                      (textWidth - _measuredWidth).abs() > 0.5 ||
                      scaler != _measuredScaler)) {
                _measure(textWidth, scaler);
              }
              return Container(
                decoration: BoxDecoration(
                  color: glassFaceColor(
                      context, scheme.surfaceContainerLow,
                      fullAlpha: GlassParams.selectedFullAlpha),
                  borderRadius: BorderRadius.circular(radius),
                  border: glassFrameBoxBorder(context) ??
                      Border.all(color: scheme.outlineVariant),
                ),
                clipBehavior: Clip.antiAlias,
                child: Row(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: <Widget>[
                    SizedBox(
                      width: gutterWidth,
                      child: IgnorePointer(
                        child: SingleChildScrollView(
                          controller: _gutterScroll,
                          physics: const NeverScrollableScrollPhysics(),
                          child: Padding(
                            padding: const EdgeInsets.fromLTRB(0, 12, 8, 12),
                            child: Column(
                              crossAxisAlignment: CrossAxisAlignment.end,
                              children: <Widget>[
                                for (int i = 0; i < _lastLineCount; i++)
                                  SizedBox(
                                    height: i < _lineHeights.length
                                        ? _lineHeights[i]
                                        : _codeLinePx,
                                    child: Text(
                                      '${i + 1}',
                                      style: _codeStyle.copyWith(
                                          color: scheme.onSurfaceVariant),
                                    ),
                                  ),
                              ],
                            ),
                          ),
                        ),
                      ),
                    ),
                    Expanded(
                      child: TextField(
                        controller: _controller,
                        focusNode: _focusNode,
                        scrollController: _editorScroll,
                        expands: true,
                        maxLines: null,
                        minLines: null,
                        textAlignVertical: TextAlignVertical.top,
                        keyboardType: TextInputType.multiline,
                        textInputAction: TextInputAction.newline,
                        autocorrect: false,
                        enableSuggestions: false,
                        style: _codeStyle.copyWith(color: scheme.onSurface),
                        cursorColor: scheme.primary,
                        decoration: InputDecoration(
                          hintText: widget.hintText,
                          alignLabelWithHint: true,
                          border: InputBorder.none,
                          contentPadding:
                              const EdgeInsets.fromLTRB(12, 12, 12, 12),
                        ),
                      ),
                    ),
                  ],
                ),
              );
            },
          ),
        ),
      ],
    );
  }
}

/// Full-screen code editing for the WHOLE theme definition:
/// structured JSON （配色/双套、组件、卡片、chip、字体、细调、
/// 结构） plus the raw RFW source segment under the marker line.
/// Opens with the visual editor's current values, validates
/// everything (JSON fields/colours/enums and the RFW registry)
/// with line locations before handing back, and pops with the
/// decoded [ThemeCodeDefinition] so the visual editor updates
/// every field from it. Backing out with unsaved changes asks
/// first — code is never dropped silently.
class ThemeDefinitionCodeEditorPage extends StatelessWidget {
  const ThemeDefinitionCodeEditorPage({
    super.key,
    required this.initialText,
    required this.originLabel,
    this.note,
    this.scheme,
    this.knownTemplateIds,
  });

  /// The encoded document (encodeThemeCodeDocument).
  final String initialText;
  final String originLabel;
  final String? note;

  /// The editing palette's scheme, so the page itself previews
  /// the colours being edited; null follows the applied theme.
  final ColorScheme? scheme;

  /// Structure ids a `template` type may name.
  final Set<String>? knownTemplateIds;

  @override
  Widget build(BuildContext context) {
    return _ThemeCodePage(
      title: '代码编辑 · 整个主题',
      initialText: initialText,
      originLabel: originLabel,
      note: note,
      hintText: '编辑整个主题定义（JSON + RFW 源码段）',
      footerText:
          '上半是整个主题的 JSON 定义（配色/双套、组件、卡片、chip、字体、细调、结构），'
          '标记行下面是 RFW 源码段。保存代码会校验 JSON 字段/色值/枚举和源码 widget，'
          '有误定位到行且不保存；回到编辑器后可视化字段同步更新，点「保存」整套生效。'
          '源码首行 leecat 元数据头以 JSON 为准，保存主题时重写。',
      scheme: scheme,
      onSave: (BuildContext context, String text) {
        final ({ThemeCodeDefinition? definition, ThemeSourceError? error})
            result = validateThemeCodeDocument(text,
                knownTemplateIds: knownTemplateIds);
        if (result.error != null) return result.error;
        Navigator.of(context).pop(result.definition);
        return null;
      },
    );
  }
}

/// Full-screen code editing for one theme structure. Pops with
/// the edited source once it validates, or null when backed out
/// (with a confirm when there are unsaved changes). The caller
/// owns what saving means — the library editor stores it as a
/// 我的源码 theme.
class ThemeCodeEditorPage extends StatelessWidget {
  const ThemeCodeEditorPage({
    super.key,
    required this.initialSource,
    required this.originLabel,
    this.note,
  });

  final String initialSource;

  /// Where the seed came from, shown under the title area
  /// （复制自「午夜影院」/ 以模板「…」为起点 / 已保存的代码结构）.
  final String originLabel;

  /// Caller-specific saving semantics, shown above the editor.
  final String? note;

  @override
  Widget build(BuildContext context) {
    return _ThemeCodePage(
      title: '代码编辑',
      initialText: initialSource,
      originLabel: originLabel,
      note: note,
      hintText: '编辑主题结构源码（RFW 文本）',
      footerText:
          '保存代码前会校验语法：括号、字符串、import、widget root、widget 注册表和 RFW 解析，'
          '有误会定位到行且不保存。',
      onSave: (BuildContext context, String text) {
        final ThemeSourceError? error = validateThemeSource(text);
        if (error != null) return error;
        Navigator.of(context).pop(text);
        return null;
      },
    );
  }
}

class _ThemeCodePage extends StatefulWidget {
  const _ThemeCodePage({
    required this.title,
    required this.initialText,
    required this.originLabel,
    required this.note,
    required this.hintText,
    required this.footerText,
    required this.onSave,
    this.scheme,
  });

  final String title;
  final String initialText;
  final String originLabel;
  final String? note;
  final String hintText;
  final String footerText;
  final ColorScheme? scheme;

  /// Validates and pops on success; returns the error to show
  /// (and stay) otherwise.
  final ThemeSourceError? Function(BuildContext context, String text) onSave;

  @override
  State<_ThemeCodePage> createState() => _ThemeCodePageState();
}

class _ThemeCodePageState extends State<_ThemeCodePage> {
  late final ThemeSourceEditingController _controller;
  final GlobalKey<ThemeCodeEditorState> _editorKey =
      GlobalKey<ThemeCodeEditorState>();
  ThemeSourceError? _error;

  bool get _dirty => _controller.text != widget.initialText;

  @override
  void initState() {
    super.initState();
    _controller = ThemeSourceEditingController(text: widget.initialText);
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  void _saveCode() {
    final ThemeSourceError? error = widget.onSave(context, _controller.text);
    if (error != null) {
      setState(() => _error = error);
      _editorKey.currentState?.revealLine(error.line);
    }
  }

  Future<void> _requestLeave() async {
    if (!_dirty) {
      Navigator.of(context).pop();
      return;
    }
    final ColorScheme scheme =
        widget.scheme ?? Theme.of(context).colorScheme;
    final bool? discard = await showDialog<bool>(
      context: context,
      barrierColor: glassBarrierColor(),
      builder: (BuildContext context) {
        // Full derived component theme, not just a face colour:
        // title/body/buttons pair with the face in every
        // interface style.
        return Theme(
          data: derivedDialogTheme(Theme.of(context), scheme),
          child: Builder(
            builder: (BuildContext context) => glassDialog(
              context: context,
              solidColor: scheme.surfaceContainerHigh,
              insetPadding:
                  const EdgeInsets.symmetric(horizontal: 20, vertical: 24),
              // GlassPickerShell, not AlertDialog: an
              // AlertDialog's own Dialog Center expands to the
              // full inset area and the glass face became a
              // full-height empty slab.
              child: GlassPickerShell(
                title: '放弃代码修改？',
                showClose: false,
                maxWidth: 340,
                child: Text('代码已经改过，还没保存。放弃后原来的主题定义不变。',
                    style: TextStyle(color: scheme.onSurface)),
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
            ),
          ),
        );
      },
    );
    if (discard == true && mounted) Navigator.of(context).pop();
  }

  @override
  Widget build(BuildContext context) {
    final ColorScheme? scheme = widget.scheme;
    if (scheme == null) return _buildScaffold(context);
    return Theme(
      data: derivedDialogTheme(Theme.of(context), scheme),
      child: Builder(builder: _buildScaffold),
    );
  }

  Widget _buildScaffold(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final bool keyboardOpen = MediaQuery.viewInsetsOf(context).bottom > 0;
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
          leading: IconButton(
            icon: const Icon(Icons.arrow_back),
            onPressed: () => unawaited(_requestLeave()),
          ),
          title: Text(widget.title),
          actions: <Widget>[
            TextButton(onPressed: _saveCode, child: const Text('保存代码')),
          ],
        ),
        body: Padding(
          padding: const EdgeInsets.fromLTRB(16, 12, 16, 16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Text(
                widget.originLabel,
                style: TextStyle(
                  fontSize: 13,
                  fontWeight: FontWeight.w600,
                  color: scheme.primary,
                ),
              ),
              if (widget.note != null) ...<Widget>[
                const SizedBox(height: 4),
                Text(
                  widget.note!,
                  style: TextStyle(
                      fontSize: 12,
                      height: 1.4,
                      color: scheme.onSurfaceVariant),
                ),
              ],
              if (_error != null) ...<Widget>[
                const SizedBox(height: 8),
                InkWell(
                  onTap: () =>
                      _editorKey.currentState?.revealLine(_error!.line),
                  borderRadius: BorderRadius.circular(
                      uiStyle.value.tokens.cardRadius),
                  child: Container(
                    padding: const EdgeInsets.symmetric(
                        horizontal: 12, vertical: 10),
                    decoration: BoxDecoration(
                      color: glassFaceColor(context, scheme.errorContainer,
                          fullAlpha: GlassParams.selectedFullAlpha),
                      borderRadius: BorderRadius.circular(
                          uiStyle.value.tokens.cardRadius),
                      border: glassFrameBoxBorder(context),
                    ),
                    child: Row(
                      children: <Widget>[
                        Icon(Icons.error_outline,
                            size: 18, color: scheme.onErrorContainer),
                        const SizedBox(width: 8),
                        Expanded(
                          child: Text(
                            '第 ${_error!.line} 行：${_error!.message}（未保存，点按定位）',
                            style: TextStyle(
                                fontSize: 12.5,
                                color: scheme.onErrorContainer),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ],
              const SizedBox(height: 8),
              Expanded(
                child: ThemeCodeEditor(
                  key: _editorKey,
                  controller: _controller,
                  hintText: widget.hintText,
                ),
              ),
              const SizedBox(height: 8),
              Text(
                widget.footerText,
                style: TextStyle(
                    fontSize: 12,
                    height: 1.4,
                    color: scheme.onSurfaceVariant),
              ),
              // Clearance above the resident glass bottom bar,
              // dropped while the keyboard is up.
              SizedBox(height: keyboardOpen ? 0 : 84),
            ],
          ),
        ),
      ),
    );
  }
}
