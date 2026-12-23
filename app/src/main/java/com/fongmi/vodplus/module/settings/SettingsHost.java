package com.fongmi.vodplus.module.settings;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface SettingsHost {
    org.json.JSONArray list() throws java.lang.Exception;
    org.json.JSONObject update(org.json.JSONObject a0) throws java.lang.Exception;
    org.json.JSONObject theme() throws java.lang.Exception;
    void applyTheme(org.json.JSONObject a0) throws java.lang.Exception;
    void resetTheme();
}
