package dev.aiwolfie.alpineterm;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Pure-Java static analyzer for offline SDK/dump files (dump.cs, headers, symbol maps)
 * and ELF/APK shared libraries (.so headers, DT_NEEDED dependencies, .dynsym exports, strings).
 */
final class DumpAnalyzer {
    private static final int MAX_ELF_BYTES = 32 * 1024 * 1024;
    private static final int MAX_SCAN_BYTES = 16 * 1024 * 1024;

    private static final Pattern TYPE_DECL = Pattern.compile(
            "^(?:\\[.*?\\]\\s*)*(?:(?:public|private|protected|internal|static|sealed|abstract|unsafe|partial|readonly)\\s+)*(class|struct|interface|enum)\\s+([A-Za-z0-9_.$:<>,]+)");
    private static final Pattern NS_COMMENT = Pattern.compile("^//\\s*Namespace:\\s*(.+)$");

    private DumpAnalyzer() {}

    static String dumpSummary(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("File not found");
        long lines = 0;
        int types = 0, classes = 0, structs = 0, enums = 0, methods = 0, offsets = 0;
        Set<String> namespaces = new LinkedHashSet<>();
        List<int[]> sizes = new ArrayList<>();
        List<String> names = new ArrayList<>();
        String currentType = null;
        int currentLines = 0;

        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8), 65536)) {
            String line;
            while ((line = br.readLine()) != null) {
                lines++;
                String trim = line.trim();
                Matcher nm = NS_COMMENT.matcher(trim);
                if (nm.matches()) {
                    String ns = nm.group(1).trim();
                    if (!ns.isEmpty() && namespaces.size() < 60) namespaces.add(ns);
                    continue;
                }
                if (trim.startsWith("namespace ")) {
                    String ns = trim.substring(10).replace("{", "").trim();
                    if (!ns.isEmpty() && namespaces.size() < 60) namespaces.add(ns);
                }
                Matcher tm = TYPE_DECL.matcher(trim);
                if (tm.find()) {
                    if (currentType != null) {
                        names.add(currentType);
                        sizes.add(new int[]{names.size() - 1, currentLines});
                    }
                    String kind = tm.group(1);
                    currentType = kind + " " + tm.group(2);
                    currentLines = 1;
                    types++;
                    if ("class".equals(kind) || "interface".equals(kind)) classes++;
                    else if ("struct".equals(kind)) structs++;
                    else if ("enum".equals(kind)) enums++;
                    continue;
                }
                if (currentType != null) currentLines++;
                if (trim.contains("// RVA:") || trim.contains("Offset:")) offsets++;
                else if (trim.startsWith("public ") || trim.startsWith("private ")
                        || trim.startsWith("protected ") || trim.startsWith("internal ")) {
                    if (trim.contains("(") && trim.contains(")")) methods++;
                }
            }
        }
        if (currentType != null) {
            names.add(currentType);
            sizes.add(new int[]{names.size() - 1, currentLines});
        }

        sizes.sort((a, b) -> Integer.compare(b[1], a[1]));
        StringBuilder sb = new StringBuilder();
        sb.append("File: ").append(file.getName())
          .append(" (").append(file.length()).append(" B, ").append(lines).append(" lines)\n");
        sb.append("Declarations: ").append(types)
          .append(" (classes/ifaces ").append(classes)
          .append(", structs ").append(structs)
          .append(", enums ").append(enums).append(")\n");
        sb.append("Methods detected: ").append(methods)
          .append(" | RVA/Offset annotations: ").append(offsets).append('\n');
        if (!namespaces.isEmpty()) {
            sb.append("Namespaces (").append(namespaces.size()).append("): ");
            int count = 0;
            for (String ns : namespaces) {
                if (count++ > 0) sb.append(", ");
                if (count > 20) { sb.append("..."); break; }
                sb.append(ns);
            }
            sb.append('\n');
        }
        if (!sizes.isEmpty()) {
            sb.append("Largest types:\n");
            for (int i = 0; i < Math.min(15, sizes.size()); i++) {
                int[] item = sizes.get(i);
                sb.append("  ").append(names.get(item[0])).append(" (~").append(item[1]).append(" lines)\n");
            }
        }
        return sb.toString();
    }

    static String dumpSearch(File file, String query, int maxMatches) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("File not found");
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) throw new IllegalArgumentException("Missing query");
        int cap = Math.max(1, Math.min(150, maxMatches <= 0 ? 60 : maxMatches));
        Pattern pat = Pattern.compile(Pattern.quote(q), Pattern.CASE_INSENSITIVE);
        try {
            if (q.startsWith("re:")) {
                pat = Pattern.compile(q.substring(3), Pattern.CASE_INSENSITIVE);
            }
        } catch (Exception e) {
            throw new IllegalArgumentException("Invalid regex: " + e.getMessage());
        }

        StringBuilder out = new StringBuilder();
        String currentType = "(top-level)";
        int hits = 0;
        long lineNo = 0;
        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8), 65536)) {
            String line;
            while ((line = br.readLine()) != null) {
                lineNo++;
                String trim = line.trim();
                Matcher tm = TYPE_DECL.matcher(trim);
                if (tm.find()) {
                    currentType = tm.group(2);
                }
                if (pat.matcher(line).find()) {
                    out.append(lineNo).append(": [").append(currentType).append("] ").append(trim).append('\n');
                    hits++;
                    if (hits >= cap) {
                        out.append("... (truncated at ").append(cap).append(" matches)\n");
                        break;
                    }
                }
            }
        }
        return hits == 0 ? "(no matches for '" + q + "')" : out.toString();
    }

    static String classView(File file, String className, int maxLines) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("File not found");
        String target = className == null ? "" : className.trim();
        if (target.isEmpty()) throw new IllegalArgumentException("Missing class_name");
        int cap = Math.max(20, Math.min(400, maxLines <= 0 ? 200 : maxLines));
        String targetLower = target.toLowerCase(Locale.ROOT);

        List<String> capture = new ArrayList<>();
        String lastNs = "";
        String matchedNs = "";
        boolean capturing = false;
        int depth = 0;
        long startLine = 0;
        long lineNo = 0;

        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8), 65536)) {
            String line;
            while ((line = br.readLine()) != null) {
                lineNo++;
                String trim = line.trim();
                if (!capturing) {
                    Matcher nm = NS_COMMENT.matcher(trim);
                    if (nm.matches()) {
                        lastNs = nm.group(1).trim();
                        continue;
                    }
                    Matcher tm = TYPE_DECL.matcher(trim);
                    if (tm.find()) {
                        String foundName = tm.group(2);
                        String low = foundName.toLowerCase(Locale.ROOT);
                        if (low.equals(targetLower) || low.contains(targetLower)) {
                            capturing = true;
                            matchedNs = lastNs;
                            startLine = lineNo;
                            capture.add(line);
                            depth += braceDelta(line);
                            if (line.contains("{") && depth <= 0) break;
                        }
                    }
                } else {
                    if (capture.size() < cap) capture.add(line);
                    depth += braceDelta(line);
                    if (depth <= 0 && capture.size() > 1) break;
                }
            }
        }
        if (capture.isEmpty()) return "(class/struct not found: " + target + ")";
        StringBuilder sb = new StringBuilder();
        if (!matchedNs.isEmpty()) sb.append("// Namespace: ").append(matchedNs).append('\n');
        sb.append("// Lines ").append(startLine).append("-").append(startLine + capture.size() - 1).append('\n');
        for (String l : capture) sb.append(l).append('\n');
        if (capture.size() >= cap) sb.append("// ... (truncated at ").append(cap).append(" lines)\n");
        return sb.toString();
    }

    private static int braceDelta(String line) {
        int d = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '{') d++;
            else if (c == '}') d--;
        }
        return d;
    }

    static String elfInfo(File file, String zipEntry, String query) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("File not found");
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        if (file.getName().toLowerCase(Locale.ROOT).endsWith(".apk")
                || file.getName().toLowerCase(Locale.ROOT).endsWith(".zip")) {
            try (ZipFile zf = new ZipFile(file)) {
                if (zipEntry != null && !zipEntry.trim().isEmpty()) {
                    ZipEntry ze = zf.getEntry(zipEntry.trim());
                    if (ze == null) throw new IOException("Entry not found in archive: " + zipEntry);
                    try (InputStream is = zf.getInputStream(ze)) {
                        byte[] data = readLimited(is, MAX_ELF_BYTES);
                        return parseElfBytes(zipEntry.trim(), data, q);
                    }
                }
                List<String> libs = new ArrayList<>();
                java.util.Enumeration<? extends ZipEntry> entries = zf.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry ze = entries.nextElement();
                    if (!ze.isDirectory() && ze.getName().startsWith("lib/") && ze.getName().endsWith(".so")) {
                        libs.add(ze.getName() + " (" + ze.getSize() + " B)");
                    }
                }
                Collections.sort(libs);
                if (libs.isEmpty()) return "No native lib/*/*.so entries found in " + file.getName();
                StringBuilder sb = new StringBuilder();
                sb.append("Archive: ").append(file.getName()).append(" (").append(libs.size()).append(" native libs)\n");
                sb.append("Pass zip_entry (e.g. ").append(libs.get(0).split(" ")[0]).append(") for ELF headers & exports:\n");
                for (int i = 0; i < Math.min(80, libs.size()); i++) {
                    String row = libs.get(i);
                    if (!q.isEmpty() && !row.toLowerCase(Locale.ROOT).contains(q)) continue;
                    sb.append("  ").append(row).append('\n');
                }
                return sb.toString();
            }
        }
        try (InputStream is = new FileInputStream(file)) {
            byte[] data = readLimited(is, MAX_ELF_BYTES);
            return parseElfBytes(file.getName(), data, q);
        }
    }

    static String parseElfBytes(String label, byte[] data, String queryLower) throws IOException {
        if (data == null || data.length < 52) throw new IOException("File too small for ELF header");
        if (data[0] != 0x7f || data[1] != 'E' || data[2] != 'L' || data[3] != 'F') {
            throw new IOException("Not an ELF binary: " + label);
        }
        int eiClass = data[4] & 0xff;
        boolean elf64 = eiClass == 2;
        if (eiClass != 1 && eiClass != 2) throw new IOException("Unsupported ELF class: " + eiClass);
        int eiData = data[5] & 0xff;
        ByteOrder order = eiData == 2 ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        ByteBuffer buf = ByteBuffer.wrap(data).order(order);

        if ((elf64 && data.length < 64) || (!elf64 && data.length < 52)) {
            throw new IOException("Truncated ELF header");
        }
        int eType = buf.getShort(16) & 0xffff;
        int eMachine = buf.getShort(18) & 0xffff;
        long eEntry = elf64 ? buf.getLong(24) : (buf.getInt(24) & 0xffffffffL);
        long eShoff = elf64 ? buf.getLong(40) : (buf.getInt(32) & 0xffffffffL);
        int eShentsize = buf.getShort(elf64 ? 58 : 46) & 0xffff;
        int eShnum = buf.getShort(elf64 ? 60 : 48) & 0xffff;
        int eShstrndx = buf.getShort(elf64 ? 62 : 50) & 0xffff;

        StringBuilder sb = new StringBuilder();
        sb.append("ELF: ").append(label).append(" (").append(data.length).append(" B)\n");
        sb.append("Format: ").append(elf64 ? "ELF64" : "ELF32")
          .append(" ").append(order == ByteOrder.LITTLE_ENDIAN ? "LSB" : "MSB")
          .append(" | Type: ").append(elfTypeName(eType))
          .append(" | Arch: ").append(elfMachineName(eMachine)).append('\n');
        sb.append("Entry: 0x").append(Long.toHexString(eEntry)).append('\n');

        if (eShoff <= 0 || eShentsize < (elf64 ? 64 : 40) || eShnum <= 0
                || eShoff + (long) eShentsize * eShnum > data.length) {
            sb.append("Sections: unavailable (stripped or incomplete in bounded buffer)\n");
            return sb.toString();
        }

        long shstrOff = 0, shstrSize = 0;
        if (eShstrndx < eShnum) {
            int pos = (int) (eShoff + (long) eShstrndx * eShentsize);
            shstrOff = elf64 ? buf.getLong(pos + 24) : (buf.getInt(pos + 16) & 0xffffffffL);
            shstrSize = elf64 ? buf.getLong(pos + 32) : (buf.getInt(pos + 20) & 0xffffffffL);
        }

        long dynsymOff = 0, dynsymSize = 0, dynsymEnt = elf64 ? 24 : 16;
        long dynstrOff = 0, dynstrSize = 0;
        long dynamicOff = 0, dynamicSize = 0;
        List<String> secLines = new ArrayList<>();

        for (int i = 0; i < eShnum; i++) {
            int pos = (int) (eShoff + (long) i * eShentsize);
            int nameIdx = buf.getInt(pos);
            int shType = buf.getInt(pos + 4);
            long shOffset = elf64 ? buf.getLong(pos + 24) : (buf.getInt(pos + 16) & 0xffffffffL);
            long shSize = elf64 ? buf.getLong(pos + 32) : (buf.getInt(pos + 20) & 0xffffffffL);
            long shEnt = elf64 ? buf.getLong(pos + 56) : (buf.getInt(pos + 36) & 0xffffffffL);
            String sname = cstr(data, shstrOff, shstrSize, nameIdx);
            if (!sname.isEmpty()) {
                secLines.add(sname + " (off=0x" + Long.toHexString(shOffset) + ", size=" + shSize + ")");
            }
            if (shType == 11 || ".dynsym".equals(sname)) {
                dynsymOff = shOffset;
                dynsymSize = shSize;
                if (shEnt > 0) dynsymEnt = shEnt;
            } else if (".dynstr".equals(sname)) {
                dynstrOff = shOffset;
                dynstrSize = shSize;
            } else if (shType == 6 || ".dynamic".equals(sname)) {
                dynamicOff = shOffset;
                dynamicSize = shSize;
            }
        }

        sb.append("Sections (").append(eShnum).append("): ");
        for (int i = 0; i < Math.min(24, secLines.size()); i++) {
            if (i > 0) sb.append(", ");
            sb.append(secLines.get(i));
        }
        sb.append('\n');

        if (dynamicOff > 0 && dynamicSize > 0 && dynamicOff + dynamicSize <= data.length
                && dynstrOff > 0 && dynstrSize > 0) {
            int step = elf64 ? 16 : 8;
            List<String> needed = new ArrayList<>();
            for (long p = dynamicOff; p + step <= dynamicOff + dynamicSize; p += step) {
                int ip = (int) p;
                long tag = elf64 ? buf.getLong(ip) : (buf.getInt(ip) & 0xffffffffL);
                long val = elf64 ? buf.getLong(ip + (elf64 ? 8 : 4)) : (buf.getInt(ip + 4) & 0xffffffffL);
                if (tag == 0) break;
                if (tag == 1) { // DT_NEEDED
                    String lib = cstr(data, dynstrOff, dynstrSize, (int) val);
                    if (!lib.isEmpty()) needed.add(lib);
                }
            }
            if (!needed.isEmpty()) {
                sb.append("DT_NEEDED (").append(needed.size()).append("): ").append(String.join(", ", needed)).append('\n');
            }
        }

        if (dynsymOff > 0 && dynsymSize > 0 && dynsymOff + dynsymSize <= data.length
                && dynstrOff > 0 && dynstrSize > 0 && dynsymEnt >= (elf64 ? 24 : 16)) {
            List<String> exports = new ArrayList<>();
            for (long p = dynsymOff; p + dynsymEnt <= dynsymOff + dynsymSize; p += dynsymEnt) {
                int ip = (int) p;
                int stName = buf.getInt(ip);
                int stInfo = (elf64 ? data[ip + 4] : data[ip + 12]) & 0xff;
                int stShndx = (elf64 ? buf.getShort(ip + 6) : buf.getShort(ip + 14)) & 0xffff;
                long stVal = elf64 ? buf.getLong(ip + 8) : (buf.getInt(ip + 4) & 0xffffffffL);
                int bind = stInfo >> 4;
                if (stShndx != 0 && (bind == 1 || bind == 2)) {
                    String sym = cstr(data, dynstrOff, dynstrSize, stName);
                    if (!sym.isEmpty()) {
                        if (queryLower == null || queryLower.isEmpty()
                                || sym.toLowerCase(Locale.ROOT).contains(queryLower)) {
                            exports.add("0x" + Long.toHexString(stVal) + " " + sym);
                            if (exports.size() >= 120) break;
                        }
                    }
                }
            }
            sb.append("Exported .dynsym symbols");
            if (queryLower != null && !queryLower.isEmpty()) sb.append(" matching '").append(queryLower).append('\'');
            sb.append(" (shown ").append(exports.size()).append("):\n");
            for (String ex : exports) sb.append("  ").append(ex).append('\n');
        }
        return sb.toString();
    }

    static String stringsSearch(File file, String zipEntry, String query, int minLen, int maxMatches) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("File not found");
        int min = Math.max(3, Math.min(32, minLen <= 0 ? 5 : minLen));
        int cap = Math.max(1, Math.min(200, maxMatches <= 0 ? 80 : maxMatches));
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);

        if (zipEntry != null && !zipEntry.trim().isEmpty()) {
            try (ZipFile zf = new ZipFile(file)) {
                ZipEntry ze = zf.getEntry(zipEntry.trim());
                if (ze == null) throw new IOException("Entry not found: " + zipEntry);
                try (InputStream is = zf.getInputStream(ze)) {
                    return scanStrings(is, q, min, cap);
                }
            }
        }
        try (InputStream is = new FileInputStream(file)) {
            return scanStrings(is, q, min, cap);
        }
    }

    private static String scanStrings(InputStream raw, String qLower, int minLen, int cap) throws IOException {
        BufferedInputStream in = new BufferedInputStream(raw, 65536);
        StringBuilder out = new StringBuilder();
        StringBuilder cur = new StringBuilder();
        byte[] buf = new byte[16384];
        int scanned = 0;
        int hits = 0;
        int n;
        while (scanned < MAX_SCAN_BYTES && (n = in.read(buf)) > 0) {
            for (int i = 0; i < n && scanned < MAX_SCAN_BYTES; i++) {
                scanned++;
                int b = buf[i] & 0xff;
                if (b >= 0x20 && b <= 0x7e) {
                    if (cur.length() < 512) cur.append((char) b);
                } else {
                    if (cur.length() >= minLen) {
                        String s = cur.toString();
                        if (qLower.isEmpty() || s.toLowerCase(Locale.ROOT).contains(qLower)) {
                            out.append(s).append('\n');
                            if (++hits >= cap) {
                                out.append("... (truncated at ").append(cap).append(" strings)\n");
                                return out.toString();
                            }
                        }
                    }
                    cur.setLength(0);
                }
            }
        }
        if (hits < cap && cur.length() >= minLen) {
            String s = cur.toString();
            if (qLower.isEmpty() || s.toLowerCase(Locale.ROOT).contains(qLower)) {
                out.append(s).append('\n');
                hits++;
            }
        }
        return hits == 0 ? "(no matching printable strings found)" : out.toString();
    }

    private static byte[] readLimited(InputStream is, int maxBytes) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        int total = 0;
        while ((n = is.read(buf)) > 0) {
            int take = Math.min(n, maxBytes - total);
            if (take > 0) {
                baos.write(buf, 0, take);
                total += take;
            }
            if (total >= maxBytes) break;
        }
        return baos.toByteArray();
    }

    private static String cstr(byte[] data, long tableOff, long tableSize, int idx) {
        if (tableOff < 0 || tableSize <= 0 || idx < 0 || idx >= tableSize) return "";
        long start = tableOff + idx;
        if (start >= data.length || start >= tableOff + tableSize) return "";
        int end = (int) start;
        long limit = Math.min(data.length, tableOff + tableSize);
        while (end < limit && data[end] != 0 && end - start < 256) end++;
        return new String(data, (int) start, end - (int) start, StandardCharsets.UTF_8);
    }

    private static String elfTypeName(int eType) {
        switch (eType) {
            case 1: return "ET_REL";
            case 2: return "ET_EXEC";
            case 3: return "ET_DYN";
            case 4: return "ET_CORE";
            default: return "0x" + Integer.toHexString(eType);
        }
    }

    private static String elfMachineName(int eMachine) {
        switch (eMachine) {
            case 3: return "x86";
            case 40: return "ARM";
            case 62: return "x86_64";
            case 183: return "AArch64 (arm64)";
            case 243: return "RISC-V";
            default: return "0x" + Integer.toHexString(eMachine);
        }
    }
}
