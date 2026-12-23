package com.fongmi.vodplus.module.navigation;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface NavigationHost {
    java.util.List<com.fongmi.vodplus.module.navigation.NavigationEntry> entries();
    void open(java.lang.String a0);
    void openLive(java.lang.String a0, java.lang.String a1);
    void showAll();
    boolean isDefaultHome();
    void setDefaultHome(boolean a0);
}
