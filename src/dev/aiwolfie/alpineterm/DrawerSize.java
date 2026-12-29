package dev.aiwolfie.alpineterm;

final class DrawerSize {
    static int width(int availablePx, int capPx) {
        return Math.min(capPx, Math.round(availablePx * .82f));
    }
}
