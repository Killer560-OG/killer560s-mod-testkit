package dev.testkit.gametest.menu;

import dev.testkit.gametest.FileCalls;
import dev.testkit.gametest.hx.Session;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 1223-menu-accounts-file-calls (small-render-thread-io-1223): the open Swap Accounts screen looked at the shared proxy file twice
 * every tick on the game's thread; on 12-22 the disk held one look for 1.2 s and the title screen froze that long. Now no tick of
 * the screen touches a file, and another instance's Universal switch still shows on the open screen.
 */
final class AcctFileCalls1223Cases {

    private AcctFileCalls1223Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-accounts-file-calls", AcctFileCalls1223Cases::run);
    }

    private static void run(Session c) throws Exception {
        Path file = SwapAccountsCases.universalFile(c);
        String hook = System.getProperty("prismaccountswitcher.universalProxyFile");
        c.check(file != null && hook != null && file.toAbsolutePath().normalize().equals(Path.of(hook).toAbsolutePath().normalize()),
                "the mod's universal proxy file is " + file + ", not the test hook's " + hook);
        Files.deleteIfExists(file);
        try (SwapAccountsCases.Accounts accounts = new SwapAccountsCases.Accounts(c)) {
            Screen screen = SwapAccountsCases.open(c);
            AbstractWidget button = ScreenSweepCases.widget(c, screen, "Universal");
            c.check(button != null, "no Universal switch");
            c.ctx().waitTicks(20);
            FileCalls recording = FileCalls.start();
            c.ctx().waitTicks(80);
            List<FileCalls.Call> calls = recording.stop();
            List<FileCalls.Call> ticks = calls.stream().filter(x -> x.onRenderThread() && x.in("AccountSwitcherScreen.tick")).toList();
            long looks = calls.stream().filter(x -> x.in("ProxyConfig.universal")).count();
            c.note("80 ticks open: " + ticks.size() + " file calls from the screen's tick, " + looks + " looks at the shared proxy file");
            FileCalls.byPlace(calls.stream().filter(FileCalls.Call::onRenderThread).toList()).forEach(p -> c.note("render thread: " + p));

            // Another instance turns the shared proxy on, then off (a made-up local address).
            Files.createDirectories(file.getParent());
            for (boolean on : new boolean[]{true, false}) {
                Files.writeString(file, "{\"type\":\"SOCKS5\",\"host\":\"127.0.0.1\",\"port\":" + (on ? 1 : 2) + ",\"username\":\"\",\"password\":\"\",\"enabled\":" + on + "}");
                String want = on ? "ON" : "OFF";
                c.waitUntil("the open screen to say Universal " + want, mc -> SocialCases.plain(button).contains(want), 80);
            }
            c.check(ticks.isEmpty(), "the open screen made " + ticks.size() + " file calls on the game's thread in 80 ticks: " + FileCalls.byPlace(ticks));
            c.check(looks >= 2, "nothing looked at the shared proxy file in 80 ticks");
        } finally {
            Files.deleteIfExists(file);
        }
    }
}
