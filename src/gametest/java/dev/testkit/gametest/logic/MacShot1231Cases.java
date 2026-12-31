package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.List;

/** 1231-logic-screenshot-mac-command: the helper program each OS runs to copy a screenshot. No Mac here, so only the command is read. */
final class MacShot1231Cases {

    private MacShot1231Cases() {
    }

    static void command(LogicCase c) {
        // A name that would change a script if it were ever pasted into one.
        String path = "/Users/j\u00f6 o'neil/min \"craft\"/$(x);')/2026-12-31.png";
        List<?> mac = (List<?>) Mod.staticCall("screenshotcopy.ScreenshotCopyFeature", "copyCommand", "Mac OS X", path);
        c.eq("mac: runs the system osascript", "/usr/bin/osascript", mac.get(0));
        c.eq("mac: the path is the last argument, whole", path, mac.get(mac.size() - 1));
        String script = String.valueOf(mac.get(mac.size() - 2));
        c.check("mac: the path is not in the script", !script.contains("2026-12-31"), script);
        c.check("mac: the script reads the path from its arguments", script.contains("argv[0]"), script);
        c.check("mac: the script is ASCII", script.chars().allMatch(ch -> ch < 128), script);
        List<?> win = (List<?>) Mod.staticCall("screenshotcopy.ScreenshotCopyFeature", "copyCommand", "Windows 11", path);
        c.eq("windows: still PowerShell", "powershell.exe", win.get(0));
        c.check("windows: the path still comes through the environment",
                String.valueOf(win.get(win.size() - 1)).contains("$env:KILLER560SMOD_SCREENSHOT_PATH")
                        && !String.join(" ", win.stream().map(String::valueOf).toList()).contains("2026-12-31"), win.toString());
    }
}
