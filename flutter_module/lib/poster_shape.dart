import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

/// Poster shapes for the 自定义结构 home (and every home poster
/// surface that follows it: poster wall, continue watching, AI
/// row, JS widget rows, banner, editor preview/picker).
///
/// One shape table owns both halves of the contract so a shape can
/// never be stretched by the box it lands in again:
///
/// - [posterShapeHeightRatio] is the height/width ratio a shape is
///   allowed to occupy. Shapes with an intrinsic geometry （圆盘 /
///   椭圆 / 心形 / 星形 / 六边形） ignore the user's 海报比例 option
///   outright — the shape wins. Flexible shapes （拱形 / 胶囊 /
///   斜切） clamp the option into the range where they still read
///   as themselves. Only 圆角矩形 takes the option verbatim.
/// - [PosterShapeClip] draws the clip path for exactly that box,
///   so the path is never asked to deform: a heart is always
///   near-square, a disc always round, whatever the column count
///   or ratio option says. Callers size the box from the ratio
///   table (height = width * ratio, or the reverse) and the
///   poster inside cover-crops (PicImage is BoxFit.cover).
///
/// Stored values from older themes survive: every shape that ever
/// shipped is still in the catalog, and [normalizePosterShape]
/// maps aliases / unknown values to a safe default instead of
/// crashing or rendering nothing.

/// Canonical shape id for a stored value. Unknown or retired
/// values fall back to 圆角矩形； a few obvious aliases map to
/// their shape so hand-edited / imported definitions still work.
String normalizePosterShape(String raw) {
  return switch (raw.trim()) {
    'rounded' || 'rect' || 'rectangle' => 'rounded',
    'arch' => 'arch',
    'capsule' || 'pill' => 'capsule',
    'chamfer' || 'cut' => 'chamfer',
    'hexagon' || 'hex' => 'hexagon',
    'circle' || 'disc' || 'disk' => 'circle',
    'ellipse' || 'oval' => 'ellipse',
    'heart' => 'heart',
    'star' => 'star',
    'list' => 'list',
    _ => 'rounded',
  };
}

/// The 海报比例 option as height/width: 竖版 3:2, 方图 1:1,
/// 宽幅 16:9.
double posterRatioOptionValue(String ratio) {
  return switch (ratio) {
    'square' => 1.0,
    'wide' => 0.5625,
    _ => 1.5,
  };
}

/// True when the shape's own geometry decides the ratio and the
/// 海报比例 option has no say （圆盘 / 椭圆 / 心形 / 星形 /
/// 六边形）, plus 列表 which is a layout, not a poster box.
bool posterShapeHasFixedRatio(String shape) {
  return switch (normalizePosterShape(shape)) {
    'circle' || 'ellipse' || 'heart' || 'star' || 'hexagon' ||
    'list' =>
      true,
    _ => false,
  };
}

/// Effective height/width ratio for [shape] under the [ratio]
/// option. This is the single place the combination is resolved:
///
/// - 圆角矩形： the option verbatim (1.5 / 1.0 / 0.5625).
/// - 拱形： clamped to 1.15–1.5 (a squat arch reads as a blob;
///   taller than 3:2 the semicircle top gets lost).
/// - 胶囊： clamped to 1.35–1.6 (a capsule needs straight sides
///   between its two semicircles).
/// - 斜切： clamped to 0.75–1.5 (wider than 4:3 the cut corners
///   eat the whole short edge).
/// - 圆盘 1.0, 椭圆 1.25 (a moderate vertical ellipse), 心形
///   0.92 (near-square, a touch wider than tall like a drawn
///   heart), 星形 0.95 (a five-point star's bounding box),
///   六边形 1.1547 (a regular pointy-top hexagon, 2/√3):
///   fixed, option ignored.
/// - 列表： 0.42, only used to size its picker/preview mock; the
///   wall itself renders rows, not a poster box.
double posterShapeHeightRatio({
  required String shape,
  required String ratio,
}) {
  final double option = posterRatioOptionValue(ratio);
  return switch (normalizePosterShape(shape)) {
    'arch' => option.clamp(1.15, 1.5).toDouble(),
    'capsule' => option.clamp(1.35, 1.6).toDouble(),
    'chamfer' => option.clamp(0.75, 1.5).toDouble(),
    'hexagon' => 1.1547,
    'circle' => 1.0,
    'ellipse' => 1.25,
    'heart' => 0.92,
    'star' => 0.95,
    'list' => 0.42,
    _ => option,
  };
}

/// One-line explanation for the editor when the ratio option is
/// overridden or clamped by the chosen shape; null when the
/// option applies verbatim.
String? posterShapeRatioHint(String shape) {
  return switch (normalizePosterShape(shape)) {
    'circle' => '圆盘是固有比例（正圆），海报比例选项不生效，已保存的比例切回其他形状时恢复。',
    'ellipse' => '椭圆是固有比例（适度竖椭），海报比例选项不生效，已保存的比例切回其他形状时恢复。',
    'heart' => '心形是固有比例（近正方形），海报比例选项不生效，已保存的比例切回其他形状时恢复。',
    'star' => '星形是固有比例（不变形），海报比例选项不生效，已保存的比例切回其他形状时恢复。',
    'hexagon' => '六边形是固有比例（正六边形），海报比例选项不生效，已保存的比例切回其他形状时恢复。',
    'arch' => '拱形会把海报比例钳制在不变形的范围（方图/宽幅按最矮的拱形渲染）。',
    'capsule' => '胶囊会把海报比例钳制在不变形的范围（方图/宽幅按最矮的胶囊渲染）。',
    'chamfer' => '斜切会把海报比例钳制在不变形的范围（宽幅按 4:3 渲染）。',
    _ => null,
  };
}

/// The clip path for [shape] inside a box of [size]. [radius] is
/// the theme card radius; only 圆角矩形 / 列表 use it verbatim and
/// 拱形 uses it for its bottom corners — every other shape's
/// geometry is its own.
Path posterShapePath(String shape, Size size, double radius) {
  // Geometry inputs come from stored theme records (card radius)
  // and caller math; a negative/NaN radius or a non-finite size
  // must degrade to a plain rect, never reach Radius.circular /
  // the canvas as an assertion or a native paint error.
  if (!size.width.isFinite ||
      !size.height.isFinite ||
      size.width <= 0 ||
      size.height <= 0) {
    return Path()..addRect(const Rect.fromLTWH(0, 0, 1, 1));
  }
  final double safeRadius =
      radius.isFinite ? radius.clamp(0.0, 1000.0).toDouble() : 0.0;
  final double w = size.width;
  final double h = size.height;
  final Rect rect = Offset.zero & size;
  switch (normalizePosterShape(shape)) {
    case 'arch':
      final double bottom = math.min(safeRadius, w * 0.18);
      return Path()
        ..addRRect(RRect.fromRectAndCorners(
          rect,
          topLeft: Radius.circular(w / 2),
          topRight: Radius.circular(w / 2),
          bottomLeft: Radius.circular(bottom),
          bottomRight: Radius.circular(bottom),
        ));
    case 'capsule':
      return Path()
        ..addRRect(RRect.fromRectAndRadius(
          rect,
          Radius.circular(math.min(w, h) / 2),
        ));
    case 'circle':
    case 'ellipse':
      return Path()..addOval(rect);
    case 'hexagon':
      // Pointy-top hexagon; regular at the fixed 2/√3 ratio.
      return Path()
        ..moveTo(w * 0.5, 0)
        ..lineTo(w, h * 0.25)
        ..lineTo(w, h * 0.75)
        ..lineTo(w * 0.5, h)
        ..lineTo(0, h * 0.75)
        ..lineTo(0, h * 0.25)
        ..close();
    case 'chamfer':
      final double cut = math.min(w, h) * 0.18;
      return Path()
        ..moveTo(cut, 0)
        ..lineTo(w - cut, 0)
        ..lineTo(w, cut)
        ..lineTo(w, h - cut)
        ..lineTo(w - cut, h)
        ..lineTo(cut, h)
        ..lineTo(0, h - cut)
        ..lineTo(0, cut)
        ..close();
    case 'heart':
      return Path()
        ..moveTo(w * 0.5, h * 0.30)
        ..cubicTo(w * 0.5, h * 0.14, w * 0.37, 0, w * 0.23, 0)
        ..cubicTo(w * 0.07, 0, 0, h * 0.15, 0, h * 0.32)
        ..cubicTo(0, h * 0.57, w * 0.25, h * 0.79, w * 0.5, h)
        ..cubicTo(w * 0.75, h * 0.79, w, h * 0.57, w, h * 0.32)
        ..cubicTo(w, h * 0.15, w * 0.93, 0, w * 0.77, 0)
        ..cubicTo(w * 0.63, h * 0.03, w * 0.5, h * 0.16, w * 0.5, h * 0.30)
        ..close();
    case 'star':
      // Five-point star, point up, filling the box (separate x/y
      // radii): inscribed in the smaller dimension it left big
      // empty bands above/below and the title floated far from
      // the star. The fixed 0.95 ratio keeps the fill honest.
      final Path path = Path();
      for (int i = 0; i < 10; i++) {
        final double f = i.isEven ? 1.0 : 0.45;
        final double angle = -math.pi / 2 + i * math.pi / 5;
        final double x = w / 2 + (w / 2) * f * math.cos(angle);
        final double y = h / 2 + (h / 2) * f * math.sin(angle);
        if (i == 0) {
          path.moveTo(x, y);
        } else {
          path.lineTo(x, y);
        }
      }
      return path..close();
    case 'rounded':
    case 'list':
    default:
      final double r = safeRadius.clamp(0.0, math.min(w, h) / 2).toDouble();
      return Path()
        ..addRRect(RRect.fromRectAndRadius(rect, Radius.circular(r)));
  }
}

class _PosterShapeClipper extends CustomClipper<Path> {
  const _PosterShapeClipper(this.shape, this.radius);

  final String shape;
  final double radius;

  @override
  Path getClip(Size size) => posterShapePath(shape, size, radius);

  @override
  bool shouldReclip(_PosterShapeClipper oldClipper) =>
      oldClipper.shape != shape || oldClipper.radius != radius;
}

/// Paints the shape's own drop shadow (the path's silhouette, not
/// a rectangle behind it — a rectangular shadow behind a heart or
/// star reads as a grey box the shape floats in).
class _PosterShapeShadowPainter extends CustomPainter {
  const _PosterShapeShadowPainter(this.shape, this.radius, this.depth);

  final String shape;
  final double radius;
  final double depth;

  @override
  void paint(Canvas canvas, Size size) {
    // NaN depth slips past a plain `depth <= 0` check and would
    // reach drawShadow as a native paint error; clamp finite.
    final double safeDepth =
        depth.isFinite ? depth.clamp(0.0, 32.0).toDouble() : 0.0;
    if (safeDepth <= 0) return;
    canvas.drawShadow(
      posterShapePath(shape, size, radius),
      Colors.black.withAlpha(120),
      safeDepth,
      false,
    );
  }

  @override
  bool shouldRepaint(_PosterShapeShadowPainter oldDelegate) =>
      oldDelegate.shape != shape ||
      oldDelegate.radius != radius ||
      oldDelegate.depth != depth;
}

/// Clips [child] to the poster [shape]. The caller owns the box
/// size and must derive it from [posterShapeHeightRatio] so the
/// shape is never stretched; [child] cover-crops inside.
///
/// [shadowDepth] > 0 casts the shape-silhouette shadow behind
/// the clip (theme card shadow); 0 paints no shadow.
class PosterShapeClip extends StatelessWidget {
  const PosterShapeClip({
    super.key,
    required this.shape,
    required this.child,
    this.radius = 12,
    this.shadowDepth = 0,
  });

  final String shape;
  final Widget child;

  /// Theme card radius (see [posterShapePath]).
  final double radius;
  final double shadowDepth;

  @override
  Widget build(BuildContext context) {
    final String normalized = normalizePosterShape(shape);
    final Widget clipped = ClipPath(
      clipper: _PosterShapeClipper(normalized, radius),
      child: child,
    );
    if (!shadowDepth.isFinite || shadowDepth <= 0) return clipped;
    return Stack(
      fit: StackFit.passthrough,
      children: <Widget>[
        Positioned.fill(
          child: CustomPaint(
            painter:
                _PosterShapeShadowPainter(normalized, radius, shadowDepth),
          ),
        ),
        clipped,
      ],
    );
  }
}

/// A small visual preview of a shape: a sample gradient "poster"
/// clipped to the shape at its true effective ratio (under the
/// [ratio] option), fitted inside [maxWidth] x [maxHeight]
/// without deformation. Used by the shape picker cells, the
/// editor's shape row and the editor preview. Colours default to
/// the live theme scheme （主色 → 第三色）; the editor passes its
/// editing palette so the preview follows the colours being
/// edited, not the applied theme.
class PosterShapePreview extends StatelessWidget {
  const PosterShapePreview({
    super.key,
    required this.shape,
    this.ratio = 'poster',
    this.maxWidth = 56,
    this.maxHeight = 54,
    this.radius = 10,
    this.gradientColors,
    this.shadowDepth = 0,
  });

  final String shape;
  final String ratio;
  final double maxWidth;
  final double maxHeight;
  final double radius;
  final List<Color>? gradientColors;
  final double shadowDepth;

  @override
  Widget build(BuildContext context) {
    final String normalized = normalizePosterShape(shape);
    final double heightRatio =
        posterShapeHeightRatio(shape: normalized, ratio: ratio);
    final double safeMaxWidth =
        maxWidth.isFinite && maxWidth > 0 ? maxWidth : 56;
    final double safeMaxHeight =
        maxHeight.isFinite && maxHeight > 0 ? maxHeight : 54;
    final double width = math.min(safeMaxWidth, safeMaxHeight / heightRatio);
    final double height = width * heightRatio;
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final List<Color> colors = gradientColors ??
        <Color>[scheme.primary, scheme.tertiary];
    final Widget face = Container(
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: colors,
        ),
      ),
      child: normalized == 'list'
          ? _listMock(width, height)
          : _posterMock(width, height),
    );
    return SizedBox(
      width: width,
      height: height,
      child: PosterShapeClip(
        shape: normalized,
        radius: radius,
        shadowDepth: shadowDepth,
        child: face,
      ),
    );
  }

  /// Sample poster art: a soft highlight disc and a play glyph,
  /// so the crop itself is visible in every shape.
  Widget _posterMock(double width, double height) {
    final double disc = math.min(width, height) * 0.72;
    return Stack(
      fit: StackFit.expand,
      children: <Widget>[
        Positioned(
          right: -disc * 0.28,
          top: -disc * 0.28,
          child: Container(
            width: disc,
            height: disc,
            decoration: BoxDecoration(
              shape: BoxShape.circle,
              color: Colors.white.withAlpha(56),
            ),
          ),
        ),
        Center(
          child: Icon(
            Icons.play_arrow_rounded,
            size: math.min(width, height) * 0.42,
            color: Colors.white.withAlpha(230),
          ),
        ),
      ],
    );
  }

  /// 列表 is a layout, not a poster box: its preview is a row
  /// mock (thumb + two text lines) instead of a clipped poster.
  Widget _listMock(double width, double height) {
    Widget line(double fraction, int alpha) {
      return Container(
        width: width * fraction,
        height: math.max(2.0, height * 0.13),
        decoration: BoxDecoration(
          color: Colors.white.withAlpha(alpha),
          borderRadius: BorderRadius.circular(2),
        ),
      );
    }

    return Padding(
      padding: EdgeInsets.symmetric(
        horizontal: width * 0.08,
        vertical: height * 0.16,
      ),
      child: Row(
        children: <Widget>[
          Container(
            width: height * 0.68,
            height: height * 0.68,
            decoration: BoxDecoration(
              color: Colors.white.withAlpha(150),
              borderRadius: BorderRadius.circular(3),
            ),
          ),
          SizedBox(width: width * 0.07),
          Expanded(
            child: Column(
              mainAxisAlignment: MainAxisAlignment.center,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                line(0.52, 220),
                SizedBox(height: height * 0.16),
                line(0.34, 150),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
