package dev.aiwolfie.alpineterm;

/** A connected server can publish the list and its default at different times. */
final class ModelDiscovery {
    private static final int[] DELAYS = {500, 1500, 3000, 6000, 10000, 15000};
    static int retryDelay(int retries, boolean hasList, boolean hasDefault) {
        if (hasList && hasDefault) return -1;
        return retries < DELAYS.length ? DELAYS[retries] : -1;
    }

    static String label(String name, String id) {
        if (name != null && !name.trim().isEmpty() && !"null".equals(name)) return name;
        return id.substring(id.lastIndexOf('/') + 1);
    }
}
