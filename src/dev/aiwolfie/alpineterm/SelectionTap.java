package dev.aiwolfie.alpineterm;

/** Track only taps that began with a selection already active. */
final class SelectionTap {
    private boolean pending;
    private float startX, startY;
    private int slop;

    void begin(boolean selected, float x, float y, int touchSlop) {
        pending = selected;
        startX = x;
        startY = y;
        slop = touchSlop;
    }

    void move(float x, float y) {
        float dx = x - startX, dy = y - startY;
        if (dx * dx + dy * dy > slop * slop) cancel();
    }

    void cancel() { pending = false; }

    boolean end(float x, float y, long elapsed, int longPressTimeout) {
        move(x, y);
        boolean tapped = pending && elapsed >= 0 && elapsed < longPressTimeout;
        cancel();
        return tapped;
    }
}
