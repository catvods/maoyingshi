package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface BrowserProvider {
    com.fongmi.vodplus.module.BrowserSession create(java.lang.String a0) throws java.lang.Exception;
    boolean showVerificationWindow();
    int tabLimit();
}
