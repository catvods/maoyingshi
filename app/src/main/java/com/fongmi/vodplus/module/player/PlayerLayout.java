package com.fongmi.vodplus.module.player;
// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public final class PlayerLayout {
    public enum Mode { INLINE, FLOATING, LEFT, RIGHT }
    public enum Anchor { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, CENTER }
    public final Mode mode; public final Anchor anchor; public final boolean visible; public final Integer backdrop;
    public final int x; public final int y; public final int width; public final int height; public final int radius; public final int duration;
    private PlayerLayout(Builder b){mode=b.mode;anchor=b.anchor;visible=b.visible;backdrop=b.backdrop;x=b.x;y=b.y;width=b.width;height=b.height;radius=b.radius;duration=b.duration;}
    public static Builder builder(){return new Builder();}
    public static final class Builder {
        private Mode mode=Mode.INLINE; private Anchor anchor=Anchor.BOTTOM_RIGHT; private boolean visible=true; private Integer backdrop;
        private int x,y,width,height,radius,duration;
        public Builder(){}
        public Builder mode(Mode v){mode=v;return this;} public Builder anchor(Anchor v){anchor=v;return this;}
        public Builder position(int x,int y){this.x=x;this.y=y;return this;}
        public Builder size(int w,int h){width=w;height=h;return this;}
        public Builder radius(int v){radius=v;return this;} public Builder backdrop(int v){backdrop=v;return this;}
        public Builder visible(boolean v){visible=v;return this;} public Builder animate(int v){duration=v;return this;}
        public PlayerLayout build(){return new PlayerLayout(this);}
    }
}
