package com.github.maoyingshi.osc.tv.vodplus;

import com.fongmi.vodplus.module.settings.ConfigHost;
import com.github.maoyingshi.osc.tv.api.config.LiveConfig;
import com.github.maoyingshi.osc.tv.api.config.VodConfig;
import com.github.maoyingshi.osc.tv.api.config.WallConfig;
import com.github.maoyingshi.osc.tv.bean.Config;
import com.github.maoyingshi.osc.tv.bean.Site;
import com.github.maoyingshi.osc.tv.impl.Callback;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** ConfigHost：配置快照与切换；模块配置 activateAsset/Json 走 vpm:// 稳定地址落盘。 */
public final class VpConfig implements ConfigHost {

    private final String moduleId;
    private final VpManifest manifest;

    VpConfig(String moduleId) { this(moduleId, null); }

    VpConfig(String moduleId, VpManifest manifest) {
        this.moduleId = moduleId;
        this.manifest = manifest;
    }

    /** 写配置/站源是劫持面：清单未声明相应能力（见 VpManifest.canConfig）直接拒绝。 */
    private void requireConfigCapability() {
        VpManifest m = manifest;
        if (m == null) {
            VpStore.Record record = VpRuntime.get().store().record(moduleId);
            m = record == null ? null : record.manifest;
        }
        if (m == null || !m.canConfig()) {
            throw new UnsupportedOperationException(
                    "模块未在清单声明配置能力（lifecycle/engine/source），不能切换配置或站源");
        }
    }

    @Override public JSONObject snapshot() {
        JSONObject out = new JSONObject();
        try {
            JSONObject vod = new JSONObject();
            vod.put("url", VodConfig.getUrl());
            Site home = VodConfig.get().getHome();
            vod.put("site", home == null ? "" : home.getKey());
            JSONArray sites = new JSONArray();
            for (Site site : VodConfig.get().getSites()) {
                JSONObject s = new JSONObject();
                s.put("key", site.getKey());
                s.put("name", site.getDisplayName());
                sites.put(s);
            }
            vod.put("sites", sites);
            JSONArray configs = new JSONArray();
            for (Config c : Config.getAll(0)) {
                JSONObject item = new JSONObject();
                item.put("id", c.getUrl());
                item.put("name", c.getName());
                item.put("url", c.getUrl());
                configs.put(item);
            }
            vod.put("configs", configs);
            out.put("vod", vod);
            JSONObject live = new JSONObject();
            live.put("url", LiveConfig.getUrl());
            out.put("live", live);
            JSONObject wall = new JSONObject();
            wall.put("url", WallConfig.getUrl());
            out.put("wall", wall);
        } catch (Exception ignored) {}
        return out;
    }

    @Override public JSONObject execute(String action, JSONObject arguments) throws Exception {
        JSONObject args = arguments == null ? new JSONObject() : arguments;
        if (!"refreshWallpaper".equals(action)) requireConfigCapability();
        switch (action == null ? "" : action) {
            case "selectSite": {
                Site site = VodConfig.get().getSite(args.optString("key", ""));
                if (site == null) throw new IllegalStateException("站源不存在");
                VodConfig.get().setHome(site);
                VpRuntime.get().fire("site");
                return ok();
            }
            case "saveConfig":
            case "selectConfig": {
                String url = args.optString("url", "");
                if (url.isEmpty()) throw new IllegalStateException("缺少配置地址");
                loadVod(url, args.optString("name", ""));
                return ok();
            }
            case "deleteConfig": {
                String id = args.optString("id", args.optString("url", ""));
                if (id.isEmpty()) throw new IllegalStateException("缺少配置 ID");
                Config current = VodConfig.get().getConfig();
                if (current != null && id.equals(current.getUrl())) {
                    throw new IllegalStateException("当前正在使用的配置不能删除");
                }
                Config.delete(id, 0);
                VpRuntime.get().fire("config");
                return ok();
            }
            case "refreshWallpaper":
                VpRuntime.get().fire("theme");
                return ok();
            default:
                throw new UnsupportedOperationException("宿主未开放配置动作：" + action);
        }
    }

    @Override public void activateAsset(String assetPath, String name) throws Exception {
        requireConfigCapability();
        VpRuntime.Loaded loaded = VpRuntime.get().loaded(moduleId);
        if (loaded == null) throw new IllegalStateException("模块未加载");
        File base = VpRuntime.get().store().packageDir(moduleId).getCanonicalFile();
        File asset = new File(base, assetPath == null ? "" : assetPath).getCanonicalFile();
        if (!asset.getPath().startsWith(base.getPath() + File.separator)) {
            throw new IllegalStateException("模块资产路径不合法：" + assetPath);
        }
        if (!asset.isFile()) throw new IllegalStateException("模块资产不存在：" + assetPath);
        String relative = base.toPath().relativize(asset.toPath()).toString()
                .replace(File.separatorChar, '/');
        boolean declared = false;
        for (String entry : loaded.record.manifest.files) {
            String normalized = entry == null ? "" : entry.replace('\\', '/');
            while (normalized.startsWith("./")) normalized = normalized.substring(2);
            if (relative.equals(normalized)) declared = true;
        }
        if (!declared) throw new IllegalStateException("配置资产未在签名清单中声明：" + assetPath);
        String json = new String(Files.readAllBytes(asset.toPath()), StandardCharsets.UTF_8);
        activateJson(new JSONObject(json), name);
    }

    @Override public void activateJson(JSONObject config, String name) throws Exception {
        requireConfigCapability();
        if (config == null) throw new IllegalStateException("配置为空");
        String text = config.toString();
        if (text.length() > 512 * 1024) throw new IllegalStateException("模块配置超过 512 KB");
        File dir = VpRuntime.get().store().dataDir(moduleId);
        dir.mkdirs();
        File file = new File(dir, "vod-config.json");
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8));
        loadVod(file.getAbsolutePath(), name == null || name.isEmpty() ? moduleId : name);
    }

    @Override public void restorePrevious() {
        try { requireConfigCapability(); } catch (RuntimeException e) { return; }
        try {
            JSONObject state = new JSONObject(readState());
            String previous = state.optString("previousVodUrl");
            if (previous.isEmpty()) return;
            VodConfig.load(Config.find(previous, "恢复配置", 0), null);
            VpRuntime.get().fire("config");
        } catch (Exception ignored) {}
    }

    /** 停用/卸载时撤销本模块独占配置：当前配置属于本模块则恢复激活前配置。 */
    static void revokeExclusive(String moduleId) {
        try {
            VpStore store = VpRuntime.get().store();
            File state = new File(store.dataDir(moduleId), "config-state.json");
            if (!state.isFile()) return;
            JSONObject json = new JSONObject(new String(java.nio.file.Files.readAllBytes(state.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8));
            String current = VodConfig.get().getConfig() == null ? "" : VodConfig.get().getConfig().getUrl();
            String activated = json.optString("activatedUrl");
            if (!activated.isEmpty() && activated.equals(current)) {
                String previous = json.optString("previousVodUrl");
                if (!previous.isEmpty() && !previous.equals(current)) {
                    VodConfig.load(Config.find(previous, "恢复配置", 0), null);
                }
            }
        } catch (Throwable ignored) {}
    }

    /**
     * 进程启动清残留：当前配置是已停用/已卸载模块的独占配置（进程被杀、
     * 停用撤销没跑到）时恢复激活前配置。无 previous 记录则不动，避免
     * 把用户配置清成空白。配置尚未加载（getConfig 为空）时跳过，下次启动再判。
     */
    static void recoverStaleOnProcessStart(VpStore store) {
        try {
            Config current = VodConfig.get().getConfig();
            if (current == null || current.getUrl() == null) return;
            String url = current.getUrl();
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("vodplus/modules/([^/]+)/data/vod-config\\.json$")
                    .matcher(url.replace('\\', '/'));
            if (!matcher.find()) return;
            String owner = matcher.group(1);
            VpStore.Record record = VpStore.isValidId(owner) ? store.record(owner) : null;
            if (record != null && record.enabled) return;
            revokeExclusive(owner);
        } catch (Throwable ignored) {
        }
    }

    private File stateFile() {
        return new File(VpRuntime.get().store().dataDir(moduleId), "config-state.json");
    }

    private String readState() {
        try {
            File file = stateFile();
            if (file.isFile()) {
                return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {}
        return "{}";
    }

    private void writeState(JSONObject state) {
        try {
            File file = stateFile();
            file.getParentFile().mkdirs();
            Files.write(file.toPath(), state.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    private void loadVod(String url, String name) throws Exception {
        Config current = VodConfig.get().getConfig();
        JSONObject state = new JSONObject();
        state.put("previousVodUrl", current == null ? "" : current.getUrl());
        state.put("activatedUrl", url);
        writeState(state);
        Config config = new Config();
        config.setUrl(url);
        config.setName(name == null ? "" : name);
        config.setType(0);
        CountDownLatch latch = new CountDownLatch(1);
        String[] error = new String[1];
        VodConfig.load(config, new Callback() {
            @Override public void success() { latch.countDown(); }
            @Override public void error(String msg) { error[0] = msg; latch.countDown(); }
        });
        if (!latch.await(60, TimeUnit.SECONDS)) throw new IllegalStateException("配置加载超时");
        if (error[0] != null) throw new IllegalStateException(error[0]);
        VpRuntime.get().fire("config");
        VpRuntime.get().fire("site");
    }

    private JSONObject ok() {
        JSONObject out = new JSONObject();
        try { out.put("ok", true); } catch (Exception ignored) {}
        return out;
    }
}
