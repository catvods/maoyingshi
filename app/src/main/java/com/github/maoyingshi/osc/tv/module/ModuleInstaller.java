package com.github.maoyingshi.osc.tv.module;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 模块安装：在线下载与本地导入共用的唯一安装路径。
 *
 * <p>输入一个 zip（分包或总包），输出每个模块的安装结果：
 * <ul>
 *   <li>分包：zip 根目录含 manifest.json → 校验（ABI、App 版本范围、逐文件大小+sha256）→
 *       通过后整体搬进私有目录 {@code modules/<id>/}，失败则删干净、不留半截文件。</li>
 *   <li>总包：zip 根目录含 total-manifest.json → 先对每个内层分包验总清单的 sha256，
 *       再逐个走分包安装；某个分包失败只影响它自己，不影响其他分包。</li>
 * </ul>
 * 纯 Java（java.util.zip + Gson），无 Android 依赖，可 JVM 单元测试。
 * 调用方保证在工作线程执行；安装过程不做网络访问。
 */
public final class ModuleInstaller {

    private static final Gson GSON = new Gson();
    private static final String MANIFEST_NAME = "manifest.json";
    private static final String TOTAL_MANIFEST_NAME = "total-manifest.json";

    /** 单个模块的安装结果：成功 / 失败 / 跳过三态。 */
    public static final class InstallResult {
        /** 模块 id；zip 本身读不了时为 null。 */
        public final String moduleId;
        public final boolean success;
        /** 成功时为 null；失败时为中文原因。 */
        public final String error;
        /**
         * 跳过（既非成功也非失败）：旧版 Python 扩展分包内容已并入
         * 合并 Python 组件，总包里跳过不计数、不报错；单独导入时
         * 调用方凭 {@link #note} 明确提示，不报「安装成功」。
         */
        public final boolean skipped;
        /** 跳过时的中文说明；其余情况为 null。 */
        public final String note;

        InstallResult(String moduleId, boolean success, String error) {
            this(moduleId, success, error, false, null);
        }

        private InstallResult(String moduleId, boolean success, String error,
                              boolean skipped, String note) {
            this.moduleId = moduleId;
            this.success = success;
            this.error = error;
            this.skipped = skipped;
            this.note = note;
        }

        public static InstallResult ok(String moduleId) {
            return new InstallResult(moduleId, true, null);
        }

        public static InstallResult fail(String moduleId, String error) {
            return new InstallResult(moduleId, false, error);
        }

        public static InstallResult skipped(String moduleId, String note) {
            return new InstallResult(moduleId, false, null, true, note);
        }
    }

    /** 总包总清单：只列内层分包的文件名、大小、sha256（总包本身不重复放 .so）。 */
    static final class TotalManifest {
        @SerializedName("modules")
        List<TotalEntry> modules;

        static final class TotalEntry {
            @SerializedName("file")
            String file;
            @SerializedName("module")
            String module;
            @SerializedName("size")
            long size;
            @SerializedName("sha256")
            String sha256;
        }
    }

    /** 同组件安装串行锁：组件页下载、总包、本地导入可能并发装同一
     *  组件，两次换位交错会把刚装好的目录改名成备份再删掉，状态
     *  判定随即报损坏。不同组件互不阻塞。 */
    private static final java.util.concurrent.ConcurrentHashMap<String, Object>
            INSTALL_LOCKS = new java.util.concurrent.ConcurrentHashMap<>();

    private ModuleInstaller() {
    }

    /** 同组件串行锁（安装与删除共用，见 ModuleManager.deleteModule）。 */
    static Object lockFor(String moduleId) {
        return INSTALL_LOCKS.computeIfAbsent(
                moduleId == null ? "" : moduleId, k -> new Object());
    }

    /**
     * 安装一个 zip（分包或总包）。返回每个模块的结果；总包内某分包失败不影响其他分包。
     *
     * @param zipFile         待安装的 zip（调用方负责事后删除，如下载的临时文件）。
     * @param modulesRoot     私有目录根，如 {@code getDir("modules") }；安装目标为其下的 {@code <id>/}。
     * @param abi             设备 ABI，如 arm64-v8a。
     * @param appVersionCode  当前 App versionCode，用于版本绑定校验。
     */
    public static List<InstallResult> installZip(File zipFile, File modulesRoot,
                                                 String abi, int appVersionCode) {
        List<InstallResult> results = new ArrayList<>();
        if (zipFile == null || !zipFile.isFile()) {
            results.add(InstallResult.fail(null, "安装包不存在"));
            return results;
        }
        if (modulesRoot == null) {
            results.add(InstallResult.fail(null, "组件目录不可用"));
            return results;
        }
        try (ZipFile zip = new ZipFile(zipFile)) {
            if (zip.getEntry(TOTAL_MANIFEST_NAME) != null) {
                installTotalBundle(zip, zipFile, modulesRoot, abi, appVersionCode, results);
            } else if (zip.getEntry(MANIFEST_NAME) != null) {
                results.add(installSingleZip(zip, modulesRoot, abi, appVersionCode));
            } else {
                results.add(InstallResult.fail(null, "安装包里没有 manifest.json（不是组件压缩包）"));
            }
        } catch (IOException e) {
            results.add(InstallResult.fail(null, "安装包读取失败：" + message(e)));
        }
        return results;
    }

    private static void installTotalBundle(ZipFile zip, File zipFile, File modulesRoot,
                                           String abi, int appVersionCode,
                                           List<InstallResult> results) throws IOException {
        TotalManifest total = readJson(zip, TOTAL_MANIFEST_NAME, TotalManifest.class);
        if (total == null || total.modules == null || total.modules.isEmpty()) {
            results.add(InstallResult.fail(null, "总包清单为空或无效"));
            return;
        }
        File staging = stagingDir(modulesRoot);
        java.util.Set<String> listed = new java.util.HashSet<>();
        try {
            for (TotalManifest.TotalEntry entry : total.modules) {
                if (entry.module != null) listed.add(entry.module);
                String moduleId = entry.module;
                if (entry.file == null || entry.file.isEmpty()
                        || entry.file.contains("..") || entry.file.contains("/")) {
                    results.add(InstallResult.fail(moduleId, "总包清单文件名不合法"));
                    continue;
                }
                ZipEntry inner = zip.getEntry(entry.file);
                if (inner == null) {
                    results.add(InstallResult.fail(moduleId, "总包里缺少分包：" + entry.file));
                    continue;
                }
                File innerZip = new File(staging, entry.file);
                try (InputStream in = zip.getInputStream(inner);
                     OutputStream out = new BufferedOutputStream(new FileOutputStream(innerZip))) {
                    byte[] buffer = new byte[64 * 1024];
                    int length;
                    while ((length = in.read(buffer)) != -1) out.write(buffer, 0, length);
                }
                // 先按总清单验内层分包的 sha256（总包 hash 随构建变化，以清单内各分包 sha256 为准）。
                String error = ModuleVerifier.verifyFile(innerZip, entry.size, entry.sha256);
                if (error != null) {
                    results.add(InstallResult.fail(moduleId, "分包校验失败：" + error));
                    continue;
                }
                results.addAll(installZip(innerZip, modulesRoot, abi, appVersionCode));
            }
            // 旧版总包（清单里还没有后来新增的组件，如 Exo 软解
            // nextlib）此前只装清单里的几件就报「安装成功」，
            // 缺的组件静默消失、用户以为全装好了。总包按定义
            // 应含全部现行组件：清单未列的逐个点名报缺项，
            // 组件页据此弹明缺哪件、请单独下载或换新版总包；
            // 已列但安装失败的上面已各自报原因，不重复。
            for (ModuleDefinition definition : ModuleDefinition.ALL) {
                if (!listed.contains(definition.id)) {
                    results.add(InstallResult.fail(definition.id,
                            "总包里缺少该组件（旧版总包清单未包含），"
                                    + "请单独下载或导入新版总包"));
                }
            }
        } finally {
            deleteRecursive(staging);
        }
    }

    /** 分包安装：同组件串行（见 INSTALL_LOCKS），解到暂存目录、逐文件
     *  校验、通过后整体搬进 modules/<id>/。 */
    private static InstallResult installSingleZip(ZipFile zip, File modulesRoot,
                                                  String abi, int appVersionCode) {
        ModuleManifest peek;
        try {
            peek = readJson(zip, MANIFEST_NAME, ModuleManifest.class);
        } catch (IOException e) {
            return InstallResult.fail(null, "清单读取失败：" + message(e));
        }
        if (peek == null || peek.module == null) {
            return InstallResult.fail(null, "清单为空或无效");
        }
        synchronized (lockFor(peek.module)) {
            return installSingleZipLocked(zip, modulesRoot, abi, appVersionCode);
        }
    }

    private static InstallResult installSingleZipLocked(ZipFile zip, File modulesRoot,
                                                        String abi, int appVersionCode) {
        ModuleManifest manifest;
        try {
            manifest = readJson(zip, MANIFEST_NAME, ModuleManifest.class);
        } catch (IOException e) {
            return InstallResult.fail(null, "清单读取失败：" + message(e));
        }
        if (manifest == null) return InstallResult.fail(null, "清单为空或无效");
        String moduleId = manifest.module;
        // 旧 Python 扩展分包（总包或单独导入）：内容已并入新版合并
        // Python 组件，跳过不落盘。结果是 skipped 三态而非成功：
        // 总包里不计数、不报错（合并包另行安装）；单独导入时组件页
        // 凭 note 明确提示改下 Python 组件，不报「安装成功」误导
        // 用户以为扩展已装好，也不会生成已删除的组件行。
        if (ModuleDefinition.PYTHON_EXT.id.equals(moduleId)) {
            return InstallResult.skipped(moduleId,
                    "旧版 Python 扩展包已并入 Python 组件，无需单独安装；"
                            + "请下载 Python 组件（只需下载一次）");
        }
        String error = manifest.validate(null, abi, appVersionCode);
        if (error != null) return InstallResult.fail(moduleId, error);
        ModuleDefinition definition = ModuleDefinition.byId(moduleId);
        if (definition == null) return InstallResult.fail(moduleId, "未知组件：" + moduleId);
        // 清单必须含定义的关键文件：旧版只有运行时的 Python 分包
        // 在这里被明确拒收（保留已装合并组件），不装成半成品。
        String keyError = ModuleVerifier.keyFilesError(definition, manifest);
        if (keyError != null) return InstallResult.fail(moduleId, keyError);
        // 内容版本低于本版期望的旧包（镜像缓存/本地旧文件）：文件与
        // sha256 都对，装上却仍是旧内容，组件页会一直提示可更新、
        // 点更新无限循环。与缺 SONAME 旧包同口径在替换已装组件之前
        // 拒收、保留现有已装组件可用；下载路径据此绕镜像直连重下
        // （见 ModuleManager）。无 contentVersion 字段的旧包按 1 算。
        if (manifest.effectiveContentVersion() < definition.contentVersion) {
            return InstallResult.fail(moduleId,
                    "旧版组件包（内容版本 " + manifest.effectiveContentVersion()
                            + "，本版需要 " + definition.contentVersion
                            + "），已拒绝安装旧版组件包");
        }

        File staging = stagingDir(modulesRoot);
        try {
            // manifest 自身也落盘到安装目录，供状态查询与版本绑定读取。
            extractEntry(zip, MANIFEST_NAME, new File(staging, MANIFEST_NAME));
            for (ModuleManifest.ModuleFile file : manifest.files) {
                ZipEntry entry = zip.getEntry(file.name);
                if (entry == null) return InstallResult.fail(moduleId, "安装包里缺少文件：" + file.name);
                File target = new File(staging, file.name);
                assertInside(staging, target);
                extractEntry(zip, file.name, target);
                String verifyError = ModuleVerifier.verifyFile(target, file.size, file.sha256);
                if (verifyError != null) {
                    return InstallResult.fail(moduleId, file.name + "：" + verifyError);
                }
            }
            // SONAME 检查与运行时状态判定同口径，且必须在替换已装模块之前：
            // 旧包（镜像缓存/本地旧文件）文件与 sha256 都对，却会在装好后
            // 被判损坏，播放时才失败；拒收它并保留现有已装模块不动，
            // 下载路径据此自动换直连重下（见 ModuleManager）。
            String sonameError = ModuleVerifier.sonameError(moduleId, staging);
            if (sonameError != null) {
                return InstallResult.fail(moduleId,
                        sonameError + "，已拒绝安装旧版组件包");
            }
            // 多余文件不拒绝（向前兼容），但只安装清单列出的文件：其余条目不解压。
            // 原子换位（2026-12-30）：此前先 deleteRecursive 旧目录再 rename，
            // 合并 Python 上千文件删除要数秒，期间并发状态判定（取源把关/
            // 代理/预载/组件页刷新）看到缺文件即判 CORRUPT 弹窗，进程在
            // 窗口内被杀更留下半截目录永久损坏。现旧目录先整体改名备份、
            // 新目录改名就位、成功后才删备份；任一步失败恢复旧目录，
            // 已装可用组件不因重装失败/中断变损坏。跨文件系统 rename
            // 失败时复制到临时目录再走同一换位，不直接往目标目录里拷。
            File target = new File(modulesRoot, moduleId);
            File ready = new File(modulesRoot, ".ready-" + moduleId
                    + "-" + System.nanoTime());
            if (!staging.renameTo(ready)) {
                // staging 与 modulesRoot 同文件系统，正常不会走到这里；
                // 真失败就复制一份到 modulesRoot 下再换位。
                copyDir(staging, ready);
            }
            // 换位触摸 mtime：rename 保留目录旧 mtime（可能数月前），
            // 孤儿恢复的 60 秒活窗口判定会把正在换位的 .ready/.old
            // 当陈旧残留清掉/改回。改名前后都触摸到当前时刻，活
            // 中间态在窗口内受保护，进程真被杀后 61 秒再扫才回收。
            ready.setLastModified(System.currentTimeMillis());
            File backup = new File(modulesRoot, ".old-" + moduleId
                    + "-" + System.nanoTime());
            boolean hadOld = target.exists();
            if (hadOld && !target.renameTo(backup)) {
                deleteRecursive(ready);
                return InstallResult.fail(moduleId, "安装失败：无法替换现有组件目录");
            }
            if (hadOld) backup.setLastModified(System.currentTimeMillis());
            if (!ready.renameTo(target)) {
                // 新目录就位失败：恢复旧目录，不留空缺/半截。
                if (hadOld) {
                    backup.renameTo(target);
                    target.setLastModified(System.currentTimeMillis());
                }
                deleteRecursive(ready);
                return InstallResult.fail(moduleId, "安装失败：无法写入组件目录");
            }
            target.setLastModified(System.currentTimeMillis());
            if (hadOld) deleteRecursive(backup);
            // 合并 Python 装成功后立即退役旧扩展目录（改名待删，
            // 不等下次启动迁移才处理）：旧目录留着会占数十 MB 且
            // 容易被误判为仍需单独组件。改名失败不影响安装结果，
            // 下次启动迁移还会再试。
            if (ModuleDefinition.PYTHON.id.equals(moduleId)) {
                retireLegacyExtDir(modulesRoot);
            }
            return InstallResult.ok(moduleId);
        } catch (IOException e) {
            return InstallResult.fail(moduleId, "安装失败：" + message(e));
        } finally {
            deleteRecursive(staging);
        }
    }

    private static <T> T readJson(ZipFile zip, String name, Class<T> type) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) return null;
        try (InputStream in = zip.getInputStream(entry)) {
            byte[] bytes = in.readAllBytes();
            return GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), type);
        } catch (RuntimeException e) {
            throw new IOException("JSON 解析失败：" + message(e));
        }
    }

    private static void extractEntry(ZipFile zip, String name, File target) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry == null) throw new IOException("缺少条目：" + name);
        File parent = target.getParentFile();
        if (parent != null) parent.mkdirs();
        try (InputStream in = zip.getInputStream(entry);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(target))) {
            byte[] buffer = new byte[64 * 1024];
            int length;
            while ((length = in.read(buffer)) != -1) out.write(buffer, 0, length);
        }
    }

    /** 防 zip-slip：解压目标必须在暂存目录内。 */
    private static void assertInside(File dir, File target) throws IOException {
        String root = dir.getCanonicalPath();
        String path = target.getCanonicalPath();
        if (!path.startsWith(root + File.separator)) {
            throw new IOException("非法文件路径：" + target.getName());
        }
    }

    private static File stagingDir(File modulesRoot) {
        File staging = new File(new File(modulesRoot, ".staging"),
                "install-" + System.nanoTime());
        staging.mkdirs();
        return staging;
    }

    /**
     * 旧 Python 扩展目录改名为退役名（.old-python_ext-merged-*），
     * 孤儿恢复无条件删除（不套 60 秒活窗口：它不是换位备份，
     * 永不恢复）。目录不存在或改名失败静默返回，下次再试。
     */
    static void retireLegacyExtDir(File modulesRoot) {
        if (modulesRoot == null) return;
        File extDir = new File(modulesRoot, ModuleDefinition.PYTHON_EXT.id);
        if (!extDir.isDirectory()) return;
        File retired = new File(modulesRoot,
                ".old-" + ModuleDefinition.PYTHON_EXT.id + "-merged-"
                        + System.currentTimeMillis() + "-" + System.nanoTime());
        if (extDir.renameTo(retired)) {
            retired.setLastModified(System.currentTimeMillis());
        }
    }

    /** 是否旧扩展退役目录名（孤儿恢复无条件删、永不改名恢复）。 */
    static boolean isMergedRetiredDirName(String name) {
        return name != null && name.startsWith(
                ".old-" + ModuleDefinition.PYTHON_EXT.id + "-merged-");
    }

    static void deleteRecursive(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) deleteRecursive(child);
            }
        }
        file.delete();
    }

    private static void copyDir(File source, File target) throws IOException {
        if (source.isDirectory()) {
            target.mkdirs();
            File[] children = source.listFiles();
            if (children != null) {
                for (File child : children) copyDir(child, new File(target, child.getName()));
            }
            return;
        }
        Files.copy(source.toPath(), target.toPath());
    }

    private static String message(Throwable e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
