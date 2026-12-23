package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface ModuleEnvironment {
    java.lang.String moduleId();
    java.lang.String abi();
    android.content.Context context();
    java.io.File assetsDirectory();
    java.io.File nativeDirectory();
    java.io.File dataDirectory();
    default java.io.File archive() { return null; }
    com.fongmi.vodplus.module.HostServices host();
    default boolean supports(java.lang.String a0) { return false; }
    default com.fongmi.vodplus.module.catalog.CatalogHost catalog() { return null; }
    default com.fongmi.vodplus.module.settings.SettingsHost settings() { return null; }
    default com.fongmi.vodplus.module.settings.ConfigHost config() { return null; }
    default com.fongmi.vodplus.module.font.FontHost fonts() { return null; }
    default com.fongmi.vodplus.module.ProxyHost proxy() { return null; }
}
