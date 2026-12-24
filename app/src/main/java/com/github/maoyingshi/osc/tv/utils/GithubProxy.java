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
     * 测速排名短时缓存：5 分钟内重复下载（配置重载、逐个下模块、插件逐个
     * 拉取）不再每次并行拉 128KB×候选数。键只到源站 host 级（配置列表 +
     * 模式 + 源 host），不含完整 URL：同一源站的每个包/文件共用一份镜像
     * host 排名，逐包下载不再逐包重测。缓存存的是镜像 host 顺序（直连用
     * DIRECT 标记），套用到当前候选时按 host 对号。改设置即失效；全部
     * 探测失败不缓存，下次重试重新测。镜像在缓存期内死掉也只是顺序不
     * 最优，下载仍逐个候选轮询到直连，不会因此失败。
     */
    private static final long RANK_CACHE_TTL_MS = 5 * 60 * 1000L;
    private static final int RANK_CACHE_MAX = 32;
    private static final Map<String, RankEntry> RANK_CACHE = new ConcurrentHashMap<>();

    private record RankEntry(List<String> rankedHosts, long atMs) {
    }

    /**
     * 近期失败的镜像 host 冷却：90 秒内在候选排序里沉到直连之后。单 URL 表面
     * （图片、海报、字幕、外挂 ext 的首选拼址）没有轮询机会，靠这个避开刚
     * 失败过的镜像；冷却到期自动恢复，不永久拉黑。冷却按失败类型区分：
     * 源站问题（404/410 死链接、401/403 鉴权）不记冷却——一个死链接逐个
     * 候选试过去不能把全部镜像一起冷却 90 秒；只有镜像自身问题（5xx、
     * 429、网络错误、200 错误页内容校验失败）才记。
     */
    private static final long FAILED_COOLDOWN_MS = 90 * 1000L;
    private static final Map<String, Long> FAILED_HOSTS = new ConcurrentHashMap<>();

    /** URL 查询/片段里出现即视为带凭据的参数名（精确或包含匹配见 hasSensitiveParams）。 */
    private static final Set<String> SENSITIVE_PARAMS = Set.of(
            "token", "key", "auth", "cookie", "secret", "password", "passwd", "pwd",
            "signature", "sign", "sig", "session", "credential", "credentials", "private",
            "access_token", "api_key", "apikey", "access_key", "secret_key",
            "private_key", "session_id", "auth_token", "jwt",
            // 签名直链与 OAuth 漏网：S3/GCS/CloudFront 签名参数、client_secret、
            // refresh/id token、pass。带这些的地址拼给镜像等于把凭据交给第三方。
            "pass", "client_secret", "refresh_token", "id_token",
            "x-amz-signature", "x-amz-credential", "x-amz-security-token",
            "x-goog-signature", "x-goog-credential", "awsaccesskeyid",
            "googleaccessid", "key-pair-id", "policy");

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

    /**
     * 按模式拼镜像地址：full_url 拼完整源 URL，strip_scheme 去掉 https://。
     * strip_scheme 是全局模式，但内置镜像都是 full_url 形态的服务，套上
     * strip 会拼出它们不认的地址（镜像/raw.githubusercontent.com/...）；
     * 故 strip 只对用户自定义源生效，内置镜像恒按 full_url 拼。
     */
    private static String rewriteWith(String source, String origin, String mode) {
        String prefix = normalize(source);
        if (MODE_STRIP_SCHEME.equals(normalizeMode(mode)) && !isBuiltIn(source)
                && origin.startsWith("https://")) {
            return prefix + origin.substring("https://".length());
        }
        return prefix + origin;
    }

    /**
     * 请求头是否带凭据：Cookie/Authorization/Proxy-Authorization，或名字
     * 含 token/secret/api-key/auth 的自定义头。这类请求只许直连源站，
     * 绝不发给公共镜像（镜像是第三方，头会进它的访问日志）。
     */
    public static boolean hasSensitiveHeaders(Map<String, String> headers) {
        if (headers == null || headers.isEmpty()) return false;
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null
                    || entry.getValue().isEmpty()) continue;
            String name = entry.getKey().trim().toLowerCase(Locale.ROOT);
            if (name.equals("cookie") || name.equals("authorization")
                    || name.equals("proxy-authorization")
                    || name.contains("token") || name.contains("secret")
                    || name.contains("api-key") || name.contains("apikey")
                    || name.contains("auth")) return true;
        }
        return false;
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
        // gist 地址一律按敏感处理：secret gist 与公开 gist 从 URL 形态上
        // 分不出来，id 本身就是凭据，拼给公共镜像会进它的访问日志。
        // 代价是公开 gist 也只直连（有缓存/直连回退，不丢内容）。
        String host = hostOf(url);
        if ("gist.githubusercontent.com".equals(host) || "gist.github.com".equals(host)) {
            return true;
        }
        // 路径段形态的凭据（/token/<值>/、/private/<值> 等）与已知令牌
        // 本体出现在路径/参数值里（参数名无辜也算）同样只许直连。
        if (lower.matches(".*/(token|secret|password|passwd|auth|session|credential|private|key)/[^/?#]+.*")) {
            return true;
        }
        if (lower.contains("ghp_") || lower.contains("github_pat_")
                || lower.contains("glpat-")) return true;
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
                    || name.endsWith("-auth")
                    // 签名直链的厂商前缀参数（x-amz-*、x-goog-*）整族敏感。
                    || name.startsWith("x-amz-") || name.startsWith("x-goog-")
                    || name.equals("sig") || name.endsWith("_sig")
                    || name.endsWith("-sig")) return true;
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

    /**
     * 记录某候选镜像刚失败（网络/内容校验等镜像自身问题），冷却期内排序
     * 沉底。直连不记。已知 HTTP 状态码时改用带码重载，源站问题不冷却。
     */
    public static void markCandidateFailed(String candidate) {
        markCandidateFailed(candidate, 0);
    }

    /**
     * 带 HTTP 状态码记录失败：404/410（死链接）、401/403（鉴权/源站拒绝）
     * 是源站问题，换哪个镜像都一样，不冷却镜像——否则一个死链接逐个候选
     * 试过去会把全部镜像一起冷却。5xx/429/其余状态码与未知失败（0）按
     * 镜像自身问题记冷却。
     */
    public static void markCandidateFailed(String candidate, int httpCode) {
        if (httpCode == 404 || httpCode == 410 || httpCode == 401 || httpCode == 403) return;
        String host = hostOf(candidate);
        if (isEmpty(host) || isGithubDownloadHost(host)) return;
        FAILED_HOSTS.put(host, System.currentTimeMillis());
        // 排名缓存里含该镜像的条目作废，下次重新测速（不牵连无关条目，
        // 免得一张海报失败就让所有下载重测）。
        RANK_CACHE.entrySet().removeIf(entry -> entry.getValue().rankedHosts().contains(host));
    }

    /** 从异常消息里抠 HTTP 状态码（"HTTP 404"、"status code: 404" 等），抠不到返回 0。 */
    public static int httpCodeFromMessage(String message) {
        if (isEmpty(message)) return 0;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?i)(?:http|status(?: code)?)\\D{0,4}([1-5]\\d\\d)\\b")
                .matcher(message);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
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
                || "gist.github.com".equals(host)
                || "codeload.github.com".equals(host)
                || "api.github.com".equals(host)
                || "media.githubusercontent.com".equals(host)
                || "objects.githubusercontent.com".equals(host)
                || "raw.github.com".equals(host)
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
                "https?://[^/]+/((?:raw|gist|media|objects)\\.githubusercontent\\.com"
                        + "|(?:codeload|api|gist|raw)\\.github\\.com|github\\.com)/.+",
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
        // 非 GitHub/带敏感参数只有一个直连候选，不读设置（与 candidates(String)
        // 同口径）：普通下载不该被镜像设置读取拖住，纯 JVM 单测里也没有
        // SharedPreferences 可读（Setting 合并内置镜像时会写 Prefers）。
        String direct = unwrap(url);
        if (!isGithubDownload(direct) || hasSensitiveParams(direct)) return List.of(direct);
        String configured = Setting.getGithubProxy();
        String mode = Setting.getGithubProxyMode();
        List<String> candidates = candidates(url, configured,
                Setting.isGithubProxyEnabled(), mode);
        if (candidates.size() <= 1 || !Setting.isGithubProxyAuto()) return candidates;
        String origin = unwrap(url);
        // 缓存键只到源站 host 级：同源站不同包/文件共用镜像 host 排名，
        // 不再每包重测。直连速度随源站走，故源 host 入键、路径不入键。
        String cacheKey = hostOf(origin) + "|" + configured + "|" + mode;
        RankEntry cached = RANK_CACHE.get(cacheKey);
        if (cached != null && System.currentTimeMillis() - cached.atMs() <= RANK_CACHE_TTL_MS) {
            List<String> applied = applyRank(candidates, origin, cached.rankedHosts());
            if (applied != null) return applied;
        }
        int count = candidates.size();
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
            List<String> rankedHosts = new ArrayList<>();
            for (String candidate : ranked) rankedHosts.add(rankKey(candidate, origin));
            RANK_CACHE.put(cacheKey, new RankEntry(rankedHosts, System.currentTimeMillis()));
        }
        return ranked;
    }

    /** 候选在排名缓存里的键：直连用 DIRECT 标记，镜像用 host。 */
    private static String rankKey(String candidate, String origin) {
        return candidate.equals(origin) ? DIRECT : hostOf(candidate);
    }

    /**
     * 把缓存的镜像 host 排名套到当前候选：按排名顺序取候选，排名里没有的
     * 候选（新加的源）保持原相对顺序排在后面。排名一个都对不上（配置已
     * 大改）返回 null，调用方重新测速。
     */
    private static List<String> applyRank(List<String> candidates, String origin,
                                          List<String> rankedHosts) {
        List<String> result = new ArrayList<>();
        for (String host : rankedHosts) {
            for (String candidate : candidates) {
                if (!result.contains(candidate) && host.equals(rankKey(candidate, origin))) {
                    result.add(candidate);
                }
            }
        }
        if (result.isEmpty()) return null;
        for (String candidate : candidates) {
            if (!result.contains(candidate)) result.add(candidate);
        }
        return result;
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

    /**
     * 带全文内容校验的拉取：候选响应除了头部嗅探（isPlausibleContent），
     * 还须过 {@code validator}（如 Python 脚本结构校验）才算成功；校验
     * 失败记该镜像失败并换下一个候选（含直连），坏内容不返回给调用方，
     * 更不会被写进缓存覆盖好副本。validator 为 null 时与无校验版一致。
     */
    public static String fetchText(String url, long timeoutMs,
                                   java.util.function.Predicate<String> validator) {
        return fetchTextInternal(url, timeoutMs, validator);
    }

    /**
     * Python 脚本全文结构校验：拒绝 HTML 错误页、JSON 错误体
     * （{"message":"404: Not Found"} 一类）、纯文本错误与空内容；
     * {@code requireSpiderClass} 时还须有 {@code class Spider} 或
     * {@code Spider =} 定义（主脚本契约，app.py 靠 module.Spider() 实例化）。
     * 截断到语法不完整的脚本在这里未必拦得住，由 chaquo 侧 compile +
     * 执行失败恢复好缓存兜底；结构完好的旧版脚本与新版无从区分，不在此
     * 假装能判。
     */
    public static boolean isPlausiblePythonScript(String text, boolean requireSpiderClass) {
        if (text == null) return false;
        String trimmed = text.strip();
        if (trimmed.isEmpty()) return false;
        if (looksLikeHtmlError(trimmed)) return false;
        // JSON 错误体：整体是 JSON 对象/数组且带 message/error/code 键，
        // 或整体以 { / [ 开头又没有任何 Python 定义迹象。
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            String head = trimmed.substring(0, Math.min(trimmed.length(), 512))
                    .toLowerCase(Locale.ROOT);
            if (head.contains("\"message\"") || head.contains("\"error\"")
                    || head.contains("\"code\"") || head.contains("\"status\"")) {
                return false;
            }
            if (!trimmed.contains("class ") && !trimmed.contains("def ")
                    && !trimmed.contains("import ")) return false;
        }
        if (requireSpiderClass) {
            return java.util.regex.Pattern
                    .compile("(?m)^class\\s+Spider\\b|^Spider\\s*=|^from\\s+\\S+\\s+import\\s+[^\\n]*\\bSpider\\b")
                    .matcher(text).find();
        }
        return true;
    }

    /**
     * @param timeoutMs 总超时预算（含测速排名）：逐个候选串行尝试时按剩余
     *                  预算均分给剩余候选作单候选上限（callTimeout 硬顶，
     *                  慢滴水也截得住），最坏总耗时不超过预算量级，不再是
     *                  候选数 × 单候选超时挂几十秒。单候选时即原超时语义。
     */
    public static String fetchText(String url, long timeoutMs) {
        return fetchTextInternal(url, timeoutMs, null);
    }

    private static String fetchTextInternal(String url, long timeoutMs,
                                            java.util.function.Predicate<String> validator) {
        long budget = timeoutMs > 0 ? timeoutMs : 15 * 1000L;
        long deadline = System.currentTimeMillis() + budget;
        String origin = unwrap(url);
        List<String> candidates = rankedCandidates(url, null);
        for (int i = 0; i < candidates.size(); i++) {
            String candidate = candidates.get(i);
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) break;
            // 单候选超时：剩余预算均分给剩余候选，单个候选至多借到双份
            // 均分（慢但能用的镜像有机会），同时给后面每个候选留至少
            // 500ms，保证直连总有机会试到；总耗时不超预算。
            int left = candidates.size() - i;
            long share = remaining / left;
            long perCandidate = left == 1 ? remaining
                    : Math.min(remaining, Math.max(share,
                            Math.min(share * 2, remaining - 500L * (left - 1))));
            try (Response response = OkHttp.client(perCandidate).newBuilder()
                    .callTimeout(perCandidate, TimeUnit.MILLISECONDS)
                    .build()
                    .newCall(new Request.Builder().url(candidate).build()).execute()) {
                if (!response.isSuccessful() || response.body() == null) {
                    markCandidateFailed(candidate, response.code());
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
                if (validator != null && !validator.test(text)) {
                    // 全文校验失败（JSON 错误体/截断/无 Spider 类等）：
                    // 换下一个候选直至直连，坏内容不返回、不毒化缓存。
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
     * 内容嗅探：按源地址扩展名 + 魔数 + Content-Type 判断响应头字节是否像
     * 该文件，而不是镜像的 200 错误页。空内容一律不可信。
     *
     * <p>合法形态不能误杀：spider 的 jar 实为 dex 字节码（dex 魔数放行，
     * 不只认 PK）；xml.gz 经 OkHttp 透明解压后正文是 XML 文本而非 gzip
     * 魔数（解压后的 XML/文本放行）；EPG 的 XML 根（{@code <?xml}、
     * {@code <tv} 等）即使镜像误标 Content-Type: text/html 也放行；
     * 未知扩展名但 Content-Type 是二进制类型且带已知魔数时放行。
     *
     * <p>错误页不能漏放：无 doctype 的 HTML 错误页（div/h1/center/pre/
     * script/meta 等开头、注释或 xml 声明后跟 html）、S3 式 {@code <Error>}
     * XML、纯文本 "404: Not Found" 短响应都拒绝，免得毒化缓存落盘。
     * 源本身是 .html 时放行。
     */
    public static boolean isPlausibleContent(String originUrl, byte[] head, int length,
                                             String contentType) {
        if (head == null || length <= 0) return false;
        String ext = extensionOf(originUrl);
        String type = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        switch (ext) {
            case "zip", "jar", "apk" -> {
                // jar 可能是 PK 容器，也可能是裸 dex（spider jar 即 dex）。
                return startsWith(head, length, 'P', 'K') || isDex(head, length);
            }
            case "dex" -> {
                return isDex(head, length) || startsWith(head, length, 'P', 'K');
            }
            case "gz", "gzip" -> {
                if (isGzip(head, length)) return true;
                // 透明解压：Content-Encoding: gzip 时 OkHttp 已解压，正文是
                // XML/文本（EPG xml.gz 常见）。解压文本须像文本且非错误页；
                // 乱码二进制（含控制字符）不放行。
                return isPlainText(head, length) && !looksLikeHtmlError(head, length);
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
            case "py", "js", "mjs" -> {
                // 脚本：HTML 错误页、JSON 错误体（镜像/API 的
                // {"message":"404..."}）、误标 application/json 的
                // JSON 正文都不是脚本；其余文本放行，全文结构校验
                // 见 isPlausiblePythonScript / fetchText 的 validator。
                if (looksLikeHtmlError(head, length)) return false;
                if (!isPlainText(head, length)) return false;
                String text = headText(head, length);
                if (text.startsWith("{") || text.startsWith("[")) {
                    if (type.contains("application/json")) return false;
                    if (text.contains("\"message\"") || text.contains("\"error\"")
                            || text.contains("\"code\"")) return false;
                }
                return true;
            }
            case "xml" -> {
                // EPG/RSS/TTML 等 XML：根元素像 XML 就放行（镜像误标
                // text/html 也不误杀），HTML 错误页与 <Error> 拒绝。
                if (looksLikeHtmlError(head, length)) return false;
                String text = headText(head, length);
                return text.startsWith("<") && isPlainText(head, length);
            }
            default -> {
                if (looksLikeHtmlError(head, length)) return false;
                // 未知扩展名：已知二进制魔数直接放行（合法二进制不按
                // 文本规则误杀）；其余只拦错误页与误标的 HTML 正文。
                if (hasBinaryMagic(head, length)) return true;
                if (type.contains("text/html")) {
                    String text = headText(head, length);
                    if (text.startsWith("<") && !text.startsWith("<?xml")
                            && !isXmlRoot(text)) return false;
                }
                return true;
            }
        }
    }

    private static boolean isDex(byte[] head, int length) {
        return startsWith(head, length, 'd', 'e', 'x', '\n');
    }

    private static boolean isGzip(byte[] head, int length) {
        return length >= 2 && (head[0] & 0xff) == 0x1f && (head[1] & 0xff) == 0x8b;
    }

    /** 已知二进制魔数：zip/dex/gzip/ELF/图片/7z/rar/xz/zstd。 */
    private static boolean hasBinaryMagic(byte[] head, int length) {
        if (startsWith(head, length, 'P', 'K') || isDex(head, length)
                || isGzip(head, length)) return true;
        if (length >= 4 && head[0] == 0x7f && head[1] == 'E'
                && head[2] == 'L' && head[3] == 'F') return true;
        if (length >= 4 && (head[0] & 0xff) == 0x89 && head[1] == 'P') return true;
        if (length >= 3 && (head[0] & 0xff) == 0xff && (head[1] & 0xff) == 0xd8) return true;
        if (startsWith(head, length, 'G', 'I', 'F', '8')) return true;
        if (length >= 6 && (head[0] & 0xff) == 0x37 && (head[1] & 0xff) == 0x7a
                && (head[2] & 0xff) == 0xbc && (head[3] & 0xff) == 0xaf) return true;
        if (startsWith(head, length, 'R', 'a', 'r', '!')) return true;
        if (length >= 6 && (head[0] & 0xff) == 0xfd && head[1] == '7'
                && head[2] == 'z' && head[3] == 'X' && head[4] == 'Z') return true;
        return length >= 4 && (head[0] & 0xff) == 0x28 && (head[1] & 0xff) == 0xb5
                && (head[2] & 0xff) == 0x2f && (head[3] & 0xff) == 0xfd;
    }

    /** 头部是否像纯文本（无 NUL 与非常规控制字符）。 */
    private static boolean isPlainText(byte[] head, int length) {
        int limit = Math.min(length, 512);
        for (int i = 0; i < limit; i++) {
            int b = head[i] & 0xff;
            if (b == 0 || (b < 0x20 && b != '\t' && b != '\n' && b != '\r')) return false;
        }
        return true;
    }

    /** XML 根元素（EPG 的 tv、RSS、TTML、弹幕 i 等），不是 HTML 标签。 */
    private static boolean isXmlRoot(String text) {
        return text.startsWith("<?xml") || text.startsWith("<tv")
                || text.startsWith("<rss") || text.startsWith("<feed")
                || text.startsWith("<tt") || text.startsWith("<i>")
                || text.startsWith("<programme") || text.startsWith("<channel");
    }

    /**
     * 正文是否像错误页：HTML 文档头（含无 doctype 的 div/h1/center/pre/
     * script/meta 等开头、注释/xml 声明后跟 HTML）、S3 式 {@code <Error>}
     * XML、或纯文本短错误（"404: Not Found" 等整段即错误语）。
     */
    public static boolean looksLikeHtmlError(String text) {
        if (isEmpty(text)) return false;
        byte[] bytes = text.substring(0, Math.min(text.length(), 512))
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        // 纯文本短错误要看全文长度：长正文以错误语开头（如频道名）不算。
        if (text.length() <= 64 && isPlainErrorText(text.strip().toLowerCase(Locale.ROOT))) {
            return true;
        }
        return looksLikeHtmlError(bytes, bytes.length);
    }

    private static boolean looksLikeHtmlError(byte[] head, int length) {
        String text = headText(head, length);
        // 跳过前导注释与 xml 声明，再看真正的根标签。
        while (true) {
            if (text.startsWith("<!--")) {
                int end = text.indexOf("-->");
                if (end < 0) return true;
                text = text.substring(end + 3).stripLeading();
            } else if (text.startsWith("<?xml")) {
                int end = text.indexOf("?>");
                if (end < 0) return false;
                String rest = text.substring(end + 2).stripLeading();
                // xml 声明后是合法 XML 根（EPG 等）即放行；其余根标签
                // 继续走下面的错误页标签判定（html/div/error 等都拦，
                // svg/configuration 等未知 XML 根不在标签表里、放行）。
                if (isXmlRoot(rest)) return false;
                text = rest;
            } else {
                break;
            }
        }
        if (length <= 64 && isPlainErrorText(text.strip())) return true;
        String[] tags = {"<!doctype", "<html", "<head", "<body", "<title",
                "<meta", "<link", "<script", "<style", "<div", "<span",
                "<center", "<h1", "<h2", "<h3", "<h4", "<h5", "<h6",
                "<pre", "<form", "<table", "<iframe", "<noscript",
                "<main", "<section", "<article", "<header", "<footer",
                "<nav", "<button", "<input", "<font", "<error", "<errors"};
        for (String tag : tags) {
            if (text.startsWith(tag)) return true;
        }
        // <p>/<a>/<br>/<hr>/<img>/<ul>/<li> 等短标签须带边界，避免误伤
        // <programme>/<audio> 之类 XML/文本根。
        return text.matches("(?s)<(p|a|b|i|br|hr|img|ul|ol|li|em|strong|small)[\\s>/].*")
                && !text.startsWith("<i>");
    }

    /** 纯文本短错误语（整段即此语时才算，调用方已限长度）。 */
    private static boolean isPlainErrorText(String text) {
        return text.matches("(404|410|403|401|500|502|503|504)([:\\s-].*)?")
                && (text.contains("not found") || text.contains("gone")
                || text.contains("forbidden") || text.contains("unauthorized")
                || text.contains("bad gateway") || text.contains("service unavailable")
                || text.contains("gateway time") || text.contains("internal server")
                || text.length() <= 20)
                || text.equals("not found") || text.equals("error")
                || text.startsWith("cannot get ") || text.startsWith("cannot post ");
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
                // 404 等源站问题不冷却镜像（见 markCandidateFailed 带码重载）。
                markCandidateFailed(url, response.code());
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
            // strip_scheme 只对自定义源生效，内置镜像恒 full_url（见 rewriteWith）。
            if (MODE_STRIP_SCHEME.equals(mode) && !isBuiltIn(baseUrl)) {
                return prefix + target.substring("https://".length());
            }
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
        // 原五类（raw/gist raw/codeload/releases download/archive）之外
        // 补齐常见 GitHub 下载形态：仓库 /raw/ 路径、旧 raw.github.com、
        // gist 页面 raw、media/objects 附件、api contents。gist 与带
        // 签名参数的 objects 地址会被 hasSensitiveParams 拦成只直连，
        // 这里认它们是为了 unwrap/候选展开不把它们当普通地址误拼。
        return lower.startsWith("https://raw.githubusercontent.com/")
                || lower.startsWith("https://gist.githubusercontent.com/")
                || lower.startsWith("https://codeload.github.com/")
                || lower.startsWith("https://media.githubusercontent.com/")
                || lower.startsWith("https://objects.githubusercontent.com/")
                || lower.startsWith("https://raw.github.com/")
                || lower.matches("https://github\\.com/[^/]+/[^/]+/releases/(latest/)?download/.+")
                || lower.matches("https://github\\.com/[^/]+/[^/]+/archive/.+")
                || lower.matches("https://github\\.com/[^/]+/[^/]+/raw/.+")
                || lower.matches("https://gist\\.github\\.com/[^/]+/[^/]+/raw(/.*)?")
                || lower.matches("https://api\\.github\\.com/repos/[^/]+/[^/]+/contents/.+");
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
