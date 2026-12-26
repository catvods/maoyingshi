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
        String appliedBy = host.getString("appliedBy", "");
        if (!appliedBy.isEmpty() && !moduleId.equals(appliedBy)) {
            // 另一模块还占着代理：先恢复它接入前的用户配置，再以恢复后的
            // 配置作为本模块的 prev，避免断开时恢复到别人的中间态。
            restoreLocked(host);
        }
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
        String url = "http://127.0.0.1:" + port;
        host.edit().putString("appliedUrl", url).apply();
        Setting.putShellProxyConfig(url, Setting.getShellProxyRules());
        if (!hosts.isEmpty()) Setting.putShellProxyHosts(hosts);
        Setting.putShellProxy(true);
    }

    @Override public synchronized void disconnected() {
        SharedPreferences host = hostPrefs();
        if (!moduleId.equals(host.getString("appliedBy", ""))) return;
        restoreLocked(host);
    }

    /**
     * 恢复接入前的用户代理配置并清标记。当前代理地址已被用户手动改掉
     * （不等于本模块接入地址）时不覆盖用户的新配置，只清标记。
     */
    private static void restoreLocked(SharedPreferences host) {
        String appliedUrl = host.getString("appliedUrl", "");
        String currentUrl = Setting.getShellProxyUrl();
        boolean ours = appliedUrl.isEmpty()
                ? currentUrl != null && (currentUrl.contains("127.0.0.1")
                        || currentUrl.contains("localhost"))
                : appliedUrl.equals(currentUrl);
        if (ours) {
            Setting.putShellProxyUrl(host.getString("prevUrl", ""));
            Setting.putShellProxyRules(host.getString("prevRules", ""));
            Setting.putShellProxyHosts(host.getString("prevHosts", "*"));
            Setting.putShellProxy(host.getBoolean("prevEnabled", false));
        }
        host.edit().remove("appliedBy").remove("appliedUrl").apply();
    }

    private static boolean staleRecovered;

    /**
     * 进程启动时清残留：上个进程被杀时 connected 的回环代理还留在用户
     * 配置里、内核已死，全应用断网。先恢复用户原配置；模块若声明恢复，
     * onHostReady 后会重新 connected 并重新保存 prev（即恢复后的原配置）。
     * 每进程只跑一次，避免运行中重复 start() 误拆活代理。
     */
    static synchronized void recoverStaleOnProcessStart() {
        if (staleRecovered) return;
        staleRecovered = true;
        try {
            SharedPreferences host = hostPrefs();
            if (!host.getString("appliedBy", "").isEmpty()) restoreLocked(host);
        } catch (Throwable ignored) {
        }
    }

    /** 模块停用/卸载：若当前代理由它接入则恢复，并清恢复意愿。 */
    static void release(String moduleId, Context moduleContext) {
        try { new VpProxy(moduleId, moduleContext).disconnected(); } catch (Throwable ignored) {}
        hostPrefs().edit().remove("resume." + moduleId).apply();
    }
}
