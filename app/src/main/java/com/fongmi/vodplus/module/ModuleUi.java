package com.fongmi.vodplus.module;

// VodPlus SDK 11 host API (implemented by 陌奥影视 host; signatures per vodplus-module-dev api.txt).
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

public final class ModuleUi {

    private ModuleUi() {}

    public static int dp(Context context, int value) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value,
                context.getResources().getDisplayMetrics()));
    }

    public static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private static GradientDrawable pill(Context context, int fill) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(context, 999));
        d.setColor(fill);
        d.setStroke(Math.max(1, dp(context, 1)), 0x33000000);
        return d;
    }

    public static Button button(Context context, String text, Runnable action) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setBackground(pill(context, 0x22FFFFFF));
        b.setPadding(dp(context, 16), dp(context, 8), dp(context, 16), dp(context, 8));
        if (action != null) b.setOnClickListener(v -> action.run());
        return b;
    }

    public static Button primary(Context context, String text, Runnable action) {
        Button b = button(context, text, action);
        b.setBackground(pill(context, 0xFF3B82F6));
        b.setTextColor(0xFFFFFFFF);
        return b;
    }

    public static RadioButton radio(Context context, String text) {
        RadioButton r = new RadioButton(context);
        r.setText(text);
        return r;
    }

    public static TextView panelTitle(Context context, String text) {
        TextView t = new TextView(context);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(context, 20), dp(context, 16), dp(context, 20), dp(context, 8));
        return t;
    }

    public static Button textButton(Context context, String text, Runnable action) {
        Button b = new Button(context);
        b.setText(text);
        b.setAllCaps(false);
        b.setBackground(null);
        if (action != null) b.setOnClickListener(v -> action.run());
        return b;
    }

    public static View tabs(Context context, String[] labels, int current, java.util.function.IntConsumer selected) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        if (labels != null) {
            for (int i = 0; i < labels.length; i++) {
                final int index = i;
                TextView chip = new TextView(context);
                chip.setText(labels[i]);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(dp(context, 14), dp(context, 7), dp(context, 14), dp(context, 7));
                chip.setBackground(pill(context, i == current ? 0x553B82F6 : 0x22FFFFFF));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                lp.setMargins(dp(context, 4), dp(context, 4), dp(context, 4), dp(context, 4));
                chip.setLayoutParams(lp);
                chip.setOnClickListener(v -> { if (selected != null) selected.accept(index); });
                row.addView(chip);
            }
        }
        HorizontalScrollView hsv = new HorizontalScrollView(context);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.addView(row);
        return hsv;
    }

    public static View card(Context context, View content, Runnable action) {
        LinearLayout box = column(context);
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(context, 16));
        d.setColor(0x18FFFFFF);
        d.setStroke(Math.max(1, dp(context, 1)), 0x22FFFFFF);
        box.setBackground(d);
        box.setPadding(dp(context, 14), dp(context, 12), dp(context, 14), dp(context, 12));
        if (content != null) box.addView(content);
        if (action != null) box.setOnClickListener(v -> action.run());
        return box;
    }

    public static TextView label(Context context, CharSequence text, PageWidgets.Text style) {
        TextView t = new TextView(context);
        t.setText(text);
        float sp = 14f;
        if (style != null) {
            switch (style) {
                case TITLE: sp = 20f; t.setTypeface(Typeface.DEFAULT_BOLD); break;
                case HEADING: sp = 16f; t.setTypeface(Typeface.DEFAULT_BOLD); break;
                case SECONDARY: sp = 13f; t.setAlpha(0.75f); break;
                case CAPTION: sp = 12f; t.setAlpha(0.65f); break;
                default: break;
            }
        }
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return t;
    }

    public static View assistChip(Context context, String text) {
        TextView chip = new TextView(context);
        chip.setText(text);
        chip.setPadding(dp(context, 12), dp(context, 6), dp(context, 12), dp(context, 6));
        chip.setBackground(pill(context, 0x22FFFFFF));
        return chip;
    }

    public static Input input(Context context, String label, String hint, boolean password) {
        LinearLayout box = column(context);
        if (label != null && !label.isEmpty()) box.addView(label(context, label, PageWidgets.Text.SECONDARY));
        EditText editor = new EditText(context);
        editor.setHint(hint);
        editor.setSingleLine(true);
        if (password) editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        editor.setBackground(pill(context, 0x18FFFFFF));
        editor.setPadding(dp(context, 14), dp(context, 10), dp(context, 14), dp(context, 10));
        box.addView(editor);
        return new Input(box, editor);
    }

    public static final class Input {
        public final LinearLayout view;
        public final EditText editor;
        Input(LinearLayout view, EditText editor) { this.view = view; this.editor = editor; }
        public String text() { return editor.getText() == null ? "" : editor.getText().toString(); }
        /**
         * 回填已保存值：input() 第三参是 hint 不是初始值，恢复记忆须走这里。
         * 与当前文本相同则 no-op，避免在 TextWatcher 里回填造成递归触发；
         * 光标移到末尾。watcher 仍会收到一次正常变更通知，模块若在
         * watcher 里再 setText 同值会被上面的 no-op 挡住。
         */
        public void setText(String value) {
            String next = value == null ? "" : value;
            CharSequence current = editor.getText();
            if (current != null && next.equals(current.toString())) return;
            editor.setText(next);
            editor.setSelection(editor.getText() == null ? 0 : editor.getText().length());
        }
    }
}
