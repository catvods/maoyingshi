// Anti-regression audit for the 41 bottom-nav morphologies
// (2027-01-01): every kind's draw program is geometry-
// checked at first/middle/last selection and in the mini
// preview with the painter's own fit functions. A future
// morphology edit that grows an adornment over its icon,
// into neighbours, or out of the bar fails here in CI
// instead of on the user's phone.
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart' show Rect;
import 'package:moyingshi_flutter/bottom_nav_draw.dart';
import 'package:moyingshi_flutter/bottom_nav_draw_programs.dart';
import 'package:moyingshi_flutter/bottom_nav_style.dart';

void main() {
  test('all 41 kinds have a program within neighbour/bar bounds', () {
    expect(BottomNavStyle.values.length, 41);
    for (final BottomNavStyle style in BottomNavStyle.values) {
      final BottomNavDrawProgram? program =
          bottomNavDrawProgramForKind(style.id);
      expect(program, isNotNull, reason: '${style.id} 缺绘图指令');
      final Map<String, Object?> params = effectiveBottomNavParams(
          style.id, null, (String m) => FormatException(m));
      for (final (int sel, double width, double lift, double barH,
              int count)
          in <(int, double, double, double, int)>[
        (0, 360, 24, 64, 6),
        (2, 360, 24, 64, 6),
        (5, 360, 24, 64, 6),
        (0, 360, 24, 64, 7),
        (6, 360, 24, 64, 7),
        (2, 138, 18, 46, 6),
      ]) {
        final double cellW = width / count;
        for (final (int index, String op, Rect rect)
            in bottomNavDrawAdornmentBounds(
          program!,
          params: params,
          selectedIndex: sel,
          itemCount: count,
          barWidth: width,
          lift: lift,
          barHeight: barH,
        )) {
          final String where =
              '${style.id} step$index $op sel$sel w$width';
          expect(rect.width, lessThanOrEqualTo(cellW + 18.5),
              reason: '$where 宽 ${rect.width} 压邻格');
          expect(rect.height, lessThanOrEqualTo(barH + 0.5),
              reason: '$where 高 ${rect.height} 超栏面');
          expect(rect.left, greaterThanOrEqualTo(0),
              reason: '$where 左溢出');
          expect(rect.right, lessThanOrEqualTo(width + 0.5),
              reason: '$where 右溢出');
          expect(rect.top, greaterThanOrEqualTo(0),
              reason: '$where 上溢出');
          expect(rect.bottom,
              lessThanOrEqualTo(lift + barH + 16.5),
              reason: '$where 下溢出');
        }
      }
    }
  });

  test('complex morphologies keep their dedicated ops', () {
    final BottomNavDrawProgram zipper =
        bottomNavDrawProgramForKind('zipper')!;
    final List<String> ops = <String>[
      for (final Map<String, Object?> s in zipper.steps) '${s['op']}',
    ];
    // 仿真拉片 + 齿/布带轨道，不许退回简化方块。
    expect(ops, contains('zipperPull'));
    expect(ops, contains('teeth'));
    final BottomNavDrawProgram bump =
        bottomNavDrawProgramForKind('bump')!;
    expect(
        bump.steps.any((Map<String, Object?> s) =>
            s['op'] == 'circle' && s['repeat'] == 'selected'),
        isTrue);
  });

  test('oversize adornment is clamped and reported, bad def rejected',
      () {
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
    final List<String> notes =
        bottomNavDrawGeometryNotes(program, const <String, Object?>{});
    expect(notes, isNotEmpty);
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

  test('bad stored preset salvages with reason, rest survives', () {
    final (List<BottomNavPresetDef> defs, List<String> reasons) =
        parseBottomNavPresetFileSalvageWithReasons(
            '{"presets":[{"id":"bad one!"},{"id":"ok1",'
            '"kind":"bump","name":"好的"}]}');
    expect(defs.map((BottomNavPresetDef d) => d.id), contains('ok1'));
    expect(reasons, isNotEmpty);
  });
}
