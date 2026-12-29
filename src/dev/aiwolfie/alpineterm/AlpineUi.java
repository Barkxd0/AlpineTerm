package dev.aiwolfie.alpineterm;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Shared "Alpine Frost" obsidian + glacier-cyan design tokens and view helpers so every surface
 * in Alpine Terminal shares an original, cohesive identity rather than generic flat cards.
 */
final class AlpineUi {
    static final int BG = 0xff070b11;
    static final int SURFACE = 0xff0b121c;
    static final int CARD = 0xff111b29;
    static final int FIELD = 0xff091019;
    static final int BORDER = 0xff1e2e44;
    static final int BORDER_FROST = 0xff294466;
    static final int INK = 0xfff0f6fc;
    static final int MUTED = 0xff8ca3bd;
    static final int DIM = 0xff5b728e;

    static final int ICE = 0xff65caff;
    static final int CYAN = 0xff38bdf8;
    static final int PRIMARY = 0xff0ea5e9;
    static final int PRIMARY_DEEP = 0xff0284c7;
    static final int TEAL = 0xff2dd4bf;
    static final int GREEN = 0xff34d399;
    static final int AMBER = 0xfffbbf24;
    static final int ERR = 0xfff87171;

    private AlpineUi() {}

    static int defaultFont(Context ctx) {
        return ctx.getResources().getConfiguration().smallestScreenWidthDp < 600 ? 12 : 14;
    }

    static int dp(Context ctx, float value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable shape(Context ctx, int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        if (stroke != 0) g.setStroke(Math.max(1, dp(ctx, 1)), stroke);
        g.setCornerRadius(dp(ctx, radiusDp));
        return g;
    }

    static GradientDrawable heroGradient(Context ctx, int radiusDp) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                new int[]{0xff14253b, 0xff0d1624});
        g.setStroke(Math.max(1, dp(ctx, 1)), BORDER_FROST);
        g.setCornerRadius(dp(ctx, radiusDp));
        return g;
    }

    static GradientDrawable primaryGradient(Context ctx, int radiusDp) {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{PRIMARY, PRIMARY_DEEP});
        g.setStroke(Math.max(1, dp(ctx, 1)), 0xff56ccff);
        g.setCornerRadius(dp(ctx, radiusDp));
        return g;
    }

    static RippleDrawable ripple(Context ctx, GradientDrawable base, int radiusDp) {
        return new RippleDrawable(
                ColorStateList.valueOf(0x3365caff),
                base,
                shape(ctx, Color.WHITE, 0, radiusDp));
    }

    static TextView label(Context ctx, String text, int sizeSp, int color) {
        TextView v = PhoneUi.regular(new TextView(ctx));
        v.setText(text);
        PhoneUi.size(v,sizeSp);
        v.setTextColor(color);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }

    static TextView eyebrow(Context ctx, String text) {
        TextView v = label(ctx, text.toUpperCase(java.util.Locale.ROOT), 11, DIM);
        if(PhoneUi.phone(ctx)) PhoneUi.bold(v); else v.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        v.setLetterSpacing(0.08f);
        v.setPadding(dp(ctx, 4), dp(ctx, 14), 0, dp(ctx, 6));
        return v;
    }

    static LinearLayout card(Context ctx) {
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(shape(ctx, CARD, BORDER, 16));
        c.setPadding(dp(ctx, 14), dp(ctx, 14), dp(ctx, 14), dp(ctx, 14));
        return c;
    }

    static TextView glyphBadge(Context ctx, String glyph, int bg, int fg) {
        TextView icon = PhoneUi.regular(new TextView(ctx));
        icon.setText(glyph);
        PhoneUi.size(icon,12);
        icon.setTextColor(fg);
        PhoneUi.bold(icon);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(shape(ctx, bg, 0, 10));
        return icon;
    }

    static TextView primaryButton(Context ctx, String text) {
        TextView v = label(ctx, text, 14, 0xffffffff);
        v.setGravity(Gravity.CENTER);
        PhoneUi.bold(v);
        v.setClickable(true);
        v.setFocusable(true);
        v.setPadding(dp(ctx, 14), 0, dp(ctx, 14), 0);
        v.setBackground(ripple(ctx, primaryGradient(ctx, 12), 12));
        return v;
    }

    static TextView secondaryButton(Context ctx, String text, int fgColor) {
        TextView v = label(ctx, text, 13, fgColor);
        v.setGravity(Gravity.CENTER);
        PhoneUi.bold(v);
        v.setClickable(true);
        v.setFocusable(true);
        v.setPadding(dp(ctx, 12), 0, dp(ctx, 12), 0);
        v.setBackground(ripple(ctx, shape(ctx, 0xff142235, BORDER_FROST, 12), 12));
        return v;
    }

    static void styleSwitch(Switch sw) {
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setThumbTintList(new ColorStateList(states, new int[]{0xffffffff, 0xff8ca3bd}));
        sw.setTrackTintList(new ColorStateList(states, new int[]{PRIMARY, 0xff1e2d40}));
    }

    static View hairline(Context ctx, int leftMarginDp) {
        View v = new View(ctx);
        v.setBackgroundColor(0xff19273a);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(ctx, 0.8f)));
        if (leftMarginDp > 0) lp.setMargins(dp(ctx, leftMarginDp), 0, dp(ctx, 12), 0);
        v.setLayoutParams(lp);
        return v;
    }
}
