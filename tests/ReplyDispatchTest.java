package dev.aiwolfie.alpineterm;

import java.util.*;

public class ReplyDispatchTest {
    public static void main(String[] args) {
        Queue<Runnable> queue=new ArrayDeque<>();
        List<String> seen=new ArrayList<>();
        ReplyDispatch dispatcher=new ReplyDispatch(queue::add,(k,v)->seen.add(k+"="+v));
        for(int i=1;i<=10000;i++) dispatcher.accept("stream",""+i);
        assert queue.size()==1;
        dispatcher.accept("reply","final");
        dispatcher.accept("tool_card","start");
        dispatcher.accept("stream","a");
        dispatcher.accept("stream","ab");
        queue.remove().run();
        dispatcher.accept("stream","abc");
        dispatcher.accept("error","interrupted");
        dispatcher.accept("done","");
        while(!queue.isEmpty()) queue.remove().run();
        assert seen.equals(Arrays.asList("stream=10000","reply=final","tool_card=start","stream=abc","error=interrupted","done=")) : seen;
        dispatcher.accept("stream","second");
        queue.remove().run();
        assert seen.get(6).equals("stream=second");
        System.out.println("10,000 preview burst and reply, tool, error and completion ordering passed");
    }
}
