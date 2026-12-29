from pathlib import Path
import sys
d=Path(sys.argv[1])
src=Path('src/dev/aiwolfie/alpineterm/ChatFormat.java').read_text()
src=src[src.index('import java.util.regex'):]
src=src.replace('SpannableStringBuilder','MockText').replace('Typeface.BOLD','1').replace('AlpineUi.ICE','0')
src+='''
class MockText implements CharSequence {
    StringBuilder value=new StringBuilder();
    int count;
    MockText() {}
    MockText(String s){value.append(s);}
    MockText append(CharSequence c){value.append(c);return this;}
    MockText append(CharSequence c,int a,int b){value.append(c,a,b);return this;}
    MockText append(char c){value.append(c);return this;}
    public int length(){return value.length();}
    public CharSequence subSequence(int a,int b){return value.substring(a,b);}
    public char charAt(int i){return value.charAt(i);}
    public String toString(){return value.toString();}
    void setSpan(Object what,int a,int b,int flags){assert a>=0 && a<b && b<=length();count++;}
}
class TypefaceSpan { TypefaceSpan(String name){} }
class StyleSpan { StyleSpan(int n){} }
class ForegroundColorSpan { ForegroundColorSpan(int n){} }
class RelativeSizeSpan { RelativeSizeSpan(float n){} }
class FormatCheck {
    public static void main(String[] args) {
        String s="# Heading\\n**Bold** `code`\\n- one\\n[link](https://example.org)";
        MockText result=(MockText) ChatFormat.prose(s,true);
        assert result.toString().equals("Heading\\nBold code\\n•  one\\nlink (https://example.org)") : result;
        assert result.count==6;
        String code="def main(): # example\\n    return 42";
        MockText highlighted=(MockText)ChatFormat.code(code,false);
        assert highlighted.toString().equals(code);
        assert highlighted.count==4;
        String longLine="'"+ "a".repeat(60000) +"'";
        assert ChatFormat.code(longLine,true).toString().equals(longLine);
        System.out.println("5 formatter checks passed using a text/span test double");
    }
}
'''
(d/'FormatCheck.java').write_text(src)
