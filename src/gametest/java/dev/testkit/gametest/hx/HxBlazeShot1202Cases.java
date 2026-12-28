package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * SAME-TICK GRIM CASES for Auto Blaze's shot (mod blazehydra-1202, cheat jar): the mod's own {@code AutoBlaze.tick} runs at
 * START for "Lower Blaze" with no dungeon around it. The solver's list is two name stands: the one due, seven blocks or so
 * ahead of his crosshair's line, and one behind him. A volley is a paper with the Terminator's id (a use that passes, so no
 * arrow is seen and the simulated flight settles it); the due stand changes between two after every shot, so a spot is never
 * counted out. He wears two Terror pieces, so the five-lane check runs. His held slot goes back to a stick every 8th tick, so
 * the swap to the bow runs too. 1202-same-blazeshot-&lt;use|attack|swap|tp|click|twice&gt;: his right click every tick, his
 * left click on a zombie ahead, his scroll, a server teleport every 5 ticks, his inventory opened, clicked and closed right
 * behind every other shot, the auto ticked twice in a tick. At least 8 shots must go out, his action must reach the wire and
 * GrimAC must say nothing (default and experimental checkouts).
 * <p>
 * 1227-same-blazepierce-&lt;the same six&gt; (mod blaze-pierce-1227): a one-arrow shortbow with Piercing, each due stand with a
 * second one behind it in the line of fire, and the plan's step handed to the auto (its table knows only the real room), so
 * every shot is a piercing one through the auto's own aim check, gate and use.
 */
final class HxBlazeShot1202Cases {

    private static final String BLAZE = "autopuzzles.AutoBlaze";
    private static final String SOLVER = "puzzlesolvers.BlazeSolverFeature";
    private static final String PUZZLES = "autopuzzles.AutoPuzzlesConfig";
    private static final int BOW_SLOT = 6;
    private static final String TERROR = "minecraft:leather_%s[custom_data={id:\"INFERNAL_TERROR_%s\"}]";

    private static volatile boolean driving;
    private static volatile boolean twice;
    private static volatile boolean clickAfterShot;
    private static volatile int backEvery;
    private static volatile int tickNo;
    private static volatile int shots;
    private static volatile int secondShots;
    private static volatile int clicks;
    private static volatile boolean foreignMenu;
    private static volatile List<Entity> due = List.of();
    private static volatile Entity behind;
    /** The stand behind each of {@link #due} for the piercing cases, empty for the others. */
    private static volatile List<Entity> seconds = List.of();
    private static boolean hooked;

    private HxBlazeShot1202Cases() {
    }

    static void register(Session s) {
        s.test("1202-same-blazeshot-use", c -> same(c, SameTick.Act.USE, false, false));
        s.test("1202-same-blazeshot-attack", c -> same(c, SameTick.Act.ATTACK, false, false));
        s.test("1202-same-blazeshot-swap", c -> same(c, SameTick.Act.SWAP, false, false));
        s.test("1202-same-blazeshot-tp", c -> same(c, SameTick.Act.TP, false, false));
        s.test("1202-same-blazeshot-click", c -> same(c, SameTick.Act.OPEN_CLICK, false, false));
        s.test("1202-same-blazeshot-twice", c -> same(c, SameTick.Act.USE, true, false));
        s.test("1227-same-blazepierce-use", c -> same(c, SameTick.Act.USE, false, true));
        s.test("1227-same-blazepierce-attack", c -> same(c, SameTick.Act.ATTACK, false, true));
        s.test("1227-same-blazepierce-swap", c -> same(c, SameTick.Act.SWAP, false, true));
        s.test("1227-same-blazepierce-tp", c -> same(c, SameTick.Act.TP, false, true));
        s.test("1227-same-blazepierce-click", c -> same(c, SameTick.Act.OPEN_CLICK, false, true));
        s.test("1227-same-blazepierce-twice", c -> same(c, SameTick.Act.USE, true, true));
        s.test("1208-blaze-reset-draft", HxBlazeShot1202Cases::resetDraft);
    }

    /** The Architect's First Draft reset line must drop the solver's kill order and settled flag at once. */
    private static void resetDraft(Session c) {
        c.onClient(mc -> {
            var stand = new net.minecraft.world.entity.decoration.ArmorStand(mc.level, 0, 0, 0);
            Mod.setField(SOLVER, "orderedBlazes", new ArrayList<>(List.of(stand)));
            Mod.setField(SOLVER, "settled", true);
            return null;
        });
        c.hx().chat("You used the Architect's First Draft to reset the room!");
        c.ctx().waitTicks(5);
        String after = c.onClient(mc -> ((List<?>) Mod.field(SOLVER, "orderedBlazes")).size() + "/" + Mod.field(SOLVER, "settled"));
        c.check(after.equals("0/false"), "reset line left the kill order and settled flag in place: " + after);
    }

    /** One tick of the auto in its room. @return whether a volley left the bow */
    private static boolean tickAuto(Minecraft mc) {
        int n = shots % due.size();
        Mod.setField(SOLVER, "orderedBlazes", new ArrayList<>(seconds.isEmpty() ? List.of(due.get(n), behind)
                : List.of(due.get(n), seconds.get(n), behind)));
        if (!seconds.isEmpty()) {
            handStep(mc, List.of(due.get(n), seconds.get(n), behind));
        }
        Mod.setField(SOLVER, "settled", true);
        Object before = Mod.field(BLAZE, "lastShotTick");
        Mod.setField(BLAZE, "wasInRoom", true);
        ModUnderTest.staticCall("com.killer560.hub." + BLAZE, "tick", new Class<?>[]{Minecraft.class, String.class},
                new Object[]{mc, "Lower Blaze"});
        // The mod's own dispatcher ticks the auto with no room at END; seen as "was in the room" it would reset it.
        Mod.setField(BLAZE, "wasInRoom", false);
        return !before.equals(Mod.field(BLAZE, "lastShotTick"));
    }

    /** Hands Auto Blaze "pierce these two from here", as the room's plan would, with the first aim that holds. */
    private static void handStep(Minecraft mc, List<Entity> left) {
        try {
            String pkg = "com.killer560.hub.autopuzzles.BlazePierce";
            Class<?> line = Class.forName(pkg + "$Line"), step = Class.forName(pkg + "$Step");
            var newLine = line.getDeclaredConstructor(int.class, int.class, int.class, int.class, float.class, float.class);
            var newStep = step.getDeclaredConstructor(net.minecraft.core.BlockPos.class, boolean.class, line, float.class, long.class);
            newLine.setAccessible(true);
            newStep.setAccessible(true);
            var eye = mc.player.getEyePosition();
            var at = left.get(0).position().subtract(eye);
            float yaw = (float) Math.toDegrees(Math.atan2(-at.x, at.z));
            Float pitch = null;
            for (float p = -20f; p <= 10f && pitch == null; p += 0.5f) {
                if ((Boolean) ModUnderTest.staticCall(pkg, "holds", new Class<?>[]{Minecraft.class,
                                net.minecraft.client.player.LocalPlayer.class, net.minecraft.world.phys.Vec3.class, float.class,
                                float.class, List.class, boolean.class}, new Object[]{mc, mc.player, eye, yaw, p, left, false})) {
                    pitch = p;
                }
            }
            if (pitch == null) {
                return;
            }
            Object l = newLine.newInstance(0, 1, 0, 3, yaw, pitch);
            Object s = newStep.newInstance(mc.player.blockPosition().below(), true, l, yaw, 1L);
            Mod.setField("autopuzzles.BlazePierce", "planned", s);
            Mod.setField("autopuzzles.BlazePierce", "plannedFor", List.of(left.get(0).getId(), left.size(), mc.player.blockPosition()));
            Mod.setField("autopuzzles.BlazePierce", "fails", 0); // these stands never die
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("the piercing step could not be built", e);
        }
    }

    private static int piercingShots() {
        return ((int[]) Mod.staticCall("autopuzzles.BlazePierce", "testProbe"))[1];
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            int t = ++tickNo;
            if (!driving || mc.player == null) {
                return;
            }
            if (backEvery > 0 && t % backEvery == 0) {
                mc.player.getInventory().setSelectedSlot(4); // his scroll back; vanilla sends it this tick
                return;
            }
            boolean shot = tickAuto(mc);
            if (shot) {
                shots++;
                if (clickAfterShot && shots % 2 == 1) {
                    dev.testkit.compat.McCompat.setScreen(mc,
                            new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                    var menu = mc.player.containerMenu;
                    if (menu == mc.player.inventoryMenu) {
                        mc.gameMode.handleContainerInput(menu.containerId, 44, 0,
                                net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
                        clicks++;
                    } else {
                        foreignMenu = true;
                    }
                    mc.player.closeContainer();
                }
            }
            if (twice && tickAuto(mc)) {
                shots++;
                if (shot) {
                    secondShots++;
                }
            }
        });
    }

    private static Entity stand(Session c, String tag) {
        return c.onClient(mc -> {
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e.getCustomName() != null && e.getCustomName().getString().equals(tag)) {
                    return e;
                }
            }
            return null;
        });
    }

    private static void same(Session c, SameTick.Act act, boolean two, boolean pierce) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Blaze is cheat-only");
            return;
        }
        hook();
        // On the session platform, off the dungeon grid: an earlier case left him on a room slot, and Auto Blaze then held
        // the view on that room's center instead of on the zombie under his crosshair.
        c.server().command("tp @p -419.5 151 -419.5 0 0");
        c.waitUntil("on the session platform", mc -> Math.abs(mc.player.getX() + 419.5) < 0.01 && Math.abs(mc.player.getZ() + 419.5) < 0.01
                && (Integer) Mod.staticCall("dungeon.DungeonModel", "currentRoomIndex") < 0, 100);
        c.waitUntil("standing still", mc -> mc.player.onGround()
                && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-4, 200);
        double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        String tp = String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f ~ ~", at[0], at[1], at[2]);
        boolean click = act == SameTick.Act.OPEN_CLICK;
        SameTick st = null;
        boolean gate = c.onClient(mc -> {
            boolean g = (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled");
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            return g;
        });
        // The master switch is off by default and gates every auto; without it the auto never shoots (first run, 12-02).
        try (AutoCloseable g = () -> c.onClient(mc -> Mod.staticCall("util.SkyblockGate", "setEnabled", gate));
             AutoCloseable m = Mod.with(PUZZLES, "AutoPuzzlesMasterEnabled", true);
             AutoCloseable a = Mod.with(PUZZLES, "AutoBlazeEnabled", true);
             AutoCloseable b = Mod.with(PUZZLES, "AutoBlazeSecretEnabled", false);
             AutoCloseable warps = Mod.with(PUZZLES, "EtherwarpReposition", pierce);
             AutoCloseable d = Mod.with("puzzlesolvers.BlazeSolverConfig", "Enabled", true)) {
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            c.hx().give(BOW_SLOT, "minecraft:paper[custom_data={id:\"" + (pierce ? "MACHINE_GUN_BOW\",enchantments:{piercing:1}"
                    : "TERMINATOR\"") + "},lore=[{text:\"Shortbow: Instantly shoots!\"}]]");
            if (!pierce) {
                c.server().command("item replace entity @p armor.chest with " + TERROR.formatted("chestplate", "CHESTPLATE"));
                c.server().command("item replace entity @p armor.legs with " + TERROR.formatted("leggings", "LEGGINGS"));
            }
            String[] names = {"hydra_a", "hydra_b", "hydra_c", "hydra_d", "hydra_e"};
            double[][] off = pierce ? new double[][]{{-0.4, 2.8, 8}, {0.4, 2.8, 8}, {0, 2.8, -20}, {-0.6, 2.8, 12}, {0.6, 2.8, 12}}
                    : new double[][]{{-0.4, 2.8, 14}, {0.4, 2.8, 14}, {0, 2.8, -20}};
            for (int i = 0; i < off.length; i++) {
                c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f %.2f %.2f {Marker:1b,NoGravity:1b,"
                                + "Invisible:1b,Tags:[\"hydra\"],CustomName:\"%s\"}", at[0] + off[i][0], at[1] + off[i][1],
                        at[2] + off[i][2], names[i]));
            }
            if (act == SameTick.Act.ATTACK) {
                HxSameTick1105Cases.zombie(c);
            }
            if (click) {
                c.server().command("gamemode survival @p");
                c.waitUntil("survival on the client", mc -> mc.gameMode.getPlayerMode()
                        == net.minecraft.world.level.GameType.SURVIVAL, 100);
            }
            c.waitUntil("the bow and the armor", mc -> !mc.player.getInventory().getItem(BOW_SLOT).isEmpty()
                    && (Integer) Mod.staticCall("i4sensors.TerrorAim", "pieces", mc.player) == (pierce ? 0 : 2), 100);
            for (int i = 0; i < 100 && stand(c, names[off.length - 1]) == null; i++) {
                c.ctx().waitTicks(1);
            }
            Entity one = stand(c, "hydra_a"), other = stand(c, "hydra_b"), back = stand(c, "hydra_c");
            c.check(one != null && other != null && back != null, "a name stand never reached the client");
            due = List.of(one, other);
            behind = back;
            if (pierce) {
                Entity farOne = stand(c, "hydra_d"), farTwo = stand(c, "hydra_e");
                c.check(farOne != null && farTwo != null, "a second stand never reached the client");
                seconds = List.of(farOne, farTwo);
            }
            int piercedBefore = pierce ? c.onClient(mc -> piercingShots()) : 0;
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            c.ctx().waitTicks(5);
            long since = c.hx().head();
            shots = 0;
            secondShots = 0;
            clicks = 0;
            foreignMenu = false;
            if (click) {
                WireCapture.start();
            }
            st = c.onClient(mc -> {
                twice = two;
                clickAfterShot = click;
                backEvery = act == SameTick.Act.SWAP ? 0 : 8;
                SameTick s = click ? null : SameTick.start(act, act == SameTick.Act.USE ? 1 : act == SameTick.Act.SWAP ? 3 : 2,
                        (Packet<?> p) -> p instanceof ServerboundUseItemPacket, 4, 5);
                driving = true;
                return s;
            });
            for (int t = 0; t < 160; t += 5) {
                if (act == SameTick.Act.TP) {
                    c.server().command(tp);
                }
                c.ctx().waitTicks(5);
            }
            driving = false;
            c.ctx().waitTicks(3);
            int served = c.hx().events(since, "use_item").size();
            c.note(shots + " volley(s), server use_item " + served + (two ? ", two in one tick " + secondShots : ""));
            if (pierce) {
                int pierced = c.onClient(mc -> piercingShots()) - piercedBefore;
                c.note(pierced + " of them through two blazes");
                c.check(pierced >= 8, "only " + pierced + " of " + shots + " shots were piercing ones");
            }
            c.check(shots >= 8, "Auto Blaze shot " + shots + " time(s) in 160 ticks (want 8+): nothing to judge");
            // A teleport pending on the server discards a use; every other case's uses must all arrive.
            c.check(served >= (act == SameTick.Act.TP ? 1 : shots), "the server took " + served + " use_item of " + shots);
            c.check(secondShots == 0, "two volleys left in one client tick " + secondShots + " time(s)");
            if (click) {
                WireCapture.stop();
                int shared = 0;
                boolean useInTick = false;
                for (WireCapture.Sent w : WireCapture.snapshot()) {
                    String k = w.className();
                    if (k.contains("ServerboundMovePlayerPacket") || k.endsWith("ServerboundClientTickEndPacket")) {
                        useInTick = false;
                    } else if (k.endsWith("ServerboundUseItemPacket")) {
                        useInTick = true;
                    } else if (k.endsWith("ServerboundContainerClickPacket")) {
                        shared += useInTick ? 1 : 0;
                    }
                }
                c.note("his click right behind a volley " + clicks + " time(s), in its tick on the wire " + shared);
                c.check(!foreignMenu, "his inventory was not his own menu when he clicked: nothing real judged");
                c.check(clicks >= 4 && shared == clicks, "his click shared a tick with the volley " + shared + " of " + clicks
                        + " time(s) (want all, 4+)");
            } else if (act == SameTick.Act.SWAP) {
                SameTick s3 = st;
                c.onClient(mc -> {
                    s3.close();
                    return null;
                });
                c.note("volley " + st.report());
                c.check(st.done() > 0 && st.featureWindows() > 0, "nothing tested: " + st.report());
            } else {
                SameTick.judge(c, st, "volley", act == SameTick.Act.USE ? SameTick.Expect.SHARE : SameTick.Expect.ACTED);
            }
            st = null;
        } finally {
            driving = false;
            twice = false;
            clickAfterShot = false;
            SameTick left = st;
            c.onClient(mc -> {
                if (left != null) {
                    left.close();
                }
                Mod.setField(BLAZE, "wasInRoom", true); // the dispatcher's next tick resets the auto and gives the camera back
                return null;
            });
            if (click) {
                WireCapture.stop();
                c.server().command("gamemode creative @p");
            }
            c.server().command("kill @e[tag=hydra]");
            c.server().command("kill @e[tag=sametick]");
            c.server().command("item replace entity @p armor.chest with minecraft:air");
            c.server().command("item replace entity @p armor.legs with minecraft:air");
            for (int s : new int[]{4, 5, BOW_SLOT}) {
                c.hx().give(s, "minecraft:air");
            }
            due = List.of();
            seconds = List.of();
            c.ctx().waitTicks(5);
        }
    }
}
