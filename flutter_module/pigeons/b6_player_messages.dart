import 'package:pigeon/pigeon.dart';

@ConfigurePigeon(
  PigeonOptions(
    // Same layout as c0_messages.dart / c1_messages.dart: generated Dart
    // code lives inside the module; the generated Java code lands in the
    // host app source tree so Gradle compiles it. Paths are relative to
    // the directory `dart run pigeon` runs from (the module root, see
    // .github/workflows/b8-c0.yml).
    dartOut: 'lib/pigeon/b6_player_messages.g.dart',
    javaOut:
        '../app/src/main/java/com/github/maoyingshi/osc/tv/flutter/B6Messages.java',
    javaOptions: JavaOptions(
      package: 'com.github.maoyingshi.osc.tv.flutter',
      className: 'B6Messages',
    ),
  ),
)
@HostApi()
abstract class B6HostApi {
  /// One snapshot of the mobile player settings page
  /// (SettingPlayerFragment): all 24 visible rows plus the visibility
  /// flags the host computes (pad-only, MPV-kernel-only, caption
  /// availability). The 16 performance rows the native page hides via
  /// hidePerformanceRows() are not in this snapshot — they are managed
  /// through the exo4kCompat performance dialog instead. Every title
  /// and value text comes from the host; Dart only renders.
  B6PlayerSettings getPlayerSettings();

  /// Sync toggles (Dart `act` pattern: call, then reload the snapshot).
  /// Each mirrors the native row's click handler exactly.
  void toggleBlurayMenu();
  void toggleCaption();
  void toggleNextEpisodePreload();
  void toggleNextEpisodePreloadMode();
  void togglePreloadDecoder();
  void toggleAutoPlay();
  void toggleAutoChange();
  void toggleDeferFlagSwitch();
  void toggleRememberBrightness();
  void toggleLiveSourceFallback();
  void toggleMusicNotification();
  void toggleAudioBookNotification();
  void toggleBackground();

  /// Pad-only row: cycles the pad live mode (+1 mod the option count),
  /// mirroring the native setPadLiveMode().
  void cyclePadLiveMode();

  /// Native dialogs (Dart `afterDialog` pattern: never awaited, reload
  /// on completion). Each completes its Future only when the dialog
  /// reports a change; closing without a change completes nothing and
  /// needs no reload. The one exception is openSpeed: SpeedDialog calls
  /// setSpeed on both its positive and its negative button, so it
  /// always completes on close (with the new value or the original one).
  @async
  void openPlayerButtons();
  @async
  void openExo4kCompat();
  @async
  void openKernel();
  @async
  void openMpvConfig();
  @async
  void openMpvRender();
  @async
  void openScale();
  @async
  void openLut();
  @async
  void openOsd();
  @async
  void openOsdMediaBadgePosition();
  @async
  void openFailureFallback();
  @async
  void openUa();
  @async
  void openSpeed();

  /// Caption row long-press: opens the system captioning settings, but
  /// only when captions are enabled — mirroring the native onCaption().
  /// Fire-and-forget; Dart re-fetches on resume when the user returns.
  void openSystemCaptioning();
}

class B6PlayerSettings {
  B6PlayerSettings({
    required this.screenTitle,
    required this.playerButtonsTitle,
    required this.playerButtonsText,
    required this.padLiveVisible,
    required this.padLiveTitle,
    required this.padLiveText,
    required this.exo4kCompatTitle,
    required this.exo4kCompatText,
    required this.kernelTitle,
    required this.kernelText,
    required this.mpvVisible,
    required this.mpvConfigTitle,
    required this.mpvConfigText,
    required this.mpvRenderTitle,
    required this.mpvRenderText,
    required this.blurayMenuTitle,
    required this.blurayMenuText,
    required this.scaleTitle,
    required this.scaleText,
    required this.lutVisible,
    required this.lutTitle,
    required this.lutText,
    required this.captionVisible,
    required this.captionTitle,
    required this.captionText,
    required this.osdTitle,
    required this.osdText,
    required this.osdMediaBadgePositionTitle,
    required this.osdMediaBadgePositionText,
    required this.nextEpisodePreloadVisible,
    required this.nextEpisodePreloadTitle,
    required this.nextEpisodePreloadText,
    required this.nextEpisodePreloadModeVisible,
    required this.nextEpisodePreloadModeTitle,
    required this.nextEpisodePreloadModeText,
    required this.preloadDecoderVisible,
    required this.preloadDecoderTitle,
    required this.preloadDecoderText,
    required this.autoPlayTitle,
    required this.autoPlayText,
    required this.autoChangeTitle,
    required this.autoChangeText,
    required this.deferFlagSwitchTitle,
    required this.deferFlagSwitchText,
    required this.rememberBrightnessTitle,
    required this.rememberBrightnessText,
    required this.liveSourceFallbackTitle,
    required this.liveSourceFallbackText,
    required this.failureFallbackTitle,
    required this.failureFallbackText,
    required this.speedTitle,
    required this.speedText,
    required this.musicNotificationTitle,
    required this.musicNotificationText,
    required this.audioBookNotificationTitle,
    required this.audioBookNotificationText,
    required this.backgroundTitle,
    required this.backgroundText,
    required this.uaTitle,
    required this.uaText,
  });

  String screenTitle;

  /// "已配置 x/y 个按钮" — the host formats
  /// R.string.player_button_config_summary with the visible/total
  /// counts, exactly like the native setPlayerButtonsText().
  String playerButtonsTitle;
  String playerButtonsText;

  /// Pad-only row (ResUtil.isPad()); hidden on phones.
  bool padLiveVisible;
  String padLiveTitle;
  String padLiveText;

  /// Performance-dialog summary (PlaybackPerformanceSetting.getSummary()).
  String exo4kCompatTitle;
  String exo4kCompatText;

  String kernelTitle;
  String kernelText;

  /// True when the current kernel is MPV; gates the three MPV rows.
  bool mpvVisible;
  String mpvConfigTitle;
  String mpvConfigText;
  String mpvRenderTitle;
  String mpvRenderText;
  String blurayMenuTitle;
  String blurayMenuText;

  String scaleTitle;
  String scaleText;

  /// True when the LUT module switch is on; gates the LUT row.
  bool lutVisible;
  String lutTitle;
  String lutText;

  /// Shown only when the device has a captioning service
  /// (PlayerSetting.hasCaption()).
  bool captionVisible;
  String captionTitle;
  String captionText;

  /// Checked OSD items joined with " / "; setting_off when none.
  String osdTitle;
  String osdText;

  String osdMediaBadgePositionTitle;
  String osdMediaBadgePositionText;

  /// True when the current kernel is EXO or MPV; gates the
  /// next-episode preload row (same rule as leanback
  /// SettingPlayerActivity.setNextEpisodePreloadText()).
  bool nextEpisodePreloadVisible;
  String nextEpisodePreloadTitle;
  String nextEpisodePreloadText;

  /// True when the kernel is EXO or MPV and next-episode preload is on;
  /// gates the preload-timing row (same rule as upstream
  /// SettingPlayerFragment.setNextEpisodePreloadText()).
  bool nextEpisodePreloadModeVisible;
  String nextEpisodePreloadModeTitle;
  String nextEpisodePreloadModeText;

  /// True only when the current kernel is EXO and next-episode preload
  /// is on; gates the decoder-prewarming row (same rule as upstream
  /// SettingPlayerFragment.setNextEpisodePreloadText()).
  bool preloadDecoderVisible;
  String preloadDecoderTitle;
  String preloadDecoderText;

  String autoPlayTitle;
  String autoPlayText;
  String autoChangeTitle;
  String autoChangeText;
  String deferFlagSwitchTitle;
  String deferFlagSwitchText;
  String rememberBrightnessTitle;
  String rememberBrightnessText;
  String liveSourceFallbackTitle;
  String liveSourceFallbackText;
  String failureFallbackTitle;
  String failureFallbackText;

  /// DecimalFormat("0.#") value plus the R.string.times ("倍") suffix,
  /// concatenated by the host — the native row shows the two as adjacent
  /// TextViews with no space between them.
  String speedTitle;
  String speedText;

  String musicNotificationTitle;
  String musicNotificationText;
  String audioBookNotificationTitle;
  String audioBookNotificationText;
  String backgroundTitle;
  String backgroundText;

  /// Current UA string verbatim.
  String uaTitle;
  String uaText;
}
