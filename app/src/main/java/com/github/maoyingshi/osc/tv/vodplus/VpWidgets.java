package com.github.maoyingshi.osc.tv.vodplus;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.ShapeDrawable;
import android.graphics.drawable.shapes.PathShape;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fongmi.vodplus.module.MediaCard;
import com.fongmi.vodplus.module.PageWidgets;
import com.github.maoyingshi.osc.tv.theme.ThemeController;
import com.github.maoyingshi.osc.tv.theme.ThemeTokens;
import com.github.maoyingshi.osc.tv.ui.dialog.DialogControlTheme;
import com.github.maoyingshi.osc.tv.utils.ImgUtil;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.function.IntConsumer;

/** PageWidgets：宿主主题控件（tokens 直画 + 玻璃浮雕），模块不自带配色。 */
public final class VpWidgets implements PageWidgets {

    private final Context context;
    private final VpPageHost host;

    VpWidgets(Context context, VpPageHost host) {
        this.context = context;
        this.host = host;
    }

    private ThemeTokens tokens() { return ThemeController.current(); }
    private int dp(int v) { return com.fongmi.vodplus.module.ModuleUi.dp(context, v); }

    private GradientDrawable pill(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(999));
        d.setColor(fill);
        d.setStroke(Math.max(1, dp(1)), stroke);
        return d;
    }

    @Override public TextView text(String value, Text style) {
        TextView t = com.fongmi.vodplus.module.ModuleUi.label(context, value, style);
        ThemeTokens tokens = tokens();
        t.setTextColor(style == Text.SECONDARY || style == Text.CAPTION
                ? tokens.colorOnSurfaceVariant() : tokens.colorOnSurface());
        t.setAlpha(1f);
        return t;
    }

    @Override public TextView chip(String value, Runnable action) {
        TextView chip = new TextView(context);
        chip.setText(value);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(14), dp(7), dp(14), dp(7));
        ThemeTokens tokens = tokens();
        chip.setTextColor(tokens.colorOnSurface());
        chip.setBackground(pill(tokens.colorSurfaceContainerHigh(), tokens.colorOutlineVariant()));
        chip.setElevation(dp(2));
        if (action != null) chip.setOnClickListener(v -> action.run());
        return chip;
    }

    @Override public ImageView icon(Icon icon, String description, Runnable action) {
        ImageView view = new ImageView(context);
        view.setContentDescription(description);
        view.setPadding(dp(10), dp(10), dp(10), dp(10));
        view.setImageDrawable(vector(iconPath(icon), 24));
        view.setColorFilter(tokens().colorOnSurface());
        DialogControlTheme.applyIconButton(view, DialogControlTheme.tokens());
        if (action != null) view.setOnClickListener(v -> action.run());
        return view;
    }

    private static String iconPath(Icon icon) {
        if (icon == null) return "M4,4 L20,20 M20,4 L4,20";
        switch (icon) {
            case SEARCH: return "M15.5,14 L20,18.5 L18.5,20 L14,15.5 A6,6 0 1,1 15.5,14 M10,4 A6,6 0 1,0 10,16 A6,6 0 1,0 10,4";
            case SETTINGS: return "M10,8 A2,2 0 1,0 10,12 A2,2 0 1,0 10,8 M19,13 L21,12 L20,9 L18,9 A8,8 0 0,0 16,7 L16,5 L13,4 L12,6 A8,8 0 0,0 10,6 L9,4 L6,5 L6,7 A8,8 0 0,0 4,9 L2,9 L3,12 L5,13 A8,8 0 0,0 6,15 L6,17 L9,18 L10,16 A8,8 0 0,0 12,16 L13,18 L16,17 L16,15 A8,8 0 0,0 18,13 Z";
            case REFRESH: return "M17,3 A9,9 0 1,0 21,12 L19,12 A7,7 0 1,1 15,5 L15,9 L21,9 L21,3 Z";
            case BACK: return "M15,4 L7,12 L15,20 L17,18 L11,12 L17,6 Z";
            case FORWARD: return "M9,4 L17,12 L9,20 L7,18 L13,12 L7,6 Z";
            default: return "M4,4 L20,20 M20,4 L4,20";
        }
    }

    @Override public EditText search(String hint) {
        EditText edit = new EditText(context);
        edit.setHint(hint);
        edit.setSingleLine(true);
        ThemeTokens tokens = tokens();
        edit.setTextColor(tokens.colorOnSurface());
        edit.setHintTextColor(tokens.colorOnSurfaceVariant());
        edit.setBackground(pill(tokens.colorSurfaceContainerHigh(), tokens.colorOutlineVariant()));
        edit.setPadding(dp(16), dp(10), dp(16), dp(10));
        return edit;
    }

    @Override public void surface(View view) {
        if (view == null) return;
        ThemeTokens tokens = tokens();
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(16));
        d.setColor(tokens.colorSurfaceContainer());
        d.setStroke(Math.max(1, dp(1)), tokens.colorOutlineVariant());
        view.setBackground(d);
        view.setElevation(dp(3));
    }

    @Override public android.graphics.drawable.Drawable vector(String path, int sizeDp) {
        try {
            android.graphics.Path p = androidx.core.graphics.PathParser.createPathFromPathData(path);
            ShapeDrawable drawable = new ShapeDrawable(new PathShape(p, 24f, 24f));
            drawable.getPaint().setColor(tokens().colorOnSurface());
            int size = dp(sizeDp <= 0 ? 24 : sizeDp);
            drawable.setIntrinsicWidth(size);
            drawable.setIntrinsicHeight(size);
            return drawable;
        } catch (Throwable e) {
            return new GradientDrawable();
        }
    }

    @Override public View categories(List<String> labels, int current, IntConsumer selected) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        if (labels != null) for (int i = 0; i < labels.size(); i++) {
            final int index = i;
            TextView chip = chip(labels.get(i), () -> { if (selected != null) selected.accept(index); });
            if (i == current) {
                ThemeTokens tokens = tokens();
                chip.setBackground(pill(tokens.colorPrimaryContainer(), tokens.colorPrimary()));
                chip.setTextColor(tokens.colorOnPrimaryContainer());
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            chip.setLayoutParams(lp);
            row.addView(chip);
        }
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(row);
        return scroll;
    }

    @Override public View recommendations(JSONArray cards) {
        if (cards == null || cards.length() == 0) return null;
        LinearLayout grid = new LinearLayout(context);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = null;
        for (int i = 0; i < cards.length(); i++) {
            JSONObject card = cards.optJSONObject(i);
            if (card == null) continue;
            if (i % 3 == 0) {
                row = new LinearLayout(context);
                row.setOrientation(LinearLayout.HORIZONTAL);
                grid.addView(row);
            }
            String title = card.optString("title", card.optString("name", ""));
            MediaCard media = mediaCard(dp(110), dp(170));
            media.bind(title, card.optString("poster", card.optString("pic", "")),
                    card.optString("remarks", ""), 0,
                    () -> host.searchByTitle(title));
            View view = media.view();
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            view.setLayoutParams(lp);
            row.addView(view);
        }
        return grid;
    }

    @Override public void mediaSurface(View view) {
        if (view == null) return;
        ThemeTokens tokens = tokens();
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(12));
        d.setColor(tokens.colorSurfaceContainerHigh());
        d.setStroke(Math.max(1, dp(1)), tokens.colorOutlineVariant());
        view.setBackground(d);
    }

    @Override public void floatingAction(TextView view) {
        if (view == null) return;
        ThemeTokens tokens = tokens();
        view.setTextColor(tokens.colorOnPrimary());
        view.setBackground(pill(tokens.colorPrimary(), tokens.colorPrimary()));
        view.setElevation(dp(6));
        view.setPadding(dp(16), dp(10), dp(16), dp(10));
    }

    @Override public MediaCard mediaCard(int width, int height) {
        return new VpMediaCard(context, width, height);
    }

    static final class VpMediaCard implements MediaCard {
        private final FrameLayout root;
        private final ImageView poster;
        private final TextView caption;
        private final TextView remarks;

        VpMediaCard(Context context, int width, int height) {
            root = new FrameLayout(context);
            root.setLayoutParams(new LinearLayout.LayoutParams(
                    width > 0 ? width : LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            LinearLayout column = new LinearLayout(context);
            column.setOrientation(LinearLayout.VERTICAL);
            poster = new ImageView(context);
            poster.setScaleType(ImageView.ScaleType.CENTER_CROP);
            poster.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, height > 0 ? height : ModuleUiDp.dp(context, 160)));
            caption = new TextView(context);
            caption.setMaxLines(2);
            caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
            remarks = new TextView(context);
            remarks.setMaxLines(1);
            remarks.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            column.addView(poster);
            column.addView(caption);
            column.addView(remarks);
            root.addView(column);
        }

        @Override public View view() { return root; }

        @Override public void bind(String title, String posterUrl, String remarksText, int progress, Runnable action) {
            caption.setText(title);
            remarks.setText(remarksText);
            ThemeTokens tokens = ThemeController.current();
            caption.setTextColor(tokens.colorOnSurface());
            remarks.setTextColor(tokens.colorOnSurfaceVariant());
            ImgUtil.load(title, posterUrl, poster, true);
            root.setOnClickListener(action == null ? null : v -> action.run());
        }

        @Override public void recycle() {
            ImgUtil.clear(poster);
            root.setOnClickListener(null);
        }
    }

    static final class ModuleUiDp {
        static int dp(Context c, int v) { return com.fongmi.vodplus.module.ModuleUi.dp(c, v); }
    }
}
