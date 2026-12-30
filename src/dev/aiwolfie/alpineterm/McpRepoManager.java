package dev.aiwolfie.alpineterm;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Curated popular MCP server catalog + GitHub/JSON custom repository loader so OpenCode MCP
 * servers can be discovered, installed, and toggled cleanly without hand-editing JSON.
 */
final class McpRepoManager {
    private static final String PREFS = "mcp_repos";
    private static final String KEY_REPOS = "custom_repos";
    private static final int MAX_REPO_BYTES = 512 * 1024;

    static final class CatalogItem {
        final String id;
        final String title;
        final String description;
        final String type;
        final String target;
        final String runtime;
        final String glyph;
        final int badgeBg;
        final int badgeFg;
        final String envKey;

        CatalogItem(String id, String title, String description, String type, String target,
                    String runtime, String glyph, int badgeBg, int badgeFg, String envKey) {
            this.id = id;
            this.title = title;
            this.description = description;
            this.type = type;
            this.target = target;
            this.runtime = runtime;
            this.glyph = glyph;
            this.badgeBg = badgeBg;
            this.badgeFg = badgeFg;
            this.envKey = envKey == null ? "" : envKey;
        }
    }

    static final class RepoEntry {
        final String source;
        final String rawUrl;
        final List<CatalogItem> items;

        RepoEntry(String source, String rawUrl, List<CatalogItem> items) {
            this.source = source;
            this.rawUrl = rawUrl;
            this.items = items;
        }
    }

    interface Callback {
        void onDone(boolean ok, String message);
    }

    private static final CatalogItem[] BUILTIN = {
            new CatalogItem("context7", "Context7 Docs",
                    "Live, version-accurate library & framework docs directly inside OpenCode prompts.",
                    "remote", "https://mcp.context7.com/mcp", "Remote · Zero setup",
                    "C7", 0xff162d26, 0xff4ade80, ""),
            new CatalogItem("deepwiki", "DeepWiki",
                    "Ask questions and read architecture wikis across any public GitHub repository.",
                    "remote", "https://mcp.deepwiki.com/mcp", "Remote · Zero setup",
                    "DW", 0xff1c2940, 0xff60a5fa, ""),
            new CatalogItem("grep-app", "Grep.app Search",
                    "Fast regex and code search across millions of public GitHub repositories.",
                    "remote", "https://mcp.grep.app", "Remote · Zero setup",
                    "GR", 0xff22253f, 0xffa78bfa, ""),
            new CatalogItem("filesystem", "Filesystem",
                    "Read, write, search, and manage allowed Alpine /root and /shared directories.",
                    "local", "npx -y @modelcontextprotocol/server-filesystem /root /shared", "Local · Node.js (npx)",
                    "FS", 0xff2d2518, 0xfffbbf24, ""),
            new CatalogItem("memory", "Memory Graph",
                    "Persistent entity and relation knowledge graph remembered across OpenCode sessions.",
                    "local", "npx -y @modelcontextprotocol/server-memory", "Local · Node.js (npx)",
                    "MM", 0xff272042, 0xffc084fc, ""),
            new CatalogItem("sequential-thinking", "Sequential Thinking",
                    "Structured step-by-step reasoning and hypothesis verification loop.",
                    "local", "npx -y @modelcontextprotocol/server-sequential-thinking", "Local · Node.js (npx)",
                    "ST", 0xff1a2b3c, 0xff38bdf8, ""),
            new CatalogItem("playwright", "Playwright Browser",
                    "Headless browser automation, DOM snapshots, clicking, forms, and console inspection.",
                    "local", "npx -y @playwright/mcp@latest", "Local · Node.js (npx)",
                    "PW", 0xff172f29, 0xff34d399, ""),
            new CatalogItem("fetch", "Web Fetch",
                    "Fetch web pages cleanly as Markdown for documentation and research.",
                    "local", "uvx mcp-server-fetch", "Local · Python (uvx)",
                    "WF", 0xff1c2940, 0xff93c5fd, ""),
            new CatalogItem("git", "Git Tools",
                    "Inspect status, diffs, commits, branches, and repository history locally.",
                    "local", "uvx mcp-server-git", "Local · Python (uvx)",
                    "GT", 0xff2d1f1c, 0xfffb7185, ""),
            new CatalogItem("github", "GitHub",
                    "Manage repositories, issues, pull requests, and code via GitHub API.",
                    "local", "npx -y @modelcontextprotocol/server-github", "Local · Node.js (npx)",
                    "GH", 0xff232736, 0xfff1f5f9, "GITHUB_PERSONAL_ACCESS_TOKEN"),
            new CatalogItem("huggingface", "Hugging Face",
                    "Search models, datasets, Spaces, and AI research papers on Hugging Face Hub.",
                    "remote", "https://huggingface.co/mcp", "Remote · Zero setup",
                    "HF", 0xff2d2518, 0xfffbbf24, ""),
            new CatalogItem("cloudflare-docs", "Cloudflare Docs",
                    "Official Cloudflare Workers, R2, D1, and developer platform documentation.",
                    "remote", "https://docs.mcp.cloudflare.com/mcp", "Remote · Zero setup",
                    "CF", 0xff2d1f18, 0xfffb923c, ""),
            new CatalogItem("ms-learn", "Microsoft Learn",
                    "Official docs for Azure, .NET, Win32, PowerShell, C++, and Visual Studio.",
                    "remote", "https://learn.microsoft.com/api/mcp", "Remote · Zero setup",
                    "MS", 0xff1a2b3c, 0xff60a5fa, ""),
            new CatalogItem("semgrep", "Semgrep Security",
                    "Static code security analysis and vulnerability rule scanning.",
                    "remote", "https://mcp.semgrep.ai/mcp", "Remote · Zero setup",
                    "SG", 0xff162d26, 0xff34d399, ""),
            new CatalogItem("sqlite", "SQLite",
                    "Query schemas, tables, and local SQLite/opencode databases via SQL.",
                    "local", "uvx mcp-server-sqlite --db-path /root/data.db", "Local · Python (uvx)",
                    "SQ", 0xff1c2940, 0xff60a5fa, ""),
            new CatalogItem("time", "Time & Timezone",
                    "Current time and timezone conversions cleanly exposed for agents.",
                    "local", "uvx mcp-server-time", "Local · Python (uvx)",
                    "TM", 0xff22253f, 0xffa78bfa, ""),
            new CatalogItem("chrome-devtools", "Chrome DevTools",
                    "Inspect network requests, DOM, console logs, and traces in headless Chrome.",
                    "local", "npx -y chrome-devtools-mcp@latest", "Local · Node.js (npx)",
                    "CD", 0xff1c2940, 0xff93c5fd, ""),
            new CatalogItem("repomix", "Repomix Packer",
                    "Bundle and search local or GitHub repositories cleanly for AI code analysis.",
                    "local", "npx -y repomix --mcp", "Local · Node.js (npx)",
                    "RX", 0xff272042, 0xffc084fc, ""),
            new CatalogItem("brave-search", "Brave Search",
                    "Real-time web and news search via Brave Search API.",
                    "local", "npx -y @modelcontextprotocol/server-brave-search", "Local · Node.js (npx)",
                    "BS", 0xff2d1f18, 0xfffb923c, "BRAVE_API_KEY"),
            new CatalogItem("tavily", "Tavily Web Search",
                    "AI-focused deep web search and clean content extraction.",
                    "local", "npx -y tavily-mcp@latest", "Local · Node.js (npx)",
                    "TV", 0xff1a2b3c, 0xff38bdf8, "TAVILY_API_KEY"),
            new CatalogItem("rea", "REA Reverse Engineering",
                    "Analyze APKs, native ELF/SO libs, Flutter/RN bundles, Frida & Rizin/GDB sessions.",
                    "local", "npx -y rea-agents --mcp", "Local · Node.js (npx)",
                    "RE", 0xff162940, 0xff65caff, ""),
            new CatalogItem("figma", "Figma Design",
                    "Inspect Figma frames, UI design tokens, component specs, and layouts.",
                    "remote", "https://mcp.figma.com/mcp", "Remote · Zero setup",
                    "FG", 0xff2b1d33, 0xfff472b6, ""),
            new CatalogItem("shadcn", "shadcn/ui Registry",
                    "Browse, preview, and install real shadcn/ui & Tailwind UI components.",
                    "local", "npx -y shadcn@latest mcp", "Local · Node.js (npx)",
                    "UI", 0xff1b2434, 0xffe2e8f0, ""),
            new CatalogItem("21st-magic", "21st.dev Magic UI",
                    "Search and generate modern React/Tailwind UI blocks from the 21st.dev registry.",
                    "local", "npx -y @21st-dev/magic@latest", "Local · Node.js (npx)",
                    "21", 0xff272042, 0xffc084fc, ""),
            new CatalogItem("tailwindcss", "Tailwind CSS Tools",
                    "Look up Tailwind utility classes, design tokens, CSS conversion, and guides.",
                    "local", "npx -y tailwindcss-mcp-server", "Local · Node.js (npx)",
                    "TW", 0xff152c36, 0xff38bdf8, ""),
            new CatalogItem("excalidraw", "Excalidraw Canvas",
                    "Create interactive UI wireframes, architecture diagrams, and flowcharts.",
                    "remote", "https://mcp.excalidraw.com", "Remote · Zero setup",
                    "EX", 0xff22253f, 0xffa78bfa, ""),
            new CatalogItem("lucide-icons", "Lucide Icons",
                    "Search 1,500+ vector UI icons, SVG paths, and component snippets.",
                    "local", "npx -y lucide-mcp", "Local · Node.js (npx)",
                    "IC", 0xff2d2518, 0xfffbbf24, ""),
            new CatalogItem("imgui", "Dear ImGui Studio",
                    "Design, layout, inspect, and debug C++ Dear ImGui menus, overlays, and widgets.",
                    "local", "uvx imgui-mcp", "Local · Python (uvx)",
                    "IG", 0xff1a2b3c, 0xff38bdf8, ""),
            new CatalogItem("mobile-mcp", "Mobile UI Automation",
                    "Inspect Android & iOS view trees, tap, swipe, and test native mobile app UIs.",
                    "local", "npx -y @mobilenext/mobile-mcp@latest", "Local · Node.js (npx)",
                    "MB", 0xff162d26, 0xff4ade80, ""),
            new CatalogItem("android-mobile", "Android Device Control",
                    "Drive Android devices via ADB: screenshots, UI hierarchy, launch, and input.",
                    "local", "uvx android-mobile-mcp", "Local · Python (uvx)",
                    "AD", 0xff162d26, 0xff34d399, ""),
            new CatalogItem("frida", "Frida Instrumentation",
                    "Attach Frida to Android processes, trace functions, enumerate modules & exports.",
                    "local", "uvx frida-mcp", "Local · Python (uvx)",
                    "FR", 0xff2d1f1c, 0xfffb7185, ""),
            new CatalogItem("cmake", "CMake Build Tools",
                    "Configure CMake, build C/C++ Android NDK & ImGui targets, inspect cache vars.",
                    "local", "uvx cmake-mcp", "Local · Python (uvx)",
                    "CM", 0xff1c2940, 0xff60a5fa, ""),
            new CatalogItem("clangd", "Clangd C/C++ LSP",
                    "C/C++ diagnostics, symbol lookup, include analysis, and code intelligence.",
                    "local", "uvx clangd-mcp", "Local · Python (uvx)",
                    "CL", 0xff1c2940, 0xff93c5fd, ""),
            new CatalogItem("rust-docs", "Rust Docs.rs",
                    "Fetch live Rust crate modules and API signatures from docs.rs.",
                    "local", "uvx rust-docs-mcp", "Local · Python (uvx)",
                    "RS", 0xff2d1f18, 0xfffb923c, ""),
            new CatalogItem("astro-docs", "Astro Docs",
                    "Live official Astro web framework guides, islands, and API reference.",
                    "remote", "https://mcp.docs.astro.build/mcp", "Remote · Zero setup",
                    "AS", 0xff2b1d33, 0xfff472b6, ""),
            new CatalogItem("svelte", "Svelte Dev",
                    "Official Svelte 5 documentation, component examples, and static analysis.",
                    "remote", "https://mcp.svelte.dev/mcp", "Remote · Zero setup",
                    "SV", 0xff2d1f18, 0xfffb923c, ""),
            new CatalogItem("nextjs-devtools", "Next.js DevTools",
                    "Inspect live Next.js routes, build errors, logs, and project metadata.",
                    "local", "npx -y next-devtools-mcp", "Local · Node.js (npx)",
                    "NX", 0xff1b2434, 0xffe2e8f0, ""),
            new CatalogItem("supabase", "Supabase Database",
                    "Design Postgres tables, run SQL queries, migrations, and inspect logs.",
                    "remote", "https://mcp.supabase.com/mcp", "Remote · Zero setup",
                    "SB", 0xff162d26, 0xff34d399, ""),
            new CatalogItem("vercel", "Vercel Platform",
                    "Search Vercel docs, inspect deployments, build logs, and project metadata.",
                    "remote", "https://mcp.vercel.com", "Remote · Zero setup",
                    "VC", 0xff1b2434, 0xfff1f5f9, ""),
            new CatalogItem("stripe", "Stripe API & Docs",
                    "Search Stripe docs and query billing, customers, and payment integrations.",
                    "remote", "https://mcp.stripe.com", "Remote · Zero setup",
                    "SP", 0xff22253f, 0xffa78bfa, ""),
            new CatalogItem("gitmcp", "GitMCP Live Docs",
                    "Turn any GitHub repo or docs URL into live context (ImGui, Compose, etc.).",
                    "remote", "https://gitmcp.io/docs", "Remote · Zero setup",
                    "GM", 0xff1a2b3c, 0xff38bdf8, ""),
            new CatalogItem("jadx-mcp", "JADX Decompiler",
                    "Decompile APKs, inspect Java/Smali classes, methods, manifests, and cross-references.",
                    "local", "uvx jadx-mcp-server", "Local · Python (uvx)",
                    "JX", 0xff162940, 0xff65caff, ""),
            new CatalogItem("apktool-mcp", "Apktool APK",
                    "Decode Android APKs, inspect resources, AndroidManifest.xml, and Smali trees.",
                    "local", "uvx apktool-mcp-server", "Local · Python (uvx)",
                    "AT", 0xff162d26, 0xff34d399, ""),
            new CatalogItem("ghidra-mcp", "Ghidra RE",
                    "Decompile native ARM64/ARM/x86 .so binaries, inspect symbols, xrefs, and rename functions.",
                    "local", "uvx GhidraMCP", "Local · Python (uvx)",
                    "GH", 0xff2d1f1c, 0xfffb7185, ""),
            new CatalogItem("r2mcp", "Radare2 RE",
                    "Disassemble, analyze functions, inspect ELF headers, and query xrefs with radare2.",
                    "local", "npx -y r2mcp", "Local · Node.js (npx)",
                    "R2", 0xff22253f, 0xffa78bfa, ""),
            new CatalogItem("gdb-mcp", "GDB Debugger",
                    "Multi-session GDB/MI debugging: breakpoints, registers, stack frames, and core dumps.",
                    "local", "uvx beacox-gdb-mcp", "Local · Python (uvx)",
                    "GD", 0xff2d2518, 0xfffbbf24, ""),
            new CatalogItem("mitmproxy-mcp", "mitmproxy HTTP",
                    "Inspect, filter, and replay HTTP/HTTPS mobile traffic flows cleanly inside MCP.",
                    "local", "uvx mitmproxy-mcp", "Local · Python (uvx)",
                    "MP", 0xff1c2940, 0xff60a5fa, "")
    };

    private McpRepoManager() {}

    static List<CatalogItem> builtinCatalog() {
        List<CatalogItem> list = new ArrayList<>(BUILTIN.length);
        java.util.Collections.addAll(list, BUILTIN);
        return list;
    }

    static boolean hasNode(Context ctx) {
        File root = new File(ctx.getFilesDir(), "rootfs");
        return new File(root, "usr/bin/npx").exists()
                || new File(root, "usr/local/bin/npx").exists()
                || new File(root, "usr/bin/node").exists();
    }

    static boolean hasUvx(Context ctx) {
        File root = new File(ctx.getFilesDir(), "rootfs");
        return new File(root, "usr/bin/uvx").exists()
                || new File(root, "usr/local/bin/uvx").exists()
                || new File(root, "root/.local/bin/uvx").exists();
    }

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static List<RepoEntry> customRepos(Context ctx) {
        List<RepoEntry> repos = new ArrayList<>();
        String raw = prefs(ctx).getString(KEY_REPOS, "[]");
        try {
            JSONArray arr = new JSONArray(raw == null || raw.isEmpty() ? "[]" : raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String source = o.optString("source", "");
                String rawUrl = o.optString("rawUrl", "");
                if (source.isEmpty() || rawUrl.isEmpty()) continue;
                String cached = readText(cacheFile(ctx, rawUrl));
                List<CatalogItem> items = cached == null ? new ArrayList<>() : parseRepoJson(cached);
                repos.add(new RepoEntry(source, rawUrl, items));
            }
        } catch (Exception ignored) {}
        return repos;
    }

    static void addRepo(Context ctx, String input, Callback callback) {
        final Context app = ctx.getApplicationContext();
        String trimmed = input == null ? "" : input.trim();
        if (trimmed.isEmpty()) {
            callback.onDone(false, "Enter owner/repo or a JSON URL.");
            return;
        }
        new Thread(() -> {
            try {
                List<String> candidates = candidateUrls(trimmed);
                String hitUrl = null;
                String body = null;
                List<CatalogItem> parsed = null;
                Exception lastErr = null;
                for (String url : candidates) {
                    try {
                        String text = fetchText(url);
                        List<CatalogItem> items = parseRepoJson(text);
                        if (!items.isEmpty()) {
                            hitUrl = url;
                            body = text;
                            parsed = items;
                            break;
                        }
                    } catch (Exception e) {
                        lastErr = e;
                    }
                }
                if (hitUrl == null || parsed == null) {
                    String err = lastErr == null ? "No MCP servers found in repository JSON." : lastErr.getMessage();
                    callback.onDone(false, "Failed to load repo: " + err);
                    return;
                }
                saveCache(app, hitUrl, body);
                upsertRepoPref(app, trimmed, hitUrl);
                callback.onDone(true, "Added repository with " + parsed.size() + " MCP server(s).");
            } catch (Exception e) {
                callback.onDone(false, "Repository error: " + e.getMessage());
            }
        }, "alpine-mcp-repo").start();
    }

    static void refreshRepo(Context ctx, RepoEntry repo, Callback callback) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                String text = fetchText(repo.rawUrl);
                List<CatalogItem> items = parseRepoJson(text);
                if (items.isEmpty()) {
                    callback.onDone(false, "Repository JSON has no readable MCP servers.");
                    return;
                }
                saveCache(app, repo.rawUrl, text);
                callback.onDone(true, "Refreshed " + repo.source + " (" + items.size() + " servers).");
            } catch (Exception e) {
                callback.onDone(false, "Refresh failed: " + e.getMessage());
            }
        }, "alpine-mcp-repo-refresh").start();
    }

    static void removeRepo(Context ctx, String source) {
        try {
            JSONArray arr = new JSONArray(prefs(ctx).getString(KEY_REPOS, "[]"));
            JSONArray next = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null || source.equals(o.optString("source", ""))) continue;
                next.put(o);
            }
            prefs(ctx).edit().putString(KEY_REPOS, next.toString()).commit();
        } catch (Exception ignored) {}
    }

    private static synchronized void upsertRepoPref(Context ctx, String source, String rawUrl) throws Exception {
        JSONArray arr = new JSONArray(prefs(ctx).getString(KEY_REPOS, "[]"));
        JSONArray next = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null || source.equals(o.optString("source", ""))) continue;
            next.put(o);
        }
        next.put(new JSONObject().put("source", source).put("rawUrl", rawUrl));
        prefs(ctx).edit().putString(KEY_REPOS, next.toString()).commit();
    }

    static List<String> candidateUrls(String raw) {
        List<String> urls = new ArrayList<>();
        String s = raw.trim();
        if (s.startsWith("http://") || s.startsWith("https://")) {
            if (s.contains("github.com/") && !s.endsWith(".json")) {
                String path = s.replaceFirst("^https?://(www\\.)?github\\.com/", "");
                if (path.endsWith(".git")) path = path.substring(0, path.length() - 4);
                String[] parts = path.split("/");
                if (parts.length >= 2) {
                    s = parts[0] + "/" + parts[1];
                } else {
                    urls.add(raw.trim());
                    return urls;
                }
            } else {
                urls.add(s);
                return urls;
            }
        }
        String clean = s.replaceAll("^/+|/+$", "");
        if (clean.endsWith(".git")) clean = clean.substring(0, clean.length() - 4);
        String base = "https://raw.githubusercontent.com/" + clean + "/HEAD/";
        urls.add(base + "mcp-servers.json");
        urls.add(base + "servers.json");
        urls.add(base + ".mcp.json");
        urls.add(base + "package.json");
        String mainBase = "https://raw.githubusercontent.com/" + clean + "/main/";
        urls.add(mainBase + "mcp-servers.json");
        urls.add(mainBase + "servers.json");
        return urls;
    }

    /** Parses MCP server arrays or `mcpServers` / `mcp.servers` JSON objects from a repo manifest. */
    static List<CatalogItem> parseRepoJson(String raw) {
        List<CatalogItem> out = new ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        String trimmed = raw.trim();
        try {
            if (trimmed.startsWith("[")) {
                parseArray(new JSONArray(trimmed), out);
                return out;
            }
            JSONObject root = new JSONObject(trimmed);
            JSONObject mcpObj = root.optJSONObject("mcp");
            if (mcpObj != null && mcpObj.optJSONObject("servers") != null) {
                parseServerMap(mcpObj.optJSONObject("servers"), out);
            }
            if (root.optJSONObject("mcpServers") != null) {
                parseServerMap(root.optJSONObject("mcpServers"), out);
            }
            Object serversVal = root.opt("servers");
            if (serversVal instanceof JSONArray) {
                parseArray((JSONArray) serversVal, out);
            } else if (serversVal instanceof JSONObject) {
                parseServerMap((JSONObject) serversVal, out);
            }
            if (root.optJSONArray("plugins") != null) {
                parseArray(root.optJSONArray("plugins"), out);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private static void parseArray(JSONArray arr, List<CatalogItem> out) {
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String id = o.optString("id", o.optString("name", "")).trim();
            if (id.isEmpty()) continue;
            CatalogItem item = fromObject(id, o);
            if (item != null) out.add(item);
        }
    }

    private static void parseServerMap(JSONObject map, List<CatalogItem> out) {
        JSONArray names = map.names();
        if (names == null) return;
        for (int i = 0; i < names.length(); i++) {
            String key = names.optString(i, "").trim();
            if (key.isEmpty()) continue;
            JSONObject o = map.optJSONObject(key);
            if (o == null) continue;
            CatalogItem item = fromObject(key, o);
            if (item != null) out.add(item);
        }
    }

    private static CatalogItem fromObject(String id, JSONObject o) {
        String url = o.optString("url", "").trim();
        String cmdStr = "";
        Object cmdVal = o.opt("command");
        if (cmdVal instanceof JSONArray) {
            cmdStr = joinCommand((JSONArray) cmdVal, o.optJSONArray("args"));
        } else if (cmdVal instanceof String) {
            String base = ((String) cmdVal).trim();
            String args = joinCommand(null, o.optJSONArray("args"));
            cmdStr = args.isEmpty() ? base : (base + " " + args);
        }
        boolean remote = "remote".equalsIgnoreCase(o.optString("type", "")) || (!url.isEmpty() && cmdStr.isEmpty());
        String target = remote ? url : cmdStr;
        if (target.isEmpty()) return null;
        String title = o.optString("title", o.optString("name", id));
        String desc = o.optString("description", target);
        String type = remote ? "remote" : "local";
        String runtime = remote ? "Remote · HTTP/SSE"
                : (target.startsWith("uvx ") ? "Local · Python (uvx)"
                : (target.startsWith("npx ") ? "Local · Node.js (npx)" : "Local · Command"));
        String glyph = id.length() >= 2 ? id.substring(0, 2).toUpperCase(Locale.ROOT) : id.toUpperCase(Locale.ROOT);
        return new CatalogItem(id, title, desc, type, target, runtime, glyph, 0xff1e293b, 0xff60a5fa, "");
    }

    private static String joinCommand(JSONArray cmd, JSONArray args) {
        StringBuilder sb = new StringBuilder();
        if (cmd != null) {
            for (int i = 0; i < cmd.length(); i++) {
                String p = cmd.optString(i, "").trim();
                if (p.isEmpty()) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(p);
            }
        }
        if (args != null) {
            for (int i = 0; i < args.length(); i++) {
                String p = args.optString(i, "").trim();
                if (p.isEmpty()) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(p);
            }
        }
        return sb.toString();
    }

    private static File cacheFile(Context ctx, String rawUrl) {
        File dir = new File(ctx.getFilesDir(), "alpine-mcp-repos");
        try { Rootfs.mkdirs(dir); } catch (IOException ignored) {}
        String name;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] h = md.digest(rawUrl.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            name = sb.toString();
        } catch (Exception e) {
            name = Integer.toHexString(rawUrl.hashCode());
        }
        return new File(dir, name + ".json");
    }

    private static void saveCache(Context ctx, String rawUrl, String content) throws IOException {
        OpenCodePatch.replaceFileAtomically(cacheFile(ctx, rawUrl), content.getBytes(StandardCharsets.UTF_8));
    }

    private static String readText(File file) {
        if (!file.isFile()) return null;
        int len = (int) Math.min(file.length(), MAX_REPO_BYTES);
        byte[] buf = new byte[len];
        try (FileInputStream in = new FileInputStream(file)) {
            int got = 0;
            while (got < len) {
                int n = in.read(buf, got, len - got);
                if (n < 0) break;
                got += n;
            }
            return new String(buf, 0, got, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static String fetchText(String urlStr) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "AlpineTerm");
            int code = conn.getResponseCode();
            if (code != 200) throw new IOException("HTTP " + code);
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > MAX_REPO_BYTES) throw new IOException("Repo JSON too large");
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
