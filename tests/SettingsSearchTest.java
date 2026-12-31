package dev.aiwolfie.alpineterm;

import java.util.Locale;

public final class SettingsSearchTest {
    public static void main(String[] args) {
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        String global=SettingsSearch.index("AI & Automation","Global Context");
        String font=SettingsSearch.index("Terminal appearance","Terminal text size");
        String store=SettingsSearch.index("Workspace & Tools","Package store");
        for(String q:new String[]{"AGENTS.md","  agents MD ","ai instructions","GLOBAL","markdown context","", "   ", "AI & Automation"})
            assert new SettingsSearch(q).matches(global):q;
        assert new SettingsSearch("font").matches(font);
        assert new SettingsSearch("size terminal").matches(font);
        assert new SettingsSearch("install pack").matches(store);
        assert !new SettingsSearch("terminal").matches(store);
        assert !new SettingsSearch("terminal font").matches(global);
        assert !new SettingsSearch("unknown").matches(font);
        System.out.println("Settings search labels, synonyms, word order, punctuation and locale checks passed");
    }
}
