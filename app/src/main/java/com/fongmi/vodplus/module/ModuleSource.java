package com.fongmi.vodplus.module;
// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public final class ModuleSource {
    public final String moduleId;
    public final String instanceId;
    public final String name;
    public final String api;
    public final String extension;
    public ModuleSource(String moduleId, String instanceId, String name, String api, String extension) { this.moduleId=moduleId; this.instanceId=instanceId; this.name=name; this.api=api; this.extension=extension; }
}
