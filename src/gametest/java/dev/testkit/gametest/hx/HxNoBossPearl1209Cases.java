package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod rmpearl-1209: Block Ender Pearls In Boss was removed. In the boss phase a real right click with a pearl is no longer
 * cancelled (the use goes out), the feature's classes are gone, and an old config that still carries its key loads.
 */
final class HxNoBossPearl1209Cases {

    private static final String CFG = "dungeonqol.DungeonQolConfig";
    private static final String STATE = "secrets.DungeonState";

    private HxNoBossPearl1209Cases() {
    }

    static void register(Session s) {
        s.test("1209-hx-bosspearl-gone", c -> {
            for (String n : new String[] {"dungeonqol.BossPearlBlock", "dungeonqol.mixin.BossPearlMixin", "gui.tab.BossPearlTab"}) {
                c.check(!Mod.has(n), n + " is still in the mod");
            }
            Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-dungeonqol.json"));
            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"blockBossPearls\":true,\"roomHud\":false}");
            c.onClient(mc -> Mod.staticCall(CFG, "load"));
            c.check(Mod.cfg(CFG) != null, "the config did not load with the old key");
            boolean toggled = false;
            WireCapture.describe = p -> p.getClass().getSimpleName();
            try {
                dungeon(c);
                c.onClient(mc -> Mod.staticCall(STATE, "toggleSimOverride"));
                toggled = true;
                c.check((Boolean) c.onClient(mc -> Mod.staticCall(STATE, "isBossPhaseActive")), "boss phase did not turn on");
                c.server().command("item replace entity @p weapon.mainhand with minecraft:ender_pearl 16");
                c.waitUntil("a pearl in hand", mc -> mc.player.getMainHandItem().is(net.minecraft.world.item.Items.ENDER_PEARL), 60);
                c.ctx().waitTicks(25);
                WireCapture.start();
                c.ctx().getInput().pressKey(o -> o.keyUse);
                c.ctx().waitTicks(10);
                List<String> wire = new ArrayList<>();
                for (WireCapture.Sent w : WireCapture.snapshot()) {
                    if (w.phase().equals("play")) {
                        wire.add(w.text());
                    }
                }
                c.check(wire.contains("ServerboundUseItemPacket"), "the boss pearl use did not go out: " + wire);
                c.note("boss pearl press goes out, wire " + wire);
            } finally {
                WireCapture.stop();
                WireCapture.describe = null;
                if (toggled) {
                    c.onClient(mc -> Mod.staticCall(STATE, "toggleSimOverride"));
                }
            }
        });
    }
}
