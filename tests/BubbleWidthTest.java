package dev.aiwolfie.alpineterm;

public final class BubbleWidthTest {
    public static void main(String[] args) {
        assert BubbleWidth.limit(350,true,560)==301;
        assert BubbleWidth.limit(600,false,560)==420;
        assert BubbleWidth.limit(1200,false,560)==560;
        for(int width:new int[]{280,320,360,412,560,600,800,960,1200,1920})
            for(boolean phone:new boolean[]{true,false})
                for(int density:new int[]{1,2,3,4}){
                    int available=width*density;
                    int limit=BubbleWidth.limit(available,phone,560*density);
                    assert limit<=560*density && limit<available;
                    assert limit>=60*density;
                }
        System.out.println("Phone and tablet bubble bounds passed for 80 width/density cases");
    }
}
