package com.github.maoyingshi.osc.tv.module;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class ModuleDefinitionTest {

    @Test
    public void allElevenModulesDefined() {
        // Python 运行时与扩展已合并成一个组件，旧 python_ext 不在表内。
        assertEquals(11, ModuleDefinition.ALL.size());
        assertNull(ModuleDefinition.byId("python_ext"));
        assertNotNull(ModuleDefinition.byId("python"));
        assertNotNull(ModuleDefinition.byId("nextlib"));
        Set<String> ids = new HashSet<>();
        for (ModuleDefinition definition : ModuleDefinition.ALL) {
            assertTrue("duplicate id: " + definition.id, ids.add(definition.id));
            assertNotNull(ModuleDefinition.byId(definition.id));
        }
    }

    @Test
    public void loadOrderIsSubsetOfFiles() {
        for (ModuleDefinition definition : ModuleDefinition.ALL) {
            for (String name : definition.loadOrder) {
                assertTrue(definition.id + " loadOrder not in files: " + name,
                        definition.files.contains(name));
            }
        }
    }

    @Test
    public void nativeModulesHaveLoadOrder_lutDoesNot() {
        assertTrue(ModuleDefinition.MPV.loadOrder.size() == 10);
        assertTrue(ModuleDefinition.VLC.loadOrder.size() == 3);
        assertTrue(ModuleDefinition.SHERPA.loadOrder.size() == 1);
        assertTrue(ModuleDefinition.DOVI.loadOrder.size() == 2);
        assertTrue(ModuleDefinition.IJK.loadOrder.size() == 3);
        assertTrue(ModuleDefinition.THUNDER.loadOrder.size() == 2);
        assertTrue(ModuleDefinition.LUT.loadOrder.isEmpty());
        assertTrue(ModuleDefinition.FONTS.loadOrder.isEmpty());
        assertTrue(ModuleDefinition.PYTHON.loadOrder.size() == 9);
        assertTrue(ModuleDefinition.NODE.loadOrder.size() == 2);
        assertTrue(ModuleDefinition.PYTHON.files.contains("chaquopy-assets.zip"));
        assertTrue(ModuleDefinition.NEXTLIB.loadOrder.size() == 7);
        // media3ext 依赖其余全部，必须最后预载。
        assertEquals("libmedia3ext.so",
                ModuleDefinition.NEXTLIB.loadOrder.get(ModuleDefinition.NEXTLIB.loadOrder.size() - 1));
    }

    @Test
    public void thunderLoadsStatFirst() {
        // readelf 实测：libxl_thunder_sdk.so 的 DT_NEEDED 含 libxl_stat.so，
        // stat 必须先预载，否则 thunder_sdk 加载失败。
        assertEquals("libxl_stat.so", ModuleDefinition.THUNDER.loadOrder.get(0));
        assertEquals("libxl_thunder_sdk.so", ModuleDefinition.THUNDER.loadOrder.get(1));
        assertEquals("libxl_stat.so", ModuleDefinition.THUNDER.files.get(0));
        assertEquals("libxl_thunder_sdk.so", ModuleDefinition.THUNDER.files.get(1));
    }

    @Test
    public void fontsModuleIsAssetOnly() {
        assertEquals("NotoSerifSC.ttf", ModuleDefinition.FONTS.files.get(0));
        assertEquals("LXGWWenKaiLite-Regular.ttf", ModuleDefinition.FONTS.files.get(1));
        assertEquals("module-fonts-arm64-v8a-560.zip",
                ModuleDefinition.FONTS.zipName("arm64-v8a", 560));
    }

    @Test
    public void vlcModuleBundlesLibcxxFirst() {
        // Stage 0 实测：libvlc.so 需要 libc++_shared.so，基础包拆走 VLC 后不再自带它，
        // 故 VLC 模块必须自带并先预载。
        assertEquals("libc++_shared.so", ModuleDefinition.VLC.loadOrder.get(0));
        assertEquals("libvlc.so", ModuleDefinition.VLC.loadOrder.get(1));
        assertEquals("libvlcjni.so", ModuleDefinition.VLC.loadOrder.get(2));
    }

    @Test
    public void pythonMergedKeyFilesIncludeExtPreloads() {
        // 合并组件关键文件表含扩展预载四件，旧运行时分包因此被拒收。
        assertTrue(ModuleDefinition.PYTHON.files.contains(
                "site-packages/chaquopy/lib/libopenblas.so"));
        assertTrue(ModuleDefinition.PYTHON.files.contains(
                "site-packages/chaquopy/lib/libgfortran.so.3"));
        assertEquals(14, ModuleDefinition.PYTHON.files.size());
    }

    @Test
    public void downloadSizesAreRealReleaseZipBytes() {
        // 2026.12.23-6 release asset 实测（560）：旧 approxSizeBytes 是解压口径，
        // 模块页虚报 52%–109%（如 Python 23MB vs zip 实际 15.1MB）。
        // 合并包兜底大小为旧运行时包与旧扩展包实测之和。
        assertEquals(27_398_478L, ModuleDefinition.PYTHON.downloadSizeBytes("arm64-v8a"));
        assertEquals(26_076_871L, ModuleDefinition.PYTHON.downloadSizeBytes("armeabi-v7a"));
        assertEquals(18_144_000L, ModuleDefinition.NODE.downloadSizeBytes("arm64-v8a"));
        assertEquals(17_872_786L, ModuleDefinition.NODE.downloadSizeBytes("armeabi-v7a"));
        assertEquals(20_543_562L, ModuleDefinition.MPV.downloadSizeBytes("arm64-v8a"));
        assertEquals(23_687_983L, ModuleDefinition.FONTS.downloadSizeBytes("arm64-v8a"));
        for (ModuleDefinition definition : ModuleDefinition.ALL) {
            assertTrue(definition.id + " arm64 size", definition.downloadSizeBytes("arm64-v8a") > 0);
            assertTrue(definition.id + " v7 size", definition.downloadSizeBytes("armeabi-v7a") > 0);
        }
        // 总包兜底与分包同源求和：新增模块只改分包表，总数自动跟上，
        // 不再出现总数停在旧模块数、模块页少报一整个模块的旧数。
        for (String abi : new String[]{"arm64-v8a", "armeabi-v7a"}) {
            long sum = 0L;
            for (ModuleDefinition definition : ModuleDefinition.ALL) {
                sum += definition.downloadSizeBytes(abi);
            }
            assertEquals(abi + " total", sum,
                    ModuleDefinition.totalBundleSizeBytes(abi));
        }
    }

    @Test
    public void unavailableMessagesDistinguishStates() {
        assertTrue(ModuleUnavailableException.message(ModuleDefinition.PYTHON,
                ModuleUnavailableException.State.NOT_INSTALLED).contains("未安装"));
        assertTrue(ModuleUnavailableException.message(ModuleDefinition.PYTHON,
                ModuleUnavailableException.State.DISABLED).contains("已关闭"));
        assertTrue(ModuleUnavailableException.message(ModuleDefinition.PYTHON,
                ModuleUnavailableException.State.CORRUPT).contains("已损坏"));
        assertTrue(ModuleUnavailableException.message(ModuleDefinition.PYTHON,
                ModuleUnavailableException.State.OUTDATED).contains("已过期"));
    }

    @Test
    public void corruptMessageCarriesReason() {
        // 损坏提示必须带具体原因，不再只有「已损坏」四个字。
        String withReason = ModuleUnavailableException.message(ModuleDefinition.PYTHON,
                ModuleUnavailableException.State.CORRUPT,
                "libpython3.10.so 缺 SONAME（旧版组件包）");
        assertTrue(withReason.contains("已损坏"));
        assertTrue(withReason.contains("原因：libpython3.10.so 缺 SONAME"));
        ModuleUnavailableException error = new ModuleUnavailableException(
                ModuleDefinition.PYTHON, ModuleUnavailableException.State.CORRUPT,
                "组件清单缺失或读不出", null);
        assertTrue(error.getMessage().contains("原因：组件清单缺失"));
        assertEquals("组件清单缺失或读不出", error.reason);
    }

    @Test
    public void zipNames() {
        assertEquals("module-mpv-arm64-v8a-560.zip",
                ModuleDefinition.MPV.zipName("arm64-v8a", 560));
        assertEquals("modules-all-arm64-v8a-560.zip",
                ModuleDefinition.totalBundleName("arm64-v8a", 560));
        assertNull(ModuleDefinition.byId("no-such-module"));
    }

    @Test
    public void contentVersionsOnlyMpvAdvanced() {
        // 只有 MPV 内容换代（HEVC 新库）递增到 2，其余保持 1：
        // 老已装包无 contentVersion 按 1 算，只有 MPV 提示可更新。
        assertEquals(2, ModuleDefinition.MPV.contentVersion);
        for (ModuleDefinition definition : ModuleDefinition.ALL) {
            if (definition != ModuleDefinition.MPV) {
                assertEquals(definition.id, 1, definition.contentVersion);
            }
        }
    }
}
