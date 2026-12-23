package com.fongmi.vodplus.module.media;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface MediaResolver {
    default com.fongmi.vodplus.module.media.ModuleMedia restore(java.lang.String a0, java.lang.String a1) throws java.lang.Exception { return null; }
    org.json.JSONObject resolve(java.lang.String a0, java.lang.String a1, java.lang.String a2, com.fongmi.vodplus.module.media.ModuleEpisode a3) throws java.lang.Exception;
}
