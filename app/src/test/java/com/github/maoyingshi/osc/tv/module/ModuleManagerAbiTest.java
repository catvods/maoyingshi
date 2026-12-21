package com.github.maoyingshi.osc.tv.module;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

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
}
