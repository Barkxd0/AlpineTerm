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

    static void back(TextView v){
        v.setText("");
        v.setContentDescription("Back");
        v.setWidth(dp(v,48));
        v.setPadding(dp(v,13),0,0,0);
        v.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ui_back,0,0,0);
        button(v,0,14);
    }
}
