package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
public interface VpnHost {
    android.net.VpnService.Builder builder();
    android.os.ParcelFileDescriptor establish(android.net.VpnService.Builder a0) throws java.lang.Exception;
    boolean protect(int a0);
    boolean protect(java.net.Socket a0);
    boolean protect(java.net.DatagramSocket a0);
    boolean setUnderlyingNetworks(android.net.Network[] a0);
    void status(java.lang.String a0);
    void stop();
}
