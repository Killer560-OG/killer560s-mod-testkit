package dev.testkit.gametest.logic;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.PhoneAwayKit;
import dev.testkit.gametest.PhoneKit;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 1228-logic-phonelink-away (mod phone-autoclose-1228): a game a phone opened closes once, 5 minutes after the last phone went or after it
 * was ready; a phone that comes back starts the count again; a game opened at the PC and one with the switch off stay open.
 */
final class PhoneAway1228Cases {

    static ClientGameTestContext ctx;

    private PhoneAway1228Cases() {
    }

    static void away(LogicCase c) throws Exception {
        if (!Mod.has(PhoneAwayKit.AWAY)) {
            c.check("Close Game When Phone Leaves is in this jar", false, "no PhoneAway");
            return;
        }
        Path note = PhoneAwayKit.file("phonelink", "closed.txt");
        try {
            // Opened at the PC: no mark, one of an older process with this number, one of another process.
            for (String mark : new String[]{null, PhoneAwayKit.mine(-5_000), "1" + PhoneAwayKit.mine(0), "x"}) {
                PhoneAwayKit g = new PhoneAwayKit(ctx, mark, false, true);
                c.check("opened at the PC (" + (mark == null ? "no mark" : mark.length() + " characters") + "): stays open", !g.fromPhone() && g.later(600, 0) == 0, "closed " + g.closes);
            }

            Files.createDirectories(note.getParent());
            Files.writeString(note, "5");
            PhoneAwayKit g = new PhoneAwayKit(ctx, PhoneAwayKit.mine(0), false, true);
            c.check("the helper's mark is taken", g.fromPhone(), "");
            c.check("an open game takes the old reason away", !Files.exists(note), "");
            c.eq("no phone ever came, 4:59 after it was ready", 0, g.later(4, 59));
            long log = LogTap.mark(), at = System.currentTimeMillis();
            c.eq("5:00: it closes", 1, g.closedByItself(0, 1));
            c.eq("only once", 1, g.later(60, 0));
            c.eq("one log line says why", 1L, LogTap.since(log).stream().filter(l -> l.contains("closing the game: a phone opened it")).count());
            c.check("the reason is left for the phone", Files.exists(note) && Long.parseLong(Files.readString(note)) >= at, "");

            g = new PhoneAwayKit(ctx, PhoneAwayKit.mine(0), false, true);
            PhoneKit p = PhoneKit.attach(ctx, false, false);
            g.awaitConnected(true); // the link's thread looks once a second: the wiring
            c.check("the phone is connected", g.connected(), "");
            c.eq("connected for an hour: open", 0, g.later(60, 0));
            g.leaves(p);
            c.check("the phone went", !g.connected(), "");
            c.eq("gone for 4:50: open", 0, g.later(4, 50));
            g.comes(p);
            c.check("it is back", g.connected(), "");
            g.leaves(p);
            c.eq("gone again for 4:50: open", 0, g.later(4, 50));
            c.eq("and for 5:00: closed", 1, g.later(0, 10));

            g = new PhoneAwayKit(ctx, PhoneAwayKit.mine(0), false, true);
            ctx.runOnClient(mc -> Mod.set(PhoneKit.CFG, "setCloseAway", false));
            c.check("switch off: stays open", g.fromPhone() && g.later(600, 0) == 0, "closed " + g.closes);
            ctx.runOnClient(mc -> {
                Mod.set(PhoneKit.CFG, "setCloseAway", false);
                Mod.call(Mod.staticCall(PhoneKit.CFG, "getInstance"), "save");
                Mod.staticCall(PhoneKit.CFG, "load");
            });
            c.check("the switch is saved", !(Boolean) Mod.call(Mod.staticCall(PhoneKit.CFG, "getInstance"), "isCloseAway"), "");
        } finally {
            PhoneAwayKit.clean(ctx);
            ctx.runOnClient(mc -> Mod.call(Mod.staticCall(PhoneKit.CFG, "getInstance"), "save"));
            Files.deleteIfExists(note);
        }
    }
}
