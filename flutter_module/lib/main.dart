import 'dart:ui' show PlatformDispatcher;

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

import 'live_theme.dart';
import 'shell_glass_bar.dart';
import 'ui_glass.dart';
import 'ui_style.dart';

import 'b10_collect_page.dart';
import 'b11_home_page.dart';
import 'global_theme.dart';
import 'home_theme.dart';
import 'merged_theme.dart';
import 'theme_condition_rules.dart';
import 'theme_library_page.dart';
import 'b14_calendar_page.dart';
import 'b14_following_page.dart';
import 'b15_local_page.dart';
import 'b16_report_page.dart';
import 'b17_person_page.dart';
import 'b18_widget_page.dart';
import 'b19_plugin_page.dart';
import 'b20_hk_page.dart';
import 'b21_lab_page.dart';
import 'b22_drama_page.dart';
import 'b23_profile_page.dart';
import 'b2_keep_page.dart';
import 'b3_settings_a_page.dart';
import 'b8_category_page.dart';
import 'b9_search_page.dart';
import 'bottom_nav_style.dart';
import 'c1_about_page.dart';
import 'c1_subtitle_page.dart';
import 'c2_history_page.dart';
import 'pigeon/c1_messages.g.dart';

/// B8 relaunch mechanism (see docs/b8-c1-relaunch-mechanism.md): the host
/// tells Dart which route the foreground C1 screen must show, so a reused
/// cached engine can be redirected to a new route instead of showing the
/// stale one (the G2 race). A raw MethodChannel, not Pigeon: the C1
/// contract is frozen, and this is a host-to-Dart push, not a
/// request/response call. The host only ever sends on engine reuse; the
/// initial-route flow below is untouched.
const MethodChannel _relaunchChannel =
    MethodChannel('com.github.maoyingshi.osc.tv/c1_relaunch');

/// The root navigator, so the relaunch handler can reset the route stack.
final GlobalKey<NavigatorState> _rootNavigatorKey = GlobalKey<NavigatorState>();

/// The last route Dart was told to show: the initial route, or the last
/// accepted showRoute message. A repeated assertion of the same route is
/// ignored, so rotation and same-route resumes never reset family
/// Navigator depth.
String? _currentTopRoute;

/// The same route as a listenable, for shell-level overlays that
/// must react to top-level page switches (the resident glass bottom
/// bar in shell_glass_bar.dart). Updated wherever [_currentTopRoute]
/// is assigned.
final ValueNotifier<String> shellRoute = ValueNotifier<String>('/');

/// Host appearance-restore generation last seen by this isolate.
/// A backup/sync restore rewrites the persisted appearance state
/// (theme ids, interface style, bottom-nav pick, glass/profile)
/// under a live isolate; without a signal the in-memory
/// notifiers keep the pre-restore values until restart, and the
/// next write from stale state (e.g. the bottom-nav controller
/// persisting its old pick when a theme declaration clears the
/// win) overwrites the restored value. The host bumps this
/// generation on every restore; route switches and resumes
/// compare it cheaply and reload only when it moved.
int? _appearanceGeneration;

const MethodChannel _appearanceChannel =
    MethodChannel('com.github.maoyingshi.osc.tv/ui_config');

/// Reloads every persisted appearance value in dependency
/// order: the bottom-nav pick first, so a theme declaration
/// applied by the shell while the theme ids reload compares
/// against the restored pick — never the stale one it would
/// otherwise persist back over the restore.
Future<void> _reloadAppearanceState() async {
  await loadBottomNavStyle();
  await loadUiConfig();
  await loadUserThemes();
  await loadUserGlobalThemes();
  await loadMergedUserThemes();
  await loadMergedThemeId();
  await loadGlobalThemeId();
  await loadHomeThemeId();
  await loadUiStyle();
  await loadLiveTheme();
  await loadThemeRules(force: true);
}

/// Checks the host restore generation; reloads the appearance
/// state when a restore landed since the last check. The first
/// check only records the baseline (main() just loaded fresh).
Future<void> _checkAppearanceRestore() async {
  int? generation;
  try {
    generation = await _appearanceChannel
        .invokeMethod<int>('getAppearanceRestoreGeneration');
  } catch (_) {
    return;
  }
  if (generation == null) return;
  final int? seen = _appearanceGeneration;
  _appearanceGeneration = generation;
  if (seen != null && seen != generation) {
    await _reloadAppearanceState();
  }
}


/// Depth of modal (popup) routes on the root navigator: bottom
/// sheets, dialogs, menus. The shell glass bar lives above the
/// navigator, so without this it paints (bright and undimmed)
/// over a sheet and its scrim and covers the sheet's lower rows;
/// the bar host hides the bar while any modal route is up.
final ValueNotifier<int> shellModalDepth = ValueNotifier<int>(0);

class _ShellModalObserver extends NavigatorObserver {
  @override
  void didPush(Route<dynamic> route, Route<dynamic>? previousRoute) {
    if (route is PopupRoute) shellModalDepth.value++;
  }

  @override
  void didPop(Route<dynamic> route, Route<dynamic>? previousRoute) {
    if (route is PopupRoute && shellModalDepth.value > 0) {
      shellModalDepth.value--;
    }
  }

  @override
  void didRemove(Route<dynamic> route, Route<dynamic>? previousRoute) {
    if (route is PopupRoute && shellModalDepth.value > 0) {
      shellModalDepth.value--;
    }
  }
}

final _ShellModalObserver _shellModalObserver = _ShellModalObserver();

/// The same [_shellModalObserver], shared with the family pages
/// that host an inner Navigator (B3 settings, B21 lab, B8
/// category): a modal route pushed on an inner Navigator is
/// invisible to the root Navigator's observer list — the lab group
/// sheet (showModalBottomSheet defaults to the nearest Navigator)
/// never raised [shellModalDepth], so the shell bar stayed painted
/// over it. Those Navigators register this shared instance too, so
/// their sheets and menus hide the bar exactly like root-Navigator
/// modals do. One instance serves every Navigator: a route push
/// notifies only its own Navigator's observers, so the depth count
/// stays exact.
NavigatorObserver get shellModalObserver => _shellModalObserver;

/// Switches the root navigator to [route], dropping the whole stack. A
/// no-op when Dart is already showing [route], or when the navigator is
/// not built yet (unreachable in practice: the host only sends on engine
/// reuse, when the app is already built). An unknown route name leaves
/// the current screen untouched; the host re-asserts on the next resume.
void _showRoute(String route) {
  // A host-driven switch is also the moment a native screen (theme
  // editor, native dialogs) may have changed the global UI config;
  // refresh it fire-and-forget so the newly shown screen and the app
  // theme pick the change up. A backup restore in between moves
  // the appearance generation and reloads the whole state.
  loadUiConfig();
  _checkAppearanceRestore();
  if (route == _currentTopRoute) return;
  final NavigatorState? navigator = _rootNavigatorKey.currentState;
  if (navigator == null) return;
  final RouteSettings settings = RouteSettings(name: route);
  final WidgetBuilder? builder =
      _c0Routes[route] ?? _generatedBuilder(settings);
  try {
    if (builder == null) {
      navigator.pushNamedAndRemoveUntil(route, (_) => false);
    } else {
      // A host-driven switch replaces the stack instantly, with no
      // page transition: the default transition composites the
      // outgoing and incoming pages for its whole duration, which
      // shows on device as a torn ghost flash on every root back
      // and bottom-bar switch.
      navigator.pushAndRemoveUntil<void>(
        PageRouteBuilder<void>(
          settings: settings,
          transitionDuration: Duration.zero,
          reverseTransitionDuration: Duration.zero,
          pageBuilder: (BuildContext context, _, _) => builder(context),
        ),
        (_) => false,
      );
    }
  } catch (_) {
    return;
  }
  _currentTopRoute = route;
  shellRoute.value = route;
}

/// Resolves [settings] through [_c0GenerateRoute] and returns the
/// page builder of the route it creates, or null when the generated
/// route is not a plain page route [_showRoute] can rebuild without
/// animation.
WidgetBuilder? _generatedBuilder(RouteSettings settings) {
  final Route<dynamic>? route = _c0GenerateRoute(settings);
  if (route is MaterialPageRoute<dynamic>) return route.builder;
  return null;
}

/// The host tells Dart which screen this engine should show first, so one
/// module binary serves every migrated screen (the C1/C2/B2 screens and
/// the settings family, among others). Asking the
/// host avoids depending on the cached-engine
/// FlutterFragment initialRoute API, whose availability in Flutter 3.50 was
/// not verified on this machine. A failed call falls back to '/' (the
/// unreachable placeholder below); the host re-asserts the real route.
void main() async {
  WidgetsFlutterBinding.ensureInitialized();
  // Decoded-poster cache: posters now decode at display size, so
  // a larger budget keeps a few screens of cards resident instead
  // of evicting (and re-decoding) them on every scroll back. The
  // compressed bytes live in PosterLoader's own caches.
  PaintingBinding.instance.imageCache.maximumSize = 400;
  PaintingBinding.instance.imageCache.maximumSizeBytes =
      160 * 1024 * 1024;
  // Crash containment. A single failing subtree (a custom home
  // structure section, a shaped poster card) must degrade to an
  // empty spot, not the framework's full-bleed grey/red error
  // box that reads as a crash page; and an unhandled async Dart
  // error must not take the process down to the native crash
  // page — it is reported and swallowed, the current screen
  // stays up, and the next load/rebuild retries. The home page
  // additionally falls back to the stock structure on its own
  // (see b11_home_page.dart), so this is the last line, not the
  // only one.
  ErrorWidget.builder = (FlutterErrorDetails details) {
    FlutterError.presentError(details);
    // RFW builds its own ErrorWidget for a template spot that
    // cannot resolve yet (e.g. a boolean switch reading data the
    // bridge has not pushed on the first frame after a theme
    // switch). That is local degradation by design and heals on
    // the next data push; feeding it to the guard probe latched
    // the whole themed home onto 主题加载失败 until the next
    // epoch — the flash (or stuck failure page) on every switch.
    if (details.library == 'Remote Flutter Widgets') {
      return const SizedBox.shrink();
    }
    // Invisible probe: inside a GuardedScope it swaps that
    // scope to its fallback (grid / shell bar / themed home
    // recovery) instead of leaving a blank area.
    return const GuardErrorProbe();
  };
  PlatformDispatcher.instance.onError = (Object error, StackTrace stack) {
    FlutterError.presentError(
      FlutterErrorDetails(exception: error, stack: stack),
    );
    return true;
  };
  // B8 relaunch: register before anything awaits, so the handler exists
  // as early as possible in the isolate's life.
  _relaunchChannel.setMethodCallHandler((MethodCall call) async {
    if (call.method == 'showRoute' && call.arguments is String) {
      _showRoute(call.arguments as String);
    }
    return null;
  });
  // Restore-generation baseline before the loads below, so a
  // restore landing mid-load still moves the generation past
  // the baseline and the next route/resume reloads.
  await _checkAppearanceRestore();
  // Global UI config (liquid glass + theme colors) before the first
  // frame, so no screen ever paints with the fallback palette and
  // then snaps. loadUiConfig never throws.
  await loadUiConfig();
  // The persisted home theme selection, so the home opens themed
  // on the first frame when one is picked.
  await loadHomeThemeId();
  // The persisted manual bottom-nav pick, so the shell bar opens
  // in the picked style on the first frame (a declaring theme's
  // style, if any, is applied by the shell host on startup).
  await loadBottomNavStyle();
  // The persisted interface style （当前/iOS/鸿蒙/安卓原生）, so the
  // shell opens in the picked skin on the first frame.
  await loadUiStyle();
  // The current global theme selection (a package id, or 'custom'
  // when the saved profile came from the theme-color editor).
  await loadGlobalThemeId();
  // The imported user themes, so a persisted user selection
  // resolves in the catalog from the first frame.
  await loadUserThemes();
  // The user-authored global themes, for the same reason.
  await loadUserGlobalThemes();
  // The merged theme selection and the user's merged themes, so
  // the library opens on the right state from the first frame.
  await loadMergedThemeId();
  await loadMergedUserThemes();
  // The 光影活主题 flagship switch, so the first frame already
  // carries the live-colour scheme when it was left on.
  await loadLiveTheme();
  String initialRoute = '/';
  try {
    initialRoute = await C1HostApi().getInitialRoute();
  } catch (_) {
    // Keep '/' as the safe default.
  }
  _currentTopRoute = initialRoute;
  shellRoute.value = initialRoute;
  runApp(C0ShellApp(initialRoute: initialRoute));
}

/// The literal route table for [C0ShellApp], shared with
/// [_showRoute] so a host-driven switch builds the same page
/// the named navigation would.
final Map<String, WidgetBuilder> _c0Routes = {
  '/': (context) => const _UnreachablePlaceholder(),
  '/about': (context) => const C1AboutPage(),
  '/subtitle': (context) => const C1SubtitlePage(),
  '/history': (context) => const C2HistoryPage(),
  '/keep': (context) => const B2KeepPage(),
  // B8 B14: the mobile following page; only this literal route is
  // added, the entries above are untouched.
  '/following': (context) => const B14FollowingPage(),
  // FOLLOW-4: the mobile following-calendar page (Flutter对照 of the
  // native FollowingCalendarActivity); only this literal route is
  // added, the entries above are untouched.
  '/following/calendar': (context) => const B14CalendarPage(),
  // B8 B23: the mobile "我的" page (upstream ProfileActivity +
  // ProfileFragment); the profile cards moved here out of B5
  // (b5_personal_page.dart). Only this literal route is added, the
  // entries above are untouched.
  '/profile': (context) => const B23ProfilePage(),
  // B8 B15: the app-branding page; only this literal route is
  // added, the entries above are untouched.
  '/branding': (context) => const B15BrandingPage(),
  // B8 B19: the mobile plugin manager page; only this literal
  // route is added, the entries above are untouched.
  '/plugins': (context) => const B19PluginPage(),
  // B8 B20: the mobile Hk miniapp manager page; only this
  // literal route is added, the entries above are untouched.
  '/hk-manager': (context) => const B20HkPage(),
  // B8 B21: the mobile lab list + detail pages (family route
  // with an in-family Navigator); only this literal route is
  // added, the entries above are untouched.
  '/lab': (context) => const B21LabPage(),
  // B8 B22: the short-drama theater grid and history list
  // (scheme B: the native ShortDramaActivity stays the entry
  // and play-stream host; only its theater/history tabs divert
  // here). Two independent literal routes, not a family route;
  // only these two entries are added, the entries above are
  // untouched.
  '/drama-theater': (context) => const B22TheaterPage(),
  '/drama-history': (context) => const B22HistoryPage(),
  // B8 B11: the mobile home shell (top bar + tabs + glass bottom
  // bar); only this literal route is added, the entries above are
  // untouched. hk:// sites and WebHome themes fall back to the
  // native home in the host diversion, never in Dart.
  '/home': (context) => const B11HomePage(),
  // The merged theme library (home structures bound to whole-app
  // palettes); the settings home's single theme row opens /theme.
  '/theme': (context) => const ThemeLibraryPage(),
  // Compatibility: the pre-merge routes land in the same library —
  // the home-theme route on the full list, the global-theme route
  // on the palette-only filter.
  '/home-theme': (context) => const ThemeLibraryPage(),
  '/global-theme': (context) => const ThemeLibraryPage(initialFilter: 3),
  // B8 B3: the settings family. One literal route per member (the
  // routes table matches exact strings); '/settings' without a
  // member defaults to the first member, TMDB. B4/B5/B6/B7 add
  // members the same way, without touching these entries.
  // B8 B7: the settings home joins the family as the default
  // member; '/settings' without a member now opens the home.
  '/settings': (context) => const B3SettingsPage(member: 'home'),
  '/settings?member=home': (context) =>
      const B3SettingsPage(member: 'home'),
  '/settings?member=tmdb': (context) =>
      const B3SettingsPage(member: 'tmdb'),
  '/settings?member=ai': (context) => const B3SettingsPage(member: 'ai'),
  '/settings?member=ad': (context) => const B3SettingsPage(member: 'ad'),
  '/settings?member=danmaku': (context) =>
      const B3SettingsPage(member: 'danmaku'),
  // B8 B4: the enhance page joins the settings family the same way;
  // only this literal route is added, the B3 entries are untouched.
  '/settings?member=enhance': (context) =>
      const B3SettingsPage(member: 'enhance'),
  // B8 B5: the personal page and the settings search join the
  // settings family the same way; only these literal routes are
  // added, the B3/B4 entries are untouched.
  '/settings?member=personal': (context) =>
      const B3SettingsPage(member: 'personal'),
  '/settings?member=search': (context) =>
      const B3SettingsPage(member: 'search'),
  // B8 B6: the player settings page joins the settings family the
  // same way; only this literal route is added, the B3/B4/B5
  // entries are untouched.
  '/settings?member=player': (context) =>
      const B3SettingsPage(member: 'player'),
  // 底部导航栏: the fork-only nav-style page joins the settings
  // family the same way; only this literal route is added.
  '/settings?member=bottomnav': (context) =>
      const B3SettingsPage(member: 'bottomnav'),
};

/// Route generator for the parameterized families (category,
/// search, collect, local, report, person, widgets), whose
/// parameters are unbounded and so cannot live in [_c0Routes].
/// Shared by [C0ShellApp] and [_showRoute].
Route<dynamic>? _c0GenerateRoute(RouteSettings settings) {
  final String? name = settings.name;
  if (name != null && name.startsWith('/widgets')) {
    final Uri uri = Uri.parse(name);
    final Map<String, String> params = uri.queryParameters;
    return MaterialPageRoute<void>(
      builder: (_) => B18BrowsePage(
        widgetId: params['widgetId'] ?? '',
      ),
      settings: settings,
    );
  }
  if (name != null && name.startsWith('/person')) {
    final Uri uri = Uri.parse(name);
    final Map<String, String> params = uri.queryParameters;
    return MaterialPageRoute<void>(
      builder: (_) => B17PersonPage(
        personId: int.tryParse(params['personId'] ?? '') ?? 0,
        name: params['name'] ?? '',
        subtitle: params['subtitle'] ?? '',
        profileUrl: params['profile'] ?? '',
        department: params['department'] ?? '',
        biography: params['biography'] ?? '',
        siteKey: params['siteKey'] ?? '',
        detailMode: int.tryParse(params['detailMode'] ?? '') ?? 0,
      ),
      settings: settings,
    );
  }
  if (name != null && name.startsWith('/report')) {
    final Uri uri = Uri.parse(name);
    final Map<String, String> params = uri.queryParameters;
    return MaterialPageRoute<void>(
      builder: (_) => B16ReportPage(
        initialRange: params['range'] ?? 'ALL',
      ),
      settings: settings,
    );
  }
  if (name != null && name.startsWith('/local')) {
    final Uri uri = Uri.parse(name);
    final Map<String, String> params = uri.queryParameters;
    return MaterialPageRoute<void>(
      builder: (_) => B15LocalPage(
        selectDir: params['selectDir'] == 'true',
        readMode: params['readMode'] == 'true',
      ),
      settings: settings,
    );
  }
  if (name != null && name.startsWith('/collect')) {
    final Uri uri = Uri.parse(name);
    final Map<String, String> params = uri.queryParameters;
    return MaterialPageRoute<void>(
      builder: (_) => B10CollectPage(
        keyword: params['keyword'] ?? '',
        currentSite: params['currentSite'] == 'true',
        siteKey: params['siteKey'] ?? '',
        group: params['group'] ?? '',
        pic: params['pic'] ?? '',
        wallPic: params['wallPic'] ?? '',
        historyResumeCid:
            int.tryParse(params['hrCid'] ?? '') ?? -1,
        historyResumeKey: params['hrKey'] ?? '',
        historyResumeTargetCid:
            int.tryParse(params['hrTargetCid'] ?? '') ?? -1,
      ),
      settings: settings,
    );
  }
  if (name != null && name.startsWith('/search')) {
    final Uri uri = Uri.parse(name);
    final Map<String, String> params = uri.queryParameters;
    return MaterialPageRoute<void>(
      builder: (_) => B9SearchPage(
        keyword: params['keyword'] ?? '',
        siteKey: params['siteKey'] ?? '',
        pic: params['pic'] ?? '',
        wallPic: params['wallPic'] ?? '',
      ),
      settings: settings,
    );
  }
  if (name != null && name.startsWith('/category')) {
    final Uri uri = Uri.parse(name);
    final Map<String, String> params = uri.queryParameters;
    return MaterialPageRoute<void>(
      builder: (_) => B8CategoryPage(
        siteKey: params['key'] ?? '',
        typeId: params['typeId'] ?? '',
        typeJson: params['type'] ?? '',
        historyResumeCid:
            int.tryParse(params['hrCid'] ?? '') ?? -1,
        historyResumeKey: params['hrKey'] ?? '',
        historyResumeTargetCid:
            int.tryParse(params['hrTargetCid'] ?? '') ?? -1,
      ),
      settings: settings,
    );
  }
  return null;
}

/// B8 screens, routed by the host.
/// The theme comes from the host's current theme colors (ui_glass),
/// so the native theme-color editor recolors every Flutter screen;
/// the historical Mooyingshi accent #0B57D0 seed remains only as the
/// fallback before the host answers.
class C0ShellApp extends StatefulWidget {
  const C0ShellApp({super.key, required this.initialRoute});

  final String initialRoute;

  @override
  State<C0ShellApp> createState() => _C0ShellAppState();
}

class _C0ShellAppState extends State<C0ShellApp>
    with WidgetsBindingObserver {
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

  /// A system light/dark toggle (or returning from the system
  /// settings where it was toggled) must re-resolve the host
  /// palette: dual-palette themes pick their set from
  /// uiConfig.darkMode, and without this the app kept the stale
  /// set until the next host route switch happened to reload it.
  @override
  void didChangePlatformBrightness() {
    loadUiConfig();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      loadUiConfig();
      _checkAppearanceRestore();
    }
  }

  @override
  Widget build(BuildContext context) {
    // The theme rebuilds on either the host config (palette) or
    // the interface style (component skin): the two are
    // orthogonal, so both listenables feed one builder.
    return ListenableBuilder(
      listenable: Listenable.merge(<Listenable>[
        uiConfig,
        uiStyle,
        liveThemeEnabled,
        livePalette,
      ]),
      builder: (BuildContext context, Widget? _) {
        final UiConfig cfg = uiConfig.value;
        // 光影活主题： while the flagship is on and a poster
        // palette has landed, the whole scheme is re-coloured
        // from the poster (contrast-clamped in liveScheme).
        // MaterialApp's AnimatedTheme interpolates between
        // palettes, so carousel flips flow. Off / no sample yet:
        // the host theme's own scheme, untouched.
        final LivePalette? live = livePalette.value;
        final ColorScheme baseScheme = cfg.scheme ??
            ColorScheme.fromSeed(seedColor: const Color(0xFF0B57D0));
        final ColorScheme scheme =
            liveThemeEnabled.value && live != null
                ? liveScheme(baseScheme, live)
                : baseScheme;
        return MaterialApp(
          title: '陌奥影视',
          // The glass bottom bar lives at the shell, above the root
          // Navigator, so it stays resident across top-level page
          // switches instead of being rebuilt (and flashing away)
          // with the home page.
          builder: (BuildContext context, Widget? child) =>
              AnnotatedRegion<SystemUiOverlayStyle>(
            // Transparent bars over the page background (the host is
            // edge-to-edge), icons keyed to that background. Pages
            // with an AppBar override this from appBarTheme; the
            // home wallpaper overrides it from onWallpaper.
            value: uiStyleOverlayStyle(uiStyle.value, scheme),
            // Fixed page background behind the Navigator: the
            // iOS soft gradient the white glass grouped cards
            // float over (uiStylePageBackground; the iOS
            // scaffold is transparent so it shows through),
            // other styles their solid scaffold colour. Pages
            // painting their own background cover it.
            child: DecoratedBox(
              decoration: uiStylePageBackground(uiStyle.value, scheme),
              child: Stack(
                fit: StackFit.expand,
                children: <Widget>[
                  // Flagship glow behind every page: poster-colour
                  // orbs breathing + parallaxing with home scroll.
                  // Gradient paint only, no backdrop filter.
                  if (liveThemeEnabled.value && live != null)
                    LiveGlow(palette: live, dark: cfg.darkMode),
                  ShellGlassBarHost(
                    routeListenable: shellRoute,
                    modalListenable: shellModalDepth,
                    child: child ?? const SizedBox.shrink(),
                  ),
                ],
              ),
            ),
          ),
          // B8 relaunch: the root navigator key lets the host-driven
          // showRoute handler reset the route stack on engine reuse.
          navigatorKey: _rootNavigatorKey,
          navigatorObservers: [_shellModalObserver],
          theme: uiStyleTheme(
            uiStyle.value,
            scheme,
            // Global glass: stock components get glass faces via
            // the component themes, category alphas derived
            // from the panel alpha (0.30 at translucency 100%).
            glassAlpha: cfg.globalGlassActive ? cfg.panelAlpha : 0,
          ).copyWith(
            // Flagship depth transition (scale/rise/fade) for
            // pushed pages; null off = platform default.
            pageTransitionsTheme: liveThemeEnabled.value
                ? const PageTransitionsTheme(
                    builders: <TargetPlatform, PageTransitionsBuilder>{
                      TargetPlatform.android: LivePageTransitionsBuilder(),
                      TargetPlatform.iOS: LivePageTransitionsBuilder(),
                    },
                  )
                : null,
          ),
      initialRoute: widget.initialRoute,
      routes: _c0Routes,
      // B8 B8: the category list cannot use the literal routes table —
      // its parameters (key, typeId, the Class JSON, history-resume
      // params) are unbounded, so onGenerateRoute parses them from the
      // query string instead. Anything not starting with '/category'
      // returns null, so every literal route above keeps working.
      // B8 B9: the search input page joins onGenerateRoute the same way
      // (keyword, siteKey, pic, wallPic are URL-encoded in the query);
      // '/settings?member=search' is a different, literal route and is
      // untouched.
      // B8 B10: the aggregate search page joins onGenerateRoute the
      // same way (keyword, scope, group, pictures and history-resume
      // params are URL-encoded in the query); it is also pushed from
      // the B9 input page inside the family (pure Dart, no route).
      // B8 B15: the local-file browser joins onGenerateRoute the same
      // way (selectDir and readMode are URL-encoded booleans in the
      // query); '/branding' is a different, literal route and is
      // untouched.
      // B8 B16: the viewing-report page joins onGenerateRoute the same
      // way (range is a ViewingReportRange name in the query, default
      // ALL); the range dialog itself lives inside the page.
      // B8 B17: the TMDB person page joins onGenerateRoute the same
      // way (personId, name, subtitle, profile, department, biography,
      // siteKey, detailMode are URL-encoded in the query); the initial
      // person fields are the intent extras the native page shows
      // before its TMDB request returns.
      // B8 B18: the widget browse page joins onGenerateRoute the same
      // way (widgetId is URL-encoded in the query); it takes over the
      // native WidgetBrowseActivity and the B13 home-block "more"
      // opening (see docs/b8-b18-widget.md).
          onGenerateRoute: _c0GenerateRoute,
        );
      },
    );
  }
}

/// Placeholder for the '/' route: unreachable in practice — every host
/// entry passes an explicit route, and the C0 experiment screen that used
/// to live here was removed by the master-switch change (see
/// docs/b8-master-switch.md). It only exists so route resolution never
/// fails if the host ever reports '/'.
class _UnreachablePlaceholder extends StatelessWidget {
  const _UnreachablePlaceholder();

  @override
  Widget build(BuildContext context) => const Scaffold();
}
