package dev.aiwolfie.alpineterm;

import android.content.SharedPreferences;
import android.util.LruCache;
import org.json.*;

// Main-thread only. Transfer ownership of inactive chats, never share mutable rows.
final class ChatStore {
    private static final class Entry {
        final String encoded;
        final JSONArray rows;
        Entry(String encoded,JSONArray rows) { this.encoded=encoded; this.rows=rows; }
    }
    private static final LruCache<String,Entry> cache=new LruCache<String,Entry>((int)Math.min(1500000L,Runtime.getRuntime().maxMemory()/128)) {
        protected int sizeOf(String key,Entry entry) { return 1024+entry.encoded.length()+64*entry.rows.length(); }
    };

    // Complete the original tool row in place, including when the UI is detached.
    static JSONArray toolRow(JSONArray rows,String value) throws JSONException {
        String id=new JSONObject(value).optString("id","");
        if(id.isEmpty()) return null;
        for(int i=rows.length()-1;i>=0;i--) {
            JSONArray row=rows.optJSONArray(i);
            if(row==null) continue;
            if("user".equals(row.optString(0))) break;
            if(!"tool_card".equals(row.optString(0))) continue;
            try {
                if(id.equals(new JSONObject(row.optString(1)).optString("id"))) return row;
            } catch(JSONException invalid) { /* Leave unreadable historical rows untouched. */ }
        }
        return null;
    }

    // A new service session only knows the turns sent after a local branch.
    static JSONArray withPrefix(SharedPreferences prefs,String key,JSONArray remote)throws JSONException{
        int n=prefs.getInt(key+"prefix",0);
        if(n==0 || remote.length()==0)return remote;
        JSONArray local=new JSONArray(prefs.getString(key+"messages","[]")),merged=new JSONArray();
        for(int i=0;i<n && i<local.length();i++)merged.put(local.optJSONArray(i));
        for(int i=0;i<remote.length();i++)merged.put(remote.optJSONArray(i));
        return merged;
    }
    static String branchContext(SharedPreferences prefs,String key){
        int n=prefs.getInt(key+"prefix",0);
        if(n<=0)return "";
        try{
            JSONArray rows=new JSONArray(prefs.getString(key+"messages","[]"));
            StringBuilder excerpt=new StringBuilder();
            for(int i=Math.min(n,rows.length())-1;i>=0 && excerpt.length()<7976;i--){
                JSONArray row=rows.optJSONArray(i);
                if(row!=null)excerpt.insert(0,Conversation.part(row.optString(0),row.optString(1),8000-excerpt.length()));
            }
            return excerpt.toString();
        }catch(JSONException invalid){return "";}
    }

    static void release() { cache.evictAll(); }
    static void forget(String key) { cache.remove(key); }
    static void stash(String key,String encoded,JSONArray rows) {
        if(encoded!=null && encoded.length()<750000 && rows.length()>0)
            cache.put(key,new Entry(encoded,rows));
    }

    static JSONArray read(SharedPreferences prefs,String key) throws JSONException {
        String encoded=prefs.getString(key+"messages","[]");
        Entry cached=cache.remove(key);
        if(cached!=null && cached.encoded.equals(encoded)) return cached.rows;
        JSONArray rows=new JSONArray(encoded);
        for(int i=0;i<rows.length();i++)
            if(rows.optJSONArray(i)==null) throw new JSONException("Invalid chat row");
        return rows;
    }

    static void write(SharedPreferences.Editor edit,String key,JSONArray rows) {
        write(edit,key,rows,rows.toString());
    }
    static void write(SharedPreferences.Editor edit,String key,JSONArray rows,String encoded) {
        if(encoded==null) throw new IllegalStateException("Cannot encode chat");
        edit.putString(key+"messages",encoded);
        // Keep a bounded recovery snapshot in the same atomic preference transaction.
        JSONArray tail=new JSONArray();
        int budget=32768;
        int start=rows.length();
        while(start>0 && start>rows.length()-40) {
            JSONArray row=rows.optJSONArray(start-1);
            if(row==null || row.optString(1).length()>budget) break;
            budget-=row.toString().length();
            if(budget<0) break;
            start--;
        }
        for(int i=start;i<rows.length();i++) tail.put(rows.optJSONArray(i));
        if(tail.length()>0) edit.putString(key+"backup",tail.toString());
        edit.remove(key+"preview");
        for(int i=rows.length()-1;i>=0;i--) {
            JSONArray row=rows.optJSONArray(i);
            if(row==null || !("reply".equals(row.optString(0)) || "user".equals(row.optString(0)))) continue;
            String body=row.optString(1);
            edit.putString(key+"preview",body.substring(0,Math.min(100,body.length())).replace('\n',' ').trim());
            break;
        }
    }
}
