package dalvik.system;

/**
 * 纯 JVM 单测替身：mockable android.jar 的 DexClassLoader 构造器只会抛
 * Stub!，而 JarLoaderCacheTest / LoaderNamespaceSlotTest 只需要一个能
 * 被 publish 进 loaders 表的占位实例（createSpiderInstance 已被覆写，
 * 不真正加载 dex）。与既有 android.text.TextUtils 等 test stub 同口径，
 * 只存在于 test 源集，不进 APK。
 */
public class DexClassLoader extends ClassLoader {

    public DexClassLoader(String dexPath, String optimizedDirectory,
                          String librarySearchPath, ClassLoader parent) {
        super(parent);
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        throw new ClassNotFoundException(name);
    }
}
