package dev.aiwolfie.alpineterm;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.*;
import android.widget.*;
import java.util.function.BiConsumer;

final class ThemePicker {
    private final Activity host;
    private final BiConsumer<ChatTheme,Integer> apply;
    private final Dialog dialog;
    private final LinearLayout panel, rail, modes;
    private final HorizontalScrollView scroll;
    private final TextView title, hint, close;
    private ChatTheme selected;
    private int mode;
    private int dp(int n) { return AlpineUi.dp(host,n); }

    ThemePicker(Activity host, ChatTheme selected, int mode, BiConsumer<ChatTheme,Integer> apply) {
        this.host=host;
        this.selected=selected;
        this.mode=mode;
        this.apply=apply;
        dialog=new Dialog(host);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        panel=new LinearLayout(host);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(12),dp(9),dp(12),dp(12));
        LinearLayout header=new LinearLayout(host);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title=label("Themes",16);
        title.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        header.addView(title,new LinearLayout.LayoutParams(0,dp(42),1));
        modes=new LinearLayout(host);
        modes.setPadding(dp(3),dp(3),dp(3),dp(3));
        String[] names={"Light","Dark","Auto"};
        for(int i=0;i<3;i++) {
            int index=i;
            TextView item=label(names[i],12);
            item.setPadding(dp(10),0,dp(10),0);
            item.setOnClickListener(v->pick(selected,index));
            modes.addView(item,-2,dp(32));
        }
        header.addView(modes,-2,-2);
        close=label("×",23);
        close.setContentDescription("Close themes");
        close.setOnClickListener(v->dialog.dismiss());
        header.addView(close,dp(36),dp(42));
        panel.addView(header,-1,-2);
        hint=label("Tap a theme to apply it. Swipe for more.",12);
        hint.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        hint.setPadding(0,dp(3),0,dp(10));
        panel.addView(hint,-1,-2);
        scroll=new HorizontalScrollView(host);
        scroll.setHorizontalScrollBarEnabled(false);
        rail=new LinearLayout(host);
        scroll.addView(rail,-2,-2);
        panel.addView(scroll,-1,-2);
        dialog.setContentView(panel);
        Window w=dialog.getWindow();
        w.setBackgroundDrawableResource(android.R.color.transparent);
        w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setGravity(Gravity.BOTTOM);
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        WindowManager.LayoutParams params=w.getAttributes();
        params.y=dp(10);
        w.setAttributes(params);
        dialog.setCanceledOnTouchOutside(true);
        dialog.setOnDismissListener(d->host.getWindow().getDecorView().removeOnLayoutChangeListener(resize));
    }

    private TextView label(String text,int size) {
        TextView v=AlpineUi.label(host,text,size,Color.WHITE);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine();
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return v;
    }
    private final View.OnLayoutChangeListener resize=(v,l,t,r,b,ol,ot,or,ob)->{
        if(r-l!=or-ol || b-t!=ob-ot) resize();
    };
    private void resize() {
        int width=host.getWindow().getDecorView().getWidth();
        dialog.getWindow().setLayout(Math.max(1,width-dp(20)),-2);
    }
    void show() {
        paint();
        resize();
        host.getWindow().getDecorView().addOnLayoutChangeListener(resize);
        dialog.show();
        scroll.post(()->scroll.scrollTo(Math.max(0,selected.ordinal()*dp(148)-scroll.getWidth()/2+dp(70)),0));
    }
    private void pick(ChatTheme theme,int next) {
        if(theme==selected && mode==next) return;
        selected=theme;
        mode=next;
        apply.accept(theme,next);
        paint();
    }
    void dismiss() { dialog.dismiss(); }
    void paint() {
        boolean night=(host.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        boolean light=ChatTheme.isLight(mode,night);
        ChatTheme.Colors palette=new ChatTheme.Colors(selected,light);
        panel.setBackground(AlpineUi.shape(host,palette.surface,palette.border,20));
        modes.setBackground(AlpineUi.shape(host,palette.panel,0,20));
        title.setTextColor(palette.ink);
        close.setTextColor(palette.muted);
        hint.setTextColor(palette.muted);
        for(int i=0;i<modes.getChildCount();i++) {
            TextView v=(TextView)modes.getChildAt(i);
            v.setSelected(i==mode);
            v.setTextColor(i==mode?(light?Color.WHITE:0xff10101b):palette.ink);
            v.setBackground(i==mode?AlpineUi.shape(host,palette.accent,0,16):null);
        }
        int x=scroll.getScrollX();
        rail.removeAllViews();
        for(ChatTheme theme:ChatTheme.values()) {
            boolean chosen=theme==selected;
            ChatTheme.Colors colors=new ChatTheme.Colors(theme,light);
            LinearLayout card=new LinearLayout(host);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(2),dp(2),dp(2),dp(2));
            card.setSelected(chosen);
            card.setContentDescription(theme.title);
            card.setFocusable(true);
            card.setOnClickListener(v->pick(theme,mode));
            android.graphics.drawable.GradientDrawable edge=AlpineUi.shape(host,colors.code,0,14);
            edge.setStroke(dp(chosen?2:1),chosen?palette.accent:palette.border);
            card.setBackground(edge);
            ImageView scene=new ImageView(host);
            scene.setBackground(AlpineUi.shape(host,colors.sky,0,11));
            scene.setClipToOutline(true);
            scene.setScaleType(ImageView.ScaleType.FIT_XY);
            scene.setImageDrawable(new ChatScene(colors,true));
            card.addView(scene,-1,dp(80));
            TextView name=label(theme.title+(chosen?"  ✓":""),12);
            name.setTextColor(chosen?colors.accent:colors.ink);
            name.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            name.setPadding(dp(8),0,dp(4),0);
            if(chosen) name.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(name,-1,dp(34));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(140),-2);
            lp.rightMargin=dp(8);
            rail.addView(card,lp);
        }
        scroll.scrollTo(x,0);
    }
}
