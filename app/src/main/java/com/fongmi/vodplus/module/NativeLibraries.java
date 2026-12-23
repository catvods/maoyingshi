package com.fongmi.vodplus.module;
// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public final class NativeLibraries {
    public interface Provider { boolean load(String name) throws Exception; java.io.File asset(String name) throws Exception; }
    private static volatile Provider provider;
    private NativeLibraries(){}
    public static void install(Provider p){provider=p;}
    public static void loadLibrary(String name){
        Provider p=provider;
        try { if(p==null || !p.load(name)) System.loadLibrary(name); }
        catch (Exception e) { throw new UnsatisfiedLinkError(String.valueOf(e.getMessage())); }
    }
    public static java.io.File asset(String name) throws Exception {
        Provider p=provider; if(p==null) throw new java.io.FileNotFoundException(name); return p.asset(name);
    }
}
