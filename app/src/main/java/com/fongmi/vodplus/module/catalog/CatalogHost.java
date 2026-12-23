package com.fongmi.vodplus.module.catalog;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface CatalogHost {
    java.lang.String currentSite();
    org.json.JSONArray sites() throws java.lang.Exception;
    org.json.JSONObject home(java.lang.String a0) throws java.lang.Exception;
    org.json.JSONObject category(java.lang.String a0, java.lang.String a1, int a2, java.util.Map<java.lang.String, java.lang.String> a3) throws java.lang.Exception;
    org.json.JSONObject search(java.lang.String a0, java.lang.String a1, int a2) throws java.lang.Exception;
    org.json.JSONObject detail(java.lang.String a0, java.lang.String a1) throws java.lang.Exception;
    org.json.JSONObject recommend(java.lang.String a0, java.lang.String a1, int a2) throws java.lang.Exception;
    org.json.JSONArray history(int a0) throws java.lang.Exception;
    org.json.JSONArray favorites(int a0) throws java.lang.Exception;
    void removeHistory(java.lang.String a0) throws java.lang.Exception;
    boolean isFavorite(java.lang.String a0, java.lang.String a1) throws java.lang.Exception;
    void addFavorite(java.lang.String a0, java.lang.String a1, java.lang.String a2, java.lang.String a3) throws java.lang.Exception;
    void deleteFavorite(java.lang.String a0, java.lang.String a1) throws java.lang.Exception;
    void removeFavorite(java.lang.String a0) throws java.lang.Exception;
    org.json.JSONArray liveGroups() throws java.lang.Exception;
    org.json.JSONArray programs(java.lang.String a0, java.lang.String a1) throws java.lang.Exception;
    org.json.JSONArray liveLines() throws java.lang.Exception;
}
