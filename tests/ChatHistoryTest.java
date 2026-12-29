package dev.aiwolfie.alpineterm;

import java.util.Arrays;

public class ChatHistoryTest {
    public static void main(String[] args) {
        assert ChatHistory.previous(97)==57;
        assert ChatHistory.previous(40)==0;
        assert ChatHistory.previous(1)==0;
        assert ChatHistory.previous(0)==0;
        assert ChatHistory.stale(2,1,"same","same","abc","abc");
        assert ChatHistory.stale(2,2,"same","same","partial code","partial");
        assert ChatHistory.stale(2,2,"last","different","","");
        assert !ChatHistory.stale(2,2,"same","same","partial","partial code");
        assert !ChatHistory.stale(2,2,"image","image\n↳ photo.jpg","a","ab");
        assert !ChatHistory.stale(2,3,"same","newer","a","b");
        assert ChatHistory.cells("| hello | a\\|b |").equals(Arrays.asList("hello","a|b"));
        assert ChatHistory.cells("a | `b|c`").equals(Arrays.asList("a","`b|c`"));
        assert ChatHistory.tableHeader("a | b","---|:---:");
        assert !ChatHistory.tableHeader("a | b","---|---|---");
        assert !ChatHistory.tableHeader("a | b","---|x");
        System.out.println("15 history, paging and Markdown checks passed");
    }
}
