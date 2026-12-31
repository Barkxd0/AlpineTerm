package dev.aiwolfie.alpineterm;

import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.*;
import android.view.View;
import android.widget.TextView;

final class Controls {
    private static int dp(View v,int n){
        return Math.round(n*v.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable surface(View v,int color,int radius){
        GradientDrawable g=new GradientDrawable();
        g.setCornerRadius(dp(v,radius));
        g.setColor(color);
        return g;
    }

    static void button(View v,int color,int radius){
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3365caff),
                surface(v,color,radius),surface(v,0xffffffff,radius)));
    }

    static void tab(TextView v,boolean active){
        GradientDrawable g = surface(v, active ? 0xff162b45 : 0x00000000, 11);
        if (active) g.setStroke(Math.max(1, dp(v, 1)), 0xff294466);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3365caff), g, surface(v, 0xffffffff, 11)));
        v.setSelected(active);
        v.setTextColor(active ? 0xfff0f6fc : 0xff8ca3bd);
        v.setTypeface(active?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
    }

    static void addBack(android.app.Activity owner, android.widget.LinearLayout bar){
        addBack(owner,bar,AlpineUi.ICE);
    }

    static void addBack(android.app.Activity owner, android.widget.LinearLayout bar,int tint){
        android.widget.ImageButton back=new android.widget.ImageButton(owner);
        back.setImageResource(R.drawable.ui_back);
        back.setScaleType(android.widget.ImageView.ScaleType.CENTER);
        back.setColorFilter(tint);
        back.setPadding(0,0,0,0);
        back.setContentDescription("Back");
        back.setTooltipText("Back");
        button(back,0,24);
        back.setOnClickListener(v->owner.onBackPressed());
        bar.addView(back,dp(back,48),dp(back,48));
    }
}
