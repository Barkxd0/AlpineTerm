package dev.aiwolfie.alpineterm;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import java.util.Random;

/** Small deterministic scenes shared by the wallpaper and theme swatches. */
final class ChatScene extends Drawable {
    private final ChatTheme.Colors colors;
    private final boolean tile;
    private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path=new Path();
    private final Random random=new Random();
    private float w,h,s;
    private Shader sky;
    private float phase;
    void advance(){phase+=.025f;invalidateSelf();}
    ChatScene(ChatTheme.Colors colors, boolean tile) {
        this.colors=colors;
        this.tile=tile;
    }
    @Override protected void onBoundsChange(Rect r) {
        w=r.width(); h=r.height(); s=Math.min(w,h);
        if(s>0) sky=new LinearGradient(0,0,w*.45f,h,colors.sky,colors.horizon,Shader.TileMode.CLAMP);
    }
    private void paint(int color, int opacity) {
        p.setColor(color);
        p.setAlpha(opacity);
        p.setStyle(Paint.Style.FILL);
    }
    private void haze(Canvas c,float x,float y,float radius,int color,int alpha) {
        p.setShader(new RadialGradient(x,y,radius,color,color&0xffffff,Shader.TileMode.CLAMP));
        p.setAlpha(alpha);
        c.drawCircle(x,y,radius,p);
        p.setShader(null);
    }
    private void stars(Canvas c,int count,int color) {
        for(int i=0;i<count;i++) {
            float x=random.nextFloat()*w, y=random.nextFloat()*h;
            float r=Math.max(.6f,s*(tile?.004f:.00115f))*(.4f+random.nextFloat());
            paint(color,34+random.nextInt(tile?146:94));
            c.drawCircle(x,y,r,p);
            if(i%37==0) {
                haze(c,x,y,r*8,color,55);
                paint(color,140);
                p.setStrokeWidth(r*.6f);
                c.drawLine(x-r*4,y,x+r*4,y,p);
                c.drawLine(x,y-r*4,x,y+r*4,p);
            }
        }
    }
    private void planet(Canvas c) {
        float x=w*(tile?.79f:.17f),y=h*(tile?.37f:.21f),r=s*(tile?.106f:.032f);
        int shade=colors.light?0xff6946bb:0xffb091fa;
        haze(c,x,y,r*2.8f,shade,45);
        c.save();
        c.rotate(-19,x,y);
        paint(shade,160);
        p.setStrokeWidth(r*.07f);
        p.setStyle(Paint.Style.STROKE);
        c.drawArc(x-r*1.95f,y-r*.39f,x+r*1.95f,y+r*.39f,180,180,false,p);
        paint(shade,tile?220:140);
        p.setShader(new LinearGradient(x-r,y-r,x+r,y+r,0xffd0b1ff,0xff42268c,Shader.TileMode.CLAMP));
        c.drawCircle(x,y,r,p);
        p.setShader(null);
        paint(colors.light?shade:0xffddccff,156);
        p.setStyle(Paint.Style.STROKE);
        c.drawArc(x-r*1.95f,y-r*.39f,x+r*1.95f,y+r*.39f,0,180,false,p);
        c.restore();
    }
    private void ridge(Canvas c,float base,float amp,int n,int color,boolean smooth) {
        path.reset();
        path.moveTo(0,h);
        path.lineTo(0,h*base);
        for(int i=0;i<n;i++) {
            float x=w*i/n,dx=w/n, y=h*(base-amp*(.22f+.78f*random.nextFloat()));
            if(smooth) path.cubicTo(x+dx*.32f,y,x+dx*.68f,h*(base+amp*.38f),x+dx,h*base);
            else {
                path.lineTo(x+dx*.47f,y);
                path.lineTo(x+dx,h*(base-amp*random.nextFloat()*.34f));
            }
        }
        path.lineTo(w,h);
        path.close();
        paint(color,255);
        c.drawPath(path,p);
    }
    private void landscape(Canvas c) {
        ChatTheme t=colors.theme;
        int hue=colors.accent;
        int dark=colors.light?colors.horizon:ChatTheme.mix(colors.sky,0xff03030f,.5f);
        int far=ChatTheme.mix(colors.horizon,hue,tile?.36f:.19f);
        float base=tile?.78f:.85f;
        if(t==ChatTheme.CITY) {
            haze(c,w*.73f,h*.68f,w*.47f,0xfff668af,colors.light?45:82);
            for(int layer=0;layer<2;layer++) {
                float x=0;
                while(x<w) {
                    float bw=w*(.022f+random.nextFloat()*.045f);
                    float y=h*(base+.11f*layer-random.nextFloat()*(tile?.33f:.18f));
                    paint(layer==0?far:dark,255);
                    c.drawRect(x,y,x+bw,h,p);
                    for(int i=0;i<10;i++) {
                        paint(random.nextBoolean()?hue:0xff6da8ff,70+random.nextInt(90));
                        float xx=x+bw*(.12f+.26f*random.nextInt(3)), yy=y+bw*(.15f+.28f*random.nextInt(10));
                        c.drawRect(xx,yy,xx+bw*.11f,yy+bw*.12f,p);
                    }
                    x+=bw+w*.004f;
                }
            }
            return;
        }
        boolean water=t==ChatTheme.LAKE || t==ChatTheme.OCEAN;
        boolean dunes=t==ChatTheme.DUNES;
        if(water || dunes || t==ChatTheme.WINTER) {
            float x=w*.76f,y=h*(tile?.39f:.57f);
            haze(c,x,y,s*.24f,hue,65);
            paint(colors.light?hue:0xfffff5d9,tile?228:100);
            c.drawCircle(x,y,s*(tile?.075f:.028f),p);
        }
        if(water || dunes) {
            ridge(c,base-.06f,.18f,2,far,true);
            ridge(c,base,.18f,3,ChatTheme.mix(far,dark,.38f),true);
            ridge(c,base+.1f,.17f,2,dark,true);
            if(water) for(int i=0;i<65;i++) {
                float y=h*(base+.17f*random.nextFloat());
                float x=w*(.75f+.22f*(random.nextFloat()-.5f));
                paint(hue,40+random.nextInt(60));
                p.setStrokeWidth(Math.max(1,s*.002f));
                c.drawLine(x,y,x+w*.045f*random.nextFloat(),y,p);
            }
        } else if(t==ChatTheme.FOREST || t==ChatTheme.WINTER) {
            ridge(c,base,.18f,2,far,true);
            for(int i=0;i<40;i++) {
                float x=w*random.nextFloat(), height=h*(.12f+.32f*Math.abs(x/w-.5f));
                height*=.45f+random.nextFloat();
                paint(dark,210);
                for(int k=0;k<3;k++) {
                    float y=h*(base+.09f)-height*(1-k*.22f),dx=height*(.16f+.035f*k);
                    path.reset(); path.moveTo(x,y); path.lineTo(x-dx,y+height*.6f); path.lineTo(x+dx,y+height*.6f); path.close();
                    c.drawPath(path,p);
                }
            }
            ridge(c,base+.09f,.1f,3,dark,true);
            if(t==ChatTheme.FOREST) for(int i=0;i<28;i++) {
                float x=random.nextFloat()*w,y=random.nextFloat()*h;
                haze(c,x,y,s*.026f,hue,72);
                paint(hue,175); c.drawCircle(x,y,s*.0028f,p);
            }
        } else {
            ridge(c,base,tile?.39f:.23f,7,far,false);
            ridge(c,base+.06f,.20f,9,ChatTheme.mix(far,dark,.45f),false);
            ridge(c,base+.12f,.16f,6,dark,false);
        }
    }
    @Override public void draw(Canvas c) {
        if(s<=0) return;
        if(!colors.light && colors.theme==ChatTheme.AMOLED){
            p.setShader(null);
            paint(0xff000000,255);
            c.drawRect(getBounds(),p);
            return;
        }
        c.save();
        c.translate(getBounds().left,getBounds().top);
        random.setSeed(773+colors.theme.ordinal());
        paint(colors.sky,255);
        p.setShader(sky);
        c.drawRect(0,0,w,h,p);
        p.setShader(null);
        ChatTheme t=colors.theme;
        if(t==ChatTheme.RIDGE) {
            // Topographic lines stay clear of the middle of the transcript.
            haze(c,w*.83f,h*.09f,s*.68f,colors.accent,colors.light?14:23);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1,s*.0011f));
            p.setColor(colors.accent);
            for(int i=0;i<19;i++){
                float y=h*(.17f-i*.014f);
                p.setAlpha(10+i%5*3);
                path.reset();
                path.moveTo(0,y-h*.095f);
                path.cubicTo(w*.28f,y+h*.033f,w*.48f,y-h*.19f,w*.68f,y-h*.08f);
                path.cubicTo(w*.84f,y,w*.86f,y+h*.14f,w,y+h*.10f);
                c.drawPath(path,p);
            }
            p.setStyle(Paint.Style.FILL);
        } else if(t.top!=t.bottom) {
            int accent=colors.light?colors.accent:t.accent;
            haze(c,w*.82f,h*.18f,w*.72f,t==ChatTheme.NEBULA?0xffdc518c:accent,colors.light?26:52);
            if(t==ChatTheme.NEBULA) {
                haze(c,w*.19f,h*.54f,s*.72f,0xff883ac9,colors.light?26:50);
                planet(c);
            }
            if(t==ChatTheme.SEA || t==ChatTheme.AURORA) {
                for(int i=0;i<9;i++) {
                    float x=w*random.nextFloat();
                    int tint=i%2==0?accent:0xff22dac7;
                    p.setShader(new LinearGradient(x,0,x,h*.72f,tint,tint&0xffffff,Shader.TileMode.CLAMP));
                    p.setAlpha(colors.light?30:66);
                    path.reset(); path.moveTo(x,0);
                    path.cubicTo(x+w*.07f,h*.4f,x-w*.25f,h*.38f,x+w*.18f,h*.8f);
                    path.lineTo(x+w*.13f,0); path.close(); c.drawPath(path,p);
                    p.setShader(null);
                }
            }
            stars(c,tile?42:225,colors.light?accent:0xfff4e8ff);
            if(t!=ChatTheme.STARS && t!=ChatTheme.NEBULA && t!=ChatTheme.AURORA && t!=ChatTheme.SEA)
                landscape(c);
        }
        if(tile) {
            paint(colors.surface,246); c.drawRoundRect(w*.055f,h*.085f,w*.64f,h*.6f,s*.09f,s*.09f,p);
            paint(colors.ink,245); c.drawRoundRect(w*.12f,h*.18f,w*.54f,h*.24f,6,6,p);
            paint(colors.muted,220); c.drawRoundRect(w*.12f,h*.30f,w*.42f,h*.345f,6,6,p);
            paint(colors.accent,255); c.drawRoundRect(w*.12f,h*.405f,w*.34f,h*.52f,s*.06f,s*.06f,p);
            paint(colors.surface,235); c.drawRoundRect(w*.055f,h*.80f,w*.52f,h*.94f,s*.08f,s*.08f,p);
            for(int i=0;i<4;i++) {
                paint(i==0?colors.accent:i==1?0xff34d399:i==2?0xffffc365:0xfffb7185,255);
                c.drawCircle(w*(.135f+.1f*i),h*.87f,s*.035f,p);
            }
        }
        if(phase!=0 && !tile){
            for(int i=0;i<14;i++){
                float x=w*((i*37)%97)/97f,y=h*(.48f+.43f*(float)Math.cos(i*8+phase*.4));
                haze(c,x,y,s*.016f,colors.accent,42+(int)(36*Math.sin(i+phase*3)));
            }
        }
        c.restore();
    }
    @Override public int getOpacity(){return PixelFormat.OPAQUE;}
    @Override public void setAlpha(int alpha){}
    @Override public void setColorFilter(ColorFilter filter){}
}
