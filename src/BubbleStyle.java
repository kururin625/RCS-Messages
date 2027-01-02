// SPDX-License-Identifier: GPL-2.0-or-later
// Messages (fork): message bubble styles (time inside the bubble, or grouped w/ the status below).
package dev.oddbyte.jivingjibe;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Messages (fork): how message bubbles look (Settings > Appearance > Message bubbles).
 * <p>
 * Classic (code name TIME_INSIDE, the one picked out of the box): a run's bubbles join w/ small corners like Minimal, and each bubble holds its
 * own time in the lower right, with a lock before it for end-to-end encrypted messages and the check circles after
 * it on your own messages (one = sent, two = delivered, two filled = read). Reactions hang under the bubble's
 * sender-side corner, and a picture sits inside a bubble frame with its time under it. The word Sent / Delivered /
 * Read stays under your newest message. Both styles use the theme's bubble colors, and bubble tails work in both.
 * <p>
 * Minimal (code name GROUPED): bubbles in a run join with small corners, the status sits under the last bubble,
 * and the times show when you swipe the chat left.
 */
final class BubbleStyle {
    static final int TIME_INSIDE = 0, GROUPED = 1;
    /** The names in the settings list, in the order of the style numbers. */
    static final String[] NAMES = {"Classic", "Minimal"};
    private static final String KEY = "bubble_style";

    /** Corner radius of every bubble corner, in dp. */
    static final int RADIUS = 18;
    /** Corner radius of a picture inside its bubble frame, in dp. */
    static final int MEDIA_RADIUS = 16;
    /** Space above a bubble: from the same sender / after the other person's bubble, in dp. */
    static final int SAME_SENDER_GAP = 2, NEW_SENDER_GAP = 12;
    /** Corner radius where two bubbles of the same run meet, in dp. */
    static final int JOIN_RADIUS = 6;

    private BubbleStyle() {
    }

    /** The chosen style number. */
    static int get(Context cx) {
        return cx.getSharedPreferences(Cid.PRF, 0).getInt(KEY, TIME_INSIDE);
    }

    /** Stores the style; open chats rebuild their bubbles. */
    static void set(Context cx, int style) {
        cx.getSharedPreferences(Cid.PRF, 0).edit().putInt(KEY, style).apply();
        BubbleColors.version++;
    }

    /** True when bubbles show their time inside (the Material look only). */
    static boolean timeInside(Context cx) {
        return You.on && get(cx) == TIME_INSIDE;
    }

    /**
     * Joins the bubbles of a run like the Minimal style does: {@link #RADIUS} dp corners, {@link #JOIN_RADIUS} dp on
     * the sender side where a bubble meets the one above / below from the same person.
     * @param ln    the row that holds the bubble frame as its last child
     * @param mine  true for a sent message (right side)
     * @param first true when it starts a run
     * @param last  true when it ends a run
     */
    static void cluster(android.view.ViewGroup ln, boolean mine, boolean first, boolean last) {
        if (ln.getChildCount() == 0) return;
        View frame = ln.getChildAt(ln.getChildCount() - 1);
        View bubble = frame instanceof android.view.ViewGroup && ((android.view.ViewGroup) frame).getChildCount() > 0
                ? ((android.view.ViewGroup) frame).getChildAt(0) : frame;
        Drawable d = bubble.getBackground();
        if (!(d instanceof UiHelper.Box)) return;
        // the bubble background counts its corners in style units (whole pixels per unit), not in dp
        float unit = UiHelper.unit(ln.getContext());
        int big = Math.max(1, Math.round(You.dp(ln.getContext(), RADIUS) / unit));
        int join = Math.max(1, Math.round(You.dp(ln.getContext(), JOIN_RADIUS) / unit));
        int top = first ? big : join, bottom = last ? big : join;
        ((UiHelper.Box) d).corner(mine ? new int[]{big, top, bottom, big} : new int[]{top, big, big, bottom});
        d.invalidateSelf();
    }

    /** Rounds all four corners of a bubble background the same ({@link #RADIUS} dp). */
    static void roundAll(View bubble) {
        Drawable d = bubble.getBackground();
        if (d instanceof UiHelper.Box) {
            // the bubble background counts its corners in style units (whole pixels per unit), not in dp
            Context cx = bubble.getContext();
            int r = Math.max(1, Math.round(You.dp(cx, RADIUS) / (float) UiHelper.unit(cx)));
            ((UiHelper.Box) d).corner(new int[]{r, r, r, r});
            d.invalidateSelf();
        }
    }

    /**
     * Puts a text bubble and its time line together: the text on top, the time line in the lower right, both on
     * the bubble's own background.
     * @param cx   any context
     * @param text the bubble text view, with the bubble background still on it
     * @param time the time line from {@link #timeLine}
     * @return the finished bubble
     */
    static LinearLayout textBubble(Context cx, TextView text, View time) {
        LinearLayout bubble = new LinearLayout(cx);
        bubble.setOrientation(LinearLayout.VERTICAL);
        Drawable background = text.getBackground();
        text.setBackground(null); // first, so dropping it from the text doesn't unhook it from the bubble
        bubble.setBackground(background);
        roundAll(bubble);
        text.setPadding(0, 0, 0, 0);
        text.setMaxWidth(You.bubbleMax(cx) - You.dp(cx, 24));
        bubble.setPadding(You.dp(cx, 12), You.dp(cx, 10), You.dp(cx, 12), You.dp(cx, 9));
        bubble.addView(text, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.gravity = Gravity.END;
        tp.topMargin = You.dp(cx, 4);
        tp.setMarginStart(You.dp(cx, 12)); // keeps the time clear of a short text's end
        bubble.addView(time, tp);
        return bubble;
    }

    /**
     * Puts a picture / video / file into a bubble frame: the attachment, its caption when there is one, then the
     * time line in the lower right.
     * @param cx         any context
     * @param background the bubble background
     * @param attachment the attachment view
     * @param caption    the caption text view (its background is dropped), or null
     * @param time       the time line from {@link #timeLine}
     * @return the finished bubble
     */
    static LinearLayout mediaBubble(Context cx, Drawable background, View attachment, TextView caption, View time) {
        LinearLayout bubble = new LinearLayout(cx);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setBackground(background);
        roundAll(bubble);
        bubble.setPadding(You.dp(cx, 4), You.dp(cx, 4), You.dp(cx, 4), You.dp(cx, 7));
        bubble.addView(attachment, new LinearLayout.LayoutParams(-2, -2));
        if (caption != null) {
            caption.setBackground(null);
            caption.setPadding(You.dp(cx, 8), You.dp(cx, 6), You.dp(cx, 8), 0);
            caption.setMaxWidth(You.bubbleMax(cx) - You.dp(cx, 8));
            bubble.addView(caption, new LinearLayout.LayoutParams(-2, -2));
        }
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.gravity = Gravity.END;
        tp.topMargin = You.dp(cx, 4);
        tp.setMarginEnd(You.dp(cx, 8));
        bubble.addView(time, tp);
        return bubble;
    }

    /**
     * The reaction chip of the Classic style: a 26dp circle (a pill w/ more emoji or a count) in the tonal
     * secondary color, ringed in the chat background, hanging under the bubble's corner.
     */
    static void reaction(TextView chip) {
        Context cx = chip.getContext();
        int h = You.dp(cx, 26);
        android.graphics.drawable.GradientDrawable g = You.round(cx, You.SEC_C, 13);
        g.setStroke(You.dp(cx, 2), You.SURF);
        chip.setBackground(g);
        You.size(chip, 13);
        chip.setIncludeFontPadding(false);
        chip.setGravity(Gravity.CENTER);
        chip.setTextColor(You.ON_SEC_C);
        chip.setMinHeight(h);
        chip.setMinWidth(h);
        chip.setMinimumHeight(h);
        chip.setMinimumWidth(h);
        chip.setPadding(You.dp(cx, 5), 0, You.dp(cx, 5), 0);
    }

    // ------------------------------------------------------------------ settings picker

    /** The picker on screen, so the Bubble tails switch can redraw its previews in place. */
    private static java.lang.ref.WeakReference<LinearLayout> shownPicker;

    /**
     * The Message bubbles picker: two cards side by side, Classic on the left and Minimal on the right, each
     * showing a small chat in that style (Classic left, Minimal right). Tapping a card picks it (in place, no page redraw).
     * @param cx the activity
     * @return the picker, in a FrameLayout so the settings card styling leaves it alone
     */
    static View picker(Context cx) {
        android.widget.FrameLayout holder = new android.widget.FrameLayout(cx);
        LinearLayout cards = new LinearLayout(cx);
        cards.setOrientation(LinearLayout.HORIZONTAL);
        for (int style = 0; style < NAMES.length; style++) {
            int picked = style;
            LinearLayout card = new LinearLayout(cx);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(You.dp(cx, 8), You.dp(cx, 8), You.dp(cx, 8), You.dp(cx, 10));
            card.setClickable(true);
            card.setFocusable(true);
            LinearLayout stage = new LinearLayout(cx);
            stage.setOrientation(LinearLayout.VERTICAL);
            stage.setBackground(You.round(cx, UiHelper.DEEP, 14));
            stage.setPadding(You.dp(cx, 8), You.dp(cx, 10), You.dp(cx, 8), You.dp(cx, 10));
            fillPreview(cx, stage, style);
            card.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1f));
            TextView name = new TextView(cx);
            name.setText(NAMES[style]);
            name.setGravity(Gravity.CENTER);
            You.size(name, 14);
            LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
            np.topMargin = You.dp(cx, 8);
            card.addView(name, np);
            card.setOnClickListener(v -> {
                if (get(cx) == picked) return;
                set(cx, picked);
                markPicked(cards);
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -1, 1f);
            if (style > 0) cp.setMarginStart(You.dp(cx, 8));
            cards.addView(card, cp);
        }
        markPicked(cards);
        android.widget.FrameLayout.LayoutParams hp = new android.widget.FrameLayout.LayoutParams(-1, -2);
        hp.setMargins(You.dp(cx, 16), You.dp(cx, 4), You.dp(cx, 16), You.dp(cx, 8));
        holder.addView(cards, hp);
        shownPicker = new java.lang.ref.WeakReference<>(cards);
        return holder;
    }

    /** Redraws the small chats in the picker on screen, e.g. after the Bubble tails switch changed. */
    static void updatePicker(Context cx) {
        LinearLayout cards = shownPicker == null ? null : shownPicker.get();
        if (cards == null) return;
        for (int style = 0; style < cards.getChildCount(); style++) {
            LinearLayout stage = (LinearLayout) ((LinearLayout) cards.getChildAt(style)).getChildAt(0);
            stage.removeAllViews();
            fillPreview(cx, stage, style);
        }
    }

    /** Outlines the picked card in the primary color and names its state for screen readers. */
    private static void markPicked(LinearLayout cards) {
        Context cx = cards.getContext();
        int picked = get(cx);
        for (int style = 0; style < cards.getChildCount(); style++) {
            LinearLayout card = (LinearLayout) cards.getChildAt(style);
            boolean on = style == picked;
            android.graphics.drawable.GradientDrawable bg = You.round(cx, You.CARD, 20);
            bg.setStroke(You.dp(cx, on ? 2 : 1), on ? UiHelper.PRIMARY : You.OUT_V);
            card.setBackground(bg);
            TextView name = (TextView) card.getChildAt(1);
            name.setTextColor(on ? UiHelper.PRIMARY : UiHelper.TEXT);
            name.setTypeface(on ? You.medium() : android.graphics.Typeface.DEFAULT);
            card.setContentDescription("Message bubbles: " + NAMES[style] + (on ? ", selected" : ""));
            card.setSelected(on);
        }
    }

    /** Fills a picker card's stage w/ a small chat: their message, then two of mine, in the given style. */
    private static void fillPreview(Context cx, LinearLayout stage, int style) {
        boolean inside = style == TIME_INSIDE, tails = You.tails(cx);
        // my bubble: my own app-wide RCS colors when I picked some, else the theme's (same for both styles)
        Integer own = BubbleColors.color(cx, BubbleColors.RCS, 0), ownText = BubbleColors.textColor(cx, BubbleColors.RCS, 0);
        int mine = own != null ? own : UiHelper.MINE;
        int mineInk = ownText != null ? ownText : own != null ? BubbleColors.ink(own) : You.RCS_INK;
        String[][] chat = {{"Hey!", "0"}, {"On my way", "1"}, {"See you soon", "1"}};
        for (int k = 0; k < chat.length; k++) {
            boolean me = chat[k][1].equals("1");
            boolean lastOfRun = k == chat.length - 1 || !chat[k + 1][1].equals(chat[k][1]);
            boolean firstOfRun = k == 0 || !chat[k - 1][1].equals(chat[k][1]);
            int fill = me ? mine : UiHelper.THEM, ink = me ? mineInk : UiHelper.TEXT;
            LinearLayout bubble = new LinearLayout(cx);
            bubble.setOrientation(LinearLayout.VERTICAL);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setColor(fill);
            float big = You.dp(cx, inside ? 12 : 14), small = You.dp(cx, 4);
            // both styles: small corners where my two bubbles join
            float top = firstOfRun ? big : small, bottom = lastOfRun ? big : small;
            bg.setCornerRadii(me ? new float[]{big, big, top, top, bottom, bottom, big, big}
                    : new float[]{top, top, big, big, big, big, bottom, bottom});
            bubble.setBackground(bg);
            bubble.setPadding(You.dp(cx, 8), You.dp(cx, 5), You.dp(cx, 8), You.dp(cx, inside ? 4 : 5));
            TextView text = new TextView(cx);
            text.setText(chat[k][0]);
            text.setTextColor(ink);
            You.size(text, 11);
            text.setIncludeFontPadding(false);
            bubble.addView(text, new LinearLayout.LayoutParams(-2, -2)); // not the vertical default (full width)
            if (inside) { // the time line inside: time, and on mine the same check circles as everywhere
                LinearLayout line = new LinearLayout(cx);
                line.setGravity(Gravity.CENTER_VERTICAL);
                int tone = (ink & 0x00ffffff) | 0xb3000000;
                TextView time = new TextView(cx);
                time.setText("9:41");
                time.setTextColor(tone);
                You.size(time, 8);
                time.setIncludeFontPadding(false);
                line.addView(time);
                if (me) {
                    View marks = You.receipt(cx, k == chat.length - 1 ? 3 : 2, tone, fill, 8);
                    ((LinearLayout.LayoutParams) marks.getLayoutParams()).setMarginStart(You.dp(cx, 3));
                    line.addView(marks);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.gravity = Gravity.END;
                lp.topMargin = You.dp(cx, 2);
                lp.setMarginStart(You.dp(cx, 8));
                bubble.addView(line, lp);
            }
            int tailRoom = Math.round(7 * cx.getResources().getDisplayMetrics().density);
            LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
            bp.gravity = me ? Gravity.END : Gravity.START;
            bp.topMargin = k == 0 ? 0 : You.dp(cx, firstOfRun ? 6 : 2);
            if (tails && lastOfRun) You.tailOn(bubble, me, inside ? 12 : 14);
            else if (tails) { // line up w/ the tailed bubble below
                if (me) bp.setMarginEnd(tailRoom);
                else bp.setMarginStart(tailRoom);
            }
            stage.addView(bubble, bp);
        }
        // the word under my newest message (Minimal also has the check circles there)
        LinearLayout status = new LinearLayout(cx);
        status.setGravity(Gravity.CENTER_VERTICAL);
        TextView word = new TextView(cx);
        word.setText("Read");
        word.setTextColor(UiHelper.DIM);
        You.size(word, 8);
        word.setIncludeFontPadding(false);
        status.addView(word);
        if (!inside) {
            View marks = You.receipt(cx, 3, UiHelper.DIM, UiHelper.DEEP, 8);
            ((LinearLayout.LayoutParams) marks.getLayoutParams()).setMarginStart(You.dp(cx, 3));
            status.addView(marks);
        }
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
        sp.gravity = Gravity.END;
        sp.topMargin = You.dp(cx, 3);
        sp.setMarginEnd(You.dp(cx, tails ? 15 : 8));
        stage.addView(status, sp);
    }

    // ------------------------------------------------------------------ Minimal: pictures and files in a run

    /** View tag on an attachment's frame: how it joins its neighbors. */
    private static final int JOIN_TAG = 0x7f0f0053;
    /** Corner radius where bubbles join in the Minimal style, in the bubble background's units. */
    private static final int MINIMAL_BIG = 24, MINIMAL_JOIN = 6;

    /** How an attachment sits in its run. */
    private static final class Join {
        final boolean mine, above, below, tails, last;

        /**
         * @param mine  true for a sent message (right side)
         * @param above true when a bubble of the same run is right above
         * @param below true when its own caption or a bubble of the same run is right below
         * @param tails true when Bubble tails is on
         * @param last  true when nothing of its run comes after it, not even a caption
         */
        Join(boolean mine, boolean above, boolean below, boolean tails, boolean last) {
            this.mine = mine;
            this.above = above;
            this.below = below;
            this.tails = tails;
            this.last = last;
        }
    }

    /**
     * Joins a picture, video, voice message or file of the Minimal style, and its caption, w/ the bubbles of its run:
     * small corners where they meet, and the tail on the caption (or on the file, when it's the end of the run).
     * @param ln    the row that holds the message frame as its last child
     * @param mine  true for a sent message (right side)
     * @param first true when it starts a run
     * @param last  true when it ends a run
     */
    static void joinMedia(android.view.ViewGroup ln, boolean mine, boolean first, boolean last) {
        if (!You.on || ln.getChildCount() == 0) return;
        View frame = ln.getChildAt(ln.getChildCount() - 1);
        if (!(frame instanceof android.view.ViewGroup) || ((android.view.ViewGroup) frame).getChildCount() == 0) return;
        View column = ((android.view.ViewGroup) frame).getChildAt(0);
        if (!(column instanceof LinearLayout) || ((LinearLayout) column).getChildCount() == 0) return;
        View media = ((LinearLayout) column).getChildAt(0);
        if (media.getTag(Chat.MEDIA_BG) == null) return; // no attachment that stands on its own
        boolean tails = You.tails(ln.getContext());
        View caption = ((LinearLayout) column).getChildAt(1);
        if (caption != null && caption.getBackground() instanceof UiHelper.Box) {
            ((UiHelper.Box) caption.getBackground()).corner(corners(mine, MINIMAL_BIG, MINIMAL_JOIN, last ? MINIMAL_BIG : MINIMAL_JOIN));
            if (last && tails) You.tailOn(caption, mine, MINIMAL_BIG);
        }
        media.setTag(JOIN_TAG, new Join(mine, !first, caption != null || !last, last && tails, caption == null));
        if (((android.view.ViewGroup) media).getChildCount() > 0) applyJoin((android.widget.FrameLayout) media);
    }

    /**
     * Minimal style: a caption is mostly narrower than its picture, so the reaction chip moves over to the caption's
     * corner (it's placed by the whole message's width, which is the picture's).
     * @param message the message: a column w/ the attachment and its caption, or anything else (then nothing happens)
     * @param chip    the reaction chip
     * @param mine    true for a sent message (the chip sits on the left corner), false for theirs (right corner)
     */
    static void chipOnCaption(View message, View chip, boolean mine) {
        if (!(message instanceof LinearLayout) || ((LinearLayout) message).getChildCount() < 2
                || ((LinearLayout) message).getChildAt(0).getTag(Chat.MEDIA_BG) == null) return;
        View caption = ((LinearLayout) message).getChildAt(1);
        message.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                chip.setTranslationX(mine ? caption.getLeft() : caption.getRight() - v.getWidth()));
    }

    /** The four corners of a bubble (from the top left, clockwise), w/ its own ones on the sender's side. */
    private static int[] corners(boolean mine, int big, int top, int bottom) {
        return mine ? new int[]{big, top, bottom, big} : new int[]{top, big, big, bottom};
    }

    /**
     * Shapes a loaded attachment the way {@link #joinMedia} asked for. Runs once per row: from there when the file was
     * loaded already, else when it arrives.
     * @param media the attachment's frame, w/ its content
     */
    static void applyJoin(android.widget.FrameLayout media) {
        Object tag = media.getTag(JOIN_TAG);
        if (!(tag instanceof Join) || media.getChildCount() == 0) return;
        Join join = (Join) tag;
        Context cx = media.getContext();
        boolean tail = false;
        if (media.getBackground() instanceof UiHelper.Box) { // a voice message or file has a bubble of its own
            ((UiHelper.Box) media.getBackground()).corner(corners(join.mine, MINIMAL_BIG,
                    join.above ? MINIMAL_JOIN : MINIMAL_BIG, join.below ? MINIMAL_JOIN : MINIMAL_BIG));
            tail = join.tails && join.last;
            if (tail) You.tailOn(media, join.mine, MINIMAL_BIG);
        } else {
            int[] dp = corners(join.mine, You.MEDIA_R, join.above ? MINIMAL_JOIN : You.MEDIA_R, join.below ? MINIMAL_JOIN : You.MEDIA_R);
            float[] radii = new float[8];
            for (int k = 0; k < 8; k++) radii[k] = You.dp(cx, dp[k / 2]);
            View picture = media.getChildAt(0);
            media.removeViewAt(0);
            picture.setClipToOutline(false);
            android.graphics.drawable.GradientDrawable edge = new android.graphics.drawable.GradientDrawable();
            edge.setCornerRadii(radii);
            edge.setStroke(Math.max(1, You.dp(cx, 1)), You.hairline());
            picture.setForeground(edge);
            Rounded rounded = new Rounded(cx, radii);
            rounded.addView(picture);
            media.addView(rounded, new android.widget.FrameLayout.LayoutParams(-2, -2));
        }
        if (join.tails && !tail && media.getLayoutParams() instanceof LinearLayout.LayoutParams) { // lines up w/ the tailed bubble
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) media.getLayoutParams();
            int room = You.tailRoom(cx);
            if (join.mine) lp.setMarginEnd(room);
            else lp.setMarginStart(room);
            media.setLayoutParams(lp);
        }
    }

    /** A frame that cuts its content to a shape w/ four different corners (an outline does that only since Android 13). */
    private static final class Rounded extends android.widget.FrameLayout {
        private final Path shape = new Path();
        private final float[] radii;

        Rounded(Context cx, float[] radii) {
            super(cx);
            this.radii = radii;
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            shape.reset();
            shape.addRoundRect(0, 0, w, h, radii, Path.Direction.CW);
        }

        @Override
        protected void dispatchDraw(Canvas c) {
            int saved = c.save();
            c.clipPath(shape);
            super.dispatchDraw(c);
            c.restoreToCount(saved);
        }
    }

    /**
     * Draws the shape of a picture with joined corners.
     * @return false when the view isn't one
     */
    static boolean drawPictureShape(Canvas canvas, View view, Paint paint) {
        if (!(view instanceof Rounded)) return false;
        canvas.drawPath(((Rounded) view).shape, paint);
        return true;
    }

    /** Gives a picture inside a bubble frame smaller corners than a picture on its own, and no hairline. */
    static void frameMedia(Context cx, View media) {
        float radius = You.dp(cx, MEDIA_RADIUS);
        media.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        media.setClipToOutline(true);
        media.setForeground(null);
    }

    /**
     * The time line inside a bubble: a lock for an end-to-end encrypted message, the time, and check marks on
     * your own message.
     * @param cx     any context
     * @param time   the time text
     * @param locked true for an end-to-end encrypted message
     * @param receipt 0 none, 1 sent, 2 delivered, 3 read (the same check circles as under a Minimal bubble)
     * @param ink     the bubble's text color (the line takes a lighter shade of it)
     * @param fill    the bubble's color (drawn between the two check circles and in the read check)
     * @return the line
     */
    static LinearLayout timeLine(Context cx, String time, boolean locked, int receipt, int ink, int fill) {
        int color = (ink & 0x00ffffff) | 0xb3000000; // 70% of the text color
        LinearLayout line = new LinearLayout(cx);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        if (locked) {
            View lock = new LockMark(cx, color);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(You.dp(cx, 11), You.dp(cx, 11));
            lp.setMarginEnd(You.dp(cx, 3));
            line.addView(lock, lp);
        }
        TextView tt = new TextView(cx);
        tt.setText(time);
        tt.setTextColor(color);
        You.size(tt, 11);
        tt.setIncludeFontPadding(false);
        tt.setFontFeatureSettings("tnum");
        line.addView(tt);
        if (receipt > 0) {
            View marks = You.receipt(cx, receipt, color, fill, 12);
            ((LinearLayout.LayoutParams) marks.getLayoutParams()).setMarginStart(You.dp(cx, 4));
            line.addView(marks);
        }
        line.setContentDescription((locked ? "Encrypted, " : "") + time
                + (receipt == 1 ? ", sent" : receipt == 2 ? ", delivered" : receipt == 3 ? ", read" : ""));
        return line;
    }

    /** A small lock drawn from the Material lock icon. */
    private static final class LockMark extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        LockMark(Context cx, int color) {
            super(cx);
            paint.setColor(color);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onDraw(Canvas c) {
            Path p = Icons.get("lock");
            if (p == null) return;
            float s = getWidth() / 24f;
            c.scale(s, s);
            c.drawPath(p, paint);
        }
    }
}
