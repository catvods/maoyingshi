import 'package:material_ui/material_ui.dart';

import 'pigeon/b14_following_messages.g.dart';
import 'ui_glass.dart';
import 'widgets/pic_image.dart';

/// FOLLOW-4: Flutter对照 of the native FollowingCalendarActivity.
///
/// One read-only page: week/month grid + per-day sections, undated
/// section, local-records section. The host (B14HostApi.getCalendar)
/// loads FollowingStore.list() through FollowingCalendarRepository and
/// formats every display line with the native EntryAdapter rules, so
/// this page only renders and does the week/month grid math — the same
/// split as B14 (host computes, Dart renders).
///
/// Deliberate deviations from native (same spirit as B14):
/// no wallpaper under the page (plain background + glass AppBar);
/// the attribution line is plain text (url_launcher is not a module
/// dependency, so it does not open the TMDB site); entry tap calls
/// openCalendarEntry, which runs the native continuePlay chain
/// (VideoActivity or TmdbDetailActivity), and this page refetches on
/// resumed when playback/detail returns.
class B14CalendarPage extends StatefulWidget {
  const B14CalendarPage({super.key});

  @override
  State<B14CalendarPage> createState() => _B14CalendarPageState();
}

class _B14CalendarPageState extends State<B14CalendarPage>
    with WidgetsBindingObserver {
  final B14HostApi _b14Api = B14HostApi();
  final ScrollController _scrollController = ScrollController();
  final TextEditingController _traktIdController = TextEditingController();
  final TextEditingController _traktSecretController = TextEditingController();
  B14CalendarScreen? _screen;
  String? _error;
  bool _loading = false;
  bool _month = false;
  // Resolved CalendarSource name (FOLLOWING / TMDB / BANGUMI / TRAKT /
  // ALL). Empty on first load: the host resolves the persisted choice
  // and echoes it on the snapshot.
  String _source = '';
  late DateTime _anchor;
  DateTime? _selected;

  /// "yyyy-MM-dd" -> key of that day's section header, for scrolling
  /// to the selected day after a tap (B14 _rowKeys precedent).
  final Map<String, GlobalKey> _dayKeys = <String, GlobalKey>{};

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    final DateTime today = _dayStart(DateTime.now());
    _anchor = today;
    _selected = today;
    _load();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _scrollController.dispose();
    _traktIdController.dispose();
    _traktSecretController.dispose();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // Playing or detail may have changed following state while this
    // page was covered; refresh when we come back (B14 precedent).
    if (state == AppLifecycleState.resumed) _load();
  }

  Future<void> _load({bool refresh = false, String? source}) async {
    if (_loading) return;
    if (source != null) _source = source;
    setState(() => _loading = true);
    try {
      final B14CalendarScreen screen =
          await _b14Api.getCalendar(_source, refresh);
      if (!mounted) return;
      setState(() {
        _screen = screen;
        if (screen.source.isNotEmpty) _source = screen.source;
        _error = null;
        _loading = false;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        // Channel breakage only: the host watchdog completes with an
        // error screen instead (B8 precedent). Same prefix as B2/B14.
        _error = '加载失败：$e';
        _loading = false;
      });
    }
  }

  static DateTime _dayStart(DateTime day) =>
      DateTime(day.year, day.month, day.day);

  /// Monday is the first day of the week (native weekStart).
  static DateTime _weekStart(DateTime day) =>
      _dayStart(day).subtract(Duration(days: day.weekday - 1));

  static DateTime _parseDay(String iso) {
    final List<String> parts = iso.split('-');
    return DateTime(
      int.parse(parts[0]),
      int.parse(parts[1]),
      int.parse(parts[2]),
    );
  }

  static String _iso(DateTime day) =>
      '${day.year.toString().padLeft(4, '0')}-'
      '${day.month.toString().padLeft(2, '0')}-'
      '${day.day.toString().padLeft(2, '0')}';

  List<DateTime> _cells() {
    if (!_month) {
      final DateTime start = _weekStart(_anchor);
      return List<DateTime>.generate(
        7,
        (int offset) => start.add(Duration(days: offset)),
      );
    }
    final DateTime start = _weekStart(DateTime(_anchor.year, _anchor.month, 1));
    final DateTime end =
        _weekStart(DateTime(_anchor.year, _anchor.month + 1, 0))
            .add(const Duration(days: 6));
    final List<DateTime> cells = <DateTime>[];
    for (DateTime day = start;
        !day.isAfter(end);
        day = day.add(const Duration(days: 1))) {
      cells.add(day);
    }
    return cells;
  }

  void _shift(int direction) {
    setState(() {
      _anchor = _month
          ? DateTime(_anchor.year, _anchor.month + direction, 1)
          : _anchor.add(Duration(days: 7 * direction));
      final List<DateTime> cells = _cells();
      if (_selected == null || !cells.contains(_selected)) {
        _selected = _anchor;
      }
    });
    if (_source == 'TMDB' || _source == 'TRAKT' || _source == 'ALL') {
      _load();
    }
  }

  void _selectToday() {
    setState(() {
      final DateTime today = _dayStart(DateTime.now());
      _anchor = today;
      _selected = today;
    });
    if (_source == 'TMDB' || _source == 'TRAKT' || _source == 'ALL') {
      _load();
    }
  }

  /// Pill tap (native bindSourceButtons / selectCalendarSource): the
  /// host persists the choice; TRAKT without a configured Client ID
  /// prompts for it instead of silently loading nothing.
  Future<void> _selectSource(String source) async {
    await _load(refresh: true, source: source);
    if (!mounted) return;
    final B14CalendarScreen? screen = _screen;
    if (source == 'TRAKT' &&
        screen != null &&
        (!screen.traktClientIdConfigured ||
            !screen.traktSecretConfigured ||
            !screen.traktAuthorized)) {
      _promptTraktClientId();
    }
  }

  Future<void> _promptTraktClientId() async {
    _traktIdController.text = '';
    _traktSecretController.text = '';
    final String? action = await showDialog<String>(
      context: context,
      builder: (BuildContext context) => glassDialog(
        context: context,
        child: AlertDialog(
          backgroundColor: Colors.transparent,
          elevation: 0,
          surfaceTintColor: Colors.transparent,
          insetPadding: EdgeInsets.zero,
          title: Text(_screen?.traktClientIdTitle ?? ''),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Text(_screen?.traktStatusLabel ?? ''),
              TextField(
                controller: _traktIdController,
                decoration: InputDecoration(
                  hintText: _screen?.traktClientIdHint ?? '',
                ),
              ),
              TextField(
                controller: _traktSecretController,
                obscureText: true,
                decoration: InputDecoration(
                  hintText: _screen?.traktSecretHint ?? '',
                ),
              ),
            ],
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(context).pop('cancel'),
              child: Text(_screen?.cancelLabel ?? ''),
            ),
            if (_screen?.traktAuthorized ?? false)
              TextButton(
                onPressed: () => Navigator.of(context).pop('disconnect'),
                child: Text(_screen?.traktDisconnectLabel ?? ''),
              ),
            TextButton(
              onPressed: () => Navigator.of(context).pop('auth'),
              child: Text(_screen?.traktAuthLabel ?? ''),
            ),
            FilledButton(
              onPressed: () => Navigator.of(context).pop('save'),
              child: Text(_screen?.okLabel ?? ''),
            ),
          ],
        ),
      ),
    );
    if (!mounted || action == null || action == 'cancel') return;
    try {
      if (action == 'disconnect') {
        await _b14Api.disconnectTrakt();
      } else {
        await _b14Api.setTraktCredentials(
          _traktIdController.text.trim(),
          _traktSecretController.text.trim(),
        );
        if (action == 'auth') {
          final String result = await _b14Api.startTraktAuth();
          if (!mounted) return;
          final List<String> parts = result.split('|');
          await showDialog<void>(
            context: context,
            builder: (BuildContext context) => glassDialog(
              context: context,
              child: AlertDialog(
                backgroundColor: Colors.transparent,
                elevation: 0,
                surfaceTintColor: Colors.transparent,
                insetPadding: EdgeInsets.zero,
                title: Text(_screen?.traktAuthLabel ?? ''),
                content: Text(
                  parts.length > 1 ? '${parts[1]}\n${parts[0]}' : result,
                ),
                actions: [
                  FilledButton(
                    onPressed: () => Navigator.of(context).pop(),
                    child: Text(_screen?.okLabel ?? ''),
                  ),
                ],
              ),
            ),
          );
        }
      }
    } catch (_) {
      // Host call failed; the next load shows the state.
    }
    if (mounted) _load(refresh: true);
  }

  void _selectDay(DateTime day) {
    setState(() {
      _selected = day;
      final List<DateTime> cells = _cells();
      if (!cells.contains(day)) _anchor = day;
    });
    WidgetsBinding.instance.addPostFrameCallback((_) {
      final BuildContext? target = _dayKeys[_iso(day)]?.currentContext;
      if (target != null && mounted) {
        Scrollable.ensureVisible(
          target,
          duration: const Duration(milliseconds: 300),
        );
      }
    });
  }

  Future<void> _openEntry(B14CalendarEntry entry) async {
    try {
      if (entry.isDiscovery) {
        final String keyword = entry.searchKeyword.isNotEmpty
            ? entry.searchKeyword
            : entry.title;
        await _b14Api.searchCalendarEntry(keyword);
      } else {
        await _b14Api.openCalendarEntry(entry.identityKey);
      }
    } catch (_) {
      // Fire-and-forget host call; a channel break surfaces on the
      // next resume reload either way.
    }
  }

  /// Long-press details (native onEntryLongClick, ffd16256): original
  /// title / year / air date / episode line / overview, then the same
  /// action as a tap (search for discovery rows, open for local rows).
  Future<void> _showEntryDetails(
      BuildContext context, B14CalendarEntry entry, String? dateIso) async {
    final B14CalendarScreen? screen = _screen;
    if (screen == null) return;
    String fill(String format, String value) =>
        format.replaceFirst('%1\$s', value);
    final List<String> lines = <String>[];
    if (entry.originalTitle.isNotEmpty && entry.originalTitle != entry.title) {
      lines.add(fill(screen.detailOriginalFormat, entry.originalTitle));
    }
    if (entry.year.isNotEmpty) {
      lines.add(fill(screen.detailYearFormat, entry.year));
    }
    if (dateIso != null && dateIso.isNotEmpty) {
      lines.add(fill(screen.detailAirDateFormat, dateIso));
    }
    if (entry.episodeLine.isNotEmpty) lines.add(entry.episodeLine);
    if (lines.isNotEmpty) lines.add('');
    lines.add(entry.overview.isNotEmpty
        ? entry.overview
        : screen.detailNoOverviewLabel);
    final bool? go = await showDialog<bool>(
      context: context,
      builder: (BuildContext context) => glassDialog(
        context: context,
        child: AlertDialog(
          backgroundColor: Colors.transparent,
          elevation: 0,
          surfaceTintColor: Colors.transparent,
          insetPadding: EdgeInsets.zero,
          title: Text(entry.title),
          content: Text(lines.join('\n')),
          actions: [
            TextButton(
              onPressed: () => Navigator.of(context).pop(false),
              child: Text(screen.cancelLabel),
            ),
            FilledButton(
              onPressed: () => Navigator.of(context).pop(true),
              child: Text(entry.isDiscovery
                  ? screen.detailSearchLabel
                  : screen.detailOpenLabel),
            ),
          ],
        ),
      ),
    );
    if (go == true) _openEntry(entry);
  }

  /// Nearest scheduled day to the anchor (native
  /// FollowingCalendarViewModel.nearestScheduledDay): ties go to the
  /// later day.
  DateTime? _nearestDay(B14CalendarScreen screen) {
    if (screen.days.isEmpty) return null;
    DateTime? floor;
    DateTime? ceiling;
    for (final B14CalendarDay day in screen.days) {
      final DateTime date = _parseDay(day.dateIso);
      if (date.isAtSameMomentAs(_anchor)) return date;
      if (date.isBefore(_anchor)) {
        if (floor == null || date.isAfter(floor)) floor = date;
      } else {
        if (ceiling == null || date.isBefore(ceiling)) ceiling = date;
      }
    }
    if (floor == null) return ceiling;
    if (ceiling == null) return floor;
    final int floorDist = _anchor.difference(floor).inDays.abs();
    final int ceilDist = ceiling.difference(_anchor).inDays.abs();
    return ceilDist <= floorDist ? ceiling : floor;
  }

  @override
  Widget build(BuildContext context) {
    final B14CalendarScreen? screen = _screen;
    return Scaffold(
      appBar: AppBar(
        backgroundColor: Colors.transparent,
        flexibleSpace: const GlassSurface(
          keepBlurWhileScrolling: true,
          child: SizedBox.expand(),
        ),
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          onPressed: () => Navigator.of(context).pop(),
        ),
        title: Text(screen?.title ?? ''),
        actions: [
          if (screen != null)
            TextButton(
              onPressed: _loading ? null : () => _load(refresh: true),
              child: Text(screen.refreshLabel),
            ),
        ],
      ),
      body: Stack(
        children: [
          if (_error != null)
            Center(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(_error!),
                  const SizedBox(height: 12),
                  FilledButton(
                    onPressed: () => _load(),
                    child: Text(screen?.retryLabel ?? '重试'),
                  ),
                ],
              ),
            )
          else if (screen == null)
            const Center(child: CircularProgressIndicator())
          else
            _buildBody(context, screen),
          if (_loading && screen != null)
            const Align(
              alignment: Alignment.topCenter,
              child: LinearProgressIndicator(),
            ),
        ],
      ),
    );
  }

  // The AppBar title is the calendar entry label, carried on the
  // snapshot so Dart never hard-codes a locale string (B14 rule).
  Widget _buildBody(BuildContext context, B14CalendarScreen screen) {
    final List<DateTime> cells = _cells();
    final DateTime today = _parseDay(screen.todayIso);
    final Map<String, B14CalendarDay> byDate = <String, B14CalendarDay>{
      for (final B14CalendarDay day in screen.days) day.dateIso: day,
    };
    final bool hasFollowings =
        screen.totalSeasons > 0 || screen.source != 'FOLLOWING';
    final List<Widget> sections = <Widget>[];
    bool hasDaySection = false;
    for (final DateTime cell in cells) {
      final B14CalendarDay? day = byDate[_iso(cell)];
      if (day == null || day.entries.isEmpty) continue;
      hasDaySection = true;
      sections.add(_buildSectionHeader(day.header, _iso(cell)));
      for (final B14CalendarEntry entry in day.entries) {
        sections.add(_buildEntry(context, entry, _iso(cell)));
      }
    }
    if (screen.undated.isNotEmpty) {
      sections.add(_buildSectionHeader(screen.undatedHeader, null));
      for (final B14CalendarEntry entry in screen.undated) {
        sections.add(_buildEntry(context, entry, null));
      }
    }
    if (screen.local.isNotEmpty) {
      sections.add(_buildSectionHeader(screen.localHeader, null));
      for (final B14CalendarEntry entry in screen.local) {
        sections.add(_buildEntry(context, entry, null));
      }
    }
    final String selectedIso =
        _selected == null ? '' : _iso(_selected!);
    final bool emptyDay = hasDaySection &&
        selectedIso.isNotEmpty &&
        byDate[selectedIso] == null;
    // Week: "M/d – M/d"; month: "yyyy-M" (native rangeLabel is
    // host-formatted per grid, but the grid itself lives in Dart,
    // so the range is composed here from the same cells).
    final String rangeText = _month
        ? '${_anchor.year}-${_anchor.month}'
        : '${cells.first.month}/${cells.first.day}'
            ' – ${cells.last.month}/${cells.last.day}';
    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 12, 16, 0),
          child: Align(
            alignment: Alignment.centerLeft,
            child: Text(rangeText),
          ),
        ),
        SingleChildScrollView(
          scrollDirection: Axis.horizontal,
          padding: const EdgeInsets.symmetric(horizontal: 8),
          child: Row(
            children: [
              TextButton(
                onPressed: () => _shift(-1),
                child: Text(screen.prevLabel),
              ),
              TextButton(
                onPressed: _selectToday,
                child: Text(screen.todayLabel),
              ),
              TextButton(
                onPressed: () => _shift(1),
                child: Text(screen.nextLabel),
              ),
              TextButton(
                onPressed: () => setState(() => _month = false),
                child: Text(screen.modeWeekLabel),
              ),
              TextButton(
                onPressed: () => setState(() => _month = true),
                child: Text(screen.modeMonthLabel),
              ),
            ],
          ),
        ),
        SingleChildScrollView(
          scrollDirection: Axis.horizontal,
          padding: const EdgeInsets.symmetric(horizontal: 8),
          child: Row(
            children: [
              _buildSourcePill('FOLLOWING', screen.sourceFollowingLabel),
              _buildSourcePill('TMDB', screen.sourceTmdbLabel),
              _buildSourcePill('BANGUMI', screen.sourceBangumiLabel),
              _buildSourcePill('TRAKT', screen.sourceTraktLabel),
              _buildSourcePill('ALL', screen.sourceAllLabel),
            ],
          ),
        ),
        if (screen.statusLabel.isNotEmpty)
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16),
            child: Align(
              alignment: Alignment.centerLeft,
              child: Text(screen.statusLabel),
            ),
          ),
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 0),
          child: GridView.builder(
            shrinkWrap: true,
            physics: const NeverScrollableScrollPhysics(),
            gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: 7,
              childAspectRatio: 0.85,
            ),
            itemCount: cells.length,
            itemBuilder: (BuildContext context, int index) {
              final DateTime day = cells[index];
              final int count = byDate[_iso(day)]?.entries.length ?? 0;
              final bool isToday = _dayStart(day) == _dayStart(today);
              final bool isSelected = _selected != null &&
                  _dayStart(day) == _dayStart(_selected!);
              final bool outOfMonth =
                  _month && day.month != _anchor.month;
              return InkWell(
                onTap: () => _selectDay(day),
                child: Container(
                  margin: const EdgeInsets.all(2),
                  decoration: BoxDecoration(
                    color: isSelected
                        ? glassSelectedColor(
                            context,
                            Theme.of(context).colorScheme.primaryContainer,
                          )
                        : null,
                    border: isToday
                        ? Border.all(
                            color: Theme.of(context).colorScheme.primary,
                          )
                        : null,
                    borderRadius: BorderRadius.circular(8),
                  ),
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    children: [
                      Text(
                        '${day.day}',
                        style: TextStyle(
                          fontWeight: isToday || isSelected
                              ? FontWeight.bold
                              : FontWeight.normal,
                          color: outOfMonth
                              ? Theme.of(context).disabledColor
                              : null,
                        ),
                      ),
                      if (count > 0)
                        Text(
                          '$count',
                          style: Theme.of(context).textTheme.bodySmall,
                        ),
                    ],
                  ),
                ),
              );
            },
          ),
        ),
        if (!hasFollowings)
          Expanded(child: Center(child: Text(screen.emptyLabel)))
        else if (sections.isEmpty)
          Expanded(
            child: Center(
              child: _buildEmptyRange(screen),
            ),
          )
        else
          Expanded(
            child: RefreshIndicator(
              backgroundColor: glassRefreshBackgroundColor(context),
              onRefresh: () => _load(),
              child: ListView(
                controller: _scrollController,
                padding: const EdgeInsets.fromLTRB(16, 8, 16, 16),
                children: [
                  if (emptyDay)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 8),
                      child: Text(screen.emptyDayLabel),
                    ),
                  ...sections,
                  const SizedBox(height: 16),
                  Text(
                    screen.attributionLabel,
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                  Text(
                    screen.hintLabel,
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                ],
              ),
            ),
          ),
      ],
    );
  }

  Widget _buildSectionHeader(String header, String? dayIso) {
    final GlobalKey key =
        _dayKeys.putIfAbsent(dayIso ?? header, () => GlobalKey());
    return Padding(
      key: dayIso == null ? null : key,
      padding: const EdgeInsets.only(top: 12, bottom: 4),
      child: Text(
        header,
        style: const TextStyle(fontWeight: FontWeight.bold),
      ),
    );
  }

  Widget _buildSourcePill(String source, String label) {
    final bool selected = _source == source;
    if (selected) {
      return Padding(
        padding: const EdgeInsets.only(right: 8),
        child: FilledButton(
          onPressed: _loading ? null : () => _selectSource(source),
          child: Text(label),
        ),
      );
    }
    return Padding(
      padding: const EdgeInsets.only(right: 8),
      child: OutlinedButton(
        onPressed: _loading ? null : () => _selectSource(source),
        child: Text(label),
      ),
    );
  }

  /// Empty week/month with a scheduled day elsewhere: show the nearest
  /// date and jump to it on tap (native empty_range_nearest).
  Widget _buildEmptyRange(B14CalendarScreen screen) {
    final String base =
        _month ? screen.emptyMonthLabel : screen.emptyWeekLabel;
    final DateTime? nearest = _nearestDay(screen);
    if (nearest == null) return Text(base);
    final String label = screen.emptyRangeNearestFormat
        .replaceFirst('%1\$s', base)
        .replaceFirst('%2\$s', '${nearest.month}/${nearest.day}');
    return TextButton(
      onPressed: () => _selectDay(nearest),
      child: Text(label),
    );
  }

  Widget _buildEntry(
      BuildContext context, B14CalendarEntry entry, String? dateIso) {
    return InkWell(
      onTap: () => _openEntry(entry),
      onLongPress: () => _showEntryDetails(context, entry, dateIso),
      child: Padding(
        padding: const EdgeInsets.symmetric(vertical: 6),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            SizedBox(
              width: 56,
              height: 78,
              child: PicImage(
                picUrl: entry.picUrl,
                picReferer: entry.picReferer,
                picCookie: entry.picCookie,
                picUserAgent: entry.picUserAgent,
                picExtraHeadersJson: entry.picExtraHeadersJson,
                fallbackPicUrl: entry.fallbackPicUrl,
                placeholderText: entry.placeholderText,
                placeholderColor: entry.placeholderColor,
                height: 78,
              ),
            ),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    entry.title,
                    style: const TextStyle(fontWeight: FontWeight.bold),
                  ),
                  Text(entry.episodeLine),
                  if (entry.statusLine.isNotEmpty)
                    Text(entry.statusLine),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
