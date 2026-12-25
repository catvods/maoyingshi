package com.github.maoyingshi.osc.tv.utils;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 全应用唯一的 HTML 实体解码入口（纯 Java，无 Android 依赖，可单测）。
 *
 * <p>源站简介/标题常带 {@code &quot;}、{@code &amp;}、{@code &#39;}、
 * {@code &nbsp;} 这类实体，甚至双重编码（{@code &amp;quot;}）。旧实现
 * {@code Util.clean} 只在文本含 {@code <} 时才走 {@code Html.fromHtml}，
 * 没有标签的纯实体文本原样上屏（观影助手简介里 {@code &quot;} 裸露即此因）。
 * 这里统一处理：先把块级标签换成换行、剥掉其余标签，再循环解码实体
 * （最多三轮，覆盖双重编码），解码出的 {@code <} 只作正文不再当标签剥。
 *
 * <p>调用方：{@code Util.clean/cleanInline}、Vod/Episode/TmdbEpisode 的
 * 文本 getter、DetailMetadata 的标题/简介字段。不要对 URL、ID、播放地址
 * 用 {@link #clean(String)}（会剥标签/压空白）；URL 里的 {@code &amp;}
 * 如需还原只用 {@link #decode(String)}。
 */
public final class HtmlEntities {

    private static final Pattern ENTITY = Pattern.compile(
            "&(#\\d{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z][a-zA-Z0-9]{1,31});");
    private static final Pattern BLOCK_TAG = Pattern.compile(
            "(?i)<\\s*(br|/p|/div|/li|/tr|/h[1-6])\\b[^>]*>");
    private static final Pattern ANY_TAG = Pattern.compile("<[^>]+>");
    private static final Map<String, String> NAMED = new HashMap<>();

    static {
        NAMED.put("amp", "&");
        NAMED.put("lt", "<");
        NAMED.put("gt", ">");
        NAMED.put("quot", "\"");
        NAMED.put("apos", "'");
        NAMED.put("nbsp", " ");
        NAMED.put("ensp", " ");
        NAMED.put("emsp", " ");
        NAMED.put("thinsp", " ");
        NAMED.put("zwnj", "");
        NAMED.put("zwj", "");
        NAMED.put("hellip", "…");
        NAMED.put("mdash", "—");
        NAMED.put("ndash", "–");
        NAMED.put("lsquo", "‘");
        NAMED.put("rsquo", "’");
        NAMED.put("ldquo", "“");
        NAMED.put("rdquo", "”");
        NAMED.put("sbquo", "‚");
        NAMED.put("bdquo", "„");
        NAMED.put("laquo", "«");
        NAMED.put("raquo", "»");
        NAMED.put("copy", "©");
        NAMED.put("reg", "®");
        NAMED.put("trade", "™");
        NAMED.put("deg", "°");
        NAMED.put("middot", "·");
        NAMED.put("bull", "•");
        NAMED.put("times", "×");
        NAMED.put("divide", "÷");
        NAMED.put("plusmn", "±");
        NAMED.put("minus", "−");
        NAMED.put("sup2", "²");
        NAMED.put("sup3", "³");
        NAMED.put("frac12", "½");
        NAMED.put("frac14", "¼");
        NAMED.put("frac34", "¾");
        NAMED.put("cent", "¢");
        NAMED.put("pound", "£");
        NAMED.put("yen", "¥");
        NAMED.put("euro", "€");
        NAMED.put("sect", "§");
        NAMED.put("para", "¶");
        NAMED.put("dagger", "†");
        NAMED.put("permil", "‰");
        NAMED.put("prime", "′");
        NAMED.put("Prime", "″");
        NAMED.put("larr", "←");
        NAMED.put("uarr", "↑");
        NAMED.put("rarr", "→");
        NAMED.put("darr", "↓");
        NAMED.put("harr", "↔");
        NAMED.put("alpha", "α");
        NAMED.put("beta", "β");
        NAMED.put("gamma", "γ");
        NAMED.put("pi", "π");
        NAMED.put("omega", "ω");
        NAMED.put("infin", "∞");
        NAMED.put("ne", "≠");
        NAMED.put("le", "≤");
        NAMED.put("ge", "≥");
        NAMED.put("asymp", "≈");
        NAMED.put("star", "★");
        NAMED.put("starf", "★");
        NAMED.put("check", "✓");
        NAMED.put("cross", "✗");
        NAMED.put("hearts", "♥");
        NAMED.put("spades", "♠");
        NAMED.put("clubs", "♣");
        NAMED.put("diams", "♦");
    }

    private HtmlEntities() {
    }

    /**
     * 只解码实体（命名/十进制/十六进制），循环至多三轮处理双重编码；
     * 未知实体原样保留，不吞字。无 {@code &} 时零成本返回原串。
     */
    public static String decode(String text) {
        if (text == null || text.indexOf('&') < 0) return text == null ? "" : text;
        String result = text;
        for (int round = 0; round < 3; round++) {
            Matcher matcher = ENTITY.matcher(result);
            if (!matcher.find()) break;
            StringBuilder sb = new StringBuilder(result.length());
            int last = 0;
            boolean changed = false;
            do {
                String replacement = replacement(matcher.group(1));
                if (replacement == null) continue;
                sb.append(result, last, matcher.start()).append(replacement);
                last = matcher.end();
                changed = true;
            } while (matcher.find());
            if (!changed) break;
            sb.append(result, last, result.length());
            result = sb.toString();
            if (result.indexOf('&') < 0) break;
        }
        return result;
    }

    private static String replacement(String body) {
        if (body.startsWith("#")) {
            try {
                int code = (body.length() > 1 && (body.charAt(1) == 'x' || body.charAt(1) == 'X'))
                        ? Integer.parseInt(body.substring(2), 16)
                        : Integer.parseInt(body.substring(1), 10);
                if (code <= 0 || code > 0x10FFFF || (code >= 0xD800 && code <= 0xDFFF)) return null;
                if (code == 0xA0 || code == 0x3000) return " ";
                return new String(Character.toChars(code));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return NAMED.get(body);
    }

    /**
     * 简介类多行文本：块级标签转行、剥其余标签、解码实体、全角/不换行
     * 空格归一、逐行去首尾空白并去掉空行首尾。没有标签也照样解码实体
     * （旧 {@code Util.clean} 的漏网正是无 {@code <} 时直接返回）。
     */
    public static String clean(String text) {
        if (text == null || text.isEmpty()) return "";
        String result = text;
        if (result.indexOf('<') >= 0) {
            result = BLOCK_TAG.matcher(result).replaceAll("\n");
            result = ANY_TAG.matcher(result).replaceAll("");
        }
        result = decode(result).replace('\u00A0', ' ').replace('\u3000', ' ');
        StringBuilder sb = new StringBuilder(result.length());
        for (String line : result.split("\\r?\\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
                continue;
            }
            if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') sb.append('\n');
            sb.append(trimmed);
        }
        return sb.toString().trim();
    }

    /** 标题/人名/备注类单行文本：同 {@link #clean} 后把换行压成空格。 */
    public static String cleanInline(String text) {
        if (text == null || text.isEmpty()) return "";
        return clean(text).replaceAll("\\s+", " ").trim();
    }
}
