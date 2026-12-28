package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;
import dev.testkit.gametest.Fixtures;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.WireTicks;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.world.inventory.ContainerInput;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * A menu the mod keeps hidden shows no screen, so AP3 walks on under it and the server holds his movement input with the menu
 * open. GrimAC MultiActionsC drops a menu click sent then, except in the tick the menu opened: the click of a menu that fills
 * with its window ("open") goes at once under the walk, the click of one that fills four server ticks later ("late") waits for
 * ONE client tick of released input and the walk is back in the click's own tick. Fast Leap (his left click), Auto Leap (the
 * crystal line) and Pet Wheel on a 22-block AP3 run, judged on the wire and by the clicks the server handled; the same-tick
 * rows put his use, attack, hotbar swap, container click, a teleport and a second pickup line beside the click. Run on default
 * and experimental GrimAC.
 */
final class Ap3HiddenMenu1222Cases {

    private static final double START = 70.5;
    private static final double STOP = 92.5;
    private static final int Y = 220;
    private static final double Z = 90.5;
    private static final String EXEC = "ap3.Ap3Executor";
    private static final String PETS = "petwheel.PetWheelConfig";
    private static final String SUMMONER = "petwheel.PetSummoner";

    private Ap3HiddenMenu1222Cases() {
    }

    static void register(Session s) {
        for (int late : new int[] {0, 4}) {
            String when = late == 0 ? "open" : "late";
            s.test("1222-ap3-fastleap-" + when, c -> run(c, "fast", late, null));
            s.test("1222-ap3-autoleap-" + when, c -> run(c, "auto", late, null));
            s.test("1222-ap3-petwheel-" + when, c -> run(c, "pet", late, null));
        }
        for (String act : new String[] {"use", "attack", "swap", "click", "tp", "again"}) {
            s.test("1222-ap3-autoleap-late-same-" + act, c -> run(c, "auto", 4, act));
        }
    }

    private static void run(Session c, String how, int late, String act) throws Exception {
        boolean leap = !how.equals("pet");
        if (!CrystalLeap1112Cases.cheat()) {
            c.skipLegit("legit jar: AP3 is cheat-only");
            return;
        }
        List<AutoCloseable> undo = new ArrayList<>();
        AutoCloseable on = CrystalLeap1112Cases.setUp(c, how.equals("fast") ? "FAST" : "AUTO", false);
        try {
            c.server().command("forceload add 64 84 100 96");
            c.server().sync(20);
            c.server().command("fill 68 219 89 98 219 91 minecraft:stone");
            JsonObject menu = leap ? CrystalLeap1112Cases.menu() : Fixtures.byId("menus.pets").payload().getAsJsonObject().deepCopy();
            menu.addProperty("late", late);
            if (leap) {
                c.hx().call("menu.onUse", "id", "SPIRIT_LEAP", "menu", menu);
            } else {
                undo.add(c.onClient(mc -> Mod.with(PETS, "Enabled", true)));
                undo.add(c.onClient(mc -> Mod.with(PETS, "HideMenuWhileSummoning", true)));
                c.hx().call("menu.onCommand", "name", "pets", "menu", menu);
            }
            int slot = leap ? 13 : 10;
            if ("use".equals(act)) {
                c.hx().give(5, "minecraft:stick");
            }
            undo.add(c.onClient(mc -> Mod.with(Ap3TermAuraCases.AP3_CONFIG, "Enabled", true)));
            c.onClient(mc -> Mod.staticCall(Ap3TermAuraCases.FEATURE, "setForceDungeon", true));
            Ap3AuraLook1116Cases.stopAp3(c);
            TerminalAuraCases.tp(c, START, Y, Z, -90f);
            c.ctx().waitTicks(10);
            Object align = Ap3AuraLook1116Cases.node("FAST_ALIGN", START, Y, Z, -90f, 2.0);
            Object run = Ap3AuraLook1116Cases.node("RUN", START, Y, Z, -90f, 1.0);
            Object stop = Ap3AuraLook1116Cases.node("STOP", STOP, Y, Z, -90f, 2.0);
            String me = CrystalLeap1112Cases.self(c);
            long handled = handled(c, slot);
            long mark = LogTap.mark();
            WireTicks.start();
            c.onClient(mc -> {
                Ap3TermAuraCases.setChain(align, run, stop);
                return null;
            });
            c.waitUntil("AP3 to walk him 3 blocks", mc -> mc.player.getX() > START + 3, 80);
            if (how.equals("auto")) {
                CrystalLeap1112Cases.line(c, CrystalLeap1112Cases.pickup(me));
            } else if (how.equals("fast")) {
                c.check(c.onClient(mc -> (Boolean) Mod.staticCall(CrystalLeap1112Cases.FF, "onLeftClick")), "premise: Fast Leap did not take his left click");
            } else {
                boolean asked = c.onClient(mc -> {
                    try {
                        return (Boolean) Mod.staticCall(SUMMONER, "request", Mod.cls("petwheel.PetEntry").getDeclaredConstructor(String.class,
                                String.class, String.class, int.class, String.class).newInstance("hx-pet-1", "Golden Dragon", "LEGENDARY", 100, null));
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                });
                c.check(asked, "premise: PetSummoner refused the summon");
            }
            boolean done = false;
            boolean teleported = false;
            boolean screen = false;
            boolean injected = false;
            for (int t = 0; t < 80 && !done; t++) {
                c.ctx().waitTick();
                int tick = t;
                boolean open = c.onClient(mc -> mc.player.containerMenu != mc.player.inventoryMenu);
                screen |= c.onClient(mc -> dev.testkit.compat.McCompat.screen(mc) != null);
                // the input the server holds from the tick that just ended is blank: whatever goes in now shares the click's tick
                boolean paused = open && c.onClient(mc -> {
                    var in = mc.player.getLastSentInput();
                    return !(in.forward() || in.backward() || in.left() || in.right() || in.jump() || in.shift());
                });
                if (open && "swap".equals(act)) {
                    c.onClient(mc -> {
                        mc.player.getInventory().setSelectedSlot(4 + tick % 2);
                        return null;
                    });
                } else if (open && "again".equals(act)) {
                    CrystalLeap1112Cases.line(c, CrystalLeap1112Cases.pickup(me));
                } else if (open && "tp".equals(act) && !teleported) {
                    teleported = true;
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                } else if (paused && !injected && act != null) {
                    injected = true;
                    c.onClient(mc -> {
                        switch (act) {
                            case "use" -> {
                                mc.player.getInventory().setSelectedSlot(5);
                                KeyMapping.click((InputConstants.Key) Mod.field(mc.options.keyUse, "key"));
                            }
                            case "attack" -> KeyMapping.click((InputConstants.Key) Mod.field(mc.options.keyAttack, "key"));
                            case "click" -> mc.gameMode.handleContainerInput(mc.player.containerMenu.containerId,
                                    mc.player.containerMenu.slots.size() - 5, 0, ContainerInput.PICKUP, mc.player);
                            default -> {
                            }
                        }
                        return null;
                    });
                }
                done = leap ? CrystalLeap1112Cases.cooldown(c) > 0 : !c.onClient(mc -> (Boolean) Mod.staticCall(SUMMONER, "isBusy"));
            }
            for (int t = 0; t < 160 && c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "isRunning")); t++) {
                c.ctx().waitTick();
            }
            c.ctx().waitTicks(10);
            WireTicks.stop();
            double x = c.onClient(mc -> mc.player.getX());
            List<WireTicks.Sent> wire = WireTicks.packets();
            List<WireTicks.Sent> asks = wire.stream().filter(p -> leap ? p.is("use_item") : p.is("command pets")).toList();
            List<WireTicks.Sent> clicks = wire.stream().filter(p -> p.is("click ") && p.text().endsWith(" " + slot)).toList();
            for (WireTicks.Sent p : clicks) {
                c.note("click tick " + WireTicks.show(wire, p.tick()) + ", movement held by the server: " + p.held());
            }
            List<String> waited = LogTap.since(mark).stream().filter(l -> l.contains("the server still has his movement input")).toList();
            c.note("asked on ticks " + asks.stream().map(WireTicks.Sent::tick).toList() + ", clicked on " + clicks.stream().map(WireTicks.Sent::tick).toList()
                    + ", server handled " + (handled(c, slot) - handled) + ", gate " + waited + ", ended at x " + x);
            c.check(done, "the hidden menu's click never went (nothing tested)");
            c.check(!screen, "premise: a screen showed, so the menu was not hidden");
            // a hidden pet summon stops the walk itself until its click, and /pets waits for that stop to go out (GrimAC ChatC)
            c.check(asks.size() == 1 && asks.get(0).held() == leap, "premise: want one ask, " + (leap ? "with" : "without")
                    + " AP3's input on the server, got " + asks);
            c.check(clicks.size() == 1, clicks.size() + " menu clicks, want 1");
            c.check(clicks.get(0).held() == (leap && late == 0), leap && late == 0 ? "premise: the menu that filled at once was not clicked under the walk"
                    : "the click went out while the server held his movement input");
            c.check(handled(c, slot) - handled == 1, "the server handled " + (handled(c, slot) - handled) + " clicks on the head, want 1");
            c.check(Math.abs(x - STOP) < 2.0, "AP3 did not carry on to its STOP: x " + x);
            // the pause: client ticks from the ask to the click with his input released, and the walk back right after it
            int from = asks.get(0).tick();
            int to = clicks.get(0).tick();
            // /pets leaves at the end of the client tick whose released input closed the wire tick before the ask's
            int since = leap ? from : from - 1;
            List<Integer> released = wire.stream().filter(p -> p.text().equals("input 0") && p.tick() >= since && p.tick() <= to)
                    .map(WireTicks.Sent::tick).toList();
            int resumed = released.isEmpty() ? -1 : wire.stream().filter(p -> p.is("input ") && !p.text().equals("input 0")
                    && p.tick() > released.get(0)).mapToInt(WireTicks.Sent::tick).findFirst().orElse(-1);
            c.note("input released on ticks " + released + ", walking again on " + resumed + ", click on " + to);
            if (!leap) {
                c.check(released.size() == 1 && released.get(0) <= from && resumed >= to,
                        "want the walk stopped from the ask " + from + " through the click " + to + ": released " + released + ", resumed " + resumed);
            } else if (!"tp".equals(act)) {
                if (late == 0) {
                    c.check(released.isEmpty(), "the route was paused for a click that could go in the menu's opening tick: " + released);
                } else {
                    c.check(released.size() == 1 && released.get(0) == to - 1, "want one released tick right before the click " + to + ", got " + released);
                    c.check(resumed == to, "the route was not walking again in the click's tick " + to + ": " + resumed);
                }
            }
            String his = act == null ? null : switch (act) {
                case "attack" -> "swing";
                case "swap" -> "swap ";
                case "click" -> "click ";
                default -> null;
            };
            if ("use".equals(act)) {
                // a leap drains the use key until it ends, so his right click cannot leave in the click's tick: the swap
                // pressed with it shows the press did land there
                c.check(!WireTicks.shared(wire, p -> p.is("swap 5"), p -> p.is("click ") && p.text().endsWith(" " + slot)).isEmpty(),
                        "his use was not pressed in the click's tick (nothing tested): " + WireTicks.show(wire, to));
                c.check(wire.stream().noneMatch(p -> p.is("use_item 5")), "the leap let his use out: " + WireTicks.show(wire, to));
            } else if (his != null) {
                Set<Integer> both = WireTicks.shared(wire, p -> (p.is(his) || "attack".equals(act) && p.is("punch"))
                                && !(p.is("click ") && p.text().endsWith(" " + slot)),
                        p -> p.is("click ") && p.text().endsWith(" " + slot));
                c.check(!both.isEmpty(), "his " + act + " and the click never shared a tick (nothing tested): " + WireTicks.show(wire, to - 1)
                        + " / " + WireTicks.show(wire, to) + " / " + WireTicks.show(wire, to + 1) + " / " + WireTicks.show(wire, to + 2));
            } else if ("tp".equals(act)) {
                int echo = wire.stream().filter(p -> p.is("accept") && p.tick() >= asks.get(0).tick()).mapToInt(WireTicks.Sent::tick).min().orElse(-1);
                c.note("teleport accepted in tick " + echo);
                c.check(echo >= 0 && echo <= clicks.get(0).tick(), "the teleport came after the click (nothing tested): tick " + echo);
            }
        } finally {
            WireTicks.stop();
            Ap3AuraLook1116Cases.stopAp3(c);
            c.onClient(mc -> Mod.staticCall(Ap3TermAuraCases.FEATURE, "setForceDungeon", false));
            for (int i = undo.size() - 1; i >= 0; i--) {
                undo.get(i).close();
            }
            c.hx().call("menu.onCommand", "name", "pets", "menu", null);
            TerminalAuraCases.tp(c, START, Y, Z, 270f);
            c.server().command("fill 72 219 89 98 219 91 minecraft:air");
            CrystalLeap1112Cases.tearDown(c, on);
        }
    }

    private static long handled(Session c, int slot) {
        return c.events("container.click").stream().filter(e -> e.get("slot").getAsInt() == slot).count();
    }
}
