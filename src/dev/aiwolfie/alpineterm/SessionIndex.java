package dev.aiwolfie.alpineterm;

import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;

final class SessionIndex {
    static final class Entry {
        final String key, sid, title, folder;
        final long time;
        final boolean pinned, local;

        Entry(String key,String sid,String title,String folder,long time,boolean pinned,boolean local) {
            this.key=key;
            this.sid=sid;
            this.title=title;
            this.folder=folder;
            this.time=time;
            this.pinned=pinned;
            this.local=local;
        }
    }

    private static String string(Map<String,?> prefs,String key,String fallback) {
        Object value=prefs.get(key);
        return value instanceof String && !((String)value).trim().isEmpty() ? (String)value : fallback;
    }

    static List<Entry> entries(Map<String,?> prefs, List<Entry> remote, String current,
                               String query, boolean pinsOnly) {
        Map<String,Entry> merged=new LinkedHashMap<>();
        Set<String> keys=new LinkedHashSet<>();
        for (Map.Entry<String,?> pair:prefs.entrySet()) {
            String name=pair.getKey();
            if(name.endsWith("time") && pair.getValue() instanceof Long)
                keys.add(name.substring(0,name.length()-4));
            else if(name.endsWith("draft") && !string(prefs,name,"").isEmpty())
                keys.add(name.substring(0,name.length()-5));
            else if(name.endsWith("files") && string(prefs,name,"").startsWith("{")
                    && !"{}".equals(pair.getValue()))
                keys.add(name.substring(0,name.length()-5));
        }
        for(String key:keys) {
            Object saved=prefs.get(key+"time"), draft=prefs.get(key+"draftAt");
            long time=Math.max(saved instanceof Long?(Long)saved:0L,draft instanceof Long?(Long)draft:0L);
            String sid=string(prefs,key+"session","");
            String index=sid.isEmpty()?"local:"+key:sid;
            Entry old=merged.get(index);
            if(old!=null && (old.key.equals(current) || (!key.equals(current) && old.time>=time))) continue;
            merged.put(index,new Entry(key,sid,string(prefs,key+"title",saved instanceof Long?"New chat":"Draft"),
                    string(prefs,key+"dir","/root"),time,Boolean.TRUE.equals(prefs.get(key+"pinned")),true));
        }
        for(Entry e:remote) {
            Entry old=merged.get(e.sid);
            if(old!=null) {
                if(e.time>old.time) merged.put(e.sid,new Entry(old.key,e.sid,old.title,old.folder,
                        e.time,old.pinned,old.local));
                continue;
            }
            String key=string(prefs,"oc:"+e.sid,"oc-"+e.sid);
            merged.put(e.sid,new Entry(key,e.sid,string(prefs,key+"title",e.title),
                    e.folder,e.time,Boolean.TRUE.equals(prefs.get(key+"pinned")),false));
        }
        String pattern=query.toLowerCase(Locale.ROOT).trim();
        List<Entry> result=new ArrayList<>();
        for(Entry e:merged.values()) {
            if(pinsOnly && !e.pinned) continue;
            if(!pattern.isEmpty() && !(e.title+" "+e.folder).toLowerCase(Locale.ROOT).contains(pattern)) continue;
            result.add(e);
        }
        result.sort(Comparator.comparing((Entry e)->!e.pinned)
                .thenComparing(Comparator.comparingLong((Entry e)->e.time).reversed())
                .thenComparing(e->e.key));
        return result;
    }

    static String section(Entry e,long now,ZoneId zone) {
        if(e.pinned) return "Pinned";
        if(e.time<=0) return "Older";
        long days=ChronoUnit.DAYS.between(Instant.ofEpochMilli(e.time).atZone(zone).toLocalDate(),
                Instant.ofEpochMilli(now).atZone(zone).toLocalDate());
        if(days<=0) return "Today";
        if(days==1) return "Yesterday";
        if(days<=7) return "Previous 7 days";
        if(days<=30) return "Previous 30 days";
        return "Older";
    }

    static String age(long time,long now) {
        if(time<=0) return "";
        long mins=(now-time)/60000;
        if(mins<1) return "now";
        if(mins<60) return mins+"m";
        if(mins<1440) return mins/60+"h";
        return mins/1440+"d";
    }
}
