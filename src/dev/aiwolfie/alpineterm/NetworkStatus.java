package dev.aiwolfie.alpineterm;

import java.util.ArrayDeque;

final class NetworkStatus {
    private final ArrayDeque<String> events = new ArrayDeque<>();
    private String last;

    static String status(boolean connected, boolean portal, boolean validated, boolean internet) {
        if (!connected) return "Offline";
        if (portal) return "Sign in required";
        if (!internet) return "Local only";
        return validated ? "Online" : "Internet unverified";
    }

    void changed(String time, String state) {
        if (state.equals(last)) return;
        last = state;
        record(time, state);
    }

    void record(String time, String event) {
        if (events.size() == 12) events.removeLast();
        events.addFirst(time + "   " + event);
    }

    String history() { return String.join("\n\n", events); }

    void clear() { events.clear(); }
}
