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
 * Python 合并组件里扩展部分（numpy/cryptography/cffi/pywasm 等）的
 * 运行时接入。2026-12-30 晚用户改定：运行时与扩展合并成一个可选
 * 组件（id {@code python}），本类按同一约定定位合并组件目录
 * {@code getDir("modules")/python} 里的 {@code site-packages/} 树，
 * 启用开关同键 {@code module_enabled_python}（默认开）；旧
 * python_ext 目录/开关键不再读取（迁移在 app 侧 ModuleManager）。
 * chaquo 不能反向依赖 app 的 ModuleManager，故独立判定状态，
 * 口径与 app 侧一致：关键文件（运行时 libpython/assets + 扩展
 * 预载四件）存在+大小+SONAME，清单上千文件不全量 stat。
 *
 * <p>隔离预载进程：Init.context() 是 OriginStorageContext，getDir 与
 * SharedPreferences 都被重定向到租约目录，现与 Platform 同法解开
 * ContextWrapper 取真实 base，模块目录与开关都读真实安装处。
 *
 * <p>接入方式：先 {@code System.load} 预载原生依赖库（numpy 扩展
 * .so 的 DT_NEEDED 含 libopenblas/libc++_shared，openblas 需
 * libgfortran.so.3，cffi 的 _cffi_backend 需 libffi），再把
 * site-packages 插到 sys.path 头部。未安装/已关/损坏/过期时什么
 * 都不挂；需要扩展的源在加载失败时由
 * {@link #missingModuleError(Throwable)} 按状态转明确提示，提示
 * 只指向这一个 Python 组件，不再有「再去下扩展」的第二步。
 * 预载库缺 DT_SONAME 判 CORRUPT 引导重新下载（只要求非空）。
 * 运行中关/删组件：下一次 {@link #ensureLoaded()} 摘掉 sys.path
 * 并清 loaded 标志，新 import 立即回到提示态（已 import 进
 * sys.modules 的包无法卸载，重启进程才彻底消失）。
 */
final class PythonExt {

    private static final String MODULE_ID = "python";
    /** 合并组件关键文件（与 app 侧 ModuleDefinition.PYTHON.files 同表）。 */
    private static final String[] KEY_FILES = {
            "libcrypto_python.so", "libssl_python.so", "libsqlite3_python.so",
            "libpython3.10.so", "libchaquopy_java.so",
            "libcrypto_chaquopy.so", "libssl_chaquopy.so", "libsqlite3_chaquopy.so",
            "libpython3.so", "chaquopy-assets.zip",
            "site-packages/chaquopy/lib/libgfortran.so.3",
            "site-packages/chaquopy/lib/libc++_shared.so",
            "site-packages/chaquopy/lib/libffi.so",
            "site-packages/chaquopy/lib/libopenblas.so",
    };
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

    private static boolean isKeyFile(String name) {
        for (String key : KEY_FILES) if (key.equals(name)) return true;
        return false;
    }

    /** 组件当前状态，与 app 侧 ModuleUnavailableException.State 同义。 */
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
     * 组件状态判定：与 app 侧 ModuleManager.getStatus/unavailableState
     * 逐项一致（chaquo 不能反向依赖 app）——目录不存在=未安装；manifest
     * 缺失/解析失败/模块名或 ABI 不符/版本范围无效/文件清单不合法/任一
     * 关键文件缺失或大小不符=已损坏；版本超出范围=已过期；完好被关
     * =已关闭。损坏/过期优先于开关。关键文件快检（不算 sha256，
     * 与 app 侧同口径）。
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
            // 空残留目录（删除中断/旧清理留下的空壳）不是损坏：
            // 递归判空（只剩空子目录树也算空），与 app 侧
            // ModuleManager.isEmptyDir 同口径；此前只看顶层，
            // 嵌套空壳会被误判 CORRUPT 弹重下。
            return isEmptyDir(dir) ? State.NOT_INSTALLED : State.CORRUPT;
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
            // 关键文件口径（与 app 侧 quickCheckKeyFiles 一致）：清单
            // 上千文件只 stat 运行时与预载关键件；清单缺关键件（如旧
            // 版只有运行时的分包）判损坏，引导重下合并组件。
            java.util.Map<String, Long> keySizes = new java.util.HashMap<>();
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
                if (isKeyFile(name)) keySizes.put(name, size);
            }
            for (String key : KEY_FILES) {
                Long size = keySizes.get(key);
                if (size == null) return State.CORRUPT;
                File actual = new File(dir, key);
                if (!actual.isFile() || actual.length() != size) return State.CORRUPT;
            }
            // 旧包四件预载库可能缺 DT_SONAME（与 python/dovi 同族）：
            // 文件齐全、大小也对，但预载后依赖方按名字找不到。判损坏
            // 走重新下载，新包打包时已补 SONAME（app/build.gradle）。
            // libpython 本体 SONAME 同样要查（与 app 侧
            // ModuleVerifier.sonameError 同口径）：此前 chaquo 侧
            // 只查扩展四件，旧包 libpython 缺 SONAME 时这里判
            // AVAILABLE、Platform 启动才抛，import 提示与状态
            // 判定不一致。
            if (!"libpython3.10.so".equals(
                    ElfSoname.read(new File(dir, "libpython3.10.so")))) {
                return State.CORRUPT;
            }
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

    /** 目录递归判空：无任何文件（空子目录不算内容）才算空残留。 */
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
     * 装 32 位包时进程是 armeabi-v7a，组件也按此下载；拿设备首选 ABI
     * 比对会把正确下载的 32 位组件恒判 CORRUPT。chaquo 不能依赖 app 的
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
        // 验目录才置 loaded：site-packages 与预载四件任一缺失时
        // 不挂 sys.path、不置 loaded。此前缺文件也照样 insert 并
        // 置 loaded=true，之后装好组件因 loaded 短路永不重挂，
        // import 一直失败到重启。
        if (!sitePackages.isDirectory()) {
            unmount();
            return;
        }
        for (String lib : NATIVE_LIBS) {
            if (!new File(sitePackages, lib).isFile()) {
                unmount();
                return;
            }
        }
        try {
            for (String lib : NATIVE_LIBS) {
                System.load(new File(sitePackages, lib).getAbsolutePath());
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
            SpiderDebug.log("python", error);
        }
    }

    /** 关/删组件后摘掉 sys.path：新 import 回到提示态，不表面关了还能新加载。 */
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
            SpiderDebug.log("python", error);
        }
    }

    /**
     * 加载/调用源失败且原因是扩展包缺失时，按状态返回给用户看的明确
     * 提示（懒 import 在 home/category/player 等方法里同样走这里，
     * 不裸抛 ImportError）；其余情况返回 null（原样抛原错误）。
     *
     * <p>状态判定只查关键文件：非关键文件（site-packages 里上千
     * 文件之一）缺失/截断时判定是 AVAILABLE，import 却失败。
     * 此时全量大小扫描清单确证：扫到缺失/大小不符才转 CORRUPT
     * 并带文件名（文案含「确证损坏：<文件>」，app 侧弹窗凭此
     * 不被关键文件复检抑制）；全量扫过无恙则不转——源本身写错
     * import 名、原生库环境问题等原样抛原错误，不误报组件损坏
     * 叫用户白重下。此前 DLL load failed 无条件转 CORRUPT、
     * No module named 无条件不报，两种都可能误判。
     */
    static IllegalStateException missingModuleError(Throwable error) {
        if (error == null) return null;
        String message = String.valueOf(error.getMessage());
        if (!MISSING_EXT.matcher(message).find()) return null;
        State state = state();
        if (state == State.AVAILABLE) {
            String confirmed = fullSizeScanError();
            if (confirmed == null) return null;
            return new IllegalStateException(
                    "该 Python 源需要 Python 组件，Python 组件已损坏"
                            + "（确证损坏：" + confirmed + "），"
                            + "请到组件里面重新下载 Python", error);
        }
        return switch (state) {
            case DISABLED -> new IllegalStateException(
                    "该 Python 源需要 Python 组件，Python 组件已关闭，"
                            + "请到组件里面打开 Python 开关", error);
            case CORRUPT -> new IllegalStateException(
                    "该 Python 源需要 Python 组件，Python 组件已损坏，"
                            + "请到组件里面重新下载 Python", error);
            case OUTDATED -> new IllegalStateException(
                    "该 Python 源需要 Python 组件，Python 组件已过期，"
                            + "请到组件里面重新下载 Python", error);
            default -> new IllegalStateException(
                    "该 Python 源需要 Python 组件，Python 组件未安装，"
                            + "请到组件里面下载 Python", error);
        };
    }

    /**
     * 全量大小扫描：逐清单文件查存在+大小，首个不符带文件名
     * 返回（如 {@code site-packages/numpy/__init__.py：文件缺失}），
     * 全过或清单读不出返回 null（读不出时 state() 已判 CORRUPT，
     * 走不到确证分支）。只在 import 失败时跑，不进状态判定热路。
     */
    private static String fullSizeScanError() {
        File dir = moduleDir();
        if (dir == null || !dir.isDirectory()) return null;
        try {
            String json = new String(Files.readAllBytes(
                    new File(dir, "manifest.json").toPath()),
                    StandardCharsets.UTF_8);
            JSONArray files = new JSONObject(json).optJSONArray("files");
            if (files == null) return null;
            for (int i = 0; i < files.length(); i++) {
                JSONObject file = files.optJSONObject(i);
                if (file == null) continue;
                String name = file.optString("name");
                long size = file.optLong("size", -1);
                if (name.isEmpty() || name.contains("..")
                        || name.startsWith("/") || name.contains("\\")) {
                    continue;
                }
                File actual = new File(dir, name);
                if (!actual.isFile()) return name + "：文件缺失";
                if (size >= 0 && actual.length() != size) {
                    return name + "：文件大小不符";
                }
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }
}
