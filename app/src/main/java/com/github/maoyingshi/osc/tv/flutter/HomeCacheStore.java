package com.github.maoyingshi.osc.tv.flutter;

import android.text.TextUtils;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.bean.Result;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 首页缓存落盘（分类 shell / 横幅源 list / 首屏网格共用）：
 * 进程内缓存的下一层，冷启动先显落盘缓存、后台刷新，断网时
 * 显旧缓存并由调用方带原因提示。
 *
 * <p>键就是调用方的缓存键本身（站身份 = 配置地址 + 站 key +
 * 站定义指纹；网格再加 tab 定义指纹 + 筛选），换站、改站定义、
 * 改配置地址都自然换键，旧文件只等容量清理，绝不串站。文件名
 * 是键的 SHA-256，信封里再存一份原键读回校验，哈希撞了也不
 * 会把别站数据当本站。指纹只哈希，ext 等站定义明文不落盘。
 *
 * <p>新鲜期与进程内一致（24h，调用方判定）；超过新鲜期不再
 * 冷启动直显，但保留 7 天作断网/超时回落（带原因），再老
 * 删除。容量上限：总 8MiB、最多 48 条、单条 1.5MiB，超限
 * 按最近使用（读/写更新 mtime）从旧到新清理。写走单线程
 * 队列 + 临时文件改名，进程被杀不会留下半截 JSON 冒充缓存；
 * 读同步（单条有上限，冷启动省一次线程往返），任何损坏/
 * 超限/校验不过都当未命中并删文件，绝不拖死首页。
 */
final class HomeCacheStore {

    static final String KIND_SHELL = "shell";
    static final String KIND_TAB = "tab";

    /** 超过这个年龄连断网回落都不再用，直接删。 */
    private static final long STALE_KEEP_MS = 7L * 24 * 60 * 60_000L;
    private static final long MAX_TOTAL_BYTES = 8L * 1024 * 1024;
    private static final int MAX_ENTRIES = 48;
    private static final long MAX_ENTRY_BYTES = 1536L * 1024;
    private static final int VERSION = 1;

    private static final ExecutorService WRITER =
            Executors.newSingleThreadExecutor(runnable -> {
                Thread thread = new Thread(runnable, "home-cache-writer");
                thread.setDaemon(true);
                return thread;
            });

    private HomeCacheStore() {
    }

    /** 一条落盘缓存：原始 Result + 写入时刻（新鲜期由调用方按它判定）。 */
    static final class Entry {
        final Result result;
        final long time;

        Entry(Result result, long time) {
            this.result = result;
            this.time = time;
        }
    }

    private static File dir() {
        File dir = new File(App.get().getCacheDir(), "home_cache_v1");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private static File fileFor(String kind, String key) {
        return new File(dir(), kind + "-" + sha256(kind + "\n" + key) + ".json");
    }

    private static String sha256(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte b : digest) out.append(String.format("%02x", b));
            return out.toString();
        } catch (Exception e) {
            return Integer.toHexString(raw.hashCode());
        }
    }

    /**
     * 读一条落盘缓存；未命中/损坏/过期太久/键校验不过返回 null。
     * 命中更新 mtime 供 LRU 清理（数据年龄看信封 time，不看 mtime）。
     */
    static Entry load(String kind, String key) {
        if (TextUtils.isEmpty(key)) return null;
        File file = fileFor(kind, key);
        try {
            if (!file.isFile() || file.length() <= 0
                    || file.length() > MAX_ENTRY_BYTES) {
                if (file.exists()) file.delete();
                return null;
            }
            String text = new String(java.nio.file.Files.readAllBytes(file.toPath()),
                    StandardCharsets.UTF_8);
            JSONObject envelope = new JSONObject(text);
            long now = System.currentTimeMillis();
            long time = envelope.optLong("time", 0L);
            if (envelope.optInt("v", 0) != VERSION
                    || !kind.equals(envelope.optString("kind", ""))
                    || !key.equals(envelope.optString("key", ""))
                    || time <= 0L || time > now + 5 * 60_000L
                    || now - time > STALE_KEEP_MS) {
                file.delete();
                return null;
            }
            Result result = Result.objectFrom(envelope.optString("result", ""));
            if (result == null || !TextUtils.isEmpty(result.getMsg())
                    || (result.getTypes().isEmpty() && result.getList().isEmpty())) {
                file.delete();
                return null;
            }
            file.setLastModified(now);
            return new Entry(result, time);
        } catch (Throwable e) {
            try {
                file.delete();
            } catch (Throwable ignored) {
            }
            return null;
        }
    }

    /**
     * 异步写一条（成功结果才写，调用方已过滤空/失败）。序列化在
     * 写线程做，前台/爬虫线程不被 JSON 拖住；写完顺手做容量清理。
     */
    static void put(String kind, String key, Result result) {
        put(kind, key, result, System.currentTimeMillis());
    }

    /** 带数据时刻写（派生缓存沿用源数据年龄，不假装新鲜）。 */
    static void put(String kind, String key, Result result, long dataTime) {
        if (TextUtils.isEmpty(key) || result == null) return;
        final long time = dataTime;
        try {
            WRITER.execute(() -> {
                try {
                    JSONObject envelope = new JSONObject();
                    envelope.put("v", VERSION);
                    envelope.put("kind", kind);
                    envelope.put("key", key);
                    envelope.put("time", time);
                    envelope.put("result", App.gson().toJson(result));
                    byte[] bytes = envelope.toString()
                            .getBytes(StandardCharsets.UTF_8);
                    if (bytes.length > MAX_ENTRY_BYTES) return;
                    File file = fileFor(kind, key);
                    File tmp = new File(file.getParentFile(),
                            file.getName() + ".tmp");
                    try (FileOutputStream out = new FileOutputStream(tmp)) {
                        out.write(bytes);
                    }
                    if (!tmp.renameTo(file)) {
                        tmp.delete();
                        return;
                    }
                    file.setLastModified(time);
                    prune();
                } catch (Throwable ignored) {
                    // 落盘失败只丢这一条缓存，首页照常。
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** 容量清理：先删太老的与残留临时文件，再按 mtime 从旧删到上限内。 */
    private static void prune() {
        try {
            File[] files = dir().listFiles();
            if (files == null) return;
            long now = System.currentTimeMillis();
            List<File> entries = new ArrayList<>();
            long total = 0L;
            for (File file : files) {
                if (!file.isFile()) continue;
                if (file.getName().endsWith(".tmp")) {
                    if (now - file.lastModified() > 60_000L) file.delete();
                    continue;
                }
                if (now - file.lastModified() > STALE_KEEP_MS
                        && file.length() > 0) {
                    // mtime 是最近使用时刻：7 天没被读/写的条目
                    // 即使数据年龄判定在 load 里做，这里也清掉，
                    // 不让换站遗留文件长期占容量。
                    file.delete();
                    continue;
                }
                entries.add(file);
                total += file.length();
            }
            entries.sort(Comparator.comparingLong(File::lastModified));
            int index = 0;
            while ((entries.size() - index > MAX_ENTRIES
                    || total > MAX_TOTAL_BYTES) && index < entries.size()) {
                File oldest = entries.get(index++);
                total -= oldest.length();
                oldest.delete();
            }
        } catch (Throwable ignored) {
        }
    }
}
