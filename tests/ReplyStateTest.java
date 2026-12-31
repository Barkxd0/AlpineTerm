package dev.aiwolfie.alpineterm;

public final class ReplyStateTest {
    public static void main(String[] args) {
        assert ReplyState.freeLimit("{\"type\":\"FreeUsageLimitError\"}");
        assert ReplyState.freeLimit("Free usage limit reached.");
        assert !ReplyState.freeLimit("Network timeout");
        assert ReplyState.openFence("~~~~java\nclass A {}\n~~~");
        assert !ReplyState.openFence("~~~~java\nclass A {}\n~~~~");
        assert ReplyState.openFence("````md\n```java\n```");
        assert !ReplyState.openFence("````md\n```java\n```\n````");
        assert ReplyState.openFence("```java\n~~~");
        assert !ReplyState.openFence("```inline```");
        for(int mask=0;mask<8;mask++)
            assert ReplyState.restorePrompt((mask&1)!=0,(mask&2)!=0,(mask&4)!=0)==(mask==0);
        assert ReplyState.continuation(true,true).contains("project state");
        assert ReplyState.continuation(false,true).contains("completed actions");
        assert ReplyState.continuation(true,false).contains("block in full");
        assert !ReplyState.continuation(false,false).contains("code");
        String partial = "Example\n```python\ndef main";
        String complete = partial + "():\n    pass\n```";
        assert ReplyState.openFence(partial);
        assert !ReplyState.openFence(complete);
        assert !ReplyState.openFence(complete + "\n" + complete);
        assert !ReplyState.openFence("Use `python` to run it.");
        assert ReplyState.finalText(partial, complete).equals(complete);
        assert ReplyState.finalText(complete, "").equals(complete);
        assert ReplyState.finishError("length").contains("limit");
        assert ReplyState.finishError("content-filter").contains("filter");
        assert ReplyState.finishError("stop") == null;
        assert ReplyState.finishError("tool-calls") == null;
        assert ReplyState.activity("Writing", 55, 15).contains("No update for 15s");
        assert !ReplyState.activity("Thinking", 32, 2).contains("No update");
        assert !ReplyState.recoveryMatches("same","same",false,150,200);
        assert ReplyState.recoveryMatches("same","same",true,0,200);
        assert ReplyState.recoveryMatches("same","same",false,201,200);
        assert !ReplyState.recoveryMatches("first","second",true,201,200);
        assert ReplyState.activity("Determining", 0, 0).equals("Determining…  ·  0s");
        assert !ReplyState.activity("Writing", 3, 0).contains("OpenCode");
        assert ReplyState.summary(3,0,2,1).equals("3 tool calls · 2 running · 1 failed");
        assert ReplyState.summary(0,1,0,0).equals("1 thought");
        assert ReplyState.summary(1,2,0,0).equals("1 tool call · 2 thoughts");
        // Simulate a two-hour job with sparse but regular tool updates.
        long last=0;
        for(long now=0;now<=7200000;now+=5000) {
            if(now%600000==0) last=now;
            assert !ReplyState.streamExpired(now-last);
        }
        assert !ReplyState.streamExpired(1799999);
        assert ReplyState.streamExpired(1800000);
        assert ReplyState.keepRecovering(0,600000);
        assert !ReplyState.keepRecovering(8,64000);
        assert !ReplyState.keepRecovering(0,1800000);
        assert ReplyState.elapsed(272).equals("4m 32s");
        assert ReplyState.stepLabel("bash",false).equals("Ran bash");
        assert ReplyState.stepLabel("bash",true).equals("Running bash");
        assert ReplyState.stepLabel("alpine_read_file",false).equals("Read file");
        assert ReplyState.stepLabel("edit",true).equals("Editing file");
        System.out.println("Reply state, simulated long turns, recovery limits and step labels passed");
    }
}
