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
