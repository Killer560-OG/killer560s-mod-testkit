package dev.testkit.gametest.boss;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Auto Debuff over a whole M7 P5 spawn (autodebuff-restore-1222): Last Breath through the countdown, the swap to the Ice Spray
 * Wand, the jump, the spray, then the weapon on a real ender dragon. Red's flame burst starts it, as in 837.
 * <ul>
 *   <li>1222-autodebuff-mage-fight / -healer-flay: nothing of his; the spray must go on the spawn tick.</li>
 *   <li>1222-autodebuff-two-dragons: Red dies right after its spray while Orange counts down, so a second run follows at once.</li>
 *   <li>1222-autodebuff-respawn: a second burst over Red, still alive as far as the client knows (its death was never seen): it
 *   is jumped for and sprayed a second time.</li>
 *   <li>1222-autodebuff-no-wand: no wand in the hotbar: no jump, and nothing used in its place.</li>
 *   <li>1222-same-autodebuff-use / -attack: his click every third tick, and in the very tick the swap to the wand, the jump and
 *   the spray are due (see {@link #aimClicks}). His click and the feature's swap or use never share a server tick, and the spray
 *   goes in the first tick he leaves it.</li>
 *   <li>1222-same-autodebuff-swap: a scroll between two sticks every tick, the hits after the spawn included.</li>
 *   <li>1222-same-autodebuff-click: E, a click and Escape in the tick of a use, then his inventory open over the spawn: nothing
 *   of the feature goes out while it is open, and the spray goes once it is closed.</li>
 *   <li>1222-same-autodebuff-tp: server teleports all through it, one of them just before the spawn.</li>
 * </ul>
 * GrimAC silent in all of them (the session's verdict), on default and on experimental checks.
 */
final class AutoDebuff1222Cases {

    private static final String AD = "autodebuff.AutoDebuffConfig";
    private static final String AD_FEATURE = "autodebuff.AutoDebuffFeature";
    private static final String WD = "witherdragons.WitherDragonsConfig";
    private static final String WD_FEATURE = "witherdragons.WitherDragonsFeature";

    private enum Kind { FIGHT, FLAY, TWO_DRAGONS, RESPAWN, NO_WAND }

    /** What the feature is about to do in a client tick. */
    private enum Due { SWAP, JUMP, SPRAY }

    private static final Identifier AHEAD = Identifier.parse("testkit:autodebuff_ahead");
    private static boolean hooked;
    /** START_CLIENT_TICK ahead of every mod's handler, while a case with an aimed click runs. */
    private static volatile Consumer<Minecraft> ahead;

    private AutoDebuff1222Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1222-autodebuff-mage-fight", c -> run(c, Kind.FIGHT, null));
        s.test("1222-autodebuff-healer-flay", c -> run(c, Kind.FLAY, null));
        s.test("1222-autodebuff-two-dragons", c -> run(c, Kind.TWO_DRAGONS, null));
        s.test("1222-autodebuff-respawn", c -> run(c, Kind.RESPAWN, null));
        s.test("1222-autodebuff-no-wand", c -> run(c, Kind.NO_WAND, null));
        s.test("1222-same-autodebuff-use", c -> run(c, Kind.FIGHT, SameTick.Act.USE_CLICK));
        s.test("1222-same-autodebuff-attack", c -> run(c, Kind.FIGHT, SameTick.Act.ATTACK));
        s.test("1222-same-autodebuff-swap", c -> run(c, Kind.FIGHT, SameTick.Act.SWAP));
        s.test("1222-same-autodebuff-click", c -> run(c, Kind.FIGHT, SameTick.Act.KEY_OPEN_CLICK));
        s.test("1222-same-autodebuff-tp", c -> run(c, Kind.FIGHT, SameTick.Act.TP));
    }

    /** What went out, read as each packet is handed to the connection. */
    private static final class Wire {
        /** Auto Debuff's own packets: "ticks to the spawn, what, slot". */
        private final List<String> log = new ArrayList<>();
        private final int[] uses = new int[9];
        /** Uses of anything but the wand between the end of Last Breath's fire and the spawn. */
        private final List<String> beforeSpawn = new ArrayList<>();
        private final List<String> whileOpen = new ArrayList<>();
        /** Every packet of each client tick that told the server a jump. */
        private final List<List<String>> jumpTicks = new ArrayList<>();
        private int sprayedAt = 999;
        /** Client ticks the first dragon was alive before the first spray. */
        private int late;
        /** The most slot changes one client tick sent. Not PacketTrace's count: its tick starts behind the mod's START handlers, so
         *  the slot vanilla sent for his scroll and the feature's swap a tick later are one "tick" there. */
        private int slotsInTick;
        private final List<String> tick = new ArrayList<>();
        /** The feature's uses in the running client tick. */
        private int ours;
        /** What was due at the running client tick's START (aimed clicks only, else null), and what packet tells his click. */
        private Due due;
        private String his;
        /** Per Due, the ticks his click went out in while it was due. */
        private final int[] met = new int[Due.values().length];
        /** Ticks the spray was due in that carried neither his click nor the spray (one with a server correction is not free). */
        private int idle;
        private boolean jump;
        private Consumer<Packet<?>> was;
        private boolean installed;

        /** {@code alone}: no action of his, so every packet is judged as the feature's (else SameTick asks {@link #feature}). */
        void install(boolean alone) {
            was = PacketTrace.tap;
            installed = true;
            PacketTrace.tap = p -> {
                if (was != null) was.accept(p);
                any(p);
                if (alone) feature(p);
            };
        }

        void uninstall() {
            if (!installed) return;
            installed = false;
            PacketTrace.tap = was;
        }

        private synchronized void any(Packet<?> p) {
            tick.add(p.type().id().getPath());
            if (p instanceof ServerboundPlayerInputPacket in && in.input().jump()) jump = true;
            if (p instanceof ServerboundClientTickEndPacket) {
                if (jump) jumpTicks.add(List.copyOf(tick));
                if (uses[2] == 0 && left() == -1) late++;
                slotsInTick = Math.max(slotsInTick, (int) tick.stream().filter("set_carried_item"::equals).count());
                if (due != null) {
                    if (tick.stream().filter(his::equals).count() > (his.equals("use_item") ? ours : 0)) met[due.ordinal()]++;
                    else if (due == Due.SPRAY && ours == 0 && !tick.contains("accept_teleportation")) idle++;
                }
                due = null;
                ours = 0;
                jump = false;
                tick.clear();
            }
        }

        /** SameTick's question about each packet that is not his: a swap to one of the feature's slots, or a use. */
        synchronized boolean feature(Packet<?> p) {
            Minecraft mc = Minecraft.getInstance();
            int left = left();
            String what;
            if (p instanceof ServerboundSetCarriedItemPacket s && s.getSlot() >= 1 && s.getSlot() <= 3) {
                what = left + " slot " + s.getSlot();
            } else if (p instanceof ServerboundUseItemPacket) {
                int slot = mc.player.getInventory().getSelectedSlot();
                uses[slot]++;
                ours++;
                what = left + " use " + slot;
                if (slot == 2) sprayedAt = Math.min(sprayedAt, left);
                if (left >= 0 && left <= 10 && slot != 2) beforeSpawn.add(what);
            } else {
                return false;
            }
            if (log.size() < 400) log.add(what);
            if (containerUp(mc)) whileOpen.add(what);
            return true;
        }

        /** At START: what the tick has due; true while his click has not been in such a tick yet. */
        synchronized boolean starts(Due d) {
            due = d;
            return d != null && met[d.ordinal()] == 0;
        }

        synchronized boolean usedThisTick() {
            return tick.contains("use_item");
        }

        synchronized int uses(int slot) {
            return uses[slot];
        }

        synchronized int jumps() {
            return jumpTicks.size();
        }

        synchronized String last() {
            return String.join(", ", log.subList(Math.max(0, log.size() - 24), log.size()));
        }
    }

    private static boolean containerUp(Minecraft mc) {
        return McCompat.screen(mc) instanceof AbstractContainerScreen<?> || mc.player.containerMenu != mc.player.inventoryMenu;
    }

    /** Ticks until the priority dragon spawns, -1 once it is alive, 999 with none. */
    private static int left() {
        Object d = Mod.staticCall(WD_FEATURE, "priorityDragon");
        String state = d == null ? "" : String.valueOf(Mod.call(d, "state"));
        return state.equals("SPAWNING") ? (Integer) Mod.call(d, "timeToSpawn") : state.equals("ALIVE") ? -1 : 999;
    }

    /** The dragon's entity is here with its health, which makes it a target for Mage. */
    private static boolean fighting() {
        Object d = left() == -1 ? Mod.staticCall(WD_FEATURE, "priorityDragon") : null;
        return d != null && ((Number) Mod.call(d, "health")).floatValue() > 0f;
    }

    /** What the feature will do in the tick that starts now unless his click holds it, in its own order (AutoDebuffFeature.tick). */
    private static Due due(Minecraft mc, Wire w) {
        int left = left();
        if (left > 10 || w.uses(2) > 0) return null;
        if (left == -1) return Due.SPRAY;
        if (mc.player.getInventory().getSelectedSlot() != 2) return Due.SWAP;
        if (left <= 6 && mc.player.onGround() && !(Boolean) Mod.field(AD_FEATURE, "jumpedThisSpawn")) return Due.JUMP;
        return left == 0 ? Due.SPRAY : null;
    }

    /**
     * His click in the first tick each {@link Due} comes up in: pressed at that tick's START ahead of the mod, which sees it queued as
     * it sees a press between two ticks. Not foretold at the END before: a countdown value that comes twice or never makes it miss.
     */
    private static void aimClicks(SameTick st, SameTick.Act act, Wire w) {
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(AHEAD, Event.DEFAULT_PHASE);
            ClientTickEvents.START_CLIENT_TICK.register(AHEAD, mc -> {
                Consumer<Minecraft> a = ahead;
                if (a != null) a.accept(mc);
            });
        }
        boolean[] now = {false};
        st.forceWhen(() -> now[0]);
        ahead = mc -> {
            KeyMapping key = act == SameTick.Act.ATTACK ? mc.options.keyAttack : mc.options.keyUse;
            // One of his every-third clicks may be queued for this tick already: it is the aimed one then.
            if (w.starts(due(mc, w)) && !(Boolean) Mod.staticCall("util.ActionGate", "hisClickQueued", key)) {
                now[0] = true;
                st.injectNow(mc);
                now[0] = false;
            }
        };
    }

    private static void run(Session c, Kind kind, SameTick.Act act) throws Exception {
        boolean healer = kind == Kind.FLAY;
        boolean click = act == SameTick.Act.KEY_OPEN_CLICK;
        boolean two = kind == Kind.TWO_DRAGONS;
        boolean twice = two || kind == Kind.RESPAWN;
        boolean aimed = act == SameTick.Act.USE_CLICK || act == SameTick.Act.ATTACK;
        int x = healer ? 27 : 56;
        int y = healer ? 14 : 30;
        int z = healer ? 72 : 80;
        Wire w = new Wire();
        w.his = act == SameTick.Act.ATTACK ? "attack" : "use_item";
        SameTick st = null;
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings on = new HxKit.Settings(c).with(AD, "OnMage", true).with(AD, "OnHealer", true)
                     .with(AD, "MeleeAfter", !twice).with(AD, "PingCompensation", false).with(AD, "ManualOffsetTicks", 0)
                     .with(AD, "StopLastBreathTicks", 10).with(AD, "JumpLeadTicks", 6)
                     .with(WD, "Enabled", false).with(WD, "RelicsEnabled", false).with(WD, "DragonPriority", false)
                     .with("splittimers.SplitTimersConfig", "Enabled", false)
                     .with(AD, "Enabled", false)) {
            GrimTickCases.debuffArena(c, healer ? "Healer" : "Mage", x, y, z);
            c.server().command("item replace entity @a hotbar.3 with iron_sword[custom_data={id:\""
                    + (healer ? "FLAMING_FLAY" : "DARK_CLAYMORE") + "\"}]");
            if (kind == Kind.NO_WAND) c.server().command("item replace entity @a hotbar.2 with air");
            if (two) c.server().command("setblock 32 22 59 stone"); // Red's statue: it breaks when Red dies
            SameTickCases.sticks(c);
            if (act == SameTick.Act.ATTACK) {
                SameTickGapCases.zombie(c, x + 0.5, y + 1.15, z + 2.6); // up there his crosshair stays on it at the jump's top
            }
            long mark = c.hx().head();
            c.onClient(mc -> {
                PacketTrace.start();
                w.install(act == null);
                Mod.staticCall("witherdragons.WitherDragon", "resetAll");
                Mod.setField(WD_FEATURE, "priorityDragon", null);
                Mod.staticCall(AD_FEATURE, "reset");
                Mod.set(AD, "setEnabled", true);
                return null;
            });
            if (act != null) {
                int every = act == SameTick.Act.SWAP ? 1 : 3;
                st = c.onClient(mc -> {
                    SameTick t = SameTick.start(act, every, w::feature, 4, 5);
                    if (aimed) aimClicks(t, act, w);
                    if (click) t.armedBy(() -> left() <= 40 && w.usedThisTick());
                    return t;
                });
            }
            c.server().command("particle minecraft:flame 27.0 19.0 59.0 2 3 2 0 20 force @a");
            c.waitUntil("Red spawning, the priority", mc -> left() <= 100, 60);

            // ---- the countdown and the spray
            int sprays = twice ? 2 : kind == Kind.NO_WAND ? 0 : 1;
            boolean orange = false;
            boolean again = false;
            boolean redDead = false;
            boolean dragon = false;
            boolean opened = false;
            boolean nearTp = false;
            int alive = 0;
            int fought = 0;
            double top = y;
            for (int i = 0; i < 400 && fought < 45 && !(twice && w.uses(2) >= 2); i++) {
                if (act == SameTick.Act.TP) {
                    int now = c.onClient(mc -> left());
                    boolean near = !nearTp && now <= 5;
                    nearTp |= near;
                    if (near || i % 12 == 0) {
                        c.server().command("tp @a " + (x + 0.5) + " " + y + " " + (z + 0.5) + " 0 0");
                    }
                }
                c.ctx().waitTicks(1);
                int left = c.onClient(mc -> left());
                top = Math.max(top, c.onClient(mc -> mc.player.getY()));
                if (two && !orange && left <= 82) {
                    orange = true;
                    c.server().command("particle minecraft:flame 85.0 19.0 56.0 2 3 2 0 20 force @a");
                }
                if (two && !redDead && w.uses(2) == 1) {
                    redDead = true;
                    c.server().command("setblock 32 22 59 air");
                }
                if (kind == Kind.RESPAWN && !again && left == -1 && w.uses(2) == 1) {
                    again = true;
                    c.server().command("particle minecraft:flame 27.0 19.0 59.0 2 3 2 0 20 force @a");
                }
                if (click && !opened && left <= 14) { // open over the wand's swap, the jump and the spawn
                    opened = true;
                    c.onClient(mc -> {
                        KeyMapping.click(mc.options.keyInventory.getDefaultKey());
                        return null;
                    });
                    c.waitUntil("his inventory open", AutoDebuff1222Cases::containerUp, 20);
                }
                if (left == -1 && !twice) {
                    alive++;
                    if (c.onClient(mc -> fighting())) fought++;
                    if (click && alive == 5) {
                        c.onClient(mc -> {
                            mc.player.closeContainer();
                            return null;
                        });
                    }
                    // Its entity comes after the spray, so the spray is the countdown's; its health makes it a target for Mage.
                    if (!dragon && (w.uses(2) > 0 || alive >= 8)) {
                        dragon = true;
                        c.server().command("summon minecraft:ender_dragon 27 18 59 {NoAI:1b,Silent:1b,Tags:[\"tkdebuff\"]}");
                    }
                }
            }
            c.ctx().waitTicks(5);
            c.server().sync(20, () -> c.ctx().waitTicks(1)); // a stalled server is behind: its records are read below
            if (st != null) {
                SameTick t = st;
                st = null;
                SameTick.judge(c, t, "auto debuff", click || act == SameTick.Act.TP ? SameTick.Expect.ACTED : SameTick.Expect.APART);
                c.check(!click || t.both() > 0 || t.playerWithinTwoAfterFeature() > 0,
                        "his inventory click was not next to the feature's packets (" + t.report() + ")");
            }
            c.onClient(mc -> {
                w.uninstall();
                PacketTrace.stop();
                return null;
            });

            // ---- what it did
            List<String> items = c.hx().events(mark, "use_item").stream().map(e -> e.get("item").getAsString()).toList();
            long wandUses = items.stream().filter("minecraft:blaze_rod"::equals).count();
            long weaponUses = items.stream().filter("minecraft:iron_sword"::equals).count();
            c.note(String.format(Locale.ROOT, "%d Last Breath use(s), %d spray(s) (first at %d ticks), %d hit(s), %d jump(s) to y %.2f;"
                    + " the server saw %d wand and %d weapon use(s); last packets: %s", w.uses(1), w.uses(2), w.sprayedAt, w.uses(3),
                    w.jumps(), top, wandUses, weaponUses, w.last())
                    + (aimed ? "; ticks with his click while the swap, the jump and the spray were due: " + Arrays.toString(w.met)
                    + ", ticks the spray was due in with neither: " + w.idle : ""));
            c.check(w.uses(1) >= 10, "Last Breath was used " + w.uses(1) + " times over the countdown, want 10 or more");
            c.check(w.whileOpen.isEmpty(), "sent while his inventory was open: " + w.whileOpen);
            c.check(w.slotsInTick <= 1, w.slotsInTick + " slot changes went out in one tick, want 1 at most");
            List<String> outside = PacketTrace.sentOutsideTick().stream().filter(o -> !o.endsWith(" container_click")).toList();
            c.check(outside.isEmpty(), "sent outside a tick (after its client_tick_end, before the next tick): " + outside);
            boolean still = click || kind == Kind.NO_WAND; // no jump: a menu over the spawn, or nothing to jump for
            c.check(w.beforeSpawn.isEmpty(), "used something else in the wand's place: " + w.beforeSpawn);
            c.check(w.uses(2) == sprays && wandUses >= sprays, "want " + sprays + " spray(s), got " + w.uses(2)
                    + " on the wire and " + wandUses + " at the server");
            c.check(w.jumps() == (still ? 0 : sprays), "want " + (still ? 0 : sprays) + " jump(s), got " + w.jumps());
            c.check(still || act == SameTick.Act.TP || top > y + 0.9, "the jump never left the floor (top y " + top + ")");
            // One tick late is a server that ran two ticks inside one of the client's.
            c.check(act != null || sprays == 0 || w.sprayedAt == 0 || w.sprayedAt == -1 && w.late <= 1, "the spray went out at "
                    + w.sprayedAt + " ticks to the spawn, " + w.late + " tick(s) after it; want the spawn tick");
            c.check(twice || w.uses(3) >= 2 && weaponUses >= 2, "the weapon was used " + w.uses(3) + " time(s) after the spawn ("
                    + weaponUses + " at the server), want 2 or more");
            if (aimed) {
                c.check(Arrays.stream(w.met).allMatch(n -> n > 0), "his click was in " + Arrays.toString(w.met)
                        + " tick(s) with the swap, the jump and the spray due, want each at least once (nothing tested)");
                c.check(w.jumpTicks.get(0).contains(w.his), "his click was not in the jump's tick (nothing tested): " + w.jumpTicks);
                c.check(w.idle == 0, "the spray was due in " + w.idle + " tick(s) without his click and did not go");
            }
        } finally {
            SameTick t = st;
            c.onClient(mc -> {
                ahead = null;
                if (t != null) t.close();
                w.uninstall();
                PacketTrace.stop();
                Mod.set(AD, "setEnabled", false);
                Mod.staticCall("witherdragons.WitherDragon", "resetAll");
                Mod.setField(WD_FEATURE, "priorityDragon", null);
                if (McCompat.screen(mc) != null) mc.player.closeContainer();
                mc.player.getInventory().setSelectedSlot(0);
                mc.options.keyJump.setDown(false);
                return null;
            });
            c.server().command("kill @e[type=minecraft:ender_dragon,tag=tkdebuff]");
            c.server().command("kill @e[tag=sametick]");
            if (two) c.server().command("setblock 32 22 59 air");
            GrimTickCases.debuffHome(c, x, y, z);
        }
    }
}
