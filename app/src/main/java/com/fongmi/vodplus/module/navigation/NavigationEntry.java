package com.fongmi.vodplus.module.navigation;
// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public final class NavigationEntry {
    public final String id; public final String title; public final String moduleId; public final String iconPath; public final boolean selected;
    public NavigationEntry(String id,String title,String moduleId,String iconPath,boolean selected){this.id=id;this.title=title;this.moduleId=moduleId;this.iconPath=iconPath;this.selected=selected;}
}
