package com.github.maoyingshi.osc.tv.module;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.text.TextUtils;

import com.github.catvod.net.OkHttp;
import com.github.maoyingshi.osc.tv.BuildConfig;
import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import okhttp3.Response;

/**
 * 模块管理器：UI 与各功能模块之间的唯一门面。
 *
 * <p>存放：应用私有目录 {@code getDir("modules")/<id>/}（禁止外部存储，见评审威胁模型）。
 * 安装状态以该目录下的 manifest.json 为准；版本绑定以 manifest 的 appVersionCode 范围为准，
 * App 升级后旧模块判为 {@link ModuleStatus#OUTDATED}，首次使用时重新下载。
 * 加载：{@link #ensureLoaded} 按 {@link ModuleDefinition#loadOrder} 用 {@code System.load(绝对路径)}
 * 预载；加载失败记 loadError 并返回 false，绝不抛到调用方（回落逻辑在调用处）。
 * 下载：见 {@link ModuleDownloader}（走 GitHub 代理 + 断点续传 + 同一 URL 失败重试 +
 * 代理源轮询、轮完回退直连 + 进度与阶段回调）。
 * 本类所有方法（除特别注明）都可能做文件 IO / 网络，调用方保证在工作线程执行。
 */
public final class ModuleManager {

    private static final String REPO = "catvods/maoyingshi";
    private static final String RELEASES_API =
            "https://api.github.com/repos/" + REPO + "/releases?per_page=1";
    private static final String MODULES_DIR = "modules";
    private static final String DOWNLOADS_DIR = ".downloads";
    private static final String MANIFEST_NAME = "manifest.json";

    private static volatile ModuleManager instance;

    private final Context appContext;
    private final Set<String> loaded = new HashSet<>();
    /** 本进程内曾经 System.load 成功过的模块：.so 无法卸载，关/删后靠入口把关
     *  阻止新使用；模块页据此提示「下次进入生效」，不假装已卸载。 */
    private final Set<String> everLoaded = new HashSet<>();
    private final Map<String, Throwable> loadErrors = new HashMap<>();

    /** 下载回调（调用线程即工作线程，UI 侧自行 post 到主线程）。 */
    public interface DownloadCallback {
        void onProgress(long done, long total);

        /** 当前下载阶段（代理 host / 直连、第几次尝试）：默认不关心，可不实现。 */
        default void onStage(ModuleProgress.Stage stage) {
        }

        /** downloadError 非空表示下载失败（此时 results 为空）；否则看每个模块的安装结果。 */
        void onFinished(List<ModuleInstaller.InstallResult> results, String downloadError);
    }

    public static ModuleManager getInstance(Context context) {
        ModuleManager local = instance;
        if (local == null) {
            synchronized (ModuleManager.class) {
                local = instance;
                if (local == null) {
                    instance = local = new ModuleManager(realApplicationContext(context));
                }
            }
        }
        return local;
    }

    private ModuleManager(Context appContext) {
        this.appContext = appContext;
        // Python 2026-12-30 晚用户改定：运行时与扩展合并成一个
        // 可选组件。旧分离目录先同步迁移（只是改名 + 合并清单，
        // 不搬文件内容），完好的不用重下；迁移不了的按四态带
        // 原因引导只重下这一个合并包。换位残留孤儿恢复后台做。
        try {
            // 目标缺失的换位备份同步改名恢复（只是 rename，构造
            // 时做完）：进程在换位窗口被杀后立即重开时，异步恢复
            // 还没跑、60 秒活窗口又会跳过新备份，状态判定虽认
            // 备份为已安装、文件却不在目标目录，加载必失败。
            recoverMissingTargetsSync();
        } catch (Throwable ignored) {
            // 恢复失败不阻塞：异步扫描与状态判定兜底。
        }
        try {
            migrateLegacyPythonExt();
        } catch (Throwable ignored) {
            // 迁移失败不阻塞：状态判定会给出带原因的重下引导。
        }
        try {
            cleanupLegacyPythonExtOnce();
        } catch (Throwable ignored) {
            // 清理失败下次启动再试（完成标记未置时）。
        }
        Thread thread = new Thread(() -> {
            try {
                recoverOrphanBackups();
                // 61 秒后同进程再扫一遍：启动时不足 60 秒的残留
                // 被活窗口跳过，此前要等下次启动才回收，应用长
                // 时间不重启就一直占盘/挡恢复。61 秒后它们已过
                // 窗口，本进程内即可回收/恢复。
                Thread.sleep(61_000L);
                recoverOrphanBackups();
            } catch (Throwable ignored) {
                // 恢复失败下次启动再试，不影响任何功能。
            }
        }, "module-orphan-recovery");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * 构造时同步恢复：.old-<id>-* 备份在而目标目录缺失时改名回
     * 目标（同 id 多份备份取最新一份）。退役的旧扩展目录
     * （.old-python_ext-merged-*）与未知 id 永不恢复。只是改名，
     * 不递归删，构造时同步做不卡启动；其余残留清理走异步扫描。
     */
    private void recoverMissingTargetsSync() {
        File root = modulesRoot();
        File[] entries = root.listFiles();
        if (entries == null) return;
        Map<String, File> newestBackup = new HashMap<>();
        for (File entry : entries) {
            String name = entry.getName();
            if (!entry.isDirectory() || !name.startsWith(".old-")
                    || ModuleInstaller.isMergedRetiredDirName(name)) {
                continue;
            }
            String rest = name.substring(".old-".length());
            int dash = rest.lastIndexOf('-');
            String moduleId = dash > 0 ? rest.substring(0, dash) : rest;
            if (ModuleDefinition.byId(moduleId) == null) continue;
            File previous = newestBackup.get(moduleId);
            if (previous == null
                    || entry.lastModified() > previous.lastModified()) {
                newestBackup.put(moduleId, entry);
            }
        }
        for (Map.Entry<String, File> item : newestBackup.entrySet()) {
            File target = moduleDir(item.getKey());
            if (!target.exists() && item.getValue().renameTo(target)) {
                target.setLastModified(System.currentTimeMillis());
            }
        }
    }

    /**
     * 旧 Python 扩展残留一次性清理：旧下载 zip（.downloads 里
     * module-python_ext-*.zip，合并后永不再用）与旧开关键
     * module_enabled_python_ext。完成标记置位后不再扫；旧扩展
     * 目录本身由迁移/安装退役处理，不在这里递归删。
     */
    private void cleanupLegacyPythonExtOnce() {
        SharedPreferences prefs = modulePrefs();
        if (prefs.getBoolean("legacy_python_ext_cleanup_v1", false)) return;
        File downloads = new File(modulesRoot(), DOWNLOADS_DIR);
        File[] files = downloads.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isFile() && isLegacyExtDownloadZipName(file.getName())) {
                    file.delete();
                }
            }
        }
        prefs.edit()
                .remove("module_enabled_" + ModuleDefinition.PYTHON_EXT.id)
                .putBoolean("legacy_python_ext_cleanup_v1", true)
                .apply();
    }

    /** 旧扩展下载 zip 名（含 tag 前缀的落盘名也认）。 */
    static boolean isLegacyExtDownloadZipName(String name) {
        return name != null && name.contains("module-python_ext-")
                && name.endsWith(".zip");
    }

    /**
     * 安装原子换位中途进程被杀的恢复：.old-<id>-* 备份还在而目标
     * 目录缺失时改回目标（旧组件恢复可用）；目标已就位时备份是
     * 待删残留，直接清掉。.ready-* 同理清掉（未就位的新目录不算装好）。
     */
    private void recoverOrphanBackups() {
        File root = modulesRoot();
        File[] entries = root.listFiles();
        if (entries == null) return;
        for (File entry : entries) {
            String name = entry.getName();
            // 旧扩展退役目录无条件删：它不是换位备份、永不恢复，
            // 不套 60 秒活窗口（套了要等下次启动才删，白占盘）。
            if (ModuleInstaller.isMergedRetiredDirName(name)) {
                ModuleInstaller.deleteRecursive(entry);
                continue;
            }
            // 只处理 60 秒前的残留：另一个进程正在安装时 .ready/.old
            // 是活的换位中间态，不能当孤儿清掉/改回。换位时已触摸
            // mtime（ModuleInstaller），活中间态必在窗口内。
            if (System.currentTimeMillis() - entry.lastModified() < 60_000L) {
                continue;
            }
            if (name.startsWith(".ready-")) {
                ModuleInstaller.deleteRecursive(entry);
            } else if (name.startsWith(".old-")) {
                String rest = name.substring(".old-".length());
                int dash = rest.lastIndexOf('-');
                String moduleId = dash > 0 ? rest.substring(0, dash) : rest;
                // 已删除组件（如旧 python_ext）的退役目录只删不恢复，
                // 不能改名回 modules/ 把旧行复活。
                if (ModuleDefinition.byId(moduleId) == null) {
                    ModuleInstaller.deleteRecursive(entry);
                    continue;
                }
                File target = moduleDir(moduleId);
                if (!target.exists() && entry.renameTo(target)) {
                    continue;
                }
                // 目标已就位但没有清单（半截新目录）、备份完好时，
                // 恢复备份而不是把完好副本删掉。
                if (target.exists()
                        && !new File(target, "manifest.json").isFile()
                        && new File(entry, "manifest.json").isFile()) {
                    ModuleInstaller.deleteRecursive(target);
                    if (entry.renameTo(target)) continue;
                }
                ModuleInstaller.deleteRecursive(entry);
            }
        }
    }

    /**
     * 旧分离组件迁移（2026-12-30 晚合并）：手机里同时有完好的旧
     * Python 运行时目录与旧 Python 扩展目录时，把扩展的
     * site-packages 整棵改名并入 Python 目录、合并两份清单，
     * 直接变成合并组件，不用重下。只有其中一个、或任一清单
     * 不可信时不硬凑：旧扩展目录留着不理（不报损坏、不连弹），
     * 状态判定按合并口径给出带原因的「只重下这一个合并包」引导；
     * 合并包装好后旧扩展目录改名待孤儿恢复清理。
     * 只做改名与清单读写，不搬文件内容，构造时同步执行。
     */
    private void migrateLegacyPythonExt() {
        File extDir = moduleDir(ModuleDefinition.PYTHON_EXT.id);
        if (!extDir.isDirectory()) return;
        ModuleManifest pythonManifest = installedManifest(ModuleDefinition.PYTHON.id);
        if (pythonManifest != null
                && ModuleVerifier.keyFilesError(ModuleDefinition.PYTHON, pythonManifest) == null) {
            // 已是合并组件：旧扩展目录是残留，改名交给孤儿恢复删。
            retireLegacyExtDir(extDir);
            return;
        }
        ModuleManifest extManifest = installedManifest(ModuleDefinition.PYTHON_EXT.id);
        File pythonDir = moduleDir(ModuleDefinition.PYTHON.id);
        File extPackages = new File(extDir, "site-packages");
        File pythonPackages = new File(pythonDir, "site-packages");
        if (pythonManifest == null || extManifest == null
                || pythonManifest.files == null || extManifest.files == null
                || pythonManifest.abi == null
                || !pythonManifest.abi.equals(extManifest.abi)
                || pythonManifest.appVersionCodeMin != extManifest.appVersionCodeMin
                || pythonManifest.appVersionCodeMax != extManifest.appVersionCodeMax) {
            return;
        }
        // 迁移续做判定：上次迁移在「site-packages 已改名并入、
        // 清单还没合并」时被杀/失败，pythonPackages 已存在而旧
        // 扩展目录里已无 site-packages。此前见 pythonPackages
        // 存在就放弃，合并组件永久缺清单项判损坏、只能重下；
        // 现识别这一中间态续做清单合并。两边都有 site-packages
        // 时不硬凑（不知哪棵可信），除非 python 侧只是空壳。
        if (extPackages.isDirectory() && pythonPackages.exists()
                && isEmptyDir(pythonPackages)) {
            ModuleInstaller.deleteRecursive(pythonPackages);
        }
        boolean needMove = extPackages.isDirectory() && !pythonPackages.exists();
        boolean alreadyMoved = !extPackages.exists() && pythonPackages.isDirectory();
        if (!needMove && !alreadyMoved) return;
        if (needMove && !extPackages.renameTo(pythonPackages)) return;
        try {
            List<ModuleManifest.ModuleFile> merged =
                    new ArrayList<>(pythonManifest.files);
            Set<String> seen = new HashSet<>();
            for (ModuleManifest.ModuleFile file : merged) {
                if (file != null && file.name != null) seen.add(file.name);
            }
            for (ModuleManifest.ModuleFile file : extManifest.files) {
                if (file != null && file.name != null && seen.add(file.name)) {
                    merged.add(file);
                }
            }
            pythonManifest.files = merged;
            File manifestFile = new File(pythonDir, MANIFEST_NAME);
            // tmp 唯一名：固定 .tmp 名在上次迁移中断留残留、或
            // 两进程同时迁移时会互相覆盖/改名到半截内容。唯一名
            // 各写各的，改名就位仍是原子替换；成功后顺手清旧残留。
            File tmp = new File(pythonDir, MANIFEST_NAME + ".tmp-"
                    + System.nanoTime() + "-" + Thread.currentThread().getId());
            java.nio.file.Files.write(tmp.toPath(),
                    new Gson().toJson(pythonManifest)
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            if (!tmp.renameTo(manifestFile)) {
                tmp.delete();
                throw new IOException("manifest rename failed");
            }
            File[] leftovers = pythonDir.listFiles((dir, name) ->
                    name.startsWith(MANIFEST_NAME + ".tmp"));
            if (leftovers != null) {
                for (File leftover : leftovers) leftover.delete();
            }
        } catch (Exception e) {
            // 回滚：本次刚改名并入的 site-packages 改回旧扩展
            // 目录，两边都不破坏；续做态（上次已并入）不回滚，
            // 留中间态下次启动继续续做，不把已并入的树搬回去
            // 又搬回来。跨进程文件锁暂缓（见交接说明），唯一
            // tmp 名先防清单互踩。
            if (needMove) pythonPackages.renameTo(extPackages);
            return;
        }
        retireLegacyExtDir(extDir);
    }

    /** 旧扩展目录改名为退役名，孤儿恢复无条件删除（不在主线程
     *  递归删上千文件）；与安装成功后退役共用同一实现。 */
    private void retireLegacyExtDir(File extDir) {
        ModuleInstaller.retireLegacyExtDir(modulesRoot());
    }

    /**
     * 解开 ContextWrapper 取真实 Application：隔离预载进程的
     * OriginStorageContext 把 getDir/getSharedPreferences 重定向到租约目录，
     * 且其 getApplicationContext() 返回自身——若拿它建管理器，模块目录会指到
     * 租约里，已装模块全判未安装。模块是真实安装目录的事，任何进程都一样。
     */
    private static Context realApplicationContext(Context context) {
        Context base = context;
        while (base instanceof ContextWrapper) {
            Context next = ((ContextWrapper) base).getBaseContext();
            if (next == null || next == base) break;
            base = next;
        }
        Context app = base.getApplicationContext();
        return app != null ? app : base;
    }

    // ---------- 目录与状态 ----------

    public File modulesRoot() {
        return appContext.getDir(MODULES_DIR, Context.MODE_PRIVATE);
    }

    public File moduleDir(String moduleId) {
        return new File(modulesRoot(), moduleId);
    }

    /** 模块目录内某文件的绝对路径（供 MPVLib 等按绝对路径 System.load）。 */
    public File moduleFile(String moduleId, String name) {
        return new File(moduleDir(moduleId), name);
    }

    /**
     * 当前进程/安装包 ABI，不是设备 ABI：arm64 设备装 32 位包时进程是
     * armeabi-v7a，模块 .so 必须与进程同 ABI 才能 System.load。旧实现取
     * Build.SUPPORTED_ABIS[0]（设备首选），32 位包会把 11 个模块全下成
     * arm64 包，且 manifest 校验拿同一个错误 ABI 比对、照样通过，直到加载
     * 才失败。优先 APK flavor（打包时定的 abiFilters），其次
     * nativeLibraryDir 的 lib 子目录，再按进程位数过滤设备 ABI 列表。
     * 下载选包、manifest 校验、已装状态判定共用此口径：此前下错 ABI 的
     * 已装模块会被判 CORRUPT，提示重新下载正确的包。
     */
    public String abi() {
        String nativeLibDir = null;
        try {
            nativeLibDir = appContext.getApplicationInfo().nativeLibraryDir;
        } catch (Exception ignored) {
            // 取不到就走 flavor / 设备列表回退。
        }
        return resolveAbi(BuildConfig.FLAVOR_abi, nativeLibDir,
                android.os.Process.is64Bit(), Build.SUPPORTED_ABIS);
    }

    static String resolveAbi(String flavorAbi, String nativeLibDir, boolean process64Bit,
                             String[] supportedAbis) {
        String flavor = normalizeAbi(flavorAbi);
        if (isModuleAbi(flavor)) return flavor;
        String fromDir = abiFromNativeLibDir(nativeLibDir);
        if (isModuleAbi(fromDir)) return fromDir;
        if (supportedAbis != null) {
            for (String abi : supportedAbis) {
                String normalized = normalizeAbi(abi);
                if (!isModuleAbi(normalized)) continue;
                boolean abi64 = "arm64-v8a".equals(normalized);
                if (abi64 == process64Bit) return normalized;
            }
            for (String abi : supportedAbis) {
                String normalized = normalizeAbi(abi);
                if (isModuleAbi(normalized)) return normalized;
            }
        }
        return process64Bit ? "arm64-v8a" : "armeabi-v7a";
    }

    private static boolean isModuleAbi(String abi) {
        return "arm64-v8a".equals(abi) || "armeabi-v7a".equals(abi);
    }

    private static String normalizeAbi(String abi) {
        if (abi == null) return "";
        String normalized = abi.trim().toLowerCase(java.util.Locale.ROOT).replace('_', '-');
        if ("arm64".equals(normalized) || "aarch64".equals(normalized)) return "arm64-v8a";
        if ("armeabi".equals(normalized) || "armv7".equals(normalized)
                || "armv7-a".equals(normalized) || "arm".equals(normalized)) {
            return "armeabi-v7a";
        }
        return normalized;
    }

    /** nativeLibraryDir 形如 .../lib/arm64 或 .../lib/arm（安装包选定的 ABI）。 */
    private static String abiFromNativeLibDir(String nativeLibDir) {
        if (nativeLibDir == null || nativeLibDir.isEmpty()) return "";
        String dir = nativeLibDir.replace('\\', '/');
        int slash = dir.lastIndexOf('/');
        String leaf = slash >= 0 ? dir.substring(slash + 1) : dir;
        return normalizeAbi(leaf);
    }

    public int appVersionCode() {
        try {
            PackageInfo info = appContext.getPackageManager()
                    .getPackageInfo(appContext.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return (int) info.getLongVersionCode();
            }
            return info.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return 0;
        }
    }

    /** 读已安装模块的 manifest；未安装/读不出返回 null。 */
    public ModuleManifest installedManifest(String moduleId) {
        File manifestFile = new File(moduleDir(moduleId), MANIFEST_NAME);
        if (!manifestFile.isFile()) return null;
        try {
            String json = new String(java.nio.file.Files.readAllBytes(manifestFile.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8);
            return ModuleManifest.parse(json);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 安装换位进行中的备份目录（.old-<id>-*）：原子换位把旧目录改名
     * 备份、新目录改名就位之间有短暂窗口目标目录不存在，此刻并发的
     * 状态判定（取源把关/代理/组件页）若按「目录不存在」判未安装或
     * 按半截判损坏，就会弹假提示——「装好又弹已损坏」的一条确证
     * 机制。窗口内以备份目录为准：备份在 = 旧组件仍可用。
     */
    private File swapBackupDir(String moduleId) {
        File[] entries = modulesRoot().listFiles();
        if (entries == null) return null;
        String prefix = ".old-" + moduleId + "-";
        for (File entry : entries) {
            if (entry.isDirectory() && entry.getName().startsWith(prefix)) {
                return entry;
            }
        }
        return null;
    }

    /** 目录是否为空残留（无任何文件）：删除中断/旧版清理留下的空壳
     *  不是损坏，按未安装处理，不弹「已损坏」误导重下。 */
    private static boolean isEmptyDir(File dir) {
        if (dir == null || !dir.isDirectory()) return false;
        File[] children = dir.listFiles();
        if (children == null) return false;
        for (File child : children) {
            if (child.isFile()) return false;
            if (!isEmptyDir(child)) return false;
        }
        return true;
    }

    public ModuleStatus getStatus(String moduleId) {
        ModuleManifest manifest = installedManifest(moduleId);
        if (manifest == null) {
            File dir = moduleDir(moduleId);
            if (!dir.exists()) {
                // 换位窗口：旧目录在备份里、新目录还没就位，不是未安装。
                return swapBackupDir(moduleId) != null
                        ? ModuleStatus.INSTALLED : ModuleStatus.NOT_INSTALLED;
            }
            return isEmptyDir(dir)
                    ? ModuleStatus.NOT_INSTALLED : ModuleStatus.CORRUPT;
        }
        // 判定顺序与 chaquo 侧 PythonExt.state() 逐项一致：版本范围有效
        // 且 App 版本超出范围先判过期（重新下载即可）；范围本身无效、
        // ABI/清单/文件问题判损坏。此前范围无效（min/max=0）也会被
        // version>max 误判过期，与 PythonExt 的损坏判定不一致。
        if (manifest.appVersionCodeMin > 0
                && manifest.appVersionCodeMax >= manifest.appVersionCodeMin
                && (appVersionCode() < manifest.appVersionCodeMin
                || appVersionCode() > manifest.appVersionCodeMax)) {
            return ModuleStatus.OUTDATED;
        }
        String error = manifest.validate(moduleId, abi(), appVersionCode());
        if (error != null) return ModuleStatus.CORRUPT;
        ModuleDefinition definition = ModuleDefinition.byId(moduleId);
        if (definition != null
                && ModuleVerifier.keyFilesError(definition, manifest) != null) {
            return ModuleStatus.CORRUPT;
        }
        String quick = manifest.files != null && manifest.files.size() > 64
                && definition != null
                ? ModuleVerifier.quickCheckKeyFiles(definition, moduleDir(moduleId), manifest)
                : ModuleVerifier.quickCheckFiles(moduleDir(moduleId), manifest);
        if (quick != null) return ModuleStatus.CORRUPT;
        // 旧 Python/DOVI 包关键库缺 DT_SONAME：文件齐全、
        // 大小校验也过，但预载后依赖方按名字找不到它，.py 源播放时
        // 才报 dlopen failed / 网络失败。判损坏走重新下载；安装路径
        // 用同一检查拒收旧包（ModuleVerifier.sonameError）。
        if (ModuleVerifier.sonameError(moduleId, moduleDir(moduleId)) != null) {
            return ModuleStatus.CORRUPT;
        }
        return ModuleStatus.INSTALLED;
    }

    public boolean isInstalled(String moduleId) {
        return getStatus(moduleId) == ModuleStatus.INSTALLED;
    }

    /**
     * 已装组件是否有新版内容可更新：完好安装（INSTALLED）但已装清单
     * 的内容版本低于本版期望（ModuleDefinition.contentVersion）。
     * 旧组件照常可用、不判过期/损坏，只在组件页提示一键更新；
     * 未安装/损坏/过期走原有下载/重新下载，不叠加更新提示。
     * 无 contentVersion 字段的旧已装包按 1 算，只有内容真换代的
     * 组件（期望 >1）才提示，其余不误报。
     */
    public boolean hasContentUpdate(String moduleId) {
        ModuleDefinition definition = ModuleDefinition.byId(moduleId);
        if (definition == null || definition.contentVersion <= 1) return false;
        if (getStatus(moduleId) != ModuleStatus.INSTALLED) return false;
        ModuleManifest manifest = installedManifest(moduleId);
        return manifest != null
                && manifest.effectiveContentVersion() < definition.contentVersion;
    }

    /**
     * 损坏/过期的具体原因（完好或未安装返回 null）：此前弹窗只说
     * 「组件已损坏」，用户与排查都不知道是旧包缺 SONAME、文件缺失
     * 还是 ABI 不符。判定顺序与 getStatus 一致。
     */
    public String statusReason(String moduleId) {
        ModuleManifest manifest = installedManifest(moduleId);
        if (manifest == null) {
            File dir = moduleDir(moduleId);
            // 与 getStatus 同口径：未安装/空残留/换位窗口不是损坏，无原因。
            if (!dir.exists() || isEmptyDir(dir)) return null;
            return "组件清单缺失或读不出（目录里有文件但没有 manifest.json）";
        }
        if (manifest.appVersionCodeMin > 0
                && manifest.appVersionCodeMax >= manifest.appVersionCodeMin
                && (appVersionCode() < manifest.appVersionCodeMin
                || appVersionCode() > manifest.appVersionCodeMax)) {
            return "组件仅适用于 App 版本 " + manifest.appVersionCodeMin
                    + "–" + manifest.appVersionCodeMax
                    + "，当前为 " + appVersionCode();
        }
        String error = manifest.validate(moduleId, abi(), appVersionCode());
        if (error != null) return error;
        ModuleDefinition definition = ModuleDefinition.byId(moduleId);
        if (definition != null) {
            String keyError = ModuleVerifier.keyFilesError(definition, manifest);
            if (keyError != null) return keyError;
        }
        // 本方法会被弹窗在主线程调用：合并 Python 清单上千文件只查
        // 关键文件（与 getStatus 同口径），不再整段跳过返回 null——
        // 那正是「已损坏」弹窗没有原因行的来源之一。
        String quick = manifest.files != null && manifest.files.size() > 64
                && definition != null
                ? ModuleVerifier.quickCheckKeyFiles(definition, moduleDir(moduleId), manifest)
                : ModuleVerifier.quickCheckFiles(moduleDir(moduleId), manifest);
        if (quick != null) return quick;
        return ModuleVerifier.sonameError(moduleId, moduleDir(moduleId));
    }

    /**
     * 模块当前为何不可用；可用返回 null。区分未安装/已关闭/已损坏/已过期：
     * 损坏与过期优先于开关（先重新下载，关着也一样），只有完好安装被关掉
     * 才报 DISABLED（提示去开启，不误导用户重复下载）。
     */
    public ModuleUnavailableException.State unavailableState(ModuleDefinition definition) {
        if (definition == null) return ModuleUnavailableException.State.NOT_INSTALLED;
        ModuleStatus status = getStatus(definition.id);
        return switch (status) {
            case NOT_INSTALLED -> ModuleUnavailableException.State.NOT_INSTALLED;
            case CORRUPT -> ModuleUnavailableException.State.CORRUPT;
            case OUTDATED -> ModuleUnavailableException.State.OUTDATED;
            case INSTALLED -> isEnabled(definition.id)
                    ? null : ModuleUnavailableException.State.DISABLED;
        };
    }

    public boolean isUsable(ModuleDefinition definition) {
        return unavailableState(definition) == null;
    }

    /**
     * 功能入口把关：不可用时按状态抛 {@link ModuleUnavailableException}
     * （未安装/已关闭/已损坏/已过期文案各异），调用方把异常原样浮到 UI，
     * 或经 ModulePrompt 弹可点击直达模块页的对话框，不静默失败。
     * 运行中关/删模块后每次入口调用都重新判定，立即回到提示态。
     */
    public static void requireInstalled(Context context, ModuleDefinition definition) {
        ModuleManager manager = getInstance(context);
        ModuleUnavailableException.State state = manager.unavailableState(definition);
        if (state != null) {
            // 损坏/过期把具体原因带进异常：弹窗、toast、错误页同一口径，
            // 不再出现只有「已损坏」四个字、无从判断重下是否有用的提示。
            String reason = (state == ModuleUnavailableException.State.CORRUPT
                    || state == ModuleUnavailableException.State.OUTDATED)
                    ? manager.statusReason(definition.id) : null;
            throw new ModuleUnavailableException(definition, state, reason, null);
        }
    }

    /**
     * 模块启用开关（默认开），存在 SharedPreferences，键 {@code module_enabled_<id>}。
     * 关 = 当作未安装处理（内核选择、设置入口不再把它当可用项），文件保留在磁盘上，
     * 再打开不用重新下载，直接恢复可用。未知 id 一律当作启用，不拦旧逻辑。
     * fork 注：开关覆盖模块页列出的全部 11 个模块（mpv、vlc、sherpa、dovi、
     * ijk、lut、thunder、fonts、python、node、nextlib）；旧 python_ext 开关键
     * 不再对应任何组件，备份恢复带回来也不会复活已删除的行。
     */
    public boolean isEnabled(String moduleId) {
        if (ModuleDefinition.byId(moduleId) == null) return true;
        return modulePrefs().getBoolean("module_enabled_" + moduleId, true);
    }

    public void setEnabled(String moduleId, boolean enabled) {
        if (ModuleDefinition.byId(moduleId) == null) return;
        modulePrefs().edit().putBoolean("module_enabled_" + moduleId, enabled).apply();
    }

    /**
     * 开关读真实默认 SharedPreferences，不走 Prefers：Prefers 读 Init.context()，
     * 隔离预载进程里那是租约目录的空表，关掉的 Python 会被读成默认开、预载
     * 照样执行。appContext 已在 getInstance 时解开 wrapper 取真实 Application，
     * 与 PythonExt.isEnabled 同口径（默认 prefs 名 = 包名 + _preferences）。
     */
    private SharedPreferences modulePrefs() {
        return appContext.getSharedPreferences(
                appContext.getPackageName() + "_preferences", Context.MODE_PRIVATE);
    }

    /** 已安装模块占用的字节数（未安装返回 0；递归统计，Python 扩展是整棵目录树）。 */
    public long installedSizeBytes(String moduleId) {
        return directorySize(moduleDir(moduleId));
    }

    private static long directorySize(File dir) {
        if (dir == null || !dir.isDirectory()) return 0L;
        long size = 0L;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                size += file.isDirectory() ? directorySize(file) : file.length();
            }
        }
        return size;
    }

    /** 上次 ensureLoaded 失败的原因（供管理页展示“损坏/加载失败”）。 */
    public synchronized Throwable getLoadError(String moduleId) {
        return loadErrors.get(moduleId);
    }

    // ---------- 加载 ----------

    /**
     * 确保模块已预载：已安装且校验通过时按 loadOrder 逐个 System.load。
     * 同一模块只载一次；失败返回 false（不抛异常，调用方走回落）。
     */
    public boolean ensureLoaded(ModuleDefinition definition) {
        if (definition == null) return false;
        // 状态优先于已加载缓存：运行中关/删/损坏/过期后，即使 .so 还在本进程
        // 内存里（无法卸载），新入口一律判不可用，立即回提示/回落；当前正在
        // 进行的播放/任务不受影响，下次进入按新状态走。此前只查开关就查
        // loaded 缓存，删模块/文件损坏后仍返回 true 继续用。
        // 本方法消费方都是原生库模块（文件数 ≤10），quickCheck 成本可忽略；
        // 合并 Python 上千文件不走这里全量加载（预载由 chaquo 侧处理）。
        if (unavailableState(definition) != null) return false;
        synchronized (this) {
            if (loaded.contains(definition.id)) return true;
        }
        File dir = moduleDir(definition.id);
        for (String name : definition.loadOrder) {
            File file = new File(dir, name);
            if (!file.isFile()) {
                recordError(definition.id, new IOException("组件文件缺失：" + name));
                return false;
            }
            try {
                System.load(file.getAbsolutePath());
            } catch (Throwable error) {
                recordError(definition.id, error);
                return false;
            }
        }
        synchronized (this) {
            loaded.add(definition.id);
            everLoaded.add(definition.id);
        }
        return true;
    }

    /** 记录非原生库模块已在本进程生效（如标题字体已注册进 Flutter 引擎，
     *  同样无法注销），供模块页关/删时提示下次进入生效。 */
    public synchronized void markLoadedInProcess(String moduleId) {
        everLoaded.add(moduleId);
    }

    /** 本进程内是否曾载入过该模块的原生库（关/删后仍为 true：.so 无法卸载）。 */
    public synchronized boolean wasLoadedInProcess(String moduleId) {
        return everLoaded.contains(moduleId);
    }

    private synchronized void recordError(String moduleId, Throwable error) {
        loadErrors.put(moduleId, error);
    }

    // ---------- 安装 / 删除 ----------

    /** 安装一个已下载/已导入的 zip（分包或总包），返回每个模块的结果。
     *  合并 Python 装成功后旧扩展目录已在安装器内立即退役；
     *  装好的组件重置提示记忆（shownOnce/去重），之后再坏重新提示。 */
    public List<ModuleInstaller.InstallResult> installZip(File zipFile) {
        List<ModuleInstaller.InstallResult> results = ModuleInstaller.installZip(
                zipFile, modulesRoot(), abi(), appVersionCode());
        boolean pythonInstalled = false;
        for (ModuleInstaller.InstallResult result : results) {
            if (result.success && result.moduleId != null) {
                ModulePrompt.onModuleRepaired(result.moduleId);
                if (ModuleDefinition.PYTHON.id.equals(result.moduleId)) {
                    pythonInstalled = true;
                }
            }
        }
        if (pythonInstalled) {
            // 退役的旧扩展目录后台立即删（上千文件不挡安装完成
            // 回调）：孤儿恢复的无条件删除是兜底，不必等下次启动。
            Thread cleanup = new Thread(() -> {
                File[] entries = modulesRoot().listFiles();
                if (entries == null) return;
                for (File entry : entries) {
                    if (ModuleInstaller.isMergedRetiredDirName(entry.getName())) {
                        ModuleInstaller.deleteRecursive(entry);
                    }
                }
            }, "module-legacy-ext-cleanup");
            cleanup.setDaemon(true);
            cleanup.start();
        }
        return results;
    }

    /**
     * 删除模块（目录整体删；已加载的 .so 在进程内无法卸载，下次
     * 启动即不再加载）。取与安装同一把 per-module 锁：删除与
     * 同组件安装/导入并发时串行，不会删到一半新目录就位又被
     * 递归删掉，也不会在换位窗口把备份当目标删。不同组件互不
     * 阻塞。跨进程文件锁暂缓（见交接说明）。
     */
    public boolean deleteModule(String moduleId) {
        synchronized (ModuleInstaller.lockFor(moduleId)) {
            synchronized (this) {
                loaded.remove(moduleId);
                loadErrors.remove(moduleId);
            }
            File dir = moduleDir(moduleId);
            if (!dir.exists()) return true;
            ModuleInstaller.deleteRecursive(dir);
            return !dir.exists();
        }
    }

    // ---------- 在线下载 ----------

    /** 当前 Wi-Fi 是否可用：下载前由 UI 判断，移动网络下先弹确认（评审下载体验）。 */
    public boolean isWifi() {
        try {
            ConnectivityManager manager = (ConnectivityManager)
                    appContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager == null) return false;
            NetworkCapabilities capabilities =
                    manager.getNetworkCapabilities(manager.getActiveNetwork());
            return capabilities != null
                    && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Exception e) {
            return false;
        }
    }

    /** 本版 App 对应的 release tag：CI 打包时由 WEBHTV_RELEASE_TAG 写入 BuildConfig。 */
    public String releaseTag() {
        String tag = BuildConfig.BUILD_TAG;
        if (!TextUtils.isEmpty(tag)) return tag;
        return fetchLatestReleaseTag();
    }

    /** 模块分包的下载地址（GitHub release 附件）。 */
    public String zipUrl(ModuleDefinition definition, String tag) {
        return "https://github.com/" + REPO + "/releases/download/" + tag + "/"
                + definition.zipName(abi(), appVersionCode());
    }

    /** 总包的下载地址（一次下全 11 个模块）。 */
    public String totalBundleUrl(String tag) {
        return "https://github.com/" + REPO + "/releases/download/" + tag + "/"
                + ModuleDefinition.totalBundleName(abi(), appVersionCode());
    }

    /**
     * 下载并安装一个模块的分包（同步，调用方在工作线程执行；断点续传、失败重试、
     * 代理源轮询、进度与阶段回调见 ModuleDownloader；下载成功后临时 zip 删除）。
     */
    public void downloadAndInstall(ModuleDefinition definition,
                                   ModuleProgress.CancellationToken cancel,
                                   DownloadCallback callback) {
        String tag = releaseTag();
        if (TextUtils.isEmpty(tag)) {
            callback.onFinished(new ArrayList<>(), "无法确定当前版本，请检查网络后重试");
            return;
        }
        File downloads = new File(modulesRoot(), DOWNLOADS_DIR);
        downloads.mkdirs();
        File target = new File(downloads, tag + "-" + definition.zipName(abi(), appVersionCode()));
        // 上次这个 tag 的分包已被拒收为缺 SONAME 旧包（镜像缓存喂
        // 回同名旧包）：这次直接绕镜像直连，不再先下一次旧包白费
        // 一倍流量。直连装好后清除记忆。
        boolean directFirst = staleDirectRemembered(definition.id, tag);
        String error = directFirst
                ? ModuleDownloader.downloadWithFallback(
                        zipUrl(definition, tag) + "?repair=" + tag + "-" + System.nanoTime(), null, target,
                        listenerFor(callback), cancel, null)
                : ModuleDownloader.download(zipUrl(definition, tag), target,
                        listenerFor(callback), cancel);
        if (error != null) {
            callback.onFinished(new ArrayList<>(), error);
            return;
        }
        List<ModuleInstaller.InstallResult> results = installZip(target);
        target.delete();
        if (installUsable(definition, results)) {
            rememberStaleDirect(definition.id, tag, false);
            callback.onFinished(results, null);
            return;
        }
        // 只对几类失败直连重下一次：旧包被拒收（缺 SONAME/内容版本过旧，镜像
        // 缓存），或下载内容校验不符（镜像喂了坏包）。ABI/版本/
        // 清单等确定性失败重下多少次都一样，不再白费流量。
        // 已经是直连首下时也不再重下同一地址。
        if (!directFirst && retryDirectWorthwhile(definition, results)
                && (cancel == null || !cancel.isCancelled())) {
            if (hasStalePackage(results)) {
                rememberStaleDirect(definition.id, tag, true);
            }
            String retryError = ModuleDownloader.downloadWithFallback(
                    zipUrl(definition, tag) + "?repair=" + tag + "-" + System.nanoTime(), null, target,
                    listenerFor(callback), cancel, null);
            if (retryError == null) {
                results = installZip(target);
                target.delete();
                if (installUsable(definition, results)) {
                    rememberStaleDirect(definition.id, tag, false);
                } else if (hasStalePackage(results)) {
                    results = annotateStaleDirect(results);
                }
            } else {
                // 直连重试的失败原因不能吞：与首次拒收原因一起上报。
                results = appendRetryError(results, retryError);
            }
        } else if (directFirst && hasStalePackage(results)) {
            results = annotateStaleDirect(results);
        }
        // 装成功但状态仍损坏时不能报成功：组件页会说「安装成功」
        // 刷新后又显示损坏。转成带具体原因的失败结果。
        if (!installUsable(definition, results)) {
            String reason = statusReason(definition.id);
            List<ModuleInstaller.InstallResult> fixed = new ArrayList<>();
            for (ModuleInstaller.InstallResult result : results) {
                if (definition.id.equals(result.moduleId) && result.success) {
                    fixed.add(ModuleInstaller.InstallResult.fail(definition.id,
                            "安装后状态仍不可用" + (reason != null ? "（原因：" + reason + "）" : "")));
                } else {
                    fixed.add(result);
                }
            }
            results = fixed;
        }
        callback.onFinished(results, null);
    }

    /** 本次安装结果是否让该模块真正可用（装成功且状态完好）。 */
    private boolean installUsable(ModuleDefinition definition,
                                  List<ModuleInstaller.InstallResult> results) {
        for (ModuleInstaller.InstallResult result : results) {
            if (definition.id.equals(result.moduleId)) {
                return result.success
                        && getStatus(definition.id) == ModuleStatus.INSTALLED
                        && !hasContentUpdate(definition.id);
            }
        }
        return false;
    }

    /** 结果里是否有旧包缺 SONAME 被拒收。 */
    static boolean hasStaleSoname(List<ModuleInstaller.InstallResult> results) {
        for (ModuleInstaller.InstallResult result : results) {
            if (!result.success && result.error != null
                    && result.error.contains("缺 SONAME")) {
                return true;
            }
        }
        return false;
    }

    /** 结果里是否有内容版本过旧的旧包被拒收（镜像缓存喂回旧包）。 */
    static boolean hasStaleContent(List<ModuleInstaller.InstallResult> results) {
        for (ModuleInstaller.InstallResult result : results) {
            if (!result.success && result.error != null
                    && result.error.contains("旧版组件包（内容版本")) {
                return true;
            }
        }
        return false;
    }

    /** 旧包被拒收（缺 SONAME 或内容版本过旧）：绕镜像直连重下值得。 */
    static boolean hasStalePackage(List<ModuleInstaller.InstallResult> results) {
        return hasStaleSoname(results) || hasStaleContent(results);
    }

    /**
     * 直连重下是否值得：旧包拒收/内容校验不符可能是镜像喂错包，
     * 换直连有机会拿到新包；其余失败（ABI、版本范围、未知组件、
     * 清单无效）与下载源无关。装成功但状态仍损坏同理只认
     * SONAME 旧包。
     */
    private boolean retryDirectWorthwhile(ModuleDefinition definition,
                                          List<ModuleInstaller.InstallResult> results) {
        for (ModuleInstaller.InstallResult result : results) {
            if (!definition.id.equals(result.moduleId)) continue;
            if (result.success) {
                String reason = statusReason(definition.id);
                return reason != null && reason.contains("缺 SONAME");
            }
            String error = result.error == null ? "" : result.error;
            return error.contains("缺 SONAME")
                    || error.contains("旧版组件包（内容版本")
                    || error.contains("sha256 不符")
                    || error.contains("文件大小不符");
        }
        return false;
    }

    /** 直连拿到的仍是旧包：一次说清，不要叫用户反复重下。 */
    private static List<ModuleInstaller.InstallResult> annotateStaleDirect(
            List<ModuleInstaller.InstallResult> results) {
        List<ModuleInstaller.InstallResult> out = new ArrayList<>();
        for (ModuleInstaller.InstallResult result : results) {
            if (!result.success && result.error != null
                    && (result.error.contains("缺 SONAME")
                    || result.error.contains("旧版组件包（内容版本"))) {
                out.add(ModuleInstaller.InstallResult.fail(result.moduleId,
                        result.error + "；已绕开镜像直连下载，拿到的仍是旧包，"
                                + "反复重新下载不会变新，请等新版组件或换网络后再试"));
            } else {
                out.add(result);
            }
        }
        return out;
    }

    private static List<ModuleInstaller.InstallResult> appendRetryError(
            List<ModuleInstaller.InstallResult> results, String retryError) {
        List<ModuleInstaller.InstallResult> out = new ArrayList<>();
        for (ModuleInstaller.InstallResult result : results) {
            if (!result.success) {
                out.add(ModuleInstaller.InstallResult.fail(result.moduleId,
                        (result.error != null ? result.error : "安装失败")
                                + "；绕开镜像直连重下也失败：" + retryError));
            } else {
                out.add(result);
            }
        }
        if (out.isEmpty()) {
            out.add(ModuleInstaller.InstallResult.fail(null,
                    "绕开镜像直连重下失败：" + retryError));
        }
        return out;
    }

    // 旧包拒收记忆（按模块+tag）：下次同 tag 下载直接直连，
    // 不再先经镜像下一次已知的旧包。存在 module_sizes 同一
    // prefs 文件里，键前缀不同、互不干扰；tag 变了自然失效。
    private boolean staleDirectRemembered(String moduleId, String tag) {
        return sizePrefs().getBoolean(staleDirectKey(moduleId, tag), false);
    }

    private void rememberStaleDirect(String moduleId, String tag, boolean remember) {
        SharedPreferences.Editor editor = sizePrefs().edit();
        if (remember) editor.putBoolean(staleDirectKey(moduleId, tag), true);
        else editor.remove(staleDirectKey(moduleId, tag));
        editor.apply();
    }

    private static String staleDirectKey(String moduleId, String tag) {
        return "stale_direct_" + moduleId + "_" + (tag == null ? "" : tag);
    }

    /** 下载并安装总包（一次装全 11 个模块；某个分包失败不影响其他分包）。 */
    public void downloadAndInstallAll(ModuleProgress.CancellationToken cancel,
                                      DownloadCallback callback) {
        String tag = releaseTag();
        if (TextUtils.isEmpty(tag)) {
            callback.onFinished(new ArrayList<>(), "无法确定当前版本，请检查网络后重试");
            return;
        }
        File downloads = new File(modulesRoot(), DOWNLOADS_DIR);
        downloads.mkdirs();
        File target = new File(downloads,
                tag + "-" + ModuleDefinition.totalBundleName(abi(), appVersionCode()));
        String error = ModuleDownloader.download(totalBundleUrl(tag), target,
                listenerFor(callback), cancel);
        if (error != null) {
            callback.onFinished(new ArrayList<>(), error);
            return;
        }
        List<ModuleInstaller.InstallResult> results = installZip(target);
        target.delete();
        // 旧总包（镜像喂回 nextlib 拆分前的 10 组件总包）清单里根本没有该
        // 组件：installZip 只遍历清单条目、不产生失败结果，此前其余组件装
        // 成功就报「安装成功」，缺的组件无提示。把「总包未含且本地也未完好
        // 安装」的组件补成失败结果，并入下方绕镜像直连单独重下；本地已装
        // 好的不补，旧总包没带它也不影响现有组件。
        results = new ArrayList<>(results);
        // 安装器现对本地导入也报总包缺项；在线路径本地已完好
        // 安装的缺项不算失败（旧总包没带它不影响现有组件），
        // 剔除后再走下方补报/直连重下，避免无谓重下或误报。
        results.removeIf(result -> !result.success
                && result.error != null
                && result.error.contains("总包里缺少该组件")
                && result.moduleId != null
                && getStatus(result.moduleId) == ModuleStatus.INSTALLED);
        for (ModuleDefinition definition : ModuleDefinition.ALL) {
            boolean present = false;
            for (ModuleInstaller.InstallResult result : results) {
                if (definition.id.equals(result.moduleId)) {
                    present = true;
                    break;
                }
            }
            if (!present && getStatus(definition.id) != ModuleStatus.INSTALLED) {
                results.add(ModuleInstaller.InstallResult.fail(definition.id,
                        "总包里缺少该组件（旧版总包）"));
            }
        }
        // 总包里只有个别分包是旧包被拒收时，只把那几个分包绕镜像
        // 直连单独重下并合并结果，不再把整个总包（约 140MB）直连
        // 重下一遍、其余已装好的也不重装。双旧包（Python+杜比）
        // 一次说清、逐个修，不是一次总包流量翻倍。
        List<ModuleDefinition> stale = new ArrayList<>();
        for (ModuleInstaller.InstallResult result : results) {
            if (!result.success && result.error != null
                    && (result.error.contains("缺 SONAME")
                    || result.error.contains("旧版组件包（内容版本")
                    || result.error.contains("总包里缺少该组件"))) {
                ModuleDefinition definition =
                        ModuleDefinition.byId(result.moduleId);
                if (definition != null && !stale.contains(definition)) {
                    stale.add(definition);
                }
            }
        }
        for (ModuleDefinition definition : stale) {
            if (cancel != null && cancel.isCancelled()) break;
            rememberStaleDirect(definition.id, tag, true);
            File single = new File(downloads,
                    tag + "-" + definition.zipName(abi(), appVersionCode()));
            String retryError = ModuleDownloader.downloadWithFallback(
                    zipUrl(definition, tag) + "?repair=" + tag + "-" + System.nanoTime(), null, single,
                    listenerFor(callback), cancel, null);
            if (retryError != null) {
                results = replaceResult(results, ModuleInstaller.InstallResult.fail(
                        definition.id,
                        "旧版组件包已拒绝安装（现有组件保留可用）；绕开镜像直连重下也失败："
                                + retryError));
                continue;
            }
            List<ModuleInstaller.InstallResult> singleResults = installZip(single);
            single.delete();
            for (ModuleInstaller.InstallResult singleResult : singleResults) {
                if (definition.id.equals(singleResult.moduleId)) {
                    if (singleResult.success
                            && getStatus(definition.id) == ModuleStatus.INSTALLED
                            && !hasContentUpdate(definition.id)) {
                        rememberStaleDirect(definition.id, tag, false);
                        results = replaceResult(results, singleResult);
                    } else if (hasStalePackage(singleResults)) {
                        results = replaceResult(results,
                                annotateStaleDirect(singleResults).get(0));
                    } else {
                        results = replaceResult(results, singleResult);
                    }
                }
            }
        }
        callback.onFinished(results, null);
    }

    /** 用重试结果替换同模块的旧结果，其余结果原样保留。 */
    static List<ModuleInstaller.InstallResult> replaceResult(
            List<ModuleInstaller.InstallResult> results,
            ModuleInstaller.InstallResult replacement) {
        List<ModuleInstaller.InstallResult> out = new ArrayList<>();
        boolean replaced = false;
        for (ModuleInstaller.InstallResult result : results) {
            if (!replaced && replacement.moduleId != null
                    && replacement.moduleId.equals(result.moduleId)) {
                out.add(replacement);
                replaced = true;
            } else {
                out.add(result);
            }
        }
        if (!replaced) out.add(replacement);
        return out;
    }

    /** 把 DownloadCallback 转成下载器要的 Listener：进度与阶段都透传。 */
    private static ModuleProgress.Listener listenerFor(DownloadCallback callback) {
        return new ModuleProgress.Listener() {
            @Override
            public void onProgress(long done, long total) {
                callback.onProgress(done, total);
            }

            @Override
            public void onStage(ModuleProgress.Stage stage) {
                callback.onStage(stage);
            }
        };
    }

    // ---------- 真实下载大小 ----------

    private SharedPreferences sizePrefs() {
        return appContext.getSharedPreferences("module_sizes", Context.MODE_PRIVATE);
    }

    /**
     * 大小缓存键含 release tag：versionCode 跨日期版不变（恒 560），只按
     * versionCode 做键时新版 asset 大小变了仍读旧缓存、模块页大小虚报。
     * tag 取 BuildConfig.BUILD_TAG（CI 写入），缺失时用上次 refresh 查到并
     * 存下的 tag；两者都没有时键带空 tag、必不命中，回落实测兜底值，
     * 不读任何旧版缓存。UI 线程只读 prefs，不触发网络查 tag。
     */
    private String sizeKey(String id) {
        return sizeKey(id, currentSizeTag());
    }

    private String sizeKey(String id, String tag) {
        return "zip_size_" + id + "_" + abi() + "_" + appVersionCode()
                + "_" + (tag == null ? "" : tag);
    }

    private String currentSizeTag() {
        String tag = BuildConfig.BUILD_TAG;
        if (!TextUtils.isEmpty(tag)) return tag;
        return sizePrefs().getString("zip_size_tag", "");
    }

    /**
     * 分包 zip 真实下载字节数：优先当前 release asset 的实际大小（查过即缓存），
     * 没查过/查不到时用 ModuleDefinition 里实测的兜底值。不再用解压口径估算。
     */
    public long downloadSizeBytes(ModuleDefinition definition) {
        long cached = sizePrefs().getLong(sizeKey(definition.id), 0L);
        return cached > 0 ? cached : definition.downloadSizeBytes(abi());
    }

    /** 总包 zip 真实下载字节数（同上口径）。 */
    public long totalDownloadSizeBytes() {
        long cached = sizePrefs().getLong(sizeKey("all"), 0L);
        return cached > 0 ? cached : ModuleDefinition.totalBundleSizeBytes(abi());
    }

    /**
     * 向 GitHub 查当前 release 各模块 asset 的实际字节数并缓存（同步，工作线程调用）。
     * @return 是否有任一大小被更新（UI 据此刷新列表）
     */
    public boolean refreshRemoteSizes() {
        String tag = releaseTag();
        if (TextUtils.isEmpty(tag)) return false;
        String api = "https://api.github.com/repos/" + REPO + "/releases/tags/" + tag;
        try (Response response = OkHttp.newCall(OkHttp.client(15_000L), api).execute()) {
            if (!response.isSuccessful() || response.body() == null) return false;
            Release release = new Gson().fromJson(response.body().string(), Release.class);
            if (release == null || release.assets == null) return false;
            Map<String, Long> byName = new HashMap<>();
            for (Release.Asset asset : release.assets) {
                if (asset != null && asset.name != null && asset.size > 0) {
                    byName.put(asset.name, asset.size);
                }
            }
            SharedPreferences prefs = sizePrefs();
            SharedPreferences.Editor editor = prefs.edit();
            boolean changed = false;
            // tag 变了先清掉旧 tag/旧口径的缓存键，避免跨版残留与无限增长。
            String suffix = "_" + tag;
            for (String key : prefs.getAll().keySet()) {
                if (key.startsWith("zip_size_") && !key.equals("zip_size_tag")
                        && !key.endsWith(suffix)) {
                    editor.remove(key);
                    changed = true;
                }
            }
            if (!tag.equals(prefs.getString("zip_size_tag", ""))) {
                editor.putString("zip_size_tag", tag);
                changed = true;
            }
            for (ModuleDefinition definition : ModuleDefinition.ALL) {
                Long size = byName.get(definition.zipName(abi(), appVersionCode()));
                if (size != null && size != prefs.getLong(sizeKey(definition.id, tag), 0L)) {
                    editor.putLong(sizeKey(definition.id, tag), size);
                    changed = true;
                }
            }
            Long total = byName.get(
                    ModuleDefinition.totalBundleName(abi(), appVersionCode()));
            if (total != null && total != prefs.getLong(sizeKey("all", tag), 0L)) {
                editor.putLong(sizeKey("all", tag), total);
                changed = true;
            }
            if (changed) editor.apply();
            return changed;
        } catch (Exception ignored) {
            // 无网/API 失败时保留兜底实测值，不影响模块页。
            return false;
        }
    }

    /** 兜底：BuildConfig 里没有 tag 时查 GitHub API 取最新（含预发布）release 的 tag。 */
    private String fetchLatestReleaseTag() {
        try (Response response = OkHttp.newCall(OkHttp.client(30_000L), RELEASES_API).execute()) {
            if (!response.isSuccessful() || response.body() == null) return null;
            String body = response.body().string();
            Release[] releases = new Gson().fromJson(body, Release[].class);
            if (releases != null && releases.length > 0
                    && !TextUtils.isEmpty(releases[0].tagName)) {
                return releases[0].tagName;
            }
        } catch (Exception ignored) {
            // 无网/API 失败时返回 null，调用方报“无法确定当前版本”。
        }
        return null;
    }

    private static final class Release {
        @SerializedName("tag_name")
        String tagName;
        List<Asset> assets;

        private static final class Asset {
            String name;
            long size;
        }
    }
}
