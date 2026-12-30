package dev.aiwolfie.alpineterm;

/** Upper bound only. Short prompts still measure to their content. */
final class BubbleWidth {
    static int limit(int available, boolean phone, int maxWidth) {
        return Math.min(maxWidth, Math.round(available * (phone ? .86f : .70f)));
    }
}
