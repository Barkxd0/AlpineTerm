package dev.aiwolfie.alpineterm;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Userspace Cloudflare WARP WireGuard client ({@code libwarpproxy.so}) that exposes a local
 * SOCKS5/HTTP tunnel without root, TUN devices, or modifying Android's VPN routing.
 */
final class WarpTunnel {
    private static final String TAG = "AlpineWARP";
    private static final String REG_URL = "https://api.cloudflareclient.com/v0a2158/reg";
    private static final String KEY_PRIV = "warp_priv";
    private static final String KEY_PEER = "warp_peer";
    private static final String KEY_ENDPOINT = "warp_endpoint";
    private static final String KEY_V4 = "warp_v4";
    private static final String KEY_PORT = "warp_port";
    private static final String KEY_EP_CURSOR = "warp_ep_cursor";
    private static final String KEY_LAST_IP = "warp_last_ip";
    private static final String KEY_LAST_COLO = "warp_last_colo";
    private static final String KEY_COOLDOWN = "warp_cooldown_until";
    private static final long RATE_LIMIT_COOLDOWN_MS = 60_000L;
    private static final String[] ANYCAST_ENDPOINTS = {
            "162.159.192.2:2408",
            "162.159.195.1:2408",
            "188.114.97.1:2408",
            "162.159.192.1:2408",
            "162.159.195.2:2408",
            "162.159.192.5:2408",
            "162.159.195.5:2408",
            "162.159.192.2:500",
            "188.114.97.2:2408",
            "162.159.192.7:2408"
    };

    private static WarpTunnel instance;

    private Process process;
    private int port = -1;

    private WarpTunnel() {}

    static synchronized WarpTunnel get() {
        if (instance == null) instance = new WarpTunnel();
        return instance;
    }

    private static File binary(Context context) {
        return new File(context.getApplicationInfo().nativeLibraryDir, "libwarpproxy.so");
    }

    static boolean isSupported(Context context) {
        return binary(context).canExecute();
    }

    synchronized int activePort() {
        return (process != null && process.isAlive() && port > 0) ? port : -1;
    }

    synchronized void stop() {
        port = -1;
        Process p = process;
        process = null;
        if (p != null) {
            try { p.destroy(); } catch (Throwable ignored) {}
            try {
                if (p.isAlive()) p.destroyForcibly();
            } catch (Throwable ignored) {}
        }
    }

    synchronized EgressProxy.Upstream start(Context context, boolean fresh) throws IOException {
        return start(context, fresh, false);
    }

    synchronized EgressProxy.Upstream start(Context context, boolean fresh, boolean rotateEndpoint) throws IOException {
        Context app = context.getApplicationContext();
        File bin = binary(app);
        if (!bin.canExecute()) {
            throw new IOException("Missing WARP proxy binary: " + bin.getAbsolutePath());
        }
        if (!fresh && !rotateEndpoint && process != null && process.isAlive() && port > 0) {
            return new EgressProxy.Upstream(true, false, "127.0.0.1", port, null, null);
        }

        SharedPreferences prefs = app.getSharedPreferences(OpenCodePatch.PREFS, Context.MODE_PRIVATE);
        if (fresh || !hasSavedConfig(prefs)) {
            try {
                register(bin, prefs);
            } catch (IOException regErr) {
                // On rate-limit (429) or transient registration error, keep rotating across saved credentials.
                if (!hasSavedConfig(prefs)) throw regErr;
                Log.w(TAG, "WARP registration skipped (" + regErr.getMessage() + "); rotating endpoint");
            }
        }

        String priv = prefs.getString(KEY_PRIV, "");
        String peer = prefs.getString(KEY_PEER, "");
        String endpoint = prefs.getString(KEY_ENDPOINT, "");
        String v4 = prefs.getString(KEY_V4, "172.16.0.2");
        if (priv.isEmpty() || peer.isEmpty() || endpoint.isEmpty()) {
            throw new IOException("WARP registration did not return peer config.");
        }

        String regIp = endpoint;
        int colon = endpoint.lastIndexOf(':');
        if (colon > 0) regIp = endpoint.substring(0, colon);

        int cursor = prefs.getInt(KEY_EP_CURSOR, 0);
        if (rotateEndpoint) cursor++;
        List<String> candidates = candidateEndpoints(regIp, cursor);
        if (rotateEndpoint && candidates.size() > 1) {
            String first = candidates.get(0);
            if (first.equals(endpoint)) {
                candidates.remove(0);
                candidates.add(first);
            }
        }

        IOException lastErr = null;
        int tried = 0;
        for (int idx = 0; idx < candidates.size() && tried < 6; idx++) {
            String ep = candidates.get(idx);
            tried++;
            try {
                int boundPort = launchTunnel(bin, priv, peer, ep, v4);
                prefs.edit()
                        .putString(KEY_ENDPOINT, ep)
                        .putInt(KEY_EP_CURSOR, (cursor + idx) % ANYCAST_ENDPOINTS.length)
                        .apply();
                return new EgressProxy.Upstream(true, false, "127.0.0.1", boundPort, null, null);
            } catch (IOException e) {
                lastErr = e;
                Log.w(TAG, "WARP connect failed on " + ep + ": " + e.getMessage());
            }
        }
        throw lastErr == null ? new IOException("Could not start WARP tunnel.") : lastErr;
    }

    static List<String> candidateEndpoints(String registeredIp, int cursor) {
        Set<String> ordered = new LinkedHashSet<>();
        int n = ANYCAST_ENDPOINTS.length;
        int start = ((cursor % n) + n) % n;
        for (int i = 0; i < n; i++) {
            ordered.add(ANYCAST_ENDPOINTS[(start + i) % n]);
        }
        if (registeredIp != null && !registeredIp.trim().isEmpty()) {
            String ip = registeredIp.trim();
            for (String p : new String[]{"2408", "500", "4500"}) {
                ordered.add(ip + ":" + p);
            }
        }
        return new ArrayList<>(ordered);
    }

    static String[] probeTrace(EgressProxy.Upstream spec) {
        if (spec == null) return null;
        HttpURLConnection conn = null;
        try {
            Proxy p = new Proxy(spec.socks ? Proxy.Type.SOCKS : Proxy.Type.HTTP,
                    new InetSocketAddress(spec.host, spec.port));
            conn = (HttpURLConnection) new URL("https://1.1.1.1/cdn-cgi/trace").openConnection(p);
            conn.setConnectTimeout(4_000);
            conn.setReadTimeout(5_000);
            conn.setRequestProperty("User-Agent", "AlpineTerm");
            if (conn.getResponseCode() != 200) return null;
            return parseTrace(readAll(conn.getInputStream()));
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static String[] parseTrace(String traceBody) {
        if (traceBody == null || traceBody.isEmpty()) return null;
        String ip = "";
        String colo = "";
        boolean verified = false;
        for (String line : traceBody.split("\\r?\\n")) {
            int eq = line.indexOf('=');
            if (eq <= 0) continue;
            String k = line.substring(0, eq).trim();
            String v = line.substring(eq + 1).trim();
            if ("ip".equals(k)) ip = v;
            else if ("colo".equals(k)) colo = v;
            else if ("warp".equals(k)) verified = "on".equals(v) || "plus".equals(v);
        }
        return !verified || ip.isEmpty() ? null : new String[]{ip, colo};
    }

    static boolean isDistinctExitIp(String prevIp, String nextIp) {
        if (nextIp == null || nextIp.trim().isEmpty()) return false;
        if (prevIp == null || prevIp.trim().isEmpty()) return true;
        return !prevIp.trim().equals(nextIp.trim());
    }

    static void saveTrace(Context context, String ip, String colo) {
        if (context == null || ip == null || ip.trim().isEmpty()) return;
        context.getApplicationContext()
                .getSharedPreferences(OpenCodePatch.PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_IP, ip.trim())
                .putString(KEY_LAST_COLO, colo == null ? "" : colo.trim())
                .apply();
    }

    static String lastExitIp(Context context) {
        if (context == null) return "";
        return context.getApplicationContext()
                .getSharedPreferences(OpenCodePatch.PREFS, Context.MODE_PRIVATE)
                .getString(KEY_LAST_IP, "");
    }

    static String lastExitLabel(Context context) {
        if (context == null) return "";
        SharedPreferences p = context.getApplicationContext()
                .getSharedPreferences(OpenCodePatch.PREFS, Context.MODE_PRIVATE);
        String ip = p.getString(KEY_LAST_IP, "");
        if (ip.isEmpty()) return "";
        String colo = p.getString(KEY_LAST_COLO, "");
        return colo.isEmpty() ? ip : (ip + " · " + colo);
    }

    private static boolean hasSavedConfig(SharedPreferences prefs) {
        return !prefs.getString(KEY_PRIV, "").isEmpty()
                && !prefs.getString(KEY_PEER, "").isEmpty()
                && !prefs.getString(KEY_ENDPOINT, "").isEmpty();
    }

    private static void register(File bin, SharedPreferences prefs) throws IOException {
        long now = System.currentTimeMillis();
        long until = prefs.getLong(KEY_COOLDOWN, 0L);
        if (now < until) {
            long sec = Math.max(1L, (until - now + 999L) / 1000L);
            throw new IOException("Cloudflare WARP rate-limited; retry in " + sec + "s.");
        }

        String[] keys = keygen(bin);
        String priv = keys[0];
        String pub = keys[1];

        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        String tos = fmt.format(new Date());

        JSONObject body = new JSONObject();
        try {
            body.put("key", pub);
            body.put("install_id", "");
            body.put("fcm_token", "");
            body.put("tos", tos);
            body.put("model", "Android");
            body.put("serial_number", "");
            body.put("locale", "en_US");
        } catch (Exception e) {
            throw new IOException("Failed to build WARP registration request", e);
        }

        HttpURLConnection conn = (HttpURLConnection) new URL(REG_URL).openConnection(Proxy.NO_PROXY);
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(5_000);
        conn.setReadTimeout(6_000);
        conn.setDoOutput(true);
        conn.setRequestProperty("User-Agent", "okhttp/3.12.1");
        conn.setRequestProperty("CF-Client-Version", "a-6.3-2158");
        conn.setRequestProperty("Content-Type", "application/json");
        byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream out = conn.getOutputStream()) {
            out.write(payload);
        }

        int code = conn.getResponseCode();
        if (code == 429) {
            prefs.edit().putLong(KEY_COOLDOWN, System.currentTimeMillis() + RATE_LIMIT_COOLDOWN_MS).commit();
            throw new IOException("Cloudflare WARP registration rate-limited (HTTP 429). Wait 60s or use a proxy pool.");
        }
        InputStream stream = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        String resp = stream == null ? "" : readAll(stream);
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new IOException("Cloudflare WARP registration failed (HTTP " + code + ")");
        }

        try {
            JSONObject root = new JSONObject(resp);
            JSONObject cfg = root.getJSONObject("config");
            JSONArray peers = cfg.getJSONArray("peers");
            JSONObject peerObj = peers.getJSONObject(0);
            String peerPub = peerObj.getString("public_key");
            String epV4 = peerObj.getJSONObject("endpoint").getString("v4");
            int colon = epV4.lastIndexOf(':');
            if (colon > 0) epV4 = epV4.substring(0, colon);
            String endpoint = epV4 + ":2408";
            String v4 = cfg.getJSONObject("interface").getJSONObject("addresses").getString("v4");

            prefs.edit()
                    .putString(KEY_PRIV, priv)
                    .putString(KEY_PEER, peerPub)
                    .putString(KEY_ENDPOINT, endpoint)
                    .putString(KEY_V4, v4)
                    .putLong(KEY_COOLDOWN, 0L)
                    .commit();
        } catch (Exception e) {
            throw new IOException("Invalid Cloudflare WARP registration response", e);
        }
    }

    private static String[] keygen(File bin) throws IOException {
        ProcessBuilder pb = new ProcessBuilder(bin.getAbsolutePath(), "--keygen");
        pb.redirectErrorStream(true);
        Process p = pb.start();
        try { p.getOutputStream().close(); } catch (IOException ignored) {}
        String out = readAll(p.getInputStream()).trim();
        try {
            if (!p.waitFor(3, TimeUnit.SECONDS)) {
                p.destroyForcibly();
                throw new IOException("WARP keygen timed out");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("WARP keygen interrupted");
        }
        String[] parts = out.split("\\s+");
        if (p.exitValue() != 0 || parts.length != 2) {
            throw new IOException("WARP keygen failed: " + out);
        }
        return parts;
    }

    private int launchTunnel(File bin, String priv, String peer, String endpoint, String v4) throws IOException {
        stop();
        ProcessBuilder pb = new ProcessBuilder(
                bin.getAbsolutePath(),
                "--listen", "127.0.0.1:0",
                "--peer", peer,
                "--endpoint", endpoint,
                "--v4", v4);
        pb.environment().put("WARP_PRIV", priv);
        Process p = pb.start();
        process = p;
        try { p.getOutputStream().close(); } catch (IOException ignored) {}

        AtomicReference<String> errRef = new AtomicReference<>("");
        Thread errThread = new Thread(() -> {
            try {
                errRef.set(readAll(p.getErrorStream()).trim());
            } catch (IOException ignored) {}
        }, "alpine-warp-err");
        errThread.setDaemon(true);
        errThread.start();

        AtomicReference<String> readyRef = new AtomicReference<>("");
        CountDownLatch latch = new CountDownLatch(1);
        Thread outThread = new Thread(() -> {
            try (BufferedReader br = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (line.startsWith("READY ")) {
                        readyRef.set(line.substring(6).trim());
                        latch.countDown();
                    }
                }
            } catch (IOException ignored) {
            } finally {
                latch.countDown();
            }
        }, "alpine-warp-out");
        outThread.setDaemon(true);
        outThread.start();

        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                stop();
                throw new IOException("WARP handshake timed out");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stop();
            throw new IOException("WARP startup interrupted");
        }

        String portStr = readyRef.get();
        if (portStr.isEmpty() || !p.isAlive()) {
            String err = errRef.get();
            stop();
            throw new IOException(err.isEmpty() ? "WARP tunnel exited before ready" : err);
        }
        try {
            int bound = Integer.parseInt(portStr);
            if (bound <= 0 || bound > 65535) throw new NumberFormatException();
            port = bound;
            return bound;
        } catch (NumberFormatException e) {
            stop();
            throw new IOException("Invalid WARP port: " + portStr);
        }
    }

    private static String readAll(InputStream in) throws IOException {
        byte[] buf = new byte[4096];
        StringBuilder sb = new StringBuilder();
        int n;
        while ((n = in.read(buf)) > 0 && sb.length() < 65536) {
            sb.append(new String(buf, 0, n, StandardCharsets.UTF_8));
        }
        return sb.toString();
    }
}
