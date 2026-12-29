package dev.aiwolfie.alpineterm;

public final class SelectionTapTest {
    public static void main(String[] args) {
        SelectionTap tap = new SelectionTap();
        tap.begin(true, 10, 10, 8);
        assert tap.end(10, 10, 60, 500);
        assert !tap.end(10, 10, 60, 500);
        tap.begin(true, 10, 10, 8);
        assert tap.end(13, 14, 140, 500);
        tap.begin(false, 10, 10, 8);
        assert !tap.end(10, 10, 60, 500);
        tap.begin(true, 10, 10, 8);
        assert !tap.end(10, 10, 500, 500);
        tap.begin(true, 10, 10, 8);
        tap.move(100, 10);
        assert !tap.end(10, 10, 150, 500);
        tap.begin(true, 10, 10, 8);
        assert !tap.end(20, 10, 80, 500);
        tap.begin(true, 10, 10, 8);
        tap.cancel();
        assert !tap.end(10, 10, 60, 500);
        System.out.println("8 selection gesture checks passed");
    }
}
