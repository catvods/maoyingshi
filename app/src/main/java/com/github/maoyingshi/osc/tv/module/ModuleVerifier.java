package com.github.maoyingshi.osc.tv.module;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

import com.github.maoyingshi.osc.tv.chaquo.ElfSoname;

/** sha256 校验：安装时逐文件校验，运行时用大小+存在性快检（见 ModuleManager）。纯 Java，可 JVM 测试。 */
public final class ModuleVerifier {

    private ModuleVerifier() {
    }

    public static String sha256(File file) throws IOException {
        MessageDigest digest = newDigest();
        try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(file), 64 * 1024)) {
            byte[] buffer = new byte[64 * 1024];
            int length;
            while ((length = input.read(buffer)) != -1) digest.update(buffer, 0, length);
        }
        return toHex(digest.digest());
    }

    public static String sha256(byte[] data) {
        MessageDigest digest = newDigest();
        digest.update(data);
        return toHex(digest.digest());
    }

    /** 校验单个文件：存在、大小、sha256 全对才返回 null，否则为中文原因。 */
    public static String verifyFile(File file, long expectedSize, String expectedSha256) {
        if (file == null || !file.isFile()) return "文件缺失";
        if (expectedSize < 0 || file.length() != expectedSize) {
            return "文件大小不符（应为 " + expectedSize + "，实为 " + file.length() + "）";
        }
        if (!ModuleManifest.isValidSha256(expectedSha256)) return "清单 sha256 无效";
        try {
            String actual = sha256(file);
            if (!expectedSha256.toLowerCase(Locale.US).equals(actual)) return "文件校验失败（sha256 不符）";
        } catch (IOException e) {
            return "文件读取失败：" + e.getMessage();
        }
        return null;
    }

    /** 按 manifest 校验目录内全部文件；null 表示全部通过。 */
    public static String verifyFiles(File dir, ModuleManifest manifest) {
        if (dir == null || !dir.isDirectory()) return "组件目录缺失";
        if (manifest == null || manifest.files == null) return "清单无效";
        for (ModuleManifest.ModuleFile file : manifest.files) {
            if (file == null || file.name == null) return "清单文件项无效";
            String error = verifyFile(new File(dir, file.name), file.size, file.sha256);
            if (error != null) return file.name + "：" + error;
        }
        return null;
    }

    /** 快检（运行时用）：只查存在 + 大小，不算 sha256。 */
    public static String quickCheckFiles(File dir, ModuleManifest manifest) {
        if (dir == null || !dir.isDirectory()) return "组件目录缺失";
        if (manifest == null || manifest.files == null) return "清单无效";
        for (ModuleManifest.ModuleFile file : manifest.files) {
            if (file == null || file.name == null) return "清单文件项无效";
            File actual = new File(dir, file.name);
            if (!actual.isFile()) return file.name + "：文件缺失";
            if (actual.length() != file.size) return file.name + "：文件大小不符";
        }
        return null;
    }

    /**
     * 全量大小扫描（import 失败确证损坏用）：逐清单文件查存在+大小，
     * 首个不符带文件名返回；全过返回 null。平时状态判定只查关键
     * 文件（上千文件全量 stat 太慢），只有 import 已失败、需要
     * 确证是不是非关键文件缺失/截断时才跑这一遍——确证了才转
     * CORRUPT 并带文件名，扫过无恙就不误报组件损坏（源本身写错
     * import 名等原样抛原错误）。chaquo 侧 PythonExt 同口径实现。
     */
    public static String fullSizeScanError(File dir, ModuleManifest manifest) {
        return quickCheckFiles(dir, manifest);
    }

    /**
     * 大清单（合并 Python 上千文件）快检：只查定义关键文件的存在 +
     * 大小。安装时已逐文件验过 sha256，运行时每次取源全量 stat
     * 上千文件既慢、又曾让 statusReason 在主线程跳过快检返回 null，
     * 造成「已损坏」弹窗没有原因行；关键文件口径两边一致。
     */
    public static String quickCheckKeyFiles(ModuleDefinition definition, File dir,
                                              ModuleManifest manifest) {
        if (dir == null || !dir.isDirectory()) return "组件目录缺失";
        if (definition == null || definition.files == null
                || manifest == null || manifest.files == null) return "清单无效";
        java.util.Map<String, Long> sizes = new java.util.HashMap<>();
        for (ModuleManifest.ModuleFile file : manifest.files) {
            if (file != null && file.name != null) sizes.put(file.name, file.size);
        }
        for (String required : definition.files) {
            Long expected = sizes.get(required);
            if (expected == null) continue; // 缺项由 keyFilesError 报
            File actual = new File(dir, required);
            if (!actual.isFile()) return required + "：文件缺失";
            if (actual.length() != expected) return required + "：文件大小不符";
        }
        return null;
    }

    /**
     * 清单与定义关键文件表交叉校验：清单漏掉定义要求的关键文件时，
     * 文件快检再全过也会在运行时才失败（旧版只有运行时的 Python
     * 分包就是这样装成半成品）。返回 null 表示通过，否则为中文原因；
     * 安装时据此拒收、状态判定据此判损坏并给出可读原因。
     */
    public static String keyFilesError(ModuleDefinition definition, ModuleManifest manifest) {
        if (definition == null || manifest == null) return null;
        // 只对合并 Python 强制：其余组件清单即权威文件表，定义表
        // 只是下载大小/预载参考，不拿来拒收真实包。
        if (!ModuleDefinition.PYTHON.id.equals(definition.id)) return null;
        // null 守卫：清单 files 缺失（旧包/损坏清单）此前遍历 NPE，
        // 状态判定在主线程崩或被吞成无原因；按缺关键文件报重下。
        if (manifest.files == null || definition.files == null) {
            return "清单文件列表缺失（旧版分离组件包，"
                    + "请重新下载新版合并 Python 组件，只需下载一次）";
        }
        java.util.Set<String> names = new java.util.HashSet<>();
        for (ModuleManifest.ModuleFile entry : manifest.files) {
            if (entry != null && entry.name != null) names.add(entry.name);
        }
        for (String required : definition.files) {
            if (!names.contains(required)) {
                if (ModuleDefinition.PYTHON.id.equals(definition.id)
                        && required.startsWith("site-packages/")) {
                    return "清单缺少 " + required + "（旧版分离组件包，"
                            + "请重新下载新版合并 Python 组件，只需下载一次）";
                }
                return "清单缺少关键文件 " + required;
            }
        }
        return null;
    }

    /**
     * SONAME 检查（与 ModuleManager.getStatus 同口径，安装时与运行时共用）：
     * 旧 Python（含扩展预载库）/DOVI 包的关键库没有 DT_SONAME，文件齐全、sha256
     * 也对，但预载后依赖方按 DT_NEEDED 名字找不到它，.py 源播放时才报
     * dlopen failed / 网络失败。返回 null 表示通过，否则为中文原因。
     * 安装路径用它在替换已装模块之前拒收旧包，避免镜像缓存喂回旧包时
     * 「安装成功、状态仍损坏、重下循环」。
     */
    public static String sonameError(String moduleId, File dir) {
        if (moduleId == null || dir == null) return null;
        if (ModuleDefinition.PYTHON.id.equals(moduleId)) {
            // 合并组件：运行时 libpython + 扩展预载四件都要有 SONAME。
            String soname = ElfSoname.read(new File(dir, "libpython3.10.so"));
            if (!"libpython3.10.so".equals(soname)) {
                return "libpython3.10.so 缺 SONAME（旧版组件包）";
            }
            for (String name : ModuleDefinition.PYTHON.files) {
                if (!name.startsWith("site-packages/")) continue;
                String extSoname = ElfSoname.read(new File(dir, name));
                if (extSoname == null || extSoname.isEmpty()) {
                    return name + " 缺 SONAME（旧版组件包）";
                }
            }
        } else if (ModuleDefinition.DOVI.id.equals(moduleId)) {
            String soname = ElfSoname.read(new File(dir, "libdovi_android.so"));
            if (!"libdovi_android.so".equals(soname)) {
                return "libdovi_android.so 缺 SONAME（旧版组件包）";
            }
        } else if (ModuleDefinition.PYTHON_EXT.id.equals(moduleId)) {
            for (String name : ModuleDefinition.PYTHON_EXT.files) {
                String soname = ElfSoname.read(new File(dir, name));
                if (soname == null || soname.isEmpty()) {
                    return name + " 缺 SONAME（旧版组件包）";
                }
            }
        }
        return null;
    }

    private static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) builder.append(String.format(Locale.US, "%02x", value & 0xff));
        return builder.toString();
    }
}
