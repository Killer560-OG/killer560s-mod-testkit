package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/**
 * 1206-logic-safefix: the relay hello never declares the real build beyond what the player shows, and a gated mod
 * command whose feature is off is kept off the wire (Fabric would send it to the server as typed).
 */
final class SafeFix1206Cases {

    private static final String USERS = "modusers.ModUserConfig";
    private static final String OFF = "util.OffCommands";

    private SafeFix1206Cases() {
    }

    static void safefix(LogicCase c) throws Exception {
        try (AutoCloseable a = Mod.with(USERS, "Share", false); AutoCloseable b = Mod.with(USERS, "ShareAs", "cheat")) {
            c.eq("showing nothing: the hello declares legit", "legit", Mod.call(Mod.cfg(USERS), "helloVariant"));
            Mod.set(USERS, "setShare", true);
            c.eq("showing as the build allows: the hello declares what is shown", Mod.isCheat() ? "cheat" : "legit",
                    Mod.call(Mod.cfg(USERS), "helloVariant"));
            Mod.set(USERS, "setShareAs", "legit");
            c.eq("showing as legit: the hello declares legit", "legit", Mod.call(Mod.cfg(USERS), "helloVariant"));
        }
        gate(c, "ap3.Ap3Config", "ap3 help");
        gate(c, "autoroutes.AutoRoutesConfig", "ar list");
        gate(c, "autoroutes.AutoRoutesConfig", "autoroutes");
        gate(c, "screenshotcopy.ScreenshotCopyConfig", "k560screenshot edit x.png");
        Object termism = Mod.staticCall("termism.TermismConfig", "isEnabled");
        Mod.staticCall("termism.TermismConfig", "setEnabled", false);
        c.eq("/termism with its feature off is not sent", false, Mod.staticCall(OFF, "allow", "termism"));
        Mod.staticCall("termism.TermismConfig", "setEnabled", termism);
        c.eq("a command that is not a gated root is sent", true, Mod.staticCall(OFF, "allow", "pv someone"));
        c.eq("a longer word starting with a gated root is sent", true, Mod.staticCall(OFF, "allow", "ap3x"));
    }

    private static void gate(LogicCase c, String cfg, String command) {
        // The raw flag where the config has one: isEnabled() also folds in the build's gate.
        String flag = cfg.endsWith("ScreenshotCopyConfig") ? "EditorEnabled" : "EnabledRaw";
        String setter = cfg.endsWith("ScreenshotCopyConfig") ? "setEditorEnabled" : "setEnabled";
        Object was = Mod.call(Mod.cfg(cfg), "is" + flag);
        try {
            Mod.set(cfg, setter, false);
            c.eq("/" + command + " with its feature off is not sent", false, Mod.staticCall(OFF, "allow", command));
            Mod.set(cfg, setter, true);
            c.eq("/" + command + " with its feature on is sent", true, Mod.staticCall(OFF, "allow", command));
        } finally {
            Mod.set(cfg, setter, was);
        }
    }
}
