package app.nutrilog;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Design {
    static final int INK = 0xff222b20;
    static final int MUTED = 0xff586253;
    static final int PAPER = 0xfff6f5ee;
    static final int WHITE = 0xfffffef8;
    static final int LINE = 0xffdedfd3;
    static final int GREEN = 0xff294a35;
    static final int LIME = 0xffd7eb9f;
    static final int PALE = 0xffe9efd9;
    static final int ERROR = 0xff9d3b31;
    static final int[] MACRO_COLORS = {0xff517d57, 0xffa66f32, 0xff687b99};

    final Context context;

    Design(Context context) {
        this.context = context;
    }

    int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    RippleDrawable ripple(int color, int radius, int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(0x1c52785a),
                shape(color, radius, stroke), shape(Color.WHITE, radius, 0));
    }

    TextView text(CharSequence value, int size, int tone, boolean bold) {
        TextView text = new TextView(context);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(tone);
        text.setIncludeFontPadding(false);
        text.setLineSpacing(dp(3), 1);
        if (bold) text.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return text;
    }

    LinearLayout column() {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    LinearLayout row() {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    void allPadding(View view, int amount) {
        view.setPadding(dp(amount), dp(amount), dp(amount), dp(amount));
    }

    void gap(LinearLayout parent, int height) {
        parent.addView(new View(context), new LinearLayout.LayoutParams(1, dp(height)));
    }

    void space(LinearLayout row, int width) {
        row.addView(new View(context), new LinearLayout.LayoutParams(dp(width), 1));
    }

    void weight(LinearLayout row, View view) {
        row.addView(view, new LinearLayout.LayoutParams(0, -2, 1));
    }

    void line(LinearLayout parent) {
        View line = new View(context);
        line.setBackgroundColor(LINE);
        parent.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
    }

    LinearLayout card(int color, int padding) {
        LinearLayout card = column();
        card.setBackground(shape(color, 21, color == WHITE ? LINE : 0));
        allPadding(card, padding);
        return card;
    }

    TextView button(String label, boolean primary, View.OnClickListener click) {
        TextView button = text(label, 14, primary ? Color.WHITE : GREEN, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(46));
        button.setPadding(dp(10), dp(8), dp(10), dp(8));
        button.setBackground(ripple(primary ? GREEN : PALE, 14, 0));
        button.setOnClickListener(click);
        button.setFocusable(true);
        return button;
    }

    EditText input(String label, String hint, String initial, int inputType, int maxLength) {
        EditText edit = new EditText(context);
        edit.setTextColor(INK);
        edit.setHintTextColor(MUTED);
        edit.setTextSize(16);
        edit.setInputType(inputType);
        edit.setSingleLine(true);
        edit.setHint(hint);
        edit.setContentDescription(label);
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
        edit.setText(initial);
        edit.setBackground(shape(WHITE, 13, LINE));
        edit.setOnFocusChangeListener((view, focused) -> edit.setBackground(shape(WHITE, 13, focused ? GREEN : LINE)));
        edit.setPadding(dp(11), dp(10), dp(11), dp(10));
        edit.setMinHeight(dp(48));
        return edit;
    }

    View ring(double progress) {
        return new View(context) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF oval = new RectF();

            @Override protected void onDraw(Canvas canvas) {
                float inset = dp(5);
                oval.set(inset, inset, getWidth() - inset, getHeight() - inset);
                paint.setStrokeWidth(dp(6));
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(0xff55715a);
                canvas.drawArc(oval, 0, 360, false, paint);
                if (progress > 0) {
                    paint.setColor(LIME);
                    canvas.drawArc(oval, -90, (float) (360 * Math.min(1, progress)), false, paint);
                }
            }
        };
    }

    View icon(String name, int color) {
        return new View(context) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path path = new Path();

            @Override protected void onDraw(Canvas canvas) {
                canvas.save();
                canvas.scale(getWidth() / 24f, getHeight() / 24f);
                paint.setColor(color);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.65f);
                paint.setStrokeJoin(Paint.Join.ROUND);
                paint.setStrokeCap(Paint.Cap.ROUND);
                path.reset();
                switch (name) {
                    case "journal":
                        canvas.drawRoundRect(5, 3, 19, 21, 3, 3, paint);
                        canvas.drawLine(9, 8, 15, 8, paint);
                        canvas.drawLine(9, 12, 15, 12, paint);
                        canvas.drawLine(9, 16, 13, 16, paint);
                        break;
                    case "add":
                        canvas.drawCircle(12, 12, 8.5f, paint);
                        canvas.drawLine(8, 12, 16, 12, paint);
                        canvas.drawLine(12, 8, 12, 16, paint);
                        break;
                    case "goal":
                        canvas.drawCircle(12, 12, 8.5f, paint);
                        canvas.drawCircle(12, 12, 4.5f, paint);
                        canvas.drawCircle(12, 12, .8f, paint);
                        break;
                    default:
                        path.moveTo(4, 17);
                        path.quadTo(13, 25, 21, 17);
                        path.moveTo(10, 16);
                        path.quadTo(10, 7, 17, 6);
                        path.moveTo(11, 12);
                        path.cubicTo(11, 5, 16, 3, 21, 4);
                        path.cubicTo(20, 11, 16, 14, 11, 12);
                        path.moveTo(10, 14);
                        path.cubicTo(5, 14, 4, 11, 4, 8);
                        path.cubicTo(8, 8, 10, 10, 10, 14);
                        canvas.drawPath(path, paint);
                }
                canvas.restore();
            }
        };
    }
}