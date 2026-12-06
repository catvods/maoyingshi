import 'dart:async';
import 'dart:ui' show AppExitResponse, ViewFocusEvent;

import 'package:flutter/services.dart' show PredictiveBackEvent;
import 'package:material_ui/material_ui.dart';

import 'b7_settings_home_page.dart';
import 'ui_glass.dart';
import 'b5_profile_cards.dart';
import 'pigeon/b14_following_messages.g.dart';
import 'pigeon/b2_keep_messages.g.dart';
import 'pigeon/b5_personal_messages.g.dart';
import 'pigeon/c2_messages.g.dart';
import 'widgets/pic_image.dart';
import 'widgets/settings_row.dart';

/// B8 B5: Flutter version of the mobile personal settings page
/// (SettingPersonalFragment, 24 flat rows) and the settings search
/// screen (SettingSearchFragment, the first small text-input surface),
/// as new members of the `/settings` family (plan §4.4). The family
/// shell lives in b3_settings_a_page.dart; this file only adds the two
/// member views, registered under `/settings?member=personal` and
/// `/settings?member=search`.
///
/// Row order, chevrons and icon circles mirror
/// fragment_setting_personal.xml (layout order IS the display order for
/// this page, unlike the enhance page). Every row's title, value text
/// and error flag comes from the host snapshot; Dart only switches on
/// the row key for the icon, circle color, chevron and tap handler.
/// Dialogs stay native and are opened through host calls. Dialog
/// methods are @async on the host, but Dart never awaits them: it
/// attaches a `.then` refetch, so a dialog closed without a change
/// (which completes nothing — there is nothing to refresh) leaves no
/// dangling wait. See the dialog contract in docs/b8-b3-settings-a.md
/// §2.5.
///
/// The search screen keeps its own text input in a Dart TextField (plan
/// §4.5): the host returns the whole search index once, Dart filters it
/// locally with a 300ms debounce, mirroring SettingSearchIndex.search().
/// Tapping a result pushes a migrated family member internally when
/// the host says it is available, and otherwise asks the host to open
/// the native destination (which finishes this screen first).
/// Settings-home rows land in Dart instead: the search view pops back
/// to the settings home and hands the row id to
/// SettingsSearchRowHandoff (docs/b8-search-fix.md).
///
/// The tracking section at the top (upstream 483c3aba4c, ProfileFragment
/// buildTrackingSection): the following-list cards, expanded by default
/// with the calendar-page agenda order and date-group headers, and the
/// same eight card operations. The fork has no ProfileFragment /
/// ProfileStats (native mobile profile page); this page is the fork's
/// personal page, so the section lives here. Data and all eight actions
/// reuse the B14 following API wholesale (B14HostApi.getFollowing(0)
/// + openDetail / continuePlay / followNextSeason / checkItem /
/// markRead / toggleNotify / changeSource / deleteItem) — no new
/// Pigeon snapshot and no host change. Only the card rendering and the
/// agenda sort/group helpers are duplicated here: B14's _FollowingCard,
/// _actionButton and agenda helpers are file-private, and per-batch
/// independence (same precedent as the _B5MemberState mixin below)
/// keeps B5 revertible without touching B14 code.
///
/// The "我的" cards above the settings rows (upstream ProfileFragment,
/// 10 cards + layout editor; see b5_profile_cards.dart): the card
/// order/visibility comes from B5ProfileLayout (host Prefers, same
/// keys as upstream ProfileLayout), the numbers from B5ProfileStats
/// (host aggregation, one pass). Watching posters/count come from the
/// existing C2 history snapshot (in-progress only, max 4) and the
/// favorites count from the existing B2 keep snapshot — no new host
/// aggregation for either. HISTORY + the OVERVIEW today page are
/// owned by profile-history-stats (landed be76fb98) and merged into
/// _profileSectionWidgets (history slot + overview todayPage).
/// The bottom-bar following tab opens this page (upstream
/// b5414850, host side in B11HostApiImpl).
class PersonalSettingsView extends StatefulWidget {
  const PersonalSettingsView({super.key, required this.onBack});

  final VoidCallback onBack;

  @override
  State<PersonalSettingsView> createState() => _PersonalSettingsViewState();
}

class _PersonalSettingsViewState extends State<PersonalSettingsView>
    with _B5MemberState<PersonalSettingsView> {
  B5PersonalSettings? _info;
  String? _error;

  /// Tracking section state (upstream 483c3aba4c). The snapshot is the
  /// B14 "全部" filter (filterIndex 0, LIST_ORDER); Dart re-sorts it
  /// into agenda order and groups it under date headers, mirroring the
  /// native FollowingActivity calendar. Null while the first fetch is
  /// still in flight (or when it failed): the section is omitted and
  /// the settings rows below still render.
  final B14HostApi _b14Api = B14HostApi();
  B14FollowingScreen? _tracking;

  /// History/today section state (upstream ProfileStats history/today
  /// slice: ProfileFragment HISTORY card + OVERVIEW today page). One
  /// B5 snapshot from the host (getProfileHistoryStats); null while
  /// the first fetch is still in flight (or when it failed): both
  /// cards are omitted and the settings rows below still render.
  /// Best-effort like the tracking snapshot — a failed refetch keeps
  /// the previous snapshot rather than flashing the cards away.
  B5ProfileHistoryStats? _historyStats;

  /// AI 观影报告按钮状态（上游 9435fc86 #22）：null 时按钮缺席（开关关或
  /// 首取失败），不影响本页其它区。
  B5AiReportState? _aiReport;

  /// "$identityKey:$action" for tracking actions currently in flight;
  /// the matching button is disabled until the host call settles
  /// (B14 precedent).
  final Set<String> _trackingBusy = <String>{};

  /// "我的" cards state (upstream ProfileStats/ProfileLayout slice,
  /// see b5_profile_cards.dart). Null while the first fetch is still
  /// in flight (or when it failed): the whole cards block is omitted
  /// and the settings rows below still render, same best-effort
  /// contract as the tracking snapshot.
  B5ProfileStats? _profileStats;
  B5ProfileLayout? _profileLayout;

  /// Watching posters (C2 history snapshot, in-progress only, max 4)
  /// and the favorites count (B2 keep snapshot). Reused snapshots,
  /// not a new host aggregation.
  final B2HostApi _b2Api = B2HostApi();
  final C2HostApi _c2Api = C2HostApi();
  List<C2HistoryItem> _watching = <C2HistoryItem>[];
  int _keepCount = 0;

  @override
  void initState() {
    super.initState();
    load();
  }

  @override
  Future<void> load() async {
    // This page owns the liquid-glass rows; every reload follows a
    // possible glass/theme change, so refresh the global UI config
    // alongside (fire-and-forget; it never throws).
    loadUiConfig();
    try {
      final B5PersonalSettings info = await api.getPersonalSettings();
      if (!mounted) return;
      setState(() {
        _info = info;
        _error = null;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() => _error = '加载失败：$e');
    }
    // Tracking snapshot (B14 "全部"): best-effort and independent of
    // the settings rows above — a channel break here must not hide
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
    // a channel break here must not hide the settings rows, and a
    // failed refetch keeps the previous snapshot.
    try {
      final B5ProfileHistoryStats stats =
          await api.getProfileHistoryStats();
      if (!mounted) return;
      setState(() => _historyStats = stats);
    } catch (_) {
      // Cards stay as they were (absent on first load).
    }
    // AI report button state: same best-effort contract as tracking —
    // a channel break here must not hide the settings rows, and a
    // failed refetch keeps the previous state.
    try {
      final B5AiReportState report = await api.getAiReportState();
      if (!mounted) return;
      setState(() => _aiReport = report);
    } catch (_) {
      // Button stays as it was (absent on first load).
    }
    // Profile cards (B5ProfileStats + B5ProfileLayout): same
    // best-effort contract as tracking — a channel break here must
    // not hide the settings rows, and a failed refetch keeps the
    // previous snapshot rather than flashing the cards away.
    try {
      final B5ProfileStats stats = await api.getProfileStats();
      if (!mounted) return;
      setState(() => _profileStats = stats);
    } catch (_) {
      // Cards stay as they were (absent on first load).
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
  }

  // ------------------------------------------------------------------
  // "我的" cards block (upstream ProfileFragment.render, L245–316):
  // header row (page title + calendar icon + manage button) + the
  // visible cards in layout order + the settings rows below (kept
  // after the cards, as item1 did for tracking).
  // ------------------------------------------------------------------

  /// The cards block in layout order. Tiles pair two per row
  /// (upstream pendingRow); a watching poster section breaks the row
  /// and takes the full width; HISTORY is owned by
  /// profile-history-stats (landed be76fb98) and renders at the
  /// 'history' key; the OVERVIEW today page comes from the same
  /// snapshot via the pager's todayPage.
  List<Widget> _profileSectionWidgets() {
    final B5ProfileStats? stats = _profileStats;
    if (stats == null) return <Widget>[];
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


  void _onRowTap(B5PersonalRow row) {
    switch (row.key) {
      case 'searchThread':
        afterDialog(api.openSearchThread());
      case 'following':
        act(() => api.toggleFollowing());
      case 'followingReminder':
        act(() => api.cycleFollowingReminder());
      case 'autoBackup':
        afterDialog(api.openAutoBackup());
      case 'playbackOverlay':
        act(() => api.togglePlaybackOverlay());
      case 'playBackToDetail':
        act(() => api.togglePlayBackToDetail());
      case 'episodeHistory':
        act(() => api.toggleEpisodeHistory());
      case 'globalHistory':
        act(() => api.cycleGlobalHistory());
      case 'interfaceFailover':
        act(() => api.cycleInterfaceFailover());
      case 'playSpeed':
        afterDialog(api.openPlaySpeed());
      case 'groupRule':
        afterDialog(api.openGroupRule());
      case 'searchUi':
        act(() => api.cycleSearchUi());
      case 'searchColumn':
        act(() => api.cycleSearchColumn());
      case 'siteColumn':
        act(() => api.cycleSiteColumn());
      case 'searchResultSort':
        act(() => api.cycleSearchResultSort());
      case 'resetApp':
        api.showResetAppDialog();
      case 'appBranding':
        api.openAppBranding();
      case 'homeTheme':
        api.openHomeTheme();
      case 'touchOptimization':
        act(() => api.toggleTouchOptimization());
      case 'liquidGlass':
        act(() => api.toggleLiquidGlass());
      case 'glassGlobal':
        act(() => api.toggleGlassGlobal());
      case 'dramaCollected':
        act(() => api.toggleShortDramaCollected());
      case 'glassBlur':
        afterDialog(api.openGlassBlur());
      case 'glassDistortion':
        afterDialog(api.openGlassDistortion());
      case 'glassTranslucency':
        afterDialog(api.openGlassTranslucency());
      case 'glassGlobalBlur':
        afterDialog(api.openGlassGlobalBlur());
      case 'glassGlobalTranslucency':
        afterDialog(api.openGlassGlobalTranslucency());
      case 'glassDispersion':
        act(() => api.toggleGlassDispersion());
      case 'glassReset':
        act(() => api.resetGlass());
    }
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
      await load();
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
      await load();
    });
  }

  Future<void> _onTrackingRead(B14FollowingItem item) async {
    await _runTrackingAction(item, 'read', () async {
      await _b14Api.markRead(item.identityKey);
      await load();
    });
  }

  Future<void> _onTrackingToggleNotify(B14FollowingItem item) async {
    await _runTrackingAction(item, 'notify', () async {
      final B14ActionResult result =
          await _b14Api.toggleNotify(item.identityKey);
      _showTrackingMessage(result.message);
      await load();
    });
  }

  Future<void> _onTrackingNextSeason(B14FollowingItem item) async {
    await _runTrackingAction(item, 'nextSeason', () async {
      // No scroll-to here (B14 keeps row keys + a ScrollController
      // for it; this page is a plain SingleChildScrollView): the new
      // season appears in the reloaded list.
      await _b14Api.followNextSeason(item.identityKey);
      await load();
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
      await load();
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

  /// The grouped timeline: one _B5AgendaHeader per air day, followed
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
        _B5AgendaHeader(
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
            if (entry is _B5AgendaHeader)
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
              _B5FollowingCard(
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
  // slice: ProfileFragment HISTORY card + OVERVIEW today page, in
  // page order, below the tracking section and above the settings
  // rows). Card chrome copies _B5FollowingCard: Card with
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
                            ),
                          ),
                      ],
                    ),
                  ],
                ),
              ),
            ],
          ),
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

  @override
  Widget build(BuildContext context) {
    final B5PersonalSettings? info = _info;
    if (_error != null) {
      return errorScaffold(title: '', error: _error!, onBack: widget.onBack);
    }
    if (info == null) {
      return loadingScaffold(title: '', onBack: widget.onBack);
    }
    return rowsScaffold(
      title: info.screenTitle,
      onBack: widget.onBack,
      children: [
        ..._profileSectionWidgets(),
        if (_aiReport != null && _aiReport!.visible)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: SizedBox(
              width: double.infinity,
              child: OutlinedButton.icon(
                onPressed: () => api.openAiReport(),
                icon: const Icon(Icons.assessment_outlined),
                label: Text(_aiReport!.buttonTitle),
              ),
            ),
          ),
        for (final B5PersonalRow row in info.rows)
          SettingsRow(
            icon: _iconFor(row.key),
            iconBackground: _colorFor(row.key),
            title: row.title,
            value: row.text,
            showChevron: _chevronFor(row.key),
            isError: row.hasError,
            onTap: () => _onRowTap(row),
          ),
      ],
    );
  }
}

/// Icon, circle color and chevron per row key, mirroring
/// fragment_setting_personal.xml (material icons approximate the native
/// drawables; B3 V8 same practice). Unknown keys fall back to a plain
/// settings icon with no chevron and no action.
IconData _iconFor(String key) {
  switch (key) {
    case 'searchThread':
    case 'glassBlur':
    case 'glassDistortion':
    case 'glassTranslucency':
    case 'glassGlobalBlur':
    case 'glassGlobalTranslucency':
      return Icons.format_list_numbered;
    case 'followingReminder':
      return Icons.notifications_outlined;
    case 'following':
    case 'episodeHistory':
    case 'globalHistory':
      return Icons.history_outlined;
    case 'autoBackup':
      return Icons.backup_outlined;
    case 'playbackOverlay':
    case 'dramaCollected':
      return Icons.play_arrow_outlined;
    case 'playBackToDetail':
    case 'glassDispersion':
      return Icons.toggle_on;
    case 'interfaceFailover':
    case 'glassReset':
      return Icons.refresh_outlined;
    case 'playSpeed':
      return Icons.speed_outlined;
    case 'groupRule':
    case 'searchColumn':
    case 'siteColumn':
    case 'searchResultSort':
      return Icons.list_outlined;
    case 'searchUi':
      return Icons.search_outlined;
    case 'resetApp':
      return Icons.delete_outline;
    case 'appBranding':
    case 'homeTheme':
    case 'liquidGlass':
    case 'glassGlobal':
      return Icons.palette_outlined;
    case 'touchOptimization':
      return Icons.touch_app_outlined;
    default:
      return Icons.settings_outlined;
  }
}

Color _colorFor(String key) {
  switch (key) {
    case 'searchThread':
    case 'following':
    case 'followingReminder':
    case 'episodeHistory':
    case 'globalHistory':
    case 'playSpeed':
    case 'glassBlur':
    case 'glassDistortion':
    case 'glassTranslucency':
    case 'glassGlobalBlur':
    case 'glassGlobalTranslucency':
      return Colors.orange;
    case 'autoBackup':
    case 'searchUi':
      return Colors.blue;
    case 'playbackOverlay':
    case 'dramaCollected':
    case 'resetApp':
      return Colors.red;
    case 'playBackToDetail':
    case 'interfaceFailover':
    case 'touchOptimization':
    case 'glassDispersion':
    case 'glassReset':
      return Colors.green;
    case 'groupRule':
    case 'searchColumn':
    case 'siteColumn':
    case 'searchResultSort':
      return Colors.deepPurple;
    case 'appBranding':
    case 'homeTheme':
    case 'liquidGlass':
    case 'glassGlobal':
      return Colors.purple;
    default:
      return Colors.grey;
  }
}

bool _chevronFor(String key) {
  switch (key) {
    case 'searchThread':
    case 'playSpeed':
    case 'groupRule':
    case 'resetApp':
    case 'appBranding':
    case 'homeTheme':
    case 'glassBlur':
    case 'glassDistortion':
    case 'glassTranslucency':
    case 'glassGlobalBlur':
    case 'glassGlobalTranslucency':
      return true;
    default:
      return false;
  }
}

/// Settings search (native SettingSearchFragment): the first small
/// text-input surface (plan §4.5). The host returns the whole search
/// index once; this view filters it locally, case-insensitively, on
/// title + subtitle after a 300ms debounce, mirroring
/// SettingSearchIndex.search() (empty query shows the hint, a
/// non-empty query with no match shows the empty text).
///
/// The input owns its state in a Dart TextField (autofocus + search
/// IME action, mirroring the native onResume focus + IME_ACTION_SEARCH
/// hide-keyboard behavior). Whether the keyboard actually appears in
/// the embedded FlutterFragment is the plan's R4 risk, recorded in
/// docs/b8-b5-personal.md §6: if it misbehaves at joint acceptance,
/// B9 stops for a decision.
class SettingSearchView extends StatefulWidget {
  const SettingSearchView({super.key, required this.onBack});

  final VoidCallback onBack;

  @override
  State<SettingSearchView> createState() => _SettingSearchViewState();
}

class _SettingSearchViewState extends State<SettingSearchView>
    with _B5MemberState<SettingSearchView> {
  B5SearchScreen? _info;
  String? _error;
  final TextEditingController _controller = TextEditingController();
  final FocusNode _focusNode = FocusNode();
  Timer? _debounce;
  List<B5SearchEntry> _results = const [];
  bool _searched = false;

  @override
  void initState() {
    super.initState();
    load();
  }

  @override
  void dispose() {
    _debounce?.cancel();
    _controller.dispose();
    _focusNode.dispose();
    super.dispose();
  }

  @override
  Future<void> load() async {
    try {
      final B5SearchScreen info = await api.getSettingSearch();
      if (!mounted) return;
      setState(() {
        _info = info;
        _error = null;
      });
      _applyFilter();
    } catch (e) {
      if (!mounted) return;
      setState(() => _error = '加载失败：$e');
    }
  }

  void _onQueryChanged(String _) {
    _debounce?.cancel();
    _debounce = Timer(const Duration(milliseconds: 300), _applyFilter);
  }

  /// Mirrors SettingSearchIndex.search(): trim, lowercase, substring
  /// match on title + " " + subtitle; an empty query matches nothing.
  void _applyFilter() {
    final B5SearchScreen? info = _info;
    if (info == null || !mounted) return;
    final String needle = _controller.text.trim().toLowerCase();
    if (needle.isEmpty) {
      setState(() {
        _results = const [];
        _searched = false;
      });
      return;
    }
    final List<B5SearchEntry> results = <B5SearchEntry>[];
    for (final B5SearchEntry entry in info.entries) {
      String haystack = entry.title;
      if (entry.subtitle.isNotEmpty) haystack += ' ${entry.subtitle}';
      if (haystack.toLowerCase().contains(needle)) results.add(entry);
    }
    setState(() {
      _results = results;
      _searched = true;
    });
  }

  void _onEntryTap(B5SearchEntry entry) {
    if (entry.rowId.isNotEmpty) {
      // Settings-home row (page -1): land in Dart, without the host.
      // The host round-trip cannot deliver the row (same-route
      // assertion no-op + spent one-shot gates — see
      // docs/b8-search-fix.md), and the row handlers already live in
      // the settings home view. Pop back to the family root first,
      // then request the row: requesting before the pop would push
      // the member above search and the pop would discard it.
      Navigator.of(context).popUntil((Route<dynamic> route) => route.isFirst);
      SettingsSearchRowHandoff.request(entry.rowId);
      return;
    }
    if (entry.flutterAvailable) {
      // Family-internal navigation (plan §4.4): push the migrated
      // member onto the family Navigator; back returns to search.
      final String member = _memberFor(entry.page);
      if (member.isNotEmpty) {
        Navigator.of(context).pushNamed('/$member');
      }
      return;
    }
    // Cross-screen navigation goes through the host (plan §4.4): the
    // host finishes this screen, then opens the native destination.
    // Dart never awaits this call.
    api.openSearchEntry(entry.page, entry.rowId);
  }

  /// HomeActivity fragment index -> family member name. Only members
  /// that live inside the family Navigator are listed; the player page
  /// (2) and the subtitle page (6, a top-level C1 route) always go
  /// through the host instead.
  String _memberFor(int page) {
    switch (page) {
      case 3:
        return 'enhance';
      case 4:
        return 'danmaku';
      case 5:
        return 'personal';
      case 7:
        return 'tmdb';
      case 8:
        return 'ai';
      case 9:
        return 'ad';
      default:
        return '';
    }
  }

  @override
  Widget build(BuildContext context) {
    final B5SearchScreen? info = _info;
    if (_error != null) {
      return errorScaffold(title: '', error: _error!, onBack: widget.onBack);
    }
    if (info == null) {
      return loadingScaffold(title: '', onBack: widget.onBack);
    }
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return Scaffold(
      appBar: AppBar(
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          onPressed: widget.onBack,
        ),
        title: TextField(
          controller: _controller,
          focusNode: _focusNode,
          autofocus: true,
          textInputAction: TextInputAction.search,
          decoration: InputDecoration(
            hintText: info.hintText,
            border: InputBorder.none,
          ),
          onChanged: _onQueryChanged,
          onSubmitted: (_) => _focusNode.unfocus(),
        ),
      ),
      body: !_searched
          ? Center(
              child: Padding(
                padding: const EdgeInsets.all(24),
                child: Text(
                  info.hintText,
                  style: TextStyle(color: scheme.onSurfaceVariant),
                  textAlign: TextAlign.center,
                ),
              ),
            )
          : _results.isEmpty
              ? Center(
                  child: Padding(
                    padding: const EdgeInsets.all(24),
                    child: Text(
                      info.emptyText,
                      style: TextStyle(color: scheme.onSurfaceVariant),
                      textAlign: TextAlign.center,
                    ),
                  ),
                )
              : ListView.builder(
                  padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
                  itemCount: _results.length,
                  itemBuilder: (BuildContext context, int index) {
                    final B5SearchEntry entry = _results[index];
                    return _SearchResultTile(
                      entry: entry,
                      onTap: () => _onEntryTap(entry),
                    );
                  },
                ),
    );
  }
}

/// One search result row, mirroring item_setting_search_result.xml:
/// title (16sp) + subtitle (13sp, hidden when empty) + destination
/// (13sp, value color).
class _SearchResultTile extends StatelessWidget {
  const _SearchResultTile({required this.entry, required this.onTap});

  final B5SearchEntry entry;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return Card(
      margin: const EdgeInsets.only(top: 8),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
      ),
      elevation: 0,
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(16),
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
          child: Row(
            children: [
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      entry.title,
                      style: const TextStyle(fontSize: 16),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                    ),
                    if (entry.subtitle.isNotEmpty) ...[
                      const SizedBox(height: 2),
                      Text(
                        entry.subtitle,
                        style: TextStyle(
                          color: scheme.onSurfaceVariant,
                          fontSize: 13,
                        ),
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ],
                  ],
                ),
              ),
              const SizedBox(width: 8),
              Text(
                entry.dest,
                style: TextStyle(
                  color: scheme.onSurfaceVariant,
                  fontSize: 13,
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// One date-group header in the tracking timeline (label + show
/// count), mirroring the native FollowingAdapter.Header. Duplicated
/// from B14's _AgendaHeader: B14's is file-private, and per-batch
/// independence keeps B5 revertible without touching B14 code.
class _B5AgendaHeader {
  const _B5AgendaHeader(this.label, this.count);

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
class _B5FollowingCard extends StatelessWidget {
  const _B5FollowingCard({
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
                      _b5TrackingActionButton(
                        context,
                        item.nextSeasonLabel,
                        isBusy('nextSeason'),
                        onNextSeason,
                      ),
                    _b5TrackingActionButton(
                      context,
                      continueLabel,
                      isBusy('continue'),
                      onContinue,
                    ),
                    _b5TrackingActionButton(
                      context,
                      checkLabel,
                      isBusy('check'),
                      onCheck,
                    ),
                    if (item.readVisible)
                      _b5TrackingActionButton(
                        context,
                        readLabel,
                        isBusy('read'),
                        onRead,
                      ),
                    _b5TrackingActionButton(
                      context,
                      item.notifyLabel,
                      isBusy('notify'),
                      onToggleNotify,
                    ),
                    _b5TrackingActionButton(
                      context,
                      changeSourceLabel,
                      isBusy('changeSource'),
                      onChangeSource,
                    ),
                    _b5TrackingActionButton(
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
Widget _b5TrackingActionButton(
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

/// Member-view helpers, copied from the B4 family member's
/// _B4MemberState (b4_enhance_page.dart). Duplicated on purpose, not
/// shared: the B4 mixin is file-private, and per-batch independence
/// (plan §4.9) means B5 must stay revertible without touching B4 code.
mixin _B5MemberState<T extends StatefulWidget> on State<T>
    implements WidgetsBindingObserver {
  final B5HostApi api = B5HostApi();

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // A native dialog may have changed settings while covering this
    // page; refresh when we come back.
    if (state == AppLifecycleState.resumed) load();
  }

  // Remaining WidgetsBindingObserver handlers. This mixin only reacts to
  // lifecycle changes; the rest are empty so the mixin satisfies the
  // interface. Signatures copied from Flutter 3.50.0
  // packages/flutter/lib/src/widgets/binding.dart (the interface has 17
  // methods; didChangeAppLifecycleState above is the 17th).
  @override
  Future<bool> didPopRoute() => Future<bool>.value(false);

  @override
  bool handleStartBackGesture(PredictiveBackEvent backEvent) => false;

  @override
  void handleUpdateBackGestureProgress(PredictiveBackEvent backEvent) {}

  @override
  void handleCommitBackGesture() {}

  @override
  void handleCancelBackGesture() {}

  @override
  void handleStatusBarTap() {}

  @override
  Future<bool> didPushRoute(String route) => Future<bool>.value(false);

  @override
  Future<bool> didPushRouteInformation(RouteInformation routeInformation) =>
      Future<bool>.value(false);

  @override
  void didChangeMetrics() {}

  @override
  void didChangeTextScaleFactor() {}

  @override
  void didChangePlatformBrightness() {}

  @override
  void didChangeLocales(List<Locale>? locales) {}

  @override
  void didChangeViewFocus(ViewFocusEvent event) {}

  @override
  Future<AppExitResponse> didRequestAppExit() =>
      Future<AppExitResponse>.value(AppExitResponse.exit);

  @override
  void didHaveMemoryPressure() {}

  @override
  void didChangeAccessibilityFeatures() {}

  /// Reloads this member's snapshot. Implemented by each member view.
  Future<void> load();

  /// Runs a dialog host call without awaiting it: when the host reports
  /// a change (the Future completes), reload; a dialog closed without a
  /// change completes nothing and needs no reload.
  void afterDialog(Future<void> call) {
    call.then((_) {
      if (mounted) load();
    }, onError: (_) {
      if (mounted) load();
    });
  }

  /// Runs a synchronous host action (toggle / cycle / clear) and reloads.
  Future<void> act(Future<void> Function() call) async {
    try {
      await call();
      await load();
    } catch (_) {
      // State stays as the host reports it; load() above would have
      // failed only if the channel itself broke.
    }
  }

  Widget loadingScaffold({required String title, required VoidCallback onBack}) {
    return Scaffold(
      appBar: AppBar(
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          onPressed: onBack,
        ),
        title: Text(title),
      ),
      body: const Center(child: CircularProgressIndicator()),
    );
  }

  Widget errorScaffold({
    required String title,
    required String error,
    required VoidCallback onBack,
  }) {
    return Scaffold(
      appBar: AppBar(
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          onPressed: onBack,
        ),
        title: Text(title),
      ),
      body: Center(child: Text(error)),
    );
  }

  Widget rowsScaffold({
    required String title,
    required VoidCallback onBack,
    List<Widget> actions = const [],
    required List<Widget> children,
  }) {
    return Scaffold(
      appBar: AppBar(
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          onPressed: onBack,
        ),
        title: Text(title),
        actions: actions,
      ),
      body: SingleChildScrollView(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: children,
        ),
      ),
    );
  }
}

