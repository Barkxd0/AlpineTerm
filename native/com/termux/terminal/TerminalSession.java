// Modified for Ubuntu Terminal on 2026-12-27. See NOTICE.md for changes and attribution.
package com.termux.terminal;

import java.nio.charset.StandardCharsets;

/** Ubuntu Terminal adapter. The service owns the PTY transport and the main thread owns the emulator. */
public abstract class TerminalSession extends TerminalOutput {
    private final TerminalSessionClient client;
    private final TerminalEmulator emulator;

    protected TerminalSession(TerminalSessionClient client) {
        this.client = client;
        emulator = new TerminalEmulator(this,80,24,9,18,5000,client);
    }
    public final TerminalEmulator getEmulator() {return emulator;}
    public void updateSize(int columns,int rows,int cw,int ch) {
        emulator.resize(columns,rows,cw,ch);
    }
    public final void writeCodePoint(boolean escape,int value) {
        if (!Character.isValidCodePoint(value)) return;
        write((escape ? "\033" : "") + new String(Character.toChars(value)));
    }
    public final void titleChanged(String old,String now) {client.onTitleChanged(this);}
    public final void onCopyTextToClipboard(String text) {client.onCopyTextToClipboard(this,text);}
    public final void onPasteTextFromClipboard() {client.onPasteTextFromClipboard(this);}
    public final void onBell() {client.onBell(this);}
    public final void onColorsChanged() {client.onColorsChanged(this);}
}
