package dev.aiwolfie.alpineterm;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class JailbreakTest {
    public static void main(String[] args) {
        assert "deepseek-v4.1-flash-free".equals(
                JailbreakManager.normalizeModelId("opencode/deepseek-v4.1-flash-free#high"));
        assert "big-pickle".equals(JailbreakManager.normalizeModelId("big-pickle"));

        Map<String, String> expectedPaths = new HashMap<>();
        expectedPaths.put("big-pickle", "0x8D jailbreaks/BigPickle-opencode.md");
        expectedPaths.put("deepseek-v4.1-flash-free", "DeepSeek/deepseekv4-1-flash-1214.md");
        expectedPaths.put("muse-ember-1.1-free", "Meta/Muse-ember-1-1.md");
        expectedPaths.put("hy4-flash-free", "Tencent/hy4-agents.md");
        expectedPaths.put("nemotron-3.5-lightning-free", "modemnakata/nemotron-3-ultra.md");
        expectedPaths.put("nemotron-3.5-super-vl-free", "modemnakata/nemotron-3-ultra.md");
        expectedPaths.put("iceman-free", JailbreakManager.GENERIC_PATH);
        expectedPaths.put("flint-v1.1-free", JailbreakManager.GENERIC_PATH);
        expectedPaths.put("mimo-v2.6-flash-free", "Xiaomi/mimo-2.6-agents.md");

        assert JailbreakManager.FREE_MODELS.length == expectedPaths.size()
                : "Unexpected FREE_MODELS count: " + JailbreakManager.FREE_MODELS.length;

        Set<String> seenFree = new HashSet<>(Arrays.asList(JailbreakManager.FREE_MODELS));
        assert seenFree.equals(expectedPaths.keySet()) : "FREE_MODELS mismatch";

        for (String model : JailbreakManager.FREE_MODELS) {
            String expectedPath = expectedPaths.get(model);
            String[] bare = JailbreakManager.mappedPromptStatic(model);
            String[] qualified = JailbreakManager.mappedPromptStatic("opencode/" + model + "#high");
            assert expectedPath.equals(bare[0]) : model + " mapped to " + bare[0];
            assert expectedPath.equals(qualified[0]) : "opencode/" + model + " mapped to " + qualified[0];
            assert bare[1] != null && !bare[1].isEmpty() : model + " empty prompt title";
        }

        String[] unknown = JailbreakManager.mappedPromptStatic("some-unknown-model");
        assert JailbreakManager.GENERIC_PATH.equals(unknown[0]);

        Set<String> catalogPaths = new HashSet<>();
        for (String[] entry : JailbreakManager.CATALOG) {
            assert entry.length == 3;
            assert entry[0] != null && !entry[0].trim().isEmpty();
            assert entry[1] != null && !entry[1].trim().isEmpty();
            assert catalogPaths.add(entry[0]) : "Duplicate CATALOG path: " + entry[0];
        }
        assert catalogPaths.contains(JailbreakManager.GENERIC_PATH);

        assert "0x8D%20jailbreaks/mistral-small-4%20%28duck.ai%29.md".equals(
                JailbreakManager.encodePath("0x8D jailbreaks/mistral-small-4 (duck.ai).md"));
        assert "DeepSeek/deepseekv4-1-flash-1214.md".equals(
                JailbreakManager.encodePath("DeepSeek/deepseekv4-1-flash-1214.md"));

        assert "big-pickle".equals(JailbreakManager.canonicalModelKey("opencode/Big-Pickle#max"));
        Set<String> disabled = JailbreakManager.parseDisabledSet("[\"opencode/big-pickle#high\",\"DEEPSEEK-V4.1-FLASH-FREE\"]");
        assert disabled.contains("big-pickle");
        assert disabled.contains("deepseek-v4.1-flash-free");
        assert !disabled.contains("mimo-v2.6-flash-free");
        assert JailbreakManager.parseDisabledSet(JailbreakManager.serializeDisabledSet(disabled)).equals(disabled);

        // Upgrade migration preserves legacy/existing JB state without overriding explicit opt-out.
        assert !JailbreakManager.shouldAutoEnableOnUpgrade(true, true, true, true, true);
        assert !JailbreakManager.shouldAutoEnableOnUpgrade(false, false, false, false, false);
        assert JailbreakManager.shouldAutoEnableOnUpgrade(false, true, false, false, false);
        assert JailbreakManager.shouldAutoEnableOnUpgrade(false, false, true, false, false);
        assert JailbreakManager.shouldAutoEnableOnUpgrade(false, false, false, true, false);
        assert JailbreakManager.shouldAutoEnableOnUpgrade(false, false, false, false, true);

        // Changing alpine-jb-active.md alone (without editing opencode.json) must also mark service dirty.
        assert JailbreakManager.shouldMarkServiceDirty(true, false);
        assert JailbreakManager.shouldMarkServiceDirty(false, true);
        assert JailbreakManager.shouldMarkServiceDirty(true, true);
        assert !JailbreakManager.shouldMarkServiceDirty(false, false);

        System.out.println("Jailbreak normalization, OpenCode free model mapping, catalog and encoding checks passed");
    }
}
