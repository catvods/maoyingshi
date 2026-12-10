import 'package:flutter/foundation.dart' show ValueNotifier;
import 'package:material_ui/material_ui.dart';

import 'pigeon/b22_drama_messages.g.dart';
import 'pigeon/c1_messages.g.dart';
import 'ui_glass.dart';
import 'widgets/pic_image.dart';

/// B8 B22: the short-drama theater grid and history list (scheme B, see
/// docs/b8-short-drama-scoping.md §2.2 and docs/b8-b22-drama.md).
///
/// Two independent literal routes on the shared C1 engine:
/// `/drama-theater` (the theater grid) and `/drama-history` (the
/// history list). The native ShortDramaActivity stays the entry point
/// and the play-stream host: tapping its theater/history tabs opens
/// one of these screens (start-only, the native Activity stays on the
/// back stack), and pressing back returns to the native feed. The
/// player never moves to Flutter: a theater card tap asks the host to
/// jump the native feed to the tapped drama and finishes this screen;
/// a history row tap opens the native detail page.
///
/// Both pages are dark (black background, white text), matching the
/// native immersive screen (activity_short_drama.xml is black with
/// white text); the shared light theme is deliberately not used here.
/// All strings come from the host snapshots; Dart hard-codes no locale
/// strings. Data arrives as @async snapshots (host completes exactly
/// once per call, 35s watchdog); resumed refetch follows plan §4.6.

// Refresh indicator background: the native poster placeholder color
// (#1A1A1A, item_drama_grid.xml / item_drama_history.xml).
const Color _dramaRefreshBackground = Color(0xFF1A1A1A);

// Theater channel chips (native TypeAdapter: the selected pill is the
// app primary color with white 14sp text, the unselected pill is the
// semi-transparent black pill; the drama tabs in ShortDramaActivity
// use COLOR_ACCENT 0xFFFF7A29 for the selected state).
const Color _dramaChannelSelected = Color(0xFFFF7A29);
const Color _dramaChannelUnselected = Color(0xFF1A1A1A);

/// Theater grid card geometry (native item_drama_grid.xml): 6dp card
/// padding, 160dp poster, 13sp name, 11sp remarks. The fixed row
/// height is poster + text block + padding; a little slack beats
/// clipping the remarks line under font scaling.
const double _gridPosterHeight = 160;
const double _gridRowHeight = 216;

/// History row poster (native item_drama_history.xml: 56x74dp).
const double _historyPosterWidth = 56;
const double _historyPosterHeight = 74;

Future<void> _closeScreen() async {
  try {
    await C1HostApi().closeScreen();
  } catch (_) {
    // The host owns the Activity; a failed close leaves the screen
    // in place, and the user can retry with the system back key.
  }
}

/// The theater grid: `/drama-theater` (native GridAdapter, 3 columns).
/// The channel bar above the grid lists the site's homeContent types
/// (native ShortDramaActivity channels); the first channel is the
/// recommendation feed.
class B22TheaterPage extends StatefulWidget {
  const B22TheaterPage({super.key});

  @override
  State<B22TheaterPage> createState() => _B22TheaterPageState();
}

class _B22TheaterPageState extends State<B22TheaterPage>
    with WidgetsBindingObserver, SingleTickerProviderStateMixin {
  final B22HostApi _api = B22HostApi();

  B22DramaTheaterScreen? _screen;
  bool _loading = true;
  String? _errorText;

  /// Theater channel selection (native ShortDramaActivity channels):
  /// index into _screen.channels; 0 is the recommendation feed. The
  /// selection lives for the life of this page (session memory, like
  /// native); a fresh snapshot from _load/_refresh resets it to 0.
  int _selectedChannelIndex = 0;
  String _selectedChannelTypeId = '';
  bool _channelLoading = false;

  /// Guards against stale snapshots overwriting a newer load (native
  /// channelToken discipline, Dart side): only the latest _load /
  /// _refresh / _loadChannel completion applies.
  int _snapshotToken = 0;
  int _channelToken = 0;

  final ScrollController _gridController = ScrollController();

  /// Theater channel-bar fold (upstream f5960ac526, Flutter side):
  /// the grid's scroll accumulates 24dp down to fold the channel bar
  /// away and back up / to the top to unfold it. Fold slides the bar
  /// and the grid up together by the bar height, then hides the bar
  /// and resets the translations so the grid content does not jump
  /// (upstream animateChannelBarFold); unfold is the reverse. Past
  /// the first row a back-to-top pill appears; tapping it scrolls to
  /// the top and unfolds the bar. Reset on channel switch / source
  /// change (mode changes are native; this page is theater-only).
  /// Two-level swipe, channel switching and source loading are
  /// untouched.
  late final AnimationController _foldController;
  late final Animation<double> _foldAnimation;
  bool _channelBarFolded = false;
  double _channelFoldDownAccum = 0;
  double _lastGridOffset = 0;
  final ValueNotifier<bool> _showBackTop = ValueNotifier<bool>(false);

  /// Channel-bar height by construction (_channelBar: 8 top + 32 bar
  /// + 4 bottom padding); the fold translates by exactly this.
  static const double _channelBarHeight = 44;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _foldController = AnimationController(
      vsync: this,
      duration: const Duration(milliseconds: 200),
    );
    _foldAnimation = Tween<double>(begin: 0, end: 1).animate(
      CurvedAnimation(
        parent: _foldController,
        curve: Curves.decelerate,
        reverseCurve: Curves.decelerate,
      ),
    );
    // Fold settles only when the forward run reaches the end: the
    // bar hides and the translations reset at that moment, never
    // mid-flight.
    _foldController.addStatusListener((AnimationStatus status) {
      if (status == AnimationStatus.completed && mounted) {
        setState(() => _channelBarFolded = true);
      }
    });
    _gridController.addListener(_onGridScrolled);
    _load();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _gridController.removeListener(_onGridScrolled);
    _gridController.dispose();
    _foldController.dispose();
    _showBackTop.dispose();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // Plan §4.6: refetch on resumed (native reloads the feed only on
    // source switch; the Flutter page re-reads the current source so
    // a source switched in the native dialog shows up on return).
    // Only when a list is already shown; the initial load covers the
    // fresh case.
    if (state == AppLifecycleState.resumed && _screen != null) {
      _refresh();
    }
  }

  Future<void> _load() async {
    _resetChannelBarFold();
    final int token = ++_snapshotToken;
    try {
      final B22DramaTheaterScreen screen = await _api.getTheaterScreen();
      if (!mounted || token != _snapshotToken) return;
      setState(() {
        _screen = screen;
        _selectedChannelIndex = 0;
        _selectedChannelTypeId = '';
        _loading = false;
        _errorText = null;
      });
    } catch (e) {
      if (!mounted || token != _snapshotToken) return;
      setState(() {
        _loading = false;
        _errorText = e.toString();
      });
    }
  }

  /// Silent refetch (pull-to-refresh and resumed): reloads the
  /// currently selected channel, so the selection survives a return
  /// from the native page; the old list stays visible until the new
  /// snapshot arrives; a failure keeps the old list.
  Future<void> _refresh() async {
    _resetChannelBarFold();
    if (_channelLoading) return;
    if (_selectedChannelIndex > 0 && _selectedChannelTypeId.isNotEmpty) {
      await _loadChannel(_selectedChannelIndex, _selectedChannelTypeId);
      return;
    }
    final int token = ++_snapshotToken;
    try {
      final B22DramaTheaterScreen screen = await _api.getTheaterScreen();
      if (!mounted || token != _snapshotToken) return;
      setState(() {
        _screen = screen;
        _selectedChannelIndex = 0;
        _selectedChannelTypeId = '';
        _errorText = null;
      });
    } catch (_) {
      // Keep the old list; the next resumed refetch retries.
    }
  }

  /// Loads one channel's first page (native loadChannel). On success
  /// the grid shows the channel's items and scrolls to the top; on an
  /// empty result or an error the old grid stays and the selection
  /// returns to the previous channel, with the host's no-content text
  /// as a brief message. While a load is in flight channel taps are
  /// ignored, so a stale result can never overwrite a newer channel
  /// (native channelToken discipline, Dart side).
  Future<void> _loadChannel(int index, String typeId) async {
    final B22DramaTheaterScreen? screen = _screen;
    if (screen == null || _channelLoading) return;
    final int previousIndex = _selectedChannelIndex;
    final int token = ++_channelToken;
    setState(() {
      _selectedChannelIndex = index;
      _selectedChannelTypeId = typeId;
      _channelLoading = true;
    });
    List<B22DramaItem> items;
    try {
      items = await _api.getChannelItems(typeId);
    } catch (_) {
      items = <B22DramaItem>[];
    }
    if (!mounted || token != _channelToken) return;
    if (items.isEmpty) {
      // Channel failure (native loadChannel): restore the previous
      // selection, keep the old grid, say so briefly.
      setState(() {
        _selectedChannelIndex = previousIndex;
        _selectedChannelTypeId = previousIndex == 0
            ? ''
            : screen.channels[previousIndex].typeId;
        _channelLoading = false;
      });
      final String message = screen.stateText;
      if (message.isNotEmpty) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(message),
            duration: const Duration(seconds: 2),
          ),
        );
      }
      return;
    }
    setState(() {
      _screen = _screenWithItems(screen, items);
      _channelLoading = false;
    });
    // Channel switch (upstream loadChannel): a folded bar expands.
    // (The grid's jumpTo below would unfold it too via the scroll
    // listener, but only when the offset actually changes.)
    if (_channelBarFolded) _animateChannelBarFold(false);
    if (_gridController.hasClients) _gridController.jumpTo(0);
  }

  Future<void> _onChannelTap(int index) async {
    final B22DramaTheaterScreen? screen = _screen;
    if (screen == null || _channelLoading) return;
    if (index == _selectedChannelIndex) return;
    if (index < 0 || index >= screen.channels.length) return;
    await _loadChannel(index, screen.channels[index].typeId);
  }

  /// Grid scroll → channel-bar fold + back-to-top (upstream
  /// f5960ac526 onTheaterGridScrolled). Down-scroll accumulates 24dp
  /// before folding (a small scroll never hides the bar); up-scroll
  /// or reaching the top unfolds. Back-to-top shows once the first
  /// visible item is past the first row (upstream:
  /// findFirstVisibleItemPosition() > 2). While a fold animation is
  /// running the accumulators wait — the animation decides the
  /// settled state, not a scroll tick mid-flight.
  void _onGridScrolled() {
    if (!_gridController.hasClients) return;
    final double offset = _gridController.offset;
    final double dy = offset - _lastGridOffset;
    _lastGridOffset = offset;
    final B22DramaTheaterScreen? screen = _screen;
    if (screen != null) {
      final bool show = _firstVisibleItemIndex(offset, screen.columnCount) > 2;
      if (_showBackTop.value != show) _showBackTop.value = show;
    }
    if (_foldController.isAnimating) return;
    if (dy > 0) {
      _channelFoldDownAccum += dy;
      if (!_channelBarFolded && _channelFoldDownAccum > 24) {
        _animateChannelBarFold(true);
      }
    } else if (dy < 0) {
      _channelFoldDownAccum = 0;
      if (_channelBarFolded) _animateChannelBarFold(false);
    } else if (_channelBarFolded && offset <= 0) {
      _animateChannelBarFold(false);
    }
  }

  /// First visible item index for a grid offset: 8dp top padding,
  /// then _gridRowHeight rows of screen.columnCount items (upstream
  /// GridLayoutManager.findFirstVisibleItemPosition).
  static int _firstVisibleItemIndex(double offset, int columnCount) {
    if (offset <= 8) return 0;
    final int row = ((offset - 8) / _gridRowHeight).floor();
    return row * columnCount;
  }

  /// Slides the channel bar away (fold) or back (unfold) over 200ms,
  /// bar + grid together. Unfold re-shows the bar first, at the fully
  /// folded translation, so the grid never jumps; the fold's settle
  /// (bar hidden, translations reset) happens in the status listener
  /// when the forward run completes. A fold/unfold requested while
  /// the opposite run is in flight reverses from the current value.
  void _animateChannelBarFold(bool fold) {
    if (fold) {
      _foldController.forward();
    } else {
      if (_channelBarFolded) setState(() => _channelBarFolded = false);
      _foldController.reverse();
    }
  }

  /// Cancels any fold animation and restores the expanded bar
  /// (upstream resetChannelBarFold): channel list rebuilt / source
  /// changed, so the fold state of the old list must not carry over.
  void _resetChannelBarFold() {
    _foldController.stop();
    _channelFoldDownAccum = 0;
    _lastGridOffset =
        _gridController.hasClients ? _gridController.offset : 0;
    if (_channelBarFolded || _foldAnimation.value > 0) {
      setState(() => _channelBarFolded = false);
      _foldController.value = 0;
    }
  }

  void _scrollGridToTop() {
    if (_channelBarFolded) _animateChannelBarFold(false);
    if (_gridController.hasClients) {
      _gridController.animateTo(
        0,
        duration: const Duration(milliseconds: 300),
        curve: Curves.easeOut,
      );
    }
  }

  /// Same snapshot with a different item list (a channel switch keeps
  /// the title, channels and state text).
  B22DramaTheaterScreen _screenWithItems(
      B22DramaTheaterScreen screen, List<B22DramaItem> items) {
    return B22DramaTheaterScreen(
      title: screen.title,
      stateText: screen.stateText,
      retryLabel: screen.retryLabel,
      loadErrorText: screen.loadErrorText,
      columnCount: screen.columnCount,
      items: items,
      channels: screen.channels,
    );
  }

  Future<void> _onCardTap(B22DramaItem item, int index) async {
    try {
      await _api.openFeedItem(item.id, index);
    } catch (_) {
      // The host finishes the screen underneath; a failed call leaves
      // the grid in place and the user can tap again.
    }
  }

  @override
  Widget build(BuildContext context) {
    final B22DramaTheaterScreen? screen = _screen;
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (bool didPop, Object? result) {
        if (didPop) return;
        _closeScreen();
      },
      child: Scaffold(
        backgroundColor: Colors.black,
        appBar: AppBar(
          backgroundColor: glassButtonColor(context, Colors.black),
          foregroundColor: Colors.white,
          title: Text(screen?.title ?? ''),
          leading: const IconButton(
            icon: const Icon(Icons.arrow_back),
            onPressed: _closeScreen,
          ),
        ),
        body: _buildBody(screen),
      ),
    );
  }

  Widget _buildBody(B22DramaTheaterScreen? screen) {
    if (_loading) {
      return const Center(
        child: CircularProgressIndicator(color: Colors.white),
      );
    }
    if (_errorText != null) {
      // Channel failure (diagnostic text, B2 pattern): no snapshot
      // arrived yet, so there is no host retry label; the whole view
      // is tappable to retry.
      return Center(
        child: GestureDetector(
          onTap: _load,
          behavior: HitTestBehavior.opaque,
          child: Padding(
            padding: const EdgeInsets.all(24),
            child: Text(
              _errorText!,
              style: const TextStyle(color: Colors.white),
              textAlign: TextAlign.center,
            ),
          ),
        ),
      );
    }
    if (screen == null) return const SizedBox.shrink();
    if (screen.loadErrorText.isNotEmpty) {
      // Watchdog timeout: the host snapshot carries the timeout text.
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Text(
                screen.loadErrorText,
                style: const TextStyle(color: Colors.white),
                textAlign: TextAlign.center,
              ),
              const SizedBox(height: 16),
              FilledButton(
                style: FilledButton.styleFrom(
                  side: glassFrameSide(context),
                  backgroundColor: glassButtonColor(
                    context,
                    Theme.of(context).colorScheme.primary,
                  ),
                ),
                onPressed: _load,
                child: Text(screen.retryLabel),
              ),
            ],
          ),
        ),
      );
    }
    final Widget content = screen.items.isEmpty
        ? Center(
            // Native showState: centered text, tappable to retry.
            child: GestureDetector(
              onTap: _load,
              behavior: HitTestBehavior.opaque,
              child: Padding(
                padding: const EdgeInsets.all(24),
                child: Text(
                  screen.stateText,
                  style: const TextStyle(color: Colors.white, fontSize: 15),
                  textAlign: TextAlign.center,
                ),
              ),
            ),
          )
        : RefreshIndicator(
            color: Colors.white,
            backgroundColor: _dramaRefreshBackground,
            onRefresh: _refresh,
            child: GridView.builder(
              controller: _gridController,
              padding: const EdgeInsets.all(8),
              gridDelegate: SliverGridDelegateWithFixedCrossAxisCount(
                crossAxisCount: screen.columnCount,
                mainAxisExtent: _gridRowHeight,
              ),
              itemCount: screen.items.length,
              itemBuilder: (context, index) {
                final B22DramaItem item = screen.items[index];
                return GestureDetector(
                  onTap: () => _onCardTap(item, index),
                  behavior: HitTestBehavior.opaque,
                  child: Padding(
                    padding: const EdgeInsets.all(6),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        PicImage(
                          picUrl: item.picUrl,
                          picReferer: item.picReferer,
                          picCookie: item.picCookie,
                          picUserAgent: item.picUserAgent,
                          picExtraHeadersJson: item.picExtraHeadersJson,
                          fallbackPicUrl: item.fallbackPicUrl,
                          placeholderText: item.placeholderText,
                          placeholderColor: item.placeholderColor,
                          height: _gridPosterHeight,
                        ),
                        const SizedBox(height: 6),
                        Text(
                          item.name,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                              color: Colors.white, fontSize: 13),
                        ),
                        const SizedBox(height: 2),
                        Text(
                          item.remarks,
                          maxLines: 1,
                          overflow: TextOverflow.ellipsis,
                          style: const TextStyle(
                              color: Color(0x99FFFFFF), fontSize: 11),
                        ),
                      ],
                    ),
                  ),
                );
              },
            ),
          );
    if (screen.channels.isEmpty) return content;
    final Widget gridArea = Stack(
      children: [
        Positioned.fill(child: content),
        if (_channelLoading)
          const Center(
            child: SizedBox(
              width: 28,
              height: 28,
              child: CircularProgressIndicator(
                color: Colors.white,
                strokeWidth: 2,
              ),
            ),
          ),
      ],
    );
    return Stack(
      children: [
        AnimatedBuilder(
          animation: _foldAnimation,
          builder: (BuildContext context, Widget? child) {
            final double t = _foldAnimation.value;
            // Settled-folded hides the bar and clears the shift, so
            // the grid does not jump when the bar leaves the layout;
            // mid-flight the bar and the grid slide up together by
            // the bar height (upstream animateChannelBarFold).
            final double shift =
                _channelBarFolded ? 0.0 : -_channelBarHeight * t;
            return Column(
              children: [
                if (_channelBarFolded)
                  const SizedBox.shrink()
                else
                  Transform.translate(
                    offset: Offset(0, shift),
                    child: _channelBar(screen),
                  ),
                Expanded(
                  child: Transform.translate(
                    offset: Offset(0, shift),
                    child: gridArea,
                  ),
                ),
              ],
            );
          },
        ),
        ValueListenableBuilder<bool>(
          valueListenable: _showBackTop,
          builder: (BuildContext context, bool show, Widget? _) {
            return Positioned(
              right: 16,
              bottom: 16,
              child: AnimatedOpacity(
                opacity: show ? 1 : 0,
                duration: const Duration(milliseconds: 150),
                child: IgnorePointer(
                  ignoring: !show,
                  child: _BackTopButton(onPressed: _scrollGridToTop),
                ),
              ),
            );
          },
        ),
      ],
    );
  }

  /// Horizontal channel list above the grid (native channelBar with
  /// TypeAdapter chips: selected pill in the app primary color, white
  /// 14sp text; unselected pill dark). Hidden when the site has no
  /// types, exactly like native refreshChannels.
  Widget _channelBar(B22DramaTheaterScreen screen) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(8, 8, 8, 4),
      child: SizedBox(
        height: 32,
        child: ListView.builder(
          scrollDirection: Axis.horizontal,
          itemCount: screen.channels.length,
          itemBuilder: (context, index) {
            final B22DramaChannel channel = screen.channels[index];
            final bool selected = index == _selectedChannelIndex;
            return Padding(
              padding: const EdgeInsets.symmetric(horizontal: 4),
              child: GestureDetector(
                onTap: () => _onChannelTap(index),
                behavior: HitTestBehavior.opaque,
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    color: selected
                        ? _dramaChannelSelected
                        : _dramaChannelUnselected,
                    borderRadius: BorderRadius.circular(28),
                  ),
                  child: Padding(
                    padding: const EdgeInsets.symmetric(
                        horizontal: 12, vertical: 6),
                    child: Center(
                      child: Text(
                        channel.name,
                        style: const TextStyle(
                            color: Colors.white, fontSize: 14),
                      ),
                    ),
                  ),
                ),
              ),
            );
          },
        ),
      ),
    );
  }
}

/// Back-to-top pill (upstream theaterBackTopBtn, Flutter side): up
/// arrow + "回到顶部", 13sp white on the dark poster-placeholder
/// pill, bottom-right over the grid. The label is hardcoded: the
/// fork's Flutter pages take all locale strings from host snapshots
/// and no snapshot carries a back-to-top string (upstream
/// @string/back_to_top has no Pigeon field); adding one would need a
/// native snapshot change for a single label. Per-batch local copy,
/// not shared, so this batch stays independently revertible.
class _BackTopButton extends StatelessWidget {
  const _BackTopButton({required this.onPressed});

  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) {
    return Material(
      color: _dramaRefreshBackground,
      borderRadius: BorderRadius.circular(18),
      child: InkWell(
        onTap: onPressed,
        borderRadius: BorderRadius.circular(18),
        child: const Padding(
          padding: EdgeInsets.symmetric(horizontal: 12, vertical: 8),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(Icons.arrow_upward, size: 16, color: Colors.white),
              SizedBox(width: 4),
              Text(
                '回到顶部',
                style: TextStyle(fontSize: 13, color: Colors.white),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// The history list: `/drama-history` (native HistoryAdapter).
class B22HistoryPage extends StatefulWidget {
  const B22HistoryPage({super.key});

  @override
  State<B22HistoryPage> createState() => _B22HistoryPageState();
}

class _B22HistoryPageState extends State<B22HistoryPage>
    with WidgetsBindingObserver {
  final B22HostApi _api = B22HostApi();

  B22DramaHistoryScreen? _screen;
  bool _loading = true;
  String? _errorText;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _load();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    // Plan §4.6: refetch on resumed (native reloads history on every
    // setMode(HISTORY); the Flutter page re-reads on return from the
    // detail page so a just-watched drama shows up).
    if (state == AppLifecycleState.resumed && _screen != null) {
      _refresh();
    }
  }

  Future<void> _load() async {
    try {
      final B22DramaHistoryScreen screen = await _api.getHistoryScreen();
      if (!mounted) return;
      setState(() {
        _screen = screen;
        _loading = false;
        _errorText = null;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _loading = false;
        _errorText = e.toString();
      });
    }
  }

  /// Silent refetch (resumed): the old list stays visible until the
  /// new snapshot arrives; a channel failure keeps the old list.
  Future<void> _refresh() async {
    try {
      final B22DramaHistoryScreen screen = await _api.getHistoryScreen();
      if (!mounted) return;
      setState(() {
        _screen = screen;
        _errorText = null;
      });
    } catch (_) {
      // Keep the old list; the next resumed refetch retries.
    }
  }

  Future<void> _onRowTap(B22DramaHistoryItem item) async {
    try {
      await _api.openHistoryItem(
          item.siteKey, item.vodId, item.vodName, item.vodPic);
    } catch (_) {
      // The host opens the native detail page; a failed call leaves
      // the list in place and the user can tap again.
    }
  }

  @override
  Widget build(BuildContext context) {
    final B22DramaHistoryScreen? screen = _screen;
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (bool didPop, Object? result) {
        if (didPop) return;
        _closeScreen();
      },
      child: Scaffold(
        backgroundColor: Colors.black,
        appBar: AppBar(
          backgroundColor: glassButtonColor(context, Colors.black),
          foregroundColor: Colors.white,
          title: Text(screen?.title ?? ''),
          leading: const IconButton(
            icon: const Icon(Icons.arrow_back),
            onPressed: _closeScreen,
          ),
        ),
        body: _buildBody(screen),
      ),
    );
  }

  Widget _buildBody(B22DramaHistoryScreen? screen) {
    if (_loading) {
      return const Center(
        child: CircularProgressIndicator(color: Colors.white),
      );
    }
    if (_errorText != null) {
      // Channel failure (diagnostic text, B2 pattern).
      return Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Text(
            _errorText!,
            style: const TextStyle(color: Colors.white),
            textAlign: TextAlign.center,
          ),
        ),
      );
    }
    if (screen == null) return const SizedBox.shrink();
    // An empty list renders blank, exactly like the native history
    // view (no empty text exists for it).
    return ListView.builder(
      itemCount: screen.items.length,
      itemBuilder: (context, index) {
        final B22DramaHistoryItem item = screen.items[index];
        return GestureDetector(
          onTap: () => _onRowTap(item),
          behavior: HitTestBehavior.opaque,
          child: Padding(
            padding: const EdgeInsets.all(10),
            child: Row(
              children: [
                SizedBox(
                  width: _historyPosterWidth,
                  height: _historyPosterHeight,
                  child: PicImage(
                    picUrl: item.picUrl,
                    picReferer: item.picReferer,
                    picCookie: item.picCookie,
                    picUserAgent: item.picUserAgent,
                    picExtraHeadersJson: item.picExtraHeadersJson,
                    fallbackPicUrl: item.fallbackPicUrl,
                    placeholderText: item.placeholderText,
                    placeholderColor: item.placeholderColor,
                    height: _historyPosterHeight,
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        item.vodName,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                            color: Colors.white, fontSize: 14),
                      ),
                      const SizedBox(height: 5),
                      Text(
                        item.meta,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(
                            color: Color(0x99FFFFFF), fontSize: 12),
                      ),
                    ],
                  ),
                ),
                Text(
                  item.timeText,
                  style: const TextStyle(
                      color: Color(0x80FFFFFF), fontSize: 11),
                ),
              ],
            ),
          ),
        );
      },
    );
  }
}
