package com.github.maoyingshi.osc.tv.ui.custom;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;

import com.github.maoyingshi.osc.tv.R;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.helper.PlaybackPanelTheme;

import java.lang.ref.WeakReference;

import static android.view.View.MeasureSpec.AT_MOST;
import static android.view.View.MeasureSpec.makeMeasureSpec;
import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Shared overflow for the compact detail, fusion and playback action rows. */
public final class DetailMoreMenu {

    private static WeakReference<PopupWindow> showing;

    private DetailMoreMenu() {}

    public record Action(@StringRes int label, @DrawableRes int icon, boolean enabled, Runnable callback) {
        private boolean isTheme() {
            return label == R.string.metadata_switch_light || label == R.string.metadata_switch_dark;
        }
    }

    public static Action match(boolean enabled, Runnable callback) {
        return new Action(R.string.metadata_match_action, R.drawable.ic_search, enabled, callback);
    }

    public static Action season(Runnable callback) {
        return new Action(R.string.metadata_manual_season_action, R.drawable.ic_audio_list, true, callback);
    }

    public static Action theme(boolean light, Runnable callback) {
        return light ? new Action(R.string.metadata_switch_dark, R.drawable.ic_control_night_mode_high, true, callback)
                : new Action(R.string.metadata_switch_light, R.drawable.ic_widget_bright_high, true, callback);
    }

    public static void show(View anchor, boolean light, Action... actions) {
        if (!anchor.isAttachedToWindow()) return;
        if (showing != null && showing.get() != null && showing.get().isShowing()) return;
        PopupWindow popup = create(anchor.getContext(), light, actions);
        if (popup == null) return;
        Rect frame = new Rect();
        anchor.getWindowVisibleDisplayFrame(frame);
        int width = Math.min(frame.width(), anchor.getRootView().getWidth()) - dp(anchor.getContext(), 24);
        int[] loc = new int[2];
        anchor.getLocationOnScreen(loc);
        int below = frame.bottom - (loc[1] + anchor.getHeight());
        int above = loc[1] - frame.top;
        boolean dropDown = below >= above;
        int height = Math.max(below, above);
        if (width <= 0 || height <= 0) return;
        View content = popup.getContentView();
        content.measure(makeMeasureSpec(width, AT_MOST), makeMeasureSpec(height, AT_MOST));
        popup.setWidth(content.getMeasuredWidth());
        popup.setHeight(Math.min(content.getMeasuredHeight(), height));
        showing = new WeakReference<>(popup);
        popup.setOnDismissListener(() -> {
            if (showing != null && showing.get() == popup) showing = null;
            if (anchor.isAttachedToWindow() && anchor.isFocusable()) anchor.requestFocus();
        });
        int x = loc[0] + anchor.getWidth() - popup.getWidth();
        int y = dropDown ? loc[1] + anchor.getHeight() : loc[1] - popup.getHeight();
        popup.showAtLocation(anchor, Gravity.NO_GRAVITY, Math.max(frame.left, x), Math.max(frame.top, y));
    }

    static PopupWindow create(Context context, boolean light, Action... actions) {
        ScrollView scroll = new ScrollView(context);
        // Only individual actions should receive keyboard focus and its highlight.
        scroll.setFocusable(false);
        LinearLayout rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        rows.setMinimumWidth(dp(context, 164));
        int inset = dp(context, 6);
        rows.setPadding(inset, inset, inset, inset);
        scroll.addView(rows, MATCH_PARENT, WRAP_CONTENT);
        PopupWindow popup = new PopupWindow(scroll, WRAP_CONTENT, WRAP_CONTENT, true);
        ThemeTokens tokens = PlaybackPanelTheme.tokens(context);
        boolean surfaceLight = luminance(tokens.colorSurfaceContainer()) > 0.5;
        int line = withAlpha(surfaceLight == light ? tokens.colorOutlineVariant() : tokens.colorInverseOnSurface(), 0x66);
        GradientDrawable surface = new GradientDrawable();
        int fill = surfaceLight == light ? tokens.colorSurfaceContainer() : tokens.colorInverseSurface();
        surface.setColor(withAlpha(fill,
                com.github.maoyingshi.osc.tv.theme.ThemeController.glassEnabled()
                        ? ThemeTokens.alphaByte(ThemeTokens.PANEL_FULL_ALPHA,
                                com.github.maoyingshi.osc.tv.theme.ThemeController
                                        .glassTranslucency())
                        : 0xFF));
        surface.setCornerRadius(dp(context, 18));
        surface.setStroke(Math.max(1, dp(context, 1) / 2), line);
        popup.setBackgroundDrawable(surface);
        popup.setElevation(dp(context, 10));
        popup.setOutsideTouchable(true);
        for (Action action : actions) {
            if (action == null) continue;
            TextView item = item(context, light, action);
            if (rows.getChildCount() > 0 && action.isTheme()) {
                // Draw the group separator without letting it dictate the popup width.
                GradientDrawable divider = new GradientDrawable();
                divider.setColor(line);
                divider.setSize(-1, 1);
                int side = dp(context, 12);
                item.setForeground(new InsetDrawable(divider, side, 0, side, 0));
                item.setForegroundGravity(Gravity.FILL_HORIZONTAL | Gravity.TOP);
            }
            if (action.enabled) item.setOnClickListener(view -> {
                popup.dismiss();
                action.callback.run();
            });
            rows.addView(item, MATCH_PARENT, WRAP_CONTENT);
        }
        return rows.getChildCount() == 0 ? null : popup;
    }

    private static TextView item(Context context, boolean light, Action action) {
        TextView item = new TextView(context);
        item.setText(action.label);
        ThemeTokens tokens = PlaybackPanelTheme.tokens(context);
        boolean surfaceLight = luminance(tokens.colorSurfaceContainer()) > 0.5;
        item.setTextColor(surfaceLight == light ? tokens.colorOnSurface() : tokens.colorInverseOnSurface());
        item.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
            }
        });
        item.setTextSize(15);
        item.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        item.setMinHeight(dp(context, 48));
        int side = dp(context, 12);
        int vertical = dp(context, 8);
        item.setPaddingRelative(side, vertical, side, vertical);
        Drawable icon = context.getDrawable(action.icon).mutate();
        icon.setBounds(0, 0, dp(context, 20), dp(context, 20));
        icon.setTint(surfaceLight == light ? tokens.colorOnSurfaceVariant() : tokens.colorInverseOnSurface());
        item.setCompoundDrawablesRelative(icon, null, null, null);
        item.setCompoundDrawablePadding(side);
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(dp(context, 12));
        mask.setColor(Color.WHITE);
        GradientDrawable focused = new GradientDrawable();
        focused.setCornerRadius(dp(context, 12));
        focused.setColor(withAlpha(tokens.colorPrimaryContainer(), 0xCC));
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_focused}, focused);
        states.addState(new int[]{}, new GradientDrawable());
        item.setBackground(new RippleDrawable(ColorStateList.valueOf(withAlpha(tokens.colorPrimary(), 0x33)), states, mask));
        item.setEnabled(action.enabled);
        item.setFocusable(action.enabled);
        if (!action.enabled) item.setAlpha(0.5f);
        return item;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    private static double luminance(int color) {
        return (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0;
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
