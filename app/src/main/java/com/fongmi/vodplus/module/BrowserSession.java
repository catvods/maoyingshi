package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface BrowserSession extends java.lang.AutoCloseable {
    org.json.JSONObject open(java.lang.String a0, java.util.Map<java.lang.String, java.lang.String> a1, boolean a2, long a3) throws java.lang.Exception;
    java.lang.Object evaluate(java.lang.String a0, long a1) throws java.lang.Exception;
    org.json.JSONObject responseHeaders() throws java.lang.Exception;
    java.lang.String cookie(java.lang.String a0) throws java.lang.Exception;
    void visible(boolean a0) throws java.lang.Exception;
    boolean isVisible();
    void close();
}
