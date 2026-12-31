package dev.aiwolfie.alpineterm;

import java.util.*;

public final class ReplyBlocksTest {
    private static final class Collector implements ReplyBlocks.Sink {
        final List<String> parts = new ArrayList<>();
        public void prose(String text) { parts.add("text:"+text); }
        public void code(String lang,String text) { parts.add(lang+":"+text); }
    }
    public static void main(String[] args) {
        String code = "    print('test')\n".repeat(500);
        String first = "Example\n```python\n"+code;
        String raw = first+"\n```\nRun it\n```bash\r\npython3 example.py\r\n```\nDone";
        List<String> expected = Arrays.asList("text:Example","python:"+code,"text:Run it","bash:python3 example.py","text:Done");
        Collector complete = new Collector();
        ReplyBlocks.render(raw,complete);
        assert complete.parts.equals(expected);
        for(int step:new int[]{1,2,3,7,90,4096,20000}) {
            ReplyBlocks parser = new ReplyBlocks();
            Collector streamed = new Collector();
            for (int i=0;i<raw.length();i+=step) parser.consume(raw.substring(0,i),streamed);
            parser.consume(raw,streamed);
            streamed.prose(parser.prose(raw));
            assert streamed.parts.equals(expected):step;
        }
        ReplyBlocks parser=new ReplyBlocks();
        Collector partial=new Collector();
        parser.consume(first,partial);
        assert parser.inCode();
        assert parser.language().equals("python");
        assert parser.preview(first,420).length()==420;
        assert parser.code(first).equals(code);
        assert parser.prose(first).isEmpty();
        ReplyBlocks.render(first,complete=new Collector());
        assert complete.parts.equals(Arrays.asList("text:Example","python:"+code));
        ReplyBlocks.render("```\n```",complete=new Collector());
        assert complete.parts.equals(Collections.singletonList(":"));
        String fetch = "HTTP 200\r\n" + " \t\u00a0\u200b\r\n".repeat(100) + "  Result\n\n\n  Link\n";
        assert ReplyBlocks.compactToolPreview(fetch).equals("HTTP 200\n\n  Result\n\n  Link");
        assert ReplyBlocks.compactToolPreview("\n \n\t").isEmpty();
        assert ReplyBlocks.compactToolPreview("first\n    second").equals("first\n    second");
        assert ReplyBlocks.compactToolPreview("x".repeat(6000)).length() == 6000;
        System.out.println("Stream, code block and compact tool preview checks passed");
    }
}
