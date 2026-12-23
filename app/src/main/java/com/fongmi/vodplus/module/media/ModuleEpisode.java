package com.fongmi.vodplus.module.media;
// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public final class ModuleEpisode {
    public final String id; public final String label; public final String resource; public final String options; public final boolean dynamic;
    private org.json.JSONObject optionsJson;
    private ModuleEpisode(String id,String label,String resource,boolean dynamic){this.id=id;this.label=label;this.resource=resource;this.options=null;this.dynamic=dynamic;}
    public static ModuleEpisode direct(String id,String label,String resource){return new ModuleEpisode(id,label,resource,false);}
    public static ModuleEpisode dynamic(String id,String label,String resource){return new ModuleEpisode(id,label,resource,true);}
    public ModuleEpisode options(org.json.JSONObject options){this.optionsJson=options;return this;}
    public org.json.JSONObject optionsJson(){return optionsJson;}
}
