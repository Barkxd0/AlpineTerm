package dev.aiwolfie.alpineterm;

import android.app.Activity;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

/** Reading opencode.json can block on a configuration write. Keep that off the UI thread. */
final class ServerStatus {
    private static final Executor IO=Executors.newSingleThreadExecutor();
    private volatile int generation;
    void cancel(){ generation++; }
    void refresh(Activity owner, IntConsumer display) {
        read(owner,(count,rea)->display.accept(count));
    }
    interface Result { void show(int count,boolean rea); }
    void read(Activity owner, Result display) {
        int request=++generation;
        android.content.Context app=owner.getApplicationContext();
        IO.execute(()->{
            if(request!=generation)return;
            java.util.List<AlpineMcpServer.ServerEntry> entries=AlpineMcpServer.listCustomServers(app);
            int count=entries.size();
            boolean rea=entries.stream().anyMatch(entry->"rea".equals(entry.name));
            owner.runOnUiThread(()->{
                if(request==generation && !owner.isFinishing() && !owner.isDestroyed())display.show(count,rea);
            });
        });
    }
}
