package com.github.maoyingshi.osc.tv.vodplus;

import android.content.Context;
import android.content.SharedPreferences;

import com.fongmi.vodplus.module.ProxyHost;
import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.setting.Setting;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * ProxyHost（kind=proxy）：模块内核在回环端口就绪后 connected(port, vpn)
 * 把宿主网络栈（shell 代理规则）指向 127.0.0.1:port，disconnected 恢复
 * 接入前的用户代理配置。端口/绕过域名存模块私有 prefs（proxy/port/bypass）。
 * 未 connected 前不触碰用户既有网络设置。
 */
final class VpProxy implements ProxyHost {

    private static final String HOST_PREFS = "vodplus_proxy_host";
    private final String moduleId;
    private final Context moduleContext;

    VpProxy(String moduleId, Context moduleContext) {
        this.moduleId = moduleId;
        this.moduleContext = moduleContext;
    }

    private SharedPreferences prefs() {
        return moduleContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    private static SharedPreferences hostPrefs() {
        return App.get().getSharedPreferences(HOST_PREFS, Context.MODE_PRIVATE);
    }

    @Override public int port() { return prefs().getInt(PORT, DEFAULT_PORT); }

    @Override public boolean enabled() { return hostPrefs().getBoolean("resume." + moduleId, false); }

    @Override public Map<String, String> scopes() {
        Map<String, String> out = new HashMap<>();
        out.put("vod", Setting.getShellProxyHosts());
        out.put("live", Setting.getShellProxyHosts());
        out.put("app", Setting.isShellProxy() ? "on" : "off");
        return out;
    }

    @Override public Set<String> excluded() {
        return new HashSet<>(prefs().getStringSet(BYPASS, new HashSet<>()));
    }

    @Override public void exclude(Set<String> keys) {
        prefs().edit().putStringSet(BYPASS, keys == null ? new HashSet<>() : new HashSet<>(keys)).apply();
    }

    @Override public void resumeInternal(boolean enabled) {
        hostPrefs().edit().putBoolean("resume." + moduleId, enabled).apply();
    }

    static boolean shouldResume(String moduleId) {
        return hostPrefs().getBoolean("resume." + moduleId, false);
    }

    @Override public synchronized void connected(int port, boolean vpn) {
        if (port <= 0 || port > 65535) return;
        prefs().edit().putInt(PORT, port).apply();
        SharedPreferences host = hostPrefs();
        if (!moduleId.equals(host.getString("appliedBy", ""))) {
            // 首次接入：保存用户原代理配置，disconnected 时原样恢复。
            host.edit()
                    .putString("appliedBy", moduleId)
                    .putBoolean("prevEnabled", Setting.isShellProxy())
                    .putString("prevUrl", Setting.getShellProxyUrl())
                    .putString("prevRules", Setting.getShellProxyRules())
                    .putString("prevHosts", Setting.getShellProxyHosts())
                    .apply();
        }
        String hosts = Setting.getShellProxyHosts();
        Set<String> bypass = excluded();
        if (!bypass.isEmpty() && "*".equals(hosts)) {
            // 绕过域名以负规则表达不了时保留全量，绕过集仍存模块 prefs 供内核自理。
            hosts = "*";
        }
        Setting.putShellProxyConfig("http://127.0.0.1:" + port, Setting.getShellProxyRules());
        if (!hosts.isEmpty()) Setting.putShellProxyHosts(hosts);
        Setting.putShellProxy(true);
    }

    @Override public synchronized void disconnected() {
        SharedPreferences host = hostPrefs();
        if (!moduleId.equals(host.getString("appliedBy", ""))) return;
        Setting.putShellProxyUrl(host.getString("prevUrl", ""));
        Setting.putShellProxyRules(host.getString("prevRules", ""));
        Setting.putShellProxyHosts(host.getString("prevHosts", "*"));
        Setting.putShellProxy(host.getBoolean("prevEnabled", false));
        host.edit().remove("appliedBy").apply();
    }

    /** 模块停用/卸载：若当前代理由它接入则恢复，并清恢复意愿。 */
    static void release(String moduleId, Context moduleContext) {
        try { new VpProxy(moduleId, moduleContext).disconnected(); } catch (Throwable ignored) {}
        hostPrefs().edit().remove("resume." + moduleId).apply();
    }
}
