package com.github.maoyingshi.osc.tv.vodplus;

import android.app.Activity;

import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.ui.activity.VideoActivity;
import com.github.maoyingshi.osc.tv.utils.Notify;
import com.github.maoyingshi.osc.tv.utils.Task;

import org.json.JSONArray;
import org.json.JSONObject;

/** 按片名搜索：当前站源搜到首个结果直开详情，搜不到提示。 */
public final class VpSearch {

    private VpSearch() {}

    public static void open(Activity activity, String keyword) {
        if (activity == null || keyword == null || keyword.isEmpty()) return;
        Notify.show("正在搜索：" + keyword);
        Task.execute(() -> {
            try {
                VpCatalog catalog = new VpCatalog();
                JSONObject result = catalog.search(catalog.currentSite(), keyword, 1);
                JSONArray list = result.optJSONArray("list");
                if (list != null && list.length() > 0) {
                    JSONObject first = list.optJSONObject(0);
                    App.post(() -> {
                        // 搜索回来页面已销毁：不再拉起详情，避免已销毁 Activity 启动崩溃。
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        try {
                            VideoActivity.start(activity,
                                    first.optString("site", ""), first.optString("id", ""),
                                    first.optString("title", keyword), first.optString("poster", ""));
                        } catch (RuntimeException ignored) {
                        }
                    });
                    return;
                }
                App.post(() -> Notify.show("当前站源没搜到《" + keyword + "》"));
            } catch (Throwable e) {
                App.post(() -> Notify.show("搜索失败：" + e.getMessage()));
            }
        });
    }
}
