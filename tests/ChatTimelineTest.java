package dev.aiwolfie.alpineterm;

import java.util.*;

public class ChatTimelineTest {
    static ChatTimeline.Step<Object> tool(Object id,String command,boolean running,boolean failed,long start,long duration) {
        return new ChatTimeline.Step<>(id,false,command,running,failed,start,duration);
    }
    public static void main(String[] args) {
        ChatTimeline<Object> feed=new ChatTimeline<>();
        Object a=new Object(), b=new Object(), c=new Object();
        ChatTimeline.Slot<Object> initial=feed.accept(tool(a,"compile",true,false,1000,0));
        feed.accept(new ChatTimeline.Step<>(b,true,"",false,false,2000,2000));
        assert initial.block.heading(true,63000).equals("Working 1m 2s");
        assert initial.block.preview().equals("compile");
        assert feed.accept(tool(a,"compile",false,false,1000,3300))==initial;
        ChatTimeline.Block<Object> first=feed.boundary("");
        assert first.tools==1 && first.thoughts==1 && first.running==0;
        assert first.heading(true,999999).equals("Worked 3s");
        assert feed.boundary("")==null;
        ChatTimeline.Block<Object> second=feed.accept(tool(c,"test",true,false,10000,0)).block;
        assert second!=first;
        feed.accept(tool(a,"compile",false,true,1000,3300));
        assert first.failed==1 && first.steps.size()==2;
        assert second.tools==1 && second.failed==0 && second.running==1;
        assert feed.tail()==second;
        feed.accept(tool(c,"test",false,false,10000,125000));
        feed.boundary("");
        assert second.heading(false,0).equals("Worked 2m 5s");
        assert first.heading(false,0).equals("Worked 3s");
        assert feed.tail()==null;
        feed.clear();
        assert feed.accept(tool(a,"new",true,false,20,0)).block!=first;
        assert feed.boundary("Stopped").heading(false,50).equals("Stopped");
        List<Boolean> rows=new ArrayList<>();
        rows.add(false);
        for(int stage=0;stage<3;stage++) {
            for(int i=0;i<54;i++) {
                boolean thought=i<20;
                feed.accept(new ChatTimeline.Step<>(new Object(),thought,"tool",false,stage==1 && i==40,0,0));
                rows.add(true);
            }
            ChatTimeline.Block<Object> block=feed.boundary("");
            assert block.tools==34 && block.thoughts==20 && block.failed==(stage==1?1:0);
            assert block.heading(false,0).equals("Activity");
            rows.add(false);
        }
        assert ChatTimeline.pageStart(rows.size(),2,rows::get)==111;
        assert ChatTimeline.pageStart(rows.size(),4,rows::get)==56;
        assert ChatTimeline.pageStart(rows.size(),40,rows::get)==0;
        System.out.println("Timeline passed for 102 calls, 60 thoughts, 3 reports, late updates, isolated counts, timing and paging");
    }
}
