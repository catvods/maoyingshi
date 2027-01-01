import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show Offset, PointerDeviceKind;

import 'package:flutter/gestures.dart'
    show Velocity, VelocityTracker, kTouchSlop;
import 'package:material_ui/material_ui.dart';

import 'main.dart';
import 'pigeon/b21_lab_messages.g.dart';
import 'pigeon/c1_messages.g.dart';
import 'ui_glass.dart';
import 'ui_style.dart';
import 'widgets/poster_loader.dart';

/// B8 B21: the mobile lab list + detail pages (native LabActivity,
/// 940 lines, + LabDetailActivity, 435 lines) as the `/lab` family
/// route on the shared C1 engine, with an in-family Navigator (plan
/// §4.4, B3 precedent): the list is the initial page, a package tap
/// pushes the detail page, and the system back key pops the detail
/// first (then closes the screen through C1HostApi.closeScreen).
///
/// The list shows the lab groups (all / local source / miniapp /
/// lab.json groups) with one package list per group, plus the
/// mobile-only embedded local-source and miniapp lists. The detail
/// page shows one package's install state, download / uninstall
/// buttons, and its command list with run/stop rows. Everything
/// that executes (install, uninstall, run, terminal, export,
/// settings save) is 100% host-side: Dart only sends action
/// requests and renders the @async snapshots (host completes exactly
/// once per call, 60s watchdog on the config-loading calls).
///
/// The terminal and output pages stay native (plan §6 P4): the
/// detail page's terminal button and the command sheet's output
/// button open the native Activities through the host. The command
/// sheet, the add/edit-command dialog, the reset-commands confirm
/// dialog, the install progress dialog and the about dialog are all
/// native dialogs opened host-side; Dart never re-implements them.
///
/// Refresh model (plan §4.6): initial load + resumed refetch +
/// pull-to-refresh, plus a 2s poll on both pages while mounted
/// (the native detail page polls updateButtons every 2s; the list
/// page polls too because the host has no EventChannel and the
/// auto-install dialogs + background installs would otherwise leave
/// stale rows behind). The file/dir pickers wait on the user, so
/// they use the B19 500ms pick polling instead of a watchdog.
class B21LabPage extends StatefulWidget {
  const B21LabPage({super.key});

  @override
  State<B21LabPage> createState() => _B21LabPageState();
}

class _B21LabPageState extends State<B21LabPage> {
  final GlobalKey<NavigatorState> _navigatorKey = GlobalKey<NavigatorState>();
  final C1HostApi _c1Api = C1HostApi();

  void _handleBack() {
    final NavigatorState? navigator = _navigatorKey.currentState;
    if (navigator != null && navigator.canPop()) {
      navigator.pop();
      return;
    }
    try {
      _c1Api.closeScreen();
    } catch (_) {
      // The screen is going away; a close failure changes nothing.
    }
  }

  /// Builds one lab route, keeping the caller's [RouteSettings] on
  /// the route so its name survives (the family shell in B3 relies on
  /// the same practice for member tracking).
  Route<dynamic> _generateRoute(RouteSettings settings) {
    if (settings.name == '/detail') {
      final String name =
          settings.arguments is String ? settings.arguments as String : '';
      return MaterialPageRoute(
        settings: settings,
        builder: (_) => _B21LabDetailView(
          name: name,
          onBack: _handleBack,
        ),
      );
    }
    return MaterialPageRoute(
      settings: settings,
      builder: (_) => _B21LabListView(onBack: _handleBack),
    );
  }

  @override

  Widget build(BuildContext context) {
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (bool didPop, Object? result) {
        if (didPop) return;
        _handleBack();
      },
      child: Navigator(
        key: _navigatorKey,
        // The group sheet is shown from inside this Navigator
        // (showModalBottomSheet defaults to the nearest one), so
        // the root observer alone never sees it and the shell bar
        // covers it; the shared observer reports inner modals too.
        observers: <NavigatorObserver>[shellModalObserver],
        initialRoute: '/list',
        // Exactly one initial route. The framework's default initial
        // routes split '/list' into '/' + '/list' and push BOTH; the
        // '/' route lands in the generator's default branch, which
        // also builds the list view — so a phantom twin of the list
        // sat under the real one, the first back press popped the
        // real list onto its identical twin (nothing visibly
        // happened), and only the second press closed the screen.
        onGenerateInitialRoutes:
            (NavigatorState navigator, String routeName) =>
                <Route<dynamic>>[
          _generateRoute(RouteSettings(name: routeName)),
        ],
        onGenerateRoute: _generateRoute,
      ),
    );
  }
}

// ------------------------------------------------------------------
// List page
// ------------------------------------------------------------------

class _B21LabListView extends StatefulWidget {
  const _B21LabListView({required this.onBack});

  final VoidCallback onBack;

  @override
  State<_B21LabListView> createState() => _B21LabListViewState();
}

class _B21LabListViewState extends State<_B21LabListView>
    with WidgetsBindingObserver, SingleTickerProviderStateMixin {
  final B21HostApi _api = B21HostApi();

  B21LabShell? _shell;
  List<B21LabGroup> _groups = <B21LabGroup>[];
  List<B21LabPackage> _packages = <B21LabPackage>[];
  List<B21LabSite> _localSources = <B21LabSite>[];
  List<B21LabSite> _miniappSites = <B21LabSite>[];

  /// "本地源弹窗" switch (Setting.isLocalSourceDialog(), default
  /// true), from the latest list snapshot. Defaults to true so the
  /// first paint before the first snapshot matches the Setting
  /// default; _applyList() refreshes it on every snapshot (the 2s
  /// poll included). The switch row at the top of the local-source
  /// group flips it through toggleLocalSourceDialog(): before that
  /// row existed, Setting.putLocalSourceDialog had no caller at all
  /// and the switch was read-only (stuck at the default on).
  bool _isLocalSourceDialog = true;

  /// Host-resolved title / on-off text of the switch row
  /// (R.string.setting_local_source_dialog, R.string.setting_on /
  /// R.string.setting_off), from the latest list snapshot.
  String _localSourceDialogTitle = '';
  String _currentGroup = 'all';

  /// 实验室三区（用户 2026-12-28 定）：0 本地源 / 1 插件 / 2 模块。
  /// 本地源区是原本地源分组的全部功能；插件区是原实验室包分组
  /// 筛选与包列表（全部/运行环境/工具插件/…）；模块区是后来引进
  /// 的 VodPlus 模块（扩展模块管理 + 模块市场），不是可选模块化
  /// 组件（MPV/Python 等仍在设置「组件」行）。
  int _zone = 0;
  List<B21VpModule> _vpModules = const <B21VpModule>[];
  bool _vpLoaded = false;
  bool _vpRefreshing = false;

  /// Last _loadVpModules failure, shown in the module zone with
  /// a retry button instead of masquerading as 「暂无已装模块」.
  /// The 2s poll keeps retrying in the background and clears it
  /// on the first success.
  String? _vpError;

  /// Scroll offsets per zone/group (PageStorageKeys on each
  /// zone list): switching zones/groups and coming back keeps
  /// the position instead of jumping to the top. Own bucket so
  /// retention does not depend on an ancestor PageStorage.
  final PageStorageBucket _scrollBucket = PageStorageBucket();
  static const List<String> _zoneLabels = <String>['本地源', '插件', '模块'];
  bool _loading = true;
  bool _busy = false;
  String? _errorText;
  bool _refreshing = false;

  /// 2s poll (see the file header): the host has no EventChannel,
  /// and the auto-install dialogs + background installs would
  /// otherwise leave stale rows behind. The poll calls getLabList(),
  /// which builds from the cached root after the first load.
  Timer? _pollTimer;

  /// File/dir-pick + scan polling (B19 precedent): while a pick or
  /// a local-dir scan is in flight, getLabList() is polled every
  /// 500ms; the poll stops when the pick epoch moves and the state
  /// is idle again, or after 10 minutes.
  Timer? _pickTimer;
  int _pickTicks = 0;
  int _lastPickEpoch = 0;

  // Content-area group swipe (native LabActivity GroupSwipeListener
  // port, see docs/b8-lab-swipe-fix.md): a Listener observes pointer
  // events without entering the gesture arena, so vertical scrolling,
  // pull-to-refresh and card taps are unaffected by construction.
  // The drag offset lives in a ValueNotifier, so pointer moves never
  // call setState or rebuild the list — only the Transform wrapper
  // rebuilds.
  final ValueNotifier<double> _swipeOffset = ValueNotifier<double>(0);
  late final AnimationController _settleController;
  final Tween<double> _swipeTween = Tween<double>(begin: 0.0, end: 0.0);
  late final Animation<double> _settleAnimation;
  int? _swipePointer;
  Offset? _swipeDownPosition;
  VelocityTracker? _swipeTracker;
  double _swipeBaseX = 0;
  bool _swipeHorizontal = false;
  bool _swipeVertical = false;
  int _swipeFlingDelta = 0;

  /// Group the swipe offset is synced to: a group change from any
  /// path other than the swipe settle (chip tap, snapshot group
  /// reset) drops a stale offset in build(), mirroring native
  /// render() zeroing translationX on content swap.
  String _swipeGroup = '0:all';

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _settleController = AnimationController(vsync: this);
    _settleAnimation = _swipeTween.animate(
      CurvedAnimation(
        parent: _settleController,
        curve: Curves.decelerate,
      ),
    );
    _settleAnimation.addListener(() {
      _swipeOffset.value = _settleAnimation.value;
    });
    _loadInitial();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _pollTimer?.cancel();
    _pickTimer?.cancel();
    _settleController.dispose();
    _swipeOffset.dispose();
    try {
      _api.disposeLab();
    } catch (_) {
      // The page is going away; a dispose failure changes nothing.
    }
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // Plan §4.6: refetch on resumed (native refreshes in onResume).
    // Only when a list is already shown; the initial load covers the
    // fresh case.
    if (state == AppLifecycleState.resumed && !_loading) {
      _refresh();
      // Returning from the module market / import picker / a
      // module's own page (install, enable/disable, uninstall all
      // happen in native activities that startActivity and return
      // at once, so _openEntry's await completes before the user
      // does anything): the installed list must re-read on return,
      // not only when the zone chip is tapped again.
      if (_vpLoaded || _zone == 2) _loadVpModules();
    }
  }

  Future<void> _loadInitial() async {
    try {
      final B21LabShell shell = await _api.getLabShell();
      if (!mounted) return;
      setState(() => _shell = shell);
    } catch (_) {
      // Chrome is static text; the snapshot carries its own error
      // state, so a shell failure does not block the page.
    }
    await _refresh();
    _pollTimer = Timer.periodic(const Duration(seconds: 2), (_) {
      if (!_refreshing && mounted) _refresh();
    });
  }

  Future<void> _refresh() async {
    if (_refreshing) return;
    _refreshing = true;
    // The 2s poll drives _refresh: keep the module zone's
    // installed list on the same cadence once it has been shown,
    // so a market install / import / uninstall done in a native
    // activity is reflected without leaving and re-entering the
    // zone. _loadVpModules is cheap (in-memory store records).
    if (_vpLoaded || _zone == 2) _loadVpModules();
    try {
      final B21LabList list = await _api.getLabList();
      if (!mounted) return;
      _applyList(list);
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _errorText = e.toString();
      });
    } finally {
      _refreshing = false;
    }
  }

  Future<void> _reload() async {
    if (_refreshing) return;
    _refreshing = true;
    if (_vpLoaded || _zone == 2) _loadVpModules();
    try {
      final B21LabList list = await _api.reloadLabList();
      if (!mounted) return;
      _applyList(list);
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _errorText = e.toString();
      });
    } finally {
      _refreshing = false;
    }
  }

  void _applyList(B21LabList list) {
    final bool pickChanged = list.pickEpoch != _lastPickEpoch;
    final bool pickDone = pickChanged && list.pickState == 'idle';
    setState(() {
      _loading = false;
      _groups = list.groups;
      _packages = list.packages;
      _localSources = list.localSources;
      _miniappSites = list.miniappSites;
      _isLocalSourceDialog = list.isLocalSourceDialog;
      _localSourceDialogTitle = list.localSourceDialogTitle;
      _errorText = list.loadErrorText.isEmpty ? null : list.loadErrorText;
      // _currentGroup only ever names a plugin-zone package group
      // now (the local-source group lives in its own zone), so a
      // stale local-source id from before the reorganisation — or a
      // group that disappeared — resets to the first package group.
      final List<B21LabGroup> pluginGroups = list.groups
          .where((B21LabGroup g) => g.id != '__local_source__')
          .toList();
      if (pluginGroups.isNotEmpty &&
          !pluginGroups.any((B21LabGroup g) => g.id == _currentGroup)) {
        _currentGroup = pluginGroups.first.id;
      }
      _lastPickEpoch = list.pickEpoch;
      if (pickDone) _pickTimer?.cancel();
    });
    // A pick outcome (imported / scanned) toasts its pickMessage;
    // anything else toasts the one-shot notice from the action that
    // produced this snapshot. Plain polls carry both empty.
    if (pickDone) {
      _showNotice(list.pickMessage);
    } else {
      _showNotice(list.noticeText);
    }
  }

  void _showNotice(String notice) {
    if (notice.isEmpty || !mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(notice)),
    );
  }

  void _startPickPoll() {
    _pickTimer?.cancel();
    _pickTicks = 0;
    _pickTimer = Timer.periodic(const Duration(milliseconds: 500), (_) {
      _pickTicks++;
      // 10-minute cap: the user may never come back from the picker.
      if (_pickTicks > 1200) {
        _pickTimer?.cancel();
        return;
      }
      _refresh();
    });
  }

  /// Package groups shown in the plugin zone (all + lab.json
  /// groups); the local-source group is its own zone now.
  List<B21LabGroup> get _pluginGroups => _groups
      .where((B21LabGroup g) => g.id != '__local_source__')
      .toList();

  void _switchGroup(int delta) {
    final List<B21LabGroup> groups = _pluginGroups;
    if (groups.isEmpty) return;
    int index = groups.indexWhere((B21LabGroup g) => g.id == _currentGroup);
    if (index < 0) index = 0;
    final int next = index + delta;
    if (next < 0 || next >= groups.length) return;
    setState(() => _currentGroup = groups[next].id);
  }

  /// Content swipe: inside the plugin zone it switches package
  /// groups (the native behaviour); in the local-source and module
  /// zones it switches zones, so a swipe never lands on a group
  /// that belongs to another zone.
  bool _hasSwipeTarget(int delta) {
    if (_zone == 1) return _hasGroup(delta);
    final int next = _zone + delta;
    return next >= 0 && next < _zoneLabels.length;
  }

  void _switchSwipeTarget(int delta) {
    if (_zone == 1) {
      _switchGroup(delta);
    } else {
      setState(() => _zone = _zone + delta);
      if (_zone == 2) _loadVpModules();
    }
  }

  // ----------------------------------------------------------------
  // Content-area group swipe (native GroupSwipeListener port)
  // ----------------------------------------------------------------

  /// Whether a group exists in the swipe direction (+1 next, -1
  /// previous); native LabActivity.hasGroup.
  bool _hasGroup(int delta) {
    final List<B21LabGroup> groups = _pluginGroups;
    if (groups.isEmpty) return false;
    int index =
        groups.indexWhere((B21LabGroup g) => g.id == _currentGroup);
    if (index < 0) index = 0;
    final int next = index + delta;
    return next >= 0 && next < groups.length;
  }

  void _onSwipePointerDown(PointerDownEvent event) {
    // Track the first pointer only; a second finger never disturbs
    // the drag in progress.
    if (_swipePointer != null) return;
    _swipePointer = event.pointer;
    // A new gesture interrupts a running settle animation and
    // continues from the current offset, without a jump (native
    // onDown: animate().cancel() + swipeDragBaseX).
    _settleController.stop();
    _swipeBaseX = _swipeOffset.value;
    _swipeDownPosition = event.position;
    _swipeHorizontal = false;
    _swipeVertical = false;
    _swipeFlingDelta = 0;
    _swipeTracker = VelocityTracker.withKind(PointerDeviceKind.touch)
      ..addPosition(event.timeStamp, event.position);
  }

  void _onSwipePointerMove(PointerMoveEvent event) {
    final Offset? down = _swipeDownPosition;
    if (event.pointer != _swipePointer || down == null) return;
    _swipeTracker?.addPosition(event.timeStamp, event.position);
    if (_swipeVertical) return;
    final Offset delta = event.position - down;
    if (!_swipeHorizontal) {
      // Direction lock on the first significant move (native
      // onScroll): horizontal wins only if |dx| > slop and
      // |dx| > |dy|; otherwise vertical locks and the drag is left
      // to the list.
      if (delta.dx.abs() > kTouchSlop &&
          delta.dx.abs() > delta.dy.abs()) {
        _swipeHorizontal = true;
      } else if (delta.dy.abs() > kTouchSlop &&
          delta.dy.abs() > delta.dx.abs()) {
        _swipeVertical = true;
        return;
      } else {
        return;
      }
    }
    // Follow the finger; at the ends (no group in that direction)
    // the 0.35 resistance hints at the end without crossing it.
    // The offset is clamped to one screen width, as native does.
    final double width = MediaQuery.sizeOf(context).width;
    final double raw = _swipeBaseX + delta.dx;
    double tx = raw;
    if ((raw < 0 && !_hasSwipeTarget(1)) || (raw > 0 && !_hasSwipeTarget(-1))) {
      tx = _swipeBaseX + (raw - _swipeBaseX) * 0.35;
    }
    _swipeOffset.value = tx.clamp(-width, width);
  }

  void _onSwipePointerUp(PointerUpEvent event) {
    final Offset? down = _swipeDownPosition;
    if (event.pointer != _swipePointer || down == null) return;
    _swipePointer = null;
    _swipeDownPosition = null;
    // Fling (native onFling): recorded, direction from the total
    // displacement sign, settled on release together with the
    // displacement fallback. Requires a fast horizontal-dominant
    // release and at least 50dp of travel.
    final VelocityTracker? tracker = _swipeTracker;
    _swipeTracker = null;
    if (tracker != null) {
      final Velocity velocity = tracker.getVelocity();
      final double vx = velocity.pixelsPerSecond.dx;
      final double vy = velocity.pixelsPerSecond.dy;
      final double dx = event.position.dx - down.dx;
      if (vx.abs() > 500 && vx.abs() > vy.abs() && dx.abs() > 50) {
        _swipeFlingDelta = dx < 0 ? 1 : -1;
      }
    }
    _settleSwipe();
  }

  void _onSwipePointerCancel(PointerCancelEvent event) {
    if (event.pointer != _swipePointer) return;
    _swipePointer = null;
    _swipeDownPosition = null;
    _swipeTracker = null;
    _swipeFlingDelta = 0;
    _bounceSwipeBack();
  }

  /// Release settlement (native settleSwipe): fling first, else the
  /// displacement over max(120dp, 1/4 screen width). Over threshold
  /// the new group slides in once (~220ms) from the gesture
  /// direction; otherwise it bounces back (~180ms).
  void _settleSwipe() {
    int delta = _swipeFlingDelta;
    _swipeFlingDelta = 0;
    if (delta == 0 && _swipeHorizontal) {
      final double tx = _swipeOffset.value;
      final double threshold =
          math.max(120.0, MediaQuery.sizeOf(context).width / 4);
      if (tx < -threshold) {
        delta = 1;
      } else if (tx > threshold) {
        delta = -1;
      }
    }
    if (delta == 0 || !_hasSwipeTarget(delta)) {
      _bounceSwipeBack();
      return;
    }
    final double width = MediaQuery.sizeOf(context).width;
    final double enterX = delta > 0 ? width : -width;
    _switchSwipeTarget(delta);
    _swipeGroup = '$_zone:$_currentGroup';
    _animateSwipeOffset(
      0,
      const Duration(milliseconds: 220),
      from: enterX,
    );
  }

  void _bounceSwipeBack() {
    _swipeFlingDelta = 0;
    _animateSwipeOffset(0, const Duration(milliseconds: 180));
  }

  void _animateSwipeOffset(
    double target,
    Duration duration, {
    double? from,
  }) {
    _settleController.stop();
    final double start = from ?? _swipeOffset.value;
    _swipeOffset.value = start;
    _swipeTween.begin = start;
    _swipeTween.end = target;
    _settleController.duration = duration;
    _settleController.forward(from: 0);
  }

  List<B21LabPackage> get _visiblePackages {
    if (_currentGroup == 'all') return _packages;
    return _packages
        .where((B21LabPackage p) => p.groupId == _currentGroup)
        .toList();
  }

  bool get _isMiniappGroup => _currentGroup == '__miniapp__';

  // ----------------------------------------------------------------
  // Toolbar actions (native LabActivity menu, per current group)
  // ----------------------------------------------------------------

  void _onAddPressed() {
    // Toolbar "+": local-source zone opens the local-source dialog,
    // miniapp group opens the miniapp manager, other plugin groups
    // open the import dialog. Hidden in the module zone.
    if (_zone == 0) {
      try {
        _api.openLabLocalSourceDialog();
      } catch (_) {}
      return;
    }
    if (_isMiniappGroup) {
      try {
        _api.openLabMiniappManager();
      } catch (_) {}
      return;
    }
    _showImportDialog();
  }

  void _onHelpPressed() {
    try {
      _api.openLabAbout();
    } catch (_) {}
  }

  void _onSettingsPressed() {
    _showLabSettingsDialog();
  }

  void _onScanPressed() {
    _startPickPoll();
    try {
      _api.pickLabLocalSourceDir();
    } catch (_) {}
  }

  Future<void> _showImportDialog() async {
    final B21LabShell? shell = _shell;
    if (shell == null) return;
    final TextEditingController input = TextEditingController();
    String dialogError = '';
    final bool? imported = await showDialog<bool>(
      context: context,
      barrierColor: glassBarrierColor(),
      builder: (BuildContext context) {
        return StatefulBuilder(
          builder: (BuildContext context, StateSetter setDialogState) {
            return glassDialog(
              context: context,
              solidColor: Theme.of(context).colorScheme.surfaceContainerHigh,
              child: GlassDialogShell(
                title: Text(shell.importTitle),
                content: SingleChildScrollView(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(shell.importHint),
                      const SizedBox(height: 12),
                      TextField(
                        controller: input,
                        minLines: 4,
                        maxLines: 8,
                        style: const TextStyle(fontFamily: 'monospace'),
                        decoration: InputDecoration(
                          hintText: shell.importPlaceholder,
                          errorText:
                              dialogError.isEmpty ? null : dialogError,
                        ),
                      ),
                      const SizedBox(height: 8),
                      TextButton(
                        onPressed: () {
                          Navigator.of(context).pop(false);
                          _startPickPoll();
                          try {
                            _api.requestLabImportFile();
                          } catch (_) {}
                        },
                        child: Text(shell.importSelectFileLabel),
                      ),
                    ],
                  ),
                ),
                actions: [
                  TextButton(
                    onPressed: () => Navigator.of(context).pop(false),
                    child: Text(shell.cancelLabel),
                  ),
                  FilledButton(
                    style: FilledButton.styleFrom(
                      side: glassFrameSide(context),
                      backgroundColor: glassButtonColor(
                        context,
                        Theme.of(context).colorScheme.primary,
                      ),
                    ),
                    onPressed: () async {
                      final B21LabImportDecode decoded =
                          await _api.decodeLabImport(input.text);
                      if (!mounted) return;
                      if (decoded.errorText.isNotEmpty) {
                        // Native toasts "无效的导入数据" and keeps the
                        // dialog open; Dart keeps it open with the same
                        // text inline.
                        setDialogState(
                          () => dialogError = decoded.errorText,
                        );
                        return;
                      }
                      try {
                        final B21LabList list =
                            await _api.importLabPackage(decoded.json);
                        if (!mounted) return;
                        Navigator.of(context).pop(true);
                        _applyList(list);
                      } catch (e) {
                        if (!mounted) return;
                        setDialogState(() => dialogError = e.toString());
                      }
                    },
                    child: Text(shell.importButtonLabel),
                  ),
                ],
              ),
            );
          },
        );
      },
    );
    input.dispose();
    if (imported != true) return;
  }

  Future<void> _showLabSettingsDialog() async {
    final B21LabShell? shell = _shell;
    if (shell == null) return;
    B21LabSettings settings;
    try {
      settings = await _api.getLabSettings();
    } catch (e) {
      _showNotice(e.toString());
      return;
    }
    int source = settings.source;
    bool foreground = settings.foreground;
    bool battery = settings.battery;
    bool globalProxy = settings.globalProxy;
    int lastPickEpoch = settings.pickEpoch;
    // Controllers live for the whole dialog (created once here, not
    // in the builder — rebuilding on a switch toggle must not reset
    // the typed text or the cursor).
    final TextEditingController urlController =
        TextEditingController(text: settings.url);
    final TextEditingController localPathController =
        TextEditingController(text: settings.localPath);
    final TextEditingController rootController =
        TextEditingController(text: settings.rootOverride);
    final TextEditingController proxyPortController =
        TextEditingController(text: settings.proxyPort.toString());
    final TextEditingController proxyNoProxyController =
        TextEditingController(text: settings.proxyNoProxy);
    Timer? settingsPickTimer;
    final bool? saved = await showDialog<bool>(
      context: context,
      barrierColor: glassBarrierColor(),
      builder: (BuildContext context) {
        return StatefulBuilder(
          builder: (BuildContext context, StateSetter setDialogState) {
            settingsPickTimer ??=
                Timer.periodic(const Duration(milliseconds: 500), (_) async {
              if (!mounted) return;
              try {
                final B21LabSettings current =
                    await _api.getLabSettings();
                if (current.pickEpoch != lastPickEpoch &&
                    current.pickState == 'idle') {
                  lastPickEpoch = current.pickEpoch;
                  if (current.pickMessage.isNotEmpty) {
                    // Picking a local config file switches the source
                    // to local immediately (native onActivityResult);
                    // the dialog stays open and shows the new path.
                    setDialogState(() {
                      localPathController.text = current.pickMessage;
                      source = 0;
                    });
                    _refresh();
                  }
                }
              } catch (_) {}
            });
            final bool isUrl = source == 1;
            return glassDialog(
              context: context,
              solidColor: Theme.of(context).colorScheme.surfaceContainerHigh,
              child: GlassDialogShell(
                title: Text(settings.title),
                content: SingleChildScrollView(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(settings.sourceHint),
                      const SizedBox(height: 12),
                      DropdownButton<int>(
                        value: source,
                        isExpanded: true,
                        hint: Text(settings.sourceDropdownHint),
                        items: [
                          DropdownMenuItem<int>(
                            value: 0,
                            child: Text(settings.sourceLocalLabel),
                          ),
                          DropdownMenuItem<int>(
                            value: 1,
                            child: Text(settings.sourceUrlLabel),
                          ),
                        ],
                        onChanged: (int? value) {
                          if (value == null) return;
                          setDialogState(() => source = value);
                        },
                      ),
                      const SizedBox(height: 8),
                      Row(
                        children: [
                          Expanded(
                            child: TextField(
                              controller: isUrl
                                  ? urlController
                                  : localPathController,
                              readOnly: !isUrl,
                              decoration: InputDecoration(
                                hintText: isUrl
                                    ? settings.urlHint
                                    : settings.localPathHint,
                              ),
                            ),
                          ),
                          if (!isUrl)
                            IconButton(
                              icon: const Icon(Icons.folder_open),
                              onPressed: () {
                                try {
                                  _api.requestLabLocalConfigFile();
                                } catch (_) {}
                              },
                            ),
                        ],
                      ),
                      const SizedBox(height: 8),
                      TextField(
                        controller: rootController,
                        decoration: InputDecoration(
                          hintText: settings.rootHint,
                        ),
                      ),
                      ListTile(
                        title: Text(settings.foregroundTitle),
                        subtitle: Text(settings.foregroundHint),
                        trailing: UiStyleSwitch(
                          value: foreground,
                          onChanged: (bool value) =>
                              setDialogState(() => foreground = value),
                        ),
                        onTap: () =>
                            setDialogState(() => foreground = !foreground),
                      ),
                      ListTile(
                        title: Text(settings.batteryTitle),
                        subtitle: Text(settings.batteryHint),
                        trailing: UiStyleSwitch(
                          value: battery,
                          onChanged: (bool value) =>
                              setDialogState(() => battery = value),
                        ),
                        onTap: () =>
                            setDialogState(() => battery = !battery),
                      ),
                      ListTile(
                        title: Text(settings.proxyTitle),
                        subtitle: Text(settings.proxyHint),
                        trailing: UiStyleSwitch(
                          value: globalProxy,
                          onChanged: (bool value) =>
                              setDialogState(() => globalProxy = value),
                        ),
                        onTap: () =>
                            setDialogState(() => globalProxy = !globalProxy),
                      ),
                      if (globalProxy) ...[
                        TextField(
                          controller: proxyPortController,
                          keyboardType: TextInputType.number,
                          decoration: InputDecoration(
                            hintText: settings.proxyPortHint,
                          ),
                        ),
                        const SizedBox(height: 8),
                        TextField(
                          controller: proxyNoProxyController,
                          decoration: InputDecoration(
                            hintText: settings.proxyNoProxyHint,
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
                actions: [
                  TextButton(
                    onPressed: () => Navigator.of(context).pop(false),
                    child: Text(settings.cancelLabel),
                  ),
                  FilledButton(
                    style: FilledButton.styleFrom(
                      side: glassFrameSide(context),
                      backgroundColor: glassButtonColor(
                        context,
                        Theme.of(context).colorScheme.primary,
                      ),
                    ),
                    onPressed: () async {
                      final int port = int.tryParse(
                              proxyPortController.text.trim()) ??
                          7890;
                      try {
                        final B21LabList list = await _api.saveLabSettings(
                          B21LabSettingsInput(
                            source: source,
                            url: urlController.text.trim(),
                            localPath: localPathController.text,
                            rootOverride: rootController.text.trim(),
                            foreground: foreground,
                            battery: battery,
                            globalProxy: globalProxy,
                            proxyPort: port,
                            proxyNoProxy: proxyNoProxyController.text.trim(),
                          ),
                        );
                        if (!mounted) return;
                        Navigator.of(context).pop(true);
                        _applyList(list);
                      } catch (e) {
                        if (!mounted) return;
                        _showNotice(e.toString());
                      }
                    },
                    child: Text(settings.saveLabel),
                  ),
                ],
              ),
            );
          },
        );
      },
    );
    settingsPickTimer?.cancel();
    urlController.dispose();
    localPathController.dispose();
    rootController.dispose();
    proxyPortController.dispose();
    proxyNoProxyController.dispose();
    if (saved != true) return;
  }

  void _showGroupSheet() {
    if (_pluginGroups.isEmpty) return;
    showModalBottomSheet<void>(
      context: context,
      barrierColor: glassBarrierColor(),
      backgroundColor: Colors.transparent,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(
          top: Radius.circular(uiStyle.value.tokens.sheetRadius),
        ),
      ),
      builder: (BuildContext context) {
        return glassSheet(
          context: context,
          child: ListView(
            shrinkWrap: true,
            children: _pluginGroups.map((B21LabGroup group) {
              final bool selected = group.id == _currentGroup;
              return ListTile(
                title: Text(group.name),
                trailing: selected ? const Icon(Icons.check) : null,
                onTap: () {
                  setState(() => _currentGroup = group.id);
                  Navigator.of(context).pop();
                },
              );
            }).toList(),
          ),
        );
      },
    );
  }

  Future<void> _toggleLocalSourceDialog() async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await _api.toggleLocalSourceDialog();
      if (!mounted) return;
      await _reload();
    } catch (_) {
      // Toggle failure leaves the switch as the last snapshot
      // reported it; a _reload failure surfaces via _errorText.
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _deleteLocalSource(B21LabSite site) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      final B21LabList list = await _api.deleteLabLocalSource(site.key);
      if (!mounted) return;
      _applyList(list);
    } catch (e) {
      if (!mounted) return;
      _showNotice(e.toString());
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _deleteMiniapp(B21LabSite site) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      final B21LabList list = await _api.deleteLabMiniapp(site.key);
      if (!mounted) return;
      _applyList(list);
    } catch (e) {
      if (!mounted) return;
      _showNotice(e.toString());
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _openPackage(B21LabPackage package) {
    Navigator.of(context).pushNamed('/detail', arguments: package.name);
  }

  Color _statusColor(String kind) {
    switch (kind) {
      case 'running':
        return Colors.green;
      case 'installed':
        return Colors.blue;
      case 'unavailable':
        return Colors.grey;
      case 'not_installed':
      default:
        return Colors.orange;
    }
  }

  Widget _packageIcon(String iconUrl) {
    const Widget placeholder = CircleAvatar(
      child: Icon(Icons.extension),
    );
    if (iconUrl.isEmpty) return placeholder;
    return ClipRRect(
      borderRadius: BorderRadius.circular(8),
      child: PosterImage(
        url: iconUrl,
        width: 48,
        height: 48,
        fit: BoxFit.cover,
        placeholder: placeholder,
        showRetryHint: false,
        maxDecodeWidth: 192,
      ),
    );
  }

  // ----------------------------------------------------------------
  // Layout
  // ----------------------------------------------------------------

  Future<void> _openEntry(Future<void> Function() action, String label) async {
    try {
      await action();
      // The native entries (market, .vpm import, module page)
      // only start an activity, so this await returns before the
      // user installs / imports / uninstalls anything. Refresh
      // now (covers instant outcomes) and rely on the resumed
      // hook + 2s poll in _refresh for the return itself.
      if (mounted) _loadVpModules();
    } catch (e) {
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('$label打开失败：$e')),
      );
    }
  }

  /// The one lab card: package rows render through this, so
  /// size, corner radius, icon slot, title/subtitle block and the
  /// status capsule at the subtitle row's end are identical by
  /// construction (margin 12x6, glass surfaceContainerLow face,
  /// glassFrameShape 12, ListTile with the package icon slot).
  /// Do not hand-roll a lookalike row for a new entry; call this.
  Widget _labCard({
    required Widget leading,
    required String title,
    required String info,
    required String metaText,
    required String statusText,
    required String statusKind,
    bool hasUpdate = false,
    required VoidCallback onTap,
    VoidCallback? onLongPress,
    Widget? trailing,
  }) {
    final ColorScheme scheme = Theme.of(context).colorScheme;
    final bool iosCard = uiStyle.value == UiStyle.ios;
    return PressScale(
      pressedScale: 0.985,
      borderRadius: BorderRadius.circular(12),
      child: Card(
      margin: const EdgeInsets.symmetric(
        horizontal: 12,
        vertical: 6,
      ),
      // iOS style: large radius, no rim, but no pure-white
      // card face (user 2026-12-29: 多余白色块去掉） — the same
      // surfaceContainerLow as every other style.
      color: glassButtonColor(
        context,
        scheme.surfaceContainerLow,
      ),
      elevation: iosCard ? 0 : null,
      shape: iosCard
          ? RoundedRectangleBorder(
              borderRadius:
                  BorderRadius.circular(GlassParams.groupRadius),
            )
          : glassFrameShape(context, 12),
      child: ListTile(
        leading: leading,
        title: Text(title),
        subtitle: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            if (info.isNotEmpty) Text(info),
            Row(
              children: [
                Expanded(
                  child: Text(
                    metaText,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                  ),
                ),
                const SizedBox(width: 8),
                ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 132),
                  child: Chip(
                  label: Text(statusText, maxLines: 1, overflow: TextOverflow.ellipsis, softWrap: false),
                  // Semantic status colour stays solid with
                  // white text paired, glass or not: a tinted
                  // alpha face left the default label colour
                  // unpaired on green/blue/orange.
                  labelStyle: const TextStyle(color: Colors.white),
                  backgroundColor: _statusColor(statusKind),
                  side: glassFrameSide(context),
                  ),
                ),
                if (hasUpdate)
                  const Padding(
                    padding: EdgeInsets.only(left: 4),
                    child: Icon(
                      Icons.arrow_circle_up,
                      size: 18,
                    ),
                  ),
              ],
            ),
          ],
        ),
        trailing: trailing,
        onTap: onTap,
        onLongPress: onLongPress,
        ),
      ),
    );
  }

  Future<void> _loadVpModules() async {
    if (_vpRefreshing) return;
    _vpRefreshing = true;
    try {
      final List<B21VpModule> mods = await _api.getVodPlusModules();
      if (!mounted) return;
      setState(() { _vpModules = mods; _vpLoaded = true; _vpError = null; });
    } catch (e) {
      // Keep any list already shown; only the empty state turns
      // into the failure + retry block (see module zone body).
      if (mounted) setState(() { _vpLoaded = true; _vpError = e.toString(); });
    } finally {
      _vpRefreshing = false;
    }
  }

  void _retryVpModules() {
    // Spinner only when there is no list to keep showing.
    setState(() { _vpError = null; if (_vpModules.isEmpty) _vpLoaded = false; });
    _loadVpModules();
  }

  @override
  Widget build(BuildContext context) {
    // A group change from any path other than the swipe settle (chip
    // tap, snapshot group reset) drops a stale drag offset, mirroring
    // native render() zeroing translationX on content swap. The
    // settle path syncs _swipeGroup before the rebuild, so the
    // slide-in is unaffected. No setState here: only the offset
    // notifier and the settle controller are touched.
    if (_swipeGroup != '$_zone:$_currentGroup') {
      _swipeGroup = '$_zone:$_currentGroup';
      _settleController.stop();
      _swipeOffset.value = 0;
    }
    final B21LabShell? shell = _shell;
    final String title = shell?.title ?? '';
    final List<B21LabPackage> visible = _visiblePackages;
    final bool showScan = _zone == 0;
    Widget body;
    if (_loading && _zone != 2) {
      body = const Center(child: CircularProgressIndicator());
    } else if (_errorText != null && _zone != 2) {
      body = Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Padding(padding: const EdgeInsets.symmetric(horizontal: 24), child: Text(_errorText!, maxLines: 6, overflow: TextOverflow.ellipsis, textAlign: TextAlign.center)),
            const SizedBox(height: 12),
            FilledButton(
              style: FilledButton.styleFrom(
                side: glassFrameSide(context),
                backgroundColor: glassButtonColor(
                  context,
                  Theme.of(context).colorScheme.primary,
                ),
              ),
              onPressed: _reload,
              child: Text((shell?.retryLabel ?? '').isEmpty ? '重试' : shell!.retryLabel),
            ),
          ],
        ),
      );
    } else if (_zone == 0) {
      // 本地源弹窗开关开（默认开）：只留一行入口，点行开弹窗——
      // 原生 LabActivity.showLocalSourceEntry() 的等价物；0 个源时
      // 入口行照样显示（原生亦然，空态文案不出现）。开关关则沿用
      // 下面的页内列表不变。工具栏 "+" 不走这里（_onAddPressed
      // 恒定开弹窗，不受开关门控，与原生一致），不要动它。
      // 顶部的开关行就是这个开关的写入口：此前
      // Setting.putLocalSourceDialog 除定义外没有任何调用方。
      final Widget sourceBody = _isLocalSourceDialog
          ? ListView(
              key: const PageStorageKey<String>('lab-zone-0-dialog'),
              physics: const AlwaysScrollableScrollPhysics(),
              children: <Widget>[
                ListTile(
                  title: Text(shell?.localSourceLabel ?? ''),
                  trailing: const Icon(Icons.chevron_right),
                  onTap: () {
                    try {
                      _api.openLabLocalSourceDialog();
                    } catch (_) {}
                  },
                ),
              ],
            )
          : _localSources.isEmpty
              ? Center(child: Text(shell?.localSourceEmptyText ?? ''))
              : ListView.builder(
                  key: const PageStorageKey<String>('lab-zone-0-list'),
                  physics: const AlwaysScrollableScrollPhysics(),
                  itemCount: _localSources.length,
                  itemBuilder: (BuildContext context, int index) {
                    final B21LabSite site = _localSources[index];
                    return ListTile(
                      title: Text(site.name),
                      trailing: IconButton(
                        icon: const Icon(Icons.delete_outline),
                        tooltip: shell?.deleteLabel,
                        onPressed:
                            _busy ? null : () => _deleteLocalSource(site),
                      ),
                      onTap: () {
                        try {
                          _api.setLabLocalSourceHome(site.key);
                        } catch (_) {}
                      },
                    );
                  },
                );
      body = Column(
        children: <Widget>[
          ListTile(
            title: Text(_localSourceDialogTitle),
            trailing: UiStyleSwitch(
              value: _isLocalSourceDialog,
              onChanged:
                  _busy ? null : (_) => _toggleLocalSourceDialog(),
            ),
            onTap: _busy ? null : _toggleLocalSourceDialog,
          ),
          Expanded(child: sourceBody),
        ],
      );
    } else if (_zone == 2) {
      // 模块区（用户 2026-12-28 纠正）：市场置顶，下面直接展开
      // 已装模块列表，不要中间展开行。
      if (!_vpLoaded) {
        WidgetsBinding.instance.addPostFrameCallback((_) => _loadVpModules());
      }
      body = ListView(
        key: const PageStorageKey<String>('lab-zone-2'),
        physics: const AlwaysScrollableScrollPhysics(),
        children: <Widget>[
          _labCard(
            leading: const CircleAvatar(child: Icon(Icons.storefront_outlined)),
            title: '模块市场',
            info: '浏览并安装市场模块（.vpm / 服务包）',
            metaText: '可切换市场源，验签后安装',
            statusText: '打开',
            statusKind: 'installed',
            onTap: () => _openEntry(() => _api.openModuleMarket(), '模块市场'),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 4),
            child: Row(children: <Widget>[
              const Expanded(child: Text('已装模块', style: TextStyle(fontSize: 15, fontWeight: FontWeight.w600))),
              TextButton.icon(
                onPressed: () => _openEntry(() => _api.importVodPlusModule(), '导入模块'),
                icon: const Icon(Icons.add, size: 18),
                label: const Text('导入 .vpm'),
              ),
            ]),
          ),
          if (_vpLoaded && _vpError != null && _vpModules.isNotEmpty)
            Padding(
              padding: const EdgeInsets.fromLTRB(16, 4, 16, 4),
              child: Row(children: <Widget>[
                const Expanded(
                  child: Text('已装模块刷新失败，显示的是上次结果',
                      maxLines: 2, overflow: TextOverflow.ellipsis),
                ),
                TextButton(onPressed: _retryVpModules, child: const Text('重试')),
              ]),
            ),
          if (!_vpLoaded)
            const Padding(padding: EdgeInsets.all(24), child: Center(child: CircularProgressIndicator()))
          else if (_vpError != null && _vpModules.isEmpty)
            Padding(
              padding: const EdgeInsets.all(24),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: <Widget>[
                  Text('已装模块加载失败：$_vpError',
                      maxLines: 4,
                      overflow: TextOverflow.ellipsis,
                      textAlign: TextAlign.center),
                  const SizedBox(height: 12),
                  FilledButton(
                    style: FilledButton.styleFrom(
                      side: glassFrameSide(context),
                      backgroundColor: glassButtonColor(
                        context,
                        Theme.of(context).colorScheme.primary,
                      ),
                    ),
                    onPressed: _retryVpModules,
                    child: const Text('重试'),
                  ),
                ],
              ),
            )
          else if (_vpModules.isEmpty)
            const Padding(padding: EdgeInsets.all(24), child: Center(child: Text('暂无已装模块，去市场装或导入 .vpm')))
          else
            for (final B21VpModule m in _vpModules)
              _labCard(
                leading: const CircleAvatar(child: Icon(Icons.extension_outlined)),
                title: m.name,
                info: <String>[m.id, if (m.version.isNotEmpty) m.version, if (m.developer.isNotEmpty) m.developer].join(' · '),
                metaText: m.description,
                statusText: m.enabled ? '已启用' : '已停用',
                statusKind: m.enabled ? 'installed' : 'not_installed',
                onTap: () => _openEntry(() => _api.openVodPlusModule(m.id), m.name),
                trailing: UiStyleSwitch(
                  value: m.enabled,
                  onChanged: (bool v) async {
                    setState(() => m.enabled = v);
                    try {
                      await _api.toggleVodPlusModule(m.id, v);
                    } catch (_) {
                      if (mounted) setState(() => m.enabled = !v);
                    }
                    // Native enable/disable runs on its own
                    // thread; re-read so the row shows the stored
                    // state, not just the optimistic flip.
                    if (mounted) _loadVpModules();
                    Future<void>.delayed(
                      const Duration(milliseconds: 700),
                      () { if (mounted) _loadVpModules(); },
                    );
                  },
                ),
              ),
        ],
      );
    } else if (_isMiniappGroup) {
      body = _miniappSites.isEmpty
          ? Center(child: Text(shell?.miniappEmptyText ?? ''))
          : ListView.builder(
              key: const PageStorageKey<String>('lab-zone-1-miniapp'),
              physics: const AlwaysScrollableScrollPhysics(),
              itemCount: _miniappSites.length,
              itemBuilder: (BuildContext context, int index) {
                final B21LabSite site = _miniappSites[index];
                return ListTile(
                  title: Text(site.name),
                  trailing: IconButton(
                    icon: const Icon(Icons.delete_outline),
                    tooltip: shell?.deleteLabel,
                    onPressed: _busy ? null : () => _deleteMiniapp(site),
                  ),
                  onTap: () {
                    try {
                      _api.openLabMiniappList(site.key);
                    } catch (_) {}
                  },
                );
              },
            );
    } else {
      body = visible.isEmpty
          ? Center(child: Text(shell?.emptyText ?? ''))
          : ListView.builder(
              key: PageStorageKey<String>('lab-zone-1-$_currentGroup'),
              physics: const AlwaysScrollableScrollPhysics(),
              itemCount: visible.length,
              itemBuilder: (BuildContext context, int index) {
                final B21LabPackage package = visible[index];
                return _labCard(
                  leading: _packageIcon(package.iconUrl),
                  title: package.titleText,
                  info: package.info,
                  metaText: package.sizeText.isEmpty
                      ? package.versionText
                      : '${package.versionText} · ${package.sizeText}',
                  statusText: package.statusText,
                  statusKind: package.statusKind,
                  hasUpdate: package.hasUpdate,
                  onTap: () => _openPackage(package),
                  onLongPress: () => _openPackage(package),
                );
              },
            );
    }

    if (_zone == 1 && !_loading && _errorText == null) {
      // 插件区：原实验室包分组筛选与包列表。VodPlus 扩展模块与
      // 模块市场在模块区，不再混在插件区顶部。
      body = Column(
        children: <Widget>[
          SizedBox(
            height: 48,
            child: ListView.builder(
              key: const PageStorageKey<String>('lab-groups'),
              scrollDirection: Axis.horizontal,
              itemCount: _pluginGroups.length,
              itemBuilder: (BuildContext context, int index) {
                final B21LabGroup group = _pluginGroups[index];
                return Padding(
                  padding: const EdgeInsets.symmetric(
                      horizontal: 4, vertical: 7),
                  child: CategoryPillChip(
                    label: group.name,
                    selected: group.id == _currentGroup,
                    onTap: () {
                      setState(() => _currentGroup = group.id);
                    },
                  ),
                );
              },
            ),
          ),
          Expanded(child: body),
        ],
      );
    }

    return Scaffold(
      appBar: AppBar(
        backgroundColor: glassButtonColor(
          context,
          Theme.of(context).colorScheme.surface,
        ),
        title: Text(title),
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          onPressed: widget.onBack,
        ),
        actions: [
          IconButton(
            icon: const Icon(Icons.help_outline),
            tooltip: shell?.helpLabel,
            onPressed: _onHelpPressed,
          ),
          if (_zone != 2)
            IconButton(
              icon: const Icon(Icons.add),
              tooltip: shell?.importLabel,
              onPressed: _onAddPressed,
            ),
          if (showScan)
            IconButton(
              icon: const Icon(Icons.folder_open),
              tooltip: shell?.scanLabel,
              onPressed: _onScanPressed,
            ),
          IconButton(
            icon: const Icon(Icons.settings),
            tooltip: shell?.settingsLabel,
            onPressed: _onSettingsPressed,
          ),
        ],
      ),
      body: Column(
        children: [
          if (_busy) const LinearProgressIndicator(),
          // 实验室三区分段胶囊：本地源 / 插件 / 模块等分，
          // CategoryPillChip 跟界面风格与主题、玻璃质感走。
          Padding(
            padding: const EdgeInsets.fromLTRB(12, 8, 12, 4),
            child: Row(
              children: <Widget>[
                for (int i = 0; i < _zoneLabels.length; i++) ...<Widget>[
                  if (i > 0) const SizedBox(width: 8),
                  Expanded(
                    child: CategoryPillChip(
                      label: _zoneLabels[i],
                      selected: _zone == i,
                      expand: true,
                      onTap: () { setState(() => _zone = i); if (i == 2) _loadVpModules(); },
                    ),
                  ),
                ],
              ],
            ),
          ),
          Expanded(
            child: PageStorage(
              bucket: _scrollBucket,
              child: RefreshIndicator(
              backgroundColor: glassRefreshBackgroundColor(context),
              onRefresh: _reload,
              child: Listener(
                // Native content swipe switches groups (left = next,
                // right = previous), ported from LabActivity's
                // observe-don't-consume OnTouchListener: this
                // Listener never enters the gesture arena, so
                // vertical scrolling, pull-to-refresh and card taps
                // keep their own paths. Translucent hit-testing so
                // the empty/loading states swipe anywhere, matching
                // native (gesture on the recycler + empty view).
                behavior: HitTestBehavior.translucent,
                onPointerDown: _onSwipePointerDown,
                onPointerMove: _onSwipePointerMove,
                onPointerUp: _onSwipePointerUp,
                onPointerCancel: _onSwipePointerCancel,
                child: ValueListenableBuilder<double>(
                  valueListenable: _swipeOffset,
                  builder: (
                    BuildContext context,
                    double offset,
                    Widget? child,
                  ) {
                    return Transform.translate(
                      offset: Offset(offset, 0),
                      child: child,
                    );
                  },
                  child: body,
                ),
              ),
              ),
            ),
          ),
        ],
      ),
      // Raised over the shell-resident glass bar: the default
      // endFloat spot leaves the button's bottom at 16dp, almost
      // entirely hidden behind the floating bar (16dp + 64dp);
      // +82 puts a clear ~18dp gap above the bar, matching the
      // home page FABs.
      floatingActionButton: _zone != 1 || _loading || _errorText != null
          ? null
          : Padding(
        padding: const EdgeInsets.only(bottom: 82),
        child: ValueListenableBuilder<UiStyle>(
          valueListenable: uiStyle,
          builder: (BuildContext context, UiStyle style, Widget? _) {
            return StyleFloatingButton(
              icon: uiStyleIcon(Icons.tune, style, selected: true),
              currentBackground: glassButtonColor(
                context,
                Theme.of(context).colorScheme.primaryContainer,
              ),
              currentForeground:
                  Theme.of(context).colorScheme.onPrimaryContainer,
              tooltip: shell?.switchGroupLabel,
              onPressed: _showGroupSheet,
            );
          },
        ),
      ),
    );
  }
}

// ------------------------------------------------------------------
// Detail page
// ------------------------------------------------------------------

class _B21LabDetailView extends StatefulWidget {
  const _B21LabDetailView({required this.name, required this.onBack});

  final String name;
  final VoidCallback onBack;

  @override
  State<_B21LabDetailView> createState() => _B21LabDetailViewState();
}

class _B21LabDetailViewState extends State<_B21LabDetailView>
    with WidgetsBindingObserver {
  final B21HostApi _api = B21HostApi();

  B21LabShell? _shell;
  B21LabDetail? _detail;
  bool _loading = true;
  String? _errorText;

  /// 2s poll (native LabDetailActivity's mRefreshHandler): the light
  /// state call reads the cached root only, no config reload.
  Timer? _pollTimer;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _loadInitial();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _pollTimer?.cancel();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // Plan §4.6: refetch on resumed (native refreshes buttons in
    // onResume). Only when a detail is already shown.
    if (state == AppLifecycleState.resumed && !_loading) {
      _refresh();
    }
  }

  Future<void> _loadInitial() async {
    try {
      final B21LabShell shell = await _api.getLabShell();
      if (!mounted) return;
      setState(() => _shell = shell);
    } catch (_) {
      // Chrome is static text; the snapshot carries its own error
      // state, so a shell failure does not block the page.
    }
    await _refresh();
    _pollTimer = Timer.periodic(const Duration(seconds: 2), (_) {
      if (mounted) _poll();
    });
  }

  Future<void> _refresh() async {
    try {
      final B21LabDetail detail = await _api.getLabDetail(widget.name);
      if (!mounted) return;
      _applyDetail(detail);
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _errorText = e.toString();
      });
    }
  }

  void _applyDetail(B21LabDetail detail) {
    setState(() {
      _loading = false;
      _detail = detail;
      _errorText = detail.loadErrorText.isEmpty ? null : detail.loadErrorText;
    });
    if (!detail.found) {
      // Native toasts "找不到模块" and finishes; Dart pops back to
      // the list (the toast already travelled in noticeText, if any).
      _showNotice(detail.noticeText);
      widget.onBack();
      return;
    }
    _showNotice(detail.noticeText);
  }

  Future<void> _poll() async {
    // Light call (no reload). Merges the running states into the
    // shown snapshot by command id.
    late final B21LabDetailState state;
    try {
      state = await _api.pollLabDetail(widget.name);
    } catch (_) {
      return;
    }
    if (!mounted) return;
    final B21LabDetail? detail = _detail;
    if (detail == null) return;
    if (!state.found) {
      widget.onBack();
      return;
    }
    setState(() {
      _detail = B21LabDetail(
        found: detail.found,
        name: detail.name,
        title: detail.title,
        versionText: detail.versionText,
        info: detail.info,
        iconUrl: detail.iconUrl,
        installed: state.installed,
        running: state.running,
        hasUpdate: state.hasUpdate,
        downloadLabel: state.downloadLabel,
        downloadVisible: state.downloadVisible,
        uninstallVisible: state.uninstallVisible,
        statusText: state.statusText,
        statusKind: state.statusKind,
        hasSettings: detail.hasSettings,
        commands: detail.commands.map((B21LabCommand command) {
          final B21LabCommandState? polled = state.commandStates
              .where((B21LabCommandState s) => s.id == command.id)
              .firstOrNull;
          if (polled == null) return command;
          return B21LabCommand(
            id: command.id,
            displayName: command.displayName,
            description: command.description,
            running: polled.running,
            actionLabel: polled.actionLabel,
            supported: command.supported,
            minVersion: command.minVersion,
            isCustom: command.isCustom,
          );
        }).toList(),
        loadErrorText: detail.loadErrorText,
        noticeText: '',
      );
    });
  }

  void _showNotice(String notice) {
    if (notice.isEmpty || !mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text(notice)),
    );
  }

  void _download() {
    try {
      _api.downloadLabItem(widget.name);
    } catch (_) {}
  }

  void _uninstall() {
    try {
      _api.uninstallLabItem(widget.name);
    } catch (_) {}
  }

  void _openTerminal() {
    try {
      _api.openLabTerminal(widget.name);
    } catch (_) {}
  }

  void _addCommand() {
    try {
      _api.addLabCommand(widget.name);
    } catch (_) {}
  }

  void _refreshCommands() {
    _api.refreshLabCommands(widget.name).then((B21LabDetail detail) {
      if (!mounted) return;
      _applyDetail(detail);
    }).catchError((Object e) {
      if (!mounted) return;
      _showNotice(e.toString());
    });
  }

  void _openSheet(B21LabCommand command) {
    try {
      _api.openLabCommandSheet(widget.name, command.id);
    } catch (_) {}
  }

  void _toggleCommand(B21LabCommand command) {
    try {
      _api.toggleLabCommand(widget.name, command.id);
    } catch (_) {}
  }

  void _editCommand(B21LabCommand command) {
    try {
      _api.editLabCommand(widget.name, command.id);
    } catch (_) {}
  }

  Future<void> _showPackageSettings() async {
    B21LabSettingsForm form;
    try {
      form = await _api.getLabSettingsForm(widget.name);
    } catch (e) {
      _showNotice(e.toString());
      return;
    }
    // One controller per row, created once for the whole dialog (see
    // the lab settings dialog: rebuilding on a switch toggle must
    // not reset typed text or the cursor).
    final Map<String, TextEditingController> controllers =
        <String, TextEditingController>{};
    final Map<String, bool> switches = <String, bool>{};
    for (final B21LabSettingRow row in form.rows) {
      if (row.type == 'switch') {
        switches[row.key] = row.value == 'true' || row.value == '1';
      } else {
        controllers[row.key] = TextEditingController(text: row.value);
      }
    }
    int lastPickEpoch = form.pickEpoch;
    String? pickingRowKey;
    Timer? settingsPickTimer;
    final bool? saved = await showDialog<bool>(
      context: context,
      barrierColor: glassBarrierColor(),
      builder: (BuildContext context) {
        return StatefulBuilder(
          builder: (BuildContext context, StateSetter setDialogState) {
            settingsPickTimer ??=
                Timer.periodic(const Duration(milliseconds: 500), (_) async {
              if (pickingRowKey == null || !mounted) return;
              try {
                final B21LabSettingsForm current =
                    await _api.getLabSettingsForm(widget.name);
                if (current.pickEpoch != lastPickEpoch &&
                    current.pickState == 'idle') {
                  lastPickEpoch = current.pickEpoch;
                  final String? key = pickingRowKey;
                  pickingRowKey = null;
                  if (current.pickValue.isNotEmpty && key != null) {
                    // A cancelled picker leaves pickValue empty (or
                    // unchanged) — native leaves the field unchanged
                    // too.
                    setDialogState(() {
                      controllers[key]?.text = current.pickValue;
                    });
                  }
                }
              } catch (_) {}
            });
            return glassDialog(
              context: context,
              solidColor: Theme.of(context).colorScheme.surfaceContainerHigh,
              child: GlassDialogShell(
                title: Text(form.title),
                content: SingleChildScrollView(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: form.rows.map((B21LabSettingRow row) {
                      if (row.type == 'switch') {
                        // UiStyleSwitch, not SwitchListTile: the
                        // stock tile's switch keeps M3 geometry
                        // under iOS/鸿蒙， unlike every settings
                        // row outside this dialog.
                        return ListTile(
                          title: Text(row.name),
                          subtitle: row.hint.isEmpty
                              ? null
                              : Text(row.hint),
                          trailing: UiStyleSwitch(
                            value: switches[row.key] ?? false,
                            onChanged: (bool value) => setDialogState(
                              () => switches[row.key] = value,
                            ),
                          ),
                          onTap: () => setDialogState(
                            () => switches[row.key] =
                                !(switches[row.key] ?? false),
                          ),
                        );
                      }
                      if (row.type == 'select') {
                        final String current =
                            controllers[row.key]?.text ?? row.value;
                        return DropdownButtonFormField<String>(
                          initialValue: row.options.any(
                            (B21LabSettingOption o) => o.value == current,
                          )
                              ? current
                              : null,
                          decoration: InputDecoration(
                            labelText: row.name,
                            hintText: row.hint,
                          ),
                          items: row.options
                              .map(
                                (B21LabSettingOption option) =>
                                    DropdownMenuItem<String>(
                                  value: option.value,
                                  child: Text(option.label),
                                ),
                              )
                              .toList(),
                          onChanged: (String? value) {
                            if (value == null) return;
                            controllers[row.key]?.text = value;
                          },
                        );
                      }
                      final bool isDirectory = row.type == 'directory';
                      return Padding(
                        padding: const EdgeInsets.symmetric(vertical: 4),
                        child: Row(
                          children: [
                            Expanded(
                              child: TextField(
                                controller: controllers[row.key],
                                keyboardType: row.type == 'number'
                                    ? TextInputType.number
                                    : TextInputType.text,
                                maxLines: row.type == 'text_multiline' ? 4 : 1,
                                decoration: InputDecoration(
                                  labelText: row.name,
                                  hintText: row.hint,
                                ),
                              ),
                            ),
                            if (isDirectory)
                              IconButton(
                                icon: const Icon(Icons.folder_open),
                                onPressed: () {
                                  pickingRowKey = row.key;
                                  try {
                                    _api.requestLabSettingDirectory();
                                  } catch (_) {}
                                },
                              ),
                          ],
                        ),
                      );
                    }).toList(),
                  ),
                ),
                actions: [
                  TextButton(
                    onPressed: () => Navigator.of(context).pop(false),
                    child: Text(form.cancelLabel),
                  ),
                  FilledButton(
                    style: FilledButton.styleFrom(
                      side: glassFrameSide(context),
                      backgroundColor: glassButtonColor(
                        context,
                        Theme.of(context).colorScheme.primary,
                      ),
                    ),
                    onPressed: () async {
                      final List<B21LabSettingValue> values =
                          form.rows.map((B21LabSettingRow row) {
                        final String value = row.type == 'switch'
                            ? (switches[row.key] == true ? 'true' : 'false')
                            : (controllers[row.key]?.text ?? row.value);
                        return B21LabSettingValue(
                          key: row.key,
                          value: value,
                        );
                      }).toList();
                      try {
                        final B21LabDetail detail = await _api
                            .saveLabSettingsForm(widget.name, values);
                        if (!mounted) return;
                        Navigator.of(context).pop(true);
                        _applyDetail(detail);
                      } catch (e) {
                        if (!mounted) return;
                        _showNotice(e.toString());
                      }
                    },
                    child: Text(form.saveLabel),
                  ),
                ],
              ),
            );
          },
        );
      },
    );
    settingsPickTimer?.cancel();
    for (final TextEditingController controller in controllers.values) {
      controller.dispose();
    }
    if (saved != true) return;
  }

  void _export() {
    try {
      _api.exportLabPackage(widget.name);
    } catch (_) {}
  }

  Color _statusColor(String kind) {
    switch (kind) {
      case 'running':
        return Colors.green;
      case 'installed':
        return Colors.blue;
      case 'not_installed':
      default:
        return Colors.orange;
    }
  }

  Widget _packageIcon(String iconUrl) {
    const Widget placeholder = CircleAvatar(
      radius: 28,
      child: Icon(Icons.extension, size: 28),
    );
    if (iconUrl.isEmpty) return placeholder;
    return ClipRRect(
      borderRadius: BorderRadius.circular(8),
      child: PosterImage(
        url: iconUrl,
        width: 56,
        height: 56,
        fit: BoxFit.cover,
        placeholder: placeholder,
        showRetryHint: false,
        maxDecodeWidth: 224,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final B21LabShell? shell = _shell;
    final B21LabDetail? detail = _detail;
    Widget body;
    if (_loading) {
      body = const Center(child: CircularProgressIndicator());
    } else if (_errorText != null) {
      body = Center(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Text(_errorText!),
            const SizedBox(height: 12),
            FilledButton(
              style: FilledButton.styleFrom(
                side: glassFrameSide(context),
                backgroundColor: glassButtonColor(
                  context,
                  Theme.of(context).colorScheme.primary,
                ),
              ),
              onPressed: _refresh,
              child: Text(shell?.retryLabel ?? ''),
            ),
          ],
        ),
      );
    } else if (detail == null) {
      body = Center(child: Text(shell?.emptyText ?? ''));
    } else {
      body = SingleChildScrollView(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                _packageIcon(detail.iconUrl),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        detail.versionText,
                        style: const TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.bold,
                        ),
                      ),
                      const SizedBox(height: 4),
                      if (detail.info.isNotEmpty) Text(detail.info),
                      const SizedBox(height: 8),
                      Chip(
                        label: Text(detail.statusText),
                        // Semantic status colour stays solid with
                        // white text paired, glass or not: a tinted
                        // alpha face left the default label colour
                        // unpaired on green/blue/orange.
                        labelStyle: const TextStyle(color: Colors.white),
                        backgroundColor: _statusColor(detail.statusKind),
                        side: glassFrameSide(context),
                      ),
                    ],
                  ),
                ),
              ],
            ),
            const SizedBox(height: 16),
            if (detail.downloadVisible)
              SizedBox(
                width: double.infinity,
                child: FilledButton(
                  style: FilledButton.styleFrom(
                    side: glassFrameSide(context),
                    backgroundColor: glassButtonColor(
                      context,
                      Theme.of(context).colorScheme.primary,
                    ),
                  ),
                  onPressed: _download,
                  child: Text(detail.downloadLabel),
                ),
              ),
            if (detail.uninstallVisible) ...[
              const SizedBox(height: 12),
              SizedBox(
                width: double.infinity,
                child: OutlinedButton(
                  onPressed: _uninstall,
                  child: Text(shell?.uninstallLabel ?? ''),
                ),
              ),
            ],
            const SizedBox(height: 24),
            Row(
              children: [
                Expanded(
                  child: Text(
                    shell?.commandsTitle ?? '',
                    style: const TextStyle(
                      fontSize: 16,
                      fontWeight: FontWeight.bold,
                    ),
                  ),
                ),
                IconButton(
                  icon: const Icon(Icons.terminal),
                  tooltip: shell?.terminalLabel,
                  onPressed: _openTerminal,
                ),
                IconButton(
                  icon: const Icon(Icons.add),
                  tooltip: shell?.addCommandLabel,
                  onPressed: _addCommand,
                ),
                IconButton(
                  icon: const Icon(Icons.refresh),
                  tooltip: shell?.refreshCommandsLabel,
                  onPressed: _refreshCommands,
                ),
              ],
            ),
            const SizedBox(height: 8),
            if (detail.commands.isEmpty)
              Center(
                child: Padding(
                  padding: const EdgeInsets.all(32),
                  child: Text(shell?.noCommandsText ?? ''),
                ),
              )
            else
              ...detail.commands.map((B21LabCommand command) {
                return Card(
                  margin: const EdgeInsets.symmetric(vertical: 4),
                  color: glassButtonColor(
                    context,
                    Theme.of(context).colorScheme.surfaceContainerLow,
                  ),
                  shape: glassFrameShape(context, 12),
                  child: ListTile(
                    leading: Container(
                      width: 10,
                      height: 10,
                      decoration: BoxDecoration(
                        shape: BoxShape.circle,
                        color: command.running
                            ? Colors.green
                            : Colors.grey,
                      ),
                    ),
                    title: Text(command.displayName),
                    subtitle: command.running
                        ? Text(shell?.terminalLabel ?? '')
                        : null,
                    trailing: FilledButton.tonal(
                      style: FilledButton.styleFrom(
                        side: glassFrameSide(context),
                        backgroundColor: glassButtonColor(
                          context,
                          Theme.of(context).colorScheme.secondaryContainer,
                        ),
                      ),
                      onPressed: () => _toggleCommand(command),
                      child: Text(command.actionLabel),
                    ),
                    onTap: () => _openSheet(command),
                    onLongPress: () => _editCommand(command),
                  ),
                );
              }),
          ],
        ),
      );
    }

    return Scaffold(
      appBar: AppBar(
        backgroundColor: glassButtonColor(
          context,
          Theme.of(context).colorScheme.surface,
        ),
        title: Text(detail?.title ?? widget.name),
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          onPressed: widget.onBack,
        ),
        actions: [
          if (detail != null && detail.hasSettings) ...[
            IconButton(
              icon: const Icon(Icons.file_upload),
              tooltip: shell?.exportLabel,
              onPressed: _export,
            ),
            IconButton(
              icon: const Icon(Icons.settings),
              tooltip: shell?.settingsMenuLabel,
              onPressed: _showPackageSettings,
            ),
          ],
        ],
      ),
      body: body,
    );
  }
}
