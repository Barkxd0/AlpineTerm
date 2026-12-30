package dev.aiwolfie.alpineterm;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class EgressTest {
    public static void main(String[] args) throws Exception {
        // Classification checks (including CSI private sequences like \x1b[?25h).
        assert EgressManager.classify(0, "\u001B[?25hWC_OK\n") == EgressManager.Usage.WORKS;
        assert EgressManager.classify(0, "> build\n\u001B[?2026h\u001B[32mWC_OK\u001B[0m\n") == EgressManager.Usage.WORKS;
        assert EgressManager.classify(1, "WC_OK\n") == EgressManager.Usage.UNVERIFIED;
        assert EgressManager.classify(0, "Reply with exactly WC_OK and nothing else.\nerror") == EgressManager.Usage.UNVERIFIED;
        assert EgressManager.classify(1, "FreeUsageLimitError: free usage limit reached") == EgressManager.Usage.QUOTA;
        assert EgressManager.classify(1, "403 Forbidden: FreeTierError") == EgressManager.Usage.NON_IP;
        assert EgressManager.classify(1, "Cloudflare error 1020: Access denied") == EgressManager.Usage.IP_BLOCKED;
        assert EgressManager.isQuotaText("HTTP 429 Too Many Requests: rate limit exceeded");
        assert EgressManager.isQuotaText("FreeUsageLimitError: daily free limit reached");
        assert !EgressManager.isQuotaText("SyntaxError: unexpected token");

        // Proxy URL parsing and {session} template validation.
        EgressProxy.Upstream https = EgressProxy.parse("https://alice:s3cret@proxy.example:8443");
        assert !https.socks && https.tls && https.port == 8443 && "alice".equals(https.user);
        EgressProxy.Upstream socks = EgressProxy.parse("socks5://127.0.0.1:9050");
        assert socks.socks && !socks.tls && socks.port == 9050;

        List<String> pool = Arrays.asList(
                "http://user-session-{session}:pass@gw.example:8000",
                "socks5://127.0.0.1:9050");
        assert EgressManager.acceptsCandidate(pool, "http://user-session-alpine-1:pass@gw.example:8000");
        assert !EgressManager.acceptsCandidate(pool, "http://user-session-bad/path:pass@gw.example:8000");
        assert EgressManager.acceptsCandidate(pool, "socks5://127.0.0.1:9050");
        assert !EgressManager.acceptsCandidate(Collections.singletonList("socks5://127.0.0.1:9050"), "http://other:80");

        // Ephemeral gateway + old-generation connection draining.
        ServerSocket echo = new ServerSocket();
        echo.bind(new InetSocketAddress("127.0.0.1", 0));
        int echoPort = echo.getLocalPort();
        Thread serverThread = new Thread(() -> {
            try (Socket s = echo.accept()) {
                byte[] buf = new byte[64];
                int n = s.getInputStream().read(buf);
                if (n > 0) {
                    s.getOutputStream().write(buf, 0, n);
                    s.getOutputStream().flush();
                }
                Thread.sleep(5000);
            } catch (Exception ignored) {
            }
        });
        serverThread.setDaemon(true);
        serverThread.start();

        EgressProxy gw = new EgressProxy();
        gw.startEphemeral();
        try {
            assert gw.port() > 0;
            Socket client = new Socket("127.0.0.1", gw.port());
            client.setSoTimeout(3000);
            OutputStream out = client.getOutputStream();
            out.write(("CONNECT 127.0.0.1:" + echoPort + " HTTP/1.1\r\nHost: 127.0.0.1:" + echoPort + "\r\n\r\n")
                    .getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            InputStream in = client.getInputStream();
            byte[] reply = new byte[128];
            int n = in.read(reply);
            String head = new String(reply, 0, n, StandardCharsets.ISO_8859_1);
            assert head.startsWith("HTTP/1.1 200");
            out.write("ping".getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
            int rn = in.read(reply);
            assert rn == 4 && "ping".equals(new String(reply, 0, rn, StandardCharsets.ISO_8859_1));

            // Rotate upstream and drain old generation: the old tunnel must close promptly.
            gw.setUpstream(EgressProxy.parse("http://127.0.0.1:1"));
            gw.drainOld(150);
            int eof = in.read(reply);
            assert eof == -1;
            client.close();
        } finally {
            gw.stop();
            echo.close();
        }

        // WARP endpoint rotation, trace parsing, and distinct-IP checks.
        List<String> eps0 = WarpTunnel.candidateEndpoints("162.159.192.10", 0);
        List<String> eps1 = WarpTunnel.candidateEndpoints("162.159.192.10", 1);
        assert eps0.size() >= 10 && !eps0.get(0).equals(eps1.get(0));
        assert eps0.contains("162.159.192.10:2408") && eps0.contains("162.159.192.10:500");

        String[] trace = WarpTunnel.parseTrace("fl=123f1\nip=104.28.242.145\ncolo=SIN\nwarp=plus\n");
        assert trace != null && "104.28.242.145".equals(trace[0]) && "SIN".equals(trace[1]);
        assert WarpTunnel.parseTrace("colo=SIN\n") == null;

        assert WarpTunnel.isDistinctExitIp("", "104.28.242.145");
        assert !WarpTunnel.isDistinctExitIp("104.28.242.145", "104.28.242.145");
        assert WarpTunnel.isDistinctExitIp("104.28.242.145", "104.28.210.145");

        // Bare host:port normalization and http:// -> socks5:// fallback helpers.
        EgressProxy.Upstream bareSocks = EgressProxy.parse("145.220.227.25:1080");
        assert bareSocks.socks && !bareSocks.tls && "145.220.227.25".equals(bareSocks.host) && bareSocks.port == 1080;
        EgressProxy.Upstream bareHttp = EgressProxy.parse("1.2.3.4:8080");
        assert !bareHttp.socks && !bareHttp.tls && "1.2.3.4".equals(bareHttp.host) && bareHttp.port == 8080;
        EgressProxy.Upstream fallbackSocks = EgressProxy.asSocks5(bareHttp);
        assert fallbackSocks.socks && !fallbackSocks.tls && "1.2.3.4".equals(fallbackSocks.host) && fallbackSocks.port == 8080;
        assert "socks5://145.220.227.25:1080".equals(EgressProxy.toSocks5Url("http://145.220.227.25:1080"));
        assert "socks5://145.220.227.25:1080".equals(EgressProxy.toSocks5Url("145.220.227.25:1080"));
        assert EgressManager.acceptsCandidate(
                Collections.singletonList("http://145.220.227.25:1080"),
                "socks5://145.220.227.25:1080");

        System.out.println("Egress checks passed");
    }
}
