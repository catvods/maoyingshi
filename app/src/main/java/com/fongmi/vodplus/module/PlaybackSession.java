package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface PlaybackSession {
    void report(com.fongmi.vodplus.module.PlaybackSession.Event a0, long a1, boolean a2);
public static enum Event {
    START, PROGRESS, STOP
}
}
