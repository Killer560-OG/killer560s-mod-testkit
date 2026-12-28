package dev.testkit.gametest.boss;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * SAME-TICK GRIM CASES for the Inventory Sorter's /gfs (invsort-gfs-1202, killer560 12-02): the sorter's own /gfs goes out
 * (a real run, the sorter itself decides the tick) while his action is put into every client tick of the run's start: a
 * container click with its close (an inventory opened, clicked and closed inside the tick), a hotbar swap, a right click
 * (use_item) and an attack on a mob under his crosshair. {@link SameTick} splits the wire into GrimAC's ticks; open_click,
 * swap and use must share a server tick with the /gfs (the command is the feature's packet), attack must at least reach the
 * wire, and the run must really have sent /gfs (asserted on the server's command list). GrimAC (default and experimental,
 * the lane's config) judges: the harness fails a flagged case.
 */
final class InvSortGfs1202GrimCases {

    private static final String ISC = "invsort.InventorySorterConfig";
    private static final String EXEC = "invsort.InventorySorterExecutor";

    private InvSortGfs1202GrimCases() {
    }

    static void register(Session s) {
        for (String act : new String[]{"open_click", "swap", "use", "attack"}) {
            s.test("1202-invsort-gfs-same-" + act, c -> same(c, act));
        }
    }

    private static void same(Session c, String act) throws Exception {
        try {
            if (!Boolean.TRUE.equals(Class.forName("com.killer560.hub.BuildVariant").getField("CHEAT_FEATURES_ENABLED").get(null))) {
                c.skipLegit("legit jar: the sorter is cheat-only");
                return;
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        Path p = c.onClient(mc -> (Path) Mod.field(ISC, "CONFIG_PATH"));
        byte[] old = c.onClient(mc -> {
            try {
                return java.nio.file.Files.exists(p) ? java.nio.file.Files.readAllBytes(p) : null;
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        });
        SameTick st = null;
        try {
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.cfg(ISC), "setTicksBetweenMoves", 2);
                Mod.call(Mod.cfg(ISC), "setRandomExtraTicks", 0);
                Mod.call(Mod.cfg(ISC), "setInstant", false);
                Mod.call(Mod.cfg(ISC), "setFetchSacks", true);
                Mod.setField("util.SackCommands", "dead", false);
            });
            c.hx().sidebar("SKYBLOCK", "Hx gfs line");
            c.waitUntil("a Skyblock sidebar", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 120);
            c.hx().stub(null, "gfs");
            c.hx().give(0, "minecraft:emerald");
            c.hx().give(8, "minecraft:nether_star[custom_data={id:\"SKYBLOCK_MENU\"}]");
            c.waitUntil("the emerald", mc -> mc.player.getInventory().getItem(0).is(net.minecraft.world.item.Items.EMERALD)
                    && mc.player.getInventory().getItem(8).is(net.minecraft.world.item.Items.NETHER_STAR), 60);
            if (act.equals("attack")) {
                // A mob where he looks: his left click lands on it while the sorter's command goes out.
                net.minecraft.world.phys.Vec3 at = c.onClient(mc -> mc.player.getEyePosition().add(mc.player.getLookAngle().scale(2.0)));
                c.server().command(String.format(java.util.Locale.ROOT,
                        "summon zombie %.2f %.2f %.2f {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"gfs1202\"]}", at.x, at.y - 1.0, at.z));
                c.waitUntil("the mob under his crosshair", mc -> mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult, 100);
            }
            Map<Integer, String> wants = Map.of(0, "EMERALD", 3, "ENDER_PEARL");
            Map<Integer, Integer> counts = Map.of(0, 1, 3, 5);
            Object layout = c.onClient(mc -> {
                try {
                    return Mod.cls("invsort.InventoryLayout").getConstructor(String.class, Map.class, Map.class, Map.class,
                            Set.class, boolean.class, String.class, int.class, Map.class)
                            .newInstance("hx-1202-gfs-same", wants, Map.of(), Map.of(), Set.of(), true, null, 0, counts);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            long since = c.hx().head();
            SameTick.Act a = switch (act) {
                case "open_click" -> SameTick.Act.OPEN_CLICK;
                case "swap" -> SameTick.Act.SWAP;
                case "use" -> SameTick.Act.USE;
                default -> SameTick.Act.ATTACK;
            };
            st = c.onClient(mc -> SameTick.start(a, 1, pk -> pk.type().id().getPath().startsWith("chat_command"), 0, 2));
            if (act.equals("open_click")) {
                st.behindFeature();
            }
            st.allow(10);
            if (a == SameTick.Act.SWAP) {
                // His swap at the end of a tick goes out with the next one, and the sorter fetches on its first tick: he has to be
                // swapping already, or no swap of his can ever share the /gfs tick.
                c.ctx().waitTicks(2);
            }
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "start", layout)), "start returned false");
            c.waitUntil("the sorter's /gfs", mc -> c.hx().commands(since).stream().anyMatch(x -> x.startsWith("gfs ender_pearl 5")), 120);
            c.hx().chat("You have no Ender Pearl in your Sacks!");
            for (int i = 0; i < 200 && c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "isRunning")); i++) {
                c.ctx().waitTicks(1);
            }
            List<String> gfs = c.hx().commands(since).stream().filter(x -> x.startsWith("gfs ")).toList();
            c.check(gfs.equals(List.of("gfs ender_pearl 5")), "want exactly one /gfs ender_pearl 5: " + gfs);
            SameTick.judge(c, st, act + " in the /gfs tick", act.equals("attack") ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
        } finally {
            SameTick fst = st;
            if (fst != null) {
                c.onClient(mc -> {
                    fst.close();
                    return null;
                });
            }
            if ((Boolean) c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "isRunning"))) {
                c.ctx().runOnClient(mc -> Mod.staticCall(EXEC, "requestStop"));
            }
            c.server().command("kill @e[type=minecraft:zombie,tag=gfs1202]");
            c.hx().sidebarClear();
            c.hx().give(0, "minecraft:air");
            c.hx().give(8, "minecraft:air");
            c.ctx().runOnClient(mc -> {
                try {
                    if (old == null) {
                        java.nio.file.Files.deleteIfExists(p);
                    } else {
                        java.nio.file.Files.write(p, old);
                    }
                } catch (java.io.IOException e) {
                    throw new AssertionError(e);
                }
                Mod.staticCall(ISC, "load");
                Mod.setField("util.SackCommands", "dead", false);
            });
        }
    }
}
