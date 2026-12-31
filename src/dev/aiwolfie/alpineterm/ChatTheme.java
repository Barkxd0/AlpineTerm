package dev.aiwolfie.alpineterm;

enum ChatTheme {
    RIDGE("Ridgeline",0x0c1d21,0x090f13,0x76e3cf),
    FROST("Frost",0x070b11,0x070b11,0x65caff),
    AMOLED("AMOLED",0x000000,0x000000,0x8ec5ff),
    DISCORD("Discord",0x141417,0x141417,0x949bff),
    OBSIDIAN("Obsidian",0x0b0c10,0x0b0c10,0xb0b8cd),
    STARS("Starry Night",0x0a1028,0x192952,0x98afff),
    NEBULA("Nebula",0x1b1236,0x0d1a30,0xc68aff),
    LAKE("Moonlit Lake",0x091327,0x143254,0x9bd2ff),
    OCEAN("Ocean Dusk",0x121936,0x124766,0x67d8ff),
    FOREST("Firefly Forest",0x071b19,0x1a351e,0xc0ed68),
    DUNES("Dune Night",0x211838,0x563037,0xffc07b),
    CITY("Neon Skyline",0x160f2d,0x432042,0xff82c0),
    SEA("Deep Sea",0x08353e,0x04121e,0x36dff1),
    EMBER("Ember Peaks",0x231515,0x54200e,0xff9858),
    WINTER("Winter Night",0x0a162b,0x26384c,0xa5daff),
    PEAKS("Twilight Peaks",0x1b1530,0x342753,0xc8b3ff),
    AURORA("Midnight Aurora",0x091027,0x17112a,0xb09aff);

    static final int LIGHT=0, DARK=1, AUTO=2;
    final String title;
    final int top, bottom, accent;
    ChatTheme(String title, int top, int bottom, int accent) {
        this.title=title;
        this.top=top|0xff000000;
        this.bottom=bottom|0xff000000;
        this.accent=accent|0xff000000;
    }
    static ChatTheme read(String saved) {
        for (ChatTheme theme:values()) if(theme.name().equals(saved)) return theme;
        return FROST;
    }
    static boolean isLight(int mode, boolean night) {
        return mode==LIGHT || (mode==AUTO && !night);
    }
    static int mix(int a,int b,float fraction) {
        int result=0xff000000;
        for(int shift=0;shift<=16;shift+=8) {
            int x=(a>>shift)&255, y=(b>>shift)&255;
            result|=Math.round(x+(y-x)*fraction)<<shift;
        }
        return result;
    }
    // Control identity stays constant across wallpapers. Only luminance mode changes the tones.
    enum Chip {
        BUILD(0xff50e3a4,0xff006440), PLAN(0xff48e5dc,0xff006560),
        REASON(0xffba98ff,0xff602bb4), PROMPTS(0xffbdcbd6,0xff405469),
        ASK(0xff71c9ff,0xff005e91), ALLOW(0xffffc440,0xff814800),
        RULES(0xffa7baff,0xff3d4d9f);
        final int darkInk,lightInk;
        Chip(int darkInk,int lightInk){this.darkInk=darkInk;this.lightInk=lightInk;}
        int ink(boolean light){return light?lightInk:darkInk;}
        int fill(boolean light){return mix(light?0xffffffff:0xff071019,ink(light),this==ALLOW?.12f:.05f);}
        int outline(boolean light){return mix(fill(light),ink(light),this==ALLOW?.68f:.25f);}
    }

    static final class Colors {
        final ChatTheme theme;
        final boolean light;
        final int sheet,row,rowBorder,selectedRow,onAccent;
        final int sky,horizon,surface,panel,code,ink,muted,accent,border,bubble;
        Colors(ChatTheme theme,boolean light) {
            this.theme=theme;
            this.light=light;
            int hue=theme.accent;
            boolean black=!light && theme==AMOLED;
            sky=light?mix(0xffffffff,hue,.12f):theme.top;
            horizon=light?mix(0xffffffff,hue,.16f):theme.bottom;
            ink=light?0xff12182b:mix(0xffffffff,hue,.13f);
            accent=light?mix(hue,0xff12142a,.63f):hue;
            muted=light?mix(ink,accent,.68f):mix(ink,sky,.24f);
            surface=black?0xff000000:light?0xfffcfdff:mix(sky,hue,.085f);
            panel=black?0xff101217:light?mix(0xffffffff,hue,.16f):mix(sky,hue,.14f);
            bubble=light?mix(0xffffffff,hue,.24f):mix(sky,hue,.22f);
            border=mix(panel,accent,light?.27f:.26f);
            // Keep large menu surfaces neutral and reserve the strongest hue for selection.
            sheet=black?0xff060709:light?0xfff3f5fa:mix(0xff0c0e17,sky,.18f);
            row=black?0xff121418:light?0xffffffff:mix(0xff191c28,sky,.16f);
            rowBorder=mix(row,ink,light?.14f:.12f);
            selectedRow=mix(row,accent,light?.08f:.10f);
            onAccent=light?0xffffffff:0xff10101b;
            code=black?0xff000000:light?mix(0xffffffff,hue,.075f):mix(sky,0xff030409,.63f);
        }
    }
}
