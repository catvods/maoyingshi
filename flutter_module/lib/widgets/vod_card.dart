import 'package:material_ui/material_ui.dart';

import '../ui_glass.dart';
import 'pic_image.dart';

/// B8 B2: shared Vod grid card (see docs/b8-full-migration-plan.md §4.3).
///
/// Mirrors adapter_vod.xml: rounded image with site badge, an optional
/// 2dp progress bar, and a translucent-black info area with centered
/// name/remarks lines in constant light text. All geometry and strings
/// come from the host; this widget only renders.
///
/// The card is parameterised so the batches sharing this layout can
/// differ exactly where native differs:
/// - remarks: null hides the remarks line entirely (Keep: remark GONE);
///   non-null keeps its space, with [remarksVisible] choosing white vs
///   transparent text (History: remark INVISIBLE when equal to the name).
/// - progress: null hides the 2dp bar (Keep); non-null shows it.
/// - playbackText: null hides the badge; non-null shows it.
/// - siteVisible: false hides the site badge (Keep always shows it).
/// The C2 history page keeps its own inline copy (frozen, never
/// refactored before joint acceptance).
class VodCard extends StatelessWidget {
  const VodCard({
    super.key,
    required this.picUrl,
    required this.picReferer,
    required this.picCookie,
    required this.picUserAgent,
    required this.picExtraHeadersJson,
    required this.fallbackPicUrl,
    required this.placeholderText,
    required this.placeholderColor,
    required this.imageHeight,
    required this.vodName,
    required this.remarks,
    required this.remarksVisible,
    required this.siteName,
    required this.siteVisible,
    required this.playbackText,
    required this.progress,
    required this.deleteMode,
    required this.onTap,
    required this.onLongPress,
    this.cornerRadius = 8,
    this.shadowDepth = 0,
    this.textScale = 1.0,
  });

  /// Fixed info-area height: two single lines (14sp name + 2dp gap + 12sp
  /// remarks) with 4dp top/bottom padding = 52 (the C2 history value);
  /// one line (name only) = 30. Fixed so the fixed-extent grid can never
  /// overflow; the native height is content-driven and close.
  static double infoHeight({required bool twoLines}) => twoLines ? 52 : 30;

  /// Full card height for the fixed-extent grid: image + optional 2dp
  /// progress bar + info area. Pages must use this so the extent and the
  /// card can never disagree.
  static double totalHeight({
    required double imageHeight,
    required bool hasProgress,
    required bool twoLines,
    double textScale = 1.0,
  }) =>
      (imageHeight.isFinite && imageHeight > 0 ? imageHeight : 0) +
      (hasProgress ? 2 : 0) +
      infoHeight(twoLines: twoLines) *
          (textScale.isFinite ? textScale.clamp(1.0, 2.0).toDouble() : 1.0);

  final String picUrl;
  final String picReferer;
  final String picCookie;
  final String picUserAgent;
  final String picExtraHeadersJson;
  final String fallbackPicUrl;
  final String placeholderText;
  final int placeholderColor;
  final double imageHeight;
  final String vodName;
  final String? remarks;
  final bool remarksVisible;
  final String siteName;
  final bool siteVisible;
  final String? playbackText;

  /// Progress bar value 0..1, or null to hide the bar entirely.
  final double? progress;
  final bool deleteMode;
  final VoidCallback onTap;
  final VoidCallback onLongPress;

  /// Card corner radius; the stock card is 8, a 自定义结构 theme
  /// may declare its own.
  final double cornerRadius;

  /// Added card shadow depth （组件细调）; 0 = stock flat card.
  final double shadowDepth;

  /// Effective text scale the info area must fit (the home's
  /// 首页字号 fine-tune over the system scale). 1.0 = stock fixed
  /// geometry; callers that scale text pass the same value to
  /// [totalHeight] so the grid extent and the card agree, instead
  /// of the name/remarks column overflowing its fixed strip.
  final double textScale;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final bool twoLines = remarks != null;
    // Stored theme values reach here unclamped (card radius,
    // shadow depth, host image height): a negative/NaN radius is
    // a BorderRadius assertion, a NaN shadow blur a paint error.
    // Degrade to the stock geometry instead of throwing on the
    // home grid.
    final double safeRadius =
        cornerRadius.isFinite ? cornerRadius.clamp(0.0, 200.0).toDouble() : 8;
    final double safeImageHeight =
        imageHeight.isFinite && imageHeight > 0 ? imageHeight : 0;
    final double safeTextScale =
        textScale.isFinite ? textScale.clamp(1.0, 2.0).toDouble() : 1.0;
    final Widget card = ClipRRect(
      borderRadius: BorderRadius.circular(safeRadius),
      child: InkWell(
        onTap: onTap,
        onLongPress: onLongPress,
        borderRadius: BorderRadius.circular(safeRadius),
        child: Stack(
          children: [
            Column(
              children: [
                SizedBox(
                  height: safeImageHeight,
                  child: Stack(
                    fit: StackFit.expand,
                    children: [
                      PicImage(
                        picUrl: picUrl,
                        picReferer: picReferer,
                        picCookie: picCookie,
                        picUserAgent: picUserAgent,
                        picExtraHeadersJson: picExtraHeadersJson,
                        fallbackPicUrl: fallbackPicUrl,
                        placeholderText: placeholderText,
                        placeholderColor: placeholderColor,
                        height: safeImageHeight,
                      ),
                      if (siteVisible)
                        Positioned(
                          top: 0,
                          left: 0,
                          child: ConstrainedBox(
                            constraints: const BoxConstraints(maxWidth: 92),
                            child: GlassSurface(
                              solidColor: scheme.surfaceContainer,
                              // Badge text floats over the poster:
                              // the tint must cover the art behind
                              // it at any translucency, like the
                              // chip/dialog floors in ui_glass.
                              minTintAlpha: 0.75,
                              borderRadius: BorderRadius.only(
                                topLeft: Radius.circular(safeRadius),
                                topRight: Radius.circular(safeRadius),
                                bottomRight: Radius.circular(safeRadius),
                              ),
                              padding: const EdgeInsets.all(4),
                              child: Text(
                                siteName,
                                style: TextStyle(
                                  color: scheme.primary,
                                  fontSize: 12,
                                ),
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                              ),
                            ),
                          ),
                        ),
                      if (!deleteMode && playbackText != null)
                        Positioned(
                          bottom: 0,
                          left: 0,
                          child: ConstrainedBox(
                            constraints: const BoxConstraints(maxWidth: 100),
                            child: GlassSurface(
                              solidColor: scheme.surfaceContainer,
                              minTintAlpha: 0.75,
                              borderRadius: const BorderRadius.only(
                                topRight: Radius.circular(4),
                                bottomRight: Radius.circular(4),
                              ),
                              padding: const EdgeInsets.all(4),
                              child: Text(
                                playbackText!,
                                style: TextStyle(
                                  color: scheme.onSurfaceVariant,
                                  fontSize: 12,
                                ),
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                              ),
                            ),
                          ),
                        ),
                    ],
                  ),
                ),
                if (progress != null)
                  SizedBox(
                    height: 2,
                    child: LinearProgressIndicator(
                      value: progress!.isFinite
                          ? progress!.clamp(0.0, 1.0).toDouble()
                          : 0.0,
                      backgroundColor: scheme.surfaceContainer,
                      color: scheme.primary,
                    ),
                  ),
                SizedBox(
                  height: infoHeight(twoLines: twoLines) * safeTextScale,
                  width: double.infinity,
                  // Glass on: the info strip is a theme glass face
                  // (surfaceContainer tint + rim) with paired
                  // onSurface text, like every other glass control
                  // -- the stock black scrim read as a solid black
                  // block that clashed with the glass card. Glass
                  // off keeps the stock translucent-black strip
                  // with white text exactly.
                  child: ValueListenableBuilder<UiConfig>(
                    valueListenable: uiConfig,
                    builder: (BuildContext context, UiConfig cfg, Widget? _) {
                      final bool glass = cfg.globalGlassActive;
                      return GlassSurface(
                        solidColor: glass
                            ? scheme.surfaceContainer
                            : const Color(0x66000000),
                        // White name/remarks on a black scrim over
                        // the wallpaper: at translucency 100% the
                        // global tint floor alone gives ~3.4:1 over
                        // a white wall; 0.55 holds ~4.8:1, so the
                        // name never disappears into a light
                        // background. The glass face pairs with
                        // onSurface, so the same floor is safe.
                        minTintAlpha: 0.55,
                        padding: const EdgeInsets.fromLTRB(6, 4, 6, 4),
                        child: Column(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: [
                            Text(
                              vodName,
                              style: TextStyle(
                                color: glass ? scheme.onSurface : Colors.white,
                                fontSize: 14,
                              ),
                              textAlign: TextAlign.center,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                            ),
                            if (twoLines) ...[
                              const SizedBox(height: 2),
                              Text(
                                remarks!,
                                style: TextStyle(
                                  color: !remarksVisible
                                      ? Colors.transparent
                                      : glass
                                          ? scheme.onSurfaceVariant
                                          : Colors.white,
                                  fontSize: 12,
                                ),
                                textAlign: TextAlign.center,
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                              ),
                            ],
                          ],
                        ),
                      );
                    },
                  ),
                ),
              ],
            ),
            if (deleteMode)
              const Positioned.fill(
                child: ColoredBox(
                  color: Colors.black54,
                  child: Icon(
                    Icons.delete,
                    color: Colors.white,
                    size: 48,
                  ),
                ),
              ),
          ],
        ),
      ),
    );
    final double safeShadow =
        shadowDepth.isFinite ? shadowDepth.clamp(0.0, 32.0).toDouble() : 0;
    if (safeShadow <= 0) return card;
    return DecoratedBox(
      decoration: BoxDecoration(
        borderRadius: BorderRadius.circular(safeRadius),
        boxShadow: <BoxShadow>[
          BoxShadow(
            color: Colors.black.withAlpha(90),
            offset: Offset(0, safeShadow / 3),
            blurRadius: safeShadow,
          ),
        ],
      ),
      child: card,
    );
  }
}
