import 'dart:async';
import 'dart:convert';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/services.dart' show MethodChannel;
import 'package:material_ui/material_ui.dart';

import 'bottom_nav_style.dart';
import 'global_theme.dart';
import 'home_theme.dart';
import 'merged_theme.dart';
import 'ui_glass.dart';
import 'ui_style.dart';
import 'widgets/poster_loader.dart';

/// 光影活主题 (flagship live theme): one switch turns on the whole
/// flagship combination — the native immersive home （大图轮播 +
/// 分区）, the 液态玻璃 bottom bar, both glass systems, and the
/// live colour engine below. Turning it off restores the exact
/// state captured before it was enabled (merged/home/global theme
/// ids, interface style, bottom-bar pick, both glass systems and
/// their parameters), so nothing of the flagship combination
/// leaks into the restored look.
///
/// Live colour: the current banner/hero poster's palette is
/// sampled (themed_home already extracts it for the immersive
/// ground; the stock banner extracts through
/// [sampleLivePaletteFromUrl]) and published to [livePalette].
/// While the flagship is on, main.dart derives the whole
/// ColorScheme from that palette (contrast-clamped, see
/// [liveScheme]), the shell bar takes its accent/tint from it,
/// and the immersive home animates its ground + glow orbs
/// between posters. MaterialApp's AnimatedTheme interpolates the
/// scheme, so poster switches flow instead of snapping. Sampling
/// is cached per image URL and publish-throttled; a failed sample
/// simply keeps the previous palette (or the theme's own colours
/// before the first sample lands) — never a crash, never a blank.
///
/// Persistence: one JSON document host-side (`live_theme_state`
/// in the C1 prefs, in Backup's whitelist): {enabled, snapshot}.
/// The flagship combination itself is a dedicated merged record
/// （光影活主题， found by name + marker like the random record)
/// whose materialized source carries nativeImmersive, so the
/// home structure, palette and bar declaration apply through the
/// exact same path as any other theme card.

const String liveThemeName = '光影活主题';
const String liveThemeMarker = '旗舰组合：沉浸轮播主页 + 液态玻璃底栏 + 海报活取色';

const MethodChannel _channel =
    MethodChannel('com.github.maoyingshi.osc.tv/ui_config');

/// Whether the flagship combination is on. Loaded in main()
/// before the first frame; toggled only through
/// [enableLiveTheme] / [disableLiveTheme].
final ValueNotifier<bool> liveThemeEnabled = ValueNotifier<bool>(false);

/// The palette sampled from the current hero/banner poster.
/// Null until the first sample lands (the theme's own colours
/// show meanwhile). Published regardless of the flagship switch
/// (cheap, cached) so enabling it colours instantly.
final ValueNotifier<LivePalette?> livePalette =
    ValueNotifier<LivePalette?>(null);

/// Home scroll offset (dp) while the flagship is on, fed by the
/// immersive home's scroll notifications; the glow orbs parallax
/// against it. Plain notifier, no rebuild of the list itself.
final ValueNotifier<double> liveScrollOffset = ValueNotifier<double>(0);

class LivePalette {
  const LivePalette({
    required this.primary,
    required this.secondary,
    required this.background,
  });

  final Color primary;
  final Color secondary;
  final Color background;

  @override
  bool operator ==(Object other) =>
      other is LivePalette &&
      other.primary == primary &&
      other.secondary == secondary &&
      other.background == background;

  @override
  int get hashCode => Object.hash(primary, secondary, background);
}

/// Pre-flagship state, captured on enable and replayed on
/// disable. Null when the flagship has never been enabled (or
/// after a restore consumed it).
Map<String, Object?>? _snapshot;

bool _loaded = false;

/// Loads the persisted flagship state. Never throws.
Future<void> loadLiveTheme() async {
  try {
    final String? raw =
        await _channel.invokeMethod<String>('getLiveThemeState');
    if (raw != null && raw.trim().isNotEmpty) {
      final Object? decoded = jsonDecode(raw);
      if (decoded is Map) {
        liveThemeEnabled.value = decoded['enabled'] == true;
        final Object? snap = decoded['snapshot'];
        _snapshot = snap is Map
            ? <String, Object?>{
                for (final MapEntry<dynamic, dynamic> e in snap.entries)
                  '${e.key}': e.value,
              }
            : null;
      }
    }
  } catch (_) {
    // Keep defaults; a later toggle rewrites the document.
  }
  _loaded = true;
}

Future<void> _persist() async {
  try {
    await _channel.invokeMethod<void>(
      'setLiveThemeState',
      jsonEncode(<String, Object?>{
        'enabled': liveThemeEnabled.value,
        'snapshot': _snapshot,
      }),
    );
  } catch (_) {
    // Session state still applies; persistence retries next toggle.
  }
}

// ----------------------------------------------------------------
// Live colour engine
// ----------------------------------------------------------------

DateTime _lastPublish = DateTime.fromMillisecondsSinceEpoch(0);
LivePalette? _pendingPalette;
Timer? _publishTimer;

/// Publishes a sampled palette, throttled: poster carousels flip
/// every few seconds and a fast manual swipe can fire several
/// samples in a row; the scheme animation is ~200ms, so
/// publishes closer than 300ms coalesce to the latest. Identical
/// palettes never notify (no whole-app rebuild for nothing).
void publishLivePalette(LivePalette palette) {
  if (livePalette.value == palette) return;
  final DateTime now = DateTime.now();
  final int since = now.difference(_lastPublish).inMilliseconds;
  if (since >= 300) {
    _lastPublish = now;
    livePalette.value = palette;
    return;
  }
  _pendingPalette = palette;
  _publishTimer ??= Timer(Duration(milliseconds: 300 - since), () {
    _publishTimer = null;
    final LivePalette? pending = _pendingPalette;
    _pendingPalette = null;
    if (pending != null && livePalette.value != pending) {
      _lastPublish = DateTime.now();
      livePalette.value = pending;
    }
  });
}

/// Convenience for the immersive home's existing extraction
/// ([primary, secondary, background] ARGB ints).
void publishLivePaletteArgb(List<int> palette) {
  if (palette.length < 3) return;
  publishLivePalette(LivePalette(
    primary: Color(palette[0]),
    secondary: Color(palette[1]),
    background: Color(palette[2]),
  ));
}

final Map<String, LivePalette> _sampleCache = <String, LivePalette>{};
final Set<String> _samplePending = <String>{};

Timer? _sampleTimer;
String? _pendingSampleUrl;

/// Samples [url]'s palette and publishes it. 取色不拖海报：
/// sampling is deferred briefly and coalesced to the latest
/// poster (a fast carousel swipe samples once), then shares the
/// visible poster's own download through PosterLoader at palette
/// priority — de-duplicated, disk-cached, decoded at 48px. The
/// old bare NetworkImage re-downloaded the poster at original
/// size under a different cache key, competing with the cards.
/// Cached per URL, one in-flight sample per URL, failures keep
/// the previous palette. Only while the flagship is on.
void sampleLivePaletteFromUrl(String url,
    {Map<String, String> headers = const <String, String>{}}) {
  if (!liveThemeEnabled.value || url.isEmpty) return;
  final LivePalette? cached = _sampleCache[url];
  if (cached != null) {
    _sampleTimer?.cancel();
    _pendingSampleUrl = null;
    publishLivePalette(cached);
    return;
  }
  _pendingSampleUrl = url;
  _sampleTimer?.cancel();
  // Already-downloaded poster: sample now. Otherwise wait a beat
  // so visible posters claim the download slots first.
  final bool ready =
      PosterLoader.instance.isMemoryCached(url, headers: headers);
  _sampleTimer = Timer(Duration(milliseconds: ready ? 0 : 700), () {
    final String? target = _pendingSampleUrl;
    _pendingSampleUrl = null;
    if (target == null || !liveThemeEnabled.value) return;
    if (!_samplePending.add(target)) return;
    unawaited(() async {
      try {
        final LivePalette? palette = await _extractPalette(target, headers)
            .timeout(const Duration(seconds: 15), onTimeout: () => null);
        if (palette != null) {
          if (_sampleCache.length > 64) _sampleCache.clear();
          _sampleCache[target] = palette;
          // Only publish if this poster is still the latest ask.
          if (_pendingSampleUrl == null) publishLivePalette(palette);
        }
      } catch (_) {
        // Keep the previous palette.
      } finally {
        _samplePending.remove(target);
      }
    }());
  });
}

Future<LivePalette?> _extractPalette(
    String url, Map<String, String> headers) async {
  final PosterLoadHandle handle = PosterLoader.instance.load(
    url,
    headers: headers,
    priority: PosterPriority.palette,
  );
  try {
    final Uint8List bytes = await handle.future;
    final ui.Image? image = await decodePosterSmall(bytes);
    if (image == null) return null;
    const int size = 24;
    final ui.PictureRecorder recorder = ui.PictureRecorder();
    final ui.Canvas canvas = ui.Canvas(recorder);
    canvas.drawImageRect(
      image,
      ui.Rect.fromLTWH(
          0, 0, image.width.toDouble(), image.height.toDouble()),
      ui.Rect.fromLTWH(0, 0, size.toDouble(), size.toDouble()),
      ui.Paint()..filterQuality = ui.FilterQuality.low,
    );
    final ui.Image small = await recorder.endRecording().toImage(size, size);
    final ByteData? bytes2 =
        await small.toByteData(format: ui.ImageByteFormat.rawRgba);
    if (bytes2 == null) return null;
    return _paletteFromPixels(bytes2, size * size);
  } catch (_) {
    return null;
  } finally {
    handle.cancel();
  }
}

LivePalette? _paletteFromPixels(ByteData bytes, int pixelCount) {
  final Uint8List data = bytes.buffer.asUint8List();
  final List<List<int>> buckets =
      List<List<int>>.generate(64, (_) => <int>[0, 0, 0, 0]);
  int opaque = 0;
  for (int i = 0; i < pixelCount; i++) {
    final int offset = i * 4;
    if (data[offset + 3] < 125) continue;
    final int r = data[offset];
    final int g = data[offset + 1];
    final int b = data[offset + 2];
    final List<int> bucket =
        buckets[((r >> 6) << 4) | ((g >> 6) << 2) | (b >> 6)];
    bucket[0]++;
    bucket[1] += r;
    bucket[2] += g;
    bucket[3] += b;
    opaque++;
  }
  if (opaque == 0) return null;
  Color bucketColor(int index) {
    final List<int> bucket = buckets[index];
    return Color.fromARGB(
      255,
      (bucket[1] / bucket[0]).round(),
      (bucket[2] / bucket[0]).round(),
      (bucket[3] / bucket[0]).round(),
    );
  }

  int dominant = 0;
  for (int i = 1; i < buckets.length; i++) {
    if (buckets[i][0] > buckets[dominant][0]) dominant = i;
  }
  final Color primary = bucketColor(dominant);
  final double primaryHue = HSLColor.fromColor(primary).hue;
  int secondaryIndex = -1;
  double bestScore = -1;
  for (int i = 0; i < buckets.length; i++) {
    if (i == dominant || buckets[i][0] == 0) continue;
    final Color color = bucketColor(i);
    final HSLColor hsl = HSLColor.fromColor(color);
    double hueDiff = (hsl.hue - primaryHue).abs();
    if (hueDiff > 180) hueDiff = 360 - hueDiff;
    if (hueDiff < 24) continue;
    final double score = buckets[i][0] * (0.3 + hsl.saturation);
    if (score > bestScore) {
      bestScore = score;
      secondaryIndex = i;
    }
  }
  final Color secondary =
      secondaryIndex >= 0 ? bucketColor(secondaryIndex) : primary;
  return LivePalette(
    primary: primary,
    secondary: secondary,
    background: Color.lerp(primary, Colors.black, 0.7)!,
  );
}

/// A poster colour made safe to paint UI with: saturation lifted
/// into a vivid band, lightness clamped per mode so text paired
/// with it (and it on surfaces) stays readable in both 浅色 and
/// 深色. Grey posters (saturation near 0) keep their neutrality —
/// forcing a hue onto them would invent colour the poster does
/// not have.
Color liveAccent(Color poster, {required bool dark}) {
  final HSLColor hsl = HSLColor.fromColor(poster);
  final double saturation = hsl.saturation < 0.08
      ? hsl.saturation
      : hsl.saturation.clamp(0.45, 0.9).toDouble();
  final double lightness = dark
      ? hsl.lightness.clamp(0.62, 0.78).toDouble()
      : hsl.lightness.clamp(0.34, 0.46).toDouble();
  return HSLColor.fromAHSL(1, hsl.hue, saturation, lightness).toColor();
}

/// Foreground paired with [background] by luminance, so a live
/// accent never carries unreadable text.
Color liveOn(Color background) => background.computeLuminance() > 0.35
    ? const Color(0xFF14161A)
    : Colors.white;

/// The flagship scheme: [base] re-coloured from the live
/// palette. Accents come from the poster (contrast-clamped);
/// surfaces keep the base theme's lightness ladder (readability
/// and the light/dark pairing are untouched) but are tinted
/// toward the poster hue, stronger on the higher containers, so
/// cards/top bar/selected states all breathe the same colour
/// family. onSurface/onSurfaceVariant stay the base theme's —
/// body text contrast never rides on a poster.
ColorScheme liveScheme(ColorScheme base, LivePalette palette) {
  final bool dark = base.brightness == Brightness.dark;
  final Color primary = liveAccent(palette.primary, dark: dark);
  final Color secondary = liveAccent(palette.secondary, dark: dark);
  final Color tertiary = liveAccent(
    HSLColor.fromColor(palette.primary)
        .withHue((HSLColor.fromColor(palette.primary).hue + 40) % 360)
        .toColor(),
    dark: dark,
  );
  Color tint(Color surface, double amount) =>
      Color.lerp(surface, primary, amount)!;
  final Color primaryContainer = dark
      ? Color.lerp(base.surfaceContainerHigh, primary, 0.38)!
      : Color.lerp(base.surfaceContainerHigh, primary, 0.30)!;
  final Color secondaryContainer = dark
      ? Color.lerp(base.surfaceContainerHigh, secondary, 0.32)!
      : Color.lerp(base.surfaceContainerHigh, secondary, 0.26)!;
  return base.copyWith(
    primary: primary,
    onPrimary: liveOn(primary),
    primaryContainer: primaryContainer,
    onPrimaryContainer: liveOn(primaryContainer),
    secondary: secondary,
    onSecondary: liveOn(secondary),
    secondaryContainer: secondaryContainer,
    onSecondaryContainer: liveOn(secondaryContainer),
    tertiary: tertiary,
    onTertiary: liveOn(tertiary),
    surface: tint(base.surface, dark ? 0.10 : 0.05),
    surfaceContainerLowest: tint(base.surfaceContainerLowest, 0.04),
    surfaceContainerLow: tint(base.surfaceContainerLow, dark ? 0.10 : 0.06),
    surfaceContainer: tint(base.surfaceContainer, dark ? 0.13 : 0.08),
    surfaceContainerHigh: tint(base.surfaceContainerHigh, dark ? 0.16 : 0.10),
    surfaceContainerHighest:
        tint(base.surfaceContainerHighest, dark ? 0.20 : 0.13),
    outline: tint(base.outline, 0.25),
    outlineVariant: tint(base.outlineVariant, 0.18),
    inversePrimary: liveAccent(palette.primary, dark: !dark),
  );
}

// ----------------------------------------------------------------
// Flagship combination on/off
// ----------------------------------------------------------------

Map<String, Object?> _captureSnapshot() {
  final UiConfig cfg = uiConfig.value;
  return <String, Object?>{
    'mergedId': mergedThemeId.value,
    'homeThemeId': homeThemeId.value,
    'globalThemeId': globalThemeId.value,
    'uiStyle': uiStyle.value.id,
    'bottomNavDefId': bottomNavStyleController.effectiveDef.value.id,
    'liquidGlass': cfg.glassEnabled,
    'glassBlur': cfg.glassBlur.round(),
    'glassDistortion': cfg.glassDistortion.round(),
    'glassTranslucency': (cfg.glassTranslucency * 100).round(),
    'glassDispersion': cfg.glassDispersion,
    'glassGlobal': cfg.globalGlassEnabled,
    'glassGlobalBlur': cfg.globalBlur.round(),
    'glassGlobalTranslucency': (cfg.globalTranslucency * 100).round(),
  };
}

MergedThemeRecord? _liveRecord() {
  for (final MergedThemeRecord record in mergedUserThemes.value) {
    if (record.params.name == liveThemeName &&
        record.params.description.startsWith(liveThemeMarker)) {
      return record;
    }
  }
  return null;
}

/// Turns the flagship combination on. Captures the pre-flagship
/// snapshot first (only when transitioning off -> on, so
/// re-enabling after a random roll never overwrites the state
/// the user originally came from), materializes + applies the
/// dedicated record (immersive structure, dual flagship palette,
/// 液态玻璃 declaration), picks the liquid bar manually (manual
/// win persists, same as the random roll) and turns both glass
/// systems on at readable parameters. Throws on host failure
/// with the snapshot already persisted, so 关闭 still restores.
Future<String> enableLiveTheme() async {
  if (!_loaded) await loadLiveTheme();
  if (!liveThemeEnabled.value) {
    _snapshot = _captureSnapshot();
    liveThemeEnabled.value = true;
    await _persist();
  }
  await loadMergedUserThemes();
  await loadUserThemes();

  const MergedPalette light = MergedPalette(
    accent: '#5E35B1',
    background: '#F4F1FA',
    gradient: '#D9CFF2',
    surface: '#FFFFFF',
  );
  const MergedPalette dark = MergedPalette(
    accent: '#B39DDB',
    background: '#0B0B10',
    gradient: '#241B3A',
    surface: '#17141F',
  );
  final MergedThemeParams params = MergedThemeParams(
    name: liveThemeName,
    description: liveThemeMarker,
    structureId: 'immersive_palette',
    palette: light,
    layout: 'posters',
    hero: true,
    heroHeight: 320,
    gridColumns: 3,
    cardRadius: 18,
    floatingNavigation: true,
    glassNavigation: true,
    // Declared bar opacity wins over the translucency slider
    // while liquid glass is on (standing rule, untouched).
    navigationOpacity: 0.32,
    navigationStyle: 'liquid',
    dualJson: dualPalettesToJson(light, dark),
    fineJson: fineTuneToJson(const ThemeFineTune(
      cardShadow: 10,
      fontScale: 1.02,
      spacingScale: 1.05,
      chipShape: 'pill',
    )),
  );
  // Materialize the immersive structure: the built-in 沉浸光影
  // source as the RFW body (valid library, parsed on load) with
  // a flagship meta header declaring nativeImmersive, so the
  // native renderer （大图轮播 + 分区） draws the home.
  final String baseSource = await loadThemeText('immersive_palette');
  final Map<String, Object?> meta = themeMetaMap(params)
    ..['nativeImmersive'] = true
    ..['designStyle'] = 'immersive-home'
    ..['liquidGlass'] = true;
  final int nl = baseSource.indexOf('\n');
  final String body = nl >= 0 ? baseSource.substring(nl + 1) : baseSource;
  // The asset may carry comment lines before its library; keep
  // everything from the first non-comment line so the header is
  // the first line the meta parser reads.
  final List<String> lines = body.split('\n');
  int start = 0;
  while (start < lines.length &&
      (lines[start].trim().isEmpty || lines[start].trim().startsWith('//'))) {
    start++;
  }
  final String source =
      '// leecat-theme: ${jsonEncode(meta)}\n${lines.sublist(start).join('\n')}';
  final HomeThemeEntry? imported = await importUserThemeText(source);
  if (imported == null) {
    throw StateError('光影活主题结构导入失败');
  }
  final MergedThemeRecord? existing = _liveRecord();
  final String? oldSourceId = existing?.structureSourceId;
  final String savedId = await saveMergedTheme(
    id: existing?.id,
    params: params,
    structureSourceId: imported.id,
  );
  MergedThemeEntry? entry;
  for (final MergedThemeEntry e
      in mergedRecordEntries(mergedUserThemes.value)) {
    if (e.id == savedId) entry = e;
  }
  if (entry == null || !await applyMergedTheme(entry)) {
    throw StateError('光影活主题应用失败');
  }
  if (oldSourceId != null &&
      oldSourceId.isNotEmpty &&
      oldSourceId != imported.id) {
    final bool shared = mergedUserThemes.value.any(
        (MergedThemeRecord r) =>
            r.id != savedId &&
            (r.structureSourceId == oldSourceId ||
                r.params.codeDraftSourceId == oldSourceId));
    if (!shared && homeThemeId.value != oldSourceId) {
      try {
        await deleteUserTheme(oldSourceId);
      } catch (_) {
        // A leftover file is harmless.
      }
    }
  }

  await _channel.invokeMethod<void>('setGlassSettings', <String, Object?>{
    'liquidGlass': true,
    'glassBlur': 14,
    'glassDistortion': 18,
    'glassTranslucency': 45,
    'glassDispersion': true,
    'glassGlobal': true,
    'glassGlobalBlur': 12,
    'glassGlobalTranslucency': 40,
  });
  await loadUiConfig();

  final BottomNavPresetDef? liquid =
      bottomNavStyleController.defById('liquid');
  if (liquid != null) {
    bottomNavStyleController.applyTheme('liquid', 'live|liquid');
    await bottomNavStyleController.pickManualDef(liquid);
  }
  return '光影活主题已开启：沉浸轮播主页 · 液态玻璃底栏 · 海报活取色';
}

/// Turns the flagship off. With [restore] (the card switch) the
/// captured pre-flagship state replays exactly: previous merged
/// theme (or home/global ids when there was none), interface
/// style, bottom-bar pick and both glass systems. Without it
/// (a random roll that did not land on the flagship) only the
/// live engine stops and the snapshot clears — the roll itself
/// overwrites every axis, restoring first would fight it.
Future<String> disableLiveTheme({bool restore = true}) async {
  if (!_loaded) await loadLiveTheme();
  final Map<String, Object?>? snap = _snapshot;
  liveThemeEnabled.value = false;
  _snapshot = null;
  await _persist();
  if (!restore || snap == null) {
    return '光影活主题已关闭';
  }
  await loadMergedUserThemes();
  await loadUserThemes();
  await loadUserGlobalThemes();
  final String mergedId = '${snap['mergedId'] ?? ''}';
  MergedThemeEntry? entry;
  for (final MergedThemeEntry e in <MergedThemeEntry>[
    ...mergedRecordEntries(mergedUserThemes.value),
    ...mergedCatalog(),
    ...mergedUserGlobalEntries(userGlobalThemes.value),
  ]) {
    if (e.id == mergedId) entry = e;
  }
  if (entry != null &&
      mergedId.isNotEmpty &&
      entry.record?.params.name != liveThemeName) {
    await applyMergedTheme(entry);
  } else {
    // No merged selection before: replay the raw home/global
    // ids through a synthetic entry so merged_theme_id clears
    // too. An empty global id means the stock profile — the
    // host apply of '' is the default package.
    final String globalId = '${snap['globalThemeId'] ?? ''}';
    await applyMergedTheme(MergedThemeEntry(
      id: '',
      name: '',
      tag: '',
      description: '',
      colors: const <Color>[],
      dark: false,
      structureId: '${snap['homeThemeId'] ?? ''}',
      globalId: globalId.isEmpty ? null : globalId,
    ));
    if (globalId.isEmpty) {
      // Palette came from a merged record that no longer exists
      // or the stock profile; reload config so surfaces repaint
      // from whatever profile the host still holds.
      await loadGlobalThemeId();
      await loadUiConfig();
    }
  }
  final String styleId = '${snap['uiStyle'] ?? 'current'}';
  for (final UiStyle style in UiStyle.values) {
    if (style.id == styleId) await pickUiStyle(style);
  }
  await _channel.invokeMethod<void>('setGlassSettings', <String, Object?>{
    'liquidGlass': snap['liquidGlass'] == true,
    'glassBlur': (snap['glassBlur'] as num?)?.toInt() ?? 10,
    'glassDistortion': (snap['glassDistortion'] as num?)?.toInt() ?? 30,
    'glassTranslucency': (snap['glassTranslucency'] as num?)?.toInt() ?? 50,
    'glassDispersion': snap['glassDispersion'] == true,
    'glassGlobal': snap['glassGlobal'] == true,
    'glassGlobalBlur': (snap['glassGlobalBlur'] as num?)?.toInt() ?? 10,
    'glassGlobalTranslucency':
        (snap['glassGlobalTranslucency'] as num?)?.toInt() ?? 50,
  });
  await loadUiConfig();
  final BottomNavPresetDef? def =
      bottomNavStyleController.defById('${snap['bottomNavDefId'] ?? ''}');
  if (def != null) {
    await bottomNavStyleController.pickManualDef(def);
  }
  return '光影活主题已关闭，已恢复开启前的样子';
}

/// Depth transition for page switches while the flagship is on:
/// the incoming page scales 0.96 -> 1, rises 24dp and fades in —
/// spatial depth instead of the stock slide. Installed through
/// ThemeData.pageTransitionsTheme in main.dart only while
/// enabled; off = the platform default, zero residue.
class LivePageTransitionsBuilder extends PageTransitionsBuilder {
  const LivePageTransitionsBuilder();

  @override
  Widget buildTransitions<T>(
    PageRoute<T> route,
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) {
    final Animation<double> curved =
        CurvedAnimation(parent: animation, curve: Curves.easeOutCubic);
    return FadeTransition(
      opacity: curved,
      child: SlideTransition(
        position: Tween<Offset>(
          begin: const Offset(0, 0.035),
          end: Offset.zero,
        ).animate(curved),
        child: ScaleTransition(
          scale: Tween<double>(begin: 0.96, end: 1).animate(curved),
          child: child,
        ),
      ),
    );
  }
}

/// The flagship glow: two soft radial orbs (poster primary +
/// secondary) breathing slowly and parallaxing against home
/// scroll. Pure gradient paint inside a RepaintBoundary — no
/// BackdropFilter anywhere near a scrolling list. Colours
/// cross-fade between posters via AnimatedContainer.
class LiveGlow extends StatefulWidget {
  const LiveGlow({super.key, required this.palette, required this.dark});

  final LivePalette palette;
  final bool dark;

  @override
  State<LiveGlow> createState() => _LiveGlowState();
}

class _LiveGlowState extends State<LiveGlow>
    with SingleTickerProviderStateMixin {
  late final AnimationController _breath;

  @override
  void initState() {
    super.initState();
    _breath = AnimationController(
      vsync: this,
      duration: const Duration(seconds: 6),
    )..repeat(reverse: true);
  }

  @override
  void dispose() {
    _breath.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final Color primary =
        liveAccent(widget.palette.primary, dark: widget.dark);
    final Color secondary =
        liveAccent(widget.palette.secondary, dark: widget.dark);
    final double alpha = widget.dark ? 0.34 : 0.20;
    return IgnorePointer(
      child: RepaintBoundary(
        child: AnimatedBuilder(
          animation: Listenable.merge(<Listenable>[_breath, liveScrollOffset]),
          builder: (BuildContext context, Widget? _) {
            final double t = Curves.easeInOut.transform(_breath.value);
            final double parallax =
                math.min(liveScrollOffset.value, 900) / 900;
            return Stack(
              fit: StackFit.expand,
              children: <Widget>[
                Positioned(
                  left: -90 + 36 * t,
                  top: -70 - 130 * parallax,
                  width: 340,
                  height: 340,
                  child: AnimatedContainer(
                    duration: const Duration(milliseconds: 700),
                    curve: Curves.easeOutCubic,
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      gradient: RadialGradient(
                        colors: <Color>[
                          primary.withValues(alpha: alpha),
                          primary.withValues(alpha: 0),
                        ],
                      ),
                    ),
                  ),
                ),
                Positioned(
                  right: -110 - 30 * t,
                  top: 190 - 210 * parallax,
                  width: 380,
                  height: 380,
                  child: AnimatedContainer(
                    duration: const Duration(milliseconds: 700),
                    curve: Curves.easeOutCubic,
                    decoration: BoxDecoration(
                      shape: BoxShape.circle,
                      gradient: RadialGradient(
                        colors: <Color>[
                          secondary.withValues(alpha: alpha * 0.85),
                          secondary.withValues(alpha: 0),
                        ],
                      ),
                    ),
                  ),
                ),
              ],
            );
          },
        ),
      ),
    );
  }
}
