package com.github.maoyingshi.osc.tv.module;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 十一个可选模块的静态定义（与 {@code docs/app-modularization.md} 模块总表一致；
 * 该文档尚未落盘，见 P6 瘦身报告 ~/workspace/slim40/REPORT.md）。
 *
 * <p>体积为 release 分包 zip 的实际字节数（2026.12.31-2，versionCode 560，
 * GitHub release asset 实测，arm64-v8a / armeabi-v7a 两口径），不是解压后占用；
 * 旧 approxSizeBytes 填的是解压口径，模块页虚报 52%–109%。运行时
 * ModuleManager 还会向当前 release 查询 asset 实际大小覆盖这里的兜底值，
 * 发新版后不改这里也不会长期虚报。安装校验以 zip 内 manifest.json 为准。
 * {@link #files} 是模块 zip 内应有的文件（不含 manifest.json 本身）；
 * {@link #loadOrder} 是 {@code System.load} 的预载顺序（无原生库的模块为空表）。
 */
public final class ModuleDefinition {

    /** mpv 内核：bundle 全部 10 个 .so（含自带的 libc++_shared.so）。 */
    public static final ModuleDefinition MPV = new ModuleDefinition(
            "mpv", "MPV",
            20_543_562L, 19_788_117L,
            Arrays.asList("libc++_shared.so", "libmvutil.so", "libmwresample.so", "libmwscale.so",
                    "libmvcodec.so", "libmvformat.so", "libmvfilter.so", "libmvdevice.so",
                    "libmpv.so", "libplayer.so"),
            // 与 MPVLib.LOAD_ORDER 同顺序：先 libc++，后 libmpv，最后 JNI 桥 libplayer。
            Arrays.asList("libc++_shared.so", "libmvutil.so", "libmwresample.so", "libmwscale.so",
                    "libmvcodec.so", "libmvformat.so", "libmvfilter.so", "libmvdevice.so",
                    "libmpv.so", "libplayer.so"), 2);

    /** VLC 内核：libvlc.so + libvlcjni.so，另自带一份 libc++_shared.so（见下）。 */
    public static final ModuleDefinition VLC = new ModuleDefinition(
            "vlc", "VLC",
            24_146_506L, 20_451_931L,
            Arrays.asList("libc++_shared.so", "libvlc.so", "libvlcjni.so"),
            // Stage 0 实测：libvlc.so 需要 libc++_shared.so，libvlcjni.so 需要 libvlc.so。
            // 基础包拆走 VLC 后不再自带 libc++_shared.so，故 VLC 模块 zip 必须自带并先预载它。
            Arrays.asList("libc++_shared.so", "libvlc.so", "libvlcjni.so"));

    /** 实时字幕（Sherpa-ONNX）：单个 .so，无依赖链。 */
    public static final ModuleDefinition SHERPA = new ModuleDefinition(
            "sherpa", "实时字幕",
            8_699_849L, 7_896_588L,
            Collections.singletonList("libsherpa-onnx-jni.so"),
            Collections.singletonList("libsherpa-onnx-jni.so"));

    /** 杜比视界渲染器：libexo_dovi_renderer.so + libdovi_android.so（两者无 DT_NEEDED 互依赖）。 */
    public static final ModuleDefinition DOVI = new ModuleDefinition(
            "dovi", "杜比视界",
            6_670_192L, 6_272_952L,
            Arrays.asList("libdovi_android.so", "libexo_dovi_renderer.so"),
            // 先载 libdovi_android，再载渲染器（渲染器运行时 dlopen libdovi 时能在已加载表里找到）。
            Arrays.asList("libdovi_android.so", "libexo_dovi_renderer.so"));

    /** ijk 内核：libijkffmpeg.so + libijksdl.so + libijkplayer.so。 */
    public static final ModuleDefinition IJK = new ModuleDefinition(
            "ijk", "ijk",
            4_664_101L, 3_782_092L,
            Arrays.asList("libijkffmpeg.so", "libijksdl.so", "libijkplayer.so"),
            // Stage 0 实测：libijkplayer.so 需要 libijkffmpeg.so 与 libijksdl.so。
            Arrays.asList("libijkffmpeg.so", "libijksdl.so", "libijkplayer.so"));

    /**
     * LUT 预设包（资产包，无原生库）：13 个 .cube 中的 12 个。
     * 乌托邦.cube 留在基础包 assets 内（它是资产列表首项，用户未装模块时 LUT 功能仍有默认可用项），
     * 其余 12 个随模块走；模块安装后 LutStore 再从模块目录扫描补齐。
     */
    public static final ModuleDefinition LUT = new ModuleDefinition(
            "lut", "LUT 预设",
            3_366_813L, 3_366_814L,
            Arrays.asList("低对比.cube", "复古深棕.cube", "徕卡胶片.cube", "明亮清新.cube",
                    "柔和中性.cube", "浪漫柔美.cube", "色彩还原.cube", "蓝绿带亮.cube",
                    "赛博朋克.cube", "通透鲜艳.cube", "钨丝灯.cube", "高级质感.cube"),
            Collections.emptyList());

    /**
     * 迅雷下载引擎：磁力 / 电驴 / torrent 播放解析（Thunder 提取器）。
     * 两件 .so 均取自 app/libs/thunder-release.aar 的 jni/，预载顺序由 DT_NEEDED 决定：
     * libxl_thunder_sdk.so 依赖 libxl_stat.so，必须先载 stat。
     * 未安装时磁力/电驴链接无法播放（无其他播放器能处理 BitTorrent 协议），
     * 普通文件下载不受影响（VideoDownloadManager 走 OkHttp，从不经过迅雷）。
     */
    public static final ModuleDefinition THUNDER = new ModuleDefinition(
            "thunder", "迅雷",
            2_402_291L, 2_089_892L,
            Arrays.asList("libxl_stat.so", "libxl_thunder_sdk.so"),
            Arrays.asList("libxl_stat.so", "libxl_thunder_sdk.so"));

    /**
     * 标题字体包（资产包，无原生库）：LeeCat 同款两款字体。
     * NotoSerifSC（衬线）与 LXGWWenKaiLite（文楷）原由 pubspec 注册、随包内置；
     * 拆出后主题的 titleFont=serif/wenkai 在未安装时回落系统默认字体，
     * 安装后 Dart 经 FontLoader 从模块目录运行时注册（见 title_font_loader.dart）。
     */
    public static final ModuleDefinition FONTS = new ModuleDefinition(
            "fonts", "标题字体",
            23_687_983L, 23_687_983L,
            Arrays.asList("NotoSerifSC.ttf", "LXGWWenKaiLite-Regular.ttf"),
            Collections.emptyList());

    /**
     * Python 合并组件（2026-12-30 晚用户改定：运行时与扩展合并成一个
     * 可选组件，省得下两次）：Chaquopy 3.10 运行时 9 个原生库 + 内层
     * chaquopy-assets.zip（条目为 assets/chaquopy/**，运行时由
     * Platform.addAssetPath 挂载）+ 整棵 site-packages/ 扩展树
     * （numpy/cryptography/cffi/pywasm 等，清单以 zip 内 manifest.json
     * 为准）。{@link #files} 列运行时文件与需预载的扩展原生依赖四件
     * （关键文件表：安装/状态判定交叉校验清单必须含这些，旧版只有
     * 运行时的分包因此会被明确拒收/判需重下，不会装成半成品）。
     * 大小为旧运行时包与旧扩展包实测之和（合并包实际大小以 release
     * asset 查询覆盖）。未装时普通 .py 源与需扩展的源都只提示下载
     * 这一个组件，不再有第二步。
     */
    public static final ModuleDefinition PYTHON = new ModuleDefinition(
            "python", "Python",
            27_398_478L, 26_076_871L,
            Arrays.asList("libcrypto_python.so", "libssl_python.so", "libsqlite3_python.so",
                    "libpython3.10.so", "libchaquopy_java.so",
                    "libcrypto_chaquopy.so", "libssl_chaquopy.so", "libsqlite3_chaquopy.so",
                    "libpython3.so", "chaquopy-assets.zip",
                    "site-packages/chaquopy/lib/libgfortran.so.3",
                    "site-packages/chaquopy/lib/libc++_shared.so",
                    "site-packages/chaquopy/lib/libffi.so",
                    "site-packages/chaquopy/lib/libopenblas.so"),
            // DT_NEEDED 顺序（上游 readelf 核对）：ssl_python 需 crypto_python，
            // chaquopy_java 与 python3 需 python3.10，三个 *_chaquopy stub 需各自 *_python。
            Arrays.asList("libcrypto_python.so", "libssl_python.so", "libsqlite3_python.so",
                    "libpython3.10.so", "libchaquopy_java.so",
                    "libcrypto_chaquopy.so", "libssl_chaquopy.so", "libsqlite3_chaquopy.so",
                    "libpython3.so"));

    /**
     * 旧 Python 扩展定义（legacy，仅供识别旧总包/旧分包与迁移）：
     * 2026-12-30 晚已并入 PYTHON 合并组件，不再进 {@link #ALL}、
     * 组件页不列、不可单独下载；旧 python_ext 分包导入走
     * ModuleInstaller 跳过（内容已在合并包里），已装旧目录由
     * ModuleManager 迁移合并或清理，旧开关键不再生效。
     *
     * <p>原说明：Python 扩展（资产包 + 原生依赖库）：上游 2026-12-20 新增的
     * numpy / cryptography / cffi / pywasm 等（约 +11MB/ABI），用户定拆模块，
     * Chaquopy 运行时与基础 pip 包在 PYTHON 模块（chaquo/requirements.txt），
     * 扩展清单见 chaquo/requirements-ext.txt。模块 zip 内是整棵
     * {@code site-packages/} 树（上千文件，清单以 zip 内 manifest.json 为准），
     * 这里的 {@link #files} 只列需 System.load 预载的原生依赖库：
     * numpy 的扩展 .so DT_NEEDED libopenblas/libc++_shared，openblas 需要
     * libgfortran.so.3，cffi 的 _cffi_backend 需要 libffi——先预载这四件，
     * 再把 site-packages 加入 sys.path 即可 import（见 chaquo 的 PythonExt）。
     * 未安装时普通 Python 源照常，需要扩展的源明确提示下载本模块。
     */
    public static final ModuleDefinition PYTHON_EXT = new ModuleDefinition(
            "python_ext", "Python 扩展",
            12_276_372L, 11_833_843L,
            Arrays.asList("site-packages/chaquopy/lib/libgfortran.so.3",
                    "site-packages/chaquopy/lib/libc++_shared.so",
                    "site-packages/chaquopy/lib/libffi.so",
                    "site-packages/chaquopy/lib/libopenblas.so"),
            Arrays.asList("site-packages/chaquopy/lib/libgfortran.so.3",
                    "site-packages/chaquopy/lib/libc++_shared.so",
                    "site-packages/chaquopy/lib/libffi.so",
                    "site-packages/chaquopy/lib/libopenblas.so"));

    /**
     * Node.js 运行时（nodejs-mobile v18.20.4）：猫源 index.js.md5 接口的
     * libnode.so。此前由 NodeLib 首次用猫源时自下载到 filesDir（无校验、
     * 不走模块页/开关/四态），2026-12-23 收编为第 11 模块随 release 分发；
     * 老用户 filesDir 里的旧 libnode 在模块未装时仍可回落使用（开关关则不用）。
     * libnode DT_NEEDED libc++_shared.so 而基础包已排除该库，故自带一份
     * （与 MPV 模块同一 NDK 构建）并先预载；libnode 本身 SONAME=libnode.so。
     * 未安装时 Node 源明确提示下载本模块，普通源照常。
     */
    public static final ModuleDefinition NODE = new ModuleDefinition(
            "node", "Node",
            18_144_000L, 17_872_786L,
            Arrays.asList("libc++_shared.so", "libnode.so"),
            Arrays.asList("libc++_shared.so", "libnode.so"));

    /**
     * Exo 软解（nextlib-media3ext 的 FFmpeg 原生库）：7 个 .so。
     * 没装时 Exo 硬解基本播放不受影响，丢的是 FFmpeg 软解视频、硬解兜底
     * （AVS2/AVS3 等平台无解码器的编码）与 FFmpeg 音频兜底（DTS/TrueHD/ALAC/AV3A 等）。
     * 2027-01-02 同步上游 4c0b9e7b 拆为可选模块（上游第八个，fork 第十一个），
     * 基础包不再内置 nextlib 原生库；升级前靠基础包软解的用户需到设置→组件
     * 下载本组件后才恢复软解/兜底（硬解与其他内核不受影响）。
     * 大小为估算兜底（arm64 未压缩约 17.2MB、APK 内压缩约 7.9MB 口径，
     * 运行时以 release asset 实际大小覆盖）。
     */
    public static final ModuleDefinition NEXTLIB = new ModuleDefinition(
            "nextlib", "Exo 软解",
            8_300_000L, 7_700_000L,
            Arrays.asList("libavutil.so", "libswresample.so", "libswscale.so",
                    "libavcodec.so", "libavformat.so", "libass.so", "libmedia3ext.so"),
            // DT_NEEDED 顺序（上游 readelf 核对，全部带 SONAME=文件名）：avcodec 需
            // swresample+avutil，avformat 需 avcodec+avutil，media3ext 需其余全部。
            // 必须在 FfmpegLibrary.isAvailable() 首次调用前预载完：Media3 的
            // LibraryLoader 把加载失败缓存整个进程，先试加载失败后装好模块也不恢复。
            Arrays.asList("libavutil.so", "libswresample.so", "libswscale.so",
                    "libavcodec.so", "libavformat.so", "libass.so", "libmedia3ext.so"));

    public static final List<ModuleDefinition> ALL = Collections.unmodifiableList(
            Arrays.asList(MPV, VLC, SHERPA, DOVI, IJK, LUT, THUNDER, FONTS, PYTHON, NODE, NEXTLIB));

    /** 模块 id：zip 文件名与私有目录名都用它（module-&lt;id&gt;-&lt;abi&gt;-&lt;versionCode&gt;.zip）。 */
    public final String id;
    /** 模块管理页显示名。 */
    public final String displayName;
    /** 分包 zip 实际字节数（arm64-v8a，release asset 实测兜底值）。 */
    public final long downloadSizeArm64Bytes;
    /** 分包 zip 实际字节数（armeabi-v7a，release asset 实测兜底值）。 */
    public final long downloadSizeArmV7Bytes;
    /** 模块 zip 内应有的文件（不含 manifest.json）。 */
    public final List<String> files;
    /** System.load 预载顺序；无原生库的模块为空。 */
    public final List<String> loadOrder;
    /**
     * 本版 App 期望的组件内容版本（独立于恒为 560 的 versionCode）：
     * 组件内容在同一 versionCode 下换代时递增，zip manifest 同步写
     * contentVersion（app/build.gradle 的 moduleContentVersions 须与
     * 这里一致，ModuleDefinitionTest 守）。已装清单的内容版本低于
     * 此值时组件页提示可更新；无字段的旧已装包按 1 算（见
     * ModuleManifest.effectiveContentVersion），故只有真换代的组件
     * 提示，其余不误报。MPV 第 2 代 = 2026.12.31-2 的 HEVC Main10
     * SAO NEON 新 libmvcodec.so（arm64；armv7 库未变但同包递增，
     * armv7 已装用户更新一次拿到同内容新包，无功能差异）。
     */
    public final int contentVersion;

    private ModuleDefinition(String id, String displayName,
                             long downloadSizeArm64Bytes, long downloadSizeArmV7Bytes,
                             List<String> files, List<String> loadOrder) {
        this(id, displayName, downloadSizeArm64Bytes, downloadSizeArmV7Bytes,
                files, loadOrder, 1);
    }

    private ModuleDefinition(String id, String displayName,
                             long downloadSizeArm64Bytes, long downloadSizeArmV7Bytes,
                             List<String> files, List<String> loadOrder,
                             int contentVersion) {
        this.id = id;
        this.displayName = displayName;
        this.contentVersion = contentVersion;
        this.downloadSizeArm64Bytes = downloadSizeArm64Bytes;
        this.downloadSizeArmV7Bytes = downloadSizeArmV7Bytes;
        this.files = Collections.unmodifiableList(files);
        this.loadOrder = Collections.unmodifiableList(loadOrder);
    }

    /** 本机 ABI 对应的分包 zip 实际字节数（未知 ABI 按 arm64 口径）。 */
    public long downloadSizeBytes(String abi) {
        return "armeabi-v7a".equals(abi) ? downloadSizeArmV7Bytes : downloadSizeArm64Bytes;
    }

    /**
     * 总包 zip 字节数兜底值：由全部分包大小同源求和，不再单独写死一个
     * 总数——写死时新增模块（Node）只进了分包表、总数还是 10 模块旧数，
     * 模块页少报约 18.6MB 且单测连挂。总包是 zip 套 zip 再压缩，实测
     * （2026.12.31-2 arm64 138,955,863）比分包之和略小（约 0.5%），
     * 兜底按分包之和报、宁多勿少；运行时 ModuleManager 查到当前
     * release asset 实际大小后覆盖此值。
     */
    public static long totalBundleSizeBytes(String abi) {
        long sum = 0L;
        for (ModuleDefinition definition : ALL) {
            sum += definition.downloadSizeBytes(abi);
        }
        return sum;
    }

    public static ModuleDefinition byId(String id) {
        if (id == null) return null;
        for (ModuleDefinition definition : ALL) {
            if (definition.id.equals(id)) return definition;
        }
        return null;
    }

    /** zip 文件名前缀，如 module-mpv-。 */
    public String zipPrefix() {
        return "module-" + id + "-";
    }

    /** 总包文件名，如 modules-all-arm64-v8a-560.zip。 */
    public static String totalBundleName(String abi, int versionCode) {
        return "modules-all-" + abi + "-" + versionCode + ".zip";
    }

    /** 分包文件名，如 module-mpv-arm64-v8a-560.zip。 */
    public String zipName(String abi, int versionCode) {
        return "module-" + id + "-" + abi + "-" + versionCode + ".zip";
    }
}
