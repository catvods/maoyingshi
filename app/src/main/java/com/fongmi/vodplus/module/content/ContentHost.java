package com.fongmi.vodplus.module.content;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface ContentHost {
    java.lang.String handler();
    java.lang.String route();
    java.lang.String type();
    java.lang.String site();
    java.lang.String id();
    java.lang.String title();
    java.lang.String poster();
    org.json.JSONObject item();
    org.json.JSONObject queue(int a0, int a1) throws java.lang.Exception;
    org.json.JSONObject detail() throws java.lang.Exception;
    org.json.JSONObject resolve(java.lang.String a0, java.lang.String a1) throws java.lang.Exception;
    long progress();
    void saveProgress(long a0);
    com.fongmi.vodplus.module.content.MusicHost music();
    void openOriginal();
}
