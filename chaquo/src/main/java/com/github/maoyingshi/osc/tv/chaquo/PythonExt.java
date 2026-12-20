package com.github.maoyingshi.osc.tv.chaquo;

import android.content.Context;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.github.catvod.Init;
import com.github.catvod.crawler.SpiderDebug;
import com.github.catvod.utils.Prefers;

import java.io.File;
import java.util.regex.Pattern;

/**
 * Python 扩展模块（PYTHON_EXT，id {@code python_ext}）的运行时接入。
 *
 * <p>上游新增的 numpy / cryptography / cffi / pywasm 等约 +11MB/ABI，
 * 用户定拆模块：Chaquopy 基础运行时与原有 pip 包仍在基础包
 * （chaquo/requirements.txt），扩展 wheel 由 CI 从 wheelhouse 取出打成
 * 模块 zip（整棵 {@code site-packages/} 树，清单见 chaquo/requirements-ext.txt）。
 * 本类在 app 模块之外（chaquo 不能反向依赖 app 的 ModuleManager），
 * 按同一约定定位模块目录：{@code getDir("modules")/python_ext}，
 * 启用开关同键 {@code module_enabled_python_ext}（默认开）。
 *
 * <p>接入方式：先 {@code System.load} 预载原生依赖库（numpy 扩展 .so 的
 * DT_NEEDED 含 libopenblas/libc++_shared，openblas 需 libgfortran.so.3，
 * cffi 的 _cffi_backend 需 libffi；与 ModuleDefinition.PYTHON_EXT.loadOrder
 * 同序，改一处改另一处），再把 site-packages 插到 sys.path 头部。
 * 未安装/已关开关时什么都不做：普通 Python 源照常，需要扩展的源在
 * 加载失败时由 {@link #missingModuleError(Throwable)} 转成明确提示，不崩。
 * 模块在 Python 启动后才安装的，下一次构造 Loader / 加载源时再试（loaded 标志只记成功）。
 */
final class PythonExt {

    private static final String MODULE_ID = "python_ext";
    private static final String[] NATIVE_LIBS = {
            "chaquopy/lib/libgfortran.so.3",
            "chaquopy/lib/libc++_shared.so",
            "chaquopy/lib/libffi.so",
            "chaquopy/lib/libopenblas.so",
    };
    private static final Pattern MISSING_EXT = Pattern.compile(
            "No module named '(_cffi_backend|cffi|cryptography|numpy|pywasm)(\\.|')");

    private static volatile boolean loaded;

    private PythonExt() {
    }

    /** 模块 site-packages 目录；未安装（无 manifest）返回 null。 */
    private static File sitePackagesDir() {
        Context context = Init.context();
        if (context == null) return null;
        File moduleDir = new File(context.getDir("modules", Context.MODE_PRIVATE), MODULE_ID);
        if (!new File(moduleDir, "manifest.json").isFile()) return null;
        File sitePackages = new File(moduleDir, "site-packages");
        return sitePackages.isDirectory() ? sitePackages : null;
    }

    static boolean isAvailable() {
        return loaded || (Prefers.getBoolean("module_enabled_" + MODULE_ID, true)
                && sitePackagesDir() != null);
    }

    /** 已安装且启用时预载原生库并挂 sys.path；成功后进程内只做一次。 */
    static synchronized void ensureLoaded() {
        if (loaded || !Python.isStarted()) return;
        if (!Prefers.getBoolean("module_enabled_" + MODULE_ID, true)) return;
        File sitePackages = sitePackagesDir();
        if (sitePackages == null) return;
        try {
            for (String lib : NATIVE_LIBS) {
                File file = new File(sitePackages, lib);
                if (file.isFile()) System.load(file.getAbsolutePath());
            }
            PyObject path = Python.getInstance().getModule("sys").get("path");
            String dir = sitePackages.getAbsolutePath();
            boolean present = false;
            for (PyObject entry : path.asList()) {
                if (dir.equals(entry.toString())) {
                    present = true;
                    break;
                }
            }
            if (!present) path.callAttr("insert", 0, dir);
            loaded = true;
        } catch (Throwable error) {
            // 预载失败不拦普通 Python 源；需要扩展的源会在 import 时拿到明确提示。
            SpiderDebug.log("python-ext", error);
        }
    }

    /**
     * 加载源失败且原因是扩展包缺失、模块又确实没装/没启用时，
     * 返回给用户看的明确提示；其余情况返回 null（原样抛原错误）。
     */
    static IllegalStateException missingModuleError(Throwable error) {
        if (error == null || isAvailable()) return null;
        String message = String.valueOf(error.getMessage());
        if (!MISSING_EXT.matcher(message).find()) return null;
        return new IllegalStateException(
                "该 Python 源需要「Python 扩展」模块，请到 设置 → 特色功能 → 模块 下载「Python 扩展」",
                error);
    }
}
