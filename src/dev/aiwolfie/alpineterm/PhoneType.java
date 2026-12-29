package dev.aiwolfie.alpineterm;

/** Sizes are in sp so Android still applies the user's font scale. */
final class PhoneType {
    static float compact(float sp,float scale) {
        float reduction=Math.min(0.09f,Math.max(0,scale-1f)*0.30f);
        float factor=sp>=14 ? .88f : .92f;
        return Math.min(sp,Math.max(9.5f,sp*(factor-reduction)));
    }
}
