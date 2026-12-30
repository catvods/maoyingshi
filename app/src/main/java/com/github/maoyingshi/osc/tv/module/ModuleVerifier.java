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
            File actual = new File(dir, file.name);
            if (!actual.isFile()) return file.name + "：文件缺失";
            if (actual.length() != file.size) return file.name + "：文件大小不符";
        }
        return null;
    }

    /**
     * SONAME 检查（与 ModuleManager.getStatus 同口径，安装时与运行时共用）：
     * 旧 Python/DOVI/Python 扩展包的关键库没有 DT_SONAME，文件齐全、sha256
     * 也对，但预载后依赖方按 DT_NEEDED 名字找不到它，.py 源播放时才报
     * dlopen failed / 网络失败。返回 null 表示通过，否则为中文原因。
     * 安装路径用它在替换已装模块之前拒收旧包，避免镜像缓存喂回旧包时
     * 「安装成功、状态仍损坏、重下循环」。
     */
    public static String sonameError(String moduleId, File dir) {
        if (moduleId == null || dir == null) return null;
        if (ModuleDefinition.PYTHON.id.equals(moduleId)) {
            String soname = ElfSoname.read(new File(dir, "libpython3.10.so"));
            if (!"libpython3.10.so".equals(soname)) {
                return "libpython3.10.so 缺 SONAME（旧版组件包）";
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
