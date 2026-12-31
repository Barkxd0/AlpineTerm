package dev.aiwolfie.alpineterm;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Fetches live verified SOCKS5/HTTP exits from open-source public feeds (monosans/proxy-list,
 * proxifly/free-proxy-list) and tests reachability concurrently against opencode.ai:443.
 */
final class FreeExitHarvester {
    private static final String MONOSANS_JSON = "https://raw.githubusercontent.com/monosans/proxy-list/main/proxies.json";
    private static final String PROXIFLY_SOCKS5 = "https://cdn.jsdelivr.net/gh/proxifly/free-proxy-list@main/proxies/protocols/socks5/data.txt";
    private static final String PROXIFLY_HTTP = "https://cdn.jsdelivr.net/gh/proxifly/free-proxy-list@main/proxies/protocols/http/data.txt";
    private static final int MAX_CANDIDATES = 72;
    private static final int TARGET_VERIFIED = 18;
    private static final int CHECK_TIMEOUT_MS = 2400;

    private FreeExitHarvester() {}

    static List<String> harvest(EgressManager.Listener listener, Proxy fallbackProxy) throws IOException {
        List<String> candidates = new ArrayList<>();
        if (listener != null) listener.onProgress("Fetching live proxy list (monosans/proxy-list)…");
        try {
            String jsonText = fetchText(MONOSANS_JSON, fallbackProxy);
            candidates.addAll(parseMonosans(jsonText));
        } catch (Exception e) {
            if (listener != null) listener.onProgress("monosans unavailable; trying proxifly mirror…");
        }
        if (candidates.size() < 24) {
            try {
                candidates.addAll(parsePlainList(fetchText(PROXIFLY_SOCKS5, fallbackProxy), "socks5://"));
            } catch (Exception ignored) {}
            try {
                candidates.addAll(parsePlainList(fetchText(PROXIFLY_HTTP, fallbackProxy), "http://"));
            } catch (Exception ignored) {}
        }

        Set<String> deduped = new LinkedHashSet<>(candidates);
        if (deduped.isEmpty()) throw new IOException("No free proxy feeds reachable right now.");

        List<String> sample = new ArrayList<>(MAX_CANDIDATES);
        for (String url : deduped) {
            sample.add(url);
            if (sample.size() >= MAX_CANDIDATES) break;
        }

        if (listener != null) {
            listener.onProgress("Testing " + sample.size() + " multi-country exits against opencode.ai…");
        }

        ExecutorService pool = Executors.newFixedThreadPool(12);
        List<Future<String>> futures = new ArrayList<>(sample.size());
        AtomicInteger workingCount = new AtomicInteger(0);
        for (String url : sample) {
            futures.add(pool.submit((Callable<String>) () -> {
                if (workingCount.get() >= TARGET_VERIFIED) return null;
                try {
                    EgressProxy.Upstream spec = EgressProxy.parse(url);
                    EgressProxy.testConnect("opencode.ai", 443, spec, CHECK_TIMEOUT_MS);
                    int n = workingCount.incrementAndGet();
                    if (listener != null && n <= TARGET_VERIFIED) {
                        listener.onProgress("Found working exit #" + n + ": " + url);
                    }
                    return url;
                } catch (Exception ignored) {
                    return null;
                }
            }));
        }
        pool.shutdown();
        try { pool.awaitTermination(12, TimeUnit.SECONDS); }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pool.shutdownNow();
            throw new IOException("Harvest interrupted");
        }
        pool.shutdownNow();

        List<String> verified = new ArrayList<>();
        for (Future<String> f : futures) {
            try {
                if (!f.isDone()) continue;
                String hit = f.get();
                if (hit != null && !verified.contains(hit)) verified.add(hit);
                if (verified.size() >= TARGET_VERIFIED) break;
            } catch (Exception ignored) {}
        }
        if (verified.isEmpty()) {
            throw new IOException("Tested " + sample.size() + " public exits, none reached opencode.ai:443.");
        }
        return verified;
    }

    private static List<String> parseMonosans(String jsonText) {
        List<String> out = new ArrayList<>();
        if (jsonText == null || jsonText.trim().isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(jsonText);
            // Balance country diversity first (up to 3 per country), then fill remaining fast slots.
            Map<String, Integer> perCountry = new HashMap<>();
            List<String> overflow = new ArrayList<>();
            for (int i = 0; i < arr.length() && (out.size() + overflow.size()) < MAX_CANDIDATES * 2; i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String proto = o.optString("protocol", "").toLowerCase(Locale.ROOT);
                if (!"socks5".equals(proto) && !"http".equals(proto) && !"https".equals(proto)) continue;
                String host = o.optString("host", "").trim();
                int port = o.optInt("port", 0);
                if (host.isEmpty() || port <= 0 || port > 65535) continue;
                String formattedHost = host.contains(":") && !host.startsWith("[") ? "[" + host + "]" : host;
                String url = proto + "://" + formattedHost + ":" + port;
                JSONObject geo = o.optJSONObject("geolocation");
                String country = geo != null ? geo.optString("country", "") : "";
                int count = perCountry.getOrDefault(country, 0);
                if (country.isEmpty() || count < 3) {
                    perCountry.put(country, count + 1);
                    out.add(url);
                } else {
                    overflow.add(url);
                }
            }
            for (String extra : overflow) {
                if (out.size() >= MAX_CANDIDATES) break;
                out.add(extra);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static List<String> parsePlainList(String text, String defaultScheme) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String line : text.split("\\r?\\n")) {
            String s = line.trim();
            if (s.isEmpty() || s.startsWith("#")) continue;
            if (!s.contains("://")) s = defaultScheme + s;
            out.add(s);
            if (out.size() >= MAX_CANDIDATES) break;
        }
        return out;
    }

    private static String fetchText(String urlStr, Proxy fallbackProxy) throws IOException {
        try {
            return httpGet(urlStr, Proxy.NO_PROXY);
        } catch (IOException directErr) {
            if (fallbackProxy != null && fallbackProxy != Proxy.NO_PROXY) {
                return httpGet(urlStr, fallbackProxy);
            }
            throw directErr;
        }
    }

    private static String httpGet(String urlStr, Proxy p) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection(p);
        conn.setConnectTimeout(6000);
        conn.setReadTimeout(8000);
        conn.setRequestProperty("User-Agent", "AlpineTerm/0.5");
        int code = conn.getResponseCode();
        InputStream in = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0 && bos.size() < 2 * 1024 * 1024) {
                bos.write(buf, 0, n);
            }
            in.close();
        }
        conn.disconnect();
        if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
        return bos.toString(StandardCharsets.UTF_8.name());
    }
}
