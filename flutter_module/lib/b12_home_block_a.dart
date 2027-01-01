import 'dart:async';

import 'package:material_ui/material_ui.dart';

import 'home_theme.dart';
import 'live_theme.dart';
import 'merged_theme.dart';
import 'pigeon/b12_home_a_messages.g.dart';
import 'poster_shape.dart';
import 'widgets/pic_image.dart';
import 'widgets/poster_loader.dart';
import 'ui_glass.dart';

/// The live 自定义结构 definition when it renders on the built-in
/// home, else null — the same gate the B11 page applies before
/// handing the definition to its poster wall. These blocks follow
/// its poster shape/ratio so the home reads as one design: the
/// banner becomes a centred shaped poster (below), the continue /
/// AI rows clip and size their thumbs by the shape's true ratio.
/// Deliberate exceptions: 列表 is a wall layout, so these rows
/// keep their stock rounded thumb; and a 圆角矩形 banner stays
/// the wide hero (title/scrim/dots geometry), whatever ratio the
/// wall uses.
CustomHomeDefinition? _customHomeDefinition() {
  // Stored-definition resolution must never throw into a home
  // block's build: any failure renders the stock block.
  try {
    return homeThemeId.value.isEmpty ? activeCustomHomeDefinition() : null;
  } catch (_) {
    return null;
  }
}

/// Effective text scale for caption geometry, floored at stock:
/// the home's 首页字号 fine-tune multiplies the system scale, and
/// the fixed row heights below overflowed (RenderFlex error on
/// home entry) once the combined scale grew past ~1.2.
double _captionTextScale(BuildContext context) {
  final double scale = MediaQuery.textScalerOf(context).scale(1.0);
  return scale.isFinite ? scale.clamp(1.0, 2.0).toDouble() : 1.0;
}

/// True when the banner should render as a centred shaped poster
/// instead of the wide hero.
bool _bannerShaped(CustomHomeDefinition? custom) =>
    custom != null &&
    custom.posterShape != 'rounded' &&
    custom.posterShape != 'list';

/// Thumb height for the 104dp-wide continue/AI rows: the shape's
/// true ratio at that width, or the stock 140 when no custom
/// structure (or 列表） applies.
double _rowImageHeight(CustomHomeDefinition? custom) {
  if (custom == null || custom.posterShape == 'list') return 140;
  return 104 *
      posterShapeHeightRatio(
        shape: custom.posterShape,
        ratio: custom.posterRatio,
      );
}

/// Card radius for custom-structure thumbs; stock rows keep 16.
double _rowCardRadius(CustomHomeDefinition? custom) =>
    custom == null || custom.posterShape == 'list'
        ? 16
        : activeHomeRecordParams()?.cardRadius ?? 16;

/// B8 B12: the mobile home blocks A (banner carousel + continue
/// watching) as widgets inside the /home family (B11 page), not pages.
///
/// The B11 home page mounts these two widgets in place of its B12
/// placeholders and passes a load epoch: the epoch increments every
/// time the B11 shell snapshot loads, so the blocks reload on resume
/// and after a site switch, but NOT on tab switches (the B11 page
/// rebuilds on those without changing the epoch, and the banner must
/// not reset to page 0). Each widget reads the B12 flag itself: off
/// renders the same icon-only placeholder B11 showed, so B11's V2
/// placeholder visuals survive with the flag off.
///
/// Banner data piggybacks on the B11 shell's homeContent result (the
/// host never fetches again — see the contract); continue watching is
/// purely local, so it loads immediately even while the banner is
/// still waiting on the network. All strings and computed values come
/// from the host; Dart hard-codes no locale strings.
///
/// Auto-play mirrors native VodFragment: 4s per page, paused while
/// the user drags and while the app is backgrounded, only when there
/// is more than one page. New data resets to page 0 without animation,
/// like native setCurrentItem(0, false).
class B12BannerWidget extends StatefulWidget {
  const B12BannerWidget({
    super.key,
    required this.epoch,
    required this.siteName,
  });

  /// B11 shell load generation; reload when it changes.
  final int epoch;

  /// Owning site identity (display name + key): the banner cache
  /// is keyed by it, so switching back shows instantly and a fast
  /// switch never shows the previous site's banner.
  final String siteName;

  @override
  State<B12BannerWidget> createState() => _B12BannerWidgetState();
}

class _B12BannerWidgetState extends State<B12BannerWidget>
    with WidgetsBindingObserver {
  final B12HostApi _api = B12HostApi();
  final PageController _controller = PageController();

  List<B12BannerItem>? _items;
  int _page = 0;

  /// Per-site banner cache (host cache is the other layer): a
  /// switch back renders the known banner on the first frame
  /// instead of a placeholder that vanishes seconds later.
  static final Map<String, List<B12BannerItem>> _cacheBySite =
      <String, List<B12BannerItem>>{};

  /// Load generation: a stale banner result (previous site) is
  /// discarded instead of overwriting the current site's banner.
  int _loadSerial = 0;
  Timer? _autoPlayTimer;
  bool _userDragging = false;
  bool _appResumed = true;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _items = _cacheBySite[widget.siteName];
    _loadBanner();
  }

  @override
  void didUpdateWidget(B12BannerWidget oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.epoch != oldWidget.epoch ||
        widget.siteName != oldWidget.siteName) {
      // 切站：只显本站缓存（切回秒显），无缓存才占位，不串站。
      _items = _cacheBySite[widget.siteName];
      _page = 0;
      _loadBanner();
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.paused) {
      _appResumed = false;
      _stopAutoPlay();
    } else if (state == AppLifecycleState.resumed) {
      _appResumed = true;
      _restartAutoPlay();
    }
  }

  @override
  void dispose() {
    _stopAutoPlay();
    WidgetsBinding.instance.removeObserver(this);
    _controller.dispose();
    super.dispose();
  }

  Future<void> _loadBanner() async {
    final int serial = ++_loadSerial;
    final String siteName = widget.siteName;
    // 预算内没等到先回空：后台 shell 写缓存后重试一次秒显，
    // 占位不几秒就消失；已知空（缓存空表）不重试。
    for (int attempt = 0; attempt < 2; attempt++) {
      try {
        final B12BannerScreen screen = await _api.getBanner();
        if (!mounted || serial != _loadSerial) return;
        if (screen.items.isEmpty &&
            attempt == 0 &&
            !_cacheBySite.containsKey(siteName)) {
          await Future<void>.delayed(const Duration(seconds: 2));
          if (!mounted || serial != _loadSerial) return;
          continue;
        }
        _cacheBySite[siteName] = screen.items;
        setState(() {
          _items = screen.items;
          _page = 0;
        });
        if (screen.items.isNotEmpty) {
          final B12BannerItem first = screen.items.first;
          sampleLivePaletteFromUrl(
            first.picUrl,
            headers: posterHeaders(
              referer: first.picReferer,
              cookie: first.picCookie,
              userAgent: first.picUserAgent,
              extraHeadersJson: first.picExtraHeadersJson,
            ),
          );
          _prefetchNextBanner(screen.items, 0);
        }
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (mounted && _controller.hasClients) _controller.jumpToPage(0);
        });
        _restartAutoPlay();
        return;
      } catch (_) {
        if (!mounted || serial != _loadSerial) return;
        if (attempt == 1) {
          _stopAutoPlay();
          return;
        }
        await Future<void>.delayed(const Duration(milliseconds: 300));
        if (!mounted || serial != _loadSerial) return;
      }
    }
  }

  void _restartAutoPlay() {
    _stopAutoPlay();
    final List<B12BannerItem>? items = _items;
    if (items == null || items.length <= 1) return;
    if (_userDragging || !_appResumed) return;
    _autoPlayTimer = Timer.periodic(const Duration(seconds: 4), (_) {
      if (!mounted || !_controller.hasClients) return;
      final int count = _items?.length ?? 0;
      if (count <= 1) return;
      final int next = (_page + 1) % count;
      _controller.animateToPage(
        next,
        duration: const Duration(milliseconds: 300),
        curve: Curves.easeInOut,
      );
    });
  }

  void _stopAutoPlay() {
    _autoPlayTimer?.cancel();
    _autoPlayTimer = null;
  }

  /// Warms the next banner poster at low priority so the
  /// auto-play flip lands on a cached image without ever taking
  /// a download slot from the posters on screen.
  void _prefetchNextBanner(List<B12BannerItem> items, int page) {
    if (items.length < 2) return;
    final B12BannerItem next = items[(page + 1) % items.length];
    PosterLoader.instance.prefetch(
      next.picUrl,
      headers: posterHeaders(
        referer: next.picReferer,
        cookie: next.picCookie,
        userAgent: next.picUserAgent,
        extraHeadersJson: next.picExtraHeadersJson,
      ),
    );
  }

  void _setPage(int page) {
    if (mounted) setState(() => _page = page);
    // 光影活主题： feed the live colour engine from the banner
    // poster (no-op while the flagship is off).
    final List<B12BannerItem>? items = _items;
    if (items != null && page >= 0 && page < items.length) {
      final B12BannerItem item = items[page];
      sampleLivePaletteFromUrl(
        item.picUrl,
        headers: posterHeaders(
          referer: item.picReferer,
          cookie: item.picCookie,
          userAgent: item.picUserAgent,
          extraHeadersJson: item.picExtraHeadersJson,
        ),
      );
      _prefetchNextBanner(items, page);
    }
  }

  @override
  Widget build(BuildContext context) {
    // A home block must never take the home down with it: a
    // construction failure (custom-structure geometry, stored
    // values) hides this block, the rest of the home renders.
    try {
      return _buildContent(context);
    } catch (_) {
      return const SizedBox.shrink();
    }
  }

  Widget _buildContent(BuildContext context) {
    final List<B12BannerItem>? items = _items;
    if (items == null) {
      // Still loading: same placeholder, no spinner (native hides the
      // banner until data arrives).
      return const _B12BlockPlaceholder(
        icon: Icons.slideshow_outlined,
        height: 188,
      );
    }
    if (items.isEmpty) {
      // No recommendations: hidden, like native View.GONE.
      return const SizedBox.shrink();
    }
    final CustomHomeDefinition? custom = _customHomeDefinition();
    if (_bannerShaped(custom)) {
      return _buildShapedBanner(items, custom!);
    }
    return SizedBox(
      height: 188,
      child: NotificationListener<ScrollNotification>(
        onNotification: (ScrollNotification notification) {
          if (notification is ScrollStartNotification) {
            _userDragging = true;
            _stopAutoPlay();
          } else if (notification is ScrollEndNotification) {
            _userDragging = false;
            _restartAutoPlay();
          }
          return false;
        },
        child: PageView.builder(
          controller: _controller,
          itemCount: items.length,
          onPageChanged: (int page) {
            // setState: the dots row must follow the page (auto-play
            // and drag both land here).
            _setPage(page);
          },
          itemBuilder: (BuildContext context, int index) {
            final B12BannerItem item = items[index];
            return GestureDetector(
              behavior: HitTestBehavior.opaque,
              onTap: () => _api.openBannerItem(index),
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 16,
                  vertical: 4,
                ),
                child: Stack(
                  children: [
                    SizedBox(
                      width: double.infinity,
                      height: 180,
                      child: ClipRRect(
                        borderRadius: BorderRadius.circular(16),
                        child: PicImage(
                          picUrl: item.picUrl,
                          picReferer: item.picReferer,
                          picCookie: item.picCookie,
                          picUserAgent: item.picUserAgent,
                          picExtraHeadersJson: item.picExtraHeadersJson,
                          fallbackPicUrl: item.fallbackPicUrl,
                          placeholderText: item.placeholderText,
                          placeholderColor: item.placeholderColor,
                          height: 180,
                        ),
                      ),
                    ),
                    // Bottom scrim: the white title must stay readable
                    // over light posters and the loading placeholder.
                    const Positioned(
                      left: 0,
                      right: 0,
                      bottom: 0,
                      height: 72,
                      child: IgnorePointer(
                        child: DecoratedBox(
                          decoration: BoxDecoration(
                            borderRadius: BorderRadius.only(
                              bottomLeft: Radius.circular(16),
                              bottomRight: Radius.circular(16),
                            ),
                            gradient: LinearGradient(
                              begin: Alignment.bottomCenter,
                              end: Alignment.topCenter,
                              colors: [
                                Color(0x99000000),
                                Color(0x00000000),
                              ],
                            ),
                          ),
                        ),
                      ),
                    ),
                    if (items.length > 1)
                      Positioned(
                        top: 12,
                        right: 12,
                        child: Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            for (int i = 0; i < items.length; i++)
                              Container(
                                width: i == _page ? 18 : 6,
                                height: 6,
                                margin: EdgeInsets.only(
                                  right: i < items.length - 1 ? 6 : 0,
                                ),
                                decoration: BoxDecoration(
                                  color: i == _page
                                      ? Colors.white
                                      : Colors.white.withAlpha(102),
                                  borderRadius: BorderRadius.circular(3),
                                ),
                              ),
                          ],
                        ),
                      ),
                    Positioned(
                      left: 12,
                      right: 12,
                      bottom: 28,
                      child: Text(
                        item.name,
                        style: const TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.bold,
                          color: Colors.white,
                          shadows: [
                            Shadow(
                              color: Color(0x80000000),
                              offset: Offset(0, 1),
                              blurRadius: 3,
                            ),
                          ],
                        ),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                    if (item.remarksVisible)
                      Positioned(
                        left: 12,
                        right: 12,
                        bottom: 8,
                        child: Text(
                          item.remarks,
                          style: const TextStyle(
                            fontSize: 12,
                            color: Colors.white,
                            shadows: [
                              Shadow(
                                color: Color(0x80000000),
                                offset: Offset(0, 1),
                                blurRadius: 3,
                              ),
                            ],
                          ),
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                        ),
                      ),
                  ],
                ),
              ),
            );
          },
        ),
      ),
    );
  }
}

/// The banner under a non-rounded 自定义结构 shape: each slide is
/// the poster clipped to the shape at its true ratio, centred in
/// the hero area, with title/remarks below on the wallpaper text
/// colours. Stretching the shape over the wide hero box is
/// exactly the deformation the shape table exists to prevent, and
/// overlaying the title inside a heart/star tip would clip it —
/// so the shaped poster gets its own geometry and the caption
/// moves out from under the scrim. Dots sit on the wallpaper, so
/// they take the wallpaper foreground, not constant white.
extension _ShapedBanner on _B12BannerWidgetState {
  Widget _buildShapedBanner(
    List<B12BannerItem> items,
    CustomHomeDefinition custom,
  ) {
    final double ratio = posterShapeHeightRatio(
      shape: custom.posterShape,
      ratio: custom.posterRatio,
    );
    // The caption under the poster scales with the text scale;
    // the poster gives the height back so the fixed 236 box
    // never overflows (stock 180 at scale 1.0).
    final double posterHeight =
        (180 - 40 * (_captionTextScale(context) - 1))
            .clamp(110.0, 180.0)
            .toDouble();
    return SizedBox(
      height: 236,
      child: NotificationListener<ScrollNotification>(
        onNotification: (ScrollNotification notification) {
          if (notification is ScrollStartNotification) {
            _userDragging = true;
            _stopAutoPlay();
          } else if (notification is ScrollEndNotification) {
            _userDragging = false;
            _restartAutoPlay();
          }
          return false;
        },
        child: Stack(
          children: [
            PageView.builder(
              controller: _controller,
              itemCount: items.length,
              onPageChanged: (int page) {
                _setPage(page);
              },
              itemBuilder: (BuildContext context, int index) {
                final B12BannerItem item = items[index];
                return GestureDetector(
                  behavior: HitTestBehavior.opaque,
                  onTap: () => _api.openBannerItem(index),
                  child: Column(
                    children: [
                      SizedBox(
                        height: posterHeight + 8,
                        child: Center(
                          child: SizedBox(
                            width: posterHeight / ratio,
                            height: posterHeight,
                            child: PosterShapeClip(
                              shape: custom.posterShape,
                              radius:
                                  activeHomeRecordParams()?.cardRadius ??
                                      16,
                              shadowDepth: 8,
                              child: PicImage(
                                picUrl: item.picUrl,
                                picReferer: item.picReferer,
                                picCookie: item.picCookie,
                                picUserAgent: item.picUserAgent,
                                picExtraHeadersJson:
                                    item.picExtraHeadersJson,
                                fallbackPicUrl: item.fallbackPicUrl,
                                placeholderText: item.placeholderText,
                                placeholderColor: item.placeholderColor,
                                height: posterHeight,
                              ),
                            ),
                          ),
                        ),
                      ),
                      Padding(
                        padding:
                            const EdgeInsets.symmetric(horizontal: 24),
                        child: Text(
                          item.name,
                          style: TextStyle(
                            fontSize: 16,
                            fontWeight: FontWeight.bold,
                            color: uiConfig.value.onWallpaper,
                          ),
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          textAlign: TextAlign.center,
                        ),
                      ),
                      if (item.remarksVisible)
                        Padding(
                          padding:
                              const EdgeInsets.symmetric(horizontal: 24),
                          child: Text(
                            item.remarks,
                            style: TextStyle(
                              fontSize: 12,
                              color: uiConfig.value.onWallpaperVariant,
                            ),
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            textAlign: TextAlign.center,
                          ),
                        ),
                    ],
                  ),
                );
              },
            ),
            if (items.length > 1)
              Positioned(
                top: 12,
                right: 20,
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    for (int i = 0; i < items.length; i++)
                      Container(
                        width: i == _page ? 18 : 6,
                        height: 6,
                        margin: EdgeInsets.only(
                          right: i < items.length - 1 ? 6 : 0,
                        ),
                        decoration: BoxDecoration(
                          color: i == _page
                              ? uiConfig.value.onWallpaper
                              : uiConfig.value.onWallpaper.withAlpha(102),
                          borderRadius: BorderRadius.circular(3),
                        ),
                      ),
                  ],
                ),
              ),
          ],
        ),
      ),
    );
  }
}

/// B8 B12: the continue-watching row (native VodFragment.refreshContinue
/// + ContinueAdapter). Horizontal list, newest unfinished first, at
/// most 10 items; hidden when empty. Taps resume via the host.
class B12ContinueWidget extends StatefulWidget {
  const B12ContinueWidget({super.key, required this.epoch});

  /// B11 shell load generation; reload when it changes.
  final int epoch;

  @override
  State<B12ContinueWidget> createState() => _B12ContinueWidgetState();
}

class _B12ContinueWidgetState extends State<B12ContinueWidget> {
  final B12HostApi _api = B12HostApi();

  B12ContinueScreen? _screen;

  @override
  void initState() {
    super.initState();
    _loadContinue();
  }

  @override
  void didUpdateWidget(B12ContinueWidget oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.epoch != oldWidget.epoch) _loadContinue();
  }

  Future<void> _loadContinue() async {
    try {
      final B12ContinueScreen screen = await _api.getContinueWatching();
      if (!mounted) return;
      setState(() => _screen = screen);
    } catch (_) {
      // Keep the previous row (or the placeholder); never an error view.
    }
  }

  @override
  Widget build(BuildContext context) {
    // A home block must never take the home down with it: a
    // construction failure (custom-structure geometry, stored
    // values) hides this block, the rest of the home renders.
    try {
      return _buildContent(context);
    } catch (_) {
      return const SizedBox.shrink();
    }
  }

  Widget _buildContent(BuildContext context) {
    final B12ContinueScreen? screen = _screen;
    if (screen == null) {
      return const _B12BlockPlaceholder(
        icon: Icons.history_toggle_off_outlined,
        height: 96,
      );
    }
    if (screen.items.isEmpty) {
      // Nothing unfinished: hidden, like native View.GONE.
      return const SizedBox.shrink();
    }
    // 自定义结构： thumbs clip/size by the chosen shape; a shaped
    // (non-rounded) thumb moves its progress bar below the shape
    // instead of clipping it into the shape's narrow bottom.
    final CustomHomeDefinition? custom = _customHomeDefinition();
    final double imageHeight = _rowImageHeight(custom);
    final bool shaped = custom != null &&
        custom.posterShape != 'rounded' &&
        custom.posterShape != 'list';
    return Padding(
      padding: const EdgeInsets.only(top: 8, bottom: 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Padding(
            padding: const EdgeInsets.only(left: 16),
            child: Text(
              screen.title,
              style: TextStyle(
                fontSize: 16,
                fontWeight: FontWeight.bold,
                color: uiConfig.value.onWallpaper,
              ),
            ),
          ),
          const SizedBox(height: 8),
          SizedBox(
            // Caption lines scale with the text scale; the stock
            // constants are the scale-1.0 case of this formula.
            height: imageHeight +
                (shaped ? 14 : 4) +
                30 * _captionTextScale(context) +
                10,
            child: ListView.builder(
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsets.symmetric(horizontal: 16),
              itemCount: screen.items.length,
              itemBuilder: (BuildContext context, int index) {
                final B12ContinueItem item = screen.items[index];
                return Container(
                  width: 104,
                  margin: const EdgeInsets.all(4),
                  child: GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    onTap: () => _api.openContinueItem(item.cid, item.key),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        SizedBox(
                          width: 104,
                          height: imageHeight,
                          child: PosterShapeClip(
                            shape: custom?.posterShape ?? 'rounded',
                            radius: _rowCardRadius(custom),
                            shadowDepth: shaped
                                ? themeFineTune.value.cardShadow
                                : 0,
                            child: Stack(
                              children: [
                                SizedBox(
                                  width: double.infinity,
                                  height: imageHeight,
                                  child: item.hasRealPic
                                      ? PicImage(
                                          picUrl: item.picUrl,
                                          picReferer: item.picReferer,
                                          picCookie: item.picCookie,
                                          picUserAgent:
                                              item.picUserAgent,
                                          picExtraHeadersJson:
                                              item.picExtraHeadersJson,
                                          fallbackPicUrl:
                                              item.fallbackPicUrl,
                                          placeholderText:
                                              item.placeholderText,
                                          placeholderColor:
                                              item.placeholderColor,
                                          height: imageHeight,
                                        )
                                      : Container(
                                          // Native continue_placeholder.xml:
                                          // soft diagonal gradient
                                          // (surfaceContainerHigh ->
                                          // surfaceContainer), no text.
                                          decoration: BoxDecoration(
                                            gradient: LinearGradient(
                                              begin: Alignment.topLeft,
                                              end: Alignment.bottomRight,
                                              colors: [
                                                Theme.of(context)
                                                    .colorScheme
                                                    .surfaceContainerHigh,
                                                Theme.of(context)
                                                    .colorScheme
                                                    .surfaceContainer,
                                              ],
                                            ),
                                          ),
                                        ),
                                ),
                                if (!shaped)
                                  Positioned(
                                    left: 0,
                                    right: 0,
                                    bottom: 0,
                                    child: SizedBox(
                                      height: 4,
                                      child: LinearProgressIndicator(
                                        value: item.progressPercent / 100,
                                        backgroundColor:
                                            Colors.white.withAlpha(64),
                                        valueColor:
                                            AlwaysStoppedAnimation<Color>(
                                          Theme.of(context)
                                              .colorScheme
                                              .primary,
                                        ),
                                      ),
                                    ),
                                  ),
                              ],
                            ),
                          ),
                        ),
                        if (shaped) ...[
                          const SizedBox(height: 6),
                          ClipRRect(
                            borderRadius: BorderRadius.circular(2),
                            child: SizedBox(
                              height: 4,
                              child: LinearProgressIndicator(
                                value: item.progressPercent / 100,
                                backgroundColor:
                                    uiConfig.value.onWallpaper.withAlpha(64),
                                valueColor: AlwaysStoppedAnimation<Color>(
                                  Theme.of(context).colorScheme.primary,
                                ),
                              ),
                            ),
                          ),
                        ],
                        const SizedBox(height: 4),
                        // Poster captions centre everywhere (native
                        // adapter_vod precedent), matching VodCard.
                        SizedBox(
                          width: double.infinity,
                          child: Text(
                            item.displayName,
                            style: TextStyle(
                              fontSize: 12,
                              color: uiConfig.value.onWallpaper,
                            ),
                            textAlign: TextAlign.center,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                          ),
                        ),
                        if (item.remarksVisible)
                          SizedBox(
                            width: double.infinity,
                            child: Text(
                              item.remarks,
                              style: TextStyle(
                                fontSize: 12,
                                color: uiConfig.value.onWallpaperVariant,
                              ),
                              textAlign: TextAlign.center,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                            ),
                          ),
                      ],
                    ),
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}

/// B12 AI "为你推荐" row (upstream 9435fc86 #20, fork Flutter port):
/// same epoch contract as the continue row — reload on resume / site
/// switch — but the data comes from PersonalRecommendationService via
/// the host (cache-first, then resolve/refresh), not from the B11
/// shell snapshot. Loading shows the B12 placeholder; an empty screen
/// hides the row, like native setAiRecommendView with no items.
class B12AiRecommendWidget extends StatefulWidget {
  const B12AiRecommendWidget({super.key, required this.epoch});

  /// B11 shell load generation; reload when it changes.
  final int epoch;

  @override
  State<B12AiRecommendWidget> createState() => _B12AiRecommendWidgetState();
}

class _B12AiRecommendWidgetState extends State<B12AiRecommendWidget> {
  final B12HostApi _api = B12HostApi();

  B12AiRecommendScreen? _screen;

  @override
  void initState() {
    super.initState();
    _loadRecommend();
  }

  @override
  void didUpdateWidget(B12AiRecommendWidget oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.epoch != oldWidget.epoch) _loadRecommend();
  }

  Future<void> _loadRecommend() async {
    try {
      final B12AiRecommendScreen screen = await _api.getAiRecommend();
      if (!mounted) return;
      setState(() => _screen = screen);
    } catch (_) {
      // Keep the previous row (or the placeholder); never an error view.
    }
  }

  @override
  Widget build(BuildContext context) {
    // A home block must never take the home down with it: a
    // construction failure (custom-structure geometry, stored
    // values) hides this block, the rest of the home renders.
    try {
      return _buildContent(context);
    } catch (_) {
      return const SizedBox.shrink();
    }
  }

  Widget _buildContent(BuildContext context) {
    final B12AiRecommendScreen? screen = _screen;
    if (screen == null) {
      return const _B12BlockPlaceholder(
        icon: Icons.auto_awesome_outlined,
        height: 184,
      );
    }
    if (screen.items.isEmpty) {
      // Switch off, AI unconfigured, or no data: hidden, like native
      // View.GONE.
      return const SizedBox.shrink();
    }
    final CustomHomeDefinition? custom = _customHomeDefinition();
    final double imageHeight = _rowImageHeight(custom);
    return Padding(
      padding: const EdgeInsets.only(top: 8, bottom: 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Padding(
            padding: const EdgeInsets.only(left: 16),
            child: Text(
              screen.title,
              style: TextStyle(
                fontSize: 16,
                fontWeight: FontWeight.bold,
                color: uiConfig.value.onWallpaper,
              ),
            ),
          ),
          const SizedBox(height: 8),
          SizedBox(
            height: imageHeight + 19 + 45 * _captionTextScale(context),
            child: ListView.builder(
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsets.symmetric(horizontal: 16),
              itemCount: screen.items.length,
              itemBuilder: (BuildContext context, int index) {
                final B12AiRecommendItem item = screen.items[index];
                return Container(
                  width: 104,
                  margin: const EdgeInsets.all(4),
                  child: GestureDetector(
                    behavior: HitTestBehavior.opaque,
                    onTap: () => _api.openAiRecommendItem(item.index),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        SizedBox(
                          width: 104,
                          height: imageHeight,
                          child: PosterShapeClip(
                            shape: custom?.posterShape ?? 'rounded',
                            radius: _rowCardRadius(custom),
                            shadowDepth: custom != null &&
                                    custom.posterShape != 'rounded' &&
                                    custom.posterShape != 'list'
                                ? themeFineTune.value.cardShadow
                                : 0,
                            child: PicImage(
                              picUrl: item.picUrl,
                              picReferer: item.picReferer,
                              picCookie: item.picCookie,
                              picUserAgent: item.picUserAgent,
                              picExtraHeadersJson: item.picExtraHeadersJson,
                              fallbackPicUrl: item.fallbackPicUrl,
                              placeholderText: item.placeholderText,
                              placeholderColor: item.placeholderColor,
                              height: imageHeight,
                            ),
                          ),
                        ),
                        const SizedBox(height: 4),
                        SizedBox(
                          width: double.infinity,
                          child: Text(
                            item.title,
                            style: TextStyle(
                              fontSize: 12,
                              color: uiConfig.value.onWallpaper,
                            ),
                            textAlign: TextAlign.center,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                          ),
                        ),
                        if (item.reasonVisible)
                          SizedBox(
                            width: double.infinity,
                            child: Text(
                              item.reason,
                              style: TextStyle(
                                fontSize: 12,
                                color: uiConfig.value.onWallpaperVariant,
                              ),
                              textAlign: TextAlign.center,
                              maxLines: 2,
                              overflow: TextOverflow.ellipsis,
                            ),
                          ),
                      ],
                    ),
                  ),
                );
              },
            ),
          ),
        ],
      ),
    );
  }
}

/// The B11 icon-only block placeholder, copied here so the B12 widgets
/// render exactly what B11 showed while the flag is off or data is
/// still loading (B11's own copy stays for the B13 block).
class _B12BlockPlaceholder extends StatelessWidget {
  const _B12BlockPlaceholder({required this.icon, required this.height});

  final IconData icon;
  final double height;

  @override
  Widget build(BuildContext context) {
    // A home block must never take the home down with it: a
    // construction failure (custom-structure geometry, stored
    // values) hides this block, the rest of the home renders.
    try {
      return _buildContent(context);
    } catch (_) {
      return const SizedBox.shrink();
    }
  }

  Widget _buildContent(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
      child: GlassSurface(
        solidColor: Theme.of(context).colorScheme.surfaceContainerLow,
        borderRadius: BorderRadius.circular(12),
        child: SizedBox(
          height: height,
          child: Center(
            child: Icon(
              icon,
              size: 28,
              color: Theme.of(context).colorScheme.onSurfaceVariant,
            ),
          ),
        ),
      ),
    );
  }
}
