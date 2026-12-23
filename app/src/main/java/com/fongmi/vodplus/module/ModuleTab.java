package com.fongmi.vodplus.module;
// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public final class ModuleTab {
    public final String id;
    public final String title;
    public final String route;
    public final String iconPath;
    public ModuleTab(String id, String title, String route, String iconPath) { this.id=id; this.title=title; this.route=route; this.iconPath=iconPath; }
}
