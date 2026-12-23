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
        if (source != null) runtime.registerSource(source);
    }

    @Override public void removeSource(String moduleId, String instanceId) {
        runtime.removeSource(moduleId, instanceId);
    }

    @Override public void showModulePage(String moduleId, String route, String instanceId) {
        VpPageActivity.start(com.github.maoyingshi.osc.tv.App.get(), moduleId, route, instanceId, false);
    }
}
