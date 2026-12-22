package com.keshav.offlineassistant;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Panther design system.
 *
 * Everything here is built in code: colours, shapes, type and the few components the
 * redesigned screens need. No drawables, no styles.xml, nothing to add to res/.
 *
 * Palette values are the ones already in MainActivity.applyPalette(), plus one extra
 * surface (card2) and a warning colour for "not granted" states.
 */
final class PantherUi {

    private PantherUi() {
    }

    // ------------------------------------------------------------------ palette

    static boolean dark = true;

    /** Screen density, set in init(). Shapes take dp and convert here. */
    static float d = 1f;

    static int bg, card, card2, text, sub, line, accent, accent2, good, warn, faint;

    static void init(Context c, boolean darkTheme) {
        dark = darkTheme;
        d = c.getResources().getDisplayMetrics().density;
        if (dark) {
            bg = Color.parseColor("#0E1014");
            card = Color.parseColor("#171A21");
            card2 = Color.parseColor("#1C2029");
            text = Color.parseColor("#F2F2F7");
            sub = Color.parseColor("#8E8E93");
            line = Color.parseColor("#242833");
            accent = Color.parseColor("#4F8DFF");
            accent2 = Color.parseColor("#1B4CE0");
            good = Color.parseColor("#3DDC84");
            warn = Color.parseColor("#F0B429");
            faint = Color.parseColor("#5B6270");
        } else {
            bg = Color.parseColor("#F4F5F7");
            card = Color.parseColor("#FFFFFF");
            card2 = Color.parseColor("#FAFAFB");
            text = Color.parseColor("#111827");
            sub = Color.parseColor("#6B7280");
            line = Color.parseColor("#E5E7EB");
            accent = Color.parseColor("#2563EB");
            accent2 = Color.parseColor("#1D4ED8");
            good = Color.parseColor("#047857");
            warn = Color.parseColor("#B45309");
            faint = Color.parseColor("#9AA1AC");
        }
    }

    static int alpha(int color, int a) {
        return Color.argb(a, Color.red(color), Color.green(color), Color.blue(color));
    }

    static int blend(int from, int to, float t) {
        if (t < 0) t = 0;
        if (t > 1) t = 1;
        int r = (int) (Color.red(from) + (Color.red(to) - Color.red(from)) * t);
        int g = (int) (Color.green(from) + (Color.green(to) - Color.green(from)) * t);
        int b = (int) (Color.blue(from) + (Color.blue(to) - Color.blue(from)) * t);
        return Color.argb(255, r, g, b);
    }

    static int dp(Context c, float v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    // ------------------------------------------------------------------- shapes

    static GradientDrawable round(int color, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(color);
        g.setCornerRadius(radiusDp * d);
        if (strokeDp > 0) g.setStroke((int) (strokeDp * d), strokeColor);
        return g;
    }

    /** The blue pill: used for primary buttons, the active tab and the mic mark. */
    static GradientDrawable grad(float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{accent, accent2});
        g.setCornerRadius(radiusDp * d);
        return g;
    }

    static GradientDrawable tintedCard() {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{blend(card, accent, dark ? 0.16f : 0.09f), card});
        g.setCornerRadius(20 * d);
        g.setStroke((int) (1 * d), blend(line, accent, 0.35f));
        return g;
    }


    /** Sheet background: rounded on top only, for the Ask window. */
    static GradientDrawable sheet(float topDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(card);
        float r = topDp * d;
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        g.setStroke((int) (1 * d), line);
        return g;
    }

    /** Translucent surface for the floating overlay, which is always dark. */
    static GradientDrawable overlay() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xF2151720);
        g.setCornerRadius(26 * d);
        g.setStroke((int) (1 * d), 0x22FFFFFF);
        return g;
    }

    static GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    // --------------------------------------------------------------------- text

    static TextView t(Context c, String s, float sp, int color, boolean bold) {
        TextView v = new TextView(c);
        v.setText(s);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(null, Typeface.BOLD);
        return v;
    }

    /** Small uppercase heading, the "PERMISSIONS" / "AI ANSWERS" label. */
    static TextView sectionLabel(Context c, String s) {
        TextView v = t(c, s, 11f, sub, true);
        v.setLetterSpacing(0.09f);
        v.setAllCaps(true);
        return v;
    }

    static TextView body(Context c, String s, float sp) {
        TextView v = t(c, s, sp, sub, false);
        v.setLineSpacing(dp(c, 3), 1f);
        return v;
    }

    // --------------------------------------------------------------- containers

    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(round(card, 20, line, 1));
        l.setPadding(dp(c, 16), dp(c, 16), dp(c, 16), dp(c, 16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(c, 16), dp(c, 6), dp(c, 16), dp(c, 6));
        l.setLayoutParams(lp);
        return l;
    }

    /** Same card, but with the blue tint the hero and AI blocks use. */
    static LinearLayout heroCard(Context c) {
        LinearLayout l = card(c);
        l.setBackground(tintedCard());
        return l;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    static LinearLayout.LayoutParams size(Context c, float wDp, float hDp) {
        return new LinearLayout.LayoutParams(dp(c, wDp), dp(c, hDp));
    }

    // ------------------------------------------------------------- components

    /** Rounded state chip: "Running", "Allowed", "Grant", "Off". */
    static TextView chip(Context c, String label, int color, int fill, int stroke) {
        TextView v = t(c, label, 10.5f, color, true);
        v.setAllCaps(true);
        v.setLetterSpacing(0.06f);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(c, 9), dp(c, 5), dp(c, 9), dp(c, 5));
        GradientDrawable g = round(fill, 8, stroke, 0);
        v.setBackground(g);
        return v;
    }

    static TextView liveChip(Context c, String label, boolean on) {
        LinearLayout holder;
        int col = on ? good : sub;
        TextView v = chip(c, label, col, alpha(col, 26), alpha(col, 60));
        return v;
    }

    static Button primaryButton(Context c, String label) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14f);
        b.setTextColor(Color.WHITE);
        b.setTypeface(null, Typeface.BOLD);
        b.setBackground(grad(14));
        b.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        b.setStateListAnimator(null);
        return b;
    }

    static Button ghostButton(Context c, String label) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(14f);
        b.setTextColor(text);
        b.setBackground(round(Color.TRANSPARENT, 14, line, 1));
        b.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        b.setStateListAnimator(null);
        return b;
    }

    /** Small pill used inside settings rows, e.g. "Change service". */
    static TextView smallButton(Context c, String label) {
        TextView v = t(c, label, 11.5f, accent, true);
        v.setPadding(dp(c, 10), dp(c, 6), dp(c, 10), dp(c, 6));
        v.setBackground(round(alpha(accent, 26), 9, alpha(accent, 80), 1));
        return v;
    }

    /** 34dp rounded icon tile with the glyph inside. */
    static LinearLayout iconTile(Context c, int kind, boolean on) {
        LinearLayout tile = new LinearLayout(c);
        tile.setGravity(Gravity.CENTER);
        int col = on ? accent : sub;
        tile.setBackground(round(on ? alpha(accent, 30) : alpha(line, dark ? 40 : 20), 11, 0, 0));
        Glyph g = new Glyph(c, kind, col);
        tile.addView(g, new LinearLayout.LayoutParams(dp(c, 17), dp(c, 17)));
        tile.setLayoutParams(size(c, 34, 34));
        return tile;
    }

    static EditText field(Context c, String hint) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(faint);
        e.setTextSize(13f);
        e.setTextColor(text);
        e.setSingleLine(true);
        e.setBackground(round(card2, 12, line, 1));
        e.setPadding(dp(c, 13), dp(c, 12), dp(c, 13), dp(c, 12));
        LinearLayout.LayoutParams lp = matchWrap();
        lp.topMargin = dp(c, 10);
        e.setLayoutParams(lp);
        return e;
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(line);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.topMargin = dp(c, 12);
        lp.bottomMargin = dp(c, 12);
        v.setLayoutParams(lp);
        return v;
    }


    /** Wraps children onto new lines. Used for the example chips on Help. */
    static class Flow extends ViewGroup {
        private final int gapX;
        private final int gapY;

        Flow(Context c) {
            super(c);
            gapX = dp(c, 6);
            gapY = dp(c, 6);
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int width = MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
            int x = 0;
            int y = 0;
            int rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                ch.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int cw = ch.getMeasuredWidth();
                int chh = ch.getMeasuredHeight();
                if (x > 0 && x + cw > width) {
                    x = 0;
                    y += rowH + gapY;
                    rowH = 0;
                }
                x += cw + gapX;
                if (chh > rowH) rowH = chh;
            }
            setMeasuredDimension(MeasureSpec.getSize(wSpec),
                    y + rowH + getPaddingTop() + getPaddingBottom());
        }

        @Override
        protected LayoutParams generateDefaultLayoutParams() {
            return new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        }

        @Override
        public LayoutParams generateLayoutParams(LayoutParams p) {
            return new LayoutParams(p.width, p.height);
        }

        @Override
        protected boolean checkLayoutParams(LayoutParams p) {
            return p != null;
        }

        @Override
        protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int width = r - l - getPaddingLeft() - getPaddingRight();
            int x = getPaddingLeft();
            int y = getPaddingTop();
            int rowH = 0;
            for (int i = 0; i < getChildCount(); i++) {
                View ch = getChildAt(i);
                int cw = ch.getMeasuredWidth();
                int chh = ch.getMeasuredHeight();
                if (x > getPaddingLeft() && x - getPaddingLeft() + cw > width) {
                    x = getPaddingLeft();
                    y += rowH + gapY;
                    rowH = 0;
                }
                ch.layout(x, y, x + cw, y + chh);
                x += cw + gapX;
                if (chh > rowH) rowH = chh;
            }
        }
    }

    // ------------------------------------------------------------------- toggle

    /** 44x26 switch, drawn rather than styled, so it looks the same on every OEM. */
    static class Toggle extends View {
        private boolean on;
        private float t;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator anim;

        Toggle(Context c, boolean isOn) {
            super(c);
            on = isOn;
            t = isOn ? 1f : 0f;
            setClickable(true);
        }

        boolean isOn() {
            return on;
        }

        void setOn(boolean v) {
            if (on == v) return;
            on = v;
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(t, v ? 1f : 0f);
            anim.setDuration(160);
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    t = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            anim.start();
        }

        @Override
        protected void onMeasure(int w, int h) {
            setMeasuredDimension(dp(getContext(), 44), dp(getContext(), 26));
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth();
            float h = getHeight();
            float r = h / 2f;
            p.setColor(blend(line, accent, t));
            cv.drawRoundRect(new RectF(0, 0, w, h), r, r, p);
            float knob = h - dp(getContext(), 6);
            float x = dp(getContext(), 3) + t * (w - knob - dp(getContext(), 6));
            p.setColor(Color.WHITE);
            cv.drawOval(x, dp(getContext(), 3), x + knob, dp(getContext(), 3) + knob, p);
        }
    }

    // -------------------------------------------------------------------- icons

    /**
     * A 24-unit vector glyph drawn with a Path. Path data is the Material icon shape,
     * parsed once at construction. Fill only, so it stays crisp at 17dp.
     */
    static class Glyph extends View {
        static final int MIC = 0, DISPLAY = 1, BELL = 2, USER = 3, PHONE = 4, AUDIO = 5,
                BT = 6, MSG = 7, GRID = 8, ALARM = 9, MENU = 10, BUBBLE = 11, CLOUD = 12,
                CHECK = 13, BOLT = 14;

        private static final String[] DATA = {
                // mic
                "M12,14c1.66,0 3,-1.34 3,-3V5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3z"
                        + "M17,11c0,2.76 -2.24,5 -5,5s-5,-2.24 -5,-5H5c0,3.53 2.61,6.43 6,6.92V21h2v-3.08"
                        + "c3.39,-0.49 6,-3.39 6,-6.92h-2z",
                // display
                "M21,3H3c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h18c1.1,0 2,-0.9 2,-2V5"
                        + "c0,-1.1 -0.9,-2 -2,-2zM21,17H3V5h18v12zM8,21h8v-2H8v2z",
                // bell
                "M12,22c1.1,0 2,-0.9 2,-2h-4c0,1.1 0.89,2 2,2zM18,16v-5c0,-3.07 -1.64,-5.64 "
                        + "-4.5,-6.32V4c0,-0.83 -0.67,-1.5 -1.5,-1.5s-1.5,0.67 -1.5,1.5v0.68"
                        + "C7.63,5.36 6,7.92 6,11v5l-2,2v1h16v-1l-2,-2z",
                // user
                "M12,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4z"
                        + "M12,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z",
                // phone
                "M6.6,10.8c1.4,2.8 3.8,5.1 6.6,6.6l2.2,-2.2c0.3,-0.3 0.7,-0.4 1,-0.2 "
                        + "1.1,0.4 2.3,0.6 3.6,0.6 0.6,0 1,0.4 1,1V20c0,0.6 -0.4,1 -1,1"
                        + "C10.6,21 3,13.4 3,4c0,-0.6 0.4,-1 1,-1h3.5c0.6,0 1,0.4 1,1 0,1.2 0.2,2.4 "
                        + "0.6,3.6 0.1,0.3 0,0.7 -0.2,1l-2.3,2.2z",
                // audio
                "M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4s1.79,4 4,4 "
                        + "4,-1.79 4,-4V7h4V3h-6z",
                // bluetooth
                "M17.71,7.71L12,2h-1v7.59L6.41,5 5,6.41 10.59,12 5,17.59 6.41,19 11,14.41V22h1"
                        + "l5.71,-5.71 -4.3,-4.29 4.3,-4.29zM13,5.83l1.88,1.88L13,9.59V5.83z"
                        + "M14.88,16.29L13,18.17v-3.76l1.88,1.88z",
                // message
                "M20,2H4c-1.1,0 -1.99,0.9 -1.99,2L2,22l4,-4h14c1.1,0 2,-0.9 2,-2V4"
                        + "c0,-1.1 -0.9,-2 -2,-2z",
                // grid
                "M4,8h4V4H4v4zM10,20h4v-4h-4v4zM4,20h4v-4H4v4zM4,14h4v-4H4v4zM10,14h4v-4h-4v4z"
                        + "M16,4v4h4V4h-4zM10,8h4V4h-4v4zM16,14h4v-4h-4v4zM16,20h4v-4h-4v4z",
                // alarm
                "M22,5.72l-4.6,-3.86 -0.65,0.76 4.6,3.86L22,5.72zM7.24,2.62L6.6,1.86 2,5.71l0.65,0.77 "
                        + "4.59,-3.86zM12.5,8H11v6l4.75,2.85 0.75,-1.23 -4,-2.37V8zM12,4"
                        + "c-4.97,0 -9,4.03 -9,9s4.02,9 9,9 9,-4.03 9,-9 -4.03,-9 -9,-9zM12,20"
                        + "c-3.87,0 -7,-3.13 -7,-7s3.13,-7 7,-7 7,3.13 7,7 -3.13,7 -7,7z",
                // menu
                "M3,18h18v-2H3v2zM3,13h18v-2H3v2zM3,6v2h18V6H3z",
                // bubble
                "M20,2H4c-1.1,0 -2,0.9 -2,2v18l4,-4h14c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2z",
                // cloud
                "M19.35,10.04C18.67,6.59 15.64,4 12,4 9.11,4 6.6,5.64 5.35,8.04 2.34,8.36 0,10.91 "
                        + "0,14c0,3.31 2.69,6 6,6h13c2.76,0 5,-2.24 5,-5 0,-2.64 -2.05,-4.78 "
                        + "-4.65,-4.96z",
                // check
                "M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z",
                // bolt
                "M7,2v11h3v9l7,-12h-4l4,-8z"
        };

        private final Path path;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Glyph(Context c, int kind, int color) {
            super(c);
            Path parsed;
            try {
                parsed = parse(DATA[kind]);
            } catch (Throwable t) {
                parsed = new Path();
            }
            path = parsed;
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override
        protected void onDraw(Canvas cv) {
            float s = Math.min(getWidth(), getHeight()) / 24f;
            float dx = (getWidth() - 24 * s) / 2f;
            float dy = (getHeight() - 24 * s) / 2f;
            cv.save();
            cv.translate(dx, dy);
            cv.scale(s, s);
            cv.drawPath(path, paint);
            cv.restore();
        }

        /** Minimal SVG path parser: M L H V C S Q T Z, absolute and relative. */
        private static Path parse(String d) {
            Path p = new Path();
            int i = 0;
            char cmd = 0;
            float x = 0, y = 0, sx = 0, sy = 0, px = 0, py = 0;
            while (i < d.length()) {
                char ch = d.charAt(i);
                if (ch == ' ' || ch == ',') {
                    i++;
                    continue;
                }
                if (Character.isLetter(ch)) {
                    cmd = ch;
                    i++;
                    if (cmd == 'z' || cmd == 'Z') {
                        p.close();
                        x = sx;
                        y = sy;
                        continue;
                    }
                    continue;
                }
                int need = need(cmd);
                if (need == 0) {
                    i++;
                    continue;
                }
                float[] v = new float[need];
                for (int k = 0; k < need; k++) {
                    while (i < d.length() && (d.charAt(i) == ' ' || d.charAt(i) == ',')) i++;
                    int st = i;
                    if (i < d.length() && (d.charAt(i) == '-' || d.charAt(i) == '+')) i++;
                    while (i < d.length() && (Character.isDigit(d.charAt(i)) || d.charAt(i) == '.')) i++;
                    if (st == i) {
                        i++;
                        k--;
                        continue;
                    }
                    v[k] = Float.parseFloat(d.substring(st, i));
                }
                float ox = x, oy = y;
                switch (cmd) {
                    case 'M': x = v[0]; y = v[1]; p.moveTo(x, y); sx = x; sy = y; cmd = 'L'; break;
                    case 'm': x = ox + v[0]; y = oy + v[1]; p.moveTo(x, y); sx = x; sy = y; cmd = 'l'; break;
                    case 'L': x = v[0]; y = v[1]; p.lineTo(x, y); break;
                    case 'l': x = ox + v[0]; y = oy + v[1]; p.lineTo(x, y); break;
                    case 'H': x = v[0]; p.lineTo(x, y); break;
                    case 'h': x = ox + v[0]; p.lineTo(x, y); break;
                    case 'V': y = v[0]; p.lineTo(x, y); break;
                    case 'v': y = oy + v[0]; p.lineTo(x, y); break;
                    case 'C':
                        p.cubicTo(v[0], v[1], v[2], v[3], v[4], v[5]);
                        px = v[2]; py = v[3]; x = v[4]; y = v[5]; break;
                    case 'c':
                        p.cubicTo(ox + v[0], oy + v[1], ox + v[2], oy + v[3], ox + v[4], oy + v[5]);
                        px = ox + v[2]; py = oy + v[3]; x = ox + v[4]; y = oy + v[5]; break;
                    case 'S':
                        p.cubicTo(2 * x - px, 2 * y - py, v[0], v[1], v[2], v[3]);
                        px = v[0]; py = v[1]; x = v[2]; y = v[3]; break;
                    case 's':
                        p.cubicTo(2 * x - px, 2 * y - py, ox + v[0], oy + v[1], ox + v[2], oy + v[3]);
                        px = ox + v[0]; py = oy + v[1]; x = ox + v[2]; y = oy + v[3]; break;
                    case 'Q':
                        p.quadTo(v[0], v[1], v[2], v[3]);
                        px = v[0]; py = v[1]; x = v[2]; y = v[3]; break;
                    case 'q':
                        p.quadTo(ox + v[0], oy + v[1], ox + v[2], oy + v[3]);
                        px = ox + v[0]; py = oy + v[1]; x = ox + v[2]; y = oy + v[3]; break;
                    case 'T':
                        p.quadTo(2 * x - px, 2 * y - py, v[0], v[1]);
                        x = v[0]; y = v[1]; break;
                    case 't':
                        p.quadTo(2 * x - px, 2 * y - py, ox + v[0], oy + v[1]);
                        x = ox + v[0]; y = oy + v[1]; break;
                    default:
                        break;
                }
            }
            return p;
        }

        private static int need(char cmd) {
            switch (cmd) {
                case 'M': case 'm': case 'L': case 'l': case 'T': case 't': return 2;
                case 'H': case 'h': case 'V': case 'v': return 1;
                case 'C': case 'c': return 6;
                case 'S': case 's': case 'Q': case 'q': return 4;
                default: return 0;
            }
        }
    }
}
