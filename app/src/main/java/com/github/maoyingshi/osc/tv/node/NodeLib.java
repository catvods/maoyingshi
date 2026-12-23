package com.github.maoyingshi.osc.tv.node;

import android.content.Context;
import android.os.Build;

import com.github.maoyingshi.osc.tv.module.ModuleDefinition;
import com.github.maoyingshi.osc.tv.module.ModuleManager;
import com.github.maoyingshi.osc.tv.module.ModuleUnavailableException;
import com.github.maoyingshi.osc.tv.nodejs.NodeBridge;
import com.github.catvod.crawler.SpiderDebug;

import java.io.File;

/**
 * {@code libnode.so}（nodejs-mobile v18.20.4）的就位判定。
 *
 * <p>2026-12-23 起收编为第 11 个可选模块（{@link ModuleDefinition#NODE}，
 * 含自带 {@code libc++_shared.so} 先预载）：随 release 分包分发，走模块页
 * 开关/四态/镜像下载/总包，安装有 manifest 哈希校验。未装/已关闭/损坏/
 * 过期时返回四态明确文案（引导去模块页下载/开启/重新下载），不崩、
 * 普通源照常。此前首次用猫源时自下载到 {@code filesDir/node/<abi>/}
 * 的旧 libnode：模块未装且开关开着时仍回落使用，老用户不用重下；
 * 开关关掉则旧文件也不用，语义与模块一致。
 */
public final class NodeLib {

    public interface Progress {
        void onProgress(long done, long total);
    }

    private NodeLib() {
    }

    /** 旧自下载路径（仅作老用户回落，新装走模块目录）。 */
    public static File file(Context context) {
        return new File(dir(context), "libnode.so");
    }

    private static File dir(Context context) {
        return new File(context.getFilesDir(), "node/" + abi());
    }

    /** 旧自下载的 libnode 是否在（文件 + 版本标记齐）。 */
    public static boolean installed(Context context) {
        File file = file(context);
        return file.exists() && file.length() > 0 && new File(dir(context), "version").exists();
    }

    /**
     * nodejs-mobile 的 zip 内目录名与 Android abi 名一致。
     *
     * <p>取的是桥接 so 自身的架构而非设备支持列表——发起 dlopen 的是它，两者必须一致。
     */
    private static String abi() {
        String abi = NodeBridge.abi();
        if ("arm64-v8a".equals(abi) || "armeabi-v7a".equals(abi) || "x86_64".equals(abi)) return abi;
        String[] abis = Build.SUPPORTED_ABIS;
        if (abis != null && abis.length > 0) return abis[0];
        return "arm64-v8a";
    }

    /**
     * 确保 libnode.so 就位并 dlopen 成功。阻塞，调用方放后台线程。
     * progress 为旧自下载进度回调，模块化后不再自下载，保留签名兼容调用方。
     *
     * @return null 表示可用，否则是失败原因（四态文案或加载错误）
     */
    public static synchronized String ensure(Context context, Progress progress) {
        try {
            if (NodeBridge.isLoaded()) return null;
            ModuleManager manager = ModuleManager.getInstance(context);
            ModuleUnavailableException.State state =
                    manager.unavailableState(ModuleDefinition.NODE);
            if (state == null) {
                // 模块完好且开启：按 loadOrder 预载 libc++_shared + libnode，
                // 再经桥接 dlopen 同一文件取 node::Start。
                if (!manager.ensureLoaded(ModuleDefinition.NODE)) {
                    Throwable error = manager.getLoadError(ModuleDefinition.NODE.id);
                    return error == null ? "Node 模块加载失败"
                            : "Node 模块加载失败: " + error.getMessage();
                }
                return NodeBridge.load(manager.moduleFile(ModuleDefinition.NODE.id, "libnode.so"));
            }
            // 老用户回落：模块未装但旧自下载 libnode 在、且开关没关。
            if (state == ModuleUnavailableException.State.NOT_INSTALLED
                    && manager.isEnabled(ModuleDefinition.NODE.id)
                    && installed(context)) {
                return NodeBridge.load(file(context));
            }
            return ModuleUnavailableException.message(ModuleDefinition.NODE, state);
        } catch (Throwable e) {
            SpiderDebug.log("node", e);
            return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        }
    }
}
