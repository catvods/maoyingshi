package com.github.maoyingshi.osc.tv.api.loader;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 站源 spider 初始化失败原因登记（按缓存槽位键 + 源指纹）。
 *
 * <p>此前 init 失败只降级为 SpiderNull，home/category/search 全部渲染成
 * 「暂时没有内容」，与源本身返回空无法区分，用户也看不到任何原因
 * （2026-12-21 真机：Python 源全空、非 py 源正常，空态无一字提示）。
 * 现在三类 loader（py/js/jar）在 init 失败时把简明原因记在这里，
 * 内容入口（SiteApi）拿到 SpiderNull 时查登记并抛明错，空态显示具体
 * 原因；init 成功即清除。登记只保留最近一次失败，不缓存失败本身——
 * 下次访问仍重试 init。
 *
 * <p>隔离与脱敏（扫尾）：登记带源指纹（api/ext/jar 的哈希，不存原文），
 * 同槽位换了 api/ext/jar 后旧原因查不到，不串新源；换配置走
 * {@link BaseLoader#clear(String)} 时 {@link #clearAll()} 全清。所有进
 * 登记/toast/空态/落库的文案先经 {@link #sanitize(String)} 打码带
 * token/key/password/secret 等的 URL 参数、路径段与键值对，并截断，
 * 免得带凭据的 api 原样进界面与健康记录。
 */
public final class SpiderLoadErrors {

    /** 给用户看的错误文案上限（字符）：长原因截断防 toast/空态溢出。 */
    public static final int MAX_MESSAGE_LENGTH = 240;

    /** 首次失败后的退避窗口；连续失败逐次翻倍，上限 120s。 */
    static final long BASE_BACKOFF_MS = 15_000L;
    static final long MAX_BACKOFF_MS = 120_000L;
    /** 多少个不同入口都返回空才提示「可能加载失败」。 */
    static final int EMPTY_SURFACE_THRESHOLD = 3;

    private record Entry(String fingerprint, String message, long failedAtMs, int count) {
        long backoffMs() {
            long window = BASE_BACKOFF_MS << Math.min(count - 1, 3);
            return Math.min(window, MAX_BACKOFF_MS);
        }
    }

    private static final ConcurrentHashMap<String, Entry> ERRORS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Set<String>> EMPTY_SURFACES = new ConcurrentHashMap<>();

    private SpiderLoadErrors() {
    }

    /**
     * 源指纹：api/ext/jar 拼接后取 SHA-256 前 16 位十六进制。只作隔离键，
     * 不可逆、不含原文（api 可能带 token，绝不把原文存进登记表）。
     */
    public static String fingerprint(String api, String ext, String jar) {
        String material = String.valueOf(api) + '\n' + String.valueOf(ext) + '\n'
                + String.valueOf(jar);
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(material.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                hex.append(Character.forDigit((hash[i] >> 4) & 15, 16));
                hex.append(Character.forDigit(hash[i] & 15, 16));
            }
            return hex.toString();
        } catch (Exception unavailable) {
            return Integer.toHexString(material.hashCode());
        }
    }

    public static void record(String slot, String fingerprint, Throwable error) {
        recordAt(slot, fingerprint, error, System.currentTimeMillis());
    }

    static void recordAt(String slot, String fingerprint, Throwable error, long nowMs) {
        if (slot == null || slot.isEmpty() || error == null) return;
        String fp = fingerprint == null ? "" : fingerprint;
        String message = describe(error);
        ERRORS.compute(slot, (key, previous) -> new Entry(fp, message, nowMs,
                previous == null || !previous.fingerprint().equals(fp) ? 1 : previous.count() + 1));
    }

    static void recordAt(String slot, Throwable error, long nowMs) {
        recordAt(slot, "", error, nowMs);
    }

    /** 兼容旧调用：无指纹登记（隔离弱于带指纹版，新代码勿用）。 */
    public static void record(String slot, Throwable error) {
        record(slot, "", error);
    }

    /** 兼容旧调用：不验指纹直接取登记（新代码应带指纹查）。 */
    public static String message(String slot) {
        if (slot == null) return null;
        Entry entry = ERRORS.get(slot);
        return entry == null ? null : entry.message();
    }

    public static void clear(String slot) {
        if (slot != null) ERRORS.remove(slot);
    }

    /** 换配置/清 loader 时全清：旧配置的原因不许串到新配置同名槽位。 */
    public static void clearAll() {
        ERRORS.clear();
        EMPTY_SURFACES.clear();
    }

    /**
     * 退避窗口内为 true：loader 直接返回 SpiderNull，不再全量 init，
     * 免得逐面重试同一坏源把网络超时叠到 45–60s。窗口过期后下一次
     * 取源正常重试；再失败窗口翻倍。手动重新加载先调
     * {@link #forceRetry(String)} 立即全量重试。
     */
    public static boolean shouldSkipInit(String slot) {
        return remainingBackoffMs(slot, System.currentTimeMillis()) > 0;
    }

    static boolean shouldSkipInitAt(String slot, long nowMs) {
        return remainingBackoffMs(slot, nowMs) > 0;
    }

    /** 退避还剩多少毫秒（0 = 可立即重试）；给空态文案拼剩余秒数用。 */
    public static long remainingBackoffMs(String slot) {
        return remainingBackoffMs(slot, System.currentTimeMillis());
    }

    static long remainingBackoffMs(String slot, long nowMs) {
        if (slot == null) return 0;
        Entry entry = ERRORS.get(slot);
        if (entry == null) return 0;
        return Math.max(0, entry.failedAtMs() + entry.backoffMs() - nowMs);
    }

    /** 手动重新加载：清退避（保留原因登记），下一次取源立即全量 init。 */
    public static void forceRetry(String slot) {
        if (slot == null) return;
        ERRORS.computeIfPresent(slot, (key, entry) ->
                new Entry(entry.fingerprint(), entry.message(), 0, entry.count()));
    }

    /** 任一入口返回非空内容：连续空计数清零。 */
    public static void noteContentSuccess(String slot) {
        if (slot != null) EMPTY_SURFACES.remove(slot);
    }

    /**
     * 某入口返回合法空结果时登记一面；≥3 个不同入口都空且从未有内容
     * 才返回「可能加载失败」提示，未达到返回 null 不误报正常空源。
     */
    public static String noteEmpty(String slot, String surface) {
        if (slot == null || slot.isEmpty() || surface == null) return null;
        Set<String> surfaces = EMPTY_SURFACES.computeIfAbsent(slot,
                key -> ConcurrentHashMap.newKeySet());
        surfaces.add(surface);
        if (surfaces.size() < EMPTY_SURFACE_THRESHOLD) return null;
        return "该站源在多个入口连续返回空内容，可能加载失败（源未报告具体原因）";
    }

    /** 测试/诊断用：当前连续空的入口数。 */
    static int emptySurfaceCount(String slot) {
        Set<String> surfaces = slot == null ? null : EMPTY_SURFACES.get(slot);
        return surfaces == null ? 0 : new HashSet<>(surfaces).size();
    }

    /**
     * 该槽位最近一次 init 失败的简明原因；无登记、或登记的源指纹与当前
     * 源不一致（同槽位已换 api/ext/jar）返回 null——旧原因不串新源，
     * 调用方按「源返回空」走原有回退（如详情自动换源）。
     */
    public static String message(String slot, String fingerprint) {
        if (slot == null) return null;
        Entry entry = ERRORS.get(slot);
        if (entry == null) return null;
        String current = fingerprint == null ? "" : fingerprint;
        return entry.fingerprint().equals(current) ? entry.message() : null;
    }

    /**
     * 根因类名 + 首行消息，脱敏并截断到可读长度，不带堆栈与长 payload。
     *
     * <p>例外：链上任一层带可选模块四态指引（模块未安装/已关闭/已损坏/
     * 已过期 + 去模块页的动作）时优先原样（脱敏截断后）返回那句——挖根因
     * 挖到 ImportError/PyException 会把「去下载/去开启/去重新下载」的指引
     * 丢掉，用户只剩看不懂的裸错。
     */
    public static String describe(Throwable error) {
        if (error == null) return "";
        for (Throwable current = error; current != null; current = next(current)) {
            String message = current.getMessage();
            if (message != null && isModuleGuidance(message)) {
                return truncate(sanitize(firstLine(message)));
            }
        }
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String message = root.getMessage();
        if (message == null || message.isBlank()) message = String.valueOf(error.getMessage());
        // Python traceback 首行只是 "Traceback (most recent call last):"，
        // 异常类型+消息在最后一行（上游 PyLoader.brief 同口径）；其余取首行。
        message = sanitize(isTraceback(message) ? lastLine(message) : firstLine(message));
        String name = root.getClass().getSimpleName();
        String text = message.isEmpty() || "null".equals(message) ? name : name + ": " + message;
        return truncate(text);
    }

    private static boolean isTraceback(String message) {
        return message != null && message.stripLeading().startsWith("Traceback");
    }

    private static String lastLine(String message) {
        String[] lines = message.strip().split("\\R");
        for (int i = lines.length - 1; i >= 0; i--) {
            if (!lines[i].isBlank()) return lines[i].strip();
        }
        return "";
    }

    private static Throwable next(Throwable error) {
        Throwable cause = error.getCause();
        return cause == error ? null : cause;
    }

    /** 是否可选模块四态指引文案（app 侧 ModuleUnavailable 与 chaquo 侧扩展提示同形）。 */
    static boolean isModuleGuidance(String message) {
        return (message.contains("组件") || message.contains("模块"))
                && (message.contains("未安装") || message.contains("已关闭")
                || message.contains("已损坏") || message.contains("已过期"));
    }

    private static String firstLine(String message) {
        if (message == null) return "";
        String text = message.strip();
        int newline = text.indexOf('\n');
        return newline >= 0 ? text.substring(0, newline).strip() : text;
    }

    /** 截断到 {@link #MAX_MESSAGE_LENGTH}，超长加省略号。 */
    public static String truncate(String text) {
        if (text == null) return "";
        String clean = text.strip();
        return clean.length() <= MAX_MESSAGE_LENGTH ? clean
                : clean.substring(0, MAX_MESSAGE_LENGTH) + "…";
    }

    // ---- 脱敏 ----

    private static final String MASK = "***";

    /** URL userinfo：scheme://user:pass@host -> scheme://***@host。 */
    private static final Pattern USERINFO = Pattern.compile(
            "(?i)([a-z][a-z0-9+.-]*://)[^/@\\s]+@");
    /** 图片/外挂指令式凭据：@Cookie=... @Headers=... @Authorization=...（到空白或引号止）。 */
    private static final Pattern DIRECTIVE = Pattern.compile(
            "(?i)(@(cookie|headers|authorization)\\s*=)\\S+");
    /** Authorization/Cookie 头形态：Authorization: Bearer xxx、Cookie: a=b。 */
    private static final Pattern HEADER = Pattern.compile(
            "(?i)\\b(authorization|proxy-authorization|cookie)\\s*:\\s*[^\\n]+");
    /** Bearer/Basic 凭据本体。 */
    private static final Pattern BEARER = Pattern.compile(
            "(?i)\\b(bearer|basic)\\s+[A-Za-z0-9._~+/=-]{8,}");
    /**
     * 敏感键值对：token/key/password/secret/auth/session/signature/credential
     * 等作参数名或 JSON 键，值打码。覆盖 ?token=x、&api_key=x、"token":"x"、
     * token: x、token=x。键名须带词边界，避免误伤 monkey= 这类普通词。
     */
    private static final Pattern KEY_VALUE = Pattern.compile(
            "(?i)([\"']?\\b(?:(?:[a-z0-9]+[_-])*(?:token|secret|password|passwd|credential|signature|session|cookie|auth|authentication|authorization|apikey|jwt)(?:[_-][a-z0-9]+)*|api[_-]?key|access[_-]?key|private[_-]?key|secret[_-]?key|key|pwd|sign|sig)[\"']?\\s*[:=]\\s*[\"']?)[^\\s\"'&,;\\]}]+");
    /** 路径段形态：/token/<值>/、/secret/<值>、/private/<值> 等，值段打码。 */
    private static final Pattern PATH_SEGMENT = Pattern.compile(
            "(?i)(/(?:token|secret|password|passwd|auth|session|credential|private|key)/)[^/\\s?#\"']+");
    /** 已知令牌形态本体（无论出现在参数、路径还是自由文本里）。 */
    private static final Pattern TOKEN_BODY = Pattern.compile(
            "\\b(?:ghp_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|glpat-[A-Za-z0-9_-]{15,}"
                    + "|sk-[A-Za-z0-9_-]{20,}|xox[baprs]-[A-Za-z0-9-]{10,}"
                    + "|eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{5,})\\b");
    /** gist 地址的 id 段：secret gist 的 id 本身就是凭据，路径里打码。 */
    private static final Pattern GIST_ID = Pattern.compile(
            "(?i)((?:gist\\.githubusercontent\\.com|gist\\.github\\.com)/[^/\\s]+/)[0-9a-f]{16,}");

    /**
     * 错误文案脱敏：URL userinfo、敏感参数/键值对、敏感路径段、gist id、
     * Authorization/Cookie 头、Bearer 与已知令牌形态一律打码为 ***。
     * 普通文案（站名、HTTP 状态、类名）不受影响。null 返回空串。
     */
    public static String sanitize(String text) {
        if (text == null || text.isEmpty()) return text == null ? "" : text;
        String clean = USERINFO.matcher(text).replaceAll("$1" + MASK + "@");
        clean = DIRECTIVE.matcher(clean).replaceAll("$1" + MASK);
        clean = HEADER.matcher(clean).replaceAll("$1: " + MASK);
        clean = BEARER.matcher(clean).replaceAll("$1 " + MASK);
        clean = KEY_VALUE.matcher(clean).replaceAll("$1" + MASK);
        clean = PATH_SEGMENT.matcher(clean).replaceAll("$1" + MASK);
        clean = GIST_ID.matcher(clean).replaceAll("$1" + MASK);
        clean = TOKEN_BODY.matcher(clean).replaceAll(MASK);
        return clean;
    }

    /** 脱敏 + 首行 + 截断：toast/空态/落库前的统一出口。 */
    public static String userText(String text) {
        return truncate(sanitize(text == null ? "" : firstLine(text)));
    }
}
