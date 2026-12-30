package com.github.maoyingshi.osc.tv.chaquo;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.pm.PackageInfo;
import android.os.Build;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.github.catvod.Init;
import com.github.catvod.crawler.SpiderDebug;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Pattern;

/**
 * Python 扩展模块（PYTHON_EXT，id {@code python_ext}）的运行时接入。
 *
 * <p>上游新增的 numpy / cryptography / cffi / pywasm 等约 +11MB/ABI，
 * 用户定拆模块：Chaquopy 基础运行时在 PYTHON 模块，扩展 wheel 由 CI 从
 * wheelhouse 取出打成模块 zip（整棵 {@code site-packages/} 树，清单见
 * chaquo/requirements-ext.txt）。本类在 app 模块之外（chaquo 不能反向依赖
 * app 的 ModuleManager），按同一约定定位模块目录：
 * {@code getDir("modules")/python_ext}，启用开关同键
 * {@code module_enabled_python_ext}（默认开）。
 *
 * <p>隔离预载进程：Init.context() 是 OriginStorageContext，getDir 与
 * SharedPreferences 都被重定向到租约目录——此前直接拿它找模块，两模块
 * 都装好时预载进程也找不到扩展（且开关恒读默认开）。现与 Platform 同法
 * 解开 ContextWrapper 取真实 base，模块目录与开关都读真实安装处。
 *
 * <p>接入方式：先 {@code System.load} 预载原生依赖库（numpy 扩展 .so 的
 * DT_NEEDED 含 libopenblas/libc++_shared，openblas 需 libgfortran.so.3，
 * cffi 的 _cffi_backend 需 libffi；与 ModuleDefinition.PYTHON_EXT.loadOrder
 * 同序，改一处改另一处），再把 site-packages 插到 sys.path 头部。
 * 未安装/已关/损坏/过期时什么都不挂：普通 Python 源照常，需要扩展的源在
 * 加载失败时由 {@link #missingModuleError(Throwable)} 按状态转明确提示。
 * 四件预载库被 numpy/cffi/openblas 按 DT_NEEDED 名字找，旧包若缺
 * DT_SONAME（打包时未补），预载后按名字匹配不上、import 静默失败，
 * 故 {@link #state()} 把任一预载库无 SONAME 判 CORRUPT 引导重新下载
 * （只要求 SONAME 非空，不要求等于文件名：已有 SONAME 原样保留，
 * 如 libffi 的 SONAME 可能带版本号；site-packages 扩展 .so 按路径
 * import，不查）。
 * 运行中关/删扩展：下一次 {@link #ensureLoaded()} 摘掉 sys.path 并清
 * loaded 标志，新 import 立即回到提示态（已 import 进 sys.modules 的包
 * 无法卸载，重启进程才彻底消失——状态提示与此一致，不假装已关还能新装）。
 */
final class PythonExt {

    private static final String MODULE_ID = "python_ext";
    private static final String[] NATIVE_LIBS = {
            "chaquopy/lib/libgfortran.so.3",
            "chaquopy/lib/libc++_shared.so",
            "chaquopy/lib/libffi.so",
            "chaquopy/lib/libopenblas.so",
    };
    // 扩展包 import 名（chaquo/requirements-ext.txt）：顶层缺失与原生
    // 扩展子模块加载失败（DLL load failed while importing numpy.xxx）
    // 都算扩展不可用，转四态提示不裸抛 ImportError。
    private static final Pattern MISSING_EXT = Pattern.compile(
            "No module named ['\"](_cffi_backend|cffi|cryptography|numpy|pycparser|pywasm)(\\.|['\"])"
                    + "|DLL load failed while importing "
                    + "(_cffi_backend|cffi|cryptography|numpy|pycparser|pywasm"
                    + "|_multiarray_umath|_umath_linalg|_pocketfft_internal|_rust)"
                    + "(\\.|\\s|:|$)");

    /** 扩展当前状态，与 app 侧 ModuleUnavailableException.State 同义。 */
    enum State {
        AVAILABLE,
        NOT_INSTALLED,
        DISABLED,
        CORRUPT,
        OUTDATED
    }

    private static volatile boolean loaded;
    private static volatile String mountedDir;

    private PythonExt() {
    }

    /** 解开隔离进程的 OriginStorageContext 等 wrapper，取真实 base context。 */
    private static Context realContext() {
        Context context = Init.context();
        while (context instanceof ContextWrapper) {
            Context base = ((ContextWrapper) context).getBaseContext();
            if (base == null || base == context) break;
            context = base;
        }
        return context;
    }

    private static File moduleDir() {
        Context context = realContext();
        if (context == null) return null;
        return new File(context.getDir("modules", Context.MODE_PRIVATE), MODULE_ID);
    }

    /** 启用开关读真实默认 SharedPreferences（Prefers 在隔离进程会读到租约空表）。 */
    private static boolean isEnabled() {
        Context context = realContext();
        if (context == null) return true;
        return context.getSharedPreferences(
                        context.getPackageName() + "_preferences", Context.MODE_PRIVATE)
                .getBoolean("module_enabled_" + MODULE_ID, true);
    }

    private static int appVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                    ? (int) info.getLongVersionCode() : info.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 扩展状态判定：与 app 侧 ModuleManager.getStatus/unavailableState
     * 逐项一致（chaquo 不能反向依赖 app）——目录不存在=未安装；manifest
     * 缺失/解析失败/模块名或 ABI 不符/版本范围无效/文件清单不合法/任一
     * 清单文件缺失或大小不符=已损坏；版本超出范围=已过期；完好被关
     * =已关闭。损坏/过期优先于开关。全量快检存在+大小（不算 sha256，
     * 与 app 侧同口径），调用方都在工作线程。
     */
    static State state() {
        File dir = moduleDir();
        if (dir == null) return State.NOT_INSTALLED;
        if (!dir.exists()) {
            // 安装原子换位窗口（旧目录改名 .old- 备份、新目录未就位）：
            // 不是未安装/损坏，按可用处理不弹假提示（与 app 侧
            // ModuleManager.getStatus 同口径）。
            File root = dir.getParentFile();
            File[] entries = root == null ? null : root.listFiles();
            if (entries != null) {
                for (File entry : entries) {
                    if (entry.getName().startsWith(".old-" + MODULE_ID + "-")) {
                        return State.AVAILABLE;
                    }
                }
            }
            return State.NOT_INSTALLED;
        }
        File manifestFile = new File(dir, "manifest.json");
        if (!manifestFile.isFile()) {
            // 空残留目录（删除中断/旧清理留下的空壳）不是损坏。
            String[] children = dir.list();
            return children == null || children.length == 0
                    ? State.NOT_INSTALLED : State.CORRUPT;
        }
        try {
            String json = new String(Files.readAllBytes(manifestFile.toPath()),
                    StandardCharsets.UTF_8);
            JSONObject manifest = new JSONObject(json);
            int versionCode = appVersionCode(realContext());
            int min = manifest.optInt("appVersionCodeMin", 0);
            int max = manifest.optInt("appVersionCodeMax", 0);
            if (min <= 0 || max < min) return State.CORRUPT;
            if (versionCode < min || versionCode > max) return State.OUTDATED;
            if (!MODULE_ID.equals(manifest.optString("module"))) return State.CORRUPT;
            if (!processAbi().equals(manifest.optString("abi"))) return State.CORRUPT;
            JSONArray files = manifest.optJSONArray("files");
            if (files == null || files.length() == 0) return State.CORRUPT;
            for (int i = 0; i < files.length(); i++) {
                JSONObject file = files.optJSONObject(i);
                if (file == null) return State.CORRUPT;
                String name = file.optString("name");
                long size = file.optLong("size", -1);
                String sha256 = file.optString("sha256");
                if (name.isEmpty() || name.contains("..") || name.startsWith("/")
                        || name.contains("\\") || size < 0 || !isValidSha256(sha256)) {
                    return State.CORRUPT;
                }
                File actual = new File(dir, name);
                if (!actual.isFile() || actual.length() != size) return State.CORRUPT;
            }
            // 旧包四件预载库可能缺 DT_SONAME（与 python/dovi 同族）：
            // 文件齐全、大小也对，但预载后依赖方按名字找不到。判损坏
            // 走重新下载，新包打包时已补 SONAME（app/build.gradle）。
            File sitePackages = new File(dir, "site-packages");
            for (String lib : NATIVE_LIBS) {
                String soname = ElfSoname.read(new File(sitePackages, lib));
                if (soname == null || soname.isEmpty()) return State.CORRUPT;
            }
        } catch (Exception e) {
            return State.CORRUPT;
        }
        return isEnabled() ? State.AVAILABLE : State.DISABLED;
    }

    /** 与 app 侧 ModuleManifest.isValidSha256 同规则。 */
    private static boolean isValidSha256(String sha256) {
        if (sha256 == null || sha256.length() != 64) return false;
        for (int i = 0; i < sha256.length(); i++) {
            char value = Character.toLowerCase(sha256.charAt(i));
            if (value < '0' || value > '9' && value < 'a' || value > 'f') return false;
        }
        return true;
    }

    /**
     * 当前进程/安装包 ABI（与 app 侧 ModuleManager.abi 同口径）：arm64 设备
     * 装 32 位包时进程是 armeabi-v7a，扩展模块也按此下载；拿设备首选 ABI
     * 比对会把正确下载的 32 位扩展恒判 CORRUPT。chaquo 不能依赖 app 的
     * ModuleManager，这里按 nativeLibraryDir + 进程位数独立判定。
     */
    private static String processAbi() {
        Context context = realContext();
        if (context != null) {
            try {
                String dir = context.getApplicationInfo().nativeLibraryDir;
                if (dir != null) {
                    String leaf = dir.substring(dir.lastIndexOf('/') + 1);
                    if ("arm64".equals(leaf)) return "arm64-v8a";
                    if ("arm".equals(leaf)) return "armeabi-v7a";
                }
            } catch (Exception ignored) {
                // 走进程位数回退。
            }
        }
        boolean process64 = android.os.Process.is64Bit();
        if (Build.SUPPORTED_ABIS != null) {
            for (String abi : Build.SUPPORTED_ABIS) {
                if (process64 && "arm64-v8a".equals(abi)) return abi;
                if (!process64 && "armeabi-v7a".equals(abi)) return abi;
            }
        }
        return process64 ? "arm64-v8a" : "armeabi-v7a";
    }

    /** 模块 site-packages 目录；状态非 AVAILABLE 返回 null。 */
    private static File sitePackagesDir() {
        if (state() != State.AVAILABLE) return null;
        return new File(moduleDir(), "site-packages");
    }

    static boolean isAvailable() {
        return state() == State.AVAILABLE;
    }

    /**
     * 已安装且启用时预载原生库并挂 sys.path；关/删/损坏后摘掉 sys.path。
     * 每次加载源前调用（Loader.spider/initSnapshot），状态变化立即生效。
     */
    static synchronized void ensureLoaded() {
        if (!Python.isStarted()) return;
        File sitePackages = sitePackagesDir();
        if (sitePackages == null) {
            unmount();
            return;
        }
        String dir = sitePackages.getAbsolutePath();
        if (loaded && dir.equals(mountedDir)) return;
        try {
            for (String lib : NATIVE_LIBS) {
                File file = new File(sitePackages, lib);
                if (file.isFile()) System.load(file.getAbsolutePath());
            }
            PyObject path = Python.getInstance().getModule("sys").get("path");
            boolean present = false;
            for (PyObject entry : path.asList()) {
                if (dir.equals(entry.toString())) {
                    present = true;
                    break;
                }
            }
            if (!present) path.callAttr("insert", 0, dir);
            mountedDir = dir;
            loaded = true;
        } catch (Throwable error) {
            // 预载失败不拦普通 Python 源；需要扩展的源会在 import 时拿到明确提示。
            SpiderDebug.log("python-ext", error);
        }
    }

    /** 关/删扩展后摘掉 sys.path：新 import 回到提示态，不表面关了还能新加载。 */
    private static void unmount() {
        if (!loaded) return;
        loaded = false;
        String dir = mountedDir;
        mountedDir = null;
        if (dir == null || !Python.isStarted()) return;
        try {
            PyObject path = Python.getInstance().getModule("sys").get("path");
            java.util.List<PyObject> stale = new java.util.ArrayList<>();
            for (PyObject entry : path.asList()) {
                if (dir.equals(entry.toString())) stale.add(entry);
            }
            for (PyObject entry : stale) path.callAttr("remove", entry);
        } catch (Throwable error) {
            SpiderDebug.log("python-ext", error);
        }
    }

    /**
     * 加载/调用源失败且原因是扩展包缺失时，按状态返回给用户看的明确
     * 提示（懒 import 在 home/category/player 等方法里同样走这里，
     * 不裸抛 ImportError）；其余情况返回 null（原样抛原错误）。
     * 模块判定可用但原生扩展 DLL 加载失败，说明安装内容已损坏，
     * 按已损坏提示重新下载；可用状态下单纯子模块名不存在可能是源
     * 本身写错，不误报模块问题。
     */
    static IllegalStateException missingModuleError(Throwable error) {
        if (error == null) return null;
        String message = String.valueOf(error.getMessage());
        if (!MISSING_EXT.matcher(message).find()) return null;
        State state = state();
        if (state == State.AVAILABLE && message.contains("DLL load failed")) {
            state = State.CORRUPT;
        }
        return switch (state) {
            case AVAILABLE -> null;
            case DISABLED -> new IllegalStateException(
                    "该 Python 源需要「Python 扩展」组件，Python 扩展 组件已关闭，"
                            + "请到组件里面打开 Python 扩展 开关", error);
            case CORRUPT -> new IllegalStateException(
                    "该 Python 源需要「Python 扩展」组件，Python 扩展 组件已损坏，"
                            + "请到组件里面重新下载 Python 扩展", error);
            case OUTDATED -> new IllegalStateException(
                    "该 Python 源需要「Python 扩展」组件，Python 扩展 组件已过期，"
                            + "请到组件里面重新下载 Python 扩展", error);
            default -> new IllegalStateException(
                    "该 Python 源需要「Python 扩展」组件，Python 扩展 组件未安装，"
                            + "请到组件里面下载 Python 扩展", error);
        };
    }
}
