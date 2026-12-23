package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface CrawlerEngine {
    default java.lang.String normalizeConfig(java.lang.String a0, java.lang.String a1) throws java.lang.Exception { return null; }
    boolean supports(com.fongmi.vodplus.module.SourceRequest a0);
    com.github.catvod.crawler.Spider create(com.fongmi.vodplus.module.SourceRequest a0) throws java.lang.Exception;
    default com.fongmi.vodplus.module.PlaybackSession playback(java.lang.String a0, java.lang.String a1, java.lang.String a2) { return null; }
    default void release(java.lang.String a0) {  }
    default void clear() {  }
    default void recent(java.lang.String a0) {  }
    default java.lang.Object[] proxy(java.lang.String a0, java.util.Map<java.lang.String, java.lang.String> a1) throws java.lang.Exception { return null; }
    default boolean isReadingSource(java.lang.String a0) { return false; }
}
