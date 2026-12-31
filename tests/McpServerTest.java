package dev.aiwolfie.alpineterm;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;

public class McpServerTest {
    public static void main(String[] args) throws Exception {
        // Note: org.json in android.jar is stubbed on host JVM; test the HTTP framing + server startup
        // and verify JSON-RPC behavior on-device / via opencode or JDK test.
        AlpineMcpServer mcp = new AlpineMcpServer(null);
        mcp.startEphemeral();
        try {
            assert mcp.port() > 0;
            // GET /mcp -> 405 Method Not Allowed
            HttpURLConnection getConn = (HttpURLConnection) new URL("http://127.0.0.1:" + mcp.port() + "/mcp").openConnection();
            getConn.setRequestMethod("GET");
            assert getConn.getResponseCode() == 405;
            getConn.disconnect();

            // DELETE /mcp -> 204 No Content
            HttpURLConnection delConn = (HttpURLConnection) new URL("http://127.0.0.1:" + mcp.port() + "/mcp").openConnection();
            delConn.setRequestMethod("DELETE");
            assert delConn.getResponseCode() == 204;
            delConn.disconnect();

            // Standalone /analyzer defaults to OFF (404), then serves 405/204 when enabled
            assert !mcp.analyzerEnabled();
            HttpURLConnection azOff = (HttpURLConnection) new URL("http://127.0.0.1:" + mcp.port() + "/analyzer").openConnection();
            azOff.setRequestMethod("GET");
            assert azOff.getResponseCode() == 404;
            azOff.disconnect();

            mcp.setAnalyzerEnabled(true);
            assert mcp.analyzerEnabled();
            HttpURLConnection azGet = (HttpURLConnection) new URL("http://127.0.0.1:" + mcp.port() + "/analyzer").openConnection();
            azGet.setRequestMethod("GET");
            assert azGet.getResponseCode() == 405;
            azGet.disconnect();

            HttpURLConnection azDel = (HttpURLConnection) new URL("http://127.0.0.1:" + mcp.port() + "/analyzer").openConnection();
            azDel.setRequestMethod("DELETE");
            assert azDel.getResponseCode() == 204;
            azDel.disconnect();

            // Unknown path -> 404 Not Found
            HttpURLConnection badPath = (HttpURLConnection) new URL("http://127.0.0.1:" + mcp.port() + "/other").openConnection();
            badPath.setRequestMethod("POST");
            assert badPath.getResponseCode() == 404;
            badPath.disconnect();
        } finally {
            mcp.stop();
        }
        assert McpRepoManager.builtinCatalog().size() == 47;
        assert "context7".equals(McpRepoManager.builtinCatalog().get(0).id);
        assert AlpineMcpServer.TOOL_COUNT == 30;
        assert AlpineMcpServer.ANALYZER_TOOL_COUNT == 5;
        java.util.List<String> urls = McpRepoManager.candidateUrls("https://github.com/example/mcp-repo");
        assert urls.contains("https://raw.githubusercontent.com/example/mcp-repo/HEAD/mcp-servers.json");
        assert McpRepoManager.candidateUrls("https://host.test/custom.json").get(0).equals("https://host.test/custom.json");
        testDumpAnalyzer();
        System.out.println("MCP HTTP and repo catalog checks passed");
    }

    private static void testDumpAnalyzer() throws Exception {
        java.nio.file.Path dump = java.nio.file.Files.createTempFile("dump-", ".cs");
        try {
            String sample = "// Namespace: Game.Combat\n"
                    + "public class PlayerController // TypeDefIndex: 42\n"
                    + "{\n"
                    + "\tpublic float health; // 0x48\n"
                    + "\t// RVA: 0x1A4B20 Offset: 0x1A4B20 VA: 0x1A4B20\n"
                    + "\tpublic void ApplyDamage(float amount) { }\n"
                    + "}\n";
            java.nio.file.Files.writeString(dump, sample);
            String sum = DumpAnalyzer.dumpSummary(dump.toFile());
            assert sum.contains("classes/ifaces 1") && sum.contains("PlayerController") : sum;
            String search = DumpAnalyzer.dumpSearch(dump.toFile(), "ApplyDamage", 10);
            assert search.contains("[PlayerController]") && search.contains("0x1A4B20") || search.contains("ApplyDamage") : search;
            String cls = DumpAnalyzer.classView(dump.toFile(), "PlayerController", 50);
            assert cls.contains("// Namespace: Game.Combat") && cls.contains("0x48") : cls;

            String xrefs = DumpAnalyzer.dumpXrefs(dump.toFile(), "PlayerController", 20);
            assert xrefs.contains("PlayerController") : xrefs;
            String offs = DumpAnalyzer.dumpOffsets(dump.toFile(), "ApplyDamage", 20);
            assert offs.contains("0x1A4B20") && offs.contains("[PlayerController]") : offs;

            // Minimal valid ELF64 LSB header for AArch64 (EM_AARCH64=183, ET_DYN=3)
            byte[] elf = new byte[64];
            elf[0] = 0x7f; elf[1] = 'E'; elf[2] = 'L'; elf[3] = 'F';
            elf[4] = 2; elf[5] = 1; elf[6] = 1;
            elf[16] = 3; elf[18] = (byte) 183;
            String elfOut = DumpAnalyzer.parseElfBytes("libgame.so", elf, "");
            assert elfOut.contains("ELF64 LSB") && elfOut.contains("ET_DYN") && elfOut.contains("AArch64") : elfOut;

            String strOut = DumpAnalyzer.stringsSearch(dump.toFile(), null, "Player", 5, 10);
            assert strOut.contains("PlayerController") : strOut;

            testDexAndAntiCheat();
        } finally {
            java.nio.file.Files.deleteIfExists(dump);
        }
    }

    private static void testDexAndAntiCheat() throws Exception {
        // Minimal valid DEX 035 with 2 strings, 1 type, 1 class_def, 1 method_id
        byte[] dex = buildMinimalDex("Lcom/example/AntiCheatGuard;", "checkTracerPid");
        java.nio.file.Path dexFile = java.nio.file.Files.createTempFile("classes-", ".dex");
        java.nio.file.Path packedFile = java.nio.file.Files.createTempFile("packed-", ".bin");
        java.nio.file.Path acFile = java.nio.file.Files.createTempFile("ac-", ".txt");
        try {
            java.nio.file.Files.write(dexFile, dex);
            String info = DumpAnalyzer.dexInspect(dexFile.toFile(), "", "dex_info", "", 20);
            assert info.contains("version 035") && info.contains("Strings: 2") && info.contains("Classes: 1") : info;

            String search = DumpAnalyzer.dexInspect(dexFile.toFile(), "", "dex_search", "AntiCheatGuard", 20);
            assert search.contains("com.example.AntiCheatGuard") && search.contains("checkTracerPid") : search;

            String dstr = DumpAnalyzer.dexInspect(dexFile.toFile(), "", "dex_strings", "TracerPid", 20);
            assert dstr.contains("checkTracerPid") : dstr;

            // Test XOR-masked embedded DEX detection
            byte[] xorBlob = new byte[128 + dex.length];
            for (int i = 0; i < dex.length; i++) xorBlob[128 + i] = (byte) (dex[i] ^ 0x5A);
            java.nio.file.Files.write(packedFile, xorBlob);
            String packedOut = DumpAnalyzer.scanPacked(packedFile.toFile(), "", 20);
            assert packedOut.contains("XOR-masked DEX") && packedOut.contains("key=0x5a") : packedOut;

            // Test anti-cheat / anti-debug / hook / root scanner
            java.nio.file.Files.writeString(acFile,
                    "TracerPid check via ptrace\nfrida-agent detected on 27042\nmagisk check\nlibanogs.so\n");
            String acOut = DumpAnalyzer.anticheatScan(acFile.toFile(), "", 50);
            assert acOut.contains("[ANTI_DEBUG]") && acOut.contains("ptrace") : acOut;
            assert acOut.contains("[HOOK_DETECTION]") && acOut.contains("frida-agent") : acOut;
            assert acOut.contains("[ROOT_ENV_CHECK]") && acOut.contains("magisk") : acOut;
            assert acOut.contains("[ANTICHEAT_PACKER]") && acOut.contains("libanogs") : acOut;
        } finally {
            java.nio.file.Files.deleteIfExists(dexFile);
            java.nio.file.Files.deleteIfExists(packedFile);
            java.nio.file.Files.deleteIfExists(acFile);
        }
    }

    private static byte[] buildMinimalDex(String typeDesc, String methodName) {
        byte[] s0 = encodeMutf8String(typeDesc);
        byte[] s1 = encodeMutf8String(methodName);
        int headerSize = 112;
        int strIdsOff = headerSize;      // 2 * 4 = 8 bytes
        int typeIdsOff = strIdsOff + 8;  // 1 * 4 = 4 bytes
        int methodIdsOff = typeIdsOff + 4; // 1 * 8 = 8 bytes
        int classDefsOff = methodIdsOff + 8; // 1 * 32 = 32 bytes
        int s0Off = classDefsOff + 32;
        int s1Off = s0Off + s0.length;
        int total = s1Off + s1.length;

        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(total).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'d', 'e', 'x', '\n', '0', '3', '5', 0});
        b.putInt(32, total);
        b.putInt(36, headerSize);
        b.putInt(40, 0x12345678);
        b.putInt(56, 2); b.putInt(60, strIdsOff);
        b.putInt(64, 1); b.putInt(68, typeIdsOff);
        b.putInt(88, 1); b.putInt(92, methodIdsOff);
        b.putInt(96, 1); b.putInt(100, classDefsOff);
        b.putInt(strIdsOff, s0Off);
        b.putInt(strIdsOff + 4, s1Off);
        b.putInt(typeIdsOff, 0);
        b.putShort(methodIdsOff, (short) 0);
        b.putInt(methodIdsOff + 4, 1);
        b.putInt(classDefsOff, 0);     // class_idx = 0
        b.putInt(classDefsOff + 4, 1); // ACC_PUBLIC
        b.putInt(classDefsOff + 8, -1);
        b.position(s0Off); b.put(s0);
        b.position(s1Off); b.put(s1);
        return b.array();
    }

    private static byte[] encodeMutf8String(String s) {
        byte[] utf = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] out = new byte[1 + utf.length + 1];
        out[0] = (byte) Math.min(127, s.length());
        System.arraycopy(utf, 0, out, 1, utf.length);
        return out;
    }
}
