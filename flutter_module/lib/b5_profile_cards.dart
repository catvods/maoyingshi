import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

import 'pigeon/b5_personal_messages.g.dart';
import 'pigeon/c2_messages.g.dart';
import 'ui_glass.dart';
import 'ui_style.dart';
import 'widgets/pic_image.dart';

/// B8 B5: the "我的" cards (upstream ProfileFragment at upstream HEAD
/// 5e3a1ab8e6, commits d06fd2da + 8f9f64a3 + fcf0bc34 + 44de31a4 +
/// ffd5b03e + 19456b2c + 61da9471 + f0f6034e + 13ec04c4), rendered on
/// the "我的" page (b23_profile_page.dart) instead of a native
/// ProfileFragment, which the fork never had. The fork's "我的页" is
/// that Flutter page (B23 moved the cards out of B5 in the
/// profile-placement fix); B17 (b17_person_page.dart) is NOT a landing
/// spot — it is the per-actor TMDB person page ('/person', one
/// B17PersonScreen about a single actor), so the cards live there.
///
/// Card inventory (upstream ProfileCard, default order below):
/// calendar, history, tracking, overview, favorites, month, watching,
/// trend1, trend2, genres. Of these, TRACKING is rendered by
/// b23_profile_page.dart itself (B14 reuse, item1 c0e5bfc109) and
/// HISTORY + the OVERVIEW today page are owned by profile-history-stats
/// (getProfileHistoryStats, landed be76fb98) — this file renders the
/// rest and owns the shared chrome + charts + layout editor used by
/// all of them. The OVERVIEW pager takes its today page as a widget
/// ([ProfileOverviewCard.todayPage]); until the merge passes the
/// history-stats today card in, the pager shows week + last 7 days
/// only (2 dots, not 3).
///
/// Deliberate downgrades vs upstream (no native sheet exists in the
/// fork, and this task builds no new sheet):
/// - Taps that open ProfileActivitySheetDialog (history grid,
///   overview pages) open '/history' instead (same downgrade as the
///   history-stats history card).
/// - The header calendar icon opens '/following/calendar' instead of
///   ProfileCalendarSheetDialog (the month panel).
/// - The AI viewing-report button in the overview card is NOT built:
///   it belongs to GAP #22 (upstream 9435fc86, Setting
///   isAiViewingReport, default off), which the fork does not have.
/// - In the watching poster grid the year line is omitted: the reused
///   C2HistoryItem carries no year (upstream shows it when present).
/// - The watching tile fan shows at most 3 posters, as upstream.
///
/// Chart colors are upstream's hard-coded values (they are not theme
/// colors upstream either): purple #FF6366F1, amber #FFF59E0B, green
/// #FF10B981, delta up #FF4CAF50, delta down #FFF44336.
const List<String> kProfileCardOrder = <String>[
  'calendar',
  'history',
  'tracking',
  'overview',
  'favorites',
  'month',
  'watching',
  'trend1',
  'trend2',
  'genres',
];

const Color _profilePurple = Color(0xFF6366F1);
const Color _profileAmber = Color(0xFFF59E0B);
const Color _profileGreen = Color(0xFF10B981);
const Color _profileDeltaUp = Color(0xFF4CAF50);
const Color _profileDeltaDown = Color(0xFFF44336);

/// Whether a card key is a half-width tile (upstream
/// ProfileFragment.isTile): favorites / watching / trend1 / trend2.
/// Tiles pair two per row; every other card is full width.
bool isProfileTileCard(String key) =>
    key == 'favorites' ||
    key == 'watching' ||
    key == 'trend1' ||
    key == 'trend2';

/// Upstream format templates (%1$d / %2$s slots, host-resolved):
/// substitutes the args in slot order. Only the three templates in
/// B5ProfileStats use this; everything else is a plain label.
String formatProfile(String template, List<Object> args) {
  String out = template;
  if (args.isNotEmpty) out = out.replaceAll('%1\$d', '${args[0]}');
  if (args.length > 1) {
    out = out.replaceAll('%2\$d', '${args[1]}');
    out = out.replaceAll('%2\$s', '${args[1]}');
  }
  return out;
}

/// Card chrome shared by every profile card (same values as the
/// history-stats history/today cards): 14dp bottom margin, glass
/// surfaceContainerLow, 12dp rounded frame.
Widget profileCardShell(BuildContext context, Widget child) {
  final ColorScheme scheme = Theme.of(context).colorScheme;
  return Card(
    margin: const EdgeInsets.only(bottom: 14),
    color: glassButtonColor(context, scheme.surfaceContainerLow),
    shape: glassFrameShape(context, 12),
    child: Padding(
      padding: const EdgeInsets.all(16),
      child: child,
    ),
  );
}

Widget _profileCardTitle(String title) {
  return Text(
    title,
    style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold),
  );
}

/// "N.NN 小时": big bold number + small grey unit (upstream
/// ProfileFragment.bigNumberLine: number 1.6x of 14sp, unit 0.9x).
Widget profileBigNumberLine(
  double hours,
  String hoursUnit,
  ColorScheme scheme,
) {
  return Text.rich(
    TextSpan(
      children: <TextSpan>[
        TextSpan(
          text: hours.toStringAsFixed(2),
          style: const TextStyle(fontSize: 22, fontWeight: FontWeight.bold),
        ),
        TextSpan(
          text: ' $hoursUnit',
          style: TextStyle(fontSize: 13, color: scheme.onSurfaceVariant),
        ),
      ],
    ),
  );
}

/// "↑/↓ N.NN 小时" delta line (upstream fillMonth / buildLast7Page /
/// buildTrendTile: green up, red down).
Widget profileDeltaLine(double delta, String hoursUnit, ColorScheme scheme) {
  return Text(
    '${delta >= 0 ? '↑' : '↓'} ${delta.abs().toStringAsFixed(2)} $hoursUnit',
    style: TextStyle(
      fontSize: 13,
      color: delta >= 0 ? _profileDeltaUp : _profileDeltaDown,
    ),
  );
}

/// Two count lines "N 部电影" / "N 集剧集" (upstream countsColumn /
/// countLine: number 1.55x of 13sp, unit 13sp grey).
Widget profileCountsColumn(int movies, int series, B5ProfileStats stats) {
  return Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    mainAxisAlignment: MainAxisAlignment.center,
    children: <Widget>[
      _profileCountLine(movies, stats.moviesUnit),
      _profileCountLine(series, stats.seriesUnit),
    ],
  );
}

Widget _profileCountLine(int count, String unit) {
  return Text.rich(
    TextSpan(
      children: <TextSpan>[
        TextSpan(
          text: '$count',
          style: const TextStyle(fontSize: 20, fontWeight: FontWeight.bold),
        ),
        TextSpan(
          text: ' $unit',
          style: const TextStyle(fontSize: 13),
        ),
      ],
    ),
  );
}

// ------------------------------------------------------------------
// Calendar: 7-day strip (Sunday–Saturday, today in the primary
// color, selected day on a grey rounded background) + status line.
// Upstream ProfileFragment.buildCalendarSection (L420–536).
// ------------------------------------------------------------------

class ProfileCalendarCard extends StatefulWidget {
  const ProfileCalendarCard({
    super.key,
    required this.stats,
    required this.onOpenCalendar,
  });

  final B5ProfileStats stats;
  final VoidCallback onOpenCalendar;

  @override
  State<ProfileCalendarCard> createState() => _ProfileCalendarCardState();
}

class _ProfileCalendarCardState extends State<ProfileCalendarCard> {
  late DateTime _weekStart;
  late DateTime _selected;

  @override
  void initState() {
    super.initState();
    final DateTime today = DateTime.now();
    _weekStart = DateTime(today.year, today.month, today.day)
        .subtract(Duration(days: today.weekday % 7));
    _selected = DateTime(today.year, today.month, today.day);
  }

  static DateTime _day(DateTime d) => DateTime(d.year, d.month, d.day);

  bool _hasAiring(DateTime day) {
    for (final B5ProfileAiring a in widget.stats.calendarAirings) {
      final DateTime at =
          DateTime.fromMillisecondsSinceEpoch(a.nextAirAtMs);
      if (_day(at) == day) return true;
    }
    return false;
  }

  String _statusText() {
    final List<String> names = <String>[];
    for (final B5ProfileAiring a in widget.stats.calendarAirings) {
      final DateTime at =
          DateTime.fromMillisecondsSinceEpoch(a.nextAirAtMs);
      if (_day(at) == _selected) names.add(a.vodName);
    }
    if (names.isEmpty) return widget.stats.calendarNoUpdates;
    final String shown =
        names.length > 2 ? '${names[0]}、${names[1]}' : names.join('、');
    return formatProfile(
      widget.stats.dayAiringsFormat,
      <Object>[names.length, shown],
    );
  }

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final DateTime today = _day(DateTime.now());
    final List<DateTime> days = List<DateTime>.generate(
      7,
      (int i) => _weekStart.add(Duration(days: i)),
    );
    return profileCardShell(
      context,
      Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: <Widget>[
        Row(
          children: <Widget>[
            Expanded(child: _profileCardTitle(widget.stats.cardCalendarTitle)),
            IconButton(
              icon: const Icon(Icons.calendar_month_outlined),
              onPressed: widget.onOpenCalendar,
            ),
          ],
          ),
          const SizedBox(height: 4),
          Row(
            children: <Widget>[
              for (final DateTime day in days)
                Expanded(
                  child: GestureDetector(
                    onTap: () => setState(() => _selected = day),
                    child: Container(
                      padding: const EdgeInsets.symmetric(vertical: 6),
                      decoration: BoxDecoration(
                        color: day == _selected
                            ? glassSelectedColor(
                                context, scheme.surfaceContainerHigh)
                            : null,
                        borderRadius: BorderRadius.circular(12),
                        border: day == _selected
                            ? glassFrameBoxBorder(context)
                            : null,
                      ),
                      child: Column(
                        children: <Widget>[
                          Text(
                            '${day.day}',
                            style: TextStyle(
                              fontSize: 16,
                              fontWeight: FontWeight.bold,
                              color: day == today
                                  ? scheme.primary
                                  : scheme.onSurface,
                            ),
                          ),
                          Text(
                            widget.stats.weekdayShortLabels[
                                day.weekday % 7],
                            style: TextStyle(
                              fontSize: 12,
                              color: day == today
                                  ? scheme.primary
                                  : scheme.onSurfaceVariant,
                            ),
                          ),
                          const SizedBox(height: 2),
                          Container(
                            width: 4,
                            height: 4,
                            decoration: BoxDecoration(
                              color: scheme.primary,
                              shape: BoxShape.circle,
                            ),
                            child: Opacity(
                              opacity: _hasAiring(day) ? 1 : 0,
                              child: const SizedBox(width: 4, height: 4),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
            ],
          ),
          const SizedBox(height: 8),
          GestureDetector(
            onTap: widget.onOpenCalendar,
            child: Text(
              _statusText(),
              textAlign: TextAlign.center,
              style: TextStyle(fontSize: 14, color: scheme.onSurfaceVariant),
            ),
          ),
        ],
      ),
    );
  }
}

// ------------------------------------------------------------------
// Overview: PageView of today / week / last-7-days (upstream
// ProfileFragment.fillOverview + buildTodayPage + buildWeekPage +
// buildLast7Page, L865–1158). The today page is supplied by the
// caller ([todayPage]): it is the history-stats today card content
// (same widgets, without its Card wrapper) once merged; until then
// the pager has 2 pages and 2 dots.
// ------------------------------------------------------------------

class ProfileOverviewCard extends StatefulWidget {
  const ProfileOverviewCard({
    super.key,
    required this.stats,
    required this.todayPage,
    required this.onOpenHistory,
    this.pagerHeight = 200,
  });

  final B5ProfileStats stats;
  final Widget? todayPage;
  final VoidCallback onOpenHistory;

  /// Pager height; grows when the today page carries the AI 报告
  /// button at its bottom so the page never overflows.
  final double pagerHeight;

  @override
  State<ProfileOverviewCard> createState() => _ProfileOverviewCardState();
}

class _ProfileOverviewCardState extends State<ProfileOverviewCard> {
  int _page = 0;

  String _weekRangeLabel(DateTime sunday, DateTime saturday) {
    final String start = '${sunday.month}/${sunday.day}';
    final String end = saturday.month == sunday.month
        ? '${saturday.day}'
        : '${saturday.month}/${saturday.day}';
    return '$start – $end';
  }

  Widget _weekPage(B5ProfileStats stats, ColorScheme scheme) {
    final DateTime today = DateTime.now();
    final DateTime sunday =
        DateTime(today.year, today.month, today.day)
            .subtract(Duration(days: today.weekday % 7));
    final DateTime saturday = sunday.add(const Duration(days: 6));
    return GestureDetector(
      onTap: widget.onOpenHistory,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(
                child: Text(
                  stats.weekTitle,
                  style: const TextStyle(
                    fontSize: 16,
                    fontWeight: FontWeight.bold,
                  ),
                ),
              ),
              Text(
                _weekRangeLabel(sunday, saturday),
                style: TextStyle(fontSize: 13, color: scheme.onSurfaceVariant),
              ),
            ],
          ),
          const SizedBox(height: 6),
          profileBigNumberLine(stats.weekHours, stats.hoursUnit, scheme),
          const SizedBox(height: 4),
          Expanded(
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.center,
              children: <Widget>[
                profileCountsColumn(
                  stats.weekMovies,
                  stats.weekSeries,
                  stats,
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: CustomPaint(
                    painter: _ProfileBarsPainter(
                      values: stats.weekDaily,
                      labels: stats.weekdayShortLabels,
                      barColor: _profileAmber,
                      emptyColor: scheme.surfaceContainerHigh,
                      textColor: scheme.onSurfaceVariant,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _last7Page(B5ProfileStats stats, ColorScheme scheme) {
    return GestureDetector(
      onTap: widget.onOpenHistory,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            stats.last7Title,
            style: const TextStyle(fontSize: 16, fontWeight: FontWeight.bold),
          ),
          const SizedBox(height: 6),
          profileBigNumberLine(stats.last7Hours, stats.hoursUnit, scheme),
          const SizedBox(height: 2),
          profileDeltaLine(
            stats.last7Hours - stats.prev7Hours,
            stats.hoursUnit,
            scheme,
          ),
          const SizedBox(height: 4),
          Expanded(
            child: CustomPaint(
              painter: _ProfileLinePainter(
                values: stats.last7Daily,
                lineColor: _profilePurple,
                gridColor: scheme.surfaceContainerHigh,
              ),
            ),
          ),
        ],
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final B5ProfileStats stats = widget.stats;
    final List<Widget> pages = <Widget>[
      if (widget.todayPage != null) widget.todayPage!,
      _weekPage(stats, scheme),
      _last7Page(stats, scheme),
    ];
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: <Widget>[
      profileCardShell(
        context,
        Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            Row(
              children: <Widget>[
                Expanded(child: _profileCardTitle(stats.cardOverviewTitle)),
                Icon(
                  Icons.chevron_right,
                  color: scheme.onSurfaceVariant,
                ),
              ],
              ),
              const SizedBox(height: 4),
              SizedBox(
                height: widget.pagerHeight,
                child: PageView(
                  onPageChanged: (int i) => setState(() => _page = i),
                  children: pages,
                ),
              ),
            ],
          ),
        ),
        // Dots outside the card, below it (upstream
        // buildOverviewDots: selected solid, others outlined grey).
        Row(
          mainAxisAlignment: MainAxisAlignment.center,
          children: <Widget>[
            for (int i = 0; i < pages.length; i++)
              Container(
                width: 8,
                height: 8,
                margin: EdgeInsets.only(left: i > 0 ? 6 : 0, bottom: 12),
                decoration: BoxDecoration(
                  shape: BoxShape.circle,
                  color: i == _page
                      ? scheme.onSurface
                      : scheme.outline,
                ),
              ),
          ],
        ),
      ],
    );
  }
}

// ------------------------------------------------------------------
// Month: label + big number + delta + legend + stacked bars +
// TOP3 (upstream ProfileFragment.fillMonth + buildTop3Row,
// L1465–1581). TOP3 shows only when a trend tile is visible
// ([showTop3]); the bar color is purple for movies, amber for
// series (upstream ProfileMonthChartView).
// ------------------------------------------------------------------

class ProfileMonthCard extends StatelessWidget {
  const ProfileMonthCard({
    super.key,
    required this.stats,
    required this.showTop3,
    required this.onOpenHistory,
  });

  final B5ProfileStats stats;
  final bool showTop3;
  final VoidCallback onOpenHistory;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    double maxTop = 0;
    for (final B5ProfileNameCount e in stats.monthTop3) {
      if (e.hours > maxTop) maxTop = e.hours;
    }
    if (maxTop <= 0) maxTop = 1;
    return profileCardShell(
      context,
      Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              Expanded(child: _profileCardTitle(stats.cardMonthTitle)),
              Text(
                stats.monthLabel,
                style: TextStyle(fontSize: 13, color: scheme.onSurfaceVariant),
              ),
            ],
          ),
          const SizedBox(height: 6),
          profileBigNumberLine(stats.monthHours, stats.hoursUnit, scheme),
          const SizedBox(height: 2),
          profileDeltaLine(
            stats.monthHours - stats.lastMonthHours,
            stats.hoursUnit,
            scheme,
          ),
          const SizedBox(height: 8),
          Row(
            children: <Widget>[
              _legendDot(_profileAmber),
              _legendLabel(stats.monthLegendSeries),
              _legendDot(_profilePurple),
              _legendLabel(stats.monthLegendMovies),
            ],
          ),
          const SizedBox(height: 4),
          GestureDetector(
            onTap: onOpenHistory,
            child: SizedBox(
              height: 120,
              width: double.infinity,
              child: CustomPaint(
                painter: _ProfileMonthPainter(
                  series: stats.monthDailySeries,
                  movies: stats.monthDailyMovies,
                  gridColor: scheme.surfaceContainerHigh,
                ),
              ),
            ),
          ),
          if (showTop3) ...<Widget>[
            const SizedBox(height: 12),
            Text(
              stats.monthTop3Title,
              style: const TextStyle(fontSize: 14, fontWeight: FontWeight.bold),
            ),
            if (stats.monthTop3.isEmpty)
              Padding(
                padding: const EdgeInsets.only(top: 4),
                child: Text(
                  stats.monthNoRecordText,
                  style: TextStyle(fontSize: 14, color: scheme.onSurfaceVariant),
                ),
              )
            else
              for (final B5ProfileNameCount entry in stats.monthTop3)
                _top3Row(entry, maxTop, stats, scheme),
          ],
        ],
      ),
    );
  }

  Widget _legendDot(Color color) {
    return Container(
      width: 8,
      height: 8,
      decoration: BoxDecoration(color: color, shape: BoxShape.circle),
    );
  }

  Widget _legendLabel(String text) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(6, 0, 16, 0),
      child: Text(text, style: const TextStyle(fontSize: 13)),
    );
  }

  Widget _top3Row(
    B5ProfileNameCount entry,
    double maxHours,
    B5ProfileStats stats,
    ColorScheme scheme,
  ) {
    final double fill = entry.hours < maxHours * 0.05
        ? maxHours * 0.05
        : entry.hours;
    // flex must stay > 0 (Expanded flex 0 takes no space and the
    // rest segment is dropped entirely when the entry is the max).
    final int fillFlex = math.max(1, (fill * 1000).round());
    final int restFlex = math.max(0, ((maxHours - fill) * 1000).round());
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 6),
      child: Row(
        children: <Widget>[
          Expanded(
            child: Text(
              entry.name,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: const TextStyle(fontSize: 14),
            ),
          ),
          const SizedBox(width: 8),
          Expanded(
            flex: 2,
            child: Row(
              children: <Widget>[
                Expanded(
                  flex: fillFlex,
                  child: Container(
                    height: 8,
                    decoration: BoxDecoration(
                      color:
                          entry.movie ? _profilePurple : _profileAmber,
                      borderRadius: BorderRadius.circular(4),
                    ),
                  ),
                ),
                if (restFlex > 0)
                  Expanded(
                    flex: restFlex,
                    child: const SizedBox(height: 8),
                  ),
              ],
            ),
          ),
          const SizedBox(width: 8),
          Text(
            '${entry.hours.toStringAsFixed(2)} ${stats.hoursUnit}',
            style: TextStyle(fontSize: 13, color: scheme.onSurfaceVariant),
          ),
        ],
      ),
    );
  }
}

// ------------------------------------------------------------------
// Genres: full-width stacked bar + total + summary + legend rows
// (upstream ProfileFragment.fillGenres, L1583–1631). Colors cycle
// purple / amber / green (upstream GENRE_COLORS).
// ------------------------------------------------------------------

class ProfileGenresCard extends StatelessWidget {
  const ProfileGenresCard({super.key, required this.stats});

  final B5ProfileStats stats;

  static const List<Color> _genreColors = <Color>[
    _profilePurple,
    _profileAmber,
    _profileGreen,
  ];

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    if (stats.genreHours.isEmpty) {
      return profileCardShell(
        context,
        Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            _profileCardTitle(stats.cardGenresTitle),
            const SizedBox(height: 8),
            Text(
              stats.genresNoDataText,
              style: TextStyle(fontSize: 14, color: scheme.onSurfaceVariant),
            ),
          ],
        ),
      );
    }
    return profileCardShell(
      context,
      Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          _profileCardTitle(stats.cardGenresTitle),
          const SizedBox(height: 12),
          ClipRRect(
            borderRadius: BorderRadius.circular(5),
            child: Container(
              height: 10,
              color: scheme.surfaceContainerHigh,
              child: Row(
                children: <Widget>[
                  for (int i = 0; i < stats.genreHours.length; i++)
                    Expanded(
                      flex: math.max(
                        1,
                        (stats.genreHours[i].hours * 1000).round(),
                      ),
                      child: Container(
                        color: _genreColors[i % _genreColors.length],
                      ),
                    ),
                ],
              ),
            ),
          ),
          const SizedBox(height: 6),
          profileBigNumberLine(
            stats.genreHoursTotal,
            stats.hoursUnit,
            scheme,
          ),
          const SizedBox(height: 2),
          Text(
            formatProfile(
              stats.genresSummaryFormat,
              <Object>[stats.movieCount, stats.seriesCount],
            ),
            style: const TextStyle(fontSize: 14),
          ),
          for (int i = 0; i < stats.genreHours.length; i++)
            Padding(
              padding: const EdgeInsets.only(top: 6),
              child: Row(
                children: <Widget>[
                  Container(
                    width: 8,
                    height: 8,
                    decoration: BoxDecoration(
                      color: _genreColors[i % _genreColors.length],
                      shape: BoxShape.circle,
                    ),
                  ),
                  const SizedBox(width: 6),
                  Text(
                    '${stats.genreHours[i].name} '
                    '${stats.genreHoursTotal > 0 ? (stats.genreHours[i].hours * 100 / stats.genreHoursTotal).round() : 0}%',
                    style: const TextStyle(fontSize: 14),
                  ),
                ],
              ),
            ),
        ],
      ),
    );
  }
}

// ------------------------------------------------------------------
// Tiles: favorites / watching / trend1 / trend2 (upstream
// ProfileFragment.buildTile + buildFavoritesTile +
// buildWatchingTile + buildTrendTile, L326–367 / 1194–1272).
// Tile chrome: containerHighest, radius 16, min heights 120 / 150 /
// 158 (favorites / watching / trend). A lone tile in a row is full
// width (upstream weighted LinearLayout); two tiles share the row
// and IntrinsicHeight stretches the shorter one to the row height
// (upstream MATCH_PARENT tile height, 13ec04c4-adjacent fix
// "收藏对齐": tileLayoutParams height MATCH_PARENT).
// ------------------------------------------------------------------

Widget _profileTileShell(
  BuildContext context,
  double minHeight,
  Widget child,
) {
  final ColorScheme scheme = Theme.of(context).colorScheme;
  return Card(
    margin: EdgeInsets.zero,
    color: glassButtonColor(context, scheme.surfaceContainerHighest),
    shape: glassFrameShape(context, 16),
    child: ConstrainedBox(
      constraints: BoxConstraints(minHeight: minHeight),
      child: Padding(
        padding: const EdgeInsets.all(12),
        child: child,
      ),
    ),
  );
}

Widget _profileTileMore(VoidCallback? onPressed) {
  return Align(
    alignment: Alignment.topRight,
    child: GestureDetector(
      onTap: onPressed,
      child: const Text('…', style: TextStyle(fontSize: 20)),
    ),
  );
}

Widget _profileTileNumber(String text) {
  return Text(
    text,
    style: const TextStyle(fontSize: 22, fontWeight: FontWeight.bold),
  );
}

Widget _profileTileLabel(String text) {
  return Text(text, style: const TextStyle(fontSize: 13));
}

/// Favorites tile: count + label, tap opens the keep page.
class ProfileFavoritesTile extends StatelessWidget {
  const ProfileFavoritesTile({
    super.key,
    required this.stats,
    required this.keepCount,
    required this.onOpenKeep,
  });

  final B5ProfileStats stats;
  final int keepCount;
  final VoidCallback onOpenKeep;

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      onTap: onOpenKeep,
      child: _profileTileShell(
        context,
        120,
        Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            _profileTileMore(null),
            _profileTileNumber('$keepCount'),
            _profileTileLabel(stats.cardFavoritesTitle),
          ],
        ),
      ),
    );
  }
}

/// Watching tile: count + label + poster fan (max 3, overlapped);
/// "…" opens the poster/square menu.
class ProfileWatchingTile extends StatelessWidget {
  const ProfileWatchingTile({
    super.key,
    required this.stats,
    required this.watching,
    required this.onOpenHistory,
    required this.onTileModeMenu,
  });

  final B5ProfileStats stats;
  final List<C2HistoryItem> watching;
  final VoidCallback onOpenHistory;
  final VoidCallback onTileModeMenu;

  @override
  Widget build(BuildContext context) {
    return GestureDetector(
      onTap: onOpenHistory,
      child: _profileTileShell(
        context,
        150,
        Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: <Widget>[
            _profileTileMore(onTileModeMenu),
            _profileTileNumber('${watching.length}'),
            _profileTileLabel(stats.cardWatchingTitle),
            const SizedBox(height: 8),
            Row(
              children: <Widget>[
                for (int i = 0; i < watching.length && i < 3; i++)
                  Container(
                    margin: EdgeInsets.only(left: i > 0 ? -10 : 0),
                    child: ClipRRect(
                      borderRadius: BorderRadius.circular(4),
                      child: SizedBox(
                        width: 30,
                        child: PicImage(
                          picUrl: watching[i].picUrl,
                          picReferer: watching[i].picReferer,
                          picCookie: watching[i].picCookie,
                          picUserAgent: watching[i].picUserAgent,
                          picExtraHeadersJson:
                              watching[i].picExtraHeadersJson,
                          fallbackPicUrl: watching[i].fallbackPicUrl,
                          placeholderText: watching[i].placeholderText,
                          placeholderColor: watching[i].placeholderColor,
                          height: 45,
                        ),
                      ),
                    ),
                  ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

/// Trend tile: genre name + last-7-days hours + delta + mini line
/// chart (upstream buildTrendTile; no tap target upstream).
class ProfileTrendTile extends StatelessWidget {
  const ProfileTrendTile({super.key, required this.trend, required this.stats});

  final B5ProfileGenreTrend trend;
  final B5ProfileStats stats;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    return _profileTileShell(
      context,
      158,
      Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Text(
            trend.name,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: const TextStyle(fontSize: 15, fontWeight: FontWeight.bold),
          ),
          profileBigNumberLine(trend.last7Hours, stats.hoursUnit, scheme),
          profileDeltaLine(
            trend.last7Hours - trend.prev7Hours,
            stats.hoursUnit,
            scheme,
          ),
          const SizedBox(height: 4),
          Expanded(
            child: CustomPaint(
              painter: _ProfileLinePainter(
                values: trend.last7Daily,
                lineColor: _profilePurple,
                gridColor: scheme.surfaceContainerHigh,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// Watching poster section (full-width block, upstream
/// buildWatchingPosterSection, L1273–1437): header "在看 N ›" + "…",
/// 3-column poster grid; poster tap resumes via C2HostApi
/// (HistoryResumeCoordinator.open, the C2 openHistoryItem chain).
/// The year line is omitted: C2HistoryItem carries no year.
class ProfileWatchingPosterSection extends StatelessWidget {
  const ProfileWatchingPosterSection({
    super.key,
    required this.stats,
    required this.watching,
    required this.onOpenHistory,
    required this.onTileModeMenu,
  });

  final B5ProfileStats stats;
  final List<C2HistoryItem> watching;
  final VoidCallback onOpenHistory;
  final VoidCallback onTileModeMenu;

  @override
  Widget build(BuildContext context) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final C2HostApi c2Api = C2HostApi();
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 4, 16, 0),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Row(
            children: <Widget>[
              GestureDetector(
                onTap: onOpenHistory,
                child: Row(
                  children: <Widget>[
                    Text(
                      formatProfile(
                        stats.watchingPosterTitleFormat,
                        <Object>[watching.length],
                      ),
                      style: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                    const SizedBox(width: 4),
                    Text(
                      '›',
                      style: TextStyle(
                        fontSize: 20,
                        color: scheme.onSurfaceVariant,
                      ),
                    ),
                  ],
                ),
              ),
              const Spacer(),
              GestureDetector(
                onTap: onTileModeMenu,
                child: Text(
                  '…',
                  style: TextStyle(
                    fontSize: 20,
                    color: scheme.onSurfaceVariant,
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 8),
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              for (int i = 0; i < watching.length; i++)
                Expanded(
                  child: Padding(
                    padding: EdgeInsets.only(left: i > 0 ? 12 : 0),
                    child: GestureDetector(
                      onTap: () => c2Api.openHistoryItem(
                        watching[i].cid,
                        watching[i].key,
                      ),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: <Widget>[
                          AspectRatio(
                            aspectRatio: 2 / 3,
                            child: Stack(
                              children: <Widget>[
                                ClipRRect(
                                  borderRadius: BorderRadius.circular(8),
                                  child: SizedBox.expand(
                                    child: PicImage(
                                      picUrl: watching[i].picUrl,
                                      picReferer: watching[i].picReferer,
                                      picCookie: watching[i].picCookie,
                                      picUserAgent:
                                          watching[i].picUserAgent,
                                      picExtraHeadersJson: watching[i]
                                          .picExtraHeadersJson,
                                      fallbackPicUrl:
                                          watching[i].fallbackPicUrl,
                                      placeholderText:
                                          watching[i].placeholderText,
                                      placeholderColor:
                                          watching[i].placeholderColor,
                                      height: 180,
                                    ),
                                  ),
                                ),
                                if (watching[i].remarks.isNotEmpty)
                                  Positioned(
                                    left: 4,
                                    bottom: 4,
                                    child: _posterBadge(watching[i].remarks),
                                  ),
                                if (watching[i].durationMs > 0 &&
                                    watching[i].positionMs > 0)
                                  Positioned(
                                    right: 4,
                                    bottom: 4,
                                    child: _posterBadge(
                                      '${watching[i].positionMs * 100 ~/ watching[i].durationMs}%',
                                    ),
                                  ),
                              ],
                            ),
                          ),
                          const SizedBox(height: 4),
                          SizedBox(
                            width: double.infinity,
                            child: Text(
                              watching[i].vodName,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              textAlign: TextAlign.center,
                              style: const TextStyle(fontSize: 14),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
            ],
          ),
          const SizedBox(height: 14),
        ],
      ),
    );
  }

  Widget _posterBadge(String text) {
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 1),
      decoration: BoxDecoration(
        // Poster badge: denser scrim + glass frame while the
        // global glass is on, so the white label stays readable
        // over bright poster art; the historical 50% scrim off.
        color: uiConfig.value.globalGlassActive
            ? const Color(0xBF000000)
            : const Color(0x80000000),
        borderRadius: BorderRadius.circular(4),
        border: glassDesignFrameBorder(),
      ),
      child: Text(
        text,
        maxLines: 1,
        overflow: TextOverflow.ellipsis,
        style: const TextStyle(fontSize: 11, color: Colors.white),
      ),
    );
  }
}

/// Tile-mode menu (upstream showTileModeMenu: 海报 / 方块 with a
/// check on the current mode). A centered dialog instead of an
/// anchored popup menu: the tile "…" tap carries no anchor rect
/// through the VoidCallback, and a guessed RelativeRect would put
/// the menu in the wrong place on wide screens. The caller persists
/// the choice.
Future<void> showProfileTileModeMenu(
  BuildContext context,
  B5ProfileStats stats,
  String currentMode,
  ValueChanged<String> onMode,
) async {
  final String? chosen = await showDialog<String>(
    context: context,
    barrierColor: glassBarrierColor(),
    builder: (BuildContext context) {
      return glassDialog(
        context: context,
        child: GlassDialogShell(
          contentPadding: const EdgeInsets.symmetric(vertical: 12),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: <Widget>[
              SimpleDialogOption(
                onPressed: () => Navigator.of(context).pop('poster'),
                child: Text(
                  currentMode == 'poster'
                      ? '✓ ${stats.tilePosterLabel}'
                      : stats.tilePosterLabel,
                ),
              ),
              SimpleDialogOption(
                onPressed: () => Navigator.of(context).pop('square'),
                child: Text(
                  currentMode == 'square'
                      ? '✓ ${stats.tileSquareLabel}'
                      : stats.tileSquareLabel,
                ),
              ),
            ],
          ),
        ),
      );
    },
  );
  if (chosen != null && chosen != currentMode) onMode(chosen);
}

// ------------------------------------------------------------------
// Layout editor: bottom sheet (upstream ProfileEditorDialog,
// L1–125, rewritten 8f9f64a3 from AlertDialog to a bottom panel):
// one row per card (name + show switch + up/down), Done button;
// the caller saves on every dismiss (Done / swipe / back).
// ------------------------------------------------------------------

/// Opens the card manager and saves the edited layout through
/// [onSave] when the sheet dismisses for any reason.
Future<void> showProfileLayoutEditor(
  BuildContext context,
  B5ProfileStats stats,
  B5ProfileLayout layout,
  ValueChanged<B5ProfileLayout> onSave,
) async {
  final List<String> order = List<String>.from(layout.order);
  final Set<String> hidden = Set<String>.from(layout.hidden);
  String titleOf(String key) {
    switch (key) {
      case 'calendar':
        return stats.cardCalendarTitle;
      case 'history':
        return stats.cardHistoryTitle;
      case 'tracking':
        return stats.cardTrackingTitle;
      case 'overview':
        return stats.cardOverviewTitle;
      case 'favorites':
        return stats.cardFavoritesTitle;
      case 'month':
        return stats.cardMonthTitle;
      case 'watching':
        return stats.cardWatchingTitle;
      case 'trend1':
        return stats.cardTrend1Title;
      case 'trend2':
        return stats.cardTrend2Title;
      case 'genres':
        return stats.cardGenresTitle;
      default:
        return key;
    }
  }

  await showModalBottomSheet<void>(
    context: context,
    barrierColor: glassBarrierColor(),
    isScrollControlled: true,
    backgroundColor: Colors.transparent,
    shape: RoundedRectangleBorder(
      borderRadius: BorderRadius.vertical(
        top: Radius.circular(uiStyle.value.tokens.sheetRadius),
      ),
    ),
    builder: (BuildContext sheetContext) {
      return glassSheet(
        context: sheetContext,
        child: StatefulBuilder(
          builder: (BuildContext context, StateSetter setSheetState) {
            return Padding(
              padding: EdgeInsets.only(
                bottom: MediaQuery.paddingOf(context).bottom,
              ),
              child: SingleChildScrollView(
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(16, 16, 16, 16),
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: <Widget>[
                    Row(
                      children: <Widget>[
                        Expanded(
                          child: Text(
                            stats.manageLabel,
                            style: const TextStyle(
                              fontSize: 16,
                              fontWeight: FontWeight.bold,
                            ),
                          ),
                        ),
                        TextButton(
                          onPressed: () => Navigator.of(context).pop(),
                          child: Text(stats.doneLabel),
                        ),
                      ],
                      ),
                      for (int i = 0; i < order.length; i++)
                        Row(
                          children: <Widget>[
                            Expanded(
                              child: Opacity(
                                opacity: hidden.contains(order[i]) ? 0.45 : 1,
                                child: Text(
                                  titleOf(order[i]),
                                  style: const TextStyle(fontSize: 15),
                                ),
                              ),
                            ),
                            UiStyleSwitch(
                              value: !hidden.contains(order[i]),
                              onChanged: (bool checked) {
                                setSheetState(() {
                                  if (checked) {
                                    hidden.remove(order[i]);
                                  } else {
                                    hidden.add(order[i]);
                                  }
                                });
                              },
                            ),
                            IconButton(
                              icon: const Icon(Icons.arrow_upward),
                              onPressed: i > 0
                                  ? () {
                                      setSheetState(() {
                                        final String tmp = order[i - 1];
                                        order[i - 1] = order[i];
                                        order[i] = tmp;
                                      });
                                    }
                                  : null,
                            ),
                            IconButton(
                              icon: const Icon(Icons.arrow_downward),
                              onPressed: i < order.length - 1
                                  ? () {
                                      setSheetState(() {
                                        final String tmp = order[i + 1];
                                        order[i + 1] = order[i];
                                        order[i] = tmp;
                                      });
                                    }
                                  : null,
                            ),
                          ],
                        ),
                    ],
                  ),
                ),
              ),
            );
          },
          ),
      );
    },
  );
  // Saved on every dismiss (upstream onDismiss), not only on Done.
  onSave(
    B5ProfileLayout(
      order: order,
      hidden: hidden.toList(),
      watchingTileMode: layout.watchingTileMode,
    ),
  );
}

// ------------------------------------------------------------------
// Charts (CustomPaint ports of the upstream views; geometry and
// colors copied from the Java originals).
// ------------------------------------------------------------------

/// Stacked daily bars: bottom movies purple, top series amber
/// (upstream ProfileMonthChartView: SERIES_COLOR #FFF59E0B,
/// MOVIES_COLOR #FF6366F1; bar width min(10dp, slot*0.6), 3 grid
/// lines, bottom day labels 1 / mid / last).
class _ProfileMonthPainter extends CustomPainter {
  _ProfileMonthPainter({
    required this.series,
    required this.movies,
    required this.gridColor,
  });

  final List<double> series;
  final List<double> movies;
  final Color gridColor;

  @override
  void paint(Canvas canvas, Size size) {
    final int days = series.length > movies.length
        ? series.length
        : movies.length;
    if (days == 0) return;
    double max = 0;
    for (int i = 0; i < days; i++) {
      final double s = i < series.length ? series[i] : 0;
      final double m = i < movies.length ? movies[i] : 0;
      if (s + m > max) max = s + m;
    }
    if (max <= 0) max = 1;
    const double left = 8;
    final double right = size.width - 8;
    const double top = 10;
    final double bottom = size.height - 22;
    final Paint gridPaint = Paint()..color = gridColor;
    for (int i = 1; i <= 3; i++) {
      final double y = top + (bottom - top) * i / 4;
      canvas.drawLine(Offset(left, y), Offset(right, y), gridPaint);
    }
    final double slot = (right - left) / days;
    final double barWidth = slot * 0.6 < 10 ? slot * 0.6 : 10;
    for (int i = 0; i < days; i++) {
      final double s = i < series.length ? series[i] : 0;
      final double m = i < movies.length ? movies[i] : 0;
      final double cx = left + slot * i + slot / 2;
      final double totalH = (s + m) / max * (bottom - top);
      final double movieH = m / max * (bottom - top);
      final RRect movieRect = RRect.fromRectAndRadius(
        Rect.fromCenter(
          center: Offset(cx, bottom - movieH / 2),
          width: barWidth,
          height: movieH,
        ),
        const Radius.circular(2),
      );
      canvas.drawRRect(
        movieRect,
        Paint()..color = _profilePurple,
      );
      if (s > 0) {
        final RRect seriesRect = RRect.fromRectAndRadius(
          Rect.fromCenter(
            center: Offset(cx, bottom - movieH - (totalH - movieH) / 2),
            width: barWidth,
            height: totalH - movieH,
          ),
          const Radius.circular(2),
        );
        canvas.drawRRect(
          seriesRect,
          Paint()..color = _profileAmber,
        );
      }
    }
  }

  @override
  bool shouldRepaint(covariant _ProfileMonthPainter old) =>
      old.series != series || old.movies != movies;
}

/// 7 bars, Sunday–Saturday (upstream ProfileBarsChartView:
/// BAR_COLOR amber, zero value = 6dp grey pill, labels only on
/// indices 0/3/6).
class _ProfileBarsPainter extends CustomPainter {
  _ProfileBarsPainter({
    required this.values,
    required this.labels,
    required this.barColor,
    required this.emptyColor,
    required this.textColor,
  });

  final List<double> values;
  final List<String> labels;
  final Color barColor;
  final Color emptyColor;
  final Color textColor;

  @override
  void paint(Canvas canvas, Size size) {
    final int n = values.length;
    if (n == 0) return;
    double max = 0;
    for (final double v in values) {
      if (v > max) max = v;
    }
    if (max <= 0) max = 1;
    const double left = 6;
    final double right = size.width - 6;
    const double top = 8;
    final double bottom = size.height - 20;
    final double slot = (right - left) / n;
    final double barWidth = slot * 0.55 < 20 ? slot * 0.55 : 20;
    for (int i = 0; i < n; i++) {
      final double cx = left + slot * i + slot / 2;
      if (values[i] > 0) {
        final double h = values[i] / max * (bottom - top);
        canvas.drawRRect(
          RRect.fromRectAndRadius(
            Rect.fromCenter(
              center: Offset(cx, bottom - h / 2),
              width: barWidth,
              height: h,
            ),
            const Radius.circular(4),
          ),
          Paint()..color = barColor,
        );
      } else {
        canvas.drawRRect(
          RRect.fromRectAndRadius(
            Rect.fromCenter(
              center: Offset(cx, bottom - 3),
              width: barWidth,
              height: 6,
            ),
            const Radius.circular(3),
          ),
          Paint()..color = emptyColor,
        );
      }
      if (i == 0 || i == 3 || i == 6) {
        final String label = i < labels.length ? labels[i] : '';
        if (label.isNotEmpty) {
          final TextPainter tp = TextPainter(
            text: TextSpan(
              text: label,
              style: TextStyle(fontSize: 11, color: textColor),
            ),
            textDirection: TextDirection.ltr,
          )..layout();
          tp.paint(
            canvas,
            Offset(cx - tp.width / 2, size.height - 16),
          );
        }
      }
    }
  }

  @override
  bool shouldRepaint(covariant _ProfileBarsPainter old) =>
      old.values != values;
}

/// Purple line + gradient fill, 3 grid lines, no x labels
/// (upstream ProfileLineChartView: LINE_COLOR #FF6366F1, fill
/// alpha 70 fading to transparent).
class _ProfileLinePainter extends CustomPainter {
  _ProfileLinePainter({
    required this.values,
    required this.lineColor,
    required this.gridColor,
  });

  final List<double> values;
  final Color lineColor;
  final Color gridColor;

  @override
  void paint(Canvas canvas, Size size) {
    final int n = values.length;
    if (n == 0) return;
    double max = 0;
    for (final double v in values) {
      if (v > max) max = v;
    }
    if (max <= 0) max = 1;
    const double left = 8;
    final double right = size.width - 8;
    const double top = 10;
    final double bottom = size.height - 6;
    final Paint gridPaint = Paint()..color = gridColor;
    for (int i = 1; i <= 3; i++) {
      final double y = top + (bottom - top) * i / 4;
      canvas.drawLine(Offset(left, y), Offset(right, y), gridPaint);
    }
    final List<Offset> points = <Offset>[];
    for (int i = 0; i < n; i++) {
      final double x =
          n == 1 ? (left + right) / 2 : left + i * (right - left) / (n - 1);
      final double y = bottom - values[i] / max * (bottom - top);
      points.add(Offset(x, y));
    }
    final Path linePath = Path()..moveTo(points[0].dx, points[0].dy);
    for (int i = 1; i < points.length; i++) {
      linePath.lineTo(points[i].dx, points[i].dy);
    }
    final Path fillPath = Path.from(linePath)
      ..lineTo(points.last.dx, bottom)
      ..lineTo(points.first.dx, bottom)
      ..close();
    canvas.drawPath(
      fillPath,
      Paint()
        ..shader = LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          colors: <Color>[
            lineColor.withAlpha(70),
            const Color(0x00000000),
          ],
        ).createShader(Rect.fromLTWH(left, top, right - left, bottom - top)),
    );
    canvas.drawPath(
      linePath,
      Paint()
        ..color = lineColor
        ..strokeWidth = 2
        ..style = PaintingStyle.stroke,
    );
  }

  @override
  bool shouldRepaint(covariant _ProfileLinePainter old) =>
      old.values != values;
}
