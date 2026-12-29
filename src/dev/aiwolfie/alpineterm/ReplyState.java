package dev.aiwolfie.alpineterm;

final class ReplyState {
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

    static boolean openFence(String text) {
        boolean open = false;
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("```") && trimmed.indexOf("```", 3) < 0) open = !open;
        }
        return open;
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
