// SPDX-License-Identifier: GPL-2.0-or-later
// Copyright (C) 2026 oddbyte
package dev.oddbyte.jivingjibe;

import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.PathInterpolator;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;

/**
 * Pixel art view kit: the palette, the faces, boxes with depth edges, the glyph store,
 * controls and motion. One style pixel is {@link #unit} device pixels, so every edge sits
 * on the device grid. Callers supply every label, fill choice and action.
 */
final class UiHelper {

    /**
     * Blocks construction.
     */
    private UiHelper() {
    }

    static int DEEP = 0xff121212;
    static int GROUND = 0xff1e1e1e;
    static int RAISED = 0xff2a2a2a;
    static int TEXT = 0xffffffff;
    static int DIM = 0xffa9a9a9;
    static int DIVIDER = 0xff5a5a5a;
    static int BORDER = 0xff747474;
    static int LINK = 0xffb18ad9;
    static int PRIMARY = 0xff9141ac;
    static int WARNING = 0xfffff394;
    static int ERROR = 0xffea6d54;
    static int SUCCESS = 0xff19b106;
    static int INFO = 0xff46a3d1;
    static int MINE = 0xff6c3295;
    static int MINL = 0xff8a48b6;
    static int MSMS = 0xffa052bb;
    static int MSML = 0xffb18ad9;
    static int THEM = 0xff2a2a2a;
    static int THML = 0xff5a5a5a;
    static int THMT = 0xffffffff;
    static int RAD;
    static boolean EDG = true;
    static boolean VEC;
    static int PADB = 8;
    static int ROWH = 62;
    static int ROWP = 8;
    static float MSGS = 1f;

    /**
     * Copies the palette in use, so a caller can draw w/ another theme and put this one back.
     * @return the saved values, for {@link #rest(int[])}
     */
    static int[] snap() {
        return new int[]{DEEP, GROUND, RAISED, TEXT, DIM, DIVIDER, BORDER, LINK, PRIMARY, WARNING, ERROR,
                SUCCESS, INFO, MINE, MINL, MSMS, MSML, THEM, THML, THMT, RAD, EDG ? 1 : 0, PADB, ROWH, ROWP,
                VEC ? 1 : 0};
    }

    /**
     * Puts a saved palette back.
     * @param s4 the values {@link #snap()} gave
     */
    static void rest(int[] s4) {
        DEEP = s4[0];
        GROUND = s4[1];
        RAISED = s4[2];
        TEXT = s4[3];
        DIM = s4[4];
        DIVIDER = s4[5];
        BORDER = s4[6];
        LINK = s4[7];
        PRIMARY = s4[8];
        WARNING = s4[9];
        ERROR = s4[10];
        SUCCESS = s4[11];
        INFO = s4[12];
        MINE = s4[13];
        MINL = s4[14];
        MSMS = s4[15];
        MSML = s4[16];
        THEM = s4[17];
        THML = s4[18];
        THMT = s4[19];
        RAD = s4[20];
        EDG = s4[21] == 1;
        PADB = s4[22];
        ROWH = s4[23];
        ROWP = s4[24];
        VEC = s4[25] == 1;
    }

    static final TimeInterpolator EASE = new PathInterpolator(.22f, 1f, .36f, 1f);
    static final long FAST = 200;
    static final long FRAME = 83;

    private static Typeface regular, bold, mono;
    private static boolean pix = true;
    private static float scl = 1f;

    /**
     * Sets the three faces for all new views.
     * @param r  the regular face
     * @param b  the bold face
     * @param m  the mono face, for code
     * @param px true for the pixel font (no anti-alias), false for a normal font
     * @param sc the text size factor for {@code r} and {@code b}
     * @throws NullPointerException if a face is missing
     */
    static void init(Typeface r, Typeface b, Typeface m, boolean px, float sc) {
        regular = Objects.requireNonNull(r);
        bold = Objects.requireNonNull(b);
        mono = Objects.requireNonNull(m);
        pix = px;
        scl = sc;
    }

    /**
     * Measures the cap height of a face.
     * @param t the face
     * @return the ink height of "H" at 1000 px
     */
    static float cap(Typeface t) {
        Paint p4 = new Paint();
        p4.setTypeface(t);
        p4.setTextSize(1000f);
        Rect r4 = new Rect();
        p4.getTextBounds("H", 0, 1, r4);
        return r4.height();
    }

    /**
     * Returns the regular or bold face.
     * @param b true for bold
     * @return the face that init set
     */
    static Typeface font(boolean b) {
        return b ? bold : regular;
    }

    /**
     * Returns the mono face for code and command text.
     * @return the face that init set
     */
    static Typeface mono() {
        return mono;
    }

    /**
     * Returns the size of one style pixel.
     * @param cx any context, read for its display density
     * @return the whole number of device pixels per style pixel, at least 1
     */
    static int unit(Context cx) {
        return Math.max(1, Math.round(cx.getResources().getDisplayMetrics().density));
    }

    /**
     * Converts style pixels to device pixels.
     * @param cx any context
     * @param n  the size in style pixels
     * @return the size in device pixels
     */
    static int px(Context cx, int n) {
        return n * unit(cx);
    }

    /**
     * Sets the window ground and the system bar look before the activity shows content.
     * @param ac the activity, before setContentView
     */
    static void window(Activity ac) {
        Window w = ac.getWindow();
        w.requestFeature(Window.FEATURE_NO_TITLE);
        w.setBackgroundDrawable(new ColorDrawable(DEEP));
        w.setNavigationBarContrastEnforced(false);
        w.setStatusBarContrastEnforced(false);
        w.getDecorView();
        WindowInsetsController wc = w.getInsetsController();
        if (wc != null) {
            wc.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
        }
    }

    /**
     * Sets a text size in style pixels, scaled by the phone's text size setting.
     * The line height follows at size plus 2.
     * @param tv    the text view
     * @param units the size in style pixels, 16 for body text
     */
    static void size(TextView tv, float units) {
        if (You.on) {
            You.size(tv, units);
            return;
        }
        int u = unit(tv.getContext());
        float fs = tv.getResources().getConfiguration().fontScale;
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.round(units * u * fs * scl));
        tv.setLineHeight(Math.round((units + 2) * u * fs));
        int fl = tv.getPaintFlags();
        tv.setPaintFlags(pix ? fl & ~Paint.ANTI_ALIAS_FLAG : fl | Paint.ANTI_ALIAS_FLAG);
    }

    /**
     * Builds one text view in Pixel Operator at 16 style pixels.
     * @param cx    any context
     * @param s     the text
     * @param color the text color
     * @param b     true for bold
     * @return the view, not yet attached
     */
    static TextView text(Context cx, CharSequence s, int color, boolean b) {
        TextView tv = new TextView(cx);
        tv.setText(s);
        tv.setTextColor(color);
        tv.setTypeface(font(b));
        tv.setIncludeFontPadding(false);
        size(tv, 16);
        return tv;
    }

    /**
     * Builds one line of text that cuts with an ellipsis.
     * @param cx    any context
     * @param s     the text
     * @param color the text color
     * @param b     true for bold
     * @return the view, not yet attached
     */
    static TextView line(Context cx, CharSequence s, int color, boolean b) {
        TextView tv = text(cx, s, color, b);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        return tv;
    }

    /**
     * Builds a screen title in bold at 32 style pixels.
     * @param cx any context
     * @param s  the title
     * @return the view, centered, marked as a heading
     */
    static TextView title(Context cx, String s) {
        TextView tv = text(cx, s, TEXT, true);
        size(tv, 32);
        tv.setGravity(Gravity.CENTER);
        tv.setAccessibilityHeading(true);
        return tv;
    }

    /**
     * Builds a section header in bold dim text.
     * @param cx any context
     * @param s  the header
     * @return the view, with its padding set
     */
    static TextView header(Context cx, String s) {
        TextView tv = text(cx, s, DIM, true);
        tv.setAccessibilityHeading(true);
        tv.setPadding(px(cx, 16), px(cx, 16), px(cx, 16), px(cx, 4));
        if (You.on) {
            tv.setTextColor(PRIMARY);
            tv.setTypeface(You.medium());
            size(tv, 14);
            tv.setPadding(px(cx, 20), px(cx, 20), px(cx, 20), px(cx, 8));
        }
        return tv;
    }

    /**
     * Builds a label for an input and links it for accessibility services.
     * @param cx    any context
     * @param s     the label
     * @param field the input it names
     * @return the label view
     */
    static TextView label(Context cx, String s, View field) {
        if (field.getId() == View.NO_ID) field.setId(View.generateViewId());
        TextView tv = text(cx, s, DIM, false);
        tv.setLabelFor(field.getId());
        return tv;
    }

    /**
     * Builds a vertical container.
     * @param cx any context
     * @param vs the children, in order
     * @return the container
     */
    static LinearLayout column(Context cx, View... vs) {
        LinearLayout cl = new LinearLayout(cx);
        cl.setOrientation(LinearLayout.VERTICAL);
        for (View v : vs) cl.addView(v);
        return cl;
    }

    /**
     * Builds a horizontal container with its children centered on the cross axis.
     * @param cx any context
     * @param vs the children, in order
     * @return the container
     */
    static LinearLayout across(Context cx, View... vs) {
        LinearLayout rw = new LinearLayout(cx);
        rw.setGravity(Gravity.CENTER_VERTICAL);
        for (View v : vs) rw.addView(v);
        return rw;
    }

    /**
     * Lays out its children in reading order and starts a new line when the next child does not fit.
     */
    static final class Flow extends ViewGroup {
        private final int gap;

        /**
         * Builds an empty flow.
         * @param cx    any context
         * @param units the gap between children on both axes, in style pixels
         */
        Flow(Context cx, int units) {
            super(cx);
            gap = units * unit(cx);
        }

        /**
         * Measures each child at its measured size, capped at the line width, and sums the lines.
         * @param ws the width spec
         * @param hs the height spec
         */
        @Override
        protected void onMeasure(int ws, int hs) {
            int mw = MeasureSpec.getSize(ws) - getPaddingLeft() - getPaddingRight();
            boolean cap = MeasureSpec.getMode(ws) != MeasureSpec.UNSPECIFIED;
            int cs = MeasureSpec.makeMeasureSpec(Math.max(mw, 0), cap ? MeasureSpec.AT_MOST : MeasureSpec.UNSPECIFIED);
            int x = 0, y = 0, lh = 0, w = 0;
            for (int k = 0; k < getChildCount(); k++) {
                View c = getChildAt(k);
                if (c.getVisibility() == GONE) continue;
                c.measure(cs, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                int cw = c.getMeasuredWidth();
                if (x > 0 && cap && x + cw > mw) {
                    x = 0;
                    y += lh + gap;
                    lh = 0;
                }
                w = Math.max(w, x + cw);
                x += cw + gap;
                lh = Math.max(lh, c.getMeasuredHeight());
            }
            setMeasuredDimension(resolveSize(w + getPaddingLeft() + getPaddingRight(), ws),
                    resolveSize(y + lh + getPaddingTop() + getPaddingBottom(), hs));
        }

        /**
         * Places the children line by line, mirrored for a right to left layout.
         * @param ch true when the size or place changed
         * @param l  the left edge
         * @param t  the top edge
         * @param r  the right edge
         * @param b  the bottom edge
         */
        @Override
        protected void onLayout(boolean ch, int l, int t, int r, int b) {
            int mw = r - l - getPaddingLeft() - getPaddingRight();
            boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
            int x = 0, y = getPaddingTop(), lh = 0;
            for (int k = 0; k < getChildCount(); k++) {
                View c = getChildAt(k);
                if (c.getVisibility() == GONE) continue;
                int cw = c.getMeasuredWidth(), cht = c.getMeasuredHeight();
                if (x > 0 && x + cw > mw) {
                    x = 0;
                    y += lh + gap;
                    lh = 0;
                }
                int cl = rtl ? r - l - getPaddingRight() - x - cw : getPaddingLeft() + x;
                c.layout(cl, y, cl + cw, y + cht);
                x += cw + gap;
                lh = Math.max(lh, cht);
            }
        }
    }

    /**
     * Builds a fixed gap.
     * @param cx    any context
     * @param units the gap in style pixels, on both axes
     * @return the gap view, with its layout params set
     */
    static View space(Context cx, int units) {
        View v = new View(cx);
        v.setLayoutParams(new LinearLayout.LayoutParams(px(cx, units), px(cx, units)));
        return v;
    }

    /**
     * Builds a flexible gap that takes the rest of a row or a column.
     * @param cx any context
     * @return the gap view, with a weight of 1
     */
    static View stretch(Context cx) {
        View v = new View(cx);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 0, 1f));
        return v;
    }

    /**
     * Builds a one style pixel divider across its parent.
     * @param cx any context
     * @return the divider, with its layout params set
     */
    static View divider(Context cx) {
        View v = new View(cx);
        v.setBackgroundColor(DIVIDER);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, unit(cx)));
        return v;
    }

    /**
     * Builds a vertical scroll view with no overscroll effect.
     * @param cx    any context
     * @param child the content
     * @return the scroll view
     */
    static ScrollView scroll(Context cx, View child) {
        ScrollView sv = new ScrollView(cx);
        sv.setOverScrollMode(You.on ? View.OVER_SCROLL_IF_CONTENT_SCROLLS : View.OVER_SCROLL_NEVER);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(child);
        return sv;
    }

    /**
     * Builds a box face with depth edges.
     * @param cx     any context
     * @param fill   the face fill
     * @param light  the top and left edge, or 0 for none
     * @param shadow true for the 2 style pixel hard shadow
     * @return the drawable
     */
    static Box box(Context cx, int fill, int light, boolean shadow) {
        return new Box(cx, fill, light, GROUND, shadow);
    }

    /**
     * Draws a square face with a light top and left edge, a dark bottom and right edge, and
     * an optional hard shadow 2 style pixels down and right. When pressed, the face moves 1
     * style pixel down and right, the shadow shrinks by 1 and the edges swap.
     */
    static final class Box extends Drawable {
        private final Paint pt = new Paint();
        private final int u;
        private final int fill;
        private final int light;
        private final int dark;
        private final boolean shadow;
        private boolean down;
        private boolean on = true;
        private int[] rc;

        /**
         * Creates a box face.
         * @param cx     any context, read for the unit
         * @param fill   the face fill
         * @param light  the top and left edge, or 0 for none
         * @param dark   the bottom and right edge, or 0 for none
         * @param shadow true for the hard shadow
         */
        Box(Context cx, int fill, int light, int dark, boolean shadow) {
            this.u = unit(cx);
            this.fill = fill;
            this.light = light;
            this.dark = dark;
            this.shadow = shadow;
            pt.setAntiAlias(false);
        }

        /**
         * Returns the space the shadow takes on the right and bottom.
         * @return the shadow size in device pixels, or 0 without a shadow
         */
        int depth() {
            return !EDG || !shadow ? 0 : 2 * u;
        }

        /**
         * Sets the corner radii of a round theme, clockwise from the top left.
         * @param r four radii in style pixels, or null for the theme radius
         * @return this box
         */
        Box corner(int[] r) {
            rc = r;
            return this;
        }

        /** Messages (fork): the face fill, e.g. for a bubble tail drawn in the same color. */
        int fill() {
            return fill;
        }

        /**
         * Builds the eight radius values a round rect path takes.
         * @return the radii in device pixels
         */
        private float[] arc() {
            float[] f4 = new float[8];
            for (int k = 0; k < 4; k++) {
                float v = (rc == null ? RAD : rc[k]) * u;
                f4[2 * k] = v;
                f4[2 * k + 1] = v;
            }
            return f4;
        }

        /**
         * Mixes a color toward black, so a pressed face reads as held down.
         * @param c4 the color
         * @return the darker color
         */
        private static int press(int c4) {
            return Color.rgb((int) (Color.red(c4) * .86f), (int) (Color.green(c4) * .86f),
                    (int) (Color.blue(c4) * .86f));
        }

        /**
         * Draws the shadow, the face, and the depth edges.
         * @param c the canvas
         */
        @Override
        public void draw(Canvas c) {
            Rect r = getBounds();
            int s = depth();
            int o = shadow && down ? u : 0;
            int l = r.left + o, t = r.top + o, rt = r.right - s + o, b = r.bottom - s + o;
            if (!EDG) {
                int f4 = on ? fill : RAISED;
                pt.setAntiAlias(true);
                pt.setColor(down ? press(f4) : f4);
                Path p4 = new Path();
                p4.addRoundRect(new RectF(r.left, r.top, r.right, r.bottom), arc(), Path.Direction.CW);
                c.drawPath(p4, pt);
                return;
            }
            if (shadow) {
                pt.setColor(DEEP);
                c.drawRect(r.left + s, r.top + s, r.right, r.bottom, pt);
            }
            pt.setColor(on ? fill : RAISED);
            c.drawRect(l, t, rt, b, pt);
            int hi = down ? dark : light, lo = down ? light : dark;
            if (hi != 0) {
                pt.setColor(hi);
                c.drawRect(l, t, rt, t + u, pt);
                c.drawRect(l, t, l + u, b, pt);
            }
            if (lo != 0) {
                pt.setColor(lo);
                c.drawRect(l, b - u, rt, b, pt);
                c.drawRect(rt - u, t, rt, b, pt);
            }
        }

        /**
         * Tracks the pressed and enabled states.
         * @param st the new state set
         * @return true when the look changed
         */
        @Override
        protected boolean onStateChange(int[] st) {
            boolean d = false, e = false;
            for (int k : st) {
                if (k == android.R.attr.state_pressed) d = true;
                if (k == android.R.attr.state_enabled) e = true;
            }
            boolean ch = d != down || e != on;
            down = d;
            on = e;
            if (ch) invalidateSelf();
            return ch;
        }

        /**
         * Marks the box as state aware.
         * @return true
         */
        @Override
        public boolean isStateful() {
            return true;
        }

        /**
         * Sets the alpha of the paint.
         * @param a the alpha, 0 to 255
         */
        @Override
        public void setAlpha(int a) {
            pt.setAlpha(a);
        }

        /**
         * Sets the color filter of the paint.
         * @param cf the filter, or null
         */
        @Override
        public void setColorFilter(ColorFilter cf) {
            pt.setColorFilter(cf);
        }

        /**
         * Reports the box as translucent.
         * @return {@link PixelFormat#TRANSLUCENT}
         */
        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * The glyph store. Each glyph is a mask on an 8x8 or a 16x16 grid, drawn into a 16x16
     * style pixel slot. A lookup resolves aliases, warns on a deprecated name and throws on
     * an unknown name.
     */
    private static final class Glyphs {
        private static final Map<String, int[]> MASKS = new HashMap<>();
        private static final Map<String, String> ALIASES = new HashMap<>();
        private static final Map<String, String> DEPRECATED = new HashMap<>();
        private static final Map<String, String> SRC = new HashMap<>();
        private static final Map<String, List<Sub>> PATHS = new HashMap<>();

        static {
            put("back", 0x00, 0x10, 0x30, 0x7e, 0x7e, 0x30, 0x10, 0x00);
            put("close", 0x00, 0x42, 0x24, 0x18, 0x18, 0x24, 0x42, 0x00);
            put("plus", 0x18, 0x18, 0x18, 0xff, 0xff, 0x18, 0x18, 0x18);
            put("search", 0x00, 0x30, 0x48, 0x48, 0x30, 0x04, 0x02, 0x00);
            put("more", 0x18, 0x18, 0x00, 0x18, 0x18, 0x00, 0x18, 0x18);
            put("chevron", 0x00, 0x30, 0x38, 0x3c, 0x3c, 0x38, 0x30, 0x00);
            put("chevron-down", 0x00, 0x00, 0x7e, 0x7e, 0x3c, 0x18, 0x00, 0x00);
            put("emoji", 0x3c, 0x42, 0xa5, 0x81, 0xa5, 0x99, 0x42, 0x3c);
            put("camera", 0x00, 0x00, 0x30, 0x7e, 0x66, 0x66, 0x7e, 0x00);
            put("file", 0x00, 0x78, 0x44, 0x5a, 0x42, 0x4a, 0x42, 0x7e);
            put("image", 0x00, 0xff, 0x81, 0xa1, 0x85, 0x8f, 0xff, 0x00);
            put("clock", 0x3c, 0x42, 0x91, 0x91, 0x9d, 0x81, 0x42, 0x3c);
            put("contact", 0x7e, 0x66, 0x66, 0x7e, 0x42, 0x42, 0x7e, 0x7e);
            put("lock", 0x00, 0x3c, 0x24, 0x7e, 0x7e, 0x7e, 0x7e, 0x00);
            // Messages (fork): pixel versions of the group action icons ("add person", "leave")
            put("person-add", 0x00, 0x30, 0x32, 0x37, 0x02, 0x78, 0x78, 0x00);
            put("leave", 0x00, 0x70, 0x44, 0x5e, 0x44, 0x40, 0x70, 0x00);
            put("reply", 0x00, 0x10, 0x20, 0x7c, 0x22, 0x12, 0x02, 0x00);
            put("call", 0xe0, 0xe0, 0xc0, 0xc0, 0x60, 0x33, 0x1f, 0x0f);
            put("mic", 0x18, 0x18, 0x18, 0x5a, 0x42, 0x3c, 0x18, 0x3c);
            put("sticker", 0x00, 0x7e, 0x42, 0x42, 0x4e, 0x4c, 0x78, 0x00);
            put("star", 0x18, 0x18, 0x3c, 0xff, 0x7e, 0x3c, 0x66, 0x42);
            put("sent", 0x00, 0x7e, 0x42, 0x46, 0x6a, 0x52, 0x7e, 0x00);
            put("read", 0x00, 0x7e, 0x7e, 0x7a, 0x56, 0x6e, 0x7e, 0x00);
            put("person", 0x00, 0x18, 0x18, 0x00, 0x3c, 0x3c, 0x3c, 0x00);
            put("stop", 0x00, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x7e, 0x00);
            put("copy", 0x00, 0x78, 0x40, 0x5e, 0x5e, 0x1e, 0x1e, 0x00);
            put("done", 0x00, 0x00, 0x06, 0x0c, 0xd8, 0x70, 0x20, 0x00);
            put("up", 0x00, 0x18, 0x3c, 0x7e, 0x18, 0x18, 0x18, 0x00);
            put("down", 0x00, 0x18, 0x18, 0x18, 0x7e, 0x3c, 0x18, 0x00);
            put("send", 0x0000, 0x6000, 0x7800, 0x7e00, 0x7f80, 0x7fe0, 0x7ff8, 0x03fe,
                    0x03fe, 0x7ff8, 0x7fe0, 0x7f80, 0x7e00, 0x7800, 0x6000, 0x0000);
            put("cog", 0x0000, 0x0000, 0x33cc, 0x3bdc, 0x1ff8, 0x0ff0, 0x3c3c, 0x3c3c,
                    0x3c3c, 0x3c3c, 0x0ff0, 0x1ff8, 0x3bdc, 0x33cc, 0x0000, 0x0000);
            put("pin", 0x0000, 0x0ff0, 0x0ff0, 0x07e0, 0x07e0, 0x07e0, 0x07e0, 0x1ff8,
                    0x1ff8, 0x0180, 0x0180, 0x0180, 0x0180, 0x0180, 0x0180, 0x0000);
            put("pause", 0x0000, 0x0000, 0x3c3c, 0x3c3c, 0x3c3c, 0x3c3c, 0x3c3c, 0x3c3c,
                    0x3c3c, 0x3c3c, 0x3c3c, 0x3c3c, 0x3c3c, 0x3c3c, 0x0000, 0x0000);
            put("chat", 0x00, 0x7e, 0x42, 0x5a, 0x42, 0x7e, 0x20, 0x00);
            for (String g : new String[]{"palette", "bell", "sim", "mood", "shield", "tune", "info", "warning", "group", "bug", "key",
                    "block", "license", "sound"}) {
                put(g, 0x00, 0x7e, 0x42, 0x42, 0x42, 0x42, 0x7e, 0x00);
            }
            put("spin", 0x3c, 0x42, 0x81, 0x81, 0x81, 0x81, 0x42, 0x3c);
            put("add-circle", 0x3c, 0x42, 0x99, 0xbd, 0xbd, 0x99, 0x42, 0x3c);
            put("archive", 0x00, 0xff, 0xff, 0x81, 0x99, 0x81, 0xff, 0x00);
            put("delete", 0x18, 0xff, 0x00, 0x7e, 0x5a, 0x5a, 0x7e, 0x00);
            put("restore", 0x18, 0xff, 0x00, 0x7e, 0x5a, 0x7e, 0x5a, 0x7e); // Messages (fork)
            put("unarchive", 0x00, 0xff, 0xff, 0x81, 0x99, 0xbd, 0x99, 0xff); // Messages (fork)
            put("dialpad", 0x00, 0xdb, 0xdb, 0x00, 0xdb, 0xdb, 0x00, 0x18); // Messages (fork)
            put("keyboard", 0x00, 0xff, 0xab, 0xd5, 0x81, 0xbd, 0xff, 0x00); // Messages (fork)
            put("link", 0x00, 0x00, 0x66, 0x99, 0xbd, 0x99, 0x66, 0x00); // Messages (fork)
            ALIASES.put("settings", "cog");
            ALIASES.put("add", "plus");
            ALIASES.put("attach", "plus");
            ALIASES.put("dismiss", "close");
            ALIASES.put("find", "search");
            ALIASES.put("menu", "more");
            ALIASES.put("open", "chevron");
            ALIASES.put("fold", "chevron");
            ALIASES.put("unfold", "chevron-down");
            ALIASES.put("photo", "image");
            ALIASES.put("later", "clock");
            ALIASES.put("delivered", "sent");
            ALIASES.put("account", "person");
            DEPRECATED.put("plane", "send");
            DEPRECATED.put("clip", "plus");
            DEPRECATED.put("gear", "cog");
            vec("back", "s M 20 12 L 5 12 ; s M 11 6 L 5 12 L 11 18");
            vec("close", "s M 6 6 L 18 18 ; s M 18 6 L 6 18");
            vec("plus", "s M 12 5 L 12 19 ; s M 5 12 L 19 12");
            vec("search", "s O 10 10 6 ; s M 14.5 14.5 L 20 20");
            vec("more", "f O 12 5.5 1.7 ; f O 12 12 1.7 ; f O 12 18.5 1.7");
            vec("chevron", "s M 9 5 L 16 12 L 9 19");
            vec("chevron-down", "s M 5 9 L 12 16 L 19 9");
            vec("emoji", "s O 12 12 8.5 ; f O 9 10 1.3 ; f O 15 10 1.3 ; s M 8 14.5 Q 12 18.5 16 14.5");
            vec("camera", "s U 3 7 18 13 3 ; s O 12 13.5 3.8 ; s M 9 7 L 10.5 4 L 13.5 4 L 15 7");
            vec("file", "s M 7 3 L 14 3 L 19 8 L 19 21 L 7 21 Z ; s M 14 3 L 14 8 L 19 8");
            vec("image", "s U 3 5 18 14 2 ; f O 8.5 10 1.8 ; s M 4 17.5 L 10 11.5 L 13.5 15 L 16.5 12 L 20 15.5");
            vec("clock", "s O 12 12 8.5 ; s M 12 6.5 L 12 12 L 16 14.5");
            vec("contact", "s U 2 5 20 14 2 ; s O 8.5 11 2.6 ; s M 4.5 16.5 Q 8.5 12.8 12.5 16.5 "
                    + "; s M 15 10 L 19 10 ; s M 15 14 L 19 14");
            vec("lock", "s U 5 11 14 9 2 ; s M 8.5 11 L 8.5 8 Q 12 3.5 15.5 8 L 15.5 11");
            // Messages (fork): group actions
            vec("person-add", "s O 9.5 8 3.6 ; s M 3 20 Q 9.5 12.5 16 20 ; s M 19 7 L 19 13 ; s M 16 10 L 22 10");
            vec("leave", "s M 13 4 L 6 4 L 6 20 L 13 20 ; s M 10.5 12 L 20.5 12 ; s M 16.5 8 L 20.5 12 L 16.5 16");
            vec("reply", "s M 10 6.5 L 4 12 L 10 17.5 ; s M 4 12 L 15 12 Q 20 12 20 18.5");
            vec("call", "f M 5.5 3.5 Q 5.5 2.8 6.3 2.8 L 9 2.8 Q 9.8 2.8 10.1 3.5 L 11.8 7.6 "
                    + "Q 12.1 8.4 11.4 8.9 L 9.4 10.3 Q 11.3 14.6 15 16.7 L 16.4 14.8 Q 17 14 17.8 14.4 "
                    + "L 21.3 16.2 Q 22 16.6 22 17.4 L 22 20.2 Q 22 21 21.2 21 Q 5.5 19.5 5.5 3.5 Z");
            vec("mic", "s U 9 3 6 11 3 ; s M 6 12 Q 6 19 12 19 Q 18 19 18 12 ; s M 12 19 L 12 21");
            vec("sticker", "s M 4 4 L 20 4 L 20 13.5 L 13.5 20 L 4 20 Z ; s M 20 13.5 L 13.5 13.5 L 13.5 20");
            vec("star", "f M 12 3 L 14.8 9.3 L 21.5 10 L 16.5 14.5 L 18 21 L 12 17.7 L 6 21 L 7.5 14.5 "
                    + "L 2.5 10 L 9.2 9.3 Z");
            vec("sent", "s M 5 12.8 L 9.8 17.6 L 19 7");
            vec("read", "s M 2.5 12.8 L 7 17.3 L 15 8.5 ; s M 10.5 17.3 L 11.8 18.6 L 21.5 7.8");
            vec("person", "s O 12 8 4 ; s M 4 20.5 Q 4 13.5 12 13.5 Q 20 13.5 20 20.5");
            vec("stop", "f U 6 6 12 12 2");
            vec("copy", "s U 8 3 13 13 2 ; s M 8 8.5 L 3.5 8.5 L 3.5 20.5 L 15.5 20.5 L 15.5 16");
            vec("done", "s M 5 12.8 L 9.8 17.6 L 19 7");
            vec("up", "s M 12 20 L 12 5 ; s M 6 11 L 12 5 L 18 11");
            vec("down", "s M 12 4 L 12 19 ; s M 6 13 L 12 19 L 18 13");
            vec("send", "f M 2.5 20.5 L 21.5 12 L 2.5 3.5 L 2.5 10 L 15 12 L 2.5 14 Z");
            vec("cog", "s O 12 12 6 ; s O 12 12 3 ; s M 18 12 L 20.8 12 M 16.24 16.24 L 18.22 18.22 "
                    + "M 12 18 L 12 20.8 M 7.76 16.24 L 5.78 18.22 M 6 12 L 3.2 12 M 7.76 7.76 L 5.78 5.78 "
                    + "M 12 6 L 12 3.2 M 16.24 7.76 L 18.22 5.78");
            vec("pin", "f M 9 3 L 15 3 L 14.5 9.5 L 18 13 L 6 13 L 9.5 9.5 Z ; s M 12 13 L 12 21");
            vec("pause", "f U 7 5 4 14 1 ; f U 13 5 4 14 1");
            vec("spin", "s O 12 12 8");
            vec("add-circle", "s O 12 12 8.5 ; s M 12 8 L 12 16 ; s M 8 12 L 16 12");
            vec("archive", "s U 3 4 18 4 1 ; s M 5 8 L 5 20 L 19 20 L 19 8 ; s M 10 12 L 14 12");
            vec("delete", "s M 4 6 L 20 6 ; s M 9 6 L 9 4 L 15 4 L 15 6 ; s M 6 6 L 7 20 L 17 20 L 18 6");
            vec("restore", "s M 4 6 L 20 6 ; s M 9 6 L 9 4 L 15 4 L 15 6 ; s M 6 6 L 7 20 L 17 20 L 18 6 ; s M 12 17 L 12 10 ; s M 9 13 L 12 10 L 15 13"); // Messages (fork)
            vec("unarchive", "s U 3 4 18 4 1 ; s M 5 8 L 5 20 L 19 20 L 19 8 ; s M 12 17 L 12 11 ; s M 9 14 L 12 11 L 15 14"); // Messages (fork)
            vec("chat", "s M 5 4 L 19 4 Q 21 4 21 6 L 21 15 Q 21 17 19 17 L 8 17 L 3.5 20.5 L 3.5 5.5 Q 3.5 4 5 4 Z ; s M 7.5 9 L 16.5 9 ; s M 7.5 12.5 L 13.5 12.5");
        }

        /** One contour of a vector glyph, drawn filled or stroked. */
        static final class Sub {
            final boolean fl;
            final Path p4 = new Path();

            /**
             * Creates a contour.
             * @param fl true to fill it, false to stroke it
             */
            Sub(boolean fl) {
                this.fl = fl;
            }
        }

        /**
         * Stores the vector drawing of a glyph, on a grid of 24 by 24 units.
         * @param n the glyph name
         * @param d the contours, separated by " ; ", each one opened by "s" to stroke or "f" to fill
         */
        private static void vec(String n, String d) {
            SRC.put(n, d);
        }

        /**
         * Resolves a glyph name through the deprecated and alias tables.
         * @param n a glyph name, alias or deprecated name
         * @return the stored name
         */
        private static String key(String n) {
            String k = n;
            String d = DEPRECATED.get(k);
            if (d != null) {
                RcsClient.p("glyph " + k + " is deprecated, use " + d);
                k = d;
            }
            String a = ALIASES.get(k);
            return a == null ? k : a;
        }

        /**
         * Finds the vector drawing of a glyph, and parses it on the first call.
         * @param n a glyph name, alias or deprecated name
         * @return the contours, in grid units
         * @throws IllegalArgumentException if no glyph has that name
         */
        static List<Sub> path(String n) {
            String k = key(n);
            List<Sub> ls = PATHS.get(k);
            if (ls != null) return ls;
            String d = SRC.get(k);
            if (d == null) throw new IllegalArgumentException("Unknown glyph: " + n);
            ls = parse(d);
            PATHS.put(k, ls);
            return ls;
        }

        /**
         * Reads a drawing into contours.
         * @param d the stored drawing
         * @return the contours, in grid units
         * @throws IllegalArgumentException when the drawing holds an unknown command
         */
        private static List<Sub> parse(String d) {
            List<Sub> ls = new ArrayList<>();
            String[] tk = d.split(" ");
            Path p4 = null;
            int at = 0;
            while (at < tk.length) {
                String t = tk[at++];
                switch (t) {
                    case ";":
                        break;
                    case "s":
                    case "f":
                        Sub sb = new Sub(t.equals("f"));
                        ls.add(sb);
                        p4 = sb.p4;
                        break;
                    case "M":
                        p4.moveTo(Float.parseFloat(tk[at++]), Float.parseFloat(tk[at++]));
                        break;
                    case "L":
                        p4.lineTo(Float.parseFloat(tk[at++]), Float.parseFloat(tk[at++]));
                        break;
                    case "Q":
                        p4.quadTo(Float.parseFloat(tk[at++]), Float.parseFloat(tk[at++]),
                                Float.parseFloat(tk[at++]), Float.parseFloat(tk[at++]));
                        break;
                    case "Z":
                        p4.close();
                        break;
                    case "O":
                        p4.addCircle(Float.parseFloat(tk[at++]), Float.parseFloat(tk[at++]),
                                Float.parseFloat(tk[at++]), Path.Direction.CW);
                        break;
                    case "U":
                        float x4 = Float.parseFloat(tk[at++]), y4 = Float.parseFloat(tk[at++]);
                        float w4 = Float.parseFloat(tk[at++]), h4 = Float.parseFloat(tk[at++]);
                        float r4 = Float.parseFloat(tk[at++]);
                        p4.addRoundRect(x4, y4, x4 + w4, y4 + h4, r4, r4, Path.Direction.CW);
                        break;
                    default:
                        throw new IllegalArgumentException("glyph drawing has an invalid command: " + t);
                }
            }
            return ls;
        }

        /**
         * Stores one mask. An 8 row mask doubles into the 16x16 grid.
         * @param n    the glyph name
         * @param rows 8 rows of 8 bits or 16 rows of 16 bits, high bit on the left
         */
        private static void put(String n, int... rows) {
            int[] m = new int[16];
            if (rows.length == 8) {
                for (int r = 0; r < 8; r++) {
                    int v = 0;
                    for (int c = 0; c < 8; c++) {
                        if ((rows[r] & (0x80 >>> c)) != 0) v |= 0xc000 >>> (2 * c);
                    }
                    m[2 * r] = v;
                    m[2 * r + 1] = v;
                }
            } else if (rows.length == 16) {
                System.arraycopy(rows, 0, m, 0, 16);
            } else {
                throw new IllegalArgumentException("Glyph " + n + " has " + rows.length + " rows");
            }
            MASKS.put(n, m);
        }

        /**
         * Finds one mask by name.
         * @param n a glyph name, alias or deprecated name
         * @return 16 rows of 16 bits
         * @throws IllegalArgumentException if no glyph has that name
         */
        static int[] get(String n) {
            int[] m = MASKS.get(key(n));
            if (m == null) throw new IllegalArgumentException("Unknown glyph: " + n);
            return m;
        }
    }

    /**
     * Draws one glyph from the store in a square slot of 16 cells, and changes it to another
     * glyph with a scan band that runs at 12 fps.
     */
    static final class Glyph extends Drawable {
        private final Paint pt = new Paint();
        private final int cell;
        /** Messages (fork): the drawn size; 24dp Material icons in the Material You look. */
        private final int side;
        private int[] mask;
        private int[] next;
        private String nm;
        private String nx;
        private int band = -1;
        private int color;
        private final Runnable step = this::advance;
        /** Messages (fork): 0..1 while a smooth icon change runs (Material You look), else -1. */
        private float blend = -1f;
        private ValueAnimator blendRun;

        /**
         * Creates a glyph.
         * @param cx    any context, read for the unit
         * @param name  the glyph name
         * @param color the cell color
         * @param scale style pixels per cell, 1 for a 16 style pixel glyph
         * @throws IllegalArgumentException if no glyph has that name
         */
        Glyph(Context cx, String name, int color, int scale) {
            this.cell = unit(cx) * scale;
            this.side = You.on ? You.dp(cx, scale > 1 ? 28 : 24) : 16 * cell;
            this.mask = Glyphs.get(name);
            this.nm = name;
            this.color = color;
            pt.setAntiAlias(false);
        }

        /** Messages (fork): tells if this is the plain row chevron. */
        boolean chevron() {
            return "chevron".equals(nm);
        }

        /**
         * Changes the cell color.
         * @param c the new color
         */
        void color(int c) {
            if (c == color) return;
            color = c;
            invalidateSelf();
        }

        /**
         * Changes to another glyph. A band of 4 rows scans down the old glyph, one step per
         * frame, and the rows above it take the new glyph.
         * @param name the new glyph name
         * @throws IllegalArgumentException if no glyph has that name
         */
        void swap(String name) {
            int[] m = Glyphs.get(name);
            if (m == (next == null ? mask : next)) return;
            boolean shown = getCallback() instanceof View && ((View) getCallback()).isShown();
            if (VEC && You.on && !shown) {
                // Messages (fork): an icon that isn't on screen yet changes at once (no fade for nobody to see)
                unscheduleSelf(step);
                if (blendRun != null) blendRun.cancel();
                mask = m;
                nm = name;
                next = null;
                nx = null;
                band = -1;
                blend = -1f;
                invalidateSelf();
                return;
            }
            if (VEC && Motion.on()) {
                blendTo(m, name);
                return;
            }
            unscheduleSelf(step);
            if (next != null) {
                mask = next;
                nm = nx;
            }
            next = m;
            nx = name;
            band = 0;
            invalidateSelf();
            scheduleSelf(step, SystemClock.uptimeMillis() + FRAME);
        }

        /**
         * Messages (fork): changes the icon smoothly: the old one shrinks and fades while the new one grows in.
         * @param m    the new mask
         * @param name the new glyph name
         */
        private void blendTo(int[] m, String name) {
            if (blendRun != null) blendRun.cancel();
            if (next != null) {
                mask = next;
                nm = nx;
            }
            next = m;
            nx = name;
            band = -1;
            blend = 0f;
            blendRun = ValueAnimator.ofFloat(0f, 1f);
            blendRun.setDuration(200);
            blendRun.setInterpolator(Motion.STANDARD);
            blendRun.addUpdateListener(a -> {
                blend = (Float) a.getAnimatedValue();
                invalidateSelf();
                if (blend >= 1f && next != null) {
                    mask = next;
                    nm = nx;
                    next = null;
                    nx = null;
                    blend = -1f;
                    invalidateSelf();
                }
            });
            blendRun.start();
        }

        /**
         * Steps the scan band down by 4 rows, and ends the change when the band leaves the glyph.
         */
        private void advance() {
            band += 4;
            if (band > 16) {
                mask = next;
                next = null;
                nm = nx;
                nx = null;
                band = -1;
            } else {
                scheduleSelf(step, SystemClock.uptimeMillis() + FRAME);
            }
            invalidateSelf();
        }

        /**
         * Gets the glyph width.
         * @return 16 cells in device pixels
         */
        @Override
        public int getIntrinsicWidth() {
            return side;
        }

        /**
         * Gets the glyph height.
         * @return 16 cells in device pixels
         */
        @Override
        public int getIntrinsicHeight() {
            return side;
        }

        /**
         * Draws the glyph cells centered in the bounds, w/ the scan band when a change runs.
         * @param c the canvas
         */
        @Override
        public void draw(Canvas c) {
            Rect r = getBounds();
            if (VEC) {
                vdraw(c, r);
                return;
            }
            pt.setAntiAlias(false);
            pt.setStyle(Paint.Style.FILL);
            int x = r.centerX() - 8 * cell, y = r.centerY() - 8 * cell;
            for (int row = 0; row < 16; row++) {
                boolean bd = next != null && row >= band && row < band + 4;
                int bits = next == null ? mask[row] : row < band ? next[row] : bd ? mask[row] | next[row] : mask[row];
                pt.setColor(bd ? (color == DIM ? TEXT : DIM) : color);
                for (int col = 0; col < 16; col++) {
                    if ((bits & (0x8000 >>> col)) != 0) {
                        c.drawRect(x + col * cell, y + row * cell, x + (col + 1) * cell, y + (row + 1) * cell, pt);
                    }
                }
            }
        }
        /**
         * Draws the glyph as vector contours, and cross fades the two drawings when a change runs.
         * @param c the canvas
         * @param r the bounds
         */
        private void vdraw(Canvas c, Rect r) {
            float sz = side;
            float x = r.centerX() - sz / 2f, y = r.centerY() - sz / 2f;
            if (nx == null) {
                vput(c, nm, x, y, sz / 24f, 255);
                return;
            }
            if (blend >= 0f) {
                // Messages (fork): the old icon shrinks to 60% and fades, the new one grows from 60%
                float out = 1f - .4f * blend, in = .6f + .4f * blend, cx = r.centerX(), cy = r.centerY();
                vput(c, nm, cx - sz * out / 2f, cy - sz * out / 2f, sz * out / 24f, Math.round(255 * (1f - blend)));
                vput(c, nx, cx - sz * in / 2f, cy - sz * in / 2f, sz * in / 24f, Math.round(255 * blend));
                return;
            }
            int t4 = Math.max(0, Math.min(16, band));
            vput(c, nm, x, y, sz / 24f, 255 - t4 * 255 / 16);
            vput(c, nx, x, y, sz / 24f, t4 * 255 / 16);
        }

        /**
         * Draws one glyph drawing into the slot.
         * @param c  the canvas
         * @param n  the glyph name
         * @param x  the left edge of the slot
         * @param y  the top edge of the slot
         * @param k4 device pixels per grid unit
         * @param al the alpha to draw with, 0 to 255
         */
        private void vput(Canvas c, String n, float x, float y, float k4, int al) {
            if (al <= 0) return;
            int sv = c.save();
            c.translate(x, y);
            c.scale(k4, k4);
            pt.setAntiAlias(true);
            if (You.on && "spin".equals(n)) {
                You.spin(c, pt, color, al);
                c.restoreToCount(sv);
                scheduleSelf(this::invalidateSelf, SystemClock.uptimeMillis() + 16);
                return;
            }
            android.graphics.Path mi = You.on ? Icons.get(Glyphs.key(n)) : null;
            if (mi != null) {
                pt.setStyle(Paint.Style.FILL);
                pt.setColor(color);
                pt.setAlpha(al * (color >>> 24) / 255);
                c.drawPath(mi, pt);
                c.restoreToCount(sv);
                return;
            }
            pt.setStrokeWidth(2f);
            pt.setStrokeCap(Paint.Cap.ROUND);
            pt.setStrokeJoin(Paint.Join.ROUND);
            for (Glyphs.Sub sb : Glyphs.path(n)) {
                pt.setStyle(sb.fl ? Paint.Style.FILL : Paint.Style.STROKE);
                pt.setColor(color);
                pt.setAlpha(al * (color >>> 24) / 255);
                c.drawPath(sb.p4, pt);
            }
            c.restoreToCount(sv);
        }


        /**
         * Sets the alpha of the paint.
         * @param a the alpha, 0 to 255
         */
        @Override
        public void setAlpha(int a) {
            pt.setAlpha(a);
        }

        /**
         * Sets the color filter of the paint.
         * @param cf the filter, or null
         */
        @Override
        public void setColorFilter(ColorFilter cf) {
            pt.setColorFilter(cf);
        }

        /**
         * Reports the glyph as translucent.
         * @return {@link PixelFormat#TRANSLUCENT}
         */
        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * Changes the glyph of a control with the scan band. Every glyph change goes through here.
     * @param v    a control from button, iconButton or glyphView
     * @param name the new glyph name
     * @throws IllegalArgumentException if the view carries no glyph or the name is unknown
     */
    static void swap(View v, String name) {
        Object g = v.getTag(GTAG);
        if (!(g instanceof Glyph)) throw new IllegalArgumentException("The view carries no glyph");
        ((Glyph) g).swap(name);
    }

    private static final int GTAG = 0x7f0f0002;

    /**
     * A text control with an optional glyph. It draws its content 1 style pixel down and right
     * while pressed, so text and glyph move with the box face.
     */
    static final class Press extends TextView {
        private final int u;
        private Glyph icon;
        private int rest;
        private int down;

        /**
         * Creates a control.
         * @param cx any context
         */
        Press(Context cx) {
            super(cx);
            u = unit(cx);
            setDefaultFocusHighlightEnabled(false);
            setClickable(true);
            setFocusable(true);
            setGravity(Gravity.CENTER);
            setIncludeFontPadding(false);
            setTypeface(font(true));
            size(this, 16);
        }

        /**
         * Sets the glyph and its rest and pressed colors.
         * @param g the glyph
         * @param r the rest color
         * @param d the pressed color
         */
        void glyph(Glyph g, int r, int d) {
            icon = g;
            rest = r;
            down = d;
            setTag(GTAG, g);
            g.setCallback(this);
            if (getText().length() > 0) {
                g.setBounds(0, 0, g.getIntrinsicWidth(), g.getIntrinsicHeight());
                setCompoundDrawablesRelative(g, null, null, null);
                setCompoundDrawablePadding(8 * u);
            }
        }

        /**
         * Messages (fork): recolors the glyph for both rest and pressed states.
         * @param c the color
         */
        void glyphColors(int c) {
            rest = c;
            down = c;
            if (icon != null) icon.color(c);
        }

        /**
         * Accepts the glyph as a drawable of this view.
         * @param d the drawable
         * @return true when {@code d} is the glyph / the base class accepts it
         */
        @Override
        protected boolean verifyDrawable(Drawable d) {
            return d == icon || super.verifyDrawable(d);
        }

        /**
         * Tints the glyph w/ the rest, pressed, or disabled color, then redraws.
         */
        @Override
        protected void drawableStateChanged() {
            super.drawableStateChanged();
            if (icon != null) icon.color(isEnabled() ? isPressed() ? down : rest : DIM);
            invalidate();
        }

        /**
         * Draws the text and the glyph, shifted 1 style pixel down and right while pressed w/ a shadow.
         * @param c the canvas
         */
        @Override
        protected void onDraw(Canvas c) {
            boolean sh = isPressed() && getBackground() instanceof Box && ((Box) getBackground()).depth() > 0;
            if (sh) {
                c.save();
                c.translate(u, u);
            }
            super.onDraw(c);
            if (icon != null && getText().length() == 0) {
                int w = icon.getIntrinsicWidth();
                int x = (getWidth() - w) / 2, y = (getHeight() - w) / 2;
                if (getBackground() instanceof Box) {
                    int dp = ((Box) getBackground()).depth();
                    x -= dp / 2;
                    y -= dp / 2;
                }
                icon.setBounds(x, y, x + w, y + w);
                icon.draw(c);
            }
            if (sh) c.restore();
        }
    }

    /**
     * Builds a filled button with a hard shadow. The label is bold white text.
     * @param cx    any context
     * @param label the label, a verb and its object
     * @param glyph a glyph name shown before the label, or null for none
     * @param fill  the face fill
     * @param light the top and left edge
     * @param go    the action
     * @return the button
     */
    static Press button(Context cx, String label, String glyph, int fill, int light, Runnable go) {
        if (You.on) return You.button(cx, label, glyph, fill, go);
        Press b = new Press(cx);
        int tc = onf(fill);
        b.setText(label);
        b.setTextColor(tc);
        Box bx = new Box(cx, fill, light, GROUND, true);
        b.setBackground(bx);
        int u = unit(cx);
        b.setPadding(16 * u, 12 * u, 16 * u + bx.depth(), 12 * u + bx.depth());
        b.setMinHeight(44 * u + bx.depth());
        if (glyph != null) b.glyph(new Glyph(cx, glyph, tc, 1), tc, tc);
        b.setOnClickListener(v -> go.run());
        return b;
    }

    /**
     * Picks the text color that reads on a fill, so a label holds its contrast in every theme.
     * @param fill the face fill, or 0 for no fill
     * @return white on a dark fill, near black on a light one, and the theme text color w/o a fill
     */
    static int onf(int fill) {
        if (Color.alpha(fill) == 0) return TEXT;
        double l4 = (.2126 * lin(Color.red(fill)) + .7152 * lin(Color.green(fill)) + .0722 * lin(Color.blue(fill)));
        return l4 > .22 ? 0xff1a1a1a : 0xffffffff;
    }

    /**
     * Takes a channel from sRGB to linear light.
     * @param c4 the channel, 0 to 255
     * @return the linear value
     */
    private static double lin(int c4) {
        double v = c4 / 255d;
        return v <= .04045 ? v / 12.92 : Math.pow((v + .055) / 1.055, 2.4);
    }

    /**
     * Builds a small filled button, for an action inside content such as a message.
     * @param cx    any context
     * @param label the label
     * @param fill  the face fill
     * @param light the top and left edge
     * @param go    the action
     * @return the button
     */
    static Press chip(Context cx, String label, int fill, int light, Runnable go) {
        if (You.on) return You.chip(cx, label, fill, go);
        Press b = button(cx, label, null, fill, light, go);
        int u = unit(cx), d = 2 * u;
        b.setPadding(12 * u, 8 * u, 12 * u + d, 8 * u + d);
        b.setMinHeight(32 * u + d);
        b.setMinimumHeight(32 * u + d);
        return b;
    }

    /**
     * Builds a glyph button with a tooltip and an accessible name.
     * With a fill, the glyph is white on a box face. With a fill of 0, the glyph has no box,
     * rests in the given color and turns white while pressed.
     * @param cx    any context
     * @param glyph the glyph name
     * @param name  the tooltip and accessible name
     * @param fill  the face fill, or 0 for a bare glyph
     * @param tone  the edge for a face, or the rest color for a bare glyph
     * @param go    the action
     * @return the button, 44 style pixels square
     */
    static Press iconButton(Context cx, String glyph, String name, int fill, int tone, Runnable go) {
        Press b = new Press(cx);
        int u = unit(cx);
        int d = 0;
        if (fill != 0 && You.on) {
            You.fab(b, cx, glyph);
        } else if (fill != 0) {
            Box bx = new Box(cx, fill, tone, GROUND, true);
            b.setBackground(bx);
            d = bx.depth();
            b.glyph(new Glyph(cx, glyph, TEXT, 1), TEXT, TEXT);
        } else {
            b.glyph(new Glyph(cx, glyph, tone, 1), tone, TEXT);
        }
        b.setContentDescription(name);
        b.setTooltipText(name);
        if (!(fill != 0 && You.on)) {
            b.setMinWidth(44 * u + d);
            b.setMinimumWidth(44 * u + d);
            b.setMinHeight(44 * u + d);
            b.setMinimumHeight(44 * u + d);
        }
        b.setPadding(0, 0, 0, 0);
        if (fill == 0 && You.on) b.setBackground(You.ripple(null, null));
        b.setOnClickListener(v -> go.run());
        return b;
    }

    /**
     * Builds a text link control in the link color. It turns white while pressed.
     * @param cx    any context
     * @param label the label
     * @param go    the action
     * @return the control, at least 24 style pixels tall
     */
    static Press link(Context cx, String label, Runnable go) {
        Press b = new Press(cx);
        b.setText(label);
        b.setTypeface(font(false));
        b.setTextColor(new android.content.res.ColorStateList(new int[][]{
                {android.R.attr.state_pressed}, {}}, new int[]{TEXT, LINK}));
        int u = unit(cx);
        b.setMinHeight(24 * u);
        b.setPadding(4 * u, 4 * u, 4 * u, 4 * u);
        b.setOnClickListener(v -> go.run());
        return b;
    }

    /**
     * Builds a copy button that puts the text on the clipboard and flips to a check for 2 secs.
     * @param cx any context
     * @param s  the text to copy
     * @return   the button
     */
    static Press copy(Context cx, CharSequence s) {
        Press[] b = new Press[1];
        b[0] = iconButton(cx, "copy", "Copy", 0, DIM, () -> {
            cx.getSystemService(android.content.ClipboardManager.class)
                    .setPrimaryClip(android.content.ClipData.newPlainText("error", s));
            swap(b[0], "done");
            b[0].postDelayed(() -> swap(b[0], "copy"), 2000);
        });
        return b[0];
    }

    /**
     * Builds a bare glyph that does nothing on a tap.
     * @param cx    any context
     * @param glyph the glyph name
     * @param color the cell color
     * @param scale style pixels per cell
     * @return the view, sized to the glyph
     */
    static View glyphView(Context cx, String glyph, int color, int scale) {
        Glyph g = new Glyph(cx, glyph, color, scale);
        View v = new View(cx);
        v.setBackground(g);
        v.setTag(GTAG, g);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setLayoutParams(new LinearLayout.LayoutParams(g.getIntrinsicWidth(), g.getIntrinsicHeight()));
        return v;
    }

    /**
     * An on and off switch. The knob sits on the right when on and slides over 200 ms.
     * A pixel theme draws a square track w/ depth edges, a rounded theme draws a pill.
     */
    static final class Toggle extends CompoundButton {
        private final Paint pt = new Paint();
        private final int u;
        private float pos;
        private ValueAnimator run;

        /**
         * Creates a switch.
         * @param cx any context
         * @param on the first state
         */
        Toggle(Context cx, boolean on) {
            super(cx);
            u = unit(cx);
            pt.setAntiAlias(false);
            setButtonDrawable(null);
            setBackground(null);
            setDefaultFocusHighlightEnabled(false);
            super.setChecked(on);
            pos = on ? 1 : 0;
        }

        /**
         * Sets the state and slides the knob to it.
         * @param on the new state
         */
        @Override
        public void setChecked(boolean on) {
            boolean was = isChecked();
            super.setChecked(on);
            if (u == 0 || was == on) return;
            if (run != null) run.cancel();
            float from = pos, to = on ? 1 : 0;
            run = ValueAnimator.ofFloat(from, to);
            run.setDuration(FAST);
            run.setInterpolator(EASE);
            run.addUpdateListener(a -> {
                pos = (float) a.getAnimatedValue();
                invalidate();
            });
            run.start();
        }

        /**
         * Measures the switch as a 44 by 44 style pixel square.
         * @param ws the width spec
         * @param hs the height spec
         */
        @Override
        protected void onMeasure(int ws, int hs) {
            if (You.on) {
                setMeasuredDimension(You.dp(getContext(), 52), You.dp(getContext(), 48));
                return;
            }
            setMeasuredDimension(44 * u, 44 * u);
        }

        /**
         * Draws the track and the knob.
         * @param c the canvas
         */
        @Override
        protected void onDraw(Canvas c) {
            if (!EDG) {
                vdraw(c);
                return;
            }
            pt.setAntiAlias(false);
            pt.setStyle(Paint.Style.FILL);
            int w = 32 * u, h = 16 * u;
            int x = (getWidth() - w) / 2, y = (getHeight() - h) / 2;
            pt.setColor(isChecked() ? SUCCESS : RAISED);
            c.drawRect(x, y, x + w, y + h, pt);
            pt.setColor(BORDER);
            c.drawRect(x, y, x + w, y + u, pt);
            c.drawRect(x, y, x + u, y + h, pt);
            pt.setColor(GROUND);
            c.drawRect(x, y + h - u, x + w, y + h, pt);
            c.drawRect(x + w - u, y, x + w, y + h, pt);
            int k = x + 2 * u + Math.round(pos * 16) * u;
            pt.setColor(TEXT);
            c.drawRect(k, y + 2 * u, k + 12 * u, y + 14 * u, pt);
        }

        /**
         * Draws the pill track and the round knob of a rounded theme.
         * @param c the canvas
         */
        private void vdraw(Canvas c) {
            if (You.on) {
                You.toggle(c, this, isChecked(), pos, pt);
                return;
            }
            int w = 34 * u, h = 20 * u;
            float x = (getWidth() - w) / 2f, y = (getHeight() - h) / 2f, mid = getHeight() / 2f;
            pt.setAntiAlias(true);
            pt.setStyle(Paint.Style.FILL);
            pt.setColor(isChecked() ? PRIMARY : RAISED);
            c.drawRoundRect(x, y, x + w, y + h, h / 2f, h / 2f, pt);
            if (!isChecked()) {
                pt.setStyle(Paint.Style.STROKE);
                pt.setStrokeWidth(u);
                pt.setColor(BORDER);
                c.drawRoundRect(x + u / 2f, y + u / 2f, x + w - u / 2f, y + h - u / 2f, h / 2f, h / 2f, pt);
                pt.setStyle(Paint.Style.FILL);
            }
            pt.setColor(isChecked() ? onf(PRIMARY) : BORDER);
            c.drawCircle(x + 10 * u + pos * (w - 20 * u), mid, 7 * u, pt);
        }
    }

    /**
     * Builds one settings row: a bold title, a dim value beside it, and an end view.
     * A row whose end view is a Toggle flips the toggle on a tap.
     * @param cx    any context
     * @param title the title
     * @param value the value beside the title, or null
     * @param end   the end view, such as a Toggle or a chevron glyph, or null
     * @param go    the tap action, or null
     * @return the row, at least 44 style pixels tall
     */
    /** The id of the value text in a {@link #row} that has a value. */
    static final int VAL = View.generateViewId();

    /**
     * Finds the value text of a row from {@link #row}.
     * @param rw the row
     * @return the value text
     */
    static TextView val(View rw) {
        return rw.findViewById(VAL);
    }

    static LinearLayout row(Context cx, String title, String value, View end, Runnable go) {
        int u = unit(cx);
        if (You.on && end != null && end.getTag(GTAG) instanceof Glyph && ((Glyph) end.getTag(GTAG)).chevron()) return row(cx, title, value, null, go); // Messages (fork): no chevrons, like the main settings page
        LinearLayout rw = across(cx);
        rw.setMinimumHeight((You.on ? 56 : 44) * u);
        rw.setPadding((You.on ? 20 : 16) * u, 0, (You.on ? 16 : 12) * u, 0);
        TextView t = text(cx, title, TEXT, !You.on);
        if (You.on && value != null) {
            // Messages (fork): title over value, like the system settings
            LinearLayout cl = column(cx);
            cl.setPadding(0, 12 * u, 0, 12 * u);
            cl.addView(t);
            TextView v = text(cx, value, DIM, false);
            size(v, 14);
            v.setId(VAL);
            cl.addView(v);
            rw.addView(cl, new LinearLayout.LayoutParams(0, -2, 1f));
        } else rw.addView(t, value == null ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-2, -2, 0f));
        if (value != null && !You.on) {
            TextView v = line(cx, value, DIM, false);
            v.setId(VAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMarginStart(12 * u);
            rw.addView(v, lp);
        }
        if (end != null) {
            ViewGroup.LayoutParams op = end.getLayoutParams();
            LinearLayout.LayoutParams lp = op == null ? new LinearLayout.LayoutParams(-2, -2)
                    : new LinearLayout.LayoutParams(op.width, op.height);
            lp.setMarginStart(8 * u);
            rw.addView(end, lp);
        }
        if (end instanceof Toggle && go == null) {
            rw.setOnClickListener(v -> ((Toggle) end).toggle());
            end.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            rw.setAccessibilityDelegate(new View.AccessibilityDelegate() {
                /**
                 * Marks the row as a checkable switch w/ the state of the toggle.
                 * @param h  the host view
                 * @param in the node info
                 */
                @Override
                public void onInitializeAccessibilityNodeInfo(View h, AccessibilityNodeInfo in) {
                    super.onInitializeAccessibilityNodeInfo(h, in);
                    in.setCheckable(true);
                    in.setChecked(((Toggle) end).isChecked());
                    in.setClassName(android.widget.Switch.class.getName());
                }
            });
        } else if (go != null) {
            rw.setOnClickListener(v -> go.run());
        }
        return rw;
    }

    /**
     * Builds a settings row with a switch over a stored choice.
     * @param cx    any context
     * @param title the title
     * @param on    the stored state
     * @param set   runs with the new state after each flip
     * @return the row
     */
    static LinearLayout switchRow(Context cx, String title, boolean on, java.util.function.Consumer<Boolean> set) {
        Toggle tg = new Toggle(cx, on);
        tg.setOnCheckedChangeListener((b, v) -> set.accept(v));
        LinearLayout rw = row(cx, title, null, tg, null);
        rw.setContentDescription(title);
        return rw;
    }

    /**
     * Builds a settings row that opens a choice list and shows the chosen value beside the title.
     * @param cx      any context
     * @param title   the title, also the list title
     * @param options the choices
     * @param sel     the chosen index
     * @param pick    runs with the new index after a choice
     * @return the row
     */
    static LinearLayout choiceRow(Context cx, String title, String[] options, int sel, IntConsumer pick) {
        int[] s = {sel < 0 || sel >= options.length ? 0 : sel};
        LinearLayout[] rw = new LinearLayout[1];
        rw[0] = row(cx, title, options[s[0]], glyphView(cx, "chevron", DIM, 1),
                () -> choose(cx, title, options, s[0], k -> {
                    s[0] = k;
                    val(rw[0]).setText(options[k]);
                    pick.accept(k);
                }));
        return rw[0];
    }

    /**
     * Builds a screen bar: an optional back control, an optional lead view, a bold title and
     * glyph actions on the right.
     * @param cx       any context
     * @param back     the back action, or null on a root screen
     * @param backName the back tooltip
     * @param lead     a lead view such as an avatar, or null
     * @param title    the title
     * @param acts     the actions, in order
     * @return the bar
     */
    static LinearLayout bar(Context cx, Runnable back, String backName, View lead, String title, View... acts) {
        if (You.on) return You.bar(cx, back, backName, lead, title, acts);
        int u = unit(cx);
        LinearLayout rw = across(cx);
        rw.setMinimumHeight(56 * u);
        rw.setPadding(back == null ? 12 * u : 0, 0, 4 * u, 0);
        if (back != null) rw.addView(iconButton(cx, "back", backName, 0, TEXT, back));
        if (lead != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginEnd(8 * u);
            rw.addView(lead, lp);
        }
        TextView t = line(cx, title, TEXT, true);
        if (back == null) size(t, 32);
        t.setAccessibilityHeading(true);
        rw.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        for (View a : acts) rw.addView(a);
        return rw;
    }

    /**
     * Builds a square avatar with the first letter of a name, centered.
     * A name with no letter, such as a phone number, shows the person glyph.
     * @param cx    any context
     * @param name  the display name, or null
     * @param fill  the face fill
     * @param units the side in style pixels
     * @return the avatar, with its layout params set
     */
    static TextView avatar(Context cx, String name, int fill, int units) {
        String s = name == null ? "" : name.trim();
        int q = 0;
        while (q < s.length() && !Character.isLetter(s.codePointAt(q))) q += Character.charCount(s.codePointAt(q));
        Press tv = new Press(cx);
        tv.setClickable(false);
        tv.setFocusable(false);
        tv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int ink = onf(fill);
        if (You.on) {
            int[] tn = You.avatar(fill);
            fill = tn[0];
            ink = tn[1];
        }
        int hf = units / 2;
        tv.setTextColor(ink);
        tv.setBackground(new Box(cx, fill, 0, DEEP, false).corner(new int[]{hf, hf, hf, hf}));
        if (You.on) tv.setBackground(You.oval(fill));
        tv.setPadding(0, 0, 0, 0);
        if (q < s.length()) {
            tv.setText(new String(Character.toChars(s.codePointAt(q))).toUpperCase(Locale.ROOT));
            size(tv, units >= 64 ? 32 : 16);
        } else {
            tv.glyph(new Glyph(cx, "person", ink, units >= 44 ? 2 : 1), ink, ink);
        }
        int n = px(cx, units);
        tv.setLayoutParams(new LinearLayout.LayoutParams(n, n));
        return tv;
    }

    /**
     * Builds an avatar from a photo. A pixel theme reduces it to cells of 4 style pixels, a rounded theme cuts a smooth circle.
     * @param cx    any context
     * @param src   the photo
     * @param units the side in style pixels, a multiple of 4
     * @return the avatar, with its layout params set
     */
    static View photo(Context cx, Bitmap src, int units) {
        int sd = Math.min(src.getWidth(), src.getHeight());
        Bitmap sq = Bitmap.createBitmap(src, (src.getWidth() - sd) / 2, (src.getHeight() - sd) / 2, sd, sd);
        int n = EDG ? units / 4 : px(cx, units);
        Bitmap sm = Bitmap.createScaledBitmap(sq, n, n, true);
        if (!EDG) {
            Bitmap rd = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
            Paint p4 = new Paint(Paint.ANTI_ALIAS_FLAG);
            p4.setShader(new BitmapShader(sm, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
            new Canvas(rd).drawRoundRect(0f, 0f, n, n, n / 2f, n / 2f, p4);
            sm = rd;
        }
        android.graphics.drawable.BitmapDrawable bd = new android.graphics.drawable.BitmapDrawable(cx.getResources(), sm);
        bd.setFilterBitmap(!EDG);
        bd.setAntiAlias(!EDG);
        View v = new View(cx);
        v.setBackground(bd);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setLayoutParams(new LinearLayout.LayoutParams(px(cx, units), px(cx, units)));
        return v;
    }

    /**
     * Builds a count badge, such as an unread count.
     * @param cx   any context
     * @param n    the count
     * @param fill the face fill
     * @return the badge
     */
    static TextView badge(Context cx, int n, int fill) {
        TextView tv = text(cx, String.valueOf(n), TEXT, true);
        tv.setFontFeatureSettings("tnum");
        tv.setGravity(Gravity.CENTER);
        int u = unit(cx);
        tv.setBackgroundColor(fill);
        tv.setMinWidth(22 * u);
        tv.setMinHeight(20 * u);
        tv.setPadding(4 * u, 2 * u, 4 * u, 2 * u);
        return tv;
    }

    /**
     * Builds one list row: a lead view, a title over a preview line, a time on the right
     * and an optional count badge under it. An unread row bolds its title and preview.
     * A row with no preview and no mark shows the title alone, centered on the lead.
     * @param cx      any context
     * @param lead    the lead view, such as an avatar
     * @param title   the first line
     * @param preview the second line
     * @param mark    a view before the preview, such as a receipt mark, or null
     * @param time    the time text
     * @param count   the badge count, 0 for none
     * @param fill    the badge fill
     * @param go      the tap action
     * @param hold    the long press action, or null
     * @return the row
     */
    static LinearLayout listRow(Context cx, View lead, String title, CharSequence preview, View mark, String time,
            int count, int fill, Runnable go, Runnable hold) {
        if (You.on) return You.listRow(cx, lead, title, preview, mark, time, count, go, hold);
        int u = unit(cx);
        boolean hot = count > 0;
        LinearLayout rw = across(cx);
        rw.setMinimumHeight(ROWH * u);
        rw.setPadding(12 * u, ROWP * u, 12 * u, ROWP * u);
        rw.addView(lead);
        LinearLayout tx = column(cx);
        tx.setPadding(12 * u, 0, 8 * u, 0);
        tx.addView(line(cx, title, TEXT, hot));
        if (mark != null || preview != null && preview.length() > 0) {
            LinearLayout pl = across(cx);
            if (mark != null) {
                ViewGroup.LayoutParams op = mark.getLayoutParams();
                LinearLayout.LayoutParams lp = op == null ? new LinearLayout.LayoutParams(-2, -2)
                        : new LinearLayout.LayoutParams(op.width, op.height);
                lp.setMarginEnd(6 * u);
                pl.addView(mark, lp);
            }
            pl.addView(line(cx, preview, hot ? TEXT : DIM, hot), new LinearLayout.LayoutParams(0, -2, 1f));
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
            pp.topMargin = 4 * u;
            tx.addView(pl, pp);
        }
        rw.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
        LinearLayout end = column(cx);
        end.setGravity(Gravity.END);
        TextView tm = text(cx, time, hot ? LINK : DIM, false);
        tm.setFontFeatureSettings("tnum");
        tm.setSingleLine(true);
        end.addView(tm, new LinearLayout.LayoutParams(-2, -2));
        if (hot) {
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
            bp.topMargin = 4 * u;
            bp.gravity = Gravity.END;
            end.addView(badge(cx, count, fill), bp);
        }
        rw.addView(end);
        rw.setOnClickListener(v -> go.run());
        if (hold != null) rw.setOnLongClickListener(v -> {
            hold.run();
            return true;
        });
        return rw;
    }

    /**
     * A row wrapper with a horizontal swipe on each side.
     * A swipe to the right past the threshold runs the start action, and a swipe to the left runs the end action. A shorter swipe springs back. The action label sits behind the row and shows while the row moves.
     */
    static final class Swipe extends FrameLayout {
        private final View row;
        private final View sv;
        private final View ev;
        private final Runnable srun;
        private final Runnable erun;
        private final int slop;
        private final int thr;
        private float px;
        private float py;
        private boolean sw;
        private boolean no;
        /** Messages (fork): true when that side's action takes the chat out of the list. */
        private boolean startGoes, endGoes;

        /**
         * Messages (fork): says which sides take the chat out of the list, so the row slides away first.
         * @param start true when the right swipe removes the chat
         * @param end   true when the left swipe removes the chat
         */
        void removes(boolean start, boolean end) {
            startGoes = start;
            endGoes = end;
        }

        /** Messages (fork): a row that slid away earlier and shows again (Undo) comes back in place. */
        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            Motion.swipeReset(this, row);
            sv.setVisibility(INVISIBLE);
            ev.setVisibility(INVISIBLE);
        }

        /**
         * Builds the wrapper.
         * @param cx any context
         * @param r  the row view
         * @param sl the start label, revealed on a swipe to the right
         * @param sr the start action
         * @param el the end label, revealed on a swipe to the left
         * @param er the end action
         */
        Swipe(Context cx, View r, String sl, Runnable sr, String el, Runnable er) {
            super(cx);
            this.row = r;
            this.srun = sr;
            this.erun = er;
            this.slop = ViewConfiguration.get(cx).getScaledTouchSlop();
            this.thr = px(cx, 88);
            this.sv = face(cx, sl, INFO, Gravity.START);
            this.ev = face(cx, el, ERROR, Gravity.END);
            addView(sv, new FrameLayout.LayoutParams(-1, -1));
            addView(ev, new FrameLayout.LayoutParams(-1, -1));
            addView(r, new FrameLayout.LayoutParams(-1, -2));
            You.swipe((TextView) sv, (TextView) ev);
            sv.setVisibility(INVISIBLE);
            ev.setVisibility(INVISIBLE);
        }

        /**
         * Builds a revealed action face.
         * @param cx   any context
         * @param s    the label
         * @param fill the face fill
         * @param grav the horizontal gravity of the label
         * @return the face
         */
        private static TextView face(Context cx, String s, int fill, int grav) {
            int u = unit(cx);
            TextView t = text(cx, s, GROUND, false);
            t.setBackgroundColor(fill);
            t.setGravity(grav | Gravity.CENTER_VERTICAL);
            t.setPadding(20 * u, 0, 20 * u, 0);
            return t;
        }

        /**
         * Starts a swipe once a drag runs mostly across the row.
         * @param e the touch event
         * @return true to take the following events
         */
        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                px = e.getX();
                py = e.getY();
                sw = false;
                no = false;
            } else if (a == MotionEvent.ACTION_MOVE && !no) {
                float ax = Math.abs(e.getX() - px);
                float ay = Math.abs(e.getY() - py);
                if (ax > slop && ax > ay * 1.5f) {
                    sw = true;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    return true;
                }
                if (ay > slop) {
                    no = true;
                }
            }
            return false;
        }

        /**
         * Moves the row with the finger and runs the action on release.
         * @param e the touch event
         * @return true while a swipe runs
         */
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_MOVE && sw) {
                float t = e.getX() - px;
                if (t > 0 && srun == null || t < 0 && erun == null) t = 0; // Messages (fork): side set to None
                row.setTranslationX(t);
                sv.setVisibility(t > 0 ? VISIBLE : INVISIBLE);
                ev.setVisibility(t < 0 ? VISIBLE : INVISIBLE);
                return true;
            }
            if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && sw) {
                float t = row.getTranslationX();
                sw = false;
                if (a == MotionEvent.ACTION_UP && t >= thr && srun != null) {
                    if (startGoes && Motion.on()) Motion.swipeAway(this, row, true, srun); // Messages (fork)
                    else {
                        rest();
                        srun.run();
                    }
                    return true;
                }
                if (a == MotionEvent.ACTION_UP && t <= -thr && erun != null) {
                    if (endGoes && Motion.on()) Motion.swipeAway(this, row, false, erun); // Messages (fork)
                    else {
                        rest();
                        erun.run();
                    }
                    return true;
                }
                rest();
                return true;
            }
            return sw;
        }

        /**
         * Springs the row back to its place.
         */
        private void rest() {
            float from = row.getTranslationX();
            tween(FAST, f -> {
                row.setTranslationX((float) (from * (1 - f)));
                if (f >= 1d) {
                    sv.setVisibility(INVISIBLE);
                    ev.setVisibility(INVISIBLE);
                }
            });
        }
    }

    /**
     * Builds a message bubble with a flat face and depth edges.
     * @param cx    any context
     * @param s     the message text
     * @param fill  the face fill
     * @param light the top and left edge
     * @param max   the widest the bubble may grow, in device pixels
     * @return the bubble
     */
    static TextView bubble(Context cx, CharSequence s, int fill, int light, int max) {
        return bubble(cx, s, fill, light, max, TEXT, 0);
    }

    /**
     * Builds a message bubble in the shape of the theme.
     * @param cx    any context
     * @param s     the message text
     * @param fill  the face fill
     * @param light the top and left edge
     * @param max   the widest the bubble may grow, in device pixels
     * @param tone  the text color
     * @param side  0 for no tail, 1 for a tail on the sent side, 2 for a tail on the received side
     * @return the bubble
     */
    static TextView bubble(Context cx, CharSequence s, int fill, int light, int max, int tone, int side) {
        TextView tv = text(cx, s, tone, false);
        size(tv, 16 * MSGS);
        int u = unit(cx);
        tv.setBackground(new Box(cx, fill, light, GROUND, false).corner(tail(side)));
        tv.setPadding(PADB * u, (PADB - 2) * u, PADB * u, (PADB - 2) * u);
        tv.setMaxWidth(max);
        if (You.on) {
            tv.setPadding(You.dp(cx, 16), You.dp(cx, 12), You.dp(cx, 16), You.dp(cx, 12));
            tv.setMaxWidth(You.bubbleMax(cx));
        }
        return tv;
    }

    /**
     * Gives the four corner radii of a bubble, w/ the tail corner kept square.
     * @param side 0 for no tail, 1 for the sent side, 2 for the received side
     * @return the radii in style pixels, or null when the theme draws square corners
     */
    private static int[] tail(int side) {
        if (RAD <= 0) return null;
        if (You.on) return new int[]{RAD, RAD, RAD, RAD};
        if (side == 1) return new int[]{RAD, RAD, 0, RAD};
        if (side == 2) return new int[]{RAD, RAD, RAD, 0};
        return new int[]{RAD, RAD, RAD, RAD};
    }

    /**
     * Draws copies of one 8x8 mark side by side, each copy over a clear patch of ground, so
     * later copies overlap earlier ones.
     * @param cx     any context
     * @param glyph  the mark name
     * @param count  the copies
     * @param pitch  the step between copies, in cells
     * @param color  the mark color
     * @param ground the ground under the row
     * @param scale  style pixels per cell
     * @return the view, sized to the marks
     */
    static View marks(Context cx, String glyph, int count, int pitch, int color, int ground, int scale) {
        int[] m = Glyphs.get(glyph);
        int c = unit(cx) * scale;
        View v = new View(cx) {
            private final Paint pt = new Paint();

            /**
             * Draws the copies of the mark.
             * @param cv the canvas
             */
            @Override
            protected void onDraw(Canvas cv) {
                for (int k = 0; k < count; k++) {
                    int x = k * pitch * c;
                    if (k > 0) {
                        pt.setColor(ground);
                        cv.drawRect(x, 0, x + 8 * c, 8 * c, pt);
                    }
                    pt.setColor(color);
                    for (int r = 0; r < 8; r++) {
                        for (int q = 0; q < 8; q++) {
                            if ((m[2 * r] & (0x8000 >>> (2 * q))) != 0) {
                                cv.drawRect(x + q * c, r * c, x + (q + 1) * c, (r + 1) * c, pt);
                            }
                        }
                    }
                }
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams((8 + pitch * (count - 1)) * c, 8 * c));
        return v;
    }

    /**
     * Builds a one line loader: a row of cells where one lit cell steps along at 12 fps,
     * one step every 4 frames.
     * @param cx   any context
     * @param n    the cells
     * @param lit  the lit cell color
     * @param rest the other cell color
     * @return the view, sized to the cells
     */
    static View loader(Context cx, int n, int lit, int rest) {
        if (You.on) return You.spinner(cx);
        int u = unit(cx);
        View v = new View(cx) {
            private final Paint pt = new Paint();

            /**
             * Lights one cell and schedules the next frame while the view shows.
             * @param cv the canvas
             */
            @Override
            protected void onDraw(Canvas cv) {
                int on = (int) (SystemClock.uptimeMillis() / (FRAME * 4) % n);
                for (int k = 0; k < n; k++) {
                    pt.setColor(k == on ? lit : rest);
                    cv.drawRect(k * 14 * u, 0, k * 14 * u + 8 * u, 8 * u, pt);
                }
                if (isShown()) postInvalidateDelayed(FRAME);
            }
        };
        v.setLayoutParams(new LinearLayout.LayoutParams((14 * n - 6) * u, 8 * u));
        return v;
    }

    /**
     * Builds a text field on a raised face with a 2 style pixel caret.
     * @param cx   any context
     * @param hint the hint shown while empty
     * @return the field, at least 44 style pixels tall
     */
    static EditText field(Context cx, String hint) {
        return field(new EditText(cx), hint);
    }

    /**
     * Styles a given text field like {@link #field(Context, String)}.
     * @param ed   the field to style
     * @param hint the hint shown while empty
     * @return the field, at least 44 style pixels tall
     */
    static EditText field(EditText ed, String hint) {
        Context cx = ed.getContext();
        int u = unit(cx);
        ed.setHint(hint);
        ed.setDefaultFocusHighlightEnabled(false);
        ed.setBackgroundTintList(null);
        ColorDrawable cr = new ColorDrawable(TEXT) {
            /**
             * Makes the cursor 2 style pixels wide.
             * @return the width in device pixels
             */
            @Override
            public int getIntrinsicWidth() {
                return 2 * u;
            }
        };
        ed.setTextCursorDrawable(cr);
        ed.setHintTextColor(DIM);
        ed.setTextColor(TEXT);
        ed.setTypeface(font(false));
        ed.setIncludeFontPadding(false);
        size(ed, 16);
        ed.setMinHeight(44 * u);
        ed.setBackground(new Box(cx, RAISED, BORDER, GROUND, false));
        ed.setPadding(10 * u, 10 * u, 10 * u, 10 * u);
        if (You.on) You.field(ed);
        return ed;
    }

    /**
     * Builds a fold: a link control with a chevron that shows and hides a body.
     * The chevron changes with the scan band.
     * @param cx    any context
     * @param label the fold label
     * @param body  the body, hidden at first
     * @return a column with the control and the body
     */
    static LinearLayout fold(Context cx, String label, View body) {
        Press b = link(cx, label, () -> { });
        b.glyph(new Glyph(cx, "chevron", LINK, 1), LINK, TEXT);
        b.setCompoundDrawablesRelative(null, null, (Drawable) b.getTag(GTAG), null);
        b.setCompoundDrawablePadding(4 * unit(cx));
        body.setVisibility(View.GONE);
        b.setOnClickListener(v -> {
            boolean open = body.getVisibility() != View.VISIBLE;
            body.setVisibility(open ? View.VISIBLE : View.GONE);
            swap(b, open ? "chevron-down" : "chevron");
            b.setStateDescription(open ? "Open" : "Closed");
        });
        b.setStateDescription("Closed");
        LinearLayout cl = column(cx, b, body);
        cl.setGravity(Gravity.CENTER_HORIZONTAL);
        return cl;
    }

    /**
     * Builds a code block in the mono face on a raised face. The text is selectable.
     * @param cx   any context
     * @param code the code lines
     * @return the block
     */
    static TextView code(Context cx, String code) {
        TextView tv = text(cx, code, TEXT, false);
        tv.setTypeface(mono);
        tv.setTextIsSelectable(true);
        int u = unit(cx);
        tv.setBackground(new Box(cx, RAISED, DIVIDER, GROUND, false));
        tv.setPadding(12 * u, 8 * u, 12 * u, 8 * u);
        return tv;
    }

    /**
     * Shows a notice at the top right of a frame, w/ an 8 second timer on a notice w/ an action.
     * @param host      the frame that holds notices, emptied first
     * @param s         the notice text, shown in full
     * @param action    the action label, such as Undo, or null
     * @param go        the action, or null
     * @param closeName the close tooltip
     */
    static void notice(FrameLayout host, CharSequence s, String action, Runnable go, String closeName) {
        notice(host, s, action, go, closeName, 8000);
    }

    /**
     * Shows a notice at the top right of a frame on a solid raised face.
     * A notice w/ an action closes after {@code ms}, and the timer stops while a finger is on it. A notice w/o an action stays until its close control runs.
     * @param host      the frame that holds notices, emptied first
     * @param s         the notice text, shown in full
     * @param action    the action label, such as Undo, or null
     * @param go        the action, or null
     * @param closeName the close tooltip
     * @param ms        the time a notice w/ an action stays, in ms
     */
    static void notice(FrameLayout host, CharSequence s, String action, Runnable go, String closeName, long ms) {
        Context cx = host.getContext();
        int u = unit(cx);
        host.removeAllViews();
        Runnable[] tm = new Runnable[1];
        LinearLayout nb = new LinearLayout(cx) {
            /**
             * Stops the close timer while a finger is on the notice, then starts it again.
             * @param ev the touch event
             * @return true when a child / the notice took the event
             */
            @Override
            public boolean dispatchTouchEvent(MotionEvent ev) {
                int a4 = ev.getActionMasked();
                if (tm[0] != null && a4 == MotionEvent.ACTION_DOWN) removeCallbacks(tm[0]);
                if (tm[0] != null && (a4 == MotionEvent.ACTION_UP || a4 == MotionEvent.ACTION_CANCEL)) {
                    removeCallbacks(tm[0]);
                    postDelayed(tm[0], ms);
                }
                return super.dispatchTouchEvent(ev);
            }
        };
        nb.setGravity(Gravity.CENTER_VERTICAL);
        Box bx = new Box(cx, RAISED, BORDER, GROUND, true);
        nb.setBackground(bx);
        nb.setPadding(12 * u, 4 * u, 4 * u + bx.depth(), 4 * u + bx.depth());
        TextView tx = text(cx, s, TEXT, false);
        tx.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        tx.setTextIsSelectable(true);
        nb.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));
        Runnable shut = () -> Motion.snackOut(host, nb); // Messages (fork): fades out in the Material You look
        if (action != null) {
            nb.addView(link(cx, action, () -> {
                shut.run();
                go.run();
            }));
            tm[0] = shut;
            nb.postDelayed(shut, ms);
        }
        else nb.addView(copy(cx, s));
        nb.addView(iconButton(cx, "close", closeName, 0, DIM, shut));
        host.addView(nb, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.END));
        You.snack(host, nb, tx);
        Motion.snackIn(nb); // Messages (fork)
    }

    /**
     * Builds a row of underline tabs that scrolls sideways, w/ a divider under it.
     * @param cx   any context
     * @param ls   the tab labels
     * @param sel  the picked index
     * @param pick runs with the index of a tapped tab
     * @param hold runs with the index of a long-pressed tab and returns true when it took the press, or null
     * @return the bar, for {@link #retab}
     */
    static LinearLayout tabs(Context cx, String[] ls, int sel, IntConsumer pick, java.util.function.IntPredicate hold) {
        int u = unit(cx);
        LinearLayout rw = across(cx);
        rw.setPadding(8 * u, 0, 8 * u, 0);
        TextView[] pk = new TextView[1];
        for (int k = 0; k < ls.length; k++) {
            final int ix = k;
            boolean on = k == sel;
            TextView tv = text(cx, ls[k], on ? TEXT : DIM, on);
            tv.setFontFeatureSettings("tnum");
            tv.setSingleLine(true);
            tv.setGravity(Gravity.CENTER);
            tv.setMinHeight(44 * u);
            tv.setMinWidth(24 * u);
            tv.setPadding(8 * u, 0, 8 * u, 0);
            tv.setTextColor(new android.content.res.ColorStateList(new int[][]{
                    {android.R.attr.state_pressed}, {}}, new int[]{LINK, on ? TEXT : DIM}));
            if (on) {
                android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(
                        new Drawable[]{new ColorDrawable(PRIMARY)});
                ld.setLayerGravity(0, Gravity.BOTTOM | Gravity.FILL_HORIZONTAL);
                ld.setLayerHeight(0, 4 * u);
                tv.setBackground(ld);
                tv.setSelected(true);
                tv.setStateDescription("Chosen");
                pk[0] = tv;
            }
            if (You.on) You.tab(tv, on);
            tv.setOnClickListener(v -> pick.accept(ix));
            if (hold != null) tv.setOnLongClickListener(v -> hold.test(ix));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginEnd(k == ls.length - 1 ? 0 : (You.on ? 8 : 4) * u);
            rw.addView(tv, lp);
        }
        HorizontalScrollView hs = new HorizontalScrollView(cx);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(rw);
        if (pk[0] != null) {
            TextView tv = pk[0];
            tv.post(() -> tv.requestRectangleOnScreen(new Rect(0, 0, tv.getWidth(), tv.getHeight()), true));
        }
        if (You.on) {
            rw.setPadding(16 * u, 4 * u, 16 * u, 8 * u);
            return column(cx, hs);
        }
        return column(cx, hs, divider(cx));
    }

    /**
     * Sets new labels on a tab bar from {@link #tabs}, w/ the scroll spot kept.
     * @param bar the bar
     * @param ls  the labels, a label per tab
     * @return false when the tab count differs, so you must build a new bar
     */
    static boolean retab(LinearLayout bar, String[] ls) {
        LinearLayout rw = (LinearLayout) ((HorizontalScrollView) bar.getChildAt(0)).getChildAt(0);
        if (rw.getChildCount() != ls.length) return false;
        for (int k = 0; k < ls.length; k++) ((TextView) rw.getChildAt(k)).setText(ls[k]);
        return true;
    }

    /**
     * Builds a menu: a raised face with a hard shadow and one text item per line.
     * @param cx    any context
     * @param items the item labels
     * @param pick  runs with the index of the item tapped
     * @return the menu
     */
    static LinearLayout menu(Context cx, String[] items, IntConsumer pick) {
        int u = unit(cx);
        LinearLayout mn = column(cx);
        Box bx = new Box(cx, RAISED, BORDER, GROUND, true);
        mn.setBackground(bx);
        mn.setPadding(0, 4 * u, bx.depth(), 4 * u + bx.depth());
        for (int k = 0; k < items.length; k++) {
            final int ix = k;
            Press it = new Press(cx);
            it.setText(items[k]);
            it.setTypeface(font(false));
            it.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            it.setTextColor(new android.content.res.ColorStateList(new int[][]{
                    {android.R.attr.state_pressed}, {}}, new int[]{LINK, TEXT}));
            it.setMinHeight(40 * u);
            it.setPadding(16 * u, 0, 24 * u, 0);
            it.setOnClickListener(v -> pick.accept(ix));
            mn.addView(it, new LinearLayout.LayoutParams(-1, -2));
        }
        if (You.on) You.menu(mn);
        return mn;
    }

    /**
     * Shows a dialog with a title, a body and one button per choice. The content scrolls on
     * short screens.
     * @param cx    the activity context
     * @param title the dialog title
     * @param body  the caller content
     * @param ops   the button labels
     * @param done  runs with the button index and returns true to close the dialog
     * @return the open dialog
     */
    static Dialog panel(Context cx, String title, View body, String[] ops, java.util.function.IntPredicate done) {
        int u = unit(cx);
        Dialog d = new Dialog(cx);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setTitle(title);
        LinearLayout bx = column(cx);
        Box bg = new Box(cx, RAISED, BORDER, GROUND, true);
        bx.setBackground(bg);
        bx.setPadding(16 * u, 12 * u, 16 * u + bg.depth(), 12 * u + bg.depth());
        TextView tt = text(cx, title, TEXT, true);
        tt.setAccessibilityHeading(true);
        tt.setPadding(0, 0, 0, 8 * u);
        if (You.on) You.panel(bx, tt);
        bx.addView(tt);
        if (You.on) You.dialogFields(body); // Messages (fork): visible text boxes in dialogs
        bx.addView(body);
        LinearLayout acts = across(cx);
        acts.setGravity(Gravity.END);
        for (int n = 0; n < ops.length; n++) {
            final int ix = n;
            acts.addView(link(cx, ops[n], () -> {
                if (done.test(ix)) d.dismiss();
            }));
        }
        if (ops.length > 0) {
            if (You.on) You.dialogButtons(acts); // Messages (fork): Material 3 spacing for the dialog buttons
            bx.addView(acts, new LinearLayout.LayoutParams(-1, -2));
        }
        d.setContentView(scroll(cx, bx));
        Window w = d.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setElevation(0);
        w.setDimAmount(.5f);
        w.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        int wd = cx.getResources().getDisplayMetrics().widthPixels;
        if (cx instanceof Activity) wd = ((Activity) cx).getWindowManager().getCurrentWindowMetrics().getBounds().width();
        w.setLayout(Math.min(wd - 24 * u, 400 * u), -2);
        d.show();
        return d;
    }

    /**
     * Shows a list of choices. The chosen one is bold.
     * @param cx    the activity context
     * @param title the list title
     * @param opt   the choices
     * @param sel   the chosen index, or -1
     * @param pick  runs with the new index
     */
    static void choose(Context cx, String title, String[] opt, int sel, IntConsumer pick) {
        if (You.on) {
            You.choose(cx, title, opt, sel, pick);
            return;
        }
        final Dialog[] dl = new Dialog[1];
        LinearLayout ls = menu(cx, opt, ix -> {
            dl[0].dismiss();
            pick.accept(ix);
        });
        ls.setBackground(null);
        ls.setPadding(0, 0, 0, 0);
        if (sel >= 0 && sel < opt.length) {
            TextView it = (TextView) ls.getChildAt(sel);
            it.setTypeface(font(true));
            it.setSelected(true);
            it.setStateDescription("Chosen");
        }
        dl[0] = panel(cx, title, ls, new String[0], n -> true);
    }

    /**
     * Runs a tween from 0 to 1 on the state change curve.
     * @param ms the length in milliseconds
     * @param f  runs with each eased fraction
     * @return the running animator
     */
    static ValueAnimator tween(long ms, DoubleConsumer f) {
        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(ms);
        va.setInterpolator(EASE);
        va.addUpdateListener(a -> f.accept((float) a.getAnimatedValue()));
        va.start();
        return va;
    }

    /**
     * A scroll view with a pull gesture at the top. A pull past 64 style pixels runs the
     * refresh action. A row of 8 cells shows the pull and the busy state.
     */
    public static final class Pull extends ScrollView {
        private static final int RACT = 0x7f0f0001;
        private final Runnable ref;
        private final String act;
        private final String bus;
        private final Paint ink = new Paint();
        private final int slop;
        private final int limit;
        private float downX;
        private float downY;
        private float pullPx;
        private boolean top;
        private boolean drag;
        private boolean multi;
        private boolean noPull;
        private boolean busy;

        /**
         * Creates a pull view with caller labels.
         * @param context the view context
         * @param action  the accessible refresh action name
         * @param busy    the accessible busy label
         * @param refresh the refresh action
         */
        public Pull(Context context, String action, String busy, Runnable refresh) {
            super(context);
            this.ref = refresh;
            this.act = action;
            this.bus = busy;
            this.slop = ViewConfiguration.get(context).getScaledTouchSlop();
            this.limit = px(context, 64);
            this.ink.setAntiAlias(false);
            setOverScrollMode(You.on ? OVER_SCROLL_ALWAYS : OVER_SCROLL_NEVER);
            setVerticalScrollBarEnabled(false);
            setWillNotDraw(false);
            setContentDescription(act);
        }

        /**
         * Sets the busy state and the accessible label.
         * @param busy true while refresh work runs
         */
        public void state(boolean busy) {
            this.busy = busy;
            this.drag = false;
            this.pullPx = 0;
            setContentDescription(busy ? bus : act);
            invalidate();
            if (busy) postInvalidateDelayed(FRAME);
        }

        /**
         * Takes over the touch stream while a pull runs.
         * @param ev the touch event
         * @return true when a pull is in progress
         */
        @Override
        public boolean onInterceptTouchEvent(MotionEvent ev) {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) press(ev);
            if (a == MotionEvent.ACTION_POINTER_DOWN) {
                multi = true;
                noPull = true;
                drag = false;
                pullPx = 0;
            }
            if (a == MotionEvent.ACTION_MOVE) {
                if (drag) {
                    pullPx = Math.max(0, ev.getY() - downY);
                    invalidate();
                    return true;
                }
                if (pulling(ev)) return true;
            }
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                if (!drag) pullPx = 0;
                top = false;
                multi = false;
                noPull = false;
            }
            return super.onInterceptTouchEvent(ev);
        }

        /**
         * Tracks the pull, and runs the refresh when it ends past the limit.
         * @param ev the touch event
         * @return true when the event was part of a pull
         */
        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) press(ev);
            if (a == MotionEvent.ACTION_POINTER_DOWN) {
                multi = true;
                noPull = true;
                drag = false;
                pullPx = 0;
                invalidate();
                return super.onTouchEvent(ev);
            }
            if (a == MotionEvent.ACTION_MOVE) {
                if (drag) {
                    pullPx = Math.max(0, ev.getY() - downY);
                    invalidate();
                    return true;
                }
                if (pulling(ev)) return true;
            }
            if (a == MotionEvent.ACTION_UP && drag) {
                boolean fire = pullPx >= limit && !busy;
                drag = false;
                pullPx = 0;
                top = false;
                invalidate();
                if (fire) start();
                return true;
            }
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                drag = false;
                pullPx = 0;
                top = false;
                multi = false;
                noPull = false;
                invalidate();
            }
            return super.onTouchEvent(ev);
        }

        /**
         * Resets the pull state for a new touch.
         * @param ev the down event
         */
        private void press(MotionEvent ev) {
            downX = ev.getX();
            downY = ev.getY();
            top = !canScrollVertically(-1);
            drag = false;
            multi = false;
            noPull = false;
            pullPx = 0;
        }

        /**
         * Starts a pull when the finger moves down from the top.
         * @param ev the move event
         * @return true when a pull started
         */
        private boolean pulling(MotionEvent ev) {
            if (busy || !top || multi || noPull || ev.getPointerCount() != 1) return false;
            float dx = ev.getX() - downX, dy = ev.getY() - downY;
            if (dy > slop && dy > Math.abs(dx)) {
                drag = true;
                pullPx = dy;
                invalidate();
                return true;
            }
            if (Math.abs(dx) > slop && Math.abs(dx) >= Math.abs(dy)) noPull = true;
            if (dy < -slop) noPull = true;
            return false;
        }

        /**
         * Runs the refresh on Ctrl+R.
         * @param ev the key event
         * @return true when the event was handled
         */
        @Override
        public boolean dispatchKeyEvent(KeyEvent ev) {
            if (ev.getAction() == KeyEvent.ACTION_UP && ev.getKeyCode() == KeyEvent.KEYCODE_R && ev.isCtrlPressed()) {
                start();
                return true;
            }
            return super.dispatchKeyEvent(ev);
        }

        /**
         * Adds the refresh action while not busy.
         * @param in the node info
         */
        @Override
        public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo in) {
            super.onInitializeAccessibilityNodeInfo(in);
            if (!busy) in.addAction(new AccessibilityNodeInfo.AccessibilityAction(RACT, act));
        }

        /**
         * Runs the refresh for the accessibility action.
         * @param a    the action id
         * @param args the action arguments
         * @return true when the action was handled
         */
        @Override
        public boolean performAccessibilityAction(int a, android.os.Bundle args) {
            if (a == RACT && !busy) {
                start();
                return true;
            }
            return super.performAccessibilityAction(a, args);
        }

        /**
         * Draws the 8 cell row for the pull or the busy state.
         * @param c the canvas
         */
        @Override
        protected void dispatchDraw(Canvas c) {
            super.dispatchDraw(c);
            if (You.on) {
                if (!busy && pullPx <= 0) return;
                You.pull(c, this, busy, Math.min(1f, pullPx / Math.max(1f, limit)), getScrollY());
                if (busy && isAttachedToWindow() && isShown()) postInvalidateOnAnimation();
                return;
            }
            int u = unit(getContext());
            int cl = 4 * u, gap = 2 * u;
            int left = (getWidth() - (8 * cl + 7 * gap)) / 2;
            int y = getScrollY() + 8 * u;
            int lit = busy ? (int) (SystemClock.uptimeMillis() / FRAME % 8)
                    : Math.min(8, (int) (pullPx / Math.max(1, limit / 8f)));
            if (!busy && lit == 0) return;
            for (int n = 0; n < 8; n++) {
                boolean on = busy ? n == lit : n < lit;
                ink.setColor(on ? TEXT : DIVIDER);
                c.drawRect(left + n * (cl + gap), y, left + n * (cl + gap) + cl, y + cl, ink);
            }
            if (busy && isAttachedToWindow() && isShown()) postInvalidateDelayed(FRAME);
        }

        /**
         * Runs the refresh action and shows the busy state.
         */
        private void start() {
            if (busy) return;
            busy = true;
            pullPx = 0;
            setContentDescription(bus);
            invalidate();
            postInvalidateDelayed(FRAME);
            ref.run();
        }
    }

    /**
     * Fits a view into a parent with match width and wrap height.
     * @return new layout params
     */
    static ViewGroup.LayoutParams wide() {
        return new LinearLayout.LayoutParams(-1, -2);
    }
}
