import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.io.File;

// Desktop font metrics for the phone toolbar. Run from the project root with -ea.
public final class PhoneLayoutTest {
    static final FontRenderContext context=new FontRenderContext(null,true,true);
    static float width(Font font,String text) {
        return (float)font.getStringBounds(text,context).getWidth();
    }
    public static void main(String[] args) throws Exception {
        Font bold=Font.createFont(Font.TRUETYPE_FONT,new File("res/font/phone_bold.ttf"));
        Font regular=Font.createFont(Font.TRUETYPE_FONT,new File("res/font/phone_sans.ttf"));
        int checks=0;
        for(int phone:new int[]{320,350,360,384,393,412,480,540}) {
            for(float scale:new float[]{1,1.15f,1.3f,1.5f,2}) {
                // The store uses two icon actions instead of a text refresh button.
                float titleSlot=phone-24-48-48-4-48-4;
                assert width(bold.deriveFont(14f),"Package store")<=titleSlot;
                // Four equal tabs in one row, with 3dp padding on each side.
                float tabSlot=(phone-24-8)/4-6;
                for(String category:new String[]{"Popular","Android","Reverse","Installed"})
                    for(Font face:new Font[]{regular,bold}) {
                        float size=13*scale;
                        while(size>10 && width(face.deriveFont(size),category)>tabSlot)
                            size=Math.max(10,size-1);
                        assert width(face.deriveFont(size),category)<=tabSlot : category;
                    }
                float nameSlot=phone-24-4-76-20-(scale>1.25f?0:36);
                for(String word:new String[]{"android-","tools-","fastboot"})
                    assert width(bold.deriveFont(14*scale),word)<=nameSlot;
                Font pill=bold.deriveFont(12*scale);
                float mode=Math.min(74,Math.max(40,18+width(pill,"Build")));
                for(int gutter:new int[]{6,12,24}) {
                    float slot=phone-2*gutter-3*44-mode-6;
                    assert slot>=44 : phone+" "+slot;
                    if(scale==1 && gutter==12) assert width(pill,"Auto ▾")+16<=slot;
                    assert phone-2*gutter-20-2*42-16>100;
                    // Each setup action has its own row. At the largest scales allow word wrapping.
                    float stack=Math.min(phone-2*gutter-4,340)-20;
                    for(String action:new String[]{"Install & start","Installing…","Retry Install","Open Terminal"}) {
                        boolean terminal=action.equals("Open Terminal");
                        float room=stack-(terminal?32:36);
                        Font face=(terminal?regular:bold).deriveFont(14*scale);
                        if(scale<=1.3f) assert width(face,action)<=room : action;
                        for(String word:action.split(" ")) assert width(face,word)<=room : word;
                    }
                    checks++;
                }
                if(scale==1) {
                    assert width(bold.deriveFont(13f),"Network")<(phone-36)/3;
                    assert width(regular.deriveFont(11f),"●  18h")<66;
                    assert width(bold.deriveFont(16f),"Sessions")<phone*.82-24-132-8;
                }
            }
        }
        System.out.println(checks+" phone width and font scale combinations checked");
    }
}
