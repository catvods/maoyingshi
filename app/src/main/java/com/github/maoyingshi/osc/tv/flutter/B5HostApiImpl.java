package com.github.maoyingshi.osc.tv.flutter;


import android.text.TextUtils;

import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentActivity;

import com.github.catvod.utils.Prefers;
import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.bean.AiConfig;
import com.github.maoyingshi.osc.tv.bean.History;
import com.github.maoyingshi.osc.tv.event.ConfigEvent;
import com.github.maoyingshi.osc.tv.event.RefreshEvent;
import com.github.maoyingshi.osc.tv.following.Following;
import com.github.maoyingshi.osc.tv.following.FollowingStore;
import com.github.maoyingshi.osc.tv.setting.AppBranding;
import com.github.maoyingshi.osc.tv.setting.AutoBackupPolicy;
import com.github.maoyingshi.osc.tv.following.FollowingReminderScheduler;
import com.github.maoyingshi.osc.tv.following.FollowingScheduler;
import com.github.maoyingshi.osc.tv.following.FollowingSettings;
import com.github.maoyingshi.osc.tv.setting.GroupRuleConfig;
import com.github.maoyingshi.osc.tv.setting.PlayerSetting;
import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.maoyingshi.osc.tv.theme.WebHtvAlertDialogBuilder;
import com.github.maoyingshi.osc.tv.ui.activity.AppBrandingActivity;
import com.github.maoyingshi.osc.tv.ui.activity.ViewingReportActivity;
import com.github.maoyingshi.osc.tv.ui.dialog.AggregateSearchDialog;
import com.github.maoyingshi.osc.tv.ui.dialog.GroupRuleDialog;
import com.github.maoyingshi.osc.tv.ui.dialog.SliderNumberDialog;
import com.github.maoyingshi.osc.tv.ui.dialog.SpeedSettingDialog;
import com.github.maoyingshi.osc.tv.utils.Notify;
import com.github.maoyingshi.osc.tv.utils.PermissionUtil;
import com.github.maoyingshi.osc.tv.utils.Task;
import com.github.maoyingshi.osc.tv.utils.Util;
import com.github.maoyingshi.osc.tv.viewing.ViewingReport;
import com.github.maoyingshi.osc.tv.viewing.ViewingReportGenerator;
import com.github.maoyingshi.osc.tv.viewing.ViewingReportRange;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * B8 B5: host side of the personal settings page and the settings
 * search screen (docs/b8-b5-personal.md). Mirrors B4HostApiImpl: a
 * keyed row snapshot for the personal page, one-shot @async dialog
 * methods, and fire-and-forget navigation. The search index comes from
 * the mobile-only SettingSearchIndex via reflection (see §2.9 of the
 * task doc); every other class referenced here is in the main source
 * set, so no reflection is needed for the personal page itself.
 *
 * <p>Note the two kinds of dialog completion, same as B3/B4 (see
 * docs/b8-b3-settings-a.md §2.5): change-only dialogs complete only
 * when a value was picked, and Dart never awaits any dialog call (it
 * attaches a {@code .then} refetch), so a dialog closed without a
 * change simply completes nothing.</p>
 */
public class B5HostApiImpl implements B5Messages.B5HostApi {
    private final FragmentActivity activity;

    public B5HostApiImpl(FragmentActivity activity) {
        this.activity = activity;
    }

    // ------------------------------------------------------------------
    // B5 feature flag
    // ------------------------------------------------------------------

    // ------------------------------------------------------------------
    // Personal settings snapshot
    // ------------------------------------------------------------------

    @Override
    public B5Messages.B5PersonalSettings getPersonalSettings() {
        List<B5Messages.B5PersonalRow> rows = new ArrayList<>();
        // Layout order (fragment_setting_personal.xml) IS the display
        // order for this page, unlike the enhance page.
        rows.add(row("aggregateSearch", R.string.setting_aggregate_search,
                () -> AggregateSearchDialog.summary(activity)));
        rows.add(row("searchThread", R.string.setting_search_thread, () -> {
            int value = Setting.getSearchThread();
            return value > 0 ? String.valueOf(value) : activity.getString(R.string.setting_off);
        }));
        rows.add(row("following", R.string.setting_following, () -> getSwitch(FollowingSettings.isEnabled())));
        rows.add(row("followingReminder", R.string.setting_following_reminder, () -> {
            int lead = FollowingSettings.getReminderLeadMinutes();
            return lead == FollowingSettings.REMINDER_OFF
                    ? activity.getString(R.string.setting_following_reminder_off)
                    : activity.getString(R.string.setting_following_reminder_value, lead);
        }));
        rows.add(row("autoBackup", R.string.setting_auto_backup, () ->
                getSwitch(AutoBackupPolicy.isEffective(Setting.isAutoBackup(), Setting.hasFileAccess()))));
        rows.add(row("playbackOverlay", R.string.setting_playback_overlay, () ->
                getSwitch(Setting.isPlaybackOverlayEnabled())));
        rows.add(row("playBackToDetail", R.string.setting_play_back_to_detail, () ->
                getSwitch(Setting.isPlayBackToDetail())));
        rows.add(row("episodeHistory", R.string.setting_episode_history, () ->
                getSwitch(Setting.isEpisodeHistory())));
        rows.add(row("globalHistory", R.string.setting_global_history, () ->
                arrayText(R.array.select_global_history_mode, Setting.getGlobalHistoryMode())));
        rows.add(row("interfaceFailover", R.string.setting_interface_failover, () ->
                arrayText(R.array.select_interface_failover_mode, Setting.getInterfaceFailoverMode())));
        rows.add(row("playSpeed", R.string.setting_play_speed, () ->
                String.format(Locale.US, "%.2f", PlayerSetting.getDefaultSpeed())));
        rows.add(row("groupRule", R.string.setting_group_rule, () -> activity.getString(
                R.string.setting_group_rule_summary, GroupRuleConfig.enabledCount(), GroupRuleConfig.totalCount())));
        rows.add(row("searchUi", R.string.setting_search_ui, () ->
                arrayText(R.array.select_search_ui, Setting.getSearchUi())));
        rows.add(row("searchColumn", R.string.setting_search_column, () ->
                arrayText(R.array.select_search_column, Setting.getSearchColumn())));
        rows.add(row("siteColumn", R.string.setting_site_column, () ->
                arrayText(R.array.select_site_column, Setting.getSiteColumn() - 1)));
        rows.add(row("searchResultSort", R.string.setting_search_result_sort, () ->
                arrayText(R.array.select_search_result_sort, Setting.getSearchResultSort())));
        rows.add(row("resetApp", R.string.setting_reset_app, () -> ""));
        rows.add(row("appBranding", R.string.setting_app_branding, () -> AppBranding.getSummary(activity)));
        rows.add(row("touchOptimization", R.string.setting_touch_optimization, () ->
                getSwitch(Setting.isTouchOptimized())));
        rows.add(row("glassGlobal", R.string.setting_glass_global, () ->
                getSwitch(Setting.isGlassGlobal())));
        rows.add(row("glassGlobalBlur", R.string.setting_glass_global_blur, () ->
                String.valueOf(Setting.getGlassGlobalBlur())));
        rows.add(row("glassGlobalTranslucency", R.string.setting_glass_global_translucency, () ->
                Setting.getGlassGlobalTranslucency() + "%"));
        rows.add(row("dramaCollected", R.string.setting_short_drama_collected, () ->
                getSwitch(Setting.isShortDramaCollected())));
        rows.add(row("liquidGlass", R.string.setting_liquid_glass, () ->
                getSwitch(Setting.isLiquidGlass())));
        rows.add(row("glassBlur", R.string.setting_glass_blur, () ->
                String.valueOf(Setting.getGlassBlur())));
        rows.add(row("glassDistortion", R.string.setting_glass_distortion, () ->
                String.valueOf(Setting.getGlassDistortion())));
        rows.add(row("glassTranslucency", R.string.setting_glass_translucency, () ->
                Setting.getGlassTranslucency() + "%"));
        rows.add(row("glassDispersion", R.string.setting_glass_dispersion, () ->
                getSwitch(Setting.isGlassDispersion())));
        rows.add(row("glassReset", R.string.setting_glass_reset, () -> ""));
        return new B5Messages.B5PersonalSettings.Builder()
                .setScreenTitle(activity.getString(R.string.setting_personal))
                .setRows(rows)
                .build();
    }

    // ------------------------------------------------------------------
    // History-watch stats (upstream ProfileStats.load() history/today
    // slice: ProfileFragment HISTORY card + OVERVIEW today page).
    // Same source and caliber as the history page (C2):
    // History.getForDisplay() — global-history switch + cross-season
    // aggregation — aggregated once here, synchronously like the B12
    // continue-watching snapshot; Dart only lays the numbers out.
    // ------------------------------------------------------------------

    @Override
    public B5Messages.B5ProfileHistoryStats getProfileHistoryStats() {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        long todayStart = today.atStartOfDay(zone).toInstant().toEpochMilli();
        LocalDate start70 = today.minusDays(69);
        double[] dailyHours = new double[70];
        double[] todayHourly = new double[24];
        double todayHours = 0;
        int todayMovies = 0;
        int todaySeries = 0;
        for (History item : History.getForDisplay()) {
            long at = item.getCreateTime();
            double hours = watchedHours(item);
            String type = item.getTypeName();
            boolean isMovie = type != null && type.contains("电影");
            boolean isSeries = type != null && (type.contains("电视") || type.contains("剧"));
            LocalDate date = Instant.ofEpochMilli(at).atZone(zone).toLocalDate();
            int dayIndex = (int) ChronoUnit.DAYS.between(start70, date);
            if (dayIndex >= 0 && dayIndex < dailyHours.length) dailyHours[dayIndex] += hours;
            if (at >= todayStart) {
                todayHours += hours;
                if (isMovie) todayMovies++;
                else if (isSeries) todaySeries++;
                todayHourly[Instant.ofEpochMilli(at).atZone(zone).getHour()] += hours;
            }
        }
        List<Double> daily = new ArrayList<>(dailyHours.length);
        for (double h : dailyHours) daily.add(h);
        List<Double> hourly = new ArrayList<>(todayHourly.length);
        for (double h : todayHourly) hourly.add(h);
        return new B5Messages.B5ProfileHistoryStats.Builder()
                .setHistoryTitle(activity.getString(R.string.profile_card_history))
                .setOpenHistoryLabel(activity.getString(R.string.profile_open_history))
                .setTodayTitle(activity.getString(R.string.profile_today))
                .setHoursUnit(activity.getString(R.string.profile_hours_unit))
                .setMoviesUnit(activity.getString(R.string.profile_movies_unit))
                .setSeriesUnit(activity.getString(R.string.profile_series_unit))
                .setDailyHours(daily)
                .setTodayHours(todayHours)
                .setTodayMovies((long) todayMovies)
                .setTodaySeries((long) todaySeries)
                .setTodayHourly(hourly)
                .build();
    }

    /** Watched hours, upstream ProfileStats.watchedHours: progress when there is one, full length when finished, 0 without progress. */
    private static double watchedHours(History item) {
        if (item.getDuration() <= 0 || item.getPosition() <= 0) return 0;
        return Math.min(item.getPosition(), item.getDuration()) / 3600000.0;
    }

    // ------------------------------------------------------------------
    // AI viewing-report button (upstream 9435fc86 #22, fork B5 port).
    // Upstream lives in ProfileFragment with ProfileStats; the fork
    // has no ProfileFragment/ProfileStats, so the button lives on the
    // B5 personal page and the summary is built from the in-place
    // ViewingReportGenerator instead.
    // ------------------------------------------------------------------

    @Override
    public B5Messages.B5AiReportState getAiReportState() {
        return new B5Messages.B5AiReportState.Builder()
                .setVisible(Setting.isAiViewingReport())
                .setButtonTitle(activity.getString(R.string.ai_report_generate))
                .build();
    }

    @Override
    public void openAiReport() {
        if (!Setting.isAiViewingReport()) return;
        if (!AiConfig.objectFrom(Setting.getAiConfig()).isReady()) {
            Notify.show(R.string.ai_report_not_ready);
            return;
        }
        new WebHtvAlertDialogBuilder(activity)
                .setTitle(R.string.ai_report_confirm_title)
                .setMessage(activity.getString(R.string.ai_report_confirm_message, buildAiReportSummary()))
                .setNegativeButton(R.string.dialog_negative, null)
                .setPositiveButton(R.string.dialog_positive, (dialog, which) ->
                        ViewingReportActivity.start(activity, ViewingReportRange.ALL))
                .show();
    }

    /** 确认框里的数据摘要：只含合计与分布，不含任何单条观看记录的时间与集数。 */
    private static String buildAiReportSummary() {
        ViewingReport report = new ViewingReportGenerator().generate(ViewingReportRange.ALL);
        StringBuilder summary = new StringBuilder();
        summary.append(String.format(Locale.getDefault(), "累计 %.1f 小时 · 影片 %d 部 · 历史记录 %d 条",
                report.getTotalWatchMinutes() / 60.0, report.getTotalVodCount(), report.getRecordCount()));
        if (report.getTopGenres() != null && !report.getTopGenres().isEmpty()) {
            List<String> top = new ArrayList<>();
            for (int i = 0; i < Math.min(3, report.getTopGenres().size()); i++) {
                ViewingReport.CountStat stat = report.getTopGenres().get(i);
                if (stat != null && !TextUtils.isEmpty(stat.getName())) top.add(stat.getName());
            }
            if (!top.isEmpty()) summary.append("\n题材前三：").append(TextUtils.join("、", top));
        }
        return summary.toString();
    }

    // ------------------------------------------------------------------
    // "我的" cards: profile stats + layout (upstream ProfileStats.load()
    // + ProfileLayout, ProfileFragment at upstream HEAD 5e3a1ab8e6).
    // Same source and caliber as the history page (C2) and the
    // tracking page (B14): History.getForDisplay() — global-history
    // switch + cross-season aggregation — aggregated once here; Dart
    // only lays the numbers out. Slices owned elsewhere are NOT
    // computed here: dailyHours / todayHourly / today totals live in
    // getProfileHistoryStats, tracking rows live in B14's
    // getFollowing(0); watching items / keep count are read by Dart
    // from the existing C2/B2 snapshots instead.
    //
    // getProfileStats is ASYNC, unlike the sync
    // getProfileHistoryStats: this pass also reads FollowingStore
    // (Room FollowingDatabase, built WITHOUT allowMainThreadQueries),
    // so running it on the platform thread throws
    // IllegalStateException ("Cannot access database on the main
    // thread") — that is what blanked B23 with "加载失败" in run 91
    // (B14 reads the same store on Task.execute, and the sync
    // history-stats call stays fine because AppDatabase IS built
    // WITH allowMainThreadQueries). The aggregation runs on
    // Task.execute and completes on the main thread (B14 getFollowing
    // precedent); a failure completes result.error so Dart's await
    // throws instead of hanging.
    // ------------------------------------------------------------------

    @Override
    public void getProfileStats(B5Messages.Result<B5Messages.B5ProfileStats> result) {
        Task.execute(() -> {
            try {
                B5Messages.B5ProfileStats stats = buildProfileStats();
                App.post(() -> result.success(stats));
            } catch (Throwable t) {
                App.post(() -> result.error(t));
            }
        });
    }

    /** Pure aggregation for {@link #getProfileStats}; runs off the main thread. */
    private B5Messages.B5ProfileStats buildProfileStats() {
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now(zone);
        long now = System.currentTimeMillis();
        long monthStart = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long monthEnd = today.plusMonths(1).withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long lastMonthStart = today.withDayOfMonth(1).minusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long sunWeekStart = today.minusDays(today.getDayOfWeek().getValue() % 7).atStartOfDay(zone).toInstant().toEpochMilli();
        int daysInMonth = today.lengthOfMonth();

        // Calendar strip: this month's airings, air-date ascending
        // (upstream ProfileStats upcomingThisMonth).
        List<B5Messages.B5ProfileAiring> airings = new ArrayList<>();
        for (Following item : FollowingStore.list()) {
            if (item.nextAirAt > now && item.nextAirAt >= monthStart && item.nextAirAt < monthEnd) {
                airings.add(new B5Messages.B5ProfileAiring.Builder()
                        .setVodName(item.vodName == null ? "" : item.vodName)
                        .setNextAirAtMs(item.nextAirAt)
                        .build());
            }
        }
        airings.sort((a, b) -> Long.compare(a.getNextAirAtMs(), b.getNextAirAtMs()));

        // Favorites count is NOT computed here: Dart reads it from
        // the B2 keep snapshot (see b5_personal_page.dart).
        int movieCount = 0;
        int seriesCount = 0;
        double weekHoursSun = 0;
        int weekMoviesSun = 0;
        int weekSeriesSun = 0;
        double[] weekDailySun = new double[7];
        double last7Hours = 0;
        double prev7Hours = 0;
        double[] last7Daily = new double[7];
        double monthHours = 0;
        int monthMovies = 0;
        int monthSeries = 0;
        double[] monthDailySeries = new double[daysInMonth];
        double[] monthDailyMovies = new double[daysInMonth];
        double lastMonthHours = 0;
        Map<String, double[]> genreLast7 = new HashMap<>();
        Map<String, Double> genrePrev7 = new HashMap<>();
        Map<String, Double> genreAllHours = new HashMap<>();
        List<History> history = History.getForDisplay();
        for (History item : history) {
            long at = item.getCreateTime();
            double hours = watchedHours(item);
            String type = item.getTypeName();
            boolean isMovie = type != null && type.contains("电影");
            boolean isSeries = type != null && (type.contains("电视") || type.contains("剧"));
            LocalDate date = Instant.ofEpochMilli(at).atZone(zone).toLocalDate();
            if (isMovie) movieCount++;
            else if (isSeries) seriesCount++;
            if (at >= sunWeekStart) {
                weekHoursSun += hours;
                if (isMovie) weekMoviesSun++;
                else if (isSeries) weekSeriesSun++;
                weekDailySun[date.getDayOfWeek().getValue() % 7] += hours;
            }
            long daysAgo = ChronoUnit.DAYS.between(date, today);
            String genre = android.text.TextUtils.isEmpty(type) ? "其他" : type;
            if (daysAgo >= 0 && daysAgo < 7) {
                last7Hours += hours;
                last7Daily[6 - (int) daysAgo] += hours;
                double[] g = genreLast7.get(genre);
                if (g == null) {
                    g = new double[7];
                    genreLast7.put(genre, g);
                }
                g[6 - (int) daysAgo] += hours;
            } else if (daysAgo >= 7 && daysAgo < 14) {
                prev7Hours += hours;
                genrePrev7.put(genre, genrePrev7.getOrDefault(genre, 0.0) + hours);
            }
            genreAllHours.put(genre, genreAllHours.getOrDefault(genre, 0.0) + hours);
            if (at >= monthStart && at < monthEnd) {
                monthHours += hours;
                if (isMovie) monthMovies++;
                else if (isSeries) monthSeries++;
                int day = date.getDayOfMonth() - 1;
                if (isMovie) monthDailyMovies[day] += hours;
                else if (isSeries) monthDailySeries[day] += hours;
            } else if (at >= lastMonthStart && at < monthStart) {
                lastMonthHours += hours;
            }
        }
        // Month TOP3: this month's top 3 by watched hours (upstream
        // ProfileStats.topWatchedList, ties by play count then latest).
        List<B5Messages.B5ProfileNameCount> monthTop3 = new ArrayList<>();
        {
            Map<String, Integer> counts = new LinkedHashMap<>();
            Map<String, Long> latest = new HashMap<>();
            Map<String, Double> hours = new HashMap<>();
            Map<String, Boolean> movies = new HashMap<>();
            for (History item : history) {
                if (item.getCreateTime() < monthStart) continue;
                String name = item.getVodName();
                if (android.text.TextUtils.isEmpty(name)) continue;
                counts.put(name, counts.getOrDefault(name, 0) + 1);
                if (!movies.containsKey(name)) {
                    movies.put(name, item.getTypeName() != null && item.getTypeName().contains("电影"));
                }
                long at = item.getCreateTime();
                if (at > latest.getOrDefault(name, 0L)) latest.put(name, at);
                hours.put(name, hours.getOrDefault(name, 0.0) + watchedHours(item));
            }
            List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
            sorted.sort((a, b) -> {
                int byHours = Double.compare(hours.getOrDefault(b.getKey(), 0.0), hours.getOrDefault(a.getKey(), 0.0));
                if (byHours != 0) return byHours;
                int byCount = Integer.compare(b.getValue(), a.getValue());
                if (byCount != 0) return byCount;
                return Long.compare(latest.getOrDefault(b.getKey(), 0L), latest.getOrDefault(a.getKey(), 0L));
            });
            for (int i = 0; i < Math.min(3, sorted.size()); i++) {
                Map.Entry<String, Integer> entry = sorted.get(i);
                monthTop3.add(new B5Messages.B5ProfileNameCount.Builder()
                        .setName(entry.getKey())
                        .setHours(hours.getOrDefault(entry.getKey(), 0.0))
                        .setMovie(movies.getOrDefault(entry.getKey(), false))
                        .setCount((long) entry.getValue())
                        .build());
            }
        }
        // Genre trends: top 2 genres by last-7-days hours.
        List<B5Messages.B5ProfileGenreTrend> genreTrends = new ArrayList<>();
        {
            List<Map.Entry<String, double[]>> sorted = new ArrayList<>(genreLast7.entrySet());
            sorted.sort((a, b) -> Double.compare(sum(b.getValue()), sum(a.getValue())));
            for (Map.Entry<String, double[]> entry : sorted) {
                if (genreTrends.size() >= 2) break;
                double last7 = sum(entry.getValue());
                if (last7 <= 0) break;
                List<Double> daily = new ArrayList<>(7);
                for (double h : entry.getValue()) daily.add(h);
                genreTrends.add(new B5Messages.B5ProfileGenreTrend.Builder()
                        .setName(entry.getKey())
                        .setLast7Hours(last7)
                        .setPrev7Hours(genrePrev7.getOrDefault(entry.getKey(), 0.0))
                        .setLast7Daily(daily)
                        .build());
            }
        }
        // Genre distribution: top 3 genres by all-time hours.
        List<B5Messages.B5ProfileGenreHours> genreHours = new ArrayList<>();
        double genreHoursTotal = 0;
        for (Map.Entry<String, Double> entry : genreAllHours.entrySet()) genreHoursTotal += entry.getValue();
        {
            List<Map.Entry<String, Double>> sorted = new ArrayList<>(genreAllHours.entrySet());
            sorted.sort((a, b) -> Double.compare(b.getValue(), a.getValue()));
            for (int i = 0; i < Math.min(3, sorted.size()); i++) {
                if (sorted.get(i).getValue() <= 0) break;
                genreHours.add(new B5Messages.B5ProfileGenreHours.Builder()
                        .setName(sorted.get(i).getKey())
                        .setHours(sorted.get(i).getValue())
                        .build());
            }
        }
        List<String> weekdayLabels = new ArrayList<>(7);
        DayOfWeek[] days = {
                DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY,
                DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
                DayOfWeek.SATURDAY};
        for (DayOfWeek day : days) {
            weekdayLabels.add(day.getDisplayName(TextStyle.SHORT, Locale.getDefault()));
        }
        List<Double> weekDaily = new ArrayList<>(7);
        for (double h : weekDailySun) weekDaily.add(h);
        List<Double> last7 = new ArrayList<>(7);
        for (double h : last7Daily) last7.add(h);
        List<Double> monthDailySeriesList = new ArrayList<>(daysInMonth);
        for (double h : monthDailySeries) monthDailySeriesList.add(h);
        List<Double> monthDailyMoviesList = new ArrayList<>(daysInMonth);
        for (double h : monthDailyMovies) monthDailyMoviesList.add(h);
        String monthLabel;
        if (Locale.getDefault().getLanguage().equals("zh")) {
            monthLabel = today.getMonthValue() + "月";
        } else {
            monthLabel = today.getMonth().getDisplayName(TextStyle.SHORT, Locale.getDefault());
        }
        return new B5Messages.B5ProfileStats.Builder()
                .setPageTitle(activity.getString(R.string.profile_title))
                .setManageLabel(activity.getString(R.string.profile_manage_cards))
                .setManageModulesLabel(activity.getString(R.string.profile_manage_modules))
                .setDoneLabel(activity.getString(R.string.profile_done))
                .setAllHiddenText(activity.getString(R.string.profile_all_hidden))
                .setCardCalendarTitle(activity.getString(R.string.profile_card_calendar))
                .setCardHistoryTitle(activity.getString(R.string.profile_card_history))
                .setCardTrackingTitle(activity.getString(R.string.profile_card_tracking))
                .setCardOverviewTitle(activity.getString(R.string.profile_card_overview))
                .setCardFavoritesTitle(activity.getString(R.string.profile_card_favorites))
                .setCardWatchingTitle(activity.getString(R.string.profile_card_watching))
                .setCardMonthTitle(activity.getString(R.string.profile_card_month))
                .setCardTrend1Title(activity.getString(R.string.profile_card_trend1))
                .setCardTrend2Title(activity.getString(R.string.profile_card_trend2))
                .setCardGenresTitle(activity.getString(R.string.profile_card_genres))
                .setCalendarNoUpdates(activity.getString(R.string.profile_no_updates))
                .setDayAiringsFormat(activity.getString(R.string.profile_day_airings))
                .setWeekTitle(activity.getString(R.string.profile_week_watch))
                .setLast7Title(activity.getString(R.string.profile_last_7_days))
                .setMonthLabel(monthLabel)
                .setMonthTop3Title(activity.getString(R.string.profile_month_top3))
                .setMonthNoRecordText(activity.getString(R.string.profile_month_no_record))
                .setMonthLegendSeries(activity.getString(R.string.profile_legend_series))
                .setMonthLegendMovies(activity.getString(R.string.profile_legend_movies))
                .setGenresNoDataText(activity.getString(R.string.profile_genres_no_data))
                .setGenresSummaryFormat(activity.getString(R.string.profile_genres_summary))
                .setWatchingPosterTitleFormat(activity.getString(R.string.profile_watching_poster_title))
                .setTilePosterLabel(activity.getString(R.string.profile_tile_poster))
                .setTileSquareLabel(activity.getString(R.string.profile_tile_square))
                .setHoursUnit(activity.getString(R.string.profile_hours_unit))
                .setMoviesUnit(activity.getString(R.string.profile_movies_unit))
                .setSeriesUnit(activity.getString(R.string.profile_series_unit))
                .setWeekdayShortLabels(weekdayLabels)
                .setCalendarAirings(airings)
                .setWeekHours(weekHoursSun)
                .setWeekMovies((long) weekMoviesSun)
                .setWeekSeries((long) weekSeriesSun)
                .setWeekDaily(weekDaily)
                .setLast7Hours(last7Hours)
                .setPrev7Hours(prev7Hours)
                .setLast7Daily(last7)
                .setMonthHours(monthHours)
                .setMonthMovies((long) monthMovies)
                .setMonthSeries((long) monthSeries)
                .setMonthDailySeries(monthDailySeriesList)
                .setMonthDailyMovies(monthDailyMoviesList)
                .setLastMonthHours(lastMonthHours)
                .setMonthTop3(monthTop3)
                .setGenreTrends(genreTrends)
                .setGenreHours(genreHours)
                .setGenreHoursTotal(genreHoursTotal)
                .setMovieCount((long) movieCount)
                .setSeriesCount((long) seriesCount)
                .build();
    }

    @Override
    public B5Messages.B5ProfileLayout getProfileLayout() {
        List<String> order = new ArrayList<>();
        String savedOrder = Prefers.getString("profile_card_order", "");
        if (!android.text.TextUtils.isEmpty(savedOrder)) {
            for (String key : savedOrder.split(",")) {
                String normalized = key == null ? "" : key.trim().toLowerCase(Locale.US);
                if (!normalized.isEmpty() && isProfileCardKey(normalized) && !order.contains(normalized)) {
                    order.add(normalized);
                }
            }
        }
        // New cards (added upstream later) default to visible at the
        // end (upstream ProfileLayout.orderedCards()).
        for (String key : PROFILE_CARD_KEYS) {
            if (!order.contains(key)) order.add(key);
        }
        List<String> hidden = new ArrayList<>();
        String savedHidden = Prefers.getString("profile_card_hidden", "");
        if (!android.text.TextUtils.isEmpty(savedHidden)) {
            for (String key : savedHidden.split(",")) {
                String normalized = key == null ? "" : key.trim().toLowerCase(Locale.US);
                if (isProfileCardKey(normalized) && !hidden.contains(normalized)) hidden.add(normalized);
            }
        }
        String tileMode = Prefers.getString("profile_tile_mode_WATCHING", "square");
        if (!"poster".equals(tileMode)) tileMode = "square";
        return new B5Messages.B5ProfileLayout.Builder()
                .setOrder(order)
                .setHidden(hidden)
                .setWatchingTileMode(tileMode)
                .build();
    }

    @Override
    public void saveProfileLayout(B5Messages.B5ProfileLayout layout) {
        if (layout == null) return;
        Prefers.put("profile_card_order", joinKeys(layout.getOrder()));
        Prefers.put("profile_card_hidden", joinKeys(layout.getHidden()));
        String tileMode = layout.getWatchingTileMode();
        Prefers.put("profile_tile_mode_WATCHING", "poster".equals(tileMode) ? "poster" : "square");
    }

    /** Upstream ProfileCard order (ProfileCard.java), lower-cased Dart keys. */
    private static final String[] PROFILE_CARD_KEYS = {
            "calendar", "history", "tracking", "overview", "favorites",
            "month", "watching", "trend1", "trend2", "genres"};

    private static boolean isProfileCardKey(String key) {
        for (String known : PROFILE_CARD_KEYS) {
            if (known.equals(key)) return true;
        }
        return false;
    }

    private static String joinKeys(List<String> keys) {
        if (keys == null) return "";
        StringBuilder builder = new StringBuilder();
        for (String key : keys) {
            if (key == null) continue;
            if (builder.length() > 0) builder.append(',');
            builder.append(key);
        }
        return builder.toString();
    }

    private static double sum(double[] values) {
        double total = 0;
        for (double v : values) total += v;
        return total;
    }

    
    private B5Messages.B5PersonalRow row(String key, int titleRes, Supplier<String> text) {
        return safeRow(key, titleRes, text);
    }

    private B5Messages.B5PersonalRow safeRow(String key, int titleRes, Supplier<String> text) {
        try {
            String value = text.get();
            return new B5Messages.B5PersonalRow.Builder()
                    .setKey(key)
                    .setTitle(activity.getString(titleRes))
                    .setText(value == null ? "" : value)
                    .setHasError(false)
                    .build();
        } catch (Exception e) {
            return new B5Messages.B5PersonalRow.Builder()
                    .setKey(key)
                    .setTitle(activity.getString(titleRes))
                    .setText(activity.getString(R.string.error_config_get))
                    .setHasError(true)
                    .build();
        }
    }

    /** The personal page's switch text is setting_on/setting_off. */
    private String getSwitch(boolean enabled) {
        return activity.getString(enabled ? R.string.setting_on : R.string.setting_off);
    }

    /** Reads a mode array with a clamped index (B3 V10 same practice). */
    private String arrayText(int arrayRes, int index) {
        String[] values = activity.getResources().getStringArray(arrayRes);
        if (values.length == 0) return "";
        int i = Math.max(0, Math.min(index, values.length - 1));
        return values[i];
    }

    private int cycleNext(int arrayRes, int current) {
        int length = activity.getResources().getStringArray(arrayRes).length;
        if (length <= 0) return current;
        return (current + 1) % length;
    }

    // ------------------------------------------------------------------
    // Toggles (native side effects mirrored from SettingPersonalFragment)
    // ------------------------------------------------------------------

    @Override
    public void toggleFollowing() {
        boolean enabled = !FollowingSettings.isEnabled();
        FollowingSettings.setEnabled(enabled);
        if (enabled) {
            FollowingScheduler.ensurePeriodic(activity);
            FollowingScheduler.enqueueDueNow(activity);
        } else {
            FollowingScheduler.cancelAll(activity);
        }
        ConfigEvent.common();
        RefreshEvent.home();
    }

    @Override
    public void togglePlaybackOverlay() {
        Setting.putPlaybackOverlayEnabled(!Setting.isPlaybackOverlayEnabled());
        ConfigEvent.common();
    }

    @Override
    public void togglePlayBackToDetail() {
        Setting.putPlayBackToDetail(!Setting.isPlayBackToDetail());
        ConfigEvent.common();
    }

    @Override
    public void toggleEpisodeHistory() {
        Setting.putEpisodeHistory(!Setting.isEpisodeHistory());
        ConfigEvent.common();
    }

    @Override
    public void toggleTouchOptimization() {
        Setting.putTouchOptimized(!Setting.isTouchOptimized());
        ConfigEvent.common();
    }

    @Override
    public void toggleLiquidGlass() {
        Setting.putLiquidGlass(!Setting.isLiquidGlass());
        ConfigEvent.common();
        RefreshEvent.theme();
    }

    @Override
    public void toggleGlassGlobal() {
        Setting.putGlassGlobal(!Setting.isGlassGlobal());
        ConfigEvent.common();
        RefreshEvent.theme();
    }

    @Override
    public void toggleShortDramaCollected() {
        Setting.putShortDramaCollected(!Setting.isShortDramaCollected());
        ConfigEvent.common();
    }

    @Override
    public void toggleGlassDispersion() {
        Setting.putGlassDispersion(!Setting.isGlassDispersion());
        ConfigEvent.common();
    }

    // ------------------------------------------------------------------
    // Cycles
    // ------------------------------------------------------------------

    @Override
    public void cycleFollowingReminder() {
        int lead = FollowingSettings.getReminderLeadMinutes();
        int next = lead == FollowingSettings.REMINDER_OFF ? 15
                : lead == 15 ? 30
                : lead == 30 ? 60
                : FollowingSettings.REMINDER_OFF;
        FollowingSettings.setReminderLeadMinutes(next);
        // Re-plan every tracked show at the new lead (schedule()
        // cancels a show's work when the reminder is off).
        FollowingReminderScheduler.scheduleAll();
        ConfigEvent.common();
    }

    @Override
    public void openHomeTheme() {
        C1ScreenActivity.start(activity, C1ScreenActivity.ROUTE_HOME_THEME);
    }

    /// The home theme row's value text: the persisted selection's
    /// display name (the Dart catalog's names, mirrored here).
    private String homeThemeName() {
        String id = activity.getPreferences(android.content.Context.MODE_PRIVATE)
                .getString("home_theme_id", "");
        switch (id == null ? "" : id) {
            case "aurora_prism": return "极光棱镜";
            case "bubble": return "柔彩气泡";
            case "cloud_archive": return "云幕典藏";
            case "crimson_cinema": return "赤焰影院";
            case "editorial": return "银幕杂志";
            case "horizontal_gallery": return "横向影廊";
            case "immersive_palette": return "沉浸光影";
            case "ink_minimal": return "墨白极简";
            case "midnight_rank": return "午夜榜单";
            case "pixel_arcade": return "像素街机";
            case "snow_glass": return "雪境玻璃";
            case "sunlit_gallery": return "暖阳影廊";
            case "terminal": return "绿幕终端";
            case "vhs": return "复古录像厅";
            case "design-night": return "午夜影院";
            case "design-ticket": return "午夜票根";
            case "refractive-glass": return "折射玻璃";
            case "design-aurora": return "极光巨幕";
            case "design-polar": return "极地视窗";
            case "design-rose": return "桃雾浮光";
            case "rose-glass": return "桃雾浮光 · 浅粉";
            case "design-album": return "海盐相册";
            case "liquid-glass": return "液态玻璃";
            case "design-radar": return "深空雷达";
            case "design-paper": return "玫瑰书房";
            case "design-vinyl": return "落日唱片";
            case "design-matrix": return "赛博矩阵";
            case "design-noir": return "黑金典藏";
            default: return "默认主题";
        }
    }

    @Override
    public void cycleGlobalHistory() {
        Setting.putGlobalHistoryMode(cycleNext(R.array.select_global_history_mode, Setting.getGlobalHistoryMode()));
        ConfigEvent.common();
        RefreshEvent.history();
    }

    @Override
    public void cycleInterfaceFailover() {
        Setting.putInterfaceFailoverMode(cycleNext(R.array.select_interface_failover_mode, Setting.getInterfaceFailoverMode()));
        ConfigEvent.common();
    }

    @Override
    public void cycleSearchUi() {
        Setting.putSearchUi(cycleNext(R.array.select_search_ui, Setting.getSearchUi()));
        ConfigEvent.common();
    }

    @Override
    public void cycleSearchColumn() {
        Setting.putSearchColumn(cycleNext(R.array.select_search_column, Setting.getSearchColumn()));
        ConfigEvent.common();
    }

    @Override
    public void cycleSiteColumn() {
        Setting.putSiteColumn(Setting.getSiteColumn() == 1 ? 2 : 1);
        ConfigEvent.common();
    }

    @Override
    public void cycleSearchResultSort() {
        Setting.putSearchResultSort(cycleNext(R.array.select_search_result_sort, Setting.getSearchResultSort()));
        ConfigEvent.common();
    }

    @Override
    public void resetGlass() {
        Setting.putGlassBlur(5);
        Setting.putGlassDistortion(30);
        Setting.putGlassTranslucency(50);
        Setting.putGlassDispersion(true);
        Setting.putGlassGlobalBlur(5);
        Setting.putGlassGlobalTranslucency(50);
        ConfigEvent.common();
        RefreshEvent.theme();
    }

    // ------------------------------------------------------------------
    // @async dialogs (change-only completion; see the class doc)
    // ------------------------------------------------------------------

    private void completeOnce(B5Messages.VoidResult result, boolean[] completed) {
        if (!completed[0]) {
            completed[0] = true;
            result.success();
        }
    }

    @Override
    public void openSearchThread(B5Messages.VoidResult result) {
        boolean[] completed = new boolean[]{false};
        SliderNumberDialog.show(activity, R.string.setting_search_thread, Setting.getSearchThread(), 1, 100, value -> {
            Setting.putSearchThread(value);
            ConfigEvent.common();
            completeOnce(result, completed);
        });
    }

    @Override
    public void openAggregateSearch(B5Messages.VoidResult result) {
        boolean[] completed = new boolean[]{false};
        AggregateSearchDialog.show(activity, this::openSearchSiteDialog,
                () -> completeOnce(result, completed));
    }

    /** SiteDialog is flavor-only with different show() signatures; open reflectively. */
    private void openSearchSiteDialog() {
        try {
            Class<?> dialogClass = Class.forName(
                    "com.github.maoyingshi.osc.tv.ui.dialog.SiteDialog");
            Object dialog = dialogClass.getMethod("create").invoke(null);
            dialog = dialogClass.getMethod("search").invoke(dialog);
            try {
                dialogClass.getMethod("show", FragmentActivity.class).invoke(dialog, activity);
            } catch (NoSuchMethodException e) {
                Fragment host = new Fragment();
                activity.getSupportFragmentManager().beginTransaction()
                        .add(host, "b5_aggregate_site_host").commitNow();
                dialogClass.getMethod("show", Fragment.class).invoke(dialog, host);
            }
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    @Override
    public void openPlaySpeed(B5Messages.VoidResult result) {
        boolean[] completed = new boolean[]{false};
        SpeedSettingDialog.show(activity, R.string.setting_play_speed, PlayerSetting.getDefaultSpeed(), 0.5f, 5f, 0.25f, value -> {
            PlayerSetting.putDefaultSpeed(value);
            ConfigEvent.common();
            completeOnce(result, completed);
        });
    }

    @Override
    public void openGroupRule(B5Messages.VoidResult result) {
        boolean[] completed = new boolean[]{false};
        GroupRuleDialog.create(activity).onChanged(() -> completeOnce(result, completed)).show();
    }

    @Override
    public void openGlassBlur(B5Messages.VoidResult result) {
        boolean[] completed = new boolean[]{false};
        SliderNumberDialog.show(activity, R.string.setting_glass_blur, Setting.getGlassBlur(), 0, 40, value -> {
            Setting.putGlassBlur(value);
            ConfigEvent.common();
            completeOnce(result, completed);
        });
    }

    @Override
    public void openGlassDistortion(B5Messages.VoidResult result) {
        boolean[] completed = new boolean[]{false};
        SliderNumberDialog.show(activity, R.string.setting_glass_distortion, Setting.getGlassDistortion(), 0, 30, value -> {
            Setting.putGlassDistortion(value);
            ConfigEvent.common();
            completeOnce(result, completed);
        });
    }

    @Override
    public void openGlassTranslucency(B5Messages.VoidResult result) {
        boolean[] completed = new boolean[]{false};
        SliderNumberDialog.show(activity, R.string.setting_glass_translucency, Setting.getGlassTranslucency(), 0, 100, value -> {
            Setting.putGlassTranslucency(value);
            ConfigEvent.common();
            completeOnce(result, completed);
        });
    }

    @Override
    public void openGlassGlobalBlur(B5Messages.VoidResult result) {
        boolean[] completed = new boolean[]{false};
        SliderNumberDialog.show(activity, R.string.setting_glass_global_blur, Setting.getGlassGlobalBlur(), 0, 40, value -> {
            Setting.putGlassGlobalBlur(value);
            ConfigEvent.common();
            RefreshEvent.theme();
            completeOnce(result, completed);
        });
    }

    @Override
    public void openGlassGlobalTranslucency(B5Messages.VoidResult result) {
        boolean[] completed = new boolean[]{false};
        SliderNumberDialog.show(activity, R.string.setting_glass_global_translucency, Setting.getGlassGlobalTranslucency(), 0, 100, value -> {
            Setting.putGlassGlobalTranslucency(value);
            ConfigEvent.common();
            RefreshEvent.theme();
            completeOnce(result, completed);
        });
    }

    @Override
    public void openAutoBackup(B5Messages.VoidResult result) {
        boolean[] completed = new boolean[]{false};
        if (AutoBackupPolicy.isEffective(Setting.isAutoBackup(), Setting.hasFileAccess())) {
            Setting.putAutoBackup(false);
            ConfigEvent.common();
            completeOnce(result, completed);
            return;
        }
        // Permission request (B4 V9 same pattern): the Activity overload
        // is used because the impl holds a FragmentActivity, not a
        // Fragment. On denial the host shows a toast and completes
        // nothing; Dart never awaits this call.
        if (activity.isFinishing() || activity.isDestroyed()) return;
        PermissionUtil.requestFile(activity, granted -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (granted == null || !granted) {
                Notify.show(R.string.backup_permission_denied);
                return;
            }
            Setting.putAutoBackup(true);
            ConfigEvent.common();
            completeOnce(result, completed);
        });
    }

    // ------------------------------------------------------------------
    // Fire-and-forget (reset confirm / native nav)
    // ------------------------------------------------------------------

    @Override
    public void showResetAppDialog() {
        new WebHtvAlertDialogBuilder(activity)
                .setTitle(R.string.dialog_reset_app)
                .setMessage(R.string.dialog_reset_app_data)
                .setNegativeButton(R.string.dialog_negative, null)
                .setPositiveButton(R.string.dialog_positive, (dialog, which) -> {
                    boolean success = Util.resetApp();
                    if (!success) Notify.show(R.string.reset_app_failed);
                })
                .show();
    }

    @Override
    public void openAppBranding() {
        AppBrandingActivity.start(activity);
    }

    // ------------------------------------------------------------------
    // Settings search
    // ------------------------------------------------------------------

    @Override
    public B5Messages.B5SearchScreen getSettingSearch() {
        List<B5Messages.B5SearchEntry> entries = new ArrayList<>();
        try {
            // SettingSearchIndex is mobile-only (plan §4.8, fourth option:
            // reflection + ProGuard keep). Its public static all() returns
            // the full index; every entry's fields are public final.
            Class<?> indexClass = Class.forName("com.github.maoyingshi.osc.tv.ui.fragment.SettingSearchIndex");
            Method allMethod = indexClass.getMethod("all");
            Object index = allMethod.invoke(null);
            @SuppressWarnings("unchecked")
            List<Object> raw = (List<Object>) index;
            // The five fields live on the nested Entry class, not on
            // SettingSearchIndex itself (which declares no fields):
            // getField() on the index class throws NoSuchFieldException
            // and the catch below used to swallow it into an empty
            // index (see docs/b8-search-fix.md).
            Class<?> entryClass = Class.forName("com.github.maoyingshi.osc.tv.ui.fragment.SettingSearchIndex$Entry");
            Field titleResField = entryClass.getField("titleRes");
            Field subtitleResField = entryClass.getField("subtitleRes");
            Field destResField = entryClass.getField("destRes");
            Field pageField = entryClass.getField("page");
            Field rowIdField = entryClass.getField("rowId");
            for (Object entry : raw) {
                int titleRes = titleResField.getInt(entry);
                int subtitleRes = subtitleResField.getInt(entry);
                int destRes = destResField.getInt(entry);
                int page = pageField.getInt(entry);
                String rowId = (String) rowIdField.get(entry);
                entries.add(new B5Messages.B5SearchEntry.Builder()
                        .setTitle(activity.getString(titleRes))
                        .setSubtitle(subtitleRes == 0 ? "" : activity.getString(subtitleRes))
                        .setDest(destRes == 0 ? "" : activity.getString(destRes))
                        .setPage((long) page)
                        .setRowId(rowId == null ? "" : rowId)
                        .setFlutterAvailable(isFlutterDestination(page))
                        .build());
            }
        } catch (Exception e) {
            // The search screen degrades to an empty index rather than
            // failing the whole snapshot; the personal page is unaffected.
            // Log the failure: it used to be swallowed silently, which
            // is why the empty index shipped unnoticed.
            e.printStackTrace();
            entries.clear();
        }
        return new B5Messages.B5SearchScreen.Builder()
                .setHintText(activity.getString(R.string.setting_search_hint))
                .setEmptyText(activity.getString(R.string.setting_search_empty))
                .setEntries(entries)
                .build();
    }

    /** True when the destination is a migrated family member (all of
     * them now live in Flutter). The player page (2) and the subtitle page
     * (6, a top-level C1 route, not a family member) always go through
     * the host. */
    private boolean isFlutterDestination(int page) {
        switch (page) {
            case 3:
            case 4:
            case 5:
            case 7:
            case 8:
            case 9:
                return true;
            default:
                return false;
        }
    }

    @Override
    public void openSearchEntry(Long page, String rowId) {
        int targetPage = page == null ? -1 : page.intValue();
        String targetRowId = rowId == null ? "" : rowId;
        // The subtitle page (6) is a top-level C1 route, not a family
        // member: mobile opens the Flutter screen, TV the native page
        // (via the router). The caller is the bound C1 instance and is
        // never finished here: C1 is singleTop, start() reuses it via
        // onNewIntent, and finishing it would drop the user to the
        // launcher (see docs/b8-crash-singletop-fix.md). The TV branch
        // never executes in practice — C1 is declared only in the mobile
        // manifest, so these impls are never bound on TV.
        if (targetPage == 6) {
            if (Util.isMobile()) {
                C1ScreenActivity.start(activity, C1ScreenActivity.ROUTE_SUBTITLE);
            } else {
                openHomeAt(targetPage);
            }
            return;
        }
        if (targetRowId.isEmpty()) {
            openHomeAt(targetPage);
        } else {
            // Settings-home row deep link: the row id travels through
            // the B7 host static (M15); the settings home snapshot
            // carries it and Dart performs the row on load. The old
            // SettingFragment.sPendingRow reflection write is gone.
            B7HostApiImpl.setPendingRowId(targetRowId);
            openHomeAt(1);
        }
        // No finish here either: openHomeAt() is itself caller-aware
        // (FlutterNav), and this caller is the bound C1 instance.
    }

    /**
     * Opens the home at a fragment position; routing lives in
     * {@link FlutterNav#openHomeAt(android.app.Activity, int)}.
     */
    private void openHomeAt(int position) {
        FlutterNav.openHomeAt(activity, position);
    }
}
