import 'package:material_ui/material_ui.dart';

import 'bottom_nav_style.dart';
import 'home_theme.dart';
import 'pigeon/b11_home_messages.g.dart';
import 'ui_glass.dart';
import 'ui_style.dart';
import 'widgets/settings_row.dart';

/// 底部导航栏 settings page: the seven presets of the reference
/// screenshot (快速套用 grid, one card per preset with a small
/// preview + name + one-line description), the
/// 「整套外观一步切换；导航项目、配色和我的预设不受影响。」 footnote,
/// and the current-style summary row (preset · light/dark · item
/// count + 展开).
///
/// Opened from the 底部导航栏 row in the theme library
/// (theme_library_page.dart, pushed as a plain route); it also
/// remains a member of the `/settings` family
/// (b3_settings_a_page.dart, route `/bottomnav`) for direct
/// entry. Tapping a card calls
/// [BottomNavStyleController.pickManual]: the shell bar switches
/// immediately, no restart or re-entry, and the pick persists
/// until a theme that declares its own style is applied (see the
/// priority rule in bottom_nav_style.dart).
///
/// The page is pure Dart: the fork has no native counterpart for
/// these presets (upstream has no such system — see the report),
/// so its strings are hard-coded here, not read from a host
/// snapshot. The previews draw the fork's actual nav items
/// (首页/直播/短剧/追更/实验室/设置); the reference screenshot's
/// four icons (首页/电视/日历/设置) are only a示意.
///
/// There is deliberately no 「首页推送入口」 section: the screenshot
/// shows its header but no mechanism behind it, and no push
/// mechanism is invented here — only the summary row.
class BottomNavStylePage extends StatefulWidget {
  const BottomNavStylePage({super.key, required this.onBack});

  final VoidCallback onBack;

  @override
  State<BottomNavStylePage> createState() => _BottomNavStylePageState();
}

class _BottomNavStylePageState extends State<BottomNavStylePage> {
  final B11HostApi _api = B11HostApi();

  /// The shell snapshot, best-effort: only used for the summary
  /// row's item count and the expanded item list. A failed load
  /// hides the count instead of blocking the page.
  B11HomeScreen? _screen;

  bool _expanded = false;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final B11HomeScreen screen = await _api.getHomeShell();
      if (mounted) setState(() => _screen = screen);
    } catch (_) {
      // Summary row falls back to style + light/dark only.
    }
  }

  @override
  Widget build(BuildContext context) {
    return AnimatedBuilder(
      animation: Listenable.merge(
        <Listenable>[
          bottomNavStyleController.effective,
          homeThemeId,
        ],
      ),
      builder: (BuildContext context, Widget? _) {
        final BottomNavStyle effective =
            bottomNavStyleController.effective.value;
        final HomeThemeEntry entry = homeThemeEntry(homeThemeId.value);
        // The bar's actual light/dark: a theme that tints the bar
        // decides it, otherwise the app's dark mode does.
        final bool dark = entry.barTint != null
            ? entry.dark
            : uiConfig.value.darkMode;
        final List<B11NavItem> items = (_screen?.navItems ?? const [])
            .where((B11NavItem item) => item.visible)
            .toList();
        return Scaffold(
          appBar: AppBar(
            backgroundColor: Colors.transparent,
            flexibleSpace: const GlassSurface(
              keepBlurWhileScrolling: true,
              showRim: false,
              child: SizedBox.expand(),
            ),
            leading: IconButton(
              icon: const Icon(Icons.arrow_back),
              onPressed: widget.onBack,
            ),
            title: const Text('底部导航栏'),
          ),
          body: SingleChildScrollView(
            padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const SettingsGroupHeader(title: '快速套用'),
                GridView.builder(
                  shrinkWrap: true,
                  physics: const NeverScrollableScrollPhysics(),
                  gridDelegate:
                      const SliverGridDelegateWithFixedCrossAxisCount(
                    crossAxisCount: 2,
                    crossAxisSpacing: 12,
                    mainAxisSpacing: 12,
                    childAspectRatio: 1.05,
                  ),
                  itemCount: BottomNavStyle.values.length,
                  itemBuilder: (BuildContext context, int index) {
                    final BottomNavStyle style =
                        BottomNavStyle.values[index];
                    return _PresetCard(
                      style: style,
                      dark: dark,
                      selected: style == effective,
                      onTap: () =>
                          bottomNavStyleController.pickManual(style),
                    );
                  },
                ),
                Padding(
                  padding: const EdgeInsets.only(top: 16),
                  child: Text(
                    '整套外观一步切换；导航项目、配色和我的预设不受影响。',
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.onSurfaceVariant,
                      fontSize: 14,
                    ),
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.only(top: 8),
                  child: Text(
                    '手动选择一直有效，直到应用一个自带导航样式的主题。',
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.onSurfaceVariant,
                      fontSize: 13,
                    ),
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.only(top: 16),
                  child: _SummaryRow(
                    style: effective,
                    themeEntry: entry,
                    dark: dark,
                    items: items,
                    expanded: _expanded,
                    onToggle: () =>
                        setState(() => _expanded = !_expanded),
                  ),
                ),
              ],
            ),
          ),
        );
      },
    );
  }
}

/// One preset card: mini preview + name + one-line description.
/// The selected card carries an accent border and a check.
class _PresetCard extends StatelessWidget {
  const _PresetCard({
    required this.style,
    required this.dark,
    required this.selected,
    required this.onTap,
  });

  final BottomNavStyle style;
  final bool dark;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return GlassSurface(
      borderRadius: BorderRadius.circular(16),
      child: Material(
        color: Colors.transparent,
        borderRadius: BorderRadius.circular(16),
        child: InkWell(
          onTap: onTap,
          borderRadius: BorderRadius.circular(16),
          child: Container(
            decoration: BoxDecoration(
              borderRadius: BorderRadius.circular(16),
              border: selected
                  ? Border.all(color: scheme.primary, width: 2)
                  : null,
            ),
            padding: const EdgeInsets.fromLTRB(12, 12, 12, 10),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                _StylePreview(style: style, dark: dark),
                const SizedBox(height: 10),
                Row(
                  children: [
                    Expanded(
                      child: Text(
                        style.displayName,
                        style: const TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.bold,
                        ),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                    if (selected)
                      Icon(
                        Icons.check_circle,
                        color: scheme.primary,
                        size: 18,
                      ),
                  ],
                ),
                const SizedBox(height: 2),
                Text(
                  style.description,
                  style: TextStyle(
                    color: scheme.onSurfaceVariant,
                    fontSize: 13,
                  ),
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// The fork's actual nav items, in bar order, for the previews.
/// (The reference screenshot shows four icons only as a示意.)
const List<String> _previewTokens = <String>[
  'vod',
  'live',
  'drama',
  'following',
  'local_source',
  'setting',
];


/// A schematic mini bar for one preset: the preset's own geometry
/// (capsule / full-width strip / separate buttons / split with a
/// search circle) with the six real items as 12dp icons, the first
/// one selected.
class _StylePreview extends StatelessWidget {
  const _StylePreview({required this.style, required this.dark});

  final BottomNavStyle style;

  /// The real bar's light/dark (theme tint or app dark mode);
  /// kept for the summary, the preview itself paints from the
  /// live scheme so it matches the page it sits on.
  final bool dark;

  @override
  Widget build(BuildContext context) {
    // Preview in the current theme + interface style: scheme
    // tokens for the bar face and icons (a dark theme previews a
    // dark bar), the real per-system tab glyphs, and a selected
    // pill/label in the paired container colours — never a
    // hardcoded light bar with washed-out icons on a dark card.
    return ValueListenableBuilder<UiStyle>(
      valueListenable: uiStyle,
      builder: (BuildContext context, UiStyle ui, Widget? _) {
        final ColorScheme scheme = Theme.of(context).colorScheme;
        final Color accent = scheme.primary;
        final Color barSurface = switch (ui) {
          UiStyle.ios => scheme.surfaceContainerLowest,
          UiStyle.harmony => scheme.surfaceContainerLow,
          UiStyle.material => scheme.surfaceContainer,
          UiStyle.current => scheme.surfaceContainerHigh,
        };
        final Color iconColor = scheme.onSurfaceVariant;
        final Color rim = scheme.outlineVariant;
        Widget miniIcon(String token, {bool selected = false}) {
          final Widget glyph = Icon(
            uiStyleTabIcon(token, ui, selected: selected),
            size: 12,
            color: selected ? scheme.onSecondaryContainer : iconColor,
          );
          if (!selected) return glyph;
          return Container(
            width: 18,
            height: 18,
            decoration: BoxDecoration(
              color: scheme.secondaryContainer,
              shape: BoxShape.circle,
            ),
            child: glyph,
          );
        }

        Widget capsule({required double height, required Widget child}) {
          return Container(
            height: height,
            padding: const EdgeInsets.symmetric(horizontal: 8),
            decoration: BoxDecoration(
              color: style == BottomNavStyle.liquid
                  ? barSurface.withAlpha(200)
                  : barSurface,
              borderRadius: BorderRadius.circular(height / 2),
              border: Border.all(color: rim, width: 1),
            ),
            child: child,
          );
        }

        Widget iconRow({bool selectedOnlyLabel = false}) {
          return Row(
            mainAxisAlignment: MainAxisAlignment.spaceEvenly,
            children: [
              for (int i = 0; i < _previewTokens.length; i++)
                if (selectedOnlyLabel && i == 0)
                  Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 5,
                      vertical: 2,
                    ),
                    decoration: BoxDecoration(
                      color: scheme.secondaryContainer,
                      borderRadius: BorderRadius.circular(9),
                    ),
                    child: Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Icon(
                          uiStyleTabIcon(_previewTokens[i], ui,
                              selected: true),
                          size: 12,
                          color: scheme.onSecondaryContainer,
                        ),
                        const SizedBox(width: 2),
                        Text(
                          '首页',
                          style: TextStyle(
                            fontSize: 8,
                            fontWeight: FontWeight.bold,
                            color: scheme.onSecondaryContainer,
                          ),
                        ),
                      ],
                    ),
                  )
                else
                  miniIcon(_previewTokens[i], selected: i == 0),
            ],
          );
        }

        final Widget bar;
        switch (style) {
          case BottomNavStyle.separate:
            // 正圆: same true-circle rule as the real bar — diameter
            // from the preview width (six circles + 3dp gaps).
            bar = LayoutBuilder(
              builder: (BuildContext context, BoxConstraints constraints) {
                final double maxW = constraints.maxWidth;
                final double diameter = maxW.isFinite
                    ? ((maxW - 5 * 3) / 6).clamp(16.0, 30.0).toDouble()
                    : 30.0;
                return Row(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    for (int i = 0; i < _previewTokens.length; i++) ...[
                      if (i > 0) const SizedBox(width: 3),
                      Container(
                        width: diameter,
                        height: diameter,
                        decoration: BoxDecoration(
                          color: i == 0
                              ? scheme.secondaryContainer
                              : barSurface,
                          shape: BoxShape.circle,
                          border: Border.all(color: rim, width: 1),
                        ),
                        child: Center(
                          child: miniIcon(_previewTokens[i],
                              selected: i == 0),
                        ),
                      ),
                    ],
                  ],
                );
              },
            );
          case BottomNavStyle.split:
            bar = Row(
              children: [
                Expanded(
                  child: capsule(
                    height: 30,
                    child: iconRow(),
                  ),
                ),
                const SizedBox(width: 4),
                Container(
                  width: 26,
                  height: 26,
                  decoration: BoxDecoration(
                    color: barSurface,
                    shape: BoxShape.circle,
                    border: Border.all(color: rim, width: 1),
                  ),
                  child: Icon(
                    uiStyleTabIcon('search', ui, selected: true),
                    size: 12,
                    color: accent,
                  ),
                ),
              ],
            );
          case BottomNavStyle.simple:
            bar = Container(
              height: 30,
              decoration: BoxDecoration(
                color: barSurface,
                border: Border.all(color: rim, width: 1),
              ),
              padding: const EdgeInsets.symmetric(horizontal: 8),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.spaceEvenly,
                children: [
                  for (int i = 0; i < _previewTokens.length; i++)
                    Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        miniIcon(_previewTokens[i], selected: i == 0),
                        if (i == 0)
                          Container(
                            margin: const EdgeInsets.only(top: 1),
                            width: 10,
                            height: 2,
                            color: accent,
                          ),
                      ],
                    ),
                ],
              ),
            );
          case BottomNavStyle.labels:
            bar = capsule(height: 30, child: iconRow(selectedOnlyLabel: true));
          case BottomNavStyle.compact:
            bar = capsule(height: 24, child: iconRow());
          case BottomNavStyle.island:
            bar = FractionallySizedBox(
                widthFactor: 0.8,
                child: capsule(height: 26, child: iconRow()));
          case BottomNavStyle.bump:
          case BottomNavStyle.notch:
          case BottomNavStyle.wave:
          case BottomNavStyle.stack:
          case BottomNavStyle.stretch:
          case BottomNavStyle.floatYield:
          case BottomNavStyle.elastic:
          case BottomNavStyle.drawer:
          case BottomNavStyle.flat:
            bar = Container(height: 30, decoration: BoxDecoration(color: barSurface, border: Border.all(color: rim, width: 1)), child: iconRow());
          case BottomNavStyle.dual:
            bar = Stack(clipBehavior: Clip.none, alignment: Alignment.center, children: [
              Row(children: [Expanded(flex: 1, child: capsule(height: 30, child: const SizedBox.shrink())), const SizedBox(width: 30), Expanded(flex: 3, child: capsule(height: 30, child: iconRow()))]),
              Positioned(left: 18, top: -10, child: Container(width: 26, height: 26, decoration: BoxDecoration(color: accent, shape: BoxShape.circle, border: Border.all(color: rim, width: 1)), child: Icon(uiStyleTabIcon(_previewTokens[0], ui, selected: true), size: 13, color: Colors.white))),
            ]);
          case BottomNavStyle.dualClassic:
            bar = Stack(
              clipBehavior: Clip.none,
              alignment: Alignment.center,
              children: [
                if (style == BottomNavStyle.stack)
                  Transform.rotate(
                    angle: -0.03,
                    child: Container(
                      height: 30,
                      margin: const EdgeInsets.symmetric(horizontal: 4),
                      decoration: BoxDecoration(
                        color: barSurface.withAlpha(160),
                        borderRadius: BorderRadius.circular(14),
                        border: Border.all(color: rim, width: 1),
                      ),
                    ),
                  ),
                capsule(height: 30, child: iconRow()),
                Positioned(
                  left: 10,
                  top: -20,
                  child: Container(
                    width: style == BottomNavStyle.wave
                        ? 34
                        : style == BottomNavStyle.stack
                            ? 30
                            : 26,
                    height: style == BottomNavStyle.wave
                        ? 22
                        : style == BottomNavStyle.stack
                            ? 30
                            : 26,
                    decoration: BoxDecoration(
                      color: style == BottomNavStyle.stack
                          ? scheme.surface
                          : accent,
                      shape: style == BottomNavStyle.stack ||
                              style == BottomNavStyle.wave
                          ? BoxShape.rectangle
                          : BoxShape.circle,
                      borderRadius: style == BottomNavStyle.stack
                          ? BorderRadius.circular(9)
                          : style == BottomNavStyle.wave
                              ? BorderRadius.circular(11)
                              : null,
                      border: Border.all(color: rim, width: 1),
                    ),
                    child: Icon(
                      uiStyleTabIcon(_previewTokens[0], ui,
                          selected: true),
                      size: 13,
                      color: style == BottomNavStyle.stack
                          ? accent
                          : Colors.white,
                    ),
                  ),
                ),
              ],
            );
          case BottomNavStyle.classic:
          case BottomNavStyle.liquid:
            bar = capsule(height: 30, child: iconRow());
        }
        return Container(
          height: 64,
          decoration: BoxDecoration(
            color: scheme.surfaceContainerLow,
            borderRadius: BorderRadius.circular(12),
          ),
          padding: const EdgeInsets.symmetric(horizontal: 8),
          child: Center(child: bar),
        );
      },
    );
  }
}

/// The current-style summary row: «preset · 浅色/深色 · n 项» +
/// 展开. Expanding lists the visible nav items and the current
/// theme (and whether that theme declares its own style).
class _SummaryRow extends StatelessWidget {
  const _SummaryRow({
    required this.style,
    required this.themeEntry,
    required this.dark,
    required this.items,
    required this.expanded,
    required this.onToggle,
  });

  final BottomNavStyle style;
  final HomeThemeEntry themeEntry;
  final bool dark;
  final List<B11NavItem> items;
  final bool expanded;
  final VoidCallback onToggle;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final String summary = items.isEmpty
        ? '${style.displayName} · ${dark ? '深色' : '浅色'}'
        : '${style.displayName} · ${dark ? '深色' : '浅色'} · ${items.length} 项';
    return GlassSurface(
      borderRadius: BorderRadius.circular(16),
      child: Material(
        color: Colors.transparent,
        borderRadius: BorderRadius.circular(16),
        child: InkWell(
          onTap: onToggle,
          borderRadius: BorderRadius.circular(16),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Row(
                  children: [
                    Icon(
                      Icons.visibility_outlined,
                      color: scheme.primary,
                      size: 22,
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Text(
                        summary,
                        style: const TextStyle(fontSize: 16),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                    Text(
                      expanded ? '收起' : '展开',
                      style: TextStyle(
                        color: scheme.primary,
                        fontSize: 14,
                      ),
                    ),
                    const SizedBox(width: 4),
                    Icon(
                      expanded
                          ? Icons.expand_less
                          : Icons.expand_more,
                      color: scheme.primary,
                      size: 20,
                    ),
                  ],
                ),
                if (expanded) ...[
                  const SizedBox(height: 12),
                  const Divider(height: 1),
                  const SizedBox(height: 8),
                  for (final B11NavItem item in items)
                    Padding(
                      padding: const EdgeInsets.symmetric(vertical: 4),
                      child: Row(
                        children: [
                          Icon(
                            uiStyleTabIcon(item.token, uiStyle.value),
                            size: 18,
                            color: scheme.onSurfaceVariant,
                          ),
                          const SizedBox(width: 12),
                          Text(
                            item.label,
                            style: const TextStyle(fontSize: 15),
                          ),
                        ],
                      ),
                    ),
                  const SizedBox(height: 8),
                  const Divider(height: 1),
                  const SizedBox(height: 8),
                  Text(
                    themeEntry.barStyle == null
                        ? '当前主题：${themeEntry.name}（未声明导航样式）'
                        : '当前主题：${themeEntry.name}（自带${themeEntry.barStyle!.displayName}）',
                    style: TextStyle(
                      color: scheme.onSurfaceVariant,
                      fontSize: 13,
                    ),
                  ),
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }
}
