// SPDX-License-Identifier: GPL-3.0-or-later
// Messages (fork): the What's New page, and its card at the top of Settings.
package dev.oddbyte.jivingjibe;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.Shader;
import android.os.SystemClock;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Consumer;

/**
 * Messages (fork): tells what changed in this version, in Material 3 cards w/ slowly turning shapes. Everything takes
 * the system's colors, and nothing moves when animations are off in Android's settings.
 * <p>
 * For a new release: move {@link #HIGHLIGHTS} and {@link #FIXES}, shortened, into {@link #EARLIER} under the version
 * they came out in, then write the new ones. The version on top is read from the app itself. The "New" mark comes back
 * by itself when the text changes.
 */
final class WhatsNew {
    private static final String SEEN = "whats_new_seen";
    /** Holds the version the card is hidden for, or {@link #ALWAYS}. */
    private static final String HIDDEN = "whats_new_hidden";
    private static final String ALWAYS = "always";
    private static final String RELEASES = "https://github.com/kururin625/RCS-Messages/releases";

    /** One line that sums the version up. */
    private static final String TAGLINE = "New bubbles, more privacy and a lot of fixes";

    /** Something new: the icon, the title, a sentence, and the settings page that has it (or null). */
    private static final String[][] HIGHLIGHTS = {
        {"chat", "Pick your bubbles", "Classic shows the time inside every bubble. Minimal keeps them clean.", "bubbles"},
        {"group", "New conversation page", "Tap a contact to open the chat, or pick several people for a group.", null},
        {"search", "Search everything", "Find messages, photos and links in all chats, and jump right to them.", null},
        {"group", "Group chats with mixed phones", "A new group works over RCS when not every phone in it supports group encryption.", null},
        {"location-off", "Photos without the place", "Photos and videos you send no longer tell where they were taken.", "priv"},
        {"download", "Files from strangers wait", "RCS files from people who aren't in your contacts only download when you tap them.", null},
        {"lock", "Stricter encryption", "Nobody else can get into an encrypted 1:1 chat, and people who join an encrypted group show up in the chat.", null},
    };

    private static final String[] FIXES = {
        "Pictures shared to one person can't end up in another chat anymore.",
        "A deleted chat that gets a new message isn't erased after 30 days anymore.",
        "Picture messages with unusual text encodings aren't lost anymore.",
        "On Android 12 and 13, received picture and RCS messages show up now.",
        "A missing contact photo doesn't crash the app anymore.",
        "Scheduled messages don't get stuck when the app closes while sending.",
        "You can add people to groups you made, and Details shows who's really in them.",
        "A scheduled message only shows in its own chat.",
        "Blocking someone also blocks their RCS messages.",
        "A slow download doesn't hold up your other messages.",
        "A badly made message can't freeze RCS anymore.",
        "The Register button tries right away instead of waiting.",
    };

    /** Older versions, newest first: the version, then its lines. */
    private static final String[][] EARLIER = {
        {"1.2.1", "The chat list shows up almost instantly."},
        {"1.2.0", "Swipe left in a chat to see when each message was sent.", "Message colors, for the whole app or one chat.",
            "Bubble tails, and a black and white app icon.", "Verify encryption with a safety code.",
            "Links, email addresses and phone numbers open with a tap."},
        {"1.1.0", "Animations all over the app.", "Choose what swiping a chat left or right does.",
            "Reactions and typing indicators in encrypted chats.", "RCS renews its daily sign-in by itself."},
        {"1.0.0", "End-to-end encryption with iPhones, also for pictures and files.", "Manage group chats: add, remove, leave and rename.",
            "RCS badges and typing dots in the chat list."},
    };

    /** Set when the page is opened by a tap, so its cards come in one after the other (not when it's only redrawn). */
    private static boolean entering;

    private WhatsNew() {
    }

    // ------------------------------------------------------------------ the card in Settings

    /** Tells if the card shows in Settings: not hidden for good, and not hidden for the installed version. */
    static boolean shown(Context cx) {
        String hidden = cx.getSharedPreferences(Cid.PRF, 0).getString(HIDDEN, "");
        return !hidden.equals(ALWAYS) && !hidden.equals(version(cx));
    }

    /** Hides the card until the next update. */
    static void hideForThisUpdate(Context cx) {
        cx.getSharedPreferences(Cid.PRF, 0).edit().putString(HIDDEN, version(cx)).apply();
    }

    /** Shows the card again, or hides it for good. */
    static void show(Context cx, boolean show) {
        cx.getSharedPreferences(Cid.PRF, 0).edit().putString(HIDDEN, show ? "" : ALWAYS).apply();
    }

    /**
     * The card at the top of Settings.
     * @param cx   the activity
     * @param open opens the page
     * @return the card
     */
    static View card(Context cx, Runnable open) {
        FrameLayout card = clipped(cx, 28);
        card.addView(new Scene(cx), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout row = new LinearLayout(cx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(You.dp(cx, 20), You.dp(cx, 20), You.dp(cx, 20), You.dp(cx, 20));
        row.addView(new Badge(cx, "sparkle", 9, UiHelper.PRIMARY, You.ON_PRI, true), new LinearLayout.LayoutParams(You.dp(cx, 56), You.dp(cx, 56)));
        LinearLayout texts = new LinearLayout(cx);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(cx, "What's New", You.ON_PRI_C, 22, true));
        texts.addView(text(cx, TAGLINE, soft(You.ON_PRI_C), 14, false));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1f);
        tp.setMarginStart(You.dp(cx, 16));
        row.addView(texts, tp);
        boolean unseen = !mark().equals(cx.getSharedPreferences(Cid.PRF, 0).getString(SEEN, ""));
        if (unseen) {
            TextView pill = text(cx, "New", You.ON_PRI, 12, true);
            pill.setBackground(You.round(cx, UiHelper.PRIMARY, 100));
            pill.setPadding(You.dp(cx, 10), You.dp(cx, 4), You.dp(cx, 10), You.dp(cx, 4));
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, -2);
            pp.setMarginStart(You.dp(cx, 12));
            row.addView(pill, pp);
        }
        card.addView(row, new FrameLayout.LayoutParams(-1, -2));
        card.setForeground(You.ripple(null, You.round(cx, 0xffffffff, 28)));
        card.setClickable(true);
        card.setFocusable(true);
        card.setContentDescription("What's New. " + TAGLINE + (unseen ? ". New" : ""));
        card.setOnClickListener(v -> {
            entering = true;
            open.run();
        });
        return card;
    }

    /** Names the current text, so the New mark shows once per change. */
    private static String mark() {
        int h = TAGLINE.hashCode();
        for (String[] item : HIGHLIGHTS) h = h * 31 + java.util.Arrays.hashCode(item);
        return Integer.toHexString(h * 31 + java.util.Arrays.hashCode(FIXES));
    }

    // ------------------------------------------------------------------ the page

    /**
     * Fills the page.
     * @param cx   the activity
     * @param page the page column
     * @param open opens a settings page by its key
     * @param web  opens a link
     */
    static void fill(Context cx, LinearLayout page, Consumer<String> open, Consumer<String> web) {
        cx.getSharedPreferences(Cid.PRF, 0).edit().putString(SEEN, mark()).apply();
        int from = page.getChildCount();
        String version = version(cx);
        page.addView(hero(cx, version), wide(cx, 0));
        page.addView(UiHelper.header(cx, "Highlights"));
        int[] sides = {4, 8, 12};
        for (int k = 0; k < HIGHLIGHTS.length; k++) page.addView(highlight(cx, HIGHLIGHTS[k], sides[k % sides.length], open), wide(cx, k == 0 ? 0 : 8));
        page.addView(UiHelper.header(cx, "Fixed"));
        page.addView(fixes(cx), wide(cx, 0));
        page.addView(UiHelper.header(cx, "Earlier versions"));
        boolean first = true;
        for (String[] release : EARLIER) {
            if (release[0].equals(version)) continue;
            page.addView(earlier(cx, release, page), wide(cx, first ? 0 : 8));
            first = false;
        }
        FrameLayout last = new FrameLayout(cx);
        last.addView(button(cx, "All release notes", () -> web.accept(RELEASES)), new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL));
        page.addView(last, wide(cx, 20));
        if (entering && Motion.on()) {
            for (int k = from; k < page.getChildCount(); k++) {
                View v = page.getChildAt(k);
                v.setAlpha(0f);
                v.setTranslationY(You.dp(cx, 32));
                v.animate().alpha(1f).translationY(0f).setStartDelay(60L + 45L * Math.min(k - from, 8)).setDuration(420).setInterpolator(Motion.ENTER);
            }
        }
        entering = false;
    }

    private static String version(Context cx) {
        try {
            return cx.getPackageManager().getPackageInfo(cx.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ex) {
            return "";
        }
    }

    /** The big card on top: the shapes, the turning badge, the version and the tagline. */
    private static View hero(Context cx, String version) {
        FrameLayout card = clipped(cx, 32);
        card.addView(new Scene(cx), new FrameLayout.LayoutParams(-1, -1));
        LinearLayout in = new LinearLayout(cx);
        in.setOrientation(LinearLayout.VERTICAL);
        in.setGravity(Gravity.CENTER_HORIZONTAL);
        in.setPadding(You.dp(cx, 24), You.dp(cx, 32), You.dp(cx, 24), You.dp(cx, 32));
        in.addView(new Badge(cx, "sparkle", 9, UiHelper.PRIMARY, You.ON_PRI, true), new LinearLayout.LayoutParams(You.dp(cx, 104), You.dp(cx, 104)));
        TextView v = text(cx, "Version " + version, You.ON_PRI_C, 28, true);
        v.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-2, -2);
        vp.topMargin = You.dp(cx, 20);
        in.addView(v, vp);
        TextView t = text(cx, TAGLINE, soft(You.ON_PRI_C), 16, false);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = You.dp(cx, 4);
        in.addView(t, tp);
        card.addView(in, new FrameLayout.LayoutParams(-1, -2));
        return card;
    }

    private static View highlight(Context cx, String[] item, int sides, Consumer<String> open) {
        FrameLayout card = filled(cx);
        LinearLayout col = new LinearLayout(cx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(You.dp(cx, 20), You.dp(cx, 20), You.dp(cx, 20), You.dp(cx, 20));
        LinearLayout row = new LinearLayout(cx);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(new Badge(cx, item[0], sides, You.SEC_C, You.ON_SEC_C, false), new LinearLayout.LayoutParams(You.dp(cx, 52), You.dp(cx, 52)));
        LinearLayout texts = new LinearLayout(cx);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(cx, item[1], UiHelper.TEXT, 18, true));
        texts.addView(text(cx, item[2], UiHelper.DIM, 14, false));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1f);
        tp.setMarginStart(You.dp(cx, 16));
        row.addView(texts, tp);
        col.addView(row, new LinearLayout.LayoutParams(-1, -2));
        if ("bubbles".equals(item[3])) { // the real picker, so it can be tried right here
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
            pp.topMargin = You.dp(cx, 12);
            pp.setMarginStart(-You.dp(cx, 16)); // the picker brings its own side margins
            pp.setMarginEnd(-You.dp(cx, 16));
            pp.bottomMargin = -You.dp(cx, 8);
            col.addView(BubbleStyle.picker(cx), pp);
        } else if (item[3] != null) {
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
            bp.topMargin = You.dp(cx, 12);
            bp.gravity = Gravity.END;
            col.addView(button(cx, "Show setting", () -> open.accept(item[3])), bp);
        }
        card.addView(col, new FrameLayout.LayoutParams(-1, -2));
        return card;
    }

    private static View fixes(Context cx) {
        FrameLayout card = filled(cx);
        LinearLayout col = new LinearLayout(cx);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(You.dp(cx, 20), You.dp(cx, 14), You.dp(cx, 20), You.dp(cx, 14));
        for (String fix : FIXES) col.addView(line(cx, "done", fix));
        card.addView(col, new FrameLayout.LayoutParams(-1, -2));
        return card;
    }

    /** An older version: a header that opens and closes its list. */
    private static View earlier(Context cx, String[] release, ViewGroup page) {
        FrameLayout card = filled(cx);
        LinearLayout col = new LinearLayout(cx);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(cx);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setMinimumHeight(You.dp(cx, 64));
        head.setPadding(You.dp(cx, 20), You.dp(cx, 8), You.dp(cx, 20), You.dp(cx, 8));
        head.addView(text(cx, "Version " + release[0], UiHelper.TEXT, 16, true), new LinearLayout.LayoutParams(0, -2, 1f));
        View arrow = UiHelper.glyphView(cx, "chevron-down", UiHelper.DIM, 1);
        head.addView(arrow, new LinearLayout.LayoutParams(You.dp(cx, 24), You.dp(cx, 24)));
        head.setBackground(You.ripple(null, You.round(cx, 0xffffffff, 24)));
        head.setClickable(true);
        head.setFocusable(true);
        LinearLayout list = new LinearLayout(cx);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(You.dp(cx, 20), 0, You.dp(cx, 20), You.dp(cx, 14));
        for (int k = 1; k < release.length; k++) list.addView(line(cx, "sparkle", release[k]));
        list.setVisibility(View.GONE);
        head.setContentDescription("Version " + release[0]);
        head.setStateDescription("Collapsed");
        head.setOnClickListener(v -> {
            boolean show = list.getVisibility() != View.VISIBLE;
            if (Motion.on()) {
                AutoTransition move = new AutoTransition();
                move.setOrdering(AutoTransition.ORDERING_TOGETHER);
                move.setDuration(280);
                move.setInterpolator(Motion.STANDARD);
                TransitionManager.beginDelayedTransition(page, move);
                arrow.animate().rotation(show ? 180 : 0).setDuration(280).setInterpolator(Motion.STANDARD);
            } else {
                arrow.setRotation(show ? 180 : 0);
            }
            list.setVisibility(show ? View.VISIBLE : View.GONE);
            head.setStateDescription(show ? "Expanded" : "Collapsed");
        });
        col.addView(head, new LinearLayout.LayoutParams(-1, -2));
        col.addView(list, new LinearLayout.LayoutParams(-1, -2));
        card.addView(col, new FrameLayout.LayoutParams(-1, -2));
        return card;
    }

    // ------------------------------------------------------------------ parts

    private static LinearLayout line(Context cx, String icon, String words) {
        LinearLayout row = new LinearLayout(cx);
        row.setPadding(0, You.dp(cx, 6), 0, You.dp(cx, 6));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(You.dp(cx, 20), You.dp(cx, 20));
        row.addView(new Glyph(cx, icon, UiHelper.PRIMARY), ip);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1f);
        tp.setMarginStart(You.dp(cx, 14));
        row.addView(text(cx, words, UiHelper.TEXT, 14, false), tp);
        return row;
    }

    private static TextView button(Context cx, String words, Runnable go) {
        TextView b = text(cx, words, You.ON_SEC_C, 14, true);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(You.dp(cx, 48));
        b.setPadding(You.dp(cx, 24), 0, You.dp(cx, 24), 0);
        b.setBackground(You.ripple(You.round(cx, You.SEC_C, 100), null));
        b.setOnClickListener(v -> go.run());
        return b;
    }

    private static TextView text(Context cx, String words, int color, float size, boolean strong) {
        TextView t = new TextView(cx);
        t.setText(words);
        t.setTextColor(color);
        t.setTypeface(strong ? You.medium() : UiHelper.font(false));
        You.size(t, size);
        return t;
    }

    /** A color at 80%, for the smaller text on a colored card. */
    private static int soft(int color) {
        return (color & 0x00ffffff) | 0xcc000000;
    }

    private static LinearLayout.LayoutParams wide(Context cx, float top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = You.dp(cx, top);
        return p;
    }

    /** A settings-colored card. Cards are frames, so the settings page styling leaves them as they are. */
    private static FrameLayout filled(Context cx) {
        FrameLayout card = clipped(cx, 24);
        card.setBackgroundColor(You.CARD);
        return card;
    }

    private static FrameLayout clipped(Context cx, float radius) {
        FrameLayout card = new FrameLayout(cx);
        float r = You.dp(cx, radius);
        card.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), r);
            }
        });
        card.setClipToOutline(true);
        return card;
    }

    /**
     * A Material 3 shape: a circle w/ soft waves (4 = clover, 8 or 9 = cookie, 12 = sun), radius 1 around 0, 0.
     * @param waves how many
     */
    private static Path shape(int waves) {
        float deep = waves <= 4 ? .13f : waves <= 9 ? .065f : .05f;
        Path p = new Path();
        for (int k = 0; k < 240; k++) {
            double a = k * Math.PI / 120;
            float r = (float) (1 - deep + deep * Math.cos(waves * a));
            float x = (float) Math.sin(a) * r, y = (float) -Math.cos(a) * r;
            if (k == 0) p.moveTo(x, y);
            else p.lineTo(x, y);
        }
        p.close();
        return p;
    }

    /** One Material icon. */
    private static final class Glyph extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path;

        Glyph(Context cx, String icon, int color) {
            super(cx);
            path = Icons.get(icon);
            paint.setColor(color);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas c) {
            if (path == null) return;
            c.scale(getWidth() / 24f, getHeight() / 24f);
            c.drawPath(path, paint);
        }
    }

    /** A view that redraws itself about 30 times a second while it's on screen and animations are on. */
    private abstract static class Moving extends View {
        private final Rect seen = new Rect();
        private final boolean moves;

        Moving(Context cx, boolean moves) {
            super(cx);
            this.moves = moves && Motion.on() && ValueAnimator.areAnimatorsEnabled();
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        /** Degrees of a turn that takes this many seconds, right now. */
        final float turn(float seconds) {
            return moves ? SystemClock.uptimeMillis() % (long) (seconds * 1000) / (seconds * 1000) * 360f : 0;
        }

        abstract void paint(Canvas c);

        @Override
        protected final void onDraw(Canvas c) {
            paint(c);
            if (moves && getGlobalVisibleRect(seen)) postInvalidateDelayed(33);
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            // scrolled out of view, the drawing above stops; scrolling back in starts it again
            if (moves) getViewTreeObserver().addOnScrollChangedListener(again);
        }

        @Override
        protected void onDetachedFromWindow() {
            if (moves) getViewTreeObserver().removeOnScrollChangedListener(again);
            super.onDetachedFromWindow();
        }

        private final android.view.ViewTreeObserver.OnScrollChangedListener again = this::invalidate;
    }

    /** An icon on a Material shape. The shape may turn; the icon stays upright. */
    private static final class Badge extends Moving {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path shape, icon;
        private final int fill, ink;

        Badge(Context cx, String icon, int waves, int fill, int ink, boolean turns) {
            super(cx, turns);
            this.icon = Icons.get(icon);
            this.shape = shape(waves);
            this.fill = fill;
            this.ink = ink;
        }

        @Override
        void paint(Canvas c) {
            float half = Math.min(getWidth(), getHeight()) / 2f;
            c.translate(getWidth() / 2f, getHeight() / 2f);
            c.save();
            c.rotate(turn(24));
            c.scale(half, half);
            paint.setColor(fill);
            c.drawPath(shape, paint);
            c.restore();
            if (icon == null) return;
            float s = half / 24f; // the icon is half as wide as the shape
            c.scale(s, s);
            c.translate(-12, -12);
            paint.setColor(ink);
            c.drawPath(icon, paint);
        }
    }

    /** The colored background: a soft gradient w/ big pale shapes that drift and turn slowly. */
    private static final class Scene extends Moving {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), ground = new Paint();
        private final Path cookie = shape(9), clover = shape(4), sun = shape(12);

        Scene(Context cx) {
            super(cx, true);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            ground.setShader(new LinearGradient(0, 0, w, h, You.PRI_C, You.mix(You.PRI_C, You.SEC_C, .85f), Shader.TileMode.CLAMP));
        }

        @Override
        void paint(Canvas c) {
            float w = getWidth(), h = getHeight(), u = You.dp(getContext(), 1);
            c.drawRect(0, 0, w, h, ground);
            put(c, cookie, w * .94f, h * .10f, 74 * u, turn(70), .13f, 0);
            put(c, clover, w * .06f, h * .96f, 62 * u, -turn(90), .10f, 120);
            put(c, sun, w * .74f, h * 1.02f, 40 * u, turn(50), .09f, 240);
        }

        private void put(Canvas c, Path p, float x, float y, float r, float turn, float alpha, float phase) {
            double a = Math.toRadians(turn(18) + phase);
            float drift = You.dp(getContext(), 6);
            c.save();
            c.translate(x + (float) Math.cos(a) * drift, y + (float) Math.sin(a) * drift);
            c.rotate(turn);
            c.scale(r, r);
            paint.setColor(UiHelper.PRIMARY);
            paint.setAlpha(Math.round(255 * alpha));
            c.drawPath(p, paint);
            c.restore();
        }
    }
}
