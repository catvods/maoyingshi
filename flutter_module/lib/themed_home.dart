import 'dart:async';
import 'dart:math' as math;
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:material_ui/material_ui.dart';
import 'package:rfw/formats.dart';
import 'package:rfw/rfw.dart';

import 'home_theme.dart';
import 'live_theme.dart';
import 'peek_home_library.dart';
import 'theme_design.dart';
import 'widgets/poster_loader.dart';
import 'ui_glass.dart' show GuardedScope;
import 'title_font_loader.dart';
import 'ui_glass.dart' show uiConfig;
import 'pigeon/b11_home_messages.g.dart';
import 'pigeon/b12_home_a_messages.g.dart';
import 'pigeon/b8_category_messages.g.dart';

/// The RFW themed home: renders one of the ported PeekPro home
/// themes (assets/peek_home/theme_<id>.rfwtxt) in place of the
/// built-in B11 home body, driven by the same host data.
///
/// Data bridge: the B11 shell snapshot supplies the classes (tabs)
/// and the site name, B12 supplies the recommend carousel, and
/// getTabVideos supplies the current tab's items — the same calls
/// the built-in home makes. Everything is flattened into the
/// `data.home.*` shape the themes read.
///
/// Event bridge: the themes' events map onto the existing host
/// actions (openItem -> B8 detail chain, selectType -> tab switch,
/// openSearch/openHistory/openSiteDialog/... on B11HostApi). The
/// inline filter panel is fed by getTabFilters (the tab Class's
/// filters with the effective selection) and selectFilter picks go
/// through setTabFilter into the same host override map the native
/// type-filter dialog writes; showFilterPicker/showCategoryPicker
/// still open that native dialog, and the grid reloads when it
/// closes.
class ThemedHomeView extends StatefulWidget {
  const ThemedHomeView({
    super.key,
    required this.screen,
    required this.themeId,
    required this.epoch,
    required this.onReloadRequest,
  });

  final B11HomeScreen screen;

  /// Effective theme id (manual selection or condition-rule
  /// winner, decided by the B11 home); the manual selection
  /// itself is never rewritten by a rule.
  final String themeId;

  /// The B11 home-load epoch; a bump reloads banner + tab data.
  final int epoch;

  /// Asks the owning B11 page to reload its shell snapshot (used
  /// after the site dialog reports a site change).
  final VoidCallback onReloadRequest;

  @override
  State<ThemedHomeView> createState() => _ThemedHomeViewState();
}

class _ThemedHomeViewState extends State<ThemedHomeView> {
  static const LibraryName _coreName = LibraryName(<String>['core', 'widgets']);
  static const LibraryName _peekName = LibraryName(<String>['peek', 'home']);
  static const LibraryName _themeName = LibraryName(<String>['peek', 'theme']);

  static const List<String> _styleCycle = <String>[
    'grid',
    'largeGrid',
    'banner',
    'list',
    'list2',
    'card',
    'textList',
  ];

  final B11HostApi _b11Api = B11HostApi();
  final B12HostApi _b12Api = B12HostApi();
  final B8HostApi _b8Api = B8HostApi();

  final Runtime _runtime = Runtime();
  final DynamicContent _data = DynamicContent();

  bool _themeReady = false;
  bool _themeFailed = false;

  /// True once the bridge data has been pushed at least once.
  /// The template must not render before that: reading unfed
  /// data fields throws inside the RFW subtree, which the guard
  /// used to surface as a 主题加载失败 flash on every switch.
  bool _dataReady = false;
  bool _dataPushedOnce = false;
  List<B11FilterGroup> _filterGroups = <B11FilterGroup>[];
  bool _showFilters = true;
  List<B12BannerItem> _recommend = <B12BannerItem>[];
  List<B11TabVideoItem> _items = <B11TabVideoItem>[];

  /// Per-category section rows for the immersive-home theme
  /// (内地/电影/动漫/综艺… horizontal poster rows under the hero,
  /// like the reference home). Loaded only for themes that ask
  /// for them (_wantsSections); every other theme keeps the
  /// single-tab grid and pays no extra host calls.
  List<_HomeSection> _sections = <_HomeSection>[];
  int _sectionsSerial = 0;
  String _siteKey = '';
  int _tabIndex = 0;
  bool _loading = true;
  bool _loadingMore = false;
  bool _hasMore = false;
  int _nextPage = 1;
  String _displayStyle = 'grid';

  /// The active theme's design-layer parameters, parsed from its
  /// leecat meta header in _loadThemeLibrary (theme_design.dart).
  /// Null for themes without a meta header (the PeekPro themes,
  /// whose sources are self-contained). The rendering consumption
  /// lives in build() (page background, title font) and in the
  /// peek library through PeekHomeHooks.designParams (the design
  /// style's poster treatment).
  ThemeDesignParams? _designParams;

  /// Component parameters of a parametric-editor theme, fed into
  /// the data below from its meta. Built-in and plain imported
  /// themes carry no parametric marker, so the data values stay
  /// at the bridge's long-standing defaults for them.
  bool _paramHero = true;
  double? _paramHeroHeight;
  int? _paramGridColumns;
  String _errorMessage = '';
  int _immersiveIndex = 0;
  final PageController _heroController = PageController();
  Timer? _heroTimer;
  int _loadSerial = 0;
  bool _immersiveCategoryMode = false;

  /// Host getTabVideos runs shell/grid/sections in parallel and
  /// coalesces identical in-flight calls, so tab loads fire
  /// concurrently under the shared 12s page budget. The retry is
  /// only a safety net for a transient channel refusal: queue and
  /// retry briefly instead of landing on the error page.
  Future<B11TabVideos?> _queuedTabVideos(
      String typeId, String typeJson, int page) async {
    for (int attempt = 0; attempt < 4; attempt++) {
      try {
        return await _b11Api.getTabVideos(typeId, typeJson, page);
      } catch (e) {
        if (!e.toString().contains('already in progress')) rethrow;
        await Future<void>.delayed(const Duration(milliseconds: 300));
      }
    }
    throw StateError('加载超时，站源无响应，请重试');
  }

  /// Immersive palette extracted from the current recommend
  /// poster's pixels (see _syncImmersivePalette). Until extraction
  /// lands — and whenever it fails — these hold the fixed dark
  /// palette the bridge originally shipped.
  static const List<int> _fallbackImmersivePalette = <int>[
    0xFF1A237E,
    0xFF4A148C,
    0xFF0B0B10,
  ];
  int _immersivePrimary = _fallbackImmersivePalette[0];
  int _immersiveSecondary = _fallbackImmersivePalette[1];
  int _immersiveBackground = _fallbackImmersivePalette[2];
  final Map<String, List<int>> _paletteCache = <String, List<int>>{};
  final Set<String> _palettePending = <String>{};
  Timer? _paletteTimer;

  @override
  void initState() {
    super.initState();
    _runtime.update(_coreName, createCoreWidgets());
    _runtime.update(_peekName, createPeekHomeWidgets());
    PeekHomeHooks.onGridEndReached = _loadMore;
    PeekHomeHooks.onCarouselPage = (int index) {
      if (index != _immersiveIndex && index < _recommend.length) {
        _immersiveIndex = index;
        _pushData();
        _syncImmersivePalette();
      }
    };
    _heroTimer = Timer.periodic(const Duration(seconds: 4), (_) {
      if (!mounted || !_nativeImmersive || _recommend.length < 2) return;
      final int next = (_immersiveIndex + 1) % _recommend.length;
      if (_heroController.hasClients) {
        _heroController.animateToPage(next,
            duration: const Duration(milliseconds: 450),
            curve: Curves.easeOutCubic);
      }
    });
    unawaited(_loadThemeLibrary());
    // Restore the tab the user left (a /category round trip rebuilds
    // this page from scratch; see home_theme.dart), so the first
    // load is already the right tab.
    _tabIndex = _restoreTabIndex(widget.screen.tabs);
    unawaited(_loadAll());
  }

  /// Restores the remembered home tab (see home_theme.dart), or 0
  /// when the remembered tab is not in this snapshot (site switch).
  int _restoreTabIndex(List<B11HomeTab> tabs) {
    final String remembered = rememberedHomeTabKey;
    if (remembered.isNotEmpty) {
      final int found = tabs.indexWhere(
        (B11HomeTab tab) => homeTabKey(tab.typeId, tab.typeJson) == remembered,
      );
      if (found >= 0) return found;
      forgetHomeTabKey();
    }
    return 0;
  }

  @override
  void didUpdateWidget(ThemedHomeView oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.epoch != widget.epoch ||
        oldWidget.screen.title != widget.screen.title) {
      _tabIndex = _restoreTabIndex(widget.screen.tabs);
      unawaited(_loadAll());
    }
  }

  @override
  void dispose() {
    _heroTimer?.cancel();
    _paletteTimer?.cancel();
    _heroController.dispose();
    if (PeekHomeHooks.onGridEndReached == _loadMore) {
      PeekHomeHooks.onGridEndReached = null;
    }
    PeekHomeHooks.onCarouselPage = null;
    PeekHomeHooks.titleFontFamily = null;
    PeekHomeHooks.designParams = null;
    PeekHomeHooks.recommendSection = null;
    PeekHomeHooks.onRecommendTap = null;
    PeekHomeHooks.nativeFeature = false;
    PeekHomeHooks.gridItems = null;
    PeekHomeHooks.onGridItemTap = null;
    PeekHomeHooks.nativeShowcase = false;
    PeekHomeHooks.displayStyle = 'grid';
    PeekHomeHooks.totalLabel = null;
    PeekHomeHooks.sourceName = null;
    PeekHomeHooks.onFeatureAction = null;
    super.dispose();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    // Feed the bridge data before the template's first frame
    // (MediaQuery is readable here, unlike initState), so the
    // RFW subtree never renders against an empty data map.
    if (!_dataPushedOnce) {
      _dataPushedOnce = true;
      _pushData();
    }
  }

  Future<void> _loadThemeLibrary() async {
    // One retry before declaring failure: a transient host/asset
    // hiccup during a theme switch must not flash 主题加载失败;
    // only a theme that fails twice earns the recovery entry.
    for (int attempt = 0; attempt < 2; attempt++) {
      try {
        final String text = await loadThemeText(widget.themeId);
        _readDesignParams(text);
        // 标题字体是模块资产：主题要衬线/文楷时先注册再首绘，
        // 未安装模块时直接回落系统字体（ensureTitleFontLoaded 返回 false）。
        final String? family = _designParams?.titleFontFamily;
        if (family != null &&
            (isModuleTitleFontFamily(family) ||
                family.startsWith('userfont-'))) {
          await ensureTitleFontLoaded(family);
          // 模块关/删后已注册字体无法注销：hook 改指实际可用 family，
          // 不可用即 null 回落系统字体（见 effectiveTitleFontFamily）。
          PeekHomeHooks.titleFontFamily = effectiveTitleFontFamily(family);
        }
        _runtime.update(_themeName, parseLibraryFile(text));
        // The design params (hence _wantsSections) are only known
        // once the source lands; kick the section load here if
        // _loadAll already ran without them.
        if (_wantsSections && _sections.isEmpty && !_loading) {
          unawaited(_loadSections());
        }
        if (mounted) {
          setState(() {
            _themeReady = true;
            _themeFailed = false;
          });
        }
        return;
      } catch (_) {
        if (attempt == 0) {
          await Future<void>.delayed(const Duration(milliseconds: 400));
          if (!mounted) return;
        }
      }
    }
    if (mounted) setState(() => _themeFailed = true);
  }

  /// Reads the theme's design-layer parameters out of its leecat
  /// meta header. Every meta-carrying theme contributes its
  /// design style, title font and hero switch (the design layer's
  /// own consumption); the data-field injections stay exclusive
  /// to parametric editor themes, whose materialized sources are
  /// generic templates that branch on the data (layout ->
  /// displayStyle, heroHeight and gridColumns verbatim) — the
  /// built-in templates embody their layout in their source.
  void _readDesignParams(String text) {
    final ThemeDesignParams? params = ThemeDesignParams.fromSource(text);
    _designParams = params;
    PeekHomeHooks.designParams = params;
    PeekHomeHooks.titleFontFamily = params?.titleFontFamily;
    // Reset the per-theme data-field injections before reading the
    // new theme: a previous theme's parametric values (an editor
    // theme's gridColumns/heroHeight, a cycled displayStyle, a
    // hero:false) must not leak into the next theme. Every theme
    // starts in its own native layout; the parametric block below
    // re-applies whatever the new theme actually declares.
    _paramHero = true;
    _paramHeroHeight = null;
    _paramGridColumns = null;
    _displayStyle = 'grid';
    if (params == null) return;
    if (params.nativeImmersive || params.designStyle == 'immersive-home') {
      _showFilters = false; // 筛选入口收起，点胶囊展开
    }
    if (params.hero != null) _paramHero = params.hero!;
    if (!params.parametric) return;
    final String? layout = params.layout;
    if (layout != null) {
      _displayStyle = switch (layout) {
        'landscape' => 'banner',
        'compact' => 'list',
        _ => 'grid',
      };
    }
    _paramHeroHeight = params.heroHeight;
    if (params.gridColumns != null) {
      _paramGridColumns = params.gridColumns!.clamp(2, 4);
    }
  }

  Future<void> _loadAll() async {
    final int serial = ++_loadSerial;
    _immersiveCategoryMode = false;
    _sectionsSerial++;
    _sections = <_HomeSection>[];
    setState(() {
      _loading = true;
      _errorMessage = '';
      // 快切不串站：旧站横幅/网格立刻撤下，新站缓存命中则秒回。
      _recommend = <B12BannerItem>[];
      _items = <B11TabVideoItem>[];
    });
    // Banner、网格、沉浸分区全部并行，共享宿主整页 12s 预算：
    // 谁先到谁先上屏，不再串行叠加等半分钟。
    unawaited(() async {
      // 横幅预算内没等到先回空：后台 shell 写缓存后重试一次秒显，
      // 不占位几秒就消失。切回已看过的站宿主缓存直接秒回。
      for (int attempt = 0; attempt < 2; attempt++) {
        try {
          final B12BannerScreen banner = await _b12Api.getBanner();
          if (!mounted || serial != _loadSerial) return;
          if (banner.items.isNotEmpty || attempt == 1) {
            setState(() {
              _recommend = banner.items;
              _immersiveIndex = 0;
            });
            break;
          }
        } catch (_) {
          if (!mounted || serial != _loadSerial) return;
          if (attempt == 1) {
            setState(() => _recommend = <B12BannerItem>[]);
            break;
          }
        }
        await Future<void>.delayed(const Duration(seconds: 2));
        if (!mounted || serial != _loadSerial) return;
      }
      _syncImmersivePalette();
      _pushData();
    }());
    if (_wantsSections) unawaited(_loadSections());
    await _loadPage(1, serial);
  }

  /// Only the immersive-home design (the imported 沉浸轮播
  /// pack) renders per-category
  /// section rows; gating on it keeps every other theme on the
  /// exact host-call pattern it had before sections existed.
  // Only the template that actually renders rows: the built-in
  // immersive palette keeps its single-tab grid (and load-more),
  // so it must not trip _sectionsActive.
  bool get _wantsSections => _nativeImmersive;

  /// True while the section rows own the grid area (sections
  /// loaded and the plain grid display style): the bridge then
  /// feeds gridItems empty so the template renders rows only,
  /// and grid-end load-more stays off (rows are first pages).
  bool get _sectionsActive =>
      _wantsSections && _sections.isNotEmpty && _displayStyle == 'grid';

  /// First page of each of the first few category tabs, as
  /// horizontal section rows in tab order. All sections fire in
  /// parallel with the grid under the shared page budget and
  /// publish progressively in tab order as each lands. A failed
  /// section drops out with its reason kept aside: it never puts
  /// the whole home on the error page while other rows/grid load.
  /// Folder / action cards are dropped; a stale serial (site
  /// switch / reload mid-load) discards every late result.
  Future<void> _loadSections() async {
    final int serial = ++_sectionsSerial;
    final List<B11HomeTab> tabs = widget.screen.tabs;
    final int count = tabs.length < 6 ? tabs.length : 6;
    final Map<int, _HomeSection> byIndex = <int, _HomeSection>{};
    String firstReason = '';
    Future<void> loadOne(int i) async {
      B11TabVideos? videos;
      try {
        videos = await _queuedTabVideos(tabs[i].typeId, tabs[i].typeJson, 1);
      } catch (e) {
        videos = null;
        if (firstReason.isEmpty) firstReason = '$e';
      }
      if (!mounted || serial != _sectionsSerial) return;
      if (videos == null || videos.errorMessage.isNotEmpty) {
        if (firstReason.isEmpty && (videos?.errorMessage.isNotEmpty ?? false)) {
          firstReason = videos!.errorMessage;
        }
        return;
      }
      final List<B11TabVideoItem> items = <B11TabVideoItem>[
        for (final B11TabVideoItem item in videos.items)
          if (!item.isFolder && !item.isAction) item,
      ].take(12).toList();
      if (items.isEmpty) return;
      byIndex[i] = _HomeSection(
        tabIndex: i,
        typeId: tabs[i].typeId,
        title: tabs[i].typeName,
        siteKey: videos.siteKey,
        items: items,
      );
      final List<_HomeSection> ordered = <_HomeSection>[
        for (int j = 0; j < count; j++)
          if (byIndex.containsKey(j)) byIndex[j]!,
      ];
      // 原生沉浸渲染直接读字段，_pushData 只喂 RFW 数据、不触发重建：
      // 分区到达必须 setState，否则屏上一直空白。
      setState(() => _sections = ordered);
      _pushData();
    }

    await Future.wait<void>(<Future<void>>[
      for (int i = 0; i < count; i++) loadOne(i),
    ]);
    if (!mounted || serial != _sectionsSerial) return;
    // 全部分区失败且网格也空：空态显因；有任一内容则不打扰。
    if (_sections.isEmpty && _items.isEmpty && firstReason.isNotEmpty) {
      setState(() {
        _loading = false;
        if (_errorMessage.isEmpty) _errorMessage = firstReason;
      });
      _pushData();
    }
  }

  /// Douban-style rating parsed out of remarks — the host model
  /// carries no score field, but many sites put 豆瓣8.5 / 评分:8.5
  /// / 8.5分 (or a bare 8.5) in remarks. Returns '' when remarks
  /// holds no plausible score, so themes hide the rating slot
  /// instead of inventing one.
  static String _ratingOf(String remarks) {
    final RegExpMatch? labelled = RegExp(
      r'(?:豆瓣|评分|score)[:：\s]*([0-9]+(?:\.[0-9]+)?)',
      caseSensitive: false,
    ).firstMatch(remarks);
    final RegExpMatch? suffixed = RegExp(r'([0-9]+(?:\.[0-9]+)?)\s*分')
        .firstMatch(remarks);
    final RegExpMatch? bare = RegExp(r'^\s*([0-9]\.[0-9])\s*$')
        .firstMatch(remarks);
    final String? raw =
        labelled?.group(1) ?? suffixed?.group(1) ?? bare?.group(1);
    if (raw == null) return '';
    final double? value = double.tryParse(raw);
    if (value == null || value <= 0 || value > 10) return '';
    return value.toStringAsFixed(1);
  }

  static String _ratingLabelOf(String remarks) {
    final String rating = _ratingOf(remarks);
    return rating.isEmpty ? '' : '豆瓣 $rating';
  }

  Future<void> _loadPage(int page, [int? serial]) async {
    final B11HomeScreen screen = widget.screen;
    if (screen.tabs.isEmpty) {
      if (mounted) {
        setState(() {
          _loading = false;
          _items = <B11TabVideoItem>[];
          // 空态显因：shell 带回的具体原因优先于通用空文案。
          _errorMessage = screen.emptyDescription.isNotEmpty
              ? screen.emptyDescription
              : screen.errorToast;
        });
        _pushData();
      }
      return;
    }
    final int mySerial = serial ?? _loadSerial;
    final B11HomeTab tab =
        screen.tabs[_tabIndex.clamp(0, screen.tabs.length - 1)];
    if (page == 1) {
      try {
        final B11TabFilters filters = await _b11Api.getTabFilters(
          tab.typeId,
          tab.typeJson,
        );
        if (mounted && mySerial == _loadSerial) {
          _filterGroups = filters.groups;
        }
      } catch (_) {
        if (mounted && mySerial == _loadSerial) {
          _filterGroups = <B11FilterGroup>[];
        }
      }
    }
    B11TabVideos? videos;
    Object? loadError;
    try {
      videos = await _queuedTabVideos(tab.typeId, tab.typeJson, page);
    } catch (e) {
      videos = null;
      loadError = e;
    }
    if (!mounted || mySerial != _loadSerial) return;
    setState(() {
      _loading = false;
      _loadingMore = false;
      if (videos != null && videos.errorMessage.isEmpty) {
        _siteKey = videos.siteKey;
        _nextPage = videos.nextPage;
        _hasMore = videos.hasMore;
        _errorMessage = '';
        if (page == 1) {
          _items = videos.items;
        } else {
          _items = <B11TabVideoItem>[..._items, ...videos.items];
        }
      } else if (page == 1) {
        _errorMessage = (videos?.errorMessage.isNotEmpty ?? false)
            ? videos!.errorMessage
            : (loadError?.toString() ?? '');
        _items = <B11TabVideoItem>[];
        _hasMore = false;
      }
    });
    _pushData();
  }

  void _loadMore() {
    if (_sectionsActive) return;
    if (_loading || _loadingMore || !_hasMore) return;
    _loadingMore = true;
    unawaited(_loadPage(_nextPage));
  }

  /// Points the immersive palette at the current recommend item:
  /// a cached extraction applies at once; a fresh one is kicked
  /// off and applied when it lands if that poster is still the
  /// immersive one. With no poster — or when extraction fails —
  /// the fixed fallback palette stays, exactly what the bridge
  /// fed before real extraction existed.
  void _syncImmersivePalette() {
    if (_recommend.isEmpty) {
      _applyImmersivePalette(_fallbackImmersivePalette);
      return;
    }
    final int index = _immersiveIndex.clamp(0, _recommend.length - 1);
    final B12BannerItem item = _recommend[index];
    // Prefetch the next hero poster at low priority so the
    // carousel flip lands on a cached image; it never takes a
    // download slot from the posters on screen.
    if (_recommend.length > 1) {
      final B12BannerItem next =
          _recommend[(index + 1) % _recommend.length];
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
    final String url = item.picUrl;
    if (url.isEmpty) {
      _applyImmersivePalette(_fallbackImmersivePalette);
      return;
    }
    final List<int>? cached = _paletteCache[url];
    if (cached != null) {
      _paletteTimer?.cancel();
      _applyImmersivePalette(cached);
      return;
    }
    // 取色不拖海报： sampling waits a beat and coalesces to the
    // latest hero, then shares the poster's own download through
    // PosterLoader at palette priority (de-duplicated with the
    // visible hero, decoded at 48px — never a second full-size
    // download like the old bare NetworkImage).
    _paletteTimer?.cancel();
    _paletteTimer = Timer(const Duration(milliseconds: 500), () {
      if (!mounted || _recommend.isEmpty) return;
      final B12BannerItem current =
          _recommend[_immersiveIndex.clamp(0, _recommend.length - 1)];
      if (current.picUrl != url) return;
      if (!_palettePending.add(url)) return;
      unawaited(() async {
        final List<int>? palette = await _extractPalette(current);
        _palettePending.remove(url);
        if (palette != null) {
          if (_paletteCache.length > 64) _paletteCache.clear();
          _paletteCache[url] = palette;
        }
        if (!mounted || _recommend.isEmpty) return;
        final B12BannerItem now =
            _recommend[_immersiveIndex.clamp(0, _recommend.length - 1)];
        if (now.picUrl != url) return;
        _applyImmersivePalette(palette ?? _fallbackImmersivePalette);
      }());
    });
  }

  void _applyImmersivePalette(List<int> palette) {
    // 光影活主题： the same extraction feeds the flagship live
    // colour engine (throttled + deduped in live_theme.dart).
    publishLivePaletteArgb(palette);
    if (_immersivePrimary == palette[0] &&
        _immersiveSecondary == palette[1] &&
        _immersiveBackground == palette[2]) {
      return;
    }
    _immersivePrimary = palette[0];
    PeekHomeHooks.posterColor = Color(palette[0]);
    _immersiveSecondary = palette[1];
    _immersiveBackground = palette[2];
    if (mounted) setState(() {});
    _pushData();
  }

  /// Extracts [primary, secondary, background] ARGB values from a
  /// poster: decode it, downscale to 24x24, and read the pixels —
  /// primary is the dominant colour bucket, secondary the most
  /// saturated populous bucket with a distinct hue, background
  /// the dominant colour darkened toward black. Pure dart:ui
  /// work; no palette package. Null on any failure.
  Future<List<int>?> _extractPalette(B12BannerItem item) async {
    final PosterLoadHandle handle = PosterLoader.instance.load(
      item.picUrl,
      headers: posterHeaders(
        referer: item.picReferer,
        cookie: item.picCookie,
        userAgent: item.picUserAgent,
        extraHeadersJson: item.picExtraHeadersJson,
      ),
      priority: PosterPriority.palette,
    );
    try {
      final Uint8List bytes = await handle.future
          .timeout(const Duration(seconds: 15));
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
      final ByteData? data = await small.toByteData(
        format: ui.ImageByteFormat.rawRgba,
      );
      if (data == null) return null;
      return _paletteFromPixels(data, size * size);
    } catch (_) {
      return null;
    } finally {
      handle.cancel();
    }
  }

  List<int>? _paletteFromPixels(ByteData bytes, int pixelCount) {
    final Uint8List data = bytes.buffer.asUint8List();
    // 4x4x4 RGB buckets, each [count, rSum, gSum, bSum].
    final List<List<int>> buckets = List<List<int>>.generate(
      64,
      (_) => <int>[0, 0, 0, 0],
    );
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
    List<int> bucketColor(int index) {
      final List<int> bucket = buckets[index];
      return <int>[
        (bucket[1] / bucket[0]).round(),
        (bucket[2] / bucket[0]).round(),
        (bucket[3] / bucket[0]).round(),
      ];
    }

    int dominant = 0;
    for (int i = 1; i < buckets.length; i++) {
      if (buckets[i][0] > buckets[dominant][0]) dominant = i;
    }
    final List<int> primary = bucketColor(dominant);
    final double primaryHue = _hue(primary[0], primary[1], primary[2]);
    int secondaryIndex = -1;
    double bestScore = -1;
    for (int i = 0; i < buckets.length; i++) {
      if (i == dominant || buckets[i][0] == 0) continue;
      final List<int> color = bucketColor(i);
      double hueDiff = (_hue(color[0], color[1], color[2]) - primaryHue).abs();
      if (hueDiff > 180) hueDiff = 360 - hueDiff;
      if (hueDiff < 24) continue;
      final double score =
          buckets[i][0] * (0.3 + _saturation(color[0], color[1], color[2]));
      if (score > bestScore) {
        bestScore = score;
        secondaryIndex = i;
      }
    }
    final List<int> secondary = secondaryIndex >= 0
        ? bucketColor(secondaryIndex)
        : primary;
    final List<int> background = <int>[
      (primary[0] * 0.30).round(),
      (primary[1] * 0.30).round(),
      (primary[2] * 0.30).round(),
    ];
    int argb(List<int> color) =>
        0xFF000000 | (color[0] << 16) | (color[1] << 8) | color[2];
    return <int>[argb(primary), argb(secondary), argb(background)];
  }

  double _hue(int r, int g, int b) {
    final double rf = r / 255;
    final double gf = g / 255;
    final double bf = b / 255;
    final double max = math.max(rf, math.max(gf, bf));
    final double min = math.min(rf, math.min(gf, bf));
    final double delta = max - min;
    if (delta == 0) return 0;
    if (max == rf) return 60 * (((gf - bf) / delta) % 6);
    if (max == gf) return 60 * (((bf - rf) / delta) + 2);
    return 60 * (((rf - gf) / delta) + 4);
  }

  double _saturation(int r, int g, int b) {
    final int max = math.max(r, math.max(g, b));
    final int min = math.min(r, math.min(g, b));
    if (max == 0) return 0;
    return (max - min) / max;
  }

  /// The themes pass the icon value straight into Icon(icon: ...)
  /// with fontFamily: "MaterialIcons" as a sibling argument, so the
  /// data value must be the bare code point, not an IconData map.
  int _iconData(IconData icon) => icon.codePoint;

  /// Keeps the native-design recommend section in step with the
  /// current theme and banner data. LeeCat's native design home
  /// renders recommend as a titled section ("为你呈现") below the
  /// filter area — the exported RFW templates carry no such
  /// section, so for nativeDesign themes the section is drawn by
  /// the design layer (peek library) from these hooks. Like
  /// LeeCat, recommend also stays in the hero: every
  /// native-design style's hero is its native Feature panel
  /// (recovered RFW fragments, PeekHomeHooks.nativeFeature; see
  /// 'hasRecommend' below), and the section below the filters
  /// shows it a second time.
  void _syncRecommendSection() {
    final ThemeDesignParams? params = _designParams;
    if (params != null && params.nativeDesign && _recommend.isNotEmpty) {
      PeekHomeHooks.recommendSection = <PeekRecommendItem>[
        for (int i = 0; i < _recommend.length; i++)
          PeekRecommendItem(
            index: i,
            name: _recommend[i].name,
            pic: _recommend[i].picUrl,
            remarks: _recommend[i].remarks,
          ),
      ];
      PeekHomeHooks.onRecommendTap = (int index) {
        _onEvent('openRecommend', <String, Object?>{'index': index});
      };
      // The hero is the native Feature panel for every
      // native-design style with a recovered fragment — the
      // disc style was only the first one wired.
      PeekHomeHooks.nativeFeature = params.featureKey != null;
      // The Feature panels' buttons fire the same events the
      // templates do (openSearch / openHistory / openFavorite /
      // showDisplayStylePicker).
      PeekHomeHooks.onFeatureAction = (String name) {
        _onEvent(name, const <String, Object?>{});
      };
    } else {
      PeekHomeHooks.recommendSection = null;
      PeekHomeHooks.onRecommendTap = null;
      PeekHomeHooks.nativeFeature = false;
      PeekHomeHooks.onFeatureAction = null;
    }
  }

  /// The native Showcase grid: for native-design styles with a
  /// recovered Showcase fragment, the grid renders the
  /// per-style Showcase cells (peek library) from the same items
  /// the template would have built Film cells from — the
  /// template sources are untouched; the swap happens in
  /// _PeekStickyGrid. The generic style has no recovered
  /// Showcase (its fragment is truncated in the pool dump), so
  /// its grid stays the template's.
  void _syncNativeShowcase() {
    final ThemeDesignParams? params = _designParams;
    final String? key = params?.featureKey;
    if (params != null &&
        params.nativeDesign &&
        key != null &&
        key != 'generic' &&
        _items.isNotEmpty) {
      PeekHomeHooks.gridItems = <PeekGridItem>[
        for (int i = 0; i < _items.length; i++)
          PeekGridItem(
            index: i,
            name: _items[i].name,
            pic: _items[i].picUrl,
            remarks: _items[i].remarks,
            rankLabel: '${i + 1}',
          ),
      ];
      PeekHomeHooks.onGridItemTap = _openItem;
      PeekHomeHooks.nativeShowcase = true;
    } else {
      PeekHomeHooks.gridItems = null;
      PeekHomeHooks.onGridItemTap = null;
      PeekHomeHooks.nativeShowcase = false;
    }
  }

  void _pushData() {
    if (!mounted) return;
    _syncRecommendSection();
    _syncNativeShowcase();
    // The native Feature's static panels read the same data
    // fields the fragments reference (totalLabel / source.name),
    // and the Showcase swap needs the current display style.
    PeekHomeHooks.totalLabel = '${_items.length}';
    PeekHomeHooks.sourceName = widget.screen.title;
    PeekHomeHooks.displayStyle = _displayStyle;
    final B11HomeScreen screen = widget.screen;
    final bool landscape =
        MediaQuery.orientationOf(context) == Orientation.landscape;
    final B12BannerItem? immersiveItem = _recommend.isEmpty
        ? null
        : _recommend[_immersiveIndex.clamp(0, _recommend.length - 1)];
    final bool hasRecommend =
        _paramHero && _recommend.isNotEmpty && !PeekHomeHooks.nativeFeature;
    // Immersive filter panel caps at four group rows and scrolls
    // inside: an uncapped panel (a site with eight filter groups)
    // filled the whole screen under the pinned header.
    final double immersiveFilterHeight =
        (_filterGroups.length < 4 ? _filterGroups.length : 4) * 39.0 + 10.0;
    final double immersiveFilterReserve =
        _showFilters && _filterGroups.isNotEmpty
        ? immersiveFilterHeight + 10.0
        : 0.0;
    // Hero takes ~55% of the first screen (the reference home),
    // clamped so short landscape windows keep the sections in
    // reach and tall phones do not stretch the poster forever.
    final double screenHeight = MediaQuery.sizeOf(context).height;
    final double immersiveHeroHeight = landscape
        ? (screenHeight * 0.72).clamp(240.0, 360.0)
        : (screenHeight * 0.55).clamp(380.0, 600.0);
    // The filter groups are fed twice: 'filters' (every group) and
    // 'visibleFilters' (the groups currently shown — empty while
    // the panel is collapsed). One list, built once.
    final List<Map<String, Object?>> filterGroups = <Map<String, Object?>>[
      for (final B11FilterGroup group in _filterGroups)
        <String, Object?>{
          'key': group.key,
          'name': group.name,
          'canExpand': false,
          'options': <Map<String, Object?>>[
            for (final B11FilterOption option in group.options)
              <String, Object?>{
                'name': option.name,
                'value': option.value,
                'filterKey': group.key,
                'selected': option.selected,
              },
          ],
        },
    ];
    _data.update('home', <String, Object?>{
      'home': <String, Object?>{
        'recommend': <Map<String, Object?>>[
          for (int i = 0; i < _recommend.length; i++)
            <String, Object?>{
              'index': i,
              'name': _recommend[i].name,
              'pic': _recommend[i].picUrl,
              'remarks': _recommend[i].remarks,
              'rating': _ratingOf(_recommend[i].remarks),
              'ratingLabel': _ratingLabelOf(_recommend[i].remarks),
              'year': '',
              'typeName': '',
              'titleLogo': '',
              // PeekPro item badges the host model does not carry:
              // an empty style type / vodTag takes the themes'
              // "" branch (badge hidden) instead of a null.
              'style': <String, Object?>{'type': ''},
              'vodTag': '',
            },
        ],
      },
      'items': <Map<String, Object?>>[
        for (int i = 0; i < _items.length; i++)
          <String, Object?>{
            'index': i,
            'name': _items[i].name,
            'pic': _items[i].picUrl,
            'remarks': _items[i].remarks,
            'rating': _ratingOf(_items[i].remarks),
            'ratingLabel': _ratingLabelOf(_items[i].remarks),
            'year': _items[i].year,
            'rankLabel': '${i + 1}',
            'indexLabel': (i + 1).toString().padLeft(2, '0'),
            'selected': false,
            // PeekPro item badges the host model does not carry;
            // empty values take the themes' "" branch (badge hidden).
            'style': <String, Object?>{'type': ''},
            'vodTag': '',
          },
      ],
      // Section rows (immersive-home only; empty for every other
      // theme). gridItems is the plain grid's feed: while the
      // rows own the area it is empty, so a template rendering
      // both loops shows exactly one of them; before the rows
      // land (or in a non-grid display style) it carries items.
      'sections': <Map<String, Object?>>[
        if (_sectionsActive)
          for (final _HomeSection section in _sections)
            <String, Object?>{
              'title': section.title,
              'typeId': section.typeId,
              'tabIndex': section.tabIndex,
              'items': <Map<String, Object?>>[
                for (int i = 0; i < section.items.length; i++)
                  <String, Object?>{
                    'index': i,
                    'tabIndex': section.tabIndex,
                    'name': section.items[i].name,
                    'pic': section.items[i].picUrl,
                    'remarks': section.items[i].remarks,
                    'rating': _ratingOf(section.items[i].remarks),
                    'ratingLabel': _ratingLabelOf(section.items[i].remarks),
                    'year': section.items[i].year,
                  },
              ],
            },
      ],
      'hasSections': _sectionsActive,
      'gridItems': <Map<String, Object?>>[
        if (!_sectionsActive)
          for (int i = 0; i < _items.length; i++)
            <String, Object?>{
              'index': i,
              'name': _items[i].name,
              'pic': _items[i].picUrl,
              'remarks': _items[i].remarks,
              'rating': _ratingOf(_items[i].remarks),
              'ratingLabel': _ratingLabelOf(_items[i].remarks),
              'year': _items[i].year,
              'rankLabel': '${i + 1}',
              'indexLabel': (i + 1).toString().padLeft(2, '0'),
              'selected': false,
              'style': <String, Object?>{'type': ''},
              'vodTag': '',
            },
      ],
      'classes': <Map<String, Object?>>[
        for (int i = 0; i < screen.tabs.length; i++)
          <String, Object?>{
            'typeId': screen.tabs[i].typeId,
            'typeName': screen.tabs[i].typeName,
            'selected': i == _tabIndex,
          },
      ],
      'filters': filterGroups,
      'visibleFilters': _showFilters ? filterGroups : <Map<String, Object?>>[],
      'hasFilters': _filterGroups.isNotEmpty,
      'showFilters': _showFilters,
      'filterPanelHeight': _filterGroups.length * 39.0 + 10.0,
      'immersiveFilterPanelHeight': immersiveFilterHeight,
      'source': <String, Object?>{'name': screen.title},
      'totalLabel': '${_items.length}',
      // The themed home is the root page: there is no drill-in
      // state to navigate back from, so the back affordance the
      // pack themes gate on this flag never shows.
      'canNavigateBack': false,
      // PeekPro numbers the paged grid ("第 X 页"); the bridge
      // pages incrementally and keeps no page counter, so the
      // label stays on the first page.
      'pageLabel': '1',
      // The native Feature replaces the template hero for every
      // native-design style with a recovered fragment (see
      // _syncRecommendSection): the template hero is suppressed
      // and the design layer draws the Feature instead. Other
      // themes keep the template hero carousel — like LeeCat,
      // recommend appears both in the hero and in the section
      // below the filters.
      'hasRecommend': hasRecommend,
      'hasManyClasses': screen.tabs.length > 5,
      'displayStyle': _displayStyle,
      // The grid column key resolves through this data field (every
      // native root template's crossAxisCount default branch reads
      // data.home.gridColumns; the pool carries the key, never the
      // number). LeeCat's native grids are two-column — the user's
      // side-by-side shows two large discs/cards where the template
      // default gave three — so a native-design theme feeds 2 here.
      // An editor theme's own gridColumns (its meta) still wins
      // when set; classic and PeekPro themes keep 3.
      'gridColumns':
          _paramGridColumns ?? (_designParams?.nativeDesign == true ? 2 : 3),
      'largeGridColumns': 2,
      'bannerColumns': 2,
      // The native design layer's column/ratio fields: the
      // config tables reference them (collection = the
      // single-column row layouts, cinema = the two-column wide
      // cards). The exported templates don't read them — the
      // design layer's Showcase grid does — but they are part
      // of the native data contract, so the bridge feeds them.
      'collectionColumns': 1,
      'cinemaColumns': 2,
      'collectionRatio': 2.4,
      'glassGridColumns': _paramGridColumns ?? 3,
      'heroHeight': _paramHeroHeight ?? 220.0,
      'wideListRatio': 2.4,
      'textListRatio': 5.5,
      // The pinned header must reserve the filter panel's height
      // too: with only the classes row (54) the panel paints over
      // the first poster row instead of pushing the grid down.
      // The panel container also carries a 4dp top + 6dp bottom
      // margin in every template that uses these heights, so the
      // reservation is panel height (groups * 39 + 10) plus that
      // 10dp margin; without it the pinned box cropped the
      // panel's bottom 10dp.
      'stickyHeaderHeight':
          54.0 + (_showFilters ? _filterGroups.length * 39.0 + 20.0 : 0.0),
      // Immersive themes pin two 46dp rows (source/actions +
      // classes) above the filter panel; reserving only the
      // classes row cropped the category capsules. The immersive
      // header gates the panel on having filter groups at all,
      // so an empty group list reserves nothing extra.
      'immersiveStickyHeaderHeight': 92.0 + immersiveFilterReserve,
      // 沉浸轮播 pins only the category row (the source/search
      // capsules float over the hero); with no hero to float on,
      // the capsule row joins the pinned header instead.
      'immersiveHomeStickyHeight':
          (hasRecommend ? 46.0 : 92.0) + immersiveFilterReserve,
      'immersiveHeroHeight': immersiveHeroHeight,
      'darkMode': uiConfig.value.darkMode,
      'immersive': <String, Object?>{
        // The active recommend item itself (the palette template
        // reads name/year/typeName/titleLogo off it); it used to
        // be a bare bool, which left the hero meta blank.
        'active': <String, Object?>{
          'index': immersiveItem?.index ?? 0,
          'name': immersiveItem?.name ?? '',
          'pic': immersiveItem?.picUrl ?? '',
          'remarks': immersiveItem?.remarks ?? '',
          'rating': _ratingOf(immersiveItem?.remarks ?? ''),
          'ratingLabel': _ratingLabelOf(immersiveItem?.remarks ?? ''),
          'year': '',
          'typeName': '',
          'titleLogo': '',
        },
        'hasActive': immersiveItem != null,
        'imageUrl': immersiveItem?.picUrl ?? '',
        // Light mode: the palette lightens toward white so the
        // immersive page follows the light theme instead of
        // staying a dark slab (poster hue still drives it).
        'primaryColor': _immersiveForMode(_immersivePrimary),
        'secondaryColor': _immersiveForMode(_immersiveSecondary),
        'backgroundColor': _immersiveForMode(_immersiveBackground),
      },
      'icons': <String, Object?>{
        'search': _iconData(Icons.search),
        'history': _iconData(Icons.history),
        'favorite': _iconData(Icons.favorite_border),
        'filter': _iconData(Icons.tune),
        'layout': _iconData(Icons.grid_view),
        'refresh': _iconData(Icons.refresh),
        'expand': _iconData(Icons.expand_more),
        'api': _iconData(Icons.dns),
        'open': _iconData(Icons.open_in_new),
        'push': _iconData(Icons.send),
        'source': _iconData(Icons.swap_horiz),
        // The back affordance (gated on canNavigateBack, always
        // false on the root home page) and the native-app-bar
        // button (its showNativeAppBar event has no bridge
        // counterpart and is ignored). Both keys exist so Icon()
        // never reads a missing data field.
        'back': _iconData(Icons.arrow_back),
        'topBar': _iconData(Icons.more_vert),
        // The native Feature fragments reference these three
        // (capsule's moon chip, bubble's sparkle button, the
        // generic style's play button).
        'moon': _iconData(Icons.nightlight_round),
        'sparkle': _iconData(Icons.auto_awesome),
        'play': _iconData(Icons.play_arrow),
      },
      'loading': _loading,
      'errorMessage': _errorMessage,
      'isLandscape': landscape,
    });
    _dataReady = true;
  }

  int _eventIndex(Map<String, Object?> arguments) {
    final Object? value = arguments['index'];
    return value is num ? value.toInt() : -1;
  }

  _HomeSection? _sectionOf(Map<String, Object?> arguments) {
    final Object? tabIndex = arguments['tabIndex'];
    if (tabIndex is! num) return null;
    for (final _HomeSection section in _sections) {
      if (section.tabIndex == tabIndex.toInt()) return section;
    }
    return null;
  }

  /// Section poster tap: same detail chain as a grid tap, with
  /// the section's own site key (each section page echoes it).
  Future<void> _openSectionItem(Map<String, Object?> arguments) async {
    final _HomeSection? section = _sectionOf(arguments);
    final int index = _eventIndex(arguments);
    if (section == null || index < 0 || index >= section.items.length) {
      return;
    }
    final B11TabVideoItem item = section.items[index];
    try {
      await _b8Api.openCategoryItem(
        section.siteKey,
        item.id,
        item.name,
        item.rawPic,
        item.isFolder,
        item.isAction,
        item.action,
        -1,
        '',
        -1,
      );
    } catch (_) {
      // The host navigation failed; the home stays as it was.
    }
  }

  Future<void> _openItem(int index) async {
    if (index < 0 || index >= _items.length) return;
    final B11TabVideoItem item = _items[index];
    final B11HomeScreen screen = widget.screen;
    if (screen.tabs.isEmpty) return;
    final B11HomeTab tab =
        screen.tabs[_tabIndex.clamp(0, screen.tabs.length - 1)];
    if (item.isFolder) {
      try {
        await _b11Api.openTabCategory(item.id, tab.typeJson);
      } catch (_) {
        // The host navigation failed; the grid stays as it was.
      }
      return;
    }
    try {
      await _b8Api.openCategoryItem(
        _siteKey,
        item.id,
        item.name,
        item.rawPic,
        item.isFolder,
        item.isAction,
        item.action,
        -1,
        '',
        -1,
      );
    } catch (_) {
      // The host navigation failed; the grid stays as it was.
    }
  }

  /// One inline filter pick: record it host-side (the same
  /// override map the native dialog writes), then reload the tab's
  /// first page; _loadPage refetches the groups so the panel shows
  /// the new selection.
  Future<void> _applyFilter(String key, String value) async {
    final B11HomeScreen screen = widget.screen;
    if (screen.tabs.isEmpty) return;
    final B11HomeTab tab =
        screen.tabs[_tabIndex.clamp(0, screen.tabs.length - 1)];
    try {
      await _b11Api.setTabFilter(tab.typeId, key, value);
    } catch (_) {
      return;
    }
    if (!mounted) return;
    _immersiveCategoryMode = true;
    _loadSerial++;
    setState(() {
      _loading = true;
      _items = <B11TabVideoItem>[];
    });
    _pushData();
    await _loadPage(1);
  }

  Future<void> _openFilterDialog() async {
    try {
      final B11TypeFilterState state = await _b11Api.openTypeFilterDialog(
        _tabIndex,
      );
      if (!mounted) return;
      if (state.selectedTabIndex >= 0 &&
          state.selectedTabIndex < widget.screen.tabs.length) {
        _tabIndex = state.selectedTabIndex;
        final B11HomeTab tab = widget.screen.tabs[_tabIndex];
        rememberHomeTabKey(homeTabKey(tab.typeId, tab.typeJson));
      }
      _loadSerial++;
      setState(() => _loading = true);
      await _loadPage(1);
    } catch (_) {
      // The dialog failed to open; the themed home stays as it was.
    }
  }

  int _immersiveForMode(int argb) {
    if (uiConfig.value.darkMode) return argb;
    int lift(int channel) => (channel + (255 - channel) * 0.82).round();
    return 0xFF000000 |
        (lift((argb >> 16) & 0xFF) << 16) |
        (lift((argb >> 8) & 0xFF) << 8) |
        lift(argb & 0xFF);
  }

  void _onEvent(String name, Map<String, Object?> arguments) {
    switch (name) {
      case 'openItem':
        unawaited(_openItem(_eventIndex(arguments)));
      case 'longPressItem':
        final int index = _eventIndex(arguments);
        if (index >= 0 && index < _items.length) {
          final B11TabVideoItem item = _items[index];
          if (!item.isFolder && !item.isAction) {
            unawaited(() async {
              try {
                await _b8Api.searchCategoryItem(item.name, -1, '', -1);
              } catch (_) {
                // The host navigation failed; the grid stays as it was.
              }
            }());
          }
        }
      case 'openSectionItem':
        unawaited(_openSectionItem(arguments));
      case 'longPressSectionItem':
        final _HomeSection? section = _sectionOf(arguments);
        final int index = _eventIndex(arguments);
        if (section != null && index >= 0 && index < section.items.length) {
          unawaited(() async {
            try {
              await _b8Api.searchCategoryItem(
                section.items[index].name,
                -1,
                '',
                -1,
              );
            } catch (_) {}
          }());
        }
      case 'openRecommend':
        final int index = _eventIndex(arguments);
        if (index >= 0) {
          unawaited(() async {
            try {
              await _b12Api.openBannerItem(index);
            } catch (_) {
              // The host navigation failed; the home stays as it was.
            }
          }());
        }
      case 'selectType':
        final Object? typeId = arguments['typeId'];
        final int index = widget.screen.tabs.indexWhere(
          (B11HomeTab tab) => tab.typeId == typeId,
        );
        if (index >= 0) {
          _immersiveCategoryMode = true;
          if (index == _tabIndex && _items.isNotEmpty) {
            setState(() {});
            _pushData();
            return;
          }
          _tabIndex = index;
          final B11HomeTab tab = widget.screen.tabs[index];
          rememberHomeTabKey(homeTabKey(tab.typeId, tab.typeJson));
          _loadSerial++;
          setState(() {
            _loading = true;
            _items = <B11TabVideoItem>[];
          });
          _pushData();
          unawaited(_loadPage(1));
        }
      case 'openSearch':
        unawaited(() async {
          try {
            await _b11Api.openSearch();
          } catch (_) {}
        }());
      case 'openHistory':
        unawaited(() async {
          try {
            await _b11Api.openHistory();
          } catch (_) {}
        }());
      case 'openFavorite':
        unawaited(() async {
          try {
            await _b11Api.openMenuItem('keep');
          } catch (_) {}
        }());
      case 'openPush':
        unawaited(() async {
          try {
            await _b11Api.openLinkDialog();
          } catch (_) {}
        }());
      case 'refresh':
        unawaited(_loadAll());
      case 'toggleFilters':
        _showFilters = !_showFilters;
        _pushData();
      case 'showCategoryPicker':
      case 'showFilterPicker':
        unawaited(_openFilterDialog());
      case 'selectFilter':
        final Object? filterKey = arguments['key'];
        final Object? filterValue = arguments['value'];
        if (filterKey is String && filterValue is String) {
          unawaited(_applyFilter(filterKey, filterValue));
        }
      case 'showSourcePicker':
        unawaited(() async {
          try {
            final bool changed = await _b11Api.openSiteDialog();
            if (changed) widget.onReloadRequest();
          } catch (_) {}
        }());
      case 'showApiConfigPicker':
        unawaited(() async {
          try {
            await _b11Api.openBottomBarItem('setting');
          } catch (_) {}
        }());
      case 'showDisplayStylePicker':
        const List<String> immersiveCycle = <String>['grid', 'banner', 'list'];
        final List<String> cycle =
            _nativeImmersive ? immersiveCycle : _styleCycle;
        final int next = (cycle.indexOf(_displayStyle) + 1) % cycle.length;
        setState(() => _displayStyle = cycle[next]);
        _pushData();
    }
  }

  // ---- Native immersive home (沉浸轮播, reference recording) ----
  // Declared by the theme package (nativeImmersive / designStyle
  // immersive-home): drawn in Flutter, not RFW — hero carousel
  // ~55% fading into the poster-colour page ground, two glass
  // capsules over the image, centred title/rating/update/dots,
  // category section rows with 全部>, filter entry collapsed.
  // Foreground text/icons paint outside every filter/scale layer
  // (sharp); capsules are tint+rim only, no backdrop over glyphs.

  bool get _nativeImmersive =>
      _designParams?.nativeImmersive == true ||
      _designParams?.designStyle == 'immersive-home';

  Widget _immersiveCapsule({
    required IconData icon,
    required String label,
    required VoidCallback onTap,
    bool onHero = true,
  }) {
    final bool dark = uiConfig.value.darkMode;
    final Color fg = onHero || dark ? Colors.white : const Color(0xFF1C1B1F);
    return GestureDetector(
      onTap: onTap,
      child: Container(
        height: 38,
        padding: const EdgeInsets.symmetric(horizontal: 14),
        decoration: BoxDecoration(
          color: onHero
              ? Colors.black.withAlpha(64)
              : (dark ? Colors.white.withAlpha(28) : Colors.black.withAlpha(14)),
          borderRadius: BorderRadius.circular(19),
          border: Border.all(
            color: onHero
                ? Colors.white.withAlpha(89)
                : (dark
                    ? Colors.white.withAlpha(64)
                    : Colors.black.withAlpha(38)),
          ),
        ),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            Icon(icon, size: 16, color: fg),
            if (label.isNotEmpty) ...<Widget>[
              const SizedBox(width: 6),
              ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 140),
                child: Text(
                  label,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                    color: fg,
                    fontSize: 13,
                    fontWeight: FontWeight.w600,
                    height: 1.0,
                  ),
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }

  Widget _buildNativeImmersive(BuildContext context) {
    final bool dark = uiConfig.value.darkMode;
    final Color bg = Color(_immersiveForMode(_immersiveBackground));
    final Color text = dark ? Colors.white : const Color(0xFF1C1B1F);
    final Color sub = text.withAlpha(178);
    final Size size = MediaQuery.sizeOf(context);
    final bool landscape = size.width > size.height;
    final double heroHeight = landscape
        ? (size.height * 0.72).clamp(240.0, 360.0)
        : (size.height * 0.55).clamp(380.0, 600.0);
    final B12BannerItem? active = _recommend.isEmpty
        ? null
        : _recommend[_immersiveIndex.clamp(0, _recommend.length - 1)];
    // 轮播为空（站源无推荐 / banner 还没回来）时 hero 不能空白：
    // 拿分区或当前分类的第一张海报顶上，标题/评分照常叠。
    final B11TabVideoItem? heroFallback = active != null
        ? null
        : _sections.isNotEmpty && _sections.first.items.isNotEmpty
            ? _sections.first.items.first
            : _items.isNotEmpty
                ? _items.first
                : null;
    final String heroName = active?.name ?? heroFallback?.name ?? '';
    final String heroRemarks =
        active?.remarks ?? heroFallback?.remarks ?? '';
    final String rating = _ratingOf(heroRemarks);
    // 光影活主题： the ground cross-fades between posters and
    // the glow orbs parallax with scroll; flagship off keeps the
    // exact stock paint (instant colour, no orbs, no listener
    // cost beyond the notification check).
    final bool live = liveThemeEnabled.value;
    final Widget list = ListView(
        padding: EdgeInsets.zero,
        children: <Widget>[
          SizedBox(
            height: heroHeight,
            child: Stack(
              fit: StackFit.expand,
              children: <Widget>[
                if (_recommend.isEmpty && heroFallback == null)
                  ColoredBox(color: Color(_immersiveForMode(_immersivePrimary)))
                else if (_recommend.isEmpty)
                  _ImmersivePic(
                    picUrl: heroFallback!.picUrl,
                    fallbackPicUrl: heroFallback.fallbackPicUrl,
                    picReferer: heroFallback.picReferer,
                    picCookie: heroFallback.picCookie,
                    picUserAgent: heroFallback.picUserAgent,
                    picExtraHeadersJson: heroFallback.picExtraHeadersJson,
                    placeholderColor: heroFallback.placeholderColor,
                    placeholderText: heroFallback.placeholderText,
                  )
                else
                  PageView.builder(
                    controller: _heroController,
                    itemCount: _recommend.length,
                    onPageChanged: (int index) {
                      setState(() => _immersiveIndex = index);
                      _syncImmersivePalette();
                    },
                    itemBuilder: (BuildContext context, int index) {
                      final B12BannerItem item = _recommend[index];
                      return GestureDetector(
                        onTap: () => _onEvent('openRecommend',
                            <String, Object?>{'index': index}),
                        child: _ImmersivePic(
                          picUrl: item.picUrl,
                          fallbackPicUrl: item.fallbackPicUrl,
                          picReferer: item.picReferer,
                          picCookie: item.picCookie,
                          picUserAgent: item.picUserAgent,
                          picExtraHeadersJson: item.picExtraHeadersJson,
                          placeholderColor:
                              _immersiveForMode(_immersivePrimary),
                          placeholderText: item.placeholderText,
                        ),
                      );
                    },
                  ),
                // Fade into the poster-colour ground (bottom) and a
                // light top scrim for the capsules. Gradient only —
                // never a filter over the foreground.
                IgnorePointer(
                  child: DecoratedBox(
                    decoration: BoxDecoration(
                      gradient: LinearGradient(
                        begin: Alignment.topCenter,
                        end: Alignment.bottomCenter,
                        colors: <Color>[
                          Colors.black.withAlpha(72),
                          Colors.black.withAlpha(0),
                          bg.withAlpha(0),
                          bg,
                        ],
                        stops: const <double>[0.0, 0.28, 0.62, 1.0],
                      ),
                    ),
                  ),
                ),
                SafeArea(
                  bottom: false,
                  child: Padding(
                    padding: const EdgeInsets.fromLTRB(16, 10, 16, 0),
                    child: Row(
                      children: <Widget>[
                        _immersiveCapsule(
                          icon: Icons.swap_horiz,
                          label: widget.screen.title,
                          onTap: () => _onEvent(
                              'showSourcePicker', const <String, Object?>{}),
                        ),
                        const Spacer(),
                        _immersiveCapsule(
                          icon: Icons.search,
                          label: '搜索',
                          onTap: () => _onEvent(
                              'openSearch', const <String, Object?>{}),
                        ),
                        const SizedBox(width: 8),
                        _immersiveCapsule(
                          icon: Icons.tune,
                          label: '',
                          onTap: () {
                            setState(() => _showFilters = !_showFilters);
                          },
                        ),
                        const SizedBox(width: 8),
                        _immersiveCapsule(
                          icon: Icons.grid_view,
                          label: '',
                          onTap: () => _onEvent('showDisplayStylePicker',
                              const <String, Object?>{}),
                        ),
                      ],
                    ),
                  ),
                ),
                if (heroName.isNotEmpty)
                  Positioned(
                    left: 24,
                    right: 24,
                    bottom: 18,
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: <Widget>[
                        if (rating.isNotEmpty)
                          Container(
                            padding: const EdgeInsets.symmetric(
                                horizontal: 10, vertical: 3),
                            decoration: BoxDecoration(
                              color: const Color(0xFFE8B34B),
                              borderRadius: BorderRadius.circular(999),
                            ),
                            child: Text(
                              '豆瓣 $rating',
                              style: const TextStyle(
                                color: Color(0xFF1C1B1F),
                                fontSize: 12,
                                fontWeight: FontWeight.w700,
                                height: 1.0,
                              ),
                            ),
                          ),
                        const SizedBox(height: 8),
                        Text(
                          heroName,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          textAlign: TextAlign.center,
                          style: TextStyle(
                            color: dark ? Colors.white : text,
                            fontSize: 26,
                            fontWeight: FontWeight.w700,
                            height: 1.15,
                            shadows: const <Shadow>[
                              Shadow(
                                color: Color(0x66000000),
                                blurRadius: 2,
                                offset: Offset(0, 1),
                              ),
                            ],
                          ),
                        ),
                        if (heroRemarks.isNotEmpty) ...<Widget>[
                          const SizedBox(height: 4),
                          Text(
                            heroRemarks,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            textAlign: TextAlign.center,
                            style: TextStyle(color: sub, fontSize: 13),
                          ),
                        ],
                        const SizedBox(height: 10),
                        Row(
                          mainAxisAlignment: MainAxisAlignment.center,
                          children: <Widget>[
                            for (int i = 0; i < _recommend.length; i++)
                              Container(
                                width: i == _immersiveIndex ? 18 : 6,
                                height: 6,
                                margin:
                                    const EdgeInsets.symmetric(horizontal: 3),
                                decoration: BoxDecoration(
                                  color: i == _immersiveIndex
                                      ? const Color(0xFFE8B34B)
                                      : text.withAlpha(102),
                                  borderRadius: BorderRadius.circular(3),
                                ),
                              ),
                          ],
                        ),
                      ],
                    ),
                  ),
              ],
            ),
          ),
          // Category capsules + collapsed filter entry.
          SizedBox(
            height: 46,
            child: ListView(
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsets.symmetric(horizontal: 16),
              children: <Widget>[
                for (int i = 0; i < widget.screen.tabs.length; i++)
                  Padding(
                    padding: const EdgeInsets.only(right: 8),
                    child: GestureDetector(
                      onTap: () => _onEvent('selectType', <String, Object?>{
                        'typeId': widget.screen.tabs[i].typeId,
                      }),
                      child: Container(
                        alignment: Alignment.center,
                        padding: const EdgeInsets.symmetric(horizontal: 16),
                        decoration: BoxDecoration(
                          color: i == _tabIndex
                              ? const Color(0xFFE8B34B)
                              : (dark
                                  ? Colors.white.withAlpha(28)
                                  : Colors.black.withAlpha(14)),
                          borderRadius: BorderRadius.circular(999),
                        ),
                        child: Text(
                          widget.screen.tabs[i].typeName,
                          style: TextStyle(
                            color: i == _tabIndex
                                ? const Color(0xFF1C1B1F)
                                : text,
                            fontSize: 14,
                            fontWeight: i == _tabIndex
                                ? FontWeight.w700
                                : FontWeight.w500,
                            height: 1.0,
                          ),
                        ),
                      ),
                    ),
                  ),
              ],
            ),
          ),
          if (_showFilters && _filterGroups.isNotEmpty)
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 4, 16, 8),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: <Widget>[
                  for (final B11FilterGroup group in _filterGroups)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: Wrap(
                        spacing: 8,
                        runSpacing: 8,
                        crossAxisAlignment: WrapCrossAlignment.center,
                        children: <Widget>[
                          Text(group.name,
                              style: TextStyle(color: sub, fontSize: 13)),
                          for (final B11FilterOption option in group.options)
                            GestureDetector(
                              onTap: () => _onEvent(
                                  'selectFilter', <String, Object?>{
                                'key': group.key,
                                'value': option.value,
                              }),
                              child: Container(
                                padding: const EdgeInsets.symmetric(
                                    horizontal: 12, vertical: 6),
                                decoration: BoxDecoration(
                                  color: option.selected
                                      ? const Color(0xFFE8B34B)
                                      : (dark
                                          ? Colors.white.withAlpha(28)
                                          : Colors.black.withAlpha(14)),
                                  borderRadius: BorderRadius.circular(999),
                                ),
                                child: Text(
                                  option.name,
                                  style: TextStyle(
                                    color: option.selected
                                        ? const Color(0xFF1C1B1F)
                                        : text,
                                    fontSize: 13,
                                    height: 1.0,
                                  ),
                                ),
                              ),
                            ),
                        ],
                      ),
                    ),
                ],
              ),
            ),
          if (_loading && _sections.isEmpty && _items.isEmpty)
            const Padding(
              padding: EdgeInsets.all(32),
              child: Center(child: CircularProgressIndicator()),
            )
          else if (_errorMessage.isNotEmpty && _sections.isEmpty)
            Padding(
              padding: const EdgeInsets.all(32),
              child: Column(
                children: <Widget>[
                  Text(_errorMessage,
                      textAlign: TextAlign.center,
                      style: TextStyle(color: sub)),
                  const SizedBox(height: 12),
                  TextButton(
                    onPressed: () => unawaited(_loadAll()),
                    child: const Text('重试'),
                  ),
                ],
              ),
            )
          else if (_sections.isNotEmpty &&
              !_immersiveCategoryMode &&
              _displayStyle == 'grid')
            for (final _HomeSection section in _sections)
              _immersiveSection(section, text, sub, dark)
          else if (_items.isNotEmpty)
            _immersiveFallbackGrid(text, sub, dark)
          else
            Padding(
              padding: const EdgeInsets.all(32),
              child: Column(
                children: <Widget>[
                  Text(
                      _errorMessage.isNotEmpty
                          ? _errorMessage
                          : '暂无内容，站源未返回数据',
                      textAlign: TextAlign.center,
                      style: TextStyle(color: sub)),
                  const SizedBox(height: 12),
                  TextButton(
                    onPressed: () => unawaited(_loadAll()),
                    child: const Text('重试'),
                  ),
                ],
              ),
            ),
          const SizedBox(height: 110),
        ],
    );
    if (!live) return ColoredBox(color: bg, child: list);
    return AnimatedContainer(
      duration: const Duration(milliseconds: 700),
      curve: Curves.easeOutCubic,
      color: bg,
      child: Stack(
        fit: StackFit.expand,
        children: <Widget>[
          LiveGlow(
            palette: LivePalette(
              primary: Color(_immersivePrimary),
              secondary: Color(_immersiveSecondary),
              background: Color(_immersiveBackground),
            ),
            dark: dark,
          ),
          NotificationListener<ScrollNotification>(
            onNotification: (ScrollNotification notification) {
              if (notification.depth == 0) {
                liveScrollOffset.value = notification.metrics.pixels;
              }
              return false;
            },
            child: list,
          ),
        ],
      ),
    );
  }

  Widget _immersiveSection(
      _HomeSection section, Color text, Color sub, bool dark) {
    return Padding(
      padding: const EdgeInsets.only(top: 14),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Row(
              children: <Widget>[
                Expanded(
                  child: Text(
                    section.title,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      color: text,
                      fontSize: 18,
                      fontWeight: FontWeight.w700,
                    ),
                  ),
                ),
                GestureDetector(
                  onTap: () {
                    final List<B11HomeTab> tabs = widget.screen.tabs;
                    if (section.tabIndex < tabs.length) {
                      _onEvent('selectType', <String, Object?>{
                        'typeId': tabs[section.tabIndex].typeId,
                      });
                    }
                  },
                  child: Text('全部 >',
                      style: TextStyle(color: sub, fontSize: 13)),
                ),
              ],
            ),
          ),
          const SizedBox(height: 10),
          SizedBox(
            height: 212,
            child: ListView.builder(
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsets.symmetric(horizontal: 16),
              itemCount: section.items.length,
              itemBuilder: (BuildContext context, int index) {
                final B11TabVideoItem item = section.items[index];
                return Padding(
                  padding: const EdgeInsets.only(right: 12),
                  child: SizedBox(
                    width: 118,
                    child: GestureDetector(
                      onTap: () => _onEvent(
                          'openSectionItem', <String, Object?>{
                        'tabIndex': section.tabIndex,
                        'index': index,
                      }),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          Stack(
                            children: <Widget>[
                              ClipRRect(
                                borderRadius: BorderRadius.circular(20),
                                child: SizedBox(
                                  width: 118,
                                  height: 158,
                                  child: _ImmersivePic(
                                    picUrl: item.picUrl,
                                    fallbackPicUrl: item.fallbackPicUrl,
                                    picReferer: item.picReferer,
                                    picCookie: item.picCookie,
                                    picUserAgent: item.picUserAgent,
                                    picExtraHeadersJson:
                                        item.picExtraHeadersJson,
                                    placeholderColor: item.placeholderColor,
                                    placeholderText: item.placeholderText,
                                  ),
                                ),
                              ),
                              if (item.remarks.isNotEmpty)
                                Positioned(
                                  left: 8,
                                  bottom: 8,
                                  child: Container(
                                    padding: const EdgeInsets.symmetric(
                                        horizontal: 7, vertical: 2),
                                    decoration: BoxDecoration(
                                      color: Colors.black.withAlpha(140),
                                      borderRadius:
                                          BorderRadius.circular(999),
                                    ),
                                    child: Text(
                                      item.remarks,
                                      maxLines: 1,
                                      style: const TextStyle(
                                        color: Colors.white,
                                        fontSize: 11,
                                        height: 1.0,
                                      ),
                                    ),
                                  ),
                                ),
                            ],
                          ),
                          const SizedBox(height: 6),
                          Text(
                            item.name,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: TextStyle(
                              color: text,
                              fontSize: 13,
                              fontWeight: FontWeight.w600,
                              height: 1.2,
                            ),
                          ),
                          Text(
                            _ratingLabelOf(item.remarks).isNotEmpty
                                ? _ratingLabelOf(item.remarks)
                                : item.year,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: TextStyle(color: sub, fontSize: 12),
                          ),
                        ],
                      ),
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

  Widget _immersiveFallbackGrid(Color text, Color sub, bool dark) {
    if (_items.isEmpty) return const SizedBox.shrink();
    if (_displayStyle == 'list') {
      return Column(
        children: <Widget>[
          for (int index = 0; index < _items.length; index++)
            ListTile(
              leading: SizedBox(
                width: 44,
                height: 60,
                child: ClipRRect(
                  borderRadius: BorderRadius.circular(8),
                  child: _ImmersivePic(
                    picUrl: _items[index].picUrl,
                    fallbackPicUrl: _items[index].fallbackPicUrl,
                    picReferer: _items[index].picReferer,
                    picCookie: _items[index].picCookie,
                    picUserAgent: _items[index].picUserAgent,
                    picExtraHeadersJson: _items[index].picExtraHeadersJson,
                    placeholderColor: _items[index].placeholderColor,
                    placeholderText: _items[index].placeholderText,
                  ),
                ),
              ),
              title: Text(_items[index].name,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(color: text)),
              subtitle: Text(_items[index].remarks,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(color: sub)),
              onTap: () =>
                  _onEvent('openItem', <String, Object?>{'index': index}),
            ),
        ],
      );
    }
    return GridView.builder(
      shrinkWrap: true,
      physics: const NeverScrollableScrollPhysics(),
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 0),
      gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
        crossAxisCount: _displayStyle == 'banner' ? 2 : 3,
        mainAxisSpacing: 14,
        crossAxisSpacing: 12,
        childAspectRatio: _displayStyle == 'banner' ? 0.78 : 0.52,
      ),
      itemCount: _items.length,
      itemBuilder: (BuildContext context, int index) {
        final B11TabVideoItem item = _items[index];
        return GestureDetector(
          onTap: () => _onEvent('openItem', <String, Object?>{'index': index}),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Expanded(
                child: ClipRRect(
                  borderRadius: BorderRadius.circular(20),
                  child: SizedBox.expand(
                    child: _ImmersivePic(
                      picUrl: item.picUrl,
                      fallbackPicUrl: item.fallbackPicUrl,
                      picReferer: item.picReferer,
                      picCookie: item.picCookie,
                      picUserAgent: item.picUserAgent,
                      picExtraHeadersJson: item.picExtraHeadersJson,
                      placeholderColor: item.placeholderColor,
                      placeholderText: item.placeholderText,
                    ),
                  ),
                ),
              ),
              const SizedBox(height: 6),
              Text(item.name,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(
                      color: text, fontSize: 13, fontWeight: FontWeight.w600)),
              Text(item.remarks,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: TextStyle(color: sub, fontSize: 12)),
            ],
          ),
        );
      },
    );
  }

  @override
  Widget build(BuildContext context) {
    if (_nativeImmersive && _dataReady) {
      return _buildNativeImmersive(context);
    }
    if (_themeFailed) {
      return Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            const Text('主题加载失败'),
            const SizedBox(height: 12),
            TextButton(
              onPressed: () => setHomeThemeId(''),
              child: const Text('恢复默认主题'),
            ),
          ],
        ),
      );
    }
    if (!_themeReady || !_dataReady) {
      // Normal loading placeholder while the theme source and
      // the first data push land — never the failure page.
      return const Center(child: CircularProgressIndicator());
    }
    Widget view = RemoteWidget(
      runtime: _runtime,
      data: _data,
      widget: const FullyQualifiedWidgetName(_themeName, 'root'),
      onEvent: _onEvent,
    );
    // Dual-palette themes: paint the set the system appearance
    // picks (the meta headline fields are the light set), and keep
    // the peek library's hook on the same resolved set.
    final ThemeDesignParams? params = _designParams?.resolvedFor(
      uiConfig.value.darkMode,
    );
    if (params != null) {
      PeekHomeHooks.designParams = params;
      // The design layer's page base: the meta's background pair
      // painted behind the whole themed home. The RFW templates
      // never paint a page background — their surfaces are
      // translucent tints written against this base; without it
      // they floated on the app's light surface and washed out
      // (a dark theme's cream text on light-grey chips).
      final BoxDecoration? background = params.backgroundDecoration;
      if (background != null) {
        view = DecoratedBox(decoration: background, child: view);
      }
      // The title font as the themed subtree's ambient font:
      // template texts specify colour/size/weight but no family,
      // so they inherit this; the library's caption widgets set
      // the same family explicitly through the hook.
      final String? fontFamily = effectiveTitleFontFamily(
        params.titleFontFamily,
      );
      if (fontFamily != null) {
        view = DefaultTextStyle(
          style: DefaultTextStyle.of(context).style
              .copyWith(fontFamily: fontFamily),
          child: view,
        );
      }
    }
    // A bad RFW theme throwing inside RemoteWidget must not
    // take the recovery entry with it: the guard swaps to the
    // same 恢复默认主题 affordance the load-failure path shows,
    // independent of the theme subtree. resetKey re-arms when
    // the theme changes.
    return GuardedScope(
      // Re-arm on a new epoch or a new theme, so a latched
      // failure never outlives the switch that caused it.
      resetKey: (widget.epoch, widget.themeId),
      // A template throw during the switch (data still landing)
      // must not flash 主题加载失败; only a subtree that still
      // throws after the grace retry shows the recovery entry.
      failureDelay: const Duration(milliseconds: 900),
      fallback: (BuildContext context) => Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: <Widget>[
            const Text('主题加载失败'),
            const SizedBox(height: 12),
            TextButton(
              onPressed: () => setHomeThemeId(''),
              child: const Text('恢复默认主题'),
            ),
          ],
        ),
      ),
      child: view,
    );
  }
}

/// One per-category section row of the immersive-home theme:
/// the tab it came from (全部> switches to it, poster taps open
/// detail under its site key) and its first-page posters.
class _HomeSection {
  const _HomeSection({
    required this.tabIndex,
    required this.typeId,
    required this.title,
    required this.siteKey,
    required this.items,
  });

  final int tabIndex;
  final String typeId;
  final String title;
  final String siteKey;
  final List<B11TabVideoItem> items;
}

/// Immersive poster image with the host-resolved request headers
/// and one fallback-URL retry — the same contract PicImage uses
/// everywhere else. Bare Image.network(picUrl) dropped the
/// Referer/Cookie/UA many sites require, so hero and section
/// posters failed into blank colour boxes.
class _ImmersivePic extends StatelessWidget {
  const _ImmersivePic({
    required this.picUrl,
    required this.fallbackPicUrl,
    required this.picReferer,
    required this.picCookie,
    required this.picUserAgent,
    required this.picExtraHeadersJson,
    required this.placeholderColor,
    required this.placeholderText,
  });

  final String picUrl;
  final String fallbackPicUrl;
  final String picReferer;
  final String picCookie;
  final String picUserAgent;
  final String picExtraHeadersJson;
  final int placeholderColor;
  final String placeholderText;

  @override
  Widget build(BuildContext context) {
    // Through PosterLoader like every other surface: disk/memory
    // cache, priority concurrency, cancellation, and — the big
    // one here — decode at display size. The old bare
    // Image.network decoded every hero/section poster at its
    // original resolution, thrashing ImageCache into re-downloads.
    return PosterImage(
      url: picUrl,
      fallbackUrl: fallbackPicUrl,
      headers: posterHeaders(
        referer: picReferer,
        cookie: picCookie,
        userAgent: picUserAgent,
        extraHeadersJson: picExtraHeadersJson,
      ),
      placeholder: ColoredBox(
        color: Color(placeholderColor),
        child: Center(
          child: Text(
            placeholderText,
            style: const TextStyle(color: Colors.white, fontSize: 32),
          ),
        ),
      ),
    );
  }
}
