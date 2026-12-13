package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;

import static dev.testkit.gametest.hx.HxTriggerDelayCases.DOOR_CFG;
import static dev.testkit.gametest.hx.HxTriggerDelayCases.DX;
import static dev.testkit.gametest.hx.HxTriggerDelayCases.DZ;

/**
 * Auto Door Opener in Aura mode (dooraura-1213, his F7 run 12-13 01:14:39: the key was picked up, he reached the door
 * seven seconds later and nothing clicked, because the opener only tried for 60 ticks after the pickup line). His setup:
 * Aura, Range 4.5, Retry delay 500 ms, Clear Wither Doors on.
 * <ul>
 *   <li>1213-hx-door-aura-held: key line far from the door, wait past 60 ticks, step into range: a use_block on the door;
 *   the test server leaves the door shut, so a second click after Retry delay; then the "opened a WITHER door" line and
 *   no click after it.</li>
 *   <li>1213-hx-door-aura-same-&lt;act&gt;: the same opener at Retry delay 100 ms (its fastest) while his right click, attack
 *   or hotbar swap goes into the same ticks; GrimAC must say nothing (run on default and experimental).</li>
 * </ul>
 */
final class HxDoorAura1213Cases {

    private static final String CWD = "doorhelpers.ClearWitherDoors";

    private HxDoorAura1213Cases() {
    }

    static void register(Session s) {
        s.test("1213-hx-door-aura-held", HxDoorAura1213Cases::held);
        for (SameTick.Act a : new SameTick.Act[] {SameTick.Act.USE, SameTick.Act.ATTACK, SameTick.Act.SWAP}) {
            s.test("1213-hx-door-aura-same-" + a.name().toLowerCase(java.util.Locale.ROOT), c -> same(c, a));
        }
    }

    private static HxKit.Settings settings(Session c, int retryMs) {
        Object modeWas = c.onClient(mc -> Mod.call(Mod.cfg(DOOR_CFG), "getAutoDoorMode"));
        Object cwdWas = c.onClient(mc -> Mod.call(Mod.field(CWD, "CFG"), "isEnabledRaw"));
        HxKit.Settings on = new HxKit.Settings(c).with(DOOR_CFG, "AutoDoorEnabled", true)
                .with(DOOR_CFG, "AutoDoorSwing", false).with(DOOR_CFG, "AutoDoorRange", 4.5)
                .with(DOOR_CFG, "AutoDoorRetryDelayMs", retryMs);
        on.custom(() -> Mod.call(Mod.cfg(DOOR_CFG), "setAutoDoorMode",
                        Mod.enumValue("doorhelpers.DoorHelpersConfig$OpenerMode", "AURA")),
                () -> Mod.call(Mod.cfg(DOOR_CFG), "setAutoDoorMode", modeWas));
        on.custom(() -> Mod.call(Mod.field(CWD, "CFG"), "setEnabled", true),
                () -> Mod.call(Mod.field(CWD, "CFG"), "setEnabled", cwdWas));
        return on;
    }

    /** Builds the door, puts him {@code dz} blocks in front of it and waits until Door Helpers has it as locked. */
    private static void door(Session c, double dz, float yaw, float pitch) {
        HxTriggerDelayCases.buildDoor(c);
        tp(c, dz, yaw, pitch);
        c.waitUntil("the client to have the door", mc -> mc.level.getBlockState(new BlockPos(DX, 73, DZ))
                .is(net.minecraft.world.level.block.Blocks.STONE) && !mc.level.getBlockState(new BlockPos(DX, 69, DZ)).isAir(), 300);
        c.onClient(mc -> {
            Mod.staticCall("doorhelpers.DoorScanner", "reset");
            return null;
        });
        c.waitUntil("Door Helpers to find the locked wither door", mc -> !((java.util.List<?>) Mod.staticCall(
                "doorhelpers.DoorScanner", "lockedDoors", mc)).isEmpty(), 100);
    }

    private static void tp(Session c, double dz, float yaw, float pitch) {
        c.hx().call("dungeon.tp", "x", DX + 0.5, "y", 69.0, "z", DZ - dz, "yaw", yaw, "pitch", pitch);
        c.waitUntil("him " + dz + " blocks from the door", mc -> Math.abs(mc.player.getZ() - (DZ - dz)) < 0.1
                && mc.player.onGround(), 200);
    }

    private static int clicks(Session c, long since) {
        int n = 0;
        for (com.google.gson.JsonObject e : c.hx().events(since, "use_block")) {
            var p = e.getAsJsonArray("pos");
            if (Math.abs(p.get(0).getAsInt() - DX) <= 1 && p.get(2).getAsInt() == DZ) n++;
        }
        return n;
    }

    /** Ticks until the server has {@code want} door clicks since {@code since}, or -1 after {@code max}. */
    private static int waitClicks(Session c, long since, int want, int max) {
        for (int t = 0; t <= max; t++) {
            if (clicks(c, since) >= want) return t;
            c.ctx().waitTicks(1);
        }
        return -1;
    }

    private static void held(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("Auto Door Opener is cheat-only");
            return;
        }
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c); HxKit.Settings on = settings(c, 500)) {
            door(c, 5.5, 0f, 0f); // 5.5 blocks to the door's face: out of Range 4.5
            long since = c.hx().head();
            c.hx().chat(HxKit.self(c) + " has obtained Wither Key!");
            c.hx().chat("RIGHT CLICK on a WITHER door to open it. This key can only be used to open 1 door!");
            c.ctx().waitTicks(80); // past the 60-tick pickup window
            c.check(clicks(c, since) == 0, "a door out of Range was clicked");
            tp(c, 2.5, 0f, 0f);
            long near = c.hx().head();
            int first = waitClicks(c, near, 1, 40);
            c.note("first click " + first + " tick(s) after he came in range (key picked up 80+ ticks before)");
            c.check(first >= 0, "he stood 2.5 blocks from the door holding the key and the aura never clicked it");
            int second = waitClicks(c, near, 2, 40);
            c.note("second click " + second + " tick(s) later");
            c.check(second >= 0, "the server left the door shut and the aura never clicked it again");
            c.hx().chat(HxKit.self(c) + " opened a WITHER door!");
            c.ctx().waitTicks(15);
            long after = c.hx().head();
            c.ctx().waitTicks(40);
            c.check(clicks(c, after) == 0, "the door was clicked after the opened line (no key left)");
        } finally {
            c.hx().chat(HxKit.self(c) + " opened a WITHER door!"); // no key left for later cases
            HxTriggerDelayCases.clearDoor(c);
            c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
        }
    }

    /** The clicked block's z is the door's (26.3's accessor is hitResult(), 26.2's getHitResult()). */
    private static boolean doorZ(ServerboundUseItemOnPacket u) {
        for (String n : new String[] {"hitResult", "getHitResult"}) {
            try {
                Object h = ServerboundUseItemOnPacket.class.getMethod(n).invoke(u);
                return ((net.minecraft.world.phys.BlockHitResult) h).getBlockPos().getZ() == DZ;
            } catch (NoSuchMethodException e) {
                // the other name
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
        throw new AssertionError("no hit result accessor on ServerboundUseItemOnPacket");
    }

    private static void same(Session c, SameTick.Act act) {
        if (!Mod.isCheat()) {
            c.skipLegit("Auto Door Opener is cheat-only");
            return;
        }
        SameTick st = null;
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c); HxKit.Settings on = settings(c, 100)) {
            c.server().command("item replace entity @a hotbar.4 with stick");
            c.server().command("item replace entity @a hotbar.5 with stick");
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            // Use and swap: looking up, his use meets the air. Attack: on a husk behind him (an attack into the air sends
            // nothing). Either way the door click needs the body turned to it first.
            // Attack every 3 ticks: each attack tick hands a turned body back (Grim judges his hit by it), so at every 2
            // a turn-first click never gets its tick (as Ap3AuraLook/BossAuraTurn).
            boolean attack = act == SameTick.Act.ATTACK;
            if (attack) {
                c.server().command("summon husk " + (DX + 0.5) + " 69 " + (DZ - 4.5) + " {NoAI:1b,Invulnerable:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"dooraura\"]}");
            }
            door(c, 2.5, attack ? 180f : 0f, attack ? 0f : -90f);
            long since = c.hx().head();
            st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.ATTACK ? 3 : 1,
                    p -> p instanceof ServerboundUseItemOnPacket u && doorZ(u), 4, 5));
            c.hx().chat(HxKit.self(c) + " has obtained Wither Key!");
            c.ctx().waitTicks(60);
            int n = clicks(c, since);
            c.note("door clicks on the server " + n);
            c.check(n >= 2, "the aura clicked the door " + n + " time(s) in 3 s at Retry delay 100 ms");
            SameTick s2 = st;
            st = null;
            c.onClient(mc -> {
                s2.close();
                return null;
            });
            c.note("door aura " + s2.report());
            String why = s2.verdict("door aura");
            c.check(why == null, why);
        } finally {
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            c.hx().chat(HxKit.self(c) + " opened a WITHER door!");
            HxTriggerDelayCases.clearDoor(c);
            c.server().command("clear @a stick");
            c.server().command("kill @e[tag=dooraura]");
            c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
        }
    }
}
