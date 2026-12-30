package com.github.maoyingshi.osc.tv.api.loader;

import com.github.catvod.crawler.Spider;
import com.github.catvod.crawler.SpiderNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;

final class SpiderCache {

    record Key(String site, String api, String ext, String jar) {}

    private static final String OWNER = "_webhtvSpider";

    // Serialize init per site, never across sites or with clear(). Live and VOD can share a name.
    private static final class Site {
        final Map<Key, Spider> instances = new HashMap<>();
        Spider current;
    }

    private final Map<String, Site> sites = new HashMap<>();
    private final Map<String, Spider> owners = new HashMap<>();
    private final String type;
    private Site recent;
    private Thread selecting;

    SpiderCache(String type) {
        this.type = type;
    }

    synchronized void setRecent(String key) {
        recent = sites.computeIfAbsent(key, ignored -> new Site());
        selecting = Thread.currentThread();
    }

    Spider get(Key key, Callable<Spider> factory) throws Exception {
        Site site;
        synchronized (this) {
            site = sites.computeIfAbsent(key.site(), ignored -> new Site());
        }
        synchronized (site) {
            synchronized (this) {
                if (sites.get(key.site()) != site) return new SpiderNull();
                Spider hit = site.instances.get(key);
                if (hit != null) return select(site, hit);
            }
            Spider spider = factory.call();
            synchronized (this) {
                if (sites.get(key.site()) == site) {
                    String owner = UUID.randomUUID().toString();
                    Spider bound = new BoundSpider(spider, owner);
                    owners.put(owner, spider);
                    site.instances.put(key, bound);
                    return select(site, bound);
                }
            }
            spider.destroy();
            return new SpiderNull();
        }
    }

    // recent().spider() selects the untagged proxy. A concurrent search calls only spider().
    private Spider select(Site site, Spider spider) {
        if (site != recent || site.current == null || selecting == Thread.currentThread()) site.current = spider;
        if (site == recent && selecting == Thread.currentThread()) selecting = null;
        return spider;
    }

    // 本地保留（第 155 版）：淘汰已 destroy 实例的 playback 绑定，见 BaseLoader.ScriptSpiders.evict。
    synchronized boolean evict(Key key) {
        Site site = sites.get(key.site());
        if (site == null) return false;
        Spider bound = site.instances.remove(key);
        if (bound == null) return false;
        if (bound instanceof BoundSpider boundSpider) owners.remove(boundSpider.owner);
        if (site.current == bound) site.current = null;
        return true;
    }

    synchronized Runnable clear() {
        List<Spider> old = new ArrayList<>(owners.values());
        owners.clear();
        sites.clear();
        recent = null;
        selecting = null;
        return () -> old.forEach(Spider::destroy);
    }

    Object[] proxy(Map<String, String> params) throws Exception {
        String owner = params.get(OWNER);
        Spider target;
        synchronized (this) {
            if (owner == null && selecting == Thread.currentThread()) selecting = null;
            target = owner != null ? owners.get(owner) : recent == null ? null : recent.current;
        }
        if (target == null) return null;
        if (owner == null) return target.proxy(params);
        Map<String, String> original = new HashMap<>(params);
        original.remove(OWNER);
        return target.proxy(original);
    }

    // A late media request must use the script which returned its URL, not the newest home/search.
    private final class BoundSpider extends Spider {
        private final Spider delegate;
        private final String owner;

        BoundSpider(Spider delegate, String owner) {
            this.delegate = delegate;
            this.owner = owner;
            siteKey = delegate.siteKey;
        }

        private String bind(String content) {
            if (content == null || !content.contains("/proxy?")) return content;
            // 脚本手工拼的代理 URL 形态各异：localhost、写死端口、do
            // 不是第一个参数。只认 Proxy.getUrl 精确前缀时绑不上 owner，
            // 请求退回 recent 路由，recent 被别的 py 调用切走就落到
            // 错误 spider 返回 null → 500 重试转圈（2026-12-30 本地 py）。
            // 改为认任意 /proxy?...do=<type>...（do 须是完整参数值，
            // 不误绑 do=json 之类），已带 owner 的不重复绑。
            Pattern urlPattern = Pattern.compile("/proxy\\?[^\"'\\s<>\\\\]*");
            Pattern doPattern = Pattern.compile("(?<![\\w-])do=" + Pattern.quote(type) + "(?=[&#]|$)");
            java.util.regex.Matcher matcher = urlPattern.matcher(content);
            StringBuilder result = new StringBuilder();
            while (matcher.find()) {
                String url = matcher.group();
                String bound = url;
                if (doPattern.matcher(url).find() && !url.contains(OWNER + "=")) {
                    int fragment = url.indexOf('#');
                    bound = fragment < 0
                            ? url + "&" + OWNER + "=" + owner
                            : url.substring(0, fragment) + "&" + OWNER + "=" + owner + url.substring(fragment);
                }
                matcher.appendReplacement(result, java.util.regex.Matcher.quoteReplacement(bound));
            }
            matcher.appendTail(result);
            return result.toString();
        }

        @Override public String playerContent(String flag, String id, List<String> flags) throws Exception {
            return bind(delegate.playerContent(flag, id, flags));
        }

        @Override public String liveContent(String url) throws Exception {
            return bind(delegate.liveContent(url));
        }

        @Override public Object[] proxy(Map<String, String> params) throws Exception {
            return params.containsKey(OWNER) ? SpiderCache.this.proxy(params) : delegate.proxy(params);
        }

        @Override public String homeContent(boolean filter) throws Exception { return delegate.homeContent(filter); }
        @Override public String homeVideoContent() throws Exception { return delegate.homeVideoContent(); }
        @Override public String categoryContent(String id, String page, boolean filter, HashMap<String, String> ext) throws Exception {
            return delegate.categoryContent(id, page, filter, ext);
        }
        @Override public String detailContent(List<String> ids) throws Exception { return delegate.detailContent(ids); }
        @Override public String searchContent(String key, boolean quick) throws Exception { return delegate.searchContent(key, quick); }
        @Override public String searchContent(String key, boolean quick, String page) throws Exception { return delegate.searchContent(key, quick, page); }
        @Override public String action(String action) throws Exception { return delegate.action(action); }
        @Override public boolean manualVideoCheck() throws Exception { return delegate.manualVideoCheck(); }
        @Override public boolean isVideoFormat(String url) throws Exception { return delegate.isVideoFormat(url); }
        @Override public void destroy() { delegate.destroy(); }
    }
}
