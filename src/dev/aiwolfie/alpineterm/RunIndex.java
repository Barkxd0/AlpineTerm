package dev.aiwolfie.alpineterm;

import java.util.*;

/** Live index for one stretch of tool events. A completion replaces its start. */
final class RunIndex {
    enum Kind {
        READ("read","reads"), SEARCH("search","searches"), EDIT("edit","edits"),
        SHELL("command","commands"), OTHER("tool","tools"), THOUGHT("thought","thoughts");
        final String one,many;
        Kind(String one,String many){this.one=one;this.many=many;}
    }
    static Kind kind(String name,boolean thought){
        if(thought)return Kind.THOUGHT;
        switch(name.toLowerCase(Locale.ROOT)){
            case "read":case "read_file":case "list":return Kind.READ;
            case "grep":case "glob":case "search":case "workspace_index":case "websearch":return Kind.SEARCH;
            case "edit":case "write":case "apply_patch":case "multiedit":case "write_file":return Kind.EDIT;
            case "bash":case "shell":case "android_shell":case "terminal":return Kind.SHELL;
            default:return Kind.OTHER;
        }
    }
    private final List<Kind> kinds=new ArrayList<>();
    private final int[] counts=new int[Kind.values().length];
    private final TreeSet<Integer> failed=new TreeSet<>(),active=new TreeSet<>();
    private static void update(Set<Integer> set,int index,boolean enabled){
        if(enabled)set.add(index);else set.remove(index);
    }
    void record(int i,Kind kind,boolean running,boolean error){
        if(i==kinds.size())kinds.add(kind);
        else counts[kinds.set(i,kind).ordinal()]--;
        counts[kind.ordinal()]++;
        update(active,i,running);
        update(failed,i,error);
    }
    int focus(boolean live){
        if(live&&!active.isEmpty())return active.last();
        if(!failed.isEmpty())return failed.last();
        if(!active.isEmpty())return active.last();
        return -1;
    }
    String summary(){
        StringJoiner out=new StringJoiner("  ·  ");
        for(Kind kind:Kind.values()){
            int n=counts[kind.ordinal()];
            if(n>0)out.add(n+" "+(n==1?kind.one:kind.many));
        }
        return out.toString();
    }
    enum Filter { ALL, FAILED, EDITS, COMMANDS }
    boolean matches(int i,Filter filter){
        switch(filter){
            case FAILED:return failed.contains(i);
            case EDITS:return kinds.get(i)==Kind.EDIT;
            case COMMANDS:return kinds.get(i)==Kind.SHELL;
            default:return true;
        }
    }
    int count(Filter filter){
        switch(filter){
            case FAILED:return failed.size();
            case EDITS:return counts[Kind.EDIT.ordinal()];
            case COMMANDS:return counts[Kind.SHELL.ordinal()];
            default:return kinds.size();
        }
    }
}
