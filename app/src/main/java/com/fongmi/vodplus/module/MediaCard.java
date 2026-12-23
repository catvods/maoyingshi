package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface MediaCard {
    android.view.View view();
    void bind(java.lang.String a0, java.lang.String a1, java.lang.String a2, int a3, java.lang.Runnable a4);
    void recycle();
}
