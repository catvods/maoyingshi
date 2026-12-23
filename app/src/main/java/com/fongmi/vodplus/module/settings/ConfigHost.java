package com.fongmi.vodplus.module.settings;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface ConfigHost {
    org.json.JSONObject snapshot() throws java.lang.Exception;
    org.json.JSONObject execute(java.lang.String a0, org.json.JSONObject a1) throws java.lang.Exception;
    default void activateAsset(java.lang.String a0, java.lang.String a1) throws java.lang.Exception {  }
    default void activateJson(org.json.JSONObject a0, java.lang.String a1) throws java.lang.Exception {  }
    default void restorePrevious() throws java.lang.Exception {  }
}
