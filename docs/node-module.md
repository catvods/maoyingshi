# Node 模块（第 11 模块）

猫源 `index.js.md5` 接口的 Node.js 运行时，2026-12-23 收编为可选模块。
运行时本体（`:node` 子进程、bundle 下载/md5 缓存、CatSpider HTTP 适配）
此前已在 fork 内，`libnode.so` 由 NodeLib 首次用猫源时自下载到
`filesDir/node/<abi>/`（无哈希校验、不走模块页/开关/四态）。

## 现在

- 模块 id `node`，显示名 Node，文件 `libc++_shared.so` + `libnode.so`，
  loadOrder 同序（libnode DT_NEEDED libc++_shared，基础包已排除该库，
  自带一份与 MPV 模块同一 NDK 构建并先预载；libnode SONAME=libnode.so）。
- 打包：`app/build.gradle` 的 `stageNodeLib` 下载 nodejs-mobile 官方
  v18.20.4 整包（57MB）验 SHA-256
  `bd7321eaa1a7602fbe0bb87302df2d79d87835cf4363fbdd17c350dbb485c2af`，
  只抽当前 ABI 的 `bin/<abi>/libnode.so`（arm64 62,475,584 字节 /
  armeabi-v7a 58,720,948 字节，模块 zip arm64 18,144,000 /
  v7a 17,872,786 字节，2026.12.23-6 实测）。SONAME 检查同其他模块。
- 运行时：`NodeLib.ensure` 走 `ModuleManager.unavailableState(NODE)` 四态，
  未装/已关闭/损坏/过期返回明确文案引导去模块页，不崩、普通源照常；
  完好开启时 `ensureLoaded` 预载后经 NodeBridge dlopen 模块目录 libnode。
- 老用户回落：模块未装、开关开、旧 `filesDir` libnode 在时继续用旧文件，
  不用重下；开关关掉旧文件也不用。装了模块后以模块为准。
- 模块页开关/四态/镜像下载/总包/备份键 `module_enabled_node` 同其他模块。
- 基础包不涨（libnode 本就不在 APK）；release 多 2 个分包
  （module-node-arm64-v8a-560.zip / module-node-armeabi-v7a-560.zip），
  总包随之变大。assets 总数 27 → 29。

## 真机验

1. 未装 Node 模块开猫源（index.js.md5 接口）：明确提示去模块页下载 Node，
   普通源照常；模块页下载/开关/删除正常。
2. 装模块后 Node 接口出内容：首页/分类/详情/搜索/播放。
3. 关开关再开猫源：提示已关闭去开启；删模块回未装提示。
4. 老用户（旧 filesDir 有 libnode、未装模块）：猫源照常能用。
