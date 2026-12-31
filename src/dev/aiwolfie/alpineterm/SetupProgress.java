package dev.aiwolfie.alpineterm;

import java.util.Locale;
import java.util.regex.*;

final class SetupProgress {
    private static final Pattern FRACTION=Pattern.compile("(?:progress:\\s*)?(\\d{1,18})/(\\d{1,18})(?:\\s+[a-zA-Z_-]+)?");
    private static final Pattern ANSI=Pattern.compile("\033\\[[0-9;?]*[A-Za-z]");
    private final StringBuilder log=new StringBuilder();
    private String stage;
    private int percent=-1;
    private long received,total,archiveSize,revision;
    private boolean estimated;

    SetupProgress(String title){accept("@stage "+title);}
    synchronized String stage(){return stage;}
    synchronized int percent(){return percent;}
    synchronized long revision(){return revision;}
    synchronized String output(){return log.toString();}

    synchronized String metrics(){
        if(total==0 && received==0)return percent<0?"":percent+"%";
        String size=String.format(Locale.ROOT,"%.1f",received/1e6);
        if(total>0)size+=String.format(Locale.ROOT," / %.1f",total/1e6);
        return (estimated?"≈ ":"")+size+" MB"+(percent<0?"":"  ·  "+percent+"%");
    }

    synchronized void accept(String raw){
        String line=ANSI.matcher(raw).replaceAll("").trim();
        if(line.isEmpty())return;
        if(line.startsWith("@stage ")){
            if(percent>=0 || received>0)log.append(metrics()).append('\n');
            stage=line.substring(7);
            percent=-1;
            received=total=archiveSize=0;
            estimated=false;
            line="› "+stage;
        }else if(line.matches("@size [0-9]{1,18}")){
            archiveSize=Long.parseLong(line.substring(6));
            return;
        }else{
            Matcher f=FRACTION.matcher(line);
            if(f.matches()){
                long value=Long.parseLong(f.group(1)),limit=Long.parseLong(f.group(2));
                if(limit>0 && value>limit)return;
                received=value;
                total=limit;
                estimated=false;
                percent=limit==0?-1:(int)(100.0*value/limit);
                return;
            }
            double value=InstallMeter.percentage(line);
            if(value>=0){
                percent=(int)value;
                total=archiveSize;
                estimated=total>0 && value<100;
                received=Math.round(total*(value/100));
                return;
            }
            if(line.matches("[#O= -]+"))return;
        }
        log.append(line).append('\n');
        if(log.length()>24000)log.delete(0,log.indexOf("\n",log.length()-20000)+1);
        revision++;
    }
}
