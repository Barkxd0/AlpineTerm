package dev.aiwolfie.alpineterm;

import java.util.regex.*;

final class UpdatePolicy {
    static final String ROOT="https://github.com/Barkxd0/AlpineTerm/releases/download/";
    private static final Pattern CODE=Pattern.compile("(?i)\\b(?:android version code|versionCode)\\s*[:=]?\\s*(\\d{1,10})\\b");
    static long code(String notes){
        Matcher m=CODE.matcher(notes);
        return m.find()?Long.parseLong(m.group(1)):0;
    }
    static int percent(long received,long size){
        if(size<=0 || received<0 || received>size || size>128L*1024*1024)
            throw new IllegalArgumentException("Invalid download size");
        return (int)(received*100/size);
    }
    static boolean due(long now,long last){
        return last==0 || now<last || now-last>=43200000L;
    }
    static boolean valid(String tag,String name,String url,String digest,long size){
        return tag.matches("v?[0-9][A-Za-z0-9._+-]*")
            && name.matches("AlpineTerm[-A-Za-z0-9._+]*[.]apk")
            && url.equals(ROOT+tag+"/"+name)
            && digest.matches("sha256:[0-9a-f]{64}") && size>0 && size<=128L*1024*1024;
    }
}
