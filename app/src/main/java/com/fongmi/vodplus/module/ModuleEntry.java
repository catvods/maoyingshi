package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface ModuleEntry {
    public static final int API_VERSION = 11;
    public static final int MIN_SUPPORTED_VERSION = 3;
    void attach(com.fongmi.vodplus.module.ModuleEnvironment a0) throws java.lang.Exception;
    default com.fongmi.vodplus.module.CrawlerEngine engine() { return null; }
    default com.fongmi.vodplus.module.PageProvider pages() { return null; }
    default com.fongmi.vodplus.module.BrowserProvider browser() { return null; }
    default com.fongmi.vodplus.module.VpnSession createVpn() { return null; }
    default java.util.List<com.fongmi.vodplus.module.ModuleTab> tabs() { return null; }
    default void onProxySettingsChanged() {  }
    default void stopProxy() {  }
    default void onProxyEnabled() {  }
    default com.fongmi.vodplus.module.detail.DetailProvider detail() { return null; }
    default com.fongmi.vodplus.module.media.MediaResolver media() { return null; }
    default void onInstall() throws java.lang.Exception {  }
    default void onUpdate(int a0) throws java.lang.Exception {  }
    default void onEnable() throws java.lang.Exception {  }
    default void onHostReady() throws java.lang.Exception {  }
    default void onDisable() throws java.lang.Exception {  }
    default void onUninstall() throws java.lang.Exception {  }
    default com.fongmi.vodplus.module.ModulePage onContentOpen(com.fongmi.vodplus.module.content.ContentHost a0) { return null; }
    default void onContentClose(com.fongmi.vodplus.module.content.ContentHost a0) {  }
    default void close() throws java.lang.Exception {  }
}
