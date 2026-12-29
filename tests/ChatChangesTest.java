package dev.aiwolfie.alpineterm;

public final class ChatChangesTest {
    public static void main(String[] args) {
        assert ChatChanges.diff("a","a").isEmpty();
        assert ChatChanges.diff("","hello").equals("+ hello\n");
        assert ChatChanges.diff("one","").equals("- one\n");
        assert ChatChanges.diff("a\nb\nc","a\nx\nc").equals("- b\n+ x\n");
        assert ChatChanges.diff("a\nb\nc","z\nb\ny").equals("- a\n+ z\n  b\n- c\n+ y\n");
        assert ChatChanges.diff("a\nb","a\nb\nc").equals("+ c\n");
        assert ChatChanges.diff("x\n".repeat(1000),"y\n".repeat(1000)).equals("- x\n".repeat(1000)+"+ y\n".repeat(1000));
        assert ChatChanges.estimate("")==0;
        assert ChatChanges.estimate("hello")==2;
        assert ChatChanges.estimate("東京")==2;
        System.out.println("10 change viewer and token estimate checks passed");
    }
}
