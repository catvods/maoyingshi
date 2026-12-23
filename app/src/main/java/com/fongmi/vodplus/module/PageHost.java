package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface PageHost {
    android.content.Context context();
    com.fongmi.vodplus.module.ModuleEnvironment environment();
    java.lang.String instanceId();
    default boolean isVodHome() { return false; }
    default boolean setToolbarActions(android.view.View a0) { return false; }
    void openPage(java.lang.String a0, java.lang.String a1);
    void openSheet(java.lang.String a0, java.lang.String a1);
    void back();
    default com.fongmi.vodplus.module.content.ContentHost content() { return null; }
    void openDetail(java.lang.String a0, java.lang.String a1, java.lang.String a2, java.lang.String a3);
    default void openContent(org.json.JSONObject a0) {  }
    void play(java.lang.String a0, java.lang.String a1);
    default boolean playTrailer(java.lang.String a0, java.lang.String a1) { return false; }
    default org.json.JSONObject selection() { return null; }
    default com.fongmi.vodplus.module.navigation.NavigationHost navigation() { return null; }
    default void openMedia(com.fongmi.vodplus.module.media.ModuleMedia a0) {  }
    default boolean isCatalogLoading() { return false; }
    default java.lang.AutoCloseable listen(java.lang.String a0, java.lang.Runnable a1) { return null; }
    default boolean systemBars(int a0, int a1, boolean a2) { return false; }
    default com.fongmi.vodplus.module.player.PlayerSurface musicPlayer() { return null; }
    void message(java.lang.String a0);
    void image(java.lang.String a0, android.widget.ImageView a1);
    default void artwork(java.lang.String a0, android.widget.ImageView a1) {  }
    void style(android.view.View a0);
    com.fongmi.vodplus.module.PageWidgets widgets();
    com.fongmi.vodplus.module.VpnControl vpn();
    void launch(android.content.Intent a0, java.util.function.Consumer<com.fongmi.vodplus.module.ExternalResult> a1);
    void permissions(java.lang.String[] a0, java.util.function.Consumer<java.util.Map<java.lang.String, java.lang.Boolean>> a1);
    default boolean showDialog(java.lang.String a0) { return false; }
    default boolean showCategories(org.json.JSONArray a0, int a1, java.util.function.IntConsumer a2) { return false; }
    default boolean showFilters(org.json.JSONArray a0, java.util.Map<java.lang.String, java.lang.String> a1, java.util.function.BiConsumer<java.lang.String, java.lang.String> a2) { return false; }
    void dialog(java.lang.String a0, android.view.View a1, java.lang.String a2, java.lang.Runnable a3);
    default void actions(java.lang.String a0, java.lang.String[] a1, android.graphics.drawable.Drawable[] a2, java.util.function.IntConsumer a3) {  }
    void choose(java.lang.String a0, java.lang.String[] a1, java.util.function.IntConsumer a2);
    default void requestDesktopShortcut() {  }
    <T> void request(java.util.concurrent.Callable<T> a0, java.util.function.Consumer<T> a1, java.util.function.Consumer<java.lang.Throwable> a2);
}
