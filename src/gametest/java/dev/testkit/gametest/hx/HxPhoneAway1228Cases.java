package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.PhoneAwayKit;
import dev.testkit.gametest.mod.Mod;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * 1228-hx-phonelink-away (mod phone-autoclose-1228): on a server, in a dungeon run, with an automation running, a menu open and keys pressed
 * at the PC, a game a phone opened still closes 5 minutes after the phone went. With KM_REALCLOSE=1 the game really ends there, which also
 * ends the run: started by hand, judged by the client's log.
 */
final class HxPhoneAway1228Cases {

    private HxPhoneAway1228Cases() {
    }

    static void register(Session s) {
        s.test("1228-hx-phonelink-away", HxPhoneAway1228Cases::away);
    }

    private static void away(Session c) {
        c.check(Mod.has(PhoneAwayKit.AWAY), "no Close Game When Phone Leaves in this jar");
        boolean real = "1".equals(System.getenv("KM_REALCLOSE"));
        AtomicBoolean busy = new AtomicBoolean(true);
        PhoneAwayKit g = new PhoneAwayKit(c.ctx(), PhoneAwayKit.mine(0), real);
        try {
            c.ctx().runOnClient(mc -> {
                if (!(Boolean) Mod.staticCall("secrets.DungeonState", "isSimOverrideActive")) Mod.staticCall("secrets.DungeonState", "toggleSimOverride");
                Mod.staticCall("modules.Activities", "register", "testkit", (BooleanSupplier) busy::get, (Consumer<String>) why -> busy.set(false));
            });
            c.ctx().getInput().pressKey(o -> o.keyInventory);
            c.waitUntil("the inventory", mc -> McCompat.screen(mc) != null, 60);
            c.check(g.fromPhone() && c.onClient(mc -> (Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon")
                    && (Boolean) Mod.staticCall("modules.Activities", "anyDriving")), "not a phone's game in a run with an automation on");
            c.check(g.later(4, 55) == 0, "closed after 4:55");
            c.ctx().getInput().moveCursor(40, 40);
            c.ctx().getInput().pressKey(o -> o.keyInventory);
            c.ctx().getInput().pressKey(o -> o.keyInventory);
            c.waitUntil("the inventory again", mc -> McCompat.screen(mc) != null, 60);
            c.check(g.later(0, 6) == 1, "in a run, with an automation, a menu and someone at the PC: closed " + g.closes + " times after 5:01");
            c.check(busy.get(), "the automation was stopped before the end");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("modules.Activities", "remove", "testkit");
                if ((Boolean) Mod.staticCall("secrets.DungeonState", "isSimOverrideActive")) Mod.staticCall("secrets.DungeonState", "toggleSimOverride");
                McCompat.setScreen(mc, null);
            });
            PhoneAwayKit.clean(c.ctx());
        }
    }
}
