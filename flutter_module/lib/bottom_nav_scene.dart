import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

import 'bottom_nav_style.dart';

/// Dedicated scene renderer for the 12 dynamic bottom-nav
/// morphologies added 2027-01-02 （传送带轨道/纸飞机/液态水滴/
/// 旋转唱片/蹦床弹跳/磁悬浮列车/卷轴展开/星轨环绕/钢琴键/
/// 摩天轮/灯塔光束/折叠屏风）.
///
/// One layout + painter pair is the single source for three
/// consumers, so they can never drift apart:
///  * the live bar (shell_glass_bar.dart shaped bar),
///  * the picker / code-editor preview
///    (bottom_nav_style_page.dart),
///  * the CI geometry assertions
///    (bottomNavDedicatedGeometry in bottom_nav_style.dart).
/// [bottomNavSceneLayout] computes the selected adornment
/// rect and the exact glyph / label / group centres the
/// renderer places; [BottomNavScenePainter] paints the
/// under-layer scene motifs (belt, keys, wheel, beam...) and
/// the over-layer adornment body (crate, plane, record...)
/// behind the glyph+label the host draws at those centres.
///
/// Motion: [anim] is the selection-settle progress (0..1,
/// keyed by the selected item in the live bar; previews and
/// geometry checks use the settled 1). The fractional
/// selection position drives cx, so every scene follows the
/// horizontal drag exactly like the older shaped presets.

/// Whether [shape] is one of the 12 scene morphologies.
bool bottomNavIsSceneShape(BottomNavShape shape) =>
    bottomNavSceneShapes.contains(shape);

const Set<BottomNavShape> bottomNavSceneShapes = <BottomNavShape>{
  BottomNavShape.conveyor,
  BottomNavShape.paperPlane,
  BottomNavShape.droplet,
  BottomNavShape.vinyl,
  BottomNavShape.trampoline,
  BottomNavShape.maglev,
  BottomNavShape.scroll,
  BottomNavShape.orbit,
  BottomNavShape.piano,
  BottomNavShape.ferris,
  BottomNavShape.lighthouse,
  BottomNavShape.foldScreen,
};

/// Scene kinds whose glyph alone sits in a disc/ball/planet:
/// glyph centre == adornment centre, asserted <=1dp in CI
/// （旋转唱片/蹦床弹跳/星轨环绕； label on its own baseline).
const Set<String> bottomNavSceneDiscKinds = <String>{
  'vinyl',
  'trampoline',
  'orbit',
};

/// Selected-adornment layout of one scene morphology, in bar
/// coordinates (lift included).
class BottomNavSceneLayout {
  const BottomNavSceneLayout({
    required this.adornment,
    required this.glyphCenter,
    required this.labelCenter,
    required this.contentCenter,
    required this.horizontal,
  });

  /// Adornment body rect (crate/plane/disc/key/cabin...).
  final Rect adornment;

  /// Centre of the selected glyph itself.
  final Offset glyphCenter;

  /// Centre of the selected label, or null when the label
  /// rides beside the glyph (horizontal group, centred by
  /// the host row) — [contentCenter] is then the group.
  final Offset? labelCenter;

  /// Centre of the icon+name group (or of the glyph alone
  /// for disc kinds, where the label is a baseline row).
  final Offset contentCenter;

  /// Icon and label side by side （磁悬浮列车）.
  final bool horizontal;
}

/// Layout for [shape] at selection centre [cx]. [scale]
/// shrinks every size for the mini preview (46/64); cx,
/// cellWidth and barWidth are already in target pixels.
/// [anim] is the settle progress; geometry checks pass 1.
BottomNavSceneLayout bottomNavSceneLayout({
  required BottomNavShape shape,
  required Map<String, Object?> params,
  required double cx,
  required double lift,
  required double cellWidth,
  required double barWidth,
  double scale = 1,
  double anim = 1,
}) {
  double p(String key, double fallback) {
    final Object? v = params[key];
    return (v is num ? v.toDouble() : fallback) * scale;
  }

  double clampLeft(double width, [double margin = 2]) {
    final double m = margin * scale;
    final double hi = barWidth - width - m;
    return (cx - width / 2).clamp(m, hi > m ? hi : m).toDouble();
  }

  double fitWidth(double desired,
      {double margin = 2, double floor = 36}) {
    final double room =
        2 * math.min(cx, barWidth - cx) - 2 * margin * scale;
    return math.min(desired, math.max(floor * scale, room));
  }

  double knobCap(double desired, double maxByHeight) =>
      math.min(desired, math.min(cellWidth + 8 * scale, maxByHeight * scale));

  (double, double) pillGeometry(double maxWidth) {
    double width = math.min(maxWidth, cellWidth + 18 * scale);
    if (width < 56 * scale) width = 56 * scale;
    double left = clampLeft(width);
    final double leftLimit = cx - cellWidth + 14 * scale;
    final double rightLimit = cx + cellWidth - 14 * scale;
    if (left < leftLimit) {
      width -= leftLimit - left;
      left = leftLimit;
    }
    if (left + width > rightLimit) width = rightLimit - left;
    if (width < 44 * scale) {
      final double room = barWidth - left - 2 * scale;
      width = room < 44 * scale
          ? math.max(width, math.min(room, 44 * scale))
          : 44 * scale;
    }
    return (left, width);
  }

  final double gap = p('labelGap', 2);
  // Bounce/flight settle curves: 0 at both ends of the
  // settle for the trampoline hop, ease-out rise for the
  // plane/cabin.
  final double hop = math.sin(math.pi * anim.clamp(0.0, 1.0));
  final double rise = 1 - math.pow(1 - anim.clamp(0.0, 1.0), 3).toDouble();

  late final double w;
  late final double h;
  late final double centerY;
  double? pillLeft;
  // Glyph offset from the adornment centre; label offset
  // from the adornment centre (null = horizontal group).
  double glyphDy = 0;
  double? labelDy;
  bool horizontal = false;

  switch (shape) {
    case BottomNavShape.conveyor:
      // Crate riding the belt; icon+name group centred in it.
      // Extreme crateWidth (76) is capped to the cell plus a
      // small overhang so it cannot swallow both neighbours
      // at 7 cells; the ends still shrink via fitWidth.
      w = math.min(fitWidth(p('crateWidth', 58), margin: 4),
          cellWidth + 14 * scale);
      h = 40 * scale;
      centerY = 25 * scale;
      glyphDy = -(7 + gap) * scale;
      labelDy = (10 + gap) * scale;
    case BottomNavShape.paperPlane:
      // Plane body above, label on the baseline below it;
      // the group centre is the midpoint of the two.
      w = math.min(fitWidth(p('planeSize', 54) + 8 * scale, margin: 4),
          cellWidth + 16 * scale);
      h = 40 * scale;
      centerY = (20 - p('flightLift', 14) * 0.35 * rise) * scale;
      glyphDy = 0;
      labelDy = 30 * scale;
    case BottomNavShape.droplet:
      // Liquid blob; icon+name group centred inside it.
      final double d = fitWidth(
          knobCap(p('knobDiameter', 52), 58),
          margin: 4);
      w = d;
      // Stretch extreme (1.4 on a 58 knob = 81 tall) capped
      // so the blob stays inside lift+bar instead of
      // swallowing the label baseline and the page above.
      h = math.min(
          d * (params['dropletStretch'] is num
              ? (params['dropletStretch']! as num).toDouble()
              : 1.08),
          62 * scale);
      centerY = 24 * scale;
      glyphDy = -(7 + gap) * scale;
      labelDy = (11 + gap) * scale;
    case BottomNavShape.vinyl:
      // Record disc, glyph alone at the spindle centre.
      w = h = fitWidth(knobCap(p('knobDiameter', 54), 60), margin: 4);
      centerY = 17 * scale;
      labelDy = 40 * scale;
    case BottomNavShape.trampoline:
      // Ball above the mat, glyph alone at the ball centre;
      // the hop lifts it mid-settle and it lands settled.
      w = h = fitWidth(knobCap(p('knobDiameter', 44), 52), margin: 4);
      centerY =
          (17 - p('bounceHeight', 16) / scale * 0.45 * hop) * scale;
      labelDy = 42 * scale;
    case BottomNavShape.maglev:
      // Sleek train capsule, icon+name side by side.
      final (double left, double width) =
          pillGeometry(p('capsuleWidth', 76));
      pillLeft = left;
      w = width;
      h = math.min(p('capsuleHeight', 40), 48 * scale);
      centerY = 25 * scale;
      horizontal = true;
    case BottomNavShape.scroll:
      // Unrolled paper between two rollers; group inside.
      // fitWidth (not pillGeometry) so the paper shrinks
      // at the ends and the group stays cell-centred.
      w = fitWidth(
          math.min(p('scrollWidth', 72), cellWidth + 18 * scale),
          margin: 3);
      h = math.min(p('paperHeight', 44), 52 * scale);
      centerY = 30 * scale;
      glyphDy = -(7 + gap) * scale;
      labelDy = (10 + gap) * scale;
    case BottomNavShape.orbit:
      // Planet disc + tilted ring; glyph at planet centre,
      // which is the ring bbox centre. Ring width/tilt
      // extremes (92 wide at 40 degrees) are capped by the
      // rotated bounding box, not the raw width: the tilted
      // ellipse must stay within the cell plus a small
      // overhang and inside the bar vertically, otherwise
      // it clipped at the bar ends and covered both
      // neighbours' glyphs and its own label.
      final double tiltRad =
          ((params['ringTilt'] is num
                      ? (params['ringTilt']! as num).toDouble()
                      : 18)
                  .clamp(0.0, 40.0)
                  .toDouble()) *
              math.pi /
              180;
      final double ringH = 52 * scale * 0.52;
      final double byCell = (cellWidth +
              16 * scale -
              ringH * math.sin(tiltRad)) /
          math.max(0.5, math.cos(tiltRad));
      final double ringW = math.min(
          fitWidth(p('ringWidth', 64), margin: 2),
          math.max(40 * scale, byCell));
      w = ringW;
      h = 52 * scale;
      centerY = 21 * scale;
      // 35, not 40: at 40 the label centre sat at
      // lift+61 and its text probed ~3dp below the
      // 64dp bar bottom (preview: below the 64dp box).
      labelDy = 35 * scale;
    case BottomNavShape.piano:
      // Pressed white key, group centred on the key face.
      w = fitWidth(54 * scale, margin: 3);
      h = 56 * scale;
      centerY = (30 + p('keyPressDepth', 5) / scale * rise) * scale;
      glyphDy = -(7 + gap) * scale;
      labelDy = (10 + gap) * scale;
    case BottomNavShape.ferris:
      // Cabin raised to the wheel top; group inside cabin.
      w = fitWidth(p('cabinWidth', 52), margin: 4);
      h = p('cabinHeight', 40);
      centerY = (24 - 10 * rise) * scale;
      glyphDy = -(6 + gap) * scale;
      labelDy = (10 + gap) * scale;
    case BottomNavShape.lighthouse:
      // Tower body; glyph in the lamp room, label at base.
      w = fitWidth(p('towerWidth', 40), margin: 4);
      h = 62 * scale;
      centerY = 32 * scale;
      glyphDy = -21 * scale;
      labelDy = 24 * scale;
    case BottomNavShape.foldScreen:
      // Three-panel screen; group on the centre panel.
      w = math.min(fitWidth(p('panelWidth', 24) * 2.25, margin: 3),
          cellWidth + 16 * scale);
      h = math.min(p('panelHeight', 48), 56 * scale);
      centerY = 30 * scale;
      glyphDy = -(7 + gap) * scale;
      labelDy = (10 + gap) * scale;
    default:
      w = fitWidth(56 * scale);
      h = 48 * scale;
      centerY = 28 * scale;
      labelDy = 16 * scale;
  }

  final double left = pillLeft ?? clampLeft(w, 3);
  final Rect adornment =
      Rect.fromLTWH(left, lift + centerY - h / 2, w, h);
  final Offset glyphCenter =
      Offset(adornment.center.dx, adornment.center.dy + glyphDy);
  final Offset? labelCenter = labelDy == null
      ? null
      : Offset(adornment.center.dx, adornment.center.dy + labelDy);
  final Offset contentCenter = horizontal
      ? adornment.center
      : labelCenter == null
          ? glyphCenter
          : Offset(adornment.center.dx,
              (glyphCenter.dy + labelCenter.dy) / 2);
  return BottomNavSceneLayout(
    adornment: adornment,
    glyphCenter: glyphCenter,
    labelCenter: labelCenter,
    contentCenter: contentCenter,
    horizontal: horizontal,
  );
}

/// Ferris spoke angle at settle progress [anim]: the
/// wheel turns 0.5 rad (rim arc ~22dp at radius 44)
/// while the cabin rises; settled angle unchanged.
double bottomNavFerrisSpokeAngle(int index, double anim) =>
    index * math.pi / 4 + anim.clamp(0.0, 1.0).toDouble() * 0.5;

/// Vinyl tonearm geometry: pivot (arm base) + needle tip
/// for the record in [layout]. The arm rides with the disc
/// (drag and preview use the same anchors, so they cannot
/// drift): the pivot sits up-and-outside the disc on the
/// side with room, never on the disc face and never over
/// the selected glyph, and the settled needle lands on the
/// groove ring (0.88 of the radius, outside the centre
/// label). The old arm pivoted on a fixed point at the
/// bar's right end, so at the last cell the tip overshot
/// past the pivot and the pivot disc sat on the record.
/// Near the right edge the whole arm swings smoothly over
/// the top to the mirrored left side (swing completes
/// before the pivot base would leave the bar), so first /
/// middle / last cells at 6 and 7 items all show a
/// complete arm and the tip never crosses the pivot.
({Offset pivot, Offset tip, double side}) bottomNavVinylTonearm({
  required BottomNavSceneLayout layout,
  required double barWidth,
  required double anim,
  double scale = 1,
}) {
  final Rect r = layout.adornment;
  final Offset c = r.center;
  final double rad = r.width / 2;
  // Pivot offset from the spindle: outside the disc by
  // more than the base radius (6.5), up at tonearm height.
  final double pivotDx = rad + 14 * scale;
  final double pivotDy = -(rad * 0.78 + 2 * scale);
  // Swing factor: 0 = arm on the right, 1 = mirrored left.
  // Starts when the pivot base would reach the bar edge
  // and completes 18dp of travel later, so the last cell
  // (6 or 7 items, preview scale included) is fully
  // mirrored and a drag swings the arm over the top
  // instead of snapping it.
  final double needed = pivotDx + 7 * scale;
  final double avail = barWidth - 2 * scale - c.dx;
  final double t =
      ((needed - avail) / (18 * scale)).clamp(0.0, 1.0).toDouble();
  final double swing = t * t * (3 - 2 * t);
  final double side = 1 - 2 * swing;
  final double overTop = math.sin(math.pi * swing);
  final Offset pivot = Offset(
    c.dx + pivotDx * side,
    c.dy + pivotDy - 3 * scale * overTop,
  );
  // Settled needle on the groove ring, mirrored with the
  // arm; mid-swing it rides a little higher so the
  // cartridge clears the selected glyph at the top.
  final Offset settled = Offset(
    c.dx + rad * 0.64 * side,
    c.dy - rad * 0.6 - 3 * scale * overTop,
  );
  // Settle motion: raised up-and-outward (toward the
  // pivot side, never past it) while the record spins
  // up, dropping onto the groove in the last 65%.
  final double dropT =
      ((anim.clamp(0.0, 1.0).toDouble() - 0.35) / 0.65)
          .clamp(0.0, 1.0)
          .toDouble();
  final double q = dropT * dropT * (3 - 2 * dropT);
  final Offset raised = Offset(
    settled.dx + 8 * scale * side,
    settled.dy - 8 * scale,
  );
  final Offset tip = Offset(
    raised.dx + (settled.dx - raised.dx) * q,
    raised.dy + (settled.dy - raised.dy) * q,
  );
  return (pivot: pivot, tip: tip, side: side);
}

/// Vinyl needle tip at settle progress [anim] (see
/// [bottomNavVinylTonearm] for the full arm geometry).
Offset bottomNavVinylNeedleTip({
  required BottomNavSceneLayout layout,
  required double barWidth,
  required double anim,
  double scale = 1,
}) =>
    bottomNavVinylTonearm(
            layout: layout, barWidth: barWidth, anim: anim, scale: scale)
        .tip;

/// Paints one scene layer. `under` = scene motifs across
/// the whole bar face (belt/keys/wheel/beam/track...);
/// `over` = the selected adornment body behind the glyph.
/// Both stay below the icon+label row.
class BottomNavScenePainter extends CustomPainter {
  const BottomNavScenePainter({
    required this.shape,
    required this.params,
    required this.selectedPos,
    required this.itemCount,
    required this.lift,
    required this.barHeight,
    required this.layer,
    required this.sel,
    required this.face,
    required this.dark,
    required this.glassAlpha,
    this.anim = 1,
    this.scale = 1,
  });

  final BottomNavShape shape;
  final Map<String, Object?> params;
  final double selectedPos;
  final int itemCount;
  final double lift;
  final double barHeight;
  final String layer;
  final Color sel;
  final Color face;
  final bool dark;

  /// 1 = solid (glass off / translucency 0); lower while
  /// liquid glass translucency rises, so scene bodies thin
  /// with the slider like every other preset face.
  final double glassAlpha;
  final double anim;
  final double scale;

  double _p(String key, double fallback) {
    final Object? v = params[key];
    return (v is num ? v.toDouble() : fallback) * scale;
  }

  Color _a(Color c, double alpha) =>
      c.withValues(alpha: (alpha * glassAlpha).clamp(0.0, 1.0));

  @override
  void paint(Canvas canvas, Size size) {
    if (itemCount <= 0 || size.width <= 0) return;
    final double cellW = size.width / itemCount;
    final double cx = (selectedPos.clamp(0.0, (itemCount - 1).toDouble()) +
            0.5) *
        cellW;
    final BottomNavSceneLayout layout = bottomNavSceneLayout(
      shape: shape,
      params: params,
      cx: cx,
      lift: lift,
      cellWidth: cellW,
      barWidth: size.width,
      scale: scale,
      anim: anim,
    );
    if (layer == 'under') {
      _paintUnder(canvas, size, cellW, cx, layout);
    } else {
      _paintOver(canvas, size, cellW, cx, layout);
    }
  }

  Paint _fill(Color c) => Paint()..color = c;
  Paint _stroke(Color c, double width) => Paint()
    ..color = c
    ..style = PaintingStyle.stroke
    ..strokeWidth = width
    ..strokeCap = StrokeCap.round;

  void _paintUnder(Canvas canvas, Size size, double cellW, double cx,
      BottomNavSceneLayout layout) {
    final double top = lift;
    final double bottom = lift + barHeight;
    final Color ink = dark ? Colors.white : Colors.black;
    switch (shape) {
      case BottomNavShape.conveyor:
        // Belt: dark track, rollers, chevrons that travel
        // with the fractional selection (the belt carries
        // the crate), side rails.
        // Belt height extreme (22) capped so the belt top
        // stays below the crate's label baseline instead of
        // sliding under the label text; rollers capped to
        // fit inside the belt they ride in.
        final double beltH =
            math.min(_p('beltHeight', 14), 18 * scale);
        final double beltTop = bottom - beltH - 2 * scale;
        final RRect belt = RRect.fromRectAndRadius(
          Rect.fromLTRB(8 * scale, beltTop, size.width - 8 * scale,
              beltTop + beltH),
          Radius.circular(beltH / 2),
        );
        canvas.drawRRect(
            belt, _fill(_a(dark ? const Color(0xFF2A2E36) : const Color(0xFF3A3F47), 0.92)));
        final double roller =
            math.min(_p('rollerSize', 7), beltH - 2 * scale);
        final double pitch = cellW / 2;
        final double offset = (selectedPos * pitch) % pitch;
        for (double x = 14 * scale - offset;
            x < size.width - 10 * scale;
            x += pitch) {
          canvas.drawCircle(Offset(x, beltTop + beltH / 2), roller / 2,
              _fill(_a(Colors.white, 0.55)));
          canvas.drawCircle(Offset(x, beltTop + beltH / 2), roller / 5,
              _fill(_a(Colors.black, 0.5)));
        }
        final Paint chev = _stroke(_a(sel, 0.8), 2 * scale);
        for (double x = 20 * scale - offset;
            x < size.width - 16 * scale;
            x += pitch) {
          final Path p = Path()
            ..moveTo(x, beltTop + 3 * scale)
            ..lineTo(x + 5 * scale, beltTop + beltH / 2)
            ..lineTo(x, beltTop + beltH - 3 * scale);
          canvas.drawPath(p, chev);
        }
      case BottomNavShape.paperPlane:
        // Dotted flight path arcing to the selected cell.
        final Paint dot = _fill(_a(sel, 0.55));
        final double dotR = _p('dotSize', 3) / 2;
        for (int i = 0; i <= 24; i++) {
          final double t = i / 24;
          final double x = 10 * scale + (size.width - 20 * scale) * t;
          final double y = top +
              barHeight * 0.62 -
              math.sin(t * math.pi) * 16 * scale;
          if ((x - cx).abs() < cellW * 0.42) continue;
          canvas.drawCircle(Offset(x, y), dotR, dot);
        }
      case BottomNavShape.droplet:
        // Small resting droplets under unselected cells.
        for (int i = 0; i < itemCount; i++) {
          final double d = (i - selectedPos).abs();
          if (d < 0.6) continue;
          final double x = (i + 0.5) * cellW;
          final double r = 4.5 * scale;
          final Path drop = Path()
            ..moveTo(x, bottom - 16 * scale)
            ..quadraticBezierTo(
                x + r, bottom - 8 * scale, x, bottom - 5 * scale)
            ..quadraticBezierTo(
                x - r, bottom - 8 * scale, x, bottom - 16 * scale);
          canvas.drawPath(drop, _fill(_a(sel, 0.35)));
        }
      case BottomNavShape.vinyl:
        // Tonearm is drawn in the over layer: in the
        // under layer the disc covered the needle tip
        // and the bar-face clip cut the raised arm.
        break;
      case BottomNavShape.trampoline:
        // Elastic mat + springs + legs under the ball.
        final double matW = math.min(
            _p('matWidth', 56), cellW + 16 * scale);
        final double matY = bottom - 13 * scale;
        final Path mat = Path()
          ..moveTo(cx - matW / 2, matY - 4 * scale)
          ..quadraticBezierTo(cx, matY + 5 * scale, cx + matW / 2,
              matY - 4 * scale);
        canvas.drawPath(mat, _stroke(_a(sel, 0.9), 3 * scale));
        final Paint spring = _stroke(_a(ink, 0.45), 1.6 * scale);
        for (final double sx in <double>[-0.42, -0.21, 0, 0.21, 0.42]) {
          canvas.drawLine(Offset(cx + matW * sx, matY - 2 * scale),
              Offset(cx + matW * sx * 1.12, bottom - 4 * scale), spring);
        }
        canvas.drawLine(Offset(cx - matW / 2, matY - 4 * scale),
            Offset(cx - matW / 2 - 3 * scale, bottom - 3 * scale), spring);
        canvas.drawLine(Offset(cx + matW / 2, matY - 4 * scale),
            Offset(cx + matW / 2 + 3 * scale, bottom - 3 * scale), spring);
      case BottomNavShape.maglev:
        // Guideway rail + sleepers; levitation glow under
        // the train is in the over layer.
        final double railY = bottom - 10 * scale;
        canvas.drawLine(Offset(10 * scale, railY),
            Offset(size.width - 10 * scale, railY),
            _stroke(_a(ink, 0.5), 3 * scale));
        final Paint sleeper = _stroke(_a(ink, 0.3), 2 * scale);
        for (int i = 0; i < itemCount; i++) {
          final double x = (i + 0.5) * cellW;
          canvas.drawLine(Offset(x, railY - 4 * scale),
              Offset(x, railY + 4 * scale), sleeper);
        }
      case BottomNavShape.scroll:
        // Faint rolled ends resting at both bar ends.
        for (final double x in <double>[16 * scale, size.width - 16 * scale]) {
          canvas.drawCircle(Offset(x, top + barHeight / 2),
              _p('rollRadius', 9), _fill(_a(const Color(0xFFD8B98A), 0.5)));
          canvas.drawCircle(Offset(x, top + barHeight / 2),
              _p('rollRadius', 9) * 0.45,
              _fill(_a(const Color(0xFFB08D57), 0.6)));
        }
      case BottomNavShape.orbit:
        // Starfield dots.
        final Paint star = _fill(_a(ink, 0.35));
        for (int i = 0; i < itemCount * 3; i++) {
          final double x =
              ((i * 67) % 100) / 100 * (size.width - 16 * scale) +
                  8 * scale;
          final double y = top + 6 * scale +
              ((i * 41) % 100) / 100 * (barHeight - 14 * scale);
          if ((x - cx).abs() < cellW * 0.5) continue;
          canvas.drawCircle(Offset(x, y), 1.3 * scale, star);
        }
      case BottomNavShape.piano:
        // White keys per cell + black keys between them.
        final double keyTop = top + 4 * scale;
        final double keyBottom = bottom - 4 * scale;
        final Paint keyFace = _fill(_a(
            dark ? const Color(0xFFE8E6DF) : Colors.white, 0.96));
        final Paint keyEdge = _stroke(_a(ink, 0.25), 1 * scale);
        for (int i = 0; i < itemCount; i++) {
          final Rect r = Rect.fromLTRB(
              i * cellW + 1.5 * scale,
              keyTop,
              (i + 1) * cellW - 1.5 * scale,
              keyBottom);
          final RRect rr = RRect.fromRectAndCorners(r,
              bottomLeft: Radius.circular(5 * scale),
              bottomRight: Radius.circular(5 * scale));
          canvas.drawRRect(rr, keyFace);
          canvas.drawRRect(rr, keyEdge);
        }
        final double bw = _p('blackKeyWidth', 10);
        for (int i = 1; i < itemCount; i++) {
          if (i % 7 == 3) continue; // piano grouping gap
          final Rect r = Rect.fromLTWH(i * cellW - bw / 2, keyTop, bw,
              (keyBottom - keyTop) * 0.55);
          canvas.drawRRect(
              RRect.fromRectAndCorners(r,
                  bottomLeft: Radius.circular(3 * scale),
                  bottomRight: Radius.circular(3 * scale)),
              _fill(_a(const Color(0xFF14161A), 0.95)));
        }
      case BottomNavShape.ferris:
        // Wheel rim + spokes centred under the raised
        // cabin, resting cabins as dots on the rim.
        final double radius = _p('wheelRadius', 44);
        final Offset hub = Offset(cx, top + 14 * scale + radius * 0.72);
        canvas.drawCircle(
            hub, radius, _stroke(_a(sel, 0.55), 2.4 * scale));
        canvas.drawCircle(
            hub, radius * 0.82, _stroke(_a(sel, 0.3), 1.4 * scale));
        final Paint spoke = _stroke(_a(sel, 0.4), 1.6 * scale);
        for (int i = 0; i < 8; i++) {
          final double a = bottomNavFerrisSpokeAngle(i, anim);
          final Offset rim =
              hub + Offset(math.cos(a) * radius, math.sin(a) * radius);
          canvas.drawLine(hub, rim, spoke);
          if (i != 6) {
            canvas.drawCircle(rim, 3.4 * scale, _fill(_a(sel, 0.6)));
          }
        }
        canvas.drawCircle(hub, 4 * scale, _fill(_a(sel, 0.85)));
        // Support legs.
        canvas.drawLine(hub, Offset(cx - radius * 0.55, bottom - 3 * scale),
            spoke);
        canvas.drawLine(hub, Offset(cx + radius * 0.55, bottom - 3 * scale),
            spoke);
      case BottomNavShape.lighthouse:
        // Rocky base strip + sea line.
        final Path rocks = Path()
          ..moveTo(6 * scale, bottom - 3 * scale);
        for (double x = 6 * scale; x < size.width - 6 * scale;
            x += 14 * scale) {
          rocks.lineTo(x + 7 * scale, bottom - 8 * scale);
          rocks.lineTo(x + 14 * scale, bottom - 3 * scale);
        }
        rocks.lineTo(size.width - 6 * scale, bottom - 3 * scale);
        rocks.close();
        canvas.drawPath(rocks, _fill(_a(ink, 0.28)));
      case BottomNavShape.foldScreen:
        // Floor line the screen stands on.
        canvas.drawLine(Offset(12 * scale, bottom - 6 * scale),
            Offset(size.width - 12 * scale, bottom - 6 * scale),
            _stroke(_a(ink, 0.3), 2 * scale));
      default:
        break;
    }
  }

  void _paintOver(Canvas canvas, Size size, double cellW, double cx,
      BottomNavSceneLayout layout) {
    final Rect r = layout.adornment;
    final Color ink = dark ? Colors.white : Colors.black;
    final double radius = _p('cornerRadius', 24);
    switch (shape) {
      case BottomNavShape.conveyor:
        // Crate with slats + corner posts, carried on belt.
        final RRect crate = RRect.fromRectAndRadius(
            r, Radius.circular(math.min(radius, 12 * scale)));
        canvas.drawShadow(Path()..addRRect(crate),
            Colors.black.withValues(alpha: 0.35 * glassAlpha), 6, false);
        canvas.drawRRect(crate, _fill(_a(sel, 0.95)));
        final Paint slat = _stroke(
            _a(Colors.white, 0.35), 2 * scale);
        for (final double fx in <double>[0.18, 0.5, 0.82]) {
          canvas.drawLine(
              Offset(r.left + r.width * fx, r.top + 4 * scale),
              Offset(r.left + r.width * fx, r.bottom - 4 * scale),
              slat);
        }
        canvas.drawRRect(crate, _stroke(_a(Colors.white, 0.5), 1.2 * scale));
      case BottomNavShape.paperPlane:
        // Folded paper plane behind the glyph, nose right,
        // banking with the settle.
        canvas.save();
        canvas.translate(r.center.dx, r.center.dy);
        canvas.rotate(-0.12 * anim);
        final double w = r.width / 2;
        final double h = r.height / 2;
        final Path body = Path()
          ..moveTo(w, 0)
          ..lineTo(-w, -h)
          ..lineTo(-w * 0.35, 0)
          ..lineTo(-w, h)
          ..close();
        canvas.drawShadow(body, Colors.black.withValues(alpha: 0.3), 6, false);
        canvas.drawPath(
            body,
            _fill(_a(
                dark ? const Color(0xFFF2F4F8) : Colors.white, 0.97)));
        final Path fold = Path()
          ..moveTo(w, 0)
          ..lineTo(-w * 0.35, 0)
          ..lineTo(-w, h)
          ..close();
        canvas.drawPath(fold, _fill(_a(sel, 0.55)));
        canvas.drawPath(body, _stroke(_a(sel, 0.7), 1.4 * scale));
        canvas.restore();
      case BottomNavShape.droplet:
        // Teardrop blob with a liquid highlight; stretch
        // morphs with the settle.
        final double stretch =
            1 + 0.12 * math.sin(math.pi * anim.clamp(0.0, 1.0));
        final Rect blob = Rect.fromCenter(
            center: r.center,
            width: r.width / stretch,
            height: r.height * stretch);
        final Path drop = Path()
          ..moveTo(blob.center.dx, blob.top)
          ..cubicTo(blob.right, blob.top + blob.height * 0.42,
              blob.right, blob.bottom, blob.center.dx, blob.bottom)
          ..cubicTo(blob.left, blob.bottom, blob.left,
              blob.top + blob.height * 0.42, blob.center.dx, blob.top);
        canvas.drawShadow(drop, sel.withValues(alpha: 0.45), 10, false);
        canvas.drawPath(
            drop,
            _fill(_a(sel, 0.88)));
        canvas.drawOval(
            Rect.fromCenter(
                center: Offset(blob.center.dx - blob.width * 0.2,
                    blob.center.dy - blob.height * 0.18),
                width: blob.width * 0.3,
                height: blob.height * 0.42),
            _fill(Colors.white.withValues(alpha: 0.35 * glassAlpha)));
      case BottomNavShape.vinyl:
        // Record: black disc, grooves rotating with the
        // settle, accent label at the spindle.
        final Offset c = r.center;
        final double rad = r.width / 2;
        canvas.drawShadow(Path()..addOval(r),
            Colors.black.withValues(alpha: 0.45), 8, false);
        canvas.drawCircle(
            c, rad, _fill(_a(const Color(0xFF101114), 0.97)));
        final int grooves = _p('grooveCount', 4).round().clamp(1, 8);
        for (int i = 1; i <= grooves; i++) {
          canvas.drawCircle(
              c,
              rad * (0.45 + 0.5 * i / (grooves + 1)),
              _stroke(Colors.white.withValues(alpha: 0.16 * glassAlpha),
                  1.1 * scale));
        }
        // Rotating shine wedge + label dot show the spin.
        final double a = anim * math.pi * 1.6;
        canvas.drawArc(
            Rect.fromCircle(center: c, radius: rad * 0.86),
            a,
            0.7,
            false,
            _stroke(Colors.white.withValues(alpha: 0.4 * glassAlpha),
                3 * scale));
        // Centre label extreme (30) capped to the disc so
        // it cannot swallow the grooves / needle landing
        // ring on the shrunken end-cell record.
        canvas.drawCircle(
            c,
            math.min(_p('centerLabel', 18) / 2 + 6 * scale, rad * 0.55),
            _fill(_a(sel, 0.95)));
        canvas.drawCircle(
            c + Offset(math.cos(a) * rad * 0.3, math.sin(a) * rad * 0.3),
            2.4 * scale,
            _fill(Colors.white.withValues(alpha: 0.85)));
        canvas.drawCircle(c, 2.6 * scale, _fill(_a(face, 1)));
        // Tonearm + cartridge over the disc: pivot, arm,
        // counterweight stub and needle all come from
        // bottomNavVinylTonearm, the same anchors the CI
        // geometry assertions check (arm rides with the
        // disc, swings to the left at the last cell).
        final ({Offset pivot, Offset tip, double side}) arm =
            bottomNavVinylTonearm(
                layout: layout,
                barWidth: size.width,
                anim: anim,
                scale: scale);
        final Offset pivot = arm.pivot;
        final Offset tip = arm.tip;
        final Offset armDir = tip - pivot;
        final double armLen = armDir.distance;
        final Offset unit =
            armLen > 0 ? armDir / armLen : const Offset(-1, 0);
        // Counterweight stub behind the pivot.
        canvas.drawLine(pivot, pivot - unit * 8 * scale,
            _stroke(_a(ink, 0.55), 3 * scale));
        canvas.drawCircle(pivot - unit * 9 * scale, 4 * scale,
            _fill(_a(ink, 0.6)));
        canvas.drawLine(
            pivot, tip, _stroke(_a(ink, 0.6), 2.6 * scale));
        // Cartridge head along the arm at the needle.
        canvas.drawLine(tip - unit * 7 * scale, tip + unit * 2 * scale,
            _stroke(_a(sel, 0.95), 4.4 * scale));
        canvas.drawCircle(tip, 3.4 * scale, _fill(_a(sel, 1)));
        canvas.drawCircle(
            tip,
            3.4 * scale,
            _stroke(Colors.white.withValues(alpha: 0.8 * glassAlpha),
                1.2 * scale));
        // Pivot base: ring + hub, wholly outside the disc.
        canvas.drawCircle(pivot, 6.5 * scale, _fill(_a(ink, 0.35)));
        canvas.drawCircle(
            pivot,
            6.5 * scale,
            _stroke(Colors.white.withValues(alpha: 0.55 * glassAlpha),
                1.2 * scale));
        canvas.drawCircle(pivot, 2.6 * scale, _fill(_a(sel, 0.95)));
      case BottomNavShape.trampoline:
        // Ball with a stripe; squash on landing (anim ends).
        final double squash =
            1 - 0.14 * math.pow(1 - anim.clamp(0.0, 1.0), 2).toDouble();
        final Rect ball = Rect.fromCenter(
            center: Offset(r.center.dx,
                r.center.dy + r.height * (1 - squash) / 2),
            width: r.width / squash,
            height: r.height * squash);
        canvas.drawShadow(Path()..addOval(ball),
            sel.withValues(alpha: 0.45), 8, false);
        canvas.drawOval(ball, _fill(_a(sel, 0.95)));
        canvas.save();
        canvas.clipPath(Path()..addOval(ball));
        canvas.drawRect(
            Rect.fromLTWH(ball.left, ball.center.dy - 3 * scale,
                ball.width, 6 * scale),
            _fill(Colors.white.withValues(alpha: 0.55 * glassAlpha)));
        canvas.restore();
      case BottomNavShape.maglev:
        // Train capsule with nose wedge, window band and
        // levitation glow over the guideway.
        final RRect train = RRect.fromRectAndCorners(r,
            topLeft: Radius.circular(r.height / 2),
            bottomLeft: Radius.circular(r.height / 2),
            topRight: Radius.circular(r.height * 0.32),
            bottomRight: Radius.circular(r.height * 0.32));
        final double gapY = r.bottom + _p('levitationGap', 6);
        canvas.drawOval(
            Rect.fromCenter(
                center: Offset(r.center.dx, gapY),
                width: r.width * 0.8,
                height: 7 * scale),
            _fill(sel.withValues(alpha: 0.4 * glassAlpha)));
        canvas.drawShadow(Path()..addRRect(train),
            Colors.black.withValues(alpha: 0.35), 8, false);
        canvas.drawRRect(train, _fill(_a(sel, 0.95)));
        canvas.drawRRect(
            RRect.fromRectAndRadius(
                Rect.fromLTRB(r.left + 8 * scale, r.top + 6 * scale,
                    r.right - 10 * scale, r.top + 15 * scale),
                Radius.circular(5 * scale)),
            _fill(Colors.white.withValues(alpha: 0.5 * glassAlpha)));
      case BottomNavShape.scroll:
        // Paper sheet unrolling between two rollers; width
        // grows with the settle.
        final double open = 0.55 + 0.45 * anim.clamp(0.0, 1.0);
        final Rect paper = Rect.fromCenter(
            center: r.center, width: r.width * open, height: r.height);
        canvas.drawShadow(Path()..addRect(paper),
            Colors.black.withValues(alpha: 0.3), 6, false);
        canvas.drawRect(
            paper,
            _fill(_a(
                dark ? const Color(0xFFF3E7CF) : const Color(0xFFFFF6E0),
                0.97)));
        final Paint line = _stroke(
            _a(const Color(0xFFB08D57), 0.5), 1.2 * scale);
        canvas.drawLine(Offset(paper.left + 6 * scale, paper.top + 5 * scale),
            Offset(paper.right - 6 * scale, paper.top + 5 * scale), line);
        canvas.drawLine(
            Offset(paper.left + 6 * scale, paper.bottom - 5 * scale),
            Offset(paper.right - 6 * scale, paper.bottom - 5 * scale),
            line);
        for (final double x in <double>[paper.left, paper.right]) {
          final RRect roller = RRect.fromRectAndRadius(
              Rect.fromCenter(
                  center: Offset(x, r.center.dy),
                  width: _p('rollRadius', 9) * 1.5,
                  height: r.height + 8 * scale),
              Radius.circular(_p('rollRadius', 9)));
          canvas.drawRRect(
              roller, _fill(_a(const Color(0xFFB08D57), 0.95)));
          canvas.drawCircle(Offset(x, r.top - 4 * scale),
              _p('rollRadius', 9) * 0.55,
              _fill(_a(const Color(0xFF8A6A3B), 0.95)));
          canvas.drawCircle(Offset(x, r.bottom + 4 * scale),
              _p('rollRadius', 9) * 0.55,
              _fill(_a(const Color(0xFF8A6A3B), 0.95)));
        }
      case BottomNavShape.orbit:
        // Planet + tilted elliptical ring + satellite whose
        // angle sweeps with the settle.
        final Offset c = r.center;
        // Planet extreme (knob 72) capped so the planet
        // cannot cover its own label or spill past the
        // ring it rides in.
        final double planetR = math.min(
                math.min(_p('knobDiameter', 44), cellW + 8 * scale),
                math.min(48 * scale, r.width * 0.72)) /
            2;
        final double tilt =
            _p('ringTilt', 18) / scale * math.pi / 180;
        canvas.save();
        canvas.translate(c.dx, c.dy);
        canvas.rotate(-tilt);
        canvas.drawOval(
            Rect.fromCenter(
                center: Offset.zero, width: r.width, height: r.height * 0.52),
            _stroke(_a(sel, 0.85), 2.4 * scale));
        canvas.restore();
        canvas.drawShadow(
            Path()..addOval(Rect.fromCircle(center: c, radius: planetR)),
            sel.withValues(alpha: 0.5),
            10,
            false);
        canvas.drawCircle(c, planetR, _fill(_a(sel, 0.95)));
        canvas.drawOval(
            Rect.fromCenter(
                center: Offset(c.dx - planetR * 0.35, c.dy - planetR * 0.4),
                width: planetR * 0.7,
                height: planetR * 0.45),
            _fill(Colors.white.withValues(alpha: 0.35 * glassAlpha)));
        final double a = -0.6 + anim * math.pi * 1.2;
        final Offset sat = Offset(
          c.dx + math.cos(a) * r.width / 2 * math.cos(tilt) -
              math.sin(a) * r.height * 0.26 * math.sin(tilt),
          c.dy - math.cos(a) * r.width / 2 * math.sin(tilt) -
              math.sin(a) * r.height * 0.26 * math.cos(tilt),
        );
        canvas.drawCircle(sat, 4 * scale, _fill(_a(sel, 1)));
        canvas.drawCircle(sat, 4 * scale,
            _stroke(Colors.white.withValues(alpha: 0.8), 1.2 * scale));
      case BottomNavShape.piano:
        // Pressed key: accent wash + glow, sunk by the
        // press depth (layout already moved it down).
        final RRect key = RRect.fromRectAndCorners(r,
            bottomLeft: Radius.circular(6 * scale),
            bottomRight: Radius.circular(6 * scale),
            topLeft: Radius.circular(3 * scale),
            topRight: Radius.circular(3 * scale));
        canvas.drawShadow(Path()..addRRect(key),
            sel.withValues(alpha: 0.55), _p('glowBlur', 14) / scale, false);
        canvas.drawRRect(key, _fill(_a(sel, 0.9)));
        canvas.drawRRect(
            key, _stroke(Colors.white.withValues(alpha: 0.6), 1.2 * scale));
      case BottomNavShape.ferris:
        // Gondola cabin hanging from the rim top, with a
        // hanger arm to the wheel.
        final RRect cabin = RRect.fromRectAndRadius(
            r, Radius.circular(math.min(radius, 14 * scale)));
        canvas.drawLine(Offset(r.center.dx, r.top - 8 * scale),
            Offset(r.center.dx, r.top), _stroke(_a(sel, 0.9), 3 * scale));
        canvas.drawCircle(Offset(r.center.dx, r.top - 8 * scale),
            3.4 * scale, _fill(_a(sel, 1)));
        canvas.drawShadow(Path()..addRRect(cabin),
            Colors.black.withValues(alpha: 0.35), 8, false);
        canvas.drawRRect(cabin, _fill(_a(sel, 0.95)));
        canvas.drawRRect(
            RRect.fromRectAndRadius(
                Rect.fromLTRB(r.left + 5 * scale, r.top + 5 * scale,
                    r.right - 5 * scale, r.top + 14 * scale),
                Radius.circular(5 * scale)),
            _fill(Colors.white.withValues(alpha: 0.45 * glassAlpha)));
      case BottomNavShape.lighthouse:
        // Striped tower, lamp room at the glyph, sweeping
        // beam cone whose angle settles across the bar.
        final double beamLen = _p('beamLength', 90);
        final double spread = _p('beamSpread', 26);
        final Offset lamp = layout.glyphCenter;
        final double sweep = (anim - 0.5) * 0.9;
        for (final double dir in <double>[1, -1]) {
          final double baseAngle = dir > 0 ? sweep : math.pi - sweep;
          final Path beam = Path()
            ..moveTo(lamp.dx, lamp.dy)
            ..lineTo(
                lamp.dx + math.cos(baseAngle - 0.16) * beamLen,
                lamp.dy + math.sin(baseAngle - 0.16) * beamLen)
            ..lineTo(
                lamp.dx + math.cos(baseAngle + 0.16) * beamLen,
                lamp.dy + math.sin(baseAngle + 0.16) * beamLen)
            ..close();
          canvas.drawPath(
              beam,
              _fill(const Color(0xFFFFD54F)
                  .withValues(alpha: 0.30 * glassAlpha)));
          // spread knob widens the cone via a second pass.
          final Path beam2 = Path()
            ..moveTo(lamp.dx, lamp.dy)
            ..lineTo(
                lamp.dx +
                    math.cos(baseAngle - spread / beamLen / scale * 0.5) *
                        beamLen *
                        0.7,
                lamp.dy +
                    math.sin(baseAngle - spread / beamLen / scale * 0.5) *
                        beamLen *
                        0.7)
            ..lineTo(
                lamp.dx +
                    math.cos(baseAngle + spread / beamLen / scale * 0.5) *
                        beamLen *
                        0.7,
                lamp.dy +
                    math.sin(baseAngle + spread / beamLen / scale * 0.5) *
                        beamLen *
                        0.7)
            ..close();
          canvas.drawPath(
              beam2,
              _fill(const Color(0xFFFFD54F)
                  .withValues(alpha: 0.18 * glassAlpha)));
        }
        // Tower trapezoid with red/white stripes.
        final Path tower = Path()
          ..moveTo(r.center.dx - r.width * 0.32, r.top + 14 * scale)
          ..lineTo(r.center.dx + r.width * 0.32, r.top + 14 * scale)
          ..lineTo(r.right, r.bottom)
          ..lineTo(r.left, r.bottom)
          ..close();
        canvas.save();
        canvas.clipPath(tower);
        canvas.drawRect(r, _fill(_a(Colors.white, 0.96)));
        for (int i = 0; i < 3; i++) {
          final double y = r.top + (20 + i * 15) * scale;
          canvas.drawRect(
              Rect.fromLTWH(r.left, y, r.width, 8 * scale),
              _fill(_a(const Color(0xFFE53935), 0.92)));
        }
        canvas.restore();
        canvas.drawPath(tower, _stroke(_a(ink, 0.35), 1.2 * scale));
        // Lamp room + roof.
        final RRect lampRoom = RRect.fromRectAndRadius(
            Rect.fromCenter(
                center: lamp, width: 30 * scale, height: 26 * scale),
            Radius.circular(6 * scale));
        canvas.drawRRect(
            lampRoom, _fill(_a(const Color(0xFFFFD54F), 0.95)));
        canvas.drawRRect(
            lampRoom, _stroke(_a(ink, 0.5), 1.4 * scale));
        final Path roof = Path()
          ..moveTo(lamp.dx - 18 * scale, lamp.dy - 13 * scale)
          ..lineTo(lamp.dx, lamp.dy - 24 * scale)
          ..lineTo(lamp.dx + 18 * scale, lamp.dy - 13 * scale)
          ..close();
        canvas.drawPath(roof, _fill(_a(const Color(0xFFE53935), 0.95)));
      case BottomNavShape.foldScreen:
        // Three folding panels: centre panel flat, side
        // panels angled away (shaded), unfolding with the
        // settle (foldAngle narrows the side panels).
        final double fold =
            (_p('foldAngle', 28) / scale).clamp(0.0, 60.0) / 60;
        final double open = 0.45 + 0.55 * anim.clamp(0.0, 1.0);
        final double centreW = r.width * 0.52;
        final double sideW = r.width * 0.24 * open * (1 - fold * 0.45);
        final double skew = 7 * scale * fold * open;
        Path panel(double x0, double x1, double skewTop) => Path()
          ..moveTo(x0, r.top + skewTop)
          ..lineTo(x1, r.top)
          ..lineTo(x1, r.bottom)
          ..lineTo(x0, r.bottom - skewTop)
          ..close();
        final Path leftPanel =
            panel(r.center.dx - centreW / 2 - sideW, r.center.dx - centreW / 2, skew);
        final Path rightPanel = Path()
          ..moveTo(r.center.dx + centreW / 2, r.top)
          ..lineTo(r.center.dx + centreW / 2 + sideW, r.top + skew)
          ..lineTo(r.center.dx + centreW / 2 + sideW, r.bottom - skew)
          ..lineTo(r.center.dx + centreW / 2, r.bottom)
          ..close();
        canvas.drawShadow(leftPanel,
            Colors.black.withValues(alpha: 0.3), 6, false);
        canvas.drawPath(leftPanel,
            _fill(_a(Color.lerp(sel, Colors.black, 0.28)!, 0.95)));
        canvas.drawPath(rightPanel,
            _fill(_a(Color.lerp(sel, Colors.black, 0.14)!, 0.95)));
        final RRect centre = RRect.fromRectAndRadius(
            Rect.fromCenter(
                center: r.center, width: centreW, height: r.height),
            Radius.circular(6 * scale));
        canvas.drawRRect(centre, _fill(_a(sel, 0.97)));
        final Paint hinge = _stroke(
            Colors.white.withValues(alpha: 0.55 * glassAlpha), 1.6 * scale);
        canvas.drawLine(Offset(r.center.dx - centreW / 2, r.top),
            Offset(r.center.dx - centreW / 2, r.bottom), hinge);
        canvas.drawLine(Offset(r.center.dx + centreW / 2, r.top),
            Offset(r.center.dx + centreW / 2, r.bottom), hinge);
        // Decorative motifs on the side panels.
        canvas.drawCircle(
            Offset(r.center.dx - centreW / 2 - sideW / 2, r.center.dy),
            4 * scale,
            _fill(Colors.white.withValues(alpha: 0.5 * glassAlpha)));
        canvas.drawCircle(
            Offset(r.center.dx + centreW / 2 + sideW / 2, r.center.dy),
            4 * scale,
            _fill(Colors.white.withValues(alpha: 0.5 * glassAlpha)));
      default:
        break;
    }
  }

  @override
  bool shouldRepaint(BottomNavScenePainter old) =>
      old.shape != shape ||
      old.params != params ||
      old.selectedPos != selectedPos ||
      old.itemCount != itemCount ||
      old.lift != lift ||
      old.barHeight != barHeight ||
      old.layer != layer ||
      old.sel != sel ||
      old.face != face ||
      old.dark != dark ||
      old.glassAlpha != glassAlpha ||
      old.anim != anim ||
      old.scale != scale;
}
