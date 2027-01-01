import 'dart:async';
import 'dart:collection';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/services.dart' show MethodChannel;
import 'package:material_ui/material_ui.dart';

/// Shared poster pipeline for every Flutter surface (home cards,
/// immersive hero/sections, RFW theme images, history, palette
/// sampling).
///
/// Why this exists: the old path was bare `Image.network` per
/// widget — memory-only cache (every cold start / restart /
/// scroll-back re-downloaded every poster), no concurrency or
/// priority control (a slow host's requests queued ahead of the
/// visible screen, off-screen cards kept downloading), several
/// surfaces decoded the ORIGINAL image with no cacheWidth
/// (immersive hero, RFW images), and palette sampling downloaded
/// the same poster a second time at full size under a different
/// cache key. On a slow source that reads as a wall of
/// first-character placeholders.
///
/// This loader fixes the family in one place:
///  * disk cache (host cacheDir/poster_cache_flutter, 256 MB,
///    30-day TTL, LRU prune) + 40 MB compressed-bytes memory LRU,
///    so a restart / scroll-back shows posters instantly;
///  * in-flight de-duplication by URL+headers fingerprint (the
///    card, the hero and the palette sampler share one download);
///  * bounded concurrency (8 global, 4 per host) with priority:
///    visible posters first, prefetch next, palette sampling last;
///  * cancellation: a recycled/disposed card drops its queued
///    request, and a running download nobody wants any more is
///    aborted after a short grace period (a fast scroll back
///    revives it instead of restarting);
///  * a real timeout budget (8 s to first byte, 6 s stall,
///    15 s total) with one fast retry, a 403 Referer flip
///    (strip a Referer the CDN rejects / add the origin Referer
///    a CDN demands), fallback-URL handling in [PosterImage],
///    and magic-byte validation so an HTML error page served
///    with 200 never reaches the decoder;
///  * decode at display size ([PosterImage] cacheWidth capped by
///    an effective pixel ratio of 2) instead of original size.
///
/// The cache key hashes URL + the request headers that change the
/// response (Referer/Cookie/UA/extras), so the same URL served
/// differently per site never cross-contaminates, and no cookie
/// is ever written to disk in plain text (hash only).
enum PosterPriority { visible, prefetch, palette }

/// Why a poster load failed, so the placeholder can say so
/// instead of spinning on a generic block: a slow/rate-limited
/// SOURCE is a different problem from our loading pipeline, and
/// the user (and we) should be able to tell them apart.
enum PosterFailureKind { timeout, http, network, invalid, cancelled }

class PosterLoadException implements Exception {
  const PosterLoadException(this.kind, {this.status});

  final PosterFailureKind kind;
  final int? status;

  /// Short user-facing reason for the failed placeholder.
  String get reason {
    switch (kind) {
      case PosterFailureKind.timeout:
        return '海报源响应慢';
      case PosterFailureKind.http:
        if (status == 403) return '海报被源站拦截(403)';
        if (status == 404) return '海报不存在(404)';
        if (status == 429) return '海报源限流(429)';
        return '海报加载失败($status)';
      case PosterFailureKind.network:
        return '网络加载失败';
      case PosterFailureKind.invalid:
        return '海报数据无效';
      case PosterFailureKind.cancelled:
        return '海报加载已取消';
    }
  }

  @override
  String toString() => 'PosterLoadException($kind, $status)';
}

/// Browser UA sent when neither the pic directives nor the extra
/// headers carry one: many poster CDNs 403 the Dart default UA.
const String posterDefaultUserAgent =
    'Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 '
    '(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36';

/// Normalises a poster URL from a source: trims, completes a
/// protocol-relative `//host/...` with https, and percent-encodes
/// raw spaces (common in scraped pic fields).
String normalizePosterUrl(String raw) {
  String url = raw.trim();
  if (url.startsWith('//')) url = 'https:$url';
  if (url.contains(' ')) url = url.replaceAll(' ', '%20');
  return url;
}

/// Builds request headers from the host-resolved pic directives —
/// the one implementation every surface shares (PicImage, the
/// immersive home and history each had their own copy, and the
/// immersive/RFW copies dropped the default UA).
Map<String, String> posterHeaders({
  String referer = '',
  String cookie = '',
  String userAgent = '',
  String extraHeadersJson = '',
}) {
  final Map<String, String> headers = <String, String>{};
  if (extraHeadersJson.isNotEmpty) {
    try {
      final Object? decoded = jsonDecode(extraHeadersJson);
      if (decoded is Map<String, dynamic>) {
        decoded.forEach((String key, dynamic value) {
          if (value != null) headers[key] = value.toString();
        });
      }
    } catch (_) {
      // Malformed extras are ignored; the named headers still apply.
    }
  }
  if (referer.isNotEmpty) headers['Referer'] = referer;
  if (cookie.isNotEmpty) headers['Cookie'] = cookie;
  if (userAgent.isNotEmpty) headers['User-Agent'] = userAgent;
  final bool hasUserAgent = headers.keys.any(
    (String key) => key.toLowerCase() == 'user-agent',
  );
  if (!hasUserAgent) headers['User-Agent'] = posterDefaultUserAgent;
  return headers;
}

class PosterLoadHandle {
  PosterLoadHandle(this.future, this._cancel);

  final Future<Uint8List> future;
  final void Function() _cancel;
  bool _cancelled = false;

  void cancel() {
    if (_cancelled) return;
    _cancelled = true;
    _cancel();
  }
}

class _Job {
  _Job({
    required this.key,
    required this.url,
    required this.headers,
    required this.priority,
    required this.seq,
  });

  final String key;
  final String url;
  final Map<String, String> headers;
  PosterPriority priority;
  final int seq;
  final Completer<Uint8List> completer = Completer<Uint8List>();
  int refs = 0;
  bool running = false;
  bool aborted = false;
  HttpClientRequest? request;
  Timer? graceTimer;

  String get host {
    try {
      return Uri.parse(url).host.toLowerCase();
    } catch (_) {
      return '';
    }
  }
}

class PosterLoader {
  PosterLoader._();

  static final PosterLoader instance = PosterLoader._();

  static const int _maxConcurrent = 8;
  static const int _maxPerHost = 4;
  static const int _memCacheCapBytes = 40 * 1024 * 1024;
  static const int _diskCacheCapBytes = 256 * 1024 * 1024;
  static const int _maxPosterBytes = 12 * 1024 * 1024;
  static const Duration _diskTtl = Duration(days: 30);
  static const Duration _negativeTtl = Duration(seconds: 15);

  final LinkedHashMap<String, Uint8List> _mem =
      LinkedHashMap<String, Uint8List>();
  int _memBytes = 0;
  final Map<String, _Job> _inflight = <String, _Job>{};
  final List<_Job> _queue = <_Job>[];
  final Map<String, (DateTime, Duration)> _failures =
      <String, (DateTime, Duration)>{};
  int _running = 0;
  int _seq = 0;
  int _writesSincePrune = 0;
  HttpClient? _client;
  Future<Directory?>? _dirFuture;

  HttpClient get _http {
    HttpClient? client = _client;
    if (client == null) {
      client = HttpClient()
        ..maxConnectionsPerHost = 6
        ..idleTimeout = const Duration(seconds: 15)
        ..connectionTimeout = const Duration(seconds: 8);
      _client = client;
    }
    return client;
  }

  String _keyFor(String url, Map<String, String> headers) {
    final List<String> names = headers.keys.toList()..sort();
    final StringBuffer seed = StringBuffer(url);
    for (final String name in names) {
      seed
        ..write('\n')
        ..write(name.toLowerCase())
        ..write(':')
        ..write(headers[name]);
    }
    final String text = seed.toString();
    // Two FNV-1a 64 passes with different offsets: a 128-bit
    // fingerprint, plenty for a cache file name, with no crypto
    // dependency. The URL length rides along as a third check.
    int hash(int offset) {
      int h = offset;
      for (final int unit in text.codeUnits) {
        h ^= unit & 0xff;
        h = (h * 0x100000001b3) & 0xffffffffffffffff;
        h ^= (unit >> 8) & 0xff;
        h = (h * 0x100000001b3) & 0xffffffffffffffff;
      }
      return h;
    }

    // Dart ints are signed 64-bit: render via 32-bit halves so
    // the file name never carries a '-' sign.
    String hex(int v) =>
        ((v >> 32) & 0xffffffff).toRadixString(16).padLeft(8, '0') +
        (v & 0xffffffff).toRadixString(16).padLeft(8, '0');
    return '${hex(hash(0xcbf29ce484222325))}'
        '${hex(hash(0x84222325cbf29ce4))}_${text.length}';
  }

  /// Loads poster bytes for [rawUrl]. Cache hits (memory, then
  /// disk) resolve without touching the network. [force] bypasses
  /// the short negative cache (manual tap-to-retry).
  PosterLoadHandle load(
    String rawUrl, {
    Map<String, String> headers = const <String, String>{},
    PosterPriority priority = PosterPriority.visible,
    bool force = false,
  }) {
    final String url = normalizePosterUrl(rawUrl);
    if (url.isEmpty) {
      return PosterLoadHandle(
        Future<Uint8List>.error(StateError('empty poster url')),
        () {},
      );
    }
    if (url.startsWith('data:')) {
      return PosterLoadHandle(_decodeDataUrl(url), () {});
    }
    final Map<String, String> effective = headers.isEmpty
        ? const <String, String>{'User-Agent': posterDefaultUserAgent}
        : headers;
    final String key = _keyFor(url, effective);

    final Uint8List? memHit = _mem.remove(key);
    if (memHit != null) {
      _mem[key] = memHit; // LRU touch
      return PosterLoadHandle(Future<Uint8List>.value(memHit), () {});
    }

    final _Job? existing = _inflight[key];
    if (existing != null && !existing.aborted) {
      existing.refs++;
      existing.graceTimer?.cancel();
      existing.graceTimer = null;
      // A visible card joining a prefetch/palette job promotes it:
      // the download now matters to the screen.
      if (priority.index < existing.priority.index) {
        existing.priority = priority;
        _pump();
      }
      return PosterLoadHandle(existing.completer.future, () {
        _release(existing);
      });
    }

    if (!force) {
      final (DateTime, Duration)? failure = _failures[key];
      if (failure != null &&
          DateTime.now().difference(failure.$1) < failure.$2) {
        return PosterLoadHandle(
          Future<Uint8List>.error(StateError('poster recently failed')),
          () {},
        );
      }
    }

    final _Job job = _Job(
      key: key,
      url: url,
      headers: effective,
      priority: priority,
      seq: _seq++,
    )..refs = 1;
    _inflight[key] = job;
    _queue.add(job);
    _pump();
    return PosterLoadHandle(job.completer.future, () => _release(job));
  }

  /// Warms the cache for a poster that is about to be needed
  /// (next banner page, next hero). Low priority: it never takes
  /// a slot from a visible poster, and a failure is silent.
  void prefetch(
    String rawUrl, {
    Map<String, String> headers = const <String, String>{},
  }) {
    final String url = normalizePosterUrl(rawUrl);
    if (url.isEmpty || url.startsWith('data:')) return;
    final PosterLoadHandle handle = load(
      url,
      headers: headers,
      priority: PosterPriority.prefetch,
    );
    unawaited(handle.future.then((_) {}, onError: (Object _) {}));
  }

  /// True when [rawUrl] is already in the memory cache (palette
  /// sampling can then run immediately instead of deferring).
  bool isMemoryCached(
    String rawUrl, {
    Map<String, String> headers = const <String, String>{},
  }) {
    final String url = normalizePosterUrl(rawUrl);
    if (url.isEmpty) return false;
    final Map<String, String> effective = headers.isEmpty
        ? const <String, String>{'User-Agent': posterDefaultUserAgent}
        : headers;
    return _mem.containsKey(_keyFor(url, effective));
  }

  Future<Uint8List> _decodeDataUrl(String url) async {
    final int comma = url.indexOf(',');
    if (comma < 0) throw StateError('bad data url');
    final String meta = url.substring(0, comma);
    final String payload = url.substring(comma + 1);
    if (meta.contains(';base64')) return base64Decode(payload);
    return Uint8List.fromList(utf8.encode(Uri.decodeComponent(payload)));
  }

  void _release(_Job job) {
    job.refs--;
    if (job.refs > 0 || job.completer.isCompleted) return;
    if (!job.running) {
      // Still queued: dropping it frees the slot for a poster
      // that is actually on screen.
      _queue.remove(job);
      if (_inflight[job.key] == job) _inflight.remove(job.key);
      job.aborted = true;
      if (!job.completer.isCompleted) {
        job.completer.completeError(StateError('poster load cancelled'));
      }
      return;
    }
    // Running but unwanted (fast scroll past): give a short grace
    // period — scrolling straight back revives the same download —
    // then abort the socket so it stops eating bandwidth.
    job.graceTimer?.cancel();
    job.graceTimer = Timer(const Duration(milliseconds: 400), () {
      if (job.refs > 0 || job.completer.isCompleted) return;
      job.aborted = true;
      if (_inflight[job.key] == job) _inflight.remove(job.key);
      try {
        job.request?.abort();
      } catch (_) {}
      if (!job.completer.isCompleted) {
        job.completer.completeError(StateError('poster load cancelled'));
      }
    });
  }

  void _pump() {
    while (_running < _maxConcurrent && _queue.isNotEmpty) {
      _queue.sort((_Job a, _Job b) {
        final int byPriority = a.priority.index.compareTo(b.priority.index);
        return byPriority != 0 ? byPriority : a.seq.compareTo(b.seq);
      });
      _Job? next;
      for (final _Job job in _queue) {
        final int hostRunning = _inflight.values
            .where((_Job j) => j.running && j.host == job.host)
            .length;
        if (hostRunning < _maxPerHost) {
          next = job;
          break;
        }
      }
      if (next == null) return; // every queued host is saturated
      _queue.remove(next);
      next.running = true;
      _running++;
      unawaited(_run(next));
    }
  }

  Future<void> _run(_Job job) async {
    try {
      final Uint8List? diskHit = await _readDisk(job.key);
      if (diskHit != null) {
        _remember(job.key, diskHit);
        if (!job.completer.isCompleted) job.completer.complete(diskHit);
        return;
      }
      if (job.aborted) return;
      final Uint8List bytes = await _fetchWithRetry(job);
      _failures.remove(job.key);
      _remember(job.key, bytes);
      unawaited(_writeDisk(job.key, bytes));
      if (!job.completer.isCompleted) job.completer.complete(bytes);
    } catch (rawError) {
      final Object error = _normalizeError(rawError);
      if (!job.aborted) {
        // Rate-limited source: back off longer instead of
        // hammering it on every scroll pass.
        final bool rateLimited =
            error is PosterLoadException && error.status == 429;
        _failures[job.key] = (
          DateTime.now(),
          rateLimited ? const Duration(seconds: 60) : _negativeTtl,
        );
      }
      if (!job.completer.isCompleted) job.completer.completeError(error);
    } finally {
      job.running = false;
      _running--;
      if (_inflight[job.key] == job) _inflight.remove(job.key);
      _pump();
    }
  }

  void _remember(String key, Uint8List bytes) {
    final Uint8List? old = _mem.remove(key);
    if (old != null) _memBytes -= old.length;
    _mem[key] = bytes;
    _memBytes += bytes.length;
    while (_memBytes > _memCacheCapBytes && _mem.length > 1) {
      final String eldest = _mem.keys.first;
      _memBytes -= _mem.remove(eldest)!.length;
    }
  }

  Object _normalizeError(Object error) {
    if (error is PosterLoadException) return error;
    if (error is _PosterHttpException) {
      return PosterLoadException(PosterFailureKind.http, status: error.status);
    }
    if (error is TimeoutException) {
      return const PosterLoadException(PosterFailureKind.timeout);
    }
    if (error is SocketException || error is HttpException) {
      return const PosterLoadException(PosterFailureKind.network);
    }
    return error;
  }

  Future<Uint8List> _fetchWithRetry(_Job job) async {
    Object? lastError;
    Map<String, String> headers = job.headers;
    bool refererFlipped = false;
    for (int attempt = 0; attempt < 3; attempt++) {
      if (job.aborted) throw StateError('poster load cancelled');
      try {
        return await _fetch(job, headers);
      } on _PosterHttpException catch (error) {
        lastError = error;
        if (error.status == 403 && !refererFlipped) {
          // Anti-hotlink CDNs split both ways: some 403 a foreign
          // Referer, others 403 a missing one. Flip once.
          refererFlipped = true;
          headers = Map<String, String>.of(headers);
          final String? referer =
              headers.remove('Referer') ?? headers.remove('referer');
          if (referer == null) {
            final Uri uri = Uri.parse(job.url);
            headers['Referer'] = '${uri.scheme}://${uri.host}/';
          }
          continue;
        }
        // 429 = source rate-limiting us: retrying immediately
        // only makes it worse. Other 4xx will not heal either.
        // Both fail fast to the fallback URL / reason placeholder.
        if (error.status < 500 || attempt == 2) rethrow;
      } catch (error) {
        lastError = error;
        if (job.aborted) rethrow;
        // Source-slow timeout: do NOT retry the same slow URL —
        // that just doubles the placeholder time. Fail fast so
        // the widget switches to the fallback image / shows the
        // reason. Transient network errors get one fast retry.
        if (error is TimeoutException ||
            (error is PosterLoadException &&
                error.kind == PosterFailureKind.timeout)) {
          rethrow;
        }
        if (attempt >= 1) rethrow;
      }
      await Future<void>.delayed(const Duration(milliseconds: 400));
    }
    throw lastError ?? StateError('poster load failed');
  }

  Future<Uint8List> _fetch(_Job job, Map<String, String> headers) async {
    final Uri uri = Uri.parse(job.url);
    final HttpClientRequest request = await _http
        .getUrl(uri)
        .timeout(const Duration(seconds: 8));
    job.request = request;
    request.followRedirects = true;
    request.maxRedirects = 5;
    headers.forEach((String name, String value) {
      try {
        request.headers.set(name, value);
      } catch (_) {
        // A malformed extra header must not kill the poster.
      }
    });
    if (request.headers.value(HttpHeaders.acceptHeader) == null) {
      request.headers.set(
        HttpHeaders.acceptHeader,
        'image/avif,image/webp,image/png,image/jpeg,image/*,*/*;q=0.8',
      );
    }
    final HttpClientResponse response = await request.close().timeout(
      const Duration(seconds: 8),
    );
    if (response.statusCode < 200 || response.statusCode >= 300) {
      unawaited(response.drain<void>().catchError((Object _) {}));
      throw _PosterHttpException(response.statusCode);
    }
    if (response.contentLength > _maxPosterBytes) {
      try {
        request.abort();
      } catch (_) {}
      throw const PosterLoadException(PosterFailureKind.invalid);
    }
    final BytesBuilder builder = BytesBuilder(copy: false);
    final Completer<void> done = Completer<void>();
    Timer? stallTimer;
    void armStall() {
      stallTimer?.cancel();
      stallTimer = Timer(const Duration(seconds: 5), () {
        try {
          request.abort();
        } catch (_) {}
        if (!done.isCompleted) {
          done.completeError(
            const PosterLoadException(PosterFailureKind.timeout),
          );
        }
      });
    }

    armStall();
    final StreamSubscription<List<int>> sub = response.listen(
      (List<int> chunk) {
        armStall();
        builder.add(chunk);
        if (builder.length > _maxPosterBytes) {
          try {
            request.abort();
          } catch (_) {}
          if (!done.isCompleted) {
            done.completeError(
              const PosterLoadException(PosterFailureKind.invalid),
            );
          }
        }
      },
      onError: (Object error) {
        if (!done.isCompleted) done.completeError(error);
      },
      onDone: () {
        if (!done.isCompleted) done.complete();
      },
      cancelOnError: true,
    );
    try {
      await done.future.timeout(const Duration(seconds: 10));
    } finally {
      stallTimer?.cancel();
      await sub.cancel();
    }
    final Uint8List bytes = builder.takeBytes();
    if (!_looksLikeImage(bytes)) {
      // 200 + HTML/JSON error page (hotlink guard, captive
      // portal): fail so the fallback URL / placeholder path runs
      // instead of feeding it to the decoder.
      throw const PosterLoadException(PosterFailureKind.invalid);
    }
    return bytes;
  }

  bool _looksLikeImage(Uint8List b) {
    if (b.length < 12) return false;
    // JPEG
    if (b[0] == 0xff && b[1] == 0xd8) return true;
    // PNG
    if (b[0] == 0x89 && b[1] == 0x50 && b[2] == 0x4e && b[3] == 0x47) {
      return true;
    }
    // GIF
    if (b[0] == 0x47 && b[1] == 0x49 && b[2] == 0x46) return true;
    // WebP (RIFF....WEBP) / BMP
    if (b[0] == 0x52 && b[1] == 0x49 && b[2] == 0x46 && b[3] == 0x46) {
      return true;
    }
    if (b[0] == 0x42 && b[1] == 0x4d) return true;
    // AVIF/HEIF family: ....ftyp
    if (b[4] == 0x66 && b[5] == 0x74 && b[6] == 0x79 && b[7] == 0x70) {
      return true;
    }
    return false;
  }

  Future<Directory?> _cacheDir() {
    return _dirFuture ??= () async {
      try {
        const MethodChannel channel = MethodChannel(
          'com.github.maoyingshi.osc.tv/ui_config',
        );
        final String? path = await channel.invokeMethod<String>(
          'getPosterCacheDir',
        );
        if (path != null && path.isNotEmpty) {
          final Directory dir = Directory(path);
          await dir.create(recursive: true);
          unawaited(_pruneDisk(dir));
          return dir;
        }
      } catch (_) {
        // Host without the method (older build): fall through.
      }
      try {
        final Directory dir = Directory(
          '${Directory.systemTemp.path}/poster_cache_flutter',
        );
        await dir.create(recursive: true);
        unawaited(_pruneDisk(dir));
        return dir;
      } catch (_) {
        return null;
      }
    }();
  }

  Future<Uint8List?> _readDisk(String key) async {
    try {
      final Directory? dir = await _cacheDir();
      if (dir == null) return null;
      final File file = File('${dir.path}/$key.img');
      final FileStat stat = await file.stat();
      if (stat.type == FileSystemEntityType.notFound) return null;
      if (DateTime.now().difference(stat.modified) > _diskTtl) {
        unawaited(file.delete().catchError((Object _) => file));
        return null;
      }
      final Uint8List bytes = await file.readAsBytes();
      if (!_looksLikeImage(bytes)) {
        unawaited(file.delete().catchError((Object _) => file));
        return null;
      }
      // LRU touch, at most once a day per file.
      if (DateTime.now().difference(stat.modified) > const Duration(days: 1)) {
        unawaited(
          file.setLastModified(DateTime.now()).catchError((Object _) {}),
        );
      }
      return bytes;
    } catch (_) {
      return null;
    }
  }

  Future<void> _writeDisk(String key, Uint8List bytes) async {
    try {
      final Directory? dir = await _cacheDir();
      if (dir == null) return;
      final File tmp = File('${dir.path}/$key.tmp');
      await tmp.writeAsBytes(bytes, flush: false);
      await tmp.rename('${dir.path}/$key.img');
      if (++_writesSincePrune >= 50) {
        _writesSincePrune = 0;
        unawaited(_pruneDisk(dir));
      }
    } catch (_) {
      // Disk cache is best-effort; the poster is already shown.
    }
  }

  Future<void> _pruneDisk(Directory dir) async {
    try {
      final List<File> files = <File>[];
      int total = 0;
      await for (final FileSystemEntity entity in dir.list()) {
        if (entity is! File) continue;
        final FileStat stat = await entity.stat();
        if (entity.path.endsWith('.tmp') ||
            DateTime.now().difference(stat.modified) > _diskTtl) {
          unawaited(entity.delete().catchError((Object _) => entity));
          continue;
        }
        files.add(entity);
        total += stat.size;
      }
      if (total <= _diskCacheCapBytes) return;
      final List<(File, DateTime, int)> dated = <(File, DateTime, int)>[];
      for (final File file in files) {
        final FileStat stat = await file.stat();
        dated.add((file, stat.modified, stat.size));
      }
      dated.sort((a, b) => a.$2.compareTo(b.$2));
      for (final (File file, _, int size) in dated) {
        if (total <= _diskCacheCapBytes) break;
        total -= size;
        unawaited(file.delete().catchError((Object _) => file));
      }
    } catch (_) {}
  }
}

class _PosterHttpException implements Exception {
  _PosterHttpException(this.status);

  final int status;

  @override
  String toString() => 'poster HTTP $status';
}

/// Decodes poster [bytes] at a tiny size for palette sampling —
/// never the original resolution. Returns null on any failure.
Future<ui.Image?> decodePosterSmall(Uint8List bytes, {int size = 48}) async {
  try {
    final ui.Codec codec = await ui.instantiateImageCodec(
      bytes,
      targetWidth: size,
      targetHeight: size,
    );
    final ui.FrameInfo frame = await codec.getNextFrame();
    return frame.image;
  } catch (_) {
    return null;
  }
}

/// The one poster widget: loads through [PosterLoader] (disk +
/// memory cache, bounded priority concurrency, cancellation),
/// decodes at display size, tries [fallbackUrl] once, then shows
/// [placeholder] with a tap-to-retry hint. A recycled widget
/// (new URL) resets immediately — the previous item's poster is
/// never left on screen.
class PosterImage extends StatefulWidget {
  const PosterImage({
    super.key,
    required this.url,
    this.fallbackUrl = '',
    this.headers = const <String, String>{},
    required this.placeholder,
    this.fit = BoxFit.cover,
    this.alignment = Alignment.center,
    this.width,
    this.height,
    this.maxDecodeWidth = 1080,
    this.showRetryHint = true,
    this.priority = PosterPriority.visible,
  });

  final String url;
  final String fallbackUrl;
  final Map<String, String> headers;
  final Widget placeholder;
  final BoxFit fit;
  final AlignmentGeometry alignment;
  final double? width;
  final double? height;

  /// Hard cap on the decoded width. Cards pass a smaller cap than
  /// the hero: decoding a 2000px original for a 120dp card was
  /// pure waste (and evicted everything else from ImageCache).
  final int maxDecodeWidth;
  final bool showRetryHint;
  final PosterPriority priority;

  @override
  State<PosterImage> createState() => _PosterImageState();
}

class _PosterImageState extends State<PosterImage> {
  Uint8List? _bytes;
  bool _failed = false;
  String _failureReason = '海报加载失败';
  bool _triedFallback = false;
  bool _fadeIn = false;
  int _generation = 0;
  PosterLoadHandle? _handle;

  String get _currentUrl => _triedFallback ? widget.fallbackUrl : widget.url;

  @override
  void initState() {
    super.initState();
    _start(force: false);
  }

  @override
  void didUpdateWidget(PosterImage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.url != widget.url ||
        oldWidget.fallbackUrl != widget.fallbackUrl ||
        !_sameHeaders(oldWidget.headers, widget.headers)) {
      _triedFallback = false;
      _start(force: false);
    }
  }

  bool _sameHeaders(Map<String, String> a, Map<String, String> b) {
    if (identical(a, b)) return true;
    if (a.length != b.length) return false;
    for (final MapEntry<String, String> entry in a.entries) {
      if (b[entry.key] != entry.value) return false;
    }
    return true;
  }

  @override
  void dispose() {
    _generation++;
    _handle?.cancel();
    super.dispose();
  }

  void _start({required bool force}) {
    final int generation = ++_generation;
    _handle?.cancel();
    _bytes = null;
    _failed = false;
    _fadeIn = false;
    final String url = _currentUrl;
    if (normalizePosterUrl(url).isEmpty) {
      _failed = true;
      return;
    }
    final DateTime started = DateTime.now();
    final PosterLoadHandle handle = PosterLoader.instance.load(
      url,
      headers: widget.headers,
      priority: widget.priority,
      force: force,
    );
    _handle = handle;
    unawaited(
      handle.future.then(
        (Uint8List bytes) {
          if (!mounted || generation != _generation) return;
          setState(() {
            _bytes = bytes;
            // Cache hits land in a few ms: show them instantly, no
            // fade delay. A real download fades in gently.
            _fadeIn =
                DateTime.now().difference(started) >
                const Duration(milliseconds: 60);
          });
        },
        onError: (Object error) {
          if (!mounted || generation != _generation) return;
          if (error is PosterLoadException) {
            _failureReason = error.reason;
          }
          if (!_triedFallback &&
              widget.fallbackUrl.isNotEmpty &&
              normalizePosterUrl(widget.fallbackUrl) !=
                  normalizePosterUrl(widget.url)) {
            _triedFallback = true;
            _start(force: false);
            return;
          }
          setState(() => _failed = true);
        },
      ),
    );
  }

  void _retry() {
    _triedFallback = false;
    setState(() => _start(force: true));
  }

  @override
  Widget build(BuildContext context) {
    final Uint8List? bytes = _bytes;
    if (bytes == null) {
      if (!_failed) return widget.placeholder;
      if (!widget.showRetryHint) return widget.placeholder;
      return GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: _retry,
        child: SizedBox(
          width: widget.width,
          height: widget.height,
          child: Stack(
            fit: StackFit.expand,
            children: <Widget>[
              widget.placeholder,
              Positioned(
                left: 0,
                right: 0,
                bottom: 6,
                child: Center(
                  child: Container(
                    padding: const EdgeInsets.symmetric(
                      horizontal: 8,
                      vertical: 3,
                    ),
                    decoration: BoxDecoration(
                      color: const Color(0x99000000),
                      borderRadius: BorderRadius.circular(10),
                    ),
                    child: Text(
                      '$_failureReason · 点击重试',
                      style: const TextStyle(color: Colors.white, fontSize: 11),
                      maxLines: 1,
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
      );
    }
    return LayoutBuilder(
      builder: (BuildContext context, BoxConstraints constraints) {
        final double ratio = MediaQuery.devicePixelRatioOf(context)
            .clamp(1.0, 2.0);
        double displayWidth = constraints.maxWidth;
        if (!displayWidth.isFinite || displayWidth <= 0) {
          displayWidth = widget.width ?? (widget.height ?? 180) * 0.75;
        }
        final int cacheWidth = (displayWidth * ratio).round().clamp(
          120,
          widget.maxDecodeWidth,
        );
        final Widget image = Image.memory(
          bytes,
          fit: widget.fit,
          alignment: widget.alignment,
          width:
              widget.width ??
              (constraints.maxWidth.isFinite ? constraints.maxWidth : null),
          height:
              widget.height ??
              (constraints.maxHeight.isFinite ? constraints.maxHeight : null),
          cacheWidth: cacheWidth,
          gaplessPlayback: true,
          errorBuilder:
              (BuildContext context, Object error, StackTrace? stackTrace) {
                // Bytes passed the magic check but do not decode
                // (truncated/corrupt): fall through to the fallback
                // URL / tap-to-retry instead of a dead placeholder.
                WidgetsBinding.instance.addPostFrameCallback((_) {
                  if (!mounted || _bytes == null) return;
                  if (!_triedFallback &&
                      widget.fallbackUrl.isNotEmpty &&
                      normalizePosterUrl(widget.fallbackUrl) !=
                          normalizePosterUrl(widget.url)) {
                    _triedFallback = true;
                    setState(() => _start(force: false));
                  } else {
                    setState(() {
                      _bytes = null;
                      _failed = true;
                    });
                  }
                });
                return widget.placeholder;
              },
        );
        if (!_fadeIn) return image;
        return TweenAnimationBuilder<double>(
          tween: Tween<double>(begin: 0, end: 1),
          duration: const Duration(milliseconds: 180),
          builder: (BuildContext context, double opacity, Widget? child) =>
              Opacity(opacity: opacity, child: child),
          child: image,
        );
      },
    );
  }
}
