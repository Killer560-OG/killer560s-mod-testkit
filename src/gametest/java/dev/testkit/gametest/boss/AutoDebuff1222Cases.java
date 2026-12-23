package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.compat.McPackets;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * Auto Debuff over whole M7 P5 spawns. He stands where a debuffer stacks (2.5 blocks from the spawn on each axis, his floor 8
 * below it), the flame burst starts the 100-tick countdown, and a still ender dragon is put in a few ticks after its end, as
 * Hypixel's comes. The bow is a real one: only a drawn shot makes an arrow.
 * <ul>
 *   <li>1222-autodebuff-sight: the wand is used once, on the dragon, never before it is there.</li>
 *   <li>1222-autodebuff-draw: three or more shots drawn 8 ticks or longer, and their arrows are where the dragon appears.</li>
 *   <li>1222-autodebuff-mage-fight: both, then left clicks with a Hyperion and Wither Impact between them.</li>
 *   <li>1222-autodebuff-early: the dragon is there before the countdown ends.</li>
 *   <li>837-boss-grim-autodebuff-swap (Wither Dragons on, Mage Melee After off: nothing after the spray), 1213-boss-autodebuff-wdoff
 *   (Wither Dragons off, a Dark Claymore: left clicks only), 1222-autodebuff-healer-flay (the whip every 10 ticks).</li>
 *   <li>1222-autodebuff-two-dragons: Orange comes 3 s after Red, whose dragon dies right after its spray.</li>
 *   <li>1222-autodebuff-no-wand: shots, no jump, nothing used in the wand's place, and the hits.</li>
 *   <li>1222-autodebuff-keys: W walks him where his camera looks while his body is held on the shots.</li>
 *   <li>1222-same-autodebuff-use / -attack / -swap: his click or scroll every third tick and into the wand's swap, the jump and
 *   the dragon's first ticks. Never in one server tick with the feature's, his own uses keep his look, the spray still goes.</li>
 *   <li>1222-same-autodebuff-click: his inventory opened in the tick of a shot, then again over the spawn: nothing of the feature
 *   goes out while it is open, and the spray goes once it is closed.</li>
 *   <li>1222-same-autodebuff-tp: server teleports all through it, one of them just before the spawn.</li>
 * </ul>
 * GrimAC silent in all of them (the session's verdict), on default and on experimental checks.
 */
final class AutoDebuff1222Cases {

    private static final String AD = "autodebuff.AutoDebuffConfig";
    private static final String AD_FEATURE = "autodebuff.AutoDebuffFeature";
    private static final String WD = "witherdragons.WitherDragonsConfig";
    private static final String WD_FEATURE = "witherdragons.WitherDragonsFeature";

    private enum Kind { SIGHT, DRAW, MAGE, EARLY, SPRAY_ONLY, CLAYMORE, HEALER, TWO_DRAGONS, NO_WAND, KEYS }

    /** Red's and Orange's: his block's x, z, and the dragon's spawn x, z. */
    private static final int[][] SPOTS = {{29, 56, 27, 59}, {82, 58, 85, 56}};
    private static final int FLOOR = 6;

    private AutoDebuff1222Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1222-autodebuff-sight", c -> run(c, Kind.SIGHT, null));
        s.test("1222-autodebuff-draw", c -> run(c, Kind.DRAW, null));
        s.test("1222-autodebuff-mage-fight", c -> run(c, Kind.MAGE, null));
        s.test("1222-autodebuff-early", c -> run(c, Kind.EARLY, null));
        s.test("837-boss-grim-autodebuff-swap", c -> run(c, Kind.SPRAY_ONLY, null));
        s.test("1213-boss-autodebuff-wdoff", c -> run(c, Kind.CLAYMORE, null));
        s.test("1222-autodebuff-healer-flay", c -> run(c, Kind.HEALER, null));
        s.test("1222-autodebuff-two-dragons", c -> run(c, Kind.TWO_DRAGONS, null));
        s.test("1222-autodebuff-no-wand", c -> run(c, Kind.NO_WAND, null));
        s.test("1222-autodebuff-keys", c -> run(c, Kind.KEYS, null));
        s.test("1222-same-autodebuff-use", c -> run(c, Kind.MAGE, SameTick.Act.USE_KEY));
        s.test("1222-same-autodebuff-attack", c -> run(c, Kind.MAGE, SameTick.Act.ATTACK));
        s.test("1222-same-autodebuff-swap", c -> run(c, Kind.MAGE, SameTick.Act.SWAP));
        s.test("1222-same-autodebuff-click", c -> run(c, Kind.MAGE, SameTick.Act.KEY_OPEN_CLICK));
        s.test("1222-same-autodebuff-tp", c -> run(c, Kind.MAGE, SameTick.Act.TP));
    }

    /** One use of the feature's: ticks the dragon has been there (-1: it is not), and how the server's look and his eye are to it. */
    private record Use(int left, int age, double angle, double blocks) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%s, %.0f deg, %.2f blocks", age >= 0 ? "age " + age : "no dragon, " + left + " to go",
                    angle, blocks);
        }
    }

    /** What went out, read as each packet is handed to the connection, split into the feature's and his by who called. */
    private static final class Wire {
        private final List<String> log = new ArrayList<>();
        private final List<Use> sprays = new ArrayList<>();
        private final List<Use> hits = new ArrayList<>();
        private final List<Integer> draws = new ArrayList<>();
        private final List<Integer> weaponAt = new ArrayList<>();
        private final List<String> whileOpen = new ArrayList<>();
        private final List<String> shared = new ArrayList<>();
        /** His uses that carried another look than his camera's. */
        private final List<String> strayLooks = new ArrayList<>();
        private int bowUses, weaponUses, swings, jumps, hisTicks;
        private final int shots0 = shots();
        private int releases;
        private int now;
        private int drawFrom = -1;
        /** The dragon he is on: ticks since the client had it, and the arrows in its body's place right then. */
        private int dragonId = -1;
        private int age = -1;
        private int arrows;
        private float yaw, pitch;
        private final List<String> window = new ArrayList<>();
        private boolean winHis, winOurs, movedSinceEnd, echoNext, jump, usedThisTick;
        private java.util.function.Consumer<Packet<?>> was;
        private boolean installed;

        void install() {
            was = PacketTrace.tap;
            installed = true;
            PacketTrace.tap = p -> {
                if (was != null) was.accept(p);
                any(p);
            };
        }

        void uninstall() {
            if (!installed) return;
            installed = false;
            PacketTrace.tap = was;
        }

        /** SameTick's question; it marks his own injections itself, and asks before {@link #any} has seen the packet. */
        synchronized boolean ours(Packet<?> p) {
            if (p instanceof ServerboundPlayerActionPacket a && a.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM) {
                return shots() - shots0 > releases; // vanilla sends it, later in the tick the feature let the key go
            }
            return action(p) && StackWalker.getInstance().walk(s -> s.anyMatch(f -> f.getClassName().equals(Mod.ROOT + AD_FEATURE)));
        }

        private static boolean action(Packet<?> p) {
            String id = p.type().id().getPath();
            return p instanceof ServerboundUseItemPacket || p instanceof ServerboundSetCarriedItemPacket || McPackets.isSwing(p)
                    || p instanceof ServerboundPlayerActionPacket || id.equals("use_item_on") || id.equals("attack") || id.equals("interact");
        }

        private synchronized void any(Packet<?> p) {
            boolean echo = echoNext && p instanceof ServerboundMovePlayerPacket;
            echoNext = p instanceof ServerboundAcceptTeleportationPacket;
            window.add(p.type().id().getPath());
            if (action(p)) {
                boolean ours = ours(p);
                winOurs |= ours;
                winHis |= !ours;
                window.set(window.size() - 1, window.get(window.size() - 1) + (ours ? "(F)" : "(P)"));
                if (ours) feature(p);
                else if (p instanceof ServerboundUseItemPacket u && (Math.abs(Mth.wrapDegrees(McPackets.useItemYRot(u))) > 1f || Math.abs(McPackets.useItemXRot(u)) > 1f)) {
                    strayLooks.add(String.format(Locale.ROOT, "%.1f/%.1f", McPackets.useItemYRot(u), McPackets.useItemXRot(u)));
                }
            }
            if (p instanceof ServerboundPlayerInputPacket in && in.input().jump() && !jump) {
                jump = true;
                jumps++;
            } else if (p instanceof ServerboundPlayerInputPacket in && !in.input().jump()) {
                jump = false;
            }
            if (p instanceof ServerboundMovePlayerPacket m) {
                yaw = m.getYRot(yaw);
                pitch = m.getXRot(pitch);
                if (!echo) movedSinceEnd = true;
            }
            if (p instanceof ServerboundMovePlayerPacket && !echo || p instanceof ServerboundClientTickEndPacket && !movedSinceEnd) {
                hisTicks += winHis ? 1 : 0;
                if (winHis && winOurs) shared.add(String.join(" ", window));
                winHis = winOurs = false;
                window.clear();
            }
            if (p instanceof ServerboundClientTickEndPacket) {
                movedSinceEnd = false;
                usedThisTick = false;
                now++;
                Minecraft mc = Minecraft.getInstance();
                EnderDragon d = dragon(mc);
                if (d == null) {
                    age = -1;
                } else if (d.getId() != dragonId) {
                    dragonId = d.getId();
                    age = 0;
                    arrows = mc.level.getEntitiesOfClass(AbstractArrow.class,
                            new AABB(d.getX() - 8, d.getY() - 1, d.getZ() - 8, d.getX() + 8, d.getY() + 9, d.getZ() + 8)).size();
                } else {
                    age++;
                }
            }
        }

        private void feature(Packet<?> p) {
            Minecraft mc = Minecraft.getInstance();
            int slot = mc.player.getInventory().getSelectedSlot();
            String what;
            if (p instanceof ServerboundSetCarriedItemPacket s) {
                what = "slot " + s.getSlot();
            } else if (p instanceof ServerboundPlayerActionPacket) {
                releases++;
                what = "release";
                if (drawFrom >= 0) draws.add(now - drawFrom);
                drawFrom = -1;
            } else if (p instanceof ServerboundUseItemPacket) {
                usedThisTick = true;
                what = "use " + slot;
                if (slot == 1) {
                    bowUses++;
                    drawFrom = now;
                } else if (slot == 2) {
                    sprays.add(use(mc));
                } else {
                    weaponUses++;
                    weaponAt.add(now);
                    hits.add(use(mc));
                }
            } else {
                swings++;
                what = "swing " + slot;
                hits.add(use(mc));
            }
            if (log.size() < 400) log.add(now + " " + what);
            if (containerUp(mc)) whileOpen.add(what);
        }

        private Use use(Minecraft mc) {
            EnderDragon d = dragon(mc);
            Vec3 feet = d == null ? null : d.position();
            Vec3 to = d == null ? Vec3.ZERO : feet.add(0, 1.5, 0).subtract(mc.player.getEyePosition()).normalize();
            return new Use(left(), d == null ? -1 : Math.max(0, d.getId() == dragonId ? age + 1 : 0),
                    Math.toDegrees(Math.acos(Mth.clamp(Vec3.directionFromRotation(pitch, yaw).dot(to), -1, 1))),
                    d == null ? -1 : mc.player.getEyePosition().distanceTo(feet));
        }

        synchronized String last() {
            return String.join(", ", log.subList(Math.max(0, log.size() - 30), log.size()));
        }
    }

    /** The feature's own count of shots; a jar from before it had one has none. */
    private static int shots() {
        try {
            return (Integer) Mod.staticCall(AD_FEATURE, "shots");
        } catch (AssertionError | RuntimeException e) {
            return 0;
        }
    }

    private static EnderDragon dragon(Minecraft mc) {
        for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof EnderDragon d && !d.isRemoved() && !d.isDeadOrDying()) return d;
        }
        return null;
    }

    private static boolean containerUp(Minecraft mc) {
        return McCompat.screen(mc) instanceof AbstractContainerScreen<?> || mc.player.containerMenu != mc.player.inventoryMenu;
    }

    /** Ticks until the priority dragon spawns, -1 once its countdown is over, 999 with none. */
    private static int left() {
        Object d = Mod.staticCall(WD_FEATURE, "priorityDragon");
        String state = d == null ? "" : String.valueOf(Mod.call(d, "state"));
        return state.equals("SPAWNING") ? (Integer) Mod.call(d, "timeToSpawn") : state.equals("ALIVE") ? -1 : 999;
    }

    /** END, client thread: his click also goes into the ticks of the wand's swap, the jump and the dragon's first ones, a few
     *  times at most each, so the feature always gets ticks of its own after them. */
    private static BooleanSupplier moments(Wire w) {
        int[] budget = {2, 3, 3};
        return () -> {
            int left = left();
            int i = left >= 1 && left <= 4 ? 0 : left == 5 || left == 6 ? 1 : w.age >= 0 ? 2 : -1;
            return i >= 0 && budget[i]-- > 0;
        };
    }

    private static String room(int[] spot) {
        return "fill " + (spot[0] - 7) + " " + (FLOOR - 1) + " " + (spot[1] - 7) + " " + (spot[0] + 7) + " " + (FLOOR + 28) + " " + (spot[1] + 7) + " ";
    }

    private static String chunks(int[] spot) {
        return (spot[0] - 8) + " " + (spot[1] - 8) + " " + (spot[0] + 8) + " " + (spot[1] + 8);
    }

    private static void stand(Session c, int[] spot) {
        SameTickGapCases.onPlatform(c, spot[0] + 0.5, FLOOR, spot[1] + 0.5, new BlockPos(spot[0], FLOOR - 1, spot[1]));
    }

    /** M7 P5 as the mod reads it, him as {@code cls} (tab list) on the floor of a high room around each stack spot: the test world
     *  is solid rock down here, and a shot climbs 14 blocks. Bow in slot 1, wand in 2, weapon in 3, sticks in 4 and 5. */
    private static void arena(Session c, String cls, String weapon, int[][] spots) {
        c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(M7)");
        c.waitUntil("DungeonState M7", mc -> "M7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
        HxKit.selfClass(c, cls);
        for (int[] spot : spots) {
            c.server().command("forceload add " + chunks(spot));
        }
        c.server().sync(20);
        for (int[] spot : spots) {
            c.server().command(room(spot) + "stone hollow");
        }
        c.server().command("clear @a");
        for (String e : new String[]{"resistance 120 4", "instant_health 1 10", "saturation 120 0", "night_vision 120 0"}) {
            c.server().command("effect give @a minecraft:" + e + " true");
        }
        c.server().command("item replace entity @a hotbar.1 with bow[custom_data={id:\"LAST_BREATH\"}]");
        c.server().command("item replace entity @a hotbar.2 with blaze_rod[custom_data={id:\"ICE_SPRAY_WAND\"}]");
        c.server().command("item replace entity @a hotbar.3 with iron_sword[custom_data={id:\"" + weapon + "\"}]");
        c.server().command("item replace entity @a inventory.0 with arrow 64");
        HxKit.built(c);
        stand(c, spots[0]);
        SameTickCases.sticks(c);
        c.waitUntil("in P5 with the bow, the wand and arrows", mc -> mc.player.getInventory().getItem(1).is(net.minecraft.world.item.Items.BOW)
                && mc.player.getInventory().getItem(2).is(net.minecraft.world.item.Items.BLAZE_ROD)
                && mc.player.getInventory().getItem(9).is(net.minecraft.world.item.Items.ARROW)
                && (Boolean) Mod.staticCall("witherdragons.P5State", "inP5"), 200);
    }

    private static void burst(Session c, int[] spot) {
        c.server().command("particle minecraft:flame " + spot[2] + ".0 19.0 " + spot[3] + ".0 2 3 2 0 20 force @a");
    }

    private static void summon(Session c, int[] spot) {
        c.server().command("summon minecraft:ender_dragon " + spot[2] + ".0 14.0 " + spot[3] + ".0 {NoAI:1b,Silent:1b,Tags:[\"tkdebuff\"]}");
    }

    private static void run(Session c, Kind kind, SameTick.Act act) throws Exception {
        boolean two = kind == Kind.TWO_DRAGONS;
        boolean menu = act == SameTick.Act.KEY_OPEN_CLICK;
        int[][] spots = two ? SPOTS : new int[][]{SPOTS[0]};
        Wire w = new Wire();
        SameTick st = null;
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings on = new HxKit.Settings(c).with(AD, "OnMage", true).with(AD, "OnHealer", true)
                     .with(AD, "MeleeAfter", kind != Kind.SPRAY_ONLY && !two)
                     .with(WD, "Enabled", kind == Kind.SPRAY_ONLY).with(WD, "RelicsEnabled", false).with(WD, "DragonPriority", false)
                     .with("splittimers.SplitTimersConfig", "Enabled", false).with(AD, "Enabled", false)) {
            arena(c, kind == Kind.HEALER ? "Healer" : "Mage", kind == Kind.HEALER ? "FLAMING_FLAY"
                    : kind == Kind.CLAYMORE ? "DARK_CLAYMORE" : "HYPERION", spots);
            if (kind == Kind.NO_WAND) c.server().command("item replace entity @a hotbar.2 with air");
            if (act == SameTick.Act.ATTACK) {
                SameTickGapCases.zombie(c, spots[0][0] + 0.5, FLOOR + 1.15, spots[0][1] + 2.6);
            }
            long mark = c.hx().head();
            c.onClient(mc -> {
                PacketTrace.start();
                w.install();
                Mod.staticCall("witherdragons.WitherDragon", "resetAll");
                Mod.setField(WD_FEATURE, "priorityDragon", null);
                Mod.staticCall(AD_FEATURE, "reset");
                Mod.set(AD, "setEnabled", true);
                return null;
            });
            if (act != null) {
                st = c.onClient(mc -> {
                    SameTick t = SameTick.start(act, 3, w::ours, 4, 5);
                    if (act == SameTick.Act.USE_KEY || act == SameTick.Act.ATTACK) t.forceWhen(moments(w));
                    if (act == SameTick.Act.ATTACK) t.digAnywhereWhen(() -> true);
                    if (menu) t.armedBy(() -> left() <= 40 && w.usedThisTick);
                    return t;
                });
            }
            burst(c, spots[0]);
            c.waitUntil("Red spawning, the priority", mc -> left() <= 100, 60);

            int came = 0;       // dragons put in
            int over = 0;       // ticks since the countdown's end
            boolean orange = false;
            boolean opened = false;
            boolean nearTp = false;
            double top = FLOOR;
            for (int i = 0; i < 420 && !(came == spots.length && w.age >= 45); i++) {
                int left = c.onClient(mc -> left());
                if (act == SameTick.Act.TP) {
                    boolean near = !nearTp && left <= 5;
                    nearTp |= near;
                    if (near || i % 12 == 0) {
                        c.server().command("tp @a " + (spots[0][0] + 0.5) + " " + FLOOR + " " + (spots[0][1] + 0.5) + " 0 0");
                    }
                }
                c.ctx().waitTicks(1);
                top = Math.max(top, c.onClient(mc -> mc.player.getY()));
                if (kind == Kind.KEYS && left <= 30) {
                    keys(c);
                    return;
                }
                if (two && !orange && left <= 40) {
                    orange = true;
                    burst(c, spots[1]);
                }
                if (two && came == 1 && w.sprays.size() == 1 && w.age >= 3) { // Red dies, and he goes on to Orange
                    c.server().command("kill @e[type=minecraft:ender_dragon,tag=tkdebuff]");
                    stand(c, spots[1]);
                    c.waitUntil("Orange the priority", mc -> left() <= 60, 60);
                    over = 0;
                    came = 2;
                    continue;
                }
                if (menu && !opened && left <= 14) { // open over the wand's swap, the jump and the spawn
                    opened = true;
                    c.onClient(mc -> {
                        KeyMapping.click(mc.options.keyInventory.getDefaultKey());
                        return null;
                    });
                    c.waitUntil("his inventory open", AutoDebuff1222Cases::containerUp, 20);
                }
                if (menu && w.age == 5) {
                    c.onClient(mc -> {
                        mc.player.closeContainer();
                        return null;
                    });
                }
                over += left == -1 ? 1 : 0;
                boolean due = kind == Kind.EARLY ? left <= 4 : over == 3;
                if (due && came == 0) {
                    came = 1;
                    summon(c, spots[0]);
                } else if (due && came == 2 && w.age < 0) {
                    came = 3;
                    summon(c, spots[1]);
                } else if (came == 3 && w.age >= 45) {
                    break;
                }
            }
            c.ctx().waitTicks(3);
            SameTick t = st;
            st = null;
            c.onClient(mc -> {
                if (t != null) t.close();
                w.uninstall();
                PacketTrace.stop();
                return null;
            });
            judge(c, kind, act, w, t, mark, top);
        } finally {
            SameTick t = st;
            c.onClient(mc -> {
                if (t != null) t.close();
                w.uninstall();
                PacketTrace.stop();
                Mod.set(AD, "setEnabled", false);
                Mod.staticCall("witherdragons.WitherDragon", "resetAll");
                Mod.setField(WD_FEATURE, "priorityDragon", null);
                if (McCompat.screen(mc) != null) mc.player.closeContainer();
                mc.player.getInventory().setSelectedSlot(0);
                mc.options.keyJump.setDown(false);
                mc.options.keyUp.setDown(false);
                return null;
            });
            c.ctx().waitTicks(2);
            c.server().command("kill @e[type=minecraft:ender_dragon,tag=tkdebuff]");
            c.server().command("kill @e[type=minecraft:arrow]");
            c.server().command("kill @e[tag=sametick]");
            c.server().command("clear @a");
            c.server().command("effect clear @a");
            GrimTickCases.home(c);
            for (int[] spot : spots) {
                c.server().command(room(spot) + "stone");
                c.server().command("forceload remove " + chunks(spot));
            }
        }
    }

    /** His camera looks east, his body up at the spawn north-west of him: W still walks him east. */
    private static void keys(Session c) {
        c.onClient(mc -> {
            Mod.staticCall("util.ViewFreeze", "look", -90f, 0f);
            return null;
        });
        c.ctx().waitTicks(2);
        double[] from = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getZ(), mc.player.getYRot(),
                (Float) Mod.staticCall("util.ViewFreeze", "viewYaw")});
        c.onClient(mc -> {
            mc.options.keyUp.setDown(true);
            return null;
        });
        c.ctx().waitTicks(12);
        double[] to = c.onClient(mc -> {
            mc.options.keyUp.setDown(false);
            return new double[]{mc.player.getX(), mc.player.getZ(), mc.player.getXRot()};
        });
        double dx = to[0] - from[0];
        double dz = to[1] - from[1];
        c.note(String.format(Locale.ROOT, "body yaw %.1f pitch %.1f, camera yaw %.1f: 12 ticks of W moved him %.2f east, %.2f south",
                from[2], to[2], from[3], dx, dz));
        c.check(Math.abs(Mth.wrapDegrees(from[2] - from[3])) > 60 && to[2] < -60, "his body was not held up at the spawn (nothing tested)");
        c.check(dx > 1.0 && Math.abs(dz) < 0.45 * dx, "W did not walk him where his camera looks");
    }

    /** Every failure of the parts this kind is about, in one message: the parts are the spray, the shots, the hits, and the wire. */
    private static void judge(Session c, Kind kind, SameTick.Act act, Wire w, SameTick t, long mark, double top) {
        List<JsonObject> server = c.hx().events(mark, "use_item");
        java.util.function.ToLongFunction<String> seen = item -> server.stream()
                .filter(e -> ("minecraft:" + item).equals(e.get("item").getAsString())).count();
        List<Integer> held = c.hx().events(mark, "held").stream().map(e -> e.get("slot").getAsInt()).toList();
        c.note(String.format(Locale.ROOT, "sprays %s; draws of %s ticks, %d arrow(s) up there when it came; %d swing(s), %d weapon use(s);"
                        + " %d jump(s) to y %.2f; the server saw %d bow, %d wand, %d weapon use(s) and slots %s",
                w.sprays, w.draws, w.arrows, w.swings, w.weaponUses, w.jumps, top,
                seen.applyAsLong("bow"), seen.applyAsLong("blaze_rod"), seen.applyAsLong("iron_sword"), held));
        c.note("last packets: " + w.last() + (t == null ? "" : "; " + t.report()));
        List<String> bad = new ArrayList<>();
        boolean menu = act == SameTick.Act.KEY_OPEN_CLICK;
        boolean two = kind == Kind.TWO_DRAGONS;
        int sprays = kind == Kind.NO_WAND ? 0 : two ? 2 : 1;
        if (kind != Kind.DRAW) {
            want(bad, w.sprays.stream().allMatch(u -> u.age >= 0), "the wand was used before the dragon was there: " + w.sprays);
            want(bad, w.sprays.size() == sprays && seen.applyAsLong("blaze_rod") == sprays, "want " + sprays + " spray(s), got " + w.sprays);
            int late = act == null ? 1 : 14;
            want(bad, w.sprays.stream().allMatch(u -> u.age <= late && u.angle <= 30 && u.blocks < 8),
                    "a spray later than " + late + " tick(s), off the dragon or out of reach: " + w.sprays);
            int jumps = menu ? 0 : sprays;
            want(bad, act == SameTick.Act.TP || w.jumps == jumps && (jumps == 0 || top > FLOOR + 0.9),
                    "want " + jumps + " jump(s), got " + w.jumps + " (top y " + top + ")");
        }
        if (kind != Kind.SIGHT && act == null) {
            want(bad, w.draws.size() >= 3 && w.draws.stream().allMatch(d -> d >= 8 && d <= 12), "want 3 or more shots drawn 8-12 ticks, got "
                    + w.draws + " from " + w.bowUses + " use(s)");
            want(bad, two || w.arrows >= 2, "want 2 or more arrows where the dragon appears, got " + w.arrows);
        }
        if (kind != Kind.SIGHT && kind != Kind.DRAW && !two) {
            boolean swings = kind != Kind.HEALER && kind != Kind.SPRAY_ONLY;
            boolean uses = kind != Kind.CLAYMORE && kind != Kind.SPRAY_ONLY;
            want(bad, swings ? w.swings >= 3 : w.swings == 0, "want " + (swings ? "3 or more" : "no") + " left clicks, got " + w.swings);
            want(bad, uses ? w.weaponUses >= 3 && seen.applyAsLong("iron_sword") >= 3 : w.weaponUses == 0,
                    "want " + (uses ? "3 or more" : "no") + " weapon uses, got " + w.weaponUses);
            want(bad, w.hits.stream().allMatch(u -> u.age >= 0 && u.angle <= 30), "hits off the dragon: " + w.hits);
            for (int i = 1; kind == Kind.HEALER && i < w.weaponAt.size(); i++) {
                want(bad, w.weaponAt.get(i) - w.weaponAt.get(i - 1) >= 10, "Flay faster than its cooldown: " + w.weaponAt);
            }
        }
        want(bad, w.whileOpen.isEmpty(), "sent while his inventory was open: " + w.whileOpen);
        want(bad, PacketTrace.maxPerTick("set_carried_item") <= 1, "a slot went out twice in one tick (BadPacketsA)");
        List<String> outside = PacketTrace.sentOutsideTick().stream().filter(o -> !o.endsWith(" container_click")).toList();
        want(bad, outside.isEmpty(), "sent outside a tick (after its client_tick_end, before the next tick): " + outside);
        want(bad, server.stream().noneMatch(e -> e.get("item").getAsString().isEmpty()), "a use with an empty hand on the server");
        if (act != null) {
            want(bad, act == SameTick.Act.TP || w.hisTicks > 0 || menu, "his action never reached the wire (nothing tested)");
            want(bad, act == SameTick.Act.TP || w.shared.isEmpty(), "his action and the feature's in one server tick: " + w.shared);
            want(bad, w.strayLooks.isEmpty(), "his own uses went with another look than his camera's: " + w.strayLooks);
            want(bad, !menu || t.playerWithinTwoAfterFeature() > 0 || t.both() > 0, "his inventory click was not next to the feature's packets");
        }
        c.check(bad.isEmpty(), String.join("; ", bad));
    }

    private static void want(List<String> bad, boolean ok, String message) {
        if (!ok) bad.add(message);
    }
}
