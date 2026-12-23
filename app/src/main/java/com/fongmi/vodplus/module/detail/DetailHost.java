package com.fongmi.vodplus.module.detail;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface DetailHost {
    org.json.JSONObject media();
    org.json.JSONObject playback();
    default android.view.View descriptionHeader() { return null; }
    default com.fongmi.vodplus.module.player.PlayerSurface playerSurface() { return null; }
    void selectEpisode(int a0, int a1);
    void control(java.lang.String a0, long a1);
}
