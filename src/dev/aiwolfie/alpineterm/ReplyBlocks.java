package dev.aiwolfie.alpineterm;

/** Cursor over cumulative reply snapshots. Offsets refer to the unabridged response. */
final class ReplyBlocks {
    private int offset;
    private int scan;
    private int codeStart = -1;
    private String language;

    // Compact web output for display only. Leave commands and copied text untouched.
    static String compactToolPreview(String text) {
        StringBuilder out = new StringBuilder(text.length());
        boolean gap = false;
        for (int start = 0; start < text.length();) {
            int end = text.indexOf('\n', start);
            if (end < 0) end = text.length();
            int last = end;
            while (last > start) {
                char c = text.charAt(last - 1);
                if (!Character.isWhitespace(c) && !Character.isSpaceChar(c) && c != '\u200b') break;
                last--;
            }
            if (last == start) gap = true;
            else {
                if (out.length() > 0) out.append(gap ? "\n\n" : "\n");
                out.append(text, start, last);
                gap = false;
            }
            start = end + 1;
        }
        return out.toString();
    }

    interface Sink {
        void prose(String text);
        void code(String language, String text);
    }

    void consume(String raw, Sink sink) {
        while (true) {
            if (codeStart < 0) {
                int fence = raw.indexOf("```", scan);
                if (fence < 0) {
                    scan = Math.max(offset, raw.length() - 2);
                    return;
                }
                if (fence > offset) {
                    String prose = raw.substring(offset, fence).trim();
                    if (!prose.isEmpty()) sink.prose(prose);
                }
                offset = scan = fence;
                int newline = raw.indexOf('\n', fence + 3);
                if (newline < 0) return;
                language = raw.substring(fence + 3, newline).trim();
                codeStart = scan = newline + 1;
            }
            int end = raw.indexOf("```", scan);
            if (end < 0) {
                scan = Math.max(codeStart, raw.length() - 2);
                return;
            }
            int limit = end;
            if (limit > codeStart && raw.charAt(limit-1)=='\n') {
                limit--;
                if (limit > codeStart && raw.charAt(limit-1)=='\r') limit--;
            }
            sink.code(language, raw.substring(codeStart, limit));
            codeStart = -1;
            offset = scan = end + 3;
        }
    }

    boolean inCode() { return codeStart >= 0; }
    String language() { return language; }
    String code(String raw) { return raw.substring(codeStart); }
    String preview(String raw, int limit) {
        return raw.substring(codeStart, Math.min(raw.length(), codeStart + limit));
    }
    String prose(String raw) {
        if (inCode() || raw.startsWith("```",offset)) return "";
        return raw.substring(offset).trim();
    }
    static void render(String raw, Sink sink) {
        ReplyBlocks cursor = new ReplyBlocks();
        cursor.consume(raw, sink);
        if (cursor.inCode()) sink.code(cursor.language(),cursor.code(raw));
        else {
            String tail = raw.substring(cursor.offset).trim();
            if (!tail.isEmpty()) sink.prose(tail);
        }
    }
}
