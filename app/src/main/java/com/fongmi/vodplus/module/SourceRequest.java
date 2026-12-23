package com.fongmi.vodplus.module;
// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public final class SourceRequest {
    public final String key;
    public final String api;
    public final String extension;
    public final String jar;
    public final String language;
    public SourceRequest(String key, String api, String extension, String jar, String language) { this.key=key; this.api=api; this.extension=extension; this.jar=jar; this.language=language; }
}
