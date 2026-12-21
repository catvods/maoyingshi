package com.github.maoyingshi.osc.tv.api.loader;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 站源 spider 初始化失败原因登记（按缓存槽位键）。
 *
 * <p>此前 init 失败只降级为 SpiderNull，home/category/search 全部渲染成
 * 「暂时没有内容」，与源本身返回空无法区分，用户也看不到任何原因
 * （2026-12-21 真机：Python 源全空、非 py 源正常，空态无一字提示）。
 * 现在三类 loader（py/js/jar）在 init 失败时把简明原因记在这里，
 * 内容入口（SiteApi）拿到 SpiderNull 时查登记并抛明错，空态显示具体
 * 原因；init 成功即清除。登记只保留最近一次失败，不缓存失败本身——
 * 下次访问仍重试 init。
 */
public final class SpiderLoadErrors {

    private static final ConcurrentHashMap<String, String> ERRORS = new ConcurrentHashMap<>();

    private SpiderLoadErrors() {
    }

    public static void record(String slot, Throwable error) {
        if (slot == null || slot.isEmpty() || error == null) return;
        ERRORS.put(slot, describe(error));
    }

    public static void clear(String slot) {
        if (slot != null) ERRORS.remove(slot);
    }

    /** 该槽位最近一次 init 失败的简明原因；无登记返回 null。 */
    public static String message(String slot) {
        return slot == null ? null : ERRORS.get(slot);
    }

    /** 根因类名 + 首行消息，截断到可读长度，不带堆栈与长 payload。 */
    public static String describe(Throwable error) {
        Throwable root = error;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String message = root.getMessage();
        if (message == null || message.isBlank()) message = String.valueOf(error.getMessage());
        message = message.strip();
        int newline = message.indexOf('\n');
        if (newline >= 0) message = message.substring(0, newline).strip();
        if (message.length() > 240) message = message.substring(0, 240) + "…";
        String name = root.getClass().getSimpleName();
        return message.isEmpty() || "null".equals(message) ? name : name + ": " + message;
    }
}
