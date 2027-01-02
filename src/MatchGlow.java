// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Kururin
// Messages (fork): the faint glow around a message that a search found.
package dev.oddbyte.jivingjibe;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ScrollView;
import java.util.Objects;

/**
 * Messages (fork): a soft, faint light around one bubble, white on dark and gray on light. It follows the bubble's real
 * shape, with its tail and its joined corners, and leaves the bubble itself alone. It fades in once, stays as it is, and
 * fades out. With animations off in Android's settings it's just there, and then gone.
 * <p>
 * It's the background of the frame that holds the bubble, so it moves along when the message is dragged. When the chat
 * draws the message again, {@link #putOn} moves the same glow to the new views, and it goes on where it was.
 */
final class MatchGlow extends Drawable {
    /** How far the light reaches, in dp. */
    private static final float REACH = 8f;
    /** How strong the light is, from 0 to 1. Right at the bubble's edge about half of it shows. */
    private static final float STRENGTH_ON_DARK = .24f, STRENGTH_ON_LIGHT = .28f;
    private static final long FADE_IN = 450, FADE_OUT = 600;
    /** The largest picture of the light, in pixels. A very long message gets a smaller one that's stretched. */
    private static final float MOST_PIXELS = 1_000_000f, LONGEST_SIDE = 2048f;

    /** The message it belongs to. */
    final String message;

    private final boolean onDark = Color.luminance(UiHelper.DEEP) < .5f;
    private final float reach;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF place = new RectF();
    private ViewGroup frame;
    private Bitmap light;
    /** What {@link #look} gave when the light was drawn. */
    private int drawnLook;
    private float strength;
    private ValueAnimator running;
    private boolean leaving;

    MatchGlow(Context cx, String message) {
        this.message = message;
        reach = REACH * cx.getResources().getDisplayMetrics().density;
        paint.setColor(onDark ? 0xffffffff : 0xff5c5c5c);
    }

    /**
     * Puts the glow around a bubble, or moves it there.
     * @param newFrame the frame with the bubble as its first child
     */
    void putOn(ViewGroup newFrame) {
        if (newFrame == frame || leaving) return;
        if (frame != null && frame.getBackground() == this) frame.setBackground(null);
        frame = newFrame;
        frame.setBackground(this);
        // the light is just outside the bubble, so the views around it mustn't cut it off
        ViewParent parent = frame.getParent();
        while (parent instanceof ViewGroup && !(parent instanceof ScrollView)) {
            ((ViewGroup) parent).setClipChildren(false);
            ((ViewGroup) parent).setClipToPadding(false);
            parent = parent.getParent();
        }
        if (running == null && strength < 1f) fade(1f, FADE_IN, null);
    }

    /** Fades the glow out and takes it off. */
    void leave() {
        if (leaving) return;
        leaving = true;
        fade(0f, FADE_OUT, () -> {
            if (frame != null && frame.getBackground() == this) frame.setBackground(null);
            frame = null;
            light = null;
        });
    }

    private void fade(float to, long time, Runnable after) {
        if (running != null) running.cancel();
        running = null;
        if (!Motion.on()) {
            show(to);
            if (after != null) after.run();
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(strength, to);
        animator.setDuration(time);
        animator.setInterpolator(Motion.STANDARD);
        animator.addUpdateListener(a -> show((Float) a.getAnimatedValue()));
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;

            @Override
            public void onAnimationCancel(Animator a) {
                cancelled = true;
            }

            @Override
            public void onAnimationEnd(Animator a) {
                if (cancelled) return;
                running = null;
                if (after != null) after.run();
            }
        });
        running = animator;
        animator.start();
    }

    private void show(float now) {
        strength = now;
        invalidateSelf();
    }

    @Override
    public void draw(Canvas canvas) {
        View bubble = frame == null ? null : frame.getChildAt(0);
        if (bubble == null || strength <= 0f || bubble.getWidth() == 0 || bubble.getHeight() == 0) return;
        int look = look(bubble);
        if (light == null || look != drawnLook) {
            light = drawLight(bubble);
            drawnLook = look;
        }
        float edge = 2 * reach;
        place.set(bubble.getLeft() - edge, bubble.getTop() - edge, bubble.getRight() + edge, bubble.getBottom() + edge);
        paint.setAlpha(Math.round(255 * strength * (onDark ? STRENGTH_ON_DARK : STRENGTH_ON_LIGHT)));
        canvas.drawBitmap(light, null, place, paint);
    }

    /** A number that changes when the shape does, for example once a picture has loaded. */
    private static int look(View view) {
        int look = Objects.hash(view.getLeft(), view.getTop(), view.getWidth(), view.getHeight(), view.getVisibility(),
                System.identityHashCode(view.getBackground()));
        if (!(view instanceof ViewGroup)) return look;
        ViewGroup group = (ViewGroup) view;
        for (int k = 0; k < group.getChildCount(); k++) look = 31 * look + look(group.getChildAt(k));
        return look;
    }

    /** Draws the light once, as how much of it shows at each place. The color comes when it's shown. */
    private Bitmap drawLight(View bubble) {
        float edge = 2 * reach, width = bubble.getWidth() + 2 * edge, height = bubble.getHeight() + 2 * edge;
        float scale = Math.min(1f, Math.min((float) Math.sqrt(MOST_PIXELS / (width * height)), LONGEST_SIDE / Math.max(width, height)));
        int w = Math.max(1, Math.round(width * scale)), h = Math.max(1, Math.round(height * scale));

        Bitmap shape = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas onShape = new Canvas(shape);
        onShape.scale(w / width, h / height);
        onShape.translate(edge, edge);
        drawShape(onShape, bubble);

        // solid, also for a bubble that's see-through
        Bitmap solid = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Paint makeSolid = new Paint();
        makeSolid.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(new float[]{
                0, 0, 0, 0, 0,
                0, 0, 0, 0, 0,
                0, 0, 0, 0, 0,
                0, 0, 0, 20, 0})));
        new Canvas(solid).drawBitmap(shape, 0, 0, makeSolid);

        Paint blur = new Paint(Paint.ANTI_ALIAS_FLAG);
        blur.setMaskFilter(new BlurMaskFilter(Math.max(1f, reach * scale), BlurMaskFilter.Blur.NORMAL));
        int[] offset = new int[2];
        Bitmap blurred = solid.extractAlpha(blur, offset);
        solid.recycle();
        Bitmap drawn = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8);
        Canvas onDrawn = new Canvas(drawn);
        onDrawn.drawBitmap(blurred, offset[0], offset[1], null);
        blurred.recycle();
        // nothing behind the bubble itself. A stretched light goes a little under the edge, or a gap would show there
        float under = scale < 1f ? 1.5f : 0f;
        makeSolid.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_OUT));
        makeSolid.setFilterBitmap(true);
        float sides = edge * scale;
        Rect all = new Rect(0, 0, w, h);
        float shrinkX = (w - 2 * sides - 2 * under) / (w - 2 * sides), shrinkY = (h - 2 * sides - 2 * under) / (h - 2 * sides);
        onDrawn.drawBitmap(shape, all, new RectF(w / 2f * (1 - shrinkX), h / 2f * (1 - shrinkY), w / 2f * (1 + shrinkX), h / 2f * (1 + shrinkY)), makeSolid);
        shape.recycle();
        return drawn;
    }

    /** Draws the shape of a bubble: its background, or the shapes in it when it has none (a picture with a caption). */
    private static void drawShape(Canvas canvas, View view) {
        if (view.getVisibility() != View.VISIBLE) return;
        Drawable background = view.getBackground();
        if (background != null) {
            background.setBounds(0, 0, view.getWidth(), view.getHeight()); // Android does this only when the view draws
            background.draw(canvas);
            return;
        }
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        if (BubbleStyle.drawPictureShape(canvas, view, fill)) return;
        if (view.getClipToOutline() && view.getOutlineProvider() != null) {
            Outline outline = new Outline();
            view.getOutlineProvider().getOutline(view, outline);
            Rect bounds = new Rect();
            if (outline.getRect(bounds)) {
                float radius = Math.max(0f, outline.getRadius());
                canvas.drawRoundRect(bounds.left, bounds.top, bounds.right, bounds.bottom, radius, radius, fill);
                return;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int k = 0; k < group.getChildCount(); k++) {
                View child = group.getChildAt(k);
                int saved = canvas.save();
                canvas.translate(child.getLeft(), child.getTop());
                drawShape(canvas, child);
                canvas.restoreToCount(saved);
            }
            return;
        }
        float radius = You.dp(view.getContext(), You.MEDIA_R);
        canvas.drawRoundRect(0, 0, view.getWidth(), view.getHeight(), radius, radius, fill);
    }

    @Override
    public void setAlpha(int alpha) {
    }

    @Override
    public void setColorFilter(ColorFilter filter) {
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
