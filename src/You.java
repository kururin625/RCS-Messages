// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kururin
package dev.oddbyte.jivingjibe;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.WindowInsetsController;

/**
 * Messages (fork) look: Material You. Reads the system's dynamic colors (Android 12+), maps them onto the
 * UiHelper palette, and holds the extra Material 3 roles the view kit doesn't have. Android 11 gets a fixed
 * blue scheme. Kept in its own file so upstream merges stay small.
 */
final class You {
    /** True while the Material You theme is loaded. */
    static boolean on;
    /** Material 3 roles that UiHelper has no slot for. */
    static int SURF, SURF_LOW, SURF_HIGH, SURF_TOP, PRI_C, ON_PRI_C, SEC_C, ON_SEC_C, ON_PRI, OUT_V, SURF_LOWEST;
    /** Text color on sent RCS and sent SMS/MMS bubbles. */
    static int RCS_INK, SMS_INK;
    /** Settings-style pages: the page color and the grouped row container color. */
    static int PAGE, CARD;
    private static Context app;

    private You() {
    }

    /**
     * Keeps the app context so the palette can read the system colors.
     * @param cx any context
     */
    static void init(Context cx) {
        app = cx.getApplicationContext();
    }

    /**
     * Loads the Material You palette into UiHelper and the extra roles.
     * @param dk true for the dark half
     */
    static void load(boolean dk) {
        on = true;
        dark = dk;
        int[] c = Build.VERSION.SDK_INT >= 34 && app != null ? roles(dk)
                : Build.VERSION.SDK_INT >= 31 && app != null ? tones(dk) : fixed(dk);
        int pri = c[0], onPri = c[1], priC = c[2], onPriC = c[3], secC = c[4], onSecC = c[5], surf = c[6],
                surfLow = c[7], surfC = c[8], surfHigh = c[9], surfTop = c[10], onSurf = c[11], onSurfV = c[12],
                out = c[13], outV = c[14], err = c[15], sec = c[16];
        black = dk && app != null && app.getSharedPreferences(Cid.PRF, 0).getInt("thm", -1) == 2;
        if (black) {
            surf = 0xff000000;
            surfLow = 0xff000000;
            surfC = 0xff000000;
            surfHigh = mix(surfHigh, 0xff000000, .35f);
            surfTop = mix(surfTop, 0xff000000, .3f);
        }
        SURF_LOWEST = black ? 0xff000000 : dk ? mix(surf, 0xff000000, .35f) : 0xffffffff;
        // dark: a near-black page w/ clearly lifted groups, like the system's own settings
        PAGE = black ? 0xff000000 : dk ? surf : surfC;
        CARD = black ? mix(surfHigh, 0xff000000, .2f) : dk ? surfHigh : surf;
        SURF = surf;
        SURF_LOW = surfLow;
        SURF_HIGH = surfHigh;
        SURF_TOP = surfTop;
        PRI_C = priC;
        ON_PRI_C = onPriC;
        SEC_C = secC;
        ON_SEC_C = onSecC;
        ON_PRI = onPri;
        OUT_V = outV;
        UiHelper.DEEP = surfC;
        UiHelper.GROUND = surf;
        UiHelper.RAISED = surfHigh;
        UiHelper.TEXT = onSurf;
        UiHelper.DIM = onSurfV;
        UiHelper.DIVIDER = outV;
        UiHelper.BORDER = out;
        UiHelper.LINK = pri;
        UiHelper.PRIMARY = pri;
        UiHelper.WARNING = dk ? onSurfV : 0xff7a5900;
        UiHelper.ERROR = err;
        UiHelper.SUCCESS = dk ? 0xff81c995 : 0xff137333;
        UiHelper.INFO = pri;
        // sent RCS: the strong primary color (dark blue in light mode, a deep blue container in dark mode);
        // sent SMS/MMS: a pale tint, so a fallback to text is obvious at a glance
        int rcsB = dk ? priC : pri, smsB = dk ? mix(pri, priC, .25f) : priC;
        RCS_INK = dk ? onPriC : onPri;
        SMS_INK = dk ? onPri : onPriC;
        UiHelper.MINE = rcsB;
        UiHelper.MINL = rcsB;
        UiHelper.MSMS = smsB;
        UiHelper.MSML = smsB;
        UiHelper.THEM = surfHigh;
        UiHelper.THML = surfHigh;
        UiHelper.THMT = onSurf;
        UiHelper.RAD = 24;
        UiHelper.EDG = false;
        UiHelper.PADB = 14;
        UiHelper.ROWH = 72;
        UiHelper.ROWP = 12;
        UiHelper.VEC = true;
    }

    /**
     * Reads the Android 14+ Material 3 role colors.
     * @param dk true for dark
     * @return the roles in {@link #load} order
     */
    private static int[] roles(boolean dk) {
        int[] l = {android.R.color.system_primary_light, android.R.color.system_on_primary_light,
                android.R.color.system_primary_container_light, android.R.color.system_on_primary_container_light,
                android.R.color.system_secondary_container_light, android.R.color.system_on_secondary_container_light,
                android.R.color.system_surface_light, android.R.color.system_surface_container_low_light,
                android.R.color.system_surface_container_light, android.R.color.system_surface_container_high_light,
                android.R.color.system_surface_container_highest_light, android.R.color.system_on_surface_light,
                android.R.color.system_on_surface_variant_light, android.R.color.system_outline_light,
                android.R.color.system_outline_variant_light, android.R.color.system_error_light,
                android.R.color.system_secondary_light};
        int[] d = {android.R.color.system_primary_dark, android.R.color.system_on_primary_dark,
                android.R.color.system_primary_container_dark, android.R.color.system_on_primary_container_dark,
                android.R.color.system_secondary_container_dark, android.R.color.system_on_secondary_container_dark,
                android.R.color.system_surface_dark, android.R.color.system_surface_container_low_dark,
                android.R.color.system_surface_container_dark, android.R.color.system_surface_container_high_dark,
                android.R.color.system_surface_container_highest_dark, android.R.color.system_on_surface_dark,
                android.R.color.system_on_surface_variant_dark, android.R.color.system_outline_dark,
                android.R.color.system_outline_variant_dark, android.R.color.system_error_dark,
                android.R.color.system_secondary_dark};
        int[] ids = dk ? d : l, out = new int[ids.length];
        for (int k = 0; k < ids.length; k++) out[k] = app.getColor(ids[k]);
        return out;
    }

    /**
     * Builds the roles from the Android 12 and 13 tonal palettes, the way Material 3 maps them.
     * @param dk true for dark
     * @return the roles in {@link #load} order
     */
    private static int[] tones(boolean dk) {
        if (!dk) {
            return new int[]{t(android.R.color.system_accent1_600), t(android.R.color.system_accent1_0),
                    t(android.R.color.system_accent1_100), t(android.R.color.system_accent1_900),
                    t(android.R.color.system_accent2_100), t(android.R.color.system_accent2_900),
                    t(android.R.color.system_neutral1_10), t(android.R.color.system_neutral1_50),
                    mix(t(android.R.color.system_neutral1_50), t(android.R.color.system_neutral1_100), .4f),
                    mix(t(android.R.color.system_neutral1_50), t(android.R.color.system_neutral1_100), .7f),
                    t(android.R.color.system_neutral1_100), t(android.R.color.system_neutral1_900),
                    t(android.R.color.system_neutral2_700), t(android.R.color.system_neutral2_500),
                    t(android.R.color.system_neutral2_200), 0xffba1a1a, t(android.R.color.system_accent2_600)};
        }
        return new int[]{t(android.R.color.system_accent1_200), t(android.R.color.system_accent1_800),
                t(android.R.color.system_accent1_700), t(android.R.color.system_accent1_100),
                t(android.R.color.system_accent2_700), t(android.R.color.system_accent2_100),
                t(android.R.color.system_neutral1_900), t(android.R.color.system_neutral1_900),
                mix(t(android.R.color.system_neutral1_900), t(android.R.color.system_neutral1_800), .5f),
                t(android.R.color.system_neutral1_800),
                mix(t(android.R.color.system_neutral1_800), t(android.R.color.system_neutral1_700), .5f),
                t(android.R.color.system_neutral1_100), t(android.R.color.system_neutral2_200),
                t(android.R.color.system_neutral2_400), t(android.R.color.system_neutral2_700), 0xffffb4ab,
                t(android.R.color.system_accent2_200)};
    }

    /**
     * A fixed blue Material 3 scheme for Android 11, which has no dynamic colors.
     * @param dk true for dark
     * @return the roles in {@link #load} order
     */
    private static int[] fixed(boolean dk) {
        return dk ? new int[]{0xffaac7ff, 0xff0a305f, 0xff284777, 0xffd6e3ff, 0xff3e4759, 0xffdae2f9, 0xff111318,
                0xff191c20, 0xff1d2024, 0xff282a2f, 0xff33353a, 0xffe2e2e9, 0xffc4c6d0, 0xff8e9099, 0xff44474e,
                0xffffb4ab, 0xffbec6dc}
                : new int[]{0xff415f91, 0xffffffff, 0xffd6e3ff, 0xff001b3e, 0xffdae2f9, 0xff131c2b, 0xfff9f9ff,
                0xfff3f3fa, 0xffededf4, 0xffe7e8ee, 0xffe2e2e9, 0xff191c20, 0xff44474e, 0xff74777f, 0xffc4c6d0,
                0xffba1a1a, 0xff565f71};
    }

    private static int t(int id) {
        return app.getColor(id);
    }

    /**
     * Blends two colors.
     * @param a the first color
     * @param b the second color
     * @param f how much of b, 0 to 1
     * @return the blend
     */
    static int mix(int a, int b, float f) {
        return Color.rgb(Math.round(Color.red(a) + (Color.red(b) - Color.red(a)) * f),
                Math.round(Color.green(a) + (Color.green(b) - Color.green(a)) * f),
                Math.round(Color.blue(a) + (Color.blue(b) - Color.blue(a)) * f));
    }

    /**
     * The app theme the user picked: -1 follow the system (the default), 0 light, 1 dark, 2 pitch black.
     * @param cx any context
     * @return the choice
     */
    static int mode(Context cx) {
        return cx.getSharedPreferences(Cid.PRF, 0).getInt("thm", -1);
    }

    /**
     * Stores the app theme and switches the app's night mode (Android 12+ keeps it per app, so dialogs,
     * notifications and the splash follow too); the activity redraws in the new colors.
     * @param ac the activity
     * @param k  -1 follow the system, 0 light, 1 dark, 2 pitch black
     */
    static void mode(Activity ac, int k) {
        if (k == mode(ac)) return;
        Motion.beforeThemeChange(ac); // Messages (fork): a picture of the old look, faded out after the redraw
        ac.getSharedPreferences(Cid.PRF, 0).edit().putInt("thm", k).putBoolean("black", k == 2).apply();
        if (Build.VERSION.SDK_INT >= 31) {
            ac.getSystemService(android.app.UiModeManager.class).setApplicationNightMode(
                    k < 0 ? android.app.UiModeManager.MODE_NIGHT_AUTO
                            : k == 0 ? android.app.UiModeManager.MODE_NIGHT_NO : android.app.UiModeManager.MODE_NIGHT_YES);
        }
        ac.recreate();
    }

    /**
     * Tells if the app draws dark: the picked theme, else the system (Android 11 has no per-app night mode,
     * so the choice is applied here).
     * @param cx any context
     * @return true for dark
     */
    static boolean dark(Context cx) {
        int k = mode(cx);
        if (k == 0) return false;
        if (k > 0) return true;
        return Theme.dark(cx);
    }

    /**
     * Formats a phone number for display: North American numbers as +1 (321) 555-7890, others in the
     * phone's international format.
     * @param n the number
     * @return the formatted number, or n unchanged when it isn't a phone number
     */
    static String phone(String n) {
        if (n == null) return null;
        if (on) {
            // national format, w/ the country code only for another country; the system formatter gives up on
            // some North American numbers (e.g. 555 exchanges), so those get the (650) 555-0142 shape here
            String f = Contacts.fmt(n);
            String fd = f == null ? "" : f.replaceAll("[^0-9]", "");
            if (f != null && f.startsWith("+1") && fd.length() == 11 && nanp()) {
                return "(" + fd.substring(1, 4) + ") " + fd.substring(4, 7) + "-" + fd.substring(7);
            }
            return f;
        }
        String d = n.replaceAll("[^0-9+]", "");
        String dg = d.replace("+", "");
        if (!d.matches("\\+?[0-9]{7,15}")) return n;
        if (dg.length() == 11 && dg.startsWith("1") && (d.startsWith("+") || d.length() == 11)) {
            return "+1 (" + dg.substring(1, 4) + ") " + dg.substring(4, 7) + "-" + dg.substring(7);
        }
        if (dg.length() == 10 && !d.startsWith("+")) {
            return "+1 (" + dg.substring(0, 3) + ") " + dg.substring(3, 6) + "-" + dg.substring(6);
        }
        if (d.startsWith("+")) {
            String f = android.telephony.PhoneNumberUtils.formatNumber(d, "US");
            return f == null ? n : f;
        }
        return n;
    }

    /** True when the phone's country uses North American (+1) numbers. */
    private static boolean nanp() {
        String c = java.util.Locale.getDefault().getCountry();
        return java.util.Arrays.asList("US", "CA", "PR", "VI", "GU", "AS", "MP", "DO", "JM", "TT", "BS", "BB", "BM", "KY",
                "AG", "AI", "DM", "GD", "KN", "LC", "MS", "SX", "TC", "VC", "VG").contains(c);
    }

    /**
     * Sets dark status and navigation bar icons on a light theme.
     * @param ac the activity, after UiHelper.window
     * @param dk true for the dark half
     */
    static void bars(Activity ac, boolean dk) {
        if (!on) return;
        ac.getWindow().setNavigationBarColor(UiHelper.DEEP);
        ac.getWindow().setStatusBarColor(UiHelper.DEEP);
        WindowInsetsController wc = ac.getWindow().getInsetsController();
        if (wc == null) return;
        int m = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
        wc.setSystemBarsAppearance(dk ? 0 : m, m);
    }

    /**
     * Turns an avatar fill into a soft tone of the same hue, like Material You avatars.
     * @param fill the fill the app picked for the contact
     * @return {container, on container}
     */
    static int[] avatar(int fill) {
        String sd = nextSeed;
        nextSeed = null;
        if (sd != null) return seedColors(sd);
        float[] h = new float[3];
        Color.colorToHSV(fill, h);
        return tone(h[0]);
    }

    /** Set right before UiHelper.avatar so the next fallback avatar takes its colors from this address. */
    static String nextSeed;

    /**
     * Fallback avatar colors from an address: a stable FNV-1a hash of the address w/o whitespace turned
     * into a hue by the golden angle, then fixed lightness / saturation per theme. No address gives the
     * primary container colors.
     * @param address the phone number / address, or null
     * @return {background, content}
     */
    static int[] seedColors(String address) {
        String sd = address == null ? "" : address.replaceAll("\\s+", "");
        if (sd.isEmpty()) return new int[]{PRI_C, ON_PRI_C};
        int h = 0x811c9dc5;
        for (int k = 0; k < sd.length(); k++) {
            h ^= sd.charAt(k);
            h *= 0x01000193;
        }
        float hue = (float) (((h & Integer.MAX_VALUE) * 137.508d) % 360d);
        return tone(hue);
    }

    private static int[] tone(float hue) {
        return dark ? new int[]{hsl(hue, .48f, .30f), hsl(hue, .70f, .88f)}
                : new int[]{hsl(hue, .58f, .82f), hsl(hue, .82f, .22f)};
    }

    /**
     * A notification avatar bitmap in the same colors: the first letter of a name, or the person icon for a
     * number.
     * @param cx      any context
     * @param name    the display name, or null
     * @param address the address, the color seed
     * @return the bitmap
     */
    static android.graphics.Bitmap avatarBitmap(Context cx, String name, String address) {
        boolean dk = dark(cx);
        boolean was = dark;
        dark = dk;
        int[] c = seedColors(address);
        dark = was;
        int n = dp(cx, 64);
        android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        pt.setColor(c[0]);
        cv.drawCircle(n / 2f, n / 2f, n / 2f, pt);
        pt.setColor(c[1]);
        String s = name == null ? "" : name.trim();
        if (!s.isEmpty() && Character.isLetter(s.codePointAt(0))) {
            pt.setTextSize(n * .45f);
            pt.setTextAlign(Paint.Align.CENTER);
            pt.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 500, false));
            Rect r = new Rect();
            String l = new String(Character.toChars(s.codePointAt(0))).toUpperCase(java.util.Locale.ROOT);
            pt.getTextBounds(l, 0, l.length(), r);
            cv.drawText(l, n / 2f, n / 2f + r.height() / 2f, pt);
        } else {
            Path p = Icons.get("person");
            if (p != null) {
                cv.save();
                cv.translate(n * .25f, n * .25f);
                cv.scale(n * .5f / 24f, n * .5f / 24f);
                cv.drawPath(p, pt);
                cv.restore();
            }
        }
        return bm;
    }

    /** HSL to an opaque color, for soft avatar fallback colors. */
    private static int hsl(float hue, float s, float l) {
        float c = (1f - Math.abs(2f * l - 1f)) * s, hp = hue / 60f, x = c * (1f - Math.abs(hp % 2f - 1f)), m = l - c / 2f;
        float[][] t = {{c, x, 0}, {x, c, 0}, {0, c, x}, {0, x, c}, {x, 0, c}, {c, 0, x}};
        float[] r = t[Math.max(0, Math.min(5, (int) hp))];
        return Color.rgb(Math.round((r[0] + m) * 255), Math.round((r[1] + m) * 255), Math.round((r[2] + m) * 255));
    }

    // ---------------------------------------------------------------- view builders (UiHelper delegates here)

    private static boolean dark;
    /** True for the pure black (#000000) dark mode, a setting separate from the standard dark mode. */
    static boolean black;

    /**
     * Places a dropdown menu like Material 3: under its anchor, right-aligned when the anchor sits on the
     * right (the overflow button), instead of the chat-row position.
     * @param lp the menu params, already set for a chat row
     * @param rw the anchor
     * @param fr the frame that holds the menu
     * @param dn the anchor bottom inside the frame
     */
    static void anchor(android.widget.FrameLayout.LayoutParams lp, android.view.View rw, android.view.View fr, int dn) {
        if (!on) return;
        int[] a = new int[2], b = new int[2];
        rw.getLocationInWindow(a);
        fr.getLocationInWindow(b);
        int cx = a[0] - b[0] + rw.getWidth() / 2;
        if (cx < fr.getWidth() / 2 || rw.getWidth() > fr.getWidth() / 2) return;
        int gap = b[0] + fr.getWidth() - fr.getPaddingRight() - (a[0] + rw.getWidth());
        lp.gravity = android.view.Gravity.TOP | android.view.Gravity.END;
        lp.setMarginStart(0);
        lp.setMarginEnd(Math.max(dp(fr.getContext(), 8), gap));
    }

    /**
     * Turns a notice into a Material 3 snackbar: bottom of the screen, inverse colors, rounded.
     * @param host the notice frame
     * @param nb   the notice
     * @param tx   its text
     */
    static void snack(android.widget.FrameLayout host, android.widget.LinearLayout nb, android.widget.TextView tx) {
        if (!on) return;
        Context cx = host.getContext();
        android.view.ViewGroup.LayoutParams hp = host.getLayoutParams();
        if (hp instanceof android.widget.FrameLayout.LayoutParams) {
            android.widget.FrameLayout.LayoutParams fp = (android.widget.FrameLayout.LayoutParams) hp;
            fp.width = -1;
            fp.gravity = android.view.Gravity.BOTTOM;
            fp.setMargins(dp(cx, 12), 0, dp(cx, 12), dp(cx, 88));
            host.setLayoutParams(fp);
        }
        ((android.widget.FrameLayout.LayoutParams) nb.getLayoutParams()).gravity = android.view.Gravity.BOTTOM;
        int bg = UiHelper.TEXT, fg = SURF, act = dark ? ON_PRI : PRI_C;
        nb.setBackground(round(cx, bg, 12));
        nb.setElevation(dp(cx, 6));
        nb.setPadding(dp(cx, 16), dp(cx, 4), dp(cx, 4), dp(cx, 4));
        nb.setMinimumHeight(dp(cx, 48));
        tx.setTextColor(fg);
        UiHelper.size(tx, 14);
        tx.setPadding(0, dp(cx, 10), 0, dp(cx, 10));
        for (int k = 0; k < nb.getChildCount(); k++) {
            android.view.View c = nb.getChildAt(k);
            if (!(c instanceof UiHelper.Press) || c == tx) continue;
            UiHelper.Press p = (UiHelper.Press) c;
            if (p.getText().length() > 0) {
                p.setTextColor(act);
                p.setTypeface(medium());
            } else {
                p.glyphColors(fg);
            }
        }
        // Messages (fork): Material's two-line snackbar. When the text and the buttons don't fit on one line,
        // the text goes on top and the buttons line up at the end of a second row.
        nb.post(() -> {
            if (tx.getLineCount() <= 1 || nb.getOrientation() == android.widget.LinearLayout.VERTICAL) return;
            java.util.List<android.view.View> buttons = new java.util.ArrayList<>();
            for (int k = 0; k < nb.getChildCount(); k++) if (nb.getChildAt(k) != tx) buttons.add(nb.getChildAt(k));
            if (buttons.isEmpty()) return;
            android.widget.LinearLayout buttonRow = new android.widget.LinearLayout(cx);
            buttonRow.setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
            for (android.view.View button : buttons) {
                nb.removeView(button);
                buttonRow.addView(button);
            }
            nb.setOrientation(android.widget.LinearLayout.VERTICAL);
            nb.setPadding(dp(cx, 16), dp(cx, 6), dp(cx, 8), dp(cx, 4));
            tx.setLayoutParams(new android.widget.LinearLayout.LayoutParams(-1, -2));
            nb.addView(buttonRow, new android.widget.LinearLayout.LayoutParams(-1, -2));
        });
    }

    static int dp(Context cx, float v) {
        return Math.round(v * cx.getResources().getDisplayMetrics().density);
    }

    /**
     * Material 3 type sizes: the text size in sp (so the phone's font size setting applies exactly like in
     * other apps) and the matching Material line height, w/o the pixel-font scaling of the upstream kit.
     * @param tv    the text view
     * @param units the size the kit asked for, read as sp
     */
    static void size(android.widget.TextView tv, float units) {
        android.util.DisplayMetrics dm = tv.getResources().getDisplayMetrics();
        tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, units);
        float lh = units <= 11 ? 16 : units <= 12 ? 16 : units <= 13 ? 18 : units <= 14 ? 20 : units <= 15 ? 20
                : units <= 16 ? 24 : units <= 17 ? 24 : units <= 19 ? 26 : units <= 22 ? 28 : units <= 24 ? 32
                : units <= 28 ? 36 : units * 1.25f;
        tv.setLineHeight(Math.round(android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, lh, dm)));
        tv.setPaintFlags(tv.getPaintFlags() | Paint.ANTI_ALIAS_FLAG);
    }

    /** The medium (500) weight of the regular face, for titles and labels. */
    static android.graphics.Typeface medium() {
        return android.graphics.Typeface.create(UiHelper.font(false), 500, false);
    }

    /**
     * A rounded fill.
     * @param fill the color
     * @param r    the radius in dp, applied to every corner
     */
    static android.graphics.drawable.GradientDrawable round(Context cx, int fill, float r) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(cx, r));
        return g;
    }

    /**
     * Wraps a background in a press ripple.
     * @param bg   the background, or null for a bare ripple
     * @param mask the ripple bounds when bg is null, or null for unbounded
     */
    static android.graphics.drawable.RippleDrawable ripple(Drawable bg, Drawable mask) {
        int t = UiHelper.TEXT;
        return new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(
                Color.argb(0x1f, Color.red(t), Color.green(t), Color.blue(t))), bg, mask);
    }

    /** Material 3 list row for the chat list: avatar, name over preview, time and an unread dot. */
    static android.widget.LinearLayout listRow(Context cx, android.view.View lead, String title, CharSequence preview,
            android.view.View mark, String time, int count, Runnable go, Runnable hold) {
        boolean hot = count > 0;
        android.widget.LinearLayout rw = UiHelper.across(cx);
        rw.setMinimumHeight(dp(cx, 64));
        rw.setPadding(dp(cx, 8), dp(cx, 8), dp(cx, 16), dp(cx, 8));
        rw.setBackground(ripple(round(cx, SURF, 100), round(cx, 0xffffffff, 100)));
        rw.addView(lead, new android.widget.LinearLayout.LayoutParams(dp(cx, 48), dp(cx, 48)));
        android.widget.LinearLayout tx = UiHelper.column(cx);
        tx.setPadding(dp(cx, 16), 0, 0, 0);
        android.widget.TextView tt = UiHelper.line(cx, title, UiHelper.TEXT, hot);
        UiHelper.size(tt, 16);
        android.widget.LinearLayout top = UiHelper.across(cx);
        top.addView(tt, new android.widget.LinearLayout.LayoutParams(0, -2, 1f));
        android.widget.TextView tm = UiHelper.text(cx, time, hot ? UiHelper.PRIMARY : UiHelper.DIM, false);
        tm.setTypeface(medium());
        UiHelper.size(tm, 12);
        tm.setFontFeatureSettings("tnum");
        tm.setSingleLine(true);
        android.widget.LinearLayout.LayoutParams tp = new android.widget.LinearLayout.LayoutParams(-2, -2);
        tp.setMarginStart(dp(cx, 8));
        top.addView(tm, tp);
        if (hot) {
            android.view.View dot = new android.view.View(cx);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColor(UiHelper.PRIMARY);
            dot.setBackground(g);
            android.widget.LinearLayout.LayoutParams dl = new android.widget.LinearLayout.LayoutParams(dp(cx, 12), dp(cx, 12));
            dl.setMarginStart(dp(cx, 8));
            top.addView(dot, dl);
        }
        tx.addView(top, new android.widget.LinearLayout.LayoutParams(-1, -2));
        if (mark != null || preview != null && preview.length() > 0) {
            android.widget.LinearLayout pl = UiHelper.across(cx);
            if (mark != null) {
                android.view.ViewGroup.LayoutParams op = mark.getLayoutParams();
                android.widget.LinearLayout.LayoutParams lp = op == null ? new android.widget.LinearLayout.LayoutParams(-2, -2)
                        : new android.widget.LinearLayout.LayoutParams(op.width, op.height);
                lp.setMarginEnd(dp(cx, 6));
                pl.addView(mark, lp);
            }
            android.widget.TextView pv = UiHelper.line(cx, preview, hot ? UiHelper.TEXT : UiHelper.DIM, hot);
            UiHelper.size(pv, 14);
            pl.addView(pv, new android.widget.LinearLayout.LayoutParams(0, -2, 1f));
            android.widget.LinearLayout.LayoutParams pp = new android.widget.LinearLayout.LayoutParams(-1, -2);
            pp.topMargin = dp(cx, 2);
            tx.addView(pl, pp);
        }
        rw.addView(tx, new android.widget.LinearLayout.LayoutParams(0, -2, 1f));
        rw.setOnClickListener(v -> go.run());
        if (hold != null) rw.setOnLongClickListener(v -> {
            hold.run();
            return true;
        });
        return rw;
    }

    /** Material 3 top app bar: a large plain title on a root screen, a back arrow and a title elsewhere. */
    static android.widget.LinearLayout bar(Context cx, Runnable back, String backName, android.view.View lead, String title,
            android.view.View... acts) {
        android.widget.LinearLayout rw = UiHelper.across(cx);
        rw.setMinimumHeight(dp(cx, 64));
        rw.setPadding(back == null ? dp(cx, 16) : dp(cx, 4), 0, dp(cx, 4), 0);
        if (back != null) rw.addView(UiHelper.iconButton(cx, "back", backName, 0, UiHelper.TEXT, back));
        if (lead != null) {
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(-2, -2);
            lp.setMarginStart(dp(cx, 4));
            lp.setMarginEnd(dp(cx, 12));
            rw.addView(lead, lp);
        }
        android.widget.TextView t = UiHelper.line(cx, title, UiHelper.TEXT, false);
        UiHelper.size(t, lead != null ? 16 : 22);
        if (lead != null) t.setTypeface(medium());
        t.setAccessibilityHeading(true);
        rw.addView(t, new android.widget.LinearLayout.LayoutParams(0, -2, 1f));
        for (android.view.View a : acts) rw.addView(a);
        return rw;
    }

    /** Material 3 extended floating action button, e.g. "Start chat". */
    static UiHelper.Press efab(Context cx, String label, String glyph, Runnable go) {
        UiHelper.Press b = new UiHelper.Press(cx);
        b.setText(label);
        b.setTextColor(ON_PRI_C);
        b.setTypeface(medium());
        UiHelper.size(b, 16);
        b.setBackground(ripple(round(cx, PRI_C, 16), null));
        b.setPadding(dp(cx, 16), 0, dp(cx, 20), 0);
        b.setMinHeight(dp(cx, 56));
        b.setMinimumHeight(dp(cx, 56));
        b.setElevation(dp(cx, 3));
        b.glyph(new UiHelper.Glyph(cx, glyph, ON_PRI_C, 1), ON_PRI_C, ON_PRI_C);
        b.setCompoundDrawablePadding(dp(cx, 12));
        b.setOnClickListener(v -> go.run());
        return b;
    }

    /** Material 3 filled (or tonal) button. */
    static UiHelper.Press button(Context cx, String label, String glyph, int fill, Runnable go) {
        UiHelper.Press b = new UiHelper.Press(cx);
        boolean pri = fill == UiHelper.PRIMARY;
        int bg = pri ? UiHelper.PRIMARY : fill == UiHelper.RAISED ? SEC_C : fill;
        int tc = pri ? ON_PRI : fill == UiHelper.RAISED ? ON_SEC_C : UiHelper.onf(bg);
        b.setText(label);
        b.setTextColor(tc);
        b.setTypeface(medium());
        UiHelper.size(b, 15);
        b.setBackground(ripple(round(cx, bg, 100), null));
        b.setPadding(dp(cx, 24), dp(cx, 10), dp(cx, 24), dp(cx, 10));
        b.setMinHeight(dp(cx, 44));
        if (glyph != null) b.glyph(new UiHelper.Glyph(cx, glyph, tc, 1), tc, tc);
        b.setOnClickListener(v -> go.run());
        return b;
    }

    /** Material 3 assist chip. */
    static UiHelper.Press chip(Context cx, String label, int fill, Runnable go) {
        UiHelper.Press b = button(cx, label, null, fill, go);
        UiHelper.size(b, 14);
        b.setBackground(ripple(round(cx, fill == UiHelper.PRIMARY ? PRI_C : SEC_C, 8), null));
        b.setTextColor(fill == UiHelper.PRIMARY ? ON_PRI_C : ON_SEC_C);
        b.setPadding(dp(cx, 16), dp(cx, 6), dp(cx, 16), dp(cx, 6));
        b.setMinHeight(dp(cx, 32));
        b.setMinimumHeight(dp(cx, 32));
        return b;
    }

    /**
     * Restyles the chat's go to bottom button: theme colors w/ a subtle outline (so it stands out
     * from bubbles of the same color), a 40dp circle w/ the arrow alone, a pill when it
     * carries a new row count.
     * @param b  the button
     * @param g  its arrow
     * @param lb true when it shows a label
     */
    static void jump(UiHelper.Press b, UiHelper.Glyph g, boolean lb) {
        Context cx = b.getContext();
        int bg = PRI_C, fg = ON_PRI_C;
        android.graphics.drawable.GradientDrawable face = round(cx, bg, 100);
        face.setStroke(dp(cx, 1), mix(bg, UiHelper.PRIMARY, .3f));
        b.setBackground(ripple(face, null));
        b.setElevation(0);
        b.setTextColor(fg);
        UiHelper.size(b, 14);
        b.setTypeface(medium());
        b.setPadding(lb ? dp(cx, 12) : 0, 0, lb ? dp(cx, 16) : 0, 0);
        b.setMinWidth(dp(cx, 40));
        b.setMinimumWidth(dp(cx, 40));
        b.setMinHeight(dp(cx, 40));
        b.setMinimumHeight(dp(cx, 40));
        b.setCompoundDrawablePadding(dp(cx, 6));
        b.glyph(g, fg, fg);
    }

    /** Material 3 floating action button with an icon. */
    static void fab(UiHelper.Press b, Context cx, String glyph) {
        b.setBackground(ripple(round(cx, PRI_C, 16), null));
        b.setElevation(dp(cx, 3));
        b.glyph(new UiHelper.Glyph(cx, glyph, ON_PRI_C, 1), ON_PRI_C, ON_PRI_C);
        b.setMinWidth(dp(cx, 56));
        b.setMinimumWidth(dp(cx, 56));
        b.setMinHeight(dp(cx, 56));
        b.setMinimumHeight(dp(cx, 56));
    }

    /** Material 3 text field look: a filled pill without a border. */
    static void field(android.widget.EditText ed) {
        Context cx = ed.getContext();
        ed.setBackground(round(cx, SURF_HIGH, 24));
        ed.setPadding(dp(cx, 18), dp(cx, 12), dp(cx, 18), dp(cx, 12));
        ed.setMinHeight(dp(cx, 48));
    }

    /**
     * Messages (fork): text boxes inside a dialog get the brighter surface colour. The normal box colour is the
     * dialog's own colour, so a box there couldn't be seen.
     * @param view the dialog body (searched through)
     */
    static void dialogFields(android.view.View view) {
        if (view instanceof android.widget.EditText) {
            view.setBackground(round(view.getContext(), SURF_TOP, 24));
        } else if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) dialogFields(group.getChildAt(i));
        }
    }

    /** Material 3 menu surface. */
    static void menu(android.widget.LinearLayout mn) {
        Context cx = mn.getContext();
        mn.setBackground(round(cx, SURF_HIGH, 16));
        mn.setElevation(dp(cx, 3));
        mn.setPadding(0, dp(cx, 8), 0, dp(cx, 8));
        for (int k = 0; k < mn.getChildCount(); k++) {
            android.view.View it = mn.getChildAt(k);
            it.setMinimumHeight(dp(cx, 48));
            if (it instanceof android.widget.TextView) ((android.widget.TextView) it).setMinHeight(dp(cx, 48));
            it.setPadding(dp(cx, 16), 0, dp(cx, 28), 0);
            it.setBackground(ripple(null, new android.graphics.drawable.ColorDrawable(0xffffffff)));
        }
    }

    /**
     * A Material 3 Expressive single-choice dialog: title, radio rows, and Cancel. A tap picks and closes.
     * @param cx    the activity context
     * @param title the dialog title
     * @param opt   the choices
     * @param sel   the chosen index, or -1
     * @param pick  runs w/ the new index
     */
    static void choose(Context cx, String title, String[] opt, int sel, java.util.function.IntConsumer pick) {
        android.app.Dialog d = new android.app.Dialog(cx);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        android.widget.LinearLayout bx = UiHelper.column(cx);
        bx.setBackground(round(cx, black ? SURF_TOP : SURF_HIGH, 28));
        bx.setPadding(0, dp(cx, 24), 0, dp(cx, 12));
        android.widget.TextView tt = UiHelper.text(cx, title, UiHelper.TEXT, false);
        size(tt, 24);
        tt.setAccessibilityHeading(true);
        tt.setPadding(dp(cx, 24), 0, dp(cx, 24), dp(cx, 16));
        bx.addView(tt);
        for (int k = 0; k < opt.length; k++) {
            final int ix = k;
            boolean on = k == sel;
            android.widget.LinearLayout rw = UiHelper.across(cx);
            rw.setMinimumHeight(dp(cx, 56));
            rw.setPadding(dp(cx, 24), 0, dp(cx, 24), 0);
            rw.setBackground(ripple(null, new android.graphics.drawable.ColorDrawable(0xffffffff)));
            rw.addView(radio(cx, on), new android.widget.LinearLayout.LayoutParams(dp(cx, 20), dp(cx, 20)));
            android.widget.TextView tv = UiHelper.text(cx, opt[k], UiHelper.TEXT, false);
            size(tv, 16);
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMarginStart(dp(cx, 16));
            rw.addView(tv, lp);
            rw.setContentDescription(opt[k]);
            rw.setAccessibilityDelegate(new android.view.View.AccessibilityDelegate() {
                @Override
                public void onInitializeAccessibilityNodeInfo(android.view.View h, android.view.accessibility.AccessibilityNodeInfo in) {
                    super.onInitializeAccessibilityNodeInfo(h, in);
                    in.setClassName(android.widget.RadioButton.class.getName());
                    in.setCheckable(true);
                    in.setChecked(on);
                }
            });
            rw.setOnClickListener(v -> {
                d.dismiss();
                if (ix != sel) pick.accept(ix);
            });
            bx.addView(rw, new android.widget.LinearLayout.LayoutParams(-1, -2));
        }
        android.widget.LinearLayout acts = UiHelper.across(cx);
        acts.setGravity(android.view.Gravity.END);
        acts.setPadding(dp(cx, 24), dp(cx, 8), dp(cx, 16), 0);
        UiHelper.Press cn = UiHelper.link(cx, "Cancel", d::dismiss);
        cn.setTextColor(UiHelper.PRIMARY);
        cn.setTypeface(medium());
        size(cn, 14);
        cn.setMinHeight(dp(cx, 40));
        cn.setPadding(dp(cx, 12), 0, dp(cx, 12), 0);
        cn.setBackground(ripple(null, round(cx, 0xffffffff, 100)));
        acts.addView(cn);
        bx.addView(acts, new android.widget.LinearLayout.LayoutParams(-1, -2));
        d.setContentView(UiHelper.scroll(cx, bx));
        android.view.Window w = d.getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        w.setDimAmount(.32f);
        int wd = cx.getResources().getDisplayMetrics().widthPixels;
        if (cx instanceof Activity) wd = ((Activity) cx).getWindowManager().getCurrentWindowMetrics().getBounds().width();
        w.setLayout(Math.min(wd - dp(cx, 48), dp(cx, 360)), -2);
        d.show();
    }

    /** A Material radio button mark (outer ring, inner dot when chosen). */
    private static android.view.View radio(Context cx, boolean on) {
        android.view.View v = new android.view.View(cx) {
            private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                float r = Math.min(getWidth(), getHeight()) / 2f, sw = dp(cx, 2);
                pt.setStyle(Paint.Style.STROKE);
                pt.setStrokeWidth(sw);
                pt.setColor(on ? UiHelper.PRIMARY : UiHelper.DIM);
                c.drawCircle(getWidth() / 2f, getHeight() / 2f, r - sw / 2f, pt);
                if (on) {
                    pt.setStyle(Paint.Style.FILL);
                    c.drawCircle(getWidth() / 2f, getHeight() / 2f, r * .5f, pt);
                }
            }
        };
        v.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }

    /** Material 3 dialog surface. */
    static void panel(android.widget.LinearLayout bx, android.widget.TextView title) {
        Context cx = bx.getContext();
        bx.setBackground(round(cx, SURF_HIGH, 28));
        bx.setPadding(dp(cx, 24), dp(cx, 24), dp(cx, 24), dp(cx, 16));
        title.setTypeface(UiHelper.font(false));
        UiHelper.size(title, 22);
        title.setPadding(0, 0, 0, dp(cx, 16));
    }

    /**
     * Material 3 dialog button row: 24dp above the buttons, 8dp between them, and each text button a 40dp-tall
     * pill with 12dp side padding so the tap targets and ripples don't touch.
     * @param buttonRow the button row of a dialog
     */
    static void dialogButtons(android.widget.LinearLayout buttonRow) {
        Context cx = buttonRow.getContext();
        buttonRow.setPadding(0, dp(cx, 24), 0, 0);
        for (int i = 0; i < buttonRow.getChildCount(); i++) {
            android.view.View button = buttonRow.getChildAt(i);
            button.setMinimumHeight(dp(cx, 40));
            button.setPadding(dp(cx, 12), button.getPaddingTop(), dp(cx, 12), button.getPaddingBottom());
            if (button instanceof android.widget.TextView) {
                ((android.widget.TextView) button).setGravity(android.view.Gravity.CENTER);
            }
            android.widget.LinearLayout.LayoutParams params = new android.widget.LinearLayout.LayoutParams(-2, -2);
            if (i > 0) params.setMarginStart(dp(cx, 8));
            button.setLayoutParams(params);
        }
    }

    /** Material 3 filter chip look for a folder tab. */
    static void tab(android.widget.TextView tv, boolean on) {
        Context cx = tv.getContext();
        android.graphics.drawable.GradientDrawable g = round(cx, on ? SEC_C : 0, 8);
        if (!on) g.setStroke(dp(cx, 1), OUT_V);
        tv.setBackground(ripple(g, null));
        tv.setTextColor(new android.content.res.ColorStateList(new int[][]{{}}, new int[]{on ? ON_SEC_C : UiHelper.DIM}));
        tv.setTypeface(medium());
        UiHelper.size(tv, 14);
        tv.setMinHeight(dp(cx, 32));
        tv.setMinimumHeight(dp(cx, 32));
        tv.setPadding(dp(cx, 16), 0, dp(cx, 16), 0);
    }

    /** Material 3 switch, drawn into the 44 square the kit measures. */
    static void toggle(Canvas c, android.view.View v, boolean on, float pos, Paint pt) {
        Context cx = v.getContext();
        float w = dp(cx, 52), h = dp(cx, 32);
        float x = (v.getWidth() - w) / 2f, y = (v.getHeight() - h) / 2f, mid = v.getHeight() / 2f;
        pt.setAntiAlias(true);
        pt.setStyle(Paint.Style.FILL);
        pt.setColor(on ? UiHelper.PRIMARY : SURF_TOP);
        c.drawRoundRect(x, y, x + w, y + h, h / 2f, h / 2f, pt);
        if (!on) {
            pt.setStyle(Paint.Style.STROKE);
            pt.setStrokeWidth(dp(cx, 2));
            pt.setColor(UiHelper.BORDER);
            c.drawRoundRect(x + dp(cx, 1), y + dp(cx, 1), x + w - dp(cx, 1), y + h - dp(cx, 1), h / 2f, h / 2f, pt);
            pt.setStyle(Paint.Style.FILL);
        }
        float r = dp(cx, 8) + pos * dp(cx, 4);
        float l = x + h / 2f, rr = x + w - h / 2f, kx = l + pos * (rr - l);
        pt.setColor(on ? ON_PRI : UiHelper.BORDER);
        c.drawCircle(kx, mid, r, pt);
        if (pos > .6f) {
            android.graphics.Path ck = Icons.get("done");
            if (ck != null) {
                int sv = c.save();
                float s = dp(cx, 16) / 24f;
                c.translate(kx - dp(cx, 8), mid - dp(cx, 8));
                c.scale(s, s);
                pt.setColor(UiHelper.PRIMARY);
                pt.setAlpha(Math.round(255 * (pos - .6f) / .4f));
                c.drawPath(ck, pt);
                c.restoreToCount(sv);
            }
        }
    }

    /**
     * Chat screen: the message list sits on the rounded sheet, and the composer continues it.
     * @param list the list frame
     * @param cmp  the composer
     */
    static void chatSheet(android.view.View list, android.view.View cmp) {
        if (!on) return;
        sheet(list);
        cmp.setBackgroundColor(SURF);
    }

    /**
     * Chat screen: the round send / voice button.
     * @param b   the button
     * @param rcs true for an RCS chat (primary), false for SMS (secondary container)
     */
    static void send(UiHelper.Press b, boolean rcs) {
        if (!on) return;
        Context cx = b.getContext();
        b.setBackground(ripple(oval(UiHelper.PRIMARY), null));
        b.setElevation(0);
        Object gl = b.getTag(0x7f0f0002);
        if (gl instanceof UiHelper.Glyph) ((UiHelper.Glyph) gl).color(ON_PRI);
        b.glyphColors(ON_PRI);
        b.setMinWidth(dp(cx, 56));
        b.setMinimumWidth(dp(cx, 56));
        b.setMinHeight(dp(cx, 56));
        b.setMinimumHeight(dp(cx, 56));
    }

    static android.graphics.drawable.GradientDrawable oval(int c) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(c);
        return g;
    }

    // ---------------------------------------------------------------- chat screen (Material 3 sizes)

    /** The widest a bubble may grow: 80% of the screen, at most 360dp. */
    static int bubbleMax(Context cx) {
        android.util.DisplayMetrics dm = cx.getResources().getDisplayMetrics();
        return Math.min(Math.round(dm.widthPixels * .8f) - dp(cx, 32), dp(cx, 360));
    }

    /**
     * Rounds a bubble: 24dp corners, 6dp on the sender side where it joins the
     * bubble above / below in the same run.
     * @param ln    the row that holds the bubble frame as its last child
     * @param mine  true for a sent message (right side)
     * @param first true when it starts a run
     * @param last  true when it ends a run
     */
    static void cluster(android.view.ViewGroup ln, boolean mine, boolean first, boolean last) {
        if (!on || ln.getChildCount() == 0) return;
        android.view.View w = ln.getChildAt(ln.getChildCount() - 1);
        android.view.View b = w instanceof android.view.ViewGroup && ((android.view.ViewGroup) w).getChildCount() > 0
                ? ((android.view.ViewGroup) w).getChildAt(0) : w;
        Drawable d = b.getBackground();
        if (!(d instanceof UiHelper.Box)) return;
        int a = 24, f = first ? 24 : 6, l = last ? 24 : 6;
        ((UiHelper.Box) d).corner(mine ? new int[]{a, f, l, a} : new int[]{f, a, a, l});
        d.invalidateSelf();
    }

    /** True when Settings > Appearance > Bubble tails is on (off by default). */
    static boolean tails(Context cx) {
        return cx.getSharedPreferences(Cid.PRF, 0).getBoolean("bubble_tails", false);
    }

    /**
     * Adds a curled tail at the bottom corner on the sender's side of the last bubble in a run (right for mine,
     * left for theirs). Text bubbles only; pictures w/o a bubble keep their plain corners.
     * @param ln   the row that holds the bubble frame as its last child
     * @param mine true for a sent message
     */
    static void tail(android.view.ViewGroup ln, boolean mine) {
        if (!on || ln.getChildCount() == 0) return;
        android.view.View w = ln.getChildAt(ln.getChildCount() - 1);
        android.view.View b = w instanceof android.view.ViewGroup && ((android.view.ViewGroup) w).getChildCount() > 0
                ? ((android.view.ViewGroup) w).getChildAt(0) : w;
        Drawable d = b.getBackground();
        if (!(d instanceof UiHelper.Box)) return;
        // Messages (fork): Classic-style bubbles have smaller corners than Minimal ones
        tailOn(b, mine, BubbleStyle.timeInside(b.getContext()) ? BubbleStyle.RADIUS : 24);
    }

    /**
     * Gives one bubble view a tail: its background (a Box or a GradientDrawable) is wrapped, and the view gets the
     * tail's room as extra padding on the sender side.
     * @param b      the bubble view
     * @param mine   true for the right side
     * @param radius the bubble's corner radius in dp
     */
    static void tailOn(android.view.View b, boolean mine, float radius) {
        Drawable d = b.getBackground();
        if (d == null || d instanceof Tail) return;
        float density = b.getResources().getDisplayMetrics().density;
        int room = Math.round(Tail.WIDTH * density); // the tail is drawn inside the view, in extra side padding
        b.setBackground(new Tail(d, mine, density, radius));
        b.setPadding(b.getPaddingLeft() + (mine ? 0 : room), b.getPaddingTop(), b.getPaddingRight() + (mine ? room : 0),
                b.getPaddingBottom());
    }

    /** Takes a tail from {@link #tailOn} off a bubble view again (its background and padding go back). */
    static void tailOff(android.view.View b) {
        Drawable d = b.getBackground();
        if (!(d instanceof Tail)) return;
        Tail t = (Tail) d;
        int room = Math.round(Tail.WIDTH * b.getResources().getDisplayMetrics().density);
        b.setBackground(t.bubble);
        b.setPadding(b.getPaddingLeft() - (t.mine ? 0 : room), b.getPaddingTop(), b.getPaddingRight() - (t.mine ? room : 0),
                b.getPaddingBottom());
    }

    /**
     * A compose field hint w/ a small lock in front, e.g. "RCS message" in an end-to-end encrypted chat.
     * @param field the compose field (for its hint color and text size)
     * @param text  the hint text
     * @return the hint
     */
    static CharSequence lockHint(android.widget.TextView field, String text) {
        float size = field.getTextSize();
        int color = field.getCurrentHintTextColor();
        Drawable lock = new Drawable() {
            private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            public void draw(Canvas c) {
                Path p = Icons.get("lock");
                if (p == null) return;
                android.graphics.Rect b = getBounds();
                c.save();
                c.translate(b.left, b.top);
                c.scale(b.width() / 24f, b.height() / 24f);
                pt.setColor(color);
                c.drawPath(p, pt);
                c.restore();
            }

            @Override
            public void setAlpha(int a) {
            }

            @Override
            public void setColorFilter(android.graphics.ColorFilter f) {
            }

            @Override
            public int getOpacity() {
                return android.graphics.PixelFormat.TRANSLUCENT;
            }
        };
        int side = Math.round(size * 1.05f);
        lock.setBounds(0, 0, side, side);
        android.text.SpannableString s = new android.text.SpannableString("\u00a0 " + text);
        s.setSpan(new android.text.style.ImageSpan(lock, android.text.style.DynamicDrawableSpan.ALIGN_CENTER), 0, 1,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    /** Messages (fork): the faint edge around a picture, so a white one doesn't melt into a light chat. */
    static int hairline() {
        return dark ? 0x1fffffff : 0x1f000000;
    }

    /** Messages (fork): how much room a tail takes beside its bubble, in pixels. */
    static int tailRoom(Context cx) {
        return Math.round(Tail.WIDTH * cx.getResources().getDisplayMetrics().density);
    }

    /** Leaves the tail's room beside a bubble w/o a tail, so every bubble in a run lines up on the sender side. */
    static void tailRoom(android.view.ViewGroup ln, boolean mine) {
        if (!on || ln.getChildCount() == 0) return;
        android.view.View w = ln.getChildAt(ln.getChildCount() - 1);
        if (!(w.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams)) return;
        android.view.ViewGroup.MarginLayoutParams lp = (android.view.ViewGroup.MarginLayoutParams) w.getLayoutParams();
        int room = Math.round(Tail.WIDTH * w.getResources().getDisplayMetrics().density);
        if (mine) lp.setMarginEnd(lp.getMarginEnd() + room);
        else lp.setMarginStart(lp.getMarginStart() + room);
        w.setLayoutParams(lp);
    }

    /** A bubble background plus its tail; the bubble leaves {@link #WIDTH} dp free on the sender side for it. */
    private static final class Tail extends Drawable {
        static final float WIDTH = 7;
        private final Drawable bubble;
        private final boolean mine;
        private final float dp, radius;
        private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path(), body = new Path();

        Tail(Drawable bubble, boolean mine, float dp, float radius) {
            this.bubble = bubble;
            this.mine = mine;
            this.dp = dp;
            this.radius = radius;
            bubble.setCallback(new Drawable.Callback() { // a recolored bubble (editor preview) redraws its tail too
                @Override
                public void invalidateDrawable(Drawable who) {
                    invalidateSelf();
                }

                @Override
                public void scheduleDrawable(Drawable who, Runnable what, long when) {
                }

                @Override
                public void unscheduleDrawable(Drawable who, Runnable what) {
                }
            });
        }

        /** The bubble's fill, read at draw time (the editor preview changes it). */
        private int fill() {
            if (bubble instanceof UiHelper.Box) return ((UiHelper.Box) bubble).fill();
            if (bubble instanceof android.graphics.drawable.GradientDrawable) {
                android.content.res.ColorStateList c = ((android.graphics.drawable.GradientDrawable) bubble).getColor();
                if (c != null) return c.getDefaultColor();
            }
            return 0;
        }

        @Override
        protected void onBoundsChange(android.graphics.Rect r) {
            int room = Math.round(WIDTH * dp);
            bubble.setBounds(mine ? r.left : r.left + room, r.top, mine ? r.right - room : r.right, r.bottom);
            float w = r.width() - room, h = r.height(), u = dp, t = WIDTH * dp;
            // drawn for the right side (mine) in the bubble's own space, then mirrored for theirs
            path.reset();
            path.moveTo(w - 3 * u, h - 17 * u);                              // on the bubble's side
            path.cubicTo(w - .5f * u, h - 7 * u, w + 1.5f * u, h - 1.5f * u, w + t, h); // out and down to the tip
            path.cubicTo(w + 2 * u, h + .2f * u, w - 3 * u, h - .8f * u, w - 9 * u, h - 4 * u); // curls back under
            path.close();
            if (!mine) {
                android.graphics.Matrix flip = new android.graphics.Matrix();
                flip.setScale(-1, 1, w / 2f, 0);
                path.transform(flip);
                path.offset(room, 0);
            }
            // see-through bubbles: leave out the part under the bubble so it isn't drawn twice (darker)
            body.reset();
            body.addRoundRect(mine ? 0 : room, 0, mine ? w : w + room, h, radius * u, radius * u, Path.Direction.CW);
            path.op(body, Path.Op.DIFFERENCE);
            path.offset(r.left, r.top);
        }

        @Override
        public void draw(Canvas c) {
            bubble.draw(c);
            pt.setColor(fill());
            c.drawPath(path, pt);
        }

        @Override
        public void setAlpha(int a) {
            bubble.setAlpha(a);
        }

        @Override
        public void setColorFilter(android.graphics.ColorFilter f) {
            bubble.setColorFilter(f);
        }

        @Override
        public int getOpacity() {
            return android.graphics.PixelFormat.TRANSLUCENT;
        }

        @Override
        public boolean isStateful() {
            return bubble.isStateful();
        }

        @Override
        protected boolean onStateChange(int[] state) {
            return bubble.setState(state);
        }
    }

    /** Status line under a bubble: labelSmall, onSurfaceVariant, inset like the bubble text. */
    static void meta(android.widget.LinearLayout rw) {
        if (!on) return;
        Context cx = rw.getContext();
        rw.setPadding(dp(cx, 16), dp(cx, 2), dp(cx, 16), dp(cx, 2));
        for (int k = 0; k < rw.getChildCount(); k++) {
            android.view.View v = rw.getChildAt(k);
            if (!(v instanceof android.widget.TextView)) continue;
            android.widget.TextView t = (android.widget.TextView) v;
            size(t, 11);
            t.setTypeface(medium());
        }
    }

    /** Date separator and chat-type line: labelMedium, onSurfaceVariant. */
    static void label(android.widget.TextView tv) {
        if (!on) return;
        size(tv, 12);
        tv.setTypeface(medium());
        tv.setTextColor(UiHelper.DIM);
    }

    // ---------------------------------------------------------------- chat media

    /** Corner radius of a picture / video in a chat, in dp. */
    static final int MEDIA_R = 20;

    /**
     * A picture / video thumbnail like Google Messages: full resolution, rounded, cropped to sane proportions
     * inside maxW x maxH dp; a video gets a round play button and its length.
     * @param cx    any context
     * @param img   the picture, or null
     * @param an    an animated picture, or null
     * @param still the video frame, or null
     * @param len   the video length in ms, or below zero when unknown
     * @param maxW  the widest, in dp
     * @param maxH  the tallest, in dp
     * @return the view, or null when the attachment is no picture / video
     */
    static android.view.View media(Context cx, android.graphics.Bitmap img, android.graphics.drawable.Drawable an,
            android.graphics.Bitmap still, long len, int maxW, int maxH) {
        android.graphics.Bitmap bm = img != null ? img : still;
        int sw, sh;
        if (bm != null) {
            sw = bm.getWidth();
            sh = bm.getHeight();
        } else if (an != null) {
            sw = an.getIntrinsicWidth();
            sh = an.getIntrinsicHeight();
        } else {
            return null;
        }
        if (sw <= 0 || sh <= 0) return null;
        int mw = dp(cx, maxW), mh = dp(cx, maxH), minW = Math.min(dp(cx, 120), mw), minH = Math.min(dp(cx, 96), mh);
        float k = Math.min((float) mw / sw, (float) mh / sh);
        int w = Math.round(sw * k), h = Math.round(sh * k);
        if (w < minW) w = minW; // very tall: crop the sides
        if (h < minH) h = minH; // very wide: crop top and bottom
        android.widget.FrameLayout fr = new android.widget.FrameLayout(cx);
        android.widget.ImageView iv = new android.widget.ImageView(cx);
        iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        if (bm != null) iv.setImageBitmap(bm);
        else {
            iv.setImageDrawable(an);
            if (an instanceof android.graphics.drawable.AnimatedImageDrawable) {
                ((android.graphics.drawable.AnimatedImageDrawable) an).setFilterBitmap(true);
                ((android.graphics.drawable.AnimatedImageDrawable) an).start();
            }
        }
        iv.setBackgroundColor(SURF_HIGH);
        iv.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        fr.addView(iv, new android.widget.FrameLayout.LayoutParams(w, h));
        float r = dp(cx, MEDIA_R);
        fr.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r);
            }
        });
        fr.setClipToOutline(true);
        // a faint hairline so a white picture keeps its edge on a light chat
        android.graphics.drawable.GradientDrawable hl = new android.graphics.drawable.GradientDrawable();
        hl.setCornerRadius(r);
        hl.setStroke(Math.max(1, dp(cx, 1)), hairline());
        fr.setForeground(hl);
        if (still != null) {
            android.view.View pb = new android.view.View(cx) {
                private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
                private final android.graphics.Path tri = new android.graphics.Path();

                @Override
                protected void onDraw(Canvas c) {
                    float cw = getWidth(), ch = getHeight(), rr = Math.min(cw, ch) / 2f;
                    pt.setColor(0x80000000);
                    c.drawCircle(cw / 2f, ch / 2f, rr, pt);
                    float s = rr * 0.42f;
                    tri.reset();
                    tri.moveTo(cw / 2f - s * 0.55f, ch / 2f - s);
                    tri.lineTo(cw / 2f + s * 0.95f, ch / 2f);
                    tri.lineTo(cw / 2f - s * 0.55f, ch / 2f + s);
                    tri.close();
                    pt.setColor(0xffffffff);
                    c.drawPath(tri, pt);
                }
            };
            pb.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            fr.addView(pb, new android.widget.FrameLayout.LayoutParams(dp(cx, 56), dp(cx, 56), android.view.Gravity.CENTER));
            if (len >= 0) {
                long s = (len + 500) / 1000;
                android.widget.TextView du = new android.widget.TextView(cx);
                du.setText(s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60);
                du.setTextColor(0xffffffff);
                size(du, 12);
                du.setTypeface(medium());
                du.setFontFeatureSettings("tnum");
                du.setBackground(round(cx, 0x8c000000, 10));
                du.setPadding(dp(cx, 8), dp(cx, 2), dp(cx, 8), dp(cx, 2));
                android.widget.FrameLayout.LayoutParams dl = new android.widget.FrameLayout.LayoutParams(-2, -2,
                        android.view.Gravity.BOTTOM | android.view.Gravity.START);
                dl.setMargins(dp(cx, 10), 0, 0, dp(cx, 10));
                fr.addView(du, dl);
            }
        }
        fr.setLayoutParams(new android.widget.FrameLayout.LayoutParams(w, h));
        return fr;
    }

    /**
     * The round close button on the corner of a draft attachment thumbnail.
     * @param cx   any context
     * @param shut the close action
     * @return the button, w/ a 4dp inset from the corner
     */
    static android.view.View thumbClose(Context cx, Runnable shut) {
        UiHelper.Press b = UiHelper.iconButton(cx, "close", "Remove attachment", 0, UiHelper.TEXT, shut);
        b.setBackground(ripple(oval(SURF_TOP), oval(0xffffffff)));
        b.setMinWidth(0);
        b.setMinHeight(0);
        b.setMinimumWidth(0);
        b.setMinimumHeight(0);
        int s = dp(cx, 28);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(s, s,
                android.view.Gravity.TOP | android.view.Gravity.END);
        lp.setMargins(0, dp(cx, 4), dp(cx, 4), 0);
        b.setLayoutParams(lp);
        b.setPadding(dp(cx, 4), dp(cx, 4), dp(cx, 4), dp(cx, 4));
        b.setElevation(dp(cx, 2));
        return b;
    }

    /** Reaction chip that sits on the bubble's lower corner. */
    static void reaction(android.widget.TextView tv) {
        if (!on) return;
        Context cx = tv.getContext();
        android.graphics.drawable.GradientDrawable g = round(cx, SURF_HIGH, 12);
        g.setStroke(dp(cx, 2), SURF);
        tv.setBackground(g);
        size(tv, 13);
        tv.setPadding(dp(cx, 7), dp(cx, 2), dp(cx, 7), dp(cx, 2));
    }

    /**
     * Reaction chip, final look: a 28dp circle for one emoji (a pill w/ more emoji or a count), ringed in the
     * chat background so it reads as cut out of the bubble's corner. On their bubbles it takes the tonal
     * secondary color, on mine the highest surface, so it never melts into the bubble under it.
     * @param tv   the chip
     * @param mine true on my own bubble
     */
    static void reaction(android.widget.TextView tv, boolean mine) {
        if (!on) return;
        Context cx = tv.getContext();
        int h = dp(cx, 28);
        android.graphics.drawable.GradientDrawable g = round(cx, mine ? SURF_TOP : SEC_C, 14);
        g.setStroke(dp(cx, 2), SURF);
        tv.setBackground(g);
        size(tv, 14);
        tv.setIncludeFontPadding(false);
        tv.setGravity(android.view.Gravity.CENTER);
        tv.setTextColor(mine ? UiHelper.TEXT : ON_SEC_C);
        tv.setMinHeight(h);
        tv.setMinWidth(h);
        tv.setMinimumHeight(h);
        tv.setMinimumWidth(h);
        tv.setPadding(dp(cx, 6), 0, dp(cx, 6), 0);
        if (tv.getText().length() > 2) tv.setLetterSpacing(0.08f); // a little air between several emoji
    }

    /** The compose field: a 56dp pill w/ room for the 48dp icons inside. */
    static void composer(android.widget.EditText ed, android.view.View plus, android.view.View smile,
            android.widget.LinearLayout row) {
        if (!on) return;
        Context cx = ed.getContext();
        ed.setBackground(round(cx, SURF_HIGH, 28));
        ed.setMinHeight(dp(cx, 56));
        ed.setPadding(dp(cx, 52), dp(cx, 16), dp(cx, 52), dp(cx, 16));
        for (android.view.View v : new android.view.View[]{plus, smile}) {
            android.widget.FrameLayout.LayoutParams lp = (android.widget.FrameLayout.LayoutParams) v.getLayoutParams();
            lp.width = dp(cx, 48);
            lp.height = dp(cx, 48);
            lp.bottomMargin = dp(cx, 4);
            lp.setMarginStart(dp(cx, 4));
            lp.setMarginEnd(dp(cx, 4));
            v.setLayoutParams(lp);
        }
        row.setPadding(dp(cx, 12), dp(cx, 8), dp(cx, 12), dp(cx, 8));
    }

    /**
     * Shows a Material 3 dropdown menu above an anchor, e.g. the attach menu over the compose field.
     * @param anchor the view it opens from
     * @param items  the labels
     * @param pick   runs w/ the picked index
     */
    static void popup(android.view.View anchor, String[] items, java.util.function.IntConsumer pick) {
        Context cx = anchor.getContext();
        android.widget.PopupWindow[] pw = new android.widget.PopupWindow[1];
        android.widget.LinearLayout mn = UiHelper.menu(cx, items, ix -> {
            pw[0].dismiss();
            pick.accept(ix);
        });
        mn.setMinimumWidth(dp(cx, 200));
        pw[0] = new android.widget.PopupWindow(mn, -2, -2, true);
        pw[0].setElevation(dp(cx, 3));
        pw[0].setOutsideTouchable(true);
        mn.measure(android.view.View.MeasureSpec.UNSPECIFIED, android.view.View.MeasureSpec.UNSPECIFIED);
        pw[0].setAnimationStyle(0); // Messages (fork): Motion.menuIn draws the opening instead
        pw[0].showAsDropDown(anchor, 0, -(anchor.getHeight() + mn.getMeasuredHeight() + dp(cx, 8)));
        Motion.menuIn(mn, false, false);
    }

    // ---------------------------------------------------------------- motion (Material 3 durations and easing)

    /** Material 3 emphasized decelerate, for things that enter. */
    static final android.animation.TimeInterpolator DECEL = new android.view.animation.PathInterpolator(.05f, .7f, .1f, 1f);
    /** Material 3 standard easing. */
    static final android.animation.TimeInterpolator STD = new android.view.animation.PathInterpolator(.2f, 0f, 0f, 1f);
    private static final int IME_TAG = 0x7f0f0011;

    /**
     * A new message bubble: slides up 16dp and fades in over ~120ms, like a send in the video.
     * @param v the message row
     */
    static void enterRow(android.view.View v) {
        if (!on) return;
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), 16));
        // start on the next frame, after the list rebuild, so a busy frame doesn't eat the motion
        v.postOnAnimation(() -> v.animate().alpha(1f).translationY(0f).setDuration(150).setInterpolator(DECEL).start());
    }

    /**
     * Glides the message list up by the height a new row added, instead of jumping (the list has already
     * scrolled; the rows start where they were and slide into place).
     * @param rows the row column
     * @param dy   the scroll the new row caused, in px
     */
    static void glide(android.view.View rows, int dy) {
        if (!on || dy > dp(rows.getContext(), 480)) return;
        rows.animate().cancel();
        rows.setTranslationY(rows.getTranslationY() + dy);
        rows.postOnAnimation(() -> rows.animate().translationY(0f).setDuration(180).setInterpolator(DECEL).start());
    }

    /**
     * Draws one frame of a Material circular progress indicator in the 24 unit glyph grid.
     * @param c     the canvas, already scaled to the grid
     * @param pt    the paint
     * @param color the ink
     * @param al    the alpha
     */
    static void spin(Canvas c, Paint pt, int color, int al) {
        long t = android.os.SystemClock.uptimeMillis();
        float rot = (t % 1333) / 1333f * 360f;
        float ph = (t % 1333) / 1333f;
        float sweep = 30 + 240 * (float) (0.5 - 0.5 * Math.cos(ph * 2 * Math.PI));
        pt.setStyle(Paint.Style.STROKE);
        pt.setStrokeWidth(2.5f);
        pt.setStrokeCap(Paint.Cap.ROUND);
        pt.setColor(color);
        pt.setAlpha(al * (color >>> 24) / 255);
        c.drawArc(new RectF(4.5f, 4.5f, 19.5f, 19.5f), rot - 90, sweep, false, pt);
    }

    /**
     * Fades a view in, e.g. the typing indicator.
     * @param v the view
     */
    static void fadeIn(android.view.View v) {
        if (!on) return;
        v.setAlpha(0f);
        v.animate().alpha(1f).setDuration(150).setInterpolator(STD).start();
    }

    /** The platform's fast_out_extra_slow_in curve, used by Android's own activity transitions. */
    private static final android.animation.TimeInterpolator FOESI;

    static {
        Path p = new Path();
        p.moveTo(0, 0);
        p.cubicTo(.05f, 0, .133333f, .06f, .166666f, .4f);
        p.cubicTo(.208333f, .82f, .25f, 1f, 1f, 1f);
        FOESI = new android.view.animation.PathInterpolator(p);
    }

    /**
     * Screen change, the way Android animates moving between screens of an app: opening, the new screen
     * fades in fast while sliding the last 10% of the width from the right, over the old one, which moves 10%
     * to the left; going back, the screen that closes slides 10% to the right and fades out over the one
     * behind, which slides back in from 10% on the left. 450ms, fast_out_extra_slow_in.
     * @param v       the new screen content
     * @param forward true when going deeper, false when going back
     */
    static void enter(android.view.View v, boolean forward) {
        if (!on) return;
        Context cx = v.getContext();
        float w = cx.getResources().getDisplayMetrics().widthPixels;
        boolean bg = v.getBackground() == null;
        if (bg) v.setBackgroundColor(flat(v) ? PAGE : UiHelper.DEEP);
        Runnable done = () -> {
            if (bg) v.setBackground(null);
        };
        if (backPage != null) {
            // after a back gesture: the screen behind is already on show; it just settles
            v.setScaleX(.95f);
            v.setScaleY(.95f);
            v.animate().scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(FOESI).withEndAction(done).start();
            return;
        }
        if (forward) {
            v.setAlpha(0f);
            v.setTranslationX(w * .10f);
            v.animate().translationX(0f).setDuration(450).setInterpolator(FOESI).withEndAction(done).start();
            v.animate().alpha(1f);
            android.animation.ObjectAnimator fa = android.animation.ObjectAnimator.ofFloat(v, android.view.View.ALPHA, 0f, 1f);
            fa.setDuration(83);
            fa.setInterpolator(new android.view.animation.LinearInterpolator());
            fa.start();
        } else {
            v.setTranslationX(-w * .10f);
            v.animate().translationX(0f).setDuration(450).setInterpolator(FOESI).withEndAction(done).start();
        }
    }

    /** The scale, shift and pivot the back gesture left on the page, or null w/o a back gesture. */
    private static float[] backPage;

    /**
     * Keeps a picture of the screen that is leaving and moves it out (see {@link #enter}).
     * @param ac      the activity, before setContentView
     * @param fr      the new root frame
     * @param forward true when going deeper
     */
    static void leave(Activity ac, android.widget.FrameLayout fr, boolean forward) {
        if (!on) return;
        android.view.ViewGroup ct = ac.findViewById(android.R.id.content);
        if (ct == null || ct.getChildCount() == 0) return;
        android.view.View old = ct.getChildAt(0);
        if (old.getWidth() == 0 || old.getHeight() == 0) return;
        float[] bp = backPage;
        float osx = old.getScaleX(), otx = old.getTranslationX();
        old.setScaleX(1f);
        old.setScaleY(1f);
        old.setTranslationX(0f);
        android.graphics.Bitmap bm;
        try {
            bm = android.graphics.Bitmap.createBitmap(old.getWidth(), old.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
        } catch (OutOfMemoryError e) {
            return;
        }
        old.draw(new Canvas(bm));
        android.widget.ImageView iv = new android.widget.ImageView(ac);
        iv.setImageBitmap(bm);
        iv.setScaleType(android.widget.ImageView.ScaleType.MATRIX);
        iv.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(old.getWidth(), old.getHeight());
        lp.leftMargin = -old.getPaddingLeft();
        lp.topMargin = -old.getPaddingTop();
        lp.gravity = android.view.Gravity.TOP | android.view.Gravity.START;
        boolean top = !forward || bp != null;
        if (top) fr.addView(iv, lp);
        else fr.addView(iv, 0, lp);
        Runnable gone = () -> {
            fr.removeView(iv);
            bm.recycle();
        };
        float w = old.getWidth();
        if (bp != null) {
            // the back gesture already showed the shrunk page; it fades away where it is
            iv.setPivotX(bp[2]);
            iv.setPivotY(bp[3]);
            iv.setScaleX(osx < .999f ? osx : bp[0]);
            iv.setScaleY(osx < .999f ? osx : bp[0]);
            iv.setTranslationX(osx < .999f ? otx : bp[1]);
            float rr = dp(ac, 32);
            iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override
                public void getOutline(android.view.View x, android.graphics.Outline o) {
                    o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), rr);
                }
            });
            iv.setClipToOutline(true);
            iv.animate().alpha(0f).setDuration(150).setInterpolator(STD).withEndAction(gone).start();
            return;
        }
        if (forward) {
            // under the new screen, which covers it within 83ms
            iv.animate().translationX(-w * .10f).setDuration(450).setInterpolator(FOESI).withEndAction(gone).start();
        } else {
            iv.animate().translationX(w * .10f).setDuration(450).setInterpolator(FOESI).withEndAction(gone).start();
            android.animation.ObjectAnimator fa = android.animation.ObjectAnimator.ofFloat(iv, android.view.View.ALPHA, 1f, 0f);
            fa.setStartDelay(35);
            fa.setDuration(83);
            fa.setInterpolator(new android.view.animation.LinearInterpolator());
            fa.start();
        }
    }

    /**
     * Predictive back: while the back gesture runs, the screen shrinks toward the edge it's dragged from,
     * like the system back preview; letting go goes back, cancelling springs back.
     * @param ac   the activity
     * @param back the back action
     * @return the callback to register, or null below Android 14
     */
    static android.window.OnBackInvokedCallback back(Activity ac, Runnable back) {
        if (!on || Build.VERSION.SDK_INT < 34) return null;
        return new android.window.OnBackAnimationCallback() {
            private android.view.View page() {
                android.view.ViewGroup ct = ac.findViewById(android.R.id.content);
                return ct == null || ct.getChildCount() == 0 ? null : ct.getChildAt(0);
            }

            @Override
            public void onBackStarted(android.window.BackEvent e) {
                android.view.View p = page();
                if (p != null) {
                    p.setPivotY(p.getHeight() / 2f);
                    p.setPivotX(e.getSwipeEdge() == android.window.BackEvent.EDGE_LEFT ? p.getWidth() : 0);
                    p.setClipToOutline(true);
                    p.setOutlineProvider(new android.view.ViewOutlineProvider() {
                        @Override
                        public void getOutline(android.view.View w, android.graphics.Outline o) {
                            o.setRoundRect(0, 0, w.getWidth(), w.getHeight(), dp(ac, 32) * (1 - w.getScaleX()) / .1f);
                        }
                    });
                }
            }

            @Override
            public void onBackProgressed(android.window.BackEvent e) {
                android.view.View p = page();
                if (p == null) return;
                float f = STD.getInterpolation(e.getProgress());
                float sc = 1f - .1f * f;
                p.setScaleX(sc);
                p.setScaleY(sc);
                p.setTranslationX(dp(ac, 24) * f * (e.getSwipeEdge() == android.window.BackEvent.EDGE_LEFT ? 1 : -1));
                p.invalidateOutline();
            }

            @Override
            public void onBackCancelled() {
                android.view.View p = page();
                if (p != null) p.animate().scaleX(1f).scaleY(1f).translationX(0f).setDuration(150).setInterpolator(STD)
                        .withEndAction(() -> p.setClipToOutline(false)).start();
            }

            @Override
            public void onBackInvoked() {
                android.view.View p = page();
                backPage = p == null || p.getScaleX() >= .999f ? null
                        : new float[]{p.getScaleX(), p.getTranslationX(), p.getPivotX(), p.getPivotY()};
                try {
                    back.run();
                } finally {
                    backPage = null;
                }
                if (p != null && p.isAttachedToWindow()) {
                    p.setScaleX(1f);
                    p.setScaleY(1f);
                    p.setTranslationX(0f);
                    p.setClipToOutline(false);
                }
            }
        };
    }

    /**
     * Moves the screen with the keyboard frame by frame, instead of jumping when it has finished opening.
     * @param fr the root frame that takes the system bar and keyboard insets as padding
     */
    static void ime(android.view.View fr) {
        if (!on) return;
        fr.setWindowInsetsAnimationCallback(new android.view.WindowInsetsAnimation.Callback(
                android.view.WindowInsetsAnimation.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            @Override
            public void onPrepare(android.view.WindowInsetsAnimation a) {
                if ((a.getTypeMask() & android.view.WindowInsets.Type.ime()) != 0) fr.setTag(IME_TAG, Boolean.TRUE);
            }

            @Override
            public android.view.WindowInsets onProgress(android.view.WindowInsets in,
                    java.util.List<android.view.WindowInsetsAnimation> run) {
                android.graphics.Insets b = in.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.ime());
                fr.setPadding(b.left, b.top, b.right, b.bottom);
                bottom(fr, b.bottom);
                return in;
            }

            @Override
            public void onEnd(android.view.WindowInsetsAnimation a) {
                if ((a.getTypeMask() & android.view.WindowInsets.Type.ime()) == 0) return;
                fr.setTag(IME_TAG, null);
                fr.requestApplyInsets();
            }
        });
    }

    /**
     * Tells if the keyboard is moving, so the insets listener leaves the padding to {@link #ime}.
     * @param fr the root frame
     * @return true while the keyboard animates
     */
    static boolean imeBusy(android.view.View fr) {
        return on && fr.getTag(IME_TAG) != null;
    }

    /**
     * The typing indicator: three dots in a small bubble that rise and brighten one after another.
     * @param cx any context
     * @return the indicator
     */
    static android.view.View dots(Context cx) {
        android.view.View v = new android.view.View(cx) {
            private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                float r = dp(getContext(), 3.5f), gap = dp(getContext(), 11), rise = dp(getContext(), 3);
                float cx0 = getWidth() / 2f - gap, cy = getHeight() / 2f;
                long t = android.os.SystemClock.uptimeMillis();
                for (int k = 0; k < 3; k++) {
                    double ph = ((t % 900) / 900.0 - k * .18) * 2 * Math.PI;
                    float w = (float) Math.max(0, Math.sin(ph));
                    pt.setColor(UiHelper.DIM);
                    pt.setAlpha(Math.round(255 * (.45f + .55f * w)));
                    c.drawCircle(cx0 + k * gap, cy - rise * w, r, pt);
                }
                if (isShown()) postInvalidateOnAnimation();
            }
        };
        android.widget.FrameLayout bx = new android.widget.FrameLayout(cx);
        bx.setBackground(round(cx, SURF_HIGH, 20));
        bx.addView(v, new android.widget.FrameLayout.LayoutParams(dp(cx, 52), dp(cx, 36)));
        return bx;
    }

    /**
     * Messages (fork): the small moving dots in front of "typing" in the chat list.
     * @param cx any context
     * @return the dots, 20 x 12 dp
     */
    static android.view.View typingMark(Context cx) {
        android.view.View v = new android.view.View(cx) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                float r = dp(getContext(), 2.2f), gap = dp(getContext(), 6.5f), rise = dp(getContext(), 2);
                float x0 = getWidth() / 2f - gap, y = getHeight() / 2f;
                long t = android.os.SystemClock.uptimeMillis();
                for (int k = 0; k < 3; k++) {
                    double phase = ((t % 900) / 900.0 - k * .18) * 2 * Math.PI;
                    float wave = (float) Math.max(0, Math.sin(phase));
                    paint.setColor(UiHelper.PRIMARY);
                    paint.setAlpha(Math.round(255 * (.45f + .55f * wave)));
                    c.drawCircle(x0 + k * gap, y - rise * wave, r, paint);
                }
                if (isShown()) postInvalidateOnAnimation();
            }
        };
        v.setLayoutParams(new android.view.ViewGroup.LayoutParams(dp(cx, 20), dp(cx, 12)));
        v.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }

    /**
     * Messages (fork): the RCS mark on a chat list avatar: the "speaking corner" badge on the bottom right, a
     * rounded badge whose bottom-left corner points back at the avatar, with two short lines in it, ringed in
     * the list colour.
     * @param cx     any context
     * @param avatar the avatar view (it keeps its size)
     * @return the avatar with the badge
     */
    static android.view.View rcsBadge(Context cx, android.view.View avatar) {
        android.widget.FrameLayout frame = new android.widget.FrameLayout(cx) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Path path = new android.graphics.Path();

            @Override
            protected void dispatchDraw(Canvas c) {
                super.dispatchDraw(c);
                android.view.View child = getChildAt(0);
                if (child == null) return;
                float size = dp(getContext(), 16), ring = dp(getContext(), 2);
                float x = child.getRight() - size / 2, y = child.getBottom() - size / 2;
                speakingCorner(c, x, y, size / 2 + ring, SURF);
                speakingCorner(c, x, y, size / 2, UiHelper.PRIMARY);
                paint.setColor(ON_PRI);
                float line = dp(getContext(), 1.4f);
                c.drawRoundRect(x - size * .2f, y - size * .08f - line / 2, x + size * .2f, y - size * .08f + line / 2, line, line, paint);
                c.drawRoundRect(x - size * .2f, y + size * .1f - line / 2, x + size * .06f, y + size * .1f + line / 2, line, line, paint);
            }

            /** The rounded badge with a square bottom-left corner, centred on (x, y), half size h. */
            private void speakingCorner(Canvas c, float x, float y, float h, int color) {
                path.reset();
                path.moveTo(x - h, y + h);
                path.lineTo(x - h, y);
                path.arcTo(x - h, y - h, x + h, y + h, 180, 270, false);
                path.close();
                paint.setColor(color);
                c.drawPath(path, paint);
            }
        };
        // the avatar fills the slot the list gives it, and the badge sits inside the avatar's square
        frame.addView(avatar, new android.widget.FrameLayout.LayoutParams(-1, -1));
        return frame;
    }

    /** The long-press reaction bar: a raised pill like in the video. */
    static void reactBar(android.widget.LinearLayout rb) {
        if (!on) return;
        Context cx = rb.getContext();
        rb.setBackground(round(cx, dark ? SURF_TOP : SURF, 100));
        rb.setElevation(dp(cx, 3));
        rb.setPadding(dp(cx, 6), dp(cx, 2), dp(cx, 6), dp(cx, 2));
    }

    /** One emoji of the reaction bar; my current reaction gets a tonal circle. */
    static void reactCell(android.widget.TextView tv, boolean me) {
        Context cx = tv.getContext();
        android.graphics.drawable.GradientDrawable g = oval(me ? SEC_C : 0);
        tv.setBackground(ripple(g, oval(0xffffffff)));
        size(tv, 22);
    }

    // ---------------------------------------------------------------- settings-style pages

    private static final int CARD_TAG = 0x7f0f0012;

    /**
     * Material 3 page body: rows sit in rounded cards on the surfaceContainer background, grouped
     * between section headers (20dp outer corners, 4dp between rows of a group, 2dp gaps). Rows added
     * later (e.g. SIM lines loaded on a worker) get styled too.
     * @param bd the page body column
     * @return the same column
     */
    static android.widget.LinearLayout cards(android.widget.LinearLayout bd) {
        if (!on) return bd;
        flat = true;
        Context cx = bd.getContext();
        bd.setPadding(dp(cx, 16), 0, dp(cx, 16), dp(cx, 32));
        bd.setClipToPadding(false);
        bd.setClipToPadding(false);
        Runnable redo = () -> restyle(bd);
        bd.setOnHierarchyChangeListener(new android.view.ViewGroup.OnHierarchyChangeListener() {
            @Override
            public void onChildViewAdded(android.view.View p, android.view.View c) {
                bd.removeCallbacks(redo);
                bd.post(redo);
            }

            @Override
            public void onChildViewRemoved(android.view.View p, android.view.View c) {
                bd.removeCallbacks(redo);
                bd.post(redo);
            }
        });
        restyle(bd);
        return bd;
    }

    /** True for a row that belongs in a card: a horizontal clickable / switch row or a nested row list. */
    private static boolean rowish(android.view.View v) {
        if (v.getVisibility() == android.view.View.GONE) return false;
        if (v instanceof android.widget.EditText) return true;
        if (v instanceof android.widget.TextView) return false;
        if (v instanceof android.widget.LinearLayout) {
            android.widget.LinearLayout l = (android.widget.LinearLayout) v;
            if (l.getOrientation() == android.widget.LinearLayout.HORIZONTAL) return true;
            return l.getChildCount() > 0 && l.isClickable();
        }
        return false;
    }

    /** The nearest sibling that shows something: skips gone views and empty containers. */
    private static android.view.View near(android.widget.LinearLayout bd, int k, int dir) {
        for (int q = k + dir; q >= 0 && q < bd.getChildCount(); q += dir) {
            android.view.View v = bd.getChildAt(q);
            if (v.getVisibility() == android.view.View.GONE) continue;
            if (v instanceof android.view.ViewGroup && !(v instanceof android.widget.EditText)
                    && ((android.view.ViewGroup) v).getChildCount() == 0) continue;
            return v;
        }
        return null;
    }

    private static boolean heading(android.view.View v) {
        return v instanceof android.widget.TextView && v.isAccessibilityHeading();
    }

    /** True while the page being built is a flat settings-style page (see {@link #cards}). */
    static boolean flat;
    /** Set by a flat page that keeps the small title in its top bar (e.g. Start new conversation). */
    static boolean small;

    /**
     * Finishes a screen before it shows: a flat settings page gets the surface background w/o the sheet and a
     * large title under the back arrow.
     * @param content the screen content
     */
    static void frame(android.view.View content) {
        boolean fl = flat, sm = small;
        flat = false;
        small = false;
        content.setTag(FLAT_TAG, fl ? Boolean.TRUE : null);
        if (!on || !fl || sm || !(content instanceof android.widget.LinearLayout)) return;
        android.widget.LinearLayout cl = (android.widget.LinearLayout) content;
        if (cl.getChildCount() == 0 || !(cl.getChildAt(0) instanceof android.widget.LinearLayout)) return;
        android.widget.LinearLayout br = (android.widget.LinearLayout) cl.getChildAt(0);
        android.widget.TextView tt = null;
        for (int k = 0; k < br.getChildCount(); k++) {
            if (br.getChildAt(k) instanceof android.widget.TextView && !(br.getChildAt(k) instanceof UiHelper.Press)) {
                tt = (android.widget.TextView) br.getChildAt(k);
            }
        }
        if (tt == null || tt.getText().length() == 0 || br.getChildCount() < 2) return;
        Context cx = cl.getContext();
        android.widget.TextView big = UiHelper.line(cx, tt.getText(), UiHelper.TEXT, false);
        size(big, 32);
        big.setAccessibilityHeading(true);
        big.setPadding(dp(cx, 4), dp(cx, 24), dp(cx, 4), dp(cx, 24));
        tt.setVisibility(android.view.View.INVISIBLE);
        tt.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        android.view.View sc = cl.getChildAt(1);
        if (sc instanceof android.widget.ScrollView && ((android.widget.ScrollView) sc).getChildCount() > 0
                && ((android.widget.ScrollView) sc).getChildAt(0) instanceof android.widget.LinearLayout) {
            ((android.widget.LinearLayout) ((android.widget.ScrollView) sc).getChildAt(0)).addView(big, 0);
        } else {
            cl.addView(big, 1);
        }
    }

    /** Tells if a screen is a flat settings page. */
    static boolean flat(android.view.View content) {
        return on && content != null && content.getTag(FLAT_TAG) != null;
    }

    private static final int FLAT_TAG = 0x7f0f0013;
    private static final int NOTE_TAG = 0x7f0f0015;

    private static void restyle(android.widget.LinearLayout bd) {
        Context cx = bd.getContext();
        int n = bd.getChildCount();
        float big = dp(cx, 20), small = dp(cx, 4);
        for (int k = 0; k < n; k++) {
            android.view.View v = bd.getChildAt(k);
            android.view.ViewGroup.LayoutParams lp0 = v.getLayoutParams();
            if (!(lp0 instanceof android.view.ViewGroup.MarginLayoutParams)) continue;
            android.view.ViewGroup.MarginLayoutParams lp = (android.view.ViewGroup.MarginLayoutParams) lp0;
            if (heading(v)) {
                android.widget.TextView t = (android.widget.TextView) v;
                t.setPadding(dp(cx, 20), dp(cx, 20), dp(cx, 20), dp(cx, 6));
                t.setBackground(null);
                continue;
            }
            if (v instanceof android.widget.TextView && !(v instanceof android.widget.EditText)
                    && !(v instanceof UiHelper.Press) && v.getTag(NOTE_TAG) == null) {
                android.widget.TextView t = (android.widget.TextView) v;
                if (t.getCurrentTextColor() != UiHelper.ERROR) t.setTextColor(UiHelper.DIM);
                size(t, 14);
                CharSequence tx = t.getText();
                if (tx != null && tx.toString().contains("SMS/MMS")) t.setText(tx.toString().replace("SMS/MMS", "SMS/\u2060MMS"));
                t.setTag(NOTE_TAG, Boolean.TRUE);
            }
            if (v.getTag(NOTE_TAG) != null) {
                lp.topMargin = dp(cx, 8);
                lp.bottomMargin = dp(cx, 4);
                lp.leftMargin = dp(cx, 20);
                lp.rightMargin = dp(cx, 20);
                v.setLayoutParams(lp);
                continue;
            }
            if (v instanceof android.view.ViewGroup && ((android.view.ViewGroup) v).getChildCount() == 0) {
                lp.topMargin = 0;
                v.setLayoutParams(lp);
                continue;
            }
            if (v instanceof android.widget.LinearLayout && !v.isClickable()
                    && ((android.widget.LinearLayout) v).getOrientation() == android.widget.LinearLayout.VERTICAL) {
                android.widget.LinearLayout sub = (android.widget.LinearLayout) v;
                boolean rows = false;
                for (int q = 0; q < sub.getChildCount(); q++) rows |= rowish(sub.getChildAt(q));
                if (rows) {
                    if (sub.getTag(CARD_TAG) == null) {
                        sub.setTag(CARD_TAG, Boolean.TRUE);
                        Runnable re = () -> restyle(sub);
                        sub.setOnHierarchyChangeListener(new android.view.ViewGroup.OnHierarchyChangeListener() {
                            @Override
                            public void onChildViewAdded(android.view.View p, android.view.View c) {
                                sub.removeCallbacks(re);
                                sub.post(re);
                            }

                            @Override
                            public void onChildViewRemoved(android.view.View p, android.view.View c) {
                                sub.removeCallbacks(re);
                                sub.post(re);
                            }
                        });
                    }
                    restyle(sub);
                    continue;
                }
            }
            if (!rowish(v)) continue;
            android.view.View pv = near(bd, k, -1), nv = near(bd, k, 1);
            boolean first = pv == null || !rowish(pv);
            boolean last = nv == null || !rowish(nv);
            boolean tap = v.isClickable() || v.hasOnClickListeners();
            Drawable old = v.getBackground();
            if (v instanceof android.widget.EditText) {
                v.setBackground(round(cx, CARD, 16));
                v.setPadding(dp(cx, 16), dp(cx, 16), dp(cx, 16), dp(cx, 16));
                lp.leftMargin = dp(cx, 16);
                lp.rightMargin = dp(cx, 16);
                lp.topMargin = first ? (pv == null ? dp(cx, 8) : dp(cx, 8)) : dp(cx, 4);
                v.setLayoutParams(lp);
                continue;
            }
            float tr = first ? dp(cx, 24) : dp(cx, 4), brd = last ? dp(cx, 24) : dp(cx, 4);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setColor(CARD);
            g.setCornerRadii(new float[]{tr, tr, tr, tr, brd, brd, brd, brd});
            if (old == null || v.getTag(CARD_TAG) != null) {
                v.setBackground(tap ? ripple(g, null) : g);
                v.setTag(CARD_TAG, Boolean.TRUE);
            }
            if (v.getMinimumHeight() < dp(cx, 64)) v.setMinimumHeight(dp(cx, 64));
            v.setPadding(dp(cx, 20), Math.max(v.getPaddingTop(), dp(cx, 10)), dp(cx, 16), Math.max(v.getPaddingBottom(), dp(cx, 10)));
            lp.topMargin = first ? (pv == null ? dp(cx, 4) : dp(cx, 12)) : dp(cx, 2);
            lp.bottomMargin = 0;
            lp.leftMargin = 0;
            lp.rightMargin = 0;
            v.setLayoutParams(lp);
        }
    }

    // ---------------------------------------------------------------- indicators, icons, onboarding

    /**
     * Draws the Material pull-to-refresh indicator: a raised circle w/ a progress arc that follows the pull,
     * then spins while busy.
     */
    static void pull(Canvas c, android.view.View v, boolean busy, float f, int scrollY) {
        Context cx = v.getContext();
        float r = dp(cx, 20), cy = scrollY + dp(cx, 16) + r * (busy ? 1 : Math.min(1, f * 1.2f)), x = v.getWidth() / 2f;
        Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        pt.setColor(SURF_HIGH);
        pt.setShadowLayer(dp(cx, 3), 0, dp(cx, 1), 0x40000000);
        c.drawCircle(x, cy, r, pt);
        pt.clearShadowLayer();
        pt.setStyle(Paint.Style.STROKE);
        pt.setStrokeWidth(dp(cx, 3));
        pt.setStrokeCap(Paint.Cap.ROUND);
        pt.setColor(UiHelper.PRIMARY);
        float ir = dp(cx, 9);
        RectF o = new RectF(x - ir, cy - ir, x + ir, cy + ir);
        if (busy) {
            long t = android.os.SystemClock.uptimeMillis();
            float ph = (t % 1333) / 1333f;
            c.drawArc(o, ph * 360f - 90, 30 + 240 * (float) (0.5 - 0.5 * Math.cos(ph * 2 * Math.PI)), false, pt);
        } else {
            pt.setAlpha(Math.round(255 * Math.min(1, .3f + f)));
            c.drawArc(o, -90, 300 * f, false, pt);
        }
    }

    /** An indeterminate circular progress indicator view (48dp). */
    static android.view.View spinner(Context cx) {
        android.view.View v = new android.view.View(cx) {
            private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                float s = Math.min(getWidth(), getHeight()) / 24f;
                int sv = c.save();
                c.translate((getWidth() - 24 * s) / 2f, (getHeight() - 24 * s) / 2f);
                c.scale(s, s);
                spin(c, pt, UiHelper.PRIMARY, 255);
                c.restoreToCount(sv);
                if (isShown()) postInvalidateOnAnimation();
            }
        };
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(dp(cx, 40), dp(cx, 40)));
        return v;
    }

    /**
     * A Material icon as a bitmap, e.g. for notification actions.
     * @param glyph the UiHelper glyph name
     * @param color the ink
     */
    static android.graphics.drawable.Icon icon(Context cx, String glyph, int color) {
        int n = dp(cx, 24);
        android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888);
        Path p = Icons.get(glyph);
        if (p != null) {
            Canvas cv = new Canvas(bm);
            cv.scale(n / 24f, n / 24f);
            Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
            pt.setColor(color);
            cv.drawPath(p, pt);
        }
        return android.graphics.drawable.Icon.createWithBitmap(bm);
    }

    /**
     * A contact icon for conversation notifications and launcher shortcuts: an adaptive bitmap (full-bleed
     * color, letter or person icon in the middle) so the system and launcher can mask it to their shape.
     * @param photo the contact photo, or null for the colored fallback
     */
    static android.graphics.drawable.Icon contactIcon(Context cx, String name, String address, android.graphics.Bitmap photo) {
        return contactIcon(cx, name, address, photo, false);
    }

    /**
     * @param adaptive true for a launcher shortcut (full-bleed adaptive bitmap), false for a notification
     *                 person (a circle w/ transparent corners, which notifications show as is)
     */
    static android.graphics.drawable.Icon contactIcon(Context cx, String name, String address, android.graphics.Bitmap photo,
            boolean adaptive) {
        forceLight = adaptive;
        android.graphics.drawable.Icon ad;
        try {
            ad = contactAdaptive(cx, name, address, photo);
        } finally {
            forceLight = false;
        }
        if (adaptive) return ad;
        int n = dp(cx, 64);
        android.graphics.Bitmap full = lastFull;
        android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        pt.setShader(new android.graphics.BitmapShader(full, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP));
        float inset = photo != null ? 0 : full.getWidth() * (18f / 108f);
        android.graphics.Matrix m = new android.graphics.Matrix();
        float sc = n / (full.getWidth() - 2 * inset);
        m.setScale(sc, sc);
        m.preTranslate(-inset, -inset);
        pt.getShader().setLocalMatrix(m);
        cv.drawCircle(n / 2f, n / 2f, n / 2f, pt);
        return android.graphics.drawable.Icon.createWithBitmap(bm);
    }

    private static android.graphics.Bitmap lastFull;
    private static boolean forceLight;

    private static android.graphics.drawable.Icon contactAdaptive(Context cx, String name, String address,
            android.graphics.Bitmap photo) {
        int n = dp(cx, 108);
        android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        if (photo != null) {
            int sd = Math.min(photo.getWidth(), photo.getHeight());
            Rect src = new Rect((photo.getWidth() - sd) / 2, (photo.getHeight() - sd) / 2,
                    (photo.getWidth() + sd) / 2, (photo.getHeight() + sd) / 2);
            if (forceLight) {
                // launchers show only the middle 72 of the 108dp adaptive canvas: put the whole photo there
                // and fill the edge w/ the photo's own average color
                android.graphics.Bitmap one = android.graphics.Bitmap.createScaledBitmap(photo, 1, 1, true);
                cv.drawColor(one.getPixel(0, 0) | 0xff000000);
                int in = Math.round(n * 18f / 108f);
                cv.drawBitmap(photo, src, new Rect(in, in, n - in, n - in), pt);
            } else {
                cv.drawBitmap(photo, src, new Rect(0, 0, n, n), pt);
            }
            lastFull = bm;
            return circular(bm);
        }
        boolean was = dark;
        dark = forceLight ? false : dark(cx);
        int[] c = seedColors(address);
        dark = was;
        cv.drawColor(c[0]);
        pt.setColor(c[1]);
        String s = name == null ? "" : name.trim();
        int q = 0;
        while (q < s.length() && !Character.isLetter(s.codePointAt(q))) q += Character.charCount(s.codePointAt(q));
        if (q < s.length()) {
            String l = new String(Character.toChars(s.codePointAt(q))).toUpperCase(java.util.Locale.ROOT);
            pt.setTextSize(n * .32f);
            pt.setTextAlign(Paint.Align.CENTER);
            pt.setTypeface(android.graphics.Typeface.create(android.graphics.Typeface.DEFAULT, 500, false));
            Rect r = new Rect();
            pt.getTextBounds(l, 0, l.length(), r);
            cv.drawText(l, n / 2f, n / 2f + r.height() / 2f, pt);
        } else {
            Path p = Icons.get("person");
            if (p != null) {
                cv.translate(n * .33f, n * .33f);
                cv.scale(n * .34f / 24f, n * .34f / 24f);
                cv.drawPath(p, pt);
            }
        }
        lastFull = bm;
        return circular(bm);
    }

    /**
     * Turns a full-bleed 108dp icon into an adaptive bitmap that shows a circle in every launcher: only the
     * visible 72dp middle is drawn, as a circle on a transparent background, so a square or squircle mask
     * still leaves a round avatar.
     * @param full the full-bleed bitmap
     * @return the icon
     */
    private static android.graphics.drawable.Icon circular(android.graphics.Bitmap full) {
        // An opaque, full-bleed adaptive bitmap: the launcher cuts it to its icon shape, which is a circle on
        // Pixels. (Transparent corners get filled w/ black, and a plain bitmap gets a white legacy plate.)
        return android.graphics.drawable.Icon.createWithAdaptiveBitmap(full);
    }

    /**
     * Puts a leading icon on a top-level settings row (Material 3 Expressive list item).
     * @param row   the row
     * @param glyph the icon
     * @return the row
     */
    static android.view.View lead(android.view.View row, String glyph) {
        if (!on || !(row instanceof android.widget.LinearLayout)) return row;
        Context cx = row.getContext();
        android.widget.LinearLayout rw = (android.widget.LinearLayout) row;
        android.view.View ic = UiHelper.glyphView(cx, glyph, UiHelper.DIM, 1);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(dp(cx, 24), dp(cx, 24));
        lp.setMarginEnd(dp(cx, 20));
        rw.addView(ic, 0, lp);
        return rw;
    }

    /** An empty spacer that ends one settings group and starts the next. */
    static android.view.View gap(Context cx) {
        android.view.View v = new android.view.View(cx);
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(1, 1));
        android.widget.FrameLayout f = new android.widget.FrameLayout(cx);
        f.addView(v);
        f.setLayoutParams(new android.widget.LinearLayout.LayoutParams(-1, dp(cx, 10)));
        return f;
    }

    /**
     * An action shortcut icon for the launcher: the Material icon on the primary container color, as an
     * adaptive bitmap.
     * @param glyph the icon name
     */
    static android.graphics.drawable.Icon actionIcon(Context cx, String glyph) {
        int n = dp(cx, 108);
        android.graphics.Bitmap bm = android.graphics.Bitmap.createBitmap(n, n, android.graphics.Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(bm);
        cv.drawColor(0xffdde3ff);
        Path p = Icons.get(glyph);
        if (p != null) {
            Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
            pt.setColor(0xff3557b7);
            cv.translate(n * .36f, n * .36f);
            cv.scale(n * .28f / 24f, n * .28f / 24f);
            cv.drawPath(p, pt);
        }
        return circular(bm);
    }

    /** The app icon as a view, for the setup pages (instead of the old pixel logo). */
    static android.view.View logo(Context cx, int sizeDp) {
        android.widget.ImageView iv = new android.widget.ImageView(cx);
        iv.setImageDrawable(cx.getDrawable(R.mipmap.ic_messages));
        iv.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        iv.setLayoutParams(new android.widget.LinearLayout.LayoutParams(dp(cx, sizeDp), dp(cx, sizeDp)));
        return iv;
    }

    /**
     * The transport class of a message for the chat's switch markers.
     * @param xp the message's wire (Db.WSMS ... Db.WMLS)
     * @return 1 SMS/MMS, 2 RCS, 3 encrypted RCS, 0 unknown
     */
    static int wire(int xp) {
        return xp == Db.WSMS || xp == Db.WMMS ? 1 : xp == Db.WRCS ? 2 : xp == Db.WETF || xp == Db.WMLS ? 3 : 0;
    }

    /**
     * The centered line where a 1:1 chat changes transport: "SMS/MMS", "RCS chat", or "RCS chat" w/ a lock
     * when it's end-to-end encrypted.
     * @param cx any context
     * @param tk the class from {@link #wire}
     * @return the line
     */
    static android.view.View wireLine(Context cx, int tk, String name) {
        android.widget.LinearLayout rw = UiHelper.across(cx);
        rw.setGravity(android.view.Gravity.CENTER);
        rw.setPadding(0, dp(cx, 12), 0, dp(cx, 4));
        if (tk == 3) rw.addView(lockMark(cx));
        String nm = name == null || name.isEmpty() ? "" : " with " + name;
        android.widget.TextView tv = UiHelper.text(cx, tk == 1 ? "Texting" + nm + " (SMS/MMS)" : "RCS chat" + nm,
                UiHelper.DIM, false);
        tv.setGravity(android.view.Gravity.CENTER);
        label(tv);
        rw.addView(tv);
        rw.setContentDescription(tk == 1 ? "Text messages, SMS or MMS" : tk == 3 ? "End-to-end encrypted RCS chat" : "RCS chat");
        rw.setLayoutParams(new android.widget.LinearLayout.LayoutParams(-1, -2));
        return rw;
    }

    /**
     * Receipt marks beside a sent bubble: one outlined check circle = sent, two outlined = delivered, two filled =
     * read.
     * @param cx    any context
     * @param state 1 sent, 2 delivered, 3 read
     * @return the view (16dp tall)
     */
    static android.view.View receipt(Context cx, int state) {
        return receipt(cx, state, UiHelper.DIM, UiHelper.DEEP, 15);
    }

    /**
     * Messages (fork): the same receipt marks in any color and size, e.g. inside a bubble (Classic bubble style).
     * @param cx     any context
     * @param state  1 sent, 2 delivered, 3 read
     * @param color  the marks' color
     * @param behind the color behind them (the ring between two circles, the check on a filled circle)
     * @param sizeDp the height of one circle, in dp
     * @return the view
     */
    static android.view.View receipt(Context cx, int state, int color, int behind, float sizeDp) {
        int size = dp(cx, sizeDp), step = Math.round(size * .6f), count = state == 1 ? 1 : 2;
        boolean filled = state == 3;
        android.view.View v = new android.view.View(cx) {
            private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final Path check = new Path();

            @Override
            protected void onDraw(Canvas c) {
                float r = size / 2f - dp(cx, 1), stroke = dp(cx, 1.4f) * Math.min(1f, size / (float) dp(cx, 15));
                for (int k = 0; k < count; k++) {
                    float cx0 = size / 2f + k * step, cy0 = getHeight() / 2f;
                    // a ring of chat background around the front circle keeps the two apart where they overlap
                    pt.setStyle(Paint.Style.FILL);
                    pt.setColor(behind);
                    if (k > 0) c.drawCircle(cx0, cy0, r + stroke, pt);
                    pt.setColor(color);
                    if (filled) c.drawCircle(cx0, cy0, r, pt);
                    else {
                        pt.setStyle(Paint.Style.STROKE);
                        pt.setStrokeWidth(stroke);
                        c.drawCircle(cx0, cy0, r - stroke / 2, pt);
                    }
                    check.reset();
                    check.moveTo(cx0 - r * .45f, cy0 + r * .02f);
                    check.lineTo(cx0 - r * .1f, cy0 + r * .38f);
                    check.lineTo(cx0 + r * .48f, cy0 - r * .32f);
                    pt.setStyle(Paint.Style.STROKE);
                    pt.setStrokeWidth(stroke);
                    pt.setStrokeCap(Paint.Cap.ROUND);
                    pt.setStrokeJoin(Paint.Join.ROUND);
                    pt.setColor(filled ? behind : color);
                    c.drawPath(check, pt);
                }
            }
        };
        v.setContentDescription(state == 3 ? "Read" : state == 2 ? "Delivered" : "Sent");
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(size + (count - 1) * step, size));
        return v;
    }

    /** A small lock icon (14dp) w/ a 4dp gap after it, e.g. before an encrypted message's time. */
    static android.view.View lockMark(Context cx) {
        android.view.View lk = new android.view.View(cx) {
            private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);

            @Override
            protected void onDraw(Canvas c) {
                Path p = Icons.get("lock");
                if (p == null) return;
                float s = getWidth() / 24f;
                c.scale(s, s);
                pt.setColor(UiHelper.DIM);
                c.drawPath(p, pt);
            }
        };
        lk.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(dp(cx, 13), dp(cx, 13));
        lp.setMarginEnd(dp(cx, 4));
        lk.setLayoutParams(lp);
        return lk;
    }

    /**
     * Turns the raw result of a check for new messages into one plain sentence for the chat list.
     * @param r the result, "line: text" parts joined by "; "
     * @return the message, or "" when every line is fine
     */
    static String pullError(String r) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (String part : r.split("; ")) {
            String t = part.replaceFirst("^\\+?[0-9 ()-]{6,}:\\s*", "").trim();
            String l = t.toLowerCase(java.util.Locale.ROOT);
            if (l.matches(".*pull ok, [0-9]+ message\\(s\\).*")) continue;
            if (l.contains("no usable rcs token") || l.contains("no registration")) {
                out.add("RCS isn't connected right now, so new RCS messages can't be checked. Texts still arrive.");
            } else if (l.contains("default sms app")) {
                out.add("Set Messages as your default SMS app to get messages.");
            } else if (l.contains("unknownhost") || l.contains("unable to resolve host") || l.contains("timeout")
                    || l.contains("timed out") || l.contains("network") || l.contains("connect")) {
                out.add("No connection. Check your internet, then pull down to try again.");
            } else {
                out.add("Couldn't check for new RCS messages. Pull down to try again.");
            }
        }
        return String.join(" ", out);
    }

    /**
     * A Material 3 notice card for the top of a list: an info icon and one line of text.
     * @param cx any context
     * @param s  the text
     * @return the card
     */
    static android.view.View banner(Context cx, String s) {
        return banner(cx, s, "info", UiHelper.DIM);
    }

    /**
     * A Material 3 notice card w/ a chosen icon, such as a warning sign for an error.
     * @param cx any context
     * @param s  the text
     * @param g  the glyph name
     * @param c  the glyph color
     * @return the card
     */
    static android.view.View banner(Context cx, String s, String g, int c) {
        android.widget.LinearLayout rw = UiHelper.across(cx);
        rw.setGravity(android.view.Gravity.CENTER_VERTICAL);
        rw.setBackground(round(cx, SURF_HIGH, 16));
        rw.setTag(CARD_TAG, Boolean.TRUE); // on a settings page the card color and group corners replace this
        rw.setPadding(dp(cx, 16), dp(cx, 14), dp(cx, 16), dp(cx, 14));
        android.view.View ic = UiHelper.glyphView(cx, g, c, 1);
        android.widget.LinearLayout.LayoutParams ip = new android.widget.LinearLayout.LayoutParams(dp(cx, 24), dp(cx, 24));
        ip.setMarginEnd(dp(cx, 16));
        rw.addView(ic, ip);
        android.widget.TextView tv = UiHelper.text(cx, s, UiHelper.TEXT, false);
        size(tv, 14);
        rw.addView(tv, new android.widget.LinearLayout.LayoutParams(0, -2, 1f));
        android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(dp(cx, 8), dp(cx, 4), dp(cx, 8), dp(cx, 8));
        rw.setLayoutParams(lp);
        return rw;
    }

    // ---------------------------------------------------------------- chat list

    /**
     * The empty chat list: a rounded card w/ a line of text and a Start chat button.
     * @param cx any context
     * @param go the Start chat action
     * @return the card, centered in its frame, hidden at first
     */
    static android.view.View empty(Context cx, Runnable go) {
        return empty(cx, "Once you start a new conversation, you'll see it listed here", go);
    }

    /**
     * An empty list card w/ a line of text, and a Start chat button when {@code go} is set.
     * @param cx any context
     * @param s  the text
     * @param go the Start chat action, or null for no button
     * @return the card, centered in its frame, hidden at first
     */
    static android.view.View empty(Context cx, String s, Runnable go) {
        android.widget.LinearLayout cd = UiHelper.column(cx);
        cd.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        cd.setBackground(round(cx, SURF_HIGH, 28));
        cd.setPadding(dp(cx, 24), dp(cx, 28), dp(cx, 24), dp(cx, go == null ? 28 : 24));
        android.widget.TextView tx = UiHelper.text(cx, s, UiHelper.DIM, false);
        size(tx, 16);
        tx.setGravity(android.view.Gravity.CENTER);
        cd.addView(tx, new android.widget.LinearLayout.LayoutParams(-1, -2));
        if (go != null) {
            UiHelper.Press b = efab(cx, "Start chat", "chat", go);
            android.widget.LinearLayout.LayoutParams bp = new android.widget.LinearLayout.LayoutParams(-2, -2);
            bp.topMargin = dp(cx, 20);
            cd.addView(b, bp);
        }
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(-1, -2,
                android.view.Gravity.CENTER);
        lp.setMargins(dp(cx, 36), 0, dp(cx, 36), dp(cx, 24));
        cd.setLayoutParams(lp);
        cd.setVisibility(android.view.View.GONE);
        return cd;
    }

    /**
     * Changes the text of a card from {@link #empty(Context, String, Runnable)}.
     * @param card the card
     * @param s    the new text
     */
    static void emptyText(android.view.View card, CharSequence s) {
        ((android.widget.TextView) ((android.view.ViewGroup) card).getChildAt(0)).setText(s);
    }

    /** A picked chat row in selection mode: a secondaryContainer pill. */
    static void picked(android.view.View rw) {
        rw.setBackground(ripple(round(rw.getContext(), SEC_C, 100), null));
    }

    /** Chat list padding: 8dp around the pill rows, room for the Start chat button at the end. */
    static void listPad(android.view.View box) {
        if (!on) return;
        Context cx = box.getContext();
        box.setPadding(dp(cx, 8), dp(cx, 8), dp(cx, 8), dp(cx, 96));
    }

    /** Swipe backgrounds: pill shaped, archive in secondaryContainer, delete in the error container. */
    static void swipe(android.widget.TextView start, android.widget.TextView end) {
        if (!on) return;
        Context cx = start.getContext();
        int errC = dark ? 0xff93000a : 0xffffdad6, onErrC = dark ? 0xffffdad6 : 0xff410002;
        start.setBackground(round(cx, SEC_C, 100));
        start.setTextColor(ON_SEC_C);
        end.setBackground(round(cx, errC, 100));
        end.setTextColor(onErrC);
        for (android.widget.TextView t : new android.widget.TextView[]{start, end}) {
            t.setTypeface(medium());
            size(t, 14);
            t.setPadding(dp(cx, 24), 0, dp(cx, 24), 0);
        }
    }

    /**
     * Paints the window frame: the top bar color, with the strip under the content (the nav bar area) in
     * the sheet color so the sheet looks like it runs to the bottom edge.
     * @param fr the root frame
     * @param h  the bottom inset in px
     */
    static void bottom(android.view.View fr, int h) {
        if (!on) return;
        if (fr instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) fr;
            for (int k = 0; k < g.getChildCount(); k++) {
                if (flat(g.getChildAt(k))) {
                    fr.setBackgroundColor(PAGE);
                    return;
                }
            }
        }
        android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(new Drawable[]{
                new android.graphics.drawable.ColorDrawable(UiHelper.DEEP), new android.graphics.drawable.ColorDrawable(SURF)});
        ld.setLayerGravity(1, android.view.Gravity.BOTTOM | android.view.Gravity.FILL_HORIZONTAL);
        ld.setLayerHeight(1, Math.max(h, 0));
        fr.setBackground(ld);
    }

    /**
     * Gives a view the Material You sheet look: the surface color, rounded top corners that clip the content.
     * @param v the content frame under the top bar
     */
    static void sheet(android.view.View v) {
        if (!on) return;
        Context cx = v.getContext();
        float r = dp(cx, 28);
        v.setBackground(new Sheet(cx, SURF));
        v.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View w, android.graphics.Outline o) {
                o.setRoundRect(0, 0, w.getWidth(), w.getHeight() + Math.round(r), r);
            }
        });
        v.setClipToOutline(true);
    }

    /**
     * A rounded sheet: the content surface that sits under the top bar, rounded at the top.
     */
    static final class Sheet extends Drawable {
        private final Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float r;

        /**
         * @param cx   any context
         * @param fill the sheet color
         */
        Sheet(Context cx, int fill) {
            pt.setColor(fill);
            r = 28 * cx.getResources().getDisplayMetrics().density;
        }

        @Override
        public void draw(Canvas c) {
            Rect b = getBounds();
            Path p = new Path();
            p.addRoundRect(new RectF(b), new float[]{r, r, r, r, 0, 0, 0, 0}, Path.Direction.CW);
            c.drawPath(p, pt);
        }

        @Override
        public void setAlpha(int a) {
            pt.setAlpha(a);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            pt.setColorFilter(cf);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }
}
