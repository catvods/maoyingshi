package com.github.maoyingshi.osc.tv.utils;

import static android.widget.ImageView.ScaleType.CENTER_CROP;
import static android.widget.ImageView.ScaleType.FIT_CENTER;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.bumptech.glide.Glide;
import com.bumptech.glide.RequestBuilder;
import com.bumptech.glide.load.DataSource;
import com.bumptech.glide.load.engine.GlideException;
import com.bumptech.glide.load.model.GlideUrl;
import com.bumptech.glide.load.model.LazyHeaders;
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation;
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool;
import com.bumptech.glide.request.RequestListener;
import com.bumptech.glide.request.target.Target;
import com.github.maoyingshi.osc.tv.App;
import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.api.config.VodConfig;
import com.github.maoyingshi.osc.tv.impl.CustomTarget;
import com.github.catvod.utils.Json;
import com.google.common.net.HttpHeaders;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import jahirfiquitiva.libs.textdrawable.TextDrawable;

public class ImgUtil {

    private static final int MAX_FAILED_CACHE = 512;
    private static final Set<String> failed = Collections.newSetFromMap(Collections.synchronizedMap(new LinkedHashMap<>(MAX_FAILED_CACHE, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > MAX_FAILED_CACHE;
        }
    }));

    public static void clearFailed() {
        failed.clear();
    }

    public static void logo(ImageView view) {
        logo(view, VodConfig.get().getConfig().getLogo());
    }

    public static void logo(ImageView view, String logo) {
        try {
            Glide.with(view).load(UrlUtil.convert(logo)).circleCrop().override(Target.SIZE_ORIGINAL, Target.SIZE_ORIGINAL).error(R.drawable.ic_logo).into(view);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void load(String url, CustomTarget<Bitmap> target) {
        try {
            Glide.with(App.get()).asBitmap().load(getUrl(url)).override(ResUtil.dp2px(96), ResUtil.dp2px(96)).error(R.drawable.artwork).into(target);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void load(Context context, String url, CustomTarget<Drawable> target) {
        try {
            Glide.with(context).load(getUrl(url)).override(ResUtil.getScreenWidth(), ResUtil.getScreenHeight()).error(R.drawable.artwork).into(target);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void load(Context context, String url, int width, int height, CustomTarget<Drawable> target) {
        try {
            Glide.with(context).load(getUrl(url)).override(width, height).error(R.drawable.artwork).into(target);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void preload(Context context, String url) {
        if (TextUtils.isEmpty(url)) return;
        try {
            Glide.with(context).load(getUrl(url)).override(ResUtil.getScreenWidth(), ResUtil.getScreenHeight()).preload();
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void clear(ImageView view) {
        try {
            view.setImageDrawable(null);
            Glide.with(view).clear(view);
        } catch (Throwable e) {
            e.printStackTrace();
        }
    }

    public static void load(String text, String url, ImageView view) {
        load(text, url, view, true);
    }

    public static void load(String text, String url, ImageView view, boolean vod) {
        load(text, url, view, vod, 0, 0);
    }

    public static void load(String text, String url, ImageView view, int width, int height) {
        load(text, url, view, true, width, height);
    }

    public static void load(String text, String url, ImageView view, boolean vod, int width, int height) {
        load(text, url, "", view, vod, width, height);
    }

    /**
     * 选集大卡剧照：专属 still 原图 centerCrop；共享海报/backdrop
     * 兜底（cropSeed &gt;= 0）按集号种子在 3x3 取景网格轮换焦点
     * 裁切，同一张海报每集裁出不同区域，读作高光帧。失败回落到
     * 普通 {@link #load} 链（镜像/冷却逻辑不丢）。
     */
    public static void loadEpisodeStill(String text, String url, String fallbackUrl,
                                        ImageView view, int cropSeed) {
        if (cropSeed < 0 || TextUtils.isEmpty(url)) {
            load(text, url, fallbackUrl, view, true, 0, 0);
            return;
        }
        view.setScaleType(CENTER_CROP);
        try {
            Glide.with(view).load(getUrl(url))
                    .transform(new FocalCropTransformation(cropSeed))
                    .error(Glide.with(view).load(getUrl(
                            TextUtils.isEmpty(fallbackUrl) ? url : fallbackUrl))
                            .centerCrop())
                    .into(view);
        } catch (Throwable e) {
            e.printStackTrace();
            load(text, url, fallbackUrl, view, true, 0, 0);
        }
    }

    /** 按种子焦点裁到目标宽高比的 Glide transformation，缓存键含种子。 */
    static final class FocalCropTransformation extends BitmapTransformation {
        private final int seed;

        FocalCropTransformation(int seed) {
            this.seed = Math.floorMod(seed, 9);
        }

        @Override
        protected Bitmap transform(@NonNull BitmapPool pool, @NonNull Bitmap source,
                                   int outWidth, int outHeight) {
            float targetAspect = outWidth > 0 && outHeight > 0
                    ? (float) outWidth / outHeight : 16f / 9f;
            int sourceWidth = source.getWidth();
            int sourceHeight = source.getHeight();
            int cropWidth = sourceWidth;
            int cropHeight = Math.round(sourceWidth / targetAspect);
            if (cropHeight > sourceHeight) {
                cropHeight = sourceHeight;
                cropWidth = Math.round(sourceHeight * targetAspect);
            }
            // 只裁掉多余部分的一部分（保留 72% 余量作取景行程），
            // 焦点在 3x3 网格轮换；全裁到目标比时行程为零也无妨。
            float focalX = 0.22f + 0.28f * (seed % 3);
            float focalY = 0.22f + 0.28f * (seed / 3);
            int left = Math.round((sourceWidth - cropWidth) * focalX);
            int top = Math.round((sourceHeight - cropHeight) * focalY);
            left = Math.max(0, Math.min(left, sourceWidth - cropWidth));
            top = Math.max(0, Math.min(top, sourceHeight - cropHeight));
            Bitmap result = pool.get(cropWidth, cropHeight,
                    source.getConfig() != null ? source.getConfig() : Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(result);
            canvas.drawBitmap(source,
                    new Rect(left, top, left + cropWidth, top + cropHeight),
                    new Rect(0, 0, cropWidth, cropHeight),
                    new Paint(Paint.FILTER_BITMAP_FLAG));
            return result;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof FocalCropTransformation that && seed == that.seed;
        }

        @Override
        public int hashCode() {
            return 31 * FocalCropTransformation.class.hashCode() + seed;
        }

        @Override
        public void updateDiskCacheKey(@NonNull java.security.MessageDigest messageDigest) {
            messageDigest.update(("focal-crop-" + seed).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    public static void load(String text, String url, String fallbackUrl, ImageView view, boolean vod, int width, int height) {
        // 候选链只展开一次并快照传递：失败记冷却会改变 candidates() 排序，
        // 每次重算会让下标错位、跳过或重复尝试某个镜像。
        java.util.List<String> candidates = TextUtils.isEmpty(url) || url.contains("@")
                ? java.util.Collections.emptyList() : GithubProxy.candidates(url);
        load(text, url, fallbackUrl, view, vod, width, height, 0, candidates);
    }

    /**
     * mirrorAttempt：GitHub 图片（海报/logo 在 raw/release 上）首选镜像失败时
     * 依次换下一个候选镜像、最后直连，而不是单镜像失败就永久拉黑该图。
     * 候选展开不测速（主线程只读设置拼址）；带 @Cookie/@Headers 指令或敏感
     * 参数的地址 candidates 只给直连一个，不经公共镜像。
     */
    private static void load(String text, String url, String fallbackUrl, ImageView view,
                             boolean vod, int width, int height, int mirrorAttempt,
                             java.util.List<String> mirrorCandidates) {
        view.setScaleType(vod ? CENTER_CROP : FIT_CENTER);
        String fallback = TextUtils.equals(url, fallbackUrl) ? "" : fallbackUrl;
        if (!vod) view.setVisibility(TextUtils.isEmpty(url) && TextUtils.isEmpty(fallback) ? View.GONE : View.VISIBLE);
        if (TextUtils.isEmpty(url) || (mirrorAttempt == 0 && failed.contains(url))) {
            if (!TextUtils.isEmpty(fallback) && !failed.contains(fallback)) load(text, fallback, view, vod, width, height);
            else showTextDrawable(text, view);
        } else try {
            String loadUrl = mirrorCandidate(url, mirrorAttempt, mirrorCandidates);
            RequestBuilder<Drawable> builder = Glide.with(view).load(getUrl(loadUrl));
            if (!TextUtils.isEmpty(fallback) && !failed.contains(fallback)) {
                builder.listener(getFallbackListener(text, url, fallback, view, vod, width, height, mirrorAttempt, mirrorCandidates));
            } else {
                builder.listener(getListener(text, url, view, vod, width, height, mirrorAttempt, mirrorCandidates));
            }
            if (width <= 0 || height <= 0) {
                ViewGroup.LayoutParams lp = view.getLayoutParams();
                if (lp != null && lp.width > 0 && lp.height > 0) {
                    width = lp.width;
                    height = lp.height;
                }
            }
            if (width > 0 && height > 0) builder.override(width, height);
            if (vod) builder.centerCrop().into(view);
            else builder.fitCenter().into(view);
        } catch (Throwable e) {
            e.printStackTrace();
            showTextDrawable(text, view);
        }
    }

    /** 第 attempt 个镜像候选；无候选/已越界返回原地址（convert 再拼首选）。 */
    private static String mirrorCandidate(String url, int attempt,
                                          java.util.List<String> candidates) {
        if (attempt <= 0 || candidates == null || attempt >= candidates.size()) return url;
        return candidates.get(attempt);
    }

    /** 本次实际加载的候选（attempt 0 是 convert 拼的首选镜像），供失败冷却记账。 */
    private static String failedCandidate(String url, int attempt,
                                          java.util.List<String> candidates) {
        if (candidates == null || attempt >= candidates.size()) return url;
        return candidates.get(attempt);
    }

    private static boolean hasNextMirror(int attempt, java.util.List<String> candidates) {
        return candidates != null && attempt + 1 < candidates.size();
    }

    /** 入口归一化：trim、协议相对 // 补 https:、data: 返回空
     *  （Glide/Dart 都不解 data 图，走标题占位）。纯函数可单测。 */
    static String normalizeUrl(String url) {
        if (url == null) return "";
        String normalized = url.trim();
        if (normalized.startsWith("data:")) return "";
        if (normalized.startsWith("//")) return "https:" + normalized;
        return normalized;
    }

    public static Object getUrl(String url) {
        String param = null;
        url = normalizeUrl(url);
        if (url.isEmpty()) return "";
        url = UrlUtil.convert(url);
        if (url == null || url.startsWith("data:")) return "";
        boolean hasReferer = false;
        LazyHeaders.Builder builder = new LazyHeaders.Builder();
        if (url.contains("@Headers=")) hasReferer |= addHeader(builder, param = url.split("@Headers=")[1].split("@")[0]);
        if (url.contains("@Cookie=")) builder.addHeader(HttpHeaders.COOKIE, param = url.split("@Cookie=")[1].split("@")[0]);
        if (url.contains("@Referer=")) {
            builder.addHeader(HttpHeaders.REFERER, param = url.split("@Referer=")[1].split("@")[0]);
            hasReferer = true;
        }
        if (url.contains("@User-Agent=")) builder.addHeader(HttpHeaders.USER_AGENT, param = url.split("@User-Agent=")[1].split("@")[0]);
        int directive = ImageHeaderPolicy.firstDirective(url);
        url = directive < 0 ? url : url.substring(0, directive);
        String referer = ImageHeaderPolicy.doubanImageReferer(url, hasReferer);
        if (!TextUtils.isEmpty(referer)) builder.addHeader(HttpHeaders.REFERER, referer);
        return TextUtils.isEmpty(url) ? null : new GlideUrl(url, builder.build());
    }

    private static boolean addHeader(LazyHeaders.Builder builder, String header) {
        boolean hasReferer = false;
        Map<String, String> map = Json.toMap(Json.parse(header));
        for (Map.Entry<String, String> entry : map.entrySet()) {
            String key = UrlUtil.fixHeader(entry.getKey());
            if (ImageHeaderPolicy.isReferer(key)) hasReferer = true;
            builder.addHeader(key, entry.getValue());
        }
        return hasReferer;
    }

    private static Drawable getTextDrawable(String text) {
        text = TextUtils.isEmpty(text) ? "！" : text.substring(0, 1);
        return new TextDrawable.Builder().buildRoundRect(text, ColorGenerator.get400(text), ResUtil.dp2px(4));
    }

    private static void showTextDrawable(String text, ImageView view) {
        showTextDrawable(text, view, true);
    }

    private static void showTextDrawable(String text, ImageView view, boolean clear) {
        try {
            if (clear) Glide.with(view).clear(view);
        } catch (Throwable e) {
            e.printStackTrace();
        }
        view.setImageDrawable(getTextDrawable(text));
    }

    private static RequestListener<Drawable> getFallbackListener(String text, String url, String fallback, ImageView view, boolean vod, int width, int height, int mirrorAttempt, java.util.List<String> mirrorCandidates) {
        return new RequestListener<>() {
            @Override
            public boolean onLoadFailed(@Nullable GlideException e, Object model, @NonNull Target<Drawable> target, boolean isFirstResource) {
                GithubProxy.markCandidateFailed(failedCandidate(url, mirrorAttempt, mirrorCandidates), httpCode(e));
                if (hasNextMirror(mirrorAttempt, mirrorCandidates)) {
                    load(text, url, fallback, view, vod, width, height, mirrorAttempt + 1, mirrorCandidates);
                    return true;
                }
                failed.add(url);
                TmdbProxy.RouteSelector.failure(TmdbProxy.RouteSelector.Kind.IMAGE, TmdbProxy.routeForImageUrl(url));
                String autoFallback = TmdbProxy.nextAutoImageUrl(url);
                if (!TextUtils.isEmpty(autoFallback) && !failed.contains(autoFallback)) load(text, autoFallback, view, vod, width, height);
                else if (!TextUtils.isEmpty(fallback) && !failed.contains(fallback)) load(text, fallback, view, vod, width, height);
                else showTextDrawable(text, view, false);
                return true;
            }

            @Override
            public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                TmdbProxy.RouteSelector.success(TmdbProxy.RouteSelector.Kind.IMAGE, TmdbProxy.routeForImageUrl(url), 0);
                return false;
            }
        };
    }

    private static RequestListener<Drawable> getListener(String text, String url, ImageView view, boolean vod, int width, int height, int mirrorAttempt, java.util.List<String> mirrorCandidates) {
        return new RequestListener<>() {
            @Override
            public boolean onLoadFailed(@Nullable GlideException e, Object model, @NonNull Target<Drawable> target, boolean isFirstResource) {
                GithubProxy.markCandidateFailed(failedCandidate(url, mirrorAttempt, mirrorCandidates), httpCode(e));
                if (hasNextMirror(mirrorAttempt, mirrorCandidates)) {
                    load(text, url, "", view, vod, width, height, mirrorAttempt + 1, mirrorCandidates);
                    return true;
                }
                failed.add(url);
                TmdbProxy.RouteSelector.failure(TmdbProxy.RouteSelector.Kind.IMAGE, TmdbProxy.routeForImageUrl(url));
                String autoFallback = TmdbProxy.nextAutoImageUrl(url);
                if (!TextUtils.isEmpty(autoFallback) && !failed.contains(autoFallback)) {
                    load(text, autoFallback, view, vod, width, height);
                } else {
                    showTextDrawable(text, view, false);
                }
                return true;
            }

            @Override
            public boolean onResourceReady(Drawable resource, Object model, Target<Drawable> target, DataSource dataSource, boolean isFirstResource) {
                TmdbProxy.RouteSelector.success(TmdbProxy.RouteSelector.Kind.IMAGE, TmdbProxy.routeForImageUrl(url), 0);
                return false;
            }
        };
    }

    /** 从 Glide 失败根因里抠 HTTP 状态码：404 死图不冷却镜像。 */
    private static int httpCode(GlideException e) {
        if (e == null) return 0;
        for (Throwable cause : e.getRootCauses()) {
            int code = GithubProxy.httpCodeFromMessage(cause.getMessage());
            if (code != 0) return code;
        }
        return GithubProxy.httpCodeFromMessage(e.getMessage());
    }
}
