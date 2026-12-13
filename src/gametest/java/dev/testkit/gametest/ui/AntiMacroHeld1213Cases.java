package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1213-ui-antimacro-held (mod antimacro-hold-1213): Anti Macro Check is held for after 2.0 and cheat only then. No card,
 * no packet taps and no What's New line unless the jar has Remove-for-2.0 features on and is a cheat jar.
 */
final class AntiMacroHeld1213Cases {

    private AntiMacroHeld1213Cases() {
    }

    static void check(UiCase c) throws Exception {
        boolean want = !Mod.removedFor20() && Mod.isCheat();
        try (AutoCloseable all = MenuLayoutCases.allTested(c)) {
            ModScreenDriver d = MenuLayoutCases.driver(c);
            List<ModScreenDriver.Node> flat = new ArrayList<>();
            ModScreenDriver.flatten(c.onClient(mc -> d.tree()), flat);
            long cards = flat.stream().filter(n -> n.path().contains("Anti Macro")).count();
            int taps = 0;
            for (Class<?> target : new Class<?>[]{net.minecraft.client.multiplayer.ClientPacketListener.class,
                    net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl.class}) {
                for (java.lang.reflect.Method m : target.getDeclaredMethods()) {
                    if (m.getName().contains("antiMacro")) {
                        taps++;
                    }
                }
            }
            for (int i = 0; i < 200 && c.onClient(mc -> Mod.staticCall("whatsnew.WhatsNewData", "get") == null); i++) {
                Thread.sleep(50);
            }
            boolean news = String.valueOf((Object) c.onClient(mc -> Mod.staticCall("whatsnew.WhatsNewData", "get")))
                    .contains("Anti Macro Check");
            c.note("want " + want + "; flat tabs " + flat.size() + "; cards " + cards + "; packet taps " + taps
                    + "; What's New line " + news);
            c.check(flat.size() > 100, "the menu tree was not read: " + flat.size() + " tabs");
            c.check((cards > 0) == want, cards + " Anti Macro card(s), wanted " + want);
            c.check(taps == (want ? 3 : 0), taps + " Anti Macro mixin handler(s), wanted " + (want ? 3 : 0));
            c.check(news == want, "What's New names Anti Macro Check: " + news + ", wanted " + want);
            MenuLayoutCases.close(c, d);
        }
    }
}
