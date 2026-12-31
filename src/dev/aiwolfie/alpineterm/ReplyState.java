package dev.aiwolfie.alpineterm;

final class ReplyState {
    static final String LIMIT_MESSAGE = "Free usage limit reached. Try another model or wait for your quota to reset.";
    static boolean freeLimit(String message) {
        return message != null && (message.contains("FreeUsageLimitError")
                || message.toLowerCase(java.util.Locale.ROOT).contains("free usage limit reached"));
    }

    static boolean streamExpired(long idleMs) {
        return idleMs >= 30L*60_000;
    }

    static boolean keepRecovering(int misses,long elapsedMs) {
        return misses<8 && elapsedMs<30L*60_000;
    }

    static String elapsed(long seconds) {
        return seconds<60 ? seconds+"s" : seconds/60+"m "+seconds%60+"s";
    }

    static String stepLabel(String name,boolean running) {
        switch(name) {
            case "workspace_build_plan": return running?"Checking build setup":"Checked build setup";
            case "workspace_diagnostics": return running?"Reading build errors":"Checked build log";
            case "bash": return running?"Running bash":"Ran bash";
            case "shell": case "alpine_shell": return running?"Running shell":"Ran shell";
            case "android_shell": return "Host shell";
            case "read": case "alpine_read_file": return running?"Reading file":"Read file";
            case "write": case "alpine_write_file": return running?"Writing file":"Wrote file";
            case "edit": return running?"Editing file":"Edited file";
            case "alpine_grep": case "grep": return running?"Searching":"Searched";
            case "alpine_apk_inspect": return running?"Inspecting APK":"Inspect APK";
            case "analyzer_dump": return running?"Analyzing dump":"Analyze dump";
            case "analyzer_binary": return running?"Inspecting binary":"Inspect binary";
            case "analyzer_debug_app": return running?"Debugging app":"Debug app";
            default: return name.replace('_',' ');
        }
    }

    static boolean recoveryMatches(String prompt, String saved, boolean matchingAssistant,
                                   long created, long submittedAt) {
        return prompt.equals(saved) && (matchingAssistant || (submittedAt>0 && created>=submittedAt));
    }

    static String finalText(String buffered, String ended) {
        return ended.length() >= buffered.length() ? ended : buffered;
    }

    static String finishError(String reason) {
        switch (reason) {
            case "length": case "max_tokens": case "max_output_tokens":
                return "Output limit reached. Ask OpenCode to continue from the last line.";
            case "content-filter": case "content_filter":
                return "The provider stopped this reply with a content filter.";
            case "error": return "OpenCode reported a generation error.";
            default: return null;
        }
    }

    // Track the opening delimiter so code samples containing shorter fences stay intact.
    static boolean openFence(String text) {
        int width=0;
        char marker=0;
        for(String raw:text.split("\n")) {
            String line=raw.trim();
            if(line.length()<3) continue;
            char ch=line.charAt(0);
            if(ch!='`' && ch!='~') continue;
            int n=1;
            while(n<line.length() && line.charAt(n)==ch) n++;
            if(n<3) continue;
            if(width==0) {
                if(ch=='`' && line.indexOf(ch,n)>=0) continue;
                width=n;
                marker=ch;
            } else if(ch==marker && n>=width && n==line.length()) width=0;
        }
        return width!=0;
    }

    static boolean restorePrompt(boolean hasDraft,boolean hasFiles,boolean hasProgress) {
        return !hasDraft && !hasFiles && !hasProgress;
    }

    static String continuation(boolean code,boolean tools) {
        String next=code
            ? "The last code block was cut off. Please provide that block in full, then finish the answer."
            : "Continue from the last confirmed point. Skip what you already explained.";
        return tools ? "Check the current project state first. Do not repeat completed actions. "+next : next;
    }

    static String summary(int tools,int thoughts,int running,int failed) {
        StringBuilder text=new StringBuilder();
        if(tools>0) text.append(tools).append(tools==1?" tool call":" tool calls");
        if(thoughts>0) {
            if(tools>0) text.append(" · ");
            text.append(thoughts).append(thoughts==1?" thought":" thoughts");
        }
        if(running>0) text.append(" · ").append(running).append(" running");
        if(failed>0) text.append(" · ").append(failed).append(" failed");
        return text.toString();
    }

    static String activity(String phase, long seconds, long quiet) {
        return phase + "…  ·  " + seconds + "s"
                + (quiet >= 15 ? " · No update for " + quiet + "s" : "");
    }
}
