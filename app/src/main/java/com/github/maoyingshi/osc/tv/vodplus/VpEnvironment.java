package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.database.DatabaseErrorHandler;
import android.database.sqlite.SQLiteDatabase;
import android.os.Build;
import android.view.Display;

import com.fongmi.vodplus.module.HostServices;
import com.fongmi.vodplus.module.ModuleEnvironment;
import com.fongmi.vodplus.module.ModuleTasks;
import com.fongmi.vodplus.module.ProxyHost;
import com.fongmi.vodplus.module.VpnRestore;
import com.fongmi.vodplus.module.catalog.CatalogHost;
import com.fongmi.vodplus.module.font.FontHost;
import com.fongmi.vodplus.module.settings.ConfigHost;
import com.fongmi.vodplus.module.settings.SettingsHost;
import com.github.maoyingshi.osc.tv.App;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 模块环境：文件/缓存/SP/DB 按模块隔离，能力探测只报已实现项。 */
public final class VpEnvironment implements ModuleEnvironment {

    // 只声明已实现并接线的能力（contracts.json 全表逐项核对，见 REPORT）。
    private static final Set<String> SUPPORTED = new HashSet<>(java.util.Arrays.asList(
            "tasks", "network.events", "lifecycle.visibility", "slots",
            "page.toolbar", "page.edgeToEdge", "vpn.restore",
            "ui.themeColors", "skin.exclusive",
            "content.handlers", "lifecycle", "config.module",
            "dialogs", "dialogs.catalog", "dialogs.detail",
            "catalog", "catalog.live", "history", "favorites",
            "settings", "config", "theme", "menus",
            "media.push.series", "media.resolve", "navigation", "home",
            "events", "fonts", "detail.related.tabs", "detail.recommendations",
            "detail.comment.actions", "detail.slots", "detail.playback",
            "detail.trailer", "detail.content", "detail.sheet", "artwork.palette"));

    private final VpRuntime runtime;
    private final VpStore.Record record;
    private final VpRuntime.Loaded loaded;
    private final Context isolated;

    VpEnvironment(VpRuntime runtime, VpStore.Record record) {
        this(runtime, record, null);
    }

    VpEnvironment(VpRuntime runtime, VpStore.Record record, VpRuntime.Loaded loaded) {
        this.runtime = runtime;
        this.record = record;
        this.loaded = loaded;
        this.isolated = new IsolatedContext(App.get(), record.id, runtime.store(), false);
    }

    @Override public String moduleId() { return record.id; }
    @Override public String abi() { return VpRuntime.abiDir(); }
    @Override public Context context() { return isolated; }
    @Override public File assetsDirectory() { return runtime.store().assetsDir(record.id); }
    @Override public File nativeDirectory() { return new File(runtime.store().nativeDir(record.id), VpRuntime.abiDir()); }
    @Override public File dataDirectory() { return IsolatedContext.ensureDir(runtime.store().dataDir(record.id)); }
    @Override public File archive() {
        File archive = runtime.store().archiveFile(record.id);
        return archive.isFile() ? archive : runtime.store().packageDir(record.id);
    }
    @Override public HostServices host() { return runtime.hostServices(record.id); }
    @Override public boolean supports(String name) { return name != null && SUPPORTED.contains(name); }
    @Override public CatalogHost catalog() { return new VpCatalog(); }
    @Override public SettingsHost settings() { return new VpSettings(record.manifest); }
    @Override public ConfigHost config() { return new VpConfig(record.id, record.manifest); }
    @Override public FontHost fonts() { return new VpFonts(); }
    @Override public ModuleTasks tasks() {
        if (loaded == null || loaded.tasks == null) {
            throw new UnsupportedOperationException("模块任务作用域未就绪");
        }
        return loaded.tasks;
    }

    @Override public VpnRestore vpn() {
        return new VpnRestore() {
            private boolean current() {
                return loaded != null && runtime.loaded(record.id) == loaded
                        && record.enabled && record.manifest.lifecycle
                        && record.manifest.hasKind("vpn");
            }
            @Override public boolean isAuthorized() {
                try { return current() && android.net.VpnService.prepare(App.get()) == null; }
                catch (RuntimeException e) { return false; }
            }
            @Override public boolean isRunning() { return current() && VpVpnService.isRunning(record.id); }
            @Override public boolean isAllowed() {
                return current() && VpVpnPolicy.allowed(record.id, record.fingerprint);
            }
            @Override public Result restore(android.os.Bundle options) {
                if (!current()) return Result.DISABLED;
                return VpVpnService.restore(record.id, record.fingerprint,
                        options == null ? new android.os.Bundle() : new android.os.Bundle(options));
            }
            @Override public void stop() { if (current()) VpVpnService.stop(record.id); }
        };
    }

    @Override public ProxyHost proxy() {
        if (!record.manifest.hasKind("proxy")) {
            throw new UnsupportedOperationException("模块未声明 proxy 能力");
        }
        return new VpProxy(record.id, isolated);
    }

    /**
     * 隔离 Context：所有文件/SP/DB/目录入口按模块隔离，不经 ContextWrapper
     * 落到宿主应用目录。语义映射：files/databases/app_* 进模块 data/
     * （卸载保留）；cache/code_cache/external_cache 进宿主 cacheDir 下的
     * 模块子目录（系统清缓存可清、模块卸载时删）；no_backup 进宿主
     * noBackupFilesDir 模块子目录（不进备份）；external_files/obb/media
     * 进宿主对应外部目录的模块子目录（外部不可用时回落 data/）。
     * 继承 Application 使 (Application) getApplicationContext() 强转不崩。
     */
    static final class IsolatedContext extends Application {
        private final String moduleId;
        private final VpStore store;
        private final boolean deviceProtected;
        private boolean legacyDirsMigrated;

        IsolatedContext(Context base, String moduleId, VpStore store, boolean deviceProtected) {
            attachBaseContext(base);
            this.moduleId = moduleId;
            this.store = store;
            this.deviceProtected = deviceProtected;
        }

        private Context base() { return getBaseContext(); }

        @Override public Context getApplicationContext() { return this; }

        /** 不暴露宿主 base，避免模块 unwrap 后绕过隔离。 */
        @Override public Context getBaseContext() {
            // attachBaseContext 期间字段未就绪时 super 返回真实 base 供内部使用；
            // 对外调用（构造完成后）返回 this。内部取 base 走 super。
            return moduleId == null ? super.getBaseContext() : this;
        }

        private Context host() { return super.getBaseContext(); }

        @Override public boolean isDeviceProtectedStorage() { return deviceProtected; }

        // ---- 目录根 ----
        private File dataRoot() { return ensureDir(store.dataDir(moduleId)); }

        /** 设备保护存储：落宿主 device-protected 区模块子目录，保留未解锁可用语义。 */
        private File protectedRoot() {
            Context dp = host().createDeviceProtectedStorageContext();
            return ensureDir(new File(new File(dp.getFilesDir(), "vodplus"), moduleId));
        }

        private File persistentRoot() { return deviceProtected ? protectedRoot() : dataRoot(); }

        private File cacheRoot() {
            if (deviceProtected) return ensureDir(new File(protectedRoot(), "cache"));
            return ensureDir(new File(new File(host().getCacheDir(), "vodplus"), moduleId));
        }

        private File noBackupRoot() {
            if (deviceProtected) return ensureDir(new File(protectedRoot(), "no_backup"));
            return ensureDir(new File(new File(host().getNoBackupFilesDir(), "vodplus"), moduleId));
        }

        static File ensureDir(File dir) {
            if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
                throw new IllegalStateException("模块目录创建失败: " + dir);
            }
            return dir;
        }

        /** 子路径必须留在 root 内，防 ../ 逃逸到其他模块/宿主目录。 */
        private static File child(File root, String name) {
            if (name == null || name.isEmpty()) return root;
            File f = new File(root, name);
            try {
                String rootPath = root.getCanonicalPath();
                String path = f.getCanonicalPath();
                if (!path.equals(rootPath) && !path.startsWith(rootPath + File.separator)) {
                    throw new IllegalArgumentException("路径超出模块目录: " + name);
                }
            } catch (IOException e) {
                throw new IllegalArgumentException("路径无效: " + name, e);
            }
            return f;
        }

        // ---- 旧数据迁移（不覆盖新、幂等）----
        /**
         * c395 版把 cache/no_backup/external_* 收进 data/，语义不对：
         * 首次取目录时把 data/ 下旧位置迁到语义位置，逐文件不覆盖已存在
         * 的新文件，迁完删旧目录；失败不删旧、下次重试。
         */
        private synchronized void migrateLegacyDirs() {
            if (legacyDirsMigrated || deviceProtected) return;
            legacyDirsMigrated = true;
            File data = store.dataDir(moduleId);
            if (!data.isDirectory()) return;
            moveTreeIfAbsent(new File(data, "cache"), new File(cacheRoot(), "cache"));
            moveTreeIfAbsent(new File(data, "code_cache"), new File(cacheRoot(), "code_cache"));
            moveTreeIfAbsent(new File(data, "external_cache"), new File(cacheRoot(), "external_cache"));
            moveTreeIfAbsent(new File(data, "no_backup"), new File(noBackupRoot(), "files"));
            File ext = externalRootOrNull();
            if (ext != null) {
                moveTreeIfAbsent(new File(data, "external_files"), ext);
            }
        }

        /** 逐文件复制（目标已存在则保留目标），全部成功后删源；任一失败保留源待重试。 */
        private static void moveTreeIfAbsent(File src, File dst) {
            if (!src.isDirectory()) return;
            boolean ok = copyTreeIfAbsent(src, dst);
            if (ok) VpStore.deleteTree(src);
        }

        private static boolean copyTreeIfAbsent(File src, File dst) {
            if (src.isDirectory()) {
                try { ensureDir(dst); } catch (RuntimeException e) { return false; }
                File[] children = src.listFiles();
                if (children == null) return false;
                boolean ok = true;
                for (File c : children) ok &= copyTreeIfAbsent(c, new File(dst, c.getName()));
                return ok;
            }
            if (dst.exists()) return true; // 不覆盖新数据
            File parent = dst.getParentFile();
            if (parent != null) {
                try { ensureDir(parent); } catch (RuntimeException e) { return false; }
            }
            File tmp = new File(parent, dst.getName() + ".migrating");
            try (InputStream in = new FileInputStream(src);
                 OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            } catch (IOException e) {
                tmp.delete();
                return false;
            }
            if (dst.exists()) { tmp.delete(); return true; }
            if (!tmp.renameTo(dst)) { tmp.delete(); return false; }
            return true;
        }

        private File marker(String key) {
            return new File(ensureDir(new File(dataRoot(), ".migration")), key);
        }

        private boolean migrated(String key) { return marker(key).isFile(); }

        private void markMigrated(String key) {
            try (FileOutputStream out = new FileOutputStream(marker(key))) {
                out.write('1');
            } catch (IOException ignored) {
                // 标记失败下次会重试迁移，复制本身不覆盖新数据，无害
            }
        }

        private static String hash(String s) {
            try {
                byte[] d = MessageDigest.getInstance("SHA-256")
                        .digest(s.getBytes(StandardCharsets.UTF_8));
                StringBuilder b = new StringBuilder();
                for (int i = 0; i < 8; i++) b.append(String.format("%02x", d[i]));
                return b.toString();
            } catch (Exception e) {
                return Integer.toHexString(s.hashCode());
            }
        }

        /**
         * c395 之前模块经 getApplicationContext() 落宿主目录的旧数据：
         * 整目录无法区分宿主自有文件，只按模块实际请求的名称迁移单个
         * 文件/DB/SP/getDir（名称驱动、可识别），不覆盖新位置，标记
         * 幂等（删新文件后不复活），旧位置保留不动（可能是宿主自有）。
         */
        private void migrateLegacyFile(String kind, String name, File legacy, File target) {
            if (deviceProtected || target.exists()) return;
            String key = kind + "_" + hash(name);
            if (migrated(key)) return;
            if (legacy.isFile()) {
                if (copyTreeIfAbsent(legacy, target)) markMigrated(key);
            } else if (legacy.isDirectory()) {
                if (copyTreeIfAbsent(legacy, target)) markMigrated(key);
            } else {
                markMigrated(key); // 旧位置无此数据，以后不再查
            }
        }

        // ---- 持久目录 ----
        @Override public File getDataDir() { return persistentRoot(); }

        @Override public File getFilesDir() {
            migrateLegacyDirs();
            return ensureDir(new File(persistentRoot(), "files"));
        }

        @Override public File getDir(String name, int mode) {
            checkFileName(name);
            File dir = child(persistentRoot(), "app_" + name);
            if (!deviceProtected) {
                // 旧位置：宿主 app_<name>（经 getApplicationContext 落入）
                File legacy = new File(host().getDataDir(), "app_" + name);
                migrateLegacyFile("dir", name, legacy, dir);
            }
            return ensureDir(dir);
        }

        @Override public File getNoBackupFilesDir() {
            migrateLegacyDirs();
            return ensureDir(new File(noBackupRoot(), "files"));
        }

        // ---- 缓存目录 ----
        @Override public File getCacheDir() {
            migrateLegacyDirs();
            return ensureDir(new File(cacheRoot(), "cache"));
        }

        @Override public File getCodeCacheDir() {
            migrateLegacyDirs();
            return ensureDir(new File(cacheRoot(), "code_cache"));
        }

        @Override public File getExternalCacheDir() {
            migrateLegacyDirs();
            // 外部缓存语义是可清缓存：与 cache 同根不同子目录，系统清缓存一并清
            return ensureDir(new File(cacheRoot(), "external_cache"));
        }

        @Override public File[] getExternalCacheDirs() {
            return new File[]{getExternalCacheDir()};
        }

        // ---- 外部目录 ----
        private File externalRootOrNull() {
            if (deviceProtected) return null;
            File ext = host().getExternalFilesDir(null);
            if (ext == null) return null;
            return new File(new File(ext, "vodplus"), moduleId);
        }

        @Override public File getExternalFilesDir(String type) {
            migrateLegacyDirs();
            File root = externalRootOrNull();
            if (root == null) root = new File(dataRoot(), "external_files");
            return ensureDir(child(root, type));
        }

        @Override public File[] getExternalFilesDirs(String type) {
            return new File[]{getExternalFilesDir(type)};
        }

        @Override public File getObbDir() {
            File obb = deviceProtected ? null : host().getObbDir();
            File root = obb == null ? new File(dataRoot(), "obb")
                    : new File(new File(obb, "vodplus"), moduleId);
            return ensureDir(root);
        }

        @Override public File[] getObbDirs() {
            return new File[]{getObbDir()};
        }

        @Override public File[] getExternalMediaDirs() {
            List<File> out = new ArrayList<>();
            if (!deviceProtected && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                File[] media = host().getExternalMediaDirs();
                if (media != null) {
                    for (File m : media) {
                        if (m != null) out.add(ensureDir(
                                new File(new File(m, "vodplus"), moduleId)));
                    }
                }
            }
            if (out.isEmpty()) out.add(ensureDir(new File(getExternalFilesDir(null), "media")));
            return out.toArray(new File[0]);
        }

        // ---- SharedPreferences ----
        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            if (name == null || name.isEmpty()) throw new IllegalArgumentException("name 为空");
            String prefixed = "vodplus_" + moduleId + "_" + name;
            SharedPreferences prefs = host().getSharedPreferences(prefixed, mode);
            if (!deviceProtected) migrateLegacyPrefs(name, prefs);
            return prefs;
        }

        /** 旧位置：宿主 shared_prefs/<name>.xml（未加模块前缀）。逐键不覆盖新值。 */
        private void migrateLegacyPrefs(String name, SharedPreferences prefs) {
            String key = "sp_" + hash(name);
            if (migrated(key)) return;
            File legacyFile = new File(new File(host().getDataDir(), "shared_prefs"),
                    name + ".xml");
            if (!legacyFile.isFile()) { markMigrated(key); return; }
            SharedPreferences legacy = host().getSharedPreferences(name, Context.MODE_PRIVATE);
            Map<String, ?> all = legacy.getAll();
            SharedPreferences.Editor editor = prefs.edit();
            boolean changed = false;
            for (Map.Entry<String, ?> e : all.entrySet()) {
                if (prefs.contains(e.getKey())) continue; // 不覆盖新值
                Object v = e.getValue();
                if (v instanceof String) editor.putString(e.getKey(), (String) v);
                else if (v instanceof Set) {
                    @SuppressWarnings("unchecked")
                    Set<String> set = (Set<String>) v;
                    editor.putStringSet(e.getKey(), new HashSet<>(set));
                } else if (v instanceof Integer) editor.putInt(e.getKey(), (Integer) v);
                else if (v instanceof Long) editor.putLong(e.getKey(), (Long) v);
                else if (v instanceof Float) editor.putFloat(e.getKey(), (Float) v);
                else if (v instanceof Boolean) editor.putBoolean(e.getKey(), (Boolean) v);
                else continue;
                changed = true;
            }
            if (!changed || editor.commit()) markMigrated(key);
        }

        @Override public boolean moveSharedPreferencesFrom(Context sourceContext, String name) {
            // 只允许模块内部搬移，拒绝把宿主/其他模块的 SP 搬进来
            if (!(sourceContext instanceof IsolatedContext)) return false;
            IsolatedContext src = (IsolatedContext) sourceContext;
            if (!moduleId.equals(src.moduleId)) return false;
            SharedPreferences from = src.getSharedPreferences(name, Context.MODE_PRIVATE);
            SharedPreferences to = getSharedPreferences(name, Context.MODE_PRIVATE);
            if (from == to) return true;
            return false;
        }

        // ---- 数据库 ----
        private File databasesDir() {
            return ensureDir(new File(persistentRoot(), "databases"));
        }

        @Override public File getDatabasePath(String name) {
            if (name == null || name.isEmpty()) throw new IllegalArgumentException("name 为空");
            File target = child(databasesDir(), name);
            if (!deviceProtected && !target.exists()) {
                File legacy = new File(new File(host().getDataDir(), "databases"), name);
                migrateLegacyFile("db", name, legacy, target);
                // WAL/journal 伴随文件一并迁，避免新库配旧日志
                for (String suffix : new String[]{"-wal", "-shm", "-journal"}) {
                    migrateLegacyFile("db" + suffix, name + suffix,
                            new File(legacy.getPath() + suffix),
                            new File(target.getPath() + suffix));
                }
            }
            File parent = target.getParentFile();
            if (parent != null) ensureDir(parent);
            return target;
        }

        @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode,
                SQLiteDatabase.CursorFactory factory) {
            return openOrCreateDatabase(name, mode, factory, null);
        }

        @Override public SQLiteDatabase openOrCreateDatabase(String name, int mode,
                SQLiteDatabase.CursorFactory factory, DatabaseErrorHandler errorHandler) {
            if (name == null) return SQLiteDatabase.create(factory);
            File path = getDatabasePath(name);
            int flags = SQLiteDatabase.CREATE_IF_NECESSARY;
            if ((mode & Context.MODE_ENABLE_WRITE_AHEAD_LOGGING) != 0) {
                flags |= SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING;
            }
            return SQLiteDatabase.openDatabase(path.getPath(), factory, flags, errorHandler);
        }

        @Override public String[] databaseList() {
            String[] names = databasesDir().list();
            if (names == null) return new String[0];
            List<String> out = new ArrayList<>();
            for (String n : names) {
                if (n.endsWith("-journal") || n.endsWith("-wal") || n.endsWith("-shm")) continue;
                if (new File(databasesDir(), n).isFile()) out.add(n);
            }
            return out.toArray(new String[0]);
        }

        @Override public boolean deleteDatabase(String name) {
            if (name == null || name.isEmpty()) return false;
            File db = child(databasesDir(), name);
            boolean deleted = !db.exists() || db.delete();
            for (String suffix : new String[]{"-wal", "-shm", "-journal"}) {
                new File(db.getPath() + suffix).delete();
            }
            return deleted && !db.exists();
        }

        @Override public boolean moveDatabaseFrom(Context sourceContext, String name) {
            if (!(sourceContext instanceof IsolatedContext)) return false;
            IsolatedContext src = (IsolatedContext) sourceContext;
            if (!moduleId.equals(src.moduleId)) return false;
            File from = src.getDatabasePath(name);
            File to = getDatabasePath(name);
            if (from.equals(to)) return true;
            if (!from.isFile() || to.exists()) return false;
            return copyTreeIfAbsent(from, to);
        }

        // ---- 文件 API ----
        private static void checkFileName(String name) {
            if (name == null || name.isEmpty() || name.contains(File.separator)) {
                throw new IllegalArgumentException("文件名不能含路径分隔符: " + name);
            }
        }

        @Override public FileOutputStream openFileOutput(String name, int mode)
                throws FileNotFoundException {
            checkFileName(name);
            if ((mode & (Context.MODE_WORLD_READABLE | Context.MODE_WORLD_WRITEABLE)) != 0) {
                throw new SecurityException("MODE_WORLD_* 已被 Android 禁用");
            }
            File dir = getFilesDir();
            File target = new File(dir, name);
            if (!target.exists() && !deviceProtected) {
                migrateLegacyFile("file", name, new File(host().getFilesDir(), name), target);
            }
            return new FileOutputStream(target, (mode & Context.MODE_APPEND) != 0);
        }

        @Override public FileInputStream openFileInput(String name)
                throws FileNotFoundException {
            checkFileName(name);
            File target = new File(getFilesDir(), name);
            if (!target.exists() && !deviceProtected) {
                migrateLegacyFile("file", name, new File(host().getFilesDir(), name), target);
            }
            return new FileInputStream(target);
        }

        @Override public boolean deleteFile(String name) {
            checkFileName(name);
            File target = new File(getFilesDir(), name);
            if (!target.exists() && !deviceProtected) {
                // 先迁后删并留标记，旧位置文件不会在下次读取时复活
                migrateLegacyFile("file", name, new File(host().getFilesDir(), name), target);
            }
            return target.delete();
        }

        @Override public String[] fileList() {
            String[] names = getFilesDir().list();
            return names == null ? new String[0] : names;
        }

        // ---- 派生 Context：保持隔离 ----
        @Override public Context createDeviceProtectedStorageContext() {
            if (deviceProtected) return this;
            return new IsolatedContext(host().createDeviceProtectedStorageContext(),
                    moduleId, store, true);
        }

        @Override public Context createConfigurationContext(Configuration overrideConfiguration) {
            return new IsolatedContext(host().createConfigurationContext(overrideConfiguration),
                    moduleId, store, deviceProtected);
        }

        @Override public Context createDisplayContext(Display display) {
            return new IsolatedContext(host().createDisplayContext(display),
                    moduleId, store, deviceProtected);
        }

        @Override public Context createWindowContext(int type, android.os.Bundle options) {
            return new IsolatedContext(host().createWindowContext(type, options),
                    moduleId, store, deviceProtected);
        }

        @Override public Context createContextForSplit(String splitName)
                throws android.content.pm.PackageManager.NameNotFoundException {
            return new IsolatedContext(host().createContextForSplit(splitName),
                    moduleId, store, deviceProtected);
        }

        @Override public Context createPackageContext(String packageName, int flags)
                throws android.content.pm.PackageManager.NameNotFoundException {
            // 其他包的 Context 不是模块存储入口，原样返回宿主结果；
            // 请求宿主自身包名时返回隔离 Context，防绕过。
            if (packageName != null && packageName.equals(host().getPackageName())) return this;
            return host().createPackageContext(packageName, flags);
        }

        @Override public Context createAttributionContext(String attributionTag) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                return new IsolatedContext(host().createAttributionContext(attributionTag),
                        moduleId, store, deviceProtected);
            }
            return this;
        }
    }
}
