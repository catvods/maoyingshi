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
  B14CalendarScreen? _screen;
  String? _error;
  bool _loading = false;
  bool _month = false;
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
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // Playing or detail may have changed following state while this
    // page was covered; refresh when we come back (B14 precedent).
    if (state == AppLifecycleState.resumed) _load();
  }

  Future<void> _load({bool refresh = false}) async {
    if (_loading) return;
    setState(() => _loading = true);
    try {
      final B14CalendarScreen screen = await _b14Api.getCalendar(refresh);
      if (!mounted) return;
      setState(() {
        _screen = screen;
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
  }

  void _selectToday() {
    setState(() {
      final DateTime today = _dayStart(DateTime.now());
      _anchor = today;
      _selected = today;
    });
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

  Future<void> _openEntry(String identityKey) async {
    try {
      await _b14Api.openCalendarEntry(identityKey);
    } catch (_) {
      // Fire-and-forget host call; a channel break surfaces on the
      // next resume reload either way.
    }
  }

  @override
  Widget build(BuildContext context) {
    final B14CalendarScreen? screen = _screen;
    return Scaffold(
      appBar: AppBar(
        backgroundColor: Colors.transparent,
        flexibleSpace: const GlassSurface(child: SizedBox.expand()),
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
    final bool hasFollowings = screen.totalSeasons > 0;
    final List<Widget> sections = <Widget>[];
    bool hasDaySection = false;
    for (final DateTime cell in cells) {
      final B14CalendarDay? day = byDate[_iso(cell)];
      if (day == null || day.entries.isEmpty) continue;
      hasDaySection = true;
      sections.add(_buildSectionHeader(day.header, _iso(cell)));
      for (final B14CalendarEntry entry in day.entries) {
        sections.add(_buildEntry(context, entry));
      }
    }
    if (screen.undated.isNotEmpty) {
      sections.add(_buildSectionHeader(screen.undatedHeader, null));
      for (final B14CalendarEntry entry in screen.undated) {
        sections.add(_buildEntry(context, entry));
      }
    }
    if (screen.local.isNotEmpty) {
      sections.add(_buildSectionHeader(screen.localHeader, null));
      for (final B14CalendarEntry entry in screen.local) {
        sections.add(_buildEntry(context, entry));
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
                        ? Theme.of(context).colorScheme.primaryContainer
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
              child: Text(
                _month ? screen.emptyMonthLabel : screen.emptyWeekLabel,
              ),
            ),
          )
        else
          Expanded(
            child: RefreshIndicator(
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

  Widget _buildEntry(BuildContext context, B14CalendarEntry entry) {
    return InkWell(
      onTap: () => _openEntry(entry.identityKey),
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
