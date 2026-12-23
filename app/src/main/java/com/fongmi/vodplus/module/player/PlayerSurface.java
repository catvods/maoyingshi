package com.fongmi.vodplus.module.player;
// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface PlayerSurface {
    PlayerSurface NONE = new PlayerSurface() {};
    default boolean available() { return false; }
    default boolean apply(PlayerLayout layout) { return false; }
    default void reset() {}
    default AutoCloseable observe(java.util.function.Consumer<Viewport> callback) { return () -> {}; }
    final class Viewport {
        public final int width; public final int height; public final int scrollY; public final boolean fullscreen;
        public Viewport(int width,int height,int scrollY,boolean fullscreen){this.width=width;this.height=height;this.scrollY=scrollY;this.fullscreen=fullscreen;}
    }
}
