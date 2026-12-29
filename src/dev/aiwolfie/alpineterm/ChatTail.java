package dev.aiwolfie.alpineterm;

/** Geometry and frame pacing for the native transcript. Distances are pixels. */
final class ChatTail {
    static boolean following(boolean pinned,boolean userMotion,int delta,int gap,int tolerance) {
        if(gap<=tolerance && delta>=0) return true;
        if(userMotion && delta<0 && gap>tolerance) return false;
        return pinned;
    }

    static boolean showJump(boolean populated,boolean pinned,int gap,int tolerance) {
        return populated && !pinned && gap>tolerance;
    }

    // Track a moving target instead of restarting a fixed scroll on every text delta.
    static int next(int y,int end,long frameMillis,boolean snap) {
        if(snap || end<=y+1) return end;
        long dt=Math.max(1,Math.min(48,frameMillis));
        return y+(int)Math.ceil((end-y)*-Math.expm1(-dt/62.0));
    }

    static long previewDelay(boolean offscreen,long sinceLast) {
        return offscreen ? Math.max(0,300-sinceLast) : 0;
    }
}
