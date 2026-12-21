package com.github.maoyingshi.osc.tv.api;

import com.github.catvod.utils.Auth;
import android.util.Base64;

import com.github.maoyingshi.osc.tv.utils.GithubProxy;
import com.github.maoyingshi.osc.tv.utils.UrlUtil;
import com.github.catvod.net.OkHttp;
import com.github.catvod.utils.Json;
import com.github.catvod.utils.Util;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import okhttp3.HttpUrl;
import okhttp3.Response;

public class Decoder {

    private static final Pattern JS_URI = Pattern.compile("\"(\\.|\\.\\.)/(.?|.+?)\\.js\\?(.?|.+?)\"");

    /**
     * 配置拉取走镜像选择链：入参可能已被 UrlUtil.convert 拼成首选镜像地址，
     * GithubProxy 先还原源地址再展开全部候选（自动测速排名、失败轮询、最后
     * 直连）；非 GitHub 配置只有一个候选，行为不变。相对路径修正仍以源地址
     * 为基准，不被镜像 host 带偏。
     */
    public static String getJson(String url, String tag) throws Exception {
        String origin = GithubProxy.unwrap(url);
        Exception last = null;
        for (String candidate : GithubProxy.rankedCandidates(origin, null)) {
            try (Response res = OkHttp.newCall(candidate, tag).execute()) {
                return text(origin, candidate, res);
            } catch (Exception e) {
                GithubProxy.markCandidateFailed(candidate, httpCode(e));
                last = e;
            }
        }
        throw last == null ? new Exception("config download failed") : last;
    }

    public static LiveContent loadLive(String url, String tag) throws Exception {
        String origin = GithubProxy.unwrap(url);
        Exception last = null;
        for (String candidate : GithubProxy.rankedCandidates(origin, null)) {
            try (Response response = OkHttp.newCall(candidate, tag).execute()) {
                // auth 只从直连源站捕获：镜像响应捕获会把凭据作用域绑到
                // 镜像 host，播放时对源站分片不注入、反而可能发给镜像。
                return new LiveContent(text(origin, candidate, response),
                        candidate.equals(origin)
                                ? Auth.Context.capture(HttpUrl.parse(origin), null, response)
                                : Auth.Context.NONE);
            } catch (Exception e) {
                GithubProxy.markCandidateFailed(candidate, httpCode(e));
                last = e;
            }
        }
        throw last == null ? new Exception("live config download failed") : last;
    }

    private static String text(String origin, String candidate, Response response) throws Exception {
        // 镜像 404/502 的错误页不能当配置内容放行，否则轮询不到下一个候选。
        if (!response.isSuccessful() || response.body() == null) {
            throw new HttpException(response.code());
        }
        HttpUrl resolved = response.request().url();
        String url = origin;
        if (candidate.equals(origin) && resolved.querySize() == HttpUrl.get(candidate).querySize()) {
            url = resolved.toString();
        }
        return verify(url, response.body().string());
    }

    public record LiveContent(String text, Auth.Context auth) {}

    /** 带状态码的 HTTP 失败：404 等源站问题不冷却镜像（见 GithubProxy）。 */
    private static final class HttpException extends Exception {
        private final int code;

        private HttpException(int code) {
            super("HTTP " + code);
            this.code = code;
        }
    }

    private static int httpCode(Exception e) {
        return e instanceof HttpException http ? http.code : 0;
    }

    private static String verify(String url, String data) throws Exception {
        if (data.isEmpty()) throw new Exception();
        // 镜像 200 错误页（HTML）不能当配置放行：抛错让候选轮询切下一个镜像/
        // 直连，而不是把错误页交给上层解析失败后整源报错。直播 txt/m3u 与
        // 加密配置（** / 2423）都不会以 HTML 文档头开头。
        if (GithubProxy.looksLikeHtmlError(data)) {
            throw new Exception("mirror returned an HTML error page");
        }
        if (Json.isObj(data)) return fix(url, data);
        if (data.contains("**")) data = base64(data);
        if (data.startsWith("2423")) data = cbc(data.replaceAll("\\s+", ""));
        if (GithubProxy.looksLikeHtmlError(data)) {
            throw new Exception("mirror returned an HTML error page");
        }
        return fix(url, data);
    }

    private static String fix(String url, String data) {
        Matcher matcher = JS_URI.matcher(data);
        while (matcher.find()) data = replace(url, data, matcher.group());
        if (data.contains("../")) data = data.replace("../", UrlUtil.resolve(url, "../"));
        if (data.contains("./")) data = data.replace("./", UrlUtil.resolve(url, "./"));
        if (data.contains("__JS1__")) data = data.replace("__JS1__", "./");
        if (data.contains("__JS2__")) data = data.replace("__JS2__", "../");
        return data;
    }

    private static String replace(String url, String data, String ext) {
        String t = ext.replace("\"./", "\"" + UrlUtil.resolve(url, "./"));
        t = t.replace("\"../", "\"" + UrlUtil.resolve(url, "../"));
        t = t.replace("./", "__JS1__").replace("../", "__JS2__");
        return data.replace(ext, t);
    }

    private static String cbc(String data) throws Exception {
        String decode = new String(Util.hex2byte(data)).toLowerCase();
        String key = padEnd(decode.substring(decode.indexOf("$#") + 2, decode.indexOf("#$")));
        String iv = padEnd(decode.substring(decode.length() - 13));
        SecretKeySpec keySpec = new SecretKeySpec(key.getBytes(), "AES");
        IvParameterSpec ivSpec = new IvParameterSpec(iv.getBytes());
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec);
        data = data.substring(data.indexOf("2324") + 4, data.length() - 26);
        byte[] decryptData = cipher.doFinal(Util.hex2byte(data));
        return new String(decryptData, StandardCharsets.UTF_8);
    }

    private static String base64(String data) {
        String extract = extract(data);
        if (extract.isEmpty()) return data;
        return new String(Base64.decode(extract, Base64.DEFAULT));
    }

    private static String extract(String data) {
        Matcher matcher = Pattern.compile("[A-Za-z0-9]{8}\\*\\*").matcher(data);
        return matcher.find() ? data.substring(data.indexOf(matcher.group()) + 10) : "";
    }

    private static String padEnd(String key) {
        return key + "0000000000000000".substring(key.length());
    }
}
