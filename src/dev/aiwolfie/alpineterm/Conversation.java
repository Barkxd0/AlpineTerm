package dev.aiwolfie.alpineterm;

import java.util.Locale;

final class Conversation {
    static boolean message(String role){return "user".equals(role)||"reply".equals(role);}
    static boolean swipe(float start,float dx,float dy){
        return start>28 && dx>=60 && dx>2.5*Math.abs(dy);
    }
    static boolean compact(boolean enabled,int limit,int history,int draft){
        return enabled && limit>0 && history>0 && (long)history+draft>=limit*.85;
    }
    static String snippet(String text,String query){
        int pos=query.isEmpty()?0:text.toLowerCase(Locale.ROOT).indexOf(query.toLowerCase(Locale.ROOT));
        if(pos<0)return null;
        int start=Math.max(0,Math.min(pos-38,text.length()));
        int end=Math.min(text.length(),start+150);
        return (start==0?"":"…")+text.substring(start,end).replace('\n',' ')+(end<text.length()?"…":"");
    }
    static String quote(String value){
        String text=value.trim();
        if(text.length()>800)text=text.substring(0,800)+"…";
        return "> "+text.replace("\n","\n> ")+"\n\n";
    }
    static String part(String role,String value,int remaining){
        if(!message(role)||remaining<24)return "";
        String label="user".equals(role)?"User: ":"Assistant: ";
        int max=Math.min(2000,remaining-label.length()-2);
        return label+(value.length()>max?value.substring(0,max)+"…":value)+"\n";
    }
}
