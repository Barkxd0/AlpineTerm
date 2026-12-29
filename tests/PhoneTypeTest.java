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
        System.out.println("63 phone typography combinations passed");
    }
}
