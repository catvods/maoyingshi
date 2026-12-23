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

    VpConfig(String moduleId) { this.moduleId = moduleId; }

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
            case "refreshWallpaper":
                VpRuntime.get().fire("theme");
                return ok();
            default:
                throw new UnsupportedOperationException("宿主未开放配置动作：" + action);
        }
    }

    @Override public void activateAsset(String assetPath, String name) throws Exception {
        VpRuntime.Loaded loaded = VpRuntime.get().loaded(moduleId);
        if (loaded == null) throw new IllegalStateException("模块未加载");
        File asset = new File(VpRuntime.get().store().packageDir(moduleId), assetPath);
        if (!asset.isFile()) throw new IllegalStateException("模块资产不存在：" + assetPath);
        String json = new String(Files.readAllBytes(asset.toPath()), StandardCharsets.UTF_8);
        activateJson(new JSONObject(json), name);
    }

    @Override public void activateJson(JSONObject config, String name) throws Exception {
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
        VpRuntime.get().fire("config");
    }

    private void loadVod(String url, String name) throws Exception {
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
