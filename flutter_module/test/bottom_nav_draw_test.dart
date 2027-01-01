// Anti-regression audit for the 41 dedicated bottom-nav
// morphologies (2027-01-01, back to the 2027.01.01-3
// drawing): every kind's selected adornment is geometry-
// checked at first/middle/last selection, 7 cells and mini
// preview scale with the dedicated renderer's own anchors
// (bottomNavDedicatedGeometry). A future morphology edit
// that grows an adornment over its neighbours, out of the
// bar, or pushes the glyph off the adornment centre (the
// bump gear-off-centre screenshot) fails here in CI instead
// of on the user's phone. Instruction programs are only
// the kind "custom" fallback now; known kinds carrying a
// draw must ignore it and keep their dedicated drawing.
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:moyingshi_flutter/bottom_nav_draw.dart';
import 'package:moyingshi_flutter/bottom_nav_style.dart';

void main() {
  test('41 kinds: adornment bounds + centre at first/mid/last, '
      '7 cells, preview', () {
    expect(BottomNavStyle.values.length, 41);
    for (final BottomNavStyle style in BottomNavStyle.values) {
      final Map<String, Object?> params = effectiveBottomNavParams(
          style.id, null, (String m) => FormatException(m));
      for (final (double pos, double width, int count, double scale)
          in <(double, double, int, double)>[
        (0, 360, 6, 1),
        (2, 360, 6, 1),
        (5, 360, 6, 1),
        (0, 360, 7, 1),
        (3, 360, 7, 1),
        (6, 360, 7, 1),
        // Fractional drag position between cells.
        (2.5, 360, 6, 1),
        // Mini preview scene (138dp wide, bar 46/64 scale),
        // selected middle like the picker card.
        (2, 138, 6, 46 / 64),
        (0, 138, 6, 46 / 64),
        (5, 138, 6, 46 / 64),
      ]) {
        final BottomNavAdornmentGeometry g =
            bottomNavDedicatedGeometry(
          style: style,
          params: params,
          selectedPos: pos,
          itemCount: count,
          barWidth: width,
          scale: scale,
        );
        final double cellW = width / count;
        final String where = '${style.id} pos$pos w$width '
            'n$count s$scale';
        // Preview cards overlap neighbouring empty padding
        // by design (selected middle, mini scene), so the
        // neighbour allowance is wider at preview scale.
        // 双层抽屉 upper drawer spans the bar by design.
        if (style.id != 'doubleDrawer') {
          expect(
              g.adornment.width,
              lessThanOrEqualTo(
                  cellW + (scale < 1 ? 34 : 18.5) * scale),
              reason: '$where 饰件宽 ${g.adornment.width} 压邻格');
        }
        expect(g.adornment.height,
            lessThanOrEqualTo(g.lift + g.barHeight + 0.5),
            reason: '$where 饰件高 ${g.adornment.height} 超栏面');
        expect(g.adornment.left, greaterThanOrEqualTo(-0.5),
            reason: '$where 左溢出');
        expect(g.adornment.right, lessThanOrEqualTo(width + 0.5),
            reason: '$where 右溢出');
        expect(g.adornment.top, greaterThanOrEqualTo(-4 * scale),
            reason: '$where 上溢出');
        expect(g.adornment.bottom,
            lessThanOrEqualTo(
                g.lift + g.barHeight + 16.5 * scale),
            reason: '$where 下溢出');
        // Content centre coincides with the adornment centre
        // (zipper: the stamped recess centre, left of the
        // ring zone) within 1dp, first/middle/last and while
        // dragging.
        final double recess =
            style.id == 'zipper' ? 9 * scale : 0;
        expect(
            (g.contentCenter.dx -
                    (g.adornment.center.dx - recess))
                .abs(),
            lessThanOrEqualTo(1),
            reason: '$where 图文组中心偏离饰件中心');
        expect(
            (g.contentCenter.dy - g.adornment.center.dy).abs(),
            lessThanOrEqualTo(1),
            reason: '$where 图文组纵向偏离饰件中心');
        // Disc kinds: the glyph itself is the disc content,
        // so icon centre == disc centre within 1dp (bump
        // 凸起圆钮 gear-in-the-blue-disc, user screenshot).
        if (bottomNavDiscKinds.contains(style.id)) {
          expect(
              (g.glyphCenter.dx - g.adornment.center.dx).abs(),
              lessThanOrEqualTo(1),
              reason: '$where 图标不在圆钮圆心（横向）');
          expect(
              (g.glyphCenter.dy - g.adornment.center.dy).abs(),
              lessThanOrEqualTo(1),
              reason: '$where 图标不在圆钮圆心（纵向）');
          // At real bar scale the disc also stays centred on
          // its cell (fitWidth shrinks at the ends instead of
          // shifting sideways), drag position included.
          if (scale == 1) {
            expect(
                (g.adornment.center.dx - g.cellCenterX).abs(),
                lessThanOrEqualTo(1),
                reason: '$where 圆钮偏离格中心');
          }
        }
      }
    }
  });

  test('bump disc centre is the cell centre, label below', () {
    final Map<String, Object?> params = effectiveBottomNavParams(
        'bump', null, (String m) => FormatException(m));
    for (final double pos in <double>[0, 2, 5]) {
      final BottomNavAdornmentGeometry g =
          bottomNavDedicatedGeometry(
        style: BottomNavStyle.bump,
        params: params,
        selectedPos: pos,
        itemCount: 6,
        barWidth: 360,
      );
      expect(g.adornment.center.dx, closeTo((pos + 0.5) * 60, 1));
      // Disc centre on the bar top edge; glyph centred in it.
      expect(g.adornment.center.dy, closeTo(g.lift, 1));
      expect(g.glyphCenter, g.adornment.center);
    }
  });

  test('known kind draw is ignored, pick survives, custom '
      'falls back to instructions', () {
    // A -4/-5 instruction definition of a known kind imports
    // and loads, but renders dedicated: draw normalised to
    // legacy, spec shape is the kind shape, id/kind kept.
    final BottomNavPresetDef bump = BottomNavPresetDef.parse(
      <String, Object?>{
        'id': 'bump',
        'kind': 'bump',
        'name': '凸起圆钮',
        'draw': <String, Object?>{
          'version': 1,
          'mode': 'program',
          'steps': <Object?>[
            <String, Object?>{
              'op': 'circle',
              'layer': 'over',
              'repeat': 'selected',
              'cx': r'$selX',
              'cy': 40,
              'r': 28,
              'fill': 'selected',
            },
          ],
        },
      },
      where: 'test',
    );
    expect(bump.draw, isNotNull);
    expect(bump.draw!.isProgram, isFalse);
    expect(bump.spec.drawProgram!.isProgram, isFalse);
    expect(bump.spec.shape, BottomNavShape.bump);
    // Editing draw in the code editor cannot restyle it, and
    // the normalization note says so.
    final List<String> notes = bottomNavPresetNormalizationNotes(
        <String, Object?>{
          'id': 'bump',
          'kind': 'bump',
          'spec': <String, Object?>{},
          'draw': <String, Object?>{'mode': 'program'},
        });
    expect(notes.join(), contains('专用画法'));
    // Zipper likewise: dedicated仿真 pull, not the program.
    final BottomNavPresetDef zipper = BottomNavPresetDef.parse(
      <String, Object?>{
        'id': 'zipper',
        'kind': 'zipper',
        'name': '拉链',
        'draw': <String, Object?>{
          'version': 1,
          'mode': 'program',
          'steps': <Object?>[
            <String, Object?>{
              'op': 'rrect',
              'layer': 'over',
              'repeat': 'selected',
              'x': 0,
              'y': 0,
              'w': 80,
              'h': 46,
              'fill': 'selected',
            },
          ],
        },
      },
      where: 'test',
    );
    expect(zipper.spec.shape, BottomNavShape.zipper);
    expect(zipper.spec.drawProgram!.isProgram, isFalse);
    // Custom with a program keeps the instruction fallback;
    // custom without one is rejected with a reason.
    final BottomNavPresetDef custom = BottomNavPresetDef.parse(
      <String, Object?>{
        'id': 'mybar',
        'kind': 'custom',
        'name': '我的底栏',
        'draw': <String, Object?>{
          'version': 1,
          'mode': 'program',
          'steps': <Object?>[
            <String, Object?>{
              'op': 'rrect',
              'layer': 'under',
              'x': 0,
              'y': 24,
              'w': 360,
              'h': 64,
              'fill': 'face',
            },
          ],
        },
      },
      where: 'test',
    );
    expect(custom.spec.drawProgram!.isProgram, isTrue);
    expect(
        () => BottomNavPresetDef.parse(
              <String, Object?>{
                'id': 'mybar2',
                'kind': 'custom',
                'name': '无指令',
              },
              where: 'test',
            ),
        throwsFormatException);
    // Builtins carry no draw at all.
    for (final BottomNavPresetDef d in builtinPresetDefs) {
      expect(d.draw, isNull, reason: '${d.id} 本体不应带 draw');
    }
  });

  test('custom oversize adornment clamped/reported, bad def '
      'rejected', () {
    final BottomNavDrawProgram program = parseBottomNavDraw(
      <String, Object?>{
        'version': 1,
        'mode': 'program',
        'steps': <Object?>[
          <String, Object?>{
            'op': 'circle',
            'layer': 'over',
            'repeat': 'selected',
            'cx': r'$selX',
            'cy': 40,
            'r': 90,
            'fill': 'selected',
          },
        ],
      },
      (String m) => FormatException(m),
    );
    expect(
        bottomNavDrawGeometryNotes(
            program, const <String, Object?>{}),
        isNotEmpty);
    expect(
        () => parseBottomNavDraw(
              <String, Object?>{
                'version': 1,
                'mode': 'program',
                'steps': <Object?>[
                  <String, Object?>{'op': 'zipperPull'},
                ],
              },
              (String m) => FormatException(m),
            ),
        throwsFormatException);
  });

  test('bad stored preset salvages with reason, rest survives; '
      'instruction file loads whole', () {
    final (List<BottomNavPresetDef> defs, List<String> reasons) =
        parseBottomNavPresetFileSalvageWithReasons(
            '{"presets":[{"id":"bad one!"},{"id":"ok1",'
            '"kind":"bump","name":"好的"}]}');
    expect(defs.map((BottomNavPresetDef d) => d.id), contains('ok1'));
    expect(reasons, isNotEmpty);
    // A stored -5 instruction preset keeps its id/kind and
    // loads as dedicated (no re-import needed).
    final String stored = jsonEncode(<String, Object?>{
      'presets': <Object?>[
        <String, Object?>{
          'id': 'island',
          'kind': 'island',
          'name': '悬浮窄岛',
          'draw': <String, Object?>{
            'version': 1,
            'mode': 'program',
            'steps': <Object?>[
              <String, Object?>{
                'op': 'rrect',
                'layer': 'under',
                'x': 36,
                'y': 24,
                'w': 288,
                'h': 56,
                'fill': 'face',
              },
            ],
          },
        },
      ],
    });
    final List<BottomNavPresetDef> loaded =
        parseBottomNavPresetFileSalvage(stored);
    expect(loaded.single.id, 'island');
    expect(loaded.single.spec.shape, BottomNavShape.island);
    expect(loaded.single.spec.drawProgram!.isProgram, isFalse);
  });
}
