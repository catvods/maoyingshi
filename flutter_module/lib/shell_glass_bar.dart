import 'dart:async' show unawaited;
import 'dart:math' as math;
import 'dart:ui' show ImageFilter;

import 'package:flutter/foundation.dart' show ValueListenable, ValueNotifier;
import 'package:material_ui/material_ui.dart';
import 'package:vector_math/vector_math_64.dart' show Matrix4, Vector3;

import 'bottom_nav_draw.dart';
import 'bottom_nav_scene.dart';
import 'bottom_nav_style.dart';
import 'ui_glass.dart' show GuardedScope, StyleFloatingButton, uiConfig;
import 'ui_style.dart';
import 'home_theme.dart';
import 'live_theme.dart';
import 'merged_theme.dart';
import 'pigeon/b11_home_messages.g.dart';

/// Floating glass bottom bar geometry (the native 88dp glass slot):
/// a 64dp capsule, 24dp side insets, floating 16dp above the window
/// bottom (plus the system inset, added at the placement site).
const double glassBarHeight = 64;
const double glassBarFloat = 16;
const double glassBarInsetX = 24;

/// Whether the shell bottom bar is currently folded away by
/// scrolling (upstream 95fa1b42bb isNavFolded, Flutter side). The
/// home page listens so its back-to-top FAB can sit directly above
/// the fold-restore button (same column, 12dp gap) while folded and
/// return to its usual spot when the bar comes back. Only the
/// scroll-folded state counts: a modal or a non-bar route is not
/// folded, matching the fold button's own visibility rule.
final ValueNotifier<bool> shellBarFolded = ValueNotifier<bool>(false);

/// The Dart copy of the native glass bottom bar (HomeActivity +
/// GlassNavBar): a floating capsule (64dp tall, 24dp side insets, 16dp
/// float — the native 88dp glass slot), the same items in the same
/// order, the same selection pill, the same glass parameters from the
/// host snapshot. A horizontal drag on the bar slides the single
/// selection pill with the finger and switches tabs on release
/// (native DampedDragAnimation, simplified — see
/// docs/b8-glass-geometry-fix.md); 简洁通栏 drags the same way,
/// moving its sliding underline instead of a pill. Taps and the
/// live long-press are unchanged. Glass mode layers a BackdropFilter blur +
/// lens-magnification matrix over the wallpaper and scrolled content,
/// with native-aligned color-control washes, a soft-light saturation
/// lift, a top highlight and a dispersion fringe (see
/// docs/b8-home-glass-v2.md); plain mode (glass off) keeps the
/// capsule shape but renders opaque (see docs/b8-home-glass.md).
/// Icons are Material approximations of the native ic_nav_* drawables
/// (see docs/b8-b11-home.md V5).
class GlassBottomBar extends StatefulWidget {
  const GlassBottomBar({
    required this.screen,
    required this.onTap,
    required this.onLongPress,
    this.tintOverride,
    this.accentOverride,
    this.darkOverride,
    this.opacityOverride,
    this.selectedTokenOverride,
    this.edgeToEdge = false,
    this.bottomInset = 0,
    this.style = BottomNavStyle.classic,
    this.onQuickAction,
  });

  final B11HomeScreen screen;
  final ValueChanged<B11NavItem> onTap;
  final ValueChanged<B11NavItem> onLongPress;

  /// Home-theme overrides: when a 首页主题 is selected, the bar
  /// follows the theme like it does in the source apps (their
  /// themes restyle the bottom navigation too) instead of keeping
  /// the snapshot's neutral glass look.
  final Color? tintOverride;
  final Color? accentOverride;
  final bool? darkOverride;

  /// Selection override: the B11 snapshot's selectedNavToken is
  /// hard-coded to 'vod' host-side (the snapshot describes the
  /// home screen), so the shell host passes the token matching
  /// the current route instead; the bar highlights where the
  /// user actually is.
  final String? selectedTokenOverride;

  /// Theme navigation opacity (Lee metadata navigationOpacity):
  /// replaces the translucency-derived tint alpha when set.
  final double? opacityOverride;

  /// Theme navigation shape (Lee metadata floatingNavigation):
  /// false renders the bar edge-to-edge (square, flush with the
  /// screen bottom, extending over the gesture inset) instead of
  /// the floating capsule.
  final bool edgeToEdge;

  /// Extra height below the 64dp content row in edge-to-edge mode
  /// (the device's bottom gesture inset), filled with the bar's
  /// own glass/tint so the strip reads as one piece.
  final double bottomInset;

  /// The navigation style preset (bottom_nav_style.dart): the
  /// geometry/layout variant this bar renders — capsule height,
  /// icon size, label mode, selection-pill mode, glass/opaque
  /// path, separate buttons, split quick action. Classic is the
  /// existing bar, unchanged. Items, selection, glass parameters
  /// and the scroll-hide / route-hide behaviour are untouched by
  /// the style; only the bar's own look changes.
  final BottomNavStyle style;

  /// The split style's standalone quick action (search). Null for
  /// every other style; the shell host wires it to B11 openSearch,
  /// the same call the home search pill uses.
  final VoidCallback? onQuickAction;

  @override
  State<GlassBottomBar> createState() => GlassBottomBarState();
}

class GlassBottomBarState extends State<GlassBottomBar> {
  /// Pill position in tab-index units (fractional while dragging or
  /// animating). A TweenAnimationBuilder animates toward this target
  /// in ~220ms; during a drag the duration is zero so the pill
  /// follows the finger directly.
  double _pillTarget = 0;

  /// Last animated pill position, cached by the pill builder (plain
  /// field write, no setState): the drag-start position when a slide
  /// is interrupted mid-flight.
  double _pillCurrent = 0;

  bool _dragging = false;
  double _dragStartX = 0;
  double _dragStartY = 0;
  double _dragStartIndex = 0;

  /// A drag-settle the host has not confirmed yet: the index the
  /// pill was dropped on, and the deadline for the refreshed
  /// snapshot to confirm it. Until then a stale snapshot (route
  /// changes rebuild the bar before the new snapshot lands) must
  /// not heal the pill back to the old selection.
  int? _settleIndex;
  DateTime? _settleDeadline;

  @override
  void initState() {
    super.initState();
    final int selected = _selectedIndex(_visibleItems(widget.screen));
    _pillTarget = (selected >= 0 ? selected : 0).toDouble();
    _pillCurrent = _pillTarget;
    // 界面风格 skin: rebuild when the user picks a style so the
    // bar restyles instantly with the rest of the shell.
    uiStyle.addListener(_onUiStyleChanged);
  }

  void _onUiStyleChanged() {
    if (mounted) setState(() {});
  }

  @override
  void dispose() {
    uiStyle.removeListener(_onUiStyleChanged);
    super.dispose();
  }

  @override
  void didUpdateWidget(GlassBottomBar oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (_dragging) return;
    final int selected = _selectedIndex(_visibleItems(widget.screen));
    if (_settleIndex != null) {
      if (selected == _settleIndex) {
        _settleIndex = null;
        _settleDeadline = null;
      } else if (_settleDeadline != null &&
          DateTime.now().isBefore(_settleDeadline!)) {
        return;
      } else {
        _settleIndex = null;
        _settleDeadline = null;
      }
    }
    if (selected >= 0 && selected.toDouble() != _pillTarget) {
      // Plain assignment: build() runs right after didUpdateWidget,
      // and the new target animates the pill to the selected tab.
      // This also heals a drag-settle the host did not confirm: the
      // pill slides back to the selection the snapshot reports.
      _pillTarget = selected.toDouble();
    }
  }

  List<B11NavItem> _visibleItems(B11HomeScreen screen) =>
      screen.navItems.where((B11NavItem item) => item.visible).toList();

  String get _effectiveToken =>
      widget.selectedTokenOverride ?? widget.screen.selectedNavToken;

  int _selectedIndex(List<B11NavItem> items) => items.indexWhere(
        (B11NavItem item) => item.token == _effectiveToken,
      );

  /// The theme-declared bar opacity, clamped to a paintable
  /// alpha: it comes from stored/imported theme records
  /// unclamped, and an out-of-range or NaN value fed to
  /// Color.withValues is an assertion/paint error in the bar
  /// that sits over every screen.
  double _safeOpacity(double fallback) {
    final double? value = widget.opacityOverride;
    if (value == null || !value.isFinite) return fallback;
    return value.clamp(0.05, 1.0).toDouble();
  }

  // Shared bar-drag input for every 界面风格 skin and every
  // bottom-nav preset with a movable selection (sliding pill,
  // 简洁通栏 underline, 标签展开 expanded pill, 分离按钮 circle
  // highlight): the indicator follows the finger in tab-index
  // units with damped end-overshoot, and release snaps to the
  // nearest tab and switches to it.
  void _onBarDragStart(DragStartDetails details,
      {int selected = -1, double cellWidth = 0, int itemCount = 0}) {
    // No visible selection (the route's item is hidden): start
    // from the cell under the finger instead of the stale pill
    // position, so the highlight does not jump to (and falsely
    // light) whatever cell was selected before it was hidden.
    double start = _pillCurrent;
    if (selected < 0 && cellWidth > 0 && itemCount > 0) {
      start = (details.localPosition.dx / cellWidth - 0.5)
          .clamp(0.0, (itemCount - 1).toDouble())
          .toDouble();
    } else if (itemCount > 0) {
      start = start.clamp(0.0, (itemCount - 1).toDouble()).toDouble();
    }
    setState(() {
      _dragging = true;
      _dragStartX = details.globalPosition.dx;
      _dragStartIndex = start;
      _pillCurrent = start;
      _pillTarget = start;
    });
  }

  void _onBarDragUpdate(
      DragUpdateDetails details, double cellWidth, int itemCount,
      {double sign = 1}) {
    // sign flips the index direction for surfaces whose
    // visual motion runs opposite the finger.
    final double raw = _dragStartIndex +
        sign * (details.globalPosition.dx - _dragStartX) / cellWidth;
    final double maxIndex = (itemCount - 1).toDouble();
    final double damped = raw < 0
        ? raw * 0.3
        : (raw > maxIndex ? maxIndex + (raw - maxIndex) * 0.3 : raw);
    setState(() => _pillTarget = damped);
  }

  void _onBarDragEnd(List<B11NavItem> items, int selected) {
    final int target = _pillTarget.round().clamp(0, items.length - 1);
    final bool changed = target != selected;
    setState(() {
      _dragging = false;
      _pillTarget = target.toDouble();
    });
    if (changed) {
      _settleIndex = target;
      _settleDeadline =
          DateTime.now().add(const Duration(milliseconds: 1500));
      widget.onTap(items[target]);
    }
  }

  // Side-dock vertical drag: same damped index mechanics as
  // the horizontal bar drag, mapped from dy over the item
  // height. Release/cancel reuse _onBarDragEnd/_onBarDragCancel.
  void _onDockDragStart(DragStartDetails details,
      {int selected = -1,
      double itemHeight = 52,
      int itemCount = 0,
      double topPad = 0}) {
    double start = _pillCurrent;
    if (selected < 0 && itemCount > 0) {
      start = ((details.localPosition.dy - topPad) / itemHeight)
          .floor()
          .clamp(0, itemCount - 1)
          .toDouble();
    } else if (itemCount > 0) {
      start = start.clamp(0.0, (itemCount - 1).toDouble()).toDouble();
    }
    setState(() {
      _dragging = true;
      _dragStartY = details.globalPosition.dy;
      _dragStartIndex = start;
      _pillCurrent = start;
      _pillTarget = start;
    });
  }

  void _onDockDragUpdate(
      DragUpdateDetails details, double itemHeight, int itemCount) {
    final double raw = _dragStartIndex +
        (details.globalPosition.dy - _dragStartY) / itemHeight;
    final double maxIndex = (itemCount - 1).toDouble();
    final double damped = raw < 0
        ? raw * 0.3
        : (raw > maxIndex ? maxIndex + (raw - maxIndex) * 0.3 : raw);
    setState(() => _pillTarget = damped);
  }

  void _onBarDragCancel(int selected) {
    setState(() {
      _dragging = false;
      _pillTarget = (selected >= 0 ? selected : 0).toDouble();
    });
  }


  @override
  Widget build(BuildContext context) {
    final B11HomeScreen screen = widget.screen;
    final List<B11NavItem> items = _visibleItems(screen);
    if (items.isEmpty) return const SizedBox.shrink();
    final BottomNavStyleSpec spec = bottomNavStyleController.effectiveSpec;
    // The content-row height is the style's own (64dp classic,
    // 52dp compact); the 64dp glassBarHeight constant stays as the
    // classic default and the host's positioning reference.
    final double barHeight = spec.barHeight;
    final bool dark = widget.darkOverride ?? screen.darkMode;
    final Color accent = widget.accentOverride ?? Color(screen.accentColor);
    final Color surface = widget.tintOverride ??
        (dark ? const Color(0xFF1E1E20) : const Color(0xFFF4F4F6));
    // 界面风格 skin over the effective bottom-nav preset: the
    // preset keeps its geometry, label mode and manual/theme
    // priority; the style only re-skins surface, selection
    // indicator and label treatment. UiStyle.current resolves to
    // every historical value below.
    final UiStyle skin = uiStyle.value;
    final Color unselected = switch (skin) {
      // iOS tab bar: system gray for unselected items.
      UiStyle.ios => const Color(0xFF8E8E93),
      UiStyle.harmony => dark
          ? Colors.white.withAlpha(165)
          : Colors.black.withAlpha(175),
      // M3 navigation bar: onSurfaceVariant.
      UiStyle.material => dark
          ? Colors.white.withAlpha(170)
          : Colors.black.withAlpha(160),
      UiStyle.current => dark
          ? Colors.white.withAlpha(184)
          : Colors.black.withAlpha(205),
    };
    // Reference bar texture (user-supplied, exact): pale-blue glass
    // capsule, grey-blue oval selection lens, filled glyphs —
    // selected blue, unselected black — sharp labels, soft shadow.
    // Applies whenever liquid glass is on (incl. the 液态玻璃 preset
    // forcing it); every preset keeps its own geometry. Glass off
    // returns each style's solid face unchanged.
    final bool glassRef = uiConfig.value.glassEnabled || spec.forceGlass;
    final Color refBlue =
        dark ? const Color(0xFF409CFF) : const Color(0xFF0A84FF);
    final Color refUnselected = dark ? Colors.white : Colors.black;
    // Selected lens: selected-category alpha under liquid
    // glass (0.55 at translucency 100%, opaque at 0%), solid
    // with glass off.
    final Color refPill =
        (dark ? const Color(0xFF66788F) : const Color(0xFFD8DEE8))
            .withValues(
                alpha: glassRef
                    ? GlassParams.alphaAt(GlassParams.selectedFullAlpha,
                        uiConfig.value.glassTranslucency)
                    : 1);
    // 简洁通栏/贴底通栏 run edge-to-edge: their cornerRadius
    // rounds the top corners only (default 0 = square strip,
    // unchanged). A theme forcing edge-to-edge on any other
    // style keeps square corners exactly as before.
    final BorderRadius capsule = widget.edgeToEdge
        ? (widget.style == BottomNavStyle.simple ||
                widget.style == BottomNavStyle.flat
            ? BorderRadius.vertical(
                top: Radius.circular(
                    spec.param('cornerRadius', 0)))
            : BorderRadius.zero)
        : BorderRadius.circular(
            spec.param('cornerRadius', barHeight / 2));
    // 分离按钮 has no shared capsule at all: every item is its own
    // circle, so the shared pill/drag/glass body below is
    // skipped entirely. A kind "custom" definition carrying
    // separateButtons still draws from its program below.
    if (spec.separateButtons &&
        !(spec.drawProgram?.isProgram ?? false)) {
      // Edge-to-edge themes put the row flush with the window
      // bottom; keep the circles above the gesture inset like
      // every other preset's content row.
      return Padding(
        padding: EdgeInsets.only(bottom: widget.bottomInset),
        child: _buildSeparateButtons(
            items, dark, surface, accent, unselected, barHeight),
      );
    }
    // While dragging (or waiting for a drag-settle to be
    // confirmed) the highlight follows the pill, not the stale
    // snapshot selection.
    final String effToken = (_dragging || _settleIndex != null) &&
            items.isNotEmpty
        ? items[_pillTarget.round().clamp(0, items.length - 1)].token
        : _effectiveToken;
    Widget buildRowContent(int? hideIndex) => Row(
        children: items.asMap().entries.map((MapEntry<int, B11NavItem> entry) {
          final B11NavItem item = entry.value;
          final bool selected = item.token == effToken;
          // 胶片/霓虹 faces are dark in light and dark mode alike,
          // so their glyphs/labels never take the light-mode
          // near-black unselected colour.
          // Custom instruction adornment: glyph/label take
          // the paired on-colour of its opaque selected
          // fill instead of vanishing into the same colour.
          final Color? drawFg = selected &&
                  (spec.drawProgram?.isProgram ?? false)
              ? bottomNavDrawSelectedForeground(spec.drawProgram!,
                  glassRef ? refBlue : accent)
              : null;
          final Color color = drawFg ??
              (spec.shape == BottomNavShape.piano
              // White keys in light and dark alike: unselected
              // glyphs/labels are dark ink on the key face.
              ? const Color(0xFF2A2C30)
              : spec.shape == BottomNavShape.film
              ? (selected
                  ? const Color(0xFFFFB300)
                  : Colors.white.withAlpha(200))
              : spec.shape == BottomNavShape.curtain
                  // 剧场幕布 stage is dark in light mode too;
                  // the light-mode near-black unselected
                  // colour vanished on it.
                  ? (selected
                      ? const Color(0xFFFFD54F)
                      : Colors.white.withAlpha(205))
                  : spec.shape == BottomNavShape.neon
                  ? (selected
                      ? const Color(0xFF22D3EE)
                      : Colors.white.withAlpha(200))
                  : glassRef
                      ? (selected ? refBlue : refUnselected)
                      : selected
                          ? accent
                          : unselected);
          final Widget label = Text(
            item.label,
            style: TextStyle(
              fontSize: switch (skin) {
                UiStyle.ios => 10.0,
                UiStyle.material => 12.0,
                _ => 11.0,
              },
              color: color,
              height: 1.0,
              fontWeight: glassRef
                  ? (selected ? FontWeight.w600 : FontWeight.w500)
                  : selected && skin == UiStyle.harmony
                      ? FontWeight.w600
                      : selected && skin == UiStyle.material
                          ? FontWeight.w500
                          : FontWeight.normal,
            ),
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
          );
          // Tab glyph size per system: iOS tab bar symbols are
          // ~25pt, HarmonyOS dock and M3 navigation bar icons
          // 24dp; 原生 keeps the preset's own size.
          final double tabIconSize = switch (skin) {
            UiStyle.ios => spec.iconSize + 3,
            UiStyle.harmony || UiStyle.material => spec.iconSize + 2,
            UiStyle.current => spec.iconSize,
          };
          final Widget icon = Stack(
            clipBehavior: Clip.none,
            children: [
              Icon(
                  uiStyleTabIcon(item.token, skin,
                      selected: selected || glassRef,
                      currentFilled: glassRef),
                  size: tabIconSize, color: color),
              if (item.badgeCount > 0)
                Positioned(
                  right: -6,
                  top: -4,
                  child: Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 4,
                      vertical: 1,
                    ),
                    decoration: BoxDecoration(
                      // System badge red: iOS/HarmonyOS #FF3B30,
                      // M3 error tone; 原生 keeps Colors.red.
                      color: switch (skin) {
                        UiStyle.ios || UiStyle.harmony =>
                          const Color(0xFFFF3B30),
                        UiStyle.material => const Color(0xFFBA1A1A),
                        UiStyle.current => Colors.red,
                      },
                      borderRadius: BorderRadius.circular(8),
                    ),
                    child: Text(
                      item.badgeCount > 99
                          ? '99+'
                          : item.badgeCount.toString(),
                      style: const TextStyle(
                        fontSize: 9,
                        color: Colors.white,
                      ),
                    ),
                  ),
                ),
            ],
          );
          // Label visibility is the style's own: all items (classic
          // / liquid / simple / separate), selected only (标签展开),
          // or icons only (compact / split).
          final bool showLabel =
              spec.labelMode == BottomNavLabelMode.all ||
                  (spec.labelMode == BottomNavLabelMode.selectedOnly &&
                      selected);
          Widget content;
          if (spec.pillMode == BottomNavPillMode.inlineExpanded &&
              selected) {
            // 标签展开: the selected item draws its own expanded
            // pill (icon + page name); the rest stay icon-only.
            content = Container(
              padding: EdgeInsets.symmetric(
                horizontal: spec.param('expandedPadding', 10),
                vertical: 6,
              ),
              decoration: BoxDecoration(
                // iOS selected face: the shared pale accent
                // tint (reference pale blue), solid enough to
                // pair with the accent icon/label on it.
                color: refPill,
                borderRadius: BorderRadius.circular(
                    spec.param('cornerRadius', 32)),
              ),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  icon,
                  if (spec.labelMode != BottomNavLabelMode.none) ...[
                    SizedBox(
                        width: spec.param('labelGap', 2) + 2),
                    Flexible(child: label),
                  ],
                ],
              ),
            );
          } else if (showLabel &&
              spec.shape != BottomNavShape.dots) {
            // 圆点指示: unselected items are bare circles with
            // an icon only; the selected pill (adornment) is
            // the one carrying icon + label.
            content = Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                icon,
                // 拉链: the teeth track runs between icon and
                // label, so the gap widens to clear the tape
                // (icon above the teeth, name below them).
                SizedBox(
                    height: spec.shape == BottomNavShape.zipper
                        ? 15 + spec.param('labelGap', 2)
                        : spec.param('labelGap', 2)),
                label,
                // 简洁通栏 has no pill: the selection is the accent
                // icon/label plus a short accent underline. The
                // underline itself is a shared sliding overlay
                // below (same _pillTarget animation as the pill);
                // this spacer only keeps the selected cell exactly
                // as tall as before, so the icon/label do not move.
                if (widget.style == BottomNavStyle.simple && selected)
                  const SizedBox(height: 6),
              ],
            );
          } else {
            content = icon;
          }
          if (spec.shape == BottomNavShape.domino) {
            // Icon+label sit in the tile's upper field; the
            // divider + pips own the lower field instead of
            // the divider crossing the label.
            content = Transform.translate(
              offset: const Offset(0, -6),
              child: content,
            );
          }
          if (spec.shape == BottomNavShape.conveyor) {
            // Unselected icon+name ride above the belt:
            // centred in the 64dp bar the label bottom
            // (49.5) crossed the dark belt top (46), so
            // light-mode near-black text vanished into
            // the belt. -6 puts the label bottom at 43.5,
            // clear of the belt; taller belts lift more.
            final double beltH = spec.param('beltHeight', 14);
            content = Transform.translate(
              offset: Offset(
                  0, -6 - (beltH - 14).clamp(0, 8).toDouble()),
              child: content,
            );
          }
          if (spec.shape == BottomNavShape.capsuleString) {
            // Each capsule is narrower than its cell at 6-7
            // items; scale icon+label down together instead of
            // ellipsising the label over the capsule edge.
            content = Padding(
              padding: const EdgeInsets.symmetric(horizontal: 3),
              child: FittedBox(fit: BoxFit.scaleDown, child: content),
            );
          }
          if (spec.shape == BottomNavShape.crescent && items.length > 1) {
            // Items ride the bridge arc: centre raised, ends
            // settled, matching the clipped face below.
            final double t =
                (entry.key - (items.length - 1) / 2) / ((items.length - 1) / 2);
            content = Transform.translate(
              offset: Offset(0,
                    (-14 * (1 - t * t) + 6 * t * t) *
                        spec.param('arcDepth', 30) /
                        30),
              child: content,
            );
          }
          if (spec.shape == BottomNavShape.arcDock && items.length > 1) {
            // 弧形码头: icons ride the big top arc, centre
            // highest, matching the clipped face below.
            final double t =
                (entry.key - (items.length - 1) / 2) / ((items.length - 1) / 2);
            content = Transform.translate(
              offset: Offset(0,
                    (-16 * (1 - t * t) + 8 * t * t) *
                        spec.param('arcDepth', 34) /
                        34),
              child: content,
            );
          }
          if (spec.shape == BottomNavShape.waveBuoy) {
            // 波浪浮标: each icon floats on the wave line; the
            // crest under the (dragging) selection lifts its
            // icon, neighbours settle — _pillCurrent is the
            // animated position the shaped-bar builder just set.
            final double d = entry.key - _pillCurrent;
            final double crest = spec.param('waveAmplitude', 11) *
                math.exp(-(d * d) / 0.55);
            final double swell = 2.5 *
                math.sin(entry.key *
                        214 /
                        spec.param('waveLength', 214) *
                        1.7 +
                    _pillCurrent * 0.6);
            content = Transform.translate(
              offset: Offset(0, 4 - crest + swell),
              child: content,
            );
          }
          if (spec.shape == BottomNavShape.capsuleStagger) {
            // 错落胶囊串: capsules alternate high/low; the icon
            // rides its capsule's offset.
            content = Transform.translate(
              offset: Offset(
                    0,
                    entry.key.isOdd
                        ? spec.param('staggerOffset', 5)
                        : -spec.param('staggerOffset', 5)),
              child: content,
            );
          }
          if (spec.shape == BottomNavShape.cardFan &&
              items.length > 1) {
            // 卡片扇: content tilts with its card, fanning out
            // from the centre card.
            final double t =
                (entry.key - (items.length - 1) / 2) / ((items.length - 1) / 2);
            content = Transform.rotate(
              angle: t * spec.param('tiltAngle', 8) * math.pi / 180 * 0.71,
              child: content,
            );
          }
          // 贴底通栏 calendar page face: tinted page with a
          // binding strip across the top. A strip widget, not a
          // top-only Border: non-uniform borders cannot combine
          // with borderRadius (BoxDecoration assertion).
          Widget flatPage({bool shadow = false}) => Container(
                decoration: BoxDecoration(
                  color: refPill,
                  borderRadius: BorderRadius.circular(
                      spec.param('pageRadius', 10)),
                  boxShadow: shadow
                      ? [
                          BoxShadow(
                              color: Colors.black.withAlpha(45),
                              blurRadius: 8,
                              offset: const Offset(0, 3))
                        ]
                      : const [],
                ),
                child: Stack(
                  children: [
                    Padding(
                      padding: const EdgeInsets.fromLTRB(8, 6, 8, 6),
                      child: content,
                    ),
                    Positioned(
                      left: 6,
                      right: 6,
                      top: 0,
                      height: 3,
                      child: Container(color: glassRef ? refBlue : accent),
                    ),
                  ],
                ),
              );
          // No per-item pill background (except the inline-expanded
          // pill above): the shared sliding pill overlay below draws
          // the selection background, so taps and bar drags share
          // one pill. 标签展开 gives the selected cell twice the
          // flex so its pill has room to expand.
          return Expanded(
            flex: spec.pillMode == BottomNavPillMode.inlineExpanded &&
                    selected
                ? 2
                : 1,
            child: GestureDetector(
              behavior: HitTestBehavior.opaque,
              onTap: () => widget.onTap(item),
              onLongPress: () => widget.onLongPress(item),
              child: Center(
                  child: entry.key == hideIndex
                      ? Opacity(opacity: 0, child: content)
                      : widget.style == BottomNavStyle.flat &&
                              selected &&
                              _dragging
                          // Mid-drag the calendar page follows the
                          // finger as a plain face; replaying the
                          // 700ms flip at every cell crossing made
                          // the label unreadable while sliding.
                          // On release the flip branch below mounts
                          // fresh and flips once on the settled tab.
                          ? LayoutBuilder(
                              builder: (BuildContext c,
                                      BoxConstraints cons) =>
                                  Transform.translate(
                                // Follow the finger continuously
                                // between cells, not just jump at
                                // the halfway switch.
                                offset: Offset(
                                    (_pillTarget - entry.key)
                                            .clamp(-0.5, 0.5)
                                            .toDouble() *
                                        cons.maxWidth,
                                    0),
                                child: flatPage(),
                              ),
                            )
                          : widget.style == BottomNavStyle.flat && selected
                          // 日历翻页: selected cell flips around its
                          // top edge like a calendar page turning.
                          ? TweenAnimationBuilder<double>(
                              // Key carries effToken: every tab
                              // change recreates the builder, so
                              // the flip always replays (a plain
                              // token key could be reused when
                              // the row rebuilds in place).
                              key: ValueKey<String>('flat-$effToken-'
                                  '${bottomNavStyleController.effectiveDef.value.id}'),
                              tween: Tween<double>(begin: 0, end: 1),
                              duration: Duration(
                                  milliseconds: spec
                                      .param('flipDurationMs', 700)
                                      .round()),
                              curve: Curves.easeOutCubic,
                              builder: (BuildContext c, double t, Widget? ch) =>
                                  Transform(
                                alignment: Alignment.topCenter,
                                transform: Matrix4.identity()
                                  ..setEntry(3, 2, 0.0035)
                                  ..rotateX(-1.45 * (1 - t)),
                                child: Opacity(
                                    opacity: (0.25 + 0.75 * t).clamp(0.0, 1.0).toDouble(),
                                    child: ch),
                              ),
                              // Calendar page face: tinted page
                              // with binding strip on top, so the
                              // flip reads as a page turning, not
                              // just the glyph tilting.
                              child: flatPage(shadow: true),
                            )
                          : content),
            ),
          );
        }).toList(),
    );
    // Instruction fallback, kind "custom" only: a morphology
    // with no dedicated renderer draws from its draw program
    // until a release adds a dedicated kind for it. Known
    // kinds never reach here — parse normalises their draw
    // to mode "legacy" and the dedicated renderer below
    // (2027.01.01-3 drawing) draws them.
    if (spec.drawProgram != null && spec.drawProgram!.isProgram) {
      Widget drawn = _buildDrawBar(items, buildRowContent, dark,
          surface, accent, unselected, barHeight, glassRef, refBlue,
          refPill);
      if (spec.splitQuickAction) {
        drawn = Row(
          crossAxisAlignment: CrossAxisAlignment.end,
          children: [
            Expanded(child: drawn),
            const SizedBox(width: 8),
            _buildQuickAction(dark, surface, accent, barHeight),
          ],
        );
      } else if (spec.widthFactor < 1) {
        drawn = Align(
          alignment: Alignment.bottomCenter,
          child: FractionallySizedBox(
              widthFactor: spec.widthFactor, child: drawn),
        );
      }
      return drawn;
    }
    if (spec.shape != BottomNavShape.capsule &&
        spec.shape != BottomNavShape.island) {
      Widget shaped = _buildShapedBar(items, buildRowContent, dark,
          surface, accent, unselected, barHeight, glassRef, refBlue,
          refPill, skin);
      // widthFactor / splitQuickAction used to be capsule-path
      // only, so a shaped definition setting them silently did
      // nothing while its preview scaled / promised a button.
      // Honour both here exactly as the capsule path does.
      if (spec.splitQuickAction) {
        shaped = Row(
          crossAxisAlignment: CrossAxisAlignment.end,
          children: [
            Expanded(child: shaped),
            const SizedBox(width: 8),
            _buildQuickAction(dark, surface, accent, barHeight),
          ],
        );
      } else if (spec.widthFactor < 1) {
        shaped = Align(
          alignment: Alignment.bottomCenter,
          child: FractionallySizedBox(
              widthFactor: spec.widthFactor, child: shaped),
        );
      }
      return shaped;
    }
    final Widget rowContent = buildRowContent(null);
    // Sliding selection pill + bar drag (b8-glass-geometry): one pill
    // overlay shared by taps and drags, positioned in tab-index units
    // so it can follow the finger continuously and animate to the
    // selected tab. The drag recognizer lives on the bar overlay only
    // (self-contained: bar drags never reach the grid, grid drags
    // never reach the bar); the gesture arena disambiguates it from
    // the item tap/long-press recognizers — a press without movement
    // past slop still taps, a hold still long-presses, movement past
    // slop hands the gesture to the drag (native inspectDragGestures
    // semantics). The pill is clipped to the capsule so end-overshoot
    // never pokes outside the bar in the opaque path.
    final Widget barContent = LayoutBuilder(
      builder: (BuildContext context, BoxConstraints constraints) {
        if (!constraints.maxWidth.isFinite) return rowContent;
        final double cellWidth = constraints.maxWidth / items.length;
        // M3 navigation bar active indicator: a 64x32 pill behind
        // the icon only (label sits below it), not a full-cell
        // capsule. Other skins keep the preset pill geometry.
        final bool m3Indicator = skin == UiStyle.material &&
            spec.pillMode == BottomNavPillMode.sliding;
        final double pillWidth = m3Indicator
            ? 64.0.clamp(0.0, math.max(0.0, cellWidth - 8)).toDouble()
            : math.min(
                (cellWidth - 10).clamp(
                    math.min(spec.pillMinWidth, spec.pillMaxWidth),
                    math.max(spec.pillMinWidth, spec.pillMaxWidth)),
                math.max(0.0, cellWidth - 4));
        final double pillHeight = m3Indicator ? 32 : spec.pillHeight;
        final int selected = _selectedIndex(items);
        // The shared pill only exists for the sliding styles
        // (classic / liquid / compact / split); 标签展开 draws its
        // own pill per item and 分离按钮 has none. 简洁通栏 has no
        // pill either — its selection is the sliding underline
        // below, sized to each item's label so both its position
        // and its width slide with the same _pillTarget animation.
        // Every skin carries the sliding pill, iOS included:
        // its capsule follows the finger on a bar drag and
        // snaps to the nearest tab on release (iOS 26 liquid
        // glass tab bar behaviour), instead of accent color
        // alone with taps only.
        final bool showPill = spec.pillMode == BottomNavPillMode.sliding &&
            (_dragging || selected >= 0);
        // 简洁通栏 underline geometry, measured here (build time
        // only) with TextPainter: one rect per item. The per-frame
        // builder below only interpolates between the two
        // neighbouring rects, so no measuring happens mid-flight.
        final bool showUnderline =
            widget.style == BottomNavStyle.simple && selected >= 0;
        late final List<double> underlineLefts;
        late final List<double> underlineWidths;
        late final double underlineTop;
        if (showUnderline) {
          const TextStyle labelStyle = TextStyle(fontSize: 11);
          double labelH = 0;
          final List<double> widths = <double>[];
          for (final B11NavItem item in items) {
            final TextPainter painter = TextPainter(
              text: TextSpan(text: item.label, style: labelStyle),
              textDirection: TextDirection.ltr,
            )..layout();
            if (painter.height > labelH) labelH = painter.height;
            final double maxW =
                cellWidth - 16 > 16.0 ? cellWidth - 16 : 16.0;
            widths.add((painter.width + 4).clamp(16.0, maxW).toDouble());
          }
          // The selected cell's column (icon + 2dp gap + label +
          // 6dp spacer) is centred in the bar; the underline sits
          // exactly where the old per-item underline was.
          final double columnHeight = spec.iconSize + 2 + labelH + 6;
          underlineTop = (barHeight - columnHeight) / 2 +
              spec.iconSize +
              2 +
              labelH +
              3;
          underlineLefts = List<double>.generate(
              items.length,
              (int i) => (i + 0.5) * cellWidth - widths[i] / 2);
          underlineWidths = widths;
        }
        // Which styles the bar drag moves: the sliding-pill styles
        // (classic / liquid / compact / split) in every 界面风格
        // skin, 简洁通栏 (its sliding underline is the shared
        // selection indicator) and 标签展开 (the expanded pill
        // follows the finger via effToken) — the same drag input,
        // the same start/update/end/cancel below. 分离按钮 drags
        // in its own builder.
        if ((spec.pillMode == BottomNavPillMode.inlineExpanded ||
                widget.style == BottomNavStyle.flat) &&
            !_dragging &&
            selected >= 0) {
          // No pill/underline builder runs for 标签展开 / 贴底通栏
          // to cache the position; cache the selection as
          // drag-start (贴底通栏's calendar page follows effToken).
          _pillCurrent = selected.toDouble();
        }
        // 贴底通栏 drags like 简洁通栏: its selection face follows
        // effToken (the rounded _pillTarget), so the same drag
        // input slides it cell to cell and switches on release.
        // It was missing here, which left flat tap-only.
        final bool draggableSelection =
            spec.pillMode == BottomNavPillMode.sliding ||
                spec.pillMode == BottomNavPillMode.inlineExpanded ||
                widget.style == BottomNavStyle.simple ||
                widget.style == BottomNavStyle.flat;
        return GestureDetector(
          behavior: HitTestBehavior.opaque,
          onHorizontalDragStart: (DragStartDetails details) {
            if (!draggableSelection) return;
            _onBarDragStart(details,
                selected: selected,
                cellWidth: cellWidth,
                itemCount: items.length);
          },
          onHorizontalDragUpdate: (DragUpdateDetails details) {
            if (!draggableSelection) return;
            _onBarDragUpdate(details, cellWidth, items.length);
          },
          onHorizontalDragEnd: (DragEndDetails details) {
            if (!draggableSelection) return;
            _onBarDragEnd(items, selected);
          },
          onHorizontalDragCancel: () {
            if (!draggableSelection) return;
            _onBarDragCancel(selected);
          },
          child: ClipRRect(
            borderRadius: capsule,
            child: Stack(
              children: [
                if (showPill)
                  TweenAnimationBuilder<double>(
                    tween: Tween<double>(end: _pillTarget),
                    duration: _dragging
                        ? Duration.zero
                        : const Duration(milliseconds: 260),
                    // Slight overshoot on release: the capsule
                    // rebounds into its cell like liquid glass.
                    curve: Curves.easeOutBack,
                    child: IgnorePointer(
                      child: Container(
                        decoration: BoxDecoration(
                          // Reference selection lens: grey-blue oval,
                          // lit top fading to a slightly deeper foot.
                          gradient: glassRef
                              ? LinearGradient(
                                  begin: Alignment.topCenter,
                                  end: Alignment.bottomCenter,
                                  colors: <Color>[
                                    Color.lerp(refPill, Colors.white,
                                        dark ? 0.10 : 0.35)!,
                                    refPill,
                                    Color.lerp(refPill, Colors.black,
                                        dark ? 0.08 : 0.06)!,
                                  ],
                                )
                              : null,
                          // Silver-gray selection pill (the accent
                          // blue read as a watermark smudge on the
                          // glass; the selected icon/label keep the
                          // accent color) — except 液态玻璃, whose
                          // flowing lens is accent-tinted.
                          // Selected lens is grey-blue in every
                          // mode (reference), glass on or off —
                          // never a dark grey disc.
                          color: glassRef ? null : refPill,
                          borderRadius: BorderRadius.circular(
                            glassRef ||
                                    skin == UiStyle.harmony ||
                                    skin == UiStyle.ios ||
                                    skin == UiStyle.material
                                ? pillHeight / 2
                                : 16,
                          ),
                        ),
                      ),
                    ),
                    builder: (BuildContext context, double pillIndex,
                        Widget? child) {
                      // Cache only (no setState): the drag-start
                      // position when a slide is interrupted.
                      _pillCurrent = pillIndex;
                      return Positioned(
                        left:
                            (pillIndex + 0.5) * cellWidth - pillWidth / 2,
                        // M3 indicator centers on the icon, which
                        // sits above the label in the cell column.
                        top: m3Indicator &&
                                spec.labelMode ==
                                    BottomNavLabelMode.all
                            ? (barHeight -
                                        (spec.iconSize + 2 + 2 + 15)) /
                                    2 +
                                (spec.iconSize + 2) / 2 -
                                pillHeight / 2
                            : (barHeight - pillHeight) / 2,
                        width: pillWidth,
                        height: pillHeight,
                        child: child!,
                      );
                    },
                  ),
                // 简洁通栏's sliding underline: same fractional
                // _pillTarget animation as the pill (220ms
                // easeOutCubic; zero while dragging, so the
                // underline follows the finger on a bar drag),
                // interpolating both the left edge
                // and the width between the two neighbouring items
                // so the underline glides and stretches instead of
                // jumping to the newly selected tab.
                if (showUnderline)
                  TweenAnimationBuilder<double>(
                    tween: Tween<double>(end: _pillTarget),
                    duration: _dragging
                        ? Duration.zero
                        : const Duration(milliseconds: 220),
                    curve: Curves.easeOutCubic,
                    builder: (BuildContext context, double underlineIndex,
                        Widget? _) {
                      // Same cache as the pill builder, so a
                      // mid-flight style switch keeps the correct
                      // drag-start position.
                      _pillCurrent = underlineIndex;
                      final int i0 = underlineIndex
                          .floor()
                          .clamp(0, items.length - 1);
                      final int i1 =
                          (i0 + 1).clamp(0, items.length - 1);
                      final double t =
                          (underlineIndex - i0).clamp(0.0, 1.0);
                      final double left = underlineLefts[i0] +
                          (underlineLefts[i1] - underlineLefts[i0]) * t;
                      final double width = underlineWidths[i0] +
                          (underlineWidths[i1] - underlineWidths[i0]) * t;
                      return Positioned(
                        left: left,
                        top: underlineTop,
                        width: width,
                        height: spec.param('underlineThickness', 3),
                        child: IgnorePointer(
                          child: Container(
                            decoration: BoxDecoration(
                              color: accent,
                              borderRadius: BorderRadius.circular(
                                  spec.param('underlineThickness', 3) / 2),
                            ),
                          ),
                        ),
                      );
                    },
                  ),
                rowContent,
                // Drag lens: while the finger drags, a liquid
                // glass capsule rides OVER the icons — real
                // backdrop blur smears the icon/label under it
                // (the reference drag texture: content shows
                // through, distorted at the rim), a translucent
                // white face and bright rim sell the refraction,
                // and the capsule stretches mid-cell and relaxes
                // on a cell. On release it vanishes and the base
                // pill settles with a slight overshoot (rebound).
                // Geometry is the preset's own pill; only the
                // drag texture is borrowed.
                if ((showPill || showUnderline) && _dragging &&
                    (uiConfig.value.glassEnabled || spec.forceGlass))
                  TweenAnimationBuilder<double>(
                    tween: Tween<double>(end: _pillTarget),
                    duration: Duration.zero,
                    builder: (BuildContext context, double pillIndex,
                        Widget? _) {
                      final double frac =
                          pillIndex - pillIndex.floorToDouble();
                      // Lens blur follows the user's glass blur
                      // value (half strength: the lens sits over
                      // icons, full bar blur would erase them).
                      final double stretch =
                          1 + 0.10 * (frac * (1 - frac) * 4);
                      return Positioned(
                        left:
                            (pillIndex + 0.5) * cellWidth - pillWidth / 2,
                        top: m3Indicator &&
                                spec.labelMode ==
                                    BottomNavLabelMode.all
                            ? (barHeight -
                                        (spec.iconSize + 2 + 2 + 15)) /
                                    2 +
                                (spec.iconSize + 2) / 2 -
                                pillHeight / 2
                            : (barHeight - pillHeight) / 2,
                        width: pillWidth,
                        height: pillHeight,
                        child: IgnorePointer(
                          child: Transform.scale(
                            scaleX: stretch,
                            scaleY: 2 - stretch > 1.04
                                ? 1.04
                                : 2 - stretch,
                            child: DecoratedBox(
                              decoration: BoxDecoration(
                                borderRadius: BorderRadius.circular(
                                    pillHeight / 2),
                                boxShadow: <BoxShadow>[
                                  BoxShadow(
                                    color: Colors.black
                                        .withAlpha(dark ? 70 : 28),
                                    offset: const Offset(0, 4),
                                    blurRadius: 16,
                                  ),
                                ],
                              ),
                              child: ClipRRect(
                                borderRadius: BorderRadius.circular(
                                    pillHeight / 2),
                                // No backdrop filter over the
                                // icons: foreground stays sharp,
                                // lens is tint+rim only.
                                child: Container(
                                    decoration: BoxDecoration(
                                      gradient: LinearGradient(
                                        begin: Alignment.topCenter,
                                        end: Alignment.bottomCenter,
                                        colors: <Color>[
                                          Colors.white.withAlpha(
                                              dark ? 56 : 96),
                                          Colors.white.withAlpha(
                                              dark ? 18 : 36),
                                          accent.withAlpha(
                                              dark ? 40 : 30),
                                        ],
                                        stops: const <double>[
                                          0.0,
                                          0.55,
                                          1.0
                                        ],
                                      ),
                                      borderRadius:
                                          BorderRadius.circular(
                                              pillHeight / 2),
                                      border: Border.all(
                                        color: Colors.white.withAlpha(
                                            dark ? 110 : 170),
                                        width: 1,
                                      ),
                                    ),
                                ),
                              ),
                            ),
                          ),
                        ),
                      );
                    },
                  ),
              ],
            ),
          ),
        );
      },
    );
    // Glass parameters come from the live UiConfig (refreshed by
    // the personal page after every glass row change), not the
    // home snapshot, so toggling/dialing in settings repaints the
    // bar immediately. The liquid-glass switch is the master gate
    // in every interface style and every bottom-nav preset: on =
    // glass surface whose blur/distortion/translucency/dispersion
    // the user parameters drive; off = the style's solid surface
    // (iOS solid chrome, HarmonyOS soft card, M3 tonal bar,
    // 原生 opaque capsule). The 液态玻璃 preset forces glass on
    // (the preset itself is the opt-in). Style keeps geometry,
    // indicator and tint family; parameters set glass strength.
    final cfg = uiConfig.value;
    final double blur = cfg.glassBlur.toDouble();
    final bool useGlass = cfg.glassEnabled || spec.forceGlass;
    late final Widget barBody;
    if (!useGlass) {
      // Glass off: opaque capsule, unchanged (b8-home-glass D3).
      // M3 navigation bar surface: surfaceContainer tone (the
      // snapshot surface warmed toward the accent).
      final Color opaqueSurface = switch (skin) {
        UiStyle.material =>
          Color.lerp(surface, accent, dark ? 0.08 : 0.05)!,
        // HarmonyOS soft card: near-white / deep gray with a
        // whisper of accent, clearly not the frosted capsule.
        UiStyle.harmony => Color.lerp(
            dark ? const Color(0xFF23262D) : Colors.white,
            accent,
            dark ? 0.10 : 0.06,
          )!,
        // iOS solid chrome (switch off): white glass face
        // without the blur — near-white / dark gray.
        UiStyle.ios => Color.lerp(
            dark ? const Color(0xFF1C1C1E) : const Color(0xFFF7F8FA),
            accent,
            dark ? 0.06 : 0.03,
          )!,
        _ => surface,
      };
      barBody = Container(
        height: barHeight + widget.bottomInset,
        decoration: BoxDecoration(
          // The switch is the master gate: a theme's barOpacity
          // tints the glass face, it does not keep the bar
          // translucent (sharp, unblurred) with glass off.
          color: opaqueSurface,
          borderRadius: capsule,
          // iOS/HarmonyOS floating capsule depth: the shared
          // soft shadow, so the separated capsule floats over
          // the page even with the glass switch off. Edge-to-
          // edge bars sit flush and cast none; 原生/Material
          // keep their historical shadowless opaque face.
          boxShadow: (skin == UiStyle.ios ||
                      skin == UiStyle.harmony) &&
                  !widget.edgeToEdge
              ? glassSoftShadow(dark)
              : const [],
        ),
        child: Padding(
          padding: EdgeInsets.only(bottom: widget.bottomInset),
          child: barContent,
        ),
      );
    } else {
        // Liquid-glass parameters, aligned to the native formulas in
      // LiquidGlassConfig.kt (translucency t in 0..1; see
      // docs/b8-home-glass-v2.md). At the defaults (t = 0.5) the
      // brightness/contrast terms are neutral and saturation is 1.5.
      final double t = cfg.glassTranslucency;
      // Chrome category, same口径 as global glass: opaque at
      // translucency 0%, alpha 0.35 at 100% (true translucency).
      // A theme-declared barOpacity still wins over the slider
      // (_safeOpacity).
      final double tintAlpha = _safeOpacity(
          GlassParams.alphaAt(GlassParams.chromeFullAlpha, t));
      // 液态玻璃 reads more transparent than the classic frost
      // at the top of the slider, still opaque at 0%.
      final double effTintAlpha =
          spec.forceGlass ? tintAlpha * (1 - 0.25 * t) : tintAlpha;
      // User blur drives every skin directly (no iOS 18..24 clamp,
      // no 液态玻璃 floor): 0 = clear tint, up = frostier.
      final double effBlur = (blur * 0.9).clamp(0.0, 100.0);
      final double brightness = (0.5 - t).clamp(0.0, 0.5) * 0.12;
      // The gray contrast wash muddies the light frost; dark only.
      final double contrast =
          dark ? 1 - (0.5 - t).clamp(0.0, 0.5) * 0.25 : 1.0;
      final double saturation = 1.5 - (t - 0.5).clamp(0.0, 0.5);
      // Saturation lift: a second blurred backdrop composited with
      // soft-light over the first (see the Stack below). Strength
      // follows the native saturation term; zero when saturation is 1.
      // The lift is kept very low: at higher strengths the soft-light
      // copy smears the backdrop's colors into a muddy haze and the
      // glass reads dirty instead of clear.
      final double liftAlpha =
          ((saturation - 1) * 0.3).clamp(0.0, dark ? 0.06 : 0.02);
      // Lens approximation: a uniform magnification about the bar
      // center. Native refracts up to distortionDp at the rim; the
      // uniform scale keeps the sliding misalignment cue — content
      // inside the bar no longer lines up with content outside it.
      // 液态玻璃 guarantees a visible lens even when the snapshot
      // carries no distortion.
      // The lens follows the user distortion value in every skin
      // (0 = no refraction); style only sets the chrome around it.
      final double effDistortion = cfg.glassDistortion.toDouble();
      final double lensScale = (1 + (effDistortion / 600).clamp(0.0, 0.08)).toDouble();
      final bool useLens = effDistortion > 0 && lensScale > 1.001;
      barBody = Container(
        // Drop shadow outside the clip: two layers for depth — a soft
        // ambient shadow that lifts the capsule off the wallpaper and a
        // tighter contact shadow that grounds its lower edge. (Was a
        // single 12dp shadow; the bar read flat against bright
        // wallpapers.)
        decoration: BoxDecoration(
          borderRadius: capsule,
          // Light mode: no drop shadow for the historical
          // skins — even a faint one pooled into a visible
          // gray band under the capsule on light wallpapers
          // (user-reported twice). The iOS skin is the
          // exception: its separated white-glass capsule
          // floats on the shared soft diffuse shadow (very
          // faint, wide blur, pulled in so it cannot pool
          // into a band), the reference bar's depth cue.
          boxShadow: dark
              ? [
                  BoxShadow(
                    color: Colors.black.withAlpha(64),
                    blurRadius: 24,
                    offset: const Offset(0, 6),
                  ),
                  BoxShadow(
                    color: Colors.black.withAlpha(70),
                    blurRadius: 8,
                    offset: const Offset(0, 3),
                  ),
                ]
              : !widget.edgeToEdge
                  ? glassSoftShadow(false)
                  : const [],
        ),
        child: ClipRRect(
          borderRadius: capsule,
          child: LayoutBuilder(
            builder: (BuildContext context, BoxConstraints constraints) {
              ImageFilter filter =
                  ImageFilter.blur(sigmaX: effBlur, sigmaY: effBlur);
              if (useLens && constraints.maxWidth.isFinite) {
                final double cx = constraints.maxWidth / 2;
                final double cy = barHeight / 2;
                final Matrix4 lens = Matrix4.identity()
                  ..translateByVector3(Vector3(cx, cy, 0.0))
                  ..scaleByVector3(Vector3.all(lensScale))
                  ..translateByVector3(Vector3(-cx, -cy, 0.0));
                filter = ImageFilter.compose(
                  outer: filter,
                  inner: ImageFilter.matrix(
                    lens.storage,
                    filterQuality: FilterQuality.medium,
                  ),
                );
              }
              // Blur layer behind tint+content, never wrapping it:
              // icons/labels inside the filter save-layer soften at
              // fractional offsets (字体图标发虚).
              return SizedBox(
                height: barHeight + widget.bottomInset,
                child: Stack(
                  children: [
                    Positioned.fill(
                      child: BackdropFilter(
                        filter: filter,
                        child: const SizedBox.expand(),
                      ),
                    ),
                    Positioned.fill(
                        child: Container(
                          // Clean frosted tint: in light mode the
                          // surface color is blended toward white, so
                          // the bar reads as bright, clear glass rather
                          // than tinted plastic over the backdrop.
                          color: (dark
                                  ? Color.lerp(surface,
                                      const Color(0xFF2C3E55), 0.55)!
                                  : Color.lerp(
                                      surface,
                                      const Color(0xFFDCE9F7),
                                      // iOS white glass: whiter
                                      // face than the historical
                                      // frost, so the capsule
                                      // reads as the reference
                                      // white glass over colour.
                                      0.88,
                                    )!)
                              .withAlpha((effTintAlpha * 255).round()),
                        ),
                      ),
                      if (liftAlpha > 0.01)
                        Positioned.fill(
                          child: Opacity(
                            opacity: liftAlpha,
                            child: BackdropFilter(
                              filter: ImageFilter.blur(
                                sigmaX: effBlur,
                                sigmaY: effBlur,
                              ),
                              blendMode: BlendMode.softLight,
                              child: Container(color: Colors.transparent),
                            ),
                          ),
                        ),
                      if (brightness > 0.001)
                        Positioned.fill(
                          child: Container(
                            color: Colors.white
                                .withAlpha((brightness * 255).round()),
                          ),
                        ),
                      if (contrast < 0.999)
                        Positioned.fill(
                          child: Container(
                            color: const Color(0xFF808080).withAlpha(
                              ((1 - contrast) * 0.5 * 255).round(),
                            ),
                          ),
                        ),
                      Positioned.fill(child: _buildHighlight()),
                    Positioned(
                      top: 0,
                      left: 0,
                      right: 0,
                      height: barHeight,
                      child: barContent,
                    ),
                  ],
                ),
              );
            },
          ),
        ),
      );
    }
    // 分体导航: the capsule (icons only, sliding pill) plus a
    // standalone circular quick action beside it. The host's
    // positioning and hide logic wrap the whole row, unchanged.
    // Only the 分体 preset takes this separated form: interface
    // styles borrow the reference glass texture (white face,
    // pale selected tint, soft shadow, bright rim) but never
    // reshape the bar — every preset keeps its own geometry
    // under every skin.
    if (!spec.splitQuickAction) {
      if (spec.widthFactor < 1) {
        return Align(
          alignment: Alignment.bottomCenter,
          child: FractionallySizedBox(
              widthFactor: spec.widthFactor, child: barBody),
        );
      }
      return barBody;
    }
    return Row(
      children: [
        Expanded(child: barBody),
        const SizedBox(width: 8),
        _buildQuickAction(dark, surface, accent, barHeight),
      ],
    );
  }


  /// Generic draw-program bar — the kind "custom"
  /// instruction fallback only (known kinds use the
  /// dedicated renderer): under-layer steps, over-layer
  /// adornments, then the shared icon row on top, all
  /// following the fractional drag position. Glass blur is
  /// clipped to the program's clip steps when it declares
  /// them.
  Widget _buildDrawBar(
    List<B11NavItem> items,
    Widget Function(int?) buildRowContent,
    bool dark,
    Color surface,
    Color accent,
    Color unselected,
    double barHeight,
    bool glassRef,
    Color refBlue,
    Color refPill,
  ) {
    final BottomNavStyleSpec spec = bottomNavStyleController.effectiveSpec;
    final BottomNavDrawProgram program = spec.drawProgram!;
    final cfg = uiConfig.value;
    final bool useGlass = cfg.glassEnabled || spec.forceGlass;
    final int selected = _selectedIndex(items);
    final double lift = spec.shape == BottomNavShape.dualClassic ? 0 : 24;
    final double totalH = lift + barHeight + widget.bottomInset;
    final double faceAlpha = _safeOpacity(
        GlassParams.alphaAt(GlassParams.chromeFullAlpha,
            cfg.glassTranslucency));
    final Color face = useGlass
        ? (dark
                ? Color.lerp(surface, const Color(0xFF2C3E55), 0.55)!
                : Color.lerp(surface, const Color(0xFFDCE9F7), 0.88)!)
            .withValues(alpha: faceAlpha)
        : (dark ? surface : Color.lerp(surface, Colors.white, 0.6)!);
    final BottomNavDrawColors colors = BottomNavDrawColors(
      surface: surface,
      face: face,
      accent: accent,
      selected: glassRef ? refBlue : accent,
      unselected: unselected,
      rim: dark
          ? Colors.white.withAlpha(36)
          : Colors.black.withAlpha(22),
      glassPill: refPill,
      dark: dark,
    );
    return LayoutBuilder(
      builder: (BuildContext context, BoxConstraints constraints) {
        final double w = constraints.maxWidth;
        if (!w.isFinite) return buildRowContent(null);
        final double cellWidth = w / items.length;
        return GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTapUp: (TapUpDetails d) {
            if (d.localPosition.dy >= lift) return;
            final int i = (d.localPosition.dx / cellWidth)
                .floor()
                .clamp(0, items.length - 1);
            widget.onTap(items[i]);
          },
          onLongPressStart: (LongPressStartDetails d) {
            if (d.localPosition.dy >= lift) return;
            final int i = (d.localPosition.dx / cellWidth)
                .floor()
                .clamp(0, items.length - 1);
            widget.onLongPress(items[i]);
          },
          onHorizontalDragStart: (DragStartDetails d) =>
              _onBarDragStart(d,
                  selected: selected,
                  cellWidth: cellWidth,
                  itemCount: items.length),
          onHorizontalDragUpdate: (DragUpdateDetails d) =>
              _onBarDragUpdate(d, cellWidth, items.length),
          onHorizontalDragEnd: (_) => _onBarDragEnd(items, selected),
          onHorizontalDragCancel: () => _onBarDragCancel(selected),
          child: TweenAnimationBuilder<double>(
            tween: Tween<double>(end: _pillTarget),
            duration: _dragging
                ? Duration.zero
                : const Duration(milliseconds: 300),
            curve: Curves.easeOutBack,
            builder: (BuildContext context, double pos, Widget? _) {
              _pillCurrent = pos;
              final double clampedPos =
                  pos.clamp(0.0, (items.length - 1).toDouble()).toDouble();
              BottomNavDrawPainter painterFor(String layer) =>
                  BottomNavDrawPainter(
                    program: program,
                    layer: layer,
                    params: spec.params,
                    colors: colors,
                    selectedPos: clampedPos,
                    itemCount: items.length,
                    lift: lift,
                    barHeight: barHeight + widget.bottomInset,
                  );
              return SizedBox(
                height: totalH,
                child: Stack(
                  clipBehavior: Clip.none,
                  children: [
                    if (useGlass)
                      Positioned.fill(
                        child: ClipPath(
                          clipper:
                              BottomNavDrawClipper(painterFor('under')),
                          child: BackdropFilter(
                            filter: ImageFilter.blur(
                              sigmaX: (cfg.glassBlur * 0.9)
                                  .clamp(0.0, 100.0)
                                  .toDouble(),
                              sigmaY: (cfg.glassBlur * 0.9)
                                  .clamp(0.0, 100.0)
                                  .toDouble(),
                            ),
                            child: const SizedBox.expand(),
                          ),
                        ),
                      ),
                    Positioned.fill(
                      child: BottomNavDrawLayer(
                        program: program,
                        layer: 'under',
                        params: spec.params,
                        colors: colors,
                        selectedPos: clampedPos,
                        itemCount: items.length,
                        lift: lift,
                        barHeight: barHeight + widget.bottomInset,
                      ),
                    ),
                    // Adornment layer above the silhouette but
                    // BELOW the icon+label row: an opaque
                    // selected disc/pill must never bury its
                    // glyph/name.
                    Positioned.fill(
                      child: BottomNavDrawLayer(
                        program: program,
                        layer: 'over',
                        params: spec.params,
                        colors: colors,
                        selectedPos: clampedPos,
                        itemCount: items.length,
                        lift: lift,
                        barHeight: barHeight + widget.bottomInset,
                      ),
                    ),
                    Positioned(
                      left: 0,
                      right: 0,
                      top: lift,
                      height: barHeight,
                      child: buildRowContent(null),
                    ),
                  ],
                ),
              );
            },
          ),
        );
      },
    );
  }

  /// Shaped presets （选中凸起/凹口/波浪浮岛/层叠卡片）: own outline,
  /// selected adornment follows the same drag position as the pill
  /// in other presets; tap/long-press/drag all preserved.
  Widget _buildShapedBar(
    List<B11NavItem> items,
    Widget Function(int?) buildRowContent,
    bool dark,
    Color surface,
    Color accent,
    Color unselected,
    double barHeight,
    bool glassRef,
    Color refBlue,
    Color refPill,
    UiStyle skin,
  ) {
    final BottomNavStyleSpec spec = bottomNavStyleController.effectiveSpec;
    final cfg = uiConfig.value;
    final bool useGlass = cfg.glassEnabled || spec.forceGlass;
    final int selected = _selectedIndex(items);
    // 分岛圆钮's disc lives inside the bar face (user
    // 2026-12-29), so it needs no protrusion lift at all; the
    // other shaped presets reserve 24dp above the bar.
    final double lift = spec.shape == BottomNavShape.dualClassic ? 0 : 24;
    final double totalH = lift + barHeight + widget.bottomInset;
    final double t = cfg.glassTranslucency;
    final double faceAlpha =
        _safeOpacity(GlassParams.alphaAt(GlassParams.chromeFullAlpha, t));
    final Color face = spec.shape == BottomNavShape.film
        ? const Color(0xFF111111)
            .withValues(alpha: useGlass ? faceAlpha : 1)
        : spec.shape == BottomNavShape.neon
            ? const Color(0xFF0B1020)
                .withValues(alpha: useGlass ? faceAlpha : 1)
            : useGlass
                ? (dark
                        ? Color.lerp(surface, const Color(0xFF2C3E55), 0.55)!
                        : Color.lerp(surface, const Color(0xFFDCE9F7), 0.88)!)
                    .withValues(alpha: faceAlpha)
                : (dark ? surface : Color.lerp(surface, Colors.white, 0.6)!);
    final Color sel = glassRef ? refBlue : accent;
    // 侧边竖坞 overflows far above the 88dp slot.
    // A Stack with Clip.none would paint the overflow, but
    // hit testing is gated by the container's own bounds, so
    // the overflowed items could never be tapped. Their
    // container therefore grows to the dock height (anchored
    // bottom-right by the host's Positioned) and its detector
    // defers to the dock shape, so the empty area beside it
    // still passes touches through to the page.
    if (spec.shape == BottomNavShape.sideDock) {
      return _buildSideDock(items, dark, face, sel, refPill,
          unselected, glassRef, skin, useGlass,
          (cfg.glassBlur * 0.9).clamp(0.0, 100.0).toDouble());
    }
    return LayoutBuilder(
      builder: (BuildContext context, BoxConstraints constraints) {
        final double w = constraints.maxWidth;
        if (!w.isFinite) return buildRowContent(null);
        final double cellWidth = w / items.length;
        return GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTapUp: (TapUpDetails d) {
            // Protruding adornments (bump/notch/wave/dual) sit
            // above the row cells and are IgnorePointer, so a tap
            // on the raised disc never reached a cell. Resolve the
            // cell from x here; row taps also land here once.
            // 双层抽屉 upper layer shows the selected item:
            // tapping it re-taps the selection, never the cell
            // under the finger's x.
            if (spec.shape == BottomNavShape.doubleDrawer &&
                d.localPosition.dy < lift + 26) {
              if (selected >= 0) widget.onTap(items[selected]);
              return;
            }
            if (d.localPosition.dy >= lift) return;
            final int i = (d.localPosition.dx / cellWidth)
                .floor()
                .clamp(0, items.length - 1);
            widget.onTap(items[i]);
          },
          onLongPressStart: (LongPressStartDetails d) {
            if (d.localPosition.dy >= lift) return;
            final int i = (d.localPosition.dx / cellWidth)
                .floor()
                .clamp(0, items.length - 1);
            widget.onLongPress(items[i]);
          },
          onHorizontalDragStart: (DragStartDetails d) => _onBarDragStart(d,
              selected: selected, cellWidth: cellWidth, itemCount: items.length),
          onHorizontalDragUpdate: (DragUpdateDetails d) =>
              _onBarDragUpdate(d, cellWidth, items.length),
          onHorizontalDragEnd: (_) => _onBarDragEnd(items, selected),
          onHorizontalDragCancel: () => _onBarDragCancel(selected),
          child: TweenAnimationBuilder<double>(
            tween: Tween<double>(end: _pillTarget),
            duration: _dragging
                ? Duration.zero
                : const Duration(milliseconds: 300),
            curve: Curves.easeOutBack,
            builder: (BuildContext context, double pos, Widget? _) {
              _pillCurrent = pos;
              final double clampedPos = pos.clamp(0.0, (items.length - 1).toDouble()).toDouble();
              final double cx = (clampedPos + 0.5) * cellWidth;
              final int near = clampedPos.round().clamp(0, items.length - 1);
              final B11NavItem item = items[near];
              final bool showAdornment =
                  selected >= 0 || _dragging || _settleIndex != null;
              // Hidden selection: neutral outline. The break /
              // dip / crest must not linger on the stale cell
              // as a false highlight with no adornment on it.
              final _NavShapeClipper clipper = _NavShapeClipper(
                  spec.shape, cx, lift, barHeight + widget.bottomInset,
                  cellWidth: cellWidth,
                  active: showAdornment,
                  squareBottom: widget.edgeToEdge,
                  params: spec.params);
              // 独立胶囊串 / 圆点指示 have no shared bar face:
              // each cell draws its own capsule/circle behind
              // the row (the clipper path is empty, so no
              // shared shadow either) and the selected
              // adornment slides over them.
              final bool noFace =
                  spec.shape == BottomNavShape.capsuleString ||
                      spec.shape == BottomNavShape.dots ||
                      spec.shape == BottomNavShape.domino ||
                      spec.shape == BottomNavShape.magnetTrack ||
                      spec.shape == BottomNavShape.cardFan ||
                      spec.shape == BottomNavShape.waveBuoy ||
                      spec.shape == BottomNavShape.minimalTicks ||
                      spec.shape == BottomNavShape.capsuleStagger;
              final Color cellRim = dark
                  ? Colors.white.withAlpha(36)
                  : Colors.black.withAlpha(22);
              Widget cellFace(double cellLeft, double cellTop,
                  double cellW, double cellH, double radius) {
                final Widget fill = useGlass
                    ? BackdropFilter(
                        filter: ImageFilter.blur(
                            sigmaX: (cfg.glassBlur * 0.9)
                                .clamp(0.0, 100.0)
                                .toDouble(),
                            sigmaY: (cfg.glassBlur * 0.9)
                                .clamp(0.0, 100.0)
                                .toDouble()),
                        child: Container(color: face),
                      )
                    : Container(color: face);
                return Positioned(
                  left: cellLeft,
                  top: cellTop,
                  width: cellW,
                  height: cellH,
                  child: Container(
                    decoration: BoxDecoration(
                      borderRadius: BorderRadius.circular(radius),
                      boxShadow: [
                        BoxShadow(
                            color: Colors.black
                                .withAlpha(dark ? 110 : 55),
                            blurRadius: 10,
                            offset: const Offset(0, 4)),
                      ],
                    ),
                    child: ClipRRect(
                      borderRadius: BorderRadius.circular(radius),
                      child: Stack(children: [
                        Positioned.fill(child: fill),
                        Positioned.fill(
                          child: DecoratedBox(
                            decoration: BoxDecoration(
                              borderRadius:
                                  BorderRadius.circular(radius),
                              border:
                                  Border.all(color: cellRim, width: 1),
                            ),
                          ),
                        ),
                      ]),
                    ),
                  ),
                );
              }

              final Widget barStack = Stack(
                  clipBehavior: Clip.none,
                  children: [
                    if (!noFace)
                      Positioned.fill(
                        child: useGlass
                            ? BackdropFilter(
                                filter: ImageFilter.blur(
                                    sigmaX: (cfg.glassBlur * 0.9)
                                        .clamp(0.0, 100.0)
                                        .toDouble(),
                                    sigmaY: (cfg.glassBlur * 0.9)
                                        .clamp(0.0, 100.0)
                                        .toDouble()),
                                // 剧场幕布 paints its own stage
                                // over this layer: blur only,
                                // no pale fill under the dark
                                // stage (异色叠加会洗掉舞台色）.
                                child: Container(
                                    color: spec.shape ==
                                            BottomNavShape.curtain
                                        ? Colors.transparent
                                        : face),
                              )
                            : Container(
                                color: spec.shape ==
                                        BottomNavShape.curtain
                                    ? Colors.transparent
                                    : face),
                      ),
                    if (spec.shape == BottomNavShape.capsuleString)
                      for (int i = 0; i < items.length; i++)
                        // capsuleWidth maps through the gap
                        // so it takes effect across its whole
                        // range: at the default 76 the width
                        // is cell-gap as before, wider narrows
                        // the gap, narrower widens it — never
                        // past the neighbour capsule.
                        cellFace(
                            (i + 0.5) * cellWidth -
                                (cellWidth -
                                        spec.param(
                                                'capsuleGap', 12) *
                                            76 /
                                            spec.param(
                                                'capsuleWidth', 76))
                                    .clamp(24.0, cellWidth - 4)
                                    .toDouble() /
                                    2,
                            lift +
                                7 +
                                (50 -
                                        spec.param(
                                            'capsuleHeight', 50)) /
                                    2,
                            (cellWidth -
                                    spec.param('capsuleGap', 12) *
                                        76 /
                                        spec.param(
                                            'capsuleWidth', 76))
                                .clamp(24.0, cellWidth - 4)
                                .toDouble(),
                            spec.param('capsuleHeight', 50),
                            spec.param('cornerRadius', 25)),
                    if (spec.shape == BottomNavShape.dots) ...[
                      for (int i = 0; i < items.length; i++)
                        cellFace(
                            (i + 0.5) * cellWidth -
                                math.min(spec.param('knobDiameter', 46),
                                        cellWidth - 10) /
                                    2,
                            lift + 2,
                            math.min(spec.param('knobDiameter', 46),
                                cellWidth - 10),
                            math.min(spec.param('knobDiameter', 46),
                                cellWidth - 10),
                            spec.param('cornerRadius', 23)),
                      // Dot indicators: brightness/size follow
                      // the continuous drag position, so the
                      // dot lights up as the pill arrives.
                      for (int i = 0; i < items.length; i++)
                        Positioned(
                          left: (i + 0.5) * cellWidth -
                              (spec.param('dotSize', 6) / 2 +
                                  (1 - (pos - i).abs())
                                          .clamp(0.0, 1.0)
                                          .toDouble()),
                          top: lift +
                              57 -
                              (spec.param('dotSize', 6) - 6) / 2 -
                              (1 - (pos - i).abs())
                                  .clamp(0.0, 1.0)
                                  .toDouble(),
                          width: spec.param('dotSize', 6) +
                              2 *
                                  (1 - (pos - i).abs())
                                      .clamp(0.0, 1.0)
                                      .toDouble(),
                          height: spec.param('dotSize', 6) +
                              2 *
                                  (1 - (pos - i).abs())
                                      .clamp(0.0, 1.0)
                                      .toDouble(),
                          child: Container(
                            decoration: BoxDecoration(
                              shape: BoxShape.circle,
                              color: showAdornment
                                  ? Color.lerp(
                                      (dark
                                              ? Colors.white
                                              : Colors.black)
                                          .withAlpha(70),
                                      sel,
                                      (1 - (pos - i).abs())
                                          .clamp(0.0, 1.0)
                                          .toDouble())!
                                  : (dark ? Colors.white : Colors.black)
                                      .withAlpha(70),
                            ),
                          ),
                        ),
                    ],
                    // 凹槽滑轨: the groove track the knob slides
                    // in, with a tick at every cell centre.
                    if (spec.shape == BottomNavShape.groove) ...[
                      Positioned(
                        left: 14,
                        right: 14,
                        top: lift +
                            38 -
                            spec.param('grooveHeight', 14) / 2,
                        height: spec.param('grooveHeight', 14),
                        child: Container(
                          decoration: BoxDecoration(
                            color: (dark ? Colors.white : Colors.black)
                                .withAlpha(dark ? 34 : 20),
                            borderRadius: BorderRadius.circular(
                                spec.param('grooveHeight', 14) / 2),
                            border: Border.all(
                                color: (dark
                                        ? Colors.white
                                        : Colors.black)
                                    .withAlpha(dark ? 28 : 16),
                                width: 1),
                          ),
                        ),
                      ),
                      for (int i = 0; i < items.length; i++)
                        Positioned(
                          left: (i + 0.5) * cellWidth - 2,
                          top: lift + 36,
                          width: 4,
                          height: 4,
                          child: Container(
                            decoration: BoxDecoration(
                              shape: BoxShape.circle,
                              color: (dark
                                      ? Colors.white
                                      : Colors.black)
                                  .withAlpha(90),
                            ),
                          ),
                        ),
                    ],
                    // 折纸底栏: shaded fold triangles + creases
                    // at both ends, under the row so first/last
                    // glyphs and labels stay on top.
                    if (spec.shape == BottomNavShape.origami)
                      Positioned.fill(
                        child: CustomPaint(
                          painter: _OrigamiFoldPainter(lift, barHeight,
                              dark, spec.param('foldInset', 16)),
                        ),
                      ),
                    // 胶片齿孔 are the strip's own identity, not
                    // the selection adornment: they stay on the
                    // face even when the current route's item is
                    // hidden (showAdornment false), instead of
                    // vanishing with the frame and leaving a
                    // plain black strip.
                    if (spec.shape == BottomNavShape.film)
                      for (final double holeTop in <double>[
                        lift + 4,
                        lift + barHeight - 9,
                      ])
                        Positioned(
                          left: 8,
                          right: 8,
                          top: holeTop,
                          child: Row(
                            mainAxisAlignment:
                                MainAxisAlignment.spaceBetween,
                            children: [
                              // Dense pitch + wide holes must
                              // not overflow the row: count by
                              // the wider of pitch and
                              // hole+gap, hole clamped inside
                              // its pitch.
                              for (int i = 0;
                                  i <
                                      math.max(
                                          6,
                                          (w /
                                                  math.max(
                                                      spec.param(
                                                          'holePitch',
                                                          20),
                                                      spec.param(
                                                              'holeWidth',
                                                              8) +
                                                          3))
                                              .floor());
                                  i++)
                                Container(
                                  width: math.min(
                                      spec.param('holeWidth', 8),
                                      math.max(
                                          2.0,
                                          spec.param(
                                                  'holePitch', 20) -
                                              2)),
                                  height:
                                      spec.param('holeHeight', 5),
                                  decoration: BoxDecoration(
                                    color: Colors.white.withAlpha(215),
                                    borderRadius: BorderRadius.circular(2),
                                  ),
                                ),
                            ],
                          ),
                        ),
                    // 拉链: tape + teeth, open behind the
                    // slider (left of cx), closed ahead of it.
                    if (spec.shape == BottomNavShape.zipper)
                      Positioned.fill(
                        child: CustomPaint(
                          painter: _ZipperPainter(
                              cx,
                              lift,
                              dark,
                              showAdornment,
                              t,
                              spec.param('toothPitch', 10),
                              spec.param('toothHeight', 7.6),
                              math.min(
                                      spec.param('sliderWidth', 50) *
                                          1.76,
                                      cellWidth + 34) /
                                  2),
                        ),
                      ),
                    // 多米诺: one ivory tile per cell with a
                    // divider and corner pips; gaps guaranteed
                    // by tile width <= cell - 14.
                    if (spec.shape == BottomNavShape.domino)
                      for (int i = 0; i < items.length; i++)
                        Positioned(
                          left: (i + 0.5) * cellWidth -
                              math.min(cellWidth - 14,
                                      spec.param('tileWidth', 46)) /
                                  2,
                          top: lift +
                              5 +
                              (54 - spec.param('tileHeight', 54)) / 2,
                          width: math.min(cellWidth - 14,
                              spec.param('tileWidth', 46)),
                          height: spec.param('tileHeight', 54),
                          child: Container(
                            decoration: BoxDecoration(
                              color: (dark
                                      ? const Color(0xFF23262D)
                                      : const Color(0xFFFFFBF0))
                                  .withValues(
                                      alpha: useGlass ? faceAlpha : 1),
                              borderRadius: BorderRadius.circular(
                                  spec.param('cornerRadius', 8)),
                              border: Border.all(
                                  color: cellRim, width: 1),
                              boxShadow: [
                                BoxShadow(
                                    color: Colors.black
                                        .withAlpha(dark ? 110 : 45),
                                    blurRadius: 8,
                                    offset: const Offset(0, 3)),
                              ],
                            ),
                            child: Stack(children: [
                              // Backdrop blur under the tile
                              // tint while liquid glass is on:
                              // the tile follows the glass
                              // switch + translucency slider
                              // like the shared bar face.
                              if (useGlass)
                                Positioned.fill(
                                  child: ClipRRect(
                                    borderRadius:
                                        BorderRadius.circular(spec
                                            .param('cornerRadius', 8)),
                                    child: BackdropFilter(
                                      filter: ImageFilter.blur(
                                          sigmaX: (cfg.glassBlur * 0.9)
                                              .clamp(0.0, 100.0)
                                              .toDouble(),
                                          sigmaY: (cfg.glassBlur * 0.9)
                                              .clamp(0.0, 100.0)
                                              .toDouble()),
                                      child: const SizedBox.expand(),
                                    ),
                                  ),
                                ),
                              Positioned(
                                left: 6,
                                right: 6,
                                top: 42,
                                height: 1,
                                child: Container(
                                    color: (dark
                                            ? Colors.white
                                            : Colors.black)
                                        .withAlpha(60)),
                              ),
                              for (int p = 0; p < (i % 2) + 1; p++)
                                Positioned(
                                  right: 5.0 + p * 7,
                                  top: 46,
                                  width: 4,
                                  height: 4,
                                  child: Container(
                                    decoration: BoxDecoration(
                                      shape: BoxShape.circle,
                                      color: (dark
                                              ? Colors.white
                                              : Colors.black)
                                          .withAlpha(120),
                                    ),
                                  ),
                                ),
                              for (int p = 0; p < (i % 3) + 1; p++)
                                Positioned(
                                  left: 5.0 + p * 7,
                                  top: 4,
                                  width: 4,
                                  height: 4,
                                  child: Container(
                                    decoration: BoxDecoration(
                                      shape: BoxShape.circle,
                                      color: (dark
                                              ? Colors.white
                                              : Colors.black)
                                          .withAlpha(120),
                                    ),
                                  ),
                                ),
                            ]),
                          ),
                        ),
                    // 剧场幕布: red side curtains + gold
                    // valance over a dark stage.
                    if (spec.shape == BottomNavShape.curtain)
                      Positioned.fill(
                        child: CustomPaint(
                          painter: _CurtainPainter(
                              lift,
                              barHeight + widget.bottomInset,
                              dark,
                              // curtainWidth may go below the
                              // 18dp floor (range 14-44): a
                              // clamp whose lower bound exceeds
                              // its upper bound throws.
                              (cellWidth * 0.5)
                                  .clamp(
                                      math.min(
                                          18.0,
                                          spec.param(
                                              'curtainWidth', 30)),
                                      spec.param(
                                          'curtainWidth', 30))
                                  .toDouble(),
                              // Stage/curtains follow the
                              // liquid-glass switch +
                              // translucency slider instead of
                              // painting opaque over the glass
                              // face; glass off stays opaque.
                              useGlass ? faceAlpha : 1,
                              useGlass ? t : 0),
                        ),
                      ),
                    // 折扇: ribs radiating from the bottom
                    // pivot, selected sector lit.
                    if (spec.shape == BottomNavShape.fan)
                      Positioned.fill(
                        child: CustomPaint(
                          painter: _FanPainter(
                              cx,
                              lift,
                              barHeight,
                              dark,
                              sel,
                              showAdornment,
                              useGlass ? t : 0,
                              spec.param('ribCount', 13).round()),
                        ),
                      ),
                    // 磁吸轨道: the thin track the slider knob
                    // rides, with a tick at every cell centre.
                    if (spec.shape == BottomNavShape.magnetTrack) ...[
                      Positioned(
                        left: 14,
                        right: 14,
                        top: lift +
                            24.5 -
                            spec.param('trackThickness', 3) / 2,
                        height: spec.param('trackThickness', 3),
                        child: Container(
                          decoration: BoxDecoration(
                            color: (dark ? Colors.white : Colors.black)
                                .withAlpha(dark ? 70 : 45),
                            borderRadius: BorderRadius.circular(2),
                          ),
                        ),
                      ),
                      for (int i = 0; i < items.length; i++)
                        Positioned(
                          left: (i + 0.5) * cellWidth - 2,
                          top: lift + 22,
                          width: 4,
                          height: 5,
                          child: Container(
                            decoration: BoxDecoration(
                              shape: BoxShape.circle,
                              color: (dark
                                      ? Colors.white
                                      : Colors.black)
                                  .withAlpha(110),
                            ),
                          ),
                        ),
                    ],
                    // 卡片扇: one small card per cell, fanned by
                    // rotation from the centre; the selected
                    // card is the adornment (drawn out, raised).
                    if (spec.shape == BottomNavShape.cardFan)
                      for (int i = 0; i < items.length; i++)
                        if (!showAdornment || i != near)
                          Positioned(
                            left: (i + 0.5) * cellWidth -
                                math.min(cellWidth - 12,
                                        spec.param('cardWidth', 52)) /
                                    2,
                            top: lift +
                                9 +
                                (54 -
                                        spec.param(
                                            'cardHeight', 54)) /
                                    2,
                            width: math.min(cellWidth - 12,
                                spec.param('cardWidth', 52)),
                            height: spec.param('cardHeight', 54),
                            child: Transform.rotate(
                              angle: items.length > 1
                                  ? ((i - (items.length - 1) / 2) /
                                          ((items.length - 1) / 2)) *
                                      spec.param('tiltAngle', 8) *
                                      math.pi /
                                      180 *
                                      1.15
                                  : 0,
                              child: Container(
                                decoration: BoxDecoration(
                                  color: face,
                                  borderRadius: BorderRadius.circular(
                                      spec.param('cornerRadius', 10)),
                                  border: Border.all(
                                      color: cellRim, width: 1),
                                  boxShadow: [
                                    BoxShadow(
                                        color: Colors.black.withAlpha(
                                            dark ? 110 : 50),
                                        blurRadius: 8,
                                        offset: const Offset(0, 3)),
                                  ],
                                ),
                              ),
                            ),
                          ),
                    // 波浪浮标: the wave line the icons float
                    // on, crest centred on the selection.
                    if (spec.shape == BottomNavShape.waveBuoy)
                      Positioned.fill(
                        child: CustomPaint(
                          painter: _WaveBuoyPainter(
                              cx,
                              lift,
                              sel,
                              dark,
                              showAdornment,
                              spec.param('waveAmplitude', 11),
                              spec.param('waveLength', 214)),
                        ),
                      ),
                    // 极简刻度: no bar face at all — one tick
                    // per cell under its icon, lengthening and
                    // thickening as the selection arrives.
                    if (spec.shape == BottomNavShape.minimalTicks)
                      for (int i = 0; i < items.length; i++)
                        Positioned(
                          left: (i + 0.5) * cellWidth -
                              (spec.param('tickLength', 26) * 10 / 26 +
                                      (spec.param('tickLength', 26) -
                                              spec.param('tickLength',
                                                      26) *
                                                  10 /
                                                  26) *
                                          (1 - (pos - i).abs())
                                              .clamp(0.0, 1.0)
                                              .toDouble()) /
                                  2,
                          top: lift + 45,
                          width: spec.param('tickLength', 26) * 10 / 26 +
                              (spec.param('tickLength', 26) -
                                      spec.param('tickLength', 26) *
                                          10 /
                                          26) *
                                  (1 - (pos - i).abs())
                                      .clamp(0.0, 1.0)
                                      .toDouble(),
                          height: spec.param('tickThickness', 4) / 2 +
                              spec.param('tickThickness', 4) / 2 *
                                  (1 - (pos - i).abs())
                                      .clamp(0.0, 1.0)
                                      .toDouble(),
                          child: Container(
                            decoration: BoxDecoration(
                              color: showAdornment
                                  ? Color.lerp(
                                      (dark
                                              ? Colors.white
                                              : Colors.black)
                                          .withAlpha(90),
                                      sel,
                                      (1 - (pos - i).abs())
                                          .clamp(0.0, 1.0)
                                          .toDouble())!
                                  : (dark ? Colors.white : Colors.black)
                                      .withAlpha(90),
                              borderRadius: BorderRadius.circular(
                                  spec.param('cornerRadius', 2)),
                            ),
                          ),
                        ),
                    // 错落胶囊串: independent capsules at
                    // alternating heights; the selected one is
                    // the adornment (stretched, with its name).
                    if (spec.shape == BottomNavShape.capsuleStagger)
                      for (int i = 0; i < items.length; i++)
                        if (!showAdornment || i != near)
                          cellFace(
                              (i + 0.5) * cellWidth -
                                  math.min(cellWidth - 16,
                                          spec.param(
                                              'capsuleWidth', 58)) /
                                      2,
                              lift +
                                  11 +
                                  (i.isOdd
                                      ? spec.param(
                                          'staggerOffset', 5)
                                      : -spec.param(
                                          'staggerOffset', 5)) -
                                  spec.param('capsuleHeight', 42) /
                                      2 +
                                  21,
                              math.min(cellWidth - 16,
                                  spec.param('capsuleWidth', 58)),
                              spec.param('capsuleHeight', 42),
                              spec.param('cornerRadius', 21)),
                    // 双层抽屉: dot row under the lower small
                    // icons, lighting up as selection arrives.
                    if (spec.shape == BottomNavShape.doubleDrawer)
                      for (int i = 0; i < items.length; i++)
                        Positioned(
                          left: (i + 0.5) * cellWidth -
                              spec.param('dotSize', 6) / 2,
                          top: lift +
                              59 -
                              spec.param('dotSize', 6) / 2,
                          width: spec.param('dotSize', 6),
                          height: spec.param('dotSize', 6),
                          child: Container(
                            decoration: BoxDecoration(
                              shape: BoxShape.circle,
                              color: showAdornment
                                  ? Color.lerp(
                                      (dark
                                              ? Colors.white
                                              : Colors.black)
                                          .withAlpha(70),
                                      sel,
                                      (1 - (pos - i).abs())
                                          .clamp(0.0, 1.0)
                                          .toDouble())!
                                  : (dark ? Colors.white : Colors.black)
                                      .withAlpha(70),
                            ),
                          ),
                        ),
                    // Dynamic scene morphologies: under-layer
                    // motifs (belt/keys/wheel/beam/track...)
                    // over the face, below the row; the
                    // adornment body is the over layer in
                    // _shapedAdornment. Same painter/layout
                    // as the preview (bottom_nav_scene.dart).
                    if (bottomNavIsSceneShape(spec.shape))
                      Positioned.fill(
                        // Same settle tween as the over layer
                        // in _shapedAdornment (keyed by the
                        // selected token, 650ms easeOutCubic,
                        // forced settled while dragging):
                        // without it this painter's anim
                        // defaulted to 1 and the ferris wheel
                        // never turned in the live bar.
                        child: TweenAnimationBuilder<double>(
                          // Key carries the preset id too:
                          // switching preset on the same
                          // selected cell must replay the
                          // settle animation, not inherit
                          // the finished one.
                          key: ValueKey<String>(_dragging
                              ? 'scene-drag'
                              : 'scene-${item.token}-$showAdornment-'
                                  '${bottomNavStyleController.effectiveDef.value.id}'),
                          tween: Tween<double>(begin: 0, end: 1),
                          duration: Duration(
                              milliseconds: _dragging ? 0 : 650),
                          curve: Curves.easeOutCubic,
                          builder: (BuildContext context,
                                  double anim, Widget? _) =>
                              CustomPaint(
                            painter: BottomNavScenePainter(
                              shape: spec.shape,
                              params: spec.params,
                              selectedPos: clampedPos,
                              itemCount: items.length,
                              lift: lift,
                              barHeight: barHeight,
                              layer: 'under',
                              sel: sel,
                              face: face,
                              dark: dark,
                              glassAlpha: useGlass
                                  ? 1 -
                                      0.35 *
                                          (t / 100).clamp(0.0, 1.0)
                                  : 1,
                              anim: _dragging ? 1 : anim,
                            ),
                          ),
                        ),
                      ),
                    Positioned(
                        // 圆点指示 icons centre in their 48dp
                        // circles (centre lift+26), 8dp above
                        // the row's own centre.
                        top: spec.shape == BottomNavShape.dots
                            ? lift - 8
                            : spec.shape == BottomNavShape.doubleDrawer
                                // Lower layer only: small icons
                                // above the dot row; the upper
                                // layer is the adornment.
                                ? lift + 27
                                : lift,
                        left: 0,
                        right: 0,
                        height: spec.shape ==
                                BottomNavShape.doubleDrawer
                            ? 28
                            : barHeight,
                        child: buildRowContent(showAdornment &&
                                spec.shape !=
                                    BottomNavShape.doubleDrawer
                            ? near
                            : null)),
                  ],
              );
              // No-face presets skip the clip entirely (their
              // clipper path is empty and would clip the row
              // away with the face).
              final Widget barFace = noFace
                  ? barStack
                  : ClipPath(clipper: clipper, child: barStack);
              final Widget adornment = showAdornment
                  ? _shapedAdornment(spec.shape, item, cx, lift, sel,
                      refPill, dark, skin, cellWidth, w, near,
                      useGlass: useGlass)
                  : const SizedBox.shrink();
              return SizedBox(
                height: totalH,
                child: Stack(
                  clipBehavior: Clip.none,
                  children: [
                    if (spec.shape == BottomNavShape.stack) ...[
                      Positioned(
                        top: lift + 3,
                        left: 10,
                        right: 10,
                        height: barHeight - 8,
                        child: Transform.rotate(
                          angle: spec.param('tiltAngle', -2) * math.pi / 180 * 0.5,
                          child: Container(
                            decoration: BoxDecoration(
                              color: face.withAlpha(dark ? 120 : 170),
                              borderRadius: BorderRadius.circular(22),
                            ),
                          ),
                        ),
                      ),
                      Positioned(
                        top: lift + 1,
                        left: 6,
                        right: 6,
                        height: barHeight - 5,
                        child: Transform.rotate(
                          angle: -spec.param('tiltAngle', -2) * math.pi / 180 * 0.4,
                          child: Container(
                            decoration: BoxDecoration(
                              color: face.withAlpha(dark ? 150 : 200),
                              borderRadius: BorderRadius.circular(22),
                            ),
                          ),
                        ),
                      ),
                    ],
                    Positioned.fill(
                      child: CustomPaint(
                          painter: _NavShapeShadowPainter(clipper, dark)),
                    ),
                    Positioned.fill(child: barFace),
                    adornment,
                  ],
                ),
              );
            },
          ),
        );
      },
    );
  }

  /// Icon + label + badge column for the side dock (the
  /// shaped row cannot be reused: it does not lay its items
  /// out in a horizontal row). Foreground is
  /// always outside any BackdropFilter, so glyphs stay sharp.
  Widget _navItemColumn(B11NavItem item, UiStyle skin, Color color,
      {required bool selected,
      required bool glassRef,
      double? iconSize,
      double labelSize = 10.5}) {
    final BottomNavStyleSpec spec =
        bottomNavStyleController.effectiveSpec;
    // +1 over the preset icon size: 23dp at the shipped
    // default, following spec.iconSize when edited.
    final double effIconSize = iconSize ?? spec.iconSize + 1;
    final bool showLabel =
        spec.labelMode == BottomNavLabelMode.all ||
            (spec.labelMode == BottomNavLabelMode.selectedOnly &&
                selected);
    return Column(mainAxisSize: MainAxisSize.min, children: [
      Stack(clipBehavior: Clip.none, children: [
        Icon(
            uiStyleTabIcon(item.token, skin,
                selected: selected || glassRef,
                currentFilled: glassRef),
            size: effIconSize,
            color: color),
        if (item.badgeCount > 0)
          Positioned(
            right: -6,
            top: -4,
            child: Container(
              padding:
                  const EdgeInsets.symmetric(horizontal: 4, vertical: 1),
              decoration: BoxDecoration(
                color: switch (skin) {
                  UiStyle.ios || UiStyle.harmony =>
                    const Color(0xFFFF3B30),
                  UiStyle.material => const Color(0xFFBA1A1A),
                  UiStyle.current => Colors.red,
                },
                borderRadius: BorderRadius.circular(8),
              ),
              child: Text(
                  item.badgeCount > 99
                      ? '99+'
                      : item.badgeCount.toString(),
                  style:
                      const TextStyle(fontSize: 9, color: Colors.white)),
            ),
          ),
      ]),
      if (showLabel) ...[
        SizedBox(height: spec.param('labelGap', 2)),
        FittedBox(
          fit: BoxFit.scaleDown,
          child: Text(item.label,
              maxLines: 1,
              style: TextStyle(
                  fontSize: labelSize,
                  height: 1.0,
                  fontWeight:
                      selected ? FontWeight.w600 : FontWeight.w500,
                  color: color)),
        ),
      ],
    ]);
  }

  /// 侧边竖坞: the bar moves to a vertical dock anchored at
  /// the bottom-right, overflowing upward over the page.
  /// Container height grows to the dock (see _buildShapedBar)
  /// so every item stays tappable; the detector defers to the
  /// dock, so touches left of it reach the page. Vertical
  /// drag switches tabs with the same damped mechanics as
  /// the horizontal bar drag; tap/long-press per item.
  Widget _buildSideDock(
    List<B11NavItem> items,
    bool dark,
    Color face,
    Color sel,
    Color refPill,
    Color unselected,
    bool glassRef,
    UiStyle skin,
    bool useGlass,
    double blurSigma,
  ) {
    final BottomNavStyleSpec spec =
        bottomNavStyleController.effectiveSpec;
    final double dockWidth = spec.param('dockWidth', 56);
    const double itemHeight = 52;
    const double padV = 8;
    final double dockH = items.length * itemHeight + padV * 2;
    final int selected = _selectedIndex(items);
    final Color idle = glassRef
        ? (dark ? Colors.white : Colors.black)
        : unselected;
    final Color rim = dark
        ? Colors.white.withAlpha(36)
        : Colors.black.withAlpha(22);
    return SizedBox(
      height: dockH + widget.bottomInset,
      child: Stack(clipBehavior: Clip.none, children: [
        Positioned(
          right: 0,
          bottom: widget.bottomInset,
          width: dockWidth,
          height: dockH,
          child: GestureDetector(
            behavior: HitTestBehavior.opaque,
            onVerticalDragStart: (DragStartDetails d) =>
                _onDockDragStart(d,
                    selected: selected,
                    itemHeight: itemHeight,
                    itemCount: items.length,
                    topPad: padV),
            onVerticalDragUpdate: (DragUpdateDetails d) =>
                _onDockDragUpdate(d, itemHeight, items.length),
            onVerticalDragEnd: (_) => _onBarDragEnd(items, selected),
            onVerticalDragCancel: () => _onBarDragCancel(selected),
            child: TweenAnimationBuilder<double>(
              tween: Tween<double>(end: _pillTarget),
              duration: _dragging
                  ? Duration.zero
                  : const Duration(milliseconds: 300),
              curve: Curves.easeOutBack,
              builder: (BuildContext context, double pos, Widget? _) {
                _pillCurrent = pos;
                final double clampedPos = pos
                    .clamp(0.0, (items.length - 1).toDouble())
                    .toDouble();
                final int near =
                    clampedPos.round().clamp(0, items.length - 1);
                final bool showHighlight =
                    selected >= 0 || _dragging || _settleIndex != null;
                return Stack(clipBehavior: Clip.none, children: [
                  Positioned.fill(
                    child: Container(
                      decoration: BoxDecoration(
                        borderRadius:
                            BorderRadius.circular(
                              spec.param('cornerRadius', 28)),
                        boxShadow: [
                          BoxShadow(
                              color: Colors.black
                                  .withAlpha(dark ? 130 : 70),
                              blurRadius: 16,
                              offset: const Offset(0, 6)),
                        ],
                      ),
                      child: ClipRRect(
                        borderRadius:
                            BorderRadius.circular(
                              spec.param('cornerRadius', 28)),
                        child: Stack(children: [
                          Positioned.fill(
                            child: useGlass
                                ? BackdropFilter(
                                    filter: ImageFilter.blur(
                                        sigmaX: blurSigma,
                                        sigmaY: blurSigma),
                                    child: Container(color: face),
                                  )
                                : Container(color: face),
                          ),
                          Positioned.fill(
                            child: DecoratedBox(
                              decoration: BoxDecoration(
                                borderRadius: BorderRadius.circular(
                                    spec.param('cornerRadius', 28)),
                                border:
                                    Border.all(color: rim, width: 1),
                              ),
                            ),
                          ),
                        ]),
                      ),
                    ),
                  ),
                  // Sliding highlight capsule behind the item
                  // column; hidden entirely when no visible
                  // item is selected (no false highlight).
                  if (showHighlight)
                    Positioned(
                      left: 6,
                      top: padV + clampedPos * itemHeight + 4,
                      width: dockWidth - 12,
                      height: itemHeight - 8,
                      child: Container(
                        decoration: BoxDecoration(
                          color: refPill,
                          borderRadius: BorderRadius.circular(22),
                        ),
                      ),
                    ),
                  Positioned.fill(
                    child: Padding(
                      padding: const EdgeInsets.symmetric(
                          vertical: padV, horizontal: 3),
                      child: Column(
                        children: [
                          for (int i = 0; i < items.length; i++)
                            Expanded(
                              child: GestureDetector(
                                behavior: HitTestBehavior.opaque,
                                onTap: () => widget.onTap(items[i]),
                                onLongPress: () =>
                                    widget.onLongPress(items[i]),
                                child: Center(
                                  child: _navItemColumn(
                                    items[i],
                                    skin,
                                    showHighlight && i == near
                                        ? sel
                                        : idle,
                                    selected:
                                        showHighlight && i == near,
                                    glassRef: glassRef,
                                  ),
                                ),
                              ),
                            ),
                        ],
                      ),
                    ),
                  ),
                ]);
              },
            ),
          ),
        ),
      ]),
    );
  }

  Widget _shapedAdornment(BottomNavShape shape, B11NavItem item, double cx,
      double lift, Color sel, Color refPill, bool dark, UiStyle skin,
      double cellWidth, double barWidth, int itemIndex,
      {bool useGlass = true}) {
    final BottomNavStyleSpec spec =
        bottomNavStyleController.effectiveSpec;
    // labelMode none hides the adornment name too (the row
    // already hides unselected names; the selected adornment
    // used to keep showing its name). labelGap drives every
    // icon-name gap below; offsets keep each shape's shipped
    // spacing at the default labelGap=2.
    final bool showLabel =
        spec.labelMode != BottomNavLabelMode.none;
    final double labelGap = spec.param('labelGap', 2);
    // Adornment glyphs keep their per-shape historical sizes
    // at the kind's default iconSize and follow edits to it.
    final double iconDelta = spec.iconSize -
        (shape == BottomNavShape.doubleDrawer ? 20 : 22);
    // Foreground on the accent disc/pill: a pale theme accent
    // (glass off) would wash a white glyph out.
    final Color onSel =
        sel.computeLuminance() > 0.55 ? const Color(0xFF22252B) : Colors.white;
    // Accent foreground on a pale face （多米诺象牙牌/折扇
    // lens): a pale theme accent (glass off) would wash
    // out, so darken it toward black; borders keep sel.
    final Color selFg = !dark && sel.computeLuminance() > 0.55
        ? Color.lerp(sel, Colors.black, 0.45)!
        : sel;
    final Widget glyph = Stack(clipBehavior: Clip.none, children: [
      Icon(
          uiStyleTabIcon(item.token, skin, selected: true, currentFilled: true),
          // +1 over the row glyph; 双层抽屉's smaller
          // iconSize (20) still lands on the historical
          // 23dp adornment glyph at its default.
          size: spec.iconSize +
              (shape == BottomNavShape.doubleDrawer ? 3 : 1),
              color: shape == BottomNavShape.domino ||
                      shape == BottomNavShape.fan
                  ? selFg
                  : shape == BottomNavShape.stack ||
                          shape == BottomNavShape.elastic ||
                          shape == BottomNavShape.dots ||
                          shape == BottomNavShape.origami
                      ? sel
              : shape == BottomNavShape.ribbon
                  ? Colors.white
                  : (shape == BottomNavShape.stretch ||
                              shape ==
                                  BottomNavShape.capsuleString ||
                              shape ==
                                  BottomNavShape.capsuleStagger) &&
                          !dark
                      ? Colors.white
                      : onSel),
      if (item.badgeCount > 0)
        Positioned(
          right: -6,
          top: -4,
          child: Container(
            padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 1),
            decoration: BoxDecoration(
                color: Colors.red, borderRadius: BorderRadius.circular(8)),
            child: Text(item.badgeCount > 99 ? '99+' : item.badgeCount.toString(),
                style: const TextStyle(fontSize: 9, color: Colors.white)),
          ),
        ),
    ]);
    final Widget label = showLabel
        ? Text(item.label,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: TextStyle(
            fontSize: 11,
            fontWeight: FontWeight.w600,
            color: shape == BottomNavShape.domino ||
                    shape == BottomNavShape.fan
                ? selFg
                : sel))
        : const SizedBox.shrink();
    // Left edge for a centred adornment of [width], clamped so
    // first/last cells keep the whole disc/card (and its ring)
    // inside the bar instead of shearing it on the bar edge.
    double clampLeft(double width, [double margin = 2]) =>
        (cx - width / 2).clamp(margin, math.max(margin, barWidth - width - margin)).toDouble();
    // Width for an adornment centred on cx that also stays
    // inside the bar: at the first/last cell the adornment
    // shrinks to the room around cx instead of being clamped
    // sideways off its cell centre （首末饰件推偏： the old
    // clampLeft-only path pushed the new presets' disc/frame/
    // ring 5-8dp toward the middle, off the dip/cell centre
    // and over the neighbour). [floor] is the smallest usable
    // width; below it clampLeft still shifts as a last resort
    // on very narrow bars.
    double fitWidth(double desired,
        {double margin = 2, double floor = 36}) {
      final double room =
          2 * math.min(cx, barWidth - cx) - 2 * margin;
      return math.min(desired, math.max(floor, room));
    }

    // Selected glyph with its badge, for the presets that draw
    // a bare Icon in the adornment （圆弧桥/透镜/胶片/霓虹）: the
    // row cell is hidden under the adornment, so a bare icon
    // dropped the badge whenever that tab was selected.
    Widget badgedIcon(double size, Color color,
            {List<Shadow>? shadows}) =>
        Stack(clipBehavior: Clip.none, children: [
          Icon(
              uiStyleTabIcon(item.token, skin,
                  selected: true, currentFilled: true),
              size: size,
              color: color,
              shadows: shadows),
          if (item.badgeCount > 0)
            Positioned(
              right: -6,
              top: -4,
              child: Container(
                padding:
                    const EdgeInsets.symmetric(horizontal: 4, vertical: 1),
                decoration: BoxDecoration(
                    color: Colors.red,
                    borderRadius: BorderRadius.circular(8)),
                child: Text(
                    item.badgeCount > 99
                        ? '99+'
                        : item.badgeCount.toString(),
                    style:
                        const TextStyle(fontSize: 9, color: Colors.white)),
              ),
            ),
        ]);
    // Wide horizontal pills （波浪/伸缩）: width adapts to the
    // cell and to the distance from the bar ends, staying
    // centred on cx. The old fixed 88/84dp pill was clamped
    // sideways at first/last cells, which pushed it over the
    // neighbouring cell's icon and label （首末格遮挡）; in the
    // middle it overlapped neighbours by ~16dp a side. Now it
    // reaches at most 8dp into a neighbour cell — over its
    // empty padding, never over its glyph or label.
    double pillWidth(double maxWidth) {
      // No end-shrink: at 5-6 cells the old 2*cx-8 cap squeezed
      // first/last pills to ~46dp and the label vanished. The
      // pill keeps its width and clampLeft shifts it inside the
      // bar; cellWidth+18 caps neighbour overlap to the empty
      // padding beside the neighbour glyph/label.
      final double raw = math.min(maxWidth, cellWidth + 18);
      return raw < 56 ? 56 : raw;
    }
    // Neighbour-safe pill placement （伸缩遮挡直播， user
    // 2026-12-29): at the first/last cell clampLeft shifts
    // the wide pill toward the middle to keep it inside the
    // bar, and that shift pushed its edge over the
    // neighbour's icon and label （直播被压住）. Cap both
    // pill edges 14dp short of the neighbour centres (its
    // label's near edge) by shrinking the pill instead of
    // letting it cover the neighbour; middle cells are
    // unchanged, and the wave pill shares the same clamp
    // shift so it takes the same geometry.
    (double, double) pillGeometry(double maxWidth) {
      double width = pillWidth(maxWidth);
      double left = clampLeft(width);
      final double leftLimit = cx - cellWidth + 14;
      final double rightLimit = cx + cellWidth - 14;
      if (left < leftLimit) {
        width -= leftLimit - left;
        left = leftLimit;
      }
      if (left + width > rightLimit) width = rightLimit - left;
      return (left, math.max(44.0, width));
    }
    // Knob diameter capped by neighbour room and by the
    // height its shape can occupy: knobDiameter at max must
    // neither cover the neighbour icon/label nor poke out
    // of the bar face (极值组合不溢出）.
    double knobCap(double desired, double maxByHeight) => math.min(
        desired, math.min(cellWidth + 8, maxByHeight));
    switch (shape) {
      case BottomNavShape.dualClassic:
        // 分岛圆钮 (old 分岛 renamed/kept): bar stays ONE intact
        // capsule — no break (that is 分岛) — and the selected
        // disc sits INSIDE the bar face, fully within its top
        // and bottom edges (user 2026-12-29: 圆圈在底栏里面）,
        // label below it also inside the bar. Distinct from
        // 凸起 (disc half-embedded in / protruding from the
        // bar's top edge) and from 分岛 (bar breaks open).
        final double discSize = fitWidth(
            knobCap(spec.param('knobDiameter', 42), 44),
            margin: 4);
        final double discLeft = clampLeft(discSize, 4);
        return Positioned.fill(
          child: IgnorePointer(
              child: Stack(clipBehavior: Clip.none, children: [
            Positioned(
              left: discLeft,
              top: lift + 23 - discSize / 2,
              width: discSize, height: discSize,
              child: Container(
                decoration: BoxDecoration(
                  shape: BoxShape.circle, color: sel,
                  // No white ring (user 2026-12-29: 多余白色块
                  // 去掉）; shadow alone separates the disc.
                  boxShadow: [BoxShadow(color: sel.withAlpha(100), blurRadius: 8, offset: const Offset(0, 2))],
                ),
                child: Center(child: glyph),
              ),
            ),
            // Label centred on cx (the disc shrinks to fit at
            // the ends instead of shifting off-centre) and kept
            // fully inside the bar.
            Positioned(
                left: clampLeft(fitWidth(48)),
                top: lift + 46,
                width: fitWidth(48),
                child: Center(child: label)),
          ])),
        );
      case BottomNavShape.bump:
        // 照图 (options2 #3 中间凸起大圆钮): solid disc half
        // above the bar top, label back inside
        // the bar on the same baseline as the other labels.
        // The glyph is Center-ed in the disc, so icon centre
        // == disc centre (cx, lift) at first/middle/last and
        // while dragging (cx follows the fractional drag
        // position); the label is a separate baseline row and
        // never pushes the glyph off centre (user screenshot
        // 2027-01-01: gear off the blue disc centre in the
        // instruction rendering — pinned by
        // bottomNavDedicatedGeometry centre assertions).
        final double bumpSize = fitWidth(
            knobCap(spec.param('knobDiameter', 56), 64),
            margin: 4);
        final double bumpLeft = clampLeft(bumpSize, 4);
        return Positioned.fill(
          child: IgnorePointer(
              child: Stack(clipBehavior: Clip.none, children: [
            Positioned(
              left: bumpLeft,
              top: lift - bumpSize / 2,
              width: bumpSize,
              height: bumpSize,
              child: Container(
                decoration: BoxDecoration(
                  shape: BoxShape.circle,
                  color: sel,
                  // No white ring; shadow separates the disc.
                  boxShadow: [
                    BoxShadow(
                        color: sel.withAlpha(110),
                        blurRadius: 14,
                        offset: const Offset(0, 5)),
                  ],
                ),
                child: Center(child: glyph),
              ),
            ),
            Positioned(
                left: clampLeft(fitWidth(64)),
                top: lift + 40,
                width: fitWidth(64),
                child: Center(child: label)),
          ])),
        );
      case BottomNavShape.notch:
        final double notchWidth =
            fitWidth(spec.param('knobDiameter', 42) + 6);
        final double notchDisc = math.min(
            knobCap(spec.param('knobDiameter', 42), 46),
            notchWidth);
        return Positioned(
          left: clampLeft(notchWidth),
          top: lift + 21 - notchDisc / 2,
          width: notchWidth,
          child: IgnorePointer(
            child: Column(mainAxisSize: MainAxisSize.min, children: [
              Container(
                width: notchDisc,
                height: notchDisc,
                decoration: BoxDecoration(
                  shape: BoxShape.circle,
                  color: sel,
                  boxShadow: [
                    BoxShadow(
                        color: sel.withAlpha(100),
                        blurRadius: 12,
                        offset: const Offset(0, 4)),
                  ],
                ),
                child: Center(child: glyph),
              ),
              SizedBox(height: showLabel ? labelGap + 3 : 0),
              label,
            ]),
          ),
        );
      case BottomNavShape.wave:
        // Wave crest + horizontal pill (icon+label side by side),
        // deliberately unlike bump/notch discs.
        final (double waveLeft, double waveWidth) =
            pillGeometry(spec.param('capsuleWidth', 88));
        return Positioned(
          left: waveLeft,
          top: lift + 5 - spec.param('capsuleHeight', 38) / 2,
          width: waveWidth,
          child: IgnorePointer(
            child: Container(
              height: spec.param('capsuleHeight', 38),
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  begin: Alignment.topCenter,
                  end: Alignment.bottomCenter,
                  colors: [Color.lerp(sel, Colors.white, 0.22)!, sel],
                ),
                borderRadius: BorderRadius.circular(
                    spec.param('capsuleHeight', 38) / 2),
                boxShadow: [
                  BoxShadow(color: sel.withAlpha(105), blurRadius: 14, offset: const Offset(0, 5)),
                ],
              ),
              child: Padding(
                padding: const EdgeInsets.symmetric(horizontal: 6),
                child: Row(mainAxisAlignment: MainAxisAlignment.center, children: [
                  glyph,
                  SizedBox(width: showLabel ? labelGap + 2 : 0),
                  if (showLabel)
                  Flexible(
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Text(item.label,
                          maxLines: 1,
                          style: TextStyle(
                              fontSize: 12,
                              fontWeight: FontWeight.w600,
                              color: onSel)),
                    ),
                  ),
                ]),
              ),
            ),
          ),
        );
      case BottomNavShape.stack:
        final double stackWidth =
          fitWidth(spec.param('cardWidth', 62), margin: 4);
        return Positioned(
          left: clampLeft(stackWidth, 4),
          top: lift + 18 - spec.param('cardHeight', 62) / 2,
          width: stackWidth,
          child: IgnorePointer(
            child: Transform.rotate(
              angle: spec.param('tiltAngle', -2) * math.pi / 180,
              child: Container(
                height: spec.param('cardHeight', 62),
                decoration: BoxDecoration(
                  // Grey-blue lens card, not a pure-white block
                  // (多余白色块去掉）; dark keeps its deep card.
                  color: dark ? const Color(0xFF2A2E36) : refPill,
                  borderRadius: BorderRadius.circular(
                        spec.param('cornerRadius', 22) * 17 / 22),
                  border: Border.all(
                      color: sel.withAlpha(90), width: 1),
                  boxShadow: [
                    BoxShadow(
                        color: Colors.black.withAlpha(dark ? 110 : 55),
                        blurRadius: 16,
                        offset: const Offset(0, 7)),
                  ],
                ),
                child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [glyph, SizedBox(height: showLabel ? labelGap : 0), label]),
              ),
            ),
          ),
        );
      case BottomNavShape.stretch:
        final (double stretchLeft, double stretchWidth) =
            pillGeometry(spec.param('capsuleWidth', 84));
        return Positioned(
          left: stretchLeft,
          top: lift + 32 - spec.param('capsuleHeight', 46) / 2,
          width: stretchWidth,
          child: IgnorePointer(
            child: Container(
              height: spec.param('capsuleHeight', 46),
              decoration: BoxDecoration(
                color: dark ? sel : const Color(0xFF14161A),
                borderRadius: BorderRadius.circular(
                    spec.param('capsuleHeight', 46) / 2),
                boxShadow: [BoxShadow(color: Colors.black.withAlpha(70), blurRadius: 12, offset: const Offset(0, 4))],
              ),
              child: Padding(
                padding: const EdgeInsets.symmetric(horizontal: 6),
                child: Row(mainAxisAlignment: MainAxisAlignment.center, children: [
                  glyph,
                  SizedBox(width: showLabel ? labelGap + 2 : 0),
                  if (showLabel)
                  Flexible(
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Text(item.label,
                          maxLines: 1,
                          style: TextStyle(
                              color: dark ? onSel : Colors.white,
                              fontSize: 13,
                              fontWeight: FontWeight.w600)),
                    ),
                  ),
                ]),
              ),
            ),
          ),
        );
      case BottomNavShape.floatYield:
        final double floatWidth =
            fitWidth(spec.param('knobDiameter', 52) + 8);
        final double floatDisc = math.min(
            knobCap(spec.param('knobDiameter', 52), 64),
            floatWidth);
        return Positioned(
          left: clampLeft(floatWidth),
          top: lift + 4 - floatDisc / 2,
          width: floatWidth,
          child: IgnorePointer(child: Column(mainAxisSize: MainAxisSize.min, children: [
            Container(width: floatDisc, height: floatDisc,
              decoration: BoxDecoration(shape: BoxShape.circle,
                gradient: LinearGradient(colors: [Color.lerp(sel, Colors.white, 0.35)!, sel]),
                boxShadow: [BoxShadow(color: sel.withAlpha(110), blurRadius: 14, offset: const Offset(0, 5))]),
              child: Center(child: glyph)),
            SizedBox(height: showLabel ? labelGap + 4 : 0), label,
          ])),
        );
      case BottomNavShape.elastic:
        // 弹线落点: the line is an elastic string stretched
        // across the bar, pulled up to a point right under the
        // raised selected icon; the label sits below the line,
        // never on it (user 2026-12-28: 线不对).
        final double elasticWidth = fitWidth(60);
        final double elasticLeft = clampLeft(elasticWidth);
        return Positioned.fill(
          child: IgnorePointer(
              child: Stack(clipBehavior: Clip.none, children: [
            Positioned(left: elasticLeft, top: lift - 2, width: elasticWidth,
              child: Center(child: glyph)),
            Positioned(left: 14, right: 14, top: lift + 21, height: 18,
              child: CustomPaint(
                  painter: _ElasticLinePainter(cx - 14, sel,
                      spec.param('lineThickness', 2.5),
                      spec.param('dotSize', 7) / 2))),
            Positioned(left: elasticLeft, top: lift + 42, width: elasticWidth,
              child: Center(child: label)),
          ])),
        );
      case BottomNavShape.drawer:
        final List<Color> palette = <Color>[
          const Color(0xFF9FD8CB), const Color(0xFFF6C177),
          const Color(0xFF9CC4F2), const Color(0xFFF2A49C),
          const Color(0xFFC4B5E8), const Color(0xFFF2D38A)];
        final Color tab = palette[item.token.codeUnits.fold<int>(0, (int a, int b) => a + b) % palette.length];
        final double drawerWidth =
          fitWidth(spec.param('tabWidth', 54));
        return Positioned(
          left: clampLeft(drawerWidth),
          top: lift + 52 - spec.param('tabHeight', 66),
          width: drawerWidth,
          child: IgnorePointer(child: Container(
            height: spec.param('tabHeight', 66),
            decoration: BoxDecoration(color: tab,
              borderRadius: BorderRadius.vertical(
                  top: Radius.circular(
                      spec.param('tabRadius', 12))),
              boxShadow: [BoxShadow(color: Colors.black.withAlpha(60), blurRadius: 10, offset: const Offset(0, 4))]),
            child: Column(mainAxisAlignment: MainAxisAlignment.center, children: [
              // Own dark glyph (pastel tab), but the badge must
              // survive selection like every other preset: the
              // row cell is hidden under the adornment.
              Stack(clipBehavior: Clip.none, children: [
                Icon(uiStyleTabIcon(item.token, skin, selected: true, currentFilled: true), size: 22 + iconDelta, color: const Color(0xFF22252B)),
                if (item.badgeCount > 0)
                  Positioned(
                    right: -8,
                    top: -5,
                    child: Container(
                      padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 1),
                      decoration: BoxDecoration(color: Colors.red, borderRadius: BorderRadius.circular(8)),
                      child: Text(item.badgeCount > 99 ? '99+' : item.badgeCount.toString(),
                          style: const TextStyle(fontSize: 9, color: Colors.white)),
                    ),
                  ),
              ]),
              SizedBox(height: showLabel ? labelGap : 0),
              if (showLabel)
              Padding(
                padding: const EdgeInsets.symmetric(horizontal: 3),
                child: Text(item.label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontSize: 11, fontWeight: FontWeight.w600, color: Color(0xFF22252B))),
              ),
            ]))),
        );
      case BottomNavShape.dual:
        final double dualWidth =
            fitWidth(knobCap(spec.param('knobDiameter', 48), 56));
        return Positioned(
          left: clampLeft(dualWidth),
          top: lift + 18 - dualWidth / 2,
          width: dualWidth,
          child: IgnorePointer(child: Column(mainAxisSize: MainAxisSize.min, children: [
            Container(width: dualWidth, height: dualWidth,
              decoration: BoxDecoration(shape: BoxShape.circle, color: sel,
                boxShadow: [BoxShadow(color: sel.withAlpha(120), blurRadius: 16, offset: const Offset(0, 6))]),
              child: Center(child: glyph)),
            SizedBox(height: showLabel ? labelGap : 0), label,
          ])),
        );
      case BottomNavShape.crescent:
        // 圆弧桥: no disc/pill at all — the whole bar arches
        // and the selected icon+label rides the arc crest in
        // accent, raised by the same parabola as the row items.
        final int count = cellWidth > 0 ? (barWidth / cellWidth).round() : 1;
        final double pos = cellWidth > 0 ? cx / cellWidth - 0.5 : 0;
        final double tt = count > 1
            ? ((pos - (count - 1) / 2) / ((count - 1) / 2)).clamp(-1.0, 1.0).toDouble()
            : 0;
        final double dy = (-14 * (1 - tt * tt) + 6 * tt * tt) *
            spec.param('arcDepth', 30) /
            30;
        final double crescentWidth = fitWidth(60);
        return Positioned(
          left: clampLeft(crescentWidth),
          top: lift + 9 + dy,
          width: crescentWidth,
          child: IgnorePointer(
            child: Column(mainAxisSize: MainAxisSize.min, children: [
              badgedIcon(25 + iconDelta, sel),
              SizedBox(height: showLabel ? labelGap : 0),
              if (showLabel)
              FittedBox(
                fit: BoxFit.scaleDown,
                child: Text(item.label,
                    maxLines: 1,
                    style: TextStyle(
                        fontSize: 11.5,
                        fontWeight: FontWeight.w700,
                        color: sel)),
              ),
            ]),
          ),
        );
      case BottomNavShape.lens:
        // 透镜浮岛: lens floats clear above the capsule with
        // icon+label inside it — unlike 凸起's solid accent
        // disc half-embedded in the top edge. Glass on: the
        // transparent lens (user 2026-12-29: 圆弄成透明), faint
        // tint + rim over a real backdrop blur, foreground
        // outside the filter and sharp. Glass off: no blur and
        // no transparency — a solid pale disc with an accent
        // rim, like every other preset's solid face （关玻璃仍
        // 透明模糊 was the bug: this disc ignored the switch).
        final double lensSize = fitWidth(
            knobCap(spec.param('knobDiameter', 58), 64),
            margin: 4);
        final Widget lensFace = Container(
          decoration: BoxDecoration(
            shape: BoxShape.circle,
            gradient: useGlass
                ? LinearGradient(
                    begin: Alignment.topCenter,
                    end: Alignment.bottomCenter,
                    colors: dark
                        ? [
                            Colors.white.withAlpha(38),
                            Colors.white.withAlpha(12)
                          ]
                        : [
                            Colors.white.withAlpha(64),
                            Colors.white.withAlpha(18)
                          ],
                  )
                : null,
            color: useGlass
                ? null
                : (dark ? const Color(0xFF2A2E36) : refPill.withAlpha(255)),
            border: Border.all(
                color: useGlass
                    ? Colors.white.withAlpha(dark ? 110 : 170)
                    : sel.withAlpha(140),
                width: 1.5),
            boxShadow: useGlass
                ? null
                : [
                    BoxShadow(
                        color: Colors.black.withAlpha(dark ? 110 : 55),
                        blurRadius: 12,
                        offset: const Offset(0, 5)),
                  ],
          ),
        );
        return Positioned(
          left: clampLeft(lensSize, 4),
          top: lift + 7 - lensSize / 2,
          width: lensSize,
          height: lensSize,
          child: IgnorePointer(
            child: Stack(alignment: Alignment.center, children: [
              Positioned.fill(
                child: useGlass
                    ? ClipOval(
                        child: BackdropFilter(
                          filter: ImageFilter.blur(
                          sigmaX: spec.param('lensBlur', 6),
                          sigmaY: spec.param('lensBlur', 6)),
                          child: lensFace,
                        ),
                      )
                    : lensFace,
              ),
              Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    badgedIcon(23 + iconDelta, sel),
                    SizedBox(
                        height: showLabel
                            ? math.max(0.0, labelGap - 2)
                            : 0),
                    if (showLabel)
                    FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 6),
                        child: Text(item.label,
                            maxLines: 1,
                            style: TextStyle(
                                fontSize: 10.5,
                                fontWeight: FontWeight.w700,
                                color: sel)),
                      ),
                    ),
                  ]),
            ]),
          ),
        );
      case BottomNavShape.film:
        // 胶片齿孔: the sprocket holes live on the bar face
        // (see _buildShapedBar, always drawn); here only the
        // selected cell's film frame (amber outline, icon+label
        // inside). The frame stays within its own cell — the
        // old cellWidth+12 frame, clamped sideways at the ends,
        // pressed over the neighbour's label （胶片框压邻标签）.
        final double frameWidth = fitWidth(
            math.min(64.0, math.max(44.0, cellWidth - 4)));
        return Positioned(
          left: clampLeft(frameWidth),
          top: lift + 32 - spec.param('frameHeight', 42) / 2,
          width: frameWidth,
          height: spec.param('frameHeight', 42),
          child: IgnorePointer(
            child: Container(
              decoration: BoxDecoration(
                border:
                    Border.all(color: const Color(0xFFFFB300), width: 2),
                borderRadius: BorderRadius.circular(
                    spec.param('cornerRadius', 14) * 8 / 14),
              ),
              child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    badgedIcon(20 + iconDelta, const Color(0xFFFFB300)),
                    SizedBox(
                        height: showLabel
                            ? math.max(0.0, labelGap - 2)
                            : 0),
                    if (showLabel)
                    FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Padding(
                        padding:
                            const EdgeInsets.symmetric(horizontal: 4),
                        child: Text(item.label,
                            maxLines: 1,
                            style: const TextStyle(
                                fontSize: 10.5,
                                fontWeight: FontWeight.w700,
                                color: Color(0xFFFFB300))),
                      ),
                    ),
                  ]),
            ),
          ),
        );
      case BottomNavShape.neon:
        // 霓虹描边: double neon ring with glow around the
        // selected icon on the near-black bar, label below in
        // the same neon. Every option gets its own colour
        // (user 2026-12-29: 每个选项一个颜色, at least 6-7):
        // a 7-colour palette cycled by item index, so up to
        // seven tabs are all different and dragging re-colours
        // the ring as it crosses each cell.
        const List<Color> neonPalette = <Color>[
          Color(0xFF22D3EE), // cyan
          Color(0xFFF472B6), // pink
          Color(0xFFFBBF24), // amber
          Color(0xFF34D399), // green
          Color(0xFFA78BFA), // violet
          Color(0xFFFB7185), // rose red
          Color(0xFF60A5FA), // blue
        ];
        final Color neon =
            neonPalette[itemIndex % neonPalette.length];
        final double neonSize = fitWidth(
            knobCap(spec.param('knobDiameter', 54), 56),
            margin: 4);
        final double neonLeft = clampLeft(neonSize, 4);
        return Positioned.fill(
          child: IgnorePointer(
            child: Stack(clipBehavior: Clip.none, children: [
              Positioned(
                left: neonLeft,
                top: lift + 17 - neonSize / 2,
                width: neonSize,
                height: neonSize,
                child: Container(
                  decoration: BoxDecoration(
                    shape: BoxShape.circle,
                    border: Border.all(
                        color: neon,
                        width: spec.param('ringWidth', 2)),
                    boxShadow: [
                      BoxShadow(
                          color: neon.withAlpha(150),
                          blurRadius: spec.param('glowBlur', 14),
                          spreadRadius: 1),
                    ],
                  ),
                  child: Container(
                    margin: const EdgeInsets.all(3),
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      border: Border.all(
                          color: neon.withAlpha(120), width: 1),
                    ),
                    child: Center(child: badgedIcon(23 + iconDelta, neon)),
                  ),
                ),
              ),
              if (showLabel)
              Positioned(
                left: clampLeft(fitWidth(60)),
                top: lift + 19 + neonSize / 2,
                width: fitWidth(60),
                child: Center(
                  child: FittedBox(
                    fit: BoxFit.scaleDown,
                    child: Text(item.label,
                        maxLines: 1,
                        style: TextStyle(
                            fontSize: 11,
                            fontWeight: FontWeight.w700,
                            color: neon)),
                  ),
                ),
              ),
            ]),
          ),
        );
      case BottomNavShape.groove:
        // 凹槽滑轨: accent knob (<=48dp) sliding in the groove
        // track drawn on the face; icon + small label inside
        // the knob. At 7 cells the knob edge stays ~4dp short
        // of the neighbour label and ~9dp short of its icon,
        // and fitWidth shrinks it at the bar ends instead of
        // shifting it over the neighbour.
        final double knobSize = math.min(
            knobCap(spec.param('knobDiameter', 48), 52),
            fitWidth(spec.param('knobDiameter', 48)));
        return Positioned(
          left: clampLeft(knobSize),
          top: lift + 38 - knobSize / 2,
          width: knobSize,
          height: knobSize,
          child: IgnorePointer(
            child: Container(
              decoration: BoxDecoration(
                shape: BoxShape.circle,
                color: sel,
                boxShadow: [
                  BoxShadow(
                      color: sel.withAlpha(110),
                      blurRadius: 12,
                      offset: const Offset(0, 4)),
                ],
              ),
              child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    badgedIcon(20 + iconDelta, onSel),
                    SizedBox(
                        height: showLabel
                            ? math.max(0.0, labelGap - 2)
                            : 0),
                    if (showLabel)
                    Padding(
                      padding:
                          const EdgeInsets.symmetric(horizontal: 4),
                      child: FittedBox(
                        fit: BoxFit.scaleDown,
                        child: Text(item.label,
                            maxLines: 1,
                            style: TextStyle(
                                fontSize: 9.5,
                                height: 1.0,
                                fontWeight: FontWeight.w600,
                                color: onSel)),
                      ),
                    ),
                  ]),
            ),
          ),
        );
      case BottomNavShape.capsuleString:
        // 独立胶囊串: the selected capsule is dark (light mode)
        // / accent (dark mode) and slides over the per-cell
        // capsules drawn on the face layer. Its width matches
        // those capsules (cell-8), so at rest it covers its
        // own capsule exactly and never reaches a neighbour.
        final double capsuleWidth = (cellWidth -
                spec.param('capsuleGap', 12) *
                    76 /
                    spec.param('capsuleWidth', 76))
            .clamp(24.0, cellWidth - 4)
            .toDouble();
        return Positioned(
          left: cx - capsuleWidth / 2,
          top: lift + 32 - spec.param('capsuleHeight', 50) / 2,
          width: capsuleWidth,
          height: spec.param('capsuleHeight', 50),
          child: IgnorePointer(
            child: Container(
              decoration: BoxDecoration(
                color: dark ? sel : const Color(0xFF14161A),
                borderRadius: BorderRadius.circular(
                    spec.param('cornerRadius', 25)),
                boxShadow: [
                  BoxShadow(
                      color: Colors.black.withAlpha(80),
                      blurRadius: 12,
                      offset: const Offset(0, 5)),
                ],
              ),
              // capsuleHeight at minimum must not overflow
              // the icon+label column.
              child: FittedBox(
                fit: BoxFit.scaleDown,
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    glyph,
                    SizedBox(height: showLabel ? labelGap : 0),
                    if (showLabel)
                    Padding(
                      padding:
                          const EdgeInsets.symmetric(horizontal: 5),
                      child: FittedBox(
                        fit: BoxFit.scaleDown,
                        child: Text(item.label,
                            maxLines: 1,
                            style: TextStyle(
                                fontSize: 11,
                                height: 1.0,
                                fontWeight: FontWeight.w600,
                                color:
                                    dark ? onSel : Colors.white)),
                      ),
                    ),
                  ]),
              ),
            ),
          ),
        );
      case BottomNavShape.ribbon:
        // 垂带书签: a coloured ribbon hangs from the bar top,
        // past the bar bottom by ~16dp, ending in a V notch;
        // white icon + label on the ribbon. Width stays
        // inside the neighbour labels at 7 cells and
        // clampLeft keeps it inside the bar at the ends.
        // Shrink at the bar ends instead of clamp-shifting
        // over the neighbour label (same fitWidth idea).
        final double ribbonWidth = math.min(
            math.min(spec.param('ribbonWidth', 54),
                math.max(44.0, cellWidth + 6)),
            math.max(40.0, 2 * math.min(cx, barWidth - cx) - 4));
        final double ribbonHeight = spec.param('ribbonHeight', 80);
        const Color ribbonColor = Color(0xFFFF4D6D);
        return Positioned(
          left: clampLeft(ribbonWidth),
          top: lift,
          width: ribbonWidth,
          height: ribbonHeight,
          child: IgnorePointer(
            child: Stack(clipBehavior: Clip.none, children: [
              Positioned.fill(
                child: CustomPaint(
                  painter: _ClipShadowPainter(
                      _RibbonClipper(spec.param('notchDepth', 10)), dark),
                ),
              ),
              Positioned.fill(
                child: ClipPath(
                  clipper: _RibbonClipper(spec.param('notchDepth', 10)),
                  child: Container(
                    decoration: BoxDecoration(
                      gradient: LinearGradient(
                        begin: Alignment.topCenter,
                        end: Alignment.bottomCenter,
                        colors: [
                          Color.lerp(ribbonColor, Colors.white, 0.18)!,
                          ribbonColor,
                        ],
                      ),
                    ),
                  ),
                ),
              ),
              Positioned(
                left: 0,
                right: 0,
                top: 10,
                child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      glyph,
                      SizedBox(height: showLabel ? labelGap : 0),
                      if (showLabel)
                      Padding(
                        padding: const EdgeInsets.symmetric(
                            horizontal: 4),
                        child: FittedBox(
                          fit: BoxFit.scaleDown,
                          child: Text(item.label,
                              maxLines: 1,
                              style: const TextStyle(
                                  fontSize: 11,
                                  height: 1.0,
                                  fontWeight: FontWeight.w600,
                                  color: Colors.white)),
                        ),
                      ),
                    ]),
              ),
            ]),
          ),
        );
      case BottomNavShape.origami:
        // 折纸底栏: pale-blue pill on the folded trapezoid
        // face (fold triangles drawn on the face layer).
        // pillGeometry keeps the pill off the neighbour
        // icon/label at the first/last cell.
        final (double origamiLeft, double origamiWidth) =
            pillGeometry(72);
        return Positioned(
          left: origamiLeft,
          top: lift + 32 - spec.param('capsuleHeight', 46) / 2,
          width: origamiWidth,
          height: spec.param('capsuleHeight', 46),
          child: IgnorePointer(
            child: Container(
              decoration: BoxDecoration(
                color: refPill,
                borderRadius: BorderRadius.circular(
                    spec.param('cornerRadius', 23)),
                boxShadow: [
                  BoxShadow(
                      color: Colors.black.withAlpha(dark ? 90 : 45),
                      blurRadius: 10,
                      offset: const Offset(0, 4)),
                ],
              ),
              child: FittedBox(
                fit: BoxFit.scaleDown,
                child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      glyph,
                      SizedBox(height: showLabel ? labelGap : 0),
                      label
                    ]),
              ),
            ),
          ),
        );
      case BottomNavShape.dots:
        // 圆点指示: selected item widens into a pale pill
        // (icon + label) over its circle; the dot row on the
        // face layer lights up as it arrives. pillGeometry
        // caps the pill short of the neighbour circles'
        // icons at the ends.
        final (double dotsLeft, double dotsWidth) = pillGeometry(84);
        return Positioned(
          left: dotsLeft,
          top: lift +
              26 -
              (knobCap(spec.param('knobDiameter', 46), 56) + 2) /
                  2,
          width: dotsWidth,
          height:
              knobCap(spec.param('knobDiameter', 46), 56) + 2,
          child: IgnorePointer(
            child: Container(
              decoration: BoxDecoration(
                color: refPill,
                borderRadius: BorderRadius.circular(
                    spec.param('cornerRadius', 23) + 1),
                boxShadow: [
                  BoxShadow(
                      color: Colors.black.withAlpha(dark ? 100 : 55),
                      blurRadius: 12,
                      offset: const Offset(0, 5)),
                ],
              ),
              child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    glyph,
                    SizedBox(
                        height: showLabel
                            ? math.max(0.0, labelGap - 2)
                            : 0),
                    if (showLabel)
                    Padding(
                      padding:
                          const EdgeInsets.symmetric(horizontal: 6),
                      child: FittedBox(
                        fit: BoxFit.scaleDown,
                        child: Text(item.label,
                            maxLines: 1,
                            style: TextStyle(
                                fontSize: 11,
                                height: 1.0,
                                fontWeight: FontWeight.w600,
                                color: sel)),
                      ),
                    ),
                  ]),
            ),
          ),
        );
      case BottomNavShape.zipper:
        // 拉链: the selected capsule is a仿真 metal zipper
        // pull lying HORIZONTAL （拉链头横过来， user
        // 2027-01-01): the antique-bronze plate stretches
        // along the teeth track, icon + name side by side on
        // its stamped recess, the punched frame slot and the
        // pull ring at its right end (ring toward the closed
        // teeth, jaw mouth at the left end where the open
        // teeth feed in). Height 46 centred on the track
        // (top lift+13, bottom lift+59) so the bar height is
        // unchanged and nothing pokes out of the face;
        // pillGeometry caps the width short of the neighbour
        // icon/label and clampLeft keeps first/last cells
        // whole, so drag open-left/close-right, long-press
        // and fold/return-to-top are unchanged. The metal is
        // fixed bronze in every 界面风格 / light / dark;
        // glass translucency only fades it a little (floor
        // below) so the ivory foreground keeps its contrast
        // pair on the dark recess even at translucency 100.
        // sliderWidth (default 50) scales the pull length:
        // 50 -> 88dp, neighbour-capped like the stretch pill.
        final (double zipLeft, double zipWidth) = pillGeometry(
            math.min(spec.param('sliderWidth', 50) * 1.76,
                cellWidth + 34));
        final double sliderAlpha = useGlass
            ? GlassParams.alphaAt(GlassParams.selectedFullAlpha,
                uiConfig.value.glassTranslucency)
            : 1;
        final double metalAlpha = 0.80 + 0.20 * sliderAlpha;
        const Color ivory = Color(0xFFFFF3DC);
        return Positioned(
          left: zipLeft,
          top: lift + 13,
          width: zipWidth,
          height: 46,
          child: IgnorePointer(
            child: Stack(clipBehavior: Clip.none, children: [
              Positioned.fill(
                child: CustomPaint(
                  painter: _ZipperSliderPainter(
                      dark: dark, alpha: metalAlpha),
                ),
              ),
              // Foreground rides the recess, left of the
              // frame slot + ring zone (right 24dp), drawn
              // sharp over metal — never inside a backdrop
              // blur. Icon and name sit side by side so both
              // stay readable in the horizontal plate.
              Positioned(
                left: 6,
                right: 24,
                top: 0,
                bottom: 0,
                child: Row(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      badgedIcon(23 + iconDelta, ivory,
                          shadows: const [
                            Shadow(
                                color: Color(0x99000000),
                                offset: Offset(0, 1),
                                blurRadius: 2),
                          ]),
                      if (showLabel) ...[
                        SizedBox(width: labelGap + 2),
                        Flexible(
                          child: FittedBox(
                            fit: BoxFit.scaleDown,
                            child: Text(item.label,
                                maxLines: 1,
                                style: const TextStyle(
                                    fontSize: 12,
                                    height: 1.0,
                                    fontWeight: FontWeight.w600,
                                    color: ivory,
                                    shadows: [
                                      Shadow(
                                          color: Color(0x99000000),
                                          offset: Offset(0, 1),
                                          blurRadius: 2),
                                    ])),
                          ),
                        ),
                      ],
                    ]),
              ),
            ]),
          ),
        );
      case BottomNavShape.domino:
        // 多米诺: the selected tile tips over and lifts,
        // accent-edged, over its own cell tile.
        // Same footprint as the face tile: the wider/taller
        // tile rotated -0.12 poked past the bar edge at the
        // first/last cell (6-7 items).
        final double tileWidth =
            math.min(cellWidth - 14, spec.param('tileWidth', 46));
        return Positioned(
          left: cx - tileWidth / 2,
          top: lift + 30 - spec.param('tileHeight', 54) / 2,
          width: tileWidth,
          height: spec.param('tileHeight', 54),
          child: IgnorePointer(
            child: Transform.rotate(
              angle: spec.param('tiltAngle', -6.9) * math.pi / 180,
              child: Container(
                decoration: BoxDecoration(
                  color: (dark
                          ? const Color(0xFF2B2F38)
                          : const Color(0xFFFFFBF0))
                      .withValues(
                          alpha: useGlass
                              ? GlassParams.alphaAt(
                                  GlassParams.selectedFullAlpha,
                                  uiConfig.value.glassTranslucency)
                              : 1),
                  borderRadius: BorderRadius.circular(
                      spec.param('cornerRadius', 8)),
                  border: Border.all(color: sel, width: 2),
                  boxShadow: [
                    BoxShadow(
                        color: Colors.black.withAlpha(100),
                        blurRadius: 12,
                        offset: const Offset(0, 5)),
                  ],
                ),
                child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      glyph,
                      SizedBox(height: showLabel ? labelGap : 0),
                      Padding(
                        padding: const EdgeInsets.symmetric(
                            horizontal: 3),
                        child: FittedBox(
                            fit: BoxFit.scaleDown, child: label),
                      ),
                    ]),
              ),
            ),
          ),
        );
      case BottomNavShape.curtain:
        // 剧场幕布: selected item in a gold spotlight.
        final double spotWidth =
          fitWidth(spec.param('spotWidth', 58));
        // spotWidth maps onto the disc across its whole
        // range (default 58 -> 40 as before) instead of
        // saturating at 40 for every larger value.
        final double spotDisc = math.min(
            (spec.param('spotWidth', 58) - 18)
                .clamp(22.0, 44.0)
                .toDouble(),
            spotWidth - 2);
        final double spotAlpha = useGlass
            ? GlassParams.alphaAt(GlassParams.selectedFullAlpha,
                uiConfig.value.glassTranslucency)
            : 1;
        return Positioned(
          left: clampLeft(spotWidth),
          top: lift + 3,
          width: spotWidth,
          height: 58,
          child: IgnorePointer(
            child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Container(
                    width: spotDisc,
                    height: spotDisc,
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      gradient: RadialGradient(colors: [
                        const Color(0xFFFFF3C4)
                            .withValues(alpha: spotAlpha),
                        const Color(0xFFFFD54F)
                            .withValues(alpha: spotAlpha),
                      ]),
                      boxShadow: [
                        BoxShadow(
                            color: const Color(0xFFFFD54F)
                                .withAlpha((130 * spotAlpha).round()),
                            blurRadius: 16,
                            offset: const Offset(0, 2)),
                      ],
                    ),
                    child: Center(
                        child: badgedIcon(22 + iconDelta,
                            const Color(0xFF5D4037))),
                  ),
                  SizedBox(height: showLabel ? labelGap : 0),
                  if (showLabel)
                  Padding(
                    padding:
                        const EdgeInsets.symmetric(horizontal: 3),
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      child: Text(item.label,
                          maxLines: 1,
                          style: const TextStyle(
                              fontSize: 11,
                              height: 1.0,
                              fontWeight: FontWeight.w600,
                              color: Color(0xFFFFD54F))),
                    ),
                  ),
                ]),
          ),
        );
      case BottomNavShape.fan:
        // 折扇: selected rib tip disc in accent.
        final double fanWidth =
            fitWidth(spec.param('knobDiameter', 38) + 18);
        final double fanDisc = math.min(
            knobCap(spec.param('knobDiameter', 38), 46),
            fanWidth - 2);
        return Positioned(
          left: clampLeft(fanWidth),
          top: lift + 5,
          width: fanWidth,
          height: 54,
          child: IgnorePointer(
            child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Container(
                    width: fanDisc,
                    height: fanDisc,
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      color: refPill,
                      border: Border.all(color: sel, width: 1.5),
                      boxShadow: [
                        BoxShadow(
                            color: Colors.black.withAlpha(70),
                            blurRadius: 10,
                            offset: const Offset(0, 3)),
                      ],
                    ),
                    child: Center(child: glyph),
                  ),
                  SizedBox(height: showLabel ? labelGap : 0),
                  Padding(
                    padding:
                        const EdgeInsets.symmetric(horizontal: 3),
                    child:
                        FittedBox(fit: BoxFit.scaleDown, child: label),
                  ),
                ]),
          ),
        );
      case BottomNavShape.pillCabin:
        // 悬浮药丸舱: selected slides as an enlarged accent
        // pill inside the cabin, icon + name only (the rest
        // are bare icons). pillGeometry keeps it off the
        // neighbour glyph at the first/last cell.
        final (double cabinLeft, double cabinWidth) =
            pillGeometry(spec.param('capsuleWidth', 84));
        // Keep the selected pill inside the cabin even when
        // sideInset is maxed (same cap as the clipper).
        final double cabinInset = math.min(
            spec.param('sideInset', 16),
            math.max(4.0, cellWidth / 2 - 6));
        final double cabinPillLeft = cabinLeft
            .clamp(cabinInset + 2,
                math.max(cabinInset + 2,
                    barWidth - cabinInset - cabinWidth - 2))
            .toDouble();
        return Positioned(
          left: cabinPillLeft,
          top: lift + 30 - spec.param('capsuleHeight', 44) / 2,
          width: cabinWidth,
          height: spec.param('capsuleHeight', 44),
          child: IgnorePointer(
            child: Container(
              decoration: BoxDecoration(
                color: sel,
                borderRadius: BorderRadius.circular(
                    spec.param('cornerRadius', 22)),
                boxShadow: [
                  BoxShadow(
                      color: sel.withAlpha(110),
                      blurRadius: 12,
                      offset: const Offset(0, 4)),
                ],
              ),
              child: Row(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    glyph,
                    SizedBox(width: showLabel ? labelGap + 3 : 0),
                    if (showLabel)
                    Flexible(
                      child: FittedBox(
                        fit: BoxFit.scaleDown,
                        child: Text(item.label,
                            maxLines: 1,
                            style: TextStyle(
                                fontSize: 12,
                                fontWeight: FontWeight.w700,
                                color: onSel)),
                      ),
                    ),
                  ]),
            ),
          ),
        );
      case BottomNavShape.doubleDrawer:
        // 双层抽屉: upper layer carries the selected item
        // big — icon + name centred in the drawer front; the
        // lower small icons + dots stay in the row/face layer.
        return Positioned(
          left: 12,
          right: 12,
          top: lift + 3 - spec.param('upperHeight', 38) / 2,
          height: spec.param('upperHeight', 38),
          child: IgnorePointer(
            child: Center(
              child: Row(mainAxisSize: MainAxisSize.min, children: [
                badgedIcon(27 + iconDelta, sel),
                SizedBox(width: showLabel ? labelGap + 5 : 0),
                if (showLabel)
                Flexible(
                  child: FittedBox(
                    fit: BoxFit.scaleDown,
                    child: Text(item.label,
                        maxLines: 1,
                        style: TextStyle(
                            fontSize: 15,
                            fontWeight: FontWeight.w700,
                            color: sel)),
                  ),
                ),
              ]),
            ),
          ),
        );
      case BottomNavShape.arcDock:
        // 弧形码头: selected disc rides the arc, glowing,
        // label under it on the same arc offset as the row.
        final int arcCount =
            cellWidth > 0 ? (barWidth / cellWidth).round() : 1;
        final double arcPos = cellWidth > 0 ? cx / cellWidth - 0.5 : 0;
        final double arcT = arcCount > 1
            ? ((arcPos - (arcCount - 1) / 2) / ((arcCount - 1) / 2))
                .clamp(-1.0, 1.0)
                .toDouble()
            : 0;
        final double arcDy = (-16 * (1 - arcT * arcT) + 8 * arcT * arcT) *
            spec.param('arcDepth', 34) /
            34;
        final double arcDisc = fitWidth(
            knobCap(spec.param('knobDiameter', 42), 48),
            margin: 4);
        return Positioned(
          left: clampLeft(fitWidth(60)),
          top: lift + 4 + arcDy,
          width: fitWidth(60),
          child: IgnorePointer(
            child: Column(mainAxisSize: MainAxisSize.min, children: [
              Container(
                width: arcDisc,
                height: arcDisc,
                decoration: BoxDecoration(
                  shape: BoxShape.circle,
                  color: sel,
                  boxShadow: [
                    BoxShadow(
                        color: sel.withAlpha(170),
                        blurRadius: 18,
                        spreadRadius: 2,
                        offset: const Offset(0, 2)),
                  ],
                ),
                child: Center(child: glyph),
              ),
              SizedBox(height: showLabel ? labelGap : 0),
              FittedBox(fit: BoxFit.scaleDown, child: label),
            ]),
          ),
        );
      case BottomNavShape.magnetTrack:
        // 磁吸轨道: the slider knob on the track — cx is the
        // animated drag position, so the knob follows the
        // finger and snaps to the cell on release (existing
        // drag-end), label under the track.
        final double knobWidth =
          fitWidth(spec.param('knobWidth', 46), margin: 4);
        return Positioned(
          left: clampLeft(fitWidth(60)),
          top: lift + 2,
          width: fitWidth(60),
          child: IgnorePointer(
            child: Column(mainAxisSize: MainAxisSize.min, children: [
              Container(
                width: knobWidth,
                height: spec.param('knobHeight', 44),
                decoration: BoxDecoration(
                  color: sel,
                  borderRadius: BorderRadius.circular(
                      spec.param('cornerRadius', 22)),
                  boxShadow: [
                    BoxShadow(
                        color: sel.withAlpha(120),
                        blurRadius: 12,
                        offset: const Offset(0, 4)),
                  ],
                ),
                child: Center(child: glyph),
              ),
              SizedBox(height: showLabel ? labelGap + 1 : 0),
              FittedBox(fit: BoxFit.scaleDown, child: label),
            ]),
          ),
        );
      case BottomNavShape.cardFan:
        // 卡片扇: selected card drawn out of the fan — raised
        // above its neighbours and tilted toward its side.
        final int fanCount =
            cellWidth > 0 ? (barWidth / cellWidth).round() : 1;
        final double fanT = fanCount > 1
            ? ((itemIndex - (fanCount - 1) / 2) / ((fanCount - 1) / 2))
                .clamp(-1.0, 1.0)
                .toDouble()
            : 0;
        final double fanCardWidth = math
            .min(cellWidth - 8, spec.param('cardWidth', 52) + 4)
            .clamp(math.min(40.0, spec.param('cardWidth', 52) + 4),
                spec.param('cardWidth', 52) + 4)
            .toDouble();
        return Positioned(
          left: clampLeft(fanCardWidth, 4),
          top: lift + 25 - (spec.param('cardHeight', 54) + 8) / 2,
          width: fanCardWidth,
          height: spec.param('cardHeight', 54) + 8,
          child: IgnorePointer(
            child: Transform.rotate(
              angle: fanT *
                  spec.param('tiltAngle', 8) *
                  math.pi /
                  180,
              child: Container(
                decoration: BoxDecoration(
                  color: refPill.withAlpha(255),
                  borderRadius: BorderRadius.circular(
                      spec.param('cornerRadius', 10) + 1),
                  border: Border.all(color: sel, width: 1.5),
                  boxShadow: [
                    BoxShadow(
                        color: Colors.black.withAlpha(dark ? 130 : 70),
                        blurRadius: 12,
                        offset: const Offset(0, 5)),
                  ],
                ),
                child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      glyph,
                      SizedBox(height: showLabel ? labelGap : 0),
                      Padding(
                        padding:
                            const EdgeInsets.symmetric(horizontal: 3),
                        child: FittedBox(
                            fit: BoxFit.scaleDown, child: label),
                      ),
                    ]),
              ),
            ),
          ),
        );
      case BottomNavShape.waveBuoy:
        // 波浪浮标: selected buoy disc lifted on the crest,
        // label under it; cx animates, so it rides the wave.
        final double buoySize = fitWidth(
            knobCap(spec.param('knobDiameter', 44), 52),
            margin: 4);
        return Positioned(
          left: clampLeft(fitWidth(60)),
          top: lift - 4,
          width: fitWidth(60),
          child: IgnorePointer(
            child: Column(mainAxisSize: MainAxisSize.min, children: [
              Container(
                width: buoySize,
                height: buoySize,
                decoration: BoxDecoration(
                  shape: BoxShape.circle,
                  color: sel,
                  boxShadow: [
                    BoxShadow(
                        color: sel.withAlpha(120),
                        blurRadius: 12,
                        offset: const Offset(0, 4)),
                  ],
                ),
                child: Center(child: glyph),
              ),
              SizedBox(height: showLabel ? labelGap + 1 : 0),
              FittedBox(fit: BoxFit.scaleDown, child: label),
            ]),
          ),
        );
      case BottomNavShape.minimalTicks:
        // 极简刻度: bare selected icon + name over the
        // wallpaper, its long thick tick in the face layer.
        return Positioned(
          left: clampLeft(fitWidth(60)),
          top: lift + 6,
          width: fitWidth(60),
          child: IgnorePointer(
            child: Column(mainAxisSize: MainAxisSize.min, children: [
              badgedIcon(25 + iconDelta, sel),
              SizedBox(height: showLabel ? labelGap : 0),
              FittedBox(fit: BoxFit.scaleDown, child: label),
            ]),
          ),
        );
      case BottomNavShape.capsuleStagger:
        // 错落胶囊串: selected capsule stretched sideways
        // with icon + name, at its staggered height; the
        // rest are icon-only capsules. Width capped inside
        // the neighbour capsules' near edges.
        final double staggerWidth = math
            .min(cellWidth + 14,
                spec.param('capsuleWidth', 58) + 14)
            .clamp(52.0, 92.0)
            .toDouble();
        final (double staggerLeft, double staggerW) =
            pillGeometry(staggerWidth);
        return Positioned(
          left: staggerLeft,
          top: lift +
              7 +
              (itemIndex.isOdd
                  ? spec.param('staggerOffset', 5)
                  : -spec.param('staggerOffset', 5)) -
              (spec.param('capsuleHeight', 42) + 8) / 2 +
              25,
          width: staggerW,
          height: spec.param('capsuleHeight', 42) + 8,
          child: IgnorePointer(
            child: Container(
              decoration: BoxDecoration(
                color: dark ? sel : const Color(0xFF14161A),
                borderRadius: BorderRadius.circular(
                    spec.param('cornerRadius', 21) + 4),
                boxShadow: [
                  BoxShadow(
                      color: Colors.black.withAlpha(85),
                      blurRadius: 12,
                      offset: const Offset(0, 5)),
                ],
              ),
              child: Row(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    glyph,
                    SizedBox(width: showLabel ? labelGap + 3 : 0),
                    if (showLabel)
                    Flexible(
                      child: FittedBox(
                        fit: BoxFit.scaleDown,
                        child: Text(item.label,
                            maxLines: 1,
                            style: TextStyle(
                                fontSize: 11.5,
                                fontWeight: FontWeight.w700,
                                color: dark ? onSel : Colors.white)),
                      ),
                    ),
                  ]),
            ),
          ),
        );
      case BottomNavShape.conveyor:
      case BottomNavShape.paperPlane:
      case BottomNavShape.droplet:
      case BottomNavShape.vinyl:
      case BottomNavShape.trampoline:
      case BottomNavShape.maglev:
      case BottomNavShape.scroll:
      case BottomNavShape.orbit:
      case BottomNavShape.piano:
      case BottomNavShape.ferris:
      case BottomNavShape.lighthouse:
      case BottomNavShape.foldScreen:
        // Dynamic scene morphologies: shared layout/painter
        // (bottom_nav_scene.dart) — glyph and label are
        // placed at the layout's exact centres (disc kinds
        // glyph == disc centre; group kinds group centred),
        // settle animation keyed by the selected item so
        // the plane flies / record spins / ball bounces /
        // cabin rises / beam sweeps on every switch, and
        // cx follows the drag between cells.
        final int count =
            cellWidth > 0 ? (barWidth / cellWidth).round() : 1;
        final double selPos =
            cellWidth > 0 ? cx / cellWidth - 0.5 : itemIndex.toDouble();
        final Color sceneGlyph = switch (shape) {
          BottomNavShape.paperPlane => selFg,
          BottomNavShape.scroll => const Color(0xFF6B4E2E),
          BottomNavShape.lighthouse => const Color(0xFF22252B),
          _ => onSel,
        };
        final Color sceneLabel = switch (shape) {
          BottomNavShape.paperPlane ||
          BottomNavShape.vinyl ||
          BottomNavShape.trampoline ||
          BottomNavShape.orbit =>
            sel,
          BottomNavShape.scroll => const Color(0xFF6B4E2E),
          BottomNavShape.lighthouse => const Color(0xFF22252B),
          _ => onSel,
        };
        return Positioned.fill(
          child: IgnorePointer(
            child: TweenAnimationBuilder<double>(
              // Preset id in the key (same as the under
              // layer): a same-cell preset switch replays
              // the settle instead of showing it finished.
              key: ValueKey<String>(_dragging
                  ? 'scene-drag'
                  : 'scene-${item.token}-'
                      '${bottomNavStyleController.effectiveDef.value.id}'),
              tween: Tween<double>(begin: 0, end: 1),
              duration: Duration(
                  milliseconds: _dragging ? 0 : 650),
              curve: Curves.easeOutCubic,
              builder: (BuildContext context, double anim, Widget? _) {
                final BottomNavSceneLayout layout =
                    bottomNavSceneLayout(
                  shape: shape,
                  params: spec.params,
                  cx: cx,
                  lift: lift,
                  cellWidth: cellWidth,
                  barWidth: barWidth,
                  anim: _dragging ? 1 : anim,
                );
                Widget centred(Offset centre, Widget child,
                        {double width = 72}) =>
                    Positioned(
                      left: centre.dx - width / 2,
                      top: centre.dy - 16,
                      width: width,
                      height: 32,
                      child: Center(child: child),
                    );
                return Stack(clipBehavior: Clip.none, children: [
                  Positioned.fill(
                    child: CustomPaint(
                      painter: BottomNavScenePainter(
                        shape: shape,
                        params: spec.params,
                        selectedPos: selPos,
                        itemCount: count,
                        lift: lift,
                        barHeight: spec.barHeight,
                        layer: 'over',
                        sel: sel,
                        face: refPill,
                        dark: dark,
                        glassAlpha: useGlass
                            ? 1 -
                                0.35 *
                                    (uiConfig.value.glassTranslucency /
                                            100)
                                        .clamp(0.0, 1.0)
                            : 1,
                        anim: _dragging ? 1 : anim,
                      ),
                    ),
                  ),
                  if (layout.horizontal)
                    centred(
                      layout.contentCenter,
                      Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            badgedIcon(23 + iconDelta, sceneGlyph),
                            SizedBox(
                                width: showLabel ? labelGap + 3 : 0),
                            if (showLabel)
                              Flexible(
                                child: FittedBox(
                                  fit: BoxFit.scaleDown,
                                  child: Text(item.label,
                                      maxLines: 1,
                                      style: TextStyle(
                                          fontSize: 11.5,
                                          fontWeight: FontWeight.w700,
                                          color: sceneLabel)),
                                ),
                              ),
                          ]),
                      width: layout.adornment.width,
                    )
                  else ...[
                    centred(layout.glyphCenter,
                        badgedIcon(23 + iconDelta, sceneGlyph)),
                    if (showLabel && layout.labelCenter != null)
                      centred(
                        layout.labelCenter!,
                        FittedBox(
                          fit: BoxFit.scaleDown,
                          child: Text(item.label,
                              maxLines: 1,
                              style: TextStyle(
                                  fontSize: 11,
                                  fontWeight: FontWeight.w600,
                                  color: sceneLabel)),
                        ),
                        width: 64,
                      ),
                  ],
                ]);
              },
            ),
          ),
        );
      default:
        // capsule / island never reach the shaped bar;
        // sideDock renders in its own builder.
        return const SizedBox.shrink();
    }
  }

  /// 分离按钮: no shared capsule — every item is its own circle
  /// (selected = accent-tinted, the rest = the bar surface),
  /// solid, with no shared pill; a horizontal drag still moves
  /// the highlight circle-to-circle and switches on release,
  /// like every other preset. The row floats exactly
  /// where the capsule floated; the host's hide logic is untouched.
  /// The diameter is derived from the row width (six circles + 6dp
  /// gaps fill the bar exactly) so width == height — a true circle
  /// — on any screen width.
  Widget _buildSeparateButtons(
    List<B11NavItem> items,
    bool dark,
    Color surface,
    Color accent,
    Color unselected,
    double barHeight,
  ) {
    final cfg = uiConfig.value;
    final bool glassOn = cfg.glassEnabled;
    final double sepBlur = (cfg.glassBlur * 0.9).clamp(0.0, 100.0);
    final double sepT = cfg.glassTranslucency;
    final double sepAlpha =
        GlassParams.alphaAt(GlassParams.chromeFullAlpha, sepT);
    final int selected = _selectedIndex(items);
    // While dragging (or waiting for a drag-settle) the highlight
    // follows the finger, not the stale snapshot selection.
    final String effToken = (_dragging || _settleIndex != null) &&
            items.isNotEmpty
        ? items[_pillTarget.round().clamp(0, items.length - 1)].token
        : _effectiveToken;
    if (!_dragging && selected >= 0) {
      // Cache only (no setState), like the pill builder: the
      // drag-start position for the next bar drag.
      _pillCurrent = selected.toDouble();
    }
    return LayoutBuilder(
      builder: (BuildContext context, BoxConstraints constraints) {
        final double maxW = constraints.maxWidth;
        // Diameter from the actual visible count (the old /6
        // overflowed the row when a seventh item was shown and
        // shrank the circles when items were hidden).
        final BottomNavStyleSpec spec =
            bottomNavStyleController.effectiveSpec;
        final double circleGap = spec.param('circleGap', 6);
        final double diameter = maxW.isFinite
            ? ((maxW - (items.length - 1) * circleGap) /
                    items.length)
                .clamp(
                    24.0,
                    math.max(
                        24.0,
                        math.min(barHeight,
                            spec.param('circleDiameterMax', 64))))
                .toDouble()
            : barHeight;
        final Widget row = Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: [
            for (int i = 0; i < items.length; i++) ...[
              if (i > 0) SizedBox(width: circleGap),
              GestureDetector(
                behavior: HitTestBehavior.opaque,
                onTap: () => widget.onTap(items[i]),
                onLongPress: () => widget.onLongPress(items[i]),
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    shape: BoxShape.circle,
                    boxShadow: glassOn ? glassSoftShadow(dark) : const [],
                  ),
                  child: _glassCircle(
                  glassOn: glassOn,
                  blur: sepBlur,
                  dispersion: cfg.glassDispersion,
                  child: Container(
                  width: diameter,
                  height: diameter,
                  decoration: BoxDecoration(
                    // Selected and unselected circles share one
                    // face alpha (theme barOpacity, else the
                    // translucency formula) while glass is on —
                    // the selected circle used to stay a solid
                    // block over the blur, ignoring the slider.
                    // Glass off: both solid, barOpacity included.
                    // Reference selection lens, same vertical
                    // gradient as the capsule pill (lit top,
                    // deeper foot) — not a flat grey-blue disc.
                    gradient: glassOn && items[i].token == effToken
                        ? LinearGradient(
                            begin: Alignment.topCenter,
                            end: Alignment.bottomCenter,
                            colors: <Color>[
                              Color.lerp(
                                  (dark
                                          ? const Color(0xFF66788F)
                                          : const Color(0xFFD8DEE8))
                                      .withValues(
                                          alpha: GlassParams.alphaAt(
                                              GlassParams.selectedFullAlpha,
                                              sepT)),
                                  Colors.white,
                                  dark ? 0.10 : 0.35)!,
                              (dark
                                      ? const Color(0xFF66788F)
                                      : const Color(0xFFD8DEE8))
                                  .withValues(
                                      alpha: GlassParams.alphaAt(
                                          GlassParams.selectedFullAlpha,
                                          sepT)),
                              Color.lerp(
                                  (dark
                                          ? const Color(0xFF66788F)
                                          : const Color(0xFFD8DEE8))
                                      .withValues(
                                          alpha: GlassParams.alphaAt(
                                              GlassParams.selectedFullAlpha,
                                              sepT)),
                                  Colors.black,
                                  dark ? 0.08 : 0.06)!,
                            ],
                          )
                        : null,
                    color: glassOn && items[i].token == effToken
                        ? null
                        : items[i].token == effToken
                            // Grey-blue selection lens, glass
                            // on or off (reference).
                            ? (dark
                                ? const Color(0xFF66788F)
                                : const Color(0xFFD8DEE8))
                            : (glassOn
                                ? Color.lerp(
                                        surface,
                                        dark
                                            ? const Color(0xFF2C3E55)
                                            : const Color(0xFFDCE9F7),
                                        dark ? 0.55 : 0.88)!
                                    .withValues(
                                        alpha: _safeOpacity(sepAlpha))
                                : surface),
                    shape: BoxShape.circle,
                    border: Border.all(
                      // Bright rim like the capsule/drag lens
                      // while glass is on; historical faint rim
                      // on the solid face.
                      color: Colors.white
                          .withAlpha(glassOn ? (dark ? 110 : 170) : 36),
                      width: 1,
                    ),
                  ),
                  child: Center(
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Stack(
                          clipBehavior: Clip.none,
                          children: [
                            Icon(
                              uiStyleTabIcon(items[i].token, uiStyle.value,
                                  selected:
                                      items[i].token == effToken || glassOn,
                                  currentFilled: glassOn),
                              // Follows spec.iconSize; the
                              // per-skin offset keeps the
                              // shipped default (22) at the
                              // historical 23/22/20 sizes.
                              size: spec.iconSize +
                                  switch (uiStyle.value) {
                                    UiStyle.ios => 1.0,
                                    UiStyle.harmony ||
                                    UiStyle.material =>
                                      0.0,
                                    UiStyle.current => -2.0,
                                  },
                              color: glassOn
                                  ? (items[i].token == effToken
                                      ? (dark
                                          ? const Color(0xFF409CFF)
                                          : const Color(0xFF0A84FF))
                                      : (dark ? Colors.white : Colors.black))
                                  : items[i].token == effToken
                                      ? accent
                                      : unselected,
                            ),
                            if (items[i].badgeCount > 0)
                              Positioned(
                                right: -6,
                                top: -4,
                                child: Container(
                                  padding: const EdgeInsets.symmetric(
                                    horizontal: 4,
                                    vertical: 1,
                                  ),
                                  decoration: BoxDecoration(
                                    color: Colors.red,
                                    borderRadius: BorderRadius.circular(8),
                                  ),
                                  child: Text(
                                    items[i].badgeCount > 99
                                        ? '99+'
                                        : items[i].badgeCount.toString(),
                                    style: const TextStyle(
                                      fontSize: 9,
                                      color: Colors.white,
                                    ),
                                  ),
                                ),
                              ),
                          ],
                        ),
                        if (spec.labelMode ==
                                BottomNavLabelMode.all ||
                            (spec.labelMode ==
                                    BottomNavLabelMode
                                        .selectedOnly &&
                                items[i].token == effToken)) ...[
                          SizedBox(
                              height: spec.param('labelGap', 2)),
                          Text(
                            items[i].label,
                          style: TextStyle(
                            fontSize: 10,
                            // Reference label weights, as on the
                            // capsule presets.
                            fontWeight: glassOn
                                ? (items[i].token == effToken
                                    ? FontWeight.w600
                                    : FontWeight.w500)
                                : FontWeight.normal,
                              color: glassOn
                                  ? (items[i].token == effToken
                                      ? (dark
                                          ? const Color(0xFF409CFF)
                                          : const Color(0xFF0A84FF))
                                      : (dark
                                          ? Colors.white
                                          : Colors.black))
                                  : items[i].token == effToken
                                      ? accent
                                      : unselected,
                            ),
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                          ),
                        ],
                      ],
                    ),
                  ),
                  ),
                  ),
                ),
              ),
            ],
            ],
          );
        // Drag lens, same texture as the capsule presets: while
        // the finger drags, a liquid-glass circle rides over the
        // icons (backdrop blur smears what is under it, bright
        // rim, slight stretch mid-cell) and vanishes on release.
        // Geometry stays the preset's own circle pitch.
        final double rowWidth =
            items.length * diameter +
                (items.length - 1) * circleGap;
        final double rowLeft =
            maxW.isFinite ? (maxW - rowWidth) / 2 : 0.0;
        return GestureDetector(
          behavior: HitTestBehavior.opaque,
          onHorizontalDragStart: (DragStartDetails details) =>
              _onBarDragStart(details,
                  selected: selected,
                  cellWidth: diameter + circleGap,
                  itemCount: items.length),
          onHorizontalDragUpdate: (DragUpdateDetails details) =>
              _onBarDragUpdate(
                      details, diameter + circleGap, items.length),
          onHorizontalDragEnd: (DragEndDetails details) =>
              _onBarDragEnd(items, selected),
          onHorizontalDragCancel: () => _onBarDragCancel(selected),
          child: Stack(
            clipBehavior: Clip.none,
            children: <Widget>[
              row,
              if (_dragging && glassOn)
                TweenAnimationBuilder<double>(
                  tween: Tween<double>(end: _pillTarget),
                  duration: Duration.zero,
                  builder: (BuildContext context, double pillIndex,
                      Widget? _) {
                    final double frac =
                        pillIndex - pillIndex.floorToDouble();
                    final double stretch =
                        1 + 0.10 * (frac * (1 - frac) * 4);
                    return Positioned(
                      left: rowLeft + pillIndex * (diameter + circleGap),
                      top: 0,
                      width: diameter,
                      height: diameter,
                      child: IgnorePointer(
                        child: Transform.scale(
                          scaleX: stretch,
                          scaleY: 2 - stretch > 1.04
                              ? 1.04
                              : 2 - stretch,
                          child: DecoratedBox(
                            decoration: BoxDecoration(
                              shape: BoxShape.circle,
                              boxShadow: <BoxShadow>[
                                BoxShadow(
                                  color: Colors.black
                                      .withAlpha(dark ? 70 : 28),
                                  offset: const Offset(0, 4),
                                  blurRadius: 16,
                                ),
                              ],
                            ),
                            child: ClipOval(
                              // No backdrop filter over icons.
                              child: Container(
                                  decoration: BoxDecoration(
                                    shape: BoxShape.circle,
                                    gradient: LinearGradient(
                                      begin: Alignment.topCenter,
                                      end: Alignment.bottomCenter,
                                      colors: <Color>[
                                        Colors.white.withAlpha(
                                            dark ? 56 : 96),
                                        Colors.white.withAlpha(
                                            dark ? 18 : 36),
                                        accent.withAlpha(
                                            dark ? 40 : 30),
                                      ],
                                      stops: const <double>[
                                        0.0,
                                        0.55,
                                        1.0
                                      ],
                                    ),
                                    border: Border.all(
                                      color: Colors.white.withAlpha(
                                          dark ? 110 : 170),
                                      width: 1,
                                    ),
                                  ),
                              ),
                            ),
                          ),
                        ),
                      ),
                    );
                  },
                ),
            ],
          ),
        );
      },
    );
  }

  /// 分体导航's standalone quick action: a circle in the bar
  /// surface with the search icon in the accent colour. Same size
  /// family as the capsule (8dp smaller than the bar height).
  Widget _buildQuickAction(
    bool dark,
    Color surface,
    Color accent,
    double barHeight,
  ) {
    final double size = bottomNavStyleController.effectiveSpec
        .param('quickActionSize', barHeight - 8);
    final cfg = uiConfig.value;
    final double t = cfg.glassTranslucency;
    final double alpha =
        GlassParams.alphaAt(GlassParams.chromeFullAlpha, t);
    final bool ios = uiStyle.value == UiStyle.ios;
    final bool glassOn = cfg.glassEnabled;
    // Search circle beside the capsule: with glass on it takes
    // the reference pale-blue glass face in every skin (same
    // formula as the capsule/separate circles), so the separated
    // pair reads as one set; glass off keeps the iOS white /
    // historical solid face.
    final Color face = glassOn
        ? Color.lerp(surface,
            dark ? const Color(0xFF2C3E55) : const Color(0xFFDCE9F7),
            dark ? 0.55 : 0.88)!
        : ios && !dark
            ? Color.lerp(surface, Colors.white, 0.88)!
            : surface;
    return GestureDetector(
      behavior: HitTestBehavior.opaque,
      onTap: widget.onQuickAction,
      // Shadow outside _glassCircle's ClipOval, which would
      // clip a shadow painted by the circle itself.
      child: DecoratedBox(
        decoration: BoxDecoration(
          shape: BoxShape.circle,
          boxShadow: glassOn
              ? glassSoftShadow(dark)
              : dark
                  ? [
                      BoxShadow(
                        color: Colors.black.withAlpha(64),
                        blurRadius: 24,
                        offset: const Offset(0, 6),
                      ),
                    ]
                  : ios
                      ? glassSoftShadow(false)
                      : const [],
        ),
        child: _glassCircle(
        glassOn: cfg.glassEnabled,
        blur: (cfg.glassBlur * 0.9).clamp(0.0, 100.0),
        dispersion: cfg.glassDispersion,
        child: Container(
        width: size,
        height: size,
        decoration: BoxDecoration(
          color: glassOn
              ? face.withValues(
                  alpha: _safeOpacity(alpha))
              : face,
          shape: BoxShape.circle,
          border: Border.all(
            color: Colors.white.withAlpha(
                glassOn ? (dark ? 110 : 170) : ios ? (dark ? 64 : 110) : 36),
            width: 1,
          ),
        ),
        child: Icon(
          uiStyleTabIcon('search', uiStyle.value,
              selected: uiStyle.value == UiStyle.harmony || glassOn,
              currentFilled: glassOn),
          size: uiStyle.value == UiStyle.ios ? 26 : 24,
          // Reference filled blue glyph while glass is on.
          color: glassOn
              ? (dark ? const Color(0xFF409CFF) : const Color(0xFF0A84FF))
              : accent,
        ),
        ),
        ),
      ),
    );
  }

  /// Frosted circle wrapper for 分离按钮 / 分体搜索钮: backdrop
  /// blur + optional dispersion fringe when the liquid-glass
  /// switch is on; the plain solid circle when off.
  Widget _glassCircle({
    required bool glassOn,
    required double blur,
    required bool dispersion,
    required Widget child,
  }) {
    if (!glassOn) return child;
    return ClipOval(
      child: Stack(
        children: [
          Positioned.fill(
            child: BackdropFilter(
              filter: ImageFilter.blur(sigmaX: blur, sigmaY: blur),
              child: const SizedBox.expand(),
            ),
          ),
          child,
            if (dispersion)
              Positioned.fill(
                child: IgnorePointer(
                  child: Container(
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      border: Border.all(
                        color: const Color(0xFFE8FFFF).withAlpha(64),
                        width: 1,
                      ),
                    ),
                  ),
                ),
              ),
        ],
      ),
    );
  }

  /// Top-edge highlight + dispersion fringe (native Highlight.Default
  /// approximation). The gradient is a static rim: white fading down
  /// from the top edge, with a faint cyan top / magenta bottom split
  /// when dispersion is on. Painted above the tint, below the icons.
  Widget _buildHighlight() {
    final bool dispersion = uiConfig.value.glassDispersion;
    // A bright top rim only — light catching the capsule's top edge.
    // (A shaded lower edge was tried for thickness and removed: it
    // grayed the lower half of the bar and made the glass look
    // dirty. Depth comes from the drop shadow, not from darkening
    // the glass itself.)
    // iOS/M3 chrome keeps a subtler sheen; dispersion fringe still
    // follows the user switch in every skin.
    final bool subtleChrome = uiStyle.value == UiStyle.ios ||
        uiStyle.value == UiStyle.material;
    final bool dark = widget.darkOverride ?? widget.screen.darkMode;
    final double topAlpha = subtleChrome
        ? 0.12
        : dark
            ? 0.22
            : 0.34;
    return Container(
      decoration: BoxDecoration(
        borderRadius: widget.edgeToEdge
            ? (bottomNavStyleController.effective.value ==
                        BottomNavStyle.simple ||
                    bottomNavStyleController.effective.value ==
                        BottomNavStyle.flat
                ? BorderRadius.vertical(
                    top: Radius.circular(bottomNavStyleController
                        .effectiveSpec
                        .param('cornerRadius', 0)))
                : BorderRadius.zero)
            : BorderRadius.circular(bottomNavStyleController
                .effectiveSpec
                .param('cornerRadius',
                    bottomNavStyleController
                            .effectiveSpec.barHeight /
                        2)),
        border: Border.all(
          // iOS white glass carries the fine bright highlight
          // edge; other skins keep the historical faint rim.
          color: Colors.white.withAlpha(
            uiStyle.value == UiStyle.ios ? (dark ? 64 : 110) : 36,
          ),
          width: 1,
        ),
        gradient: LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          // The fade-out stop must be white at alpha 0, NOT
          // Colors.transparent: transparent is black with alpha
          // 0, and the gradient's RGB interpolation toward black
          // darkened the fade zone into a gray band across the
          // bar's upper middle (user-reported on every page).
          colors: dispersion
              ? [
                  const Color(0xFFE8FFFF).withAlpha(48),
                  Colors.white.withAlpha((topAlpha * 255).round()),
                  Colors.white.withAlpha(0),
                  const Color(0xFFFFE8F0).withAlpha(20),
                ]
              : [
                  Colors.white.withAlpha((topAlpha * 255).round()),
                  Colors.white.withAlpha(0),
                ],
          stops: dispersion
              ? const [0.0, 0.18, 0.45, 1.0]
              : const [0.0, 0.45],
        ),
      ),
    );
  }
}

/// Shell-level host for [GlassBottomBar]: keeps the bar resident
/// across top-level page switches (it lives in MaterialApp's builder,
/// above the root Navigator, so a page swap never unmounts it) and
/// hides it while the user scrolls down through content; scrolling
/// back up brings it back. The bar renders on the main section
/// routes only (home, lab, the settings family); player, detail and
/// other full-screen routes keep the screen to themselves.
///
/// Items, selection and glass parameters come from the same host
/// snapshot the home page uses (B11HostApi.getHomeShell), and taps
/// take the same host path the home page's bar took
/// (openBottomBarItem), so behavior is unchanged — only the bar's
/// owner moved.
class ShellGlassBarHost extends StatefulWidget {
  const ShellGlassBarHost({
    super.key,
    required this.routeListenable,
    required this.modalListenable,
    required this.child,
  });

  /// The shell's current top-level route (main.dart's shellRoute).
  final ValueListenable<String> routeListenable;

  /// Depth of modal routes (sheets/dialogs/menus) on the root
  /// navigator (main.dart's shellModalDepth). The bar lives above
  /// the navigator, so it must step aside while a modal is up —
  /// otherwise it covers the sheet's lower rows and stays bright
  /// over the scrim.
  final ValueListenable<int> modalListenable;
  final Widget child;

  @override
  State<ShellGlassBarHost> createState() => _ShellGlassBarHostState();
}

class _ShellGlassBarHostState extends State<ShellGlassBarHost>
    with TickerProviderStateMixin {
  final B11HostApi _api = B11HostApi();
  B11HomeScreen? _screen;
  bool _hidden = false;
  bool _modal = false;
  String _route = '/';
  String _themeId = '';

  /// Identity of the last theme declaration handed to
  /// [BottomNavStyleController.applyTheme] (structure id +
  /// declared style, deliberately without the merged record
  /// id). Record-list changes that do not move it — editing
  /// some other theme, or changing only colours, which swaps
  /// the record/materialized source under the same structure —
  /// must not re-apply the declaration and clear a manual bar
  /// pick made since.
  String _barStyleKey = '';

  /// Tab-switch slide (upstream 2b3059f5a9 animateTabSwitch, Flutter
  /// side): on a real bottom-bar tab switch the page content slides
  /// 32dp in from the switch direction and fades 0.4→1 over 200ms
  /// (DecelerateInterpolator). Only the page slides — the bar is a
  /// sibling in this Stack, not inside the animated child. The
  /// controller starts at 1 (no slide on first paint) and restarts
  /// from 0 on every switch, so rapid taps cancel the in-flight
  /// slide instead of stacking one; initial load and rotation
  /// restores never fire _onRouteChanged, so they never animate.
  /// _showRoute's zero-duration instant switch is untouched.
  late final AnimationController _tabSwitchController;
  late final Animation<double> _tabSwitchAnimation;
  double _tabSlideDir = 1;

  /// Horizontal stow progress (upstream 926aa14952, Flutter side):
  /// 0 = the whole bar expanded, 1 = shrunk sideways into the
  /// bottom-right fold-restore button. Scroll-folding stows and
  /// expanding unstows over 260ms decelerate, reversing from the
  /// current progress mid-flight; the bar no longer slides down
  /// off screen for a scroll fold (only a modal still slides it
  /// away, like upstream's immersive path).
  late final AnimationController _stowController;

  @override
  void initState() {
    super.initState();
    _tabSwitchController = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 200),
      value: 1.0,
    );
    _tabSwitchAnimation = CurvedAnimation(
      parent: _tabSwitchController,
      curve: Curves.decelerate,
    );
    _stowController = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 260),
      value: 0.0,
    );
    _route = widget.routeListenable.value;
    widget.routeListenable.addListener(_onRouteChanged);
    _modal = widget.modalListenable.value > 0;
    widget.modalListenable.addListener(_onModalChanged);
    _themeId = homeThemeId.value;
    homeThemeId.addListener(_onThemeChanged);
    // A default-structure merged record carries its bar settings
    // on the record, not on a home entry (see merged_theme.dart):
    // applying, editing or deleting it must repaint the bar even
    // though homeThemeId stays ''.
    mergedThemeId.addListener(_onThemeChanged);
    mergedUserThemes.addListener(_onThemeChanged);
    // The theme active at startup may already declare a navigation
    // style; apply it before the first bar paints (main() awaited
    // loadBottomNavStyle, so the manual pick is loaded too).
    // Before the effective/uiConfig listeners below: applyTheme
    // notifies effective, and _onStyleChanged setStates — that
    // must not fire synchronously inside initState.
    _applyBarStyle();
    bottomNavStyleController.effective.addListener(_onStyleChanged);
    // Code-edited preset parameters keep the same kind: the
    // definition notifier is what restyles the bar then.
    bottomNavStyleController.effectiveDef.addListener(_onStyleChanged);
    uiConfig.addListener(_onStyleChanged);
    // 光影活主题： repaint the bar in the poster's colours.
    liveThemeEnabled.addListener(_onStyleChanged);
    livePalette.addListener(_onStyleChanged);
    _load();
  }

  @override
  void dispose() {
    _tabSwitchController.dispose();
    _stowController.dispose();
    widget.routeListenable.removeListener(_onRouteChanged);
    widget.modalListenable.removeListener(_onModalChanged);
    homeThemeId.removeListener(_onThemeChanged);
    mergedThemeId.removeListener(_onThemeChanged);
    mergedUserThemes.removeListener(_onThemeChanged);
    bottomNavStyleController.effective.removeListener(_onStyleChanged);
    bottomNavStyleController.effectiveDef
        .removeListener(_onStyleChanged);
    uiConfig.removeListener(_onStyleChanged);
    liveThemeEnabled.removeListener(_onStyleChanged);
    livePalette.removeListener(_onStyleChanged);
    super.dispose();
  }

  void _onStyleChanged() {
    if (!mounted) return;
    // Style switch mid-stow: settle instantly, like upstream's
    // glass/plain form switch (the animation's reference changed).
    _snapStow();
    setState(() {});
  }

  /// Runs the stow/unstow animation toward the logical fold state
  /// from the current progress, duration scaled by the remaining
  /// distance (upstream startNavStowAnimation, 260ms decelerate,
  /// 80ms floor).
  void _animateStow() {
    final double target = _hidden ? 1.0 : 0.0;
    final double diff = (target - _stowController.value).abs();
    if (diff == 0) return;
    int ms = (260 * diff).round();
    if (ms < 80) ms = 80;
    _stowController.animateTo(
      target,
      duration: Duration(milliseconds: ms),
      curve: Curves.decelerate,
    );
  }

  /// Settles the stow progress instantly at the logical fold state
  /// (form switch, modal stepping in mid-animation).
  void _snapStow() {
    _stowController.stop();
    _stowController.value = _hidden ? 1.0 : 0.0;
  }

  void _setHidden(bool hidden) {
    if (_hidden == hidden) return;
    setState(() => _hidden = hidden);
    _syncFolded();
    _animateStow();
  }

  void _onModalChanged() {
    if (!mounted) return;
    setState(() => _modal = widget.modalListenable.value > 0);
    // A modal stepping in mid-stow settles the bar instantly
    // (upstream: fold state changed by immersive entry cancels
    // the animation and lands on the logical state); the modal
    // slide below then takes an expanded bar down as before.
    if (_modal) _snapStow();
    _syncFolded();
  }

  /// Publishes the scroll-folded state for the home page's
  /// back-to-top FAB (see [shellBarFolded]).
  void _syncFolded() {
    final bool folded = _barRoute && _hidden && !_modal;
    if (shellBarFolded.value != folded) shellBarFolded.value = folded;
  }

  /// The entry the bar styles itself from: the active home
  /// structure's, or — on the built-in home under a
  /// default-structure merged record — the record's own palette
  /// and bar component settings. Resolution reads stored theme
  /// records (dual palettes included); any failure there must
  /// degrade to the plain catalog entry, never throw inside the
  /// shell's build and take every screen's bar down with it.
  HomeThemeEntry _barEntry() {
    try {
      return _barEntryResolved();
    } catch (_) {
      return homeThemeEntry(_themeId);
    }
  }

  HomeThemeEntry _barEntryResolved() {
    if (_themeId.isEmpty) {
      final HomeThemeEntry? recordEntry = activeDefaultStructureEntry();
      if (recordEntry != null) return recordEntry;
    }
    final HomeThemeEntry entry = homeThemeEntry(_themeId);
    // A dual-palette record on a template structure: the
    // materialized source's meta (and so this entry) only carries
    // the light set, so in system dark the bar would stay light
    // while the rest of the app went dark. Override tint/accent/
    // dark from the record's active set; geometry and the declared
    // style still come from the entry.
    for (final MergedThemeRecord record in mergedUserThemes.value) {
      if (record.id != mergedThemeId.value ||
          record.structureSourceId != _themeId ||
          _themeId.isEmpty) {
        continue;
      }
      final MergedPalette palette = activePaletteOf(record.params);
      final Color? tint = mergedHexColor(palette.background);
      if (tint == null) return entry;
      return HomeThemeEntry(
        id: entry.id,
        name: entry.name,
        tag: entry.tag,
        description: entry.description,
        colors: entry.colors,
        dark: tint.computeLuminance() < 0.18,
        barTint: tint,
        barAccent: mergedHexColor(palette.accent) ?? entry.barAccent,
        barOpacity: entry.barOpacity,
        barFloating: entry.barFloating,
        barStyle: entry.barStyle,
        barStyleId: entry.barStyleId,
      );
    }
    return entry;
  }

  /// The declaration identity for the live theme: its structure
  /// plus the declared style. A user record contributes its
  /// structure ref, not its record id or materialized source
  /// id — both change on a colour-only edit/switch, and keying
  /// on them topped the manual pick for a palette change. A
  /// palette-only merged entry likewise keeps the home
  /// structure, so it never re-declares.
  String _declarationKey(String? declaredId) {
    String structure = _themeId;
    for (final MergedThemeRecord record in mergedUserThemes.value) {
      if (record.id != mergedThemeId.value) continue;
      final bool live = record.structureSourceId == _themeId ||
          record.params.structureId == _themeId ||
          (record.structureSourceId.isEmpty && _themeId.isEmpty);
      if (live) structure = record.params.structureId;
      break;
    }
    return '$structure|${declaredId ?? ''}';
  }

  void _applyBarStyle() {
    final String? declared = _barEntry().declaredBarId;
    final String key = _declarationKey(declared);
    if (key == _barStyleKey) return;
    _barStyleKey = key;
    // A declaring theme overrides the manual pick; a
    // non-declaring theme leaves it alone (see
    // bottom_nav_style.dart for the priority rule).
    bottomNavStyleController.applyTheme(declared, key);
  }

  void _onThemeChanged() {
    if (!mounted) return;
    _themeId = homeThemeId.value;
    _applyBarStyle();
    _snapStow();
    setState(() {});
  }

  void _onRouteChanged() {
    if (!mounted) return;
    final String oldRoute = _route;
    final String newRoute = widget.routeListenable.value;
    setState(() {
      _route = newRoute;
      _hidden = false;
    });
    _syncFolded();
    // A tab switch brings a stowed bar back by unstowing it
    // sideways (upstream: show with progress > 0 expands).
    _animateStow();
    _maybeAnimateTabSwitch(oldRoute, newRoute);
    _load();
  }

  /// Bottom-bar tab token for a route, or null when the route is not
  /// a tab destination (category, search, history, detail, ...):
  /// only tab-to-tab switches slide. '/profile' is the following
  /// tab's destination (upstream b5414850); the bar hides there, but
  /// the switch into it is still a tab switch.
  static String? _tabTokenForRoute(String route) {
    if (route == '/home') return 'vod';
    if (route == '/drama-theater') return 'drama';
    if (route == '/following' || route == '/keep' || route == '/profile') {
      return 'following';
    }
    if (route == '/lab') return 'local_source';
    if (route.startsWith('/settings')) return 'setting';
    return null;
  }

  /// Starts the tab-switch slide when both routes are tab
  /// destinations at different bar positions. Direction comes from
  /// the snapshot's own nav-item order (the bar's visual order),
  /// never a hardcoded list; a missing snapshot or token skips the
  /// animation instead of sliding the wrong way.
  void _maybeAnimateTabSwitch(String oldRoute, String newRoute) {
    final String? oldToken = _tabTokenForRoute(oldRoute);
    final String? newToken = _tabTokenForRoute(newRoute);
    if (oldToken == null || newToken == null || oldToken == newToken) return;
    final List<B11NavItem> items = _screen?.navItems
            .where((B11NavItem item) => item.visible)
            .toList() ??
        <B11NavItem>[];
    final int oldIndex =
        items.indexWhere((B11NavItem item) => item.token == oldToken);
    final int newIndex =
        items.indexWhere((B11NavItem item) => item.token == newToken);
    if (oldIndex < 0 || newIndex < 0 || oldIndex == newIndex) return;
    _tabSlideDir = newIndex > oldIndex ? 1 : -1;
    // Restart from 0: cancels any in-flight slide (rapid taps).
    _tabSwitchController.forward(from: 0.0);
  }

  Future<void> _load() async {
    try {
      final B11HomeScreen screen = await _api.getHomeShell();
      if (mounted) setState(() => _screen = screen);
    } catch (_) {
      // Host not answering (native-home fallback): keep the last
      // snapshot; the bar simply stays as it was.
    }
  }

  bool get _barRoute =>
      _route == '/home' ||
      _route == '/lab' ||
      _route == '/keep' ||
      _route.startsWith('/settings');

  bool _onScroll(ScrollNotification notification) {
    if (notification is ScrollUpdateNotification &&
        notification.depth == 0 &&
        notification.metrics.axis == Axis.vertical) {
      final double delta = notification.scrollDelta ?? 0;
      if (delta > 3 && !_hidden) {
        _setHidden(true);
      } else if (delta < -3 && _hidden) {
        _setHidden(false);
      }
    }
    return false;
  }

  void _onTap(B11NavItem item) {
    // On the home page itself, 'vod' is the current section (the
    // home page's bar treated it as a no-op); from anywhere else it
    // goes through the host like every other item.
    if (item.token == 'vod' && _route == '/home') return;
    unawaited(_api.openBottomBarItem(item.token));
    // A page switch reloads the snapshot through the route listener;
    // when the route does not change (a home tab switch), refresh
    // the selection shortly after instead.
    Future<void>.delayed(const Duration(milliseconds: 400), _load);
    Future<void>.delayed(const Duration(milliseconds: 1000), _load);
  }

  void _onLongPress(B11NavItem item) {
    unawaited(_api.longPressBottomBarItem(item.token));
  }

  @override
  Widget build(BuildContext context) {
    final B11HomeScreen? screen = _screen;
    final bool show = _barRoute && screen != null;
    final HomeThemeEntry entry = _barEntry();
    // The snapshot always reports 'vod' as the selection (it
    // describes the home screen); on the other shell routes the
    // bar must highlight the section the route belongs to.
    final String routeToken = _route == '/lab'
        ? 'local_source'
        : (_route == '/keep' || _route == '/following')
            ? 'following'
            : _route.startsWith('/settings')
                ? 'setting'
                : 'vod';
    // Theme navigation shape (Lee metadata): floating themes keep
    // the capsule; the rest run the bar edge-to-edge over the
    // gesture inset. The 简洁通栏 style is edge-to-edge by
    // definition, whatever the theme's old boolean says; every
    // other style keeps the theme's floating choice.
    final BottomNavStyle style = bottomNavStyleController.effective.value;
    final bool floating = style == BottomNavStyle.simple || style == BottomNavStyle.flat
        ? false
        : (entry.barFloating ?? true);
    final double inset = MediaQuery.paddingOf(context).bottom;
    return NotificationListener<ScrollNotification>(
      onNotification: _onScroll,
      child: Stack(
        children: [
          AnimatedBuilder(
            animation: _tabSwitchAnimation,
            builder: (BuildContext context, Widget? child) {
              final double t = _tabSwitchAnimation.value;
              if (t >= 1.0) return child!;
              return Transform.translate(
                offset: Offset(_tabSlideDir * 32 * (1 - t), 0),
                child: Opacity(
                  opacity: 0.4 + 0.6 * t,
                  child: child,
                ),
              );
            },
            child: widget.child,
          ),
          if (show)
            Positioned(
              left: floating ? glassBarInsetX : 0,
              right: floating ? glassBarInsetX : 0,
              bottom: floating ? glassBarFloat + inset : 0,
              child: IgnorePointer(
                ignoring: _hidden || _modal,
                // Horizontal stow (upstream 926aa14952
                // applyNavStowProgress, Flutter side): anchored at
                // the bar's bottom-right, the whole bar shrinks
                // sideways to the 56dp fold button and fades out
                // over the second half, landing exactly on the
                // button (right 16, bottom 16 + inset) so the
                // crossfade does not jump. A floating capsule's
                // right edge sits at 24dp, so it shifts +8dp; an
                // edge-to-edge bar shifts -16dp and up by
                // 16dp + inset. Icons compress with the bar, as
                // upstream's approximation does; the late fade
                // covers the most deformed stage. Only scale /
                // translation / opacity move — no layout width
                // change, so the glass backdrop is not re-laid-out
                // per frame. A modal still slides an expanded bar
                // down (upstream's immersive path), inside the
                // stow transform.
                child: AnimatedBuilder(
                  animation: _stowController,
                  builder: (BuildContext context, Widget? child) {
                    final double progress = _stowController.value;
                    if (progress == 0) return child!;
                    final double barWidth =
                        MediaQuery.sizeOf(context).width -
                            (floating ? glassBarInsetX * 2 : 0);
                    final double barHeight = bottomNavStyleController.effectiveSpec.barHeight +
                        (floating ? 0 : inset);
                    final double scaleX = barWidth > 56
                        ? 1 + (56 / barWidth - 1) * progress
                        : 1;
                    final double scaleY =
                        1 + (56 / barHeight - 1) * progress;
                    final double opacity = progress < 0.55
                        ? 1
                        : (1 - (progress - 0.55) / 0.45)
                            .clamp(0.0, 1.0)
                            .toDouble();
                    return Transform.translate(
                      offset: Offset(
                        (floating ? 8 : -16) * progress,
                        floating ? 0 : -(16 + inset) * progress,
                      ),
                      child: Opacity(
                        opacity: opacity,
                        child: Transform.scale(
                          scaleX: scaleX,
                          scaleY: scaleY,
                          alignment: Alignment.bottomRight,
                          child: child,
                        ),
                      ),
                    );
                  },
                  child: AnimatedSlide(
                    offset: (_modal && !_hidden)
                        ? const Offset(0, 1.8)
                        : Offset.zero,
                    duration: const Duration(milliseconds: 220),
                    curve: Curves.easeOut,
                    // Material ancestor: at shell level there is
                    // no Scaffold above the bar, and without one
                    // its labels fall back to the framework's
                    // yellow underline text style.
                    child: Material(
                      type: MaterialType.transparency,
                      // Fine-grained guard: the glass bar
                      // throwing must not leave the shell with
                      // no navigation at all (and no way into
                      // settings to recover a bad theme). The
                      // fallback is a plain solid nav row with
                      // the same items and tap handling.
                      child: GuardedScope(
                        resetKey: _route,
                        fallback: (BuildContext context) {
                          final ColorScheme scheme =
                              Theme.of(context).colorScheme;
                          return Container(
                            height: 64,
                            decoration: BoxDecoration(
                              color: scheme.surfaceContainerHigh,
                              borderRadius: BorderRadius.circular(32),
                            ),
                            child: Row(
                              mainAxisAlignment:
                                  MainAxisAlignment.spaceEvenly,
                              children: <Widget>[
                                for (final B11NavItem item
                                    in screen.navItems)
                                  InkWell(
                                    onTap: () => _onTap(item),
                                    onLongPress: () =>
                                        _onLongPress(item),
                                    child: Padding(
                                      padding: const EdgeInsets
                                          .symmetric(
                                          horizontal: 8, vertical: 6),
                                      child: Column(
                                        mainAxisSize:
                                            MainAxisSize.min,
                                        children: <Widget>[
                                          Icon(
                                            uiStyleTabIcon(
                                                item.token,
                                                uiStyle.value,
                                                selected: item.token ==
                                                    routeToken,
                                                currentFilled: true),
                                            color: item.token ==
                                                    routeToken
                                                ? scheme.primary
                                                : scheme
                                                    .onSurfaceVariant,
                                          ),
                                          Text(
                                            item.label,
                                            style: TextStyle(
                                              fontSize: 11,
                                              color: item.token ==
                                                      routeToken
                                                  ? scheme.primary
                                                  : scheme
                                                      .onSurfaceVariant,
                                            ),
                                          ),
                                        ],
                                      ),
                                    ),
                                  ),
                              ],
                            ),
                          );
                        },
                        child: GlassBottomBar(
                        screen: screen,
                        onTap: _onTap,
                        onLongPress: _onLongPress,
                        // 光影活主题： accent + tint ride the poster
                        // palette (contrast-clamped); the declared
                        // barOpacity still wins over the slider.
                        tintOverride: liveThemeEnabled.value &&
                                livePalette.value != null
                            ? Color.lerp(
                                entry.barTint ??
                                    (uiConfig.value.darkMode
                                        ? const Color(0xFF14141A)
                                        : Colors.white),
                                livePalette.value!.primary,
                                uiConfig.value.darkMode ? 0.30 : 0.16)
                            : entry.barTint,
                        accentOverride: liveThemeEnabled.value &&
                                livePalette.value != null
                            ? liveAccent(livePalette.value!.primary,
                                dark: uiConfig.value.darkMode)
                            : entry.barAccent,
                        darkOverride:
                            entry.barTint == null ? null : entry.dark,
                        opacityOverride: entry.barOpacity,
                        selectedTokenOverride: routeToken,
                        edgeToEdge: !floating,
                        bottomInset: floating ? 0 : inset,
                        style: style,
                        // 分体导航's standalone search: the same host
                        // call the home search pill uses.
                          onQuickAction: () =>
                              unawaited(_api.openSearch()),
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
          // Fold-restore button (upstream 38fc228d27, Flutter side):
          // when the bar is folded away by scrolling, a small round
          // button appears at the bottom-right as the bar stows
          // sideways into it (upstream 926aa14952); tapping it
          // unstows the bar back out. Only for scroll-folded bars:
          // when the bar is hidden by a modal or the route has no bar, there is
          // nothing to restore, so no button. It sits at the window
          // bottom (16dp + gesture inset), below the home/lab FABs
          // (raised ~82dp+ above the bar) and clear of the pages'
          // top-right back-to-top pills; the theater page has a
          // bottom-right pill but is not a bar route. Folded, this
          // is the only button in the corner (upstream 95fa1b42bb):
          // the home back-to-top FAB moves directly above it (see
          // shellBarFolded) instead of sitting beside it, and the
          // icon follows the current page. The label is
          // hardcoded like the other Flutter '回到顶部' labels: no
          // snapshot carries a fold string, and a Pigeon field for
          // one label is not worth a native snapshot change.
          if (show)
            Positioned(
              right: 16,
              bottom: 16 + inset,
              child: IgnorePointer(
                ignoring: !_hidden || _modal,
                // Crossfade with the stowing bar (upstream
                // applyFoldButtonCrossfade): past 55% progress the
                // button fades in scaling 0.8 -> 1.0, and reverses
                // on unstow. The outer AnimatedOpacity only covers
                // a modal stepping in over a folded bar.
                child: AnimatedOpacity(
                  opacity: _modal ? 0 : 1,
                  duration: const Duration(milliseconds: 180),
                  curve: Curves.decelerate,
                  child: AnimatedBuilder(
                    animation: _stowController,
                    builder: (BuildContext context, Widget? child) {
                      final double t =
                          ((_stowController.value - 0.55) / 0.45)
                              .clamp(0.0, 1.0)
                              .toDouble();
                      return Opacity(
                        opacity: t,
                        child: Transform.scale(
                          scale: 0.8 + 0.2 * t,
                          child: child,
                        ),
                      );
                    },
                    child: ValueListenableBuilder<UiStyle>(
                      valueListenable: uiStyle,
                      builder:
                          (BuildContext context, UiStyle style, Widget? _) {
                        return StyleFloatingButton(
                          icon: uiStyleTabIcon(routeToken, style,
                              selected: true, currentFilled: true),
                          tooltip: '显示底栏',
                          onPressed: () => _setHidden(false),
                          // Shape/material follow the current
                          // bottom-nav preset （底部导航栏 7 种样式）;
                          // 标签展开 expands with the page name.
                          followNavPreset: true,
                          label: screen.navItems
                              .where((B11NavItem item) =>
                                  item.token == routeToken)
                              .map((B11NavItem item) => item.label)
                              .firstOrNull,
                        );
                      },
                    ),
                  ),
                ),
              ),
            ),
        ],
      ),
    );
  }
}


/// Outline for shaped bottom-nav presets. [cx] is the selected
/// centre (animated with drag), [top] the bar's top edge.
class _NavShapeClipper extends CustomClipper<Path> {
  const _NavShapeClipper(this.shape, this.cx, this.top, this.barH,
      {this.cellWidth = 0,
      this.active = true,
      this.squareBottom = false,
      this.params = const <String, Object?>{}});
  final BottomNavShape shape;
  final double cx;
  final double top;
  final double barH;
  final double cellWidth;

  /// False when no visible item is selected: plain outline, no
  /// break/dip/crest parked on the stale cell.
  final bool active;

  /// Edge-to-edge placement: square bottom corners flush with
  /// the window bottom instead of rounded corners floating
  /// over the gesture inset.
  final bool squareBottom;

  /// The preset's effective fine parameters （细参数）: corner
  /// radius, arc depth, wave amplitude/length, break gap,
  /// fold inset, cabin side inset, drawer upper height.
  /// Defaults are the historical constants.
  final Map<String, Object?> params;

  double _p(String key, double fallback) {
    final Object? v = params[key];
    return v is num ? v.toDouble() : fallback;
  }

  Path pathFor(Size size) {
    final double w = size.width;
    final double bottom = top + barH;
    final double r = _p('cornerRadius', 28);
    final Path p = Path();
    if (shape == BottomNavShape.capsuleString ||
        shape == BottomNavShape.dots ||
        shape == BottomNavShape.domino ||
        shape == BottomNavShape.magnetTrack ||
        shape == BottomNavShape.cardFan ||
        shape == BottomNavShape.waveBuoy ||
        shape == BottomNavShape.minimalTicks ||
        shape == BottomNavShape.capsuleStagger) {
      // No shared face (and no shared shadow): each cell
      // draws its own capsule/circle/card/tick.
      return p;
    }
    if (shape == BottomNavShape.pillCabin) {
      // 悬浮药丸舱: one long pill floating clear of every
      // edge — inset on both sides and lifted off the bottom
      // even in edge-to-edge placement.
      final double pillTop = top + 4;
      final double pillBottom = bottom - 8;
      // sideInset at max must not swallow the first/last
      // cell: cap it short of the end centres.
      final double inset = cellWidth > 0
          ? math.min(_p('sideInset', 16),
              math.max(4.0, cellWidth / 2 - 6))
          : _p('sideInset', 16);
      p.addRRect(RRect.fromRectAndRadius(
          Rect.fromLTRB(inset, pillTop, w - inset, pillBottom),
          Radius.circular(_p('cornerRadius', 22) + 2)));
      return p;
    }
    if (shape == BottomNavShape.doubleDrawer) {
      // 双层抽屉: upper layer (selected big icon + name)
      // inset like a drawer front, lower layer (small icons
      // + dots) full width below it.
      final double upperH = _p('upperHeight', 38);
      p.addRRect(RRect.fromRectAndRadius(
          Rect.fromLTRB(
              12, top + 3 - upperH / 2, w - 12, top + 3 + upperH / 2),
          Radius.circular(r)));
      p.addRRect(RRect.fromRectAndRadius(
          Rect.fromLTRB(0, top + 26, w, bottom),
          Radius.circular(r + 5)));
      return p;
    }
    if (shape == BottomNavShape.arcDock) {
      // 弧形码头: one big arc for the top edge, highest in
      // the middle; icons ride it (row transform shares the
      // parabola), ends settle lower but stay >=44dp tall so
      // end icon+label are never clipped.
      p.moveTo(0, top + 30);
      p.quadraticBezierTo(0, top + 14, 16, top + 13);
      p.quadraticBezierTo(w / 2,
          top + 13 - 47 * _p('arcDepth', 34) / 34, w - 16, top + 13);
      p.quadraticBezierTo(w, top + 14, w, top + 30);
      if (squareBottom) {
        p.lineTo(w, bottom);
        p.lineTo(0, bottom);
      } else {
        p.lineTo(w, bottom - r);
        p.quadraticBezierTo(w, bottom, w - r, bottom);
        p.lineTo(r, bottom);
        p.quadraticBezierTo(0, bottom, 0, bottom - r);
      }
      p.close();
      return p;
    }
    if (shape == BottomNavShape.origami) {
      // 折纸底栏: trapezoid deck whose ends fold in — top
      // edge inset, end points kicked out at mid-height,
      // bottom edge inset again. The insets stay narrow
      // (16/8dp) so first/last icon+label, centred a half
      // cell in, are never clipped at 4-7 items; the fold
      // shading is painted on the face layer.
      final double fold = _p('foldInset', 16);
      p.moveTo(fold, top + 4);
      p.lineTo(w - fold, top + 4);
      p.lineTo(w, top + 22);
      if (squareBottom) {
        p.lineTo(w, bottom);
        p.lineTo(0, bottom);
      } else {
        p.lineTo(w - fold / 2, bottom);
        p.lineTo(fold / 2, bottom);
      }
      p.lineTo(0, top + 22);
      p.close();
      return p;
    }
    if (active && shape == BottomNavShape.dual && cellWidth > 0) {
      // 分岛 (user 2026-12-28): ONE break in the bar, and the
      // break follows the slide — wherever the finger/selection
      // goes, the bar splits open there into two islands, with
      // the selected disc sitting in the gap. cx is animated
      // with the drag, so the gap travels with the finger.
      // Gap hugs the 48dp disc (27dp half-gap): the old 34dp
      // half-gap clipped the neighbour icon's inner half away
      // mid-drag, beyond what the travelling disc itself
      // covers （拖动跨格邻格吞， same family as the notch dip).
      final double gapHalf =
          math.min(_p('gapHalf', 27), cellWidth * 0.52);
      // At the first/last cell the outer island is only a
      // narrow full-height sliver of bar face beside the disc —
      // the extra white crescent the user circled on both
      // sides (2026-12-29). An island narrower than half a
      // cell (capped 44dp) is not drawn at all: the break
      // simply opens to that end of the bar, disc in the gap,
      // no white sliver left or right. Middle cells keep
      // both full islands; the shadow painter shares this
      // path, so no sliver shadow remains either.
      final double minIsland = math.min(44.0, cellWidth * 0.5);
      void island(double l, double rgt) {
        if (rgt - l < minIsland) return;
        p.addRRect(squareBottom
            ? RRect.fromRectAndCorners(Rect.fromLTRB(l, top, rgt, bottom),
                topLeft: Radius.circular(r),
                topRight: Radius.circular(r))
            : RRect.fromRectAndRadius(
                Rect.fromLTRB(l, top, rgt, bottom),
                Radius.circular(r)));
      }
      island(0, (cx - gapHalf).clamp(0.0, w).toDouble());
      island((cx + gapHalf).clamp(0.0, w).toDouble(), w);
      return p;
    } else if (active &&
        (shape == BottomNavShape.notch || shape == BottomNavShape.floatYield)) {
      // Circular-arc dip the selected disc sinks into （凹口）
      // or floats over （浮岛让位）, centred on the UNclamped
      // cx. The top edge follows ONE true circular arc
      // (user 2026-12-29: 这个地方弄成圆弧） — the old
      // smootherstep depth profile read as a long diagonal
      // ramp beside the disc, and its first/last-cell depth
      // shelf left a pointed white tongue under the disc at
      // the bar end. The arc is the circle through the dip
      // bottom (depth below the rim at cx) and the rim at
      // +-reach, so the scoop hugs the disc as a round
      // cradle; at the first/last cell the same arc simply
      // runs out through the bar end (depth ~13-16dp at the
      // end wall) and the corner blend below rounds it off
      // — no shelf, no tongue, no white sliver. Reach stays
      // inside the neighbour icon's near edge at rest
      // (cellWidth - 11) for 4-7 cells, and depth beside
      // the disc's own silhouette is back near the icon
      // tops, so mid-drag the travelling arc does not shear
      // the neighbour glyph the way the old wide elliptical
      // dip did （邻格图标削/拖动跨格邻格吞）.
      final bool isFloat = shape == BottomNavShape.floatYield;
      double reach = 34;
      if (cellWidth > 0) {
        reach = (cellWidth * 0.64).clamp(28.0, 36.0).toDouble();
      }
      // 凹口 sinks deeper than 浮岛让位 floats; depth stays
      // below reach so the circle never overhangs (an arc
      // deeper than its half-width curls back under itself
      // and throws a pointed lip at the rim).
      final double arcDepth = math.min(
          _p('arcDepth', isFloat ? 25 : 28), reach - 4);
      final double arcR =
          (reach * reach + arcDepth * arcDepth) / (2 * arcDepth);
      double dipY(double x) {
        final double d = (x - cx).abs();
        if (d >= reach) return top;
        return top +
            (arcDepth - arcR) +
            math.sqrt(math.max(0.0, arcR * arcR - d * d));
      }

      final double leftDepth = dipY(0) - top;
      final double rightDepth = dipY(w) - top;
      final double leftR =
          (20 - leftDepth * 0.35).clamp(8.0, 20.0).toDouble();
      final double rightR =
          (20 - rightDepth * 0.35).clamp(8.0, 20.0).toDouble();
      p.moveTo(0, dipY(0) + leftR);
      p.quadraticBezierTo(0, dipY(0), leftR, dipY(leftR));
      for (double x = leftR + 2; x < w - rightR; x += 2) {
        p.lineTo(x, dipY(x));
      }
      p.quadraticBezierTo(w, dipY(w), w, dipY(w) + rightR);
    } else if (active && shape == BottomNavShape.wave) {
      // 海浪 (user 2026-12-28): the whole top edge is a sea
      // wave — repeating crests/troughs across the bar, phase
      // locked to the selection so the highest crest rides
      // under the selected pill and the wave travels with the
      // drag. A second, larger swell centred on cx lifts that
      // crest above the rest.
      double waveY(double x) {
        final double d = x - cx;
        final double amp = _p('waveAmplitude', 4.5);
        final double swell =
            7 * amp / 4.5 * math.exp(-(d * d) / (2 * 46 * 46));
        // Taper the wave to a calm level at both ends so a
        // first/last-cell selection never throws a sharp
        // triangular spike out of the bar corner (user
        // 2026-12-28 screenshots: 边缘尖角).
        final double edge = math.min(x, w - x);
        final double t = (edge / 44).clamp(0.0, 1.0).toDouble();
        final double ease = t * t * (3 - 2 * t);
        // Baseline high enough that even a trough (top + 10.5)
        // stays above the neighbour icons' tops (~top + 11 with
        // the tallest skin glyph): the row is inside this clip,
        // so a deeper trough sheared icon tops off.
        final double y = top +
            6 -
            swell -
            amp * math.cos(d * 2 * math.pi / _p('waveLength', 72));
        return top + 8 + (y - top - 8) * ease;
      }
      // Wide corner blends: a 16dp quadratic from a tapered
      // edge read as a sharp spike at first/last selection.
      final double blend = (20 * r / 28).clamp(2.0, 32.0).toDouble();
      p.moveTo(0, waveY(0) + blend);
      p.quadraticBezierTo(0, waveY(0), blend, waveY(blend));
      for (double x = blend + 2; x < w - blend; x += 2) {
        p.lineTo(x, waveY(x));
      }
      p.quadraticBezierTo(w, waveY(w), w, waveY(w) + blend);
    } else if (shape == BottomNavShape.crescent) {
      // 圆弧桥 (user 2026-12-29: 弄成圆弧桥形): an arch
      // bridge deck — the top edge arcs high over the middle
      // (ends settled ~30dp lower) and the underside is a
      // concave arch cut up into the middle, so the band is
      // a bridge span on two end piers, not a crescent band
      // bending both edges the same way. Items ride the deck
      // arc (row + adornment share the parabola); end piers
      // stay >=48dp tall so end icon+label fit.
      p.moveTo(0, top + 34);
      p.quadraticBezierTo(0, top + 18, 18, top + 16);
      p.quadraticBezierTo(w / 2,
          top + 16 - 46 * _p('arcDepth', 30) / 30, w - 18, top + 16);
      p.quadraticBezierTo(w, top + 18, w, top + 34);
      if (squareBottom) {
        p.lineTo(w, bottom);
        p.lineTo(0, bottom);
      } else {
        p.lineTo(w, bottom - r);
        p.quadraticBezierTo(w, bottom - 4, w - 16, bottom - 2);
        // Concave arch underside: rises 18dp into the middle.
        p.quadraticBezierTo(w / 2,
            bottom - 2 - 32 * _p('arcDepth', 30) / 30, 16, bottom - 2);
        p.quadraticBezierTo(0, bottom - 4, 0, bottom - r);
      }
      p.close();
      return p;
    } else {
      final double rr = r;
      p.moveTo(0, top + rr);
      p.quadraticBezierTo(0, top, rr, top);
      p.lineTo(w - rr, top);
      p.quadraticBezierTo(w, top, w, top + rr);
    }
    // 层叠卡片 historically rounds its bottom corners wider
    // than its top (28 vs 22); keep that offset on top of the
    // cornerRadius knob instead of flattening both to it.
    final double br = shape == BottomNavShape.stack ? r + 6 : r;
    if (squareBottom) {
      p.lineTo(w, bottom);
      p.lineTo(0, bottom);
    } else {
      p.lineTo(w, bottom - br);
      p.quadraticBezierTo(w, bottom, w - br, bottom);
      p.lineTo(br, bottom);
      p.quadraticBezierTo(0, bottom, 0, bottom - br);
    }
    p.close();
    return p;
  }

  @override
  Path getClip(Size size) => pathFor(size);

  @override
  bool shouldReclip(_NavShapeClipper old) =>
      old.shape != shape ||
      old.cx != cx ||
      old.top != top ||
      old.cellWidth != cellWidth ||
      old.active != active ||
      old.squareBottom != squareBottom ||
      old.params != params;
}

class _NavShapeShadowPainter extends CustomPainter {
  const _NavShapeShadowPainter(this.clipper, this.dark);
  final _NavShapeClipper clipper;
  final bool dark;
  @override
  void paint(Canvas canvas, Size size) {
    canvas.drawShadow(clipper.pathFor(size),
        Colors.black.withAlpha(dark ? 160 : 90), 10, false);
  }

  @override
  bool shouldRepaint(_NavShapeShadowPainter old) =>
      old.clipper.cx != clipper.cx ||
      old.clipper.active != clipper.active ||
      old.clipper.squareBottom != clipper.squareBottom ||
      old.clipper.params != clipper.params ||
      old.dark != dark;
}

class _ElasticLinePainter extends CustomPainter {
  const _ElasticLinePainter(
      this.cx, this.color, this.thickness, this.dotRadius);
  final double cx;
  final Color color;
  final double thickness;
  final double dotRadius;
  @override
  void paint(Canvas canvas, Size size) {
    // String pinned at both ends (baseline), pulled up to a
    // single apex under the selected icon — two straight-ish
    // runs meeting at the point, slight sag near the pins.
    final double base = size.height - 2;
    final double apexX = size.width <= 20
        ? size.width / 2
        : cx.clamp(10.0, size.width - 10).toDouble();
    final Path p = Path()..moveTo(0, base)
      ..quadraticBezierTo(apexX * 0.55, base - 3, apexX, 2)
      ..quadraticBezierTo(
          apexX + (size.width - apexX) * 0.45, base - 3, size.width, base);
    canvas.drawPath(
        p,
        Paint()
          ..color = color
          ..style = PaintingStyle.stroke
          ..strokeWidth = thickness
          ..strokeCap = StrokeCap.round);
    canvas.drawCircle(
        Offset(apexX, 2), dotRadius, Paint()..color = color);
  }
  @override
  bool shouldRepaint(_ElasticLinePainter old) =>
      old.cx != cx ||
      old.color != color ||
      old.thickness != thickness ||
      old.dotRadius != dotRadius;
}


/// 波浪浮标 wave line: a gentle sine across the bar with one
/// raised crest centred on the selection (cx animates with the
/// drag, so the crest travels smoothly and the icons — lifted
/// by the same crest in the row transform — float on it).
class _WaveBuoyPainter extends CustomPainter {
  const _WaveBuoyPainter(this.cx, this.lift, this.color, this.dark,
      this.active, this.amplitude, this.wavelength);
  final double cx;
  final double lift;
  final Color color;
  final bool dark;
  final bool active;
  final double amplitude;
  final double wavelength;
  @override
  void paint(Canvas canvas, Size size) {
    double waveY(double x) {
      final double d = x - cx;
      final double crest =
          active ? amplitude * math.exp(-(d * d) / (2 * 52 * 52)) : 0;
      return lift +
          40 -
          crest +
          2.5 * amplitude / 11 * math.sin(x * 2 * math.pi / wavelength);
    }

    final Path p = Path()..moveTo(0, waveY(0));
    for (double x = 4; x <= size.width; x += 4) {
      p.lineTo(x, waveY(x));
    }
    canvas.drawPath(
        p,
        Paint()
          ..color = color.withAlpha(active ? 200 : 110)
          ..style = PaintingStyle.stroke
          ..strokeWidth = 2.5
          ..strokeCap = StrokeCap.round);
    if (active) {
      canvas.drawCircle(
          Offset(
                size.width <= 12
                    ? size.width / 2
                    : cx.clamp(6.0, size.width - 6).toDouble(),
                waveY(cx)),
          3.5,
          Paint()..color = color);
    }
  }

  @override
  bool shouldRepaint(_WaveBuoyPainter old) =>
      old.cx != cx ||
      old.color != color ||
      old.active != active ||
      old.amplitude != amplitude ||
      old.wavelength != wavelength;
}

/// 垂带书签 ribbon outline: rectangle ending in a V notch.
class _RibbonClipper extends CustomClipper<Path> {
  const _RibbonClipper(this.notch);
  final double notch;

  Path pathFor(Size size) {
    return Path()
      ..moveTo(0, 0)
      ..lineTo(size.width, 0)
      ..lineTo(size.width, size.height)
      ..lineTo(size.width / 2, size.height - notch)
      ..lineTo(0, size.height)
      ..close();
  }

  @override
  Path getClip(Size size) => pathFor(size);

  @override
  bool shouldReclip(_RibbonClipper old) => old.notch != notch;
}

/// Soft shadow for a clipper-defined adornment/disc shape
/// (a BoxShadow would be clipped away with the face).
class _ClipShadowPainter extends CustomPainter {
  const _ClipShadowPainter(this.clipper, this.dark);
  final CustomClipper<Path> clipper;
  final bool dark;

  @override
  void paint(Canvas canvas, Size size) {
    final Path path = (clipper as _RibbonClipper).pathFor(size);
    canvas.drawShadow(
        path, Colors.black.withAlpha(dark ? 150 : 90), 10, false);
  }

  @override
  bool shouldRepaint(_ClipShadowPainter old) =>
      old.clipper != clipper || old.dark != dark;
}

/// Antique-bronze palette shared by the 拉链 teeth, end
/// stops and pull plate (user reference: 古铜/枪色 metal on
/// black tape). Fixed in light and dark — real hardware
/// does not follow the theme — with the dark recess as the
/// contrast pair for the ivory icon/label.
const Color _bronzeEdge = Color(0xFF3A2C1B);
const Color _bronzeDark = Color(0xFF5C4630);
const Color _bronzeMid = Color(0xFF8C6F47);
const Color _bronzeLight = Color(0xFFD9BC8A);
const Color _bronzePale = Color(0xFFF0DDB4);
const Color _gunmetal = Color(0xFF45413B);

/// 拉链 face: a real zipper track across the bar — black
/// woven fabric tapes with gold stitching, two rows of
/// antique-bronze teeth interlocking on the centre line
/// ahead of the slider (right of cx) and splayed open
/// behind it (left of cx, the tapes diverging in a V),
/// bronze end stops at both ends. Icons ride above the
/// track, labels below it (see the row-content spacer).
class _ZipperPainter extends CustomPainter {
  const _ZipperPainter(this.cx, this.top, this.dark, this.active,
      this.t, this.toothPitch, this.toothHeight, this.sliderHalf);
  final double cx;
  final double top;
  final bool dark;

  /// False when no visible item is selected: teeth stay
  /// closed instead of splaying at the stale position.
  final bool active;

  /// Liquid-glass translucency (tape fades with it).
  final double t;

  /// Fine parameters: centre-to-centre tooth spacing and the
  /// tooth's neck-to-head height (defaults 10 / 7.6).
  final double toothPitch;
  final double toothHeight;

  /// Half the horizontal pull's length: teeth splay open
  /// left of its jaw mouth and stay closed right of it.
  final double sliderHalf;

  /// How far the teeth have parted at [x]: 0 at and ahead of
  /// the slider, widening behind it to a capped V. The cap is
  /// small on purpose: the splayed lower tape must stay above
  /// the unselected labels (label top ≈ top+46 in the 64dp
  /// bar), so tape + opening together never cross the text.
  double _openAt(double x) => active && x < cx - sliderHalf + 4
      ? ((cx - sliderHalf + 4 - x) / 60).clamp(0.0, 1.0).toDouble() * 2
      : 0;

  @override
  void paint(Canvas canvas, Size size) {
    final double midY = top + 36;
    final double left = 10;
    final double right = size.width - 10;
    // Fabric tapes: black woven strips above/below the
    // teeth whose inner edges follow the opening V behind
    // the slider. Tape half-height 8: with midY at top+36
    // the lower tape's outer edge reaches at most top+46
    // fully splayed — the labels' top edge — and the
    // stitching at most top+44, so neither lines the name
    // text behind it. On a light bar the black tape is the
    // reference's own look and the labels sit below it on
    // the light face, still readable.
    final Paint tape = Paint()
      ..color = const Color(0xFF17181C)
          .withValues(alpha: 0.92 - 0.20 * t);
    for (final double sign in <double>[-1, 1]) {
      final Path path = Path();
      for (double x = left; x <= right; x += 8) {
        final double y = midY + sign * (4 + _openAt(x));
        if (x == left) {
          path.moveTo(x, y);
        } else {
          path.lineTo(x, y);
        }
      }
      for (double x = right; x >= left; x -= 8) {
        path.lineTo(x, midY + sign * (8 + _openAt(x)));
      }
      path.close();
      canvas.drawPath(path, tape);
      // Woven texture: fine diagonal cross-hatch clipped
      // to the tape, plus dark piping on both edges.
      canvas.save();
      canvas.clipPath(path);
      final Paint weave = Paint()
        ..color = Colors.white.withAlpha(16)
        ..strokeWidth = 1;
      for (double x = left - 16; x < right + 16; x += 4) {
        canvas.drawLine(Offset(x, midY + sign * 2),
            Offset(x + 8, midY + sign * 10), weave);
        canvas.drawLine(Offset(x + 8, midY + sign * 2),
            Offset(x, midY + sign * 10), weave);
      }
      canvas.restore();
      for (final double edge in <double>[4, 8]) {
        final Paint piping = Paint()
          ..color = Colors.black.withAlpha(130)
          ..strokeWidth = 1;
        for (double x = left; x < right - 8; x += 8) {
          canvas.drawLine(
              Offset(x, midY + sign * (edge + _openAt(x))),
              Offset(x + 8,
                  midY + sign * (edge + _openAt(x + 8))),
              piping);
        }
      }
      // Gold stitching along the tape, dashed like thread.
      final Paint stitch = Paint()
        ..color = const Color(0xFFC9A25F)
            .withValues(alpha: 0.85 - 0.25 * t)
        ..strokeWidth = 1.3
        ..strokeCap = StrokeCap.round;
      for (double x = left + 3; x < right - 4; x += 9) {
        final double y0 = midY + sign * (6 + _openAt(x));
        final double y1 = midY + sign * (6 + _openAt(x + 4.5));
        canvas.drawLine(Offset(x, y0), Offset(x + 4.5, y1), stitch);
      }
    }
    // Teeth: one bronze tooth at a time — narrow neck in
    // the tape, wide rounded head reaching past the centre
    // line, the two rows offset half a pitch so the closed
    // side interlocks head-to-neck like the reference.
    // Each tooth carries a shadow, a dark right facet, a
    // pale top highlight and a centre groove so it reads
    // as cast metal, not a dot.
    final double toothAlpha = 1 - 0.15 * t;
    final Paint toothShadow = Paint()
      ..color = Colors.black.withAlpha(dark ? 120 : 85);
    final double hs = toothHeight / 7.6;
    final double ws = toothPitch / 10;
    void drawTooth(double xc, double s, double open) {
      final double neckY = midY - s * 6.2 * hs - s * open;
      final double headY = midY + s * 1.4 * hs - s * open;
      final double shoulderY = headY - s * 2.8 * hs;
      Path body(double dx, double dy) => Path()
        ..moveTo(xc - 2.3 * ws + dx, neckY + dy)
        ..lineTo(xc + 2.3 * ws + dx, neckY + dy)
        ..lineTo(xc + 3.8 * ws + dx, shoulderY + dy)
        ..quadraticBezierTo(xc + 3.8 * ws + dx, headY + dy,
            xc + 1.8 * ws + dx, headY + dy)
        ..lineTo(xc - 1.8 * ws + dx, headY + dy)
        ..quadraticBezierTo(xc - 3.8 * ws + dx, headY + dy,
            xc - 3.8 * ws + dx, shoulderY + dy)
        ..close();
      canvas.drawPath(body(0, 1), toothShadow);
      canvas.drawPath(
          body(0, 0),
          Paint()
            ..shader = LinearGradient(
              begin: Alignment.centerLeft,
              end: Alignment.centerRight,
              colors: [
                _bronzeLight.withValues(alpha: toothAlpha),
                _bronzeMid.withValues(alpha: toothAlpha),
                _bronzeDark.withValues(alpha: toothAlpha),
              ],
              stops: const [0, 0.45, 1],
            ).createShader(Rect.fromLTWH(xc - 3.8 * ws,
                math.min(neckY, headY), 7.6 * ws, toothHeight)));
      // Dark right facet + centre groove.
      canvas.drawPath(
          Path()
            ..moveTo(xc + 0.8 * ws, neckY)
            ..lineTo(xc + 2.3 * ws, neckY)
            ..lineTo(xc + 3.8 * ws, shoulderY)
            ..quadraticBezierTo(
                xc + 3.8 * ws, headY, xc + 1.8 * ws, headY)
            ..lineTo(xc + 0.8 * ws, headY)
            ..close(),
          Paint()
            ..color = _bronzeEdge
                .withValues(alpha: 0.45 * toothAlpha));
      canvas.drawLine(
          Offset(xc, neckY + s * 1.2 * hs),
          Offset(xc, headY - s * 1.6 * hs),
          Paint()
            ..color = _bronzeEdge
                .withValues(alpha: 0.55 * toothAlpha)
            ..strokeWidth = 1);
      // Pale highlight on the head's leading edge.
      canvas.drawLine(
          Offset(xc - 2.4 * ws, headY - s * 1.1 * hs),
          Offset(xc + 0.6 * ws, headY - s * 1.1 * hs),
          Paint()
            ..color = _bronzePale
                .withValues(alpha: 0.85 * toothAlpha)
            ..strokeWidth = 1.3
            ..strokeCap = StrokeCap.round);
    }

    for (double x = left + toothPitch * 0.75;
        x < right - 4;
        x += toothPitch) {
      drawTooth(x, 1, _openAt(x));
      if (x + toothPitch / 2 < right - 4) {
        drawTooth(
            x + toothPitch / 2, -1, _openAt(x + toothPitch / 2));
      }
    }
    // End stops: the bronze blocks a real zipper ends in,
    // riveted, spanning both tapes.
    for (final double x in <double>[left, right - 7]) {
      final double open = _openAt(x + 3.5);
      final RRect stop = RRect.fromRectAndRadius(
          Rect.fromLTWH(x, midY - 7 - open, 7, 14 + 2 * open),
          const Radius.circular(2));
      canvas.drawRRect(stop.shift(const Offset(0, 1)), toothShadow);
      canvas.drawRRect(
          stop,
          Paint()
            ..shader = const LinearGradient(
              begin: Alignment.centerLeft,
              end: Alignment.centerRight,
              colors: [_bronzeLight, _bronzeMid, _bronzeEdge],
            ).createShader(stop.outerRect));
      canvas.drawCircle(
          Offset(x + 3.5, midY),
          1.6,
          Paint()
            ..color = _bronzeEdge
                .withValues(alpha: 0.8 * toothAlpha));
      canvas.drawCircle(
          Offset(x + 3, midY - 0.6),
          0.7,
          Paint()
            ..color = _bronzePale
                .withValues(alpha: 0.9 * toothAlpha));
    }
  }

  @override
  bool shouldRepaint(_ZipperPainter old) =>
      old.cx != cx ||
      old.top != top ||
      old.dark != dark ||
      old.active != active ||
      old.t != t ||
      old.toothPitch != toothPitch ||
      old.toothHeight != toothHeight ||
      old.sliderHalf != sliderHalf;
}

/// The仿真 pull itself, lying horizontal in the adornment's
/// width×46 envelope: stamped recessed plate carrying icon +
/// name side by side, jaw mouth at the left end, narrow neck
/// with a punched frame slot and the pull ring at the right
/// end. No brand lettering — the plate carries the tab's own
/// icon and name instead.
class _ZipperSliderPainter extends CustomPainter {
  const _ZipperSliderPainter({required this.dark, required this.alpha});
  final bool dark;

  /// Metal opacity: 1 with glass off, floored under liquid
  /// glass so the plate never washes out (see the case).
  final double alpha;

  Color _c(Color color, [double opacity = 1]) =>
      color.withValues(alpha: (opacity * alpha).clamp(0.0, 1.0));

  @override
  void paint(Canvas canvas, Size size) {
    final double w = size.width;
    final double h = size.height;
    final double cy = h / 2;
    // Plate outline, left foot -> shoulders -> right neck:
    // full height through the recess, tapering into the
    // narrower neck that carries the frame slot.
    Path plate(double inset) {
      final double left = 1 + inset;
      final double top = 3 + inset;
      final double bottom = h - 3 - inset;
      final double shoulderX = w - 22 - inset;
      final double neckX = w - 9 - inset;
      final double neckTop = cy - 10 + inset * 0.6;
      final double neckBottom = cy + 10 - inset * 0.6;
      return Path()
        ..moveTo(left + 9, top)
        ..lineTo(shoulderX - 6, top)
        ..cubicTo(shoulderX + 4, top, neckX - 4, neckTop - 3,
            neckX, neckTop)
        ..lineTo(neckX, neckBottom)
        ..cubicTo(neckX - 4, neckBottom + 3, shoulderX + 4,
            bottom, shoulderX - 6, bottom)
        ..lineTo(left + 9, bottom)
        ..quadraticBezierTo(left, bottom, left, bottom - 9)
        ..lineTo(left, top + 9)
        ..quadraticBezierTo(left, top, left + 9, top)
        ..close();
    }

    final Path body = plate(0);
    // Frame slot punched vertically through the neck.
    final RRect slot = RRect.fromRectAndRadius(
        Rect.fromCenter(
            center: Offset(w - 13.5, cy), width: 5, height: 15),
        const Radius.circular(2.5));
    final Path punched = Path.combine(
        PathOperation.difference, body, Path()..addRRect(slot));
    canvas.drawShadow(punched,
        Colors.black.withAlpha(dark ? 170 : 120), 7, false);
    // Cast-metal face: vertical bronze gradient (light from
    // above) with a pale sheen band and gunmetal foot.
    canvas.drawPath(
        punched,
        Paint()
          ..shader = LinearGradient(
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
            colors: [
              _c(_bronzeLight),
              _c(_bronzeMid),
              _c(_bronzeDark),
              _c(_gunmetal),
            ],
            stops: const [0, 0.34, 0.72, 1],
          ).createShader(Rect.fromLTWH(0, 0, w, h)));
    // Horizontal light falloff + brushed streaks along the
    // plate, clipped to it (slot included).
    canvas.save();
    canvas.clipPath(punched);
    canvas.drawRect(
        Rect.fromLTWH(0, 0, w, h),
        Paint()
          ..shader = LinearGradient(
            begin: Alignment.centerLeft,
            end: Alignment.centerRight,
            colors: [
              Colors.black.withValues(alpha: 0.22 * alpha),
              Colors.white.withValues(alpha: 0.16 * alpha),
              Colors.white.withValues(alpha: 0),
              Colors.black.withValues(alpha: 0.26 * alpha),
            ],
            stops: const [0, 0.3, 0.62, 1],
          ).createShader(Rect.fromLTWH(0, 0, w, h)));
    for (double y = 5; y < h - 3; y += 3) {
      canvas.drawLine(
          Offset(2, y),
          Offset(w - 10, y),
          Paint()
            ..color = (y % 6 < 3 ? Colors.white : Colors.black)
                .withValues(alpha: 0.05 * alpha)
            ..strokeWidth = 1);
    }
    canvas.restore();
    // Stamped recess the foreground rides on: darker bronze,
    // bevelled (dark top edge, pale bottom edge), ending
    // before the neck so slot and ring stay clear of text.
    final RRect recess = RRect.fromRectAndRadius(
        Rect.fromLTRB(6, 7.5, w - 25, h - 7.5),
        const Radius.circular(8));
    canvas.drawRRect(
        recess,
        Paint()
          ..shader = LinearGradient(
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
            colors: [
              _c(const Color(0xFF4A3823)),
              _c(const Color(0xFF654E31)),
              _c(const Color(0xFF3E2F1E)),
            ],
          ).createShader(recess.outerRect));
    canvas.drawRRect(
        recess,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1.1
          ..color = _c(_bronzeEdge, 0.85));
    canvas.drawRRect(
        recess.deflate(1.2),
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 0.8
          ..color = _c(_bronzePale, 0.35));
    // Shoulder rivets at the plate's left corners.
    for (final double dy in <double>[-1, 1]) {
      final Offset rivet = Offset(10.5, cy + dy * (h / 2 - 8));
      canvas.drawCircle(rivet, 2, Paint()..color = _c(_bronzeDark));
      canvas.drawCircle(rivet + const Offset(-0.6, -0.6), 0.8,
          Paint()..color = _c(_bronzePale, 0.9));
    }
    // Slider jaw mouth at the left end: dark vertical slot
    // the open teeth feed through, pale lip beside it.
    final RRect mouth = RRect.fromRectAndRadius(
        Rect.fromCenter(
            center: Offset(4.2, cy), width: 3.2, height: h * 0.52),
        const Radius.circular(1.6));
    canvas.drawRRect(
        mouth, Paint()..color = _c(const Color(0xFF1D150C), 0.95));
    canvas.drawLine(
        Offset(7, cy - h * 0.26),
        Offset(7, cy + h * 0.26),
        Paint()
          ..color = _c(_bronzePale, 0.7)
          ..strokeWidth = 1.1
          ..strokeCap = StrokeCap.round);
    // Plate rim: dark outline + pale inner catch-light.
    canvas.drawPath(
        body,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1.2
          ..color = _c(_bronzeEdge, 0.9));
    canvas.drawPath(
        plate(1.6),
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 0.8
          ..color = _c(_bronzePale, 0.45));
    // Slot rim: dark inside edge, pale right catch-light.
    canvas.drawRRect(
        slot,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1.2
          ..color = _c(_bronzeEdge, 0.9));
    canvas.drawRRect(
        slot.shift(const Offset(0.9, 0)),
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 0.8
          ..color = _c(_bronzePale, 0.5));
    // Connector stub + pull ring on the right (torus
    // shading: bronze gradient stroke, shadow below, pale
    // arc on the upper left). Ring right edge at w-0.5,
    // inside the envelope so first/last cells never clip it.
    canvas.drawRect(
        Rect.fromLTWH(w - 15, cy - 3, 7, 6),
        Paint()
          ..shader = LinearGradient(
            begin: Alignment.topCenter,
            end: Alignment.bottomCenter,
            colors: [_c(_bronzeLight), _c(_bronzeDark)],
          ).createShader(Rect.fromLTWH(w - 15, cy - 3, 7, 6)));
    final Offset ringCentre = Offset(w - 7.5, cy);
    canvas.drawCircle(
        ringCentre + const Offset(0, 1.5),
        5.6,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 3.4
          ..color = Colors.black.withAlpha(dark ? 110 : 70));
    canvas.drawCircle(
        ringCentre,
        5.6,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 3.4
          ..shader = LinearGradient(
            begin: Alignment.topLeft,
            end: Alignment.bottomRight,
            colors: [
              _c(_bronzePale),
              _c(_bronzeMid),
              _c(_bronzeEdge),
            ],
          ).createShader(
              Rect.fromCircle(center: ringCentre, radius: 7.3)));
    canvas.drawArc(
        Rect.fromCircle(center: ringCentre, radius: 5.6),
        -2.5,
        1.5,
        false,
        Paint()
          ..style = PaintingStyle.stroke
          ..strokeWidth = 1.2
          ..strokeCap = StrokeCap.round
          ..color = _c(Colors.white, 0.75));
  }

  @override
  bool shouldRepaint(_ZipperSliderPainter old) =>
      old.dark != dark || old.alpha != alpha;
}

/// 剧场幕布 face: dark stage, red velvet side curtains with
/// fold stripes and a scalloped gold-trimmed valance.
class _CurtainPainter extends CustomPainter {
  const _CurtainPainter(this.top, this.barH, this.dark,
      this.curtainWidth, this.alpha, this.t);
  final double top;
  final double barH;
  final bool dark;

  /// Side-curtain width, capped by cell width so at 6-7
  /// items the velvet does not swallow the end cells.
  final double curtainWidth;

  /// Stage alpha: the bar face alpha (theme barOpacity
  /// wins over the slider), 1 with glass off.
  final double alpha;

  /// Liquid-glass translucency for velvet/trim alphas
  /// (0 with glass off).
  final double t;
  @override
  void paint(Canvas canvas, Size size) {
    final double w = size.width;
    final double bottom = top + barH;
    canvas.drawRect(
        Rect.fromLTRB(0, top, w, bottom),
        Paint()
          ..color =
              const Color(0xFF1A0E14).withValues(alpha: alpha));
    // Velvet keeps selected-category body so the curtains
    // still read at full translucency.
    final double velvetAlpha =
        GlassParams.alphaAt(GlassParams.selectedFullAlpha, t);
    final Color velvet =
        const Color(0xFF8E1220).withValues(alpha: velvetAlpha);
    final Color velvetDark =
        const Color(0xFF5E0B16).withValues(alpha: velvetAlpha);
    for (final bool left in <bool>[true, false]) {
      final double edge = left ? 0 : w;
      final double inner = left ? curtainWidth : w - curtainWidth;
      final Path curtain = Path()
        ..moveTo(edge, top)
        ..lineTo(inner, top)
        ..quadraticBezierTo(
            left ? curtainWidth * 0.6 : w - curtainWidth * 0.6,
            top + barH * 0.45,
            inner - (left ? 4 : -4),
            bottom)
        ..lineTo(edge, bottom)
        ..close();
      canvas.drawPath(curtain, Paint()..color = velvet);
      final Paint fold = Paint()
        ..color = velvetDark
        ..strokeWidth = 3
        ..style = PaintingStyle.stroke;
      for (int i = 1; i <= 3; i++) {
        final double x =
            left ? i * curtainWidth / 4 : w - i * curtainWidth / 4;
        canvas.drawLine(Offset(x, top), Offset(x + (left ? 2 : -2), bottom), fold);
      }
    }
    // Valance: scalloped swags across the top with gold trim.
    final Path valance = Path()..moveTo(0, top);
    const double swag = 44;
    for (double x = 0; x < w; x += swag) {
      valance.quadraticBezierTo(
          x + swag / 2, top + 20, math.min(x + swag, w), top + 4);
    }
    valance
      ..lineTo(w, top)
      ..close();
    canvas.drawPath(valance, Paint()..color = velvet);
    final Paint trim = Paint()
      ..color = const Color(0xFFD4AF37).withValues(
          alpha:
              GlassParams.alphaAt(GlassParams.chipFullAlpha, t))
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.5;
    for (double x = 0; x < w; x += swag) {
      final Path arc = Path()
        ..moveTo(x, top + 4)
        ..quadraticBezierTo(
            x + swag / 2, top + 20, math.min(x + swag, w), top + 4);
      canvas.drawPath(arc, trim);
    }
  }

  @override
  bool shouldRepaint(_CurtainPainter old) =>
      old.top != top ||
      old.barH != barH ||
      old.dark != dark ||
      old.curtainWidth != curtainWidth ||
      old.alpha != alpha ||
      old.t != t;
}

/// 折扇 face: paper sectors and ribs radiating from the
/// bottom-centre pivot; the sector under cx is lit.
class _FanPainter extends CustomPainter {
  const _FanPainter(this.cx, this.top, this.barH, this.dark,
      this.sel, this.active, this.t, this.ribs);
  final double cx;
  final double top;
  final double barH;
  final bool dark;
  final Color sel;
  final bool active;

  /// Liquid-glass translucency (ink fades with it).
  final double t;
  final int ribs;
  @override
  void paint(Canvas canvas, Size size) {
    final double w = size.width;
    final Offset pivot = Offset(w / 2, top + barH + 26);
    // Sector first, ribs over it (the sector wash greyed
    // the lit rib when painted after). No pivot dot: it
    // sat below the clip when floating and poked into the
    // gesture inset edge-to-edge.
    if (active) {
      final Path sector = Path()
        ..moveTo(pivot.dx, pivot.dy)
        ..lineTo(cx - w / ribs, top + 2)
        ..lineTo(cx + w / ribs, top + 2)
        ..close();
      canvas.drawPath(
          sector,
          Paint()
            ..color = sel.withAlpha(
                ((dark ? 60 : 45) * (1 - 0.4 * t)).round()));
    }
    for (int i = 0; i < ribs; i++) {
      final double t = i / (ribs - 1);
      final double x = 8 + t * (w - 16);
      final bool lit = active && (x - cx).abs() < w / ribs;
      canvas.drawLine(
          pivot,
          Offset(x, top + 3),
          Paint()
            ..color = lit
                ? sel.withAlpha((200 - 70 * t).round())
                : (dark ? Colors.white : Colors.black)
                    .withAlpha(dark ? 70 : 55)
            ..strokeWidth = lit ? 2.5 : 1.5
            ..strokeCap = StrokeCap.round);
    }
  }

  @override
  bool shouldRepaint(_FanPainter old) =>
      old.cx != cx ||
      old.top != top ||
      old.barH != barH ||
      old.dark != dark ||
      old.sel != sel ||
      old.active != active ||
      old.t != t ||
      old.ribs != ribs;
}

/// 折纸底栏 fold shading: darker triangles at both folded
/// ends with a crease line, painted under the row.
class _OrigamiFoldPainter extends CustomPainter {
  const _OrigamiFoldPainter(
      this.top, this.barH, this.dark, this.foldInset);
  final double top;
  final double barH;
  final bool dark;
  final double foldInset;

  @override
  void paint(Canvas canvas, Size size) {
    final double w = size.width;
    final double bottom = top + barH;
    final Paint fill = Paint()
      ..color = dark
          ? Colors.white.withAlpha(20)
          : Colors.black.withAlpha(26);
    final Paint crease = Paint()
      ..color = dark
          ? Colors.white.withAlpha(60)
          : Colors.black.withAlpha(50)
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1;
    final Path left = Path()
      ..moveTo(0, top + 22)
      ..lineTo(foldInset, top + 4)
      ..lineTo(foldInset / 2, bottom)
      ..close();
    final Path right = Path()
      ..moveTo(w, top + 22)
      ..lineTo(w - foldInset, top + 4)
      ..lineTo(w - foldInset / 2, bottom)
      ..close();
    canvas.drawPath(left, fill);
    canvas.drawPath(right, fill);
    canvas.drawLine(Offset(foldInset, top + 4),
        Offset(foldInset / 2, bottom), crease);
    canvas.drawLine(Offset(w - foldInset, top + 4),
        Offset(w - foldInset / 2, bottom), crease);
  }

  @override
  bool shouldRepaint(_OrigamiFoldPainter old) =>
      old.top != top ||
      old.barH != barH ||
      old.dark != dark ||
      old.foldInset != foldInset;
}
