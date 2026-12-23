package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface HostServices {
    void log(java.lang.String a0, java.lang.String a1);
    java.lang.String request(java.lang.String a0, java.lang.String a1, java.util.Map<java.lang.String, java.lang.String> a2, java.lang.String a3) throws java.lang.Exception;
    void registerSource(com.fongmi.vodplus.module.ModuleSource a0);
    void removeSource(java.lang.String a0, java.lang.String a1);
    default void showModulePage(java.lang.String a0, java.lang.String a1, java.lang.String a2) {  }
}
