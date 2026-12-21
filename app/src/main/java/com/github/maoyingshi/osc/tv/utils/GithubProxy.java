package com.github.maoyingshi.osc.tv.utils;

import com.github.catvod.net.OkHttp;
import com.github.maoyingshi.osc.tv.setting.Setting;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.net.URI;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import okhttp3.Call;
import okhttp3.Request;
import okhttp3.Response;

public final class GithubProxy {

    public static final String DEFAULT = "https://gh-proxy.com/";
    public static final String DIRECT = "direct";
    public static final String MODE_FULL_URL = "full_url";
    public static final String MODE_STRIP_SCHEME = "strip_scheme";

    /**
     * 内置加速镜像（2026-12-20 逐个实测 release 文件 200 存活）。
     * 旧清单 ghfast.top / 99z.top / proxy.api.030101.xyz 实测已死，换成
     * gh.llkk.cc / gh-proxy.org / gh.dpik.top；proxy.v2gh.com 仍活保留。
     * 存量用户靠 Setting 的内置源版本合并拿到新镜像；手动删除记入
     * github_proxy_removed，合并与候选展开都尊重删除，不再强制并回。
     */
    private static final String[] BUILT_IN = {
            DEFAULT,
            "https://gh.llkk.cc/",
            "https://gh-proxy.org/",
            "https://proxy.v2gh.com/",
            "https://gh.dpik.top/"
    };

    /**
     * 自动测速：每个候选并行拉前 128KB，按吞吐排名。整体最多等 3 秒（原 8 秒：
     * 镜像挂住时每次下载先干等满 8 秒）；首个可用结果出现后再宽限 600ms 让
     * 接近同时完成的候选参与排名，随即开始下载，不等挂住的候选。连接超时
     * 单独压到 1.5 秒，死镜像快速淘汰。
     */
    private static final int PROBE_BYTES = 128 * 1024;
    private static final long PROBE_TIMEOUT_MS = 3 * 1000L;
    private static final long PROBE_CONNECT_MS = 1500L;
    private static final long PROBE_GRACE_MS = 600L;
    /** 测速并发上限：须覆盖全部候选，旧死镜像不能把新镜像/直连挤出线程池排队。 */
    private static final int PROBE_MAX_PARALLEL = 24;

    /**
     * 测速排名短时缓存：同一源地址 5 分钟内重复下载（配置重载、逐个下模块、
     * 插件逐个拉取）不再每次并行拉 128KB×候选数。键含配置列表与模式，改设置
     * 即失效；全部探测失败不缓存，下次重试重新测。镜像在缓存期内死掉也只是
     * 顺序不最优，下载仍逐个候选轮询到直连，不会因此失败。
     */
    private static final long RANK_CACHE_TTL_MS = 5 * 60 * 1000L;
    private static final int RANK_CACHE_MAX = 32;
    private static final Map<String, RankEntry> RANK_CACHE = new ConcurrentHashMap<>();

    private record RankEntry(List<String> ranked, long atMs) {
    }

    /**
     * 近期失败的镜像 host 冷却：90 秒内在候选排序里沉到直连之后。单 URL 表面
     * （图片、海报、字幕、外挂 ext 的首选拼址）没有轮询机会，靠这个避开刚
     * 失败过的镜像；冷却到期自动恢复，不永久拉黑。
     */
    private static final long FAILED_COOLDOWN_MS = 90 * 1000L;
    private static final Map<String, Long> FAILED_HOSTS = new ConcurrentHashMap<>();

    /** URL 查询/片段里出现即视为带凭据的参数名（精确或包含匹配见 hasSensitiveParams）。 */
    private static final Set<String> SENSITIVE_PARAMS = Set.of(
            "token", "key", "auth", "cookie", "secret", "password", "passwd", "pwd",
            "signature", "sign", "session", "credential", "credentials", "private",
            "access_token", "api_key", "apikey", "access_key", "secret_key",
            "private_key", "session_id", "auth_token", "jwt");

    private GithubProxy() {
    }

    public static String apply(String url) {
        return apply(url, Setting.getGithubProxy(), Setting.isGithubProxyEnabled(),
                Setting.getGithubProxyMode());
    }

    static String apply(String url, String configured) {
        return apply(url, configured, true);
    }

    static String apply(String url, String configured, boolean enabled) {
        return apply(url, configured, enabled, MODE_FULL_URL);
    }

    static String apply(String url, String configured, boolean enabled, String mode) {
        if (!enabled || !isGithubDownload(url) || isProxied(url)) return url;
        // 带 token/key/auth/cookie 等敏感参数的地址绝不拼给公共镜像（单镜像
        // 表面也一样），只直连：镜像是第三方，完整 URL 会进它的访问日志。
        if (hasSensitiveParams(url)) return url;
        String proxy = firstUsable(configured);
        return isEmpty(proxy) ? url : rewriteWith(proxy, url, mode);
    }

    /** 按模式拼镜像地址：full_url 拼完整源 URL，strip_scheme 去掉 https://。 */
    private static String rewriteWith(String source, String origin, String mode) {
        String prefix = normalize(source);
        if (MODE_STRIP_SCHEME.equals(normalizeMode(mode)) && origin.startsWith("https://")) {
            return prefix + origin.substring("https://".length());
        }
        return prefix + origin;
    }

    /**
     * 地址是否带敏感参数：userinfo、查询/片段里的 token/key/auth/cookie/
     * secret/password/signature/session 等参数名、或图片指令式的
     * {@code @Cookie=}/{@code @Headers=}/{@code @Authorization=}。
     * 这类地址只许直连，禁止经公共镜像测速或下载。
     */
    public static boolean hasSensitiveParams(String url) {
        if (isEmpty(url)) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        if (lower.contains("@cookie=") || lower.contains("@headers=")
                || lower.contains("@authorization=")) return true;
        try {
            URI uri = URI.create(url.trim());
            if (uri.getUserInfo() != null && !uri.getUserInfo().isEmpty()) return true;
        } catch (Exception ignored) {
            // 解析不了就只按参数名扫，不因格式问题放行带参数的地址。
        }
        int start = url.indexOf('?');
        int fragment = url.indexOf('#');
        if (start < 0) start = fragment;
        if (start < 0) return false;
        String tail = url.substring(start + 1).toLowerCase(Locale.ROOT);
        for (String pair : tail.split("[&#;]")) {
            String name = pair;
            int eq = name.indexOf('=');
            if (eq >= 0) name = name.substring(0, eq);
            name = name.trim();
            if (name.endsWith("[]")) name = name.substring(0, name.length() - 2);
            if (SENSITIVE_PARAMS.contains(name)) return true;
            if (name.contains("token") || name.contains("secret")
                    || name.contains("password") || name.contains("passwd")
                    || name.contains("cookie") || name.contains("credential")
                    || name.contains("signature") || name.contains("api_key")
                    || name.contains("apikey") || name.endsWith("_key")
                    || name.endsWith("-key") || name.startsWith("auth_")
                    || name.startsWith("auth-") || name.endsWith("_auth")
                    || name.endsWith("-auth")) return true;
        }
        return false;
    }

    /**
     * 全部候选下载地址：配置列表逐个拼出的代理 URL、最后是源 URL 直连（供
     * 下载失败时轮询切换）。代理关闭、非 GitHub 下载地址、或带敏感参数时
     * 只含源 URL（直连）。模式 strip_scheme 时按去 https:// 的形态拼。
     *
     * <p>不再强制并入全部内置镜像：那会把用户手动删掉的内置镜像每次下载都
     * 加回来，删除形同虚设。存量用户拿到新镜像靠 Setting 的一次性版本合并
     * （mergeBuiltInGithubProxy 把新内置镜像并入存储列表，之后删除由
     * github_proxy_removed 记录、合并时排除），getGithubProxy() 在读候选前
     * 已执行合并，所以旧列表用户仍能测到新镜像与直连；测速提交优先级
     * （probePriority）保证内置镜像与直连先占线程，不被旧死镜像挤出。
     * 入参已是代理地址（上游 UrlUtil.convert 先拼过一层）时先
     * {@link #unwrap(String)} 还原源地址再展开，否则只会剩单个候选。
     * 近期失败过的镜像沉到直连之后（冷却见 FAILED_HOSTS）。
     */
    public static List<String> candidates(String url) {
        String origin = unwrap(url);
        // 非 GitHub/带敏感参数直接单候选，不读设置（图片列表每张都走这里）。
        if (!isGithubDownload(origin) || hasSensitiveParams(origin)) {
            return List.of(origin);
        }
        return candidates(url, Setting.getGithubProxy(), Setting.isGithubProxyEnabled(),
                Setting.getGithubProxyMode());
    }

    static List<String> candidates(String url, String configured, boolean enabled) {
        return candidates(url, configured, enabled, MODE_FULL_URL);
    }

    static List<String> candidates(String url, String configured, boolean enabled, String mode) {
        String origin = unwrap(url);
        List<String> result = new ArrayList<>();
        if (!enabled || !isGithubDownload(origin) || hasSensitiveParams(origin)) {
            result.add(origin);
            return result;
        }
        List<String> demoted = new ArrayList<>();
        for (String source : sources(configured)) {
            String proxied = rewriteWith(source, origin, mode);
            if (result.contains(proxied) || demoted.contains(proxied)) continue;
            if (isRecentlyFailed(source)) demoted.add(proxied);
            else result.add(proxied);
        }
        if (!result.contains(origin)) result.add(origin);
        for (String proxied : demoted) {
            if (!result.contains(proxied)) result.add(proxied);
        }
        return result;
    }

    /** 记录某候选镜像刚失败（网络/HTTP/内容校验），冷却期内排序沉底。直连不记。 */
    public static void markCandidateFailed(String candidate) {
        String host = hostOf(candidate);
        if (isEmpty(host) || isGithubDownloadHost(host)) return;
        FAILED_HOSTS.put(host, System.currentTimeMillis());
        // 排名缓存里含该镜像的条目作废，下次重新测速（不牵连无关条目，
        // 免得一张海报失败就让所有下载重测）。
        RANK_CACHE.entrySet().removeIf(entry -> entry.getValue().ranked().stream()
                .anyMatch(candidate -> host.equals(hostOf(candidate))));
    }

    private static boolean isRecentlyFailed(String source) {
        String host = hostOf(source);
        Long at = isEmpty(host) ? null : FAILED_HOSTS.get(host);
        if (at == null) return false;
        if (System.currentTimeMillis() - at > FAILED_COOLDOWN_MS) {
            FAILED_HOSTS.remove(host, at);
            return false;
        }
        return true;
    }

    private static String hostOf(String url) {
        if (isEmpty(url)) return "";
        try {
            String host = URI.create(url.trim()).getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT);
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean isGithubDownloadHost(String host) {
        return "raw.githubusercontent.com".equals(host)
                || "gist.githubusercontent.com".equals(host)
                || "codeload.github.com".equals(host)
                || "github.com".equals(host);
    }

    /**
     * 还原已被镜像拼过的 GitHub 下载地址（full_url 与 strip_scheme 两种形态）；
     * 不是代理地址、或内嵌的不是 GitHub 下载地址时原样返回。
     */
    public static String unwrap(String url) {
        if (isEmpty(url) || isGithubDownload(url)) return url;
        int embedded = url.indexOf("https://", 8);
        if (embedded > 0) {
            String inner = url.substring(embedded);
            if (isGithubDownload(inner)) return inner;
        }
        java.util.regex.Matcher strip = java.util.regex.Pattern.compile(
                "https?://[^/]+/((?:raw|gist)\\.githubusercontent\\.com|codeload\\.github\\.com|github\\.com)/.+",
                java.util.regex.Pattern.CASE_INSENSITIVE).matcher(url);
        if (strip.matches()) {
            String inner = "https://" + url.substring(url.indexOf('/', url.indexOf("://") + 3) + 1);
            if (isGithubDownload(inner)) return inner;
        }
        return url;
    }

    /** 本次下载是否会走自动测速（供界面先显示“测速选镜像”阶段）。 */
    public static boolean willRank(String url) {
        return Setting.isGithubProxyAuto() && candidates(url).size() > 1;
    }

    /**
     * 候选地址按实测速度排名：自动模式下并行对每个候选（各镜像 + 直连）拉
     * 前 {@link #PROBE_BYTES} 字节，按吞吐从快到慢排；探测失败/未完成的排在
     * 成功者之后（保持原顺序），下载时仍会逐个试到、断点续传切换。
     * 手动模式或只有一个候选时原样返回 {@link #candidates(String)}。
     * 调用方保证在工作线程执行。
     *
     * <p>并发与等待：线程数按候选数给（上限 {@link #PROBE_MAX_PARALLEL}），
     * 且内置镜像与直连优先提交——存量列表再长、旧死镜像再多，也占不满池子
     * 把新镜像挤到队尾。等待上限 {@link #PROBE_TIMEOUT_MS}；首个可用结果
     * 出现后只再宽限 {@link #PROBE_GRACE_MS}，挂住的候选直接取消、不阻塞
     * 开始下载。
     */
    public static List<String> rankedCandidates(String url, BooleanSupplier cancelled) {
        String configured = Setting.getGithubProxy();
        String mode = Setting.getGithubProxyMode();
        List<String> candidates = candidates(url, configured,
                Setting.isGithubProxyEnabled(), mode);
        if (candidates.size() <= 1 || !Setting.isGithubProxyAuto()) return candidates;
        String originForCache = unwrap(url);
        String cacheKey = originForCache + "|" + configured + "|" + mode;
        RankEntry cached = RANK_CACHE.get(cacheKey);
        if (cached != null && System.currentTimeMillis() - cached.atMs() <= RANK_CACHE_TTL_MS
                && cached.ranked().size() == candidates.size()
                && cached.ranked().containsAll(candidates)) {
            return new ArrayList<>(cached.ranked());
        }
        int count = candidates.size();
        String origin = unwrap(url);
        double[] score = new double[count];
        java.util.Arrays.fill(score, -1d);
        List<Integer> submitOrder = new ArrayList<>();
        for (int i = 0; i < count; i++) submitOrder.add(i);
        submitOrder.sort((a, b) -> {
            int pa = probePriority(candidates.get(a), origin);
            int pb = probePriority(candidates.get(b), origin);
            return pa != pb ? Integer.compare(pa, pb) : Integer.compare(a, b);
        });
        ConcurrentLinkedQueue<Call> calls = new ConcurrentLinkedQueue<>();
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(count, PROBE_MAX_PARALLEL));
        ExecutorCompletionService<ProbeResult> completion = new ExecutorCompletionService<>(pool);
        for (int index : submitOrder) {
            completion.submit(() -> new ProbeResult(index,
                    probeThroughput(candidates.get(index), origin, calls)));
        }
        long deadline = System.currentTimeMillis() + PROBE_TIMEOUT_MS;
        long graceDeadline = Long.MAX_VALUE;
        int remaining = count;
        while (remaining > 0) {
            if (cancelled != null && cancelled.getAsBoolean()) break;
            long waitUntil = Math.min(deadline, graceDeadline);
            long timeout = waitUntil - System.currentTimeMillis();
            if (timeout <= 0) break;
            try {
                Future<ProbeResult> done = completion.poll(Math.min(timeout, 100L), TimeUnit.MILLISECONDS);
                if (done == null) continue;
                remaining--;
                ProbeResult result = done.get();
                score[result.index] = result.score;
                if (result.score > 0 && graceDeadline == Long.MAX_VALUE) {
                    graceDeadline = Math.min(deadline, System.currentTimeMillis() + PROBE_GRACE_MS);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ignored) {
                remaining--;
            }
        }
        for (Call call : calls) call.cancel();
        pool.shutdownNow();
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < count; i++) order.add(i);
        order.sort((a, b) -> {
            boolean okA = score[a] > 0, okB = score[b] > 0;
            if (okA != okB) return okA ? -1 : 1;
            if (okA && score[a] != score[b]) return Double.compare(score[b], score[a]);
            return Integer.compare(a, b);
        });
        List<String> ranked = new ArrayList<>();
        boolean anySuccess = false;
        for (int index : order) {
            ranked.add(candidates.get(index));
            if (score[index] > 0) anySuccess = true;
        }
        boolean wasCancelled = cancelled != null && cancelled.getAsBoolean();
        if (anySuccess && !wasCancelled) {
            if (RANK_CACHE.size() >= RANK_CACHE_MAX) {
                long now = System.currentTimeMillis();
                RANK_CACHE.entrySet().removeIf(
                        e -> now - e.getValue().atMs() > RANK_CACHE_TTL_MS);
                if (RANK_CACHE.size() >= RANK_CACHE_MAX) RANK_CACHE.clear();
            }
            RANK_CACHE.put(cacheKey, new RankEntry(new ArrayList<>(ranked),
                    System.currentTimeMillis()));
        }
        return ranked;
    }

    /** 测速提交优先级：内置镜像与直连先占线程，配置里的旧/自定义源靠后。 */
    private static int probePriority(String candidate, String origin) {
        if (candidate.equals(origin)) return 0;
        String lower = candidate.toLowerCase(Locale.ROOT);
        for (String builtIn : BUILT_IN) {
            if (lower.startsWith(builtIn.toLowerCase(Locale.ROOT))) return 0;
        }
        return 1;
    }

    private record ProbeResult(int index, double score) {
    }

    /**
     * 按镜像选择链拉取文本（配置 JSON、脚本、md5 等小文件）：自动模式先测速
     * 排名，逐个候选尝试，首个成功、非空且内容可信的响应即返回；全部失败
     * 返回空串（与 OkHttp.string 的失败语义一致）。非 GitHub 地址只有一个
     * 候选，行为与直连拉取相同；带敏感参数的地址只直连（见 candidates）。
     * 调用方保证在工作线程执行。
     *
     * <p>内容校验：镜像返回 200 错误页（HTML）不能当成功内容——否则调用方
     * 把错误页写进缓存（WebHomeExtension）或当 md5/配置解析，毒化后续使用，
     * 且轮询不到下一个候选。按源地址扩展名嗅探（见 isPlausibleContent），
     * 不可信即换下一个候选并记该镜像失败。
     */
    public static String fetchText(String url) {
        return fetchText(url, 15 * 1000L);
    }

    public static String fetchText(String url, long timeoutMs) {
        String origin = unwrap(url);
        for (String candidate : rankedCandidates(url, null)) {
            try (Response response = OkHttp.client(timeoutMs).newCall(
                    new Request.Builder().url(candidate).build()).execute()) {
                if (!response.isSuccessful() || response.body() == null) {
                    markCandidateFailed(candidate);
                    continue;
                }
                String text = response.body().string();
                if (text.isEmpty()) {
                    markCandidateFailed(candidate);
                    continue;
                }
                byte[] head = text.substring(0, Math.min(text.length(), 512))
                        .getBytes(java.nio.charset.StandardCharsets.UTF_8);
                String contentType = response.header("Content-Type", "");
                if (!isPlausibleContent(origin, head, head.length, contentType)) {
                    markCandidateFailed(candidate);
                    continue;
                }
                return text;
            } catch (Exception ignored) {
                markCandidateFailed(candidate);
                // 换下一个候选（镜像轮询、最后直连）。
            }
        }
        return "";
    }

    /**
     * 内容嗅探：按源地址扩展名判断响应头字节是否像该文件，而不是镜像的
     * 200 错误页。zip/jar/apk 须 PK 头，gz 须 gzip 魔数，so 须 ELF，图片须
     * 对应魔数；文本类（json/js/xml/m3u/srt 等）与未知类型拒绝 HTML 错误页
     * （源本身是 .html 时放行）。Content-Type 为 text/html 且正文以 {@code <}
     * 开头又不是 XML 时同样拒绝。空内容一律不可信。
     */
    public static boolean isPlausibleContent(String originUrl, byte[] head, int length,
                                             String contentType) {
        if (head == null || length <= 0) return false;
        String ext = extensionOf(originUrl);
        switch (ext) {
            case "zip", "jar", "apk" -> {
                return startsWith(head, length, 'P', 'K');
            }
            case "gz", "gzip" -> {
                return length >= 2 && (head[0] & 0xff) == 0x1f && (head[1] & 0xff) == 0x8b;
            }
            case "so" -> {
                return length >= 4 && head[0] == 0x7f && head[1] == 'E'
                        && head[2] == 'L' && head[3] == 'F';
            }
            case "png" -> {
                return length >= 4 && (head[0] & 0xff) == 0x89 && head[1] == 'P'
                        && head[2] == 'N' && head[3] == 'G';
            }
            case "jpg", "jpeg" -> {
                return length >= 3 && (head[0] & 0xff) == 0xff
                        && (head[1] & 0xff) == 0xd8 && (head[2] & 0xff) == 0xff;
            }
            case "gif" -> {
                return startsWith(head, length, 'G', 'I', 'F', '8');
            }
            case "webp" -> {
                return length >= 12 && startsWith(head, length, 'R', 'I', 'F', 'F')
                        && head[8] == 'W' && head[9] == 'E' && head[10] == 'B'
                        && head[11] == 'P';
            }
            case "bmp" -> {
                return startsWith(head, length, 'B', 'M');
            }
            case "html", "htm" -> {
                return true;
            }
            default -> {
                if (looksLikeHtmlError(head, length)) return false;
                String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
                if (type.contains("text/html")) {
                    String text = headText(head, length);
                    if (text.startsWith("<") && !text.startsWith("<?xml")) return false;
                }
                return true;
            }
        }
    }

    /** 正文是否像 HTML 错误页（跳过 BOM/空白后以 doctype/html/head/body/title 开头）。 */
    public static boolean looksLikeHtmlError(String text) {
        if (isEmpty(text)) return false;
        byte[] bytes = text.substring(0, Math.min(text.length(), 512))
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return looksLikeHtmlError(bytes, bytes.length);
    }

    private static boolean looksLikeHtmlError(byte[] head, int length) {
        String text = headText(head, length);
        return text.startsWith("<!doctype html") || text.startsWith("<html")
                || text.startsWith("<head") || text.startsWith("<body")
                || text.startsWith("<title");
    }

    private static String headText(byte[] head, int length) {
        int offset = 0;
        if (length >= 3 && (head[0] & 0xff) == 0xef && (head[1] & 0xff) == 0xbb
                && (head[2] & 0xff) == 0xbf) offset = 3;
        String text = new String(head, offset, Math.max(0, length - offset),
                java.nio.charset.StandardCharsets.UTF_8);
        return text.stripLeading().toLowerCase(Locale.ROOT);
    }

    private static boolean startsWith(byte[] head, int length, char... prefix) {
        if (length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if (head[i] != (byte) prefix[i]) return false;
        }
        return true;
    }

    private static String extensionOf(String url) {
        if (isEmpty(url)) return "";
        String path = url;
        int cut = path.length();
        int query = path.indexOf('?');
        if (query >= 0) cut = Math.min(cut, query);
        int fragment = path.indexOf('#');
        if (fragment >= 0) cut = Math.min(cut, fragment);
        path = path.substring(0, cut);
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        if (dot <= slash || dot == path.length() - 1) return "";
        return path.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * 探测单个候选吞吐（字节/毫秒）；失败返回 -1。只读不落盘。
     * 200 错误页嗅探不过直接判失败并记冷却——否则错误页小而快，会被排到
     * 第一，下载先撞它。超时/取消不记冷却（慢不等于死）。
     */
    private static double probeThroughput(String url, String origin,
                                          ConcurrentLinkedQueue<Call> calls) {
        long start = System.nanoTime();
        Request request = new Request.Builder()
                .url(url)
                .header("Range", "bytes=0-" + (PROBE_BYTES - 1))
                .build();
        Call call = OkHttp.client().newBuilder()
                .connectTimeout(PROBE_CONNECT_MS, TimeUnit.MILLISECONDS)
                .readTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .callTimeout(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                .build()
                .newCall(request);
        calls.add(call);
        try (Response response = call.execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                markCandidateFailed(url);
                return -1d;
            }
            long read = 0;
            byte[] buffer = new byte[16 * 1024];
            byte[] head = new byte[512];
            int headLength = 0;
            try (InputStream in = response.body().byteStream()) {
                int length;
                while (read < PROBE_BYTES && (length = in.read(buffer)) != -1) {
                    if (headLength < head.length) {
                        int copy = Math.min(length, head.length - headLength);
                        System.arraycopy(buffer, 0, head, headLength, copy);
                        headLength += copy;
                    }
                    read += length;
                }
            }
            if (read <= 0) return -1d;
            if (!isPlausibleContent(origin, head, headLength,
                    response.header("Content-Type", ""))) {
                markCandidateFailed(url);
                return -1d;
            }
            double elapsedMs = Math.max(1d, (System.nanoTime() - start) / 1_000_000d);
            return read / elapsedMs;
        } catch (Exception e) {
            return -1d;
        }
    }

    public static Config config() {
        return config(Setting.getGithubProxy(), Setting.getGithubProxyMode(), Setting.isGithubProxyEnabled());
    }

    public static Config config(String configured, String mode, boolean enabled) {
        String proxy = firstUsable(configured);
        if (!enabled || isEmpty(proxy)) return new Config(DIRECT, "", MODE_FULL_URL);
        return new Config("proxy", normalize(proxy), normalizeMode(mode));
    }

    public static String normalizeMode(String mode) {
        return MODE_STRIP_SCHEME.equals(mode) ? MODE_STRIP_SCHEME : MODE_FULL_URL;
    }

    public static String defaultSources() {
        return String.join("\n", BUILT_IN);
    }

    public static List<String> getSources() {
        return sources(Setting.getGithubProxy());
    }

    public static String getActive() {
        List<String> list = sources(Setting.getGithubProxy());
        return list.isEmpty() ? "" : list.get(0);
    }

    public static boolean isBuiltIn(String source) {
        if (isEmpty(source)) return false;
        String normalized = normalize(source).toLowerCase(Locale.ROOT);
        for (String item : BUILT_IN) {
            if (item.toLowerCase(Locale.ROOT).equals(normalized)) return true;
        }
        return false;
    }

    public static String setActive(String source) {
        if (isEmpty(source)) return Setting.getGithubProxy();
        String normalized = normalize(source);
        List<String> list = new ArrayList<>();
        list.add(normalized);
        for (String item : sources(Setting.getGithubProxy())) {
            if (!item.equals(normalized)) list.add(item);
        }
        return String.join("\n", list);
    }

    public static String addSource(String source) {
        if (isEmpty(source)) return Setting.getGithubProxy();
        String normalized = normalize(source.trim());
        if (!normalized.startsWith("http://") && !normalized.startsWith("https://")) {
            return Setting.getGithubProxy();
        }
        List<String> list = sources(Setting.getGithubProxy());
        if (list.contains(normalized)) return Setting.getGithubProxy();
        list.add(normalized);
        return String.join("\n", list);
    }

    public static String addSources(String configured, String value) {
        if (isEmpty(value)) return configured;
        List<String> list = sources(configured);
        for (String source : sources(value)) {
            if (!list.contains(source)) list.add(source);
        }
        return String.join("\n", list);
    }

    public static String removeSource(String source) {
        if (isEmpty(source)) return Setting.getGithubProxy();
        String normalized = normalize(source);
        List<String> list = sources(Setting.getGithubProxy());
        list.remove(normalized);
        // 删光就是删光（只直连）：回填默认清单等于删除不生效。恢复默认走
        // 对话框的重置按钮（defaultSources）。
        return String.join("\n", list);
    }

    public static String normalizeConfig(String value) {
        return String.join("\n", sources(value));
    }

    /** 解析配置列表（去重、补尾斜杠）；空值返回空列表，不回填默认。 */
    public static List<String> parseSources(String value) {
        return sources(value);
    }

    /** 从配置列表里剔除已删集合（合并内置镜像/读存储列表时尊重用户删除）。 */
    public static String withoutRemoved(String configured, String removed) {
        List<String> removedList = sources(removed);
        if (removedList.isEmpty()) return String.join("\n", sources(configured));
        List<String> kept = new ArrayList<>();
        for (String source : sources(configured)) {
            boolean drop = false;
            for (String item : removedList) {
                if (item.equalsIgnoreCase(source)) drop = true;
            }
            if (!drop) kept.add(source);
        }
        return String.join("\n", kept);
    }

    public static String probeUrl(String source) {
        String target = "https://github.com/xinyonghuu/moyingshi/releases/download/update-channel/update.json";
        String proxy = isEmpty(source) ? firstUsable(Setting.getGithubProxy()) : source;
        if (isEmpty(proxy)) return target;
        return rewriteWith(proxy, target, Setting.getGithubProxyMode());
    }

    static String probeUrl(String source, String mode) {
        String target = "https://github.com/xinyonghuu/moyingshi/releases/download/update-channel/update.json";
        return isEmpty(source) ? target : rewriteWith(source, target, mode);
    }

    public static final class Config {

        public final String id;
        public final String baseUrl;
        public final String mode;

        private Config(String id, String baseUrl, String mode) {
            this.id = id;
            this.baseUrl = baseUrl;
            this.mode = mode;
        }

        public String rewrite(String url) {
            String target = requireHttpsUrl(url);
            if (DIRECT.equals(id) || baseUrl.isEmpty() || hasSensitiveParams(target)) {
                return target;
            }
            String prefix = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
            if (MODE_STRIP_SCHEME.equals(mode)) return prefix + target.substring("https://".length());
            return prefix + target;
        }
    }

    /** 首选可用源：跳过冷却中的镜像；全在冷却或列表为空返回空串（直连）。 */
    private static String firstUsable(String configured) {
        for (String source : sources(configured)) {
            if (!isRecentlyFailed(source)) return source;
        }
        return "";
    }

    private static List<String> sources(String value) {
        List<String> list = new ArrayList<>();
        if (isEmpty(value)) return list;
        for (String item : value.split("[\\r\\n,;\\s]+")) {
            if (!item.startsWith("http://") && !item.startsWith("https://")) continue;
            String source = normalize(item);
            if (!list.contains(source)) list.add(source);
        }
        return list;
    }

    private static String normalize(String proxy) {
        return proxy.endsWith("/") ? proxy : proxy + "/";
    }

    private static boolean isGithubDownload(String url) {
        if (isEmpty(url)) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        return lower.startsWith("https://raw.githubusercontent.com/")
                || lower.startsWith("https://gist.githubusercontent.com/")
                || lower.startsWith("https://codeload.github.com/")
                || lower.matches("https://github\\.com/[^/]+/[^/]+/releases/(latest/)?download/.+")
                || lower.matches("https://github\\.com/[^/]+/[^/]+/archive/.+");
    }

    private static boolean isProxied(String url) {
        if (isEmpty(url)) return false;
        String lower = url.toLowerCase(Locale.ROOT);
        for (String source : BUILT_IN) if (lower.startsWith(source.toLowerCase(Locale.ROOT))) return true;
        if (lower.matches("https?://[^/]+/https?://.*")) return true;
        // strip_scheme 形态（镜像/raw.githubusercontent.com/...）同样已代理。
        return !unwrap(url).equals(url);
    }

    private static String requireHttpsUrl(String value) {
        try {
            String text = value == null ? "" : value.trim();
            URI uri = URI.create(text);
            if (!"https".equalsIgnoreCase(uri.getScheme())) throw new IllegalArgumentException("HTTPS required");
            if (uri.getHost() == null || uri.getHost().isEmpty()) throw new IllegalArgumentException("Host required");
            if (uri.getUserInfo() != null) throw new IllegalArgumentException("Credentials are not allowed");
            return text;
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid HTTPS URL", e);
        }
    }

    private static boolean isEmpty(String text) {
        return text == null || text.length() == 0;
    }
}
