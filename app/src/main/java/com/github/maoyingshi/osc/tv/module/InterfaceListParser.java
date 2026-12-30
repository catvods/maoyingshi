package com.github.maoyingshi.osc.tv.module;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本地“多网址清单”解析：一个文件里写了很多源/接口网址时，
 * 自动解析成可切换的接口列表（名称 + 网址）。
 *
 * <p>支持写法：纯网址一行一个、名称+空格/制表符/逗号/$+网址、
 * Markdown 链接、多仓 JSON（urls 数组）、JSON 数组。
 * 普通配置 JSON（含 sites/spider/lives）不是清单，返回 {@code null}
 * 让调用方走原有单配置路径，不误判。
 *
 * <p>截断网址（带省略号）和本地 zip 条目无法使用，计入 skipped
 * 并说明原因，绝不编造补全网址。
 */
public final class InterfaceListParser {

    public static final class Entry {
        public final String name;
        public final String url;

        Entry(String name, String url) {
            this.name = name;
            this.url = url;
        }
    }

    public static final class Result {
        public final List<Entry> entries = new ArrayList<>();
        /** 跳过条数：截断网址 + 本地条目。 */
        public int skipped;
        public int skippedTruncated;
        public int skippedLocal;
    }

    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s\"'<>\\]\\)}]+");
    private static final Pattern MD_LINK = Pattern.compile("\\[([^\\]]*)\\]\\((https?://[^)\\s]+)\\)");
    private static final Pattern LOCAL_ENTRY = Pattern.compile("本地\\s*\\S+\\.(zip|json|txt)", Pattern.CASE_INSENSITIVE);
    private static final Pattern JSON_NAME_URL = Pattern.compile(
            "\"name\"\\s*:\\s*\"([^\"]*)\"\\s*,\\s*\"url\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern JSON_URL_NAME = Pattern.compile(
            "\"url\"\\s*:\\s*\"([^\"]+)\"\\s*,\\s*\"name\"\\s*:\\s*\"([^\"]*)\"");

    private InterfaceListParser() {
    }

    /** 文本是否像二进制（NUL 或大量替换字符）。 */
    public static boolean looksBinary(String text) {
        if (text == null) return true;
        int bad = 0;
        int total = Math.min(text.length(), 8192);
        for (int i = 0; i < total; i++) {
            char c = text.charAt(i);
            if (c == '\0') return true;
            if (c == '\uFFFD') bad++;
        }
        return total > 0 && bad * 20 > total;
    }

    /**
     * 解析清单文本。不是清单（普通配置 JSON / 无有效条目）返回 null。
     */
    public static Result parse(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        String trimmed = text.trim();
        if (isPlainConfigJson(trimmed)) return null;

        Result result = new Result();
        Map<String, Entry> byUrl = new LinkedHashMap<>();

        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            parseJsonEntries(trimmed, result, byUrl);
        } else {
            parseTextLines(text, result, byUrl);
        }

        result.entries.addAll(byUrl.values());
        // 至少两条有效网址，或一条有效 + 有跳过条目（清单形态），才算清单；
        // 单独一个网址的文件按普通配置地址处理，不抢原路径。
        if (result.entries.size() >= 2) return result;
        if (result.entries.size() == 1 && result.skipped > 0) return result;
        return null;
    }

    private static boolean isPlainConfigJson(String trimmed) {
        if (!trimmed.startsWith("{")) return false;
        // 多仓 JSON 有 urls 数组，是清单；普通配置有 sites/spider/lives。
        if (trimmed.contains("\"urls\"")) return false;
        return trimmed.contains("\"sites\"") || trimmed.contains("\"spider\"")
                || trimmed.contains("\"lives\"") || trimmed.contains("\"parses\"");
    }

    private static void parseJsonEntries(String json, Result result, Map<String, Entry> byUrl) {
        Matcher nameUrl = JSON_NAME_URL.matcher(json);
        while (nameUrl.find()) addEntry(result, byUrl, nameUrl.group(1), nameUrl.group(2));
        Matcher urlName = JSON_URL_NAME.matcher(json);
        while (urlName.find()) addEntry(result, byUrl, urlName.group(2), urlName.group(1));
        if (byUrl.isEmpty()) {
            // urls 数组里是纯字符串网址。
            Matcher urls = URL_PATTERN.matcher(json);
            while (urls.find()) addEntry(result, byUrl, "", urls.group());
        }
    }

    private static void parseTextLines(String text, Result result, Map<String, Entry> byUrl) {
        for (String rawLine : text.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;

            Matcher md = MD_LINK.matcher(line);
            if (md.find()) {
                addEntry(result, byUrl, md.group(1), md.group(2));
                continue;
            }

            Matcher urlMatcher = URL_PATTERN.matcher(line);
            if (urlMatcher.find()) {
                String url = stripTrailingPunctuation(urlMatcher.group());
                String before = line.substring(0, urlMatcher.start());
                addEntry(result, byUrl, cleanName(before), url);
                continue;
            }

            if (LOCAL_ENTRY.matcher(line).find()) {
                result.skipped++;
                result.skippedLocal++;
            }
        }
    }

    private static void addEntry(Result result, Map<String, Entry> byUrl, String name, String url) {
        if (url == null) return;
        url = url.trim();
        if (url.contains("...") || url.contains("…")) {
            result.skipped++;
            result.skippedTruncated++;
            return;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) return;
        if (byUrl.containsKey(url)) return;
        String clean = cleanName(name);
        if (clean.isEmpty()) clean = hostOf(url);
        byUrl.put(url, new Entry(clean, url));
    }

    /** 名称清洗：去掉行首序号、分隔符（空格/制表符/逗号/$/冒号/竖线）。 */
    static String cleanName(String raw) {
        if (raw == null) return "";
        String name = raw.trim();
        name = name.replaceAll("^[0-9]+[\\s.、:：-]+", "");
        name = name.replaceAll("[\\s,，$|：:;；-]+$", "");
        name = name.trim();
        // 表格残留：名称里混着多列空白时取第一列。
        String[] parts = name.split("\\s{2,}|\\t");
        if (parts.length > 0) name = parts[0].trim();
        if (name.length() > 40) name = name.substring(0, 40);
        return name;
    }

    private static String stripTrailingPunctuation(String url) {
        while (!url.isEmpty() && "，。；;、".indexOf(url.charAt(url.length() - 1)) >= 0) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    static String hostOf(String url) {
        String rest = url.replaceFirst("^https?://", "");
        int slash = rest.indexOf('/');
        String host = slash >= 0 ? rest.substring(0, slash) : rest;
        return host.isEmpty() ? url : host;
    }
}
