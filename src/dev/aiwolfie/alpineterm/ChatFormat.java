package dev.aiwolfie.alpineterm;

import android.graphics.Typeface;
import android.text.SpannableStringBuilder;
import android.text.style.*;
import java.util.regex.*;

final class ChatFormat {
    private static final Pattern INLINE = Pattern.compile("\\*\\*([^\\n]+?)\\*\\*|`([^`\\n]+)`|\\[([^\\]]+)\\]\\((https?://[^ )]+)\\)");
    private static final Pattern TOKEN = Pattern.compile(
            "(?m)(//[^\\n]*|#[^\\n]*|/\\*[\\s\\S]*?\\*/)|(\"(?:\\\\.|[^\"\\\\\\n])*+\"|'(?:\\\\.|[^'\\\\\\n])*+')"
            + "|(\\b(?:class|def|return|if|else|elif|for|while|in|and|or|not|import|from|as|try|except|catch|finally|public|private|static|void|int|float|bool|String|const|let|var|function|async|await|new|break|continue|switch|case|throw|raise|export|extends|pass|with|yield|fn|use|struct|enum|final)\\b)"
            + "|(\\b(?:true|false|null|True|False|None|0x[\\da-fA-F]+|\\d+(?:\\.\\d+)?)\\b)");
    static CharSequence code(String text, boolean light) {
        if (text.length() > 80000) return text;
        SpannableStringBuilder out = new SpannableStringBuilder(text);
        Matcher m = TOKEN.matcher(text);
        int count = 0;
        while (m.find() && ++count <= 3000) {
            int color = m.start(1)>=0 ? (light?0xff52647a:0xff90a6bb)
                    : m.start(2)>=0 ? (light?0xff087454:0xff6ce2c7)
                    : m.start(3)>=0 ? (light?0xff7241ac:0xffcfacff)
                    : (light?0xff994800:0xffffbf80);
            out.setSpan(new ForegroundColorSpan(color), m.start(), m.end(), 33);
        }
        return out;
    }

    static CharSequence prose(String source, boolean light) {
        SpannableStringBuilder out = new SpannableStringBuilder();
        for (String line : source.split("\\n", -1)) {
            if (out.length()>0) out.append('\n');
            int level=0;
            while (level<line.length() && level<6 && line.charAt(level)=='#') level++;
            if (level>0 && line.startsWith(" ",level)) line=line.substring(level+1);
            else level=0;
            if (line.startsWith("- ") || line.startsWith("* ")) line="•  "+line.substring(2);
            int start=out.length(), at=0;
            Matcher m=INLINE.matcher(line);
            while (m.find()) {
                out.append(line,at,m.start());
                int pos=out.length();
                if (m.group(1)!=null) {
                    out.append(m.group(1));
                    out.setSpan(new StyleSpan(Typeface.BOLD),pos,out.length(),33);
                } else {
                    if (m.group(2)!=null) {
                        out.append(m.group(2));
                        out.setSpan(new TypefaceSpan("monospace"),pos,out.length(),33);
                    } else out.append(m.group(3)).append(" (").append(m.group(4)).append(")");
                    out.setSpan(new ForegroundColorSpan(light?0xff005e97:AlpineUi.ICE),pos,out.length(),33);
                }
                at=m.end();
            }
            out.append(line,at,line.length());
            if (level>0 && out.length()>start) {
                out.setSpan(new StyleSpan(Typeface.BOLD),start,out.length(),33);
                out.setSpan(new RelativeSizeSpan(level==1?1.4f:level==2?1.24f:1.1f),start,out.length(),33);
            }
        }
        return out;
    }
}
