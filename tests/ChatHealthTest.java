package dev.aiwolfie.alpineterm;

import java.nio.file.*;

public class ChatHealthTest {
    public static void main(String[] args) throws Exception {
        assert ChatHealth.swipe(false,14,90,8);
        assert !ChatHealth.swipe(false,36,130,9);
        assert !ChatHealth.swipe(false,12,85,60);
        assert ChatHealth.swipe(true,142,-96,12);
        assert !ChatHealth.swipe(true,142,100,10);
        assert ChatHealth.paintDelay(true,100)<ChatHealth.paintDelay(true,10000);
        assert ChatHealth.paintDelay(false,50)>ChatHealth.paintDelay(true,10000);
        assert ChatHealth.low(4096);
        assert !ChatHealth.low(256L*1024*1024);
        ChatHealth.Events ids=new ChatHealth.Events();
        assert ids.accept("x") && !ids.accept("x");
        assert ids.accept("") && ids.accept("");
        for(int i=0;i<2048;i++) assert ids.accept(""+i);
        assert ids.accept("x");
        Path tmp=Files.createTempDirectory("chat-health");
        Path old=Files.createFile(tmp.resolve("oc-bridge-123.txt"));
        Path fresh=Files.createFile(tmp.resolve("oc-bridge-444.txt"));
        Path keep=Files.createFile(tmp.resolve("notes.txt"));
        Path link=Files.createSymbolicLink(tmp.resolve("oc-bridge-333.txt"),keep);
        long now=System.currentTimeMillis();
        assert old.toFile().setLastModified(now-90000000);
        assert keep.toFile().setLastModified(now-90000000);
        ChatHealth.clean(tmp.toFile(),now);
        assert !Files.exists(old) && Files.exists(fresh) && Files.exists(keep) && Files.isSymbolicLink(link);
        for(Path path:new Path[]{link,fresh,keep,tmp}) Files.delete(path);
        System.out.println("Chat health checks passed");
    }
}
