package com.fongmi.vodplus.module.media;
// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public final class ModuleLine {
    public final String name; public final java.util.List<ModuleEpisode> episodes;
    private ModuleLine(String name,java.util.List<ModuleEpisode> episodes){this.name=name;this.episodes=episodes;}
    public static Builder builder(String name){return new Builder(name);}
    public static final class Builder {
        private final String name; private final java.util.List<ModuleEpisode> episodes=new java.util.ArrayList<>();
        private Builder(String name){this.name=name;}
        public Builder addEpisode(String id,String label,String resource){episodes.add(ModuleEpisode.direct(id,label,resource));return this;}
        public Builder addEpisode(ModuleEpisode episode){if(episode!=null)episodes.add(episode);return this;}
        public ModuleLine build(){return new ModuleLine(name,java.util.Collections.unmodifiableList(new java.util.ArrayList<>(episodes)));}
    }
}
