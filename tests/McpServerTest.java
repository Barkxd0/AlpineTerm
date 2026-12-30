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
        assert McpRepoManager.builtinCatalog().size() == 41;
        assert "context7".equals(McpRepoManager.builtinCatalog().get(0).id);
        assert AlpineMcpServer.TOOL_COUNT == 29;
        assert AlpineMcpServer.ANALYZER_TOOL_COUNT == 3;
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

            // Minimal valid ELF64 LSB header for AArch64 (EM_AARCH64=183, ET_DYN=3)
            byte[] elf = new byte[64];
            elf[0] = 0x7f; elf[1] = 'E'; elf[2] = 'L'; elf[3] = 'F';
            elf[4] = 2; elf[5] = 1; elf[6] = 1;
            elf[16] = 3; elf[18] = (byte) 183;
            String elfOut = DumpAnalyzer.parseElfBytes("libgame.so", elf, "");
            assert elfOut.contains("ELF64 LSB") && elfOut.contains("ET_DYN") && elfOut.contains("AArch64") : elfOut;

            String strOut = DumpAnalyzer.stringsSearch(dump.toFile(), null, "Player", 5, 10);
            assert strOut.contains("PlayerController") : strOut;
        } finally {
            java.nio.file.Files.deleteIfExists(dump);
        }
    }
}
