package com.github.maoyingshi.osc.tv.api.config;

import com.github.maoyingshi.osc.tv.bean.Config;
import com.github.maoyingshi.osc.tv.db.AppDatabase;
import com.github.maoyingshi.osc.tv.module.InterfaceListParser;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * 本地多网址清单导入：选中 txt/json 文件后自动解析成可切换接口列表。
 * 解析出的每条网址作为一行 Config 进入现有配置列表（历史/管理弹窗），
 * 点选即切换；已存在的网址不重复添加，当前正在用的配置不受影响。
 */
public final class InterfaceListImporter {

    /** 清单文本上限，超过按普通配置/损坏文件处理。 */
    private static final long MAX_BYTES = 2L * 1024L * 1024L;

    public static final class Summary {
        public int imported;
        public int duplicate;
        public int skipped;
        public int skippedTruncated;
        public int skippedLocal;
    }

    private InterfaceListImporter() {
    }

    /**
     * 尝试把本地文件按多网址清单导入。
     *
     * @return 导入摘要；文件不是清单（普通配置等）返回 null，
     *         调用方继续原有单配置路径。
     * @throws Exception 文件过大/二进制/读不到时抛出，调用方提示原因。
     */
    public static Summary importFile(String path, int type) throws Exception {
        File file = new File(path);
        if (!file.isFile()) return null;
        if (file.length() > MAX_BYTES) throw new Exception("file too large");
        String name = file.getName().toLowerCase();
        if (!name.endsWith(".txt") && !name.endsWith(".json") && !name.endsWith(".md")
                && !name.endsWith(".list") && name.contains(".")) {
            return null;
        }
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        if (InterfaceListParser.looksBinary(text)) throw new Exception("binary file");
        InterfaceListParser.Result result = InterfaceListParser.parse(text);
        if (result == null) return null;

        Summary summary = new Summary();
        summary.skipped = result.skipped;
        summary.skippedTruncated = result.skippedTruncated;
        summary.skippedLocal = result.skippedLocal;
        for (InterfaceListParser.Entry entry : result.entries) {
            Config exists = AppDatabase.get().getConfigDao().find(entry.url, type);
            if (exists != null) {
                summary.duplicate++;
                continue;
            }
            // 只插入列表行，不 update()，不抢当前正在用的配置。
            Config.create(type).url(entry.url).name(entry.name).insert();
            summary.imported++;
        }
        return summary;
    }
}
