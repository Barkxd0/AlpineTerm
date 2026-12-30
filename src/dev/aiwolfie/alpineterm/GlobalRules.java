package dev.aiwolfie.alpineterm;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class GlobalRules {
    static final String STORE="globalInstructions";
    static final int MAX_FILES=16, MAX_CHARS=32000;
    final String name,text;
    final boolean enabled;

    GlobalRules(String name,String text,boolean enabled){
        this.name=name.trim();
        this.text=text;
        this.enabled=enabled;
    }

    static List<GlobalRules> read(Map<String,?> data){
        List<GlobalRules> files=new ArrayList<>();
        for(int i=0;i<MAX_FILES;i++){
            Object name=data.get("name"+i),text=data.get("text"+i);
            if(name instanceof String && text instanceof String)
                files.add(new GlobalRules((String)name,(String)text,Boolean.TRUE.equals(data.get("on"+i))));
        }
        return files;
    }

    static String decode(InputStream input)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] bytes=new byte[4096];
        int n;
        while((n=input.read(bytes))!=-1){
            if(out.size()+n>MAX_CHARS*4)throw new IOException("File too large");
            out.write(bytes,0,n);
        }
        String text=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(out.toByteArray())).toString();
        if(text.startsWith("\ufeff"))text=text.substring(1);
        if(text.trim().isEmpty() || text.indexOf(0)>=0 || text.length()>MAX_CHARS)
            throw new IOException("Invalid Markdown");
        return text;
    }

    static String compose(List<GlobalRules> files){
        StringBuilder out=new StringBuilder();
        for(GlobalRules f:files){
            if(!f.enabled)continue;
            if(out.length()==0)out.append("Global instructions (apply across projects)\n");
            out.append("\n## ").append(f.name).append('\n').append(f.text.trim()).append('\n');
        }
        // A literal transcript delimiter inside an imported document must not leak into chat history.
        return out.toString().replace("[Alpine project context]","[Alpine project context ]");
    }
}
