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
import com.github.catvod.utils.Prefers;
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

    public String abi() {
        String[] abis = Build.SUPPORTED_ABIS;
        return abis != null && abis.length > 0 ? abis[0] : "arm64-v8a";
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

    public ModuleStatus getStatus(String moduleId) {
        ModuleManifest manifest = installedManifest(moduleId);
        if (manifest == null) {
            return moduleDir(moduleId).exists() ? ModuleStatus.CORRUPT : ModuleStatus.NOT_INSTALLED;
        }
        String error = manifest.validate(moduleId, abi(), appVersionCode());
        if (error != null) {
            // 只有版本范围问题算过期，其余（ABI/清单损坏）算损坏。
            if (appVersionCode() < manifest.appVersionCodeMin
                    || appVersionCode() > manifest.appVersionCodeMax) {
                return ModuleStatus.OUTDATED;
            }
            return ModuleStatus.CORRUPT;
        }
        String quick = ModuleVerifier.quickCheckFiles(moduleDir(moduleId), manifest);
        return quick == null ? ModuleStatus.INSTALLED : ModuleStatus.CORRUPT;
    }

    public boolean isInstalled(String moduleId) {
        return getStatus(moduleId) == ModuleStatus.INSTALLED;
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
        ModuleUnavailableException.State state =
                getInstance(context).unavailableState(definition);
        if (state != null) throw new ModuleUnavailableException(definition, state);
    }

    /**
     * 模块启用开关（默认开），存在 SharedPreferences，键 {@code module_enabled_<id>}。
     * 关 = 当作未安装处理（内核选择、设置入口不再把它当可用项），文件保留在磁盘上，
     * 再打开不用重新下载，直接恢复可用。未知 id 一律当作启用，不拦旧逻辑。
     * fork 注：开关覆盖模块页列出的 7 个模块（mpv、sherpa、dovi、ijk、lut、thunder、
     * fonts）；VLC 定义仅作格式/测试兼容保留，不在模块页出现。
     */
    public boolean isEnabled(String moduleId) {
        if (ModuleDefinition.byId(moduleId) == null) return true;
        return Prefers.getBoolean("module_enabled_" + moduleId, true);
    }

    public void setEnabled(String moduleId, boolean enabled) {
        if (ModuleDefinition.byId(moduleId) == null) return;
        Prefers.put("module_enabled_" + moduleId, enabled);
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
        // 开关关掉的模块当作未安装：Thunder 磁力解析、Sherpa 实时字幕、DOVI 渲染器、
        // MPV/IJK 内核预载都走这里，关了即不可用，不用重新下载，打开即恢复。
        if (!isEnabled(definition.id)) return false;
        synchronized (this) {
            if (loaded.contains(definition.id)) return true;
        }
        if (!isInstalled(definition.id)) return false;
        File dir = moduleDir(definition.id);
        for (String name : definition.loadOrder) {
            File file = new File(dir, name);
            if (!file.isFile()) {
                recordError(definition.id, new IOException("模块文件缺失：" + name));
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
        }
        return true;
    }

    private synchronized void recordError(String moduleId, Throwable error) {
        loadErrors.put(moduleId, error);
    }

    // ---------- 安装 / 删除 ----------

    /** 安装一个已下载/已导入的 zip（分包或总包），返回每个模块的结果。 */
    public List<ModuleInstaller.InstallResult> installZip(File zipFile) {
        return ModuleInstaller.installZip(zipFile, modulesRoot(), abi(), appVersionCode());
    }

    /** 删除模块（目录整体删；已加载的 .so 在进程内无法卸载，下次启动即不再加载）。 */
    public boolean deleteModule(String moduleId) {
        synchronized (this) {
            loaded.remove(moduleId);
            loadErrors.remove(moduleId);
        }
        File dir = moduleDir(moduleId);
        if (!dir.exists()) return true;
        ModuleInstaller.deleteRecursive(dir);
        return !dir.exists();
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

    /** 总包的下载地址（一次下全 10 个模块）。 */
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
        File target = new File(downloads, definition.zipName(abi(), appVersionCode()));
        String error = ModuleDownloader.download(zipUrl(definition, tag), target,
                listenerFor(callback), cancel);
        if (error != null) {
            callback.onFinished(new ArrayList<>(), error);
            return;
        }
        List<ModuleInstaller.InstallResult> results = installZip(target);
        target.delete();
        callback.onFinished(results, null);
    }

    /** 下载并安装总包（一次装全 10 个模块；某个分包失败不影响其他分包）。 */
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
                ModuleDefinition.totalBundleName(abi(), appVersionCode()));
        String error = ModuleDownloader.download(totalBundleUrl(tag), target,
                listenerFor(callback), cancel);
        if (error != null) {
            callback.onFinished(new ArrayList<>(), error);
            return;
        }
        List<ModuleInstaller.InstallResult> results = installZip(target);
        target.delete();
        callback.onFinished(results, null);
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

    private String sizeKey(String id) {
        return "zip_size_" + id + "_" + abi() + "_" + appVersionCode();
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
            SharedPreferences.Editor editor = sizePrefs().edit();
            boolean changed = false;
            for (ModuleDefinition definition : ModuleDefinition.ALL) {
                Long size = byName.get(definition.zipName(abi(), appVersionCode()));
                if (size != null && size != downloadSizeBytes(definition)) {
                    editor.putLong(sizeKey(definition.id), size);
                    changed = true;
                }
            }
            Long total = byName.get(
                    ModuleDefinition.totalBundleName(abi(), appVersionCode()));
            if (total != null && total != totalDownloadSizeBytes()) {
                editor.putLong(sizeKey("all"), total);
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
