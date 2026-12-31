package dev.aiwolfie.alpineterm;

/** Sizes are in sp so Android still applies the user's font scale. */
final class PhoneType {
    // Keep labels and the Android font scale. Drop decorative glyphs last,
    // retaining the permission icon until even that would cause overflow.
    enum Strip {
        FULL(5,5,4,15), TIGHT(3,3,2,15), SIMPLE(4,3,2,3), ACCESS(3,3,2,2), TEXT(3,3,0,0);
        final int padding,margin,gap,icons;
        Strip(int padding,int margin,int gap,int icons){
            this.padding=padding;this.margin=margin;this.gap=gap;this.icons=icons;
        }
        boolean icon(int i){return (icons & (1<<i))!=0;}
        int width(int[] labels,float density){
            int total=0;
            for(int i=0;i<labels.length;i++){
                if(labels[i]<0)continue;
                int glyph=icon(i)?Math.round(13*density)+Math.round(gap*density):0;
                if(total>0)total+=Math.round(margin*density);
                total+=Math.max(Math.round(40*density),labels[i]+glyph+2*Math.round(padding*density));
            }
            return total;
        }
        static Strip fit(int available,int[] labels,float density){
            for(Strip style:values())if(style.width(labels,density)<=available)return style;
            return TEXT;
        }
    }

    static float compact(float sp,float scale) {
        float reduction=Math.min(0.09f,Math.max(0,scale-1f)*0.30f);
        float factor=sp>=14 ? .88f : .92f;
        return Math.min(sp,Math.max(9.5f,sp*(factor-reduction)));
    }
}
