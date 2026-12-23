package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface VpnSession extends java.lang.AutoCloseable {
    void start(com.fongmi.vodplus.module.VpnHost a0, android.os.Bundle a1) throws java.lang.Exception;
    void close() throws java.lang.Exception;
}
