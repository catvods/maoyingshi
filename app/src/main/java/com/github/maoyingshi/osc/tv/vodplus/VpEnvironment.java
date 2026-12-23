package com.github.maoyingshi.osc.tv.vodplus;

import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;

import com.fongmi.vodplus.module.HostServices;
import com.fongmi.vodplus.module.ModuleEnvironment;
import com.fongmi.vodplus.module.ProxyHost;
import com.fongmi.vodplus.module.catalog.CatalogHost;
import com.fongmi.vodplus.module.font.FontHost;
import com.fongmi.vodplus.module.settings.ConfigHost;
import com.fongmi.vodplus.module.settings.SettingsHost;
import com.github.maoyingshi.osc.tv.App;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

/** 模块环境：文件/缓存/SP 按模块隔离命名，能力探测只报已实现项。 */
public final class VpEnvironment implements ModuleEnvironment {

    private static final Set<String> SUPPORTED = new HashSet<>(java.util.Arrays.asList(
            "catalog", "catalog.live", "history", "favorites", "events", "menus",
            "detail.slots", "detail.related.tabs", "content.handlers", "lifecycle",
            "dialogs", "dialogs.catalog", "navigation", "home", "config", "settings", "theme", "fonts"));

    private final VpRuntime runtime;
    private final VpStore.Record record;
    private final Context isolated;

    VpEnvironment(VpRuntime runtime, VpStore.Record record) {
        this.runtime = runtime;
        this.record = record;
        this.isolated = new IsolatedContext(App.get(), record.id, runtime.store());
    }

    @Override public String moduleId() { return record.id; }
    @Override public String abi() { return VpRuntime.abiDir(); }
    @Override public Context context() { return isolated; }
    @Override public File assetsDirectory() { return runtime.store().assetsDir(record.id); }
    @Override public File nativeDirectory() { return new File(runtime.store().nativeDir(record.id), VpRuntime.abiDir()); }
    @Override public File dataDirectory() { File d = runtime.store().dataDir(record.id); d.mkdirs(); return d; }
    @Override public File archive() { return runtime.store().packageDir(record.id); }
    @Override public HostServices host() { return runtime.hostServices(record.id); }
    @Override public boolean supports(String name) { return name != null && SUPPORTED.contains(name); }
    @Override public CatalogHost catalog() { return new VpCatalog(); }
    @Override public SettingsHost settings() { return new VpSettings(); }
    @Override public ConfigHost config() { return new VpConfig(record.id); }
    @Override public FontHost fonts() { return new VpFonts(); }
    @Override public ProxyHost proxy() { return null; }

    /** 隔离 Context：getFilesDir/getCacheDir/getSharedPreferences 落到模块数据目录。 */
    static final class IsolatedContext extends ContextWrapper {
        private final String moduleId;
        private final VpStore store;

        IsolatedContext(Context base, String moduleId, VpStore store) {
            super(base);
            this.moduleId = moduleId;
            this.store = store;
        }

        @Override public File getFilesDir() {
            File dir = new File(store.dataDir(moduleId), "files");
            dir.mkdirs();
            return dir;
        }

        @Override public File getCacheDir() {
            File dir = new File(store.dataDir(moduleId), "cache");
            dir.mkdirs();
            return dir;
        }

        @Override public File getDir(String name, int mode) {
            File dir = new File(store.dataDir(moduleId), "app_" + name);
            dir.mkdirs();
            return dir;
        }

        @Override public SharedPreferences getSharedPreferences(String name, int mode) {
            return super.getSharedPreferences("vodplus_" + moduleId + "_" + name, mode);
        }
    }
}
