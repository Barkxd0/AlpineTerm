package dev.aiwolfie.alpineterm;

import java.time.*;
import java.util.*;
import dev.aiwolfie.alpineterm.SessionIndex.Entry;

public class SessionIndexTest {
    static Entry remote(String sid,long stamp) {
        return new Entry("",sid,"Terminal","/root/Project",stamp,false,false);
    }
    public static void main(String[] args) {
        Map<String,Object> prefs=new HashMap<>();
        prefs.put("atime",2L);
        prefs.put("asession","ses_a");
        prefs.put("atitle","Saved");
        prefs.put("btime",3L);
        prefs.put("bpinned",true);
        prefs.put("ctime",4L);
        prefs.put("csession","ses_a");
        prefs.put("oc-ses_dtitle","Custom");
        List<Entry> api=Arrays.asList(remote("ses_a",10), remote("ses_d",8),remote("ses_d",7));
        List<Entry> rows=SessionIndex.entries(prefs,api,"a","",false);
        assert rows.size()==3;
        assert rows.get(0).key.equals("b");
        assert rows.get(1).title.equals("Saved");
        assert rows.get(1).time==10;
        assert rows.get(2).title.equals("Custom");
        assert !rows.get(2).local;
        assert SessionIndex.entries(prefs,api,"a","",true).size()==1;
        assert SessionIndex.entries(prefs,api,"a"," ProJECT ",false).size()==1;
        assert SessionIndex.entries(prefs,api,"a","none",false).isEmpty();
        assert SessionIndex.entries(prefs,Collections.emptyList(),"a","saved",false).size()==1;
        Map<String,Object> drafts=new HashMap<>();
        drafts.put("oldtime",10L);
        drafts.put("legacydraft","unsent");
        drafts.put("newdraft","hello");
        drafts.put("newdraftAt",20L);
        drafts.put("newfiles","{file:1}");
        drafts.put("emptydraft","  ");
        drafts.put("emptyfiles","{}");
        drafts.put("filefiles","{file:1}");
        List<Entry> visible=SessionIndex.entries(drafts,Collections.emptyList(),"","",false);
        assert visible.size()==4;
        assert visible.get(0).key.equals("new") && visible.get(0).title.equals("Draft");
        assert visible.get(1).key.equals("old");
        assert visible.stream().anyMatch(e->e.key.equals("file"));
        drafts.put("newdraft","");
        drafts.put("newfiles","{}");
        drafts.put("olddraft","edited");
        drafts.put("olddraftAt",30L);
        visible=SessionIndex.entries(drafts,Collections.emptyList(),"","",false);
        assert visible.size()==3 && visible.get(0).time==30L;
        ZoneId zone=ZoneId.of("America/New_York");
        ZonedDateTime date=ZonedDateTime.of(2026,3,9,0,10,0,0,zone);
        long now=date.toInstant().toEpochMilli();
        int[] offsets={0,1,2,7,8,30,31};
        String[] labels={"Today","Yesterday","Previous 7 days","Previous 7 days","Previous 30 days","Previous 30 days","Older"};
        for(int i=0;i<offsets.length;i++) {
            Entry e=remote("ses_x",date.minusDays(offsets[i]).toInstant().toEpochMilli());
            assert SessionIndex.section(e,now,zone).equals(labels[i]);
        }
        assert SessionIndex.section(rows.get(0),now,zone).equals("Pinned");
        assert SessionIndex.age(now-3600000,now).equals("1h");
        assert SessionIndex.age(0,now).isEmpty();
        System.out.println("Session index checks passed");
    }
}
