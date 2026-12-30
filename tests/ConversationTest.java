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
        System.out.println("Conversation gestures, search, quoting, context threshold and branch limits passed");
    }
}
