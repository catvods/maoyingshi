import 'dart:async' show Timer, unawaited;
import 'dart:io' show File;
import 'dart:math' as math;
import 'dart:ui' show ImageFilter, Offset, PointerDeviceKind;

import 'package:flutter/foundation.dart' show ValueListenable, ValueNotifier;
import 'package:flutter/gestures.dart'
    show Velocity, VelocityTracker, kTouchSlop;
import 'package:flutter/services.dart' show SystemUiOverlayStyle;
import 'package:material_ui/material_ui.dart';

import 'pigeon/b11_home_messages.g.dart';
import 'ui_glass.dart';
import 'vodplus_menus.dart';
import 'ui_style.dart';
import 'pigeon/b8_category_messages.g.dart';
import 'pigeon/c1_messages.g.dart';

import 'b12_home_block_a.dart';
import 'b13_home_block_b.dart';
import 'home_theme.dart';
import 'merged_theme.dart';
import 'poster_shape.dart';
import 'title_font_loader.dart';
import 'shell_glass_bar.dart' show shellBarFolded;
import 'theme_condition_rules.dart';
import 'themed_home.dart';
import 'widgets/pic_image.dart';
import 'widgets/vod_card.dart';

/// B8 B11: Flutter version of the mobile home shell (HomeActivity +
/// VodFragment top bar / tabs / bottom bar) with the inline video grid
/// for the selected tab (b8-home-grid).
///
/// Scope is the shell plus the tab grid: the top bar (logo / title /
/// search pill / overflow menu), the category tabs, the glass bottom
/// bar, and the grid itself (same list the B8 category screen shows for
/// the tab, same card look, load-more on scroll). The AppBar blocks
/// below the search pill are the B12 widgets (banner + continue
/// watching, flag-gated) and the B13 placeholder (JS widget blocks).
/// All strings, computed values and glass parameters come from the host
/// (B11HostApi.getHomeShell / getTabVideos), so this page renders
/// exactly what the native home shows, in the current locale.
///
/// Cross-screen navigation always goes through the host (plan §4.4):
/// history / keep / settings / category open via host calls, and grid
/// card taps open detail through the B8 host chain
/// (B8HostApi.openCategoryItem, same call the B8 page makes); the
/// native home underneath stays alive while this screen is on top
/// (back lands on the native home — one extra back press to exit).
///
/// Refresh: Dart cannot subscribe to the native EventBus, so this page
/// re-fetches on first load and on every resume (C1/C2 pattern), which
/// covers returning from playback and from other screens. A native
/// dialog produces no lifecycle event, so state changed by a dialog
/// (site switch, sync) is picked up by the explicit refetch after the
/// awaited dialog call, not by resume. The grid reloads page 1 whenever
/// the shell reloads (load epoch) or the selected tab changes.
///
/// Deliberate deviations from native (see docs/b8-b11-home.md and
/// docs/b8-home-glass.md): the glass bar is a layered-filter
/// approximation of the native Kyant backdrop stack (blur + lens
/// magnification + color-control washes + highlight/fringe; no true
/// per-pixel lens or channel-split dispersion — see
/// docs/b8-home-glass-v2.md); the logo is a
/// Material icon, not the ic_logo drawable; the title uses single-line
/// ellipsis instead of marquee; the pinned tab bar paints the host
/// wallpaper color opaque once content scrolls under it, where native
/// keeps it transparent (native offsets the scrolling view below the
/// AppBar, so nothing ever paints under the tab bar — see
/// docs/b8-home-sticky-tabs.md); the sync-dialog-close refresh is still
/// resume-only; video/gif wallpapers show their static frame-0
/// snapshot, without motion.
class B11HomePage extends StatefulWidget {
  const B11HomePage({super.key});

  @override
  State<B11HomePage> createState() => _B11HomePageState();
}

class _B11HomePageState extends State<B11HomePage>
    with WidgetsBindingObserver, SingleTickerProviderStateMixin {
  final B11HostApi _b11Api = B11HostApi();
  final C1HostApi _c1Api = C1HostApi();

  /// B8 b8-home-sticky-tabs: the one scroll controller for the whole
  /// home (CustomScrollView). Shared with the tab grid so its
  /// load-more trigger reads the same scroll position the user sees;
  /// owned here, never disposed by the grid.
  final ScrollController _scrollController = ScrollController();

  B11HomeScreen? _screen;
  String? _error;
  int _selectedTab = 0;

  /// B8 B12: shell load generation, passed to the B12 block widgets so
  /// they reload on resume / site switch but not on tab switches (a
  /// tab switch rebuilds this page without changing the epoch, and the
  /// banner must not reset to page 0).
  int _homeLoadEpoch = 0;
  bool _switchingSite = false;

  /// _load generation: a newer load (resume / site switch) supersedes
  /// any in-flight one, whose late result must be discarded instead
  /// of overwriting the newer shell.
  int _loadSerial = 0;

  /// errorToast already shown for the current snapshot (shown once).
  String _shownToast = '';

  /// B8 b8-home-fabs: CustomFabBehavior mirror. _fabTopVisible tracks
  /// the top FAB (shown once the user scrolls down, hidden on scroll
  /// back up); _fabsScrolledAway tracks the browse/link FAB (hidden
  /// while scrolling down, shown on scroll back up). Both reset on
  /// tab switch (native setFabVisible on page change) and on top-tap.
  bool _fabTopVisible = false;
  bool _fabsScrolledAway = false;
  double _lastScrollPixels = 0;

  /// B8 b8-home-fabs: filter generation for the tab grid, bumped when
  /// the native TypeFilterDialog applies a filter, so the grid
  /// reloads page 1 with the host-side overrides without resetting
  /// the B12/B13 blocks (a shell epoch bump would reset the banner).
  int _filterEpoch = 0;

  /// B8 b8-home-fabs: TypeFilterDialog live-selection polling (B19/B20
  /// pattern). The timer runs only while the dialog's @async call is
  /// pending; _appliedTypeFilterVersion is the last state version
  /// applied to the tab/grid (host resets it to 0 on open).
  Timer? _typeFilterPollTimer;

  /// Re-evaluates time/weekday condition rules while the home
  /// stays open across an hour boundary (a 22:00 rule otherwise
  /// only fires on the next rebuild/reload).
  Timer? _ruleClockTimer;
  bool _typeFilterPolling = false;
  int _appliedTypeFilterVersion = 0;

  /// True while the fallback close is already scheduled (one shot per
  /// snapshot, so a hk:// / WebHome site does not close twice).
  bool _fallbackClosing = false;

  /// Grid-area tab swipe (native ViewPager semantics via the Lab
  /// GroupSwipeListener port, see docs/b8-home-swipe-fix.md): a
  /// Listener observes pointer events without entering the gesture
  /// arena, so vertical scrolling, the banner/row horizontal scrolls
  /// and card taps are unaffected by construction. The drag offset
  /// lives in a ValueNotifier, so pointer moves never call setState
  /// or rebuild the grid — only the _SwipeTranslate wrappers rebuild.
  final ValueNotifier<double> _swipeOffset = ValueNotifier<double>(0);
  late final AnimationController _settleController;
  final Tween<double> _swipeTween = Tween<double>(begin: 0.0, end: 0.0);
  late final Animation<double> _settleAnimation;
  int? _swipePointer;
  Offset? _swipeDownPosition;
  VelocityTracker? _swipeTracker;
  double _swipeBaseX = 0;
  bool _swipeHorizontal = false;
  bool _swipeVertical = false;
  int _swipeFlingDelta = 0;

  /// Tab index the swipe offset is synced to: a tab change from any
  /// path other than the swipe settle (chip tap, dialog, snapshot
  /// clamp) drops a stale offset in build(), mirroring native
  /// render() zeroing translationX on content swap (Lab D4).
  int _swipeTab = 0;

  /// Pinned tab bar key: swipe gating measures the bar's screen rect
  /// (drags starting above its bottom edge are header/chips drags,
  /// never grid swipes).
  final GlobalKey _tabBarKey = GlobalKey();

  /// Zero-height markers bracketing the poster-wall sliver, so the
  /// tab-swipe gate measures the grid's actual on-screen range
  /// wherever a 自定义结构 puts it (above the category bar, below
  /// other sections, or with the bar switched off entirely).
  final GlobalKey _gridTopKey = GlobalKey();
  final GlobalKey _gridBottomKey = GlobalKey();

  /// Per-tab scroll positions, keyed by tab identity (typeId +
  /// typeJson, the grid's own reload identity): native kept one
  /// TypeFragment scroll position per pager page. Identity keys
  /// survive resume and tab reorder, and never restore a stale
  /// offset across a site switch.
  final Map<String, double> _tabScrollOffsets = {};

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _scrollController.addListener(_onFabScroll);
    _settleController = AnimationController(vsync: this);
    _settleAnimation = _swipeTween.animate(
      CurvedAnimation(
        parent: _settleController,
        curve: Curves.decelerate,
      ),
    );
    _settleAnimation.addListener(() {
      _swipeOffset.value = _settleAnimation.value;
    });
    homeThemeId.addListener(_onHomeThemeChanged);
    themeRules.addListener(_onHomeThemeChanged);
    unawaited(loadThemeRules());
    _ruleClockTimer = Timer.periodic(const Duration(minutes: 1), (_) {
      if (!mounted) return;
      final bool timeBound = themeRules.value.any(
          (ThemeConditionRule r) =>
              r.enabled && (r.startHour >= 0 || r.weekdays.isNotEmpty));
      if (timeBound) setState(() {});
    });
    // A 自定义结构 record renders on this built-in home: applying,
    // editing or deleting it changes the sections without
    // homeThemeId ever moving off ''.
    mergedThemeId.addListener(_onHomeThemeChanged);
    mergedUserThemes.addListener(_onHomeThemeChanged);
    _ensureCustomTitleFont();
    _load();
  }

  /// A home theme was picked in the theme library: swap the body
  /// between the built-in home and the RFW themed home.
  void _onHomeThemeChanged() {
    _ensureCustomTitleFont();
    if (mounted) setState(() {});
  }

  /// Registers the custom structure's title font (serif/wenkai
  /// live in the fonts module) so the site title can use it;
  /// repaints once it lands. No-op for sans/mono/no custom theme.
  void _ensureCustomTitleFont() {
    // Runs from initState and theme-change listeners: a stored
    // record/font failure here must never break home entry.
    try {
      final String? titleFont = activeHomeRecordParams()?.titleFont;
      final String? family = switch (titleFont) {
        'serif' => 'NotoSerifSC',
        'wenkai' => 'LXGWWenKaiLite',
        _ => (titleFont?.startsWith('userfont-') ?? false)
            ? titleFont
            : null,
      };
      if (family == null) return;
      unawaited(ensureTitleFontLoaded(family).then((_) {
        if (mounted) setState(() {});
      }).catchError((Object _) {}));
    } catch (_) {
      // Title falls back to the system font.
    }
  }

  @override
  void dispose() {
    homeThemeId.removeListener(_onHomeThemeChanged);
    themeRules.removeListener(_onHomeThemeChanged);
    _ruleClockTimer?.cancel();
    mergedThemeId.removeListener(_onHomeThemeChanged);
    mergedUserThemes.removeListener(_onHomeThemeChanged);
    _typeFilterPollTimer?.cancel();
    _settleController.dispose();
    _swipeOffset.dispose();
    _scrollController.removeListener(_onFabScroll);
    WidgetsBinding.instance.removeObserver(this);
    _scrollController.dispose();
    super.dispose();
  }

  /// CustomFabBehavior, on the unified scroll controller: scrolling
  /// down (pixels increase, native dyConsumed > 0) shows the top FAB
  /// and hides browse/link; scrolling back up hides top and re-shows
  /// browse/link. No scroll events fire when the content cannot
  /// scroll, so the FABs stay in their rest state.
  void _onFabScroll() {
    if (!_scrollController.hasClients) return;
    final double pixels = _scrollController.position.pixels;
    final double delta = pixels - _lastScrollPixels;
    _lastScrollPixels = pixels;
    if (delta == 0) return;
    final bool topVisible = delta > 0;
    final bool scrolledAway = delta > 0;
    if (topVisible != _fabTopVisible ||
        scrolledAway != _fabsScrolledAway) {
      setState(() {
        _fabTopVisible = topVisible;
        _fabsScrolledAway = scrolledAway;
      });
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) _load();
  }

  Future<void> _load() async {
    _fallbackClosing = false;
    final int serial = ++_loadSerial;
    // 渐进切换：shell 阶段先给进度反馈，不再零反馈干等；
    // shell 一到立即换站名+分类，横幅/网格各自先到先显。
    if (_screen != null && mounted) {
      setState(() => _switchingSite = true);
    }
    try {
      final B11HomeScreen screen = await _b11Api.getHomeShell();
      if (!mounted || serial != _loadSerial) return;
      // 首页切换加速/失败保留：新站源加载失败（无 tabs 带错误）时
      // 保留当前首页数据并提示，不白屏；旧请求结果由 serial 守卫丢弃。
      if (screen.tabs.isEmpty &&
          screen.errorToast.isNotEmpty &&
          _screen != null &&
          _screen!.tabs.isNotEmpty) {
        setState(() => _switchingSite = false);
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text(screen.errorToast)),
        );
        return;
      }
      // The wallpaper file path never changes when the wallpaper
      // does (the host renders/downloads to fixed file names), and
      // FileImage caches by path alone — without an evict the home
      // keeps drawing the previously decoded wallpaper until the
      // process dies, so wallpaper changes never showed up.
      if (screen.wallpaperPath.isNotEmpty) {
        await FileImage(File(screen.wallpaperPath)).evict();
      }
      if (!mounted || serial != _loadSerial) return;
      // 不再原子预载串行等横幅+网格齐了才换页（慢站整页卡住）：
      // shell 立即上屏，横幅 _loadBanner 与网格 _loadPage 并行
      // 先到先显，网格忙时显示骨架而非旧站列表/空态。
      setState(() {
        _screen = screen;
        _error = null;
        _switchingSite = false;
        _homeLoadEpoch++;
        // The home page is rebuilt from scratch after a /category
        // round trip (host _showRoute drops the whole stack), so the
        // in-State selection is gone: restore the tab the user left
        // by its identity key (see home_theme.dart). A miss means
        // the tabs changed under it (site switch) — start at the
        // first tab, like upstream's new adapter resetting its
        // ViewPager to position 0.
        final String remembered = rememberedHomeTabKey;
        if (remembered.isNotEmpty) {
          final int found = screen.tabs.indexWhere((B11HomeTab tab) =>
              homeTabKey(tab.typeId, tab.typeJson) == remembered);
          if (found >= 0) {
            _selectedTab = found;
          } else {
            _selectedTab = 0;
            forgetHomeTabKey();
          }
        }
        if (_selectedTab < 0 || _selectedTab >= screen.tabs.length) {
          _selectedTab = 0;
        }
      });
      _maybeShowToast(screen);
      _maybeCloseForFallback(screen);
    } catch (e) {
      if (!mounted || serial != _loadSerial) return;
      setState(() {
        _error = '$e';
        _switchingSite = false;
      });
    }
  }

  void _maybeShowToast(B11HomeScreen screen) {
    if (screen.errorToast.isEmpty || screen.errorToast == _shownToast) {
      return;
    }
    _shownToast = screen.errorToast;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(screen.errorToast)),
    );
  }

  /// hk:// miniapp sites and WebHome-themed sites stay native (plan
  /// §4.4). hk:// closes this screen (the native miniapp page takes
  /// over, and hk wins when a site is both, like native loadHome);
  /// WebHome opens the minimal native fallback shell
  /// (WebHomeShellActivity, delete-native plan §6 R1 / §7 D6) on top
  /// of this screen, and backing out of the shell lands back here.
  /// The host refuses to reopen the shell for a site the user already
  /// backed out of, so the resume reload cannot loop it open.
  void _maybeCloseForFallback(B11HomeScreen screen) {
    if (_fallbackClosing || (!screen.isHkHome && !screen.isWebHome)) {
      return;
    }
    _fallbackClosing = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _openFallback(screen);
    });
  }

  Future<void> _openFallback(B11HomeScreen screen) async {
    if (screen.isHkHome) {
      await _c1Api.closeScreen();
    } else {
      try {
        await _b11Api.openWebHomeShell();
      } catch (_) {
        // The shell failed to open; the home grid stays as-is.
      }
    }
  }

  Future<void> _close() async {
    await _c1Api.closeScreen();
  }

  Future<void> _openSiteDialog() async {
    try {
      final bool changed = await _b11Api.openSiteDialog();
      if (changed && mounted) _load();
    } catch (_) {
      // The dialog failed to open; the home stays as-is.
    }
  }

  Future<void> _reloadConfig() async {
    try {
      await _b11Api.reloadConfig();
      if (mounted) _load();
    } catch (_) {
      // The reload failed; the home stays as-is.
    }
  }

  /// browse FAB: open the native TypeFilterDialog. While its @async
  /// call is pending, poll the live selection (B19/B20 pattern) so
  /// type taps switch the tab and filter picks reload the grid
  /// without closing the panel, like native. The dismiss completion
  /// applies the final state, so a missed poll cannot lose it.
  Future<void> _openTypeFilterDialog() async {
    final B11HomeScreen? screen = _screen;
    if (screen == null || screen.tabs.isEmpty) return;
    _appliedTypeFilterVersion = 0;
    _typeFilterPollTimer?.cancel();
    _typeFilterPollTimer = Timer.periodic(
      const Duration(milliseconds: 300),
      (_) => _pollTypeFilterState(),
    );
    try {
      final B11TypeFilterState state =
          await _b11Api.openTypeFilterDialog(_selectedTab);
      if (!mounted) return;
      if (state.version != _appliedTypeFilterVersion) {
        _applyTypeFilterState(state);
      }
    } catch (_) {
      // The dialog failed to open; the home stays as-is.
    } finally {
      _typeFilterPollTimer?.cancel();
      _typeFilterPollTimer = null;
    }
  }

  /// One live-selection poll: apply the state when the host version
  /// moved since the last applied one. Guarded against overlap (a
  /// slow poll must not interleave with the next tick).
  Future<void> _pollTypeFilterState() async {
    if (_typeFilterPolling) return;
    _typeFilterPolling = true;
    try {
      final B11TypeFilterState state = await _b11Api.getTypeFilterState();
      if (!mounted || !state.dialogOpen) return;
      if (state.version != _appliedTypeFilterVersion) {
        _appliedTypeFilterVersion = state.version;
        _applyTypeFilterState(state);
      }
    } catch (_) {
      // Polling stops on channel error; the dismiss completion is
      // the backstop for the final selection.
      _typeFilterPollTimer?.cancel();
      _typeFilterPollTimer = null;
    } finally {
      _typeFilterPolling = false;
    }
  }

  /// Offset-map key for a tab: the grid's own reload identity, so a
  /// stored position follows the tab across snapshots and never
  /// collides with another site's same-numbered tab.
  String _tabScrollKey(B11HomeTab tab) =>
      homeTabKey(tab.typeId, tab.typeJson);

  /// Switches the selected tab, preserving per-tab scroll positions
  /// (native: one TypeFragment scroll position per pager page) and
  /// resetting the FAB flags exactly as a chip tap does (native
  /// setFabVisible on page change: top hides, browse/link re-show).
  /// The single switch path for chip taps, the grid swipe settle and
  /// the type-filter dialog, so all three behave identically apart
  /// from the swipe's slide-in. A switch to the already-selected tab
  /// still resets the FAB flags, as a chip tap does today, but stores
  /// and restores nothing.
  void _switchTab(int index) {
    final B11HomeScreen? screen = _screen;
    if (screen == null || screen.tabs.isEmpty) return;
    int target = index;
    if (target < 0) target = 0;
    if (target > screen.tabs.length - 1) target = screen.tabs.length - 1;
    final int previous = _selectedTab;
    final bool changed = target != previous;
    if (changed &&
        previous >= 0 &&
        previous < screen.tabs.length &&
        _scrollController.hasClients) {
      _tabScrollOffsets[_tabScrollKey(screen.tabs[previous])] =
          _scrollController.position.pixels;
    }
    setState(() {
      _selectedTab = target;
      _fabTopVisible = false;
      _fabsScrolledAway = false;
    });
    // Remember the selection across home rebuilds (return from
    // /category rebuilds this page; see home_theme.dart).
    rememberHomeTabKey(
        homeTabKey(screen.tabs[target].typeId, screen.tabs[target].typeJson));
    if (!changed) return;
    final double? restore =
        _tabScrollOffsets[_tabScrollKey(screen.tabs[target])];
    // No stored offset (first visit to this tab): leave the shared
    // controller alone, exactly as a chip tap does today.
    if (restore == null) return;
    // Restore after the switch rebuild: the grid's page-1 load for
    // the new tab is already in flight (_busy), so its load-more
    // check cannot fire from this jump (see _TabVideoGridState
    // ._onScroll). The jump fires _onFabScroll, so the switch's FAB
    // reset is re-applied in the same callback, before the next
    // frame renders.
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || !_scrollController.hasClients) return;
      final double clamped =
          restore.clamp(0.0, _scrollController.position.maxScrollExtent);
      _scrollController.jumpTo(clamped);
      if (_fabTopVisible || _fabsScrolledAway) {
        setState(() {
          _fabTopVisible = false;
          _fabsScrolledAway = false;
        });
      }
    });
  }

  /// Apply a dialog selection: switch to the picked tab and reload
  /// the grid with the host-side filter overrides (filter epoch bump;
  /// the B12/B13 blocks keep their epoch). FAB scroll state resets,
  /// like native setFabVisible on page change.
  void _applyTypeFilterState(B11TypeFilterState state) {
    final B11HomeScreen? screen = _screen;
    if (screen == null || screen.tabs.isEmpty) return;
    _switchTab(state.selectedTabIndex);
    setState(() => _filterEpoch++);
  }

  /// link FAB: open the native LinkDialog (paste-a-link play). The
  /// dialog plays directly, so nothing comes back.
  Future<void> _openLinkDialog() async {
    try {
      await _b11Api.openLinkDialog();
    } catch (_) {
      // The dialog failed to open; the home stays as-is.
    }
  }

  /// top FAB: native onTop — scroll to the top, hide top, re-show
  /// browse/link. The scroll events fired by the animation already
  /// drive the FAB states; the explicit setState mirrors native's
  /// explicit visibility sets after scrollToTop.
  Future<void> _onTopFab() async {
    if (_scrollController.hasClients) {
      await _scrollController.animateTo(
        0,
        duration: const Duration(milliseconds: 300),
        curve: Curves.easeOut,
      );
    }
    if (!mounted) return;
    setState(() {
      _fabTopVisible = false;
      _fabsScrolledAway = false;
    });
  }

  Future<void> _onMenuItem(B11MenuItem item) async {
    if (item.id == 'refresh') {
      _load();
      return;
    }
    try {
      await _b11Api.openMenuItem(item.id);
    } catch (_) {
      // The host action failed; the home stays as-is.
    }
  }

  // ----------------------------------------------------------------
  // Grid-area tab swipe (native ViewPager + LabActivity
  // GroupSwipeListener semantics, see docs/b8-home-swipe-fix.md)
  // ----------------------------------------------------------------

  /// Whether a tab exists in the swipe direction (+1 next, -1
  /// previous); native LabActivity.hasGroup, indexed directly.
  bool _hasTab(int delta) {
    final B11HomeScreen? screen = _screen;
    if (screen == null) return false;
    final int next = _selectedTab + delta;
    return next >= 0 && next < screen.tabs.length;
  }

  /// Grid-area gating: only drags starting on the poster wall
  /// itself may switch tabs (see the marker measurement below).
  bool _swipeStartsInGrid(Offset position) {
    double? markerY(GlobalKey key) {
      final RenderObject? renderObject =
          key.currentContext?.findRenderObject();
      final RenderBox? box =
          renderObject is RenderBox ? renderObject : null;
      if (box == null || !box.hasSize) return null;
      return box.localToGlobal(Offset.zero).dy;
    }

    // The grid's measured range decides, not the category bar's
    // position: a 自定义结构 may put the poster wall above the
    // bar (drags on it were rejected), put other sections between
    // bar and grid (drags on those switched tabs), switch the bar
    // off (no swipe at all) or switch the grid off (drags below
    // the bar still switched). No markers = no grid = no swipe.
    final double? gridTop = markerY(_gridTopKey);
    final double? gridBottom = markerY(_gridBottomKey);
    // A marker far outside the viewport+cache is not built: a
    // missing bottom marker with the top on screen means the wall
    // extends well below (and vice versa), so only a present
    // marker bounds the range. Both missing = the grid section is
    // off or nowhere near the screen.
    if (gridTop == null && gridBottom == null) return false;
    if (gridTop != null && position.dy < gridTop) return false;
    if (gridBottom != null && position.dy > gridBottom) return false;
    // The pinned category bar can overlap the grid while scrolled;
    // a drag starting on the chips themselves is a chip drag.
    final RenderObject? tabRender =
        _tabBarKey.currentContext?.findRenderObject();
    final RenderBox? tabBox = tabRender is RenderBox ? tabRender : null;
    if (tabBox != null && tabBox.hasSize) {
      final double barTop = tabBox.localToGlobal(Offset.zero).dy;
      if (position.dy >= barTop &&
          position.dy < barTop + tabBox.size.height) {
        return false;
      }
    }
    return true;
  }

  void _onSwipePointerDown(PointerDownEvent event) {
    // Track the first pointer only; a second finger never disturbs
    // the drag in progress.
    if (_swipePointer != null) return;
    if (!_swipeStartsInGrid(event.position)) return;
    _swipePointer = event.pointer;
    // A new gesture interrupts a running settle animation and
    // continues from the current offset, without a jump (native
    // onDown: animate().cancel() + swipeDragBaseX).
    _settleController.stop();
    _swipeBaseX = _swipeOffset.value;
    _swipeDownPosition = event.position;
    _swipeHorizontal = false;
    _swipeVertical = false;
    _swipeFlingDelta = 0;
    _swipeTracker = VelocityTracker.withKind(PointerDeviceKind.touch)
      ..addPosition(event.timeStamp, event.position);
  }

  void _onSwipePointerMove(PointerMoveEvent event) {
    final Offset? down = _swipeDownPosition;
    if (event.pointer != _swipePointer || down == null) return;
    _swipeTracker?.addPosition(event.timeStamp, event.position);
    if (_swipeVertical) return;
    final Offset delta = event.position - down;
    if (!_swipeHorizontal) {
      // Direction lock on the first significant move (native
      // onScroll): horizontal wins only if |dx| > slop and
      // |dx| > |dy|; otherwise vertical locks and the drag is left
      // to the scroll view.
      if (delta.dx.abs() > kTouchSlop &&
          delta.dx.abs() > delta.dy.abs()) {
        _swipeHorizontal = true;
      } else if (delta.dy.abs() > kTouchSlop &&
          delta.dy.abs() > delta.dx.abs()) {
        _swipeVertical = true;
        return;
      } else {
        return;
      }
    }
    // Follow the finger; at the ends (no tab in that direction)
    // the 0.35 resistance hints at the end without crossing it.
    // The offset is clamped to one screen width, as native does.
    final double width = MediaQuery.sizeOf(context).width;
    final double raw = _swipeBaseX + delta.dx;
    double tx = raw;
    if ((raw < 0 && !_hasTab(1)) || (raw > 0 && !_hasTab(-1))) {
      tx = _swipeBaseX + (raw - _swipeBaseX) * 0.35;
    }
    _swipeOffset.value = tx.clamp(-width, width);
  }

  void _onSwipePointerUp(PointerUpEvent event) {
    final Offset? down = _swipeDownPosition;
    if (event.pointer != _swipePointer || down == null) return;
    _swipePointer = null;
    _swipeDownPosition = null;
    // Fling (native onFling): recorded, direction from the total
    // displacement sign, settled on release together with the
    // displacement fallback. Requires a fast horizontal-dominant
    // release and at least 50dp of travel.
    final VelocityTracker? tracker = _swipeTracker;
    _swipeTracker = null;
    if (tracker != null) {
      final Velocity velocity = tracker.getVelocity();
      final double vx = velocity.pixelsPerSecond.dx;
      final double vy = velocity.pixelsPerSecond.dy;
      final double dx = event.position.dx - down.dx;
      if (vx.abs() > 500 && vx.abs() > vy.abs() && dx.abs() > 50) {
        _swipeFlingDelta = dx < 0 ? 1 : -1;
      }
    }
    _settleSwipe();
  }

  void _onSwipePointerCancel(PointerCancelEvent event) {
    if (event.pointer != _swipePointer) return;
    _swipePointer = null;
    _swipeDownPosition = null;
    _swipeTracker = null;
    _swipeFlingDelta = 0;
    _bounceSwipeBack();
  }

  /// Release settlement (native settleSwipe): fling first, else the
  /// displacement over max(120dp, 1/4 screen width). Over threshold
  /// the new tab slides in once (~220ms) from the gesture
  /// direction; otherwise it bounces back (~180ms). A switch during
  /// a grid load queues exactly as a chip tap does (the grid's
  /// serial guard: pending reload), so no special handling here.
  void _settleSwipe() {
    int delta = _swipeFlingDelta;
    _swipeFlingDelta = 0;
    if (delta == 0 && _swipeHorizontal) {
      final double tx = _swipeOffset.value;
      final double threshold =
          math.max(120.0, MediaQuery.sizeOf(context).width / 4);
      if (tx < -threshold) {
        delta = 1;
      } else if (tx > threshold) {
        delta = -1;
      }
    }
    if (delta == 0 || !_hasTab(delta)) {
      _bounceSwipeBack();
      return;
    }
    final double width = MediaQuery.sizeOf(context).width;
    final double enterX = delta > 0 ? width : -width;
    _switchTab(_selectedTab + delta);
    _swipeTab = _selectedTab;
    _animateSwipeOffset(
      0,
      const Duration(milliseconds: 220),
      from: enterX,
    );
  }

  void _bounceSwipeBack() {
    _swipeFlingDelta = 0;
    _animateSwipeOffset(0, const Duration(milliseconds: 180));
  }

  void _animateSwipeOffset(
    double target,
    Duration duration, {
    double? from,
  }) {
    _settleController.stop();
    final double start = from ?? _swipeOffset.value;
    _swipeOffset.value = start;
    _swipeTween.begin = start;
    _swipeTween.end = target;
    _settleController.duration = duration;
    _settleController.forward(from: 0);
  }

  @override
  Widget build(BuildContext context) {
    final B11HomeScreen? screen = _screen;
    // A tab change from any path other than the swipe settle (chip
    // tap, dialog, snapshot clamp) drops a stale drag offset,
    // mirroring native render() zeroing translationX on content
    // swap. The settle path syncs _swipeTab before the rebuild, so
    // the slide-in is unaffected. The offset reset is deferred to
    // post-frame: writing the notifier here notified the mounted
    // _SwipeTranslate builders synchronously inside build, and
    // their setState-during-build is a FlutterError whenever the
    // offset was non-zero (chip tap mid slide-in, dialog apply
    // after an interrupted settle).
    if (_swipeTab != _selectedTab) {
      _swipeTab = _selectedTab;
      _settleController.stop();
      if (_swipeOffset.value != 0) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (mounted && _swipeTab == _selectedTab) {
            _swipeOffset.value = 0;
          }
        });
      }
    }
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (bool didPop, Object? result) async {
        if (didPop) return;
        await _close();
      },
      child: Scaffold(
        // Transparent once the shell has loaded so the wallpaper shows
        // through; the loading/error state keeps the default surface.
        backgroundColor: screen == null ? null : Colors.transparent,
        body: screen == null
            ? SafeArea(child: _buildLoadingOrError())
            : Stack(children: [
                _fineScaled(context, _buildHomeStack(screen)),
                if (_switchingSite)
                  const Positioned(
                    top: 0,
                    left: 0,
                    right: 0,
                    child: LinearProgressIndicator(minHeight: 2),
                  ),
              ]),
      ),
    );
  }

  /// Applies the live theme's 首页字号 fine-tune as a text scaler
  /// multiplier over the system one (stock 1.0 = untouched).
  Widget _fineScaled(BuildContext context, Widget child) {
    // A NaN/out-of-range stored fine-tune must not reach
    // TextScaler.linear (NaN scale is a layout error everywhere).
    final double rawScale = themeFineTune.value.fontScale;
    final double scale =
        rawScale.isFinite ? rawScale.clamp(0.85, 1.3).toDouble() : 1.0;
    if (scale == 1.0) return child;
    final MediaQueryData mq = MediaQuery.of(context);
    return MediaQuery(
      data: mq.copyWith(
        textScaler: TextScaler.linear(
            mq.textScaler.scale(1.0) * scale),
      ),
      child: child,
    );
  }

  /// Home layers (b8-home-glass): the full-screen wallpaper at the
  /// bottom (native: CustomWallView as child 0 of android.R.id.content,
  /// behind all content) and the content column inside the safe
  /// area. The floating glass bottom bar is NOT part of this stack
  /// anymore: it lives at the app shell (shell_glass_bar.dart), so
  /// it stays resident across top-level page switches.
  Widget _buildHomeStack(B11HomeScreen screen) {
    // A ported PeekPro home theme replaces the whole built-in body
    // (its layouts carry their own headers and backgrounds); hk and
    // WebHome shells keep the built-in home, like the host diversion.
    final Size viewSize = MediaQuery.sizeOf(context);
    final String effectiveThemeId = effectiveHomeThemeId(ThemeRuleContext(
      config: screen.configName,
      site: screen.siteName,
      category: screen.tabs.isEmpty
          ? ''
          : screen.tabs[_selectedTab.clamp(0, screen.tabs.length - 1)]
              .typeName,
      landscape: viewSize.width > viewSize.height,
      width: viewSize.width,
      dark: screen.darkMode,
    ));
    final bool themed = effectiveThemeId.isNotEmpty &&
        !screen.isHkHome &&
        !screen.isWebHome;
    // Edge-to-edge host: the wallpaper (or, for a themed home, the
    // window background in the themed surface colour) shows under
    // the transparent system bars, so the bar icons follow that
    // background — onWallpaper for the built-in home, the scheme
    // surface for a themed one — not the scaffold colour the shell
    // fallback in main.dart keys off.
    return AnnotatedRegion<SystemUiOverlayStyle>(
      value: overlayStyleForBackground(
        themed
            ? Theme.of(context).colorScheme.surface
            // onWallpaper is the foreground paired with the wall:
            // a light foreground means a dark wall behind the bars.
            : (ThemeData.estimateBrightnessForColor(
                        uiConfig.value.onWallpaper) ==
                    Brightness.light
                ? Colors.black
                : Colors.white),
      ),
      child: Stack(
      children: [
        if (!themed)
          Positioned.fill(
            child: _WallpaperBackground(screen: screen),
          ),
        SafeArea(
          child: themed
              ? ThemedHomeView(
                  key: ValueKey<String>('themed-$effectiveThemeId'),
                  screen: screen,
                  themeId: effectiveThemeId,
                  epoch: _homeLoadEpoch,
                  onReloadRequest: _load,
                )
              : _buildHome(screen),
        ),
        // B8 b8-home-fabs: the three floating action buttons, anchored
        // like native (fragment_vod.xml: 16dp margin from the pager's
        // end|bottom anchor; the pager ends 56dp above the window
        // bottom — see _pagerBottom). Only one is ever visible; the
        // overlay itself is zero-size when all three are hidden.
        // Themed homes carry their own tool buttons, so no FABs.
        if (!themed)
          ValueListenableBuilder<bool>(
            valueListenable: shellBarFolded,
            builder: (BuildContext context, bool folded, Widget? child) {
              // Folded (upstream 95fa1b42bb setTopFabFolded): the
              // back-to-top FAB sits directly above the fold-restore
              // button in the same column — 16dp bottom margin +
              // 56dp button + 12dp gap = 84dp — instead of beside
              // it; the bar coming back returns it to its usual
              // spot. Only the top FAB moves; browse/link keep the
              // usual anchor. 260ms decelerate, in step with the
              // bar's horizontal stow (upstream 926aa14952
              // setTopFabFolded duration sync).
              final bool topFolded = folded && _fabTopVisible;
              return AnimatedPositioned(
                duration: const Duration(milliseconds: 260),
                curve: Curves.decelerate,
                right: _fabMargin,
                // +26: the shell-resident glass bar floats higher
                // than the native bottom navigation the pager anchor
                // was measured against; at +10 the FABs
                // (filter/top/link) sat ~2dp above the bar's top
                // edge and read as stuck to it, so they get a clear
                // ~18dp gap above the bar.
                bottom: (topFolded
                        ? 84
                        : _pagerBottom + _fabMargin + 26) +
                    MediaQuery.paddingOf(context).bottom,
                child: _buildFabOverlay(screen),
              );
            },
          ),
      ],
      ),
    );
  }

  /// The three floating action buttons (b8-home-fabs), mirroring
  /// fragment_vod.xml + VodFragment.setFabVisible + CustomFabBehavior:
  /// hk/WebHome screens show none (hk closes the screen, WebHome opens
  /// the fallback shell on top); with categories the browse (tune) FAB
  /// shows and link hides, without categories it is the other way round;
  /// scrolling down swaps the visible FAB for the top FAB, scrolling
  /// back up swaps it back. The glass background is setting_card_bg
  /// (#BFFFFFFF light / #BF1E1E1E night, no live blur — native
  /// setFabGlass paints the same translucent color). Icons are
  /// Material approximations of the native ic_fab_* drawables (same
  /// as the nav bar icons, see docs/b8-b11-home.md V5). heroTag is
  /// null: the switcher briefly holds two FABs during the scale
  /// transition, and duplicate hero tags would throw.
  Widget _buildFabOverlay(B11HomeScreen screen) {
    if (screen.isHkHome || screen.isWebHome) {
      return const SizedBox.shrink();
    }
    final Color fabBg = screen.darkMode
        ? const Color(0xBF1E1E1E)
        : const Color(0xBFFFFFFF);
    // colorOnSecondaryContainer approximation (native FAB tint).
    final Color fabIcon =
        screen.darkMode ? Colors.white : const Color(0xFF1D1B20);
    // Floating chrome follows the theme + interface style; the
    // translucent native face above is the 原生 treatment only.
    Widget styleFab(String key, IconData icon, VoidCallback onPressed) {
      return ValueListenableBuilder<UiStyle>(
        valueListenable: uiStyle,
        builder: (BuildContext context, UiStyle style, Widget? _) {
          return StyleFloatingButton(
            key: ValueKey(key),
            icon: uiStyleIcon(icon, style, selected: true),
            currentBackground: fabBg,
            currentForeground: fabIcon,
            onPressed: onPressed,
          );
        },
      );
    }

    Widget? fab;
    if (_fabTopVisible) {
      fab = styleFab('fab-top', Icons.arrow_upward, _onTopFab);
    } else if (!_fabsScrolledAway) {
      if (screen.tabs.isNotEmpty) {
        fab = styleFab('fab-browse', Icons.tune, _openTypeFilterDialog);
      } else {
        fab = styleFab('fab-link', Icons.link, _openLinkDialog);
      }
    }
    return AnimatedSwitcher(
      duration: const Duration(milliseconds: 150),
      transitionBuilder: (Widget child, Animation<double> animation) =>
          ScaleTransition(scale: animation, child: child),
      child: fab ?? const SizedBox.shrink(key: ValueKey('fab-none')),
    );
  }

  Widget _buildLoadingOrError() {
    if (_error != null) {
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Text(_error!, textAlign: TextAlign.center),
              const SizedBox(height: 16),
              IconButton(
                icon: const Icon(Icons.refresh),
                onPressed: _load,
              ),
            ],
          ),
        ),
      );
    }
    return const Center(child: CircularProgressIndicator());
  }

  Widget _buildHome(B11HomeScreen screen) {
    // B8 b8-home-sticky-tabs: one unified scroll, mirroring the
    // native AppBarLayout (fragment_vod.xml). The toolbar, search
    // pill, banner, continue-watching row and JS sections scroll away
    // (native: layout_scrollFlags="scroll"); the category tab bar
    // pins at the top (native: the AppBar's last child, no scroll
    // flags); the grid keeps scrolling under it. Scrolling back to
    // the top expands the header back into place. The tab bar used
    // to sit in a fixed Column with only the grid scrolling, so the
    // chips could never reach the top and a swipe starting above
    // the grid scrolled nothing at all.
    // B8 b8-home-swipe: the Listener observes pointer events
    // without entering the gesture arena, so vertical scrolling,
    // the banner/row horizontal scrolls and card taps keep their
    // own paths; the swipe handlers gate on the pointer-down
    // position (below the pinned tab bar) and never consume. The
    // glass bar and FABs are siblings above this subtree in the
    // Stack, so their gestures never reach this observer.
    return Listener(
      behavior: HitTestBehavior.translucent,
      onPointerDown: _onSwipePointerDown,
      onPointerMove: _onSwipePointerMove,
      onPointerUp: _onSwipePointerUp,
      onPointerCancel: _onSwipePointerCancel,
      child: CustomScrollView(
        controller: _scrollController,
        // Build (and start loading) roughly one screen ahead so
        // scrolling lands on posters already in flight/cached;
        // PosterLoader's priority queue keeps the visible screen
        // ahead of this prefetch band.
        scrollCacheExtent: const ScrollCacheExtent.pixels(800),
        slivers: _homeSlivers(screen),
      ),
    );
  }

  /// The home's sections as slivers. Stock order without a custom
  /// structure; a live 自定义结构 definition switches sections off
  /// and reorders them (the editor's拼版区 edits exactly this
  /// list). The B12/B13 block widgets read their own flags and
  /// hide themselves when off or empty, as before.
  List<Widget> _homeSlivers(B11HomeScreen screen) {
    // Crash containment for the custom structure: resolving or
    // building from a stored 自定义结构 definition must never
    // take the home down. Any failure — parse, geometry, a
    // section constructor — falls back to the stock structure
    // for this build; the stored definition is untouched, so
    // fixing it in the editor brings it back.
    CustomHomeDefinition? custom;
    try {
      custom =
          homeThemeId.value.isEmpty ? activeCustomHomeDefinition() : null;
      // A definition with every section off renders a blank
      // home that reads as a crash; treat it as no definition.
      if (custom != null && !custom.sections.any((s) => s.on)) {
        custom = null;
      }
    } catch (_) {
      custom = null;
    }
    Widget section(String id, CustomHomeDefinition? custom) {
      switch (id) {
        case 'topbar':
          return SliverToBoxAdapter(child: _buildTopBar(screen));
        case 'search':
          return SliverToBoxAdapter(child: _buildSearchPill(screen));
        case 'banner':
          return SliverToBoxAdapter(
              child: B12BannerWidget(
                  epoch: _homeLoadEpoch, siteName: screen.siteName));
        case 'continue':
          return SliverToBoxAdapter(
              child: B12ContinueWidget(epoch: _homeLoadEpoch));
        case 'ai':
          return SliverToBoxAdapter(
              child: B12AiRecommendWidget(epoch: _homeLoadEpoch));
        case 'widgets':
          return SliverToBoxAdapter(
              child: B13WidgetsWidget(epoch: _homeLoadEpoch));
        case 'tabs':
          if (screen.tabs.isEmpty) {
            return const SliverToBoxAdapter(child: SizedBox.shrink());
          }
          return SliverPersistentHeader(
            pinned: true,
            delegate: _StickyTabBarDelegate(
              builder: () => _buildTabBar(screen),
              epoch: _homeLoadEpoch,
              selectedTab: _selectedTab,
              // A transparent wallpaper colour from the host
              // would leave the pinned chips floating over the
              // scrolling cards with no face at all.
              pinnedBackground: Color(screen.wallpaperColor).a == 0
                  ? Theme.of(context).colorScheme.surface
                  : Color(screen.wallpaperColor),
            ),
          );
        case 'grid':
        default:
          return _buildTabContent(screen, custom);
      }
    }

    // The grid section expands to marker + content + marker as
    // sibling slivers (not a group: the empty states are
    // SliverFillRemaining, which must stay a direct child).
    // Each section builds inside its own guard: one failing
    // section hides (or, for the grid, retries stock) instead
    // of failing the whole home build.
    List<Widget> sectionSlivers(String id, CustomHomeDefinition? custom) {
      Widget guarded() {
        try {
          return section(id, custom);
        } catch (_) {
          if (id == 'grid' && custom != null) {
            try {
              return section(id, null);
            } catch (_) {
              // Stock grid failed too; hide the section.
            }
          }
          return const SliverToBoxAdapter(child: SizedBox.shrink());
        }
      }

      // Fine-grained guard: a section whose subtree throws
      // during build (not just while constructing here) swaps
      // to its fallback sliver instead of a mismatched error
      // box blanking the whole scroll view. The grid retries
      // the stock grid, then a reload affordance; other
      // sections simply hide. resetKey re-arms on reload.
      Widget scope(Widget child) => GuardedSliverScope(
            resetKey: _homeLoadEpoch,
            fallback: (BuildContext context) {
              if (id == 'grid' && custom != null) {
                try {
                  return section(id, null);
                } catch (_) {
                  // Stock grid failed too; reload affordance.
                }
              }
              if (id != 'grid') {
                return const SliverToBoxAdapter(
                    child: SizedBox.shrink());
              }
              return SliverFillRemaining(
                hasScrollBody: false,
                child: Center(
                  child: FilledButton(
                    onPressed: _load,
                    child: const Text('重新加载'),
                  ),
                ),
              );
            },
            child: child,
          );
      if (id != 'grid') return <Widget>[scope(guarded())];
      return <Widget>[
        SliverToBoxAdapter(child: SizedBox(key: _gridTopKey, height: 0)),
        scope(guarded()),
        SliverToBoxAdapter(
            child: SizedBox(key: _gridBottomKey, height: 0)),
      ];
    }

    List<Widget> stockSlivers() => <Widget>[
          for (final (String id, String _)
              in CustomHomeDefinition.sectionCatalog)
            ...sectionSlivers(id, null),
        ];
    if (custom == null) return stockSlivers();
    try {
      return <Widget>[
        for (final CustomHomeSection s in custom.sections)
          if (s.on) ...sectionSlivers(s.id, custom),
      ];
    } catch (_) {
      return stockSlivers();
    }
  }

  /// Native toolbar: logo + title (AppBar in fragment_vod.xml).
  /// Logo tap opens the read-only history dialog, title tap opens the
  /// site dialog; long-press on either reloads the config.
  Widget _buildTopBar(B11HomeScreen screen) {
    return SizedBox(
      height: 56,
      child: Row(
        children: [
          const SizedBox(width: 12),
          // Site badge: a small accent play tile instead of the bare
          // film-strip glyph, which read as a stray toolbar icon
          // next to the site name. Shape follows the interface
          // style (iOS squircle / 鸿蒙 soft tile / Material circle);
          // the glyph pairs with the accent by luminance.
          GestureDetector(
            onTap: () async {
              try {
                await _b11Api.openLogoDialog();
              } catch (_) {
                // The dialog failed to open; the home stays as-is.
              }
            },
            onLongPress: _reloadConfig,
            child: Builder(
              builder: (BuildContext context) {
                final Color accent = Color(screen.accentColor);
                final Color onAccent =
                    accent.computeLuminance() > 0.18
                        ? Colors.black
                        : Colors.white;
                final double radius = switch (uiStyle.value) {
                  UiStyle.ios => 8,
                  UiStyle.harmony => 10,
                  UiStyle.material => 16,
                  UiStyle.current => 10,
                };
                return Container(
                  width: 32,
                  height: 32,
                  decoration: BoxDecoration(
                    gradient: LinearGradient(
                      begin: Alignment.topLeft,
                      end: Alignment.bottomRight,
                      colors: <Color>[
                        Color.lerp(accent, Colors.white, 0.16)!,
                        Color.lerp(accent, Colors.black, 0.14)!,
                      ],
                    ),
                    borderRadius: BorderRadius.circular(radius),
                    boxShadow: <BoxShadow>[
                      BoxShadow(
                        color: accent.withAlpha(80),
                        offset: const Offset(0, 3),
                        blurRadius: 8,
                      ),
                    ],
                  ),
                  child: Icon(
                    Icons.play_arrow_rounded,
                    size: 19,
                    color: onAccent,
                  ),
                );
              },
            ),
          ),
          const SizedBox(width: 10),
          Expanded(
            child: GestureDetector(
              onTap: _openSiteDialog,
              onLongPress: _reloadConfig,
              child: Text(
                screen.title,
                style: TextStyle(
                  fontSize: 16,
                  fontWeight: FontWeight.w600,
                  letterSpacing: 0.2,
                  color: uiConfig.value.onWallpaper,
                  fontFamily: effectiveTitleFontFamily(switch (
                      activeHomeRecordParams()?.titleFont) {
                    'serif' => 'NotoSerifSC',
                    'wenkai' => 'LXGWWenKaiLite',
                    'mono' => 'monospace',
                    final String font
                        when font.startsWith('userfont-') =>
                      font,
                    _ => null,
                  }),
                ),
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
              ),
            ),
          ),
        ],
      ),
    );
  }

  /// Native search pill (searchBar in fragment_vod.xml, 40dp): tap to
  /// search, long-press to search the current site, dice icon opens
  /// 喜好选片 (shown only when the host snapshot says the entry is
  /// visible), history icon opens history, overflow opens the ⋮ menu.
  Widget _buildSearchPill(B11HomeScreen screen) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
      child: GlassSurface(
        borderRadius: BorderRadius.circular(20),
        solidColor: Theme.of(context).colorScheme.surfaceContainerHighest,
        keepBlurWhileScrolling: true,
        child: SizedBox(
          height: 40,
          child: Row(
          children: [
            Expanded(
              child: GestureDetector(
                behavior: HitTestBehavior.opaque,
                onTap: () => _b11Api.openSearch(),
                onLongPress: () => _b11Api.openSearchCurrentSite(),
                child: Row(
                  children: [
                    const SizedBox(width: 12),
                    const Icon(Icons.search, size: 20),
                    const SizedBox(width: 8),
                    Expanded(
                      child: Text(
                        screen.searchHint,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                  ],
                ),
              ),
            ),
            if (screen.diceEntryVisible)
              _searchIconDisc(
                IconButton(
                  icon: const Icon(Icons.casino_outlined, size: 20),
                  onPressed: () => _b11Api.openDice(),
                ),
              ),
            _searchIconDisc(
              IconButton(
                icon: const Icon(Icons.history, size: 20),
                tooltip: screen.historyTooltip,
                onPressed: () => _b11Api.openHistory(),
              ),
            ),
            _searchIconDisc(
              PopupMenuButton<B11MenuItem>(
                icon: const Icon(Icons.more_vert, size: 20),
              tooltip: screen.moreTooltip,
              onSelected: _onMenuItem,
              itemBuilder: (BuildContext context) => screen.menuItems
                  .map(
                    (B11MenuItem item) => PopupMenuItem<B11MenuItem>(
                      value: item,
                      child: Text(item.label),
                    ),
                  )
                  .toList(),
              ),
            ),
            ],
          ),
        ),
      ),
    );
  }

  /// Embossed glass disc behind a search-pill icon button, same
  /// face as every other button (top light, shaded foot, rim,
  /// soft shadow). Glass off keeps the bare icon.
  Widget _searchIconDisc(Widget child) {
    if (!uiConfig.value.globalGlassActive) return child;
    final Color base =
        Theme.of(context).colorScheme.surfaceContainerHighest;
    return Container(
      width: 34,
      height: 34,
      margin: const EdgeInsets.symmetric(horizontal: 2),
      decoration: BoxDecoration(
        shape: BoxShape.circle,
        gradient: LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: <Color>[
            Color.lerp(base, Colors.white, 0.22)!,
            base,
            Color.lerp(base, Colors.black, 0.10)!,
          ],
        ),
        border: Border.all(
          color: glassFrameSide(context)?.color ?? Colors.transparent,
        ),
        boxShadow: <BoxShadow>[
          BoxShadow(
            color: Colors.black
                .withAlpha(uiConfig.value.darkMode ? 70 : 32),
            offset: const Offset(0, 3),
            blurRadius: 9,
          ),
        ],
      ),
      child: IconButtonTheme(
        data: const IconButtonThemeData(
          style: ButtonStyle(
            padding: WidgetStatePropertyAll<EdgeInsets>(EdgeInsets.zero),
            minimumSize: WidgetStatePropertyAll<Size>(Size(34, 34)),
            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
          ),
        ),
        child: child,
      ),
    );
  }

  /// Category tabs: slim pills (CategoryPillChip) floating over
  /// the wallpaper — frosted unselected, accent selected, shape
  /// per interface style. The stock ChoiceChip this replaces was
  /// a boxy light block with a checkmark, hard against the wall.
  Widget _buildTabBar(B11HomeScreen screen) {
    if (screen.tabs.isEmpty) return const SizedBox.shrink();
    return SizedBox(
      key: _tabBarKey,
      height: 48,
      child: ListView.builder(
        scrollDirection: Axis.horizontal,
        padding: const EdgeInsets.symmetric(horizontal: 12),
        itemCount: screen.tabs.length,
        itemBuilder: (BuildContext context, int index) {
          return Padding(
            padding: EdgeInsets.only(
              right: index == screen.tabs.length - 1 ? 0 : 8,
              top: 7,
              bottom: 7,
            ),
            child: CategoryPillChip(
              label: screen.tabs[index].typeName,
              selected: index == _selectedTab,
              accent: Color(screen.accentColor),
              onWallpaper: true,
              onTap: () => _switchTab(index),
            ),
          );
        },
      ),
    );
  }

  /// The tab content as a sliver for the home CustomScrollView
  /// (b8-home-sticky-tabs): the empty states fill the remaining
  /// viewport below the header, the grid renders as slivers.
  Widget _buildTabContent(
      B11HomeScreen screen, CustomHomeDefinition? custom) {
    if (screen.emptyTitle.isNotEmpty) {
      return SliverFillRemaining(
        hasScrollBody: false,
        child: _SwipeTranslate(
          offset: _swipeOffset,
          child: Center(
            child: Padding(
              padding: const EdgeInsets.all(24),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Icon(
                    Icons.inbox_outlined,
                    size: 48,
                    color: uiConfig.value.onWallpaperVariant,
                  ),
                  const SizedBox(height: 12),
                  Text(
                    screen.emptyTitle,
                    style: TextStyle(
                      fontSize: 16,
                      color: uiConfig.value.onWallpaper,
                    ),
                    textAlign: TextAlign.center,
                  ),
                  const SizedBox(height: 8),
                  Text(
                    screen.emptyDescription,
                    style: TextStyle(color: uiConfig.value.onWallpaperVariant),
                    textAlign: TextAlign.center,
                  ),
                  const SizedBox(height: 16),
                  FilledButton(
                    onPressed: _load,
                    child: Text(screen.emptyActionLabel),
                  ),
                ],
              ),
            ),
          ),
        ),
      );
    }
    if (screen.tabs.isEmpty) {
      return SliverFillRemaining(
        hasScrollBody: false,
        child: _SwipeTranslate(
          offset: _swipeOffset,
          child: Center(
            child: Text(
              screen.tabPlaceholderEmptyText,
              style: TextStyle(color: uiConfig.value.onWallpaperVariant),
              textAlign: TextAlign.center,
            ),
          ),
        ),
      );
    }
    // Inline video grid for the selected tab (b8-home-grid): the same
    // list the B8 category screen shows, rendered here. The grid
    // reloads page 1 on tab switch (new tab), on shell reload (new
    // epoch) and on dialog filter picks (new filter epoch); folder
    // cards drill down into the /category screen.
    // Local clamp, no state write in build: _load already clamps
    // _selectedTab, but a snapshot swap must never index past
    // the tab list on the home's first frame.
    final int safeTab = _selectedTab.clamp(0, screen.tabs.length - 1);
    final B11HomeTab tab = screen.tabs[safeTab];
    double cardRadius = 8;
    try {
      final double? stored = activeHomeRecordParams()?.cardRadius;
      if (stored != null && stored.isFinite) {
        cardRadius = stored.clamp(0.0, 200.0).toDouble();
      }
    } catch (_) {
      // Stock radius.
    }
    return _TabVideoGrid(
      siteName: screen.siteName,
      tab: tab,
      epoch: _homeLoadEpoch,
      filterEpoch: _filterEpoch,
      emptyText: screen.tabPlaceholderEmptyText,
      bottomPadding: _gridBottomClearance,
      controller: _scrollController,
      swipeOffset: _swipeOffset,
      custom: custom,
      cardRadius: cardRadius,
    );
  }
}

/// Applies the home tab-swipe translation (follow-the-finger drag +
/// slide-in, b8-home-swipe) to [child] without rebuilding it on
/// pointer moves: the ValueListenableBuilder's cached child only
/// repaints under a new Transform. The grid is slivers in the shared
/// scroll view, so the translation wraps the tab-content boxes
/// (grid items, empty/error states) instead of the scroll view
/// itself — the pinned tab bar and the header slivers stay fixed,
/// as native (ViewPager content slides, AppBarLayout does not).
class _SwipeTranslate extends StatelessWidget {
  const _SwipeTranslate({
    required this.offset,
    required this.child,
  });

  final ValueListenable<double> offset;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    return ValueListenableBuilder<double>(
      valueListenable: offset,
      builder: (
        BuildContext context,
        double value,
        Widget? child,
      ) {
        return Transform.translate(
          offset: Offset(value, 0),
          child: child,
        );
      },
      child: child,
    );
  }
}

/// Pinned category tab bar (b8-home-sticky-tabs): the Flutter
/// equivalent of the native typeBar, the AppBarLayout's last child
/// with no scroll flags (fragment_vod.xml). Fixed 48dp tall. When
/// content has scrolled underneath (overlapsContent) the bar paints
/// the host wallpaper color opaque: unlike native — where the
/// scrolling view is offset below the AppBar and never paints under
/// the tab bar — sliver content does scroll under a pinned header,
/// and grid cards must not show through the chips. At rest the bar
/// stays transparent so the wallpaper shows through, like native.
class _StickyTabBarDelegate extends SliverPersistentHeaderDelegate {
  const _StickyTabBarDelegate({
    required this.builder,
    required this.epoch,
    required this.selectedTab,
    required this.pinnedBackground,
  });

  /// Builds the tab bar; re-invoked whenever the delegate rebuilds,
  /// so the selection state is always current.
  final Widget Function() builder;

  /// Shell load generation: a new snapshot rebuilds the header.
  final int epoch;
  final int selectedTab;
  final Color pinnedBackground;

  @override
  double get minExtent => 48;

  @override
  double get maxExtent => 48;

  @override
  Widget build(
      BuildContext context, double shrinkOffset, bool overlapsContent) {
    // Always the same tree shape (no remount at the overlap
    // threshold): face/rim/shadow switch with overlap instead.
    return GlassSurface(
      solidColor: overlapsContent ? pinnedBackground : Colors.transparent,
      keepBlurWhileScrolling: overlapsContent,
      fullTintAlpha: overlapsContent ? GlassParams.chromeFullAlpha : 0,
      showRim: overlapsContent,
      shadow: overlapsContent,
      child: builder(),
    );
  }

  @override
  bool shouldRebuild(_StickyTabBarDelegate oldDelegate) {
    return oldDelegate.epoch != epoch ||
        oldDelegate.selectedTab != selectedTab ||
        oldDelegate.pinnedBackground != pinnedBackground;
  }
}

/// B8 b8-home-glass: the full-screen home wallpaper, painted behind
/// all content (native: CustomWallView, BaseActivity child 0). The
/// image file and fallback color come from the host snapshot, resolved
/// exactly like CustomWallView.load(); a missing or unreadable file
/// degrades to the fallback color, never to a blank background. The
/// wallpaper itself is blurred 3dp when glass is on (native home:
/// ThemeController.applyWallpaperBlur(this, 3)); glass off shows it
/// sharp. Foreground content is never blurred.
class _WallpaperBackground extends StatelessWidget {
  const _WallpaperBackground({required this.screen});

  final B11HomeScreen screen;

  @override
  Widget build(BuildContext context) {
    final Color fallback = Color(screen.wallpaperColor);
    final Widget image = screen.wallpaperPath.isEmpty
        ? Container(color: fallback)
        : Image.file(
            File(screen.wallpaperPath),
            fit: BoxFit.cover,
            errorBuilder: (BuildContext context, Object error,
                StackTrace? stackTrace) {
              return Container(color: fallback);
            },
          );
    if (!screen.glassEnabled) return image;
    return ImageFiltered(
      imageFilter: ImageFilter.blur(sigmaX: 3, sigmaY: 3),
      child: image,
    );
  }
}

/// B8 b8-home-grid: the inline video grid for one home tab. Mirrors the
/// B8 category list (same host data path, same card look, same
/// load-more-on-scroll), without filters or drill-down navigation: a
/// folder card opens the B8 /category screen for the folder, every
/// other card opens detail through the B8 host chain.
///
/// Reload triggers: a new tab (chip switch), or a new shell load epoch
/// (resume / refresh / site switch). Loads are serialized: a reload
/// requested while one is in flight is remembered and runs when the
/// in-flight load settles, and results that arrive for a stale tab or
/// epoch are discarded, so the grid can never show another tab's list.
///
/// B8 b8-home-sticky-tabs: the grid renders as slivers inside the
/// parent page's CustomScrollView (one unified scroll with the pinned
/// tab bar), and its load-more trigger listens to the parent's scroll
/// controller — the same position the user scrolls.
class _TabVideoGrid extends StatefulWidget {
  const _TabVideoGrid({
    required this.siteName,
    required this.tab,
    required this.epoch,
    required this.filterEpoch,
    required this.emptyText,
    required this.bottomPadding,
    required this.controller,
    required this.swipeOffset,
    this.custom,
    this.cardRadius = 8,
  });

  final String siteName;
  final B11HomeTab tab;

  /// Shell load generation from the parent page; a change means the
  /// shell refetched (resume / refresh / site switch) and the grid
  /// must reload page 1.
  final int epoch;

  /// B8 b8-home-fabs: filter generation from the parent page; a
  /// change means the native TypeFilterDialog applied a filter and
  /// the grid must reload page 1 with the host-side overrides.
  final int filterEpoch;

  /// Host empty text (widget_empty), shown when the tab has no videos.
  final String emptyText;

  /// Bottom padding reserved inside the scrollable: the native pager
  /// geometry (see _gridBottomClearance), so grid content slides
  /// under the glass bar's top edge while scrolling, as native.
  final double bottomPadding;

  /// The parent CustomScrollView's controller, owned by the page:
  /// the grid listens to it for load-more and never disposes it.
  final ScrollController controller;

  /// B8 b8-home-swipe: the page's drag offset notifier. The grid
  /// only reads it (via _SwipeTranslate wrappers); the page owns
  /// the swipe state and never reassigns the notifier.
  final ValueListenable<double> swipeOffset;

  /// The live 自定义结构 definition, when one is applied: its
  /// poster shape / columns / ratio override the site's own grid
  /// style. Null renders the stock list/oval/rect styles.
  final CustomHomeDefinition? custom;

  /// Rounded-shape corner radius from the custom theme's params.
  final double cardRadius;

  @override
  State<_TabVideoGrid> createState() => _TabVideoGridState();
}

class _TabVideoGridState extends State<_TabVideoGrid> {
  final B11HostApi _b11Api = B11HostApi();
  final B8HostApi _b8Api = B8HostApi();

  B11TabVideos? _videos;
  List<B11TabVideoItem> _items = [];
  String _siteKey = '';
  String _styleType = 'rect';
  int _columnCount = 1;
  double _imageWidthDp = 0;
  double _imageHeightDp = 0;
  int _nextPage = 1;
  bool _hasMore = false;
  bool _busy = false;
  bool _loadingMore = false;
  bool _pageError = false;
  bool _channelBroken = false;

  /// A reload was requested while a load was in flight; it runs when
  /// the in-flight load settles.
  bool _pendingReload = false;

  @override
  void initState() {
    super.initState();
    widget.controller.addListener(_onScroll);
    _loadPage(1);
  }

  @override
  void didUpdateWidget(_TabVideoGrid oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.controller != widget.controller) {
      oldWidget.controller.removeListener(_onScroll);
      widget.controller.addListener(_onScroll);
    }
    if (oldWidget.siteName != widget.siteName) {
      // 切站：旧站列表立刻撤下，忙时骨架占位，不串站显示。
      _items = [];
      _videos = null;
      _pageError = false;
      _channelBroken = false;
      _hasMore = false;
    }
    if (oldWidget.siteName != widget.siteName ||
        oldWidget.tab.typeId != widget.tab.typeId ||
        oldWidget.tab.typeJson != widget.tab.typeJson ||
        oldWidget.epoch != widget.epoch ||
        oldWidget.filterEpoch != widget.filterEpoch) {
      _loadPage(1);
    }
  }

  @override
  void dispose() {
    // The controller is owned by the page: only detach the listener.
    widget.controller.removeListener(_onScroll);
    super.dispose();
  }

  void _onScroll() {
    if (!widget.controller.hasClients) return;
    final position = widget.controller.position;
    if (position.maxScrollExtent <= 0) return;
    if (position.pixels >= position.maxScrollExtent - 200) {
      if (_hasMore && !_busy) _loadPage(_nextPage);
    }
  }

  /// Loads one page. Serialized: the host ViewModel serves one
  /// subscription at a time, so a second call while one is in flight is
  /// remembered as a pending reload instead of dropped (a chip switch
  /// during a load must still show the new tab's list).
  Future<void> _loadPage(int page) async {
    if (_busy) {
      _pendingReload = true;
      return;
    }
    final B11HomeTab tab = widget.tab;
    final String siteName = widget.siteName;
    final int epoch = widget.epoch;
    final int filterEpoch = widget.filterEpoch;
    _pendingReload = false;
    setState(() {
      _busy = true;
      _pageError = false;
      _channelBroken = false;
      if (page > 1) _loadingMore = true;
    });
    B11TabVideos? videos;
    // 并发被拒/通道瞬断先排队重试，不直接进错误页；宿主已并行
    // 合并同键请求，这里只是兜底。
    for (int attempt = 0; attempt < 3; attempt++) {
      try {
        videos = await _b11Api.getTabVideos(tab.typeId, tab.typeJson, page);
        break;
      } catch (e) {
        videos = null;
        if (attempt == 2 ||
            !e.toString().contains('already in progress')) {
          break;
        }
        await Future<void>.delayed(const Duration(milliseconds: 300));
        if (!mounted) return;
      }
    }
    if (!mounted) return;
    final bool stale = widget.siteName != siteName ||
        widget.tab.typeId != tab.typeId ||
        widget.epoch != epoch ||
        widget.filterEpoch != filterEpoch;
    if (!stale && videos != null) {
      final B11TabVideos loaded = videos;
      final bool loadMoreFailed =
          loaded.errorMessage.isNotEmpty && page > 1;
      // 首屏刷新失败但已有列表：保留缓存列表并提示，不白屏。
      // 宿主断网回落的旧网格自带 items + 原因：照单全收显示
      // 并弹原因（冷启动断网先显落盘缓存），不算刷新失败。
      final bool firstPageFailedKeep = loaded.errorMessage.isNotEmpty &&
          page == 1 &&
          loaded.items.isEmpty &&
          _items.isNotEmpty;
      final bool staleWithReason = loaded.errorMessage.isNotEmpty &&
          page == 1 &&
          loaded.items.isNotEmpty;
      setState(() {
        _busy = false;
        _loadingMore = false;
        if (!loadMoreFailed && !firstPageFailedKeep) {
          // A load-more failure keeps the list, the style and the
          // pagination state; the user retries by scrolling again.
          // (The error snapshot carries rect/1/0 defaults that must
          // not overwrite the live list's style.)
          _videos = loaded;
          _siteKey = loaded.siteKey;
          _styleType = loaded.styleType;
          _columnCount = loaded.columnCount;
          // Host geometry is in px; Dart lays out in dp.
          _imageWidthDp =
              loaded.cardImageWidthPx / MediaQuery.devicePixelRatioOf(context);
          _imageHeightDp = loaded.cardImageHeightPx /
              MediaQuery.devicePixelRatioOf(context);
          _nextPage = loaded.nextPage;
          _hasMore = loaded.hasMore;
          _pageError = loaded.errorMessage.isNotEmpty;
          if (page == 1) {
            _items = loaded.items;
          } else {
            _items = [..._items, ...loaded.items];
          }
        }
      });
      if (loadMoreFailed || firstPageFailedKeep || staleWithReason) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text(loaded.errorMessage)),
        );
      }
    } else {
      setState(() {
        _busy = false;
        _loadingMore = false;
        // A channel break with no snapshot yet shows the empty text
        // with a retry affordance; with a list already on screen the
        // list simply stays (a load-more retry is another scroll).
        if (!stale && videos == null && _videos == null) {
          _channelBroken = true;
        }
      });
    }
    if (stale || _pendingReload) {
      _pendingReload = false;
      _loadPage(1);
    }
  }

  Future<void> _onItemTap(B11TabVideoItem item) async {
    if (item.isFolder) {
      // Folder drill-down, B8 semantics: the /category screen for the
      // folder reuses the parent tab's Class JSON; only the typeId
      // changes. The host builds the route (openTabCategory).
      try {
        await _b11Api.openTabCategory(item.id, widget.tab.typeJson);
      } catch (_) {
        // The host navigation failed; the grid stays as it was.
      }
      return;
    }
    // Same call the B8 page makes, with the same arguments: the host
    // follows the native TypeFragment.onItemClick chain (action card,
    // index-site search, or the detail page). Not a history resume.
    try {
      await _b8Api.openCategoryItem(
        _siteKey,
        item.id,
        item.name,
        // Raw pic: the detail page parses the headers suffixes itself,
        // like native TypeFragment passing item.getPic().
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

  Future<void> _onItemLongPress(B11TabVideoItem item) async {
    if (item.isFolder || item.isAction) return;
    final bool menuShown = await showVodPlusMenus('vod', {
      'id': item.id,
      'title': item.name,
      'name': item.name,
      'poster': item.picUrl,
      'remarks': item.remarks,
      'siteName': item.siteName,
    });
    if (menuShown) return;
    try {
      await _b8Api.searchCategoryItem(item.name, -1, '', -1);
    } catch (_) {
      // The host navigation failed; the grid stays as it was.
    }
  }

  @override
  Widget build(BuildContext context) {
    final B11TabVideos? videos = _videos;
    if (_busy && _items.isEmpty) {
      // 加载中且无数据：骨架占位，空态只在确证无数据后出现。
      return _buildSkeleton();
    }
    if (videos == null) {
      return SliverFillRemaining(
        hasScrollBody: false,
        child: _SwipeTranslate(
          offset: widget.swipeOffset,
          child: _channelBroken
              ? _buildChannelError()
              : const Center(child: CircularProgressIndicator()),
        ),
      );
    }
    if (_pageError && _items.isEmpty) {
      return SliverFillRemaining(
        hasScrollBody: false,
        child: _SwipeTranslate(
          offset: widget.swipeOffset,
          child: _buildHostError(videos),
        ),
      );
    }
    if (_items.isEmpty) {
      return SliverFillRemaining(
        hasScrollBody: false,
        child: _SwipeTranslate(
          offset: widget.swipeOffset,
          child: Center(
            child: Text(
              widget.emptyText,
              style: TextStyle(color: uiConfig.value.onWallpaperVariant),
              textAlign: TextAlign.center,
            ),
          ),
        ),
      );
    }
    // The grid sliver plus the load-more indicator, grouped so the
    // parent CustomScrollView sees one sliver child.
    return SliverMainAxisGroup(
      slivers: [
        _buildList(),
        if (_loadingMore)
          SliverToBoxAdapter(
            child: _SwipeTranslate(
              offset: widget.swipeOffset,
              child: const LinearProgressIndicator(),
            ),
          ),
      ],
    );
  }

  /// Poster-wall skeleton while the first page loads (site switch /
  /// cold entry): grey cards at grid geometry instead of empty text.
  Widget _buildSkeleton() {
    final int columns =
        _columnCount >= 2 ? _columnCount.clamp(2, 5) : 3;
    final Color fill = Theme.of(context)
        .colorScheme
        .surfaceContainerHighest
        .withValues(alpha: 0.55);
    return SliverPadding(
      padding: EdgeInsets.only(
          left: 16, right: 16, top: 8, bottom: 16 + widget.bottomPadding),
      sliver: SliverGrid(
        delegate: SliverChildBuilderDelegate(
          (BuildContext context, int index) {
            return _SwipeTranslate(
              offset: widget.swipeOffset,
              child: Container(
                decoration: BoxDecoration(
                  color: fill,
                  borderRadius: BorderRadius.circular(widget.cardRadius),
                ),
              ),
            );
          },
          childCount: columns * 3,
        ),
        gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
          crossAxisCount: columns,
          crossAxisSpacing: 16 * _spacingScale,
          mainAxisSpacing: 16 * _spacingScale,
          childAspectRatio: 0.72,
        ),
      ),
    );
  }

  /// Page-load error state: host title + message + retry, mirroring the
  /// B8 category error view. Retry reloads page 1 of this tab.
  Widget _buildHostError(B11TabVideos videos) {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(
              videos.errorTitle,
              style: TextStyle(
                fontSize: 18,
                color: uiConfig.value.onWallpaper,
              ),
              textAlign: TextAlign.center,
            ),
            if (videos.errorMessage.isNotEmpty) ...[
              const SizedBox(height: 8),
              Text(
                videos.errorMessage,
                style: TextStyle(color: uiConfig.value.onWallpaperVariant),
                textAlign: TextAlign.center,
              ),
            ],
            const SizedBox(height: 24),
            FilledButton(
              onPressed: () => _loadPage(1),
              child: Text(videos.retryLabel),
            ),
          ],
        ),
      ),
    );
  }

  /// Channel-break state (no snapshot ever arrived): the host empty
  /// text plus a retry affordance. No host error strings exist on this
  /// path, so the retry is an icon button like the shell's own
  /// loading/error view, and no label is hard-coded.
  Widget _buildChannelError() {
    return Center(
      child: Padding(
        padding: const EdgeInsets.all(24),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(
              widget.emptyText,
              style: TextStyle(color: uiConfig.value.onWallpaperVariant),
              textAlign: TextAlign.center,
            ),
            const SizedBox(height: 16),
            IconButton(
              icon: const Icon(Icons.refresh),
              onPressed: () => _loadPage(1),
            ),
          ],
        ),
      ),
    );
  }

  /// Effective text scale for caption geometry (home 首页字号
  /// fine-tune over system), floored at stock: fixed caption
  /// allowances overflowed once the combined scale grew.
  double get _textScale {
    final double scale = MediaQuery.textScalerOf(context).scale(1.0);
    return scale.isFinite ? scale.clamp(1.0, 2.0).toDouble() : 1.0;
  }

  /// Fine-tune spacing scale, finite-clamped: a stored NaN
  /// slips through double.clamp in the parser and would poison
  /// every grid extent here.
  double get _spacingScale {
    final double scale = themeFineTune.value.spacingScale;
    return scale.isFinite ? scale.clamp(0.6, 1.8).toDouble() : 1.0;
  }

  /// Image height under the fine-tune spacing scale: the host
  /// geometry assumes 16dp gaps, so when 首页间距 changes the
  /// spacing the cell width changes with it and the height must
  /// follow (same aspect), or posters silently stretch/crop
  /// away from their ratio — a disc row turned elliptical.
  double get _scaledImageHeight {
    if (!_imageWidthDp.isFinite ||
        !_imageHeightDp.isFinite ||
        _imageWidthDp <= 0 ||
        _imageHeightDp <= 0 ||
        _columnCount < 1) {
      return _imageHeightDp.isFinite && _imageHeightDp > 0
          ? _imageHeightDp
          : 0;
    }
    final double spacing = 16 * _spacingScale;
    final double screenWidth = MediaQuery.sizeOf(context).width;
    final double cellWidth =
        (screenWidth - 32 - spacing * (_columnCount - 1)) / _columnCount;
    if (!cellWidth.isFinite || cellWidth <= 0) return _imageHeightDp;
    final double scaled = cellWidth * (_imageHeightDp / _imageWidthDp);
    return scaled.isFinite && scaled > 0 ? scaled : _imageHeightDp;
  }

  /// Poster wall with crash containment: a custom-structure
  /// build failure retries the stock list once, and a stock
  /// failure hides the wall instead of failing the home.
  Widget _buildList() {
    try {
      final CustomHomeDefinition? custom = widget.custom;
      if (custom != null) return _buildCustomList(custom);
      return _buildStockList();
    } catch (_) {
      if (widget.custom != null) {
        try {
          return _buildStockList();
        } catch (_) {
          // Fall through to the empty wall.
        }
      }
      return const SliverToBoxAdapter(child: SizedBox.shrink());
    }
  }

  Widget _buildStockList() {
    // Host column count reaches the grid delegate unclamped; a
    // zero/negative count is a delegate assertion on entry.
    final int columns = _columnCount.clamp(1, 10);
    switch (_styleType) {
      case 'list':
        return SliverPadding(
          padding: EdgeInsets.only(bottom: widget.bottomPadding),
          sliver: SliverList(
            delegate: SliverChildBuilderDelegate(
              (BuildContext context, int index) {
                final B11TabVideoItem item = _items[index];
                return _SwipeTranslate(
                  offset: widget.swipeOffset,
                  child: _B11ListRow(
                    key: ValueKey<String>('${item.id}:${item.name}'),
                    item: item,
                    onTap: () => _onItemTap(item),
                    onLongPress: () => _onItemLongPress(item),
                  ),
                );
              },
              childCount: _items.length,
            ),
          ),
        );
      case 'oval':
        return SliverPadding(
          padding: EdgeInsets.fromLTRB(8, 8, 8, 8 + widget.bottomPadding),
          sliver: SliverGrid(
            delegate: SliverChildBuilderDelegate(
              (BuildContext context, int index) {
                final B11TabVideoItem item = _items[index];
                return _SwipeTranslate(
                  offset: widget.swipeOffset,
                  child: _B11OvalCard(
                    key: ValueKey<String>('${item.id}:${item.name}'),
                    item: item,
                    imageWidth: _imageWidthDp,
                    imageHeight: _scaledImageHeight,
                    onTap: () => _onItemTap(item),
                    onLongPress: () => _onItemLongPress(item),
                  ),
                );
              },
              childCount: _items.length,
            ),
            gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: columns,
              crossAxisSpacing: 16 * _spacingScale,
              mainAxisSpacing: 16 * _spacingScale,
              // Image + one 14sp name line + a 4dp gap (see _B11OvalCard).
              mainAxisExtent: _scaledImageHeight + 4 + 20 * _textScale,
            ),
          ),
        );
      case 'rect':
      default:
        return SliverPadding(
          padding: EdgeInsets.only(
              left: 16, right: 16, bottom: 16 + widget.bottomPadding),
          sliver: SliverGrid(
            delegate: SliverChildBuilderDelegate(
              (BuildContext context, int index) {
                final B11TabVideoItem item = _items[index];
                return _SwipeTranslate(
                  offset: widget.swipeOffset,
                  child: VodCard(
                    key: ValueKey<String>('${item.id}:${item.name}'),
                    picUrl: item.picUrl,
                    picReferer: item.picReferer,
                    picCookie: item.picCookie,
                    picUserAgent: item.picUserAgent,
                    picExtraHeadersJson: item.picExtraHeadersJson,
                    fallbackPicUrl: item.fallbackPicUrl,
                    placeholderText: item.placeholderText,
                    placeholderColor: item.placeholderColor,
                    imageHeight: _scaledImageHeight,
                    vodName: item.nameVisible ? item.name : '',
                    remarks: item.remarks,
                    remarksVisible: item.remarkVisible,
                    siteName: item.siteName,
                    siteVisible: item.siteVisible,
                    // Grid cards have no playback badge or progress bar.
                    playbackText: null,
                    progress: null,
                    deleteMode: false,
                    cornerRadius: widget.cardRadius,
                    shadowDepth: themeFineTune.value.cardShadow,
                    textScale: _textScale,
                    onTap: () => _onItemTap(item),
                    onLongPress: () => _onItemLongPress(item),
                  ),
                );
              },
              childCount: _items.length,
            ),
            gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: columns,
              crossAxisSpacing: 16 * _spacingScale,
              mainAxisSpacing: 16 * _spacingScale,
              // The info area is always two lines (see VodCard): the
              // remarks line is transparent when the item hides it.
              mainAxisExtent: VodCard.totalHeight(
                imageHeight: _scaledImageHeight,
                hasProgress: false,
                twoLines: true,
                textScale: _textScale,
              ),
            ),
          ),
        );
    }
  }
}

/// Poster-wall rendering for a 自定义结构 definition: the chosen
/// shape, columns (0 = the site's own count) and image ratio
/// replace the site's list/oval/rect style. Rounded keeps the
/// stock VodCard (with the theme's corner radius); the shaped
/// cards clip the poster and put name/remarks below, like the
/// oval style; list reuses the stock row (a layout, so its thumb
/// deliberately stays the stock rounded thumb).
///
/// The image box height comes from posterShapeHeightRatio, never
/// from the ratio option alone: intrinsic shapes （圆盘/椭圆/心形/
/// 星形/六边形） keep their own proportion at every column count,
/// flexible ones clamp the option, and only 圆角矩形 follows it
/// verbatim. The poster cover-crops inside the box.
extension _CustomGrid on _TabVideoGridState {
  Widget _buildCustomList(CustomHomeDefinition custom) {
    if (custom.posterShape == 'list') {
      return SliverPadding(
        padding: EdgeInsets.only(bottom: widget.bottomPadding),
        sliver: SliverList(
          delegate: SliverChildBuilderDelegate(
            (BuildContext context, int index) {
              final B11TabVideoItem item = _items[index];
              return _SwipeTranslate(
                offset: widget.swipeOffset,
                child: _B11ListRow(
                  key: ValueKey<String>('${item.id}:${item.name}'),
                  item: item,
                  onTap: () => _onItemTap(item),
                  onLongPress: () => _onItemLongPress(item),
                ),
              );
            },
            childCount: _items.length,
          ),
        ),
      );
    }
    int columns = custom.posterColumns;
    if (columns <= 0) {
      // Follow the site: its grid count, or 3 when the site itself
      // is a list (no grid geometry to follow).
      columns = _styleType == 'list' ? 3 : _columnCount;
    }
    if (columns < 1) columns = 1;
    if (columns > 6) columns = 6;
    final double screenWidth = MediaQuery.sizeOf(context).width;
    // The spacing scale feeds the delegate below, so it must feed
    // the cell width too — otherwise a spacing change silently
    // re-stretches every shape away from its ratio.
    final double spacing = 16 * _spacingScale;
    final double rawCellWidth =
        (screenWidth - 32 - spacing * (columns - 1)) / columns;
    // A non-finite/non-positive cell (corrupt spacing, absurd
    // column count on a narrow window) must not reach the grid
    // delegate as a negative extent assertion.
    final double cellWidth =
        rawCellWidth.isFinite && rawCellWidth > 0 ? rawCellWidth : 100;
    final double rawImageHeight = cellWidth *
        posterShapeHeightRatio(
          shape: custom.posterShape,
          ratio: custom.posterRatio,
        );
    final double imageHeight =
        rawImageHeight.isFinite && rawImageHeight > 0 ? rawImageHeight : 140;
    final bool rounded = custom.posterShape == 'rounded';
    return SliverPadding(
      padding: EdgeInsets.only(
          left: 16, right: 16, bottom: 16 + widget.bottomPadding),
      sliver: SliverGrid(
        delegate: SliverChildBuilderDelegate(
          (BuildContext context, int index) {
            final B11TabVideoItem item = _items[index];
            return _SwipeTranslate(
              offset: widget.swipeOffset,
              child: rounded
                  ? VodCard(
                      key: ValueKey<String>('${item.id}:${item.name}'),
                      picUrl: item.picUrl,
                      picReferer: item.picReferer,
                      picCookie: item.picCookie,
                      picUserAgent: item.picUserAgent,
                      picExtraHeadersJson: item.picExtraHeadersJson,
                      fallbackPicUrl: item.fallbackPicUrl,
                      placeholderText: item.placeholderText,
                      placeholderColor: item.placeholderColor,
                      imageHeight: imageHeight,
                      vodName: item.nameVisible ? item.name : '',
                      remarks: item.remarks,
                      remarksVisible: item.remarkVisible,
                      siteName: item.siteName,
                      siteVisible: item.siteVisible,
                      playbackText: null,
                      progress: null,
                      deleteMode: false,
                      cornerRadius: widget.cardRadius,
                      shadowDepth: themeFineTune.value.cardShadow,
                      textScale: _textScale,
                      onTap: () => _onItemTap(item),
                      onLongPress: () => _onItemLongPress(item),
                    )
                  : _CustomShapeCard(
                      key: ValueKey<String>('${item.id}:${item.name}'),
                      item: item,
                      shape: custom.posterShape,
                      imageHeight: imageHeight,
                      cardRadius: widget.cardRadius,
                      onTap: () => _onItemTap(item),
                      onLongPress: () => _onItemLongPress(item),
                    ),
            );
          },
          childCount: _items.length,
        ),
        gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
          crossAxisCount: columns,
          crossAxisSpacing: spacing,
          mainAxisSpacing: spacing,
          mainAxisExtent: rounded
              ? VodCard.totalHeight(
                  imageHeight: imageHeight,
                  hasProgress: false,
                  twoLines: true,
                  textScale: _textScale,
                )
              : imageHeight + 4 + 42 * _textScale,
          ),
        ),
    );
  }
}

/// A shaped poster card （拱形/胶囊/斜切/六边形/圆盘/椭圆/心形/
/// 星形）: the poster clipped to the shape at its true ratio
/// (the grid sized the box from posterShapeHeightRatio), name
/// and remarks centered below on the wallpaper text colours,
/// like the oval style's cell.
class _CustomShapeCard extends StatelessWidget {
  const _CustomShapeCard({
    super.key,
    required this.item,
    required this.shape,
    required this.imageHeight,
    required this.cardRadius,
    required this.onTap,
    required this.onLongPress,
  });

  final B11TabVideoItem item;
  final String shape;
  final double imageHeight;
  final double cardRadius;
  final VoidCallback onTap;
  final VoidCallback onLongPress;

  @override
  Widget build(BuildContext context) {
    final double safeHeight =
        imageHeight.isFinite && imageHeight > 0 ? imageHeight : 140;
    final double safeRadius =
        cardRadius.isFinite ? cardRadius.clamp(0.0, 200.0).toDouble() : 8;
    return InkWell(
      onTap: onTap,
      onLongPress: onLongPress,
      child: Column(
        children: [
          SizedBox(
            height: safeHeight,
            width: double.infinity,
            child: Stack(
              children: [
                Positioned.fill(
                  child: PosterShapeClip(
                    shape: shape,
                    radius: safeRadius,
                    // Silhouette shadow, not a rectangle behind the
                    // shape (see PosterShapeClip).
                    shadowDepth: themeFineTune.value.cardShadow,
                    child: PicImage(
                      picUrl: item.picUrl,
                      picReferer: item.picReferer,
                      picCookie: item.picCookie,
                      picUserAgent: item.picUserAgent,
                      picExtraHeadersJson: item.picExtraHeadersJson,
                      fallbackPicUrl: item.fallbackPicUrl,
                      placeholderText: item.placeholderText,
                      placeholderColor: item.placeholderColor,
                      height: safeHeight,
                    ),
                  ),
                ),
                // Site badge like the stock VodCard: shaped cards
                // used to drop it entirely. It floats over the
                // shape's top-left, inset so narrow shapes
                // (heart/star/hexagon) keep it on the poster.
                if (item.siteVisible && item.siteName.isNotEmpty)
                  Positioned(
                    top: 4,
                    left: 4,
                    child: ConstrainedBox(
                      constraints: const BoxConstraints(maxWidth: 92),
                      child: GlassSurface(
                        solidColor: Theme.of(context)
                            .colorScheme
                            .surfaceContainer,
                        // Badge text over the poster art: tint
                        // floor like the VodCard badges.
                        fullTintAlpha: GlassParams.chipFullAlpha,
                        borderRadius: BorderRadius.circular(
                            safeRadius.clamp(4.0, 12.0).toDouble()),
                        padding: const EdgeInsets.all(4),
                        child: Text(
                          item.siteName,
                          style: TextStyle(
                            color: Theme.of(context).colorScheme.primary,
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
          const SizedBox(height: 4),
          Text(
            item.nameVisible ? item.name : '',
            style: TextStyle(
              fontSize: 14,
              color: uiConfig.value.onWallpaper,
            ),
            textAlign: TextAlign.center,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
          ),
          Text(
            item.remarkVisible ? item.remarks : '',
            style: TextStyle(
              fontSize: 12,
              color: uiConfig.value.onWallpaperVariant,
            ),
            textAlign: TextAlign.center,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
          ),
        ],
      ),
    );
  }
}

/// List-style row, mirroring adapter_vod_list.xml: 40dp thumb + name
/// 14sp + remark 12sp, 8dp margins, 12dp padding. Deliberately
/// duplicated from the B8 page's row (B11 item type): each batch keeps
/// its own copy so batches stay independently revertible.
class _B11ListRow extends StatelessWidget {
  const _B11ListRow({
    super.key,
    required this.item,
    required this.onTap,
    required this.onLongPress,
  });

  final B11TabVideoItem item;
  final VoidCallback onTap;
  final VoidCallback onLongPress;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.all(8),
      child: GlassSurface(
        borderRadius: BorderRadius.circular(8),
        solidColor: Theme.of(context).colorScheme.surfaceContainer,
        child: Material(
          color: Colors.transparent,
          borderRadius: BorderRadius.circular(8),
          clipBehavior: Clip.antiAlias,
          child: InkWell(
        onTap: onTap,
        onLongPress: onLongPress,
        borderRadius: BorderRadius.circular(8),
        child: Padding(
          padding: const EdgeInsets.all(12),
          child: Row(
            children: [
              SizedBox(
                width: 40,
                height: 40,
                child: ClipRRect(
                  borderRadius: BorderRadius.circular(8),
                  child: PicImage(
                    picUrl: item.picUrl,
                    picReferer: item.picReferer,
                    picCookie: item.picCookie,
                    picUserAgent: item.picUserAgent,
                    picExtraHeadersJson: item.picExtraHeadersJson,
                    fallbackPicUrl: item.fallbackPicUrl,
                    placeholderText: item.placeholderText,
                    placeholderColor: item.placeholderColor,
                    height: 40,
                  ),
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    Text(
                      item.nameVisible ? item.name : '',
                      style: TextStyle(
                        fontSize: 14,
                        color: Theme.of(context).colorScheme.onSurface,
                      ),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                    if (item.remarkVisible) ...[
                      const SizedBox(height: 2),
                      Text(
                        item.remarks,
                        style: TextStyle(
                          fontSize: 12,
                          color:
                              Theme.of(context).colorScheme.onSurfaceVariant,
                        ),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ],
                  ],
                ),
              ),
            ],
          ),
        ),
          ),
        ),
      ),
    );
  }
}

/// Oval-style grid cell, mirroring adapter_vod_oval.xml: circular image
/// (host spec size) + name 14sp below. Deliberately duplicated from the
/// B8 page's cell (B11 item type): each batch keeps its own copy so
/// batches stay independently revertible.
class _B11OvalCard extends StatelessWidget {
  const _B11OvalCard({
    super.key,
    required this.item,
    required this.imageWidth,
    required this.imageHeight,
    required this.onTap,
    required this.onLongPress,
  });

  final B11TabVideoItem item;
  final double imageWidth;
  final double imageHeight;
  final VoidCallback onTap;
  final VoidCallback onLongPress;

  @override
  Widget build(BuildContext context) {
    return InkWell(
      onTap: onTap,
      onLongPress: onLongPress,
      borderRadius: BorderRadius.circular(8),
      child: Column(
        children: [
          SizedBox(
            width: imageWidth,
            height: imageHeight,
            child: ClipOval(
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
          Text(
            item.nameVisible ? item.name : '',
            style: TextStyle(
              fontSize: 14,
              color: uiConfig.value.onWallpaper,
            ),
            textAlign: TextAlign.center,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
          ),
        ],
      ),
    );
  }
}

// Native glass slot geometry (GlassNavBar.kt, activity_home.xml):
// the floating capsule is 64dp tall, floats 16dp above the bottom of
// its 88dp slot, with 24dp side insets — the bar's top edge is 80dp
// above the window bottom. The pager ends 56dp above the window
// bottom (activity_home.xml: the fragment container is layout_above
// the 56dp BottomNavigationView), so the bar's top 24dp overlaps the
// pager. The grid reserves the pager end plus the native 8dp grid
// bottom padding (fragment_type.xml, clipToPadding=false): at
// maximum scroll the last row's bottom 16dp sits under the bar, and
// rows slide under the bar's top edge while scrolling, as native
// (b8-glass-geometry; the old 88dp clearance starved the backdrop).
const double _pagerBottom = 56;
const double _nativeGridPaddingBottom = 8;
const double _gridBottomClearance = _pagerBottom + _nativeGridPaddingBottom;

/// Native FAB margin (fragment_vod.xml: all three FABs use a 16dp
/// margin from the pager's end|bottom anchor).
const double _fabMargin = 16;

