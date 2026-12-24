import 'package:material_ui/material_ui.dart';

import 'ui_glass.dart';
import 'ui_style.dart';

/// 界面风格 picker, pushed from the 主题界面 page row. Four cards, each
/// with a miniature preview drawn in that style's own geometry
/// (grouped rows, switch, bottom bar), so the choice reads at a
/// glance. Tapping applies instantly — the whole app, this page
/// included, restyles through [uiStyle] — and persists host-side.
class UiStylePage extends StatelessWidget {
  const UiStylePage({super.key});

  @override
  Widget build(BuildContext context) {
    // The bar face the theme would paint, kept exact while the
    // global glass is off; while on, the GlassSurface flexible
    // space blurs/tints it like every other page's bar.
    final Color barFace = Theme.of(context).appBarTheme.backgroundColor ??
        Theme.of(context).colorScheme.surface;
    return Scaffold(
      appBar: AppBar(
        backgroundColor: Colors.transparent,
        flexibleSpace: GlassSurface(
          keepBlurWhileScrolling: true,
          solidColor: barFace,
          tintColor: barFace.withAlpha(255),
          child: const SizedBox.expand(),
        ),
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          onPressed: () => Navigator.of(context).pop(),
        ),
        title: const Text('界面风格'),
      ),
      body: ValueListenableBuilder<UiStyle>(
        valueListenable: uiStyle,
        builder: (BuildContext context, UiStyle current, Widget? _) {
          return ListView(
            padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
            children: [
              for (final UiStyle style in UiStyle.values)
                _StyleCard(
                  style: style,
                  selected: style == current,
                  onTap: () => pickUiStyle(style),
                ),
              Padding(
                padding: const EdgeInsets.only(top: 12, left: 4, right: 4),
                child: Text(
                  '界面风格只改变组件的样子，不改变主题配色；'
                  '底栏的七种样式照常有效。开启全局玻璃时，顶栏、'
                  '卡片与设置列表等控件统一为玻璃面。',
                  style: TextStyle(
                    color: Theme.of(context).colorScheme.onSurfaceVariant,
                    fontSize: 13,
                  ),
                ),
              ),
            ],
          );
        },
      ),
    );
  }
}

class _StyleCard extends StatelessWidget {
  const _StyleCard({
    required this.style,
    required this.selected,
    required this.onTap,
  });

  final UiStyle style;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final UiStyleTokens t = style.tokens;
    return Padding(
      padding: const EdgeInsets.only(top: 8),
      child: GlassSurface(
        borderRadius: BorderRadius.circular(t.cardRadius + 4),
        solidColor: scheme.surfaceContainerLow,
        child: Material(
          color: Colors.transparent,
          borderRadius: BorderRadius.circular(t.cardRadius + 4),
          child: InkWell(
            onTap: onTap,
            borderRadius: BorderRadius.circular(t.cardRadius + 4),
            child: Container(
              padding: const EdgeInsets.all(16),
              decoration: BoxDecoration(
                borderRadius: BorderRadius.circular(t.cardRadius + 4),
                border: Border.all(
                  color: selected ? scheme.primary : Colors.transparent,
                  width: 2,
                ),
              ),
              child: Row(
                children: [
                  _StylePreview(style: style),
                  const SizedBox(width: 16),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          style.displayName,
                          style: const TextStyle(
                            fontSize: 16,
                            fontWeight: FontWeight.w600,
                          ),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          style.description,
                          style: TextStyle(
                            color: scheme.onSurfaceVariant,
                            fontSize: 13,
                          ),
                        ),
                      ],
                    ),
                  ),
                  if (selected)
                    Icon(Icons.check_circle, color: scheme.primary, size: 22),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// A 96×72 miniature of the shell in [style]: two settings rows
/// (icon badge + title bar + switch) over a bottom bar with a
/// selected item, all in the style's radii and treatments. Colors
/// come from the live scheme, like the real thing.
class _StylePreview extends StatelessWidget {
  const _StylePreview({required this.style});

  final UiStyle style;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final bool dark = scheme.brightness == Brightness.dark;
    final UiStyleTokens t = style.tokens;
    final Color page = switch (style) {
      UiStyle.ios => Color.lerp(
          scheme.surface,
          dark ? const Color(0xFF0B0E14) : const Color(0xFFEDF0F5),
          0.65,
        )!,
      UiStyle.harmony => Color.lerp(
          scheme.surface,
          dark ? const Color(0xFF16181D) : const Color(0xFFF1F3F5),
          0.65,
        )!,
      _ => scheme.surface,
    };
    final Color rowColor = switch (style) {
      UiStyle.ios => scheme.surfaceContainerLowest,
      _ => scheme.surfaceContainerLow,
    };
    final Color switchOn = style == UiStyle.ios
        ? const Color(0xFF34C759)
        : scheme.primary;
    // Badge in the style's own icon language, like the real
    // settings rows: iOS vivid rounded square + white symbol,
    // HarmonyOS gradient square + white symbol, Material tonal
    // circle + filled glyph, 原生 the historical primary circle.
    Widget miniBadge(IconData glyph, Color vivid) {
      final double size = 12 * (style == UiStyle.current ? 1.3 : 1);
      return Container(
        width: size,
        height: size,
        decoration: BoxDecoration(
          color: switch (style) {
            UiStyle.material => scheme.secondaryContainer,
            UiStyle.current => scheme.primary,
            _ => vivid,
          },
          gradient: style == UiStyle.harmony
              ? LinearGradient(
                  begin: Alignment.topLeft,
                  end: Alignment.bottomRight,
                  colors: <Color>[
                    Color.lerp(vivid, Colors.white, 0.35)!,
                    vivid,
                    Color.lerp(vivid, Colors.black, 0.18)!,
                  ],
                )
              : null,
          borderRadius: BorderRadius.circular(t.iconBadgeRadius * 0.35),
        ),
        child: Icon(
          uiStyleIcon(glyph, style, selected: true),
          size: size * 0.72,
          color: style == UiStyle.material
              ? scheme.onSecondaryContainer
              : Colors.white,
        ),
      );
    }

    Widget miniRow(IconData glyph, Color vivid) {
      return Container(
        height: 20,
        decoration: BoxDecoration(
          color: rowColor,
          borderRadius: BorderRadius.circular(t.rowRadius * 0.6),
        ),
        padding: const EdgeInsets.symmetric(horizontal: 6),
        child: Row(
          children: [
            miniBadge(glyph, vivid),
            const SizedBox(width: 5),
            Container(
              width: 26,
              height: 5,
              decoration: BoxDecoration(
                color: scheme.onSurface.withAlpha(150),
                borderRadius: BorderRadius.circular(2.5),
              ),
            ),
            const Spacer(),
            // Mini switch: track + thumb at the on position.
            Container(
              width: 20,
              height: 12,
              decoration: BoxDecoration(
                color: switchOn,
                borderRadius: BorderRadius.circular(6),
              ),
              child: Align(
                alignment: Alignment.centerRight,
                child: Container(
                  width: 10,
                  height: 10,
                  margin: const EdgeInsets.only(right: 1),
                  decoration: const BoxDecoration(
                    color: Colors.white,
                    shape: BoxShape.circle,
                  ),
                  child: style == UiStyle.material
                      ? Icon(Icons.check, size: 7, color: scheme.primary)
                      : null,
                ),
              ),
            ),
          ],
        ),
      );
    }

    return Container(
      width: 96,
      height: 72,
      padding: const EdgeInsets.fromLTRB(8, 8, 8, 6),
      decoration: BoxDecoration(
        color: page,
        borderRadius: BorderRadius.circular(12),
        border: Border.all(color: scheme.outlineVariant),
      ),
      child: Column(
        children: [
          miniRow(Icons.settings_outlined, const Color(0xFF8E8E93)),
          const SizedBox(height: 5),
          miniRow(Icons.notifications_outlined, const Color(0xFFFF3B30)),
          const Spacer(),
          // Mini bottom bar: frosted capsule (iOS/current), round
          // floating bar (HarmonyOS), M3 bar with indicator pill.
          Container(
            height: 16,
            decoration: BoxDecoration(
              color: style == UiStyle.material
                  ? scheme.surfaceContainer
                  : rowColor.withAlpha(style == UiStyle.ios ? 200 : 255),
              borderRadius: BorderRadius.circular(
                style == UiStyle.material ? 8 : 8,
              ),
            ),
            child: Row(
              mainAxisAlignment: MainAxisAlignment.spaceEvenly,
              children: [
                for (final (int i, String token) in <String>[
                  'vod',
                  'live',
                  'local_source',
                  'setting',
                ].indexed)
                  Container(
                    width: i == 0 && style == UiStyle.material ? 18 : 10,
                    height: 10,
                    decoration: BoxDecoration(
                      color: i == 0
                          ? (style == UiStyle.material
                              ? scheme.secondaryContainer
                              : scheme.primary.withAlpha(60))
                          : Colors.transparent,
                      borderRadius: BorderRadius.circular(5),
                    ),
                    child: Icon(
                      uiStyleTabIcon(token, style, selected: i == 0),
                      size: 8,
                      color: i == 0
                          ? scheme.primary
                          : scheme.onSurfaceVariant,
                    ),
                  ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
