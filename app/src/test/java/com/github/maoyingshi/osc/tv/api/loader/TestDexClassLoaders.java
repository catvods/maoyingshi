package com.github.maoyingshi.osc.tv.api.loader;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import dalvik.system.DexClassLoader;

/**
 * 纯 JVM 单测用的占位 DexClassLoader 工厂。
 *
 * <p>不能再用 test 源集里的 {@code dalvik.system.DexClassLoader} 替身类：
 * AGP 把 mockable android.jar 做成 system module image，{@code dalvik.system}
 * 已存在于 {@code java.base}，同包替身源码编译直接报
 * {@code package exists in another module: java.base}，整个 unit test
 * 源集编译失败（Module JVM unit tests job 因此长期红）。
 *
 * <p>mockable jar 的 DexClassLoader 构造器只会抛 Stub!，而用例只需要
 * 一个能被 publish 进 loaders 表的占位实例（createSpiderInstance 已被
 * 覆写，不真正加载 dex），故用 Unsafe.allocateInstance 跳过构造器
 * 分配实例：类型真实、身份独立，不碰任何字段与 native。
 */
final class TestDexClassLoaders {

    private TestDexClassLoaders() {
    }

    static DexClassLoader create() {
        try {
            Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
            Field theUnsafe = unsafeClass.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            Object unsafe = theUnsafe.get(null);
            Method allocate = unsafeClass.getMethod("allocateInstance", Class.class);
            return (DexClassLoader) allocate.invoke(unsafe, DexClassLoader.class);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("无法分配占位 DexClassLoader", e);
        }
    }
}
