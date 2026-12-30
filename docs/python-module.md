# Python 可选模块（python-module）

> 2026-12-30 下午曾因真机反复弹「Python 组件已损坏」、重下卡 0 速，
> 一度把 Python 装回基础包（2026.12.30-5/-6）；当晚用户查清卡 0 速是
> 那个源坏了，明确改定**重新拆回可选组件**，并定**运行时与扩展
> （numpy/cryptography/cffi/pywasm 等）合并成一个 Python 组件**，
> 省得下两次——当前决定是合并单组件拆分，组件页只有一行 Python，
> 总包只一份 Python；旧 python_ext 目录由 ModuleManager 迁移合并
> 或退役清理，旧开关键不再生效，不要再拆回两个组件。
> 「已损坏」误判/循环的防复发：安装原子换位 + 同组件串行锁、换位
> 窗口与空残留目录不判损坏、弹窗显示前复检且原因行永不缺席、
> SONAME 缓存不毒化、缺 SONAME 旧包安装前拒收并绕镜像直连重下、
> 下载看门狗换源。同步上游时不要把 packaging 排除当误改回退。

> 用户 2026-12-20 拍板「把Python拆成可选模块」：第 147 版同步上游 Python 运行时扩展
> （Chaquopy 17.2.0、numpy/cryptography/pywasm 等）后，手机 arm64 包 78MB → 99.2MB。
> 本任务把整个 Python 运行时拆为第七个可选模块，基础包瘦回去。
>
> fork 适配（2026-12-20 同步上游 6fd06c37..7db74671）：fork 已有 9 个模块，
> Python 运行时为第 10 个（id `python`）；numpy/cryptography/pywasm 等扩展
> 此前已按用户决定拆为 `python_ext` 模块，保留分开——`chaquo/requirements.txt`
> 只含基础 pip 包，内层 chaquopy-assets.zip 因此不含扩展。未装 `python`
> 时 .py 源提示下载 Python；装了 python 未装 python_ext 时普通源照常、
> 扩展源提示下载「Python 扩展」。

## Recovery anchor

- **目标**：基础包不带 Chaquopy 原生库与 `assets/chaquopy/**`；模块页下载 Python 模块后
  `.py` 站源/本地源 `.py`/Python 字幕脚本正常工作；未装时明确提示「请到模块里面下载 Python」，
  不静默失败。
- **现状实测（v147 APK，mobile-arm64，99,190,984 字节）**：Python 占约 34.4MB（Stored 口径）：
  原生库 9 个约 10.4MB（libcrypto_python 4.54MB、libpython3.10 3.49MB、libsqlite3_python
  1.22MB、libssl_python 0.96MB、libchaquopy_java 0.15MB、4 个 3.7KB 转发 stub）；
  `assets/chaquopy/` 约 24.1MB（requirements-common.imy 17.97MB、stdlib-common.imy 3.14MB、
  stdlib-<abi>.imy 1.50MB、bootstrap-native 约 1.70MB、bootstrap.imy 0.44MB、cacert.pem、
  app.imy、build.json、requirements-<abi>.imy）。
- **验收**：CI 绿；release 资产含 `module-python-<abi>-560.zip` 且总包含 10 个分包；
  下载 APK 核对无 `assets/chaquopy/*.imy` 与 Python 原生库、包体实测下降；
  真机：未装模块开 .py 源得明确提示；装模块后 .py 源/本地源 .py 正常（待用户验证）。

## 设计

Chaquopy 官方不支持运行时下载解释器（assets 必须随 APK），但咱们已有自研
`chaquo/.../Platform.java`（fork 自 AndroidPlatform），拆分收在三处：

1. **构建（app/build.gradle）**：
   - `packaging.jniLibs.excludes` 加 9 个 Python 原生库（×2 ABI），与现有模块同法。
   - `androidResources.ignoreAssetsPatterns` = AGP 默认表 + `!chaquopy`，把
     `assets/chaquopy/` 整目录排除出 APK（aapt --ignore-assets 按目录名匹配）。
   - `packageModules*` 增加 python 分包：原生库从 merged native libs 产物里按
     文件名+ABI 目录搜索（同 DV 渲染器的布局无关搜索，排除 stripped）；
     chaquopy assets 从 merged assets 产物里找 `chaquopy/build.json` 所在目录，
     打成内层 `chaquopy-assets.zip`（条目为 `assets/chaquopy/<相对路径>`）。
     分包文件 = 9 个 .so + `chaquopy-assets.zip`，manifest/sha256/总包机制不变。
2. **运行时（chaquo Platform.java）**：按模块目录约定 `getDir("modules")/python/`
   （与 app 侧 ModuleManager 同约定，chaquo 不反向依赖 app）：
   - 若 `chaquopy-assets.zip` 存在，先 `AssetManager.addAssetPath(该 zip)`，
     再读 build.json / 提取 bootstrap 等 assets——`java.android.initialize`
     内部的 AssetFinder 走同一个 AssetManager，app/requirements/stdlib-<abi>
     三个 .imy 因此能从模块 zip 读到。
   - 原生库：模块目录有 .so 时按依赖顺序 `System.load(绝对路径)`
     （crypto_python → ssl_python → sqlite3_python → python3.10 →
     chaquopy_java → 三个 *_chaquopy stub → python3；DT_NEEDED 已 readelf 核对），
     否则回退 `System.loadLibrary`（debug/过渡期包内仍有库时走老路）。
3. **未装提示（app 侧）**：`ModuleManager.requireInstalled` 在三个 Python 入口构造前
   把关——`PyLoader`（.py 站源/本地源）、`PythonSubtitleScriptRuntime`（字幕脚本）、
   `VodResolveService`（隔离进程预载）。不可用时按四态抛
   `ModuleUnavailableException`（未安装/已关闭/已损坏/已过期文案各异，
   见下「2026-12-21 扫尾」节；早期只有未安装一种文案，已 supersede）；
   模块入口：设置 → 模块 → Python 行在线下载/本地导入。
   - 第 148 版真机实证：抛裸 `IllegalStateException` 时，SiteViewModel 三处与
     LiveViewModel 两处错误处理只放行 ExtractException、其余吞成空白页，用户开
     .py 源只看到一片空白（2026-12-21 用户确认）。第 149 版起错误处理用
     `ModuleNotInstalledException.find()`（沿 cause 链）识别并原样浮提示：
     首页/分类/详情/单站搜索/播放走 Result.error 文案，聚合搜索每轮 Notify 一次，
     直播解析/取址同理；字幕脚本工厂改懒构造、install 不包装该异常。
     以后新增模块把关入口必须抛这个类型，别退回裸异常。

## 同步上游注意事项

- `chaquo/src/main/java/.../Platform.java`、`chaquo/build.gradle`、
  `chaquo/requirements.txt` 是上游文件：上游改 Python 运行时（版本、requirements、
  wheelhouse、Platform 逻辑）时，合并后必须复核本文件的三处拆分点：
  build.gradle 的 excludes/ignoreAssetsPatterns/packageModules python 分支、
  Platform 的 addAssetPath 与 System.load 分支、ModuleDefinition.PYTHON 的文件清单
  （Python 版本变了 libpython3.10.so 文件名会变，清单与 loadOrder 要同步改）。
- requirements 增删包只影响 requirements-common.imy 大小，不影响拆分结构。
- 若上游把 Platform 改回官方 AndroidPlatform，本拆分失效，须重新评估。

## 未验证项

- `ignoreAssetsPatterns` 的 `!chaquopy` 在 AGP 9.2.1 是否真把整目录排除：
  以 CI 后下载 APK 实查为准，不成立则迭代。
- merged assets / merged native libs 中间产物布局：packageModules 用全树搜索兜底，
  找不到会 loud 失败（GradleException），不会静默发空包。
- addAssetPath 后 AssetFinder/ctypes find_library 在真机上的行为：只能真机验。
- armeabi-v7a 同理（文件清单同名，大小不同）。

## 2026-12-21 扫尾（Python 模块族）

- 隔离预载进程扩展找不到：`PythonExt` 此前直接用隔离进程的
  OriginStorageContext 找 `python_ext` 目录/读开关（都被重定向到租约目录），
  两模块都装时预载也失败；现与 Platform 同法解开 wrapper 取真实 base，
  `Loader.initSnapshot` 也补挂扩展。
- 提示分状态：未安装/已关闭/已损坏/已过期文案各异
  （`ModuleUnavailableException`），.py 源与字幕脚本入口弹可点击对话框
  直达模块页对应行（去下载/去开启/去重新下载），60 秒去重。
- 运行中关/删：PyLoader 每次取源/代理重新把关，立即回提示态；
  PythonExt 下次加载源摘 sys.path（已 import 的包重启才彻底消失）。
- 模块大小：旧 approxSizeBytes 为解压口径，虚报 52%–109%；现显示
  release asset 实际 zip 字节（按 ABI，运行时向当前 release 核对并缓存），
  已安装显示磁盘实际占用，两口径分开标注。

## 2026-12-21 真机根因：libpython 缺 DT_SONAME

- 现象：Python 模块已安装开启，.py 源首页空态报
  `UnsatisfiedLinkError: dlopen failed: library "libpython3.10.so" not
  found: needed by .../app_modules/python/libchaquopy_java.so in
  namespace clns-9`；非 py 源正常。
- 根因：Chaquopy 的 `libpython3.10.so` 没有 DT_SONAME（其余 8 个库
  都有）。在 APK 内时依赖方靠 linker 在 nativeLibraryDir 按文件名
  找到它；模块目录不在 linker 搜索路径里，按 DT_NEEDED 依赖顺序
  `System.load(绝对路径)` 预载后，依赖方按名字查已载入库因无
  SONAME 匹配不上。bootstrap/stdlib/requirements 扩展同样
  DT_NEEDED libpython3.10.so，只补这一处全链恢复。（当时同族审计
  称只有 libpython 一处缺失，后被推翻：libdovi_android.so 同样
  无 SONAME，python_ext 四件预载库此前不在检查内，见下两节。）
- 修复（当时）：打包时 `scripts/patch_elf_soname.py` 给 staging 里的
  libpython 补 DT_SONAME（追加 PT_LOAD 段放 dynamic/dynstr 副本，
  借 DT_FLAGS_1 槽位与 PT_GNU_STACK 程序头；幂等，失败 loud
  报错），manifest 的 size/sha256 按补后文件算。本地用 x86_64
  无 SONAME 库复现同一 dlopen 失败、补后依赖解析恢复；两 ABI
  实物补后 PT_DYNAMIC 解析核对 SONAME 正确。此打包步当晚已改
  patchelf 全库检查（见下节），脚本保留作手工工具、不再被构建调用。
- 旧模块自愈：`ModuleManager.getStatus` 对 python 模块查
  libpython 的 SONAME（chaquo `ElfSoname`），缺失判 CORRUPT，
  入口弹「已损坏」可点击提示直达模块页重新下载；`Platform`
  加载前同查，明确提示不抛裸 UnsatisfiedLinkError。用户装新版
  后需重新下载一次 Python 模块（约 15MB），之后 .py 源恢复。
- 同步上游注意：上游已于 2026-12-21 晚同修（见下节合并记录）；
  Python 版本变化时文件名与判定同步改。

## 2026-12-21 晚同步上游三笔（SONAME 全库检查 + 诊断）

上游同日三笔（7450253517 / eec5b68d7e / 8160d69322）已全量对齐合并：

- 打包 SONAME 检查改上游 patchelf 方案并扩到全部模块 .so：缺失补
  SONAME=文件名并校验，已有不动（MPV libmv*/libmw* 靠原 SONAME）。
  上游审计另发现 `libdovi_android.so` 同样无 SONAME（LibDovi 按名字
  loadLibrary 命中不了、静默降级），一并覆盖；fork 自研
  `scripts/patch_elf_soname.py` 打包步随之删除（脚本文件保留作
  无 patchelf 环境的手工工具）。例外：python_ext 的 site-packages
  扩展 .so 由 import 按路径加载，不做检查（上游无此模块，fork
  适配）；但其四件预载库（libgfortran.so.3/libc++_shared/libffi/
  libopenblas，被 numpy/cffi/openblas 按 DT_NEEDED 名字找）纳入
  检查，只这四件。判定以严格 ELF 解析为准：确认无 DT_SONAME 才补，
  读失败/工具出错/交叉校验不一致一律 loud 中止打包，绝不把读失败
  当缺失误改已有 SONAME（patchelf --print-soname 空输出分不开两者）。
- 旧模块自愈保留并扩到杜比视界与 Python 扩展：`ModuleManager.getStatus`
  对 python / dovi 查关键库 SONAME、python_ext 查四件预载库 SONAME
  非空（chaquo `PythonExt.state()` 同口径），缺失判 CORRUPT 引导
  重新下载（上游无此判定，只有文档提醒）。装新版后 Python、杜比
  视界与（若四件缺 SONAME）Python 扩展模块各需重新下载一次。
  杜比判损坏后播放降级 HDR10 基础层时弹「去重新下载」提示
  （DV7 P8.1 不可选、播放失败回落、DV5/DV7 HDR10 回落渲染器三面），
  进程内同状态只弹一次，取消后切集不重弹；未安装/已关闭不在
  播放面提示。
- spider 错误浮现上游版（PyLoader FailingSpider、Site/LiveViewModel
  放行 PyException/超时/LinkageError、SiteApi 空结果直接抛）与 fork
  -4/-5 已有同族（SpiderLoadErrors 登记+脱敏+负缓存、SiteApi 内容
  入口抛明错、四面显示原因、详情自动换源）合并：不引入
  FailingSpider 避免双报/短路自动换源；只补 fork 缺的两点——
  describe 对 Python traceback 取最后一行（异常类型+消息）、
  chaquo Spider/SiteApi 的 python-spider 诊断日志（init 成功/ext
  长度、home 返回长度/耗时/异常、解析后 types/list 计数；不记
  内容片段防 token 落日志）。

## 同步上游 bf0e37b9a0：PyObject is closed 与分类诊断（2026-12-22）

上游真机：百合DB源首页出内容后，实验室/本地源页触发「Python 源运行出错：
ValueError: PyObject is closed」，清数据后消失；随后分类出、内容区空状态无提示。

根因：同一 Python 对象在 Java 侧的全部引用是同一个 PyObject，close 一处其余
全部失效。chaquo Spider 此前在 toStr/toBool/proxy/依赖循环里 close 返回值——
bool 单例、小整数、脚本缓存复用的字符串/列表被关后下次拿到同一对象即抛；
Loader 非预载路径还 try-with-resources 关了 spider() 返回 tuple。修复：Spider/
Loader 统一不 close 任何 PyObject（GC 自动释放），接线测试钉住不许回来；
PyLoader 取用前淘汰已 destroy 的缓存实例并重建（放在负缓存判断之前）；
categoryContent 走 callLogged 记返回/异常，SiteApi 记分类解析计数。

合并取舍：上游分类第一页 Python 空列表无条件抛 ExtractException、SiteViewModel
guardDelivery 错误弹提示，与 fork 已有 emptySpiderHint（登记失败/自报 msg/
空白/连续空抛明错、四面显示原因）重叠，无条件抛会误报合法空分类、弹提示会与
空态原因双报，故不引入；分类真失败仍由 fork 明错链显示原因。

## 同步上游 4eb08df6fc：Toast 入口统一切主线程（2026-12-23）

上游真机：分类/详情错误文案没弹出来。代码对照：错误回调跑在后台执行器
线程，Notify.show 直接弹 Toast，而 Toast 必须在主线程；首页与搜索路径
都切了主线程，唯独这条没切，提示疑弹失败被吞（未真机证实）。修复在
Notify.show(String) 入口统一判断：非主线程 App.post 切回（fork 的
App.post 走主 Looper 的 Handler），全仓 Notify.show 调用一并受益，
不再逐处切。接线测试 NotifyMainThreadWiringTest 钉住。fork 无合并
取舍：与上游同形移植，仅包名适配；不记内容片段。
