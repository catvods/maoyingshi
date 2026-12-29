package com.github.maoyingshi.osc.tv.theme;

import android.animation.AnimatorInflater;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Switch;

import androidx.annotation.Nullable;

import com.github.maoyingshi.osc.tv.R;

/**
 * 原生页的图形开关，形态与配色逐项对齐 Flutter 侧 {@code UiStyleSwitch}
 * （flutter_module/lib/ui_style.dart）：跟随当前界面风格
 * （原生 / iOS / 鸿蒙 / Material），而不是原生 SwitchMaterial 的默认灰样式。
 *
 * <p>风格读 ui_config 通道持久化的 {@code ui_style}（C1ScreenActivity 的
 * getPreferences 私有文件，见 {@link #persistedStyleId(Context)}）；主题色取
 * {@link ThemeController#current()} 的 token，与 Flutter scheme 同源。
 * iOS 开态绿轨、鸿蒙/Material/原生开态主题 primary 轨，Material 开态钮带对勾，
 * 原生是 stock Material 开关形态（无对勾）。
 *
 * <p>禁用态不做原生开关那种整体变淡：与 Flutter 侧一致（onChanged 为空时
 * 配色不变），轨道/钮保持足够对比，只是不能拨——未安装模块的关态开关
 * 因此看得清。状态语义由调用方决定，本控件只管画与拨。
 */
public class UiStyleSwitchView extends View {

    public interface OnCheckedChangeListener {
        void onCheckedChanged(UiStyleSwitchView view, boolean checked);
    }

    private static final String STYLE_IOS = "ios";
    private static final String STYLE_HARMONY = "harmony";
    private static final String STYLE_MATERIAL = "material";

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final Path checkPath = new Path();

    private String styleId = "";
    private boolean checked;
    /** 0 = 关，1 = 开；拨动时 180ms easeOut 过渡，与 Flutter 侧一致。 */
    private float fraction;
    private ValueAnimator animator;
    private OnCheckedChangeListener listener;

    public UiStyleSwitchView(Context context) {
        super(context);
        init();
    }

    public UiStyleSwitchView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    public UiStyleSwitchView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init();
    }

    private void init() {
        // 钮的投影（iOS/鸿蒙）走 shadow layer，小控件用软件层最稳。
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        setFocusable(true);
        setClickable(true);
        // Same press feedback as the Material button family
        // (button_press): scale down while pressed, elastic
        // rebound on release. It only runs once onTouchEvent /
        // onKeyDown actually set the pressed state below.
        setStateListAnimator(AnimatorInflater.loadStateListAnimator(
                getContext(), R.animator.button_press));
        refreshStyle();
    }

    /**
     * ui_style 的持久化位置：C1ScreenActivity 在 ui_config 通道里用
     * {@code getPreferences(MODE_PRIVATE)} 存，文件名为其 local class name
     * （{@code flutter.C1ScreenActivity}）。这里按同一名字读，读不到再退
     * 简单类名文件兜底；空 = 从未选过 = 原生。
     */
    public static String persistedStyleId(Context context) {
        String id = context.getSharedPreferences("flutter.C1ScreenActivity", Context.MODE_PRIVATE)
                .getString("ui_style", "");
        if (id == null || id.isEmpty()) {
            id = context.getSharedPreferences("C1ScreenActivity", Context.MODE_PRIVATE)
                    .getString("ui_style", "");
        }
        return id == null ? "" : id;
    }

    /** 重读界面风格（行复用/页面重进时调用，风格可能刚在外面改过）。 */
    public void refreshStyle() {
        String id = persistedStyleId(getContext());
        if (!id.equals(styleId)) {
            styleId = id;
            requestLayout();
        }
        invalidate();
    }

    public boolean isChecked() {
        return checked;
    }

    /** 设状态不触发监听、不播动画（列表绑定/复用时用）。 */
    public void setChecked(boolean value) {
        if (animator != null) animator.cancel();
        checked = value;
        fraction = value ? 1f : 0f;
        invalidate();
    }

    public void setOnCheckedChangeListener(@Nullable OnCheckedChangeListener listener) {
        this.listener = listener;
    }

    @Override
    public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        // 禁用时不抢焦点（TV 遥控不该停在拨不动的开关上），但配色不淡化。
        setFocusable(enabled);
        invalidate();
    }

    // 几何（dp），与 UiStyleSwitch 一致：宽 / 高 / 钮径。
    private float trackWidthDp() {
        return switch (styleId) {
            case STYLE_IOS -> 51f;
            case STYLE_HARMONY -> 54f;
            default -> 52f;
        };
    }

    private float trackHeightDp() {
        return STYLE_IOS.equals(styleId) ? 31f : 32f;
    }

    private float thumbDp() {
        return switch (styleId) {
            case STYLE_IOS -> 27f;
            case STYLE_HARMONY -> 26f;
            default -> 24f;
        };
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(
                resolveSize(Math.max(Math.round(dp(trackWidthDp())), getSuggestedMinimumWidth()), widthMeasureSpec),
                resolveSize(Math.max(Math.round(dp(trackHeightDp())), getSuggestedMinimumHeight()), heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        ThemeTokens tokens = ThemeController.current();
        boolean dark = ThemeController.isNight(getContext());
        boolean materialLike = !STYLE_IOS.equals(styleId) && !STYLE_HARMONY.equals(styleId);

        float width = dp(trackWidthDp());
        float height = dp(trackHeightDp());
        float left = (getWidth() - width) / 2f;
        float top = (getHeight() - height) / 2f;
        trackRect.set(left, top, left + width, top + height);
        float radius = height / 2f;

        // Paired, opaque colours only: under glass tokens colorOutline
        // is the translucent GLASS_OUTLINE sentinel and the surface
        // steps carry glass alpha, which left the off track / stroke /
        // thumb near-invisible on light surfaces. The switch is a
        // control, not a glass face: strip alpha, and when the outline
        // slot holds the glass sentinel fall back to its paired
        // on-surface-variant. Light iOS/Harmony off tracks are one
        // step darker so they read on a white card.
        int outline = opaque((tokens.colorOutline() >>> 24) < 0xFF
                ? tokens.colorOnSurfaceVariant() : tokens.colorOutline());
        int trackOn = STYLE_IOS.equals(styleId) ? 0xFF34C759 : opaque(tokens.colorPrimary());
        int trackOff = switch (styleId) {
            case STYLE_IOS -> dark ? 0xFF39393D : 0xFFDCDCE0;
            case STYLE_HARMONY -> dark ? 0xFF3A3F47 : 0xFFC9CFD8;
            default -> opaque(tokens.colorSurfaceContainerHighest());
        };
        paint.setStyle(Paint.Style.FILL);
        paint.clearShadowLayer();
        paint.setColor(lerpColor(trackOff, trackOn, fraction));
        canvas.drawRoundRect(trackRect, radius, radius, paint);

        // Material/原生关态：2dp outline 描边，开态无描边（按 fraction 淡出）。
        if (materialLike && fraction < 1f) {
            float stroke = dp(2f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setColor(withAlpha(outline, 1f - fraction));
            RectF border = new RectF(trackRect);
            border.inset(stroke / 2f, stroke / 2f);
            canvas.drawRoundRect(border, radius - stroke / 2f, radius - stroke / 2f, paint);
        }

        // 钮：Material/原生关态小钮（16dp）开态大钮（24dp），其余恒定钮径。
        float thumbDp = thumbDp();
        float thumbSizeDp = materialLike ? 16f + (thumbDp - 16f) * fraction : thumbDp;
        float thumbSize = dp(thumbSizeDp);
        float inset = dp((trackHeightDp() - thumbDp) / 2f);
        float thumbLeft = left + inset + (width - thumbSize - inset * 2f) * fraction;
        float cx = thumbLeft + thumbSize / 2f;
        float cy = top + height / 2f;

        int thumbColor = materialLike
                ? lerpColor(outline, opaque(tokens.colorOnPrimary()), fraction)
                : Color.WHITE;
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(thumbColor);
        if (!materialLike) {
            // Flutter 侧 black alpha 46、blur 4、offset (0,2)。
            paint.setShadowLayer(dp(4f), 0f, dp(2f), Color.argb(46, 0, 0, 0));
        } else {
            paint.clearShadowLayer();
        }
        canvas.drawCircle(cx, cy, thumbSize / 2f, paint);
        paint.clearShadowLayer();

        // Material 开态钮上对勾（原生 stock 开关无对勾）。
        if (STYLE_MATERIAL.equals(styleId) && fraction > 0f) {
            float s = dp(16f) / 2f;
            checkPath.reset();
            checkPath.moveTo(cx - s * 0.55f, cy + s * 0.05f);
            checkPath.lineTo(cx - s * 0.15f, cy + s * 0.45f);
            checkPath.lineTo(cx + s * 0.6f, cy - s * 0.45f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2f));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(withAlpha(opaque(tokens.colorPrimary()), fraction));
            canvas.drawPath(checkPath, paint);
        }

        // TV 遥控焦点环：贴轨道外一圈 primary 描边。
        if (isFocused()) {
            float stroke = dp(2f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setColor(opaque(tokens.colorPrimary()));
            RectF ring = new RectF(trackRect);
            ring.inset(-stroke, -stroke);
            canvas.drawRoundRect(ring, radius + stroke, radius + stroke, paint);
        }
    }

    private static int lerpColor(int from, int to, float fraction) {
        int a = Math.round(Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * fraction);
        int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * fraction);
        int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * fraction);
        int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * fraction);
        return Color.argb(a, r, g, b);
    }

    private static int opaque(int color) {
        return color | 0xFF000000;
    }

    private static int withAlpha(int color, float fraction) {
        return Color.argb(Math.round(Color.alpha(color) * fraction),
                Color.red(color), Color.green(color), Color.blue(color));
    }

    /** 与 CompoundButton.toggle() 同义：宿主行转发点击时用。 */
    public void toggle() {
        performClick();
    }

    @Override
    public boolean performClick() {
        if (!isEnabled()) return false;
        super.performClick();
        checked = !checked;
        animateTo(checked ? 1f : 0f);
        if (listener != null) listener.onCheckedChanged(this, checked);
        return true;
    }

    private void animateTo(float target) {
        if (animator != null) animator.cancel();
        animator = ValueAnimator.ofFloat(fraction, target);
        animator.setDuration(180);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(animation -> {
            fraction = (float) animation.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                setPressed(true);
                return true;
            case MotionEvent.ACTION_MOVE:
                // Sliding off the switch cancels the press, like
                // every stock control: releasing outside must not
                // toggle (it used to, wherever the finger lifted).
                if (event.getX() < 0 || event.getX() > getWidth()
                        || event.getY() < 0 || event.getY() > getHeight()) {
                    setPressed(false);
                }
                return true;
            case MotionEvent.ACTION_UP:
                boolean wasPressed = isPressed();
                setPressed(false);
                if (wasPressed) performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                setPressed(false);
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (isEnabled() && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_SPACE)) {
            if (event.getRepeatCount() == 0) setPressed(true);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (isEnabled() && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER
                || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_SPACE)) {
            setPressed(false);
            performClick();
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override
    protected void onFocusChanged(boolean gainFocus, int direction, @Nullable Rect previouslyFocusedRect) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect);
        invalidate();
    }

    @Override
    public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(Switch.class.getName());
        info.setCheckable(true);
        info.setChecked(checked);
    }

    @Override
    protected void onDetachedFromWindow() {
        setPressed(false);
        if (animator != null) animator.cancel();
        super.onDetachedFromWindow();
    }
}
