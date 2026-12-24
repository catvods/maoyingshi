package com.github.maoyingshi.osc.tv.vodplus;

import com.fongmi.vodplus.module.catalog.CatalogHost;
import com.github.maoyingshi.osc.tv.api.SiteApi;
import com.github.maoyingshi.osc.tv.api.config.LiveConfig;
import com.github.maoyingshi.osc.tv.api.config.VodConfig;
import com.github.maoyingshi.osc.tv.bean.Class;
import com.github.maoyingshi.osc.tv.bean.Filter;
import com.github.maoyingshi.osc.tv.bean.Flag;
import com.github.maoyingshi.osc.tv.bean.History;
import com.github.maoyingshi.osc.tv.bean.Keep;
import com.github.maoyingshi.osc.tv.bean.Live;
import com.github.maoyingshi.osc.tv.bean.Result;
import com.github.maoyingshi.osc.tv.bean.Site;
import com.github.maoyingshi.osc.tv.bean.Value;
import com.github.maoyingshi.osc.tv.bean.Vod;
import com.github.maoyingshi.osc.tv.db.AppDatabase;
import com.github.maoyingshi.osc.tv.setting.Setting;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** CatalogHost：站源目录/内容/历史/收藏/直播，映射 fork SiteApi 与配置。 */
public final class VpCatalog implements CatalogHost {

    @Override public String currentSite() {
        Site home = VodConfig.get().getHome();
        return home == null ? "" : home.getKey();
    }

    @Override public JSONArray sites() {
        JSONArray out = new JSONArray();
        for (Site site : VodConfig.get().getSites()) {
            if (site.isHide()) continue;
            JSONObject o = new JSONObject();
            put(o, "key", site.getKey());
            put(o, "name", site.getDisplayName());
            put(o, "type", site.getType());
            out.put(o);
        }
        return out;
    }

    private Site site(String key) throws Exception {
        Site site = key == null || key.isEmpty() ? VodConfig.get().getHome() : VodConfig.get().getSite(key);
        if (site == null) throw new IllegalStateException("站源不存在：" + key);
        return site;
    }

    @Override public JSONObject home(String siteKey) throws Exception {
        Site site = site(siteKey);
        Result result = SiteApi.homeContent(site);
        JSONObject out = new JSONObject();
        put(out, "site", site.getKey());
        JSONArray types = new JSONArray();
        if (result.getTypes() != null) for (Class type : result.getTypes()) {
            JSONObject t = new JSONObject();
            put(t, "id", type.getTypeId());
            put(t, "name", type.getTypeName());
            JSONArray filters = new JSONArray();
            List<Filter> typeFilters = type.getFilters();
            if (typeFilters == null && result.getFilters() != null) {
                typeFilters = result.getFilters().get(type.getTypeId());
            }
            if (typeFilters != null) for (Filter filter : typeFilters) filters.put(filterJson(filter));
            t.put("filters", filters);
            types.put(t);
        }
        out.put("types", types);
        out.put("list", listJson(site.getKey(), result.getList()));
        if (result.getPageCount() != null) out.put("pageCount", result.getPageCount());
        return out;
    }

    private JSONObject filterJson(Filter filter) {
        JSONObject f = new JSONObject();
        put(f, "key", filter.getKey());
        put(f, "name", filter.getName());
        put(f, "init", filter.getInit());
        JSONArray values = new JSONArray();
        if (filter.getValue() != null) for (Value value : filter.getValue()) {
            JSONObject v = new JSONObject();
            put(v, "name", value.getN());
            put(v, "value", value.getV());
            values.put(v);
        }
        try { f.put("values", values); } catch (Exception ignored) {}
        return f;
    }

    @Override public JSONObject category(String siteKey, String typeId, int page,
                                         Map<String, String> filters) throws Exception {
        Site site = site(siteKey);
        HashMap<String, String> extend = new HashMap<>();
        if (filters != null) extend.putAll(filters);
        Result result = SiteApi.categoryContent(site.getKey(), typeId, String.valueOf(Math.max(1, page)), true, extend);
        JSONObject out = new JSONObject();
        put(out, "site", site.getKey());
        out.put("list", listJson(site.getKey(), result.getList()));
        if (result.getPageCount() != null) out.put("pageCount", result.getPageCount());
        return out;
    }

    @Override public JSONObject search(String siteKey, String keyword, int page) throws Exception {
        Site site = site(siteKey);
        Result result = SiteApi.searchContent(site, keyword, false, String.valueOf(Math.max(1, page)));
        JSONObject out = new JSONObject();
        put(out, "site", site.getKey());
        out.put("list", listJson(site.getKey(), result.getList()));
        if (result.getPageCount() != null) out.put("pageCount", result.getPageCount());
        return out;
    }

    @Override public JSONObject detail(String siteKey, String id) throws Exception {
        Site site = site(siteKey);
        Result result = SiteApi.detailContent(site.getKey(), id);
        Vod vod = result.getVod();
        JSONObject out = new JSONObject();
        put(out, "site", site.getKey());
        put(out, "id", id);
        if (vod != null) {
            put(out, "title", vod.getName());
            put(out, "poster", vod.getPic());
            put(out, "year", vod.getYear());
            put(out, "type", vod.getTypeName());
            put(out, "director", vod.getDirector());
            put(out, "actors", vod.getActor());
            put(out, "description", vod.getContent());
            JSONArray lines = new JSONArray();
            if (vod.getFlags() != null) for (Flag flag : vod.getFlags()) {
                JSONObject line = new JSONObject();
                put(line, "name", flag.getShow());
                JSONArray episodes = new JSONArray();
                if (flag.getEpisodes() != null) {
                    for (com.github.maoyingshi.osc.tv.bean.Episode ep : flag.getEpisodes()) {
                        episodes.put(ep.getName());
                    }
                }
                line.put("episodes", episodes);
                lines.put(line);
            }
            out.put("lines", lines);
        }
        return out;
    }

    @Override public JSONObject recommend(String siteKey, String id, int page) throws Exception {
        // fork 无独立推荐接口：以详情片名同站搜索承接
        JSONObject detail = detail(siteKey, id);
        return search(siteKey, detail.optString("title", ""), page);
    }

    @Override public JSONArray history(int limit) {
        JSONArray out = new JSONArray();
        if (Setting.isIncognito()) return out;
        List<History> items = History.getForDisplay();
        int count = 0;
        for (History h : items) {
            if (limit > 0 && count++ >= limit) break;
            JSONObject o = new JSONObject();
            put(o, "key", h.getKey());
            put(o, "site", h.getSiteKey());
            put(o, "id", h.getVodId());
            put(o, "title", h.getVodName());
            put(o, "poster", h.getVodPic());
            put(o, "position", h.getPosition());
            put(o, "duration", h.getDuration());
            // 时间字段（毫秒）：createTime 为落盘的最近观看时间，updateTime 为本次
            // 会话内更新时间（瞬态，未更新时为 0）；time 取两者较大值供分周统计。
            long updateTime = Math.max(h.getCreateTime(), h.getUpdateTime());
            put(o, "createTime", h.getCreateTime());
            put(o, "updateTime", updateTime);
            put(o, "time", updateTime);
            put(o, "opening", h.getOpening());
            put(o, "ending", h.getEnding());
            put(o, "remarks", h.getVodRemarks());
            out.put(o);
        }
        return out;
    }

    @Override public JSONArray favorites(int limit) {
        JSONArray out = new JSONArray();
        int count = 0;
        for (Keep keep : Keep.getVod()) {
            if (limit > 0 && count++ >= limit) break;
            JSONObject o = new JSONObject();
            put(o, "key", keep.getKey());
            put(o, "site", keep.getSiteKey());
            put(o, "id", keep.getVodId());
            put(o, "title", keep.getVodName());
            put(o, "poster", keep.getVodPic());
            // 收藏时间（毫秒）：与历史同族字段名，time 为别名。
            put(o, "createTime", keep.getCreateTime());
            put(o, "updateTime", keep.getCreateTime());
            put(o, "time", keep.getCreateTime());
            out.put(o);
        }
        return out;
    }

    @Override public void removeHistory(String key) {
        if (Setting.isIncognito()) return;
        History item = AppDatabase.get().getHistoryDao().find(VodConfig.getCid(), key);
        if (item != null) item.delete();
        VpRuntime.get().fire("history");
    }

    @Override public boolean isFavorite(String siteKey, String id) {
        String key = siteKey + "@@@" + id;
        for (Keep keep : Keep.getVod()) if (key.equals(keep.getKey())) return true;
        return false;
    }

    @Override public void addFavorite(String siteKey, String id, String title, String poster) {
        Keep keep = new Keep();
        keep.setKey(siteKey + "@@@" + id);
        keep.setSiteName(siteKey);
        keep.setVodName(title);
        keep.setVodPic(poster);
        keep.setCreateTime(System.currentTimeMillis());
        keep.setCid(VodConfig.getCid());
        AppDatabase.get().getKeepDao().insert(keep);
        VpRuntime.get().fire("favorites");
    }

    @Override public void deleteFavorite(String siteKey, String id) {
        removeFavorite(siteKey + "@@@" + id);
    }

    @Override public void removeFavorite(String key) {
        AppDatabase.get().getKeepDao().delete(VodConfig.getCid(), key);
        VpRuntime.get().fire("favorites");
    }

    @Override public JSONArray liveGroups() {
        JSONArray out = new JSONArray();
        Live home = LiveConfig.get().getHome();
        if (home != null && home.getGroups() != null) {
            for (com.github.maoyingshi.osc.tv.bean.Group group : home.getGroups()) {
                JSONObject g = new JSONObject();
                put(g, "name", group.getName());
                JSONArray channels = new JSONArray();
                if (group.getChannel() != null) {
                    for (com.github.maoyingshi.osc.tv.bean.Channel channel : group.getChannel()) {
                        JSONObject c = new JSONObject();
                        put(c, "name", channel.getName());
                        channels.put(c);
                    }
                }
                try { g.put("channels", channels); } catch (Exception ignored) {}
                out.put(g);
            }
        }
        return out;
    }

    @Override public JSONArray programs(String group, String channel) {
        return new JSONArray();
    }

    @Override public JSONArray liveLines() {
        JSONArray out = new JSONArray();
        for (Live live : LiveConfig.get().getLives()) {
            JSONObject o = new JSONObject();
            put(o, "key", live.getName());
            put(o, "name", live.getName());
            out.put(o);
        }
        return out;
    }

    private JSONArray listJson(String siteKey, List<Vod> list) {
        JSONArray out = new JSONArray();
        if (list == null) return out;
        for (Vod vod : list) {
            JSONObject o = new JSONObject();
            put(o, "site", siteKey);
            put(o, "id", vod.getId());
            put(o, "title", vod.getName());
            put(o, "poster", vod.getPic());
            put(o, "year", vod.getYear());
            put(o, "type", vod.getTypeName());
            put(o, "remarks", vod.getRemarks());
            try { o.put("folder", vod.isFolder()); } catch (Exception ignored) {}
            put(o, "action", vod.getAction());
            out.put(o);
        }
        return out;
    }

    private static void put(JSONObject o, String key, Object value) {
        try { o.put(key, value == null ? "" : value); } catch (Exception ignored) {}
    }
}
