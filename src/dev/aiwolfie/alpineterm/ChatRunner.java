package dev.aiwolfie.alpineterm;

import android.content.Context;
import org.json.*;
import java.io.*;
import java.util.*;
import java.util.function.BiConsumer;

final class ChatRunner {
    Approvals approvals;
    private volatile Process process;
    private volatile boolean stopped;

    private volatile String activeSession;
    private volatile Runnable abort;
    void stop() {
        if (stopped) return;
        stopped = true;
        Runnable cancel=abort;
        if(cancel!=null)new Thread(cancel,"oc-abort").start();
        Process p = process;
        if (p != null) p.destroy();
    }

    void run(Context context, String dir, String session, String agent, String model,
             String prompt, List<String> files, boolean linked, BiConsumer<String,String> event) {
        boolean answered = false;
        String diagnostic = "";
        try {
            if(linked){
                OpenCodeBridge bridge=OpenCodeBridge.get(context);
                activeSession = session;
                abort=()->{
                    try{bridge.abort(activeSession,dir);}
                    catch(Exception e){event.accept("error","Could not stop OpenCode. Check the terminal.");}
                };
                BiConsumer<String,String> updates=(kind, value) -> {
                    if ("session".equals(kind)) {
                        activeSession = value;
                        if (stopped) throw new java.util.concurrent.CancellationException();
                    }
                    event.accept(kind, value);
                };
                // The bridge only throws this specific exception before posting a prompt.
                for(int attempt=0;!stopped;attempt++) {
                    try {
                        bridge.send(activeSession,dir,agent,model,prompt,files,updates,approvals);
                        break;
                    } catch(OpenCodeBridge.BeforePromptDisconnect e) {
                        if(attempt>=2) throw e;
                        event.accept("activity","Reconnecting "+(attempt+1)+"/2");
                        Thread.sleep(1000L<<attempt);
                    }
                }
                return;
            }
            String binary = OpenCodePatch.guestBinary(context);
            if (binary == null) throw new IOException("Run install-opencode in the terminal first.");
            AlpineMcpServer mcp = AlpineMcpServer.get(context);
            if (mcp.enabled()) mcp.syncConfig(context);
            List<String> cmd = OpenCodePatch.prootPrefix(context);
            ProjectStorage.addBindings(context, cmd);
            Collections.addAll(cmd, "HOME=/root", "USER=root", "SHELL=/bin/sh", "LANG=C.UTF-8",
                    "TMPDIR=/tmp", "PATH=/root/.opencode/bin:/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin");
            cmd.addAll(EgressManager.proxyEnv(context));
            Collections.addAll(cmd,
                    // Use positional arguments so folder and prompt text never become shell syntax.
                    "/bin/sh", "-c", "cd \"$1\" || exit 1; shift; exec \"$@\"", "chat", dir,
                    binary, "run", "--format", "json", "--agent", agent);
            if (!session.isEmpty()) Collections.addAll(cmd, "--session", session);
            if (!model.isEmpty()) Collections.addAll(cmd, "--model", model);
            for (String path : files) Collections.addAll(cmd, "--file", path);
            Collections.addAll(cmd, "--", prompt);
            if (stopped) return;
            for (int attempt = 0; attempt < 2 && !stopped; attempt++) {
                answered = false;
                diagnostic = "";
                String attemptError = null;
                process = OpenCodePatch.guestBuilder(context, cmd).redirectErrorStream(true)
                        .redirectInput(new File("/dev/null")).start();
                if (stopped) process.destroy();
                try (BufferedReader stream = new BufferedReader(new InputStreamReader(process.getInputStream(), "UTF-8"))) {
                    String line;
                    while (!stopped && (line = stream.readLine()) != null) {
                        JSONObject o;
                        try { o = new JSONObject(line); }
                        catch (JSONException e) {
                            if (!line.trim().isEmpty()) diagnostic = line.substring(0, Math.min(500, line.length()));
                            continue;
                        }
                        if (o.has("sessionID")) event.accept("session", o.getString("sessionID"));
                        JSONObject part = o.optJSONObject("part");
                        switch (o.optString("type")) {
                            case "text":
                                if (part != null && !part.optString("text").isEmpty()) {
                                    event.accept("reply", part.getString("text"));
                                    answered = true;
                                }
                                break;
                            case "tool_use":
                                if (part != null) event.accept("tool", part.optString("tool", "Tool"));
                                break;
                            case "error":
                                JSONObject error = o.optJSONObject("error");
                                JSONObject data = error == null ? null : error.optJSONObject("data");
                                attemptError = data == null ? o.optString("error","OpenCode error")
                                        : data.optString("message",error.optString("name","OpenCode error"));
                                break;
                        }
                        if (attemptError != null) break;
                    }
                }
                int exit = process.waitFor();
                if (attemptError == null && !stopped && (exit != 0 || !answered)) {
                    attemptError = diagnostic.trim().isEmpty()
                            ? "OpenCode exited without a reply (" + exit + "). Check your model in Settings."
                            : diagnostic.trim();
                }
                if (attemptError == null || stopped) break;
                EgressManager egress = EgressManager.get(context);
                if (attempt == 0 && !answered && EgressManager.isQuotaText(attemptError) && egress.canAutoRotate()) {
                    try { EgressManager.clearSessionFreeLimits(context); } catch (Exception ignored) {}
                    event.accept("activity", "Usage limit hit · rotating exit…");
                    EgressManager.RotateResult rot = egress.rotateBlocking(context, false, new EgressManager.Listener() {
                        @Override public void onProgress(String message) { event.accept("activity", message); }
                        @Override public void onDone(boolean ok, String message) {}
                    });
                    if (rot.ok && !stopped) {
                        event.accept("activity", rot.message + " · retrying");
                        continue;
                    }
                    throw new IOException(attemptError + (rot.message.isEmpty() ? "" : "\nAuto-rotation failed: " + rot.message));
                }
                throw new IOException(attemptError);
            }
        } catch (Exception e) {
            if (!stopped) event.accept("error", e.getMessage() == null ? e.toString() : e.getMessage());
        } finally {
            if (process != null && process.isAlive()) process.destroy();
            event.accept("done", stopped ? "Stopped" : "");
        }
    }
}
