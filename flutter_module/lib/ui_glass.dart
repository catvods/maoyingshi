import 'dart:async';
import 'dart:ui';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import 'bottom_nav_style.dart';
import 'ui_style.dart';

export 'ui_style.dart' show GlassParams;

/// Global UI configuration shared by every Flutter screen in the app:
/// the liquid-glass parameters and the user's theme colors.
///
/// Both are owned by the host (Setting + ThemeController) and delivered
/// over a raw MethodChannel registered by C1ScreenActivity, mirroring
/// the c1_relaunch pattern (no Pigeon contract). Loaded once in main()
/// before runApp, refreshed whenever a top route is asserted (so
/// returning from a native editor or a settings toggle is picked up)
/// and after the personal page changes a glass setting.
///
/// Before this existed, only the home screen received the glass
/// parameters (in its B11 snapshot) and the Flutter theme was a
/// hard-coded seed color, so the liquid-glass switch governed one
/// screen and the native theme-color editor changed nothing the
/// Flutter UI painted.
class UiConfig {
  const UiConfig({
    required this.glassEnabled,
    required this.globalGlassEnabled,
    required this.globalBlur,
    required this.globalTranslucency,
    required this.glassBlur,
    required this.glassDistortion,
    required this.glassTranslucency,
    required this.glassDispersion,
    required this.darkMode,
    required this.scheme,
    this.onWallpaper = const Color(0xFFFFFFFF),
    this.onWallpaperVariant = const Color(0xCCFFFFFF),
  });

  /// Liquid glass master switch (Setting.isLiquidGlass). Gates the
  /// home bottom bar's own glass; the all-components surfaces key
  /// off [globalGlassEnabled] instead, so the two switch separately.
  final bool glassEnabled;

  /// Global glass switch (Setting.isGlassGlobal, default off): the
  /// all-components [GlassSurface] treatment on cards, bars and
  /// chips across the Flutter UI. Independent of [glassEnabled] —
  /// and its parameters are independent too: [globalBlur] and
  /// [globalTranslucency] below, never the bar's values.
  final bool globalGlassEnabled;

  /// Backdrop blur sigma in dp for the global surfaces
  /// (Setting.getGlassGlobalBlur, 0..40).
  final double globalBlur;

  /// Translucency 0..1 for the global surfaces
  /// (Setting.getGlassGlobalTranslucency / 100).
  final double globalTranslucency;

  /// Backdrop blur sigma in dp (Setting.getGlassBlur, 0..40).
  final double glassBlur;

  /// Lens distortion dp (Setting.getGlassDistortion, 0..30). The
  /// shared surface does not refract; the home bar keeps its own
  /// lens. Retained here so every consumer reads one config object.
  final double glassDistortion;

  /// Translucency 0..1 (Setting.getGlassTranslucency / 100).
  final double glassTranslucency;

  /// Chromatic fringe flag (Setting.isGlassDispersion). Retained
  /// in the config contract; the rim gradient it once tinted was
  /// removed (it read as a gray band), so nothing consumes it here.
  final bool glassDispersion;

  final bool darkMode;

  /// The user's theme colors as a Material color scheme, built from
  /// the host's current ThemeTokens. Null until the host answers, in
  /// which case main.dart falls back to its historical seed theme.
  final ColorScheme? scheme;

  /// Foreground for text drawn straight on the home wallpaper
  /// (native webhtvColorOnWallpaper / ...Variant). The built-in
  /// walls are dark in both modes, so this stays light even when
  /// the scheme is light: scheme onSurface over the default dream
  /// purple wall was near-black on near-black. Defaults mirror the
  /// native token values until the host answers.
  final Color onWallpaper;
  final Color onWallpaperVariant;

  /// Value equality so [loadUiConfig] can drop a re-delivered
  /// identical config instead of notifying every listener (the
  /// shell app rebuilds MaterialApp on each notification, and the
  /// lifecycle + platform-brightness triggers can both fire for
  /// one resume — an unconditional assignment turned that into a
  /// whole-app rebuild storm, and any host-side mode flip on the
  /// channel call could feed it back into itself).
  @override
  bool operator ==(Object other) =>
      other is UiConfig &&
      other.glassEnabled == glassEnabled &&
      other.globalGlassEnabled == globalGlassEnabled &&
      other.globalBlur == globalBlur &&
      other.globalTranslucency == globalTranslucency &&
      other.glassBlur == glassBlur &&
      other.glassDistortion == glassDistortion &&
      other.glassTranslucency == glassTranslucency &&
      other.glassDispersion == glassDispersion &&
      other.darkMode == darkMode &&
      other.scheme == scheme &&
      other.onWallpaper == onWallpaper &&
      other.onWallpaperVariant == onWallpaperVariant;

  @override
  int get hashCode => Object.hash(
        glassEnabled,
        globalGlassEnabled,
        globalBlur,
        globalTranslucency,
        glassBlur,
        glassDistortion,
        glassTranslucency,
        glassDispersion,
        darkMode,
        scheme,
        onWallpaper,
        onWallpaperVariant,
      );

  /// Defaults matching the host's own defaults, used before the first
  /// channel answer (and if the channel is unavailable).
  factory UiConfig.fallback() => const UiConfig(
        glassEnabled: true,
        globalGlassEnabled: false,
        globalBlur: 10,
        globalTranslucency: 0.5,
        glassBlur: 10,
        glassDistortion: 30,
        glassTranslucency: 0.5,
        glassDispersion: false,
        darkMode: false,
        scheme: null,
      );

  /// The tint alpha the native liquid-glass formula assigns the
  /// surface color (LiquidGlassConfig via the home bar): stronger tint
  /// when translucency is low.
  double get tintAlpha => (0.4 * (2 - 2 * glassTranslucency)).clamp(0.05, 0.8);

  /// True when glass surfaces should actually blur.
  bool get glassActive => glassEnabled && glassBlur > 0;

  /// Face alphas for the global surfaces, by category
  /// (GlassParams targets): each travels the full slider from
  /// opaque at translucency 0% to its target at 100% — panel
  /// 1 - 0.70t (0.30 at full), chrome 0.35, row 0.42, chip
  /// 0.50, selected 0.55. User 2026-12-29: 透明度 100 真透；
  /// the old readability floors (tint pinned at 0.80-0.94)
  /// are gone. Anti-ghosting is carried by backdrop blur
  /// (floating surfaces keep a minimum sigma, see
  /// [GlassSurface]) and by the scrim ([glassBarrierColor]),
  /// not by refusing to go transparent. Glass off: callers
  /// paint the solid colour and never read these.
  double get panelAlpha =>
      GlassParams.alphaAt(GlassParams.panelFullAlpha, globalTranslucency);
  double get chromeAlpha =>
      GlassParams.alphaAt(GlassParams.chromeFullAlpha, globalTranslucency);
  double get rowAlpha =>
      GlassParams.alphaAt(GlassParams.rowFullAlpha, globalTranslucency);
  double get chipAlpha =>
      GlassParams.alphaAt(GlassParams.chipFullAlpha, globalTranslucency);
  double get selectedAlpha =>
      GlassParams.alphaAt(GlassParams.selectedFullAlpha, globalTranslucency);

  /// Panel alpha under its historical name.
  double get globalTintAlpha => panelAlpha;

  /// True when the all-components glass treatment is on: the global
  /// switch alone decides, exactly like the liquid-glass switch on
  /// the bar. Blur 0 keeps the tint, rim and translucency (a clear
  /// glass plate) instead of silently switching the whole treatment
  /// off and taking the translucency slider with it. The shared
  /// surfaces key off this, never off [glassActive], so the bottom
  /// bar's switch can neither enable nor disable them.
  bool get globalGlassActive => globalGlassEnabled;
}

/// The live configuration. Widgets that paint glass surfaces listen to
/// this, so flipping the switch repaints every screen at once.
final ValueNotifier<UiConfig> uiConfig =
    ValueNotifier<UiConfig>(UiConfig.fallback());

/// Component fine-tuning declared by the live merged theme
/// (editor 组件细调）: card shadow depth, home font scale, home
/// spacing scale and category-chip shape. Defaults are the stock
/// look; merged_theme.dart republishes this whenever the applied
/// record changes, so every consumer repaints live.
class ThemeFineTune {
  const ThemeFineTune({
    this.cardShadow = 0,
    this.fontScale = 1.0,
    this.spacingScale = 1.0,
    this.chipShape = 'auto',
  });

  /// Poster-card shadow blur/offset scale; 0 = stock (no added
  /// shadow), up to 24.
  final double cardShadow;

  /// Home text scale multiplier, 0.85–1.3.
  final double fontScale;

  /// Home grid spacing multiplier, 0.6–1.8.
  final double spacingScale;

  /// auto (interface-style radius) / pill / rounded / square.
  final String chipShape;

  static const ThemeFineTune stock = ThemeFineTune();

  @override
  bool operator ==(Object other) =>
      other is ThemeFineTune &&
      other.cardShadow == cardShadow &&
      other.fontScale == fontScale &&
      other.spacingScale == spacingScale &&
      other.chipShape == chipShape;

  @override
  int get hashCode =>
      Object.hash(cardShadow, fontScale, spacingScale, chipShape);
}

final ValueNotifier<ThemeFineTune> themeFineTune =
    ValueNotifier<ThemeFineTune>(ThemeFineTune.stock);

const MethodChannel _uiConfigChannel =
    MethodChannel('com.github.maoyingshi.osc.tv/ui_config');

Color _argb(Object? value) =>
    Color(((value as num?)?.toInt() ?? 0) & 0xFFFFFFFF);

bool _uiConfigLoadInFlight = false;
bool _uiConfigLoadPending = false;

/// Fetches the current configuration from the host and publishes it.
/// Never throws: on any failure the previous config stays in place.
///
/// Concurrent calls coalesce: the lifecycle-resumed and
/// platform-brightness triggers (main.dart) plus route assertions
/// can all fire for one return to the foreground, and each used to
/// run its own channel round-trip and republish. One load runs at
/// a time; a call that arrives mid-flight schedules exactly one
/// follow-up so the last trigger still wins.
Future<void> loadUiConfig() async {
  if (_uiConfigLoadInFlight) {
    _uiConfigLoadPending = true;
    return;
  }
  _uiConfigLoadInFlight = true;
  try {
    await _loadUiConfigOnce();
  } finally {
    _uiConfigLoadInFlight = false;
    if (_uiConfigLoadPending) {
      _uiConfigLoadPending = false;
      await loadUiConfig();
    }
  }
}

Future<void> _loadUiConfigOnce() async {
  try {
    final Map<Object?, Object?>? map =
        await _uiConfigChannel.invokeMapMethod<Object?, Object?>(
      'getUiConfig',
    );
    if (map == null) return;
    // Finite-and-clamped numeric field: NaN slips through
    // double.clamp untouched, so finiteness is checked first.
    double field(String key, double fallback, double lo, double hi) {
      final double? value = (map[key] as num?)?.toDouble();
      if (value == null || !value.isFinite) return fallback;
      return value.clamp(lo, hi).toDouble();
    }

    final bool dark = map['darkMode'] == true;
    final ColorScheme scheme = ColorScheme(
      brightness: dark ? Brightness.dark : Brightness.light,
      primary: _argb(map['primary']),
      onPrimary: _argb(map['onPrimary']),
      primaryContainer: _argb(map['primaryContainer']),
      onPrimaryContainer: _argb(map['onPrimaryContainer']),
      secondary: _argb(map['secondary']),
      onSecondary: _argb(map['onSecondary']),
      secondaryContainer: _argb(map['secondaryContainer']),
      onSecondaryContainer: _argb(map['onSecondaryContainer']),
      tertiary: _argb(map['tertiary']),
      onTertiary: _argb(map['onTertiary']),
      error: _argb(map['error']),
      onError: _argb(map['onError']),
      errorContainer: _argb(map['errorContainer']),
      onErrorContainer: _argb(map['onErrorContainer']),
      surface: _argb(map['surface']),
      onSurface: _argb(map['onSurface']),
      onSurfaceVariant: _argb(map['onSurfaceVariant']),
      outline: _argb(map['outline']),
      outlineVariant: _argb(map['outlineVariant']),
      surfaceContainerLowest: _argb(map['surfaceContainerLowest']),
      surfaceContainerLow: _argb(map['surfaceContainerLow']),
      surfaceContainer: _argb(map['surfaceContainer']),
      surfaceContainerHigh: _argb(map['surfaceContainerHigh']),
      surfaceContainerHighest: _argb(map['surfaceContainerHighest']),
      surfaceDim: _argb(map['surfaceDim']),
      surfaceBright: _argb(map['surfaceBright']),
      inverseSurface: _argb(map['inverseSurface']),
      onInverseSurface: _argb(map['inverseOnSurface']),
      inversePrimary: _argb(map['inversePrimary']),
      scrim: _argb(map['scrim']),
      shadow: _argb(map['shadow']),
    );
    final UiConfig next = UiConfig(
      glassEnabled: map['glassEnabled'] == true,
      globalGlassEnabled: map['glassGlobalEnabled'] == true,
      // Blur/distortion are clamped to their setting ranges here,
      // at the boundary: consumers feed them into backdrop-filter
      // sigmas and lens scales, where a corrupt host value
      // (negative, huge, NaN via a hand-edited store) is a paint
      // error or a native raster blow-up, not a look.
      globalBlur: field('glassGlobalBlurDp', 10, 0, 40),
      globalTranslucency: field('glassGlobalTranslucency', 50, 0, 100) / 100,
      glassBlur: field('glassBlurDp', 10, 0, 40),
      glassDistortion: field('glassDistortionDp', 30, 0, 30),
      glassTranslucency: field('glassTranslucency', 50, 0, 100) / 100,
      glassDispersion: map['glassDispersion'] == true,
      darkMode: dark,
      scheme: scheme,
      onWallpaper: map['onWallpaper'] == null
          ? const Color(0xFFFFFFFF)
          : _argb(map['onWallpaper']),
      onWallpaperVariant: map['onWallpaperVariant'] == null
          ? const Color(0xCCFFFFFF)
          : _argb(map['onWallpaperVariant']),
    );
    // Identical re-delivery (resume + brightness + route triggers
    // for one foreground return) must not notify: every listener
    // rebuilds, the shell app included.
    uiGlassAlpha = next.globalGlassActive ? next.panelAlpha : 0;
    if (next != uiConfig.value) uiConfig.value = next;
  } catch (_) {
    // Keep the previous config; a later route assertion retries.
  }
}

/// Marks a subtree whose backdrop is already being blurred by an
/// ancestor [GlassSurface]. A nested [GlassSurface] inside the scope
/// paints its tint and rim only, without a second [BackdropFilter]:
/// stacked backdrop filters over an already-blurred backdrop buy
/// nothing visually, cost a full extra blur pass each, and were a
/// prime suspect in the stutter that got the first all-components
/// glass rollout reverted.
class _GlassBlurScope extends InheritedWidget {
  const _GlassBlurScope({
    required this.depth,
    required this.compositeAlpha,
    required super.child,
  });

  /// How many glass surfaces already wrap this subtree.
  final int depth;

  /// Composite face alpha of the wrapping surfaces. A nested
  /// surface solves its own alpha from this (GlassParams
  /// .innerAlpha) so the stack composites to the nested
  /// category's target instead of multiplying toward opaque.
  final double compositeAlpha;

  static _GlassBlurScope? of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<_GlassBlurScope>();

  @override
  bool updateShouldNotify(_GlassBlurScope oldWidget) =>
      oldWidget.depth != depth ||
      oldWidget.compositeAlpha != compositeAlpha;
}

/// A surface painted with the app's liquid glass when the global
/// glass switch is on, and with its plain solid color when it is
/// off.
///
/// Mirrors the home bar's recipe (b8-home-glass): a backdrop blur
/// under a translucent tint of the surface color, framed by a
/// defined 1px rim (no highlight gradient — a sheen read as a
/// gray band on every surface and was removed), floating on a
/// soft drop shadow (see [_glassShadows]). The depth comes from
/// outside the surface — the shadow it casts and the rim — never
/// from anything painted across its face. The frame is
/// mode-aware: white in dark mode, black in light mode, each at
/// an alpha chosen to stay clearly visible — a white-only frame
/// is invisible on light glass at any alpha, and a flat 1px
/// hairline reads as an edge, never as a band. Glass off (or
/// blur 0) renders the
/// exact solid surface the caller would have painted before, so the
/// switch is a pure appearance change. The on/off, the blur and
/// the tint all come from the global glass parameters (their own
/// Setting values), never from the bottom bar's chain.
///
/// Performance shape (scrolling lists stuttered with the switch
/// on):
/// - The glass result is wrapped in a [RepaintBoundary], so one
///   list row's repaint never invalidates its neighbours.
/// - A surface measured below the blur threshold (see
///   [_glassBlurMinHeight] / [_glassBlurMinArea]) skips its
///   [BackdropFilter] and paints tint + frame only: at that size
///   a blur is indistinguishable from the tint, while every
///   filter still costs a full save-layer blur pass. The poster
///   badges and title strips on media cards are the main case —
///   a scrolling grid used to carry up to three backdrop
///   filters per card.
/// - The drop shadow follows the same split: only a surface
///   that really blurs casts one. Below-threshold and nested
///   surfaces stay shadowless, so dense lists of small glass
///   chips and badges pay no shadow raster at all.
/// - A surface inside a scrollable never gets a
///   [BackdropFilter] at all — not while scrolling, not at
///   rest. It paints tint + frame + shadow only. The single
///   bounded exception is a [GlassSurface.scrollBlur] opt-in:
///   one large grouped card per settings group, sigma capped
///   at [GlassParams.scrollBlurSigma] behind a high tint
///   floor, so the card frosts the soft page background for
///   real without a filter per row. This is
///   the third iteration of the scroll behaviour and the
///   first that is actually stable on device: per-row
///   backdrop filters ghosted neighbour text through the
///   tint while the list moved (the backdrop a row samples
///   includes the rows around it), dropping the filter
///   mid-scroll flashed on the mount/unmount frame, and
///   fading the sigma in and out still ghosted, because a
///   changing sigma over moving content smears offset text
///   for the whole fade. No timing tweak fixes a filter
///   whose backdrop is the moving list itself, so list
///   surfaces simply do not filter. The tint alpha, rim
///   and shadow are unchanged, so a row still reads as a
///   glass plate; only the backdrop behind it stays sharp
///   instead of blurred. Real blur remains where the
///   backdrop is not the moving content: fixed chrome
///   that content scrolls under (app bars, opted in with
///   [GlassSurface.keepBlurWhileScrolling]) and surfaces
///   outside any scrollable (dialogs). There the global
///   blur setting still applies, capped at
///   [_glassBlurMaxSigma]: past that the blur is visually
///   saturated behind the tint, while the kernel cost
///   keeps growing.
class GlassSurface extends StatefulWidget {
  const GlassSurface({
    super.key,
    required this.child,
    this.borderRadius,
    this.solidColor,
    this.tintColor,
    this.padding,
    this.showRim = true,
    this.keepBlurWhileScrolling = false,
    this.fullTintAlpha = 0,
    this.shadow = true,
    this.frosted = false,
    this.scrollBlur = false,
  });

  final Widget child;
  final BorderRadiusGeometry? borderRadius;

  /// Color painted when glass is off. Defaults to the theme surface.
  final Color? solidColor;

  /// Base color the glass tint is derived from. Defaults to
  /// [solidColor].
  final Color? tintColor;
  final EdgeInsetsGeometry? padding;
  final bool showRim;

  /// Blur even though an ancestor is a scrollable. For fixed
  /// chrome that content scrolls under (app-bar flexible
  /// spaces): one such surface is cheap, and its blur over
  /// the passing content is the effect itself. List-content
  /// surfaces leave this false and never backdrop-blur.
  final bool keepBlurWhileScrolling;

  /// Face alpha at translucency 100% for this surface's
  /// category (GlassParams targets: panel 0.30, chrome 0.35,
  /// row 0.42, chip 0.50, selected 0.55); the slider travels
  /// opaque -> this value over its full range. 0 = pick by
  /// context (chrome / scrolling row / panel). Nested inside
  /// another glass surface the painted alpha is solved from
  /// the ancestor composite so the stack lands on this
  /// category's alpha, not on the product of both layers.
  final double fullTintAlpha;

  /// Cast the glass drop shadow (sticky bars that must sit
  /// flush turn this off while not overlapping content).
  final bool shadow;

  /// Frost even while the global glass switch is off, with the
  /// fixed [GlassParams] frost sigma/tint (white glass in
  /// light mode, deep glass in dark mode). For surfaces whose
  /// glass identity belongs to the interface style itself —
  /// the iOS settings grouped card — the way the iOS chrome
  /// already frosts with the switch off. With the switch on
  /// the user's blur/translucency sliders drive it instead,
  /// so the switch still governs strength, never existence.
  final bool frosted;

  /// Real backdrop blur even inside a scrollable, bounded to
  /// [GlassParams.scrollBlurSigma]. Opt-in for ONE large
  /// surface per group (the settings grouped card), never for
  /// list rows: per-row filters sampled the moving list
  /// itself and ghosted/stuttered (run 116), while one filter
  /// per group over the soft page background at a capped
  /// sigma and a high tint floor is the reference card's
  /// actual frost. Every other in-scrollable surface keeps
  /// the filterless tint+rim+shadow path.
  final bool scrollBlur;

  @override
  State<GlassSurface> createState() => _GlassSurfaceState();
}

/// Painted height under which a [GlassSurface] skips its backdrop
/// blur: 32dp is about three times the default sigma (10), so the
/// whole surface is edge and the blur has nothing left to soften
/// that the tint does not already cover.
const double _glassBlurMinHeight = 32;

/// Painted area under which a [GlassSurface] skips its backdrop
/// blur even when it is tall enough: 8192dp² (say 128×64) is
/// about the smallest patch whose blur reads as more than its
/// tint.
const double _glassBlurMinArea = 8192;

/// Effective backdrop-blur sigma cap. The setting runs to 40,
/// but behind the tint a sigma-24 blur is already saturated —
/// 24 and 40 are indistinguishable on these surfaces — while
/// the blur kernel cost keeps scaling with sigma. Capping
/// keeps the top of the slider from multiplying the per-frame
/// cost of every surface on screen for no visible gain.
const double _glassBlurMaxSigma = 24;

class _GlassSurfaceState extends State<GlassSurface> {
  final GlobalKey _surfaceKey = GlobalKey();

  /// Whether any ancestor is a [Scrollable]. Such a surface
  /// never backdrop-blurs (see the class doc): its backdrop
  /// would be the moving list content itself. Fixed chrome
  /// opts out of the check with
  /// [GlassSurface.keepBlurWhileScrolling] — an app bar sits
  /// over the scrollable, not in it, but some bars are built
  /// inside the scroll view's subtree, and their blur over
  /// the passing content is the effect itself.
  bool _inScrollable = false;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    bool found = false;
    if (!widget.keepBlurWhileScrolling) {
      context.visitAncestorElements((Element element) {
        if (element.widget is Scrollable) {
          found = true;
          return false;
        }
        return true;
      });
    }
    _inScrollable = found;
  }

  /// Whether the last measured painted size fell below the blur
  /// threshold. Starts false (blur, the historical behaviour);
  /// a small surface settles into tint-only a frame after it is
  /// first laid out — an invisible swap at that size.
  bool _belowBlurThreshold = false;
  bool _measureQueued = false;

  /// Schedules a one-off painted-size read after the next frame.
  /// Called from the builder below, so config flips and parent
  /// rebuilds re-measure; the queued flag keeps it to one
  /// callback per frame, and state only changes when the
  /// verdict flips.
  void _queueMeasure() {
    if (_measureQueued) return;
    _measureQueued = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _measureQueued = false;
      if (!mounted) return;
      final Size? size = _surfaceKey.currentContext?.size;
      if (size == null) return;
      final bool small = size.height < _glassBlurMinHeight ||
          size.width * size.height < _glassBlurMinArea;
      if (small != _belowBlurThreshold) {
        setState(() => _belowBlurThreshold = small);
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    // Whether an ancestor GlassSurface is already blurring the
    // backdrop; read here because the builder below runs under this
    // widget, where the scope it installs must not count itself.
    final _GlassBlurScope? scope = _GlassBlurScope.of(context);
    final int depth = scope?.depth ?? 0;
    final double outerAlpha = scope?.compositeAlpha ?? 0;
    final bool nested = depth > 0;
    // Listens to the interface style too: under iOS the fixed
    // chrome (keepBlurWhileScrolling app-bar surfaces) is frosted
    // even when the global glass switch is off — through this
    // same single BackdropFilter, so iOS frost and global glass
    // never stack two blurs. List-content surfaces stay solid
    // under iOS
    // (grouped rows are opaque on iOS too), so no per-row blur
    // cost appears.
    return ListenableBuilder(
      listenable: Listenable.merge(
          <Listenable>[uiConfig, uiStyle, themeFineTune]),
      builder: (BuildContext context, Widget? _) {
        final UiConfig cfg = uiConfig.value;
        // Frost only while the global switch is off: switch on with
        // blur 0 is the user's clear-glass choice, not a cue to bring
        // the fixed frost back.
        final bool iosFrost = uiStyle.value == UiStyle.ios &&
            widget.keepBlurWhileScrolling &&
            !cfg.globalGlassEnabled;
        // Style-owned frost (iOS grouped card): same fixed
        // treatment as the iOS chrome frost, but the surface
        // keeps its soft shadow and may sit in a scrollable.
        final bool styleFrost =
            widget.frosted && !cfg.globalGlassEnabled;
        final bool fixedFrost = iosFrost || styleFrost;
        final BorderRadiusGeometry radius =
            widget.borderRadius ?? BorderRadius.zero;
        final Color solid =
            widget.solidColor ?? Theme.of(context).colorScheme.surface;
        if (!cfg.globalGlassActive && !fixedFrost) {
          return Container(
            decoration: BoxDecoration(color: solid, borderRadius: radius),
            padding: widget.padding,
            child: widget.child,
          );
        }
        _queueMeasure();
        final Color base = widget.tintColor ?? solid;
        // A fully transparent face means "no plate" (the home
        // sticky category bar at rest, floating over the
        // wallpaper). Colors.transparent is black at alpha 0,
        // so feeding it through withAlpha(tintAlpha) below
        // painted a translucent BLACK band across the bar
        // whenever the global glass was on — the category-bar
        // black strip. A clear face stays clear: no tint, no
        // brightness lift, no shadow of an invisible plate.
        final bool clearFace = base.a == 0;
        // Category target at translucency 100%: explicit
        // fullTintAlpha wins, else chrome (fixed bar) / row
        // (in a scrollable) / panel. The painted alpha travels
        // opaque -> target over the whole slider; nested, it is
        // solved from the ancestor composite so the stack lands
        // on the category alpha instead of stacking toward
        // opaque (panel 0.30 + chip face = chip 0.50 composite,
        // not 0.65). iOS frost (glass off, style identity) keeps
        // its fixed tint — the one exception to opaque-off.
        final double fullAlpha = widget.fullTintAlpha.isFinite &&
                widget.fullTintAlpha > 0
            ? widget.fullTintAlpha.clamp(0.0, 1.0).toDouble()
            : widget.keepBlurWhileScrolling
                ? GlassParams.chromeFullAlpha
                : _inScrollable
                    ? GlassParams.rowFullAlpha
                    : GlassParams.panelFullAlpha;
        final double targetAlpha =
            GlassParams.alphaAt(fullAlpha, cfg.globalTranslucency);
        final double tintAlpha = iosFrost
            ? 0.72
            : styleFrost
                ? (cfg.darkMode
                    ? GlassParams.frostTintDark
                    : GlassParams.frostTintLight)
                : nested
                    ? GlassParams.innerAlpha(targetAlpha, outerAlpha)
                    : targetAlpha;
        final double compositeAlpha = fixedFrost
            ? tintAlpha
            : 1 - (1 - outerAlpha) * (1 - tintAlpha);
        final double brightness = fixedFrost
            ? 0.0
            : (0.5 - cfg.globalTranslucency).clamp(0.0, 0.5) * 0.12;
        final Widget stack = Stack(
          children: [
            Positioned.fill(
              child: Container(
                // Embossed glass face: a whisper of vertical
                // gradient (lit top, shaded foot) instead of a
                // flat tint, so buttons/capsules/poster title
                // strips read raised. Subtle enough to never
                // read as a band; alpha floor unchanged.
                decoration: clearFace
                    ? null
                    : BoxDecoration(
                        gradient: LinearGradient(
                          begin: Alignment.topCenter,
                          end: Alignment.bottomCenter,
                          colors: <Color>[
                            // Face-gradient contrast scales with
                            // translucency over its full range.
                            Color.lerp(
                                    base,
                                    Colors.white,
                                    (cfg.darkMode ? 0.08 : 0.12) +
                                        (cfg.darkMode ? 0.18 : 0.26) *
                                            cfg.globalTranslucency)!
                                .withAlpha((tintAlpha * 255).round()),
                            base.withAlpha((tintAlpha * 255).round()),
                            Color.lerp(
                                    base,
                                    Colors.black,
                                    (cfg.darkMode ? 0.06 : 0.04) +
                                        (cfg.darkMode ? 0.14 : 0.10) *
                                            cfg.globalTranslucency)!
                                .withAlpha((tintAlpha * 255).round()),
                          ],
                          stops: const <double>[0.0, 0.45, 1.0],
                        ),
                      ),
                color: clearFace ? Colors.transparent : null,
              ),
            ),
            if (!clearFace && brightness > 0.001)
              Positioned.fill(
                child: Container(
                  color: Colors.white.withAlpha((brightness * 255).round()),
                ),
              ),
            Padding(
              padding: widget.padding ?? EdgeInsets.zero,
              child: widget.child,
            ),
            if (widget.showRim)
              Positioned.fill(
                child: IgnorePointer(
                  child: Container(
                    decoration: BoxDecoration(
                      // No borderRadius here: the rim sides carry
                      // different colours, and BoxDecoration asserts
                      // a uniform border when a radius is given.
                      // The ClipRRect around the stack already
                      // rounds the corners.
                      // Emboss rim: bright top edge catching the
                      // light, shaded bottom edge, shared frame
                      // colour on the sides.
                      border: Border(
                        top: BorderSide(
                          color: Colors.white
                              .withAlpha(cfg.darkMode ? 180 : 245),
                          width: 1,
                        ),
                        bottom: BorderSide(
                          color: Colors.black
                              .withAlpha(cfg.darkMode ? 130 : 72),
                          width: 1,
                        ),
                        left: BorderSide(
                          color: _glassFrameColor(
                            cfg.darkMode,
                            Theme.of(context).colorScheme,
                          ),
                          width: 1,
                        ),
                        right: BorderSide(
                          color: _glassFrameColor(
                            cfg.darkMode,
                            Theme.of(context).colorScheme,
                          ),
                          width: 1,
                        ),
                      ),
                      // No sheen band across the face (user
                      // rejected it as a gray stripe); the only
                      // highlight is the 1px top inset line below,
                      // the reference panel's edge light.
                    ),
                  ),
                ),
              ),
            if (widget.showRim)
              Positioned(
                top: 1,
                left: 12,
                right: 12,
                height: 1,
                child: IgnorePointer(
                  child: Container(
                    decoration: BoxDecoration(
                      gradient: LinearGradient(
                        colors: <Color>[
                          Colors.white.withAlpha(0),
                          Colors.white.withAlpha(cfg.darkMode ? 150 : 220),
                          Colors.white.withAlpha(0),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
            if (widget.showRim)
              Positioned(
                bottom: 1,
                left: 12,
                right: 12,
                height: 1,
                child: IgnorePointer(
                  child: Container(
                    decoration: BoxDecoration(
                      gradient: LinearGradient(
                        colors: <Color>[
                          Colors.black.withAlpha(0),
                          Colors.black.withAlpha(cfg.darkMode ? 110 : 56),
                          Colors.black.withAlpha(0),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
          ],
        );
        // Anti-nesting: inside an already-blurred GlassSurface, add
        // only the tint/rim layer — no second BackdropFilter (see
        // _GlassBlurScope). Below-threshold surfaces and surfaces
        // inside a scrollable take the same filterless path (see
        // _glassBlurMinHeight and the class doc). The scope is
        // installed whenever this surface would blur, so a nested
        // surface never starts a second filter. A small tint-only
        // surface installs no scope, so its children still blur
        // if they need to.
        // Blur sigma scales with translucency (0.35x at 0% to
        // 1.65x at 100%, still capped below). Floating surfaces
        // (dialogs/sheets/panels/chrome — anything not list
        // content) also keep a minimum sigma that grows with
        // translucency (12t, even at blur setting 0): at panel
        // alpha 0.30 the backdrop text must be frosted into
        // light/shade, not readable ghost text （防叠字）. At
        // translucency 0 the face is opaque and the minimum is
        // 0, so 0% stays a solid plate with no filter cost.
        final double minSigma = fixedFrost || _inScrollable
            ? 0
            : 12 * cfg.globalTranslucency;
        final double scrollMinSigma = widget.scrollBlur && _inScrollable
            ? 8 * cfg.globalTranslucency
            : 0;
        final double sigma = fixedFrost
            ? (widget.scrollBlur
                ? GlassParams.scrollBlurSigma
                : GlassParams.frostSigma)
            : (cfg.globalBlur * (0.35 + 1.3 * cfg.globalTranslucency))
                .clamp(
                  minSigma > scrollMinSigma ? minSigma : scrollMinSigma,
                  // In-scrollable opt-in blur stays bounded
                  // however high the slider sits (see
                  // [GlassParams.scrollBlurSigma]).
                  widget.scrollBlur && _inScrollable
                      ? GlassParams.scrollBlurSigma
                      : _glassBlurMaxSigma,
                );
        // Blur 0: tint + rim + shadow only, no save-layer filter
        // pass for a sigma that blurs nothing. In a scrollable
        // only a [GlassSurface.scrollBlur] opt-in (one grouped
        // card per group) filters; rows never do (run 116).
        final bool wouldBlur = sigma > 0 &&
            !nested &&
            !_belowBlurThreshold &&
            (!_inScrollable || widget.scrollBlur);
        // No animation, no scroll listener, no mount/unmount
        // transitions: a surface either always filters (fixed
        // chrome, dialogs) or never does (anything in a
        // scrollable). The tree shape is constant for the
        // surface's whole life, so scrolling cannot flash,
        // ghost or re-rasterise it.
        // Blur layer sits BEHIND the tint/foreground stack, never
        // wrapping it: a BackdropFilter around the whole stack puts
        // text/icons inside its save-layer, and at fractional
        // offsets that raster softens glyphs (字体图标发虚).
        // Foreground must paint outside the filter, sharp.
        final Widget body = wouldBlur
            ? Stack(
                children: <Widget>[
                  Positioned.fill(
                    child: BackdropFilter(
                      filter:
                          ImageFilter.blur(sigmaX: sigma, sigmaY: sigma),
                      child: const SizedBox.expand(),
                    ),
                  ),
                  stack,
                ],
              )
            : stack;
        final Widget scoped = _GlassBlurScope(
          depth: depth + 1,
          compositeAlpha: clearFace ? outerAlpha : compositeAlpha,
          child: body,
        );
        // RepaintBoundary: in a scrolling list each surface's
        // glass becomes its own layer, so a neighbour's repaint
        // (a splash, a progress tick) never re-rasterises it.
        // The DecoratedBox paints only the drop shadow (no fill —
        // the tint stack inside owns the face), outside the
        // ClipRRect so the shadow is never clipped away; it is
        // part of this surface's own layer, so it scrolls and
        // repaints with the surface and nothing else.
        return RepaintBoundary(
          child: DecoratedBox(
            decoration: BoxDecoration(
              borderRadius: radius,
              // The shadow follows size, not blur: a large
              // list surface keeps its drop shadow even
              // though it no longer backdrop-blurs, so the
              // glass plate depth survives the change.
              boxShadow: _glassShadows(
                cfg.darkMode,
                cast: widget.shadow && !clearFace && !nested && !iosFrost,
                small: _belowBlurThreshold,
                strength: fixedFrost
                    ? 1.0
                    : 0.55 + 0.75 * cfg.globalTranslucency,
              ),
            ),
            child: ClipRRect(
              key: _surfaceKey,
              borderRadius: radius,
              child: scoped,
            ),
          ),
        );
      },
    );
  }
}

/// The background color for a Material-style button or chip whose
/// style only takes a color: the chip-category glass tint while
/// the global glass switch is on (opaque at translucency 0%,
/// alpha 0.50 at 100%), the plain solid color while it is off.
/// Large surfaces should use [GlassSurface] so they get the real
/// backdrop blur.
Color glassButtonColor(BuildContext context, Color base) {
  final UiConfig cfg = uiConfig.value;
  if (!cfg.globalGlassActive) return base;
  return base.withValues(alpha: cfg.chipAlpha);
}

/// The foreground paired with a [glassButtonColor] fill, chosen
/// by measured contrast: the fill's effective colour is
/// estimated by blending the chip tint over the page surface,
/// and whichever of [onBase] / [base] reads better wins.
Color glassButtonForeground(BuildContext context, Color base, Color onBase) {
  final UiConfig cfg = uiConfig.value;
  if (!cfg.globalGlassActive) return onBase;
  final Color fill = base.withValues(alpha: cfg.chipAlpha);
  final Color effective =
      Color.alphaBlend(fill, Theme.of(context).colorScheme.surface);
  double contrast(Color foreground) {
    final double a = foreground.computeLuminance();
    final double b = effective.computeLuminance();
    final double hi = a > b ? a : b;
    final double lo = a > b ? b : a;
    return (hi + 0.05) / (lo + 0.05);
  }

  return contrast(onBase) >= contrast(base) ? onBase : base;
}

/// Barrier scrim for showDialog / showModalBottomSheet: while
/// the global glass is on, darkness follows translucency
/// (0.18 at 0% to 0.52 at 100%) so the page behind a truly
/// transparent panel is dimmed into shade instead of readable
/// ghost text; glass off keeps the stock barrier (null).
Color? glassBarrierColor() {
  final UiConfig cfg = uiConfig.value;
  if (!cfg.globalGlassActive) return null;
  return Colors.black.withValues(alpha: 0.18 + 0.34 * cfg.globalTranslucency);
}

/// The glass face colour for a solid control face that only
/// takes a colour (selected tabs/cells, editor panels, code
/// editor face): the plain [base] while the global glass switch
/// is off (opaque, zero change), its category tint while on —
/// opaque at translucency 0%, [fullAlpha] at 100% (row 0.42 by
/// default).
Color glassFaceColor(
  BuildContext context,
  Color base, {
  double fullAlpha = GlassParams.rowFullAlpha,
}) {
  final UiConfig cfg = uiConfig.value;
  if (!cfg.globalGlassActive) return base;
  return base.withValues(
      alpha: GlassParams.alphaAt(fullAlpha, cfg.globalTranslucency));
}

/// [glassFaceColor] for a selected face: alpha 0.55 at
/// translucency 100%, matching the selected chip / segmented /
/// tab faces in the component theme (ui_style.dart
/// glassifyTheme).
Color glassSelectedColor(BuildContext context, Color base) =>
    glassFaceColor(context, base, fullAlpha: GlassParams.selectedFullAlpha);

/// RefreshIndicator disc face: null while the global glass is
/// off (the stock disc, zero change), a selected-category
/// glass tint while on.
Color? glassRefreshBackgroundColor(BuildContext context) {
  if (!uiConfig.value.globalGlassActive) return null;
  return glassFaceColor(
    context,
    Theme.of(context).colorScheme.surfaceContainerHigh,
    fullAlpha: GlassParams.selectedFullAlpha,
  );
}

/// A native design-layer face colour (peek_home_library
/// _card/_panel/cells): the theme's own translucent face
/// ([base] at its written [alpha]) while the global glass is
/// off; while on, the written alpha is the full-translucency
/// target — opaque at translucency 0%, the theme's alpha at
/// 100% — so design faces follow the slider like every other
/// face instead of being floored near-opaque.
Color glassDesignFace(Color base, double alpha) {
  final UiConfig cfg = uiConfig.value;
  if (!cfg.globalGlassActive) {
    return base.withValues(alpha: alpha);
  }
  return base.withValues(
      alpha: GlassParams.alphaAt(alpha, cfg.globalTranslucency));
}

/// The glass frame as a [Border] without a [BuildContext], for
/// the design-layer faces and small badges whose builders carry
/// no context: null while the global glass is off, the shared
/// 1px frame (dark/light from the live config) while on.
Border? glassDesignFrameBorder() {
  final UiConfig cfg = uiConfig.value;
  if (!cfg.globalGlassActive) return null;
  return Border.all(
    color: _glassFrameColor(cfg.darkMode, cfg.scheme),
    width: 1,
  );
}

/// The one frame color shared by [GlassSurface]'s rim and every
/// framed control below: white at alpha 72 in dark mode (the home
/// bar's alpha-36 rim, doubled, so it clearly reads), black at
/// alpha 36 in light mode — a white frame on light glass stays
/// invisible no matter the alpha, and a flat 1px hairline reads
/// as an edge, never as a band.
Color _glassFrameColor(bool darkMode, [ColorScheme? scheme]) {
  if (darkMode) return Colors.white.withAlpha(80);
  // Light glass (reference panel): the edge is a soft highlight,
  // not a dark hairline — white blended toward the scheme's
  // outline so it still separates from a light face, at an alpha
  // that reads over both dark wallpaper and light panels. A
  // black hairline read as a dirty edge on light glass.
  final Color outline = scheme?.outlineVariant ?? const Color(0xFFCAC4D0);
  return Color.lerp(Colors.white, outline, 0.35)!.withAlpha(190);
}

/// The drop shadow a [GlassSurface] casts — the surface's
/// depth cue, the way a glass plate floats over the content
/// under it: the shared soft diffuse shadow
/// (glassSoftShadow in ui_style.dart), faint in light mode
/// (a stronger gray pool under light glass read as dirt),
/// stronger in dark mode. Nothing is painted on the surface
/// itself for depth beyond the fine top highlight edge.
///
/// [cast] is false for surfaces that do not really blur
/// (below the size threshold, or nested inside an already
/// blurred surface): they get no shadow at all, keeping dense
/// lists of small surfaces free of shadow raster cost.
List<BoxShadow> _glassShadows(bool darkMode,
    {required bool cast, bool small = false, double strength = 1.0}) {
  if (!cast) return const <BoxShadow>[];
  if (small) {
    // Below-threshold chips/buttons: a cheap contact shadow so the
    // embossed face still lifts off the panel. One tight shadow,
    // no wide ambient layer — dense chip rows stay affordable.
    return <BoxShadow>[
      BoxShadow(
        color: Colors.black
            .withAlpha(((darkMode ? 72 : 30) * strength).round().clamp(0, 255)),
        offset: const Offset(0, 2),
        blurRadius: 6,
      ),
    ];
  }
  // The shared soft diffuse shadow (ui_style.dart
  // glassSoftShadow): the same shadow the grouped cards and
  // the bottom-bar capsule cast, so every glass plate in the
  // app floats at the same height.
  return glassSoftShadow(darkMode)
      .map((BoxShadow s) => s.copyWith(
            color: s.color.withAlpha(
                (s.color.a * 255 * strength).round().clamp(0, 255)),
          ))
      .toList();
}

/// The one embossed face gradient every button/chip/capsule shares:
/// lit top, base at 45%, shaded foot. Dark faces lift more and
/// shade less, light faces the reverse; [selected] strengthens
/// both ends so a picked cell reads raised, not just recoloured.
/// Alpha of [base] is preserved on every stop.
LinearGradient embossGradient(Color base, bool dark, {bool selected = false}) {
  // Gradient contrast follows translucency over its full range
  // (glass on), so chip/button faces keep changing where their
  // tint alpha sits on its readability floor.
  final UiConfig cfg = uiConfig.value;
  final double scale =
      cfg.globalGlassActive ? 0.55 + 0.65 * cfg.globalTranslucency : 1.0;
  final double lift =
      ((dark ? 0.20 : 0.30) + (selected ? 0.08 : 0)) * scale;
  final double shade =
      ((dark ? 0.16 : 0.10) + (selected ? 0.06 : 0)) * scale;
  return LinearGradient(
    begin: Alignment.topCenter,
    end: Alignment.bottomCenter,
    colors: <Color>[
      Color.lerp(base, Colors.white, lift > 0.42 ? 0.42 : lift)!,
      base,
      Color.lerp(base, Colors.black, shade > 0.26 ? 0.26 : shade)!,
    ],
    stops: const <double>[0.0, 0.45, 1.0],
  );
}

/// The one emboss shadow pair: a contact layer grounding the cell
/// plus a soft ambient layer; selected cells add an accent glow
/// under the face. Light mode stays faint (a strong gray pool
/// under light glass read as dirt), dark mode carries more.
List<BoxShadow> embossShadows(bool dark, {bool selected = false, Color? accent}) {
  return <BoxShadow>[
    BoxShadow(
      color: Colors.black.withAlpha(dark ? 84 : 36),
      offset: const Offset(0, 3),
      blurRadius: 9,
    ),
    BoxShadow(
      color: Colors.black.withAlpha(dark ? 48 : 16),
      offset: const Offset(0, 8),
      blurRadius: 20,
      spreadRadius: -6,
    ),
    if (selected && accent != null)
      BoxShadow(
        color: accent.withAlpha(dark ? 72 : 52),
        offset: const Offset(0, 5),
        blurRadius: 14,
        spreadRadius: -4,
      ),
  ];
}

/// Top highlight + bottom shade edge lines for an embossed cell,
/// as a Stack overlay (BoxDecoration borders are uniform, so the
/// lit-top/dark-foot pair cannot live in the border). Lines fade
/// at both ends and inset past the corner radius, so they read as
/// edge light, never as a band across the face.
class EmbossEdgeLines extends StatelessWidget {
  const EmbossEdgeLines({super.key, required this.dark, this.selected = false});

  final bool dark;
  final bool selected;

  @override
  Widget build(BuildContext context) {
    return IgnorePointer(
      child: Stack(
        children: <Widget>[
          Positioned(
            top: 1,
            left: 12,
            right: 12,
            height: 1,
            child: Container(
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  colors: <Color>[
                    Colors.white.withAlpha(0),
                    Colors.white.withAlpha(
                        dark ? (selected ? 190 : 150) : (selected ? 235 : 205)),
                    Colors.white.withAlpha(0),
                  ],
                ),
              ),
            ),
          ),
          Positioned(
            bottom: 1,
            left: 12,
            right: 12,
            height: 1,
            child: Container(
              decoration: BoxDecoration(
                gradient: LinearGradient(
                  colors: <Color>[
                    Colors.black.withAlpha(0),
                    Colors.black.withAlpha(
                        dark ? (selected ? 150 : 110) : (selected ? 84 : 56)),
                    Colors.black.withAlpha(0),
                  ],
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// The frame as a [BorderSide] for tint-only controls that have a
/// border slot (a button's `styleFrom(side:)`, a chip's `side`):
/// the [GlassSurface] frame while the global glass switch is on,
/// null while it is off, so an inactive control keeps exactly the
/// border (or lack of one) it had before.
BorderSide? glassFrameSide(BuildContext context) {
  final UiConfig cfg = uiConfig.value;
  if (!cfg.globalGlassActive) return null;
  return BorderSide(
    color: _glassFrameColor(cfg.darkMode, Theme.of(context).colorScheme),
    width: 1,
  );
}

/// The frame as an [OutlineInputBorder] for text fields that
/// already draw an outline border: identical to a default
/// `OutlineInputBorder()` while the global glass is off (same
/// default side, same default 4dp radius unless [borderRadius]
/// is given), the glass frame while it is on.
OutlineInputBorder glassInputBorder(
  BuildContext context, {
  BorderRadius? borderRadius,
}) {
  final BorderSide? side = glassFrameSide(context);
  return OutlineInputBorder(
    borderRadius:
        borderRadius ?? const BorderRadius.all(Radius.circular(4)),
    borderSide: side ?? const BorderSide(),
  );
}

/// The frame as a [Border] for a [BoxDecoration] that has no
/// border yet: null while the global glass is off.
Border? glassFrameBoxBorder(BuildContext context) {
  final BorderSide? side = glassFrameSide(context);
  if (side == null) return null;
  return Border.all(color: side.color, width: side.width);
}

/// The frame as a rounded-rectangle shape for a [Card] that does
/// not set its own shape: null while the global glass is off (the
/// card keeps its theme shape), a framed shape with the given
/// corner radius while it is on.
RoundedRectangleBorder? glassFrameShape(
  BuildContext context,
  double radius,
) {
  final BorderSide? side = glassFrameSide(context);
  if (side == null) return null;
  return RoundedRectangleBorder(
    borderRadius: BorderRadius.circular(radius),
    side: side,
  );
}

/// Wraps a compact dialog body ([GlassDialogShell] for the
/// title/content/actions dialogs, [GlassPickerShell] for the
/// editor pickers) so dialogs join the global glass treatment
/// for real: with the switch on the face is a [GlassSurface]
/// (backdrop blur + tint + rim, so the global
/// blur/translucency sliders drive dialogs like every other
/// surface); with it off the face is the solid dialog colour with
/// the usual dialog shadow. This wrapper owns the face, the
/// corner radius (interface style unless given; 当前 28, the
/// historical default) and the inset. Never pass an
/// [AlertDialog] / [SimpleDialog] as [child]: each builds its
/// own Dialog whose Center expands to the full inset area, so
/// the glass face became a near full-screen empty slab with the
/// content floating in the middle (the import-package dialog).
/// [solidColor] is the face colour both ways; it defaults to the
/// dialogTheme face for the style (surfaceContainerHigh under
/// 当前/Material, surfaceContainerLow under iOS/鸿蒙）.
Widget glassDialog({
  required BuildContext context,
  required Widget child,
  double? radius,
  Color? solidColor,
  EdgeInsets? insetPadding,
}) {
  assert(
    child is! AlertDialog && child is! SimpleDialog,
    'glassDialog child must be a GlassDialogShell / '
    'GlassPickerShell, not an AlertDialog / SimpleDialog: '
    'their inner Dialog Center expands the glass face to '
    'the full inset area.',
  );
  final double r = radius ?? uiStyle.value.tokens.dialogRadius;
  final ColorScheme scheme = Theme.of(context).colorScheme;
  final Color face = solidColor ??
      switch (uiStyle.value) {
        // surfaceContainerLow, not Lowest: Lowest is a pure-
        // white block in light mode (多余白色块去掉）.
        UiStyle.ios || UiStyle.harmony => scheme.surfaceContainerLow,
        _ => scheme.surfaceContainerHigh,
      };
  final bool glass = uiConfig.value.globalGlassActive;
  // Note: the barrier scrim belongs to the caller's showDialog
  // (glassBarrierColor, darkness follows translucency); the
  // anti-ghosting channels here are the panel alpha travelling
  // to 0.30 plus the floating-surface minimum blur sigma in
  // GlassSurface. Native dialogs get the same scrim/blur
  // channels in ThemeController.applyGlassWindowBlur.
  return Dialog(
    // Compact pickers pass a tighter inset; everyone else keeps
    // the stock Dialog inset exactly.
    insetPadding: insetPadding ??
        const EdgeInsets.symmetric(horizontal: 40, vertical: 24),
    backgroundColor: glass ? Colors.transparent : face,
    // Glass on: GlassSurface casts the shadow. Off: the stock
    // dialog elevation (dialogTheme, iOS flat) as before.
    elevation: glass ? 0 : null,
    shape: RoundedRectangleBorder(
      borderRadius: BorderRadius.circular(r),
    ),
    child: GlassSurface(
      borderRadius: BorderRadius.circular(r),
      solidColor: face,
      tintColor: face,
      // Panel category: alpha 0.30 at translucency 100% (true
      // translucency), opaque at 0%.
      fullTintAlpha: GlassParams.panelFullAlpha,
      child: child,
    ),
  );
}

/// Compact content-sized dialog body for the title / content /
/// actions dialogs, to sit inside [glassDialog] instead of an
/// [AlertDialog] (whose own Dialog Center expanded the glass
/// face to a near full-screen empty slab — see [glassDialog]).
/// The face is exactly as tall as title + content + actions,
/// capped at 82% of the screen height with the content
/// scrolling inside that cap: content that already scrolls
/// (a [SingleChildScrollView] / [ListView]) is left as the
/// scrollable, everything else is wrapped in one, so a tall
/// form, a long message and a short confirm all shrink-wrap.
/// Width keeps the historical AlertDialog measure (the stock
/// 40dp inset each side, at least 280) capped at 420 so wide
/// screens and TVs do not stretch the face either. Title and
/// content text take the dialogTheme styles, so the interface
/// style (iOS 17/13, Material 20/14, …) reads exactly as it
/// did through AlertDialog, and a transparent [Material] above
/// the glass face keeps ListTile / option ink visible instead
/// of painting under the tint.
class GlassDialogShell extends StatelessWidget {
  const GlassDialogShell({
    super.key,
    this.title,
    this.content,
    this.actions = const <Widget>[],
    this.contentPadding,
  });

  final Widget? title;
  final Widget? content;
  final List<Widget> actions;

  /// Padding around [content]; defaults to the AlertDialog
  /// measure. Option-list bodies (the old SimpleDialogs) pass
  /// a vertical-only padding because each option carries its
  /// own horizontal padding.
  final EdgeInsets? contentPadding;

  @override
  Widget build(BuildContext context) {
    final ThemeData theme = Theme.of(context);
    final Size screen = MediaQuery.sizeOf(context);
    final double width = (screen.width - 80).clamp(280.0, 420.0).toDouble();
    final Widget? body = content;
    final Widget? scrollableBody = body == null
        ? null
        : (body is SingleChildScrollView ||
                body is ListView ||
                body is GridView ||
                body is CustomScrollView)
            ? body
            : SingleChildScrollView(child: body);
    return SizedBox(
      width: width,
      child: ConstrainedBox(
        constraints: BoxConstraints(maxHeight: screen.height * 0.82),
        child: Material(
          type: MaterialType.transparency,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              if (title != null)
                Padding(
                  padding: const EdgeInsets.fromLTRB(24, 20, 24, 0),
                  child: DefaultTextStyle(
                    style: theme.dialogTheme.titleTextStyle ??
                        theme.textTheme.headlineSmall ??
                        const TextStyle(),
                    child: title!,
                  ),
                ),
              if (scrollableBody != null)
                Flexible(
                  child: Padding(
                    padding: contentPadding ??
                        EdgeInsets.fromLTRB(
                          24,
                          title == null ? 20 : 16,
                          24,
                          actions.isEmpty ? 20 : 8,
                        ),
                    child: DefaultTextStyle(
                      style: theme.dialogTheme.contentTextStyle ??
                          theme.textTheme.bodyMedium ??
                          const TextStyle(),
                      child: scrollableBody,
                    ),
                  ),
                ),
              if (actions.isNotEmpty)
                Padding(
                  padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
                  child: Align(
                    alignment: Alignment.centerRight,
                    child: Wrap(
                      alignment: WrapAlignment.end,
                      spacing: 8,
                      runSpacing: 4,
                      children: actions,
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
  }
}

/// The bottom-sheet twin of [glassDialog]: wraps sheet content in
/// a [GlassSurface] with the style's top corner radius, so modal
/// sheets blur/tint with the global glass instead of staying a
/// solid slab (or a translucent tint with sharp content behind
/// it). Callers give showModalBottomSheet a transparent
/// background and the matching top-radius shape. [solidColor]
/// defaults to the bottomSheetTheme face, surfaceContainerLow.
Widget glassSheet({
  required BuildContext context,
  required Widget child,
  Color? solidColor,
}) {
  final double r = uiStyle.value.tokens.sheetRadius;
  final Color face =
      solidColor ?? Theme.of(context).colorScheme.surfaceContainerLow;
  return GlassSurface(
    borderRadius: BorderRadius.vertical(top: Radius.circular(r)),
    solidColor: face,
    tintColor: face,
    fullTintAlpha: GlassParams.panelFullAlpha,
    child: child,
  );
}

/// Compact content-sized dialog body for the theme-editor picker
/// family, to sit inside [glassDialog] instead of an
/// [AlertDialog]. An AlertDialog builds its own Dialog whose
/// Center expands to the full inset area, so the glass face
/// became a full-height (near full-screen) empty slab with the
/// options floating in the middle. This shell is a plain
/// shrink-wrapping column: the face is exactly as tall as the
/// title + content + actions, capped at 82% of the screen with
/// the content scrolling inside that cap. Width caps at
/// [maxWidth] (and the glassDialog inset), never the screen.
/// Colours come from the ambient scheme, so under the editors'
/// derived editing-palette theme the shell follows the palette
/// being edited, glass face included.
class GlassPickerShell extends StatelessWidget {
  const GlassPickerShell({
    super.key,
    required this.title,
    required this.child,
    this.subtitle,
    this.actions = const <Widget>[],
    this.maxWidth = 360,
    this.showClose = true,
  });

  final String title;
  final String? subtitle;
  final Widget child;
  final List<Widget> actions;
  final double maxWidth;
  final bool showClose;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final Size screen = MediaQuery.sizeOf(context);
    return ConstrainedBox(
      constraints: BoxConstraints(
        maxWidth: maxWidth,
        maxHeight: screen.height * 0.82,
      ),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 14, 16, 16),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Row(
              children: <Widget>[
                Expanded(
                  child: Text(
                    title,
                    style: TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.w600,
                      color: scheme.onSurface,
                    ),
                  ),
                ),
                if (showClose)
                  InkWell(
                    onTap: () => Navigator.of(context).pop(),
                    borderRadius: BorderRadius.circular(16),
                    child: Padding(
                      padding: const EdgeInsets.all(4),
                      child: Icon(
                        Icons.close,
                        size: 18,
                        color: scheme.onSurfaceVariant,
                      ),
                    ),
                  ),
              ],
            ),
            if (subtitle != null) ...<Widget>[
              const SizedBox(height: 4),
              Text(
                subtitle!,
                style: TextStyle(
                  fontSize: 12,
                  height: 1.4,
                  color: scheme.onSurfaceVariant,
                ),
              ),
            ],
            const SizedBox(height: 12),
            Flexible(child: child),
            if (actions.isNotEmpty) ...<Widget>[
              const SizedBox(height: 12),
              Row(
                mainAxisAlignment: MainAxisAlignment.end,
                children: <Widget>[
                  for (int i = 0; i < actions.length; i++) ...<Widget>[
                    if (i > 0) const SizedBox(width: 8),
                    actions[i],
                  ],
                ],
              ),
            ],
          ],
        ),
      ),
    );
  }
}

/// One embossed capsule option inside a [GlassPickerShell]: the
/// single selected/unselected treatment every editor picker
/// shares （布局 / 结构 / 底栏样式 / 字体 / 海报形状 cells /
/// 模板 / 配色 rows). Emboss is the GlassSurface language in
/// miniature — vertical gradient (lit top, shaded foot), a
/// framed edge and a soft drop shadow — over the glass tint
/// floors, so the capsule reads raised with the global glass on
/// and stays a solid raised capsule with it off. Selected takes
/// the primary-container face, a primary edge and the check
/// badge; unselected takes the highest surface container at a
/// translucent alpha over the dialog face. [radius] defaults to
/// a full capsule; grid cells pass their card radius and keep
/// every other part of the treatment identical.
class GlassPickerOption extends StatelessWidget {
  const GlassPickerOption({
    super.key,
    required this.selected,
    required this.onTap,
    required this.child,
    this.radius = 999,
    this.padding = const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
    this.showCheck = true,
  });

  final bool selected;
  final VoidCallback onTap;
  final Widget child;
  final double radius;
  final EdgeInsetsGeometry padding;
  final bool showCheck;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final bool dark = scheme.brightness == Brightness.dark;
    final Color base = selected
        ? glassSelectedColor(context, scheme.primaryContainer)
        : glassFaceColor(
            context,
            scheme.surfaceContainerHighest.withAlpha(150),
          );
    final BorderRadius borderRadius = BorderRadius.circular(radius);
    return DecoratedBox(
      decoration: BoxDecoration(
        borderRadius: borderRadius,
        gradient: embossGradient(base, dark, selected: selected),
        border: Border.all(
          color: selected ? scheme.primary : scheme.outlineVariant,
          width: selected ? 1.5 : 1,
        ),
        boxShadow: embossShadows(dark,
            selected: selected, accent: scheme.primary),
      ),
      child: Stack(
        children: <Widget>[
          Positioned.fill(
            child: ClipRRect(
              borderRadius: borderRadius,
              child: EmbossEdgeLines(dark: dark, selected: selected),
            ),
          ),
          Material(
        type: MaterialType.transparency,
        child: InkWell(
          onTap: onTap,
          borderRadius: borderRadius,
          child: Padding(
            padding: padding,
            child: Row(
              children: <Widget>[
                Expanded(child: child),
                if (selected && showCheck) ...<Widget>[
                  const SizedBox(width: 8),
                  Container(
                    width: 20,
                    height: 20,
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      color: scheme.primary,
                    ),
                    child: Icon(
                      Icons.check,
                      size: 13,
                      color: scheme.onPrimary,
                    ),
                  ),
                ],
              ],
            ),
          ),
          ),
          ),
        ],
      ),
    );
  }
}

/// Shared floating chrome: the fold-restore button, the home/lab
/// FABs and the back-to-top pills. One treatment per interface
/// style, colours always from the live theme scheme, so these
/// buttons restyle with everything else instead of keeping a
/// hardcoded grey-green FAB face:
///
/// - 原生: the historical face each caller passes in
///   ([StyleFloatingButton.currentBackground] /
///   [StyleBackTopPill.currentBackground]), zero visual change.
/// - iOS: frosted circle/pill (GlassSurface chrome frost, the
///   same material as the iOS bars) with an accent symbol.
/// - 鸿蒙: soft surface card, big radius, soft shadow, accent
///   symbol — the HarmonyOS floating-button form.
/// - Material: tonal container (primaryContainer for the round
///   button, secondaryContainer for the pill), M3 FAB radius.
///
/// Global glass composes through [GlassSurface] (tint + rim; these
/// are below the blur size threshold, so no backdrop filter over
/// scrolling content and no scroll flash). The surface is fixed
/// chrome, hence keepBlurWhileScrolling: that is also what turns
/// the iOS frost on.
class _FloatingChromeFace {
  const _FloatingChromeFace(this.background, this.foreground, this.radius,
      this.shadow,
      {this.presetMaterial = false,
      this.glassBlur = 0,
      this.dispersion = false,
      this.borderColor,
      this.borderWidth = 1,
      this.underline = false,
      this.size,
      this.iconSize = 24,
      this.borderRadius});

  final Color background;
  final Color foreground;
  final double radius;
  final List<BoxShadow> shadow;

  /// True when the face comes from the bottom-nav preset
  /// ([_navPresetFace]): the shell then paints the preset's own
  /// material (real backdrop blur + bar tint formula when the
  /// liquid-glass switch is on) instead of the global-glass
  /// [GlassSurface] treatment.
  final bool presetMaterial;

  /// Backdrop blur sigma for the preset glass material; 0 = solid.
  final double glassBlur;
  final bool dispersion;
  final Color? borderColor;
  final double borderWidth;

  /// 简洁通栏 selection underline under the icon.
  final bool underline;

  /// Preset diameter/height override (紧凑悬浮 smaller, …).
  final double? size;
  final double iconSize;

  /// Asymmetric corner override （抽屉书签 top-rounded tab);
  /// null = uniform [radius].
  final BorderRadius? borderRadius;
}

/// The fold-restore button / back-to-top pill face in the current
/// bottom-nav preset （底部导航栏 7 种样式）: the preset owns the
/// shape and material, the theme scheme owns the colours, the
/// interface style keeps its icon language (resolved by callers
/// through uiStyleTabIcon/uiStyleIcon). Material mirrors the bar
/// itself: the liquid-glass switch is the master gate in every
/// preset (液态玻璃 forces glass), glass faces use the bar's tint
/// formula and blur parameter, solid faces use the scheme surface.
/// - 经典磨砂： frosted circle, bar tint + white rim.
/// - 液态玻璃： forced glass, thinner tint, dispersion fringe.
/// - 简洁通栏： solid square (4dp), accent underline, no pill.
/// - 紧凑悬浮： smaller 44dp circle, 20dp icon.
/// - 标签展开： expanded pill, icon + current page name on the
///   accent-tint pill face for the fold button; back-to-top
///   keeps its own label on the same material.
/// - 分离按钮： true circle like the preset's own buttons,
///   accent-tinted selected face.
/// - 分体导航： standalone circle like the split search button.
/// - 悬浮窄岛： smaller 48dp circle, 21dp icon.
/// - 凸起/凹口/分岛/浮岛让位： solid accent disc like the
///   preset's selected disc (56/48/48/52dp), paired glyph.
/// - 分岛圆钮： smaller 46dp accent disc (the in-bar disc).
/// - 波浪/伸缩： wide accent/dark pill, fold button expands
///   with the page name like 标签展开.
/// - 层叠卡片： 14dp card on the grey-blue lens face.
/// - 弹线落点： accent glyph + string underline on the bar face.
/// - 抽屉书签： top-rounded bookmark tab, primary-container face.
/// - 贴底通栏： square 4dp face + accent underline, like 简洁通栏.
/// (The shaped presets used to fall through to the default
/// 56dp circle, indistinguishable from 经典磨砂.)
_FloatingChromeFace _navPresetFace(
  BuildContext context, {
  required bool pill,
}) {
  final ColorScheme scheme = Theme.of(context).colorScheme;
  final bool dark = scheme.brightness == Brightness.dark;
  final UiConfig cfg = uiConfig.value;
  final BottomNavStyle preset = bottomNavStyleController.effective.value;
  final bool glassOn = cfg.glassEnabled || preset == BottomNavStyle.liquid;
  final double t = cfg.glassTranslucency;
  // Liquid-glass chain (the bar's own slider): light face
  // reaches 0.35 at translucency 100% (chrome category), dark
  // formula reaches 0 so it stops at the same chrome target
  // band instead of vanishing.
  double alpha = GlassParams.alphaAt(GlassParams.chromeFullAlpha, t);
  if (preset == BottomNavStyle.liquid) alpha *= 1 - 0.15 * t;
  // Reference texture while glass is on, same constants as the
  // bar itself (shell_glass_bar): pale-blue glass face, grey-blue
  // selection lens, filled blue glyph. Glass off keeps the
  // scheme solid faces below unchanged.
  final Color tintBase = glassOn
      ? Color.lerp(scheme.surface,
          dark ? const Color(0xFF2C3E55) : const Color(0xFFDCE9F7),
          dark ? 0.55 : 0.88)!
      : dark
          ? scheme.surface
          : Color.lerp(scheme.surface, Colors.white, 0.78)!;
  Color background = glassOn
      ? tintBase.withValues(alpha: alpha)
      : scheme.surfaceContainerLow;
  // Selected lens follows the liquid translucency too:
  // selected-category alpha (0.55 at t=1), opaque at t=0 /
  // glass off (the solid branch below never reads it then).
  final Color refLens = (dark
          ? const Color(0xFF3A4453)
          : const Color(0xFFD8DEE8))
      .withValues(
          alpha: GlassParams.alphaAt(GlassParams.selectedFullAlpha, t));
  if (preset == BottomNavStyle.separate && !pill) {
    // The preset's selected circle: the grey-blue lens face
    // while glass is on, accent-tinted solid while off.
    background = glassOn
        ? refLens
        : Color.lerp(scheme.surface, scheme.primary, dark ? 0.20 : 0.16)!;
  }
  if (preset == BottomNavStyle.labels && !pill) {
    // The expanded selected pill face: reference lens while
    // glass is on, accent tint over the bar material while off.
    background = glassOn
        ? refLens
        : Color.alphaBlend(
            scheme.primary.withAlpha(dark ? 70 : 40),
            background,
          );
  }
  // Shaped presets: the fold button / back-to-top pill take the
  // preset's selected-adornment face, not the default circle.
  final Color selColor = glassOn
      ? (dark ? const Color(0xFF409CFF) : const Color(0xFF0A84FF))
      : scheme.primary;
  final Color onSel = selColor.computeLuminance() > 0.55
      ? const Color(0xFF22252B)
      : Colors.white;
  // Pale accent foreground on a pale face （多米诺/折扇）
  // darkens toward black, mirroring the bar adornment.
  final Color selFg = !dark && selColor.computeLuminance() > 0.55
      ? Color.lerp(selColor, Colors.black, 0.45)!
      : selColor;
  final bool accentDisc = switch (preset) {
    BottomNavStyle.bump ||
    BottomNavStyle.notch ||
    BottomNavStyle.dual ||
    BottomNavStyle.dualClassic ||
    BottomNavStyle.floatYield ||
    BottomNavStyle.wave ||
    BottomNavStyle.groove ||
    BottomNavStyle.arcDock ||
    BottomNavStyle.waveBuoy ||
    BottomNavStyle.magnetTrack ||
    BottomNavStyle.pillCabin =>
      true,
    _ => false,
  };
  Color? shapedForeground;
  if (accentDisc) {
    background = selColor;
    shapedForeground = onSel;
  } else if (preset == BottomNavStyle.stretch) {
    // 伸缩's wide pill: near-black in light, accent in dark.
    background = dark ? selColor : const Color(0xFF14161A);
    shapedForeground = dark ? onSel : Colors.white;
  } else if (preset == BottomNavStyle.stack) {
    // 层叠 card: grey-blue lens (never a pure-white block),
    // accent glyph/label like the bar's selected card.
    background = glassOn ? refLens : scheme.secondaryContainer;
    shapedForeground = selColor;
  } else if (preset == BottomNavStyle.drawer) {
    background = glassOn
        ? scheme.primaryContainer.withValues(
            alpha: GlassParams.alphaAt(GlassParams.selectedFullAlpha, t))
        : scheme.primaryContainer;
    shapedForeground = scheme.onPrimaryContainer;
  } else if (preset == BottomNavStyle.elastic) {
    shapedForeground = selColor;
  } else if (preset == BottomNavStyle.crescent) {
    // 圆弧桥: accent face like the bridge-crest selection.
    background = selColor;
    shapedForeground = onSel;
  } else if (preset == BottomNavStyle.lens) {
    // 透镜浮岛: transparent lens face (faint tint over the
    // backdrop blur), accent glyph — like the bar's disc.
    background = Colors.white.withAlpha(dark ? 36 : 64);
    shapedForeground = selColor;
  } else if (preset == BottomNavStyle.film) {
    // 胶片齿孔: black strip face, amber glyph.
    background = const Color(0xFF111111);
    shapedForeground = const Color(0xFFFFB300);
  } else if (preset == BottomNavStyle.capsuleString ||
      preset == BottomNavStyle.dots) {
    // 独立胶囊串/圆点指示 selected capsule: near-black in
    // light, accent in dark, like the bar's selected capsule.
    background = dark ? selColor : const Color(0xFF14161A);
    shapedForeground = dark ? onSel : Colors.white;
  } else if (preset == BottomNavStyle.ribbon) {
    // 垂带书签: accent ribbon face, paired glyph.
    background = selColor;
    shapedForeground = onSel;
  } else if (preset == BottomNavStyle.sideDock ||
      preset == BottomNavStyle.origami) {
    // 侧边竖坞/折纸底栏: grey-blue lens face, accent glyph.
    background = glassOn ? refLens : scheme.secondaryContainer;
    shapedForeground = selColor;
  } else if (preset == BottomNavStyle.neon) {
    // 霓虹描边: near-black face, neon glyph (ring via border).
    background = const Color(0xFF0B1020);
    shapedForeground = const Color(0xFF22D3EE);
  } else if (preset == BottomNavStyle.zipper) {
    // 拉链: accent slider face, paired glyph.
    background = selColor.withValues(
        alpha: glassOn
            ? GlassParams.alphaAt(GlassParams.selectedFullAlpha, t)
            : 1);
    shapedForeground = onSel;
  } else if (preset == BottomNavStyle.domino) {
    // 多米诺: ivory/dark tile face, accent glyph (accent
    // edge via border), following glass translucency.
    background = (dark
            ? const Color(0xFF2B2F38)
            : const Color(0xFFFFFBF0))
        .withValues(
            alpha: glassOn
                ? GlassParams.alphaAt(
                    GlassParams.selectedFullAlpha, t)
                : 1);
    shapedForeground = selFg;
  } else if (preset == BottomNavStyle.curtain) {
    // 剧场幕布: gold spotlight disc, brown glyph, velvet
    // ring — the bar's selected disc, not the dark stage.
    background = const Color(0xFFFFD54F).withValues(
        alpha: glassOn
            ? GlassParams.alphaAt(GlassParams.selectedFullAlpha, t)
            : 1);
    shapedForeground = const Color(0xFF5D4037);
  } else if (preset == BottomNavStyle.fan) {
    // 折扇: grey-blue lens disc, accent glyph (accent ring
    // via border), like the bar's selected disc.
    background = glassOn
        ? refLens
        : (dark
            ? const Color(0xFF66788F)
            : const Color(0xFFD8DEE8));
    shapedForeground = selFg;
  } else if (preset == BottomNavStyle.doubleDrawer ||
      preset == BottomNavStyle.cardFan) {
    // 双层抽屉/卡片扇: lens card face, accent glyph.
    background = glassOn ? refLens : scheme.secondaryContainer;
    shapedForeground = selColor;
  } else if (preset == BottomNavStyle.capsuleStagger) {
    // 错落胶囊串 selected capsule: near-black in light,
    // accent in dark, like 独立胶囊串.
    background = dark ? selColor : const Color(0xFF14161A);
    shapedForeground = dark ? onSel : Colors.white;
  } else if (preset == BottomNavStyle.minimalTicks) {
    // 极简刻度: no face to borrow — accent glyph on the
    // plain chrome face, tick underline below.
    shapedForeground = selColor;
  }
  // Shared soft shadow while glass is on (the bar's own depth
  // cue); the historical single shadow on solid faces.
  final List<BoxShadow> shadow = glassOn
      ? glassSoftShadow(dark)
      : dark
          ? <BoxShadow>[
              BoxShadow(
                color: Colors.black.withAlpha(64),
                blurRadius: 24,
                offset: const Offset(0, 6),
              ),
            ]
          : <BoxShadow>[
              BoxShadow(
                color: Colors.black.withAlpha(36),
                blurRadius: 14,
                offset: const Offset(0, 4),
              ),
              BoxShadow(
                color: Colors.black.withAlpha(14),
                blurRadius: 24,
                offset: const Offset(0, 10),
                spreadRadius: -8,
              ),
            ];
  return _FloatingChromeFace(
    background,
    // Reference glyph colours while glass is on: filled blue on
    // the fold button / lens, black (white in dark) on the
    // back-to-top pill — as on the bar.
    shapedForeground ??
        (glassOn
            ? (pill && preset != BottomNavStyle.labels
                ? (dark ? Colors.white : Colors.black)
                : (dark
                    ? const Color(0xFF409CFF)
                    : const Color(0xFF0A84FF)))
            : pill && preset != BottomNavStyle.labels
                ? scheme.onSurface
                : scheme.primary),
    switch (preset) {
      // Square faces: 简洁通栏 / 贴底通栏 (flush strip, calendar
      // page) never round into a circle/pill.
      BottomNavStyle.simple || BottomNavStyle.flat => 4,
      BottomNavStyle.film => 10,
      BottomNavStyle.zipper => 999,
      BottomNavStyle.domino => 8,
      BottomNavStyle.stack || BottomNavStyle.origami => 14,
      BottomNavStyle.cardFan => 11,
      BottomNavStyle.doubleDrawer => 19,
      BottomNavStyle.labels => pill ? 999 : 20,
      _ => 999,
    },
    shadow,
    presetMaterial: true,
    glassBlur: glassOn ? (cfg.glassBlur * 0.9).clamp(0.0, 100.0).toDouble() : 0,
    dispersion: glassOn && cfg.glassDispersion,
    // No white ring around the button (多余白色块去掉）: the
    // frame is the scheme outline, accent discs need none.
    borderColor: preset == BottomNavStyle.neon
        ? const Color(0xFF22D3EE)
        : preset == BottomNavStyle.domino ||
                preset == BottomNavStyle.fan ||
                preset == BottomNavStyle.cardFan
            ? selColor
            : preset == BottomNavStyle.curtain
                ? const Color(0xFF8E1220)
                : preset == BottomNavStyle.film
                    ? const Color(0xFFFFB300)
                    : accentDisc ||
                    preset == BottomNavStyle.stretch ||
                    preset == BottomNavStyle.stack ||
                    preset == BottomNavStyle.crescent ||
                    preset == BottomNavStyle.capsuleString ||
                        preset == BottomNavStyle.capsuleStagger ||
                        preset == BottomNavStyle.dots ||
                        preset == BottomNavStyle.ribbon
                    ? null
                    : preset == BottomNavStyle.zipper
                        ? onSel.withAlpha(90)
                    : scheme.outlineVariant
                        .withAlpha(glassOn ? 150 : 255),
    borderWidth: preset == BottomNavStyle.domino ||
            preset == BottomNavStyle.curtain
        ? 2
        : preset == BottomNavStyle.fan
            ? 1.5
            : 1,
    underline: !pill &&
        (preset == BottomNavStyle.simple ||
            preset == BottomNavStyle.flat ||
            preset == BottomNavStyle.elastic ||
            preset == BottomNavStyle.minimalTicks),
    size: switch (preset) {
      BottomNavStyle.compact => 44,
      BottomNavStyle.separate => 52,
      BottomNavStyle.labels => pill ? null : 48,
      BottomNavStyle.island => 48,
      BottomNavStyle.notch || BottomNavStyle.dual => 48,
      BottomNavStyle.dualClassic => 46,
      BottomNavStyle.floatYield => 52,
      BottomNavStyle.wave => pill ? null : 44,
      BottomNavStyle.stretch => pill ? null : 46,
      BottomNavStyle.stack => pill ? null : 54,
      BottomNavStyle.drawer => pill ? null : 52,
      BottomNavStyle.crescent => pill ? null : 48,
      BottomNavStyle.lens => pill ? null : 54,
      BottomNavStyle.film => pill ? null : 50,
      BottomNavStyle.neon => pill ? null : 52,
      BottomNavStyle.sideDock => pill ? null : 48,
      BottomNavStyle.groove => pill ? null : 48,
      BottomNavStyle.capsuleString => pill ? null : 46,
      BottomNavStyle.ribbon => pill ? null : 52,
      BottomNavStyle.origami => pill ? null : 50,
      BottomNavStyle.dots => pill ? null : 46,
      BottomNavStyle.zipper => pill ? null : 50,
      BottomNavStyle.domino => pill ? null : 54,
      BottomNavStyle.curtain => pill ? null : 52,
      BottomNavStyle.fan => pill ? null : 50,
      BottomNavStyle.pillCabin => pill ? null : 48,
      BottomNavStyle.doubleDrawer => pill ? null : 54,
      BottomNavStyle.arcDock => pill ? null : 48,
      BottomNavStyle.magnetTrack => pill ? null : 46,
      BottomNavStyle.cardFan => pill ? null : 54,
      BottomNavStyle.waveBuoy => pill ? null : 48,
      BottomNavStyle.minimalTicks => pill ? null : 46,
      BottomNavStyle.capsuleStagger => pill ? null : 46,
      _ => 56,
    },
    iconSize: switch (preset) {
      BottomNavStyle.compact => 20,
      BottomNavStyle.island => 21,
      BottomNavStyle.separate ||
      BottomNavStyle.labels ||
      BottomNavStyle.wave ||
      BottomNavStyle.stretch =>
        22,
      BottomNavStyle.dualClassic => 22,
      BottomNavStyle.zipper ||
      BottomNavStyle.domino ||
      BottomNavStyle.fan =>
        23,
      BottomNavStyle.curtain => 22,
      _ => 24,
    },
    borderRadius: preset == BottomNavStyle.drawer ||
            preset == BottomNavStyle.ribbon
        ? const BorderRadius.vertical(
            top: Radius.circular(14), bottom: Radius.circular(4))
        : null,
  );
}

_FloatingChromeFace _floatingChromeFace(
  BuildContext context, {
  required bool pill,
  Color? currentBackground,
  Color? currentForeground,
}) {
  final ColorScheme scheme = Theme.of(context).colorScheme;
  final bool dark = scheme.brightness == Brightness.dark;
  final List<BoxShadow> soft = <BoxShadow>[
    BoxShadow(
      color: Colors.black.withAlpha(dark ? 90 : 36),
      offset: const Offset(0, 4),
      blurRadius: 14,
    ),
  ];
  return switch (uiStyle.value) {
    UiStyle.current => _FloatingChromeFace(
        currentBackground ??
            (pill
                ? scheme.surfaceContainerHighest
                : scheme.secondaryContainer),
        currentForeground ??
            (pill
                ? scheme.onSurfaceVariant
                : scheme.onSecondaryContainer),
        pill ? 18 : 16,
        soft,
      ),
    UiStyle.ios => _FloatingChromeFace(
        scheme.surface,
        pill ? scheme.onSurface : scheme.primary,
        999,
        soft,
      ),
    UiStyle.harmony => _FloatingChromeFace(
        scheme.surfaceContainerLow,
        pill ? scheme.onSurface : scheme.primary,
        pill ? 999 : 20,
        <BoxShadow>[
          BoxShadow(
            color: scheme.primary.withAlpha(dark ? 40 : 28),
            offset: const Offset(0, 6),
            blurRadius: 18,
          ),
          ...soft,
        ],
      ),
    UiStyle.material => _FloatingChromeFace(
        pill ? scheme.secondaryContainer : scheme.primaryContainer,
        pill ? scheme.onSecondaryContainer : scheme.onPrimaryContainer,
        pill ? 16 : 16,
        soft,
      ),
  };
}

Widget _floatingChromeShell(
  BuildContext context, {
  required _FloatingChromeFace face,
  required VoidCallback onPressed,
  required Widget child,
}) {
  final BorderRadius radius =
      face.borderRadius ?? BorderRadius.circular(face.radius);
  if (face.presetMaterial) {
    // The bottom-nav preset's own material, mirroring the bar:
    // backdrop blur + tint when glass is on (the fold button is
    // fixed chrome over scrolling content, like the bar itself),
    // plain solid face when off. Dispersion adds the same cyan
    // fringe the bar's glass circles carry.
    Widget body = Stack(
      children: [
        Positioned.fill(
          child: Container(
            decoration: BoxDecoration(
              // Embossed face even in the preset material: lit top,
              // shaded foot, same language as every other button.
              gradient: embossGradient(
                  face.background,
                  Theme.of(context).brightness == Brightness.dark),
              borderRadius: radius,
              border: face.borderColor == null
                  ? null
                  : Border.all(
                      color: face.borderColor!, width: face.borderWidth),
            ),
          ),
        ),
        Positioned.fill(
          child: ClipRRect(
            borderRadius: radius,
            child: EmbossEdgeLines(
                dark: Theme.of(context).brightness == Brightness.dark),
          ),
        ),
        if (face.dispersion)
          Positioned.fill(
            child: IgnorePointer(
              child: Container(
                decoration: BoxDecoration(
                  borderRadius: radius,
                  border: Border.all(
                    color: const Color(0xFFE8FFFF).withAlpha(64),
                    width: 1,
                  ),
                ),
              ),
            ),
          ),
        Material(
          type: MaterialType.transparency,
          child: InkWell(
            onTap: onPressed,
            borderRadius: radius,
            child: child,
          ),
        ),
      ],
    );
    if (face.glassBlur > 0) {
      // Blur behind the face/foreground, not around it (see
      // GlassSurface): icons inside the filter save-layer soften.
      body = ClipRRect(
        borderRadius: radius,
        child: Stack(
          children: <Widget>[
            Positioned.fill(
              child: BackdropFilter(
                filter: ImageFilter.blur(
                  sigmaX: face.glassBlur,
                  sigmaY: face.glassBlur,
                ),
                child: const SizedBox.expand(),
              ),
            ),
            body,
          ],
        ),
      );
    }
    return DecoratedBox(
      decoration: BoxDecoration(borderRadius: radius, boxShadow: face.shadow),
      child: body,
    );
  }
  return DecoratedBox(
    decoration: BoxDecoration(borderRadius: radius, boxShadow: face.shadow),
    child: GlassSurface(
      borderRadius: radius,
      solidColor: face.background,
      tintColor: face.background,
      keepBlurWhileScrolling: true,
      child: Material(
        type: MaterialType.transparency,
        child: InkWell(
          onTap: onPressed,
          borderRadius: radius,
          child: child,
        ),
      ),
    ),
  );
}

/// Round floating button (fold-restore, home/lab FABs) in the
/// current interface style. [icon] should already be resolved
/// through uiStyleIcon/uiStyleTabIcon by the caller.
///
/// With [followNavPreset] (the fold-restore button) the shape and
/// material come from the current bottom-nav preset instead —
/// see [_navPresetFace]; [label] is the current page name the
/// 标签展开 preset expands into its pill. Colours stay on the
/// theme scheme either way.
class StyleFloatingButton extends StatelessWidget {
  const StyleFloatingButton({
    super.key,
    required this.icon,
    required this.onPressed,
    this.tooltip,
    this.currentBackground,
    this.currentForeground,
    this.size = 56,
    this.followNavPreset = false,
    this.label,
  });

  final IconData icon;
  final VoidCallback onPressed;
  final String? tooltip;

  /// 原生-style face; platform styles ignore these and take their
  /// own treatment from the scheme.
  final Color? currentBackground;
  final Color? currentForeground;
  final double size;

  /// Render in the current bottom-nav preset's shape/material
  /// (fold-restore button), listening to preset and glass
  /// parameter changes so a switch repaints it at once.
  final bool followNavPreset;

  /// Current page name for the 标签展开 expanded pill.
  final String? label;

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: Listenable.merge(<Listenable>[
        uiStyle,
        bottomNavStyleController.effective,
        uiConfig,
      ]),
      builder: (BuildContext context, Widget? _) {
        final _FloatingChromeFace face = followNavPreset
            ? _navPresetFace(context, pill: false)
            : _floatingChromeFace(
                context,
                pill: false,
                currentBackground: currentBackground,
                currentForeground: currentForeground,
              );
        final double buttonSize = face.size ?? size;
        final BottomNavStyle preset =
            bottomNavStyleController.effective.value;
        final bool expanded = followNavPreset &&
            (preset == BottomNavStyle.labels ||
                preset == BottomNavStyle.wave ||
                preset == BottomNavStyle.stretch ||
                preset == BottomNavStyle.capsuleString ||
                preset == BottomNavStyle.zipper ||
                preset == BottomNavStyle.dots) &&
            label != null &&
            label!.isNotEmpty;
        final Widget content = expanded
            ? SizedBox(
                height: buttonSize,
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 16),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Icon(icon, size: face.iconSize, color: face.foreground),
                      const SizedBox(width: 6),
                      Text(
                        label!,
                        style: TextStyle(
                          fontSize: 13,
                          fontWeight: FontWeight.w600,
                          color: face.foreground,
                        ),
                        maxLines: 1,
                      ),
                    ],
                  ),
                ),
              )
            : SizedBox(
                width: buttonSize,
                height: buttonSize,
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    Icon(
                      icon,
                      size: followNavPreset ? face.iconSize : 24,
                      color: face.foreground,
                    ),
                    if (face.underline) ...[
                      const SizedBox(height: 4),
                      Container(
                        width: 16,
                        height: 3,
                        decoration: BoxDecoration(
                          color: face.foreground,
                          borderRadius: BorderRadius.circular(1.5),
                        ),
                      ),
                    ],
                  ],
                ),
              );
        final Widget button = _floatingChromeShell(
          context,
          face: face,
          onPressed: onPressed,
          child: content,
        );
        final Widget pressed = PressScale(
          pressedScale: 0.92,
          borderRadius: face.borderRadius ??
              BorderRadius.circular(
                  face.radius > buttonSize / 2 ? buttonSize / 2 : face.radius),
          child: button,
        );
        return tooltip == null
            ? pressed
            : Tooltip(message: tooltip!, child: pressed);
      },
    );
  }
}

/// Back-to-top pill (up arrow + 回到顶部). Shape/material follow
/// the current bottom-nav preset like the fold button (square
/// under 简洁通栏， smaller under 紧凑悬浮， glass tint/blur with
/// the liquid-glass switch), colours from the theme scheme, icon
/// glyph from the interface style. The label stays hardcoded
/// like every other Flutter back-to-top label: no host snapshot
/// carries the string.
class StyleBackTopPill extends StatelessWidget {
  const StyleBackTopPill({
    super.key,
    required this.onPressed,
    this.currentBackground,
    this.currentForeground,
  });

  final VoidCallback onPressed;

  /// Kept for call-site compatibility; the preset material now
  /// owns the face in every style.
  final Color? currentBackground;
  final Color? currentForeground;

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: Listenable.merge(<Listenable>[
        uiStyle,
        bottomNavStyleController.effective,
        uiConfig,
      ]),
      builder: (BuildContext context, Widget? _) {
        final BottomNavStyle preset =
            bottomNavStyleController.effective.value;
        final _FloatingChromeFace face = _navPresetFace(context, pill: true);
        final bool compact = preset == BottomNavStyle.compact;
        return _floatingChromeShell(
          context,
          face: face,
          onPressed: onPressed,
          child: Padding(
            padding: EdgeInsets.symmetric(
              horizontal: compact ? 10 : 12,
              vertical: compact ? 6 : 8,
            ),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Icon(
                  uiStyleIcon(Icons.arrow_upward, uiStyle.value,
                      selected: true),
                  size: compact ? 14 : 16,
                  color: face.foreground,
                ),
                const SizedBox(width: 4),
                Text(
                  '回到顶部',
                  style: TextStyle(
                    fontSize: compact ? 12 : 13,
                    color: face.foreground,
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

/// Category / filter pill (home tab bar, category filter rows).
///
/// Replaces the stock ChoiceChip, whose boxy light fill + checkmark
/// read as a form control pasted over the wallpaper. The pill is
/// slim (34dp), fully rounded except under Material (M3 filter-chip
/// 9dp + check), and each interface style gets its own face:
/// - 原生: frosted wallpaper-tinted pill, solid accent when picked;
/// - iOS: grey pill, inverted black/white when picked (App Store);
/// - 鸿蒙: soft white card with shadow, accent gradient when picked;
/// - Material: outlined chip, secondaryContainer when picked.
/// Foreground always pairs with the pill's own fill: unselected
/// over-wallpaper pills derive fill, rim and label from the
/// luminance-adaptive onWallpaper colour, so light and dark walls
/// both read; the selected accent face pairs by luminance because
/// theme accents are often bright. Global glass swaps the
/// unselected face for the glass tint + rim.

/// Press feedback for the custom button families (filter/zone
/// pills, settings rows, lab cards, floating buttons): a quick
/// scale-down with a soft highlight while the finger is down, then
/// an elastic rebound on release. A [Listener] only observes —
/// it never enters the gesture arena, so the child's own tap,
/// ripple and long-press keep working exactly as before, and a
/// drag that turns into a scroll cancels the pressed state once
/// it moves past a small slop instead of leaving the row shrunk
/// while the list scrolls. The transform wraps the finished
/// child (text/icons are never inside a blur layer) and rests at
/// exactly 1.0, so glyphs stay sharp at rest.
class PressScale extends StatefulWidget {
  const PressScale({
    super.key,
    required this.child,
    this.enabled = true,
    this.pressedScale = 0.96,
    this.borderRadius,
  });

  final Widget child;
  final bool enabled;
  final double pressedScale;
  final BorderRadius? borderRadius;

  @override
  State<PressScale> createState() => _PressScaleState();
}

class _PressScaleState extends State<PressScale> {
  bool _pressed = false;
  Offset? _downPosition;

  void _setPressed(bool value) {
    if (_pressed == value || !mounted) return;
    setState(() => _pressed = value);
  }

  @override
  Widget build(BuildContext context) {
    if (!widget.enabled) return widget.child;
    final bool dark = Theme.of(context).brightness == Brightness.dark;
    return Listener(
      behavior: HitTestBehavior.translucent,
      onPointerDown: (PointerDownEvent event) {
        _downPosition = event.position;
        _setPressed(true);
      },
      onPointerMove: (PointerMoveEvent event) {
        final Offset? down = _downPosition;
        if (down != null && (event.position - down).distance > 12) {
          _setPressed(false);
        }
      },
      onPointerUp: (_) {
        _downPosition = null;
        _setPressed(false);
      },
      onPointerCancel: (_) {
        _downPosition = null;
        _setPressed(false);
      },
      child: AnimatedScale(
        scale: _pressed ? widget.pressedScale : 1.0,
        duration: Duration(milliseconds: _pressed ? 90 : 260),
        curve: _pressed ? Curves.easeOut : Curves.elasticOut,
        child: Stack(
          children: <Widget>[
            widget.child,
            Positioned.fill(
              child: IgnorePointer(
                child: AnimatedOpacity(
                  opacity: _pressed ? 1 : 0,
                  duration: const Duration(milliseconds: 120),
                  curve: Curves.easeOut,
                  child: DecoratedBox(
                    decoration: BoxDecoration(
                      color: (dark ? Colors.white : Colors.black)
                          .withAlpha(18),
                      borderRadius: widget.borderRadius ??
                          BorderRadius.circular(12),
                    ),
                  ),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class CategoryPillChip extends StatelessWidget {
  const CategoryPillChip({
    super.key,
    required this.label,
    required this.selected,
    required this.onTap,
    this.accent,
    this.onWallpaper = false,
    this.onDark = false,
    this.expand = false,
  });

  final String label;
  final bool selected;
  final VoidCallback? onTap;

  /// Selected-face colour; defaults to the scheme primary. The home
  /// tab bar passes the host accent so selection matches the bar.
  final Color? accent;

  /// True when the pill floats over the home wallpaper rather than
  /// a scheme surface (unselected face derives from onWallpaper).
  final bool onWallpaper;

  /// True on a fixed dark immersive surface (short-drama theater):
  /// the unselected face derives from white like the wallpaper
  /// variant, whatever the wallpaper/theme lightness is.
  final bool onDark;

  /// Stretch to the parent width with a centred, ellipsised label
  /// (collect-page source column). Default shrink-wraps, which the
  /// horizontal chip rows rely on (unbounded width, no flex).
  final bool expand;

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: Listenable.merge(
          <Listenable>[uiConfig, uiStyle, themeFineTune]),
      builder: (BuildContext context, Widget? child) {
        final UiConfig cfg = uiConfig.value;
        final UiStyle style = uiStyle.value;
        final ColorScheme scheme = Theme.of(context).colorScheme;
        final Color accentColor = accent ?? scheme.primary;
        final Color onAccent = accentColor.computeLuminance() > 0.18
            ? Colors.black
            : Colors.white;
        // A theme-declared chip shape wins over the interface
        // style's radius; 'auto' keeps the style's own.
        final double radius = switch (themeFineTune.value.chipShape) {
          'pill' => 17.0,
          'rounded' => 10.0,
          'square' => 4.0,
          _ => style == UiStyle.material ? 9.0 : 17.0,
        };
        final BorderRadius borderRadius = BorderRadius.circular(radius);

        Color fill;
        Color foreground;
        Border? border;
        Gradient? gradient;
        List<BoxShadow> shadows = const <BoxShadow>[];
        if (selected && cfg.globalGlassActive) {
          // Selected = light glass in each style's own identity:
          // iOS inverted, Harmony accent, Material secondary
          // container, native theme-accent pale capsule
          // (reference panel), all translucent + highlight rim.
          switch (style) {
            case UiStyle.ios:
              fill = scheme.onSurface.withValues(alpha: cfg.selectedAlpha);
              foreground = scheme.surface;
            case UiStyle.material:
              fill = scheme.secondaryContainer.withValues(alpha: cfg.selectedAlpha);
              foreground = scheme.onSecondaryContainer;
            case UiStyle.harmony:
              fill = accentColor.withValues(alpha: cfg.selectedAlpha);
              foreground = onAccent;
              gradient = LinearGradient(
                begin: Alignment.topLeft,
                end: Alignment.bottomRight,
                colors: <Color>[
                  Color.lerp(accentColor, Colors.white, 0.14)!
                      .withValues(alpha: cfg.selectedAlpha),
                  accentColor.withValues(alpha: cfg.selectedAlpha),
                ],
              );
            case UiStyle.current:
              fill = Color.lerp(scheme.primaryContainer, accentColor, 0.25)!
                  .withValues(alpha: cfg.selectedAlpha);
              foreground = scheme.onPrimaryContainer;
          }
          final BorderSide? side = glassFrameSide(context);
          border = Border.all(
            color: Color.lerp(accentColor, side?.color ?? accentColor, 0.35)!
                .withAlpha(200),
          );
          shadows = <BoxShadow>[
            BoxShadow(
              color: Colors.black.withAlpha(cfg.darkMode ? 70 : 30),
              offset: const Offset(0, 3),
              blurRadius: 10,
            ),
          ];
        } else if (selected) {
          switch (style) {
            case UiStyle.ios:
              fill = scheme.onSurface;
              foreground = scheme.surface;
            case UiStyle.material:
              fill = scheme.secondaryContainer;
              foreground = scheme.onSecondaryContainer;
            case UiStyle.harmony:
              fill = accentColor;
              foreground = onAccent;
              gradient = LinearGradient(
                begin: Alignment.topLeft,
                end: Alignment.bottomRight,
                colors: <Color>[
                  Color.lerp(accentColor, Colors.white, 0.14)!,
                  Color.lerp(accentColor, Colors.black, 0.16)!,
                ],
              );
              shadows = <BoxShadow>[
                BoxShadow(
                  color: accentColor.withAlpha(90),
                  offset: const Offset(0, 4),
                  blurRadius: 12,
                ),
              ];
            case UiStyle.current:
              fill = accentColor;
              foreground = onAccent;
              shadows = <BoxShadow>[
                BoxShadow(
                  color: accentColor.withAlpha(70),
                  offset: const Offset(0, 3),
                  blurRadius: 10,
                ),
              ];
          }
        } else if (cfg.globalGlassActive) {
          // Chip category: alpha 0.50 at translucency 100%,
          // opaque at 0% (true translucency; the panel behind
          // plus blur/scrim carry anti-ghosting).
          fill = scheme.surfaceContainerHighest
              .withValues(alpha: cfg.chipAlpha);
          foreground = scheme.onSurface;
          final BorderSide? side = glassFrameSide(context);
          border = side == null ? null : Border.all(color: side.color);
          shadows = <BoxShadow>[
            BoxShadow(
              color: Colors.black.withAlpha(cfg.darkMode ? 60 : 24),
              offset: const Offset(0, 2),
              blurRadius: 8,
            ),
          ];
        } else if (onWallpaper || onDark) {
          final Color wall = onDark ? Colors.white : cfg.onWallpaper;
          switch (style) {
            case UiStyle.harmony:
              // Glass off: opaque face (Harmony white card).
              fill = onDark
                  ? Colors.white
                  : scheme.surfaceContainerLowest;
              foreground = onDark
                  ? Colors.black
                  : scheme.onSurface;
              shadows = <BoxShadow>[
                BoxShadow(
                  color: Colors.black.withAlpha(28),
                  offset: const Offset(0, 2),
                  blurRadius: 8,
                ),
              ];
            case UiStyle.material:
              fill = Colors.transparent;
              foreground = wall;
              border = Border.all(color: wall.withAlpha(90));
            case UiStyle.ios:
              fill = wall.withAlpha(34);
              foreground = wall;
              border = Border.all(color: wall.withAlpha(28));
            case UiStyle.current:
              fill = wall.withAlpha(26);
              foreground = wall;
              border = Border.all(color: wall.withAlpha(36));
          }
        } else {
          switch (style) {
            case UiStyle.harmony:
              fill = scheme.surfaceContainerLowest;
              foreground = scheme.onSurface;
              shadows = <BoxShadow>[
                BoxShadow(
                  color: Colors.black.withAlpha(20),
                  offset: const Offset(0, 2),
                  blurRadius: 8,
                ),
              ];
            case UiStyle.material:
              fill = Colors.transparent;
              foreground = scheme.onSurfaceVariant;
              border = Border.all(color: scheme.outlineVariant);
            case UiStyle.ios:
              fill = scheme.surfaceContainerHighest;
              foreground = scheme.onSurface;
            case UiStyle.current:
              fill = scheme.surfaceContainerHighest.withAlpha(160);
              foreground = scheme.onSurface;
              border =
                  Border.all(color: scheme.outlineVariant.withAlpha(120));
          }
        }

        final Widget labelText = Text(
          label,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          textAlign: TextAlign.center,
          // No font padding / leading trim games: glyph box is the
          // line box, so centring the row centres the characters.
          textHeightBehavior: const TextHeightBehavior(
            applyHeightToFirstAscent: false,
            applyHeightToLastDescent: false,
          ),
          style: TextStyle(
            fontSize: 14,
            height: 1.0,
            letterSpacing: 0.2,
            fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
            color: foreground,
          ),
        );
        // Embossed face like every other button: shared gradient
        // (lit top, shaded foot, stronger when selected), shared
        // shadow pair with an accent glow on the selected cell,
        // edge lines below. Flat fills read as stickers. Even the
        // near-transparent wallpaper faces (iOS/Material/native
        // unselected) keep their border and gain the contact
        // shadow, so the pill lifts off the wallpaper instead of
        // floating as bare text.
        if (gradient == null && fill.a > 0.05) {
          gradient = embossGradient(fill, cfg.darkMode, selected: selected);
        }
        if (shadows.isEmpty) {
          shadows = embossShadows(cfg.darkMode,
              selected: selected, accent: accentColor);
        } else if (selected) {
          shadows = <BoxShadow>[
            ...shadows,
            BoxShadow(
              color: accentColor.withAlpha(cfg.darkMode ? 72 : 52),
              offset: const Offset(0, 5),
              blurRadius: 14,
              spreadRadius: -4,
            ),
          ];
        }
        final Widget pill = AnimatedContainer(
          duration: const Duration(milliseconds: 200),
          curve: Curves.easeOut,
          height: 34,
          // Centre the stack in the fixed-height pill; without this
          // the Stack's row sat at the top and the label rode high
          // (筛选项字偏上).
          alignment: Alignment.center,
          padding: EdgeInsets.symmetric(
            horizontal: style == UiStyle.harmony ? 18 : 16,
          ),
          decoration: BoxDecoration(
            color: gradient == null ? fill : null,
            gradient: gradient,
            borderRadius: borderRadius,
            border: border,
            boxShadow: shadows,
          ),
          child: Stack(
            clipBehavior: Clip.none,
            children: <Widget>[
              Positioned.fill(
                child: ClipRRect(
                  borderRadius: borderRadius,
                  child: EmbossEdgeLines(
                      dark: cfg.darkMode, selected: selected),
                ),
              ),
              Row(
                mainAxisSize: expand ? MainAxisSize.max : MainAxisSize.min,
                mainAxisAlignment: MainAxisAlignment.center,
                crossAxisAlignment: CrossAxisAlignment.center,
                children: <Widget>[
                  if (selected && style == UiStyle.material) ...<Widget>[
                    Icon(Icons.check, size: 15, color: foreground),
                    const SizedBox(width: 4),
                  ],
                  if (expand)
                    Flexible(child: labelText)
                  else
                    labelText,
                ],
              ),
            ],
          ),
        );
        return Semantics(
          button: true,
          selected: selected,
          label: label,
          child: PressScale(
            enabled: onTap != null,
            pressedScale: 0.94,
            borderRadius: borderRadius,
            child: Opacity(
            opacity: onTap == null ? 0.45 : 1,
            child: Material(
              color: Colors.transparent,
              child: InkWell(
                borderRadius: borderRadius,
                onTap: onTap,
                child: pill,
              ),
            ),
            ),
          ),
        );
      },
    );
  }
}

/// Fine-grained crash containment scope.
///
/// The global ErrorWidget.builder (main.dart) returns a
/// [GuardErrorProbe]; when the failing subtree sits inside a
/// [GuardedScope] / [GuardedSliverScope], the probe finds the
/// nearest scope and asks it to swap in its fallback on the
/// next frame. Without this, one throwing grid / shell bar /
/// RFW home degraded to a shrink box — a blank page area, a
/// missing bottom bar with no way to navigate, or a themed
/// home whose 恢复默认主题 entry vanished with the theme.
/// Outside any scope the probe is just the old shrink box.
class _GuardScopeData extends InheritedWidget {
  const _GuardScopeData({required this.report, required super.child});

  final VoidCallback report;

  @override
  bool updateShouldNotify(_GuardScopeData oldWidget) =>
      report != oldWidget.report;
}

/// What ErrorWidget.builder returns: invisible, but reports to
/// the nearest guard scope so it can show its fallback.
class GuardErrorProbe extends StatelessWidget {
  const GuardErrorProbe({super.key});

  @override
  Widget build(BuildContext context) {
    final _GuardScopeData? scope =
        context.dependOnInheritedWidgetOfExactType<_GuardScopeData>();
    if (scope != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) => scope.report());
    }
    return const SizedBox.shrink();
  }
}

/// Box guard: [child] throwing during build swaps to
/// [fallback] (built lazily, only on failure). [resetKey]
/// changing re-arms the guard (e.g. a new theme id), so a
/// recovered subtree is tried again instead of staying on the
/// fallback forever.
///
/// With a non-zero [failureDelay] the first throw does not swap
/// at once: theme switches rebuild the RFW home before its data
/// lands, and a template reading not-yet-fed fields throws for
/// a frame or two, then renders fine — swapping immediately
/// flashed 主题加载失败 on every switch. During the delay the
/// child stays mounted (the failing spot is the probe's shrink
/// box, the rest renders); a new child instance or [resetKey]
/// cancels the pending failure, and only a subtree that still
/// throws on a forced retry after the delay earns the fallback.
class GuardedScope extends StatefulWidget {
  const GuardedScope({
    super.key,
    required this.child,
    required this.fallback,
    this.resetKey,
    this.failureDelay = Duration.zero,
  });

  final Widget child;
  final Widget Function(BuildContext context) fallback;
  final Object? resetKey;
  final Duration failureDelay;

  @override
  State<GuardedScope> createState() => _GuardedScopeState();
}

class _GuardedScopeState extends State<GuardedScope> {
  bool _failed = false;
  bool _pending = false;
  bool _awaitingRetry = false;
  int _generation = 0;
  int _retry = 0;

  @override
  void didUpdateWidget(GuardedScope oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.resetKey != widget.resetKey) {
      _failed = false;
      _cancelPending();
    } else if (_pending && !identical(oldWidget.child, widget.child)) {
      // Fresh content (e.g. the themed home's data landed and it
      // rebuilt): the throw belonged to the previous content.
      _cancelPending();
    }
  }

  void _cancelPending() {
    _pending = false;
    _awaitingRetry = false;
    _generation++;
  }

  void _report() {
    if (!mounted || _failed) return;
    if (_awaitingRetry) {
      // Still throwing on the forced retry: a real failure.
      setState(() {
        _failed = true;
        _pending = false;
        _awaitingRetry = false;
      });
      return;
    }
    if (_pending) return;
    if (widget.failureDelay == Duration.zero) {
      setState(() => _failed = true);
      return;
    }
    _pending = true;
    final int generation = ++_generation;
    unawaited(Future<void>.delayed(widget.failureDelay, () {
      if (!mounted || generation != _generation || _failed) return;
      // No fresh content arrived during the delay: remount the
      // subtree once. If it throws again the probe reports while
      // _awaitingRetry and the fallback shows; if it builds, the
      // pending failure clears below.
      setState(() {
        _awaitingRetry = true;
        _retry++;
      });
      unawaited(Future<void>.delayed(
          const Duration(milliseconds: 400), () {
        if (!mounted || generation != _generation || _failed) return;
        setState(() {
          _pending = false;
          _awaitingRetry = false;
        });
      }));
    }));
  }

  @override
  Widget build(BuildContext context) {
    if (_failed) return widget.fallback(context);
    return _GuardScopeData(
      report: _report,
      child: KeyedSubtree(
        key: ValueKey<int>(_retry),
        child: widget.child,
      ),
    );
  }
}

/// Sliver twin of [GuardedScope] for the home grid: the
/// fallback must itself be a sliver. A throwing grid sliver is
/// replaced by the framework with a box error widget for one
/// frame; the probe reports and the next frame this scope
/// returns the fallback sliver instead of leaving the scroll
/// view with a mismatched box (which cascaded to a blank home).
class GuardedSliverScope extends StatefulWidget {
  const GuardedSliverScope({
    super.key,
    required this.child,
    required this.fallback,
    this.resetKey,
  });

  final Widget child;
  final Widget Function(BuildContext context) fallback;
  final Object? resetKey;

  @override
  State<GuardedSliverScope> createState() => _GuardedSliverScopeState();
}

class _GuardedSliverScopeState extends State<GuardedSliverScope> {
  bool _failed = false;

  @override
  void didUpdateWidget(GuardedSliverScope oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.resetKey != widget.resetKey) _failed = false;
  }

  void _report() {
    if (mounted && !_failed) setState(() => _failed = true);
  }

  @override
  Widget build(BuildContext context) {
    if (_failed) return widget.fallback(context);
    return _GuardScopeData(report: _report, child: widget.child);
  }
}
