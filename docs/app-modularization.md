# 陌奥影视可选组件（模块化）分发设计

基础包只带 EXO 等必需部分，播放内核与大体积可选功能拆成组件 zip，
随 GitHub release 分发，应用内在「设置 → 组件」下载/更新/删除。
组件与 App 以 versionCode 绑定（当前恒 560），zip 文件名
`module-<id>-<abi>-<versionCode>.zip`，总包
`modules-all-<abi>-<versionCode>.zip` 内含全部分包与
`total-manifest.json`。下载走镜像链 + 直连兜底，安装走同一条
校验路径（清单、逐文件大小与 sha256、SONAME、关键文件），
暂存校验通过后原子换位，失败保留已装组件可用。

## 组件总表

| id | 名称 | 内容版本 | 说明 |
|---|---|---|---|
| mpv | MPV | 2 | mpv 内核全套 .so；第 2 代为 HEVC Main10 SAO NEON 新 libmvcodec.so（arm64，2026.12.31-2 起） |
| vlc | VLC | 1 | VLC 内核 |
| sherpa | 实时字幕 | 1 | Sherpa-ONNX |
| dovi | 杜比视界 | 1 | DV 渲染器 |
| ijk | ijk | 1 | ijk 内核 |
| lut | LUT 预设 | 1 | .cube 预设包 |
| thunder | 迅雷 | 1 | 磁力/电驴引擎 |
| fonts | 标题字体 | 1 | 衬线/文楷字体包 |
| python | Python | 1 | Chaquopy 运行时 + 扩展合并包，只下一次 |
| node | Node | 1 | Node.js 运行时 |

定义以 `ModuleDefinition` 为准（文件清单、预载顺序、体积兜底值），
本表只作索引。

## 内容版本（contentVersion）

versionCode 跨日期版不变（恒 560），组件内容在同一 versionCode
下换代时，已装判定若只看版本范围就收不到新组件。因此每个组件有
独立的内容版本：

- 期望值写在 `ModuleDefinition.contentVersion`，打包时
  `app/build.gradle` 的 `moduleContentVersions` 把同一数值写进
  zip 内 `manifest.json` 的 `contentVersion` 字段（总包清单同样
  带），两处必须一致。
- 已装组件的清单落盘在组件目录，本地记录即已装内容版本。
- 无 `contentVersion` 字段的旧包（2026.12.31-2 及更早）一律按
  第 1 代算：只有内容真换代、期望值大于 1 的组件会在组件页
  显示「可更新」，其余组件不误报、不用白下载。
- 可更新的已装组件照常可用（不判过期/损坏）；点行「更新组件」
  走原下载链（镜像/直连、断点续传），新包校验通过后原子替换，
  下载或校验失败保留旧组件可用。关开关、损坏、过期状态不因此
  改变：损坏/过期仍走重新下载，关着的可更新组件点行也能更新
  且不擅自打开开关。
- 内容版本低于期望的旧包（镜像缓存或本地旧文件）在安装校验时
  被拒收并保留现有组件，下载路径据此绕镜像直连重下；总包里
  只有个别分包是旧包时只单独重下那几个，不重下整个总包。
