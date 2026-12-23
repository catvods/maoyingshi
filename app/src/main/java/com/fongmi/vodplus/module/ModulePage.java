package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface ModulePage {
    android.view.View createView(com.fongmi.vodplus.module.PageHost a0, android.os.Bundle a1);
    default java.lang.String title() { return null; }
    default void onVisible() {  }
    default void onHidden() {  }
    default boolean onBack() { return false; }
    default void saveState(android.os.Bundle a0) {  }
    default void destroy() {  }
}
