package dev.testkit.gametest.menu;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.PhoneKit;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.Map;

/**
 * 1225-menu-phonelink-hold (mod phone-app-link-1225): a command never closes an open terminal; a Stop from the phone outlives a world
 * change and Auto Relist, with a Relist Now waiting and its timed look due, neither sends /ah nor ends the hold; the phone's Relist Now
 * does both after its confirm (so the macro does act here). The Emergency Cancel Key's hold still ends on a world change.
 */
final class Phone1225MenuCases {

    private static final String MACRO = "macrostop.MacroStop", RELIST = "ahflip.AhRelistMacro", AH = "ahflip.AhFlipConfig";

    private Phone1225MenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1225-menu-phonelink-hold", Phone1225MenuCases::hold);
    }

    private static boolean held(Session c) {
        return c.onClient(mc -> (Boolean) Mod.staticCall(MACRO, "emergencyHeld"));
    }

    private static int sent(Session c, String command) {
        return (int) c.commands().stream().filter(command::equals).count();
    }

    private static String confirmed(Session c, PhoneKit p, String action, Object... kv) {
        long id = p.act(action, kv);
        p.say(PhoneKit.body("confirm", "cid", String.valueOf(p.cid(c.ctx(), id))));
        String code = p.code(c.ctx(), id);
        c.ctx().waitTicks(10);
        return code;
    }

    /** Both ends on solid ground: a fall after the change is not what is tested. */
    private static void toNetherAndBack(Session c, double[] back) {
        String nether = "execute in minecraft:the_nether run ";
        c.server().command(nether + "forceload add -16 -16 15 15");
        c.server().command(nether + "fill -3 100 -3 3 100 3 minecraft:stone");
        c.server().command(nether + "fill -3 101 -3 3 104 3 minecraft:air");
        for (String where : new String[]{"minecraft:the_nether", "minecraft:overworld"}) {
            c.server().command("execute in " + where + " run tp @a "
                    + (where.endsWith("nether") ? "0.5 101 0.5" : back[0] + " " + back[1] + " " + back[2]));
            c.waitUntil("to be in " + where, mc -> mc.level != null && mc.level.dimension().toString().contains(where), 400);
            c.ctx().waitTicks(20);
        }
    }

    static void hold(Session c) throws Exception {
        c.check(PhoneKit.here(), "no Phone App in this jar");
        MenuKit.reset(c);
        double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        String ip = c.onClient(mc -> mc.getCurrentServer() == null ? null : mc.getCurrentServer().ip);
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            c.ctx().runOnClient(mc -> {
                if (mc.getCurrentServer() != null) mc.getCurrentServer().ip = "mc.hypixel.net";
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall(RELIST, "resetForTest");
            });
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", FlipCroesusCases.menu("Auction House", 4,
                    Map.of(11, FlipCroesusCases.item("minecraft:gold_block", "§6Browse Auction House")), Map.of())));
            PhoneKit p = PhoneKit.attach(c.ctx(), true, false);

            // A command never closes a terminal.
            c.hx().call("menu.terminal", "type", "NUMBERS", "seed", 13);
            c.waitUntil("the terminal", mc -> McCompat.screen(mc) != null, 100);
            String code = confirmed(c, p, "skyblock");
            // Judged at the end, so a jar that fails here still runs the Stop part.
            boolean kept = code.equals("refused") && sent(c, "skyblock") == 0 && c.onClient(mc -> McCompat.screen(mc) != null);
            String terminal = "with a terminal open /skyblock answered " + code + ", commands " + c.commands();

            boolean cheat = Mod.isCheat();
            if (cheat) {
                cfg.set(AH, "FlipperEnabled", false).set(AH, "AutoRelist", true);
                // Relist Now pressed while a menu is open: it waits.
                c.ctx().runOnClient(mc -> {
                    Mod.staticCall(RELIST, "noteBoughtForTest", "DIAMOND", "Diamond");
                    Mod.staticCall(RELIST, "requestNow");
                });
                c.ctx().waitTicks(10);
            }
            code = p.code(c.ctx(), p.act("stop"));
            c.check(code.equals("ok") && held(c), "Stop answered " + code + ", held " + held(c));
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            c.hx().call("menu.close");
            if (cheat) c.ctx().runOnClient(mc -> Mod.staticCall(RELIST, "bidsCheckForTest", 0L));
            c.ctx().waitTicks(200);
            c.check(sent(c, "ah") == 0 && held(c), "under the Stop: commands " + c.commands() + ", held " + held(c));
            toNetherAndBack(c, at);
            c.ctx().waitTicks(140);
            c.check(held(c), "a world change ended the phone's Stop");
            c.check(sent(c, "ah") == 0, "Auto Relist went after a world change: " + c.commands());

            if (cheat) {
                code = confirmed(c, p, "ah.relist");
                c.waitUntil("the hold to end on the phone's Relist Now", mc -> !(Boolean) Mod.staticCall(MACRO, "emergencyHeld"), 40);
                c.ctx().waitTicks(60);
                c.check(code.equals("ok") && sent(c, "ah") == 1, "the phone's Relist Now answered " + code + ", commands " + c.commands());
            } else {
                c.ctx().runOnClient(mc -> Mod.staticCall(MACRO, "release", "testkit"));
            }

            c.ctx().runOnClient(mc -> {
                Mod.set("macrostop.MacroStopConfig", "setEmergencyCancelKeyCode", 74);
                Mod.staticCall(MACRO, "onPress", 74, "J", false, false);
            });
            c.check(held(c), "the Emergency Cancel Key set no hold");
            toNetherAndBack(c, at);
            c.check(!held(c), "the Emergency Cancel Key's hold outlived a world change");
            c.check(kept, terminal);
            c.note("commands " + c.commands());
        } finally {
            PhoneKit.clean(c.ctx());
            c.ctx().runOnClient(mc -> {
                Mod.set("macrostop.MacroStopConfig", "setEmergencyCancelKeyCode", -1);
                Mod.staticCall(MACRO, "release", "testkit");
                Mod.staticCall(RELIST, "resetForTest");
                if (mc.getCurrentServer() != null) mc.getCurrentServer().ip = ip;
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                McCompat.setScreen(mc, null);
            });
            c.hx().call("menu.close");
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", JsonNull.INSTANCE));
            c.server().command("execute in minecraft:overworld run tp @a " + at[0] + " " + at[1] + " " + at[2]);
            MenuKit.reset(c);
        }
    }
}
