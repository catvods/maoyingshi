package com.github.maoyingshi.osc.tv.module;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;

/**
 * 模块 ABI 必须按当前进程/安装包选，不能按设备首选 ABI：
 * arm64 设备装 32 位包时下 arm64 模块包会全错且旧校验照样通过。
 */
public class ModuleManagerAbiTest {

    @Test
    public void flavorWinsOverDeviceAbi() {
        // arm64 设备（SUPPORTED_ABIS 首位 arm64）装 32 位包：选 armeabi-v7a。
        assertEquals("armeabi-v7a", ModuleManager.resolveAbi(
                "armeabi_v7a", "/data/app/lib/arm", false,
                new String[]{"arm64-v8a", "armeabi-v7a"}));
        assertEquals("arm64-v8a", ModuleManager.resolveAbi(
                "arm64_v8a", "/data/app/lib/arm64", true,
                new String[]{"armeabi-v7a", "arm64-v8a"}));
    }

    @Test
    public void nativeLibDirFallback() {
        assertEquals("armeabi-v7a", ModuleManager.resolveAbi(
                "", "/data/app/~~x/base/lib/arm", false,
                new String[]{"arm64-v8a", "armeabi-v7a"}));
        assertEquals("arm64-v8a", ModuleManager.resolveAbi(
                null, "/data/app/lib/arm64", true,
                new String[]{"armeabi-v7a", "arm64-v8a"}));
    }

    @Test
    public void processBitnessFiltersDeviceAbis() {
        assertEquals("armeabi-v7a", ModuleManager.resolveAbi(
                "", "", false, new String[]{"arm64-v8a", "armeabi-v7a"}));
        assertEquals("arm64-v8a", ModuleManager.resolveAbi(
                "", "", true, new String[]{"armeabi-v7a", "arm64-v8a"}));
        assertEquals("armeabi-v7a", ModuleManager.resolveAbi("", "", false, null));
        assertEquals("arm64-v8a", ModuleManager.resolveAbi("", "", true, null));
    }

    @Test
    public void staleSonameDetectionAndResultMerge() {
        // 总包双旧包：只替换直连重试的那个结果，其余成功/失败
        // 原样保留，部分失败不被成功吞掉。
        List<ModuleInstaller.InstallResult> results = List.of(
                ModuleInstaller.InstallResult.ok("mpv"),
                ModuleInstaller.InstallResult.fail("python",
                        "libpython3.10.so 缺 SONAME（旧版组件包），已拒绝安装旧版组件包"),
                ModuleInstaller.InstallResult.fail("dovi",
                        "libdovi_android.so 缺 SONAME（旧版组件包），已拒绝安装旧版组件包"));
        assertTrue(ModuleManager.hasStaleSoname(results));
        assertFalse(ModuleManager.hasStaleSoname(
                List.of(ModuleInstaller.InstallResult.ok("mpv"))));

        // 跳过三态不算成功也不算旧包失败。
        ModuleInstaller.InstallResult skipped =
                ModuleInstaller.InstallResult.skipped("python_ext", "已并入");
        assertFalse(skipped.success);
        assertTrue(skipped.skipped);
        assertFalse(ModuleManager.hasStaleSoname(List.of(skipped)));

        List<ModuleInstaller.InstallResult> merged = ModuleManager.replaceResult(
                results, ModuleInstaller.InstallResult.ok("python"));
        assertEquals(3, merged.size());
        assertTrue(merged.get(0).success);
        assertTrue(merged.get(1).success);
        assertFalse(merged.get(2).success);
        assertTrue(merged.get(2).error.contains("SONAME"));
    }

    @Test
    public void legacyExtCleanupNames() {
        assertTrue(ModuleManager.isLegacyExtDownloadZipName(
                "2026.12.30-module-python_ext-arm64-v8a-560.zip"));
        assertFalse(ModuleManager.isLegacyExtDownloadZipName(
                "2026.12.30-module-python-arm64-v8a-560.zip"));
        assertFalse(ModuleManager.isLegacyExtDownloadZipName(null));
        assertTrue(ModuleInstaller.isMergedRetiredDirName(
                ".old-python_ext-merged-123-456"));
        assertFalse(ModuleInstaller.isMergedRetiredDirName(
                ".old-python-123456"));
        assertFalse(ModuleInstaller.isMergedRetiredDirName(null));
    }

    @Test
    public void downloadStateTryRegisterIsAtomicBusyGuard() {
        ModuleDownloadState state = ModuleDownloadState.get();
        ModuleProgress.CancellationToken token =
                new ModuleProgress.CancellationToken();
        assertTrue(state.tryRegister("import-test", token));
        try {
            // 已有导入在跑：下载/再导入登记不上。
            assertFalse(state.tryRegister("python",
                    new ModuleProgress.CancellationToken()));
            assertFalse(state.isEmpty());
        } finally {
            state.unregister("import-test");
        }
        assertTrue(state.isEmpty());
    }
}
