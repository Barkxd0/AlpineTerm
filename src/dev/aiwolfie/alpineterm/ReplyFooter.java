package dev.aiwolfie.alpineterm;

import org.json.*;

final class ReplyFooter {
    static String model(JSONObject message) {
        JSONObject ref=message.optJSONObject("model");
        if(ref==null) return "";
        String id=ref.optString("id","");
        String provider=ref.optString("providerID","");
        return provider.isEmpty() || id.isEmpty() ? id : provider+"/"+id;
    }

    // Position 2 is reserved for attachments. Only stamp the last report of this turn.
    static JSONArray finish(JSONArray rows,String model) throws JSONException {
        if(model.isEmpty()) return null;
        for(int i=rows.length()-1;i>=0;i--) {
            JSONArray row=rows.optJSONArray(i);
            if(row==null) continue;
            String role=row.optString(0);
            if("user".equals(role)||"error".equals(role)) break;
            if("reply".equals(role)) {
                if(!row.optString(3,"").isEmpty()) break;
                row.put(3,model);
                return row;
            }
        }
        return null;
    }

    // Older clients committed a first token when reasoning arrived out of order.
    static boolean repair(JSONArray rows) {
        boolean changed=false;
        for(int i=rows.length()-1;i>=2;i--) {
            JSONArray answer=rows.optJSONArray(i);
            if(answer==null || !"reply".equals(answer.optString(0))) continue;
            int j=i-1;
            while(j>=0 && rows.optJSONArray(j)!=null &&
                    "thought".equals(rows.optJSONArray(j).optString(0))) j--;
            if(j<0 || j==i-1) continue;
            JSONArray first=rows.optJSONArray(j);
            if(first==null || !"reply".equals(first.optString(0))) continue;
            String prefix=first.optString(1), full=answer.optString(1);
            if(prefix.matches("[A-Za-z]{1,3}") && full.length()>prefix.length()
                    && full.startsWith(prefix) && first.optString(3,"").isEmpty()) {
                rows.remove(j);
                changed=true;
            }
        }
        return changed;
    }
}
