package com.fongmi.vodplus.module.content;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface MusicHost {
    boolean active();
    boolean playing();
    java.lang.String title();
    java.lang.String artist();
    java.lang.String artwork();
    int index();
    long position();
    long duration();
    void toggle();
    void previous();
    void next();
    void seek(long a0);
    void select(int a0);
    void stop();
}
