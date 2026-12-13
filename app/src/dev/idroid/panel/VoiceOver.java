// SPDX-License-Identifier: GPL-3.0-or-later

package dev.idroid.panel;

import android.content.Context;
import android.os.FileObserver;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;

/** Watch the iPad's preferences directory because iPadOS replaces the plist on save. */
final class VoiceOver extends FileObserver {
    private static final String NAME = "com.apple.Accessibility.plist";
    private final PanelView panel;
    private final ProcessBuilder read;

    VoiceOver(Context c, PanelView panel) {
        this(c, panel, new File(Device.PAD.home(c), "root/private/var/mobile/Library/Preferences"));
    }

    @SuppressWarnings("deprecation")
    private VoiceOver(Context c, PanelView panel, File prefs) {
        super(prefs.getPath(), MOVED_TO | CLOSE_WRITE | DELETE | MOVED_FROM);
        this.panel = panel;
        read = new ProcessBuilder(c.getApplicationInfo().nativeLibraryDir + "/libfwprep.so", "voiceover",
                new File(prefs, NAME).getPath());
    }

    void start() {
        startWatching();
        refresh();
    }

    @Override
    public void onEvent(int event, String path) {
        if (NAME.equals(path)) refresh();
    }

    private synchronized void refresh() {
        try {
            Process p = read.start();
            try (InputStream out = p.getInputStream()) {
                if (p.waitFor() != 0) return;
                boolean enabled = out.read() == 't';
                panel.post(() -> panel.setVoiceOver(enabled));
            }
        } catch (IOException e) {
            Log.w("iDroid", "Reading iPad VoiceOver settings", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
