package com.github.maoyingshi.osc.tv.vodplus;

import android.util.Log;

import com.fongmi.vodplus.module.HostServices;
import com.fongmi.vodplus.module.ModuleSource;
import com.github.catvod.net.OkHttp;

import java.util.Map;

import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** HostServices：日志、通用 HTTP 请求、站源注册、打开模块页。 */
public final class VpHostServices implements HostServices {

    private final VpRuntime runtime;
    private final String moduleId;

    VpHostServices(VpRuntime runtime, String moduleId) {
        this.runtime = runtime;
        this.moduleId = moduleId;
    }

    @Override public void log(String tag, String message) {
        Log.i("VodPlus/" + moduleId + "/" + tag, String.valueOf(message));
    }

    @Override public String request(String method, String url, Map<String, String> headers, String body) throws Exception {
        Request.Builder builder = new Request.Builder().url(url);
        if (headers != null) for (Map.Entry<String, String> e : headers.entrySet()) {
            if (e.getKey() != null && e.getValue() != null) builder.header(e.getKey(), e.getValue());
        }
        String verb = method == null ? "GET" : method.toUpperCase(java.util.Locale.ROOT);
        if (verb.equals("GET") || verb.equals("HEAD")) builder.method(verb, null);
        else builder.method(verb, RequestBody.create(body == null ? "" : body,
                MediaType.parse("application/octet-stream")));
        try (Response response = OkHttp.client().newCall(builder.build()).execute()) {
            return response.body() == null ? "" : response.body().string();
        }
    }

    @Override public void registerSource(ModuleSource source) {
        if (source == null) return;
        // 站源是劫持面：只能以自己 ID 注册，且清单须声明 engine 能力。
        if (!moduleId.equals(source.moduleId)) {
            throw new UnsupportedOperationException("不能以其他模块 ID 注册站源");
        }
        VpStore.Record record = runtime.store().record(moduleId);
        if (record == null || !record.manifest.canEngine()) {
            throw new UnsupportedOperationException("模块未在清单声明 engine 能力，不能注册站源");
        }
        runtime.registerSource(source);
    }

    @Override public void removeSource(String moduleId, String instanceId) {
        if (!this.moduleId.equals(moduleId)) {
            throw new UnsupportedOperationException("不能移除其他模块的站源");
        }
        runtime.removeSource(moduleId, instanceId);
    }

    @Override public void showModulePage(String moduleId, String route, String instanceId) {
        if (!this.moduleId.equals(moduleId)) {
            throw new UnsupportedOperationException("不能打开其他模块的页面");
        }
        VpPageActivity.start(com.github.maoyingshi.osc.tv.App.get(), moduleId, route, instanceId, false);
    }
}
