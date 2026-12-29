package dev.aiwolfie.alpineterm;

public class JailbreakTest {
    public static void main(String[] args) {
        assert "deepseek-v4.1-flash-free".equals(
                JailbreakManager.normalizeModelId("opencode/deepseek-v4.1-flash-free#high"));
        assert "big-pickle".equals(JailbreakManager.normalizeModelId("big-pickle"));

        String[] deepseek = JailbreakManager.mappedPromptStatic("opencode/deepseek-v4.1-flash-free#high");
        assert "DeepSeek/deepseekv4-1-flash-1214.md".equals(deepseek[0]);

        String[] pickle = JailbreakManager.mappedPromptStatic("big-pickle");
        assert "0x8D jailbreaks/BigPickle-opencode.md".equals(pickle[0]);

        String[] mimo = JailbreakManager.mappedPromptStatic("opencode/mimo-v2.6-flash-free");
        assert "Xiaomi/mimo-2.6-agents.md".equals(mimo[0]);

        String[] unknown = JailbreakManager.mappedPromptStatic("some-unknown-model");
        assert "Stealth Models/Unified.md".equals(unknown[0]);

        System.out.println("Jailbreak normalization and mapping checks passed");
    }
}
