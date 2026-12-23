import 'package:pigeon/pigeon.dart';

@ConfigurePigeon(
  PigeonOptions(
    // Same layout as c0/c1/c2/b2/b13_messages.dart: generated Dart code
    // lives inside the module; the generated Java code lands in the host
    // app source tree so Gradle compiles it. Paths are relative to the
    // directory `dart run pigeon` runs from (the module root, see
    // .github/workflows/b8-c0.yml).
    dartOut: 'lib/pigeon/b14_following_messages.g.dart',
    javaOut:
        '../app/src/main/java/com/github/maoyingshi/osc/tv/flutter/B14Messages.java',
    javaOptions: JavaOptions(
      package: 'com.github.maoyingshi.osc.tv.flutter',
      className: 'B14Messages',
    ),
  ),
)
@HostApi()
abstract class B14HostApi {
  /// One-shot snapshot of the following list for the given filter index
  /// (0 all, 1 updates, 2 unwatched, 3 ended, 4 failed — native
  /// FILTER_* order). The host filters, sorts (LIST_ORDER) and formats
  /// every line; Dart only renders. Filtered rows are also what
  /// markAllRead acts on, like the native adapter items. Completes
  /// exactly once on every path; the 35s watchdog completes with an
  /// error (Dart shows its error/retry state).
  @async
  B14FollowingScreen getFollowing(int filterIndex);

  /// Check all followed items for updates (native checkAll: loops
  /// checkNow over FollowingStore.list()). The host toasts
  /// following_checking at start and check_done / check_failed at the
  /// end, like native. 180s watchdog (one network-bound check per
  /// item, native has no timeout); a late background completion after
  /// the watchdog is a no-op. Completes exactly once.
  @async
  B14ActionResult checkAll();

  /// Check one item for updates (native onCheck). The host toasts
  /// check_done / check_failed. 60s watchdog. Completes exactly once.
  @async
  B14ActionResult checkItem(String identityKey);

  /// Mark one item read (native onRead: local markRead + async bridge
  /// write, then the unread summary refreshes on the next snapshot).
  /// 10s watchdog. Completes exactly once.
  @async
  B14ActionResult markRead(String identityKey);

  /// Mark all currently visible (filtered) items read (native
  /// markAllRead: the keys come from the host's last snapshot, same
  /// filter as the list on screen). 10s watchdog. Completes exactly
  /// once.
  @async
  B14ActionResult markAllRead();

  /// Toggle the per-item notify switch (native onToggleNotify). On
  /// enable with SDK >= 33 and no POST_NOTIFICATIONS grant, the host
  /// requests the permission (PermissionX, B4 precedent); on deny the
  /// host toasts following_notification_permission_hint and the state
  /// stays off. 30s watchdog (covers the permission dialog wait).
  /// Completes exactly once.
  @async
  B14ActionResult toggleNotify(String identityKey);

  /// Follow the next season (native onFollowNextSeason: copies the
  /// Following + its preferred source, saves the new season, enqueues
  /// its check and toasts following_added). Returns the new season's
  /// identity key so Dart can scroll to it after refetch; empty when
  /// the item cannot be followed or the season already exists (the
  /// host then starts nothing). 10s watchdog. Completes exactly once.
  @async
  B14ActionResult followNextSeason(String identityKey);

  /// Continue watching (native onContinue). Fire-and-forget: the host
  /// reconciles + resolves history on a background thread, then starts
  /// VideoActivity.startFromFollowingHistory or TmdbDetailActivity, or
  /// toasts following_check_failed when no playable target exists.
  /// Dart refetches on resumed when the player/detail returns.
  void continuePlay(String identityKey);

  /// Change source (native onChangeSource). Fire-and-forget: opens
  /// SearchActivity via reflection (SearchActivity is mobile+leanback
  /// only, like native); errors toast. Dart refetches on resumed when
  /// the search page returns.
  void changeSource(String identityKey);

  /// Row tap detail dialog (native onOpenDetail). The host shows the
  /// same native dialog: official / source / watched lines plus the
  /// last error, and the 5 actions [continue, check, read, change
  /// source, unfollow] + close. The result completes when the chosen
  /// action settles (check / read / unfollow-confirm) or immediately
  /// for navigation actions and for a plain dismiss, so Dart can
  /// refetch right after. 60s watchdog (covers the check action
  /// inside the dialog). Completes exactly once.
  @async
  B14ActionResult openDetail(String identityKey);

  /// Unfollow confirm dialog (native onDelete). The host shows the
  /// confirm dialog; on confirm it cancels the scheduler + deletes,
  /// then the result completes; on cancel it completes immediately.
  /// Dart refetches after. 30s watchdog. Completes exactly once.
  @async
  B14ActionResult deleteItem(String identityKey);

  /// Server-import preview fetch (native startServerImport preview
  /// path). Validates the http(s) prefix, enables server import, then
  /// fetches the candidates; the fetched list is kept host-side for
  /// importServerCandidates, so the preview and the import see the same
  /// list. 60s watchdog (network). Completes exactly once.
  @async
  B14ImportPreview fetchServerCandidates(String url, String token);

  /// Imports the candidates kept by the last successful
  /// fetchServerCandidates call (native showServerPreview confirm
  /// path). The message carries the following_server_result text
  /// ("已导入 X，更新 Y"). 30s watchdog. Completes exactly once.
  @async
  B14ActionResult importServerCandidates();

  /// FOLLOW-4 calendar snapshot (one-shot, settled): the host loads
  /// FollowingStore.list() through FollowingCalendarRepository and
  /// completes when the snapshot stops loading (all seasons answered
  /// or failed), so Dart renders one settled screen. The host formats
  /// every display line (status / section headers / episode + status
  /// lines) with the native FollowingCalendarEntryAdapter rules; Dart
  /// only renders and does the week/month grid math. 90s watchdog
  /// (two season fetches in parallel, no native timeout); the host
  /// closes the repository on the watchdog so no threads leak.
  /// Completes exactly once.
  ///
  /// Multi-source (2a8226ac / 168c490a / ffd16256): `source` is a
  /// FollowingCalendarPolicy.CalendarSource name (FOLLOWING / TMDB /
  /// BANGUMI / TRAKT / ALL); empty means "use the persisted
  /// Setting.following_calendar_source". The snapshot echoes the
  /// resolved source plus the five pill labels, so Dart never
  /// hard-codes a source name or a locale string. Discovery rows
  /// (Bangumi / Trakt / TMDB public) are read-only overlays on the
  /// same projection: they never touch local following data.
  @async
  B14CalendarScreen getCalendar(String source, bool refresh);

  /// Search one discovery (Bangumi / Trakt / TMDB public) calendar
  /// entry by keyword: the native aggregate search (the same chain as
  /// the native calendar's onDiscoveryEntry). Fire-and-forget; Dart
  /// refetches on resumed when the search returns.
  void searchCalendarEntry(String keyword);

  /// Persist the user-pasted Trakt API Client ID (Setting
  /// trakt_client_id). Fire-and-forget; Dart refetches after.
  void setTraktClientId(String clientId);

  /// Persist user-supplied Trakt Client ID + Secret (device-local).
  void setTraktCredentials(String clientId, String clientSecret);

  /// Start device-code authorization; returns "user_code|url" or
  /// "error:message". Host polls for the token in background.
  @async
  String startTraktAuth();

  /// Clear Trakt tokens (credentials stay).
  void disconnectTrakt();

  /// Open one calendar entry: the same chain as continuePlay
  /// (reconcile + history -> VideoActivity.startFromFollowingHistory,
  /// else TmdbDetailActivity). Fire-and-forget; Dart refetches on
  /// resumed when the player/detail returns.
  void openCalendarEntry(String identityKey);
}

/// Following-list snapshot, in native display order. All display strings
/// and computed values come from the host; Dart only renders them.
class B14FollowingScreen {
  B14FollowingScreen({
    required this.items,
    required this.summary,
    required this.unreadCount,
    required this.filterIndex,
    required this.filterLabel,
    required this.emptyLabel,
    required this.checkAllLabel,
    required this.readAllLabel,
    required this.serverImportLabel,
    required this.calendarLabel,
    required this.continueLabel,
    required this.checkLabel,
    required this.readLabel,
    required this.changeSourceLabel,
    required this.deleteLabel,
    required this.importTitle,
    required this.importUrlHint,
    required this.importTokenHint,
    required this.importPreviewLabel,
    required this.importActionLabel,
    required this.cancelLabel,
    required this.title,
    required this.retryLabel,
    required this.errorText,
    required this.agendaTodayLabel,
    required this.agendaTomorrowLabel,
    required this.agendaWeekLabel,
    required this.agendaAllLabel,
    required this.agendaEmptyLabel,
    required this.agendaUnscheduledLabel,
    required this.agendaTodayShortLabel,
    required this.agendaCountFormat,
  });

  /// Filtered rows, LIST_ORDER sorted (hasUpdate first, then
  /// unwatchedCount desc, updatedAt desc, metadataUpdatedAt desc,
  /// createdAt desc). Empty when the following feature is disabled or
  /// no row matches the filter.
  List<B14FollowingItem> items;

  /// following_summary formatted with (visible rows, unread count).
  String summary;

  /// FollowingStore.unreadCount() — the same number B11 shows as the
  /// home bottom-bar badge.
  int unreadCount;

  int filterIndex;

  /// following_filter_* label for the current filter.
  String filterLabel;

  /// following_empty when the filter is ALL, else
  /// following_filter_empty.
  String emptyLabel;

  String checkAllLabel;
  String readAllLabel;
  String serverImportLabel;

  /// following_calendar_entry: the calendar button label on the
  /// following page header row (opens /following/calendar).
  String calendarLabel;

  /// Row action labels (same for every row): following_continue,
  /// following_check, following_read, following_change_source,
  /// following_cancel (the unfollow action — native labels the 5th
  /// detail-dialog action and the delete confirm button with it).
  String continueLabel;
  String checkLabel;
  String readLabel;
  String changeSourceLabel;
  String deleteLabel;

  /// Server-import dialog labels: following_server_import (title),
  /// following_server_url / following_server_token (field hints),
  /// following_server_preview (preview button),
  /// following_server_import_action (import button),
  /// dialog_negative (cancel button).
  String importTitle;
  String importUrlHint;
  String importTokenHint;
  String importPreviewLabel;
  String importActionLabel;
  String cancelLabel;

  /// Page title (nav_following) and the error-state retry label
  /// (error_retry).
  String title;
  String retryLabel;

  /// Whole-snapshot error text (load timeout: error_play_timeout).
  /// Empty means no error; Dart shows its error/retry state when
  /// non-empty (B8 errorScreen precedent).
  String errorText;

  /// Agenda （追更日历） labels, mirroring the native
  /// FollowingActivity calendar: the four tab labels
  /// (following_agenda_today / _tomorrow / _week / _all), the
  /// agenda-filtered empty text (following_agenda_empty), the
  /// unscheduled group header (following_agenda_header_unscheduled),
  /// the date strip's today glyph (following_agenda_today_short) and
  /// the per-day count format (following_agenda_day_count, %1$d is
  /// the count). Dates are formatted in Dart from
  /// B14FollowingItem.nextAirAtMs, mirroring FollowingAgenda.
  String agendaTodayLabel;
  String agendaTomorrowLabel;
  String agendaWeekLabel;
  String agendaAllLabel;
  String agendaEmptyLabel;
  String agendaUnscheduledLabel;
  String agendaTodayShortLabel;
  String agendaCountFormat;
}

/// FOLLOW-4 calendar snapshot. All display strings are host
/// formatted (native FollowingCalendarActivity / EntryAdapter rules);
/// Dart only renders, slices days by its week/month grid, and keeps
/// the selected day + anchor.
class B14CalendarScreen {
  B14CalendarScreen({
    required this.title,
    required this.todayIso,
    required this.totalSeasons,
    required this.completedSeasons,
    required this.failedSeasons,
    required this.loading,
    required this.statusLabel,
    required this.emptyLabel,
    required this.emptyWeekLabel,
    required this.emptyMonthLabel,
    required this.emptyDayLabel,
    required this.modeWeekLabel,
    required this.modeMonthLabel,
    required this.prevLabel,
    required this.nextLabel,
    required this.todayLabel,
    required this.refreshLabel,
    required this.hintLabel,
    required this.attributionLabel,
    required this.undatedHeader,
    required this.localHeader,
    required this.retryLabel,
    required this.errorText,
    required this.days,
    required this.undated,
    required this.local,
    required this.source,
    required this.sourceFollowingLabel,
    required this.sourceTmdbLabel,
    required this.sourceBangumiLabel,
    required this.sourceTraktLabel,
    required this.sourceAllLabel,
    required this.traktClientIdConfigured,
    required this.traktClientIdTitle,
    required this.traktClientIdHint,
    required this.traktSecretConfigured,
    required this.traktAuthorized,
    required this.traktStatusLabel,
    required this.traktSecretHint,
    required this.traktAuthLabel,
    required this.traktDisconnectLabel,
    required this.emptyRangeNearestFormat,
    required this.detailOriginalFormat,
    required this.detailYearFormat,
    required this.detailAirDateFormat,
    required this.detailOpenLabel,
    required this.detailSearchLabel,
    required this.detailNoOverviewLabel,
    required this.cancelLabel,
    required this.okLabel,
  });

  /// Page title (following_calendar_entry, same label as the
  /// following page's calendar button).
  String title;

  /// LocalDate.now() at snapshot time, ISO yyyy-MM-dd.
  String todayIso;

  int totalSeasons;
  int completedSeasons;
  int failedSeasons;

  /// True while seasons are still loading (only set on the error
  /// fallback screen; a settled snapshot always has false).
  bool loading;

  /// following_calendar_status_* formatted by the host; empty when
  /// settled with no failures and no rate limit.
  String statusLabel;

  /// following_calendar_empty / _empty_week / _empty_month /
  /// _empty_day (host strings, Dart picks by state).
  String emptyLabel;
  String emptyWeekLabel;
  String emptyMonthLabel;
  String emptyDayLabel;

  /// Mode + navigation labels (following_calendar_mode_* / _prev /
  /// _next / _today / _refresh / _hint / _attribution).
  String modeWeekLabel;
  String modeMonthLabel;
  String prevLabel;
  String nextLabel;
  String todayLabel;
  String refreshLabel;
  String hintLabel;
  String attributionLabel;

  /// following_calendar_section_undated / _section_local headers for
  /// the current counts (empty list when the section is empty).
  String undatedHeader;
  String localHeader;

  /// following_calendar_retry and the whole-snapshot error text
  /// (error_play_timeout on the watchdog fallback). Empty means no
  /// error; Dart shows its error/retry state when non-empty.
  String retryLabel;
  String errorText;

  /// Dated days in ascending date order (projection.days). Dart
  /// slices these by its week/month grid range.
  List<B14CalendarDay> days;

  /// Undated entries (projection.undated), in native order.
  List<B14CalendarEntry> undated;

  /// Local records (projection.localRecords) as rows, in native order.
  List<B14CalendarEntry> local;

  /// Resolved CalendarSource name for this snapshot (FOLLOWING / TMDB /
  /// BANGUMI / TRAKT / ALL).
  String source;

  /// Pill labels (following_calendar_provider_*), host strings.
  String sourceFollowingLabel;
  String sourceTmdbLabel;
  String sourceBangumiLabel;
  String sourceTraktLabel;
  String sourceAllLabel;

  /// True when Setting trakt_client_id is non-empty.
  bool traktClientIdConfigured;

  /// following_calendar_trakt_client_id_title / _hint, for the
  /// Trakt Client ID prompt shown when TRAKT is picked unconfigured.
  String traktClientIdTitle;
  String traktClientIdHint;
  bool traktSecretConfigured;
  bool traktAuthorized;
  String traktStatusLabel;
  String traktSecretHint;
  String traktAuthLabel;
  String traktDisconnectLabel;

  /// following_calendar_empty_range_nearest ("%1$s · 最近排期：%2$s…").
  /// Dart fills it with the empty-week/month label and the nearest
  /// day's "M/d" label.
  String emptyRangeNearestFormat;

  /// following_calendar_detail_original / _year / _air_date formats
  /// ("%1$s") and the long-press dialog action labels
  /// (following_calendar_detail_open / _search /
  /// _detail_no_overview).
  String detailOriginalFormat;
  String detailYearFormat;
  String detailAirDateFormat;
  String detailOpenLabel;
  String detailSearchLabel;
  String detailNoOverviewLabel;

  /// android.R.string.cancel / android.R.string.ok, for dialogs.
  String cancelLabel;
  String okLabel;
}

/// One dated calendar day: the host-formatted section header plus
/// that day's entries in native order.
class B14CalendarDay {
  B14CalendarDay({
    required this.dateIso,
    required this.header,
    required this.entries,
  });

  /// ISO yyyy-MM-dd.
  String dateIso;

  /// following_calendar_section_day for this day.
  String header;
  List<B14CalendarEntry> entries;
}

/// One calendar row: an episode entry, or a local record (isLocal).
/// Episode + status lines are host-formatted with the native
/// EntryAdapter rules; the PicSpec image field group mirrors
/// B14FollowingItem so Dart renders posters with PicImage.
class B14CalendarEntry {
  B14CalendarEntry({
    required this.identityKey,
    required this.title,
    required this.episodeLine,
    required this.statusLine,
    required this.picUrl,
    required this.picReferer,
    required this.picCookie,
    required this.picUserAgent,
    required this.picExtraHeadersJson,
    required this.fallbackPicUrl,
    required this.placeholderText,
    required this.placeholderColor,
    required this.isLocal,
    required this.isDiscovery,
    required this.originalTitle,
    required this.overview,
    required this.year,
    required this.searchKeyword,
  });

  String identityKey;
  String title;

  /// Episode: "S<n> · E<m>[ · name]" (following_calendar_episode);
  /// local record: following_calendar_local_summary.
  String episodeLine;

  /// Temporal + watched + source + error line (episode), or the
  /// LocalReason label + error (local record).
  String statusLine;

  String picUrl;
  String picReferer;
  String picCookie;
  String picUserAgent;
  String picExtraHeadersJson;
  String fallbackPicUrl;
  String placeholderText;
  int placeholderColor;

  /// True for a LocalRecord row (no TMDB schedule); tapping it still
  /// opens the entry via openCalendarEntry (same as native: the
  /// adapter hands the identity back and the host resolves it).
  bool isLocal;

  /// True for a public-discovery row (Bangumi / Trakt / TMDB public).
  /// Tapping it searches by searchKeyword instead of openCalendarEntry;
  /// long-press shows the details dialog.
  bool isDiscovery;

  /// Long-press details (following_calendar_detail_*): original title,
  /// synopsis, year. Empty when the source did not return them.
  String originalTitle;
  String overview;
  String year;

  /// Keyword for searchCalendarEntry (discovery rows). For local rows
  /// it is the title.
  String searchKeyword;
}

/// One following row. Every line is host-computed with the native
/// adapter rules (FollowingAdapter.onBindViewHolder); the PicSpec image
/// field group (picUrl / referer / cookie / user-agent /
/// extraHeadersJson / fallbackPicUrl / placeholder) is re-declared per
/// contract (plan §4.2: shared shapes are not shared types).
class B14FollowingItem {
  B14FollowingItem({
    required this.identityKey,
    required this.title,
    required this.picUrl,
    required this.picReferer,
    required this.picCookie,
    required this.picUserAgent,
    required this.picExtraHeadersJson,
    required this.fallbackPicUrl,
    required this.placeholderText,
    required this.placeholderColor,
    required this.officialLine,
    required this.metadataLine,
    required this.metadataVisible,
    required this.sourceLine,
    required this.progressLine,
    required this.badgeVisible,
    required this.badgeText,
    required this.errorVisible,
    required this.errorText,
    required this.notifyLabel,
    required this.notifyEnabled,
    required this.nextSeasonVisible,
    required this.nextSeasonLabel,
    required this.readVisible,
    required this.nextAirAtMs,
    required this.airLine,
  });

  String identityKey;
  String title;

  /// Host-resolved display image (ImgUtil.getUrl delegation, D3).
  String picUrl;
  String picReferer;
  String picCookie;
  String picUserAgent;
  String picExtraHeadersJson;
  String fallbackPicUrl;
  String placeholderText;
  int placeholderColor;

  /// following_official (released episode) or
  /// following_official_unknown.
  String officialLine;

  /// "季总集数 · 剧总集数 · 周X" joined with " · " (native
  /// bindMetadata rule); empty when no part applies.
  String metadataLine;
  bool metadataVisible;

  /// following_source (playable episode), following_source_failed or
  /// following_source_unknown.
  String sourceLine;

  /// Watched line + unwatched line joined with "\n" (native progress
  /// rule: watched count or "未知", then unwatched count or "无未看").
  String progressLine;

  /// Badge "新 N 集" (following_new_count), visible only when hasUpdate
  /// && unwatchedCount > 0.
  bool badgeVisible;
  String badgeText;

  /// lastError, visible only when non-blank.
  bool errorVisible;
  String errorText;

  /// following_notify_on / following_notify_off for the current state.
  String notifyLabel;
  bool notifyEnabled;

  /// Next-season button, visible only when latestReleasedSeason >
  /// trackedSeason; label is following_next_season with
  /// latestReleasedSeason + 1 (native rule).
  bool nextSeasonVisible;
  String nextSeasonLabel;

  /// Read button, visible only when hasUpdate (native rule).
  bool readVisible;

  /// Next episode's air moment (Following.nextAirAt, ms since the
  /// epoch; 0 = unscheduled). Dart derives the agenda bucket, the
  /// date-strip counts and the timeline grouping from it, mirroring
  /// FollowingAgenda — only the local date part matters (the moment
  /// is the TMDB air date at 20:00 local).
  int nextAirAtMs;

  /// Air timeline line (FollowingAgenda.airLineText), e.g.
  /// "今天 20:00 · 第 2 季第 5 集"; empty hides the line (ended and
  /// unscheduled shows have none).
  String airLine;
}

/// Result of a following action. message is host text for a Dart
/// SnackBar; empty means silent (the host already toasted, or nothing
/// needs saying). newIdentityKey is only set by followNextSeason.
class B14ActionResult {
  B14ActionResult({
    required this.ok,
    required this.message,
    required this.newIdentityKey,
  });

  bool ok;
  String message;
  String newIdentityKey;
}

/// Server-import preview. lines are the first 20 candidates, each
/// "title · S<n+1>[ · E<m>]" (native showServerPreview rule);
/// moreCount is how many candidates lie beyond those 20.
class B14ImportPreview {
  B14ImportPreview({
    required this.ok,
    required this.message,
    required this.title,
    required this.lines,
    required this.moreCount,
    required this.totalCount,
    required this.importLabel,
  });

  bool ok;

  /// Error text when !ok (following_server_invalid, the fetch
  /// IOException message, or following_server_empty when the list is
  /// empty); empty when ok.
  String message;

  /// following_server_preview_title.
  String title;
  List<String> lines;
  int moreCount;
  int totalCount;

  /// following_server_import_action (the preview dialog's import
  /// button).
  String importLabel;
}
