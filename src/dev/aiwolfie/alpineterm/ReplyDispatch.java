package dev.aiwolfie.alpineterm;

import java.util.concurrent.Executor;
import java.util.function.BiConsumer;

/** Only adjacent cumulative text snapshots can supersede one another. */
final class ReplyDispatch implements BiConsumer<String,String> {
    private final Executor ui;
    private final BiConsumer<String,String> sink;
    private Snapshot pending;

    ReplyDispatch(Executor ui,BiConsumer<String,String> sink) {
        this.ui=ui;
        this.sink=sink;
    }

    private final class Snapshot implements Runnable {
        String text;
        Snapshot(String text) { this.text=text; }
        public void run() {
            String current;
            synchronized(ReplyDispatch.this) {
                if(pending==this) pending=null;
                current=text;
            }
            sink.accept("stream",current);
        }
    }

    @Override public synchronized void accept(String kind,String value) {
        if("stream".equals(kind)) {
            if(pending!=null) pending.text=value;
            else ui.execute(pending=new Snapshot(value));
        } else {
            pending=null;
            ui.execute(()->sink.accept(kind,value));
        }
    }
}
