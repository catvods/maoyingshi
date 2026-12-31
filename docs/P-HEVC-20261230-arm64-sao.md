# P-HEVC-20261230 ARM64 HEVC Main10 SAO NEON 验收记录（fork 侧）

上游 xinyonghuu/moyingshi 3986d940 同步进 fork 时（2026.12.31-2），
ARM64 `libmvcodec.so` 更新为 HEVC Main10 SAO NEON 优化版
（15,312,016 字节，SONAME 保留；ARMv7 未动）。来源与构建差异见
`third_party/patches/ffmpeg-hevc-sao-neon.patch`、
`scripts/build_mpv_native.sh` 与 `third_party/mpv-native-build.md`
的 2026-12-30 条目；SAO 正确性测试在 `scripts/tests/hevc_sao_neon.c`，
由 `scripts/test_hevc_sao_neon.sh` 运行。

fork 侧验收口径：

- 资产 SHA-256 与上游记录一致（见 mpv-native-build.md），
  `scripts/verify_mpv_native_assets.sh --require-elf` 在 CI 通过。
- MPV 组件内容版本随此库递增为 2（见 docs/app-modularization.md），
  已装旧 MPV 的用户升级后在「设置 → 组件」看到「可更新」，
  一键更新后新库生效；更新失败旧组件保留可用。
- 真机 HEVC Main10 播放帧率/功耗对比待用户设备验证，本文不
  记录未实测的性能数字。
