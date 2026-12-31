package dev.aiwolfie.alpineterm;

import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.io.File;

public class PhoneTypeTest {
    public static void main(String[] args) throws Exception {
        Font face=Font.createFont(Font.TRUETYPE_FONT,new File("res/font/phone_sans.ttf"));
        FontRenderContext metrics=new FontRenderContext(null,true,true);
        for(float size:new float[]{10,10.5f,11,12,12.5f,14,15,18,20}) {
            float last=0;
            for(float scale:new float[]{.85f,1,1.15f,1.3f,1.4f,1.5f,2}) {
                float sp=PhoneType.compact(size,scale);
                assert sp>=9.5 && sp<size;
                assert sp*scale>last;
                last=sp*scale;
                if(size==10) assert face.deriveFont(last).getStringBounds("12 tokens",metrics).getWidth()<130;
            }
        }
        int cases=0;
        for(int phone:new int[]{280,320,360,375,390,400,412,480,540,599})
            for(float density:new float[]{1,1.5f,2,2.375f,2.625f,3,4})
                for(float scale:new float[]{.85f,1,1.15f,1.3f,1.5f,2})
                    for(String effort:new String[]{"Auto","Medium","Extra high",""}){
                        Font font=face.deriveFont(PhoneType.compact(10,scale)*scale*density);
                        int[] widths=new int[4];
                        String[] labels={"Build","Allow all",effort,"Prompts"};
                        for(int i=0;i<4;i++) widths[i]=labels[i].isEmpty()?-1:
                                (int)Math.ceil(font.getStringBounds(labels[i],metrics).getWidth());
                        int room=Math.round((phone-144)*density);
                        PhoneType.Strip chosen=PhoneType.Strip.fit(room,widths,density);
                        if(chosen.width(widths,density)>room)assert chosen==PhoneType.Strip.TEXT;
                        for(PhoneType.Strip style:PhoneType.Strip.values()){
                            if(style==chosen)break;
                            assert style.width(widths,density)>room;
                        }
                        if(phone>=390 && scale<=1.3f && effort.equals("Auto"))
                            assert chosen.width(widths,density)<=room:phone+" "+density+" "+scale;
                        cases++;
                    }
        assert PhoneType.Strip.fit(260,new int[]{31,50,30,43},1)==PhoneType.Strip.TIGHT;
        assert PhoneType.Strip.fit(400,new int[]{31,50,30,43},1)==PhoneType.Strip.FULL;
        System.out.println(cases+" chat toolbar width, density, scale and label combinations passed");
        System.out.println("63 phone typography combinations passed");
    }
}
