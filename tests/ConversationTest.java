package dev.aiwolfie.alpineterm;
public class ConversationTest {
    public static void main(String[] args){
        assert Conversation.swipe(50,80,8);
        assert !Conversation.swipe(20,80,0);
        assert !Conversation.swipe(50,80,50);
        assert !Conversation.swipe(50,-80,0);
        assert Conversation.quote("a\nb").equals("> a\n> b\n\n");
        assert Conversation.snippet("Test\nHELLO","hello").equals("Test HELLO");
        assert Conversation.snippet("Test","other")==null;
        assert !Conversation.compact(true,0,200,300);
        assert !Conversation.compact(false,1000,900,10);
        assert Conversation.compact(true,1000,800,50);
        assert !Conversation.compact(true,1000,800,49);
        assert Conversation.part("thought","secret",200).isEmpty();
        assert Conversation.part("tool_card","secret",200).isEmpty();
        assert Conversation.part("reply","x".repeat(3000),300).length()<=300;
        String code="```sh\necho hello\n```";
        assert Conversation.Filter.CODE.accepts(code,false);
        assert !Conversation.Filter.CODE.accepts("ordinary message",true);
        assert Conversation.Filter.LINKS.accepts("See HTTPS://example.org",false);
        assert !Conversation.Filter.LINKS.accepts("Example only",true);
        assert Conversation.Filter.SAVED.accepts("message",true);
        assert !Conversation.Filter.SAVED.accepts("message",false);
        String key=Conversation.fingerprint("user","same");
        assert !key.equals(Conversation.fingerprint("reply","same"));
        java.util.Map<String,Integer> occurrences=new java.util.HashMap<>();
        assert Conversation.bookmark(key,occurrences).equals(key+".0");
        assert Conversation.bookmark(key,occurrences).equals(key+".1");
        assert Conversation.fingerprint("user","same").equals(key);
        StringBuilder clip=new StringBuilder();
        assert Conversation.appendMarkdown(clip,"user","Hello");
        assert Conversation.appendMarkdown(clip,"tool_card","private");
        assert Conversation.appendMarkdown(clip,"thought","private");
        assert Conversation.appendMarkdown(clip,"reply",code);
        assert !Conversation.appendMarkdown(clip,"reply","x".repeat(200000));
        assert clip.toString().equals("## You\n\nHello\n\n## Assistant\n\n"+code);
        System.out.println("Bookmark identity, code and link filters, Markdown ordering and limits passed");
        System.out.println("Conversation gestures, search, quoting, context threshold and branch limits passed");
    }
}
