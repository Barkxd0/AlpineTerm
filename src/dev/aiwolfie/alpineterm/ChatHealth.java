package dev.aiwolfie.alpineterm;

import java.io.File;
import java.nio.file.Files;
import java.util.LinkedHashSet;

final class ChatHealth {
    static int paintDelay(boolean visible,int chars) {
        return !visible ? 1200 : chars<1024 ? 55 : chars<8192 ? 95 : 180;
    }

    static boolean swipe(boolean open,float start,float dx,float dy) {
        return Math.abs(dx)>2*Math.abs(dy) && (open ? dx < -64 : start<=28 && dx>64);
    }

    static boolean low(long bytes) { return bytes<256L*1024*1024; }

    static void clean(File dir,long now) {
        if(Files.isSymbolicLink(dir.toPath())) return;
        File[] files=dir.listFiles();
        if(files==null) return;
        for(File f:files) {
            if(!f.getName().matches("oc-bridge-[0-9]+[.]txt") || Files.isSymbolicLink(f.toPath())) continue;
            long modified=f.lastModified();
            if(f.isFile() && modified>0 && now-modified>86400000L) f.delete();
        }
    }

    // Only transport event IDs identify replays. Equal text deltas can be intentional.
    static final class Events {
        private final LinkedHashSet<String> seen=new LinkedHashSet<>();
        boolean accept(String id) {
            if(id.isEmpty()) return true;
            if(!seen.add(id)) return false;
            if(seen.size()>2048) seen.remove(seen.iterator().next());
            return true;
        }
    }
}
