package dev.testkit.gametest;

import static dev.testkit.gametest.GrimAutoRoutesTests.F;
import static dev.testkit.gametest.GrimAutoRoutesTests.check;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.HxManaBar;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.KeybindHook;
import dev.testkit.harness.Latency;
import dev.testkit.harness.SlotLimiter;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;

/**
 * 62-argrim-0101-*: a route at a long ping beside a mod that takes one held-slot change a tick.
 * <ul>
 *   <li>oneslot*: a warp, a breaker node and a warp; oneslot-map*: an Interactive Map trip. Every warp goes with the Aspect of
 *       the Void and every dig with the Dungeonbreaker in the server's hand, not with the mana sword.</li>
 *   <li>owntp*: his own teleport is still unanswered as the route starts: the first warp goes after it.</li>
 *   <li>nolimit: beside no such mod, a hand changed after the server alone was told the sword is no refused change.</li>
 *   <li>clickup: his own teleport between two nodes, its button already up, is not a server correction.</li>
 * </ul>
 */
final class SlotLimit0101Cases {

    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String CORRECTIONS = "com.killer560.hub.util.ServerCorrections";
    private static final int HYPERION = 4;

    private SlotLimit0101Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        for (int ping : new int[]{160, 40}) {
            s.test("62-argrim-0101-oneslot-" + ping, c -> route(c, ping, null, 1));
            s.test("62-argrim-0101-oneslot-map-" + ping, c -> trip(c, ping));
            s.test("62-argrim-0101-owntp-" + ping, c -> ownTeleport(c, ping));
        }
        s.test("62-argrim-0101-clickup", SlotLimit0101Cases::clickUp);
        s.test("62-argrim-0101-nolimit", SlotLimit0101Cases::noLimit);
        Pairs1222.both(s, "62-argrim-0101-oneslot-same-second", c -> route(c, 160, null, 2));
        for (SameTick.Act act : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.ATTACK, SameTick.Act.SWAP,
                SameTick.Act.OPEN_CLICK, SameTick.Act.TP}) {
            Pairs1222.both(s, "62-argrim-0101-oneslot-same-" + act.name().toLowerCase(java.util.Locale.ROOT).replace("_", ""),
                    c -> route(c, 160, act, 1));
        }
    }

    /** The route's own acts: a warp's use and a dig. */
    private static boolean acts(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerActionPacket a
                && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK;
    }

    private static int corrections(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(CORRECTIONS, "reports"));
    }

    private static void stop(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
    }

    /** What the mod learned about slot changes is the session's: each case starts without it. False on a jar before it. */
    private static boolean forget(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                Mod.setField("util.HotbarSelect", "oneATick", false);
                Mod.setField("util.HotbarSelect", "probedIn", 0);
                return true;
            } catch (RuntimeException | Error e) {
                return false;
            }
        });
    }

    /** A mana figure on the bar and the sword's lore: what the mod holds the sword for. */
    private static void mana(Minecraft mc) {
        HxManaBar.lore(mc);
        ModUnderTest.staticCall("com.killer560.hub.playerstats.PlayerStatsFeature", "onActionBar", new Class<?>[]{Component.class},
                new Object[]{Component.literal("\u00a7c900/900\u2764     \u00a7b9,000/9,494\u270e Mana")});
    }

    private static void ready(Session c, int ping) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        ctx.runOnClient(mc -> Latency.install(ping));
        ctx.waitTicks(40);
    }

    private static void done(Session c) {
        ClientGameTestContext ctx = c.ctx();
        KeybindHook.at = null;
        ctx.runOnClient(mc -> {
            SlotLimiter.stop();
            Latency.remove();
            Mod.staticCall("playerstats.PlayerStatsFeature", "resetManaReading");
        });
        forget(ctx);
        c.server().command("kill @e[tag=sametick]");
        GrimAutoRoutesTests.resetRoutes(ctx);
    }

    private static void route(Session c, int ping, SameTick.Act act, int runs) {
        ClientGameTestContext ctx = c.ctx();
        SameTick st = null;
        ready(c, ping);
        boolean learns = forget(ctx);
        try {
            if (act == SameTick.Act.OPEN_CLICK) {
                ctx.runOnClient(mc -> Mod.set("com.killer560.hub.invwalk.InventoryWalkConfig", "setEnabled", true));
            }
            for (int run = 1; run <= runs; run++) {
                // Off the start node before its route is there: one he stands on starts at once.
                GrimAutoRoutesTests.tpRel(ctx, 6.5, 9.5, 0f, 0f);
                ctx.waitTicks(10);
                int[] block = {15, F + 1, 7};
                GrimAutoRoutesTests.setBlocks(ctx, Map.of(block, "minecraft:snow_block"));
                JsonObject dig = GrimAutoRoutesTests.node("DUNGEON_BREAKER", 14, 6, 0f, 0f);
                JsonArray blocks = new JsonArray();
                blocks.add(block[0] + " " + block[1] + " " + block[2]);
                dig.add("blocks", blocks);
                GrimAutoRoutesTests.writeRoute(ctx, List.of(GrimAutoRoutesTests.ew(6, 6, 14, 6, true), dig,
                        GrimAutoRoutesTests.ew(14, 6, 14, 14, false)));
                int before = corrections(ctx);
                long mark = LogTap.mark();
                ctx.runOnClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(HYPERION);
                    mana(mc);
                });
                ctx.waitTicks(3);
                ctx.runOnClient(mc -> SlotLimiter.start(mc, true));
                if (act == SameTick.Act.ATTACK) {
                    BlockPos at = ctx.computeOnClient(mc -> GrimAutoRoutesTests.real(
                            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), 6, F, 4));
                    c.server().command("summon husk " + (at.getX() + 0.5) + " " + at.getY() + " " + (at.getZ() + 0.5)
                            + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}");
                }
                if (act != null) {
                    st = ctx.computeOnClient(mc -> SameTick.start(act, 1, SlotLimit0101Cases::acts, 0, HYPERION)
                            .armedBy(() -> act == SameTick.Act.USE ? GrimAutoRoutesTests.logHas(mark, "Breaker dig sent")
                                    : act == SameTick.Act.OPEN_CLICK ? GrimAutoRoutesTests.logHas(mark, "dug next tick")
                                    : (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")));
                    // A warp waits for each of his clicks and changes: one in every tick would hold it for good.
                    if (act != SameTick.Act.TP) {
                        SameTick open = st;
                        ctx.runOnClient(mc -> open.allow(act == SameTick.Act.USE || act == SameTick.Act.OPEN_CLICK ? 1 : 4));
                    }
                }
                GrimAutoRoutesTests.walkOnto(ctx, 6.5, 9.5, 6, 6);
                if (act == SameTick.Act.TP) {
                    for (int i = 0; i < 8; i++) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                        ctx.waitTicks(1);
                    }
                }
                Vec3 landed = GrimAutoRoutesTests.waitLanded(ctx, 14, 14, 200);
                ctx.waitTicks(15);
                String report = "";
                if (st != null) {
                    SameTick open = st;
                    ctx.runOnClient(mc -> open.close());
                    report = ", met " + st.met() + " | " + st.report();
                }
                List<String> acts = ctx.computeOnClient(mc -> SlotLimiter.acts());
                int refused = ctx.computeOnClient(mc -> SlotLimiter.refused());
                int told = corrections(ctx) - before;
                BlockPos snow = ctx.computeOnClient(mc -> GrimAutoRoutesTests.real(
                        ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), 15, F + 1, 7));
                boolean gone = ctx.computeOnClient(mc -> mc.level.getBlockState(snow).isAir());
                String line = "run " + run + " at " + ping + " ms: " + acts + ", " + refused + " change(s) put back, landed "
                        + (landed != null) + ", block gone " + gone + ", corrections " + told + report;
                System.out.println("[62-argrim-0101-oneslot] " + line);
                c.note(line);
                check(!learns || run > 1 || refused > 0, "no slot change was put back (nothing tested): " + line);
                check(GrimAutoRoutesTests.logHas(mark, "ETHERWARP acted"), "no route warp went (nothing tested): " + line);
                check(landed != null, "the route did not reach its end: " + line);
                if (act == null) {
                    check(acts.equals(List.of("use ASPECT_OF_THE_VOID", "dig DUNGEONBREAKER", "use ASPECT_OF_THE_VOID")),
                            "not two warps and a dig, each with its own item: " + line);
                    check(gone && told == 0, "the route did not run clean to its end: " + line);
                }
                if (st != null) {
                    check(st.met(), act + " never met the route's own act (nothing tested): " + line);
                    st = null;
                }
                ctx.runOnClient(mc -> SlotLimiter.stop());
                stop(ctx);
            }
            check(c.scenario().flags().isEmpty(), "GrimAC flagged: " + c.scenario().flags());
        } finally {
            if (st != null) {
                SameTick open = st;
                ctx.runOnClient(mc -> open.close());
            }
            if (act == SameTick.Act.OPEN_CLICK) {
                ctx.runOnClient(mc -> {
                    dev.testkit.compat.McCompat.setScreen(mc, null);
                    Mod.set("com.killer560.hub.invwalk.InventoryWalkConfig", "setEnabled", false);
                });
            }
            done(c);
        }
    }

    private static void trip(Session c, int ping) {
        ClientGameTestContext ctx = c.ctx();
        ready(c, ping);
        boolean learns = forget(ctx);
        try {
            GrimAutoRoutesTests.tpRel(ctx, 5.5, 5.5, 0f, 0f);
            ctx.waitTicks(20);
            BlockPos goal = ctx.computeOnClient(mc -> GrimAutoRoutesTests.real(
                    ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), 20, F - 1, 20));
            int before = corrections(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            ctx.waitTicks(3);
            // His scroll to the sword goes out in the tick right before the trip's first warp.
            ctx.runOnClient(mc -> {
                SlotLimiter.start(mc, true);
                mana(mc);
                mc.player.getInventory().setSelectedSlot(HYPERION);
            });
            ctx.waitTicks(1);
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.ClearExecutor", "etherPath",
                        new Class<?>[]{BlockPos.class, Runnable.class}, new Object[]{goal, null});
            });
            Vec3 landed = GrimAutoRoutesTests.waitLanded(ctx, 20, 20, 200);
            ctx.waitTicks(10);
            List<String> acts = ctx.computeOnClient(mc -> SlotLimiter.acts());
            int refused = ctx.computeOnClient(mc -> SlotLimiter.refused());
            int told = corrections(ctx) - before;
            String line = "trip at " + ping + " ms: " + acts + ", " + refused + " change(s) put back, landed " + (landed != null)
                    + ", corrections " + told;
            System.out.println("[62-argrim-0101-oneslot-map] " + line);
            c.note(line);
            check(!acts.isEmpty() && (!learns || refused > 0), "nothing tested: " + line);
            check(acts.stream().allMatch("use ASPECT_OF_THE_VOID"::equals), "a warp went with another item: " + line);
            check(landed != null && told == 0, "the trip did not run clean to its end: " + line);
        } finally {
            done(c);
        }
    }

    private static void noLimit(Session c) {
        ClientGameTestContext ctx = c.ctx();
        ready(c, 40);
        forget(ctx);
        try {
            GrimAutoRoutesTests.tpRel(ctx, 14.5, 14.5, 0f, 90f);
            ctx.runOnClient(mc -> {
                Mod.staticCall("playerstats.PlayerStatsFeature", "resetManaReading");
                mc.player.getInventory().setSelectedSlot(0);
            });
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                SlotLimiter.start(mc, false);
                nextStart(() -> {
                    ModUnderTest.staticCall("com.killer560.hub.util.HotbarSelect", "tellServerOnly",
                            new Class<?>[]{invoker(), net.minecraft.client.player.LocalPlayer.class, int.class},
                            new Object[]{mc.gameMode, mc.player, HYPERION});
                    mc.player.getInventory().setSelectedSlot(HYPERION);
                    mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
                });
            });
            ctx.waitTicks(10);
            List<String> acts = ctx.computeOnClient(mc -> SlotLimiter.acts());
            boolean limited;
            try {
                limited = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.util.HotbarSelect", "oneATick"));
            } catch (RuntimeException | Error e) {
                limited = false; // a jar before it
            }
            String line = acts + ", taken for a client of one slot change a tick " + limited;
            System.out.println("[62-argrim-0101-nolimit] " + line);
            c.note(line);
            check(acts.equals(List.of("use HYPERION")), "nothing tested: " + line);
            check(!limited, "a change that went through was called refused: " + line);
        } finally {
            done(c);
        }
    }

    private static Class<?> invoker() {
        try {
            return Class.forName("com.killer560.hub.util.mixin.MultiPlayerGameModeInvoker");
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Runnable atStart;
    private static boolean startHooked;

    /** Runs {@code r} once in the next START_CLIENT_TICK, where the mod starts a route he walks into. */
    private static void nextStart(Runnable r) {
        atStart = r;
        if (!startHooked) {
            startHooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                Runnable now = atStart;
                atStart = null;
                if (now != null) {
                    now.run();
                }
            });
        }
    }

    private static void startRoute() {
        Object frame = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current");
        Object store = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance");
        Object route = ModUnderTest.call(store, "forRoom", new Class<?>[]{String.class}, new Object[]{GrimAutoRoutesTests.room});
        Object node = ((List<?>) ModUnderTest.call(route, "nodes", new Class<?>[0], new Object[0])).get(1);
        ModUnderTest.staticCall(EXECUTOR, "start", new Class<?>[]{route.getClass(), frame.getClass(), node.getClass()},
                new Object[]{route, frame, node});
    }

    /** His plain teleport stops a block on, against a wall, and the route starts on the very next tick. */
    private static void ownTeleport(Session c, int ping) {
        ClientGameTestContext ctx = c.ctx();
        ready(c, ping);
        try {
            GrimAutoRoutesTests.setBlocks(ctx, Map.of(new int[]{6, F, 8}, "minecraft:stone", new int[]{6, F + 1, 8},
                    "minecraft:stone", new int[]{6, F + 2, 8}, "minecraft:stone"));
            // The start node is far off, so the one he stands on does not fire by itself: the case starts it, a tick behind his use.
            GrimAutoRoutesTests.writeRoute(ctx, List.of(GrimAutoRoutesTests.ew(22, 22, 22, 14, true),
                    GrimAutoRoutesTests.ew(6, 6, 16, 6, false)));
            GrimAutoRoutesTests.tpRel(ctx, 6.5, 6.5, 0f, 0f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            ctx.waitTicks(20);
            Vec3 from = GrimAutoRoutesTests.relPos(ctx);
            check(Math.floor(from.x) == 6 && Math.floor(from.z) == 6 && !ctx.computeOnClient(mc ->
                    (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")), "not standing on the node with the route still to start: " + from);
            int before = corrections(ctx);
            long mark = LogTap.mark();
            JsonObject stats = GrimAutoRoutesTests.stats();
            ctx.runOnClient(mc -> KeybindHook.at = m -> {
                KeybindHook.at = null;
                m.gameMode.useItem(m.player, InteractionHand.MAIN_HAND);
                nextStart(SlotLimit0101Cases::startRoute);
            });
            Vec3 landed = GrimAutoRoutesTests.waitLanded(ctx, 16, 6, 100);
            ctx.waitTicks(20);
            int told = corrections(ctx) - before;
            // The route sends a plain teleport itself where that lands as well.
            int his = GrimAutoRoutesTests.delta(stats, "transmissions") - GrimAutoRoutesTests.plainWarps(mark);
            String sent = LogTap.since(mark).stream().filter(l -> l.contains("Etherwarp use sent")).findFirst().orElse("no warp");
            int at = sent.indexOf(" at tick ");
            String line = "at " + ping + " ms: his teleports " + his + ", landed " + (landed != null) + ", corrections " + told
                    + ", held for his " + GrimAutoRoutesTests.logHas(mark, "your own teleport from before the run") + ", warp"
                    + (at < 0 ? " not sent" : sent.substring(at, sent.indexOf(':', at)));
            System.out.println("[62-argrim-0101-owntp] " + line);
            c.note(line);
            check(his == 1 && at > 0, "nothing tested: " + line);
            check(landed != null && told == 0, "the route's warp went before his own teleport was answered: " + line);
        } finally {
            done(c);
        }
    }

    /** A route waits for him to walk to its next node; he teleports on by a use no button is down for. */
    private static void clickUp(Session c) {
        ClientGameTestContext ctx = c.ctx();
        ready(c, 160);
        try {
            GrimAutoRoutesTests.writeRoute(ctx, List.of(GrimAutoRoutesTests.ew(6, 6, 14, 6, true),
                    GrimAutoRoutesTests.ew(22, 22, 22, 14, false)));
            long mark = LogTap.mark();
            GrimAutoRoutesTests.walkOnto(ctx, 6.5, 9.5, 6, 6);
            check(GrimAutoRoutesTests.waitLanded(ctx, 14, 6, 100) != null, "the route's first warp never landed");
            ctx.waitTicks(40);
            boolean running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
            int before = corrections(ctx);
            Vec3 from = GrimAutoRoutesTests.relPos(ctx);
            // Away from the near wall, at the floor.
            ctx.runOnClient(mc -> {
                mc.player.setYRot(mc.player.getYRot() + 180f);
                mc.player.setXRot(20f);
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> KeybindHook.at = m -> {
                KeybindHook.at = null;
                m.gameMode.useItem(m.player, InteractionHand.MAIN_HAND);
            });
            ctx.waitTicks(30);
            double moved = GrimAutoRoutesTests.relPos(ctx).distanceTo(from);
            int told = corrections(ctx) - before;
            String line = "running " + running + ", his use moved him " + moved + ", corrections " + told;
            System.out.println("[62-argrim-0101-clickup] " + line);
            c.note(line);
            check(running && moved > 1, "nothing tested: " + line);
            check(told == 0, "his own teleport was called a server correction: " + line);
        } finally {
            done(c);
        }
    }
}
