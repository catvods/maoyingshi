package com.github.maoyingshi.osc.tv.flutter;

import android.app.Activity;
import android.app.SearchManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.util.Base64;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;

import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.activity.result.ActivityResult;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.FragmentManager;

import com.github.catvod.net.OkHttp;
import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.api.config.LiveConfig;
import com.github.maoyingshi.osc.tv.api.config.VodConfig;
import com.github.maoyingshi.osc.tv.api.config.WallConfig;
import com.github.maoyingshi.osc.tv.bean.Config;
import com.github.maoyingshi.osc.tv.db.AppDatabase;
import com.github.maoyingshi.osc.tv.event.ConfigEvent;
import com.github.maoyingshi.osc.tv.event.RefreshEvent;
import com.github.maoyingshi.osc.tv.event.ServerEvent;
import com.github.maoyingshi.osc.tv.following.FollowingScheduler;
import com.github.maoyingshi.osc.tv.impl.Callback;
import com.github.maoyingshi.osc.tv.lab.LabFilePicker;
import com.github.maoyingshi.osc.tv.module.ModuleDefinition;
import com.github.maoyingshi.osc.tv.module.ModuleManager;
import com.github.maoyingshi.osc.tv.module.ModulePrompt;
import com.github.maoyingshi.osc.tv.player.Source;
import com.github.maoyingshi.osc.tv.server.Server;
import com.github.maoyingshi.osc.tv.setting.AutoBackupPolicy;
import com.github.maoyingshi.osc.tv.setting.Setting;
import com.github.maoyingshi.osc.tv.theme.GlobalThemes;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeEditor;
import com.github.maoyingshi.osc.tv.theme.ThemePaletteStyle;
import com.github.maoyingshi.osc.tv.theme.ThemeProfile;
import com.github.maoyingshi.osc.tv.theme.ThemeProfileStore;
import com.github.maoyingshi.osc.tv.theme.ThemeProfileValidator;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.theme.UserGlobalThemes;
import com.github.maoyingshi.osc.tv.utils.CrashRestartMode;
import com.github.maoyingshi.osc.tv.utils.FileChooser;
import com.github.maoyingshi.osc.tv.utils.FileUtil;
import com.github.maoyingshi.osc.tv.utils.Notify;
import com.github.maoyingshi.osc.tv.utils.PermissionUtil;
import com.github.maoyingshi.osc.tv.utils.PreviousProcessCrashRecovery;
import com.github.maoyingshi.osc.tv.utils.UrlUtil;
import com.github.maoyingshi.osc.tv.utils.Util;

import org.greenrobot.eventbus.EventBus;
import org.json.JSONObject;
import org.greenrobot.eventbus.Subscribe;
import org.greenrobot.eventbus.ThreadMode;

import io.flutter.embedding.android.FlutterFragment;
import io.flutter.embedding.engine.FlutterEngine;
import io.flutter.embedding.engine.FlutterEngineCache;
import io.flutter.embedding.engine.dart.DartExecutor;
import io.flutter.plugin.common.BinaryMessenger;
import io.flutter.plugin.common.MethodChannel;
import io.flutter.plugin.common.StandardMethodCodec;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * B8 C1/C2/B2/B3/B4: host Activity for the migrated screens (About, subtitle
 * settings, History, Keep, and the settings family).
 *
 * <p>Same cached-engine pattern as {@link C0ShellActivity}: this Activity
 * owns one cached {@link FlutterEngine}, created (if absent) before
 * {@code super.onCreate()} so the FragmentManager can restore the fragment
 * after process death; the Pigeon handler is registered before Dart starts.
 * The engine is destroyed only when the Activity is really finishing.
 *
 * <p>Difference from C0: the initial route comes from the launch intent
 * ({@link #EXTRA_ROUTE}, {@link #ROUTE_ABOUT}, {@link #ROUTE_SUBTITLE},
 * {@link #ROUTE_HISTORY}, {@link #ROUTE_KEEP} or {@link #ROUTE_SETTINGS}
 * with a {@code ?member=} query). Dart asks the host for
 * it in main() via {@code C1HostApi.getInitialRoute()} instead of relying
 * on the cached engine fragment's initialRoute API; see
 * docs/b8-c1-about-subtitle.md. The C2 history screen, the B2 keep
 * screen and the B3 settings family share this engine and route mechanism
 * (one C1 engine screen alive at a time; see docs/b8-c2-history.md,
 * docs/b8-b2-keep.md and docs/b8-b3-settings-a.md). The B7 settings home
 * is the family's initial member (see docs/b8-b7-settings-home.md). The
 * B8 category list shares this engine too (route {@link #ROUTE_CATEGORY}
 * with a {@code ?key=&typeId=&type=} query; see docs/b8-b8-category.md).
 * The B9 search input page shares this engine too (route
 * {@link #ROUTE_SEARCH} with a {@code ?keyword=&siteKey=&pic=&wallPic=}
 * query; see docs/b8-b9-search.md). The B10 aggregate search page
 * shares this engine too (route {@link #ROUTE_COLLECT} with a
 * {@code ?keyword=&currentSite=&siteKey=&group=&pic=&wallPic=&hrCid=&hrKey=&hrTargetCid=}
 * query, or pushed from the B9 page inside the family; see
 * docs/b8-b10-collect.md). The B11 home shell shares this engine too
 * (route {@link #ROUTE_HOME}, no parameters; see
 * docs/b8-b11-home.md). The B14 following page shares this engine too
 * (route {@link #ROUTE_FOLLOWING}, no parameters; see
 * docs/b8-b14-following.md). The B15 local-file browser shares this
 * engine too (route {@link #ROUTE_LOCAL} with a
 * {@code ?selectDir=&readMode=} query; see docs/b8-b15-local.md) as
 * does the app-branding page (route {@link #ROUTE_BRANDING}, no
 * parameters). The B16 viewing-report page shares this engine too
 * (route {@link #ROUTE_REPORT} with an optional {@code ?range=} query;
 * see docs/b8-b16-report.md). The B17 TMDB person page shares this
 * engine too (route {@link #ROUTE_PERSON} with a
 * {@code ?personId=&name=&subtitle=&profile=&department=&biography=&siteKey=&detailMode=}
 * query; see docs/b8-b17-person.md). The B18 widget browse page shares
 * this engine too (route {@link #ROUTE_WIDGETS} with a
 * {@code ?widgetId=} query; see docs/b8-b18-widget.md). The B19 plugin
 * manager page shares this engine too (route {@link #ROUTE_PLUGINS},
 * no parameters; see docs/b8-b19-plugin.md). The B20 Hk miniapp
 * manager page shares this engine too (route
 * {@link #ROUTE_HK_MANAGER}, no parameters; see docs/b8-b20-hk.md)
 * — its impl lives in the mobile source set and is registered
 * through the B20Registrar reflection indirection (plan §4.8
 * option 5), because the Hk APIs are mobile-only. The B21 lab
 * list + detail pages share this engine too (route
 * {@link #ROUTE_LAB}, no parameters; the detail page is an
 * in-family page, not a second route; see docs/b8-b21-lab.md).
 * The B22 short-drama theater grid and history list share this
 * engine too (routes {@link #ROUTE_DRAMA_THEATER} and
 * {@link #ROUTE_DRAMA_HISTORY}, no parameters, two independent
 * routes; the native ShortDramaActivity stays the entry and
 * play-stream host, see docs/b8-b22-drama.md).
 *
 * <p>Mobile only: declared in the mobile manifest. Since B8
 * delete-native phase 3 it is the launcher home (see
 * docs/b8-delete-native-plan.md §3): the launcher aliases target it,
 * it owns the startup/teardown sequence the native HomeActivity used
 * to run, and a launch intent without {@link #EXTRA_ROUTE} shows
 * {@link #ROUTE_HOME}. Every migrated screen still enters through
 * {@link #start} with an explicit route.
 *
 * <p>B8 relaunch mechanism (see docs/b8-c1-relaunch-mechanism.md): one
 * cached engine serves many routes, but Dart reads the initial route only
 * once, when the engine is created. A second C1ScreenActivity started
 * while the engine lives would otherwise show the first screen's route
 * (the G2 race), and a finishing activity's onDestroy would destroy an
 * engine a newer screen already attached to. So the foreground activity
 * asserts its route to Dart over a raw MethodChannel (Dart resets the
 * root Navigator, ignoring a repeated assertion of the same route), and
 * the engine is destroyed only when the last live C1ScreenActivity
 * finishes. Existing call sites need no changes.
 *
 * <p>B8 back stack (see docs/b8-back-stack-fix.md): the host keeps the
 * cross-screen route history ({@code sRouteHistory}) because the Dart
 * root Navigator is reset to depth 1 on every host navigation.
 * Bottom-nav switches reset the stack, cross-screen navigations push,
 * and {@link #handleRootBack()} pops it (or backgrounds on home). Dart
 * reports root-back through the existing {@code closeScreen} calls.
 */
public class C1ScreenActivity extends AppCompatActivity {

    public static final String EXTRA_ROUTE = "b8_c1_route";
    /** Literal value of the mobile {@code HomeActivity.EXTRA_NAV_POSITION} (plan §2.3, M14). */
    private static final String EXTRA_NAV_POSITION = "nav_position";
    public static final String ROUTE_ABOUT = "/about";
    public static final String ROUTE_SUBTITLE = "/subtitle";
    public static final String ROUTE_HISTORY = "/history";
    public static final String ROUTE_KEEP = "/keep";
    /** Settings family route; append "?member=home|tmdb|ai|ad|danmaku|enhance|personal|search|player". */
    public static final String ROUTE_SETTINGS = "/settings";
    /** Category list route; append "?key=&typeId=&type=&hrCid=&hrKey=&hrTargetCid=" (type = URL-encoded Class JSON). */
    public static final String ROUTE_CATEGORY = "/category";
    /** Search input page route; append "?keyword=&siteKey=&pic=&wallPic=" (all values URL-encoded). */
    public static final String ROUTE_SEARCH = "/search";
    /** Aggregate search results route; append "?keyword=&currentSite=&siteKey=&group=&pic=&wallPic=&hrCid=&hrKey=&hrTargetCid=" (all values URL-encoded). */
    public static final String ROUTE_COLLECT = "/collect";
    /** Home shell route (no parameters). */
    public static final String ROUTE_HOME = "/home";
    /** Following page route (no parameters). */
    public static final String ROUTE_FOLLOWING = "/following";
    /** "我的" page route (no parameters). */
    public static final String ROUTE_PROFILE = "/profile";
    /** Home theme library route (no parameters). */
    public static final String ROUTE_HOME_THEME = "/home-theme";
    /** Global theme library route (no parameters). */
    public static final String ROUTE_GLOBAL_THEME = "/global-theme";
    public static final String ROUTE_THEME = "/theme";
    /** Local-file browser route; append "?selectDir=&readMode=" (both URL-encoded booleans). */
    public static final String ROUTE_LOCAL = "/local";
    /** App-branding page route (no parameters). */
    public static final String ROUTE_BRANDING = "/branding";
    /** Viewing-report page route; append an optional "?range=" (a ViewingReportRange name, default ALL). */
    public static final String ROUTE_REPORT = "/report";
    /** TMDB person page route; append "?personId=&name=&subtitle=&profile=&department=&biography=&siteKey=&detailMode=" (all values URL-encoded). */
    public static final String ROUTE_PERSON = "/person";
    /** Widget browse page route; append "?widgetId=" (URL-encoded). */
    public static final String ROUTE_WIDGETS = "/widgets";
    /** Plugin manager page route (no parameters). */
    public static final String ROUTE_PLUGINS = "/plugins";
    /** Hk miniapp manager page route (no parameters). */
    public static final String ROUTE_HK_MANAGER = "/hk-manager";
    /** Lab list + detail family route (no parameters; the detail page is an in-family page). */
    public static final String ROUTE_LAB = "/lab";
    /** Short-drama theater grid route (no parameters; scheme B, see docs/b8-b22-drama.md). */
    public static final String ROUTE_DRAMA_THEATER = "/drama-theater";
    /** Short-drama history list route (no parameters; scheme B, see docs/b8-b22-drama.md). */
    public static final String ROUTE_DRAMA_HISTORY = "/drama-history";

    private static final String TAG = "C1ScreenActivity";
    private static final String TAG_FLUTTER_FRAGMENT = "b8_c1_flutter_fragment";
    private static final String ENGINE_ID = "b8_c1_engine";

    /**
     * B8 relaunch mechanism: a raw MethodChannel (no Pigeon contract —
     * the C1 contract is frozen and this is a host-to-Dart push, not a
     * request/response call) over which the foreground activity tells
     * Dart which route to show. The Dart handler lives in
     * flutter_module/lib/main.dart and resets the root Navigator.
     */
    private static final String RELAUNCH_CHANNEL = "com.github.maoyingshi.osc.tv/c1_relaunch";
    private static final String RELAUNCH_METHOD_SHOW_ROUTE = "showRoute";

    /**
     * Global UI configuration channel: Dart pulls the liquid-glass
     * parameters (Setting) and the current theme colors
     * (ThemeController) over this raw channel so every Flutter screen
     * shares them. Before this existed only the home screen received
     * the glass parameters (in its B11 snapshot) and the Flutter theme
     * was a hard-coded seed color, so the glass switch governed one
     * screen and the theme-color editor changed nothing in Flutter.
     */
    private static final String UI_CONFIG_CHANNEL = "com.github.maoyingshi.osc.tv/ui_config";

    /**
     * B8 relaunch mechanism: live C1ScreenActivity instances. The cached
     * engine is destroyed only when the last one finishes (see
     * onDestroy): in start-then-finish navigation the new Activity is
     * created before the old one is destroyed, so destroying the engine
     * in the old Activity's onDestroy would kill the new screen. Weak
     * keys so a missed remove() can never leak an Activity; removal in
     * onDestroy is still explicit. Touched only on the main thread.
     */
    private static final Set<C1ScreenActivity> sLiveActivities =
            Collections.newSetFromMap(new WeakHashMap<>());

    /**
     * B8 relaunch mechanism: the route last asserted to Dart — the
     * creation route of the current engine, or the last route sent via
     * {@link #assertRouteIfNeeded()}. Null when no engine exists.
     */
    private static String sAssertedRoute;

    /**
     * B8 relaunch mechanism: ownership token of the Activity that last
     * asserted the route. A new Activity instance re-asserts even for
     * the same route string (rotation), and Dart ignores the repeat;
     * without the token, a buried Activity returning to the foreground
     * could not tell that a newer screen redirected Dart elsewhere.
     */
    private static Object sRouteOwnerToken;

    /**
     * B8 back stack (see docs/b8-back-stack-fix.md): the cross-screen
     * route history, oldest first, top = current screen. Route strings
     * only — Dart-internal member navigation (settings family) is
     * invisible to the host and owned by the family shell. Touched
     * only on the main thread (navigation and back both run there).
     * Seeded in onCreate, recorded in onNewIntent / handleAction,
     * cleared with the engine in the onDestroy teardown.
     */
    private static final List<String> sRouteHistory = new ArrayList<>();

    /**
     * B8 back stack: intent extra marking a navigation as a bottom-nav
     * switch (history reset) rather than a push. Set only by
     * {@link #startSwitch(Activity, String)}; every other arrival
     * pushes. Not part of the route string, so it never reaches Dart.
     */
    private static final String EXTRA_HISTORY_SWITCH = "b8_c1_history_switch";

    /**
     * B8 delete-native phase 3 (M1): the config load sequence runs once
     * per process, however many C1 screens are created.
     */
    private static final AtomicBoolean sConfigLoadStarted = new AtomicBoolean(false);

    /**
     * B8 crash fix (docs/b8-crash-singletop-fix.md, root cause B):
     * completion state for the once-per-process config load above. Set
     * by {@link #markConfigLoadDone()} from every path that ends the
     * load (the VodConfig callback's success/noConfig/error branches,
     * the crash-restart branch, and the already-loaded D3 branch), so
     * a waiter can never hang on a load that will never call back.
     * Reset with {@link #sConfigLoadStarted} in the onDestroy teardown.
     */
    private static final AtomicBoolean sConfigLoadDone = new AtomicBoolean(false);

    /**
     * B8 crash fix (root cause B): actions waiting for the config load
     * (see {@link #runAfterConfigLoad(Runnable)}). Guarded by its own
     * monitor: the VodConfig callback may fire off the main thread
     * (VodConfig.finishSuccess/finishFailure invoke the callback
     * directly), while waiters register from Pigeon calls on the main
     * thread. Cleared with the completion marker in the teardown.
     */
    private static final List<Runnable> sConfigLoadWaiters = new ArrayList<>();

    private FlutterFragment flutterFragment;

    /** This Activity's route (from {@link #EXTRA_ROUTE}, default {@link #ROUTE_HOME}). */
    private String mRoute;

    /** Per-instance ownership token for the route assertion (see {@link #assertRouteIfNeeded()}). */
    private final Object mRouteToken = new Object();

    /** B19 plugin manager impl, kept so the directory-picker result can reach it. */
    private B19HostApiImpl b19Impl;

    /**
     * B8 local-source crash fix (singleTop): one-shot hand-off for a
     * B15 local-browser pick.
     *
     * <p>The B15 page is a C1 route. When the browser is pushed via
     * onNewIntent onto the caller's own (task-root) C1 instance there
     * is no separate picker activity to finish, so B15HostApiImpl
     * delivers the picked Uri here instead of setResult + finish
     * (which would empty the task and drop the user to the launcher —
     * docs/b8-crash-singletop-fix.md, root cause A). Every C1-hosted
     * browser launch registers its handler first, so a pick always
     * finds the current flow's handler; take() clears the slot, so a
     * backed-out pick can never fire a stale handler.
     */
    public interface LocalBrowserPickHandler {
        void onLocalBrowserPick(Uri uri);
    }

    private static LocalBrowserPickHandler sLocalBrowserPickHandler;

    public static void setLocalBrowserPickHandler(LocalBrowserPickHandler handler) {
        sLocalBrowserPickHandler = handler;
    }

    public static LocalBrowserPickHandler takeLocalBrowserPickHandler() {
        LocalBrowserPickHandler handler = sLocalBrowserPickHandler;
        sLocalBrowserPickHandler = null;
        return handler;
    }

    /** Clears a previously registered handler, but only if it is still the one in the slot. */
    public static void clearLocalBrowserPickHandler(LocalBrowserPickHandler handler) {
        if (handler != null && sLocalBrowserPickHandler == handler) sLocalBrowserPickHandler = null;
    }

    /**
     * B8 B19: launches the directory picker for the plugin manager
     * page. The B15 browser is a C1 route pushed onto this instance
     * (singleTop), so the pick comes back through the one-shot
     * handler above, not through an ActivityResultLauncher (whose
     * result would never arrive for a self-launch); the handler
     * forwards it to the B19 impl, which imports the picked
     * directory on its worker. Only the B19 page uses it.
     */
    public void launchPluginDirectoryPicker() {
        setLocalBrowserPickHandler(uri -> {
            if (b19Impl != null) {
                b19Impl.onDirectoryPicked(new ActivityResult(Activity.RESULT_OK,
                        new Intent().setData(uri)));
            }
        });
        startActivity(FlutterNav.localBrowserIntent(true));
    }

    /**
     * B8 B21: launches the directory picker for the lab page's
     * local-source scan. Same shape as launchPluginDirectoryPicker
     * above: the pick comes back through the one-shot handler, which
     * forwards it to the B21 impl bound to this engine, which runs
     * the background scan. Only the B21 page uses it.
     */
    public void launchLabLocalSourceDir() {
        setLocalBrowserPickHandler(uri -> {
            FlutterEngine cached = FlutterEngineCache.getInstance().get(ENGINE_ID);
            if (cached != null) {
                B21HostApiImpl.onLocalSourceDirPicked(cached.getDartExecutor(),
                        new ActivityResult(Activity.RESULT_OK, new Intent().setData(uri)));
            }
        });
        startActivity(FlutterNav.localBrowserIntent(true));
    }

    /** Launches a C1/C2/B2 screen; callers check the matching flag first. */
    public static void start(Activity activity, String route) {
        Intent intent = new Intent(activity, C1ScreenActivity.class);
        intent.putExtra(EXTRA_ROUTE, route);
        activity.startActivity(intent);
    }

    /**
     * B8 back stack: launches a C1 route as a bottom-nav switch. The
     * route is identical to {@link #start(Activity, String)}; only the
     * history recording differs (onNewIntent resets the stack instead
     * of pushing). Used by {@link FlutterNav#openHomeAt} and
     * {@link FlutterNav#goHome} — the switch entry points.
     *
     * <p>A switch also clears the activity stack of buried C1
     * instances: the route history becomes a single entry, so the
     * activity stack must match. A buried C1 revealed later renders
     * blank — its FlutterView produces no further frame once a newer
     * C1 attached to the shared engine (observed twice on the
     * short-drama goHome + back path, run 98). Start-then-finish:
     * the new instance is added to {@code sLiveActivities} in
     * {@code onCreate} before the old ones are destroyed, so the
     * engine-teardown guard in {@code onDestroy} (G2) still holds.
     * The caller survives: a C1 caller gets {@code onNewIntent} via
     * singleTop instead of a new instance.
     */
    public static void startSwitch(Activity activity, String route) {
        Intent intent = new Intent(activity, C1ScreenActivity.class);
        intent.putExtra(EXTRA_ROUTE, route);
        intent.putExtra(EXTRA_HISTORY_SWITCH, true);
        activity.startActivity(intent);
        for (C1ScreenActivity other : new ArrayList<>(sLiveActivities)) {
            if (other != activity) other.finish();
        }
    }

    /**
     * B8 back stack: records a switch — the stack becomes the single
     * entry, mirroring native {@code FragmentStateManager.change()}
     * (bottom-nav switches never built history).
     */
    /**
     * B8 back stack: the history form of a route. Settings-family
     * member routes ({@code /settings?member=X}) collapse to the
     * family root: members are Dart-internal (H2), so a root back
     * must never assert a member route — doing so resurrects that
     * member page (e.g. TMDB) when the user backs out of the
     * settings home after a direct member entry. Forward assertions
     * keep using the full route; only the back history normalizes.
     */
    private static String historyRoute(String route) {
        if (route != null && route.startsWith(ROUTE_SETTINGS + "?")) {
            return ROUTE_SETTINGS;
        }
        return route;
    }

    private static void recordSwitch(String route) {
        sRouteHistory.clear();
        sRouteHistory.add(historyRoute(route));
    }

    /**
     * B8 back stack: records a push, de-duplicated against the top so
     * a repeated navigation to the route already showing never stacks
     * a duplicate entry (a pop target then always differs from the
     * popped route string — see {@link #assertRouteForced()}).
     */
    private static void recordPush(String route) {
        String entry = historyRoute(route);
        int size = sRouteHistory.size();
        if (size > 0 && sRouteHistory.get(size - 1).equals(entry)) return;
        sRouteHistory.add(entry);
    }

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        // B8 delete-native phase 3 (M10): the manifest declares
        // Theme.Splash; switch to the app theme before super.onCreate(),
        // exactly like the native home activity did.
        setTheme(R.style.Theme_App);
        // Edge-to-edge, like the native mobile BaseActivity: without it
        // the Flutter content stops below the status bar and the bar
        // area shows the static windowBackground (near-white in the
        // light table) as a strip that matches neither the themed
        // page background nor the home wallpaper. With it, every
        // Flutter page paints under the transparent bars itself
        // (AppBar/SafeArea already consume the insets; the shell
        // glass bar already adds MediaQuery.padding.bottom), and
        // Dart sets the bar icon brightness per page background
        // (ui_style.dart systemOverlayStyle, home wallpaper in
        // b11_home_page.dart).
        EdgeToEdge.enable(this, SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT));
        ThemeController.markEdgeToEdge(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
        mRoute = getIntent().getStringExtra(EXTRA_ROUTE);
        if (mRoute == null) mRoute = ROUTE_HOME;
        // VodPlus 默认首页接管：官方首页路由且未带跳过标记时，整页打开模块 home。
        // 模块未加载完成（冷启动竞态）或打开失败一律回落官方首页，不循环跳转。
        if (ROUTE_HOME.equals(mRoute) && !getIntent().getBooleanExtra("vp_skip_home", false)) {
            try {
                com.github.maoyingshi.osc.tv.vodplus.VpStore.Record home =
                        com.github.maoyingshi.osc.tv.vodplus.VpRuntime.get().defaultHomeRecord();
                if (home != null) {
                    com.github.maoyingshi.osc.tv.vodplus.VpRuntime.Loaded loaded =
                            com.github.maoyingshi.osc.tv.vodplus.VpRuntime.get().loaded(home.id);
                    if (loaded != null && loaded.entry != null) {
                        com.github.maoyingshi.osc.tv.vodplus.VpPageActivity.startHome(
                                this, home.id, home.manifest.homeRoute);
                        finish();
                        return;
                    }
                    // 默认首页插件损坏/未加载：计数（连续失败自动解除接管），
                    // 本次直接落官方首页，不 finish 留死路、不必清数据。
                    com.github.maoyingshi.osc.tv.vodplus.VpRuntime.get().noteHomeFailure(
                            home.id, loaded != null && loaded.error != null
                                    ? loaded.error : "模块未加载");
                }
            } catch (Throwable ignored) {}
        }
        // B8 relaunch: remember whether the engine already existed
        // before ensureFlutterEngine() runs; a reused engine is already
        // showing another route and must be redirected below.
        boolean engineReused = FlutterEngineCache.getInstance().get(ENGINE_ID) != null;
        // B8 back stack: seed the route history with this creation's
        // route when it is empty (fresh engine / first entry). A
        // reused engine means a live C1 screen already owns the
        // history — a stacked instance must not clobber it; its route
        // is asserted, not recorded, and back on it finishes (see
        // handleRootBack) to reveal the screen underneath.
        if (sRouteHistory.isEmpty()) {
            recordSwitch(mRoute);
        }
        // Before super.onCreate(): the FragmentManager restores the
        // FlutterFragment during super.onCreate() after process death, and
        // the fragment looks the cached engine up by ID at that point.
        ensureFlutterEngine();
        super.onCreate(savedInstanceState);
        sLiveActivities.add(this);
        // B8 delete-native phase 3 (plan §2.1): this Activity is the
        // launcher home now, so it owns the startup sequence the native
        // HomeActivity used to run (M1/M3/M4/M5/M6/M7/M8), in the same
        // order. The config load is once-guarded; the scheduler calls
        // are idempotent; the warm-up is once-per-process internally.
        warmUpHk();
        PermissionUtil.requestFile(this, allGranted -> PermissionUtil.requestNotify(this));
        FollowingScheduler.ensurePeriodic(this);
        FollowingScheduler.enqueueDueNow(this);
        initConfig();
        EventBus.getDefault().register(this);
        if (savedInstanceState == null && getIntent().hasExtra(EXTRA_NAV_POSITION)) {
            checkAction(getIntent());
        }
        if (engineReused) {
            // Early hint: tell Dart to switch routes before the
            // fragment's first frame if possible. Deliberately
            // unrecorded — onPostResume() performs the recorded
            // assertion, so a message lost while Dart was still
            // starting is sent again there (Dart ignores the repeat).
            sendRouteToDart(mRoute);
        }
        // B8 host rebind (see docs/b8-host-rebind-fix.md): on a reused
        // engine the impls registered at engine creation still hold the
        // first Activity instance. Rebind all of them to this live
        // instance so native dialogs and pickers keep working after
        // navigation or rotation. On a fresh engine
        // ensureFlutterEngine() already registered everything above,
        // so this runs only when the engine was reused.
        if (engineReused) {
            FlutterEngine cached = FlutterEngineCache.getInstance().get(ENGINE_ID);
            if (cached != null) registerHostApis(cached.getDartExecutor());
        }
        setContentView(R.layout.activity_b8_c1);
        FragmentManager fragmentManager = getSupportFragmentManager();
        flutterFragment = (FlutterFragment) fragmentManager.findFragmentByTag(TAG_FLUTTER_FRAGMENT);
        if (flutterFragment == null) {
            flutterFragment = FlutterFragment.withCachedEngine(ENGINE_ID)
                    .shouldAutomaticallyHandleOnBackPressed(true)
                    .build();
            fragmentManager.beginTransaction()
                    .add(R.id.fragment_container, flutterFragment, TAG_FLUTTER_FRAGMENT)
                    .commit();
        }
    }

    // ------------------------------------------------------------------
    // B8 delete-native phase 3: home lifecycle moved from the native
    // HomeActivity (docs/b8-delete-native-plan.md §2). The code below
    // mirrors HomeActivity's onCreate/initView/initConfig/handlers,
    // minus the native navigation (setNavigation, fragment switching),
    // the glass nav and the WebHome chrome, which die with the native
    // UI. The StateEvent posts are gone too (VodFragment was the only
    // subscriber); the Flutter screens re-fetch snapshots on resume.
    // ------------------------------------------------------------------

    /**
     * M7: Hk miniapp startup warm-up. HkWarmup is a mobile-only class,
     * so it is reached by FQCN-string reflection (B20 precedent); on
     * leanback this is a silent no-op. Failures are swallowed: the
     * warm-up must never block startup.
     */
    private void warmUpHk() {
        try {
            Class<?> warmup = Class.forName("com.github.maoyingshi.osc.tv.api.hk.HkWarmup");
            warmup.getMethod("warmUpOnStartup").invoke(null);
        } catch (ClassNotFoundException ignored) {
            // Leanback build: no Hk warm-up.
        } catch (Throwable e) {
            Log.w(TAG, "HkWarmup failed", e);
        }
    }

    /**
     * B8 crash fix (root cause B): true while the process's one config
     * load has started but not completed. Callers combine this with
     * their own "no data yet" check before waiting: when no load is
     * running, or the load already ended, there is nothing to wait for.
     */
    public static boolean isConfigLoadPending() {
        return sConfigLoadStarted.get() && !sConfigLoadDone.get();
    }

    /**
     * B8 crash fix (root cause B): runs {@code action} once the
     * process's one config load completes (success, noConfig or error
     * all count — the load is over either way). Runs it immediately
     * when the load already completed. The action may run on the
     * callback's thread, so a caller that needs the main thread must
     * hop back itself. Thread-safe: registration and completion share
     * the waiter monitor, so no waiter is ever lost between the
     * {@link #isConfigLoadPending()} check and registration.
     */
    public static void runAfterConfigLoad(Runnable action) {
        boolean done;
        synchronized (sConfigLoadWaiters) {
            done = sConfigLoadDone.get();
            if (!done) sConfigLoadWaiters.add(action);
        }
        if (done) action.run();
    }

    /**
     * B8 crash fix (root cause B): marks the config load complete and
     * drains the queued waiters. Idempotent: only the first call drains
     * (the VodConfig callback branches are terminal, but a second call
     * must never re-run a waiter).
     */
    private static void markConfigLoadDone() {
        List<Runnable> waiters;
        synchronized (sConfigLoadWaiters) {
            if (!sConfigLoadDone.compareAndSet(false, true)) return;
            waiters = new ArrayList<>(sConfigLoadWaiters);
            sConfigLoadWaiters.clear();
        }
        for (Runnable waiter : waiters) waiter.run();
    }

    /** M1 + M8: config load, gated by the crash-recovery decision. */
    private void initConfig() {
        PreviousProcessCrashRecovery.checkBeforeConfig(this, this::loadConfig);
    }

    /**
     * M1: the config load sequence (VodConfig + LiveConfig + WallConfig),
     * run once per process. The crash-restart branch mirrors HomeActivity:
     * the pending intent is handled and no load runs.
     */
    private void loadConfig() {
        if (CrashRestartMode.consume()) {
            // Crash restart: no load runs in this process (HomeActivity
            // semantics — it loaded once per process). Mark the guard so
            // a later C1 creation cannot load either; the one-shot flag
            // ("skip_config_once") means the process's one load. Mark
            // completion too: no callback will ever fire, so a waiter
            // must not hang on this branch.
            sConfigLoadStarted.set(true);
            markConfigLoadDone();
            checkAction(getIntent());
            return;
        }
        // Once guard (plan §2.1): rotation no longer recreates this
        // Activity (orientation configChanges), and the guard covers
        // every other re-entry. A lost compareAndSet means another
        // creation owns the load; its completion path marks done.
        if (!sConfigLoadStarted.compareAndSet(false, true)) {
            return;
        }
        // Auxiliary D3 predicate: skip when both configs already hold
        // data (loaded through another entry in this process); the
        // VodConfig predicate is the same one VodConfig.isLoaded() uses
        // (getSites() is null-safe). No load runs here either, so mark
        // completion — otherwise a later waiter would hang on a load
        // that never started.
        if (!VodConfig.get().getSites().isEmpty() && LiveConfig.hasLoadedLives()) {
            markConfigLoadDone();
            return;
        }
        VodConfig.get().config(Config.vod()).load(getCallback());
        LiveConfig.get().init().load();
        WallConfig.get().init();
    }

    /** M1: load callback — pending-intent handling + error toast only. */
    private Callback getCallback() {
        return new Callback() {
            @Override
            public void success() {
                markConfigLoadDone();
                checkAction(getIntent());
            }

            @Override
            public void noConfig() {
                markConfigLoadDone();
                checkAction(getIntent());
            }

            @Override
            public void error(String msg) {
                markConfigLoadDone();
                checkAction(getIntent());
                Notify.show(msg);
            }
        };
    }

    /** M5 + M8: intent handling, gated by the crash-recovery decision. */
    private void checkAction(Intent intent) {
        PreviousProcessCrashRecovery.checkBeforeConfig(this, () -> handleAction(intent));
    }

    /**
     * M5: the four intent inputs, moved from HomeActivity.handleAction.
     * nav_position maps to a C1 route (M14, FlutterNav) and is asserted
     * to Dart; SEND/VIEW push video; ACTION_SEARCH opens the Flutter
     * search page (FlutterNav.openSearch never finishes the caller).
     */
    private void handleAction(Intent intent) {
        if (intent.hasExtra(EXTRA_NAV_POSITION)) {
            mRoute = FlutterNav.homeRouteForPosition(intent.getIntExtra(EXTRA_NAV_POSITION, 0));
            intent.removeExtra(EXTRA_NAV_POSITION);
            // B8 back stack: a nav_position entry is a bottom-nav
            // switch (same destination set as FlutterNav.openHomeAt).
            recordSwitch(mRoute);
            assertRouteIfNeeded();
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            FlutterNav.pushVideo(this, intent.getStringExtra(Intent.EXTRA_TEXT));
        } else if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            PermissionUtil.requestFile(this, allGranted -> checkType(intent));
        } else if (Intent.ACTION_SEARCH.equals(intent.getAction())) {
            String keyword = intent.getStringExtra(SearchManager.QUERY);
            if (!TextUtils.isEmpty(keyword)) FlutterNav.openSearch(this, keyword);
        }
    }

    /** M5: VIEW data routing, moved verbatim from HomeActivity.checkType. */
    private void checkType(Intent intent) {
        if ("text/plain".equals(intent.getType()) || UrlUtil.path(intent.getData()).endsWith(".m3u")) {
            loadLive("file:/" + FileChooser.getPathFromUri(intent.getData()));
        } else {
            FlutterNav.pushVideo(this, intent.getData().toString());
        }
    }

    /** M5: .m3u/file live entry, moved verbatim from HomeActivity.loadLive. */
    private void loadLive(String url) {
        LiveConfig.load(Config.find(url, 1), new Callback() {
            @Override
            public void success() {
                openLive();
            }
        });
    }

    /** M5: opens live TV (FlutterNav reflection; LiveActivity is flavor-parallel). */
    private void openLive() {
        FlutterNav.startLive(this);
    }

    /**
     * M6: only the foreground C1 screen handles bus events. Stacked C1
     * screens (the scheme-B stack) are all registered, so an ungated
     * handler would push video / open search twice; the route-assertion
     * owner token identifies the foreground Activity (see
     * {@link #assertRouteIfNeeded()}).
     */
    private boolean isForegroundC1() {
        return sRouteOwnerToken == mRouteToken;
    }

    /**
     * M6: ConfigEvent, moved from HomeActivity. Only the BOOT branch
     * survives: VOD/COMMON only refreshed the native navigation (the
     * Flutter screens re-fetch their snapshots on resume); BOOT opens
     * live TV on mobile boot-to-live.
     */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onConfigEvent(ConfigEvent event) {
        if (!isForegroundC1()) return;
        if (event.type() == ConfigEvent.Type.BOOT) {
            FlutterNav.startLive(this);
        }
    }

    /**
     * M6: ServerEvent, moved from HomeActivity. PUSH pushes video;
     * SEARCH opens the Flutter search page.
     */
    @Subscribe(threadMode = ThreadMode.MAIN)
    public void onServerEvent(ServerEvent event) {
        if (!isForegroundC1()) return;
        if (event.type() == ServerEvent.Type.PUSH) FlutterNav.pushVideo(this, event.text());
        if (event.type() == ServerEvent.Type.SEARCH) FlutterNav.openSearch(this, event.text());
    }

    // ------------------------------------------------------------------
    // User home themes (import / export)
    //
    // Imported theme files (.lzt / .rfwtxt RFW text) live in
    // files/home_themes/<id>.rfwtxt with ids "user-<md5-10>". Dart
    // lists, reads and deletes them through the ui_config channel;
    // export writes the source to a user-picked document.
    // ------------------------------------------------------------------

    private static final int REQUEST_EXPORT_THEME = 26026;
    private static final int MAX_THEME_BYTES = 512 * 1024;
    private MethodChannel.Result pendingThemeExport;
    private String pendingThemeExportText;
    private byte[] pendingThemeExportBytes;

    private File userThemeDir() {
        File dir = new File(getFilesDir(), "home_themes");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private File themeFontDir() {
        File dir = new File(getFilesDir(), "theme_fonts");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    /**
     * Dominant colours of an image file for the editor's吸色： the
     * bitmap is downsampled, sampled on a grid, quantized to
     * 4-bit-per-channel buckets and returned as up to 8 hex colours
     * ordered by coverage. Empty when the file is not an image.
     */
    private List<String> imageDominantColors(File file) {
        List<String> out = new ArrayList<>();
        Bitmap bitmap = null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return out;
            BitmapFactory.Options options = new BitmapFactory.Options();
            int sample = 1;
            while (bounds.outWidth / sample > 256 || bounds.outHeight / sample > 256) sample *= 2;
            options.inSampleSize = sample;
            bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            if (bitmap == null) return out;
            java.util.Map<Integer, long[]> buckets = new HashMap<>();
            int stepX = Math.max(1, bitmap.getWidth() / 64);
            int stepY = Math.max(1, bitmap.getHeight() / 64);
            for (int y = 0; y < bitmap.getHeight(); y += stepY) {
                for (int x = 0; x < bitmap.getWidth(); x += stepX) {
                    int pixel = bitmap.getPixel(x, y);
                    if (android.graphics.Color.alpha(pixel) < 128) continue;
                    int r = android.graphics.Color.red(pixel);
                    int g = android.graphics.Color.green(pixel);
                    int b = android.graphics.Color.blue(pixel);
                    int key = ((r >> 4) << 8) | ((g >> 4) << 4) | (b >> 4);
                    long[] bucket = buckets.get(key);
                    if (bucket == null) {
                        bucket = new long[4];
                        buckets.put(key, bucket);
                    }
                    bucket[0]++;
                    bucket[1] += r;
                    bucket[2] += g;
                    bucket[3] += b;
                }
            }
            List<long[]> sorted = new ArrayList<>(buckets.values());
            Collections.sort(sorted, (a, b) -> Long.compare(b[0], a[0]));
            for (long[] bucket : sorted) {
                if (out.size() >= 8) break;
                long count = Math.max(1, bucket[0]);
                out.add(String.format(Locale.US, "#%02x%02x%02x",
                        (int) (bucket[1] / count), (int) (bucket[2] / count),
                        (int) (bucket[3] / count)));
            }
        } catch (Throwable ignored) {
            // Not an image / unreadable: the editor toasts.
        } finally {
            if (bitmap != null) bitmap.recycle();
        }
        return out;
    }

    /**
     * Stores picked font bytes under theme_fonts/userfont-<md5>.ttf
     * and returns {family, name}; the family is content-addressed,
     * so re-importing the same font (or importing an exported
     * theme carrying it) lands on the same file. Null when the
     * bytes are not a TTF/OTF/TTC font.
     */
    private Map<String, Object> storeThemeFont(byte[] bytes, String displayName) throws Exception {
        if (bytes == null || bytes.length < 4 || bytes.length > 32 * 1024 * 1024) return null;
        String magic = new String(bytes, 0, 4, StandardCharsets.ISO_8859_1);
        boolean known = magic.equals("\u0000\u0001\u0000\u0000") || magic.equals("OTTO")
                || magic.equals("ttcf") || magic.equals("true") || magic.equals("typ1");
        if (!known) return null;
        // Magic bytes alone accept truncated/corrupt fonts that
        // FontLoader then silently fails to register; verify the
        // platform can actually parse it before storing.
        File probe = File.createTempFile("theme-font-probe", ".ttf", themeFontDir());
        try (OutputStream out = new FileOutputStream(probe)) {
            out.write(bytes);
        }
        try {
            android.graphics.Typeface typeface =
                    android.graphics.Typeface.createFromFile(probe);
            if (typeface == null
                    || typeface.equals(android.graphics.Typeface.DEFAULT)) {
                return null;
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            probe.delete();
        }
        MessageDigest digest = MessageDigest.getInstance("MD5");
        byte[] hash = digest.digest(bytes);
        StringBuilder hex = new StringBuilder();
        for (byte value : hash) hex.append(String.format(Locale.US, "%02x", value));
        String family = "userfont-" + hex.substring(0, 12);
        File target = new File(themeFontDir(), family + ".ttf");
        if (!target.exists()) {
            try (OutputStream out = new FileOutputStream(target)) {
                out.write(bytes);
            }
        }
        Map<String, Object> map = new HashMap<>();
        map.put("family", family);
        map.put("name", displayName == null || displayName.isEmpty() ? family : displayName);
        return map;
    }

    private byte[] readAllBytes(File file) throws Exception {
        try (InputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int len;
            while ((len = in.read(buf)) != -1) out.write(buf, 0, len);
            return out.toByteArray();
        }
    }

    private static String readThemeFile(File file) {
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int len;
            while ((len = in.read(buf)) != -1) {
                out.write(buf, 0, len);
                if (out.size() > MAX_THEME_BYTES + 65536) break;
            }
            return out.toString("UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    /// Display name of a theme source: the leecat meta name when
    /// present, else the leading comment line, else [fallback].
    private static String themeDisplayName(String text, String fallback) {
        if (text != null) {
            try {
                int nl = text.indexOf('\n');
                String first = (nl >= 0 ? text.substring(0, nl) : text).trim();
                if (first.contains("leecat-theme:") && first.contains("{")) {
                    String name = new JSONObject(first.substring(first.indexOf('{'))).optString("name", "");
                    if (!name.isEmpty()) return name;
                }
                if (first.startsWith("//")) {
                    String name = first.substring(2).trim();
                    if (name.length() > 40) name = name.substring(0, 40);
                    if (!name.isEmpty()) return name;
                }
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }

    /// The leecat meta JSON object text ("" when the theme has none).
    private static String themeMetaJson(String text) {
        if (text != null) {
            try {
                int nl = text.indexOf('\n');
                String first = (nl >= 0 ? text.substring(0, nl) : text).trim();
                if (first.contains("leecat-theme:") && first.contains("{")) {
                    return first.substring(first.indexOf('{'));
                }
            } catch (Exception ignored) {
            }
        }
        return "";
    }

    /// Name for the settings rows (B7) when the selection is an
    /// imported theme; null when the file is gone.
    public static String userThemeDisplayName(Context context, String id) {
        if (id == null || !id.startsWith("user-")) return null;
        File file = new File(new File(context.getFilesDir(), "home_themes"), id + ".rfwtxt");
        if (!file.exists()) return null;
        return themeDisplayName(readThemeFile(file), "我的主题");
    }

    private Map<String, Object> storeUserTheme(String text) throws Exception {
        if (text == null || text.length() > MAX_THEME_BYTES || !text.contains("widget root")) {
            throw new IllegalArgumentException("所选内容不是有效的首页主题（需为 .lzt / .rfwtxt 主题源码）");
        }
        byte[] digest = MessageDigest.getInstance("MD5").digest(text.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02x", b));
        String id = "user-" + sb.substring(0, 10);
        File target = new File(userThemeDir(), id + ".rfwtxt");
        if (!target.exists()) {
            try (OutputStream out = new FileOutputStream(target)) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            }
        }
        Map<String, Object> map = new HashMap<>();
        map.put("id", id);
        map.put("name", themeDisplayName(text, "我的主题"));
        map.put("meta", themeMetaJson(text));
        return map;
    }

    private List<Map<String, Object>> listUserThemeMaps() {
        List<Map<String, Object>> out = new ArrayList<>();
        File[] files = userThemeDir().listFiles((d, n) -> n.endsWith(".rfwtxt"));
        if (files == null) return out;
        java.util.Arrays.sort(files, (a, b) -> a.getName().compareTo(b.getName()));
        for (File file : files) {
            String text = readThemeFile(file);
            if (text == null) continue;
            Map<String, Object> map = new HashMap<>();
            map.put("id", file.getName().substring(0, file.getName().length() - ".rfwtxt".length()));
            map.put("name", themeDisplayName(text, "我的主题"));
            map.put("meta", themeMetaJson(text));
            out.add(map);
        }
        return out;
    }

    private String readPickedThemeText(String path) {
        try {
            InputStream in = path.startsWith("content://")
                    ? getContentResolver().openInputStream(Uri.parse(path))
                    : new FileInputStream(new File(path));
            if (in == null) return null;
            try (InputStream input = in) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int len;
                while ((len = input.read(buf)) != -1) {
                    out.write(buf, 0, len);
                    if (out.size() > MAX_THEME_BYTES + 65536) break;
                }
                return out.toString("UTF-8");
            }
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // Batch theme import / export (.zip)
    //
    // Export zips the given files here (java.util.zip; this module
    // has no archive dependency on the Dart side) and saves the .zip
    // through the same CREATE_DOCUMENT dialog as a single export.
    // Import unpacks a picked .zip here and hands the entries back
    // to Dart, which imports each through the same
    // importUserThemeText path as a single file (same validation and
    // md5 dedup). The two sides share the one pending-export slot:
    // exactly one of the text / bytes fields is set per export.
    // ------------------------------------------------------------------

    private static final int MAX_THEME_ZIP_ENTRIES = 50;
    private static final int MAX_THEME_ZIP_BYTES = 64 * 1024 * 1024;
    // Per-entry caps by kind: RFW sources stay at the theme-source
    // limit; a theme JSON may carry a legacy base64-embedded font
    // (exports before fonts became their own entry), and a font
    // entry may be a full Chinese font. The total uncompressed cap
    // bounds memory regardless of entry mix.
    private static final int MAX_THEME_JSON_BYTES = 48 * 1024 * 1024;
    private static final int MAX_THEME_FONT_BYTES = 32 * 1024 * 1024;
    private static final long MAX_THEME_ZIP_UNCOMPRESSED = 96L * 1024 * 1024;

    private List<Map<String, Object>> readThemeZipEntries(String path) throws Exception {
        InputStream in = path.startsWith("content://")
                ? getContentResolver().openInputStream(Uri.parse(path))
                : new FileInputStream(new File(path));
        if (in == null) throw new IllegalArgumentException("无法读取所选文件");
        byte[] zipBytes;
        try (InputStream input = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int len;
            while ((len = input.read(buf)) != -1) {
                out.write(buf, 0, len);
                if (out.size() > MAX_THEME_ZIP_BYTES) {
                    throw new IllegalArgumentException("主题包太大（超过 64MB）");
                }
            }
            zipBytes = out.toByteArray();
        }
        if (zipBytes.length < 2 || zipBytes[0] != 'P' || zipBytes[1] != 'K') {
            throw new IllegalArgumentException("所选文件不是有效的主题包（.zip）");
        }
        List<Map<String, Object>> entries = new ArrayList<>();
        long totalUncompressed = 0;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String name = entry.getName();
                if (entry.isDirectory() || name == null || name.endsWith("/")) continue;
                int slash = name.lastIndexOf('/');
                String base = slash >= 0 ? name.substring(slash + 1) : name;
                if (base.isEmpty() || base.startsWith(".") || name.startsWith("__MACOSX/")) continue;
                if (entries.size() >= MAX_THEME_ZIP_ENTRIES) {
                    throw new IllegalArgumentException("主题包里文件太多（一次最多 50 个）");
                }
                Map<String, Object> map = new HashMap<>();
                map.put("name", base);
                String lower = base.toLowerCase(Locale.ROOT);
                boolean fontEntry = lower.endsWith(".ttf")
                        || lower.endsWith(".otf") || lower.endsWith(".ttc");
                int entryLimit = fontEntry ? MAX_THEME_FONT_BYTES
                        : lower.endsWith(".json") ? MAX_THEME_JSON_BYTES
                        : MAX_THEME_BYTES + 65536;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int len;
                boolean tooBig = false;
                while ((len = zip.read(buf)) != -1) {
                    out.write(buf, 0, len);
                    totalUncompressed += len;
                    if (totalUncompressed > MAX_THEME_ZIP_UNCOMPRESSED) {
                        throw new IllegalArgumentException("主题包解压后太大");
                    }
                    if (out.size() > entryLimit) {
                        tooBig = true;
                        // Drain the rest so the next entry reads
                        // cleanly, still counting toward the total.
                        while ((len = zip.read(buf)) != -1) {
                            totalUncompressed += len;
                            if (totalUncompressed > MAX_THEME_ZIP_UNCOMPRESSED) {
                                throw new IllegalArgumentException("主题包解压后太大");
                            }
                        }
                        break;
                    }
                }
                if (tooBig) {
                    map.put("error", fontEntry ? "字体文件过大（超过 32MB）"
                            : lower.endsWith(".json") ? "文件过大（超过 48MB）"
                            : "文件过大（超过 512KB）");
                } else if (fontEntry) {
                    map.put("fontData", Base64.encodeToString(
                            out.toByteArray(), Base64.NO_WRAP));
                } else {
                    map.put("text", out.toString("UTF-8"));
                }
                entries.add(map);
            }
        }
        return entries;
    }

    private byte[] buildThemeZip(List<?> files) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Object item : files) {
                if (!(item instanceof Map)) continue;
                Map<?, ?> file = (Map<?, ?>) item;
                ZipEntry entry = new ZipEntry(String.valueOf(file.get("name")));
                entry.setTime(System.currentTimeMillis());
                zip.putNextEntry(entry);
                Object fontData = file.get("fontData");
                if (fontData != null) {
                    zip.write(Base64.decode(String.valueOf(fontData), Base64.DEFAULT));
                } else {
                    zip.write(String.valueOf(file.get("text")).getBytes(StandardCharsets.UTF_8));
                }
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    // ------------------------------------------------------------------
    // User global themes (editor)
    //
    // The global theme editor's data path: the form reads a package's
    // core slots (built-in catalog packages and user packages alike,
    // via GlobalThemes.profileFor) and saves back into
    // UserGlobalThemes only — built-ins are templates, never targets.
    // A save starts from the base package's full profile and overrides
    // just the form's core slots, so slots the form does not expose
    // keep the base package's character.
    // ------------------------------------------------------------------

    /// The core color slots the global theme editor form exposes.
    private static final String[] GLOBAL_THEME_CORE_SLOTS = {
            "primary", "primaryContainer", "surface", "surfaceContainer",
            "surfaceContainerHigh", "onSurface", "onSurfaceVariant", "outline"};

    private Map<String, Object> globalThemeEditorData(ThemeProfile profile) {
        Map<String, Object> map = new HashMap<>();
        map.put("name", profile.displayName());
        map.put("light", globalThemeSlotMap(profile, false));
        map.put("dark", globalThemeSlotMap(profile, true));
        return map;
    }

    /// Core slot values for one mode: the profile's explicit value,
    /// or the resolved token when the slot is unset (the default and
    /// wallpaper packages carry no explicit slots), so the form
    /// always opens on concrete colors.
    private Map<String, String> globalThemeSlotMap(ThemeProfile profile, boolean dark) {
        ThemeProfile.SlotSet slots = profile.slots(dark);
        ThemeTokens tokens = new ThemeEditor(profile).preview(dark, 0);
        Map<String, String> map = new HashMap<>();
        for (String slot : GLOBAL_THEME_CORE_SLOTS) {
            String value = globalThemeSlotValue(slots, slot);
            if (value == null) value = String.format("#%06X", globalThemeTokenValue(tokens, slot) & 0xFFFFFF);
            map.put(slot, value);
        }
        return map;
    }

    private static String globalThemeSlotValue(ThemeProfile.SlotSet slots, String slot) {
        return switch (slot) {
            case "primary" -> slots.primary;
            case "primaryContainer" -> slots.primaryContainer;
            case "surface" -> slots.surface;
            case "surfaceContainer" -> slots.surfaceContainer;
            case "surfaceContainerHigh" -> slots.surfaceContainerHigh;
            case "onSurface" -> slots.onSurface;
            case "onSurfaceVariant" -> slots.onSurfaceVariant;
            case "outline" -> slots.outline;
            default -> null;
        };
    }

    private static int globalThemeTokenValue(ThemeTokens tokens, String slot) {
        return switch (slot) {
            case "primary" -> tokens.colorPrimary();
            case "primaryContainer" -> tokens.colorPrimaryContainer();
            case "surface" -> tokens.colorSurface();
            case "surfaceContainer" -> tokens.colorSurfaceContainer();
            case "surfaceContainerHigh" -> tokens.colorSurfaceContainerHigh();
            case "onSurface" -> tokens.colorOnSurface();
            case "onSurfaceVariant" -> tokens.colorOnSurfaceVariant();
            case "outline" -> tokens.colorOutline();
            default -> 0;
        };
    }

    private static void setGlobalThemeSlot(ThemeProfile.SlotSet slots, String slot, String value) {
        switch (slot) {
            case "primary" -> slots.primary = value;
            case "primaryContainer" -> slots.primaryContainer = value;
            case "surface" -> slots.surface = value;
            case "surfaceContainer" -> slots.surfaceContainer = value;
            case "surfaceContainerHigh" -> slots.surfaceContainerHigh = value;
            case "onSurface" -> slots.onSurface = value;
            case "onSurfaceVariant" -> slots.onSurfaceVariant = value;
            case "outline" -> slots.outline = value;
            default -> {
            }
        }
    }

    private static void applyGlobalThemeSlots(ThemeProfile.SlotSet slots, Object raw) {
        if (!(raw instanceof Map)) return;
        Map<?, ?> map = (Map<?, ?>) raw;
        for (String slot : GLOBAL_THEME_CORE_SLOTS) {
            Object value = map.get(slot);
            if (value == null) continue;
            String text = String.valueOf(value).trim();
            if (!text.isEmpty()) setGlobalThemeSlot(slots, slot, text);
        }
    }

    /**
     * Saves a user global theme from the editor form: {id (existing
     * user id when editing, "" when creating), baseId (the template
     * package when creating), name, light, dark}. The result is
     * always a user package — built-ins are only ever the base.
     * User packages are static palettes, so the saved profile drops
     * any seed: its slots fully describe it.
     */
    private Map<String, Object> saveUserGlobalTheme(Map<?, ?> args) throws Exception {
        if (args == null) throw new IllegalArgumentException("参数不正确");
        Map<String, Object> typed = new HashMap<>();
        for (Map.Entry<?, ?> entry : args.entrySet()) {
            typed.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        String editId = String.valueOf(typed.getOrDefault("id", ""));
        String baseId = String.valueOf(typed.getOrDefault("baseId", ""));
        String name = String.valueOf(typed.getOrDefault("name", "")).trim();
        if (name.isEmpty()) throw new IllegalArgumentException("请填写主题名");
        if (name.length() > 64) throw new IllegalArgumentException("主题名太长（最多 64 字）");
        ThemeProfile profile;
        if (UserGlobalThemes.isUserId(editId)) {
            profile = GlobalThemes.profileFor(editId);
            if (profile == null) throw new IllegalArgumentException("要编辑的主题不存在");
        } else {
            profile = GlobalThemes.profileFor(baseId);
            if (profile == null) profile = GlobalThemes.profileFor("");
        }
        applyGlobalThemeSlots(profile.slots(false), typed.get("light"));
        applyGlobalThemeSlots(profile.slots(true), typed.get("dark"));
        String userId = UserGlobalThemes.isUserId(editId) ? editId : UserGlobalThemes.newId(name);
        profile.id = UserGlobalThemes.profileIdFor(userId);
        profile.name = name;
        profile.seedSource = ThemeProfile.SEED_NONE;
        profile.seedColor = null;
        ThemeProfileValidator.Result validated = ThemeProfileValidator.validate(profile);
        if (!validated.valid()) throw new IllegalArgumentException("配色不合法：" + validated.message());
        UserGlobalThemes.Entry saved = UserGlobalThemes.save(userId, validated.profile());
        Map<String, Object> map = new HashMap<>();
        map.put("id", saved.id);
        map.put("name", saved.name);
        return map;
    }

    /**
     * Imports one global theme from its JSON form: {name, accent,
     * background, gradient, surface}. The four colours build the full
     * light+dark profile through GlobalThemes.buildPaletteProfile —
     * the same builder the merged editor uses — and the result is
     * stored as a user package (UserGlobalThemes.save, the same store
     * the editor writes), so the imported theme shows in the library
     * under 我的 / 仅配色 like any hand-built package. A package with
     * the same name already stored is reported as existed, not
     * duplicated, so re-importing the same pack stays clean.
     */
    private Map<String, Object> importGlobalTheme(Map<?, ?> args) throws Exception {
        if (args == null) throw new IllegalArgumentException("参数不正确");
        String name = mergedArg(args, "name");
        name = name == null ? "" : name.trim();
        if (name.isEmpty()) throw new IllegalArgumentException("请填写主题名");
        if (name.length() > 64) throw new IllegalArgumentException("主题名太长（最多 64 字）");
        Object version = args.get("version");
        if (version instanceof Number && ((Number) version).intValue() == 2) {
            return importGlobalThemeV2(args, name);
        }
        String accent = validGlobalThemeHex(mergedArg(args, "accent"));
        String background = validGlobalThemeHex(mergedArg(args, "background"));
        String gradient = validGlobalThemeHex(mergedArg(args, "gradient"));
        String surface = validGlobalThemeHex(mergedArg(args, "surface"));
        for (UserGlobalThemes.Entry entry : UserGlobalThemes.list()) {
            if (entry.name.equals(name)) {
                Map<String, Object> out = new HashMap<>();
                out.put("id", entry.id);
                out.put("name", entry.name);
                out.put("existed", true);
                return out;
            }
        }
        String userId = UserGlobalThemes.newId(name);
        ThemeProfile profile = GlobalThemes.buildPaletteProfile(
                UserGlobalThemes.profileIdFor(userId), name,
                accent, background, gradient, surface);
        ThemeProfileValidator.Result validated = ThemeProfileValidator.validate(profile);
        if (!validated.valid()) throw new IllegalArgumentException("配色不合法：" + validated.message());
        UserGlobalThemes.Entry saved = UserGlobalThemes.save(userId, validated.profile());
        Map<String, Object> out = new HashMap<>();
        out.put("id", saved.id);
        out.put("name", saved.name);
        out.put("existed", false);
        return out;
    }

    /**
     * Imports one global theme from its v2 JSON form: {name, seedColor,
     * light: {…22 slots…}, dark: {…22 slots…}}. The slots are stored
     * as-is as a user package (UserGlobalThemes.save, the same store
     * the editor writes) after ThemeProfileValidator validation —
     * nothing is generated here, the file already carries every slot
     * (v1's four colours build the profile through
     * GlobalThemes.buildPaletteProfile instead). A package with the
     * same name already stored is reported as existed, not duplicated.
     */
    private Map<String, Object> importGlobalThemeV2(Map<?, ?> args, String name) throws Exception {
        String seedColor = globalThemeSlotHex(mergedArg(args, "seedColor"), "seedColor");
        for (UserGlobalThemes.Entry entry : UserGlobalThemes.list()) {
            if (entry.name.equals(name)) {
                Map<String, Object> out = new HashMap<>();
                out.put("id", entry.id);
                out.put("name", entry.name);
                out.put("existed", true);
                return out;
            }
        }
        String userId = UserGlobalThemes.newId(name);
        ThemeProfile profile = new ThemeProfile();
        profile.id = UserGlobalThemes.profileIdFor(userId);
        profile.name = name;
        profile.mode = ThemeProfile.MODE_SYSTEM;
        profile.paletteStyle = ThemePaletteStyle.TONAL_SPOT.id();
        profile.seedSource = ThemeProfile.SEED_CUSTOM;
        profile.seedColor = seedColor;
        profile.light = globalThemeSlotSet(args.get("light"), "light");
        profile.dark = globalThemeSlotSet(args.get("dark"), "dark");
        ThemeProfileValidator.Result validated = ThemeProfileValidator.validate(profile);
        if (!validated.valid()) throw new IllegalArgumentException("配色不合法：" + validated.message());
        UserGlobalThemes.Entry saved = UserGlobalThemes.save(userId, validated.profile());
        Map<String, Object> out = new HashMap<>();
        out.put("id", saved.id);
        out.put("name", saved.name);
        out.put("existed", false);
        return out;
    }

    /** One mode's slots from a v2 import: all 16 colours required as strict hex, opacities optional. */
    private static ThemeProfile.SlotSet globalThemeSlotSet(Object raw, String mode) {
        if (!(raw instanceof Map)) {
            throw new IllegalArgumentException(mode + " 配色缺失");
        }
        Map<?, ?> map = (Map<?, ?>) raw;
        ThemeProfile.SlotSet slots = new ThemeProfile.SlotSet();
        slots.primary = globalThemeSlotHex(mergedArg(map, "primary"), mode + ".primary");
        slots.primaryContainer = globalThemeSlotHex(mergedArg(map, "primaryContainer"), mode + ".primaryContainer");
        slots.secondaryContainer = globalThemeSlotHex(mergedArg(map, "secondaryContainer"), mode + ".secondaryContainer");
        slots.focus = globalThemeSlotHex(mergedArg(map, "focus"), mode + ".focus");
        slots.playerCurrent = globalThemeSlotHex(mergedArg(map, "playerCurrent"), mode + ".playerCurrent");
        slots.surface = globalThemeSlotHex(mergedArg(map, "surface"), mode + ".surface");
        slots.surfaceContainer = globalThemeSlotHex(mergedArg(map, "surfaceContainer"), mode + ".surfaceContainer");
        slots.surfaceContainerHigh = globalThemeSlotHex(mergedArg(map, "surfaceContainerHigh"), mode + ".surfaceContainerHigh");
        slots.onSurface = globalThemeSlotHex(mergedArg(map, "onSurface"), mode + ".onSurface");
        slots.onSurfaceVariant = globalThemeSlotHex(mergedArg(map, "onSurfaceVariant"), mode + ".onSurfaceVariant");
        slots.outline = globalThemeSlotHex(mergedArg(map, "outline"), mode + ".outline");
        slots.error = globalThemeSlotHex(mergedArg(map, "error"), mode + ".error");
        slots.success = globalThemeSlotHex(mergedArg(map, "success"), mode + ".success");
        slots.warning = globalThemeSlotHex(mergedArg(map, "warning"), mode + ".warning");
        slots.itemOverlay = globalThemeSlotHex(mergedArg(map, "itemOverlay"), mode + ".itemOverlay");
        slots.onItemOverlay = globalThemeSlotHex(mergedArg(map, "onItemOverlay"), mode + ".onItemOverlay");
        slots.scrimOpacity = globalThemeSlotOpacity(map, "scrimOpacity", mode);
        slots.dialogOpacity = globalThemeSlotOpacity(map, "dialogOpacity", mode);
        slots.overlayOpacity = globalThemeSlotOpacity(map, "overlayOpacity", mode);
        slots.playerScrimOpacity = globalThemeSlotOpacity(map, "playerScrimOpacity", mode);
        slots.liveListScrimOpacity = globalThemeSlotOpacity(map, "liveListScrimOpacity", mode);
        slots.itemOverlayOpacity = globalThemeSlotOpacity(map, "itemOverlayOpacity", mode);
        return slots;
    }

    /** A strict opaque "#RRGGBB" colour for a v2 slot; the validator normalizes it. */
    private static String globalThemeSlotHex(String text, String slot) {
        String value = text == null ? "" : text.trim();
        if (!value.matches("#?[0-9a-fA-F]{6}")) {
            throw new IllegalArgumentException(slot + " 颜色格式不正确（要用 6 位十六进制，如 #c3d7b5）");
        }
        if (!value.startsWith("#")) value = "#" + value;
        return value.toUpperCase(Locale.ROOT);
    }

    /** An optional opacity slot: absent stays unset, a present one must be a number (the validator range-checks it). */
    private static Float globalThemeSlotOpacity(Map<?, ?> map, String slot, String mode) {
        Object value = map.get(slot);
        if (value == null) return null;
        if (value instanceof Number) return ((Number) value).floatValue();
        throw new IllegalArgumentException(mode + "." + slot + " 不透明度格式不正确");
    }

    /**
     * A strict "#RRGGBB" (or 8-digit) hex colour. Unlike parseColor
     * this rejects bad input instead of silently substituting the
     * fallback, so a bad file is reported rather than imported with
     * the wrong colours.
     */
    private static String validGlobalThemeHex(String text) {
        String value = text == null ? "" : text.trim();
        if (!value.matches("#?[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")) {
            throw new IllegalArgumentException("颜色格式不正确（要用 6 位十六进制，如 #c3d7b5）");
        }
        return value;
    }

    // ------------------------------------------------------------------
    // Merged themes (theme library merge)
    //
    // One theme = a home structure (RFW layout, the home_theme_id
    // preference) bound to a palette (a ThemeProfile through the
    // store). Applying writes both sides in one call so the library
    // stays tap-to-apply: the Dart side then refreshes its
    // homeThemeId notifier (home rebuilds) and the UI config (every
    // screen repaints) from the returned structure id. The selection
    // itself is the merged_theme_id preference: a catalog structure
    // id, "palette:<global id>" for a palette-only entry, or a user
    // merged record id from UserGlobalThemes.
    // ------------------------------------------------------------------

    private static String mergedArg(Map<?, ?> args, String key) {
        if (args == null) return null;
        Object value = args.get(key);
        return value == null ? null : String.valueOf(value);
    }

    /**
     * 主题状态统一对账：merged_theme_id（库卡片标记）、
     * home_theme_id（首页结构）、theme_profile_v2_json（配色
     * profile，GlobalThemes.currentId 派生）三份存储以实际
     * 外观（结构 + profile）为准，合并标记只许如实反映它，
     * 永不反向改外观——旧数据三份对不上时迁移的是标记，
     * 用户当前看到的主题一点不动、不丢。
     *
     * <p>标记与外观严丝合缝才保留：用户记录（结构源 + 记录
     * profile）、目录结构（结构 id + 该结构合并 profile）、
     * 仅配色 palette:&lt;id&gt;（profile 正是该包，结构任意）、
     * default（内置结构 + 默认配色）。对不上则按外观派生：
     * 恰好是某记录/目录的完整搭配就标它，内置+默认标
     * default，其余独立搭配标 ''（库页摘要卡分别显示结构
     * 与配色，同样如实）。global_theme_id 记录顺带与
     * profile 派生值对齐。返回对账后的 merged id。
     */
    private String reconcileThemeState(SharedPreferences prefs) {
        String merged = prefs.getString("merged_theme_id", "");
        if (merged == null) merged = "";
        String home = prefs.getString("home_theme_id", "");
        if (home == null) home = "";
        ThemeProfile profile = ThemeProfileStore.load();
        String profileId = profile == null || profile.id == null ? "" : profile.id;
        String globalId = GlobalThemes.currentId();
        boolean matches;
        java.util.List<UserGlobalThemes.MergedEntry> records =
                UserGlobalThemes.listMerged();
        UserGlobalThemes.MergedEntry record = null;
        for (UserGlobalThemes.MergedEntry entry : records) {
            if (entry.id.equals(merged)) record = entry;
        }
        if (record != null) {
            matches = home.equals(record.structureSourceId())
                    && profileId.equals(UserGlobalThemes.mergedProfileIdFor(merged));
        } else if (merged.startsWith("palette:")) {
            matches = globalId.equals(merged.substring("palette:".length()));
        } else if ("default".equals(merged)) {
            matches = home.isEmpty() && globalId.isEmpty();
        } else if (!merged.isEmpty()) {
            matches = home.equals(merged) && profileId.equals(
                    UserGlobalThemes.mergedProfileIdFor(
                            merged.replaceAll("[^a-zA-Z0-9-]", "")));
        } else {
            matches = false;
        }
        String next = merged;
        if (!matches) {
            next = "";
            for (UserGlobalThemes.MergedEntry entry : records) {
                if (home.equals(entry.structureSourceId()) && profileId.equals(
                        UserGlobalThemes.mergedProfileIdFor(entry.id))) {
                    next = entry.id;
                    break;
                }
            }
            if (next.isEmpty() && !home.isEmpty() && profileId.equals(
                    UserGlobalThemes.mergedProfileIdFor(
                            home.replaceAll("[^a-zA-Z0-9-]", "")))) {
                next = home;
            }
            if (next.isEmpty() && home.isEmpty() && globalId.isEmpty()) {
                next = "default";
            }
        }
        SharedPreferences.Editor editor = prefs.edit();
        boolean changed = false;
        if (!next.equals(merged)) {
            editor.putString("merged_theme_id", next);
            changed = true;
        }
        if (!globalId.equals(prefs.getString(GlobalThemes.PREF_KEY, ""))) {
            editor.putString(GlobalThemes.PREF_KEY, globalId);
            changed = true;
        }
        if (changed) editor.apply();
        return next;
    }

    private Map<String, Object> applyMergedTheme(Map<?, ?> args) throws Exception {
        if (args == null) throw new IllegalArgumentException("参数不正确");
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        String mergedId = mergedArg(args, "mergedId");
        if (mergedId == null) mergedId = "";
        UserGlobalThemes.MergedEntry record = UserGlobalThemes.findMerged(mergedId);
        if (record != null) {
            // A user merged theme: its materialized structure source
            // plus its stored palette profile, in one step.
            prefs.edit().putString("home_theme_id", record.structureSourceId()).apply();
            ThemeProfile profile = record.profile.copy();
            // A 浅深双套 record follows the system appearance by
            // definition: inheriting a previously forced light/dark
            // mode (the 浅色/深色 packages force one) would lock it
            // to that set forever. Single-palette records keep the
            // current mode, as before.
            String dual = record.params.optString("dual", "");
            profile.mode = dual != null && !dual.isEmpty()
                    ? ThemeProfile.MODE_SYSTEM
                    : ThemeProfile.normalizeMode(ThemeProfileStore.load().mode);
            if (!ThemeProfileStore.apply(profile).success()) {
                throw new IllegalStateException("主题配色应用失败");
            }
        } else {
            if (args.containsKey("structureId")) {
                String structureId = mergedArg(args, "structureId");
                prefs.edit().putString("home_theme_id", structureId == null ? "" : structureId).apply();
            }
            String globalId = mergedArg(args, "globalId");
            if (globalId != null) {
                if (!GlobalThemes.apply(prefs, globalId)) {
                    throw new IllegalStateException("主题配色应用失败");
                }
            } else if (args.get("palette") instanceof Map) {
                Map<?, ?> palette = (Map<?, ?>) args.get("palette");
                String profileId = UserGlobalThemes.mergedProfileIdFor(
                        mergedId.replaceAll("[^a-zA-Z0-9-]", ""));
                if (!GlobalThemes.applyPalette(profileId, mergedArg(args, "name"),
                        mergedArg(palette, "accent"), mergedArg(palette, "background"),
                        mergedArg(palette, "gradient"), mergedArg(palette, "surface"))) {
                    throw new IllegalStateException("主题配色应用失败");
                }
            }
        }
        prefs.edit().putString("merged_theme_id", mergedId).apply();
        Map<String, Object> out = new HashMap<>();
        out.put("structureId", prefs.getString("home_theme_id", ""));
        // 对账后回传标记：合成入口（光影恢复的独立搭配）或包已
        // 删除时的回落，Dart 不再盲信自己传的 entry.id。
        out.put("mergedId", reconcileThemeState(prefs));
        return out;
    }

    /**
     * Saves a parametric-editor theme as a merged record: {id
     * (existing user merged id when editing, "" when creating),
     * name, description, structureSourceId (the materialized user
     * source theme the editor just saved), structureRef, accent,
     * background, gradient, surface, layout, hero, heroHeight,
     * gridColumns, cardRadius, floatingNavigation, glassNavigation,
     * navigationOpacity, titleFont}. The palette profile is built
     * from the four colours here, so the record applies exactly like
     * a catalog merged theme. Saving the record that is currently
     * applied re-applies it, so an edit to the live theme takes
     * effect without another tap.
     */
    private Map<String, Object> saveMergedTheme(Map<?, ?> args) throws Exception {
        if (args == null) throw new IllegalArgumentException("参数不正确");
        String editId = mergedArg(args, "id");
        String name = mergedArg(args, "name");
        name = name == null ? "" : name.trim();
        if (name.isEmpty()) throw new IllegalArgumentException("请填写主题名");
        if (name.length() > 30) throw new IllegalArgumentException("主题名太长（最多 30 字）");
        String description = mergedArg(args, "description");
        if (description != null && description.length() > 100) {
            throw new IllegalArgumentException("描述太长（最多 100 字）");
        }
        String userId = UserGlobalThemes.isUserId(editId) ? editId : UserGlobalThemes.newId(name);
        ThemeProfile profile = null;
        String dual = mergedArg(args, "dual");
        if (dual != null && !dual.isEmpty()) {
            // 浅深双套: {light:{accent,background,gradient,surface},
            // dark:{...}} — each set lands in its mode's slots.
            try {
                JSONObject dualJson = new JSONObject(dual);
                JSONObject light = dualJson.optJSONObject("light");
                JSONObject dark = dualJson.optJSONObject("dark");
                if (light != null && dark != null) {
                    profile = GlobalThemes.buildDualPaletteProfile(
                            UserGlobalThemes.mergedProfileIdFor(userId), name,
                            light.optString("accent", null), light.optString("background", null),
                            light.optString("gradient", null), light.optString("surface", null),
                            dark.optString("accent", null), dark.optString("background", null),
                            dark.optString("gradient", null), dark.optString("surface", null));
                }
            } catch (Exception ignored) {
                profile = null;
            }
            if (profile == null) throw new IllegalArgumentException("浅深双套配色不合法");
        } else {
            profile = GlobalThemes.buildPaletteProfile(
                    UserGlobalThemes.mergedProfileIdFor(userId), name,
                    mergedArg(args, "accent"), mergedArg(args, "background"),
                    mergedArg(args, "gradient"), mergedArg(args, "surface"));
        }
        ThemeProfileValidator.Result validated = ThemeProfileValidator.validate(profile);
        if (!validated.valid()) throw new IllegalArgumentException("配色不合法：" + validated.message());
        org.json.JSONObject params = new org.json.JSONObject();
        params.put("name", name);
        params.put("description", description == null ? "" : description);
        params.put("structureSourceId", mergedArg(args, "structureSourceId"));
        params.put("structureRef", mergedArg(args, "structureRef"));
        params.put("accent", mergedArg(args, "accent"));
        params.put("background", mergedArg(args, "background"));
        params.put("gradient", mergedArg(args, "gradient"));
        params.put("surface", mergedArg(args, "surface"));
        params.put("layout", mergedArg(args, "layout"));
        params.put("hero", Boolean.TRUE.equals(args.get("hero")));
        params.put("heroHeight", args.get("heroHeight") instanceof Number ? ((Number) args.get("heroHeight")).doubleValue() : 220.0);
        params.put("gridColumns", args.get("gridColumns") instanceof Number ? ((Number) args.get("gridColumns")).intValue() : 3);
        params.put("cardRadius", args.get("cardRadius") instanceof Number ? ((Number) args.get("cardRadius")).doubleValue() : 18.0);
        params.put("floatingNavigation", Boolean.TRUE.equals(args.get("floatingNavigation")));
        params.put("glassNavigation", Boolean.TRUE.equals(args.get("glassNavigation")));
        params.put("navigationOpacity", args.get("navigationOpacity") instanceof Number ? ((Number) args.get("navigationOpacity")).doubleValue() : 0.28);
        // Navigation style preset id ("navigationStyle"), or absent
        // when the record declares none (JSONObject.put with a null
        // value removes the key — same absence the Dart side reads
        // as "not declared").
        String navigationStyle = mergedArg(args, "navigationStyle");
        // Removed presets （俄罗斯轮盘/墨滴） declare nothing; never
        // persist the dead id back into a record being saved.
        if ("turntable".equals(navigationStyle) || "ink".equals(navigationStyle)) {
            navigationStyle = null;
        }
        params.put("navigationStyle", navigationStyle);
        params.put("titleFont", mergedArg(args, "titleFont"));
        // 自定义结构 definition JSON (null removes the key, like
        // navigationStyle above).
        params.put("custom", mergedArg(args, "custom"));
        params.put("dual", mergedArg(args, "dual"));
        params.put("fine", mergedArg(args, "fine"));
        params.put("fontName", mergedArg(args, "fontName"));
        UserGlobalThemes.MergedEntry saved = UserGlobalThemes.saveMerged(userId, params, validated.profile());
        // An edit to the live merged theme re-applies at once.
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        if (userId.equals(prefs.getString("merged_theme_id", ""))) {
            Map<String, Object> applyArgs = new HashMap<>();
            applyArgs.put("mergedId", userId);
            applyMergedTheme(applyArgs);
        }
        Map<String, Object> out = new HashMap<>();
        out.put("id", saved.id);
        out.put("name", saved.name);
        out.put("structureSourceId", saved.structureSourceId());
        return out;
    }

    /**
     * Deletes a merged record. When the record was the applied
     * theme, the merged selection clears; when the home still points
     * at the record's materialized structure source, it falls back
     * to the built-in home (the Dart side deletes the source file
     * right after). Returns the structure id the home now uses.
     */
    private Map<String, Object> deleteMergedTheme(String id) {
        SharedPreferences prefs = getPreferences(MODE_PRIVATE);
        UserGlobalThemes.MergedEntry record = UserGlobalThemes.findMerged(id);
        UserGlobalThemes.deleteMerged(id);
        if (id.equals(prefs.getString("merged_theme_id", ""))) {
            prefs.edit().putString("merged_theme_id", "").apply();
        }
        if (record != null && record.structureSourceId().equals(prefs.getString("home_theme_id", ""))) {
            prefs.edit().putString("home_theme_id", "").apply();
        }
        Map<String, Object> out = new HashMap<>();
        out.put("structureId", prefs.getString("home_theme_id", ""));
        out.put("mergedId", reconcileThemeState(prefs));
        return out;
    }

    /**
     * B8 host rebind (see docs/b8-host-rebind-fix.md): registers every
     * Pigeon HostApi impl on the given messenger, bound to this Activity
     * instance. Called from two places:
     * <ul>
     * <li>{@link #ensureFlutterEngine()} on engine creation, before Dart
     * starts executing (the original registration site); and</li>
     * <li>{@link #onCreate} on every creation against a reused engine,
     * so the impls never keep holding the first Activity instance after
     * navigation or rotation — a stopped/destroyed Activity breaks every
     * call that touches its FragmentManager (native dialogs) or its
     * activity-result launchers, silently (the impls swallow the
     * exception and answer the Pigeon error, which Dart ignores).</li>
     * </ul>
     * The B20/B21/B22 register methods keep one impl per engine and only
     * update its Activity reference; the other impls are stateless
     * request handlers, so a fresh instance per rebind is equivalent
     * (the rotation-during-dialog edge case is recorded in the doc).
     * This also refreshes {@link #b19Impl}, so the plugin directory
     * picker result reaches the live impl on reused engines too.
     */
    private void registerHostApis(@NonNull BinaryMessenger messenger) {
        // C1: mRoute is set by onCreate() before either call site; Dart
        // reads it via C1HostApi.getInitialRoute() only when the isolate
        // starts, so a rebind's fresh route value is harmless.
        C1Messages.C1HostApi.setUp(messenger, new C1HostApiImpl(this, mRoute));
        // Global UI config (glass + theme colors) for every Dart
        // screen; re-registered on every rebind like the Pigeon APIs
        // above, so the handler always reads through this Activity.
        // VodPlus 长按菜单：Dart 传 position + selection，无菜单返回 false 保留原长按。
        new MethodChannel(messenger, "vodplus/menus").setMethodCallHandler((call, result) -> {
            if (!"showMenus".equals(call.method)) { result.notImplemented(); return; }
            try {
                java.util.Map<?, ?> args = call.arguments instanceof java.util.Map<?, ?> m ? m : java.util.Map.of();
                String position = String.valueOf(args.get("position"));
                org.json.JSONObject selection = new org.json.JSONObject();
                if (args.get("selection") instanceof java.util.Map<?, ?> sel) {
                    for (java.util.Map.Entry<?, ?> e : sel.entrySet()) {
                        if (e.getValue() != null) selection.put(String.valueOf(e.getKey()), e.getValue());
                    }
                }
                result.success(com.github.maoyingshi.osc.tv.vodplus.VpDetailSlots
                        .showMenu(this, position, selection));
            } catch (Throwable e) {
                result.success(false);
            }
        });
        new MethodChannel(messenger, UI_CONFIG_CHANNEL).setMethodCallHandler((call, result) -> {
            if ("getUiConfig".equals(call.method)) result.success(buildUiConfig());
            // Backup/sync restore generation (Backup.bumpAppearance-
            // RestoreGeneration): Dart compares it on route switch /
            // resume and reloads the persisted appearance state when
            // a restore landed under the live isolate.
            else if ("getAppearanceRestoreGeneration".equals(call.method))
                result.success((int) getPreferences(MODE_PRIVATE)
                        .getLong("appearance_restore_generation", 0L));
            else if ("getHomeThemeId".equals(call.method)) {
                // 读即对账：旧数据/备份恢复后三份存储先统一再回。
                reconcileThemeState(getPreferences(MODE_PRIVATE));
                result.success(getPreferences(MODE_PRIVATE).getString("home_theme_id", ""));
            }
            else if ("setHomeThemeId".equals(call.method)) {
                SharedPreferences prefs = getPreferences(MODE_PRIVATE);
                prefs.edit().putString("home_theme_id", call.arguments == null ? "" : String.valueOf(call.arguments)).apply();
                // 单独切结构：合并标记按新外观对账，不再陈旧。
                reconcileThemeState(prefs);
                result.success(null);
            }
            // Manually picked bottom-nav style (one of the seven
            // BottomNavStyle ids, "" = never picked): same
            // SharedPreferences pattern as home_theme_id, so the
            // pick survives engine restarts. Dart validates the id
            // on load (unknown ids parse to null).
            else if ("getThemeConditionRules".equals(call.method)) result.success(getPreferences(MODE_PRIVATE).getString("theme_condition_rules", ""));
            else if ("setThemeConditionRules".equals(call.method)) {
                getPreferences(MODE_PRIVATE).edit().putString("theme_condition_rules", call.arguments == null ? "" : String.valueOf(call.arguments)).apply();
                result.success(null);
            }
            else if ("getBottomNavStyle".equals(call.method)) result.success(getPreferences(MODE_PRIVATE).getString("bottom_nav_style", ""));
            else if ("setBottomNavStyle".equals(call.method)) {
                getPreferences(MODE_PRIVATE).edit().putString("bottom_nav_style", call.arguments == null ? "" : String.valueOf(call.arguments)).apply();
                result.success(null);
            }
            // Imported bottom-nav preset definitions （预设外置
            // 2027-01-01): one JSON document in the same prefs,
            // Dart parses/validates; in Backup's C1 whitelist.
            // 光影活主题 flagship state: one JSON document
            // ({enabled, snapshot}) in the same prefs; Dart owns
            // the shape. In Backup's C1 whitelist.
            else if ("getLiveThemeState".equals(call.method)) result.success(getPreferences(MODE_PRIVATE).getString("live_theme_state", ""));
            else if ("setLiveThemeState".equals(call.method)) {
                getPreferences(MODE_PRIVATE).edit().putString("live_theme_state", call.arguments == null ? "" : String.valueOf(call.arguments)).apply();
                result.success(null);
            }
            else if ("getBottomNavPresets".equals(call.method)) result.success(getPreferences(MODE_PRIVATE).getString("bottom_nav_presets", ""));
            else if ("setBottomNavPresets".equals(call.method)) {
                getPreferences(MODE_PRIVATE).edit().putString("bottom_nav_presets", call.arguments == null ? "" : String.valueOf(call.arguments)).apply();
                result.success(null);
            }
            else if ("importBottomNavPresetFile".equals(call.method)) {
                LabFilePicker.pickSystem(this, "*/*", path -> {
                    if (path == null || path.isEmpty()) {
                        result.success(null);
                        return;
                    }
                    try {
                        File picked = new File(path);
                        if (picked.length() > 1024 * 1024) {
                            result.error("invalid_preset", "预设文件太大（上限 1MB）", null);
                            return;
                        }
                        result.success(new String(readAllBytes(picked), StandardCharsets.UTF_8));
                    } catch (Exception e) {
                        result.error("invalid_preset", "预设文件读取失败：" + e.getMessage(), null);
                    }
                });
            }
            // 界面风格 pick (current/ios/harmony/material, "" =
            // never picked = current): same SharedPreferences
            // pattern as bottom_nav_style. Dart validates the id
            // on load (unknown ids parse to current).
            // 随机主题 glass roll: both glass switches and their
            // parameters in one write (Setting putters clamp to
            // their ranges). Dart caps translucency / floors blur
            // for readability; manual sliders keep the full range.
            else if ("setGlassSettings".equals(call.method)) {
                if (call.arguments instanceof Map) {
                    Map<?, ?> glass = (Map<?, ?>) call.arguments;
                    if (glass.get("liquidGlass") instanceof Boolean) Setting.putLiquidGlass((Boolean) glass.get("liquidGlass"));
                    if (glass.get("glassBlur") instanceof Number) Setting.putGlassBlur(((Number) glass.get("glassBlur")).intValue());
                    if (glass.get("glassDistortion") instanceof Number) Setting.putGlassDistortion(((Number) glass.get("glassDistortion")).intValue());
                    if (glass.get("glassTranslucency") instanceof Number) Setting.putGlassTranslucency(((Number) glass.get("glassTranslucency")).intValue());
                    if (glass.get("glassDispersion") instanceof Boolean) Setting.putGlassDispersion((Boolean) glass.get("glassDispersion"));
                    if (glass.get("glassGlobal") instanceof Boolean) Setting.putGlassGlobal((Boolean) glass.get("glassGlobal"));
                    if (glass.get("glassGlobalBlur") instanceof Number) Setting.putGlassGlobalBlur(((Number) glass.get("glassGlobalBlur")).intValue());
                    if (glass.get("glassGlobalTranslucency") instanceof Number) Setting.putGlassGlobalTranslucency(((Number) glass.get("glassGlobalTranslucency")).intValue());
                    ConfigEvent.common();
                    RefreshEvent.theme();
                }
                result.success(null);
            }
            else if ("getUiStyle".equals(call.method)) result.success(getPreferences(MODE_PRIVATE).getString("ui_style", ""));
            else if ("setUiStyle".equals(call.method)) {
                getPreferences(MODE_PRIVATE).edit().putString("ui_style", call.arguments == null ? "" : String.valueOf(call.arguments)).apply();
                result.success(null);
            }
            else if ("getGlobalThemeId".equals(call.method)) {
                reconcileThemeState(getPreferences(MODE_PRIVATE));
                result.success(GlobalThemes.currentId());
            }
            else if ("setGlobalThemeId".equals(call.method)) {
                // Applying a global theme writes its whole ThemeProfile
                // through ThemeProfileStore (see GlobalThemes); the next
                // getUiConfig — and every native screen on create — then
                // resolves the new palette from the saved profile.
                String id = call.arguments == null ? "" : String.valueOf(call.arguments);
                if (GlobalThemes.apply(getPreferences(MODE_PRIVATE), id)) {
                    // 单独切配色：合并标记按新外观对账，不再陈旧。
                    reconcileThemeState(getPreferences(MODE_PRIVATE));
                    result.success(true);
                } else result.error("apply_failed", "全局主题应用失败", null);
            }
            else if ("listUserGlobalThemes".equals(call.method)) result.success(UserGlobalThemes.listMaps());
            else if ("getGlobalThemeEditorData".equals(call.method)) {
                String id = call.arguments == null ? "" : String.valueOf(call.arguments);
                ThemeProfile profile = GlobalThemes.profileFor(id);
                if (profile == null) result.error("not_found", "主题不存在", null);
                else result.success(globalThemeEditorData(profile));
            }
            else if ("saveUserGlobalTheme".equals(call.method)) {
                try {
                    result.success(saveUserGlobalTheme(call.arguments instanceof Map ? (Map<?, ?>) call.arguments : null));
                } catch (Exception e) {
                    result.error("invalid_theme", e.getMessage(), null);
                }
            }
            else if ("importGlobalTheme".equals(call.method)) {
                try {
                    result.success(importGlobalTheme(call.arguments instanceof Map ? (Map<?, ?>) call.arguments : null));
                } catch (Exception e) {
                    result.error("invalid_theme", e.getMessage(), null);
                }
            }
            else if ("deleteUserGlobalTheme".equals(call.method)) {
                UserGlobalThemes.delete(call.arguments == null ? "" : String.valueOf(call.arguments));
                reconcileThemeState(getPreferences(MODE_PRIVATE));
                result.success(null);
            }
            else if ("getMergedThemeId".equals(call.method))
                result.success(reconcileThemeState(getPreferences(MODE_PRIVATE)));
            else if ("applyMergedTheme".equals(call.method)) {
                try {
                    result.success(applyMergedTheme(call.arguments instanceof Map ? (Map<?, ?>) call.arguments : null));
                } catch (Exception e) {
                    result.error("apply_failed", e.getMessage(), null);
                }
            }
            else if ("listMergedThemes".equals(call.method)) result.success(UserGlobalThemes.mergedMaps());
            else if ("saveMergedTheme".equals(call.method)) {
                try {
                    result.success(saveMergedTheme(call.arguments instanceof Map ? (Map<?, ?>) call.arguments : null));
                } catch (Exception e) {
                    result.error("invalid_theme", e.getMessage(), null);
                }
            }
            else if ("deleteMergedTheme".equals(call.method)) {
                try {
                    result.success(deleteMergedTheme(call.arguments == null ? "" : String.valueOf(call.arguments)));
                } catch (Exception e) {
                    result.error("delete_failed", e.getMessage(), null);
                }
            }
            else if ("listUserThemes".equals(call.method)) result.success(listUserThemeMaps());
            else if ("getUserThemeText".equals(call.method)) {
                String id = (call.arguments == null ? "" : String.valueOf(call.arguments)).replaceAll("[^a-zA-Z0-9-]", "");
                File file = new File(userThemeDir(), id + ".rfwtxt");
                result.success(file.exists() ? readThemeFile(file) : null);
            }
            else if ("importUserTheme".equals(call.method)) {
                LabFilePicker.pickSystem(this, "*/*", path -> {
                    if (path == null || path.isEmpty()) {
                        result.success(null);
                        return;
                    }
                    try {
                        result.success(storeUserTheme(readPickedThemeText(path)));
                    } catch (Exception e) {
                        result.error("invalid_theme", e.getMessage(), null);
                    }
                });
            }
            else if ("importUserThemeText".equals(call.method)) {
                try {
                    result.success(storeUserTheme(call.arguments == null ? "" : String.valueOf(call.arguments)));
                } catch (Exception e) {
                    result.error("invalid_theme", e.getMessage(), null);
                }
            }
            else if ("deleteUserTheme".equals(call.method)) {
                String id = (call.arguments == null ? "" : String.valueOf(call.arguments)).replaceAll("[^a-zA-Z0-9-]", "");
                new File(userThemeDir(), id + ".rfwtxt").delete();
                reconcileThemeState(getPreferences(MODE_PRIVATE));
                result.success(null);
            }
            else if ("exportThemeText".equals(call.method)) {
                if (pendingThemeExport != null) {
                    result.error("busy", "另一个导出正在进行", null);
                } else if (call.arguments instanceof Map) {
                    Map<?, ?> args = (Map<?, ?>) call.arguments;
                    pendingThemeExport = result;
                    pendingThemeExportText = String.valueOf(args.get("text"));
                    pendingThemeExportBytes = null;
                    Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                    intent.addCategory(Intent.CATEGORY_OPENABLE);
                    intent.setType("text/plain");
                    intent.putExtra(Intent.EXTRA_TITLE, String.valueOf(args.get("name")));
                    try {
                        startActivityForResult(intent, REQUEST_EXPORT_THEME);
                    } catch (Exception e) {
                        pendingThemeExport = null;
                        pendingThemeExportText = null;
                        pendingThemeExportBytes = null;
                        result.error("export_failed", "无法打开保存对话框", null);
                    }
                } else {
                    result.error("bad_args", "导出参数不正确", null);
                }
            }
            else if ("importThemeZip".equals(call.method)) {
                LabFilePicker.pickSystem(this, "application/zip", path -> {
                    if (path == null || path.isEmpty()) {
                        result.success(null);
                        return;
                    }
                    try {
                        result.success(readThemeZipEntries(path));
                    } catch (Exception e) {
                        result.error("invalid_zip", e.getMessage(), null);
                    }
                });
            }
            else if ("exportThemeZip".equals(call.method)) {
                if (pendingThemeExport != null) {
                    result.error("busy", "另一个导出正在进行", null);
                } else if (call.arguments instanceof Map) {
                    Map<?, ?> args = (Map<?, ?>) call.arguments;
                    Object files = args.get("files");
                    if (!(files instanceof List) || ((List<?>) files).isEmpty()) {
                        result.error("bad_args", "没有可导出的主题", null);
                    } else {
                        try {
                            pendingThemeExport = result;
                            pendingThemeExportText = null;
                            pendingThemeExportBytes = buildThemeZip((List<?>) files);
                            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                            intent.addCategory(Intent.CATEGORY_OPENABLE);
                            intent.setType("application/zip");
                            intent.putExtra(Intent.EXTRA_TITLE, String.valueOf(args.get("name")));
                            try {
                                startActivityForResult(intent, REQUEST_EXPORT_THEME);
                            } catch (Exception e) {
                                pendingThemeExport = null;
                                pendingThemeExportBytes = null;
                                result.error("export_failed", "无法打开保存对话框", null);
                            }
                        } catch (Exception e) {
                            pendingThemeExport = null;
                            pendingThemeExportBytes = null;
                            result.error("export_failed", "打包失败", null);
                        }
                    }
                } else {
                    result.error("bad_args", "导出参数不正确", null);
                }
            }
            else if ("pickImageColors".equals(call.method)) {
                // 编辑器吸色： pick an image (poster/wallpaper photo),
                // answer its dominant colours; null = cancelled.
                LabFilePicker.pickSystem(this, "image/*", path -> {
                    if (path == null || path.isEmpty()) {
                        result.success(null);
                        return;
                    }
                    result.success(imageDominantColors(new File(path)));
                });
            }
            else if ("getWallpaperColors".equals(call.method)) {
                // 从当前壁纸吸色： the custom-wall cache snapshot.
                File cache = FileUtil.getWallCache();
                result.success(cache != null && cache.exists()
                        ? imageDominantColors(cache)
                        : new ArrayList<>());
            }
            else if ("importThemeFont".equals(call.method)) {
                LabFilePicker.pickSystem(this, "*/*", path -> {
                    if (path == null || path.isEmpty()) {
                        result.success(null);
                        return;
                    }
                    try {
                        File picked = new File(path);
                        Map<String, Object> stored =
                                storeThemeFont(readAllBytes(picked), picked.getName());
                        if (stored == null) {
                            result.error("invalid_font", "不是有效的字体文件（ttf/otf）", null);
                        } else {
                            result.success(stored);
                        }
                    } catch (Exception e) {
                        result.error("invalid_font", "字体导入失败", null);
                    }
                });
            }
            else if ("getThemeFontData".equals(call.method)) {
                // Export: the imported font's bytes as base64, so a
                // theme zip can carry its font with it.
                String family = call.arguments == null ? ""
                        : String.valueOf(call.arguments).replaceAll("[^a-zA-Z0-9-]", "");
                File file = new File(themeFontDir(), family + ".ttf");
                try {
                    result.success(file.exists()
                            ? Base64.encodeToString(readAllBytes(file), Base64.NO_WRAP)
                            : null);
                } catch (Exception e) {
                    result.success(null);
                }
            }
            else if ("importThemeFontData".equals(call.method)) {
                try {
                    Map<?, ?> args = call.arguments instanceof Map
                            ? (Map<?, ?>) call.arguments : null;
                    String data = args == null ? null : mergedArg(args, "data");
                    String name = args == null ? null : mergedArg(args, "name");
                    Map<String, Object> stored = data == null ? null
                            : storeThemeFont(Base64.decode(data, Base64.DEFAULT), name);
                    if (stored == null) {
                        result.error("invalid_font", "主题里的字体数据不合法", null);
                    } else {
                        result.success(stored);
                    }
                } catch (Exception e) {
                    result.error("invalid_font", "字体导入失败", null);
                }
            }
            else if ("getColorHistory".equals(call.method)) {
                result.success(getPreferences(MODE_PRIVATE)
                        .getString("theme_color_history", ""));
            }
            else if ("getThemeEditorDraft".equals(call.method)) {
                // Whole-theme editor draft (code document text),
                // keyed by the record being edited, so a process
                // kill mid-edit does not lose unsaved code.
                String key = call.arguments == null ? ""
                        : String.valueOf(call.arguments)
                                .replaceAll("[^a-zA-Z0-9_-]", "");
                result.success(getPreferences(MODE_PRIVATE)
                        .getString("theme_editor_draft_" + key, ""));
            }
            else if ("setThemeEditorDraft".equals(call.method)) {
                Map<?, ?> args = call.arguments instanceof Map
                        ? (Map<?, ?>) call.arguments : null;
                String key = args == null ? "" : mergedArg(args, "key");
                String text = args == null ? null : mergedArg(args, "text");
                if (key != null) {
                    key = key.replaceAll("[^a-zA-Z0-9_-]", "");
                    if (text == null || text.isEmpty()) {
                        getPreferences(MODE_PRIVATE).edit()
                                .remove("theme_editor_draft_" + key)
                                .apply();
                    } else {
                        getPreferences(MODE_PRIVATE).edit()
                                .putString("theme_editor_draft_" + key, text)
                                .apply();
                    }
                }
                result.success(null);
            }
            else if ("setColorHistory".equals(call.method)) {
                getPreferences(MODE_PRIVATE).edit()
                        .putString("theme_color_history",
                                call.arguments == null ? "" : String.valueOf(call.arguments))
                        .apply();
                result.success(null);
            }
            else if ("getPosterCacheDir".equals(call.method)) {
                // Flutter 海报磁盘缓存目录（PosterLoader）：放 cacheDir 下，
                // 系统清缓存/用户清缓存时一并回收；Dart 侧自己做
                // 256MB 上限 + 30 天 TTL 的 LRU 清理。
                File dir = new File(getCacheDir(), "poster_cache_flutter");
                if (!dir.exists()) dir.mkdirs();
                result.success(dir.getAbsolutePath());
            }
            else if ("getFontFilePath".equals(call.method)) {
                // 标题字体模块：返回模块目录内字体文件的绝对路径，供 Dart 经 FontLoader
                // 运行时注册；未安装、开关关掉或名字未知返回 null，Dart 侧回落系统字体。
                // 只在主题切换/编辑器预览时按需取路径，不做启动时加载。
                String family = call.arguments == null ? "" : String.valueOf(call.arguments);
                if (family.startsWith("userfont-")) {
                    // 用户导入的标题字体： files/theme_fonts/<family>.ttf.
                    File file = new File(themeFontDir(),
                            family.replaceAll("[^a-zA-Z0-9-]", "") + ".ttf");
                    result.success(file.exists() ? file.getAbsolutePath() : null);
                    return;
                }
                String fileName = "NotoSerifSC".equals(family) ? "NotoSerifSC.ttf"
                        : "LXGWWenKaiLite".equals(family) ? "LXGWWenKaiLite-Regular.ttf" : null;
                if (fileName == null) {
                    result.success(null);
                } else {
                    ModuleManager manager = ModuleManager.getInstance(this);
                    // 四态判定：未安装/已关闭/已损坏/已过期都返回 null，
                    // Dart 侧回落系统字体（已注册字体无法注销，靠 Dart 的
                    // effectiveTitleFontFamily 不再引用该 family）。
                    if (manager.unavailableState(ModuleDefinition.FONTS) != null) {
                        result.success(null);
                    } else {
                        manager.markLoadedInProcess(ModuleDefinition.FONTS.id);
                        result.success(manager.moduleFile(ModuleDefinition.FONTS.id, fileName)
                                .getAbsolutePath());
                    }
                }
            }
            else if ("showModulePrompt".equals(call.method)) {
                // Dart 侧手动选了模块功能（如编辑器选衬线/文楷）而模块不可用时，
                // 弹四态可点击提示直达模块页对应行；自动路径（进首页）不走这里。
                ModuleDefinition definition = ModuleDefinition.byId(
                        call.arguments == null ? null : String.valueOf(call.arguments));
                if (definition != null) ModulePrompt.showMissingModule(this, definition);
                result.success(null);
            }
            else result.notImplemented();
        });
        // B8 C2: the history screen shares this engine, so register
        // C2HostApi too. See docs/b8-c2-history.md.
        C2Messages.C2HostApi.setUp(messenger, new C2HostApiImpl(this));
        // B8 B2: the keep screen shares this engine, so register
        // B2HostApi too. See docs/b8-b2-keep.md.
        B2Messages.B2HostApi.setUp(messenger, new B2HostApiImpl(this));
        // B8 B3: the settings family shares this engine, so register
        // B3HostApi too. See docs/b8-b3-settings-a.md.
        B3Messages.B3HostApi.setUp(messenger, new B3HostApiImpl(this));
        // B8 B4: the enhance settings page joins the family, so register
        // B4HostApi too. See docs/b8-b4-enhance.md.
        B4Messages.B4HostApi.setUp(messenger, new B4HostApiImpl(this));
        // B8 B5: the personal settings page and the settings search join
        // the family, so register B5HostApi too. See docs/b8-b5-personal.md.
        B5Messages.B5HostApi.setUp(messenger, new B5HostApiImpl(this));
        // B8 B7: the settings home is the family's initial member, so
        // register B7HostApi too. See docs/b8-b7-settings-home.md.
        B7Messages.B7HostApi.setUp(messenger, new B7HostApiImpl(this));
        // B8 B6: the player settings page joins the family, so register
        // B6HostApi too. See docs/b8-b6-player.md.
        B6Messages.B6HostApi.setUp(messenger, new B6HostApiImpl(this));
        // B8 B8: the category list shares this engine, so register
        // B8HostApi too. See docs/b8-b8-category.md.
        B8Messages.B8HostApi.setUp(messenger, new B8HostApiImpl(this));
        // B8 B9: the search input page shares this engine, so register
        // B9HostApi too. See docs/b8-b9-search.md.
        B9Messages.B9HostApi.setUp(messenger, new B9HostApiImpl(this));
        // B8 B10: the aggregate search page shares this engine, so
        // register B10HostApi too. See docs/b8-b10-collect.md.
        B10Messages.B10HostApi.setUp(messenger, new B10HostApiImpl(this));
        // B8 B11: the home shell shares this engine, so register
        // B11HostApi too. See docs/b8-b11-home.md.
        B11Messages.B11HostApi.setUp(messenger, new B11HostApiImpl(this));
        // B8 B12: the home blocks A share this engine (no new route —
        // they live inside /home), so register B12HostApi too. See
        // docs/b8-b12-home-a.md.
        B12Messages.B12HostApi.setUp(messenger, new B12HostApiImpl(this));
        // B8 B13: the home blocks B (JS widget sections) share this
        // engine too (no new route — they live inside /home), so
        // register B13HostApi as well. See docs/b8-b13-home-b.md.
        B13Messages.B13HostApi.setUp(messenger, new B13HostApiImpl(this));
        // B8 B14: the following page shares this engine too (route
        // ROUTE_FOLLOWING, no parameters), so register B14HostApi as
        // well. See docs/b8-b14-following.md.
        B14Messages.B14HostApi.setUp(messenger, new B14HostApiImpl(this));
        // B8 B15: the local-file browser and the app-branding page
        // share this engine too (routes ROUTE_LOCAL with a
        // ?selectDir=&readMode= query and ROUTE_BRANDING), so register
        // B15HostApi as well. See docs/b8-b15-local.md.
        B15Messages.B15HostApi.setUp(messenger, new B15HostApiImpl(this));
        // B8 B16: the viewing-report page shares this engine too (route
        // ROUTE_REPORT with an optional ?range= query), so register
        // B16HostApi as well. See docs/b8-b16-report.md.
        B16Messages.B16HostApi.setUp(messenger, new B16HostApiImpl(this));
        // B8 B17: the TMDB person page shares this engine too (route
        // ROUTE_PERSON with a ?personId=&name=&...&detailMode= query),
        // so register B17HostApi as well. See docs/b8-b17-person.md.
        B17Messages.B17HostApi.setUp(messenger, new B17HostApiImpl(this));
        // B8 B18: the widget browse page shares this engine too (route
        // ROUTE_WIDGETS with a ?widgetId= query), so register
        // B18HostApi as well. See docs/b8-b18-widget.md.
        B18Messages.B18HostApi.setUp(messenger, new B18HostApiImpl(this));
        // B8 B19: the plugin manager page shares this engine too (route
        // ROUTE_PLUGINS, no parameters), so register B19HostApi as
        // well. The impl instance is kept for the directory-picker
        // launcher result. See docs/b8-b19-plugin.md.
        b19Impl = new B19HostApiImpl(this);
        B19Messages.B19HostApi.setUp(messenger, b19Impl);
        // B8 B20: the Hk miniapp manager page shares this engine too
        // (route ROUTE_HK_MANAGER, no parameters). Its impl lives in
        // the mobile source set (Hk APIs are mobile-only), so it is
        // registered through the B20Registrar reflection indirection
        // (plan §4.8 option 5); on leanback this is a silent no-op.
        // See docs/b8-b20-hk.md.
        registerB20(messenger);
        // B8 B21: the lab list + detail pages share this engine too
        // (route ROUTE_LAB, no parameters; the detail page is an
        // in-family page). The impl lives in the main source set, so
        // it registers directly; the static registry keeps one impl
        // per engine and rebinds it on rotation (B20 shape).
        // See docs/b8-b21-lab.md.
        B21HostApiImpl.register(messenger, this);
        // B8 B22: the short-drama theater grid and history list share
        // this engine too (routes ROUTE_DRAMA_THEATER and
        // ROUTE_DRAMA_HISTORY, no parameters, two independent
        // routes). Same static-registry shape as B21 (one impl per
        // engine, rebind on rotation). See docs/b8-b22-drama.md.
        B22HostApiImpl.register(messenger, this);
    }

    private void ensureFlutterEngine() {
        if (FlutterEngineCache.getInstance().get(ENGINE_ID) != null) {
            return;
        }
        FlutterEngine engine = new FlutterEngine(this);
        // Register the Pigeon handlers before Dart starts executing.
        registerHostApis(engine.getDartExecutor());
        engine.getDartExecutor().executeDartEntrypoint(
                DartExecutor.DartEntrypoint.createDefault());
        FlutterEngineCache.getInstance().put(ENGINE_ID, engine);
        // B8 relaunch: the fresh engine will show mRoute (Dart reads it
        // via getInitialRoute), so record it as asserted by this
        // Activity; later assertions compare against it.
        sAssertedRoute = mRoute;
        sRouteOwnerToken = mRouteToken;
    }

    /**
     * The global UI configuration served on {@link #UI_CONFIG_CHANNEL}:
     * the liquid-glass parameters from {@link Setting} and the full
     * Material role set of the current {@link ThemeTokens}, so Dart can
     * build its ColorScheme from the same theme the native UI uses.
     */
    private Map<String, Object> buildUiConfig() {
        Map<String, Object> map = new HashMap<>();
        map.put("glassEnabled", Setting.isLiquidGlass());
        map.put("glassGlobalEnabled", Setting.isGlassGlobal());
        map.put("glassGlobalBlurDp", Setting.getGlassGlobalBlur());
        map.put("glassGlobalTranslucency", Setting.getGlassGlobalTranslucency());
        map.put("glassBlurDp", Setting.getGlassBlur());
        map.put("glassDistortionDp", Setting.getGlassDistortion());
        map.put("glassTranslucency", Setting.getGlassTranslucency());
        map.put("glassDispersion", Setting.isGlassDispersion());
        // Resolve from the saved profile at query time, exactly as
        // native screens do on create: this Activity never applies a
        // theme itself, so the cached current() would otherwise serve
        // stale (or default) tokens and the theme-color editor would
        // appear to change nothing in the Flutter UI.
        ThemeController.applyFromPreferences(this);
        ThemeTokens tokens = ThemeController.current();
        map.put("darkMode", ThemeController.isNight(this));
        map.put("primary", tokens.colorPrimary());
        map.put("onPrimary", tokens.colorOnPrimary());
        map.put("primaryContainer", tokens.colorPrimaryContainer());
        map.put("onPrimaryContainer", tokens.colorOnPrimaryContainer());
        map.put("secondary", tokens.colorSecondary());
        map.put("onSecondary", tokens.colorOnSecondary());
        map.put("secondaryContainer", tokens.colorSecondaryContainer());
        map.put("onSecondaryContainer", tokens.colorOnSecondaryContainer());
        map.put("tertiary", tokens.colorTertiary());
        map.put("onTertiary", tokens.colorOnTertiary());
        map.put("error", tokens.colorError());
        map.put("onError", tokens.colorOnError());
        map.put("errorContainer", tokens.colorErrorContainer());
        map.put("onErrorContainer", tokens.colorOnErrorContainer());
        map.put("surface", tokens.colorSurface());
        map.put("onSurface", tokens.colorOnSurface());
        map.put("onSurfaceVariant", tokens.colorOnSurfaceVariant());
        map.put("outline", tokens.colorOutline());
        map.put("outlineVariant", tokens.colorOutlineVariant());
        map.put("surfaceContainerLowest", tokens.colorSurfaceContainerLowest());
        map.put("surfaceContainerLow", tokens.colorSurfaceContainerLow());
        map.put("surfaceContainer", tokens.colorSurfaceContainer());
        map.put("surfaceContainerHigh", tokens.colorSurfaceContainerHigh());
        map.put("surfaceContainerHighest", tokens.colorSurfaceContainerHighest());
        map.put("surfaceDim", tokens.colorSurfaceDim());
        map.put("surfaceBright", tokens.colorSurfaceBright());
        map.put("inverseSurface", tokens.colorInverseSurface());
        map.put("inverseOnSurface", tokens.colorInverseOnSurface());
        map.put("inversePrimary", tokens.colorInversePrimary());
        map.put("scrim", tokens.colorScrim());
        map.put("shadow", tokens.colorShadow());
        // Text drawn straight on the home wallpaper. colorOnSurface is
        // near-black in light mode but the default wall is dark in both
        // modes, so this role follows the wallpaper's sampled luminance
        // instead: white on dark walls, near-black on light ones
        // (CustomWallView samples and stores it; see Setting.isWallLight).
        map.put("onWallpaper", Setting.getOnWallpaperColor());
        map.put("onWallpaperVariant", Setting.getOnWallpaperVariantColor());
        return map;
    }

    /**
     * B8 relaunch mechanism: fire-and-forget route push to Dart. Used
     * for the early hint in onCreate() on engine reuse; the recorded
     * assertion lives in {@link #assertRouteIfNeeded()}. A no-op when
     * no engine exists.
     */
    private void sendRouteToDart(@NonNull String route) {
        FlutterEngine engine = FlutterEngineCache.getInstance().get(ENGINE_ID);
        if (engine == null) return;
        new MethodChannel(engine.getDartExecutor(), RELAUNCH_CHANNEL, StandardMethodCodec.INSTANCE)
                .invokeMethod(RELAUNCH_METHOD_SHOW_ROUTE, route);
    }

    /**
     * B8 relaunch mechanism: makes Dart show this Activity's route when
     * Dart is not already showing it for this Activity.
     *
     * <p>Sends when the asserted route differs from this Activity's
     * route (a newer screen redirected Dart, or this Activity is new
     * on a reused engine) or when another Activity instance owns the
     * assertion (rotation: the new instance re-asserts the same route
     * string, and Dart ignores the repeat, preserving family Navigator
     * depth). Skips when this Activity already owns the assertion for
     * its own route, so a plain resume after a native dialog or
     * sub-flow never disturbs the screen.
     */
    private void assertRouteIfNeeded() {
        if (mRoute.equals(sAssertedRoute) && sRouteOwnerToken == mRouteToken) {
            return;
        }
        sAssertedRoute = mRoute;
        sRouteOwnerToken = mRouteToken;
        sendRouteToDart(mRoute);
    }

    /**
     * B8 back stack (hazard H1, see docs/b8-back-stack-fix.md): the
     * pop-path assertion. It bypasses the equality guard in
     * {@link #assertRouteIfNeeded()} and always sends, while updating
     * {@code sAssertedRoute} and the ownership token exactly as a
     * forward assertion does (hazard H3: token discipline unchanged).
     * Dart's own same-route no-op in {@code _showRoute} never swallows
     * a pop: pop targets always differ from the asserted string,
     * because pushes are de-duplicated against the top and every
     * {@code mRoute} mutation records history — so no distinct reset
     * signal and no Dart-side change are needed on this path.
     */
    private void assertRouteForced() {
        sAssertedRoute = mRoute;
        sRouteOwnerToken = mRouteToken;
        sendRouteToDart(mRoute);
    }

    /**
     * B8 back stack: the one host root-back handler. Every Dart
     * root-back signal ({@code closeScreen} on both the C1 and B3
     * contracts) reaches here; the fragment's automatic back handling
     * forwards the press to Dart first, so Dart-internal back
     * (inner-Navigator pops, folder-up, dialog dismiss) runs before
     * this is ever consulted.
     *
     * <p>Order, mirroring the native {@code HomeActivity.onBackInvoked}
     * hierarchy: a screen stacked above another activity finishes to
     * reveal what is underneath (hazard H4 — native activities above
     * C1 are untouched); otherwise the history stack pops and the
     * previous route is asserted; a lone non-home entry returns home
     * (native: settings visible → vod home); back on home backgrounds
     * the app unconditionally (risk R1: there is no longer an in-app
     * exit path, and the M2 teardown does not run on home-back).
     */
    public void handleRootBack() {
        // Back on home backgrounds even when this instance is not the
        // task root: finishing here would reveal whatever sits
        // underneath — a buried C1 instance renders blank (its
        // FlutterView produces no frame when Dart already shows this
        // route; observed on the run-98 short-drama goHome + back
        // path), and a native screen underneath is not a home-back
        // target either. This is the documented home-back semantic
        // ("backgrounds the app unconditionally"); the task-root
        // branches below are unchanged.
        if (ROUTE_HOME.equals(mRoute) && !isTaskRoot()) {
            Util.moveToBackground(this);
            return;
        }
        if (!isTaskRoot()) {
            finish();
            return;
        }
        if (sRouteHistory.size() > 1) {
            sRouteHistory.remove(sRouteHistory.size() - 1);
            mRoute = sRouteHistory.get(sRouteHistory.size() - 1);
            assertRouteForced();
            return;
        }
        if (!ROUTE_HOME.equals(mRoute)) {
            mRoute = ROUTE_HOME;
            recordSwitch(ROUTE_HOME);
            assertRouteForced();
            return;
        }
        Util.moveToBackground(this);
    }

    /**
     * B8 B20: registers the Hk miniapp manager API through the mobile
     * registrar indirection. The registrar class exists only in the
     * mobile source set; on leanback Class.forName fails and this is
     * a silent no-op. The first call per engine creates the impl and
     * runs the Pigeon setUp; later calls (onCreate after rotation)
     * only rebind it to the current Activity.
     */
    private void registerB20(@NonNull BinaryMessenger messenger) {
        try {
            Class<?> registrar = Class.forName("com.github.maoyingshi.osc.tv.flutter.B20Registrar");
            registrar.getMethod("register", BinaryMessenger.class, AppCompatActivity.class)
                    .invoke(null, messenger, this);
        } catch (ClassNotFoundException ignored) {
            // Leanback build: no Hk miniapp manager, nothing to register.
        } catch (Exception e) {
            Log.w(TAG, "B20 register failed", e);
        }
    }

    /** B8 B20: drops the impl for this engine (engine destroy). No-op on leanback. */
    private void unregisterB20(@NonNull BinaryMessenger messenger) {
        try {
            Class<?> registrar = Class.forName("com.github.maoyingshi.osc.tv.flutter.B20Registrar");
            registrar.getMethod("unregister", BinaryMessenger.class)
                    .invoke(null, messenger);
        } catch (ClassNotFoundException ignored) {
            // Leanback build: nothing was registered.
        } catch (Exception e) {
            Log.w(TAG, "B20 unregister failed", e);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        // M6: manual unregister (this Activity is not a BaseActivity
        // subclass, so there is no automatic registration lifecycle).
        EventBus.getDefault().unregister(this);
        // M8: drop crash-recovery steps parked for this Activity, before
        // anything below can run them against a dead screen (mirrors
        // HomeActivity.onDestroy, which releases unconditionally first).
        PreviousProcessCrashRecovery.release(this);
        sLiveActivities.remove(this);
        // A cached engine outlives its fragment; destroy it only when
        // this Activity is really finishing AND no other C1 screen is
        // alive. In start-then-finish navigation the new Activity is
        // created (and added to sLiveActivities) before the old one is
        // destroyed, so destroying the engine here would kill the new
        // screen (G2). Rotation keeps the engine (isFinishing() is
        // false) as before.
        if (isFinishing() && sLiveActivities.isEmpty()) {
            // M2 + M9: home teardown, moved from HomeActivity.onDestroy
            // in the same order, under the same guard as the engine
            // destroy: rotation (orientation configChanges) and
            // start-then-finish navigation must never run it. The load
            // guard resets here: the configs below are cleared, so the
            // next home creation in this process must load again
            // (launcher re-entry after exit); without the reset the
            // once-guard would leave the relaunched home empty. The
            // completion marker resets with it, and queued waiters are
            // dropped: they belong to the dying engine and must never
            // fire against the next load.
            sConfigLoadStarted.set(false);
            synchronized (sConfigLoadWaiters) {
                sConfigLoadDone.set(false);
                sConfigLoadWaiters.clear();
            }
            LiveConfig.get().clear();
            VodConfig.get().clear("mobile-home-destroy");
            if (AutoBackupPolicy.shouldRun(
                    Setting.isAutoBackup(),
                    Setting.hasFileAccess(),
                    isFinishing(),
                    isChangingConfigurations())) {
                AppDatabase.autoBackup();
            }
            OkHttp.get().clear();
            Source.get().exit();
            Server.get().stop();
            FlutterEngine engine = FlutterEngineCache.getInstance().get(ENGINE_ID);
            if (engine != null) {
                // B8 B20: drop the Hk impl for this engine (its worker
                // is shut down, the dead Activity reference released).
                unregisterB20(engine.getDartExecutor());
                // B8 B21: drop the lab impl for this engine too.
                B21HostApiImpl.unregister(engine.getDartExecutor());
                // B8 B22: drop the short-drama impl for this engine too.
                B22HostApiImpl.unregister(engine.getDartExecutor());
                FlutterEngineCache.getInstance().remove(ENGINE_ID);
                engine.destroy();
            }
            // B8 relaunch: no engine, no assertion; the next engine
            // records its creation route in ensureFlutterEngine().
            // B8 back stack: the history belongs to the dying engine
            // too — the next entry seeds it fresh in onCreate.
            sAssertedRoute = null;
            sRouteOwnerToken = null;
            sRouteHistory.clear();
        }
    }

    @Override
    protected void onPostResume() {
        super.onPostResume();
        // B8 relaunch: a buried Activity coming back to the foreground
        // re-asserts its route — a newer C1 screen may have redirected
        // Dart to another route while this one was underneath (the
        // scheme-B stack: Flutter home, native drama page, Flutter
        // drama page). A no-op when this Activity already owns the
        // assertion for its own route.
        assertRouteIfNeeded();
        if (flutterFragment != null) {
            flutterFragment.onPostResume();
        }
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // B8 delete-native phase 3 (§3.3): singleTop re-entry. The
        // action is handled like HomeActivity.onNewIntent (crash-gated);
        // the route is updated from EXTRA_ROUTE, or reset to HOME for a
        // launcher re-entry. VIEW/SEND/SEARCH intents keep the current
        // route: they push another activity on top, and the screen
        // underneath must not reset. A nav_position extra is owned by
        // handleAction (it may run later, behind the crash gate), so it
        // suppresses the HOME default here.
        boolean hasNavPosition = intent.hasExtra(EXTRA_NAV_POSITION);
        checkAction(intent);
        String route = intent.getStringExtra(EXTRA_ROUTE);
        if (route != null) {
            mRoute = route;
            // B8 back stack: a switch-marked intent (FlutterNav
            // openHomeAt/goHome) resets the history; every other
            // arrival pushes. onNewIntent only fires when this
            // instance is the topmost activity, so the arrival comes
            // from this C1 screen (or a host call bound to it).
            if (intent.getBooleanExtra(EXTRA_HISTORY_SWITCH, false)) {
                recordSwitch(route);
            } else {
                recordPush(route);
            }
        } else if (!hasNavPosition
                && (Intent.ACTION_MAIN.equals(intent.getAction()) || intent.getAction() == null)) {
            mRoute = ROUTE_HOME;
            // B8 back stack: a launcher re-entry resets to home.
            recordSwitch(ROUTE_HOME);
        }
        assertRouteIfNeeded();
        if (flutterFragment != null) {
            flutterFragment.onNewIntent(intent);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
            @NonNull int[] grantResults) {
        if (flutterFragment != null) {
            flutterFragment.onRequestPermissionsResult(requestCode, permissions, grantResults);
        } else {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (flutterFragment != null) {
            flutterFragment.onActivityResult(requestCode, resultCode, data);
        }
        // Home-theme export: write the pending theme source (or the
        // pending theme .zip bytes) to the document the user picked
        // in the CREATE_DOCUMENT dialog.
        if (requestCode == REQUEST_EXPORT_THEME && pendingThemeExport != null) {
            MethodChannel.Result exportResult = pendingThemeExport;
            String exportText = pendingThemeExportText;
            byte[] exportBytes = pendingThemeExportBytes;
            pendingThemeExport = null;
            pendingThemeExportText = null;
            pendingThemeExportBytes = null;
            if (resultCode == Activity.RESULT_OK && data != null && data.getData() != null) {
                try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
                    if (exportBytes != null) out.write(exportBytes);
                    else if (exportText != null) out.write(exportText.getBytes(StandardCharsets.UTF_8));
                    exportResult.success(true);
                } catch (Exception e) {
                    exportResult.error("export_failed", "写入文件失败", null);
                }
            } else {
                exportResult.success(false);
            }
        }
        // B8 B21: the lab file picker (LabFilePicker SAF codes from
        // 3000) and the lab import / local-config picks (B21
        // REQUEST_IMPORT / REQUEST_LOCAL_CONFIG) both arrive here as
        // classic results; forward them to the B21 impl bound to this
        // engine. LabFilePicker ignores unknown codes.
        LabFilePicker.onActivityResult(requestCode, resultCode, data);
        FlutterEngine cached = FlutterEngineCache.getInstance().get(ENGINE_ID);
        if (cached != null) {
            B21HostApiImpl.onActivityResult(cached.getDartExecutor(), requestCode, resultCode, data);
        }
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (flutterFragment != null) {
            flutterFragment.onUserLeaveHint();
        }
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (flutterFragment != null) {
            flutterFragment.onTrimMemory(level);
        }
    }
}
