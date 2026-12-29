package com.github.maoyingshi.osc.tv.ui.helper;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

/**
 * 全应用原生按钮/chip/面板的共享浮雕面（与 Flutter {@code ui_glass.dart}
 * 的 emboss 语言一致）：垂直三段渐变（顶受光、底 shaded foot）+ 顶部
 * 1px 高光线 + 底部暗边线 + 描边，选中态渐变更强、描边更粗。
 * 旧实现只有斜向两段渐变（TL_BR）且玻璃关时全平，按钮像贴纸；
 * 这里玻璃开/关都画浮雕，区别只在填充 alpha（由调用方按可读地板给）。
 *
 * <p>自绘而非 GradientDrawable：GradientDrawable 的描边四边同色，
 * 做不出顶亮底暗；LayerDrawable 叠线又依赖未知高度。自绘同时给出
 * 圆角 outline，View elevation 的柔影形状与面一致。
 *
 * <p>每个状态一份实例（StateListDrawable 里不可共用），构造后不可变，
 * {@link #mutate()} 返回自身即可。颜色全部由调用方从主题 token 给，
 * 本类不读设置、不认主题，保证浅/深配对在调用处成对决定。
 */
public final class EmbossDrawable extends Drawable {

    private final int fill;
    private final int stroke;
    private final float strokeWidthPx;
    private final float[] radii;
    private final boolean selected;
    private final float density;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    /**
     * @param fill          面色（alpha 已由调用方按面板不透字地板定好）
     * @param stroke        描边色
     * @param strokeWidthPx 描边宽（px）
     * @param radiusPx      四角统一圆角（px）
     * @param selected      选中/激活态：渐变与高光加强一档
     * @param density       显示密度，用于高光线宽（传 ResUtil 的 dp 基准）
     */
    public EmbossDrawable(int fill, int stroke, float strokeWidthPx,
                          float radiusPx, boolean selected, float density) {
        this(fill, stroke, strokeWidthPx,
                new float[]{radiusPx, radiusPx, radiusPx, radiusPx,
                        radiusPx, radiusPx, radiusPx, radiusPx},
                selected, density);
    }

    /** 面板版：四角圆角可不同（底部浮层只圆上两角等）。 */
    public EmbossDrawable(int fill, int stroke, float strokeWidthPx,
                          float[] radii, boolean selected, float density) {
        this.fill = fill;
        this.stroke = stroke;
        this.strokeWidthPx = strokeWidthPx;
        this.radii = radii == null ? new float[8] : radii.clone();
        this.selected = selected;
        this.density = density > 0 ? density : 1f;
    }

    @Override
    public void draw(@NonNull Canvas canvas) {
        Rect bounds = getBounds();
        if (bounds.width() <= 0 || bounds.height() <= 0) return;
        rect.set(bounds);
        // 描边内缩半宽，避免描边被父容器裁掉一半。
        float inset = strokeWidthPx / 2f;
        RectF face = new RectF(rect.left + inset, rect.top + inset,
                rect.right - inset, rect.bottom - inset);
        path.reset();
        path.addRoundRect(face, radii, Path.Direction.CW);

        int alpha = Color.alpha(fill);
        boolean darkFace = luminance(fill) < 0.35f;
        // 顶受光、底 shaded：深面提亮幅度大、压暗幅度小，浅面反之，
        // 与 Flutter GlassSurface 的 dark/light 两档一致；选中再加强。
        float lift = (darkFace ? 0.20f : 0.30f) + (selected ? 0.08f : 0f);
        float shade = (darkFace ? 0.16f : 0.10f) + (selected ? 0.06f : 0f);
        int top = blend(fill, 0xFFFFFFFF, Math.min(lift, 0.42f));
        int bottom = blend(fill, 0xFF000000, Math.min(shade, 0.26f));
        paint.setAlpha(255);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(new LinearGradient(0, face.top, 0, face.bottom,
                new int[]{top, fill, bottom},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(path, paint);
        paint.setShader(null);

        canvas.save();
        canvas.clipPath(path);
        float lineInset = Math.max(radii[0], radii[2]) * 0.7f + density * 2f;
        float lineWidth = Math.max(1f, density);
        // 顶部高光线：两端渐隐，永不读成一条横带（用户否决过色带）。
        int highlight = Color.argb(
                darkFace ? (selected ? 190 : 150) : (selected ? 235 : 205),
                255, 255, 255);
        drawEdgeLine(canvas, face.left + lineInset, face.right - lineInset,
                face.top + strokeWidthPx + lineWidth / 2f, lineWidth, highlight);
        // 底部暗边：浮雕的下缘影，与顶高光成对。
        int shadowEdge = Color.argb(
                darkFace ? (selected ? 150 : 110) : (selected ? 84 : 56),
                0, 0, 0);
        drawEdgeLine(canvas, face.left + lineInset, face.right - lineInset,
                face.bottom - strokeWidthPx - lineWidth / 2f, lineWidth, shadowEdge);
        canvas.restore();

        if (strokeWidthPx > 0 && Color.alpha(stroke) > 0) {
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidthPx);
            paint.setColor(stroke);
            canvas.drawPath(path, paint);
        }
        // alpha 透传：填充 alpha 已含在渐变色里，这里只保证 getOpacity 语义。
        if (alpha == 0) paint.setAlpha(0);
    }

    private void drawEdgeLine(Canvas canvas, float left, float right, float y,
                              float width, int color) {
        if (right <= left) return;
        int clear = color & 0x00FFFFFF;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setShader(new LinearGradient(left, y, right, y,
                new int[]{clear, color, clear},
                new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawLine(left, y, right, y, paint);
        paint.setShader(null);
    }

    @Override
    public void getOutline(@NonNull Outline outline) {
        Rect bounds = getBounds();
        float radius = radii[0];
        boolean uniform = true;
        for (float value : radii) if (value != radius) uniform = false;
        if (uniform) outline.setRoundRect(bounds, radius);
        else outline.setRect(bounds);
        outline.setAlpha(Color.alpha(fill) / 255f);
    }

    @Override
    public void setAlpha(int alpha) {
        // 状态列表不靠 alpha 区分；填充 alpha 构造时已定。
    }

    @Override
    public void setColorFilter(@Nullable ColorFilter colorFilter) {
        paint.setColorFilter(colorFilter);
    }

    @Override
    public int getOpacity() {
        return Color.alpha(fill) >= 0xF0 ? PixelFormat.OPAQUE : PixelFormat.TRANSLUCENT;
    }

    /** 同色混合（保留原 alpha）：顶/底渐变色由此派生。 */
    public static int blend(int color, int over, float amount) {
        float keep = 1f - amount;
        return Color.argb(Color.alpha(color),
                Math.round(Color.red(color) * keep + Color.red(over) * amount),
                Math.round(Color.green(color) * keep + Color.green(over) * amount),
                Math.round(Color.blue(color) * keep + Color.blue(over) * amount));
    }

    private static float luminance(int color) {
        return (0.2126f * Color.red(color) + 0.7152f * Color.green(color)
                + 0.0722f * Color.blue(color)) / 255f;
    }
}
