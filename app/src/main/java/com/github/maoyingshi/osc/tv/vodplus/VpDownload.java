package com.github.maoyingshi.osc.tv.vodplus;

import android.content.Context;
import android.os.Build;

import com.github.catvod.net.OkHttp;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

import okhttp3.Request;
import okhttp3.Response;

/** URL 导入：直链 .vpm，或 GitHub 仓库地址取最新 Release 按 ABI 选包（找不到选 any）。 */
public final class VpDownload {

    private VpDownload() {}

    public static File download(Context context, String url) throws Exception {
        String target = url.trim();
        if (isGithubRepo(target)) target = resolveGithubRelease(target);
        Request request = new Request.Builder().url(target).build();
        File tmp = new File(context.getCacheDir(), "vodplus-download.vpm");
        try (Response response = OkHttp.client().newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("HTTP " + response.code());
            }
            try (InputStream in = response.body().byteStream();
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                long total = 0;
                while ((read = in.read(buffer)) != -1) {
                    total += read;
                    if (total > VpPackage.MAX_PACKAGE_BYTES) throw new IOException("包超过 512 MiB 上限");
                    out.write(buffer, 0, read);
                }
            }
        }
        return tmp;
    }

    private static boolean isGithubRepo(String url) {
        return url.matches("https?://github\\.com/[\\w.-]+/[\\w.-]+/?");
    }

    private static String resolveGithubRelease(String repoUrl) throws Exception {
        String path = repoUrl.replaceFirst("https?://github\\.com/", "").replaceAll("/$", "");
        String api = "https://api.github.com/repos/" + path + "/releases/latest";
        Request request = new Request.Builder().url(api)
                .header("Accept", "application/vnd.github+json").build();
        String body;
        try (Response response = OkHttp.client().newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("GitHub Release 查询失败 HTTP " + response.code());
            }
            body = response.body().string();
        }
        JSONArray assets = new JSONObject(body).optJSONArray("assets");
        if (assets == null) throw new IOException("该仓库最新 Release 没有附件");
        String any = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) continue;
            String name = asset.optString("name", "");
            if (!name.endsWith(".vpm")) continue;
            for (String abi : Build.SUPPORTED_ABIS) {
                if (name.contains(abi)) return asset.optString("browser_download_url", "");
            }
            if (name.contains("any")) any = asset.optString("browser_download_url", "");
        }
        if (any != null && !any.isEmpty()) return any;
        throw new IOException("最新 Release 没有适用于本机的 .vpm 包");
    }
}
