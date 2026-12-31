package dev.aiwolfie.alpineterm;

public final class ChatThemeTest {
    private static double channel(int value) {
        double f=(value&255)/255.0;
        return f<=.04045 ? f/12.92 : Math.pow((f+.055)/1.055,2.4);
    }
    private static double lum(int color) {
        return .2126*channel(color>>16)+.7152*channel(color>>8)+.0722*channel(color);
    }
    private static double contrast(int a,int b) {
        return (Math.max(lum(a),lum(b))+.05)/(Math.min(lum(a),lum(b))+.05);
    }
    public static void main(String[] args) {
        assert ChatTheme.isLight(ChatTheme.AUTO,false);
        assert !ChatTheme.isLight(ChatTheme.AUTO,true);
        assert ChatTheme.isLight(ChatTheme.LIGHT,true);
        assert !ChatTheme.isLight(ChatTheme.DARK,false);
        assert ChatTheme.read("missing")==ChatTheme.FROST;
        int checked=0;
        for(ChatTheme theme:ChatTheme.values()) {
            assert ChatTheme.read(theme.name())==theme;
            for(boolean light:new boolean[]{false,true}) {
                ChatTheme.Colors c=new ChatTheme.Colors(theme,light);
                for(int bg:new int[]{c.sky,c.horizon,c.panel,c.code,c.bubble}) {
                    assert contrast(c.ink,bg)>=4.5 : theme+" text";
                }
                assert contrast(c.accent,c.panel)>=4.5 : theme+" accent "+light+" "+contrast(c.accent,c.panel);
                assert contrast(c.muted,c.panel)>=4.5 : theme+" muted";
                assert contrast(c.onAccent,c.accent)>=4.5 : theme+" filter";
                assert c.sheet!=c.row && c.row!=c.selectedRow;
                for(int bg:new int[]{c.sheet,c.row,c.selectedRow}) {
                    assert contrast(c.ink,bg)>=4.5 : theme+" menu title";
                    assert contrast(c.muted,bg)>=4.5 : theme+" menu detail";
                    assert contrast(c.accent,bg)>=4.5 : theme+" menu selection";
                }
                java.util.Set<Integer> inks=new java.util.HashSet<>();
                for(ChatTheme.Chip chip:ChatTheme.Chip.values()){
                    int ink=chip.ink(light);
                    assert inks.add(ink):"Repeated toolbar color";
                    assert contrast(ink,chip.fill(light))>=4.5:chip+" toolbar "+light;
                    assert contrast(ink,c.row)>=4.5:chip+" menu "+theme;
                    assert contrast(ink,ChatTheme.mix(c.row,ink,.10f))>=4.5:chip+" selection "+theme;
                }
                checked++;
            }
        }
        System.out.println(checked+" palettes checked, including contrast and saved selection");
    }
}
