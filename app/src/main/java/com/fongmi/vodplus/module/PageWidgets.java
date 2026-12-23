package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface PageWidgets {
    android.widget.TextView text(java.lang.String a0, com.fongmi.vodplus.module.PageWidgets.Text a1);
    android.widget.TextView chip(java.lang.String a0, java.lang.Runnable a1);
    android.widget.ImageView icon(com.fongmi.vodplus.module.PageWidgets.Icon a0, java.lang.String a1, java.lang.Runnable a2);
    android.widget.EditText search(java.lang.String a0);
    void surface(android.view.View a0);
    android.graphics.drawable.Drawable vector(java.lang.String a0, int a1);
    android.view.View categories(java.util.List<java.lang.String> a0, int a1, java.util.function.IntConsumer a2);
    default android.view.View recommendations(org.json.JSONArray a0) { return null; }
    void mediaSurface(android.view.View a0);
    void floatingAction(android.widget.TextView a0);
    com.fongmi.vodplus.module.MediaCard mediaCard(int a0, int a1);
public static enum Icon {
    SEARCH, SETTINGS, REFRESH, BACK, FORWARD
}
public static enum Text {
    TITLE, HEADING, BODY, SECONDARY, CAPTION
}
}
