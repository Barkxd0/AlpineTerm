package dev.aiwolfie.alpineterm;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Loopback HTTP proxy gateway whose upstream exit can be swapped without restarting the guest.
 * Supports HTTP/HTTPS proxies (with optional Basic auth) and SOCKS5 proxies (with optional
 * user/pass), and drains old-generation connections on upstream rotation.
 */
final class EgressProxy {
    static final int PORT_START = 18080;
    static final int PORT_END = 18120;
    private int port = -1;

    static final class Upstream {
        final boolean socks;
        final boolean tls;
        final String host;
        final int port;
        final String user;
        final String pass;

        Upstream(boolean socks, boolean tls, String host, int port, String user, String pass) {
            this.socks = socks;
            this.tls = tls;
            this.host = host;
            this.port = port;
            this.user = user;
            this.pass = pass;
        }
    }

    private static final class ConnEntry {
        final long gen;
        final Socket client;
        volatile Socket target;
        volatile long lastActivityMs;

        ConnEntry(long gen, Socket client) {
            this.gen = gen;
            this.client = client;
            this.lastActivityMs = System.currentTimeMillis();
        }

        void touch() {
            lastActivityMs = System.currentTimeMillis();
        }

        void closeBoth() {
            closeQuietly(target);
            closeQuietly(client);
        }
    }

    private ServerSocket server;
    private Thread acceptThread;
    private volatile Upstream upstream;
    private volatile boolean upstreamRequired;
    void requireUpstream(boolean required) { upstreamRequired = required; }
    private final AtomicLong generation = new AtomicLong(0);
    private final AtomicLong nextConnId = new AtomicLong(0);
    private final ConcurrentHashMap<Long, ConnEntry> activeConns = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newCachedThreadPool(new java.util.concurrent.ThreadFactory() {
        private final AtomicInteger next = new AtomicInteger();

        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "alpine-egress-" + next.incrementAndGet());
            t.setDaemon(true);
            return t;
        }
    });

    static Upstream asSocks5(Upstream spec) {
        if (spec == null) return null;
        return spec.socks ? spec : new Upstream(true, false, spec.host, spec.port > 0 ? spec.port : 1080, spec.user, spec.pass);
    }

    static String toSocks5Url(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) return value;
        if (value.regionMatches(true, 0, "http://", 0, 7)) {
            return "socks5://" + value.substring(7);
        }
        if (!value.contains("://")) {
            return "socks5://" + value;
        }
        return value;
    }

    private static String normalizeRawUrl(String value) {
        if (value.contains("://")) return value;
        String authority = value;
        int slash = authority.indexOf('/');
        if (slash >= 0) authority = authority.substring(0, slash);
        int colon = authority.lastIndexOf(':');
        if (colon > authority.lastIndexOf(']')) {
            String portStr = authority.substring(colon + 1);
            if ("1080".equals(portStr) || "1081".equals(portStr)
                    || "9050".equals(portStr) || "9150".equals(portStr)) {
                return "socks5://" + value;
            }
        }
        return "http://" + value;
    }

    static Upstream parse(String raw) throws IOException {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) throw new IOException("Empty proxy URL");
        String normalized = normalizeRawUrl(value);
        URI uri;
        try {
            uri = new URI(normalized);
        } catch (Exception e) {
            throw new IOException("Invalid proxy URL");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
        boolean socks;
        boolean tls = false;
        if (scheme.equals("socks5") || scheme.equals("socks5h") || scheme.equals("socks")) {
            socks = true;
        } else if (scheme.equals("http")) {
            socks = false;
        } else if (scheme.equals("https")) {
            socks = false;
            tls = true;
        } else {
            throw new IOException("Unsupported proxy scheme '" + scheme + "' (use http://, https://, or socks5://)");
        }
        String host = uri.getHost();
        if (host == null || host.isEmpty()) throw new IOException("Proxy URL has no host");
        int port = uri.getPort();
        if (port == 0) throw new IOException("Proxy port cannot be zero");
        if (port < 0) port = socks ? 1080 : (tls ? 443 : 80);
        if (port > 65535) throw new IOException("Proxy port out of range: " + port);
        String user = null;
        String pass = "";
        String info = uri.getRawUserInfo();
        if (info != null && !info.isEmpty()) {
            int colon = info.indexOf(':');
            try {
                if (colon >= 0) {
                    user = URLDecoder.decode(info.substring(0, colon).replace("+", "%2B"), "UTF-8");
                    pass = URLDecoder.decode(info.substring(colon + 1).replace("+", "%2B"), "UTF-8");
                } else {
                    user = URLDecoder.decode(info.replace("+", "%2B"), "UTF-8");
                }
            } catch (Exception e) {
                throw new IOException("Invalid proxy credentials");
            }
        }
        return new Upstream(socks, tls, host, port, user, pass);
    }

    synchronized void start() throws IOException {
        if (server != null && !server.isClosed()) return;
        IOException last = null;
        for (int candidate = PORT_START; candidate <= PORT_END; candidate++) {
            ServerSocket ss = new ServerSocket();
            ss.setReuseAddress(true);
            try {
                ss.bind(new InetSocketAddress("127.0.0.1", candidate));
            } catch (IOException e) {
                try { ss.close(); } catch (IOException ignored) {}
                if (e instanceof java.net.BindException) {
                    last = e;
                    continue;
                }
                throw e;
            }
            server = ss;
            port = candidate;
            acceptThread = new Thread(this::acceptLoop, "alpine-egress-accept");
            acceptThread.setDaemon(true);
            acceptThread.start();
            return;
        }
        throw last == null ? new IOException("No loopback proxy port available") : last;
    }

    synchronized void startEphemeral() throws IOException {
        if (server != null && !server.isClosed()) return;
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress("127.0.0.1", 0));
        server = ss;
        port = ss.getLocalPort();
        acceptThread = new Thread(this::acceptLoop, "alpine-egress-probe-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    synchronized void stop() {
        ServerSocket ss = server;
        server = null;
        port = -1;
        if (ss != null) {
            try { ss.close(); } catch (IOException ignored) {}
        }
        for (ConnEntry entry : activeConns.values()) {
            entry.closeBoth();
        }
        activeConns.clear();
        pool.shutdownNow();
    }

    int port() {
        return port;
    }

    void setUpstream(Upstream next) {
        upstream = next;
        long currentGen = generation.incrementAndGet();
        reapOldIdle(currentGen, 100L);
    }

    /** Closes idle old-generation tunnels immediately, waits briefly, then closes any remaining ones. */
    void drainOld(long waitMs) {
        long currentGen = generation.get();
        reapOldIdle(currentGen, 0L);
        if (waitMs > 0) {
            long deadline = System.currentTimeMillis() + waitMs;
            while (System.currentTimeMillis() < deadline && hasOld(currentGen)) {
                try { Thread.sleep(25); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
            }
        }
        for (Map.Entry<Long, ConnEntry> item : activeConns.entrySet()) {
            if (item.getValue().gen < currentGen) {
                item.getValue().closeBoth();
                activeConns.remove(item.getKey());
            }
        }
    }

    private boolean hasOld(long currentGen) {
        for (ConnEntry entry : activeConns.values()) {
            if (entry.gen < currentGen) return true;
        }
        return false;
    }

    private void reapOldIdle(long currentGen, long idleMs) {
        long now = System.currentTimeMillis();
        for (Map.Entry<Long, ConnEntry> item : activeConns.entrySet()) {
            ConnEntry entry = item.getValue();
            if (entry.gen < currentGen && now - entry.lastActivityMs >= idleMs) {
                entry.closeBoth();
                activeConns.remove(item.getKey());
            }
        }
    }

    Upstream getUpstream() {
        return upstream;
    }

    /** Verifies TCP/TLS/handshake reachability to the route before running full CLI probes. */
    static void testConnect(String host, int port, Upstream route, int timeoutMs) throws IOException {
        Socket socket = null;
        try {
            socket = connectRoute(host, port, route, timeoutMs);
        } finally {
            closeQuietly(socket);
        }
    }

    private void acceptLoop() {
        while (true) {
            ServerSocket ss = server;
            if (ss == null || ss.isClosed()) return;
            try {
                Socket client = ss.accept();
                pool.execute(() -> handle(client));
            } catch (IOException e) {
                if (server == null || server.isClosed()) return;
            } catch (RuntimeException e) {
                if (server == null || server.isClosed()) return;
            }
        }
    }

    private void handle(Socket client) {
        long connId = nextConnId.incrementAndGet();
        long gen = generation.get();
        Upstream route = upstream;
        ConnEntry entry = new ConnEntry(gen, client);
        activeConns.put(connId, entry);
        Socket target = null;
        try {
            client.setSoTimeout(30_000);
            client.setTcpNoDelay(true);
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();
            if (route == null && upstreamRequired) {
                writeError(out,503,"Selected route unavailable");
                return;
            }
            byte[] headBytes = readHead(in, 65536);
            if (headBytes == null) return;
            entry.touch();
            String head = new String(headBytes, StandardCharsets.ISO_8859_1);
            int lineEnd = head.indexOf("\r\n");
            if (lineEnd <= 0) {
                writeError(out, 400, "Bad Request");
                return;
            }
            String requestLine = head.substring(0, lineEnd);
            String[] parts = requestLine.split(" ");
            if (parts.length < 3) {
                writeError(out, 400, "Bad Request");
                return;
            }
            String method = parts[0];
            String targetValue = parts[1];
            String version = parts[2];

            if ("CONNECT".equalsIgnoreCase(method)) {
                String[] hostPort = splitHostPort(targetValue, 443);
                target = connectRoute(hostPort[0], Integer.parseInt(hostPort[1]), route, 15_000);
                entry.target = target;
                target.setSoTimeout(0);
                target.setTcpNoDelay(true);
                out.write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                out.flush();
                client.setSoTimeout(0);
                tunnel(client, target, entry);
                return;
            }

            URI uri;
            try {
                uri = new URI(targetValue);
            } catch (Exception e) {
                writeError(out, 400, "Bad Request");
                return;
            }
            if (!uri.isAbsolute() || uri.getHost() == null) {
                writeError(out, 400, "Proxy requires an absolute http URL");
                return;
            }
            String host = uri.getHost();
            int port = uri.getPort() > 0 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
            boolean useHttpUpstreamForward = route != null && !route.socks;
            if (useHttpUpstreamForward) {
                target = connectUpstreamSocket(route, 15_000);
            } else {
                target = connectRoute(host, port, route, 15_000);
            }
            entry.target = target;
            target.setSoTimeout(120_000);
            target.setTcpNoDelay(true);

            StringBuilder rebuilt = new StringBuilder();
            String path = uri.getRawPath();
            if (path == null || path.isEmpty()) path = "/";
            if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
            String requestTarget = useHttpUpstreamForward ? targetValue : path;
            String newLine = method + " " + requestTarget + " " + version;
            rebuilt.append(newLine).append("\r\n");
            String[] headerLines = head.substring(lineEnd + 2).split("\r\n");
            boolean hasHost = false;
            boolean chunked = false;
            long contentLength = -1;
            StringBuilder forward = new StringBuilder();
            for (String line : headerLines) {
                if (line.isEmpty()) continue;
                int colon = line.indexOf(':');
                String name = colon > 0 ? line.substring(0, colon).trim().toLowerCase(java.util.Locale.ROOT) : "";
                if (name.equals("proxy-connection") || name.equals("proxy-authorization")
                        || name.equals("connection") || name.equals("keep-alive")) continue;
                if (name.equals("host")) hasHost = true;
                if (name.equals("transfer-encoding") && line.toLowerCase(java.util.Locale.ROOT).contains("chunked"))
                    chunked = true;
                if (name.equals("content-length")) {
                    try { contentLength = Long.parseLong(line.substring(colon + 1).trim()); } catch (Exception ignored) {}
                }
                forward.append(line).append("\r\n");
            }
            if (!hasHost) {
                rebuilt.append("Host: ").append(host);
                if (uri.getPort() > 0) rebuilt.append(":").append(port);
                rebuilt.append("\r\n");
            }
            if (useHttpUpstreamForward && route.user != null) {
                String token = java.util.Base64.getEncoder().encodeToString(
                        (route.user + ":" + route.pass).getBytes(StandardCharsets.UTF_8));
                rebuilt.append("Proxy-Authorization: Basic ").append(token).append("\r\n");
            }
            rebuilt.append("Connection: close\r\n");
            rebuilt.append(forward);
            rebuilt.append("\r\n");
            OutputStream upOut = target.getOutputStream();
            upOut.write(rebuilt.toString().getBytes(StandardCharsets.ISO_8859_1));
            if (contentLength > 0) {
                byte[] buf = new byte[16384];
                long left = contentLength;
                while (left > 0) {
                    int n = in.read(buf, 0, (int) Math.min(buf.length, left));
                    if (n < 0) break;
                    entry.touch();
                    upOut.write(buf, 0, n);
                    left -= n;
                }
            } else if (chunked) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    entry.touch();
                    upOut.write(buf, 0, n);
                    if (new String(buf, 0, n, StandardCharsets.ISO_8859_1).endsWith("0\r\n\r\n")) break;
                }
            }
            upOut.flush();
            InputStream upIn = target.getInputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = upIn.read(buf)) > 0) {
                entry.touch();
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (IOException | RuntimeException ignored) {
        } finally {
            activeConns.remove(connId);
            closeQuietly(target);
            closeQuietly(client);
        }
    }

    private static String[] splitHostPort(String value, int defaultPort) {
        String host = value;
        int port = defaultPort;
        if (value.startsWith("[")) {
            int end = value.indexOf(']');
            if (end > 0) {
                host = value.substring(1, end);
                if (end + 1 < value.length() && value.charAt(end + 1) == ':') {
                    try { port = Integer.parseInt(value.substring(end + 2)); } catch (Exception ignored) {}
                }
            }
        } else {
            int colon = value.lastIndexOf(':');
            if (colon > 0 && value.indexOf(':') == colon) {
                host = value.substring(0, colon);
                try { port = Integer.parseInt(value.substring(colon + 1)); } catch (Exception ignored) {}
            }
        }
        return new String[]{host, String.valueOf(port)};
    }

    private static Socket connectUpstreamSocket(Upstream route, int timeoutMs) throws IOException {
        Socket socket = connect(route.host, route.port, timeoutMs);
        try {
            socket.setSoTimeout(timeoutMs);
            if (route.tls) {
                SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault())
                        .createSocket(socket, route.host, route.port, true);
                javax.net.ssl.SSLParameters params = ssl.getSSLParameters();
                params.setEndpointIdentificationAlgorithm("HTTPS");
                ssl.setSSLParameters(params);
                ssl.startHandshake();
                return ssl;
            }
            return socket;
        } catch (IOException e) {
            closeQuietly(socket);
            throw e;
        }
    }

    private static Socket connectRoute(String host, int port, Upstream route, int timeoutMs) throws IOException {
        if (route == null) return connect(host, port, timeoutMs);
        Socket socket = connectUpstreamSocket(route, timeoutMs);
        try {
            if (route.socks) {
                socks5Handshake(socket, host, port, route);
            } else {
                httpConnectHandshake(socket, host, port, route);
            }
            return socket;
        } catch (IOException e) {
            closeQuietly(socket);
            throw e;
        }
    }

    private static Socket connect(String host, int port, int timeoutMs) throws IOException {
        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), timeoutMs);
        return socket;
    }

    private static void httpConnectHandshake(Socket socket, String host, int port, Upstream route) throws IOException {
        OutputStream out = socket.getOutputStream();
        InputStream in = socket.getInputStream();
        StringBuilder sb = new StringBuilder();
        sb.append("CONNECT ").append(host).append(":").append(port).append(" HTTP/1.1\r\n");
        sb.append("Host: ").append(host).append(":").append(port).append("\r\n");
        if (route.user != null) {
            String token = java.util.Base64.getEncoder().encodeToString(
                    (route.user + ":" + route.pass).getBytes(StandardCharsets.UTF_8));
            sb.append("Proxy-Authorization: Basic ").append(token).append("\r\n");
        }
        sb.append("Proxy-Connection: keep-alive\r\n\r\n");
        out.write(sb.toString().getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
        byte[] head = readHead(in, 32768);
        if (head == null) throw new IOException("Proxy closed during CONNECT");
        String first = new String(head, StandardCharsets.ISO_8859_1);
        int end = first.indexOf("\r\n");
        if (end > 0) first = first.substring(0, end);
        String[] parts = first.split(" ");
        if (parts.length < 2 || !parts[1].startsWith("2")) {
            throw new IOException("Proxy CONNECT refused: " + first);
        }
    }

    private static void socks5Handshake(Socket socket, String host, int port, Upstream route) throws IOException {
        OutputStream out = socket.getOutputStream();
        InputStream in = socket.getInputStream();
        boolean auth = route.user != null;
        if (auth) out.write(new byte[]{5, 2, 0, 2});
        else out.write(new byte[]{5, 1, 0});
        out.flush();
        byte[] reply = readExactly(in, 2);
        if (reply[0] != 5) throw new IOException("Not a SOCKS5 proxy");
        if (reply[1] == 2) {
            if (!auth) throw new IOException("SOCKS5 proxy requires credentials");
            byte[] u = route.user.getBytes(StandardCharsets.UTF_8);
            byte[] p = route.pass.getBytes(StandardCharsets.UTF_8);
            if (u.length > 255 || p.length > 255) throw new IOException("SOCKS5 credentials too long");
            ByteArrayOutputStream authMsg = new ByteArrayOutputStream();
            authMsg.write(1);
            authMsg.write(u.length);
            authMsg.write(u);
            authMsg.write(p.length);
            authMsg.write(p);
            out.write(authMsg.toByteArray());
            out.flush();
            byte[] ar = readExactly(in, 2);
            if (ar[1] != 0) throw new IOException("SOCKS5 authentication failed");
        } else if (reply[1] != 0) {
            throw new IOException("SOCKS5 proxy offered no supported auth method");
        }
        ByteArrayOutputStream req = new ByteArrayOutputStream();
        req.write(5);
        req.write(1);
        req.write(0);
        byte[] ipv4 = parseIpv4(host);
        byte[] ipv6 = ipv4 == null ? parseIpv6(host) : null;
        if (ipv4 != null) {
            req.write(1);
            req.write(ipv4);
        } else if (ipv6 != null) {
            req.write(4);
            req.write(ipv6);
        } else {
            byte[] name = host.getBytes(StandardCharsets.UTF_8);
            if (name.length > 255) throw new IOException("Host name too long for SOCKS5");
            req.write(3);
            req.write(name.length);
            req.write(name);
        }
        req.write((port >> 8) & 0xff);
        req.write(port & 0xff);
        out.write(req.toByteArray());
        out.flush();
        byte[] head = readExactly(in, 4);
        if (head[0] != 5) throw new IOException("Bad SOCKS5 reply");
        if (head[1] != 0) throw new IOException("SOCKS5 connect failed (code " + (head[1] & 0xff) + ")");
        int addrLen;
        switch (head[3] & 0xff) {
            case 1: addrLen = 4; break;
            case 4: addrLen = 16; break;
            case 3:
                byte[] ln = readExactly(in, 1);
                addrLen = ln[0] & 0xff;
                break;
            default: throw new IOException("Bad SOCKS5 address type");
        }
        readExactly(in, addrLen + 2);
    }

    private static byte[] parseIpv4(String host) {
        String[] parts = host.split("\\.");
        if (parts.length != 4) return null;
        byte[] out = new byte[4];
        try {
            for (int i = 0; i < 4; i++) {
                int v = Integer.parseInt(parts[i]);
                if (v < 0 || v > 255) return null;
                out[i] = (byte) v;
            }
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }

    private static byte[] parseIpv6(String host) {
        if (!host.contains(":")) return null;
        try {
            return java.net.InetAddress.getByName(host).getAddress();
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] readExactly(InputStream in, int count) throws IOException {
        byte[] out = new byte[count];
        int got = 0;
        while (got < count) {
            int n = in.read(out, got, count - got);
            if (n < 0) throw new IOException("Unexpected end of stream");
            got += n;
        }
        return out;
    }

    private static byte[] readHead(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int state = 0;
        while (buf.size() < limit) {
            int b = in.read();
            if (b < 0) return buf.size() == 0 ? null : buf.toByteArray();
            buf.write(b);
            if (state == 0 && b == '\r') state = 1;
            else if (state == 1 && b == '\n') state = 2;
            else if (state == 2 && b == '\r') state = 3;
            else if (state == 3 && b == '\n') return buf.toByteArray();
            else state = (b == '\r') ? 1 : 0;
        }
        return buf.toByteArray();
    }

    private static void tunnel(Socket client, Socket target, ConnEntry entry) {
        Thread up = new Thread(() -> {
            try {
                copy(target.getInputStream(), client.getOutputStream(), entry);
                try { client.shutdownOutput(); } catch (IOException ignored) {}
            } catch (IOException ignored) {
            }
        }, "alpine-egress-up");
        up.setDaemon(true);
        up.start();
        try {
            copy(client.getInputStream(), target.getOutputStream(), entry);
            try { target.shutdownOutput(); } catch (IOException ignored) {}
        } catch (IOException ignored) {
        }
        try { up.join(); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
    }

    private static void copy(InputStream in, OutputStream out, ConnEntry entry) throws IOException {
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            entry.touch();
            out.write(buf, 0, n);
            out.flush();
        }
    }

    private static void writeError(OutputStream out, int code, String text) {
        try {
            String body = text + "\n";
            out.write(("HTTP/1.1 " + code + " " + text + "\r\nContent-Length: " + body.length()
                    + "\r\nConnection: close\r\n\r\n" + body).getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
        } catch (IOException ignored) {
        }
    }

    private static void closeQuietly(Socket socket) {
        if (socket == null) return;
        try { socket.close(); } catch (IOException ignored) {}
    }
}
