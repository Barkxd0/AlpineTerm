package dev.aiwolfie.alpineterm;
import java.util.*;
public class ContextDigestTest {
    public static void main(String[] args){
        List<String> files=Arrays.asList("main/Chat.java","Chat/History.java","unrelated");
        assert ContextDigest.rank("Chat history",files,80).equals("Chat/History.java\nmain/Chat.java\n");
        assert ContextDigest.rank("Chat history",files,16).equals("main/Chat.java\n");
        assert ContextDigest.rank("none",files,20).isEmpty();
        assert ContextDigest.clip("a😀b",3).equals("a…");
        assert ContextDigest.clip("same",4).equals("same");
        System.out.println("Context ranking and budgets passed");
    }
}
