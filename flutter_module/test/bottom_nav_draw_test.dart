// Anti-regression audit for the 53 dedicated bottom-nav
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
import 'package:moyingshi_flutter/bottom_nav_scene.dart';
import 'package:moyingshi_flutter/bottom_nav_style.dart';
import 'package:material_ui/material_ui.dart' show Color, Colors, Offset;

void main() {
  test('53 kinds: adornment bounds + centre at first/mid/last, '
      '7 cells, preview', () {
    expect(BottomNavStyle.values.length, 53);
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
        // Centre anchors are asserted against the CELL
        // centre from the renderer's own layout formulas,
        // not against the adornment rect (constructing
        // contentCenter from adornment.center made the old
        // check a tautology). Disc kinds （凸起/分岛圆钮/
        // 分岛/凹口/霓虹/唱片/蹦床/星轨）: glyph alone in
        // the disc, glyph centre == disc centre == cell
        // centre within 1dp. Group kinds （透镜/凹槽/幕布/
        // 折扇/弧形码头/传送带/水滴/卷轴/钢琴/摩天轮/屏风
        // ...): icon+name group centred on the cell, glyph
        // above the group centre by design. Horizontal
        // pills may shift a few dp at the ends
        // (pillGeometry neighbour protection) — bounded.
        final double recess =
            style.id == 'zipper' ? 9 * scale : 0;
        if (bottomNavDiscKinds.contains(style.id)) {
          expect(
              (g.glyphCenter.dx - g.adornment.center.dx).abs(),
              lessThanOrEqualTo(1),
              reason: '$where 图标不在圆钮圆心（横向）');
          expect(
              (g.glyphCenter.dy - g.adornment.center.dy).abs(),
              lessThanOrEqualTo(1),
              reason: '$where 图标不在圆钮圆心（纵向）');
          if (scale == 1) {
            expect(
                (g.glyphCenter.dx - g.cellCenterX).abs(),
                lessThanOrEqualTo(1),
                reason: '$where 圆钮图标偏离格中心');
            expect(
                (g.adornment.center.dx - g.cellCenterX).abs(),
                lessThanOrEqualTo(1),
                reason: '$where 圆钮偏离格中心');
          }
        } else if (bottomNavGroupKinds.contains(style.id)) {
          // Group centred on the cell (ends shrink the
          // adornment instead of shifting it); preview
          // scale allows the mini-scene floor shift.
          expect(
              (g.contentCenter.dx - g.cellCenterX).abs(),
              lessThanOrEqualTo(scale == 1 ? 1.5 : 6),
              reason: '$where 图文组中心偏离格中心');
          expect(
              (g.glyphCenter.dx - g.cellCenterX).abs(),
              lessThanOrEqualTo(scale == 1 ? 1.5 : 6),
              reason: '$where 图标横向偏离格中心');
          // Glyph rides above the group centre (column
          // group), never below it.
          expect(g.glyphCenter.dy,
              lessThanOrEqualTo(g.contentCenter.dy + 1),
              reason: '$where 图标应在图文组中心上方');
        } else if (style.id == 'doubleDrawer') {
          // Upper drawer spans the bar by design: the
          // icon+name group centres in the drawer (bar
          // centre), not on the selected cell.
          expect((g.contentCenter.dx - width / 2).abs(),
              lessThanOrEqualTo(1),
              reason: '$where 双层抽屉图文组不在栏中心');
        } else {
          // Horizontal pills / capsule row: group centre
          // stays near the cell centre (bounded end shift),
          // recess-adjusted for zipper.
          expect(
              (g.contentCenter.dx + recess - g.cellCenterX)
                  .abs(),
              lessThanOrEqualTo(14 * scale + 1),
              reason: '$where 图文组中心偏离格中心过远');
        }
      }
    }
  });

  test('scene motion anchors: ferris spokes turn, vinyl '
      'needle lands, orbit label inside the bar', () {
    expect(
        bottomNavFerrisSpokeAngle(0, 1) -
            bottomNavFerrisSpokeAngle(0, 0),
        closeTo(0.5, 1e-9));
    final BottomNavSceneLayout vinyl = bottomNavSceneLayout(
      shape: BottomNavShape.vinyl,
      params: effectiveBottomNavParams(
          'vinyl', null, (String m) => FormatException(m)),
      cx: 180,
      lift: 24,
      cellWidth: 60,
      barWidth: 360,
    );
    final Offset raised = bottomNavVinylNeedleTip(
        layout: vinyl, barWidth: 360, anim: 0);
    final Offset landed = bottomNavVinylNeedleTip(
        layout: vinyl, barWidth: 360, anim: 1);
    expect((raised - landed).distance, greaterThan(10));
    expect(landed.dx, closeTo(180 + 27 * 0.64, 0.01));
    expect(landed.dy, closeTo(24 + 17 - 27 * 0.6, 0.01));
    final Map<String, Object?> orbitParams =
        effectiveBottomNavParams(
            'orbit', null, (String m) => FormatException(m));
    final BottomNavSceneLayout orbit = bottomNavSceneLayout(
      shape: BottomNavShape.orbit,
      params: orbitParams,
      cx: 180,
      lift: 24,
      cellWidth: 60,
      barWidth: 360,
    );
    expect(orbit.labelCenter!.dy + 6, lessThanOrEqualTo(24 + 64));
    final BottomNavSceneLayout orbitPv = bottomNavSceneLayout(
      shape: BottomNavShape.orbit,
      params: orbitParams,
      cx: 57.5,
      lift: 18,
      cellWidth: 23,
      barWidth: 138,
      scale: 46 / 64,
    );
    expect(orbitPv.labelCenter!.dy + 4, lessThanOrEqualTo(64));
  });

  test('vinyl tonearm complete at first/mid/last, 6 and 7 '
      'cells, preview and mid-drag', () {
    final Map<String, Object?> params = effectiveBottomNavParams(
        'vinyl', null, (String m) => FormatException(m));
    for (final (double pos, double width, int count, double scale)
        in <(double, double, int, double)>[
      (0, 360, 6, 1),
      (2, 360, 6, 1),
      (5, 360, 6, 1),
      (0, 360, 7, 1),
      (3, 360, 7, 1),
      (6, 360, 7, 1),
      // Fractional drag into the last cell: the arm swings
      // over the top, never snapping or leaving the bar.
      (5.5, 360, 7, 1),
      (4.7, 360, 6, 1),
      // Mini preview scale, first/middle/last.
      (0, 138, 6, 46 / 64),
      (2, 138, 6, 46 / 64),
      (5, 138, 6, 46 / 64),
    ]) {
      final double cellW = width / count;
      final BottomNavSceneLayout layout = bottomNavSceneLayout(
        shape: BottomNavShape.vinyl,
        params: params,
        cx: (pos + 0.5) * cellW,
        lift: 24 * scale,
        cellWidth: cellW,
        barWidth: width,
        scale: scale,
      );
      final ({Offset pivot, Offset tip, double side}) arm =
          bottomNavVinylTonearm(
              layout: layout, barWidth: width, anim: 1, scale: scale);
      final Offset c = layout.adornment.center;
      final double rad = layout.adornment.width / 2;
      final String where = 'vinyl pos$pos n$count s$scale';
      // Pivot base wholly inside the bar horizontally and
      // clear of the disc face (not pressing the record)
      // and of the selected glyph at the spindle.
      expect(arm.pivot.dx, greaterThanOrEqualTo(6.5 * scale),
          reason: '$where 唱臂轴心左溢出');
      expect(arm.pivot.dx, lessThanOrEqualTo(width - 6.5 * scale),
          reason: '$where 唱臂轴心右溢出');
      expect(arm.pivot.dy - 6.5 * scale, greaterThanOrEqualTo(0),
          reason: '$where 唱臂轴心上溢出');
      expect((arm.pivot - c).distance,
          greaterThanOrEqualTo(rad + 6.5 * scale),
          reason: '$where 轴心压盘');
      expect((arm.pivot - layout.glyphCenter).distance,
          greaterThan(18 * scale),
          reason: '$where 轴心蹭选中图标');
      // Needle lands on the groove ring, clear of the glyph,
      // and never overshoots past the pivot on its side.
      final double tipR = (arm.tip - c).distance;
      expect(tipR, greaterThan(rad * 0.7),
          reason: '$where 唱针不在唱纹上（太靠中心）');
      expect(tipR, lessThan(rad * 0.95),
          reason: '$where 唱针不在唱纹上（出盘）');
      expect((arm.tip - layout.glyphCenter).distance,
          greaterThan(14 * scale),
          reason: '$where 唱针蹭选中图标');
      final double outward = arm.pivot.dx >= c.dx ? 1 : -1;
      expect((arm.tip.dx - arm.pivot.dx) * outward,
          lessThanOrEqualTo(1),
          reason: '$where 针尖越轴心');
      // Arm has real length at every position (the old
      // fixed-pivot arm collapsed to a stub at the end).
      expect((arm.tip - arm.pivot).distance,
          greaterThan(16 * scale),
          reason: '$where 唱臂形态不完整');
      // Raised needle (settle start) also stays in the bar
      // and short of the pivot.
      final ({Offset pivot, Offset tip, double side}) raised =
          bottomNavVinylTonearm(
              layout: layout, barWidth: width, anim: 0, scale: scale);
      expect(raised.tip.dx, greaterThanOrEqualTo(0),
          reason: '$where 抬起针尖左溢出');
      expect(raised.tip.dx, lessThanOrEqualTo(width),
          reason: '$where 抬起针尖右溢出');
      expect((raised.tip.dx - raised.pivot.dx) * outward,
          lessThanOrEqualTo(1),
          reason: '$where 抬起针尖越轴心');
    }
    // Last cell is fully mirrored: pivot left of the disc.
    final BottomNavSceneLayout last = bottomNavSceneLayout(
      shape: BottomNavShape.vinyl,
      params: params,
      cx: 6.5 * 360 / 7,
      lift: 24,
      cellWidth: 360 / 7,
      barWidth: 360,
    );
    final ({Offset pivot, Offset tip, double side}) lastArm =
        bottomNavVinylTonearm(layout: last, barWidth: 360, anim: 1);
    expect(lastArm.side, closeTo(-1, 0.01));
    expect(lastArm.pivot.dx, lessThan(last.adornment.left));
    expect(lastArm.tip.dx, lessThan(last.adornment.center.dx));
  });

  test('orbit/conveyor fine-param extremes stay in their cell',
      () {
    // 星轨极值：环宽 92 + 倾斜 40 + 行星 72；传送带极值：
    // 货箱 76。饰件宽不得吞掉两边邻格（格宽 + 小外溢）。
    for (final (BottomNavShape shape, Map<String, Object?> params)
        in <(BottomNavShape, Map<String, Object?>)>[
      (
        BottomNavShape.orbit,
        <String, Object?>{
          'ringWidth': 92,
          'ringTilt': 40,
          'knobDiameter': 72,
        }
      ),
      (
        BottomNavShape.conveyor,
        <String, Object?>{
          'crateWidth': 76,
          'beltHeight': 22,
          'rollerSize': 12,
        }
      ),
    ]) {
      for (final double pos in <double>[0, 3, 6]) {
        final BottomNavSceneLayout layout = bottomNavSceneLayout(
          shape: shape,
          params: params,
          cx: (pos + 0.5) * 360 / 7,
          lift: 24,
          cellWidth: 360 / 7,
          barWidth: 360,
        );
        expect(layout.adornment.width,
            lessThanOrEqualTo(360 / 7 + 16.5),
            reason: '$shape pos$pos 极值饰件压邻格');
        expect(layout.adornment.left, greaterThanOrEqualTo(-0.5),
            reason: '$shape pos$pos 极值左溢出');
        expect(layout.adornment.right, lessThanOrEqualTo(360.5),
            reason: '$shape pos$pos 极值右溢出');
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

  test('12 scene kinds parse with params, bad known draw '
      'repaired, custom bad draw rejected', () {
    const List<String> sceneKinds = <String>[
      'conveyor', 'paperPlane', 'droplet', 'vinyl',
      'trampoline', 'maglev', 'scroll', 'orbit', 'piano',
      'ferris', 'lighthouse', 'foldScreen',
    ];
    for (final String kind in sceneKinds) {
      final BottomNavPresetDef def = BottomNavPresetDef.parse(
        <String, Object?>{
          'id': kind,
          'kind': kind,
          'name': kind,
          'category': '动态场景',
        },
        where: 'test',
      );
      expect(def.category, '动态场景');
      expect(def.params.length, greaterThanOrEqualTo(4),
          reason: '$kind 细参数表不全');
      expect(def.spec.shape.name, kind);
    }
    // Broken draw on a known kind: preset survives,
    // renders dedicated, repair is flagged + noted.
    final BottomNavPresetDef repaired = BottomNavPresetDef.parse(
      <String, Object?>{
        'id': 'vinyl',
        'kind': 'vinyl',
        'name': '旋转唱片',
        'draw': <String, Object?>{
          'mode': 'program',
          'steps': <Object?>[
            <String, Object?>{'op': 'nope'},
          ],
        },
      },
      where: 'test',
    );
    expect(repaired.drawIgnoredBad, isTrue);
    expect(repaired.draw, isNull);
    expect(repaired.spec.shape, BottomNavShape.vinyl);
    expect(repaired.toJson().containsKey('draw'), isFalse);
    final List<String> notes = bottomNavPresetNormalizationNotes(
        <String, Object?>{
          'id': 'vinyl',
          'kind': 'vinyl',
          'spec': <String, Object?>{},
          'draw': <String, Object?>{
            'mode': 'legacy',
            'steps': <Object?>[
              <String, Object?>{
                'op': 'circle',
                'cx': 0,
                'cy': 0,
                'r': 9,
              },
            ],
          },
        });
    expect(notes.join(), contains('会被忽略'));
    // Whole-file import with one broken known draw does
    // not fail the batch.
    final List<BottomNavPresetDef> batch =
        parseBottomNavPresetFile(
            '{"presets":[{"id":"orbit","kind":"orbit",'
            '"name":"星轨环绕","draw":{"steps":[{"op":"x"}]}},'
            '{"id":"piano","kind":"piano","name":"钢琴键"}]}');
    expect(batch.length, 2);
    // Custom broken draw still rejects with a reason.
    expect(
        () => BottomNavPresetDef.parse(
              <String, Object?>{
                'id': 'mybar3',
                'kind': 'custom',
                'name': '坏指令',
                'draw': <String, Object?>{
                  'steps': <Object?>[
                    <String, Object?>{'op': 'x'},
                  ],
                },
              },
              where: 'test',
            ),
        throwsFormatException);
    // Custom separate/sideDock limit is stated.
    final List<String> limitNotes =
        bottomNavPresetNormalizationNotes(<String, Object?>{
      'id': 'mybar4',
      'kind': 'custom',
      'spec': <String, Object?>{'separateButtons': true},
      'draw': <String, Object?>{
        'mode': 'program',
        'steps': <Object?>[
          <String, Object?>{
            'op': 'rrect',
            'x': 0,
            'y': 24,
            'w': 360,
            'h': 64,
          },
        ],
      },
    });
    expect(limitNotes.join(), contains('做不了'));
  });

  test('custom opaque selected disc gets paired foreground',
      () {
    final BottomNavDrawProgram program = parseBottomNavDraw(
      <String, Object?>{
        'mode': 'program',
        'steps': <Object?>[
          <String, Object?>{
            'op': 'circle',
            'layer': 'over',
            'repeat': 'selected',
            'cx': r'$selX',
            'cy': 40,
            'r': 26,
            'fill': 'selected',
          },
        ],
      },
      (String m) => FormatException(m),
    );
    // Saturated blue disc -> white glyph (not blue-on-blue).
    expect(
        bottomNavDrawSelectedForeground(
            program, const Color(0xFF0A84FF)),
        Colors.white);
    // Pale fill -> dark ink.
    final BottomNavDrawProgram pale = parseBottomNavDraw(
      <String, Object?>{
        'mode': 'program',
        'steps': <Object?>[
          <String, Object?>{
            'op': 'rrect',
            'layer': 'over',
            'repeat': 'selected',
            'x': 0,
            'y': 24,
            'w': 60,
            'h': 44,
            'fill': '#FFF3B0',
          },
        ],
      },
      (String m) => FormatException(m),
    );
    expect(
        bottomNavDrawSelectedForeground(
            pale, const Color(0xFF0A84FF)),
        const Color(0xFF22252B));
  });
}
