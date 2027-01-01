import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

/// Bottom-nav draw programs （绘图指令）: a preset definition can
/// carry a `draw` program — a list of drawing steps the generic
/// renderer in this file interprets on the spot — so a NEW bar
/// morphology ships as a pure import file, no app release.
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
/// icon+label row. Motion fields (tiltByDistance,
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
/// never a silently half-drawn bar. Definitions without a
/// draw program (every pre-existing import file) keep the
/// legacy per-kind renderer exactly as before.
class BottomNavDrawProgram {
  const BottomNavDrawProgram({
    required this.mode,
    required this.steps,
  });

  /// "program": the generic renderer draws this preset.
  /// "legacy": steps are the editable starting point, the
  /// per-kind renderer still draws (builtin presets).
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

/// One draw layer (under or over the icon row) as a widget.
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
      ..strokeWidth = ctx.eval(stroke['width'], 1)
      ..color = _color(stroke['color'], ctx)
      ..strokeCap = StrokeCap.round;
  }

  Path _pathFor(Map<String, Object?> step, _Ctx ctx) {
    final String op = '${step['op']}';
    final Path path = Path();
    switch (op) {
      case 'rrect':
        final Rect rect = Rect.fromLTWH(
          ctx.eval(step['x']),
          ctx.eval(step['y']),
          ctx.eval(step['w']),
          ctx.eval(step['h']),
        );
        path.addRRect(RRect.fromRectAndRadius(
            rect, Radius.circular(ctx.eval(step['r']))));
      case 'circle':
        path.addOval(Rect.fromCircle(
          center: Offset(ctx.eval(step['cx']), ctx.eval(step['cy'])),
          radius: ctx.eval(step['r']),
        ));
      case 'ellipse':
        path.addOval(Rect.fromCenter(
          center: Offset(ctx.eval(step['cx']), ctx.eval(step['cy'])),
          width: ctx.eval(step['w']),
          height: ctx.eval(step['h']),
        ));
      case 'polygon':
        final List<dynamic> points = step['points'] as List;
        for (int i = 0; i < points.length; i++) {
          final List<dynamic> p = points[i] as List;
          final double x = ctx.eval(p[0]);
          final double y = ctx.eval(p[1]);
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
        final double amp = ctx.eval(step['amplitude'], 4.5);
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
        final double bumpW = ctx.eval(step['bumpW'], ctx.cellW);
        final double bumpH = ctx.eval(step['bumpH'], 20);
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
        final double gap = ctx.eval(step['gapHalf'], 27);
        final double w = ctx.size.width;
        final double r = ctx.eval(step['r'], 28);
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
    final double tilt = ctx.eval(step['tiltByDistance']) *
        (repeat == 'each' ? ctx.dist.clamp(-2.0, 2.0) : 0);
    final double liftBy = ctx.eval(step['liftByDistance']) *
        (repeat == 'each' ? ctx.near : 1);
    final double scale = 1 +
        ctx.eval(step['scaleByDistance']) *
            (repeat == 'each' ? ctx.near : 0);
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
          path.shift(Offset(0, ctx.eval(shadow['dy'], 3))),
          _color(shadow['color'] ?? 'black', ctx),
          ctx.eval(shadow['blur'], 6),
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
          Offset(ctx.eval(step['x1']), ctx.eval(step['y1'])),
          Offset(ctx.eval(step['x2']), ctx.eval(step['y2'])),
          paint,
        );
      case 'arc':
        final Paint paint = _strokePaint(step, ctx) ??
            (Paint()
              ..style = PaintingStyle.stroke
              ..strokeWidth = ctx.eval(step['width'], 2)
              ..strokeCap = StrokeCap.round
              ..color = _color(step['fill'] ?? 'accent', ctx));
        canvas.drawArc(
          Rect.fromCircle(
            center: Offset(ctx.eval(step['cx']), ctx.eval(step['cy'])),
            radius: ctx.eval(step['r']),
          ),
          ctx.eval(step['start'], -90) * math.pi / 180,
          ctx.eval(step['sweep'], 360) * math.pi / 180,
          false,
          paint,
        );
      case 'teeth':
        _drawTeeth(canvas, step, ctx);
      case 'ribs':
        final Offset c = Offset(ctx.eval(step['cx']), ctx.eval(step['cy']));
        final double r = ctx.eval(step['r']);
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
        final double len = ctx.eval(step['len'], 14);
        final double x = repeat == 'each' ? ctx.cellX : ctx.selX;
        final Paint paint = Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = ctx.eval(step['thickness'], 3)
          ..strokeCap = StrokeCap.round
          ..color = _color(step['fill'] ?? 'unselected', ctx);
        canvas.drawLine(Offset(x - len / 2, y), Offset(x + len / 2, y), paint);
      default:
        paintPath(_pathFor(step, ctx));
    }
    if (opacity < 1) canvas.restore();
    canvas.restore();
  }

  /// Zipper teeth: two half-pitch-offset bronze rows over a dark
  /// tape, opening around the selection (the slider itself is
  /// composed from rrect/circle steps in the program).
  void _drawTeeth(Canvas canvas, Map<String, Object?> step, _Ctx ctx) {
    final double y = ctx.eval(step['y']);
    final double pitch = math.max(4, ctx.eval(step['pitch'], 10));
    final double toothH = ctx.eval(step['toothH'], 7.6);
    final double openW = ctx.eval(step['openWidth'], 46);
    final double w = ctx.size.width;
    double openAt(double x) {
      final double d = (x - ctx.selX).abs();
      if (d >= openW) return 0;
      return (1 - d / openW) * toothH * 0.55;
    }

    // Tape bands.
    for (final double sign in <double>[-1, 1]) {
      final Path tape = Path();
      for (double x = 0; x <= w; x += 6) {
        final double yy = y + sign * (toothH * 0.32 + openAt(x));
        if (x == 0) {
          tape.moveTo(x, yy);
        } else {
          tape.lineTo(x, yy);
        }
      }
      for (double x = w; x >= 0; x -= 6) {
        tape.lineTo(x, y + sign * (toothH * 0.85 + openAt(x)));
      }
      tape.close();
      canvas.drawPath(
          tape, Paint()..color = const Color(0xFF17181C).withAlpha(235));
      final Paint stitch = Paint()
        ..color = const Color(0xFFC9A25F).withAlpha(215)
        ..strokeWidth = 1
        ..strokeCap = StrokeCap.round;
      for (double x = 2; x < w - 3; x += 6) {
        canvas.drawLine(
          Offset(x, y + sign * (toothH * 0.62 + openAt(x))),
          Offset(x + 3, y + sign * (toothH * 0.62 + openAt(x + 3))),
          stitch,
        );
      }
    }
    const List<Color> bronze = <Color>[
      Color(0xFFE8C98A),
      Color(0xFFB98A4A),
      Color(0xFF6E4F26),
    ];
    void tooth(double xc, double sign) {
      final double open = openAt(xc);
      final double neckY = y - sign * toothH * 0.52 - sign * open;
      final double headY = y + sign * toothH * 0.12 - sign * open;
      final Path body = Path()
        ..moveTo(xc - pitch * 0.16, neckY)
        ..lineTo(xc + pitch * 0.16, neckY)
        ..lineTo(xc + pitch * 0.26, headY - sign * toothH * 0.24)
        ..quadraticBezierTo(
            xc + pitch * 0.26, headY, xc + pitch * 0.12, headY)
        ..lineTo(xc - pitch * 0.12, headY)
        ..quadraticBezierTo(
            xc - pitch * 0.26, headY, xc - pitch * 0.26,
            headY - sign * toothH * 0.24)
        ..close();
      canvas.drawPath(body.shift(const Offset(0, 0.7)),
          Paint()..color = Colors.black.withAlpha(85));
      canvas.drawPath(
        body,
        Paint()
          ..shader = const LinearGradient(colors: bronze).createShader(
              Rect.fromLTWH(xc - pitch * 0.26, y - toothH * 0.6,
                  pitch * 0.52, toothH * 1.2)),
      );
    }

    for (double x = pitch * 0.8; x < w - 3; x += pitch) {
      tooth(x, 1);
      if (x + pitch / 2 < w - 3) tooth(x + pitch / 2, -1);
    }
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
