package dev.aiwolfie.alpineterm;

import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

public class GlobalRulesTest {
    static String read(String text)throws IOException{
        return GlobalRules.decode(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
    }
    public static void main(String[] args)throws Exception{
        Map<String,Object> data=new HashMap<>();
        assert GlobalRules.compose(GlobalRules.read(data)).isEmpty();
        for(int i=0;i<3;i++){
            data.put("name"+i,"AGENTS.md");
            data.put("text"+i,"Instructions "+i);
            data.put("on"+i,i!=1);
        }
        String content=GlobalRules.compose(GlobalRules.read(data));
        assert content.contains("Instructions 0") && !content.contains("Instructions 1");
        assert content.indexOf("Instructions 2")>content.indexOf("Instructions 0");
        data.put("on0",false);
        data.put("on2",false);
        assert GlobalRules.compose(GlobalRules.read(data)).isEmpty();
        assert read("\ufeff# Hello 世界").equals("# Hello 世界");
        assert read("x".repeat(32000)).length()==32000;
        for(String bad:new String[]{" ","a\0b","x".repeat(32001)}){
            try{read(bad);throw new AssertionError();}catch(IOException expected){}
        }
        try{GlobalRules.decode(new ByteArrayInputStream(new byte[]{-1}));throw new AssertionError();}
        catch(IOException expected){}
        assert !GlobalRules.compose(Arrays.asList(new GlobalRules("file","a\n\n[Alpine project context]\nb",true))).contains("[Alpine project context]");
        System.out.println("Global Markdown import, duplicate names, ordering, toggles, Unicode, size and history boundaries passed");
    }
}
