package com.github.maoyingshi.osc.tv.vodplus;

import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.VpnService;

import com.fongmi.vodplus.module.VpnRestore;
import com.github.maoyingshi.osc.tv.App;

/**
 * SDK 12 VPN 自动恢复策略：仅用户在可见页面 allowRestore 许可过、且上次
 * 成功建立过 TUN 的同一发布者模块可恢复。移植自 vodplus-host-integration
 * porting/vpn/ModuleVpnPolicy。
 */
final class VpVpnPolicy {

    private static final String LAST = "connected";

    private VpVpnPolicy() {}

    private static SharedPreferences prefs() {
        return App.get().getSharedPreferences("vodplus_vpn_restore", 0);
    }

    static void allow(String id, String signer, boolean value) {
        prefs().edit().putString("allow." + id, value ? signer : "").apply();
    }

    static boolean allowed(String id, String signer) {
        return signer != null && !signer.isEmpty()
                && signer.equals(prefs().getString("allow." + id, ""));
    }

    static synchronized void connected(String id, String signer) {
        prefs().edit().putString(LAST, id + "/" + signer).apply();
    }

    static synchronized void clear(String id) {
        if (prefs().getString(LAST, "").startsWith(id + "/")) prefs().edit().remove(LAST).apply();
    }

    static void forget(String id) {
        clear(id);
        prefs().edit().remove("allow." + id).apply();
    }

    static VpnRestore.Result check(String id, String signer) {
        if (!allowed(id, signer) || !(id + "/" + signer).equals(prefs().getString(LAST, ""))) {
            return VpnRestore.Result.DISABLED;
        }
        if (App.activity() == null) return VpnRestore.Result.NOT_FOREGROUND;
        if (VpnService.prepare(App.get()) != null) {
            clear(id);
            return VpnRestore.Result.NOT_AUTHORIZED;
        }
        ConnectivityManager manager = App.get().getSystemService(ConnectivityManager.class);
        if (manager != null) {
            for (Network net : manager.getAllNetworks()) {
                NetworkCapabilities caps = manager.getNetworkCapabilities(net);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    return VpnRestore.Result.BUSY;
                }
            }
        }
        return VpnRestore.Result.ACCEPTED;
    }
}
