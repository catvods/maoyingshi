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
  });

  final IconData icon;
  final Color iconBackground;
  final String title;
  final String value;
  final bool showChevron;
  final bool isError;
  final VoidCallback onTap;
  final VoidCallback? onLongPress;

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<UiStyle>(
      valueListenable: uiStyle,
      builder: (BuildContext context, UiStyle style, Widget? _) {
        final ColorScheme scheme = Theme.of(context).colorScheme;
        final UiStyleTokens t = style.tokens;
        final BorderRadius radius = BorderRadius.circular(t.rowRadius);
        // Row face: iOS grouped rows sit on the lightest surface
        // over the grouped background; the other styles keep the
        // historical surfaceContainerLow.
        final Color rowColor = style == UiStyle.ios
            ? scheme.surfaceContainerLowest
            : scheme.surfaceContainerLow;
        // M3 carries the icon in a secondaryContainer container
        // (the per-row color coding gives way to the scheme);
        // the other styles keep the colored badge.
        final Color badgeColor = style == UiStyle.material
            ? scheme.secondaryContainer
            : iconBackground;
        final Color badgeIconColor = style == UiStyle.material
            ? scheme.onSecondaryContainer
            : Colors.white;
        final Widget content = Container(
          constraints: BoxConstraints(minHeight: t.rowMinHeight),
          padding: EdgeInsets.symmetric(
            horizontal: t.rowPaddingH,
            vertical: t.rowPaddingV,
          ),
          child: Row(
            children: [
              Container(
                width: t.iconBadgeSize,
                height: t.iconBadgeSize,
                decoration: BoxDecoration(
                  color: badgeColor,
                  borderRadius: BorderRadius.circular(t.iconBadgeRadius),
                ),
                child: Icon(
                  icon,
                  color: badgeIconColor,
                  size: t.iconSize,
                ),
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
              Flexible(
                child: Text(
                  value,
                  style: TextStyle(
                    color: isError
                        ? Colors.red
                        : style == UiStyle.material
                            ? scheme.primary
                            : scheme.onSurfaceVariant,
                    fontSize: t.valueSize,
                    fontWeight: style == UiStyle.material
                        ? FontWeight.w500
                        : FontWeight.w400,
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
          ),
        );
        // 当前 keeps the historical glass card exactly. The three
        // platform styles paint their own solid row face — iOS
        // grouped rows are opaque, HarmonyOS cards are solid,
        // M3 rows are tonal — so the global glass tint cannot
        // wash the style difference out (the run-111 complaint:
        // with global glass on, every style looked like the same
        // pink glass card). Global glass still applies to the
        // chrome (app bars, dialogs) under every style.
        if (style == UiStyle.current) {
          return Padding(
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
          );
        }
        final Color face = switch (style) {
          UiStyle.ios => scheme.surfaceContainerLowest,
          UiStyle.harmony => scheme.surfaceContainerLowest,
          _ => scheme.surfaceContainer,
        };
        return Padding(
          padding: EdgeInsets.only(top: t.rowTopMargin),
          child: DecoratedBox(
            decoration: BoxDecoration(
              borderRadius: radius,
              boxShadow: style == UiStyle.harmony
                  ? [
                      BoxShadow(
                        color: Colors.black.withAlpha(
                          scheme.brightness == Brightness.dark ? 70 : 18,
                        ),
                        blurRadius: 16,
                        offset: const Offset(0, 4),
                      ),
                    ]
                  : const [],
            ),
            child: Material(
              color: face,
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
        final (double top, double left, TextStyle textStyle) =
            switch (style) {
          UiStyle.ios => (
              20.0,
              16.0,
              TextStyle(
                color: scheme.onSurfaceVariant,
                fontSize: 13,
              ),
            ),
          UiStyle.material => (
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
              TextStyle(
                color: scheme.onSurfaceVariant,
                fontSize: 14,
                fontWeight: FontWeight.w600,
              ),
            ),
        };
        return Padding(
          padding: EdgeInsets.only(top: top, left: left, bottom: 4),
          child: Text(title, style: textStyle),
        );
      },
    );
  }
}
