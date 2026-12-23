package com.fongmi.vodplus.module;
// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public abstract class ModuleProcessService extends android.app.Service {
    private android.app.Service delegate;
    public final void attachModule(android.content.Context context, android.app.Service service){ delegate=service; }
    protected final android.app.Service delegate(){ return delegate; }
}
