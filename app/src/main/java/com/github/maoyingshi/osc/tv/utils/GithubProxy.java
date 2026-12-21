package com.github.maoyingshi.osc.tv.utils;

import com.github.catvod.net.OkHttp;
import com.github.maoyingshi.osc.tv.setting.Setting;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.net.URI;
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
     * 存量用户靠 Setting 的内置源版本合并拿到新镜像，之后手动删除仍生效。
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

    private GithubProxy() {
    }

    public static String apply(String url) {
        return apply(url, Setting.getGithubProxy(), Setting.isGithubProxyEnabled());
    }

    static String apply(String url, String configured) {
        return apply(url, configured, true);
    }

    static String apply(String url, String configured, boolean enabled) {
        if (!enabled || !isGithubDownload(url) || isProxied(url)) return url;
        String proxy = first(configured);
        return isEmpty(proxy) ? url : normalize(proxy) + url;
    }

    /**
     * 全部候选下载地址：配置列表逐个拼出的代理 URL、缺失的内置镜像、最后是
     * 源 URL 直连（供下载失败时轮询切换）。代理关闭或非 GitHub 下载地址时
     * 只含源 URL。
     *
     * <p>存量用户修复：旧配置列表里全是已死镜像时，Setting 的一次性合并只是把
     * 新内置镜像追加在旧列表后面，测速线程池又只有 6 个，旧死镜像占满线程、
     * 新镜像与直连排队到超时都测不到。这里在候选集层面强制并入全部内置镜像
     * 与直连（去重），与配置列表新旧无关；手动模式下配置顺序仍在前、首选
     * 不变，内置镜像只作靠后回退。入参已是代理地址（上游 UrlUtil.convert
     * 先拼过一层）时先 {@link #unwrap(String)} 还原源地址再展开，否则只会
     * 剩单个候选、轮询与测速全部失效。
     */
    public static List<String> candidates(String url) {
        return candidates(url, Setting.getGithubProxy(), Setting.isGithubProxyEnabled());
    }

    static List<String> candidates(String url, String configured, boolean enabled) {
        String origin = unwrap(url);
        List<String> result = new ArrayList<>();
        if (!enabled || !isGithubDownload(origin)) {
            result.add(origin);
            return result;
        }
        List<String> merged = sources(configured);
        for (String builtIn : BUILT_IN) {
            boolean present = false;
            for (String item : merged) {
                if (item.equalsIgnoreCase(builtIn)) present = true;
            }
            if (!present) merged.add(builtIn);
        }
        for (String source : merged) {
            String proxied = normalize(source) + origin;
            if (!result.contains(proxied)) result.add(proxied);
        }
        if (!result.contains(origin)) result.add(origin);
        return result;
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
        List<String> candidates = candidates(url);
        if (candidates.size() <= 1 || !Setting.isGithubProxyAuto()) return candidates;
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
            completion.submit(() -> new ProbeResult(index, probeThroughput(candidates.get(index), calls)));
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
        for (int index : order) ranked.add(candidates.get(index));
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
     * 排名，逐个候选尝试，首个成功且非空的响应即返回；全部失败返回空串
     * （与 OkHttp.string 的失败语义一致）。非 GitHub 地址只有一个候选，
     * 行为与直连拉取相同。调用方保证在工作线程执行。
     */
    public static String fetchText(String url) {
        for (String candidate : rankedCandidates(url, null)) {
            try (Response response = OkHttp.client(15 * 1000L).newCall(
                    new Request.Builder().url(candidate).build()).execute()) {
                if (!response.isSuccessful() || response.body() == null) continue;
                String text = response.body().string();
                if (!text.isEmpty()) return text;
            } catch (Exception ignored) {
                // 换下一个候选（镜像轮询、最后直连）。
            }
        }
        return "";
    }

    /** 探测单个候选吞吐（字节/毫秒）；失败返回 -1。只读不落盘。 */
    private static double probeThroughput(String url, ConcurrentLinkedQueue<Call> calls) {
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
            if (!response.isSuccessful() || response.body() == null) return -1d;
            long read = 0;
            byte[] buffer = new byte[16 * 1024];
            try (InputStream in = response.body().byteStream()) {
                int length;
                while (read < PROBE_BYTES && (length = in.read(buffer)) != -1) read += length;
            }
            if (read <= 0) return -1d;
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
        if (!enabled) return new Config(DIRECT, "", MODE_FULL_URL);
        return new Config("proxy", normalize(first(configured)), normalizeMode(mode));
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
        return first(Setting.getGithubProxy());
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
        return list.isEmpty() ? defaultSources() : String.join("\n", list);
    }

    public static String normalizeConfig(String value) {
        List<String> sources = sources(value);
        return sources.isEmpty() ? defaultSources() : String.join("\n", sources);
    }

    public static String probeUrl(String source) {
        String proxy = normalize(isEmpty(source) ? first(Setting.getGithubProxy()) : source);
        return proxy + "https://github.com/xinyonghuu/moyingshi/releases/download/update-channel/update.json";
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
            if (DIRECT.equals(id) || baseUrl.isEmpty()) return target;
            String prefix = baseUrl.endsWith("/") ? baseUrl : baseUrl + "/";
            if (MODE_STRIP_SCHEME.equals(mode)) return prefix + target.substring("https://".length());
            return prefix + target;
        }
    }

    private static String first(String configured) {
        List<String> sources = sources(configured);
        return sources.isEmpty() ? DEFAULT : sources.get(0);
    }

    private static List<String> sources(String value) {
        List<String> list = new ArrayList<>();
        String text = isEmpty(value) ? defaultSources() : value;
        for (String item : text.split("[\\r\\n,;\\s]+")) {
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
        String lower = url.toLowerCase(Locale.ROOT);
        for (String source : BUILT_IN) if (lower.startsWith(source.toLowerCase(Locale.ROOT))) return true;
        return lower.matches("https?://[^/]+/https?://.*");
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
