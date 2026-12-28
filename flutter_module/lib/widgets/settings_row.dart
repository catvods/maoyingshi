import 'package:material_ui/material_ui.dart';

import '../ui_glass.dart';
import '../ui_style.dart';

/// B8 B3: shared settings-row widget for the migrated settings pages.
///
/// Same shape as the C1 subtitle page's private row (Card, 16dp radius,
/// 72dp min height, 48dp icon circle, title + value text + optional
/// chevron) and the native sub-settings rows in
/// fragment_setting_tmdb/ai/ad/danmaku.xml (icon circle + title + value +
/// chevron on dialog rows only). Icons and circle colors are Dart-side
/// presentation choices approximating the native drawables; all titles
/// and values come from the host, never from here.
///
/// The 界面风格 system (ui_style.dart) re-skins the row geometry:
/// iOS grouped rows (10dp radius, 29dp rounded-square badge, 17pt
/// text), HarmonyOS round cards (20dp radius, 40dp badge), M3 list
/// rows (12dp radius, secondaryContainer icon container). Under
/// [UiStyle.current] every value below is the historical one, so
/// the default look cannot drift.
///
/// Additive-only: later batches may add optional parameters, but must
/// not change the meaning of the existing ones.
class SettingsRow extends StatelessWidget {
  const SettingsRow({
    super.key,
    required this.icon,
    required this.iconBackground,
    required this.title,
    required this.value,
    this.showChevron = true,
    this.isError = false,
    required this.onTap,
    // B8 B4: optional long-press (site-health / WebHome-extension clear
    // rows). Additive-only: existing callers are unaffected.
    this.onLongPress,
    // Boolean rows: when [switchValue] is non-null the row tail is
    // a graphic UiStyleSwitch instead of the 开/关 value text and
    // chevron (user direction 2026-12-14: 所有开关弄成图形开关
    // 而不是开关汉字). Tapping the row still toggles via [onTap];
    // flipping the switch calls [onSwitchChanged] when given
    // (rows whose tap opens a page but whose switch toggles, e.g.
    // SMB browser), otherwise [onTap].
    this.switchValue,
    this.onSwitchChanged,
  });

  final IconData icon;
  final Color iconBackground;
  final String title;
  final String value;
  final bool showChevron;
  final bool isError;
  final VoidCallback onTap;
  final VoidCallback? onLongPress;
  final bool? switchValue;
  final ValueChanged<bool>? onSwitchChanged;

  @override
  Widget build(BuildContext context) {
    // Listens to the glass config too: the standalone row's
    // soft shadow below is painted here while the global glass
    // is off and by GlassSurface itself while it is on, so the
    // row must repaint when the switch flips.
    return ListenableBuilder(
      listenable: Listenable.merge(<Listenable>[uiStyle, uiConfig]),
      builder: (BuildContext context, Widget? _) {
        final UiStyle style = uiStyle.value;
        final ColorScheme scheme = Theme.of(context).colorScheme;
        final UiStyleTokens t = style.tokens;
        final BorderRadius radius = BorderRadius.circular(t.rowRadius);
        // Row face: iOS grouped rows sit on the lightest surface
        // over the grouped background; the other styles keep the
        // historical surfaceContainerLow.
        final Color rowColor = style == UiStyle.ios
            ? scheme.surfaceContainerLowest
            : scheme.surfaceContainerLow;
        final Widget content = Container(
          constraints: BoxConstraints(minHeight: t.rowMinHeight),
          padding: EdgeInsets.symmetric(
            horizontal: t.rowPaddingH,
            vertical: t.rowPaddingV,
          ),
          child: Row(
            children: [
              UiStyleIconBadge(
                icon: icon,
                iconBackground: iconBackground,
                style: style,
              ),
              SizedBox(width: style == UiStyle.ios ? 12 : 16),
              Expanded(
                child: Text(
                  title,
                  style: TextStyle(
                    fontSize: t.titleSize,
                    fontWeight: switch (style) {
                      UiStyle.harmony => FontWeight.w600,
                      UiStyle.material => FontWeight.w500,
                      _ => FontWeight.w400,
                    },
                  ),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
              ),
              const SizedBox(width: 8),
              if (switchValue != null)
                UiStyleSwitch(
                  value: switchValue!,
                  onChanged: onSwitchChanged ?? (_) => onTap(),
                )
              else ...[
                Flexible(
                  child: Text(
                    value,
                    style: TextStyle(
                      color: isError
                          ? Colors.red
                          : scheme.onSurfaceVariant,
                      fontSize: t.valueSize,
                      fontWeight: FontWeight.w400,
                    ),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    textAlign: TextAlign.end,
                  ),
                ),
                if (showChevron) ...[
                  const SizedBox(width: 8),
                  Icon(
                    Icons.chevron_right,
                    color: scheme.onSurfaceVariant,
                    size: t.chevronSize,
                  ),
                ],
              ],
            ],
          ),
        );
        // 当前 keeps the historical glass card exactly. Platform
        // styles keep their own row face colour/geometry/icons;
        // with global glass on that face becomes glass (user:
        // 所有控件加玻璃特效), with it off GlassSurface paints
        // the exact solid face, so style identity (grouping,
        // badges, switches, layout) still reads at a glance.
        if (style == UiStyle.current) {
          return PressScale(
            pressedScale: 0.985,
            borderRadius: radius,
            child: Padding(
            padding: EdgeInsets.only(top: t.rowTopMargin),
            child: GlassSurface(
              borderRadius: radius,
              solidColor: rowColor,
              child: Material(
                color: Colors.transparent,
                borderRadius: radius,
                child: InkWell(
                  onTap: onTap,
                  onLongPress: onLongPress,
                  borderRadius: radius,
                  child: content,
                ),
              ),
            ),
            ),
          );
        }
        // Inside a SettingsGroup the container owns the face,
        // radius and dividers (iOS grouped block / HarmonyOS
        // card / M3 flat list); the row paints nothing but its
        // content and ripple.
        if (style != UiStyle.current &&
            SettingsGroupScope.of(context)) {
          return PressScale(
            pressedScale: 0.985,
            borderRadius: radius,
            child: Material(
              color: Colors.transparent,
              child: InkWell(
                onTap: onTap,
                onLongPress: onLongPress,
                child: content,
              ),
            ),
          );
        }
        final Color face = switch (style) {
          UiStyle.ios => scheme.surfaceContainerLowest,
          UiStyle.harmony => scheme.surfaceContainerLowest,
          _ => scheme.surfaceContainer,
        };
        return PressScale(
          pressedScale: 0.985,
          borderRadius: radius,
          child: Padding(
          padding: EdgeInsets.only(top: t.rowTopMargin),
          child: DecoratedBox(
            decoration: BoxDecoration(
              borderRadius: radius,
              // The shared soft glass shadow while the global
              // glass is off (GlassSurface casts the same one
              // while it is on, so never both). Material rows
              // stay flat, as Pixel Settings rows do.
              boxShadow: (style == UiStyle.ios ||
                          style == UiStyle.harmony) &&
                      !uiConfig.value.globalGlassActive
                  ? glassSoftShadow(
                      scheme.brightness == Brightness.dark)
                  : const [],
            ),
            child: GlassSurface(
              borderRadius: radius,
              solidColor: face,
              child: Material(
                color: Colors.transparent,
                borderRadius: radius,
                clipBehavior: Clip.antiAlias,
                child: InkWell(
                onTap: onTap,
                onLongPress: onLongPress,
                child: style == UiStyle.ios
                    ? Stack(
                        children: [
                          content,
                          // iOS grouped hairline, inset to the
                          // title edge; rows merge into one
                          // grouped block (0 margin, 0 radius).
                          Positioned(
                            left: t.rowPaddingH + t.iconBadgeSize + 12,
                            right: 0,
                            bottom: 0,
                            child: Container(
                              height: 0.5,
                              color: scheme.outlineVariant
                                  .withAlpha(160),
                            ),
                          ),
                        ],
                      )
                    : content,
                ),
              ),
            ),
          ),
          ),
        );
      },
    );
  }
}

/// Section label above a group of settings rows, mirroring the native
/// group-title TextViews in the fragment_setting_*.xml layouts.
/// The 界面风格 re-skins it: iOS footnote-style gray label inset to
/// the grouped card edge, M3 primary label, HarmonyOS/current the
/// historical semibold variant label.
class SettingsGroupHeader extends StatelessWidget {
  const SettingsGroupHeader({super.key, required this.title});

  final String title;

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<UiStyle>(
      valueListenable: uiStyle,
      builder: (BuildContext context, UiStyle style, Widget? _) {
        final ColorScheme scheme = Theme.of(context).colorScheme;
        final (double top, double left, double bottom, TextStyle textStyle) =
            switch (style) {
          // iOS Settings: footnote-size gray label above the
          // grouped card, inset to the card edge.
          UiStyle.ios => (
              24.0,
              16.0,
              6.0,
              TextStyle(
                color: scheme.onSurfaceVariant,
                fontSize: 13,
                letterSpacing: 0.4,
              ),
            ),
          // HarmonyOS Settings: semibold label above the card.
          UiStyle.harmony => (
              20.0,
              8.0,
              8.0,
              TextStyle(
                color: scheme.onSurface,
                fontSize: 15,
                fontWeight: FontWeight.w600,
              ),
            ),
          // Pixel Settings: primary label, aligned with the rows.
          UiStyle.material => (
              20.0,
              16.0,
              4.0,
              TextStyle(
                color: scheme.primary,
                fontSize: 14,
                fontWeight: FontWeight.w500,
              ),
            ),
          _ => (
              16.0,
              4.0,
              4.0,
              TextStyle(
                color: scheme.onSurfaceVariant,
                fontSize: 14,
                fontWeight: FontWeight.w600,
              ),
            ),
        };
        return Padding(
          padding: EdgeInsets.only(top: top, left: left, bottom: bottom),
          child: Text(title, style: textStyle),
        );
      },
    );
  }
}

/// Marks rows that live inside a [SettingsGroup] container, so
/// they paint flat (no own face/margin) and let the container
/// own radius, face and dividers.
class SettingsGroupScope extends InheritedWidget {
  const SettingsGroupScope({super.key, required super.child});

  static bool of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<SettingsGroupScope>() !=
      null;

  @override
  bool updateShouldNotify(SettingsGroupScope oldWidget) => false;
}

/// One group of settings rows, organized the way each platform's
/// own Settings app organizes its list (user direction
/// 2026-12-14: 设置项列表参考各系统设置列表样式):
/// - iOS: one white glass grouped card at the shared 24dp
///   radius floating on the soft page gradient — real
///   backdrop blur (one bounded filter per group, never per
///   row), soft diffuse shadow, fine highlight edge — with
///   hairline separators inset to the title edge. The card
///   frosts even with the global glass switch off (the style
///   owns the glass, like the iOS chrome); with the switch on
///   the user's sliders drive it, bounded.
/// - HarmonyOS Settings: one big-radius (24dp) white card with
///   soft shadow, light inset separators, airy rows.
/// - Pixel Settings (M3): no container — flat rows straight on
///   the surface, full-width hairline dividers, tall rows.
/// - 当前: rows exactly as before (individual glass cards), the
///   group is a plain column and changes nothing.
class SettingsGroup extends StatelessWidget {
  const SettingsGroup({super.key, required this.children});

  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    if (children.isEmpty) return const SizedBox.shrink();
    // Listens to the glass config too: the HarmonyOS card's
    // shadow is painted here while the global glass is off and
    // by GlassSurface while it is on, and the Material group
    // face exists only while it is on.
    return ListenableBuilder(
      listenable: Listenable.merge(<Listenable>[uiStyle, uiConfig]),
      builder: (BuildContext context, Widget? _) {
        final UiStyle style = uiStyle.value;
        if (style == UiStyle.current) {
          return Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: children,
          );
        }
        final ColorScheme scheme = Theme.of(context).colorScheme;
        final UiStyleTokens t = style.tokens;
        final double dividerIndent = switch (style) {
          UiStyle.ios => t.rowPaddingH + t.iconBadgeSize + 12,
          UiStyle.harmony => t.rowPaddingH + t.iconBadgeSize + 16,
          _ => 0,
        };
        final List<Widget> rows = <Widget>[];
        for (int i = 0; i < children.length; i++) {
          if (i > 0) {
            rows.add(
              Padding(
                padding: EdgeInsets.only(left: dividerIndent),
                child: Container(
                  height: style == UiStyle.material ? 1 : 0.5,
                  color: scheme.outlineVariant.withAlpha(
                    style == UiStyle.harmony ? 90 : 90,
                  ),
                ),
              ),
            );
          }
          rows.add(children[i]);
        }
        final Widget column = SettingsGroupScope(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: rows,
          ),
        );
        if (style == UiStyle.material) {
          if (!uiConfig.value.globalGlassActive) return column;
          return Padding(
            padding: const EdgeInsets.only(top: 4),
            child: GlassSurface(
              borderRadius: BorderRadius.zero,
              solidColor: scheme.surfaceContainerLow,
              showRim: false,
              shadow: false,
              child: column,
            ),
          );
        }
        final double radius = GlassParams.groupRadius;
        final bool dark = scheme.brightness == Brightness.dark;
        return Padding(
          padding: EdgeInsets.only(top: style == UiStyle.ios ? 2 : 4),
          child: DecoratedBox(
            decoration: BoxDecoration(
              borderRadius: BorderRadius.circular(radius),
              // HarmonyOS card shadow while the global glass is
              // off; while it is on GlassSurface casts the same
              // shared shadow, so never both. The iOS card
              // always frosts, so GlassSurface always casts
              // its shadow and this stays empty for iOS.
              boxShadow: style == UiStyle.harmony &&
                      !uiConfig.value.globalGlassActive
                  ? glassSoftShadow(dark)
                  : const [],
            ),
            child: GlassSurface(
              borderRadius: BorderRadius.circular(radius),
              // Reference texture: pure-white card in light mode
              // (the scheme's lowest container read gray over
              // the warm page), no border/rim, whisper shadow.
              showRim: false,
              // Pure white is the iOS reference texture only;
              // HarmonyOS keeps its own lowest-container card.
              solidColor: dark || style != UiStyle.ios
                  ? scheme.surfaceContainerLowest
                  : Colors.white,
              // iOS grouped glass card: frosts with the global
              // switch off (fixed GlassParams tint/sigma), and
              // really backdrop-blurs the soft page background
              // — one bounded filter per group, never per row
              // (per-row filters ghosted/stuttered, run 116).
              // The tint floor keeps scrolling neighbour text
              // from ghosting through at translucency 100%.
              frosted: style == UiStyle.ios,
              scrollBlur: style == UiStyle.ios,
              minTintAlpha:
                  style == UiStyle.ios ? GlassParams.groupTintFloor : 0,
              child: Material(
                color: Colors.transparent,
                borderRadius: BorderRadius.circular(radius),
                clipBehavior: Clip.antiAlias,
                child: column,
              ),
            ),
          ),
        );
      },
    );
  }
}

/// Wraps each run of consecutive [SettingsRow]s in a
/// [SettingsGroup], leaving headers and other widgets in place.
/// The settings pages build flat child lists (header, rows,
/// header, rows…); this turns them into each platform's grouped
/// list organization without touching row order or handlers.
/// Under 当前 the groups are plain columns, so nothing changes.
List<Widget> settingsGroupedChildren(List<Widget> children) {
  final List<Widget> out = <Widget>[];
  List<Widget> run = <Widget>[];
  void flush() {
    if (run.isEmpty) return;
    out.add(SettingsGroup(children: run));
    run = <Widget>[];
  }

  for (final Widget child in children) {
    if (child is SettingsRow) {
      run.add(child);
    } else {
      flush();
      out.add(child);
    }
  }
  flush();
  return out;
}

/// Parses a host boolean value text (setting_on/setting_off and
/// friends) into a switch state, or null when the text is not a
/// plain on/off word — callers pass the result as
/// [SettingsRow.switchValue] only for rows they know are boolean,
/// so an unrecognized text safely keeps the old text tail.
bool? settingsSwitchValue(String text) {
  switch (text.trim().toLowerCase()) {
    case '开':
    case '開':
    case '开启':
    case '開啟':
    case '已开启':
    case '已開啟':
    case '启用':
    case '啟用':
    case '已启用':
    case '已啟用':
    case '是':
    case '显示':
    case '顯示':
    case '允许':
    case '允許':
    case 'on':
    case 'enabled':
    case 'true':
      return true;
    case '关':
    case '關':
    case '关闭':
    case '關閉':
    case '已关闭':
    case '已關閉':
    case '禁用':
    case '已禁用':
    case '未启用':
    case '未啟用':
    case '未开启':
    case '未開啟':
    case '否':
    case '隐藏':
    case '隱藏':
    case '禁止':
    case 'off':
    case 'disabled':
    case 'false':
      return false;
    default:
      return null;
  }
}
