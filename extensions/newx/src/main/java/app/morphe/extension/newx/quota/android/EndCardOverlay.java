package app.morphe.extension.newx.quota.android;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import app.morphe.extension.newx.ui.Theme;

/**
 * The "You've reached the end" card, drawn with plain Views over the activity content. Home variant: a check mark that
 * draws itself and a message that fades in (first time each day), then the same card without animation. Search variant:
 * the message only. The native "Who to follow" module stays in the timeline list itself.
 */
final class EndCardOverlay {
    private static View current;

    private EndCardOverlay() {}

    static void hide() {
        View v = current;
        current = null;
        if (v != null && v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }

    static void show(Activity activity, boolean checkmark, boolean animate) {
        hide();
        ViewGroup content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        Context c = activity;
        boolean dark = Theme.isDark(c);

        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        int pad = Theme.dpToPx(c, 18f);
        card.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(dark ? 0xF2202327 : 0xF2FFFFFF);
        bg.setCornerRadius(Theme.dpToPx(c, 20f));
        bg.setStroke(Theme.dpToPx(c, 1f), dark ? 0x33FFFFFF : 0x22000000);
        card.setBackground(bg);
        card.setElevation(Theme.dpToPx(c, 6f));

        CheckmarkView check = null;
        if (checkmark) {
            check = new CheckmarkView(c, 0xFF1D9BF0);
            card.addView(check, new LinearLayout.LayoutParams(Theme.dpToPx(c, 56f), Theme.dpToPx(c, 56f)));
        }
        TextView message = new TextView(c);
        message.setText("You\u2019ve reached the end");
        message.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        message.setTypeface(message.getTypeface(), android.graphics.Typeface.BOLD);
        message.setTextColor(dark ? Color.WHITE : Color.BLACK);
        message.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-2, -2);
        mp.topMargin = checkmark ? Theme.dpToPx(c, 8f) : 0;
        card.addView(message, mp);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        int m = Theme.dpToPx(c, 16f);
        lp.setMargins(m, 0, m, Theme.dpToPx(c, 76f)); // clear of the navigation bar
        card.setOnClickListener(v -> hide()); // tap to dismiss
        content.addView(card, lp);
        current = card;

        if (animate) {
            card.setAlpha(0f);
            card.setTranslationY(Theme.dpToPx(c, 28f));
            message.setAlpha(0f);
            card.animate().alpha(1f).translationY(0f).setDuration(380).setInterpolator(new DecelerateInterpolator()).start();
            message.animate().alpha(1f).setStartDelay(420).setDuration(420).start();
            if (check != null) check.play();
        } else if (check != null) {
            check.finishNow();
        }
    }

    /** A circle that sweeps closed, then a check mark that draws itself. */
    private static final class CheckmarkView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path check = new Path();
        private final RectF oval = new RectF();
        private float progress = 1f;

        CheckmarkView(Context context, int color) {
            super(context);
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void play() {
            progress = 0f;
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(900);
            a.setStartDelay(150);
            a.setInterpolator(new DecelerateInterpolator(1.4f));
            a.addUpdateListener(v -> {
                progress = (float) v.getAnimatedValue();
                invalidate();
            });
            a.start();
        }

        void finishNow() {
            progress = 1f;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float stroke = w * 0.075f;
            paint.setStrokeWidth(stroke);
            float inset = stroke;
            oval.set(inset, inset, w - inset, h - inset);
            float circle = Math.min(1f, progress / 0.55f);
            canvas.drawArc(oval, -90f, 360f * circle, false, paint);
            if (progress > 0.55f) {
                check.reset();
                check.moveTo(w * 0.28f, h * 0.52f);
                check.lineTo(w * 0.44f, h * 0.68f);
                check.lineTo(w * 0.73f, h * 0.36f);
                PathMeasure pm = new PathMeasure(check, false);
                Path part = new Path();
                pm.getSegment(0f, pm.getLength() * Math.min(1f, (progress - 0.55f) / 0.45f), part, true);
                canvas.drawPath(part, paint);
            }
        }
    }
}
