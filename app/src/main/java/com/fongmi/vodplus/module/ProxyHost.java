package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface ProxyHost {
    public static final java.lang.String PREFERENCES = "proxy";
    public static final java.lang.String PORT = "port";
    public static final java.lang.String BYPASS = "bypass";
    public static final int DEFAULT_PORT = 7890;
    int port();
    boolean enabled();
    java.util.Map<java.lang.String, java.lang.String> scopes();
    java.util.Set<java.lang.String> excluded();
    void exclude(java.util.Set<java.lang.String> a0);
    void resumeInternal(boolean a0);
    void connected(int a0, boolean a1);
    void disconnected();
}
