package dev.testkit.gametest.boss;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.LeverBlock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * His left clicks at ten a second and more leave an aura single free ticks (turnfirst-settle-starve-1222): it turned on one and
 * gave the turn back to his next click, so the click it turned for never went. The Lever Aura with the S2 lever where he does not
 * look, his clicks in a fixed pattern of ticks ('A' = one of his clicks goes out in that tick, '.' = none). A row passes when the
 * lever flips in nearly every round (the server's block state) with GrimAC silent.
 * <ul>
 *   <li>1222-rhythm-lever-10 / -12 / -13: that many clicks a second on an armor stand in front of him, the lever behind him
 *       (GrimAC judges each hit by the looks of its own movement packet and the one before).</li>
 *   <li>1222-rhythm-lever-air: ten a second into the air. 1222-rhythm-lever-keys: the same with movement keys held (pitch only).</li>
 *   <li>1222-rhythm-lever-&lt;act&gt;: ten a second on the stand, and every 7th tick his right click / hotbar swap / container
 *       click / a teleport to accept as well, so it lands in his click's ticks and in the aura's in turn.</li>
 *   <li>1225-lever-useentity: no left clicks, his right click on the stand every 3rd tick. A block click and an entity click in one
 *       server tick is experimental GrimAC MultiActionsF, so his waits one tick, and every one of them still goes.</li>
 * </ul>
 */
final class AuraClickRhythmCases {

    private static final int ROUNDS = 12;
    private static final int ROUND_TICKS = 12;
    private static final Identifier LAST = Identifier.parse("testkit:clickrhythm_last");
    private static boolean hooked;
    /** The pattern running now, null = none. */
    private static String pattern;
    private static int step;
    private static int clicks;

    private AuraClickRhythmCases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1222-rhythm-lever-10", c -> lever(c, "A.", null, true, false));
        s.test("1222-rhythm-lever-12", c -> lever(c, "AA.A.", null, true, false));
        s.test("1222-rhythm-lever-13", c -> lever(c, "AA.", null, true, false));
        s.test("1222-rhythm-lever-air", c -> lever(c, "A.", null, false, false));
        s.test("1222-rhythm-lever-keys", c -> lever(c, "A.", null, false, true));
        s.test("1225-lever-useentity", c -> lever(c, ".", SameTick.Act.USE_KEY, true, false));
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE_KEY, SameTick.Act.SWAP, SameTick.Act.OPEN_CLICK, SameTick.Act.TP}) {
            s.test("1222-rhythm-lever-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""), c -> lever(c, "A.", a, true, false));
        }
    }

    /** His clicks from the next tick on; null stops them. Behind SameTick's phase: OPEN_CLICK's screen drops queued clicks. */
    private static void click(Session c, String ticks) {
        c.onClient(mc -> {
            if (!hooked) {
                hooked = true;
                ClientTickEvents.END_CLIENT_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, LAST);
                ClientTickEvents.END_CLIENT_TICK.register(LAST, m -> {
                    if (pattern != null && m.player != null && pattern.charAt(step++ % pattern.length()) == 'A') {
                        KeyMapping.click(m.options.keyAttack.getDefaultKey());
                        clicks++;
                    }
                });
            }
            pattern = ticks;
            step = 0;
            return null;
        });
    }

    private static void lever(Session c, String ticks, SameTick.Act also, boolean stand, boolean keys) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        SameTick st = null;
        float yaw = keys ? -90f : 90f;
        float pitch = keys ? -60f : 0f;
        try {
            c.server().command("forceload add 18 123 30 142");
            c.server().sync(20);
            c.server().command("fill 21 123 123 30 123 131 minecraft:stone");
            c.server().command("fill 21 124 123 30 129 131 minecraft:air");
            c.server().command("setblock 28 124 127 minecraft:stone");
            c.server().command("setblock 27 124 127 minecraft:lever[face=wall,facing=west,powered=false]");
            c.ctx().waitTicks(10);
            TerminalAuraCases.tp(c, 25.5, 124, 127.5, yaw);
            c.hx().call("dungeon.tp", "x", 25.5, "y", 124.0, "z", 127.5, "yaw", yaw, "pitch", pitch);
            c.ctx().waitTicks(20);
            c.server().command("kill @e[type=armor_stand,x=27,y=125,z=127,distance=..3]");
            c.server().command("kill @e[type=armor_stand,x=23.5,y=124,z=127.5,distance=..1]");
            c.server().command("summon armor_stand 27.5 125 127.5 {NoGravity:1b,Invisible:1b,CustomName:\"Not Activated\",CustomNameVisible:1b}");
            if (stand) {
                c.server().command("summon armor_stand 23.5 124 127.5 {NoGravity:1b,Invulnerable:1b}");
            }
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                clicks = 0;
                return null;
            });
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            goldor(c);
            c.waitUntil("the lever on the client", mc -> mc.level.getBlockState(BossAuraTurnCases.LEVER).getBlock() instanceof LeverBlock, 100);
            if (stand) {
                c.waitUntil("the stand under his crosshair", mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult, 100);
            }
            undo.add(c.onClient(mc -> LightsDeviceCases.raw(LightsDeviceCases.CFG, "AuraEnabled", false)));
            undo.add(c.onClient(mc -> LightsDeviceCases.raw(LightsDeviceCases.CFG, "TriggerEnabled", false)));
            undo.add(c.onClient(mc -> Mod.with(BossAuraTurnCases.LEVER_CONFIG, "SectionLevers", true)));
            undo.add(c.onClient(mc -> Mod.with(BossAuraTurnCases.LEVER_CONFIG, "SectionLeversEarly", true)));
            undo.add(c.onClient(mc -> Mod.with(BossAuraTurnCases.LEVER_CONFIG, "Range", 4.5)));
            undo.add(c.onClient(mc -> Mod.with(BossAuraTurnCases.LEVER_CONFIG, "CooldownMs", 50)));
            if (keys) { // forward and back at once: both held, nothing moves
                c.ctx().getInput().holdKey(o -> o.keyUp);
                c.ctx().getInput().holdKey(o -> o.keyDown);
            }
            int flags0 = c.scenario().flags().size();
            if (also != null) {
                st = c.onClient(mc -> SameTick.start(also, ticks.equals(".") ? 3 : 7, p -> p instanceof ServerboundUseItemOnPacket, 4, 5));
            }
            c.onClient(mc -> {
                WireCapture.describe = AuraClickRhythmCases::text;
                WireCapture.start();
                return null;
            });
            click(c, ticks);
            undo.add(c.onClient(mc -> Mod.with(BossAuraTurnCases.LEVER_CONFIG, "Enabled", true)));
            int flips = 0;
            int t = 0;
            for (int r = 0; r < ROUNDS; r++) {
                c.server().command("setblock 27 124 127 minecraft:lever[face=wall,facing=west,powered=false]");
                goldor(c); // a new run: the Aura forgets which levers it flicked
                for (int i = 0; i < ROUND_TICKS; i++) {
                    if (also == SameTick.Act.TP && ++t % 7 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    c.ctx().waitTicks(1);
                }
                flips += c.onClient(mc -> mc.level.getBlockState(BossAuraTurnCases.LEVER).getValue(LeverBlock.POWERED)) ? 1 : 0;
            }
            click(c, null);
            int went = c.onClient(mc -> clicks);
            List<List<String>> wire = serverTicks(WireCapture.snapshot());
            String hisAct = also == null ? null : switch (also) {
                case SWAP -> "set_carried_item";
                case OPEN_CLICK -> "container_click";
                case TP -> "accept_teleportation";
                // His right click lands on the stand under his crosshair: an entity click, no use_item.
                case USE_KEY -> "interact";
                default -> "use_item";
            };
            int hits = 0;
            int looks = 0;
            int looksOnHit = 0;
            int auraClicks = 0;
            int met = 0;
            int behind = 0;
            int acts = 0;
            List<String> first = new ArrayList<>();
            for (int i = 0; i < wire.size(); i++) {
                List<String> w = wire.get(i);
                boolean look = elsewhere(w.get(w.size() - 1), yaw, pitch);
                boolean hit = w.contains("attack");
                boolean auraClick = w.contains("use_item_on");
                hits += hit ? 1 : 0;
                looks += look ? 1 : 0;
                looksOnHit += look && hit ? 1 : 0;
                auraClicks += auraClick ? 1 : 0;
                acts += hisAct != null && w.contains(hisAct) ? 1 : 0;
                behind += w.contains("interact") && i > 0 && wire.get(i - 1).contains("use_item_on") ? 1 : 0;
                met += hisAct != null && w.contains(hisAct) && (look || auraClick) ? 1 : 0;
                if (first.isEmpty() && auraClick) {
                    first.addAll(wire.subList(Math.max(0, i - 3), i + 1).stream().map(Object::toString).toList());
                }
            }
            c.note(String.format(Locale.ROOT, "his clicks \"%s\" x%d (%d hits on the wire), lever flipped in %d of %d rounds, %d use_item_on,"
                            + " looks away from his view in %d movement packets (%d in the tick of a hit of his)%s; first click %s",
                    ticks, went, hits, flips, ROUNDS, auraClicks, looks, looksOnHit,
                    hisAct == null ? "" : ", his " + hisAct + " x" + acts + " in a tick with the aura's look or click: " + met
                            + ", right behind its click: " + behind, first));
            if (ticks.equals(".")) {
                int pressed = st.done();
                c.check(pressed >= ROUNDS * ROUND_TICKS / 4 && acts >= pressed - 2,
                        "only " + acts + " of his " + pressed + " right clicks reached the wire");
            } else {
                c.check(went >= ROUNDS * ROUND_TICKS / 2, "only " + went + " clicks of his went in (nothing tested)");
            }
            c.check(!stand || hits >= went * 0.8, "only " + hits + " of his " + went + " clicks hit the stand (nothing tested)");
            c.check(flips >= (also == null ? ROUNDS - 2 : ROUNDS / 2), "the Lever Aura flipped the lever in only " + flips + " of "
                    + ROUNDS + " rounds while he left-clicked \"" + ticks + "\"");
            if (also != null) {
                // His right click on the stand waits for the tick behind the aura's block click.
                c.check(met + behind > 0, "his " + also + " never met the aura's look or click (nothing tested)");
            }
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged: " + c.scenario().flags().stream().distinct().limit(6).toList());
        } finally {
            click(c, null);
            WireCapture.stop();
            WireCapture.describe = null;
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            if (keys) {
                c.ctx().getInput().releaseKey(o -> o.keyUp);
                c.ctx().getInput().releaseKey(o -> o.keyDown);
            }
            c.onClient(mc -> {
                BossAuraTurnCases.restore(undo);
                return null;
            });
            c.server().command("kill @e[type=armor_stand,x=27,y=125,z=127,distance=..3]");
            c.server().command("kill @e[type=armor_stand,x=23.5,y=124,z=127.5,distance=..1]");
            c.server().command("fill 21 123 123 30 129 131 minecraft:air");
            c.server().command("forceload remove 18 123 30 142");
            c.hx().give(4, "minecraft:air");
            c.hx().give(5, "minecraft:air");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    private static void goldor(Session c) {
        c.hx().chat(TerminalAuraCases.GOLDOR);
        c.waitUntil("Floor7Tracker phase P3",
                mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
    }

    /** A movement packet as "move yaw pitch" (or "move" without a look), any other by its packet name. */
    private static String text(Object p) {
        if (p instanceof ServerboundMovePlayerPacket m) {
            return m.hasRotation() ? String.format(Locale.ROOT, "move %.1f %.1f", m.getYRot(0f), m.getXRot(0f)) : "move";
        }
        return p instanceof Packet<?> q ? q.type().id().getPath() : "-";
    }

    /** Whether the packet reports a look that is not his ({@code yaw}, {@code pitch}). */
    private static boolean elsewhere(String move, float yaw, float pitch) {
        String[] f = move.split(" ");
        return f.length == 3 && (Math.abs(Mth.wrapDegrees(Float.parseFloat(f[1]) - yaw)) > 1f
                || Math.abs(Float.parseFloat(f[2]) - pitch) > 1f);
    }

    /** Whether a movement packet follows each teleport accept (26.2); 26.3's accept carries the position and look itself. */
    private static final boolean ECHO = java.util.Arrays.stream(
            net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket.class.getDeclaredFields())
            .filter(f -> !java.lang.reflect.Modifier.isStatic(f.getModifiers())).count() == 1;

    /** GrimAC's ticks: each up to its movement packet (a teleport's echo aside), or to the tick end when there was none. */
    private static List<List<String>> serverTicks(List<WireCapture.Sent> sent) {
        List<List<String>> out = new ArrayList<>();
        List<String> w = new ArrayList<>();
        boolean echo = false;
        boolean moved = false;
        for (WireCapture.Sent x : sent) {
            String t = x.text();
            w.add(t);
            boolean move = t.startsWith("move") && !echo;
            echo = ECHO && t.equals("accept_teleportation") || echo && !t.startsWith("move");
            boolean end = t.equals("client_tick_end");
            if (move || end && !moved) {
                out.add(w);
                w = new ArrayList<>();
            }
            moved = move || moved && !end;
        }
        return out;
    }
}
