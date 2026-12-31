import 'dart:async';
import 'dart:convert';

import 'package:material_ui/material_ui.dart';

/// B8 B2: shared card image (see docs/b8-full-migration-plan.md §4.3/§4.7).
///
/// Image.network with the host-resolved URL and headers. On failure it
/// tries the host fallback URL once, then shows the first-character
/// placeholder. This is the C2 history-card image logic, extracted
/// verbatim so later batches share it; the C2 history page keeps its own
/// inline copy (frozen, never refactored before joint acceptance).
///
/// Loading shows the titled placeholder (never a blank colour block);
/// a load that makes no completion in ~10s is evicted and retried
/// once per URL before falling back / placeholder. No disk cache
/// (Image.network is memory-only); `data:` URLs show the placeholder.
class PicImage extends StatefulWidget {
  const PicImage({
    super.key,
    required this.picUrl,
    required this.picReferer,
    required this.picCookie,
    required this.picUserAgent,
    required this.picExtraHeadersJson,
    required this.fallbackPicUrl,
    required this.placeholderText,
    required this.placeholderColor,
    required this.height,
  });

  final String picUrl;
  final String picReferer;
  final String picCookie;
  final String picUserAgent;
  final String picExtraHeadersJson;
  final String fallbackPicUrl;
  final String placeholderText;
  final int placeholderColor;
  final double height;

  @override
  State<PicImage> createState() => _PicImageState();
}

class _PicImageState extends State<PicImage> {
  /// Browser UA sent when neither the pic directives nor the extra
  /// headers carry one: many poster CDNs 403 the Dart default UA.
  static const String _defaultUserAgent =
      'Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 '
      '(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36';

  bool _triedFallback = false;
  bool _failed = false;
  bool _loaded = false;
  bool _everLoaded = false;
  bool _retryScheduled = false;
  int _retries = 0;
  int _attempt = 0;
  int _errorAttempt = -1;
  int _lastCacheWidth = 0;
  Timer? _timeoutTimer;

  String get _rawUrl =>
      _triedFallback ? widget.fallbackPicUrl : widget.picUrl;

  String get _url {
    final String url = _rawUrl.trim();
    if (url.startsWith('//')) return 'https:$url';
    return url;
  }

  @override
  void initState() {
    super.initState();
    _armTimeout();
  }

  @override
  void didUpdateWidget(PicImage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.picUrl != widget.picUrl ||
        oldWidget.fallbackPicUrl != widget.fallbackPicUrl ||
        oldWidget.picReferer != widget.picReferer ||
        oldWidget.picCookie != widget.picCookie ||
        oldWidget.picUserAgent != widget.picUserAgent ||
        oldWidget.picExtraHeadersJson != widget.picExtraHeadersJson) {
      // Recycled card, new poster: reset every attempt state so the
      // previous item's failure/fallback/loaded poster never sticks
      // to this one (including _everLoaded, which kept the old
      // poster on screen through gapless playback).
      _triedFallback = false;
      _failed = false;
      _loaded = false;
      _everLoaded = false;
      _retryScheduled = false;
      _retries = 0;
      _errorAttempt = -1;
      _attempt++;
      _armTimeout();
    }
  }

  @override
  void dispose() {
    _timeoutTimer?.cancel();
    super.dispose();
  }

  /// ~10s without completion: evict and retry once, then fall back
  /// to the fallback URL / titled placeholder.
  void _armTimeout() {
    _timeoutTimer?.cancel();
    if (_url.isEmpty || _url.startsWith('data:')) return;
    _timeoutTimer = Timer(const Duration(seconds: 10), () {
      if (!mounted || _loaded || _failed) return;
      _retryOrGiveUp();
    });
  }

  void _retryOrGiveUp() {
    if (_retryScheduled || !mounted || _loaded || _failed) return;
    if (_errorAttempt == _attempt && _retries > 0) return;
    _retryScheduled = true;
    WidgetsBinding.instance.addPostFrameCallback((_) async {
      _retryScheduled = false;
      if (!mounted || _loaded || _failed) return;
      if (_retries < 1) {
        _retries++;
        _errorAttempt = _attempt;
        // 真重发：Image.network 带 cacheWidth 时缓存键是
        // ResizeImage，只驱逐 NetworkImage 驱不掉失败缓存，
        // 重试会立刻吃同一份失败。按同一键驱逐并等它完成。
        final NetworkImage provider = NetworkImage(_url, headers: _headers());
        if (_lastCacheWidth > 0) {
          await ResizeImage(provider, width: _lastCacheWidth).evict();
        }
        await provider.evict();
        if (!mounted || _loaded || _failed) return;
        setState(() {
          _attempt++;
          _loaded = false;
          _everLoaded = false;
        });
        _armTimeout();
      } else if (!_triedFallback && widget.fallbackPicUrl.isNotEmpty) {
        setState(() {
          _triedFallback = true;
          _retries = 0;
          _attempt++;
          _loaded = false;
        });
        _armTimeout();
      } else {
        setState(() => _failed = true);
      }
    });
  }

  Map<String, String> _headers() {
    final Map<String, String> headers = <String, String>{};
    if (widget.picExtraHeadersJson.isNotEmpty) {
      try {
        final Object? decoded = jsonDecode(widget.picExtraHeadersJson);
        if (decoded is Map<String, dynamic>) {
          decoded.forEach((key, value) {
            if (value != null) headers[key] = value.toString();
          });
        }
      } catch (_) {
        // Malformed extras are ignored; the named headers still apply.
      }
    }
    if (widget.picReferer.isNotEmpty) headers['Referer'] = widget.picReferer;
    if (widget.picCookie.isNotEmpty) headers['Cookie'] = widget.picCookie;
    if (widget.picUserAgent.isNotEmpty) {
      headers['User-Agent'] = widget.picUserAgent;
    }
    final bool hasUserAgent = headers.keys
        .any((String key) => key.toLowerCase() == 'user-agent');
    if (!hasUserAgent) headers['User-Agent'] = _defaultUserAgent;
    return headers;
  }

  Widget _placeholder() {
    // 占位字清晰：字号随卡高缩放（小行不溢出、大卡不发虚），
    // 粗体+阴影压住饱和底色，浅色占位底上也读得清。
    final double fontSize = (widget.height * 0.36).clamp(14.0, 44.0);
    return Container(
      width: double.infinity,
      height: widget.height,
      color: Color(widget.placeholderColor),
      alignment: Alignment.center,
      padding: const EdgeInsets.symmetric(horizontal: 6),
      child: Text(
        widget.placeholderText,
        style: TextStyle(
          color: Colors.white,
          fontSize: fontSize,
          fontWeight: FontWeight.w700,
          height: 1.1,
          shadows: const <Shadow>[
            Shadow(color: Color(0x66000000), blurRadius: 4, offset: Offset(0, 1)),
          ],
        ),
        textAlign: TextAlign.center,
        maxLines: 2,
        overflow: TextOverflow.ellipsis,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final String url = _url;
    if (url.isEmpty || url.startsWith('data:') || _failed) {
      return _placeholder();
    }
    // Loading backdrop is the titled placeholder (saturated, like
    // the failure placeholder), never a blank colour block or the
    // light surface container.
    return Container(
      color: Color(widget.placeholderColor),
      child: LayoutBuilder(
        builder: (BuildContext context, BoxConstraints constraints) {
          final double ratio = MediaQuery.devicePixelRatioOf(context);
          final double displayWidth = constraints.maxWidth.isFinite &&
                  constraints.maxWidth > 0
              ? constraints.maxWidth
              : widget.height * 2;
          final int cacheWidth =
              (displayWidth * ratio).round().clamp(120, 1080);
          _lastCacheWidth = cacheWidth;
          return Image.network(
            url,
            key: ValueKey<String>('$url#$_attempt'),
            headers: _headers(),
            fit: BoxFit.cover,
            width: double.infinity,
            height: widget.height,
            cacheWidth: cacheWidth,
            gaplessPlayback: true,
            loadingBuilder: (BuildContext context, Widget child,
                ImageChunkEvent? loadingProgress) {
              if (loadingProgress == null) return child;
              // A recycled card keeps its previous poster on screen
              // (gapless) instead of flashing the placeholder.
              return _everLoaded ? child : _placeholder();
            },
            frameBuilder: (BuildContext context, Widget child,
                int? frame, bool wasSynchronouslyLoaded) {
              if (frame == null) {
                return _everLoaded ? child : _placeholder();
              }
              _loaded = true;
              _everLoaded = true;
              _timeoutTimer?.cancel();
              return child;
            },
            errorBuilder: (context, error, stackTrace) {
              _retryOrGiveUp();
              return _placeholder();
            },
          );
        },
      ),
    );
  }
}
