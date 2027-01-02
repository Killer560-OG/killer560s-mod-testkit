package dev.testkit.gametest.hx;

import dev.testkit.gametest.HxAttack;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.SameTickActs;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Silverfish;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for Auto Ice Path's hits (mod icepath-sword-1225, cheat jar): 1223-hx-icepath-same-idle, -use, -dig, -attack, -swap,
 * -click, -tp, -twice. Six legs each with the mod's own {@code AutoIcePath}: its etherwarp to {@link #SPOT_BACK} blocks behind a stop, the
 * sneak kept; its turn while a silverfish slides to that stop from the side, 0.4 blocks a tick, its place sent every third tick as on Hypixel; its hit along the board, due in the tick the
 * server's last position comes in, the client still drawing the silverfish 1.2 blocks to the side; and {@link #SLIDE_SEEN} ticks later its
 * warp to the next stop. -blockuse is a vanilla right click on a block every third tick: the hit still goes, never in his
 * click's tick, and every click reaches the wire. From the landing to the tick after the hit he right clicks, left clicks (the block under him, or whatever is there),
 * scrolls, clicks in his inventory, or the server teleports him; -twice asks for a second hit in the hit's own tick, which must not go. In
 * the -idle legs he also lands with a bow in hand, which the hit must not go with. On the wire: one attack a leg, in that tick, or up to
 * {@link #HIS_FIRST} later where his own act went first. The silverfish turns red, both warps land, and GrimAC (default and experimental
 * checkouts) says nothing.
 */
final class HxIcePath1223Cases {

    private static final String ICE = "autopuzzles.AutoIcePath";
    private static final int AOTV_SLOT = 2;
    private static final int STICK_SLOT = 4;
    private static final int BOW_SLOT = 7;
    private static final int LEGS = 6;
    private static final int SPOT_BACK = 2;
    /** Steps of 0.4 blocks the silverfish still has to go when he has landed. */
    private static final int STEPS = 7;
    /** Ticks his own click or a server teleport may take from the hit. */
    private static final int HIS_FIRST = 2;
    /** More ticks when a place came a tick early or late: the silverfish is not drawn where the turn went, so it turns again and hits. */
    private static final int AGAIN = 3;
    private static final int SLIDE_SEEN = 3;
    private static final Identifier PHASE = Identifier.fromNamespaceAndPath("testkit", "icepath_hit");

    private enum Stage { OFF, WARP, LAND, HIT, LEAVE, LAND_NEXT, DONE, FAILED }

    private static boolean hooked;
    private static volatile Stage stage = Stage.OFF;
    private static BlockPos cell;
    private static BlockPos next;
    /** Where he hits from. */
    private static BlockPos spot;
    /** The mod's tick in which the silverfish gets to the cell, counted from its last position as the solver counts it. */
    private static long restsAt;
    /** The place that count is from: it is counted once, when the place comes in. */
    private static Vec3 heardAt;
    /** How far short of the cell it was drawn when the hit went, and whether he held the bow then. */
    private static volatile double shortBy;
    private static volatile boolean bowHit;
    private static SameTick.Act act;
    private static SameTick his;
    private static boolean twice;
    /** What he holds when he hits, and whether his inventory click goes before the hit in its tick or behind it. */
    private static int slot;
    private static boolean clickFirst;
    private static int tickNo;
    private static volatile int restTick;
    private static volatile int hitTick;
    private static volatile int hits;
    private static volatile boolean again;
    private static volatile boolean red;
    private static volatile int blockUses;
    /** The mod is being ticked: what goes out now is its own. */
    private static volatile boolean mine;

    private HxIcePath1223Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "blockuse", "dig", "attack", "swap", "click", "tp", "twice"}) {
            s.test("1223-hx-icepath-same-" + a, a.endsWith("use") ? c -> SameTickActs.tries(c, () -> same(c, a)) : c -> same(c, a));
        }
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        // After the mod's default-phase handlers, as Auto Puzzles runs after ActionGate: his click that waited a tick is queued again
        // by then. Stepped ahead of it, the hit goes in that click's tick (GrimAC MultiActionsF).
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, PHASE);
        ClientTickEvents.START_CLIENT_TICK.register(PHASE, mc -> {
            tickNo++;
            if (stage == Stage.OFF || mc.player == null) {
                return;
            }
            mine = true;
            try {
                step(mc);
            } finally {
                mine = false;
            }
        });
    }

    private static void step(Minecraft mc) {
        Object reposition = Mod.field(ICE, "REPOSITION");
        HxChestExit1223Cases.invoke(Mod.field(ICE, "CAMERA"), "keep", new Class<?>[]{LocalPlayer.class}, mc.player);
        switch (stage) {
            case WARP -> {
                // Opening his inventory lets go of the sneak: that act stands for a click a tick or more after it, so no sneak is kept.
                if ((Boolean) Mod.staticCall(ICE, "warp", mc, spot, act != SameTick.Act.OPEN_CLICK)) {
                    stage = Stage.LAND;
                }
            }
            case LAND, LAND_NEXT -> {
                HxChestExit1223Cases.invoke(reposition, "tick", new Class<?>[]{Minecraft.class}, mc);
                if ((Boolean) HxChestExit1223Cases.invoke(reposition, "isActive", new Class<?>[0])) {
                    return;
                }
                boolean first = stage == Stage.LAND;
                if (!mc.player.blockPosition().below().equals(first ? spot : next)) {
                    stage = Stage.FAILED;
                } else if (!first) {
                    stage = Stage.DONE;
                } else {
                    stage = Stage.HIT;
                    mc.player.getInventory().setSelectedSlot(slot);
                    if (his != null && act != SameTick.Act.OPEN_CLICK) {
                        his.allow(-1);
                    }
                    hit(mc);
                }
            }
            case HIT -> hit(mc);
            case LEAVE -> {
                if (his != null) {
                    his.allow(0);
                }
                Silverfish fish = fish(mc);
                red |= fish != null && fish.hurtTime > 0;
                if (tickNo >= hitTick + SLIDE_SEEN && (Boolean) Mod.staticCall(ICE, "warp", mc, next, act != SameTick.Act.OPEN_CLICK)) {
                    stage = Stage.LAND_NEXT;
                }
            }
            default -> {
            }
        }
    }

    private static void hit(Minecraft mc) {
        Silverfish fish = fish(mc);
        if (fish == null) {
            return;
        }
        Vec3 rest = Vec3.atBottomCenterOf(cell.above());
        long now = (Long) Mod.staticCall("util.SessionRecorderSink", "tick");
        Vec3 server = (Vec3) Mod.staticCall("util.EntityPos", "server", fish);
        double left = server.distanceTo(rest);
        if (left > 0.05) {
            if (!server.equals(heardAt)) {
                restsAt = now + (long) Math.ceil((left - 0.05) / 0.4);
            }
        } else if (restTick < 0) {
            restTick = tickNo;
        }
        heardAt = server;
        shortBy = fish.position().distanceTo(rest);
        boolean sent = now >= restsAt && (Boolean) Mod.staticCall(ICE, "strike", mc, mc.player, fish, cell, next);
        if (!sent) {
            Mod.staticCall(ICE, "prepare", mc, mc.player, fish, cell, next, restsAt, restsAt, false);
        }
        if (act == SameTick.Act.OPEN_CLICK && (sent ? !clickFirst : clickFirst && now + 1 >= restsAt)) {
            his.allow(1); // at this tick's end: the hit goes at the next start
        }
        if (!sent) {
            return;
        }
        hitTick = tickNo;
        stage = Stage.LEAVE;
        if (twice) {
            again = (Boolean) Mod.staticCall(ICE, "strike", mc, mc.player, fish, cell, next);
        }
    }

    private static Silverfish fish(Minecraft mc) {
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof Silverfish f) {
                return f;
            }
        }
        return null;
    }

    /** The silverfish on the server, {@code steps} steps of a slide short of the cell. */
    private static void fishAt(Session c, int steps) {
        c.server().command(String.format(Locale.ROOT, "tp @e[tag=ipfish,limit=1] %.1f %d %.1f", cell.getX() + 0.5 + 0.4 * steps, cell.getY() + 1,
                cell.getZ() + 0.5));
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Puzzles are cheat-only");
            return;
        }
        SameTick.Act own = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "blockuse" -> SameTick.Act.USE_KEY;
            case "dig" -> SameTick.Act.DIG;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "click" -> SameTick.Act.OPEN_CLICK;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        hook();
        SameTick st = null;
        blockUses = 0;
        Consumer<Packet<?>> prevTap = null;
        boolean tapped = false;
        dungeon(c);
        BlockPos door = (BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", 1);
        int x = door.getX();
        int z = door.getZ();
        Vec3 start = new Vec3(x + 0.5, 69.0, z - 7.5);
        c.onClient(mc -> {
            cell = new BlockPos(x, 68, z);
            next = new BlockPos(x, 68, z + 7);
            spot = new BlockPos(x, 68, z - SPOT_BACK);
            act = own;
            twice = "twice".equals(a);
            Mod.staticCall("util.RightClick", "reset"); // an earlier case's unpaired block click
            return null;
        });
        try {
            c.server().command("forceload add " + (x - 14) + " " + (z - 14) + " " + (x + 14) + " " + (z + 14));
            c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x - 12, z - 12, x + 12, z + 12));
            c.server().command(String.format("fill %d 69 %d %d 75 %d air", x - 12, z - 12, x + 12, z + 12));
            c.server().command(String.format(Locale.ROOT, "summon minecraft:silverfish %.1f 69 %.1f {Tags:[\"ipfish\"],NoAI:1b,Silent:1b,"
                    + "PersistenceRequired:1b,Health:1000f,attributes:[{id:\"minecraft:max_health\",base:1000.0},"
                    + "{id:\"minecraft:knockback_resistance\",base:1.0}]}", x + 0.5 + 0.4 * STEPS, z + 0.5));
            // As on Hypixel: it slides through him and pushes nobody.
            c.server().command("team add ipnopush");
            c.server().command("team modify ipnopush collisionRule never");
            c.server().command("team join ipnopush @e[tag=ipfish]");
            if (own == SameTick.Act.ATTACK) { // where his own camera looks from the spot, off the hit's ray: his click is an attack too
                c.server().command(String.format(Locale.ROOT, "summon minecraft:husk %.1f 69 %.1f {Tags:[\"ipmob\"],NoAI:1b,Silent:1b,"
                        + "PersistenceRequired:1b,Health:1000f,attributes:[{id:\"minecraft:max_health\",base:1000.0},"
                        + "{id:\"minecraft:knockback_resistance\",base:1.0}]}", x - 0.7, z - 1.5));
                c.server().command("team join ipnopush @e[tag=ipmob]");
            }
            c.server().command("gamemode survival @p");
            for (int s = 0; s < 9; s++) {
                c.hx().give(s, s == AOTV_SLOT ? HxChestExit1223Cases.AOTV : s == BOW_SLOT ? "minecraft:bow"
                        : s == 8 ? "minecraft:air" : "minecraft:stick"); // his inventory click takes slot 9
            }
            c.hx().call("dungeon.abilities", "enabled", true);
            built(c);
            List<String> bad = new ArrayList<>();
            int onTime = 0;
            for (int leg = 0; leg < LEGS; leg++) {
                fishAt(c, STEPS);
                c.hx().call("dungeon.tp", "x", start.x, "y", start.y, "z", start.z, "yaw", own == SameTick.Act.ATTACK ? 90f : 0f,
                        // -use looks up: a held-camera click on a block waits a tick for its look (util/BeforeMove), which leaves a click
                        // every third tick no tick for the hit.
                        "pitch", own == SameTick.Act.USE_CLICK ? -20f - leg : 40f + leg);
                c.waitUntil("standing at the start, the silverfish beside the cell", mc -> mc.player.onGround()
                        && mc.player.position().distanceTo(start) < 0.05 && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-6
                        && fish(mc) != null && Math.abs(fish(mc).getX() - (x + 0.5 + 0.4 * STEPS)) < 0.02, 200);
                if (leg == 0) {
                    // His click goes first and turns the look back, and the hit needs a turn and then a tick: every third tick.
                    st = own == null ? null : c.onClient(mc -> SameTick.start(own,
                            own == SameTick.Act.USE_CLICK || own == SameTick.Act.USE_KEY || own == SameTick.Act.DIG || own == SameTick.Act.ATTACK ? 3 : 1,
                            p -> mine && HxAttack.is(p), STICK_SLOT, STICK_SLOT + 1));
                    if (own == SameTick.Act.USE_CLICK || own == SameTick.Act.USE_KEY) {
                        st.heldOnly();
                    }
                    if (own == SameTick.Act.ATTACK) {
                        st.digAnywhereWhen(() -> true); // pressed whatever is under the crosshair: the silverfish is there a tick later
                    }
                    if (st != null) {
                        st.allow(0);
                    }
                    prevTap = PacketTrace.tap;
                    Consumer<Packet<?>> chain = prevTap;
                    PacketTrace.tap = p -> {
                        if (chain != null) {
                            chain.accept(p);
                        }
                        if (p instanceof ServerboundUseItemOnPacket) {
                            blockUses++;
                        }
                        if (mine && HxAttack.is(p)) {
                            hits++;
                            bowHit |= Minecraft.getInstance().player.getMainHandItem().is(Items.BOW);
                        }
                    };
                    tapped = true;
                }
                SameTick acts = st;
                int held = own != null ? STICK_SLOT : new int[]{STICK_SLOT, AOTV_SLOT, BOW_SLOT}[leg % 3];
                boolean first = leg % 2 == 0;
                c.onClient(mc -> {
                    his = acts;
                    slot = held;
                    clickFirst = first;
                    restTick = -1;
                    hitTick = -1;
                    hits = 0;
                    again = false;
                    red = false;
                    bowHit = false;
                    restsAt = Long.MAX_VALUE;
                    heardAt = null;
                    stage = Stage.WARP;
                    return null;
                });
                for (int t = 0; t < 40 && stage.ordinal() < Stage.HIT.ordinal(); t++) {
                    c.ctx().waitTick();
                }
                for (int t = 0; t < 60 && stage.ordinal() < Stage.DONE.ordinal(); t++) {
                    if (t < STEPS + 2 && (t + leg) % 3 == 0) {
                        fishAt(c, Math.max(0, STEPS - 1 - t)); // the last one up to two ticks after the stop
                    }
                    if (own == SameTick.Act.TP && t == STEPS - 1 + leg) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    c.ctx().waitTick();
                }
                Stage end = stage;
                int wait = hitTick < 0 || restTick < 0 ? -1 : hitTick - restTick;
                c.note(String.format(Locale.ROOT, "leg %d (slot %d): ended at %s; %d hit(s), %d tick(s) after the silverfish's last position, drawn %.2f"
                        + " blocks short, it turned red %s", leg + 1, held, end, hits, wait, shortBy, red));
                // A click of his at a block gets one turn of its own, then the hit: one click period (3) more.
                int most = (own == null || own == SameTick.Act.OPEN_CLICK ? 0 : HIS_FIRST) + AGAIN + (own == SameTick.Act.USE_KEY ? 3 : 0);
                onTime += wait > 0 ? 0 : 1;
                String wrong = end != Stage.DONE ? "ended at " + end : hits != 1 ? hits + " hits, want 1"
                        : wait > most ? "the hit went " + wait + " tick(s) after the silverfish's last position (want " + most + " or less)"
                        : own == null && wait <= 0 && shortBy < 0.5 ? "the silverfish was drawn only " + shortBy + " blocks short: no hit on the way in was tested"
                        : bowHit ? "the hit went with the bow in hand"
                        : !red ? "the server did not take the hit" : again ? "a second hit went in the same tick" : null;
                if (wrong != null) {
                    bad.add("leg " + (leg + 1) + ": " + wrong);
                }
                c.onClient(mc -> {
                    stage = Stage.OFF;
                    Mod.staticCall(ICE, "levelChanged", mc);
                    return null;
                });
                c.ctx().waitTicks(4);
            }
            if (own == SameTick.Act.USE_KEY) {
                c.check(blockUses >= st.done(), "his clicks: " + st.done() + " pressed, " + blockUses + " block uses on the wire");
            }
            c.note("Ice Path hit " + a + ": " + (LEGS - bad.size()) + " of " + LEGS + " legs good");
            PacketTrace.tap = prevTap;
            tapped = false;
            if (own == null && onTime * 2 < LEGS) {
                bad.add("only " + onTime + " of " + LEGS + " hits went by the tick the last place came");
            }
            c.check(bad.isEmpty(), String.join("; ", bad));
            if (st != null) {
                SameTick.judge(c, st, "Ice Path hit", own == SameTick.Act.OPEN_CLICK ? SameTick.Expect.SHARE
                        : own == SameTick.Act.USE_KEY ? SameTick.Expect.APART : SameTick.Expect.ACTED);
                st = null;
            }
        } finally {
            if (tapped) {
                PacketTrace.tap = prevTap;
            }
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                his = null;
                stage = Stage.OFF;
                Mod.staticCall(ICE, "levelChanged", mc);
                return null;
            });
            c.server().command("kill @e[tag=ipfish]");
            c.server().command("kill @e[tag=ipmob]");
            c.server().command("team remove ipnopush");
            c.server().command("gamemode creative @p");
            c.hx().call("dungeon.abilities", "enabled", false);
            c.server().command("forceload remove all");
            for (int s = 0; s < 9; s++) {
                c.hx().give(s, "minecraft:air");
            }
            hub(c);
        }
    }
}
