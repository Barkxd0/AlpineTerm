"""Verify background status delivery with a queued UI and controlled config changes."""
from pathlib import Path
from tempfile import TemporaryDirectory
import subprocess
src=Path("src/dev/aiwolfie/alpineterm/ServerStatus.java").read_text()
src=src.replace("import android.app.Activity;", "import java.util.*;").replace("android.content.Context","Object")
probe="""
class Activity {
    final java.util.concurrent.BlockingQueue<Runnable> callbacks=new java.util.concurrent.LinkedBlockingQueue<>();
    Object getApplicationContext(){return this;}
    void runOnUiThread(Runnable callback){callbacks.add(callback);}
    boolean isFinishing(){return false;}
    boolean isDestroyed(){return false;}
    Runnable next() throws Exception {
        return Objects.requireNonNull(callbacks.poll(5,java.util.concurrent.TimeUnit.SECONDS));
    }
}
class AlpineMcpServer {
    static class ServerEntry { String name; ServerEntry(String name){this.name=name;} }
    static volatile List<ServerEntry> entries=List.of(new ServerEntry("other"));
    static List<ServerEntry> listCustomServers(Object app){return entries;}
}
class StatusProbe {
    public static void main(String[] args) throws Exception {
        Activity owner=new Activity();
        ServerStatus server=new ServerStatus();
        server.read(owner,(count,enabled)->{throw new AssertionError("stale result");});
        Runnable stale=owner.next();
        AlpineMcpServer.entries=List.of(new AlpineMcpServer.ServerEntry("rea"));
        boolean[] active={false};
        server.read(owner,(count,enabled)->active[0]=count==1 && enabled);
        stale.run();
        owner.next().run();
        assert active[0];
        AlpineMcpServer.entries=List.of();
        server.read(owner,(count,enabled)->active[0]=enabled);
        owner.next().run();
        assert !active[0];
        server.refresh(owner,count->{throw new AssertionError("paused result");});
        Runnable paused=owner.next();
        server.cancel();
        paused.run();
        System.out.println("REA enable, disable, stale reads and paused callbacks passed");
    }
}
"""
with TemporaryDirectory() as folder:
    path=Path(folder)/"StatusProbe.java"
    path.write_text(src.replace("Executors.newSingleThreadExecutor()", "Runnable::run")+probe)
    subprocess.run(["javac","--release","11","-d",folder,path],check=True)
    subprocess.run(["java","-ea","-cp",folder,"dev.aiwolfie.alpineterm.StatusProbe"],check=True)
