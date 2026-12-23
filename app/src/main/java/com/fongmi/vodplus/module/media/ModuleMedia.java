package com.fongmi.vodplus.module.media;
// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public final class ModuleMedia {
    public final String id; public final String title; public final String poster; public final String description; public final String year;
    public final String startLine; public final String startEpisode; public final java.util.List<ModuleLine> lines;
    private ModuleMedia(Builder b){id=b.id;title=b.title;poster=b.poster;description=b.description;year=b.year;startLine=b.startLine;startEpisode=b.startEpisode;lines=java.util.Collections.unmodifiableList(new java.util.ArrayList<>(b.lines));}
    public static Builder builder(){return new Builder();}
    public static final class Builder {
        private String id,title,poster,description,year,startLine,startEpisode;
        private final java.util.List<ModuleLine> lines=new java.util.ArrayList<>();
        public Builder(){}
        public Builder id(String v){id=v;return this;} public Builder title(String v){title=v;return this;}
        public Builder poster(String v){poster=v;return this;} public Builder description(String v){description=v;return this;}
        public Builder year(String v){year=v;return this;}
        public Builder start(String line,String episode){startLine=line;startEpisode=episode;return this;}
        public Builder addLine(ModuleLine line){if(line!=null)lines.add(line);return this;}
        public ModuleMedia build(){return new ModuleMedia(this);}
    }
}
