package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface VpnControl {
    void start(android.os.Bundle a0, java.util.function.Consumer<java.lang.Boolean> a1);
    void stop();
    boolean isRunning();
}
