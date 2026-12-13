import 'package:material_ui/material_ui.dart';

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
    return Scaffold(
      appBar: AppBar(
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
                  '底栏的七种样式和全局玻璃开关照常有效。',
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
      child: Material(
        color: scheme.surfaceContainerLow,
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
          dark ? const Color(0xFF000000) : const Color(0xFFF2F2F7),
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
    Widget miniRow(double badgeScale) {
      return Container(
        height: 20,
        decoration: BoxDecoration(
          color: rowColor,
          borderRadius: BorderRadius.circular(t.rowRadius * 0.6),
        ),
        padding: const EdgeInsets.symmetric(horizontal: 6),
        child: Row(
          children: [
            Container(
              width: 12 * badgeScale,
              height: 12 * badgeScale,
              decoration: BoxDecoration(
                color: scheme.primary,
                borderRadius:
                    BorderRadius.circular(t.iconBadgeRadius * 0.35),
              ),
            ),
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
          miniRow(style == UiStyle.current ? 1.3 : 1),
          const SizedBox(height: 5),
          miniRow(style == UiStyle.current ? 1.3 : 1),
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
                for (int i = 0; i < 4; i++)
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
                      i == 0 ? Icons.home : Icons.circle_outlined,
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
