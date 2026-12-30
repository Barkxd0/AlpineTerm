package dev.aiwolfie.alpineterm;
import static dev.aiwolfie.alpineterm.RunIndex.*;
public class RunIndexTest {
    public static void main(String[] args){
        RunIndex x=new RunIndex();
        x.record(0,kind("bash",false),true,false);
        x.record(1,kind("read",false),true,false);
        x.record(0,Kind.SHELL,false,true);
        assert x.focus(true)==1 && x.focus(false)==0;
        x.record(1,Kind.READ,false,false);
        x.record(2,kind("grep",false),false,false);
        assert x.focus(true)==0;
        assert x.summary().equals("1 read  ·  1 search  ·  1 command");
        assert x.count(Filter.FAILED)==1 && x.matches(0,Filter.FAILED);
        x.record(0,Kind.SHELL,false,false);
        assert x.focus(false)==-1 && x.count(Filter.FAILED)==0;
        for(int i=3;i<10003;i++){
            x.record(i,Kind.OTHER,true,false);
            x.record(i,kind("apply_patch",false),false,false);
        }
        assert x.count(Filter.EDITS)==10000 && x.count(Filter.COMMANDS)==1;
        assert x.count(Filter.ALL)==10003 && x.focus(true)==-1;
        assert kind("bash",true)==Kind.THOUGHT;
        System.out.println("Activity counts, filters, failure priority and 10,000 late completions passed");
    }
}
