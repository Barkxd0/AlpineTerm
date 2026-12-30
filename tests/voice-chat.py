"""Run ChatActivity voice draft and reply selection logic with host-side data."""
from pathlib import Path
import subprocess, tempfile

source=Path("src/dev/aiwolfie/alpineterm/ChatActivity.java").read_text()
methods=source[source.index("    void voiceDraft("):source.index("    private void send()")]
inline=Path("src/dev/aiwolfie/alpineterm/InlineDictation.java").read_text()
methods+=inline[inline.index("    static String merge("):inline.index("    private boolean update(")]
probe="""
import java.util.*;
class VoiceCheck {
    static class JSONArray extends ArrayList<Object> {
        JSONArray(Object... args){super(Arrays.asList(args));}
        JSONArray optJSONArray(int i){return (JSONArray)get(i);}
        int length(){return size();}
        String optString(int i){return get(i).toString();}
        String optString(int i,String fallback){return i<size()?optString(i):fallback;}
    }
    static class ChatTurn {}
    static class Editor {
        String value="";
        void append(String s){value+=s;}
        void setSelection(int n){assert n==length();}
        int length(){return value.length();}
        void requestFocus(){}
    }
    Editor input=new Editor();
    boolean visible=true;
    ChatTurn runner;
    List<String> attachments=new ArrayList<>();
    JSONArray messages=new JSONArray();
    void toast(String s){}
    void send(){runner=new ChatTurn();}
""" + methods + """
    public static void main(String[] args){
        VoiceCheck v=new VoiceCheck();
        String draft="Existing draft";
        assert merge(draft,"hi").equals("Existing draft hi");
        assert merge(draft,"hi how are you").equals("Existing draft hi how are you");
        assert merge("","hello").equals("hello");
        assert merge("line\\n","next").equals("line\\nnext");
        assert merge("already ","spaced").equals("already spaced");
        assert merge(draft,"").equals(draft);
        assert merge(merge(draft,"hi"),"again").equals("Existing draft hi again");
        v.messages.add(new JSONArray("reply","previous"));
        v.messages.add(new JSONArray("user","question"));
        v.messages.add(new JSONArray("thought","internal"));
        assert v.spokenReply().isEmpty();
        v.messages.add(new JSONArray("reply","update"));
        v.messages.add(new JSONArray("tool","command"));
        v.messages.add(new JSONArray("reply","final"));
        assert v.spokenReply().equals("final");
        v.messages.add(new JSONArray("error","failed"));
        assert v.spokenReply().isEmpty();
        v.input.value="existing";
        assert v.voiceSend("hello")==null && v.input.value.equals("existing hello");
        v.input.value="";
        v.attachments.add("file");
        assert v.voiceSend("hi")==null && v.runner==null;
        v.input.value="";
        v.attachments.clear();
        assert v.voiceSend("hello")!=null && v.input.value.equals("hello");
        System.out.println("Voice draft, attachment and final reply checks passed");
    }
}
"""
with tempfile.TemporaryDirectory() as folder:
    path=Path(folder)/"VoiceCheck.java"
    path.write_text(probe)
    subprocess.run(["java","-ea",str(path)],check=True)
