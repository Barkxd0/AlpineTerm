package dev.aiwolfie.alpineterm;

import java.util.ArrayList;
import java.util.List;

final class ChatHistory {
    static int previous(int end) { return Math.max(0,end-40); }

    // History from the service can lag local checkpoints, even for the same user count.
    static boolean stale(int localTurns,int remoteTurns,String localUser,String remoteUser,
                         String localReply,String remoteReply) {
        if(remoteTurns!=localTurns) return remoteTurns<localTurns;
        if(!localUser.equals(remoteUser) && !remoteUser.startsWith(localUser+"\n↳ ")) return true;
        return !localReply.isEmpty() && !remoteReply.contains(localReply);
    }

    static List<String> cells(String line) {
        List<String> result=new ArrayList<>();
        StringBuilder value=new StringBuilder();
        boolean code=false;
        line=line.trim();
        for(int i=line.startsWith("|")?1:0;i<line.length();i++) {
            char ch=line.charAt(i);
            if(ch=='\\' && i+1<line.length() && line.charAt(i+1)=='|') {
                value.append('|'); i++; continue;
            }
            if(ch=='`') code=!code;
            if(!code && ch=='|') {
                result.add(value.toString().trim());
                value.setLength(0);
            } else value.append(ch);
        }
        if(value.length()>0 || !line.endsWith("|")) result.add(value.toString().trim());
        return result;
    }
    static boolean tableHeader(String header,String rule) {
        if(!rule.contains("|") || !rule.contains("---")) return false;
        List<String> cells=cells(rule);
        if(cells.isEmpty() || cells.size()!=cells(header).size()) return false;
        for(String cell:cells) if(!cell.matches(":?-{3,}:?")) return false;
        return true;
    }
}
