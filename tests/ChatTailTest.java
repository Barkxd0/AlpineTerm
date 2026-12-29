package dev.aiwolfie.alpineterm;

public class ChatTailTest {
    public static void main(String[] args) {
        assert ChatTail.following(true,false,-400,600,2);
        assert !ChatTail.following(true,true,-20,20,2);
        assert !ChatTail.following(false,false,15,90,2);
        assert ChatTail.following(false,true,30,1,2);
        assert !ChatTail.showJump(false,false,100,2);
        assert !ChatTail.showJump(true,false,1,2);
        assert !ChatTail.showJump(true,true,100,2);
        assert ChatTail.showJump(true,false,100,2);
        assert ChatTail.previewDelay(false,20)==0;
        assert ChatTail.previewDelay(true,20)==280;
        assert ChatTail.previewDelay(true,800)==0;
        assert ChatTail.next(0,99999,16,true)==99999;
        assert ChatTail.next(1000,500,16,false)==500;
        for(int frame:new int[]{8,11,16,33,50}) {
            int y=0,end=34000;
            for(int tick=0;tick<300;tick++) {
                if(tick<160 && tick%4==0) end+=42;
                int next=ChatTail.next(y,end,frame,false);
                assert next>=y && next<=end;
                if(y<end) assert next>y;
                y=next;
            }
            assert y==end;
        }
        System.out.println("Scroll pacing, drag, layout, jump visibility and moving targets passed");
    }
}
