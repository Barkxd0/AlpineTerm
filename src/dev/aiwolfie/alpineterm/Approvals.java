package dev.aiwolfie.alpineterm;

import org.json.*;

enum Approvals {
    ASK("Ask first","Ask before commands, edits, web access and access outside the project."),
    ALLOW("Allow all","Run tools without asking. Only use this with trusted projects. Plan mode still blocks edits."),
    CONFIG("OpenCode rules","Use the permission rules from OpenCode’s configuration.");

    final String title,detail;
    Approvals(String title,String detail){this.title=title;this.detail=detail;}
    static Approvals read(String value){
        for(Approvals a:values())if(a.name().equals(value))return a;
        return CONFIG;
    }
    private static JSONObject rule(String action,String effect)throws JSONException{
        return new JSONObject().put("action",action).put("resource","*").put("effect",effect);
    }
    JSONArray rules(String agent)throws JSONException{
        JSONArray out=new JSONArray();
        if(this==CONFIG)return out;
        if(this==ALLOW)out.put(rule("*","allow"));
        else for(String tool:new String[]{"shell","bash","webfetch","websearch","external_directory"})
            out.put(rule(tool,"ask"));
        if("plan".equals(agent))out.put(rule("edit","deny"));
        else if(this==ASK)out.put(rule("edit","ask"));
        return out;
    }
}
