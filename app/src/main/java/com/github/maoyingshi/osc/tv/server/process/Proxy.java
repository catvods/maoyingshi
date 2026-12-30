package com.github.maoyingshi.osc.tv.server.process;

import com.github.maoyingshi.osc.tv.api.loader.BaseLoader;
import com.github.maoyingshi.osc.tv.server.Nano;
import com.github.maoyingshi.osc.tv.server.impl.Process;
import com.github.catvod.crawler.SpiderDebug;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import fi.iki.elonen.NanoHTTPD;
import fi.iki.elonen.NanoHTTPD.IHTTPSession;
import fi.iki.elonen.NanoHTTPD.Response;
import fi.iki.elonen.NanoHTTPD.Response.IStatus;
import fi.iki.elonen.NanoHTTPD.Response.Status;

public class Proxy implements Process {

    private static final String INVALID_RESPONSE = "Invalid proxy response";
    private static final AtomicLong STREAM_ID = new AtomicLong();
    private static final long PROGRESS_INTERVAL_NS = TimeUnit.SECONDS.toNanos(5);

    @Override
    public boolean isRequest(IHTTPSession session, String url) {
        return url.startsWith("/proxy");
    }

    @Override
    public Response doResponse(IHTTPSession session, String url, Map<String, String> files) {
        try {
            Map<String, String> params = session.getParms();
            params.putAll(session.getHeaders());
            params.putAll(files);
            SpiderDebug.log("proxy", "request uri=%s method=%s do=%s params=%s", url, session.getMethod(), params.get("do"), params);
            return createResponse(params, url, BaseLoader.get().proxy(params));
        } catch (Throwable e) {
            e.printStackTrace();
            SpiderDebug.log("proxy", e);
            return Nano.error(Objects.toString(e.getMessage(), e.toString()));
        }
    }

    private Response createResponse(Map<String, String> params, String url, Object[] rs) {
        if (rs == null || rs.length == 0) {
            SpiderDebug.log("proxy", "response invalid do=%s uri=%s reason=null_or_empty", params.get("do"), url);
            return Nano.error(INVALID_RESPONSE);
        }
        if (rs[0] instanceof Response response) {
            SpiderDebug.log("proxy", "response object do=%s type=%s", params.get("do"), rs[0].getClass().getName());
            return response;
        }
        if (rs.length < 3 || !(rs[0] instanceof Integer code)) {
            SpiderDebug.log("proxy", "response invalid do=%s status=%s mime=%s body=%s headers=%s", params.get("do"), rs.length > 0 ? rs[0] : null, rs.length > 1 ? rs[1] : null, rs.length > 2 ? rs[2] : null, rs.length > 3 ? rs[3] : null);
            return Nano.error(INVALID_RESPONSE);
        }
        InputStream stream = rs[2] instanceof InputStream candidate ? candidate : null;
        if (stream == null && !canResponseHaveEmptyBody(code)) {
            SpiderDebug.log("proxy", "response invalid do=%s status=%s mime=%s body=%s headers=%s", params.get("do"), code, rs[1], rs[2], rs.length > 3 ? rs[3] : null);
            return Nano.error(INVALID_RESPONSE);
        }
        Map<String, String> headers = headers(rs.length > 3 ? rs[3] : null);
        if (stream == null && (headers == null || header(headers, "Location") == null)) {
            SpiderDebug.log("proxy", "response invalid do=%s status=%s mime=%s body=%s headers=%s", params.get("do"), code, rs[1], rs[2], headers);
            return Nano.error(INVALID_RESPONSE);
        }
        SpiderDebug.log("proxy", "response do=%s status=%s mime=%s body=%s headers=%s", params.get("do"), code, rs[1], rs[2] == null ? "empty" : rs[2].getClass().getName(), rs.length > 3 ? rs[3] : null);

        // 脚本把重定向写成 200 + Location + 空体时按 302 发：原样发
        // 200 空体播放器只会重试转圈（本地 py 网盘线路常见写法）。
        int status = code;
        String location = header(headers, "Location");
        long knownLength = stream instanceof ByteArrayInputStream known ? known.available() : -1;
        if (status == 200 && location != null && (stream == null || knownLength == 0)) status = 302;

        // 已知总长（py 返回 bytes 时整段在内存）且脚本没处理 Range
        // （回 200 全量）时服务端切 206：moov 在尾部的 mp4/mkv 与
        // 续播靠 Range 定位，原样回 200 全量会让播放器反复从头拉。
        String contentRange = null;
        if (status == 200 && knownLength > 0 && header(headers, "Content-Range") == null) {
            long[] range = parseRange(first(params.get("range"), params.get("Range")), knownLength);
            if (range != null) {
                if (range[0] >= knownLength) {
                    Response unsatisfiable = NanoHTTPD.newFixedLengthResponse(toStatus(416),
                            Objects.toString(rs[1], null), new ByteArrayInputStream(new byte[0]), 0);
                    addHeaders(unsatisfiable, headers);
                    unsatisfiable.addHeader("Content-Range", "bytes */" + knownLength);
                    return unsatisfiable;
                }
                byte[] all = readKnown((ByteArrayInputStream) stream, knownLength);
                int from = (int) range[0];
                int to = (int) Math.min(range[1], knownLength - 1);
                stream = new ByteArrayInputStream(all, from, to - from + 1);
                knownLength = to - from + 1L;
                contentRange = "bytes " + from + "-" + to + "/" + all.length;
                status = 206;
            }
        }

        if (stream != null) stream = wrapStream(params, headers, stream);
        // 已知长度用定长响应：chunked 帧 + 脚本 Content-Length 并存时
        // 播放器拿不到确定长度，seek/续播定位全靠猜。
        Response response = knownLength >= 0
                ? NanoHTTPD.newFixedLengthResponse(toStatus(status), Objects.toString(rs[1], null),
                        stream == null ? new ByteArrayInputStream(new byte[0]) : stream, knownLength)
                : NanoHTTPD.newChunkedResponse(toStatus(status), Objects.toString(rs[1], null),
                        stream == null ? new ByteArrayInputStream(new byte[0]) : stream);
        addHeaders(response, headers);
        if (contentRange != null) response.addHeader("Content-Range", contentRange);
        if (knownLength >= 0) response.addHeader("Accept-Ranges", "bytes");
        long rangeStart = ProxyRangeResponsePolicy.resolveStart(status, first(params.get("range"), params.get("Range")));
        if (rangeStart >= 0) response.addHeader(ProxyRangeResponsePolicy.HEADER_RANGE_START, String.valueOf(rangeStart));
        return response;
    }

    private static boolean canResponseHaveEmptyBody(int code) {
        return code >= 300 && code < 400;
    }

    private static void addHeaders(Response response, Map<String, String> headers) {
        if (headers == null) return;
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            String name = entry.getKey();
            // 帧头由 Nano 按实际响应形态写：脚本的 Content-Length 可能
            // 与切片后长度对不上，Transfer-Encoding/Connection 是 hop 头，
            // 原样透传会与 chunked/定长帧打架。
            if (ProxyRangeResponsePolicy.HEADER_RANGE_START.equalsIgnoreCase(name)) continue;
            if ("Content-Length".equalsIgnoreCase(name) || "Transfer-Encoding".equalsIgnoreCase(name)
                    || "Connection".equalsIgnoreCase(name)) continue;
            response.addHeader(name, entry.getValue());
        }
    }

    /** 解析单段 Range（bytes=a-b / a- / -n）；无 Range 或整段从 0 到尾返回 null（不用切）。 */
    private static long[] parseRange(String range, long total) {
        if (range == null) return null;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?i)^bytes=(\\d*)-(\\d*)$").matcher(range.trim());
        if (!matcher.matches() || (matcher.group(1).isEmpty() && matcher.group(2).isEmpty())) return null;
        try {
            long start;
            long end;
            if (matcher.group(1).isEmpty()) {
                long suffix = Long.parseLong(matcher.group(2));
                if (suffix <= 0) return null;
                start = Math.max(0, total - suffix);
                end = total - 1;
            } else {
                start = Long.parseLong(matcher.group(1));
                end = matcher.group(2).isEmpty() ? total - 1 : Long.parseLong(matcher.group(2));
            }
            if (start == 0 && end >= total - 1) return null;
            if (end < start && start < total) return null;
            return new long[]{start, end};
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static byte[] readKnown(ByteArrayInputStream stream, long length) {
        byte[] all = new byte[(int) length];
        int offset = 0;
        while (offset < all.length) {
            int read = stream.read(all, offset, all.length - offset);
            if (read < 0) break;
            offset += read;
        }
        return offset == all.length ? all : java.util.Arrays.copyOf(all, offset);
    }

    private static IStatus toStatus(int code) {
        Status status = Status.lookup(code);
        return status != null ? status : code >= 100 && code <= 599 ? new ProxyStatus(code) : Status.INTERNAL_ERROR;
    }

    private record ProxyStatus(int code) implements IStatus {

        @Override
        public String getDescription() {
            return code + " Proxy Status";
        }

        @Override
        public int getRequestStatus() {
            return code;
        }
    }

    private InputStream wrapStream(Map<String, String> params, Map<String, String> headers, InputStream stream) {
        if (stream == null || !SpiderDebug.isEnabled()) return stream;
        String id = String.valueOf(STREAM_ID.incrementAndGet());
        String range = first(params.get("range"), params.get("Range"));
        String contentLength = header(headers, "Content-Length");
        String contentRange = header(headers, "Content-Range");
        String label = label(params);
        SpiderDebug.log("proxy-stream", "open id=%s do=%s site=%s range=%s length=%s contentRange=%s", id, params.get("do"), params.get("siteKey"), empty(range), empty(contentLength), empty(contentRange));
        return new DebugInputStream(stream, id, label);
    }

    private static Map<String, String> headers(Object headers) {
        if (!(headers instanceof Map<?, ?> map)) return null;
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            result.put(entry.getKey().toString(), entry.getValue().toString());
        }
        return result;
    }

    private static String label(Map<String, String> params) {
        return shorten(first(params.get("url"), params.get("playUrl"), params.get("thread"), params.get("siteKey")), 120);
    }

    private static String header(Map<String, String> headers, String name) {
        if (headers == null || name == null) return null;
        for (Map.Entry<String, String> entry : headers.entrySet()) if (name.equalsIgnoreCase(entry.getKey())) return entry.getValue();
        return null;
    }

    private static String first(String... values) {
        if (values == null) return null;
        for (String value : values) if (value != null && !value.isEmpty()) return value;
        return null;
    }

    private static String empty(String value) {
        return value == null || value.isEmpty() ? "-" : value;
    }

    private static String shorten(String value, int max) {
        if (value == null) return "-";
        return value.length() <= max ? value : value.substring(0, max) + "...";
    }

    private static class DebugInputStream extends FilterInputStream {

        private final String id;
        private final String label;
        private final long startNs;
        private long lastLogNs;
        private long bytes;
        private boolean firstByte;
        private boolean closed;

        private DebugInputStream(InputStream in, String id, String label) {
            super(in);
            this.id = id;
            this.label = label;
            this.startNs = System.nanoTime();
            this.lastLogNs = startNs;
        }

        @Override
        public int read() throws IOException {
            try {
                int read = super.read();
                if (read != -1) onRead(1);
                return read;
            } catch (IOException e) {
                onError(e);
                throw e;
            }
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            try {
                int read = super.read(b, off, len);
                if (read > 0) onRead(read);
                return read;
            } catch (IOException e) {
                onError(e);
                throw e;
            }
        }

        @Override
        public void close() throws IOException {
            if (!closed) {
                closed = true;
                log("close");
            }
            super.close();
        }

        private void onRead(int count) {
            bytes += count;
            long now = System.nanoTime();
            if (!firstByte) {
                firstByte = true;
                SpiderDebug.log("proxy-stream", "firstByte id=%s latency=%dms label=%s", id, elapsedMs(now), label);
            }
            if (now - lastLogNs >= PROGRESS_INTERVAL_NS) {
                lastLogNs = now;
                log("progress");
            }
        }

        private void onError(IOException e) {
            SpiderDebug.log("proxy-stream", "error id=%s bytes=%d elapsed=%dms speed=%.2fMiB/s error=%s", id, bytes, elapsedMs(System.nanoTime()), speedMiB(System.nanoTime()), e.getMessage());
        }

        private void log(String event) {
            long now = System.nanoTime();
            SpiderDebug.log("proxy-stream", "%s id=%s bytes=%d elapsed=%dms speed=%.2fMiB/s label=%s", event, id, bytes, elapsedMs(now), speedMiB(now), label);
        }

        private long elapsedMs(long now) {
            return TimeUnit.NANOSECONDS.toMillis(now - startNs);
        }

        private double speedMiB(long now) {
            long elapsedNs = Math.max(1, now - startNs);
            return bytes / 1024.0 / 1024.0 / (elapsedNs / 1_000_000_000.0);
        }
    }
}
