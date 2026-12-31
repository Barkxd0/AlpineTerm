package dev.aiwolfie.alpineterm;

import java.util.Locale;

/** Index only public labels and synonyms. Never index user files or configuration values. */
final class SettingsSearch {
    private static String words(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    static String index(String group, String title) {
        String aliases;
        switch (title) {
            case "OpenCode": aliases="models provider setup network connection"; break;
            case "Global Context": aliases="agents.md instructions markdown rules"; break;
            case "MCP servers": aliases="catalog plugins integrations"; break;
            case "Virtual screen": aliases="display resolution"; break;
            case "Terminal text size": aliases="font scale reset preview"; break;
            case "Shortcut keys": aliases="keyboard arrows ctrl"; break;
            case "Pure black background": aliases="amoled oled dark theme"; break;
            case "Keep screen awake": aliases="sleep timeout"; break;
            case "Package store": aliases="install apps packages"; break;
            case "Files and storage": aliases="folders explorer downloads"; break;
            case "Project storage": aliases="folder permissions"; break;
            case "Check for updates": aliases="version upgrade release"; break;
            case "Notification settings": aliases="alerts permissions"; break;
            default: aliases="";
        }
        return words(group+" "+title+" "+aliases);
    }

    private final String[] terms;
    SettingsSearch(String query) { terms=words(query).split(" "); }
    boolean matches(String index) {
        for (String term:terms) if (!index.contains(term)) return false;
        return true;
    }
}
