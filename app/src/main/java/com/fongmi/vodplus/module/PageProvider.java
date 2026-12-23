package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface PageProvider {
    com.fongmi.vodplus.module.ModulePage create(java.lang.String a0, java.lang.String a1);
    default java.lang.String settingsRoute() { return null; }
    default java.lang.String homeRoute(java.lang.String a0) { return null; }
    default boolean supportsVodPlacement() { return false; }
    default boolean settingsAsSheet() { return false; }
    default boolean opensAsSheet(java.lang.String a0) { return false; }
    default boolean supportsSourceDetail() { return false; }
}
