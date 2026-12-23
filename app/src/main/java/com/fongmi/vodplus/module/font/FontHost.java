package com.fongmi.vodplus.module.font;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface FontHost {
    java.util.List<com.fongmi.vodplus.module.font.FontInfo> list();
    java.lang.String current();
    com.fongmi.vodplus.module.font.FontInfo importFont(android.net.Uri a0, java.lang.String a1) throws java.lang.Exception;
    android.graphics.Typeface preview(java.lang.String a0) throws java.lang.Exception;
    void apply(java.lang.String a0);
    void reset();
    void remove(java.lang.String a0);
}
