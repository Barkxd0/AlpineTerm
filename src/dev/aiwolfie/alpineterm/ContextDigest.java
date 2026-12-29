package dev.aiwolfie.alpineterm;

import java.util.*;

final class ContextDigest {
    static String clip(String s,int limit){
        if(s.length()<=limit)return s;
        int end=limit-1;
        if(end>0&&Character.isHighSurrogate(s.charAt(end-1)))end--;
        return s.substring(0,end)+"…";
    }
    static String rank(String prompt,List<String> lines,int budget){
        Set<String> terms=new LinkedHashSet<>();
        for(String t:clip(prompt,2000).toLowerCase(Locale.ROOT).split("[^\\p{L}0-9_]+")){
            if(t.length()>=3)terms.add(t);
            if(terms.size()==24)break;
        }
        TreeMap<Integer,List<String>> hits=new TreeMap<>(Collections.reverseOrder());
        for(String line:lines){
            String lower=line.toLowerCase(Locale.ROOT);
            int score=0;
            for(String t:terms)if(lower.contains(t))score++;
            if(score>0)hits.computeIfAbsent(score,k->new ArrayList<>()).add(line);
        }
        StringBuilder out=new StringBuilder();
        for(List<String> group:hits.values())for(String line:group){
            if(out.length()+line.length()+1<=budget)out.append(line).append('\n');
        }
        return out.toString();
    }
}
