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
import java.util.zip.Inflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Pure-Java static analyzer for offline SDK/dump files (dump.cs, headers, symbol maps),
 * Android DEX bytecode headers/tables/packed payloads, anti-cheat/anti-debug indicators,
 * and ELF/APK shared libraries (.so headers, hardening flags, JNI exports, imports, strings).
 */
final class DumpAnalyzer {
    private static final int MAX_ELF_BYTES = 32 * 1024 * 1024;
    private static final int MAX_DEX_BYTES = 32 * 1024 * 1024;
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

    /** Finds field/method/inheritance cross-references to a type or symbol in dump.cs. */
    static String dumpXrefs(File file, String symbol, int maxMatches) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("File not found");
        String q = symbol == null ? "" : symbol.trim();
        if (q.isEmpty()) throw new IllegalArgumentException("Missing query/symbol");
        int cap = Math.max(1, Math.min(200, maxMatches <= 0 ? 80 : maxMatches));
        Pattern pat = Pattern.compile("(?<![A-Za-z0-9_])" + Pattern.quote(q) + "(?![A-Za-z0-9_])",
                Pattern.CASE_INSENSITIVE);
        StringBuilder out = new StringBuilder();
        String currentType = "(top-level)";
        String pendingRva = "";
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
                    pendingRva = "";
                    if (trim.contains(":") && pat.matcher(trim).find()) {
                        out.append(lineNo).append(": [inherits ").append(currentType).append("] ").append(trim).append('\n');
                        if (++hits >= cap) break;
                    }
                    continue;
                }
                if (trim.startsWith("// RVA:") || trim.startsWith("// Offset:")) {
                    pendingRva = trim;
                    continue;
                }
                if (pat.matcher(trim).find() && !trim.startsWith("//")) {
                    out.append(lineNo).append(": [").append(currentType).append("] ").append(trim);
                    if (!pendingRva.isEmpty()) out.append("  ").append(pendingRva);
                    out.append('\n');
                    pendingRva = "";
                    if (++hits >= cap) break;
                } else if (!trim.startsWith("[") && !trim.isEmpty()) {
                    pendingRva = "";
                }
            }
        }
        if (hits >= cap) out.append("... (truncated at ").append(cap).append(" xrefs)\n");
        return hits == 0 ? "(no cross-references found for '" + q + "')" : out.toString();
    }

    /** Extracts RVA/Offset method and field offset records matching an optional query in dump.cs. */
    static String dumpOffsets(File file, String query, int maxMatches) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("File not found");
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        int cap = Math.max(1, Math.min(200, maxMatches <= 0 ? 80 : maxMatches));
        Pattern fieldOff = Pattern.compile("//\\s*0x[0-9A-Fa-f]+\\s*$");
        StringBuilder out = new StringBuilder();
        String currentType = "(top-level)";
        String pendingRva = "";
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
                    pendingRva = "";
                    continue;
                }
                if (trim.startsWith("// RVA:") || trim.startsWith("// Offset:")) {
                    pendingRva = trim;
                    continue;
                }
                boolean isMethod = !pendingRva.isEmpty() && !trim.startsWith("[") && !trim.startsWith("//") && !trim.isEmpty();
                boolean isField = fieldOff.matcher(trim).find();
                if (isMethod || isField) {
                    String combined = currentType + " " + trim + " " + pendingRva;
                    if (q.isEmpty() || combined.toLowerCase(Locale.ROOT).contains(q)) {
                        out.append(lineNo).append(": [").append(currentType).append("] ").append(trim);
                        if (isMethod) out.append("  ").append(pendingRva);
                        out.append('\n');
                        if (++hits >= cap) break;
                    }
                    pendingRva = "";
                } else if (!trim.startsWith("[") && !trim.isEmpty()) {
                    pendingRva = "";
                }
            }
        }
        if (hits >= cap) out.append("... (truncated at ").append(cap).append(" offsets)\n");
        return hits == 0 ? "(no offsets matched" + (q.isEmpty() ? "" : " '" + q + "'") + ")" : out.toString();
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
        long ePhoff = elf64 ? buf.getLong(32) : (buf.getInt(28) & 0xffffffffL);
        long eShoff = elf64 ? buf.getLong(40) : (buf.getInt(32) & 0xffffffffL);
        int ePhentsize = buf.getShort(elf64 ? 54 : 42) & 0xffff;
        int ePhnum = buf.getShort(elf64 ? 56 : 44) & 0xffff;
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

        boolean hasNx = false, hasRelro = false, hasStackPhdr = false;
        String interp = "";
        if (ePhoff > 0 && ePhentsize >= (elf64 ? 56 : 32) && ePhnum > 0
                && ePhoff + (long) ePhentsize * ePhnum <= data.length) {
            for (int i = 0; i < ePhnum; i++) {
                int p = (int) (ePhoff + (long) i * ePhentsize);
                int pType = buf.getInt(p);
                int pFlags = elf64 ? buf.getInt(p + 4) : buf.getInt(p + 24);
                long pOff = elf64 ? buf.getLong(p + 8) : (buf.getInt(p + 4) & 0xffffffffL);
                long pFilesz = elf64 ? buf.getLong(p + 32) : (buf.getInt(p + 16) & 0xffffffffL);
                if (pType == 3 && pOff > 0 && pFilesz > 0 && pOff + pFilesz <= data.length) { // PT_INTERP
                    interp = cstr(data, pOff, pFilesz, 0);
                } else if (pType == 0x6474e551) { // PT_GNU_STACK
                    hasStackPhdr = true;
                    hasNx = (pFlags & 1) == 0;
                } else if (pType == 0x6474e552) { // PT_GNU_RELRO
                    hasRelro = true;
                }
            }
            sb.append("Hardening: PIE/DSO=").append(eType == 3 ? "yes" : "no")
              .append(" | NX=").append(hasStackPhdr ? (hasNx ? "yes" : "NO(RWE)") : "default")
              .append(" | RELRO=").append(hasRelro ? "yes" : "no");
            if (!interp.isEmpty()) sb.append(" | Interp=").append(interp);
            sb.append('\n');
        }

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
        long initArraySize = 0;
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
            } else if (shType == 14 || ".init_array".equals(sname)) {
                initArraySize = shSize;
            }
        }

        sb.append("Sections (").append(eShnum).append("): ");
        for (int i = 0; i < Math.min(24, secLines.size()); i++) {
            if (i > 0) sb.append(", ");
            sb.append(secLines.get(i));
        }
        sb.append('\n');
        if (initArraySize > 0) {
            sb.append("Constructors (.init_array): ").append(initArraySize / (elf64 ? 8 : 4)).append(" entries\n");
        }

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
            List<String> imports = new ArrayList<>();
            List<String> jni = new ArrayList<>();
            for (long p = dynsymOff; p + dynsymEnt <= dynsymOff + dynsymSize; p += dynsymEnt) {
                int ip = (int) p;
                int stName = buf.getInt(ip);
                int stInfo = (elf64 ? data[ip + 4] : data[ip + 12]) & 0xff;
                int stShndx = (elf64 ? buf.getShort(ip + 6) : buf.getShort(ip + 14)) & 0xffff;
                long stVal = elf64 ? buf.getLong(ip + 8) : (buf.getInt(ip + 4) & 0xffffffffL);
                int bind = stInfo >> 4;
                String sym = cstr(data, dynstrOff, dynstrSize, stName);
                if (sym.isEmpty()) continue;
                boolean matchesQuery = queryLower == null || queryLower.isEmpty()
                        || sym.toLowerCase(Locale.ROOT).contains(queryLower);
                if (stShndx != 0 && (bind == 1 || bind == 2)) {
                    if ("JNI_OnLoad".equals(sym) || "JNI_OnUnload".equals(sym) || sym.startsWith("Java_")) {
                        if (jni.size() < 40) jni.add("0x" + Long.toHexString(stVal) + " " + sym);
                    }
                    if (matchesQuery && exports.size() < 120) {
                        exports.add("0x" + Long.toHexString(stVal) + " " + sym);
                    }
                } else if (stShndx == 0 && (bind == 1 || bind == 2)) {
                    if (matchesQuery && imports.size() < 80) {
                        imports.add(sym);
                    }
                }
            }
            if (!jni.isEmpty()) {
                sb.append("JNI exports (").append(jni.size()).append("):\n");
                for (String j : jni) sb.append("  ").append(j).append('\n');
            }
            sb.append("Exported .dynsym symbols");
            if (queryLower != null && !queryLower.isEmpty()) sb.append(" matching '").append(queryLower).append('\'');
            sb.append(" (shown ").append(exports.size()).append("):\n");
            for (String ex : exports) sb.append("  ").append(ex).append('\n');
            if (!imports.isEmpty()) {
                sb.append("Imported .dynsym symbols (shown ").append(imports.size()).append("): ")
                  .append(String.join(", ", imports)).append('\n');
            }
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

    /**
     * Pure-Java Android DEX parser (`dex\n03x\0`): inspects header, MUTF-8 strings, classes, and methods
     * on standalone `.dex` files or `.apk`/`.zip` archives.
     */
    static String dexInspect(File file, String zipEntry, String action, String query, int maxMatches) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("File not found");
        String act = (action == null || action.trim().isEmpty()) ? "dex_info" : action.trim().toLowerCase(Locale.ROOT);
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        int cap = Math.max(1, Math.min(200, maxMatches <= 0 ? 80 : maxMatches));

        if (isArchive(file)) {
            try (ZipFile zf = new ZipFile(file)) {
                if (zipEntry != null && !zipEntry.trim().isEmpty()) {
                    ZipEntry ze = zf.getEntry(zipEntry.trim());
                    if (ze == null) throw new IOException("DEX entry not found in archive: " + zipEntry);
                    try (InputStream is = zf.getInputStream(ze)) {
                        return parseDexBytes(zipEntry.trim(), readLimited(is, MAX_DEX_BYTES), act, q, cap);
                    }
                }
                List<String> dexEntries = new ArrayList<>();
                java.util.Enumeration<? extends ZipEntry> entries = zf.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry ze = entries.nextElement();
                    if (!ze.isDirectory() && ze.getName().toLowerCase(Locale.ROOT).endsWith(".dex")) {
                        dexEntries.add(ze.getName());
                    }
                }
                Collections.sort(dexEntries);
                if (dexEntries.isEmpty()) return "No *.dex entries found in " + file.getName();
                if ("dex_info".equals(act)) {
                    StringBuilder sb = new StringBuilder();
                    sb.append("Archive: ").append(file.getName()).append(" (").append(dexEntries.size()).append(" DEX files)\n");
                    for (String name : dexEntries) {
                        ZipEntry ze = zf.getEntry(name);
                        try (InputStream is = zf.getInputStream(ze)) {
                            byte[] raw = readLimited(is, Math.min(MAX_DEX_BYTES, 112));
                            sb.append("  ").append(summarizeDexHeader(name, ze.getSize(), raw)).append('\n');
                        }
                    }
                    sb.append("Pass zip_entry (e.g. ").append(dexEntries.get(0)).append(") or use dex_search/dex_strings across all DEX files.");
                    return sb.toString();
                }
                StringBuilder out = new StringBuilder();
                for (String name : dexEntries) {
                    ZipEntry ze = zf.getEntry(name);
                    try (InputStream is = zf.getInputStream(ze)) {
                        byte[] raw = readLimited(is, MAX_DEX_BYTES);
                        out.append("=== ").append(name).append(" ===\n")
                           .append(parseDexBytes(name, raw, act, q, cap)).append('\n');
                    }
                }
                return out.toString();
            }
        }
        try (InputStream is = new FileInputStream(file)) {
            return parseDexBytes(file.getName(), readLimited(is, MAX_DEX_BYTES), act, q, cap);
        }
    }

    static String parseDexBytes(String label, byte[] data, String action, String queryLower, int cap) throws IOException {
        if (!isDexHeader(data)) throw new IOException("Not a valid DEX file: " + label);
        ByteBuffer buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        int endian = buf.getInt(40);
        if (endian == 0x78563412) buf.order(ByteOrder.BIG_ENDIAN);
        else if (endian != 0x12345678) throw new IOException("Unsupported DEX endian tag: 0x" + Integer.toHexString(endian));

        String ver = new String(data, 4, 3, StandardCharsets.US_ASCII);
        int checksum = buf.getInt(8);
        int fileSize = buf.getInt(32);
        int strSize = buf.getInt(56);
        int strOff = buf.getInt(60);
        int typeSize = buf.getInt(64);
        int typeOff = buf.getInt(68);
        int fieldSize = buf.getInt(72);
        int methodSize = buf.getInt(88);
        int methodOff = buf.getInt(92);
        int classSize = buf.getInt(96);
        int classOff = buf.getInt(100);

        if ("dex_info".equals(action)) {
            StringBuilder sb = new StringBuilder();
            sb.append("DEX: ").append(label).append(" (version ").append(ver)
              .append(", file_size=").append(fileSize).append(" B, buffer=").append(data.length).append(" B)\n");
            sb.append("Checksum: 0x").append(Integer.toHexString(checksum))
              .append(" | Strings: ").append(strSize)
              .append(" | Types: ").append(typeSize)
              .append(" | Fields: ").append(fieldSize)
              .append(" | Methods: ").append(methodSize)
              .append(" | Classes: ").append(classSize).append('\n');

            Map<String, Integer> pkgCounts = new LinkedHashMap<>();
            int limit = Math.min(classSize, 10000);
            for (int i = 0; i < limit; i++) {
                int cpos = classOff + i * 32;
                if (cpos < 0 || cpos + 32 > data.length) break;
                int typeIdx = buf.getInt(cpos);
                String cls = readableDescriptor(dexType(data, buf, strSize, strOff, typeSize, typeOff, typeIdx));
                int dot = cls.lastIndexOf('.');
                String pkg = dot > 0 ? cls.substring(0, dot) : "(default)";
                pkgCounts.put(pkg, pkgCounts.getOrDefault(pkg, 0) + 1);
            }
            List<Map.Entry<String, Integer>> topPkgs = new ArrayList<>(pkgCounts.entrySet());
            topPkgs.sort((a, b) -> Integer.compare(b.getValue(), a.getValue()));
            if (!topPkgs.isEmpty()) {
                sb.append("Top packages:\n");
                for (int i = 0; i < Math.min(20, topPkgs.size()); i++) {
                    sb.append("  ").append(topPkgs.get(i).getKey())
                      .append(" (").append(topPkgs.get(i).getValue()).append(" classes)\n");
                }
            }
            return sb.toString();
        }

        if ("dex_strings".equals(action)) {
            StringBuilder sb = new StringBuilder();
            int hits = 0;
            for (int i = 0; i < strSize; i++) {
                String s = dexString(data, buf, strSize, strOff, i);
                if (s.isEmpty()) continue;
                if (queryLower.isEmpty() || s.toLowerCase(Locale.ROOT).contains(queryLower)) {
                    sb.append('[').append(i).append("] ").append(s.replace("\n", "\\n")).append('\n');
                    if (++hits >= cap) {
                        sb.append("... (truncated at ").append(cap).append(" strings)\n");
                        break;
                    }
                }
            }
            return hits == 0 ? "(no DEX strings matched)" : sb.toString();
        }

        if ("dex_search".equals(action)) {
            StringBuilder sb = new StringBuilder();
            int classHits = 0;
            for (int i = 0; i < classSize; i++) {
                int cpos = classOff + i * 32;
                if (cpos < 0 || cpos + 32 > data.length) break;
                int typeIdx = buf.getInt(cpos);
                int acc = buf.getInt(cpos + 4);
                int superIdx = buf.getInt(cpos + 8);
                String cls = readableDescriptor(dexType(data, buf, strSize, strOff, typeSize, typeOff, typeIdx));
                if (queryLower.isEmpty() || cls.toLowerCase(Locale.ROOT).contains(queryLower)) {
                    String sup = superIdx >= 0
                            ? readableDescriptor(dexType(data, buf, strSize, strOff, typeSize, typeOff, superIdx))
                            : "";
                    sb.append("CLASS ").append(dexAccess(acc)).append(cls);
                    if (!sup.isEmpty() && !"java.lang.Object".equals(sup)) sb.append(" extends ").append(sup);
                    sb.append('\n');
                    if (++classHits >= cap) break;
                }
            }
            int methodHits = 0;
            int methodCap = Math.max(10, cap - classHits);
            for (int i = 0; i < methodSize && methodHits < methodCap; i++) {
                int mpos = methodOff + i * 8;
                if (mpos < 0 || mpos + 8 > data.length) break;
                int clsIdx = buf.getShort(mpos) & 0xffff;
                int nameIdx = buf.getInt(mpos + 4);
                String cls = readableDescriptor(dexType(data, buf, strSize, strOff, typeSize, typeOff, clsIdx));
                String mname = dexString(data, buf, strSize, strOff, nameIdx);
                String sig = cls + "." + mname + "()";
                if (queryLower.isEmpty() || sig.toLowerCase(Locale.ROOT).contains(queryLower)) {
                    sb.append("METHOD ").append(sig).append('\n');
                    methodHits++;
                }
            }
            return (classHits + methodHits) == 0 ? "(no DEX classes or methods matched)" : sb.toString();
        }

        throw new IllegalArgumentException("Unsupported DEX action: " + action);
    }

    /**
     * Scans APKs, DEX blobs, and native libraries for embedded/packed/XOR/zlib-masked DEX payloads
     * and high-entropy encrypted assets for static unpacking analysis.
     */
    static String scanPacked(File file, String zipEntry, int maxMatches) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("File not found");
        int cap = Math.max(1, Math.min(120, maxMatches <= 0 ? 50 : maxMatches));
        StringBuilder sb = new StringBuilder();
        int findings = 0;

        if (isArchive(file) && (zipEntry == null || zipEntry.trim().isEmpty())) {
            sb.append("Packed/Obfuscated Payload Scan: ").append(file.getName()).append('\n');
            List<String> packerLibs = new ArrayList<>();
            List<String> highEntropy = new ArrayList<>();
            try (ZipFile zf = new ZipFile(file)) {
                java.util.Enumeration<? extends ZipEntry> entries = zf.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry ze = entries.nextElement();
                    if (ze.isDirectory()) continue;
                    String name = ze.getName();
                    String low = name.toLowerCase(Locale.ROOT);
                    if (low.contains("jiagu") || low.contains("dexhelper") || low.contains("libshell")
                            || low.contains("libexec") || low.contains("pairip") || low.contains("bangcle")
                            || low.contains("secneo") || low.contains("tersafe") || low.contains("anogs")
                            || low.contains("tprt") || low.contains("protect")) {
                        packerLibs.add(name + " (" + ze.getSize() + " B)");
                    }
                    boolean inspectBlob = low.startsWith("assets/") || low.endsWith(".so")
                            || low.endsWith(".dat") || low.endsWith(".bin") || low.endsWith(".dex");
                    if (inspectBlob && ze.getSize() >= 256 && ze.getSize() <= MAX_ELF_BYTES) {
                        try (InputStream is = zf.getInputStream(ze)) {
                            byte[] data = readLimited(is, Math.min(MAX_SCAN_BYTES, 2 * 1024 * 1024));
                            double ent = shannonEntropy(data);
                            if (ent >= 7.25 && !low.endsWith(".png") && !low.endsWith(".webp") && !low.endsWith(".jpg")) {
                                highEntropy.add(name + " (entropy=" + String.format(Locale.ROOT, "%.2f", ent)
                                        + ", size=" + ze.getSize() + " B)");
                            }
                            List<String> embedded = probeEmbeddedDex(name, data, Math.max(4, cap - findings));
                            for (String hit : embedded) {
                                sb.append("  ").append(hit).append('\n');
                                if (++findings >= cap) break;
                            }
                        }
                    }
                    if (findings >= cap) break;
                }
            }
            if (!packerLibs.isEmpty()) {
                sb.append("Packer/Protector artifacts (").append(packerLibs.size()).append("):\n");
                for (String p : packerLibs) sb.append("  ").append(p).append('\n');
            }
            if (!highEntropy.isEmpty()) {
                sb.append("High-entropy blobs >= 7.25 bits/byte (").append(highEntropy.size()).append("):\n");
                for (int i = 0; i < Math.min(25, highEntropy.size()); i++) {
                    sb.append("  ").append(highEntropy.get(i)).append('\n');
                }
            }
            if (findings == 0 && packerLibs.isEmpty() && highEntropy.isEmpty()) {
                sb.append("No embedded, XOR-masked, zlib-packed DEX payloads or high-entropy blobs detected.\n");
            }
            return sb.toString();
        }

        byte[] data;
        String label = file.getName();
        if (isArchive(file) && zipEntry != null && !zipEntry.trim().isEmpty()) {
            label = zipEntry.trim();
            try (ZipFile zf = new ZipFile(file)) {
                ZipEntry ze = zf.getEntry(label);
                if (ze == null) throw new IOException("Entry not found: " + label);
                try (InputStream is = zf.getInputStream(ze)) {
                    data = readLimited(is, MAX_SCAN_BYTES);
                }
            }
        } else {
            try (InputStream is = new FileInputStream(file)) {
                data = readLimited(is, MAX_SCAN_BYTES);
            }
        }
        sb.append("Packed/DEX Scan: ").append(label).append(" (").append(data.length)
          .append(" B, entropy=").append(String.format(Locale.ROOT, "%.2f", shannonEntropy(data))).append(")\n");
        List<String> hits = probeEmbeddedDex(label, data, cap);
        for (String h : hits) sb.append("  ").append(h).append('\n');
        if (hits.isEmpty()) sb.append("  (no raw, single-byte XOR, or zlib-compressed DEX payloads found)\n");
        return sb.toString();
    }

    /**
     * Scans APK, DEX, ELF .so, or dump.cs files for anti-debug, hooking/Frida/Xposed,
     * root/Magisk, integrity/SSL-pinning, and anti-cheat/packer indicators.
     */
    static String anticheatScan(File file, String zipEntry, int maxMatches) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("File not found");
        int cap = Math.max(10, Math.min(200, maxMatches <= 0 ? 100 : maxMatches));
        Map<String, Set<String>> buckets = new LinkedHashMap<>();
        buckets.put("ANTI_DEBUG", new LinkedHashSet<>());
        buckets.put("HOOK_DETECTION", new LinkedHashSet<>());
        buckets.put("ROOT_ENV_CHECK", new LinkedHashSet<>());
        buckets.put("INTEGRITY_SSL", new LinkedHashSet<>());
        buckets.put("ANTICHEAT_PACKER", new LinkedHashSet<>());

        if (isArchive(file)) {
            try (ZipFile zf = new ZipFile(file)) {
                if (zipEntry != null && !zipEntry.trim().isEmpty()) {
                    ZipEntry ze = zf.getEntry(zipEntry.trim());
                    if (ze == null) throw new IOException("Entry not found: " + zipEntry);
                    try (InputStream is = zf.getInputStream(ze)) {
                        scanBytesForIndicators(zipEntry.trim(), readLimited(is, MAX_SCAN_BYTES), buckets);
                    }
                } else {
                    java.util.Enumeration<? extends ZipEntry> entries = zf.entries();
                    int scannedFiles = 0;
                    while (entries.hasMoreElements() && scannedFiles < 32) {
                        ZipEntry ze = entries.nextElement();
                        if (ze.isDirectory()) continue;
                        String n = ze.getName();
                        String low = n.toLowerCase(Locale.ROOT);
                        scanTextForIndicators("zip:" + n, n, buckets);
                        if (low.endsWith(".dex") || low.endsWith(".so")) {
                            scannedFiles++;
                            try (InputStream is = zf.getInputStream(ze)) {
                                scanBytesForIndicators(n, readLimited(is, Math.min(MAX_SCAN_BYTES, 8 * 1024 * 1024)), buckets);
                            }
                        }
                    }
                }
            }
        } else {
            try (InputStream is = new FileInputStream(file)) {
                scanBytesForIndicators(file.getName(), readLimited(is, MAX_SCAN_BYTES), buckets);
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Anti-Cheat / Anti-Tamper Audit: ").append(file.getName()).append('\n');
        int total = 0;
        for (Map.Entry<String, Set<String>> e : buckets.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            sb.append('[').append(e.getKey()).append("] (").append(e.getValue().size()).append(")\n");
            for (String item : e.getValue()) {
                sb.append("  ").append(item).append('\n');
                if (++total >= cap) {
                    sb.append("... (truncated at ").append(cap).append(" indicators)\n");
                    return sb.toString();
                }
            }
        }
        if (total == 0) sb.append("No common anti-cheat, anti-debug, hooking, root, or integrity indicators matched.\n");
        return sb.toString();
    }

    private static final String[][] AC_RULES = {
            {"ANTI_DEBUG", "ptrace"}, {"ANTI_DEBUG", "PTRACE_TRACEME"}, {"ANTI_DEBUG", "TracerPid"},
            {"ANTI_DEBUG", "/proc/self/status"}, {"ANTI_DEBUG", "/proc/self/task"}, {"ANTI_DEBUG", "isDebuggerConnected"},
            {"ANTI_DEBUG", "waitingForDebugger"}, {"ANTI_DEBUG", "android_server"}, {"ANTI_DEBUG", "gdbserver"},
            {"ANTI_DEBUG", "lldb-server"}, {"ANTI_DEBUG", "jdwp"},
            {"HOOK_DETECTION", "frida-agent"}, {"HOOK_DETECTION", "frida-gadget"}, {"HOOK_DETECTION", "gum-js-loop"},
            {"HOOK_DETECTION", "27042"}, {"HOOK_DETECTION", "linjector"}, {"HOOK_DETECTION", "XposedBridge"},
            {"HOOK_DETECTION", "LSPosed"}, {"HOOK_DETECTION", "EdXposed"}, {"HOOK_DETECTION", "MSHookFunction"},
            {"HOOK_DETECTION", "DobbyHook"}, {"HOOK_DETECTION", "Substrate"},
            {"ROOT_ENV_CHECK", "/system/xbin/su"}, {"ROOT_ENV_CHECK", "/system/bin/su"}, {"ROOT_ENV_CHECK", "magisk"},
            {"ROOT_ENV_CHECK", "zygisk"}, {"ROOT_ENV_CHECK", "shamiko"}, {"ROOT_ENV_CHECK", "kernelsu"},
            {"ROOT_ENV_CHECK", "apatch"}, {"ROOT_ENV_CHECK", "ro.debuggable"}, {"ROOT_ENV_CHECK", "test-keys"},
            {"ROOT_ENV_CHECK", "/proc/mounts"}, {"ROOT_ENV_CHECK", "busybox"},
            {"INTEGRITY_SSL", "GET_SIGNATURES"}, {"INTEGRITY_SSL", "GET_SIGNING_CERTIFICATES"},
            {"INTEGRITY_SSL", "PlayIntegrity"}, {"INTEGRITY_SSL", "SafetyNet"}, {"INTEGRITY_SSL", "IntegrityManager"},
            {"INTEGRITY_SSL", "CertificatePinner"}, {"INTEGRITY_SSL", "X509TrustManager"},
            {"INTEGRITY_SSL", "checkServerTrusted"}, {"INTEGRITY_SSL", "/proc/self/maps"},
            {"INTEGRITY_SSL", "dl_iterate_phdr"},
            {"ANTICHEAT_PACKER", "libanogs"}, {"ANTICHEAT_PACKER", "libtersafe"}, {"ANTICHEAT_PACKER", "libtprt"},
            {"ANTICHEAT_PACKER", "libtpns"}, {"ANTICHEAT_PACKER", "GameGuard"}, {"ANTICHEAT_PACKER", "nProtect"},
            {"ANTICHEAT_PACKER", "xigncode"}, {"ANTICHEAT_PACKER", "libpairip"}, {"ANTICHEAT_PACKER", "libjiagu"},
            {"ANTICHEAT_PACKER", "libDexHelper"}, {"ANTICHEAT_PACKER", "libshell"}, {"ANTICHEAT_PACKER", "DexGuard"},
            {"ANTICHEAT_PACKER", "EasyAntiCheat"}, {"ANTICHEAT_PACKER", "BattlEye"}
    };

    private static void scanBytesForIndicators(String source, byte[] data, Map<String, Set<String>> buckets) {
        if (data == null || data.length == 0) return;
        StringBuilder ascii = new StringBuilder(Math.min(data.length, 256 * 1024));
        StringBuilder cur = new StringBuilder();
        for (byte raw : data) {
            int b = raw & 0xff;
            if (b >= 0x20 && b <= 0x7e) {
                if (cur.length() < 256) cur.append((char) b);
            } else {
                if (cur.length() >= 4) ascii.append(cur).append('\n');
                cur.setLength(0);
            }
        }
        if (cur.length() >= 4) ascii.append(cur).append('\n');
        scanTextForIndicators(source, ascii.toString(), buckets);
    }

    private static void scanTextForIndicators(String source, String text, Map<String, Set<String>> buckets) {
        if (text == null || text.isEmpty()) return;
        String low = text.toLowerCase(Locale.ROOT);
        for (String[] rule : AC_RULES) {
            String cat = rule[0];
            String needle = rule[1];
            int idx = low.indexOf(needle.toLowerCase(Locale.ROOT));
            if (idx >= 0) {
                Set<String> set = buckets.get(cat);
                if (set != null && set.size() < 40) {
                    int start = Math.max(0, low.lastIndexOf('\n', idx) + 1);
                    int end = text.indexOf('\n', idx);
                    if (end < 0) end = text.length();
                    String ctx = text.substring(start, Math.min(end, start + 96)).trim();
                    set.add(needle + " @ " + source + (ctx.equalsIgnoreCase(needle) ? "" : " -> " + ctx));
                }
            }
        }
    }

    private static List<String> probeEmbeddedDex(String label, byte[] data, int cap) {
        List<String> hits = new ArrayList<>();
        if (data == null || data.length < 112) return hits;
        // 1. Embedded raw DEX headers (including non-zero offsets inside .so/.dat/.bin)
        for (int i = 0; i + 112 <= data.length && hits.size() < cap; i++) {
            if (data[i] == 'd' && data[i + 1] == 'e' && data[i + 2] == 'x' && data[i + 3] == '\n'
                    && data[i + 4] == '0' && data[i + 5] == '3' && data[i + 7] == 0) {
                int end = ByteBuffer.wrap(data, i + 40, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
                if (end == 0x12345678 || end == 0x78563412) {
                    int sz = ByteBuffer.wrap(data, i + 32, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
                    if (i > 0 || !label.toLowerCase(Locale.ROOT).endsWith(".dex")) {
                        hits.add("Embedded raw DEX in " + label + " at offset=0x" + Integer.toHexString(i)
                                + " (declared_size=" + sz + " B)");
                    }
                    i += 111;
                }
            }
        }
        // 2. Single-byte XOR masked DEX magic ("dex\n03" + endian_tag check)
        for (int key = 1; key <= 255 && hits.size() < cap; key++) {
            byte m0 = (byte) ('d' ^ key), m1 = (byte) ('e' ^ key), m2 = (byte) ('x' ^ key),
                 m3 = (byte) ('\n' ^ key), m4 = (byte) ('0' ^ key), m5 = (byte) ('3' ^ key), m7 = (byte) key;
            for (int i = 0; i + 112 <= data.length; i++) {
                if (data[i] == m0 && data[i + 1] == m1 && data[i + 2] == m2 && data[i + 3] == m3
                        && data[i + 4] == m4 && data[i + 5] == m5 && data[i + 7] == m7) {
                    int e0 = (data[i + 40] ^ key) & 0xff, e1 = (data[i + 41] ^ key) & 0xff,
                        e2 = (data[i + 42] ^ key) & 0xff, e3 = (data[i + 43] ^ key) & 0xff;
                    if (e0 == 0x78 && e1 == 0x56 && e2 == 0x34 && e3 == 0x12) {
                        int sz = ((data[i + 32] ^ key) & 0xff)
                                | (((data[i + 33] ^ key) & 0xff) << 8)
                                | (((data[i + 34] ^ key) & 0xff) << 16)
                                | (((data[i + 35] ^ key) & 0xff) << 24);
                        hits.add("XOR-masked DEX in " + label + " at offset=0x" + Integer.toHexString(i)
                                + " (key=0x" + Integer.toHexString(key) + ", declared_size=" + sz + " B)");
                        break;
                    }
                }
            }
        }
        // 3. Zlib-compressed streams containing a DEX header
        int zlibChecks = 0;
        for (int i = 0; i + 16 <= data.length && zlibChecks < 8 && hits.size() < cap; i++) {
            if (data[i] == 0x78 && (data[i + 1] == (byte) 0x9c || data[i + 1] == (byte) 0xda || data[i + 1] == 0x01)) {
                zlibChecks++;
                byte[] inflated = tryInflateDexHeader(data, i);
                if (inflated != null) {
                    hits.add("Zlib-packed DEX in " + label + " at offset=0x" + Integer.toHexString(i)
                            + " (" + summarizeDexHeader("inflated", inflated.length, inflated) + ")");
                    i += 64;
                }
            }
        }
        return hits;
    }

    private static byte[] tryInflateDexHeader(byte[] data, int offset) {
        Inflater inf = new Inflater();
        try {
            inf.setInput(data, offset, Math.min(data.length - offset, 1024 * 1024));
            byte[] head = new byte[112];
            int n = inf.inflate(head);
            if (n >= 112 && isDexHeader(head)) return head;
        } catch (Exception ignored) {
        } finally {
            inf.end();
        }
        return null;
    }

    private static double shannonEntropy(byte[] data) {
        if (data == null || data.length == 0) return 0.0;
        int[] freq = new int[256];
        for (byte b : data) freq[b & 0xff]++;
        double ent = 0.0;
        double len = data.length;
        for (int c : freq) {
            if (c == 0) continue;
            double p = c / len;
            ent -= p * (Math.log(p) / Math.log(2.0));
        }
        return ent;
    }

    private static boolean isArchive(File file) {
        String n = file.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".apk") || n.endsWith(".zip") || n.endsWith(".jar") || n.endsWith(".xapk");
    }

    private static boolean isDexHeader(byte[] data) {
        return data != null && data.length >= 112
                && data[0] == 'd' && data[1] == 'e' && data[2] == 'x' && data[3] == '\n'
                && data[4] == '0' && data[5] == '3' && data[7] == 0;
    }

    private static String summarizeDexHeader(String name, long zipSize, byte[] head) {
        if (!isDexHeader(head)) return name + " (" + zipSize + " B, invalid/encrypted header)";
        ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
        String ver = new String(head, 4, 3, StandardCharsets.US_ASCII);
        return name + " (v" + ver + ", " + zipSize + " B, classes=" + b.getInt(96)
                + ", methods=" + b.getInt(88) + ", strings=" + b.getInt(56) + ")";
    }

    private static String dexString(byte[] data, ByteBuffer buf, int strSize, int strOff, int idx) {
        if (idx < 0 || idx >= strSize) return "";
        int idPos = strOff + idx * 4;
        if (idPos < 0 || idPos + 4 > data.length) return "";
        int sdataOff = buf.getInt(idPos);
        if (sdataOff < 0 || sdataOff >= data.length) return "";
        int pos = sdataOff;
        // Skip ULEB128 UTF-16 length
        for (int k = 0; k < 5 && pos < data.length; k++) {
            int b = data[pos++] & 0xff;
            if ((b & 0x80) == 0) break;
        }
        int start = pos;
        while (pos < data.length && data[pos] != 0 && pos - start < 1024) pos++;
        return new String(data, start, pos - start, StandardCharsets.UTF_8);
    }

    private static String dexType(byte[] data, ByteBuffer buf, int strSize, int strOff, int typeSize, int typeOff, int typeIdx) {
        if (typeIdx < 0 || typeIdx >= typeSize) return "";
        int tpos = typeOff + typeIdx * 4;
        if (tpos < 0 || tpos + 4 > data.length) return "";
        return dexString(data, buf, strSize, strOff, buf.getInt(tpos));
    }

    private static String readableDescriptor(String desc) {
        if (desc == null || desc.isEmpty()) return "";
        int arr = 0;
        while (arr < desc.length() && desc.charAt(arr) == '[') arr++;
        String core = desc.substring(arr);
        String out;
        if (core.startsWith("L") && core.endsWith(";") && core.length() >= 2) {
            out = core.substring(1, core.length() - 1).replace('/', '.');
        } else {
            out = core;
        }
        for (int i = 0; i < arr; i++) out += "[]";
        return out;
    }

    private static String dexAccess(int flags) {
        StringBuilder sb = new StringBuilder();
        if ((flags & 0x1) != 0) sb.append("public ");
        if ((flags & 0x2) != 0) sb.append("private ");
        if ((flags & 0x4) != 0) sb.append("protected ");
        if ((flags & 0x10) != 0) sb.append("final ");
        if ((flags & 0x200) != 0) sb.append("interface ");
        else if ((flags & 0x400) != 0) sb.append("abstract ");
        if ((flags & 0x4000) != 0) sb.append("enum ");
        return sb.toString();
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
