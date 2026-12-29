package dev.aiwolfie.alpineterm;

public class DrawerSizeTest {
    public static void main(String[] args) {
        assert DrawerSize.width(1200,990)==984;
        assert DrawerSize.width(1920,990)==990;
        assert DrawerSize.width(280,660)==230;
        assert DrawerSize.width(0,660)==0;
        for(float density:new float[]{1,1.5f,2,2.4f,3,4}) {
            int cap=Math.round(660*density);
            for(int width=160;width<=4096;width++) {
                int panel=DrawerSize.width(width,cap);
                assert panel>0 && panel<=cap && panel<width;
                assert width-panel>=Math.floor(width*.18);
                assert panel==cap || Math.abs(panel-width*.82)<.51;
            }
        }
        System.out.println("Drawer bounds passed, including 984px drawer and 216px gap at 1200px");
    }
}
