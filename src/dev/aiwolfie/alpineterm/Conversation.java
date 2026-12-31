package dev.aiwolfie.alpineterm;

import java.util.Locale;

final class Conversation {
    static boolean message(String role){return "user".equals(role)||"reply".equals(role);}
    enum Filter {
        ALL("All"), SAVED("Saved"), CODE("Code"), LINKS("Links");
        final String label;
        Filter(String label){this.label=label;}
        boolean accepts(String body,boolean saved){
            switch(this){
                case SAVED: return saved;
                case CODE: return body.contains("```") || body.contains("~~~");
                case LINKS: return LINK.matcher(body).find();
                default: return true;
            }
        }
    }
    private static final java.util.regex.Pattern LINK=java.util.regex.Pattern.compile("(?i)https?://[^\\s<>]+");
    // Keep only a fingerprint in preferences. Count repeated messages from the start.
    static String fingerprint(String role,String body){
        try {
            java.security.MessageDigest hash=java.security.MessageDigest.getInstance("SHA-256");
            hash.update(role.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            hash.update((byte)0);
            return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                    hash.digest(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    static String bookmark(String fingerprint,java.util.Map<String,Integer> counts){
        int n=counts.getOrDefault(fingerprint,0);
        counts.put(fingerprint,n+1);
        return fingerprint+"."+n;
    }
    static boolean appendMarkdown(StringBuilder out,String role,String body){
        if(!message(role))return true;
        if(body.length()>200000-out.length()-24)return false;
        if(out.length()>0)out.append("\n\n");
        out.append("user".equals(role)?"## You\n\n":"## Assistant\n\n").append(body);
        return true;
    }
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
