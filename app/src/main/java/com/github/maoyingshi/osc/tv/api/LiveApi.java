package com.github.maoyingshi.osc.tv.api;

import okhttp3.HttpUrl;
import com.github.catvod.utils.Auth;
import androidx.annotation.NonNull;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.api.config.LiveConfig;
import com.github.maoyingshi.osc.tv.api.loader.BaseLoader;
import com.github.maoyingshi.osc.tv.api.loader.CatSpider;
import com.github.maoyingshi.osc.tv.api.loader.SpiderLoadErrors;
import com.github.maoyingshi.osc.tv.api.parser.EpgParser;
import com.github.maoyingshi.osc.tv.api.parser.LiveParser;
import com.github.maoyingshi.osc.tv.bean.Channel;
import com.github.maoyingshi.osc.tv.bean.Epg;
import com.github.maoyingshi.osc.tv.bean.EpgData;
import com.github.maoyingshi.osc.tv.bean.Group;
import com.github.maoyingshi.osc.tv.bean.Live;
import com.github.maoyingshi.osc.tv.bean.Result;
import com.github.maoyingshi.osc.tv.player.Source;
import com.github.maoyingshi.osc.tv.setting.LiveEpgSetting;
import com.github.maoyingshi.osc.tv.utils.Formatters;
import com.github.maoyingshi.osc.tv.utils.GithubProxy;

import java.time.LocalDate;
import java.time.ZoneId;

public class LiveApi {

    public static void parse(@NonNull Live item) throws Exception {
        LiveParser.start(item.recent());
        item.getGroups().removeIf(Group::isEmpty);
        // spider 直播源拉不到频道时此前与「源返回空」无区别：init 失败
        // 降级 SpiderNull 后 liveContent 返回空串，节目列表全空、界面
        // 只剩转圈/自动换源。已登记失败原因时抛明错，LiveViewModel
        // 记下原因，换源走完/未开换源时在直播界面显示具体原因。
        if (item.getGroups().isEmpty() && !item.getApi().isEmpty()) {
            String slot = BaseLoader.slot("", item.getName());
            String reason = SpiderLoadErrors.message(slot);
            if (reason != null) {
                long remainingMs = SpiderLoadErrors.remainingBackoffMs(slot);
                String suffix = remainingMs > 0
                        ? "（约 " + Math.max(1, (remainingMs + 999) / 1000) + " 秒后自动重试，手动换源可立即重试）"
                        : "";
                throw new IllegalStateException("站源加载失败: " + reason + suffix);
            }
            String api = item.getApi();
            if (!api.contains(".py") && !api.contains(".js") && !api.startsWith("csp_")
                    && !CatSpider.matches(api)) {
                throw new IllegalStateException("站源加载失败: 不支持的站源类型");
            }
            // spider 吞错返回空且无登记：单面无法与正常空源区分，只记
            // 连续空一面（与点播共用计数，达阈值才提示，见 SpiderLoadErrors）。
            String hint = SpiderLoadErrors.noteEmpty(slot, "live");
            if (hint != null) throw new IllegalStateException(hint);
        } else if (!item.getGroups().isEmpty() && !item.getApi().isEmpty()) {
            SpiderLoadErrors.noteContentSuccess(BaseLoader.slot("", item.getName()));
        }
        if (item.getGroups().isEmpty() || item.getGroups().get(0).isKeep()) return;
        item.getGroups().add(0, Group.create(R.string.keep));
        LiveConfig.get().applyKeepsToGroups(item.getGroups());
    }

    public static boolean parseXml(@NonNull Live item) {
        return LiveEpgSetting.getXmlUrls(item).stream().map(url -> startXml(item, url)).reduce(false, Boolean::logicalOr);
    }

    @NonNull
    public static Epg getEpg(@NonNull Channel item, @NonNull ZoneId zoneId) {
        String today = LocalDate.now(zoneId).format(Formatters.DATE);
        for (int offset : new int[]{-1, 0, 1}) fetchEpgDay(item, zoneId, offset);
        return item.getDataList().stream().filter(epg -> epg.equal(today)).findFirst().orElseGet(Epg::new).selected();
    }

    @NonNull
    public static Result getUrl(@NonNull Channel item) throws Exception {
        return authorize(item, resolveUrl(item));
    }

    @NonNull
    public static Result getUrl(@NonNull Channel item, @NonNull EpgData data) throws Exception {
        Result result = resolveUrl(item);
        result.setTimeshift(null);
        result.setUrl(item.getCatchup().format(result.getRealUrl(), data));
        if (item.isRtsp()) result.getHeader().put("rtsp_range", data.getRange());
        return authorize(item, result);
    }

    private static Result resolveUrl(Channel item) throws Exception {
        Source.get().stop();
        Result result = item.result();
        result.setUrl(Source.get().fetch(result));
        return result;
    }

    private static Result authorize(Channel item, Result result) {
        HttpUrl url = HttpUrl.parse(result.getRealUrl());
        if (url != null) result.setAuth(Auth.Context.forPlayback(url, Auth.authorization(result.getHeader()), item.getAuth()));
        return result;
    }

    private static boolean startXml(Live item, String url) {
        try {
            EpgParser.start(item, url);
            return true;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

    private static void fetchEpgDay(@NonNull Channel item, @NonNull ZoneId zoneId, int offset) {
        String date = LocalDate.now(zoneId).plusDays(offset).format(Formatters.DATE);
        String url = item.getEpg().replace("{date}", date);
        boolean need = url.startsWith("http") && item.getDataList().stream().noneMatch(epg -> epg.equal(date));
        // EPG 可能是 GitHub raw 地址：走镜像选择链，错误页不进解析。
        if (need) item.setData(Epg.objectFrom(GithubProxy.fetchText(url), item.getTvgId(), zoneId));
    }
}
