import 'package:pigeon/pigeon.dart';

@ConfigurePigeon(
  PigeonOptions(
    // Same layout as b4_enhance_messages.dart: generated Dart code
    // lives inside the module; the generated Java code lands in the host
    // app source tree so Gradle compiles it. Paths are relative to the
    // directory `dart run pigeon` runs from (the module root, see
    // .github/workflows/b8-c0.yml).
    dartOut: 'lib/pigeon/b5_personal_messages.g.dart',
    javaOut:
        '../app/src/main/java/com/github/maoyingshi/osc/tv/flutter/B5Messages.java',
    javaOptions: JavaOptions(
      package: 'com.github.maoyingshi.osc.tv.flutter',
      className: 'B5Messages',
    ),
  ),
)
@HostApi()
abstract class B5HostApi {
  /// Personal settings page (native SettingPersonalFragment): one
  /// snapshot with every row's title, value text and error flag, in the
  /// native layout order. All strings are resolved by the host; Dart
  /// never hard-codes locale strings and never recomputes a value.
  /// Icons, circle colors and chevrons are Dart-side presentation
  /// choices keyed by row key (see b5_personal_page.dart), mirroring
  /// fragment_setting_personal.xml. The page is flat: no conditional
  /// visibility anywhere (0 in the plan).
  B5PersonalSettings getPersonalSettings();

  /// Toggles. Each flips its Setting (plus the native side effects in
  /// the doc) and Dart re-fetches afterwards.
  void toggleFollowing();
  void togglePlaybackOverlay();
  void togglePlayBackToDetail();
  void toggleEpisodeHistory();
  void toggleTouchOptimization();
  void toggleLiquidGlass();
  void toggleGlassGlobal();
  void toggleShortDramaCollected();
  void toggleGlassDispersion();

  /// Cycles. Each advances its Setting to the next array value (clamped
  /// indices on the host) and Dart re-fetches afterwards.
  void cycleGlobalHistory();
  void cycleInterfaceFailover();
  void cycleSearchUi();
  void cycleSearchColumn();
  void cycleSiteColumn();
  void cycleSearchResultSort();

  /// Following reminder lead: cycles 关闭 → 15 → 30 → 60 分钟
  /// (FollowingSettings.reminderLeadMinutes) and re-plans every
  /// tracked show's reminder. The upstream row lives in the native
  /// SettingFragment, which the fork does not have; the personal
  /// page is its Flutter home.
  void cycleFollowingReminder();

  /// Opens the home theme library (route /home-theme): the ported
  /// PeekPro home themes. The selection itself is Dart-side state
  /// persisted through the ui_config channel.
  void openHomeTheme();

  /// Resets the four glass values to their defaults. Dart re-fetches
  /// afterwards.
  void resetGlass();

  /// Opens the native number-slider dialog for the search-thread count
  /// (1-100). Async: completes when a value is picked; closing it
  /// without picking completes nothing, and Dart does not await these
  /// calls (see the dialog contract in docs/b8-b3-settings-a.md §2.5 /
  /// docs/b8-b4-enhance.md §2.5), so no refresh is owed then.
  @async
  void openSearchThread();

  /// Aggregate search row: opens the native AggregateSearchDialog
  /// (default all-site scope + same-title merge + searchable-site
  /// management, upstream SettingPersonal). Async: completes when the
  /// dialog dismisses so Dart re-fetches the row summary.
  @async
  void openAggregateSearch();

  /// Opens the native speed dialog (0.5-5, step 0.25). Async: completes
  /// when a value is picked.
  @async
  void openPlaySpeed();

  /// Opens the native group-rule dialog. Async: completes when a rule
  /// change is reported; closing it without a change completes nothing.
  @async
  void openGroupRule();

  /// Opens the native number-slider dialogs for the glass values
  /// (blur 0-40, distortion 0-30, translucency 0-100, plus the
  /// independent global-glass pair: blur 0-40, translucency 0-100).
  /// Async: each completes when a value is picked.
  @async
  void openGlassBlur();
  @async
  void openGlassDistortion();
  @async
  void openGlassTranslucency();
  @async
  void openGlassGlobalBlur();
  @async
  void openGlassGlobalTranslucency();

  /// Auto-backup row: if backup is effectively enabled, turns it off
  /// (completes, state changed); otherwise asks for file access first
  /// (PermissionX, via the host Activity) and turns it on when granted
  /// (completes). If permission is denied the host shows a toast and
  /// completes nothing, and Dart does not await.
  @async
  void openAutoBackup();

  /// Opens the native reset-app confirm dialog. Fire-and-forget: the
  /// positive button resets the app (the process restarts), so there is
  /// nothing to refresh afterwards.
  void showResetAppDialog();

  /// Opens the native app-branding activity (B15 migrates it later).
  /// Fire-and-forget: it opens another screen.
  void openAppBranding();

  /// Settings search (native SettingSearchFragment): the full search
  /// index with every row's resolved title, subtitle and destination,
  /// plus the hint/empty texts. Dart filters this list locally
  /// (case-insensitive substring on title + subtitle, 300ms debounce),
  /// mirroring SettingSearchIndex.search(); the host does not filter per
  /// keystroke. The entries are built by reflecting the mobile-only
  /// SettingSearchIndex (see docs/b8-b5-personal.md §2.9); the
  /// flutterAvailable flag tells Dart whether the destination can be
  /// reached by a family-internal push (a migrated member) or must go
  /// through the host instead.
  B5SearchScreen getSettingSearch();

  /// Opens a search result's destination: finishes this Flutter
  /// screen, then opens the destination — a settings-family member via
  /// the router, or the subtitle page (page 6, a top-level C1 route).
  /// When rowId is non-empty, the settings home opens with that row
  /// deep-linked (B7HostApiImpl pending row). Fire-and-forget: it
  /// leaves this screen.
  void openSearchEntry(int page, String rowId);

  /// History-watch stats for the two cards below the tracking
  /// section (upstream ProfileStats.load() history/today slice:
  /// ProfileFragment HISTORY card + OVERVIEW today page). One
  /// snapshot: the host aggregates History.getForDisplay() once and
  /// Dart only lays the numbers out. Data caliber mirrors upstream
  /// exactly — watched hours are min(position, duration) in hours
  /// (0 when there is no progress); today is createTime >= local
  /// midnight; a record counts as a movie when its type name contains
  /// "电影", as a series when it contains "电视" or "剧" (record
  /// counts, not distinct titles); dailyHours has 70 entries with
  /// index 0 = 69 days ago and index 69 = today; todayHourly has 24
  /// entries by the hour of createTime. All labels are resolved by
  /// the host; Dart never hard-codes locale strings.
  B5ProfileHistoryStats getProfileHistoryStats();

  /// AI viewing-report button state (upstream 9435fc86 #22): visible
  /// only when the ai_viewing_report switch is on; the button title is
  /// host-resolved (ai_report_generate).
  B5AiReportState getAiReportState();

  /// "生成 AI 报告" tap: switch off is a no-op; AI unconfigured only
  /// shows a hint; otherwise a native privacy-confirm dialog (aggregate
  /// stats only) precedes the existing ViewingReportActivity.
  void openAiReport();

  /// Profile stats for the "我的" cards (upstream ProfileStats.load(),
  /// ProfileFragment at upstream HEAD 5e3a1ab8e6): the aggregate slice
  /// of the 10-card page. HISTORY + OVERVIEW-today are NOT here — they
  /// live in profile-history-stats' getProfileHistoryStats (same
  /// B5HostApi, landed on main as be76fb98); TRACKING reuses B14
  /// wholesale (item1, c0e5bfc109). Watching posters and the favorites
  /// count are NOT here either — Dart reads them from the existing
  /// C2HistoryScreen (getHistory, filtered to in-progress, max 4) and
  /// B2KeepScreen (getKeep, items.length). One host pass over
  /// History.getForDisplay() + FollowingStore + KeepDao; Dart only
  /// lays the numbers out. Async, not sync like
  /// getProfileHistoryStats: the pass reads FollowingStore (Room
  /// FollowingDatabase, built WITHOUT allowMainThreadQueries), so
  /// running it on the platform thread throws
  /// IllegalStateException ("Cannot access database on the main
  /// thread") — that is what blanked B23 with "加载失败" in run 91,
  /// while the sync history-stats call stays fine because AppDatabase
  /// is built WITH allowMainThreadQueries. The host runs the pass on
  /// Task.execute (B14 getFollowing precedent) and completes on the
  /// main thread; Dart awaits it exactly like a sync call.
  /// All labels are resolved by the host; Dart never hard-codes locale
  /// strings. The three *Format fields are host-resolved templates
  /// with upstream's %1$d / %2$s slots; Dart substitutes them in
  /// order (see b5_profile_cards.dart formatProfile).
  @async
  B5ProfileStats getProfileStats();

  /// Card layout: saved order + hidden set + watching tile mode
  /// (upstream ProfileLayout: Prefers keys profile_card_order /
  /// profile_card_hidden, tile mode profile_tile_mode_WATCHING).
  /// Missing keys default to the upstream enum order, nothing hidden,
  /// tile mode 'square'; keys the host does not know are skipped.
  B5ProfileLayout getProfileLayout();

  /// Persists a layout edited in the card manager (or a tile-mode
  /// switch from a tile "…" menu); Dart re-renders from the saved
  /// value, no refetch. Fire-and-forget: the editor saves on every
  /// dismiss (Done / swipe / back), mirroring upstream
  /// ProfileEditorDialog.onDismiss.
  void saveProfileLayout(B5ProfileLayout layout);
}

/// One row of the personal page, in native layout order. The key is a
/// fixed token (never a locale string); Dart switches on it for the icon,
/// circle color, chevron and tap handler.
class B5PersonalRow {
  B5PersonalRow({
    required this.key,
    required this.title,
    required this.text,
    required this.hasError,
  });

  String key;
  String title;
  String text;
  bool hasError;
}

class B5PersonalSettings {
  B5PersonalSettings({
    required this.screenTitle,
    required this.rows,
  });

  String screenTitle;
  List<B5PersonalRow> rows;
}

/// One settings-search index entry, with all strings resolved by the
/// host. page is the native HomeActivity fragment index (>= 0) or -1
/// for a settings-home row deep link (rowId != ""); rowId is "" when
/// the entry points at a page. flutterAvailable is true only when the
/// destination is a migrated family member (reachable by a
/// family-internal push).
class B5SearchEntry {
  B5SearchEntry({
    required this.title,
    required this.subtitle,
    required this.dest,
    required this.page,
    required this.rowId,
    required this.flutterAvailable,
  });

  String title;
  String subtitle;
  String dest;
  int page;
  String rowId;
  bool flutterAvailable;
}

class B5SearchScreen {
  B5SearchScreen({
    required this.hintText,
    required this.emptyText,
    required this.entries,
  });

  String hintText;
  String emptyText;
  List<B5SearchEntry> entries;
}

/// History-watch stats (see getProfileHistoryStats): the host
/// resolves every label; dailyHours is 70 daily watched hours
/// (index 0 = 69 days ago, index 69 = today); todayHourly is 24
/// hourly watched hours for today (index = hour of day).
class B5ProfileHistoryStats {
  B5ProfileHistoryStats({
    required this.historyTitle,
    required this.openHistoryLabel,
    required this.todayTitle,
    required this.hoursUnit,
    required this.moviesUnit,
    required this.seriesUnit,
    required this.dailyHours,
    required this.todayHours,
    required this.todayMovies,
    required this.todaySeries,
    required this.todayHourly,
  });

  String historyTitle;
  String openHistoryLabel;
  String todayTitle;
  String hoursUnit;
  String moviesUnit;
  String seriesUnit;
  List<double> dailyHours;
  double todayHours;
  int todayMovies;
  int todaySeries;
  List<double> todayHourly;
}

/// AI viewing-report button state (upstream 9435fc86 #22, fork B5
/// port): the host decides visibility from the ai_viewing_report
/// switch; Dart only renders the button when visible is true.
class B5AiReportState {
  B5AiReportState({required this.visible, required this.buttonTitle});

  bool visible;
  String buttonTitle;
}

/// Profile stats (see getProfileStats). weekDaily has 7 entries with
/// index 0 = Sunday (upstream weekDailySun); last7Daily has 7 entries
/// with index 0 = 6 days ago; monthDailySeries / monthDailyMovies have
/// one entry per day of the current month; genreTrends holds at most
/// the top 2 genres by last-7-days hours; genreHours holds at most
/// the top 3 genres by all-time hours. Hours are min(position,
/// duration) in hours (0 when there is no progress), exactly as
/// upstream ProfileStats.watchedHours; a record counts as a movie
/// when its type name contains "电影", as a series when it contains
/// "电视" or "剧".
class B5ProfileStats {
  B5ProfileStats({
    required this.pageTitle,
    required this.manageLabel,
    required this.manageModulesLabel,
    required this.doneLabel,
    required this.allHiddenText,
    required this.cardCalendarTitle,
    required this.cardHistoryTitle,
    required this.cardTrackingTitle,
    required this.cardOverviewTitle,
    required this.cardFavoritesTitle,
    required this.cardWatchingTitle,
    required this.cardMonthTitle,
    required this.cardTrend1Title,
    required this.cardTrend2Title,
    required this.cardGenresTitle,
    required this.calendarNoUpdates,
    required this.dayAiringsFormat,
    required this.weekTitle,
    required this.last7Title,
    required this.monthLabel,
    required this.monthTop3Title,
    required this.monthNoRecordText,
    required this.monthLegendSeries,
    required this.monthLegendMovies,
    required this.genresNoDataText,
    required this.genresSummaryFormat,
    required this.watchingPosterTitleFormat,
    required this.tilePosterLabel,
    required this.tileSquareLabel,
    required this.hoursUnit,
    required this.moviesUnit,
    required this.seriesUnit,
    required this.weekdayShortLabels,
    required this.calendarAirings,
    required this.weekHours,
    required this.weekMovies,
    required this.weekSeries,
    required this.weekDaily,
    required this.last7Hours,
    required this.prev7Hours,
    required this.last7Daily,
    required this.monthHours,
    required this.monthMovies,
    required this.monthSeries,
    required this.monthDailySeries,
    required this.monthDailyMovies,
    required this.lastMonthHours,
    required this.monthTop3,
    required this.genreTrends,
    required this.genreHours,
    required this.genreHoursTotal,
    required this.movieCount,
    required this.seriesCount,
  });

  /// profile_title ("我的").
  String pageTitle;

  /// profile_manage_cards ("管理卡片", editor sheet title).
  String manageLabel;

  /// profile_manage_modules ("管理模块", bottom button below the cards).
  String manageModulesLabel;

  /// profile_done ("完成").
  String doneLabel;

  /// profile_all_hidden.
  String allHiddenText;

  /// profile_card_* titles, in card-key order (used by the card
  /// manager rows and the card headers).
  String cardCalendarTitle;
  String cardHistoryTitle;
  String cardTrackingTitle;
  String cardOverviewTitle;
  String cardFavoritesTitle;
  String cardWatchingTitle;
  String cardMonthTitle;
  String cardTrend1Title;
  String cardTrend2Title;
  String cardGenresTitle;

  /// profile_no_updates (calendar strip status when nothing airs).
  String calendarNoUpdates;

  /// profile_day_airings template, e.g. "%1$d 部待播：%2$s".
  String dayAiringsFormat;

  /// profile_week_watch (overview week page title).
  String weekTitle;

  /// profile_last_7_days (overview last-7-days page title).
  String last7Title;

  /// Current month label, e.g. "12月" (upstream ProfileFragment
  /// monthName).
  String monthLabel;

  /// profile_month_top3.
  String monthTop3Title;

  /// profile_month_no_record.
  String monthNoRecordText;

  /// profile_legend_series / profile_legend_movies.
  String monthLegendSeries;
  String monthLegendMovies;

  /// profile_genres_no_data.
  String genresNoDataText;

  /// profile_genres_summary template, e.g. "%1$d 部电影 · %2$d 部剧".
  String genresSummaryFormat;

  /// profile_watching_poster_title template, e.g. "在看 %1$d".
  String watchingPosterTitleFormat;

  /// profile_tile_poster / profile_tile_square (tile "…" menu).
  String tilePosterLabel;
  String tileSquareLabel;

  /// profile_hours_unit / profile_movies_unit / profile_series_unit
  /// (same keys as getProfileHistoryStats resolves; each snapshot
  /// resolves its own copy so neither depends on the other).
  String hoursUnit;
  String moviesUnit;
  String seriesUnit;

  /// Locale short weekday names, Sunday first (7 entries; only
  /// indices 0/3/6 are drawn, upstream sunWeekdayLabels).
  List<String> weekdayShortLabels;

  /// This month's airings (nextAirAt inside the current month,
  /// air-date ascending): the calendar strip's dots + status line.
  List<B5ProfileAiring> calendarAirings;

  /// Sunday-week totals + per-day hours (index 0 = Sunday).
  double weekHours;
  int weekMovies;
  int weekSeries;
  List<double> weekDaily;

  /// Last 7 days vs the 7 days before, + last-7-days daily hours.
  double last7Hours;
  double prev7Hours;
  List<double> last7Daily;

  /// This month: totals, per-day series/movie hours, last month's
  /// total hours (for the ↑/↓ delta), and the top 3 by watched hours.
  double monthHours;
  int monthMovies;
  int monthSeries;
  List<double> monthDailySeries;
  List<double> monthDailyMovies;
  double lastMonthHours;
  List<B5ProfileNameCount> monthTop3;

  /// Genre trends (top 2 by last-7-days hours) and genre
  /// distribution (top 3 by all-time hours + total).
  List<B5ProfileGenreTrend> genreTrends;
  List<B5ProfileGenreHours> genreHours;
  double genreHoursTotal;

  /// All-time history counts by type name (genre card summary).
  int movieCount;
  int seriesCount;
}

/// One airing in the current month (upstream ProfileStats
/// upcomingThisMonth, reduced to what the calendar strip shows).
class B5ProfileAiring {
  B5ProfileAiring({
    required this.vodName,
    required this.nextAirAtMs,
  });

  String vodName;
  int nextAirAtMs;
}

/// One month-top-3 entry (upstream ProfileStats.NameCount).
class B5ProfileNameCount {
  B5ProfileNameCount({
    required this.name,
    required this.hours,
    required this.movie,
    required this.count,
  });

  String name;
  double hours;
  bool movie;
  int count;
}

/// One genre-trend tile (upstream ProfileStats.GenreTrend).
class B5ProfileGenreTrend {
  B5ProfileGenreTrend({
    required this.name,
    required this.last7Hours,
    required this.prev7Hours,
    required this.last7Daily,
  });

  String name;
  double last7Hours;
  double prev7Hours;
  List<double> last7Daily;
}

/// One genre-distribution entry (upstream ProfileStats.GenreHours).
class B5ProfileGenreHours {
  B5ProfileGenreHours({
    required this.name,
    required this.hours,
  });

  String name;
  double hours;
}

/// Saved card layout (upstream ProfileLayout). order holds card keys
/// in display order (upstream ProfileCard names, lower-cased in Dart:
/// calendar, history, tracking, overview, favorites, month, watching,
/// trend1, trend2, genres); hidden holds the hidden keys;
/// watchingTileMode is 'poster' or 'square' (upstream TileMode,
/// default 'square').
class B5ProfileLayout {
  B5ProfileLayout({
    required this.order,
    required this.hidden,
    required this.watchingTileMode,
  });

  List<String> order;
  List<String> hidden;
  String watchingTileMode;
}
