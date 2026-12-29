import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

import 'ui_glass.dart';
import 'ui_style.dart';

/// The shared visual colour picker for the theme editors: a
/// preset swatch grid, HSV sliders with gradient tracks, a live
/// preview with a hex readout, and a manual hex field as the
/// secondary entry. Confirming returns the picked colour;
/// cancelling (or dismissing) returns null and changes nothing.
/// Hand-rolled on material_ui primitives — no picker package.

/// Preset swatches: neutrals, a chromatic spread, and the app's
/// own signature theme colours （午夜影院 / 亮色 / 暖白影院）.
const List<String> colorPickerPresets = <String>[
  '#FFFFFF', '#E8EAED', '#BDC1C6', '#80868B', '#5F6368', '#3C4043',
  '#000000',
  '#F44336', '#E91E63', '#9C27B0', '#673AB7', '#3F51B5', '#2196F3',
  '#03A9F4', '#00BCD4', '#009688', '#4CAF50', '#8BC34A', '#CDDC39',
  '#FFEB3B', '#FFC107', '#FF9800', '#FF5722', '#795548',
  '#C3D7B5', '#BDCAFF', '#F5F0E6', '#141917',
];

/// Formats [color] as '#RRGGBB' (lowercase unless [upperCase]).
String colorPickerHex(Color color, {bool upperCase = false}) {
  final int v = (color.r * 255).round() << 16 |
      (color.g * 255).round() << 8 |
      (color.b * 255).round();
  final String hex = '#${v.toRadixString(16).padLeft(6, '0')}';
  return upperCase ? hex.toUpperCase() : hex;
}

Color? _parseHex(String raw) {
  String h = raw.trim().replaceAll('#', '');
  if (h.length == 3) {
    h = h.split('').map((String c) => '$c$c').join();
  }
  if (h.length != 6) return null;
  final int? v = int.tryParse(h, radix: 16);
  return v == null ? null : Color(0xFF000000 | v);
}

/// (hue 0..360, saturation 0..1, value 0..1) for [color].
(double, double, double) _hsvOf(Color color) {
  final double r = color.r, g = color.g, b = color.b;
  final double max = math.max(r, math.max(g, b));
  final double min = math.min(r, math.min(g, b));
  final double d = max - min;
  double h = 0;
  if (d > 0) {
    if (max == r) {
      h = 60 * (((g - b) / d) % 6);
    } else if (max == g) {
      h = 60 * ((b - r) / d + 2);
    } else {
      h = 60 * ((r - g) / d + 4);
    }
  }
  if (h < 0) h += 360;
  final double s = max == 0 ? 0 : d / max;
  return (h, s, max);
}

Color _colorOfHsv(double h, double s, double v) {
  final double c = v * s;
  final double x = c * (1 - ((h / 60) % 2 - 1).abs());
  final double m = v - c;
  double r = 0, g = 0, b = 0;
  if (h < 60) {
    r = c;
    g = x;
  } else if (h < 120) {
    r = x;
    g = c;
  } else if (h < 180) {
    g = c;
    b = x;
  } else if (h < 240) {
    g = x;
    b = c;
  } else if (h < 300) {
    r = x;
    b = c;
  } else {
    r = c;
    b = x;
  }
  return Color.fromARGB(
    255,
    ((r + m) * 255).round(),
    ((g + m) * 255).round(),
    ((b + m) * 255).round(),
  );
}

/// Opens the picker for [initialColor]; resolves to the confirmed
/// colour, or null when the user cancels.
Future<Color?> showColorPickerDialog(
  BuildContext context, {
  required String title,
  required Color initialColor,
  ColorScheme? scheme,
}) {
  return showDialog<Color>(
    context: context,
    barrierColor: glassBarrierColor(),
    builder: (BuildContext context) => _ColorPickerDialog(
        title: title, initialColor: initialColor, scheme: scheme),
  );
}

/// A full component theme derived from [scheme] — the palette
/// being edited — for every dialog the theme editors open.
///
/// Swapping only `colorScheme` (the old approach) left the
/// baked-in component themes of the applied theme in place:
/// textTheme / dialogTheme title+content styles, input label
/// and hint styles, button foregrounds and icon colours all
/// kept the applied theme's colours, so under a non-native
/// interface style (whose component themes pin their own text
/// colours) editing a palette of the opposite lightness gave
/// dialogs whose title and body text vanished into the face.
/// Here every colour-bearing component theme is re-derived
/// from [scheme] while shapes/radii from [base] (the interface
/// style) survive.
ThemeData derivedDialogTheme(ThemeData base, ColorScheme scheme) {
  InputBorder? recolorBorder(InputBorder? border, Color color) {
    if (border is OutlineInputBorder) {
      return border.copyWith(borderSide: BorderSide(color: color));
    }
    if (border is UnderlineInputBorder) {
      return border.copyWith(borderSide: BorderSide(color: color));
    }
    return border;
  }

  final InputDecorationThemeData input = base.inputDecorationTheme;
  // The derived theme below re-derives every face solid from
  // [scheme]; while the global glass switch is on it is
  // re-glassified at the end, so editor dialogs and the code
  // page keep the glass treatment (tint + frame, alpha floors)
  // in the edited palette instead of turning solid inside a
  // glass app. Off: the derived theme exactly as before.
  final UiConfig cfg = uiConfig.value;
  ButtonStyle buttonStyle(Color foreground, {Color? background, Color? side}) {
    return ButtonStyle(
      foregroundColor: WidgetStatePropertyAll<Color>(foreground),
      backgroundColor: background == null
          ? null
          : WidgetStatePropertyAll<Color>(background),
      side: side == null
          ? null
          : WidgetStatePropertyAll<BorderSide>(BorderSide(color: side)),
    );
  }

  final ThemeData derived = base.copyWith(
    colorScheme: scheme,
    brightness: scheme.brightness,
    scaffoldBackgroundColor: scheme.surface,
    textTheme: base.textTheme.apply(
      bodyColor: scheme.onSurface,
      displayColor: scheme.onSurface,
      decorationColor: scheme.onSurface,
    ),
    primaryTextTheme: base.primaryTextTheme.apply(
      bodyColor: scheme.onSurface,
      displayColor: scheme.onSurface,
      decorationColor: scheme.onSurface,
    ),
    iconTheme: base.iconTheme.copyWith(color: scheme.onSurfaceVariant),
    primaryIconTheme:
        base.primaryIconTheme.copyWith(color: scheme.onSurface),
    // Pages opened under this theme (the whole-theme code
    // editor) have an AppBar: without deriving it, the applied
    // theme's appBarTheme kept its baked title/icon colours, so
    // a non-native style + opposite-lightness palette made the
    // code page title vanish into its bar.
    appBarTheme: base.appBarTheme.copyWith(
      backgroundColor: scheme.surface,
      foregroundColor: scheme.onSurface,
      surfaceTintColor: Colors.transparent,
      iconTheme: IconThemeData(color: scheme.onSurface),
      actionsIconTheme: IconThemeData(color: scheme.onSurface),
      titleTextStyle: (base.appBarTheme.titleTextStyle ??
              base.textTheme.titleLarge)
          ?.copyWith(color: scheme.onSurface),
    ),
    dialogTheme: base.dialogTheme.copyWith(
      backgroundColor: scheme.surfaceContainerHigh,
      surfaceTintColor: Colors.transparent,
      titleTextStyle:
          (base.dialogTheme.titleTextStyle ?? base.textTheme.titleLarge)
              ?.copyWith(color: scheme.onSurface),
      contentTextStyle:
          (base.dialogTheme.contentTextStyle ?? base.textTheme.bodyMedium)
              ?.copyWith(color: scheme.onSurface),
    ),
    inputDecorationTheme: input.copyWith(
      labelStyle: TextStyle(color: scheme.onSurfaceVariant),
      floatingLabelStyle: TextStyle(color: scheme.primary),
      hintStyle: TextStyle(color: scheme.onSurfaceVariant),
      helperStyle: TextStyle(color: scheme.onSurfaceVariant),
      errorStyle: TextStyle(color: scheme.error),
      prefixIconColor: scheme.onSurfaceVariant,
      suffixIconColor: scheme.onSurfaceVariant,
      fillColor: scheme.surfaceContainerLow,
      enabledBorder: recolorBorder(input.enabledBorder, scheme.outline),
      focusedBorder: recolorBorder(input.focusedBorder, scheme.primary),
      border: recolorBorder(input.border, scheme.outline),
      errorBorder: recolorBorder(input.errorBorder, scheme.error),
      focusedErrorBorder:
          recolorBorder(input.focusedErrorBorder, scheme.error),
    ),
    textButtonTheme: TextButtonThemeData(
        style: buttonStyle(scheme.primary)),
    filledButtonTheme: FilledButtonThemeData(
        style: buttonStyle(scheme.onPrimary, background: scheme.primary)),
    outlinedButtonTheme: OutlinedButtonThemeData(
        style: buttonStyle(scheme.primary, side: scheme.outline)),
    iconButtonTheme: IconButtonThemeData(
        style: buttonStyle(scheme.onSurfaceVariant)),
    listTileTheme: base.listTileTheme.copyWith(
      textColor: scheme.onSurface,
      iconColor: scheme.onSurfaceVariant,
      tileColor: Colors.transparent,
      selectedTileColor: scheme.primaryContainer,
      selectedColor: scheme.onPrimaryContainer,
      subtitleTextStyle: TextStyle(color: scheme.onSurfaceVariant),
    ),
    dividerTheme: base.dividerTheme.copyWith(color: scheme.outlineVariant),
    chipTheme: base.chipTheme.copyWith(
      backgroundColor: scheme.surfaceContainer,
      disabledColor: scheme.surfaceContainerLow,
      selectedColor: scheme.primaryContainer,
      secondarySelectedColor: scheme.primaryContainer,
      labelStyle: TextStyle(color: scheme.onSurface),
      secondaryLabelStyle: TextStyle(color: scheme.onPrimaryContainer),
      side: BorderSide(color: scheme.outlineVariant),
      iconTheme: IconThemeData(color: scheme.onSurfaceVariant),
      checkmarkColor: scheme.onPrimaryContainer,
    ),
    sliderTheme: base.sliderTheme.copyWith(
      activeTrackColor: scheme.primary,
      inactiveTrackColor: scheme.surfaceContainerHighest,
      thumbColor: scheme.primary,
      overlayColor: scheme.primary.withAlpha(32),
      valueIndicatorColor: scheme.primary,
      valueIndicatorTextStyle: TextStyle(color: scheme.onPrimary),
    ),
    switchTheme: SwitchThemeData(
      thumbColor: WidgetStateProperty.resolveWith<Color?>(
          (Set<WidgetState> states) => states.contains(WidgetState.selected)
              ? scheme.onPrimary
              : scheme.onSurfaceVariant),
      trackColor: WidgetStateProperty.resolveWith<Color?>(
          (Set<WidgetState> states) => states.contains(WidgetState.selected)
              ? scheme.primary
              : scheme.surfaceContainerHighest),
      trackOutlineColor:
          WidgetStatePropertyAll<Color>(scheme.outlineVariant),
    ),
    checkboxTheme: CheckboxThemeData(
      fillColor: WidgetStateProperty.resolveWith<Color?>(
          (Set<WidgetState> states) => states.contains(WidgetState.selected)
              ? scheme.primary
              : Colors.transparent),
      checkColor: WidgetStatePropertyAll<Color>(scheme.onPrimary),
      side: BorderSide(color: scheme.onSurfaceVariant),
    ),
    radioTheme: RadioThemeData(
      fillColor: WidgetStateProperty.resolveWith<Color?>(
          (Set<WidgetState> states) => states.contains(WidgetState.selected)
              ? scheme.primary
              : scheme.onSurfaceVariant),
    ),
    progressIndicatorTheme: base.progressIndicatorTheme.copyWith(
      color: scheme.primary,
      linearTrackColor: scheme.surfaceContainerHighest,
      circularTrackColor: scheme.surfaceContainerHighest,
    ),
    scrollbarTheme: base.scrollbarTheme.copyWith(
      thumbColor:
          WidgetStatePropertyAll<Color>(scheme.onSurfaceVariant.withAlpha(160)),
    ),
    popupMenuTheme: base.popupMenuTheme.copyWith(
      color: scheme.surfaceContainerHigh,
      surfaceTintColor: Colors.transparent,
      textStyle: TextStyle(color: scheme.onSurface),
      iconColor: scheme.onSurfaceVariant,
    ),
    bottomSheetTheme: base.bottomSheetTheme.copyWith(
      backgroundColor: scheme.surfaceContainerLow,
      modalBackgroundColor: scheme.surfaceContainerLow,
      surfaceTintColor: Colors.transparent,
    ),
    cardTheme: base.cardTheme.copyWith(
      color: scheme.surfaceContainerLow,
      surfaceTintColor: Colors.transparent,
    ),
    snackBarTheme: base.snackBarTheme.copyWith(
      backgroundColor: scheme.inverseSurface,
      contentTextStyle: TextStyle(color: scheme.onInverseSurface),
      actionTextColor: scheme.inversePrimary,
    ),
    tooltipTheme: base.tooltipTheme.copyWith(
      decoration: BoxDecoration(
        color: scheme.inverseSurface,
        borderRadius: BorderRadius.circular(8),
      ),
      textStyle: TextStyle(color: scheme.onInverseSurface),
    ),
    tabBarTheme: base.tabBarTheme.copyWith(
      labelColor: scheme.primary,
      unselectedLabelColor: scheme.onSurfaceVariant,
      indicatorColor: scheme.primary,
      dividerColor: scheme.outlineVariant,
    ),
    segmentedButtonTheme: SegmentedButtonThemeData(
      style: ButtonStyle(
        foregroundColor: WidgetStateProperty.resolveWith<Color?>(
            (Set<WidgetState> states) =>
                states.contains(WidgetState.selected)
                    ? scheme.onPrimaryContainer
                    : scheme.onSurface),
        backgroundColor: WidgetStateProperty.resolveWith<Color?>(
            (Set<WidgetState> states) =>
                states.contains(WidgetState.selected)
                    ? scheme.primaryContainer
                    : Colors.transparent),
        side: WidgetStatePropertyAll<BorderSide>(
            BorderSide(color: scheme.outlineVariant)),
      ),
    ),
    dropdownMenuTheme: base.dropdownMenuTheme.copyWith(
      textStyle: TextStyle(color: scheme.onSurface),
      menuStyle: MenuStyle(
        backgroundColor:
            WidgetStatePropertyAll<Color>(scheme.surfaceContainerHigh),
        surfaceTintColor:
            const WidgetStatePropertyAll<Color>(Colors.transparent),
      ),
    ),
  );
  if (!cfg.globalGlassActive) return derived;
  return glassifyTheme(
    derived,
    scheme,
    cfg.panelAlpha,
    null,
  );
}

class _ColorPickerDialog extends StatefulWidget {
  const _ColorPickerDialog(
      {required this.title, required this.initialColor, this.scheme});

  final String title;
  final Color initialColor;

  /// Face scheme override: the theme editor passes the palette
  /// being edited so the picker follows it, not the applied theme.
  final ColorScheme? scheme;

  @override
  State<_ColorPickerDialog> createState() => _ColorPickerDialogState();
}

class _ColorPickerDialogState extends State<_ColorPickerDialog> {
  late double _h;
  late double _s;
  late double _v;
  late final TextEditingController _hexController;

  Color get _color => _colorOfHsv(_h, _s, _v);

  @override
  void initState() {
    super.initState();
    final (double, double, double) hsv = _hsvOf(widget.initialColor);
    _h = hsv.$1;
    _s = hsv.$2;
    _v = hsv.$3;
    _hexController = TextEditingController(
      text: colorPickerHex(widget.initialColor, upperCase: true),
    );
  }

  @override
  void dispose() {
    _hexController.dispose();
    super.dispose();
  }

  /// Moves the working colour; the hex field follows unless the
  /// change came from typing in it.
  void _setHsv(double h, double s, double v, {bool fromHex = false}) {
    setState(() {
      _h = h;
      _s = s;
      _v = v;
      if (!fromHex) {
        _hexController.text = colorPickerHex(_color, upperCase: true);
      }
    });
  }

  void _onHexChanged(String raw) {
    final Color? parsed = _parseHex(raw);
    if (parsed == null) return;
    final (double, double, double) hsv = _hsvOf(parsed);
    _setHsv(hsv.$1, hsv.$2, hsv.$3, fromHex: true);
  }

  Widget _presetSwatch(ColorScheme scheme, Color preset, Color current) {
    final bool selected = colorPickerHex(preset) == colorPickerHex(current);
    return InkWell(
      onTap: () {
        final (double, double, double) hsv = _hsvOf(preset);
        _setHsv(hsv.$1, hsv.$2, hsv.$3);
      },
      borderRadius: BorderRadius.circular(20),
      child: Container(
        width: 36,
        height: 36,
        decoration: BoxDecoration(
          color: preset,
          shape: BoxShape.circle,
          border: Border.all(
            color: selected ? scheme.primary : scheme.outlineVariant,
            width: selected ? 2.5 : 1,
          ),
          boxShadow: <BoxShadow>[
            BoxShadow(
              color: Colors.black.withAlpha(
                  scheme.brightness == Brightness.dark ? 72 : 36),
              offset: const Offset(0, 2),
              blurRadius: 6,
            ),
            if (selected)
              BoxShadow(
                color: scheme.primary.withAlpha(
                    scheme.brightness == Brightness.dark ? 56 : 40),
                offset: const Offset(0, 4),
                blurRadius: 12,
                spreadRadius: -4,
              ),
          ],
        ),
        child: selected
            ? Icon(
                Icons.check,
                size: 16,
                color: preset.computeLuminance() > 0.18
                    ? Colors.black
                    : Colors.white,
              )
            : null,
      ),
    );
  }

  Widget _sliderRow({
    required ColorScheme scheme,
    required String label,
    required String readout,
    required double fraction,
    required List<Color> gradient,
    required Color thumbColor,
    required ValueChanged<double> onChanged,
  }) {
    return Padding(
      padding: const EdgeInsets.only(top: 10),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Text(label,
                  style: TextStyle(fontSize: 13, color: scheme.onSurface)),
              const Spacer(),
              Text(
                readout,
                style: TextStyle(
                  fontSize: 12,
                  fontFamily: 'monospace',
                  color: scheme.onSurfaceVariant,
                ),
              ),
            ],
          ),
          _GradientSlider(
            fraction: fraction,
            gradient: gradient,
            thumbColor: thumbColor,
            onChanged: onChanged,
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme =
        widget.scheme ?? Theme.of(context).colorScheme;
    final Color color = _color;
    final String currentHex = colorPickerHex(color, upperCase: true);
    final Color onColor =
        color.computeLuminance() > 0.18 ? Colors.black : Colors.white;
    // The whole dialog builds under the derived editing-palette
    // theme (see derivedDialogTheme): title, body, input labels
    // and buttons pair with the face in every interface style,
    // not just the colour scheme. Builder so glassDialog and
    // every child read that theme, not the applied one above it.
    return Theme(
      data: derivedDialogTheme(Theme.of(context), scheme),
      child: Builder(
        builder: (BuildContext context) => glassDialog(
          context: context,
          solidColor: scheme.surfaceContainerHigh,
          insetPadding:
              const EdgeInsets.symmetric(horizontal: 20, vertical: 24),
          // GlassPickerShell, not AlertDialog: an AlertDialog's
          // own Dialog Center expands to the full inset area and
          // the glass face became a full-height empty slab. The
          // shell shrink-wraps to the picker content (scrolling
          // inside the 82% cap on short screens).
          child: GlassPickerShell(
            title: widget.title,
            showClose: false,
            child: SizedBox(
              width: 300,
              child: SingleChildScrollView(
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    Wrap(
                      spacing: 10,
                      runSpacing: 10,
                      children: <Widget>[
                        for (final String hex in colorPickerPresets)
                          _presetSwatch(scheme, _parseHex(hex)!, color),
                      ],
                    ),
                    const SizedBox(height: 16),
                    Container(
                      height: 46,
                      decoration: BoxDecoration(
                        color: color,
                        borderRadius: BorderRadius.circular(10),
                        border: Border.all(color: scheme.outlineVariant),
                      ),
                      alignment: Alignment.center,
                      child: Text(
                        currentHex,
                        style: TextStyle(
                          fontFamily: 'monospace',
                          fontSize: 14,
                          fontWeight: FontWeight.w600,
                          color: onColor,
                        ),
                      ),
                    ),
                    const SizedBox(height: 10),
                    TextField(
                      controller: _hexController,
                      onChanged: _onHexChanged,
                      style: TextStyle(
                          fontFamily: 'monospace',
                          fontSize: 13,
                          color: scheme.onSurface),
                      cursorColor: scheme.primary,
                      decoration: InputDecoration(
                        labelText: '十六进制',
                        labelStyle: TextStyle(color: scheme.onSurfaceVariant),
                        floatingLabelStyle: TextStyle(color: scheme.primary),
                        hintText: '#RRGGBB',
                        hintStyle: TextStyle(color: scheme.onSurfaceVariant),
                        isDense: true,
                        border: OutlineInputBorder(
                            borderSide: BorderSide(color: scheme.outline)),
                        enabledBorder: OutlineInputBorder(
                            borderSide: BorderSide(color: scheme.outline)),
                        focusedBorder: OutlineInputBorder(
                            borderSide: BorderSide(color: scheme.primary)),
                      ),
                    ),
                    _sliderRow(
                      scheme: scheme,
                      label: '色相',
                      readout: '${_h.round()}°',
                      fraction: _h / 360,
                      gradient: <Color>[
                        for (final double stop in <double>[
                          0, 60, 120, 180, 240, 300, 360,
                        ])
                          _colorOfHsv(stop, 1, 1),
                      ],
                      thumbColor: _colorOfHsv(_h, 1, 1),
                      onChanged: (double f) => _setHsv(f * 360, _s, _v),
                    ),
                    _sliderRow(
                      scheme: scheme,
                      label: '饱和度',
                      readout: '${(_s * 100).round()}%',
                      fraction: _s,
                      gradient: <Color>[
                        _colorOfHsv(_h, 0, _v),
                        _colorOfHsv(_h, 1, _v),
                      ],
                      thumbColor: color,
                      onChanged: (double f) => _setHsv(_h, f, _v),
                    ),
                    _sliderRow(
                      scheme: scheme,
                      label: '明度',
                      readout: '${(_v * 100).round()}%',
                      fraction: _v,
                      gradient: <Color>[
                        Colors.black,
                        _colorOfHsv(_h, _s, 1),
                      ],
                      thumbColor: color,
                      onChanged: (double f) => _setHsv(_h, _s, f),
                    ),
                  ],
                ),
              ),
            ),
            actions: <Widget>[
              TextButton(
                onPressed: () => Navigator.of(context).pop(),
                child: const Text('取消'),
              ),
              FilledButton(
                onPressed: () => Navigator.of(context).pop(_color),
                child: const Text('确定'),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// A slider whose track is a colour gradient: tap or drag anywhere
/// on the bar to set the fraction. The thumb rides the inset track
/// so it never overflows the ends.
class _GradientSlider extends StatelessWidget {
  const _GradientSlider({
    required this.fraction,
    required this.gradient,
    required this.thumbColor,
    required this.onChanged,
  });

  final double fraction;
  final List<Color> gradient;
  final Color thumbColor;
  final ValueChanged<double> onChanged;

  static const double _inset = 11;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return LayoutBuilder(
      builder: (BuildContext context, BoxConstraints constraints) {
        final double width = constraints.maxWidth;
        final double track = math.max(0, width - _inset * 2);
        double fractionOf(double dx) => track <= 0
            ? 0
            : ((dx - _inset) / track).clamp(0.0, 1.0).toDouble();
        return GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTapDown: (TapDownDetails d) =>
              onChanged(fractionOf(d.localPosition.dx)),
          onHorizontalDragStart: (DragStartDetails d) =>
              onChanged(fractionOf(d.localPosition.dx)),
          onHorizontalDragUpdate: (DragUpdateDetails d) =>
              onChanged(fractionOf(d.localPosition.dx)),
          child: SizedBox(
            height: 32,
            child: Stack(
              clipBehavior: Clip.none,
              children: <Widget>[
                Positioned(
                  left: _inset,
                  right: _inset,
                  top: 9,
                  child: Container(
                    height: 14,
                    decoration: BoxDecoration(
                      gradient: LinearGradient(colors: gradient),
                      borderRadius: BorderRadius.circular(7),
                      border: Border.all(color: scheme.outlineVariant),
                    ),
                  ),
                ),
                Positioned(
                  left: _inset + track * fraction - _inset,
                  top: 5,
                  child: Container(
                    width: 22,
                    height: 22,
                    decoration: BoxDecoration(
                      color: thumbColor,
                      shape: BoxShape.circle,
                      border: Border.all(color: Colors.white, width: 2.5),
                      boxShadow: const <BoxShadow>[
                        BoxShadow(
                          color: Color(0x40000000),
                          blurRadius: 3,
                          offset: Offset(0, 1),
                        ),
                      ],
                    ),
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
