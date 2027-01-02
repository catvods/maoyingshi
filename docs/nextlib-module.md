# nextlib 模块（Exo 软解，第十一个可选模块）

2027-01-02 同步上游 xinyonghuu/moyingshi 4c0b9e7b 时移植（上游第八模块，
fork 已有 10 个可选组件，故为第十一个）。背景：上游同步 beta 后
nextlib-media3ext 升到 0.21.0（ffmpeg 9.1），原生库翻倍，
上游手机 arm64 包 64.0MB → 73.0MB；fork 基础包同步瘦身。

## 拆的是什么

nextlib 是 Exo/Media3 的 FFmpeg 扩展（`io.github.anilbeesetti:nextlib-media3ext`，
本地 maven `third_party/maven`）。Java 代码留基础包，只拆 7 个原生库：
`libavutil.so`、`libswresample.so`、`libswscale.so`、`libavcodec.so`、
`libavformat.so`、`libass.so`、`libmedia3ext.so`
（arm64 未压缩约 17.2MB、APK 内压缩约 7.9MB；armeabi 压缩约 7.3MB）。
全部带 SONAME=文件名，打包 SONAME 检查照常覆盖。

## 没装时什么不能用

- Exo 硬解基本播放不受影响（平台 MediaCodec）。
- 丢 FFmpeg 视频软解：手动切软解时弹缺组件提示（请到设置→组件下载 Exo 软解）
  （手机/电视点播与直播、投屏页、TMDB 内嵌播放六处入口），不切过去。
- 丢硬解兜底：AVS2/AVS3、部分 HEVC profile 等平台无解码器的编码
  无视频轨（「解码器兜底」开着也兜不住），可能只有声音或报错。
- 丢 FFmpeg 音频兜底：DTS/DTS-HD、TrueHD、ALAC、AV3A、APE 等
  平台不支持的音频编码无声；AAC/MP3/AC3 等平台能解的不受影响。
- 自动回落软解、已存软解偏好等非手动路径不弹提示，只走平台解码器。

## 加载门（关键，别在同步时丢）

`ExoUtil.ensureNextlibLoaded()`：加 FFmpeg 音/视频渲染器前先
`ModuleManager.ensureLoaded(NEXTLIB)` 按 DT_NEEDED 顺序预载；
没装/开关关/加载失败就不加渲染器。原因：渲染器 `supportsFormat`
会调 `FfmpegLibrary.isAvailable()`，Media3 `LibraryLoader` 把首次
加载失败缓存整个进程——没装时先试加载，用户装好模块后本进程内
软解仍不可用。预载成功后 `loadLibrary("media3ext")` 按 SONAME
命中已加载库。同步上游动 ExoUtil 渲染器构建时逐个复核此门还在，
fork 的 b8-c0.yml 有 grep 守卫（Verify nextlib module gate 步）。

## 打包与发布

- `app/build.gradle`：packaging excludes 7 个 .so ×2 ABI；
  `moduleAar` 加 nextlib，从 AAR `jni/<abi>/` 收割打
  `module-nextlib-<abi>-560.zip`，总包随之含 8 个分包。
- b8-c0.yml 模块 zip 22 → 24（11 分包 ×2 ABI + 2 总包）；
  release 资产随之 +2。
- 组件页（设置 → 组件）多一行「Exo 软解」，在线下载/本地导入/
  删除/开关与现有十个组件同一套；总包一次装全 11 个。

## 未验项

真机未验（fork 同样）：不装模块硬解起播、切软解弹提示、装模块后软解起播、
AVS3/DTS 源兜底、删模块后回落。装模块后不重启 App 直接切软解
应可用（预载门失败不缓存），待真机确认。
