import 'dart:async';

import 'package:material_ui/material_ui.dart';

import 'b5_profile_cards.dart';
import 'pigeon/b14_following_messages.g.dart';
import 'pigeon/b2_keep_messages.g.dart';
import 'pigeon/b5_personal_messages.g.dart';
import 'pigeon/c1_messages.g.dart';
import 'pigeon/c2_messages.g.dart';
import 'ui_glass.dart';
import 'widgets/pic_image.dart';

/// B8 B23: the mobile "我的" page (upstream ProfileActivity +
/// ProfileFragment), reached from the bottom-bar following tab
/// (upstream b5414850, host side in B11HostApiImpl) when following
/// is enabled on mobile. The 10 profile cards moved here out of B5
/// (b5_personal_page.dart), which is settings rows only now; the
/// card assembly, the tracking/history/today sections and the
/// _B23FollowingCard are moved verbatim, not rewritten. Data is
/// the same two host clients B5 used (B5HostApi + B14HostApi,
/// direct instances, no new Pigeon). Card order/visibility comes
/// from B5ProfileLayout (host Prefers, same keys as upstream
/// ProfileLayout), the numbers from B5ProfileStats (host
/// aggregation, one pass).
///
/// Back (app-bar arrow and the system back key) goes through
/// C1HostApi.closeScreen, the B14 precedent: the host owns the
/// cross-screen history (C1ScreenActivity.handleRootBack), so
/// back from here returns to /home and never drops the user to
/// the desktop. This page has no bottom bar (upstream
/// ProfileActivity has none either; '/profile' is not a shell
/// _barRoute, so the glass bar hides itself).
class B23ProfilePage extends StatefulWidget {
  const B23ProfilePage({super.key});

  @override
  State<B23ProfilePage> createState() => _B23ProfilePageState();
}

class _B23ProfilePageState extends State<B23ProfilePage>
    with WidgetsBindingObserver {
  final B5HostApi api = B5HostApi();
  final B14HostApi _b14Api = B14HostApi();
  final C1HostApi _c1Api = C1HostApi();
  final B2HostApi _b2Api = B2HostApi();
  final C2HostApi _c2Api = C2HostApi();

  /// Tracking section state (upstream 483c3aba4c). The snapshot is the
  /// B14 "全部" filter (filterIndex 0, LIST_ORDER); Dart re-sorts it
  /// into agenda order and groups it under date headers, mirroring the
  /// native FollowingActivity calendar. Null while the first fetch is
  /// still in flight (or when it failed): the section is omitted.
  B14FollowingScreen? _tracking;

  /// History/today section state (upstream ProfileStats history/today
  /// slice: ProfileFragment HISTORY card + OVERVIEW today page). One
  /// B5 snapshot from the host (getProfileHistoryStats); null while
  /// the first fetch is still in flight (or when it failed): both
  /// cards are omitted. Best-effort like the tracking snapshot — a
  /// failed refetch keeps the previous snapshot rather than flashing
  /// the cards away.
  B5ProfileHistoryStats? _historyStats;

  /// "$identityKey:$action" for tracking actions currently in flight;
  /// the matching button is disabled until the host call settles
  /// (B14 precedent).
  final Set<String> _trackingBusy = <String>{};

  /// "我的" cards state (upstream ProfileStats/ProfileLayout slice,
  /// see b5_profile_cards.dart). Null while the first fetch is still
  /// in flight (or when it failed): the whole cards block is omitted,
  /// same best-effort contract as the tracking snapshot.
  B5ProfileStats? _profileStats;
  B5ProfileLayout? _profileLayout;

  /// AI 观影报告按钮状态（上游 9435fc86 #22；2026-12-15 用户定从
  /// 个性设置页挪到本页）：null 时按钮缺席（开关关或首取失败），
  /// 不影响本页其它卡。
  B5AiReportState? _aiReport;

  /// Set once the first _load() attempt has settled (success or
  /// failure): while it is false the page shows a spinner; after it,
  /// a null stats only omits the stats-gated cards — the tracking /
  /// history / today sections come from their own snapshots and
  /// still render (B5 best-effort contract; the run 91 bug was that
  /// a null stats blanked the whole page with "加载失败" instead).
  /// The full-page retry shows only when every snapshot failed.
  bool _statsDone = false;

  /// Watching posters (C2 history snapshot, in-progress only, max 4)
  /// and the favorites count (B2 keep snapshot). Reused snapshots,
  /// not a new host aggregation.
  List<C2HistoryItem> _watching = <C2HistoryItem>[];
  int _keepCount = 0;

  /// Scroll-fold (upstream 2b3059f5a9, Flutter side): the "我的"
  /// header row already scrolls away inside the SingleChildScrollView
  /// and the AppBar title stays as the small title — only the
  /// back-to-top pill was missing. Past 300dp it appears top-right;
  /// tapping it scrolls to the top. No bottom-bar forwarding:
  /// '/profile' has no bar (upstream ProfileActivity has none
  /// either).
  final ScrollController _scrollController = ScrollController();
  final ValueNotifier<bool> _showBackTop = ValueNotifier<bool>(false);

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _scrollController.addListener(_onScroll);
    _load();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _scrollController.removeListener(_onScroll);
    _scrollController.dispose();
    _showBackTop.dispose();
    super.dispose();
  }

  /// Back-to-top past 300dp of scroll. Notifier only, so the cards
  /// below never rebuild on scroll.
  void _onScroll() {
    if (!_scrollController.hasClients) return;
    final bool show = _scrollController.offset > 300;
    if (_showBackTop.value != show) _showBackTop.value = show;
  }

  void _scrollToTop() {
    if (_scrollController.hasClients) {
      _scrollController.animateTo(
        0,
        duration: const Duration(milliseconds: 300),
        curve: Curves.easeOut,
      );
    }
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // A card action may have changed following/history state while
    // this page was covered; refresh when we come back (B14
    // precedent).
    if (state == AppLifecycleState.resumed) _load();
  }

  /// Loads every snapshot, each best-effort and independent: a
  /// channel break in one must not hide the cards the others
  /// already filled, and a failed refetch keeps the previous
  /// snapshot rather than flashing the cards away.
  Future<void> _load() async {
    // This page owns the liquid-glass cards; every reload follows a
    // possible glass/theme change, so refresh the global UI config
    // alongside (fire-and-forget; it never throws).
    loadUiConfig();
    // Tracking snapshot (B14 "全部"): best-effort and independent of
    // the other cards — a channel break here must not hide
    // them, and a failed refetch keeps the previous snapshot rather
    // than flashing the section away. The full following page stays
    // reachable from the section header either way.
    try {
      final B14FollowingScreen tracking = await _b14Api.getFollowing(0);
      if (!mounted) return;
      setState(() => _tracking = tracking);
    } catch (_) {
      // Section stays as it was (absent on first load).
    }
    // History/today snapshot: same best-effort contract as tracking —
    // a channel break here must not hide the other cards, and a
    // failed refetch keeps the previous snapshot.
    try {
      final B5ProfileHistoryStats stats =
          await api.getProfileHistoryStats();
      if (!mounted) return;
      setState(() => _historyStats = stats);
    } catch (_) {
      // Cards stay as they were (absent on first load).
    }
    // Profile cards (B5ProfileStats + B5ProfileLayout): same
    // best-effort contract as tracking — a channel break here must
    // not hide the other cards, and a failed refetch keeps the
    // previous snapshot rather than flashing the cards away.
    try {
      final B5ProfileStats stats = await api.getProfileStats();
      if (!mounted) return;
      setState(() => _profileStats = stats);
    } catch (_) {
      // Cards stay as they were (absent on first load).
    }
    // AI report button state: same best-effort contract as the
    // other snapshots — a channel break here must not hide the
    // cards, and a failed refetch keeps the previous state.
    try {
      final B5AiReportState report = await api.getAiReportState();
      if (!mounted) return;
      setState(() => _aiReport = report);
    } catch (_) {
      // Button stays as it was (absent on first load).
    }
    try {
      final B5ProfileLayout layout = await api.getProfileLayout();
      if (!mounted) return;
      setState(() => _profileLayout = layout);
    } catch (_) {
      // Default order (all visible, square tile) is used instead.
    }
    // Watching + favorites reuse the existing C2/B2 snapshots (see
    // the field docs above): one extra History.getForDisplay() pass
    // per load, same cost as the history-stats snapshot.
    try {
      final B2KeepScreen keep = await _b2Api.getKeep();
      if (!mounted) return;
      setState(() => _keepCount = keep.items.length);
    } catch (_) {
      // Favorites tile falls back to 0.
    }
    try {
      final C2HistoryScreen history = await _c2Api.getHistory();
      if (!mounted) return;
      setState(
        () => _watching = history.items
            .where(
              (C2HistoryItem i) =>
                  i.positionMs > 0 &&
                  i.durationMs > 0 &&
                  i.positionMs < i.durationMs,
            )
            .take(4)
            .toList(),
      );
    } catch (_) {
      // Watching tile/poster section stays empty.
    }
    if (mounted) setState(() => _statsDone = true);
  }

  Future<void> _onBack() async {
    await _c1Api.closeScreen();
  }

  @override
  Widget build(BuildContext context) {
    final B5ProfileStats? stats = _profileStats;
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (bool didPop, Object? result) {
        if (didPop) return;
        _onBack();
      },
      child: Scaffold(
        appBar: AppBar(
          backgroundColor: Colors.transparent,
          flexibleSpace: const GlassSurface(
            keepBlurWhileScrolling: true,
            child: SizedBox.expand(),
          ),
          leading: IconButton(
            icon: const Icon(Icons.arrow_back),
            onPressed: _onBack,
          ),
          title: Text(stats?.pageTitle ?? '我的'),
        ),
        // Best-effort like B5: a single failed snapshot must not
        // blank the page — the sections whose snapshots arrived
        // still render (see _standaloneSections). The "加载失败" +
        // "重试" screen shows only when every snapshot failed.
        body: !_statsDone
            ? const Center(child: CircularProgressIndicator())
            : _profileStats == null &&
                    _tracking == null &&
                    _historyStats == null
                ? Center(
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        const Text('加载失败'),
                        TextButton(
                          onPressed: _load,
                          child: const Text('重试'),
                        ),
                      ],
                    ),
                  )
                : Stack(
                    children: [
                      SingleChildScrollView(
                        controller: _scrollController,
                        padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: _profileSectionWidgets(),
                        ),
                      ),
                      ValueListenableBuilder<bool>(
                        valueListenable: _showBackTop,
                        builder: (BuildContext context, bool show, Widget? _) {
                          return Positioned(
                            top: 8,
                            right: 16,
                            child: AnimatedOpacity(
                              opacity: show ? 1 : 0,
                              duration: const Duration(milliseconds: 150),
                              child: IgnorePointer(
                                ignoring: !show,
                                child: _BackTopButton(
                                  onPressed: _scrollToTop,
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
  }

  // ------------------------------------------------------------------
  // "我的" cards block (upstream ProfileFragment.render, L245–316):
  // header row (page title + calendar icon + manage button) + the
  // visible cards in layout order.
  // ------------------------------------------------------------------

  /// Fallback when the stats snapshot failed (B5 best-effort
  /// contract, run 90 standalone order: tracking, history, today):
  /// the stats-gated cards are absent, but the tracking / history /
  /// today sections come from their own snapshots and still render
  /// instead of blanking the page. The today page gets the same Card
  /// shell the run 90 standalone section had (_buildTodayPage is
  /// card-less — the overview pager supplies the shell there). A
  /// "重新加载" button stays at the end so a degraded page can
  /// recover the full cards without leaving.
  List<Widget> _standaloneSections() {
    final List<Widget> out = <Widget>[];
    // AI 报告按钮在今天统计卡内（_buildTodayPage 底部）；今天卡
    // 缺席时才退回顶部整行，入口不丢。
    if (_historyStats == null) {
      final Widget? aiReport = _aiReportButton();
      if (aiReport != null) out.add(aiReport);
    }
    if (_tracking != null) out.add(_buildTrackingSection(_tracking!));
    if (_historyStats != null) {
      out.add(_buildHistorySection(_historyStats!));
      out.add(
        Card(
          margin: const EdgeInsets.only(bottom: 14),
          color: glassButtonColor(
            context,
            Theme.of(context).colorScheme.surfaceContainerLow,
          ),
          shape: glassFrameShape(context, 12),
          child: Padding(
            padding: const EdgeInsets.all(16),
            child: _buildTodayPage(_historyStats!),
          ),
        ),
      );
    }
    out.add(
      Padding(
        padding: const EdgeInsets.only(top: 8),
        child: TextButton(
          onPressed: _load,
          child: const Text('重新加载'),
        ),
      ),
    );
    return out;
  }

  /// The cards block in layout order. Tiles pair two per row
  /// (upstream pendingRow); a watching poster section breaks the row
  /// and takes the full width; HISTORY is owned by
  /// profile-history-stats (landed be76fb98) and renders at the
  /// 'history' key; the OVERVIEW today page comes from the same
  /// snapshot via the pager's todayPage.
  List<Widget> _profileSectionWidgets() {
    final B5ProfileStats? stats = _profileStats;
    if (stats == null) return _standaloneSections();
    final B5ProfileLayout layout = _profileLayout ??
        B5ProfileLayout(
          order: kProfileCardOrder,
          hidden: <String>[],
          watchingTileMode: 'square',
        );
    final List<String> visible = layout.order
        .where((String key) => !layout.hidden.contains(key))
        .toList();
    final List<Widget> out = <Widget>[_profileHeaderRow(stats)];
    // AI 报告按钮在今天统计卡内（_buildTodayPage 底部）；概览卡
    // 被隐藏或今天快照缺席时才退回页眉下整行，入口不丢。
    if (!visible.contains('overview') || _historyStats == null) {
      final Widget? aiReport = _aiReportButton();
      if (aiReport != null) out.add(aiReport);
    }
    if (visible.isEmpty) {
      out.add(
        Padding(
          padding: const EdgeInsets.only(bottom: 14),
          child: Text(stats.allHiddenText),
        ),
      );
      out.add(_profileManageButton(stats));
      return out;
    }
    final bool showTop3 =
        visible.contains('trend1') || visible.contains('trend2');
    final List<Widget> pendingTiles = <Widget>[];
    void flushTiles() {
      if (pendingTiles.isEmpty) return;
      out.add(_profileTileRow(pendingTiles));
      pendingTiles.clear();
    }

    for (final String key in visible) {
      if (key == 'watching' &&
          layout.watchingTileMode == 'poster' &&
          _watching.isNotEmpty) {
        flushTiles();
        out.add(
          ProfileWatchingPosterSection(
            stats: stats,
            watching: _watching,
            onOpenHistory: () =>
                Navigator.of(context).pushNamed('/history'),
            onTileModeMenu: _openWatchingTileModeMenu,
          ),
        );
        continue;
      }
      if (isProfileTileCard(key)) {
        final Widget? tile = _profileTileWidget(key, stats);
        if (tile == null) continue;
        pendingTiles.add(tile);
        if (pendingTiles.length == 2) flushTiles();
        continue;
      }
      flushTiles();
      switch (key) {
        case 'calendar':
          out.add(
            ProfileCalendarCard(
              stats: stats,
              onOpenCalendar: () =>
                  Navigator.of(context).pushNamed('/following/calendar'),
            ),
          );
        case 'history':
          // HISTORY card (profile-history-stats, landed be76fb98):
          // contribution grid + open-history link, from the
          // B5ProfileHistoryStats snapshot; it renders here so its
          // position follows profile_card_order.
          if (_historyStats != null) {
            out.add(_buildHistorySection(_historyStats!));
          }
        case 'tracking':
          if (_tracking != null) {
            out.add(_buildTrackingSection(_tracking!));
          }
        case 'overview':
          out.add(
            ProfileOverviewCard(
              stats: stats,
              // Today page (profile-history-stats, landed be76fb98):
              // the former standalone today card, without its Card
              // wrapper, as the pager's first page — today / week /
              // last-7-days, 3 dots, as upstream.
              todayPage: _historyStats == null
                  ? null
                  : _buildTodayPage(_historyStats!),
              pagerHeight: _aiReportVisible ? 256 : 200,
              onOpenHistory: () =>
                  Navigator.of(context).pushNamed('/history'),
            ),
          );
        case 'month':
          out.add(
            ProfileMonthCard(
              stats: stats,
              showTop3: showTop3,
              onOpenHistory: () =>
                  Navigator.of(context).pushNamed('/history'),
            ),
          );
        case 'genres':
          out.add(ProfileGenresCard(stats: stats));
        default:
          break;
      }
    }
    flushTiles();
    // Manage button below the cards (upstream fragment_profile.xml:
    // tonal button under cardContainer, text profile_manage_modules).
    // It stays visible even when every card is hidden (see the
    // empty branch above), so the user can always bring cards back.
    out.add(_profileManageButton(stats));
    return out;
  }

  bool get _aiReportVisible =>
      _aiReport != null && _aiReport!.visible;

  /// AI 观影报告入口（整行描边按钮；常态在今天统计卡内底部，
  /// [inCard] 时贴卡内边距；开关关或状态未到时缺席）。
  Widget? _aiReportButton({bool inCard = false}) {
    final B5AiReportState? report = _aiReport;
    if (report == null || !report.visible) return null;
    return Padding(
      padding: inCard
          ? const EdgeInsets.only(top: 14)
          : const EdgeInsets.only(top: 8, bottom: 14),
      child: SizedBox(
        width: double.infinity,
        child: OutlinedButton.icon(
          onPressed: () => api.openAiReport(),
          icon: const Icon(Icons.assessment_outlined),
          label: Text(report.buttonTitle),
        ),
      ),
    );
  }

  Widget _profileManageButton(B5ProfileStats stats) {
    return Padding(
      padding: const EdgeInsets.only(top: 2, bottom: 14),
      child: Center(
        child: FilledButton.tonalIcon(
          onPressed: _openProfileEditor,
          icon: const Icon(Icons.tune),
          label: Text(stats.manageModulesLabel),
        ),
      ),
    );
  }

  /// One tile row: tiles share the row and stretch to the same
  /// height (upstream tileLayoutParams MATCH_PARENT); a lone tile
  /// takes the full row width (upstream weighted LinearLayout).
  Widget _profileTileRow(List<Widget> tiles) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 14),
      child: IntrinsicHeight(
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: <Widget>[
            for (int i = 0; i < tiles.length; i++) ...<Widget>[
              if (i > 0) const SizedBox(width: 12),
              Expanded(child: tiles[i]),
            ],
          ],
        ),
      ),
    );
  }

  /// Header row above the cards: page title ("我的") + calendar icon
  /// (opens the following calendar). Upstream fragment_profile.xml
  /// header: title + calendarBtn; the manage button lives below the
  /// cards (see _profileManageButton).
  Widget _profileHeaderRow(B5ProfileStats stats) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return Padding(
      padding: const EdgeInsets.only(bottom: 4),
      child: Row(
        children: <Widget>[
          Expanded(
            child: Text(
              stats.pageTitle,
              style: const TextStyle(
                fontSize: 20,
                fontWeight: FontWeight.bold,
              ),
            ),
          ),
          IconButton(
            icon: const Icon(Icons.calendar_month_outlined),
            color: scheme.onSurfaceVariant,
            onPressed: () =>
                Navigator.of(context).pushNamed('/following/calendar'),
          ),
        ],
      ),
    );
  }

  /// One tile widget for a tile key, or null when the tile hides
  /// itself for lack of data (upstream buildTile: watching with no
  /// in-progress items, trend tiles with no genre data).
  Widget? _profileTileWidget(String key, B5ProfileStats stats) {
    switch (key) {
      case 'favorites':
        return ProfileFavoritesTile(
          stats: stats,
          keepCount: _keepCount,
          onOpenKeep: () => Navigator.of(context).pushNamed('/keep'),
        );
      case 'watching':
        if (_watching.isEmpty) return null;
        return ProfileWatchingTile(
          stats: stats,
          watching: _watching,
          onOpenHistory: () =>
              Navigator.of(context).pushNamed('/history'),
          onTileModeMenu: _openWatchingTileModeMenu,
        );
      case 'trend1':
        if (stats.genreTrends.isEmpty) return null;
        return ProfileTrendTile(
          trend: stats.genreTrends[0],
          stats: stats,
        );
      case 'trend2':
        if (stats.genreTrends.length < 2) return null;
        return ProfileTrendTile(
          trend: stats.genreTrends[1],
          stats: stats,
        );
      default:
        return null;
    }
  }

  void _openProfileEditor() {
    final B5ProfileStats? stats = _profileStats;
    if (stats == null) return;
    final B5ProfileLayout layout = _profileLayout ??
        B5ProfileLayout(
          order: kProfileCardOrder,
          hidden: <String>[],
          watchingTileMode: 'square',
        );
    // The editor saves on every dismiss (upstream onDismiss), so the
    // sheet call is fire-and-forget here; the save callback below
    // persists + re-renders.
    unawaited(
      showProfileLayoutEditor(context, stats, layout, _saveProfileLayout),
    );
  }

  Future<void> _saveProfileLayout(B5ProfileLayout layout) async {
    setState(() => _profileLayout = layout);
    try {
      await api.saveProfileLayout(layout);
    } catch (_) {
      // The layout still renders from the saved Dart state; the
      // host write is best-effort (a failed write only loses the
      // change on the next cold start).
    }
  }

  void _openWatchingTileModeMenu() {
    final B5ProfileStats? stats = _profileStats;
    if (stats == null) return;
    final String current = _profileLayout?.watchingTileMode ?? 'square';
    unawaited(
      showProfileTileModeMenu(context, stats, current, _setWatchingTileMode),
    );
  }

  void _setWatchingTileMode(String mode) {
    final B5ProfileLayout layout = _profileLayout ??
        B5ProfileLayout(
          order: kProfileCardOrder,
          hidden: <String>[],
          watchingTileMode: 'square',
        );
    _saveProfileLayout(
      B5ProfileLayout(
        order: layout.order,
        hidden: layout.hidden,
        watchingTileMode: mode,
      ),
    );
  }

  // ------------------------------------------------------------------
  // Tracking section (upstream 483c3aba4c, ProfileFragment
  // buildTrackingSection + trackingListener): expanded by default —
  // the cards are shown whenever the snapshot has rows, with no
  // collapse state, exactly like upstream. The header opens the full
  // following page ('/following', the fork equivalent of
  // FollowingActivity.start); a card tap opens the native detail
  // dialog and its five actions; the buttons run the same eight
  // operations as the B14 page, through the same B14 host calls.
  // ------------------------------------------------------------------

  void _openFollowingPage() {
    Navigator.of(context).pushNamed('/following');
  }

  void _showTrackingMessage(String message) {
    if (message.isEmpty || !mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(message)),
    );
  }

  bool _isTrackingBusy(B14FollowingItem item, String action) =>
      _trackingBusy.contains('${item.identityKey}:$action');

  /// Runs one card action with its button disabled until the host call
  /// settles; double taps cannot start the same action twice (B14
  /// _runRowAction precedent).
  Future<void> _runTrackingAction(
    B14FollowingItem item,
    String action,
    Future<void> Function() run,
  ) async {
    final String key = '${item.identityKey}:$action';
    if (_trackingBusy.contains(key)) return;
    setState(() => _trackingBusy.add(key));
    try {
      await run();
    } catch (_) {
      // Each action reloads below, showing host truth either way.
    } finally {
      if (mounted) setState(() => _trackingBusy.remove(key));
    }
  }

  Future<void> _onTrackingTap(B14FollowingItem item) async {
    await _runTrackingAction(item, 'detail', () async {
      await _b14Api.openDetail(item.identityKey);
      await _load();
    });
  }

  Future<void> _onTrackingContinue(B14FollowingItem item) async {
    await _runTrackingAction(item, 'continue', () async {
      // Fire-and-forget: the host starts the player/detail Activity;
      // the resumed refetch covers the return (B14 precedent).
      await _b14Api.continuePlay(item.identityKey);
    });
  }

  Future<void> _onTrackingCheck(B14FollowingItem item) async {
    await _runTrackingAction(item, 'check', () async {
      await _b14Api.checkItem(item.identityKey);
      await _load();
    });
  }

  Future<void> _onTrackingRead(B14FollowingItem item) async {
    await _runTrackingAction(item, 'read', () async {
      await _b14Api.markRead(item.identityKey);
      await _load();
    });
  }

  Future<void> _onTrackingToggleNotify(B14FollowingItem item) async {
    await _runTrackingAction(item, 'notify', () async {
      final B14ActionResult result =
          await _b14Api.toggleNotify(item.identityKey);
      _showTrackingMessage(result.message);
      await _load();
    });
  }

  Future<void> _onTrackingNextSeason(B14FollowingItem item) async {
    await _runTrackingAction(item, 'nextSeason', () async {
      // No scroll-to here (B14 keeps row keys + a ScrollController
      // for it; this page is a plain SingleChildScrollView): the new
      // season appears in the reloaded list.
      await _b14Api.followNextSeason(item.identityKey);
      await _load();
    });
  }

  Future<void> _onTrackingChangeSource(B14FollowingItem item) async {
    await _runTrackingAction(item, 'changeSource', () async {
      // Fire-and-forget: the host opens the search page; the resumed
      // refetch covers the return (B14 precedent).
      await _b14Api.changeSource(item.identityKey);
    });
  }

  Future<void> _onTrackingDelete(B14FollowingItem item) async {
    await _runTrackingAction(item, 'delete', () async {
      await _b14Api.deleteItem(item.identityKey);
      await _load();
    });
  }

  static DateTime _trackingDayStart(DateTime d) =>
      DateTime(d.year, d.month, d.day);

  /// The item's air day (local midnight), or null when unscheduled —
  /// native FollowingAgenda.airDayStart (B14 _airDay precedent).
  static DateTime? _trackingAirDay(B14FollowingItem item) {
    if (item.nextAirAtMs <= 0) return null;
    return _trackingDayStart(
      DateTime.fromMillisecondsSinceEpoch(item.nextAirAtMs),
    );
  }

  /// All rows in timeline order (native AGENDA_ORDER, upstream
  /// TRACKING_AGENDA_ORDER): air day ascending, unscheduled last;
  /// ties keep the snapshot's LIST_ORDER (index decoration — Dart's
  /// sort is not stable). B14 _agendaVisible precedent, "全部" tab.
  List<B14FollowingItem> _trackingAgendaOrder(B14FollowingScreen screen) {
    final List<B14FollowingItem> items = List<B14FollowingItem>.of(
      screen.items,
    );
    final List<int> order = List<int>.generate(items.length, (int i) => i);
    order.sort((int a, int b) {
      final int ka = _trackingAirDay(items[a])?.millisecondsSinceEpoch ??
          0x7fffffffffffffff;
      final int kb = _trackingAirDay(items[b])?.millisecondsSinceEpoch ??
          0x7fffffffffffffff;
      if (ka != kb) return ka.compareTo(kb);
      return a.compareTo(b);
    });
    return [for (final int i in order) items[i]];
  }

  /// Date-group header label (B14 _headerLabel precedent, mirroring
  /// upstream trackingHeaderLabel: today / tomorrow / weekday, with
  /// the host's unscheduled label for undated rows).
  String _trackingHeaderLabel(
    B14FollowingScreen screen,
    DateTime? day,
    DateTime today,
  ) {
    if (day == null) return screen.agendaUnscheduledLabel;
    final String date = '${day.month}月${day.day}日';
    if (day == today) return '${screen.agendaTodayLabel} · $date';
    if (day == DateTime(today.year, today.month, today.day + 1)) {
      return '${screen.agendaTomorrowLabel} · $date';
    }
    const List<String> weekdayChars = ['一', '二', '三', '四', '五', '六', '日'];
    return '$date 星期${weekdayChars[day.weekday - 1]}';
  }

  /// The grouped timeline: one _B23AgendaHeader per air day, followed
  /// by that day's cards; the unscheduled group comes last (native
  /// withHeaders / upstream withTrackingHeaders).
  List<Object> _trackingGroupedEntries(
    B14FollowingScreen screen,
    List<B14FollowingItem> visible,
    DateTime today,
  ) {
    final List<(DateTime?, List<B14FollowingItem>)> groups =
        <(DateTime?, List<B14FollowingItem>)>[];
    for (final B14FollowingItem item in visible) {
      final DateTime? day = _trackingAirDay(item);
      if (groups.isEmpty || groups.last.$1 != day) {
        groups.add((day, <B14FollowingItem>[item]));
      } else {
        groups.last.$2.add(item);
      }
    }
    return [
      for (final (DateTime? day, List<B14FollowingItem> groupItems)
          in groups) ...[
        _B23AgendaHeader(
          _trackingHeaderLabel(screen, day, today),
          groupItems.length,
        ),
        ...groupItems,
      ],
    ];
  }

  /// The tracking section: header (title + chevron, opens the full
  /// following page) and, when there are rows, the agenda-grouped
  /// cards; when there are none, the host's empty text (upstream
  /// shows its tracking status line in the same place).
  Widget _buildTrackingSection(B14FollowingScreen screen) {
    final DateTime today = _trackingDayStart(DateTime.now());
    final List<B14FollowingItem> visible = _trackingAgendaOrder(screen);
    final List<Object> entries =
        _trackingGroupedEntries(screen, visible, today);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        InkWell(
          onTap: _openFollowingPage,
          child: Padding(
            padding: const EdgeInsets.fromLTRB(0, 8, 0, 4),
            child: Row(
              children: [
                Expanded(
                  child: Text(
                    screen.title,
                    style: const TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.bold,
                    ),
                  ),
                ),
                Icon(
                  Icons.chevron_right,
                  color: Theme.of(context).colorScheme.onSurfaceVariant,
                ),
              ],
            ),
          ),
        ),
        if (visible.isEmpty)
          Padding(
            padding: const EdgeInsets.only(top: 4, bottom: 12),
            child: Text(
              screen.emptyLabel,
              style: TextStyle(
                fontSize: 14,
                color: Theme.of(context).colorScheme.onSurfaceVariant,
              ),
            ),
          )
        else
          for (final Object entry in entries)
            if (entry is _B23AgendaHeader)
              Padding(
                padding: const EdgeInsets.fromLTRB(0, 12, 0, 6),
                child: Row(
                  children: [
                    Text(
                      entry.label,
                      style: const TextStyle(
                        fontSize: 14,
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                    const SizedBox(width: 8),
                    Text(
                      screen.agendaCountFormat
                          .replaceAll(r'%1$d', '${entry.count}'),
                      style: TextStyle(
                        fontSize: 12,
                        color:
                            Theme.of(context).colorScheme.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              )
            else if (entry is B14FollowingItem)
              _B23FollowingCard(
                item: entry,
                continueLabel: screen.continueLabel,
                checkLabel: screen.checkLabel,
                readLabel: screen.readLabel,
                changeSourceLabel: screen.changeSourceLabel,
                deleteLabel: screen.deleteLabel,
                onTap: () => _onTrackingTap(entry),
                onContinue: () => _onTrackingContinue(entry),
                onCheck: () => _onTrackingCheck(entry),
                onRead: () => _onTrackingRead(entry),
                onToggleNotify: () => _onTrackingToggleNotify(entry),
                onNextSeason: () => _onTrackingNextSeason(entry),
                onChangeSource: () => _onTrackingChangeSource(entry),
                onDelete: () => _onTrackingDelete(entry),
                isBusy: (String action) => _isTrackingBusy(entry, action),
              ),
        const SizedBox(height: 4),
      ],
    );
  }

  // ------------------------------------------------------------------
  // History + today sections (upstream ProfileStats history/today
  // slice: ProfileFragment HISTORY card + OVERVIEW today page).
  // Card chrome copies _B23FollowingCard: Card with
  // glassButtonColor + glassFrameShape(12), 16dp padding, 14dp bottom
  // margin. Upstream's grid tap and today-page tap open the 70-day /
  // today activity sheet (ProfileActivitySheetDialog: per-day rows
  // with All / Movies / Series filter + delete); the fork has no
  // sheet, so the history card's taps land on the history page
  // ('/history', the fork equivalent of HistoryActivity.start)
  // instead, and the today card is not tappable — /history is not a
  // today filter, so a tap there would mislead.
  // ------------------------------------------------------------------

  /// Opens the history page ('/history', C2HistoryPage).
  void _openHistoryPage() {
    Navigator.of(context).pushNamed('/history');
  }

  /// History card: 5x14 contribution grid (near 70 days, row-major,
  /// index 0 = 69 days ago top-left, today bottom-right) + the
  /// "open history" link. Upstream ProfileContributionView: a cell is
  /// filled solid #FF6366F1 when that day has any watched hours,
  /// otherwise the surface-container-high grey; 3dp gaps, 2dp radius.
  Widget _buildHistorySection(B5ProfileHistoryStats stats) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final List<double> hours = stats.dailyHours;
    return Card(
      margin: const EdgeInsets.only(bottom: 14),
      color: glassButtonColor(context, scheme.surfaceContainerLow),
      shape: glassFrameShape(context, 12),
      child: InkWell(
        onTap: _openHistoryPage,
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Row(
                children: [
                  Expanded(
                    child: Text(
                      stats.historyTitle,
                      style: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                  ),
                  Icon(
                    Icons.chevron_right,
                    color: scheme.onSurfaceVariant,
                  ),
                ],
              ),
              const SizedBox(height: 12),
              for (int row = 0; row < 5; row++) ...[
                if (row > 0) const SizedBox(height: 3),
                Row(
                  children: [
                    for (int col = 0; col < 14; col++) ...[
                      if (col > 0) const SizedBox(width: 3),
                      Expanded(
                        child: AspectRatio(
                          aspectRatio: 1,
                          child: Container(
                            decoration: BoxDecoration(
                              color:
                                  _historyCellHours(hours, row * 14 + col) > 0
                                      ? const Color(0xFF6366F1)
                                      : scheme.surfaceContainerHigh,
                              borderRadius: BorderRadius.circular(2),
                            ),
                          ),
                        ),
                      ),
                    ],
                  ],
                ),
              ],
              const SizedBox(height: 10),
              Text(
                '${stats.openHistoryLabel} ›',
                style: TextStyle(
                  fontSize: 14,
                  color: scheme.onSurfaceVariant,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  /// Daily watched hours for a grid cell; the snapshot always carries
  /// 70 entries, but a short list must not throw.
  static double _historyCellHours(List<double> hours, int index) =>
      index < hours.length ? hours[index] : 0;

  /// Today page of the overview pager: big watched-hours number,
  /// movie/series counts and the 24-slot day bar (upstream OVERVIEW
  /// today page, without its Card wrapper — the pager supplies the
  /// card shell; tapping the page opens the history page). The bar
  /// copies ProfileDotsChartView: a watched hour is an orange
  /// #FFF59E0B vertical bar (height ∝ hours / max, min 8dp), an
  /// unwatched hour a small grey dot at the bottom; the axis labels
  /// only 00:00 / 12:00 / 24:00. The date label is Dart-formatted
  /// ('12月6日', _trackingHeaderLabel precedent).
  Widget _buildTodayPage(B5ProfileHistoryStats stats) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final DateTime now = DateTime.now();
    final String dateLabel = '${now.month}月${now.day}日';
    final List<double> hourly = stats.todayHourly;
    double max = 0;
    for (final double h in hourly) {
      if (h > max) max = h;
    }
    if (max <= 0) max = 1;
    return GestureDetector(
      onTap: _openHistoryPage,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  stats.todayTitle,
                  style: const TextStyle(
                    fontSize: 16,
                    fontWeight: FontWeight.bold,
                  ),
                ),
              ),
              Text(
                dateLabel,
                style: TextStyle(
                  fontSize: 13,
                  color: scheme.onSurfaceVariant,
                ),
              ),
            ],
          ),
          const SizedBox(height: 6),
          Text.rich(
            TextSpan(
              children: [
                TextSpan(
                  text: stats.todayHours.toStringAsFixed(2),
                  style: const TextStyle(
                    fontSize: 22,
                    fontWeight: FontWeight.bold,
                  ),
                ),
                TextSpan(
                  text: ' ${stats.hoursUnit}',
                  style: TextStyle(
                    fontSize: 13,
                    color: scheme.onSurfaceVariant,
                  ),
                ),
              ],
            ),
          ),
          const SizedBox(height: 4),
          Row(
            crossAxisAlignment: CrossAxisAlignment.center,
            children: [
              Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  _todayCountLine(
                    stats.todayMovies,
                    stats.moviesUnit,
                    scheme,
                  ),
                  _todayCountLine(
                    stats.todaySeries,
                    stats.seriesUnit,
                    scheme,
                  ),
                ],
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Column(
                  children: [
                    SizedBox(
                      height: 76,
                      child: Row(
                        crossAxisAlignment: CrossAxisAlignment.end,
                        children: [
                          for (int i = 0; i < 24; i++)
                            Expanded(
                              child: _todayHourSlot(
                                i < hourly.length ? hourly[i] : 0,
                                max,
                                scheme,
                              ),
                            ),
                        ],
                      ),
                    ),
                    const SizedBox(height: 4),
                    Row(
                      children: [
                        for (int i = 0; i < 24; i++)
                          Expanded(
                            child: Text(
                              _todayHourLabel(i),
                              style: TextStyle(
                                fontSize: 11,
                                color: scheme.onSurfaceVariant,
                              ),
                              textAlign: TextAlign.center,
                              // Each slot is 1/24 of the bar, narrower
                              // than "00:00" at 11sp — without this the
                              // label wrapped into stacked fragments.
                              softWrap: false,
                              overflow: TextOverflow.visible,
                            ),
                          ),
                      ],
                    ),
                  ],
                ),
              ),
            ],
          ),
          // AI 观影报告：今天统计卡内底部整行（用户 2026-12-16 定）；
          // 开关关时缺席，卡片照常。按钮自带点击，不触发整卡
          // GestureDetector 的历史页跳转。
          if (_aiReportVisible) _aiReportButton(inCard: true)!,
        ],
      ),
    );
  }

  /// One count line ("N 部电影" / "N 集剧集"): big bold number,
  /// small grey unit (upstream countsColumn/countLine: number 1.55x
  /// of 13sp, unit 13sp).
  static Widget _todayCountLine(int count, String unit, ColorScheme scheme) {
    return Text.rich(
      TextSpan(
        children: [
          TextSpan(
            text: '$count',
            style: const TextStyle(
              fontSize: 20,
              fontWeight: FontWeight.bold,
            ),
          ),
          TextSpan(
            text: ' $unit',
            style: TextStyle(
              fontSize: 13,
              color: scheme.onSurfaceVariant,
            ),
          ),
        ],
      ),
    );
  }

  /// One hour of the day bar: an orange bar when watched, a grey dot
  /// when not (upstream ProfileDotsChartView). The bar is 5dp wide
  /// and at least 8dp tall; the dot is a 5dp circle.
  static Widget _todayHourSlot(double hours, double max, ColorScheme scheme) {
    if (hours <= 0) {
      return Align(
        alignment: Alignment.bottomCenter,
        child: Container(
          width: 5,
          height: 5,
          decoration: BoxDecoration(
            color: scheme.onSurfaceVariant,
            shape: BoxShape.circle,
          ),
        ),
      );
    }
    double height = hours / max * 76;
    if (height < 8) height = 8;
    return Align(
      alignment: Alignment.bottomCenter,
      child: Container(
        width: 5,
        height: height,
        decoration: BoxDecoration(
          color: const Color(0xFFF59E0B),
          borderRadius: BorderRadius.circular(2.5),
        ),
      ),
    );
  }

  /// Axis labels (upstream hourLabels): only 00:00 / 12:00 / 24:00.
  static String _todayHourLabel(int hour) {
    switch (hour) {
      case 0:
        return '00:00';
      case 12:
        return '12:00';
      case 23:
        return '24:00';
      default:
        return '';
    }
  }

}

/// Back-to-top pill (upstream ScrollFoldHelper backTopBtn, Flutter
/// side): up arrow + "回到顶部", 13sp, over the scroll content's top
/// right. The label is hardcoded: the fork's Flutter pages take all
/// locale strings from host snapshots and no snapshot carries a
/// back-to-top string (upstream @string/back_to_top has no Pigeon
/// field); adding one would need a native snapshot change for a
/// single label. Per-batch local copy, not shared, so this batch
/// stays independently revertible.
class _BackTopButton extends StatelessWidget {
  const _BackTopButton({required this.onPressed});

  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    // Shared floating-chrome treatment: follows the theme scheme
    // and the interface style (原生 keeps the historical
    // surfaceContainerHighest pill).
    return PressScale(
      pressedScale: 0.94,
      borderRadius: BorderRadius.circular(999),
      child: StyleBackTopPill(onPressed: onPressed),
    );
  }
}

/// One date-group header in the tracking timeline (label + show
/// count), mirroring the native FollowingAdapter.Header. Duplicated
/// from B14's _AgendaHeader: B14's is file-private, and per-batch
/// independence keeps B5 revertible without touching B14 code.
class _B23AgendaHeader {
  const _B23AgendaHeader(this.label, this.count);

  final String label;
  final int count;
}

/// One tracking card: 86x120 image + text column + one horizontal row
/// of action buttons. Duplicated from B14's _FollowingCard (same
/// layout, lines and buttons, mirroring item_following.xml: 16dp card
/// padding, 14dp bottom margin) with two placement adjustments: the
/// card margins drop the 16dp sides because this page's
/// SingleChildScrollView already pads 16dp, and the card has no row
/// key — B14 keeps keys only to scroll to a newly followed season,
/// which this section does not do.
class _B23FollowingCard extends StatelessWidget {
  const _B23FollowingCard({
    required this.item,
    required this.continueLabel,
    required this.checkLabel,
    required this.readLabel,
    required this.changeSourceLabel,
    required this.deleteLabel,
    required this.onTap,
    required this.onContinue,
    required this.onCheck,
    required this.onRead,
    required this.onToggleNotify,
    required this.onNextSeason,
    required this.onChangeSource,
    required this.onDelete,
    required this.isBusy,
  });

  final B14FollowingItem item;

  /// The five row action labels live on the screen snapshot, not on
  /// the item; the parent passes them down.
  final String continueLabel;
  final String checkLabel;
  final String readLabel;
  final String changeSourceLabel;
  final String deleteLabel;
  final VoidCallback onTap;
  final VoidCallback onContinue;
  final VoidCallback onCheck;
  final VoidCallback onRead;
  final VoidCallback onToggleNotify;
  final VoidCallback onNextSeason;
  final VoidCallback onChangeSource;
  final VoidCallback onDelete;
  final bool Function(String action) isBusy;

  @override
  Widget build(BuildContext context) {
    final TextStyle secondary = TextStyle(
      fontSize: 13,
      color: Theme.of(context).colorScheme.onSurfaceVariant,
    );
    return Card(
      margin: const EdgeInsets.only(bottom: 14),
      color: glassButtonColor(
        context,
        Theme.of(context).colorScheme.surfaceContainerLow,
      ),
      shape: glassFrameShape(context, 12),
      child: InkWell(
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  SizedBox(
                    width: 86,
                    height: 120,
                    child: PicImage(
                      picUrl: item.picUrl,
                      picReferer: item.picReferer,
                      picCookie: item.picCookie,
                      picUserAgent: item.picUserAgent,
                      picExtraHeadersJson: item.picExtraHeadersJson,
                      fallbackPicUrl: item.fallbackPicUrl,
                      placeholderText: item.placeholderText,
                      placeholderColor: item.placeholderColor,
                      height: 120,
                    ),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Row(
                          children: [
                            Expanded(
                              child: Text(
                                item.title,
                                style: const TextStyle(
                                  fontSize: 16,
                                  fontWeight: FontWeight.bold,
                                ),
                                maxLines: 1,
                                overflow: TextOverflow.ellipsis,
                              ),
                            ),
                            if (item.badgeVisible) ...[
                              const SizedBox(width: 8),
                              GlassSurface(
                                solidColor: Theme.of(context)
                                    .colorScheme
                                    .primaryContainer,
                                borderRadius: BorderRadius.circular(10),
                                padding: const EdgeInsets.symmetric(
                                  horizontal: 8,
                                  vertical: 2,
                                ),
                                child: Text(
                                  item.badgeText,
                                  style: TextStyle(
                                    fontSize: 12,
                                    color: Theme.of(context)
                                        .colorScheme
                                        .onPrimaryContainer,
                                  ),
                                ),
                              ),
                            ],
                          ],
                        ),
                        const SizedBox(height: 4),
                        Text(item.officialLine, style: secondary),
                        if (item.metadataVisible) ...[
                          const SizedBox(height: 2),
                          Text(item.metadataLine, style: secondary),
                        ],
                        const SizedBox(height: 2),
                        Text(item.sourceLine, style: secondary),
                        const SizedBox(height: 2),
                        Text(item.progressLine, style: secondary),
                        if (item.airLine.isNotEmpty) ...[
                          const SizedBox(height: 2),
                          Text(
                            item.airLine,
                            style: TextStyle(
                              fontSize: 13,
                              fontWeight: FontWeight.w500,
                              color: Theme.of(context).colorScheme.primary,
                            ),
                          ),
                        ],
                        if (item.errorVisible) ...[
                          const SizedBox(height: 2),
                          Text(
                            item.errorText,
                            style: TextStyle(
                              fontSize: 13,
                              color: Theme.of(context).colorScheme.error,
                            ),
                          ),
                        ],
                      ],
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              SingleChildScrollView(
                scrollDirection: Axis.horizontal,
                child: Row(
                  children: [
                    if (item.nextSeasonVisible)
                      _b23TrackingActionButton(
                        context,
                        item.nextSeasonLabel,
                        isBusy('nextSeason'),
                        onNextSeason,
                      ),
                    _b23TrackingActionButton(
                      context,
                      continueLabel,
                      isBusy('continue'),
                      onContinue,
                    ),
                    _b23TrackingActionButton(
                      context,
                      checkLabel,
                      isBusy('check'),
                      onCheck,
                    ),
                    if (item.readVisible)
                      _b23TrackingActionButton(
                        context,
                        readLabel,
                        isBusy('read'),
                        onRead,
                      ),
                    _b23TrackingActionButton(
                      context,
                      item.notifyLabel,
                      isBusy('notify'),
                      onToggleNotify,
                    ),
                    _b23TrackingActionButton(
                      context,
                      changeSourceLabel,
                      isBusy('changeSource'),
                      onChangeSource,
                    ),
                    _b23TrackingActionButton(
                      context,
                      deleteLabel,
                      isBusy('delete'),
                      onDelete,
                    ),
                  ],
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// Per-row tonal action button, duplicating B14's _actionButton
/// (native 38dp tonal MaterialButtons in the card's
/// HorizontalScrollView).
Widget _b23TrackingActionButton(
  BuildContext context,
  String label,
  bool busy,
  VoidCallback onPressed,
) {
  return Padding(
    padding: const EdgeInsets.only(right: 8),
    child: FilledButton.tonal(
      onPressed: busy ? null : onPressed,
      style: FilledButton.styleFrom(
        side: glassFrameSide(context),
        backgroundColor: glassButtonColor(
          context,
          Theme.of(context).colorScheme.secondaryContainer,
        ),
        padding: const EdgeInsets.symmetric(horizontal: 12),
        minimumSize: const Size(0, 38),
        tapTargetSize: MaterialTapTargetSize.shrinkWrap,
      ),
      child: Text(label),
    ),
  );
}

