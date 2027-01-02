import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

/// Bottom-nav draw programs （绘图指令）: the instruction
/// fallback for kind "custom" only — a morphology with no
/// dedicated renderer yet draws from the `draw` steps the
/// generic renderer in this file interprets on the spot,
/// until a release adds a dedicated kind for it. The 53
/// known kinds always draw with their dedicated per-kind
/// renderer (2027.01.01-3 drawing; the instruction
/// rendering of -4/-5 was reverted by user verdict
/// 2027-01-01): parse normalises a known kind's draw to
/// mode "legacy", carried for round-trip, ignored for
/// drawing, so imported/stored instruction definitions keep
/// their pick without re-importing.
///
/// A step is one primitive in bar coordinates:
///   {op, layer, repeat, geometry..., fill/stroke/gradient,
///    alpha, shadow, motion...}
/// Geometry values are expressions: a number, a variable
/// ("$selX", "$cellW", "$barW", "$barH", "$lift", "$i",
/// "$cellX", "$dist", "$near", "$count"), a fine parameter
/// ({"param": "knobDiameter"}), or arithmetic
/// ({"add": [a, b]} / sub / mul / div / min / max / abs /
/// {"clamp": [v, lo, hi]}).
/// `repeat: "each"` draws once per cell ($i/$cellX/$dist/$near
/// bound per cell), `repeat: "selected"` anchors on the
/// fractional selection position (so adornments follow the
/// drag), `layer: "under"|"over"` picks below/above the
/// silhouette; both layers stay below the icon+label row, so
/// an opaque selected disc/pill can never bury its glyph
/// (the 2027.01.01-4 bump/island regression). Motion fields
/// (tiltByDistance,
/// liftByDistance, scaleByDistance, opacityByDistance) derive
/// per-cell transforms from the distance to the selection.
///
/// Colours are "#RRGGBB"/"#AARRGGBB" or theme tokens resolved
/// by the host bar (surface/face/accent/selected/unselected/
/// rim/glassPill/white/black/transparent), optionally
/// {"color": ..., "alpha": 0..1}, or a linear gradient
/// {"gradient": {"colors": [...], "stops": [...], "angle": deg}}.
///
/// Validation is strict and readable: an unknown op/field,
/// a bad expression or an out-of-range value throws a
/// [FormatException] naming the step, so import and the code
/// editor show the reason and refuse to save — never a crash,
/// never a silently half-drawn bar.
class BottomNavDrawProgram {
  const BottomNavDrawProgram({
    required this.mode,
    required this.steps,
  });

  /// "program": the generic renderer draws this preset
  /// (kind "custom" only).
  /// "legacy": carried but ignored — the dedicated per-kind
  /// renderer draws (every known kind).
  final String mode;
  final List<Map<String, Object?>> steps;

  bool get isProgram => mode == 'program';

  Map<String, Object?> toJson() => <String, Object?>{
        'version': 1,
        'mode': mode,
        'steps': steps,
      };
}

const Set<String> _ops = <String>{
  'rrect',
  'circle',
  'ellipse',
  'line',
  'arc',
  'polygon',
  'waveBar',
  'bumpBar',
  'notchBar',
  'dualBar',
  'teeth',
  'zipperPull',
  'ribs',
  'ticks',
};

const Set<String> _colorTokens = <String>{
  'surface',
  'face',
  'accent',
  'selected',
  'unselected',
  'rim',
  'glassPill',
  'white',
  'black',
  'transparent',
};

const Set<String> _stepFields = <String>{
  'op',
  'layer',
  'repeat',
  'fill',
  'stroke',
  'alpha',
  'shadow',
  'clip',
  'tiltByDistance',
  'liftByDistance',
  'scaleByDistance',
  'opacityByDistance',
  // geometry
  'x',
  'y',
  'w',
  'h',
  'r',
  'cx',
  'cy',
  'x1',
  'y1',
  'x2',
  'y2',
  'width',
  'start',
  'sweep',
  'points',
  'amplitude',
  'wavelength',
  'bumpW',
  'bumpH',
  'gapHalf',
  'pitch',
  'toothH',
  'count',
  'spread',
  'len',
  'thickness',
  'openWidth',
};

/// Parses + validates a `draw` value. [bad] builds the
/// caller's FormatException with its own prefix.
BottomNavDrawProgram parseBottomNavDraw(
  Object? raw,
  FormatException Function(String) bad,
) {
  if (raw is! Map) throw bad('draw 必须是对象 {version, mode, steps}');
  final Object? version = raw['version'];
  if (version != null && version != 1) {
    throw bad('draw.version「$version」不支持（只支持 1）');
  }
  final Object? modeRaw = raw['mode'];
  final String mode = modeRaw == null ? 'program' : '$modeRaw';
  if (mode != 'program' && mode != 'legacy') {
    throw bad('draw.mode「$mode」不合法（program / legacy）');
  }
  final Object? rawSteps = raw['steps'];
  if (rawSteps is! List || rawSteps.isEmpty) {
    throw bad('draw.steps 必须是非空数组');
  }
  if (rawSteps.length > 200) {
    throw bad('draw.steps 太多（${rawSteps.length} 步，上限 200）');
  }
  final List<Map<String, Object?>> steps = <Map<String, Object?>>[];
  for (int i = 0; i < rawSteps.length; i++) {
    steps.add(_parseStep(rawSteps[i], i, bad));
  }
  return BottomNavDrawProgram(mode: mode, steps: steps);
}

Map<String, Object?> _parseStep(
  Object? raw,
  int index,
  FormatException Function(String) bad,
) {
  FormatException stepBad(String msg) =>
      bad('draw.steps[$index]：$msg');
  if (raw is! Map) throw stepBad('不是一个 JSON 对象');
  final Map<String, Object?> step = <String, Object?>{};
  for (final MapEntry<dynamic, dynamic> e in raw.entries) {
    final String key = '${e.key}';
    if (!_stepFields.contains(key)) {
      throw stepBad('未知字段「$key」（可用：${_stepFields.join(' / ')}）');
    }
    step[key] = e.value;
  }
  final Object? op = step['op'];
  if (op is! String || !_ops.contains(op)) {
    throw stepBad('op「$op」不合法（可用：${_ops.join(' / ')}）');
  }
  final Object? layer = step['layer'];
  if (layer != null && layer != 'under' && layer != 'over') {
    throw stepBad('layer「$layer」不合法（under / over）');
  }
  final Object? repeat = step['repeat'];
  if (repeat != null &&
      repeat != 'once' &&
      repeat != 'each' &&
      repeat != 'selected') {
    throw stepBad('repeat「$repeat」不合法（once / each / selected）');
  }
  for (final String field in _stepFields) {
    final Object? v = step[field];
    if (v == null) continue;
    switch (field) {
      case 'op':
      case 'layer':
      case 'repeat':
        break;
      case 'fill':
        _validateColor(v, stepBad, 'fill');
      case 'stroke':
        if (v is! Map) throw stepBad('stroke 必须是对象 {color, width}');
        _validateColor(v['color'], stepBad, 'stroke.color');
        if (v['width'] != null) _validateExpr(v['width'], stepBad, 'stroke.width');
      case 'shadow':
        if (v is! Map) throw stepBad('shadow 必须是对象 {color, blur, dy}');
        if (v['color'] != null) _validateColor(v['color'], stepBad, 'shadow.color');
        if (v['blur'] != null) _validateExpr(v['blur'], stepBad, 'shadow.blur');
        if (v['dy'] != null) _validateExpr(v['dy'], stepBad, 'shadow.dy');
      case 'clip':
        if (v is! bool) throw stepBad('clip 必须是 true/false');
      case 'points':
        if (v is! List || v.length < 3) {
          throw stepBad('points 至少 3 个点 [[x,y],...]');
        }
        for (final Object? point in v) {
          if (point is! List || point.length != 2) {
            throw stepBad('points 每项必须是 [x, y]');
          }
          _validateExpr(point[0], stepBad, 'points.x');
          _validateExpr(point[1], stepBad, 'points.y');
        }
      default:
        _validateExpr(v, stepBad, field);
    }
  }
  // Required geometry per op (missing =显因， not a silent 0).
  const Map<String, List<String>> required = <String, List<String>>{
    'rrect': <String>['x', 'y', 'w', 'h'],
    'circle': <String>['cx', 'cy', 'r'],
    'ellipse': <String>['cx', 'cy', 'w', 'h'],
    'line': <String>['x1', 'y1', 'x2', 'y2'],
    'arc': <String>['cx', 'cy', 'r'],
    'polygon': <String>['points'],
    'waveBar': <String>['y', 'h'],
    'bumpBar': <String>['y', 'h'],
    'notchBar': <String>['y', 'h'],
    'dualBar': <String>['y', 'h'],
    'teeth': <String>['y'],
    'zipperPull': <String>['x', 'y', 'w', 'h'],
    'ribs': <String>['cx', 'cy', 'r'],
    'ticks': <String>['y'],
  };
  for (final String field in required[op]!) {
    if (step[field] == null) throw stepBad('$op 缺少 $field');
  }
  return step;
}

void _validateColor(
  Object? v,
  FormatException Function(String) bad,
  String where,
) {
  if (v == null) throw bad('$where 不能为空');
  if (v is String) {
    if (_colorTokens.contains(v)) return;
    if (RegExp(r'^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$').hasMatch(v)) return;
    throw bad('$where「$v」不是颜色（#RRGGBB 或 ${_colorTokens.join(' / ')}）');
  }
  if (v is Map) {
    if (v['gradient'] != null) {
      final Object? g = v['gradient'];
      if (g is! Map) throw bad('$where.gradient 必须是对象');
      final Object? colors = g['colors'];
      if (colors is! List || colors.length < 2) {
        throw bad('$where.gradient.colors 至少 2 个颜色');
      }
      for (final Object? c in colors) {
        _validateColor(c, bad, '$where.gradient.colors');
      }
      final Object? stops = g['stops'];
      if (stops != null &&
          (stops is! List || stops.length != colors.length)) {
        throw bad('$where.gradient.stops 必须与 colors 等长');
      }
      if (g['angle'] != null) _validateExpr(g['angle'], bad, '$where.gradient.angle');
      return;
    }
    if (v['cycle'] != null) {
      final Object? cycle = v['cycle'];
      if (cycle is! List || cycle.isEmpty) {
        throw bad('$where.cycle 必须是非空颜色数组');
      }
      for (final Object? c in cycle) {
        _validateColor(c, bad, '$where.cycle');
      }
      return;
    }
    if (v['color'] != null) {
      _validateColor(v['color'], bad, where);
      final Object? alpha = v['alpha'];
      if (alpha != null && (alpha is! num || alpha < 0 || alpha > 1)) {
        throw bad('$where.alpha 必须是 0-1 的数字');
      }
      return;
    }
  }
  throw bad('$where 不是合法颜色');
}

const Set<String> _vars = <String>{
  'selX',
  'selPos',
  'cellW',
  'cellX',
  'barW',
  'barH',
  'lift',
  'totalH',
  'i',
  'count',
  'dist',
  'near',
  'parity',
};

void _validateExpr(
  Object? v,
  FormatException Function(String) bad,
  String where, [
  int depth = 0,
]) {
  if (depth > 6) throw bad('$where 表达式嵌套太深');
  if (v is num) {
    if (!v.isFinite || v.abs() > 4000) {
      throw bad('$where 数值 $v 超出合理范围');
    }
    return;
  }
  if (v is String) {
    if (v.startsWith(r'$param.')) {
      if (!RegExp(r'^\$param\.[A-Za-z][A-Za-z0-9_]*$').hasMatch(v)) {
        throw bad('$where 参数引用「$v」不合法');
      }
      return;
    }
    if (v.startsWith(r'$') && _vars.contains(v.substring(1))) return;
    throw bad('$where「$v」不是合法表达式（数字 / \$变量 / {param:键} / 运算）');
  }
  if (v is Map) {
    if (v.length != 1) throw bad('$where 运算对象只能有一个键');
    final String key = '${v.keys.first}';
    final Object? arg = v.values.first;
    if (key == 'param') {
      if (arg is! String ||
          !RegExp(r'^[A-Za-z][A-Za-z0-9_]*$').hasMatch(arg)) {
        throw bad('$where param 键名不合法');
      }
      return;
    }
    const Set<String> binary = <String>{'add', 'sub', 'mul', 'div', 'min', 'max'};
    if (binary.contains(key)) {
      if (arg is! List || arg.length != 2) {
        throw bad('$where $key 需要 [a, b] 两个操作数');
      }
      _validateExpr(arg[0], bad, where, depth + 1);
      _validateExpr(arg[1], bad, where, depth + 1);
      return;
    }
    if (key == 'abs') {
      _validateExpr(arg, bad, where, depth + 1);
      return;
    }
    if (key == 'clamp') {
      if (arg is! List || arg.length != 3) {
        throw bad('$where clamp 需要 [值, 下限, 上限]');
      }
      for (final Object? a in arg) {
        _validateExpr(a, bad, where, depth + 1);
      }
      return;
    }
    throw bad('$where 未知运算「$key」（add/sub/mul/div/min/max/abs/clamp/param）');
  }
  throw bad('$where 不是合法表达式');
}

/// Foreground colour for the selected glyph+label when a
/// custom program paints an opaque selected adornment
/// under them: a disc/pill filled `selected`/`accent`
/// (or a saturated hex) used to bury the glyph in its own
/// colour (selected glyph = selected fill). Returns the
/// paired on-colour (white on a dark/saturated fill, dark
/// ink on a pale fill), or null when the adornment fill
/// is a pale face token and the selected colour already
/// contrasts. Contrast is clamped by luminance, never
/// left to chance.
Color? bottomNavDrawSelectedForeground(
    BottomNavDrawProgram program, Color selected) {
  Color? fillColor(Object? fill) {
    if (fill is String) {
      switch (fill) {
        case 'selected':
        case 'accent':
          return selected;
        case 'white':
          return Colors.white;
        case 'black':
          return Colors.black;
        default:
          if (fill.startsWith('#') && fill.length >= 7) {
            final int? v =
                int.tryParse(fill.substring(1), radix: 16);
            if (v != null) {
              return Color(fill.length == 9 ? v : 0xFF000000 | v);
            }
          }
          return null; // face/surface/glassPill/rim: pale
      }
    }
    if (fill is Map) {
      if (fill['color'] != null) return fillColor(fill['color']);
      final Object? gradient = fill['gradient'];
      if (gradient is Map && gradient['colors'] is List) {
        final List<dynamic> colors = gradient['colors'] as List<dynamic>;
        if (colors.isNotEmpty) return fillColor(colors.first);
      }
      final Object? cycle = fill['cycle'];
      if (cycle is List && cycle.isNotEmpty) {
        return fillColor(cycle.first);
      }
    }
    return null;
  }

  for (final Map<String, Object?> step in program.steps.reversed) {
    if (step['repeat'] != 'selected') continue;
    if (step['layer'] == 'under') continue;
    final Color? fill = fillColor(step['fill']);
    if (fill == null) continue;
    final Object? alpha = step['alpha'];
    if (alpha is num && alpha < 0.45) continue;
    return fill.computeLuminance() > 0.55
        ? const Color(0xFF22252B)
        : Colors.white;
  }
  return null;
}

/// Colours the host bar hands the generic renderer.
class BottomNavDrawColors {
  const BottomNavDrawColors({
    required this.surface,
    required this.face,
    required this.accent,
    required this.selected,
    required this.unselected,
    required this.rim,
    required this.glassPill,
    required this.dark,
  });

  final Color surface;
  final Color face;
  final Color accent;
  final Color selected;
  final Color unselected;
  final Color rim;
  final Color glassPill;
  final bool dark;
}

/// One draw layer (under/over the silhouette, both below
/// the icon+label row) as a widget.
class BottomNavDrawLayer extends StatelessWidget {
  const BottomNavDrawLayer({
    super.key,
    required this.program,
    required this.layer,
    required this.params,
    required this.colors,
    required this.selectedPos,
    required this.itemCount,
    required this.lift,
    required this.barHeight,
  });

  final BottomNavDrawProgram program;
  final String layer;
  final Map<String, Object?> params;
  final BottomNavDrawColors colors;
  final double selectedPos;
  final int itemCount;
  final double lift;
  final double barHeight;

  @override
  Widget build(BuildContext context) {
    return IgnorePointer(
      child: CustomPaint(
        painter: BottomNavDrawPainter(
          program: program,
          layer: layer,
          params: params,
          colors: colors,
          selectedPos: selectedPos,
          itemCount: itemCount,
          lift: lift,
          barHeight: barHeight,
        ),
        size: Size.infinite,
      ),
    );
  }
}

class _Ctx {
  _Ctx({
    required this.size,
    required this.selectedPos,
    required this.itemCount,
    required this.lift,
    required this.barHeight,
    required this.params,
    this.i = 0,
  });

  final Size size;
  final double selectedPos;
  final int itemCount;
  final double lift;
  final double barHeight;
  final Map<String, Object?> params;
  final int i;

  double get cellW => itemCount <= 0 ? size.width : size.width / itemCount;
  double get selX => (selectedPos + 0.5) * cellW;
  double get cellX => (i + 0.5) * cellW;
  double get dist => i - selectedPos;
  double get near => (1 - dist.abs()).clamp(0.0, 1.0).toDouble();

  _Ctx withI(int index) => _Ctx(
        size: size,
        selectedPos: selectedPos,
        itemCount: itemCount,
        lift: lift,
        barHeight: barHeight,
        params: params,
        i: index,
      );

  double eval(Object? v, [double fallback = 0]) {
    if (v == null) return fallback;
    if (v is num) return v.toDouble();
    if (v is String) {
      if (v.startsWith(r'$param.')) {
        final Object? p = params[v.substring(7)];
        return p is num ? p.toDouble() : fallback;
      }
      switch (v) {
        case r'$selX':
          return selX;
        case r'$selPos':
          return selectedPos;
        case r'$cellW':
          return cellW;
        case r'$cellX':
          return cellX;
        case r'$barW':
          return size.width;
        case r'$barH':
          return barHeight;
        case r'$lift':
          return lift;
        case r'$totalH':
          return size.height;
        case r'$i':
          return i.toDouble();
        case r'$count':
          return itemCount.toDouble();
        case r'$dist':
          return dist;
        case r'$near':
          return near;
        case r'$parity':
          return (i % 2).toDouble();
      }
      return fallback;
    }
    if (v is Map && v.length == 1) {
      final String key = '${v.keys.first}';
      final Object? arg = v.values.first;
      if (key == 'param') {
        final Object? p = params['$arg'];
        return p is num ? p.toDouble() : fallback;
      }
      if (key == 'abs') return eval(arg).abs();
      if (arg is List) {
        if (key == 'clamp' && arg.length == 3) {
          return eval(arg[0])
              .clamp(eval(arg[1]), eval(arg[2]))
              .toDouble();
        }
        if (arg.length == 2) {
          final double a = eval(arg[0]);
          final double b = eval(arg[1]);
          switch (key) {
            case 'add':
              return a + b;
            case 'sub':
              return a - b;
            case 'mul':
              return a * b;
            case 'div':
              return b == 0 ? 0 : a / b;
            case 'min':
              return math.min(a, b);
            case 'max':
              return math.max(a, b);
          }
        }
      }
    }
    return fallback;
  }
}

class BottomNavDrawPainter extends CustomPainter {
  const BottomNavDrawPainter({
    required this.program,
    required this.layer,
    required this.params,
    required this.colors,
    required this.selectedPos,
    required this.itemCount,
    required this.lift,
    required this.barHeight,
  });

  final BottomNavDrawProgram program;
  final String layer;
  final Map<String, Object?> params;
  final BottomNavDrawColors colors;
  final double selectedPos;
  final int itemCount;
  final double lift;
  final double barHeight;

  Color _color(Object? v, _Ctx ctx) {
    if (v is String) {
      switch (v) {
        case 'surface':
          return colors.surface;
        case 'face':
          return colors.face;
        case 'accent':
          return colors.accent;
        case 'selected':
          return colors.selected;
        case 'unselected':
          return colors.unselected;
        case 'rim':
          return colors.rim;
        case 'glassPill':
          return colors.glassPill;
        case 'white':
          return Colors.white;
        case 'black':
          return Colors.black;
        case 'transparent':
          return Colors.transparent;
        default:
          final String hex = v.substring(1);
          final int value = int.parse(hex, radix: 16);
          return Color(hex.length == 6 ? 0xFF000000 | value : value);
      }
    }
    if (v is Map && v['cycle'] is List) {
      final List<dynamic> cycle = v['cycle'] as List;
      return _color(cycle[ctx.i % cycle.length], ctx);
    }
    if (v is Map && v['color'] != null) {
      final Color base = _color(v['color'], ctx);
      final Object? alpha = v['alpha'];
      if (alpha is num) {
        return base.withValues(alpha: alpha.toDouble().clamp(0.0, 1.0));
      }
      return base;
    }
    return colors.face;
  }

  Paint? _fillPaint(Map<String, Object?> step, _Ctx ctx, Rect bounds) {
    final Object? fill = step['fill'];
    if (fill == null) return null;
    final Paint paint = Paint()..style = PaintingStyle.fill;
    if (fill is Map && fill['gradient'] is Map) {
      final Map<dynamic, dynamic> g = fill['gradient'] as Map;
      final List<Color> cols = <Color>[
        for (final Object? c in (g['colors'] as List)) _color(c, ctx),
      ];
      final List<double>? stops = g['stops'] is List
          ? <double>[
              for (final Object? s in (g['stops'] as List))
                (s as num).toDouble().clamp(0.0, 1.0),
            ]
          : null;
      final double angle = ctx.eval(g['angle'], 90) * math.pi / 180;
      final Offset dir = Offset(math.cos(angle), math.sin(angle));
      final double extent =
          (bounds.width * dir.dx.abs() + bounds.height * dir.dy.abs()) / 2;
      paint.shader = LinearGradient(colors: cols, stops: stops).createShader(
        Rect.fromCenter(
          center: bounds.center,
          width: math.max(1, extent * 2 * dir.dx.abs()),
          height: math.max(1, extent * 2 * dir.dy.abs()),
        ),
      );
    } else {
      paint.color = _color(fill, ctx);
    }
    final double alpha = ctx.eval(step['alpha'], 1);
    if (alpha < 1) {
      paint.color = paint.color.withValues(
          alpha: (paint.color.a * alpha).clamp(0.0, 1.0));
    }
    return paint;
  }

  Paint? _strokePaint(Map<String, Object?> step, _Ctx ctx) {
    final Object? stroke = step['stroke'];
    if (stroke is! Map) return null;
    return Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth =
          ctx.eval(stroke['width'], 1).clamp(0.0, 6.0).toDouble()
      ..color = _color(stroke['color'], ctx)
      ..strokeCap = StrokeCap.round;
  }

  String _repeatOf(Map<String, Object?> step) =>
      '${step['repeat'] ?? 'once'}';

  double _anchorX(Map<String, Object?> step, _Ctx ctx) =>
      _repeatOf(step) == 'each' ? ctx.cellX : ctx.selX;

  /// Neighbour-safe width for a per-cell / selected adornment.
  /// The shipped programs used absolute dp sizes (a 56dp disc,
  /// an 88dp capsule, a 1.7-cell pill) with no cell/bar clamp:
  /// at 7 cells, in the mini preview, or with a fine parameter
  /// at its maximum they covered neighbouring glyphs. The
  /// legacy renderer capped knobs at cell+8 and wide pills at
  /// cell+18; the generic renderer now applies the same caps
  /// to every program, including definitions already imported
  /// with the old steps, so old files heal without re-import.
  double _capAdornmentW(Map<String, Object?> step, _Ctx ctx, double raw) {
    final String repeat = _repeatOf(step);
    if (repeat == 'once' || !raw.isFinite) return math.max(0, raw);
    final double cap =
        repeat == 'selected' ? ctx.cellW + 18 : ctx.cellW + 4;
    return raw.clamp(0.0, math.max(18.0, cap)).toDouble();
  }

  double _capAdornmentH(Map<String, Object?> step, _Ctx ctx, double raw) {
    if (_repeatOf(step) == 'once' || !raw.isFinite) {
      return math.max(0, raw);
    }
    // A disc/pill may protrude into the lift, but its height
    // stays within the bar face (+2): the 56dp bump disc in
    // the 46dp preview face, a 66dp drawer tab and a 62dp
    // stack card all shrink instead of swallowing the row.
    return raw.clamp(0.0, math.max(18.0, ctx.barHeight - 2)).toDouble();
  }

  /// Caps + neighbour-clamps a rect adornment around its
  /// centre: first/last cells shrink toward the neighbour
  /// label edge instead of shifting over it (the legacy
  /// pillGeometry rule, with the 14dp label margin scaled
  /// down for the mini preview's narrower cells).
  Rect _fitAdornmentRect(
      Map<String, Object?> step, _Ctx ctx, Rect raw) {
    if (_repeatOf(step) == 'once') return raw;
    final double w = _capAdornmentW(step, ctx, raw.width);
    final double h = _capAdornmentH(step, ctx, raw.height);
    double x = raw.center.dx - w / 2;
    double y = raw.center.dy - h / 2;
    double width = w;
    final double anchor = _anchorX(step, ctx);
    final double margin =
        (14 * ctx.cellW / 60).clamp(4.0, 14.0).toDouble();
    final double leftLimit = anchor - ctx.cellW + margin;
    final double rightLimit = anchor + ctx.cellW - margin;
    if (x < leftLimit) {
      width -= leftLimit - x;
      x = leftLimit;
    }
    if (x + width > rightLimit) width = rightLimit - x;
    width = math.max(12.0, width);
    x = x.clamp(2.0, math.max(2.0, ctx.size.width - width - 2)).toDouble();
    y = y
        .clamp(0.0,
            math.max(0.0, ctx.lift + ctx.barHeight + 16 - h))
        .toDouble();
    return Rect.fromLTWH(x, y, width, h);
  }

  /// Caps a circle/ellipse centre + diameter: neighbour room,
  /// bar height and the room to the bar ends all apply, so a
  /// first/last disc shrinks in place instead of shearing on
  /// the bar edge or pressing the neighbour.
  (Offset, double, double) _fitAdornmentOval(
      Map<String, Object?> step, _Ctx ctx, Offset center, double w,
      double h) {
    if (_repeatOf(step) == 'once') return (center, w, h);
    double width = _capAdornmentW(step, ctx, w);
    double height = _capAdornmentH(step, ctx, h);
    if (w == h) {
      // True circles stay circular under the caps.
      final double d = math.min(width, height);
      width = d;
      height = d;
    }
    final double room =
        2 * math.min(center.dx, ctx.size.width - center.dx) - 4;
    if (room > 12 && width > room) {
      final double scale = room / width;
      width = room;
      if (w == h) height = width;
      else height *= scale;
    }
    // An offset selected circle (zipper pull ring) stays
    // within its own cell's neighbour-safe span instead of
    // drifting into the next cell in the mini preview.
    final double anchor = _anchorX(step, ctx);
    final double anchorRoom = ctx.cellW / 2 + 12;
    final double cx = center.dx
        .clamp(
            math.max(width / 2 + 1, anchor - anchorRoom),
            math.min(ctx.size.width - width / 2 - 1,
                anchor + anchorRoom))
        .toDouble();
    final double cy = center.dy
        .clamp(height / 2, ctx.lift + ctx.barHeight + 8)
        .toDouble();
    return (Offset(cx, cy), width, height);
  }


  Offset _clampLinePoint(_Ctx ctx, Object? x, Object? y) => Offset(
        ctx
            .eval(x)
            .clamp(2.0, math.max(2.0, ctx.size.width - 2))
            .toDouble(),
        ctx.eval(y).clamp(0.0, ctx.lift + ctx.barHeight).toDouble(),
      );

  Path _pathFor(Map<String, Object?> step, _Ctx ctx) {
    final String op = '${step['op']}';
    final Path path = Path();
    switch (op) {
      case 'rrect':
        final Rect rect = _fitAdornmentRect(
          step,
          ctx,
          Rect.fromLTWH(
            ctx.eval(step['x']),
            ctx.eval(step['y']),
            ctx.eval(step['w']),
            ctx.eval(step['h']),
          ),
        );
        path.addRRect(RRect.fromRectAndRadius(
            rect,
            Radius.circular(ctx
                .eval(step['r'])
                .clamp(0.0, math.min(rect.width, rect.height) / 2)
                .toDouble())));
      case 'circle':
        final double diameter = ctx.eval(step['r']) * 2;
        final (Offset center, double w, double h) = _fitAdornmentOval(
          step,
          ctx,
          Offset(ctx.eval(step['cx']), ctx.eval(step['cy'])),
          diameter,
          diameter,
        );
        path.addOval(Rect.fromCenter(
            center: center, width: w, height: h));
      case 'ellipse':
        final (Offset center, double w, double h) = _fitAdornmentOval(
          step,
          ctx,
          Offset(ctx.eval(step['cx']), ctx.eval(step['cy'])),
          ctx.eval(step['w']),
          ctx.eval(step['h']),
        );
        path.addOval(Rect.fromCenter(
            center: center, width: w, height: h));
      case 'polygon':
        final List<dynamic> points = step['points'] as List;
        final List<Offset> raw = <Offset>[];
        for (final Object? point in points) {
          final List<dynamic> pair = point as List;
          raw.add(Offset(ctx.eval(pair[0]), ctx.eval(pair[1])));
        }
        double minX = raw.first.dx;
        double maxX = raw.first.dx;
        double minY = raw.first.dy;
        double maxY = raw.first.dy;
        for (final Offset point in raw) {
          minX = math.min(minX, point.dx);
          maxX = math.max(maxX, point.dx);
          minY = math.min(minY, point.dy);
          maxY = math.max(maxY, point.dy);
        }
        // Selected/each polygons (ribbon bookmark) shrink
        // around their anchor to the same neighbour-safe
        // width as rects; once polygons (curtain/origami
        // faces) only clamp inside the bar.
        final bool adornment = _repeatOf(step) != 'once';
        final double rawW = math.max(1.0, maxX - minX);
        final double rawH = math.max(1.0, maxY - minY);
        final double scaleX = adornment
            ? math.min(1.0, _capAdornmentW(step, ctx, rawW) / rawW)
            : 1.0;
        final double scaleY = adornment
            ? math.min(
                1.0, (ctx.barHeight - 2) / rawH)
            : 1.0;
        final double anchor = _anchorX(step, ctx);
        for (int i = 0; i < raw.length; i++) {
          final double x = (anchor + (raw[i].dx - anchor) * scaleX)
              .clamp(adornment ? 2.0 : 0.0,
                  ctx.size.width - (adornment ? 2.0 : 0.0))
              .toDouble();
          final double y =
              (minY + (raw[i].dy - minY) * scaleY)
                  .clamp(
                      0.0,
                      ctx.lift +
                          ctx.barHeight +
                          (adornment ? 16.0 : 0.0))
                  .toDouble();
          if (i == 0) {
            path.moveTo(x, y);
          } else {
            path.lineTo(x, y);
          }
        }
        path.close();
      case 'waveBar':
        final double y = ctx.eval(step['y']);
        final double h = ctx.eval(step['h']);
        final double amp =
            ctx.eval(step['amplitude'], 4.5).clamp(0.0, 12.0).toDouble();
        final double len = math.max(10, ctx.eval(step['wavelength'], 72));
        final double w = ctx.size.width;
        path.moveTo(0, y + amp);
        for (double x = 0; x <= w; x += 4) {
          final double yy =
              y + amp * (1 - math.cos((x - ctx.selX) / len * 2 * math.pi)) / 2;
          path.lineTo(x, yy);
        }
        path
          ..lineTo(w, y + h)
          ..lineTo(0, y + h)
          ..close();
      case 'bumpBar':
      case 'notchBar':
        final double y = ctx.eval(step['y']);
        final double h = ctx.eval(step['h']);
        final double rawBumpW = ctx.eval(step['bumpW'], ctx.cellW);
        // Full-width arches (crescent/arcDock) keep their
        // span; a per-selection bump/notch dip caps at the
        // neighbour-safe pill width.
        final double bumpW = rawBumpW >= ctx.size.width * 0.8
            ? rawBumpW
            : math.min(rawBumpW, ctx.cellW + 18);
        final double bumpH = ctx
            .eval(step['bumpH'], 20)
            .clamp(0.0, ctx.lift + 12)
            .toDouble();
        final double sign = op == 'bumpBar' ? -1 : 1;
        final double w = ctx.size.width;
        final double x0 = (ctx.selX - bumpW / 2).clamp(0.0, w);
        final double x1 = (ctx.selX + bumpW / 2).clamp(0.0, w);
        path
          ..moveTo(0, y)
          ..lineTo(x0, y)
          ..quadraticBezierTo(
              ctx.selX, y + sign * bumpH * 2, x1, y)
          ..lineTo(w, y)
          ..lineTo(w, y + h)
          ..lineTo(0, y + h)
          ..close();
      case 'dualBar':
        final double y = ctx.eval(step['y']);
        final double h = ctx.eval(step['h']);
        final double gap = ctx
            .eval(step['gapHalf'], 27)
            .clamp(0.0, (ctx.cellW + 8) / 2)
            .toDouble();
        final double w = ctx.size.width;
        final double r = ctx
            .eval(step['r'], 28)
            .clamp(0.0, ctx.barHeight / 2)
            .toDouble();
        final double leftEnd = (ctx.selX - gap).clamp(0.0, w);
        final double rightStart = (ctx.selX + gap).clamp(0.0, w);
        if (leftEnd > 4) {
          path.addRRect(RRect.fromRectAndCorners(
            Rect.fromLTWH(0, y, leftEnd, h),
            topLeft: Radius.circular(r),
            bottomLeft: Radius.circular(r),
            topRight: Radius.circular(r * 0.7),
            bottomRight: Radius.circular(r * 0.7),
          ));
        }
        if (w - rightStart > 4) {
          path.addRRect(RRect.fromRectAndCorners(
            Rect.fromLTWH(rightStart, y, w - rightStart, h),
            topRight: Radius.circular(r),
            bottomRight: Radius.circular(r),
            topLeft: Radius.circular(r * 0.7),
            bottomLeft: Radius.circular(r * 0.7),
          ));
        }
      default:
        break;
    }
    return path;
  }

  void _drawStep(Canvas canvas, Map<String, Object?> step, _Ctx ctx) {
    final String op = '${step['op']}';
    // Motion transforms around the anchor (cell / selection /
    // bar centre).
    final String repeat = '${step['repeat'] ?? 'once'}';
    final Offset anchor = repeat == 'each'
        ? Offset(ctx.cellX, ctx.lift + ctx.barHeight / 2)
        : repeat == 'selected'
            ? Offset(ctx.selX, ctx.lift + ctx.barHeight / 2)
            : Offset(ctx.size.width / 2, ctx.lift + ctx.barHeight / 2);
    final double tilt = (ctx.eval(step['tiltByDistance']) *
            (repeat == 'each' ? ctx.dist.clamp(-2.0, 2.0) : 0))
        .clamp(-16.0, 16.0)
        .toDouble();
    final double liftBy = (ctx.eval(step['liftByDistance']) *
            (repeat == 'each' ? ctx.near : 1))
        .clamp(-16.0, 16.0)
        .toDouble();
    final double scale = (1 +
            ctx.eval(step['scaleByDistance']) *
                (repeat == 'each' ? ctx.near : 0))
        .clamp(0.85, 1.15)
        .toDouble();
    final double opacity = (1 -
            ctx.eval(step['opacityByDistance']) *
                (repeat == 'each' ? (1 - ctx.near) : 0))
        .clamp(0.0, 1.0)
        .toDouble();
    canvas.save();
    if (opacity < 1) {
      canvas.saveLayer(
        Offset.zero & ctx.size,
        Paint()..color = Colors.white.withValues(alpha: opacity),
      );
    }
    canvas.translate(anchor.dx, anchor.dy - liftBy);
    if (tilt != 0) canvas.rotate(tilt * math.pi / 180);
    if (scale != 1) canvas.scale(scale);
    canvas.translate(-anchor.dx, -anchor.dy);

    void paintPath(Path path) {
      final Object? shadow = step['shadow'];
      if (shadow is Map) {
        canvas.drawShadow(
          path.shift(Offset(
              0,
              ctx
                  .eval(shadow['dy'], 3)
                  .clamp(-8.0, 8.0)
                  .toDouble())),
          _color(shadow['color'] ?? 'black', ctx),
          ctx.eval(shadow['blur'], 6).clamp(0.0, 16.0).toDouble(),
          false,
        );
      }
      final Paint? fill = _fillPaint(step, ctx, path.getBounds());
      if (fill != null) canvas.drawPath(path, fill);
      final Paint? stroke = _strokePaint(step, ctx);
      if (stroke != null) canvas.drawPath(path, stroke);
    }

    switch (op) {
      case 'line':
        final Paint paint = _strokePaint(step, ctx) ??
            (Paint()
              ..style = PaintingStyle.stroke
              ..strokeWidth = ctx.eval(step['width'], 2)
              ..strokeCap = StrokeCap.round
              ..color = _color(step['fill'] ?? 'accent', ctx));
        canvas.drawLine(
          _clampLinePoint(ctx, step['x1'], step['y1']),
          _clampLinePoint(ctx, step['x2'], step['y2']),
          paint,
        );
      case 'arc':
        final Paint paint = _strokePaint(step, ctx) ??
            (Paint()
              ..style = PaintingStyle.stroke
              ..strokeWidth = ctx.eval(step['width'], 2)
              ..strokeCap = StrokeCap.round
              ..color = _color(step['fill'] ?? 'accent', ctx));
        final double arcDiameter = ctx.eval(step['r']) * 2;
        final (Offset arcCenter, double arcW, double arcH) =
            _fitAdornmentOval(
          step,
          ctx,
          Offset(ctx.eval(step['cx']), ctx.eval(step['cy'])),
          arcDiameter,
          arcDiameter,
        );
        canvas.drawArc(
          Rect.fromCenter(
              center: arcCenter, width: arcW, height: arcH),
          ctx.eval(step['start'], -90) * math.pi / 180,
          ctx.eval(step['sweep'], 360) * math.pi / 180,
          false,
          paint,
        );
      case 'teeth':
        _drawTeeth(canvas, step, ctx);
      case 'zipperPull':
        _drawZipperPull(
          canvas,
          _fitAdornmentRect(
            step,
            ctx,
            Rect.fromLTWH(
              ctx.eval(step['x']),
              ctx.eval(step['y']),
              ctx.eval(step['w']),
              ctx.eval(step['h']),
            ),
          ),
        );
      case 'ribs':
        final Offset c = Offset(ctx.eval(step['cx']), ctx.eval(step['cy']));
        final double r = ctx
            .eval(step['r'])
            .clamp(0.0, ctx.barHeight + 6)
            .toDouble();
        final int count = ctx.eval(step['count'], 13).round().clamp(1, 41);
        final double spread = ctx.eval(step['spread'], 120);
        final Paint paint = _strokePaint(step, ctx) ??
            (Paint()
              ..style = PaintingStyle.stroke
              ..strokeWidth = ctx.eval(step['width'], 1.5)
              ..strokeCap = StrokeCap.round
              ..color = _color(step['fill'] ?? 'rim', ctx));
        for (int i = 0; i < count; i++) {
          final double t = count == 1 ? 0.5 : i / (count - 1);
          final double angle =
              (-90 - spread / 2 + spread * t) * math.pi / 180;
          canvas.drawLine(
              c, c + Offset(math.cos(angle), math.sin(angle)) * r, paint);
        }
      case 'ticks':
        final double y = ctx.eval(step['y']);
        final double len = ctx
            .eval(step['len'], 14)
            .clamp(0.0, math.max(8.0, ctx.cellW - 6))
            .toDouble();
        final double x = repeat == 'each' ? ctx.cellX : ctx.selX;
        final Paint paint = Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = ctx
              .eval(step['thickness'], 3)
              .clamp(0.0, 6.0)
              .toDouble()
          ..strokeCap = StrokeCap.round
          ..color = _color(step['fill'] ?? 'unselected', ctx);
        canvas.drawLine(Offset(x - len / 2, y), Offset(x + len / 2, y), paint);
      default:
        paintPath(_pathFor(step, ctx));
    }
    if (opacity < 1) canvas.restore();
    canvas.restore();
  }

  /// Zipper track: black woven tapes with gold stitching,
  /// two half-pitch-offset antique-bronze tooth rows
  /// interlocking ahead of the slider (right) and splaying
  /// open behind its jaw (left), riveted end stops. This is
  /// the legacy face painter expressed as the `teeth` op so
  /// program presets keep the仿真 track, not a simplified
  /// tape. [openWidth] is the pull length: teeth part left
  /// of the jaw mouth only.
  void _drawTeeth(Canvas canvas, Map<String, Object?> step, _Ctx ctx) {
    final double midY = ctx
        .eval(step['y'])
        .clamp(ctx.lift + 8, ctx.lift + ctx.barHeight - 8)
        .toDouble();
    final double pitch = ctx
        .eval(step['pitch'], 10)
        .clamp(4.0, math.max(4.0, ctx.cellW / 2))
        .toDouble();
    final double toothH =
        ctx.eval(step['toothH'], 7.6).clamp(0.0, 12.0).toDouble();
    final double openW = ctx
        .eval(step['openWidth'], 46)
        .clamp(0.0, ctx.cellW + 24)
        .toDouble();
    final double scale = (ctx.barHeight / 64).clamp(0.55, 1.15).toDouble();
    final double left = 10 * scale;
    final double right = ctx.size.width - 10 * scale;
    double openAt(double x) {
      final double jaw = ctx.selX - openW / 2 + 4;
      return x < jaw
          ? ((jaw - x) / 60).clamp(0.0, 1.0).toDouble() * 2 * scale
          : 0;
    }

    const Color bronzeEdge = Color(0xFF3A2C1B);
    const Color bronzeDark = Color(0xFF5C4630);
    const Color bronzeMid = Color(0xFF8C6F47);
    const Color bronzeLight = Color(0xFFD9BC8A);
    const Color bronzePale = Color(0xFFF0DDB4);
    final Paint tapePaint = Paint()
      ..color = const Color(0xFF17181C).withValues(
          alpha: (0.72 + 0.20 * colors.glassPill.a).clamp(0.0, 1.0));
    for (final double sign in <double>[-1, 1]) {
      final Path tape = Path();
      for (double x = left; x <= right; x += 8) {
        final double y = midY + sign * (4 + openAt(x)) * scale;
        if (x == left) {
          tape.moveTo(x, y);
        } else {
          tape.lineTo(x, y);
        }
      }
      for (double x = right; x >= left; x -= 8) {
        tape.lineTo(x, midY + sign * (8 + openAt(x)) * scale);
      }
      tape.close();
      canvas.drawPath(tape, tapePaint);
      canvas.save();
      canvas.clipPath(tape);
      final Paint weave = Paint()
        ..color = Colors.white.withAlpha(16)
        ..strokeWidth = 1;
      for (double x = left - 16; x < right + 16; x += 4) {
        canvas.drawLine(Offset(x, midY + sign * 2 * scale),
            Offset(x + 8, midY + sign * 10 * scale), weave);
        canvas.drawLine(Offset(x + 8, midY + sign * 2 * scale),
            Offset(x, midY + sign * 10 * scale), weave);
      }
      canvas.restore();
      for (final double edge in <double>[4, 8]) {
        final Paint piping = Paint()
          ..color = Colors.black.withAlpha(130)
          ..strokeWidth = 1;
        for (double x = left; x < right - 8; x += 8) {
          canvas.drawLine(
              Offset(x, midY + sign * (edge + openAt(x)) * scale),
              Offset(
                  x + 8,
                  midY +
                      sign * (edge + openAt(x + 8)) * scale),
              piping);
        }
      }
      final Paint stitch = Paint()
        ..color = const Color(0xFFC9A25F).withValues(
            alpha: (0.60 + 0.25 * colors.glassPill.a)
                .clamp(0.0, 1.0))
        ..strokeWidth = 1.3
        ..strokeCap = StrokeCap.round;
      for (double x = left + 3; x < right - 4; x += 9) {
        canvas.drawLine(
            Offset(x, midY + sign * (6 + openAt(x)) * scale),
            Offset(
                x + 4.5,
                midY + sign * (6 + openAt(x + 4.5)) * scale),
            stitch);
      }
    }
    final Paint toothShadow = Paint()
      ..color = Colors.black.withAlpha(colors.dark ? 120 : 85);
    final double hs = toothH / 7.6 * scale;
    final double ws = pitch / 10;
    void drawTooth(double xc, double sign, double open) {
      final double neckY = midY - sign * 6.2 * hs - sign * open;
      final double headY = midY + sign * 1.4 * hs - sign * open;
      final double shoulderY = headY - sign * 2.8 * hs;
      Path body(double dx, double dy) => Path()
        ..moveTo(xc - 2.3 * ws + dx, neckY + dy)
        ..lineTo(xc + 2.3 * ws + dx, neckY + dy)
        ..lineTo(xc + 3.8 * ws + dx, shoulderY + dy)
        ..quadraticBezierTo(xc + 3.8 * ws + dx, headY + dy,
            xc + 1.8 * ws + dx, headY + dy)
        ..lineTo(xc - 1.8 * ws + dx, headY + dy)
        ..quadraticBezierTo(xc - 3.8 * ws + dx, headY + dy,
            xc - 3.8 * ws + dx, shoulderY + dy)
        ..close();
      canvas.drawPath(body(0, 1), toothShadow);
      canvas.drawPath(
          body(0, 0),
          Paint()
            ..shader = const LinearGradient(
              begin: Alignment.centerLeft,
              end: Alignment.centerRight,
              colors: [bronzeLight, bronzeMid, bronzeDark],
              stops: [0, 0.45, 1],
            ).createShader(Rect.fromLTWH(xc - 3.8 * ws,
                math.min(neckY, headY), 7.6 * ws, toothH)));
      canvas.drawPath(
          Path()
            ..moveTo(xc + 0.8 * ws, neckY)
            ..lineTo(xc + 2.3 * ws, neckY)
            ..lineTo(xc + 3.8 * ws, shoulderY)
            ..quadraticBezierTo(
                xc + 3.8 * ws, headY, xc + 1.8 * ws, headY)
            ..lineTo(xc + 0.8 * ws, headY)
            ..close(),
          Paint()..color = bronzeEdge.withValues(alpha: 0.45));
      canvas.drawLine(
          Offset(xc, neckY + sign * 1.2 * hs),
          Offset(xc, headY - sign * 1.6 * hs),
          Paint()
            ..color = bronzeEdge.withValues(alpha: 0.55)
            ..strokeWidth = 1);
      canvas.drawLine(
          Offset(xc - 2.4 * ws, headY - sign * 1.1 * hs),
          Offset(xc + 0.6 * ws, headY - sign * 1.1 * hs),
          Paint()
            ..color = bronzePale.withValues(alpha: 0.85)
            ..strokeWidth = 1.3
            ..strokeCap = StrokeCap.round);
    }

    for (double x = left + pitch * 0.75;
        x < right - 4;
        x += pitch) {
      drawTooth(x, 1, openAt(x));
      if (x + pitch / 2 < right - 4) {
        drawTooth(x + pitch / 2, -1, openAt(x + pitch / 2));
      }
    }
    for (final double x in <double>[left, right - 7 * scale]) {
      final double open = openAt(x + 3.5 * scale);
      final RRect stop = RRect.fromRectAndRadius(
          Rect.fromLTWH(x, midY - (7 + open) * scale,
              7 * scale, (14 + 2 * open) * scale),
          Radius.circular(2 * scale));
      canvas.drawRRect(
          stop.shift(const Offset(0, 1)), toothShadow);
      canvas.drawRRect(
          stop,
          Paint()
            ..shader = const LinearGradient(
              begin: Alignment.centerLeft,
              end: Alignment.centerRight,
              colors: [bronzeLight, bronzeMid, bronzeEdge],
            ).createShader(stop.outerRect));
      canvas.drawCircle(
          Offset(x + 3.5 * scale, midY),
          1.6 * scale,
          Paint()..color = bronzeEdge.withValues(alpha: 0.8));
      canvas.drawCircle(
          Offset(x + 3 * scale, midY - 0.6 * scale),
          0.7 * scale,
          Paint()..color = bronzePale.withValues(alpha: 0.9));
    }
  }

  /// The仿真 zipper pull (`zipperPull` op): horizontal
  /// antique-bronze plate with stamped recess (icon+name
  /// ride it, drawn by the host row above), jaw mouth at
  /// the left end, narrow neck with punched frame slot and
  /// torus pull ring at the right end, shoulder rivets,
  /// brushed streaks and bevelled rims — the legacy
  /// _ZipperSliderPainter geometry, scaled into [rect] so
  /// the mini preview keeps every detail proportionally.
  /// Metal alpha floors under liquid glass (glassPill alpha
  /// is the host's translucency signal) so the ivory
  /// foreground keeps its contrast pair.
  void _drawZipperPull(Canvas canvas, Rect rect) {
    final double w = rect.width;
    final double h = rect.height;
    if (w < 18 || h < 14) return;
    final double alpha =
        (0.80 + 0.20 * colors.glassPill.a).clamp(0.0, 1.0);
    Color c(Color color, [double opacity = 1]) =>
        color.withValues(alpha: (opacity * alpha).clamp(0.0, 1.0));
    const Color bronzeEdge = Color(0xFF3A2C1B);
    const Color bronzeDark = Color(0xFF5C4630);
    const Color bronzeMid = Color(0xFF8C6F47);
    const Color bronzeLight = Color(0xFFD9BC8A);
    const Color bronzePale = Color(0xFFF0DDB4);
    const Color gunmetal = Color(0xFF45413B);
    final double sx = w / 88;
    final double sy = h / 46;
    final double s = math.min(sx, sy);
    canvas.save();
    canvas.translate(rect.left, rect.top);
    final double cy = h / 2;
    Path plate(double inset) {
      final double left = (1 + inset) * sx;
      final double top = (3 + inset) * sy;
      final double bottom = h - (3 + inset) * sy;
      final double shoulderX = w - (22 + inset) * sx;
      final double neckX = w - (9 + inset) * sx;
      final double neckTop = cy - (10 - inset * 0.6) * sy;
      final double neckBottom = cy + (10 - inset * 0.6) * sy;
      return Path()
        ..moveTo(left + 9 * sx, top)
        ..lineTo(shoulderX - 6 * sx, top)
        ..cubicTo(shoulderX + 4 * sx, top, neckX - 4 * sx,
            neckTop - 3 * sy, neckX, neckTop)
        ..lineTo(neckX, neckBottom)
        ..cubicTo(neckX - 4 * sx, neckBottom + 3 * sy,
            shoulderX + 4 * sx, bottom, shoulderX - 6 * sx,
            bottom)
        ..lineTo(left + 9 * sx, bottom)
        ..quadraticBezierTo(
            left, bottom, left, bottom - 9 * sy)
        ..lineTo(left, top + 9 * sy)
        ..quadraticBezierTo(left, top, left + 9 * sx, top)
        ..close();
    }

    final Path body = plate(0);
    final RRect slot = RRect.fromRectAndRadius(
        Rect.fromCenter(
            center: Offset(w - 13.5 * sx, cy),
            width: math.max(2.5, 5 * sx),
            height: 15 * sy),
        Radius.circular(2.5 * s));
    final Path punched = Path.combine(
        PathOperation.difference, body, Path()..addRRect(slot));
    canvas.drawShadow(punched,
        Colors.black.withAlpha(colors.dark ? 170 : 120), 7, false);
    canvas.drawPath(
        punched,
        Paint()
          ..shader = LinearGradient(
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
            colors: [
              c(bronzeLight),
              c(bronzeMid),
              c(bronzeDark),
              c(gunmetal),
            ],
            stops: const [0, 0.34, 0.72, 1],
          ).createShader(Rect.fromLTWH(0, 0, w, h)));
    canvas.save();
    canvas.clipPath(punched);
    canvas.drawRect(
        Rect.fromLTWH(0, 0, w, h),
        Paint()
          ..shader = LinearGradient(
            begin: Alignment.centerLeft,
            end: Alignment.centerRight,
            colors: [
              Colors.black.withValues(alpha: 0.22 * alpha),
              Colors.white.withValues(alpha: 0.16 * alpha),
              Colors.white.withValues(alpha: 0),
              Colors.black.withValues(alpha: 0.26 * alpha),
            ],
            stops: const [0, 0.3, 0.62, 1],
          ).createShader(Rect.fromLTWH(0, 0, w, h)));
    for (double y = 5 * sy; y < h - 3 * sy; y += 3 * sy) {
      canvas.drawLine(
          Offset(2 * sx, y),
          Offset(w - 10 * sx, y),
          Paint()
            ..color = ((y / sy) % 6 < 3
                    ? Colors.white
                    : Colors.black)
                .withValues(alpha: 0.05 * alpha)
            ..strokeWidth = 1);
    }
    canvas.restore();
    final RRect recess = RRect.fromRectAndRadius(
        Rect.fromLTRB(
            6 * sx, 7.5 * sy, w - 25 * sx, h - 7.5 * sy),
        Radius.circular(8 * s));
    canvas.drawRRect(
        recess,
        Paint()
          ..shader = LinearGradient(
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
            colors: [
              c(const Color(0xFF4A3823)),
              c(const Color(0xFF654E31)),
              c(const Color(0xFF3E2F1E)),
            ],
          ).createShader(recess.outerRect));
    canvas.drawRRect(
        recess,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1.1
          ..color = c(bronzeEdge, 0.85));
    canvas.drawRRect(
        recess.deflate(1.2 * s),
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 0.8
          ..color = c(bronzePale, 0.35));
    for (final double dy in <double>[-1, 1]) {
      final Offset rivet =
          Offset(10.5 * sx, cy + dy * (h / 2 - 8 * sy));
      canvas.drawCircle(
          rivet, 2 * s, Paint()..color = c(bronzeDark));
      canvas.drawCircle(
          rivet + Offset(-0.6 * s, -0.6 * s),
          0.8 * s,
          Paint()..color = c(bronzePale, 0.9));
    }
    final RRect mouth = RRect.fromRectAndRadius(
        Rect.fromCenter(
            center: Offset(4.2 * sx, cy),
            width: math.max(1.6, 3.2 * sx),
            height: h * 0.52),
        Radius.circular(1.6 * s));
    canvas.drawRRect(mouth,
        Paint()..color = c(const Color(0xFF1D150C), 0.95));
    canvas.drawLine(
        Offset(7 * sx, cy - h * 0.26),
        Offset(7 * sx, cy + h * 0.26),
        Paint()
          ..color = c(bronzePale, 0.7)
          ..strokeWidth = 1.1
          ..strokeCap = StrokeCap.round);
    canvas.drawPath(
        body,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1.2
          ..color = c(bronzeEdge, 0.9));
    canvas.drawPath(
        plate(1.6),
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 0.8
          ..color = c(bronzePale, 0.45));
    canvas.drawRRect(
        slot,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1.2
          ..color = c(bronzeEdge, 0.9));
    canvas.drawRRect(
        slot.shift(Offset(0.9 * sx, 0)),
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 0.8
          ..color = c(bronzePale, 0.5));
    canvas.drawRect(
        Rect.fromLTWH(
            w - 15 * sx, cy - 3 * sy, 7 * sx, 6 * sy),
        Paint()
          ..shader = LinearGradient(
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
            colors: [c(bronzeLight), c(bronzeDark)],
          ).createShader(Rect.fromLTWH(
              w - 15 * sx, cy - 3 * sy, 7 * sx, 6 * sy)));
    final Offset ringCentre = Offset(w - 7.5 * sx, cy);
    canvas.drawCircle(
        ringCentre + Offset(0, 1.5 * sy),
        5.6 * s,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 3.4 * s
          ..color =
              Colors.black.withAlpha(colors.dark ? 110 : 70));
    canvas.drawCircle(
        ringCentre,
        5.6 * s,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 3.4 * s
          ..shader = LinearGradient(
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
            colors: [c(bronzePale), c(bronzeMid), c(bronzeEdge)],
          ).createShader(Rect.fromCircle(
              center: ringCentre, radius: 7.3 * s)));
    canvas.drawArc(
        Rect.fromCircle(center: ringCentre, radius: 5.6 * s),
        -2.5,
        1.5,
        false,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1.2
          ..strokeCap = StrokeCap.round
          ..color = c(Colors.white, 0.75));
    canvas.restore();
  }

  /// Silhouette path from steps marked clip:true (for the glass
  /// backdrop blur), or null when the program declares none.
  Path? clipPath(Size size) {
    final _Ctx ctx = _Ctx(
      size: size,
      selectedPos: selectedPos,
      itemCount: itemCount,
      lift: lift,
      barHeight: barHeight,
      params: params,
    );
    Path? combined;
    for (final Map<String, Object?> step in program.steps) {
      if (step['clip'] != true) continue;
      final Path p = _pathFor(step, ctx);
      combined = combined == null
          ? p
          : Path.combine(PathOperation.union, combined, p);
    }
    return combined;
  }

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty || itemCount <= 0) return;
    final _Ctx base = _Ctx(
      size: size,
      selectedPos: selectedPos,
      itemCount: itemCount,
      lift: lift,
      barHeight: barHeight,
      params: params,
    );
    for (final Map<String, Object?> step in program.steps) {
      if ('${step['layer'] ?? 'under'}' != layer) continue;
      final String repeat = '${step['repeat'] ?? 'once'}';
      if (repeat == 'each') {
        for (int i = 0; i < itemCount; i++) {
          _drawStep(canvas, step, base.withI(i));
        }
      } else {
        _drawStep(canvas, step, base);
      }
    }
  }

  @override
  bool shouldRepaint(BottomNavDrawPainter old) =>
      old.program != program ||
      old.layer != layer ||
      old.params != params ||
      old.colors != colors ||
      old.selectedPos != selectedPos ||
      old.itemCount != itemCount ||
      old.lift != lift ||
      old.barHeight != barHeight;
}

/// ClipPath clipper over the program's clip steps.
class BottomNavDrawClipper extends CustomClipper<Path> {
  const BottomNavDrawClipper(this.painter);

  final BottomNavDrawPainter painter;

  @override
  Path getClip(Size size) =>
      painter.clipPath(size) ?? (Path()..addRect(Offset.zero & size));

  @override
  bool shouldReclip(BottomNavDrawClipper old) =>
      old.painter.selectedPos != painter.selectedPos ||
      old.painter.program != painter.program ||
      old.painter.params != painter.params;
}

/// Anti-regression geometry audit (2027-01-01): fitted
/// bounds of every selected/each adornment step, computed
/// with the exact fit functions the painter uses, so tests
/// and import/save notes assert the same geometry the bar
/// renders — a morphology cannot silently grow a giant
/// disc over its icon or spill into neighbours again.
/// Each entry is (stepIndex, op, fittedRect); each-steps
/// are evaluated at the selected cell.
List<(int, String, Rect)> bottomNavDrawAdornmentBounds(
  BottomNavDrawProgram program, {
  required Map<String, Object?> params,
  required int selectedIndex,
  int itemCount = 6,
  double barWidth = 360,
  double lift = 24,
  double barHeight = 64,
}) {
  const BottomNavDrawColors colors = BottomNavDrawColors(
    surface: Colors.white,
    face: Colors.white,
    accent: Colors.blue,
    selected: Colors.blue,
    unselected: Colors.grey,
    rim: Colors.grey,
    glassPill: Colors.white,
    dark: false,
  );
  final BottomNavDrawPainter painter = BottomNavDrawPainter(
    program: program,
    layer: 'over',
    params: params,
    colors: colors,
    selectedPos: selectedIndex.toDouble(),
    itemCount: itemCount,
    lift: lift,
    barHeight: barHeight,
  );
  final _Ctx ctx = _Ctx(
    size: Size(barWidth, lift + barHeight + 16),
    selectedPos: selectedIndex.toDouble(),
    itemCount: itemCount,
    lift: lift,
    barHeight: barHeight,
    params: params,
    i: selectedIndex,
  );
  final List<(int, String, Rect)> out = <(int, String, Rect)>[];
  for (int s = 0; s < program.steps.length; s++) {
    final Map<String, Object?> step = program.steps[s];
    if (painter._repeatOf(step) == 'once') continue;
    final String op = '${step['op']}';
    switch (op) {
      case 'rrect':
      case 'zipperPull':
        out.add((s, op, painter._fitAdornmentRect(
          step,
          ctx,
          Rect.fromLTWH(ctx.eval(step['x']), ctx.eval(step['y']),
              ctx.eval(step['w']), ctx.eval(step['h'])),
        )));
      case 'circle':
        final double d = ctx.eval(step['r']) * 2;
        final (Offset center, double w, double h) =
            painter._fitAdornmentOval(step, ctx,
                Offset(ctx.eval(step['cx']), ctx.eval(step['cy'])),
                d, d);
        out.add((s, op,
            Rect.fromCenter(center: center, width: w, height: h)));
      case 'ellipse':
        final (Offset center, double w, double h) =
            painter._fitAdornmentOval(
                step,
                ctx,
                Offset(ctx.eval(step['cx']), ctx.eval(step['cy'])),
                ctx.eval(step['w']),
                ctx.eval(step['h']));
        out.add((s, op,
            Rect.fromCenter(center: center, width: w, height: h)));
      case 'polygon':
        final List<dynamic> points = step['points'] as List;
        double minX = double.infinity;
        double maxX = -double.infinity;
        double minY = double.infinity;
        double maxY = -double.infinity;
        for (final Object? point in points) {
          final List<dynamic> pair = point as List;
          minX = math.min(minX, ctx.eval(pair[0]));
          maxX = math.max(maxX, ctx.eval(pair[0]));
          minY = math.min(minY, ctx.eval(pair[1]));
          maxY = math.max(maxY, ctx.eval(pair[1]));
        }
        final double rawW = math.max(1.0, maxX - minX);
        final double rawH = math.max(1.0, maxY - minY);
        final double w = math.min(
            rawW, painter._capAdornmentW(step, ctx, rawW));
        final double h = math.min(rawH, barHeight - 2);
        final double anchor = painter._anchorX(step, ctx);
        final double left = (anchor - w / 2)
            .clamp(2.0, math.max(2.0, barWidth - 2 - w))
            .toDouble();
        out.add((s, op, Rect.fromLTWH(left, minY, w, h)));
    }
  }
  return out;
}

/// Human-readable clamp notes for import / code-editor
/// save: any adornment whose raw geometry would overflow
/// the neighbour-safe width, the bar height, or the bar
/// edges is named with its raw size and the fitted size it
/// will actually render at (the renderer clamps; nothing
/// covers the icon because adornments paint below the
/// glyph row). Empty = geometry already in bounds.
List<String> bottomNavDrawGeometryNotes(
  BottomNavDrawProgram program,
  Map<String, Object?> params,
) {
  if (!program.isProgram) return const <String>[];
  final Set<String> notes = <String>{};
  for (final (int sel, double width, double lift, double barH)
      in <(int, double, double, double)>[
    (2, 360, 24, 64),
    (0, 360, 24, 64),
    (5, 360, 24, 64),
    (2, 138, 18, 46),
  ]) {
    final List<(int, String, Rect)> bounds =
        bottomNavDrawAdornmentBounds(
      program,
      params: params,
      selectedIndex: sel,
      barWidth: width,
      lift: lift,
      barHeight: barH,
    );
    final double cellW = width / 6;
    for (final (int index, String op, Rect rect) in bounds) {
      final Map<String, Object?> step = program.steps[index];
      final bool each = step['repeat'] == 'each';
      final double capW = cellW + (each ? 4 : 18);
      // Raw size re-evaluated at the same scenario: if the
      // fitted rect is smaller than raw, the step was
      // clamped and the user should hear about it.
      final _Ctx ctx = _Ctx(
        size: Size(width, lift + barH + 16),
        selectedPos: sel.toDouble(),
        itemCount: 6,
        lift: lift,
        barHeight: barH,
        params: params,
        i: sel,
      );
      double rawW = rect.width;
      double rawH = rect.height;
      if (op == 'rrect' || op == 'zipperPull') {
        rawW = ctx.eval(step['w']);
        rawH = ctx.eval(step['h']);
      } else if (op == 'circle') {
        rawW = rawH = ctx.eval(step['r']) * 2;
      } else if (op == 'ellipse') {
        rawW = ctx.eval(step['w']);
        rawH = ctx.eval(step['h']);
      }
      if (rawW > capW + 0.5 || rawH > barH + 16.5) {
        notes.add('draw.steps[$index] $op 尺寸 '
            '${rawW.round()}×${rawH.round()} 超出格宽/栏高安全范围，'
            '渲染时夹取为 ${rect.width.round()}×'
            '${rect.height.round()}（不压邻格、不盖图标）');
      }
    }
  }
  return notes.toList();
}
